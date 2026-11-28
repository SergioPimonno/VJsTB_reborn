package com.vjstb.ledscheme.equipment.core;

import static com.vjstb.ledscheme.equipment.EquipmentText.tr;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import static com.vjstb.ledscheme.equipment.core.JsonValues.*;

/**
 * Loss-aware import of a flat inventory report. Its UUIDs identify a local file
 * profile and source rows, never 1C objects. Signed reported balances are kept
 * separate from trusted project availability, so a negative report is not
 * silently clamped to zero or converted into an allocation promise.
 */
final class CatalogData {
    static final List<String> FIELDS = List.of("total", "repair", "onHand", "inUse", "reserved", "free");

    private CatalogData() { }

    static Map<String, Object> fromImport(Map<String, Object> params) {
        String profile = string(params.get("profileId"), "profileId");
        Map<String, Object> source = source(params.get("source"));
        String importedAt = Instant.now().toString();
        String snapshotId = localId(List.of("snapshot", string(params.get("mutationId"), "mutationId")));
        String baseId = localId(List.of("profile", profile));
        List<Map<String, Object>> items = rows(params.get("rows"), source);
        return map("formatVersion", "1.0", "mode", "catalogue", "identityKind", "file_row",
                "profileId", profile, "companyId", profile, "baseId", baseId, "snapshotId", snapshotId,
                "importedAt", importedAt, "snapshotAt", optionalInstant(params.get("snapshotAt"), "snapshotAt"),
                "source", source, "complete", false, "sourceComplete", true, "demoData", false,
                "project", null, "period", null, "availabilityBasis", "current",
                "availabilityMeaning", "reported_free_balance", "warehouses", List.of(), "items", items);
    }

    /** Revalidate persisted imports without changing their import time or local identity. */
    static Map<String, Object> normalizeStored(Map<String, Object> raw) {
        if (!"1.0".equals(raw.get("formatVersion")) || !"file_row".equals(raw.get("identityKind"))
                || !Boolean.FALSE.equals(raw.get("complete")) || !Boolean.TRUE.equals(raw.get("sourceComplete"))
                || !Boolean.FALSE.equals(raw.get("demoData")) || raw.get("project") != null || raw.get("period") != null
                || !"current".equals(raw.get("availabilityBasis")) || !"reported_free_balance".equals(raw.get("availabilityMeaning"))
                || !array(raw.get("warehouses"), "warehouses").isEmpty())
            fail("invalid_catalogue", tr("catalog.unverifiedSnapshot"));
        String profile = string(raw.get("profileId"), "profileId");
        if (!profile.equals(raw.get("companyId")) || !localId(List.of("profile", profile)).equals(raw.get("baseId")))
            fail("invalid_catalogue", tr("catalog.profileIdentity"));
        Map<String, Object> source = source(raw.get("source"));
        List<Map<String, Object>> inputRows = new ArrayList<>();
        for (Object value : array(raw.get("items"), "items")) {
            Map<String, Object> item = object(value, "item");
            int row = quantity(item.get("sourceRow"), "sourceRow", true, false);
            if (!rowId(source, row).equals(item.get("itemId")) || !"file_row".equals(item.get("identityKind"))
                    || item.get("characteristicId") != null || item.get("unit") != null || item.get("active") != null
                    || !array(item.get("stocks"), "stocks").isEmpty())
                fail("invalid_catalogue", tr("catalog.unverifiedRow"));
            Map<String, Object> input = map("sourceRow", row, "article", item.get("code"), "name", item.get("name"),
                    "path", item.get("groupPath"), "reportedWarehouse", item.get("reportedWarehouse"));
            input.putAll(object(item.get("reportedQuantities"), "reportedQuantities"));
            inputRows.add(input);
        }
        Map<String, Object> result = copy(raw);
        result.put("snapshotId", uuid(raw.get("snapshotId"), "snapshotId"));
        result.put("importedAt", instant(raw.get("importedAt"), "importedAt"));
        result.put("snapshotAt", optionalInstant(raw.get("snapshotAt"), "snapshotAt"));
        result.put("source", source);
        result.put("items", rows(inputRows, source));
        return result;
    }

    private static Map<String, Object> source(Object value) {
        Map<String, Object> raw = object(value, "source");
        String hash = string(raw.get("sha256"), "source.sha256").toLowerCase(java.util.Locale.ROOT);
        if (!hash.matches("[0-9a-f]{64}")) fail("invalid_catalogue", tr("catalog.fileHash"));
        return map("name", string(raw.get("name"), "source.name"), "sha256", hash,
                "sheet", string(raw.get("sheet"), "source.sheet"));
    }

    private static List<Map<String, Object>> rows(Object value, Map<String, Object> source) {
        List<Object> input = array(value, "rows");
        if (input.isEmpty() || input.size() > 100_000) fail("invalid_catalogue", tr("catalog.rowCount"));
        List<Map<String, Object>> items = new ArrayList<>();
        Set<Integer> rowNumbers = new HashSet<>();
        Map<String, Integer> duplicateCounts = new HashMap<>();
        for (Object raw : input) {
            Map<String, Object> row = object(raw, "row");
            int number = quantity(row.get("sourceRow"), "sourceRow", true, false);
            if (!rowNumbers.add(number)) fail("invalid_catalogue", tr("catalog.duplicateRow", number));
            String name = sourceText(row.get("name"), number, "catalog.nameField");
            String article = sourceText(row.get("article"), number, "catalog.articleField");
            List<String> groupPath = groupPath(row.get("path"), number);
            Map<String, Object> quantities = new java.util.LinkedHashMap<>();
            for (String field : FIELDS) quantities.put(field, reportedNumber(row.get(field), number, field));
            String duplicateKey = duplicateKey(article, name);
            duplicateCounts.merge(duplicateKey, 1, Integer::sum);
            List<String> issues = new ArrayList<>(List.of("identity_unverified", "warehouse_unknown", "unit_unknown", "activity_unknown", "row_kind_unknown"));
            if (article == null) issues.add("missing_article");
            if (name == null) issues.add("missing_name");
            if (quantities.values().stream().allMatch(v -> v == null)) issues.add("reported_quantities_missing");
            for (String field : FIELDS) {
                Object reported = quantities.get(field);
                if (reported != null && new BigDecimal(reported.toString()).signum() < 0)
                    issues.add(field.equals("free") ? "negative_free_balance" : "negative_" + field);
            }
            items.add(map("itemId", rowId(source, number), "identityKind", "file_row", "characteristicId", null,
                    "code", article, "name", name, "variantName", null, "unit", null, "active", null,
                    "sourceRow", number, "sourceName", source.get("name"), "sourceSheet", source.get("sheet"),
                    "reportedWarehouse", sourceText(row.get("reportedWarehouse"), number, "catalog.nameField"),
                    "groupPath", groupPath, "reportedQuantities", quantities, "stocks", List.of(), "issues", issues));
        }
        for (Map<String, Object> item : items) {
            String key = duplicateKey((String) item.get("code"), (String) item.get("name"));
            int count = duplicateCounts.get(key);
            item.put("duplicateCount", count);
            if (count > 1) {
                @SuppressWarnings("unchecked") List<String> issues = (List<String>) item.get("issues");
                issues.add("duplicate_label");
                item.put("duplicateGroupId", localId(List.of("duplicate", source.get("sha256"), source.get("sheet"), key)));
            } else item.put("duplicateGroupId", null);
        }
        return items;
    }

    /** Ancestor group names from the report tree (owner / section / ...); null when the file had no tree. */
    private static List<String> groupPath(Object value, int row) {
        if (value == null) return null;
        List<Object> parts = array(value, "path");
        if (parts.size() > 16) fail("invalid_catalogue", tr("validation.sourceText", tr("catalog.nameField", row)));
        List<String> path = new ArrayList<>();
        for (Object part : parts) {
            String text = part instanceof String s ? s : "";
            if (text.isBlank() || text.length() > 4000)
                fail("invalid_catalogue", tr("validation.sourceText", tr("catalog.nameField", row)));
            path.add(text.strip());
        }
        return path.isEmpty() ? null : path;
    }

    private static String duplicateKey(String article, String name) {
        return normalized(article == null ? "" : article) + "\u0000" + normalized(name == null ? "" : name);
    }

    private static String rowId(Map<String, Object> source, int row) {
        return localId(List.of("row", source.get("sha256"), source.get("sheet"), row));
    }

    private static String localId(List<?> parts) {
        try {
            return UUID.nameUUIDFromBytes(("ave:local-catalogue:" + JSON.writeValueAsString(parts))
                    .getBytes(StandardCharsets.UTF_8)).toString();
        } catch (java.io.IOException e) { throw new IllegalStateException(e); }
    }

    private static String sourceText(Object value, int row, String fieldKey) {
        if (value == null || value instanceof String text && text.isBlank()) return null;
        if (!(value instanceof String text) || text.isBlank() || text.length() > 4000)
            fail("invalid_catalogue", tr("validation.sourceText", tr(fieldKey, row)));
        // Retain literal spacing; it may be the only surviving hint in a flat export.
        return (String) value;
    }

    private static Number reportedNumber(Object value, int row, String field) {
        if (value == null) return null;
        if (!(value instanceof Number)) fail("invalid_catalogue", tr("validation.numberOrNull", tr("catalog.rowField", row, field)));
        try {
            BigDecimal decimal = new BigDecimal(value.toString()).stripTrailingZeros();
            if (!Double.isFinite(decimal.doubleValue())) throw new NumberFormatException();
            if (decimal.scale() <= 0) {
                try {
                    long exact = decimal.longValueExact();
                    return exact >= Integer.MIN_VALUE && exact <= Integer.MAX_VALUE ? Integer.valueOf((int) exact) : Long.valueOf(exact);
                } catch (ArithmeticException ignored) { }
            }
            return decimal;
        } catch (NumberFormatException e) {
            throw new EquipmentException("invalid_catalogue", tr("validation.number", tr("catalog.rowField", row, field)));
        }
    }

    static String optionalInstant(Object value, String field) { return value == null ? null : instant(value, field); }

    private static String instant(Object value, String field) {
        try {
            String text = string(value, field);
            if (!text.endsWith("Z")) throw new DateTimeParseException("UTC required", text, 0);
            return Instant.parse(text).toString();
        } catch (DateTimeParseException e) { throw new EquipmentException("invalid_catalogue", tr("validation.utcDate", field)); }
    }
}
