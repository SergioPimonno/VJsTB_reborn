package com.vjstb.ledscheme.ui;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.vjstb.ledscheme.model.*;
import com.vjstb.ledscheme.model.MontageDocument.*;
import com.vjstb.ledscheme.service.*;
import com.vjstb.ledscheme.service.tz.MontagePdfWriter;
import com.vjstb.ledscheme.settings.*;
import com.vjstb.ledscheme.store.WorkspaceStore;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.nio.file.*;
import java.util.*;
import javax.imageio.ImageIO;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.rendering.PDFRenderer;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import static org.junit.jupiter.api.Assertions.*;

/** A saved source must follow current project geometry, without editing the project or replacing a
 * valid PDF with an error/fabricated frame. Exercise real GL and PDF as well as deterministic failures. */
class MontageSpatialSourcesTest {
    private static final ObjectMapper JSON = new ObjectMapper();
    private static AppModel fixture(Path dir) {
        AppModel model = new AppModel(new WorkspaceStore(dir.resolve("workspace.json").toFile()));
        model.selectProject(model.addProject("Монтаж 3.1")); model.selectScene(model.addScene("Прериг"));
        CabinetType type = new CabinetType(); type.setName("500×500"); type.setWidthMm(500); type.setHeightMm(500);
        type.setDepthMm(100d); type.setResolutionWidth(128); type.setResolutionHeight(128);
        type.setMaxConcaveAngleDeg(30d); type.setMaxConvexAngleDeg(30d); model.addCabinetType(type);
        Screen screen = model.addScreen("Экран А", type.getId(), 3, 4, 0, 0); model.selectScreen(screen);
        screen.setScreenPath(path(List.of(15d, -15d, 0d)));
        screen.setStructurePoseXMm(700); screen.setStructurePoseZMm(300); screen.setStructurePoseYawDeg(12);
        Screen other = model.addScreen("Экран Б", type.getId(), 2, 2, 0, 0);
        other.setStructurePoseXMm(3400); other.setStructurePoseZMm(900); other.setStructurePoseYawDeg(-35);
        var layout = model.addStageVizLayout("Зал"); layout.getPlacements().clear();
        layout.getPlacements().add(new StageVizPlacement(screen.getId(), -1800, 400, 800, -10));
        layout.getPlacements().add(new StageVizPlacement(other.getId(), 2400, 0, -600, 25));
        layout.setLastCamera(new StageVizCamera("Чужая камера", 500, 300, 100, 120, 25));
        model.selectScreen(screen); return model;
    }
    private static ScreenPath path(List<Double> joints) {
        return new ScreenPath(new ScreenPath.Point(0, 0), List.of(ScreenPath.Segment.line(new ScreenPath.Point(2000, 0))),
                true, .5, false, 100, 0, joints);
    }
    private static List<Block> selected(AppModel model) {
        Scene scene = model.getCurrentScene(); String screenId = scene.getScreens().getFirst().getId();
        return MontageSources.spatialChoices(scene).stream().map(MontageSources.Choice::block)
                .filter(b -> b.screenId == null || b.screenId.equals(screenId)).toList();
    }
    private static MontageDocument document(List<Block> blocks) {
        MontageDocument doc = new MontageDocument();
        for (Block original : blocks) {
            Page page = new Page(); page.title = "Монтаж · " + original.kind;
            if (original.kind == Kind.SCREEN_PREVIEW) page.paper = Paper.A4;
            Block block = original.copy(); block.x = 10; block.y = 25;
            block.width = page.widthMm() - 20; block.height = page.heightMm() - 40;
            page.blocks.add(block); doc.pages.add(page);
        }
        return doc;
    }
    private static MontageSources sources(AppModel model, Path dir) {
        return new MontageSources(model.snapshotForScene(model.getCurrentScene()),
                new SettingsManager(new SettingsStore(dir.resolve("settings.json").toFile())));
    }
    private static Block kind(List<Block> blocks, Kind kind) { return blocks.stream().filter(b -> b.kind == kind).findFirst().orElseThrow(); }
    private static Path artifacts(Path fallback) throws IOException {
        Path output = Path.of(System.getProperty("ave31.artifacts", fallback.toString())); Files.createDirectories(output); return output;
    }
    private static String sceneJson(AppModel model) throws Exception { return JSON.writeValueAsString(model.getCurrentScene()); }
    private static int pixelHash(BufferedImage image) { return Arrays.hashCode(image.getRGB(0, 0, image.getWidth(), image.getHeight(), null, 0, image.getWidth())); }

    @Test void selectedReferencesSurviveSaveUndoAndSceneCopy(@TempDir Path dir) throws Exception {
        AppModel model = fixture(dir); List<Block> blocks = selected(model);
        assertEquals(Set.of(Kind.SCENE_PREVIEW, Kind.SCREEN_PREVIEW, Kind.PRERIG, Kind.JOINT_ANGLES),
                new HashSet<>(blocks.stream().map(b -> b.kind).toList()));
        model.setMontageDocument(document(blocks));
        MontageDocument edit = model.getCurrentScene().getMontageDocument().copy(); edit.pages.getFirst().title = "Изменено";
        model.setMontageDocument(edit); model.undo(); model.flushPendingSave();
        AppModel reopened = new AppModel(new WorkspaceStore(dir.resolve("workspace.json").toFile()));
        Scene stored = reopened.getWorkspace().getProjects().getFirst().getScenes().getFirst();
        assertEquals(4, stored.getMontageDocument().pages.size());
        assertEquals(blocks.getFirst().stageVizLayoutId, stored.getMontageDocument().pages.getFirst().blocks.getFirst().stageVizLayoutId);
        assertNotEquals("Изменено", stored.getMontageDocument().pages.getFirst().title);
        assertEquals(Kind.JOINT_ANGLES, stored.getMontageDocument().pages.getLast().blocks.getFirst().kind);
        assertNull(stored.getMontageDocument().pages.getLast().blocks.getFirst().imageData);
        Scene copy = ProjectCopies.copyScene(stored, "Копия");
        assertEquals(copy.getStageVizLayouts().getFirst().getId(), copy.getMontageDocument().pages.getFirst().blocks.getFirst().stageVizLayoutId);
        assertNotEquals(stored.getStageVizLayouts().getFirst().getId(), copy.getStageVizLayouts().getFirst().getId());
        assertEquals(copy.getScreens().getFirst().getId(), copy.getMontageDocument().pages.getLast().blocks.getFirst().screenId);
        // Missing optional field in an old document remains readable; old kinds keep their names.
        assertEquals(Kind.SIGNAL, JSON.readValue("{\"kind\":\"SIGNAL\",\"screenId\":\"old\"}", Block.class).kind);
    }

    @Test void usesRealSignedSeamsAndSeparateVenueAndPrerigPlacementsWithoutMutation(@TempDir Path dir) throws Exception {
        AppModel model = fixture(dir); List<Block> blocks = selected(model); String before = sceneJson(model);
        var angles = MontageSpatialRenderer.prepare(model, kind(blocks, Kind.JOINT_ANGLES));
        assertEquals(3, angles.marks().size());
        assertArrayEquals(new double[]{15, -15, 0}, angles.marks().stream().mapToDouble(MontageSpatialRenderer.Mark::angleDeg).toArray(), 1e-8);
        assertEquals(-80, angles.camera().getPitchDeg());
        var venue = MontageSpatialRenderer.prepare(model, kind(blocks, Kind.SCENE_PREVIEW));
        var prerig = MontageSpatialRenderer.prepare(model, kind(blocks, Kind.PRERIG));
        assertEquals(-1800, venue.items().getFirst().placement.getXMm());
        var screen = model.getCurrentScene().getScreens().getFirst();
        assertEquals(PrerigLayouts.placement(screen, model.typeOf(screen), model.getWorkspace()).getXMm(), prerig.items().getFirst().placement.getXMm());
        assertEquals(0, venue.camera().getYawDeg());
        assertEquals(before, sceneJson(model));
        assertEquals("0°", MontageSpatialRenderer.angleText(-0.00001));
        assertEquals("-15.00°", MontageSpatialRenderer.angleText(angles.marks().get(1).angleDeg()));
    }

    @Test void rendersAllFourSourcesIntoA3A4PdfAndRefreshesGeometry(@TempDir Path dir) throws Exception {
        AppModel model = fixture(dir); List<Block> blocks = selected(model); MontageDocument doc = document(blocks);
        model.setMontageDocument(doc); String before = sceneJson(model); MontageSources initial = sources(model, dir);
        Path output = artifacts(dir); Map<Kind, Integer> hashes = new EnumMap<>(Kind.class);
        for (Block block : blocks) {
            BufferedImage image = initial.image(block); hashes.put(block.kind, pixelHash(image));
            assertEquals(MontageSpatialRenderer.WIDTH, image.getWidth());
            assertTrue(Arrays.stream(image.getRGB(0, 100, image.getWidth(), 800, null, 0, image.getWidth())).distinct().count() > 100,
                    "Real GL geometry must be present for " + block.kind);
            ImageIO.write(image, "png", output.resolve(block.kind + ".png").toFile());
        }
        Path pdfFile = output.resolve("montage-spatial.pdf"); MontagePdfWriter.write(doc, pdfFile, initial::image);
        try (var pdf = Loader.loadPDF(pdfFile.toFile())) {
            assertEquals(4, pdf.getNumberOfPages()); PDFRenderer pdfRenderer = new PDFRenderer(pdf);
            for (int i = 0; i < doc.pages.size(); i++) {
                assertEquals(doc.pages.get(i).widthMm() * MontagePdfWriter.PT, pdf.getPage(i).getMediaBox().getWidth(), .1);
                ImageIO.write(pdfRenderer.renderImageWithDPI(i, 110), "png", output.resolve("page-" + (i + 1) + ".png").toFile());
            }
        }
        var preview = MontagePdfWriter.preview(doc.pages.getLast(), 4, 4, initial::image);
        assertTrue(preview.problems().isEmpty()); ImageIO.write(preview.image(), "png", output.resolve("editor-preview.png").toFile());
        assertEquals(before, sceneJson(model));
        Screen screen = model.getCurrentScene().getScreens().getFirst();
        screen.setScreenPath(path(List.of(-25d, 10d, 15d))); screen.setStructurePoseXMm(2200);
        model.getCurrentScene().getStageVizLayouts().getFirst().getPlacements().getFirst().setYawDeg(45);
        String changed = sceneJson(model); MontageSources refreshed = sources(model, dir);
        for (Block block : blocks) {
            assertEquals(hashes.get(block.kind).intValue(), pixelHash(initial.image(block)), "old snapshot is stable");
            BufferedImage image = refreshed.image(block);
            assertNotEquals(hashes.get(block.kind).intValue(), pixelHash(image), "refresh must reflect geometry for " + block.kind);
            ImageIO.write(image, "png", output.resolve(block.kind + "-updated.png").toFile());
        }
        assertEquals(changed, sceneJson(model));
    }

    @Test void missingSourcesRejectExportAndKeepPreviousPdf(@TempDir Path dir) throws Exception {
        AppModel model = fixture(dir); List<Block> blocks = selected(model);
        MontageDocument textDoc = new MontageDocument(); Page page = new Page(); Block text = new Block(); text.text = "Предыдущий PDF";
        page.blocks.add(text); textDoc.pages.add(page); Path target = dir.resolve("previous.pdf");
        MontagePdfWriter.write(textDoc, target, b -> null); byte[] previous = Files.readAllBytes(target);
        model.getCurrentScene().getScreens().clear(); model.getCurrentScene().getStageVizLayouts().clear();
        MontageSources missing = sources(model, dir);
        for (Block block : blocks) {
            assertThrows(IOException.class, () -> missing.image(block));
            assertThrows(IOException.class, () -> MontagePdfWriter.write(document(List.of(block)), target, missing::image));
            assertArrayEquals(previous, Files.readAllBytes(target));
        }
        try (var files = Files.list(dir)) { assertFalse(files.anyMatch(p -> p.getFileName().toString().startsWith("montage-"))); }
    }

    @Test void rejectsHiddenEmptyUnknownAndUnapprovedGeometry(@TempDir Path dir) throws Exception {
        AppModel model = fixture(dir); List<Block> blocks = selected(model); Screen screen = model.getCurrentScene().getScreens().getFirst();
        var venue = model.getCurrentScene().getStageVizLayouts().getFirst();
        venue.getPlacements().forEach(p -> p.setVisible(false));
        assertThrows(IOException.class, () -> MontageSpatialRenderer.prepare(model, kind(blocks, Kind.SCENE_PREVIEW)));
        screen.setScreenPath(path(List.of(15d)));
        assertThrows(IOException.class, () -> MontageSpatialRenderer.prepare(model, kind(blocks, Kind.JOINT_ANGLES)));
        screen.setScreenPath(null); screen.getCabinets().forEach(c -> c.setHidden(true));
        assertThrows(IOException.class, () -> MontageSpatialRenderer.prepare(model, kind(blocks, Kind.SCREEN_PREVIEW)));
        screen.getCabinets().forEach(c -> c.setHidden(c.getColIndex() != 0));
        assertThrows(IOException.class, () -> MontageSpatialRenderer.prepare(model, kind(blocks, Kind.JOINT_ANGLES)));
        screen.setCabinetTypeId("missing-type");
        assertThrows(IOException.class, () -> MontageSpatialRenderer.prepare(model, kind(blocks, Kind.SCREEN_PREVIEW)));
    }

    @Test void differentStoredLayoutsHaveDifferentCacheEntries(@TempDir Path dir) throws Exception {
        AppModel model = fixture(dir); var other = model.addStageVizLayout("Другая расстановка");
        other.getPlacements().clear(); other.getPlacements().add(new StageVizPlacement(model.getCurrentScreen().getId(), 0, 0, 0, 80));
        List<Block> scenes = MontageSources.spatialChoices(model.getCurrentScene()).stream().map(MontageSources.Choice::block)
                .filter(b -> b.kind == Kind.SCENE_PREVIEW).toList();
        assertEquals(2, scenes.size()); MontageSources sources = sources(model, dir);
        assertNotEquals(pixelHash(sources.image(scenes.get(0))), pixelHash(sources.image(scenes.get(1))));
    }

    @Test void glFailureIsAnErrorAndDoesNotProduceAReplacementPdf(@TempDir Path dir) throws Exception {
        AppModel model = fixture(dir); Block block = kind(selected(model), Kind.PRERIG);
        Path target = dir.resolve("previous.pdf"); byte[] previous = "previous-pdf-content".getBytes(java.nio.charset.StandardCharsets.UTF_8);
        Files.write(target, previous);
        IOException error = assertThrows(IOException.class, () -> MontagePdfWriter.write(document(List.of(block)), target,
                b -> MontageSpatialRenderer.render(model, b, (layout, items, meshes, camera, w, h) -> { throw new UnsatisfiedLinkError("GL fixture unavailable"); })));
        assertTrue(error.getMessage().contains("GL fixture unavailable")); assertArrayEquals(previous, Files.readAllBytes(target));
        assertThrows(IOException.class, () -> MontageSpatialRenderer.render(model, block, (layout, items, meshes, camera, w, h) -> null));
    }

    @Test void disabled3dModuleHidesNewChoicesAndFailsStoredSources(@TempDir Path dir) throws Exception {
        AppModel model = fixture(dir); Block block = kind(selected(model), Kind.PRERIG);
        var method = Modules.class.getDeclaredMethod("setForTest", Properties.class); method.setAccessible(true);
        Properties props = new Properties(); props.setProperty(Modules.SCENE_3D, "false");
        try {
            method.invoke(null, props); assertTrue(MontageSources.spatialChoices(model.getCurrentScene()).isEmpty());
            assertThrows(IOException.class, () -> sources(model, dir).image(block));
        } finally { Modules.reload(); }
    }
}