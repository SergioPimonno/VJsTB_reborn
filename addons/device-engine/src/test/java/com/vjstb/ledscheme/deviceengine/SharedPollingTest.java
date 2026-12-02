package com.vjstb.ledscheme.deviceengine;

import com.vjstb.ledscheme.deviceengine.spi.DeviceAdapterFactory.*;
import org.junit.jupiter.api.Test;
import java.time.Clock;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.*;
import static org.junit.jupiter.api.Assertions.*;

/** Many devices must not allocate a scheduler/thread pair each. Cancellation
 * cannot let close overlap a still-running SDK call or stop a neighbouring lane. */
class SharedPollingTest {
    private static EngineRuntime runtime(PollingDomain domain, long interval, long timeout) {
        return new EngineRuntime(Clock.systemUTC(), System::nanoTime, interval, timeout, domain);
    }
    private static long sharedThreads() {
        return Thread.getAllStackTraces().keySet().stream()
                .filter(t -> t.isAlive() && t.getName().startsWith("AVE-DeviceEngine-shared-")).count();
    }
    @Test void fiftySessionsUseOneTimerAndAtMostFourWorkers() throws Exception {
        long baseline = sharedThreads(); List<EngineRuntime> runtimes = new ArrayList<>();
        AtomicInteger connects = new AtomicInteger(), closes = new AtomicInteger(), completed = new AtomicInteger();
        try (var domain = new PollingDomain(64, 4)) {
            assertEquals(baseline, sharedThreads());
            try {
                for (int i = 0; i < 50; i++) {
                    int device = i; var runtime = runtime(domain, 30_000, 3000); runtimes.add(runtime);
                    runtime.start(EngineRuntimeTest.factory(new Adapter() {
                        public Sample poll(Cancellation c) throws Exception {
                            Thread.sleep(10); c.check(); completed.incrementAndGet();
                            return new Sample("fixture:" + device, "fixture", Map.of());
                        }
                        public void close() { closes.incrementAndGet(); }
                    }, connects));
                }
                EngineRuntimeTest.await(() -> completed.get() == 50 && runtimes.stream().allMatch(EngineRuntimeTest::hasSample));
                assertEquals(50, connects.get()); assertEquals(50, domain.sessions());
                assertTrue(domain.peakIo() > 1 && domain.peakIo() <= 4);
                assertTrue(sharedThreads() <= baseline + 5);
                for (var runtime : runtimes) for (int i = 0; i < 20; i++) runtime.snapshot();
                assertEquals(50, connects.get());
            } finally { for (var runtime : runtimes) runtime.close(); }
            assertEquals(0, domain.sessions()); assertEquals(50, closes.get());
            EngineRuntimeTest.await(() -> sharedThreads() == baseline);
        }
    }
    @Test void stoppingOneSessionDoesNotStopOtherSessionsAndLastStopReleasesPool() throws Exception {
        long baseline = sharedThreads(); AtomicInteger reads = new AtomicInteger();
        try (var domain = new PollingDomain(3, 2);
             var first = runtime(domain, 5, 500); var second = runtime(domain, 5, 500)) {
            var factory = EngineRuntimeTest.factory(new Adapter() {
                public Sample poll(Cancellation c) { reads.incrementAndGet(); return EngineRuntimeTest.sample(); }
                public void close() { }
            }, new AtomicInteger());
            first.start(factory); second.start(factory);
            EngineRuntimeTest.await(() -> EngineRuntimeTest.hasSample(first) && EngineRuntimeTest.hasSample(second));
            first.stop(); int previous = reads.get(); EngineRuntimeTest.await(() -> reads.get() > previous);
            assertEquals(1, domain.sessions()); assertEquals("MONITORING", second.status().get("state"));
            second.stop(); EngineRuntimeTest.await(() -> sharedThreads() == baseline);
            first.start(factory); EngineRuntimeTest.await(() -> EngineRuntimeTest.hasSample(first));
        }
        EngineRuntimeTest.await(() -> sharedThreads() == baseline);
    }
    @Test void limitRejectsNewSessionBeforeConnectingAndCanBeReusedAfterStop() throws Exception {
        AtomicInteger connects = new AtomicInteger();
        try (var domain = new PollingDomain(1, 1);
             var first = runtime(domain, 30_000, 500); var second = runtime(domain, 30_000, 500)) {
            var f = EngineRuntimeTest.factory(new Adapter() {
                public Sample poll(Cancellation c) { return EngineRuntimeTest.sample(); }
                public void close() { }
            }, connects);
            first.start(f); EngineRuntimeTest.await(() -> connects.get() == 1);
            assertThrows(IllegalStateException.class, () -> second.start(f)); assertEquals(1, connects.get());
            first.stop(); second.start(f); EngineRuntimeTest.await(() -> connects.get() == 2);
        }
    }
    @Test void cancellationDoesNotRunCloseConcurrentlyWithUncooperativePoll() throws Exception {
        CountDownLatch entered = new CountDownLatch(1), release = new CountDownLatch(1);
        AtomicBoolean polling = new AtomicBoolean(), overlapping = new AtomicBoolean();
        AtomicInteger closes = new AtomicInteger(); long baseline = sharedThreads();
        try (var domain = new PollingDomain(2, 2); var slow = runtime(domain, 10, 70); var healthy = runtime(domain, 5, 500)) {
            slow.start(EngineRuntimeTest.factory(new Adapter() {
                public Sample poll(Cancellation c) {
                    polling.set(true); entered.countDown();
                    while (release.getCount() > 0) try { release.await(); } catch (InterruptedException ignored) { }
                    polling.set(false); return EngineRuntimeTest.sample();
                }
                public void close() { overlapping.set(polling.get()); closes.incrementAndGet(); }
            }, new AtomicInteger()));
            assertTrue(entered.await(1, TimeUnit.SECONDS));
            healthy.start(EngineRuntimeTest.factory(new Adapter() {
                public Sample poll(Cancellation c) { return EngineRuntimeTest.sample(); }
                public void close() { }
            }, new AtomicInteger()));
            EngineRuntimeTest.await(() -> EngineRuntimeTest.hasSample(healthy));
            assertThrows(IllegalStateException.class, slow::stop);
            assertTrue(domain.poisoned()); assertFalse(overlapping.get()); assertEquals(0, closes.get());
            assertThrows(IllegalStateException.class, () -> runtime(domain, 1, 100).start(
                    EngineRuntimeTest.factory(new Adapter() { public Sample poll(Cancellation c) { return EngineRuntimeTest.sample(); } public void close() { } }, new AtomicInteger())));
            release.countDown();
            EngineRuntimeTest.await(() -> closes.get() == 1);
            assertFalse(overlapping.get());
        } finally { release.countDown(); }
        EngineRuntimeTest.await(() -> sharedThreads() == baseline);
    }
    @Test void lastTimedOutSessionStillClosesWhenItsSdkFinallyReturns() throws Exception {
        CountDownLatch entered = new CountDownLatch(1), release = new CountDownLatch(1);
        AtomicInteger closes = new AtomicInteger(); long baseline = sharedThreads();
        try (var domain = new PollingDomain(1, 1); var runtime = runtime(domain, 5, 70)) {
            runtime.start(EngineRuntimeTest.factory(new Adapter() {
                public Sample poll(Cancellation c) {
                    entered.countDown();
                    while (release.getCount() > 0) try { release.await(); } catch (InterruptedException ignored) { }
                    return EngineRuntimeTest.sample();
                }
                public void close() { closes.incrementAndGet(); }
            }, new AtomicInteger()));
            assertTrue(entered.await(1, TimeUnit.SECONDS));
            assertThrows(IllegalStateException.class, runtime::stop);
            assertEquals(0, domain.sessions()); assertTrue(domain.poisoned());
            release.countDown(); EngineRuntimeTest.await(() -> closes.get() == 1);
            EngineRuntimeTest.await(() -> sharedThreads() == baseline);
        } finally { release.countDown(); }
    }
    @Test void repeatedFastStartStopDoesNotRaceCloseSubmission() throws Exception {
        long baseline = sharedThreads(); AtomicInteger connects = new AtomicInteger(), closes = new AtomicInteger();
        try (var domain = new PollingDomain(4, 2); var runtime = runtime(domain, 1, 500)) {
            for (int i = 0; i < 60; i++) {
                runtime.start(EngineRuntimeTest.factory(new Adapter() {
                    public Sample poll(Cancellation c) { return EngineRuntimeTest.sample(); }
                    public void close() { closes.incrementAndGet(); }
                }, connects));
                if (i % 2 == 0) EngineRuntimeTest.await(() -> EngineRuntimeTest.hasSample(runtime));
                runtime.stop(); assertEquals("READY_IDLE", runtime.status().get("state"));
            }
            assertEquals(connects.get(), closes.get()); assertEquals(0, domain.sessions());
        }
        EngineRuntimeTest.await(() -> sharedThreads() == baseline);
    }
}
