package com.vjstb.ledscheme.ui.stage;

import com.vjstb.ledscheme.i18n.UiText;

import java.util.EnumSet;
import java.util.List;
import java.util.Set;

/**
 * Части вывода этапа «Вывод» (запрос 2026-10-05): каждая — строка таблицы «Состав вывода» с галочкой
 * «в общий вывод» и своей кнопкой «Экспортировать». Пакет документации выгружает ровно отмеченные части,
 * отдельная кнопка — одну; код один и тот же ({@code OutputStagePanel#runExport}).
 *
 * <p>{@link #defaultOn} — состав пакета ДО появления галочек: питание, сигнал, маски, транспорт, сводка и
 * спецификация. Таблица экранов, Планер пультовой и пресеты (Resolume, After Effects) выключены, пока пользователь сам их не
 * отметил, чтобы привычный пакет не разросся неожиданными файлами.
 */
public enum OutputPart {
    POWER("part.power", true),
    SIGNAL("part.signal", true),
    MASKS("part.masks", true),
    TRANSPORT("part.transport", true),
    CONTROL_ROOM("part.controlRoom", false),
    SCREENS("part.screens", false),
    CONNECTION_MAP("part.modules", false),
    RESOLUME("part.resolume", false),
    AFTER_EFFECTS("part.afterEffects", false),
    REPORT("part.report", true),
    SPEC("part.spec", true);

    private final String labelKey;
    private final boolean defaultOn;

    OutputPart(String labelKey, boolean defaultOn) {
        this.labelKey = labelKey;
        this.defaultOn = defaultOn;
    }

    public boolean available() {
        String module = switch (this) {
            case POWER, SIGNAL -> com.vjstb.ledscheme.service.Modules.WIRING;
            case MASKS, RESOLUME, AFTER_EFFECTS -> com.vjstb.ledscheme.service.Modules.MASKS;
            case TRANSPORT -> com.vjstb.ledscheme.service.Modules.VEHICLE;
            case CONTROL_ROOM -> com.vjstb.ledscheme.service.Modules.PLANNER;
            case CONNECTION_MAP -> com.vjstb.ledscheme.service.Modules.RECEIVERS;
            default -> null;
        };
        return module == null || com.vjstb.ledscheme.service.Modules.isEnabled(module);
    }

    public String label() {
        return UiText.get("stageOutput", labelKey);
    }

    /** Части, входящие в общий вывод, пока выбор не сохранён в профиле. */
    public static Set<OutputPart> defaults() {
        Set<OutputPart> result = EnumSet.noneOf(OutputPart.class);
        for (OutputPart p : values()) {
            if (p.defaultOn) {
                result.add(p);
            }
        }
        return result;
    }

    /** Сохранённый в профиле выбор (имена частей); {@code null} — выбор не делали, берутся
     *  {@link #defaults()}. Неизвестные имена (профиль от будущей версии) пропускаются. */
    public static Set<OutputPart> fromNames(List<String> names) {
        if (names == null) {
            return defaults();
        }
        Set<OutputPart> result = EnumSet.noneOf(OutputPart.class);
        for (String n : names) {
            for (OutputPart p : values()) {
                if (p.name().equals(n)) {
                    result.add(p);
                }
            }
        }
        return result;
    }

    public static List<String> toNames(Set<OutputPart> parts) {
        List<String> names = new java.util.ArrayList<>();
        for (OutputPart p : values()) {
            if (parts.contains(p)) {
                names.add(p.name());
            }
        }
        return names;
    }
}
