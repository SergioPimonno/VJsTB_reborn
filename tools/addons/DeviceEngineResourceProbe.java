import com.fasterxml.jackson.databind.ObjectMapper;
import com.vjstb.ledscheme.addon.*;
import java.lang.management.ManagementFactory;
import java.nio.file.*;
import java.util.*;

/** Host-only resource harness. No UI, HTTP server or vendor device connections.
 * Installation runs in a separate JVM and is excluded from startup measurements. */
public final class DeviceEngineResourceProbe {
    private static final ObjectMapper JSON = new ObjectMapper();
    private static final com.sun.management.OperatingSystemMXBean OS =
            (com.sun.management.OperatingSystemMXBean) ManagementFactory.getOperatingSystemMXBean();
    private static Set<Long> baselineChildren = Set.of();
    private static void require(boolean value, String message) {
        if (!value) throw new AssertionError(message);
    }
    private static long engineThreads() {
        var bean = ManagementFactory.getThreadMXBean();
        return Arrays.stream(bean.getThreadInfo(bean.getAllThreadIds()))
                .filter(t -> t != null && t.getThreadName().startsWith("AVE-DeviceEngine-")).count();
    }
    private static AddonHost host(Path data) {
        return new AddonHost() {
            public Path dataDirectory() { return data; }
            public ProjectContext currentProject() { return new ProjectContext(null, null, null, null); }
            public List<DemandSource> demandSources() { return List.of(); }
            public DemandSnapshot readDemand(String id) { throw new UnsupportedOperationException(); }
        };
    }
    private static void emit(String event, Map<String, Object> values) throws Exception {
        var result = new LinkedHashMap<String, Object>(); result.put("event", event); result.putAll(values);
        System.out.println(JSON.writeValueAsString(result)); System.out.flush();
    }
    private static Map<String, Object> resources(boolean inspectProcesses) {
        var result = new LinkedHashMap<String, Object>(Map.of("monotonicNanos", System.nanoTime(), "processCpuNanos", OS.getProcessCpuTime(),
                "heapUsedBytes", ManagementFactory.getMemoryMXBean().getHeapMemoryUsage().getUsed(),
                "engineThreads", engineThreads(), "jvmThreads", ManagementFactory.getThreadMXBean().getThreadCount()));
        if (inspectProcesses) {
            // Enumerating the Windows process tree is expensive. Do it outside the CPU window.
            var children = ProcessHandle.current().children().toList();
            result.put("childProcesses", children.size());
            result.put("newChildProcesses", children.stream().filter(p -> !baselineChildren.contains(p.pid())).count());
            result.put("childCommands", children.stream().map(p -> p.info().command().orElse("unknown")).toList());
        }
        return result;
    }
    private static Map<String, Object> snapshot(AddonManager manager) throws Exception {
        return manager.operations().stream().filter(o -> o.operation().name().equals("deviceEngine.snapshot"))
                .findFirst().orElseThrow().operation().handler().call(Map.of());
    }
    private static void awaitSample(AddonManager manager) throws Exception {
        long end = System.nanoTime() + 5_000_000_000L;
        while (((List<?>) snapshot(manager).get("devices")).isEmpty() && System.nanoTime() < end) Thread.sleep(10);
        require(!((List<?>) snapshot(manager).get("devices")).isEmpty(), "Fixture produced no sample");
    }
    public static void main(String[] args) throws Exception {
        require(args.length == 5, "mode run-directory packages-directory warm-ms sample-ms");
        String mode = args[0]; Path run = Path.of(args[1]).toAbsolutePath(), packages = Path.of(args[2]).toAbsolutePath();
        require(Set.of("prepare", "prepare-disabled", "absent", "disabled", "idle", "running", "stopped").contains(mode), "Invalid mode");
        long warmMs = Long.parseLong(args[3]), sampleMs = Long.parseLong(args[4]);
        require(warmMs >= 0 && sampleMs >= 1000, "Invalid sampling duration");
        Files.createDirectories(run);
        System.setProperty("ave.app", run.resolve("app").toString());
        System.setProperty("ave.data", run.resolve("data").toString());
        Path addons = run.resolve("addons");
        if (mode.startsWith("prepare")) {
            PackageInstaller.install(addons, List.of(
                    new PackageInstaller.Input(packages.resolve("device-engine-0.0.0-any-any.zip"), packages.resolve("device-engine.asset.json")),
                    new PackageInstaller.Input(packages.resolve("fixture-adapter-0.0.0-any-any.zip"), packages.resolve("fixture-adapter.asset.json"))));
            if (mode.equals("prepare-disabled")) PackageInstaller.select(addons, "device-engine", false, true);
            emit("prepared", Map.of("mode", mode)); return;
        }
        // Host classpath must remain independent of optional SPI and adapter classes.
        for (String name : List.of("com.vjstb.ledscheme.deviceengine.DeviceEngineAddon",
                "com.vjstb.ledscheme.deviceengine.spi.DeviceAdapterFactory",
                "com.vjstb.ledscheme.devicefixture.FixtureAdapterFactory")) {
            try { Class.forName(name); throw new AssertionError("Optional class in host: " + name); }
            catch (ClassNotFoundException expected) { }
        }
        boolean installed = Set.of("idle", "running", "stopped").contains(mode);
        // Windows java.exe may already own conhost.exe even with CREATE_NO_WINDOW.
        // Retain raw counts/commands and detect additions after addon loading.
        baselineChildren = ProcessHandle.current().children().map(ProcessHandle::pid).collect(java.util.stream.Collectors.toSet());
        long loadStart = System.nanoTime();
        try (AddonManager manager = AddonManager.load(addons, id -> host(run.resolve("addon-data").resolve(id)))) {
            long loadNanos = System.nanoTime() - loadStart;
            require(manager.problems().isEmpty(), manager.problems().toString());
            require(manager.installed().size() == (installed ? 1 : 0), "Wrong provider count");
            require(manager.operations().size() == (installed ? 3 : 0), "Wrong operations count");
            require(manager.uiInstalled().size() == (installed ? 1 : 0), "Wrong UI registration count");
            require(engineThreads() == 0, "Idle Engine started threads");
            Object engine = null;
            if (mode.equals("running") || mode.equals("stopped")) {
                Object addon = manager.installed().getFirst().instance();
                engine = addon.getClass().getMethod("engine").invoke(addon);
                Object factory = addon.getClass().getMethod("fixture").invoke(addon);
                Class<?> spi = Class.forName("com.vjstb.ledscheme.deviceengine.spi.DeviceAdapterFactory", false, addon.getClass().getClassLoader());
                engine.getClass().getMethod("start", spi).invoke(engine, factory);
                awaitSample(manager);
                if (mode.equals("stopped")) engine.getClass().getMethod("stop").invoke(engine);
            }
            emit("ready", Map.of("mode", mode, "managerLoadMs", loadNanos / 1e6,
                    "javaVersion", System.getProperty("java.version"), "vmArgs", ManagementFactory.getRuntimeMXBean().getInputArguments(),
                    "resources", resources(true)));
            Thread.sleep(warmMs);
            long cpuBefore = OS.getProcessCpuTime(), start = System.nanoTime();
            long expectedThreads = mode.equals("running") ? 2 : 0;
            emit("sampleStart", resources(false));
            do {
                Thread.sleep(Math.min(500, sampleMs));
                Map<String, Object> current = resources(false);
                require(((Number) current.get("engineThreads")).longValue() == expectedThreads, "Unexpected Engine threads");
                emit("sample", current);
            } while (System.nanoTime() - start < sampleMs * 1_000_000L);
            long elapsed = System.nanoTime() - start, cpu = OS.getProcessCpuTime() - cpuBefore;
            require(cpu >= 0, "Process CPU accounting unavailable");
            var afterSample = resources(true);
            require(((Number) afterSample.get("newChildProcesses")).longValue() == 0, "Addon started a child process");
            emit("measured", Map.of("wallMs", elapsed / 1e6, "processCpuMs", cpu / 1e6,
                    "processCpuPercentOneCore", 100.0 * cpu / elapsed, "includesHarness", true,
                    "resourcesAfterSample", afterSample));
            // Parent acknowledges after reading the final sample's Windows counters.
            // Prevents racing process exit without adding a guessed sleep to the measurement.
            require(System.in.read() >= 0, "Measurement parent disconnected");
        }
        require(engineThreads() == 0, "Engine thread leak after close");
        emit("closed", resources(true));
    }
}
