package com.vjstb.ledscheme.deviceengine;

import com.vjstb.ledscheme.addon.AddonHost;
import com.vjstb.ledscheme.addon.AddonOperation;
import com.vjstb.ledscheme.addon.AveAddon;
import com.vjstb.ledscheme.addon.AddonService;
import com.vjstb.ledscheme.deviceengine.spi.DeviceAdapterFactory;
import java.awt.Window;
import java.net.URL;
import java.net.URLClassLoader;
import java.util.List;
import java.util.Map;
import java.util.ServiceLoader;
import javax.swing.SwingUtilities;

/** Optional Engine. No adapter is connected by installation or API reads. */
public final class DeviceEngineAddon implements AveAddon {
    private final DeviceRegistry registry = new DeviceRegistry();
    private volatile List<AddonHost.PackageResource> resources = List.of();
    private URLClassLoader adapterLoader;
    private DeviceAdapterFactory factory;
    private ConfiguredTargets configured;
    private EngineWindow window;
    private volatile boolean closed;
    public String id() { return "device-engine"; }
    public String title() { return "Device Engine — симулятор"; }
    public int apiVersion() { return API_VERSION; }
    public void initialize(AddonHost host) { resources = host.managedPackages(); configured = new ConfiguredTargets(host.dataDirectory().resolve("monitoring-targets.json"), resources); }
    public boolean hasFixture() { return resources.stream().anyMatch(r -> r.id().equals("fixture-adapter")); }
    public DeviceRegistry registry() { return registry; }
    /** Each explicit consumer owns its lease; reading HTTP/MCP never starts one. */
    public synchronized DeviceRegistry.Lease startSimulation() throws Exception {
        return registry.acquire(new DeviceRegistry.Target("sim:fixture:controller-1", "fixture:controller-1", "anonymous"), fixture());
    }
    public synchronized DeviceAdapterFactory fixture() throws Exception {
        if (closed) throw new IllegalStateException("Engine closed");
        if (factory != null) return factory;
        var resource = resources.stream().filter(r -> r.kind().equals("adapter") && r.id().equals("fixture-adapter"))
                .findFirst().orElseThrow(() -> new IllegalStateException("Установите отдельный пакет fixture-adapter"));
        URL[] urls = resource.classpath().stream().map(p -> {
            try { return p.toUri().toURL(); } catch (Exception e) { throw new IllegalArgumentException(e); }
        }).toArray(URL[]::new);
        URLClassLoader loader = new URLClassLoader(urls, DeviceAdapterFactory.class.getClassLoader());
        try {
            var providers = ServiceLoader.load(DeviceAdapterFactory.class, loader).stream().toList();
            if (providers.size() != 1) throw new IllegalArgumentException("Expected one adapter provider");
            var provider = providers.getFirst();
            if (provider.type().getClassLoader() != loader || !provider.type().getName().equals(resource.entryClass()))
                throw new IllegalArgumentException("Adapter provider does not match manifest");
            var created = provider.get();
            if (!created.id().equals(resource.id()) || !created.sourceKind().equals("simulation"))
                throw new IllegalArgumentException("This preview accepts the simulation adapter only");
            factory = created; adapterLoader = loader; return factory;
        } catch (Throwable failure) { loader.close(); throw failure; }
    }
    public List<AddonOperation> operations() {
        Map<String, Object> input = Map.of("type", "object", "properties", Map.of(), "additionalProperties", false);
        return List.of(
                new AddonOperation("deviceEngine.status", "Состояние Device Engine", "Состояние сессий мониторинга", "read", input, p -> registry.status()),
                new AddonOperation("deviceEngine.devices", "Устройства симулятора", "Устройства только из общего кэша Engine", "read", input, p -> {
                    var snapshot = registry.snapshot(); return Map.of("engineEpoch", snapshot.get("engineEpoch"), "revision", snapshot.get("revision"), "devices", snapshot.get("devices")); }),
                new AddonOperation("deviceEngine.snapshot", "Снимок телеметрии", "Общий снимок с источником, качеством и возрастом полей", "read", input, p -> registry.snapshot()));
    }
    public List<AddonService> services() {
        return List.of(new AddonService("telemetry", 1, java.util.Set.of("status", "snapshot"), (operation, input) -> {
            if (!input.isEmpty()) throw new IllegalArgumentException("No parameters expected");
            return switch (operation) {
                case "status" -> registry.status(); case "snapshot" -> registry.snapshot();
                default -> throw new IllegalArgumentException("Unknown read operation");
            };
        }, registry::subscribe), new AddonService("monitoring", 1, java.util.Set.of("targets"), (operation, input) -> {
            if (!input.isEmpty()) throw new IllegalArgumentException("No parameters expected");
            var targets = new java.util.ArrayList<Map<String,Object>>();
            if (hasFixture()) targets.add(Map.of("id", "fixture:controller-1", "label", "Симулятор контроллера",
                    "deviceId", "sim:fixture:controller-1", "adapterId", "fixture-adapter", "sourceKind", "simulation"));
            if (configured != null) targets.addAll(configured.publicViews());
            var result = new java.util.LinkedHashMap<String,Object>(); result.put("targets", List.copyOf(targets));
            if (configured != null && configured.error() != null) result.put("configurationError", configured.error());
            return result;
        }, registry::subscribe, input -> {
            // Only catalogue IDs, never endpoints/credentials from UI or inferred diagram IPs.
            if (input.size()!=1 || !(input.get("targetId") instanceof String id)) throw new IllegalArgumentException("Unknown monitoring target");
            if (id.equals("fixture:controller-1")) return startSimulation();
            synchronized(this) { if (closed || configured==null) throw new IllegalStateException("Engine closed"); return configured.acquire(id,registry); }
        }));
    }
    public void open(Window owner) {
        if (!SwingUtilities.isEventDispatchThread()) { SwingUtilities.invokeLater(() -> open(owner)); return; }
        if (closed) return;
        if (window == null || !window.isDisplayable()) window = new EngineWindow(owner, this);
        window.setVisible(true); window.toFront();
    }
    public void close() throws Exception {
        synchronized (this) { if (closed) return; closed = true; }
        try { registry.close(); }
        finally {
            try {
                Runnable dispose = () -> { if (window != null) { window.dispose(); window = null; } };
                if (SwingUtilities.isEventDispatchThread()) dispose.run(); else SwingUtilities.invokeAndWait(dispose);
            } finally {
                synchronized (this) { factory = null; resources = List.of();
                    if (configured != null) { configured.close(); configured = null; }
                    if (adapterLoader != null) { try { adapterLoader.close(); } finally { adapterLoader = null; } } }
            }
        }
    }
}
