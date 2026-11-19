package com.vjstb.ledscheme.ui;

import com.vjstb.ledscheme.i18n.UiText;
import javax.swing.DefaultListCellRenderer;
import javax.swing.JComboBox;

/** Localized captions for enum choices. The combo model retains the original settings values. */
final class SettingsChoices {
    private SettingsChoices() {}

    static String label(Enum<?> value) {
        return UiText.get("settingsChoices", value.getDeclaringClass().getSimpleName() + "." + value.name());
    }

    static <E extends Enum<E>> JComboBox<E> combo(E[] values) {
        JComboBox<E> combo = new JComboBox<>(values);
        DefaultListCellRenderer renderer = new DefaultListCellRenderer();
        combo.setRenderer((list, value, index, selected, focus) ->
                renderer.getListCellRendererComponent(list, value == null ? "" : label(value), index, selected, focus));
        return combo;
    }
}
