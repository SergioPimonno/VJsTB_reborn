package com.vjstb.ledscheme.ui;

import com.vjstb.ledscheme.i18n.UiText;
import com.vjstb.ledscheme.model.*;
import com.vjstb.ledscheme.service.*;
import com.vjstb.ledscheme.settings.SettingsManager;
import java.awt.*;
import java.awt.image.BufferedImage;
import java.nio.file.*;
import java.util.List;
import javax.imageio.ImageIO;
import javax.swing.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import static org.junit.jupiter.api.Assertions.*;

class SignalPortLegendPanelTest {
    @TempDir Path dir;

    @ParameterizedTest @ValueSource(strings = {"ru", "en"})
    void opticalBlockIsReviewedInDraftAndSavedWithOneUndo(String language) throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            String previousLanguage = UiText.locale().getLanguage();
            UiText.initialize(language);
            try {
                var x = new SignalOpticalBlockFixture(dir, 16); var f = x.f;
                x.addMain(2, 1); x.addMain(8, 2);
                int depth = f.model.undoDepth();
                var panel = new SignalPortLegendPanel(f.model, f.sheet);
                assertFalse(panel.opticalBlock.isEnabled());
                panel.tabs.setSelectedIndex(panel.tabs.indexOfTab(UiText.get("portLegend","byPort")));
                panel.converters.doClick(); panel.table.setRowSelectionInterval(0, 0);
                assertTrue(panel.opticalBlock.isEnabled());
                panel.table.setValueAt(panel.choices(0).stream().filter(o -> o.port() == 1).findFirst().orElseThrow(), 0, 2);
                var block = panel.prepareOpticalBlock();
                assertEquals(3, block.assigned());
                assertTrue(block.from().endsWith("P1–8")); assertTrue(block.to().endsWith("P1–8"));
                assertEquals("Controller 1 P1-2,8", f.row().main(), "Cancel of confirmation or dialog leaves the scene alone");
                panel.acceptOpticalBlock(block);
                assertEquals(depth, f.model.undoDepth());
                panel.setSize(1000, 450); layout(panel);
                assertTrue(panel.opticalBlock.getWidth() >= panel.opticalBlock.getPreferredSize().width);
                var image = new BufferedImage(1000, 450, BufferedImage.TYPE_INT_RGB);
                var g = image.createGraphics(); panel.printAll(g); g.dispose(); save("optical-block-" + language + ".png", image);
                panel.apply();
                assertEquals("Converter A P1-2,8", f.row().main());
                assertEquals("—", f.row().backup());
                assertEquals(depth + 1, f.model.undoDepth());
                save("optical-block-export-" + language + ".png",
                        SchemeRenderer.renderPortLegendImage(f.scene.getName(), List.of(f.row()), 1));
                f.model.undo(); assertEquals("Controller 1 P1-2,8", f.row().main());
            } finally { UiText.initialize(previousLanguage); }
        });
    }

    @Test void draftCancelApplyAndActualComboEditAreIndependentAndUndoable() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            var f = new SignalPortLegendFixture(dir, false);
            int depth = f.model.undoDepth();
            var cancelled = new SignalPortLegendPanel(f.model, f.sheet);
            cancelled.converters.doClick();
            cancelled.table.setValueAt(cancelled.choices(0).get(6), 0, 2);
            assertEquals("Controller 1 P1", f.row().main());
            assertEquals(depth, f.model.undoDepth(), "draft and Cancel never mutate scene/history");
            var panel = new SignalPortLegendPanel(f.model, f.sheet);
            panel.converters.doClick();
            assertTrue(panel.table.editCellAt(0, 2));
            var combo = (JComboBox<?>) panel.table.getEditorComponent();
            combo.setSelectedItem(panel.choices(0).get(6));
            panel.apply();
            assertEquals("CVT4K 1 P7", f.row().main());
            assertEquals("Controller 1 P5", f.row().backup());
            assertEquals(depth + 1, f.model.undoDepth());
            f.model.undo(); assertEquals("Controller 1 P1", f.row().main());
        });
    }

    @Test void conflictingAssignmentsStayInDraftAndMissingConnectionStaysVisible() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            var f = new SignalPortLegendFixture(dir, false);
            var panel = new SignalPortLegendPanel(f.model, f.sheet);
            panel.converters.doClick();
            panel.table.setValueAt(panel.choices(0).get(0), 0, 2);
            panel.table.setValueAt(panel.choices(1).get(0), 1, 2);
            assertThrows(IllegalArgumentException.class, panel::apply);
            assertEquals("Controller 1 P1", f.row().main());
            panel.table.setValueAt(UiText.get("portLegend", "direct"), 1, 2); panel.apply();
            f.scene.getSchemaEdges().clear();
            var broken = new SignalPortLegendPanel(f.model, f.sheet);
            assertEquals(UiText.get("portLegend", "unavailable"), broken.table.getValueAt(0, 2));
            assertTrue(broken.choices(0).isEmpty());
            assertThrows(IllegalArgumentException.class, broken::apply);
            broken.converters.doClick(); broken.apply();
            assertEquals("Controller 1 P1", f.row().main());
        });
    }

    @Test void nodeUsesItsOwnSheetEvenWhenAnotherSheetIsSelected() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            var f = new SignalPortLegendFixture(dir, false);
            f.model.setSignalPortLegend(f.sheet, true, List.of(f.mapping(false, f.first, 7), f.mapping(true, f.second, 2)));
            SchemaNode legend = f.model.addSignalPortLegendNode(0, 0);
            var other = f.model.addSchemaSheet(SchemaMode.SIGNAL, "Controller diagram");
            var settings = new SettingsManager(new com.vjstb.ledscheme.settings.SettingsStore(dir.resolve("settings.json").toFile()));
            var canvas = new SchemaCanvasPanel(f.model, SchemaMode.SIGNAL, settings);
            var offscreen = nodeImage(canvas, legend);
            f.model.selectSchemaSheet(f.sheet);
            var active = nodeImage(canvas, legend);
            assertArrayEquals(pixels(offscreen), pixels(active), "export of an inactive sheet uses its mapping");
            f.model.setSignalPortLegend(f.sheet, false, f.sheet.getSignalPortMappings());
            var controllers = nodeImage(canvas, legend);
            assertFalse(java.util.Arrays.equals(pixels(active), pixels(controllers)));
            save("node-converters.png", active); save("node-controllers.png", controllers);
        });
    }

    @ParameterizedTest @ValueSource(strings = {"ru", "en"})
    void localizedPanelAndExportRetainExactConverterPortAndError(String language) throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            String previousLanguage = UiText.locale().getLanguage();
            UiText.initialize(language);
            try {
                var f = new SignalPortLegendFixture(dir, true);
                f.model.setSignalPortLegend(f.sheet, true, List.of(f.mapping(false, f.first, 7), f.mapping(true, f.second, 2)));
                var panel = new SignalPortLegendPanel(f.model, f.sheet);
                panel.setSize(1000, 450); layout(panel);
                var image = new BufferedImage(1000, 450, BufferedImage.TYPE_INT_RGB);
                var g = image.createGraphics(); panel.printAll(g); g.dispose(); save("settings-" + language + ".png", image);
                assertTrue(panel.table.getValueAt(0, 2).toString().contains("CVT4K 1"));
                assertFalse(panel.table.getValueAt(0, 2).toString().contains("{0}"));
                for (double dpi : new double[]{1, 1.5, 2}) {
                    var rows = f.model.signalPortLegendRows(f.scene);
                    assertEquals("CVT4K 1 P7", rows.get(0).main());
                    var rendered = SchemeRenderer.renderPortLegendImage(f.scene.getName(), rows, dpi);
                    assertTrue(rendered.getWidth() > 0 && rendered.getHeight() > 0);
                    if (dpi == 1) save("export-" + language + ".png", rendered);
                }
                f.scene.getSchemaEdges().clear();
                var rows = f.model.signalPortLegendRows(f.scene);
                assertTrue(rows.get(0).main().contains(UiText.get("portLegend", "unavailable")));
                save("unavailable-" + language + ".png", SchemeRenderer.renderPortLegendImage(f.scene.getName(), rows, 1));
            } finally { UiText.initialize(previousLanguage); }
        });
    }

    @ParameterizedTest @ValueSource(booleans = {false, true})
    void screenEndpointFiltersRealComboAndStaleMappingsCannotOverrideEitherRole(boolean directMain) throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            var f = new SignalPortLegendFixture(dir, false);
            f.distinctEndpoints();
            var main = f.mapping(false, f.first, 7);
            var backup = f.mapping(true, f.second, 2);
            f.model.setSignalPortLegend(f.sheet, true, List.of(main, backup));
            f.connectEndpoint(!directMain, f.controllerNode, null, false);
            var converted = directMain ? backup : main;
            f.connectEndpoint(directMain, directMain ? f.second : f.first, converted.converterPortGroupId(), true);
            int directRow = directMain ? 0 : 1;
            int convertedRow = 1 - directRow;
            var panel = new SignalPortLegendPanel(f.model, f.sheet);
            assertTrue(panel.choices(directRow).isEmpty());
            assertEquals(8, panel.choices(convertedRow).size());
            assertTrue(panel.choices(convertedRow).stream().allMatch(o -> o.nodeId().equals(converted.converterNodeId())));
            assertEquals(UiText.get("portLegend", "unavailable"), panel.table.getValueAt(directRow, 2));
            int depth = f.model.undoDepth();
            assertThrows(IllegalArgumentException.class, panel::apply);
            assertEquals(depth, f.model.undoDepth());
            assertTrue(panel.table.editCellAt(directRow, 2));
            var combo = (JComboBox<?>) panel.table.getEditorComponent();
            assertEquals(2, combo.getItemCount(), "only controller and the preserved unavailable value; no CVT");
            combo.setSelectedItem(UiText.get("portLegend", "direct"));
            panel.apply();
            assertEquals(depth + 1, f.model.undoDepth());
            assertEquals(directMain ? "Controller 1 P1" : "CVT4K 1 P7", f.row().main());
            assertEquals(directMain ? "CVT4K 2 P2" : "Controller 1 P5", f.row().backup());
            SchemaNode legend = f.model.addSignalPortLegendNode(0, 0);
            var settings = new SettingsManager(new com.vjstb.ledscheme.settings.SettingsStore(dir.resolve("settings.json").toFile()));
            var canvas = new SchemaCanvasPanel(f.model, SchemaMode.SIGNAL, settings);
            var correctNode = nodeImage(canvas, legend);
            var correctExport = SchemeRenderer.renderPortLegendImage(f.scene.getName(), List.of(f.row()), 1);
            save("mixed-" + directMain + "-node.png", correctNode);
            save("mixed-" + directMain + "-export.png", correctExport);
            // Existing shared render paths must also reject a stale/imported manual declaration.
            f.sheet.setSignalPortMappings(List.of(main, backup));
            var stale = f.row();
            assertFalse((directMain ? stale.main() : stale.backup()).contains("CVT"));
            assertTrue((directMain ? stale.main() : stale.backup()).contains(UiText.get("portLegend", "unavailable")));
            assertEquals(directMain ? "CVT4K 2 P2" : "CVT4K 1 P7", directMain ? stale.backup() : stale.main());
            assertFalse(java.util.Arrays.equals(pixels(correctNode), pixels(nodeImage(canvas, legend))));
            save("mixed-" + directMain + "-unavailable.png",
                    SchemeRenderer.renderPortLegendImage(f.scene.getName(), List.of(stale), 1));
        });
    }

    private static void layout(Container c) { c.doLayout(); for (Component child : c.getComponents()) if (child instanceof Container nested) layout(nested); }
    private static BufferedImage nodeImage(SchemaCanvasPanel canvas, SchemaNode legend) {
        BufferedImage image = new BufferedImage(900, 200, BufferedImage.TYPE_INT_RGB);
        var g = image.createGraphics(); g.setColor(Color.WHITE); g.fillRect(0, 0, 900, 200);
        g.setColor(Color.BLACK); g.setFont(new Font(Font.SANS_SERIF, Font.PLAIN, 14));
        canvas.drawPortLegendContent(g, legend, 900, 200); g.dispose(); return image;
    }
    private static int[] pixels(BufferedImage image) { return image.getRGB(0, 0, image.getWidth(), image.getHeight(), null, 0, image.getWidth()); }
    private static void save(String name, BufferedImage image) {
        String path = System.getProperty("ave31.artifacts"); if (path == null) return;
        try { Path directory = Path.of(path); Files.createDirectories(directory); ImageIO.write(image, "png", directory.resolve(name).toFile()); }
        catch (Exception ex) { throw new AssertionError(ex); }
    }
}
