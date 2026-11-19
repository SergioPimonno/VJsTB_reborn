package com.vjstb.ledscheme.model;

import com.vjstb.ledscheme.i18n.UiText;

/** Как слой контента проецируется на экраны («Маппинг», {@code docs/next-version/MAPPING.md}). */
public enum ContentProjection {
    /** Слой выведен на канвас; экран берёт свой участок по размещению на канвасе. */
    CANVAS("projection.canvas"),
    /** Файл целиком растягивается на каждый экран отдельно (вписывание — {@link ContentFit} слоя). */
    MASK("projection.mask"),
    /** Участок контента для каждого экрана задаёт выбранный {@link ContentMapping}. */
    MAPPING("projection.mapping");

    private final String labelKey;

    ContentProjection(String labelKey) {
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
