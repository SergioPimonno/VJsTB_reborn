package com.vjstb.ledscheme.ui;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.vjstb.ledscheme.model.CabinetType;
import com.vjstb.ledscheme.net.NetCodec;
import com.vjstb.ledscheme.service.AppModel;
import com.vjstb.ledscheme.settings.SettingsManager;
import com.vjstb.ledscheme.settings.SettingsStore;
import com.vjstb.ledscheme.store.WorkspaceStore;
import java.awt.Component;
import java.awt.event.MouseEvent;
import java.nio.file.Path;
import java.util.Map;
import javax.swing.SwingUtilities;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** A click anywhere on a screen card of the Pult look selects that screen, not only a click on its title text. */
class CardClickTest {
    @Test
    void clickOnTheThumbnailSelectsTheScreen(@TempDir Path dir) throws Exception {
        var model = new AppModel(new WorkspaceStore(dir.resolve("w.json").toFile()));
        var settings = new SettingsManager(new SettingsStore(dir.resolve("s.json").toFile()));
        var ctx = new NetShellTest.Fake(model, settings, StageSwitcher.SETUP, StageSwitcher.POWER);
        var second = new com.vjstb.ledscheme.model.Screen[1];
        SwingUtilities.invokeAndWait(() -> {
            var cabinet = new CabinetType();
            cabinet.setName("c"); cabinet.setWidthMm(500); cabinet.setHeightMm(500);
            cabinet.setResolutionWidth(128); cabinet.setResolutionHeight(128);
            model.addCabinetType(cabinet);
            model.selectProject(model.addProject("P"));
            model.selectScene(model.addScene("S"));
            model.selectScreen(model.addScreen("A", cabinet.getId(), 2, 2, 0, 0));
            second[0] = model.addScreen("B", cabinet.getId(), 3, 3, 3000, 0);
        });
        NetNodeHolder h = new NetNodeHolder();
        try (var in = CardClickTest.class.getResourceAsStream("/net/pult.net.json")) {
            h.root = NetCodec.parse(new ObjectMapper().readTree(in));
        }
        var shell = new NetShell(h.root, Map.of());
        SwingUtilities.invokeAndWait(() -> shell.install(ctx));
        // every component under a card carries the click: the last one belongs to the second card
        java.util.List<Component> panels = new java.util.ArrayList<>();
        for (Component c : NetView.flatten(shell.root())) {
            if (c instanceof javax.swing.JPanel && c.getMouseListeners().length > 0) panels.add(c);
        }
        assertNotNull(panels.isEmpty() ? null : panels);
        Component target = panels.get(panels.size() - 1);
        SwingUtilities.invokeAndWait(() -> {
            for (var l : target.getMouseListeners()) {
                l.mouseClicked(new MouseEvent(target, MouseEvent.MOUSE_CLICKED, 0, 0, 2, 2, 1, false, MouseEvent.BUTTON1));
            }
        });
        assertEquals(second[0].getId(), model.getCurrentScreen().getId());
    }

    private static final class NetNodeHolder { com.vjstb.ledscheme.net.NetNode root; }
}
