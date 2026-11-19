package com.vjstb.ledscheme.ui;

import com.vjstb.ledscheme.i18n.UiText;

/** Generated labels that historically used Russian even when the interface used another language. */
public final class DocumentText {
    private DocumentText() {}

    public static String get(String key, Object... args) {
        if (UiText.hasExportLanguage()) return UiText.get("documentOutput", key, args);
        return UiText.withExportLanguage("ru", () -> UiText.get("documentOutput", key, args));
    }
}
