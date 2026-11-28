package com.vjstb.ledscheme.equipment.core;

import static com.vjstb.ledscheme.equipment.EquipmentText.tr;

import java.time.Instant;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import static com.vjstb.ledscheme.equipment.core.JsonValues.*;

/**
 * Complete snapshots are immutable evidence. Status categories are explanatory:
 * availableQuantity is authoritative and must not have repair/busy subtracted again.
 */
final class SnapshotData {
    static final List<String> QUANTITIES = List.of("availableQuantity", "stockQuantity", "repairQuantity",
            "unavailableQuantity", "busyQuantity", "projectAllocatedQuantity");

    private SnapshotData() { }

    static Map<String, Object> normalize(Object raw) {
        Map<String, Object> source = object(raw, "snapshot");
        if (isCatalogue(source)) return CatalogData.normalizeStored(source);
        if (source.get("mode") != null && !"project".equals(source.get("mode")))
            fail("invalid_snapshot", tr("snapshot.unknownMode"));
        if (!"1.0".equals(source.get("formatVersion"))) fail("invalid_snapshot", tr("snapshot.unknownVersion"));
        if (!Boolean.TRUE.equals(source.get("complete"))) fail("incomplete_snapshot", tr("snapshot.incomplete"));
        if (!"available_for_project".equals(source.get("availabilityMeaning")))
            fail("invalid_snapshot", tr("snapshot.availabilityMeaning"));
        String basis = string(source.get("availabilityBasis"), "availabilityBasis");
        if (!Set.of("project_period", "current").contains(basis)) fail("invalid_snapshot", tr("snapshot.availabilityScope"));
        Map<String, Object> project = object(source.get("project"), "project");
        project = map("id", string(project.get("id"), "project.id"), "code", optionalString(project.get("code"), "project.code"),
                "name", string(project.get("name"), "project.name"));
        Map<String, Object> period = null;
        if (source.get("period") != null) {
            Map<String, Object> p = object(source.get("period"), "period");
            String from = instant(p.get("from"), "period.from");
            String to = instant(p.get("to"), "period.to");
            if (!Instant.parse(from).isBefore(Instant.parse(to))) fail("invalid_snapshot", tr("snapshot.invalidPeriod"));
            period = map("from", from, "to", to);
        } else if (basis.equals("project_period")) fail("invalid_snapshot", tr("snapshot.projectDates"));

        List<Map<String, Object>> warehouses = new ArrayList<>();
        Set<String> warehouseIds = new HashSet<>();
        for (Object rawWarehouse : array(source.get("warehouses"), "warehouses")) {
            Map<String, Object> warehouse = object(rawWarehouse, "warehouse");
            String id = uuid(warehouse.get("warehouseId"), "warehouseId");
            if (!warehouseIds.add(id)) fail("invalid_snapshot", tr("snapshot.duplicateWarehouse"));
            warehouses.add(map("warehouseId", id, "name", string(warehouse.get("name"), "warehouse.name")));
        }
        if (warehouses.isEmpty()) fail("invalid_snapshot", tr("snapshot.noWarehouses"));
        List<Object> rawItems = array(source.get("items"), "items");
        if (rawItems.size() > 100_000) fail("invalid_snapshot", tr("snapshot.catalogueSize"));
        List<Map<String, Object>> items = new ArrayList<>();
        Set<String> itemIds = new HashSet<>();
        for (Object rawItem : rawItems) {
            Map<String, Object> item = object(rawItem, "item");
            Map<String, Object> normalized = map("itemId", uuid(item.get("itemId"), "itemId"),
                    "characteristicId", optionalUuid(item.get("characteristicId"), "characteristicId"),
                    "code", optionalString(item.get("code"), "item.code"), "name", string(item.get("name"), "item.name"),
                    "variantName", optionalString(item.get("variantName"), "variantName"),
                    "unit", string(item.get("unit"), "unit"), "active", bool(item.get("active"), "active"));
            if (!"pcs".equals(normalized.get("unit"))) fail("unsupported_unit", tr("snapshot.unit"));
            if (!itemIds.add(target(normalized))) fail("invalid_snapshot", tr("snapshot.duplicateVariant"));
            List<Map<String, Object>> stocks = new ArrayList<>();
            Set<String> itemWarehouses = new HashSet<>();
            for (Object rawStock : array(item.getOrDefault("stocks", List.of()), "stocks")) {
                Map<String, Object> stock = object(rawStock, "stock");
                String warehouse = uuid(stock.get("warehouseId"), "stock.warehouseId");
                if (!warehouseIds.contains(warehouse) || !itemWarehouses.add(warehouse))
                    fail("invalid_snapshot", tr("snapshot.invalidStockWarehouse"));
                Map<String, Object> normalizedStock = map("warehouseId", warehouse);
                for (String field : QUANTITIES) normalizedStock.put(field, quantity(stock.get(field), field, false, true));
                Integer total = (Integer) normalizedStock.get("stockQuantity");
                if (total != null) {
                    // Categories may overlap, so don't add them together. Every
                    // known category must still fit the declared total stock.
                    for (String field : QUANTITIES) {
                        Integer value = (Integer) normalizedStock.get(field);
                        if (value != null && value > total)
                            fail("invalid_snapshot", tr("snapshot.exceedsStock", field));
                    }
                }
                stocks.add(normalizedStock);
            }
            normalized.put("stocks", stocks);
            items.add(normalized);
        }
        return map("formatVersion", "1.0", "companyId", string(source.get("companyId"), "companyId"),
                "baseId", uuid(source.get("baseId"), "baseId"), "snapshotId", uuid(source.get("snapshotId"), "snapshotId"),
                "snapshotAt", instant(source.get("snapshotAt"), "snapshotAt"), "complete", true,
                "demoData", bool(source.get("demoData"), "demoData"), "project", project, "period", period,
                "availabilityBasis", basis, "availabilityMeaning", "available_for_project", "warehouses", warehouses, "items", items);
    }

    private static String instant(Object value, String field) {
        try {
            String text = string(value, field);
            if (!text.endsWith("Z")) throw new DateTimeParseException("UTC required", text, 0);
            return Instant.parse(text).toString();
        } catch (DateTimeParseException e) { throw new EquipmentException("invalid_snapshot", tr("validation.utcDate", field)); }
    }

    static Map<String, Object> metadata(Map<String, Object> snapshot) {
        Map<String, Object> result = new LinkedHashMap<>(snapshot);
        result.put("itemCount", items(snapshot).size());
        result.remove("items");
        if(isCatalogue(snapshot))result.put("reportedWarehouses", items(snapshot).stream().map(i->value(i.get("reportedWarehouse"))).filter(v->!v.isBlank()).distinct().sorted().toList());
        return copy(result);
    }

    @SuppressWarnings("unchecked")
    static List<Map<String, Object>> items(Map<String, Object> snapshot) {
        return (List<Map<String, Object>>) snapshot.get("items");
    }

    @SuppressWarnings("unchecked")
    static List<Map<String, Object>> warehouses(Map<String, Object> snapshot) {
        return (List<Map<String, Object>>) snapshot.get("warehouses");
    }

    static Map<String, Object> item(Map<String, Object> snapshot, Map<String, Object> line) {
        if (line.get("itemId") == null) return null;
        String target = target(line);
        return items(snapshot).stream().filter(i -> target(i).equals(target)).findFirst().orElse(null);
    }

    static Map<String, Object> warehouse(Map<String, Object> snapshot, String warehouseId) {
        return warehouses(snapshot).stream().filter(w -> w.get("warehouseId").equals(warehouseId)).findFirst().orElse(null);
    }

    @SuppressWarnings("unchecked")
    static Map<String, Object> stock(Map<String, Object> item, String warehouseId) {
        return ((List<Map<String, Object>>) item.get("stocks")).stream()
                .filter(s -> s.get("warehouseId").equals(warehouseId)).findFirst().orElse(null);
    }

    static List<Map<String, Object>> search(Map<String, Object> snapshot, String query, int limit) {
        String wanted = normalized(query);
        record Scored(Map<String, Object> item, int score) { }
        List<Scored> scores = new ArrayList<>();
        for (Map<String, Object> item : items(snapshot)) {
            String text = normalized(value(item.get("name")) + " " + value(item.get("variantName")) + " " + value(item.get("code")));
            int score = wanted.isEmpty() ? 1 : text.equals(wanted) ? 10000 : text.contains(wanted) ? 1000 : 0;
            if (score == 0) {
                int matches = 0;
                for (String token : wanted.split(" ")) if (text.contains(token)) matches++;
                if (matches == wanted.split(" ").length) score = 100 + matches;
            }
            if (score > 0) scores.add(new Scored(item, score));
        }
        scores.sort(Comparator.comparingInt(Scored::score).reversed()
                .thenComparing(s -> value(s.item().get("name")))
                .thenComparing(s -> value(s.item().get("variantName"))));
        return scores.stream().limit(limit).map(s -> JsonValues.<Map<String, Object>>copy(s.item())).toList();
    }

    static Map<String, Object> exact(Map<String, Object> snapshot, String text) {
        String wanted = normalized(text);
        boolean catalogue = isCatalogue(snapshot);
        // Report rows have no activity flag; the match still has to be unique, so duplicate labels stay a question.
        List<Map<String, Object>> matches = items(snapshot).stream()
                .filter(i -> catalogue || Boolean.TRUE.equals(i.get("active")))
                .filter(i -> i.get("name") != null && (normalized(i.get("name").toString()).equals(wanted)
                        || normalized(i.get("name") + " " + value(i.get("variantName"))).equals(wanted))
                        || i.get("code") != null && normalized(i.get("code").toString()).equals(wanted)).toList();
        return matches.size() == 1 ? matches.get(0) : null;
    }

    static String scope(Map<String, Object> snapshot) {
        // JSON encoding avoids collisions when a company name contains separators.
        try { return JSON.writeValueAsString(isCatalogue(snapshot)
                ? List.of("file_catalogue", snapshot.get("profileId"), snapshot.get("baseId"))
                : List.of(snapshot.get("companyId"), snapshot.get("baseId"))); }
        catch (Exception e) { throw new IllegalStateException(e); }
    }

    static boolean isCatalogue(Map<String, Object> snapshot) { return "catalogue".equals(snapshot.get("mode")); }

    static Instant orderingTime(Map<String, Object> snapshot) {
        // Import chronology is not presented as the time 1C produced the report.
        return Instant.parse(snapshot.get(isCatalogue(snapshot) ? "importedAt" : "snapshotAt").toString());
    }

    private static String value(Object value) { return value == null ? "" : value.toString(); }
}
