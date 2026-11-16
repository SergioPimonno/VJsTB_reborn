package com.vjstb.ledscheme.ui;

import com.vjstb.ledscheme.model.SchemaEdge;
import com.vjstb.ledscheme.model.SchemaNode;
import java.awt.Point;
import java.awt.Rectangle;
import java.util.List;

/**
 * Что находится под точкой холста общей схемы (вынесено из {@code SchemaCanvasPanel}, этап Р2 плана
 * docs/next-version/CANVAS_VIEWPORT.md). Работает только в МОДЕЛЬНЫХ координатах (экранные точки переводит
 * {@link CanvasViewport}) и не меняет модель: функции чистые, их можно звать на каждое движение мыши. Всё, что нужно от
 * холста (маршруты, выделенная связь, чип подписи), приходит через {@link Context}.
 *
 * <p>Здесь только то, что опирается на геометрию узлов и маршрутов. Гнёзда, чипы пучков и кабинетные гнёзда зависят от
 * раскладки гнёзд внутри узла и переедут отдельным шагом.
 */
final class SchemaHitTester {

    /** Всё, что хит-тестам нужно знать о холсте. */
    interface Context {
        List<SchemaNode> nodes();

        List<SchemaEdge> edges();

        /** Расчётный маршрут связи (первая и последняя точки — концы); null — маршрута нет. */
        List<double[]> routePoints(SchemaEdge edge);

        /** «Главная» выделенная связь (изломы и отрезки ищутся только у неё); null — нет. */
        SchemaEdge selectedEdge();

        /** Прямоугольник чипа подписи связи в модельных координатах; null — чипа нет. */
        Rectangle labelChipBounds(SchemaEdge edge);
    }

    /** Точка излома под курсором: связь и индекс в списке изломов. */
    record WaypointHit(SchemaEdge edge, int index) { }

    /** Средний отрезок между двумя изломами: связь и индексы изломов. */
    record SegmentHit(SchemaEdge edge, int wpA, int wpB) { }

    private final Context ctx;
    private final int resizeHandle;

    SchemaHitTester(Context ctx, int resizeHandle) {
        this.ctx = ctx;
        this.resizeHandle = resizeHandle;
    }

    /** Верхний узел под точкой. */
    SchemaNode nodeAt(Point p) {
        List<SchemaNode> ns = ctx.nodes();
        for (int i = ns.size() - 1; i >= 0; i--) {
            SchemaNode n = ns.get(i);
            if (p.x >= n.getX() && p.x <= n.getX() + n.getWidth() && p.y >= n.getY() && p.y <= n.getY() + n.getHeight()) {
                return n;
            }
        }
        return null;
    }

    /** Узел, чей уголок изменения размера (правый нижний) попадает под точку клика. */
    SchemaNode resizeHandleAt(Point p) {
        List<SchemaNode> ns = ctx.nodes();
        for (int i = ns.size() - 1; i >= 0; i--) {
            SchemaNode n = ns.get(i);
            double hx = n.getX() + n.getWidth() - resizeHandle;
            double hy = n.getY() + n.getHeight() - resizeHandle;
            if (p.x >= hx && p.x <= n.getX() + n.getWidth() && p.y >= hy && p.y <= n.getY() + n.getHeight()) {
                return n;
            }
        }
        return null;
    }

    /** Связь, чья линия проходит ближе 8 px к точке. */
    SchemaEdge edgeAt(Point p) {
        for (SchemaEdge edge : ctx.edges()) {
            List<double[]> pts = ctx.routePoints(edge);
            if (pts == null) {
                continue;
            }
            for (int i = 0; i < pts.size() - 1; i++) {
                if (distanceToSegment(p.x, p.y, pts.get(i)[0], pts.get(i)[1],
                        pts.get(i + 1)[0], pts.get(i + 1)[1]) < 8) {
                    return edge;
                }
            }
        }
        return null;
    }

    /** Точка излома под курсором — только у ВЫДЕЛЕННОЙ связи, т.к. только её точки излома видны и кликабельны. Ищет по
     *  ТЕКУЩЕМУ РАСЧЁТНОМУ маршруту, а не по {@code selectedEdge.getWaypoints()}: для MANUAL-связи это те же точки в том же
     *  порядке, а для AUTO даёт возможность вообще НАЙТИ излом, раз он есть на картинке, хотя в модели для него пока нет
     *  {@code EdgeWaypoint} (PLAN.md T4.4/§2.6). {@code index} — индекс, который получит эта точка В СПИСКЕ ИЗЛОМОВ после
     *  материализации (для MANUAL — её текущий индекс). Чистая функция. */
    WaypointHit waypointAt(Point p) {
        SchemaEdge selected = ctx.selectedEdge();
        if (selected == null) {
            return null;
        }
        List<double[]> pts = ctx.routePoints(selected);
        if (pts == null) {
            return null;
        }
        for (int i = 1; i < pts.size() - 1; i++) {
            double[] w = pts.get(i);
            if (Math.hypot(p.x - w[0], p.y - w[1]) < 8) {
                return new WaypointHit(selected, i - 1);
            }
        }
        return null;
    }

    /** Средний отрезок выделенной связи (оба конца — изломы) под точкой. Зона чипа подписи (с запасом) зарезервирована
     *  под клик по подписи: иначе промах мимо чипа по лежащему под ним среднему отрезку хватал бы отрезок вместо открытия
     *  редактора подписи. */
    SegmentHit segmentAt(Point p) {
        return segmentAt(p, ctx.selectedEdge());
    }

    /** То же для заданной связи (групповой перенос отрезков выделенных линий, To-Do v3.0, п. 22). */
    SegmentHit segmentAt(Point p, SchemaEdge selected) {
        if (selected == null) {
            return null;
        }
        List<double[]> pts = ctx.routePoints(selected);
        if (pts == null || pts.size() < 4) { // нужно минимум две точки излома
            return null;
        }
        Rectangle chip = ctx.labelChipBounds(selected);
        if (chip != null) {
            Rectangle grown = new Rectangle(chip);
            grown.grow(8, 8);
            if (grown.contains(p)) {
                return null;
            }
        }
        // Индекс сегмента i соединяет точку маршрута i с i+1; точка 0 — гнездо/узел начала, последняя — конца. «Средний»
        // сегмент (обе стороны — изломы) — i от 1 до pts.size()-3; точка маршрута i отвечает точке излома i-1.
        for (int i = 1; i <= pts.size() - 3; i++) {
            double d = distanceToSegment(p.x, p.y,
                    pts.get(i)[0], pts.get(i)[1], pts.get(i + 1)[0], pts.get(i + 1)[1]);
            if (d < 6) {
                return new SegmentHit(selected, i - 1, i);
            }
        }
        return null;
    }

    static double distanceToSegment(double px, double py, double ax, double ay, double bx, double by) {
        double dx = bx - ax, dy = by - ay;
        double len2 = dx * dx + dy * dy;
        double t = len2 == 0 ? 0 : Math.max(0, Math.min(1, ((px - ax) * dx + (py - ay) * dy) / len2));
        double cx = ax + t * dx, cy = ay + t * dy;
        return Math.hypot(px - cx, py - cy);
    }
}
