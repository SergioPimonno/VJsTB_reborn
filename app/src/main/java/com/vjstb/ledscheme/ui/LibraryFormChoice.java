package com.vjstb.ledscheme.ui;

import com.vjstb.ledscheme.i18n.UiText;

/** A built-in combo box option stays distinct from a library entry with the same display name. */
record LibraryFormChoice(String key) {
    @Override
    public String toString() {
        return UiText.get("libraryForms", key);
    }
}
