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
    private final Map<String, URLClassLoader> packageLoaders = new java.util.HashMap<>();
    private final Map<String, ScopedAddonHost> packageHosts = new java.util.HashMap<>();
    private final AddonServiceDirectory serviceDirectory = new AddonServiceDirectory();
    private final Map<String, AutoCloseable> publishedServices = new java.util.HashMap<>();
    private final Set<String> hiddenUi = new HashSet<>();
    private final List<Runnable> changeListeners = new java.util.concurrent.CopyOnWriteArrayList<>();
    private ManagedPackageSet managedPackages;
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

    /** Called before the host exits; also testable without relying on JVM termination. */
    public static void closeForModel(AppModel model) {
        AddonManager manager;
        synchronized (AddonManager.class) { manager = BY_MODEL.remove(model); }
        if (manager != null) manager.close();
    }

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
        manager.loadManaged(directory, hosts, disabled);
        return manager;
    }

    private void loadManaged(Path directory, Function<String, AddonHost> hosts, Set<String> disabled) {
        managedPackages = ManagedPackageSet.load(directory, disabled);
        problems.addAll(managedPackages.problems());
        for (var item : managedPackages.ordered()) {
            var descriptor = item.descriptor();
            if (!descriptor.kind().equals("addon")) continue;
            if (!com.vjstb.ledscheme.service.Modules.isEnabled(descriptor.id())) continue;
            boolean missing = descriptor.dependencies().stream().filter(d -> !d.optional())
                    .anyMatch(d -> managedPackages.ordered().stream().anyMatch(p -> p.descriptor().id().equals(d.id())
                            && p.descriptor().kind().equals("addon"))
                            && installed.stream().noneMatch(a -> a.id().equals(d.id())));
            if (missing) { problem(item.payload(), "Required addon did not initialize"); continue; }
            try {
                AddonHost host = hosts.apply(descriptor.id());
                List<AddonHost.PackageResource> resources = managedPackages.resourcesFor(descriptor.id());
                AddonHost bridge = new AddonHost() {
                    public Path dataDirectory() { return host.dataDirectory(); }
                    public String equipmentChecklistJson() { return host.equipmentChecklistJson(); }
                    public ProjectContext currentProject() { return host.currentProject(); }
                    public List<DemandSource> demandSources() { return host.demandSources(); }
                    public DemandSnapshot readDemand(String id) { return host.readDemand(id); }
                    public List<PackageResource> managedPackages() { return resources; }
                    public java.util.Optional<ProjectReadView> projectReadView() { return host.projectReadView(); }
                };
                loadJar(item.payload().resolve(descriptor.entry().jar()), ignored -> bridge, disabled, item);
            } catch (RuntimeException failure) { problem(item.payload(), failure.getMessage()); }
        }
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
        loadJar(jar, hosts, disabled, null);
    }

    private void loadJar(Path jar, Function<String, AddonHost> hosts, Set<String> disabled,
                         ManagedPackageSet.Loaded managed) {
        URLClassLoader loader = null;
        AveAddon addon = null;
        ScopedAddonHost scopedHost = null;
        AutoCloseable published = null;
        boolean retained = false;
        try {
            java.net.URL[] urls = managed == null ? new java.net.URL[]{jar.toUri().toURL()}
                    : managed.classpath().stream().map(p -> {
                        try { return p.toUri().toURL(); } catch (java.net.MalformedURLException e) { throw new IllegalArgumentException(e); }
                    }).toArray(java.net.URL[]::new);
            loader = new ProviderClassLoader(urls);
            var providers = ServiceLoader.load(AveAddon.class, loader).stream().toList();
            if (providers.size() != 1) throw new IllegalArgumentException(UiText.get("addonUpdates", "addon.providerCount"));
            var provider = providers.getFirst();
            if (managed != null && !provider.type().getName().equals(managed.descriptor().entry().className()))
                throw new IllegalArgumentException("Provider does not match package metadata");
            if (provider.type().getClassLoader() != loader)
                throw new IllegalArgumentException(UiText.get("addonUpdates", "addon.providerLocation"));
            addon = provider.get();
            String id = addon.id();
            if (managed != null && !managed.descriptor().id().equals(id))
                throw new IllegalArgumentException("Provider ID does not match package metadata");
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
            scopedHost = new ScopedAddonHost(hosts.apply(id), serviceDirectory.client());
            addon.initialize(scopedHost);
            List<AddonOperation> offered = List.copyOf(addon.operations());
            Set<String> names = new HashSet<>();
            operations.forEach(op -> names.add(op.operation().name()));
            for (AddonOperation op : offered) {
                if (!names.add(op.name())) throw new IllegalArgumentException(UiText.get("addonUpdates", "addon.duplicateOperation",
                        op.name()));
            }
            published = serviceDirectory.publish(id, List.copyOf(addon.services()));
            installed.add(new InstalledAddon(id, addon.title(), addon, jar));
            offered.forEach(op -> operations.add(new RegisteredOperation(id, new AddonOperation(op.name(),
                    op.title(), op.description(), op.scope(), op.inputSchema(), params -> {
                        if (!isActive(id)) throw new AddonException("module_disabled", "Addon is stopped");
                        var result = op.handler().call(params);
                        if (!isActive(id)) throw new AddonException("module_disabled", "Addon stopped during operation");
                        return result;
                    }))));
            loaders.add(loader);
            packageLoaders.put(id, loader);
            packageHosts.put(id, scopedHost);
            publishedServices.put(id, published);
            if (managed != null && !managed.descriptor().entry().uiEntry()) hiddenUi.add(id);
            retained = true;
        } catch (Exception | ServiceConfigurationError | LinkageError failure) {
            problem(jar, failure.getMessage() == null ? failure.getClass().getSimpleName() : failure.getMessage());
        } finally {
            if (!retained) {
                closePublication(published);
                closeHost(scopedHost);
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

    public synchronized List<InstalledAddon> installed() { return closed ? List.of() : List.copyOf(installed); }
    public synchronized List<InstalledAddon> uiInstalled() { return installed().stream().filter(a -> !hiddenUi.contains(a.id())).toList(); }
    public synchronized boolean isActive(String id) { return !closed && installed.stream().anyMatch(a -> a.id().equals(id)); }
    public AutoCloseable onChange(Runnable listener) { changeListeners.add(listener); return () -> changeListeners.remove(listener); }
    public synchronized List<RegisteredOperation> operations() { return closed ? List.of() : List.copyOf(operations); }
    public synchronized List<String> problems() { return List.copyOf(problems); }

    @Override public void close() {
        List<InstalledAddon> reverse; List<URLClassLoader> closingLoaders; List<ScopedAddonHost> closingHosts;
        synchronized (this) {
            if (closed) return;
            closed = true;
            reverse = new ArrayList<>(installed); closingLoaders = new ArrayList<>(loaders);
            closingHosts = new ArrayList<>(packageHosts.values()); packageHosts.clear();
            publishedServices.clear();
            installed.clear(); operations.clear(); loaders.clear(); packageLoaders.clear(); hiddenUi.clear();
            managedPackages = null;
        }
        changed(); // Revoke handlers before providers release resources.
        closePublication(serviceDirectory);
        closingHosts.forEach(AddonManager::closeHost);
        java.util.Collections.reverse(reverse);
        reverse.forEach(addon -> closeProvider(addon.instance()));
        for (URLClassLoader loader : closingLoaders) try { loader.close(); } catch (IOException ignored) { }
        changeListeners.clear();
    }

    /** Runtime stop; persistent selection is changed by the package installer on restart. */
    public boolean disable(String id) {
        List<InstalledAddon> reverse; List<URLClassLoader> closingLoaders = new ArrayList<>();
        List<ScopedAddonHost> closingHosts = new ArrayList<>();
        List<AutoCloseable> closingServices = new ArrayList<>();
        synchronized (this) {
        if (closed) return true;
        Set<String> stop = new HashSet<>(); stop.add(id);
        if (managedPackages != null) {
            boolean grew;
            do { grew = false; for (var p : managedPackages.ordered())
                if (!stop.contains(p.descriptor().id()) && p.descriptor().dependencies().stream()
                        .anyMatch(d -> !d.optional() && stop.contains(d.id()))) grew |= stop.add(p.descriptor().id());
            } while (grew);
        }
        var removed = installed.stream().filter(a -> stop.contains(a.id())).toList();
        installed.removeIf(a -> stop.contains(a.id())); operations.removeIf(o -> stop.contains(o.addonId()));
        reverse = new ArrayList<>(removed); java.util.Collections.reverse(reverse);
        for (var addon : removed) {
            var service = publishedServices.remove(addon.id()); if (service != null) closingServices.add(service);
            var host = packageHosts.remove(addon.id()); if (host != null) closingHosts.add(host);
            URLClassLoader loader = packageLoaders.remove(addon.id());
            if (loader != null) { loaders.remove(loader); closingLoaders.add(loader); }
        }
        }
        // Never hold the manager lock while acquiring API/UI locks or awaiting addon work.
        changed(); boolean success = true;
        for (var service : closingServices) success &= closePublication(service);
        for (var host : closingHosts) success &= closeHost(host);
        for (var addon : reverse) success &= closeProvider(addon.instance());
        for (var loader : closingLoaders) try { loader.close(); } catch (IOException e) { success = false; }
        if (!success) synchronized (this) { problems.add("Package stop failed; restart is required: " + id); }
        return success;
    }
    private void changed() { for (Runnable listener : changeListeners) try { listener.run(); }
        catch (RuntimeException failure) { LOG.log(Level.WARNING, "Addon change listener failed", failure); } }

    private static boolean closePublication(AutoCloseable registration) {
        if (registration == null) return true;
        try { registration.close(); return true; }
        catch (Exception failure) { LOG.log(Level.WARNING, "Addon service revocation failed", failure); return false; }
    }
    private static boolean closeHost(ScopedAddonHost host) {
        if (host == null) return true;
        try { host.close(); return true; }
        catch (RuntimeException failure) { LOG.log(Level.WARNING, "Addon host resources failed to close", failure); return false; }
    }
    private static boolean closeProvider(AveAddon addon) {
        if (addon == null) return true;
        try { addon.close(); return true; }
        catch (Exception | LinkageError failure) { LOG.log(Level.WARNING, UiText.get("addonUpdates", "addon.closeFailed"), failure); return false; }
    }

    /** Only this installed JAR may declare a provider; parent SDK classes stay shared. */
    private static final class ProviderClassLoader extends URLClassLoader {
        ProviderClassLoader(URL[] jars) { super(jars, AveAddon.class.getClassLoader()); }
        @Override public Enumeration<URL> getResources(String name) throws IOException {
            return SERVICE.equals(name) ? findResources(name) : super.getResources(name);
        }
    }
}
