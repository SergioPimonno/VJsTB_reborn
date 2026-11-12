package com.vjstb.ledscheme;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.vjstb.ledscheme.model.ProjectionSurface;
import com.vjstb.ledscheme.service.AppModel;
import com.vjstb.ledscheme.settings.SettingsManager;
import com.vjstb.ledscheme.settings.SettingsStore;
import com.vjstb.ledscheme.store.WorkspaceStore;
import com.vjstb.ledscheme.ui.Palette;
import com.vjstb.ledscheme.ui.SceneCanvasPanel;
import java.awt.event.MouseEvent;
import java.awt.image.BufferedImage;
import java.io.File;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** v3.0: прериг сцены рисует проекционные плоскости прямоугольниками {@code widthMm × heightMm}, выбирает их кликом
 *  и таскает мышью (запись — через {@code AppModel#updateProjectionSurface}, одна запись отмены). Тест шлёт реальные
 *  {@link MouseEvent} (как {@code SceneCanvasPanelHiddenCabinetDragTest}); окно не нужно — работает и в headless. */
class SceneCanvasPanelSurfacesTest {

    private static void send(SceneCanvasPanel panel, int id, int x, int y) {
        // у протяжки кнопка передаётся маской модификаторов (как у настоящего события AWT), иначе «не левая кнопка»
        int mods = id == MouseEvent.MOUSE_DRAGGED ? java.awt.event.InputEvent.BUTTON1_DOWN_MASK : 0;
        panel.dispatchEvent(new MouseEvent(panel, id, System.currentTimeMillis(), mods, x, y, 1, false,
                MouseEvent.BUTTON1));
    }

    private static AppModel model(Path dir) {
        AppModel model = new AppModel(new WorkspaceStore(new File(dir.toFile(), "ws.json")));
        model.selectProject(model.addProject("P"));
        model.selectScene(model.addScene("S"));
        return model;
    }

    private static SceneCanvasPanel canvas(AppModel model, Path dir) {
        SettingsManager settings = new SettingsManager(new SettingsStore(new File(dir.toFile(), "settings.json")));
        SceneCanvasPanel canvas = new SceneCanvasPanel(model, settings);
        canvas.setShowSurfaces(true);
        canvas.setSize(400, 300);
        return canvas;
    }

    @Test
    void surfaceIsDrawnAndHitAtItsScaledRectangle(@TempDir Path dir) {
        AppModel model = model(dir);
        ProjectionSurface s = model.addProjectionSurface("Пол");
        SceneCanvasPanel canvas = canvas(model, dir);

        // границы сцены = сама плоскость 1000×1000, отступ 40, масштаб min(320/1000, 220/1000) = 0.22 → 220×220 px
        assertSame(s, canvas.surfaceAtForTest(100, 100));
        assertNull(canvas.surfaceAtForTest(10, 10), "поле вокруг — мимо плоскости");
        assertNull(canvas.surfaceAtForTest(300, 100), "правее прямоугольника 220 px — мимо");

        BufferedImage img = canvas.renderImage(400, 300);
        assertNotEquals(Palette.BG.getRGB() & 0xFFFFFF, img.getRGB(150, 150) & 0xFFFFFF,
                "плоскость залита, а не пустой фон");
    }

    @Test
    void surfacesAreHiddenWhenNotEnabled(@TempDir Path dir) {
        AppModel model = model(dir);
        model.addProjectionSurface("Пол");
        SettingsManager settings = new SettingsManager(new SettingsStore(new File(dir.toFile(), "settings.json")));
        SceneCanvasPanel canvas = new SceneCanvasPanel(model, settings); // как превью Питания/Сигнала
        canvas.setSize(400, 300);
        assertNull(canvas.surfaceAtForTest(100, 100));
    }

    @Test
    void surfaceSizeAffectsFitScale(@TempDir Path dir) {
        AppModel model = model(dir);
        ProjectionSurface s = model.addProjectionSurface("Пол");
        SceneCanvasPanel canvas = canvas(model, dir);
        // вторая плоскость далеко справа входит в границы: масштаб подгонки падает, первая сжимается
        ProjectionSurface far = model.addProjectionSurface("Далеко");
        model.updateProjectionSurface(far, "x", () -> far.setPosXMm(9000));
        assertSame(s, canvas.surfaceAtForTest(45, 45));
        assertNull(canvas.surfaceAtForTest(120, 100), "при ширине сцены 10 м первая плоскость занимает ≈ 32 px");
        assertSame(far, canvas.surfaceAtForTest(340, 45));
    }

    @Test
    void clickSelectsAndDragMovesSurfaceWithOneUndoStep(@TempDir Path dir) {
        AppModel model = model(dir);
        ProjectionSurface s = model.addProjectionSurface("Пол");
        SceneCanvasPanel canvas = canvas(model, dir);
        List<ProjectionSurface> clicked = new ArrayList<>();
        canvas.setSurfaceListener(clicked::add);

        send(canvas, MouseEvent.MOUSE_PRESSED, 100, 100);
        assertEquals(1, clicked.size());
        assertSame(s, clicked.get(0), "клик по плоскости сообщает её хозяину (выбор в дереве)");
        send(canvas, MouseEvent.MOUSE_DRAGGED, 122, 111);
        send(canvas, MouseEvent.MOUSE_DRAGGED, 144, 122);
        send(canvas, MouseEvent.MOUSE_RELEASED, 144, 122);

        ProjectionSurface now = model.projectionSurfaces().get(0);
        // сдвиг 44×22 px при масштабе 0.22 px/мм = 200×100 мм
        assertEquals(200.0, now.getPosXMm(), 1.0);
        assertEquals(100.0, now.getPosYMm(), 1.0);

        assertTrue(model.canUndo());
        model.undo();
        ProjectionSurface undone = model.projectionSurfaces().get(0);
        assertEquals(0.0, undone.getPosXMm(), 1e-9, "перетаскивание откатывается одной отменой");
        assertEquals(0.0, undone.getPosYMm(), 1e-9);
    }

    @Test
    void clickWithoutMovementDoesNotWriteToModel(@TempDir Path dir) {
        AppModel model = model(dir);
        ProjectionSurface s = model.addProjectionSurface("Пол");
        SceneCanvasPanel canvas = canvas(model, dir);
        send(canvas, MouseEvent.MOUSE_PRESSED, 100, 100);
        send(canvas, MouseEvent.MOUSE_RELEASED, 101, 100);
        assertFalse(model.projectionSurfaces().isEmpty());
        assertNotNull(s);
        assertEquals(0.0, model.projectionSurfaces().get(0).getPosXMm(), 1e-9);
        model.undo(); // последняя запись отмены — создание плоскости, а не «перемещение»
        assertTrue(model.projectionSurfaces().isEmpty());
    }
}
