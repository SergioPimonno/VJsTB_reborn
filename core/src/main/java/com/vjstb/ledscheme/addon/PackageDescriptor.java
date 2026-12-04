package com.vjstb.ledscheme.addon;

import com.fasterxml.jackson.core.JsonParser;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.vjstb.ledscheme.AppInfo;
import java.io.IOException;
import java.math.BigInteger;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/** Metadata is validated without loading provider classes: a disabled package
 * must not run even its static initializers. This format is additive to API-1 JARs. */
public record PackageDescriptor(int schemaVersion, String id, String version, String kind,
        Host host, List<Platform> platforms, Entry entry, List<Dependency> dependencies,
        List<Conflict> conflicts, List<String> permissions) {
    static final ObjectMapper JSON = new ObjectMapper()
            .enable(JsonParser.Feature.STRICT_DUPLICATE_DETECTION)
            .disable(com.fasterxml.jackson.databind.MapperFeature.ALLOW_COERCION_OF_SCALARS)
            .enable(DeserializationFeature.FAIL_ON_TRAILING_TOKENS)
            .enable(DeserializationFeature.FAIL_ON_MISSING_CREATOR_PROPERTIES);
    public static final Set<String> HOST_CAPABILITIES = Set.of("packages.v1", "project-context.v1", "project-devices.v1", "addon-read-services.v1", "project-network-preview.v1", "addon-resource-leases.v1", "project-signal-topology.v1", "project-images.v1", "project-wiring-images.v1", "project-diagrams.v1");

    public PackageDescriptor {
        require(schemaVersion == 1, "Unsupported package schema");
        validId(id); validVersion(version);
        require(Set.of("addon", "adapter", "runtime").contains(kind), "Unknown package kind");
        require(host != null, "Missing host compatibility");
        platforms = List.copyOf(platforms); require(!platforms.isEmpty(), "No platforms");
        dependencies = List.copyOf(dependencies); conflicts = List.copyOf(conflicts);
        permissions = List.copyOf(permissions);
        Set<String> permitted = Set.of("host.project.read", "host.services.read", "network.read",
                "filesystem.private", "display.output", "native.runtime");
        require(permitted.containsAll(permissions), "Unknown permission");
        require(new HashSet<>(permissions).size() == permissions.size(), "Duplicate permission");
        Set<String> ids = new HashSet<>();
        for (Dependency d : dependencies) {
            require(ids.add(d.id()), "Duplicate dependency: " + d.id());
            require(!id.equals(d.id()), "Self dependency");
        }
        if (kind.equals("runtime")) require(entry == null, "Runtime cannot have an entrypoint");
        else {
            require(entry != null, "Missing entrypoint");
            require(entry.contract().equals(kind.equals("addon") ? "ave-addon-v1" : "device-adapter-v1"),
                    "Entrypoint does not match package kind");
            if (kind.equals("adapter")) {
                require(!entry.uiEntry(), "Adapter cannot contribute host UI");
                require(dependencies.stream().anyMatch(d -> d.id().equals("device-engine") && !d.optional()),
                        "Adapter requires device-engine");
            }
        }
    }

    public record ApiRange(int minInclusive, int maxExclusive) {
        public ApiRange { require(minInclusive >= 1 && maxExclusive > minInclusive, "Invalid host API range"); }
        boolean contains(int n) { return n >= minInclusive && n < maxExclusive; }
    }
    public record Host(ApiRange addonApi, int javaRelease, List<String> requiredCapabilities,
                       List<String> applicationLabels, List<String> products) {
        public Host {
            require(addonApi != null && javaRelease >= 21, "Invalid host requirement");
            requiredCapabilities = List.copyOf(requiredCapabilities);
            applicationLabels = List.copyOf(applicationLabels); products = List.copyOf(products);
            require(!applicationLabels.isEmpty() && applicationLabels.stream().allMatch(s -> !s.isBlank()),
                    "Application labels required");
            require(!products.isEmpty() && Set.of("ave", "avm", "custom").containsAll(products), "Invalid products");
            require(requiredCapabilities.stream().allMatch(s -> !s.isBlank()), "Empty capability");
        }
    }
    public record Platform(String os, String arch) {
        public Platform {
            require(("any".equals(os) && "any".equals(arch)) ||
                    (Set.of("windows", "linux", "macos").contains(os) && Set.of("x64", "arm64").contains(arch)),
                    "Unsupported platform");
        }
        public String key() { return os + "-" + arch; }
        public boolean matchesCurrent() {
            if (os.equals("any")) return true;
            String name = System.getProperty("os.name", "").toLowerCase(java.util.Locale.ROOT);
            String actualOs = name.contains("win") ? "windows" : name.contains("mac") ? "macos" : "linux";
            String cpu = System.getProperty("os.arch", "").toLowerCase(java.util.Locale.ROOT);
            String actualArch = Set.of("amd64", "x86_64").contains(cpu) ? "x64"
                    : Set.of("aarch64", "arm64").contains(cpu) ? "arm64" : cpu;
            return os.equals(actualOs) && arch.equals(actualArch);
        }
    }
    public record Entry(@com.fasterxml.jackson.annotation.JsonProperty("interface") String contract,
                        String className, String jar, List<String> classpath, boolean uiEntry) {
        public Entry {
            require(Set.of("ave-addon-v1", "device-adapter-v1").contains(contract), "Invalid provider contract");
            require(className != null && className.matches("[A-Za-z_$][A-Za-z0-9_$]*(\\.[A-Za-z_$][A-Za-z0-9_$]*)+"),
                    "Invalid provider name");
            validJar(jar); classpath = List.copyOf(classpath);
            Set<String> paths = new HashSet<>(); paths.add(jar.toLowerCase(java.util.Locale.ROOT));
            for (String p : classpath) { validJar(p); require(paths.add(p.toLowerCase(java.util.Locale.ROOT)), "Duplicate classpath"); }
        }
    }
    public record Range(String minInclusive, String maxExclusive) {
        public Range { validVersion(minInclusive); validVersion(maxExclusive);
            require(compareVersions(minInclusive, maxExclusive) < 0, "Empty version range"); }
        public boolean contains(String v) { return compareVersions(v, minInclusive) >= 0 && compareVersions(v, maxExclusive) < 0; }
    }
    public record Dependency(String id, Range range, boolean optional) {
        public Dependency { validId(id); require(range != null, "Missing dependency range"); }
    }
    public record Conflict(String id, Range range) {
        public Conflict { validId(id); require(range != null, "Missing conflict range"); }
    }

    public void checkHost() {
        require(host.addonApi().contains(AveAddon.API_VERSION), "Incompatible addon API: " + id);
        require(Runtime.version().feature() >= host.javaRelease(), "Java version is too old: " + id);
        require(HOST_CAPABILITIES.containsAll(host.requiredCapabilities()), "Missing host capability: " + id);
        require(host.applicationLabels().contains(AppInfo.VERSION), "Unverified application version: " + id);
        String product = System.getProperty("ave.product", "custom");
        require(host.products().contains(product), "Incompatible product: " + id);
        require(platforms.stream().anyMatch(Platform::matchesCurrent), "Incompatible platform: " + id);
    }
    public static PackageDescriptor read(Path path) throws IOException { return readJson(path, PackageDescriptor.class); }
    static <T> T readJson(Path path, Class<T> type) throws IOException {
        require(Files.size(path) <= 1024 * 1024, "Metadata too large");
        return JSON.readValue(Files.readAllBytes(path), type);
    }
    public static int compareVersions(String a, String b) {
        validVersion(a); validVersion(b); String[] aa = a.split("\\."), bb = b.split("\\.");
        for (int i = 0; i < 3; i++) { int c = new BigInteger(aa[i]).compareTo(new BigInteger(bb[i])); if (c != 0) return c; }
        return 0;
    }
    public static void validId(String id) { require(id != null && id.matches("[a-z][a-z0-9_-]{0,63}"), "Invalid package ID"); }
    public static void validVersion(String v) { require(v != null && v.length() <= 64 &&
            v.matches("(0|[1-9][0-9]*)\\.(0|[1-9][0-9]*)\\.(0|[1-9][0-9]*)"), "Invalid package version"); }
    public static void validPath(String p) {
        require(p != null && p.length() <= 256 && p.matches("[A-Za-z0-9][A-Za-z0-9._/-]*"), "Invalid package path");
        for (String s : p.split("/", -1)) {
            require(!s.isEmpty() && !s.equals(".") && !s.equals("..") && !s.endsWith("."), "Unsafe package path");
            require(!s.matches("(?i)(CON|PRN|AUX|NUL|COM[1-9]|LPT[1-9])(\\..*)?"), "Reserved package path");
        }
    }
    private static void validJar(String p) { validPath(p); require(p.endsWith(".jar"), "Classpath entry must be JAR"); }
    static void require(boolean condition, String reason) { if (!condition) throw new IllegalArgumentException(reason); }
}
