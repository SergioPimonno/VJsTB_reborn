package com.vjstb.ledscheme.i18n;

import java.text.MessageFormat;
import java.util.Locale;
import java.util.ResourceBundle;

/** Language of application-supplied text. File formats and project data have their own contracts. */
public final class UiText {
    private static final Locale RUSSIAN = Locale.forLanguageTag("ru");
    private static volatile Locale language = RUSSIAN;

    // Only resource values have a code. A user caption with identical characters is still user data.
    private static final java.util.IdentityHashMap<String, String> codes = new java.util.IdentityHashMap<>();

    public static synchronized String codeOf(String text) {
        return codes.get(text);
    }

    private static final ThreadLocal<Locale> exportLanguage = new ThreadLocal<>();

    @FunctionalInterface
    public interface Scoped<T, E extends Exception> {
        T get() throws E;
    }

    /** Only generated document content runs in this scope. Restore the previous language even on a worker failure. */
    public static <T, E extends Exception> T withExportLanguage(String tag, Scoped<T, E> body) throws E {
        Locale previous = exportLanguage.get();
        if ("en".equals(tag)) exportLanguage.set(Locale.ENGLISH);
        else if ("ru".equals(tag)) exportLanguage.set(RUSSIAN);
        else exportLanguage.remove();
        try {
            return body.get();
        } finally {
            if (previous == null) exportLanguage.remove();
            else exportLanguage.set(previous);
        }
    }

    public static boolean hasExportLanguage() {
        return exportLanguage.get() != null;
    }

    private UiText() {}

    public static void initialize(String tag) {
        language = "en".equals(tag) ? Locale.ENGLISH : RUSSIAN;
    }

    public static Locale locale() {
        Locale scoped = exportLanguage.get();
        return scoped == null ? language : scoped;
    }

    public static boolean en() {
        return Locale.ENGLISH.equals(locale());
    }

    public static String get(String bundle, String key) {
        String value = ResourceBundle.getBundle("i18n." + bundle, locale()).getString(key);
        synchronized (UiText.class) {
            if (codes.size() < 32768 && !codes.containsKey(value)) codes.put(value, bundle + "." + key);
        }
        return value;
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
        return new MessageFormat(pattern, locale()).format(values);
    }
}
