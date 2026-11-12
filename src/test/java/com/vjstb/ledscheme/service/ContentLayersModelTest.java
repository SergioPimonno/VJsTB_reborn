package com.vjstb.ledscheme.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.vjstb.ledscheme.model.ContentCanvas;
import com.vjstb.ledscheme.model.ContentLayer;
import com.vjstb.ledscheme.model.ProjectionSurface;
import com.vjstb.ledscheme.model.Scene;
import com.vjstb.ledscheme.store.WorkspaceStore;
import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.io.File;
import java.nio.file.Path;
import javax.imageio.ImageIO;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** «Маппинг» (v3.0): слои контента в модели — порядок, отмена Ctrl+Z, уборка слоёв при удалении канваса, совместимость
 *  JSON (проект без поля читается) и кадр экрана/плоскости, собранный через {@link AppModel#contentFrame}. */
class ContentLayersModelTest {

    private static AppModel model(Path dir) {
        AppModel m = new AppModel(new WorkspaceStore(new File(dir.toFile(), "workspace.json")));
        m.selectProject(m.addProject("P"));
        m.selectScene(m.addScene("S"));
        return m;
    }

    private static File png(Path dir, String name, int argb) throws Exception {
        BufferedImage img = new BufferedImage(8, 8, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = img.createGraphics();
        g.setComposite(java.awt.AlphaComposite.Src);
        g.setColor(new Color(argb, true));
        g.fillRect(0, 0, 8, 8);
        g.dispose();
        File f = dir.resolve(name).toFile();
        ImageIO.write(img, "png", f);
        return f;
    }

    @Test
    void layersAreAddedOnTopReorderedAndUndone(@TempDir Path dir) throws Exception {
        AppModel m = model(dir);
        ContentCanvas c = m.addCanvas("C", 1920, 1080);
        ContentLayer a = m.addContentLayer(png(dir, "a.png", 0xFFFF0000).getPath(), c.getId());
        ContentLayer b = m.addContentLayer(png(dir, "b.png", 0xFF0000FF).getPath(), c.getId());
        assertEquals("a", a.getName());
        assertEquals(b, m.contentLayers().get(1), "новый слой — верхний (последний в списке)");
        m.moveContentLayer(b, -1);
        assertEquals(b, m.contentLayers().get(0));
        m.undo(); // отмена заменяет слои копиями — сравниваем по id
        assertEquals(a.getId(), m.contentLayers().get(0).getId(), "порядок возвращается отменой");
        ContentLayer first = m.contentLayers().get(0);
        m.updateContentLayer(first, "Непрозрачность", () -> first.setOpacity(30));
        assertEquals(30, m.contentLayers().get(0).getOpacity());
        m.undo();
        assertEquals(100, m.contentLayers().get(0).getOpacity());
        m.deleteContentLayer(m.contentLayers().get(0));
        assertEquals(1, m.contentLayers().size());
        m.undo();
        assertEquals(2, m.contentLayers().size());
    }

    @Test
    void deletingACanvasRemovesItsLayersAndUndoBringsThemBack(@TempDir Path dir) throws Exception {
        AppModel m = model(dir);
        ContentCanvas keep = m.addCanvas("K", 100, 100);
        ContentCanvas gone = m.addCanvas("G", 100, 100);
        m.addContentLayer(png(dir, "a.png", 0xFFFF0000).getPath(), keep.getId());
        m.addContentLayer(png(dir, "b.png", 0xFF00FF00).getPath(), gone.getId());
        m.deleteCanvas(gone);
        assertEquals(1, m.contentLayers().size());
        assertEquals(keep.getId(), m.contentLayers().get(0).getCanvasId());
        m.undo();
        assertEquals(2, m.contentLayers().size());
    }

    @Test
    void sceneJsonWithoutLayersLoadsAndLayersRoundTrip() throws Exception {
        ObjectMapper om = new ObjectMapper().disable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES);
        assertTrue(om.readValue("{}", Scene.class).getContentLayers().isEmpty());
        Scene s = new Scene("S");
        ContentLayer l = new ContentLayer("L", "C:/x.png", "canvas");
        l.setOpacity(40);
        l.setStartSec(2.5);
        s.getContentLayers().add(l);
        Scene back = om.readValue(om.writeValueAsString(s), Scene.class);
        assertEquals(40, back.getContentLayers().get(0).getOpacity());
        assertEquals(2.5, back.getContentLayers().get(0).getStartSec(), 1e-9);
    }

    @Test
    void projectionSurfaceGetsItsRegionOfTheContent(@TempDir Path dir) throws Exception {
        AppModel m = model(dir);
        ProjectionSurface s = m.addProjectionSurface("Плоскость");
        ContentCanvas c = m.addCanvas("C", 2000, 1200);
        m.addScreenToCanvas(c, s.getId(), 0, 0);
        assertNull(m.contentFrame(m.screenOrSurfaceById(m.getCurrentScene(), s.getId()), 0, 1), "слоёв нет — контента нет");
        ContentLayer layer = m.addContentLayer(png(dir, "red.png", 0xFFFF0000).getPath(), c.getId());
        m.updateContentLayer(layer, "Вписывание", () -> layer.setFit(com.vjstb.ledscheme.model.ContentFit.STRETCH));
        BufferedImage frame = m.contentFrame(m.screenOrSurfaceById(m.getCurrentScene(), s.getId()), 0, 0.5);
        assertNotNull(frame);
        assertEquals(540, frame.getWidth(), "плоскость 1000×1000 мм с разрешением 1080 — маска 1080 px, превью 0,5");
        assertTrue(frame.getRGB(100, 100) != 0, "контент попал на плоскость");
    }
}
