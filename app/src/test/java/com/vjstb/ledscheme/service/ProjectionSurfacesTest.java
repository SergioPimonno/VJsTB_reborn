package com.vjstb.ledscheme.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.vjstb.ledscheme.model.CabinetType;
import com.vjstb.ledscheme.model.ContentCanvas;
import com.vjstb.ledscheme.model.EquipmentPreset;
import com.vjstb.ledscheme.model.ProjectionSurface;
import com.vjstb.ledscheme.model.SchemaCard;
import com.vjstb.ledscheme.model.Scene;
import com.vjstb.ledscheme.model.Screen;
import com.vjstb.ledscheme.model.StageVizLayout;
import com.vjstb.ledscheme.model.StageVizPlacement;
import com.vjstb.ledscheme.model.SurfaceProjector;
import com.vjstb.ledscheme.service.stageviz.StageVizCabinetLayout;
import com.vjstb.ledscheme.store.WorkspaceStore;
import com.vjstb.ledscheme.ui.PixelGridRenderer;
import java.awt.image.BufferedImage;
import java.io.File;
import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** v3.0, запрос пользователя 2026-11-12: проекционная плоскость — отдельный класс (не кабинет и не библиотечный тип),
 *  размеры и разрешение которого задаются в инспекторе и идут в маску. Остальной код видит её через адаптер «экран из
 *  одной ячейки». Тесты фиксируют: значения по умолчанию 1×1 м, маска нужного размера, отмену/удаление через
 *  {@link AppModel}, совместимость JSON (сцена без поля читается, неизвестное поле старые версии игнорируют),
 *  размещение на канвасе по id поверхности, 3D-коробку нужной глубины и строки спецификации по проекторам. */
class ProjectionSurfacesTest {

    private static AppModel model(Path dir) {
        AppModel m = new AppModel(new WorkspaceStore(new File(dir.toFile(), "workspace.json")));
        m.selectProject(m.addProject("P"));
        m.selectScene(m.addScene("S"));
        return m;
    }

    @Test
    void newSurfaceIsOneByOneMeterWithDefaultDepth(@TempDir Path dir) {
        AppModel m = model(dir);
        ProjectionSurface s = m.addProjectionSurface("");
        assertEquals("Поверхность 1", s.getName());
        assertEquals(1000, s.getWidthMm());
        assertEquals(1000, s.getHeightMm());
        assertEquals(20, s.getDepthMm());
        assertTrue(m.getCurrentScene().getScreens().isEmpty(), "поверхность — не экран сцены");
    }

    @Test
    void maskFollowsSurfaceSizeAndResolution(@TempDir Path dir) {
        AppModel m = model(dir);
        ProjectionSurface s = m.addProjectionSurface("Экран проектора");
        m.updateProjectionSurface(s, "Параметры", () -> {
            s.setWidthMm(4000);
            s.setHeightMm(2250);
            s.setResolutionWidth(1920);
            s.setResolutionHeight(1080);
        });
        Screen scr = m.screenOrSurfaceById(m.getCurrentScene(), s.getId());
        assertNotNull(scr);
        CabinetType t = m.typeOf(scr);
        assertNotNull(t);
        assertEquals(4000, ScreenLogic.physicalSizeMm(scr, t, m.getWorkspace())[0], 1e-6);
        BufferedImage mask = PixelGridRenderer.renderMask(scr, t, m.getWorkspace(),
                PixelGridRenderer.GridRenderOptions.defaultForScreen(scr));
        assertEquals(1920, mask.getWidth());
        assertEquals(1080, mask.getHeight());
        assertNull(m.getWorkspace().cabinetTypeById(t.getId()), "служебный тип не попадает в библиотеку рабочей области");
        assertFalse(m.getCabinetTypes().contains(t));
    }

    @Test
    void editsAreUndoableAndDeleteCleansCanvasesAnd3dLayouts(@TempDir Path dir) {
        AppModel m = model(dir);
        ProjectionSurface s = m.addProjectionSurface("A");
        m.updateProjectionSurface(s, "Размер", () -> s.setWidthMm(3000));
        m.undo();
        assertEquals(1000, m.projectionSurfaces().get(0).getWidthMm(), "отмена вернула размер");
        ProjectionSurface cur = m.projectionSurfaces().get(0);
        ContentCanvas canvas = m.addCanvas("C", 1920, 1080);
        m.addScreenToCanvas(canvas, cur.getId(), 0, 0);
        Scene scene = m.getCurrentScene();
        StageVizLayout layout = m.addStageVizLayout("L");
        layout.getPlacements().add(new StageVizPlacement(cur.getId(), 0, 0, 0, 0));
        m.deleteProjectionSurface(cur);
        assertTrue(m.projectionSurfaces().isEmpty());
        assertTrue(canvas.getPlacements().isEmpty());
        assertTrue(scene.getStageVizLayouts().get(0).getPlacements().isEmpty());
        m.undo();
        assertEquals(1, m.projectionSurfaces().size(), "удаление отменяется");
    }

    @Test
    void canvasFitSeesTheSurfaceBySizeOfItsMask(@TempDir Path dir) {
        AppModel m = model(dir);
        ProjectionSurface s = m.addProjectionSurface("A");
        m.updateProjectionSurface(s, "Размер", () -> {
            s.setResolutionWidth(1920);
            s.setResolutionHeight(1080);
        });
        ContentCanvas canvas = m.addCanvas("C", 1000, 500);
        m.addScreenToCanvas(canvas, s.getId(), 0, 0);
        assertFalse(CanvasFit.overflows(canvas, 1000, 500, m.getCurrentScene(), m).isEmpty(),
                "маска 1920×1080 не помещается в канвас 1000×500");
    }

    @Test
    void sceneJsonWithoutTheFieldLoadsAndSurfacesRoundTrip() throws Exception {
        ObjectMapper om = new ObjectMapper().disable(
                com.fasterxml.jackson.databind.DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES);
        assertTrue(om.readValue("{}", Scene.class).getProjectionSurfaces().isEmpty());
        Scene scene = new Scene("S");
        ProjectionSurface s = ProjectionSurfaces.create(scene, "P", 0);
        s.getProjectors().add(new SurfaceProjector("preset", "lens", 2));
        Scene back = om.readValue(om.writeValueAsString(scene), Scene.class);
        assertEquals("P", back.getProjectionSurfaces().get(0).getName());
        assertEquals(2, back.getProjectionSurfaces().get(0).getProjectors().get(0).getCount());
    }

    @Test
    void surfaceIs3dBoxOfItsDepthWithOneCabinet(@TempDir Path dir) {
        AppModel m = model(dir);
        ProjectionSurface s = m.addProjectionSurface("A");
        m.updateProjectionSurface(s, "Толщина", () -> s.setDepthMm(35));
        Screen scr = m.screenOrSurfaceById(m.getCurrentScene(), s.getId());
        StageVizCabinetLayout.Layout lay = StageVizCabinetLayout.of(scr, m.typeOf(scr), m.getWorkspace());
        assertEquals(1, lay.boxes().size());
        assertEquals(35, lay.maxDepthMm(), 1e-6);
        assertEquals(1000, lay.widthMm(), 1e-6);
    }

    @Test
    void screenConvertsToSurfaceAndBackKeepingIdPlacementsAndMask(@TempDir Path dir) {
        AppModel m = model(dir);
        CabinetType ct = new CabinetType();
        ct.setName("T");
        ct.setWidthMm(500);
        ct.setHeightMm(500);
        ct.setResolutionWidth(128);
        ct.setResolutionHeight(128);
        CabinetType type = m.addCabinetType(ct);
        Screen scr = m.addScreen("Экран", type.getId(), 2, 4, 1000, 2000);
        scr.setMaskMesh(true);
        ContentCanvas canvas = m.addCanvas("C", 1920, 1080);
        m.addScreenToCanvas(canvas, scr.getId(), 0, 0);
        String id = scr.getId();

        ProjectionSurface s = m.convertScreenToSurface(scr);
        assertEquals(id, s.getId(), "id сохраняется — размещения остаются");
        assertTrue(m.getCurrentScene().getScreens().isEmpty());
        assertEquals(2000, s.getWidthMm(), 1e-6);
        assertEquals(1000, s.getHeightMm(), 1e-6);
        assertEquals(512, s.getResolutionWidth());
        assertEquals(256, s.getResolutionHeight());
        assertEquals(1000, s.getPosXMm(), 1e-6);
        assertTrue(s.isMaskMesh());
        assertEquals(1, canvas.getPlacements().size(), "размещение на канвасе не потеряно");

        Screen back = m.convertSurfaceToScreen(s, "Экран", type.getId(), 2, 4, 1000, 2000,
                com.vjstb.ledscheme.model.ScreenMountType.RIGGED);
        assertEquals(id, back.getId());
        assertTrue(m.projectionSurfaces().isEmpty());
        assertEquals(8, back.getCabinets().size());
        assertTrue(back.isMaskMesh());
        assertEquals(1, canvas.getPlacements().size());

        m.undo();
        assertEquals(1, m.projectionSurfaces().size(), "обратное преобразование отменяется");
        m.undo();
        assertEquals(1, m.getCurrentScene().getScreens().size(), "прямое преобразование отменяется");
    }

    @Test
    void surfaceGroupsAreSeparateFromScreenGroupsPrunedAndUndoable(@TempDir Path dir) {
        AppModel m = model(dir);
        ProjectionSurface a = m.addProjectionSurface("A");
        ProjectionSurface b = m.addProjectionSurface("B");
        Scene scene = m.getCurrentScene();
        com.vjstb.ledscheme.model.SurfaceGroup g = m.groupSurfaces(scene, List.of(a, b), "Проекторы");
        assertEquals(g.getId(), a.getGroupId());
        assertEquals(2, scene.surfacesOf(g).size());
        assertTrue(scene.getScreenGroups().isEmpty(), "группы экранов не затронуты");
        m.setSurfaceGroupColor(scene, g, com.vjstb.ledscheme.model.ScreenTagColor.values()[1]);
        assertEquals(g.getTagColor(), b.getTagColor());
        m.deleteProjectionSurface(a);
        assertEquals(1, scene.getSurfaceGroups().size());
        m.deleteProjectionSurface(scene.getProjectionSurfaces().get(0));
        assertTrue(scene.getSurfaceGroups().isEmpty(), "пустая группа убирается");
        m.undo();
        assertEquals(1, m.getCurrentScene().getSurfaceGroups().size(), "отмена возвращает группу");
        m.ungroupSurfaces(scene, scene.getProjectionSurfaces());
        assertTrue(scene.getSurfaceGroups().isEmpty());
    }

    @Test
    void movingScreensIn3dSceneIsUndoable(@TempDir Path dir) {
        AppModel m = model(dir);
        ProjectionSurface s = m.addProjectionSurface("A");
        StageVizLayout layout = m.addStageVizLayout("L");
        StageVizPlacement p = new StageVizPlacement(s.getId(), 1000, 0, 2000, 0);
        layout.getPlacements().add(p);
        m.stageVizBeforeEdit("Перемещение в 3D-сцене");
        p.setXMm(5000);
        p.setYawDeg(45);
        m.stageVizLayoutEdited();
        m.undo();
        StageVizPlacement back = layout.placementFor(s.getId());
        assertNotNull(back);
        assertEquals(1000, back.getXMm(), 1e-9);
        assertEquals(0, back.getYawDeg(), 1e-9);
        assertTrue(m.getCurrentScene().getStageVizLayouts().contains(layout), "раскладка та же, на неё держит ссылки окно 3D");
    }

    @Test
    void projectorsAndLensesAreAggregatedForTheSpec() {
        Scene scene = new Scene("S");
        ProjectionSurface a = ProjectionSurfaces.create(scene, "A", 0);
        ProjectionSurface b = ProjectionSurfaces.create(scene, "B", 0);
        EquipmentPreset projector = new EquipmentPreset();
        projector.setId("p1");
        projector.setName("PT-RZ21K");
        SchemaCard lens = new SchemaCard();
        lens.setId("l1");
        lens.setName("ET-D3LEW60");
        projector.setCards(List.of(lens));
        a.getProjectors().add(new SurfaceProjector("p1", "l1", 2));
        b.getProjectors().add(new SurfaceProjector("p1", "l1", 1));
        b.getProjectors().add(new SurfaceProjector("unknown", null, 5));
        List<ModularSpecCalc.Row> rows = ProjectorSpecCalc.rows(scene, id -> "p1".equals(id) ? projector : null);
        assertEquals(2, rows.size());
        assertEquals(new ModularSpecCalc.Row("Проекция", "Проекторы", "PT-RZ21K", 3), rows.get(0));
        assertEquals(3, rows.get(1).count());
        assertTrue(rows.get(1).label().endsWith("ET-D3LEW60"));
    }
}
