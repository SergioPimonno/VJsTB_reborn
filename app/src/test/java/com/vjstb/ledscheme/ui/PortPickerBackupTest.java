package com.vjstb.ledscheme.ui;

import com.vjstb.ledscheme.model.*;
import com.vjstb.ledscheme.service.AppModel;
import com.vjstb.ledscheme.store.WorkspaceStore;
import java.awt.event.MouseEvent;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import javax.swing.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import static org.junit.jupiter.api.Assertions.*;

/** A fixed-output controller and a chassis with one card must both expose the backup gesture. */
class PortPickerBackupTest {
    @Test void everyEthernetPoolHasClickableHeader(@TempDir Path dir) throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            var model = new AppModel(new WorkspaceStore(dir.resolve("workspace.json").toFile()));
            var type = model.addCabinetType(new CabinetType());
            model.selectProject(model.addProject("P")); model.selectScene(model.addScene("S"));
            var screen = model.addScreen("Screen", type.getId(), 1, 1, 0, 0); model.selectScreen(screen);
            var fixed = model.addControllerPreset("MCTRL", "", 16, 1000000, 0, false, List.of());
            var modular = model.addControllerPreset("H2", "", 0, 1000000, 0, false, List.of(
                    new SchemaCard("Input", List.of(new CardPort("HDMI", PortDirection.IN, 1))),
                    new SchemaCard("Output", List.of(new CardPort("Ethernet", PortDirection.OUT, 16)))));
            var main = model.addControllerToScreen(screen, fixed.getId(), null);
            var backup = model.addControllerToScreen(screen, modular.getId(), null);
            List<Integer> right = new ArrayList<>(), left = new ArrayList<>();
            var picker = new PortPickerPanel(model, new PortPickerPanel.PortListener() {
                public void onPortSelected(int p) { fail("Header selected an individual port"); }
                public void onPortBackupLinkRequested(int p) { fail("Header opened a port editor"); }
                public void onCardHeaderRightClick(int p) { right.add(p); }
                public void onCardHeaderLeftClick(int p) { left.add(p); }
            });
            for (var controller : List.of(main, backup)) {
                picker.rebuild(null, controller, controller.getId(), 0);
                JLabel header = (JLabel) picker.getComponent(0);
                assertEquals("controllerPool.0", header.getName());
                assertNotNull(header.getBorder());
                assertFalse(header.getText().isBlank());
                for (int button : new int[]{MouseEvent.BUTTON3, MouseEvent.BUTTON1})
                    header.dispatchEvent(new MouseEvent(header, MouseEvent.MOUSE_PRESSED,
                            System.currentTimeMillis(), 0, 5, 5, 1, false, button));
            }
            assertEquals(List.of(0, 0), right);
            assertEquals(List.of(0, 0), left);
        });
    }
}
