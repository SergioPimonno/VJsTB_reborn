package com.vjstb.ledscheme.edidui;

import com.fasterxml.jackson.core.JsonFactory;
import com.fasterxml.jackson.core.StreamReadConstraints;
import com.fasterxml.jackson.core.StreamReadFeature;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.vjstb.ledscheme.deviceedid.EdidReader;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Base64;
import java.util.Comparator;
import java.util.HexFormat;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

/** Local immutable EDID documents. Provenance is a user's declaration, never an authentication or hardware verdict. */
public final class EdidTemplateStore {
    public static final String EXTENSION = ".edid-template.json";
    public static final int MAX_FILE_BYTES = 131_072, MAX_ENTRIES = 1_000;
    private static final ObjectMapper JSON = new ObjectMapper(JsonFactory.builder()
            .streamReadConstraints(StreamReadConstraints.builder().maxNestingDepth(12).maxStringLength(MAX_FILE_BYTES).build())
            .enable(StreamReadFeature.STRICT_DUPLICATE_DETECTION).build())
            .enable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES, DeserializationFeature.FAIL_ON_TRAILING_TOKENS,
                    DeserializationFeature.FAIL_ON_NUMBERS_FOR_ENUMS)
            .disable(DeserializationFeature.ACCEPT_FLOAT_AS_INT);

    public enum Scope { PERSONAL, TEAM }
    public enum Origin { UNKNOWN, SYNTHETIC, CALCULATED, CAPTURED, OFFICIAL_DOCUMENT }
    public enum Claim { UNVERIFIED, CALCULATED, VERIFIED_HARDWARE, OFFICIAL_DOCUMENT }
    public record Metadata(String title, Scope scope, String ownerLabel, String manufacturer, String model,
                           String port, String mode, String deviceVersion, Origin origin, String source,
                           Claim claim, String evidence) {
        public Metadata {
            title = required(title, "title", 120); Objects.requireNonNull(scope, "scope");
            ownerLabel = required(ownerLabel, "ownerLabel", 120);
            manufacturer = required(manufacturer, "manufacturer", 120); model = required(model, "model", 120);
            port = required(port, "port", 120); mode = required(mode, "mode", 256);
            deviceVersion = required(deviceVersion, "deviceVersion", 120); Objects.requireNonNull(origin, "origin");
            source = required(source, "source", 2048); Objects.requireNonNull(claim, "claim");
            evidence = optional(evidence, "evidence", 4096);
            if (claim != Claim.UNVERIFIED && evidence.isBlank()) throw new IllegalArgumentException("Claim requires evidence");
            if (claim == Claim.VERIFIED_HARDWARE && (origin == Origin.SYNTHETIC || origin == Origin.CALCULATED || origin == Origin.UNKNOWN))
                throw new IllegalArgumentException("Hardware claim requires a captured or official source");
            if (claim == Claim.OFFICIAL_DOCUMENT && origin != Origin.OFFICIAL_DOCUMENT)
                throw new IllegalArgumentException("Official claim requires an official source");
        }
    }
    public record Template(String id, Instant createdAt, Metadata metadata, String sha256, EdidReader.Document document) {}
    public record Summary(String id, Instant createdAt, Metadata metadata, String sha256, int bytes, boolean checksPassed) {}
    public record Problem(String file, String reason) {}
    public record Catalog(List<Summary> entries, List<Problem> problems) {
        public Catalog { entries = List.copyOf(entries); problems = List.copyOf(problems); }
    }
    // Keep wire types separate from the public immutable decoded document. No Jackson polymorphic typing.
    private record FileData(int schemaVersion, String id, String createdAt, Metadata metadata, String sha256, String edidBase64) {}
    private final Path directory;
    public EdidTemplateStore(Path directory) { this.directory = Objects.requireNonNull(directory).toAbsolutePath().normalize(); }
    public Path directory() { return directory; }

    /** No directory or background work is created by construction or reading an absent library. */
    public Catalog list() throws IOException {
        checkRoot(false);
        if (!Files.exists(directory)) return new Catalog(List.of(), List.of());
        List<Path> paths = new ArrayList<>();
        try (var stream = Files.newDirectoryStream(directory, "*" + EXTENSION)) {
            for (var file : stream) {
                if (paths.size() >= MAX_ENTRIES) throw new IOException("Library exceeds " + MAX_ENTRIES + " entries");
                paths.add(file);
            }
        }
        paths.sort(Comparator.comparing(p -> p.getFileName().toString()));
        List<Summary> entries = new ArrayList<>(); List<Problem> problems = new ArrayList<>();
        for (var file : paths) {
            try {
                Template item = readFile(file);
                if (!file.getFileName().toString().equals(item.id() + EXTENSION)) throw new IOException("Filename differs from template ID");
                entries.add(new Summary(item.id(), item.createdAt(), item.metadata(), item.sha256(), item.document().bytes().length, item.document().checksPassed()));
            } catch (IOException | IllegalArgumentException e) { problems.add(new Problem(file.getFileName().toString(), e.getMessage())); }
        }
        return new Catalog(entries, problems);
    }
    public Template load(String id) throws IOException {
        checkRoot(false); Template item = readFile(path(id));
        if (!item.id().equals(id)) throw new IOException("Stored template ID differs from filename");
        return item;
    }
    public Template save(Metadata metadata, EdidReader.Document document) throws IOException {
        Objects.requireNonNull(metadata); Objects.requireNonNull(document);
        var item = new Template(UUID.randomUUID().toString(), Instant.now(), metadata, digest(document.bytes()), document);
        store(item); return item;
    }
    /** Import keeps the ID and declared provenance. A matching local ID is never overwritten, even for equal bytes. */
    public Template importFile(Path file) throws IOException { Template item = readFile(file); store(item); return item; }
    /** Explicit immutable transfer; origin, ID, date and declared claim remain exactly as saved. */
    public Template copyTo(String id, EdidTemplateStore destination) throws IOException {
        Objects.requireNonNull(destination); Template item = load(id); destination.store(item); return item;
    }
    public void exportFile(String id, Path target) throws IOException {
        extension(target); Template item = load(id); writeNew(target, encode(item));
    }
    private void store(Template item) throws IOException {
        checkRoot(true);
        // The small bounded catalog is scanned on explicit writes, not polled or kept in memory at idle.
        try (var files = Files.newDirectoryStream(directory, "*" + EXTENSION)) {
            int count = 0; for (var ignored : files) if (++count >= MAX_ENTRIES) throw new IOException("Library is full");
        }
        writeNew(path(item.id()), encode(item));
    }
    private Path path(String id) { validId(id); return directory.resolve(id + EXTENSION); }
    private void checkRoot(boolean create) throws IOException {
        if (Files.isSymbolicLink(directory)) throw new IOException("Library root must not be a symbolic link");
        if (create) Files.createDirectories(directory);
        if (Files.exists(directory) && !Files.isDirectory(directory)) throw new IOException("Library root is not a directory");
    }
    /** Reads one bounded portable template, rejecting duplicate/unknown fields and mismatched hashes. */
    public static Template readFile(Path file) throws IOException {
        extension(file);
        if (!Files.isRegularFile(file, LinkOption.NOFOLLOW_LINKS)) throw new IOException("Expected a regular template file");
        byte[] bytes;
        try (var input = Files.newInputStream(file, LinkOption.NOFOLLOW_LINKS)) { bytes = input.readNBytes(MAX_FILE_BYTES + 1); }
        if (bytes.length > MAX_FILE_BYTES) throw new IOException("Template exceeds size limit");
        try {
            FileData data = JSON.readValue(bytes, FileData.class);
            if (data == null || data.schemaVersion() != 1) throw new IllegalArgumentException("Unsupported template schema");
            validId(data.id()); Instant at = Instant.parse(required(data.createdAt(), "createdAt", 40));
            Objects.requireNonNull(data.metadata(), "metadata");
            if (data.sha256() == null || !data.sha256().matches("[0-9a-f]{64}")) throw new IllegalArgumentException("Invalid SHA-256");
            if (data.edidBase64() == null || data.edidBase64().length() > ((EdidReader.MAX_BYTES + 2) / 3) * 4)
                throw new IllegalArgumentException("EDID payload exceeds size limit");
            byte[] raw = Base64.getDecoder().decode(data.edidBase64());
            if (!digest(raw).equals(data.sha256())) throw new IllegalArgumentException("EDID SHA-256 mismatch");
            return new Template(data.id(), at, data.metadata(), data.sha256(), EdidReader.read(raw));
        } catch (RuntimeException e) { throw new IOException("Invalid template: " + e.getMessage(), e); }
    }
    private static byte[] encode(Template item) throws IOException {
        byte[] bytes = JSON.writerWithDefaultPrettyPrinter().writeValueAsBytes(new FileData(1, item.id(), item.createdAt().toString(),
                item.metadata(), item.sha256(), Base64.getEncoder().encodeToString(item.document().bytes())));
        if (bytes.length > MAX_FILE_BYTES) throw new IOException("Template exceeds size limit");
        return bytes;
    }
    private static void writeNew(Path file, byte[] bytes) throws IOException {
        Path target = file.toAbsolutePath().normalize();
        if (Files.exists(target, LinkOption.NOFOLLOW_LINKS)) throw new java.nio.file.FileAlreadyExistsException(target.toString());
        if (target.getParent() == null || !Files.isDirectory(target.getParent())) throw new IOException("Output directory must exist");
        Path temporary = Files.createTempFile(target.getParent(), ".edid-template-", ".tmp");
        try { Files.write(temporary, bytes); Files.move(temporary, target); }
        finally { Files.deleteIfExists(temporary); }
    }
    private static void extension(Path file) {
        Objects.requireNonNull(file);
        if (file.getFileName() == null || !file.getFileName().toString().endsWith(EXTENSION)) throw new IllegalArgumentException("Expected " + EXTENSION);
    }
    private static void validId(String id) {
        if (id == null || !id.matches("[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}"))
            throw new IllegalArgumentException("Invalid template ID");
    }
    private static String required(String value, String name, int maximum) {
        value = optional(value, name, maximum); if (value.isBlank()) throw new IllegalArgumentException(name + " is required"); return value;
    }
    private static String optional(String value, String name, int maximum) {
        if (value == null || value.length() > maximum || value.chars().anyMatch(c -> c < 32 && c != '\n' && c != '\t'))
            throw new IllegalArgumentException("Invalid " + name);
        return value.strip();
    }
    private static String digest(byte[] bytes) {
        try { return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes)); }
        catch (NoSuchAlgorithmException impossible) { throw new AssertionError(impossible); }
    }
}
