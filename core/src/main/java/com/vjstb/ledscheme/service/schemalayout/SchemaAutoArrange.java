package com.vjstb.ledscheme.service.schemalayout;

import com.vjstb.ledscheme.model.CardPort;
import com.vjstb.ledscheme.model.PortDirection;
import com.vjstb.ledscheme.model.SchemaMode;
import com.vjstb.ledscheme.model.SchemaNode;
import com.vjstb.ledscheme.model.SchemaNodeType;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;

/**
 * Авторасстановка готовых блоков общей схемы колонками слева направо (запрос пользователя
 * 2026-10-02) — чистая геометрия без Swing и без модели целиком. Пустые колонки пропускаются.
 *
 * <p><b>Схема СИГНАЛА:</b> серверы ({@link SchemaNodeType#SERVER}) → «другое оборудование»
 * ({@code SOURCE}, {@code DISTRO}, {@code CUSTOM}, {@code MONITOR}; в одной колонке) →
 * контроллеры → конвертеры → экраны.
 *
 * <p><b>Схема ПИТАНИЯ</b> (уточнение пользователя): источники БЕЗ входных разъёмов → источники
 * С входными разъёмами (питаются от другого источника) → распределение ({@code DISTRO}) →
 * экраны и всё остальное (одна колонка: сверху экраны, ниже прочее оборудование).
 *
 * <p>Внутри колонки блоки идут сверху вниз в порядке их ТЕКУЩЕГО положения (по Y, затем по X) —
 * расстановка не перемешивает то, что пользователь уже упорядочил по вертикали. Колонки
 * центрируются по общей горизонтальной оси, левый верхний угол всей схемы остаётся там же, где
 * был (схема не «убегает» по холсту).
 */
public final class SchemaAutoArrange {

    /** Зазор между колонками по X — место под ортогональные линии, усы и подписи связей. */
    public static final double COLUMN_GAP = 140;
    /** Зазор между блоками в колонке по Y. */
    public static final double ROW_GAP = 50;

    private static final int COLUMNS = 7;

    private SchemaAutoArrange() {
    }

    /** Сдвигает прямоугольник {@code (x, y, w, h)} вниз, пока он пересекает закреплённый блок (с запасом на зазор, чтобы
     *  линии и усы между ними не слипались). */
    private static double clearOfLocked(List<SchemaNode> locked, double x, double y, double w, double h) {
        double margin = ROW_GAP / 2;
        boolean moved = true;
        while (moved) {
            moved = false;
            for (SchemaNode l : locked) {
                boolean overlapX = x < l.getX() + l.getWidth() + margin && l.getX() < x + w + margin;
                boolean overlapY = y < l.getY() + l.getHeight() + margin && l.getY() < y + h + margin;
                if (overlapX && overlapY) {
                    y = l.getY() + l.getHeight() + ROW_GAP;
                    moved = true;
                }
            }
        }
        return y;
    }

    /** Есть ли у блока питания входной (или проходной) разъём — то есть он сам от кого-то питается. */
    static boolean hasPowerInput(SchemaNode n) {
        for (CardPort p : n.getPowerConnectors()) {
            if (p.getDirection() == PortDirection.IN || p.getDirection() == PortDirection.IN_OUT) {
                return true;
            }
        }
        return false;
    }

    /** Индекс колонки блока в данном режиме схемы (0..{@value #COLUMNS}-1). */
    static int columnOf(SchemaNode n, SchemaMode mode) {
        SchemaNodeType type = n.getType();
        if (mode == SchemaMode.POWER) {
            return switch (type) {
                case SOURCE -> hasPowerInput(n) ? 1 : 0;
                case DISTRO -> 2;
                default -> 3;
            };
        }
        return switch (type) {
            case SERVER -> 0;
            case SOURCE, DISTRO, CUSTOM, MONITOR -> 1;
            case CONTROLLER -> 2;
            case CONVERTER -> 3;
            case SCREEN -> 4;
        };
    }

    /** Новые координаты левого верхнего угла каждого блока; пустой список — пустой результат. */
    public static Map<SchemaNode, double[]> arrange(List<SchemaNode> allNodes, SchemaMode mode) {
        Map<SchemaNode, double[]> result = new IdentityHashMap<>();
        if (allNodes.isEmpty()) {
            return result;
        }
        double originX = Double.POSITIVE_INFINITY;
        double originY = Double.POSITIVE_INFINITY;
        for (SchemaNode n : allNodes) {
            originX = Math.min(originX, n.getX());
            originY = Math.min(originY, n.getY());
        }
        // Закреплённые блоки не двигаются и в расстановке участвуют как ПРЕПЯТСТВИЯ (баг-репорт 2026-11-15: «с
        // закреплёнными блоками авторасстановка ломается» — остальные блоки ложились поверх них, потому что раскладка
        // считалась так, будто закреплённых нет). Расставляются только свободные блоки, а каждый, чей прямоугольник
        // задевает закреплённый, сдвигается вниз под него.
        List<SchemaNode> locked = new ArrayList<>();
        List<SchemaNode> nodes = new ArrayList<>();
        for (SchemaNode n : allNodes) {
            (n.isPositionLocked() ? locked : nodes).add(n);
        }
        if (nodes.isEmpty()) {
            return result;
        }

        List<List<SchemaNode>> columns = new ArrayList<>();
        for (int i = 0; i < COLUMNS; i++) {
            columns.add(new ArrayList<>());
        }
        for (SchemaNode n : nodes) {
            columns.get(columnOf(n, mode)).add(n);
        }
        Comparator<SchemaNode> byPosition = Comparator.comparingDouble(SchemaNode::getY)
                .thenComparingDouble(SchemaNode::getX);
        // питание, последняя колонка: экраны выше прочего оборудования
        Comparator<SchemaNode> screensFirst = Comparator
                .<SchemaNode>comparingInt(n -> n.getType() == SchemaNodeType.SCREEN ? 0 : 1)
                .thenComparing(byPosition);
        // сигнал, колонка «другого оборудования»: монитор/TV ниже остального
        Comparator<SchemaNode> monitorsLast = Comparator
                .<SchemaNode>comparingInt(n -> n.getType() == SchemaNodeType.MONITOR ? 1 : 0)
                .thenComparing(byPosition);
        columns.removeIf(List::isEmpty);

        double tallest = 0;
        double[] heights = new double[columns.size()];
        for (int c = 0; c < columns.size(); c++) {
            List<SchemaNode> col = columns.get(c);
            int columnIndex = columnOf(col.get(0), mode);
            col.sort(mode == SchemaMode.POWER
                    ? (columnIndex == 3 ? screensFirst : byPosition)
                    : (columnIndex == 1 ? monitorsLast : byPosition));
            double h = ROW_GAP * (col.size() - 1);
            for (SchemaNode n : col) {
                h += n.getHeight();
            }
            heights[c] = h;
            tallest = Math.max(tallest, h);
        }

        double x = originX;
        for (int c = 0; c < columns.size(); c++) {
            double y = originY + (tallest - heights[c]) / 2.0;
            double widest = 0;
            // закреплённый блок той же колонки (того же вида оборудования) задаёт её положение: свободные блоки этого
            // вида выстраиваются в один столбец с ним, а не рядом
            int columnIndex = columnOf(columns.get(c).get(0), mode);
            for (SchemaNode l : locked) {
                if (columnOf(l, mode) == columnIndex) {
                    x = l.getX();
                    widest = Math.max(widest, l.getWidth());
                    break;
                }
            }
            for (SchemaNode n : columns.get(c)) {
                y = clearOfLocked(locked, x, y, n.getWidth(), n.getHeight());
                result.put(n, new double[]{x, y});
                y += n.getHeight() + ROW_GAP;
                widest = Math.max(widest, n.getWidth());
            }
            x += widest + COLUMN_GAP;
        }
        return result;
    }
}
