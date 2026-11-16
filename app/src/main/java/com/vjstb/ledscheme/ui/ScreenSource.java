package com.vjstb.ledscheme.ui;

import com.vjstb.ledscheme.model.Screen;
import com.vjstb.ledscheme.service.AppModel;
import java.util.function.Supplier;

/**
 * Откуда панель этапа (холст, построитель цепочек, виды приёмных карт и блоков питания) берёт экран для отрисовки и чтения.
 * По умолчанию это выбранный в модели экран, как раньше. Оболочка «Рабочие столы» (ветка avetb_visuals) может подменить его
 * закреплённым экраном панели ({@link #setOverride}): тогда две панели одного этапа показывают разные экраны. Действия, которые
 * меняют модель, по-прежнему идут через выбранный в модели экран: оболочка делает выбранным экран панели, в которую кликнули.
 */
public final class ScreenSource {

    private final AppModel model;
    private Supplier<Screen> override;

    public ScreenSource(AppModel model) {
        this.model = model;
    }

    /** Экран для показа: закреплённый, если задан и найден, иначе выбранный в модели. */
    public Screen get() {
        if (override != null) {
            Screen s = override.get();
            if (s != null) {
                return s;
            }
        }
        return model.getCurrentScreen();
    }

    /** {@code null} — снова следовать за выбранным в модели экраном. */
    public void setOverride(Supplier<Screen> override) {
        this.override = override;
    }
}
