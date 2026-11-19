package com.vjstb.ledscheme.ui;

import com.vjstb.ledscheme.i18n.UiText;

import com.vjstb.ledscheme.model.CabinetInstance;
import com.vjstb.ledscheme.model.Screen;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.function.Predicate;

/**
 * Шаблоны серпантинной прописи прямоугольной области кабинетов — как в
 * инструменте «Быстрая прописка» NovaLCT: начальный угол области (4 варианта) ×
 * основное направление обхода (по строкам/по столбцам) = 8 шаблонов. Пропущенные
 * (скрытые/уже занятые другой цепочкой) кабинеты просто выпадают из
 * последовательности, не прерывая и не сдвигая сам маршрут — соседняя по
 * шаблону ячейка становится следующей.
 */
public final class ChainPatterns {

    private ChainPatterns() {
    }

    public enum Pattern {
        TOP_LEFT_HORIZONTAL("pattern.topLeftRows"),
        TOP_LEFT_VERTICAL("pattern.topLeftColumns"),
        TOP_RIGHT_HORIZONTAL("pattern.topRightRows"),
        TOP_RIGHT_VERTICAL("pattern.topRightColumns"),
        BOTTOM_LEFT_HORIZONTAL("pattern.bottomLeftRows"),
        BOTTOM_LEFT_VERTICAL("pattern.bottomLeftColumns"),
        BOTTOM_RIGHT_HORIZONTAL("pattern.bottomRightRows"),
        BOTTOM_RIGHT_VERTICAL("pattern.bottomRightColumns");

        private final String labelKey;

        Pattern(String labelKey) {
            this.labelKey = labelKey;
        }

        public String getLabel() {
            return UiText.get("stageDetails", labelKey);
        }

        boolean startBottom() {
            return this == BOTTOM_LEFT_HORIZONTAL || this == BOTTOM_LEFT_VERTICAL
                    || this == BOTTOM_RIGHT_HORIZONTAL || this == BOTTOM_RIGHT_VERTICAL;
        }

        boolean startRight() {
            return this == TOP_RIGHT_HORIZONTAL || this == TOP_RIGHT_VERTICAL
                    || this == BOTTOM_RIGHT_HORIZONTAL || this == BOTTOM_RIGHT_VERTICAL;
        }

        boolean horizontalPrimary() {
            return this == TOP_LEFT_HORIZONTAL || this == TOP_RIGHT_HORIZONTAL
                    || this == BOTTOM_LEFT_HORIZONTAL || this == BOTTOM_RIGHT_HORIZONTAL;
        }
    }

    /** Кабинеты прямоугольной области [rowStart..rowEnd] x [colStart..colEnd]
     *  (включительно) в порядке серпантина заданного шаблона — "змейка" идёт по
     *  главной оси (строки или столбцы), на каждой следующей линии направление
     *  обхода разворачивается (boustrophedon), как физически укладывается кабель
     *  по факту смонтированной стены. available — доп. фильтр (например,
     *  "кабинет ещё не занят другой цепочкой") сверх обязательной проверки на
     *  scr.cabinetAt(...) != null и !isHidden(). */
    public static List<String> orderedIds(Screen scr, int rowStart, int rowEnd, int colStart, int colEnd,
                                           Pattern pattern, Predicate<String> available) {
        List<String> result = new ArrayList<>();
        if (scr == null || pattern == null) {
            return result;
        }
        for (int[] cell : orderedCells(rowEnd - rowStart + 1, colEnd - colStart + 1, pattern)) {
            addIfAvailable(scr, rowStart + cell[0], colStart + cell[1], result, available);
        }
        return result;
    }

    /** Та же серпантинная последовательность, что и {@link #orderedIds}, но для
     *  абстрактной сетки rows×cols без привязки к реальному экрану — используется
     *  для превью-пиктограммы шаблона в радиальном меню (см. ChainPatternIcon), где
     *  нужен сам порядок обхода ячеек, а не список id кабинетов. Каждая запись —
     *  {row, col}, 0-based, относительно левого верхнего угла области. */
    public static List<int[]> orderedCells(int rows, int cols, Pattern pattern) {
        List<int[]> result = new ArrayList<>();
        if (pattern == null || rows <= 0 || cols <= 0) {
            return result;
        }
        boolean startBottom = pattern.startBottom();
        boolean startRight = pattern.startRight();
        if (pattern.horizontalPrimary()) {
            List<Integer> rowOrder = range(0, rows - 1, startBottom);
            boolean flip = startRight;
            for (int row : rowOrder) {
                for (int col : range(0, cols - 1, flip)) {
                    result.add(new int[]{row, col});
                }
                flip = !flip;
            }
        } else {
            List<Integer> colOrder = range(0, cols - 1, startRight);
            boolean flip = startBottom;
            for (int col : colOrder) {
                for (int row : range(0, rows - 1, flip)) {
                    result.add(new int[]{row, col});
                }
                flip = !flip;
            }
        }
        return result;
    }

    private static List<Integer> range(int a, int b, boolean reversed) {
        List<Integer> list = new ArrayList<>();
        for (int i = a; i <= b; i++) {
            list.add(i);
        }
        if (reversed) {
            Collections.reverse(list);
        }
        return list;
    }

    private static void addIfAvailable(Screen scr, int row, int col, List<String> result, Predicate<String> available) {
        CabinetInstance cab = scr.cabinetAt(row, col);
        if (cab != null && !cab.isHidden() && (available == null || available.test(cab.getId()))) {
            result.add(cab.getId());
        }
    }
}
