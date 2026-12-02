package com.vjstb.ledscheme.deviceedid;

import java.util.List;
import java.util.Objects;

/** Generate a replacement DTD from explicit timings, retaining the rest of an existing EDID. No device I/O. */
public final class EdidTimingEditor {
    /** Progressive, mono, separate digital sync with positive front/sync/back porches and no borders. */
    public record Timing(long pixelClockHz, int horizontalActive, int horizontalBlanking,
                         int verticalActive, int verticalBlanking, int horizontalFrontPorch,
                         int horizontalSyncWidth, int verticalFrontPorch, int verticalSyncWidth,
                         boolean positiveHorizontalSync, boolean positiveVerticalSync) {
        public Timing {
            if (pixelClockHz < 10_000_000 || pixelClockHz > 655_350_000 || pixelClockHz % 10_000 != 0)
                throw new IllegalArgumentException("Pixel clock must be 10..655.35 MHz in exact 10 kHz steps; no implicit rounding");
            range(horizontalActive, 1, 4095, "horizontal active"); range(horizontalBlanking, 1, 4095, "horizontal blanking");
            range(verticalActive, 1, 4095, "vertical active"); range(verticalBlanking, 1, 4095, "vertical blanking");
            range(horizontalFrontPorch, 1, 1023, "horizontal front porch"); range(horizontalSyncWidth, 1, 1023, "horizontal sync");
            range(verticalFrontPorch, 1, 63, "vertical front porch"); range(verticalSyncWidth, 1, 63, "vertical sync");
            if (horizontalFrontPorch + horizontalSyncWidth >= horizontalBlanking || verticalFrontPorch + verticalSyncWidth >= verticalBlanking)
                throw new IllegalArgumentException("Front porch, sync and back porch must fit blanking and all be positive");
        }
    }
    public record Result(EdidReader.Document document, EdidDiff.Result diff, List<String> limitations) {
        public Result { limitations = List.copyOf(limitations); }
    }
    /** Slot is 0..3, and must already contain a decoded progressive DTD. Other descriptors are not replaced. */
    public static Result replace(EdidReader.Document source, int slot, Timing timing) {
        Objects.requireNonNull(source); Objects.requireNonNull(timing); range(slot, 0, 3, "DTD slot");
        if (source.identity() == null || source.issues().stream().anyMatch(i -> i.severity() == EdidReader.Severity.ERROR && i.block() == 0))
            throw new IllegalArgumentException("Base block must pass the implemented checks and be EDID 1.3/1.4");
        int offset = 54 + slot * 18;
        var old = source.timings().stream().filter(t -> t.offset() == offset).findFirst()
                .orElseThrow(() -> new IllegalArgumentException("Selected slot is not a supported existing DTD"));
        // Border/SPWG layouts are not inferred. A supported source mode remains progressive and mono.
        if (old.progressiveFrameHz() == null || (old.flags() & 0xe1) != 0)
            throw new IllegalArgumentException("Only borderless progressive mono separate-sync DTDs can be edited");
        byte[] bytes = source.bytes(); int clock = (int) (timing.pixelClockHz() / 10_000);
        put(bytes, offset, clock); put(bytes, offset + 1, clock >>> 8);
        put(bytes, offset + 2, timing.horizontalActive()); put(bytes, offset + 3, timing.horizontalBlanking());
        put(bytes, offset + 4, ((timing.horizontalActive() >>> 8) << 4) | (timing.horizontalBlanking() >>> 8));
        put(bytes, offset + 5, timing.verticalActive()); put(bytes, offset + 6, timing.verticalBlanking());
        put(bytes, offset + 7, ((timing.verticalActive() >>> 8) << 4) | (timing.verticalBlanking() >>> 8));
        put(bytes, offset + 8, timing.horizontalFrontPorch()); put(bytes, offset + 9, timing.horizontalSyncWidth());
        put(bytes, offset + 10, ((timing.verticalFrontPorch() & 15) << 4) | (timing.verticalSyncWidth() & 15));
        put(bytes, offset + 11, ((timing.horizontalFrontPorch() >>> 8) << 6) | ((timing.horizontalSyncWidth() >>> 8) << 4)
                | ((timing.verticalFrontPorch() >>> 4) << 2) | (timing.verticalSyncWidth() >>> 4));
        // Physical image dimensions (12..14) and zero borders (15..16) belong to the source display.
        put(bytes, offset + 17, 0x18 | (timing.positiveHorizontalSync() ? 2 : 0) | (timing.positiveVerticalSync() ? 4 : 0));
        int sum = 0; for (int i = 0; i < 127; i++) sum += bytes[i] & 255; put(bytes, 127, -sum);
        var result = EdidReader.read(bytes);
        return new Result(result, EdidDiff.compare(source, result), List.of("calculated_timing_not_device_verified",
                "other_modes_ranges_and_extensions_preserved_not_reconciled"));
    }
    private static void range(int value, int min, int max, String field) {
        if (value < min || value > max) throw new IllegalArgumentException(field + " must be " + min + ".." + max);
    }
    private static void put(byte[] bytes, int offset, int value) { bytes[offset] = (byte) value; }
    private EdidTimingEditor() {}
}
