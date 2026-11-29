package com.vjstb.ledscheme;

import com.formdev.flatlaf.FlatLaf;
import com.vjstb.ledscheme.i18n.UiText;
import com.vjstb.ledscheme.startup.StartupProgress;
import com.vjstb.ledscheme.ui.ShellTheme;
import com.vjstb.ledscheme.ui.StartupSplash;
import com.vjstb.ledscheme.ui.StartupTheme;
import com.vjstb.ledscheme.ui.UiShellKind;
import com.vjstb.ledscheme.service.AppModel;
import com.vjstb.ledscheme.settings.SettingsManager;
import com.vjstb.ledscheme.settings.SettingsStore;
import com.vjstb.ledscheme.settings.UserProfile;
import com.vjstb.ledscheme.store.WorkspaceStore;
import com.vjstb.ledscheme.sync.ClientBackupSync;
import com.vjstb.ledscheme.sync.LibrarySync;
import com.vjstb.ledscheme.sync.LibrarySyncClient;
import com.vjstb.ledscheme.ui.ControllerLibraryMigrationDialog;
import com.vjstb.ledscheme.ui.LafStyle;
import com.vjstb.ledscheme.ui.MainFrame;
import com.vjstb.ledscheme.ui.OnboardingDialog;
import com.vjstb.ledscheme.ui.Palette;
import com.vjstb.ledscheme.ui.UpdateNoticeDialog;
import com.vjstb.ledscheme.update.UpdateManager;
import com.vjstb.ledscheme.update.VersionManifest;
import java.util.List;
import javax.swing.JOptionPane;
import javax.swing.SwingUtilities;
import javax.swing.SwingWorker;
import javax.swing.UIManager;

/** Точка входа настольного приложения. */
public class App {

    public static void main(String[] args) {
        boolean studio = com.vjstb.ledscheme.ui.ThemeStudioSession.initialize(args);
        if (com.vjstb.ledscheme.api.ApiHeadless.handles(args)) {
            com.vjstb.ledscheme.api.ApiHeadless.main(args);
            return;
        }
        // Лог запуска (запрос 2026-09-30, пункт 7 — «программа не открывается на
        // диске D:»): под javaw/jpackage-лаунчером консоли нет, и причина отказа
        // запуска раньше нигде не оставалась. Обработчик необработанных исключений
        // ставится ДО invokeLater — он ловит и сбои на EDT, и в фоновых потоках.
        StartupLog startupLog = StartupLog.forDefaultLocation();
        startupLog.installUncaughtHandler();
        startupLog.writeEnvironment();
        SwingUtilities.invokeLater(() -> {
            StartupSplash splash = null;
            try {
                SettingsManager settings = new SettingsManager(new SettingsStore());
                UiText.initialize(settings.getSettings().getInterfaceLanguage());
                java.util.Locale.setDefault(java.util.Locale.Category.DISPLAY, UiText.locale());
                javax.swing.JComponent.setDefaultLocale(UiText.locale());
                UIManager.getDefaults().setDefaultLocale(UiText.locale());
                if (!studio) {
                    StartupProgress.start(new java.io.File(AppPaths.dataDir(), "startup-calibration.json").toPath());
                    StartupProgress.enter("settings", UiText.get("splash", "readingSettings"));
                    try {
                        splash = new StartupSplash();
                    } catch (RuntimeException unavailable) {
                        startupLog.writeThrowable("Не удалось показать заставку", unavailable);
                    }
                }
                startUi(startupLog, splash, settings);
            } catch (Throwable ex) {
                if (splash != null) splash.close();
                // Throwable, а не RuntimeException: сбой загрузки нативной
                // библиотеки/класса (UnsatisfiedLinkError, NoClassDefFoundError) — это
                // Error, а именно такие ошибки типичны для «не запускается на другой
                // машине/диске». Путь к логу — в тексте диалога, чтобы пользователь
                // мог сразу прислать файл.
                startupLog.writeThrowable("Не удалось запустить приложение", ex);
                if (studio) { ex.printStackTrace(); System.exit(1); }
                JOptionPane.showMessageDialog(null,
                        UiText.get("application", "startup.failure", ex.toString(), startupLog.file()),
                        UiText.get("application", "error"), JOptionPane.ERROR_MESSAGE);
                ex.printStackTrace();

            }
        });
    }

    private static void startUi(StartupLog startupLog, StartupSplash splash, SettingsManager settings) {
        // Настройки читаются ДО выбора L&F — стиль оформления (Тёмная/Светлая/
        // Darcula/IntelliJ, см. ui.LafStyle) и шрифт персистентны по профилю,
        // больше не жёстко FlatDarkLaf при каждом запуске.
        UserProfile activeProfile = settings.activeProfile();
        StartupProgress.enter("theme", UiText.get("splash", "applyingTheme"));
        LafStyle style = LafStyle.byId(activeProfile.getLafStyle());
        if (activeProfile.getFontFamily() != null) {
            FlatLaf.setPreferredFontFamily(activeProfile.getFontFamily());
        }
        // Масштаб интерфейса (Персонализация → Стиль оформления) — свойство читается
        // FlatLaf'ом ОДИН РАЗ при установке L&F ниже, поэтому применяется только со
        // следующего запуска (см. PersonalizationDialog.buildStylePanel/UserProfile.uiScalePercent).
        if (activeProfile.getUiScalePercent() != 100) {
            System.setProperty("flatlaf.uiScale", activeProfile.getUiScalePercent() + "%");
        }
        // Облик со своей палитрой и шрифтами — только на тёмных стилях; Классический облик и светлые стили не меняются.
        try {
            if (com.vjstb.ledscheme.theme.ThemeLibrary.selectedId() == null)
                com.vjstb.ledscheme.theme.ThemeLibrary.select("builtin-" + UiShellKind.byId(activeProfile.getUiShell()).id());
        } catch (java.io.IOException ex) {
            startupLog.writeThrowable("Theme library", ex);
        }
        boolean manager = com.vjstb.ledscheme.service.Modules.profile()
                == com.vjstb.ledscheme.service.WorkstationProfile.MANAGER;
        UiShellKind shellKind = manager ? UiShellKind.WORKSPACES : StartupTheme.shell(activeProfile.getUiShell());
        boolean themed = shellKind != UiShellKind.CLASSIC && style.isDark();
        ShellTheme.prepare(themed ? shellKind : UiShellKind.CLASSIC, activeProfile.getFontFamily() != null);
        try {
            var laf = manager ? style.createLaf() : StartupTheme.base(style.createLaf());
            if (!manager && laf instanceof FlatLaf flatLaf) {
                StartupTheme.configure(flatLaf);
            }
            UIManager.setLookAndFeel(laf);
        } catch (Exception e) {
            // не критично — останется системная тема
        }
        Palette.applyTheme(style.isDark());
        var startupTheme = StartupTheme.active();
        if (startupTheme == null || startupTheme.net() == null) {
            var progress = StartupProgress.current();
            if (progress != null) progress.skip("bake");
        }
        StartupProgress.enter("workspace", UiText.get("application", "startup.projects"));
        WorkspaceStore store = new WorkspaceStore();
        AppModel model = new AppModel(store);
        Palette.applyProfile(settings.activeProfile());
        if (themed) {
            ShellTheme.applyPalette(shellKind, activeProfile.getAccentColor() != null);
        }
        if (!manager && StartupTheme.hasCustomColors()) {
            Palette.applyImportedColors(StartupTheme.active().colors());
        }
        com.vjstb.ledscheme.ui.ThemeControls.install();
        StartupProgress.enter("panels", UiText.get("application", "startup.modules"));
        MainFrame frame = new MainFrame(model, settings);
        if (System.getProperty("ave.studio.session") != null) {
            com.vjstb.ledscheme.ui.ThemeStudioSession.show(frame, model, settings);
            return;
        }
        com.vjstb.ledscheme.ui.ThemeStudioApiExtension.attach(frame, settings);
        StartupProgress.enter("show", UiText.get("splash", "openingWindow"));
        frame.setVisible(true);
        var progress = StartupProgress.current();
        if (progress != null) progress.finish();
        if (splash != null) splash.close();
        // Отметка «окно показано» — если в логе есть заголовок запуска, но нет этой
        // строки, значит старт оборвался до появления окна.
        startupLog.write("Главное окно показано");
        if (settings.isOnboardingDue(AppInfo.VERSION)) {
            new OnboardingDialog(frame, model, settings).setVisible(true);
        }
        // Одноразовый перенос устаревшей библиотеки контроллеров в пресеты
        // оборудования (2026-09-23) — см. class-javadoc ControllerLibraryMigrationDialog.
        // Показывается ТОЛЬКО когда реально есть что переносить — иначе (новый
        // workspace, или перенос уже сделан ранее) сразу проставляем флаг без
        // пустого диалога.
        if (!settings.isControllerLibraryMigrated()) {
            if (model.controllerLibraryMigrationPreview().isEmpty()) {
                settings.setControllerLibraryMigrated(true);
            } else if (new ControllerLibraryMigrationDialog(frame, model).showDialog()) {
                settings.setControllerLibraryMigrated(true);
            }
        }
        checkForUpdatesInBackground(frame, settings);
        syncLibraryInBackground(model, settings);
        try {
            var api = com.vjstb.ledscheme.api.ExternalApi.forGui(model);
            com.vjstb.ledscheme.ui.AgentVisuals.attach(api);
            if (api.lastError() != null) startupLog.write("Внешний API: " + api.lastError());
        } catch (RuntimeException ex) {
            startupLog.writeThrowable("Внешний API не запущен", ex);
        }
    }

    /** Проверка обновлений при запуске (см. class-javadoc update.VersionManifest) —
     *  фоново, не блокирует запуск/работу с уже открытым окном; сетевая ошибка
     *  (сервер недоступен и т.п.) тихо игнорируется — это необязательное
     *  уведомление, а не критичная для работы функция. Показывает
     *  {@link UpdateNoticeDialog}, только если есть версия НОВЕЕ текущей (см.
     *  {@link VersionManifest#isNewer}) и пользователь ещё не закрывал уведомление
     *  именно про неё (см. SettingsManager.getDismissedUpdateVersion). */
    private static void checkForUpdatesInBackground(MainFrame frame, SettingsManager settings) {
        new SwingWorker<List<VersionManifest.Entry>, Void>() {
            @Override
            protected List<VersionManifest.Entry> doInBackground() throws Exception {
                return VersionManifest.fetchAvailable(LibrarySyncClient.resolveBaseUrl(settings));
            }

            @Override
            protected void done() {
                try {
                    List<VersionManifest.Entry> available = get();
                    VersionManifest.Entry newest = null;
                    for (VersionManifest.Entry e : available) {
                        if (VersionManifest.isNewer(e.version(), UpdateManager.currentVersion())
                                && (newest == null || VersionManifest.isNewer(e.version(), newest.version()))) {
                            newest = e;
                        }
                    }
                    if (newest != null && !newest.version().equals(settings.getDismissedUpdateVersion())) {
                        UpdateNoticeDialog.show(frame, settings, newest);
                    }
                } catch (Exception ignored) {
                    // сервер недоступен/сеть — не мешаем работе приложения
                }
            }
        }.execute();
    }

    /** Автоматическая тихая синхронизация общей библиотеки при КАЖДОМ запуске
     *  (баг-репорт пользователя: "при запуске приложения как будто не происходит
     *  автоматической синхронизации с сервером, только по нажатии кнопки" — до
     *  сих пор это было ТАК И ЕСТЬ: дельта библиотеки тянулась ТОЛЬКО через
     *  ручное «Синхронизировать библиотеку…» в меню, см. {@link
     *  com.vjstb.ledscheme.ui.LibrarySyncDialog} — никакого автозапуска при старте
     *  не было вовсе, не баг конкретной логики, а отсутствующий вызов). Та же
     *  последовательность действий, что и у {@link LibrarySyncDialog#runSync}
     *  (fetchChanges(since) → applyLibrarySyncItems → бамп
     *  librarySyncGlobalSeq), но ФОНОВО и БЕЗ диалога — тот же принцип, что у
     *  {@link #checkForUpdatesInBackground} выше: недоступный сервер/сетевая
     *  ошибка тихо игнорируется, не мешает работе с уже открытым окном. Ручной
     *  пункт меню остаётся как есть — показывает прогресс/итог явно, на случай,
     *  когда пользователь хочет явное подтверждение, что синхронизация прошла
     *  (или явную ошибку, если сервер недоступен — этот тихий автозапуск такую
     *  обратную связь сознательно не даёт). */
    private static void syncLibraryInBackground(AppModel model, SettingsManager settings) {
        // сервер недоступен/сеть -- тихо; ручная синхронизация (меню) остаётся и покажет ошибку явно.
        // Что именно приходит (без входа / с командой пользователя) — см. sync.LibrarySync.
        LibrarySync.runInBackground(model, settings, () -> ClientBackupSync.runInBackground(model, settings));
    }
}
