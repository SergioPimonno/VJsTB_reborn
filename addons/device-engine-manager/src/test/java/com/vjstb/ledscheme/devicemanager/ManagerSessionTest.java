package com.vjstb.ledscheme.devicemanager;

import com.vjstb.ledscheme.addon.*;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.*;
import javax.swing.SwingUtilities;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import static org.junit.jupiter.api.Assertions.*;

/** Prevents stale dialogs from writing another scene or silently using a restarted Engine. */
class ManagerSessionTest {
    @TempDir Path temporary;
    static final ProjectReadView.DeviceReference SOURCE = new ProjectReadView.DeviceReference("schemaNode", "n", null, null, null, null,
            "Controller", "CONTROLLER", List.of(new ProjectReadView.PortGroup("led", null, "LED", "RJ45", "OUT", "LED_DATA", 16)), List.of());
    static ProjectReadView.Snapshot project(long generation) {
        return new ProjectReadView.Snapshot(new ProjectReadView.Context("session", generation), generation,
                new AddonHost.ProjectContext("p", "Project", "s", "Scene"), List.of(), List.of(SOURCE));
    }
    static Map<String,Object> cache(String epoch) {
        return Map.of("engineEpoch", epoch, "devices", List.of(Map.of("deviceId", "sim:1", "adapter", Map.of("id", "fixture-adapter", "sourceKind", "simulation"),
                "connection", "connected", "fields", Map.of(), "ports", List.of(
                        Map.of("id", "led-1", "label", "LED 1", "role", "LED_DATA", "metrics", Map.of()),
                        Map.of("id", "control", "label", "Control", "role", "CONTROL", "metrics", Map.of())))));
    }
    class Host implements AddonHost {
        volatile ProjectReadView.Snapshot current = project(1);
        volatile Map<String,Object> cached = cache("engine-1");
        final AtomicInteger viewsClosed = new AtomicInteger(), handlesClosed = new AtomicInteger(), subscriptionsClosed = new AtomicInteger();
        final AtomicInteger previewCalls = new AtomicInteger();
        final AtomicInteger retained = new AtomicInteger(), released = new AtomicInteger();
        volatile CompletableFuture<ProjectReadView.Snapshot> waiting;
        final CountDownLatch reading = new CountDownLatch(1);
        public Path dataDirectory() { return temporary.resolve("data"); }
        public ProjectContext currentProject() { return current.project(); }
        public List<DemandSource> demandSources() { return List.of(); }
        public DemandSnapshot readDemand(String id) { throw new UnsupportedOperationException(); }
        public Optional<ProjectReadView> projectReadView() { return Optional.of(new ProjectReadView() {
            public CompletionStage<Snapshot> readSnapshot(Context expected) {
                assertFalse(SwingUtilities.isEventDispatchThread()); reading.countDown();
                if (waiting != null) return waiting;
                if (expected != null && !expected.equals(current.context())) return CompletableFuture.failedFuture(new AddonException("context_changed", "Changed"));
                return CompletableFuture.completedFuture(current);
            }
            public AutoCloseable subscribeInvalidations(java.util.function.Consumer<Invalidation> callback) { return subscriptionsClosed::incrementAndGet; }
            public CompletionStage<NetworkPreview> renderNetwork(Context expected, int w, int h) {
                assertFalse(SwingUtilities.isEventDispatchThread()); previewCalls.incrementAndGet();
                try {
                    var image = new java.awt.image.BufferedImage(16, 16, java.awt.image.BufferedImage.TYPE_INT_RGB);
                    var bytes = new java.io.ByteArrayOutputStream(); javax.imageio.ImageIO.write(image, "png", bytes);
                    return CompletableFuture.completedFuture(new NetworkPreview(current.context(), current.revision(), 16, 16, bytes.toByteArray()));
                } catch (java.io.IOException failure) { return CompletableFuture.failedFuture(failure); }
            }
            public void close() { viewsClosed.incrementAndGet(); }
        }); }
        public Optional<AddonServices> addonServices() { return Optional.of((publisher, name, major) -> new AddonServices.Handle() {
            final Set<AutoCloseable> leases = ConcurrentHashMap.newKeySet();
            public AddonServices.Descriptor descriptor() { return new AddonServices.Descriptor(publisher, name, major, "service", Set.of("snapshot")); }
            public CompletionStage<Map<String,Object>> read(String op, Map<String,Object> input) {
                assertFalse(SwingUtilities.isEventDispatchThread()); return CompletableFuture.completedFuture(name.equals("monitoring")
                        ? Map.of("targets", List.of(Map.of("id", "fixture:1", "label", "Simulator", "deviceId", "sim:1", "adapterId", "fixture-adapter", "sourceKind", "simulation"))) : cached);
            }
            public CompletionStage<AutoCloseable> retain(Map<String,Object> input) {
                assertFalse(SwingUtilities.isEventDispatchThread()); assertEquals(Map.of("targetId", "fixture:1"), input); retained.incrementAndGet();
                var once = new AtomicBoolean(); AutoCloseable lease = () -> { if (once.compareAndSet(false, true)) released.incrementAndGet(); };
                leases.add(lease); return CompletableFuture.completedFuture(lease);
            }
            public AutoCloseable subscribe(Runnable callback) { return subscriptionsClosed::incrementAndGet; }
            public void close() { handlesClosed.incrementAndGet(); for (var lease : leases) try { lease.close(); } catch (Exception failure) { throw new RuntimeException(failure); } }
        }); }
    }
    static <T> T get(CompletionStage<T> future) throws Exception { return future.toCompletableFuture().get(3, TimeUnit.SECONDS); }
    static void fails(String code, CompletionStage<?> future) {
        Throwable failure = assertThrows(ExecutionException.class, () -> get(future));
        while (failure.getCause() != null) failure = failure.getCause();
        assertInstanceOf(AddonException.class, failure); assertEquals(code, ((AddonException) failure).code());
    }
    @Test void refreshFromEdtReadsOffEdtAndCreatesNoDataDirectory() throws Exception {
        var host = new Host();
        try (var session = new ManagerSession(host, () -> { })) {
            var result = new AtomicReference<CompletionStage<ManagerSession.State>>();
            SwingUtilities.invokeAndWait(() -> result.set(session.refresh()));
            var state = get(result.get()); assertEquals(1, state.resolution().rows().size()); assertEquals(1, ManagerData.devices(state.telemetry()).size());
            assertFalse(Files.exists(host.dataDirectory()));
        }
        await(() -> host.handlesClosed.get() == 2);
        assertEquals(1, host.viewsClosed.get()); assertEquals(2, host.subscriptionsClosed.get()); assertEquals(0, host.retained.get());
    }
    @Test void bindUnbindAndOneStepUndoPersistWithoutChangingProject() throws Exception {
        var host = new Host(); var before = host.current;
        try (var session = new ManagerSession(host, () -> { })) {
            var state = get(session.refresh()); var device = ManagerData.devices(state.telemetry()).getFirst();
            get(session.bind(state, DeviceBindings.Reference.of(SOURCE), device)); state = get(session.refresh());
            assertTrue(state.canUndo()); assertEquals("sim:1", state.resolution().rows().getFirst().binding().deviceId());
            get(session.unbind(state, DeviceBindings.Reference.of(SOURCE))); assertNull(get(session.refresh()).resolution().rows().getFirst().binding());
            get(session.undo()); state = get(session.refresh()); assertNotNull(state.resolution().rows().getFirst().binding()); assertFalse(state.canUndo());
            assertSame(before, host.current);
        }
    }
    @Test void staleSceneDialogCannotWrite() throws Exception {
        var host = new Host();
        try (var session = new ManagerSession(host, () -> { })) {
            var state = get(session.refresh()); host.current = project(3);
            fails("context_changed", session.bind(state, DeviceBindings.Reference.of(SOURCE), ManagerData.devices(state.telemetry()).getFirst()));
            assertFalse(Files.exists(host.dataDirectory()));
        }
    }
    @Test void restartedEngineAndDisappearedDeviceRequireFreshSelection() throws Exception {
        var host = new Host();
        try (var session = new ManagerSession(host, () -> { })) {
            var state = get(session.refresh()); var device = ManagerData.devices(state.telemetry()).getFirst(); host.cached = cache("engine-2");
            fails("engine_changed", session.bind(state, DeviceBindings.Reference.of(SOURCE), device));
            state = get(session.refresh()); host.cached = Map.of("engineEpoch", "engine-2", "devices", List.of());
            fails("device_missing", session.bind(state, DeviceBindings.Reference.of(SOURCE), device));
            assertFalse(Files.exists(host.dataDirectory()));
        }
    }
    @Test void closeRevokesPendingAndQueuedRefreshesAndLateSnapshot() throws Exception {
        var host = new Host(); host.waiting = new CompletableFuture<>(); var session = new ManagerSession(host, () -> { });
        var first = session.refresh(); assertTrue(host.reading.await(2, TimeUnit.SECONDS)); var second = session.refresh();
        session.close(); host.waiting.complete(project(1));
        fails("manager_closed", first); fails("manager_closed", second); fails("manager_closed", session.refresh());
        assertFalse(Files.exists(host.dataDirectory())); assertEquals(1, host.viewsClosed.get());
    }
    @Test void undoDoesNotOverwriteAnotherEditor() throws Exception {
        var host = new Host();
        try (var session = new ManagerSession(host, () -> { })) {
            var state = get(session.refresh()); get(session.bind(state, DeviceBindings.Reference.of(SOURCE), ManagerData.devices(state.telemetry()).getFirst()));
            var store = new BindingStore(host.dataDirectory().resolve("bindings"));
            store.bind(host.current, host.current.context(), 1, new DeviceBindings.Binding(DeviceBindings.Reference.of(SOURCE), "other", "fixture-adapter"));
            assertFalse(get(session.refresh()).canUndo()); fails("binding_changed", session.undo());
            assertEquals("other", store.read(DeviceBindings.Scope.of(host.current)).bindings().getFirst().deviceId());
        }
    }
    @Test void cacheRefreshDoesNotRerenderNetworkUntilProjectChangesOrExplicitRefresh() throws Exception {
        var host = new Host();
        try (var session = new ManagerSession(host, () -> { })) {
            var first = get(session.refresh()); assertNotNull(first.networkImage());
            for (int i = 0; i < 10; i++) assertSame(first.networkImage(), get(session.refresh()).networkImage());
            assertEquals(1, host.previewCalls.get());
            assertNotSame(first.networkImage(), get(session.refresh(true)).networkImage()); assertEquals(2, host.previewCalls.get());
            host.current = project(3); get(session.refresh()); assertEquals(3, host.previewCalls.get());
        }
    }
    static void await(java.util.function.BooleanSupplier ready) throws Exception {
        long end = System.nanoTime() + TimeUnit.SECONDS.toNanos(3);
        while (!ready.getAsBoolean() && System.nanoTime() < end) Thread.sleep(10); assertTrue(ready.getAsBoolean());
    }
    @Test void onlyExplicitStartRetainsAndRepeatedStartIsIdempotent() throws Exception {
        var host = new Host();
        try (var session = new ManagerSession(host, () -> {})) {
            var state = get(session.refresh()); var target = state.monitoring().targets().getFirst();
            assertEquals(0, host.retained.get()); get(session.startMonitoring(state, target)); get(session.startMonitoring(state, target));
            assertEquals(1, host.retained.get()); assertEquals(Set.of(target.id()), get(session.refresh()).monitoring().owned());
            get(session.stopMonitoring(target.id())); get(session.stopMonitoring(target.id())); assertEquals(1, host.released.get());
            assertTrue(get(session.refresh()).monitoring().owned().isEmpty());
        }
    }
    @Test void sceneChangeReleasesOwnershipAndRejectsStaleStart() throws Exception {
        var host = new Host();
        try (var session = new ManagerSession(host, () -> {})) {
            var state = get(session.refresh()); var target = state.monitoring().targets().getFirst(); get(session.startMonitoring(state, target));
            host.current = project(3); fails("context_changed", session.startMonitoring(state, target));
            assertTrue(get(session.refresh()).monitoring().owned().isEmpty()); assertEquals(1, host.released.get());
        }
    }
    @Test void closeFromEdtEventuallyReleasesMonitorOnWorker() throws Exception {
        var host = new Host(); var session = new ManagerSession(host, () -> {});
        var state = get(session.refresh()); get(session.startMonitoring(state, state.monitoring().targets().getFirst()));
        SwingUtilities.invokeAndWait(session::close); await(() -> host.released.get() == 1); assertEquals(1, host.retained.get());
    }
    @Test void portMappingAndUndoShareDeviceBindingRevisionAndPersistExplicitIds() throws Exception {
        var host = new Host();
        try (var session = new ManagerSession(host, () -> {})) {
            var state = get(session.refresh()); var device = ManagerData.devices(state.telemetry()).getFirst();
            get(session.bind(state, DeviceBindings.Reference.of(SOURCE), device)); state = get(session.refresh());
            get(session.bindPort(state, DeviceBindings.Reference.of(SOURCE), "led", 9, device.ports().getFirst())); state = get(session.refresh());
            var link = state.bindings().bindings().getFirst().ports().getFirst(); assertEquals(9, link.index()); assertEquals("led-1", link.physicalPortId());
            get(session.unbindPort(state, DeviceBindings.Reference.of(SOURCE), "led-1")); assertTrue(get(session.refresh()).bindings().bindings().getFirst().ports().isEmpty());
            get(session.undo()); assertEquals(link, get(session.refresh()).bindings().bindings().getFirst().ports().getFirst());
        }
    }
    @Test void portMappingRejectsControlToLedAndStaleEngine() throws Exception {
        var host = new Host();
        try (var session = new ManagerSession(host, () -> {})) {
            var state = get(session.refresh()); var device = ManagerData.devices(state.telemetry()).getFirst();
            get(session.bind(state, DeviceBindings.Reference.of(SOURCE), device)); state = get(session.refresh());
            fails("port_role_mismatch", session.bindPort(state, DeviceBindings.Reference.of(SOURCE), "led", 1, device.ports().get(1)));
            host.cached = cache("new-engine"); fails("engine_changed", session.bindPort(state, DeviceBindings.Reference.of(SOURCE), "led", 1, device.ports().getFirst()));
            assertTrue(get(session.refresh()).bindings().bindings().getFirst().ports().isEmpty());
        }
    }
}
