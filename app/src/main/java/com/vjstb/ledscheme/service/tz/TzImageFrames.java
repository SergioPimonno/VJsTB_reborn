package com.vjstb.ledscheme.service.tz;

import java.awt.*;
import java.awt.image.BufferedImage;

/** One contain/crop operation for all output formats; original masks are never modified. */
public final class TzImageFrames {
    private TzImageFrames() { }
    public static BufferedImage fit(BufferedImage src, double aspect, boolean crop) {
        int w = Math.max(1, (int) Math.round(1400 * Math.min(1, aspect)));
        int h = Math.max(1, (int) Math.round(1400 * Math.min(1, 1 / aspect)));
        BufferedImage out = new BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = out.createGraphics();
        try {
            g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BICUBIC);
            double sx = (double) w / src.getWidth(), sy = (double) h / src.getHeight();
            double scale = crop ? Math.max(sx, sy) : Math.min(sx, sy);
            int dw = (int) Math.round(src.getWidth() * scale), dh = (int) Math.round(src.getHeight() * scale);
            g.drawImage(src, (w - dw) / 2, (h - dh) / 2, dw, dh, null);
        } finally { g.dispose(); }
        return out;
    }
}
