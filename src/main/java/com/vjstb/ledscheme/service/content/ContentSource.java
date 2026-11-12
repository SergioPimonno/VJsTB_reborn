package com.vjstb.ledscheme.service.content;

import java.awt.image.BufferedImage;

/**
 * Источник кадров тестового контента (картинка, GIF, позже видео): кадр по времени. Кадры — {@code TYPE_INT_ARGB},
 * альфа-канал сохраняется (каша, рамка поверх нижних слоёв).
 */
public interface ContentSource {

    int width();

    int height();

    /** Длительность анимации, секунды; {@code 0} — статичная картинка. */
    double durationSec();

    /**
     * Кадр на момент {@code tSec} от начала источника. Для анимации время за пределами длительности
     * зацикливается ({@code loop}) или останавливается на последнем кадре.
     */
    BufferedImage frame(double tSec, boolean loop);
}
