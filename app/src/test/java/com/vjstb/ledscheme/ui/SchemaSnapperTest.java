package com.vjstb.ledscheme.ui;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;

import com.vjstb.ledscheme.model.SchemaEdge;
import com.vjstb.ledscheme.model.SchemaMode;
import com.vjstb.ledscheme.model.SchemaNode;
import com.vjstb.ledscheme.model.SchemaNodeType;
import java.util.List;
import org.junit.jupiter.api.Test;

/** Этап Р2 плана docs/next-version/CANVAS_VIEWPORT.md: привязка работает без холста, только через {@code Context}. */
class SchemaSnapperTest {

    private static SchemaNode node(double x, double y, double w, double h) {
        SchemaNode n = new SchemaNode(SchemaMode.SIGNAL, SchemaNodeType.SOURCE, "n", x, y, null);
        n.setWidth(w);
        n.setHeight(h);
        return n;
    }

    private static SchemaSnapper snapper(List<SchemaNode> nodes, java.util.Set<SchemaNode> groupDragged) {
        return new SchemaSnapper(new SchemaSnapper.Context() {
            @Override
            public List<SchemaNode> nodes() {
                return nodes;
            }

            @Override
            public List<SchemaEdge> edges() {
                return List.of();
            }

            @Override
            public List<double[]> routePoints(SchemaEdge edge) {
                return null;
            }

            @Override
            public double thresholdPx() {
                return 10;
            }

            @Override
            public int strengthPercent() {
                return 100;
            }

            @Override
            public boolean isGroupDragged(SchemaNode node) {
                return groupDragged.contains(node);
            }
        }, 110, 44);
    }

    @Test
    void movingNodeSnapsItsLeftEdgeToTheNeighbourAndReportsTheGuide() {
        SchemaNode anchor = node(300, 100, 200, 100);
        SchemaNode moving = node(0, 0, 200, 100);
        SchemaSnapper s = snapper(List.of(anchor, moving), java.util.Set.of());
        double[] snapped = s.position(moving, 304, 250);
        assertEquals(300, snapped[0], 1e-9, "левый край встал на левый край соседа");
        assertEquals(250, snapped[1], 1e-9, "по Y цели рядом нет");
        assertEquals(300.0, s.guideX(), 1e-9);
        assertNull(s.guideY());
        s.clearGuides();
        assertNull(s.guideX());
    }

    @Test
    void nodesOfTheCurrentGroupDragAreNotSnapTargets() {
        SchemaNode other = node(300, 100, 200, 100);
        SchemaNode moving = node(0, 0, 200, 100);
        SchemaSnapper s = snapper(List.of(other, moving), java.util.Set.of(other));
        double[] snapped = s.position(moving, 304, 250);
        assertEquals(304, snapped[0], 1e-9, "узел, который тащат вместе, целью не бывает");
        assertNull(s.guideX());
    }

    @Test
    void resizeKeepsTheMinimumSizeAndSnapsTheRightEdge() {
        SchemaNode anchor = node(400, 0, 100, 100);
        SchemaNode moving = node(100, 0, 150, 100);
        SchemaSnapper s = snapper(List.of(anchor, moving), java.util.Set.of());
        double[] size = s.resize(moving, 296, 100); // правая грань 396 → 400
        assertEquals(300, size[0], 1e-9);
        assertNotNull(s.guideX());
        double[] tiny = s.resize(moving, 20, 10);
        assertEquals(20, tiny[0], 1e-9, "без цели рядом размер не трогаем (минимум применяет вызывающий)");
    }

    @Test
    void resizeSnapsToNeighbourWidthAndHeight() {
        SchemaNode twin = node(0, 500, 220, 140);
        SchemaNode moving = node(600, 0, 150, 100);
        SchemaSnapper s = snapper(List.of(twin, moving), java.util.Set.of());
        double[] size = s.resize(moving, 215, 146); // правая грань и низ далеко от чужих рамок
        assertEquals(220, size[0], 1e-9, "ширина равна ширине соседа");
        assertEquals(140, size[1], 1e-9, "высота равна высоте соседа");
    }
}
