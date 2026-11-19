package com.vjstb.ledscheme.theme;

import java.io.IOException;
import java.util.List;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

/** A malformed grid must be rejected before a saved workspace reaches Swing. */
class ThemeWorkspaceTest {
    private static final String BASE = """
            {"version":1,"name":"Grid","colors":{"background":"#000000","surface":"#111111",
            "text":"#ffffff","accent":"#0000ff"},"windows":[]
            """;
    private static final String GRID = """
            {"regions":{"stages":{"x":0,"y":0,"w":12,"h":1},"workspace":{"x":2,"y":1,"w":10,"h":11},
            "tools":{"x":0,"y":1,"w":2,"h":11}},"actions":["guide","settings"]}
            """;

    private static VisualTheme parse(String grid) throws IOException {
        return ThemeStore.parse(BASE + ",\"workspace\":" + grid + "}");
    }

    @Test void optionalGridKeepsCoordinatesAndCommandOrder() throws IOException {
        assertNull(ThemeStore.parse(BASE + "}").workspace());
        var grid = parse(GRID).workspace();
        assertEquals(new VisualTheme.Region(2, 1, 10, 11), grid.regions().workspace());
        assertEquals(List.of("guide", "settings"), grid.actions());
        assertTrue(parse(GRID.replace("\"guide\",\"settings\"", "")).workspace().actions().isEmpty());
    }

    @Test void onlyThreeDisjointPositiveIntegerRectanglesAreAccepted() {
        for (String invalid : List.of("null", "{}", GRID.replace("\"tools\"", "\"other\""),
                GRID.replace("\"x\":2", "\"x\":1"), GRID.replace("\"x\":2", "\"x\":3"),
                GRID.replace("\"x\":2", "\"x\":-1"), GRID.replace("\"h\":1}", "\"h\":0}"),
                GRID.replace("\"w\":10", "\"w\":10.0"), GRID.replace("\"w\":10", "\"w\":\"10\""),
                GRID.replace("\"w\":10", "\"w\":4294967306"), GRID.replace("\"h\":1}", "\"z\":1}"))) {
            assertThrows(IOException.class, () -> parse(invalid), invalid);
        }
    }

    @Test void toolsUseTheWindowActionAllowlistAndRejectDuplicates() throws IOException {
        String ids = "\"guide\",\"settings\",\"about\",\"planner\",\"hotkeys\",\"vtiming\"";
        assertEquals(6, parse(GRID.replace("\"guide\",\"settings\"", ids)).workspace().actions().size());
        for (String invalid : List.of("null", "\"settings\"", "[\"settings\",\"settings\"]", "[\"update\"]", "[1]")) {
            assertThrows(IOException.class, () -> parse(GRID.replace("[\"guide\",\"settings\"]", invalid)));
        }
    }
}
