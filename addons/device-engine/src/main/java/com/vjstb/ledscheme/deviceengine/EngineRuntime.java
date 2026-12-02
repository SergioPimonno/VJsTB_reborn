package com.vjstb.ledscheme.deviceengine;

import com.vjstb.ledscheme.deviceengine.spi.DeviceAdapterFactory;
import com.vjstb.ledscheme.deviceengine.spi.DeviceAdapterFactory.Cancellation;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.LongSupplier;

/** One read-only collector and cache per session. Readers never connect or poll.
 * Threads exist only during an explicitly started monitoring session. */
public final class EngineRuntime implements AutoCloseable {
    private final String epoch = UUID.randomUUID().toString();
    private final Clock clock;
    private final LongSupplier nanos;
    private final long intervalMs, timeoutMs;
    private final List<Runnable> listeners = new CopyOnWriteArrayList<>();
    private final java.util.concurrent.locks.ReentrantLock control = new java.util.concurrent.locks.ReentrantLock();
    private long revision, generation;
    private String state = "READY_IDLE", connection = "disconnected", sourceKind = "simulation", adapterId = "none";
    private String error;
    private DeviceAdapterFactory.Profile profile = DeviceAdapterFactory.Profile.unspecified();
    private Set<String> capabilities = Set.of();
    private DeviceAdapterFactory.Sample sample;
    private Instant receivedAt;
    private long receivedNanos;
    private Session session;
    private boolean closed;

    private static final class IdentityRejected extends RuntimeException {
        final String reason;
        IdentityRejected(String reason) { super(reason); this.reason = reason; }
    }

    /** Check before publishing, so a changed device cannot overwrite the previous cache. */
    private void validateIdentity(DeviceAdapterFactory.Sample next) {
        var id = next.identity();
        if (!profile.models().isEmpty() && (id.model() == null || !profile.models().contains(id.model()))
                || !profile.firmwareVersions().isEmpty() && (id.firmware() == null || !profile.firmwareVersions().contains(id.firmware())))
            throw new IdentityRejected("adapter_profile_mismatch");
        if (sample != null && (!sample.deviceId().equals(next.deviceId())
                || sample.identity().model() != null && !sample.identity().model().equals(id.model())
                || sample.identity().firmware() != null && !sample.identity().firmware().equals(id.firmware())))
            throw new IdentityRejected("adapter_identity_changed");
    }

    private static final class Session {
        final Cancellation cancellation = new Cancellation();
        final AtomicBoolean inFlight = new AtomicBoolean();
        final ScheduledThreadPoolExecutor scheduler;
        final ThreadPoolExecutor worker;
        volatile DeviceAdapterFactory.Adapter adapter;
        volatile Future<?> request;
        volatile int failures;
        Session() {
            scheduler = new ScheduledThreadPoolExecutor(1, threads("AVE-DeviceEngine-scheduler"));
            scheduler.setRemoveOnCancelPolicy(true);
            worker = new ThreadPoolExecutor(1, 1, 0, TimeUnit.MILLISECONDS, new ArrayBlockingQueue<>(1), threads("AVE-DeviceEngine-io"));
        }
    }
    private static ThreadFactory threads(String name) { return r -> { Thread t = new Thread(r, name); t.setDaemon(true); return t; }; }
    public EngineRuntime() { this(Clock.systemUTC(), System::nanoTime, 500, 2000); }
    public EngineRuntime(Clock clock, LongSupplier nanos, long intervalMs, long timeoutMs) {
        if (intervalMs < 1 || timeoutMs < 1) throw new IllegalArgumentException("Positive polling policy required");
        this.clock = clock; this.nanos = nanos; this.intervalMs = intervalMs; this.timeoutMs = timeoutMs;
    }
    /** Invalidation callbacks must be short; lifecycle commands belong on the consumer's worker. */
    public AutoCloseable subscribe(Runnable listener) { listeners.add(listener); return () -> listeners.remove(listener); }
    private void changed() { for (Runnable listener : listeners) try { listener.run(); } catch (RuntimeException ignored) { } }

    public void start(DeviceAdapterFactory factory) {
        if (Thread.currentThread().getName().startsWith("AVE-DeviceEngine-"))
            throw new IllegalStateException("Schedule lifecycle control outside the adapter callback");
        control.lock(); try { startControlled(factory); } finally { control.unlock(); }
    }
    private void startControlled(DeviceAdapterFactory factory) {
        Session created; long token;
        synchronized (this) {
            if (closed) throw new IllegalStateException("Engine is closed");
            if (session != null) return;
            String declaredId = factory.id(), declaredSource = factory.sourceKind();
            if (declaredId == null || !declaredId.matches("[a-z][a-z0-9_-]{0,63}")
                    || declaredSource == null || !Set.of("simulation", "device").contains(declaredSource))
                throw new IllegalArgumentException("Invalid adapter metadata");
            var declaredProfile = java.util.Objects.requireNonNull(factory.profile(), "Adapter profile required");
            var declaredCapabilities = DeviceAdapterFactory.names(factory.capabilities(), 128);
            created = new Session(); session = created; token = ++generation;
            profile = declaredProfile; capabilities = declaredCapabilities;
            adapterId = declaredId; sourceKind = declaredSource; error = null;
            sample = null; receivedAt = null;
            state = "MONITORING"; connection = "connecting"; revision++;
        }
        changed(); schedule(created, token, factory, 0);
    }
    private void schedule(Session s, long token, DeviceAdapterFactory factory, long delay) {
        if (s.cancellation.cancelled() || s.scheduler.isShutdown()) return;
        try { s.scheduler.schedule(() -> poll(s, token, factory), delay, TimeUnit.MILLISECONDS); }
        catch (RejectedExecutionException ignored) { }
    }
    private void poll(Session s, long token, DeviceAdapterFactory factory) {
        if (s.cancellation.cancelled() || !s.inFlight.compareAndSet(false, true)) return;
        var watchdog = new java.util.concurrent.atomic.AtomicReference<ScheduledFuture<?>>();
        try {
            s.request = s.worker.submit(() -> {
                try {
                    s.cancellation.check();
                    if (s.adapter == null) s.adapter = factory.connect(s.cancellation);
                    s.cancellation.check(); var next = java.util.Objects.requireNonNull(s.adapter.poll(s.cancellation), "Adapter returned no sample"); s.cancellation.check();
                    synchronized (this) {
                        if (session != s || generation != token) return;
                        validateIdentity(next);
                        sample = next; receivedAt = clock.instant(); receivedNanos = nanos.getAsLong();
                        connection = "connected"; error = null; s.failures = 0; revision++;
                    }
                    changed();
                } catch (IdentityRejected failure) {
                    synchronized (this) {
                        if (session != s || generation != token || s.cancellation.cancelled()) return;
                        s.cancellation.cancel(); state = "ERROR"; connection = "offline";
                        error = failure.reason; revision++;
                    }
                    changed();
                } catch (Exception failure) {
                    synchronized (this) {
                        // Stop/timeout owns the final state; a late exception must not replace it.
                        if (session != s || generation != token || s.cancellation.cancelled()) return;
                        connection = "offline"; error = "adapter_read_failed"; s.failures = Math.min(8, s.failures + 1); revision++;
                    }
                    changed();
                } finally {
                    var timeout = watchdog.get(); if (timeout != null) timeout.cancel(false);
                    s.inFlight.set(false);
                    long delay = Math.min(30_000L, intervalMs * (1L << s.failures));
                    if (s.failures > 0) delay += ThreadLocalRandom.current().nextLong(Math.max(1, delay / 5));
                    schedule(s, token, factory, delay);
                }
            });
            Future<?> request = s.request;
            var timeout = s.scheduler.schedule(() -> {
                if (!request.isDone()) {
                    // A non-cooperative SDK may remain blocked; never create a second poller for it.
                    s.cancellation.cancel(); request.cancel(true);
                    synchronized (this) {
                        if (session != s || generation != token) return;
                        state = "ERROR"; connection = "offline"; error = "adapter_timeout_restart_required"; revision++;
                    }
                    changed();
                }
            }, timeoutMs, TimeUnit.MILLISECONDS);
            watchdog.set(timeout); if (request.isDone()) timeout.cancel(false);
        } catch (RejectedExecutionException stopped) { s.inFlight.set(false); }
    }

    public void stop() {
        if (Thread.currentThread().getName().startsWith("AVE-DeviceEngine-"))
            throw new IllegalStateException("Schedule lifecycle control outside the adapter callback");
        control.lock(); try { stopControlled(); } finally { control.unlock(); }
    }
    private void stopControlled() {
        Session old;
        synchronized (this) {
            old = session; if (old == null) return;
            session = null; generation++; state = "STOPPING"; revision++;
        }
        changed(); old.cancellation.cancel();
        old.scheduler.shutdownNow();
        if (old.request != null) old.request.cancel(true);
        old.worker.getQueue().clear();
        AtomicBoolean closeFailed = new AtomicBoolean();
        try { old.worker.submit(() -> { if (old.adapter != null) try { old.adapter.close(); }
            catch (Exception failure) { closeFailed.set(true); } }); }
        catch (RejectedExecutionException failure) { closeFailed.set(true); }
        old.worker.shutdown();
        boolean stopped;
        try { stopped = old.worker.awaitTermination(timeoutMs, TimeUnit.MILLISECONDS)
                && old.scheduler.awaitTermination(timeoutMs, TimeUnit.MILLISECONDS); }
        catch (InterruptedException interrupted) { Thread.currentThread().interrupt(); stopped = false; }
        stopped &= !closeFailed.get();
        if (!stopped) old.worker.shutdownNow();
        synchronized (this) {
            state = stopped ? "READY_IDLE" : "ERROR"; connection = "disconnected";
            error = stopped ? null : "adapter_stop_failed_restart_required"; revision++;
            if (!stopped) closed = true; // do not start a second collector while the old SDK might still own resources
        }
        changed(); if (!stopped) throw new IllegalStateException("Adapter stop failed; restart is required");
    }
    public synchronized Map<String, Object> status() {
        Map<String, Object> out = new LinkedHashMap<>(); out.put("engineEpoch", epoch); out.put("revision", revision);
        out.put("state", state); out.put("sourceKind", sourceKind); out.put("error", error); return java.util.Collections.unmodifiableMap(out);
    }
    public synchronized Map<String, Object> snapshot() {
        Map<String, Object> out = new LinkedHashMap<>(); out.put("schemaVersion", 1); out.put("engineEpoch", epoch);
        out.put("revision", revision); out.put("contextGeneration", 1); out.put("generatedAt", clock.instant().toString());
        List<Map<String, Object>> devices = new ArrayList<>();
        if (sample != null) {
            long age = Math.max(0, TimeUnit.NANOSECONDS.toMillis(nanos.getAsLong() - receivedNanos));
            Map<String, Object> fields = new LinkedHashMap<>();
            sample.fields().forEach((name, value) -> {
                boolean stale = value.quality().equals("observed") && (age > value.ttlMs() || !connection.equals("connected"));
                Map<String, Object> field = new LinkedHashMap<>(); field.put("value", value.value()); field.put("unit", value.unit());
                field.put("quality", stale ? "stale" : value.quality());
                Map<String, Object> source = new LinkedHashMap<>(); source.put("adapterId", adapterId);
                source.put("sourceKind", sourceKind); source.put("firmware", sample.identity().firmware()); field.put("source", java.util.Collections.unmodifiableMap(source));
                field.put("deviceTime", value.deviceTime() == null ? null : value.deviceTime().toString());
                field.put("receivedAt", receivedAt.toString()); field.put("ageMs", age); field.put("ttlMs", value.ttlMs());
                field.put("reasonCode", stale ? "sample_stale" : value.reasonCode()); fields.put(name, java.util.Collections.unmodifiableMap(field));
            });
            var adapter = new LinkedHashMap<String, Object>(); adapter.put("id", adapterId);
            adapter.put("protocol", profile.protocol()); adapter.put("version", profile.version()); adapter.put("evidence", profile.evidence());
            adapter.put("models", profile.models().stream().sorted().toList());
            adapter.put("firmwareVersions", profile.firmwareVersions().stream().sorted().toList());
            adapter.put("capabilities", capabilities.stream().sorted().toList());
            var device = new LinkedHashMap<String, Object>(); device.put("deviceId", sample.deviceId());
            device.put("identityQuality", sample.identityQuality()); device.put("connection", connection);
            device.put("model", sample.identity().model()); device.put("firmware", sample.identity().firmware());
            device.put("adapter", java.util.Collections.unmodifiableMap(adapter));
            device.put("fields", java.util.Collections.unmodifiableMap(fields));
            devices.add(java.util.Collections.unmodifiableMap(device));
        }
        out.put("devices", List.copyOf(devices)); return java.util.Collections.unmodifiableMap(out);
    }
    @Override public void close() {
        control.lock(); try {
            synchronized (this) { if (closed) return; }
            stop(); synchronized (this) { closed = true; if (!state.equals("ERROR")) state = "CLOSED"; revision++; }
        } finally { listeners.clear(); control.unlock(); }
    }
}
