package com.vjstb.ledscheme.deviceengine;

import com.vjstb.ledscheme.deviceengine.spi.DeviceAdapterFactory;
import java.time.Clock;
import java.util.*;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.locks.ReentrantLock;
import java.util.function.LongSupplier;

/** Owns explicitly requested monitoring sessions. Consumers share a collector and
 * release independent leases; cache reads never acquire a lease or perform I/O.
 * Endpoint keys are canonical, opaque transport identities supplied by the caller,
 * not display names or secrets. No DNS, discovery, or guessed identity merging occurs.
 * This ownership is local to this registry; it cannot exclude another application. */
public final class DeviceRegistry implements AutoCloseable {
    public record Target(String deviceId, String endpointKey, String credentialProfileId) {
        public Target {
            text(deviceId, 256); text(endpointKey, 256); text(credentialProfileId, 128);
        }
        private static void text(String value, int limit) {
            if (value == null || value.isBlank() || value.length() > limit
                    || value.chars().anyMatch(Character::isISOControl))
                throw new IllegalArgumentException("Invalid device binding");
        }
    }
    private record Metadata(String adapterId, String sourceKind,
                            DeviceAdapterFactory.Profile profile, Set<String> capabilities) {
        static Metadata read(DeviceAdapterFactory factory) {
            String id = factory.id(), source = factory.sourceKind();
            if (id == null || !id.matches("[a-z][a-z0-9_-]{0,63}")
                    || source == null || !Set.of("device", "simulation").contains(source))
                throw new IllegalArgumentException("Invalid adapter metadata");
            return new Metadata(id, source, Objects.requireNonNull(factory.profile()),
                    DeviceAdapterFactory.names(factory.capabilities(), 128));
        }
        DeviceAdapterFactory bind(DeviceAdapterFactory delegate) {
            return new DeviceAdapterFactory() {
                public String id() { return adapterId; }
                public String sourceKind() { return sourceKind; }
                public Profile profile() { return profile; }
                public Set<String> capabilities() { return capabilities; }
                public Adapter connect(Cancellation cancellation) throws Exception { return delegate.connect(cancellation); }
            };
        }
    }
    private static final class Entry {
        final Target target;
        final Metadata metadata;
        final EngineRuntime runtime;
        AutoCloseable subscription;
        int consumers = 1;
        long observedRevision = -1;
        boolean stopping, stopFailed;
        Entry(Target target, Metadata metadata, EngineRuntime runtime) {
            this.target = target; this.metadata = metadata; this.runtime = runtime;
        }
    }
    public final class Lease implements AutoCloseable {
        private final Entry entry;
        private final AtomicBoolean released = new AtomicBoolean();
        private Lease(Entry entry) { this.entry = entry; }
        public String deviceId() { return entry.target.deviceId(); }
        @Override public void close() {
            requireControlThread();
            if (released.compareAndSet(false, true)) release(entry);
        }
    }

    private final String epoch = UUID.randomUUID().toString();
    private final Object state = new Object();
    private final ReentrantLock control = new ReentrantLock();
    private final Map<String, Entry> devices = new LinkedHashMap<>();
    private final Map<String, Entry> endpoints = new HashMap<>();
    private final List<Runnable> listeners = new CopyOnWriteArrayList<>();
    private final ThreadLocal<Boolean> notifying = ThreadLocal.withInitial(() -> false);
    private final PollingDomain domain;
    private final Clock clock;
    private final LongSupplier nanos;
    private final long intervalMs, timeoutMs;
    private final int maxConsumers;
    private long revision;
    private int consumers;
    private boolean closed, stopping;

    public DeviceRegistry() { this(64, 4, 500, 2000); }
    public DeviceRegistry(int maxDevices, int workers, long intervalMs, long timeoutMs) {
        this(maxDevices, workers, intervalMs, timeoutMs, Clock.systemUTC(), System::nanoTime);
    }
    DeviceRegistry(int maxDevices, int workers, long intervalMs, long timeoutMs, Clock clock, LongSupplier nanos) {
        if (intervalMs < 1 || timeoutMs < 1) throw new IllegalArgumentException("Positive polling policy required");
        domain = new PollingDomain(maxDevices, workers); maxConsumers = maxDevices * 64;
        this.clock = Objects.requireNonNull(clock); this.nanos = Objects.requireNonNull(nanos);
        this.intervalMs = intervalMs; this.timeoutMs = timeoutMs;
    }
    private void requireControlThread() {
        if (notifying.get() || Thread.currentThread().getName().startsWith("AVE-DeviceEngine-"))
            throw new IllegalStateException("Schedule lifecycle control outside the adapter callback");
    }
    public AutoCloseable subscribe(Runnable listener) {
        Objects.requireNonNull(listener);
        synchronized (state) {
            if (closed) throw new IllegalStateException("Registry is closed");
            listeners.add(listener);
        }
        return () -> listeners.remove(listener);
    }
    private void changed() {
        if (notifying.get()) return;
        notifying.set(true);
        try { for (Runnable listener : listeners) try { listener.run(); } catch (RuntimeException ignored) { } }
        finally { notifying.remove(); }
    }
    private void sampleChanged(Entry entry) {
        synchronized (state) {
            if (devices.get(entry.target.deviceId()) != entry) return;
            observe(entry, ((Number) entry.runtime.status().get("revision")).longValue());
        }
        changed();
    }
    private void observe(Entry entry, long childRevision) {
        if (childRevision > entry.observedRevision) { entry.observedRevision = childRevision; revision++; }
    }

    /** Explicit monitoring action, not discovery. Conflicting bindings are rejected
     * before connect, including different adapters/credentials for one endpoint. */
    public Lease acquire(Target target, DeviceAdapterFactory factory) {
        requireControlThread(); Objects.requireNonNull(target); Objects.requireNonNull(factory);
        control.lock();
        try {
            Metadata metadata = Metadata.read(factory);
            Entry created;
            synchronized (state) {
                if (closed || domain.poisoned()) throw new IllegalStateException("Registry unavailable; restart required");
                if (consumers >= maxConsumers) throw new IllegalStateException("Consumer limit reached");
                Entry existing = devices.get(target.deviceId());
                if (existing != null) {
                    if (existing.stopping || !existing.target.equals(target) || !existing.metadata.equals(metadata))
                        throw new IllegalStateException("Device already has a different monitoring binding");
                    existing.consumers++; consumers++; revision++;
                    return new Lease(existing);
                }
                if (endpoints.containsKey(target.endpointKey()))
                    throw new IllegalStateException("Endpoint already has a monitoring owner");
                var runtime = new EngineRuntime(clock, nanos, intervalMs, timeoutMs, domain, target.deviceId());
                created = new Entry(target, metadata, runtime);
                created.subscription = runtime.subscribe(() -> sampleChanged(created));
                devices.put(target.deviceId(), created); endpoints.put(target.endpointKey(), created);
                consumers++; revision++;
            }
            try { created.runtime.start(metadata.bind(factory)); }
            catch (RuntimeException failure) {
                synchronized (state) { remove(created); consumers--; revision++; }
                unsubscribe(created);
                try { created.runtime.close(); } catch (RuntimeException cleanup) { failure.addSuppressed(cleanup); }
                throw failure;
            }
            return new Lease(created);
        } finally { control.unlock(); changed(); }
    }
    private void remove(Entry entry) {
        devices.remove(entry.target.deviceId(), entry); endpoints.remove(entry.target.endpointKey(), entry);
    }
    private static void unsubscribe(Entry entry) {
        try { entry.subscription.close(); } catch (Exception ignored) { }
    }
    private void release(Entry entry) {
        control.lock();
        try {
            synchronized (state) {
                if (closed || devices.get(entry.target.deviceId()) != entry) return;
                entry.consumers--; consumers--; revision++;
                if (entry.consumers != 0) return;
                entry.stopping = true;
            }
            try {
                entry.runtime.close();
                synchronized (state) { remove(entry); revision++; }
            } catch (RuntimeException failure) {
                synchronized (state) { entry.stopFailed = true; revision++; }
                throw failure;
            } finally { unsubscribe(entry); }
        } finally { control.unlock(); changed(); }
    }
    private String phase() {
        if (devices.values().stream().anyMatch(e -> e.stopFailed || "ERROR".equals(e.runtime.status().get("state")))) return "ERROR";
        if (stopping) return "STOPPING";
        if (closed) return "CLOSED";
        return devices.isEmpty() ? "READY_IDLE" : "MONITORING";
    }
    public Map<String, Object> status() {
        synchronized (state) {
            List<Map<String, Object>> sessions = new ArrayList<>();
            for (Entry entry : devices.values()) {
                var child = entry.runtime.status(); observe(entry, ((Number) child.get("revision")).longValue());
                var session = new LinkedHashMap<String, Object>(); session.put("deviceId", entry.target.deviceId());
                session.put("adapterId", entry.metadata.adapterId()); session.put("sourceKind", entry.metadata.sourceKind());
                session.put("consumers", entry.consumers); session.put("state", entry.stopping ? entry.stopFailed ? "ERROR" : "STOPPING" : child.get("state"));
                session.put("error", child.get("error")); sessions.add(Collections.unmodifiableMap(session));
            }
            var result = new LinkedHashMap<String, Object>(); result.put("engineEpoch", epoch); result.put("revision", revision);
            result.put("state", phase()); result.put("sessions", List.copyOf(sessions)); result.put("consumerCount", consumers);
            return Collections.unmodifiableMap(result);
        }
    }
    @SuppressWarnings("unchecked")
    public Map<String, Object> snapshot() {
        synchronized (state) {
            List<Map<String, Object>> cachedDevices = new ArrayList<>();
            for (Entry entry : devices.values()) {
                var snapshot = entry.runtime.snapshot(); observe(entry, ((Number) snapshot.get("revision")).longValue());
                cachedDevices.addAll((List<Map<String, Object>>) snapshot.get("devices"));
            }
            var result = new LinkedHashMap<String, Object>(); result.put("schemaVersion", 1); result.put("engineEpoch", epoch);
            result.put("revision", revision); result.put("contextGeneration", 1); result.put("generatedAt", clock.instant().toString());
            result.put("devices", List.copyOf(cachedDevices)); return Collections.unmodifiableMap(result);
        }
    }
    @Override public void close() {
        requireControlThread(); control.lock();
        try {
            List<Entry> remaining;
            synchronized (state) {
                if (closed) return;
                closed = true; stopping = true; consumers = 0; remaining = List.copyOf(devices.values());
                for (Entry entry : remaining) { entry.consumers = 0; entry.stopping = true; }
                revision++;
            }
            changed(); RuntimeException failure = null;
            for (Entry entry : remaining) {
                try {
                    if (entry.stopFailed) throw new IllegalStateException("Adapter stop failed; restart is required");
                    entry.runtime.close(); synchronized (state) { remove(entry); }
                }
                catch (RuntimeException problem) {
                    synchronized (state) { entry.stopFailed = true; }
                    if (failure == null) failure = problem; else failure.addSuppressed(problem);
                } finally { unsubscribe(entry); }
            }
            domain.close();
            synchronized (state) { stopping = false; revision++; }
            changed(); if (failure != null) throw failure;
        } finally { listeners.clear(); control.unlock(); }
    }
}
