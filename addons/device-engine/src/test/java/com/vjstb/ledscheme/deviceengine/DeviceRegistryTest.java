package com.vjstb.ledscheme.deviceengine;

import com.vjstb.ledscheme.deviceengine.spi.DeviceAdapterFactory;
import com.vjstb.ledscheme.deviceengine.spi.DeviceAdapterFactory.*;
import java.time.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
import static com.vjstb.ledscheme.deviceengine.EngineRuntimeTest.await;

/** Registry ownership must survive multiple consumers, conflicting bindings,
 * slow SDK shutdown and late replies without creating a second collector. */
class DeviceRegistryTest {
    static DeviceRegistry.Target target(String id) { return new DeviceRegistry.Target(id, "transport:" + id, "anonymous"); }
    static class Fixture implements DeviceAdapterFactory {
        final String deviceId;
        final AtomicInteger connects = new AtomicInteger(), polls = new AtomicInteger(), closes = new AtomicInteger();
        Fixture(String id) { deviceId = id; }
        public String id() { return "fixture-adapter"; }
        public String sourceKind() { return "simulation"; }
        public Set<String> capabilities() { return Set.of("link"); }
        public Adapter connect(Cancellation c) {
            connects.incrementAndGet();
            return new Adapter() {
                public Sample poll(Cancellation c) throws Exception { polls.incrementAndGet(); return read(c); }
                public void close() throws Exception { closes.incrementAndGet(); disconnect(); }
            };
        }
        Sample read(Cancellation c) throws Exception {
            return new Sample(deviceId, "fixture", Map.of("link", new Field(false, null, "observed", 100, null, null)));
        }
        void disconnect() throws Exception { }
    }
    @SuppressWarnings("unchecked") static List<Map<String,Object>> devices(DeviceRegistry registry) {
        return (List<Map<String,Object>>) registry.snapshot().get("devices");
    }
    @SuppressWarnings("unchecked") static List<Map<String,Object>> sessions(DeviceRegistry registry) {
        return (List<Map<String,Object>>) registry.status().get("sessions");
    }
    static DeviceRegistry registry() { return new DeviceRegistry(4, 2, 30_000, 500); }

    @Test void idleReadsAndSubscriptionsStartNoThreads() throws Exception {
        long baseline = EngineRuntimeTest.engineThreads();
        try (var registry = registry(); var subscription = registry.subscribe(registry::snapshot)) {
            for (int i = 0; i < 100; i++) { assertTrue(devices(registry).isEmpty()); registry.status(); }
            assertEquals("READY_IDLE", registry.status().get("state"));
            assertEquals(baseline, EngineRuntimeTest.engineThreads());
        }
    }
    @Test void twoLeasesAndManyCacheReadersShareOneConnectionUntilLastRelease() throws Exception {
        Fixture fixture = new Fixture("one");
        try (var registry = registry()) {
            var one = registry.acquire(target("one"), fixture); var two = registry.acquire(target("one"), fixture);
            await(() -> devices(registry).size() == 1);
            for (int i = 0; i < 1000; i++) { registry.snapshot(); registry.status(); }
            assertEquals(1, fixture.connects.get()); assertEquals(1, fixture.polls.get());
            assertEquals(2, sessions(registry).getFirst().get("consumers"));
            one.close(); one.close(); assertEquals(0, fixture.closes.get());
            assertEquals(1, registry.status().get("consumerCount")); assertEquals(1, devices(registry).size());
            two.close(); assertEquals(1, fixture.closes.get()); assertTrue(devices(registry).isEmpty());
            assertEquals("READY_IDLE", registry.status().get("state"));
        }
    }
    @Test void aggregateSnapshotsAreImmutableAndRecomputeAgeWithoutReadingAdapter() throws Exception {
        AtomicLong nanos = new AtomicLong();
        try (var registry = new DeviceRegistry(4, 2, 30_000, 500, Clock.fixed(EngineRuntimeTest.NOW, ZoneOffset.UTC), nanos::get)) {
            var a = new Fixture("a"); var b = new Fixture("b");
            registry.acquire(target("a"), a); registry.acquire(target("b"), b);
            await(() -> devices(registry).size() == 2);
            var first = registry.snapshot(); var revision = first.get("revision");
            assertThrows(UnsupportedOperationException.class, () -> first.put("devices", List.of()));
            assertThrows(UnsupportedOperationException.class, () -> devices(registry).clear());
            assertThrows(UnsupportedOperationException.class, () -> EngineRuntimeTest.fields(first).clear());
            nanos.set(TimeUnit.MILLISECONDS.toNanos(101)); var aged = registry.snapshot();
            assertEquals(revision, aged.get("revision"));
            assertEquals("stale", EngineRuntimeTest.fields(aged).get("link").get("quality"));
            assertEquals(false, EngineRuntimeTest.fields(aged).get("link").get("value"));
            assertEquals("observed", EngineRuntimeTest.fields(first).get("link").get("quality"));
            assertEquals(1, a.polls.get()); assertEquals(1, b.polls.get());
        }
    }
    @Test void conflictsRejectBeforeConnectingAndDoNotDisturbOwner() throws Exception {
        var a = new Fixture("a"); var attempted = new Fixture("a");
        try (var registry = registry()) {
            registry.acquire(target("a"), a); await(() -> a.polls.get() == 1);
            assertThrows(IllegalStateException.class, () -> registry.acquire(new DeviceRegistry.Target("b", "transport:a", "anonymous"), attempted));
            assertThrows(IllegalStateException.class, () -> registry.acquire(new DeviceRegistry.Target("a", "transport:other", "anonymous"), attempted));
            assertThrows(IllegalStateException.class, () -> registry.acquire(new DeviceRegistry.Target("a", "transport:a", "credential-two"), attempted));
            assertThrows(IllegalStateException.class, () -> registry.acquire(target("a"), new Fixture("a") {
                public String id() { return "other-adapter"; }
            }));
            assertEquals(0, attempted.connects.get()); assertEquals(1, registry.status().get("consumerCount"));
            assertFalse(registry.status().toString().contains("transport:a"));
        }
    }
    @Test void firstSampleMustMatchExplicitBinding() throws Exception {
        var fixture = new Fixture("wrong");
        try (var registry = registry()) {
            registry.acquire(target("expected"), fixture);
            await(() -> "ERROR".equals(registry.status().get("state")));
            assertEquals("adapter_identity_mismatch", sessions(registry).getFirst().get("error"));
            assertTrue(devices(registry).isEmpty()); assertEquals(1, fixture.polls.get());
        }
        assertEquals(1, fixture.closes.get());
    }
    @Test void capacityFailureRollsBackReservationAndFreedSlotCanBeReused() throws Exception {
        try (var registry = new DeviceRegistry(1, 1, 30_000, 500)) {
            var one = registry.acquire(target("a"), new Fixture("a")); var b = new Fixture("b");
            assertThrows(IllegalStateException.class, () -> registry.acquire(target("b"), b));
            assertEquals(1, sessions(registry).size()); assertEquals(1, registry.status().get("consumerCount"));
            assertEquals(0, b.connects.get()); one.close();
            registry.acquire(target("b"), b); await(() -> devices(registry).size() == 1);
            assertEquals("b", devices(registry).getFirst().get("deviceId"));
        }
    }
    @Test void concurrentAcquiresAndReleasesStillConnectAndCloseExactlyOnce() throws Exception {
        var fixture = new Fixture("one");
        try (var registry = registry(); var workers = Executors.newFixedThreadPool(8)) {
            List<Future<DeviceRegistry.Lease>> acquisitions = new ArrayList<>();
            for (int i = 0; i < 40; i++) acquisitions.add(workers.submit(() -> registry.acquire(target("one"), fixture)));
            List<DeviceRegistry.Lease> leases = new ArrayList<>();
            for (var acquisition : acquisitions) leases.add(acquisition.get(3, TimeUnit.SECONDS));
            await(() -> devices(registry).size() == 1); assertEquals(40, registry.status().get("consumerCount"));
            List<Future<?>> releases = new ArrayList<>();
            for (var lease : leases) releases.add(workers.submit(lease::close));
            for (var release : releases) release.get(3, TimeUnit.SECONDS);
            assertEquals(1, fixture.connects.get()); assertEquals(1, fixture.closes.get());
            assertTrue(sessions(registry).isEmpty());
        }
    }
    @Test void callbacksCanReadCacheButCannotReenterLifecycle() throws Exception {
        AtomicInteger rejected = new AtomicInteger();
        try (var registry = registry(); var subscription = registry.subscribe(() -> {
            registry.snapshot();
            try { registry.close(); } catch (IllegalStateException expected) { rejected.incrementAndGet(); }
        })) {
            registry.acquire(target("one"), new Fixture("one"));
            await(() -> devices(registry).size() == 1);
            assertTrue(rejected.get() >= 1); assertEquals("MONITORING", registry.status().get("state"));
        }
    }
    @Test void slowStopDoesNotBlockCacheReadsAndLateResultCannotReturn() throws Exception {
        CountDownLatch entered = new CountDownLatch(1), release = new CountDownLatch(1);
        var fixture = new Fixture("one") {
            Sample read(Cancellation c) throws Exception {
                entered.countDown(); while (release.getCount() != 0) try { release.await(); } catch (InterruptedException ignored) { }
                return super.read(c);
            }
        };
        var registry = new DeviceRegistry(2, 2, 30_000, 100);
        try (var worker = Executors.newSingleThreadExecutor()) {
            var lease = registry.acquire(target("one"), fixture); assertTrue(entered.await(2, TimeUnit.SECONDS));
            var stopped = worker.submit(() -> assertThrows(IllegalStateException.class, lease::close));
            await(() -> !sessions(registry).isEmpty() && "STOPPING".equals(sessions(registry).getFirst().get("state")));
            assertTrue(devices(registry).isEmpty());
            stopped.get(2, TimeUnit.SECONDS);
            assertEquals("ERROR", registry.status().get("state"));
            assertThrows(IllegalStateException.class, () -> registry.acquire(target("one"), fixture));
            assertThrows(IllegalStateException.class, () -> registry.acquire(target("two"), new Fixture("two")));
            assertThrows(IllegalStateException.class, registry::close);
            assertEquals("ERROR", registry.status().get("state"));
        } finally { release.countDown(); registry.close(); }
        await(() -> fixture.closes.get() == 1); assertTrue(devices(registry).isEmpty());
    }
    @Test void closeFailureStillClosesOtherDevicesAndRevokesAllLeases() throws Exception {
        var bad = new Fixture("bad") { void disconnect() { throw new IllegalStateException("synthetic close failure"); } };
        var good = new Fixture("good"); var registry = registry();
        var one = registry.acquire(target("bad"), bad); var two = registry.acquire(target("good"), good);
        await(() -> devices(registry).size() == 2);
        assertThrows(IllegalStateException.class, registry::close);
        one.close(); two.close(); registry.close();
        assertEquals(1, bad.closes.get()); assertEquals(1, good.closes.get());
        assertEquals(0, registry.status().get("consumerCount")); assertEquals("ERROR", registry.status().get("state"));
        assertThrows(IllegalStateException.class, () -> registry.acquire(target("new"), new Fixture("new")));
    }
}
