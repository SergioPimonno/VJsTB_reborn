package com.vjstb.ledscheme.ui;

import com.vjstb.ledscheme.model.SchemaEdge;
import com.vjstb.ledscheme.model.SchemaNode;
import java.util.List;

/**
 * Прилипание при Shift-перетаскивании на общей схеме, как в yEd Graph Editor (вынесено из {@code SchemaCanvasPanel},
 * этап Р2 плана docs/next-version/CANVAS_VIEWPORT.md): блоки, размеры блоков и точки излома притягиваются к краям и
 * центрам соседей. Класс не знает про Swing и мышь: всё нужное ему приходит через {@link Context}, а направляющие
 * (последние точные цели привязки по X и Y) хранятся здесь же и отдаются {@link #guideX()}/{@link #guideY()} для
 * отрисовки.
 */
final class SchemaSnapper {

    /** Всё, что привязке нужно знать о холсте. */
    interface Context {
        List<SchemaNode> nodes();

        List<SchemaEdge> edges();

        /** Расчётный маршрут связи (первая и последняя точки — концы); null — маршрута нет. */
        List<double[]> routePoints(SchemaEdge edge);

        /** Порог привязки, px. */
        double thresholdPx();

        /** Сила привязки, % (100 — точно к цели, меньше — частично). */
        int strengthPercent();

        /** Узел сейчас перетаскивается вместе с группой (липнуть к его ещё не обновлённой позиции нельзя). */
        boolean isGroupDragged(SchemaNode node);
    }

    private final Context ctx;
    private final double minNodeW;
    private final double minNodeH;
    private Double guideX;
    private Double guideY;

    SchemaSnapper(Context ctx, double minNodeW, double minNodeH) {
        this.ctx = ctx;
        this.minNodeW = minNodeW;
        this.minNodeH = minNodeH;
    }

    Double guideX() {
        return guideX;
    }

    Double guideY() {
        return guideY;
    }

    void clearGuides() {
        guideX = null;
        guideY = null;
    }

    /** Привязка перетаскиваемого узла к краю/центру другого узла сцены: кандидатные координаты (левый край/центр/правый
     *  край по X, верх/центр/низ по Y) сравниваются с такими же координатами остальных узлов, и если расстояние меньше
     *  порога — позиция подтягивается к линии другого узла на всю силу или частично (см. {@link SnapMath#blend}).
     *  Побочный эффект — выставляет направляющие (ТОЧНУЮ, не смешанную координату цели). */
    double[] position(SchemaNode moving, double candidateX, double candidateY) {
        clearGuides();
        double threshold = ctx.thresholdPx();
        int strength = ctx.strengthPercent();
        double w = moving.getWidth(), h = moving.getHeight();
        double[] xCandidates = {candidateX, candidateX + w / 2, candidateX + w};
        double[] yCandidates = {candidateY, candidateY + h / 2, candidateY + h};
        double bestDx = threshold, bestDy = threshold;
        double snappedX = candidateX, snappedY = candidateY;
        for (SchemaNode other : ctx.nodes()) {
            // Пропускаем сам перетаскиваемый узел И остальные узлы текущего группового перетаскивания — они двигаются
            // вместе с якорем, липнуть к ним (к их ещё не обновлённым позициям) нельзя.
            if (other == moving || ctx.isGroupDragged(other)) {
                continue;
            }
            double ow = other.getWidth(), oh = other.getHeight();
            double[] oxs = {other.getX(), other.getX() + ow / 2, other.getX() + ow};
            double[] oys = {other.getY(), other.getY() + oh / 2, other.getY() + oh};
            for (double ox : oxs) {
                for (double xc : xCandidates) {
                    double d = Math.abs(xc - ox);
                    if (d < bestDx) {
                        bestDx = d;
                        snappedX = SnapMath.blend(candidateX, candidateX + (ox - xc), strength);
                        guideX = ox;
                    }
                }
            }
            for (double oy : oys) {
                for (double yc : yCandidates) {
                    double d = Math.abs(yc - oy);
                    if (d < bestDy) {
                        bestDy = d;
                        snappedY = SnapMath.blend(candidateY, candidateY + (oy - yc), strength);
                        guideY = oy;
                    }
                }
            }
        }
        return new double[]{snappedX, snappedY};
    }

    /** Привязка размеров растягиваемого узла (Shift во время resize за юго-восточный уголок). Двигаются ПРАВАЯ грань
     *  (x = moving.getX()+w) и НИЖНЯЯ (y = moving.getY()+h); они сравниваются с левым/центром/правым краем и
     *  верхом/центром/низом остальных узлов — как в {@link #position}, но кандидат по каждой оси один (сам уголок); кроме того, размер
     *  притягивается к ширине/высоте соседних блоков (одного типа охотнее).
     *  Возвращает {snappedW, snappedH}. */
    double[] resize(SchemaNode moving, double candidateW, double candidateH) {
        clearGuides();
        double threshold = ctx.thresholdPx();
        int strength = ctx.strengthPercent();
        double rightEdge = moving.getX() + candidateW;
        double bottomEdge = moving.getY() + candidateH;
        double bestDx = threshold, bestDy = threshold;
        double snappedW = candidateW, snappedH = candidateH;
        for (SchemaNode other : ctx.nodes()) {
            if (other == moving) {
                continue;
            }
            double ow = other.getWidth(), oh = other.getHeight();
            double[] oxs = {other.getX(), other.getX() + ow / 2, other.getX() + ow};
            double[] oys = {other.getY(), other.getY() + oh / 2, other.getY() + oh};
            for (double ox : oxs) {
                double d = Math.abs(rightEdge - ox);
                if (d < bestDx) {
                    bestDx = d;
                    snappedW = Math.max(minNodeW, SnapMath.blend(candidateW, ox - moving.getX(), strength));
                    guideX = ox;
                }
            }
            for (double oy : oys) {
                double d = Math.abs(bottomEdge - oy);
                if (d < bestDy) {
                    bestDy = d;
                    snappedH = Math.max(minNodeH, SnapMath.blend(candidateH, oy - moving.getY(), strength));
                    guideY = oy;
                }
            }
            // Привязка к ГАБАРИТАМ соседа (как в yEd, To-Do v3.0, п. 10): ширина/высота становятся равными ширине/высоте
            // похожего блока. Блок того же типа притягивается охотнее (его расстояние считается на 4 px короче).
            double bonus = other.getType() == moving.getType() ? 4 : 0;
            double dw = Math.abs(candidateW - ow) - bonus;
            if (dw < bestDx) {
                bestDx = dw;
                snappedW = Math.max(minNodeW, SnapMath.blend(candidateW, ow, strength));
                guideX = moving.getX() + ow;
            }
            double dh = Math.abs(candidateH - oh) - bonus;
            if (dh < bestDy) {
                bestDy = dh;
                snappedH = Math.max(minNodeH, SnapMath.blend(candidateH, oh, strength));
                guideY = moving.getY() + oh;
            }
        }
        return new double[]{snappedW, snappedH};
    }

    /** Привязка перетаскиваемой точки излома провода: прилегающие к ней сегменты встают строго по осям.
     *  <ul>
     *    <li>к X/Y СОСЕДНИХ точек маршрута этой же линии (предыдущей и следующей) — сегмент до соседа становится ровно
     *        вертикальным или горизонтальным;</li>
     *    <li>к X/Y точек ДРУГИХ линий (начал, концов, изломов) — соседние провода выравниваются в одну прямую, как в yEd;</li>
     *    <li>к X/Y РАМОК блоков (все 4 стороны каждого узла) — провод можно провести строго вдоль края соседнего блока.</li>
     *  </ul>
     *  ЦЕНТРЫ блоков в кандидаты сознательно не входят: центр почти никогда не совпадает с гнездом разъёма, куда реально
     *  приходит линия, и притяжка к нему уводила сегмент в наклон на пару градусов (баг-репорт). Рамки без центра этой
     *  проблемы не имеют. Рамки возвращены в задаче T3.2 (docs/schema-ports-rework/PLAN.md) после переноса гнёзд на рамку
     *  (D1): без них кандидатами оставались только другие провода, и привязка «тянула не туда» (отзыв 2026-09-16).
     *  В отличие от {@link #position} сравнивается ОДНА точка, а не три кандидата на измерение. */
    double[] waypoint(SchemaEdge movingEdge, int movingIndex, double candidateX, double candidateY) {
        clearGuides();
        double threshold = ctx.thresholdPx();
        int strength = ctx.strengthPercent();
        double bestDx = threshold, bestDy = threshold;
        double snappedX = candidateX, snappedY = candidateY;

        // 1. Соседние точки маршрута этой же линии. movingIndex — индекс в списке waypoints, в routePoints он сдвинут
        //    на 1 (нулевой элемент — начало линии), так что соседи это routePoints[movingIndex] и [movingIndex + 2].
        List<double[]> route = ctx.routePoints(movingEdge);
        if (route != null && route.size() >= 3 && movingIndex + 2 < route.size()) {
            for (double[] nb : new double[][]{route.get(movingIndex), route.get(movingIndex + 2)}) {
                double dx = Math.abs(candidateX - nb[0]);
                if (dx < bestDx) {
                    bestDx = dx;
                    snappedX = SnapMath.blend(candidateX, nb[0], strength);
                    guideX = nb[0];
                }
                double dy = Math.abs(candidateY - nb[1]);
                if (dy < bestDy) {
                    bestDy = dy;
                    snappedY = SnapMath.blend(candidateY, nb[1], strength);
                    guideY = nb[1];
                }
            }
        }

        // 2. Точки других линий (начала/концы/изломы).
        for (SchemaEdge edge : ctx.edges()) {
            if (edge == movingEdge) {
                continue;
            }
            List<double[]> other = ctx.routePoints(edge);
            if (other == null) {
                continue;
            }
            for (double[] p : other) {
                double dx = Math.abs(candidateX - p[0]);
                if (dx < bestDx) {
                    bestDx = dx;
                    snappedX = SnapMath.blend(candidateX, p[0], strength);
                    guideX = p[0];
                }
                double dy = Math.abs(candidateY - p[1]);
                if (dy < bestDy) {
                    bestDy = dy;
                    snappedY = SnapMath.blend(candidateY, p[1], strength);
                    guideY = p[1];
                }
            }
        }

        // 3. Рамки блоков (все 4 стороны каждого узла); ЦЕНТР намеренно не добавляется.
        for (SchemaNode node : ctx.nodes()) {
            double left = node.getX(), right = node.getX() + node.getWidth();
            double top = node.getY(), bottom = node.getY() + node.getHeight();
            for (double x : new double[]{left, right}) {
                double dx = Math.abs(candidateX - x);
                if (dx < bestDx) {
                    bestDx = dx;
                    snappedX = SnapMath.blend(candidateX, x, strength);
                    guideX = x;
                }
            }
            for (double y : new double[]{top, bottom}) {
                double dy = Math.abs(candidateY - y);
                if (dy < bestDy) {
                    bestDy = dy;
                    snappedY = SnapMath.blend(candidateY, y, strength);
                    guideY = y;
                }
            }
        }
        return new double[]{snappedX, snappedY};
    }
}
