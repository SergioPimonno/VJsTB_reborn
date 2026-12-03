package com.vjstb.ledscheme.addon;

import com.vjstb.ledscheme.model.SchemaMode;
import com.vjstb.ledscheme.service.AppModel;
import java.lang.ref.WeakReference;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;
import javax.swing.SwingUtilities;

/** Allocates no model listener until first read/subscription. Model reads and
 * listener ownership stay on EDT; close revokes queued deliveries immediately. */
final class ModelProjectReadView implements ProjectReadView {
    private final WeakReference<AppModel> model;
    private final String epoch = UUID.randomUUID().toString();
    private final AtomicBoolean closed = new AtomicBoolean();
    private final List<Subscription> subscriptions = new CopyOnWriteArrayList<>();
    private final AppModel.Listener listener = () -> onEdt(this::invalidated);
    private AddonHost.ProjectContext project;
    private long generation = 1, revision;
    private boolean attached, notificationPending;

    private final class Subscription implements AutoCloseable {
        final Consumer<Invalidation> callback;
        final AtomicBoolean cancelled = new AtomicBoolean();
        Subscription(Consumer<Invalidation> callback) { this.callback = callback; }
        public void close() { cancelled.set(true); subscriptions.remove(this); }
    }
    ModelProjectReadView(AppModel model) { this.model = new WeakReference<>(Objects.requireNonNull(model)); }
    private static void onEdt(Runnable work) {
        if (SwingUtilities.isEventDispatchThread()) work.run(); else SwingUtilities.invokeLater(work);
    }
    private AppModel liveModel() {
        var app = model.get();
        if (closed.get() || app == null) throw new AddonException("host_closed", "Project view is closed");
        return app;
    }
    private AppModel attach() {
        var app = liveModel();
        if (!attached) { app.addListener(listener); attached = true; revision++; capture(app); }
        return app;
    }
    private void capture(AppModel app) {
        var p = app.getCurrentProject(); var s = app.getCurrentScene();
        var next = new AddonHost.ProjectContext(p == null ? null : p.getId(), p == null ? null : p.getName(),
                s == null ? null : s.getId(), s == null ? null : s.getName());
        if (project != null && (!Objects.equals(project.projectId(), next.projectId())
                || !Objects.equals(project.sceneId(), next.sceneId()))) { generation++; revision++; }
        project = next;
    }
    private Context context() { return new Context(epoch, generation); }
    private void invalidated() {
        if (closed.get()) return;
        var app = model.get(); if (app == null) { close(); return; }
        capture(app); revision++;
        queueNotification();
    }
    private void queueNotification() {
        if (notificationPending) return;
        notificationPending = true;
        SwingUtilities.invokeLater(() -> {
            notificationPending = false;
            if (closed.get()) return;
            var value = new Invalidation(context(), revision);
            for (var subscription : subscriptions) {
                if (closed.get()) break;
                if (!subscription.cancelled.get()) try { subscription.callback.accept(value); }
                catch (RuntimeException ignored) { }
            }
        });
    }
    public CompletionStage<Snapshot> readSnapshot(Context expected) {
        var result = new CompletableFuture<Snapshot>();
        onEdt(() -> {
            try {
                var app = attach(); capture(app); var actual = context();
                if (expected != null && !expected.equals(actual))
                    throw new AddonException("context_changed", "Project or scene changed");
                var sheets = new ArrayList<Sheet>();
                var scene = app.getCurrentScene();
                if (app.getCurrentProject() != null && scene != null)
                    for (SchemaMode mode : List.of(SchemaMode.POWER, SchemaMode.SIGNAL))
                        // AppModel.schemaSheets lazily migrates old scenes. A read
                        // capability must not create sheets or rewrite node bindings.
                        for (var sheet : com.vjstb.ledscheme.service.SchemaSheetMigration.sheetsOf(scene, mode))
                            sheets.add(new Sheet(sheet.getId(), sheet.getName(), mode.name()));
                if (closed.get()) throw new AddonException("host_closed", "Project view is closed");
                result.complete(new Snapshot(actual, revision, project, sheets, ModelDeviceReferences.read(app, scene)));
            } catch (RuntimeException failure) { result.completeExceptionally(failure); }
        });
        return result;
    }
    public AutoCloseable subscribeInvalidations(Consumer<Invalidation> callback) {
        Objects.requireNonNull(callback); liveModel();
        var subscription = new Subscription(callback); subscriptions.add(subscription);
        if (closed.get()) subscription.close();
        onEdt(() -> {
            if (closed.get() || subscription.cancelled.get()) { subscription.close(); return; }
            try { attach(); queueNotification(); }
            catch (RuntimeException failure) { subscription.close(); }
        });
        return subscription;
    }
    public void close() {
        if (!closed.compareAndSet(false, true)) return;
        for (var subscription : subscriptions) subscription.close();
        onEdt(() -> { var app = model.get(); if (attached && app != null) app.removeListener(listener); attached = false; });
    }
}
