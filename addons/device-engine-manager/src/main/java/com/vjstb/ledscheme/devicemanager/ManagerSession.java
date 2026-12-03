package com.vjstb.ledscheme.devicemanager;

import com.vjstb.ledscheme.addon.*;
import java.util.*;
import java.util.concurrent.*;
import static com.vjstb.ledscheme.devicemanager.DeviceBindings.*;

/** One window owns one session. Host cache reads and local file IO use a bounded
 * worker, never EDT; there is no device polling or monitoring lease here. */
public final class ManagerSession implements AutoCloseable {
    public record State(ProjectReadView.Snapshot project, Document bindings, Resolution resolution,
                        Map<String,Object> telemetry, String engineError, boolean canUndo,
                        java.awt.image.BufferedImage networkImage, String networkError) { }
    private record Undo(ProjectReadView.Context context, Reference reference, Binding previous, long revision) { }
    private final ProjectReadView project;
    private final AddonServices services;
    private final BindingStore store;
    private final Runnable invalidated;
    private final AutoCloseable projectSubscription;
    private final ThreadPoolExecutor worker = new ThreadPoolExecutor(1, 1, 10, TimeUnit.SECONDS, new ArrayBlockingQueue<>(8), r -> {
        var thread = new Thread(r, "AVE-DeviceManager-io"); thread.setDaemon(true); return thread;
    });
    private final Set<CompletableFuture<?>> pending = ConcurrentHashMap.newKeySet();
    private volatile boolean closed;
    private AddonServices.Handle telemetry;
    private AutoCloseable telemetrySubscription;
    private Undo undo;
    private ProjectReadView.Context previewContext;
    private long previewRevision = -1;
    private java.awt.image.BufferedImage previewImage;
    private String previewError = "";

    public ManagerSession(AddonHost host, Runnable invalidated) {
        this.invalidated = Objects.requireNonNull(invalidated);
        services = host.addonServices().orElseThrow(() -> error("service_unavailable", "Device Engine недоступен"));
        project = host.projectReadView().orElseThrow(() -> error("project_unavailable", "Проект недоступен"));
        store = new BindingStore(host.dataDirectory().resolve("bindings"));
        try { projectSubscription = project.subscribeInvalidations(value -> { if (!closed) invalidated.run(); }); }
        catch (RuntimeException failure) { project.close(); worker.shutdownNow(); throw failure; }
    }
    public CompletionStage<State> refresh() { return refresh(false); }
    public CompletionStage<State> refresh(boolean forcePreview) { return submit(() -> {
        var snapshot = latest(null); Document document = null; Resolution resolution = new Resolution(List.of(), List.of());
        if (snapshot.project().projectId() != null && snapshot.project().sceneId() != null) {
            document = store.read(Scope.of(snapshot)); resolution = resolve(snapshot, document);
            if (forcePreview || !snapshot.context().equals(previewContext) || snapshot.revision() != previewRevision) {
                previewContext = snapshot.context(); previewRevision = snapshot.revision(); previewImage = null; previewError = "";
                try {
                    var rendered = project.renderNetwork(snapshot.context(), 1024, 640).toCompletableFuture().get(6, TimeUnit.SECONDS);
                    if (rendered.revision() != snapshot.revision()) throw error("preview_changed", "Сетевой план изменился");
                    previewImage = javax.imageio.ImageIO.read(new java.io.ByteArrayInputStream(rendered.png()));
                    if (previewImage == null) throw new java.io.IOException("Не удалось прочитать изображение сети");
                } catch (Exception failure) {
                    while ((failure instanceof ExecutionException || failure instanceof CompletionException) && failure.getCause() instanceof Exception cause) failure = cause;
                    previewError = failure instanceof AddonException ? failure.getMessage() : "Не удалось обновить сетевой вид";
                }
            }
        } else { previewContext = null; previewRevision = -1; previewImage = null; previewError = "Выберите проект и сцену";
        }
        Map<String,Object> cache = Map.of(); String engineError = "";
        try { cache = cache(); } catch (Exception failure) { releaseTelemetry(); engineError = "Device Engine недоступен"; }
        return new State(snapshot, document, resolution, cache, engineError,
                undo != null && undo.context().equals(snapshot.context()) && document != null && undo.revision() == document.revision(), previewImage, previewError);
    }); }
    public CompletionStage<Void> bind(State state, Reference reference, ManagerData.Device device) { return submit(() -> {
        var fresh = latest(state.project().context()); var cache = cache();
        if (!Objects.equals(cache.get("engineEpoch"), state.telemetry().get("engineEpoch"))) throw error("engine_changed", "Список устройств изменился: обновите окно");
        if (ManagerData.devices(cache).stream().noneMatch(d -> d.id().equals(device.id()) && d.adapterId().equals(device.adapterId())))
            throw error("device_missing", "Устройства больше нет в списке Engine");
        var before = state.bindings().bindings().stream().filter(b -> b.reference().equals(reference)).findFirst().orElse(null);
        var after = store.bind(fresh, state.project().context(), state.bindings().revision(), new Binding(reference, device.id(), device.adapterId()));
        undo = new Undo(fresh.context(), reference, before, after.revision()); return null;
    }); }
    public CompletionStage<Void> unbind(State state, Reference reference) { return submit(() -> {
        var fresh = latest(state.project().context());
        var before = state.bindings().bindings().stream().filter(b -> b.reference().equals(reference)).findFirst().orElse(null);
        var after = store.unbind(fresh, state.project().context(), state.bindings().revision(), reference);
        undo = new Undo(fresh.context(), reference, before, after.revision()); return null;
    }); }
    public CompletionStage<Void> undo() { return submit(() -> {
        var action = undo; if (action == null) return null;
        var fresh = latest(action.context());
        if (action.previous() == null) store.unbind(fresh, action.context(), action.revision(), action.reference());
        else store.bind(fresh, action.context(), action.revision(), action.previous());
        undo = null; return null;
    }); }
    private ProjectReadView.Snapshot latest(ProjectReadView.Context expected) throws Exception {
        check(); return project.readSnapshot(expected).toCompletableFuture().get(5, TimeUnit.SECONDS);
    }
    private Map<String,Object> cache() throws Exception {
        synchronized (this) {
            check(); if (telemetry == null) {
                telemetry = services.open("device-engine", "telemetry", 1);
                try { telemetrySubscription = telemetry.subscribe(() -> { if (!closed) invalidated.run(); }); }
                catch (RuntimeException failure) { releaseTelemetry(); throw failure; }
            }
        }
        AddonServices.Handle active; synchronized (this) { check(); active = telemetry; }
        return active.read("snapshot", Map.of()).toCompletableFuture().get(6, TimeUnit.SECONDS);
    }
    private void check() { if (closed) throw error("manager_closed", "Окно закрыто"); }
    private <T> CompletionStage<T> submit(Callable<T> action) {
        var result = new CompletableFuture<T>(); pending.add(result);
        try {
            check(); worker.execute(() -> {
                try { check(); T value = action.call(); check(); result.complete(value); }
                catch (Exception failure) { result.completeExceptionally(closed ? error("manager_closed", "Окно закрыто") : failure); }
                finally { pending.remove(result); }
            });
        } catch (RuntimeException failure) { pending.remove(result); result.completeExceptionally(failure); }
        return result.minimalCompletionStage();
    }
    private synchronized void releaseTelemetry() {
        try { if (telemetrySubscription != null) telemetrySubscription.close(); } catch (Exception ignored) { }
        telemetrySubscription = null; if (telemetry != null) telemetry.close(); telemetry = null;
    }
    public void close() {
        synchronized (this) { if (closed) return; closed = true; }
        try { projectSubscription.close(); } catch (Exception ignored) { }
        project.close(); releaseTelemetry(); worker.shutdownNow();
        for (var future : pending) future.completeExceptionally(error("manager_closed", "Окно закрыто")); pending.clear();
    }
}
