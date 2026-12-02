package com.vjstb.ledscheme.devicecoex;

import java.math.BigInteger;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;

/**
 * Offline interpretation of output-card values from NovaStar SNMP Instructions V1.5.0,
 * printed pages 13-14. This is not an SNMP client or a registered Engine adapter.
 * The transport must supply decimal text without passing Counter64 through floating point.
 * Missing/malformed fields stay unknown; a healthy backup operating state alone never
 * establishes backup readiness. No I/O, threads, caching, device identity or freshness here.
 */
public final class CoexDecoder {
    private static final String OUTPUT = "1.3.6.1.4.1.319.10.10.30.5.";
    private static final BigInteger MAX_COUNTER64 = BigInteger.ONE.shiftLeft(64).subtract(BigInteger.ONE);
    private CoexDecoder() {}

    public enum Quality { OBSERVED, UNKNOWN }

    /** A decoded wire fact. UNKNOWN always has null value and a diagnostic reason. */
    public record Reading(Object value, Quality quality, String reason, String sourceOid) {
        public Reading {
            Objects.requireNonNull(quality);
            Objects.requireNonNull(reason);
            if (quality == Quality.UNKNOWN ? value != null || reason.isBlank() : value == null)
                throw new IllegalArgumentException("Inconsistent reading");
            if (value != null && !(value instanceof String || value instanceof Integer || value instanceof Boolean))
                throw new IllegalArgumentException("Only immutable scalar values");
        }
    }

    /**
     * Reads one explicitly selected output slot. Counts above 64 exceed this decoder's
     * single-Counter64 representation; this is a decoder limit, not a hardware claim.
     * OIDs are exact keys from the document, without guessing additional instance suffixes.
     */
    public static Map<String, Reading> decode(int slot, Map<String, String> values) {
        if (slot < 1) throw new IllegalArgumentException("Output slot must be positive");
        Objects.requireNonNull(values);
        String oid = OUTPUT + slot;
        String key = "slot." + slot;
        var result = new LinkedHashMap<String, Reading>();
        Reading count = integer(values, oid + ".1", 64);
        result.put(key + ".portCount", count);
        Reading speed = integer(values, oid + ".2", Integer.MAX_VALUE);
        result.put(key + ".linkSpeedMbps", remap(speed, Map.of(0, 1000, 2, 5000, 3, 10000)));
        if (count.quality() == Quality.UNKNOWN) return Collections.unmodifiableMap(result);

        String linksOid = oid + ".3";
        String rawBits = values.get(linksOid);
        BigInteger bits = counter64(rawBits);
        for (int port = 1; port <= (Integer) count.value(); port++) {
            String p = key + ".port." + port;
            String poid = oid + ".4." + port;
            result.put(p + ".link", bits == null ? unknown(rawBits == null ? "missing" : "invalid_counter64", linksOid)
                    : observed(bits.testBit(port - 1) ? "down" : "up", linksOid));
            result.put(p + ".receivingCards", integer(values, poid + ".1", Integer.MAX_VALUE));
            // Index is retained as a raw nonnegative number, not inferred as configured/ready.
            result.put(p + ".backupPortIndex", integer(values, poid + ".3.1", Integer.MAX_VALUE));
            result.put(p + ".backupOperatingState", remap(integer(values, poid + ".3.2", Integer.MAX_VALUE),
                    Map.of(0, "normal", 1, "warning", 2, "fault")));
            Reading rawBackupLink = integer(values, poid + ".3.3", Integer.MAX_VALUE);
            result.put(p + ".backupLinkRaw", rawBackupLink);
            result.put(p + ".backupLink", unknown(rawBackupLink.quality() == Quality.OBSERVED
                    ? "undocumented_enum" : rawBackupLink.reason(), poid + ".3.3"));
            result.put(p + ".backupReady", unknown("readiness_not_derivable", null));
        }
        return Collections.unmodifiableMap(result);
    }

    private static Reading integer(Map<String, String> values, String oid, int max) {
        String raw = values.get(oid);
        if (raw == null) return unknown("missing", oid);
        if (!raw.matches("[0-9]{1,10}")) return unknown("invalid_integer", oid);
        long n = Long.parseLong(raw); // at most ten decimal digits; cannot overflow long
        return n > max ? unknown("out_of_range", oid) : observed((int) n, oid);
    }

    private static BigInteger counter64(String raw) {
        if (raw == null || !raw.matches("[0-9]{1,20}")) return null;
        BigInteger n = new BigInteger(raw);
        return n.compareTo(MAX_COUNTER64) <= 0 ? n : null;
    }

    private static Reading remap(Reading raw, Map<Integer, ?> known) {
        if (raw.quality() == Quality.UNKNOWN) return raw;
        Object value = known.get((Integer) raw.value());
        return value == null ? unknown("unknown_enum", raw.sourceOid()) : observed(value, raw.sourceOid());
    }

    private static Reading observed(Object value, String oid) { return new Reading(value, Quality.OBSERVED, "", oid); }
    private static Reading unknown(String reason, String oid) { return new Reading(null, Quality.UNKNOWN, reason, oid); }
}
