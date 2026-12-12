package com.vjstb.ledscheme.ui;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.vjstb.ledscheme.i18n.UiText;
import com.vjstb.ledscheme.model.*;
import com.vjstb.ledscheme.model.MontageDocument.*;
import com.vjstb.ledscheme.schema.SchemaFixtures;
import com.vjstb.ledscheme.service.*;
import com.vjstb.ledscheme.service.tz.MontagePdfWriter;
import com.vjstb.ledscheme.settings.*;
import com.vjstb.ledscheme.store.WorkspaceStore;
import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.nio.file.*;
import java.util.*;
import javax.imageio.ImageIO;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.rendering.PDFRenderer;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import static org.junit.jupiter.api.Assertions.*;

/** Export boundaries and semantic keys; no changes to routes, quantities or project geometry. */
class DiagramLegendExportTest {
    private static final ObjectMapper JSON = new ObjectMapper();
    private static AppModel fixture(Path dir, int rows, int cols) {
        AppModel model = new AppModel(new WorkspaceStore(dir.resolve("workspace.json").toFile()));
        model.selectProject(model.addProject("Legend")); model.selectScene(model.addScene("Scene"));
        CabinetType type = new CabinetType(); type.setName("500 x 500");
        type.setWidthMm(500); type.setHeightMm(500); type.setDepthMm(100d);
        type.setResolutionWidth(128); type.setResolutionHeight(128); type.setWeightKg(20);
        type.setMaxConcaveAngleDeg(30d); type.setMaxConvexAngleDeg(30d);
        model.addCabinetType(type); model.selectScreen(model.addScreen("A", type.getId(), rows, cols, 0, 0));
        return model;
    }
    private static SettingsManager settings(Path dir, String language) {
        var settings = new SettingsManager(new SettingsStore(dir.resolve("settings.json").toFile()));
        settings.getSettings().setExportTextLanguage(language);
        settings.activeProfile().setExportSchemaStyle(ExportSchemaStyle.PRINT);
        return settings;
    }
    private static void save(Path fallback, String name, BufferedImage image) throws Exception {
        Path out = Path.of(System.getProperty("ave31.artifacts", fallback.toString())); Files.createDirectories(out);
        ImageIO.write(image, "png", out.resolve(name + ".png").toFile());
    }
    private static void blankBottom(BufferedImage image, int rows) {
        int bg = image.getRGB(0, image.getHeight() - 1);
        for (int y = image.getHeight() - rows; y < image.getHeight(); y++)
            for (int x = 0; x < image.getWidth(); x++) assertEquals(bg, image.getRGB(x, y), "bottom margin");
    }

    @ParameterizedTest @CsvSource({"ru,80", "en,80", "ru,210", "en,210"})
    void wrapsWithoutLosingLastCharacterOrLeavingTheBand(String language, int width) {
        UiText.withExportLanguage(language, () -> {
            String text = DocumentText.get("legend.rigging.points") + "\n" + "W".repeat(60) + "Ж";
            var band = DiagramLegend.layout(width, 14, List.of(text));
            assertEquals(text.replaceAll("\\s", ""), String.join("", band.lines()).replaceAll("\\s", ""));
            BufferedImage image = new BufferedImage(width + 32, band.height() + 32, BufferedImage.TYPE_INT_RGB);
            Graphics2D g = image.createGraphics();
            try {
                g.setColor(Color.WHITE); g.fillRect(0, 0, image.getWidth(), image.getHeight());
                for (String line : band.lines()) assertTrue(g.getFontMetrics(band.font()).stringWidth(line) <= width);
                band.paint(g, 16, 16, Color.BLACK);
            } finally { g.dispose(); }
            blankBottom(image, 16);
            assertTrue(band.lines().getLast().endsWith("Ж"));
            return null;
        });
    }

    @ParameterizedTest @CsvSource({"ru,1", "en,1", "ru,1.5", "en,1.5", "ru,2", "en,2"})
    void narrowWiringKeepsItsGridAndFitsTheWholeKey(String language, double dpi, @TempDir Path dir) throws Exception {
        AppModel model = fixture(dir, 2, 1); Screen screen = model.getCurrentScreen();
        model.addPowerChain(1, screen.getCabinets().stream().map(CabinetInstance::getId).toList());
        String before = JSON.writeValueAsString(model.getCurrentScene());
        for (boolean power : new boolean[]{true, false}) for (boolean print : new boolean[]{true, false}) {
            var image = UiText.withExportLanguage(language, () -> print
                    ? ExportRendering.print(() -> wiring(model, power, dpi)) : wiring(model, power, dpi));
            assertEquals(Math.round(168 * dpi), image.getWidth());
            assertTrue(image.getHeight() > (240 + 152 + 24) * dpi);
            blankBottom(image, (int) (20 * dpi));
            if (dpi == 1) save(dir, "wiring-" + language + "-" + power + "-" + print, image);
        }
        assertEquals(before, JSON.writeValueAsString(model.getCurrentScene()));
    }
    private static BufferedImage wiring(AppModel model, boolean power, double dpi) {
        Screen screen = model.getCurrentScreen();
        return SchemeRenderer.renderImage(screen, model.typeOf(screen), power, 120, model.getWorkspace(),
                model.powerChainsTouchingScreen(screen), model.signalChainsTouchingScreen(screen),
                model.controllersInScene(model.getCurrentScene()), false, dpi);
    }

    @ParameterizedTest @ValueSource(strings = {"ru", "en"})
    void riggingAndTransportIncludeKeysBeforeBoundedScaling(String language, @TempDir Path dir) throws Exception {
        UiText.withExportLanguage(language, () -> {
            for (String key : List.of("legend.transport.cabinets", "legend.transport.other")) {
                String label = DocumentText.get(key, "LED, Cable");
                assertTrue(label.contains("LED, Cable")); assertFalse(label.contains("%s"));
            }
            return null;
        });
        AppModel model = fixture(dir, 2, 4); Screen screen = model.getCurrentScreen();
        screen.cabinetAt(0, 3).setHidden(true); screen.setRiggingHoistCapacityKg(1d);
        TrussProfile profile = new TrussProfile(); profile.setName("Fixture truss");
        profile.setAvailableLengthsM(List.of(1d)); model.getWorkspace().getTrussProfiles().add(profile);
        screen.setRiggingTrussProfileId(profile.getId());
        var result = RiggingCalc.compute(screen, model.typeOf(screen), model.getWorkspace(), 2);
        assertTrue(result.points().stream().anyMatch(RiggingCalc.PointLoad::overCapacity));
        var truss = TrussCalc.compute(screen, model.typeOf(screen), model.getWorkspace());
        assertEquals(2, truss.totalPieceCount());
        String before = JSON.writeValueAsString(model.getCurrentScene());
        var full = UiText.withExportLanguage(language, () -> RiggingSchemaImageWriter.renderBounded(screen,
                model.typeOf(screen), result, truss, 1, 2000, 2000, true));
        var bounded = UiText.withExportLanguage(language, () -> RiggingSchemaImageWriter.renderBounded(screen,
                model.typeOf(screen), result, truss, 2, 320, 220, true));
        assertEquals(full.sourceHeight() * 2, bounded.sourceHeight());
        assertTrue(bounded.image().getWidth() <= 320 && bounded.image().getHeight() <= 220);
        blankBottom(full.image(), 12); save(dir, "rigging-" + language, full.image());
        assertEquals(before, JSON.writeValueAsString(model.getCurrentScene()));
        VehicleType vehicle = new VehicleType(); vehicle.setName("Van");
        vehicle.setCargoLengthMm(3000); vehicle.setCargoWidthMm(2000);
        CaseType cabinet = new CaseType(); cabinet.setName("LED"); cabinet.setCarriesCabinets(true);
        cabinet.setLengthMm(700); cabinet.setWidthMm(500); cabinet.setHeightMm(400);
        CaseType other = new CaseType(); other.setName("Cable"); other.setLengthMm(700); other.setWidthMm(500);
        var placements = List.of(new VehicleLoadSchemaImageWriter.PlacedCase(cabinet, 0, 0, false, 3, ""),
                new VehicleLoadSchemaImageWriter.PlacedCase(other, 900, 0, false, 1, ""));
        var transport = UiText.withExportLanguage(language, () -> VehicleLoadSchemaImageWriter.renderBounded(
                vehicle, placements, "Load", 1, 2000, 2000, true));
        var small = UiText.withExportLanguage(language, () -> VehicleLoadSchemaImageWriter.renderBounded(
                vehicle, placements, "Load", 2, 400, 280, true));
        assertEquals(transport.sourceHeight() * 2, small.sourceHeight());
        assertTrue(small.image().getWidth() <= 400 && small.image().getHeight() <= 280);
        blankBottom(transport.image(), 16); save(dir, "transport-" + language, transport.image());
    }

    @ParameterizedTest @CsvSource({"SIGNAL,MODERN", "SIGNAL,CLASSIC", "POWER,MODERN", "POWER,CLASSIC"})
    void schemaKeyAndMarginsFitBoundedThumbnail(SchemaMode mode, SchemaRenderMode renderMode, @TempDir Path dir) throws Exception {
        var model = SchemaFixtures.buildScene(dir); var settings = settings(dir, "en");
        settings.activeProfile().setSchemaRenderMode(renderMode);
        var canvas = new SchemaCanvasPanel(model, mode, settings);
        var edge = canvas.edges().getFirst(); edge.setDashed(true); edge.setWireType("Fiber");
        settings.activeProfile().setOpticalLineStyle(OpticalLineStyle.TUBE);
        String before = JSON.writeValueAsString(model.getCurrentScene());
        var keys = UiText.withExportLanguage("en", () -> new SchemaExporter(canvas).legendKeys(false));
        assertTrue(keys.stream().anyMatch(s -> s.contains("configured link style")));
        assertEquals(renderMode == SchemaRenderMode.MODERN, keys.stream().anyMatch(s -> s.contains("optical connection")));
        assertTrue(keys.stream().noneMatch(s -> s.contains("backup")), "custom dash does not establish a backup role");
        var printedKeys = ExportRendering.run(settings, () -> new SchemaExporter(canvas).legendKeys(true));
        assertTrue(printedKeys.stream().anyMatch(s -> s.startsWith("Inside screen blocks:") && s.contains("backup")),
                "the backup key applies to embedded screen wiring, not arbitrary external links");
        if (mode == SchemaMode.SIGNAL) {
            var sheet = model.getCurrentScene().getSchemaSheets().stream()
                    .filter(s -> s.getMode() == mode).findFirst().orElseThrow();
            var rendered = ProjectDiagramRenderer.render(model.snapshotForScene(model.getCurrentScene()),
                    new com.vjstb.ledscheme.addon.ProjectDiagrams.Key(
                            com.vjstb.ledscheme.addon.ProjectDiagrams.Kind.SIGNAL, sheet.getId()), 200, 120, settings);
            double scale = canvas.thumbnailScale(200, 120, false);
            var first = canvas.nodes().getFirst();
            var anchor = rendered.anchors().stream().filter(a -> a.sourceId().equals(first.getId())).findFirst().orElseThrow();
            assertEquals(first.getWidth() * scale, anchor.width(), .001);
            assertEquals(first.getHeight() * scale, anchor.height(), .001);
            assertTrue(anchor.y() + anchor.height() <= rendered.image().getHeight());
        }
        for (int[] bounds : List.of(new int[]{127, 96}, new int[]{600, 420})) {
            var image = ExportRendering.run(settings, () -> canvas.renderThumbnail(bounds[0], bounds[1], true));
            assertTrue(image.getWidth() <= bounds[0] && image.getHeight() <= bounds[1]);
        }
        save(dir, "schema-" + mode + "-" + renderMode,
                ExportRendering.run(settings, () -> canvas.renderThumbnail(1400, 1000, true)));
        assertEquals(before, JSON.writeValueAsString(model.getCurrentScene()));
    }

    @Test void sceneWiringAddsKeyOutsideTheOriginalView(@TempDir Path dir) throws Exception {
        var model = fixture(dir, 2, 4); var settings = settings(dir, "en");
        var canvas = new SceneCanvasPanel(model, settings); canvas.setDetailMode(true, true, true);
        var drawing = ExportRendering.run(settings, () -> canvas.renderImage(640, 320, 1.5));
        assertEquals(960, drawing.getWidth()); assertEquals(480, drawing.getHeight());
        var image = ExportRendering.run(settings, () -> canvas.renderImageWithLegend(640, 320, 1.5));
        assertEquals(960, image.getWidth()); assertTrue(image.getHeight() > 480);
        for (int y = 0; y < drawing.getHeight(); y++) for (int x = 0; x < drawing.getWidth(); x++)
            assertEquals(drawing.getRGB(x, y), image.getRGB(x, y), "legend must not change or crop the drawing");
        assertEquals(Color.WHITE.getRGB(), image.getRGB(0, image.getHeight() - 1));
        int ink = 0;
        for (int y = 480; y < image.getHeight(); y++) for (int x = 0; x < image.getWidth(); x++)
            if (image.getRGB(x, y) != Color.WHITE.getRGB()) ink++;
        assertTrue(ink > 100, "the footer must contain visible legend text after the scene transform");
        blankBottom(image, 16); save(dir, "scene-wiring", image);
    }

    @Test void montageLanguageCacheAndA3A4IncludeFullLegends(@TempDir Path dir) throws Exception {
        var model = fixture(dir, 2, 4); Screen screen = model.getCurrentScreen();
        model.addPowerChain(1, screen.getCabinets().stream().map(CabinetInstance::getId).toList());
        screen.setScreenPath(new ScreenPath(new ScreenPath.Point(0, 0),
                List.of(ScreenPath.Segment.line(new ScreenPath.Point(2000, 0))), true, .5, false, 100, 0,
                List.of(15d, -15d, 0d)));
        var settings = settings(dir, "ru");
        var sources = new MontageSources(model.snapshotForScene(model.getCurrentScene()), settings);
        Block angles = new Block(); angles.kind = Kind.JOINT_ANGLES; angles.screenId = screen.getId();
        Block wiring = new Block(); wiring.kind = Kind.POWER; wiring.screenId = screen.getId();
        String before = JSON.writeValueAsString(model.getCurrentScene());
        BufferedImage previous = null;
        Path out = Path.of(System.getProperty("ave31.artifacts", dir.toString())); Files.createDirectories(out);
        for (String language : List.of("ru", "en")) {
            settings.getSettings().setExportTextLanguage(language);
            BufferedImage image = sources.image(angles);
            if (previous != null) assertNotSame(previous, image, "language change invalidates cached source");
            assertSame(image, sources.image(angles)); previous = image;
            save(dir, "angles-" + language, image);
            var title = UiText.withExportLanguage(language, () -> MontageSpatialRenderer.prepare(model, angles).title());
            assertTrue(title.startsWith(language.equals("en") ? "Cabinet joint angles" : "Углы стыков"));
            assertTrue(title.contains(" · A · ")); assertFalse(title.contains("%s"));
            var doc = new MontageDocument();
            for (Block original : List.of(wiring, angles)) {
                Page page = new Page(); page.paper = original == wiring ? Paper.A3 : Paper.A4;
                page.title = "Legend / " + language;
                Block block = original.copy(); block.x = 10; block.y = 25;
                block.width = page.widthMm() - 20; block.height = page.heightMm() - 40;
                page.blocks.add(block); doc.pages.add(page);
            }
            Path file = out.resolve("legends-" + language + ".pdf"); MontagePdfWriter.write(doc, file, sources::image);
            try (var pdf = Loader.loadPDF(file.toFile())) {
                assertEquals(2, pdf.getNumberOfPages()); var renderer = new PDFRenderer(pdf);
                for (int i = 0; i < 2; i++) {
                    assertEquals(doc.pages.get(i).widthMm() * MontagePdfWriter.PT,
                            pdf.getPage(i).getMediaBox().getWidth(), .1);
                    save(dir, "pdf-" + language + "-" + (i + 1), renderer.renderImageWithDPI(i, 100));
                }
            }
        }
        assertEquals(before, JSON.writeValueAsString(model.getCurrentScene()));
        // Tall single-column sources used to omit the key from the 2600 px allocation limit.
        var tall = fixture(dir.resolve("tall"), 24, 1);
        Block block = new Block(); block.kind = Kind.POWER; block.screenId = tall.getCurrentScreen().getId();
        var image = new MontageSources(tall.snapshotForScene(tall.getCurrentScene()), settings).image(block);
        assertTrue(image.getWidth() <= 3600 && image.getHeight() <= 2600);
    }
}
