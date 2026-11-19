package com.vjstb.ledscheme.service.onec;

import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import static com.vjstb.ledscheme.service.onec.OneCProtocol.*;
import static org.junit.jupiter.api.Assertions.*;

/**
 * Прототип 1С: нельзя выдавать ошибку сети, потерянную строку или чужую базу
 * за отсутствие нехватки. Тесты используют зафиксированный контракт и подменный
 * транспорт; реальные сеть, склад и 1С не затрагиваются.
 */
class OneCIntegrationCoreTest {
    @TempDir Path temp;

    private static String fixture(String name) throws IOException {
        try (var stream = OneCIntegrationCoreTest.class.getResourceAsStream("/onec/" + name + ".json")) {
            assertNotNull(stream);
            return new String(stream.readAllBytes(), StandardCharsets.UTF_8);
        }
    }

    private static Catalog catalog() throws IOException {
        return OneCClient.parseCatalog(fixture("catalog-response"));
    }

    private static AvailabilityRequest request() throws IOException {
        return OneCClient.parseRequest(fixture("availability-request"));
    }

    private static ObjectNode responseTree() throws IOException {
        return (ObjectNode) OneCJson.MAPPER.readTree(fixture("availability-response"));
    }

    private static ObjectNode firstLine(ObjectNode tree) {
        return (ObjectNode) tree.path("lines").get(0);
    }

    @Test void publishedFixtureKeepsShortageSeparateFromPickingList() throws Exception {
        var result = OneCClient.parseAvailability(fixture("availability-response"), request());
        assertEquals("complete", result.resultStatus());
        assertEquals(28, result.lines().stream().mapToInt(LineResult::toPickQuantity).sum());
        assertEquals(2, result.lines().stream().mapToInt(LineResult::shortageQuantity).sum());
        assertEquals(3, result.lines().getFirst().toPickQuantity());
        assertEquals(1, result.lines().getFirst().shortageQuantity());
    }

    @Test void responseFromAnotherDatabaseCannotConfirmAvailability() throws Exception {
        var tree = responseTree();
        tree.put("baseId", UUID.randomUUID().toString());
        assertThrows(IOException.class, () -> OneCClient.parseAvailability(tree.toString(), request()));
    }

    @Test void responseWithMissingOrRepeatedLineIsRejected() throws Exception {
        var tree = responseTree();
        var lines = (ArrayNode) tree.path("lines");
        lines.remove(2);
        assertThrows(IOException.class, () -> OneCClient.parseAvailability(tree.toString(), request()));
        lines.add(lines.get(0));
        assertThrows(IOException.class, () -> OneCClient.parseAvailability(tree.toString(), request()));
    }

    @Test void swappedSourceReferencesAreNotAcceptedAsSameDemand() throws Exception {
        var tree = responseTree();
        firstLine(tree).putArray("sourceIds").add("unrelated-device");
        assertThrows(IOException.class, () -> OneCClient.parseAvailability(tree.toString(), request()));
    }

    @Test void responseCannotSilentlyChangeRequestedPeriodOrProject() throws Exception {
        var tree = responseTree();
        ((ObjectNode) tree.path("period")).put("to", "2027-01-01T00:00:00Z");
        assertThrows(IOException.class, () -> OneCClient.parseAvailability(tree.toString(), request()));
        var projectTree = responseTree();
        ((ObjectNode) projectTree.path("project")).put("externalId", "other-project");
        assertThrows(IOException.class, () -> OneCClient.parseAvailability(projectTree.toString(), request()));
    }

    @Test void impossibleStockArithmeticAndFractionalCountsAreRejected() throws Exception {
        var tree = responseTree();
        firstLine(tree).put("availableQuantity", 4);
        assertThrows(IOException.class, () -> OneCClient.parseAvailability(tree.toString(), request()));
        var fractional = responseTree();
        firstLine(fractional).put("toPickQuantity", 3.7);
        assertThrows(IOException.class, () -> OneCClient.parseAvailability(fractional.toString(), request()));
        firstLine(fractional).put("toPickQuantity", "3");
        assertThrows(IOException.class, () -> OneCClient.parseAvailability(fractional.toString(), request()));
    }

    @Test void unknownStockRemainsAnErrorRatherThanZero() throws Exception {
        var tree = responseTree();
        var row = firstLine(tree);
        row.put("status", "invalid");
        for (String field : List.of("stockQuantity", "unavailableQuantity", "peakBusyQuantity",
                "availableQuantity", "toPickQuantity", "shortageQuantity")) row.putNull(field);
        row.putArray("errors").addObject().put("code", "STOCK_NOT_DEFINED").put("message", "Фонд не введён");
        tree.put("resultStatus", "needs_attention");
        var result = OneCClient.parseAvailability(tree.toString(), request());
        assertNull(result.lines().getFirst().shortageQuantity());
        assertFalse(result.lines().getFirst().calculated());
        row.put("availableQuantity", 0);
        assertThrows(IOException.class, () -> OneCClient.parseAvailability(tree.toString(), request()));
    }

    @Test void incompleteResponseCannotClaimCompleteResult() throws Exception {
        var tree = responseTree();
        tree.put("resultStatus", "needs_attention");
        assertThrows(IOException.class, () -> OneCClient.parseAvailability(tree.toString(), request()));
        tree.put("resultStatus", "complete");
        tree.put("snapshotAt", "yesterday");
        assertThrows(IOException.class, () -> OneCClient.parseAvailability(tree.toString(), request()));
    }

    @Test void duplicateCatalogReferenceIsRejectedBeforeMapping() throws Exception {
        var tree = (ObjectNode) OneCJson.MAPPER.readTree(fixture("catalog-response"));
        var items = (ArrayNode) tree.path("items");
        items.add(items.get(0));
        assertThrows(IOException.class, () -> OneCClient.parseCatalog(tree.toString()));
    }

    @Test void differentSourceModelsMappedToSameItemAreAggregatedBeforeStockCheck() throws Exception {
        Catalog catalog = catalog();
        var ref = catalog.items().getFirst().ref();
        var lines = List.of(new OneCDemand.Line("preset-a", "Первая модель", 2, UNIT, List.of("node-a")),
                new OneCDemand.Line("preset-b", "Вторая модель", 3, UNIT, List.of("node-b")));
        var requested = request();
        var result = OneCDemand.prepare(catalog, Map.of("preset-a", ref, "preset-b", ref),
                requested.project(), requested.warehouseId(), requested.period(), lines);
        assertTrue(result.complete());
        assertEquals(1, result.request().lines().size());
        assertEquals(5, result.request().lines().getFirst().quantity());
        assertEquals(List.of("node-a", "node-b"), result.request().lines().getFirst().sourceIds());
    }

    @Test void unmappedOrStaleItemsKeepTheReportIncomplete() throws Exception {
        Catalog catalog = catalog();
        var requested = request();
        var prepared = OneCDemand.prepare(catalog, Map.of("stale", new ItemRef(UUID.randomUUID().toString(), null)),
                requested.project(), requested.warehouseId(), requested.period(), List.of(
                        new OneCDemand.Line("missing", "Без карты", 2, UNIT, List.of("node-a")),
                        new OneCDemand.Line("stale", "Удалённая цель", 1, UNIT, List.of("node-b"))));
        assertNull(prepared.request());
        assertEquals(2, prepared.issues().size());
        assertFalse(prepared.complete());
    }

    @Test void quantityOverflowCannotWrapIntoAValidSmallOrder() throws Exception {
        Catalog catalog = catalog();
        var requested = request();
        var ref = catalog.items().getFirst().ref();
        assertThrows(IllegalArgumentException.class, () -> OneCDemand.prepare(catalog, Map.of("a", ref, "b", ref),
                requested.project(), requested.warehouseId(), requested.period(), List.of(
                        new OneCDemand.Line("a", "A", Integer.MAX_VALUE, UNIT, List.of("a")),
                        new OneCDemand.Line("b", "B", 1, UNIT, List.of("b")))));
    }

    @Test void prototypeDoesNotConvertMetersToPieces() throws Exception {
        var requested = request();
        Catalog catalog = catalog();
        var prepared = OneCDemand.prepare(catalog, Map.of("cable", catalog.items().getFirst().ref()),
                requested.project(), requested.warehouseId(), requested.period(),
                List.of(new OneCDemand.Line("cable", "Кабель", 20, "m", List.of("edge-a"))));
        assertNull(prepared.request());
        assertEquals(1, prepared.issues().size());
    }

    @Test void mapsAreScopedByDatabaseAndSurviveRenamingSourceLabel() throws Exception {
        var store = new OneCMappingStore(temp.resolve("onec/mappings.json"));
        String first = catalog().baseId();
        String second = UUID.randomUUID().toString();
        ItemRef ref = catalog().items().getFirst().ref();
        store.save(first, Map.of("stable-source-id", ref));
        assertTrue(store.load(second).isEmpty());
        store.save(second, Map.of("other", ref));
        assertEquals(Map.of("stable-source-id", ref), new OneCMappingStore(temp.resolve("onec/mappings.json")).load(first));
        assertEquals(Map.of("other", ref), store.load(second));
        String contents = Files.readString(temp.resolve("onec/mappings.json"));
        assertFalse(contents.contains("password"));
        assertFalse(contents.contains("baseUrl"));
    }

    @Test void corruptMappingFileIsNotOverwrittenWithAnEmptyMap() throws Exception {
        Path file = temp.resolve("mappings.json");
        Files.writeString(file, "{ broken");
        var store = new OneCMappingStore(file);
        assertThrows(IOException.class, () -> store.save(catalog().baseId(), Map.of()));
        assertEquals("{ broken", Files.readString(file));
    }

    @Test void databaseUuidCaseDoesNotLoseSavedMappingsOrCreateAnotherBase() throws Exception {
        Path file = temp.resolve("mappings.json");
        var store = new OneCMappingStore(file);
        String base = catalog().baseId();
        String upper = base.toUpperCase(java.util.Locale.ROOT);
        ItemRef ref = catalog().items().getFirst().ref();
        store.save(upper, Map.of("first", ref));
        assertEquals(Map.of("first", ref), store.load(base));
        store.save(base, Map.of("second", ref));
        assertEquals(Map.of("second", ref), store.load(upper));
        assertEquals(1, OneCJson.MAPPER.readTree(file.toFile()).path("bases").size());
    }

    @Test void legacyMixedCaseBaseKeysMergeWithoutDroppingMappings() throws Exception {
        Path file = temp.resolve("mappings.json");
        String base = catalog().baseId();
        String upper = base.toUpperCase(java.util.Locale.ROOT);
        String otherBase = UUID.randomUUID().toString();
        ItemRef ref = catalog().items().getFirst().ref();
        var bases = new LinkedHashMap<String, Map<String, ItemRef>>();
        bases.put(upper, Map.of("a", ref, "common", ref));
        bases.put(base, Map.of("b", ref, "common", ref));
        bases.put(otherBase, Map.of("other", ref));
        OneCJson.MAPPER.writeValue(file.toFile(), Map.of("formatVersion", 1, "bases", bases));
        var store = new OneCMappingStore(file);
        Map<String, ItemRef> expected = Map.of("a", ref, "b", ref, "common", ref);
        assertEquals(expected, store.load(base));
        assertEquals(expected, store.load(upper));
        store.save(upper, expected);
        assertEquals(Map.of("other", ref), store.load(otherBase));
        var saved = OneCJson.MAPPER.readTree(file.toFile()).path("bases");
        assertEquals(2, saved.size());
        assertTrue(saved.has(base));
        assertFalse(saved.has(upper));
    }

    @Test void conflictingLegacyBaseKeysDoNotSilentlyOverwriteAnEngineersChoice() throws Exception {
        Path file = temp.resolve("mappings.json");
        String base = catalog().baseId();
        var items = catalog().items();
        OneCJson.MAPPER.writeValue(file.toFile(), Map.of("formatVersion", 1, "bases", Map.of(
                base, Map.of("same-source", items.get(0).ref()),
                base.toUpperCase(java.util.Locale.ROOT), Map.of("same-source", items.get(1).ref()))));
        String original = Files.readString(file);
        var store = new OneCMappingStore(file);
        assertThrows(IOException.class, () -> store.load(base));
        assertThrows(IOException.class, () -> store.save(base, Map.of()));
        assertEquals(original, Files.readString(file));
    }

    @Test void warehouseUuidCaseCannotHideADuplicateCatalogEntry() throws Exception {
        var tree = (ObjectNode) OneCJson.MAPPER.readTree(fixture("catalog-response"));
        var warehouses = (ArrayNode) tree.path("warehouses");
        var duplicate = ((ObjectNode) warehouses.get(0)).deepCopy();
        duplicate.put("warehouseId", duplicate.path("warehouseId").asText().toUpperCase(java.util.Locale.ROOT));
        warehouses.add(duplicate);
        assertThrows(IOException.class, () -> OneCClient.parseCatalog(tree.toString()));
    }

    @Test void transportKeepsPublicationPrefixAndOnlyUsesReadEndpoints() throws Exception {
        var calls = new AtomicInteger();
        var client = new OneCClient("http://127.0.0.1:8766/test/hs/ave/", (method, uri, body) -> {
            calls.incrementAndGet();
            if (method.equals("GET")) {
                assertEquals("/test/hs/ave/v1/catalog", uri.getPath());
                assertNull(body);
                return new OneCClient.HttpResult(200, fixture("catalog-response"));
            }
            assertEquals("POST", method);
            assertEquals("/test/hs/ave/v1/availability", uri.getPath());
            assertEquals(request(), OneCClient.parseRequest(body));
            return new OneCClient.HttpResult(200, fixture("availability-response"));
        });
        assertEquals(catalog().baseId(), client.catalog().baseId());
        assertEquals(3, client.availability(request()).lines().size());
        assertEquals(2, calls.get());
    }

    @Test void serverFailureIsNotParsedAsZeroStock() {
        var client = new OneCClient("http://127.0.0.1:8766", (method, uri, body) ->
                new OneCClient.HttpResult(503, "{\"error\":{\"code\":\"DATA_UNAVAILABLE\",\"message\":\"Нет данных\"}}"));
        var ex = assertThrows(IOException.class, client::catalog);
        assertTrue(ex.getMessage().contains("503"));
        assertTrue(ex.getMessage().contains("DATA_UNAVAILABLE"));
    }

    @Test void endpointRejectsEmbeddedCredentialsAndQueryParameters() {
        assertThrows(IllegalArgumentException.class, () -> new OneCClient("http://user:secret@localhost/api"));
        assertThrows(IllegalArgumentException.class, () -> new OneCClient("http://localhost/api?token=secret"));
        assertThrows(IllegalArgumentException.class, () -> new OneCClient("file:///C:/test"));
    }

    @Test void nativePrototypeRejectsFractionalSecondsAndMoreThanTwoHundredTargets() throws Exception {
        assertThrows(IllegalArgumentException.class, () -> validatePeriod(
                new Period("2026-12-01T06:00:00.100Z", "2026-12-02T06:00:00Z")));
        var original = request();
        var lines = new ArrayList<DemandLine>();
        for (int i = 0; i < 201; i++) {
            lines.add(new DemandLine("line-" + i, UUID.randomUUID().toString(), null,
                    1, UNIT, List.of("node-" + i)));
        }
        var tooLarge = new AvailabilityRequest(VERSION, original.baseId(), original.requestId(),
                original.project(), original.warehouseId(), original.period(), lines);
        assertThrows(IllegalArgumentException.class, () -> validateRequest(tooLarge));
    }

    @Test void uuidCapitalizationDoesNotCreateAnotherTargetOrDatabase() throws Exception {
        var lower = new ItemRef("aaaaaaaa-aaaa-4aaa-8aaa-aaaaaaaaaaaa", null);
        var upper = new ItemRef("AAAAAAAA-AAAA-4AAA-8AAA-AAAAAAAAAAAA", null);
        assertEquals(lower, upper);
        var tree = responseTree();
        tree.put("baseId", tree.path("baseId").asText().toUpperCase(java.util.Locale.ROOT));
        assertEquals(3, OneCClient.parseAvailability(tree.toString(), request()).lines().size());
    }
}
