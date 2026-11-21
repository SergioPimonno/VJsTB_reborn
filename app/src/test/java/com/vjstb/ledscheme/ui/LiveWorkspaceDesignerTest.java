package com.vjstb.ledscheme.ui;

import com.vjstb.ledscheme.model.CabinetType;
import com.vjstb.ledscheme.service.AppModel;
import com.vjstb.ledscheme.settings.SettingsManager;
import com.vjstb.ledscheme.settings.SettingsStore;
import com.vjstb.ledscheme.store.WorkspaceStore;
import java.awt.Component;
import java.awt.Container;
import java.awt.GraphicsEnvironment;
import java.nio.file.Path;
import java.util.Map;
import javax.swing.AbstractButton;
import javax.swing.JTabbedPane;
import javax.swing.SwingUtilities;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import static org.junit.jupiter.api.Assertions.*;
import static org.junit.jupiter.api.Assumptions.assumeFalse;

/** The editor must see actual nested stage controls in each native shell, even without a workspace grid. */
class LiveWorkspaceDesignerTest {
    @Test void opensOnTheRealStageAndDiscoversIndividualButtonsInEveryShell(@TempDir Path dir) throws Exception {
        assumeFalse(GraphicsEnvironment.isHeadless());
        String previousData = System.getProperty("ave.data");
        System.setProperty("ave.data", dir.resolve("profile").toString());
        StartupTheme.reload();
        try {
        for (UiShellKind shell : UiShellKind.values()) {
            SwingUtilities.invokeAndWait(() -> {
                var model = new AppModel(new WorkspaceStore(dir.resolve(shell.id() + "-project.json").toFile()));
                var type = new CabinetType();
                type.setName("LED " + shell.id());
                model.addCabinetType(type);
                model.selectProject(model.addProject("Demo"));
                model.selectScene(model.addScene("Stage"));
                model.selectScreen(model.addScreen("Main", type.getId(), 2, 3, 0, 0));
                var settings = new SettingsManager(new SettingsStore(dir.resolve(shell.id() + "-prefs.json").toFile()));
                settings.setUiShell(shell.id());
                var frame = new MainFrame(model, settings);
                try {
                    frame.setAutoRequestFocus(false);
                    frame.setLocation(-12000, -12000);
                    frame.setVisible(true);
                    frame.validate();
                    assertEquals(shell.id(), frame.getRootPane().getClientProperty("ave.theme.shell"));
                    var items = ThemeElementCatalog.scan(frame);
                    long buttons = items.stream().filter(i -> i.component() instanceof AbstractButton).count();
                    assertTrue(buttons > 4, shell + ": selectable buttons = " + buttons);
                    assertTrue(items.stream().anyMatch(i -> i.component() instanceof AbstractButton
                            && belongsToStage(i.component())), shell + ": no selectable button inside a stage");
                    var designer = new ThemeElementDesigner(ThemeDraft.initial(null),frame);
                    assertTrue(designer.getComponentCount()>0);
                    frame.gotoStage(StageSwitcher.POWER);
                    frame.validate();
                    assertEquals(StageSwitcher.POWER, frame.designerStage());
                    assertTrue(ThemeElementCatalog.scan(frame).stream().anyMatch(i -> belongsToStage(i.component())
                            && i.component() instanceof AbstractButton), shell + ": power stage buttons");
                } finally {
                    frame.dispose();
                }
            });
        }
        } finally {
            if (previousData == null) System.clearProperty("ave.data"); else System.setProperty("ave.data", previousData);
            StartupTheme.reload();
        }
    }

    private static boolean belongsToStage(Component component) {
        for (Container c = component.getParent(); c != null; c = c.getParent()) {
            if (c instanceof StagePanel) return true;
        }
        return false;
    }
}
