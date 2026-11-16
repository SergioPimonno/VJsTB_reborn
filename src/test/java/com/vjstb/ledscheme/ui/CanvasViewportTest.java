package com.vjstb.ledscheme.ui;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.awt.Dimension;
import java.awt.Point;
import org.junit.jupiter.api.Test;

/** Этап Р1 плана docs/next-version/CANVAS_VIEWPORT.md: масштаб и перевод координат живут в одном классе. */
class CanvasViewportTest {

    @Test
    void conversionDividesAndMultipliesByScale() {
        CanvasViewport v = new CanvasViewport(0.3, 2.5);
        assertTrue(v.setScale(2.0));
        assertEquals(new Point(50, 25), v.toModel(new Point(100, 50)));
        assertEquals(new Point(100, 50), v.toScreen(new Point(50, 25)));
        assertEquals(new Dimension(1600, 1000), v.screenSize(800, 500));
        assertEquals(400, v.logicalSize(800));
    }

    @Test
    void scaleIsClampedAndChangeIsReported() {
        CanvasViewport v = new CanvasViewport(0.3, 2.5);
        assertFalse(v.zoomBy(0), "без изменения");
        assertTrue(v.setScale(10));
        assertEquals(2.5, v.scale(), 1e-9, "верхний предел");
        assertFalse(v.setScale(10), "уже на пределе — не изменился");
        assertTrue(v.setScale(0.01));
        assertEquals(0.3, v.scale(), 1e-9, "нижний предел");
    }

    @Test
    void roundTripKeepsPointsWithinOnePixel() {
        CanvasViewport v = new CanvasViewport(0.3, 2.5);
        v.setScale(1.3);
        Point model = new Point(437, 219);
        Point back = v.toModel(v.toScreen(model));
        assertTrue(Math.abs(back.x - model.x) <= 1 && Math.abs(back.y - model.y) <= 1);
    }
}
