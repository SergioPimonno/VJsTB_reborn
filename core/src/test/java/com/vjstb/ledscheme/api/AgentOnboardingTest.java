package com.vjstb.ledscheme.api;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.vjstb.ledscheme.model.CabinetType;
import com.vjstb.ledscheme.model.Scene;
import com.vjstb.ledscheme.service.AppModel;
import com.vjstb.ledscheme.store.WorkspaceStore;
import java.nio.file.Path;
import java.util.EnumSet;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import static org.junit.jupiter.api.Assertions.*;

/** New agents need live, complete discovery without touching the engineer's selection or undo history. */
class AgentOnboardingTest {
    @TempDir Path dir;
    private final ApiCaller reader = new ApiCaller("onboarding-reader", "test", EnumSet.of(ApiScope.READ));

    private ApiRuntime runtime() {
        return new ApiRuntime(new AppModel(new WorkspaceStore(dir.resolve("workspace.json").toFile())), ExternalApi.defaultRegistry());
    }

    private JsonNode call(ApiRuntime r, String op, ObjectNode params) {
        return ApiJson.MAPPER.valueToTree(r.invoke(reader, op, params, null).result());
    }

    @Test void bootstrapWorksBeforeAnyProjectAndIncludesPackagedInstructions() {
        ApiRuntime r = runtime();
        long before = r.revision();
        JsonNode b = call(r, "agent.bootstrap", null);
        assertTrue(b.path("instructions").asText().contains("baseRevision"));
        assertTrue(b.path("engineerPreferencesInstructions").asText().contains("memoryRevision"));
        assertTrue(b.path("applicationPreferencesStorageAvailable").asBoolean());
        assertEquals(r.registry().available().size(), b.path("operations").size());
        assertTrue(b.path("libraries").size() >= 17);
        assertEquals(before, r.revision());
        assertNull(r.model().getCurrentProject());
    }

    @Test void schemaDiscoveryReportsActualPermissionsWithoutChangingSelectionOrUndo() {
        ApiRuntime r = runtime();
        r.onModelThread(() -> {
            r.model().selectProject(r.model().addProject("test"));
            r.model().selectScene(r.model().addScene("scene"));
            return null;
        });
        Scene scene = r.model().getCurrentScene();
        int depth = r.model().undoDepth();
        long revision = r.revision();
        JsonNode result = call(r, "agent.operations", ApiJson.MAPPER.createObjectNode().put("name", "screen.create"));
        assertEquals(1, result.size());
        assertFalse(result.get(0).path("callable").asBoolean(true));
        assertTrue(result.get(0).path("requiresCurrentScene").asBoolean());
        assertEquals(r.registry().require("screen.create").inputSchema(), result.get(0).get("inputSchema"));
        assertSame(scene, r.model().getCurrentScene());
        assertEquals(depth, r.model().undoDepth());
        assertEquals(revision, r.revision());
        ApiException unknown = assertThrows(ApiException.class, () -> call(r, "agent.operations",
                ApiJson.MAPPER.createObjectNode().put("name", "not.real")));
        assertEquals(404, unknown.status());
    }

    @Test void completeLibraryRecordsAreSearchableAndPagedWithoutLosingFields() {
        ApiRuntime r = runtime();
        for (int i = 0; i < 3; i++) {
            final int index = i;
            r.onModelThread(() -> {
                CabinetType t = new CabinetType();
                t.setName("Onboarding fixture " + index);
                t.setWidthMm(500); t.setHeightMm(500); t.setResolutionWidth(128); t.setResolutionHeight(128);
                t.setWeightKg(12.5); r.model().addCabinetType(t); return null;
            });
        }
        ObjectNode p = ApiJson.MAPPER.createObjectNode().put("category", "cabinets")
                .put("query", "Onboarding fixture").put("limit", 2);
        JsonNode first = call(r, "library.entries", p);
        assertEquals(3, first.path("total").asInt());
        assertEquals(2, first.path("records").size());
        assertEquals(12.5, first.path("records").get(0).path("weightKg").asDouble());
        assertEquals(2, first.path("nextOffset").asInt());
        JsonNode last = call(r, "library.entries", p.put("offset", 2));
        assertEquals(1, last.path("records").size());
        assertTrue(last.path("nextOffset").isNull());
        assertNotEquals(first.path("records").get(0).path("id"), last.path("records").get(0).path("id"));
        assertEquals(400, assertThrows(ApiException.class, () -> call(r, "library.entries", p.put("limit", 201))).status());
        assertEquals(404, assertThrows(ApiException.class, () -> call(r, "library.entries",
                ApiJson.MAPPER.createObjectNode().put("category", "unknown"))).status());
    }

    @Test void mcpInitializeDirectsFreshAgentsToTheBootstrap() throws Exception {
        ApiRuntime r = runtime();
        JsonNode capabilities = ApiCapabilities.build(r.registry(), true);
        assertEquals("agent.bootstrap", capabilities.path("agent").path("bootstrapOperation").asText());
        assertEquals("agent.preferences.get", capabilities.path("agent").path("preferencesOperation").asText());
        JsonNode init = new McpHandler(r).handle(ApiJson.MAPPER.readTree(
                "{\"jsonrpc\":\"2.0\",\"id\":1,\"method\":\"initialize\",\"params\":{}}"), reader);
        assertTrue(init.path("result").path("instructions").asText().contains("agent_bootstrap"));
        JsonNode prefs = call(r, "agent.guide", ApiJson.MAPPER.createObjectNode().put("topic", "preferences"));
        assertTrue(prefs.path("markdown").asText().contains("engineer | project | scene | task"));
        assertTrue(prefs.path("markdown").asText().contains("proposed"));
        assertTrue(call(r, "agent.guide", ApiJson.MAPPER.createObjectNode().put("topic", "reference"))
                .path("markdown").asText().contains("screen.create"));
        assertTrue(call(r, "agent.guide", ApiJson.MAPPER.createObjectNode().put("topic", "connection"))
                .path("markdown").asText().contains("MCP"));
    }
}
