package com.vjstb.ledscheme.addon;

import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.*;
import javax.swing.SwingUtilities;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class AddonServiceDirectoryTest {
    private static AddonService service(AddonService.Reader reader) {
        return new AddonService("cache", 1, Set.of("snapshot"), reader, callback -> () -> { });
    }
    private static Map<String,Object> read(AddonServices.Handle handle) throws Exception {
        return handle.read("snapshot", Map.of()).toCompletableFuture().get(3, TimeUnit.SECONDS);
    }
    private static void fails(String code, CompletionStage<?> future) {
        var exception = assertThrows(ExecutionException.class, () -> future.toCompletableFuture().get(3, TimeUnit.SECONDS));
        assertInstanceOf(AddonException.class, exception.getCause());
        assertEquals(code, ((AddonException) exception.getCause()).code());
    }
    private static long threads() {
        return Thread.getAllStackTraces().keySet().stream().filter(t -> t.isAlive() && t.getName().startsWith("AVE-AddonServices-")).count();
    }
    private static void awaitNoThreads() throws InterruptedException {
        long end = System.nanoTime() + TimeUnit.SECONDS.toNanos(3);
        while (threads() > 0 && System.nanoTime() < end) Thread.sleep(10);
        assertEquals(0, threads());
    }

    @Test void registrationAndOpenAreIdleAndReadCopiesBothBoundariesOffEdt() throws Exception {
        awaitNoThreads();
        var inputList = new ArrayList<Object>(Arrays.asList(false, null, 0));
        var outputList = new ArrayList<Object>(Arrays.asList(null, false));
        var entered = new CountDownLatch(1); var release = new CountDownLatch(1);
        var seenInput = new AtomicReference<Map<String,Object>>(); var onEdt = new AtomicBoolean(true);
        try (var directory = new AddonServiceDirectory()) {
            directory.publish("engine", List.of(service((op, input) -> {
                seenInput.set(input); onEdt.set(SwingUtilities.isEventDispatchThread()); entered.countDown();
                assertTrue(release.await(2, TimeUnit.SECONDS)); return Map.of("values", outputList);
            })));
            var handle = directory.client().open("engine", "cache", 1);
            assertEquals(0, threads());
            var future = new AtomicReference<CompletionStage<Map<String,Object>>>();
            SwingUtilities.invokeAndWait(() -> future.set(handle.read("snapshot", Map.of("values", inputList))));
            try {
                assertTrue(entered.await(2, TimeUnit.SECONDS)); inputList.clear(); release.countDown();
                var result = future.get().toCompletableFuture().get(2, TimeUnit.SECONDS); outputList.clear();
                assertFalse(onEdt.get());
                assertEquals(Arrays.asList(false, null, 0), seenInput.get().get("values"));
                assertEquals(Arrays.asList(null, false), result.get("values"));
                assertThrows(UnsupportedOperationException.class, () -> result.put("x", true));
                assertThrows(UnsupportedOperationException.class, () -> ((List<?>) result.get("values")).clear());
                assertThrows(UnsupportedOperationException.class, () -> ((List<?>) seenInput.get().get("values")).clear());
            } finally { release.countDown(); }
        }
        awaitNoThreads();
    }

    @Test void missingMajorAndOperationDoNotCallProvider() {
        var calls = new AtomicInteger();
        try (var directory = new AddonServiceDirectory()) {
            directory.publish("engine", List.of(service((op, input) -> { calls.incrementAndGet(); return Map.of(); })));
            var client = directory.client();
            assertEquals("service_unavailable", assertThrows(AddonException.class, () -> client.open("missing", "cache", 1)).code());
            assertEquals("service_incompatible", assertThrows(AddonException.class, () -> client.open("engine", "cache", 2)).code());
            fails("service_unknown_operation", client.open("engine", "cache", 1).read("write", Map.of()));
            assertEquals(0, calls.get());
        }
    }

    @Test void foreignInvalidAndUnboundedValuesNeverReachReader() {
        var calls = new AtomicInteger(); var cyclic = new ArrayList<Object>(); cyclic.add(cyclic);
        var secret = new Object() { public String toString() { throw new AssertionError("must not serialize"); } };
        try (var directory = new AddonServiceDirectory()) {
            directory.publish("engine", List.of(service((op, input) -> { calls.incrementAndGet(); return input; })));
            var handle = directory.client().open("engine", "cache", 1);
            for (Object value : List.of(secret, Double.NaN, Double.POSITIVE_INFINITY, new byte[1], cyclic,
                    "x".repeat(2_000_001), Collections.nCopies(250_001, false)))
                fails("service_invalid_value", handle.read("snapshot", Map.of("value", value)));
            assertEquals(0, calls.get());
        }
    }

    @Test void invalidProviderValuesAndFailuresDoNotLeakPrivateObjectsOrMessages() {
        try (var directory = new AddonServiceDirectory()) {
            directory.publish("bad", List.of(service((op, input) -> Map.of("native", new Object()))));
            directory.publish("broken", List.of(service((op, input) -> { throw new IllegalStateException("credential=secret"); })));
            var client = directory.client();
            fails("service_invalid_value", client.open("bad", "cache", 1).read("snapshot", Map.of()));
            var error = assertThrows(ExecutionException.class, () -> read(client.open("broken", "cache", 1)));
            assertEquals("service_failed", ((AddonException) error.getCause()).code());
            assertFalse(error.getCause().getMessage().contains("secret"));
        }
    }

    @Test void ownerCloseRevokesOnlyItsOwnHandles() throws Exception {
        try (var directory = new AddonServiceDirectory()) {
            directory.publish("engine", List.of(service((op, input) -> Map.of("revision", 7))));
            var first = directory.client(); var second = directory.client();
            var a = first.open("engine", "cache", 1); var b = second.open("engine", "cache", 1);
            first.close(); fails("service_unavailable", a.read("snapshot", Map.of()));
            assertEquals("module_disabled", assertThrows(AddonException.class, () -> first.open("engine", "cache", 1)).code());
            assertEquals(7, read(b).get("revision"));
        }
    }

    @Test void revokeCancelsPendingReadAndReloadCannotReviveOldHandle() throws Exception {
        var entered = new CountDownLatch(1); var release = new CountDownLatch(1); var finished = new CountDownLatch(1);
        try (var directory = new AddonServiceDirectory()) {
            var publication = directory.publish("engine", List.of(service((op, input) -> {
                entered.countDown();
                try { while (!release.await(20, TimeUnit.MILLISECONDS)) { } }
                catch (InterruptedException ignored) { while (release.getCount() > 0) Thread.onSpinWait(); }
                finally { finished.countDown(); }
                return Map.of("old", true);
            })));
            var client = directory.client(); var old = client.open("engine", "cache", 1);
            var pending = old.read("snapshot", Map.of()); assertTrue(entered.await(2, TimeUnit.SECONDS));
            publication.close(); fails("service_unavailable", pending);
            directory.publish("engine", List.of(service((op, input) -> Map.of("new", true))));
            var fresh = client.open("engine", "cache", 1);
            assertNotEquals(old.descriptor().generation(), fresh.descriptor().generation());
            fails("service_restart_required", fresh.read("snapshot", Map.of()));
            release.countDown(); assertTrue(finished.await(2, TimeUnit.SECONDS)); awaitNoThreads();
            assertEquals(true, read(fresh).get("new"));
            fails("service_unavailable", old.read("snapshot", Map.of()));
            fails("service_unavailable", pending);
        } finally { release.countDown(); }
    }

    @Test void deadlinesBoundSlowReadersAndQueue() throws Exception {
        var release = new CountDownLatch(1); var entered = new CountDownLatch(2); var peak = new AtomicInteger(); var active = new AtomicInteger();
        try (var directory = new AddonServiceDirectory(250)) {
            directory.publish("engine", List.of(service((op, input) -> {
                int count = active.incrementAndGet(); peak.accumulateAndGet(count, Math::max); entered.countDown();
                try { while (release.getCount() > 0) { try { release.await(); } catch (InterruptedException ignored) { } } }
                finally { active.decrementAndGet(); }
                return Map.of();
            })));
            var client = directory.client(); var a = client.open("engine", "cache", 1); var b = client.open("engine", "cache", 1);
            var first = a.read("snapshot", Map.of()); var second = b.read("snapshot", Map.of());
            assertTrue(entered.await(2, TimeUnit.SECONDS));
            var queued = new ArrayList<CompletionStage<?>>();
            for (int i = 0; i < 32; i++) queued.add((i % 2 == 0 ? a : b).read("snapshot", Map.of()));
            fails("service_busy", b.read("snapshot", Map.of()));
            fails("service_timeout", first); fails("service_timeout", second);
            for (var future : queued) fails("service_timeout", future);
            assertEquals(2, peak.get()); assertTrue(threads() <= 3);
        } finally { release.countDown(); }
        awaitNoThreads();
    }

    @Test void invalidationSubscriptionIsOffEdtAndRevokedWithProvider() throws Exception {
        var signal = new AtomicReference<Runnable>(); var cleanup = new AtomicInteger();
        var notified = new CountDownLatch(1); var calls = new AtomicInteger(); var edt = new AtomicBoolean(true);
        try (var directory = new AddonServiceDirectory()) {
            var publication = directory.publish("engine", List.of(new AddonService("cache", 1, Set.of("snapshot"), (op, input) -> Map.of(),
                    callback -> { signal.set(callback); return cleanup::incrementAndGet; })));
            var handle = directory.client().open("engine", "cache", 1);
            var subscription = handle.subscribe(() -> { edt.set(SwingUtilities.isEventDispatchThread()); calls.incrementAndGet(); notified.countDown(); });
            SwingUtilities.invokeAndWait(signal.get()); assertTrue(notified.await(2, TimeUnit.SECONDS)); assertFalse(edt.get());
            publication.close(); subscription.close(); assertEquals(1, cleanup.get());
            int before = calls.get(); signal.get().run(); awaitNoThreads(); assertEquals(before, calls.get());
        }
    }

    @Test void duplicatePublicationIsAtomicAndDoesNotReplaceExistingService() throws Exception {
        try (var directory = new AddonServiceDirectory()) {
            directory.publish("engine", List.of(service((op, input) -> Map.of("original", true))));
            var extra = new AddonService("extra", 1, Set.of("snapshot"), (op, input) -> Map.of(), callback -> () -> { });
            assertThrows(AddonException.class, () -> directory.publish("engine", List.of(extra, service((op, input) -> Map.of()))));
            var client = directory.client();
            assertThrows(AddonException.class, () -> client.open("engine", "extra", 1));
            assertEquals(true, read(client.open("engine", "cache", 1)).get("original"));
        }
    }
}
