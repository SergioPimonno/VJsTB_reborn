package com.vjstb.ledscheme.ui;

import java.awt.Rectangle;

/** Pixel origin and unrounded cell pitch. Round edges only after multiplying by the grid index:
 *  rounding a cell first makes the far end of a wide screen jump by its column count during zoom. */
record CabinetGrid(int x, int y, double cellW, double cellH) {
    Rectangle cell(int col, int row) {
        int left = x + (int) Math.round(col * cellW);
        int top = y + (int) Math.round(row * cellH);
        return new Rectangle(left, top,
                x + (int) Math.round((col + 1) * cellW) - left,
                y + (int) Math.round((row + 1) * cellH) - top);
    }
}
