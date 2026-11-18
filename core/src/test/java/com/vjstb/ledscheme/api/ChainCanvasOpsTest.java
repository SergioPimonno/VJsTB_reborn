package com.vjstb.ledscheme.api;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.fasterxml.jackson.databind.JsonNode;
import com.vjstb.ledscheme.api.ops.ChainOps;
import com.vjstb.ledscheme.model.CabinetInstance;
import com.vjstb.ledscheme.model.CabinetType;
import com.vjstb.ledscheme.model.EquipmentPreset;
import com.vjstb.ledscheme.model.Project;
import com.vjstb.ledscheme.model.Scene;
import com.vjstb.ledscheme.model.Screen;
import com.vjstb.ledscheme.service.AppModel;
import com.vjstb.ledscheme.store.WorkspaceStore;
import java.io.File;
import java.nio.file.Path;
import java.util.EnumSet;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Автоцепочки и канвасы через API. В приложении цепочки кладутся вручную, поэтому раскладка — своя логика API;
 * проверяется, что она: обходит кабинеты заданной «змейкой», режет по той же ёмкости, что подсвечивает перегруз в окне
 * (ни одна созданная цепочка не перегружена), чередует фазы, берёт свободные порты контроллеров, отменяется одним
 * Ctrl+Z целиком и не трогает скрытые кабинеты. Канвасы — размещение, авторазкладка рядами, вылезания за край.
 */
class ChainCanvasOpsTest {

    @TempDir
    Path dir;

    private AppModel model;
    private ApiRuntime runtime;
    private Scene scene;
    private Screen screen;
    private final ApiCaller writer = new ApiCaller("w", "w", EnumSet.of(ApiScope.READ, ApiScope.WRITE));

    @BeforeEach
    void setUp() {
        model = new AppModel(new WorkspaceStore(new File(dir.toFile(), "workspace.json")));
        CabinetType t = new CabinetType();
        t.setName("Тяжёлый");
        t.setWidthMm(500);
        t.setHeightMm(500);
        t.setResolutionWidth(256);
        t.setResolutionHeight(256);
        t.setPowerConsumptionW(1000);
        t.setWeightKg(10);
        t.setPowerConnectorType(com.vjstb.ledscheme.model.PowerConnectorType.POWERCON); // номинал известен (16 А)
        model.addCabinetType(t);
        Project p = model.addProject("P");
        model.selectProject(p);
        scene = model.addScene("S");
        model.selectScene(scene);
        screen = model.addScreen("A", t.getId(), 4, 6, 0, 0);
        runtime = new ApiRuntime(model, ExternalApi.defaultRegistry());
    }

    private JsonNode call(String op, String json) throws Exception {
        return ApiJson.MAPPER.valueToTree(runtime.invoke(writer, op, ApiJson.MAPPER.readTree(json), null).result());
    }

    private String base() {
        return "\"sceneId\":\"" + scene.getId() + "\",\"screenId\":\"" + screen.getId() + "\"";
    }

    @Test
    void snakeOrderFromTopLeftByRows() {
        Screen s = new Screen();
        s.setRows(2);
        s.setCols(3);
        com.vjstb.ledscheme.service.ScreenLogic.buildGrid(s);
        List<CabinetInstance> order = ChainOps.ordered(s, "TL", "rows", true);
        int[][] expected = {{0, 0}, {0, 1}, {0, 2}, {1, 2}, {1, 1}, {1, 0}};
        for (int i = 0; i < expected.length; i++) {
            assertEquals(expected[i][0], order.get(i).getRowIndex());
            assertEquals(expected[i][1], order.get(i).getColIndex());
        }
        List<CabinetInstance> cols = ChainOps.ordered(s, "BR", "cols", false);
        assertEquals(1, cols.get(0).getRowIndex());
        assertEquals(2, cols.get(0).getColIndex());
        assertEquals(0, cols.get(1).getRowIndex());
    }

    @Test
    void powerChainsAreSplitByConnectorCapacityAndUndoneAtOnce() throws Exception {
        JsonNode chains = call("chains.auto", "{" + base() + ",\"mode\":\"power\"}");
        assertTrue(chains.size() >= 2, "24 кабинета по 1000 Вт не влезают в одну линию");
        int total = 0;
        for (JsonNode c : chains) {
            assertFalse(c.path("overloaded").asBoolean(), "ни одна цепочка не перегружена");
            total += c.path("links").asInt();
        }
        assertEquals(24, total);
        // читаем обратно, КАК легла цепочка: первая начинается в левом верхнем углу и идёт по ряду
        JsonNode path = chains.get(0).path("path");
        assertEquals(0, path.get(0).path("row").asInt());
        assertEquals(0, path.get(0).path("col").asInt());
        assertEquals(1, path.get(1).path("col").asInt());
        JsonNode cells = call("screen.get", "{\"screenId\":\"" + screen.getId() + "\"}").path("cells");
        assertEquals(24, cells.size());
        assertEquals(chains.get(0).path("id").asText(), cells.get(0).path("powerChainId").asText());
        assertEquals(0, cells.get(0).path("powerLink").asInt());
        assertEquals(1, chains.get(0).path("phase").asInt());
        assertEquals(2, chains.get(1).path("phase").asInt());
        assertEquals("API: Автоцепочки", model.undoLabels().get(0));
        model.undo();
        assertEquals(0, scene.getPowerChains().size());
    }

    @Test
    void maxCabinetsAndHiddenCellsAreRespected() throws Exception {
        call("screen.setCellsHidden", "{" + base() + ",\"cells\":[{\"row\":0,\"col\":0}],\"hidden\":true}");
        JsonNode chains = call("chains.auto", "{" + base() + ",\"mode\":\"power\",\"maxCabinets\":2}");
        int total = 0;
        for (JsonNode c : chains) {
            assertTrue(c.path("links").asInt() <= 2);
            total += c.path("links").asInt();
        }
        assertEquals(23, total, "скрытый кабинет в цепочку не попал");
    }

    @Test
    void replaceRebuildsInsteadOfSkipping() throws Exception {
        call("chains.auto", "{" + base() + ",\"mode\":\"power\",\"maxCabinets\":4}");
        ApiException e = assertThrows(ApiException.class,
                () -> call("chains.auto", "{" + base() + ",\"mode\":\"power\"}"));
        assertEquals("invalid_state", e.code(), "все кабинеты уже в цепочках");
        // maxCabinets — верхняя граница, ёмкость линии (≈3 кабинета по 1000 Вт) режет раньше; 2 — строже ёмкости
        call("chains.auto", "{" + base() + ",\"mode\":\"power\",\"maxCabinets\":2,\"replace\":true}");
        assertEquals(12, scene.getPowerChains().size());
    }

    @Test
    void signalNeedsControllerPortsAndUsesFreeOnes() throws Exception {
        ApiException e = assertThrows(ApiException.class,
                () -> call("chains.auto", "{" + base() + ",\"mode\":\"signal\"}"));
        assertEquals("invalid_state", e.code());

        EquipmentPreset ctrl = model.addControllerPreset("Тест-4", "Test", 4, 1000, 1, false, List.of());
        JsonNode added = call("controller.add", "{" + base() + ",\"presetId\":\"" + ctrl.getId() + "\"}");
        assertEquals(List.of(1, 2, 3, 4), ApiJson.MAPPER.convertValue(added.path("ports"),
                ApiJson.MAPPER.getTypeFactory().constructCollectionType(List.class, Integer.class)));

        JsonNode chains = call("chains.auto", "{" + base() + ",\"mode\":\"signal\"}");
        int total = 0;
        for (int i = 0; i < chains.size(); i++) {
            assertEquals(i + 1, chains.get(i).path("port").asInt());
            assertFalse(chains.get(i).path("overloaded").asBoolean());
            total += chains.get(i).path("links").asInt();
        }
        assertEquals(24, total);
        JsonNode ctrls = call("controller.list", "{}");
        assertEquals(chains.size(), ctrls.get(0).path("portsWithChains").size());
    }

    @Test
    void canvasAutoLayoutWrapsRowsAndReportsOverflow() throws Exception {
        Screen b = model.addScreen("B", screen.getCabinetTypeId(), 1, 2, 4000, 0);
        JsonNode c = call("canvas.create", "{\"sceneId\":\"" + scene.getId()
                + "\",\"name\":\"Main\",\"widthPx\":1920,\"heightPx\":1080}");
        String canvasId = c.path("id").asText();
        JsonNode laid = call("canvas.autoLayout", "{\"sceneId\":\"" + scene.getId() + "\",\"canvasId\":\""
                + canvasId + "\",\"gapPx\":10}");
        JsonNode pls = laid.path("placements");
        assertEquals(2, pls.size());
        assertEquals(1536, pls.get(0).path("widthPx").asInt(), "6 кабинетов по 256 px");
        assertEquals(0, pls.get(1).path("x").asInt(), "второй экран не влез по ширине — новый ряд");
        assertEquals(1024 + 10, pls.get(1).path("y").asInt());
        assertFalse(laid.path("fits").asBoolean(), "второй ряд вылезает за 1080 px");

        JsonNode bigger = call("canvas.update", "{\"sceneId\":\"" + scene.getId() + "\",\"canvasId\":\""
                + canvasId + "\",\"heightPx\":1600}");
        assertTrue(bigger.path("fits").asBoolean());

        call("canvas.unplace", "{\"sceneId\":\"" + scene.getId() + "\",\"canvasId\":\"" + canvasId
                + "\",\"screenId\":\"" + b.getId() + "\"}");
        assertEquals(1, scene.getCanvases().get(0).getPlacements().size());
        model.undo();
        assertEquals(2, scene.getCanvases().get(0).getPlacements().size());
    }

    @Test
    void placeMovesAlreadyPlacedScreen() throws Exception {
        String canvasId = call("canvas.create", "{\"sceneId\":\"" + scene.getId()
                + "\",\"name\":\"C\",\"widthPx\":4000,\"heightPx\":2000}").path("id").asText();
        String place = "{\"sceneId\":\"" + scene.getId() + "\",\"canvasId\":\"" + canvasId + "\",\"screenId\":\""
                + screen.getId() + "\",";
        call("canvas.place", place + "\"x\":0,\"y\":0}");
        JsonNode moved = call("canvas.place", place + "\"x\":100,\"y\":50}");
        assertEquals(1, moved.path("placements").size());
        assertEquals(100, moved.path("placements").get(0).path("x").asInt());
    }
}
