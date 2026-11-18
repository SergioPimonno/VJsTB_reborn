package com.vjstb.ledscheme.api;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.vjstb.ledscheme.service.AppModel;
import java.io.IOException;
import java.nio.channels.FileChannel;
import java.nio.file.*;
import java.time.Instant;
import java.util.function.Function;
import static java.nio.file.StandardOpenOption.*;

/** Local engineer-owned rules, independent of tokens, projects and a particular agent provider.
 * Separate revision and an OS lock prevent lost updates between agents/processes; atomic replacement means
 * readers never observe a half-written profile. No application configuration or project is overwritten. */
public final class EngineerPreferences {
    private EngineerPreferences() { }
    private static final long MAX_BYTES = 4 * 1024 * 1024;
    private static final Object WRITE_LOCK = new Object();

    private static Path file(AppModel model) {
        if (model.getStore() == null) throw new ApiException(409, "preferences_unavailable", "У снимка нет постоянного хранилища");
        return model.getStore().getWorkspaceFile().toPath().toAbsolutePath().getParent()
                .resolve("api").resolve("engineer-preferences.json");
    }

    private static ObjectNode load(Path file) throws IOException {
        if (!Files.exists(file)) {
            ObjectNode root = ApiJson.MAPPER.createObjectNode().put("formatVersion", 1).put("revision", 0);
            root.putObject("profiles");
            return root;
        }
        if (Files.size(file) > MAX_BYTES) throw new IOException("Файл правил превышает 4 MiB");
        JsonNode root = ApiJson.MAPPER.readTree(Files.readAllBytes(file));
        if (root == null || !root.isObject() || root.path("formatVersion").asInt() != 1
                || !root.path("revision").isIntegralNumber() || root.path("revision").asLong(-1) < 0
                || !root.path("profiles").isObject()) throw new IOException("Некорректный формат файла правил; файл не перезаписан");
        // A syntactically valid JSON file may still be corrupt. Refuse it before any edit can erase bad entries.
        var profiles = root.path("profiles").fields();
        while (profiles.hasNext()) {
            var profile = profiles.next();
            if (!profile.getKey().matches("[A-Za-z0-9_.-]{1,80}") || !profile.getValue().isObject())
                throw new IOException("Некорректная запись профиля; файл не перезаписан");
            var rules = profile.getValue().fields();
            while (rules.hasNext()) {
                var entry = rules.next(); JsonNode rule = entry.getValue();
                if (!entry.getKey().matches("[A-Za-z0-9_.-]{1,80}") || !rule.isObject()
                        || !entry.getKey().equals(rule.path("id").asText()) || !rule.path("text").isTextual()
                        || !rule.path("source").isTextual() || !rule.path("updatedAt").isTextual()
                        || !rule.path("ruleVersion").canConvertToInt() || rule.path("ruleVersion").asInt() < 1
                        || !java.util.Set.of("engineer", "project", "scene", "task").contains(rule.path("scope").asText())
                        || !java.util.Set.of("explicit", "proposed").contains(rule.path("status").asText())
                        || (!rule.path("scope").asText().equals("engineer") && (!rule.path("targetId").isTextual() || rule.path("targetId").asText().isBlank())))
                    throw new IOException("Некорректная запись правила; файл не перезаписан");
            }
        }
        return (ObjectNode) root;
    }

    public static String profile(JsonNode p) {
        return identifier(p.path("profileId").asText("default"), "profileId");
    }

    private static String identifier(String value, String field) {
        if (!value.matches("[A-Za-z0-9_.-]{1,80}")) throw ApiException.badRequest(field + ": 1–80 латинских букв, цифр, '.', '_' или '-'");
        return value;
    }

    public static ObjectNode read(AppModel model, String profile) {
        identifier(profile, "profileId");
        try { return view(load(file(model)), profile); }
        catch (IOException e) { throw new ApiException(500, "preferences_read_failed", e.getMessage()); }
    }

    private static ObjectNode view(ObjectNode root, String profile) {
        ObjectNode out = ApiJson.MAPPER.createObjectNode().put("profileId", profile)
                .put("memoryRevision", root.path("revision").asLong()).put("formatVersion", 1);
        var rules = out.putArray("rules");
        root.path("profiles").path(profile).elements().forEachRemaining(rule -> rules.add(rule.deepCopy()));
        return out;
    }

    public static ObjectNode set(AppModel model, JsonNode p) {
        String profile = profile(p), id = identifier(ApiJson.requireText(p, "ruleId"), "ruleId");
        String text = bounded(p, "text", 4000), source = bounded(p, "source", 1000);
        String scope = p.path("scope").asText(), status = p.path("status").asText();
        String target = ApiJson.optText(p, "targetId");
        if (scope.equals("engineer") && target != null) throw ApiException.badRequest("Для общего правила targetId не нужен");
        if (!scope.equals("engineer") && (target == null || target.isBlank())) throw ApiException.badRequest("Для project/scene/task нужен targetId");
        if (target != null && target.length() > 200) throw ApiException.badRequest("targetId длиннее 200 символов");
        ObjectNode rule = ApiJson.MAPPER.createObjectNode().put("id", id).put("text", text).put("source", source)
                .put("scope", scope).put("status", status).put("updatedAt", Instant.now().toString());
        if (target != null) rule.put("targetId", target);
        return edit(model, profile, p, root -> {
            ObjectNode profiles = (ObjectNode) root.get("profiles");
            ObjectNode rules = profiles.has(profile) ? requireObject(profiles.get(profile)) : profiles.putObject(profile);
            if (!rules.has(id) && rules.size() >= 500) throw ApiException.badRequest("Не более 500 правил на профиль");
            if (profiles.size() > 100) throw ApiException.badRequest("Не более 100 профилей");
            rule.put("ruleVersion", rules.path(id).path("ruleVersion").asInt(0) + 1);
            rules.set(id, rule);
            return root;
        });
    }

    public static ObjectNode delete(AppModel model, JsonNode p) {
        String profile = profile(p), id = identifier(ApiJson.requireText(p, "ruleId"), "ruleId");
        return edit(model, profile, p, root -> {
            JsonNode rules = root.path("profiles").path(profile);
            if (!rules.has(id)) throw ApiException.notFound("Нет правила " + id);
            requireObject(rules).remove(id); // forgetting removes the content rather than keeping a hidden history
            return root;
        });
    }

    private static ObjectNode requireObject(JsonNode node) {
        if (!node.isObject()) throw new ApiException(500, "preferences_read_failed", "Некорректная запись профиля");
        return (ObjectNode) node;
    }

    private static String bounded(JsonNode p, String name, int max) {
        String value = ApiJson.requireText(p, name).trim();
        if (value.length() > max) throw ApiException.badRequest(name + " длиннее " + max + " символов");
        return value;
    }

    private static ObjectNode edit(AppModel model, String profile, JsonNode p, Function<ObjectNode, ObjectNode> edit) {
        long expected = p.path("memoryRevision").asLong(-1);
        if (expected < 0) throw ApiException.badRequest("Нужна memoryRevision из agent.preferences.get");
        Path file = file(model);
        synchronized (WRITE_LOCK) {
            try {
                Files.createDirectories(file.getParent());
                try (FileChannel channel = FileChannel.open(file.resolveSibling("engineer-preferences.lock"), CREATE, WRITE);
                     var lock = channel.tryLock()) {
                    if (lock == null) throw new ApiException(409, "preferences_busy", "Другой процесс сохраняет правила; повторите чтение позже");
                    ObjectNode root = load(file);
                    if (root.path("revision").asLong() != expected) throw new ApiException(409, "preferences_conflict", "Правила изменились: перечитайте agent.preferences.get");
                    edit.apply(root);
                    root.put("revision", expected + 1);
                    byte[] bytes = ApiJson.MAPPER.writerWithDefaultPrettyPrinter().writeValueAsBytes(root);
                    if (bytes.length > MAX_BYTES) throw ApiException.badRequest("Набор правил превышает 4 MiB");
                    Path tmp = Files.createTempFile(file.getParent(), "engineer-rules-", ".tmp");
                    try {
                        try (FileChannel output = FileChannel.open(tmp, WRITE, TRUNCATE_EXISTING)) {
                            var buffer = java.nio.ByteBuffer.wrap(bytes);
                            while (buffer.hasRemaining()) output.write(buffer);
                            output.force(true);
                        }
                        // No non-atomic fallback: a failed save must leave the previous profile intact.
                        Files.move(tmp, file, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
                    } finally { Files.deleteIfExists(tmp); }
                    return view(root, profile);
                }
            } catch (java.nio.channels.OverlappingFileLockException e) {
                throw new ApiException(409, "preferences_busy", "Другой процесс сохраняет правила");
            } catch (IOException e) { throw new ApiException(500, "preferences_write_failed", e.getMessage()); }
        }
    }
}
