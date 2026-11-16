package com.vjstb.ledscheme.ui;

import com.formdev.flatlaf.FlatLaf;
import com.formdev.flatlaf.fonts.inter.FlatInterFont;
import com.formdev.flatlaf.fonts.jetbrains_mono.FlatJetBrainsMonoFont;
import java.awt.Color;
import java.util.HashMap;
import java.util.Map;

/**
 * Своя тема облика (ветка {@code avetb_visuals}): палитра, шрифты, скругления и размеры из эскизов
 * ({@code docs/avetb-visuals}). Классический облик ничего не меняет. Тема ставится при запуске ДО установки L&amp;F
 * ({@link #prepare}) и после {@code Palette.applyTheme} ({@link #applyPalette}): стандартные компоненты красит FlatLaf,
 * наши панели и холсты берут цвета из {@link Palette}. Тема меняет только вид: расчёты и модель не затрагиваются.
 */
public final class ShellTheme {

    private ShellTheme() {
    }

    /** Цвета эскиза: фон окна, карточка, обводка, текст, приглушённый текст, акцент. */
    private record Colors(int bg, int panel, int border, int text, int muted, int accent) {
    }

    private static Colors colors(UiShellKind kind) {
        return switch (kind) {
            case GUIDE -> new Colors(0x12151c, 0x1b2029, 0x2d3544, 0xe9eef5, 0x8d97a7, 0x3ddc97);
            case WORKSPACES -> new Colors(0x0f1118, 0x161925, 0x2a2f42, 0xe8eaf2, 0x8a90a6, 0x7a6bf7);
            default -> null;
        };
    }

    /** Задаёт шрифты и глобальные свойства FlatLaf; вызывать до {@code UIManager.setLookAndFeel}. */
    public static void prepare(UiShellKind kind) {
        prepare(kind, false);
    }

    /** {@code keepUserFont} — пользователь выбрал свой шрифт в «Персонализации»: он сильнее шрифта облика. */
    public static void prepare(UiShellKind kind, boolean keepUserFont) {
        Colors c = colors(kind);
        if (c == null) {
            FlatLaf.setGlobalExtraDefaults(null);
            return;
        }
        FlatInterFont.install();
        FlatJetBrainsMonoFont.install();
        if (!keepUserFont) {
            FlatLaf.setPreferredFontFamily(FlatInterFont.FAMILY);
        }
        FlatLaf.setPreferredMonospacedFontFamily(FlatJetBrainsMonoFont.FAMILY);
        boolean route = kind == UiShellKind.GUIDE;
        int inset = lighten(c.panel, 0.06f);
        Map<String, String> d = new HashMap<>();
        d.put("@accentColor", hex(c.accent));
        d.put("@background", hex(c.bg));
        d.put("@foreground", hex(c.text));
        d.put("Panel.background", hex(c.bg));
        d.put("Component.arc", route ? "14" : "6");
        d.put("Button.arc", route ? "999" : "6");
        d.put("TextComponent.arc", route ? "14" : "6");
        d.put("ProgressBar.arc", "999");
        d.put("CheckBox.arc", "6");
        d.put("Component.focusWidth", "1");
        d.put("Component.innerFocusWidth", "0");
        d.put("Button.margin", route ? "6,18,6,18" : "4,12,4,12");
        d.put("Button.minimumHeight", route ? "38" : "28");
        d.put("Button.background", hex(route ? inset : c.panel));
        d.put("Button.borderColor", hex(route ? inset : c.border));
        d.put("Button.default.background", hex(c.accent));
        d.put("Button.default.foreground", route ? "#0b1a13" : "#ffffff");
        d.put("Button.toolbar.hoverBackground", hex(inset));
        d.put("Component.borderColor", hex(c.border));
        d.put("TextField.background", hex(route ? inset : c.bg));
        d.put("ComboBox.background", hex(route ? inset : c.bg));
        d.put("Spinner.background", hex(route ? inset : c.bg));
        d.put("ScrollBar.thumbArc", "999");
        d.put("ScrollBar.thumbInsets", "2,2,2,2");
        d.put("ScrollBar.width", "12");
        d.put("ScrollBar.showButtons", "false");
        d.put("TabbedPane.tabType", "underlined");
        d.put("TabbedPane.tabHeight", route ? "40" : "34");
        d.put("TabbedPane.selectedBackground", hex(c.bg));
        d.put("TabbedPane.underlineColor", hex(c.accent));
        d.put("TabbedPane.inactiveUnderlineColor", hex(c.border));
        d.put("TabbedPane.hoverColor", hex(c.panel));
        d.put("Table.background", hex(c.panel));
        d.put("Tree.background", hex(c.panel));
        d.put("List.background", hex(c.panel));
        d.put("Table.rowHeight", route ? "34" : "26");
        d.put("Tree.rowHeight", route ? "32" : "26");
        d.put("TitledBorder.titleColor", hex(c.muted));
        d.put("Separator.foreground", hex(c.border));
        d.put("SplitPane.dividerSize", "8");
        d.put("TitlePane.background", hex(c.bg));
        d.put("MenuBar.background", hex(c.bg));
        FlatLaf.setGlobalExtraDefaults(d);
    }

    /** Переопределяет палитру приложения; вызывать после {@code Palette.applyTheme}. Цвета из профиля сильнее акцента облика. */
    public static void applyPalette(UiShellKind kind, boolean profileHasAccent) {
        Colors c = colors(kind);
        if (c == null) {
            return;
        }
        Palette.BG = new Color(c.bg);
        Palette.PANEL = new Color(c.panel);
        Palette.BORDER = new Color(c.border);
        Palette.TEXT = new Color(c.text);
        Palette.MUTED = new Color(c.muted);
        Palette.CELL_BG = Palette.BG;
        Palette.CELL_FILL = Palette.PANEL;
        Palette.CELL_BORDER = Palette.BORDER;
        if (!profileHasAccent) {
            Palette.ACCENT = new Color(c.accent);
        }
    }

    private static int lighten(int rgb, float amount) {
        int r = (rgb >> 16) & 255;
        int g = (rgb >> 8) & 255;
        int b = rgb & 255;
        r += (int) ((255 - r) * amount);
        g += (int) ((255 - g) * amount);
        b += (int) ((255 - b) * amount);
        return (r << 16) | (g << 8) | b;
    }

    private static String hex(int rgb) {
        return String.format("#%06x", rgb & 0xFFFFFF);
    }
}
