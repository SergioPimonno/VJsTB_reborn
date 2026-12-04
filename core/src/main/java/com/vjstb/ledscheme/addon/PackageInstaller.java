package com.vjstb.ledscheme.addon;

import static com.vjstb.ledscheme.addon.PackageDescriptor.require;
import java.io.IOException;
import java.nio.channels.FileChannel;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.zip.ZipInputStream;

/** Local, explicit package transactions. No downloads, provider loading, or user
 * data migration. One atomic selector switches an already verified dependency set. */
public final class PackageInstaller {
    public record Input(Path archive, Path asset) { }
    record Pending(String before, String after, ManagedPackageSet.Generation previousBefore) { }
    private PackageInstaller() { }

    public static ManagedPackageSet.Generation install(Path directory, List<Input> inputs) throws IOException {
        require(!inputs.isEmpty(), "No packages supplied");
        return locked(directory, root -> {
            var old = current(root);
            Map<String, ManagedPackageSet.Selection> selections = new LinkedHashMap<>();
            old.packages().forEach(p -> selections.put(p.id(), p));
            Set<String> incomingIds = new HashSet<>();
            Path staging = Files.createTempDirectory(root.resolve("package-state/transactions"), "install-");
            for (Input input : inputs) {
                PackageAsset asset = PackageAsset.read(input.asset());
                require(incomingIds.add(asset.packageId()), "Duplicate incoming package ID");
                require(Files.size(input.archive()) == asset.archive().downloadBytes()
                        && PackageAsset.sha256(input.archive()).equals(asset.archive().sha256()), "Archive checksum/size mismatch");
                require(asset.licenses().stream().allMatch(l -> l.redistribution().equals("verified")), "License is not verified");
                require(Files.getFileStore(root).getUsableSpace() > asset.archive().unpackedBytes(), "Insufficient disk space");
                Path version = Files.createDirectories(staging.resolve(asset.packageId()));
                Path payload = Files.createDirectories(version.resolve("payload"));
                extract(input.archive(), payload, asset);
                var descriptor = PackageDescriptor.read(payload.resolve("package.json"));
                descriptor.checkHost(); asset.verifyPayload(payload, descriptor);
                PackageDescriptor.JSON.writeValue(version.resolve("asset.json").toFile(), asset);
                var selection = new ManagedPackageSet.Selection(asset.packageId(), asset.version(), asset.platform(), true);
                Path target = PackageAsset.safePath(root, selection.relativeDirectory());
                if (Files.exists(target)) {
                    var existing = PackageAsset.read(target.resolve("asset.json"));
                    require(existing.archive().sha256().equals(asset.archive().sha256()), "Version is immutable; choose a new package version");
                    existing.verifyPayload(target.resolve("payload"), descriptor);
                } else {
                    Files.createDirectories(target.getParent());
                    Files.move(version, target, StandardCopyOption.ATOMIC_MOVE);
                }
                selections.put(selection.id(), selection);
            }
            var next = new ManagedPackageSet.Generation(1, UUID.randomUUID().toString(), new ArrayList<>(selections.values()));
            verifyGeneration(root, next); switchGeneration(root, old, next); return next;
        });
    }

    /** Changes activation as a single generation; applies to running hosts on restart. */
    public static ManagedPackageSet.Generation select(Path directory, String id, boolean enabled, boolean cascade) throws IOException {
        PackageDescriptor.validId(id);
        return locked(directory, root -> {
            var old = current(root); require(old.packages().stream().anyMatch(p -> p.id().equals(id)), "Package is not installed");
            Set<String> affected = new HashSet<>(); affected.add(id);
            if (!enabled) {
                boolean grew;
                do { grew = false;
                    for (var item : old.packages()) if (item.enabled() && !affected.contains(item.id())) {
                        var descriptor = PackageDescriptor.read(root.resolve(item.relativeDirectory()).resolve("payload/package.json"));
                        if (descriptor.dependencies().stream().anyMatch(d -> !d.optional() && affected.contains(d.id()))) {
                            require(cascade, "Required consumers must also be disabled: " + item.id());
                            grew |= affected.add(item.id());
                        }
                    }
                } while (grew);
            }
            var next = new ManagedPackageSet.Generation(1, UUID.randomUUID().toString(), old.packages().stream()
                    .map(p -> affected.contains(p.id()) ? new ManagedPackageSet.Selection(p.id(), p.version(), p.platform(), enabled) : p).toList());
            verifyGeneration(root, next); switchGeneration(root, old, next); return next;
        });
    }
    /** Removes packages from the installed selection, on next host start. Payloads
     * remain an immutable rollback cache; private user data is never deleted. */
    public static ManagedPackageSet.Generation remove(Path directory, String id, boolean cascade) throws IOException {
        PackageDescriptor.validId(id);
        return locked(directory, root -> {
            var old = current(root);
            require(old.packages().stream().anyMatch(p -> p.id().equals(id)), "Package is not installed");
            Set<String> affected = new HashSet<>(); affected.add(id);
            boolean grew;
            do { grew = false;
                // Include disabled consumers too: their saved installation must not lose a required dependency.
                for (var item : old.packages()) if (!affected.contains(item.id())) {
                    var descriptor = PackageDescriptor.read(PackageAsset.safePath(root, item.relativeDirectory() + "/payload/package.json"));
                    if (descriptor.dependencies().stream().anyMatch(d -> !d.optional() && affected.contains(d.id()))) {
                        require(cascade, "Required consumers must also be removed: " + item.id());
                        grew |= affected.add(item.id());
                    }
                }
            } while (grew);
            var next = new ManagedPackageSet.Generation(1, UUID.randomUUID().toString(), old.packages().stream()
                    .filter(p -> !affected.contains(p.id())).toList());
            verifyGeneration(root, next); switchGeneration(root, old, next); return next;
        });
    }
    public static ManagedPackageSet.Generation rollback(Path directory) throws IOException {
        return locked(directory, root -> {
            Path previous = root.resolve("package-state/previous-set.json");
            require(Files.isRegularFile(previous), "No previous generation");
            var next = PackageDescriptor.readJson(previous, ManagedPackageSet.Generation.class);
            verifyGeneration(root, next); switchGeneration(root, current(root), next); return next;
        });
    }
    private static void verifyGeneration(Path root, ManagedPackageSet.Generation generation) {
        var resolved = ManagedPackageSet.resolve(root, generation, Set.of());
        require(resolved.problems().isEmpty(), String.join("; ", resolved.problems()));
        require(resolved.ordered().size() == generation.packages().stream().filter(ManagedPackageSet.Selection::enabled).count(),
                "Not all selected packages are resolvable");
    }
    private static void extract(Path archive, Path payload, PackageAsset asset) throws IOException {
        Map<String, PackageAsset.FileEntry> expected = new HashMap<>(); asset.inventory().forEach(f -> expected.put(f.path(), f));
        Set<String> seen = new HashSet<>();
        try (var zip = new ZipInputStream(Files.newInputStream(archive))) {
            java.util.zip.ZipEntry entry;
            while ((entry = zip.getNextEntry()) != null) {
                String name = entry.getName();
                if (entry.isDirectory()) {
                    String directory = name.endsWith("/") ? name.substring(0, name.length() - 1) : name;
                    Files.createDirectories(PackageAsset.safePath(payload, directory)); continue;
                }
                var metadata = expected.get(name);
                require(metadata != null && seen.add(name), "Unexpected/duplicate archive entry: " + name);
                Path target = PackageAsset.safePath(payload, name); Files.createDirectories(target.getParent());
                long count = 0;
                try (var out = Files.newOutputStream(target, StandardOpenOption.CREATE_NEW)) {
                    byte[] buffer = new byte[65536]; int n;
                    while ((n = zip.read(buffer)) != -1) {
                        count = Math.addExact(count, n); require(count <= metadata.bytes(), "Expanded entry exceeds inventory size");
                        out.write(buffer, 0, n);
                    }
                }
                require(count == metadata.bytes(), "Expanded entry is truncated");
            }
        }
        require(seen.equals(expected.keySet()), "Archive inventory is incomplete");
    }
    private static ManagedPackageSet.Generation current(Path root) throws IOException {
        Path selector = root.resolve("package-state/active-set.json");
        return Files.exists(selector) ? PackageDescriptor.readJson(selector, ManagedPackageSet.Generation.class)
                : new ManagedPackageSet.Generation(1, "empty", List.of());
    }
    private static void switchGeneration(Path root, ManagedPackageSet.Generation before,
                                         ManagedPackageSet.Generation after) throws IOException {
        Path state = root.resolve("package-state");
        Path previous = state.resolve("previous-set.json");
        var previousBefore = Files.isRegularFile(previous) ? PackageDescriptor.readJson(previous, ManagedPackageSet.Generation.class) : null;
        // Immutable history makes interrupted transitions diagnosable without deleting packages.
        atomicWrite(state.resolve("generations/" + before.generation() + ".json"), before);
        atomicWrite(state.resolve("generations/" + after.generation() + ".json"), after);
        atomicWrite(state.resolve("pending.json"), new Pending(before.generation(), after.generation(), previousBefore));
        atomicWrite(previous, before);
        atomicWrite(state.resolve("active-set.json"), after);
        Files.deleteIfExists(state.resolve("pending.json"));
    }
    private static void recover(Path root) throws IOException {
        Path state = root.resolve("package-state"), pendingPath = state.resolve("pending.json");
        if (!Files.isRegularFile(pendingPath)) return;
        var pending = PackageDescriptor.readJson(pendingPath, Pending.class); var active = current(root);
        if (active.generation().equals(pending.before())) {
            if (pending.previousBefore() == null) Files.deleteIfExists(state.resolve("previous-set.json"));
            else atomicWrite(state.resolve("previous-set.json"), pending.previousBefore());
        } else require(active.generation().equals(pending.after()), "Interrupted transaction has an unexpected active generation");
        Files.delete(pendingPath);
    }
    private static void atomicWrite(Path target, Object data) throws IOException {
        Files.createDirectories(target.getParent()); Path tmp = Files.createTempFile(target.getParent(), "selector-", ".tmp");
        byte[] bytes = PackageDescriptor.JSON.writeValueAsBytes(data);
        try (var channel = FileChannel.open(tmp, StandardOpenOption.WRITE)) {
            java.nio.ByteBuffer buffer = java.nio.ByteBuffer.wrap(bytes);
            while (buffer.hasRemaining()) channel.write(buffer); channel.force(true);
        }
        Files.move(tmp, target, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
    }
    @FunctionalInterface private interface Work { ManagedPackageSet.Generation run(Path root) throws IOException; }
    private static ManagedPackageSet.Generation locked(Path directory, Work work) throws IOException {
        Path root = directory.toAbsolutePath().normalize(); Files.createDirectories(root);
        Path state = PackageAsset.safePath(root, "package-state"); Files.createDirectories(state);
        Files.createDirectories(PackageAsset.safePath(state, "transactions"));
        try (var channel = FileChannel.open(PackageAsset.safePath(state, "install.lock"), StandardOpenOption.CREATE, StandardOpenOption.WRITE);
             var lock = channel.tryLock()) {
            require(lock != null, "Another package transaction is running"); recover(root); return work.run(root);
        }
    }
    /** Explicit local CLI, usable without starting the Swing host or its background services. */
    public static void main(String[] args) throws Exception {
        require(args.length >= 2, "Usage: PackageInstaller <addons-directory> install <archive> <asset> ... | enable <id> | disable <id> [cascade] | remove <id> [cascade] | rollback");
        Path root = Path.of(args[0]); ManagedPackageSet.Generation result;
        switch (args[1]) {
            case "install" -> {
                require(args.length >= 4 && args.length % 2 == 0, "Archive/asset pairs required");
                List<Input> inputs = new ArrayList<>();
                for (int i = 2; i < args.length; i += 2) inputs.add(new Input(Path.of(args[i]), Path.of(args[i + 1])));
                result = install(root, inputs);
            }
            case "enable", "disable" -> { require(args.length >= 3, "Package ID required");
                result = select(root, args[2], args[1].equals("enable"), args.length == 4 && args[3].equals("cascade")); }
            case "rollback" -> result = rollback(root);
            case "remove" -> {
                require(args.length == 3 || args.length == 4 && args[3].equals("cascade"), "Expected remove <id> [cascade]");
                result = remove(root, args[2], args.length == 4);
            }
            default -> throw new IllegalArgumentException("Unknown package command");
        }
        System.out.println(PackageDescriptor.JSON.writeValueAsString(result));
    }
}
