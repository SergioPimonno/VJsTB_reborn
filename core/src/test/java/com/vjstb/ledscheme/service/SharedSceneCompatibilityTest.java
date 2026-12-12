package com.vjstb.ledscheme.service;

import com.fasterxml.jackson.databind.*;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.vjstb.ledscheme.model.*;
import com.vjstb.ledscheme.model.FreeStructure.*;
import com.vjstb.ledscheme.store.WorkspaceStore;
import com.vjstb.ledscheme.sync.CloudProjectJson;
import java.nio.file.*;
import java.util.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import static org.junit.jupiter.api.Assertions.*;

/** Closure of the failing 3.0.1 probe: retain both spatial formats, never flatten variants,
 * and keep 3.1 screen-bound symbols and montage references through copies and persistence. */
class SharedSceneCompatibilityTest {
    @TempDir Path dir;
    private static final ObjectMapper JSON = new ObjectMapper().disable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES);
    private AppModel model;
    @AfterEach void save() { if (model != null) model.flushPendingSave(); }

    private AppModel fixture(boolean shared) {
        model = new AppModel(new WorkspaceStore(dir.resolve("workspace.json").toFile()));
        CabinetType type = new CabinetType(); type.setName("500"); type.setWidthMm(500); type.setHeightMm(500);
        model.addCabinetType(type); model.selectProject(model.addProject("Compatibility")); model.selectScene(model.addScene("S"));
        Screen a = model.addScreen("A", type.getId(), 1, 2, 0, 0);
        Screen b = model.addScreen("B", type.getId(), 1, 2, 0, 0);
        a.setStructurePeremychkaByRung(true); b.setStructurePeremychkaByRung(true);
        StageVizLayout first = model.addStageVizLayout("A"), second = model.addStageVizLayout("B");
        first.getPlacements().clear(); second.getPlacements().clear();
        first.getPlacements().add(new StageVizPlacement(a.getId(), 1000, 0, 0, 0));
        first.getPlacements().add(new StageVizPlacement(b.getId(), 2000, 0, 0, 0));
        second.getPlacements().add(new StageVizPlacement(a.getId(), 9000, 800, -500, 45));
        second.getPlacements().add(new StageVizPlacement(b.getId(), 10000, 800, -500, 45));
        if (shared) {
            first.getAttachments().put(b.getId(), new StageVizLayout.Attachment(a.getId(), true, 180, true));
            second.getAttachments().put(b.getId(), new StageVizLayout.Attachment(null, false, 90, false));
            model.getCurrentScene().setActiveStageVizLayoutId(first.getId());
            SceneSpace.projectToScreens(model.getCurrentScene(), first, model::typeOf, model.getWorkspace());
        }
        model.selectScreen(a);
        return model;
    }
    private JsonNode json(Object value) { return JSON.valueToTree(value); }
    private StageVizPlacement pose(Screen s) { return PrerigLayouts.placement(s, model.typeOf(s), model.getWorkspace()); }

    @Test void historicalProbeFieldsSurviveWithoutMigrationOrLoss() throws Exception {
        String old = """
                {"id":"s","name":"Shared 3.0.1","activeStageVizLayoutId":"layout-a",
                "screens":[{"id":"screen-a","name":"A"},{"id":"screen-b","name":"B"}],
                "stageVizLayouts":[{"id":"layout-a","name":"Variant A","attachments":{
                "screen-b":{"referenceId":"screen-a","right":true,"angleDeg":90,"toward":true}}},
                {"id":"layout-b","name":"Variant B","attachments":{}}]}
                """;
        JsonNode input = JSON.readTree(old), saved = json(JSON.readValue(old, Scene.class));
        assertEquals(input.path("activeStageVizLayoutId"), saved.path("activeStageVizLayoutId"));
        var link = saved.at("/stageVizLayouts/0/attachments/screen-b");
        assertEquals("screen-a", link.path("referenceId").asText());
        assertTrue(link.path("right").asBoolean()); assertTrue(link.path("toward").asBoolean());
        assertEquals(90, link.path("angleDeg").asDouble());
        assertEquals(input.at("/stageVizLayouts/1/attachments"), saved.at("/stageVizLayouts/1/attachments"));
    }

    @Test void setupMoveAndUndoPreserveInactiveVariantAndItsAttachments() {
        fixture(true); Scene scene = model.getCurrentScene(); Screen a = model.getCurrentScreen();
        var first = scene.getStageVizLayouts().getFirst(); var second = scene.getStageVizLayouts().getLast();
        JsonNode inactive = json(second), before = json(scene); int depth = model.undoDepth();
        var moved = new StageVizPlacement(a.getId(), 3000, 400, -200, 20);
        model.movePrerigScreens(Map.of(a.getId(), moved));
        assertTrue(SceneSpace.samePose(moved, first.placementFor(a.getId())));
        assertEquals(inactive, json(second)); assertEquals(depth + 1, model.undoDepth());
        model.undo(); assertEquals(before, json(scene));
    }

    @Test void editingInactiveVariantDoesNotMoveActiveEngineeringPoseOrSymbols() {
        fixture(true); Screen a = model.getCurrentScreen(); var scene = model.getCurrentScene();
        var first = model.activeStageVizLayout(); var second = scene.getStageVizLayouts().getLast();
        var symbol = model.insertScreenSymbol(a, template(), Pose.of(20, 30, 40, 10, 15, 20));
        JsonNode active = json(first), screen = json(a); var geometry = FreeStructureGeometry.evaluate(symbol, scene);
        model.moveSceneScreens(second, Map.of(a.getId(), new StageVizPlacement(a.getId(), -8000, 600, 7000, 75)));
        assertEquals(active, json(first)); assertEquals(screen, json(a));
        assertEquals(geometry, FreeStructureGeometry.evaluate(symbol, scene));
    }

    @Test void selectingAnEmptyAttachmentVariantDoesNotCopyThePreviousConnection() {
        fixture(true); var second = model.stageVizLayouts().getLast(); second.getAttachments().clear();
        Screen b = model.getCurrentScene().getScreens().getLast();
        model.selectStageVizLayout(second);
        assertNull(b.getStructureAttachRefId());
        model.selectStageVizLayout(model.stageVizLayouts().getFirst());
        assertEquals(model.getCurrentScreen().getId(), b.getStructureAttachRefId());
    }

    @ParameterizedTest @ValueSource(booleans = {true, false})
    void bothFormatsSurviveWorkspacePortableAndCloudSaveReopen(boolean shared) throws Exception {
        fixture(shared); Scene scene = model.getCurrentScene(); Screen a = model.getCurrentScreen();
        var symbol = model.insertScreenSymbol(a, template(), Pose.of(200, 30, 80, 15, 25, 35));
        var montage = new MontageDocument(); var page = new MontageDocument.Page(); var block = new MontageDocument.Block();
        block.kind = MontageDocument.Kind.STRUCTURE_PREVIEW; block.screenId = a.getId(); block.stageVizLayoutId = model.stageVizLayouts().getLast().getId();
        page.blocks.add(block); montage.pages.add(page); model.setMontageDocument(montage);
        JsonNode original = json(model.getCurrentProject());
        Path portable = dir.resolve("project.json"); JSON.writeValue(portable.toFile(), model.getCurrentProject());
        String cloud = CloudProjectJson.write(model.getCurrentProject(), model.getWorkspace(), JSON);
        assertEquals(original, json(JSON.readValue(portable.toFile(), Project.class)));
        assertEquals(original, json(JSON.readValue(cloud, Project.class)));
        model.flushPendingSave();
        var reopened = new AppModel(new WorkspaceStore(dir.resolve("workspace.json").toFile()));
        var p = reopened.getProjects().getFirst(); assertEquals(original, json(p));
        reopened.selectProject(p); reopened.selectScene(p.getScenes().getFirst());
        assertEquals(shared, reopened.activeStageVizLayout() != null);
        assertEquals(original, json(p)); // Selection alone must not migrate either format.
        assertEquals(json(symbol), json(p.getScenes().getFirst().getFreeStructureAssemblies().getFirst()));
        assertEquals(json(montage), json(p.getScenes().getFirst().getMontageDocument()));
        reopened.flushPendingSave();
    }

    @Test void projectAndSceneCopyRemapActiveVariantAttachmentKeysAndReferencesAndMontage() {
        fixture(true); Scene original = model.getCurrentScene(); Screen a = model.getCurrentScreen();
        model.insertScreenSymbol(a, template(), Pose.IDENTITY);
        var doc = new MontageDocument(); var page = new MontageDocument.Page(); var block = new MontageDocument.Block();
        block.kind = MontageDocument.Kind.STRUCTURE_PREVIEW; block.screenId = a.getId(); block.stageVizLayoutId = model.activeStageVizLayout().getId();
        page.blocks.add(block); doc.pages.add(page); original.setMontageDocument(doc);
        JsonNode before = json(original);
        for (Scene copy : List.of(ProjectCopies.copyScene(original, "Copy"), ProjectCopies.copy(model.getCurrentProject(), "Copy").getScenes().getFirst())) {
            String newA = copy.getScreens().getFirst().getId(), newB = copy.getScreens().getLast().getId();
            assertNotEquals(a.getId(), newA);
            assertEquals(copy.getStageVizLayouts().getFirst().getId(), copy.getActiveStageVizLayoutId());
            assertNotEquals(original.getActiveStageVizLayoutId(), copy.getActiveStageVizLayoutId());
            assertEquals(newA, SceneSpace.active(copy).getAttachments().get(newB).referenceId());
            assertFalse(SceneSpace.active(copy).getAttachments().containsKey(a.getId()));
            assertEquals(newA, copy.getFreeStructureAssemblies().getFirst().screenId());
            assertEquals(copy.getActiveStageVizLayoutId(), copy.getMontageDocument().pages.getFirst().blocks.getFirst().stageVizLayoutId);
            assertEquals(before, json(original));
        }
    }

    @Test void sharedVariantSelectionKeepsLocalSymbolAndInactiveWorldGeometry() {
        fixture(true); Screen a = model.getCurrentScreen(); Scene scene = model.getCurrentScene();
        Assembly symbol = model.insertScreenSymbol(a, template(), Pose.of(100, 50, -20, 13, 27, 8));
        var first = model.activeStageVizLayout(); var other = model.stageVizLayouts().getLast();
        var inactiveGeometry = FreeStructureGeometry.evaluate(symbol, scene, other, model::typeOf, model.getWorkspace());
        model.movePrerigScreens(Map.of(a.getId(), new StageVizPlacement(a.getId(), 4400, 700, 300, 65)));
        assertEquals(symbol, scene.getFreeStructureAssemblies().getFirst());
        var after = FreeStructureGeometry.evaluate(symbol, scene, other, model::typeOf, model.getWorkspace());
        assertTrue(FreeStructureOps.coincident(inactiveGeometry.boxes().getFirst().centre(), after.boxes().getFirst().centre()));
        model.selectStageVizLayout(other);
        assertTrue(SceneSpace.samePose(other.placementFor(a.getId()), pose(a)));
        model.selectStageVizLayout(first); model.undo();
        assertEquals(symbol, scene.getFreeStructureAssemblies().getFirst());
    }

    @Test void unresolvedActiveLayoutAndMissingLibraryIdsStayUnresolved() throws Exception {
        Scene scene = JSON.readValue("""
                {"id":"missing-scene","activeStageVizLayoutId":"missing-layout",
                 "screens":[{"id":"missing-screen","cabinetTypeId":"missing-cabinet"}],
                 "stageVizLayouts":[{"id":"saved-layout","attachments":{"missing-screen":
                   {"referenceId":"missing-reference","right":false,"angleDeg":30,"toward":true}}}]}
                """, Scene.class);
        JsonNode before = json(scene); assertNull(SceneSpace.active(scene));
        Project p = new Project("Missing"); p.getScenes().add(scene);
        var archive = JSON.readTree(CloudProjectJson.write(p, new Workspace(), JSON));
        assertEquals(before, archive.path("scenes").get(0));
        Scene copy = ProjectCopies.copyScene(scene, "Copy");
        assertEquals("missing-layout", copy.getActiveStageVizLayoutId());
        assertEquals("missing-cabinet", copy.getScreens().getFirst().getCabinetTypeId());
        assertEquals("missing-reference", copy.getStageVizLayouts().getFirst().getAttachments().values().iterator().next().referenceId());
    }

    private static Template template() {
        return new Template("support", 1, "Support", List.of(new PhysicalPart("plate",600,400,60,0,0,0,null)), List.of());
    }
}
