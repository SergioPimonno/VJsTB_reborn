package com.vjstb.ledscheme.theme;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.vjstb.ledscheme.net.NetCodec;
import com.vjstb.ledscheme.theme.schema.ThemeContract;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.api.parallel.ResourceLock;
import org.junit.jupiter.api.parallel.Resources;
import static org.junit.jupiter.api.Assertions.*;

/** Preview parses drafts repeatedly: it must not change saved selection, and both document kinds must share rules. */
@ResourceLock(Resources.SYSTEM_PROPERTIES)
class ThemeBoundaryTest {
    private static final ObjectMapper JSON = new ObjectMapper();
    private static final String BASE = """
            {"version":1,"name":"Original","colors":{"background":"#000000","surface":"#111111",
            "accent":"#dddddd","text":"#ffffff"},"windows":[]}
            """;

    @Test void previewParsingLeavesTheInstalledDocumentAndSelectionUntouched(@TempDir Path dir) throws Exception {
        String previous = System.setProperty("ave.data", dir.toString());
        try {
            var installed = ThemeLibrary.install(BASE);
            String selected = ThemeLibrary.selectedId();
            Path file = dir.resolve("theme-library.json");
            byte[] saved = Files.readAllBytes(file);
            var draft = (ObjectNode) JSON.readTree(BASE);
            draft.put("name", "Preview");
            draft.put("shell", "net");
            draft.putObject("net").put("type", "text").putObject("params").put("text", "Edited");
            var preview = ThemeCodec.parse(draft.toString());
            assertEquals("Preview", preview.name());
            assertEquals("Edited", preview.net().text("text"));
            assertEquals(selected, ThemeLibrary.selectedId());
            assertEquals(installed, ThemeLibrary.current());
            assertArrayEquals(saved, Files.readAllBytes(file));
            draft.path("net").withObject("/params").put("script", "invalid");
            assertThrows(IOException.class, () -> ThemeCodec.parse(draft.toString()));
            assertArrayEquals(saved, Files.readAllBytes(file));
        } finally {
            if (previous == null) System.clearProperty("ave.data"); else System.setProperty("ave.data", previous);
        }
    }

    @Test void nodeAndWindowCommandsUseTheSameVocabulary() throws Exception {
        for (String command : List.of("settings", "stage:setup", "stage:libraries", "app:save",
                "menu:project/new", "element:live/setup/0123456789abcdef0123456789abcdef")) {
            assertDoesNotThrow(() -> NetCodec.parse(button(command)));
            assertDoesNotThrow(() -> ThemeCodec.parse(windowTheme(command)));
        }
        for (String command : List.of("", "stage:unknown", "stage:", "shell:format", "https://example.com", "menu:")) {
            assertThrows(IOException.class, () -> NetCodec.parse(button(command)));
            assertThrows(IOException.class, () -> ThemeCodec.parse(windowTheme(command)));
        }
        assertFalse(ThemeContract.isCommandReference("settings"), "cabinet menus accept references, not palette actions");
        assertThrows(UnsupportedOperationException.class, () -> ThemeContract.stages().clear());
        assertThrows(UnsupportedOperationException.class, () -> ThemeContract.standardActions().clear());
    }

    private static ObjectNode button(String command) {
        var node = JSON.createObjectNode().put("type", "button");
        node.putObject("params").put("command", command);
        return node;
    }

    private static String windowTheme(String command) throws Exception {
        var doc = (ObjectNode) JSON.readTree(BASE);
        var window = doc.withArray("windows").addObject().put("id", "tools");
        window.putObject("title").put("ru", "Tools").put("en", "Tools");
        var button = window.putArray("buttons").addObject().put("action", command);
        button.putObject("label").put("ru", "Run").put("en", "Run");
        return doc.toString();
    }
}
