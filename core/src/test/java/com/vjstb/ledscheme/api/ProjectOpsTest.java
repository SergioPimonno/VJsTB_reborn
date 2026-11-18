package com.vjstb.ledscheme.api;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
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
 * Операции чтения фазы 1 и выбор сцены: ИИ-агент должен увидеть структуру проекта и характеристики экранов, не
 * открывая окно, а выбор сцены — не сбрасывать стек отмены пользователя, если сцена уже выбрана (AppModel.selectScene
 * чистит стек всегда).
 */
class ProjectOpsTest {

    @TempDir
    Path dir;

    private AppModel model;
    private ApiRuntime runtime;
    private Scene sceneA;
    private Scene sceneB;
    private Screen screen;
    private final ApiCaller reader = new ApiCaller("r", "r", EnumSet.of(ApiScope.READ));
    private final ApiCaller writer = new ApiCaller("w", "w", EnumSet.of(ApiScope.READ, ApiScope.WRITE));

    @BeforeEach
    void setUp() {
        model = new AppModel(new WorkspaceStore(new File(dir.toFile(), "workspace.json")));
        CabinetType ct = new CabinetType();
        ct.setName("Test P3 500x500");
        ct.setCompany("ACME");
        ct.setWidthMm(500);
        ct.setHeightMm(500);
        ct.setResolutionWidth(128);
        ct.setResolutionHeight(128);
        ct.setPowerConsumptionW(150);
        ct.setWeightKg(12);
        model.addCabinetType(ct);
        Project p = model.addProject("Фестиваль");
        model.selectProject(p);
        sceneA = model.addScene("Главная");
        sceneB = model.addScene("Малая");
        model.selectScene(sceneA);
        screen = model.addScreen("Центр", ct.getId(), 2, 4, 0, 0);
        runtime = new ApiRuntime(model, ExternalApi.defaultRegistry());
    }

    private JsonNode call(ApiCaller c, String op, String paramsJson) throws Exception {
        JsonNode params = paramsJson == null ? null : ApiJson.MAPPER.readTree(paramsJson);
        return ApiJson.MAPPER.valueToTree(runtime.invoke(c, op, params, null).result());
    }

    @Test
    void listsProjectsAndScenes() throws Exception {
        JsonNode projects = call(reader, "project.list", null);
        assertEquals("Фестиваль", projects.get(0).path("name").asText());
        assertTrue(projects.get(0).path("current").asBoolean());
        JsonNode scenes = call(reader, "scene.list", null);
        assertEquals(2, scenes.size());
        assertTrue(scenes.get(0).path("current").asBoolean());
    }

    @Test
    void sceneAndScreenCarryComputedCharacteristics() throws Exception {
        JsonNode scene = call(reader, "scene.get", "{\"sceneId\":\"" + sceneA.getId() + "\"}");
        JsonNode s = scene.path("screens").get(0);
        assertEquals("Центр", s.path("name").asText());
        assertEquals(2000.0, s.path("widthMm").asDouble(), 1e-9);
        assertEquals(512, s.path("resolutionWidthPx").asInt());
        assertEquals(8, scene.path("totalCabinets").asInt());
        assertEquals(1200.0, scene.path("totalPowerW").asDouble(), 1e-9);

        JsonNode details = call(reader, "screen.get", "{\"screenId\":\"" + screen.getId() + "\"}");
        assertEquals(sceneA.getId(), details.path("sceneId").asText());
        assertEquals(0, details.path("hiddenCells").size());
    }

    @Test
    void unknownIdIs404() {
        ApiException e = assertThrows(ApiException.class,
                () -> call(reader, "screen.get", "{\"screenId\":\"нет\"}"));
        assertEquals(404, e.status());
    }

    @Test
    void librarySearchFindsByCompany() throws Exception {
        JsonNode found = call(reader, "library.cabinets", "{\"query\":\"acme\"}");
        assertEquals(1, found.size());
        assertEquals(128, found.get(0).path("resolutionWidthPx").asInt());
    }

    @Test
    void selectingSceneNeedsWriteAndKeepsUndoWhenAlreadyCurrent() throws Exception {
        assertThrows(ApiException.class, () -> call(reader, "scene.select", "{\"sceneId\":\"" + sceneB.getId() + "\"}"));
        model.addCanvas("правка пользователя", 100, 100);
        int depth = model.undoDepth();
        assertTrue(depth > 0, "у пользователя есть что отменять");
        call(writer, "scene.select", "{\"sceneId\":\"" + sceneA.getId() + "\"}");
        assertEquals(depth, model.undoDepth(), "повторный выбор той же сцены не трогает стек отмены");

        JsonNode st = call(writer, "scene.select", "{\"sceneId\":\"" + sceneB.getId() + "\"}");
        assertEquals("Малая", st.path("currentScene").path("name").asText());
        assertEquals(sceneB, model.getCurrentScene());
        assertFalse(model.undoLabels().stream().anyMatch(l -> l.startsWith("API:")), "выбор — не правка");
    }
}
