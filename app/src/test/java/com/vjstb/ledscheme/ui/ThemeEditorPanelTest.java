package com.vjstb.ledscheme.ui;

import static org.junit.jupiter.api.Assertions.*;

import com.vjstb.ledscheme.theme.ThemeStore;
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
            ThemeStore.install(original.toString());
            FutureTask<Void> task = new FutureTask<>(() -> {
                SettingsManager manager = new SettingsManager(new SettingsStore(dir.resolve("settings.json").toFile()));
                manager.setUiShell("guide");
                SettingsDialog dialog = new SettingsDialog(null, manager);
                try {
                    dialog.showSection(SettingsDialog.LOOK);
                    JButton launch = components(dialog, JButton.class).stream()
                            .filter(b -> UiText.get("themeLibrary", "edit").equals(b.getText())).findFirst().orElseThrow();
                    assertTrue(launch.isEnabled());
                    var draft=ThemeStudioSession.draft(ThemeLibrary.selectedId(),false,manager);
                    assertEquals("Installed palette",ThemeStore.parse(draft.toString()).name());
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
                    assertTrue(labels.contains(UiText.get("settingsDialog", "theme.import")));
                    assertTrue(labels.contains(UiText.get("themeLibrary", "select")));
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

    @Test void savingCopiesAndEditsKeepsStartupIndependent(@TempDir Path dir) throws Exception {
        org.junit.jupiter.api.Assumptions.assumeFalse(GraphicsEnvironment.isHeadless());
        String old = System.getProperty("ave.data");
        System.setProperty("ave.data", dir.toString());
        try {
            var source = ThemeDraft.initial(null).put("name", "Original");
            var entry = ThemeLibrary.save(null, source.toString());
            ThemeLibrary.select(entry.id());
            var task = new FutureTask<Void>(() -> {
                var dialog = new LibraryDialog(new SettingsManager(new SettingsStore(dir.resolve("settings.json").toFile())));
                try {
                    dialog.showSection(SettingsDialog.LOOK);
                    var choices = components(dialog, JComboBox.class).stream()
                            .filter(c -> "themeLibrary".equals(c.getName())).findFirst().orElseThrow();
                    var startup = libraryButton(dialog, "select");
                    assertEquals("Original", choices.getSelectedItem().toString());
                    assertFalse(startup.isEnabled());
                    editAndSave(dialog, "copy", UiText.get("themeLibrary", "copyName", "Original"), "Second");
                    assertEquals("Second", choices.getSelectedItem().toString());
                    assertEquals(entry.id(), ThemeLibrary.selectedId());
                    assertEquals("Original", ThemeLibrary.load(entry.id()).name());
                    var second = ThemeLibrary.list().stream().filter(e -> e.name().equals("Second")).findFirst().orElseThrow();
                    assertEquals(ThemeLibrary.load(entry.id()).colors(), ThemeLibrary.load(second.id()).colors());
                    editAndSave(dialog, "edit", "Second", "Renamed");
                    assertEquals(2, ThemeLibrary.list().size());
                    assertEquals("Renamed", ThemeLibrary.load(second.id()).name());
                    assertEquals(entry.id(), ThemeLibrary.selectedId());
                    startup.doClick();
                    assertEquals(second.id(), ThemeLibrary.selectedId());
                    choices.setSelectedIndex(0);
                    assertEquals(second.id(), ThemeLibrary.selectedId());
                    assertFalse(libraryButton(dialog, "edit").isEnabled());
                    assertTrue(libraryButton(dialog, "copy").isEnabled());
                    startup.doClick();
                    assertEquals("builtin-classic",ThemeLibrary.selectedId());
                    assertEquals(2, ThemeLibrary.list().size());
                    editAndSave(dialog, "copy", UiText.get("themeLibrary","copyName",UiText.get("themeDock","builtin.classic")), "From default");
                    assertEquals("builtin-classic",ThemeLibrary.selectedId());
                    assertEquals(3, ThemeLibrary.list().size());
                    assertEquals("From default", choices.getSelectedItem().toString());
                } finally { dialog.dispose(); }
                return null;
            });
            SwingUtilities.invokeAndWait(task);
            task.get();
        } finally {
            if (old == null) System.clearProperty("ave.data");
            else System.setProperty("ave.data", old);
        }
    }

    @Test void duplicateNamesIdentifyTheSelectedEntryIncludingDefault(@TempDir Path dir) throws Exception {
        org.junit.jupiter.api.Assumptions.assumeFalse(GraphicsEnvironment.isHeadless());
        String old = System.getProperty("ave.data");
        System.setProperty("ave.data", dir.toString());
        try {
            String standard = UiText.get("themeDock", "builtin.classic");
            var doc = ThemeDraft.initial(null).put("name", standard);
            var first = ThemeLibrary.save(null, doc.toString());
            var second = ThemeLibrary.save(null, doc.toString());
            ThemeLibrary.save(null, doc.put("name", "Unique").toString());
            ThemeLibrary.select(first.id());
            var task = new FutureTask<Void>(() -> {
                var dialog = new SettingsDialog(null, new SettingsManager(new SettingsStore(dir.resolve("settings.json").toFile())));
                try {
                    dialog.showSection(SettingsDialog.LOOK);
                    var combo = components(dialog, JComboBox.class).stream()
                            .filter(c -> "themeLibrary".equals(c.getName())).findFirst().orElseThrow();
                    assertEquals(standard, combo.getItemAt(0).toString());
                    String firstLabel = combo.getSelectedItem().toString();
                    assertTrue(firstLabel.startsWith(standard + " ["));
                    assertTrue(firstLabel.endsWith(first.id().substring(first.id().length() - 8) + "]"));
                    var labels = new java.util.HashSet<String>();
                    for (int i = 0; i < combo.getItemCount(); i++) {
                        var item = combo.getItemAt(i);
                        assertTrue(labels.add(item.toString()));
                        if (!firstLabel.equals(item.toString()) && item.toString().startsWith(standard + " [")) {
                            combo.setSelectedIndex(i);
                        }
                    }
                    assertTrue(labels.contains("Unique"));
                    String secondLabel = combo.getSelectedItem().toString();
                    libraryButton(dialog, "select").doClick();
                    assertEquals(second.id(), ThemeLibrary.selectedId());
                    assertTrue(components(dialog, JLabel.class).stream().anyMatch(l ->
                            UiText.get("themeLibrary", "startup", secondLabel).equals(l.getText())));
                } finally { dialog.dispose(); }
                return null;
            });
            SwingUtilities.invokeAndWait(task);
            task.get();
        } finally {
            if (old == null) System.clearProperty("ave.data");
            else System.setProperty("ave.data", old);
        }
    }

    private static JButton libraryButton(Container parent, String key) {
        return components(parent, JButton.class).stream()
                .filter(b -> UiText.get("themeLibrary", key).equals(b.getText())).findFirst().orElseThrow();
    }

    private static final class LibraryDialog extends SettingsDialog {
        String oldName, newName;
        private final SettingsManager settings;
        LibraryDialog(SettingsManager settings) {super(null,settings);this.settings=settings;}
        @Override void launchStudio(MainFrame main,String id,boolean copy,java.util.function.Consumer<String> saved,
                                    Runnable closed,java.util.function.Consumer<IOException> failed) throws IOException {
            var draft=ThemeStudioSession.draft(id,copy,settings);
            assertEquals(oldName,draft.path("name").asText());
            saved.accept(ThemeLibrary.save(copy?null:id,draft.put("name",newName).toString()).id());
            closed.run();
        }
    }
    private static void editAndSave(LibraryDialog dialog,String key,String oldName,String newName) {
        dialog.oldName=oldName; dialog.newName=newName;
        var button=libraryButton(dialog,key);
        assertTrue(button.isEnabled());button.doClick();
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
