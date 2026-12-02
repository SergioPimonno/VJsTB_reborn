package com.vjstb.ledscheme.addon;

import static com.vjstb.ledscheme.addon.PackageDescriptor.require;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.LinkOption;
import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/** Hashes live outside the archive to avoid a self-referential archive checksum. */
public record PackageAsset(int schemaVersion, String packageId, String version,
        PackageDescriptor.Platform platform, Archive archive, List<FileEntry> inventory, List<License> licenses) {
    public PackageAsset {
        require(schemaVersion == 1, "Unsupported asset schema");
        PackageDescriptor.validId(packageId); PackageDescriptor.validVersion(version);
        require(platform != null && archive != null, "Missing artifact metadata");
        inventory = List.copyOf(inventory); licenses = List.copyOf(licenses);
        require(!inventory.isEmpty() && !licenses.isEmpty(), "Inventory and licenses required");
        long total = 0; Set<String> paths = new HashSet<>();
        for (FileEntry f : inventory) {
            require(paths.add(f.path().toLowerCase(Locale.ROOT)), "Duplicate inventory path");
            total = Math.addExact(total, f.bytes());
        }
        require(total == archive.unpackedBytes(), "Unpacked size does not match inventory");
        require(paths.contains("package.json"), "No package.json in inventory");
        for (License license : licenses)
            require(paths.contains(license.path().toLowerCase(Locale.ROOT)), "License file missing from inventory");
    }
    public record Archive(String file, String sha256, long downloadBytes, long unpackedBytes, List<String> urls) {
        public Archive {
            require(file != null && file.matches("[A-Za-z0-9][A-Za-z0-9._-]*\\.zip"), "Invalid archive name");
            validHash(sha256); require(downloadBytes > 0 && unpackedBytes > 0, "Invalid artifact size");
            urls = List.copyOf(urls);
            for (String url : urls) { var uri = java.net.URI.create(url);
                require("https".equalsIgnoreCase(uri.getScheme()) && uri.getHost() != null
                        && uri.getUserInfo() == null, "Remote packages require HTTPS without embedded credentials"); }
        }
    }
    public record FileEntry(String path, long bytes, String sha256) {
        public FileEntry { PackageDescriptor.validPath(path); require(bytes >= 0, "Negative file size"); validHash(sha256); }
    }
    public record License(String name, String path, String redistribution) {
        public License { require(name != null && !name.isBlank(), "Missing license name");
            PackageDescriptor.validPath(path);
            require(Set.of("verified", "unknown", "forbidden").contains(redistribution), "Invalid license evidence"); }
    }
    public static PackageAsset read(Path path) throws IOException { return PackageDescriptor.readJson(path, PackageAsset.class); }
    public void verifyPayload(Path payload, PackageDescriptor descriptor) throws IOException {
        require(packageId.equals(descriptor.id()) && version.equals(descriptor.version()), "Package/asset identity mismatch");
        require(descriptor.platforms().contains(platform) && platform.matchesCurrent(), "Asset platform mismatch");
        require(licenses.stream().allMatch(l -> l.redistribution().equals("verified")), "License distribution not verified");
        Set<String> expected = new HashSet<>();
        for (FileEntry f : inventory) {
            Path file = safePath(payload, f.path());
            require(Files.isRegularFile(file, LinkOption.NOFOLLOW_LINKS), "Missing payload file: " + f.path());
            require(Files.size(file) == f.bytes() && sha256(file).equals(f.sha256()), "Payload checksum mismatch: " + f.path());
            String lower = f.path().toLowerCase(Locale.ROOT);
            if (lower.endsWith(".dll") || lower.endsWith(".so") || lower.endsWith(".dylib"))
                require(!platform.os().equals("any") && descriptor.permissions().contains("native.runtime"), "Undeclared native payload");
            expected.add(f.path());
        }
        try (var files = Files.walk(payload)) {
            for (Path item : files.toList()) {
                if (item.equals(payload)) continue;
                Path checked = safePath(payload, payload.relativize(item).toString().replace('\\', '/'));
                if (Files.isRegularFile(checked)) require(expected.contains(payload.relativize(checked).toString().replace('\\', '/')),
                        "Unlisted payload file");
            }
        }
        if (descriptor.entry() != null) {
            require(expected.contains(descriptor.entry().jar()), "Provider JAR is absent from inventory");
            require(expected.containsAll(descriptor.entry().classpath()), "Classpath is absent from inventory");
        }
    }
    /** Reject links/reparse traversal before accessing an entry, not after loading it. */
    public static Path safePath(Path root, String relative) throws IOException {
        PackageDescriptor.validPath(relative);
        Path base = root.toAbsolutePath().normalize();
        if (Files.exists(base, LinkOption.NOFOLLOW_LINKS)) {
            var attrs = Files.readAttributes(base, java.nio.file.attribute.BasicFileAttributes.class, LinkOption.NOFOLLOW_LINKS);
            require(!attrs.isSymbolicLink() && !attrs.isOther(), "Package root is a link/reparse entry");
        }
        Path result = base.resolve(relative).normalize();
        require(result.startsWith(base), "Path escaped package root");
        Path cursor = base;
        for (Path part : base.relativize(result)) {
            cursor = cursor.resolve(part);
            if (Files.exists(cursor, LinkOption.NOFOLLOW_LINKS)) {
                var attrs = Files.readAttributes(cursor, java.nio.file.attribute.BasicFileAttributes.class, LinkOption.NOFOLLOW_LINKS);
                require(!attrs.isSymbolicLink() && !attrs.isOther(), "Links/reparse entries are forbidden");
                require(cursor.toRealPath().startsWith(base.toRealPath()), "Resolved path escaped package root");
            }
        }
        return result;
    }
    public static String sha256(Path path) throws IOException {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            try (var input = Files.newInputStream(path)) {
                byte[] buffer = new byte[65536]; int n;
                while ((n = input.read(buffer)) != -1) digest.update(buffer, 0, n);
            }
            return HexFormat.of().formatHex(digest.digest());
        } catch (java.security.NoSuchAlgorithmException impossible) { throw new AssertionError(impossible); }
    }
    private static void validHash(String hash) { require(hash != null && hash.matches("[a-f0-9]{64}"), "Invalid SHA-256"); }
}
