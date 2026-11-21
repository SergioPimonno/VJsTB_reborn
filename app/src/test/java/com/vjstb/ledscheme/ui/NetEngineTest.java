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
