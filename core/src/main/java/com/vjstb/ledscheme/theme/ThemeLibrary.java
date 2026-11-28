package com.vjstb.ledscheme.theme;

import com.fasterxml.jackson.core.JsonParser;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.vjstb.ledscheme.AppPaths;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.regex.Pattern;

/** A local library. Selection and documents are committed in one atomic file replacement. */
public final class ThemeLibrary {
    private static final ObjectMapper JSON = new ObjectMapper()
            .enable(JsonParser.Feature.STRICT_DUPLICATE_DETECTION)
            .enable(DeserializationFeature.FAIL_ON_TRAILING_TOKENS);
    private static final Pattern ID = Pattern.compile("[0-9a-f]{8}(?:-[0-9a-f]{4}){3}-[0-9a-f]{12}");

    private ThemeLibrary() {}

    public record Entry(String id, String name) {}
    public record Snapshot(List<Entry> entries, String selectedId) {}

    public static List<Entry> list() throws IOException {
        return snapshot().entries();
    }

    /** API list response, including selection from the very same read. */
    public static Snapshot snapshot() throws IOException {
        return locked(state -> {
            List<Entry> entries = new ArrayList<>();
            var ids = state.themes.fieldNames();
            while (ids.hasNext()) {
                String id = ids.next();
                entries.add(new Entry(id, state.load(id).name()));
            }
            return new Snapshot(List.copyOf(entries), state.selected);
        });
    }

    public static String selectedId() throws IOException {
        return locked(state -> state.selected);
    }

    public static VisualTheme load(String id) throws IOException {
        if (BuiltInThemes.contains(id)) return BuiltInThemes.load(id);
        return locked(state -> state.load(id));
    }

    public static Entry save(String id, String json) throws IOException {
        VisualTheme theme = ThemeCodec.parse(json);
        return locked(state -> new Entry(state.save(id, json), theme.name()));
    }

    public static void delete(String id) throws IOException {
        locked(state -> {
            state.requireId(id);
            state.themes.remove(id);
            if (id.equals(state.selected)) state.selected = "builtin-classic";
            state.dirty = true;
            return null;
        });
    }

    public static java.util.Map<String,VisualTheme> styles() throws IOException {
        return locked(state -> {
            var result = new java.util.LinkedHashMap<String,VisualTheme>();
            var entries = state.styles.fields();
            while (entries.hasNext()) {
                var entry = entries.next();
                result.put(entry.getKey(), ThemeCodec.parse(entry.getValue().textValue()));
            }
            return result;
        });
    }

    public static String saveStyle(String json) throws IOException {
        ThemeCodec.parse(json);
        return locked(state -> {
            String id = UUID.randomUUID().toString();
            state.styles.put(id, json);
            state.dirty = true;
            return id;
        });
    }

    public static void deleteStyle(String id) throws IOException {
        locked(state -> {
            if (!state.styles.has(id)) throw new UnknownEntryException();
            state.styles.remove(id);
            state.dirty = true;
            return null;
        });
    }

    public static void select(String id) throws IOException {
        locked(state -> {
            if (id != null && !BuiltInThemes.contains(id)) state.load(id);
            if (!java.util.Objects.equals(id, state.selected)) {
                state.selected = id;
                state.dirty = true;
            }
            return null;
        });
    }

    public static VisualTheme current() throws IOException {
        return locked(state -> state.selected == null ? null : BuiltInThemes.contains(state.selected) ? BuiltInThemes.load(state.selected) : state.load(state.selected));
    }

    public static VisualTheme install(String json) throws IOException {
        VisualTheme theme = ThemeCodec.parse(json);
        return locked(state -> {
            state.selected = state.save(null, json);
            return theme;
        });
    }

    public static final class UnknownEntryException extends IOException {
        private UnknownEntryException() { super("Unknown theme library ID"); }
    }

    private static final class State {
        private final ObjectNode themes;
        private ObjectNode styles = JSON.createObjectNode();
        private String selected;
        private boolean dirty;

        State(ObjectNode themes, String selected) {
            this.themes = themes;
            this.selected = selected;
        }

        void requireId(String id) throws IOException {
            if (id == null || !ID.matcher(id).matches() || !themes.has(id)) throw new UnknownEntryException();
        }

        VisualTheme load(String id) throws IOException {
            requireId(id);
            return ThemeCodec.parse(themes.get(id).textValue());
        }

        String save(String id, String json) throws IOException {
            if (id == null) {
                do { id = UUID.randomUUID().toString(); } while (themes.has(id));
            } else {
                requireId(id);
            }
            themes.put(id, json);
            dirty = true;
            return id;
        }
    }

    @FunctionalInterface
    private interface Operation<T> {
        T apply(State state) throws IOException;
    }

    // JVM synchronization prevents overlapping FileLock requests in this process. A stable
    // sibling lock protects read/modify/replace across desktop and API processes as well.
    private static synchronized <T> T locked(Operation<T> op) throws IOException {
        Path dir = AppPaths.dataDir().toPath();
        Files.createDirectories(dir);
        try (FileChannel channel = FileChannel.open(dir.resolve("theme-library.lock"),
                StandardOpenOption.CREATE, StandardOpenOption.WRITE); var lock = channel.lock()) {
            Path library = dir.resolve("theme-library.json");
            State state;
            try {
                state = read(library);
            } catch (NoSuchFileException absent) {
                state = migrate(dir, library);
            }
            T result = op.apply(state);
            if (state.dirty) write(library, state);
            return result;
        }
    }

    private static State read(Path path) throws IOException {
        JsonNode doc;
        try (var input = Files.newInputStream(path)) {
            doc = JSON.readTree(input);
        }
        if (doc == null || !doc.path("version").isIntegralNumber() || !doc.path("version").canConvertToInt()
                || doc.path("version").intValue() != 1 || !(doc.get("themes") instanceof ObjectNode themes)
                || !doc.has("selectedId")) throw new IOException("Invalid theme library");
        var fields = themes.fields();
        while (fields.hasNext()) {
            var field = fields.next();
            if (!ID.matcher(field.getKey()).matches() || !field.getValue().isTextual())
                throw new IOException("Invalid theme library entry");
        }
        JsonNode selected = doc.get("selectedId");
        if (!selected.isNull() && (!selected.isTextual() || (!themes.has(selected.textValue()) && !BuiltInThemes.contains(selected.textValue()))))
            throw new IOException("Invalid theme library selection");
        var state = new State(themes, selected.textValue());
        if (doc.has("styles")) {
            if (!(doc.get("styles") instanceof ObjectNode styles)) throw new IOException("Invalid style library");
            state.styles = styles;
        }
        return state;
    }

    private static State migrate(Path dir, Path library) throws IOException {
        State state = new State(JSON.createObjectNode(), null);
        Path legacy = dir.resolve("visual-theme.json");
        String json;
        try (var input = Files.newInputStream(legacy)) {
            byte[] bytes = input.readNBytes(ThemeCodec.MAX_BYTES + 1);
            if (bytes.length > ThemeCodec.MAX_BYTES) throw new IOException("Legacy theme exceeds 64 KiB");
            json = StandardCharsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(bytes)).toString();
        } catch (NoSuchFileException absent) {
            return state;
        }
        ThemeCodec.parse(json);
        state.selected = state.save(null, json);
        write(library, state);
        // If interrupted here, the committed library is authoritative on the next read.
        Files.delete(legacy);
        return state;
    }

    private static void write(Path library, State state) throws IOException {
        ObjectNode doc = JSON.createObjectNode().put("version", 1).put("selectedId", state.selected);
        doc.set("themes", state.themes);
        doc.set("styles", state.styles);
        Path tmp = Files.createTempFile(library.getParent(), "theme-library-", ".tmp");
        try {
            try (FileChannel output = FileChannel.open(tmp, StandardOpenOption.WRITE)) {
                ByteBuffer bytes = ByteBuffer.wrap(JSON.writeValueAsBytes(doc));
                while (bytes.hasRemaining()) output.write(bytes);
                output.force(true);
            }
            Files.move(tmp, library, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
            state.dirty = false;
        } finally {
            Files.deleteIfExists(tmp);
        }
    }
}
