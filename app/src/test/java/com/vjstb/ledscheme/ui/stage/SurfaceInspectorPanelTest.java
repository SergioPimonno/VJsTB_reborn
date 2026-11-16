package com.vjstb.ledscheme.ui.stage;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeFalse;

import com.vjstb.ledscheme.model.CabinetType;
import com.vjstb.ledscheme.model.EquipmentPreset;
import com.vjstb.ledscheme.model.MaskColorPreset;
import com.vjstb.ledscheme.model.ProjectionSurface;
import com.vjstb.ledscheme.model.SchemaCard;
import com.vjstb.ledscheme.model.SchemaMode;
import com.vjstb.ledscheme.model.SchemaNodeType;
import com.vjstb.ledscheme.model.ScreenMountType;
import com.vjstb.ledscheme.model.SurfaceProjector;
import com.vjstb.ledscheme.service.AppModel;
import com.vjstb.ledscheme.settings.SettingsManager;
import com.vjstb.ledscheme.settings.SettingsStore;
import com.vjstb.ledscheme.store.WorkspaceStore;
import java.awt.GraphicsEnvironment;
import java.io.File;
import java.lang.reflect.Field;
import java.nio.file.Path;
import java.util.List;
import javax.swing.JButton;
import javax.swing.JComboBox;
import javax.swing.JSpinner;
import javax.swing.SwingUtilities;
import javax.swing.tree.DefaultMutableTreeNode;
import javax.swing.tree.DefaultTreeModel;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Проекционные плоскости в Сетапе (v3.0, запрос пользователя 2026-11-12): чистая логика инспектора (подпись узла
 * дерева, отбор проекторов из библиотеки, проверка размеров) и дымовой тест живых панелей — «+ Поверхность», узел в
 * дереве, правка полей одной записью отмены, откат недопустимых значений, строки проекторов. GUI-часть, как и прочие
 * UI-тесты проекта, в headless-среде пропускается.
 */
class SurfaceInspectorPanelTest {

    // ---- чистая логика ----

    @Test
    void nodeLabelShowsNameSizeAndResolution() {
        ProjectionSurface s = new ProjectionSurface("Пол");
        assertEquals("1000×1000 мм · 1080×1080 px", SurfaceInspectorPanel.nodeMeta(s));
        assertEquals("Пол · 1000×1000 мм · 1080×1080 px", SurfaceInspectorPanel.nodeLabel(s));
        s.setWidthMm(2500);
        s.setHeightMm(1500);
        s.setResolutionWidth(1920);
        s.setResolutionHeight(1200);
        assertEquals("Пол · 2500×1500 мм · 1920×1200 px", SurfaceInspectorPanel.nodeLabel(s));
    }

    @Test
    void onlyCustomPresetsOfProjectorCategoryAreProjectors() {
        EquipmentPreset projector = new EquipmentPreset(SchemaMode.SIGNAL, SchemaNodeType.CUSTOM, "Epson", "");
        projector.setCustomCategoryLabel(" проекторы ");
        EquipmentPreset otherCustom = new EquipmentPreset(SchemaMode.SIGNAL, SchemaNodeType.CUSTOM, "Cable", "");
        otherCustom.setCustomCategoryLabel("Кабели");
        EquipmentPreset noLabel = new EquipmentPreset(SchemaMode.SIGNAL, SchemaNodeType.CUSTOM, "X", "");
        EquipmentPreset wrongCategory = new EquipmentPreset(SchemaMode.SIGNAL, SchemaNodeType.CONTROLLER, "Y", "");
        wrongCategory.setCustomCategoryLabel(SurfaceProjector.LIBRARY_CATEGORY);

        assertTrue(SurfaceInspectorPanel.isProjectorPreset(projector), "регистр и пробелы названия не важны");
        assertFalse(SurfaceInspectorPanel.isProjectorPreset(otherCustom));
        assertFalse(SurfaceInspectorPanel.isProjectorPreset(noLabel));
        assertFalse(SurfaceInspectorPanel.isProjectorPreset(wrongCategory), "нужна именно категория CUSTOM");
        assertFalse(SurfaceInspectorPanel.isProjectorPreset(null));
        assertEquals(List.of(projector), SurfaceInspectorPanel.projectorPresets(
                List.of(otherCustom, projector, noLabel, wrongCategory)));
    }

    @Test
    void sizeAndResolutionValidation() {
        assertTrue(SurfaceInspectorPanel.isValidSizeMm(0.5));
        assertFalse(SurfaceInspectorPanel.isValidSizeMm(0));
        assertFalse(SurfaceInspectorPanel.isValidSizeMm(-10));
        assertFalse(SurfaceInspectorPanel.isValidSizeMm(Double.NaN));
        assertFalse(SurfaceInspectorPanel.isValidSizeMm(Double.POSITIVE_INFINITY));
        assertTrue(SurfaceInspectorPanel.isValidResolution(1));
        assertFalse(SurfaceInspectorPanel.isValidResolution(0));
        assertFalse(SurfaceInspectorPanel.isValidResolution(-5));
        assertEquals(1, SurfaceInspectorPanel.clampDepthMm(0), "глубина не меньше 1 мм");
        assertEquals(1, SurfaceInspectorPanel.clampDepthMm(-3));
        assertEquals(35, SurfaceInspectorPanel.clampDepthMm(35));
    }

    // ---- GUI ----

    @SuppressWarnings("unchecked")
    private static <T> T field(Object o, String name) throws Exception {
        Field f = o.getClass().getDeclaredField(name);
        f.setAccessible(true);
        return (T) f.get(o);
    }

    private static void flushEdt() throws Exception {
        SwingUtilities.invokeAndWait(() -> { });
        SwingUtilities.invokeAndWait(() -> { });
    }

    private static int countSurfaceNodes(DefaultTreeModel tm) {
        int n = 0;
        java.util.Enumeration<?> e = ((DefaultMutableTreeNode) tm.getRoot()).depthFirstEnumeration();
        while (e.hasMoreElements()) {
            if (((DefaultMutableTreeNode) e.nextElement()).getUserObject() instanceof ProjectionSurface) {
                n++;
            }
        }
        return n;
    }

    @Test
    void addSurfaceShowsTreeNodeAndInspectorEditsAreUndoable(@TempDir Path dir) throws Exception {
        assumeFalse(GraphicsEnvironment.isHeadless(), "Нет дисплея — UI-тест пропущен");

        AppModel model = new AppModel(new WorkspaceStore(new File(dir.toFile(), "ws.json")));
        CabinetType ct = new CabinetType();
        ct.setName("T 500x500");
        ct.setWidthMm(500);
        ct.setHeightMm(500);
        model.addCabinetType(ct);
        model.selectProject(model.addProject("P"));
        model.selectScene(model.addScene("S"));
        model.addScreen("Экран", ct.getId(), 2, 2, 0, 0, ScreenMountType.RIGGED);
        SettingsManager settings = new SettingsManager(new SettingsStore(new File(dir.toFile(), "settings.json")));

        SetupStagePanel[] ref = new SetupStagePanel[1];
        SwingUtilities.invokeAndWait(() -> ref[0] = new SetupStagePanel(model, settings));
        flushEdt();
        SetupStagePanel panel = ref[0];
        JButton addBtn = field(panel, "addSurfaceBtn");
        DefaultTreeModel tm = field(panel, "navTreeModel");
        assertTrue(addBtn.isEnabled(), "сцена выбрана — кнопка доступна");

        SwingUtilities.invokeAndWait(addBtn::doClick);
        flushEdt();
        assertEquals(1, model.projectionSurfaces().size());
        ProjectionSurface s = model.projectionSurfaces().get(0);
        assertTrue(s.getPosXMm() >= 1000, "новая плоскость ставится правее экрана 1000 мм, а не поверх него");
        assertEquals(1, countSurfaceNodes(tm), "плоскость — отдельный узел дерева");
        SurfaceInspectorPanel inspector = field(panel, "surfacePanel");
        assertSame(s, inspector.current(), "инспектор показывает созданную плоскость");

        JSpinner width = field(inspector, "widthSpinner");
        JSpinner resX = field(inspector, "resXSpinner");
        JSpinner depth = field(inspector, "depthSpinner");
        JComboBox<?> background = field(inspector, "backgroundCombo");
        SwingUtilities.invokeAndWait(() -> width.setValue(2000.0));
        assertEquals(2000.0, s.getWidthMm(), 1e-9);
        SwingUtilities.invokeAndWait(() -> resX.setValue(1920));
        assertEquals(1920, s.getResolutionWidth());
        SwingUtilities.invokeAndWait(() -> depth.setValue(55.0));
        assertEquals(55.0, s.getDepthMm(), 1e-9);

        // недопустимые значения отклоняются, поле откатывается
        SwingUtilities.invokeAndWait(() -> resX.setValue(0));
        assertEquals(1920, s.getResolutionWidth());
        assertEquals(1920, ((Number) resX.getValue()).intValue(), "поле вернулось к прежнему значению");
        SwingUtilities.invokeAndWait(() -> width.setValue(-5.0));
        assertEquals(2000.0, s.getWidthMm(), 1e-9);
        assertEquals(2000.0, ((Number) width.getValue()).doubleValue(), 1e-9);

        SwingUtilities.invokeAndWait(() -> background.setSelectedItem(MaskColorPreset.RED_GRAY));
        assertEquals(MaskColorPreset.RED_GRAY, s.getBackground());

        // одна правка — одна запись отмены
        SwingUtilities.invokeAndWait(model::undo);
        flushEdt();
        // модель подменяет объекты поверхностей снимком — берём живой объект заново
        ProjectionSurface afterUndo = model.projectionSurfaces().get(0);
        assertEquals(MaskColorPreset.NORMAL, afterUndo.getBackground());
        assertSame(afterUndo, inspector.current(), "инспектор следует за объектом после отмены (по id)");
        assertEquals(55.0, afterUndo.getDepthMm(), 1e-9, "отменена только последняя правка");
        assertEquals(2000.0, ((Number) width.getValue()).doubleValue(), 1e-9);

        // переименование и удаление
        SwingUtilities.invokeAndWait(() -> model.renameProjectionSurface(afterUndo, "Пол сцены"));
        flushEdt();
        assertEquals("Пол сцены", model.projectionSurfaces().get(0).getName());
        SwingUtilities.invokeAndWait(() -> model.deleteProjectionSurface(model.projectionSurfaces().get(0)));
        flushEdt();
        assertEquals(0, countSurfaceNodes(tm), "узел исчез вместе с плоскостью");
        assertNull(inspector.current(), "инспектор остался без плоскости");
    }

    @Test
    void selectingTreeNodesSwitchesBetweenSurfaceAndScreen(@TempDir Path dir) throws Exception {
        assumeFalse(GraphicsEnvironment.isHeadless(), "Нет дисплея — UI-тест пропущен");

        AppModel model = new AppModel(new WorkspaceStore(new File(dir.toFile(), "ws.json")));
        CabinetType ct = new CabinetType();
        ct.setName("T 500x500");
        ct.setWidthMm(500);
        ct.setHeightMm(500);
        model.addCabinetType(ct);
        model.selectProject(model.addProject("P"));
        model.selectScene(model.addScene("S"));
        com.vjstb.ledscheme.model.Screen screen =
                model.addScreen("Экран", ct.getId(), 2, 2, 0, 0, ScreenMountType.RIGGED);
        ProjectionSurface s = model.addProjectionSurface("Пол");
        model.selectScreen(screen);
        SettingsManager settings = new SettingsManager(new SettingsStore(new File(dir.toFile(), "settings.json")));

        SetupStagePanel[] ref = new SetupStagePanel[1];
        SwingUtilities.invokeAndWait(() -> ref[0] = new SetupStagePanel(model, settings));
        flushEdt();
        SetupStagePanel panel = ref[0];
        javax.swing.JTree tree = field(panel, "navTree");
        SurfaceInspectorPanel inspector = field(panel, "surfacePanel");

        javax.swing.tree.TreePath surfacePath = pathOf(tree, ProjectionSurface.class);
        javax.swing.tree.TreePath screenPath = pathOf(tree, com.vjstb.ledscheme.model.Screen.class);
        assertNotNull(surfacePath);
        assertNotNull(screenPath);

        SwingUtilities.invokeAndWait(() -> tree.setSelectionPath(surfacePath));
        flushEdt();
        assertSame(model.projectionSurfaces().get(0), inspector.current(), "выбор узла показывает инспектор плоскости");
        assertEquals("surface", field(panel, "openInspectorLevel"));
        assertNull(model.getCurrentScreen(), "плоскость — не экран: активного экрана нет");
        assertEquals(s.getId(), model.projectionSurfaces().get(0).getId());
        assertTrue(tree.isPathSelected(surfacePath) || tree.getSelectionPath() != null
                && ((DefaultMutableTreeNode) tree.getSelectionPath().getLastPathComponent())
                .getUserObject() instanceof ProjectionSurface, "узел плоскости остался выделенным после пересборки");

        SwingUtilities.invokeAndWait(() -> tree.setSelectionPath(screenPath));
        flushEdt();
        assertNull(inspector.current(), "выбрали экран — плоскость не выбрана");
        assertNull(field(panel, "openInspectorLevel"), "карточка плоскости закрылась");
        assertNotNull(model.getCurrentScreen());
    }

    private static javax.swing.tree.TreePath pathOf(javax.swing.JTree tree, Class<?> type) {
        DefaultMutableTreeNode root = (DefaultMutableTreeNode) tree.getModel().getRoot();
        java.util.Enumeration<?> e = root.depthFirstEnumeration();
        while (e.hasMoreElements()) {
            DefaultMutableTreeNode n = (DefaultMutableTreeNode) e.nextElement();
            if (type.isInstance(n.getUserObject())) {
                return new javax.swing.tree.TreePath(n.getPath());
            }
        }
        return null;
    }

    @Test
    void projectorRowsFollowLibraryPresetsAndLenses(@TempDir Path dir) throws Exception {
        assumeFalse(GraphicsEnvironment.isHeadless(), "Нет дисплея — UI-тест пропущен");

        AppModel model = new AppModel(new WorkspaceStore(new File(dir.toFile(), "ws.json")));
        model.selectProject(model.addProject("P"));
        model.selectScene(model.addScene("S"));
        SchemaCard lens1 = new SchemaCard("Линза 0.8", List.of());
        SchemaCard lens2 = new SchemaCard("Линза 1.2", List.of());
        EquipmentPreset projector = model.addEquipmentPreset(SchemaMode.SIGNAL, SchemaNodeType.CUSTOM, "Epson L1",
                "", List.of(lens1, lens2), SurfaceProjector.LIBRARY_CATEGORY);
        ProjectionSurface s = model.addProjectionSurface("");
        SettingsManager settings = new SettingsManager(new SettingsStore(new File(dir.toFile(), "settings.json")));

        SurfaceInspectorPanel[] ref = new SurfaceInspectorPanel[1];
        SwingUtilities.invokeAndWait(() -> {
            ref[0] = new SurfaceInspectorPanel(model, settings);
            ref[0].setSurface(s);
        });
        SurfaceInspectorPanel inspector = ref[0];
        java.util.List<?> rows = field(inspector, "rows");
        assertEquals(0, rows.size());

        // «Добавить проектор» — первый проектор библиотеки, линза не выбрана
        SwingUtilities.invokeAndWait(() -> {
            try {
                java.lang.reflect.Method m = SurfaceInspectorPanel.class.getDeclaredMethod("addProjector");
                m.setAccessible(true);
                m.invoke(inspector);
            } catch (ReflectiveOperationException e) {
                throw new IllegalStateException(e);
            }
        });
        flushEdt();
        assertEquals(1, s.getProjectors().size());
        assertEquals(projector.getId(), s.getProjectors().get(0).getPresetId());
        assertNull(s.getProjectors().get(0).getLensCardId());
        assertEquals(1, rows.size());

        // выбор линзы и количества пишет в проектор плоскости
        Object row = rows.get(0);
        JComboBox<?> lensCombo = field(row, "lensCombo");
        JSpinner count = field(row, "countSpinner");
        assertEquals(3, lensCombo.getItemCount(), "«не выбрана» + две карты проектора");
        SwingUtilities.invokeAndWait(() -> lensCombo.setSelectedIndex(2));
        assertEquals(lens2.getId(), s.getProjectors().get(0).getLensCardId());
        SwingUtilities.invokeAndWait(() -> count.setValue(3));
        assertEquals(3, s.getProjectors().get(0).getCount());
        flushEdt();
        assertSame(row, rows.get(0), "строка обновляется на месте, а не пересоздаётся (фокус колеса не теряется)");
        assertNotNull(lensCombo.getSelectedItem());
        assertEquals(lens2.getName(), lensCombo.getSelectedItem().toString());

        // проектор исчез из библиотеки — строка не теряет ссылку, а помечается
        SwingUtilities.invokeAndWait(() -> model.updateProjectionSurface(s, "x",
                () -> s.getProjectors().get(0).setPresetId("нет-такого")));
        flushEdt();
        JComboBox<?> presetCombo = field(row, "presetCombo");
        assertEquals("(нет в библиотеке)", presetCombo.getSelectedItem().toString());
        assertEquals("нет-такого", s.getProjectors().get(0).getPresetId(), "ссылка не затирается молча");
    }
}
