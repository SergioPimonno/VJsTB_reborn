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
import java.util.Arrays;
import java.util.concurrent.CancellationException;
import java.util.function.BooleanSupplier;

/** Deterministic 8-bit RGB code-value patterns. No renderer loop, output device or color calibration. */
public final class PatternFrame {
    public enum Pattern { RED, GREEN, BLUE, WHITE, BLACK, COLOR_BARS, GRAYSCALE_H, GRAYSCALE_V, CHECKER, PIXEL_GRID, GEOMETRY, MOVING_BAR, FRAME_ID,
        GAMMA_RAMP_H, GAMMA_RAMP_V, FRAME_LABEL }
    private static final int[] BARS = {0xffffff, 0xffff00, 0x00ffff, 0x00ff00, 0xff00ff, 0xff0000, 0x0000ff, 0x000000};
    // Five-bit rows, top to bottom. Small deterministic digits; no platform font or smoothing.
    private static final int[][] DIGITS = {
        {14,17,19,21,25,17,14}, {4,12,4,4,4,4,14}, {14,17,1,2,4,8,31},
        {30,1,1,14,1,1,30}, {2,6,10,18,31,2,2}, {31,16,16,30,1,1,30},
        {14,16,16,30,17,17,14}, {31,1,2,4,8,8,8}, {14,17,17,14,17,17,14}, {14,17,17,15,1,1,14}
    };

    /** Resource budgets, not display limits; callers can explicitly choose larger budgets. */
    public record Budget(long maxPixels, int maxRowPixels) {
        public static final Budget DEFAULT = new Budget(268_435_456L, 1_000_000);
        public Budget {
            if (maxPixels <= 0 || maxRowPixels <= 0 || maxRowPixels > (Integer.MAX_VALUE - 1) / 4)
                throw new IllegalArgumentException("Invalid resource budget");
        }
    }
    /** frameId is an unsigned 64-bit bit pattern; movement wraps modulo width. */
    public record Spec(Pattern pattern, int width, int height, int cell, int barWidth, int step, long frameId, double gamma) {
        /** Preserve the original constructor for callers of the static pattern core. */
        public Spec(Pattern pattern, int width, int height, int cell, int barWidth, int step, long frameId) {
            this(pattern, width, height, cell, barWidth, step, frameId, 2.2);
        }
        public Spec {
            Objects.requireNonNull(pattern);
            if (width <= 0 || height <= 0 || cell <= 0 || barWidth <= 0 || barWidth > width || step <= 0)
                throw new IllegalArgumentException("Dimensions, cell, bar and step must be positive; bar <= width");
            if (pattern == Pattern.FRAME_ID && ((long) cell * 8 > width || (long) cell * 8 > height))
                throw new IllegalArgumentException("FRAME_ID needs an 8x8 cell area");
            if (!Double.isFinite(gamma) || gamma <= 0) throw new IllegalArgumentException("Gamma must be positive and finite");
            if (pattern == Pattern.FRAME_LABEL && ((long) (Long.toUnsignedString(frameId).length() * 6 - 1) * cell > width || (long) cell * 7 > height))
                throw new IllegalArgumentException("FRAME_LABEL must fit all digits: reduce cell size or increase frame dimensions");
        }
    }

    private final Spec spec;
    private final int barPosition;
    private final String frameLabel;
    private final int labelX, labelY;

    public PatternFrame(Spec spec, Budget budget) {
        this.spec = Objects.requireNonNull(spec); Objects.requireNonNull(budget);
        if (spec.width() > budget.maxRowPixels() || (long) spec.width() * spec.height() > budget.maxPixels())
            throw new IllegalArgumentException("Frame exceeds the supplied resource budget");
        barPosition = (int) ((Long.remainderUnsigned(spec.frameId(), spec.width()) * (spec.step() % (long) spec.width())) % spec.width());
        frameLabel = Long.toUnsignedString(spec.frameId());
        labelX = spec.pattern() == Pattern.FRAME_LABEL ? (spec.width() - (frameLabel.length() * 6 - 1) * spec.cell()) / 2 : 0;
        labelY = spec.pattern() == Pattern.FRAME_LABEL ? (spec.height() - 7 * spec.cell()) / 2 : 0;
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
            case FRAME_LABEL -> labelPixel(x, y);
            case GAMMA_RAMP_H -> gammaGray(x, spec.width());
            case GAMMA_RAMP_V -> gammaGray(y, spec.height());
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
    private int gammaGray(int position, int size) {
        if (size == 1 || position == 0) return 0;
        if (position == size - 1) return 0xffffff;
        double normalized = size == 1 ? 0 : position / (double) (size - 1);
        int code = (int) StrictMath.round(255 * StrictMath.pow(normalized, 1 / spec.gamma()));
        return code * 0x010101;
    }
    private int labelPixel(int x, int y) {
        if (x < labelX || y < labelY) return 0;
        int cx = (x - labelX) / spec.cell(), cy = (y - labelY) / spec.cell(), digit = cx / 6, column = cx % 6;
        if (digit >= frameLabel.length() || column >= 5 || cy >= 7) return 0;
        return (DIGITS[frameLabel.charAt(digit) - '0'][cy] & (1 << (4 - column))) == 0 ? 0 : 0xffffff;
    }
    private boolean identicalRows() {
        return switch (spec.pattern()) {
            case RED, GREEN, BLUE, WHITE, BLACK, COLOR_BARS, GRAYSCALE_H, GAMMA_RAMP_H, MOVING_BAR -> true;
            default -> false;
        };
    }

    /** Full-resolution immutable-by-convention frame for display backends. Validate before allocation. */
    public BufferedImage render(long maxPixels, BooleanSupplier cancelled) {
        Objects.requireNonNull(cancelled);
        long pixels = (long) spec.width() * spec.height();
        if (maxPixels < 1 || pixels > maxPixels || pixels > Integer.MAX_VALUE - 8L)
            throw new IllegalArgumentException("Frame exceeds the playback pixel budget");
        checkRenderCancellation(cancelled);
        var image = new BufferedImage(spec.width(), spec.height(), BufferedImage.TYPE_INT_RGB);
        int[] rgb = ((DataBufferInt) image.getRaster().getDataBuffer()).getData();
        for (int y = 0; y < spec.height(); y++) {
            checkRenderCancellation(cancelled);
            int offset = y * spec.width();
            if (y > 0 && identicalRows()) System.arraycopy(rgb, 0, rgb, offset, spec.width());
            else if (spec.pattern() == Pattern.GAMMA_RAMP_V)
                Arrays.fill(rgb, offset, offset + spec.width(), gammaGray(y, spec.height()));
            else for (int x = 0; x < spec.width(); x++) rgb[offset + x] = pixel(x, y);
        }
        return image;
    }
    private static void checkRenderCancellation(BooleanSupplier cancelled) {
        if (Thread.currentThread().isInterrupted() || cancelled.getAsBoolean())
            throw new CancellationException("Pattern rendering cancelled");
    }

    /** Packed RGB code values, one reusable row. Caller owns the stream; no flush/close or colour conversion. */
    public void writeRgb24(java.io.OutputStream destination, BooleanSupplier cancelled) throws IOException {
        Objects.requireNonNull(destination); Objects.requireNonNull(cancelled);
        byte[] row = new byte[Math.multiplyExact(spec.width(), 3)];
        for (int y = 0; y < spec.height(); y++) {
            if (Thread.currentThread().isInterrupted()) throw new InterruptedIOException("Pattern export interrupted");
            if (cancelled.getAsBoolean()) throw new CancellationException("Pattern export cancelled");
            if (spec.pattern() == Pattern.GAMMA_RAMP_V) Arrays.fill(row, (byte) gammaGray(y, spec.height()));
            else if (y == 0 || !identicalRows()) for (int x = 0; x < spec.width(); x++) {
                int rgb = pixel(x, y), offset = x * 3;
                row[offset] = (byte) (rgb >>> 16); row[offset + 1] = (byte) (rgb >>> 8); row[offset + 2] = (byte) rgb;
            }
            destination.write(row);
        }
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
                    if (spec.pattern() == Pattern.GAMMA_RAMP_V) Arrays.fill(rgb, gammaGray(y, spec.height()));
                    else if (y == 0 || !identicalRows()) for (int x = 0; x < spec.width(); x++) rgb[x] = pixel(x, y);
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
