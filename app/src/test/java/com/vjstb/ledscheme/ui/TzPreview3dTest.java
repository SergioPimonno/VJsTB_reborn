package com.vjstb.ledscheme.ui;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.vjstb.ledscheme.model.CabinetType;
import com.vjstb.ledscheme.service.AppModel;
import com.vjstb.ledscheme.service.tz.TzShotProvider;
import com.vjstb.ledscheme.store.WorkspaceStore;
import com.vjstb.ledscheme.ui.stage.Scene3DStagePanel;
import java.awt.GraphicsEnvironment;
import java.awt.image.BufferedImage;
import java.io.File;
import java.nio.file.Path;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Блок «Превью 3D-сцены» в ТЗ на контент: панель этапа «3D-сцена» регистрируется провайдером кадров, и из НЕ-EDT потока
 * (как из окна редактора ТЗ) получается настоящий offscreen-кадр GL заданного размера, не чёрный. На машине без GL тест
 * пропускается; это единственная проверка реального GL-рендера в наборе.
 */
class TzPreview3dTest {

    @Test
    void projectionOnlySceneCanRenderBeforeOpening3dWithoutCreatingALayout(@TempDir Path dir) throws Exception {
        Assumptions.assumeFalse(GraphicsEnvironment.isHeadless());
        AppModel model = new AppModel(new WorkspaceStore(dir.resolve("workspace.json").toFile()));
        model.selectProject(model.addProject("Brief")); model.selectScene(model.addScene("TVs"));
        model.addProjectionSurface("TV");
        assertTrue(model.getCurrentScene().getStageVizLayouts().isEmpty());
        javax.swing.SwingUtilities.invokeAndWait(() -> new Scene3DStagePanel(model, null, s -> { }));
        BufferedImage image;
        try { image = TzShotProvider.Registry.current().render("", false, 0, 320, 180); }
        catch (IllegalStateException ex) {
            assertTrue(ex.getMessage().contains("GL") || ex.getMessage().contains("OpenGL"), "Unexpected render failure: " + ex.getMessage());
            Assumptions.assumeTrue(false, ex.getMessage()); return;
        }
        assertNotNull(image); assertEquals(320, image.getWidth());
        assertTrue(model.getCurrentScene().getStageVizLayouts().isEmpty(), "Rendering a brief must not modify the project");
    }

    @Test
    void shotProviderRendersARealFrameFromAWorkerThread(@TempDir Path dir) throws Exception {
        Assumptions.assumeFalse(GraphicsEnvironment.isHeadless());
        AppModel m = new AppModel(new WorkspaceStore(new File(dir.toFile(), "workspace.json")));
        m.selectProject(m.addProject("P"));
        m.selectScene(m.addScene("S"));
        CabinetType ct = new CabinetType();
        ct.setName("T");
        ct.setWidthMm(500);
        ct.setHeightMm(500);
        ct.setResolutionWidth(128);
        ct.setResolutionHeight(128);
        CabinetType type = m.addCabinetType(ct);
        com.vjstb.ledscheme.model.Screen scr = m.addScreen("Экран", type.getId(), 3, 4, 0, 0);
        com.vjstb.ledscheme.model.StageVizLayout layout = m.addStageVizLayout("Раскладка");
        layout.getPlacements().add(new com.vjstb.ledscheme.model.StageVizPlacement(scr.getId(), 0, 0, 0, 0));
        javax.swing.SwingUtilities.invokeAndWait(() -> new Scene3DStagePanel(m, null, s -> {
        }));
        TzShotProvider p = TzShotProvider.Registry.current();
        assertNotNull(p);
        BufferedImage img;
        try {
            img = p.render("", false, 0, 320, 180);
        } catch (IllegalStateException e) {
            Assumptions.assumeTrue(false, "GL недоступен: " + e.getMessage());
            return;
        }
        assertEquals(320, img.getWidth());
        assertEquals(180, img.getHeight());
        boolean varied = false;
        int first = img.getRGB(0, 0);
        for (int x = 0; x < img.getWidth() && !varied; x += 7) {
            for (int y = 0; y < img.getHeight() && !varied; y += 7) {
                varied = img.getRGB(x, y) != first;
            }
        }
        assertTrue(varied, "в кадре есть сцена, а не один цвет");
    }
}
