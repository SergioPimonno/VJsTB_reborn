package com.vjstb.ledscheme.ui;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.vjstb.ledscheme.net.NetCodec;
import com.vjstb.ledscheme.net.NetNode;
import java.awt.Color;
import java.io.IOException;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/**
 * "Does this interface still do everything": the coverage of the old interface's functions, structure problems, contrast,
 * and the scenario walk on a scratch project. The classic network is the reference that must pass everything; broken
 * networks must fail exactly where they are broken, so a green check means something.
 */
class ThemeVerifyTest {
    private static final Map<String, String> COLORS = Map.of("background", "#0D1117", "surface", "#21262D",
            "text", "#E6EDF3", "accent", "#58A6FF");

    private static NetNode net(String json) throws IOException {
        return NetCodec.parse(new ObjectMapper().readTree(json));
    }

    private static NetNode classic() throws IOException {
        try (var in = ThemeVerifyTest.class.getResourceAsStream("/net/classic.net.json")) {
            return NetCodec.parse(new ObjectMapper().readTree(in));
        }
    }

    private static JsonNode item(JsonNode list, String key, String value) {
        for (JsonNode n : list) if (value.equals(n.path(key).asText())) return n;
        throw new AssertionError(key + "=" + value + " not in " + list);
    }

    @Test
    void theClassicNetworkReachesEveryStageAndLeavesTheRestToTheMenu() throws IOException {
        JsonNode r = ThemeVerify.check(classic(), COLORS, false);
        JsonNode items = r.at("/coverage/items");
        for (String stage : List.of("setup", "power", "signal", "masks", "scene3d", "output")) {
            assertEquals("theme", item(items, "id", "stage." + stage).path("state").asText(), stage);
        }
        assertEquals("menu", item(items, "id", "stage.libraries").path("state").asText(), "the Libraries button lives in the menu bar");
        assertEquals("theme", item(items, "id", "cmd.undo").path("state").asText());
        assertEquals("theme", item(items, "id", "cmd.guide").path("state").asText());
        assertEquals("menu", item(items, "id", "cmd.planner").path("state").asText(), "not a button, still in the window menu");
        assertEquals(0, r.at("/coverage/counts/missing").asInt());
        assertEquals(0, r.path("issues").size(), r.path("issues").toString());
        for (JsonNode s : r.path("functionScenarios")) assertEquals("ok", s.path("status").asText(), s.toString());
    }

    @Test
    void aMissingStagePanelOrSwitchIsReportedWhereItIs() throws IOException {
        NetNode noPower = net("""
                {"type":"column","children":[
                  {"type":"repeat","params":{"over":"ui.stages"},"children":[{"type":"button","bind":{"label":"item.title","target":"item.id"}}]},
                  {"type":"stack","bind":{"show":"ui.stage"},"children":[{"type":"slot","id":"setup","params":{"ref":"stage:setup"}}]}]}""");
        JsonNode r = ThemeVerify.check(noPower, COLORS, false);
        JsonNode power = item(r.at("/coverage/items"), "id", "stage.power");
        assertEquals("missing", power.path("state").asText());
        assertTrue(power.path("why").asText().contains("не размещена"));
        assertEquals("fail", item(r.path("functionScenarios"), "name", "Автораспределение питания по фазам").path("status").asText());
        assertEquals("ok", item(r.path("functionScenarios"), "name", "Создать проект, сцену и экран").path("status").asText());

        NetNode noSwitch = net("""
                {"type":"column","children":[{"type":"stack","bind":{"show":"ui.stage"},"children":[
                  {"type":"slot","id":"setup","params":{"ref":"stage:setup"}},{"type":"slot","id":"power","params":{"ref":"stage:power"}}]}]}""");
        JsonNode s = item(ThemeVerify.check(noSwitch, COLORS, false).at("/coverage/items"), "id", "stage.setup");
        assertEquals("missing", s.path("state").asText());
        assertTrue(s.path("why").asText().contains("нет кнопки"));
    }

    @Test
    void structureProblemsAreNamedWithTheirPath() throws IOException {
        NetNode bad = net("""
                {"type":"column","children":[
                  {"type":"button","params":{"label":"Dead"}},
                  {"type":"text","params":{"text":"{item.title}"}},
                  {"type":"field","params":{"param":"screen.power"}},
                  {"type":"value","params":{"param":"no.such.thing"}},
                  {"type":"slot","params":{"ref":"status"}},{"type":"slot","params":{"ref":"status"}}]}""");
        JsonNode issues = ThemeVerify.check(bad, COLORS, false).path("issues");
        String all = issues.toString();
        assertTrue(all.contains("ничего не делает"), all);
        assertTrue(all.contains("только внутри повторителя"), all);
        assertTrue(all.contains("только для чтения"), all);
        assertTrue(all.contains("нет в каталоге"), all);
        assertTrue(all.contains("размещена дважды"), all);
        JsonNode dead = item(issues, "text", "Кнопка «Dead» ничего не делает: нет команды");
        assertEquals("[0]", dead.path("path").toString());
    }

    @Test
    void contrastIsMeasuredOnTheThemeColours() throws IOException {
        assertEquals(21.0, ThemeVerify.contrast(Color.BLACK, Color.WHITE), 0.01);
        assertTrue(ThemeVerify.contrast(Color.decode("#E6EDF3"), Color.decode("#0D1117")) > 10);
        var weak = Map.of("background", "#777777", "surface", "#808080", "text", "#888888", "accent", "#58A6FF");
        String text = ThemeVerify.check(classic(), weak, false).path("issues").toString();
        assertTrue(text.contains("Контраст текста"), text);
        assertFalse(ThemeVerify.check(classic(), COLORS, false).path("issues").toString().contains("Контраст"));
    }

    @Test
    void theClassicNetworkPassesEveryScenarioAndIsTheReferenceItself() throws Exception {
        var results = NetScenarioRunner.run(classic(), classic(), COLORS);
        for (var r : results) {
            assertFalse(r.status().equals("fail") || r.status().equals("diff"), r.group() + " / " + r.name() + ": " + r.detail());
        }
        var byName = new java.util.HashMap<String, NetScenarioRunner.Result>();
        results.forEach(r -> byName.put(r.name(), r));
        assertEquals("ok", byName.get("Переключение этапов").status());
        assertTrue(byName.get("Переключение этапов").detail().contains("7"), byName.get("Переключение этапов").detail());
        assertEquals("ok", byName.get("Команды окна").status());
        assertEquals("ok", byName.get("Те же возможности, что у «Классического»").status());
    }

    @Test
    void aStripNetworkIsClickedThroughAgainstTheScratchProject() throws Exception {
        NetNode strips = net("""
                {"type":"column","children":[
                  {"type":"repeat","params":{"over":"ui.stages"},"children":[{"type":"button","bind":{"label":"item.title","target":"item.id"}}]},
                  {"type":"repeat","params":{"over":"scene.screens","axis":"row"},"children":[
                    {"type":"column","children":[
                      {"type":"button","params":{"toggle":true},"bind":{"label":"item.title","select":"item.id"}},
                      {"type":"value","params":{"param":"screen.cabinets","of":"item.id"}}]}]},
                  {"type":"row","children":[
                    {"type":"field","params":{"param":"screen.x"}},{"type":"slider","params":{"param":"screen.y"}},
                    {"type":"toggle","params":{"param":"profile.snap.center","label":"c"}},{"type":"dropdown","params":{"param":"profile.schema.arrow"}}]},
                  {"type":"stack","bind":{"show":"ui.stage"},"children":[
                    {"type":"slot","id":"setup","params":{"ref":"stage:setup"}},{"type":"slot","id":"power","params":{"ref":"stage:power"}}]}]}""");
        var results = NetScenarioRunner.run(strips, classic(), COLORS);
        var byName = new java.util.HashMap<String, NetScenarioRunner.Result>();
        results.forEach(r -> byName.put(r.name(), r));
        assertEquals("ok", byName.get("Значения модели читаются").status(), byName.get("Значения модели читаются").detail());
        assertEquals("ok", byName.get("Поля, ползунки и переключатели пишут в модель и отменяются").status(),
                byName.get("Поля, ползунки и переключатели пишут в модель и отменяются").detail());
        assertEquals("ok", byName.get("Полосы экранов следуют за сценой").status(), byName.get("Полосы экранов следуют за сценой").detail());
        assertEquals("ok", byName.get("Выбор экрана по кнопке").status(), byName.get("Выбор экрана по кнопке").detail());
        // the strip network has no tool buttons and only two stage panels: the comparison names what the classic one has
        var parity = byName.get("Те же возможности, что у «Классического»");
        assertEquals("diff", parity.status());
        assertTrue(parity.detail().contains("app:undo") && parity.detail().contains("app:guide"), parity.detail());
    }

    @Test
    void aStageButtonWithoutItsPanelIsNotAnAbility() throws Exception {
        // the stage bar lists every stage, but this network places only the setup panel: power is a button to nowhere
        NetNode half = net("""
                {"type":"column","children":[
                  {"type":"repeat","params":{"over":"ui.stages"},"children":[{"type":"button","bind":{"label":"item.title","target":"item.id"}}]},
                  {"type":"stack","bind":{"show":"ui.stage"},"children":[{"type":"slot","id":"setup","params":{"ref":"stage:setup"}}]}]}""");
        var parity = NetScenarioRunner.run(half, classic(), COLORS).stream()
                .filter(r -> r.name().startsWith("Те же возможности")).findFirst().orElseThrow();
        assertEquals("diff", parity.status());
        assertTrue(parity.detail().contains("stage:power"), parity.detail());
        assertFalse(parity.detail().contains("stage:setup"), parity.detail());
    }

    @Test
    void aStageButtonThatDoesNothingFailsTheStageScenario() throws Exception {
        NetNode dead = net("""
                {"type":"column","children":[
                  {"type":"button","params":{"label":"Power"}},
                  {"type":"stack","bind":{"show":"ui.stage"},"children":[
                    {"type":"slot","id":"setup","params":{"ref":"stage:setup"}},{"type":"slot","id":"power","params":{"ref":"stage:power"}}]}]}""");
        var stage = NetScenarioRunner.run(dead, classic(), COLORS).stream().filter(r -> r.name().equals("Переключение этапов")).findFirst().orElseThrow();
        assertEquals("fail", stage.status());
        assertTrue(stage.detail().contains("нет кнопки перехода"), stage.detail());
    }

    @Test
    void aWriteThatFlowsToTheWrongPlaceIsCaught() throws Exception {
        // a command button whose command does nothing here: the dead command must fail
        NetNode odd = net("{\"type\":\"column\",\"children\":[{\"type\":\"button\",\"params\":{\"label\":\"x\",\"command\":\"app:nonexistent\"}}]}");
        var cmd = NetScenarioRunner.run(odd, classic(), COLORS).stream().filter(r -> r.name().equals("Команды окна")).findFirst().orElseThrow();
        assertEquals("fail", cmd.status());
        assertNotNull(cmd.detail());
    }

    @Test
    void theCostIsMeasuredAgainstLimits() throws Exception {
        JsonNode perf = ApiNodes.toJson(ThemeVerify.perf(classic()));
        assertEquals(4, perf.size());
        for (JsonNode row : perf) assertTrue(row.path("ok").asBoolean(), row.toString());
        assertTrue(item(perf, "name", "Узлов в сети").path("value").asInt() > 15);
    }

    @Test
    void everyCatalogCommandExistsInTheApplication(@org.junit.jupiter.api.io.TempDir java.nio.file.Path dir) {
        var model = new com.vjstb.ledscheme.service.AppModel(new com.vjstb.ledscheme.store.WorkspaceStore(dir.resolve("w.json").toFile()));
        var settings = new com.vjstb.ledscheme.settings.SettingsManager(new com.vjstb.ledscheme.settings.SettingsStore(dir.resolve("s.json").toFile()));
        var ids = new java.util.HashSet<String>();
        for (var c : com.vjstb.ledscheme.ui.AppCommands.build(null, model, settings, s -> { }, List.of())) ids.add("app:" + c.id());
        for (FunctionCatalog.Function f : FunctionCatalog.ALL) {
            if (f.stage() || f.ref().equals("app:shortcuts")) continue;
            assertTrue(ids.contains(f.ref()), f.ref() + " is not an application command");
        }
    }

    /** Small helper so the test reads a Jackson array without importing the mapper everywhere. */
    private static final class ApiNodes {
        static JsonNode toJson(JsonNode n) {
            return n;
        }
    }
}
