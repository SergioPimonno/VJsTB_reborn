package com.vjstb.ledscheme.model;

import com.vjstb.ledscheme.i18n.UiText;

/** Как контент вписывается в канвас слоя (аналог режимов вписывания в медиасерверах). */
public enum ContentFit {
    /** Целиком внутри канваса с сохранением пропорций (по краям могут остаться поля). */
    FIT("fit.fit"),
    /** Заполняет весь канвас с сохранением пропорций (лишнее обрезается). */
    FILL("fit.fill"),
    /** Растягивается на весь канвас без сохранения пропорций. */
    STRETCH("fit.stretch"),
    /** 1:1 по центру канваса. */
    ORIGINAL("fit.original");

    private final String labelKey;

    ContentFit(String labelKey) {
        this.labelKey = labelKey;
    }

    public String getLabel() {
        return UiText.get("sceneMedia", labelKey);
    }

    @Override
    public String toString() {
        return getLabel();
    }
}
