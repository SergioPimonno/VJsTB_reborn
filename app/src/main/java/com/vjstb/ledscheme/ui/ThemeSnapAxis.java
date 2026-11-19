package com.vjstb.ledscheme.ui;

import com.vjstb.ledscheme.theme.VisualTheme.ElementPlacement;
import java.util.TreeSet;

/** Alignment along one artboard axis, in the same units as the saved placement. */
final class ThemeSnapAxis {
    private static final int SCALE = ElementPlacement.SCALE;
    private final TreeSet<Integer> stops = new TreeSet<>();
    private int guide = -1;

    void reset() {
        stops.clear();
        stops.add(0);
        stops.add(SCALE / 2);
        stops.add(SCALE);
        guide = -1;
    }

    void include(double near, double far, double clipNear, double clipFar, int origin, int displaySize) {
        for (double coordinate : new double[]{near, (near + far) / 2, far}) {
            if (coordinate >= clipNear && coordinate <= clipFar) {
                stops.add((int) Math.round((coordinate - origin) * SCALE / displaySize));
            }
        }
    }

    void clearGuide() { guide = -1; }
    int guide() { return guide; }

    int correction(int near, int size, int handle, int sourcePixels, int displayPixels, int gridStep) {
        int far = near + size;
        int[] anchors = handle == 0 ? new int[]{near, far, near + size / 2}
                : new int[]{handle < 0 ? near : far};
        // Keep the opposite resize handle fixed and never pull the layer outside the artboard.
        int min = handle > 0 ? 1 - size : -near;
        int max = handle < 0 ? size - 1 : SCALE - far;
        double best = 5.0 * SCALE / displayPixels;
        int correction = 0;
        guide = -1;
        for (int anchor : anchors) {
            for (Integer target : new Integer[]{stops.floor(anchor), stops.ceiling(anchor)}) {
                if (target == null) continue;
                int delta = target - anchor;
                if (delta < min || delta > max || Math.abs(delta) >= best) continue;
                guide = target;
                correction = delta;
                best = Math.abs(delta);
            }
        }
        if (guide >= 0) return correction;
        // The grid is anchored at the window origin, in its logical pixels, independently of zoom.
        int anchor = anchors[0];
        long line = Math.round((double) anchor * sourcePixels / SCALE / gridStep);
        int grid = (int) Math.round((double) line * gridStep * SCALE / sourcePixels);
        int delta = grid - anchor;
        if (delta < min || delta > max) return 0;
        guide = grid;
        return delta;
    }
}
