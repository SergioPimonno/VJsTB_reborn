package com.vjstb.ledscheme.ui;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.vjstb.ledscheme.api.*;
import com.vjstb.ledscheme.service.AppModel;
import com.vjstb.ledscheme.settings.SettingsManager;
import com.vjstb.ledscheme.settings.SettingsStore;
import com.vjstb.ledscheme.store.WorkspaceStore;
import com.vjstb.ledscheme.theme.BuiltInThemes;
import com.vjstb.ledscheme.theme.ThemeLibrary;
import com.vjstb.ledscheme.theme.ThemeStore;
import java.awt.GraphicsEnvironment;
import java.nio.file.Path;
import java.util.List;
import java.util.Set;
import javax.swing.SwingUtilities;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.api.parallel.ResourceLock;
import org.junit.jupiter.api.parallel.Resources;
import static org.junit.jupiter.api.Assertions.*;

/** An agent with no screen can list, take, edit, check and save a theme through the external API alone. */
@ResourceLock(Resources.SYSTEM_PROPERTIES)
class ThemeStudioApiTest {
    private final ApiCaller reader = new ApiCaller("reader", "r", Set.of(ApiScope.READ));
    private final ApiCaller writer = new ApiCaller("writer", "w", Set.of(ApiScope.READ, ApiScope.WRITE));
    @TempDir Path dir;
    private String previousData;
    private ApiRuntime runtime;

    @BeforeEach void setUp() throws Exception {
        previousData = System.setProperty("ave.data", dir.toString());
        runtime = new ApiRuntime(new AppModel(new WorkspaceStore(dir.resolve("workspace.json").toFile())),
                ExternalApi.defaultRegistry());
        ThemeStudioApi.attach(null, null);
        // A previous test's draft must not leak: start from a known one each time where a test needs it.
    }

    @AfterEach void restore() {
        ThemeStudioApi.attach(null, null);
        if (previousData == null) System.clearProperty("ave.data"); else System.setProperty("ave.data", previousData);
    }

    private JsonNode call(ApiCaller caller, String operation, ObjectNode params) {
        return ApiJson.MAPPER.valueToTree(runtime.invoke(caller, operation, params, null).result());
    }

    private ObjectNode params() { return ApiJson.MAPPER.createObjectNode(); }

    private ObjectNode op(String kind, String path, Object value) {
        ObjectNode op = params().put("op", kind).put("path", path);
        if (value != null) op.set("value", ApiJson.MAPPER.valueToTree(value));
        return op;
    }

    private ObjectNode patch(ObjectNode... ops) {
        ObjectNode p = params();
        var list = p.putArray("ops");
        for (var o : ops) list.add(o);
        return p;
    }

    @Test void catalogWithoutAWindowStillListsEverythingStaticAndSaysWhatIsMissing() {
        JsonNode catalog = call(reader, "theme.catalog", params());
        assertFalse(catalog.path("windowOpen").asBoolean());
        assertEquals(7, catalog.path("stages").size());
        assertEquals("setup", catalog.path("stages").get(0).path("id").asText());
        assertTrue(catalog.path("stages").get(0).path("required").asBoolean());
        assertEquals(List.of("classic", "guide", "workspaces"),
                ApiJson.MAPPER.convertValue(catalog.at("/format/shell"), List.class));
        assertTrue(catalog.at("/format/windowActions").toString().contains("settings"));
        assertEquals(64, catalog.at("/limits/buttonsPerWindow").asInt());
        assertEquals(6, catalog.path("inspectors").size());
        var parameters = catalog.path("parameters");
        assertEquals(15, parameters.size());
        for (var parameter : parameters) {
            assertFalse(parameter.at("/label/ru").asText().isBlank());
            assertFalse(parameter.at("/label/en").asText().isBlank());
            boolean writable = parameter.path("writable").asBoolean();
            assertEquals(writable, parameter.path("kinds").toString().contains("slider"));
        }
        assertTrue(catalog.has("commands"));
        assertEquals(0, catalog.path("elements").size());
        // A section filter returns just that section; unknown names are a client error.
        JsonNode only = call(reader, "theme.catalog", params().set("sections", ApiJson.MAPPER.createArrayNode().add("stages")));
        assertTrue(only.has("stages"));
        assertFalse(only.has("parameters"));
        assertEquals(400, assertThrows(ApiException.class, () -> call(reader, "theme.catalog",
                params().set("sections", ApiJson.MAPPER.createArrayNode().add("nope")))).status());
    }

    @Test void everyBuiltInThemeComesBackAsADocumentThatParsesAndRoundTrips() throws Exception {
        for (String id : BuiltInThemes.IDS) {
            JsonNode got = call(reader, "theme.get", params().put("id", id));
            assertTrue(got.path("builtin").asBoolean());
            assertEquals(id, got.path("id").asText());
            assertEquals(ThemeStore.parse(got.path("theme").toString()).name(), got.path("name").asText());
            assertEquals(BuiltInThemes.STAGES, ApiJson.MAPPER.convertValue(got.at("/theme/stages"), List.class));
        }
        JsonNode standard = call(reader, "theme.get", params());
        // Nothing is selected in a fresh library: a built-in is the default selection.
        assertTrue(standard.path("theme").isObject() || standard.path("standard").asBoolean());
        assertEquals(404, assertThrows(ApiException.class, () -> call(reader, "theme.get",
                params().put("id", "00000000-0000-0000-0000-000000000000"))).status());
    }

    @Test void validateTakesAnObjectAndReportsTheDesignersReview() {
        JsonNode theme = call(reader, "theme.get", params().put("id", "builtin-classic")).path("theme");
        JsonNode checked = call(reader, "theme.validate", params().set("theme", theme));
        assertEquals(theme.path("name").asText(), checked.path("name").asText());
        assertTrue(checked.path("review").path("ok").asBoolean());
        assertTrue(checked.path("review").path("notes").isArray());
        // A theme that leaves out the Power stage but offers a button to go there is reported, not rejected.
        ObjectNode broken = theme.deepCopy();
        broken.putArray("stages").add("setup").add("signal");
        broken.putArray("windows").addObject().put("id", "tools").putObject("title").put("ru", "Т").put("en", "T");
        var window = (ObjectNode) broken.path("windows").get(0);
        var button = window.putArray("buttons").addObject().put("action", "stage:power");
        button.putObject("label").put("ru", "Питание").put("en", "Power");
        JsonNode report = call(reader, "theme.validate", params().set("theme", broken)).path("review");
        assertFalse(report.path("ok").asBoolean());
        assertEquals(1, report.path("notes").size());
        // Exactly one of json/theme.
        assertEquals(400, assertThrows(ApiException.class, () -> call(reader, "theme.validate", params())).status());
        assertEquals(400, assertThrows(ApiException.class, () -> call(reader, "theme.validate",
                params().put("json", theme.toString()).set("theme", theme))).status());
    }

    @Test void anAgentCanTakeABuiltInThemeEditItCheckItAndSaveIt() throws Exception {
        assertFalse(call(reader, "theme.draft.get", params()).path("active").asBoolean());
        assertEquals("no_draft", assertThrows(ApiException.class, () -> call(writer, "theme.draft.patch",
                patch(op("set", "/name", "X")))).code());

        JsonNode started = call(writer, "theme.draft.start", params().put("id", "builtin-guide"));
        assertEquals(0, started.path("revision").asInt());
        assertFalse(started.path("modified").asBoolean());
        String order = "[\"setup\",\"power\",\"signal\",\"masks\",\"scene3d\",\"output\"]";

        JsonNode edited = call(writer, "theme.draft.patch", patch(
                op("set", "/name", "Левая навигация"),
                op("set", "/navigation", ApiJson.MAPPER.readTree("{\"position\":\"left\",\"order\":" + order + "}")),
                op("set", "/colors/accent", "#FF8800"),
                op("set", "/windows/-", ApiJson.MAPPER.readTree("{\"id\":\"tools\",\"title\":{\"ru\":\"Инструменты\","
                        + "\"en\":\"Tools\"},\"floating\":{\"x\":20,\"y\":80},\"buttons\":[]}")),
                op("set", "/windows/0/buttons/-", ApiJson.MAPPER.readTree("{\"action\":\"settings\","
                        + "\"label\":{\"ru\":\"Настройки\",\"en\":\"Settings\"},\"style\":\"accent\"}")),
                op("set", "/instruments/-", ApiJson.MAPPER.readTree("{\"id\":\"cover\",\"stage\":\"signal\","
                        + "\"kind\":\"indicator\",\"binding\":\"patched\"}"))));
        assertEquals(1, edited.path("revision").asInt());
        assertTrue(edited.path("modified").asBoolean());
        assertTrue(edited.has("review"));

        JsonNode draft = call(reader, "theme.draft.get", params()).path("theme");
        assertEquals("left", draft.at("/navigation/position").asText());
        assertEquals("#FF8800", draft.at("/colors/accent").asText());
        assertEquals("settings", draft.at("/windows/0/buttons/0/action").asText());
        assertEquals("patched", draft.at("/instruments/0/binding").asText());
        assertEquals("left", ThemeStore.parse(draft.toString()).navigation().position());

        // An invalid correction is refused as a whole and leaves the draft alone.
        var badAction = patch(op("set", "/name", "Не должно сохраниться"), op("set", "/windows/0/buttons/0/action", "no:such"));
        assertEquals(400, assertThrows(ApiException.class, () -> call(writer, "theme.draft.patch", badAction)).status());
        assertEquals(400, assertThrows(ApiException.class, () -> call(writer, "theme.draft.patch",
                patch(op("remove", "/colors/nope", null)))).status());
        assertEquals("Левая навигация", call(reader, "theme.draft.get", params()).at("/theme/name").asText());

        // merge and remove
        call(writer, "theme.draft.patch", patch(op("merge", "/colors", ApiJson.MAPPER.readTree("{\"accent\":\"#00AAFF\"}")),
                op("remove", "/windows/0/buttons/0", null)));
        assertEquals("#00AAFF", call(reader, "theme.draft.get", params()).at("/theme/colors/accent").asText());
        assertEquals(0, call(reader, "theme.draft.get", params()).at("/theme/windows/0/buttons").size());

        // undo returns the two edits one at a time; reset returns to the starting document
        call(writer, "theme.draft.undo", params());
        assertEquals("#FF8800", call(reader, "theme.draft.get", params()).at("/theme/colors/accent").asText());
        JsonNode reset = call(writer, "theme.draft.reset", params());
        assertFalse(reset.path("modified").asBoolean());
        assertEquals("guide", call(reader, "theme.draft.get", params()).at("/theme/shell").asText());
        call(writer, "theme.draft.undo", params());
        assertEquals("#FF8800", call(reader, "theme.draft.get", params()).at("/theme/colors/accent").asText());

        // write scope only for changes; reading a draft needs nothing more
        assertEquals("missing_scope", assertThrows(ApiException.class, () -> call(reader, "theme.draft.patch",
                patch(op("set", "/name", "Y")))).code());

        long revision = runtime.revision();
        JsonNode saved = call(writer, "theme.draft.save", params().put("select", true));
        assertTrue(saved.path("restartRequired").asBoolean());
        assertEquals(saved.path("id").asText(), ThemeLibrary.selectedId());
        assertEquals("Левая навигация", ThemeLibrary.load(saved.path("id").asText()).name());
        assertEquals(revision, runtime.revision());
    }

    @Test void blankDraftAndForeignDocumentsStartTheSameWay() throws Exception {
        JsonNode blank = call(writer, "theme.draft.start", params().put("id", "new")).path("theme");
        assertEquals(List.of("setup"), ApiJson.MAPPER.convertValue(blank.path("stages"), List.class));
        JsonNode theme = call(reader, "theme.get", params().put("id", "builtin-workspaces")).path("theme");
        assertEquals("workspaces", call(writer, "theme.draft.start", params().set("theme", theme)).at("/theme/shell").asText());
        assertEquals(400, assertThrows(ApiException.class, () -> call(writer, "theme.draft.start",
                params().put("json", "{}"))).status());
        assertEquals(404, assertThrows(ApiException.class, () -> call(writer, "theme.draft.start",
                params().put("id", "00000000-0000-0000-0000-000000000000"))).status());
    }

    @Test void windowAndPictureNeedTheRunningApplication() {
        call(writer, "theme.draft.start", params().put("id", "builtin-classic"));
        assertEquals("window_unavailable", assertThrows(ApiException.class,
                () -> call(writer, "theme.draft.apply", params())).code());
        assertEquals("window_unavailable", assertThrows(ApiException.class,
                () -> call(reader, "theme.preview", params())).code());
        assertTrue(call(writer, "theme.draft.apply", params().put("close", true)).path("closed").asBoolean());
    }

    @Test void capabilitiesDescribeEveryNewOperationWithItsFormat() {
        var all = runtime.registry().available();
        for (String name : List.of("theme.catalog", "theme.get", "theme.validate", "theme.draft.start", "theme.draft.get",
                "theme.draft.patch", "theme.draft.undo", "theme.draft.reset", "theme.draft.apply", "theme.draft.save",
                "theme.preview")) {
            var found = all.stream().filter(o -> o.name().equals(name)).findFirst().orElseThrow(() -> new AssertionError(name));
            assertTrue(found.description().length() > 80, name);
        }
        var patch = all.stream().filter(o -> o.name().equals("theme.draft.patch")).findFirst().orElseThrow();
        assertEquals("array", patch.inputSchema().at("/properties/ops/type").asText());
        assertEquals(3, patch.inputSchema().at("/properties/ops/items/properties/op/enum").size());
    }

    @Test void withTheMainWindowOpenTheCatalogListsCommandsAndElementsAndTheReviewSeesHiddenPanels(@TempDir Path profile) throws Exception {
        Assumptions.assumeFalse(GraphicsEnvironment.isHeadless());
        var settings = new SettingsManager(new SettingsStore(profile.resolve("settings.json").toFile()));
        var model = new AppModel(new WorkspaceStore(profile.resolve("workspace2.json").toFile()));
        var runtime2 = new ApiRuntime(model, ExternalApi.defaultRegistry());
        MainFrame[] frame = new MainFrame[1];
        SwingUtilities.invokeAndWait(() -> {
            frame[0] = new MainFrame(model, settings);
            frame[0].setSize(1200, 800);
            frame[0].setVisible(true);
            ThemeStudioApi.attach(frame[0], settings);
        });
        try {
            JsonNode catalog = ApiJson.MAPPER.valueToTree(runtime2.invoke(reader, "theme.catalog", params(), null).result());
            assertTrue(catalog.path("windowOpen").asBoolean());
            assertFalse(catalog.path("elements").isEmpty(), "visible elements of the current stage");
            for (var element : catalog.path("elements")) {
                assertTrue(element.path("id").asText().matches("live/[A-Za-z0-9_-]+/[0-9a-f]{32}"));
                int x = element.at("/placement/x").asInt(), w = element.at("/placement/w").asInt();
                assertTrue(x >= 0 && w >= 0 && x + w <= 20000);
            }
            var ids = new java.util.ArrayList<String>();
            catalog.path("commands").forEach(c -> ids.add(c.path("id").asText()));
            assertTrue(ids.contains("stage:power") && ids.contains("settings"));
            // Every command and element the catalog offers is accepted by the theme format.
            ObjectNode theme = (ObjectNode) ApiJson.MAPPER.valueToTree(ThemeStore.parse(
                    ApiJson.MAPPER.valueToTree(BuiltInThemes.load("builtin-classic")).toString()));
            var window = theme.putArray("windows").addObject().put("id", "all");
            window.putObject("title").put("ru", "Все").put("en", "All");
            window.putObject("floating").put("x", 10).put("y", 10);
            var buttons = window.putArray("buttons");
            for (var id : ids.stream().filter(i -> !i.equals("settings")).limit(60).toList()) {
                var b = buttons.addObject().put("action", id);
                b.putObject("label").put("ru", "К").put("en", "C");
            }
            JsonNode checked = ApiJson.MAPPER.valueToTree(runtime2.invoke(reader, "theme.validate",
                    params().set("theme", theme), null).result());
            assertTrue(checked.path("review").path("windowOpen").asBoolean());
        } finally {
            SwingUtilities.invokeAndWait(() -> {
                ThemeStudioApi.attach(null, null);
                frame[0].dispose();
            });
        }
    }
}
