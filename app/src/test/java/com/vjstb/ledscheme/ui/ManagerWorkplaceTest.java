package com.vjstb.ledscheme.ui;

import com.vjstb.ledscheme.model.CabinetType;
import com.vjstb.ledscheme.service.AppModel;
import com.vjstb.ledscheme.service.Modules;
import com.vjstb.ledscheme.settings.SettingsManager;
import com.vjstb.ledscheme.settings.SettingsStore;
import com.vjstb.ledscheme.store.WorkspaceStore;
import java.awt.*;
import java.nio.file.Path;
import java.util.List;
import java.util.ArrayList;
import java.util.concurrent.atomic.AtomicReference;
import javax.swing.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import static org.junit.jupiter.api.Assertions.*;
import static org.junit.jupiter.api.Assumptions.assumeFalse;

/** Manager requests: show every effective cabinet type, use existing calculators, and remove engineer-only export. */
class ManagerWorkplaceTest {
    private static Component named(Container root, String name) {
        for (Component child : root.getComponents()) {
            if (name.equals(child.getName())) return child;
            if (child instanceof Container container) {
                Component found = named(container, name);
                if (found != null) return found;
            }
        }
        return null;
    }
    private static final class Stage extends JPanel implements StagePanel {
        private final String id;
        Stage(String id) { this.id = id; }
        @Override public String stageId() { return id; }
    }

    @Test void managerCommandsIncludeTransportAndExcludeNova(@TempDir Path dir) {
        String old = System.getProperty("ave.product");
        String oldAddons = System.getProperty("ave.addons.dir");
        try {
            System.setProperty("ave.product", "avm");
            // The user's installed company addon must not affect this no-addon fixture.
            System.setProperty("ave.addons.dir", dir.resolve("empty-addons").toString());
            var model = new AppModel(new WorkspaceStore(dir.resolve("ws.json").toFile()));
            var settings = new SettingsManager(new SettingsStore(dir.resolve("settings.json").toFile()));
            var commands = AppCommands.build(null, model, settings, s -> {}, List.of(StageSwitcher.SETUP));
            assertTrue(commands.stream().anyMatch(c -> c.id().equals("vehicle")));
            assertFalse(commands.stream().anyMatch(c -> c.id().equals("novalct")));
            assertTrue(commands.stream().anyMatch(c -> c.id().equals("brief")));
            assertTrue(commands.stream().anyMatch(c -> c.id().equals("montage")));
            assertFalse(commands.stream().anyMatch(c -> c.id().equals("addon.company_equipment")));
        } finally {
            if (old == null) System.clearProperty("ave.product"); else System.setProperty("ave.product", old);
            if (oldAddons == null) System.clearProperty("ave.addons.dir"); else System.setProperty("ave.addons.dir", oldAddons);
            Modules.reload();
        }
    }

    @Test void allTypesStayVisibleAndToolsUseAvailableCommands(@TempDir Path dir) throws Exception {
        assumeFalse(GraphicsEnvironment.isHeadless());
        SwingUtilities.invokeAndWait(() -> {
            var model = new AppModel(new WorkspaceStore(dir.resolve("ws.json").toFile()));
            var settings = new SettingsManager(new SettingsStore(dir.resolve("settings.json").toFile()));
            CabinetType a = new CabinetType(); a.setName("Base"); a.setWeightKg(10);
            CabinetType b = new CabinetType(); b.setName("Half"); b.setWeightKg(5);
            model.addCabinetType(a); model.addCabinetType(b);
            model.selectProject(model.addProject("P"));
            model.selectScene(model.addScene("S"));
            var screen = model.addScreen("Mixed", a.getId(), 3, 1, 0, 0);
            screen.getCabinets().get(1).setCabinetTypeId(b.getId());
            screen.getCabinets().get(2).setHidden(true);
            model.selectScreen(screen);
            JFrame frame = new JFrame();
            JPanel top = new JPanel(), south = new JPanel();
            List<StagePanel> panels = List.of(new Stage(StageSwitcher.SETUP), new Stage(StageSwitcher.OUTPUT),
                    new Stage(StageSwitcher.LIBRARIES));
            List<String> calculators = new ArrayList<>();
            AtomicReference<String> active = new AtomicReference<>();
            ManagerShell shell = new ManagerShell();
            List<AppCommands.Command> toolCommands = new ArrayList<>();
            for (String id : List.of("vehicle", "brief", "montage", "addon.company_equipment"))
                toolCommands.add(new AppCommands.Command(id, id, "Tools", null, () -> calculators.add(id)));
            try {
                shell.install(new UiShell.Context() {
                    public Container frame() { return frame.getContentPane(); }
                    public JPanel topBar() { return top; }
                    public JPanel southBar() { return south; }
                    public List<StagePanel> panels() { return panels; }
                    public SettingsManager settings() { return settings; }
                    public AppModel model() { return model; }
                    public List<AppCommands.Command> commands() { return toolCommands; }
                    public void openPalette() {}
                    public void hideTopBar() {}
                    public void activate(String stage) { active.set(stage); }
                    public void activatePanel(StagePanel panel) {}
                    public StagePanel createExtra(String stage) { return null; }
                });
                JTable table = (JTable) named(frame, "managerCabinetTypes");
                assertNotNull(table);
                assertEquals(2, table.getRowCount());
                assertEquals(1, table.getValueAt(0, 1));
                assertEquals(1, table.getValueAt(1, 1));
                assertEquals("Base", table.getValueAt(0, 0));
                assertEquals("Half", table.getValueAt(1, 0));
                for (String mode : List.of("structure", "floor", "rigging"))
                    assertNull(named(frame, "managerCalculator." + mode));
                for (String id : List.of("vehicle", "brief", "montage", "addon.company_equipment"))
                    ((JButton) named(frame, "managerCommand." + id)).doClick();
                assertEquals(List.of("vehicle", "brief", "montage", "addon.company_equipment"), calculators);
                toolCommands.removeIf(c -> c.id().startsWith("addon."));
                shell.modulesChanged();
                assertNull(named(frame, "managerCommand.addon.company_equipment"));
                assertEquals(StageSwitcher.SETUP, active.get());
                shell.showStage(StageSwitcher.LIBRARIES);
                assertEquals(StageSwitcher.LIBRARIES, active.get());
                // A single type must keep its name as well as quantity.
                screen.getCabinets().get(1).setHidden(true);
                frame.addNotify();
                assertEquals(1, table.getRowCount());
                assertEquals("Base", table.getValueAt(0, 0));
            } finally { frame.dispose(); }
        });
    }
}
