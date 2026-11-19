package com.vjstb.ledscheme.equipment;

import java.lang.reflect.Method;
import java.text.MessageFormat;
import java.util.Arrays;
import java.util.Locale;
import java.util.ResourceBundle;

/** The add-on is also compiled and loaded against API 1 hosts that predate UiText. */
public final class EquipmentText {
    private static final String LOCAL_BUNDLE = "com.vjstb.ledscheme.equipment.i18n.companyEquipment";
    private static final Locale RUSSIAN = Locale.forLanguageTag("ru");
    private static final Method HOST_LOCALE = findHostLocale();

    private EquipmentText() {}

    public static String tr(String key) {
        return pattern(key, language());
    }

    public static String tr(String key, Object... values) {
        Locale language = language();
        // Keep source row numbers, IDs and quantities verbatim, as in the original messages.
        String[] arguments = Arrays.stream(values).map(String::valueOf).toArray(String[]::new);
        return new MessageFormat(pattern(key, language), language).format(arguments);
    }

    private static Locale language() {
        if (HOST_LOCALE == null) {
            // API 1 originally shipped in Russian and has no application language selector.
            return "en".equals(System.getProperty("ave.companyEquipment.language")) ? Locale.ENGLISH : RUSSIAN;
        }
        try {
            return (Locale) HOST_LOCALE.invoke(null);
        } catch (ReflectiveOperationException ex) {
            throw new IllegalStateException(ex);
        }
    }

    private static String pattern(String key, Locale language) {
        return ResourceBundle.getBundle(LOCAL_BUNDLE, language, EquipmentText.class.getClassLoader()).getString(key);
    }

    private static Method findHostLocale() {
        try {
            Class<?> ui = Class.forName("com.vjstb.ledscheme.i18n.UiText", false, EquipmentText.class.getClassLoader());
            return ui.getMethod("locale");
        } catch (ClassNotFoundException | NoSuchMethodException oldHost) {
            return null;
        }
    }
}
