package com.vjstb.ledscheme.store;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.function.Consumer;

/** One writer, with at most one waiting immutable snapshot per file. A slow older write
 * must finish before a newer one starts; flush never times out and writes around it. */
public final class PendingSaveQueue {
    private final Map<String, Runnable> pending = new LinkedHashMap<>();
    private final Map<String, RuntimeException> failures = new LinkedHashMap<>();
    private final Consumer<RuntimeException> onFailure;
    private boolean running;

    public PendingSaveQueue(Consumer<RuntimeException> onFailure) {
        this.onFailure = onFailure;
    }

    public synchronized void submit(String key, Runnable immutableWrite) {
        pending.put(key, immutableWrite);
        if (!running) {
            running = true;
            Thread worker = new Thread(this::drain, "workspace-saver");
            worker.setDaemon(true);
            try { worker.start(); }
            catch (RuntimeException | Error ex) {
                running = false;
                failures.put(key, new IllegalStateException("Cannot start workspace writer", ex));
                notifyAll();
                throw ex;
            }
        }
    }

    private void drain() {
        while (true) {
            String key;
            Runnable write;
            synchronized (this) {
                if (pending.isEmpty()) {
                    running = false;
                    notifyAll();
                    return;
                }
                key = pending.keySet().iterator().next();
                write = pending.remove(key);
            }
            try {
                write.run();
                synchronized (this) { failures.remove(key); }
            } catch (Throwable problem) {
                RuntimeException ex = problem instanceof RuntimeException runtime ? runtime
                        : new IllegalStateException("Workspace writer failed", problem);
                synchronized (this) { failures.put(key, ex); }
                try { onFailure.accept(ex); } catch (Throwable ignored) { /* do not strand flush waiters */ }
            }
        }
    }

    public synchronized boolean isIdle() { return !running && pending.isEmpty(); }

    /** Return only after the latest submitted snapshots finish, or propagate the actual disk error. */
    public synchronized void flush() {
        boolean interrupted = false;
        try {
            while (running) {
                try { wait(); } catch (InterruptedException ex) { interrupted = true; }
            }
            if (!failures.isEmpty()) throw failures.values().iterator().next();
        } finally {
            if (interrupted) Thread.currentThread().interrupt();
        }
    }
}
