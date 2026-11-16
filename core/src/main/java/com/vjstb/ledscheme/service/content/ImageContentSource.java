package com.vjstb.ledscheme.service.content;

import java.awt.Graphics2D;
import java.awt.image.BufferedImage;

/** Статичная картинка (PNG, JPG, WebP…). Всегда один и тот же кадр. */
public final class ImageContentSource implements ContentSource {

    private final BufferedImage image;

    public ImageContentSource(BufferedImage source) {
        this.image = toArgb(source);
    }

    static BufferedImage toArgb(BufferedImage src) {
        if (src.getType() == BufferedImage.TYPE_INT_ARGB) {
            return src;
        }
        BufferedImage out = new BufferedImage(src.getWidth(), src.getHeight(), BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = out.createGraphics();
        try {
            g.drawImage(src, 0, 0, null);
        } finally {
            g.dispose();
        }
        return out;
    }

    @Override
    public int width() {
        return image.getWidth();
    }

    @Override
    public int height() {
        return image.getHeight();
    }

    @Override
    public double durationSec() {
        return 0;
    }

    @Override
    public BufferedImage frame(double tSec, boolean loop) {
        return image;
    }
}
