package com.vjstb.ledscheme;

import java.io.File;

/**
 * Каталог данных приложения (проект, настройки, библиотека, логи, кеш видео). По умолчанию {@code ~/.led-scheme/}.
 * <b>Портативный режим</b> (установщик, «распаковал и работает»): если рядом с приложением лежит файл
 * {@code portable.flag}, данные живут в {@code <папка приложения>/data}; явно задать каталог можно свойством
 * {@code -Dave.data=...}. Папка приложения — рабочий каталог ({@code user.dir}), который выставляет лаунчер jpackage.
 */
public final class AppPaths {

    private AppPaths() {
    }

    /** Каталог данных (может ещё не существовать). */
    public static File dataDir() {
        String explicit = System.getProperty("ave.data");
        if (explicit != null && !explicit.isBlank()) {
            return new File(explicit);
        }
        File appDir = appDir();
        if (new File(appDir, "portable.flag").isFile()) {
            return new File(appDir, "data");
        }
        return new File(System.getProperty("user.home", "."), ProductIdentity.defaultDataDirectory());
    }

    /** Папка приложения (там же лежат {@code modules.properties}, {@code portable.flag}, {@code ffmpeg/}). */
    public static File appDir() {
        String explicit = System.getProperty("ave.app");
        if (explicit != null && !explicit.isBlank()) {
            return new File(explicit);
        }
        // app-image jpackage: <папка приложения>/app/led-scheme.jar — берём каталог над «app» (рабочий каталог у
        // ярлыка может быть любым). Запуск из IDE/`java -jar` вне app-image — рабочий каталог.
        try {
            java.net.URL loc = AppPaths.class.getProtectionDomain().getCodeSource().getLocation();
            File jar = new File(loc.toURI());
            File parent = jar.getParentFile();
            if (jar.isFile() && parent != null && "app".equals(parent.getName()) && parent.getParentFile() != null) {
                return parent.getParentFile();
            }
        } catch (Exception ignored) {
            // не удалось определить расположение jar — рабочий каталог
        }
        return new File(System.getProperty("user.dir", "."));
    }
}
