package com.vjstb.ledscheme.ui;

import com.vjstb.ledscheme.i18n.UiText;
import com.vjstb.ledscheme.model.CabinetShape;

public final class LibraryText {
    private LibraryText() {}

    static String shapeLabel(CabinetShape shape) {
        return UiText.get("libraryForms", "cabinet.shape." + shape.name());
    }

    public static String libraryText(String key, Object... args) {
        return args.length == 0 ? UiText.get("libraryTools", key) : UiText.get("libraryTools", key, args);
    }
}
