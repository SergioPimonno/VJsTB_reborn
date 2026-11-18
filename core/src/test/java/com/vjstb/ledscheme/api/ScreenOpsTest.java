package com.vjstb.ledscheme.api;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.fasterxml.jackson.databind.JsonNode;
import com.vjstb.ledscheme.model.CabinetType;
import com.vjstb.ledscheme.model.Project;
import com.vjstb.ledscheme.model.Scene;
import com.vjstb.ledscheme.model.Screen;
import com.vjstb.ledscheme.service.AppModel;
import com.vjstb.ledscheme.store.WorkspaceStore;
import java.io.File;
import java.nio.file.Path;
import java.util.EnumSet;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Правки фазы 2. Главное — обещание пользователю: каждую правку агента можно отменить одним Ctrl+Z, включая
 * правку экрана, который в окне не выбран (снимок его содержимого), и создание/удаление экрана (структурный снимок);
 * правка «чужой» сцены отклоняется, пока сцена не выбрана (отмена приложения живёт только в текущей сцене).
 */
class ScreenOpsTest {

    @TempDir
    Path dir;

    private AppModel model;
    private ApiRuntime runtime;
    private Scene scene;
    private Scene other;
    private CabinetType type;
    private final ApiCaller writer = new ApiCaller("w", "w", EnumSet.of(ApiScope.READ, ApiScope.WRITE));

    @BeforeEach
    void setUp() {
        model = new AppModel(new WorkspaceStore(new File(dir.toFile(), "workspace.json")));
        type = new CabinetType();
        type.setName("P3");
        type.setWidthMm(500);
        type.setHeightMm(500);
        type.setResolutionWidth(128);
        type.setResolutionHeight(128);
        type.setPowerConsumptionW(150);
        type.setWeightKg(12);
        model.addCabinetType(type);
        Project p = model.addProject("P");
        model.selectProject(p);
        scene = model.addScene("S");
        other = model.addScene("Другая");
        model.selectScene(scene);
        runtime = new ApiRuntime(model, ExternalApi.defaultRegistry());
    }

    private JsonNode call(String op, String json) throws Exception {
        return ApiJson.MAPPER.valueToTree(runtime.invoke(writer, op, ApiJson.MAPPER.readTree(json), null).result());
    }

    private String createScreen(String name) throws Exception {
        return call("screen.create", "{\"sceneId\":\"" + scene.getId() + "\",\"name\":\"" + name
                + "\",\"cabinetTypeId\":\"" + type.getId() + "\",\"rows\":2,\"cols\":3}").path("id").asText();
    }

    private Screen screen(String id) {
        return scene.getScreens().stream().filter(s -> s.getId().equals(id)).findFirst().orElseThrow();
    }

    @Test
    void createIsUndoneWithOneStep() throws Exception {
        String id = createScreen("A");
        assertEquals(1, scene.getScreens().size());
        assertEquals("API: Новый экран", model.undoLabels().get(0));
        model.undo();
        assertEquals(0, scene.getScreens().size());
        assertTrue(id.length() > 0);
    }

    @Test
    void secondScreenIsPlacedRightOfTheFirst() throws Exception {
        createScreen("A");
        String b = createScreen("B");
        assertTrue(screen(b).getPosXMm() >= 1500, "правее экрана шириной 3×500 мм");
    }

    @Test
    void editOfAnotherScreenIsUndoneEvenIfItIsNotSelected() throws Exception {
        String id = createScreen("A");
        model.selectScreen(null);
        call("screen.move", "{\"sceneId\":\"" + scene.getId() + "\",\"screenId\":\"" + id
                + "\",\"posXMm\":5000,\"posYMm\":700}");
        assertEquals(5000, screen(id).getPosXMm(), 1e-9);
        model.undo();
        assertEquals(0, screen(id).getPosXMm(), 1e-9, "позиция не выбранного экрана вернулась");

        call("screen.update", "{\"sceneId\":\"" + scene.getId() + "\",\"screenId\":\"" + id + "\",\"name\":\"Левый\"}");
        assertEquals("Левый", screen(id).getName());
        model.undo();
        assertEquals("A", screen(id).getName());
    }

    @Test
    void gridChangeResizesScreen() throws Exception {
        String id = createScreen("A");
        JsonNode s = call("screen.update", "{\"sceneId\":\"" + scene.getId() + "\",\"screenId\":\"" + id
                + "\",\"rows\":4,\"cols\":6}");
        assertEquals(4, s.path("rows").asInt());
        assertEquals(24, s.path("activeCabinets").asInt());
    }

    @Test
    void hidingCellsIsUndoable() throws Exception {
        String id = createScreen("A");
        JsonNode d = call("screen.setCellsHidden", "{\"sceneId\":\"" + scene.getId() + "\",\"screenId\":\"" + id
                + "\",\"cells\":[{\"row\":0,\"col\":0},{\"row\":1,\"col\":2}],\"hidden\":true}");
        assertEquals(2, d.path("hiddenCells").size());
        assertEquals(4, d.path("summary").path("activeCabinets").asInt());
        model.undo();
        assertEquals(0, screen(id).getCabinets().stream().filter(c -> c.isHidden()).count());
    }

    @Test
    void deleteIsUndoable() throws Exception {
        String id = createScreen("A");
        call("screen.delete", "{\"sceneId\":\"" + scene.getId() + "\",\"screenId\":\"" + id + "\"}");
        assertEquals(0, scene.getScreens().size());
        model.undo();
        assertEquals(1, scene.getScreens().size());
    }

    @Test
    void editOfNotSelectedSceneIsRejected() {
        ApiException e = assertThrows(ApiException.class, () -> call("screen.create", "{\"sceneId\":\""
                + other.getId() + "\",\"name\":\"X\",\"cabinetTypeId\":\"" + type.getId() + "\",\"rows\":1,\"cols\":1}"));
        assertEquals("scene_not_current", e.code());
        assertEquals(0, other.getScreens().size());
    }

    @Test
    void badCellRollsBackWholeEdit() throws Exception {
        String id = createScreen("A");
        int depth = model.undoDepth();
        ApiException e = assertThrows(ApiException.class, () -> call("screen.setCellsHidden", "{\"sceneId\":\""
                + scene.getId() + "\",\"screenId\":\"" + id + "\",\"cells\":[{\"row\":0,\"col\":0},{\"row\":9,\"col\":9}],"
                + "\"hidden\":true}"));
        assertEquals(400, e.status());
        assertEquals(0, screen(id).getCabinets().stream().filter(c -> c.isHidden()).count());
        assertEquals(depth, model.undoDepth());
    }

    @Test
    void checksAndChainsReadTheScene() throws Exception {
        createScreen("A");
        JsonNode chains = call("calc.chains", "{}");
        assertTrue(chains.isArray());
        JsonNode issues = call("check.scene", "{\"sceneId\":\"" + scene.getId() + "\"}");
        assertTrue(issues.isArray());
    }

    @Test
    void newSceneIsAddedToOpenProject() throws Exception {
        JsonNode s = call("scene.create", "{\"name\":\"Третья\"}");
        assertEquals("Третья", s.path("name").asText());
        assertEquals(3, model.getCurrentProject().getScenes().size());
    }
}
