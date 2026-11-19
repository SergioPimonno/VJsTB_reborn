package com.vjstb.ledscheme.ui;

import static org.junit.jupiter.api.Assertions.*;
import static org.junit.jupiter.api.Assumptions.assumeFalse;

import com.vjstb.ledscheme.i18n.UiText;
import com.vjstb.ledscheme.settings.SettingsManager;
import com.vjstb.ledscheme.settings.SettingsStore;
import java.awt.Component;
import java.awt.Container;
import java.awt.GraphicsEnvironment;
import java.nio.file.Path;
import java.util.function.Predicate;
import javax.swing.JButton;
import javax.swing.JCheckBox;
import javax.swing.JComboBox;
import javax.swing.JLabel;
import javax.swing.SwingUtilities;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** Filename and document contents languages are independent, and only Save commits either choice. */
class ExportSettingsDialogTest {
    @TempDir Path dir;
    private SettingsManager settings;
    private SettingsDialog general;
    private ExportSettingsDialog export;
    private JCheckBox checkbox;

    private SettingsManager reload() {
        return new SettingsManager(new SettingsStore(dir.resolve("settings.json").toFile()));
    }

    @BeforeEach
    void openSettings() throws Exception {
        assumeFalse(GraphicsEnvironment.isHeadless());
        settings = reload();
        SwingUtilities.invokeAndWait(() -> {
            general = new SettingsDialog(null, settings);
            checkbox = (JCheckBox) general.controlFor(UiText.get("settingsDialog", "exportNames"));
        });
    }

    @AfterEach
    void closeDialogs() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            if (export != null) export.dispose();
            if (general != null) general.dispose();
        });
    }

    private void openExport() {
        export = new ExportSettingsDialog(general.getRootPane(), settings);
    }

    private JComboBox<?> selector(String key) {
        String caption = UiText.get("stageOutput", key);
        JLabel label = (JLabel) find(export, c -> c instanceof JLabel l && caption.equals(l.getText()));
        assertNotNull(label);
        return assertInstanceOf(JComboBox.class, label.getLabelFor());
    }

    @Test
    void cancelKeepsTheLanguageChosenInGeneralSettings() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            checkbox.doClick();
            settings.setExportTextLanguage("ru");
            openExport();
            JComboBox<?> language = selector("filenameLanguage");
            assertEquals(UiText.get("stageOutput", "filenameLanguage.english"), language.getSelectedItem());
            language.setSelectedIndex(0);
            selector("textLanguage").setSelectedItem(UiText.get("stageOutput", "textLanguage.en"));
            String cancel = UiText.get("stageOutput", "cancel");
            JButton button = (JButton) find(export, c -> c instanceof JButton b && cancel.equals(b.getText()));
            assertNotNull(button);
            button.doClick();
            assertFalse(export.isDisplayable());
            assertTrue(checkbox.isSelected());
            assertTrue(settings.getSettings().isEnglishExportNames());
            assertTrue(reload().getSettings().isEnglishExportNames());
            assertEquals("ru", settings.getSettings().getExportTextLanguage());
            assertEquals("ru", reload().getSettings().getExportTextLanguage());
        });
    }

    @Test
    void savePersistsBothChoicesAndRefreshesTheOpenCheckbox() throws Exception {
        for (boolean english : new boolean[]{true, false}) {
            SwingUtilities.invokeAndWait(() -> {
                openExport();
                JComboBox<?> language = selector("filenameLanguage");
                String previous = english ? "filenameLanguage.original" : "filenameLanguage.english";
                assertEquals(UiText.get("stageOutput", previous), language.getSelectedItem());
                language.setSelectedIndex(english ? 1 : 0);
                assertEquals(!english, settings.getSettings().isEnglishExportNames());
                export.getRootPane().getDefaultButton().doClick();
                assertFalse(export.isDisplayable());
            });
            // The existing Settings listener posts its refresh to the Swing event queue.
            SwingUtilities.invokeAndWait(() -> assertEquals(english, checkbox.isSelected()));
            assertEquals(english, reload().getSettings().isEnglishExportNames());
            assertEquals("default", reload().getSettings().getExportTextLanguage());
        }
    }

    @Test
    void allDocumentLanguageChoicesSurviveReopeningWithoutChangingFilenames() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            checkbox.doClick();
            String previous = "default";
            for (String choice : new String[]{"ru", "en", "default"}) {
                openExport();
                JComboBox<?> contents = selector("textLanguage");
                assertEquals(UiText.get("stageOutput", "textLanguage." + previous), contents.getSelectedItem());
                contents.setSelectedItem(UiText.get("stageOutput", "textLanguage." + choice));
                assertEquals(previous, settings.getSettings().getExportTextLanguage());
                export.getRootPane().getDefaultButton().doClick();
                var saved = reload().getSettings();
                assertEquals(choice, saved.getExportTextLanguage());
                assertTrue(saved.isEnglishExportNames());
                previous = choice;
            }
        });
    }

    private static Component find(Container parent, Predicate<Component> matches) {
        for (Component child : parent.getComponents()) {
            if (matches.test(child)) return child;
            if (child instanceof Container nested) {
                Component found = find(nested, matches);
                if (found != null) return found;
            }
        }
        return null;
    }
}
