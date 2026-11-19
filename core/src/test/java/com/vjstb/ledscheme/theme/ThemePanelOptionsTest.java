package com.vjstb.ledscheme.theme;

import static org.junit.jupiter.api.Assertions.*;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;

class ThemePanelOptionsTest {
    @Test void validateBehaviorAndReadOlderThemes() throws IOException {
        ObjectNode doc = (ObjectNode)new ObjectMapper().readTree(Files.readString(Path.of("docs/themes/monitor-blue.theme.json")));
        assertEquals("slide", ThemeStore.parse(doc.toString()).panelOptions().get("tree").start());
        ObjectNode tree = (ObjectNode)doc.path("panelOptions").path("tree");
        tree.put("slide", false);
        assertThrows(IOException.class, () -> ThemeStore.parse(doc.toString()));
        tree.put("start", "open");
        assertDoesNotThrow(() -> ThemeStore.parse(doc.toString()));
        tree.put("fold", "false");
        assertThrows(IOException.class, () -> ThemeStore.parse(doc.toString()));
        doc.remove("panelOptions");
        doc.put("shell", "typo");
        assertThrows(IOException.class, () -> ThemeStore.parse(doc.toString()));
        doc.remove("shell");
        assertTrue(ThemeStore.parse(doc.toString()).panelOptions().isEmpty());
    }
}
