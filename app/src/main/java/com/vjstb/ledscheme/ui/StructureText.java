package com.vjstb.ledscheme.ui;

import com.vjstb.ledscheme.i18n.UiText;

final class StructureText {
    private StructureText() {}

    static String structureText(String key, Object... values) {
        String pattern = UiText.get("structureUi", key);
        return values.length == 0 ? pattern : String.format(UiText.locale(), pattern, values);
    }

    /** Floor summaries show whole values without a decimal separator, otherwise one decimal place. */
    static String decimal(double value) {
        return value == Math.rint(value) ? Long.toString((long) value) : String.format(UiText.locale(), "%.1f", value);
    }
}
