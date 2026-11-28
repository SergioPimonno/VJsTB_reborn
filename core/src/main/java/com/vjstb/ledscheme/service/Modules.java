package com.vjstb.ledscheme.service;

import com.vjstb.ledscheme.i18n.UiText;
import com.vjstb.ledscheme.AppPaths;
import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.Properties;

/**
 * Необязательные модули приложения (v3.0, установщик с конфигуратором, {@code docs/next-version/INSTALLER.md}, фаза 0).
 * Какие модули поставлены, решает установщик и пишет {@code modules.properties} ({@code id=true|false}) в папку
 * приложения; файла нет — включено всё (запуск из IDE/jar, старые установки). Выключенный модуль только скрывает свои
 * пункты меню, этапы и кнопки: данные проекта (модель общая) остаются в файле и сохраняются как есть.
 */
public final class Modules {

    /** Расключение питания и сигнала; скрывает инструменты, но сохраняет данные схем. */
    public static final String WIRING = "wiring";
    /** Генерация масок. */
    public static final String MASKS = "masks";
    /** 3D-сцена: экраны и маски в 3D, камеры, рендер превью (контент — в {@link #CONTENT_PREVIEW}). */
    public static final String SCENE_3D = "scene3d";
    /** Наземный конструктив, изогнутые/напольные экраны, 3D-вид конструктива. */
    public static final String STRUCTURE = "structure";
    /** Приёмные карты и блоки питания модульных экранов. */
    public static final String RECEIVERS = "receivers";
    /** Планер пультовой. */
    public static final String PLANNER = "planner";
    /** Калькулятор транспорта. */
    public static final String VEHICLE = "vehicle";
    /** Контент превью: таймлайн, слои контента, маппинги и видео (ffmpeg ставится вместе с модулем). */
    public static final String CONTENT_PREVIEW = "content_preview";

    /** Генератор технических заданий на контент (.docx/.pdf, конструктор шаблона). */
    public static final String CONTENT_TZ = "content_tz";

    public static final String THEME_DESIGNER = "theme_designer";

    /** Внешний API (локальный HTTP, MCP, headless) для ИИ-агентов, n8n и скриптов — {@code docs/external-api/PLAN.md}.
     *  Отдельный, но рекомендуемый модуль (решение 2026-11-16): установщик ставит его и в «Основном комплекте». */
    public static final String EXTERNAL_API = "external_api";

    /** Optional live cursors over Setup and diagrams; requires external_api. */
    public static final String AGENT_VISUALIZER = "agent_visualizer";

    /** Описание необязательного модуля для окна «Модули…». */
    public record Info(String id, String title, String description) {
    }

    /** Необязательные модули в порядке показа (импорт и облако — в базовом комплекте, не выносятся). */
    public static java.util.List<Info> optional() {
        return java.util.List.of(
                new Info(WIRING, UiText.get("moduleLabels", "module.wiring"), UiText.get("moduleLabels", "module.wiring.tip")),
                new Info(MASKS, UiText.get("moduleLabels", "module.masks"), UiText.get("moduleLabels", "module.masks.tip")),
                new Info(SCENE_3D, UiText.get("moduleLabels", "module.scene"), UiText.get("moduleLabels", "module.scene.tip")),
                new Info(STRUCTURE, UiText.get("moduleLabels", "module.structure"), UiText.get("moduleLabels", "module.structure.tip")),
                new Info(RECEIVERS, UiText.get("moduleLabels", "module.receivers"), UiText.get("moduleLabels", "module.receivers.tip")),
                new Info(PLANNER, UiText.get("moduleLabels", "module.planner"), UiText.get("moduleLabels", "module.planner.tip")),
                new Info(VEHICLE, UiText.get("moduleLabels", "module.transport"), UiText.get("moduleLabels", "module.transport.tip")),
                new Info(CONTENT_PREVIEW, UiText.get("moduleLabels", "module.preview"), UiText.get("moduleLabels", "module.preview.tip")),
                new Info(CONTENT_TZ, UiText.get("moduleLabels", "module.brief"), UiText.get("moduleLabels", "module.brief.tip")),
                new Info(THEME_DESIGNER, UiText.get("moduleLabels", "module.themeDesigner"), UiText.get("moduleLabels", "module.themeDesigner.tip")),
                new Info(AGENT_VISUALIZER, UiText.get("moduleLabels", "module.cursors"), UiText.get("moduleLabels", "module.cursors.tip")),
                new Info(EXTERNAL_API, UiText.get("moduleLabels", "module.api"),
                        UiText.get("moduleLabels", "module.api.tip")));
    }

    /** Workstation presets change available tools, never server permissions or stored project data. */
    public static java.util.Map<String, Boolean> profileDefaults(boolean manager) {
        var flags = new java.util.LinkedHashMap<String, Boolean>();
        for (Info info : optional()) flags.put(info.id(), !manager || WorkstationProfile.MANAGER.requires(info.id()) || info.id().equals(EXTERNAL_API));
        return flags;
    }

    public static WorkstationProfile profile() {
        if (com.vjstb.ledscheme.ProductIdentity.isInstalledProduct())
            return com.vjstb.ledscheme.ProductIdentity.isManager() ? WorkstationProfile.MANAGER : WorkstationProfile.ENGINEER;
        return WorkstationProfile.fromId(props().getProperty("profile"));
    }

    public static boolean supportsNovaLct() {
        return profile() != WorkstationProfile.MANAGER && isEnabled(WIRING);
    }

    /**
     * Сохраняет выбор модулей в {@code modules.properties} в папке приложения, а если туда писать нельзя (установка «для
     * всех» в Program Files) — в каталог данных. Применяется после перезапуска.
     */
    public static void save(java.util.Map<String, Boolean> flags) throws IOException {
        save(flags, ffmpegDir());
    }

    /** Путь к папке со своим ffmpeg (ключ {@code ffmpeg.dir}); {@code null} — не задан. */
    public static String ffmpegDir() {
        String v = props().getProperty(FFMPEG_DIR_KEY);
        return v == null || v.isBlank() ? null : v.trim();
    }

    public static final String FFMPEG_DIR_KEY = "ffmpeg.dir";

    /** Default for first launch. Existing workstations get their language from settings.json. */
    public static String installerLanguage() {
        return "en".equals(props().getProperty("installer.language")) ? "en" : "ru";
    }

    /** То же с путём к своему ffmpeg ({@code null} или пусто — не задавать). */
    public static void save(java.util.Map<String, Boolean> flags, String ffmpegDir) throws IOException {
        saveProfile(profile(), flags, ffmpegDir);
    }

    public static void saveProfile(WorkstationProfile profile, java.util.Map<String, Boolean> flags,
                                   String ffmpegDir) throws IOException {
        Properties p = new Properties();
        p.setProperty("profile", profile.id());
        p.setProperty("installer.language", installerLanguage());
        if (ffmpegDir != null && !ffmpegDir.isBlank()) {
            p.setProperty(FFMPEG_DIR_KEY, ffmpegDir.trim());
        }
        for (Info i : optional()) {
            p.setProperty(i.id(), String.valueOf(profile.offers(i.id()) && (profile.requires(i.id()) || flags.getOrDefault(i.id(), true))));
        }
        File target = new File(AppPaths.appDir(), "modules.properties");
        try {
            writeProps(p, target);
        } catch (IOException e) {
            target = new File(AppPaths.dataDir(), "modules.properties");
            writeProps(p, target);
        }
        // каталог данных читается позже папки приложения и перекрывает её — чтобы выбор в нём не терялся, пишем
        // туда же, если файл там уже был
        File data = new File(AppPaths.dataDir(), "modules.properties");
        if (data.isFile() && !data.equals(target)) {
            writeProps(p, data);
        }
        reload();
        fireChanged();
    }

    private static final java.util.List<Runnable> LISTENERS = new java.util.concurrent.CopyOnWriteArrayList<>();

    /** Подписка на смену набора модулей (после «Сохранить» в окне «Модули»): окно пересобирает меню и переключатель этапов,
     *  чтобы выключенный модуль пропадал сразу, а не после перезапуска. */
    public static void addChangeListener(Runnable r) {
        LISTENERS.add(r);
    }

    private static void fireChanged() {
        for (Runnable r : LISTENERS) {
            r.run();
        }
    }

    private static void writeProps(Properties p, File f) throws IOException {
        File dir = f.getParentFile();
        if (dir != null && !dir.isDirectory() && !dir.mkdirs()) {
            throw new IOException(UiText.get("moduleLabels", "directory.missing", dir));
        }
        try (java.io.OutputStream out = new java.io.FileOutputStream(f)) {
            p.store(out, "Модули AVE_ToolBox (id=true|false); применяется после перезапуска");
        }
    }

    private static volatile Properties props;

    private Modules() {
    }

    /** Включён ли модуль (по умолчанию — да). */
    public static boolean isEnabled(String id) {
        Properties p = props();
        return profile().offers(id) && (profile().requires(id) || !"false".equalsIgnoreCase(p.getProperty(id, "true").trim()));
    }

    /** Тесты и «Модули…»: перечитать файл при следующем обращении. */
    public static void reload() {
        props = null;
    }

    /** Тесты: задать значения напрямую, минуя файл. */
    static void setForTest(Properties p) {
        props = p;
    }

    private static Properties props() {
        Properties p = props;
        if (p == null) {
            p = new Properties();
            for (File f : new File[]{new File(AppPaths.appDir(), "modules.properties"),
                    new File(AppPaths.dataDir(), "modules.properties")}) {
                if (f.isFile()) {
                    try (InputStream in = new FileInputStream(f)) {
                        p.load(in);
                    } catch (IOException ignored) {
                        // нечитаемый файл — как будто его нет (включено всё)
                    }
                }
            }
            props = p;
        }
        return p;
    }
}
