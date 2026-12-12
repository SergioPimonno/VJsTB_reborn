package com.vjstb.ledscheme.ui;

import com.vjstb.ledscheme.theme.ThemeLibrary;

import com.formdev.flatlaf.FlatLaf;
import com.vjstb.ledscheme.theme.VisualTheme;
import java.io.IOException;
import java.util.HashMap;
import java.util.Map;
import java.util.logging.Level;
import java.util.logging.Logger;

/** Одна тема на весь запуск, в том числе для повторно созданного главного меню. */
public final class StartupTheme {
    private static boolean builtIn;
    private static VisualTheme ACTIVE = readInstalled();

    private StartupTheme() {
    }

    /** Снимок при запуске, либо null, если используется обычное оформление. */
    public static VisualTheme active() {
        return ACTIVE;
    }

    /** A selected theme may supply its own shell; profiles still own their original setting. */
    public static UiShellKind shell(String profileShell) {
        return UiShellKind.byId(ACTIVE != null && ACTIVE.shell() != null ? ACTIVE.shell() : profileShell);
    }

    /** Reads the installed theme again (tests point {@code ave.data} elsewhere and need the theme of that profile). */
    static void reload() {
        ACTIVE = readInstalled();
    }

    static void preview(VisualTheme theme) {
        if (System.getProperty("ave.studio.session") == null) throw new IllegalStateException("Not a theme preview");
        builtIn = false;
        ACTIVE = theme;
    }

    /** Built-in entries choose layout; the profile chooses their light/dark appearance. */
    public static boolean hasCustomColors() {
        return ACTIVE != null && !builtIn;
    }

    private static VisualTheme readInstalled() {
        try {
            String id = ThemeLibrary.selectedId();
            builtIn = com.vjstb.ledscheme.theme.BuiltInThemes.contains(id);
            return id == null ? null : ThemeLibrary.load(id);
        } catch (IOException e) {
            Logger.getLogger(StartupTheme.class.getName()).log(Level.WARNING, "Could not load visual theme", e);
            return null;
        }
    }

    public static javax.swing.LookAndFeel base(javax.swing.LookAndFeel selected) {
        if (!hasCustomColors() || ACTIVE.density() == null || !(selected instanceof FlatLaf current)) return selected;
        var color = java.awt.Color.decode(ACTIVE.colors().get("background"));
        boolean dark = color.getRed()*299 + color.getGreen()*587 + color.getBlue()*114 < 128000;
        if (current.isDark() == dark) return selected;
        return dark ? new com.formdev.flatlaf.FlatDarkLaf() : new com.formdev.flatlaf.FlatLightLaf();
    }

    /** Вызывается до установки L&F, чтобы FlatLaf пересчитал производные цвета. */
    public static void configure(FlatLaf laf) {
        if (ACTIVE == null) {
            return;
        }
        Map<String, String> defaults = new HashMap<>();
        if (ACTIVE.density() != null) {
            boolean compact = "compact".equals(ACTIVE.density()), spacious = "spacious".equals(ACTIVE.density());
            String height = compact ? "22" : spacious ? "37" : "28";
            defaults.put("Button.margin", compact ? "2,6,2,6" : spacious ? "7,17,7,17" : "4,10,4,10");
            defaults.put("Component.minimumHeight",height);
            defaults.put("Table.rowHeight",height);
            defaults.put("Tree.rowHeight",height);
            defaults.put("TabbedPane.tabHeight",height);
        }
        if (ACTIVE.corners() != null) {
            defaults.put("Button.arc", switch (ACTIVE.corners()) {
                case "square" -> "0";
                case "soft" -> "8";
                default -> "999";
            });
            defaults.put("Component.arc", "square".equals(ACTIVE.corners()) ? "0" : "10");
            defaults.put("TextComponent.arc",defaults.get("Component.arc"));
        }
        if (hasCustomColors()) {
            addColor(defaults, "background", "@background", "Panel.background", "TitlePane.background",
                    "MenuBar.background", "TabbedPane.selectedBackground");
            addColor(defaults, "surface", "@componentBackground", "@textComponentBackground", "Button.background", "ToggleButton.background",
                    "TextField.background", "ComboBox.background", "Spinner.background", "Table.background",
                    "Tree.background", "List.background", "TabbedPane.hoverColor");
            addColor(defaults, "text", "@foreground", "Label.foreground", "Button.foreground",
                    "TitledBorder.titleColor");
            addColor(defaults, "accent", "@accentColor", "Component.focusColor", "Button.default.background",
                    "TabbedPane.underlineColor");
        }
        if (ACTIVE.backdrop() != null && !ACTIVE.backdrop().equals("flat"))
            defaults.put("PanelUI", ThemeBackdropUI.class.getName());
        laf.setExtraDefaults(defaults);
    }

    private static void addColor(Map<String, String> defaults, String color, String... keys) {
        String value = ACTIVE.colors().get(color);
        for (String key : keys) {
            defaults.put(key, value);
        }
    }
}
