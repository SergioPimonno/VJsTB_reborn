package com.vjstb.ledscheme.api;

import java.util.*;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.LongSupplier;

/** Ephemeral, bounded presence for the cursor plug-in. No parameters, results, credentials or reasoning are kept.
 * Real calls and agent-reported planning are separate: silence is never proof of thinking or disconnection.
 * The transport thread publishes QUEUED before entering the EDT and COMPUTING before detached ApiWork. */
public final class ApiActivity {
    public record Target(String sceneId, String screenId, String sheetId, String nodeId) {
        public static final Target NONE = new Target(null, null, null, null);
    }
    public record Call(long id, String operation, String title, String phase, Target target,
                       long elapsedMillis, long finishedAgoMillis, Integer status, String errorCode) { }
    public record Signal(String state, String summary, Integer percent, Target target,
                         long ageMillis, long ttlMillis, boolean stale) { }
    /** id is an opaque presence id, never a credential or its identifier. */
    public record Agent(String id, String name, Call current, Call last, Signal signal, int activeCalls) { }
    private static final int AGENT_LIMIT = 64;
    private static final long RETENTION_NANOS = 30L * 60 * 1_000_000_000;
    private final LongSupplier nanos;
    private final AtomicLong sequence = new AtomicLong();
    private final Map<String, Entry> agents = new LinkedHashMap<>();
    private final List<Runnable> listeners = new CopyOnWriteArrayList<>();
    private static final class Entry {
        final String id = UUID.randomUUID().toString();
        String name;
        long touched;
        final Map<Long, Running> calls = new LinkedHashMap<>();
        Running last;
        String state, summary;
        Integer percent;
        Target target = Target.NONE;
        long reported, ttl;
    }
    private static final class Running {
        long id, started, finished;
        String operation, title, phase;
        Target target;
        Integer status;
        String errorCode;
    }
    public record Ticket(String agentKey, long callId) { }
    public ApiActivity() { this(System::nanoTime); }
    ApiActivity(LongSupplier nanos) { this.nanos = nanos; }
    private static String key(ApiCaller caller) {
        return caller.tokenId() != null ? "token:" + caller.tokenId() : "temporary:" + caller.name();
    }
    private Entry entry(ApiCaller caller) {
        long now = nanos.getAsLong();
        agents.values().removeIf(e -> e.calls.isEmpty() && now - e.touched > RETENTION_NANOS);
        Entry e = agents.get(key(caller));
        if (e == null) {
            if (agents.size() >= AGENT_LIMIT) {
                String oldest = agents.entrySet().stream().filter(v -> v.getValue().calls.isEmpty())
                        .min(Comparator.comparingLong(v -> v.getValue().touched)).map(Map.Entry::getKey).orElse(null);
                if (oldest == null) return null; // visualization must never block an engineering operation
                agents.remove(oldest);
            }
            e = new Entry(); agents.put(key(caller), e);
        }
        e.name = caller.name() == null ? null : caller.name().replaceAll("[\\p{Cntrl}]", " ");
        if (e.name != null && e.name.length() > 80) e.name = e.name.substring(0, 80);
        e.touched = now;
        return e;
    }
    public Ticket begin(ApiCaller caller, String operation, String title, Target target) {
        Ticket ticket;
        synchronized (this) {
            Entry e = entry(caller);
            if (e == null) return null;
            Running r = new Running(); r.id = sequence.incrementAndGet(); r.started = nanos.getAsLong();
            r.operation = operation; r.title = title; r.phase = "QUEUED"; r.target = target;
            e.calls.put(r.id, r); ticket = new Ticket(key(caller), r.id);
        }
        changed(); return ticket;
    }
    public void phase(Ticket ticket, String phase, Target target) {
        if (ticket == null) return;
        synchronized (this) {
            Entry e = agents.get(ticket.agentKey()); Running r = e == null ? null : e.calls.get(ticket.callId());
            if (r == null) return;
            r.phase = phase; if (target != null) r.target = target; e.touched = nanos.getAsLong();
        }
        changed();
    }
    public void finish(Ticket ticket, int status, String errorCode) {
        if (ticket == null) return;
        synchronized (this) {
            Entry e = agents.get(ticket.agentKey()); Running r = e == null ? null : e.calls.remove(ticket.callId());
            if (r == null) return;
            r.finished = nanos.getAsLong(); r.status = status; r.errorCode = errorCode;
            r.phase = status < 400 ? "SUCCEEDED" : status < 500 ? "REJECTED" : "FAILED";
            e.last = r; e.touched = r.finished;
        }
        changed();
    }
    /** Own public summary, not hidden reasoning. READ scope is sufficient: no project/settings/file is modified. */
    public void report(ApiCaller caller, String state, String summary, Integer percent, Target target, int ttlSeconds) {
        if (!Set.of("THINKING", "WORKING", "WAITING", "DONE", "ERROR").contains(state)) throw ApiException.badRequest("Неизвестный этап агента");
        if (summary == null || summary.isBlank() || summary.length() > 240 || summary.chars().anyMatch(Character::isISOControl))
            throw ApiException.badRequest("summary: короткая публичная подпись 1–240 символов без управляющих символов");
        if (percent != null && (percent < 0 || percent > 100)) throw ApiException.badRequest("percent: 0–100");
        if (ttlSeconds < 10 || ttlSeconds > 300) throw ApiException.badRequest("ttlSeconds: 10–300");
        synchronized (this) {
            Entry e = entry(caller);
            if (e == null) throw new ApiException(429, "presence_limit", "Слишком много активных агентов для визуализации");
            e.state = state; e.summary = summary; e.percent = percent; e.target = target;
            e.reported = nanos.getAsLong(); e.ttl = ttlSeconds * 1_000L;
        }
        changed();
    }
    public synchronized List<Agent> snapshot() { return snapshot(null); }
    /** Only a missing token name receives the local UI caption. A user can name a token "Агент". */
    public synchronized List<Agent> snapshotForDisplay(String unnamedAgent) { return snapshot(null, unnamedAgent); }
    /** Agents may inspect their own presence; only the local UI sees all connected agents. */
    public synchronized List<Agent> snapshot(ApiCaller caller) {
        return snapshot(caller, "Агент");
    }
    private List<Agent> snapshot(ApiCaller caller, String unnamedAgent) {
        long now = nanos.getAsLong();
        List<Agent> out = new ArrayList<>();
        for (var pair : agents.entrySet()) {
            if (caller != null && !pair.getKey().equals(key(caller))) continue;
            Entry e = pair.getValue();
            if (e.calls.isEmpty() && now - e.touched > RETENTION_NANOS) continue;
            Running current = e.calls.values().stream().reduce((a, b) -> b).orElse(null);
            long age = elapsed(now, e.reported);
            Signal signal = e.state == null ? null : new Signal(e.state, e.summary, e.percent, e.target, age, e.ttl,
                    !Set.of("DONE", "ERROR").contains(e.state) && age > e.ttl);
            out.add(new Agent(e.id, e.name == null ? unnamedAgent : e.name, view(current, now), view(e.last, now), signal, e.calls.size()));
        }
        return List.copyOf(out);
    }
    private static long elapsed(long now, long start) { return Math.max(0, (now - start) / 1_000_000); }
    private static Call view(Running r, long now) {
        return r == null ? null : new Call(r.id, r.operation, r.title, r.phase, r.target,
                elapsed(r.status == null ? now : r.finished, r.started), r.status == null ? 0 : elapsed(now, r.finished), r.status, r.errorCode);
    }
    public void addListener(Runnable listener) { listeners.add(listener); }
    public void removeListener(Runnable listener) { listeners.remove(listener); }
    private void changed() {
        for (Runnable listener : listeners) {
            try { listener.run(); } catch (RuntimeException ignored) { /* An optional visualizer cannot fail an API call. */ }
        }
    }
}
