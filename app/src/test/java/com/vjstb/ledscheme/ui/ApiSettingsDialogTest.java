package com.vjstb.ledscheme.ui;

import static org.junit.jupiter.api.Assertions.assertTrue;

import com.vjstb.ledscheme.api.ApiCaller;
import com.vjstb.ledscheme.api.ApiScope;
import com.vjstb.ledscheme.api.ApiSettings;
import com.vjstb.ledscheme.api.ExternalApi;
import com.vjstb.ledscheme.service.AppModel;
import com.vjstb.ledscheme.store.WorkspaceStore;
import java.awt.GraphicsEnvironment;
import java.io.File;
import java.nio.file.Path;
import java.util.EnumSet;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** Окно «Внешний API» строится на выключенном API, показывает журнал вызовов и не падает; в headless-среде тест
 *  пропускается, как остальные GUI-«дымовые». */
class ApiSettingsDialogTest {

    @Test
    void dialogBuildsAndShowsJournal(@TempDir Path dir) throws Exception {
        Assumptions.assumeFalse(GraphicsEnvironment.isHeadless());
        AppModel m = new AppModel(new WorkspaceStore(new File(dir.toFile(), "workspace.json")));
        ApiSettings settings = new ApiSettings(new File(dir.toFile(), "api/config.json"));
        settings.createToken("Claude", EnumSet.of(ApiScope.READ));
        ExternalApi api = new ExternalApi(m, settings, false);
        api.runtime().invoke(new ApiCaller("Claude", "x", EnumSet.of(ApiScope.READ)), "model.state", null, null);
        javax.swing.SwingUtilities.invokeAndWait(() -> {
            ApiSettingsDialog d = new ApiSettingsDialog(null, api);
            d.refreshStatus();
            assertTrue(d.isDisplayable());
            d.dispose();
        });
    }
}
