import com.fasterxml.jackson.databind.ObjectMapper;
import com.vjstb.ledscheme.addon.*;
import java.nio.file.*;
import java.util.*;
import java.util.jar.*;
import java.util.concurrent.TimeUnit;
import javax.tools.ToolProvider;

/** Host-only acceptance: Engine and consumer have different private loaders.
 * Uses a local fixture; no UI windows, discovery or hardware requests. */
public final class AddonReadServicesProbe {
    static void require(boolean value, String reason) { if (!value) throw new AssertionError(reason); }
    static long threads(String prefix) { return Thread.getAllStackTraces().keySet().stream()
            .filter(t -> t.isAlive() && t.getName().startsWith(prefix)).count(); }
    static void await(java.util.function.BooleanSupplier check) throws Exception {
        long end = System.nanoTime() + TimeUnit.SECONDS.toNanos(4);
        while (!check.getAsBoolean() && System.nanoTime() < end) Thread.sleep(10);
        require(check.getAsBoolean(), "Transition timeout");
    }
    static AddonHost host(Path data) { return new AddonHost() {
        public Path dataDirectory() { return data; }
        public ProjectContext currentProject() { return new ProjectContext(null, null, null, null); }
        public List<DemandSource> demandSources() { return List.of(); }
        public DemandSnapshot readDemand(String id) { throw new UnsupportedOperationException(); }
    }; }
    static Map<String,Object> call(AddonManager manager, String name) throws Exception {
        return manager.operations().stream().filter(op -> op.operation().name().equals(name)).findFirst().orElseThrow().operation().handler().call(Map.of());
    }
    static void consumer(Path root, Path jar) throws Exception {
        Files.createDirectories(root); Path source = root.resolve("ReadConsumer.java");
        Files.writeString(source, """
                package externalconsumer;
                import com.vjstb.ledscheme.addon.*;
                import java.util.*;
                public final class ReadConsumer implements AveAddon {
                    private AddonServices services; private AddonServices.Handle handle;
                    private final java.util.concurrent.atomic.AtomicInteger notifications = new java.util.concurrent.atomic.AtomicInteger();
                    public String id() { return "read-consumer"; }
                    public String title() { return "Read consumer fixture"; }
                    public int apiVersion() { return API_VERSION; }
                    public void open(java.awt.Window owner) { }
                    public void initialize(AddonHost host) { services = host.addonServices().orElseThrow(); }
                    public synchronized Map<String,Object> read() throws Exception {
                        if (handle == null) {
                            handle = services.open("device-engine", "telemetry", 1);
                            handle.subscribe(notifications::incrementAndGet);
                        }
                        return handle.read("snapshot", Map.of()).toCompletableFuture().get(3, java.util.concurrent.TimeUnit.SECONDS);
                    }
                    public List<AddonOperation> operations() {
                        return List.of(new AddonOperation("consumer.snapshot", "Snapshot", "Fixture", "read", Map.of(), p -> read()),
                            new AddonOperation("consumer.notifications", "Count", "Fixture", "read", Map.of(), p -> Map.of("count", notifications.get())));
                    }
                }
                """);
        require(ToolProvider.getSystemJavaCompiler().run(null, null, null, "-encoding", "UTF-8", "-cp", System.getProperty("java.class.path"),
                "-d", root.toString(), source.toString()) == 0, "Consumer compilation");
        try (var out = new JarOutputStream(Files.newOutputStream(jar))) {
            out.putNextEntry(new JarEntry("externalconsumer/ReadConsumer.class")); Files.copy(root.resolve("externalconsumer/ReadConsumer.class"), out); out.closeEntry();
            out.putNextEntry(new JarEntry("META-INF/services/" + AveAddon.class.getName()));
            out.write("externalconsumer.ReadConsumer\n".getBytes(java.nio.charset.StandardCharsets.UTF_8)); out.closeEntry();
        }
    }
    public static void main(String[] args) throws Exception {
        Path packages = Path.of(args[0]).toAbsolutePath(), run = Path.of(args[1]).toAbsolutePath();
        Files.createDirectories(run); Path addons = run.resolve("addons");
        System.setProperty("ave.app", run.resolve("app").toString()); System.setProperty("ave.data", run.resolve("data").toString());
        PackageInstaller.main(new String[]{addons.toString(), "install", packages.resolve("device-engine-0.0.0-any-any.zip").toString(),
                packages.resolve("device-engine.asset.json").toString(), packages.resolve("fixture-adapter-0.0.0-any-any.zip").toString(),
                packages.resolve("fixture-adapter.asset.json").toString()});
        consumer(run.resolve("consumer-build"), addons.resolve("consumer.jar"));
        var proof = new LinkedHashMap<String,Object>();
        try (var manager = AddonManager.load(addons, id -> host(run.resolve("data").resolve(id)))) {
            require(manager.problems().isEmpty(), manager.problems().toString());
            require(threads("AVE-DeviceEngine-") == 0 && threads("AVE-AddonServices-") == 0, "Load starts workers");
            var engine = manager.installed().stream().filter(a -> a.id().equals("device-engine")).findFirst().orElseThrow().instance();
            var reader = manager.installed().stream().filter(a -> a.id().equals("read-consumer")).findFirst().orElseThrow().instance();
            require(engine.getClass().getClassLoader() != reader.getClass().getClassLoader(), "Shared private loader");
            for (int i = 0; i < 100; i++) require(((List<?>) call(manager, "consumer.snapshot").get("devices")).isEmpty(), "Read started collection");
            require(threads("AVE-DeviceEngine-") == 0, "Read creates Engine threads");
            try (var lease = (AutoCloseable) engine.getClass().getMethod("startSimulation").invoke(engine)) {
                await(() -> { try { return !((List<?>) call(manager, "consumer.snapshot").get("devices")).isEmpty(); }
                    catch (Exception e) { throw new RuntimeException(e); } });
                await(() -> { try { return ((Number) call(manager, "consumer.notifications").get("count")).intValue() > 0; }
                    catch (Exception e) { throw new RuntimeException(e); } });
                await(() -> { try { return new ObjectMapper().valueToTree(call(manager, "consumer.snapshot"))
                        .path("devices").path(0).path("fields").path("port.1.backupReady").path("value").isBoolean(); }
                    catch (Exception e) { throw new RuntimeException(e); } });
                var status = call(manager, "deviceEngine.status");
                require(((Number) status.get("consumerCount")).intValue() == 1, "Reader acquired extra collector lease");
                require(threads("AVE-DeviceEngine-") == 2, "Duplicate poller");
                var snapshot = call(manager, "consumer.snapshot");
                var json = new ObjectMapper().valueToTree(snapshot);
                require(json.path("devices").path(0).path("fields").path("port.1.traffic").path("value").isNull(), "Unknown coerced");
                require(json.path("devices").path(0).path("fields").path("port.1.backupReady").path("value").isBoolean(), "False lost");
                proof.put("sharedCollector", status); proof.put("snapshot", snapshot);
            }
            await(() -> threads("AVE-DeviceEngine-") == 0);
            var direct = call(manager, "deviceEngine.snapshot"); var remote = call(manager, "consumer.snapshot");
            require(direct.get("revision").equals(remote.get("revision")) && direct.get("engineEpoch").equals(remote.get("engineEpoch")), "Different cache revision");
            require(manager.disable("device-engine"), "Engine close");
            try { call(manager, "consumer.snapshot"); throw new AssertionError("Retained service is active"); }
            catch (java.util.concurrent.ExecutionException expected) {
                require(expected.getCause() instanceof AddonException e && e.code().equals("service_unavailable"), "Wrong revoke error");
            }
            require(manager.disable("read-consumer"), "Consumer close");
        }
        await(() -> threads("AVE-DeviceEngine-") == 0 && threads("AVE-AddonServices-") == 0);
        Files.move(addons.resolve("consumer.jar"), run.resolve("consumer-closed.jar"));
        proof.put("passed", true); proof.put("idleReads", 100); proof.put("privateLoaders", true); proof.put("threadsAfterClose", 0);
        new ObjectMapper().writerWithDefaultPrettyPrinter().writeValue(run.resolve("verification.json").toFile(), proof);
        System.out.println("Addon read services packaged probe passed");
    }
}
