package com.vjstb.ledscheme;

import com.vjstb.ledscheme.model.*;
import com.vjstb.ledscheme.service.AppModel;
import com.vjstb.ledscheme.settings.SettingsManager;
import com.vjstb.ledscheme.settings.SettingsStore;
import com.vjstb.ledscheme.store.WorkspaceStore;
import com.vjstb.ledscheme.ui.stage.SignalStagePanel;
import java.awt.Component;
import java.awt.Container;
import java.awt.GraphicsEnvironment;
import java.awt.event.MouseEvent;
import java.nio.file.Path;
import java.util.List;
import javax.swing.JButton;
import javax.swing.SwingUtilities;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import static org.junit.jupiter.api.Assertions.*;
import static org.junit.jupiter.api.Assumptions.assumeFalse;

/** Удаление цепочки должно возвращать освободившийся порт: иначе автопереход
 *  после рисования незаметно сдвигает всю последующую коммутацию. Проверяем
 *  настоящий клик по кнопке удаления и порт заново построенной цепочки. */
class SignalChainDeletePortTest {
    @Test void redrawUsesDeletedPortAndThenAdvancesAgain(@TempDir Path dir) throws Exception {
        onEdt(() -> {
            var f = new Fixture(dir);
            f.addFixedController();
            var panel = f.panel();
            panel.selectPortByHotkey(2);
            draw(panel, f.cab(0));
            assertEquals(2, f.chain(0).getPortNumber());
            delete(panel, 0);
            assertTrue(f.model.getCurrentScene().getSignalChains().isEmpty());
            draw(panel, f.cab(0));
            assertEquals(2, f.chain(0).getPortNumber());
            draw(panel, f.cab(1));
            assertEquals(3, f.chain(1).getPortNumber());
        });
    }

    @Test void deletionRestoresControllerAndCardIncludingFiberOffsets(@TempDir Path dir) throws Exception {
        onEdt(() -> {
            var f = new Fixture(dir);
            f.addFixedController();
            var chassis = f.model.addControllerPreset("H2", "", 0, 1000, 0, false, List.of(
                    new SchemaCard("Input", List.of(new CardPort("HDMI", PortDirection.IN, 1))),
                    new SchemaCard("Output A", List.of(new CardPort("Ethernet", PortDirection.OUT, 4),
                            new CardPort("Fiber", PortDirection.OUT, 2))),
                    new SchemaCard("Output B", List.of(new CardPort("Ethernet", PortDirection.OUT, 4)))));
            var controller = f.model.addControllerToScreen(f.screen, chassis.getId(), null);
            int offset = f.model.portOffsetOf(f.screen, controller);
            int first = offset + controller.globalPortFor(1, 1);
            int second = offset + controller.globalPortFor(1, 2);
            f.model.addSignalChain(first, false, List.of(f.cab(0)));
            var panel = f.panel();
            panel.selectPortByHotkey(3); // Сейчас выбрана первая карта другого контроллера.
            delete(panel, 0);
            draw(panel, f.cab(0));
            assertEquals(first, f.chain(0).getPortNumber());
            panel.selectPortByHotkey(2);
            draw(panel, f.cab(1));
            assertEquals(second, f.chain(1).getPortNumber(), "Хоткей должен относиться к восстановленной карте");
        });
    }

    @Test void deleteAfterUndoUsesRestoredChainAndPreservesOtherChains(@TempDir Path dir) throws Exception {
        onEdt(() -> {
            var f = new Fixture(dir);
            f.addFixedController();
            var panel = f.panel();
            panel.selectPortByHotkey(1);
            draw(panel, f.cab(0));
            draw(panel, f.cab(1));
            String firstId = f.chain(0).getId();
            String removedId = f.chain(1).getId();
            delete(panel, 1);
            f.model.undo();
            assertEquals(removedId, f.chain(1).getId());
            delete(panel, 1);
            draw(panel, f.cab(1));
            assertEquals(firstId, f.chain(0).getId());
            assertEquals(1, f.chain(0).getPortNumber());
            assertEquals(2, f.chain(1).getPortNumber());
        });
    }

    @Test void deletionFinishesPendingGestureBeforeSelectingFreedPort(@TempDir Path dir) throws Exception {
        onEdt(() -> {
            var f = new Fixture(dir);
            f.addFixedController();
            var panel = f.panel();
            panel.selectPortByHotkey(1);
            draw(panel, f.cab(0));
            panel.chainController().cabinetClicked(f.cab(1)); // Незавершённая новая цепочка на порту 2.
            delete(panel, 0);
            assertFalse(panel.chainController().isChainBuilding());
            assertEquals(2, f.chain(0).getPortNumber());
            draw(panel, f.cab(0));
            assertEquals(1, f.chain(1).getPortNumber());
        });
    }

    private static void onEdt(Runnable test) throws Exception {
        assumeFalse(GraphicsEnvironment.isHeadless(), "Нет дисплея — UI-тест пропущен");
        SwingUtilities.invokeAndWait(test);
    }

    private static void draw(SignalStagePanel panel, String cabinet) {
        panel.chainController().cabinetClicked(cabinet);
        panel.chainController().finish();
    }

    private static void delete(SignalStagePanel panel, int index) {
        var buttons = new java.util.ArrayList<JButton>();
        collectDeleteButtons(panel, buttons);
        assertTrue(buttons.size() > index);
        JButton button = buttons.get(index);
        button.setSize(24, 24);
        for (int event : new int[]{MouseEvent.MOUSE_PRESSED, MouseEvent.MOUSE_RELEASED}) {
            button.dispatchEvent(new MouseEvent(button, event, System.currentTimeMillis(),
                    0, 12, 12, 1, false, MouseEvent.BUTTON1));
        }
    }

    private static void collectDeleteButtons(Component component, List<JButton> result) {
        if (component instanceof JButton b && "deleteChain".equals(b.getName())) result.add(b);
        if (component instanceof Container c)
            for (Component child : c.getComponents()) collectDeleteButtons(child, result);
    }

    private static class Fixture {
        final AppModel model;
        final Screen screen;
        final SettingsManager settings;
        Fixture(Path dir) {
            model = new AppModel(new WorkspaceStore(dir.resolve("workspace.json").toFile()));
            var type = model.addCabinetType(new CabinetType());
            model.selectProject(model.addProject("P"));
            model.selectScene(model.addScene("S"));
            screen = model.addScreen("E", type.getId(), 2, 2, 0, 0);
            model.selectScreen(screen);
            settings = new SettingsManager(new SettingsStore(dir.resolve("settings.json").toFile()));
        }
        void addFixedController() {
            var preset = model.addControllerPreset("MCTRL", "", 4, 1000, 0, false, List.of());
            model.addControllerToScreen(screen, preset.getId(), null);
        }
        SignalStagePanel panel() { return new SignalStagePanel(model, settings); }
        String cab(int index) { return screen.getCabinets().get(index).getId(); }
        SignalChain chain(int index) { return model.getCurrentScene().getSignalChains().get(index); }
    }
}
