package com.vjstb.ledscheme.ui;

import com.vjstb.ledscheme.i18n.UiText;

/**
 * Облик главного окна (ветка {@code avetb_visuals}, {@code docs/avetb-visuals/PLAN.md}): одни и те же этапы и панели,
 * разная рама вокруг них. Выбирается в «Настройки → Внешний вид → Облик интерфейса», применяется при следующем запуске
 * (панели этапов собираются один раз, как и тема). Неизвестный или пустой id в профиле — классический облик, чтобы старые
 * профили открывались как раньше.
 */
public enum UiShellKind {
    /** Привычная полоса вкладок этапов сверху. */
    CLASSIC("classic", "layout.classic", "layout.classic.tip"),
    /** «Маршрут»: шаги слева с отметками пройденного и кнопки «Назад / Далее». */
    GUIDE("guide", "layout.guide", "layout.guide.tip"),
    /** «Рабочие столы»: вкладки-раскладки, в каждой несколько этапов рядом. */
    WORKSPACES("workspaces", "layout.desks", "layout.desks.tip");

    private final String id;
    private final String titleKey;
    private final String descriptionKey;

    UiShellKind(String id, String title, String description) {
        this.id = id;
        this.titleKey = title;
        this.descriptionKey = description;
    }

    public String id() {
        return id;
    }

    public String title() {
        return UiText.get("shellLayout", titleKey);
    }

    public String description() {
        return UiText.get("shellLayout", descriptionKey);
    }

    public static UiShellKind byId(String id) {
        for (UiShellKind k : values()) {
            if (k.id.equals(id)) {
                return k;
            }
        }
        return CLASSIC;
    }

    @Override
    public String toString() {
        return title();
    }
}
