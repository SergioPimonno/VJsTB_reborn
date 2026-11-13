package com.vjstb.ledscheme.model;

/** Как слой контента проецируется на экраны («Маппинг», {@code docs/next-version/MAPPING.md}). */
public enum ContentProjection {
    /** Слой выведен на канвас; экран берёт свой участок по размещению на канвасе. */
    CANVAS("По канвасу"),
    /** Файл целиком растягивается на каждый экран отдельно (вписывание — {@link ContentFit} слоя). */
    MASK("По маске"),
    /** Участок контента для каждого экрана задаёт выбранный {@link ContentMapping}. */
    MAPPING("По маппингу");

    private final String label;

    ContentProjection(String label) {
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
