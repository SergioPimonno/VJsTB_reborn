package com.vjstb.ledscheme.deviceatpg;

import com.vjstb.ledscheme.ui.StreamingPngWriter;
import java.awt.image.BufferedImage;
import java.awt.image.DataBufferInt;
import java.io.IOException;
import java.io.InterruptedIOException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.util.Objects;
import java.util.concurrent.CancellationException;
import java.util.function.BooleanSupplier;

/** Deterministic 8-bit RGB code-value patterns. No renderer loop, output device or color calibration. */
public final class PatternFrame {
    public enum Pattern { RED, GREEN, BLUE, WHITE, BLACK, COLOR_BARS, GRAYSCALE_H, GRAYSCALE_V, CHECKER, PIXEL_GRID, GEOMETRY, MOVING_BAR, FRAME_ID }
    private static final int[] BARS = {0xffffff, 0xffff00, 0x00ffff, 0x00ff00, 0xff00ff, 0xff0000, 0x0000ff, 0x000000};

    /** Resource budgets, not display limits; callers can explicitly choose larger budgets. */
    public record Budget(long maxPixels, int maxRowPixels) {
        public static final Budget DEFAULT = new Budget(268_435_456L, 1_000_000);
        public Budget {
            if (maxPixels <= 0 || maxRowPixels <= 0 || maxRowPixels > (Integer.MAX_VALUE - 1) / 4)
                throw new IllegalArgumentException("Invalid resource budget");
        }
    }
    /** frameId is an unsigned 64-bit bit pattern; movement wraps modulo width. */
    public record Spec(Pattern pattern, int width, int height, int cell, int barWidth, int step, long frameId) {
        public Spec {
            Objects.requireNonNull(pattern);
            if (width <= 0 || height <= 0 || cell <= 0 || barWidth <= 0 || barWidth > width || step <= 0)
                throw new IllegalArgumentException("Dimensions, cell, bar and step must be positive; bar <= width");
            if (pattern == Pattern.FRAME_ID && ((long) cell * 8 > width || (long) cell * 8 > height))
                throw new IllegalArgumentException("FRAME_ID needs an 8x8 cell area");
        }
    }

    private final Spec spec;
    private final int barPosition;

    public PatternFrame(Spec spec, Budget budget) {
        this.spec = Objects.requireNonNull(spec); Objects.requireNonNull(budget);
        if (spec.width() > budget.maxRowPixels() || (long) spec.width() * spec.height() > budget.maxPixels())
            throw new IllegalArgumentException("Frame exceeds the supplied resource budget");
        barPosition = (int) ((Long.remainderUnsigned(spec.frameId(), spec.width()) * (spec.step() % (long) spec.width())) % spec.width());
    }
    public Spec spec() { return spec; }
    public int rgbAt(int x, int y) {
        if (x < 0 || y < 0 || x >= spec.width() || y >= spec.height()) throw new IndexOutOfBoundsException("Pixel outside frame");
        return pixel(x, y);
    }
    private int pixel(int x, int y) {
        return switch (spec.pattern()) {
            case RED -> 0xff0000; case GREEN -> 0x00ff00; case BLUE -> 0x0000ff;
            case WHITE -> 0xffffff; case BLACK -> 0;
            case COLOR_BARS -> BARS[(int) ((long) x * 8 / spec.width())];
            case GRAYSCALE_H -> gray(x, spec.width());
            case GRAYSCALE_V -> gray(y, spec.height());
            case CHECKER -> ((x / spec.cell() + y / spec.cell()) & 1) == 0 ? 0 : 0xffffff;
            case PIXEL_GRID -> x % spec.cell() == 0 || y % spec.cell() == 0 ? 0xffffff : 0;
            case GEOMETRY -> x == 0 || y == 0 || x == spec.width() - 1 || y == spec.height() - 1 ? 0xffffff
                    : x == spec.width() / 2 || y == spec.height() / 2 ? 0xff0000 : 0;
            case MOVING_BAR -> Math.floorMod(x - barPosition, spec.width()) < spec.barWidth() ? 0xffffff : 0;
            case FRAME_ID -> frameBit(x, y);
        };
    }
    private int frameBit(int x, int y) {
        int cx = x / spec.cell(), cy = y / spec.cell();
        if (cx >= 8 || cy >= 8) return 0;
        int bit = cy * 8 + cx;
        return ((spec.frameId() >>> bit) & 1L) == 0 ? 0 : 0xffffff;
    }
    private static int gray(int position, int size) {
        int code = size == 1 ? 0 : (int) ((long) position * 255 / (size - 1));
        return code * 0x010101;
    }

    /** Streams rows through the existing host writer. Never replaces an existing target. */
    public void writePng(Path target, BooleanSupplier cancelled) throws IOException {
        Objects.requireNonNull(target); Objects.requireNonNull(cancelled);
        Path absolute = target.toAbsolutePath().normalize();
        if (Files.exists(absolute, LinkOption.NOFOLLOW_LINKS)) throw new java.nio.file.FileAlreadyExistsException(absolute.toString());
        Path parent = absolute.getParent();
        if (parent == null || !Files.isDirectory(parent)) throw new IOException("Output directory must already exist");
        if (cancelled.getAsBoolean()) throw new CancellationException("Pattern export cancelled");
        Path temporary = Files.createTempFile(parent, ".atpg-", ".png");
        try {
            try (var writer = new StreamingPngWriter(temporary.toFile(), spec.width(), spec.height(), false)) {
                var row = new BufferedImage(spec.width(), 1, BufferedImage.TYPE_INT_RGB);
                int[] rgb = ((DataBufferInt) row.getRaster().getDataBuffer()).getData();
                for (int y = 0; y < spec.height(); y++) {
                    if (Thread.currentThread().isInterrupted()) throw new InterruptedIOException("Pattern export interrupted");
                    if (cancelled.getAsBoolean()) throw new CancellationException("Pattern export cancelled");
                    for (int x = 0; x < spec.width(); x++) rgb[x] = pixel(x, y);
                    writer.writeRows(row, 1);
                }
            }
            if (Thread.currentThread().isInterrupted()) throw new InterruptedIOException("Pattern export interrupted");
            if (cancelled.getAsBoolean()) throw new CancellationException("Pattern export cancelled");
            // Same-directory publication, no REPLACE_EXISTING (including a target appearing during export).
            Files.move(temporary, absolute);
        } finally {
            Files.deleteIfExists(temporary);
        }
    }
}
