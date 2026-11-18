package com.vjstb.ledscheme.api;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.UUID;

/** Exports get a new private job folder under the operator's allowed root. Requests never supply output paths. */
public final class ApiExports {
    private ApiExports() { }
    public record FileInfo(String name, String path, long bytes, String sha256) { }
    public record Manifest(String directory, List<FileInfo> files, List<String> warnings) { }
    @FunctionalInterface public interface Writer { void write(Path directory) throws Exception; }

    /** Validates names produced by existing exporters too, including Windows alternate streams/device paths. */
    public static Path file(Path directory, String name) {
        if (name == null || name.isBlank() || name.length() > 220 || name.equals(".") || name.equals("..")
                || name.matches(".*[\\\\/:*?\"<>|\\p{Cntrl}].*") || name.endsWith(".") || name.endsWith(" ")
                || name.matches("(?i)(CON|PRN|AUX|NUL|COM[1-9]|LPT[1-9])(?:\\..*)?")) {
            throw ApiException.badRequest("Недопустимое имя файла экспорта: " + name);
        }
        Path target = directory.resolve(name).normalize();
        if (!target.getParent().equals(directory) || Files.exists(target, LinkOption.NOFOLLOW_LINKS)) {
            throw ApiException.badRequest("Повторное имя файла экспорта: " + name);
        }
        return target;
    }

    public static Manifest write(Path allowedRoot, List<String> warnings, Writer writer) throws Exception {
        Files.createDirectories(allowedRoot);
        Path root = allowedRoot.toRealPath();
        Path dir = Files.createDirectory(root.resolve("export-" + UUID.randomUUID()));
        boolean success = false;
        try {
            writer.write(dir);
            List<FileInfo> files = new ArrayList<>();
            try (var entries = Files.list(dir)) {
                for (Path path : entries.sorted().toList()) {
                    if (!Files.isRegularFile(path, LinkOption.NOFOLLOW_LINKS) || !path.toRealPath().startsWith(root)) {
                        throw new IOException("Export contains a non-file entry");
                    }
                    MessageDigest digest = MessageDigest.getInstance("SHA-256");
                    try (var in = Files.newInputStream(path)) {
                        byte[] buffer = new byte[65536];
                        int count;
                        while ((count = in.read(buffer)) != -1) digest.update(buffer, 0, count);
                    }
                    files.add(new FileInfo(path.getFileName().toString(), path.toString(), Files.size(path),
                            HexFormat.of().formatHex(digest.digest())));
                }
            }
            success = true;
            return new Manifest(dir.toString(), files, List.copyOf(warnings));
        } finally {
            if (!success) {
                // Only direct children produced in this unique folder; do not follow symlinks or delete recursively.
                try (var entries = Files.list(dir)) {
                    for (Path path : entries.toList()) Files.deleteIfExists(path);
                }
                Files.deleteIfExists(dir);
            }
        }
    }
}
