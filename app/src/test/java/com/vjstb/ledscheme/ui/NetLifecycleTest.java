package com.vjstb.ledscheme.ui;

import static org.junit.jupiter.api.Assertions.*;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.vjstb.ledscheme.net.NetCodec;
import com.vjstb.ledscheme.service.AppModel;
import com.vjstb.ledscheme.settings.SettingsManager;
import com.vjstb.ledscheme.settings.SettingsStore;
import com.vjstb.ledscheme.store.WorkspaceStore;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import javax.swing.SwingUtilities;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** Rebuilding a theme after module changes must release engine subscriptions and keep one resize listener. */
class NetLifecycleTest {
    private static int listeners(Object owner) throws Exception {
        var field = owner.getClass().getDeclaredField("listeners"); field.setAccessible(true);
        return ((List<?>) field.get(owner)).size();
    }

    @Test void repeatedThemeRebuildDoesNotAccumulateListeners(@TempDir Path dir) throws Exception {
        var model = new AppModel(new WorkspaceStore(dir.resolve("workspace.json").toFile()));
        var settings = new SettingsManager(new SettingsStore(dir.resolve("settings.json").toFile()));
        var net = NetCodec.parse(new ObjectMapper().readTree("""
                {"type":"column","children":[{"type":"engine","params":{"ref":"scene"}},
                  {"type":"engine","params":{"ref":"network"}},{"type":"engine","params":{"ref":"maskCanvas"}}]}
                """));
        SwingUtilities.invokeAndWait(() -> {
            try {
                var ctx = new NetShellTest.Fake(model, settings, StageSwitcher.SETUP);
                var shell = new NetShell(net, Map.of()); shell.install(ctx);
                int modelCount = listeners(model), settingsCount = listeners(settings);
                int resizeCount = ctx.frame().getComponentListeners().length;
                for (int i = 0; i < 20; i++) shell.modulesChanged();
                assertEquals(modelCount, listeners(model));
                assertEquals(settingsCount, listeners(settings));
                assertEquals(resizeCount, ctx.frame().getComponentListeners().length);
            } catch (Exception ex) { throw new RuntimeException(ex); }
        });
    }
}
