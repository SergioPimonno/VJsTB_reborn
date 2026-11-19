package com.vjstb.ledscheme.i18n;

import java.util.Locale;
import java.util.ResourceBundle;

/** Generated specification labels were historically Russian even with an English interface. */
public final class SpecificationText {
    private SpecificationText() { }

    public static String specText(String key) {
        Locale locale = UiText.hasExportLanguage() ? UiText.locale() : Locale.forLanguageTag("ru");
        return ResourceBundle.getBundle("i18n.specification", locale).getString(key);
    }
}
