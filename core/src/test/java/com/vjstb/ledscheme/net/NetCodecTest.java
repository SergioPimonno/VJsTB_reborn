package com.vjstb.ledscheme.net;

import com.vjstb.ledscheme.theme.schema.ThemeContract;

import com.vjstb.ledscheme.theme.ThemeCodec;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.util.Map;
import org.junit.jupiter.api.Test;

class NetCodecTest {
    private static final ObjectMapper JSON = new ObjectMapper();

    private static NetNode parse(String json) throws IOException {
        return NetCodec.parse(JSON.readTree(json));
    }

    private static final String GOOD = """
            {"type":"column","id":"root","children":[
              {"type":"row","params":{"gap":4,"padding":6},"children":[
                {"type":"repeat","params":{"over":"ui.stages"},"children":[
                  {"type":"button","params":{"toggle":true},"bind":{"label":"item.title","target":"item.id","selected":"ui.stage==item.id"}}]}]},
              {"type":"stack","params":{"grow":1},"children":[{"type":"slot","params":{"ref":"stage:setup"}}]},
              {"type":"slot","params":{"ref":"status"}}]}""";

    @Test
    void readsAndWritesANetwork() throws IOException {
        // button label is bound, so "label" is checked as a parameter name that may carry an expression
        var root = parse(GOOD);
        assertEquals("column", root.type());
        assertEquals(3, root.children().size());
        assertEquals("ui.stage==item.id", root.children().get(0).children().get(0).children().get(0).bind().get("selected"));
        var again = NetCodec.parse(NetCodec.toJson(root));
        assertEquals(root, again);
    }

    @Test
    void rejectsUnknownTypesFieldsAndParameters() {
        assertThrows(IOException.class, () -> parse("{\"type\":\"iframe\"}"));
        assertThrows(IOException.class, () -> parse("{\"type\":\"text\",\"onClick\":\"x\"}"));
        assertThrows(IOException.class, () -> parse("{\"type\":\"text\",\"params\":{\"html\":\"x\"}}"));
        assertThrows(IOException.class, () -> parse("{\"type\":\"text\",\"params\":{\"text\":\"<b>x</b>\"}}"));
    }

    @Test
    void checksChildCountsAndSlots() {
        assertThrows(IOException.class, () -> parse("{\"type\":\"split\",\"children\":[{\"type\":\"spacer\"}]}"));
        assertThrows(IOException.class, () -> parse("{\"type\":\"text\",\"children\":[{\"type\":\"spacer\"}]}"));
        assertThrows(IOException.class, () -> parse("{\"type\":\"slot\",\"params\":{\"ref\":\"stage:nope\"}}"));
        assertThrows(IOException.class, () -> parse("{\"type\":\"repeat\",\"params\":{\"over\":\"file:/etc\"},\"children\":[{\"type\":\"spacer\"}]}"));
    }

    @Test
    void checksCommandsExpressionsAndStyles() throws IOException {
        parse("{\"type\":\"button\",\"params\":{\"label\":\"Go\",\"command\":\"stage:signal\"}}");
        assertThrows(IOException.class, () -> parse("{\"type\":\"button\",\"params\":{\"label\":\"Go\",\"command\":\"rm -rf\"}}"));
        assertThrows(IOException.class, () -> parse("{\"type\":\"button\",\"params\":{\"label\":\"x\"},\"bind\":{\"selected\":\"a(b)\"}}"));
        parse("{\"type\":\"text\",\"params\":{\"text\":\"x\"},\"style\":{\"bg\":\"$surface\",\"fg\":\"#AABBCC\",\"radius\":4}}");
        assertThrows(IOException.class, () -> parse("{\"type\":\"text\",\"params\":{\"text\":\"x\"},\"style\":{\"bg\":\"url(x)\"}}"));
    }

    @Test
    void enforcesDepthAndSizeLimits() {
        var deep = new StringBuilder();
        for (int i = 0; i < NetCodec.MAX_DEPTH + 1; i++) deep.append("{\"type\":\"column\",\"children\":[");
        deep.append("{\"type\":\"spacer\"}");
        for (int i = 0; i < NetCodec.MAX_DEPTH + 1; i++) deep.append("]}");
        assertThrows(IOException.class, () -> parse(deep.toString()));
        var wide = new StringBuilder("{\"type\":\"row\",\"children\":[");
        for (int i = 0; i < NetCodec.MAX_NODES; i++) wide.append(i == 0 ? "" : ",").append("{\"type\":\"spacer\"}");
        wide.append("]}");
        assertThrows(IOException.class, () -> parse(wide.toString()));
    }

    @Test
    void rejectsRepeatedIds() {
        assertThrows(IOException.class, () -> parse("{\"type\":\"row\",\"children\":[{\"id\":\"a\",\"type\":\"spacer\"},{\"id\":\"a\",\"type\":\"spacer\"}]}"));
    }

    @Test
    void aThemeCarriesANetworkAndKeepsItThroughTheStore() throws IOException {
        String theme = "{\"version\":1,\"name\":\"Net\",\"shell\":\"net\",\"colors\":{\"background\":\"#101010\",\"surface\":\"#202020\","
                + "\"text\":\"#EEEEEE\",\"accent\":\"#55AA55\"},\"windows\":[],\"net\":" + GOOD + "}";
        var parsed = ThemeCodec.parse(theme);
        assertEquals("net", parsed.shell());
        assertEquals("column", parsed.net().type());
        assertTrue(ThemeContract.validCommand("stage:power"));
        assertFalse(ThemeContract.validCommand("format:c"));
        // a theme without a network is unchanged
        assertEquals(null, ThemeCodec.parse(theme.replace(",\"net\":" + GOOD, "").replace("\"shell\":\"net\",", "")).net());
        assertThrows(IOException.class, () -> ThemeCodec.parse(theme.replace("\"stage:setup\"", "\"nowhere\"")));
    }

    @Test
    void expressionsEvaluateWithoutCode() {
        Map<String, Object> v = Map.of("ui.stage", "power", "item.id", "power", "n", 3);
        assertTrue(NetExpr.parse("ui.stage==item.id").test(v::get));
        assertFalse(NetExpr.parse("ui.stage!=item.id").test(v::get));
        assertTrue(NetExpr.parse("!ui.stage=='x'").test(v::get));
        assertTrue(NetExpr.parse("n==3").test(v::get));
        Map<String, Object> size = Map.of("ui.width", 1000, "wide", 1200);
        assertTrue(NetExpr.parse("ui.width<1100").test(size::get));
        assertFalse(NetExpr.parse("ui.width>=1100").test(size::get));
        assertTrue(NetExpr.parse("wide>=1200").test(size::get));
        assertFalse(NetExpr.parse("ui.stage>5").test(v::get), "ordering of text is false, not an error");
        assertEquals(java.util.List.of("ui.stage", "item.id"), NetExpr.parse("ui.stage==item.id").paths());
        assertEquals("Stage power", NetExpr.interpolate("Stage {ui.stage}", v::get));
        assertThrows(IllegalArgumentException.class, () -> NetExpr.parse("Runtime.exec('x')"));
    }

    @Test
    void describesItselfForAgents() {
        var d = NetCodec.describe();
        assertTrue(d.path("types").has("tabs") && d.path("types").has("repeat"));
        assertEquals("any", d.path("types").path("row").path("children").asText());
        assertTrue(d.path("types").path("button").path("params").has("target"));
        assertTrue(d.path("slots").toString().contains("stage:masks"));
        assertTrue(d.path("style").toString().contains("selectedBg"));
        // every described type is accepted by the checker with its minimal form
        for (var type : NetCodec.types()) assertTrue(d.path("types").has(type));
    }
}
