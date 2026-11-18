package com.vjstb.ledscheme.api;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.vjstb.ledscheme.service.AppModel;
import com.vjstb.ledscheme.store.WorkspaceStore;
import java.nio.file.*;
import java.util.EnumSet;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import static org.junit.jupiter.api.Assertions.*;

/** Engineers should not repeat drawing rules after changing agents; concurrent edits must not lose corrections. */
class EngineerPreferencesTest {
    @TempDir Path dir;
    final ApiCaller writer = new ApiCaller("agent A", "token-a", EnumSet.of(ApiScope.READ, ApiScope.WRITE));
    final ApiCaller reader = new ApiCaller("agent B", "token-b", EnumSet.of(ApiScope.READ));
    ApiRuntime runtime() { return new ApiRuntime(new AppModel(new WorkspaceStore(dir.resolve("workspace.json").toFile())), ExternalApi.defaultRegistry()); }
    JsonNode call(ApiRuntime r, ApiCaller c, String op, JsonNode p) { return ApiJson.MAPPER.valueToTree(r.invoke(c, op, p, null).result()); }
    ObjectNode rule(int revision) {
        return ApiJson.MAPPER.createObjectNode().put("ruleId", "signal.layout").put("memoryRevision", revision)
                .put("text", "Контроллеры слева, экраны справа").put("scope", "engineer")
                .put("status", "explicit").put("source", "Явное указание инженера");
    }
    @Test void rulesSurviveNewRuntimeAndTokenWithoutRequiringAProject() {
        ApiRuntime a = runtime(); long rev = a.revision();
        assertEquals(0, call(a, reader, "agent.preferences.get", null).path("memoryRevision").asInt());
        assertFalse(Files.exists(dir.resolve("api/engineer-preferences.json")));
        JsonNode saved = call(a, writer, "agent.preferences.set", rule(0));
        assertEquals(1, saved.path("memoryRevision").asInt());
        assertEquals(rev, a.revision());
        assertEquals(0, a.model().undoDepth()); assertNull(a.model().getCurrentProject());
        ApiRuntime b = runtime();
        assertEquals(saved, call(b, reader, "agent.preferences.get", null));
        assertEquals(403, assertThrows(ApiException.class, () -> call(b, reader, "agent.preferences.set", rule(1))).status());
    }
    @Test void staleMemoryRevisionsAndInvalidScopesCannotOverwriteRules() throws Exception {
        ApiRuntime r = runtime();
        call(r, writer, "agent.preferences.set", rule(0));
        Path file = dir.resolve("api/engineer-preferences.json"); byte[] old = Files.readAllBytes(file);
        assertEquals("preferences_conflict", assertThrows(ApiException.class,
                () -> call(r, writer, "agent.preferences.set", rule(0).put("text", "wrong"))).code());
        assertArrayEquals(old, Files.readAllBytes(file));
        assertEquals(400, assertThrows(ApiException.class,
                () -> call(r, writer, "agent.preferences.set", rule(1).put("scope", "project"))).status());
        assertArrayEquals(old, Files.readAllBytes(file));
        JsonNode revised = call(r, writer, "agent.preferences.set", rule(1).put("text", "Сверху вниз"));
        assertEquals(1, revised.path("rules").size());
        assertEquals(2, revised.path("rules").get(0).path("ruleVersion").asInt());
        JsonNode removed = call(r, writer, "agent.preferences.delete", ApiJson.MAPPER.createObjectNode()
                .put("ruleId", "signal.layout").put("memoryRevision", 2));
        assertTrue(removed.path("rules").isEmpty());
        assertFalse(Files.readString(file).contains("Сверху вниз"));
    }
    @Test void profilesAreSeparateAndCorruptFileIsNeverSilentlyReplaced() throws Exception {
        ApiRuntime r = runtime();
        call(r, writer, "agent.preferences.set", rule(0).put("profileId", "engineer-b"));
        assertTrue(call(r, reader, "agent.preferences.get", null).path("rules").isEmpty());
        assertEquals(400, assertThrows(ApiException.class, () -> call(r, reader, "agent.preferences.get",
                ApiJson.MAPPER.createObjectNode().put("profileId", "../../outside"))).status());
        Path file = dir.resolve("api/engineer-preferences.json"); Files.writeString(file, "broken");
        assertEquals(500, assertThrows(ApiException.class, () -> call(r, writer, "agent.preferences.set", rule(1))).status());
        assertEquals("broken", Files.readString(file));
        String badProfile = "{\"formatVersion\":1,\"revision\":1,\"profiles\":{\"default\":[]}}";
        Files.writeString(file, badProfile);
        assertEquals(500, assertThrows(ApiException.class, () -> call(r, reader, "agent.preferences.get", null)).status());
        assertEquals(500, assertThrows(ApiException.class, () -> call(r, writer, "agent.preferences.set", rule(1))).status());
        assertEquals(badProfile, Files.readString(file));
    }
}
