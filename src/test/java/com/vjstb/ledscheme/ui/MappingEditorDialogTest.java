package com.vjstb.ledscheme.ui;

import static org.junit.jupiter.api.Assertions.assertEquals;

import com.vjstb.ledscheme.model.ContentMapping;
import com.vjstb.ledscheme.service.AppModel;
import com.vjstb.ledscheme.store.WorkspaceStore;
import java.awt.GraphicsEnvironment;
import java.io.File;
import java.nio.file.Path;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** «Маппинг» М2: редактор маппингов строится на реальной модели (с плоскостями и готовым маппингом), перечитывается
 *  после правок и отмены и не падает; в headless-среде тест пропускается, как остальные GUI-«дымовые». */
class MappingEditorDialogTest {

    @Test
    void dialogBuildsAndFollowsModelChanges(@TempDir Path dir) throws Exception {
        Assumptions.assumeFalse(GraphicsEnvironment.isHeadless());
        AppModel m = new AppModel(new WorkspaceStore(new File(dir.toFile(), "workspace.json")));
        m.selectProject(m.addProject("P"));
        m.selectScene(m.addScene("S"));
        m.addProjectionSurface("A");
        m.addProjectionSurface("B");
        ContentMapping map = m.addFullFrameMapping("M");
        javax.swing.SwingUtilities.invokeAndWait(() -> {
            MappingEditorDialog d = new MappingEditorDialog(null, m, null);
            d.open(map.getId());
            m.updateContentMapping(m.contentMappings().get(0), "Правка",
                    () -> m.contentMappings().get(0).getRects().get(0).setW(0.5));
            d.refresh();
            m.undo();
            d.refresh();
            assertEquals(2, m.contentMappings().get(0).getRects().size());
            assertEquals(1.0, m.contentMappings().get(0).getRects().get(0).getW(), 1e-9);
            d.dispose();
        });
    }
}
