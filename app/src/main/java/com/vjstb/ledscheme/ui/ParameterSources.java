package com.vjstb.ledscheme.ui;

import javax.swing.JComponent;

/**
 * Ties a live panel field to a catalog value, so the designer can offer "take this parameter". The link is a
 * stable catalog id on the component, not its caption or position: a translation or a re-laid-out panel keeps it.
 */
public final class ParameterSources {
    public static final String KEY = "ave.theme.parameter";

    private ParameterSources() {}

    /** Marks a field (or its caption) as the panel's view of catalog value {@code id}; returns it for chaining. */
    public static <T extends JComponent> T tag(T component, String id) {
        component.putClientProperty(KEY, id);
        return component;
    }
}
