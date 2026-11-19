package com.vjstb.ledscheme.ui.stage;

import com.vjstb.ledscheme.i18n.UiText;
import com.vjstb.ledscheme.settings.SettingsManager;
import com.vjstb.ledscheme.settings.SettingsStore;
import com.vjstb.ledscheme.ui.DocumentText;
import com.vjstb.ledscheme.ui.ExportRendering;
import java.io.IOException;
import java.nio.file.Path;
import java.util.Locale;
import java.util.concurrent.Executors;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.junit.jupiter.api.Assertions.*;

/** Reused render workers must never leak a document language into another export or the UI. */
class ExportTextScopeTest {
    @Test void nestedScopesRestoreTheWorkerAndLeaveTheCallerAlone(@TempDir Path dir) throws Exception {
        var settings = new SettingsManager(new SettingsStore(dir.resolve("settings.json").toFile()));
        Locale ui = UiText.locale();
        String other = "en".equals(ui.getLanguage()) ? "ru" : "en";
        settings.getSettings().setExportTextLanguage(other);
        try (var worker = Executors.newSingleThreadExecutor()) {
            worker.submit(() -> ExportRendering.run(settings, () -> {
                assertEquals(other, UiText.locale().getLanguage());
                assertThrows(IOException.class, () -> UiText.withExportLanguage(ui.getLanguage(), () -> {
                    assertEquals(ui, UiText.locale());
                    throw new IOException("cancelled");
                }));
                assertEquals(other, UiText.locale().getLanguage());
                assertEquals(ui, UiText.withExportLanguage("default", UiText::locale));
                javax.swing.SwingUtilities.invokeAndWait(() -> assertEquals(ui, UiText.locale()));
                return true;
            })).get();
            assertFalse(worker.submit(UiText::hasExportLanguage).get());
        }
    }

    @Test void defaultRetainsTheOriginalLanguageOfEachKindOfCaption() {
        assertEquals("Отчёт по проекту: ", UiText.withExportLanguage("default", () -> DocumentText.get("report.title")));
        assertEquals("Project report: ", UiText.withExportLanguage("en", () -> DocumentText.get("report.title")));
        assertEquals("Легенда портов", UiText.withExportLanguage("ru", () -> UiText.get("exportDialogs", "scheme.portLegend")));
        assertEquals("Port legend", UiText.withExportLanguage("en", () -> UiText.get("exportDialogs", "scheme.portLegend")));
    }
}
