package com.vjstb.ledscheme.ui;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.vjstb.ledscheme.model.*;
import com.vjstb.ledscheme.model.MontageDocument.*;
import com.vjstb.ledscheme.service.*;
import com.vjstb.ledscheme.service.tz.MontagePdfWriter;
import com.vjstb.ledscheme.settings.*;
import com.vjstb.ledscheme.store.WorkspaceStore;
import java.awt.*;
import java.awt.event.MouseEvent;
import java.nio.file.*;
import java.util.List;
import javax.swing.*;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.text.PDFTextStripper;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.io.TempDir;
import static org.junit.jupiter.api.Assertions.*;

/** Installers must receive the same complete pages they arranged: persistence, undo, mixed paper,
 * reference remapping, text overflow and actual pointer delivery are regression boundaries. */
public class MontageDocumentTest {
    public static AppModel fixture(Path dir) {
        AppModel model = new AppModel(new WorkspaceStore(dir.resolve("workspace.json").toFile()));
        model.selectProject(model.addProject("Монтаж · пример")); model.selectScene(model.addScene("Основная сцена"));
        CabinetType type = new CabinetType(); type.setName("500×500 · 3.9"); type.setWidthMm(500); type.setHeightMm(500);
        type.setResolutionWidth(128); type.setResolutionHeight(128); type.setWeightKg(8.5); type.setPowerConsumptionW(210);
        model.addCabinetType(type);
        Screen screen = model.addScreen("Центральный экран", type.getId(), 10, 10, 0, 0); model.selectScreen(screen);
        for (int col = 0; col < 10; col++) {
            final int c = col;
            List<String> ids = screen.getCabinets().stream().filter(cab -> cab.getColIndex() == c)
                    .sorted(java.util.Comparator.comparingInt(CabinetInstance::getRowIndex).reversed()).map(CabinetInstance::getId).toList();
            model.getCurrentScene().getPowerChains().add(new PowerChain(col % 3 + 1, ids));
        }
        for (int col = 0; col < 10; col += 2) {
            final int c = col;
            List<String> ids = new java.util.ArrayList<>(screen.getCabinets().stream().filter(cab -> cab.getColIndex() == c)
                    .sorted(java.util.Comparator.comparingInt(CabinetInstance::getRowIndex).reversed()).map(CabinetInstance::getId).toList());
            ids.addAll(screen.getCabinets().stream().filter(cab -> cab.getColIndex() == c + 1)
                    .sorted(java.util.Comparator.comparingInt(CabinetInstance::getRowIndex)).map(CabinetInstance::getId).toList());
            SignalChain chain = new SignalChain(col / 2 + 1, false, ids); chain.setBackupPortNumber(col / 2 + 6);
            model.getCurrentScene().getSignalChains().add(chain);
        }
        return model;
    }
    public static MontageDocument sample(AppModel model) {
        MontageDocument d = MontageDocument.fromScene(model.getCurrentScene());
        Page first = d.pages.get(0); first.title = "Монтаж · обзор и параметры";
        first.blocks.get(0).height = 200;
        Block note = new Block(); note.kind = Kind.NOTE; note.x = 12; note.y = 235; note.width = 175; note.height = 32;
        note.text = "Пример монтажного документа\nСхемы и подписи собраны на общих листах."; first.blocks.add(note);
        for (Page p : d.pages) {
            Block stamp = new Block(); stamp.kind = Kind.STAMP; stamp.text = "Проект=Монтаж · пример\nОбозначение=МТ-01\nОрганизация=AVE\nРазработал=\nПроверил=\nДата=05.12.2026";
            stamp.x = 225; stamp.y = 240; stamp.width = 185; stamp.height = 45; stamp.fontSize = 9;
            p.blocks.get(0).height = 208; p.blocks.add(stamp);
        }
        Page notes = new Page(); notes.title = "Монтажные примечания"; notes.paper = Paper.A4; notes.landscape = false;
        Block text = new Block(); text.text = "Место для порядка монтажа, контактов и дополнительных пояснений.\n\nТекст и изображения можно располагать свободно.";
        text.x = 15; text.y = 30; text.width = 180; text.height = 70; notes.blocks.add(text);
        Block stamp = first.blocks.getLast().copy(); stamp.id = java.util.UUID.randomUUID().toString(); stamp.x = 15; stamp.y = 240;
        notes.blocks.add(stamp); d.pages.add(notes); return d;
    }
    @Test void savesEmbeddedImagesAndRestoresDocumentThroughProjectUndo(@TempDir Path dir) throws Exception {
        AppModel model = fixture(dir); MontageDocument d = sample(model);
        Block image = new Block(); image.kind = Kind.IMAGE;
        var bitmap = new java.awt.image.BufferedImage(16, 16, java.awt.image.BufferedImage.TYPE_INT_RGB);
        var bytes = new java.io.ByteArrayOutputStream(); javax.imageio.ImageIO.write(bitmap, "png", bytes);
        image.imageData = java.util.Base64.getEncoder().encodeToString(bytes.toByteArray()); d.pages.get(0).blocks.add(image);
        image.captionX = 25d; image.captionY = -5d; d.defaultPaper = Paper.A4; d.defaultLandscape = false;
        model.setMontageDocument(d);
        d.pages.get(0).title = "Изменено"; model.setMontageDocument(d); model.undo();
        assertEquals("Монтаж · обзор и параметры", model.getCurrentScene().getMontageDocument().pages.get(0).title);
        model.flushPendingSave(); AppModel reopened = new AppModel(new WorkspaceStore(dir.resolve("workspace.json").toFile()));
        assertEquals(4, reopened.getWorkspace().getProjects().get(0).getScenes().get(0).getMontageDocument().pages.size());
        assertEquals(image.imageData, reopened.getWorkspace().getProjects().get(0).getScenes().get(0).getMontageDocument().pages.get(0).blocks.getLast().imageData);
        MontageDocument restored = reopened.getWorkspace().getProjects().get(0).getScenes().get(0).getMontageDocument();
        assertEquals(25d, restored.pages.get(0).blocks.getLast().captionX);
        assertEquals(-5d, restored.pages.get(0).blocks.getLast().captionY);
        assertEquals(Paper.A4, restored.newPage().paper); assertFalse(restored.newPage().landscape);
        assertEquals(Paper.A3, restored.pages.get(0).paper);
        Scene copy = ProjectCopies.copyScene(model.getCurrentScene(), "Копия");
        assertEquals(copy.getScreens().get(0).getId(), copy.getMontageDocument().pages.get(1).blocks.get(0).screenId);
        assertNotEquals(d.pages.get(1).id, copy.getMontageDocument().pages.get(1).id);
    }
    @Test void exportsMixedPageSizesAndDynamicStampPageNumbers(@TempDir Path dir) throws Exception {
        AppModel model = fixture(dir); MontageDocument doc = sample(model);
        SettingsManager settings = new SettingsManager(new SettingsStore(dir.resolve("settings.json").toFile()));
        MontageSources sources = new MontageSources(model.snapshotForScene(model.getCurrentScene()), settings);
        Path target = dir.resolve("montage.pdf"); MontagePdfWriter.write(doc, target, sources::image);
        try (var pdf = Loader.loadPDF(target.toFile())) {
            assertEquals(4, pdf.getNumberOfPages());
            assertEquals(420 * MontagePdfWriter.PT, pdf.getPage(0).getMediaBox().getWidth(), .1);
            assertEquals(210 * MontagePdfWriter.PT, pdf.getPage(3).getMediaBox().getWidth(), .1);
            String text = new PDFTextStripper().getText(pdf); assertTrue(text.contains("Лист 4")); assertTrue(text.contains("МТ-01"));
        }
        var preview = MontagePdfWriter.preview(doc.pages.get(1), 2, 4, sources::image);
        assertTrue(preview.problems().isEmpty()); assertTrue(preview.image().getWidth() > 1000);
    }
    @Test void rejectsOverflowAndMissingSourcesWithoutReplacingAnExistingPdf(@TempDir Path dir) throws Exception {
        MontageDocument d = new MontageDocument(); Page page = new Page(); d.pages.add(page);
        Block text = new Block(); text.text = "Очень длинная строка ".repeat(200); text.height = 10; page.blocks.add(text);
        Path target = dir.resolve("existing.pdf"); Files.writeString(target, "previous");
        assertThrows(java.io.IOException.class, () -> MontagePdfWriter.write(d, target, b -> null));
        assertEquals("previous", Files.readString(target));
        text.kind = Kind.IMAGE; text.text = "";
        assertThrows(java.io.IOException.class, () -> MontagePdfWriter.write(d, target, b -> null));
        assertEquals("previous", Files.readString(target));
    }
    @Test void changingPaperKeepsEveryBlockInsideThePrintablePage() {
        Page p = new Page(); Block b = new Block(); b.x = 220; b.y = 240; b.width = 185; b.height = 45; p.blocks.add(b);
        p.resize(Paper.A4, false);
        assertTrue(b.x >= 10 && b.y >= 24); assertTrue(b.x + b.width <= p.widthMm() - 10 + .001);
        assertTrue(b.y + b.height <= p.heightMm() - 12 + .001);
    }
    @Test void titleBlockStaysLegibleWhenA3BecomesPortraitA4(@TempDir Path dir) throws Exception {
        MontageDocument d = sample(fixture(dir)); Page page = d.pages.get(0);
        Block stamp = page.blocks.stream().filter(b -> b.kind == Kind.STAMP).findFirst().orElseThrow();
        page.blocks.removeIf(b -> b != stamp);
        page.resize(Paper.A4, false);
        assertEquals(185, stamp.width); assertEquals(45, stamp.height); assertEquals(9, stamp.fontSize);
        assertEquals(15, stamp.x); assertEquals(240, stamp.y);
        assertTrue(MontagePdfWriter.preview(page, 1, 1, b -> null).problems().isEmpty());
        page.resize(Paper.A4, true);
        assertEquals(185, stamp.width); assertEquals(9, stamp.fontSize);
        assertTrue(MontagePdfWriter.preview(page, 1, 1, b -> null).problems().isEmpty());
    }
    @Test void wrapsImageCaptionsAndTitleBlockValuesWithoutLosingText(@TempDir Path dir) throws Exception {
        MontageDocument d = new MontageDocument(); Page page = new Page(); d.pages.add(page);
        Block image = new Block(); image.kind = Kind.IMAGE; image.width = 100; image.height = 120;
        image.text = "Подключение экрана — подробное описание маршрута сигнала и резервной линии\nВторая строка";
        image.bold = true; page.blocks.add(image);
        Block stamp = new Block(); stamp.kind = Kind.STAMP; stamp.fontSize = 9;
        stamp.x = 225; stamp.y = 240; stamp.width = 185; stamp.height = 45;
        stamp.text = "Проект=Длинное название технического проекта с несколькими экранами и дополнительной зоной\nРазработал=Монтажная группа";
        page.blocks.add(stamp);
        Path target = dir.resolve("captions.pdf");
        MontagePdfWriter.write(d, target, b -> new java.awt.image.BufferedImage(100, 100, java.awt.image.BufferedImage.TYPE_INT_RGB));
        try (var pdf = Loader.loadPDF(target.toFile())) {
            String text = new PDFTextStripper().getText(pdf).replaceAll("\\s+", " ");
            assertTrue(text.contains("резервной линии")); assertTrue(text.contains("Вторая строка"));
            assertTrue(text.contains("дополнительной зоной")); assertTrue(text.contains("Монтажная группа"));
        }
        stamp.height = 6;
        assertThrows(java.io.IOException.class, () -> MontagePdfWriter.write(d, target,
                b -> new java.awt.image.BufferedImage(100, 100, java.awt.image.BufferedImage.TYPE_INT_RGB)));
    }
    @Test void titleBlockTableCommitsTheActiveCellAndSupportsUndo(@TempDir Path dir) throws Exception {
        Assumptions.assumeFalse(GraphicsEnvironment.isHeadless());
        SwingUtilities.invokeAndWait(() -> {
            AppModel model = fixture(dir); MontageDocument d = new MontageDocument(); Page p = new Page();
            Block b = new Block(); b.kind = Kind.STAMP; b.text = "Проект=Пример"; p.blocks.add(b); d.pages.add(p); model.setMontageDocument(d);
            MontageEditorDialog dialog = new MontageEditorDialog(null, model, new SettingsManager(new SettingsStore(dir.resolve("settings.json").toFile())));
            try {
                JList<?> list = (JList<?>) find(dialog, c -> c instanceof JList<?> l && l.getModel().getSize() == 1 && l.getModel().getElementAt(0).toString().startsWith("Основная надпись"));
                assertNotNull(list); list.setSelectedIndex(0);
                JTable table = (JTable) find(dialog, c -> "montage.stampFields".equals(c.getName()));
                assertNotNull(table); assertEquals("Проект", table.getValueAt(0, 0));
                assertTrue(table.editCellAt(0, 1)); ((JTextField) table.getEditorComponent()).setText("Новое название");
                ((JButton) find(dialog, c -> c instanceof JButton bt && bt.getText().equals("Применить блок"))).doClick();
                assertEquals("Проект=Новое название", model.getCurrentScene().getMontageDocument().pages.get(0).blocks.get(0).text);
                model.undo(); assertEquals("Пример", table.getValueAt(0, 1));
                ((JButton) find(dialog, c -> c instanceof JButton bt && bt.getText().equals("Копия листа"))).doClick();
                assertEquals(2, model.getCurrentScene().getMontageDocument().pages.size());
                String copy = model.getCurrentScene().getMontageDocument().pages.get(1).id;
                ((JButton) find(dialog, c -> c instanceof JButton bt && bt.getText().equals("Лист ↑"))).doClick();
                assertEquals(copy, model.getCurrentScene().getMontageDocument().pages.get(0).id);
            } finally { dialog.dispose(); }
        });
    }
    @Test void listShortcutsCopySnapshotReorderAndCreatePagesUsingDefaults(@TempDir Path dir) throws Exception {
        Assumptions.assumeFalse(GraphicsEnvironment.isHeadless());
        SwingUtilities.invokeAndWait(() -> {
            AppModel model = fixture(dir); MontageDocument d = sample(model); d.defaultPaper = Paper.A4; d.defaultLandscape = false; model.setMontageDocument(d);
            MontageEditorDialog dialog = new MontageEditorDialog(null, model, new SettingsManager(new SettingsStore(dir.resolve("settings.json").toFile())));
            try {
                JList<?> pages = (JList<?>) find(dialog, c -> "montage.pages".equals(c.getName()));
                assertNotNull(pages); assertTrue(pages.getDragEnabled());
                String original = model.getCurrentScene().getMontageDocument().pages.get(0).id;
                pressAction(pages, "control C");
                pressAction(pages, "control DOWN"); assertEquals(original, model.getCurrentScene().getMontageDocument().pages.get(1).id);
                pressAction(pages, "control UP"); assertEquals(original, model.getCurrentScene().getMontageDocument().pages.get(0).id);
                pressAction(pages, "control V");
                MontageDocument changed = model.getCurrentScene().getMontageDocument();
                assertEquals(5, changed.pages.size()); assertNotEquals(original, changed.pages.get(1).id);
                assertNotEquals(changed.pages.get(0).blocks.get(0).id, changed.pages.get(1).blocks.get(0).id);
                pressAction(pages, "control D"); assertEquals(6, model.getCurrentScene().getMontageDocument().pages.size());
                model.undo(); assertEquals(5, model.getCurrentScene().getMontageDocument().pages.size());
                ((JButton) find(dialog, c -> c instanceof JButton bt && bt.getText().equals("Новый лист"))).doClick();
                Page added = model.getCurrentScene().getMontageDocument().pages.getLast();
                assertEquals(Paper.A4, added.paper); assertFalse(added.landscape);
                assertNotNull(pages.getInputMap(JComponent.WHEN_FOCUSED).get(KeyStroke.getKeyStroke("DELETE")));
                JTextField title = (JTextField) find(dialog, c -> "montage.pageTitle".equals(c.getName()));
                assertNotEquals("copyPage", title.getInputMap().get(KeyStroke.getKeyStroke("control C")), "Text editing must retain its own shortcuts");
                JPanel tools = (JPanel) find(dialog, c -> "montage.pageTools".equals(c.getName()));
                assertNotNull(find(tools, c -> c instanceof JButton bt && bt.getText().equals("Переименовать")));
            } finally { dialog.dispose(); }
        });
    }
    @Test void draggingCaptionMovesOnlyItsTextAndUndoRestoresAutomaticPosition(@TempDir Path dir) throws Exception {
        Assumptions.assumeFalse(GraphicsEnvironment.isHeadless());
        MontageDocument d = new MontageDocument(); Page page = new Page(); d.pages.add(page);
        Block b = new Block(); b.kind = Kind.IMAGE; b.text = "Подпись"; b.x = 40; b.y = 40; b.width = 100; b.height = 80; page.blocks.add(b);
        var bitmap = new java.awt.image.BufferedImage(100, 100, java.awt.image.BufferedImage.TYPE_INT_RGB);
        var preview = MontagePdfWriter.preview(page, 1, 1, ignored -> bitmap);
        var bounds = preview.captions().get(b.id);
        SwingUtilities.invokeAndWait(() -> {
            AppModel model = fixture(dir); model.setMontageDocument(d);
            MontageEditorDialog dialog = new MontageEditorDialog(null, model, new SettingsManager(new SettingsStore(dir.resolve("settings.json").toFile())));
            try {
                JComponent canvas = find(dialog, c -> "montage.canvas".equals(c.getName()));
                installPreview(canvas, page, preview); paintCanvas(canvas);
                int cx = 20 + (int) ((bounds.x() + 2) * 2), cy = 20 + (int) ((bounds.y() + 2) * 2);
                drag(canvas, cx, cy, cx + 60, cy - 40, true);
                Block moved = model.getCurrentScene().getMontageDocument().pages.get(0).blocks.get(0);
                assertEquals(40, moved.x); assertEquals(40, moved.y); assertEquals(100, moved.width); assertEquals(80, moved.height);
                assertEquals(30, moved.captionX, .01); assertEquals(bounds.y() - 40 - 20, moved.captionY, .01);
                model.undo(); assertNull(model.getCurrentScene().getMontageDocument().pages.get(0).blocks.get(0).captionX);
            } finally { dialog.dispose(); }
        });
        b.captionX = 150d; b.captionY = 10d;
        var movedPreview = MontagePdfWriter.preview(page, 1, 1, ignored -> bitmap);
        assertEquals(190, movedPreview.captions().get(b.id).x(), .01);
        assertTrue(movedPreview.captions().get(b.id).x() > b.x + b.width, "Caption is allowed outside its image");
        Path pdfFile = dir.resolve("caption-position.pdf"); MontagePdfWriter.write(d, pdfFile, ignored -> bitmap);
        try (var pdf = Loader.loadPDF(pdfFile.toFile())) { assertTrue(new PDFTextStripper().getText(pdf).contains("Подпись")); }
    }
    @Test void resizingFrameDoesNotStretchTheImageUnderItDuringTheGesture(@TempDir Path dir) throws Exception {
        Assumptions.assumeFalse(GraphicsEnvironment.isHeadless());
        MontageDocument d = new MontageDocument(); Page p = new Page(); d.pages.add(p);
        Block image = new Block(); image.kind = Kind.IMAGE; image.x = 20; image.y = 30; image.width = 120; image.height = 100; p.blocks.add(image);
        Block frame = new Block(); frame.kind = Kind.FRAME; frame.x = 20; frame.y = 30; frame.width = 120; frame.height = 100; p.blocks.add(frame);
        var bitmap = new java.awt.image.BufferedImage(120, 100, java.awt.image.BufferedImage.TYPE_INT_RGB);
        var bg = bitmap.createGraphics(); bg.setColor(Color.RED); bg.fillRect(0, 0, 60, 100); bg.setColor(Color.BLUE); bg.fillRect(60, 0, 60, 100); bg.dispose();
        var preview = MontagePdfWriter.preview(p, 1, 1, ignored -> bitmap);
        SwingUtilities.invokeAndWait(() -> {
            AppModel model = fixture(dir); model.setMontageDocument(d);
            MontageEditorDialog dialog = new MontageEditorDialog(null, model, new SettingsManager(new SettingsStore(dir.resolve("settings.json").toFile())));
            try {
                JComponent canvas = find(dialog, c -> "montage.canvas".equals(c.getName())); installPreview(canvas, p, preview);
                JList<?> blockList = (JList<?>) find(dialog, c -> c instanceof JList<?> l && l.getModel().getSize() == 2 && l.getModel().getElementAt(1).equals("Рамка"));
                blockList.setSelectedIndex(1); var before = paintCanvas(canvas);
                drag(canvas, 300, 280, 240, 180, false);
                var during = paintCanvas(canvas);
                assertEquals(before.getRGB(190, 130), during.getRGB(190, 130), "A frame resize must not remap pixels of the diagram underneath");
                canvas.dispatchEvent(new MouseEvent(canvas, MouseEvent.MOUSE_RELEASED, System.currentTimeMillis(), 0, 240, 180, 1, false, MouseEvent.BUTTON1));
                Block unchanged = model.getCurrentScene().getMontageDocument().pages.get(0).blocks.get(0);
                assertEquals(120, unchanged.width); assertEquals(100, unchanged.height);
                assertEquals(90, model.getCurrentScene().getMontageDocument().pages.get(0).blocks.get(1).width);
            } finally { dialog.dispose(); }
        });
    }
    private static void pressAction(JComponent target, String key) {
        Object action = target.getInputMap(JComponent.WHEN_FOCUSED).get(KeyStroke.getKeyStroke(key)); assertNotNull(action);
        target.getActionMap().get(action).actionPerformed(new java.awt.event.ActionEvent(target, 0, key));
    }
    private static void installPreview(JComponent canvas, Page page, MontagePdfWriter.Preview preview) {
        try { for (var entry : java.util.Map.of("image", preview.image(), "imagePage", page.id, "captions", preview.captions()).entrySet()) {
            var field = canvas.getClass().getDeclaredField(entry.getKey()); field.setAccessible(true); field.set(canvas, entry.getValue());
        }} catch (ReflectiveOperationException e) { throw new AssertionError(e); }
    }
    private static java.awt.image.BufferedImage paintCanvas(JComponent canvas) {
        canvas.setSize(880, 650); var img = new java.awt.image.BufferedImage(880, 650, java.awt.image.BufferedImage.TYPE_INT_RGB);
        var g = img.createGraphics(); canvas.paint(g); g.dispose(); return img;
    }
    private static void drag(JComponent canvas, int x, int y, int endX, int endY, boolean release) {
        long time = System.currentTimeMillis();
        canvas.dispatchEvent(new MouseEvent(canvas, MouseEvent.MOUSE_PRESSED, time, 0, x, y, 1, false, MouseEvent.BUTTON1));
        canvas.dispatchEvent(new MouseEvent(canvas, MouseEvent.MOUSE_DRAGGED, time + 1, MouseEvent.BUTTON1_DOWN_MASK, endX, endY, 0, false, MouseEvent.BUTTON1));
        if (release) canvas.dispatchEvent(new MouseEvent(canvas, MouseEvent.MOUSE_RELEASED, time + 2, 0, endX, endY, 1, false, MouseEvent.BUTTON1));
    }
    @Test void draggingCommitsOneUndoableGesture(@TempDir Path dir) throws Exception {
        Assumptions.assumeFalse(GraphicsEnvironment.isHeadless());
        SwingUtilities.invokeAndWait(() -> {
            AppModel model = fixture(dir); MontageDocument d = new MontageDocument(); Page p = new Page(); Block b = new Block(); p.blocks.add(b);
            Block frame = new Block(); frame.kind = Kind.FRAME; frame.x = 10; frame.y = 24; frame.width = 400; frame.height = 260;
            p.blocks.add(frame); d.pages.add(p); model.setMontageDocument(d);
            MontageEditorDialog dialog = new MontageEditorDialog(null, model, new SettingsManager(new SettingsStore(dir.resolve("settings.json").toFile())));
            try {
                JComponent canvas = find(dialog, c -> c.getClass().getName().endsWith("MontageEditorDialog$Canvas"));
                assertNotNull(canvas); canvas.setSize(880, 650);
                var img = new java.awt.image.BufferedImage(880, 650, java.awt.image.BufferedImage.TYPE_INT_RGB);
                var g = img.createGraphics(); canvas.paint(g); g.dispose();
                long now = System.currentTimeMillis();
                canvas.dispatchEvent(new MouseEvent(canvas, MouseEvent.MOUSE_PRESSED, now, 0, 60, 90, 1, false, MouseEvent.BUTTON1));
                canvas.dispatchEvent(new MouseEvent(canvas, MouseEvent.MOUSE_DRAGGED, now + 1, MouseEvent.BUTTON1_DOWN_MASK, 100, 110, 0, false, MouseEvent.BUTTON1));
                canvas.dispatchEvent(new MouseEvent(canvas, MouseEvent.MOUSE_RELEASED, now + 2, 0, 100, 110, 1, false, MouseEvent.BUTTON1));
                assertEquals(35, model.getCurrentScene().getMontageDocument().pages.get(0).blocks.get(0).x, .1);
                model.undo(); assertEquals(15, model.getCurrentScene().getMontageDocument().pages.get(0).blocks.get(0).x, .1);
            } finally { dialog.dispose(); }
        });
    }
    @Test void stampSwitchRestoresLegacyFieldsAndKeepsNewPagesConsistent(@TempDir Path dir) throws Exception {
        MontageDocument d = new MontageDocument();
        Page a = new Page(), b = new Page(); d.pages.addAll(List.of(a, b));
        Block stamp = new Block(); stamp.kind = Kind.STAMP; stamp.text = "Автор=Иван";
        stamp.width = 185; stamp.height = 45; stamp.fontSize = 9; stamp.x = 50; stamp.y = 220;
        a.blocks.add(stamp); b.paper = Paper.A4; b.landscape = false;
        assertTrue(d.stampsVisible());
        Path file = dir.resolve("legacy.pdf"); MontagePdfWriter.write(d, file, block -> null);
        try (var pdf = Loader.loadPDF(file.toFile())) {
            String text = new PDFTextStripper().getText(pdf);
            assertEquals(2, text.split("Иван", -1).length - 1); assertTrue(text.contains("Лист 2"));
        }
        assertNull(b.stamp(), "Export must not touch the live document");
        d.showStamps(true, "Test"); d.showStamps(true, "Test");
        assertEquals(1, b.blocks.size()); assertEquals(20, b.stamp().x); assertEquals(247, b.stamp().y);
        assertNotEquals(stamp.id, b.stamp().id); assertEquals(stamp.text, b.stamp().text);
        b.stamp().text = "Автор=Анна";
        d.showStamps(false, "Test"); assertTrue(a.blocks.isEmpty()); assertTrue(b.blocks.isEmpty());
        assertNull(d.newPage().stamp());
        ObjectMapper mapper = new ObjectMapper();
        var saved = mapper.readValue(mapper.writeValueAsBytes(d.copy()), MontageDocument.class);
        assertFalse(saved.stampsVisible()); saved.pages.get(1).resize(Paper.A3, true);
        saved.showStamps(true, "Test");
        assertEquals("Автор=Иван", saved.pages.get(0).stamp().text);
        assertEquals(50, saved.pages.get(0).stamp().x); assertEquals(stamp.id, saved.pages.get(0).stamp().id);
        assertEquals("Автор=Анна", saved.pages.get(1).stamp().text); assertEquals(230, saved.pages.get(1).stamp().x);
        assertEquals(stamp.text, saved.newPage().stamp().text);
    }

    @Test void pageMarginsApplyToGeometryAndPdfWithoutMovingTitleBlocks(@TempDir Path dir) throws Exception {
        MontageDocument d = new MontageDocument(); Page p = new Page(); p.title = "Header"; d.pages.add(p);
        Block b = new Block(); b.kind = Kind.SCHEMA; b.x = 10; b.y = 26; b.width = 400; b.height = 255; p.blocks.add(b);
        Margins m = new Margins(); m.left = 18; m.right = 6; m.top = 4; m.bottom = 5; m.header = false; m.footer = false;
        p.applyMargins(m); assertEquals(18, b.x); assertEquals(4, b.y); assertEquals(396, b.width); assertEquals(288, b.height);
        d.showStamps(true, "Test"); assertEquals(p.stamp().y - 3, b.y + b.height);
        d.showStamps(false, "Test"); assertEquals(288, b.height);
        p.resize(Paper.A4, false); assertEquals(186, b.width);
        Margins invalid = m.copy(); invalid.right = 200;
        assertThrows(IllegalArgumentException.class, () -> p.applyMargins(invalid));
        assertEquals(6, p.copy().margins.right);
        b.kind = Kind.TEXT; b.text = "Content"; b.y = 0; b.x = 0; b.constrain(p);
        assertEquals(4, b.y); assertEquals(18, b.x);
        Path file = dir.resolve("no-footer.pdf"); MontagePdfWriter.write(d, file, block -> null);
        try (var pdf = Loader.loadPDF(file.toFile())) {
            assertEquals("Content", new PDFTextStripper().getText(pdf).strip());
        }
    }

    @Test void stampSwitchIsOneUndoAndClipboardCannotCreateMixedPages(@TempDir Path dir) throws Exception {
        Assumptions.assumeFalse(GraphicsEnvironment.isHeadless());
        SwingUtilities.invokeAndWait(() -> {
            AppModel model = fixture(dir);
            var dialog = new MontageEditorDialog(null, model, new SettingsManager(new SettingsStore(dir.resolve("settings.json").toFile())));
            try {
                var scene = model.getCurrentScene();
                var toggle = (JCheckBox) find(dialog, c -> "montage.stampAll".equals(c.getName()));
                var list = (JList<?>) find(dialog, c -> "montage.blocks".equals(c.getName()));
                var pages = (JList<?>) find(dialog, c -> "montage.pages".equals(c.getName()));
                assertFalse(toggle.isSelected()); toggle.doClick();
                assertTrue(scene.getMontageDocument().pages.stream().allMatch(p -> p.stamp() != null));
                pressAction(list, "control D"); pressAction(list, "DELETE");
                assertEquals(2, list.getModel().getSize());
                pressAction(list, "control C");
                var table = (JTable) find(dialog, c -> "montage.stampFields".equals(c.getName()));
                assertTrue(table.editCellAt(0, 1)); ((JTextField) table.getEditorComponent()).setText("Изменено");
                toggle.doClick(); pressAction(list, "control V");
                assertTrue(scene.getMontageDocument().pages.stream().allMatch(p -> p.stamp() == null));
                toggle.doClick(); assertTrue(scene.getMontageDocument().pages.getFirst().stamp().text.contains("Изменено"));
                model.undo(); assertFalse(toggle.isSelected());
                pressAction(pages, "control C"); toggle.doClick(); pressAction(pages, "control V");
                assertTrue(scene.getMontageDocument().pages.stream().allMatch(p -> p.stamp() != null));
            } finally { dialog.dispose(); }
        });
    }

    @Test void schemaBlockUsesProfileAndKeysTheCacheByItsOwnOptions(@TempDir Path dir) throws Exception {
        AppModel model = fixture(dir);
        SchemaNode node = model.addSchemaNode(SchemaMode.SIGNAL, SchemaNodeType.SCREEN, "A", 0, 0, model.getCurrentScreen().getId());
        node.setWidth(700); node.setHeight(700);
        Block b = new Block(); b.kind = Kind.SCHEMA; b.sheetId = node.getSheetId();
        SettingsManager settings = new SettingsManager(new SettingsStore(dir.resolve("test.json").toFile()));
        settings.activeProfile().setSchemaStylePreset(SchemaStylePreset.SCREEN);
        settings.activeProfile().setExportSchemaStyle(ExportSchemaStyle.PRINT);
        var sources = new MontageSources(model.snapshotForScene(model.getCurrentScene()), settings);
        var full = sources.image(b); b.showLegend = false;
        var plain = sources.image(b); assertTrue(full.getHeight() > plain.getHeight());
        b.showWiring = false; var solid = sources.image(b); assertNotSame(plain, solid);
        b.printSchema = true; var print = sources.image(b.copy());
        assertNotSame(solid, print);
        assertEquals(Color.WHITE.getRGB(), print.getRGB(0, 0));
        assertEquals(SchemaStylePreset.SCREEN, settings.activeProfile().getSchemaStylePreset());
        assertEquals(ExportSchemaStyle.PRINT, settings.activeProfile().getExportSchemaStyle());
        b.kind = Kind.SIGNAL; b.screenId = model.getCurrentScreen().getId();
        int without = sources.image(b).getHeight(); b.showLegend = true;
        assertTrue(sources.image(b).getHeight() > without);
    }

    private static JComponent find(Container parent, java.util.function.Predicate<Component> match) {
        for (Component c : parent.getComponents()) { if (c instanceof JComponent jc && match.test(c)) return jc;
            if (c instanceof Container child) { JComponent found = find(child, match); if (found != null) return found; } }
        return null;
    }
}
