package com.vjstb.ledscheme.addon;

import java.util.*;
import java.util.concurrent.*;

/** Owner-scoped local services. No executors until first read/notification;
 * bounded workers/queue and deadlines prevent a slow reader from multiplying threads. */
final class AddonServiceDirectory implements AutoCloseable {
    private final Object lock = new Object();
    private final Map<String,Registration> registrations = new HashMap<>();
    private final Set<Client> clients = new HashSet<>();
    private final long timeoutMs;
    private ThreadPoolExecutor workers;
    private ScheduledThreadPoolExecutor timer;
    private boolean closed;
    AddonServiceDirectory() { this(5000); }
    AddonServiceDirectory(long timeoutMs) { if (timeoutMs < 1) throw new IllegalArgumentException(); this.timeoutMs = timeoutMs; }
    private static AddonException error(String code) { return new AddonException(code, code.replace('_', ' ')); }
    private static String key(String publisher, String name) { return publisher + "/" + name; }
    private static final class Registration {
        final AddonService service; final AddonServices.Descriptor descriptor;
        boolean active = true;
        Registration(String publisher, AddonService service, String generation) {
            this.service = service; descriptor = new AddonServices.Descriptor(publisher, service.name(), service.major(), generation, service.operations());
        }
    }
    AutoCloseable publish(String publisher, List<AddonService> services) {
        var owned = new ArrayList<Registration>(); var names = new HashSet<String>(); String generation = UUID.randomUUID().toString();
        synchronized (lock) {
            if (closed) throw error("service_unavailable");
            if (services.size() > 32) throw error("resource_limit");
            for (var service : services) {
                if (!names.add(service.name()) || registrations.containsKey(key(publisher, service.name()))) throw error("service_duplicate");
                owned.add(new Registration(publisher, service, generation));
            }
            for (var r : owned) registrations.put(key(publisher, r.service.name()), r);
        }
        return () -> revoke(owned);
    }
    private void revoke(List<Registration> owned) {
        List<Lease> closing;
        synchronized (lock) {
            for (var r : owned) { r.active = false; registrations.remove(key(r.descriptor.publisherId(), r.service.name()), r); }
            closing = clients.stream().flatMap(c -> c.leases.stream()).filter(l -> owned.contains(l.registration)).toList();
        }
        closing.forEach(Lease::close);
    }
    Client client() { synchronized (lock) { if (closed) throw error("service_unavailable"); var client = new Client(); clients.add(client); return client; } }
    final class Client implements AddonServices, AutoCloseable {
        private final Set<Lease> leases = new HashSet<>(); private boolean stopped;
        public Handle open(String publisherId, String name, int major) {
            synchronized (lock) {
                if (closed || stopped) throw error("module_disabled");
                var r = registrations.get(key(publisherId, name)); if (r == null) throw error("service_unavailable");
                if (r.service.major() != major) throw error("service_incompatible");
                if (leases.size() >= 32) throw error("resource_limit");
                var lease = new Lease(this, r); leases.add(lease); return lease;
            }
        }
        public void close() {
            List<Lease> closing;
            synchronized (lock) { if (stopped) return; stopped = true; closing = List.copyOf(leases); }
            closing.forEach(Lease::close);
            synchronized (lock) { clients.remove(this); idle(); }
        }
    }
    private void executors() {
        if (workers != null && !workers.isShutdown()) return;
        if (workers != null && !workers.isTerminated()) throw error("service_restart_required");
        workers = new ThreadPoolExecutor(2, 2, 10, TimeUnit.SECONDS, new ArrayBlockingQueue<>(32), r -> {
            var thread = new Thread(r, "AVE-AddonServices-read"); thread.setDaemon(true); return thread;
        });
        workers.allowCoreThreadTimeOut(true);
        timer = new ScheduledThreadPoolExecutor(1, r -> { var thread = new Thread(r, "AVE-AddonServices-timeout"); thread.setDaemon(true); return thread; });
        timer.setRemoveOnCancelPolicy(true);
    }
    private void idle() {
        if (clients.stream().anyMatch(c -> !c.leases.isEmpty())) return;
        if (timer != null) timer.shutdownNow(); if (workers != null) workers.shutdownNow();
    }
    private final class Lease implements AddonServices.Handle {
        final Client owner; final Registration registration;
        final Set<Request> requests = new HashSet<>(); final Set<Subscription> subscriptions = new HashSet<>();
        boolean stopped;
        Lease(Client owner, Registration registration) { this.owner = owner; this.registration = registration; }
        private void check() { if (closed || stopped || owner.stopped || !registration.active) throw error("service_unavailable"); }
        public AddonServices.Descriptor descriptor() { return registration.descriptor; }
        public CompletionStage<Map<String,Object>> read(String operation, Map<String,Object> input) {
            try {
                var copied = ServiceValues.copy(input);
                synchronized (lock) {
                    check(); if (!registration.service.operations().contains(operation)) throw error("service_unknown_operation");
                    if (requests.size() >= 32) throw error("service_busy"); executors();
                    var request = new Request(this); requests.add(request);
                    request.work = new FutureTask<>(() -> {
                        try {
                            synchronized (lock) { check(); }
                            Map<String,Object> provided;
                            try { provided = registration.service.reader().read(operation, copied); }
                            catch (Exception | LinkageError failure) { throw error("service_failed"); }
                            var result = ServiceValues.copy(provided);
                            synchronized (lock) { check(); }
                            request.finish(result, null);
                        } catch (Exception | LinkageError failure) {
                            request.finish(null, failure instanceof AddonException ? failure : error("service_failed"));
                        }
                        return null;
                    });
                    try {
                        workers.execute(request.work);
                        request.deadline = timer.schedule(() -> request.cancel("service_timeout"), timeoutMs, TimeUnit.MILLISECONDS);
                        if (request.result.isDone()) request.deadline.cancel(false);
                    } catch (RejectedExecutionException full) { request.cancel("service_busy"); }
                    return request.result.minimalCompletionStage();
                }
            } catch (RuntimeException failure) { return CompletableFuture.failedFuture(failure); }
        }
        public AutoCloseable subscribe(Runnable callback) {
            Objects.requireNonNull(callback); var subscription = new Subscription(this, callback);
            synchronized (lock) { check(); if (subscriptions.size() >= 32) throw error("resource_limit"); subscriptions.add(subscription); }
            try {
                var cleanup = Objects.requireNonNull(registration.service.invalidations().subscribe(subscription::signal));
                boolean rejected;
                synchronized (lock) { rejected = subscription.stopped || stopped || owner.stopped || !registration.active;
                    if (!rejected) subscription.cleanup = cleanup; }
                if (rejected) { closeQuietly(cleanup); subscription.close(); throw error("service_unavailable"); }
                return subscription;
            } catch (Exception failure) { subscription.close(); throw failure instanceof AddonException known ? known : error("service_failed"); }
        }
        public void close() {
            List<Request> pending; List<Subscription> listeners;
            synchronized (lock) { if (stopped) return; stopped = true; owner.leases.remove(this);
                pending = List.copyOf(requests); listeners = List.copyOf(subscriptions); }
            pending.forEach(r -> r.cancel("service_unavailable")); listeners.forEach(Subscription::close);
            synchronized (lock) { idle(); }
        }
    }
    private final class Request {
        final Lease lease; final CompletableFuture<Map<String,Object>> result = new CompletableFuture<>();
        FutureTask<Void> work; volatile ScheduledFuture<?> deadline;
        Request(Lease lease) { this.lease = lease; }
        void finish(Map<String,Object> value, Throwable failure) {
            if (failure == null) result.complete(value); else result.completeExceptionally(failure);
            if (deadline != null) deadline.cancel(false);
            synchronized (lock) { lease.requests.remove(this); }
        }
        void cancel(String reason) {
            finish(null, error(reason));
            if (work != null) { work.cancel(true); synchronized (lock) { if (workers != null) workers.remove(work); } }
        }
    }
    private final class Subscription implements AutoCloseable {
        final Lease lease; final Runnable callback; AutoCloseable cleanup; boolean pending, stopped;
        Subscription(Lease lease, Runnable callback) { this.lease = lease; this.callback = callback; }
        void signal() {
            synchronized (lock) {
                if (stopped || pending || lease.stopped || lease.owner.stopped || !lease.registration.active || closed) return;
                try {
                    executors(); pending = true;
                    workers.execute(() -> {
                        try {
                            synchronized (lock) {
                                if (stopped || lease.stopped || lease.owner.stopped || !lease.registration.active || closed) return; }
                            try { callback.run(); } catch (RuntimeException ignored) { }
                        } finally { synchronized (lock) { pending = false; } }
                    });
                } catch (RejectedExecutionException full) { pending = false; }
                catch (AddonException unavailable) { pending = false; }
            }
        }
        public void close() {
            AutoCloseable old;
            synchronized (lock) { if (stopped) return; stopped = true; lease.subscriptions.remove(this); old = cleanup; cleanup = null; }
            closeQuietly(old);
        }
    }
    private static void closeQuietly(AutoCloseable resource) { if (resource != null) try { resource.close(); } catch (Exception ignored) { } }
    public void close() {
        List<Client> closing;
        synchronized (lock) { if (closed) return; closed = true; registrations.values().forEach(r -> r.active = false);
            registrations.clear(); closing = List.copyOf(clients); }
        closing.forEach(Client::close); synchronized (lock) { idle(); }
    }
}
