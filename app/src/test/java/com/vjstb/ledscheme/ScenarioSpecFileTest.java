package com.vjstb.ledscheme;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.File;
import java.util.HashSet;
import java.util.Set;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;

/**
 * The source of the new and corrected interactive scenarios ({@code tools/interactive-scenarios/spec/v3.json}) keeps its
 * shape: unique ids, 4..13 steps, every step has a title and a body, a hotspot always comes with a frame, and every
 * «Menu → Item» of a text is an item of the top menu in {@code menu-map.json}. The pictures themselves are made by
 * {@code ScenarioShotsV3} and the live set is checked by {@code audit.py}; this test guards what is in the repository.
 */
class ScenarioSpecFileTest {
    private static File tools() {
        for (File dir = new File(System.getProperty("user.dir")).getAbsoluteFile(); dir != null; dir = dir.getParentFile()) {
            File candidate = new File(dir, "tools/interactive-scenarios");
            if (new File(candidate, "spec/v3.json").isFile()) return candidate;
        }
        return null;
    }

    @Test
    void theSpecKeepsItsShapeAndTheMenusItNames() throws Exception {
        File tools = tools();
        Assumptions.assumeTrue(tools != null, "tools/interactive-scenarios is not next to the working directory");
        var mapper = new ObjectMapper();
        JsonNode spec = mapper.readTree(new File(tools, "spec/v3.json"));
        JsonNode menus = mapper.readTree(new File(tools, "menu-map.json"));

        Set<String> ids = new HashSet<>();
        for (String kind : new String[] {"replace", "scenarios"}) {
            for (JsonNode scenario : spec.path(kind)) {
                assertTrue(ids.add(scenario.path("id").asText()), "duplicate scenario id " + scenario.path("id"));
                assertFalse(scenario.path("title").asText().isBlank(), scenario.path("id") + ": no title");
                int steps = scenario.path("steps").size();
                assertTrue(steps >= 4 && steps <= 13, scenario.path("id") + ": " + steps + " steps");
                int i = 0;
                for (JsonNode step : scenario.path("steps")) {
                    i++;
                    String where = scenario.path("id").asText() + " step " + i;
                    assertFalse(step.path("title").asText().isBlank(), where + ": no title");
                    assertFalse(step.path("bodyHtml").asText().isBlank(), where + ": no body");
                    assertTrue(!step.has("hot") || step.has("frame"), where + ": a hotspot needs a frame");
                    if (step.has("hot")) assertTrue(step.path("hot").asText().startsWith(step.path("frame").asText() + "/"), where + ": hotspot of another frame");
                    checkMenus(step.path("bodyHtml").asText(), menus, where);
                }
                assertEquals(false, steps > 0 && scenario.path("steps").get(steps - 1).has("hot"), scenario.path("id") + ": the last step has no hotspot");
            }
        }
        for (JsonNode fix : spec.path("fixes")) {
            String where = "fix " + fix.path("id").asText() + "/" + fix.path("step").asInt();
            assertTrue(fix.path("step").asInt() >= 1, where);
            assertFalse(fix.path("bodyHtml").asText().isBlank(), where + ": no body");
            assertTrue(!fix.has("hot") || fix.has("frame"), where + ": a hotspot needs a frame");
            checkMenus(fix.path("bodyHtml").asText(), menus, where);
        }
    }

    private static void checkMenus(String html, JsonNode menus, String where) {
        String text = html.replaceAll("<[^>]+>", "");
        var m = java.util.regex.Pattern.compile("«\s*(Настройки|База данных|Инструменты|Персонализация|О программе|Справка|Предпочтения)\s*→\s*([^»]+)»").matcher(text);
        while (m.find()) {
            JsonNode items = menus.path(m.group(1));
            assertTrue(items.isArray(), where + ": there is no menu «" + m.group(1) + "»");
            String item = m.group(2).split("→")[0].replace("…", "").trim().toLowerCase();
            boolean known = false;
            for (JsonNode candidate : items) {
                if (item.equals(candidate.asText().toLowerCase()) || item.startsWith(candidate.asText().toLowerCase())) known = true;
            }
            assertTrue(known, where + ": «" + m.group(1) + " → " + m.group(2) + "» is not an item of the menu");
        }
    }
}
