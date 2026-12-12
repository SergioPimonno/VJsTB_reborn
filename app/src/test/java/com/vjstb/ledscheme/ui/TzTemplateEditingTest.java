package com.vjstb.ledscheme.ui;

import com.vjstb.ledscheme.model.TzTemplate;
import com.vjstb.ledscheme.service.AppModel;
import com.vjstb.ledscheme.service.tz.TzTemplateStore;
import com.vjstb.ledscheme.store.WorkspaceStore;
import java.awt.Component;
import java.awt.Container;
import java.awt.GraphicsEnvironment;
import java.awt.event.MouseEvent;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import javax.swing.*;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import static org.junit.jupiter.api.Assertions.*;

/** Saving DXV and then selecting HAP used to erase HAP's variables through nested Swing loading events. */
class TzTemplateEditingTest {
    @Test
    void logoMovesWithRealUpDownButtonsAndUndoRestoresItsPosition(@TempDir Path dir) throws Exception {
        withEditor(dir, d -> {
            var navigation = all(d).stream().filter(TzNavigation.class::isInstance).map(TzNavigation.class::cast).findFirst().orElseThrow();
            navigation.select("logo", "logo");
            click(button(d, "Вниз"));
            TzTemplate template = (TzTemplate) templates(d).getSelectedItem();
            assertEquals(1, template.getLogoIndex()); assertEquals("logo", navigation.selected().key());
            click(button(d, "Вниз")); assertEquals(2, template.getLogoIndex());
            click(button(d, "Вверх")); assertEquals(1, template.getLogoIndex());
            d.getRootPane().getActionMap().get("tzUndo").actionPerformed(new java.awt.event.ActionEvent(d, 0, "undo"));
            template = (TzTemplate) templates(d).getSelectedItem(); assertEquals(2, template.getLogoIndex());
            click(button(d, "Сохранить шаблоны"));
            assertEquals(2, new TzTemplateStore(dir.resolve("tz-templates.json").toFile()).load().get(0).getLogoIndex());
        });
    }

    @Test
    void everyTopLevelBlockHasRowPlacementIncludingLogo(@TempDir Path dir) throws Exception {
        withEditor(dir, d -> {
            var navigation = all(d).stream().filter(TzNavigation.class::isInstance).map(TzNavigation.class::cast).findFirst().orElseThrow();
            var beside = all(d).stream().filter(c -> "tz.layout.beside".equals(c.getName())).map(JCheckBox.class::cast).findFirst().orElseThrow();
            navigation.select("logo", "logo"); assertTrue(beside.isVisible()); beside.doClick();
            assertTrue(((TzTemplate) templates(d).getSelectedItem()).getLogoLayout().isBesidePrevious());
            var template = (TzTemplate) templates(d).getSelectedItem();
            for (var block : template.getBlocks()) {
                navigation.select(block.getId(), ""); assertTrue(beside.isVisible());
                if (!beside.isSelected()) beside.doClick();
                assertTrue(block.getLayout().isBesidePrevious());
            }
        });
    }
    @Test
    void switchingAndSavingTemplatesKeepsTheirIndependentValues(@TempDir Path dir) throws Exception {
        withEditor(dir, d -> {
            JComboBox<TzTemplate> combo = templates(d);
            Map<String, String> hap = Map.copyOf(combo.getItemAt(0).getVariables());
            Map<String, String> dxv = Map.copyOf(combo.getItemAt(1).getVariables());
            combo.setSelectedIndex(1);
            assertEquals(dxv, combo.getItemAt(1).getVariables(), "Switching must only display DXV");
            click(button(d, "Сохранить шаблоны"));
            combo.setSelectedIndex(0);
            assertEquals(hap, combo.getItemAt(0).getVariables(), "Returning to HAP must retain its variables");
            click(button(d, "Сохранить шаблоны"));
            var stored = new TzTemplateStore(dir.resolve("tz-templates.json").toFile()).load();
            assertEquals(hap, stored.get(0).getVariables());
            assertEquals(dxv, stored.get(1).getVariables());
            assertEquals("Hap font", stored.get(0).getFontName());
            assertEquals("DXV font", stored.get(1).getFontName());
            assertEquals("hap.png", stored.get(0).getLogoPath());
            assertEquals("dxv.png", stored.get(1).getLogoPath());
        });
    }

    @Test
    void saveCommitsTheCellStillBeingEdited(@TempDir Path dir) throws Exception {
        withEditor(dir, d -> {
            JTable table = all(d).stream().filter(JTable.class::isInstance).map(JTable.class::cast).findFirst().orElseThrow();
            assertTrue(table.editCellAt(0, 1));
            ((JTextField) table.getEditorComponent()).setText("HAP Q Alpha");
            click(button(d, "Сохранить шаблоны"));
            assertEquals("HAP Q Alpha", new TzTemplateStore(dir.resolve("tz-templates.json").toFile())
                    .load().get(0).getVariables().get("codec"));
            assertFalse(table.isEditing());
        });
    }

    @Test
    void switchingCommitsAnActiveCellToThePreviousTemplate(@TempDir Path dir) throws Exception {
        withEditor(dir, d -> {
            JComboBox<TzTemplate> combo = templates(d);
            Map<String, String> dxv = Map.copyOf(combo.getItemAt(1).getVariables());
            JTable table = all(d).stream().filter(JTable.class::isInstance).map(JTable.class::cast).findFirst().orElseThrow();
            assertTrue(table.editCellAt(0, 1));
            ((JTextField) table.getEditorComponent()).setText("HAP edited before switching");
            combo.setSelectedIndex(1);
            assertEquals("HAP edited before switching", combo.getItemAt(0).getVariables().get("codec"));
            assertEquals(dxv, combo.getItemAt(1).getVariables(), "Old cell must not be written into DXV");
            click(button(d, "Сохранить шаблоны"));
        });
    }

    @Test
    void copyingIncludesPendingCellAndKeepsVariablesIndependent(@TempDir Path dir) throws Exception {
        withEditor(dir, d -> {
            JComboBox<TzTemplate> combo = templates(d);
            JTable table = all(d).stream().filter(JTable.class::isInstance).map(JTable.class::cast).findFirst().orElseThrow();
            assertTrue(table.editCellAt(0, 1));
            ((JTextField) table.getEditorComponent()).setText("HAP final edit");
            click(button(d, "Копия"));
            assertEquals(3, combo.getItemCount());
            TzTemplate copy = (TzTemplate) combo.getSelectedItem();
            assertEquals("HAP final edit", copy.getVariables().get("codec"));
            table.setValueAt("Copy only", 0, 1);
            assertEquals("HAP final edit", combo.getItemAt(0).getVariables().get("codec"));
            assertEquals("Copy only", copy.getVariables().get("codec"));
            click(button(d, "Сохранить шаблоны"));
        });
    }

    @Test
    void logoPickerAcceptsAnImagePathAndCancelKeepsIt(@TempDir Path dir) throws Exception {
        Path logo = dir.resolve("Логотипы с пробелами/лого.png");
        java.nio.file.Files.createDirectories(logo.getParent());
        javax.imageio.ImageIO.write(new java.awt.image.BufferedImage(40, 20, java.awt.image.BufferedImage.TYPE_INT_ARGB), "png", logo.toFile());
        List<String> previousPaths = new ArrayList<>();
        TzEditorDialog.LogoFilePicker picker = (owner, previous) -> {
            assertInstanceOf(TzEditorDialog.class, owner);
            previousPaths.add(previous);
            return previousPaths.size() == 1 ? logo.toFile() : null;
        };
        withEditor(dir, picker, d -> {
            JButton pick = all(d).stream().filter(c -> "tz.chooseLogo".equals(c.getName())).map(JButton.class::cast).findFirst().orElseThrow();
            click(pick);
            JTextField field = all(d).stream().filter(c -> "tz.logoPath".equals(c.getName())).map(JTextField.class::cast).findFirst().orElseThrow();
            assertEquals(logo.toFile().getAbsolutePath(), field.getText());
            click(pick);
            assertEquals(logo.toFile().getAbsolutePath(), field.getText());
            assertEquals(List.of("hap.png", logo.toFile().getAbsolutePath()), previousPaths);
            click(button(d, "Сохранить шаблоны"));
            assertEquals(logo.toFile().getAbsolutePath(), new TzTemplateStore(dir.resolve("tz-templates.json").toFile()).load().get(0).getLogoPath());
        });
    }

    private interface EditorCheck { void run(TzEditorDialog dialog) throws Exception; }
    private static void withEditor(Path dir, EditorCheck check) throws Exception {
        withEditor(dir, TzEditorDialog::showLogoFilePicker, check);
    }
    private static void withEditor(Path dir, TzEditorDialog.LogoFilePicker picker, EditorCheck check) throws Exception {
        Assumptions.assumeFalse(GraphicsEnvironment.isHeadless());
        String oldData = System.getProperty("ave.data");
        System.setProperty("ave.data", dir.toString());
        TzTemplate hap = TzTemplate.defaultTemplate();
        hap.setName("HAP"); hap.setFontName("Hap font"); hap.setLogoPath("hap.png");
        // Keep the first edited row deterministic.
        hap.getVariables().clear(); hap.getVariables().put("codec", "HAP"); hap.getVariables().put("container", "MOV");
        TzTemplate dxv = hap.copy(); dxv.setName("DXV"); dxv.setFontName("DXV font"); dxv.setLogoPath("dxv.png");
        dxv.getVariables().put("codec", "DXV 3");
        new TzTemplateStore(dir.resolve("tz-templates.json").toFile()).save(List.of(hap, dxv));
        try {
            SwingUtilities.invokeAndWait(() -> {
                TzEditorDialog d = new TzEditorDialog(null,
                        new AppModel(new WorkspaceStore(dir.resolve("workspace.json").toFile())), null, picker);
                try { check.run(d); }
                catch (Exception e) { throw new RuntimeException(e); }
                finally {
                    try {
                        var dirty = TzEditorDialog.class.getDeclaredField("dirty"); dirty.setAccessible(true); dirty.set(d, false);
                        JTable table = all(d).stream().filter(JTable.class::isInstance).map(JTable.class::cast).findFirst().orElseThrow();
                        if (table.isEditing()) table.getCellEditor().cancelCellEditing();
                    } catch (ReflectiveOperationException e) { throw new RuntimeException(e); }
                    d.dispose();
                }
            });
        } finally {
            if (oldData == null) System.clearProperty("ave.data"); else System.setProperty("ave.data", oldData);
        }
    }
    @SuppressWarnings("unchecked")
    private static JComboBox<TzTemplate> templates(Container root) {
        return (JComboBox<TzTemplate>) all(root).stream().filter(c -> c instanceof JComboBox<?> cb
                && cb.getItemCount() > 0 && cb.getItemAt(0) instanceof TzTemplate).findFirst().orElseThrow();
    }
    private static JButton button(Container root, String text) {
        return all(root).stream().filter(c -> c instanceof JButton b && text.equals(b.getText()))
                .map(JButton.class::cast).findFirst().orElseThrow();
    }
    private static List<Component> all(Container root) {
        List<Component> result = new ArrayList<>();
        for (Component c : root.getComponents()) { result.add(c); if (c instanceof Container child) result.addAll(all(child)); }
        return result;
    }
    private static void click(JButton b) {
        if (b.getWidth() == 0 || b.getHeight() == 0) b.setSize(b.getPreferredSize());
        long now = System.currentTimeMillis();
        b.dispatchEvent(new MouseEvent(b, MouseEvent.MOUSE_PRESSED, now, MouseEvent.BUTTON1_DOWN_MASK, 2, 2, 1, false, MouseEvent.BUTTON1));
        b.dispatchEvent(new MouseEvent(b, MouseEvent.MOUSE_RELEASED, now + 1, 0, 2, 2, 1, false, MouseEvent.BUTTON1));
    }
}
