package com.vjstb.ledscheme.i18n;

/** Display text for model operations. The caller retains the original names, identifiers and action data. */
public final class ModelMessages {
    private ModelMessages() {}

    public static String modelMessage(String key) {
        return UiText.get("modelMessages", key);
    }

    public static String modelMessage(String key, Object... values) {
        // Treat identifiers, coordinates and port numbers as literal text, without digit grouping.
        String[] arguments = new String[values.length];
        for (int i = 0; i < values.length; i++) arguments[i] = String.valueOf(values[i]);
        return UiText.get("modelMessages", key, (Object[]) arguments);
    }
}
