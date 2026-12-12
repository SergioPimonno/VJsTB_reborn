package com.vjstb.ledscheme.ui;

import com.vjstb.ledscheme.model.*;
import com.vjstb.ledscheme.model.MontageDocument.*;
import com.vjstb.ledscheme.service.AppModel;
import com.vjstb.ledscheme.service.tz.MontagePdfWriter;
import com.vjstb.ledscheme.settings.*;
import java.awt.*;
import java.awt.event.*;
import java.awt.image.BufferedImage;
import java.nio.file.Path;
import javax.swing.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.io.TempDir;
import static org.junit.jupiter.api.Assertions.*;

/** Regression boundaries from the installation editor: empty screen nodes, unreadable fixed zoom,
 * and copying a title block to another page must preserve the original and support undo. */
class MontageViewTest {
    private static SettingsManager settings(Path dir) {
        return new SettingsManager(new SettingsStore(dir.resolve("settings.json").toFile()));
    }
    @Test void generalSchemasIncludeCabinetWiringForPowerAndSignal(@TempDir Path dir) throws Exception {
        AppModel model = MontageDocumentTest.fixture(dir);
        Screen screen = model.getCurrentScreen();
        for (SchemaMode mode : new SchemaMode[]{SchemaMode.POWER, SchemaMode.SIGNAL}) {
            SchemaNode node = model.addSchemaNode(mode, SchemaNodeType.SCREEN, screen.getName(), 0, 0, screen.getId());
            node.setWidth(800); node.setHeight(800);
            Block block = new Block(); block.kind = Kind.SCHEMA; block.sheetId = node.getSheetId();
            MontageSources sources = new MontageSources(model.snapshotForScene(model.getCurrentScene()), settings(dir));
            BufferedImage image = sources.image(block);
            // Inside the screen, well below its heading: a solid rectangle has no lines here.
            int dark = 0;
            for (int y = image.getHeight() / 3; y < image.getHeight() * 3 / 4; y++)
                for (int x = image.getWidth() / 3; x < image.getWidth() * 3 / 4; x++) {
                    Color ink = new Color(image.getRGB(x, y));
                    if (ink.getRed() < 100 && ink.getGreen() < 100 && ink.getBlue() < 100) dark++;
                }
            assertTrue(dark > 500, mode + ": expected cabinet grid, chain lines and labels inside the screen");
        }
    }
    @Test void previewRerendersAtZoomResolutionWithoutUnboundedBitmapAllocation() throws Exception {
        Page page = new Page();
        var standard = MontagePdfWriter.preview(page, 1, 1, b -> null);
        var enlarged = MontagePdfWriter.preview(page, 1, 1, b -> null, 2.5);
        assertTrue(enlarged.image().getWidth() > standard.image().getWidth() * 2);
        var bounded = MontagePdfWriter.preview(page, 1, 1, b -> null, 100);
        assertTrue((long) bounded.image().getWidth() * bounded.image().getHeight() <= 12_000_000);
        assertEquals(standard.captions(), enlarged.captions());
    }
    @Test void copiesIndependentTitleBlockAcrossPaperSizesAndUndoRemovesOnlyThePaste(@TempDir Path dir) throws Exception {
        Assumptions.assumeFalse(GraphicsEnvironment.isHeadless());
        SwingUtilities.invokeAndWait(() -> {
            AppModel model = MontageDocumentTest.fixture(dir);
            MontageDocument doc = new MontageDocument(); Page from = new Page(), to = new Page();
            to.paper = Paper.A4; to.landscape = false; doc.pages.add(from); doc.pages.add(to);
            Block stamp = new Block(); stamp.kind = Kind.STAMP; stamp.text = "Проект=Копируемая основная надпись";
            stamp.x = 225; stamp.y = 240; stamp.width = 185; stamp.height = 45; stamp.fontSize = 9;
            stamp.color = "#336699"; from.blocks.add(stamp); model.setMontageDocument(doc);
            MontageEditorDialog editor = new MontageEditorDialog(null, model, settings(dir));
            try {
                JList<?> pages = (JList<?>) find(editor, "montage.pages"), blocks = (JList<?>) find(editor, "montage.blocks");
                blocks.setSelectedIndex(0); action(blocks, "control C");
                pages.setSelectedIndex(1); action(pages, "control V");
                MontageDocument saved = model.getCurrentScene().getMontageDocument();
                Block pasted = saved.pages.get(1).blocks.getFirst();
                assertNotEquals(stamp.id, pasted.id); assertEquals(2, saved.pages.size());
                assertEquals(stamp.text, pasted.text); assertEquals(185, pasted.width); assertEquals(45, pasted.height);
                assertEquals(9, pasted.fontSize); assertEquals(stamp.color, pasted.color);
                assertEquals(225, saved.pages.get(0).blocks.getFirst().x);
                assertEquals(to.widthMm() - 5, pasted.x + pasted.width);
                model.undo(); assertTrue(model.getCurrentScene().getMontageDocument().pages.get(1).blocks.isEmpty());
                action(pages, "control V"); assertEquals(1, model.getCurrentScene().getMontageDocument().pages.get(1).blocks.size());
                // Copying a page replaces the internal clipboard type; prior block must not be pasted again.
                action(pages, "control C"); action(pages, "control V");
                assertEquals(3, model.getCurrentScene().getMontageDocument().pages.size());
            } finally { editor.dispose(); }
        });
    }
    @Test void zoomScrollAndFitKeepDocumentCoordinatesAndPointerEditingAccurate(@TempDir Path dir) throws Exception {
        Assumptions.assumeFalse(GraphicsEnvironment.isHeadless());
        SwingUtilities.invokeAndWait(() -> {
            AppModel model = MontageDocumentTest.fixture(dir);
            MontageDocument doc = new MontageDocument(); Page page = new Page(); Block block = new Block();
            page.blocks.add(block); doc.pages.add(page); model.setMontageDocument(doc);
            MontageEditorDialog editor = new MontageEditorDialog(null, model, settings(dir));
            try {
                assertTrue(editor.isResizable()); assertFalse(editor.isUndecorated());
                assertNull(find(editor, "montage.maximize"));
                assertNotNull(editor.getRootPane().getInputMap(JComponent.WHEN_IN_FOCUSED_WINDOW).get(KeyStroke.getKeyStroke("F11")));
                JScrollPane scroll = (JScrollPane) find(editor, "montage.sheetScroll");
                scroll.setSize(800, 600); scroll.doLayout();
                JComponent canvas = find(editor, "montage.canvas");
                JSpinner zoom = (JSpinner) find(editor, "montage.zoom"); zoom.setValue(200);
                double scale = 2 * 96d / 25.4;
                assertEquals((int) Math.ceil(420 * scale) + 40, canvas.getPreferredSize().width);
                assertFalse(((Scrollable) canvas).getScrollableTracksViewportWidth());
                assertEquals(15, model.getCurrentScene().getMontageDocument().pages.get(0).blocks.get(0).x);
                int x = 20 + (int) (25 * scale), y = 20 + (int) (40 * scale), dx = (int) Math.round(10 * scale);
                long now = System.currentTimeMillis();
                canvas.dispatchEvent(new MouseEvent(canvas, MouseEvent.MOUSE_PRESSED, now, 0, x, y, 1, false, MouseEvent.BUTTON1));
                canvas.dispatchEvent(new MouseEvent(canvas, MouseEvent.MOUSE_DRAGGED, now + 1, MouseEvent.BUTTON1_DOWN_MASK, x + dx, y, 0, false, MouseEvent.BUTTON1));
                canvas.dispatchEvent(new MouseEvent(canvas, MouseEvent.MOUSE_RELEASED, now + 2, 0, x + dx, y, 1, false, MouseEvent.BUTTON1));
                assertEquals(25, model.getCurrentScene().getMontageDocument().pages.get(0).blocks.get(0).x, .1);
                int oldWidth = canvas.getPreferredSize().width;
                scroll.dispatchEvent(new MouseWheelEvent(scroll, MouseEvent.MOUSE_WHEEL, now + 3,
                        InputEvent.CTRL_DOWN_MASK, 300, 250, 0, false, MouseWheelEvent.WHEEL_UNIT_SCROLL, 3, -1));
                assertTrue(canvas.getPreferredSize().width > oldWidth);
                Point position = scroll.getViewport().getViewPosition();
                scroll.dispatchEvent(new MouseWheelEvent(scroll, MouseEvent.MOUSE_WHEEL, now + 4,
                        0, 300, 250, 0, false, MouseWheelEvent.WHEEL_UNIT_SCROLL, 3, 1));
                assertTrue(scroll.getViewport().getViewPosition().y > position.y);
                ((JButton) find(editor, "montage.fitPage")).doClick();
                assertTrue(canvas.getPreferredSize().width <= scroll.getViewport().getWidth() + 1);
                assertTrue(canvas.getPreferredSize().height <= scroll.getViewport().getHeight() + 1);
                model.undo(); assertEquals(15, model.getCurrentScene().getMontageDocument().pages.get(0).blocks.get(0).x);
            } finally { editor.dispose(); }
        });
    }
    @Test void titleBlockCanOccupyMarginsAndReplacesTheOrdinaryPageFooter(@TempDir Path dir) throws Exception {
        MontageDocument doc = new MontageDocument(); Page page = new Page(); page.paper = Paper.A4; page.landscape = false; doc.pages.add(page);
        Block stamp = new Block(); stamp.kind = Kind.STAMP; stamp.width = 185; stamp.height = 45; stamp.fontSize = 9;
        stamp.text = "Проект=Штамп у края"; stamp.placeAtBottomRight(page); page.blocks.add(stamp);
        assertEquals(20, stamp.x); assertEquals(247, stamp.y);
        // Moving through the usual 10/24/12 mm content margins must not snap the stamp back.
        stamp.x = 2; stamp.y = 250; stamp.constrain(page);
        assertEquals(2, stamp.x); assertEquals(250, stamp.y);
        Block ordinary = stamp.copy(); ordinary.kind = Kind.TEXT; ordinary.constrain(page);
        assertEquals(10, ordinary.x); assertEquals(240, ordinary.y);
        stamp.placeAtBottomRight(page); page.resize(Paper.A3, true);
        assertEquals(5, page.widthMm() - stamp.x - stamp.width); assertEquals(5, page.heightMm() - stamp.y - stamp.height);
        var pdfFile = dir.resolve("stamp-margin.pdf"); MontagePdfWriter.write(doc, pdfFile, b -> null);
        try (var pdf = org.apache.pdfbox.Loader.loadPDF(pdfFile.toFile())) {
            String text = new org.apache.pdfbox.text.PDFTextStripper().getText(pdf);
            assertTrue(text.contains("Лист 1")); assertTrue(text.contains("Штамп у края"));
            assertFalse(text.contains("·"), "No duplicate page number underneath the title block");
        }
        var preview = MontagePdfWriter.preview(page, 1, 1, b -> null);
        assertTrue(preview.problems().isEmpty());
    }
    private static void action(JComponent component, String key) {
        Object name = component.getInputMap(JComponent.WHEN_FOCUSED).get(KeyStroke.getKeyStroke(key)); assertNotNull(name);
        component.getActionMap().get(name).actionPerformed(new ActionEvent(component, 0, key));
    }
    private static JComponent find(Container parent, String name) {
        for (Component child : parent.getComponents()) {
            if (child instanceof JComponent c && name.equals(c.getName())) return c;
            if (child instanceof Container container) { JComponent found = find(container, name); if (found != null) return found; }
        }
        return null;
    }
}
