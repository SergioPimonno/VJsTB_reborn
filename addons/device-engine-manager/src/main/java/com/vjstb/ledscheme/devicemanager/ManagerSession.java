package com.vjstb.ledscheme.devicemanager;

import com.vjstb.ledscheme.addon.*;
import java.util.*;
import java.util.concurrent.*;
import static com.vjstb.ledscheme.devicemanager.DeviceBindings.*;

/** One window owns one session. Host cache reads and local file IO use a bounded
 * worker, never EDT. Explicit monitoring retains the Engine's shared collector;
 * cache reads and preview never start one. */
public final class ManagerSession implements AutoCloseable {
    public record Target(String id, String label, String deviceId, String adapterId, String sourceKind) {
        @Override public String toString() { return label; }
    }
    public record Monitoring(List<Target> targets, Set<String> owned, String generation, String error) {
        public Monitoring { targets = List.copyOf(targets); owned = Set.copyOf(owned); }
    }
    public record State(ProjectReadView.Snapshot project, Document bindings, Resolution resolution,
                        Map<String,Object> telemetry, String engineError, boolean canUndo,
                        java.awt.image.BufferedImage networkImage, String networkError, Monitoring monitoring,
                        List<ProjectDiagrams.Anchor> networkAnchors,long telemetryNanos) {
        public State{networkAnchors=List.copyOf(networkAnchors);}
    }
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
    private AddonServices.Handle monitoring;
    private final Map<String,AutoCloseable> monitors = new LinkedHashMap<>();
    private ProjectReadView.Context monitorContext;
    private Undo undo;
    private ProjectReadView.Context previewContext;
    private long previewRevision = -1;
    private java.awt.image.BufferedImage previewImage;
    private String previewError = "";
    private List<ProjectDiagrams.Anchor> previewAnchors=List.of();
    private volatile ProjectReadView.Invalidation observed;
    public boolean projectCurrent(State state){var token=observed;return state!=null&&(token==null||token.context().equals(state.project().context())&&token.revision()==state.project().revision());}

    public ManagerSession(AddonHost host, Runnable invalidated) {
        this.invalidated = Objects.requireNonNull(invalidated);
        services = host.addonServices().orElseThrow(() -> error("service_unavailable", "Device Engine недоступен"));
        project = host.projectReadView().orElseThrow(() -> error("project_unavailable", "Проект недоступен"));
        store = new BindingStore(host.dataDirectory().resolve("bindings"));
        try { projectSubscription = project.subscribeInvalidations(value -> { observed=value;if (!closed) invalidated.run(); }); }
        catch (RuntimeException failure) { project.close(); worker.shutdownNow(); throw failure; }
    }
    public CompletionStage<State> refresh() { return refresh(false); }
    public CompletionStage<State> refresh(boolean forcePreview) { return submit(() -> {
        var snapshot = latest(null); Document document = null; Resolution resolution = new Resolution(List.of(), List.of());
        if (monitorContext != null && !monitorContext.equals(snapshot.context())) releaseMonitoring();
        if (snapshot.project().projectId() != null && snapshot.project().sceneId() != null) {
            document = store.read(Scope.of(snapshot)); resolution = resolve(snapshot, document);
            if (forcePreview || !snapshot.context().equals(previewContext) || snapshot.revision() != previewRevision) {
                previewContext = snapshot.context(); previewRevision = snapshot.revision(); previewImage = null; previewError = "";previewAnchors=List.of();
                try {
                    byte[] png;
                    try{
                        var rendered=project.renderDiagram(snapshot.context(),snapshot.revision(),new ProjectDiagrams.Key(ProjectDiagrams.Kind.NETWORK,"network"),1024,640).toCompletableFuture().get(6,TimeUnit.SECONDS);
                        previewAnchors=rendered.anchors();png=rendered.png();
                    }catch(ExecutionException missing){
                        if(!(missing.getCause() instanceof AddonException unavailable)||!unavailable.code().equals("project_diagrams_unavailable"))throw missing;
                        var rendered=project.renderNetwork(snapshot.context(),1024,640).toCompletableFuture().get(6,TimeUnit.SECONDS);
                        if(rendered.revision()!=snapshot.revision())throw error("preview_changed","Сетевой план изменился");png=rendered.png();
                    }
                    previewImage = javax.imageio.ImageIO.read(new java.io.ByteArrayInputStream(png));
                    if (previewImage == null) throw new java.io.IOException("Не удалось прочитать изображение сети");
                } catch (Exception failure) {
                    while ((failure instanceof ExecutionException || failure instanceof CompletionException) && failure.getCause() instanceof Exception cause) failure = cause;
                    previewError = failure instanceof AddonException ? failure.getMessage() : "Не удалось обновить сетевой вид";
                }
            }
        } else { previewContext = null; previewRevision = -1; previewImage = null;previewAnchors=List.of(); previewError = "Выберите проект и сцену";
        }
        Map<String,Object> cache = Map.of(); String engineError = "";
        long telemetryNanos=System.nanoTime();
        try { cache = cache(); } catch (Exception failure) { releaseTelemetry(); engineError = "Device Engine недоступен"; }
        if(latest(snapshot.context()).revision()!=snapshot.revision())throw error("context_changed","Проект изменился");
        return new State(snapshot, document, resolution, cache, engineError,
                undo != null && undo.context().equals(snapshot.context()) && document != null && undo.revision() == document.revision(), previewImage, previewError, monitoringState(),previewAnchors,telemetryNanos);
    }); }
    private Monitoring monitoringState() {
        try { return new Monitoring(targets(), monitors.keySet(), monitoring.descriptor().generation(), ""); }
        catch (Exception failure) { releaseMonitoring(); return new Monitoring(List.of(), Set.of(), "", "Мониторинг недоступен"); }
    }
    private List<Target> targets() throws Exception {
        check(); if (monitoring == null) monitoring = services.open("device-engine", "monitoring", 1);
        var response = monitoring.read("targets", Map.of()).toCompletableFuture().get(6, TimeUnit.SECONDS);
        var result = new ArrayList<Target>(); var seen = new HashSet<String>();
        if (response.get("targets") instanceof List<?> list) for (var item : list) if (item instanceof Map<?,?> target
                && target.get("id") instanceof String id && !id.isBlank() && seen.add(id)
                && target.get("label") instanceof String label && target.get("deviceId") instanceof String deviceId
                && target.get("adapterId") instanceof String adapterId && target.get("sourceKind") instanceof String sourceKind) {
            result.add(new Target(id, label, deviceId, adapterId, sourceKind));
        }
        return List.copyOf(result);
    }
    public CompletionStage<Void> startMonitoring(State state, Target target) { return submit(() -> {
        latest(state.project().context()); var available = targets();
        if (!Objects.equals(state.monitoring().generation(), monitoring.descriptor().generation()))
            throw error("engine_changed", "Список устройств изменился: обновите окно");
        if (!available.contains(target)) throw error("device_missing", "Устройство недоступно для мониторинга");
        if (monitors.containsKey(target.id())) return null;
        AutoCloseable acquired = null;
        try {
            acquired = monitoring.retain(Map.of("targetId", target.id())).toCompletableFuture().get(6, TimeUnit.SECONDS);
            latest(state.project().context()); check();
            monitors.put(target.id(), acquired); acquired = null; monitorContext = state.project().context();
        } finally { if (acquired != null) acquired.close(); }
        return null;
    }); }
    public CompletionStage<Void> stopMonitoring(String targetId) { return submit(() -> {
        var retained = monitors.remove(targetId); if (retained != null) retained.close();
        if (monitors.isEmpty()) monitorContext = null; return null;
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
    public CompletionStage<Void> bindPort(State state, Reference reference, String groupId, int index, ManagerData.Port port) { return submit(() -> {
        var fresh = latest(state.project().context()); var before = state.bindings().bindings().stream()
                .filter(b -> b.reference().equals(reference)).findFirst().orElseThrow(() -> error("binding_missing", "Сначала свяжите устройство"));
        var cache = cache();
        if (!Objects.equals(cache.get("engineEpoch"), state.telemetry().get("engineEpoch"))) throw error("engine_changed", "Список устройств изменился: обновите окно");
        var device = ManagerData.devices(cache).stream().filter(d -> d.id().equals(before.deviceId()) && d.adapterId().equals(before.adapterId()))
                .findFirst().orElseThrow(() -> error("device_missing", "Устройство недоступно"));
        if (!device.ports().contains(port)) throw error("port_changed", "Описание порта изменилось: обновите окно");
        var source = fresh.devices().stream().filter(d -> Reference.of(d).equals(reference)).findFirst().orElseThrow(() -> error("reference_missing", "Устройства больше нет в сцене"));
        var groups = source.ports().stream().filter(g -> g.sourceId().equals(groupId)).toList();
        if (groups.size() != 1) throw error("port_changed", "Группа портов изменилась");
        var group = groups.getFirst(); var links = new ArrayList<>(before.ports());
        links.removeIf(p -> p.physicalPortId().equals(port.id()));
        links.add(new PortLink(groupId, index, port.id(), group.role(), port.role()));
        var after = store.bind(fresh, state.project().context(), state.bindings().revision(), new Binding(reference, before.deviceId(), before.adapterId(), links));
        undo = new Undo(fresh.context(), reference, before, after.revision()); return null;
    }); }
    public CompletionStage<Void> unbindPort(State state, Reference reference, String physicalPortId) { return submit(() -> {
        var fresh = latest(state.project().context()); var before = state.bindings().bindings().stream().filter(b -> b.reference().equals(reference)).findFirst()
                .orElseThrow(() -> error("binding_missing", "Устройство не связано"));
        var links = before.ports().stream().filter(p -> !p.physicalPortId().equals(physicalPortId)).toList();
        var after = store.bind(fresh, state.project().context(), state.bindings().revision(), new Binding(reference, before.deviceId(), before.adapterId(), links));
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
            synchronized (this) { check(); worker.execute(() -> {
                try { check(); T value = action.call(); check(); result.complete(value); }
                catch (Exception failure) { result.completeExceptionally(closed ? error("manager_closed", "Окно закрыто") : failure); }
                finally { pending.remove(result); }
            }); }
        } catch (RuntimeException failure) { pending.remove(result); result.completeExceptionally(failure); }
        return result.minimalCompletionStage();
    }
    private synchronized void releaseTelemetry() {
        try { if (telemetrySubscription != null) telemetrySubscription.close(); } catch (Exception ignored) { }
        telemetrySubscription = null; if (telemetry != null) telemetry.close(); telemetry = null;
    }
    private void releaseMonitoring() {
        monitors.clear(); monitorContext = null;
        var old = monitoring; monitoring = null; if (old != null) old.close();
    }
    public void close() {
        synchronized (this) {
            if (closed) return; closed = true;
            // A running bounded read/acquisition must finish before releasing its
            // handle. Queued actions are already revoked; cleanup never blocks EDT.
            worker.getQueue().clear();
            worker.execute(() -> { try { releaseMonitoring(); } catch (RuntimeException failure) {
                java.util.logging.Logger.getLogger(ManagerSession.class.getName()).warning("Monitoring cleanup failed; restart required");
            } });
            worker.shutdown();
        }
        try { projectSubscription.close(); } catch (Exception ignored) { }
        project.close(); releaseTelemetry();
        for (var future : pending) future.completeExceptionally(error("manager_closed", "Окно закрыто")); pending.clear();
    }
}
