package com.vjstb.ledscheme;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.vjstb.ledscheme.model.ProjectionSurface;
import com.vjstb.ledscheme.service.AppModel;
import com.vjstb.ledscheme.settings.SettingsManager;
import com.vjstb.ledscheme.settings.SettingsStore;
import com.vjstb.ledscheme.store.WorkspaceStore;
import com.vjstb.ledscheme.ui.SceneCanvasPanel;
import java.io.File;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Этап С5 плана docs/next-version/CANVAS_VIEWPORT.md: масштаб обзора Сетапа не пересчитывается от того, куда сейчас
 * подвинули крайний экран или поверхность. Поверхность, поставленную далеко, сцена «помнит» (масштаб остаётся мелким), пока
 * её не удалили или не нажали «Вписать»; раньше достаточно было вернуть её обратно, чтобы всё вокруг «улетело».
 */
class SceneCanvasStableViewTest {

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

    /** Ширина плоскости в px по хит-тесту вдоль строки y. */
    private static int widthOf(SceneCanvasPanel canvas, ProjectionSurface s, int y) {
        int w = 0;
        for (int x = 0; x < 400; x++) {
            if (canvas.surfaceAtForTest(x, y) == s) {
                w++;
            }
        }
        return w;
    }

    @Test
    void movingAFarSurfaceBackDoesNotRescaleUntilFitIsPressed(@TempDir Path dir) {
        AppModel model = model(dir);
        ProjectionSurface near = model.addProjectionSurface("Рядом");
        SceneCanvasPanel canvas = canvas(model, dir);
        int tight = widthOf(canvas, near, 100);
        assertTrue(tight > 150, "одна плоскость — подогнана по окну");

        ProjectionSurface far = model.addProjectionSurface("Далеко");
        model.updateProjectionSurface(far, "x", () -> far.setPosXMm(9000));
        int small = widthOf(canvas, near, 45);
        assertTrue(small < tight / 3, "вторая далеко — первая сжалась (мир вырос)");

        model.updateProjectionSurface(far, "x", () -> far.setPosXMm(1500));
        assertEquals(small, widthOf(canvas, near, 45), "плоскость вернули — масштаб остался прежним, ничего не «летает»");

        canvas.fitView();
        assertTrue(widthOf(canvas, near, 45) > small, "«Вписать» подогнал мир под текущее содержимое");
    }

    @Test
    void deletingTheFarSurfaceRefitsAutomatically(@TempDir Path dir) {
        AppModel model = model(dir);
        ProjectionSurface near = model.addProjectionSurface("Рядом");
        ProjectionSurface far = model.addProjectionSurface("Далеко");
        model.updateProjectionSurface(far, "x", () -> far.setPosXMm(9000));
        SceneCanvasPanel canvas = canvas(model, dir);
        int small = widthOf(canvas, near, 45);
        model.deleteProjectionSurface(far);
        assertSame(near, canvas.surfaceAtForTest(100, 100), "после удаления сцена снова вписана по оставшемуся");
        assertTrue(widthOf(canvas, near, 100) > small);
    }
}
