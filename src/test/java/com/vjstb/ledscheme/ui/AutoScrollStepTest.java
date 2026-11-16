package com.vjstb.ledscheme.ui;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

/** Этап С3 плана docs/next-version/CANVAS_VIEWPORT.md: скорость автопрокрутки у края окна. */
class AutoScrollStepTest {

    @Test
    void noScrollInsideTheWindowAndGrowingSpeedTowardTheEdge() {
        assertEquals(0, SchemaInteractionController.stepFor(300, 800));
        int near = SchemaInteractionController.stepFor(20, 800);
        int edge = SchemaInteractionController.stepFor(0, 800);
        int beyond = SchemaInteractionController.stepFor(-200, 800);
        assertTrue(near < 0 && edge < near && beyond <= edge, "влево, и чем дальше к краю, тем быстрее");
        assertEquals(-36, beyond, "скорость ограничена");
        int right = SchemaInteractionController.stepFor(790, 800);
        assertTrue(right > 0);
        assertEquals(36, SchemaInteractionController.stepFor(1500, 800));
    }
}
