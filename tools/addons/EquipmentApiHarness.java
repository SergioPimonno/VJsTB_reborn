import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.vjstb.ledscheme.AppInfo;
import com.vjstb.ledscheme.addon.AddonManager;
import com.vjstb.ledscheme.api.ApiScope;
import com.vjstb.ledscheme.api.ApiSettings;
import com.vjstb.ledscheme.api.ExternalApi;
import com.vjstb.ledscheme.service.AppModel;
import com.vjstb.ledscheme.service.Modules;
import com.vjstb.ledscheme.store.WorkspaceStore;
import java.nio.channels.FileChannel;
import java.nio.channels.FileLock;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.security.SecureRandom;
import java.time.Instant;
import java.util.Base64;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * A persistent, isolated HTTP/MCP host for manually exercising the real equipment addon.
 * Compile against testbuild/ave-tb-equipment-api-test.jar only; the addon is loaded from its own directory.
 * This runner does not import a snapshot, select equipment, answer questions, or open an existing AVE project.
 *
 * <p>Arguments: --addon-dir PATH --data-dir PATH [--port 0]. Use a new, dedicated data directory, outside
 * any running application. Its marker and file lock allow reuse while rejecting accidental shared application data.
 * The ready endpoint.json contains the URL and tokenFile path, never the token itself. Create stop.request in
 * that directory to request graceful shutdown; Ctrl+C also closes the HTTP server and addon loader.
 */
public final class EquipmentApiHarness {
    private static final ObjectMapper JSON = new ObjectMapper();
    private static final String MARKER = ".equipment-api-harness";

    public static void main(String[] args) {
        int result = 0;
        try {
            run(args);
        } catch (Exception error) {
            System.err.println("Equipment API harness: " + error.getMessage());
            result = 1;
        }
        // AppModel owns Swing timers even without a window. This process belongs only to this harness.
        System.exit(result);
    }

    private static void run(String[] args) throws Exception {
        Map<String, String> options = options(args);
        Path addons = Path.of(required(options, "--addon-dir")).toAbsolutePath().normalize();
        Path data = Path.of(required(options, "--data-dir")).toAbsolutePath().normalize();
        int port = Integer.parseInt(options.getOrDefault("--port", "0"));
        if (port < 0 || port > 65535) throw new IllegalArgumentException("Port must be 0..65535");
        if (!Files.isDirectory(addons)) throw new IllegalArgumentException("Addon directory does not exist: " + addons);
        prepareDirectory(data);

        try (FileChannel channel = FileChannel.open(data.resolve("harness.lock"),
                StandardOpenOption.CREATE, StandardOpenOption.WRITE);
             FileLock lock = channel.tryLock()) {
            if (lock == null) throw new IllegalStateException("This harness data directory is already in use");
            runLocked(addons, data, port);
        }
    }

    private static void runLocked(Path addons, Path data, int port) throws Exception {
        System.setProperty("java.awt.headless", "true");
        System.setProperty("ave.app", data.resolve("application").toString());
        System.setProperty("ave.data", data.resolve("host-data").toString());
        System.setProperty("ave.addons.dir", addons.toString());
        System.setProperty("ave.addons.dataDir", data.resolve("addon-data").toString());
        System.clearProperty("ave.addons.disabled");
        Modules.reload();

        Path endpointFile = data.resolve("endpoint.json");
        Path tokenFile = data.resolve("token.txt");
        Path stopFile = data.resolve("stop.request");
        // Only fixed lifecycle files in a marker-verified, exclusively locked harness directory are replaced.
        Files.deleteIfExists(endpointFile);
        Files.deleteIfExists(tokenFile);
        Files.deleteIfExists(stopFile);

        AppModel model = new AppModel(new WorkspaceStore(data.resolve("workspace.json").toFile()));
        AddonManager manager = AddonManager.forModel(model);
        ExternalApi api = null;
        Thread shutdown = null;
        AtomicBoolean cleaned = new AtomicBoolean();
        try {
            if (manager.installed().stream().noneMatch(addon -> "company_equipment".equals(addon.id()))) {
                throw new IllegalStateException("company_equipment was not loaded: " + manager.problems());
            }
            ApiSettings settings = new ApiSettings(data.resolve("api-settings.json").toFile());
            byte[] random = new byte[32];
            new SecureRandom().nextBytes(random);
            String token = "ave_" + Base64.getUrlEncoder().withoutPadding().encodeToString(random);
            settings.addEphemeral("equipment-harness", token,
                    EnumSet.of(ApiScope.READ, ApiScope.WRITE, ApiScope.EXPORT));
            api = new ExternalApi(model, settings, true);
            if (!api.start(port)) throw new IllegalStateException(api.lastError());
            ExternalApi runningApi = api;
            shutdown = new Thread(() -> cleanup(runningApi, manager, endpointFile, tokenFile, cleaned),
                    "equipment-harness-shutdown");
            Runtime.getRuntime().addShutdownHook(shutdown);

            Files.writeString(tokenFile, token + System.lineSeparator(), StandardOpenOption.CREATE_NEW);
            ObjectNode endpoint = JSON.createObjectNode();
            endpoint.put("url", api.baseUrl());
            endpoint.put("mcpUrl", api.baseUrl() + "mcp");
            endpoint.put("appVersion", AppInfo.VERSION);
            endpoint.put("startedAt", Instant.now().toString());
            endpoint.put("dataDirectory", data.toString());
            endpoint.put("tokenFile", tokenFile.toString());
            endpoint.put("stopFile", stopFile.toString());
            endpoint.put("isolated", true);
            endpoint.putArray("scopes").add("read").add("write").add("export");
            var installed = endpoint.putArray("addons");
            for (var addon : manager.installed()) installed.addObject().put("id", addon.id()).put("title", addon.title());
            JSON.writerWithDefaultPrettyPrinter().writeValue(endpointFile.toFile(), endpoint);
            System.out.println("Equipment API ready: " + api.baseUrl());
            System.out.println("Endpoint: " + endpointFile);
            System.out.println("Token file: " + tokenFile);
            System.out.println("Graceful shutdown: create " + stopFile);
            System.out.flush();
            while (!Files.exists(stopFile)) Thread.sleep(250);
            System.out.println("Equipment API stopping");
        } finally {
            cleanup(api, manager, endpointFile, tokenFile, cleaned);
            if (shutdown != null) {
                try { Runtime.getRuntime().removeShutdownHook(shutdown); }
                catch (IllegalStateException ignored) { /* JVM is already shutting down. */ }
            }
        }
    }

    private static void cleanup(ExternalApi api, AddonManager manager, Path endpoint, Path token,
                                AtomicBoolean cleaned) {
        if (!cleaned.compareAndSet(false, true)) return;
        if (api != null) api.stop();
        manager.close();
        for (Path file : new Path[] {endpoint, token}) {
            try { Files.deleteIfExists(file); }
            catch (Exception error) { System.err.println("Could not remove lifecycle file: " + file); }
        }
    }

    private static void prepareDirectory(Path data) throws Exception {
        Files.createDirectories(data);
        Path marker = data.resolve(MARKER);
        if (Files.exists(marker)) {
            if (!"EquipmentApiHarness v1".equals(Files.readString(marker).trim())) {
                throw new IllegalArgumentException("Unrecognized harness marker: " + marker);
            }
            return;
        }
        try (var entries = Files.list(data)) {
            if (entries.findAny().isPresent()) {
                throw new IllegalArgumentException("Use an empty, dedicated harness data directory: " + data);
            }
        }
        Files.writeString(marker, "EquipmentApiHarness v1\n", StandardOpenOption.CREATE_NEW);
    }

    private static Map<String, String> options(String[] args) {
        Map<String, String> result = new HashMap<>();
        for (int i = 0; i < args.length; i += 2) {
            if (i + 1 == args.length || !(args[i].equals("--addon-dir") || args[i].equals("--data-dir")
                    || args[i].equals("--port")) || result.put(args[i], args[i + 1]) != null) {
                throw new IllegalArgumentException("Usage: EquipmentApiHarness --addon-dir PATH --data-dir PATH [--port 0]");
            }
        }
        return result;
    }

    private static String required(Map<String, String> options, String key) {
        String value = options.get(key);
        if (value == null || value.isBlank()) throw new IllegalArgumentException("Missing " + key);
        return value;
    }
}
