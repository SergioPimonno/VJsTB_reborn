package com.vjstb.ledscheme.ui;

import java.io.InputStream;
import java.util.Properties;

/**
 * Какой вариант группового редактирования кабинетов включён в этой сборке (ветка {@code claude/setup-selection-variants}).
 * Источник — системное свойство {@code ave.setup.variant} (A/B/C) либо файл {@code setup-variant.properties} в jar
 * (ключи {@code variant}, {@code only=setup}); без них редактор выключен и Сетап работает как раньше. Тестовые сборки
 * трёх вариантов — один и тот же код, различается только этот файл.
 */
public final class SetupVariant {

    private static final Properties PROPS = load();

    private SetupVariant() {
    }

    private static Properties load() {
        Properties p = new Properties();
        try (InputStream in = SetupVariant.class.getResourceAsStream("/setup-variant.properties")) {
            if (in != null) {
                p.load(in);
            }
        } catch (Exception ignored) {
            // файла нет или он повреждён — редактор выключен
        }
        return p;
    }

    private static String get(String key) {
        String v = System.getProperty("ave." + (key.equals("variant") ? "setup.variant" : "only"));
        return v != null && !v.isBlank() ? v.trim() : PROPS.getProperty(key);
    }

    /** Включено ли групповое редактирование кабинетов (любое значение {@code variant}). */
    public static boolean enabled() {
        String v = get("variant");
        return v != null && !v.isBlank();
    }

    /** Показывать только этап «Сетап» (без переключателя этапов) — для тестовых сборок вариантов. */
    public static boolean onlySetup() {
        return "setup".equalsIgnoreCase(get("only"));
    }
}
