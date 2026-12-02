package com.vjstb.ledscheme.deviceedid;

import java.util.ArrayList;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import static com.vjstb.ledscheme.deviceedid.EdidReader.*;

/** Bounded read-only CTA rev3 / DisplayID 1.2, 1.3, 2.0 interpretation. Never modifies extension bytes. */
public final class EdidExtensions {
    public record DataBlock(int offset, int tag, int revision, String payloadHex, Map<String, String> fields) {
        public DataBlock { fields = java.util.Collections.unmodifiableMap(new LinkedHashMap<>(fields)); }
    }
    /** DisplayID vertical fields stay encoded. Interlace/stereo does not get a guessed frame rate. */
    public record DetailedTiming(int offset, long pixelClockHz, int horizontalActive, int horizontalBlanking,
                                 int verticalActiveEncoded, int verticalBlankingEncoded, int horizontalFrontPorch,
                                 int horizontalSyncWidth, int verticalFrontPorch, int verticalSyncWidth,
                                 boolean positiveHorizontalSync, boolean positiveVerticalSync, int flags,
                                 boolean geometryChecksPassed, Double progressiveFrameHz) {}
    public record Extension(int block, String type, int revision, boolean checksPassed, Map<String, String> fields,
                            List<DataBlock> dataBlocks, List<Timing> ctaTimings, List<DetailedTiming> displayIdTimings) {
        public Extension { fields = java.util.Collections.unmodifiableMap(new LinkedHashMap<>(fields)); dataBlocks = List.copyOf(dataBlocks);
            ctaTimings = List.copyOf(ctaTimings); displayIdTimings = List.copyOf(displayIdTimings); }
    }
    static List<Extension> read(byte[] b, List<Block> blocks, List<Issue> issues) {
        var result = new ArrayList<Extension>();
        for (var block : blocks) {
            if (block.index() == 0 || block.tag() != 2 && block.tag() != 0x70) continue;
            int o = block.index() * 128;
            var fields = new LinkedHashMap<String, String>(); var data = new ArrayList<DataBlock>();
            var cta = new ArrayList<Timing>(); var display = new ArrayList<DetailedTiming>();
            int revision = u(b, o + 1);
            boolean supported = block.tag() == 2 ? revision == 3 : revision == 0x12 || revision == 0x13 || revision == 0x20;
            if (!supported) limit(issues, "extension_revision_not_decoded", o + 1);
            if (block.checksumRemainder() == 0 && supported) {
                if (block.tag() == 2) cta(b, o, fields, data, cta, issues); else displayId(b, o, fields, data, display, issues);
            }
            boolean pass = supported && issues.stream().noneMatch(i -> i.block() == block.index() && i.severity() == Severity.ERROR);
            if (!pass) { fields.clear(); cta.clear(); display.clear();
                // Retain bounded raw descriptors for diagnostics, suppress semantics from a damaged extension.
                data.replaceAll(d -> new DataBlock(d.offset(), d.tag(), d.revision(), d.payloadHex(), Map.of())); }
            limit(issues, "extension_partial", o);
            result.add(new Extension(block.index(), block.tag() == 2 ? "CTA" : "DisplayID", revision, pass, fields, data, cta, display));
        }
        return List.copyOf(result);
    }
    private static void cta(byte[] b, int o, Map<String,String> fields, List<DataBlock> data, List<Timing> timings, List<Issue> issues) {
        int end = u(b, o + 2), flags = u(b, o + 3);
        if (end != 0 && (end < 4 || end > 127)) { error(issues, "extension_bounds", o + 2); return; }
        fields.put("underscan", Boolean.toString((flags & 128) != 0)); fields.put("basicAudio", Boolean.toString((flags & 64) != 0));
        fields.put("ycbcr444", Boolean.toString((flags & 32) != 0)); fields.put("ycbcr422", Boolean.toString((flags & 16) != 0));
        fields.put("declaredNativeDtdCount", Integer.toString(flags & 15));
        if (end == 0) { if (!zero(b, o + 4, o + 127)) error(issues, "extension_padding", o + 4); return; }
        int p = o + 4;
        while (p < o + end) {
            int header = u(b, p), tag = header >>> 5, size = header & 31;
            if (p + 1 + size > o + end) { error(issues, "extension_bounds", p); return; }
            var f = new LinkedHashMap<String, String>();
            if (tag == 2) {
                if (size == 0) error(issues, "extension_payload", p);
                var ids = new ArrayList<String>();
                for (int j = p + 1; j <= p + size; j++) {
                    int svd = u(b, j);
                    if ((svd & 127) == 0) { limit(issues, "cta_vic_not_interpreted", j); continue; }
                    boolean nativeFlag = ((svd - 1) & 64) == 0 && (svd & 128) != 0;
                    int vic = ((svd - 1) & 64) == 0 ? svd & 127 : svd;
                    ids.add(Integer.toString(vic) + (nativeFlag ? " (native)" : ""));
                }
                f.put("vicCodes", String.join(", ", ids)); // No VIC-to-mode table or bandwidth claim.
            } else if (tag == 3) {
                if (size < 3) error(issues, "extension_payload", p); else f.put("vendorOui", "%06X".formatted(le(b, p + 1, 3)));
            } else if (tag == 7) {
                if (size == 0) error(issues, "extension_payload", p); else f.put("extendedTag", "%02X".formatted(u(b, p + 1)));
            }
            data.add(new DataBlock(p, tag, -1, hex(b, p + 1, p + 1 + size), f)); p += size + 1;
        }
        while (p + 18 <= o + 127 && !zero(b, p, p + 18)) {
            if (le(b, p, 2) == 0) limit(issues, "cta_descriptor_not_decoded", p);
            else timings.add(EdidReader.timing(b, p, issues));
            p += 18;
        }
        if (!zero(b, p, o + 127)) error(issues, "extension_padding", p);
        // Native-count/preferred-mode relationships across multiple CTA extensions are not inferred.
    }
    private static void displayId(byte[] b, int o, Map<String,String> fields, List<DataBlock> data,
                                  List<DetailedTiming> timings, List<Issue> issues) {
        int size = u(b, o + 2), end = o + 5 + size;
        if (size > 121) { error(issues, "extension_bounds", o + 2); return; }
        int sum = 0; for (int p = o + 1; p <= end; p++) sum += u(b, p);
        if ((sum & 255) != 0) { error(issues, "displayid_checksum", end); return; }
        if (!zero(b, end + 1, o + 127)) error(issues, "extension_padding", end + 1);
        fields.put("productTypeCode", Integer.toString(u(b, o + 3))); fields.put("declaredContinuationCount", Integer.toString(u(b, o + 4)));
        fields.put("sectionChecksum", "passed");
        int p = o + 5;
        while (p < end) {
            if (end - p < 3) { error(issues, "extension_bounds", p); return; }
            int tag = u(b, p), revision = u(b, p + 1), length = u(b, p + 2);
            if (p + 3 + length > end) { error(issues, "extension_bounds", p); return; }
            var f = new LinkedHashMap<String, String>();
            boolean type1 = u(b, o + 1) < 0x20 && tag == 3;
            boolean type7 = u(b, o + 1) == 0x20 && tag == 0x22;
            if (type1 || type7) {
                // Revision 2 changes preferred/4:2:0 meaning and can enlarge records. Preserve it until supported.
                if (revision > 1) limit(issues, "displayid_timing_revision_not_decoded", p + 1);
                else if (length == 0 || length % 20 != 0) error(issues, "extension_payload", p + 2);
                else {
                    f.put("timingType", type1 ? "I" : "VII");
                    for (int t = p + 3; t < p + 3 + length; t += 20) timings.add(displayTiming(b, t, type7, issues));
                }
            }
            data.add(new DataBlock(p, tag, revision, hex(b, p + 3, p + 3 + length), f)); p += 3 + length;
        }
    }
    private static DetailedTiming displayTiming(byte[] b, int p, boolean type7, List<Issue> issues) {
        long clock = (le(b, p, 3) + 1L) * (type7 ? 1000 : 10000);
        int flags = u(b, p + 3), ha = le(b, p + 4, 2) + 1, hb = le(b, p + 6, 2) + 1;
        int hf = (le(b, p + 8, 2) & 0x7fff) + 1, hs = le(b, p + 10, 2) + 1;
        int va = le(b, p + 12, 2) + 1, vb = le(b, p + 14, 2) + 1;
        int vf = (le(b, p + 16, 2) & 0x7fff) + 1, vs = le(b, p + 18, 2) + 1;
        boolean geometry = hf + hs <= hb && vf + vs <= vb;
        if (!geometry) error(issues, "dtd_geometry", p);
        boolean supportedFlags = (flags & 0x70) == 0 && (flags & 15) <= 8;
        if (!supportedFlags) limit(issues, "displayid_timing_flags_not_interpreted", p + 3);
        Double hz = geometry && supportedFlags ? (double) clock / ((long) (ha + hb) * (va + vb)) : null;
        return new DetailedTiming(p, clock, ha, hb, va, vb, hf, hs, vf, vs, (u(b, p + 9) & 128) != 0,
                (u(b, p + 17) & 128) != 0, flags, geometry, hz);
    }
    private static String hex(byte[] b, int from, int to) { return HexFormat.of().formatHex(b, from, to); }
    private static int u(byte[] b, int p) { return b[p] & 255; }
    private static int le(byte[] b, int p, int size) { int value = 0; for (int i = 0; i < size; i++) value |= u(b, p + i) << (i * 8); return value; }
    private static boolean zero(byte[] b, int from, int to) { for (int p = from; p < to; p++) if (b[p] != 0) return false; return true; }
    private static void error(List<Issue> issues, String code, int offset) { issues.add(new Issue(Severity.ERROR, code, offset / 128, offset)); }
    private static void limit(List<Issue> issues, String code, int offset) { issues.add(new Issue(Severity.LIMITATION, code, offset / 128, offset)); }
    private EdidExtensions() {}
}
