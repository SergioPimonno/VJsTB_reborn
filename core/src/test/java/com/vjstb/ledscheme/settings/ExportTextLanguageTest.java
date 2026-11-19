package com.vjstb.ledscheme.settings;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** Existing settings files must keep the exporter's original language, including with an English UI. */
class ExportTextLanguageTest {
    @Test
    void legacySettingsRetainTheirFilenameAndInterfaceChoices(@TempDir Path dir) throws IOException {
        Path file = dir.resolve("settings.json");
        Files.writeString(file, """
                {"interfaceLanguage":"en","englishExportNames":true}
                """);
        SettingsStore store = new SettingsStore(file.toFile());
        SettingsManager manager = new SettingsManager(store);
        assertEquals("default", manager.getSettings().getExportTextLanguage());

        for (String language : new String[]{"ru", "en", "default"}) {
            manager.setExportTextLanguage(language);
            AppSettings saved = store.load();
            assertEquals(language, saved.getExportTextLanguage());
            assertEquals("en", saved.getInterfaceLanguage());
            assertTrue(saved.isEnglishExportNames());
        }
    }

    @Test
    void unsupportedOrNullLanguageFallsBackToDefault() {
        AppSettings settings = new AppSettings();
        for (String value : new String[]{"fr", "", null}) {
            settings.setExportTextLanguage("en");
            settings.setExportTextLanguage(value);
            assertEquals("default", settings.getExportTextLanguage());
        }
    }
}
