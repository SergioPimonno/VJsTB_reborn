package com.vjstb.ledscheme.store;

import static org.junit.jupiter.api.Assertions.*;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;

/** A delayed disk write must not overwrite a newer snapshot, and save errors must reach the close path. */
class PendingSaveQueueTest {
    @Test void unexpectedWriterErrorDoesNotStrandWaiters() {
        var queue = new PendingSaveQueue(e -> { throw new AssertionError("callback failed"); });
        queue.submit("workspace", () -> { throw new AssertionError("write failed"); });
        assertTimeoutPreemptively(java.time.Duration.ofSeconds(5), () ->
                assertThrows(IllegalStateException.class, queue::flush));
        queue.submit("workspace", () -> { });
        assertDoesNotThrow(queue::flush);
        assertTrue(queue.isIdle());
    }
    @Test void delayedWriteFinishesBeforeLatestAndIntermediateSnapshotsAreCoalesced() throws Exception {
        var queue = new PendingSaveQueue(e -> fail(e));
        var started = new CountDownLatch(1); var release = new CountDownLatch(1);
        List<Integer> writes = new CopyOnWriteArrayList<>();
        queue.submit("workspace", () -> {
            started.countDown();
            try { assertTrue(release.await(5, TimeUnit.SECONDS)); }
            catch (InterruptedException ex) { throw new RuntimeException(ex); }
            writes.add(1);
        });
        assertTrue(started.await(5, TimeUnit.SECONDS));
        queue.submit("workspace", () -> writes.add(2));
        queue.submit("workspace", () -> writes.add(3));
        queue.submit("library", () -> writes.add(4));
        try { assertTrue(writes.isEmpty()); } finally { release.countDown(); }
        queue.flush();
        assertEquals(List.of(1, 3, 4), writes);
    }

    @Test void failureIsReportedAndLatestRetryCanRecover() {
        List<RuntimeException> errors = new CopyOnWriteArrayList<>();
        var queue = new PendingSaveQueue(errors::add);
        var problem = new IllegalStateException("disk full");
        queue.submit("workspace", () -> { throw problem; });
        assertSame(problem, assertThrows(IllegalStateException.class, queue::flush));
        assertEquals(List.of(problem), errors);
        queue.submit("workspace", () -> { });
        assertDoesNotThrow(queue::flush);
    }
}
