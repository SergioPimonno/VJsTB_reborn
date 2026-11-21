package com.vjstb.ledscheme.ui;

import java.awt.Font;
import java.io.InputStream;
import java.util.HashMap;
import java.util.Map;

/**
 * The fonts that ship with the application for interface networks ({@code style.font}): Rubik and Fira Sans Condensed,
 * both under the SIL Open Font License (texts next to the files in {@code /fonts}). Loaded once on first use; a font that
 * cannot be read is simply not applied, so a theme never breaks the window over a font.
 */
final class NetFonts {
    private static final Map<String, Font> CACHE = new HashMap<>();

    private NetFonts() {}

    /** Whether the family has a real bold file (otherwise bold is synthesised from the regular one). */
    static boolean hasBold(String name) {
        return name.equals("fira");
    }

    /** The font for {@code rubik} or {@code fira}, or {@code null} if it is unknown or unreadable. */
    static synchronized Font get(String name, boolean bold) {
        String file = switch (name) {
            case "rubik" -> "Rubik.ttf";
            case "fira" -> bold ? "FiraSansCondensed-Bold.ttf" : "FiraSansCondensed-Regular.ttf";
            default -> null;
        };
        if (file == null) return null;
        return CACHE.computeIfAbsent(file, f -> {
            try (InputStream in = NetFonts.class.getResourceAsStream("/fonts/" + f)) {
                return in == null ? null : Font.createFont(Font.TRUETYPE_FONT, in);
            } catch (Exception e) {
                return null;
            }
        });
    }
}
