package com.vjstb.ledscheme.deviceengine;

import com.vjstb.ledscheme.deviceengine.spi.DeviceAdapterFactory.Cancellation;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;

/** Module-owned execution resources shared by device sessions. Each session keeps
 * a serial lane so close cannot race an uncooperative poll. Worker concurrency is
 * bounded independently of the number of registered devices.
 * Owners must stop runtimes before closing the domain; no SDK close runs here. */
final class PollingDomain implements AutoCloseable {
    private final int limit, parallelism;
    private final Set<Scope> scopes = new HashSet<>();
    private final AtomicInteger activeIo = new AtomicInteger(), peakIo = new AtomicInteger();
    private ScheduledThreadPoolExecutor timer;
    private ThreadPoolExecutor pool;
    private boolean closed, poisoned;

    PollingDomain(int maxSessions, int parallelism) {
        if (maxSessions < 1 || maxSessions > 256 || parallelism < 1 || parallelism > maxSessions)
            throw new IllegalArgumentException("Invalid polling resource limits");
        limit = maxSessions; this.parallelism = parallelism;
    }
    synchronized Scope acquireScope() {
        if (closed || poisoned) throw new IllegalStateException("Polling domain unavailable; restart required");
        if (scopes.size() >= limit) throw new IllegalStateException("Device session limit reached");
        if (timer == null) {
            timer = new ScheduledThreadPoolExecutor(1, r -> {
                Thread thread = new Thread(r, "AVE-DeviceEngine-shared-scheduler"); thread.setDaemon(true); return thread;
            });
            timer.setRemoveOnCancelPolicy(true);
            pool = new ThreadPoolExecutor(1, parallelism, 30, TimeUnit.SECONDS,
                    new ArrayBlockingQueue<>(limit), r -> {
                Thread thread = new Thread(r, "AVE-DeviceEngine-shared-io"); thread.setDaemon(true); return thread;
            });
        }
        Scope scope = new Scope(timer, pool); scopes.add(scope);
        pool.setCorePoolSize(Math.min(scopes.size(), parallelism)); return scope;
    }
    private synchronized void released(Scope scope, boolean clean) {
        if (!scopes.remove(scope)) return;
        poisoned |= !clean;
        // A timed-out SDK call may eventually return. Drain its queued close rather
        // than dropping it; poisoning prevents allocating replacement resources.
        if (scopes.isEmpty() && timer != null) { timer.shutdownNow(); pool.shutdown(); timer = null; pool = null; }
        else if (pool != null) pool.setCorePoolSize(Math.min(scopes.size(), parallelism));
    }
    synchronized int sessions() { return scopes.size(); }
    int activeIo() { return activeIo.get(); }
    int peakIo() { return peakIo.get(); }
    synchronized boolean poisoned() { return poisoned; }
    @Override public synchronized void close() {
        if (!scopes.isEmpty()) throw new IllegalStateException("Stop device runtimes before closing their polling domain");
        closed = true;
        if (timer != null) { timer.shutdownNow(); pool.shutdownNow(); timer = null; pool = null; }
    }

    final class Scope {
        final SerialLane worker;
        private final ScheduledThreadPoolExecutor scheduler;
        private final Set<Ticket> pending = new HashSet<>();
        private int callbacks;
        private boolean stopped, released;
        Scope(ScheduledThreadPoolExecutor scheduler, ThreadPoolExecutor pool) { this.scheduler = scheduler; worker = new SerialLane(pool); }

        AutoCloseable enter(Cancellation cancellation) throws InterruptedException {
            cancellation.check();
            int current = activeIo.incrementAndGet(); peakIo.accumulateAndGet(current, Math::max);
            return () -> activeIo.decrementAndGet();
        }
        synchronized ScheduledFuture<?> schedule(Runnable action, long delayMs) {
            if (stopped) throw new RejectedExecutionException("Session scheduler stopped");
            Ticket ticket = new Ticket(action); pending.add(ticket);
            try { ticket.future = scheduler.schedule(ticket, delayMs, TimeUnit.MILLISECONDS); }
            catch (RejectedExecutionException failure) { pending.remove(ticket); throw failure; }
            return ticket;
        }
        synchronized boolean isStopped() { return stopped; }
        synchronized void shutdownScheduler() {
            stopped = true;
            for (Ticket ticket : List.copyOf(pending)) ticket.cancel(false);
            notifyAll();
        }
        synchronized boolean awaitScheduler(long timeoutMs) throws InterruptedException {
            long start = System.nanoTime(), budget = TimeUnit.MILLISECONDS.toNanos(timeoutMs);
            while (callbacks != 0) {
                long remaining = budget - (System.nanoTime() - start);
                if (remaining <= 0) return false;
                TimeUnit.NANOSECONDS.timedWait(this, remaining);
            }
            return stopped && pending.isEmpty();
        }
        void release(boolean clean) {
            synchronized (this) { if (released) return; released = true; }
            PollingDomain.this.released(this, clean);
        }
        private final class Ticket implements Runnable, ScheduledFuture<Object> {
            private final Runnable action;
            private ScheduledFuture<?> future;
            Ticket(Runnable action) { this.action = action; }
            @Override public void run() {
                synchronized (Scope.this) {
                    if (stopped) { pending.remove(this); Scope.this.notifyAll(); return; }
                    callbacks++;
                }
                try { action.run(); }
                finally { synchronized (Scope.this) { callbacks--; pending.remove(this); Scope.this.notifyAll(); } }
            }
            @Override public boolean cancel(boolean interrupt) {
                synchronized (Scope.this) {
                    boolean result = future.cancel(interrupt); pending.remove(this); Scope.this.notifyAll(); return result;
                }
            }
            @Override public boolean isCancelled() { return future.isCancelled(); }
            @Override public boolean isDone() { return future.isDone(); }
            @Override public Object get() throws InterruptedException, ExecutionException { return future.get(); }
            @Override public Object get(long timeout, TimeUnit unit) throws InterruptedException, ExecutionException, TimeoutException { return future.get(timeout, unit); }
            @Override public long getDelay(TimeUnit unit) { return future.getDelay(unit); }
            @Override public int compareTo(Delayed other) { return Long.compare(getDelay(TimeUnit.NANOSECONDS), other.getDelay(TimeUnit.NANOSECONDS)); }
        }
    }

    /** Future.cancel marks a future done before a non-cooperative body exits.
     * Advance the lane only when its actual run() returns, so SDK close stays serial. */
    static final class SerialLane extends AbstractExecutorService {
        private final ThreadPoolExecutor pool;
        private final ArrayDeque<FutureTask<?>> queue = new ArrayDeque<>();
        private FutureTask<?> active;
        private boolean shutdown;
        SerialLane(ThreadPoolExecutor pool) { this.pool = pool; }
        @Override public synchronized void execute(Runnable command) {
            if (shutdown || queue.size() >= 1) throw new RejectedExecutionException("Session worker unavailable");
            FutureTask<?> task = command instanceof FutureTask<?> f ? f : new FutureTask<>(command, null);
            queue.addLast(task);
            if (active == null) {
                try { dispatch(); }
                catch (RejectedExecutionException failure) { queue.remove(task); task.cancel(false); throw failure; }
            }
        }
        private void dispatch() {
            if (active != null || queue.isEmpty()) return;
            FutureTask<?> next = queue.removeFirst(); active = next;
            try {
                pool.execute(() -> {
                    FutureTask<?> current = next;
                    while (current != null) {
                        try { current.run(); }
                        finally {
                            synchronized (SerialLane.this) {
                                active = null; current = null;
                                if (shutdown && !queue.isEmpty()) {
                                    // Late cleanup must drain even after the owning pool
                                    // stops accepting submissions. It stays on this lane.
                                    Thread.interrupted();
                                    current = queue.removeFirst(); active = current;
                                } else if (!queue.isEmpty()) dispatch();
                                SerialLane.this.notifyAll();
                            }
                        }
                    }
                });
            } catch (RejectedExecutionException failure) { active = null; next.cancel(false); notifyAll(); throw failure; }
        }
        synchronized void clearQueued() { for (FutureTask<?> task : queue) task.cancel(false); queue.clear(); notifyAll(); }
        @Override public synchronized void shutdown() { shutdown = true; notifyAll(); }
        @Override public synchronized List<Runnable> shutdownNow() {
            shutdown = true; List<Runnable> removed = new ArrayList<>(queue);
            clearQueued(); if (active != null) active.cancel(true); notifyAll(); return removed;
        }
        @Override public synchronized boolean isShutdown() { return shutdown; }
        @Override public synchronized boolean isTerminated() { return shutdown && active == null && queue.isEmpty(); }
        @Override public synchronized boolean awaitTermination(long timeout, TimeUnit unit) throws InterruptedException {
            long start = System.nanoTime(), budget = unit.toNanos(timeout);
            while (!isTerminated()) {
                long remaining = budget - (System.nanoTime() - start);
                if (remaining <= 0) return false;
                TimeUnit.NANOSECONDS.timedWait(this, remaining);
            }
            return true;
        }
    }
}
