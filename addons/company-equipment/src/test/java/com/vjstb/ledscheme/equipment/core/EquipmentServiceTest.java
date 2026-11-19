package com.vjstb.ledscheme.equipment.core;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import static org.junit.jupiter.api.Assertions.*;
import static com.vjstb.ledscheme.equipment.core.JsonValues.*;

/**
 * The same stock must never satisfy two independent dictated lines, and an AI
 * suggestion must not become an engineer's decision by accident. These tests
 * exercise persisted public calls rather than duplicating the calculation.
 */
class EquipmentServiceTest {
    private static final String BASE = "8c7e3620-9f65-4b85-b4c7-13977550c211";
    private static final String SNAPSHOT = "00000000-0000-4000-8000-000000000001";
    private static final String W1 = "00000000-0000-4000-8000-000000000011";
    private static final String W2 = "00000000-0000-4000-8000-000000000012";
    private static final String ITEM = "11111111-1111-4111-8111-111111111111";
    private static final String CABLE10 = "22222222-2222-4222-8222-222222222222";
    private static final String CABLE20 = "33333333-3333-4333-8333-333333333333";
    @TempDir Path directory;

    @Test void aggregatesSameTargetBeforeAllocatingAndPreservesEverySource() {
        EquipmentService service = seeded();
        Map<String, Object> draft = draft(service, W1, List.of(line("one", ITEM, 2), line("two", ITEM, 2)));
        Map<String, Object> result = check(service, draft);
        assertFalse((Boolean) result.get("complete"));
        var rows = rows(result);
        assertEquals(2, rows.get(0).get("selectedQuantity"));
        assertEquals(1, rows.get(1).get("selectedQuantity"));
        assertEquals(1, rows.get(1).get("shortageQuantity"));
        assertEquals(2, rows.get(1).get("requested"));
        assertEquals(List.of("source:two"), rows.get(1).get("sourceIds"));
        assertEquals(3, object(result.get("totals"), "totals").get("selectedQuantity"));
        assertEquals("shortage", question(result, "shortage").get("type"));
    }

    @Test void treatsAvailableAsAuthoritativeAndDoesNotSubtractRepairTwice() {
        EquipmentService service = seeded();
        var result = check(service, draft(service, W1, List.of(line("one", ITEM, 3))));
        assertTrue((Boolean) result.get("complete"));
        assertEquals(3, rows(result).get(0).get("selectedQuantity"));
        assertEquals(1, rows(result).get(0).get("repairQuantity"));
        assertEquals(1, rows(result).get(0).get("busyQuantity"));
    }

    @Test void unknownStockRemainsNullButAnExplicitZeroProducesShortage() {
        var snapshot = fixture();
        stocks(snapshot, ITEM).get(0).put("availableQuantity", null);
        stocks(snapshot, CABLE10).get(0).put("availableQuantity", 0);
        EquipmentService service = seeded(snapshot);
        var result = check(service, draft(service, W1, List.of(line("unknown", ITEM, 2), line("zero", CABLE10, 2))));
        assertNull(rows(result).get(0).get("selectedQuantity"));
        assertNull(rows(result).get(0).get("shortageQuantity"));
        assertEquals("unknown_stock", rows(result).get(0).get("status"));
        assertEquals(0, rows(result).get(1).get("selectedQuantity"));
        assertEquals(2, rows(result).get(1).get("shortageQuantity"));
        assertFalse((Boolean) result.get("complete"));
    }

    @Test void missingWarehouseBalanceIsUnknownRatherThanZero() {
        var snapshot = fixture();
        stocks(snapshot, ITEM).remove(0);
        EquipmentService service = seeded(snapshot);
        var result = check(service, draft(service, W1, List.of(line("one", ITEM, 1))));
        assertEquals("unknown_stock", rows(result).get(0).get("status"));
        assertNull(rows(result).get(0).get("availableQuantity"));
    }

    @Test void requiresPrimaryWarehouseAndDoesNotChooseFirstInCatalog() {
        EquipmentService service = seeded();
        var draft = draft(service, null, List.of(line("one", ITEM, 1)));
        var result = check(service, draft);
        assertNull(result.get("primaryWarehouseId"));
        assertNull(rows(result).get(0).get("warehouseId"));
        var resolved = resolve(service, draft, question(result, "warehouse"), map("warehouseId", W2));
        assertEquals(W2, resolved.get("primaryWarehouseId"));
        assertTrue((Boolean) check(service, resolved).get("complete"));
    }

    @Test void ambiguousNamesRemainCandidatesUntilEngineerConfirmsVariant() {
        EquipmentService service = seeded();
        var line = line("cable", null, 5);
        line.put("text", "Кабель EtherCON");
        var draft = draft(service, W1, List.of(line));
        var result = check(service, draft);
        var q = question(result, "choose_item");
        assertEquals(2, EquipmentService.maps(q.get("candidates")).size());
        var params = mutation(map("draftId", draft.get("draftId"), "draftRevision", draft.get("draftRevision"),
                "questionId", q.get("questionId"), "answer", map("itemId", CABLE20)));
        assertCode("engineer_confirmation_required", () -> service.call("equipment.draft.resolve", params));
        params.put("confirmedByEngineer", true);
        var resolved = service.call("equipment.draft.resolve", params);
        assertEquals(CABLE20, rows(resolved).get(0).get("itemId"));
        assertTrue((Boolean) check(service, resolved).get("complete"));
    }

    @Test void recognizesOnlyUniqueExactNameWithoutGuessingOtherCandidates() {
        EquipmentService service = seeded();
        var line = line("controller", null, 1);
        line.put("text", "novastar mctrl4k");
        var draft = draft(service, W1, List.of(line));
        assertEquals(ITEM, rows(draft).get(0).get("itemId"));
        assertTrue((Boolean) check(service, draft).get("complete"));
    }

    @Test void acceptsShortageWithoutReducingRequestedAndRefreshRequiresReconfirmation() {
        EquipmentService service = seeded();
        var draft = draft(service, W1, List.of(line("one", ITEM, 4)));
        var result = check(service, draft);
        draft = resolve(service, draft, question(result, "shortage"), map("acceptShortage", true));
        result = check(service, draft);
        assertTrue((Boolean) result.get("complete"));
        assertEquals("shortage_accepted", rows(result).get(0).get("status"));
        assertEquals(4, rows(result).get(0).get("requested"));
        assertEquals(1, rows(result).get(0).get("shortageQuantity"));
        var newer = fixture();
        newer.put("snapshotId", UUID.randomUUID().toString());
        newer.put("snapshotAt", "2026-11-17T19:00:00Z");
        importSnapshot(service, newer);
        draft = update(service, draft, map("snapshotId", newer.get("snapshotId")));
        result = check(service, draft);
        assertFalse((Boolean) result.get("complete"));
        assertEquals("shortage", rows(result).get(0).get("status"));
    }

    @Test void rejectsStaleRevisionAndStaleQuestionsWithoutWriting() {
        EquipmentService service = seeded();
        var draft = draft(service, W1, List.of(line("one", ITEM, 4)));
        var oldQuestion = question(check(service, draft), "shortage");
        var updated = update(service, draft, map("primaryWarehouseId", W2));
        assertCode("draft_revision_conflict", () -> update(service, draft, map("primaryWarehouseId", W1)));
        assertCode("question_stale", () -> resolve(service, updated, oldQuestion, map("acceptShortage", true)));
        assertEquals(W2, service.call("equipment.draft.get", map("draftId", draft.get("draftId"))).get("primaryWarehouseId"));
    }

    @Test void retriesSurviveRestartAndCannotReuseMutationIdForDifferentPayload() {
        EquipmentService service = seeded();
        var params = mutation(map("snapshotId", SNAPSHOT, "primaryWarehouseId", W1));
        var first = service.call("equipment.draft.create", params);
        EquipmentService reopened = new EquipmentService(directory);
        assertEquals(first, reopened.call("equipment.draft.create", params));
        assertEquals(1, EquipmentService.maps(reopened.call("equipment.context", Map.of()).get("drafts")).size());
        var different = copy(params);
        different.put("primaryWarehouseId", W2);
        assertCode("mutation_conflict", () -> reopened.call("equipment.draft.create", different));
    }

    @Test void incompleteOrConflictingSnapshotCannotReplaceAcceptedEvidence() {
        EquipmentService service = seeded();
        var incomplete = fixture();
        incomplete.put("snapshotId", UUID.randomUUID().toString());
        incomplete.put("complete", false);
        assertCode("incomplete_snapshot", () -> importSnapshot(service, incomplete));
        var conflict = fixture();
        stocks(conflict, ITEM).get(0).put("availableQuantity", 2);
        assertCode("snapshot_conflict", () -> importSnapshot(service, conflict));
        assertEquals(1, EquipmentService.maps(service.call("equipment.context", Map.of()).get("snapshots")).size());
        var checked = check(service, draft(service, W1, List.of(line("one", ITEM, 4))));
        assertEquals(3, rows(checked).get(0).get("availableQuantity"));
    }

    @Test void savedMappingIsIsolatedByCompanyAndBase() {
        EquipmentService service = seeded();
        var chosen = line("chosen", CABLE20, 2);
        chosen.put("sourceKey", "same-source-key");
        var chosenDraft = draft(service, W1, List.of(chosen));
        update(service, chosenDraft, map("rememberMapping", true));
        var unmapped = line("again", null, 2);
        unmapped.put("text", "неопределённый кабель");
        unmapped.put("sourceKey", "same-source-key");
        var repeated = draft(service, W1, List.of(unmapped));
        assertEquals(CABLE20, rows(repeated).get(0).get("itemId"));
        var other = fixture();
        other.put("companyId", "another-company");
        other.put("snapshotId", UUID.randomUUID().toString());
        importSnapshot(service, other);
        var foreign = service.call("equipment.draft.create", mutation(map("snapshotId", other.get("snapshotId"),
                "primaryWarehouseId", W1, "lines", List.of(unmapped))));
        assertNull(rows(foreign).get(0).get("itemId"));
        assertFalse((Boolean) check(service, foreign).get("complete"));
        assertCode("snapshot_context_mismatch", () -> update(service, repeated, map("snapshotId", other.get("snapshotId"))));
    }

    @Test void unknownQuantityProducesQuestionAndResolutionPersists() {
        EquipmentService service = seeded();
        var draft = draft(service, W1, List.of(line("one", ITEM, null)));
        var result = check(service, draft);
        assertNull(rows(result).get(0).get("requested"));
        var resolved = resolve(service, draft, question(result, "quantity"), map("quantity", 2));
        assertEquals(2, rows(new EquipmentService(directory).call("equipment.draft.get", map("draftId", draft.get("draftId")))).get(0).get("quantity"));
        assertTrue((Boolean) check(service, resolved).get("complete"));
    }

    @Test void corruptStorageIsNotOverwrittenWithEmptyState() throws Exception {
        seeded();
        Path file = directory.resolve("equipment-state.json");
        Files.writeString(file, "{broken");
        EquipmentService reopened = new EquipmentService(directory);
        assertCode("storage_unavailable", () -> importSnapshot(reopened, fixture()));
        assertEquals("{broken", Files.readString(file));
    }

    @Test void rejectsDuplicateTargetsAndFractionalOrNegativeBalances() {
        EquipmentService service = new EquipmentService(directory);
        var duplicate = fixture();
        items(duplicate).add(copy(items(duplicate).get(0)));
        assertCode("invalid_snapshot", () -> importSnapshot(service, duplicate));
        var fractional = fixture();
        stocks(fractional, ITEM).get(0).put("availableQuantity", 1.5);
        assertCode("invalid_argument", () -> importSnapshot(service, fractional));
        var negative = fixture();
        stocks(negative, ITEM).get(0).put("repairQuantity", -1);
        assertCode("invalid_argument", () -> importSnapshot(service, negative));
    }

    @Test void changingSelectionsThroughUpdateAlsoRequiresEngineerConfirmation() {
        EquipmentService service = seeded();
        var draft = draft(service, W1, List.of(line("one", ITEM, 2)));
        var warehouseChange = mutation(map("draftId", draft.get("draftId"), "draftRevision", draft.get("draftRevision"),
                "primaryWarehouseId", W2));
        assertCode("engineer_confirmation_required", () -> service.call("equipment.draft.update", warehouseChange));
        var replacement = line("one", CABLE20, 2);
        var itemChange = mutation(map("draftId", draft.get("draftId"), "draftRevision", draft.get("draftRevision"),
                "lines", List.of(replacement)));
        assertCode("engineer_confirmation_required", () -> service.call("equipment.draft.update", itemChange));
        var quantityOnly = line("one", ITEM, 3);
        var changed = service.call("equipment.draft.update", mutation(map("draftId", draft.get("draftId"),
                "draftRevision", draft.get("draftRevision"), "lines", List.of(quantityOnly))));
        assertEquals(3, rows(changed).get(0).get("quantity"));
        assertEquals(W1, changed.get("primaryWarehouseId"));
    }

    @Test void oneOffSubstitutionDoesNotOverwriteMappingAndReplacementIsSeparateChoice() {
        EquipmentService service = seeded();
        var selected = line("one", ITEM, 1);
        selected.put("sourceKey", "source-model");
        var original = draft(service, W1, List.of(selected));
        original = update(service, original, map("rememberMapping", true));
        var substitute = copy(selected);
        substitute.put("itemId", CABLE20);
        var substituted = update(service, original, map("lines", List.of(substitute)));
        var unselected = line("future", null, 1);
        unselected.put("text", "Исходная модель");
        unselected.put("sourceKey", "source-model");
        assertEquals(ITEM, rows(draft(service, W1, List.of(unselected))).get(0).get("itemId"));
        assertCode("mapping_conflict", () -> update(service, substituted, map("rememberMapping", true)));
        update(service, substituted, map("rememberMapping", true, "replaceMapping", true));
        assertEquals(CABLE20, rows(draft(service, W1, List.of(unselected))).get(0).get("itemId"));
    }

    @Test void explicitMappingFilterRemembersOnlyChosenRowsAndRejectsContradictions() {
        EquipmentService service = seeded();
        var first = line("one", ITEM, 1); first.put("sourceKey", "model-one");
        var second = line("two", CABLE20, 1); second.put("sourceKey", "model-two");
        var selected = draft(service, W1, List.of(first, second));
        update(service, selected, map("rememberMapping", true, "rememberMappingLineIds", List.of("one")));
        var unknown1 = line("again-one", null, 1); unknown1.put("sourceKey", "model-one");
        var unknown2 = line("again-two", null, 1); unknown2.put("sourceKey", "model-two");
        var repeated = draft(service, W1, List.of(unknown1, unknown2));
        assertEquals(ITEM, rows(repeated).get(0).get("itemId"));
        assertNull(rows(repeated).get(1).get("itemId"));
        second.put("sourceKey", "model-one");
        var conflicting = draft(service, W1, List.of(first, second));
        assertCode("mapping_conflict", () -> update(service, conflicting, map("rememberMapping", true, "replaceMapping", true)));
    }

    @Test void knownCategoryCannotExceedStockButOverlappingCategoriesAreNotSummed() {
        EquipmentService service = new EquipmentService(directory);
        var impossible = fixture();
        stocks(impossible, ITEM).get(0).put("availableQuantity", 6);
        assertCode("invalid_snapshot", () -> importSnapshot(service, impossible));
        var overlap = fixture();
        stocks(overlap, ITEM).get(0).put("repairQuantity", 4);
        stocks(overlap, ITEM).get(0).put("busyQuantity", 4);
        importSnapshot(service, overlap);
        assertEquals(3, rows(check(service, draft(service, W1, List.of(line("one", ITEM, 3))))).get(0).get("selectedQuantity"));
    }

    @Test void ordersSnapshotInstantsChronologicallyWithFractionalSeconds() {
        EquipmentService service = seeded();
        var newer = fixture();
        newer.put("snapshotId", UUID.randomUUID().toString());
        newer.put("snapshotAt", "2026-11-17T15:00:00.123Z");
        importSnapshot(service, newer);
        var snapshots = EquipmentService.maps(service.call("equipment.context", Map.of()).get("snapshots"));
        assertEquals(newer.get("snapshotId"), snapshots.get(0).get("snapshotId"));
    }

    @Test void anotherProcessLockIsReportedWithoutOverwritingStorage() throws Exception {
        EquipmentService service = seeded();
        String before = Files.readString(directory.resolve("equipment-state.json"));
        try (var channel = java.nio.channels.FileChannel.open(directory.resolve("equipment.lock"), java.nio.file.StandardOpenOption.WRITE);
             var ignored = channel.lock()) {
            assertCode("storage_busy", () -> service.call("equipment.context", Map.of()));
        }
        assertEquals(before, Files.readString(directory.resolve("equipment-state.json")));
    }

    @Test void separateServiceInstancesReloadBeforeMutationAndRejectStaleRevision() {
        EquipmentService first = seeded();
        EquipmentService second = new EquipmentService(directory);
        var draft = draft(first, W1, List.of(line("one", ITEM, 1)));
        var stale = second.call("equipment.draft.get", map("draftId", draft.get("draftId")));
        var updated = update(first, draft, map("lines", List.of(line("one", ITEM, 2))));
        assertCode("draft_revision_conflict", () -> update(second, stale, map("lines", List.of(line("one", ITEM, 3)))));
        var observed = second.call("equipment.draft.get", map("draftId", draft.get("draftId")));
        assertEquals(updated, observed);
        assertEquals(2, rows(observed).get(0).get("quantity"));
    }

    private EquipmentService seeded() { return seeded(fixture()); }
    private EquipmentService seeded(Map<String, Object> snapshot) {
        EquipmentService service = new EquipmentService(directory);
        importSnapshot(service, snapshot);
        return service;
    }

    private static void importSnapshot(EquipmentService service, Map<String, Object> snapshot) {
        service.call("equipment.snapshot.import", mutation(map("snapshot", snapshot)));
    }

    private static Map<String, Object> draft(EquipmentService service, String warehouse, List<Map<String, Object>> lines) {
        return service.call("equipment.draft.create", mutation(map("snapshotId", SNAPSHOT,
                "primaryWarehouseId", warehouse, "lines", lines)));
    }

    private static Map<String, Object> update(EquipmentService service, Map<String, Object> draft, Map<String, Object> changes) {
        var params = mutation(map("draftId", draft.get("draftId"), "draftRevision", draft.get("draftRevision"), "confirmedByEngineer", true));
        params.putAll(changes);
        return service.call("equipment.draft.update", params);
    }

    private static Map<String, Object> check(EquipmentService service, Map<String, Object> draft) {
        return service.call("equipment.draft.check", map("draftId", draft.get("draftId")));
    }

    private static Map<String, Object> resolve(EquipmentService service, Map<String, Object> draft,
            Map<String, Object> question, Map<String, Object> answer) {
        return service.call("equipment.draft.resolve", mutation(map("draftId", draft.get("draftId"),
                "draftRevision", draft.get("draftRevision"), "questionId", question.get("questionId"),
                "confirmedByEngineer", true, "answer", answer)));
    }

    private static Map<String, Object> question(Map<String, Object> result, String type) {
        return EquipmentService.maps(result.get("questions")).stream().filter(q -> type.equals(q.get("type"))).findFirst().orElseThrow();
    }

    private static List<Map<String, Object>> rows(Map<String, Object> value) { return EquipmentService.maps(value.get("lines")); }

    private static Map<String, Object> mutation(Map<String, Object> params) {
        params.put("mutationId", UUID.randomUUID().toString());
        return params;
    }

    private static Map<String, Object> line(String id, String itemId, Integer quantity) {
        return map("lineId", id, "text", id, "quantity", quantity, "unit", "pcs", "sourceIds", List.of("source:" + id),
                "itemId", itemId, "characteristicId", null);
    }

    private static Map<String, Object> fixture() {
        return map("formatVersion", "1.0", "companyId", "demo-company", "baseId", BASE, "snapshotId", SNAPSHOT,
                "snapshotAt", "2026-11-17T15:00:00Z", "complete", true, "demoData", true,
                "project", map("id", "project-1", "code", "P-1", "name", "Тестовый проект"),
                "period", map("from", "2026-12-01T06:00:00Z", "to", "2026-12-03T15:00:00Z"),
                "availabilityBasis", "project_period", "availabilityMeaning", "available_for_project",
                "warehouses", List.of(map("warehouseId", W1, "name", "Основной склад"), map("warehouseId", W2, "name", "Другой склад")),
                "items", new ArrayList<>(List.of(item(ITEM, "NovaStar MCTRL4K", null, 3),
                        item(CABLE10, "Кабель EtherCON", "10 м", 10), item(CABLE20, "Кабель EtherCON", "20 м", 20))));
    }

    private static Map<String, Object> item(String id, String name, String variant, int available) {
        return map("itemId", id, "characteristicId", null, "code", null, "name", name, "variantName", variant,
                "unit", "pcs", "active", true, "stocks", new ArrayList<>(List.of(
                        map("warehouseId", W1, "availableQuantity", available, "stockQuantity", available + 2,
                                "repairQuantity", 1, "busyQuantity", 1, "unavailableQuantity", 1, "projectAllocatedQuantity", 0),
                        map("warehouseId", W2, "availableQuantity", 4, "stockQuantity", 4))));
    }

    private static List<Map<String, Object>> items(Map<String, Object> snapshot) { return EquipmentService.maps(snapshot.get("items")); }

    private static List<Map<String, Object>> stocks(Map<String, Object> snapshot, String item) {
        return EquipmentService.maps(items(snapshot).stream().filter(i -> item.equals(i.get("itemId"))).findFirst().orElseThrow().get("stocks"));
    }

    private static void assertCode(String code, org.junit.jupiter.api.function.Executable action) {
        assertEquals(code, assertThrows(EquipmentException.class, action).code());
    }
}
