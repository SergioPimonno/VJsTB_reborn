package com.vjstb.ledscheme.addon;

import com.vjstb.ledscheme.service.AppModel;
import java.io.ByteArrayOutputStream;
import java.io.InterruptedIOException;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.BooleanSupplier;
import javax.imageio.ImageIO;
import javax.swing.SwingUtilities;

/** One opt-in image operation per view. Model capture is on EDT; rendering/files stay off it. */
final class ModelProjectImages implements AutoCloseable {
    record Capture(AddonHost.ProjectContext project, AppModel snapshot) { }
    interface Owner {
        Capture capture(ProjectReadView.Context expected, long revision);
        void check(ProjectReadView.Context expected, long revision);
    }
    @FunctionalInterface private interface Work<T> { T run(Capture capture, ProjectImageRenderer renderer) throws Exception; }
    private final Owner owner;
    private final ProjectImageRenderer testRenderer;
    private final Object lock = new Object();
    private final AtomicBoolean busy = new AtomicBoolean();
    private final Set<CompletableFuture<?>> pending = ConcurrentHashMap.newKeySet();
    private volatile boolean closed;
    private ThreadPoolExecutor worker;
    ModelProjectImages(Owner owner, ProjectImageRenderer testRenderer) { this.owner = owner; this.testRenderer = testRenderer; }
    private static void onEdt(Runnable work) { if (SwingUtilities.isEventDispatchThread()) work.run(); else SwingUtilities.invokeLater(work); }
    private void live() { if (closed) throw new AddonException("host_closed", "Project image view is closed"); }
    private <T> void finish(CompletableFuture<T> result, T value, Throwable failure) {
        // Release before invoking dependent stages: catalog -> preview is one normal user action.
        if (!pending.remove(result)) return;
        busy.set(false);
        if (failure == null) result.complete(value); else result.completeExceptionally(failure);
    }
    private <T> CompletionStage<T> submit(ProjectReadView.Context context, long revision, boolean freshResult, Work<T> action) {
        if (context == null || revision < 1) return CompletableFuture.failedFuture(new AddonException("invalid_context", "Read a project snapshot first"));
        if (closed) return CompletableFuture.failedFuture(new AddonException("host_closed", "Project image view is closed"));
        if (!busy.compareAndSet(false, true)) return CompletableFuture.failedFuture(new AddonException("image_busy", "An image operation is already running"));
        var result = new CompletableFuture<T>(); pending.add(result);
        onEdt(() -> {
            try {
                live(); Capture capture = owner.capture(context, revision);
                synchronized (lock) {
                    live();
                    if (worker == null) {
                        worker = new ThreadPoolExecutor(1, 1, 1, TimeUnit.SECONDS, new ArrayBlockingQueue<>(1), work -> {
                            var thread = new Thread(work, "AVE-ProjectImage"); thread.setDaemon(true); return thread;
                        });
                        worker.allowCoreThreadTimeOut(true);
                    }
                    worker.execute(() -> {
                        try {
                            live(); ProjectImageRenderer renderer = testRenderer != null ? testRenderer : ServiceLoader.load(ProjectImageRenderer.class,
                                    ProjectReadView.class.getClassLoader()).findFirst().orElseThrow(() -> new AddonException("project_images_unavailable", "Project renderer is unavailable"));
                            T value = action.run(capture, renderer);
                            if (freshResult) onEdt(() -> {
                                try { live(); owner.check(context, revision); finish(result, value, null); }
                                catch (RuntimeException failure) { finish(result, null, failure); }
                            });
                            else finish(result, value, null); // Export is of the captured revision; never misreport a published file as cancelled.
                        } catch (Exception failure) { finish(result, null, closed ? new AddonException("host_closed", "Project image view is closed") : failure); }
                    });
                }
            } catch (RuntimeException failure) { finish(result, null, failure); }
        });
        return result.minimalCompletionStage();
    }
    CompletionStage<ProjectImages.Catalog> catalog(ProjectReadView.Context context, long revision) {
        return catalog(context, revision, false);
    }
    CompletionStage<ProjectDiagrams.Catalog> diagrams(ProjectReadView.Context context,long revision) {
        return submit(context,revision,true,(capture,renderer)->new ProjectDiagrams.Catalog(context,revision,capture.project(),
                renderer.diagrams(capture.snapshot()),capture.snapshot().getCurrentScene().getScreens().stream()
                .map(screen->new ProjectDiagrams.Screen(screen.getId(),Objects.toString(screen.getName(),""))).toList()));
    }
    CompletionStage<ProjectDiagrams.Preview> diagram(ProjectReadView.Context context,long revision,ProjectDiagrams.Key key,int width,int height) {
        if(key==null||width<32||height<32||width>2048||height>2048)
            return CompletableFuture.failedFuture(new AddonException("invalid_image","Invalid diagram dimensions"));
        return submit(context,revision,true,(capture,renderer)->{
            var rendered=renderer.diagram(capture.snapshot(),key,width,height);var image=rendered.image();
            if(image.getWidth()>width||image.getHeight()>height)throw new AddonException("invalid_image","Invalid diagram size");
            var bytes=new ByteArrayOutputStream();if(!ImageIO.write(image,"png",bytes))throw new java.io.IOException("PNG encoder unavailable");
            return new ProjectDiagrams.Preview(context,revision,key,image.getWidth(),image.getHeight(),bytes.toByteArray(),rendered.anchors());
        });
    }
    CompletionStage<ProjectImages.Catalog> wiringCatalog(ProjectReadView.Context context, long revision) { return catalog(context, revision, true); }
    private CompletionStage<ProjectImages.Catalog> catalog(ProjectReadView.Context context, long revision, boolean wiring) {
        return submit(context, revision, true, (capture, renderer) -> new ProjectImages.Catalog(context, revision, capture.project(), renderer.catalog(capture.snapshot()).stream()
                .filter(s -> (s.key().kind() == ProjectImages.Kind.SCREEN_WIRING || s.key().kind() == ProjectImages.Kind.CANVAS_WIRING) == wiring).toList()));
    }
    private static ProjectImageRenderer.Prepared prepare(ProjectImageRenderer renderer, Capture capture, ProjectImages.Key key) {
        var image = renderer.prepare(capture.snapshot(), key);
        if (image == null || image.source() == null || !image.source().key().equals(key) || image.width() < 1 || image.height() < 1)
            throw new AddonException("invalid_image", "Invalid project image source");
        return image;
    }
    CompletionStage<ProjectImages.Preview> preview(ProjectReadView.Context context, long revision, ProjectImages.Key key, int width, int height) {
        if (key == null || width < 32 || height < 32 || width > 2048 || height > 2048)
            return CompletableFuture.failedFuture(new AddonException("invalid_image", "Invalid preview request"));
        return submit(context, revision, true, (capture, renderer) -> {
            var prepared = prepare(renderer, capture, key); var image = prepared.thumbnail(width, height);
            if (image == null || image.getWidth() > width || image.getHeight() > height) throw new AddonException("invalid_image", "Invalid preview size");
            var bytes = new ByteArrayOutputStream(); if (!ImageIO.write(image, "png", bytes)) throw new java.io.IOException("PNG encoder unavailable");
            return new ProjectImages.Preview(context, revision, prepared.source(), prepared.width(), prepared.height(), prepared.alpha(), prepared.cropped(), image.getWidth(), image.getHeight(), bytes.toByteArray());
        });
    }
    CompletionStage<ProjectImages.Export> export(ProjectReadView.Context context, long revision, ProjectImages.Key key, Path target, boolean allowCrop, BooleanSupplier cancelled) {
        if (key == null || target == null || cancelled == null) return CompletableFuture.failedFuture(new AddonException("invalid_image", "Invalid export request"));
        return submit(context, revision, false, (capture, renderer) -> {
            BooleanSupplier stop = () -> closed || Thread.currentThread().isInterrupted() || cancelled.getAsBoolean();
            checkCancelled(stop); Path file = target.toAbsolutePath().normalize();
            if (file.getFileName() == null || !file.getFileName().toString().toLowerCase(Locale.ROOT).endsWith(".png")) throw new AddonException("invalid_image_target", "Choose a PNG file");
            if (Files.exists(file, LinkOption.NOFOLLOW_LINKS)) throw new FileAlreadyExistsException(file.toString());
            if (file.getParent() == null || !Files.isDirectory(file.getParent())) throw new java.io.IOException("Output directory must exist");
            var prepared = prepare(renderer, capture, key);
            if (prepared.width() > 1_000_000 || (long) prepared.width() * prepared.height() > 268_435_456L)
                throw new AddonException("image_export_limit", "Image exceeds the export resource budget");
            if (prepared.cropped() && !allowCrop) throw new AddonException("canvas_overflow", "Canvas clips placed screens");
            checkCancelled(stop); Path temporary = Files.createTempFile(file.getParent(), ".ave-project-image-", ".png");
            try {
                prepared.writePng(temporary, stop); checkCancelled(stop); long bytes = Files.size(temporary);
                if (bytes < 1) throw new java.io.IOException("Empty image export");
                Files.move(temporary, file); // no replacement, including a target appearing during rendering
                return new ProjectImages.Export(context, revision, prepared.source(), prepared.width(), prepared.height(), prepared.alpha(), prepared.cropped(), file, bytes);
            } finally { Files.deleteIfExists(temporary); }
        });
    }
    private static void checkCancelled(BooleanSupplier cancelled) throws InterruptedIOException {
        if (Thread.currentThread().isInterrupted()) throw new InterruptedIOException("Project image export interrupted");
        if (cancelled.getAsBoolean()) throw new CancellationException("Project image export cancelled");
    }
    public void close() {
        synchronized (lock) { if (closed) return; closed = true; if (worker != null) worker.shutdownNow(); }
        for (var operation : pending) finish(operation, null, new AddonException("host_closed", "Project image view is closed"));
    }
}
