package com.vjstb.ledscheme.addon;

import static com.vjstb.ledscheme.addon.PackageDescriptor.require;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** One immutable active generation. Resolves/validates metadata before any
 * provider constructor, while invalid optional packages never prevent base startup. */
public final class ManagedPackageSet {
    public record Selection(String id, String version, PackageDescriptor.Platform platform, boolean enabled) {
        public Selection { PackageDescriptor.validId(id); PackageDescriptor.validVersion(version);
            require(platform != null, "Missing selected platform"); }
        public String relativeDirectory() { return "packages/" + id + "/" + version + "/" + platform.key(); }
    }
    public record Generation(int schemaVersion, String generation, List<Selection> packages) {
        public Generation { require(schemaVersion == 1 && generation != null && generation.matches("[A-Za-z0-9_-]{1,80}"), "Invalid generation");
            packages = List.copyOf(packages); Set<String> ids = new HashSet<>();
            for (Selection p : packages) require(ids.add(p.id()), "Duplicate selected package"); }
    }
    public record Loaded(PackageDescriptor descriptor, PackageAsset asset, Path payload) {
        public List<Path> classpath() {
            var result = new ArrayList<Path>(); result.add(payload.resolve(descriptor.entry().jar()));
            descriptor.entry().classpath().forEach(p -> result.add(payload.resolve(p))); return List.copyOf(result);
        }
    }
    private final List<Loaded> ordered;
    private final List<String> problems;
    private ManagedPackageSet(List<Loaded> ordered, List<String> problems) {
        this.ordered = List.copyOf(ordered); this.problems = List.copyOf(problems);
    }
    public List<Loaded> ordered() { return ordered; }
    public List<String> problems() { return problems; }
    public static ManagedPackageSet load(Path directory, Set<String> disabled) {
        Path selector = directory.resolve("package-state/active-set.json");
        if (!Files.isRegularFile(selector)) return new ManagedPackageSet(List.of(), List.of());
        try { return resolve(directory, PackageDescriptor.readJson(
                PackageAsset.safePath(directory, "package-state/active-set.json"), Generation.class), disabled); }
        catch (IOException | RuntimeException failure) {
            return new ManagedPackageSet(List.of(), List.of("Managed package generation: " + failure.getMessage()));
        }
    }
    public static ManagedPackageSet resolve(Path directory, Generation generation, Set<String> disabled) {
        Map<String, Loaded> candidates = new LinkedHashMap<>(); List<String> problems = new ArrayList<>();
        for (Selection selection : generation.packages()) {
            if (!selection.enabled() || disabled.contains(selection.id())) continue;
            try {
                Path version = PackageAsset.safePath(directory, selection.relativeDirectory());
                Path payload = PackageAsset.safePath(version, "payload");
                PackageDescriptor descriptor = PackageDescriptor.read(PackageAsset.safePath(payload, "package.json"));
                PackageAsset asset = PackageAsset.read(PackageAsset.safePath(version, "asset.json"));
                require(descriptor.id().equals(selection.id()) && descriptor.version().equals(selection.version())
                        && asset.platform().equals(selection.platform()), "Selected package identity mismatch");
                descriptor.checkHost(); asset.verifyPayload(payload, descriptor);
                candidates.put(descriptor.id(), new Loaded(descriptor, asset, payload));
            } catch (IOException | RuntimeException failure) { problems.add(selection.id() + ": " + failure.getMessage()); }
        }
        List<Loaded> ordered = new ArrayList<>(); Map<String, Integer> visited = new HashMap<>();
        for (String id : candidates.keySet()) visit(id, candidates, visited, ordered, problems, new ArrayList<>());
        return new ManagedPackageSet(ordered, problems);
    }
    private static boolean visit(String id, Map<String, Loaded> candidates, Map<String, Integer> visited,
            List<Loaded> ordered, List<String> problems, List<String> chain) {
        int state = visited.getOrDefault(id, 0);
        if (state == 2) return true;
        if (state == 3) return false;
        if (state == 1) {
            problems.add("Dependency cycle: " + String.join(" -> ", chain) + " -> " + id);
            for (String member : chain.subList(chain.indexOf(id), chain.size())) visited.put(member, 3);
            return false;
        }
        visited.put(id, 1); chain.add(id); boolean valid = true;
        Loaded candidate = candidates.get(id);
        for (var conflict : candidate.descriptor().conflicts()) {
            Loaded other = candidates.get(conflict.id());
            if (other != null && conflict.range().contains(other.descriptor().version())) {
                problems.add(id + ": conflicts with " + conflict.id()); valid = false;
            }
        }
        for (var dependency : candidate.descriptor().dependencies()) {
            Loaded provider = candidates.get(dependency.id());
            if (provider == null || !dependency.range().contains(provider.descriptor().version())) {
                if (!dependency.optional()) { problems.add(id + ": missing/disabled/incompatible dependency " + dependency.id()); valid = false; }
            } else if (!visit(dependency.id(), candidates, visited, ordered, problems, chain)) {
                if (!dependency.optional()) { problems.add(id + ": dependency cannot activate: " + dependency.id()); valid = false; }
            }
        }
        chain.removeLast(); valid &= visited.get(id) != 3;
        visited.put(id, valid ? 2 : 3); if (valid) ordered.add(candidate); return valid;
    }

    public List<AddonHost.PackageResource> resourcesFor(String owner) {
        Loaded owned = ordered.stream().filter(p -> p.descriptor().id().equals(owner)).findFirst().orElseThrow();
        Set<String> dependencies = new HashSet<>(); owned.descriptor().dependencies().forEach(d -> dependencies.add(d.id()));
        return ordered.stream().filter(p -> !p.descriptor().kind().equals("addon"))
                .filter(p -> dependencies.contains(p.descriptor().id()) || p.descriptor().dependencies().stream()
                        .anyMatch(d -> d.id().equals(owner) && !d.optional()))
                .map(p -> new AddonHost.PackageResource(p.descriptor().id(), p.descriptor().version(), p.descriptor().kind(),
                        p.payload(), p.descriptor().entry() == null ? null : p.descriptor().entry().className(),
                        p.descriptor().entry() == null ? List.of() : p.classpath())).toList();
    }
}
