package com.vjstb.ledscheme.ui;

import com.vjstb.ledscheme.theme.VisualTheme.ElementPlacement;
import com.vjstb.ledscheme.service.AppModel;
import com.vjstb.ledscheme.settings.SettingsManager;
import com.vjstb.ledscheme.settings.SettingsStore;
import com.vjstb.ledscheme.store.WorkspaceStore;
import java.awt.CardLayout;
import java.awt.Color;
import java.awt.Component;
import java.awt.Dimension;
import java.awt.GraphicsEnvironment;
import java.awt.Point;
import java.awt.Rectangle;
import java.awt.event.InputEvent;
import java.awt.event.MouseEvent;
import java.awt.image.BufferedImage;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import javax.swing.*;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import static org.junit.jupiter.api.Assertions.*;
import static org.junit.jupiter.api.Assumptions.assumeFalse;

/** Crossing a native panel boundary must preserve the real widget, its stage, and Swing event delivery. */
class ThemeElementRuntimeTest {
    JFrame frame;
    JPanel content;
    final JPanel cards = new JPanel(new CardLayout());
    final JPanel scene = new JPanel(null);
    final JPanel row = new JPanel(null);
    final JButton button = new JButton("Action");
    final AtomicInteger clicks = new AtomicInteger();
    static final ElementPlacement FAR = new ElementPlacement(7000, 6000, 2000, 2000, false);
    static final ElementPlacement ROW = new ElementPlacement(2000, 2500, 3000, 2500, false);

    @BeforeEach void open() throws Exception {
        assumeFalse(GraphicsEnvironment.isHeadless());
        edt(() -> {
            frame = new JFrame();
            frame.setUndecorated(true);
            content = new JPanel(null);
            content.setBackground(Color.BLACK);
            frame.setContentPane(content);
            cards.setBounds(0, 0, 150, 100);
            content.add(cards);
            scene.setName("scene");
            cards.add(scene, "one");
            JPanel other = new JPanel();
            other.setName("otherScene");
            cards.add(other, "two");
            row.setName("toolbar");
            row.setBackground(Color.RED);
            row.setBounds(2, 2, 100, 60);
            scene.add(row);
            button.setName("liveAction");
            button.setBounds(5, 5, 70, 26);
            button.addActionListener(e -> clicks.incrementAndGet());
            row.add(button);
            frame.setSize(500, 400);
            frame.setVisible(true);
            frame.validate();
        });
    }

    @AfterEach void close() throws Exception {
        if (frame != null) edt(frame::dispose);
    }

    @Test void emptyThemeLeavesParentsLayoutsLayersAndRepaintManagerIntact() throws Exception {
        edt(() -> {
            var manager = RepaintManager.currentManager(frame);
            Component[] layers = frame.getLayeredPane().getComponents();
            var layout = cards.getLayout();
            ThemeElementRuntime.install(frame, Map.of());
            assertArrayEquals(layers, frame.getLayeredPane().getComponents());
            assertSame(layout, cards.getLayout());
            assertSame(manager, RepaintManager.currentManager(frame));
            assertSame(row, button.getParent());
            assertNull(button.getClientProperty(ThemeElementCatalog.ELEMENT_BOUNDS));
        });
    }

    @Test void parentAndChildMoveIndependentlyAndReceiveClicksAtTheirNewPositions() throws Exception {
        edt(() -> {
            String id = item(button).id();
            ThemeElementRuntime.install(frame, Map.of(item(row).id(), ROW, id, FAR));
            assertSame(row, button.getParent());
            assertEquals(new Rectangle(350, 240, 100, 80), actual(button));
            assertEquals(new Rectangle(100, 100, 150, 100), actual(row));
            assertEquals(id, item(button).id());
            assertEquals(actual(button), item(button).bounds());
            assertEquals(new Rectangle(7, 7, 70, 26), ThemeElementRuntime.nativeBounds(frame, button));
            assertEquals(Color.RED, pixel(110, 115), "No ghost button inside the relocated row");
            assertNotEquals(Color.RED, pixel(3, 3), "No ghost row at its old native coordinates");
            click(380, 260);
            click(12, 12);
            assertEquals(1, clicks.get());
            button.setEnabled(false);
            click(380, 260);
            assertEquals(1, clicks.get());
            frame.setSize(800, 500);
            frame.validate();
        });
        settle();
        edt(() -> {
            assertEquals(new Rectangle(560, 300, 160, 100), actual(button));
            assertEquals(new Rectangle(160, 125, 240, 125), actual(row));
            button.setEnabled(true);
            click(600, 320);
            assertEquals(2, clicks.get());
        });
    }

    @Test void cardChangesAndRebuiltSceneControlsCannotDispatchStaleActions() throws Exception {
        edt(() -> {
            ThemeElementRuntime.install(frame, Map.of(item(button).id(), FAR));
            click(380, 260);
            var layout = (CardLayout) cards.getLayout();
            layout.show(cards, "two");
            click(380, 260); // Same EDT turn, before any deferred catalogue refresh.
            assertEquals(1, clicks.get());
            layout.show(cards, "one");
            row.removeAll();
            JButton replacement = new JButton("New state");
            replacement.setBounds(5, 5, 70, 26);
            replacement.setName(button.getName());
            replacement.addActionListener(e -> clicks.addAndGet(10));
            row.add(replacement);
            click(380, 260);
            assertEquals(1, clicks.get());
        });
        settle();
        edt(() -> {
            click(380, 260);
            assertEquals(11, clicks.get());
            assertNull(button.getClientProperty(ThemeElementCatalog.ELEMENT_BOUNDS));
        });
    }

    @Test void hiddenPanelCanBeRecapturedAndResetWithoutUnhidingAnInactiveCard() throws Exception {
        edt(() -> {
            String id = item(row).id();
            ThemeElementRuntime.install(frame, Map.of(id, new ElementPlacement(2000, 2500, 3000, 2500, true),
                    item(button).id(), FAR));
            assertEquals(id, item(row).id());
            assertEquals(new Rectangle(100, 100, 150, 100), item(row).bounds());
            assertEquals(new Rectangle(2, 2, 100, 60), ThemeElementRuntime.nativeBounds(frame, row));
            assertEquals(new Dimension(100, 60), row.getSize(), "Hidden controls remain printable for Restore");
            assertTrue(ThemeElementCatalog.scan(frame).stream().noneMatch(i -> i.component() == button));
            click(380, 260);
            click(12, 12);
            assertEquals(0, clicks.get());
            ((CardLayout) cards.getLayout()).show(cards, "two");
            assertTrue(ThemeElementCatalog.scan(frame).stream().noneMatch(i -> i.component() == row));
            ThemeElementRuntime.install(frame, Map.of());
            assertFalse(scene.isVisible());
            ((CardLayout) cards.getLayout()).show(cards, "one");
            assertEquals(new Rectangle(2, 2, 100, 60), row.getBounds());
            click(12, 12);
            assertEquals(1, clicks.get());
        });
    }

    @Test void overflowRepaintsOnlyTheDirtyRectangleAndStaysBelowPopups() throws Exception {
        edt(() -> {
            var original = RepaintManager.currentManager(frame);
            ThemeElementRuntime.install(frame, Map.of(item(button).id(), FAR));
            JComponent surface = Arrays.stream(frame.getLayeredPane().getComponents())
                    .filter(c -> c instanceof JComponent j && Boolean.TRUE.equals(j.getClientProperty("ave.theme.overlay")))
                    .map(JComponent.class::cast).findFirst().orElseThrow();
            var manager = RepaintManager.currentManager(frame);
            manager.markCompletelyClean(surface);
            button.repaint(3, 4, 5, 6);
            assertEquals(new Rectangle(353, 244, 5, 6), manager.getDirtyRegion(surface));
            JPanel popup = new JPanel();
            popup.setBackground(Color.GREEN);
            popup.setBounds(360, 250, 50, 50);
            frame.getLayeredPane().add(popup, JLayeredPane.POPUP_LAYER);
            assertEquals(Color.GREEN, pixel(380, 260));
            assertSame(popup, at(380, 260));
            click(380, 260);
            assertEquals(0, clicks.get());
            ThemeElementRuntime.install(frame, Map.of());
            assertSame(original, RepaintManager.currentManager(frame));
        });
    }

    @Test void viewportKeepsItsVirtualCanvasAndScrollPositionAndGatesItsChildren() throws Exception {
        JPanel canvas = new JPanel(null);
        JButton action = new JButton("Canvas action");
        JScrollPane scroll = new JScrollPane(canvas);
        edt(() -> {
            canvas.setPreferredSize(new Dimension(500, 800));
            action.setName("canvasAction");
            action.setBounds(10, 10, 110, 32);
            action.addActionListener(e -> clicks.incrementAndGet());
            canvas.add(action);
            scroll.setBounds(0, 150, 150, 140);
            content.add(scroll);
            frame.validate();
            String canvasId = item(canvas).id();
            ThemeElementRuntime.install(frame, Map.of(canvasId, ROW, item(action).id(), FAR));
            assertEquals(new Rectangle(100, 100, 150, 100), actual(scroll.getViewport()));
            assertEquals(new Rectangle(100, 100, 150, 100), item(canvas).bounds());
            assertEquals(new Dimension(500, 800), canvas.getSize());
            click(380, 260);
            assertEquals(1, clicks.get());
            scroll.getViewport().setViewPosition(new Point(0, 200));
            click(380, 260);
            assertEquals(1, clicks.get(), "A scrolled-away slot cannot handle a projected click");
        });
        settle();
        edt(() -> {
            assertEquals(200, scroll.getViewport().getViewPosition().y);
            scroll.getViewport().setViewPosition(new Point());
        });
        settle();
        edt(() -> {
            click(380, 260);
            assertEquals(2, clicks.get());
            Component target = at(138, 156);
            Point p = SwingUtilities.convertPoint(content, 138, 156, target);
            target.dispatchEvent(new java.awt.event.MouseWheelEvent(target, MouseEvent.MOUSE_WHEEL,
                    System.currentTimeMillis(), 0, p.x, p.y, 0, false,
                    java.awt.event.MouseWheelEvent.WHEEL_UNIT_SCROLL, 3, 1));
            assertTrue(scroll.getViewport().getViewPosition().y > 0, "Wheel reaches the owning scroll pane");
        });
    }

    @Test void nativeRelayoutIsReappliedAndResetUsesTheMostRecentNativeSlot() throws Exception {
        edt(() -> {
            row.setLayout(new java.awt.BorderLayout());
            row.add(button, java.awt.BorderLayout.CENTER);
            frame.validate();
            ThemeElementRuntime.install(frame, Map.of(item(button).id(), FAR));
            row.setSize(130, 44);
            row.doLayout();
        });
        settle();
        edt(() -> {
            assertEquals(new Rectangle(350, 240, 100, 80), actual(button));
            assertEquals(new Rectangle(2, 2, 130, 44), ThemeElementRuntime.nativeBounds(frame, button));
            ThemeElementRuntime.install(frame, Map.of());
            assertEquals(new Rectangle(0, 0, 130, 44), button.getBounds());
        });
    }

    @Test void translucentChildCrossingAMovedParentEdgeIsPaintedExactlyOnceOnEachSide() throws Exception {
        edt(() -> {
            JComponent tint = new JComponent() {
                @Override protected void paintComponent(java.awt.Graphics g) {
                    g.setColor(new Color(0, 0, 255, 128));
                    g.fillRect(0, 0, getWidth(), getHeight());
                }
            };
            tint.setName("tint");
            tint.setBounds(0, 40, 50, 10);
            row.add(tint);
            var crossing = new ElementPlacement(4400, 3250, 1000, 1000, false);
            ThemeElementRuntime.install(frame, Map.of(item(row).id(), ROW, item(tint).id(), crossing));
            assertEquals(new Color(127, 0, 128), pixel(230, 150));
            assertEquals(new Color(0, 0, 128), pixel(260, 150));
        });
    }

    @Test void replacingAnInstalledThemeNeverReplacesAThirdPartyRepaintManager() throws Exception {
        edt(() -> {
            var stock = RepaintManager.currentManager(frame);
            var thirdParty = new RepaintManager() {};
            RepaintManager.setCurrentManager(thirdParty);
            try {
                String id = item(button).id();
                ThemeElementRuntime.install(frame, Map.of(id, FAR));
                assertSame(thirdParty, RepaintManager.currentManager(frame));
                JComponent surface = (JComponent) at(380, 260);
                thirdParty.markCompletelyClean(surface);
                button.setEnabled(false);
                assertFalse(thirdParty.getDirtyRegion(surface).isEmpty());
                ThemeElementRuntime.install(frame, Map.of(id, ROW));
                ThemeElementRuntime.install(frame, Map.of());
                assertSame(thirdParty, RepaintManager.currentManager(frame));
            } finally {
                RepaintManager.setCurrentManager(stock);
            }
        });
    }

    @Test void projectedComboUsesItsOwnNativePopupAndSelectionModel() throws Exception {
        edt(() -> {
            JComboBox<String> combo = new JComboBox<>(new String[]{"One", "Two"});
            combo.setName("sceneSelector");
            combo.setBounds(5, 30, 92, 25);
            row.add(combo);
            frame.validate();
            ThemeElementRuntime.install(frame, Map.of(item(combo).id(), FAR));
            click(438, 280);
            assertTrue(combo.isPopupVisible());
            combo.setSelectedIndex(1);
            combo.setPopupVisible(false);
            assertEquals("Two", combo.getSelectedItem());
            assertSame(row, combo.getParent());
        });
    }

    @Test void focusedEditorRemainsTheKeyboardTargetAcrossAnOverflowMove() throws Exception {
        JTextField editor = new JTextField("before");
        edt(() -> {
            editor.setName("entry");
            editor.setBounds(5, 31, 90, 25);
            row.add(editor);
            frame.validate();
            frame.requestFocus();
            editor.requestFocusInWindow();
        });
        settle();
        edt(() -> {
            assertSame(editor, frame.getFocusOwner());
            ThemeElementRuntime.install(frame, Map.of(item(editor).id(), FAR));
            assertSame(editor, frame.getFocusOwner());
            editor.selectAll();
            var key = new java.awt.event.KeyEvent(editor, java.awt.event.KeyEvent.KEY_TYPED,
                    System.currentTimeMillis(), 0, java.awt.event.KeyEvent.VK_UNDEFINED, 'X');
            java.awt.KeyboardFocusManager.getCurrentKeyboardFocusManager().redispatchEvent(frame.getFocusOwner(), key);
            assertEquals("X", editor.getText());
        });
    }

    @Test void aThemeInstalledBeforeRealizationBindsAfterTheFirstLayout() throws Exception {
        edt(() -> {
            String id = item(button).id();
            frame.dispose();
            frame.setSize(700, 500);
            ThemeElementRuntime.install(frame, Map.of(id, FAR));
            frame.setVisible(true);
        });
        settle();
        edt(() -> {
            assertEquals(new Rectangle(490, 300, 140, 100), actual(button));
            click(510, 330);
            assertEquals(1, clicks.get());
        });
    }

    @Test void realShellsKeepTheSameStageInstanceAcrossSceneChangesAndReleaseItOnNavigation(@TempDir Path dir)
            throws Exception {
        for (UiShellKind shell : UiShellKind.values()) {
            edt(() -> {
                var model = new AppModel(new WorkspaceStore(dir.resolve(shell.id() + "-project.json").toFile()));
                model.selectProject(model.addProject("Test project"));
                var first = model.addScene("One");
                var second = model.addScene("Two");
                model.selectScene(first);
                var settings = new SettingsManager(new SettingsStore(dir.resolve(shell.id() + "-settings.json").toFile()));
                settings.setUiShell(shell.id());
                settings.setWorkspaceDesks(java.util.List.of("Test|" + StageSwitcher.SETUP));
                MainFrame main = new MainFrame(model, settings);
                try {
                    main.setVisible(true);
                    var setup = ThemeElementCatalog.scan(main).stream().filter(i ->
                            i.component() instanceof StagePanel panel && StageSwitcher.SETUP.equals(panel.stageId()))
                            .findFirst().orElseThrow();
                    var nativeOwner = setup.component().getParent();
                    ThemeElementRuntime.install(main, Map.of(setup.id(), ROW));
                    model.selectScene(second);
                    assertSame(nativeOwner, setup.component().getParent());
                    var recaptured = ThemeElementCatalog.scan(main).stream().filter(i -> i.id().equals(setup.id()))
                            .findFirst().orElseThrow();
                    assertSame(setup.component(), recaptured.component());
                    assertEquals(Math.round(main.getContentPane().getWidth() * .2f), recaptured.bounds().x);
                    AbstractButton libraries = Arrays.stream(main.getJMenuBar().getComponents())
                            .filter(AbstractButton.class::isInstance).map(AbstractButton.class::cast)
                            .filter(b -> "toolbar.libraries".equals(b.getClientProperty(ThemeControls.ID)))
                            .findFirst().orElseThrow();
                    libraries.doClick(0);
                    assertTrue(ThemeElementCatalog.scan(main).stream().noneMatch(i -> i.id().equals(setup.id())),
                            shell.id());
                } finally {
                    main.dispose();
                }
            });
        }
    }

    private ThemeElementCatalog.Item item(JComponent c) {
        return ThemeElementCatalog.scan(frame).stream().filter(i -> i.component() == c).findFirst().orElseThrow();
    }

    private Rectangle actual(JComponent c) {
        return SwingUtilities.convertRectangle(c.getParent(), c.getBounds(), content);
    }

    private Component at(int x, int y) {
        var pane = frame.getLayeredPane();
        Point p = SwingUtilities.convertPoint(content, x, y, pane);
        return SwingUtilities.getDeepestComponentAt(pane, p.x, p.y);
    }

    private void click(int x, int y) {
        Component target = at(x, y);
        Point p = SwingUtilities.convertPoint(content, x, y, target);
        for (int id : new int[]{MouseEvent.MOUSE_PRESSED, MouseEvent.MOUSE_RELEASED, MouseEvent.MOUSE_CLICKED}) {
            target.dispatchEvent(new MouseEvent(target, id, System.currentTimeMillis(),
                    id == MouseEvent.MOUSE_PRESSED ? InputEvent.BUTTON1_DOWN_MASK : 0,
                    p.x, p.y, 1, false, MouseEvent.BUTTON1));
        }
    }

    private Color pixel(int x, int y) {
        var image = new BufferedImage(frame.getWidth(), frame.getHeight(), BufferedImage.TYPE_INT_RGB);
        var g = image.createGraphics();
        try {
            frame.getLayeredPane().paint(g);
        } finally {
            g.dispose();
        }
        Point p = SwingUtilities.convertPoint(content, x, y, frame.getLayeredPane());
        return new Color(image.getRGB(p.x, p.y));
    }

    private static void edt(Runnable task) throws Exception { SwingUtilities.invokeAndWait(task); }

    private static void settle() throws Exception {
        // Native bounds/visibility events enqueue one coalesced catalogue refresh.
        edt(() -> {});
        edt(() -> {});
        edt(() -> {});
    }
}
