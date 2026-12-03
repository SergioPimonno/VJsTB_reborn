package com.vjstb.ledscheme.addon;

import com.vjstb.ledscheme.model.SchemaMode;
import com.vjstb.ledscheme.service.AppModel;
import com.vjstb.ledscheme.store.WorkspaceStore;
import java.nio.file.Path;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.*;
import javax.swing.SwingUtilities;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import static org.junit.jupiter.api.Assertions.*;

/** Async project context prevents stale scene work, never exposes AppModel,
 * and removes listeners on close even when work is queued behind a busy EDT. */
class ProjectReadViewTest {
    @TempDir Path temp;
    AppModel model() throws Exception {
        var app = new AppModel(new WorkspaceStore(temp.resolve(UUID.randomUUID() + ".json").toFile()));
        edt(() -> { app.selectProject(app.addProject("Project")); app.selectScene(app.addScene("A"));
            app.addSchemaSheet(SchemaMode.SIGNAL, "Signal"); });
        return app;
    }
    static void edt(Runnable action) throws Exception { var task = new FutureTask<Void>(action, null); SwingUtilities.invokeAndWait(task); task.get(); }
    static ProjectReadView.Snapshot read(ProjectReadView view, ProjectReadView.Context expected) throws Exception {
        return view.readSnapshot(expected).toCompletableFuture().get(3, TimeUnit.SECONDS);
    }
    static int listeners(AppModel app) throws Exception {
        var field = AppModel.class.getDeclaredField("listeners"); field.setAccessible(true);
        var count = new AtomicInteger(); edt(() -> count.set(((Collection<?>) readField(field, app)).size())); return count.get();
    }
    static Object readField(java.lang.reflect.Field field, Object value) {
        try { return field.get(value); } catch (Exception e) { throw new RuntimeException(e); }
    }
    static void fails(String code, CompletionStage<?> future) {
        var failure = assertThrows(ExecutionException.class, () -> future.toCompletableFuture().get(3, TimeUnit.SECONDS));
        assertInstanceOf(AddonException.class, failure.getCause()); assertEquals(code, ((AddonException) failure.getCause()).code());
    }
    @Test void networkPreviewUsesIsolatedModelOffEdtAndCopiesPngBytes() throws Exception {
        var app = model(); var onEdt = new AtomicBoolean(true); var seen = new AtomicReference<AppModel>();
        try (var view = new ModelProjectReadView(app, (copy, w, h) -> {
            onEdt.set(SwingUtilities.isEventDispatchThread()); seen.set(copy);
            copy.getCurrentScene().setName("Changed only in copy");
            return new java.awt.image.BufferedImage(w, h, java.awt.image.BufferedImage.TYPE_INT_RGB);
        })) {
            var before = read(view, null); var result = view.renderNetwork(before.context(), 160, 90).toCompletableFuture().get(3, TimeUnit.SECONDS);
            assertFalse(onEdt.get()); assertNotSame(app, seen.get()); assertEquals(before, read(view, before.context()));
            assertEquals(160, result.width()); assertEquals(90, result.height());
            byte[] png = result.png(); assertEquals((byte) 0x89, png[0]); png[0] = 0;
            assertEquals((byte) 0x89, result.png()[0]); assertEquals("A", app.getCurrentScene().getName());
        }
    }
    @Test void previewRejectsConcurrentWorkAndStaleSceneReturn() throws Exception {
        var app = model(); var started = new CountDownLatch(1); var release = new CountDownLatch(1);
        try (var view = new ModelProjectReadView(app, (copy, w, h) -> {
            started.countDown(); try { release.await(); } catch (InterruptedException ignored) { }
            return new java.awt.image.BufferedImage(w, h, java.awt.image.BufferedImage.TYPE_INT_RGB);
        })) {
            var before = read(view, null); var pending = view.renderNetwork(before.context(), 160, 90);
            assertTrue(started.await(2, TimeUnit.SECONDS)); fails("preview_busy", view.renderNetwork(before.context(), 160, 90));
            var scene = app.getCurrentScene(); edt(() -> { app.selectScene(app.addScene("B")); app.selectScene(scene); });
            release.countDown(); fails("context_changed", pending);
        } finally { release.countDown(); }
    }
    @Test void closingViewRevokesUnfinishedPreview() throws Exception {
        var app = model(); var started = new CountDownLatch(1); var release = new CountDownLatch(1);
        var view = new ModelProjectReadView(app, (copy, w, h) -> {
            started.countDown(); try { release.await(); } catch (InterruptedException ignored) { }
            return new java.awt.image.BufferedImage(w, h, java.awt.image.BufferedImage.TYPE_INT_RGB);
        });
        try {
            var before = read(view, null); var pending = view.renderNetwork(before.context(), 160, 90);
            assertTrue(started.await(2, TimeUnit.SECONDS)); view.close(); fails("host_closed", pending);
            release.countDown(); fails("host_closed", view.renderNetwork(before.context(), 160, 90));
        } finally { release.countDown(); view.close(); }
    }
    @Test void invalidPreviewBoundsAndChangedRevisionAreRejected() throws Exception {
        var app = model(); var started = new CountDownLatch(1); var release = new CountDownLatch(1);
        try (var view = new ModelProjectReadView(app, (copy, w, h) -> {
            started.countDown(); try { release.await(); } catch (InterruptedException ignored) { }
            return new java.awt.image.BufferedImage(w, h, java.awt.image.BufferedImage.TYPE_INT_RGB);
        })) {
            var before = read(view, null); fails("invalid_preview", view.renderNetwork(before.context(), 8192, 8192));
            var pending = view.renderNetwork(before.context(), 160, 90); assertTrue(started.await(2, TimeUnit.SECONDS));
            edt(() -> app.addSchemaSheet(SchemaMode.SIGNAL, "Added while rendering")); release.countDown(); fails("preview_changed", pending);
        } finally { release.countDown(); }
    }
    @Test void viewIsLazySnapshotIsImmutableAndRepeatedReadsDoNotMutateModel() throws Exception {
        var app = model(); int before = listeners(app);
        try (var view = new ModelAddonHost(app, temp).projectReadView().orElseThrow()) {
            assertEquals(before, listeners(app)); var snapshot = read(view, null);
            assertEquals(before + 1, listeners(app)); assertEquals("Project", snapshot.project().projectName());
            assertEquals("A", snapshot.project().sceneName()); assertTrue(snapshot.sheets().stream().anyMatch(s -> s.name().equals("Signal")));
            assertThrows(UnsupportedOperationException.class, () -> snapshot.sheets().clear());
            for (int i = 0; i < 50; i++) assertEquals(snapshot, read(view, snapshot.context()));
        }
        assertEquals(before, listeners(app));
    }
    @Test void readDoesNotLazilyMigrateMissingSheets() throws Exception {
        var app = model(); edt(() -> app.getCurrentScene().getSchemaSheets().clear());
        try (var view = new ModelProjectReadView(app)) {
            assertTrue(read(view, null).sheets().isEmpty());
            edt(() -> assertTrue(app.getCurrentScene().getSchemaSheets().isEmpty()));
        }
    }
    @Test void sceneSwitchAndReturnRejectOldGenerationEvenWhenIdsMatchAgain() throws Exception {
        var app = model();
        try (var view = new ModelProjectReadView(app)) {
            var original = read(view, null); var scene = app.getCurrentScene();
            edt(() -> { app.selectScene(app.addScene("B")); app.selectScene(scene); });
            fails("context_changed", view.readSnapshot(original.context()));
            var returned = read(view, null);
            assertEquals(original.project().sceneId(), returned.project().sceneId());
            assertTrue(returned.context().generation() > original.context().generation());
            assertEquals(original.context().hostSessionId(), returned.context().hostSessionId());
        }
    }
    @Test void copiedSceneIdInAnotherProjectIsDifferentContext() throws Exception {
        var app = model();
        try (var view = new ModelProjectReadView(app)) {
            var original = read(view, null);
            edt(() -> { app.selectProject(app.addProject("Copy")); var scene = app.addScene("Copy scene");
                scene.setId(original.project().sceneId()); app.selectScene(scene); });
            fails("context_changed", view.readSnapshot(original.context()));
            assertNotEquals(original.project().projectId(), read(view, null).project().projectId());
        }
    }
    @Test void ordinaryModelEditsInvalidateWithoutChangingContextAndAreCoalesced() throws Exception {
        var app = model(); var notifications = new CopyOnWriteArrayList<ProjectReadView.Invalidation>();
        try (var view = new ModelProjectReadView(app); var subscription = view.subscribeInvalidations(notifications::add)) {
            var first = read(view, null); edt(() -> { }); notifications.clear();
            edt(() -> { for (int i = 0; i < 8; i++) app.addSchemaSheet(SchemaMode.SIGNAL, "Added " + i); });
            edt(() -> { });
            var next = read(view, first.context()); assertEquals(first.context(), next.context());
            assertTrue(next.revision() > first.revision()); assertEquals(1, notifications.size());
            assertEquals(next.revision(), notifications.getFirst().revision());
        }
    }
    @Test void closeCancelsQueuedReadAndQueuedSubscriptionsWithoutWaitingForEdt() throws Exception {
        var app = model(); int before = listeners(app); var view = new ModelProjectReadView(app);
        CountDownLatch entered = new CountDownLatch(1), release = new CountDownLatch(1);
        SwingUtilities.invokeLater(() -> { entered.countDown(); try { release.await(); } catch (InterruptedException e) { Thread.currentThread().interrupt(); } });
        assertTrue(entered.await(2, TimeUnit.SECONDS));
        var callbacks = new AtomicInteger(); CompletionStage<?> pending;
        try {
            pending = view.readSnapshot(null); assertFalse(pending.toCompletableFuture().isDone());
            view.subscribeInvalidations(v -> callbacks.incrementAndGet()); view.close();
        } finally { release.countDown(); }
        fails("host_closed", pending); edt(() -> { });
        assertEquals(before, listeners(app)); assertEquals(0, callbacks.get());
    }
    @Test void releasedSubscriptionAndClosedViewReceiveNoLateCallbacks() throws Exception {
        var app = model(); var view = new ModelProjectReadView(app); var count = new AtomicInteger();
        var subscription = view.subscribeInvalidations(v -> count.incrementAndGet()); read(view, null); edt(() -> { });
        int before = count.get();
        edt(() -> { app.addSchemaSheet(SchemaMode.SIGNAL, "pending");
            try { subscription.close(); } catch (Exception e) { throw new RuntimeException(e); } view.close(); });
        edt(() -> { }); assertEquals(before, count.get()); fails("host_closed", view.readSnapshot(null));
    }
    @Test void reopenedViewHasNewEpochAndOldHostsReturnUnsupported() throws Exception {
        var app = model(); ProjectReadView.Context old;
        try (var view = new ModelProjectReadView(app)) { old = read(view, null).context(); }
        try (var view = new ModelProjectReadView(app)) { fails("context_changed", view.readSnapshot(old)); }
        AddonHost oldHost = new AddonHost() {
            public Path dataDirectory() { return temp; }
            public ProjectContext currentProject() { return new ProjectContext(null,null,null,null); }
            public List<DemandSource> demandSources() { return List.of(); }
            public DemandSnapshot readDemand(String id) { throw new UnsupportedOperationException(); }
        };
        assertTrue(oldHost.projectReadView().isEmpty());
    }
    @Test void scopedHostRevokesForgottenViewsAndKeepsOtherOwnersAlive() throws Exception {
        var app = model(); int before = listeners(app); var delegate = new ModelAddonHost(app, temp);
        try (var one = new ScopedAddonHost(delegate); var two = new ScopedAddonHost(delegate)) {
            var a = one.projectReadView().orElseThrow(); var b = two.projectReadView().orElseThrow();
            read(a, null); read(b, null); assertEquals(before + 2, listeners(app));
            one.close(); fails("module_disabled", a.readSnapshot(null)); assertEquals(before + 1, listeners(app));
            assertNotNull(read(b, null)); assertThrows(AddonException.class, one::projectReadView);
            b.close(); b.close(); assertEquals(before, listeners(app));
        }
    }
}
