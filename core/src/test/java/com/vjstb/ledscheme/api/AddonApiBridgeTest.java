package com.vjstb.ledscheme.api;

import static org.junit.jupiter.api.Assertions.*;

import com.fasterxml.jackson.databind.JsonNode;
import com.vjstb.ledscheme.addon.AddonException;
import com.vjstb.ledscheme.addon.AddonManager;
import com.vjstb.ledscheme.addon.AddonOperation;
import com.vjstb.ledscheme.api.ops.AddonOps;
import com.vjstb.ledscheme.service.AppModel;
import com.vjstb.ledscheme.store.WorkspaceStore;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Path;
import java.util.EnumSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import javax.swing.SwingUtilities;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Optional company addons own snapshots and drafts, not scene edits. Their API must stay absent without a package,
 * preserve token scopes and draft conflicts, and run outside EDT without a misleading scene undo entry.
 */
class AddonApiBridgeTest {
    @TempDir Path dir;
    private AppModel model;
    private ApiRegistry registry;
    private ApiRuntime runtime;
    private final ApiCaller reader = new ApiCaller("read", "read", EnumSet.of(ApiScope.READ));
    private final ApiCaller writer = new ApiCaller("write", "write", EnumSet.of(ApiScope.READ, ApiScope.WRITE));
    private final ApiCaller exporter = new ApiCaller("export", "export", EnumSet.of(ApiScope.READ, ApiScope.EXPORT));

    @BeforeEach void setUp() {
        model = new AppModel(new WorkspaceStore(dir.resolve("workspace.json").toFile()));
        registry = ExternalApi.defaultRegistry();
        runtime = new ApiRuntime(model, registry);
    }

    private void register(String name, String scope, Map<String, Object> schema, AddonOperation.Handler handler) {
        AddonOps.register(registry, List.of(new AddonManager.RegisteredOperation("fixture_company",
                new AddonOperation(name, "Тест надстройки", "Проверка отдельного черновика", scope, schema, handler))));
    }

    private static Map<String, Object> noParams() {
        return Map.of("type", "object", "properties", Map.of(), "additionalProperties", false);
    }

    @Test void absentPackageAddsNoCapabilitiesOrMcpTools() throws Exception {
        try (AddonManager manager = AddonManager.load(dir.resolve("no-addons"), id -> {
            throw new AssertionError("No provider should be initialized");
        })) {
            AddonOps.register(registry, manager.operations());
            assertFalse(ApiCapabilities.build(registry, true).toString().contains("fixture_company"));
            JsonNode listed = new McpHandler(runtime).handle(ApiJson.MAPPER.readTree(
                    "{\"jsonrpc\":\"2.0\",\"id\":1,\"method\":\"tools/list\"}"), reader);
            // Inspect tool names: native library_equipment_* tools legitimately exist without the addon.
            boolean nativeLibraryPresent = false;
            for (JsonNode tool : listed.path("result").path("tools")) {
                String name = tool.path("name").asText();
                assertFalse(name.startsWith("equipment_"), name);
                nativeLibraryPresent |= name.equals("library_equipment_preview");
            }
            assertTrue(nativeLibraryPresent, "Native library tools must remain available without an addon");
            assertEquals(404, assertThrows(ApiException.class,
                    () -> runtime.invoke(reader, "equipment.context", null, null)).status());
        }
    }

    @Test void addonWriteUsesWorkerAndOwnRevisionWithoutSceneUndo() {
        AtomicInteger calls = new AtomicInteger();
        register("equipment.draft.update", "write", noParams(), params -> {
            assertFalse(SwingUtilities.isEventDispatchThread());
            return Map.of("draftRevision", calls.incrementAndGet());
        });
        int undo = model.undoDepth();
        long revision = runtime.revision();
        assertEquals(403, assertThrows(ApiException.class,
                () -> runtime.invoke(reader, "equipment.draft.update", null, null)).status());
        ApiRuntime.Result result = runtime.invoke(writer, "equipment.draft.update", null, null);
        assertEquals(1, ((JsonNode) result.result()).path("draftRevision").asInt());
        assertEquals(revision, result.revision());
        assertEquals(undo, model.undoDepth());
        assertEquals(1, calls.get());
        assertEquals("bad_request", assertThrows(ApiException.class,
                () -> runtime.invoke(writer, "equipment.draft.update", null, revision)).code());
        assertEquals(1, calls.get(), "Model revision must not silently stand in for draftRevision");
    }

    @Test void addonReadDoesNotWaitForBusyEdt() throws Exception {
        register("equipment.context", "read", noParams(), params -> Map.of("ready", true));
        CountDownLatch occupied = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        SwingUtilities.invokeLater(() -> {
            occupied.countDown();
            try { release.await(5, TimeUnit.SECONDS); }
            catch (InterruptedException error) { Thread.currentThread().interrupt(); }
        });
        assertTrue(occupied.await(2, TimeUnit.SECONDS));
        try {
            runtime.setTimeoutMs(50);
            assertTrue(((JsonNode) runtime.invoke(reader, "equipment.context", null, null).result()).path("ready").asBoolean());
        } finally {
            release.countDown();
            SwingUtilities.invokeAndWait(() -> { });
        }
    }

    @Test void accidentalInvocationOnEdtFailsBeforeRunningAddon() throws Exception {
        AtomicInteger calls = new AtomicInteger();
        register("equipment.context", "read", noParams(), params -> { calls.incrementAndGet(); return Map.of(); });
        AtomicReference<ApiException> error = new AtomicReference<>();
        SwingUtilities.invokeAndWait(() -> error.set(assertThrows(ApiException.class,
                () -> runtime.invoke(reader, "equipment.context", null, null))));
        assertEquals("worker_required", error.get().code());
        assertEquals(0, calls.get());
    }

    @Test void exportRequiresExportScopeRatherThanWriteScope() {
        register("equipment.draft.export", "export", noParams(), params -> Map.of("file", "draft.xlsx"));
        assertEquals(403, assertThrows(ApiException.class,
                () -> runtime.invoke(writer, "equipment.draft.export", null, null)).status());
        assertEquals("draft.xlsx", ((JsonNode) runtime.invoke(exporter, "equipment.draft.export", null, null).result()).path("file").asText());
    }

    @Test void inputSchemaRejectsUnknownFieldsAndWrongTypesBeforeHandler() throws Exception {
        AtomicInteger calls = new AtomicInteger();
        Map<String, Object> schema = Map.of("type", "object", "properties", Map.of(
                "draftRevision", Map.of("type", "integer", "minimum", 1),
                "answer", Map.of("type", "object", "properties", Map.of("quantity", Map.of("type", "integer")),
                        "required", List.of("quantity"), "additionalProperties", false)),
                "required", List.of("draftRevision", "answer"), "additionalProperties", false);
        register("equipment.draft.resolve", "write", schema, params -> { calls.incrementAndGet(); return params; });
        for (String input : List.of("{}", "{\"draftRevision\":\"1\",\"answer\":{\"quantity\":2}}",
                "{\"draftRevision\":0,\"answer\":{\"quantity\":2}}",
                "{\"draftRevision\":1,\"answer\":{\"quantity\":2,\"extra\":true}}")) {
            JsonNode parsed = ApiJson.MAPPER.readTree(input);
            assertEquals("invalid_argument", assertThrows(ApiException.class,
                    () -> runtime.invoke(writer, "equipment.draft.resolve", parsed, null)).code());
        }
        runtime.invoke(writer, "equipment.draft.resolve", ApiJson.MAPPER.readTree(
                "{\"draftRevision\":1,\"answer\":{\"quantity\":2}}"), null);
        assertEquals(1, calls.get());
    }

    @Test void draftConflictAndDetailsSurviveMcpWithoutModelRevisionParameter() throws Exception {
        register("equipment.draft.update", "write", Map.of("type", "object", "properties", Map.of(
                "draftRevision", Map.of("type", "integer")), "required", List.of("draftRevision"), "additionalProperties", false),
                params -> { throw new AddonException("draft_revision_conflict", "Черновик изменён", Map.of("draftRevision", 7)); });
        McpHandler mcp = new McpHandler(runtime);
        JsonNode tools = mcp.handle(ApiJson.MAPPER.readTree("{\"jsonrpc\":\"2.0\",\"id\":1,\"method\":\"tools/list\"}"), writer);
        JsonNode tool = null;
        for (JsonNode candidate : tools.path("result").path("tools")) {
            if (candidate.path("name").asText().equals("equipment_draft_update")) tool = candidate;
        }
        assertNotNull(tool);
        assertFalse(tool.path("inputSchema").path("properties").has("baseRevision"));
        assertTrue(tool.path("inputSchema").path("properties").has("draftRevision"));
        JsonNode response = mcp.handle(ApiJson.MAPPER.readTree("{\"jsonrpc\":\"2.0\",\"id\":2,\"method\":\"tools/call\","
                + "\"params\":{\"name\":\"equipment_draft_update\",\"arguments\":{\"draftRevision\":1}}}"), writer);
        assertTrue(response.path("result").path("isError").asBoolean());
        JsonNode error = response.path("result").path("structuredContent").path("error");
        assertEquals("draft_revision_conflict", error.path("code").asText());
        assertEquals(7, error.path("details").path("draftRevision").asInt());
        assertEquals(409, runtime.journal().getFirst().status());
    }

    @Test void conflictingAddonCannotShadowBuiltinsOrRegisterPartialGroup() {
        AddonOperation valid = new AddonOperation("equipment.context", "Тест", "Тест", "read", noParams(), p -> Map.of());
        AddonOperation conflict = new AddonOperation("model.state", "Тест", "Тест", "read", noParams(), p -> Map.of());
        AddonOps.register(registry, List.of(new AddonManager.RegisteredOperation("fixture_company", valid),
                new AddonManager.RegisteredOperation("fixture_company", conflict)));
        assertFalse(registry.contains("equipment.context"));
        assertFalse(registry.require("model.state").independentState());
    }

    /** Porting an optional addon must retain the newer API and describe its separate revision/undo domain. */
    @Test void addonCoexistsWithCurrentAgentAndSchemaOperations() {
        register("equipment.draft.update", "write", noParams(), params -> Map.of("draftRevision", 1));
        assertTrue(registry.contains("agent.presence"));
        assertTrue(registry.contains("schema.node.library.preview"));
        assertTrue(registry.require("schema.node.saveToLibrary").requiresRevision());
        JsonNode described = ApiJson.MAPPER.valueToTree(runtime.invoke(reader, "agent.operations",
                ApiJson.MAPPER.createObjectNode().put("name", "equipment.draft.update"), null).result()).get(0);
        assertEquals("addon", described.path("revisionDomain").asText());
        assertFalse(described.path("sceneUndo").asBoolean(true));
        assertFalse(described.path("requiresRevision").asBoolean(true));
        assertEquals("addonState; no scene undo", described.path("undoPolicy").asText());
    }

    @Test void addonCallsOverHttpKeepTokenChecksAndStructuredErrors() throws Exception {
        register("equipment.draft.update", "write", noParams(), params -> {
            assertFalse(SwingUtilities.isEventDispatchThread());
            throw new AddonException("draft_revision_conflict", "Черновик изменён", Map.of("draftRevision", 3));
        });
        ApiSettings settings = new ApiSettings(dir.resolve("api.json").toFile());
        String readToken = settings.createToken("read", EnumSet.of(ApiScope.READ)).token();
        String writeToken = settings.createToken("write", EnumSet.of(ApiScope.READ, ApiScope.WRITE)).token();
        HttpApiServer server = new HttpApiServer(runtime, settings, () -> ApiCapabilities.build(registry, true));
        server.start(0);
        try (HttpClient http = HttpClient.newHttpClient()) {
            URI uri = URI.create("http://127.0.0.1:" + server.port() + "/api/v1/ops/equipment.draft.update");
            var missing = http.send(HttpRequest.newBuilder(uri).POST(HttpRequest.BodyPublishers.ofString("{}")).build(),
                    HttpResponse.BodyHandlers.ofString());
            assertEquals(401, missing.statusCode());
            var denied = http.send(HttpRequest.newBuilder(uri).header("Authorization", "Bearer " + readToken)
                    .POST(HttpRequest.BodyPublishers.ofString("{}")).build(), HttpResponse.BodyHandlers.ofString());
            assertEquals(403, denied.statusCode());
            var conflict = http.send(HttpRequest.newBuilder(uri).header("Authorization", "Bearer " + writeToken)
                    .POST(HttpRequest.BodyPublishers.ofString("{}")).build(), HttpResponse.BodyHandlers.ofString());
            assertEquals(409, conflict.statusCode());
            assertEquals(3, ApiJson.MAPPER.readTree(conflict.body()).path("error").path("details").path("draftRevision").asInt());
        } finally { server.stop(); }
    }

    /** A missing field is not the documented null for unknown availability; neither may become a known zero. */
    @Test void httpAndMcpPreserveExplicitUnknownsAlongsideReportedZeroAndNegativeBalances() throws Exception {
        Map<String, Object> reported = new LinkedHashMap<>();
        reported.put("repair", null);
        reported.put("onHand", 0);
        reported.put("free", -2.5);
        Map<String, Object> line = new LinkedHashMap<>();
        line.put("itemId", "local-file-row");
        line.put("unit", null);
        line.put("availableQuantity", null);
        line.put("selectedQuantity", null);
        line.put("shortageQuantity", null);
        line.put("reportedQuantities", reported);
        Map<String, Object> evidence = new LinkedHashMap<>();
        evidence.put("mode", "catalogue");
        evidence.put("project", null);
        evidence.put("period", null);
        evidence.put("complete", false);
        evidence.put("availabilityVerified", false);
        evidence.put("lines", List.of(line));
        register("equipment.draft.check", "read", noParams(), params -> evidence);
        JsonNode expected = ApiJson.MAPPER.readTree("""
                {"mode":"catalogue","project":null,"period":null,"complete":false,"availabilityVerified":false,
                 "lines":[{"itemId":"local-file-row","unit":null,"availableQuantity":null,
                 "selectedQuantity":null,"shortageQuantity":null,"reportedQuantities":{"repair":null,"onHand":0,"free":-2.5}}]}
                """);
        ApiSettings settings = new ApiSettings(dir.resolve("nullable-api.json").toFile());
        String token = settings.createToken("read", EnumSet.of(ApiScope.READ)).token();
        HttpApiServer server = new HttpApiServer(runtime, settings, () -> ApiCapabilities.build(registry, true));
        server.start(0);
        try (HttpClient http = HttpClient.newHttpClient()) {
            String base = "http://127.0.0.1:" + server.port() + "/api/v1/";
            var response = http.send(HttpRequest.newBuilder(URI.create(base + "ops/equipment.draft.check"))
                    .header("Authorization", "Bearer " + token).header("Content-Type", "application/json")
                    .POST(HttpRequest.BodyPublishers.ofString("{\"params\":{}}")).build(), HttpResponse.BodyHandlers.ofString());
            assertEquals(200, response.statusCode());
            assertEquals(expected, ApiJson.MAPPER.readTree(response.body()).path("result"));

            var mcpResponse = http.send(HttpRequest.newBuilder(URI.create(base + "mcp"))
                    .header("Authorization", "Bearer " + token).header("Content-Type", "application/json")
                    .POST(HttpRequest.BodyPublishers.ofString("""
                            {"jsonrpc":"2.0","id":1,"method":"tools/call",
                             "params":{"name":"equipment_draft_check","arguments":{}}}
                            """)).build(), HttpResponse.BodyHandlers.ofString());
            assertEquals(200, mcpResponse.statusCode());
            JsonNode mcp = ApiJson.MAPPER.readTree(mcpResponse.body()).path("result");
            assertFalse(mcp.path("isError").asBoolean());
            assertEquals(expected, mcp.path("structuredContent").path("result"));
            JsonNode textPayload = ApiJson.MAPPER.readTree(mcp.path("content").get(0).path("text").asText());
            assertEquals(expected, textPayload.path("result"));
            assertFalse(ApiJson.MAPPER.valueToTree(evidence).has("project"),
                    "The existing model serialization policy must remain unchanged");
        } finally { server.stop(); }
    }
}
