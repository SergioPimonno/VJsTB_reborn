package com.vjstb.ledscheme.deviceengine;

import com.vjstb.ledscheme.deviceengine.spi.DeviceAdapterFactory;
import com.vjstb.ledscheme.deviceengine.spi.DeviceAdapterFactory.*;
import org.junit.jupiter.api.Test;
import java.time.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.*;
import static org.junit.jupiter.api.Assertions.*;

/** A new serial/model/firmware must not overwrite telemetry from the previous
 * device. Profiles are declarations, and legacy adapters remain binary compatible. */
class AdapterContractTest {
    private static Sample sample(String id, String model, String firmware) {
        return new Sample(id, "fixture", Map.of("link", new Field(false, null, "observed", 1000, null, null)), new Identity(model, firmware));
    }
    private static DeviceAdapterFactory factory(Profile profile, Set<String> capabilities, Adapter adapter) {
        return new DeviceAdapterFactory() {
            public String id() { return "contract-fixture"; }
            public String sourceKind() { return "simulation"; }
            public Set<String> capabilities() { return capabilities; }
            public Profile profile() { return profile; }
            public Adapter connect(Cancellation c) { return adapter; }
        };
    }
    private static Adapter constant(Sample sample) {
        return new Adapter() { public Sample poll(Cancellation c) { return sample; } public void close() { } };
    }
    private static EngineRuntime engine() { return new EngineRuntime(Clock.systemUTC(), System::nanoTime, 5, 500); }
    @SuppressWarnings("unchecked") private static Map<String, Object> device(EngineRuntime engine) {
        return ((List<Map<String, Object>>) engine.snapshot().get("devices")).getFirst();
    }

    @Test void declaredProfileAndReportedIdentityAreDistinctAndDeeplyImmutable() throws Exception {
        Set<String> models = new HashSet<>(Set.of("Model-A")), caps = new HashSet<>(Set.of("port.link"));
        var profile = new Profile("test-wire", "1.5", "fixture", models, Set.of("1.5.0")); models.clear();
        try (var runtime = engine()) {
            runtime.start(factory(profile, caps, constant(sample("fixture:serial:one", "Model-A", "1.5.0")))); caps.clear();
            EngineRuntimeTest.await(() -> EngineRuntimeTest.hasSample(runtime));
            var data = device(runtime); assertEquals("Model-A", data.get("model")); assertEquals("1.5.0", data.get("firmware"));
            @SuppressWarnings("unchecked") var adapter = (Map<String, Object>) data.get("adapter");
            assertEquals(List.of("port.link"), adapter.get("capabilities")); assertEquals(List.of("Model-A"), adapter.get("models"));
            assertEquals("fixture", adapter.get("evidence"));
            assertThrows(UnsupportedOperationException.class, () -> adapter.put("protocol", "changed"));
            @SuppressWarnings("unchecked") var supported = (List<String>) adapter.get("models");
            assertThrows(UnsupportedOperationException.class, () -> supported.add("other"));
            @SuppressWarnings("unchecked") var source = (Map<String, Object>) EngineRuntimeTest.fields(runtime.snapshot()).get("link").get("source");
            assertEquals("1.5.0", source.get("firmware"));
        }
    }

    @Test void legacyConstructorAndDefaultProfileDoNotInventFirmwareOrCompatibility() throws Exception {
        Sample old = new Sample("fixture:one", "fixture", Map.of());
        var oldFactory = EngineRuntimeTest.factory(constant(old), new AtomicInteger());
        assertEquals(Profile.unspecified(), oldFactory.profile());
        try (var runtime = engine()) {
            runtime.start(oldFactory); EngineRuntimeTest.await(() -> EngineRuntimeTest.hasSample(runtime));
            var data = device(runtime); assertNull(data.get("model")); assertNull(data.get("firmware"));
            assertEquals("unknown", ((Map<?, ?>) data.get("adapter")).get("evidence"));
        }
    }

    @Test void profileMismatchAndMissingRequiredIdentityRejectFirstSample() throws Exception {
        for (Identity id : List.of(new Identity("Other", "1"), new Identity("A", "2"), Identity.unknown())) {
            AtomicInteger polls = new AtomicInteger();
            try (var runtime = engine()) {
                var adapter = new Adapter() {
                    public Sample poll(Cancellation c) { polls.incrementAndGet(); return sample("fixture:one", id.model(), id.firmware()); }
                    public void close() { }
                };
                runtime.start(factory(new Profile("test", "1", "fixture", Set.of("A"), Set.of("1")), Set.of(), adapter));
                EngineRuntimeTest.await(() -> "ERROR".equals(runtime.status().get("state")));
                assertEquals("adapter_profile_mismatch", runtime.status().get("error"));
                assertFalse(EngineRuntimeTest.hasSample(runtime)); assertEquals(1, polls.get());
            }
        }
    }

    @Test void deviceOrModelOrFirmwareChangePreservesOldValuesAndStopsFurtherPolls() throws Exception {
        for (Sample changed : List.of(sample("fixture:two", "A", "1"), sample("fixture:one", "B", "1"),
                sample("fixture:one", "A", "2"), sample("fixture:one", null, null))) {
            AtomicInteger polls = new AtomicInteger(); AtomicInteger closed = new AtomicInteger();
            try (var runtime = engine()) {
                var adapter = new Adapter() {
                    public Sample poll(Cancellation c) { return polls.incrementAndGet() == 1 ? sample("fixture:one", "A", "1") : changed; }
                    public void close() { closed.incrementAndGet(); }
                };
                var f = factory(Profile.unspecified(), Set.of(), adapter);
                runtime.start(f); EngineRuntimeTest.await(() -> "ERROR".equals(runtime.status().get("state")));
                assertEquals("adapter_identity_changed", runtime.status().get("error"));
                assertEquals("fixture:one", device(runtime).get("deviceId")); assertEquals("1", device(runtime).get("firmware"));
                assertEquals("stale", EngineRuntimeTest.fields(runtime.snapshot()).get("link").get("quality"));
                assertEquals(false, EngineRuntimeTest.fields(runtime.snapshot()).get("link").get("value"));
                runtime.start(f); assertEquals(2, polls.get()); runtime.stop(); assertEquals(1, closed.get());
            }
        }
    }

    @Test void previouslyUnknownIdentityCanBeEnrichedWithoutChangingDeviceId() throws Exception {
        AtomicInteger polls = new AtomicInteger();
        try (var runtime = engine()) {
            runtime.start(factory(Profile.unspecified(), Set.of(), new Adapter() {
                public Sample poll(Cancellation c) { return polls.incrementAndGet() == 1 ? sample("fixture:one", null, null) : sample("fixture:one", "A", "1"); }
                public void close() { }
            }));
            EngineRuntimeTest.await(() -> EngineRuntimeTest.hasSample(runtime) && "A".equals(device(runtime).get("model")));
            assertEquals("MONITORING", runtime.status().get("state")); assertNull(runtime.status().get("error"));
        }
    }

    @Test void invalidMetadataFailsBeforeConnectingOrStartingThreads() {
        AtomicInteger connected = new AtomicInteger(); long threads = EngineRuntimeTest.engineThreads();
        try (var runtime = engine()) {
            var f = new DeviceAdapterFactory() {
                public String id() { return "bad-capability"; }
                public String sourceKind() { return "device"; }
                public Set<String> capabilities() { return Set.of("x".repeat(129)); }
                public Adapter connect(Cancellation c) { connected.incrementAndGet(); return constant(sample("a", null, null)); }
            };
            assertThrows(IllegalArgumentException.class, () -> runtime.start(f));
            assertEquals(0, connected.get()); assertEquals(threads, EngineRuntimeTest.engineThreads());
            assertEquals("READY_IDLE", runtime.status().get("state"));
        }
    }

    @Test void timeoutReasonSurvivesLateAdapterException() throws Exception {
        CountDownLatch release = new CountDownLatch(1), exited = new CountDownLatch(1);
        AtomicReference<Thread> worker = new AtomicReference<>();
        try (var runtime = new EngineRuntime(Clock.systemUTC(), System::nanoTime, 5, 50)) {
            runtime.start(factory(Profile.unspecified(), Set.of(), new Adapter() {
                public Sample poll(Cancellation c) throws Exception {
                    worker.set(Thread.currentThread());
                    while (release.getCount() > 0) try { release.await(); } catch (InterruptedException ignored) { }
                    try { throw new java.io.IOException("late failure"); } finally { exited.countDown(); }
                }
                public void close() { }
            }));
            EngineRuntimeTest.await(() -> "adapter_timeout_restart_required".equals(runtime.status().get("error")));
            release.countDown(); assertTrue(exited.await(1, TimeUnit.SECONDS));
            // Wait until the worker has unwound the exception and returned to its queue.
            // Calling stop earlier would hide the bug through its generation guard.
            EngineRuntimeTest.await(() -> worker.get().getState() == Thread.State.WAITING);
            assertEquals("adapter_timeout_restart_required", runtime.status().get("error"));
        } finally { release.countDown(); }
    }

    @Test void metadataIsReadOnceAndReadersNeverReenterTheFactory() throws Exception {
        AtomicInteger idReads = new AtomicInteger(), sourceReads = new AtomicInteger();
        try (var runtime = engine()) {
            runtime.start(new DeviceAdapterFactory() {
                public String id() { return idReads.incrementAndGet() == 1 ? "stable-adapter" : "invalid value"; }
                public String sourceKind() { return sourceReads.incrementAndGet() == 1 ? "simulation" : "invalid"; }
                public Set<String> capabilities() { return Set.of(); }
                public Adapter connect(Cancellation c) { return constant(sample("fixture:one", null, null)); }
            });
            EngineRuntimeTest.await(() -> EngineRuntimeTest.hasSample(runtime));
            for (int i = 0; i < 50; i++) { runtime.snapshot(); runtime.status(); }
            assertEquals(1, idReads.get()); assertEquals(1, sourceReads.get());
            assertEquals("stable-adapter", ((Map<?, ?>) device(runtime).get("adapter")).get("id"));
        }
    }

    @Test void scalarAndMetadataBoundsPreventUnboundedSnapshotPayloads() {
        assertThrows(IllegalArgumentException.class, () -> new Field("x".repeat(16385), null, "observed", 1, null, null));
        assertThrows(IllegalArgumentException.class, () -> new Field(java.math.BigInteger.ONE.shiftLeft(256), null, "observed", 1, null, null));
        assertThrows(IllegalArgumentException.class, () -> new Field(new java.math.BigDecimal("1e-100000"), null, "observed", 1, null, null));
        assertThrows(IllegalArgumentException.class, () -> new Identity("A", "\n1"));
        assertThrows(IllegalArgumentException.class, () -> new Profile("test", "1", "verified", Set.of(), Set.of()));
        assertThrows(IllegalArgumentException.class, () -> new Sample("x".repeat(257), "fixture", Map.of()));
        assertThrows(IllegalArgumentException.class, () -> new Sample("one", "fixture", Map.of(" ", new Field(0, null, "observed", 1, null, null))));
        assertEquals(0, new Field(0, null, "observed", 1, null, null).value());
    }
}
