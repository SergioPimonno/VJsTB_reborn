package com.vjstb.ledscheme;

import com.vjstb.ledscheme.model.CabinetType;
import com.vjstb.ledscheme.model.Screen;
import com.vjstb.ledscheme.service.AppModel;
import com.vjstb.ledscheme.settings.SettingsManager;
import com.vjstb.ledscheme.settings.SettingsStore;
import com.vjstb.ledscheme.store.WorkspaceStore;
import com.vjstb.ledscheme.ui.Palette;
import com.vjstb.ledscheme.ui.stage.PowerStagePanel;
import java.awt.Component;
import java.awt.Container;
import java.awt.GraphicsEnvironment;
import java.nio.file.Path;
import java.util.List;
import javax.swing.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import static org.junit.jupiter.api.Assertions.*;
import static org.junit.jupiter.api.Assumptions.assumeFalse;

/** The actual statistics panel must refresh immediately, respect the threshold and persist controls. */
class PowerPhaseBalanceUiTest {
    private Component named(Component root, String name) {
        if (name.equals(root.getName())) return root;
        if (root instanceof Container c) for (Component child : c.getComponents()) {
            Component result = named(child, name);
            if (result != null) return result;
        }
        return null;
    }

    @Test
    void updatesScreenAndSceneWarningsAndPersistsUiChanges(@TempDir Path dir) throws Exception {
        assumeFalse(GraphicsEnvironment.isHeadless());
        SwingUtilities.invokeAndWait(() -> {
            AppModel model = new AppModel(new WorkspaceStore(dir.resolve("ws.json").toFile()));
            CabinetType type = new CabinetType();
            type.setName("Phase test");
            type.setWidthMm(500); type.setHeightMm(500); type.setPowerConsumptionW(100);
            model.addCabinetType(type);
            model.selectProject(model.addProject("P"));
            model.selectScene(model.addScene("S"));
            Screen screen = model.addScreen("Screen", type.getId(), 3, 1, 0, 0);
            model.selectScreen(screen);
            SettingsStore store = new SettingsStore(dir.resolve("settings.json").toFile());
            SettingsManager settings = new SettingsManager(store);
            PowerStagePanel panel = new PowerStagePanel(model, settings);
            JLabel selected = (JLabel) named(panel, "power.balance.screen");
            JLabel scene = (JLabel) named(panel, "power.balance.scene");
            JCheckBox enabled = (JCheckBox) named(panel, "power.balance.enabled");
            JSpinner threshold = (JSpinner) named(panel, "power.balance.threshold");
            assertNotNull(selected);
            assertFalse(selected.getText().contains("NaN"));
            assertNotEquals(Palette.WARN, selected.getForeground());
            model.addPowerChain(1, List.of(screen.cabinetAt(0, 0).getId()));
            assertEquals(Palette.WARN, selected.getForeground());
            assertEquals(Palette.WARN, scene.getForeground());
            assertTrue(selected.getText().contains("200"));
            threshold.setValue(200.0);
            assertNotEquals(Palette.WARN, selected.getForeground(), "Equality must not warn");
            threshold.setValue(10.0);
            assertEquals(Palette.WARN, selected.getForeground());
            enabled.doClick();
            assertFalse(selected.isVisible());
            assertFalse(scene.isVisible());
            assertFalse(threshold.isEnabled());
            assertFalse(new SettingsManager(store).activeProfile().isPhaseImbalanceEnabled());
            enabled.doClick();
            model.addPowerChain(2, List.of(screen.cabinetAt(1, 0).getId()));
            model.addPowerChain(3, List.of(screen.cabinetAt(2, 0).getId()));
            assertNotEquals(Palette.WARN, selected.getForeground());
            assertNotEquals(Palette.WARN, scene.getForeground());
        });
    }
}
