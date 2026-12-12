package com.vjstb.ledscheme.ui;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeFalse;

import com.vjstb.ledscheme.i18n.UiText;
import com.vjstb.ledscheme.model.CabinetType;
import com.vjstb.ledscheme.model.Screen;
import com.vjstb.ledscheme.model.ScreenCurveType;
import com.vjstb.ledscheme.model.ScreenMountType;
import com.vjstb.ledscheme.model.StructureFrameType;
import com.vjstb.ledscheme.service.AppModel;
import com.vjstb.ledscheme.service.StructureCalc;
import com.vjstb.ledscheme.settings.SettingsManager;
import com.vjstb.ledscheme.settings.SettingsStore;
import com.vjstb.ledscheme.store.WorkspaceStore;
import com.vjstb.ledscheme.ui.stage.SetupStagePanel;
import java.awt.GraphicsEnvironment;
import java.io.File;
import java.lang.reflect.Field;
import java.nio.file.Path;
import javax.swing.JSlider;
import javax.swing.JSpinner;
import javax.swing.SwingUtilities;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Ползунки формы/радиуса/зазора/числа башен окна 3D-редактора конструктива ({@link
 * Structure3DControlsPanel}, запрос пользователя 2026-10-01). Панель — обычные Swing-компоненты
 * без GL, поэтому первые тесты идут и в headless-среде: заполнение из модели, активность у
 * прямого/изогнутого экрана, перетаскивание = одна запись отмены и живой пересчёт, строка
 * предупреждений. Последний тест (синхронизация с полями «Сетапа») строит {@code SetupStagePanel}
 * и, как прочие GUI-тесты проекта, в headless-среде пропускается.
 */
class Structure3DControlsPanelTest {

    private AppModel model;
    private Screen screen;

    @Test
    void numericEntryUsesExistingCalculationAndOneUndoPerCommit(@TempDir Path dir) throws Exception {
        setup(dir);
        onEdt(() -> {
            Structure3DControlsPanel p = new Structure3DControlsPanel(model);
            model.addListener(p::syncFromModel);
            int depth = model.undoDepth();
            JSpinner.NumberEditor editor = (JSpinner.NumberEditor) p.radiusValue().getEditor();
            editor.getTextField().setText("7341");
            assertEquals(10000, screen.getStructureCurveRadiusMm(), "typing is not a commit");
            try { p.radiusValue().commitEdit(); } catch (java.text.ParseException e) { throw new AssertionError(e); }
            assertEquals(7341, screen.getStructureCurveRadiusMm());
            assertEquals(depth + 1, model.undoDepth());
            assertEquals(StructureSliderMath.radiusToTick(7341), p.radiusSlider().getValue());
            editor.getTextField().setText("invalid");
            try {
                p.radiusValue().commitEdit();
                throw new AssertionError("invalid input must be rejected");
            } catch (java.text.ParseException expected) { /* model stays intact */ }
            assertEquals(7341, screen.getStructureCurveRadiusMm());
            assertEquals(depth + 1, model.undoDepth());
            editor.getTextField().setValue(p.radiusValue().getValue());
            p.gapValue().setValue(731);
            p.towersValue().setValue(7);
            assertEquals(731, screen.getStructureTowerGapMm());
            assertEquals(14, screen.getStructureTowerCount());
            assertEquals(7, p.towersSlider().getValue());
            StructureCalc.Result r = StructureCalc.compute(screen, model.typeOf(screen), model.getWorkspace());
            assertEquals(StructureText.structureText("result.auto", r.totalFrameCount(), r.cupCount(), r.boltCount()),
                    p.resultText());
            assertEquals(depth + 3, model.undoDepth());
            capturePanel(p, "automatic-controls.png", 1280, 290);
            model.undo();
            assertEquals(0, screen.getStructureSeparateTowerCount());
            assertEquals(0, p.towersValue().getValue());
            assertEquals(731, screen.getStructureTowerGapMm());
            model.undo();
            model.undo();
            assertEquals(10000, screen.getStructureCurveRadiusMm());
        });
    }

    @Test
    void manualPreviewAndCurveEditKeepCustomAssemblyAndShowActualCount(@TempDir Path dir) throws Exception {
        setup(dir);
        model.setStructureManualLayout(screen, true);
        int copy = model.copyStructureTower(screen, 0);
        model.setStructureTowerPose(screen, copy, 1234, -876, 200, 37, 5, -8, true, true);
        onEdt(() -> {
            Structure3DControlsPanel p = new Structure3DControlsPanel(model);
            model.addListener(p::syncFromModel);
            String before = manualState(screen);
            int depth = model.undoDepth();
            p.syncFromModel();
            assertEquals(depth, model.undoDepth(), "preview does not mutate the project");
            assertFalse(p.gapValue().isEnabled());
            assertFalse(p.towersValue().isEnabled());
            assertEquals(StructureText.structureText("result.manualTowers", screen.getStructureTowerPlacements().size()),
                    p.towersText());
            p.radiusValue().setValue(8123.0);
            assertEquals(before, manualState(screen));
            StructureCalc.Result r = StructureCalc.compute(screen, model.typeOf(screen), model.getWorkspace());
            assertEquals(StructureText.structureText("result.manual", r.totalFrameCount(), r.cupCount(), r.boltCount()),
                    p.resultText());
            capturePanel(p, "manual-controls.png", 1280, 290);
            model.undo();
            assertEquals(before, manualState(screen));
            p.shapeCombo().setSelectedItem(ScreenCurveType.FLAT);
            assertFalse(p.radiusValue().isEnabled());
            model.selectScreen(null);
            assertFalse(p.radiusValue().isEnabled());
            assertFalse(p.gapValue().isEnabled());
            assertFalse(p.towersValue().isEnabled());
        });
    }

    private static String manualState(Screen s) {
        try {
            return new com.fasterxml.jackson.databind.ObjectMapper().writeValueAsString(java.util.List.of(
                    s.getStructureTowerPlacements(), s.getStructureFrameCells(), s.getStructurePeremychkaCells(),
                    s.getStructureBaseFrameCells(), s.getStructureRemovedCups(), s.getStructureTowerWidths()));
        } catch (Exception e) { throw new AssertionError(e); }
    }

    static void capturePanel(javax.swing.JComponent panel, String name, int width, int height) {
        String root = System.getProperty("ave31.artifacts");
        if (root == null) return;
        panel.setSize(width, height);
        layoutTree(panel);
        var image = new java.awt.image.BufferedImage(width, height, java.awt.image.BufferedImage.TYPE_INT_RGB);
        var g = image.createGraphics();
        try { panel.printAll(g); } finally { g.dispose(); }
        try {
            java.nio.file.Files.createDirectories(Path.of(root));
            javax.imageio.ImageIO.write(image, "png", Path.of(root, name).toFile());
        } catch (java.io.IOException e) { throw new AssertionError(e); }
    }

    private static void layoutTree(java.awt.Container parent) {
        parent.doLayout();
        for (var child : parent.getComponents()) if (child instanceof java.awt.Container c) layoutTree(c);
    }

    private void setup(Path dir) {
        model = new AppModel(new WorkspaceStore(new File(dir.toFile(), "workspace.json")));
        CabinetType ct = new CabinetType();
        ct.setName("Dicolor");
        ct.setWidthMm(500);
        ct.setHeightMm(500);
        ct.setDepthMm(65.0);
        ct.setResolutionWidth(192);
        ct.setResolutionHeight(192);
        CabinetType type = model.addCabinetType(ct);
        StructureFrameType ft = new StructureFrameType();
        ft.setName("Рама стандартная");
        ft.setKind(StructureFrameType.Kind.FRAME);
        ft.setHeightMm(950.0);
        ft.setWidthMm(500.0);
        ft.setDepthMm(51.0);
        String frameId = model.addStructureFrameType(ft).getId();
        model.selectProject(model.addProject("P"));
        model.selectScene(model.addScene("S"));
        screen = model.addScreen("Стена", type.getId(), 4, 28, 0, 0, ScreenMountType.STRUCTURE);
        model.selectScreen(screen);
        model.updateScreenStructure(screen, 2000, StructureCalc.suggestTowerCount(screen, type), 2, 2, 1, 500, 0.6,
                frameId, null, null, 0, "", ScreenCurveType.CONCAVE, 10_000, false, 500, 0);
    }

    private static void onEdt(Runnable r) throws Exception {
        SwingUtilities.invokeAndWait(r);
    }

    /** Жест мышью: зажали, провели по значениям, отпустили — так JSlider сообщает о нём. */
    private static void drag(JSlider slider, int... values) {
        slider.setValueIsAdjusting(true);
        for (int v : values) {
            slider.setValue(v);
        }
        slider.setValueIsAdjusting(false);
    }

    @Test
    void panelIsFilledFromTheCurrentScreen(@TempDir Path dir) throws Exception {
        setup(dir);
        onEdt(() -> {
            Structure3DControlsPanel p = new Structure3DControlsPanel(model);
            assertEquals(ScreenCurveType.CONCAVE, p.shapeCombo().getSelectedItem());
            assertEquals(7500, p.radiusSlider().getValue(), "R = 10 м");
            assertEquals(500, p.gapSlider().getValue(), "500 мм");
            assertEquals(500, p.gapSlider().getMinimum(), "у изогнутого зазор не меньше 500");
            assertEquals(0, p.towersSlider().getValue(), "авто");
            assertEquals(18, p.towersSlider().getMaximum(), "вдвое больше авто (9)");
            assertTrue(p.radiusSlider().isEnabled() && p.towersSlider().isEnabled());
            assertTrue(p.radiusText().contains("между кабинетами") && p.radiusText().contains("дуга"), p.radiusText());
            assertTrue(p.towersText().contains("авто (9)"), p.towersText());
        });
    }

    @Test
    void draggingRadiusRecalculatesLiveWithOneUndoEntry(@TempDir Path dir) throws Exception {
        setup(dir);
        int depth = model.undoDepth();
        onEdt(() -> {
            Structure3DControlsPanel p = new Structure3DControlsPanel(model);
            model.addListener(p::syncFromModel); // как окно 3D-редактора
            drag(p.radiusSlider(), 7000, 6000, 5000, 4500);
            assertEquals(StructureSliderMath.tickToRadiusMm(4500), screen.getStructureCurveRadiusMm());
            assertEquals(depth + 1, model.undoDepth(), "одна запись на жест");
            assertEquals(4500, p.radiusSlider().getValue());
            model.undo();
            assertEquals(10_000, screen.getStructureCurveRadiusMm());
            assertEquals(7500, p.radiusSlider().getValue(), "после Ctrl+Z ползунок вернулся вслед за моделью");
        });
    }

    @Test
    void flatShapeDisablesRadiusAndTowerCountAndZeroGapIsAWall(@TempDir Path dir) throws Exception {
        setup(dir);
        onEdt(() -> {
            Structure3DControlsPanel p = new Structure3DControlsPanel(model);
            model.addListener(p::syncFromModel);
            p.shapeCombo().setSelectedItem(ScreenCurveType.FLAT);
            assertEquals(ScreenCurveType.FLAT, screen.getStructureCurveType());
            assertFalse(p.radiusSlider().isEnabled(), "у прямого экрана радиус неактивен");
            assertEquals(0, p.gapSlider().getMinimum(), "у прямого 0 разрешён — стена");
            drag(p.gapSlider(), 0);
            assertEquals(0, screen.getStructureTowerGapMm());
            assertFalse(p.towersSlider().isEnabled(), "стена — число башен не задаётся");
            assertTrue(p.gapText().contains("стена"), p.gapText());
            assertEquals(15, screen.getStructureTowerCount());
        });
    }

    @Test
    void towerCountAndCollisionWarningsAreShown(@TempDir Path dir) throws Exception {
        setup(dir);
        onEdt(() -> {
            Structure3DControlsPanel p = new Structure3DControlsPanel(model);
            model.addListener(p::syncFromModel);
            drag(p.towersSlider(), 3, 5, 7);
            assertEquals(7, screen.getStructureSeparateTowerCount());
            assertEquals(14, screen.getStructureTowerCount());
            assertEquals("Башен: 7", p.towersText());
            p.shapeCombo().setSelectedItem(ScreenCurveType.CONVEX);
            drag(p.radiusSlider(), 500); // 3 м, выпуклый — основания пересекаются
            assertTrue(p.statusText().contains("пересекаются"), p.statusText());

            String prior = UiText.locale().getLanguage();
            try {
                UiText.initialize("en");
                Structure3DControlsPanel english = new Structure3DControlsPanel(model);
                assertEquals("Towers: 7", english.towersText());
                assertTrue(english.radiusText().contains("3.000 m"), english.radiusText());
                assertTrue(english.statusText().contains("Adjacent tower bases overlap"), english.statusText());
                assertEquals(ScreenCurveType.CONVEX, english.shapeCombo().getSelectedItem());
                assertTrue(english.resultText().startsWith("Automatic calculation"), english.resultText());
                assertEquals("Radius, mm", english.radiusValue().getAccessibleContext().getAccessibleName());
                capturePanel(english, "automatic-controls-en.png", 1280, 290);
            } finally {
                UiText.initialize(prior);
            }
        });
    }

    /** Wheel input must be armed by a click, keep millimetre precision and use model undo. */
    @Test
    void wheelAfterClickChangesOnlyTheChosenParameterAndCanBeUndone(@TempDir Path dir) throws Exception {
        setup(dir);
        onEdt(() -> {
            var panel = new Structure3DControlsPanel(model);
            model.addListener(panel::syncFromModel);
            JSlider radius = panel.radiusSlider(), gap = panel.gapSlider();
            double initial = screen.getStructureCurveRadiusMm();
            wheel(radius, -1, 0);
            assertEquals(initial, screen.getStructureCurveRadiusMm(), "hover alone must not edit");
            click(radius);
            int undo = model.undoDepth();
            wheel(radius, -1, java.awt.event.InputEvent.SHIFT_DOWN_MASK);
            assertEquals(initial + 1, screen.getStructureCurveRadiusMm(), "wheel always uses the minimal step");
            assertEquals(500, screen.getStructureTowerGapMm(), "another parameter stays unchanged");
            assertEquals(undo + 1, model.undoDepth());
            model.undo();
            assertEquals(initial, screen.getStructureCurveRadiusMm());
            click(gap);
            wheel(radius, -1, 0);
            assertEquals(initial, screen.getStructureCurveRadiusMm(), "previous slider is no longer armed");
            wheel(gap, 1, 0);
            assertEquals(500, screen.getStructureTowerGapMm(), "minimum clearance remains enforced");
            wheel(gap, -1, 0);
            assertEquals(501, screen.getStructureTowerGapMm());
            gap.setEnabled(false);
            wheel(gap, -1, 0);
            assertEquals(501, screen.getStructureTowerGapMm(), "disabled slider ignores wheel");
        });
    }

    @Test
    void editableRadiusAndAngleStepsRespectAnglePriorityAndPreserveExactRadius(@TempDir Path dir) throws Exception {
        setup(dir);
        onEdt(() -> {
            var panel = new Structure3DControlsPanel(model);
            model.addListener(panel::syncFromModel);
            var radiusSnap = (javax.swing.JCheckBox) named(panel, "structure3dRadiusSnap");
            var angleSnap = (javax.swing.JCheckBox) named(panel, "structure3dAngleSnap");
            var radiusStep = (JSpinner) named(panel, "structure3dRadiusStep");
            var angleStep = (JSpinner) named(panel, "structure3dAngleStep");
            assertFalse(radiusSnap.isSelected());
            assertFalse(angleSnap.isSelected());
            radiusStep.setValue(150.0);
            angleStep.setValue(0.5);
            int before = model.undoDepth();
            radiusSnap.doClick();
            assertEquals(before, model.undoDepth(), "choosing an increment does not edit the project");
            drag(panel.radiusSlider(), StructureSliderMath.radiusToTick(10_037));
            assertEquals(10_050, screen.getStructureCurveRadiusMm());
            click(panel.radiusSlider());
            wheel(panel.radiusSlider(), -1, 0);
            assertEquals(10_200, screen.getStructureCurveRadiusMm(), "wheel uses the active radius step");
            angleSnap.doClick();
            drag(panel.radiusSlider(), StructureSliderMath.radiusToTick(10_037));
            double expected = com.vjstb.ledscheme.service.StructureCurveMath.radiusFromCabinetAngle(500, 3);
            assertEquals(expected, screen.getStructureCurveRadiusMm(), 1e-9,
                    "angle wins; do not round the derived radius to millimetres or radius steps");
            click(panel.radiusSlider());
            int undo = model.undoDepth();
            wheel(panel.radiusSlider(), -1, 0);
            double next = com.vjstb.ledscheme.service.StructureCurveMath.radiusFromCabinetAngle(500, 2.5);
            assertEquals(next, screen.getStructureCurveRadiusMm(), 1e-9);
            assertEquals(undo + 1, model.undoDepth());
            model.undo();
            assertEquals(expected, screen.getStructureCurveRadiusMm(), 1e-9);
            drag(panel.gapSlider(), 537);
            assertEquals(expected, screen.getStructureCurveRadiusMm(), 1e-9,
                    "editing another parameter must retain the exact angle-derived radius");
            radiusSnap.doClick();
            drag(panel.radiusSlider(), StructureSliderMath.radiusToTick(11_400));
            assertEquals(next, screen.getStructureCurveRadiusMm(), 1e-9, "angle works independently");
            angleSnap.doClick();
            assertFalse(radiusStep.isEnabled());
            assertFalse(angleStep.isEnabled());
            drag(panel.radiusSlider(), StructureSliderMath.radiusToTick(10_037));
            assertEquals(10_037, screen.getStructureCurveRadiusMm(), "both off restores free input");
            click(panel.radiusSlider());
            wheel(panel.radiusSlider(), -1, 0);
            assertEquals(10_038, screen.getStructureCurveRadiusMm(), "both off restores the 1 mm wheel step");
        });
    }

    private static java.awt.Component named(java.awt.Container parent, String name) {
        for (var child : parent.getComponents()) {
            if (name.equals(child.getName())) return child;
            if (child instanceof java.awt.Container container) {
                var match = named(container, name);
                if (match != null) return match;
            }
        }
        return null;
    }

    private static void click(JSlider slider) {
        slider.dispatchEvent(new java.awt.event.MouseEvent(slider, java.awt.event.MouseEvent.MOUSE_CLICKED,
                System.currentTimeMillis(), 0, 10, 10, 1, false, java.awt.event.MouseEvent.BUTTON1));
    }

    private static void wheel(JSlider slider, int rotation, int modifiers) {
        slider.dispatchEvent(new java.awt.event.MouseWheelEvent(slider, java.awt.event.MouseEvent.MOUSE_WHEEL,
                System.currentTimeMillis(), modifiers, 10, 10, 0, false,
                java.awt.event.MouseWheelEvent.WHEEL_UNIT_SCROLL, 3, rotation));
    }

    @SuppressWarnings("unchecked")
    private static <T> T field(Object o, String name) throws Exception {
        Field f = SetupStagePanel.class.getDeclaredField(name);
        f.setAccessible(true);
        return (T) f.get(o);
    }

    /** Оба места показывают одно состояние модели: ползунок → поля «Сетапа», поле «Сетапа»
     *  (через модель) → ползунок. */
    @Test
    void slidersAndSetupFieldsShowTheSameModelState(@TempDir Path dir) throws Exception {
        assumeFalse(GraphicsEnvironment.isHeadless(), "Нет дисплея — UI-тест пропущен");
        setup(dir);
        SettingsManager settings = new SettingsManager(new SettingsStore(new File(dir.toFile(), "settings.json")));
        SetupStagePanel[] setupRef = new SetupStagePanel[1];
        Structure3DControlsPanel[] ref = new Structure3DControlsPanel[1];
        onEdt(() -> {
            setupRef[0] = new SetupStagePanel(model, settings);
            ref[0] = new Structure3DControlsPanel(model);
            model.addListener(ref[0]::syncFromModel);
        });
        onEdt(() -> drag(ref[0].gapSlider(), 1000, 1500));
        onEdt(() -> { });
        onEdt(() -> { });
        JSpinner gap = field(setupRef[0], "pStructureTowerGap");
        assertEquals(1500.0, ((Number) gap.getValue()).doubleValue(), "поле «Сетапа» вслед за ползунком");

        onEdt(() -> drag(ref[0].towersSlider(), 6));
        onEdt(() -> { });
        JSpinner towers = field(setupRef[0], "pStructureSeparateTowers");
        assertEquals(6, ((Number) towers.getValue()).intValue());

        onEdt(() -> model.updateScreenStructure(screen, 2000, 0, 2, 2, 1, 500, 0.6,
                screen.getStructureFrameTypeId(), null, null, 0, "", ScreenCurveType.CONCAVE, 20_000, false,
                2500, 0));
        onEdt(() -> { });
        assertEquals(17500, ref[0].radiusSlider().getValue(), "20 м — ползунок вслед за моделью");
        assertEquals(2500, ref[0].gapSlider().getValue());
        assertEquals(0, ref[0].towersSlider().getValue());
    }
}
