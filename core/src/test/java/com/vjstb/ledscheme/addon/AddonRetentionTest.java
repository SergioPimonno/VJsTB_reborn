package com.vjstb.ledscheme.addon;

import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.*;
import javax.swing.SwingUtilities;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

/** A timed out or disabled consumer must never orphan a monitor, or stop another owner. */
class AddonRetentionTest {
    static AddonService service(AddonService.Retainer factory) {
        return new AddonService("monitor", 1, Set.of("targets"), (op, input) -> Map.of(), callback -> () -> {}, factory);
    }
    static <T> T get(CompletionStage<T> future) throws Exception { return future.toCompletableFuture().get(3, TimeUnit.SECONDS); }
    static void fails(String code, CompletionStage<?> future) {
        var exception = assertThrows(ExecutionException.class, () -> get(future));
        assertInstanceOf(AddonException.class, exception.getCause()); assertEquals(code, ((AddonException) exception.getCause()).code());
    }
    @Test void readsRemainIdleAndTwoOwnersReleaseIndependently() throws Exception {
        var active = new AtomicInteger(); var closes = new AtomicInteger();
        try (var directory = new AddonServiceDirectory()) {
            directory.publish("engine", List.of(service(input -> {
                assertFalse(SwingUtilities.isEventDispatchThread()); assertEquals(Map.of("target", "one"), input);
                assertThrows(UnsupportedOperationException.class, () -> input.put("x", true)); active.incrementAndGet();
                return () -> { active.decrementAndGet(); closes.incrementAndGet(); };
            })));
            var client = directory.client(); var a = client.open("engine", "monitor", 1); var b = client.open("engine", "monitor", 1);
            get(a.read("targets", Map.of())); assertEquals(0, active.get());
            var pending = new AtomicReference<CompletionStage<AutoCloseable>>();
            SwingUtilities.invokeAndWait(() -> pending.set(a.retain(Map.of("target", "one"))));
            var first = get(pending.get()); var second = get(b.retain(Map.of("target", "one")));
            assertEquals(2, active.get()); first.close(); first.close(); a.close(); assertEquals(1, active.get());
            b.close(); second.close(); assertEquals(0, active.get()); assertEquals(2, closes.get());
        }
    }
    @Test void legacyReadOnlyServiceRejectsAcquisition() throws Exception {
        try (var directory = new AddonServiceDirectory()) {
            directory.publish("engine", List.of(new AddonService("cache", 1, Set.of("read"), (op, input) -> Map.of(), c -> () -> {})));
            fails("service_read_only", directory.client().open("engine", "cache", 1).retain(Map.of()));
        }
    }
    @Test void publicationAndClientCloseRevokeForgottenResources() throws Exception {
        var closed = new AtomicInteger();
        try (var directory = new AddonServiceDirectory()) {
            var publication = directory.publish("engine", List.of(service(input -> closed::incrementAndGet)));
            var client = directory.client(); var first = client.open("engine", "monitor", 1);
            get(first.retain(Map.of())); client.close(); assertEquals(1, closed.get());
            // Last-owner close starts executor shutdown. The directory deliberately refuses a new
            // generation until those threads terminate (see AddonServiceDirectoryTest). Resource
            // completion can wake this test before its factory's finally/FutureTask tail has exited.
            long end = System.nanoTime() + TimeUnit.SECONDS.toNanos(2);
            while (serviceThreads() > 0 && System.nanoTime() < end) Thread.sleep(2);
            assertEquals(0, serviceThreads());
            var second = directory.client().open("engine", "monitor", 1); get(second.retain(Map.of()));
            publication.close(); assertEquals(2, closed.get()); fails("service_unavailable", second.retain(Map.of()));
        }
    }
    private static long serviceThreads() {
        return Thread.getAllStackTraces().keySet().stream()
                .filter(t -> t.isAlive() && t.getName().startsWith("AVE-AddonServices-")).count();
    }
    @Test void lateAcquisitionAfterTimeoutIsReleasedOnFactoryWorker() throws Exception { late(false); }
    @Test void lateAcquisitionAfterOwnerCloseIsReleasedOnFactoryWorker() throws Exception { late(true); }
    private void late(boolean closeOwner) throws Exception {
        var entered = new CountDownLatch(1); var proceed = new CountDownLatch(1); var cleaned = new CountDownLatch(1);
        var closes = new AtomicInteger();
        try (var directory = new AddonServiceDirectory(closeOwner ? 5000 : 100)) {
            directory.publish("engine", List.of(service(input -> {
                entered.countDown();
                boolean ready = false; while (!ready) try { ready = proceed.await(2, TimeUnit.SECONDS); } catch (InterruptedException ignored) { }
                return () -> { closes.incrementAndGet(); cleaned.countDown(); };
            })));
            var handle = directory.client().open("engine", "monitor", 1); var request = handle.retain(Map.of());
            try {
                assertTrue(entered.await(2, TimeUnit.SECONDS)); if (closeOwner) handle.close();
                fails(closeOwner ? "service_unavailable" : "service_timeout", request); proceed.countDown();
                assertTrue(cleaned.await(2, TimeUnit.SECONDS)); assertEquals(1, closes.get());
            } finally { proceed.countDown(); }
        }
    }
    @Test void successfulLeaseOutlivesAcquisitionDeadlineAndResourceLimitIsBounded() throws Exception {
        var count = new AtomicInteger();
        try (var directory = new AddonServiceDirectory(100)) {
            directory.publish("engine", List.of(service(input -> { count.incrementAndGet(); return count::decrementAndGet; })));
            var handle = directory.client().open("engine", "monitor", 1);
            var first = get(handle.retain(Map.of())); Thread.sleep(150); assertEquals(1, count.get());
            for (int i = 1; i < 32; i++) get(handle.retain(Map.of()));
            fails("resource_limit", handle.retain(Map.of())); first.close(); get(handle.retain(Map.of()));
            assertEquals(32, count.get()); handle.close(); assertEquals(0, count.get());
        }
    }
    @Test void cleanupFailureIsSanitizedPoisonsNewAcquisitionsButClosesOtherOwners() throws Exception {
        var calls = new AtomicInteger(); var secondClosed = new AtomicInteger();
        try (var directory = new AddonServiceDirectory()) {
            directory.publish("engine", List.of(service(input -> {
                if (calls.incrementAndGet() == 1) return () -> { throw new Exception("secret endpoint"); };
                return secondClosed::incrementAndGet;
            })));
            var client = directory.client(); var first = client.open("engine", "monitor", 1); var second = client.open("engine", "monitor", 1);
            get(first.retain(Map.of())); get(second.retain(Map.of()));
            var failure = assertThrows(AddonException.class, client::close); assertEquals("service_release_failed", failure.code());
            assertFalse(failure.getMessage().contains("secret")); assertEquals(1, secondClosed.get());
            fails("service_restart_required", directory.client().open("engine", "monitor", 1).retain(Map.of()));
        }
    }
    @Test void untrustedValuesAndFactoryExceptionsAreSanitized() {
        try (var directory = new AddonServiceDirectory()) {
            directory.publish("engine", List.of(service(input -> { throw new Exception("secret endpoint"); })));
            var handle = directory.client().open("engine", "monitor", 1);
            fails("service_invalid_value", handle.retain(Map.of("x", new Object())));
            fails("service_failed", handle.retain(Map.of()));
        }
    }
}
