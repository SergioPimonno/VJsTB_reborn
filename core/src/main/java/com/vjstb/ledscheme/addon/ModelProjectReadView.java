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
    private final Object previewLock = new Object();
    private final AtomicBoolean previewBusy = new AtomicBoolean();
    private final Set<CompletableFuture<NetworkPreview>> previews = ConcurrentHashMap.newKeySet();
    private ThreadPoolExecutor previewWorker;
    private final ProjectPreviewRenderer testRenderer;
    private final ModelProjectImages images;

    private final class Subscription implements AutoCloseable {
        final Consumer<Invalidation> callback;
        final AtomicBoolean cancelled = new AtomicBoolean();
        Subscription(Consumer<Invalidation> callback) { this.callback = callback; }
        public void close() { cancelled.set(true); subscriptions.remove(this); }
    }
    ModelProjectReadView(AppModel model) { this(model, null, null); }
    ModelProjectReadView(AppModel model, ProjectPreviewRenderer testRenderer) {
        this(model, testRenderer, null);
    }
    ModelProjectReadView(AppModel model, ProjectPreviewRenderer testRenderer, ProjectImageRenderer imageRenderer) {
        this.model = new WeakReference<>(Objects.requireNonNull(model)); this.testRenderer = testRenderer;
        images = new ModelProjectImages(new ModelProjectImages.Owner() {
            public ModelProjectImages.Capture capture(Context expected, long expectedRevision) {
                check(expected, expectedRevision); var app = liveModel(); var scene = app.getCurrentScene();
                if (app.getCurrentProject() == null || scene == null) throw new AddonException("project_required", "Choose a project and scene");
                long entries = 2L * scene.getScreens().size() + scene.getProjectionSurfaces().size() + 4L * scene.getCanvases().size();
                if (entries > 4096) throw new AddonException("image_catalog_limit", "Too many project image sources");
                return new ModelProjectImages.Capture(project, app.snapshotForScene(scene));
            }
            public void check(Context expected, long expectedRevision) {
                var app = attach(); ModelProjectReadView.this.capture(app);
                if (!expected.equals(context())) throw new AddonException("context_changed", "Project or scene changed");
                if (expectedRevision != revision) throw new AddonException("revision_changed", "Project changed");
            }
        }, imageRenderer);
    }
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
    public CompletionStage<ProjectDiagrams.Catalog> readDiagramCatalog(Context expected,long expectedRevision) {
        return images.diagrams(expected,expectedRevision);
    }
    public CompletionStage<ProjectDiagrams.Preview> renderDiagram(Context expected,long expectedRevision,ProjectDiagrams.Key key,int maxWidth,int maxHeight) {
        return images.diagram(expected,expectedRevision,key,maxWidth,maxHeight);
    }
    public CompletionStage<SignalTopology> readSignalTopology(Context expected, long expectedRevision) {
        var result = new CompletableFuture<SignalTopology>();
        if (expected == null || expectedRevision < 1)
            return CompletableFuture.failedFuture(new AddonException("invalid_context", "Read a project snapshot first"));
        onEdt(() -> {
            try {
                var app = attach(); capture(app); Context actual = context();
                if (!expected.equals(actual)) throw new AddonException("context_changed", "Project or scene changed");
                if (expectedRevision != revision) throw new AddonException("revision_changed", "Project changed");
                var topology = ModelSignalTopology.read(actual, revision, project, app.getCurrentScene());
                if (closed.get()) throw new AddonException("host_closed", "Project view is closed");
                result.complete(topology);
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
    public CompletionStage<ProjectImages.Catalog> readImageCatalog(Context expected, long expectedRevision) { return images.catalog(expected, expectedRevision); }
    public CompletionStage<ProjectImages.Catalog> readWiringImageCatalog(Context expected, long expectedRevision) { return images.wiringCatalog(expected, expectedRevision); }
    public CompletionStage<ProjectImages.Preview> renderImage(Context expected, long expectedRevision, ProjectImages.Key key, int maxWidth, int maxHeight) {
        return images.preview(expected, expectedRevision, key, maxWidth, maxHeight);
    }
    public CompletionStage<ProjectImages.Export> exportImage(Context expected, long expectedRevision, ProjectImages.Key key,
            java.nio.file.Path target, boolean allowCrop, java.util.function.BooleanSupplier cancelled) {
        return images.export(expected, expectedRevision, key, target, allowCrop, cancelled);
    }
    public CompletionStage<NetworkPreview> renderNetwork(Context expected, int maxWidth, int maxHeight) {
        if (expected == null || maxWidth < 32 || maxHeight < 32 || maxWidth > 2048 || maxHeight > 2048)
            return CompletableFuture.failedFuture(new AddonException("invalid_preview", "Некорректный размер сетевого вида"));
        if (!previewBusy.compareAndSet(false, true))
            return CompletableFuture.failedFuture(new AddonException("preview_busy", "Сетевой вид уже обновляется"));
        var result = new CompletableFuture<NetworkPreview>(); previews.add(result);
        result.whenComplete((value, failure) -> { previews.remove(result); previewBusy.set(false); });
        onEdt(() -> {
            try {
                var app = attach(); capture(app); Context requested = context(); long requestedRevision = revision;
                if (!expected.equals(requested)) throw new AddonException("context_changed", "Проект или сцена изменились");
                if (app.getCurrentProject() == null || app.getCurrentScene() == null)
                    throw new AddonException("project_required", "Выберите проект и сцену");
                var snapshot = app.snapshotForScene(app.getCurrentScene());
                synchronized (previewLock) {
                    liveModel();
                    if (previewWorker == null) {
                        previewWorker = new ThreadPoolExecutor(1, 1, 1, TimeUnit.SECONDS, new ArrayBlockingQueue<>(1), work -> {
                            var thread = new Thread(work, "AVE-ProjectPreview"); thread.setDaemon(true); return thread;
                        });
                        previewWorker.allowCoreThreadTimeOut(true);
                    }
                    previewWorker.execute(() -> {
                        try {
                            if (closed.get()) throw new AddonException("host_closed", "Project view is closed");
                            var renderer = testRenderer != null ? testRenderer : ServiceLoader.load(ProjectPreviewRenderer.class,
                                    ProjectReadView.class.getClassLoader()).findFirst().orElseThrow(() -> new AddonException("preview_unavailable", "Сетевой вид недоступен"));
                            var rendered = renderer.network(snapshot, maxWidth, maxHeight);
                            if (rendered == null || rendered.getWidth() > maxWidth || rendered.getHeight() > maxHeight)
                                throw new AddonException("invalid_preview", "Некорректный размер сетевого вида");
                            var bytes = new java.io.ByteArrayOutputStream(); javax.imageio.ImageIO.write(rendered, "png", bytes);
                            var preview = new NetworkPreview(requested, requestedRevision, rendered.getWidth(), rendered.getHeight(), bytes.toByteArray());
                            onEdt(() -> {
                                try {
                                    var current = liveModel(); capture(current);
                                    if (!requested.equals(context())) throw new AddonException("context_changed", "Проект или сцена изменились");
                                    if (requestedRevision != revision) throw new AddonException("preview_changed", "Сетевой план изменился");
                                    result.complete(preview);
                                } catch (RuntimeException failure) { result.completeExceptionally(failure); }
                            });
                        } catch (Exception failure) { result.completeExceptionally(closed.get()
                                ? new AddonException("host_closed", "Project view is closed") : failure); }
                    });
                }
            } catch (RuntimeException failure) { result.completeExceptionally(failure); }
        });
        return result.minimalCompletionStage();
    }
    public void close() {
        if (!closed.compareAndSet(false, true)) return;
        images.close();
        synchronized (previewLock) { if (previewWorker != null) previewWorker.shutdownNow(); }
        for (var preview : previews) preview.completeExceptionally(new AddonException("host_closed", "Project view is closed"));
        for (var subscription : subscriptions) subscription.close();
        onEdt(() -> { var app = model.get(); if (attached && app != null) app.removeListener(listener); attached = false; });
    }
}
