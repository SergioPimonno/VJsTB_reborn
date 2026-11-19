package com.vjstb.ledscheme.ui;

import com.vjstb.ledscheme.service.AppModel;
import com.vjstb.ledscheme.store.WorkspaceStore;
import java.awt.GraphicsEnvironment;
import java.nio.file.Path;
import javax.swing.SwingUtilities;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import static org.junit.jupiter.api.Assertions.*;
import static org.junit.jupiter.api.Assumptions.assumeFalse;

/** Окно должно открываться без сети/проекта, а проверка доступности ждать реального каталога. */
class OneCIntegrationDialogTest {
    @Test void canPrepareDemoWithoutNetworkButCannotClaimAvailability(@TempDir Path dir) throws Exception {
        assumeFalse(GraphicsEnvironment.isHeadless());
        SwingUtilities.invokeAndWait(() -> {
            AppModel model = new AppModel(new WorkspaceStore(dir.resolve("workspace.json").toFile()));
            OneCIntegrationDialog dialog = new OneCIntegrationDialog(null, model, dir.resolve("map.json"));
            try {
                assertFalse(dialog.checkingEnabledForTest());
                dialog.loadDemoForTest();
                assertEquals(3, dialog.demandCountForTest());
                assertEquals("2026-12-01T06:00:00Z", dialog.selectedPeriodForTest().from());
                assertEquals("2026-12-03T15:00:00Z", dialog.selectedPeriodForTest().to());
                assertFalse(dialog.checkingEnabledForTest());
            } finally { dialog.dispose(); }
        });
    }
}
