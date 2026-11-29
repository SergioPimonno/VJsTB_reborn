package com.vjstb.ledscheme.service;

import com.vjstb.ledscheme.model.*;
import com.vjstb.ledscheme.store.WorkspaceStore;
import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import static org.junit.jupiter.api.Assertions.*;

/** Two independent fixed-output controllers use distinct output cards of a single backup chassis. */
class MixedControllerBackupTest {
    @Test void twoMctrlsUseSeparateH2CardsForExistingAndNewChains(@TempDir Path dir) {
        var model = new AppModel(new WorkspaceStore(dir.resolve("workspace.json").toFile()));
        var type = model.addCabinetType(new CabinetType());
        model.selectProject(model.addProject("P")); model.selectScene(model.addScene("S"));
        var screen = model.addScreen("Screen", type.getId(), 4, 1, 0, 0); model.selectScreen(screen);
        var fixed = model.addControllerPreset("MCTRL", "", 16, 1000000, 0, false, List.of());
        var chassis = model.addControllerPreset("H2", "", 0, 1000000, 0, false, List.of(
                new SchemaCard("Input", List.of(new CardPort("HDMI", PortDirection.IN, 1))),
                new SchemaCard("Output A", List.of(new CardPort("Ethernet", PortDirection.OUT, 16))),
                new SchemaCard("Output B", List.of(new CardPort("Ethernet", PortDirection.OUT, 16)))));
        var a = model.addControllerToScreen(screen, fixed.getId(), null);
        var b = model.addControllerToScreen(screen, fixed.getId(), null);
        var backup = model.addControllerToScreen(screen, chassis.getId(), null);
        var ids = screen.getCabinets().stream().map(CabinetInstance::getId).toList();
        model.addSignalChain(1, false, List.of(ids.get(0)));
        model.addSignalChain(17, false, List.of(ids.get(1)));
        model.setCardBackupLink(screen, a.getId(), 0, backup.getId(), 0);
        model.setCardBackupLink(screen, b.getId(), 0, backup.getId(), 1);
        assertEquals(33, model.signalChainByPort(screen, 1, false).getBackupPortNumber());
        assertEquals(49, model.signalChainByPort(screen, 17, false).getBackupPortNumber());
        model.addSignalChain(16, false, List.of(ids.get(2)));
        model.addSignalChain(32, false, List.of(ids.get(3)));
        assertEquals(48, model.signalChainByPort(screen, 16, false).getBackupPortNumber());
        assertEquals(64, model.signalChainByPort(screen, 32, false).getBackupPortNumber());
        assertThrows(IllegalArgumentException.class, () -> model.setCardBackupLink(screen, b.getId(), 0, backup.getId(), 0));
        assertEquals(49, model.signalChainByPort(screen, 17, false).getBackupPortNumber());
        assertTrue(model.isPortReservedAsBackup(screen, 33));
        assertTrue(model.isPortReservedAsBackup(screen, 64));
        model.setCardBackupLink(screen, a.getId(), 0, null, null);
        assertNull(model.signalChainByPort(screen, 1, false).getBackupPortNumber());
        assertFalse(model.isPortReservedAsBackup(screen, 33));
        assertEquals(49, model.signalChainByPort(screen, 17, false).getBackupPortNumber());
        model.undo();
        var restored = model.getCurrentScreen();
        assertEquals(33, model.signalChainByPort(restored, 1, false).getBackupPortNumber());
        assertEquals(49, model.signalChainByPort(restored, 17, false).getBackupPortNumber());
    }
}
