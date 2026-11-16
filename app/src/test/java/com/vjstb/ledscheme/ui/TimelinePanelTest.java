package com.vjstb.ledscheme.ui;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.vjstb.ledscheme.model.ContentCanvas;
import com.vjstb.ledscheme.model.ContentLayer;
import com.vjstb.ledscheme.service.AppModel;
import com.vjstb.ledscheme.store.WorkspaceStore;
import java.awt.GraphicsEnvironment;
import java.io.File;
import java.nio.file.Path;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** Таймлайн контента: панель строится на модели со слоями, сворачивается, время ограничено длиной таймлайна и сообщается
 *  наружу; длина таймлайна меняется в пределах 1–60 с. В headless-среде пропускается. */
class TimelinePanelTest {

    @Test
    void timeIsClampedReportedAndPanelCollapses(@TempDir Path dir) throws Exception {
        Assumptions.assumeFalse(GraphicsEnvironment.isHeadless());
        AppModel m = new AppModel(new WorkspaceStore(new File(dir.toFile(), "workspace.json")));
        m.selectProject(m.addProject("P"));
        m.selectScene(m.addScene("S"));
        ContentCanvas c = m.addCanvas("C", 100, 100);
        ContentLayer l = m.addContentLayer("x.png", c.getId());
        double[] last = {-1};
        javax.swing.SwingUtilities.invokeAndWait(() -> {
            TimelinePanel tl = new TimelinePanel(m, () -> c, t -> last[0] = t);
            tl.setSize(900, 200);
            tl.setTime(12.5);
            assertEquals(12.5, last[0], 1e-9);
            tl.setTime(500);
            assertEquals(30, last[0], 1e-9, "время не выходит за длину таймлайна (по умолчанию 30 с)");
            m.setTimelineDurationSec(1000);
            assertEquals(60, m.getCurrentScene().getTimelineDurationSec(), "длина таймлайна — не больше 60 с");
            assertTrue(tl.isExpanded(), "по умолчанию открыта");
            tl.setExpanded(false);
            assertFalse(tl.isExpanded());
            tl.refresh();
            assertEquals(l.getId(), m.contentLayers().get(0).getId());
        });
    }
}
