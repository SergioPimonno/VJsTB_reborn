package com.vjstb.ledscheme.ui;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.vjstb.ledscheme.model.CardPort;
import com.vjstb.ledscheme.model.EdgeRouteMode;
import com.vjstb.ledscheme.model.EdgeWaypoint;
import com.vjstb.ledscheme.model.PortDirection;
import com.vjstb.ledscheme.model.SchemaEdge;
import com.vjstb.ledscheme.model.SchemaMode;
import com.vjstb.ledscheme.model.SchemaNode;
import com.vjstb.ledscheme.model.SchemaNodeType;
import com.vjstb.ledscheme.service.AppModel;
import com.vjstb.ledscheme.settings.SchemaRenderMode;
import com.vjstb.ledscheme.settings.SchemaStylePreset;
import com.vjstb.ledscheme.settings.SettingsManager;
import com.vjstb.ledscheme.settings.SettingsStore;
import com.vjstb.ledscheme.store.WorkspaceStore;
import java.awt.Point;
import java.awt.image.BufferedImage;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.List;
import java.util.Properties;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Страховочная сетка рефакторинга {@code SchemaCanvasPanel} (docs/next-version/CANVAS_VIEWPORT.md, этап Р0): рефакторинг
 * не должен менять ни картинку, ни то, что находится под курсором. Картинки сравниваются по SHA-256 пикселей с эталоном
 * {@code schema-render-baseline.properties}; эталон зависит от шрифтов машины — пересоздаётся запуском с
 * {@code -Dbaseline.update=true} (только осознанно, когда внешний вид менялся намеренно). Хит-тесты работают в модельных
 * координатах, перевод экранных точек при масштабе проверяется отдельно.
 */
@com.vjstb.ledscheme.support.UiLanguage("ru")
class SchemaCanvasCharacterizationTest {

    private static final String BASELINE = "/schema-render-baseline.properties";

    private record Scene(AppModel model, SchemaNode source, SchemaNode controller, SchemaNode converter,
                         SchemaEdge copper, SchemaEdge fiber) {
    }

    private static Scene scene(Path dir) {
        AppModel model = new AppModel(new WorkspaceStore(new File(dir.toFile(), "w.json")));
        model.selectProject(model.addProject("P"));
        model.selectScene(model.addScene("S"));
        SchemaNode src = model.addSchemaNode(SchemaMode.SIGNAL, SchemaNodeType.SOURCE, "Источник", 60, 60, null);
        src.setWidth(220);
        src.setHeight(130);
        model.addCardToNode(src, "Выход", List.of(
                new CardPort("Ethernet", PortDirection.OUT, 2), new CardPort("Fiber", PortDirection.OUT, 1)));
        CardPort eth = src.getCards().get(0).getPorts().get(0);
        CardPort fiberOut = src.getCards().get(0).getPorts().get(1);
        SchemaNode ctrl = model.addSchemaNode(SchemaMode.SIGNAL, SchemaNodeType.CONTROLLER, "Контроллер", 480, 60, null);
        ctrl.setWidth(220);
        ctrl.setHeight(130);
        CardPort ethIn = model.addCardToNode(ctrl, "Вход", List.of(new CardPort("Ethernet", PortDirection.IN, 2)))
                .getPorts().get(0);
        SchemaNode cvt = model.addSchemaNode(SchemaMode.SIGNAL, SchemaNodeType.CONVERTER, "CVT", 480, 300, null);
        cvt.setWidth(220);
        cvt.setHeight(110);
        CardPort fiberIn = model.addCardToNode(cvt, "Вход", List.of(new CardPort("Fiber", PortDirection.IN, 1)))
                .getPorts().get(0);
        SchemaEdge copper = model.addSchemaEdge(SchemaMode.SIGNAL, src.getId(), eth.getId(), ctrl.getId(), ethIn.getId(), "L1");
        copper.setWireType("Cat6");
        copper.setRouteMode(EdgeRouteMode.MANUAL);
        copper.setWaypoints(List.of(new EdgeWaypoint(330, 100), new EdgeWaypoint(330, 140)));
        SchemaEdge fiber = model.addSchemaEdge(SchemaMode.SIGNAL, src.getId(), fiberOut.getId(), cvt.getId(), fiberIn.getId(), null);
        model.addLineLegendNode(SchemaMode.SIGNAL, 60, 330);
        model.addSchemaNode(SchemaMode.POWER, SchemaNodeType.DISTRO, "Щит", 60, 60, null);
        return new Scene(model, src, ctrl, cvt, copper, fiber);
    }

    private static SchemaCanvasPanel canvas(AppModel model, Path dir, SchemaMode mode, SchemaStylePreset preset,
                                            SchemaRenderMode render, String name) {
        // глобальное состояние, которое другие тесты полного прогона меняют (тема палитры, L&F, шрифты): без явной установки
        // картинка зависела бы от порядка тестов
        com.vjstb.ledscheme.ui.Palette.applyTheme(true);
        try {
            javax.swing.UIManager.setLookAndFeel(javax.swing.UIManager.getCrossPlatformLookAndFeelClassName());
        } catch (Exception ignored) {
            // остаётся текущий
        }
        SettingsManager settings = new SettingsManager(new SettingsStore(new File(dir.toFile(), name + ".json")));
        settings.setSchemaStylePreset(preset);
        settings.setSchemaRenderMode(render);
        return new SchemaCanvasPanel(model, mode, settings);
    }

    private static String hash(BufferedImage img) throws Exception {
        MessageDigest md = MessageDigest.getInstance("SHA-256");
        java.nio.ByteBuffer buf = java.nio.ByteBuffer.allocate(img.getWidth() * 4);
        for (int y = 0; y < img.getHeight(); y++) {
            buf.clear();
            for (int x = 0; x < img.getWidth(); x++) {
                buf.putInt(img.getRGB(x, y));
            }
            md.update(buf.array());
        }
        StringBuilder sb = new StringBuilder();
        for (byte b : md.digest()) {
            sb.append(String.format("%02x", b));
        }
        return sb.toString();
    }

    private static Properties baseline() throws IOException {
        Properties p = new Properties();
        try (InputStream in = SchemaCanvasCharacterizationTest.class.getResourceAsStream(BASELINE)) {
            if (in != null) {
                p.load(in);
            }
        }
        return p;
    }

    @Test
    void renderedImagesMatchTheRecordedBaseline(@TempDir Path dir) throws Exception {
        Scene sc = scene(dir);
        java.util.LinkedHashMap<String, BufferedImage> shots = new java.util.LinkedHashMap<>();
        shots.put("signal-screen", canvas(sc.model(), dir, SchemaMode.SIGNAL, SchemaStylePreset.SCREEN,
                SchemaRenderMode.MODERN, "a").renderImage(860, 520, false, 1.0));
        shots.put("signal-print", canvas(sc.model(), dir, SchemaMode.SIGNAL, SchemaStylePreset.PRINT,
                SchemaRenderMode.MODERN, "b").renderImage(860, 520, false, 1.0));
        shots.put("signal-classic", canvas(sc.model(), dir, SchemaMode.SIGNAL, SchemaStylePreset.SCREEN,
                SchemaRenderMode.CLASSIC, "c").renderImage(860, 520, false, 1.0));
        shots.put("power-screen", canvas(sc.model(), dir, SchemaMode.POWER, SchemaStylePreset.SCREEN,
                SchemaRenderMode.MODERN, "d").renderImage(860, 520, false, 1.0));
        shots.put("signal-screen-2x", canvas(sc.model(), dir, SchemaMode.SIGNAL, SchemaStylePreset.SCREEN,
                SchemaRenderMode.MODERN, "e").renderImage(860, 520, false, 2.0));

        if (Boolean.getBoolean("schema.render.capture")) {
            Path output = Path.of(System.getProperty("ave31.artifacts", "target"), "schema-review");
            Files.createDirectories(output);
            for (var shot : shots.entrySet()) javax.imageio.ImageIO.write(shot.getValue(), "png", output.resolve(shot.getKey()+".png").toFile());
            // Same fixture/camera in EN makes the suite's leaked-locale image reproducible for review.
            BufferedImage english = com.vjstb.ledscheme.i18n.UiText.withExportLanguage("en", () ->
                    canvas(sc.model(), dir, SchemaMode.SIGNAL, SchemaStylePreset.SCREEN,
                            SchemaRenderMode.MODERN, "en").renderImage(860, 520, false, 1.0));
            javax.imageio.ImageIO.write(english, "png", output.resolve("signal-screen-en.png").toFile());
        }
        Properties expected = baseline();
        if (Boolean.getBoolean("baseline.update") || expected.isEmpty()) {
            Properties fresh = new Properties();
            for (var e : shots.entrySet()) {
                fresh.setProperty(e.getKey(), hash(e.getValue()));
            }
            Path out = Path.of(System.getProperty("user.dir"), "src", "test", "resources", "schema-render-baseline.properties");
            Files.createDirectories(out.getParent());
            try (var w = Files.newBufferedWriter(out)) {
                fresh.store(w, "SHA-256 of SchemaCanvasPanel.renderImage pixels; regenerate with -Dbaseline.update=true");
            }
            return;
        }
        for (var e : shots.entrySet()) {
            int scale = e.getKey().endsWith("2x") ? 2 : 1;
            assertEquals(860 * scale, e.getValue().getWidth(), e.getKey());
            assertEquals(520 * scale, e.getValue().getHeight(), e.getKey());
            assertEquals(expected.getProperty(e.getKey()), hash(e.getValue()), "картинка изменилась: " + e.getKey());
        }
    }

    @Test
    void hitTestsFindNodesHandlesEdgesAndWaypoints(@TempDir Path dir) {
        Scene sc = scene(dir);
        SchemaCanvasPanel canvas = canvas(sc.model(), dir, SchemaMode.SIGNAL, SchemaStylePreset.SCREEN,
                SchemaRenderMode.MODERN, "h");
        canvas.renderImage(860, 520, false, 1.0);

        assertSame(sc.source(), canvas.nodeAtForTest(new Point(100, 100)));
        assertSame(sc.controller(), canvas.nodeAtForTest(new Point(500, 100)));
        assertNull(canvas.nodeAtForTest(new Point(380, 250)), "пустое место между блоками");

        // уголок изменения размера — правый нижний угол блока
        assertSame(sc.source(), canvas.resizeHandleAtForTest(new Point(278, 188)));
        assertNull(canvas.resizeHandleAtForTest(new Point(100, 100)));

        // связь с ручными изломами: точка на отрезке между изломами (330,100)-(330,140)
        assertSame(sc.copper(), canvas.edgeAtForTest(new Point(330, 120)));
        assertNull(canvas.edgeAtForTest(new Point(380, 250)));

        // изломы и отрезки ищутся только у ВЫДЕЛЕННОЙ связи
        assertNull(canvas.waypointAtForTest(new Point(330, 100)));
        canvas.selectSingleEdgeForTest(sc.copper());
        Object[] wp = canvas.waypointAtForTest(new Point(330, 100));
        assertNotNull(wp);
        assertSame(sc.copper(), wp[0]);
        assertEquals(0, wp[1]);
        Object[] seg = canvas.segmentAtForTest(new Point(330, 120));
        assertNotNull(seg);
        assertSame(sc.copper(), seg[0]);
        assertTrue((int) seg[1] >= 0);
    }

    @Test
    void screenPointsMapToModelPointsAtScaleOne(@TempDir Path dir) {
        Scene sc = scene(dir);
        SchemaCanvasPanel canvas = canvas(sc.model(), dir, SchemaMode.SIGNAL, SchemaStylePreset.SCREEN,
                SchemaRenderMode.MODERN, "t");
        assertEquals(new Point(100, 100), canvas.toModelForTest(new Point(100, 100)), "масштаб 1:1");
    }
}
