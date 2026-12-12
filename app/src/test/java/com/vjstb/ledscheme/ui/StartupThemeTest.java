package com.vjstb.ledscheme.ui;

import com.formdev.flatlaf.FlatLaf;
import com.vjstb.ledscheme.settings.SettingsManager;
import com.vjstb.ledscheme.settings.SettingsStore;
import com.vjstb.ledscheme.theme.ThemeLibrary;
import java.awt.Color;
import java.nio.file.Path;
import javax.swing.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import static org.junit.jupiter.api.Assertions.*;

/** The saved appearance must survive startup with a built-in layout, without recoloring authored themes. */
class StartupThemeTest {
    @ParameterizedTest
    @ValueSource(strings = {"classic", "guide", "workspaces"})
    void savedLightAndDarkStylesSurviveRestart(String shell, @TempDir Path dir) throws Exception {
        String previous = System.setProperty("ave.data", dir.toString());
        var oldLaf = UIManager.getLookAndFeel();
        try {
            ThemeLibrary.select("builtin-" + shell);
            var file = dir.resolve("settings.json").toFile();
            var settings = new SettingsManager(new SettingsStore(file));
            for (var style : new LafStyle[]{LafStyle.FLAT_LIGHT, LafStyle.FLAT_DARK, LafStyle.INTELLIJ, LafStyle.DARCULA}) {
                settings.setLafStyle(style.getId());
                var saved = new SettingsManager(new SettingsStore(file)).activeProfile();
                StartupTheme.reload();
                assertFalse(StartupTheme.hasCustomColors());
                assertEquals(shell, StartupTheme.active().shell());
                SwingUtilities.invokeAndWait(() -> {
                    try {
                        var selected = LafStyle.byId(saved.getLafStyle());
                        ShellTheme.prepare(selected.isDark() ? UiShellKind.byId(shell) : UiShellKind.CLASSIC);
                        var laf = StartupTheme.base(selected.createLaf());
                        StartupTheme.configure((FlatLaf) laf);
                        UIManager.setLookAndFeel(laf);
                        assertEquals(style.isDark(), ((FlatLaf) laf).isDark());
                        JPanel panel = new JPanel();
                        JLabel label = new JLabel("Screen");
                        assertEquals(style.isDark(), dark(panel.getBackground()));
                        assertNotEquals(dark(panel.getBackground()), dark(label.getForeground()));
                    } catch (UnsupportedLookAndFeelException e) { throw new AssertionError(e); }
                });
            }
        } finally {
            ShellTheme.prepare(UiShellKind.CLASSIC);
            UIManager.setLookAndFeel(oldLaf);
            if (previous == null) System.clearProperty("ave.data"); else System.setProperty("ave.data", previous);
            StartupTheme.reload();
        }
    }

    @Test void importedPaletteRetainsItsAuthoredColors(@TempDir Path dir) throws Exception {
        String previous = System.setProperty("ave.data", dir.toString());
        var oldLaf = UIManager.getLookAndFeel();
        try {
            ThemeLibrary.install("""
                    {"version":1,"name":"Custom","colors":{"background":"#101820","surface":"#182430",
                    "text":"#eeeeee","accent":"#5577ff"},"windows":[]}
                    """);
            StartupTheme.reload();
            assertTrue(StartupTheme.hasCustomColors());
            SwingUtilities.invokeAndWait(() -> {
                try {
                    ShellTheme.prepare(UiShellKind.CLASSIC);
                    var laf = new com.formdev.flatlaf.FlatDarkLaf();
                    StartupTheme.configure(laf);
                    UIManager.setLookAndFeel(laf);
                    assertEquals(new Color(0x101820), new JPanel().getBackground());
                } catch (UnsupportedLookAndFeelException e) { throw new AssertionError(e); }
            });
        } finally {
            UIManager.setLookAndFeel(oldLaf);
            if (previous == null) System.clearProperty("ave.data"); else System.setProperty("ave.data", previous);
            StartupTheme.reload();
        }
    }

    private static boolean dark(Color c) {
        return c.getRed() * 299 + c.getGreen() * 587 + c.getBlue() * 114 < 128000;
    }
}
