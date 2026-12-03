package com.vjstb.ledscheme.devicemanager;

import com.fasterxml.jackson.core.*;
import com.fasterxml.jackson.databind.*;
import com.vjstb.ledscheme.addon.ProjectReadView;
import java.io.IOException;
import java.nio.channels.*;
import java.nio.file.*;
import java.security.*;
import java.util.*;
import static com.vjstb.ledscheme.devicemanager.DeviceBindings.*;
import static java.nio.file.LinkOption.NOFOLLOW_LINKS;

/** Per-addon local data, outside project serialization. Call on an IO worker.
 * Reads never create files; explicit writes use an OS lock, revision check and
 * atomic replacement. Corrupt/newer data is not overwritten with an empty list. */
public final class BindingStore {
    private static final int MAX_BYTES = 2_000_000;
    private static final ObjectMapper JSON = new ObjectMapper(JsonFactory.builder()
            .streamReadConstraints(StreamReadConstraints.builder().maxNestingDepth(12).maxStringLength(512).build())
            .enable(StreamReadFeature.STRICT_DUPLICATE_DETECTION).build())
            .enable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES, DeserializationFeature.FAIL_ON_TRAILING_TOKENS,
                    DeserializationFeature.FAIL_ON_MISSING_CREATOR_PROPERTIES, DeserializationFeature.FAIL_ON_NULL_CREATOR_PROPERTIES,
                    DeserializationFeature.FAIL_ON_NULL_FOR_PRIMITIVES)
            .disable(DeserializationFeature.ACCEPT_FLOAT_AS_INT);
    private final Path directory;
    private record LegacyBinding(Reference reference, String deviceId, String adapterId) { }
    private record LegacyDocument(int schemaVersion, Scope scope, long revision, List<LegacyBinding> bindings) { }
    public BindingStore(Path directory) { this.directory = Objects.requireNonNull(directory).toAbsolutePath().normalize(); }
    public Document read(Scope scope) throws IOException {
        checkRoot(false); Path target = path(scope);
        if (!Files.exists(target, NOFOLLOW_LINKS)) return Document.empty(scope);
        if (!Files.isRegularFile(target, NOFOLLOW_LINKS)) throw new IOException("Файл привязок недоступен");
        byte[] bytes;
        try (var input = Files.newInputStream(target, NOFOLLOW_LINKS)) { bytes = input.readNBytes(MAX_BYTES + 1); }
        if (bytes.length > MAX_BYTES) throw new IOException("Файл привязок слишком велик");
        try {
            var tree = JSON.readTree(bytes);
            Document result;
            if (tree != null && tree.path("schemaVersion").isIntegralNumber() && tree.path("schemaVersion").intValue() == 1) {
                var legacy = JSON.treeToValue(tree, LegacyDocument.class);
                result = new Document(2, legacy.scope(), legacy.revision(), legacy.bindings().stream()
                        .map(b -> new Binding(b.reference(), b.deviceId(), b.adapterId())).toList());
            } else result = JSON.treeToValue(tree, Document.class);
            if (result == null || !scope.equals(result.scope())) throw new IllegalArgumentException("Scope mismatch");
            return result;
        } catch (RuntimeException | JsonProcessingException invalid) { throw new IOException("Не удалось прочитать привязки устройств", invalid); }
    }
    /** Caller passes the newest host snapshot, verified against the UI context.
     * A stale revision must be refreshed explicitly, never retried as overwrite. */
    public Document bind(ProjectReadView.Snapshot snapshot, ProjectReadView.Context expectedContext,
                         long expectedRevision, Binding binding) throws IOException {
        requireContext(snapshot, expectedContext);
        requireReference(snapshot, binding.reference());
        var source = snapshot.devices().stream().filter(d -> Reference.of(d).equals(binding.reference())).findFirst().orElseThrow();
        for (var port : binding.ports()) requirePort(source, port);
        return update(Scope.of(snapshot), expectedRevision, before -> {
            var next = new ArrayList<>(before.bindings()); next.removeIf(old -> old.reference().equals(binding.reference())); next.add(binding);
            return new Document(2, before.scope(), before.revision() + 1, next);
        });
    }
    public Document unbind(ProjectReadView.Snapshot snapshot, ProjectReadView.Context expectedContext,
                           long expectedRevision, Reference reference) throws IOException {
        requireContext(snapshot, expectedContext); Scope scope = Scope.of(snapshot); Objects.requireNonNull(reference);
        return update(scope, expectedRevision, before -> new Document(2, scope, before.revision() + 1,
                before.bindings().stream().filter(binding -> !binding.reference().equals(reference)).toList()));
    }
    static void requirePort(ProjectReadView.DeviceReference source, PortLink port) {
        var groups = source.ports().stream().filter(p -> p.sourceId().equals(port.groupId())).toList();
        if (groups.size() != 1 || groups.getFirst().count() == null || groups.getFirst().count() < port.index()
                || !Objects.equals(groups.getFirst().role(), port.projectRole())) throw error("port_changed", "Порт проекта изменился: обновите привязку");
        if (!port.projectRole().equals("UNKNOWN") && !port.physicalRole().equals("UNKNOWN") && !port.projectRole().equals(port.physicalRole()))
            throw error("port_role_mismatch", "Назначения портов не совпадают");
    }
    private static void requireContext(ProjectReadView.Snapshot snapshot, ProjectReadView.Context expected) {
        if (expected == null || !expected.equals(snapshot.context())) throw error("context_changed", "Проект или сцена изменились");
    }
    private Document update(Scope scope, long expectedRevision, java.util.function.UnaryOperator<Document> change) throws IOException {
        if (expectedRevision < 0) throw error("binding_changed", "Обновите список привязок");
        checkRoot(true); Path lockPath = directory.resolve(".bindings.lock");
        try (var channel = FileChannel.open(lockPath, StandardOpenOption.CREATE, StandardOpenOption.WRITE, NOFOLLOW_LINKS)) {
            FileLock lock;
            try { lock = channel.tryLock(); } catch (OverlappingFileLockException busy) { throw error("binding_busy", "Привязки сейчас изменяются в другом окне"); }
            if (lock == null) throw error("binding_busy", "Привязки сейчас изменяются в другом приложении");
            try (lock) {
                var before = read(scope);
                if (before.revision() != expectedRevision) throw error("binding_changed", "Привязки изменились: обновите список");
                var after = change.apply(before);
                byte[] bytes = JSON.writerWithDefaultPrettyPrinter().writeValueAsBytes(after);
                if (bytes.length > MAX_BYTES) throw error("binding_limit", "Слишком много данных привязок");
                backupLegacy(scope, before.revision());
                Path temporary = Files.createTempFile(directory, ".binding-", ".tmp");
                try {
                    try (var output = FileChannel.open(temporary, StandardOpenOption.WRITE)) {
                        var buffer = java.nio.ByteBuffer.wrap(bytes); while (buffer.hasRemaining()) output.write(buffer); output.force(true);
                    }
                    Files.move(temporary, path(scope), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
                } finally { Files.deleteIfExists(temporary); }
                return after;
            }
        }
    }
    private void backupLegacy(Scope scope, long revision) throws IOException {
        Path target = path(scope); if (!Files.exists(target, NOFOLLOW_LINKS)) return;
        byte[] previous = Files.readAllBytes(target);
        if (JSON.readTree(previous).path("schemaVersion").asInt() != 1) return;
        String digest;
        try { digest = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(previous)); }
        catch (NoSuchAlgorithmException impossible) { throw new IllegalStateException(impossible); }
        Path backup = directory.resolve(target.getFileName() + ".v1-" + revision + "-" + digest + ".bak");
        try { Files.write(backup, previous, StandardOpenOption.CREATE_NEW, StandardOpenOption.WRITE); }
        catch (FileAlreadyExistsException exists) {
            if (!Files.isRegularFile(backup, NOFOLLOW_LINKS) || !Arrays.equals(previous, Files.readAllBytes(backup))) throw new IOException("Резервная копия привязок повреждена");
        }
    }
    private void checkRoot(boolean create) throws IOException {
        if (Files.isSymbolicLink(directory)) throw new IOException("Каталог привязок не должен быть ссылкой");
        if (create) Files.createDirectories(directory);
        if (Files.exists(directory, NOFOLLOW_LINKS) && !Files.isDirectory(directory, NOFOLLOW_LINKS)) throw new IOException("Каталог привязок недоступен");
    }
    private Path path(Scope scope) {
        // IDs remain data, never path components; JSON keeps tuple boundaries unambiguous.
        try {
            byte[] key = JSON.writeValueAsBytes(Objects.requireNonNull(scope));
            String digest = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(key));
            return directory.resolve(digest + ".bindings.json");
        } catch (NoSuchAlgorithmException | JsonProcessingException impossible) { throw new IllegalStateException(impossible); }
    }
}
