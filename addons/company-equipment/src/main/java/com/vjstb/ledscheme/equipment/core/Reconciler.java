package com.vjstb.ledscheme.equipment.core;

import static com.vjstb.ledscheme.equipment.EquipmentText.tr;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import static com.vjstb.ledscheme.equipment.core.JsonValues.*;

/**
 * Pure snapshot reconciliation. A stock balance is consumed once across all
 * lines mapped to the same warehouse/item; the original demand remains intact.
 */
final class Reconciler {
    private Reconciler() { }

    static Map<String, Object> check(Map<String, Object> draft, Map<String, Object> snapshot) {
        if (SnapshotData.isCatalogue(snapshot)) return checkCatalogue(draft, snapshot);
        Map<String, Object> result = EquipmentService.publicDraft(draft, snapshot);
        List<Map<String, Object>> results = new ArrayList<>();
        List<Map<String, Object>> questions = new ArrayList<>();
        Map<String, Integer> remaining = new HashMap<>();
        List<?> accepted = (List<?>) draft.getOrDefault("_acceptedShortages", List.of());
        long requestedTotal = 0;
        long selectedTotal = 0;
        long shortageTotal = 0;
        int unknownLines = 0;
        for (Map<String, Object> line : EquipmentService.lines(draft)) {
            Map<String, Object> row = copy(line);
            Integer requested = (Integer) line.get("quantity");
            row.putAll(map("requested", requested, "selectedQuantity", null, "shortageQuantity", null,
                    "availableQuantity", null, "itemName", null, "variantName", null, "code", null,
                    "warehouseName", null, "status", "ready", "candidates", List.of()));
            for (String field : SnapshotData.QUANTITIES) row.put(field, null);
            results.add(row);
            if (requested != null) requestedTotal += requested;
            String lineId = line.get("lineId").toString();
            String warehouseId = (String) line.get("warehouseId");
            if (warehouseId == null) warehouseId = (String) draft.get("primaryWarehouseId");
            row.put("warehouseId", warehouseId);
            Map<String, Object> warehouse = SnapshotData.warehouse(snapshot, warehouseId);
            Map<String, Object> item = SnapshotData.item(snapshot, line);
            boolean unresolved = false;
            if (item == null || !Boolean.TRUE.equals(item.get("active"))) {
                List<Map<String, Object>> candidates = SnapshotData.search(snapshot, line.get("text").toString(), 20);
                row.put("candidates", candidates);
                row.put("status", "needs_item");
                Map<String, Object> q = question(draft, "choose_item", List.of(lineId),
                        item == null ? tr("check.chooseExactItem", line.get("text")) : tr("check.inactiveItem"));
                q.put("candidates", candidates);
                questions.add(q);
                unresolved = true;
            } else {
                row.putAll(map("itemName", item.get("name"), "variantName", item.get("variantName"), "code", item.get("code")));
            }
            if (requested == null) {
                if (!unresolved) row.put("status", "needs_quantity");
                questions.add(question(draft, "quantity", List.of(lineId), tr("check.quantity", line.get("text"))));
                unresolved = true;
            }
            if (warehouse == null) {
                if (!unresolved) row.put("status", "needs_warehouse");
                Map<String, Object> q = question(draft, "warehouse", List.of(lineId), tr("check.chooseWarehouse"));
                q.put("warehouses", copy(SnapshotData.warehouses(snapshot)));
                questions.add(q);
                unresolved = true;
            } else row.put("warehouseName", warehouse.get("name"));
            if (unresolved) { unknownLines++; continue; }

            Map<String, Object> stock = SnapshotData.stock(item, warehouseId);
            Integer available = stock == null ? null : (Integer) stock.get("availableQuantity");
            if (stock != null) for (String field : SnapshotData.QUANTITIES) row.put(field, stock.get(field));
            if (available == null) {
                row.put("status", "unknown_stock");
                Map<String, Object> q = question(draft, "unknown_stock", List.of(lineId),
                        tr("check.unknownStock"));
                q.put("warehouses", alternativeWarehouses(snapshot, item, warehouseId));
                questions.add(q);
                unknownLines++;
                continue;
            }
            String key = warehouseId + "/" + target(item);
            int balance = remaining.getOrDefault(key, available);
            int selected = Math.min(requested, balance);
            remaining.put(key, balance - selected);
            int shortage = requested - selected;
            row.put("selectedQuantity", selected);
            row.put("shortageQuantity", shortage);
            selectedTotal += selected;
            shortageTotal += shortage;
            if (shortage > 0) {
                boolean acknowledged = accepted.contains(lineId);
                row.put("status", acknowledged ? "shortage_accepted" : "shortage");
                if (!acknowledged) {
                    Map<String, Object> q = question(draft, "shortage", List.of(lineId),
                            tr("check.shortage", shortage, line.get("text")));
                    q.put("requested", requested);
                    q.put("selectedQuantity", selected);
                    q.put("shortageQuantity", shortage);
                    q.put("warehouses", alternativeWarehouses(snapshot, item, warehouseId));
                    questions.add(q);
                }
            }
        }
        if (results.isEmpty()) questions.add(question(draft, "quantity", List.of(), tr("check.emptyDemand")));
        result.put("lines", results);
        result.put("questions", questions);
        result.put("complete", questions.isEmpty());
        result.put("totals", map("requested", requestedTotal, "selectedQuantity", selectedTotal,
                "shortageQuantity", shortageTotal, "unknownLines", unknownLines));
        result.put("warnings", "current".equals(snapshot.get("availabilityBasis"))
                ? List.of(tr("check.currentStock")) : List.of());
        result.put("reservationPerformed", false);
        return result;
    }

    /**
     * A flat report has no warehouses and no project period, so its "free" column is only an
     * orientation: coverage is computed from it and clearly marked as approximate. Nothing here
     * blocks the engineer; shortages can be accepted like in a verified snapshot.
     */
    private static Map<String, Object> checkCatalogue(Map<String, Object> draft, Map<String, Object> snapshot) {
        Map<String, Object> result = EquipmentService.publicDraft(draft, snapshot);
        List<Map<String, Object>> results = new ArrayList<>();
        List<Map<String, Object>> questions = new ArrayList<>();
        Map<String, Integer> remaining = new HashMap<>();
        List<?> accepted = (List<?>) draft.getOrDefault("_acceptedShortages", List.of());
        long requestedTotal = 0, selectedTotal = 0, shortageTotal = 0;
        int unknownLines = 0;
        for (Map<String, Object> line : EquipmentService.lines(draft)) {
            Map<String, Object> row = copy(line);
            Integer requested = (Integer) line.get("quantity");
            if (requested != null) requestedTotal += requested;
            row.putAll(map("requested", requested, "selectedQuantity", null, "shortageQuantity", null,
                    "availableQuantity", null, "itemName", null, "variantName", null, "code", null,
                    "warehouseId", null, "warehouseName", null, "status", "reference_only", "candidates", List.of(),
                    "identityKind", "file_row", "sourceRow", null, "sourceName", snapshot.get("source") instanceof Map<?, ?> source ? source.get("name") : null,
                    "sourceSheet", snapshot.get("source") instanceof Map<?, ?> source ? source.get("sheet") : null,
                    "reportedQuantities", null, "reportFreeQuantity", null, "availabilityVerified", false, "approximate", true));
            for (String field : SnapshotData.QUANTITIES) row.put(field, null);
            results.add(row);
            String lineId = line.get("lineId").toString();
            Map<String, Object> item = SnapshotData.item(snapshot, line);
            if (item == null) {
                List<Map<String, Object>> candidates = SnapshotData.search(snapshot, line.get("text").toString(), 20);
                row.put("status", "needs_item");
                row.put("candidates", candidates);
                Map<String, Object> q = question(draft, "choose_item", List.of(lineId),
                        tr("check.chooseCatalogueRow", line.get("text")));
                q.put("candidates", candidates);
                questions.add(q);
                unknownLines++;
            } else {
                row.put("itemName", item.get("name"));
                for (String field : List.of("code", "variantName", "sourceRow", "sourceName", "sourceSheet", "reportedQuantities", "issues", "duplicateCount", "duplicateGroupId"))
                    row.put(field, copy(item.get(field)));
                Object free = object(item.get("reportedQuantities"), "reportedQuantities").get("free");
                row.put("reportFreeQuantity", free);
                if (item.get("groupPath") instanceof List<?> path && !path.isEmpty()) {
                    row.put("groupPath", copy(path));
                    // Hierarchy belongs in groupPath; it is not evidence of an actual warehouse.
                }
                String reportWarehouse = item.get("reportedWarehouse") instanceof String w ? w : "";
                String desiredWarehouse = line.get("warehouseLabel") instanceof String w ? w : "";
                if (!reportWarehouse.isBlank()) row.put("warehouseName", reportWarehouse);
                if (!desiredWarehouse.isBlank()) {
                    row.put("warehouseName", desiredWarehouse);
                    if (!desiredWarehouse.equals(reportWarehouse)) free = null;
                }
                if (requested != null) {
                    if (!(free instanceof Number number)) {
                        row.put("status", "unknown_stock");
                        unknownLines++;
                    } else {
                        // A negative or fractional report value never turns into extra stock.
                        int available = (int) Math.max(0, Math.min(Integer.MAX_VALUE, Math.floor(number.doubleValue())));
                        String key = item.get("itemId").toString();
                        int balance = remaining.getOrDefault(key, available);
                        int selected = Math.min(requested, balance);
                        remaining.put(key, balance - selected);
                        int shortage = requested - selected;
                        row.put("availableQuantity", available);
                        row.put("selectedQuantity", selected);
                        row.put("shortageQuantity", shortage);
                        selectedTotal += selected;
                        shortageTotal += shortage;
                        if (shortage == 0) row.put("status", "approx_ready");
                        else {
                            boolean acknowledged = accepted.contains(lineId);
                            row.put("status", acknowledged ? "approx_shortage_accepted" : "approx_shortage");
                            if (!acknowledged) {
                                Map<String, Object> q = question(draft, "shortage", List.of(lineId),
                                        tr("check.shortage", shortage, line.get("text")));
                                q.put("requested", requested);
                                q.put("selectedQuantity", selected);
                                q.put("shortageQuantity", shortage);
                                q.put("warehouses", List.of());
                                questions.add(q);
                            }
                        }
                    }
                }
            }
            if (requested == null) {
                if (item != null) row.put("status", "needs_quantity");
                questions.add(question(draft, "quantity", List.of(lineId), tr("check.requestedQuantity", line.get("text"))));
                unknownLines++;
            }
        }
        if (results.isEmpty()) questions.add(question(draft, "quantity", List.of(), tr("check.emptyLines")));
        result.put("lines", results);
        result.put("questions", questions);
        result.put("complete", questions.isEmpty());
        result.put("approximate", true);
        result.put("availabilityVerified", false);
        result.put("reservationPerformed", false);
        result.put("totals", map("requested", requestedTotal, "selectedQuantity", selectedTotal,
                "shortageQuantity", shortageTotal, "unknownLines", unknownLines));
        result.put("warnings", List.of(
                tr("check.referenceOnly"),
                tr("check.reportedQuantities"),
                tr("check.importTime")));
        return result;
    }

    private static Map<String, Object> sourceQuestion(Map<String, Object> draft, String type,
            List<String> lineIds, String message) {
        Map<String, Object> q = question(draft, type, lineIds, message);
        q.put("resolvable", false);
        q.put("requiredAction", "import_verified_snapshot");
        return q;
    }

    private static Map<String, Object> question(Map<String, Object> draft, String type,
            List<String> lineIds, String message) {
        String key = draft.get("draftId") + "/" + draft.get("snapshotId") + "/" + draft.get("draftRevision")
                + "/" + type + "/" + String.join("/", lineIds);
        String id = UUID.nameUUIDFromBytes(key.getBytes(StandardCharsets.UTF_8)).toString();
        return map("questionId", id, "type", type, "lineIds", lineIds,
                "snapshotId", draft.get("snapshotId"), "draftRevision", draft.get("draftRevision"), "message", message,
                "resolvable", true);
    }

    private static List<Map<String, Object>> alternativeWarehouses(Map<String, Object> snapshot,
            Map<String, Object> item, String currentWarehouse) {
        List<Map<String, Object>> choices = new ArrayList<>();
        for (Map<String, Object> warehouse : SnapshotData.warehouses(snapshot)) {
            if (warehouse.get("warehouseId").equals(currentWarehouse)) continue;
            Map<String, Object> stock = SnapshotData.stock(item, warehouse.get("warehouseId").toString());
            Map<String, Object> choice = copy(warehouse);
            choice.put("availableQuantity", stock == null ? null : stock.get("availableQuantity"));
            choices.add(choice);
        }
        return choices;
    }
}
