package com.vjstb.ledscheme.deviceedid;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.util.Locale;
import java.util.Objects;

/** Bounded offline input and byte-preserving export, with no overwrite or checksum repair. */
public final class EdidFiles {
    private static boolean hex(Path file) {
        Objects.requireNonNull(file);
        if (file.getFileName() == null) throw new IllegalArgumentException("Expected .bin or .hex file");
        String name = file.getFileName().toString().toLowerCase(Locale.ROOT);
        if (!name.endsWith(".bin") && !name.endsWith(".hex")) throw new IllegalArgumentException("Expected .bin or .hex file");
        return name.endsWith(".hex");
    }
    public static EdidReader.Document read(Path file) throws IOException {
        boolean hex = hex(file);
        if (!Files.isRegularFile(file)) throw new IllegalArgumentException("Expected a regular file");
        int limit = hex ? EdidReader.MAX_HEX_CHARS : EdidReader.MAX_BYTES;
        byte[] data;
        try (var stream = Files.newInputStream(file)) { data = stream.readNBytes(limit + 1); }
        if (data.length > limit) throw new IllegalArgumentException("Input exceeds size limit");
        return hex ? EdidReader.readHex(new String(data, StandardCharsets.US_ASCII)) : EdidReader.read(data);
    }
    /** A damaged document can be copied exactly; callers must retain/report its issues. */
    public static void writeNew(EdidReader.Document document, Path file) throws IOException {
        Objects.requireNonNull(document);
        boolean hex = hex(file);
        Path target = file.toAbsolutePath().normalize();
        if (Files.exists(target, LinkOption.NOFOLLOW_LINKS)) throw new java.nio.file.FileAlreadyExistsException(target.toString());
        Path parent = target.getParent();
        if (parent == null || !Files.isDirectory(parent)) throw new IOException("Output directory must already exist");
        byte[] bytes = hex ? document.hex().getBytes(StandardCharsets.US_ASCII) : document.bytes();
        Path temporary = Files.createTempFile(parent, ".edid-", ".tmp");
        try {
            Files.write(temporary, bytes);
            Files.move(temporary, target); // No replacement, including a target created during the write.
        } finally { Files.deleteIfExists(temporary); }
    }
    private EdidFiles() {}
}
