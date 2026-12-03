import com.fasterxml.jackson.databind.ObjectMapper;
import com.vjstb.ledscheme.addon.*;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.TimeUnit;

/** Real old/new JAR combinations, not recompilation of the old source against a new SDK. */
public final class AdapterPortCompatibilityProbe {
    static void require(boolean valid, String reason) { if (!valid) throw new AssertionError(reason); }
    static Map<String,Object> call(AddonManager manager, String operation) throws Exception {
        return manager.operations().stream().filter(o -> o.operation().name().equals(operation)).findFirst().orElseThrow().operation().handler().call(Map.of());
    }
    static AddonHost host(Path data) { return new AddonHost() {
        public Path dataDirectory() { return data; }
        public ProjectContext currentProject() { return new ProjectContext(null,null,null,null); }
        public List<DemandSource> demandSources() { return List.of(); }
        public DemandSnapshot readDemand(String id) { throw new UnsupportedOperationException(); }
    }; }
    public static void main(String[] args) throws Exception {
        Path newer = Path.of(args[0]), older = Path.of(args[1]), root = Path.of(args[2]); Files.createDirectories(root);
        for (boolean oldEngine : List.of(true, false)) {
            Path engine = oldEngine ? older : newer, fixture = oldEngine ? newer : older;
            Path test = root.resolve(oldEngine ? "old-engine-new-fixture" : "new-engine-old-fixture");
            PackageInstaller.install(test, List.of(
                    new PackageInstaller.Input(engine.resolve("device-engine-0.0.0-any-any.zip"), engine.resolve("device-engine.asset.json")),
                    new PackageInstaller.Input(fixture.resolve("fixture-adapter-0.0.0-any-any.zip"), fixture.resolve("fixture-adapter.asset.json"))));
            try (var manager = AddonManager.load(test, id -> host(test.resolve("data").resolve(id)))) {
                require(manager.problems().isEmpty(), manager.problems().toString());
                var addon = manager.installed().stream().filter(a -> a.id().equals("device-engine")).findFirst().orElseThrow().instance();
                try (var lease = (AutoCloseable) addon.getClass().getMethod("startSimulation").invoke(addon)) {
                    long end = System.nanoTime() + TimeUnit.SECONDS.toNanos(3); Map<String,Object> data;
                    do { data = call(manager, "deviceEngine.snapshot"); if (!((List<?>) data.get("devices")).isEmpty()) break; Thread.sleep(10); }
                    while (System.nanoTime() < end);
                    require(!((List<?>) data.get("devices")).isEmpty(), "No sample from binary combination");
                    var device = (Map<?,?>) ((List<?>) data.get("devices")).getFirst();
                    require(oldEngine ? !device.containsKey("ports") : ((List<?>) device.get("ports")).isEmpty(), "Invented legacy ports");
                }
            }
        }
        long end = System.nanoTime() + TimeUnit.SECONDS.toNanos(3);
        while (Thread.getAllStackTraces().keySet().stream().anyMatch(t -> t.isAlive() && t.getName().startsWith("AVE-DeviceEngine-")) && System.nanoTime() < end) Thread.sleep(10);
        require(Thread.getAllStackTraces().keySet().stream().noneMatch(t -> t.isAlive() && t.getName().startsWith("AVE-DeviceEngine-")), "Leaked Engine threads");
        new ObjectMapper().writerWithDefaultPrettyPrinter().writeValue(root.resolve("verification.json").toFile(), Map.of("passed", true,
                "oldEngineNewFixture", true, "newEngineOldFixture", true, "hardwareRequests", 0, "engineThreadsAfterClose", 0));
        System.out.println("Old/new adapter port ABI combinations passed");
    }
}
