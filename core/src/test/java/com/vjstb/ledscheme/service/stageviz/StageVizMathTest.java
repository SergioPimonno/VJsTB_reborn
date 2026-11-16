package com.vjstb.ledscheme.service.stageviz;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.vjstb.ledscheme.model.Scene;
import com.vjstb.ledscheme.model.Screen;
import com.vjstb.ledscheme.model.StageVizCamera;
import com.vjstb.ledscheme.model.StageVizLayout;
import com.vjstb.ledscheme.model.StageVizPlacement;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

class StageVizMathTest {

    private static final double EPS = 1e-6;

    @Test
    void forwardAtZeroAnglesLooksAlongMinusZ() {
        StageVizCamera c = new StageVizCamera("c", 0, 0, 0, 0, 0);
        assertArrayEquals(new double[]{0, 0, -1}, StageVizMath.forward(c), EPS);
        assertArrayEquals(new double[]{1, 0, 0}, StageVizMath.right(c), EPS);
    }

    @Test
    void positiveYawTurnsLeft() {
        StageVizCamera c = new StageVizCamera("c", 0, 0, 0, 90, 0);
        assertArrayEquals(new double[]{-1, 0, 0}, StageVizMath.forward(c), EPS);
        assertArrayEquals(new double[]{0, 0, -1}, StageVizMath.right(c), EPS);
    }

    @Test
    void moveForwardFollowsPitchButHorizontalMoveDoesNot() {
        StageVizCamera c = new StageVizCamera("c", 0, 1000, 0, 0, 45);
        StageVizMath.move(c, 1000, 0, 0);
        assertTrue(c.getYMm() > 1500);
        StageVizCamera h = new StageVizCamera("h", 0, 1000, 0, 0, 45);
        StageVizMath.moveHorizontal(h, 1000, 0, 0);
        assertEquals(1000, h.getYMm(), EPS);
        assertEquals(-1000, h.getZMm(), EPS);
    }

    @Test
    void strafeRightMovesAlongRightVector() {
        StageVizCamera c = new StageVizCamera("c", 0, 0, 0, 90, 0);
        StageVizMath.moveHorizontal(c, 0, 500, 0);
        assertEquals(-500, c.getZMm(), EPS);
    }

    @Test
    void lookClampsPitchAndWrapsYaw() {
        StageVizCamera c = new StageVizCamera("c", 0, 0, 0, 170, 0);
        StageVizMath.look(c, -20, -1000, 1);
        assertEquals(89, c.getPitchDeg(), EPS);
        assertTrue(c.getYawDeg() > -180 && c.getYawDeg() <= 180);
    }

    @Test
    void orbitKeepsDistanceToTarget() {
        StageVizCamera c = StageVizMath.lookAt("c", new double[]{0, 2000, 0}, 0, 0, 10000);
        StageVizMath.orbit(c, new double[]{0, 2000, 0}, 120, 40, 0.3);
        double d = Math.hypot(Math.hypot(c.getXMm(), c.getYMm() - 2000), c.getZMm());
        assertEquals(10000, d, 1e-3);
    }

    @Test
    void lookAtPutsTargetInFront() {
        StageVizCamera c = StageVizMath.lookAt("c", new double[]{100, 200, 300}, 30, 10, 5000);
        double[] f = StageVizMath.forward(c);
        assertEquals(100, c.getXMm() + f[0] * 5000, 1e-3);
        assertEquals(200, c.getYMm() + f[1] * 5000, 1e-3);
        assertEquals(300, c.getZMm() + f[2] * 5000, 1e-3);
    }

    @Test
    void screenCornersAtYawZeroSpanXAxis() {
        double[][] c = StageVizMath.screenCorners(new StageVizPlacement("s", 1000, 500, 200, 0), 4000, 2000);
        assertArrayEquals(new double[]{-1000, 500, 200}, c[0], EPS);
        assertArrayEquals(new double[]{3000, 2500, 200}, c[2], EPS);
    }

    @Test
    void screenYawRotatesCounterClockwiseFromAbove() {
        double[][] c = StageVizMath.screenCorners(new StageVizPlacement("s", 0, 0, 0, 90), 2000, 1000);
        assertArrayEquals(new double[]{0, 0, 1000}, c[0], EPS);
        assertArrayEquals(new double[]{0, 0, -1000}, c[1], EPS);
        assertArrayEquals(new double[]{1, 0, 0}, StageVizMath.screenNormal(new StageVizPlacement("s", 0, 0, 0, 90)), EPS);
    }

    @Test
    void centerRayHitsScreenInFront() {
        StageVizCamera cam = new StageVizCamera("c", 0, 1000, 10000, 0, 0);
        double[] ray = StageVizMath.pickRay(cam, 1.5, 0, 0);
        double[][] scr = StageVizMath.screenCorners(new StageVizPlacement("s", 0, 0, 0, 0), 4000, 2000);
        assertEquals(10000, StageVizMath.rayHitScreen(ray, scr), 1e-6);
    }

    @Test
    void rayMissesAndPickNearestChoosesCloser() {
        StageVizCamera cam = new StageVizCamera("c", 0, 1000, 10000, 0, 0);
        double[] ray = StageVizMath.pickRay(cam, 1.0, 0, 0);
        double[][] far = StageVizMath.screenCorners(new StageVizPlacement("far", 0, 0, -3000, 0), 4000, 2000);
        double[][] near = StageVizMath.screenCorners(new StageVizPlacement("near", 0, 0, 0, 0), 4000, 2000);
        double[][] off = StageVizMath.screenCorners(new StageVizPlacement("off", 9000, 0, 0, 0), 1000, 1000);
        assertTrue(Double.isNaN(StageVizMath.rayHitScreen(ray, off)));
        assertEquals(1, StageVizMath.pickNearest(ray, List.of(far, near, off)));
        assertEquals(-1, StageVizMath.pickNearest(ray, java.util.Collections.singletonList(off)));
    }

    @Test
    void planeHits() {
        double[] ray = {0, 1000, 5000, 0, -0.5, -0.5};
        double[] p = StageVizMath.rayHitHorizontalPlane(ray, 0);
        assertNotNull(p);
        assertEquals(0, p[1], EPS);
        assertEquals(4000, p[2], 1e-6);
        assertNull(StageVizMath.rayHitHorizontalPlane(new double[]{0, 1000, 0, 0, 0.5, 0}, 0));
        double[] q = StageVizMath.rayHitPlane(new double[]{0, 0, 10, 0, 0, -1}, new double[]{0, 0, 0}, new double[]{0, 0, 1});
        assertNotNull(q);
        assertEquals(0, q[2], EPS);
    }

    @Test
    void frameBoundsSeesAllBounds() {
        double[] b = {-5000, 0, 0, 5000, 3000, 0};
        StageVizCamera c = StageVizMath.frameBounds(b, 16.0 / 9, 60);
        double aspect = 16.0 / 9;
        for (double x : new double[]{-5000, 5000}) {
            double[] ray = StageVizMath.pickRay(c, aspect, 0, 0);
            assertNotNull(ray);
            double dz = c.getZMm() - 0;
            double ang = Math.atan2(Math.abs(x - c.getXMm()), dz);
            assertTrue(ang < Math.atan(Math.tan(Math.toRadians(30)) * aspect), "x=" + x);
        }
    }

    @Test
    void snapAndNormalize() {
        assertEquals(1500, StageVizMath.snap(1380, 500), EPS);
        assertEquals(1380, StageVizMath.snap(1380, 0), EPS);
        assertEquals(-170, StageVizMath.normalizeDeg(190), EPS);
        assertEquals(180, StageVizMath.normalizeDeg(-180 + 360), EPS);
    }

    @Test
    void arrangeRowCentersAndSpaces() {
        List<StageVizPlacement> ps = new ArrayList<>(List.of(
                new StageVizPlacement("a", 0, 0, 0, 0), new StageVizPlacement("b", 0, 0, 0, 0)));
        StageVizMath.arrangeRow(ps, List.of(2000.0, 4000.0), 1000);
        assertEquals(-3500 + 1000, ps.get(0).getXMm(), EPS);
        assertEquals(-3500 + 2000 + 1000 + 2000, ps.get(1).getXMm(), EPS);
    }

    @Test
    void layoutsCrudAndUniqueNames() {
        Scene scene = new Scene("S");
        StageVizLayout a = StageVizLayouts.create(scene, "");
        StageVizLayout b = StageVizLayouts.create(scene, a.getName());
        assertFalse(a.getName().equalsIgnoreCase(b.getName()));
        StageVizLayout copy = StageVizLayouts.duplicate(scene, a);
        assertEquals(3, scene.getStageVizLayouts().size());
        assertFalse(copy.getId().equals(a.getId()));
        assertEquals(1, scene.getStageVizLayouts().indexOf(copy));
        StageVizLayouts.delete(scene, a);
        assertEquals(2, scene.getStageVizLayouts().size());
        assertEquals(0, copy.getOrderIndex());
    }

    @Test
    void syncAddsNewScreensAndDropsRemoved() {
        StageVizLayout l = new StageVizLayout("L");
        Screen s1 = new Screen();
        Screen s2 = new Screen();
        List<Screen> screens = new ArrayList<>(List.of(s1, s2));
        assertTrue(StageVizLayouts.syncWithScreens(l, screens, s -> 2000));
        assertEquals(2, l.getPlacements().size());
        assertFalse(StageVizLayouts.syncWithScreens(l, screens, s -> 2000));
        Screen s3 = new Screen();
        screens.add(s3);
        StageVizLayouts.syncWithScreens(l, screens, s -> 2000);
        assertEquals(3, l.getPlacements().size());
        assertTrue(l.placementFor(s3.getId()).getXMm() > l.placementFor(s2.getId()).getXMm());
        screens.remove(s1);
        assertTrue(StageVizLayouts.syncWithScreens(l, screens, s -> 2000));
        assertNull(l.placementFor(s1.getId()));
    }

    @Test
    void layoutSurvivesJsonRoundTrip() throws Exception {
        Scene scene = new Scene("S");
        StageVizLayout l = StageVizLayouts.create(scene, "Main");
        l.getPlacements().add(new StageVizPlacement("x", 1, 2, 3, 45));
        l.getCameras().add(new StageVizCamera("cam", 1, 2, 3, 4, 5));
        l.setMaskOverlay(true);
        ObjectMapper m = new ObjectMapper();
        Scene back = m.readValue(m.writeValueAsString(scene), Scene.class);
        StageVizLayout r = back.getStageVizLayouts().get(0);
        assertEquals("Main", r.getName());
        assertTrue(r.isMaskOverlay());
        assertEquals(45, r.getPlacements().get(0).getYawDeg(), EPS);
        assertEquals("cam", r.getCameras().get(0).getName());
        assertEquals(0, m.readValue("{}", Scene.class).getStageVizLayouts().size());
    }

    @Test
    void rectBoxWholeRectMatchesScreenCornersAndDepthGoesBack() {
        StageVizPlacement p = new StageVizPlacement("a", 1000, 300, -200, 35);
        double[][] sc = StageVizMath.screenCorners(p, 4000, 2000);
        double[][] box = StageVizMath.rectBox(p, 4000, 2000, 0, 0, 4000, 2000, 500);
        double[] n = StageVizMath.screenNormal(p);
        for (int i = 0; i < 4; i++) {
            assertArrayEquals(sc[i], box[i], 1e-6);
            assertArrayEquals(new double[]{sc[i][0] - n[0] * 500, sc[i][1], sc[i][2] - n[2] * 500}, box[i + 4], 1e-6);
        }
    }

    @Test
    void rectBoxSubRectUsesTopLeftOriginAndYDown() {
        StageVizPlacement p = new StageVizPlacement("a", 0, 0, 0, 0);
        // Кабинет 1000x500 в левом верхнем углу экрана 4000x2000.
        double[][] f = StageVizMath.rectFront(p, 4000, 2000, 0, 0, 1000, 500);
        assertArrayEquals(new double[]{-2000, 2000, 0}, f[3], 1e-6); // верхний-левый
        assertArrayEquals(new double[]{-1000, 1500, 0}, f[1], 1e-6); // нижний-правый
        // Нижний правый кабинет доходит до опорной линии пола.
        double[][] g = StageVizMath.rectFront(p, 4000, 2000, 3000, 1500, 1000, 500);
        assertArrayEquals(new double[]{2000, 0, 0}, g[1], 1e-6);
    }

    @Test
    void dragSnapAndRotationSteps() {
        assertEquals(100, StageVizMath.dragSnapMm(false), EPS);
        assertEquals(0, StageVizMath.dragSnapMm(true), EPS);
        assertEquals(5, StageVizMath.rotationStepDeg(false), EPS);
        assertEquals(1, StageVizMath.rotationStepDeg(true), EPS);
    }

    @Test
    void dollyStepScalesWithDistanceAndIsClamped() {
        assertEquals(500, StageVizMath.dollyStepMm(5000, 1700), EPS);
        assertEquals(50, StageVizMath.dollyStepMm(100, 1700), EPS);
        assertEquals(3000, StageVizMath.dollyStepMm(1_000_000, 1700), EPS);
        assertEquals(300, StageVizMath.dollyStepMm(Double.POSITIVE_INFINITY, 1700), EPS);
        assertEquals(600, StageVizMath.dollyStepMm(Double.POSITIVE_INFINITY, 6000), EPS);
    }

    @Test
    void nearestDistanceUsesCornersAndCenter() {
        StageVizCamera c = new StageVizCamera("c", 0, 0, 10000, 0, 0);
        double[][] s = StageVizMath.screenCorners(new StageVizPlacement("a", 0, 0, 0, 0), 4000, 2000);
        assertEquals(Math.sqrt(1000.0 * 1000 + 10000.0 * 10000), StageVizMath.nearestDistanceMm(c, new ArrayList<double[][]>(java.util.Collections.singletonList(s))), 1e-3);
        assertTrue(Double.isInfinite(StageVizMath.nearestDistanceMm(c, new ArrayList<double[][]>())));
    }

    @Test
    void mmPerPixelMatchesFrustumHeight() {
        // fov 90°: высота кадра на дистанции d равна 2d.
        assertEquals(2000.0 / 1000, StageVizMath.mmPerPixel(1000, 90, 1000), EPS);
    }

    @Test
    void verticalPlaneNormalFacesCamera() {
        assertArrayEquals(new double[]{0, 0, 1}, StageVizMath.verticalPlaneNormal(new StageVizCamera("c", 0, 0, 0, 0, 20)), EPS);
        assertArrayEquals(new double[]{1, 0, 0}, StageVizMath.verticalPlaneNormal(new StageVizCamera("c", 0, 0, 0, 90, 0)), EPS);
        assertArrayEquals(new double[]{0, 0, 1}, StageVizMath.verticalPlaneNormal(new StageVizCamera("c", 0, 0, 0, 0, 90)), EPS);
    }

    @Test
    void frontViewLooksAtScreenCentreFromItsFront() {
        StageVizPlacement p = new StageVizPlacement("a", 1000, 500, 200, 30);
        StageVizCamera c = StageVizMath.frontView(p, 4000, 2000, 16.0 / 9, 60);
        double[] f = StageVizMath.forward(c);
        double[] n = StageVizMath.screenNormal(p);
        assertArrayEquals(new double[]{-n[0], -n[1], -n[2]}, f, EPS);
        double[] centre = {1000, 1500, 200};
        double[] ray = StageVizMath.pickRay(c, 16.0 / 9, 0, 0);
        double[][] corners = StageVizMath.screenCorners(p, 4000, 2000);
        assertFalse(Double.isNaN(StageVizMath.rayHitScreen(ray, corners)));
        // Камера стоит на нормали от центра экрана.
        double[] toCam = {c.getXMm() - centre[0], c.getYMm() - centre[1], c.getZMm() - centre[2]};
        double len = Math.sqrt(toCam[0] * toCam[0] + toCam[1] * toCam[1] + toCam[2] * toCam[2]);
        assertArrayEquals(n, new double[]{toCam[0] / len, toCam[1] / len, toCam[2] / len}, 1e-6);
    }

    @Test
    void interpolateTakesShortestYawPath() {
        StageVizCamera a = new StageVizCamera("a", 0, 0, 0, 170, 0);
        StageVizCamera b = new StageVizCamera("b", 100, 200, 300, -170, 10);
        StageVizCamera mid = StageVizMath.interpolate(a, b, 0.5);
        assertEquals(180, Math.abs(mid.getYawDeg()), EPS);
        assertEquals(50, mid.getXMm(), EPS);
        assertEquals(5, mid.getPitchDeg(), EPS);
        assertEquals(a.getYawDeg(), StageVizMath.interpolate(a, b, 0).getYawDeg(), EPS);
        assertEquals(100, StageVizMath.interpolate(a, b, 1).getXMm(), EPS);
        assertEquals(0, StageVizMath.smoothstep(-1), EPS);
        assertEquals(0.5, StageVizMath.smoothstep(0.5), EPS);
        assertEquals(1, StageVizMath.smoothstep(2), EPS);
    }

    // ---- гизмо (2026-11-12: стрелки осей и кольцо поворота у выбранных экранов) ----

    @Test
    void projectIsInverseOfPickRay() {
        StageVizCamera cam = new StageVizCamera("c", 10, 1700, 9000, 25, -8);
        double[] ray = StageVizMath.pickRay(cam, 16.0 / 9, 0.4, -0.3);
        double[] world = {ray[0] + ray[3] * 7000, ray[1] + ray[4] * 7000, ray[2] + ray[5] * 7000};
        double[] n = StageVizMath.project(cam, 16.0 / 9, world);
        assertEquals(0.4, n[0], 1e-6);
        assertEquals(-0.3, n[1], 1e-6);
        assertTrue(n[2] > 0);
        assertTrue(StageVizMath.project(cam, 16.0 / 9, new double[]{0, 0, 90000})[2] <= 0, "точка за камерой");
    }

    @Test
    void axisDragParameterFollowsTheMouseRay() {
        // луч горизонтально вдоль -Z из точки (3000, 0, 10000); ось X через начало координат: ближайшая точка x = 3000
        double[] ray = {3000, 0, 10000, 0, 0, -1};
        assertEquals(3000, StageVizMath.closestParamOnAxis(ray, new double[]{0, 0, 0}, new double[]{1, 0, 0}), 1e-6);
        assertTrue(Double.isNaN(StageVizMath.closestParamOnAxis(ray, new double[]{0, 0, 0}, new double[]{0, 0, 1})),
                "луч параллелен оси — ручку не тянем");
    }

    @Test
    void planRotationIsCounterClockwiseSeenFromAbove() {
        double[] c = {0, 0, 0};
        // точка справа (+X) при повороте на 90° против часовой при взгляде сверху уходит «вверх» по плану, то есть в -Z
        double[] r = StageVizMath.rotateOnPlan(1000, 0, c, 90);
        assertEquals(0, r[0], 1e-6);
        assertEquals(-1000, r[1], 1e-6);
        assertEquals(90, StageVizMath.planAngleDeg(c, new double[]{r[0], 0, r[1]}), 1e-6);
        assertEquals(0, StageVizMath.planAngleDeg(c, new double[]{500, 0, 0}), 1e-6);
    }

    @Test
    void distanceToSegmentIsClampedToItsEnds() {
        assertEquals(5, StageVizMath.distToSegmentPx(5, 5, 0, 0, 10, 0), 1e-9);
        assertEquals(5, StageVizMath.distToSegmentPx(-3, 4, 0, 0, 10, 0), 1e-9);
        assertEquals(0, StageVizMath.distToSegmentPx(3, 0, 3, 0, 3, 0), 1e-9);
    }

    @Test
    void gizmoKeepsAboutTheSameSizeOnScreen() {
        StageVizCamera near = new StageVizCamera("n", 0, 1700, 5000, 0, 0);
        StageVizCamera far = new StageVizCamera("f", 0, 1700, 20000, 0, 0);
        double[] o = {0, 1700, 0};
        assertEquals(StageVizMath.gizmoLengthMm(near, o) / 5000, StageVizMath.gizmoLengthMm(far, o) / 20000, 1e-9);
    }
}
