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

    @Test
    void worldGrowsByFactorsAndNeverShrinksUntilReset() {
        CanvasViewport v = new CanvasViewport(0.3, 2.5);
        assertEquals(800, v.worldWidth(), 1e-9);
        v.growToContain(1000, 400);
        assertEquals(1200, v.worldWidth(), 1e-9, "800 × 1,5");
        assertEquals(500, v.worldHeight(), 1e-9);
        v.growToContain(300, 300); // содержимое уменьшилось — мир не сжимается
        assertEquals(1200, v.worldWidth(), 1e-9);
        v.growToContain(5000, 100);
        assertTrue(v.worldWidth() >= 5000);
        v.resetWorld();
        assertEquals(800, v.worldWidth(), 1e-9);
        assertEquals(500, v.worldHeight(), 1e-9);
    }

    @Test
    void zoomKeepsTheModelPointUnderTheCursor() {
        CanvasViewport v = new CanvasViewport(0.3, 2.5);
        Point cursorInView = new Point(200, 120);
        Point viewPos = new Point(300, 100);
        // модельная точка под курсором при масштабе 1
        double mx = (viewPos.x + cursorInView.x) / v.scale();
        double my = (viewPos.y + cursorInView.y) / v.scale();
        assertTrue(v.zoomByFactor(2.0));
        Point newPos = v.viewPositionKeeping(mx, my, cursorInView);
        assertEquals(mx * v.scale(), newPos.x + cursorInView.x, 1.0, "точка осталась под курсором по X");
        assertEquals(my * v.scale(), newPos.y + cursorInView.y, 1.0, "и по Y");
    }

    @Test
    void fitScaleNeverEnlargesBeyondTheCapAndRespectsLimits() {
        CanvasViewport v = new CanvasViewport(0.3, 2.5);
        assertEquals(0.5, v.fitScale(2000, 1000, 1000, 800, 1.0), 1e-9, "широкое содержимое сжимается по ширине");
        assertEquals(1.0, v.fitScale(300, 200, 1000, 800, 1.0), 1e-9, "мелкую схему не раздуваем");
        assertEquals(0.3, v.fitScale(100000, 100000, 1000, 800, 1.0), 1e-9, "нижний предел");
    }
}
