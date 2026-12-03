package com.vjstb.ledscheme.signalui;

import com.vjstb.ledscheme.addon.*;
import com.vjstb.ledscheme.addon.ProjectReadView.*;
import java.nio.file.Path;
import java.util.*;
import java.util.concurrent.*;
import java.util.function.Consumer;
import javax.swing.SwingUtilities;
import org.junit.jupiter.api.*;
import static org.junit.jupiter.api.Assertions.*;
import static com.vjstb.ledscheme.signalui.SignalProjectSession.Phase.*;

/** Slow host reads must not restore stale scene data after invalidation, retry, or window close. */
class SignalProjectSessionTest {
    final List<SignalProjectSession> sessions = new ArrayList<>();
    static <T> T edt(Callable<T> code) throws Exception { var task = new FutureTask<T>(code); SwingUtilities.invokeAndWait(task); return task.get(); }
    static void drain() throws Exception { edt(() -> null); edt(() -> null); }
    @AfterEach void close() throws Exception { edt(() -> { sessions.forEach(SignalProjectSession::close); return null; }); }
    static Snapshot snapshot(long generation, long revision) { return new Snapshot(new Context("fixture", generation), revision,
            new AddonHost.ProjectContext("p", "P", "scene" + generation, "Scene"), List.of()); }
    static SignalTopology topology(Snapshot s) { return new SignalTopology(s.context(), s.revision(), s.project(), s.sheets(), List.of(), List.of()); }
    static final class View implements ProjectReadView {
        final List<CompletableFuture<Snapshot>> reads = new ArrayList<>();
        final List<CompletableFuture<SignalTopology>> topologies = new ArrayList<>();
        final List<Context> contexts = new ArrayList<>(); final List<Long> revisions = new ArrayList<>();
        Consumer<Invalidation> callback; int closes, unsubscribes; boolean subscribeFails, unsubscribeFails;
        public CompletionStage<Snapshot> readSnapshot(Context expected) { var f = new CompletableFuture<Snapshot>(); reads.add(f); return f; }
        public CompletionStage<SignalTopology> readSignalTopology(Context context, long revision) {
            contexts.add(context); revisions.add(revision); var f = new CompletableFuture<SignalTopology>(); topologies.add(f); return f;
        }
        public AutoCloseable subscribeInvalidations(Consumer<Invalidation> callback) {
            if (subscribeFails) throw new IllegalStateException("private secret");
            this.callback = callback; return () -> { unsubscribes++; if (unsubscribeFails) throw new IllegalStateException("private secret"); };
        }
        public void close() { closes++; }
    }
    static final class Host implements AddonHost {
        final View view; int opens;
        Host(View view) { this.view = view; }
        public Optional<ProjectReadView> projectReadView() { opens++; return Optional.ofNullable(view); }
        public Path dataDirectory() { throw new AssertionError("No files needed"); }
        public ProjectContext currentProject() { throw new AssertionError("Use async view"); }
        public List<DemandSource> demandSources() { throw new AssertionError(); }
        public DemandSnapshot readDemand(String id) { throw new AssertionError(); }
    }
    SignalProjectSession session(Host host, List<SignalProjectSession.State> states) {
        var s = new SignalProjectSession(host, state -> { assertTrue(SwingUtilities.isEventDispatchThread()); states.add(state); }); sessions.add(s); return s;
    }
    static void ready(View v, int index, Snapshot s) throws Exception {
        edt(() -> { v.reads.get(index).complete(s); return null; });
        edt(() -> { v.topologies.get(index).complete(topology(s)); return null; }); drain();
    }
    @Test void constructionIsIdleAndRefreshUsesExactAsyncSnapshotMarks() throws Exception {
        var v = new View(); var h = new Host(v); var states = new ArrayList<SignalProjectSession.State>(); var s = session(h, states);
        assertEquals(0, h.opens); assertTrue(states.isEmpty());
        edt(() -> { s.refresh(); return null; }); drain(); assertEquals(1, h.opens); assertEquals(1, v.reads.size());
        var snap = snapshot(1, 7); ready(v, 0, snap);
        assertEquals(List.of(snap.context()), v.contexts); assertEquals(List.of(7L), v.revisions);
        assertEquals(READY, edt(s::state).phase()); assertEquals(topology(snap), edt(s::state).topology());
    }
    @Test void refreshAndInvalidationBurstsCoalesceWithoutParallelReads() throws Exception {
        var v = new View(); var s = session(new Host(v), new ArrayList<>());
        edt(() -> { for (int i = 0; i < 100; i++) s.refresh(); return null; }); drain(); assertEquals(1, v.reads.size());
        edt(() -> { v.reads.getFirst().complete(snapshot(1, 1)); return null; });
        edt(() -> { for (int i = 0; i < 100; i++) v.callback.accept(new Invalidation(snapshot(1, 2).context(), 2)); return null; });
        assertEquals(1, v.reads.size());
        edt(() -> { v.topologies.getFirst().complete(topology(snapshot(1, 1))); return null; }); drain();
        assertEquals(2, v.reads.size()); ready(v, 1, snapshot(1, 2)); assertEquals(2, edt(s::state).topology().revision());
    }
    @Test void sceneChangeDiscardsLateOldTopologyAndClearsReadyStateImmediately() throws Exception {
        var v = new View(); var states = new ArrayList<SignalProjectSession.State>(); var s = session(new Host(v), states);
        edt(() -> { s.refresh(); return null; }); drain(); ready(v, 0, snapshot(1, 1));
        edt(() -> { v.callback.accept(new Invalidation(snapshot(2, 2).context(), 2));
            assertEquals(READING, s.state().phase()); assertNull(s.state().topology()); return null; }); drain();
        edt(() -> { v.reads.get(1).complete(snapshot(2, 2)); v.callback.accept(new Invalidation(snapshot(3, 3).context(), 3));
            v.topologies.get(1).complete(topology(snapshot(2, 2))); return null; }); drain();
        ready(v, 2, snapshot(3, 3)); assertEquals(3, edt(s::state).topology().context().generation());
        assertTrue(states.stream().filter(x -> x.phase() == READY).noneMatch(x -> x.topology().context().generation() == 2));
    }
    @Test void obsoleteSnapshotDoesNotStartTopologyRead() throws Exception {
        var v = new View(); var s = session(new Host(v), new ArrayList<>());
        edt(() -> { s.refresh(); return null; }); drain();
        edt(() -> { v.callback.accept(new Invalidation(snapshot(2, 2).context(), 2)); v.reads.getFirst().complete(snapshot(1, 1)); return null; }); drain();
        assertTrue(v.topologies.isEmpty()); assertEquals(2, v.reads.size()); assertEquals(READING, edt(s::state).phase());
    }
    @Test void closingRevokesResourcesAndIgnoresQueuedCompletionAndInvalidation() throws Exception {
        var v = new View(); var h = new Host(v); var states = new ArrayList<SignalProjectSession.State>(); var s = session(h, states);
        edt(() -> { s.refresh(); return null; }); drain();
        edt(() -> { v.reads.getFirst().complete(snapshot(1, 1)); return null; });
        s.close(); drain(); int delivered = states.size();
        v.topologies.getFirst().complete(topology(snapshot(1, 1))); v.callback.accept(new Invalidation(snapshot(2, 2).context(), 2)); drain();
        edt(() -> { s.refresh(); s.close(); return null; });
        assertEquals(CLOSED, edt(s::state).phase()); assertEquals(delivered, states.size());
        assertEquals(1, v.closes); assertEquals(1, v.unsubscribes); assertEquals(1, h.opens);
    }
    @Test void closeBeforeQueuedFirstReadDoesNotAcquireAnything() throws Exception {
        var h = new Host(new View()); var s = session(h, new ArrayList<>());
        edt(() -> { s.refresh(); s.close(); return null; }); drain(); assertEquals(0, h.opens);
    }
    @Test void mismatchedHostResultFailsAndExplicitRefreshCanRecover() throws Exception {
        var v = new View(); var s = session(new Host(v), new ArrayList<>());
        edt(() -> { s.refresh(); return null; }); drain();
        edt(() -> { v.reads.getFirst().complete(snapshot(1, 1)); v.topologies.getFirst().complete(topology(snapshot(2, 2))); return null; });
        assertEquals(FAILED, edt(s::state).phase()); assertEquals("project_read_failed", edt(s::state).errorCode());
        edt(() -> { s.refresh(); return null; }); drain(); ready(v, 1, snapshot(2, 2)); assertEquals(READY, edt(s::state).phase());
    }
    @Test void unavailableAndProviderErrorsAreSanitizedWithoutAutomaticRetry() throws Exception {
        var h = new Host(null); var s = session(h, new ArrayList<>());
        edt(() -> { s.refresh(); return null; }); drain(); assertEquals("project_unavailable", edt(s::state).errorCode()); assertEquals(1, h.opens);
        var v = new View(); var other = session(new Host(v), new ArrayList<>());
        edt(() -> { other.refresh(); return null; }); drain();
        v.reads.getFirst().completeExceptionally(new IllegalStateException("credential=private")); drain();
        assertEquals("project_read_failed", edt(other::state).errorCode()); assertEquals(1, v.reads.size());
    }
    @Test void duplicateCurrentInvalidationDoesNotCauseAnotherRead() throws Exception {
        var v = new View(); var s = session(new Host(v), new ArrayList<>());
        edt(() -> { s.refresh(); return null; }); drain(); ready(v, 0, snapshot(1, 1));
        v.callback.accept(new Invalidation(snapshot(1, 1).context(), 1)); drain(); assertEquals(1, v.reads.size());
    }
    @Test void failedSubscriptionReleasesViewAndFailedUnsubscribeStillClosesIt() throws Exception {
        var broken = new View(); broken.subscribeFails = true; var s = session(new Host(broken), new ArrayList<>());
        edt(() -> { s.refresh(); return null; }); drain(); assertEquals(1, broken.closes); assertEquals(FAILED, edt(s::state).phase());
        var v = new View(); v.unsubscribeFails = true; var other = session(new Host(v), new ArrayList<>());
        edt(() -> { other.refresh(); return null; }); drain(); edt(() -> { other.close(); return null; });
        assertEquals(1, v.unsubscribes); assertEquals(1, v.closes);
    }
}
