package com.vjstb.ledscheme.addon;

import com.vjstb.ledscheme.i18n.UiText;
import com.vjstb.ledscheme.service.AppModel;
import java.io.IOException;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Enumeration;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.ServiceConfigurationError;
import java.util.ServiceLoader;
import java.util.Set;
import java.util.WeakHashMap;
import java.util.function.Function;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * Loads one provider per installed JAR. An absent addon never contributes menu
 * entries or API operations; feature flags alone cannot install an extension.
 * Invalid or incompatible packages are reported without preventing AVE startup.
 * Installed JARs contain trusted application code and are not a security sandbox.
 */
public final class AddonManager implements AutoCloseable {
    private static final Logger LOG = Logger.getLogger(AddonManager.class.getName());
    private static final Map<AppModel, AddonManager> BY_MODEL = new WeakHashMap<>();
    private static final String SERVICE = "META-INF/services/" + AveAddon.class.getName();

    public record InstalledAddon(String id, String title, AveAddon instance, Path jar) { }
    public record RegisteredOperation(String addonId, AddonOperation operation) { }

    private final List<InstalledAddon> installed = new ArrayList<>();
    private final List<RegisteredOperation> operations = new ArrayList<>();
    private final List<String> problems = new ArrayList<>();
    private final List<URLClassLoader> loaders = new ArrayList<>();
    private volatile boolean closed;

    private AddonManager() { }

    /** The UI and the API use this same manager for one application model. */
    public static synchronized AddonManager forModel(AppModel model) {
        if (model == null) throw new IllegalArgumentException("AppModel is required");
        AddonManager existing = BY_MODEL.get(model);
        if (existing != null && !existing.closed) return existing;
        Path dataRoot = configuredPath("ave.addons.dataDir", "addon-data");
        AddonManager created = load(configuredPath("ave.addons.dir", "addons"),
                id -> new ModelAddonHost(model, dataRoot.resolve(id)), disabledIds());
        BY_MODEL.put(model, created);
        return created;
    }

    public static Path installationDirectory() { return configuredPath("ave.addons.dir", "addons"); }

    private static Path configuredPath(String property, String defaultDirectory) {
        String configured = System.getProperty(property);
        return configured != null && !configured.isBlank()
                ? Path.of(configured).toAbsolutePath().normalize()
                : Path.of(System.getProperty("user.home"), ".led-scheme", defaultDirectory).toAbsolutePath().normalize();
    }

    private static Set<String> disabledIds() {
        Set<String> disabled = new HashSet<>();
        Arrays.stream(System.getProperty("ave.addons.disabled", "").split(","))
                .map(String::trim).filter(s -> !s.isEmpty()).forEach(disabled::add);
        return disabled;
    }

    /** Explicit directory/host factory keeps package tests away from user settings. */
    public static AddonManager load(Path directory, Function<String, AddonHost> hosts) {
        return load(directory, hosts, Set.of());
    }

    public static AddonManager load(Path directory, Function<String, AddonHost> hosts, Set<String> disabled) {
        AddonManager manager = new AddonManager();
        if (!Files.exists(directory)) return manager;
        if (!Files.isDirectory(directory)) {
            manager.problem(directory, UiText.get("addonUpdates", "addon.directory"));
            return manager;
        }
        try (var files = Files.list(directory)) {
            for (Path jar : files.filter(Files::isRegularFile)
                    .filter(p -> p.getFileName().toString().toLowerCase(java.util.Locale.ROOT).endsWith(".jar"))
                    .sorted().toList()) {
                manager.loadJar(installedPayload(jar).toAbsolutePath().normalize(), hosts, disabled);
            }
        } catch (IOException | SecurityException failure) {
            manager.problem(directory, failure.getMessage());
        }
        return manager;
    }

    /** Windows can keep a running add-on locked across a second launch. The installer stages a
     * complete replacement beside it; both launches then select the same version. */
    private static Path installedPayload(Path jar) {
        Path pending = jar.resolveSibling(jar.getFileName() + ".pending");
        if (Files.isRegularFile(pending)) {
            try {
                Files.move(pending, jar, java.nio.file.StandardCopyOption.ATOMIC_MOVE,
                        java.nio.file.StandardCopyOption.REPLACE_EXISTING);
            } catch (IOException locked) {
                if (Files.isRegularFile(pending)) return pending;
            }
        }
        return jar;
    }

    private void loadJar(Path jar, Function<String, AddonHost> hosts, Set<String> disabled) {
        URLClassLoader loader = null;
        AveAddon addon = null;
        boolean retained = false;
        try {
            loader = new ProviderClassLoader(jar.toUri().toURL());
            var providers = ServiceLoader.load(AveAddon.class, loader).stream().toList();
            if (providers.size() != 1) throw new IllegalArgumentException(UiText.get("addonUpdates", "addon.providerCount"));
            var provider = providers.getFirst();
            if (provider.type().getClassLoader() != loader)
                throw new IllegalArgumentException(UiText.get("addonUpdates", "addon.providerLocation"));
            addon = provider.get();
            String id = addon.id();
            if (id == null || !id.matches("[a-z][a-z0-9_-]{0,63}"))
                throw new IllegalArgumentException(UiText.get("addonUpdates", "addon.invalidId"));
            if (disabled.contains(id)) return;
            if (addon.apiVersion() != AveAddon.API_VERSION)
                throw new IllegalArgumentException(UiText.get("addonUpdates", "addon.apiVersion",
                        addon.apiVersion(), AveAddon.API_VERSION));
            if (addon.title() == null || addon.title().isBlank())
                throw new IllegalArgumentException(UiText.get("addonUpdates", "addon.noTitle"));
            if (installed.stream().anyMatch(a -> a.id().equals(id)))
                throw new IllegalArgumentException(UiText.get("addonUpdates", "addon.duplicateId", id));
            addon.initialize(hosts.apply(id));
            List<AddonOperation> offered = List.copyOf(addon.operations());
            Set<String> names = new HashSet<>();
            operations.forEach(op -> names.add(op.operation().name()));
            for (AddonOperation op : offered) {
                if (!names.add(op.name())) throw new IllegalArgumentException(UiText.get("addonUpdates", "addon.duplicateOperation",
                        op.name()));
            }
            installed.add(new InstalledAddon(id, addon.title(), addon, jar));
            offered.forEach(op -> operations.add(new RegisteredOperation(id, op)));
            loaders.add(loader);
            retained = true;
        } catch (Exception | ServiceConfigurationError | LinkageError failure) {
            problem(jar, failure.getMessage() == null ? failure.getClass().getSimpleName() : failure.getMessage());
        } finally {
            if (!retained) {
                closeProvider(addon);
                if (loader != null) try { loader.close(); } catch (IOException ignored) { }
            }
        }
    }

    private void problem(Path file, String reason) {
        String message = file.getFileName() + ": " + reason;
        problems.add(message);
        LOG.warning(UiText.get("addonUpdates", "addon.loadFailed", message));
    }

    public List<InstalledAddon> installed() { return closed ? List.of() : List.copyOf(installed); }
    public List<RegisteredOperation> operations() { return closed ? List.of() : List.copyOf(operations); }
    public List<String> problems() { return List.copyOf(problems); }

    @Override public synchronized void close() {
        if (closed) return;
        closed = true;
        installed.forEach(addon -> closeProvider(addon.instance()));
        for (URLClassLoader loader : loaders) try { loader.close(); } catch (IOException ignored) { }
    }

    private static void closeProvider(AveAddon addon) {
        if (addon == null) return;
        try { addon.close(); }
        catch (Exception | LinkageError failure) { LOG.log(Level.WARNING, UiText.get("addonUpdates", "addon.closeFailed"), failure); }
    }

    /** Only this installed JAR may declare a provider; parent SDK classes stay shared. */
    private static final class ProviderClassLoader extends URLClassLoader {
        ProviderClassLoader(URL jar) { super(new URL[]{jar}, AveAddon.class.getClassLoader()); }
        @Override public Enumeration<URL> getResources(String name) throws IOException {
            return SERVICE.equals(name) ? findResources(name) : super.getResources(name);
        }
    }
}
