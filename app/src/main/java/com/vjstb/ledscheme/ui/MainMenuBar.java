package com.vjstb.ledscheme.ui;

import com.vjstb.ledscheme.AppInfo;
import com.vjstb.ledscheme.service.AppModel;
import com.vjstb.ledscheme.settings.SettingsManager;
import javax.swing.ButtonGroup;
import javax.swing.JFrame;
import javax.swing.JMenu;
import javax.swing.JMenuBar;
import javax.swing.JMenuItem;
import javax.swing.JOptionPane;
import javax.swing.JRadioButtonMenuItem;

/** Верхнее меню: настройки, база данных, инструменты, персонализация, о программе. */
public class MainMenuBar extends JMenuBar {

    private HotkeysDialog hotkeysDialog;

    public MainMenuBar(JFrame owner, AppModel model, SettingsManager settings, Runnable onShowShortcuts) {
        add(buildSettingsMenu(owner, model, settings));
        add(buildDatabaseMenu(owner, model, settings));
        add(buildToolsMenu(owner, model, settings));
        add(buildPersonalizationMenu(owner, settings));
        add(buildAboutMenu(owner, model, settings, onShowShortcuts));
    }

    /** «Настройки» — только то, что настраивает само приложение: единое окно настроек, горячие клавиши, состав модулей.
     *  Внешний вид — в «Персонализации», справочные пункты, обновление и обратная связь — в «О программе». */
    private JMenu buildSettingsMenu(JFrame owner, AppModel model, SettingsManager settings) {
        JMenu menu = new JMenu("Настройки");

        JMenuItem all = new JMenuItem("Настройки");
        all.setToolTipText("Единое окно: разделы слева, поиск сверху");
        all.addActionListener(e -> SettingsDialog.open(owner, settings, null));
        menu.add(all);

        JMenuItem hotkeys = new JMenuItem("Горячие клавиши");
        hotkeys.setToolTipText("Назначить свои сочетания клавиш");
        hotkeys.addActionListener(e -> {
            if (hotkeysDialog == null) {
                hotkeysDialog = new HotkeysDialog(owner, settings);
            }
            hotkeysDialog.setVisible(true);
            hotkeysDialog.toFront();
        });
        menu.add(hotkeys);

        JMenuItem modulesItem = new JMenuItem("Модули");
        modulesItem.setToolTipText("Какие необязательные модули включены; докачка ffmpeg для «Контента превью»");
        modulesItem.addActionListener(e -> new ModulesDialog(owner).setVisible(true));
        menu.add(modulesItem);

        if (com.vjstb.ledscheme.service.Modules.isEnabled(com.vjstb.ledscheme.service.Modules.EXTERNAL_API)) {
            JMenuItem apiItem = new JMenuItem("Внешний API");
            apiItem.setToolTipText("ИИ-агенты, n8n и скрипты: включение, токены, журнал вызовов");
            apiItem.addActionListener(e -> ApiSettingsDialog.open(owner,
                    com.vjstb.ledscheme.api.ExternalApi.forGui(model)));
            menu.add(apiItem);
        }

        return menu;
    }

    /** Всё, что говорит с сервером/общей библиотекой (Postgres на dxv) — синк,
     *  модерация, облачные проекты, скачивание конфигов приёмных карт и вход в
     *  аккаунт (без него первые три недоступны/ограничены анонимным чтением) —
     *  собрано в одном месте вместо того, чтобы быть раскиданным по «Настройки»
     *  и «Инструменты» вперемешку с чисто локальными действиями. */
    private JMenu buildDatabaseMenu(JFrame owner, AppModel model, SettingsManager settings) {
        JMenu menu = new JMenu("База данных");

        JMenuItem librarySync = new JMenuItem("Синхронизировать библиотеку");
        librarySync.setToolTipText("Забрать обновления общей библиотеки с сервера — анонимно, только чтение"
                + " (первый шаг синхронизации клиент-сервер, без входа в аккаунт)");
        librarySync.addActionListener(e -> LibrarySyncDialog.show(owner, model, settings));
        menu.add(librarySync);

        JMenuItem moderation = new JMenuItem("Модерация предложений");
        moderation.setToolTipText("Список предложений в общую библиотеку, ожидающих решения — нужна роль"
                + " модератора/админа (Аккаунт…)");
        moderation.addActionListener(e -> ModerationDialog.show(owner, settings));
        menu.add(moderation);

        JMenuItem cloudProjects = new JMenuItem("Облачные проекты");
        cloudProjects.setToolTipText("Загрузить/скачать свои проекты целиком на сервер — нужен вход в аккаунт"
                + " (Аккаунт…), но подойдёт любая роль");
        cloudProjects.addActionListener(e -> CloudProjectsDialog.show(owner, model, settings));
        menu.add(cloudProjects);

        JMenuItem cabinetConfig = new JMenuItem("Скачать конфиг приёмной карты");
        cabinetConfig.setToolTipText("Файл настроек приёмной карты NovaLCT (.rcfgx) для типа кабинета —"
                + " по герцовке и требуемой яркости, из общей библиотеки на сервере");
        cabinetConfig.addActionListener(e -> CabinetConfigPickerDialog.show(owner, model, settings));
        menu.add(cabinetConfig);

        menu.addSeparator();
        JMenuItem account = new JMenuItem("Аккаунт");
        account.setToolTipText("Вход/регистрация — предложения в библиотеку, облачные проекты и записи библиотеки"
                + " вашей команды; без входа видны только записи без команды");
        account.addActionListener(e -> AccountDialog.show(owner, settings,
                () -> com.vjstb.ledscheme.sync.LibrarySync.runInBackground(model, settings, null)));
        menu.add(account);

        return menu;
    }

    private JMenu buildToolsMenu(JFrame owner, AppModel model, SettingsManager settings) {
        JMenu menu = new JMenu("Инструменты");

        // Импорт из NovaLCT (.scr) временно отключён из меню — формат разобран лишь
        // частично (см. NovaLctScrParser/NovaLctImportDialog), доработка в следующих
        // версиях. Классы намеренно оставлены нетронутыми для продолжения работы.

        // Единственный пункт экспорта в NovaLCT — контроллер-центричный
        // (NovaLctControllerExportDialog): старый, привязанный к одному экрану
        // (NovaLctExportDialog), убран из меню и удалён — этот пункт полностью его
        // покрывает (если контроллер трогает ровно один экран, идёт тем же прямым
        // путём NovaLctScrWriter.write, см. class-javadoc диалога), плюс умеет
        // несколько экранов сразу (LCTPresetMaster). И Standard, и Complex Screen
        // полностью подтверждены (побайтовое совпадение с
        // реальными файлами NovaLCT).
        JMenuItem novaLctControllerExport = new JMenuItem("Экспорт NovaLCT для контроллера");
        novaLctControllerExport.addActionListener(e ->
                com.vjstb.ledscheme.ui.NovaLctControllerExportDialog.showExportFlow(owner, model, settings));
        menu.add(novaLctControllerExport);

        JMenuItem videoTiming = new JMenuItem("Калькулятор видеотайминга");
        videoTiming.setToolTipText("Расчёт частоты пикселей (VESA CVT/CVT-RB/CVT-RBv2) и проверка, помещается ли"
                + " она в полосу DisplayPort/HDMI/SDI/Ethernet без сжатия — полезно при подборе медиасервера"
                + " и разъёма под нестандартное разрешение LED-стены");
        videoTiming.addActionListener(e -> new VideoTimingCalculatorDialog(owner).setVisible(true));
        menu.add(videoTiming);

        JMenuItem vehicleCalc = new JMenuItem("Калькулятор транспорта");
        vehicleCalc.setToolTipText("Подбор минимально достаточной машины для перевозки кофров проекта"
                + " (кабинетов, коммутации, прочего оборудования) с учётом штабелирования и габаритов кузова");
        vehicleCalc.addActionListener(e -> new VehicleCalculatorDialog(owner, model, settings).setVisible(true));
        if (com.vjstb.ledscheme.service.Modules.isEnabled(com.vjstb.ledscheme.service.Modules.VEHICLE)) {
            menu.add(vehicleCalc);
        }

        JMenuItem planner = new JMenuItem("Планер пультовой");
        planner.setToolTipText("Планирование пультовой на FOH: башни из кофров и стопки без кофра, станки, мебель,"
                + " мониторы, трассы кабеля; у каждой сцены свой список раскладок (этап 1: каркас, редактор — далее)");
        planner.addActionListener(e -> ControlRoomPlannerDialog.showWindow(owner, model, settings));
        if (com.vjstb.ledscheme.service.Modules.isEnabled(com.vjstb.ledscheme.service.Modules.PLANNER)) {
            menu.add(planner);
        }

        JMenuItem tz = new JMenuItem("ТЗ на контент");
        tz.setToolTipText("Конструктор технического задания для контентщиков: блоки, таблицы поверхностей, маски и"
                + " требования к файлам; шаблоны сохраняются, выход — документ Word");
        tz.addActionListener(e -> TzEditorDialog.showWindow(owner, model, settings));
        if (com.vjstb.ledscheme.service.Modules.isEnabled(com.vjstb.ledscheme.service.Modules.CONTENT_TZ)) {
            menu.add(tz);
        }

        // Installed external packages contribute their own tools. A module flag
        // can hide a package, but cannot make an absent company addon appear.
        var addons = com.vjstb.ledscheme.addon.AddonManager.forModel(model);
        for (var addon : addons.installed()) {
            if (!com.vjstb.ledscheme.service.Modules.isEnabled(addon.id())) continue;
            JMenuItem addonItem = new JMenuItem(addon.title());
            addonItem.addActionListener(e -> {
                try { addon.instance().open(owner); }
                catch (RuntimeException | LinkageError failure) {
                    JOptionPane.showMessageDialog(owner, failure.getMessage(),
                            "Не удалось открыть надстройку", JOptionPane.ERROR_MESSAGE);
                }
            });
            menu.add(addonItem);
        }
        if (!addons.problems().isEmpty()) {
            JMenuItem addonProblems = new JMenuItem("Ошибки загрузки надстроек…");
            addonProblems.addActionListener(e -> JOptionPane.showMessageDialog(owner,
                    String.join("\n", addons.problems()), "Надстройки", JOptionPane.WARNING_MESSAGE));
            menu.add(addonProblems);
        }

        menu.addSeparator();
        JMenuItem localArchive = new JMenuItem("Архив проектов");
        localArchive.setToolTipText("Убрать проект с рабочего стола в отдельную папку на диске (контроль версий"
                + " и автосохранение там не ведутся) и вернуть его обратно для правок — папка архива"
                + " выбирается в этом же окне");
        localArchive.addActionListener(e -> LocalArchiveDialog.show(owner, model, settings));
        menu.add(localArchive);

        // Обычно запускается один раз автоматически при старте (App.main), если
        // ещё осталось что переносить — пункт меню тут ТОЛЬКО на случай, если
        // пользователь нажал "Не сейчас" и хочет вернуться к переносу вручную,
        // не перезапуская приложение (см. class-javadoc ControllerLibraryMigrationDialog).
        JMenuItem controllerMigration = new JMenuItem("Перенос библиотеки контроллеров");
        controllerMigration.addActionListener(e -> {
            if (new com.vjstb.ledscheme.ui.ControllerLibraryMigrationDialog(owner, model).showDialog()) {
                settings.setControllerLibraryMigrated(true);
            }
        });
        menu.add(controllerMigration);

        return menu;
    }

    /** «Персонализация» — только внешний вид: тема и раздел «Внешний вид» единого окна настроек (стиль, шрифт,
     *  цвета, профили). Поведенческие настройки и горячие клавиши — в меню «Настройки». */
    private JMenu buildPersonalizationMenu(JFrame owner, SettingsManager settings) {
        JMenu menu = new JMenu("Персонализация");
        ButtonGroup group = new ButtonGroup();

        // Отражает LafStyle (см. PersonalizationDialog#buildStylePanel — 4-вариантный
        // выбор стиля), а НЕ отдельный UserProfile#isDarkTheme — тот нигде не
        // читается при старте (App.main смотрит только на getLafStyle()), поэтому
        // раньше живое переключение здесь визуально работало В ЭТОЙ сессии, но
        // откатывалось при следующем запуске приложения (баг, обнаруженный при
        // фиксе "залипающих задников" — до этого никем не замечен, т.к. простое
        // переключение обычно совпадало с уже активным lafStyle). Простое
        // "Тёмная"/"Светлая" здесь — ярлык на FLAT_DARK/FLAT_LIGHT, за Darcula/
        // IntelliJ — в «Персонализация → Цвета и профили…».
        boolean currentlyDark = LafStyle.byId(settings.activeProfile().getLafStyle()).isDark();
        JRadioButtonMenuItem dark = new JRadioButtonMenuItem("Тёмная тема", currentlyDark);
        JRadioButtonMenuItem light = new JRadioButtonMenuItem("Светлая тема", !currentlyDark);
        dark.addActionListener(e -> applyTheme(true, settings, owner));
        light.addActionListener(e -> applyTheme(false, settings, owner));
        group.add(dark);
        group.add(light);
        menu.add(dark);
        menu.add(light);

        menu.addSeparator();
        JMenuItem look = new JMenuItem("Цвета, шрифт и профили");
        look.setToolTipText("Стиль оформления, шрифт, масштаб, цвета фаз и связей, оформление схемы, профили");
        look.addActionListener(e -> SettingsDialog.open(owner, settings, SettingsDialog.LOOK));
        menu.add(look);

        return menu;
    }

    /** Смена темы — ТОЛЬКО сохраняет выбор ({@link LafStyle}, App применит его при
     *  следующем запуске) и предупреждает о необходимости перезапуска (см.
     *  {@link UiKit#promptRestartRequired}), с кнопкой сделать это сразу.
     *
     * <p>Баг-репорт: "при переключении темы некоторые задники (в расключениях, в
     * масках) залипают" — раньше тема переключалась ЖИВЬЁМ: L&F-скин + {@link
     * Palette#applyTheme} + {@code updateComponentTreeUI} на все открытые окна.
     * Это работало для обычных Swing-компонентов (кнопки/меню/подписи), но НЕ для
     * холстов с собственной отрисовкой (CanvasPanel — расключение,
     * CanvasEditorPanel — генерация масок, SchemaCanvasPanel, SceneCanvasPanel,
     * VehicleLoadCanvasPanel, NetworkCanvasPanel, ShapeEditorPanel,
     * LctPresetMasterDialog) — все они делают {@code setBackground(Palette.BG)}
     * ОДИН РАЗ в конструкторе, захватывая ТЕКУЩИЙ на тот момент объект {@code
     * Color}; {@code Palette.applyTheme} затем присваивает {@code Palette.BG}
     * НОВЫЙ объект, но уже установленный {@code background} компонента на это
     * никак не реагирует (и {@code updateComponentTreeUI} его не трогает — не
     * трогает то, что приложение само явно задало через setBackground) — фон
     * остаётся цветом СТАРОЙ темы навсегда, до следующего создания панели. Чинить
     * КАЖДУЮ такую панель отдельно (перечитывать Palette на каждой перерисовке)
     * избыточно рискованно ради живого переключения — вместо этого тема просто
     * применяется целиком при СЛЕДУЮЩЕМ запуске (App.main вызывает
     * Palette.applyTheme ДО создания хоть одной панели — конструкторы сразу
     * захватывают правильный цвет, инвариант "залипания" в принципе невозможен). */
    private void applyTheme(boolean dark, SettingsManager settings, JFrame owner) {
        LafStyle target = dark ? LafStyle.FLAT_DARK : LafStyle.FLAT_LIGHT;
        if (target.getId().equals(settings.activeProfile().getLafStyle())) {
            return;
        }
        settings.setLafStyle(target.getId());
        UiKit.promptRestartRequired(owner, "Тема будет применена при следующем запуске — при живом"
                + " переключении некоторые элементы с собственной отрисовкой (расключение, общая схема,"
                + " генерация масок) остаются цветов старой темы.");
    }

    /** «О программе» (бывшая «Справка», в неё переехали пункты из «Настроек»): как пользоваться, обратная связь, обновление
     *  и сведения о версии. */
    private JMenu buildAboutMenu(JFrame owner, AppModel model, SettingsManager settings, Runnable onShowShortcuts) {
        JMenu menu = new JMenu("О программе");

        JMenuItem guide = new JMenuItem("Руководство");
        guide.addActionListener(e -> new GuideDialog(owner, model).setVisible(true));
        menu.add(guide);

        JMenuItem scenarios = new JMenuItem("Интерактивные примеры");
        scenarios.addActionListener(e ->
                ScenarioListDialog.show(owner, model.getWorkspace().getLibrary().getInteractiveScenarios()));
        menu.add(scenarios);

        JMenuItem onboarding = new JMenuItem("Показать приветствие снова");
        onboarding.addActionListener(e -> new OnboardingDialog(owner, model, settings).setVisible(true));
        menu.add(onboarding);

        JMenuItem shortcuts = new JMenuItem("Список горячих клавиш");
        shortcuts.addActionListener(e -> onShowShortcuts.run());
        menu.add(shortcuts);

        menu.addSeparator();
        JMenuItem reportBug = new JMenuItem("Сообщить о баге");
        reportBug.addActionListener(e -> UiKit.openUrl(owner, AppInfo.NEW_ISSUE_URL));
        menu.add(reportBug);

        JMenuItem supportChat = new JMenuItem("Чат поддержки (Telegram)");
        supportChat.addActionListener(e -> UiKit.openUrl(owner, AppInfo.SUPPORT_CHAT_URL));
        menu.add(supportChat);

        menu.addSeparator();
        JMenuItem update = new JMenuItem("Обновить версию");
        update.addActionListener(e -> com.vjstb.ledscheme.ui.UpdateDialog.show(owner, settings));
        menu.add(update);

        JMenuItem about = new JMenuItem("Сведения о версии");
        about.addActionListener(e -> JOptionPane.showMessageDialog(owner,
                "AVE_ToolBox\nv" + AppInfo.VERSION + "\nАвтор: " + AppInfo.AUTHOR
                        + "\n\nПроектирование схем коммутации LED-экранов и видеосопровождения.",
                "О программе", JOptionPane.INFORMATION_MESSAGE));
        menu.add(about);
        JMenuItem version = new JMenuItem("Версия:" + AppInfo.VERSION);
        version.setEnabled(false);
        menu.add(version);
        return menu;
    }
}
