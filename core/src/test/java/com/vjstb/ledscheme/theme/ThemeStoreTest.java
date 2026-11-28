package com.vjstb.ledscheme.theme;

import java.nio.file.Files;
import java.nio.file.Path;
import java.io.IOException;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import static org.junit.jupiter.api.Assertions.*;

class ThemeStoreTest {
    private final Path sample = Path.of("docs","themes","monitor-blue.theme.json");

    @Test void freePlacementsRoundTripAndInvalidBoundsLeaveTheLibraryEntryIntact(@TempDir Path dir) throws Exception {
        String original = System.getProperty("ave.data");
        System.setProperty("ave.data", dir.toString());
        try {
            var json = new com.fasterxml.jackson.databind.ObjectMapper();
            var doc = (com.fasterxml.jackson.databind.node.ObjectNode) json.readTree(Files.readString(sample));
            assertTrue(ThemeCodec.parse(doc.toString()).elements().isEmpty());
            var placements = doc.putObject("elements");
            var placement = placements.putObject("guide/toolbar.undo").put("x", 4075).put("y", 809)
                    .put("w", 900).put("h", 610).put("hidden", false);
            placements.set("guide/stage.power", placement.deepCopy().put("hidden", true));
            var saved = ThemeLibrary.save(null, doc.toString());
            var expected = new VisualTheme.ElementPlacement(4075, 809, 900, 610, false);
            assertEquals(expected, ThemeLibrary.load(saved.id()).elements().get("guide/toolbar.undo"));
            assertTrue(ThemeLibrary.load(saved.id()).elements().get("guide/stage.power").hidden());
            for (int width : List.of(0, -1, 6000, Integer.MAX_VALUE)) {
                placement.put("w", width);
                assertThrows(IOException.class, () -> ThemeLibrary.save(saved.id(), doc.toString()));
            }
            placement.put("w", 900).put("hidden", "false");
            assertThrows(IOException.class, () -> ThemeCodec.parse(doc.toString()));
            assertEquals(expected, ThemeLibrary.load(saved.id()).elements().get("guide/toolbar.undo"));
        } finally {
            if (original == null) System.clearProperty("ave.data"); else System.setProperty("ave.data", original);
        }
    }

    @Test void rejectInvalidInputAndKeepLastValidTheme(@TempDir Path directory) throws Exception {
        String previous = System.getProperty("ave.data");
        System.setProperty("ave.data", directory.toString());
        try {
            assertNull(ThemeLibrary.current());
            String json = Files.readString(sample);
            VisualTheme expected = ThemeLibrary.install(json);
            assertEquals("operator", expected.windows().getFirst().id());
            for (var invalid : List.of(json.replace("\"version\": 1", "\"version\": 2"),
                    json.replace("\"version\": 1", "\"version\": 1, \"version\": 1"),
                    json.replace("\"version\": 1", "\"version\": 1, \"script\": 1"),
                    json.replace("#162332", "red"), json.replace("\"settings\"", "\"shell\""),
                    json.replace("Operator panel", "<html>"), json.replace("\"en\"", "\"de\""),
                    json.replace("\"position\": \"left\"", "\"position\": \"middle\""),
                    json.replace("\"power\"", "\"setup\""),
                    json.replace("\"columns\": 2", "\"columns\": 12"),
                    json+"{}", " ".repeat(ThemeCodec.MAX_BYTES+1))) {
                assertThrows(IOException.class, () -> ThemeLibrary.install(invalid));
                assertEquals(expected, ThemeLibrary.current());
            }
            ThemeLibrary.select(null);
            assertNull(ThemeLibrary.current());
            assertDoesNotThrow(() -> ThemeLibrary.select(null));
        } finally {
            if (previous == null) System.clearProperty("ave.data");
            else System.setProperty("ave.data", previous);
        }
    }
}
