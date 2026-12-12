package com.vjstb.ledscheme.ui;

import static org.junit.jupiter.api.Assertions.*;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.vjstb.ledscheme.i18n.UiText;
import com.vjstb.ledscheme.model.*;
import com.vjstb.ledscheme.model.FreeStructure.*;
import com.vjstb.ledscheme.model.MontageDocument.*;
import com.vjstb.ledscheme.service.*;
import com.vjstb.ledscheme.service.stageviz.WorldMesh;
import com.vjstb.ledscheme.service.tz.MontagePdfWriter;
import com.vjstb.ledscheme.settings.*;
import com.vjstb.ledscheme.store.WorkspaceStore;
import java.awt.*;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.nio.file.*;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicReference;
import javax.imageio.ImageIO;
import javax.swing.*;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.rendering.PDFRenderer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/** Focused regression for draft symbols in montage aggregates, using the real source picker/writer. */
class MontageStructureDraftsTest {
    private static final ObjectMapper JSON = new ObjectMapper();
    private final String language = UiText.locale().getLanguage();
    @TempDir Path dir;
    @AfterEach void restoreLanguage() { UiText.initialize(language); }

    private record Fixture(AppModel model, Screen screen, Screen other, StageVizLayout base,
                           StageVizLayout rotated, StageVizLayout hidden, StageVizLayout missing,
                           Assembly symbol, Assembly detached) { }

    private static Template template(boolean hidden) {
        return new Template("asymmetric", 1, "Offset support", List.of(
                new PhysicalPart("Foot", 650, 400, 100, 120, -80, 0, null),
                new PhysicalPart("Upright", 100, 150, 1400, -180, 90, 100, null)),
                List.of(), List.of(Pose.IDENTITY, Pose.of(0, 0, 0, 17, 0, 12)), hidden ? List.of(0, 1) : List.of());
    }
    private Fixture fixture(boolean towers) {
        AppModel m = new AppModel(new WorkspaceStore(dir.resolve("workspace.json").toFile()));
        m.selectProject(m.addProject("Draft regression")); m.selectScene(m.addScene("Two screens"));
        CabinetType c = new CabinetType(); c.setName("500x500"); c.setWidthMm(500); c.setHeightMm(500);
        c.setDepthMm(100d); c.setResolutionWidth(128); c.setResolutionHeight(128); m.addCabinetType(c);
        Screen a = m.addScreen("Screen A", c.getId(), 3, 4, 0, 0, towers ? ScreenMountType.STRUCTURE : ScreenMountType.RIGGED);
        if (towers) {
            StructureFrameType f = new StructureFrameType(); f.setName("950 frame"); f.setKind(StructureFrameType.Kind.FRAME);
            f.setHeightMm(950d); f.setWidthMm(500d); f.setDepthMm(51d); m.addStructureFrameType(f);
            m.updateScreenStructure(a, 2000, 3, 2, 2, 1, 500, .6, f.getId(), null, null, 0, "", ScreenCurveType.FLAT, 10000, false, 600, 2);
        }
        a.setStructurePoseXMm(700); a.setStructurePoseZMm(350); a.setStructureScreenElevationMm(200);
        Screen b = m.addScreen("Screen B", c.getId(), 2, 2, 0, 0, ScreenMountType.RIGGED);
        b.setStructurePoseXMm(-2200); b.setStructurePoseZMm(700); m.selectScreen(a);
        var base = layout(m, "Original", a, b);
        var rotated = layout(m, "Rotated 90", a, b);
        var p = rotated.placementFor(a.getId()); p.setXMm(2800); p.setYMm(550); p.setZMm(-1300); p.setYawDeg(90);
        var hidden = layout(m, "Hidden A", a, b); hidden.placementFor(a.getId()).setVisible(false);
        var missing = layout(m, "Missing A", b);
        Assembly symbol = FreeStructureOps.add(Assembly.forScreen("Visible A", a.getId()), template(false), Pose.of(-800, 50, 900, 23, 10, -5));
        Assembly detached = FreeStructureOps.add(Assembly.empty("Scene symbol"), template(false), Pose.of(-3300, 0, -1000, -15, 0, 0));
        m.setFreeStructureAssembly(symbol); m.setFreeStructureAssembly(detached);
        m.setFreeStructureAssembly(FreeStructureOps.add(Assembly.forScreen("Visible B", b.getId()), template(false), Pose.of(250, 0, 600, 0, 0, 0)));
        return new Fixture(m, a, b, base, rotated, hidden, missing, symbol, detached);
    }
    private static StageVizLayout layout(AppModel m, String name, Screen... screens) {
        StageVizLayout l = m.addStageVizLayout(name); l.getPlacements().clear();
        for (Screen s : screens) l.getPlacements().add(PrerigLayouts.placement(s, m.typeOf(s), m.getWorkspace()));
        return l;
    }
    private static List<Assembly> drafts(Fixture f) {
        Assembly empty = Assembly.forScreen("Empty draft", f.screen.getId());
        Assembly hidden = FreeStructureOps.add(Assembly.forScreen("Hidden draft", f.screen.getId()), template(true), Pose.IDENTITY);
        f.model.setFreeStructureAssembly(empty); f.model.setFreeStructureAssembly(hidden); return List.of(empty, hidden);
    }
    private static Block aggregate(Fixture f, StageVizLayout layout) {
        return MontageSources.spatialChoices(f.model.getCurrentScene()).stream().map(MontageSources.Choice::block)
                .filter(b -> b.freeStructureAssemblyId == null && (layout == null
                        ? b.kind == Kind.STRUCTURE_PREVIEW && Objects.equals(b.screenId, f.screen.getId())
                        : b.kind == Kind.SCENE_PREVIEW && b.includeFrameStructure && Objects.equals(b.stageVizLayoutId, layout.getId())))
                .findFirst().orElseThrow();
    }
    private static Block explicit(Assembly a, StageVizLayout layout) {
        Block b = new Block(); b.kind = layout == null ? Kind.STRUCTURE_PREVIEW : Kind.SCENE_PREVIEW;
        b.freeStructureAssemblyId = a.id(); b.stageVizLayoutId = layout == null ? null : layout.getId();
        b.includeFrameStructure = layout != null; return b;
    }
    private SettingsManager settings(String lang) {
        SettingsManager s = new SettingsManager(new SettingsStore(dir.resolve("settings-" + lang + ".json").toFile()));
        s.getSettings().setExportTextLanguage(lang); return s;
    }
    private MontageSources sources(AppModel m) { return new MontageSources(m.snapshotForScene(m.getCurrentScene()), settings("en")); }
    private static List<WorldMesh> meshes(Fixture f, Block b) throws IOException { return MontageSpatialRenderer.prepare(f.model, b).worldMeshes(); }
    private static List<WorldMesh> owned(List<WorldMesh> meshes, Assembly a) {
        return meshes.stream().filter(m -> a.instances().stream().anyMatch(i -> i.id().equals(m.ownerId()))).toList();
    }

    @ParameterizedTest @ValueSource(booleans = {true, false})
    void aggregatesSkipOnlyValidDraftsAndPreserveExactTransforms(boolean towers) throws Exception {
        Fixture f = fixture(towers);
        var blocks = List.of(aggregate(f, null), aggregate(f, f.base), aggregate(f, f.rotated));
        var before = new ArrayList<List<WorldMesh>>(); for (Block b : blocks) before.add(meshes(f, b));
        if (towers) assertTrue(before.getFirst().size() > f.symbol.instances().getFirst().templateSnapshot().parts().size());
        drafts(f); String scene = JSON.writeValueAsString(f.model.getCurrentScene());
        for (int i = 0; i < blocks.size(); i++) assertEquals(before.get(i), meshes(f, blocks.get(i)), "drafts must not change geometry or order");
        assertEquals(FreeStructureGeometry.evaluate(f.symbol, f.model.getCurrentScene()).worldMeshes(), owned(before.getFirst(), f.symbol));
        var original = owned(before.get(1), f.symbol); var rotated = owned(before.get(2), f.symbol);
        var from = f.base.placementFor(f.screen.getId()); var to = f.rotated.placementFor(f.screen.getId());
        for (int i = 0; i < original.size(); i++) for (int v = 0; v < original.get(i).vertices().size(); v++) {
            var a = original.get(i).vertices().get(v); var b = rotated.get(i).vertices().get(v);
            assertEquals(to.getXMm() + a.z() - from.getZMm(), b.x(), 1e-7);
            assertEquals(to.getYMm() + a.y() - from.getYMm(), b.y(), 1e-7);
            assertEquals(to.getZMm() - a.x() + from.getXMm(), b.z(), 1e-7);
        }
        var otherIds = f.model.getCurrentScene().getFreeStructureAssemblies().stream().filter(a -> f.other.getId().equals(a.screenId())).findFirst().orElseThrow();
        assertEquals(owned(before.get(1), otherIds), owned(before.get(2), otherIds), "B stays put");
        for (var layout : List.of(f.base, f.rotated, f.hidden, f.missing))
            assertEquals(FreeStructureGeometry.evaluate(f.detached).worldMeshes(), owned(meshes(f, explicit(f.detached, layout)), f.detached));
        assertEquals(scene, JSON.writeValueAsString(f.model.getCurrentScene()), "render preparation is read-only");
    }

    @Test void explicitDraftsMissingReferencesAndEmptyAggregatesKeepDiagnostics() throws Exception {
        Fixture f = fixture(false); var drafts = drafts(f); MontageSources source = sources(f.model);
        for (Assembly a : drafts) for (Block b : List.of(explicit(a, null), explicit(a, f.base)))
            assertEquals(documentTextMessage("montage.structure.empty"), assertThrows(IOException.class, () -> source.image(b)).getMessage());
        Block missing = explicit(f.symbol, f.base); missing.freeStructureAssemblyId = "missing";
        assertEquals(documentTextMessage("montage.structure.missing"), assertThrows(IOException.class, () -> source.image(missing)).getMessage());
        Assembly orphan = Assembly.forScreen("Orphan", "missing-screen"); f.model.setFreeStructureAssembly(orphan);
        assertTrue(assertThrows(IOException.class, () -> sources(f.model).image(explicit(orphan, null))).getMessage().contains("Missing symbol screen"));
        Block screen = aggregate(f, null), scene = aggregate(f, f.base);
        f.model.getCurrentScene().setFreeStructureAssemblies(drafts);
        MontageSources empty = sources(f.model);
        for (Block b : List.of(screen, scene)) assertEquals(documentTextMessage("montage.structure.empty"), assertThrows(IOException.class, () -> empty.image(b)).getMessage());
    }
    private static String documentTextMessage(String key) { return UiText.withExportLanguage("en", () -> DocumentText.get(key)); }

    @ParameterizedTest @ValueSource(booleans = {false, true})
    void malformedEmptyOrHiddenDraftIsValidatedBeforeSkipping(boolean hidden) throws Exception {
        Fixture f = fixture(true); Assembly a = drafts(f).get(hidden ? 1 : 0);
        Assembly broken = new Assembly(1, a.id(), a.name(), a.instances(),
                List.of(new Joint("broken", "missing-a", "c", "missing-b", "c")), a.groups(), a.screenId());
        // Simulate damaged in-memory data at the renderer boundary; normal setters already reject this.
        var field = Scene.class.getDeclaredField("freeStructureAssemblies"); field.setAccessible(true);
        var list = new ArrayList<>(f.model.getCurrentScene().getFreeStructureAssemblies()); list.removeIf(x -> x.id().equals(a.id())); list.add(broken);
        field.set(f.model.getCurrentScene(), List.copyOf(list));
        MontageSources source = new MontageSources(f.model, settings("en"));
        for (Block b : List.of(aggregate(f, null), aggregate(f, f.base)))
            assertTrue(assertThrows(IOException.class, () -> source.image(b)).getMessage().contains("Missing instance: missing-a"));
    }

    @Test void invalidGeometryIsNotDiscardedByAggregates() throws Exception {
        Fixture f = fixture(true);
        Template huge = new Template("overflow", 1, "Overflow", List.of(new PhysicalPart("Box", 1, 1, 1, Double.MAX_VALUE, 0, 0, null)), List.of());
        f.model.setFreeStructureAssembly(FreeStructureOps.add(Assembly.forScreen("Invalid geometry", f.screen.getId()), huge,
                Pose.of(Double.MAX_VALUE, 0, 0, 0, 0, 0)));
        MontageSources source = sources(f.model);
        for (Block b : List.of(aggregate(f, null), aggregate(f, f.base)))
            assertTrue(assertThrows(IOException.class, () -> source.image(b)).getMessage().contains("Non-finite"));
    }

    @ParameterizedTest @ValueSource(strings = {"ru", "en"})
    void actualPickerFiltersLayoutsAndOffersSymbolOnlyAggregates(String lang) throws Exception {
        UiText.initialize(lang); Fixture f = fixture(false); drafts(f);
        var choices = MontageSources.spatialChoices(f.model.getCurrentScene());
        for (var layout : List.of(f.base, f.rotated, f.hidden, f.missing)) {
            boolean visible = layout == f.base || layout == f.rotated;
            assertEquals(visible, choices.stream().anyMatch(c -> c.block().kind == Kind.SCENE_PREVIEW
                    && Objects.equals(c.block().stageVizLayoutId, layout.getId()) && Objects.equals(c.block().freeStructureAssemblyId, f.symbol.id())));
            Block detached = choices.stream().map(MontageSources.Choice::block).filter(b -> b.kind == Kind.SCENE_PREVIEW
                    && Objects.equals(b.stageVizLayoutId, layout.getId()) && Objects.equals(b.freeStructureAssemblyId, f.detached.id())).findFirst().orElseThrow();
            assertFalse(detached.includeFrameStructure, "an unbound assembly choice keeps its original composition without legacy towers");
            if (!visible) assertTrue(assertThrows(IOException.class, () -> sources(f.model).image(explicit(f.symbol, layout))).getMessage().contains("not visible"));
        }
        // A removed screen must not leave a mixed picker option even if a stale visible placement remains.
        f.model.getCurrentScene().getScreens().remove(f.screen);
        assertFalse(MontageSources.spatialChoices(f.model.getCurrentScene()).stream().anyMatch(c -> c.block().kind == Kind.SCENE_PREVIEW && Objects.equals(c.block().freeStructureAssemblyId, f.symbol.id())));
        f.model.getCurrentScene().getScreens().add(0, f.screen);
        MontageDocument doc = new MontageDocument(); doc.pages.add(new Page()); f.model.setMontageDocument(doc);
        AtomicReference<MontageEditorDialog> ref = new AtomicReference<>();
        edt(() -> { var editor = new MontageEditorDialog(null, f.model, settings(lang)); ref.set(editor); editor.setVisible(true); });
        try {
            edt(() -> pick(ref.get(), f, aggregate(f, null), lang + "-screen")); awaitPreview(ref.get());
            edt(() -> { button(ref.get(), "Новый лист").doClick(); pick(ref.get(), f, aggregate(f, f.rotated), lang + "-scene"); }); awaitPreview(ref.get());
            var saved = f.model.getCurrentScene().getMontageDocument();
            assertEquals(f.screen.getId(), saved.pages.getFirst().blocks.getFirst().screenId);
            assertTrue(saved.pages.get(1).blocks.getFirst().includeFrameStructure);
            assertNull(saved.pages.get(1).blocks.getFirst().freeStructureAssemblyId);
            edt(() -> saveWindow(ref.get(), "editor-" + lang));
        } finally { edt(() -> ref.get().dispose()); }
    }

    @Test void realAggregateSourcesRenderPdfAndExplicitDraftFailurePreservesIt() throws Exception {
        Fixture f = fixture(true); drafts(f);
        var blocks = List.of(aggregate(f, null), aggregate(f, f.rotated));
        MontageDocument doc = new MontageDocument();
        for (Block b : blocks) { Page p = new Page(); p.paper = doc.pages.isEmpty() ? Paper.A3 : Paper.A4;
            p.title = "Draft regression"; b.x = 10; b.y = 25; b.width = p.widthMm() - 20; b.height = p.heightMm() - 42; p.blocks.add(b); doc.pages.add(p); }
        f.model.setMontageDocument(doc); f.model.flushPendingSave();
        String before = JSON.writeValueAsString(f.model.getCurrentScene()); MontageSources source = sources(f.model);
        for (int i = 0; i < blocks.size(); i++) {
            Block b = blocks.get(i); var p = MontageSpatialRenderer.prepare(f.model, b);
            var withoutSymbol = p.worldMeshes().stream().filter(mesh -> owned(List.of(mesh), f.symbol).isEmpty()).toList();
            BufferedImage full = StageViz3DPanel.renderDetached(p.layout(), p.items(), p.worldMeshes(), p.camera(), 1600, 900);
            BufferedImage control = StageViz3DPanel.renderDetached(p.layout(), p.items(), withoutSymbol, p.camera(), 1600, 900);
            long delta = 0; for (int y = 0; y < 900; y++) for (int x = 0; x < 1600; x++) if (full.getRGB(x,y) != control.getRGB(x,y)) delta++;
            assertTrue(delta > 500, "actual visible symbol pixels, same camera, no captions");
            ImageIO.write(source.image(b), "png", output().resolve("aggregate-" + i + ".png").toFile());
        }
        Path pdf = output().resolve("draft-aggregates.pdf"); MontagePdfWriter.write(doc, pdf, source::image);
        byte[] previous = Files.readAllBytes(pdf);
        try (var loaded = Loader.loadPDF(pdf.toFile())) {
            assertEquals(2, loaded.getNumberOfPages());
            for (int i = 0; i < 2; i++) {
                assertEquals(doc.pages.get(i).widthMm() * MontagePdfWriter.PT, loaded.getPage(i).getMediaBox().getWidth(), .1);
                ImageIO.write(new PDFRenderer(loaded).renderImageWithDPI(i, 100), "png", output().resolve("pdf-page-" + (i + 1) + ".png").toFile());
            }
        }
        assertEquals(before, JSON.writeValueAsString(f.model.getCurrentScene()));
        Files.copy(dir.resolve("workspace.json"), output().resolve("draft-project.json"), StandardCopyOption.REPLACE_EXISTING);
        var draft = f.model.getCurrentScene().getFreeStructureAssemblies().stream().filter(a -> a.instances().isEmpty()).findFirst().orElseThrow();
        Block savedSource = explicit(draft, f.rotated); doc.pages.getFirst().blocks.clear(); doc.pages.getFirst().blocks.add(savedSource);
        assertThrows(IOException.class, () -> MontagePdfWriter.write(doc, pdf, source::image));
        assertArrayEquals(previous, Files.readAllBytes(pdf));
        assertFalse(MontagePdfWriter.preview(doc.pages.getFirst(), 1, 1, source::image).problems().isEmpty());
    }

    private static Path output() throws IOException { Path p = Path.of(System.getProperty("ave31.artifacts")); Files.createDirectories(p); return p; }
    @FunctionalInterface interface Work { void run() throws Exception; }
    private static void edt(Work w) throws Exception {
        AtomicReference<Throwable> fail = new AtomicReference<>();
        SwingUtilities.invokeAndWait(() -> { try { w.run(); } catch (Throwable t) { fail.set(t); } });
        if (fail.get() != null) throw new AssertionError(fail.get());
    }
    private static Object field(Object o, String name) throws Exception { var f = o.getClass().getDeclaredField(name); f.setAccessible(true); return f.get(o); }
    private static Component find(Container c, String name) {
        for (Component x : c.getComponents()) { if (name.equals(x.getName())) return x;
            if (x instanceof Container n) { Component v = find(n, name); if (v != null) return v; } } return null;
    }
    private static JButton button(Container c, String text) {
        for (Component x : c.getComponents()) { if (x instanceof JButton b && text.equals(b.getText())) return b;
            if (x instanceof Container n) { JButton v = button(n, text); if (v != null) return v; } } return null;
    }
    private static void saveWindow(Window w, String name) throws Exception {
        BufferedImage image = new BufferedImage(w.getWidth(), w.getHeight(), BufferedImage.TYPE_INT_RGB);
        var g = image.createGraphics(); w.paintAll(g); g.dispose(); ImageIO.write(image, "png", output().resolve(name + ".png").toFile());
    }
    private static void pick(MontageEditorDialog editor, Fixture f, Block desired, String screenshot) throws Exception {
        var choices = MontageSources.spatialChoices(f.model.getCurrentScene());
        String label = choices.stream().filter(c -> c.block().kind == desired.kind && Objects.equals(c.block().screenId, desired.screenId)
                && Objects.equals(c.block().stageVizLayoutId, desired.stageVizLayoutId) && c.block().freeStructureAssemblyId == null
                && c.block().includeFrameStructure == desired.includeFrameStructure).findFirst().orElseThrow().name();
        AtomicReference<Throwable> fail = new AtomicReference<>(); javax.swing.Timer timer = new javax.swing.Timer(100, null);
        long deadline = System.nanoTime() + 10_000_000_000L;
        timer.addActionListener(e -> {
            for (Window w : editor.getOwnedWindows()) if (w.isShowing() && w instanceof JDialog dialog) {
                JComboBox<?> combo = (JComboBox<?>) find(dialog, "montage.sourcePicker"); if (combo == null) continue;
                timer.stop(); try {
                    // Inspect the actual combo, not only its inventory helper.
                    for (int i = 0; i < combo.getItemCount(); i++) {
                        String name = combo.getItemAt(i).toString();
                        assertFalse((name.contains("Hidden A") || name.contains("Missing A")) && name.contains("Visible A"));
                    }
                    combo.setSelectedItem(label); assertEquals(label, combo.getSelectedItem()); saveWindow(dialog, "picker-" + screenshot);
                    button(dialog, UIManager.getString("OptionPane.okButtonText")).doClick();
                } catch (Throwable t) { fail.set(t); dialog.dispose(); } return;
            }
            if (System.nanoTime() > deadline) { timer.stop(); fail.set(new AssertionError("picker timeout")); for (Window w : editor.getOwnedWindows()) w.dispose(); }
        });
        timer.start(); try { button(editor, "Схема из проекта").doClick(); } finally { timer.stop(); }
        if (fail.get() != null) throw new AssertionError(fail.get());
    }
    private static void awaitPreview(MontageEditorDialog editor) throws Exception {
        long deadline = System.nanoTime() + 20_000_000_000L;
        while (System.nanoTime() < deadline) {
            AtomicReference<Boolean> ready = new AtomicReference<>(false);
            edt(() -> ready.set(field(editor, "previewWorker") == null && !((javax.swing.Timer) field(editor, "renderDelay")).isRunning()
                    && field(field(editor, "canvas"), "image") != null));
            if (ready.get()) {
                edt(() -> assertTrue(((JLabel) field(editor, "status")).getText().isBlank(), "real preview must have no source errors"));
                return;
            }
            Thread.sleep(100);
        }
        fail("preview timeout");
    }
}
