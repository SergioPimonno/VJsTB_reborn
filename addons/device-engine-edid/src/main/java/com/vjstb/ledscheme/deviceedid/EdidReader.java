package com.vjstb.ledscheme.deviceedid;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HexFormat;
import java.util.List;
import java.util.Objects;

/** Offline EDID base and bounded extension reader. No device I/O, repair, mode selection or compatibility claims. */
public final class EdidReader {
    public static final int BLOCK_BYTES = 128;
    public static final int MAX_BYTES = BLOCK_BYTES * 256;
    public static final int MAX_HEX_CHARS = MAX_BYTES * 4;
    private static final byte[] HEADER = HexFormat.of().parseHex("00ffffffffffff00");

    public enum Severity { ERROR, LIMITATION }
    public record Issue(Severity severity, String code, int block, int offset) {}
    public record Block(int index, int tag, int checksumRemainder, String interpretation) {}
    public record Identity(String manufacturer, int productCode, long serialNumber) {}

    /** Vertical fields stay exactly as encoded; interlaced field/frame interpretation is not inferred. */
    public record Timing(int offset, long pixelClockHz, int horizontalActive, int horizontalBlanking,
                         int verticalActiveEncoded, int verticalBlankingEncoded,
                         int horizontalSyncOffset, int horizontalSyncWidth,
                         int verticalSyncOffsetEncoded, int verticalSyncWidthEncoded,
                         int flags, boolean geometryChecksPassed, Double progressiveFrameHz) {
        public boolean interlaced() { return (flags & 0x80) != 0; }
    }

    public static final class Document {
        private final byte[] bytes;
        private final List<Block> blocks;
        private final List<Issue> issues;
        private final Identity identity;
        private final List<Timing> timings;
        private final List<EdidExtensions.Extension> extensions;

        private Document(byte[] bytes, List<Block> blocks, List<Issue> issues,
                         Identity identity, List<Timing> timings, List<EdidExtensions.Extension> extensions) {
            this.bytes = bytes;
            this.blocks = List.copyOf(blocks);
            this.issues = List.copyOf(issues);
            this.identity = identity;
            this.timings = List.copyOf(timings);
            this.extensions = List.copyOf(extensions);
        }
        public byte[] bytes() { return bytes.clone(); }
        public String hex() {
            var result = new StringBuilder(bytes.length * 3);
            for (int i = 0; i < bytes.length; i += 16) {
                result.append(HexFormat.ofDelimiter(" ").formatHex(bytes, i, i + 16)).append('\n');
            }
            return result.toString();
        }
        public List<Block> blocks() { return blocks; }
        public List<Issue> issues() { return issues; }
        public Identity identity() { return identity; }
        public List<Timing> timings() { return timings; }
        public List<EdidExtensions.Extension> extensions() { return extensions; }
        public int version() { return u(bytes, 18); }
        public int revision() { return u(bytes, 19); }
        public int declaredExtensions() { return u(bytes, 126); }
        /** Only the documented checks; this is deliberately not called EDID validity/conformance. */
        public boolean checksPassed() { return issues.stream().noneMatch(i -> i.severity() == Severity.ERROR); }
    }

    public static Document read(byte[] input) {
        Objects.requireNonNull(input, "EDID bytes");
        if (input.length < BLOCK_BYTES || input.length > MAX_BYTES || input.length % BLOCK_BYTES != 0)
            throw new IllegalArgumentException("EDID must contain 1..256 complete 128-byte blocks");
        byte[] bytes = input.clone();
        var blocks = new ArrayList<Block>();
        var issues = new ArrayList<Issue>();
        for (int block = 0; block < bytes.length / BLOCK_BYTES; block++) {
            int offset = block * BLOCK_BYTES, sum = 0;
            for (int i = offset; i < offset + BLOCK_BYTES; i++) sum += u(bytes, i);
            int tag = u(bytes, offset), remainder = sum & 255;
            String interpretation = block == 0 ? "base" : switch (tag) {
                case 0x02 -> "CTA: bounded partial interpretation; see extension checks";
                case 0x70 -> "DisplayID: bounded partial interpretation; see extension checks";
                default -> "unknown extension: preserved, not decoded";
            };
            blocks.add(new Block(block, tag, remainder, interpretation));
            if (remainder != 0) issues.add(new Issue(Severity.ERROR, "checksum", block, offset + 127));
            if (block != 0 && tag != 0x02 && tag != 0x70) issues.add(new Issue(Severity.LIMITATION, "extension_not_decoded", block, offset));
        }
        boolean header = Arrays.equals(HEADER, Arrays.copyOf(bytes, HEADER.length));
        if (!header) issues.add(new Issue(Severity.ERROR, "header", 0, 0));
        if (u(bytes, 126) + 1 != blocks.size()) issues.add(new Issue(Severity.ERROR, "extension_count", 0, 126));
        boolean version = u(bytes, 18) == 1 && (u(bytes, 19) == 3 || u(bytes, 19) == 4);
        if (!version) issues.add(new Issue(Severity.LIMITATION, "base_version_not_decoded", 0, 18));
        Identity identity = null;
        var timings = new ArrayList<Timing>();
        // Never present decoded values from a damaged or unsupported base block as trusted data.
        if (header && blocks.getFirst().checksumRemainder() == 0 && version) {
            int manufacturer = (u(bytes, 8) << 8) | u(bytes, 9);
            StringBuilder name = new StringBuilder(3);
            boolean manufacturerValid = (manufacturer & 0x8000) == 0;
            for (int shift : new int[]{10, 5, 0}) {
                int letter = (manufacturer >> shift) & 31;
                manufacturerValid &= letter >= 1 && letter <= 26;
                name.append((char) ('A' + letter - 1));
            }
            if (!manufacturerValid) issues.add(new Issue(Severity.ERROR, "manufacturer_code", 0, 8));
            identity = new Identity(manufacturerValid ? name.toString() : null,
                    little(bytes, 10, 2), Integer.toUnsignedLong(little(bytes, 12, 4)));
            // SPWG notebook panels reinterpret the second descriptor's flags and later text blocks.
            boolean spwg = (u(bytes, 54) != 0 || u(bytes, 55) != 0) && (u(bytes, 72) != 0 || u(bytes, 73) != 0)
                    && u(bytes, 90) == 0 && u(bytes, 91) == 0 && u(bytes, 93) == 0xfe
                    && u(bytes, 108) == 0 && u(bytes, 109) == 0 && u(bytes, 111) == 0xfe
                    && (u(bytes, 121) == 1 || u(bytes, 121) == 2) && u(bytes, 122) <= 1;
            if (spwg) issues.add(new Issue(Severity.LIMITATION, "spwg_not_decoded", 0, 54));
            for (int offset = 54; !spwg && offset <= 108; offset += 18) {
                if (little(bytes, offset, 2) != 0) timings.add(timing(bytes, offset, issues));
            }
            issues.add(new Issue(Severity.LIMITATION, "other_base_fields_not_decoded", 0, 20));
        }
        var extensions = EdidExtensions.read(bytes, blocks, issues);
        for (var extension : extensions) {
            var old = blocks.get(extension.block());
            blocks.set(extension.block(), new Block(old.index(), old.tag(), old.checksumRemainder(), extension.type()
                    + (extension.checksPassed() ? ": partial interpretation; see limits" : ": preserved, not decoded (unsupported or damaged)")));
        }
        return new Document(bytes, blocks, issues, identity, timings, extensions);
    }

    static Timing timing(byte[] b, int o, List<Issue> issues) {
        long clock = little(b, o, 2) * 10_000L;
        int ha = u(b, o + 2) | ((u(b, o + 4) & 0xf0) << 4);
        int hb = u(b, o + 3) | ((u(b, o + 4) & 0x0f) << 8);
        int va = u(b, o + 5) | ((u(b, o + 7) & 0xf0) << 4);
        int vb = u(b, o + 6) | ((u(b, o + 7) & 0x0f) << 8);
        int hso = u(b, o + 8) | ((u(b, o + 11) & 0xc0) << 2);
        int hsw = u(b, o + 9) | ((u(b, o + 11) & 0x30) << 4);
        int vso = (u(b, o + 10) >> 4) | ((u(b, o + 11) & 0x0c) << 2);
        int vsw = (u(b, o + 10) & 0x0f) | ((u(b, o + 11) & 0x03) << 4);
        int flags = u(b, o + 17);
        boolean geometry = ha > 0 && va > 0 && hb > 0 && vb > 0 && hsw > 0 && vsw > 0
                && hso + hsw <= hb && vso + vsw <= vb;
        if (!geometry) issues.add(new Issue(Severity.ERROR, "dtd_geometry", o / 128, o));
        boolean progressive = (flags & 0x80) == 0;
        boolean separateSync = (flags & 0x18) == 0x18;
        boolean mono = (flags & 0x60) == 0;
        boolean borderless = u(b, o + 15) == 0 && u(b, o + 16) == 0;
        if (!progressive) issues.add(new Issue(Severity.LIMITATION, "interlace_not_normalized", o / 128, o + 17));
        if (!separateSync || !mono) issues.add(new Issue(Severity.LIMITATION, "sync_or_stereo_not_interpreted", o / 128, o + 17));
        if (!borderless) issues.add(new Issue(Severity.LIMITATION, "border_not_interpreted", o / 128, o + 15));
        Double hz = geometry && progressive && separateSync && mono && borderless
                ? (double) clock / ((long) (ha + hb) * (va + vb)) : null;
        return new Timing(o, clock, ha, hb, va, vb, hso, hsw, vso, vsw, flags, geometry, hz);
    }

    /** HEX permits ASCII whitespace only; no offsets, prefixes or comments are silently discarded. */
    public static Document readHex(String input) {
        Objects.requireNonNull(input, "HEX text");
        if (input.length() > MAX_HEX_CHARS) throw new IllegalArgumentException("HEX input too large");
        var digits = new StringBuilder();
        for (int i = 0; i < input.length(); i++) {
            char c = input.charAt(i);
            if (c == ' ' || c == '\t' || c == '\r' || c == '\n') continue;
            if ((c >= '0' && c <= '9') || (c >= 'a' && c <= 'f') || (c >= 'A' && c <= 'F')) digits.append(c);
            else throw new IllegalArgumentException("Non-hex character at position " + i);
            if (digits.length() > MAX_BYTES * 2) throw new IllegalArgumentException("Too many EDID bytes");
        }
        if (digits.length() % 2 != 0) throw new IllegalArgumentException("HEX needs complete byte pairs");
        return read(HexFormat.of().parseHex(digits));
    }

    private static int u(byte[] b, int i) { return b[i] & 255; }
    private static int little(byte[] b, int offset, int count) {
        int value = 0;
        for (int i = 0; i < count; i++) value |= u(b, offset + i) << (8 * i);
        return value;
    }
    private EdidReader() {}
}
