package com.vjstb.ledscheme.ui;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.vjstb.ledscheme.net.NetCodec;
import com.vjstb.ledscheme.net.NetNode;
import com.vjstb.ledscheme.service.AppModel;
import com.vjstb.ledscheme.settings.SettingsManager;
import com.vjstb.ledscheme.settings.SettingsStore;
import com.vjstb.ledscheme.store.WorkspaceStore;
import java.nio.file.Path;
import java.util.Map;
import javax.swing.SwingUtilities;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** A native engine placed as a node: the scene canvas is built by the shell and tuned by the node's options. */
class NetEngineTest {
    private static NetNode net(String json) throws Exception {
        return NetCodec.parse(new ObjectMapper().readTree(json));
    }

    @Test
    void theSceneCanvasSitsInTheNetwork(@TempDir Path dir) throws Exception {
        var model = new AppModel(new WorkspaceStore(dir.resolve("w.json").toFile()));
        var settings = new SettingsManager(new SettingsStore(dir.resolve("s.json").toFile()));
        var ctx = new NetShellTest.Fake(model, settings, StageSwitcher.SETUP);
        var shell = new NetShell(net("{\"type\":\"column\",\"children\":[{\"type\":\"engine\",\"params\":{\"ref\":\"scene\",\"view\":\"power\",\"compact\":true,\"grow\":1}}]}"), Map.of());
        SwingUtilities.invokeAndWait(() -> shell.install(ctx));
        assertTrue(NetView.flatten(shell.root()).stream().anyMatch(SceneCanvasPanel.class::isInstance), "the engine is in the tree");
    }

    @Test
    void theSchemeCanvasSitsInTheNetwork(@TempDir Path dir) throws Exception {
        var model = new AppModel(new WorkspaceStore(dir.resolve("w.json").toFile()));
        var settings = new SettingsManager(new SettingsStore(dir.resolve("s.json").toFile()));
        var ctx = new NetShellTest.Fake(model, settings, StageSwitcher.SETUP);
        var shell = new NetShell(net("{\"type\":\"column\",\"children\":[{\"type\":\"engine\",\"params\":{\"ref\":\"schema\",\"view\":\"power\"}}]}"), Map.of());
        SwingUtilities.invokeAndWait(() -> shell.install(ctx));
        assertTrue(NetView.flatten(shell.root()).stream().anyMatch(SchemaCanvasPanel.class::isInstance));
    }

    @Test
    void theNetworkCanvasSitsInTheNetwork(@TempDir Path dir) throws Exception {
        var model = new AppModel(new WorkspaceStore(dir.resolve("w.json").toFile()));
        var settings = new SettingsManager(new SettingsStore(dir.resolve("s.json").toFile()));
        var ctx = new NetShellTest.Fake(model, settings, StageSwitcher.SETUP);
        var shell = new NetShell(net("{\"type\":\"column\",\"children\":[{\"type\":\"engine\",\"params\":{\"ref\":\"network\"}}]}"), Map.of());
        SwingUtilities.invokeAndWait(() -> shell.install(ctx));
        assertTrue(NetView.flatten(shell.root()).stream().anyMatch(NetworkCanvasPanel.class::isInstance));
    }

    @Test
    void theMaskEditorAndTheViewerAreNodesToo(@TempDir Path dir) throws Exception {
        var model = new AppModel(new WorkspaceStore(dir.resolve("w.json").toFile()));
        var settings = new SettingsManager(new SettingsStore(dir.resolve("s.json").toFile()));
        var ctx = new NetShellTest.Fake(model, settings, StageSwitcher.SETUP);
        var shell = new NetShell(net("{\"type\":\"column\",\"children\":[{\"type\":\"engine\",\"params\":{\"ref\":\"maskCanvas\"}},{\"type\":\"engine\",\"params\":{\"ref\":\"viewer3d\"}}]}"), Map.of());
        SwingUtilities.invokeAndWait(() -> shell.install(ctx));
        var all = NetView.flatten(shell.root());
        assertTrue(all.stream().anyMatch(CanvasEditorPanel.class::isInstance), "mask editor");
        assertTrue(all.stream().anyMatch(StageViz3DPanel.class::isInstance), "3D viewer");
    }

    @Test
    void theFrontViewPaintsScreensAndSelectsOnClick(@TempDir Path dir) throws Exception {
        var model = new AppModel(new WorkspaceStore(dir.resolve("w.json").toFile()));
        var settings = new SettingsManager(new SettingsStore(dir.resolve("s.json").toFile()));
        var ctx = new NetShellTest.Fake(model, settings, StageSwitcher.SETUP);
        SwingUtilities.invokeAndWait(() -> {
            var cabinet = new com.vjstb.ledscheme.model.CabinetType();
            cabinet.setName("c"); cabinet.setWidthMm(500); cabinet.setHeightMm(500);
            cabinet.setResolutionWidth(128); cabinet.setResolutionHeight(128);
            model.addCabinetType(cabinet);
            model.selectProject(model.addProject("P"));
            model.selectScene(model.addScene("S"));
            model.addScreen("A", cabinet.getId(), 2, 2, 0, 0);
            model.addScreen("B", cabinet.getId(), 2, 2, 2000, 0);
        });
        var shell = new NetShell(net("{\"type\":\"column\",\"children\":[{\"type\":\"engine\",\"params\":{\"ref\":\"frontView\"}}]}"), Map.of());
        SwingUtilities.invokeAndWait(() -> shell.install(ctx));
        var view = (FrontViewPanel) NetView.flatten(shell.root()).stream().filter(FrontViewPanel.class::isInstance).findFirst().orElseThrow();
        SwingUtilities.invokeAndWait(() -> {
            view.setSize(400, 172);
            var img = new java.awt.image.BufferedImage(400, 172, java.awt.image.BufferedImage.TYPE_INT_ARGB);
            var g = img.createGraphics();
            g.setColor(java.awt.Color.WHITE);
            view.setForeground(java.awt.Color.WHITE);
            view.paint(g);
            g.dispose();
            boolean drawn = false;
            for (int x = 0; x < 400 && !drawn; x++) for (int y = 0; y < 172; y++) if ((img.getRGB(x, y) >>> 24) != 0) { drawn = true; break; }
            assertTrue(drawn, "something was painted");
            view.dispatchEvent(new java.awt.event.MouseEvent(view, java.awt.event.MouseEvent.MOUSE_PRESSED, 0, 0, 300, 100, 1, false));
        });
        assertEquals("B", model.getCurrentScreen().getName(), "a click on the right screen selects it");
    }

    @Test
    void theCodecChecksTheOptions() throws Exception {
        net("{\"type\":\"engine\",\"params\":{\"ref\":\"scene\",\"view\":\"signal\",\"screens\":\"item.id\"}}");
        try {
            net("{\"type\":\"engine\",\"params\":{\"ref\":\"scene\",\"view\":\"nope\"}}");
            throw new AssertionError("an unknown view must be refused");
        } catch (java.io.IOException expected) {
            assertEquals(true, expected.getMessage().contains("view"));
        }
    }
}
