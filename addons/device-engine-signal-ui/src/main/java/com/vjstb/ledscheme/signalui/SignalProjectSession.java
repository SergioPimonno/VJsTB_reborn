package com.vjstb.ledscheme.signalui;

import com.vjstb.ledscheme.addon.*;
import com.vjstb.ledscheme.addon.ProjectReadView.*;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.CompletionException;
import java.util.function.Consumer;
import javax.swing.SwingUtilities;

/** Window-owned, opt-in project reads. No executor, timer, network or model object crosses this boundary. */
public final class SignalProjectSession implements AutoCloseable {
    public enum Phase { IDLE, READING, READY, FAILED, CLOSED }
    public record State(Phase phase, SignalTopology topology, String errorCode) { }
    private final AddonHost host;
    private final Consumer<State> changed;
    private ProjectReadView view;
    private AutoCloseable subscription;
    private State state = new State(Phase.IDLE, null, null);
    private Snapshot observed;
    private long changeToken;
    private boolean reading, wanted, queued;
    private volatile boolean closed;
    public SignalProjectSession(AddonHost host, Consumer<State> changed) {
        this.host = Objects.requireNonNull(host); this.changed = Objects.requireNonNull(changed);
    }
    public State state() { requireEdt(); return state; }
    /** Called only by an explicit first-open/refresh action or a project invalidation after that. */
    public void refresh() {
        requireEdt(); if (closed) return;
        changeToken++; wanted = true; emit(new State(Phase.READING, null, null)); schedule();
    }
    private void schedule() {
        if (closed || reading || queued || !wanted) return;
        queued = true; SwingUtilities.invokeLater(this::begin);
    }
    private void begin() {
        queued = false; if (closed || reading || !wanted) return;
        reading = true; wanted = false; long token = changeToken;
        try {
            if (view == null) {
                view = host.projectReadView().orElseThrow(() -> new AddonException("project_unavailable", "Project unavailable"));
                ProjectReadView watched = view;
                try { subscription = view.subscribeInvalidations(event -> onEdt(() -> {
                    if (closed || watched != view) return;
                    if (observed != null && observed.context().equals(event.context()) && observed.revision() == event.revision()) return;
                    refresh();
                })); }
                catch (RuntimeException failure) { release(); throw failure; }
            }
            view.readSnapshot(null).whenComplete((snapshot, failure) -> onEdt(() -> {
                if (closed) return;
                if (token != changeToken || failure != null) { finish(token, null, failure); return; }
                try {
                    observed = Objects.requireNonNull(snapshot);
                    view.readSignalTopology(snapshot.context(), snapshot.revision()).whenComplete((topology, error) -> onEdt(() -> {
                        if (closed) return;
                        Throwable problem = error;
                        if (problem == null && (topology == null || !topology.context().equals(snapshot.context())
                                || topology.revision() != snapshot.revision() || !topology.project().equals(snapshot.project())))
                            problem = new AddonException("project_read_failed", "Project snapshot mismatch");
                        finish(token, topology, problem);
                    }));
                } catch (RuntimeException error) { finish(token, null, error); }
            }));
        } catch (RuntimeException failure) { finish(token, null, failure); }
    }
    private void finish(long token, SignalTopology topology, Throwable failure) {
        if (closed) return;
        reading = false;
        if (token == changeToken) emit(failure == null ? new State(Phase.READY, topology, null) : new State(Phase.FAILED, null, errorCode(failure)));
        schedule();
    }
    private static String errorCode(Throwable failure) {
        while (failure instanceof CompletionException && failure.getCause() != null) failure = failure.getCause();
        Set<String> allowed = Set.of("project_unavailable", "context_changed", "revision_changed", "signal_topology_unavailable",
                "signal_topology_limit", "host_closed", "module_disabled", "resource_limit", "invalid_context");
        return failure instanceof AddonException known && allowed.contains(known.code()) ? known.code() : "project_read_failed";
    }
    private void emit(State next) {
        if (state.equals(next)) return;
        state = next;
        try { changed.accept(next); } catch (RuntimeException ignored) {
            java.util.logging.Logger.getLogger(SignalProjectSession.class.getName()).warning("Signal project view callback failed");
        }
    }
    private void release() {
        AutoCloseable oldSubscription = subscription; ProjectReadView oldView = view;
        subscription = null; view = null; observed = null;
        for (AutoCloseable resource : new AutoCloseable[]{oldSubscription, oldView}) if (resource != null) try { resource.close(); }
        catch (Exception ignored) { java.util.logging.Logger.getLogger(SignalProjectSession.class.getName()).warning("Signal project view cleanup failed"); }
    }
    private static void requireEdt() { if (!SwingUtilities.isEventDispatchThread()) throw new IllegalStateException("Swing EDT required"); }
    private static void onEdt(Runnable action) { if (SwingUtilities.isEventDispatchThread()) action.run(); else SwingUtilities.invokeLater(action); }
    public void close() {
        closed = true;
        onEdt(() -> { release(); wanted = false; reading = false; state = new State(Phase.CLOSED, null, null); });
    }
}
