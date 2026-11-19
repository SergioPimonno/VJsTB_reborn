package com.vjstb.ledscheme.i18n;

import java.text.MessageFormat;
import java.util.Locale;
import java.util.ResourceBundle;

/** Language of application-supplied text. File formats and project data have their own contracts. */
public final class UiText {
    private static final Locale RUSSIAN = Locale.forLanguageTag("ru");
    private static volatile Locale language = RUSSIAN;

    private UiText() {}

    public static void initialize(String tag) {
        language = "en".equals(tag) ? Locale.ENGLISH : RUSSIAN;
    }

    public static Locale locale() {
        return language;
    }

    public static boolean en() {
        return Locale.ENGLISH.equals(language);
    }

    public static String get(String bundle, String key) {
        return ResourceBundle.getBundle("i18n." + bundle, language).getString(key);
    }

    public static String get(String bundle, String key, Object... arguments) {
        String pattern = get(bundle, key);
        // A plain placeholder also carries port numbers, resolutions and revision IDs. Keep these
        // ungrouped in both languages. Explicit number and choice formats still receive the number.
        Object[] values = arguments;
        for (int i = 0; i < arguments.length; i++) {
            Object value = arguments[i];
            boolean integral = value instanceof Integer || value instanceof Long || value instanceof Short || value instanceof Byte;
            if (integral && !pattern.contains("{" + i + ",")) {
                if (values == arguments) values = arguments.clone();
                values[i] = value.toString();
            }
        }
        return new MessageFormat(pattern, language).format(values);
    }
}
