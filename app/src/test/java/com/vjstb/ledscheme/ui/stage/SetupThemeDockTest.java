package com.vjstb.ledscheme.ui.stage;

import static org.junit.jupiter.api.Assertions.*;
import static org.junit.jupiter.api.Assumptions.assumeFalse;

import com.vjstb.ledscheme.i18n.UiText;
import com.vjstb.ledscheme.model.CabinetType;
import com.vjstb.ledscheme.service.AppModel;
import com.vjstb.ledscheme.settings.SettingsManager;
import com.vjstb.ledscheme.settings.SettingsStore;
import com.vjstb.ledscheme.store.WorkspaceStore;
import com.vjstb.ledscheme.theme.VisualTheme.PanelOption;
import com.vjstb.ledscheme.ui.UiShellKind;
import java.awt.Component;
import java.awt.Container;
import java.awt.GraphicsEnvironment;
import java.nio.file.Path;
import java.util.Map;
import java.util.function.Predicate;
import javax.swing.*;
import javax.swing.tree.DefaultMutableTreeNode;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.api.io.TempDir;

/** All shells must restore the real tree and retarget the original screen inspector while it is hidden. */
class SetupThemeDockTest {
    private static <T extends Component> T find(Container root, Class<T> type, Predicate<T> matches) {
        for (Component child : root.getComponents()) {
            if (type.isInstance(child) && matches.test(type.cast(child))) return type.cast(child);
            if (child instanceof Container container) {
                T result = find(container, type, matches);
                if (result != null) return result;
            }
        }
        return null;
    }

    private static void restore(JButton panels, String title) {
        panels.doClick(0);
        var path = MenuSelectionManager.defaultManager().getSelectedPath();
        JPopupMenu menu = (JPopupMenu) path[path.length - 1];
        JMenuItem action = find(menu, JMenuItem.class, item -> title.equals(item.getText()));
        assertNotNull(action);
        MenuSelectionManager.defaultManager().clearSelectedPath();
        action.doClick(0);
    }

    @ParameterizedTest @EnumSource(UiShellKind.class)
    void hiddenPanelsRestoreWithCurrentSelection(UiShellKind shell, @TempDir Path dir) throws Exception {
        assumeFalse(GraphicsEnvironment.isHeadless());
        AppModel model = new AppModel(new WorkspaceStore(dir.resolve("ws.json").toFile()));
        CabinetType type = new CabinetType();
        model.addCabinetType(type);
        model.selectProject(model.addProject("Project"));
        model.selectScene(model.addScene("Hall"));
        var first = model.addScreen("First screen", type.getId(), 1, 1, 0, 0);
        var next = model.addScreen("Second screen", type.getId(), 1, 1, 0, 0);
        model.selectScreen(first);
        SettingsManager settings = new SettingsManager(new SettingsStore(dir.resolve("prefs.json").toFile()));
        JFrame frame = new JFrame();
        try {
            SwingUtilities.invokeAndWait(() -> {
                var hidden = new PanelOption(true, true, true, "hide");
                SetupStagePanel stage = new SetupStagePanel(model, settings, Map.of("tree", hidden, "inspector", hidden));
                stage.adaptForShell(shell);
                frame.setContentPane(stage);
                frame.setSize(1000, 650);
                frame.setVisible(true);
                model.selectScreen(next);
            });
            SwingUtilities.invokeAndWait(() -> {
                var panels = find(frame, JButton.class, b -> UiText.get("themeDock", "panels").equals(b.getText()));
                assertTrue(panels.isShowing());
                assertNull(find(frame, JTree.class, tree -> tree.isShowing()));
                restore(panels, UiText.get("stageSetup", "tree.projects"));
                JTree tree = find(frame, JTree.class, JTree::isShowing);
                assertNotNull(tree);
                assertSame(next, ((DefaultMutableTreeNode) tree.getLastSelectedPathComponent()).getUserObject());
                restore(panels, UiText.get("themeDock", "inspector"));
                assertNotNull(find(frame, JTextField.class, f -> f.isShowing() && "Second screen".equals(f.getText())));
                assertSame(next, model.getCurrentScreen());
            });
        } finally {
            SwingUtilities.invokeAndWait(frame::dispose);
        }
    }
}
