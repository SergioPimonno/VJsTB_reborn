package com.vjstb.ledscheme.ui;

import static org.junit.jupiter.api.Assertions.*;
import static org.junit.jupiter.api.Assumptions.assumeFalse;

import com.vjstb.ledscheme.i18n.UiText;
import com.vjstb.ledscheme.service.AppModel;
import com.vjstb.ledscheme.settings.SettingsManager;
import com.vjstb.ledscheme.settings.SettingsStore;
import com.vjstb.ledscheme.store.WorkspaceStore;
import java.awt.GraphicsEnvironment;
import java.awt.Point;
import java.awt.Rectangle;
import java.nio.file.Path;
import java.util.List;
import javax.swing.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** A saved placement must resolve to the same native role after a rebuild, locale change or shell re-layout. */
class ThemeElementCatalogTest {
    private static JPanel root() {
        JPanel panel = new JPanel(null);
        panel.setSize(1000, 700);
        return panel;
    }

    private static <T extends JComponent> T add(JComponent parent, T c, int x, int y) {
        parent.add(c);
        c.setBounds(x, y, 200, 100);
        return c;
    }

    private static ThemeElementCatalog.Item item(List<ThemeElementCatalog.Item> items, JComponent c) {
        return items.stream().filter(i -> i.component() == c).findFirst().orElseThrow();
    }

    private static List<ThemeElementCatalog.Item> scan(JPanel root) { return ThemeElementCatalog.scan(root, "classic"); }

    @Test void wrappingAnExistingToolbarKeepsSavedElementIds() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            JPanel root = root();
            root.setLayout(new java.awt.BorderLayout());
            JPanel old = new JPanel();
            JButton oldButton = new JButton("Test");
            oldButton.setName("existingAction");
            old.add(oldButton);
            root.add(old, java.awt.BorderLayout.CENTER);
            root.doLayout();
            old.doLayout();
            String id = item(scan(root), oldButton).id();
            root.remove(old);
            JPanel row = UiKit.wrappingRow(java.awt.FlowLayout.LEFT, 4, 2);
            JButton replacement = new JButton("Test");
            replacement.setName("existingAction");
            row.add(replacement);
            var scroll = UiKit.scrollExistingPanel(row);
            root.add(scroll, java.awt.BorderLayout.CENTER);
            root.doLayout();
            scroll.doLayout();
            scroll.getViewport().doLayout();
            ((JPanel)scroll.getViewport().getView()).doLayout();
            row.doLayout();
            assertEquals(id, item(scan(root), replacement).id());
        });
    }

    @Test void groupsUseVisibleHeadingsTabCaptionsAndLocalizedTypeNames() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            String previous = UiText.locale().getLanguage();
            try {
                UiText.initialize("ru");
                JPanel root = root();
                JPanel left = new JPanel();
                left.add(new JLabel("Мониторы"));
                JPanel right = new JPanel();
                right.add(new JLabel("Кабели"));
                JSplitPane split = add(root, new JSplitPane(JSplitPane.HORIZONTAL_SPLIT, left, right), 0, 0);
                split.doLayout();
                var groups = scan(root);
                assertEquals("Разделённая панель · Мониторы / Кабели", item(groups, split).label());
                assertEquals("Панель · Кабели", item(groups, right).label());
                JTabbedPane tabs = add(root, new JTabbedPane(), 250, 30);
                JPanel page = new JPanel();
                tabs.addTab("Приборы", page);
                tabs.doLayout();
                assertEquals("Приборы", item(scan(root), page).label());
                JPanel empty = add(root, new JPanel(), 0, 200);
                String id = item(scan(root), empty).id();
                assertEquals("Панель", item(scan(root), empty).label());
                UiText.initialize("en");
                assertEquals("Panel", item(scan(root), empty).label());
                assertEquals(id, item(scan(root), empty).id());
            } finally { UiText.initialize(previous); }
        });
    }

    @Test void findsIndependentControlsUnderRepeatedRowsAndRejectsOnlyUnresolvedConflicts() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            JPanel root = root();
            JPanel left = add(root, new JPanel(null), 10, 20);
            JPanel right = add(root, new JPanel(null), 220, 20);
            JButton a = add(left, new JButton("A"), 5, 7);
            JButton b = add(right, new JButton("B"), 5, 7);
            a.setName("operation");
            b.setName("operation");
            a.setActionCommand("add");
            b.setActionCommand("delete");
            JTextField first = add(left, new JTextField(), 0, 45);
            JTextField second = add(right, new JTextField(), 0, 45);
            first.setName("same");
            second.setName("same");
            var before = scan(root);
            assertNotEquals(item(before, a).id(), item(before, b).id());
            assertEquals(new Rectangle(15, 27, 200, 100), item(before, a).bounds());
            assertFalse(before.stream().anyMatch(i -> i.component() == first || i.component() == second));
            right.setVisible(false);
            var after = scan(root);
            assertFalse(after.stream().anyMatch(i -> i.component() == b || i.component() == first));
            assertEquals(item(before, a).id(), item(after, a).id());

            right.setVisible(true);
            right.putClientProperty(ThemeElementCatalog.ROLE, "screen.B");
            left.putClientProperty(ThemeElementCatalog.ROLE, "screen.A");
            var keyed = scan(root);
            assertNotEquals(item(keyed, first).id(), item(keyed, second).id());
            root.removeAll();
            JPanel replacement = add(root, new JPanel(null), 10, 20);
            replacement.putClientProperty(ThemeElementCatalog.ROLE, "screen.B");
            JTextField rebuilt = add(replacement, new JTextField(), 0, 45);
            rebuilt.setName("same");
            assertEquals(item(keyed, second).id(), item(scan(root), rebuilt).id());
        });
    }

    private static final class Stage extends JPanel implements StagePanel {
        Stage() { super(null); }
        @Override public String stageId() { return StageSwitcher.POWER; }
    }

    @Test void stageAndNavigationSurviveNewShellWrappersLanguageAndCaptionOverrides() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            String locale = UiText.locale().getLanguage();
            try {
                UiText.initialize("ru");
                JPanel root = root();
                Stage stage = add(root, new Stage(), 30, 0);
                JButton action = add(stage, new JButton(UiText.get("stageWiring", "diagram.export")), 0, 0);
                StageSwitcher switcher = add(root, new StageSwitcher(s -> {}, List.of(StageSwitcher.POWER), false), 10, 150);
                switcher.doLayout();
                String stageId = item(scan(root), stage).id();
                String actionId = item(scan(root), action).id();
                String navigation = item(scan(root), (JComponent) switcher.getComponent(0)).id();
                UiText.initialize("en");
                JPanel restarted = root();
                JPanel wrapper = add(restarted, new JPanel(null), 12, 15);
                Stage sameStage = add(wrapper, new Stage(), 7, 3);
                JButton translated = add(sameStage, new JButton(UiText.get("stageWiring", "diagram.export")), 1, 2);
                StageSwitcher fresh = add(wrapper, new StageSwitcher(s -> {}, List.of(StageSwitcher.POWER), true), 0, 30);
                fresh.doLayout();
                assertEquals(stageId, item(scan(restarted), sameStage).id());
                assertEquals(navigation, item(scan(restarted), (JComponent) fresh.getComponent(0)).id());
                assertEquals(actionId, item(scan(restarted), translated).id());
                assertNotEquals(actionId, item(ThemeElementCatalog.scan(restarted, "guide"), translated).id());
                translated.putClientProperty("ave.theme.originalTextKey", UiText.codeOf(translated.getText()));
                translated.putClientProperty("ave.theme.captionCommand", true);
                translated.setActionCommand(translated.getText());
                translated.setText("Export my diagram");
                assertEquals(actionId, item(scan(restarted), translated).id());

                Stage extra = add(restarted, new Stage(), 300, 0);
                extra.putClientProperty(ThemeElementCatalog.STAGE_INSTANCE, 1);
                assertNotEquals(stageId, item(scan(restarted), extra).id());
            } finally { UiText.initialize(locale); }
        });
    }

    @Test void scansOnlySelectedNativeChildrenAndUsesPlacedViewportGeometry() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            JPanel root = root();
            JTabbedPane tabs = add(root, new JTabbedPane(), 0, 0);
            tabs.setSize(500, 300);
            JPanel page = new JPanel(null);
            JPanel other = new JPanel(null);
            page.setName("active");
            other.setName("other");
            tabs.addTab("1", page);
            tabs.addTab("2", other);
            tabs.doLayout();
            JTextField inactive = add(other, new JTextField(), 0, 0);
            inactive.putClientProperty(ThemeElementCatalog.ELEMENT_BOUNDS, new Rectangle(10, 10, 50, 30));
            JPanel canvas = new JPanel(null);
            JScrollPane scroll = add(page, new JScrollPane(canvas), 0, 0);
            scroll.doLayout();
            canvas.setSize(600, 400);
            JViewport port = scroll.getViewport();
            port.setViewPosition(new Point(80, 60));
            JTextField editor = add(canvas, new JTextField(), 90, 70);
            JTable table = add(root, new JTable(new Object[][]{{"value"}}, new String[]{"column"}), 600, 0);
            assertTrue(table.editCellAt(0, 0));
            JComboBox<String> combo = add(root, new JComboBox<>(new String[]{"a"}), 600, 130);
            combo.setEditable(true);
            JMenuBar menu = add(root, new JMenuBar(), 600, 260);
            menu.add(new JMenu("File"));
            JPanel offscreen = add(page, new JPanel(), 600, 0);
            List<ThemeElementCatalog.Item> items = scan(root);
            assertTrue(items.stream().noneMatch(i -> i.component() == inactive || i.component() == port
                    || i.component() == offscreen || i.component() == menu || i.component() instanceof JScrollBar
                    || SwingUtilities.isDescendingFrom(i.component(), table) && i.component() != table
                    || SwingUtilities.isDescendingFrom(i.component(), combo) && i.component() != combo));
            String id = item(items, canvas).id();
            item(items, table);
            item(items, combo);
            Rectangle placed = new Rectangle(520, 400, 210, 150);
            port.putClientProperty(ThemeElementCatalog.ELEMENT_BOUNDS, placed);
            var moved = scan(root);
            assertEquals(id, item(moved, canvas).id());
            assertEquals(placed, item(moved, canvas).bounds());
            assertEquals(new Point(530, 410), item(moved, editor).bounds().getLocation());
            port.putClientProperty(ThemeElementCatalog.ELEMENT_HIDDEN, true);
            assertEquals(id, item(scan(root), canvas).id());
            assertTrue(scan(root).stream().noneMatch(i -> i.component() == editor));
            tabs.setSelectedComponent(other);
            assertTrue(scan(root).stream().noneMatch(i -> i.component() == canvas));
        });
    }

    @Test void actualStageCanvasAndActionsAreAvailableAcrossInstalledShells(@TempDir Path dir) throws Exception {
        assumeFalse(GraphicsEnvironment.isHeadless());
        String previousData = System.getProperty("ave.data");
        System.setProperty("ave.data", dir.resolve("profile").toString());
        StartupTheme.reload();
        try {
        for (UiShellKind shell : UiShellKind.values()) {
            SwingUtilities.invokeAndWait(() -> {
                var model = new AppModel(new WorkspaceStore(dir.resolve(shell.id() + "-project.json").toFile()));
                model.selectProject(model.addProject("P"));
                model.selectScene(model.addScene("S"));
                var settings = new SettingsManager(new SettingsStore(dir.resolve(shell.id() + "-settings.json").toFile()));
                settings.setUiShell(shell.id());
                MainFrame frame = new MainFrame(model, settings);
                try {
                    frame.pack();
                    frame.setSize(1440, 900);
                    frame.gotoStage(StageSwitcher.POWER);
                    frame.validate();
                    var items = ThemeElementCatalog.scan(frame);
                    var power = items.stream().map(ThemeElementCatalog.Item::component)
                            .filter(c -> c instanceof StagePanel s && StageSwitcher.POWER.equals(s.stageId()))
                            .findFirst().orElseThrow();
                    var controls = items.stream().map(ThemeElementCatalog.Item::component)
                            .filter(c -> SwingUtilities.isDescendingFrom(c, power)).toList();
                    assertTrue(controls.stream().anyMatch(AbstractButton.class::isInstance), shell.id());
                    assertTrue(controls.stream().anyMatch(c -> c instanceof CanvasPanel || c instanceof SceneCanvasPanel), shell.id());
                    assertTrue(items.stream().allMatch(i -> i.id().matches("live/" + shell.id() + "/[0-9a-f]{32}")));
                    assertEquals(items.size(), items.stream().map(ThemeElementCatalog.Item::id).distinct().count());
                } finally { frame.dispose(); }
            });
        }
        } finally {
            if (previousData == null) System.clearProperty("ave.data"); else System.setProperty("ave.data", previousData);
            StartupTheme.reload();
        }
    }
}
