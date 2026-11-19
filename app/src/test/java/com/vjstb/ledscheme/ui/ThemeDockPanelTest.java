package com.vjstb.ledscheme.ui;

import static org.junit.jupiter.api.Assertions.*;
import static org.junit.jupiter.api.Assumptions.assumeFalse;

import com.vjstb.ledscheme.theme.VisualTheme.PanelOption;
import java.awt.BorderLayout;
import java.awt.Component;
import java.awt.Container;
import java.awt.Dimension;
import java.awt.GraphicsEnvironment;
import javax.swing.*;
import org.junit.jupiter.api.Test;

/** A folded dock frees layout space; a sliding dock overlays the center and keeps its original editor. */
class ThemeDockPanelTest {
    private static JButton button(Container c, String title) {
        for (Component child : c.getComponents()) {
            if (child instanceof JButton b && b.getToolTipText() != null && b.getToolTipText().endsWith(title)) return b;
            if (child instanceof Container nested) {
                JButton b = button(nested, title);
                if (b != null) return b;
            }
        }
        return null;
    }

    @Test
    void hideIsAnExplicitCommandAndPanelsRestoresTheSameEditor() throws Exception {
        assumeFalse(GraphicsEnvironment.isHeadless());
        SwingUtilities.invokeAndWait(() -> {
            JFrame frame = new JFrame();
            try {
                JButton panels = new JButton("Panels");
                ThemeDockPanel host = new ThemeDockPanel(new JPanel(), panels);
                JTextField editor = new JTextField("selection");
                host.addDock("tree", "Tree", editor, BorderLayout.WEST, new PanelOption(false, true, false, "open"));
                frame.add(panels, BorderLayout.NORTH);
                frame.add(host);
                frame.setSize(520, 320);
                frame.setVisible(true);
                button(host, "Tree").doClick(0);
                chooseOnlyMenuItem(com.vjstb.ledscheme.i18n.UiText.get("themeDock", "hide"));
                assertFalse(editor.isShowing());
                assertTrue(panels.isShowing());
                panels.doClick(0);
                chooseOnlyMenuItem("Tree");
                assertTrue(editor.isShowing());
                assertEquals("selection", editor.getText());
            } finally { frame.dispose(); }
        });
    }

    private static void chooseOnlyMenuItem(String expected) {
        var menuPath = MenuSelectionManager.defaultManager().getSelectedPath();
        JPopupMenu menu = (JPopupMenu) menuPath[menuPath.length - 1];
        assertEquals(1, menu.getComponentCount());
        JMenuItem item = (JMenuItem) menu.getComponent(0);
        assertEquals(expected, item.getText());
        MenuSelectionManager.defaultManager().clearSelectedPath();
        item.doClick(0);
    }

    @Test
    void slideOverlaysWithoutResizingAndFoldExpandsInPlace() throws Exception {
        assumeFalse(GraphicsEnvironment.isHeadless());
        SwingUtilities.invokeAndWait(() -> {
            JFrame frame = new JFrame();
            try {
                var center = new JPanel();
                var panels = new JButton("Panels");
                var host = new ThemeDockPanel(center, panels);
                var editor = new JTextField("retained");
                var details = new JPanel();
                editor.setPreferredSize(new Dimension(220, 36));
                details.setPreferredSize(new Dimension(160, 120));
                host.addDock("timeline", "Timeline", editor, BorderLayout.SOUTH, new PanelOption(true, true, true, "slide"));
                host.addDock("issues", "Issues", details, BorderLayout.SOUTH, new PanelOption(true, false, false, "fold"));
                frame.add(panels, BorderLayout.NORTH);
                frame.add(host);
                frame.setSize(720, 460);
                frame.setVisible(true);
                int height = center.getHeight();
                assertFalse(editor.isShowing());
                button(host, "Timeline").doClick(0);
                frame.validate();
                assertTrue(editor.isShowing());
                assertEquals(height, center.getHeight());
                host.setDockAvailable("timeline", false);
                assertFalse(editor.isShowing());
                assertNull(button(host, "Timeline"));
                button(host, "Issues").doClick(0);
                frame.validate();
                assertTrue(details.isShowing());
                assertTrue(center.getHeight() < height);
                host.setDockAvailable("issues", false);
                assertFalse(panels.isVisible());
                host.setDockAvailable("timeline", true);
                assertTrue(panels.isVisible());
                assertFalse(editor.isShowing());
                button(host, "Timeline").doClick(0);
                assertEquals("retained", editor.getText());
                assertTrue(editor.isShowing());
            } finally { frame.dispose(); }
        });
    }
}
