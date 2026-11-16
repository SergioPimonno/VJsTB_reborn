package com.vjstb.ledscheme.model;

/** Тип маппинга контента (по образцу d3; решение пользователя 2026-11-13: нужны только Feed и Direct). */
public enum MappingType {
    /** Участки контента для экранов задают прямоугольники ({@link MappingRect}) на кадре маппинга. */
    FEED("Feed"),
    /** Каждый экран из списка показывает весь контент целиком (вписывание — по режиму слоя), без прямоугольников. */
    DIRECT("Direct");

    private final String label;

    MappingType(String label) {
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
