package com.vjstb.ledscheme.ui;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.vjstb.ledscheme.model.ScreenCurveType;
import org.junit.jupiter.api.Test;

/**
 * Маппинг ползунков 3D-редактора конструктива (запрос пользователя 2026-10-01: радиус, зазор и
 * число башен «как в виджете ползунками») — {@link StructureSliderMath}: границы и шаги,
 * зажим зазора по правилу «изогнутый — от 500 мм, прямой 0 = стена», максимум числа башен и
 * подписи с производными величинами. Без Swing/GL.
 */
class StructureSliderMathTest {

    @Test
    void radiusAndGapPreserveFineAdjustmentsWithoutLosingPhysicalLimits() {
        assertEquals(27500, StructureSliderMath.radiusTickCount());
        assertEquals(2500, StructureSliderMath.tickToRadiusMm(0));
        assertEquals(30000, StructureSliderMath.tickToRadiusMm(99999));
        assertEquals(10237, StructureSliderMath.tickToRadiusMm(StructureSliderMath.radiusToTick(10237)));
        assertEquals(643, StructureSliderMath.tickToGapMm(StructureSliderMath.gapToTick(643), ScreenCurveType.CONCAVE));
        assertEquals(500, StructureSliderMath.tickToGapMm(0, ScreenCurveType.CONCAVE));
        assertEquals(0, StructureSliderMath.tickToGapMm(0, ScreenCurveType.FLAT));
        assertEquals(500, StructureSliderMath.clampGapMm(ScreenCurveType.FLAT,300));
        assertEquals(5000, StructureSliderMath.tickToGapMm(99999, ScreenCurveType.FLAT));
    }

    @Test
    void towerCountSliderMaxIsTwiceAutoButAtLeastTwelveAndAtMost200() {
        assertEquals(18, StructureSliderMath.maxTowerCount(9));
        assertEquals(12, StructureSliderMath.maxTowerCount(2));
        assertEquals(12, StructureSliderMath.maxTowerCount(0));
        assertEquals(200, StructureSliderMath.maxTowerCount(150));
        assertEquals(0, StructureSliderMath.clampTowerCount(-3, 18));
        assertEquals(18, StructureSliderMath.clampTowerCount(40, 18));
    }

    @Test
    void labelsShowDerivedAnglesAndAutoTowerCount() {
        String byRadius = StructureSliderMath.radiusLabel(true, false, 10_000, 2.87, 80.2);
        assertTrue(byRadius.startsWith("Радиус"), byRadius);
        assertTrue(byRadius.contains("между кабинетами") && byRadius.contains("дуга"), byRadius);
        String byAngle = StructureSliderMath.radiusLabel(true, true, 10_000, 2.87, 80.2);
        assertTrue(byAngle.startsWith("Угол"), "экран задан углом — угол первым: " + byAngle);
        assertTrue(byAngle.contains("R "), byAngle);
        assertTrue(StructureSliderMath.radiusLabel(false, false, 10_000, 0, 0).contains("прямой"));
        assertTrue(StructureSliderMath.gapLabel(false, 0).contains("стена"));
        assertTrue(StructureSliderMath.gapLabel(true, 500).contains("500"));
        assertTrue(StructureSliderMath.towerLabel(true, 0, 9).contains("авто (9)"));
        assertEquals("Башен: 7", StructureSliderMath.towerLabel(true, 7, 7));
        assertTrue(StructureSliderMath.towerLabel(false, 0, 15).contains("15 столбов"));
        assertFalse(StructureSliderMath.radiusLabel(true, false, 200, Double.NaN, Double.NaN).contains("NaN"));
    }
    /** Hardware angle increments must dominate the radius grid, including endpoints and reverse wheel travel. */
    @org.junit.jupiter.api.Test
    void curveStepGridUsesPhysicalAnglesAndDoesNotClampThemToAnOffGridRadius() {
        double radius = StructureSliderMath.snapCurveRadius(10_037, 500, 150, 0.5);
        assertEquals(com.vjstb.ledscheme.service.StructureCurveMath.radiusFromCabinetAngle(500, 3),
                radius, 1e-9);
        double up = StructureSliderMath.stepCurveRadius(radius, 500, 150, 0.5, 1);
        assertEquals(2.5, com.vjstb.ledscheme.service.StructureCurveMath.cabinetAngleDeg(500, up), 1e-10);
        assertEquals(radius, StructureSliderMath.stepCurveRadius(up, 500, 150, 0.5, -1), 1e-9);
        double far = StructureSliderMath.stepCurveRadius(up, 500, 150, 0.5, 1000);
        double near = StructureSliderMath.stepCurveRadius(up, 500, 150, 0.5, -1000);
        assertTrue(far <= StructureSliderMath.RADIUS_MAX_MM);
        assertTrue(near >= StructureSliderMath.RADIUS_MIN_MM);
        assertEquals(1, com.vjstb.ledscheme.service.StructureCurveMath.cabinetAngleDeg(500, far), 1e-9);
        assertEquals(11, com.vjstb.ledscheme.service.StructureCurveMath.cabinetAngleDeg(500, near), 1e-9);
        assertTrue(Double.isNaN(StructureSliderMath.snapCurveRadius(10_000, 500, 150, 30)),
                "impossible step is reported, not silently converted to a nonphysical angle");
        assertEquals(10_050, StructureSliderMath.snapCurveRadius(10_037, 500, 150, 0), 1e-9);
        assertEquals(10_038, StructureSliderMath.stepCurveRadius(10_037, 500, 0, 0, 1), 1e-9);
    }
}
