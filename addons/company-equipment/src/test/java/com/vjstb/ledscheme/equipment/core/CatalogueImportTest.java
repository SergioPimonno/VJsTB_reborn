package com.vjstb.ledscheme.equipment.core;

import java.math.BigDecimal;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import static org.junit.jupiter.api.Assertions.*;
import static com.vjstb.ledscheme.equipment.core.JsonValues.*;

/**
 * Flat company reports can contain duplicates, totals, negative balances and
 * no warehouse or 1C identity. These synthetic examples prevent such imports
 * from accidentally becoming an availability promise or a permanent mapping.
 */
class CatalogueImportTest {
    @TempDir Path directory;

    @Test void preservesSignedBalancesAndUnknownMetadataAcrossRestart() {
        EquipmentService service = service();
        var input = input(List.of(row(2, "A", "  Synthetic device", -2),
                map("sourceRow", 3, "article", null, "name", null, "total", new BigDecimal("2.5"))));
        var metadata = service.call("equipment.catalog.import", input);
        assertEquals("catalogue", metadata.get("mode"));
        assertEquals("file_row", metadata.get("identityKind"));
        assertEquals("test-profile", metadata.get("profileId"));
        assertFalse((Boolean) metadata.get("complete"));
        assertTrue((Boolean) metadata.get("sourceComplete"));
        assertNull(metadata.get("project"));
        assertNull(metadata.get("period"));
        assertNull(metadata.get("snapshotAt"));
        assertNotNull(metadata.get("importedAt"));
        assertEquals(List.of(), metadata.get("warehouses"));
        var all = search(new EquipmentService(directory), metadata, "");
        var named = all.stream().filter(i -> Integer.valueOf(2).equals(i.get("sourceRow"))).findFirst().orElseThrow();
        assertEquals("  Synthetic device", named.get("name"));
        assertEquals(-2, object(named.get("reportedQuantities"), "counts").get("free"));
        assertNull(named.get("active"));
        assertNull(named.get("unit"));
        assertEquals(List.of(), named.get("stocks"));
        assertTrue(((List<?>) named.get("issues")).contains("negative_free_balance"));
        var unnamed = all.stream().filter(i -> Integer.valueOf(3).equals(i.get("sourceRow"))).findFirst().orElseThrow();
        assertNull(unnamed.get("name"));
        assertTrue(((List<?>) unnamed.get("issues")).contains("missing_name"));
        assertEquals(new BigDecimal("2.5"), object(unnamed.get("reportedQuantities"), "counts").get("total"));
        assertEquals(metadata, service.call("equipment.catalog.import", input));
    }

    @Test void duplicateLabelsRemainDistinctFileRowsAndNeverAutoSelect() {
        var service = service();
        var metadata = service.call("equipment.catalog.import", input(List.of(row(2, "A", "Synthetic device", 3), row(8, "A", "Synthetic device", 3))));
        var found = search(service, metadata, "Synthetic device");
        assertEquals(2, found.size());
        assertNotEquals(found.get(0).get("itemId"), found.get(1).get("itemId"));
        assertEquals(2, found.get(0).get("duplicateCount"));
        assertEquals(found.get(0).get("duplicateGroupId"), found.get(1).get("duplicateGroupId"));
        var draft = create(service, metadata, line(null, 1));
        assertNull(lines(draft).get(0).get("itemId"));
        var question = question(check(service, draft), "choose_item");
        assertEquals(2, EquipmentService.maps(question.get("candidates")).size());
    }

    @Test void explicitRowChoiceWorksWithoutInventingActivityOrAvailability() {
        var service = service();
        var metadata = service.call("equipment.catalog.import", input(List.of(row(2, "A", "Synthetic device", 100))));
        var draft = create(service, metadata, line(null, null));
        var choice = search(service, metadata, "Synthetic device").get(0);
        draft = resolve(service, draft, question(check(service, draft), "choose_item"), map("itemId", choice.get("itemId"), "quantity", 4));
        var check = check(service, draft);
        var row = lines(check).get(0);
        assertFalse((Boolean) check.get("complete"));
        assertFalse((Boolean) check.get("availabilityVerified"));
        assertFalse((Boolean) check.get("reservationPerformed"));
        assertEquals("reference_only", row.get("status"));
        assertEquals(4, row.get("requested"));
        assertEquals(100, row.get("reportFreeQuantity"));
        for (String key : List.of("selectedQuantity", "shortageQuantity", "availableQuantity", "stockQuantity", "warehouseId")) assertNull(row.get(key), key);
        assertNull(object(check.get("totals"), "totals").get("selectedQuantity"));
        for (String type : List.of("source_context", "warehouse", "identity", "unit")) {
            var q = question(check, type);
            assertEquals(false, q.get("resolvable"));
            assertEquals("import_verified_snapshot", q.get("requiredAction"));
        }
    }

    @Test void cannotAcknowledgeMissingSourceContextAsVerifiedAvailability() {
        var service = service();
        var metadata = service.call("equipment.catalog.import", input(List.of(row(2, "A", "Synthetic device", 3))));
        var draft = create(service, metadata, line(search(service, metadata, "").get(0).get("itemId"), 2));
        var q = question(check(service, draft), "source_context");
        assertCode("source_data_required", () -> resolve(service, draft, q, map("acceptShortage", true)));
        assertEquals(draft.get("draftRevision"), service.call("equipment.draft.get", map("draftId", draft.get("draftId"))).get("draftRevision"));
    }

    @Test void repeatedSourceRowAndNonnumericCellsRejectImportWithoutPartialState() {
        var service = service();
        assertCode("invalid_catalogue", () -> service.call("equipment.catalog.import", input(List.of(row(2, "A", "One", 1), row(2, "B", "Two", 2)))));
        var raw = row(3, "A", "One", 1);
        raw.put("free", "unknown");
        assertCode("invalid_catalogue", () -> service.call("equipment.catalog.import", input(List.of(raw))));
        assertEquals(List.of(), service.call("equipment.context", Map.of()).get("snapshots"));
    }

    @Test void sameFileRowsHaveStableLocalIdentityButDifferentFilesDoNot() {
        var service = service();
        var first = service.call("equipment.catalog.import", input(List.of(row(2, "A", "One", 1))));
        var second = service.call("equipment.catalog.import", input(List.of(row(2, "A", "One", 1))));
        assertEquals(first.get("baseId"), second.get("baseId"));
        assertNotEquals(first.get("snapshotId"), second.get("snapshotId"));
        assertEquals(search(service, first, "").get(0).get("itemId"), search(service, second, "").get(0).get("itemId"));
        var different = input(List.of(row(2, "A", "One", 1)));
        object(different.get("source"), "source");
        different.put("source", map("name", "synthetic-report.xlsx", "sha256", "b".repeat(64), "sheet", "Sheet1"));
        var third = service.call("equipment.catalog.import", different);
        assertNotEquals(search(service, first, "").get(0).get("itemId"), search(service, third, "").get(0).get("itemId"));
    }

    @Test void persistentMappingCannotBeCreatedFromFileRowOnAnyMutationPath() {
        var service = service();
        var metadata = service.call("equipment.catalog.import", input(List.of(row(2, "A", "Synthetic device", 3))));
        var itemId = search(service, metadata, "").get(0).get("itemId");
        var create = mutation(map("snapshotId", metadata.get("snapshotId"), "lines", List.of(line(itemId, 2)), "rememberMapping", true, "confirmedByEngineer", true));
        assertCode("unverified_identity", () -> service.call("equipment.draft.create", create));
        var draft = create(service, metadata, line(null, 2));
        var q = question(check(service, draft), "choose_item");
        assertCode("unverified_identity", () -> resolve(service, draft, q, map("itemId", itemId, "rememberMapping", true)));
        assertNull(lines(service.call("equipment.draft.get", map("draftId", draft.get("draftId")))).get(0).get("itemId"));
        assertCode("unverified_identity", () -> service.call("equipment.draft.update", mutation(map("draftId", draft.get("draftId"), "draftRevision", draft.get("draftRevision"), "rememberMapping", true, "confirmedByEngineer", true))));
    }

    @Test void refreshUsesImportChronologyAndRejectsAnotherProfile() {
        var service = service();
        var first = service.call("equipment.catalog.import", input(List.of(row(2, "A", "Synthetic device", 3))));
        var draft = create(service, first, line(null, 2));
        var nextInput = input(List.of(row(2, "A", "Synthetic device", 4)));
        nextInput.put("snapshotAt", "2020-01-01T00:00:00Z");
        var newer = service.call("equipment.catalog.import", nextInput);
        var updated = service.call("equipment.draft.update", mutation(map("draftId", draft.get("draftId"), "draftRevision", draft.get("draftRevision"), "snapshotId", newer.get("snapshotId"))));
        assertEquals(newer.get("snapshotId"), updated.get("snapshotId"));
        assertNull(updated.get("project"));
        var otherInput = input(List.of(row(2, "A", "Synthetic device", 4)));
        otherInput.put("profileId", "another-profile");
        var other = service.call("equipment.catalog.import", otherInput);
        assertCode("snapshot_context_mismatch", () -> service.call("equipment.draft.update", mutation(map("draftId", updated.get("draftId"), "draftRevision", updated.get("draftRevision"), "snapshotId", other.get("snapshotId")))));
        var snapshots = EquipmentService.maps(service.call("equipment.context", Map.of()).get("snapshots"));
        assertEquals(other.get("snapshotId"), snapshots.get(0).get("snapshotId"));
    }

    @Test void strictSnapshotImportCannotBeBypassedWithCataloguePayload() {
        var snapshot = CatalogData.fromImport(input(List.of(row(2, "A", "One", 2))));
        assertCode("invalid_snapshot", () -> service().call("equipment.snapshot.import", mutation(map("snapshot", snapshot))));
        snapshot.put("mode", "project");
        snapshot.put("complete", true);
        assertCode("invalid_snapshot", () -> service().call("equipment.snapshot.import", mutation(map("snapshot", snapshot))));
    }

    @Test void persistedCatalogueCannotAcquireFakeWarehouseOrActiveFlag() throws Exception {
        var service = service();
        service.call("equipment.catalog.import", input(List.of(row(2, "A", "One", 2))));
        Path file = directory.resolve("equipment-state.json");
        var state = object(JSON.readValue(file.toFile(), Object.class), "state");
        var snapshots = object(state.get("snapshots"), "snapshots");
        var snapshot = object(snapshots.values().iterator().next(), "snapshot");
        EquipmentService.maps(snapshot.get("items")).get(0).put("active", true);
        snapshots.put(snapshot.get("snapshotId").toString(), snapshot);
        state.put("snapshots", snapshots);
        Files.write(file, JSON.writeValueAsBytes(state));
        byte[] corrupted = Files.readAllBytes(file);
        assertCode("storage_unavailable", () -> service.call("equipment.context", Map.of()));
        assertArrayEquals(corrupted, Files.readAllBytes(file));
    }

    private EquipmentService service() { return new EquipmentService(directory); }
    private static Map<String, Object> input(List<Map<String, Object>> rows) {
        return mutation(map("profileId", "test-profile", "source", map("name", "synthetic-report.xlsx", "sha256", "a".repeat(64), "sheet", "Sheet1"), "rows", rows));
    }
    private static Map<String, Object> row(int row, String article, String name, int free) {
        return map("sourceRow", row, "article", article, "name", name, "total", 10, "repair", null, "onHand", null, "inUse", null, "reserved", 1, "free", free);
    }
    private static Map<String, Object> line(Object item, Integer quantity) {
        return map("lineId", "one", "text", "Synthetic device", "quantity", quantity, "unit", "pcs", "itemId", item, "sourceKey", "synthetic:key", "sourceIds", List.of("synthetic:source"));
    }
    private static Map<String, Object> create(EquipmentService service, Map<String, Object> metadata, Map<String, Object> line) {
        return service.call("equipment.draft.create", mutation(map("snapshotId", metadata.get("snapshotId"), "lines", List.of(line))));
    }
    private static List<Map<String, Object>> search(EquipmentService service, Map<String, Object> metadata, String text) {
        return EquipmentService.maps(service.call("equipment.search", map("snapshotId", metadata.get("snapshotId"), "query", text)).get("items"));
    }
    private static List<Map<String, Object>> lines(Map<String, Object> value) { return EquipmentService.maps(value.get("lines")); }
    private static Map<String, Object> check(EquipmentService service, Map<String, Object> draft) { return service.call("equipment.draft.check", map("draftId", draft.get("draftId"))); }
    private static Map<String, Object> question(Map<String, Object> check, String type) {
        return EquipmentService.maps(check.get("questions")).stream().filter(q -> type.equals(q.get("type"))).findFirst().orElseThrow();
    }
    private static Map<String, Object> resolve(EquipmentService service, Map<String, Object> draft, Map<String, Object> question, Map<String, Object> answer) {
        return service.call("equipment.draft.resolve", mutation(map("draftId", draft.get("draftId"), "draftRevision", draft.get("draftRevision"), "questionId", question.get("questionId"), "confirmedByEngineer", true, "answer", answer)));
    }
    private static Map<String, Object> mutation(Map<String, Object> params) { params.put("mutationId", UUID.randomUUID().toString()); return params; }
    private static void assertCode(String code, org.junit.jupiter.api.function.Executable action) { assertEquals(code, assertThrows(EquipmentException.class, action).code()); }
}
