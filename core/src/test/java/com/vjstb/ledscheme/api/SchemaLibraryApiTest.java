package com.vjstb.ledscheme.api;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.vjstb.ledscheme.model.*;
import com.vjstb.ledscheme.service.AppModel;
import com.vjstb.ledscheme.store.WorkspaceStore;
import java.nio.file.Path;
import java.util.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.io.TempDir;
import static org.junit.jupiter.api.Assertions.*;

/** Engineer's agent had to take over the GUI for library saves and node appearance.
 * Verify actual API round trips, independent sockets, explicit replacement, permissions and UI-equivalent undo. */
class SchemaLibraryApiTest {
    @TempDir Path dir;
    ApiRuntime runtime; AppModel model; SchemaNode node; String sceneId, sheetId;
    final ApiCaller writer = new ApiCaller("engineering", "test", EnumSet.allOf(ApiScope.class));
    @BeforeEach void setUp() {
        model = new AppModel(new WorkspaceStore(dir.resolve("workspace.json").toFile()));
        runtime = new ApiRuntime(model, ExternalApi.defaultRegistry());
        runtime.onModelThread(() -> {
            model.selectProject(model.addProject("P")); model.selectScene(model.addScene("S"));
            sceneId = model.getCurrentScene().getId(); sheetId = model.currentSchemaSheet(SchemaMode.SIGNAL).getId();
            node = model.addSchemaNode(SchemaMode.SIGNAL, SchemaNodeType.SERVER, "Media", 20, 30, null);
            CardPort port = new CardPort("SDI", PortDirection.OUT, 4); port.setRole(InterfaceRole.SYNC); port.setThru(true);
            node.getCards().add(new SchemaCard("Outputs", new ArrayList<>(List.of(port))));
            node.getPowerConnectors().add(new CardPort("PowerCON", PortDirection.IN, 1));
            return null;
        });
    }
    ObjectNode params() { return ApiJson.MAPPER.createObjectNode().put("sceneId", sceneId).put("sheetId", sheetId).put("nodeId", node.getId()); }
    JsonNode call(String op, ObjectNode p) { return ApiJson.MAPPER.valueToTree(runtime.invoke(writer, op, p, runtime.revision()).result()); }
    JsonNode save(ObjectNode p) { return call("schema.node.saveToLibrary", p); }
    @Test void previewAndSaveDoNotSelectASceneAndDeepCopyAllSockets() {
        runtime.onModelThread(() -> { model.selectScene(model.addScene("Other")); return null; });
        Scene selected = model.getCurrentScene(); int depth = model.undoDepth(); long revision = runtime.revision();
        ObjectNode p = params().put("name", "Template");
        JsonNode preview = call("schema.node.library.preview", p);
        assertEquals(revision, runtime.revision()); assertTrue(preview.path("canSave").asBoolean());
        assertEquals(1, preview.path("cardPorts").asInt()); assertEquals(1, preview.path("powerConnectors").asInt());
        assertTrue(preview.path("existingPersonalPreset").isNull());
        JsonNode saved = save(p.put("description", "Independent equipment")).path("preset");
        assertFalse(saved.path("id").asText().isBlank());
        assertNotEquals(node.getCards().getFirst().getId(), saved.path("cards").get(0).path("id").asText());
        assertNotEquals(node.getCards().getFirst().getPorts().getFirst().getId(), saved.path("cards").get(0).path("ports").get(0).path("id").asText());
        assertNotEquals(node.getPowerConnectors().getFirst().getId(), saved.path("powerConnectors").get(0).path("id").asText());
        assertEquals("SYNC", saved.path("cards").get(0).path("ports").get(0).path("role").asText());
        assertSame(selected, model.getCurrentScene()); assertEquals(depth, model.undoDepth());
        JsonNode read = call("library.entries", ApiJson.MAPPER.createObjectNode().put("category", "equipment").put("id", saved.path("id").asText()));
        assertEquals(saved, read.path("records").get(0));
        runtime.onModelThread(() -> { node.getCards().getFirst().getPorts().getFirst().setCount(99); return null; });
        assertEquals(4, model.equipmentPresetById(saved.path("id").asText()).getCards().getFirst().getPorts().getFirst().getCount());
    }
    @Test void duplicateRequiresExplicitReplacementWhichPreservesMetadataAndId() {
        ObjectNode p = params().put("name", "Template");
        JsonNode first = save(p.deepCopy().put("description", "Keep this")).path("preset");
        int size = model.getEquipmentPresets().size(); long rev = runtime.revision();
        assertEquals("preset_exists", assertThrows(ApiException.class, () -> save(p)).code());
        assertEquals(size, model.getEquipmentPresets().size()); assertEquals(rev, runtime.revision());
        String id = first.path("id").asText();
        assertEquals(id, call("schema.node.library.preview", p).path("existingPersonalPreset").path("id").asText());
        runtime.onModelThread(() -> { node.getCards().getFirst().getPorts().getFirst().setCount(7); return null; });
        JsonNode result = save(p.deepCopy().put("replacePresetId", id));
        assertTrue(result.path("replaced").asBoolean()); assertEquals(id, result.path("preset").path("id").asText());
        assertEquals("Keep this", result.path("preset").path("description").asText());
        assertEquals(7, result.path("preset").path("cards").get(0).path("ports").get(0).path("count").asInt());
        assertEquals(size, model.getEquipmentPresets().size());
    }
    @Test void sharedWrongTargetStaleRevisionAndReaderCannotSave() {
        EquipmentPreset shared = new EquipmentPreset(SchemaMode.SIGNAL, SchemaNodeType.SERVER, "Template", "");
        runtime.onModelThread(() -> { model.getWorkspace().getSharedEquipmentPresets().add(shared); return null; });
        ObjectNode p = params().put("name", "Template");
        assertEquals(403, assertThrows(ApiException.class, () -> save(p.deepCopy().put("replacePresetId", shared.getId()))).status());
        assertEquals(404, assertThrows(ApiException.class, () -> save(p.deepCopy().put("nodeId", "unknown"))).status());
        assertEquals(400, assertThrows(ApiException.class, () -> runtime.invoke(writer, "schema.node.saveToLibrary", p, null)).status());
        assertEquals(409, assertThrows(ApiException.class, () -> runtime.invoke(writer, "schema.node.saveToLibrary", p, 0L)).status());
        ApiCaller reader = new ApiCaller("reader", "reader", EnumSet.of(ApiScope.READ));
        assertEquals(403, assertThrows(ApiException.class, () -> runtime.invoke(reader, "schema.node.saveToLibrary", p, runtime.revision())).status());
        assertTrue(model.getWorkspace().getEquipmentPresets().isEmpty()); assertTrue(shared.getCards().isEmpty());
    }
    @Test void invalidSaveDoesNotPartiallyModifyLibrary() {
        String id = save(params().put("name", "Template")).path("preset").path("id").asText();
        JsonNode before = ApiJson.MAPPER.valueToTree(model.getEquipmentPresets());
        assertEquals(400, assertThrows(ApiException.class, () -> save(params().put("name", "Wrong").put("replacePresetId", id))).status());
        assertEquals(400, assertThrows(ApiException.class, () -> save(params().put("name", "Template").put("replacePresetId", id).put("description", "No"))).status());
        runtime.onModelThread(() -> { node.getCards().clear(); node.getPowerConnectors().clear(); return null; });
        assertFalse(call("schema.node.library.preview", params().put("name", "Empty")).path("canSave").asBoolean());
        assertEquals(400, assertThrows(ApiException.class, () -> save(params().put("name", "Empty"))).status());
        assertEquals(before, ApiJson.MAPPER.valueToTree(model.getEquipmentPresets()));
    }
    @Test void appearanceTypeMatchesContextMenuAndIsUndoableWithoutChangingPorts() {
        JsonNode original = ApiJson.MAPPER.valueToTree(node); int depth = model.undoDepth();
        JsonNode changed = call("schema.node.update", params().put("type", "DISTRO"));
        assertEquals("DISTRO", changed.path("type").asText()); assertEquals(original.path("label"), changed.path("label"));
        assertEquals(original.path("cards"), changed.path("cards")); assertEquals(depth + 1, model.undoDepth());
        call("model.undo", ApiJson.MAPPER.createObjectNode());
        JsonNode restored = call("schema.inspect", params().removeAll().put("sceneId", sceneId).put("sheetId", sheetId)).path("nodes").get(0);
        assertEquals(original, restored);
        assertEquals(400, assertThrows(ApiException.class, () -> call("schema.node.update", params().put("type", "SCREEN").put("label", "Bad"))).status());
        assertEquals(original, call("schema.inspect", ApiJson.MAPPER.createObjectNode().put("sceneId", sceneId).put("sheetId", sheetId)).path("nodes").get(0));
    }
}
