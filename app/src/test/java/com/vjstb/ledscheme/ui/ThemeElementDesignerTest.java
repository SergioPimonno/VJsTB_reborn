package com.vjstb.ledscheme.ui;

import com.fasterxml.jackson.databind.node.JsonNodeFactory;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.vjstb.ledscheme.i18n.UiText;
import com.vjstb.ledscheme.theme.VisualTheme.ElementPlacement;
import java.awt.*;
import java.awt.event.MouseEvent;
import java.awt.image.BufferedImage;
import java.util.Arrays;
import java.util.Map;
import java.util.concurrent.FutureTask;
import java.util.stream.Stream;
import javax.swing.*;
import javax.swing.tree.DefaultMutableTreeNode;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;
import static org.junit.jupiter.api.Assumptions.assumeFalse;

/** Check composited pixels as well as JSON: a selection outline can move while its old pixels remain behind. */
class ThemeElementDesignerTest {
    private static final Color PAPER = new Color(224, 230, 233);
    private static final Color BASE = new Color(65, 72, 81);
    private static final Color INK = new Color(219, 48, 69);

    private static void edt(Runnable work) throws Exception {
        FutureTask<Void> task = new FutureTask<>(work, null);
        SwingUtilities.invokeAndWait(task);
        task.get();
    }

    private static Stream<Component> descendants(Component c) {
        return Stream.concat(Stream.of(c), c instanceof Container p
                ? Arrays.stream(p.getComponents()).flatMap(ThemeElementDesignerTest::descendants) : Stream.empty());
    }

    private static <T extends Component> T find(Component p, Class<T> type, String name) {
        return descendants(p).filter(type::isInstance).filter(c -> name == null || name.equals(c.getName()))
                .map(type::cast).findFirst().orElseThrow();
    }

    private static JPanel panel(String name, Color color, int x, int y, int w, int h) {
        JPanel p = new JPanel(null);
        p.setName(name);
        p.setToolTipText(name);
        p.setBackground(color);
        p.setBounds(x, y, w, h);
        return p;
    }

    private static final class WindowFixture implements AutoCloseable {
        final JFrame frame = new JFrame();
        final JPanel content = panel("window", PAPER, 0, 0, 400, 200);
        final JPanel parent = panel("Control group", BASE, 20, 20, 140, 80);
        final JPanel child = panel("Red control", INK, 10, 10, 40, 20);
        final ObjectNode draft = JsonNodeFactory.instance.objectNode();
        final String parentId, childId;

        WindowFixture() {
            content.add(parent);
            parent.add(child);
            frame.setUndecorated(true);
            frame.setAutoRequestFocus(false);
            frame.setContentPane(content);
            frame.setBounds(-3000, -2000, 400, 200);
            frame.getRootPane().putClientProperty("ave.theme.shell", "guide");
            frame.setVisible(true);
            parentId = id(parent);
            childId = id(child);
        }
        String id(JComponent c) {
            return ThemeElementCatalog.scan(frame).stream().filter(i -> i.component() == c).findFirst().orElseThrow().id();
        }
        ThemeElementDesigner designer() {
            var p = designerWithGrid();
            find(p, JCheckBox.class, "showGrid").doClick(0);
            find(p, JCheckBox.class, "snap").doClick(0);
            return p;
        }
        ThemeElementDesigner designerWithGrid() {
            var p = new ThemeElementDesigner(draft, frame);
            canvas(p).setSize(420, 220); // Ten-pixel margin, source and preview at 1:1.
            return p;
        }
        public void close() {
            ThemeElementRuntime.install(frame, Map.of());
            frame.dispose();
        }
    }

    private static JPanel canvas(Component p) { return find(p, JPanel.class, "elementCanvas"); }
    private static void command(Component p, String name) { find(p, JButton.class, name).doClick(0); }

    private static String selected(Component p) {
        return (String) ((DefaultMutableTreeNode) find(p, JTree.class, null).getLastSelectedPathComponent()).getUserObject();
    }

    private static void choose(Component p, String name) {
        find(p, JTextField.class, "layerSearch").setText(name);
    }

    private static int pixel(Component p, int x, int y) {
        JPanel canvas = canvas(p);
        BufferedImage image = new BufferedImage(canvas.getWidth(), canvas.getHeight(), BufferedImage.TYPE_INT_RGB);
        Graphics g = image.getGraphics();
        try { canvas.paint(g); } finally { g.dispose(); }
        return image.getRGB(x + 10, y + 10);
    }

    private static void mouse(Component p, int event, int x, int y) {
        mouse(p, event, x, y, 0);
    }

    private static void mouse(Component p, int event, int x, int y, int modifiers) {
        boolean released = event == MouseEvent.MOUSE_RELEASED, dragged = event == MouseEvent.MOUSE_DRAGGED;
        canvas(p).dispatchEvent(new MouseEvent(canvas(p), event, System.currentTimeMillis(),
                modifiers | (released ? 0 : MouseEvent.BUTTON1_DOWN_MASK), x + 10, y + 10, 1, false, dragged ? 0 : 1));
    }

    @Test void movingAButtonIntoAnotherPanelKeepsItAttachedAfterNudging() throws Exception {
        assumeFalse(GraphicsEnvironment.isHeadless());
        edt(()->{
            try(var f=new WindowFixture()){
                JButton button=new JButton("Pick");
                button.setName("pick"); button.setBounds(78,38,55,25);
                f.parent.add(button);
                JPanel other=panel("Target panel",BASE,220,25,150,130);
                f.content.add(other);
                var designer=f.designer();
                String id=f.id(button),panel=f.id(other);
                mouse(designer,MouseEvent.MOUSE_PRESSED,115,72);
                mouse(designer,MouseEvent.MOUSE_RELEASED,267,73);
                var record=f.draft.path("elements").path(id);
                assertEquals(panel,record.path("anchor").path("panel").asText());
                var action=canvas(designer).getActionMap().get(canvas(designer).getInputMap().get(KeyStroke.getKeyStroke("RIGHT")));
                action.actionPerformed(null);
                assertEquals(panel,f.draft.path("elements").path(id).path("anchor").path("panel").asText());
                assertTrue(f.draft.path("elements").path(id).path("anchor").path("x").asInt()>record.path("anchor").path("x").asInt());
            }
        });
    }

    @Test void gridAndSnapCanBeUsedIndependentlyAndAltAllowsFreePlacement() throws Exception {
        assumeFalse(GraphicsEnvironment.isHeadless());
        edt(() -> {
            try (var f = new WindowFixture()) {
                var p = f.designerWithGrid();
                assertNotEquals(PAPER.getRGB(), pixel(p, 256, 135));
                find(p, JCheckBox.class, "showGrid").doClick(0);
                assertEquals(PAPER.getRGB(), pixel(p, 256, 135));
                find(p, JComboBox.class, "gridStep").setSelectedItem(16);
                mouse(p, MouseEvent.MOUSE_PRESSED, 45, 40);
                mouse(p, MouseEvent.MOUSE_RELEASED, 258, 137); // desired top left = 243,127
                var entry = f.draft.path("elements").path(f.childId);
                assertEquals(240 * 25, entry.path("x").intValue());
                assertEquals(128 * 50, entry.path("y").intValue());
                command(p, "undo");
                mouse(p, MouseEvent.MOUSE_PRESSED, 45, 40);
                mouse(p, MouseEvent.MOUSE_DRAGGED, 258, 137);
                mouse(p, MouseEvent.MOUSE_RELEASED, 258, 137, MouseEvent.ALT_DOWN_MASK);
                entry = f.draft.path("elements").path(f.childId);
                assertEquals(243 * 25, entry.path("x").intValue());
                assertEquals(127 * 50, entry.path("y").intValue());
            }
        });
    }

    @Test void visibleNeighborOffersAnEdgeDuringMoveAndAHandleDuringResize() throws Exception {
        assumeFalse(GraphicsEnvironment.isHeadless());
        edt(() -> {
            try (var f = new WindowFixture()) {
                f.content.add(panel("Guide control", INK, 257, 134, 27, 48));
                var p = f.designerWithGrid();
                find(p, JCheckBox.class, "showGrid").doClick(0);
                mouse(p, MouseEvent.MOUSE_PRESSED, 45, 40);
                mouse(p, MouseEvent.MOUSE_DRAGGED, 234, 145); // right edge 259 -> 257, top 135 -> 134
                assertNotEquals(PAPER.getRGB(), pixel(p, 257, 187));
                mouse(p, MouseEvent.MOUSE_RELEASED, 234, 145);
                assertEquals(PAPER.getRGB(), pixel(p, 257, 187));
                var entry = f.draft.path("elements").path(f.childId);
                assertEquals(217 * 25, entry.path("x").intValue());
                assertEquals(134 * 50, entry.path("y").intValue());
                mouse(p, MouseEvent.MOUSE_PRESSED, 257, 154);
                mouse(p, MouseEvent.MOUSE_RELEASED, 282, 181);
                entry = f.draft.path("elements").path(f.childId);
                assertEquals(217 * 25, entry.path("x").intValue());
                assertEquals(134 * 50, entry.path("y").intValue());
                assertEquals(67 * 25, entry.path("w").intValue());
                assertEquals(48 * 50, entry.path("h").intValue());
                command(p, "undo");
                assertEquals(40 * 25, f.draft.path("elements").path(f.childId).path("w").intValue());
            }
        });
    }

    @Test void draggingAndResizingMoveActualPixelsAndRecordOneEditPerGesture() throws Exception {
        assumeFalse(GraphicsEnvironment.isHeadless());
        edt(() -> {
            try (var f = new WindowFixture()) {
                var p = f.designer();
                assertEquals(INK.getRGB(), pixel(p, 45, 40));
                mouse(p, MouseEvent.MOUSE_PRESSED, 45, 40);
                mouse(p, MouseEvent.MOUSE_DRAGGED, 110, 70);
                mouse(p, MouseEvent.MOUSE_DRAGGED, 245, 110);
                assertEquals(f.childId, selected(p));
                assertEquals(INK.getRGB(), pixel(p, 245, 110));
                assertEquals(BASE.getRGB(), pixel(p, 45, 40));
                assertFalse(f.draft.has("elements"));
                assertEquals(new Rectangle(10, 10, 40, 20), f.child.getBounds());
                mouse(p, MouseEvent.MOUSE_RELEASED, 245, 110);
                var entry = f.draft.path("elements").path(f.childId);
                assertEquals(5750, entry.path("x").intValue());
                assertEquals(5000, entry.path("y").intValue());
                assertFalse(entry.path("hidden").booleanValue());
                command(p, "undo");
                assertFalse(f.draft.has("elements"));
                assertFalse(find(p, JButton.class, "undo").isEnabled());
                command(p, "redo");
                p = f.designer();
                assertEquals(INK.getRGB(), pixel(p, 245, 110));
                choose(p, "red control");
                mouse(p, MouseEvent.MOUSE_PRESSED, 270, 120);
                mouse(p, MouseEvent.MOUSE_DRAGGED, 280, 130);
                mouse(p, MouseEvent.MOUSE_RELEASED, 310, 140);
                assertEquals(2000, f.draft.path("elements").path(f.childId).path("w").intValue());
                assertEquals(2000, f.draft.path("elements").path(f.childId).path("h").intValue());
                assertEquals(INK.getRGB(), pixel(p, 300, 130));
                command(p, "undo");
                assertEquals(PAPER.getRGB(), pixel(p, 300, 130));
                command(p, "hide");
                assertEquals(PAPER.getRGB(), pixel(p, 245, 110));
                command(p, "hide");
                assertEquals(INK.getRGB(), pixel(p, 245, 110));
                command(p, "reset");
                assertEquals(INK.getRGB(), pixel(p, 45, 40));
                assertEquals(PAPER.getRGB(), pixel(p, 245, 110));
            }
        });
    }

    private static void key(JComponent target, String stroke) {
        Object name = target.getInputMap(JComponent.WHEN_FOCUSED).get(KeyStroke.getKeyStroke(stroke));
        Action action = target.getActionMap().get(name);
        assertNotNull(action, stroke);
        action.actionPerformed(new java.awt.event.ActionEvent(target, 0, stroke));
    }

    @Test void selectedTreeRowSupportsFineAndCoarseMovementAndResizing() throws Exception {
        assumeFalse(GraphicsEnvironment.isHeadless());
        edt(() -> {
            try (var f = new WindowFixture()) {
                var p = f.designerWithGrid();
                choose(p, "Red control");
                var tree = find(p, JTree.class, null);
                var search = find(p, JTextField.class, "layerSearch");
                assertNotEquals(tree.getInputMap().get(KeyStroke.getKeyStroke("LEFT")),
                        search.getInputMap().get(KeyStroke.getKeyStroke("LEFT")));
                key(tree, "RIGHT");
                find(p, JComboBox.class, "gridStep").setSelectedItem(16);
                key(tree, "ctrl DOWN");
                key(tree, "shift LEFT");
                key(canvas(p), "ctrl shift DOWN");
                var entry = f.draft.path("elements").path(f.childId);
                assertEquals(31 * 25, entry.path("x").intValue());
                assertEquals(46 * 50, entry.path("y").intValue());
                assertEquals(39 * 25, entry.path("w").intValue());
                assertEquals(36 * 50, entry.path("h").intValue());
                for (int i = 0; i < 4; i++) command(p, "undo");
                assertFalse(f.draft.has("elements"));
                assertEquals(f.childId, selected(p));
            }
        });
    }

    @Test void aCoveredParentCanBeDraggedFromTheTreeAndHidingItHidesItsMovedChild() throws Exception {
        assumeFalse(GraphicsEnvironment.isHeadless());
        edt(() -> {
            try (var f = new WindowFixture()) {
                f.child.setBounds(0, 0, 140, 80);
                var p = f.designer();
                choose(p, "CONTROL");
                assertEquals(f.parentId, selected(p));
                find(p, JTextField.class, "layerSearch").postActionEvent();
                assertEquals(f.childId, selected(p));
                find(p, JTextField.class, "layerSearch").postActionEvent();
                assertEquals(f.parentId, selected(p));
                mouse(p, MouseEvent.MOUSE_PRESSED, 60, 60);
                mouse(p, MouseEvent.MOUSE_RELEASED, 200, 140);
                assertTrue(f.draft.path("elements").has(f.parentId));
                assertFalse(f.draft.path("elements").has(f.childId));
                assertEquals(INK.getRGB(), pixel(p, 200, 140));
                assertEquals(PAPER.getRGB(), pixel(p, 60, 60));
                choose(p, "Red control");
                mouse(p, MouseEvent.MOUSE_PRESSED, 200, 140);
                mouse(p, MouseEvent.MOUSE_RELEASED, 270, 130);
                assertEquals(BASE.getRGB(), pixel(p, 200, 140));
                choose(p, "Control group");
                command(p, "hide");
                assertEquals(PAPER.getRGB(), pixel(p, 270, 130));
                command(p, "hide");
                assertEquals(INK.getRGB(), pixel(p, 270, 130));
            }
        });
    }

    @Test void refreshPreservesOtherStagesAndNeverPrintsARevealedPasswordField() throws Exception {
        assumeFalse(GraphicsEnvironment.isHeadless());
        edt(() -> {
            try (var f = new WindowFixture()) {
                JPasswordField password = new JPasswordField() {
                    @Override public void print(Graphics g) { fail("Password field was captured"); }
                    @Override public void printAll(Graphics g) { fail("Password field was captured"); }
                };
                password.setEchoChar((char) 0);
                password.setText("fixture");
                password.setBounds(1, 1, 80, 24);
                f.parent.add(password);
                var p = f.designer();
                choose(p, "Red control");
                command(p, "hide");
                ObjectNode saved = f.draft.deepCopy();
                f.parent.setVisible(false);
                command(p, "refresh");
                assertEquals(saved, f.draft);
                f.parent.setVisible(true);
                command(p, "refresh");
                choose(p, "Red control");
                assertEquals(f.childId, selected(p));
                command(p, "undo");
                assertFalse(f.draft.has("elements"));
            }
        });
    }

    @Test void wheelZoomKeepsThePointerOnTheLayerAndScrolledDragsUseWindowCoordinates() throws Exception {
        assumeFalse(GraphicsEnvironment.isHeadless());
        edt(() -> {
            try (var f = new WindowFixture()) {
                var p = f.designer();
                var canvas = canvas(p);
                JViewport view = (JViewport) canvas.getParent();
                JScrollPane scroll = (JScrollPane) view.getParent();
                scroll.setSize(420, 220);
                scroll.doLayout();
                view.doLayout();
                Point anchor = new Point(55, 50);
                scroll.dispatchEvent(new java.awt.event.MouseWheelEvent(scroll, MouseEvent.MOUSE_WHEEL,
                        System.currentTimeMillis(), MouseEvent.CTRL_DOWN_MASK, anchor.x, anchor.y, 0, false,
                        java.awt.event.MouseWheelEvent.WHEEL_UNIT_SCROLL, 1, -1));
                assertTrue(scroll.getHorizontalScrollBar().isVisible());
                Point enlarged = SwingUtilities.convertPoint(view, anchor, canvas);
                assertEquals(INK.getRGB(), pixel(p, enlarged.x - 10, enlarged.y - 10));
                view.setViewPosition(new Point(32, 18));
                // At 125%, the original child's center is at (66, 60) in the scrolling canvas.
                Point pointer = SwingUtilities.convertPoint(canvas, 66, 60, view);
                Point start = SwingUtilities.convertPoint(view, pointer, canvas);
                mouse(p, MouseEvent.MOUSE_PRESSED, start.x - 10, start.y - 10);
                mouse(p, MouseEvent.MOUSE_RELEASED, start.x - 10 + 50, start.y - 10 + 25);
                assertEquals(1750, f.draft.path("elements").path(f.childId).path("x").asInt());
                assertEquals(2500, f.draft.path("elements").path(f.childId).path("y").asInt());
                command(p, "undo");
                find(p, JCheckBox.class, "snap").doClick(0);
                find(p, JComboBox.class, "gridStep").setSelectedItem(16);
                mouse(p, MouseEvent.MOUSE_PRESSED, start.x - 10, start.y - 10);
                mouse(p, MouseEvent.MOUSE_RELEASED, start.x - 10 + 65, start.y - 10 + 15, MouseEvent.SHIFT_DOWN_MASK);
                // Raw x is 82 window pixels. The parent center is 90, outside the 5-display-pixel tolerance.
                assertEquals(80 * 25, f.draft.path("elements").path(f.childId).path("x").asInt());
                assertEquals(30 * 50, f.draft.path("elements").path(f.childId).path("y").asInt());
                command(p, "fit");
                assertEquals(new Point(), view.getViewPosition());
                assertFalse(scroll.getHorizontalScrollBar().isVisible());
            }
        });
    }

    @Test void reopeningAppliedThemeCanRestoreHiddenPixelsAndResetToTheOriginalSlot() throws Exception {
        assumeFalse(GraphicsEnvironment.isHeadless());
        edt(() -> {
            for (boolean hidden : new boolean[]{false, true}) {
                try (var f = new WindowFixture()) {
                    var placement = new ElementPlacement(6500, 5000, 1000, 1000, hidden);
                    ThemeElementRuntime.install(f.frame, Map.of(f.childId, placement));
                    f.draft.putObject("elements").putObject(f.childId).put("x", 6500).put("y", 5000)
                            .put("w", 1000).put("h", 1000).put("hidden", hidden);
                    Rectangle applied = f.child.getBounds();
                    var p = f.designer();
                    assertEquals(applied, f.child.getBounds());
                    assertEquals(BASE.getRGB(), pixel(p, 45, 40));
                    assertEquals((hidden ? PAPER : INK).getRGB(), pixel(p, 275, 110));
                    choose(p, "Red control");
                    if (hidden) command(p, "hide");
                    assertEquals(INK.getRGB(), pixel(p, 275, 110));
                    command(p, "reset");
                    assertEquals(PAPER.getRGB(), pixel(p, 275, 110));
                    assertEquals(INK.getRGB(), pixel(p, 45, 40));
                    assertEquals(applied, f.child.getBounds());
                }
            }
        });
    }

    @Test void stageChoiceSwitchesTheRunningFrameAndRefreshReadsItWithoutNavigatingAgain(
            @org.junit.jupiter.api.io.TempDir java.nio.file.Path dir) throws Exception {
        assumeFalse(GraphicsEnvironment.isHeadless());
        var model = new com.vjstb.ledscheme.service.AppModel(
                new com.vjstb.ledscheme.store.WorkspaceStore(dir.resolve("project.json").toFile()));
        var settings = new com.vjstb.ledscheme.settings.SettingsManager(
                new com.vjstb.ledscheme.settings.SettingsStore(dir.resolve("settings.json").toFile()));
        class StageFrame extends MainFrame {
            int switches;
            StageFrame() { super(model, settings); }
            @Override void gotoStage(String stage) { switches++; super.gotoStage(stage); }
        }
        var frame = new java.util.concurrent.atomic.AtomicReference<StageFrame>();
        var panel = new java.util.concurrent.atomic.AtomicReference<ThemeElementDesigner>();
        try {
            edt(() -> {
                var main = new StageFrame();
                frame.set(main);
                main.setAutoRequestFocus(false);
                main.setLocation(-10000, -10000);
                main.setVisible(true);
                var designer = new ThemeElementDesigner(JsonNodeFactory.instance.objectNode(), main);
                panel.set(designer);
                var selector = find(designer, JComboBox.class, null);
                assertEquals(main.designerStage(), selector.getSelectedItem());
                selector.setSelectedItem(StageSwitcher.POWER);
                assertEquals(StageSwitcher.POWER, main.designerStage());
                assertEquals(1, main.switches);
            });
            // Swing has now delivered the deferred stage capture.
            edt(() -> {
                var main = frame.get();
                var designer = panel.get();
                assertEquals(1, main.switches);
                main.gotoStage(StageSwitcher.SIGNAL);
                command(designer, "refresh");
                assertEquals(2, main.switches);
                assertEquals(StageSwitcher.SIGNAL, find(designer, JComboBox.class, null).getSelectedItem());
            });
        } finally {
            edt(() -> { if (frame.get() != null) frame.get().dispose(); });
        }
    }

    @Test void absentWindowExplainsHowToCaptureWithoutChangingTheDraft() throws Exception {
        edt(() -> {
            var draft = JsonNodeFactory.instance.objectNode();
            var p = new ThemeElementDesigner(draft, null);
            assertTrue(descendants(p).anyMatch(c -> c instanceof JLabel l
                    && UiText.get("elementDesigner", "noWindow").equals(l.getText())));
            command(p, "refresh");
            assertTrue(draft.isEmpty());
        });
    }
}
