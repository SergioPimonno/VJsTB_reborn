package com.vjstb.ledscheme.ui;

/**
 * Облик главного окна (ветка {@code avetb_visuals}, {@code docs/avetb-visuals/PLAN.md}): одни и те же этапы и панели,
 * разная рама вокруг них. Выбирается в «Настройки → Внешний вид → Облик интерфейса», применяется при следующем запуске
 * (панели этапов собираются один раз, как и тема). Неизвестный или пустой id в профиле — классический облик, чтобы старые
 * профили открывались как раньше.
 */
public enum UiShellKind {
    /** Привычная полоса вкладок этапов сверху. */
    CLASSIC("classic", "Классический", "Полоса вкладок этапов сверху, как раньше"),
    /** «Маршрут»: шаги слева с отметками пройденного и кнопки «Назад / Далее». */
    GUIDE("guide", "Маршрут", "Шаги слева, подсказка текущего этапа и кнопка «Далее»: для тех, кто делает проект не каждый день"),
    /** «Рабочие столы»: вкладки-раскладки, в каждой несколько этапов рядом. */
    WORKSPACES("workspaces", "Рабочие столы", "Вкладки-раскладки: несколько этапов рядом, свои столы под задачу");

    private final String id;
    private final String title;
    private final String description;

    UiShellKind(String id, String title, String description) {
        this.id = id;
        this.title = title;
        this.description = description;
    }

    public String id() {
        return id;
    }

    public String title() {
        return title;
    }

    public String description() {
        return description;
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
        return title;
    }
}
