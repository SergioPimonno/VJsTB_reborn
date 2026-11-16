package com.vjstb.ledscheme.settings;

/**
 * Как рисовать оптические линии общей схемы (запрос 2026-11-16: «стеклянная» оптика, чтобы выделялась на плотной схеме).
 * Цвет линии (свой, по типу кабеля или по роли) сохраняется — меняется только оформление штриха. Контур всегда тёмный
 * (на светлом фоне сердцевина без него теряется), поэтому оба стеклянных варианта читаются и в чёрно-белой печати.
 */
public enum OpticalLineStyle {
    STANDARD("Стандарт (как остальные линии)"),
    OUTLINE_GLOW("Контур и блик"),
    TUBE("Трубка (оболочка и жила)");

    private final String label;

    OpticalLineStyle(String label) {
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
