package com.vjstb.ledscheme.deviceengine;

import com.vjstb.ledscheme.deviceengine.spi.DeviceAdapterFactory;
import com.vjstb.ledscheme.deviceengine.spi.DeviceAdapterFactory.*;
import static org.junit.jupiter.api.Assertions.*;
import java.time.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.*;
import java.util.function.BooleanSupplier;
import org.junit.jupiter.api.Test;

class EngineRuntimeTest {
    static final Instant NOW = Instant.parse("2026-12-02T10:00:00Z");
    static Sample sample() { return new Sample("sim:one", "fixture", Map.of(
            "backup", new Field(false, null, "observed", 100, null, null),
            "traffic", new Field(null, "Mbit/s", "unknown", 100, "counter_unavailable", null),
            "port2", new Field(null, null, "unsupported", 100, "no_port", null))); }
    static DeviceAdapterFactory factory(Adapter adapter, AtomicInteger connections) { return new DeviceAdapterFactory() {
        public String id() { return "fixture-adapter"; }
        public String sourceKind() { return "simulation"; }
        public Set<String> capabilities() { return Set.of(); }
        public Adapter connect(Cancellation c) { connections.incrementAndGet(); return adapter; }
    }; }
    static void await(BooleanSupplier condition) throws Exception {
        long end = System.nanoTime() + TimeUnit.SECONDS.toNanos(3);
        while (!condition.getAsBoolean() && System.nanoTime() < end) Thread.sleep(2);
        assertTrue(condition.getAsBoolean(), "Asynchronous transition did not complete");
    }
    @SuppressWarnings("unchecked") static Map<String, Map<String, Object>> fields(Map<String, Object> snapshot) {
        return (Map<String, Map<String, Object>>) ((List<Map<String, Object>>) snapshot.get("devices")).getFirst().get("fields");
    }
    static boolean hasSample(EngineRuntime engine) { return !((List<?>) engine.snapshot().get("devices")).isEmpty(); }
    static long engineThreads() { return Thread.getAllStackTraces().keySet().stream()
            .filter(t -> t.isAlive() && t.getName().startsWith("AVE-DeviceEngine-")).count(); }

    @Test void idleAndReadOnlyOperationsDoNotStartCollector() throws Exception {
        long before = engineThreads();
        try (var addon = new DeviceEngineAddon()) {
            for (int i = 0; i < 50; i++) for (var op : addon.operations()) op.handler().call(Map.of());
            assertEquals("READY_IDLE", addon.registry().status().get("state")); assertEquals(before, engineThreads());
        }
    }
    @Test void twoReadersShareOneCollectorAndSnapshotsAreDeeplyImmutable() throws Exception {
        AtomicInteger connections = new AtomicInteger(), reads = new AtomicInteger(), closes = new AtomicInteger(), notifications = new AtomicInteger();
        Adapter adapter = new Adapter() {
            public Sample poll(Cancellation c) { reads.incrementAndGet(); return sample(); }
            public void close() { closes.incrementAndGet(); }
        };
        long before = engineThreads();
        try (var engine = new EngineRuntime(Clock.fixed(NOW, ZoneOffset.UTC), System::nanoTime, 30_000, 500)) {
            var one = engine.subscribe(notifications::incrementAndGet); var two = engine.subscribe(notifications::incrementAndGet);
            var factory = factory(adapter, connections); engine.start(factory); engine.start(factory); await(() -> hasSample(engine));
            for (int i = 0; i < 100; i++) { engine.snapshot(); engine.status(); }
            assertEquals(1, connections.get()); assertEquals(1, reads.get()); assertTrue(notifications.get() >= 4);
            var snapshot = engine.snapshot();
            assertThrows(UnsupportedOperationException.class, () -> snapshot.put("revision", 0));
            assertThrows(UnsupportedOperationException.class, () -> fields(snapshot).get("backup").put("value", true));
            assertEquals(false, fields(snapshot).get("backup").get("value"));
            assertNull(fields(snapshot).get("traffic").get("value")); assertEquals("unknown", fields(snapshot).get("traffic").get("quality"));
            assertEquals("unsupported", fields(snapshot).get("port2").get("quality"));
            one.close(); two.close(); engine.stop(); engine.stop(); assertEquals(1, closes.get());
            assertEquals("stale", fields(engine.snapshot()).get("backup").get("quality"));
        }
        await(() -> engineThreads() == before);
    }
    @Test void ttlUsesMonotonicAgeAndRecoveredSampleBecomesObserved() throws Exception {
        AtomicLong nanos = new AtomicLong(); AtomicInteger reads = new AtomicInteger(); Semaphore allow = new Semaphore(1);
        Adapter adapter = new Adapter() {
            public Sample poll(Cancellation c) throws Exception { allow.acquire(); c.check(); reads.incrementAndGet(); return sample(); }
            public void close() { }
        };
        try (var engine = new EngineRuntime(Clock.fixed(NOW, ZoneOffset.UTC), nanos::get, 5, 1000)) {
            engine.start(factory(adapter, new AtomicInteger())); await(() -> hasSample(engine));
            nanos.set(TimeUnit.MILLISECONDS.toNanos(101));
            assertEquals("stale", fields(engine.snapshot()).get("backup").get("quality"));
            assertNull(fields(engine.snapshot()).get("traffic").get("value"));
            long oldRevision = (long) engine.status().get("revision"); allow.release();
            await(() -> (long) engine.status().get("revision") > oldRevision && reads.get() == 2);
            assertEquals("observed", fields(engine.snapshot()).get("backup").get("quality"));
            assertEquals(0L, fields(engine.snapshot()).get("backup").get("ageMs"));
        }
    }
    @Test void readFailureKeepsLastValueStaleAndRecoveryUsesSameDevice() throws Exception {
        AtomicInteger reads = new AtomicInteger(); AtomicBoolean recover = new AtomicBoolean();
        Adapter adapter = new Adapter() {
            public Sample poll(Cancellation c) throws Exception {
                if (reads.incrementAndGet() > 1 && !recover.get()) throw new java.io.IOException("fixture offline"); return sample(); }
            public void close() { }
        };
        try (var engine = new EngineRuntime(Clock.fixed(NOW, ZoneOffset.UTC), System::nanoTime, 10, 500)) {
            engine.start(factory(adapter, new AtomicInteger())); await(() -> "adapter_read_failed".equals(engine.status().get("error")));
            assertEquals(false, fields(engine.snapshot()).get("backup").get("value"));
            assertEquals("stale", fields(engine.snapshot()).get("backup").get("quality"));
            recover.set(true); await(() -> engine.status().get("error") == null);
            assertEquals("observed", fields(engine.snapshot()).get("backup").get("quality"));
        }
    }
    @Test void stopCancelsInflightAndLateResultCannotRepopulateCache() throws Exception {
        CountDownLatch entered = new CountDownLatch(1), exit = new CountDownLatch(1); AtomicInteger closes = new AtomicInteger();
        Adapter adapter = new Adapter() {
            public Sample poll(Cancellation c) throws Exception {
                entered.countDown(); try { exit.await(); } catch (InterruptedException ignored) { /* deliberately returns late */ }
                return sample(); }
            public void close() { closes.incrementAndGet(); }
        };
        try (var engine = new EngineRuntime(Clock.systemUTC(), System::nanoTime, 10, 500)) {
            engine.start(factory(adapter, new AtomicInteger())); assertTrue(entered.await(2, TimeUnit.SECONDS)); engine.stop();
            assertFalse(hasSample(engine)); assertEquals("READY_IDLE", engine.status().get("state")); assertEquals(1, closes.get());
        } finally { exit.countDown(); }
    }
    @Test void nonCooperativeTimeoutNeverStartsSecondCollector() throws Exception {
        CountDownLatch release = new CountDownLatch(1); AtomicInteger connections = new AtomicInteger(), closes = new AtomicInteger();
        Adapter adapter = new Adapter() {
            public Sample poll(Cancellation c) {
                while (release.getCount() > 0) try { release.await(); } catch (InterruptedException ignored) { }
                return sample(); }
            public void close() { closes.incrementAndGet(); }
        };
        var engine = new EngineRuntime(Clock.systemUTC(), System::nanoTime, 5, 50);
        try {
            var factory = factory(adapter, connections); engine.start(factory);
            await(() -> "ERROR".equals(engine.status().get("state"))); engine.start(factory); assertEquals(1, connections.get());
            assertThrows(IllegalStateException.class, engine::stop);
            assertThrows(IllegalStateException.class, () -> engine.start(factory)); assertFalse(hasSample(engine));
        } finally { release.countDown(); engine.close(); await(() -> engineThreads() == 0); }
        assertEquals(1, closes.get());
    }
    @Test void failingCloseRequiresRestartAndEpochChangesAcrossInstances() throws Exception {
        var engine = new EngineRuntime(Clock.systemUTC(), System::nanoTime, 30_000, 200);
        var other = new EngineRuntime(); assertNotEquals(engine.status().get("engineEpoch"), other.status().get("engineEpoch")); other.close();
        var factory = factory(new Adapter() {
            public Sample poll(Cancellation c) { return sample(); }
            public void close() { throw new IllegalStateException("fixture close failure"); }
        }, new AtomicInteger());
        engine.start(factory); await(() -> hasSample(engine)); assertThrows(IllegalStateException.class, engine::stop);
        assertThrows(IllegalStateException.class, () -> engine.start(factory)); engine.close();
    }
    @Test void valuesRejectMutableNumbersAndFakeMissingValues() {
        assertThrows(IllegalArgumentException.class, () -> new Field(false, null, "unknown", 10, "unknown", null));
        assertThrows(IllegalArgumentException.class, () -> new Field(new AtomicInteger(), null, "observed", 10, null, null));
        assertThrows(IllegalArgumentException.class, () -> new Field(Double.NaN, null, "observed", 10, null, null));
        var mutable = new HashMap<String, Field>(); mutable.put("a", new Field(0, null, "observed", 10, null, null));
        var sample = new Sample("sim:one", "fixture", mutable); mutable.clear(); assertEquals(1, sample.fields().size());
    }
}
