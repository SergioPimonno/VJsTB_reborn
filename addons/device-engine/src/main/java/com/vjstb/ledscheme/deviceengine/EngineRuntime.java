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
    private final PollingDomain domain;
    private final String expectedDeviceId;
    private final List<Runnable> listeners = new CopyOnWriteArrayList<>();
    private final java.util.concurrent.locks.ReentrantLock control = new java.util.concurrent.locks.ReentrantLock();
    private long revision, generation;
    private String state = "READY_IDLE", connection = "disconnected", sourceKind = "simulation", adapterId = "none";
    private String error;
    private DeviceAdapterFactory.Profile profile = DeviceAdapterFactory.Profile.unspecified();
    private Set<String> capabilities = Set.of();
    private DeviceAdapterFactory.Sample sample;
    private List<DeviceAdapterFactory.Port> ports = List.of();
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
        if (expectedDeviceId != null && !expectedDeviceId.equals(next.deviceId()))
            throw new IdentityRejected("adapter_identity_mismatch");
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
        final Object submissions = new Object();
        final AtomicBoolean inFlight = new AtomicBoolean();
        final ScheduledThreadPoolExecutor scheduler;
        final ExecutorService worker;
        final PollingDomain.Scope shared;
        volatile DeviceAdapterFactory.Adapter adapter;
        volatile Future<?> request;
        volatile int failures;
        Session(PollingDomain domain) {
            shared = domain == null ? null : domain.acquireScope();
            if (shared == null) {
                scheduler = new ScheduledThreadPoolExecutor(1, threads("AVE-DeviceEngine-scheduler"));
                scheduler.setRemoveOnCancelPolicy(true);
                worker = new ThreadPoolExecutor(1, 1, 0, TimeUnit.MILLISECONDS, new ArrayBlockingQueue<>(1), threads("AVE-DeviceEngine-io"));
            } else { scheduler = null; worker = shared.worker; }
        }
        AutoCloseable enter() throws InterruptedException { return shared == null ? () -> { } : shared.enter(cancellation); }
        boolean schedulerStopped() { return shared == null ? scheduler.isShutdown() : shared.isStopped(); }
        ScheduledFuture<?> schedule(Runnable action, long delayMs) {
            return shared == null ? scheduler.schedule(action, delayMs, TimeUnit.MILLISECONDS) : shared.schedule(action, delayMs);
        }
        void shutdownScheduler() { if (shared == null) scheduler.shutdownNow(); else shared.shutdownScheduler(); }
        boolean awaitScheduler(long timeoutMs) throws InterruptedException {
            return shared == null ? scheduler.awaitTermination(timeoutMs, TimeUnit.MILLISECONDS) : shared.awaitScheduler(timeoutMs);
        }
        void release(boolean clean) { if (shared != null) shared.release(clean); }
        void clearQueued() { if (shared == null) ((ThreadPoolExecutor) worker).getQueue().clear(); else shared.worker.clearQueued(); }
    }
    private static ThreadFactory threads(String name) { return r -> { Thread t = new Thread(r, name); t.setDaemon(true); return t; }; }
    public EngineRuntime() { this(Clock.systemUTC(), System::nanoTime, 500, 2000); }
    public EngineRuntime(Clock clock, LongSupplier nanos, long intervalMs, long timeoutMs) {
        this(clock, nanos, intervalMs, timeoutMs, null);
    }
    EngineRuntime(Clock clock, LongSupplier nanos, long intervalMs, long timeoutMs, PollingDomain domain) {
        this(clock, nanos, intervalMs, timeoutMs, domain, null);
    }
    EngineRuntime(Clock clock, LongSupplier nanos, long intervalMs, long timeoutMs, PollingDomain domain, String expectedDeviceId) {
        if (intervalMs < 1 || timeoutMs < 1) throw new IllegalArgumentException("Positive polling policy required");
        this.clock = clock; this.nanos = nanos; this.intervalMs = intervalMs; this.timeoutMs = timeoutMs; this.domain = domain;
        this.expectedDeviceId = expectedDeviceId;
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
            created = new Session(domain); session = created; token = ++generation;
            profile = declaredProfile; capabilities = declaredCapabilities;
            adapterId = declaredId; sourceKind = declaredSource; error = null;
            sample = null; ports = List.of(); receivedAt = null;
            state = "MONITORING"; connection = "connecting"; revision++;
        }
        changed(); schedule(created, token, factory, 0);
    }
    private void schedule(Session s, long token, DeviceAdapterFactory factory, long delay) {
        if (s.cancellation.cancelled() || s.schedulerStopped()) return;
        try { s.schedule(() -> poll(s, token, factory), delay); }
        catch (RejectedExecutionException ignored) { }
    }
    private void poll(Session s, long token, DeviceAdapterFactory factory) {
        synchronized (s.submissions) {
        if (s.cancellation.cancelled() || !s.inFlight.compareAndSet(false, true)) return;
        var watchdog = new java.util.concurrent.atomic.AtomicReference<ScheduledFuture<?>>();
        try {
            s.request = s.worker.submit(() -> {
                try (var permit = s.enter()) {
                    s.cancellation.check();
                    if (s.adapter == null) s.adapter = factory.connect(s.cancellation);
                    s.cancellation.check(); var next = java.util.Objects.requireNonNull(s.adapter.poll(s.cancellation), "Adapter returned no sample"); s.cancellation.check();
                    var nextPorts = DeviceAdapterFactory.validatePorts(s.adapter.ports(), next.fields());
                    synchronized (this) {
                        if (session != s || generation != token) return;
                        validateIdentity(next);
                        sample = next; ports = nextPorts; receivedAt = clock.instant(); receivedNanos = nanos.getAsLong();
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
            var timeout = s.schedule(() -> {
                if (!request.isDone()) {
                    // A non-cooperative SDK may remain blocked; never create a second poller for it.
                    s.cancellation.cancel(); request.cancel(true);
                    synchronized (this) {
                        if (session != s || generation != token) return;
                        state = "ERROR"; connection = "offline"; error = "adapter_timeout_restart_required"; revision++;
                    }
                    changed();
                }
            }, timeoutMs);
            watchdog.set(timeout); if (request.isDone()) timeout.cancel(false);
        } catch (RejectedExecutionException stopped) { s.inFlight.set(false); }
        }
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
        AtomicBoolean closeFailed = new AtomicBoolean(), closeStarted = new AtomicBoolean();
        Future<?> cleanup = null;
        synchronized (old.submissions) {
        old.shutdownScheduler();
        if (old.request != null) old.request.cancel(true);
        old.clearQueued();
        try { cleanup = old.worker.submit(() -> { closeStarted.set(true); if (old.adapter != null) try { old.adapter.close(); }
            catch (Exception failure) { closeFailed.set(true); } }); }
        catch (RejectedExecutionException failure) { closeFailed.set(true); }
        old.worker.shutdown();
        }
        boolean stopped;
        try { stopped = old.worker.awaitTermination(timeoutMs, TimeUnit.MILLISECONDS)
                && old.awaitScheduler(timeoutMs); }
        catch (InterruptedException interrupted) { Thread.currentThread().interrupt(); stopped = false; }
        stopped &= !closeFailed.get();
        // The request is already interrupted. Preserve queued cleanup until its
        // actual body returns, even if stop has to report failure meanwhile.
        if (!stopped && closeStarted.get() && cleanup != null) cleanup.cancel(true);
        old.release(stopped);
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
            device.put("ports", ports.stream().map(port -> Map.<String,Object>of(
                    "id", port.id(), "label", port.label(), "role", port.role(), "metrics", port.metrics())).toList());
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
