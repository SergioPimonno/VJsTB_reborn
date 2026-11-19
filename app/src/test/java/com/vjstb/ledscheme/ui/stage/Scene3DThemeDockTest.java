package com.vjstb.ledscheme.ui.stage;

import com.vjstb.ledscheme.i18n.UiText;
import com.vjstb.ledscheme.service.AppModel;
import com.vjstb.ledscheme.service.Modules;
import com.vjstb.ledscheme.service.stageviz.StageVizChecks.Level;
import com.vjstb.ledscheme.service.stageviz.StageVizChecks.Warning;
import com.vjstb.ledscheme.service.tz.TzShotProvider;
import com.vjstb.ledscheme.store.WorkspaceStore;
import com.vjstb.ledscheme.theme.VisualTheme.PanelOption;
import com.vjstb.ledscheme.ui.StageViz3DPanel;
import com.vjstb.ledscheme.ui.ThemeDockPanel;
import com.vjstb.ledscheme.ui.TimelinePanel;
import java.awt.Component;
import java.awt.Container;
import java.awt.GraphicsEnvironment;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;
import javax.swing.JButton;
import javax.swing.JFrame;
import javax.swing.JLabel;
import javax.swing.JList;
import javax.swing.JMenuItem;
import javax.swing.JPopupMenu;
import javax.swing.MenuSelectionManager;
import javax.swing.SwingUtilities;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import static org.junit.jupiter.api.Assertions.*;
import static org.junit.jupiter.api.Assumptions.assumeFalse;

/** The dock owns expansion only for configured panels, and must release the space occupied by their real contents. */
class Scene3DThemeDockTest {
    private static final Warning WARNING = new Warning(Level.WARNING, "Screen overlap", null);
    @TempDir Path dir;
    private String previousApp, previousData;
    private TzShotProvider previousProvider;
    private AppModel model;

    @BeforeEach void isolateModulesAndWorkspace() {
        previousApp = System.setProperty("ave.app", dir.toString());
        previousData = System.setProperty("ave.data", dir.toString());
        Modules.reload();
        previousProvider = TzShotProvider.Registry.current();
        model = new AppModel(new WorkspaceStore(dir.resolve("workspace.json").toFile()));
    }

    @AfterEach void restoreEnvironment() {
        restoreProperty("ave.app", previousApp);
        restoreProperty("ave.data", previousData);
        Modules.reload();
        TzShotProvider.Registry.register(previousProvider);
    }

    private static void restoreProperty(String key, String value) {
        if (value == null) System.clearProperty(key);
        else System.setProperty(key, value);
    }

    private static PanelOption rule(String start) {
        return new PanelOption(true, true, true, start);
    }

    @ParameterizedTest
    @ValueSource(strings = {"none", "tree", "timeline", "issues", "both"})
    void openPanelsKeepTimelineAboveWarningsAndOnlyWrapConfiguredPanels(String configured) throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            Map<String, PanelOption> options = switch (configured) {
                case "none" -> Map.of();
                case "both" -> Map.of("timeline", rule("open"), "issues", rule("open"));
                default -> Map.of(configured, rule("open"));
            };
            var stage = new Scene3DStagePanel(model, null, null, options);
            var warnings = find(stage, StageVizWarningsBar.class);
            warnings.setWarnings(List.of(WARNING));
            stage.setSize(1400, 900);
            descendants(stage).filter(Container.class::isInstance).map(Container.class::cast).forEach(Container::doLayout);
            var timeline = find(stage, TimelinePanel.class);
            var viewer = find(stage, StageViz3DPanel.class);
            assertTrue(timeline.isExpanded());
            assertEquals(!options.containsKey("timeline"), hasVisibleNativeToggle(timeline, "timeline.title"));
            assertEquals(!options.containsKey("issues"), hasVisibleNativeToggle(warnings, "warnings.title"));
            assertEquals(options.containsKey("issues"), find(warnings, JList.class) != null);
            timeline.setExpanded(false);
            assertEquals(options.containsKey("timeline"), timeline.isExpanded());
            timeline.setExpanded(true);
            int timelineY = SwingUtilities.convertPoint(timeline, 0, 0, stage).y;
            assertTrue(SwingUtilities.convertPoint(viewer, 0, viewer.getHeight(), stage).y <= timelineY);
            assertTrue(timelineY + timeline.getHeight() <= SwingUtilities.convertPoint(warnings, 0, 0, stage).y);
            if (!options.containsKey("timeline") && !options.containsKey("issues")) {
                assertNull(find(stage, ThemeDockPanel.class));
                assertNull(button(stage, UiText.get("themeDock", "panels")));
            }
            // A panel with a native header has no additional dock options button.
            for (var entry : Map.of("timeline", "timeline.title", "issues", "warnings.title").entrySet()) {
                String title = UiText.get("sceneMediaUi", entry.getValue());
                assertEquals(options.containsKey(entry.getKey()), descendants(stage)
                        .anyMatch(c -> c instanceof JButton b && title.equals(b.getToolTipText())));
            }
        });
    }

    @ParameterizedTest
    @ValueSource(strings = {"timeline", "issues"})
    void foldingAndHidingReturnSpaceToTheViewer(String key) throws Exception {
        assumeFalse(GraphicsEnvironment.isHeadless());
        SwingUtilities.invokeAndWait(() -> {
            JFrame frame = new JFrame();
            try {
                var stage = new Scene3DStagePanel(model, null, null, Map.of("timeline", rule("open"), "issues", rule("open")));
                frame.setContentPane(stage);
                frame.setSize(1400, 900);
                frame.setVisible(true);
                var warnings = find(stage, StageVizWarningsBar.class);
                warnings.setWarnings(List.of(WARNING));
                frame.validate();
                assertTrue(find(warnings, JList.class).isShowing());
                String count = UiText.get("sceneMediaUi", "warnings.warnings", 1);
                assertTrue(descendants(warnings).anyMatch(c -> c instanceof JLabel l && l.isShowing() && count.equals(l.getText())));

                var viewer = find(stage, StageViz3DPanel.class);
                var dock = find(stage, ThemeDockPanel.class);
                String timelineTitle = UiText.get("sceneMediaUi", "timeline.title");
                String issuesTitle = UiText.get("sceneMediaUi", "warnings.title");
                String title = "timeline".equals(key) ? timelineTitle : issuesTitle;
                int openHeight = viewer.getHeight();
                chooseDockAction(stage, title, "fold");
                frame.validate();
                int foldedHeight = viewer.getHeight();
                assertTrue(foldedHeight > openHeight, "fold must enlarge the 3D viewport");
                JButton tab = button(stage, title);
                int tabHeight = tab.getHeight();
                assertTrue(tabHeight > 0);
                tab.doClick(0);
                frame.validate();
                assertEquals(openHeight, viewer.getHeight());

                chooseDockAction(stage, title, "hide");
                frame.validate();
                assertEquals(foldedHeight + tabHeight, viewer.getHeight(), "hide must also free the edge tab");
                chooseDockAction(stage, "timeline".equals(key) ? issuesTitle : timelineTitle, "hide");
                frame.validate();
                assertEquals(dock.getHeight(), viewer.getHeight(), "two hidden panels must leave no strip below the viewer");
            } finally {
                frame.dispose();
            }
        });
    }

    private static boolean hasVisibleNativeToggle(Component content, String titleKey) {
        String title = UiText.get("sceneMediaUi", titleKey);
        return descendants(content).anyMatch(c -> c instanceof JButton b && b.isVisible()
                && b.getText() != null && b.getText().endsWith(title));
    }

    private static void chooseDockAction(Component stage, String title, String action) {
        JButton options = descendants(stage).filter(JButton.class::isInstance).map(JButton.class::cast)
                .filter(b -> b.isShowing() && title.equals(b.getToolTipText())).findFirst().orElseThrow();
        options.doClick(0);
        var selection = MenuSelectionManager.defaultManager();
        var path = selection.getSelectedPath();
        var menu = (JPopupMenu) path[path.length - 1];
        var item = descendants(menu).filter(JMenuItem.class::isInstance).map(JMenuItem.class::cast)
                .filter(i -> UiText.get("themeDock", action).equals(i.getText())).findFirst().orElseThrow();
        selection.clearSelectedPath();
        item.doClick(0);
    }

    @Test void disablingContentClosesEdgeOverlayAndReenablingPreservesTimeline() throws Exception {
        Modules.save(Map.of(Modules.CONTENT_PREVIEW, false));
        var stage = new Scene3DStagePanel[1];
        var original = new TimelinePanel[1];
        String panels = UiText.get("themeDock", "panels");
        String title = UiText.get("sceneMediaUi", "timeline.title");
        SwingUtilities.invokeAndWait(() -> {
            stage[0] = new Scene3DStagePanel(model, null, null, Map.of("timeline", rule("slide")));
            assertFalse(button(stage[0], panels).isVisible());
            assertNull(button(stage[0], title));
            assertNotNull(find(stage[0], StageVizWarningsBar.class));
        });
        Modules.save(Map.of(Modules.CONTENT_PREVIEW, true));
        SwingUtilities.invokeAndWait(() -> {
            assertTrue(button(stage[0], panels).isVisible());
            assertNull(find(stage[0], TimelinePanel.class));
            button(stage[0], title).doClick(0);
            original[0] = find(stage[0], TimelinePanel.class);
            original[0].setTime(7);
        });
        Modules.save(Map.of(Modules.CONTENT_PREVIEW, false));
        SwingUtilities.invokeAndWait(() -> {
            assertNull(find(stage[0], TimelinePanel.class));
            assertNull(button(stage[0], title));
            assertFalse(button(stage[0], panels).isVisible());
        });
        Modules.save(Map.of(Modules.CONTENT_PREVIEW, true));
        SwingUtilities.invokeAndWait(() -> {
            assertNull(find(stage[0], TimelinePanel.class));
            button(stage[0], title).doClick(0);
            assertSame(original[0], find(stage[0], TimelinePanel.class));
            assertEquals(7, original[0].getTimeSec());
        });
    }

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void foldedTimelineAndHiddenWarningsRestoreIndependentlyFromStageControls(boolean contentEnabled) throws Exception {
        assumeFalse(GraphicsEnvironment.isHeadless());
        Modules.save(Map.of(Modules.CONTENT_PREVIEW, contentEnabled));
        SwingUtilities.invokeAndWait(() -> {
            JFrame frame = new JFrame();
            try {
                var stage = new Scene3DStagePanel(model, null, null, Map.of("timeline", rule("fold"), "issues", rule("hide")));
                frame.setContentPane(stage);
                frame.setSize(1200, 800);
                frame.setVisible(true);
                assertNull(find(stage, TimelinePanel.class));
                assertNull(find(stage, StageVizWarningsBar.class));
                var tab = button(stage, UiText.get("sceneMediaUi", "timeline.title"));
                TimelinePanel timeline = null;
                if (contentEnabled) {
                    tab.doClick(0);
                    timeline = find(stage, TimelinePanel.class);
                    assertTrue(timeline.isShowing());
                } else {
                    assertNull(tab);
                }
                assertNull(find(stage, StageVizWarningsBar.class));
                JButton panels = button(stage, UiText.get("themeDock", "panels"));
                assertTrue(panels.isShowing());
                panels.doClick(0);
                var path = MenuSelectionManager.defaultManager().getSelectedPath();
                var menu = (JPopupMenu) path[path.length - 1];
                assertEquals(contentEnabled ? 2 : 1, menu.getComponentCount());
                var restore = descendants(menu).filter(JMenuItem.class::isInstance).map(JMenuItem.class::cast)
                        .filter(i -> UiText.get("sceneMediaUi", "warnings.title").equals(i.getText())).findFirst().orElseThrow();
                MenuSelectionManager.defaultManager().clearSelectedPath();
                restore.doClick(0);
                assertTrue(find(stage, StageVizWarningsBar.class).isShowing());
                assertSame(timeline, find(stage, TimelinePanel.class));
            } finally {
                frame.dispose();
            }
        });
    }

    private static Stream<Component> descendants(Component root) {
        if (!(root instanceof Container c)) return Stream.of(root);
        return Stream.concat(Stream.of(root), Arrays.stream(c.getComponents()).flatMap(Scene3DThemeDockTest::descendants));
    }

    private static <T extends Component> T find(Component root, Class<T> type) {
        return descendants(root).filter(type::isInstance).map(type::cast).findFirst().orElse(null);
    }

    private static JButton button(Component root, String text) {
        return descendants(root).filter(JButton.class::isInstance).map(JButton.class::cast)
                .filter(b -> text.equals(b.getText())).findFirst().orElse(null);
    }
}
