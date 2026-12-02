package com.vjstb.ledscheme.deviceatpg;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import javax.imageio.ImageIO;
import java.io.InterruptedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.CancellationException;
import java.util.concurrent.atomic.AtomicInteger;
import static com.vjstb.ledscheme.deviceatpg.PatternFrame.*;
import static org.junit.jupiter.api.Assertions.*;

/** Pixel-level evidence and file lifecycle checks; no physical output or monitor acceptance. */
class PatternFrameTest {
    @TempDir Path temp;
    private static PatternFrame frame(Pattern p, int w, int h, int cell, int bar, int step, long id) {
        return new PatternFrame(new Spec(p, w, h, cell, bar, step, id), Budget.DEFAULT);
    }
    private static PatternFrame frame(Pattern p, int w, int h) { return frame(p, w, h, 2, Math.min(2, w), 1, 0); }
    private void assertNoTemporaryFiles() throws Exception {
        try (var files = Files.list(temp)) { assertFalse(files.anyMatch(p -> p.getFileName().toString().startsWith(".atpg-"))); }
    }
    @Test void solidsUseExactFullRangeCodeValues() {
        Pattern[] p = {Pattern.RED, Pattern.GREEN, Pattern.BLUE, Pattern.WHITE, Pattern.BLACK};
        int[] rgb = {0xff0000, 0x00ff00, 0x0000ff, 0xffffff, 0};
        for (int i = 0; i < p.length; i++) {
            var f = frame(p[i], 11, 7);
            assertEquals(rgb[i], f.rgbAt(0, 0)); assertEquals(rgb[i], f.rgbAt(10, 6));
        }
    }
    @Test void barsCoverOddWidthWithoutGapsOrResampling() {
        var f = frame(Pattern.COLOR_BARS, 17, 3);
        int[] expected = {0xffffff,0xffffff,0xffffff,0xffff00,0xffff00,0x00ffff,0x00ffff,0x00ff00,0x00ff00,
                0xff00ff,0xff00ff,0xff0000,0xff0000,0x0000ff,0x0000ff,0,0};
        for (int x = 0; x < expected.length; x++) assertEquals(expected[x], f.rgbAt(x, 2), "x=" + x);
    }
    @Test void grayscaleHasAll256CodesAndHandlesOnePixel() {
        var h = frame(Pattern.GRAYSCALE_H, 256, 2);
        var v = frame(Pattern.GRAYSCALE_V, 2, 256);
        for (int n = 0; n < 256; n++) { assertEquals(n * 0x010101, h.rgbAt(n, 1)); assertEquals(n * 0x010101, v.rgbAt(1, n)); }
        assertEquals(0, frame(Pattern.GRAYSCALE_H, 1, 5).rgbAt(0, 4));
        assertEquals(0x111111, frame(Pattern.GRAYSCALE_H, 16, 1).rgbAt(1, 0));
    }
    @Test void checkerGridAndGeometryHaveExactOnePixelBoundaries() {
        var checker = frame(Pattern.CHECKER, 7, 5);
        assertEquals(0, checker.rgbAt(1, 1)); assertEquals(0xffffff, checker.rgbAt(2, 1));
        assertEquals(0xffffff, checker.rgbAt(1, 2)); assertEquals(0, checker.rgbAt(2, 2));
        var grid = frame(Pattern.PIXEL_GRID, 7, 5);
        assertEquals(0, grid.rgbAt(1, 1)); assertEquals(0xffffff, grid.rgbAt(2, 1)); assertEquals(0xffffff, grid.rgbAt(1, 4));
        var geometry = frame(Pattern.GEOMETRY, 5, 5); int white = 0, red = 0, black = 0;
        for (int y = 0; y < 5; y++) for (int x = 0; x < 5; x++) {
            switch (geometry.rgbAt(x, y)) { case 0xffffff -> white++; case 0xff0000 -> red++; case 0 -> black++; default -> fail("Unexpected color"); }
        }
        assertEquals(16, white); assertEquals(5, red); assertEquals(4, black);
    }
    @Test void movingBarWrapsAndPreservesUnsignedFrameId() {
        var a = frame(Pattern.MOVING_BAR, 10, 2, 1, 3, 1, 9);
        for (int x = 0; x < 10; x++) assertEquals(x == 9 || x < 2 ? 0xffffff : 0, a.rgbAt(x, 1));
        var unsignedMax = frame(Pattern.MOVING_BAR, 10, 2, 1, 3, 3, -1L);
        for (int x = 0; x < 10; x++) assertEquals(x >= 5 && x <= 7 ? 0xffffff : 0, unsignedMax.rgbAt(x, 0));
        var full = frame(Pattern.MOVING_BAR, 10, 2, 1, 10, 17, 123);
        for (int x = 0; x < 10; x++) assertEquals(0xffffff, full.rgbAt(x, 1));
    }
    @Test void frameIdUsesAll64BitsWithoutFloatOrFontDependency() {
        var f = frame(Pattern.FRAME_ID, 18, 19, 2, 1, 1, 0x8000000000000001L);
        for (int bit = 0; bit < 64; bit++) assertEquals(bit == 0 || bit == 63 ? 0xffffff : 0, f.rgbAt((bit % 8) * 2, (bit / 8) * 2));
        assertEquals(0, f.rgbAt(17, 18));
        assertThrows(IllegalArgumentException.class, () -> frame(Pattern.FRAME_ID, 15, 16, 2, 1, 1, 0));
    }
    @ParameterizedTest @EnumSource(Pattern.class)
    void streamedPngRoundTripPreservesAllPixelsAndRgbDepth(Pattern pattern) throws Exception {
        var f = frame(pattern, 23, 19, 2, 4, 3, 37);
        Path png = temp.resolve(pattern + ".png"); f.writePng(png, () -> false);
        var image = ImageIO.read(png.toFile()); assertNotNull(image);
        assertEquals(23, image.getWidth()); assertEquals(19, image.getHeight());
        assertFalse(image.getColorModel().hasAlpha()); assertArrayEquals(new int[]{8,8,8}, image.getColorModel().getComponentSize());
        for (int y = 0; y < 19; y++) for (int x = 0; x < 23; x++) assertEquals(f.rgbAt(x, y), image.getRGB(x, y) & 0xffffff);
        assertNoTemporaryFiles();
    }
    @Test void widthAbove16kIsStreamedWithoutFullFrameBuffer() throws Exception {
        Path png = temp.resolve("wide.png"); frame(Pattern.GEOMETRY, 30_001, 3).writePng(png, () -> false);
        var image = ImageIO.read(png.toFile()); assertEquals(30_001, image.getWidth());
        assertEquals(0xffffff, image.getRGB(30_000, 1) & 0xffffff);
        assertEquals(0xff0000, image.getRGB(15_000, 1) & 0xffffff);
    }
    @Test void refusesExistingTargetAndCleansUpCancelledExport() throws Exception {
        Path existing = temp.resolve("existing.png"); Files.writeString(existing, "keep me");
        var f = frame(Pattern.COLOR_BARS, 100, 100);
        assertThrows(java.nio.file.FileAlreadyExistsException.class, () -> f.writePng(existing, () -> false));
        assertEquals("keep me", Files.readString(existing));
        Path cancelled = temp.resolve("cancelled.png"); var checks = new AtomicInteger();
        assertThrows(CancellationException.class, () -> f.writePng(cancelled, () -> checks.incrementAndGet() > 5));
        assertFalse(Files.exists(cancelled)); assertNoTemporaryFiles();
    }
    @Test void targetCreatedDuringExportIsNotReplaced() throws Exception {
        Path target = temp.resolve("race.png"); var calls = new AtomicInteger();
        assertThrows(java.nio.file.FileAlreadyExistsException.class, () -> frame(Pattern.RED, 4, 4).writePng(target, () -> {
            if (calls.incrementAndGet() == 3) try { Files.writeString(target, "other writer"); } catch (Exception e) { throw new RuntimeException(e); }
            return false;
        }));
        assertEquals("other writer", Files.readString(target)); assertNoTemporaryFiles();
    }
    @Test void interruptionCancelsAndKeepsInterruptFlag() throws Exception {
        Path png = temp.resolve("interrupted.png");
        Thread.currentThread().interrupt();
        try {
            assertThrows(InterruptedIOException.class, () -> frame(Pattern.BLUE, 10, 10).writePng(png, () -> false));
            assertTrue(Thread.currentThread().isInterrupted()); assertFalse(Files.exists(png));
        } finally { Thread.interrupted(); }
        assertNoTemporaryFiles();
    }
    @Test void resourceAndCoordinateChecksPrecedeAllocation() {
        assertThrows(IllegalArgumentException.class, () -> new PatternFrame(new Spec(Pattern.RED, 1000, 1000, 1, 1, 1, 0), new Budget(100, 1000)));
        assertThrows(IllegalArgumentException.class, () -> new PatternFrame(new Spec(Pattern.RED, 1001, 1, 1, 1, 1, 0), new Budget(2000, 1000)));
        assertThrows(IllegalArgumentException.class, () -> new Budget(1, Integer.MAX_VALUE));
        assertThrows(IllegalArgumentException.class, () -> frame(Pattern.RED, 0, 1));
        assertThrows(IndexOutOfBoundsException.class, () -> frame(Pattern.RED, 1, 1).rgbAt(1, 0));
        assertThrows(IndexOutOfBoundsException.class, () -> frame(Pattern.RED, 1, 1).rgbAt(0, -1));
    }
}
