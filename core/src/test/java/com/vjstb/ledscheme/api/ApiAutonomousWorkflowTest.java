package com.vjstb.ledscheme.api;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.vjstb.ledscheme.model.CabinetType;
import com.vjstb.ledscheme.model.EquipmentPreset;
import com.vjstb.ledscheme.model.PowerConnectorType;
import com.vjstb.ledscheme.service.AppModel;
import com.vjstb.ledscheme.store.WorkspaceStore;
import java.nio.file.Path;
import java.util.EnumSet;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Небольшое автономное задание агенту (2026-11-17): собрать сетап из пустого рабочего пространства,
 * прочитать получившиеся экраны, цепочки и канвас и отменить правки через тот же API. Библиотека здесь
 * синтетическая и хранится рядом с workspace в {@code @TempDir}; окна, сеть и рабочие данные не нужны.
 *
 * <p>Негативные сценарии фиксируют найденные при проверке API ошибки: параметры молча превращались в нули,
 * порты повторялись, один слишком большой кабинет обходил проверку перегруза, отрицательное размещение
 * считалось помещающимся. Ошибка после временного выбора другого экрана или при полной истории отмены
 * должна оставить прежние данные, выбор и доступные шаги отмены.
 */
class ApiAutonomousWorkflowTest {

    @TempDir
    Path dir;

    private AppModel model;
    private ApiRuntime runtime;
    private CabinetType cabinet;
    private EquipmentPreset controller;
    private String sceneId;
    private long revision;
    private final ApiCaller writer = new ApiCaller("autonomous-test", "test",
            EnumSet.of(ApiScope.READ, ApiScope.WRITE));

    @BeforeEach
    void setUp() {
        model = new AppModel(new WorkspaceStore(dir.resolve("workspace.json").toFile()));
        runtime = new ApiRuntime(model, ExternalApi.defaultRegistry());
        runtime.onModelThread(() -> {
            cabinet = newCabinet("Synthetic 500", 128, 150);
            model.addCabinetType(cabinet);
            controller = model.addControllerPreset("Synthetic four-port", "Test", 4, 1000, 1, false, List.of());
            return null;
        });
        revision = runtime.revision();
    }

    @Test
    void buildsASetupFromAnEmptyWorkspaceAndReadsBackAndUndoesItsEdits() {
        assertTrue(call("project.list").isEmpty());
        assertFalse(call("model.state").hasNonNull("currentProject"));
        createProjectAndScene();
        assertEquals(cabinet.getId(), call("library.cabinets", "query", "Synthetic").get(0).path("id").asText());
        assertEquals(controller.getId(), call("library.equipment", "query", "Synthetic").get(0).path("id").asText());

        String screenId = createScreen("Main", cabinet.getId(), 2, 3);
        JsonNode added = addController(screenId);
        assertEquals(4, added.path("ports").size());
        JsonNode beforeChains = call("screen.get", "screenId", screenId);
        JsonNode power = call("chains.auto", chainParams(screenId, "power").put("maxCabinets", 2));
        JsonNode signal = call("chains.auto", chainParams(screenId, "signal"));
        assertCompleteChains(power, "power", screenId, 6);
        assertCompleteChains(signal, "signal", screenId, 6);

        String canvasId = createCanvas();
        JsonNode laidOut = call("canvas.autoLayout", "sceneId", sceneId, "canvasId", canvasId);
        assertTrue(laidOut.path("fits").asBoolean());
        assertEquals(1, laidOut.path("placements").size());
        JsonNode placement = laidOut.path("placements").get(0);
        assertEquals(screenId, placement.path("screenId").asText());
        assertEquals(384, placement.path("widthPx").asInt());
        assertEquals(256, placement.path("heightPx").asInt());
        assertEquals(laidOut, call("canvas.list", "sceneId", sceneId).get(0));

        JsonNode screen = call("screen.get", "screenId", screenId);
        assertEquals(6, screen.path("cells").size());
        assertEquals(6, screen.path("summary").path("activeCabinets").asInt());
        for (JsonNode cell : screen.path("cells")) {
            assertFalse(cell.path("hidden").asBoolean());
            assertTrue(cell.hasNonNull("powerChainId"));
            assertTrue(cell.hasNonNull("signalChainId"));
        }
        JsonNode scene = call("scene.get", "sceneId", sceneId);
        assertEquals(6, scene.path("totalCabinets").asInt());
        assertEquals(900, scene.path("totalPowerW").asDouble(), 1e-9);
        assertEquals(power.size() + signal.size(), call("calc.chains", "sceneId", sceneId).size());
        assertEquals(signal.size(), call("controller.list", "sceneId", sceneId).get(0).path("portsWithChains").size());
        assertTrue(call("check.scene", "sceneId", sceneId).isEmpty());

        JsonNode beforeMove = call("screen.get", "screenId", screenId);
        long beforeRevision = revision;
        call("screen.move", screenParams(screenId).put("posXMm", 1234).put("posYMm", 567));
        assertTrue(revision > beforeRevision);
        call("model.undo", "count", 1);
        assertEquals(beforeMove, call("screen.get", "screenId", screenId));
        call("model.undo", "count", 1); // вся автоматическая раскладка канваса — один шаг
        assertTrue(call("canvas.list", "sceneId", sceneId).get(0).path("placements").isEmpty());
        call("model.undo", "count", 1); // создание канваса
        assertTrue(call("canvas.list", "sceneId", sceneId).isEmpty());
        call("model.undo", "count", 1); // цепочки сигнала
        assertCompleteChains(call("calc.chains", "sceneId", sceneId), "power", screenId, 6);
        call("model.undo", "count", 1); // цепочки питания
        assertTrue(call("calc.chains", "sceneId", sceneId).isEmpty());
        assertEquals(beforeChains, call("screen.get", "screenId", screenId), "отмена возвращает и фазы кабинетов");
        call("model.undo", "count", 1); // контроллер
        assertTrue(call("controller.list", "sceneId", sceneId).isEmpty());
        call("model.undo", "count", 1); // экран
        assertTrue(call("scene.get", "sceneId", sceneId).path("screens").isEmpty());
        assertEquals(0, call("model.state").path("undoDepth").asInt());
    }

    @Test
    void missingCoordinatesAreRejectedInsteadOfMovingToZero() {
        createProjectAndScene();
        String screenId = createScreen("Main", cabinet.getId(), 2, 3);
        call("screen.move", screenParams(screenId).put("posXMm", 700).put("posYMm", 900));
        String canvasId = createCanvas();
        call("canvas.place", "sceneId", sceneId, "canvasId", canvasId, "screenId", screenId, "x", 100, "y", 200);
        assertRejectedWithoutSceneChanges("screen.move", screenParams(screenId), 400, "bad_request");
        assertRejectedWithoutSceneChanges("screen.move", screenParams(screenId).put("posXMm", 50), 400, "bad_request");
        assertRejectedWithoutSceneChanges("canvas.place",
                params("sceneId", sceneId, "canvasId", canvasId, "screenId", screenId), 400, "bad_request");
    }

    @Test
    void fractionalGridSizesAreRejectedInsteadOfBeingTruncated() {
        createProjectAndScene();
        String screenId = createScreen("Main", cabinet.getId(), 2, 3);
        assertRejectedWithoutSceneChanges("screen.create", params("sceneId", sceneId, "name", "Fractional",
                "cabinetTypeId", cabinet.getId(), "rows", 1.5, "cols", 3), 400, "bad_request");
        assertRejectedWithoutSceneChanges("screen.update", screenParams(screenId).put("rows", 1.5), 400, "bad_request");
    }

    @Test
    void unknownPropertiesAreRejectedInsteadOfSilentlyIgnoringATypo() {
        createProjectAndScene();
        String screenId = createScreen("Main", cabinet.getId(), 2, 3);
        assertRejectedWithoutSceneChanges("screen.move", screenParams(screenId)
                .put("posXMm", 700).put("posYMm", 900).put("posYmm", 1200), 400, "bad_request");
    }

    @Test
    void explicitSignalPortsCannotRepeat() {
        createProjectAndScene();
        String screenId = createScreen("Main", cabinet.getId(), 1, 2);
        addController(screenId);
        ObjectNode p = chainParams(screenId, "signal").put("maxCabinets", 1);
        p.putArray("ports").add(1).add(1);
        assertRejectedWithoutSceneChanges("chains.auto", p, 400, "bad_request");
    }

    @Test
    void aSignalPortUsedByAnotherScreenCannotReceiveAnotherChain() {
        createProjectAndScene();
        String first = createScreen("First", cabinet.getId(), 1, 1);
        String second = createScreen("Second", cabinet.getId(), 1, 1);
        addController(first);
        ObjectNode firstParams = chainParams(first, "signal");
        firstParams.putArray("ports").add(1);
        call("chains.auto", firstParams);
        ObjectNode secondParams = chainParams(second, "signal");
        secondParams.putArray("ports").add(1);
        assertRejectedWithoutSceneChanges("chains.auto", secondParams, 409, "port_busy");
    }

    @Test
    void aSingleCabinetExceedingPowerCapacityIsRejectedEvenWithAnExplicitLimit() {
        createProjectAndScene();
        String typeId = addSyntheticCabinet("Too much power", 128, 100_000);
        String screenId = createScreen("Power overload", typeId, 1, 1);
        assertRejectedWithoutSceneChanges("chains.auto", chainParams(screenId, "power"), 409, "cabinet_overload");
        assertRejectedWithoutSceneChanges("chains.auto", chainParams(screenId, "power").put("maxCabinets", 1),
                409, "cabinet_overload");
    }

    @Test
    void aSingleCabinetExceedingSignalCapacityIsRejectedEvenWithAnExplicitLimit() {
        createProjectAndScene();
        String typeId = addSyntheticCabinet("Too many pixels", 4096, 150);
        String screenId = createScreen("Signal overload", typeId, 1, 1);
        addController(screenId);
        assertRejectedWithoutSceneChanges("chains.auto", chainParams(screenId, "signal"), 409, "cabinet_overload");
        assertRejectedWithoutSceneChanges("chains.auto", chainParams(screenId, "signal").put("maxCabinets", 1),
                409, "cabinet_overload");
    }

    @Test
    void canvasReadbackReportsClippingAtTheLeftAndTopEdges() {
        createProjectAndScene();
        String screenId = createScreen("Main", cabinet.getId(), 2, 3);
        String canvasId = createCanvas();
        JsonNode left = call("canvas.place", "sceneId", sceneId, "canvasId", canvasId,
                "screenId", screenId, "x", -10, "y", 0);
        assertFalse(left.path("fits").asBoolean());
        assertEquals(10, left.path("placements").get(0).path("overflowX").asInt());
        assertEquals(0, left.path("placements").get(0).path("overflowY").asInt());
        JsonNode top = call("canvas.place", "sceneId", sceneId, "canvasId", canvasId,
                "screenId", screenId, "x", 0, "y", -20);
        assertFalse(top.path("fits").asBoolean());
        assertEquals(0, top.path("placements").get(0).path("overflowX").asInt());
        assertEquals(20, top.path("placements").get(0).path("overflowY").asInt());
        assertEquals(top, call("canvas.list", "sceneId", sceneId).get(0));
        call("model.undo", "count", 1);
        assertEquals(left, call("canvas.list", "sceneId", sceneId).get(0));
    }

    @Test
    void failureAfterPreparingAnotherScreenPreservesSelectionAndUndoHistory() {
        createProjectAndScene();
        String selected = createScreen("Selected", cabinet.getId(), 1, 1);
        String target = createScreen("Target", cabinet.getId(), 2, 3);
        addController(selected);
        runtime.onModelThread(() -> {
            model.selectScreen(model.getCurrentScene().getScreens().stream()
                    .filter(s -> s.getId().equals(selected)).findFirst().orElseThrow());
            return null;
        });
        revision = runtime.revision();
        call("screen.move", screenParams(selected).put("posXMm", 111).put("posYMm", 222));
        assertEquals(selected, call("model.state").path("currentScreen").path("id").asText());
        ObjectNode p = chainParams(target, "signal").put("maxCabinets", 1);
        p.putArray("ports").add(1); // первая цепочка создаётся; для второй порта уже нет
        assertRejectedWithoutSceneChanges("chains.auto", p, 409, "not_enough_ports");
        call("model.undo", "count", 1);
        assertEquals(0, call("screen.get", "screenId", selected).path("summary").path("posXMm").asDouble(), 1e-9);
    }

    @Test
    void failureAfterAChainWasCreatedRollsBackWhenUndoHistoryIsFull() {
        createProjectAndScene();
        String screenId = createScreen("Main", cabinet.getId(), 2, 3);
        addController(screenId);
        for (int i = 1; i <= 205; i++) {
            call("screen.move", screenParams(screenId).put("posXMm", i).put("posYMm", 0));
        }
        assertEquals(200, call("model.state").path("undoDepth").asInt(), "проверяем именно заполненную историю");
        ObjectNode p = chainParams(screenId, "signal").put("maxCabinets", 1);
        p.putArray("ports").add(1);
        assertRejectedWithoutSceneChanges("chains.auto", p, 409, "not_enough_ports");
        call("model.undo", "count", 1);
        assertEquals(204, call("screen.get", "screenId", screenId).path("summary").path("posXMm").asDouble(), 1e-9);
    }

    @Test
    void aStaleRevisionCannotOverwriteTheCurrentScreen() {
        createProjectAndScene();
        String screenId = createScreen("Main", cabinet.getId(), 2, 3);
        long stale = revision;
        call("screen.move", screenParams(screenId).put("posXMm", 123).put("posYMm", 456));
        JsonNode before = snapshot();
        ApiException error = assertThrows(ApiException.class, () -> runtime.invoke(writer, "screen.move",
                screenParams(screenId).put("posXMm", 999).put("posYMm", 999), stale));
        assertEquals(409, error.status());
        assertEquals("revision_conflict", error.code());
        assertEquals(before, snapshot());
    }

    private void createProjectAndScene() {
        JsonNode project = call("project.create", "name", "Synthetic project");
        String projectId = project.path("id").asText();
        assertFalse(projectId.isBlank());
        assertFalse(project.path("current").asBoolean());
        assertEquals(projectId, call("project.select", "projectId", projectId).path("currentProject").path("id").asText());
        JsonNode scene = call("scene.create", "name", "Synthetic scene");
        sceneId = scene.path("id").asText();
        assertFalse(scene.path("current").asBoolean());
        assertEquals(sceneId, call("scene.select", "sceneId", sceneId).path("currentScene").path("id").asText());
    }

    private String createScreen(String name, String typeId, int rows, int cols) {
        return call("screen.create", "sceneId", sceneId, "name", name, "cabinetTypeId", typeId,
                "rows", rows, "cols", cols, "posXMm", 0, "posYMm", 0).path("id").asText();
    }

    private JsonNode addController(String screenId) {
        return call("controller.add", screenParams(screenId).put("presetId", controller.getId()));
    }

    private String createCanvas() {
        return call("canvas.create", "sceneId", sceneId, "name", "Output", "widthPx", 1920, "heightPx", 1080)
                .path("id").asText();
    }

    private String addSyntheticCabinet(String name, int resolution, double watts) {
        CabinetType type = newCabinet(name, resolution, watts);
        runtime.onModelThread(() -> {
            model.addCabinetType(type);
            return null;
        });
        revision = runtime.revision();
        return type.getId();
    }

    private static CabinetType newCabinet(String name, int resolution, double watts) {
        CabinetType type = new CabinetType();
        type.setName(name);
        type.setWidthMm(500);
        type.setHeightMm(500);
        type.setResolutionWidth(resolution);
        type.setResolutionHeight(resolution);
        type.setPowerConsumptionW(watts);
        type.setWeightKg(10);
        type.setPowerConnectorType(PowerConnectorType.POWERCON);
        return type;
    }

    private ObjectNode screenParams(String screenId) {
        return params("sceneId", sceneId, "screenId", screenId);
    }

    private ObjectNode chainParams(String screenId, String mode) {
        return screenParams(screenId).put("mode", mode);
    }

    private JsonNode call(String operation, Object... fields) {
        return call(operation, params(fields));
    }

    private JsonNode call(String operation, JsonNode params) {
        try {
            ApiRuntime.Result result = runtime.invoke(writer, operation, params, revision);
            return ApiJson.MAPPER.valueToTree(result.result());
        } finally {
            revision = runtime.revision();
        }
    }

    private static ObjectNode params(Object... fields) {
        ObjectNode p = ApiJson.MAPPER.createObjectNode();
        for (int i = 0; i < fields.length; i += 2) {
            p.set((String) fields[i], ApiJson.MAPPER.valueToTree(fields[i + 1]));
        }
        return p;
    }

    /** Ревизия может вырасти при уведомлении об откате; содержимое и история обязаны совпадать. */
    private ObjectNode snapshot() {
        ObjectNode out = ApiJson.MAPPER.createObjectNode();
        ObjectNode state = (ObjectNode) call("model.state");
        state.remove("revision");
        out.set("state", state);
        JsonNode scene = call("scene.get", "sceneId", sceneId);
        out.set("scene", scene);
        ArrayNode screens = out.putArray("screens");
        for (JsonNode screen : scene.path("screens")) {
            screens.add(call("screen.get", "screenId", screen.path("id").asText()));
        }
        out.set("chains", call("calc.chains", "sceneId", sceneId));
        out.set("controllers", call("controller.list", "sceneId", sceneId));
        out.set("canvases", call("canvas.list", "sceneId", sceneId));
        return out;
    }

    private void assertRejectedWithoutSceneChanges(String operation, JsonNode params, int status, String code) {
        JsonNode before = snapshot();
        ApiException error = assertThrows(ApiException.class, () -> call(operation, params));
        assertEquals(status, error.status());
        assertEquals(code, error.code());
        assertEquals(before, snapshot(), "ошибка не должна оставлять частичную правку, менять выбор или терять отмену");
    }

    private static void assertCompleteChains(JsonNode chains, String kind, String screenId, int expectedCabinets) {
        assertFalse(chains.isEmpty());
        Set<String> cabinets = new HashSet<>();
        for (JsonNode chain : chains) {
            assertEquals(kind, chain.path("kind").asText());
            assertTrue(chain.path("capacityKnown").asBoolean());
            assertFalse(chain.path("overloaded").asBoolean());
            assertTrue(chain.path("load").asDouble() <= chain.path("capacity").asDouble());
            assertEquals(chain.path("links").asInt(), chain.path("path").size());
            for (JsonNode link : chain.path("path")) {
                assertEquals(screenId, link.path("screenId").asText());
                assertTrue(link.hasNonNull("row"));
                assertTrue(link.hasNonNull("col"));
                assertTrue(cabinets.add(link.path("id").asText()), "кабинет не должен повторяться в цепочках");
            }
        }
        assertEquals(expectedCabinets, cabinets.size());
    }
}
