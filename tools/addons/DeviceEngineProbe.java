import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.vjstb.ledscheme.addon.*;
import com.vjstb.ledscheme.api.*;
import com.vjstb.ledscheme.api.ops.AddonOps;
import com.vjstb.ledscheme.service.AppModel;
import com.vjstb.ledscheme.store.WorkspaceStore;
import java.lang.management.ManagementFactory;
import java.net.URI;
import java.net.http.*;
import java.nio.file.*;
import java.time.Instant;
import java.util.*;
import java.util.concurrent.TimeUnit;

/** Host-only acceptance probe: real separately packaged JARs, loopback HTTP/MCP,
 * no hardware, and leak checks before JVM termination. Reflection is confined to
 * this test harness so the host cannot accidentally compile against Engine SPI. */
public final class DeviceEngineProbe {
    static final ObjectMapper JSON = new ObjectMapper();
    static Map<String, Object> call(AddonManager manager, String name) throws Exception {
        return manager.operations().stream().filter(op -> op.operation().name().equals(name)).findFirst().orElseThrow().operation().handler().call(Map.of());
    }
    static void require(boolean value, String reason) { if (!value) throw new AssertionError(reason); }
    static long threads() { return Thread.getAllStackTraces().keySet().stream()
            .filter(t -> t.isAlive() && t.getName().startsWith("AVE-DeviceEngine-")).count(); }
    static AddonHost host(Path data) { return new AddonHost() {
        public Path dataDirectory() { return data; }
        public ProjectContext currentProject() { return new ProjectContext(null, null, null, null); }
        public List<DemandSource> demandSources() { return List.of(); }
        public DemandSnapshot readDemand(String id) { throw new UnsupportedOperationException(); }
    }; }
    static void absent(String name) throws Exception {
        try { Class.forName(name); throw new AssertionError("Optional class in host: " + name); }
        catch (ClassNotFoundException expected) { }
    }
    static void await(java.util.function.BooleanSupplier check) throws Exception {
        long end = System.nanoTime() + TimeUnit.SECONDS.toNanos(4);
        while (!check.getAsBoolean() && System.nanoTime() < end) Thread.sleep(5);
        require(check.getAsBoolean(), "Transition timeout");
    }
    static HttpResponse<String> post(HttpClient client, String url, String token, String body) throws Exception {
        var builder = HttpRequest.newBuilder(URI.create(url)).header("Content-Type", "application/json");
        if (token != null) builder.header("Authorization", "Bearer " + token);
        return client.send(builder.POST(HttpRequest.BodyPublishers.ofString(body)).build(), HttpResponse.BodyHandlers.ofString());
    }
    public static void main(String[] args) throws Exception {
        Path packages = Path.of(args[0]).toAbsolutePath(), run = Path.of(args[1]).toAbsolutePath();
        Files.createDirectories(run); Path addons = run.resolve("addons");
        System.setProperty("ave.app", run.resolve("app").toString()); System.setProperty("ave.data", run.resolve("host-data").toString());
        absent("com.vjstb.ledscheme.deviceengine.DeviceEngineAddon");
        absent("com.vjstb.ledscheme.deviceengine.spi.DeviceAdapterFactory");
        absent("com.vjstb.ledscheme.devicefixture.FixtureAdapterFactory");
        Map<String, Object> report = new LinkedHashMap<>(); report.put("at", Instant.now().toString());
        try (var empty = AddonManager.load(run.resolve("absent"), id -> host(run.resolve(id)))) {
            var registry = ExternalApi.defaultRegistry(); AddonOps.bind(registry, empty);
            require(empty.uiInstalled().isEmpty() && !registry.contains("deviceEngine.snapshot") && threads() == 0, "Absent module has contributions");
        }
        report.put("absentModuleHasNoClassesUiApiThreads", true);
        PackageInstaller.install(addons, List.of(
                new PackageInstaller.Input(packages.resolve("device-engine-0.0.0-any-any.zip"), packages.resolve("device-engine.asset.json")),
                new PackageInstaller.Input(packages.resolve("fixture-adapter-0.0.0-any-any.zip"), packages.resolve("fixture-adapter.asset.json"))));
        var model = new AppModel(new WorkspaceStore(run.resolve("workspace.json").toFile()));
        long heapBefore = ManagementFactory.getMemoryMXBean().getHeapMemoryUsage().getUsed();
        Path engineJar;
        try (var manager = AddonManager.load(addons, id -> host(run.resolve("addon-data").resolve(id)))) {
            require(manager.problems().isEmpty(), manager.problems().toString()); require(manager.installed().size() == 1, "Engine not loaded");
            require(manager.operations().size() == 3 && manager.uiInstalled().size() == 1, "Unexpected contributions");
            require(threads() == 0, "Installed idle module starts threads");
            Object addon = manager.installed().getFirst().instance(); engineJar = manager.installed().getFirst().jar();
            Object factory = addon.getClass().getMethod("fixture").invoke(addon);
            Class<?> spi = Class.forName("com.vjstb.ledscheme.deviceengine.spi.DeviceAdapterFactory", false, addon.getClass().getClassLoader());
            require(factory.getClass().getClassLoader() != addon.getClass().getClassLoader(), "Adapter is not separate");
            require(spi.getClassLoader() == addon.getClass().getClassLoader(), "SPI is not owned by Engine");
            var registry = ExternalApi.defaultRegistry(); AddonOps.bind(registry, manager);
            var runtime = new ApiRuntime(model, registry); ApiSettings settings = new ApiSettings(run.resolve("api.json").toFile());
            String token = settings.createToken("local-fixture-read", EnumSet.of(ApiScope.READ)).token();
            var server = new HttpApiServer(runtime, settings, () -> ApiCapabilities.build(registry, true)); server.start(0);
            try (HttpClient http = HttpClient.newHttpClient()) {
                String base = "http://127.0.0.1:" + server.port() + "/api/v1/";
                require(post(http, base + "ops/deviceEngine.status", null, "{}").statusCode() == 401, "Anonymous request allowed");
                for (int i = 0; i < 10; i++) require(post(http, base + "ops/deviceEngine.snapshot", token, "{}").statusCode() == 200, "Read API failed");
                require(threads() == 0, "API starts collector");
                AutoCloseable lease = (AutoCloseable) addon.getClass().getMethod("startSimulation").invoke(addon);
                AutoCloseable secondLease = (AutoCloseable) addon.getClass().getMethod("startSimulation").invoke(addon);
                await(() -> { try { return !((List<?>) call(manager, "deviceEngine.snapshot").get("devices")).isEmpty(); } catch (Exception e) { throw new RuntimeException(e); } });
                long cpuBefore = ((com.sun.management.OperatingSystemMXBean) ManagementFactory.getOperatingSystemMXBean()).getProcessCpuTime();
                long timeBefore = System.nanoTime();
                boolean observed = false, stale = false, recovered = false; long maxThreads = 0;
                // Observe a complete fixture loss/recovery cycle, without network or device access.
                for (int i = 0; i < 160; i++) {
                    JsonNode snapshot = JSON.valueToTree(call(manager, "deviceEngine.snapshot"));
                    String quality = snapshot.path("devices").path(0).path("fields").path("port.1.link").path("quality").asText();
                    observed |= quality.equals("observed"); stale |= quality.equals("stale"); recovered |= stale && quality.equals("observed");
                    maxThreads = Math.max(maxThreads, threads());
                    if (recovered) break; Thread.sleep(100);
                }
                require(observed && stale && recovered, "Fixture loss/recovery not observed"); require(maxThreads == 2, "Unexpected collector thread count");
                long cpuNanos = ((com.sun.management.OperatingSystemMXBean) ManagementFactory.getOperatingSystemMXBean()).getProcessCpuTime() - cpuBefore;
                long elapsed = System.nanoTime() - timeBefore;
                report.put("monitoringSample", Map.of("wallMs", elapsed / 1_000_000, "processCpuMs", cpuNanos / 1_000_000,
                        "processCpuPercentOneCore", 100.0 * cpuNanos / elapsed, "engineThreads", maxThreads,
                        "heapUsedBytes", ManagementFactory.getMemoryMXBean().getHeapMemoryUsage().getUsed(), "heapUsedBeforeLoadBytes", heapBefore,
                        "includesHarnessAndHttp", true));
                lease.close();
                require(((Number) call(manager, "deviceEngine.status").get("consumerCount")).intValue() == 1 && threads() == 2,
                        "First consumer stopped the shared session");
                var runningResponse = post(http, base + "ops/deviceEngine.snapshot", token, "{}");
                JsonNode runningSnapshot = JSON.readTree(runningResponse.body()).path("result");
                var fields = runningSnapshot.path("devices").path(0).path("fields");
                require(fields.path("port.1.traffic").path("value").isNull(), "Unknown value was removed/coerced");
                require(fields.path("port.1.backupReady").path("value").isBoolean()
                        && !fields.path("port.1.backupReady").path("value").asBoolean(), "False was removed/coerced");
                JSON.writerWithDefaultPrettyPrinter().writeValue(run.resolve("snapshot-running-http.json").toFile(), runningSnapshot);
                secondLease.close(); await(() -> threads() == 0);
                var response = post(http, base + "ops/deviceEngine.snapshot", token, "{\"params\":{}}"); require(response.statusCode() == 200, response.body());
                JsonNode direct = JSON.valueToTree(call(manager, "deviceEngine.snapshot")); JsonNode httpSnapshot = JSON.readTree(response.body()).path("result");
                require(direct.path("engineEpoch").equals(httpSnapshot.path("engineEpoch")) && direct.path("revision").asLong() == httpSnapshot.path("revision").asLong(), "UI/cache/API differ: " + httpSnapshot);
                var mcpResponse = post(http, base + "mcp", token, "{\"jsonrpc\":\"2.0\",\"id\":1,\"method\":\"tools/call\",\"params\":{\"name\":\"deviceEngine_snapshot\",\"arguments\":{}}}");
                JsonNode mcp = JSON.readTree(mcpResponse.body()).path("result"); require(!mcp.path("isError").asBoolean(), mcp.toString());
                JsonNode mcpSnapshot = mcp.path("structuredContent").path("result");
                require(httpSnapshot.path("revision").equals(mcpSnapshot.path("revision")), "MCP/cache revision differs");
                require(mcpSnapshot.path("devices").isEmpty(), "Last released session retained in registry");
                JSON.writerWithDefaultPrettyPrinter().writeValue(run.resolve("snapshot-http.json").toFile(), httpSnapshot);
                JSON.writerWithDefaultPrettyPrinter().writeValue(run.resolve("snapshot-mcp.json").toFile(), mcpSnapshot);
                var retained = manager.operations().getFirst().operation(); require(manager.disable("device-engine"), "Stop failed");
                require(!registry.contains("deviceEngine.snapshot") && registry.contains("model.state") && manager.uiInstalled().isEmpty(), "Contributions retained");
                require(post(http, base + "ops/deviceEngine.snapshot", token, "{}").statusCode() == 404, "Stopped API remains available");
                try { retained.handler().call(Map.of()); throw new AssertionError("Retained handler accepted"); } catch (AddonException expected) { }
            } finally { server.stop(); }
        }
        require(threads() == 0, "Engine thread leak before JVM exit");
        // An open URLClassLoader prevents this Windows rename; restore immutable bytes immediately.
        Path moved = engineJar.resolveSibling("closed-probe.jar"); Files.move(engineJar, moved); Files.move(moved, engineJar);
        PackageInstaller.select(addons, "device-engine", false, true);
        try (var disabled = AddonManager.load(addons, id -> host(run.resolve(id)))) {
            require(disabled.installed().isEmpty() && disabled.operations().isEmpty() && threads() == 0, "Disabled generation starts code");
        }
        PackageInstaller.rollback(addons);
        try (var restored = AddonManager.load(addons, id -> host(run.resolve(id)))) { require(restored.installed().size() == 1, "Rollback failed"); }
        // Remove the closed test installation from the host's discovery directory,
        // retaining immutable evidence rather than deleting user data or packages.
        Path removed = run.resolve("removed-packages"); Files.move(addons, removed);
        try (var uninstalled = AddonManager.load(addons, id -> host(run.resolve(id)))) {
            require(uninstalled.installed().isEmpty() && uninstalled.operations().isEmpty()
                    && uninstalled.uiInstalled().isEmpty() && threads() == 0, "Removed module retained contributions");
        }
        report.put("removedInstallationHasNoUiApiThreads", true);
        if (args.length > 2) {
            Path legacy = Files.createDirectories(run.resolve("legacy")); Files.copy(Path.of(args[2]), legacy.resolve("company-equipment.jar"));
            try (var old = AddonManager.load(legacy, id -> host(run.resolve("legacy-data")))) {
                require(old.installed().stream().anyMatch(a -> a.id().equals("company_equipment")), "Old binary failed: " + old.problems());
                require(old.operations().stream().anyMatch(o -> o.operation().name().equals("equipment.context")), "Old binary operations missing");
            }
            report.put("legacyCompanyBinaryCompatible", true);
        }
        report.put("idleAndStoppedEngineThreads", 0); report.put("httpMcpNullAndRevisionVerified", true);
        report.put("observedStaleRecoveredVerified", true); report.put("disableRollbackAndJarReleaseVerified", true);
        JSON.writerWithDefaultPrettyPrinter().writeValue(run.resolve("verification.json").toFile(), report);
        System.out.println(JSON.writeValueAsString(report));
    }
}
