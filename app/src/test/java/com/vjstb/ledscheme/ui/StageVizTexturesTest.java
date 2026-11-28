package com.vjstb.ledscheme.ui;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.vjstb.ledscheme.model.CabinetInstance;
import com.vjstb.ledscheme.model.CabinetType;
import com.vjstb.ledscheme.model.Project;
import com.vjstb.ledscheme.model.Scene;
import com.vjstb.ledscheme.model.Screen;
import com.vjstb.ledscheme.model.StageVizLayout;
import com.vjstb.ledscheme.model.StageVizPlacement;
import com.vjstb.ledscheme.service.AppModel;
import com.vjstb.ledscheme.store.WorkspaceStore;
import java.awt.image.BufferedImage;
import java.io.File;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** Этап «3D-сцена» (v3.0): текстуры экранов обязаны сохранять пропорции физического экрана, не превышать
 *  лимит стороны (маска экрана может быть в десятки тысяч пикселей, видеокарта столько не примет) и показывать
 *  кабинеты другого типа другим цветом — иначе переключатель «кабинеты / маска» ничего бы не давал. Плюс
 *  жизненный цикл раскладок через {@link AppModel} (создание, синхронизация с экранами, отдельный список у сцены). */
class StageVizTexturesTest {

    private static final class Fixture {
        final AppModel model;
        final CabinetType type = new CabinetType();
        final CabinetType other = new CabinetType();

        Fixture(Path dir) {
            model = new AppModel(new WorkspaceStore(new File(dir.toFile(), "workspace.json")));
            type.setName("Base");
            type.setWidthMm(500);
            type.setHeightMm(500);
            type.setResolutionWidth(128);
            type.setResolutionHeight(128);
            model.addCabinetType(type);
            other.setName("Corner");
            other.setWidthMm(500);
            other.setHeightMm(500);
            other.setResolutionWidth(128);
            other.setResolutionHeight(128);
            model.addCabinetType(other);
            Project project = model.addProject("P");
            model.selectProject(project);
            Scene scene = model.addScene("S");
            model.selectScene(scene);
        }
    }

    @Test
    void liveTextureReadsTheClockAgainWithoutRebuildingTheScene(@TempDir Path dir) {
        double[] requested = {-1}, clock = {0};
        AppModel model = new AppModel(new WorkspaceStore(dir.resolve("workspace.json").toFile())) {
            @Override public BufferedImage contentFrame(Screen screen, double timeSec, double scale) {
                requested[0] = timeSec;
                return new BufferedImage(2, 2, BufferedImage.TYPE_INT_RGB);
            }
        };
        CabinetType type = new CabinetType();
        type.setWidthMm(500); type.setHeightMm(500); type.setResolutionWidth(128); type.setResolutionHeight(128);
        model.addCabinetType(type);
        model.selectProject(model.addProject("P")); model.selectScene(model.addScene("S"));
        Screen screen = model.addScreen("Screen", type.getId(), 1, 1, 0, 0);
        StageVizLayout layout = model.addStageVizLayout("Preview"); layout.setContentMode(true);
        layout.getPlacements().add(new StageVizPlacement(screen.getId(), 0, 0, 0, 0));
        var items = StageVizSceneItems.build(model, model.getCurrentScene(), layout, () -> clock[0], 128, 128);
        assertEquals(1, items.size());
        items.get(0).maskTexture.get(); assertEquals(0, requested[0]);
        clock[0] = 1.25;
        items.get(0).maskTexture.get(); assertEquals(1.25, requested[0]);
        var exported = StageVizSceneItems.build(model,model.getCurrentScene(),layout,2.5,128,128);
        clock[0] = 9;
        exported.get(0).maskTexture.get(); assertEquals(2.5, requested[0]);
    }

    @Test
    void cabinetTextureKeepsAspectAndRespectsSideLimit(@TempDir Path dir) {
        Fixture f = new Fixture(dir);
        Screen s = f.model.addScreen("Wide", f.type.getId(), 2, 8, 0, 0); // 4000 × 1000 мм
        BufferedImage small = StageVizTextures.cabinets(s, f.type, f.model.getWorkspace(), 800);
        assertEquals(800, small.getWidth());
        assertEquals(200, small.getHeight());
        BufferedImage full = StageVizTextures.cabinets(s, f.type, f.model.getWorkspace(), 100000);
        assertTrue(full.getWidth() <= 4000 && full.getWidth() >= 3999, "не увеличиваем сверх 1 px/мм: " + full.getWidth());
    }

    @Test
    void otherCabinetTypeIsPaintedDifferently(@TempDir Path dir) {
        Fixture f = new Fixture(dir);
        Screen s = f.model.addScreen("A", f.type.getId(), 1, 2, 0, 0);
        BufferedImage before = StageVizTextures.cabinets(s, f.type, f.model.getWorkspace(), 200);
        CabinetInstance right = s.getCabinets().stream().filter(c -> c.getColIndex() == 1).findFirst().orElseThrow();
        right.setCabinetTypeId(f.other.getId());
        BufferedImage after = StageVizTextures.cabinets(s, f.type, f.model.getWorkspace(), 200);
        int px = after.getWidth() * 3 / 4 - 2;
        int py = after.getHeight() / 2 + 6;
        assertNotEquals(before.getRGB(px, py), after.getRGB(px, py), "кабинет другого типа должен отличаться цветом");
        assertEquals(before.getRGB(2, 2), after.getRGB(2, 2), "кабинет основного типа остаётся прежним");
    }

    @Test
    void maskTextureIsScaledToTheLimit(@TempDir Path dir) {
        Fixture f = new Fixture(dir);
        Screen s = f.model.addScreen("Big", f.type.getId(), 4, 16, 0, 0); // маска 2048 × 512
        BufferedImage m = StageVizTextures.mask(s, f.type, f.model.getWorkspace(), 512);
        assertEquals(512, m.getWidth());
        assertEquals(128, m.getHeight());
    }

    @Test
    void blackMaskAreaOfAHiddenCabinetIsTransparent(@TempDir Path dir) {
        Fixture f = new Fixture(dir);
        Screen s = f.model.addScreen("A", f.type.getId(), 1, 2, 0, 0); // маска 256 × 128
        s.getCabinets().stream().filter(c -> c.getColIndex() == 1).findFirst().orElseThrow().setHidden(true);
        BufferedImage m = StageVizTextures.mask(s, f.type, f.model.getWorkspace(), 256);
        assertEquals(0, m.getRGB(200, 10) >>> 24, "вырезанная ячейка — нет контента, прозрачно (фантом маски)");
        assertEquals(255, m.getRGB(10, 10) >>> 24, "кабинет с контентом непрозрачен");
    }

    /** Black is a valid mask colour, not a transparency key (camera artefact, 2026-11-28). */
    @Test
    void blackAndWhiteMaskKeepsOpaqueCellsAndTransparentHolesAtEveryTextureScale(@TempDir Path dir) {
        Fixture f = new Fixture(dir);
        Screen screen = f.model.addScreen("BW", f.type.getId(), 2, 4, 0, 0);
        screen.setBackground(com.vjstb.ledscheme.model.MaskColorPreset.CUSTOM);
        screen.setMaskColorA(0xffffff);
        screen.setMaskColorB(0x000000);
        screen.getCabinets().stream().filter(c -> c.getRowIndex() == 0 && c.getColIndex() == 2)
                .findFirst().orElseThrow().setHidden(true);
        for (int limit : new int[]{512, 256, 128}) {
            BufferedImage image = StageVizTextures.mask(screen, f.type, f.model.getWorkspace(), limit);
            double scale = limit / 512.0;
            int y = (int) (50 * scale);
            assertEquals(0xff000000, image.getRGB((int) (180 * scale), y),
                    "black cell must remain opaque at " + limit);
            assertEquals(0xffffffff, image.getRGB((int) (50 * scale), y),
                    "white cell must remain opaque at " + limit);
            assertEquals(0, image.getRGB((int) (310 * scale), y) >>> 24,
                    "missing cell must remain transparent at " + limit);
        }
        BufferedImage export = PixelGridRenderer.renderMask(screen, f.type, f.model.getWorkspace(),
                PixelGridRenderer.GridRenderOptions.defaultForScreen(screen));
        assertEquals(0xff000000, export.getRGB(310, 50), "2D export still has an opaque black background");
    }

    @Test
    void everyPresetKeepsCellColoursOpaqueAfterGpuSizeReduction(@TempDir Path dir) {
        Fixture f = new Fixture(dir);
        Screen screen = f.model.addScreen("Colours", f.type.getId(), 2, 4, 0, 0);
        for (var preset : com.vjstb.ledscheme.model.MaskColorPreset.values()) {
            screen.setBackground(preset);
            screen.setMaskColorA(0x000000);
            screen.setMaskColorB(0xffffff);
            BufferedImage texture = StageVizTextures.mask(screen, f.type, f.model.getWorkspace(), 512);
            BufferedImage fitted = StageViz3DPanel.fit(texture, 128);
            for (int col = 0; col < 2; col++) {
                int x = (col * 128 + 60) / 4, y = 50 / 4;
                assertEquals(screen.maskColor(col).getRGB(), fitted.getRGB(x, y),
                        "opaque cell colour after filtering: " + preset.name() + ", column " + col);
            }
        }
    }

    @Test
    void layoutsAreSeparatePerSceneAndFollowScreens(@TempDir Path dir) {
        Fixture f = new Fixture(dir);
        Scene first = f.model.getCurrentScene();
        Screen a = f.model.addScreen("A", f.type.getId(), 2, 2, 0, 0);
        StageVizLayout l = f.model.addStageVizLayout("Главная");
        assertEquals(1, f.model.stageVizLayouts().size());
        l.getPlacements().add(new StageVizPlacement(a.getId(), 1000, 0, 0, 0));
        Scene second = f.model.addScene("S2");
        f.model.selectScene(second);
        assertEquals(0, f.model.stageVizLayouts().size(), "у каждой сцены свой список раскладок");
        f.model.selectScene(first);
        assertEquals(1, f.model.stageVizLayouts().size());
        f.model.renameStageVizLayout(l, "Зал");
        assertEquals("Зал", l.getName());
        StageVizLayout copy = f.model.duplicateStageVizLayout(l);
        assertEquals(1000, copy.placementFor(a.getId()).getXMm());
        f.model.deleteStageVizLayout(copy);
        assertEquals(1, f.model.stageVizLayouts().size());
    }

    @Test
    void contentTextureIsContentOverBlackWithAlphaHolesBlack() {
        BufferedImage frame = new BufferedImage(10, 10, BufferedImage.TYPE_INT_ARGB);
        frame.setRGB(2, 2, 0xFFFF0000); // красный пиксель, остальное прозрачно
        BufferedImage img = StageVizTextures.contentOnBlack(frame, 10, 10);
        assertEquals(0xFFFF0000, img.getRGB(2, 2));
        assertEquals(0xFF000000, img.getRGB(7, 7), "прозрачное место контента — чёрное («контента нет»)");
        assertEquals(0xFF000000, StageVizTextures.contentOnBlack(null, 4, 4).getRGB(1, 1), "экран без слоёв — чёрный");
    }
}
