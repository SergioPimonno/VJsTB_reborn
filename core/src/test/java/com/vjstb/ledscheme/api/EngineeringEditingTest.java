package com.vjstb.ledscheme.api;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.vjstb.ledscheme.model.*;
import com.vjstb.ledscheme.service.AppModel;
import com.vjstb.ledscheme.store.WorkspaceStore;
import java.nio.file.Path;
import java.util.EnumSet;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import static org.junit.jupiter.api.Assertions.*;

/** Regressions for the real gaps reported by the engineering agent: mask controls and complete diagram edits. */
class EngineeringEditingTest {
    @TempDir Path dir;
    AppModel model; ApiRuntime runtime; String sceneId, screenId, canvasId, placementId, sheetId;
    final ApiCaller caller = new ApiCaller("test engineer", "test", EnumSet.allOf(ApiScope.class));
    @BeforeEach void setup() {
        model = new AppModel(new WorkspaceStore(dir.resolve("workspace.json").toFile()));
        runtime = new ApiRuntime(model, ExternalApi.defaultRegistry());
        runtime.onModelThread(() -> {
            model.selectProject(model.addProject("Project")); model.selectScene(model.addScene("Scene"));
            sceneId = model.getCurrentScene().getId();
            CabinetType type = new CabinetType(); type.setName("Synthetic"); type.setWidthMm(500); type.setHeightMm(500);
            type.setResolutionWidth(128); type.setResolutionHeight(128); model.addCabinetType(type);
            Screen screen = model.addScreen("Screen", type.getId(), 2, 2, 0, 0); screenId = screen.getId();
            model.selectScreen(screen); ContentCanvas canvas = model.addCanvas("Output", 1920, 1080); canvasId = canvas.getId();
            placementId = model.addScreenToCanvas(canvas, screenId, 0, 0).getId();
            sheetId = model.currentSchemaSheet(SchemaMode.SIGNAL).getId(); return null;
        });
    }
    ObjectNode p(Object... pairs) { ObjectNode p = ApiJson.MAPPER.createObjectNode().put("sceneId", sceneId); for(int i=0;i<pairs.length;i+=2) p.set((String)pairs[i], ApiJson.MAPPER.valueToTree(pairs[i+1])); return p; }
    JsonNode call(String op, JsonNode p) { return ApiJson.MAPPER.valueToTree(runtime.invoke(caller, op, p, null).result()); }
    JsonNode inspect(String id) { return call("schema.inspect", p("sheetId", id)); }
    void undo() { call("model.undo", ApiJson.MAPPER.createObjectNode()); }
    JsonNode node(String label, int x) { return call("schema.node.create", p("sheetId", sheetId, "type", "SERVER", "label", label, "x", x, "y", 10)); }

    @Test void maskUpdatesPreserveOtherFieldsAndUndoAsOneAction() {
        int depth = model.undoDepth(); Screen selected = model.getCurrentScreen();
        JsonNode before = call("screen.mask.get", p("screenId", screenId));
        JsonNode result = call("screen.mask.update", p("screenId", screenId, "colorA", 0x112233, "colorB", 0xaabbcc, "mesh", true, "heightMultiplier", 3));
        assertEquals("CUSTOM", result.path("background").asText()); assertTrue(result.path("mesh").asBoolean());
        assertEquals(depth + 1, model.undoDepth()); assertSame(selected, model.getCurrentScreen());
        undo(); assertEquals(before, call("screen.mask.get", p("screenId", screenId)));
        JsonNode appearance = call("canvas.appearance.update", p("canvasId", canvasId, "dropShadow", true));
        assertTrue(appearance.path("dropShadow").asBoolean()); // null text colour must not unbox to NPE
        ObjectNode placement = p("canvasId", canvasId, "placementId", placementId);
        JsonNode old = call("canvas.placement.get", placement);
        call("canvas.placement.update", placement.deepCopy().put("rotation", 90).put("flipX", true).put("showIds", false).put("showCircle", true));
        assertFalse(call("canvas.placement.get", placement).path("showIds").asBoolean(true));
        undo(); assertEquals(old, call("canvas.placement.get", placement));
    }
    @Test void invalidMaskAndWrongSceneAreRejectedWithoutPartialEdits() {
        JsonNode before = call("screen.mask.get", p("screenId", screenId));
        assertEquals(400, assertThrows(ApiException.class, () -> call("screen.mask.update", p("screenId", screenId, "colorA", 1, "mesh", true))).status());
        assertEquals(before, call("screen.mask.get", p("screenId", screenId)));
        assertEquals(409, assertThrows(ApiException.class, () -> call("screen.mask.update", p("screenId", screenId, "mesh", true).put("sceneId", "other"))).status());
    }
    @Test void editsAnotherSheetWithoutStealingTheEngineersSelection() {
        SchemaSheet selected = model.currentSchemaSheet(SchemaMode.SIGNAL);
        JsonNode second = call("schema.sheet.create", p("mode", "SIGNAL", "name", "Agent sheet"));
        String secondId = second.path("sheet").path("id").asText();
        assertEquals(selected.getId(), model.currentSchemaSheet(SchemaMode.SIGNAL).getId());
        java.util.List<String> notifiedSelections = new java.util.ArrayList<>();
        model.addListener(() -> notifiedSelections.add(model.currentSchemaSheet(SchemaMode.SIGNAL).getId()));
        JsonNode n = call("schema.node.create", p("sheetId", secondId, "type", "SERVER", "label", "Media", "x", 10, "y", 20));
        assertEquals(secondId, n.path("sheetId").asText());
        assertTrue(notifiedSelections.stream().allMatch(selected.getId()::equals));
        assertEquals(1, inspect(secondId).path("nodes").size());
        undo(); assertTrue(inspect(secondId).path("nodes").isEmpty());
    }
    @Test void graphEditsReturnFullDetailsAndRejectCrossSheetOrMissingEndpoints() {
        String a = node("A", 10).path("id").asText(), b = node("B", 400).path("id").asText();
        JsonNode edge = call("schema.edge.create", p("sheetId", sheetId, "fromNodeId", a, "toNodeId", b));
        String eid = edge.path("id").asText(); int depth = model.undoDepth();
        JsonNode changed = call("schema.edge.update", p("sheetId", sheetId, "edgeId", eid, "wireType", "SDI", "wireCount", 2, "lengthM", 15,
                "color", 0x112233, "dashed", true, "fontSize", 20));
        assertEquals(2, changed.path("wireCount").asInt()); assertEquals(0x112233, changed.path("color").asInt()); assertEquals(depth+1, model.undoDepth());
        undo(); assertEquals(edge, inspect(sheetId).path("edges").get(0));
        assertEquals(404, assertThrows(ApiException.class, () -> call("schema.edge.create", p("sheetId", sheetId, "fromNodeId", a, "toNodeId", "missing"))).status());
        assertEquals(1, inspect(sheetId).path("edges").size());
        String otherSheet = call("schema.sheet.create", p("mode", "SIGNAL", "name", "Other"))
                .path("sheet").path("id").asText();
        String otherNode = call("schema.node.create", p("sheetId", otherSheet, "type", "SERVER", "label", "Other", "x", 0, "y", 0))
                .path("id").asText();
        assertEquals(404, assertThrows(ApiException.class, () -> call("schema.edge.create",
                p("sheetId", sheetId, "fromNodeId", a, "toNodeId", otherNode))).status());
        assertEquals(1, inspect(sheetId).path("edges").size());
        call("schema.node.update", p("sheetId", sheetId, "nodeId", a, "positionLocked", true));
        assertEquals("node_locked", assertThrows(ApiException.class, () -> call("schema.node.update", p("sheetId", sheetId, "nodeId", a, "x", 100))).code());
        JsonNode moved = call("schema.node.update", p("sheetId", sheetId, "nodeId", a, "positionLocked", false, "x", 100));
        assertEquals(100, moved.path("x").asInt());
    }
    @Test void connectedCardDeletionNeedsExplicitDisconnectAndUndoRestoresGraph() {
        String a = node("A", 10).path("id").asText(), b = node("B", 400).path("id").asText();
        var ports = ApiJson.MAPPER.createArrayNode().addObject().put("connectorType", "HDMI").put("direction", "OUT").put("count", 1);
        var array = ApiJson.MAPPER.createArrayNode().add(ports);
        JsonNode updated = call("schema.card.add", p("sheetId", sheetId, "nodeId", a, "name", "Output", "ports", array));
        String card = updated.path("cards").get(0).path("id").asText(), port = updated.path("cards").get(0).path("ports").get(0).path("id").asText();
        call("schema.edge.create", p("sheetId", sheetId, "fromNodeId", a, "fromPortId", port, "toNodeId", b));
        JsonNode before = inspect(sheetId);
        ObjectNode remove = p("sheetId", sheetId, "nodeId", a, "cardId", card);
        assertEquals("ports_connected", assertThrows(ApiException.class, () -> call("schema.card.delete", remove)).code());
        assertEquals(before, inspect(sheetId));
        call("schema.card.delete", remove.put("disconnect", true)); assertTrue(inspect(sheetId).path("edges").isEmpty());
        undo(); assertEquals(before, inspect(sheetId));
    }
    @Test void zeroFontResetsOverrideAndDeletingUnusedPowerPortKeepsPlainEdge() {
        String a = node("A", 10).path("id").asText();
        JsonNode defaults = inspect(sheetId).path("nodes").get(0).deepCopy();
        call("schema.node.update", p("sheetId", sheetId, "nodeId", a, "fontSize", 24));
        JsonNode reset = call("schema.node.update", p("sheetId", sheetId, "nodeId", a, "fontSize", 0));
        assertEquals(defaults, reset);
        String powerSheet = runtime.onModelThread(() -> model.currentSchemaSheet(SchemaMode.POWER).getId());
        String source = call("schema.node.create", p("sheetId", powerSheet, "type", "SOURCE", "label", "Source", "x", 0, "y", 0)).path("id").asText();
        String sink = call("schema.node.create", p("sheetId", powerSheet, "type", "DISTRO", "label", "Distro", "x", 300, "y", 0)).path("id").asText();
        JsonNode n = call("schema.powerPort.add", p("sheetId", powerSheet, "nodeId", source,
                "connectorType", "PowerCON", "direction", "OUT", "count", 1, "phaseCount", 1));
        String portId = n.path("powerConnectors").get(0).path("id").asText();
        call("schema.edge.create", p("sheetId", powerSheet, "fromNodeId", source, "toNodeId", sink));
        call("schema.powerPort.delete", p("sheetId", powerSheet, "nodeId", source, "portId", portId));
        assertEquals(1, inspect(powerSheet).path("edges").size());
    }
}
