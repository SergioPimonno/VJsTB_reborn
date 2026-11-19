package com.vjstb.ledscheme.model;

import com.vjstb.ledscheme.i18n.UiText;
import java.awt.Color;

/**
 * Цветовая пара чек-борда маски экрана (Task #13/v1.6) — позволяет визуально
 * различать экраны при объединении их масок в общий канвас (например, левый
 * экран — Red/Gray, центральный — Green/Gray, правый — Blue/Gray), под теми же
 * узнаваемыми названиями, что и в референсном списке пресетов стороннего
 * медиасервера пользователя. «Обычный» — прежнее поведение (два тёмных
 * нейтральных оттенка, как было до этой задачи) и остаётся значением по
 * умолчанию, чтобы уже сгенерированные маски не поменяли вид без явного выбора.
 * Развёртки/градиенты (Full H/V Colour sweep, Grayscale H/V, Rainbow) и сложные
 * тестовые паттерны (Fruit/Search/Glazed/Union/TCT и т.д.) из референсного списка
 * сюда сознательно не портированы — не документированы и не нужны для простой
 * визуальной идентификации кабинетов/экранов.
 */
public enum MaskColorPreset {
    NORMAL("maskColor.normal", 0x2b2f36, 0x3d434c),
    WHITE("maskColor.white", 0xf0f0f0, 0xd0d0d0),
    GRAY("maskColor.gray", 0x808080, 0x606060),
    BLACK("maskColor.black", 0x1a1a1a, 0x000000),
    BLACK_WHITE("maskColor.black_white", 0x000000, 0xffffff),
    LIGHT_DARK_GRAY("maskColor.light_dark_gray", 0xc8c8c8, 0x404040),
    RED_GRAY("maskColor.red_gray", 0xcc2222, 0x404040),
    GREEN_GRAY("maskColor.green_gray", 0x22cc22, 0x404040),
    BLUE_GRAY("maskColor.blue_gray", 0x2266cc, 0x404040),
    FULL_RED("maskColor.full_red", 0xff0000, 0xaa0000),
    FULL_GREEN("maskColor.full_green", 0x00ff00, 0x00aa00),
    FULL_BLUE("maskColor.full_blue", 0x0000ff, 0x0000aa),
    /** Собственная пара цветов экрана (2026-09-30, запрос пользователя: «своя пара цветов
     *  для маски») — сами цвета лежат в {@link Screen#getMaskColorA()}/{@code B}, а не в
     *  перечислении. Запасные цвета здесь = {@link #NORMAL}: если пара почему-то не задана
     *  (старый клиент, ручная правка JSON), маска выглядит как «Обычный», а не ломается.
     *  Единственный способ получить цвет клетки — {@link Screen#maskColor(int)}.
     *  ВАЖНО: JS-копия {@code MASK_PRESETS} веб-редактора масок (ledscheme-server) это
     *  значение сознательно НЕ содержит (золотое правило 4, трек E). */
    CUSTOM("maskColor.custom", 0x2b2f36, 0x3d434c);

    private final String labelKey;
    private final int colorA;
    private final int colorB;

    MaskColorPreset(String labelKey, int colorA, int colorB) {
        this.labelKey = labelKey;
        this.colorA = colorA;
        this.colorB = colorB;
    }

    public String getLabel() {
        return UiText.get("sceneMedia", labelKey);
    }

    /** Цвет чек-борд-клетки по чётности (rowIndex + colIndex) % 2 — 0 или 1;
     *  два разных, но не сливающихся друг с другом оттенка, чтобы клетки
     *  оставались различимы (важно для «Full X», где иначе была бы сплошная
     *  заливка одним цветом без видимой границы между кабинетами). */
    public Color color(int parity) {
        return new Color(parity == 0 ? colorA : colorB);
    }

    @Override
    public String toString() {
        return getLabel();
    }
}
