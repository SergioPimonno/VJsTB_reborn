package com.vjstb.ledscheme.api;

import com.vjstb.ledscheme.theme.ThemeLibrary;

import com.vjstb.ledscheme.theme.ThemeCodec;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.vjstb.ledscheme.service.AppModel;
import com.vjstb.ledscheme.store.WorkspaceStore;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.api.parallel.ResourceLock;
import org.junit.jupiter.api.parallel.Resources;
import static org.junit.jupiter.api.Assertions.*;

/** A caller can preview a theme with a read token. Only an authorized write may change the next launch. */
@ResourceLock(Resources.SYSTEM_PROPERTIES)
class ThemeApiTest {
    private static final String THEME = """
            {"version":1,"name":"Midnight","colors":{"background":"#101820","surface":"#263443",
            "text":"#ffffff","accent":"#55aaff"},"windows":[]}
            """;
    private final ApiCaller reader = new ApiCaller("reader", "r", Set.of(ApiScope.READ));
    private final ApiCaller writer = new ApiCaller("writer", "w", Set.of(ApiScope.WRITE));
    @TempDir Path dir;
    private String previousData;
    private ApiRuntime runtime;

    @BeforeEach void setUp() {
        previousData = System.setProperty("ave.data", dir.toString());
        var model = new AppModel(new WorkspaceStore(dir.resolve("workspace.json").toFile()));
        runtime = new ApiRuntime(model, ExternalApi.defaultRegistry());
    }

    @AfterEach void restoreDataDirectory() {
        if (previousData == null) System.clearProperty("ave.data");
        else System.setProperty("ave.data", previousData);
    }

    private ObjectNode json(String value) {
        return ApiJson.MAPPER.createObjectNode().put("json", value);
    }

    private JsonNode call(ApiCaller caller, String operation, JsonNode params) {
        return ApiJson.MAPPER.valueToTree(runtime.invoke(caller, operation, params, null).result());
    }

    @Test void validationIsReadOnlyAndWritesTakeEffectOnRestartOutsideSceneUndo() throws Exception {
        long revision = runtime.revision();
        int undoDepth = runtime.model().undoDepth();
        JsonNode checked = call(reader, "theme.validate", json(THEME));
        assertEquals("Midnight", checked.path("name").textValue());
        assertEquals(1, checked.path("version").intValue());
        assertNull(ThemeLibrary.current());

        assertEquals("missing_scope", assertThrows(ApiException.class,
                () -> call(reader, "theme.import", json(THEME))).code());
        assertNull(ThemeLibrary.current());
        JsonNode installed = call(writer, "theme.import", json(THEME));
        assertEquals(checked.get("name"), installed.get("name"));
        assertEquals(checked.get("version"), installed.get("version"));
        assertTrue(installed.path("restartRequired").asBoolean());
        assertEquals("missing_scope", assertThrows(ApiException.class,
                () -> call(reader, "theme.reset", null)).code());
        assertEquals(ThemeCodec.parse(THEME), ThemeLibrary.current());

        assertTrue(call(writer, "theme.reset", null).path("restartRequired").asBoolean());
        assertNull(ThemeLibrary.current());
        assertEquals(revision, runtime.revision());
        assertEquals(undoDepth, runtime.model().undoDepth());
    }

    @Test void bothOperationsRejectPathsUnknownFieldsAndMalformedThemesWithoutReplacingTheStoredTheme() throws Exception {
        call(writer, "theme.import", json(THEME));
        Path file = Files.writeString(dir.resolve("input.json"), THEME);
        for (String operation : List.of("theme.validate", "theme.import")) {
            ApiCaller caller = operation.equals("theme.validate") ? reader : writer;
            for (JsonNode invalid : List.of(ApiJson.MAPPER.createObjectNode(), json(file.toString()),
                    json(THEME).put("path", file.toString()), ApiJson.MAPPER.createObjectNode().put("json", 1),
                    json(THEME + "{}"), json(THEME.replace("#55aaff", "blue")))) {
                assertEquals(400, assertThrows(ApiException.class, () -> call(caller, operation, invalid)).status());
            }
        }
        assertEquals(400, assertThrows(ApiException.class, () -> call(writer, "theme.reset", json(THEME))).status());
        assertEquals(ThemeCodec.parse(THEME), ThemeLibrary.current());
    }

    @Test void validInputWithAnUnwritableStoreIsAServerError() throws Exception {
        Path file = Files.createFile(dir.resolve("regular-file"));
        System.setProperty("ave.data", file.toString());
        assertEquals(500, assertThrows(ApiException.class, () -> call(writer, "theme.import", json(THEME))).status());
    }

    @Test void listAndSelectUseStableIdsAndResetRetainsTheLibrary() throws Exception {
        assertTrue(call(reader, "theme.list", null).get("selectedId").isNull());
        call(writer, "theme.import", json(THEME));
        String first = call(reader, "theme.list", null).get("selectedId").textValue();
        call(writer, "theme.import", json(THEME));
        var list = call(reader, "theme.list", null);
        assertEquals(2, list.get("entries").size());
        assertNotEquals(first, list.get("selectedId").textValue());
        var select = ApiJson.MAPPER.createObjectNode().put("id", first);
        assertEquals("missing_scope", assertThrows(ApiException.class,
                () -> call(reader, "theme.select", select)).code());
        assertEquals(first, call(writer, "theme.select", select).get("selectedId").textValue());
        assertEquals(first, call(reader, "theme.list", null).get("selectedId").textValue());
        for (var invalid : List.of(ApiJson.MAPPER.createObjectNode(), select.deepCopy().put("id", "../foo"),
                select.deepCopy().put("id", 1))) {
            assertEquals(400, assertThrows(ApiException.class, () -> call(writer, "theme.select", invalid)).status());
        }
        assertTrue(call(writer, "theme.select", select.putNull("id")).get("selectedId").isNull());
        assertNull(ThemeLibrary.current());
        call(writer, "theme.reset", null);
        assertEquals(list.get("entries"), call(reader, "theme.list", null).get("entries"));
    }
}
