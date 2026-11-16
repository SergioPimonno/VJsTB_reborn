package com.vjstb.ledscheme.model;

/** Как контент вписывается в канвас слоя (аналог режимов вписывания в медиасерверах). */
public enum ContentFit {
    /** Целиком внутри канваса с сохранением пропорций (по краям могут остаться поля). */
    FIT("Вписать"),
    /** Заполняет весь канвас с сохранением пропорций (лишнее обрезается). */
    FILL("Заполнить"),
    /** Растягивается на весь канвас без сохранения пропорций. */
    STRETCH("Растянуть"),
    /** 1:1 по центру канваса. */
    ORIGINAL("1:1");

    private final String label;

    ContentFit(String label) {
        this.label = label;
    }

    public String getLabel() {
        return label;
    }

    @Override
    public String toString() {
        return label;
    }
}
