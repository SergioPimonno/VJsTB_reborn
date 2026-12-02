package com.vjstb.ledscheme.deviceengine.spi;

import java.time.Instant;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;

/** Optional adapter SPI belongs to Engine's classloader, never to the base host. */
public interface DeviceAdapterFactory {
    String id();
    String sourceKind();
    Set<String> capabilities();
    Adapter connect(Cancellation cancellation) throws Exception;

    interface Adapter extends AutoCloseable {
        Sample poll(Cancellation cancellation) throws Exception;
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
            boolean missing = quality.equals("unknown") || quality.equals("unsupported");
            if (missing && (value != null || reasonCode == null || reasonCode.isBlank()) || !missing && value == null)
                throw new IllegalArgumentException("Unknown/unsupported must be null with a reason; observed must have a value");
        }
    }
    record Sample(String deviceId, String identityQuality, Map<String, Field> fields) {
        public Sample {
            if (deviceId == null || deviceId.isBlank() || !Set.of("confirmed", "provisional", "fixture").contains(identityQuality))
                throw new IllegalArgumentException("Stable device identity required");
            fields = Map.copyOf(fields);
            if (fields.size() > 1024) throw new IllegalArgumentException("Too many fields in one sample");
        }
    }
}
