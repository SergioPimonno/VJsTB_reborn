package com.vjstb.ledscheme.deviceengine.spi;

import java.time.Instant;
import java.util.Map;
import java.util.List;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;

/** Optional adapter SPI belongs to Engine's classloader, never to the base host. */
public interface DeviceAdapterFactory {
    String id();
    String sourceKind();
    Set<String> capabilities();
    /** Metadata only: no connection, discovery or SDK initialization. Old adapter binaries
     * inherit an unspecified profile; this is not a claim of hardware compatibility. */
    default Profile profile() { return Profile.unspecified(); }
    Adapter connect(Cancellation cancellation) throws Exception;

    record Profile(String protocol, String version, String evidence,
                   Set<String> models, Set<String> firmwareVersions) {
        public Profile {
            text(protocol, 128, false); text(version, 128, true);
            if (!Set.of("unknown", "hypothesis", "documented", "fixture", "hardware").contains(evidence))
                throw new IllegalArgumentException("Invalid profile evidence");
            models = names(models, 128); firmwareVersions = names(firmwareVersions, 128);
        }
        public static Profile unspecified() { return new Profile("unspecified", null, "unknown", Set.of(), Set.of()); }
    }
    /** Identity reported for this sample, independent of an IP address or scene placement. */
    record Identity(String model, String firmware) {
        public Identity { text(model, 128, true); text(firmware, 128, true); }
        public static Identity unknown() { return new Identity(null, null); }
    }
    static Set<String> names(Set<String> values, int limit) {
        if (values == null || values.size() > limit) throw new IllegalArgumentException("Metadata set too large or missing");
        var copy = Set.copyOf(values); copy.forEach(v -> text(v, 128, false)); return copy;
    }
    private static void text(String value, int limit, boolean nullable) {
        if (value == null && nullable) return;
        if (value == null || value.isBlank() || value.length() > limit || value.chars().anyMatch(Character::isISOControl))
            throw new IllegalArgumentException("Invalid or oversized metadata text");
    }

    interface Adapter extends AutoCloseable {
        Sample poll(Cancellation cancellation) throws Exception;
        /** Cached descriptors for the latest sample; no extra I/O. Old Engine
         * binaries ignore this method, old adapters inherit an empty list. */
        default List<Port> ports() { return List.of(); }
        @Override void close() throws Exception;
    }
    final class Cancellation {
        private final AtomicBoolean cancelled = new AtomicBoolean();
        public void cancel() { cancelled.set(true); }
        public boolean cancelled() { return cancelled.get() || Thread.currentThread().isInterrupted(); }
        public void check() throws InterruptedException { if (cancelled()) throw new InterruptedException("Adapter operation cancelled"); }
    }
    record Field(Object value, String unit, String quality, long ttlMs, String reasonCode, Instant deviceTime) {
        public Field {
            if (!Set.of("observed", "unknown", "unsupported").contains(quality) || ttlMs < 0)
                throw new IllegalArgumentException("Invalid field quality/TTL");
            if (value != null && !(value instanceof String || value instanceof Boolean || value instanceof Number))
                throw new IllegalArgumentException("Only scalar field values are supported");
            if (value instanceof Number && !Set.of(Byte.class, Short.class, Integer.class, Long.class,
                    Float.class, Double.class, java.math.BigInteger.class, java.math.BigDecimal.class).contains(value.getClass()))
                throw new IllegalArgumentException("Mutable/custom numbers are not supported");
            if (value instanceof Double d && !Double.isFinite(d) || value instanceof Float f && !Float.isFinite(f))
                throw new IllegalArgumentException("Non-finite field value");
            if (value instanceof String s && s.length() > 16_384
                    || value instanceof java.math.BigInteger integerValue && integerValue.bitLength() > 256
                    || value instanceof java.math.BigDecimal decimalValue && (decimalValue.precision() > 128 || Math.abs((long) decimalValue.scale()) > 1024))
                throw new IllegalArgumentException("Field value exceeds scalar size limit");
            text(unit, 128, true); text(reasonCode, 128, true);
            boolean missing = quality.equals("unknown") || quality.equals("unsupported");
            if (missing && (value != null || reasonCode == null || reasonCode.isBlank()) || !missing && value == null)
                throw new IllegalArgumentException("Unknown/unsupported must be null with a reason; observed must have a value");
        }
    }
    /** Explicit physical port semantics. Metric names point to sample field IDs;
     * connector spelling, numeric order and ready bits do not imply a role. */
    record Port(String id, String label, String role, Map<String,String> metrics) {
        public Port {
            text(id, 128, false); text(label, 128, false);
            if (!Set.of("LED_DATA", "CONTROL", "NETWORK", "VIDEO", "POWER", "UNKNOWN").contains(role))
                throw new IllegalArgumentException("Invalid port role");
            metrics = Map.copyOf(metrics);
            if (metrics.size() > 32) throw new IllegalArgumentException("Too many port metrics");
            metrics.forEach((key, field) -> { text(key, 128, false); text(field, 128, false); });
        }
    }
    static List<Port> validatePorts(List<Port> ports, Map<String,Field> fields) {
        ports = List.copyOf(ports); if (ports.size() > 256) throw new IllegalArgumentException("Too many ports");
        var ids = new java.util.HashSet<String>();
        for (var port : ports) {
            if (!ids.add(port.id()) || !fields.keySet().containsAll(port.metrics().values()))
                throw new IllegalArgumentException("Duplicate port or missing metric field");
        }
        return ports;
    }
    record Sample(String deviceId, String identityQuality, Map<String, Field> fields, Identity identity) {
        /** Preserve the original constructor descriptor for independently packaged adapters. */
        public Sample(String deviceId, String identityQuality, Map<String, Field> fields) {
            this(deviceId, identityQuality, fields, Identity.unknown());
        }
        public Sample {
            text(deviceId, 256, false);
            if (!Set.of("confirmed", "provisional", "fixture").contains(identityQuality))
                throw new IllegalArgumentException("Stable device identity required");
            if (fields.size() > 1024) throw new IllegalArgumentException("Too many fields in one sample");
            fields = Map.copyOf(fields); fields.keySet().forEach(k -> text(k, 128, false));
            java.util.Objects.requireNonNull(identity, "Sample identity required");
        }
    }
}
