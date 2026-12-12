package com.vjstb.ledscheme.ui;

import com.vjstb.ledscheme.i18n.UiText;
import com.vjstb.ledscheme.AppInfo;
import com.vjstb.ledscheme.service.AppModel;
import com.vjstb.ledscheme.service.Modules;
import com.vjstb.ledscheme.settings.SettingsManager;
import com.vjstb.ledscheme.theme.VisualTheme;
import java.util.HashMap;
import java.util.Map;
import javax.swing.ButtonGroup;
import javax.swing.JFrame;
import javax.swing.JMenu;
import javax.swing.JMenuBar;
import javax.swing.JMenuItem;
import javax.swing.JOptionPane;
import javax.swing.JPopupMenu;
import javax.swing.JRadioButtonMenuItem;

/** Верхнее меню: настройки, база данных, инструменты, персонализация, о программе. */
public class MainMenuBar extends JMenuBar {

    private HotkeysDialog hotkeysDialog;
    private final Map<String, JMenuItem> themeActions = new HashMap<>();

    public MainMenuBar(JFrame owner, AppModel model, SettingsManager settings, Runnable onShowShortcuts) {
        this(owner, model, settings, onShowShortcuts, StartupTheme.active());
    }

    MainMenuBar(JFrame owner, AppModel model, SettingsManager settings, Runnable onShowShortcuts, VisualTheme theme) {
        add(buildSettingsMenu(owner, model, settings));
        add(buildDatabaseMenu(owner, model, settings));
        add(buildToolsMenu(owner, model, settings));
        add(buildPersonalizationMenu(owner, settings, theme));
        add(buildAboutMenu(owner, model, settings, onShowShortcuts));
    }

    /** «Настройки» — только то, что настраивает само приложение: единое окно настроек, горячие клавиши, состав модулей.
     *  Внешний вид — в «Персонализации», справочные пункты, обновление и обратная связь — в «О программе». */
    private JMenu buildSettingsMenu(JFrame owner, AppModel model, SettingsManager settings) {
        JMenu menu = new JMenu(UiText.get("mainMenus", "settings"));

        JMenuItem all = new JMenuItem(UiText.get("mainMenus", "settings"));
        all.setToolTipText(UiText.get("mainMenus", "settings.tip"));
        all.addActionListener(e -> SettingsDialog.open(owner, settings, null));
        menu.add(all);
        themeActions.put("settings", all);
        menu.add(new InterfaceLanguageMenu(owner, settings));

        JMenuItem hotkeys = new JMenuItem(UiText.get("mainMenus", "hotkeys"));
        hotkeys.setToolTipText(UiText.get("mainMenus", "hotkeys.tip"));
        hotkeys.addActionListener(e -> {
            if (hotkeysDialog == null) {
                hotkeysDialog = new HotkeysDialog(owner, settings);
            }
            hotkeysDialog.setVisible(true);
            hotkeysDialog.toFront();
        });
        menu.add(hotkeys);
        themeActions.put("hotkeys", hotkeys);

        JMenuItem modulesItem = new JMenuItem(UiText.get("mainMenus", "modules"));
        modulesItem.setToolTipText(UiText.get("mainMenus", "modules.tip"));
        modulesItem.addActionListener(e -> new ModulesDialog(owner).setVisible(true));
        menu.add(modulesItem);

        if (com.vjstb.ledscheme.service.Modules.isEnabled(com.vjstb.ledscheme.service.Modules.EXTERNAL_API)) {
            JMenuItem apiItem = new JMenuItem(UiText.get("mainMenus", "api"));
            apiItem.setToolTipText(UiText.get("mainMenus", "api.tip"));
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
        JMenu menu = new JMenu(UiText.get("mainMenus", "database"));

        JMenuItem librarySync = new JMenuItem(UiText.get("mainMenus", "sync"));
        librarySync.setToolTipText(UiText.get("mainMenus", "sync.tip"));
        librarySync.addActionListener(e -> LibrarySyncDialog.show(owner, model, settings));
        menu.add(librarySync);

        JMenuItem moderation = new JMenuItem(UiText.get("mainMenus", "moderation"));
        moderation.setToolTipText(UiText.get("mainMenus", "moderation.tip"));
        moderation.addActionListener(e -> ModerationDialog.show(owner, settings));
        menu.add(moderation);

        JMenuItem cloudProjects = new JMenuItem(UiText.get("mainMenus", "cloud"));
        cloudProjects.setToolTipText(UiText.get("mainMenus", "cloud.tip"));
        cloudProjects.addActionListener(e -> CloudProjectsDialog.show(owner, model, settings));
        menu.add(cloudProjects);

        JMenuItem cabinetConfig = new JMenuItem(UiText.get("mainMenus", "receiverConfig"));
        cabinetConfig.setToolTipText(UiText.get("mainMenus", "receiverConfig.tip"));
        cabinetConfig.addActionListener(e -> CabinetConfigPickerDialog.show(owner, model, settings));
        if (Modules.isEnabled(Modules.RECEIVERS)) menu.add(cabinetConfig);

        menu.addSeparator();
        JMenuItem account = new JMenuItem(UiText.get("mainMenus", "account"));
        account.setToolTipText(UiText.get("mainMenus", "account.tip"));
        account.addActionListener(e -> AccountDialog.show(owner, settings,
                () -> com.vjstb.ledscheme.sync.LibrarySync.runInBackground(model, settings, null)));
        menu.add(account);

        return menu;
    }

    private JMenu buildToolsMenu(JFrame owner, AppModel model, SettingsManager settings) {
        JMenu menu = new JMenu(UiText.get("mainMenus", "tools"));

        // The free structure editor/library are excluded from the AVE 3.1 working UI.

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
        JMenuItem novaLctControllerExport = new JMenuItem(UiText.get("mainMenus", "nova"));
        novaLctControllerExport.addActionListener(e ->
                com.vjstb.ledscheme.ui.NovaLctControllerExportDialog.showExportFlow(owner, model, settings));
        if (Modules.supportsNovaLct()) menu.add(novaLctControllerExport);

        JMenuItem videoTiming = new JMenuItem(UiText.get("mainMenus", "timing"));
        videoTiming.setToolTipText(UiText.get("mainMenus", "timing.tip"));
        videoTiming.addActionListener(e -> new VideoTimingCalculatorDialog(owner).setVisible(true));
        menu.add(videoTiming);
        themeActions.put("vtiming", videoTiming);

        JMenuItem vehicleCalc = new JMenuItem(UiText.get("mainMenus", "transport"));
        vehicleCalc.setToolTipText(UiText.get("mainMenus", "transport.tip"));
        vehicleCalc.addActionListener(e -> new VehicleCalculatorDialog(owner, model, settings).setVisible(true));
        if (com.vjstb.ledscheme.service.Modules.isEnabled(com.vjstb.ledscheme.service.Modules.VEHICLE)) {
            menu.add(vehicleCalc);
            themeActions.put("vehicle", vehicleCalc);
        }

        JMenuItem planner = new JMenuItem(UiText.get("mainMenus", "planner"));
        planner.setToolTipText(UiText.get("mainMenus", "planner.tip"));
        planner.addActionListener(e -> ControlRoomPlannerDialog.showWindow(owner, model, settings));
        if (Modules.isEnabled(Modules.PLANNER)) {
            menu.add(planner);
            themeActions.put("planner", planner);
        }

        JMenuItem tz = new JMenuItem(UiText.get("mainMenus", "brief"));
        tz.setToolTipText(UiText.get("mainMenus", "brief.tip"));
        tz.addActionListener(e -> TzEditorDialog.showWindow(owner, model, settings));
        if (com.vjstb.ledscheme.service.Modules.isEnabled(com.vjstb.ledscheme.service.Modules.CONTENT_TZ)) {
            menu.add(tz);
            JMenuItem montage = new JMenuItem(UiText.get("mainMenus", "montage"));
            montage.addActionListener(e -> MontageEditorDialog.showWindow(owner, model, settings));
            menu.add(montage);
        }

        // Installed external packages contribute their own tools. A module flag
        // can hide a package, but cannot make an absent company addon appear.
        var addons = com.vjstb.ledscheme.addon.AddonManager.forModel(model);
        for (var addon : addons.uiInstalled()) {
            if (!com.vjstb.ledscheme.service.Modules.isEnabled(addon.id())) continue;
            JMenuItem addonItem = new JMenuItem(addon.title());
            addonItem.putClientProperty(ThemeControls.ID, "addon." + addon.id());
            addonItem.addActionListener(e -> {
                try { if (addons.isActive(addon.id())) addon.instance().open(owner); }
                catch (RuntimeException | LinkageError failure) {
                    JOptionPane.showMessageDialog(owner, failure.getMessage(),
                            UiText.get("mainMenus", "addonOpenFailed"), JOptionPane.ERROR_MESSAGE);
                }
            });
            menu.add(addonItem);
        }
        if (!addons.problems().isEmpty()) {
            JMenuItem addonProblems = new JMenuItem(UiText.get("mainMenus", "addonErrors"));
            addonProblems.addActionListener(e -> JOptionPane.showMessageDialog(owner,
                    String.join("\n", addons.problems()), UiText.get("mainMenus", "addons"), JOptionPane.WARNING_MESSAGE));
            menu.add(addonProblems);
        }

        menu.addSeparator();
        JMenuItem localArchive = new JMenuItem(UiText.get("mainMenus", "archive"));
        localArchive.setToolTipText(UiText.get("mainMenus", "archive.tip"));
        localArchive.addActionListener(e -> LocalArchiveDialog.show(owner, model, settings));
        menu.add(localArchive);

        // Обычно запускается один раз автоматически при старте (App.main), если
        // ещё осталось что переносить — пункт меню тут ТОЛЬКО на случай, если
        // пользователь нажал "Не сейчас" и хочет вернуться к переносу вручную,
        // не перезапуская приложение (см. class-javadoc ControllerLibraryMigrationDialog).
        JMenuItem controllerMigration = new JMenuItem(UiText.get("mainMenus", "migrate"));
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
    private JMenu buildPersonalizationMenu(JFrame owner, SettingsManager settings, VisualTheme theme) {
        JMenu menu = new JMenu(UiText.get("mainMenus", "personalize"));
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
        JRadioButtonMenuItem dark = new JRadioButtonMenuItem(UiText.get("mainMenus", "dark"), currentlyDark);
        JRadioButtonMenuItem light = new JRadioButtonMenuItem(UiText.get("mainMenus", "light"), !currentlyDark);
        dark.addActionListener(e -> applyTheme(true, settings, owner));
        light.addActionListener(e -> applyTheme(false, settings, owner));
        group.add(dark);
        group.add(light);
        menu.add(dark);
        menu.add(light);

        menu.addSeparator();
        JMenuItem look = new JMenuItem(UiText.get("mainMenus", "appearance"));
        look.setToolTipText(UiText.get("mainMenus", "appearance.tip"));
        look.addActionListener(e -> SettingsDialog.open(owner, settings, SettingsDialog.LOOK));
        menu.add(look);
        JMenuItem themeLibrary = new JMenuItem(UiText.get("themeLibrary","browser"));
        themeLibrary.addActionListener(e -> new ThemeBrowser(owner,settings,id -> {}).setVisible(true));
        menu.add(themeLibrary);
        if (com.vjstb.ledscheme.service.Modules.isEnabled(com.vjstb.ledscheme.service.Modules.THEME_DESIGNER)) {
            JMenuItem browserDesigner = new JMenuItem(UiText.get("netStudio", "menu"));
            browserDesigner.setToolTipText(UiText.get("netStudio", "menu.tip"));
            browserDesigner.addActionListener(e -> BrowserDesigner.open(owner));
            menu.add(browserDesigner);
        }

        if (theme != null && !theme.windows().isEmpty()) {
            menu.add(ThemeWindowDialog.createMenu(owner, theme.windows()));
        }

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
        UiKit.promptRestartRequired(owner, UiText.get("mainMenus", "themeRestart"));
    }

    /** «О программе» (бывшая «Справка», в неё переехали пункты из «Настроек»): как пользоваться, обратная связь, обновление
     *  и сведения о версии. */
    private JMenu buildAboutMenu(JFrame owner, AppModel model, SettingsManager settings, Runnable onShowShortcuts) {
        JMenu menu = new JMenu(UiText.get("mainMenus", "about"));

        JMenuItem guide = new JMenuItem(UiText.get("mainMenus", "guide"));
        guide.addActionListener(e -> new GuideDialog(owner, model).setVisible(true));
        menu.add(guide);
        themeActions.put("guide", guide);

        JMenuItem academy = new JMenuItem(UiText.get("helpUi", "academy.title"));
        academy.addActionListener(e -> AcademyLinks.open(owner, null, false));
        menu.add(academy);
        themeActions.put("academy", academy);

        JMenuItem scenarios = new JMenuItem(UiText.get("mainMenus", "examples"));
        scenarios.addActionListener(e ->
                ScenarioListDialog.show(owner, model.getWorkspace().getLibrary().getInteractiveScenarios()));
        menu.add(scenarios);

        JMenuItem onboarding = new JMenuItem(UiText.get("mainMenus", "welcome"));
        onboarding.addActionListener(e -> new OnboardingDialog(owner, model, settings).setVisible(true));
        menu.add(onboarding);

        JMenuItem shortcuts = new JMenuItem(UiText.get("mainMenus", "shortcutList"));
        shortcuts.addActionListener(e -> onShowShortcuts.run());
        menu.add(shortcuts);

        menu.addSeparator();
        JMenuItem reportBug = new JMenuItem(UiText.get("mainMenus", "bug"));
        reportBug.addActionListener(e -> UiKit.openUrl(owner, AppInfo.NEW_ISSUE_URL));
        menu.add(reportBug);

        JMenuItem supportChat = new JMenuItem(UiText.get("mainMenus", "support"));
        supportChat.addActionListener(e -> UiKit.openUrl(owner, AppInfo.SUPPORT_CHAT_URL));
        menu.add(supportChat);

        menu.addSeparator();
        JMenuItem update = new JMenuItem(UiText.get("mainMenus", "update"));
        update.addActionListener(e -> com.vjstb.ledscheme.ui.UpdateDialog.show(owner, settings));
        menu.add(update);

        JMenuItem about = new JMenuItem(UiText.get("mainMenus", "versionInfo"));
        about.addActionListener(e -> JOptionPane.showMessageDialog(owner,
                UiText.get("mainMenus", com.vjstb.ledscheme.ProductIdentity.isManager() ? "version.manager.body" : "version.body",
                        AppInfo.VERSION, AppInfo.AUTHOR, com.vjstb.ledscheme.ProductIdentity.name()),
                UiText.get("mainMenus", "about"), JOptionPane.INFORMATION_MESSAGE));
        menu.add(about);
        themeActions.put("about", about);
        JMenuItem version = new JMenuItem(UiText.get("mainMenus", "version.label", AppInfo.VERSION));
        version.setEnabled(false);
        menu.add(version);
        return menu;
    }

    /** Module changes queue a menu rebuild on the EDT. Check the current flag even before that rebuild runs. */
    JMenuItem availableThemeAction(String id) {
        if ("planner".equals(id) && !Modules.isEnabled(Modules.PLANNER)) return null;
        JMenuItem item = themeActions.get(id);
        if (item != null && item.isEnabled() && item.isVisible() && item.getParent() instanceof JPopupMenu popup
                && popup.getInvoker() instanceof JMenu menu && menu.getParent() == this
                && menu.isEnabled() && menu.isVisible() && isEnabled() && isVisible()) {
            return item;
        }
        return null;
    }
}
