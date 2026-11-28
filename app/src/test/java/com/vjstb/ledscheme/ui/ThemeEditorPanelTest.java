package com.vjstb.ledscheme.ui;

import com.vjstb.ledscheme.theme.ThemeCodec;

import static org.junit.jupiter.api.Assertions.*;

import com.vjstb.ledscheme.theme.ThemeLibrary;
import com.vjstb.ledscheme.service.Modules;
import com.vjstb.ledscheme.i18n.UiText;
import com.vjstb.ledscheme.settings.SettingsManager;
import com.vjstb.ledscheme.settings.SettingsStore;
import java.awt.Component;
import java.awt.Container;
import java.awt.GraphicsEnvironment;
import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.FutureTask;
import javax.swing.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** Exercise the Swing editors on the event thread without installing anything in the user's profile. */
class ThemeEditorPanelTest {
    @Test void settingsOpensEditorForInstalledTheme(@TempDir Path dir) throws Exception {
        org.junit.jupiter.api.Assumptions.assumeFalse(GraphicsEnvironment.isHeadless());
        String oldData = System.getProperty("ave.data");
        System.setProperty("ave.data", dir.toString());
        try {
            var original = ThemeDraft.initial(null).put("name", "Installed palette");
            ThemeLibrary.install(original.toString());
            FutureTask<Void> task = new FutureTask<>(() -> {
                SettingsManager manager = new SettingsManager(new SettingsStore(dir.resolve("settings.json").toFile()));
                manager.setUiShell("guide");
                SettingsDialog dialog = new SettingsDialog(null, manager);
                try {
                    dialog.showSection(SettingsDialog.LOOK);
                    JButton library = components(dialog, JButton.class).stream()
                            .filter(b -> "openThemeLibrary".equals(b.getName())).findFirst().orElseThrow();
                    assertTrue(library.isEnabled());
                    var draft=ThemeStudioSession.draft(ThemeLibrary.selectedId(),false,manager);
                    assertEquals("Installed palette",ThemeCodec.parse(draft.toString()).name());
                    assertEquals("guide",draft.path("shell").asText());
                } finally {
                    dialog.dispose();
                }
                return null;
            });
            SwingUtilities.invokeAndWait(task);
            task.get();
        } finally {
            if (oldData == null) System.clearProperty("ave.data");
            else System.setProperty("ave.data", oldData);
        }
    }

    @Test void disablingDesignerKeepsLibrarySelectionAndImport(@TempDir Path dir) throws Exception {
        org.junit.jupiter.api.Assumptions.assumeFalse(GraphicsEnvironment.isHeadless());
        String previous = System.getProperty("ave.data");
        System.setProperty("ave.data", dir.toString());
        try {
            java.nio.file.Files.writeString(dir.resolve("modules.properties"), "theme_designer=false\n");
            Modules.reload();
            assertTrue(Modules.optional().stream().anyMatch(info -> info.id().equals(Modules.THEME_DESIGNER)));
            SwingUtilities.invokeAndWait(() -> {
                var dialog = new SettingsDialog(null, new SettingsManager(new SettingsStore(dir.resolve("settings.json").toFile())));
                try {
                    dialog.showSection(SettingsDialog.LOOK);
                    var labels = components(dialog, JButton.class).stream().map(JButton::getText).toList();
                    assertFalse(labels.contains(UiText.get("themeLibrary", "copy")));
                    assertFalse(labels.contains(UiText.get("themeLibrary", "edit")));
                    assertFalse(labels.contains(UiText.get("settingsDialog", "theme.import")));
                    assertFalse(labels.contains(UiText.get("themeLibrary", "select")));
                    assertTrue(labels.contains(UiText.get("themeLibrary", "browser")));
                } finally {
                    dialog.dispose();
                }
            });
        } finally {
            if (previous == null) System.clearProperty("ave.data");
            else System.setProperty("ave.data", previous);
            Modules.reload();
        }
    }

    private static <T extends Component> List<T> components(Container root, Class<T> type) {
        List<T> result = new ArrayList<>();
        for (Component child : root.getComponents()) {
            if (type.isInstance(child)) result.add(type.cast(child));
            if (child instanceof Container container) result.addAll(components(container, type));
        }
        return result;
    }
}
