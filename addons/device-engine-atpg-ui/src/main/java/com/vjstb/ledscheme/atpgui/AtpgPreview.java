package com.vjstb.ledscheme.atpgui;

import com.vjstb.ledscheme.deviceatpg.PatternFrame;
import java.awt.image.BufferedImage;
import java.util.concurrent.CancellationException;
import java.util.function.BooleanSupplier;

/** Sample a bounded thumbnail in source coordinates; export continues to use every source pixel. */
public final class AtpgPreview {
    public static final int MAX_WIDTH = 960, MAX_HEIGHT = 540;
    public static BufferedImage render(PatternFrame frame, BooleanSupplier cancelled) {
        var s = frame.spec(); double scale = Math.min(1, Math.min(MAX_WIDTH / (double) s.width(), MAX_HEIGHT / (double) s.height()));
        int width = Math.max(1, (int) Math.floor(s.width() * scale)), height = Math.max(1, (int) Math.floor(s.height() * scale));
        if (cancelled.getAsBoolean() || Thread.currentThread().isInterrupted()) throw new CancellationException();
        var image = new BufferedImage(width, height, BufferedImage.TYPE_INT_RGB);
        for (int y = 0; y < height; y++) {
            if (cancelled.getAsBoolean() || Thread.currentThread().isInterrupted()) throw new CancellationException();
            int sy = sample(y,height,s.height());
            for (int x = 0; x < width; x++) image.setRGB(x, y, frame.rgbAt(sample(x,width,s.width()),sy));
        }
        return image;
    }
    private static int sample(int pixel,int previewSize,int sourceSize) {
        return previewSize==1 ? (sourceSize-1)/2 : (int)((long)pixel*(sourceSize-1)/(previewSize-1));
    }
    private AtpgPreview() { }
}
