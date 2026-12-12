package com.vjstb.ledscheme.ui;

import com.vjstb.ledscheme.i18n.UiText;
import com.vjstb.ledscheme.AppInfo;
import com.vjstb.ledscheme.service.AppModel;
import com.vjstb.ledscheme.service.Modules;
import com.vjstb.ledscheme.settings.SettingsManager;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import javax.swing.JFrame;

/**
 * Реестр общих команд приложения (ветка {@code avetb_visuals}, {@code docs/avetb-visuals/REFACTOR_PLAN.md}): из него строятся
 * палитра Ctrl+K ({@link CommandPalette}) и быстрая панель ({@link QuickPanel}). Команда — окно или действие, которое не
 * зависит от открытого этапа: настройки, справка, обмен с сервером, калькуляторы, переход на этап.
 *
 * <p>Команды самих этапов (автораспределение питания, построение цепочек, генерация масок) сюда не входят намеренно: они
 * доступны только на своём этапе, чтобы их нельзя было запустить не там. Команда необязательного модуля исчезает вместе с
 * модулем ({@link Command#module}). Меню {@link MainMenuBar} пока собирает те же пункты своим кодом: перевод меню на реестр —
 * отдельный шаг плана.</p>
 */
public final class AppCommands {

    /** Одна команда; {@code id} хранится в профиле (быстрая панель), поэтому не переименовывается. */
    public record Command(String id, String title, String group, String module, Runnable run) {
        boolean available() {
            return (!id.equals("novalct") || Modules.supportsNovaLct()) && (module == null || Modules.isEnabled(module));
        }
    }

    private AppCommands() {
    }

    public static List<Command> build(JFrame owner, AppModel model, SettingsManager settings, Consumer<String> goStage,
                                      List<String> stageIds) {
        List<Command> c = new ArrayList<>();
        c.add(new Command("undo", UiText.get("mainMenus", "undo"), UiText.get("mainMenus", "edit"), null, model::undo));
        c.add(new Command("redo", UiText.get("diagramNotes", "redo"), UiText.get("mainMenus", "edit"), null, model::redo));
        c.add(new Command("settings", UiText.get("mainMenus", "settings"), UiText.get("mainMenus", "settings"), null, () -> SettingsDialog.open(owner, settings, null)));
        c.add(new Command("hotkeys", UiText.get("mainMenus", "hotkeys"), UiText.get("mainMenus", "settings"), null, () -> new HotkeysDialog(owner, settings).setVisible(true)));
        c.add(new Command("modules", UiText.get("mainMenus", "modules"), UiText.get("mainMenus", "settings"), null, () -> new ModulesDialog(owner).setVisible(true)));
        c.add(new Command("look", UiText.get("mainMenus", "appearance"), UiText.get("mainMenus", "personalize"), null,
                () -> SettingsDialog.open(owner, settings, SettingsDialog.LOOK)));

        c.add(new Command("sync", UiText.get("mainMenus", "sync"), UiText.get("mainMenus", "database"), null,
                () -> LibrarySyncDialog.show(owner, model, settings)));
        c.add(new Command("archive", UiText.get("mainMenus", "archive"), UiText.get("mainMenus", "database"), null,
                () -> LocalArchiveDialog.show(owner, model, settings)));
        c.add(new Command("cloud", UiText.get("mainMenus", "cloud"), UiText.get("mainMenus", "database"), null,
                () -> CloudProjectsDialog.show(owner, model, settings)));
        c.add(new Command("moderation", UiText.get("mainMenus", "moderation"), UiText.get("mainMenus", "database"), null,
                () -> ModerationDialog.show(owner, settings)));
        c.add(new Command("account", UiText.get("mainMenus", "account"), UiText.get("mainMenus", "database"), null, () -> AccountDialog.show(owner, settings,
                () -> com.vjstb.ledscheme.sync.LibrarySync.runInBackground(model, settings, null))));
        c.add(new Command("cabcfg", UiText.get("mainMenus", "receiverConfig"), UiText.get("mainMenus", "database"), Modules.RECEIVERS,
                () -> CabinetConfigPickerDialog.show(owner, model, settings)));

        c.add(new Command("novalct", UiText.get("mainMenus", "nova"), UiText.get("mainMenus", "tools"), null,
                () -> NovaLctControllerExportDialog.showExportFlow(owner, model, settings)));
        c.add(new Command("vtiming", UiText.get("mainMenus", "timing"), UiText.get("mainMenus", "tools"), null,
                () -> new VideoTimingCalculatorDialog(owner).setVisible(true)));
        c.add(new Command("vehicle", UiText.get("mainMenus", "transport"), UiText.get("mainMenus", "tools"), Modules.VEHICLE,
                () -> new VehicleCalculatorDialog(owner, model, settings).setVisible(true)));
        c.add(new Command("planner", UiText.get("mainMenus", "planner"), UiText.get("mainMenus", "tools"), Modules.PLANNER,
                () -> ControlRoomPlannerDialog.showWindow(owner, model, settings)));
        c.add(new Command("brief", UiText.get("mainMenus", "brief"), UiText.get("mainMenus", "tools"), Modules.CONTENT_TZ,
                () -> TzEditorDialog.showWindow(owner, model, settings)));
        c.add(new Command("montage", UiText.get("mainMenus", "montage"), UiText.get("mainMenus", "tools"), Modules.CONTENT_TZ,
                () -> MontageEditorDialog.showWindow(owner, model, settings)));
        var addonManager = com.vjstb.ledscheme.addon.AddonManager.forModel(model);
        for (var addon : addonManager.uiInstalled()) {
            c.add(new Command("addon." + addon.id(), addon.title(), UiText.get("mainMenus", "tools"), addon.id(), () -> {
                try { if (addonManager.isActive(addon.id())) addon.instance().open(owner); }
                catch (RuntimeException | LinkageError failure) {
                    javax.swing.JOptionPane.showMessageDialog(owner, failure.getMessage(),
                            UiText.get("mainMenus", "addonOpenFailed"), javax.swing.JOptionPane.ERROR_MESSAGE);
                }
            }));
        }

        c.add(new Command("academy", UiText.get("helpUi", "academy.title"), UiText.get("mainMenus", "about"), null, () -> AcademyLinks.open(owner, null, false)));
        c.add(new Command("guide", UiText.get("mainMenus", "guide"), UiText.get("mainMenus", "about"), null, () -> new GuideDialog(owner, model).setVisible(true)));
        c.add(new Command("welcome", UiText.get("mainMenus", "welcome"), UiText.get("mainMenus", "about"), null,
                () -> new OnboardingDialog(owner, model, settings).setVisible(true)));
        c.add(new Command("bug", UiText.get("mainMenus", "bug"), UiText.get("mainMenus", "about"), null, () -> UiKit.openUrl(owner, AppInfo.NEW_ISSUE_URL)));
        c.add(new Command("chat", UiText.get("mainMenus", "support"), UiText.get("mainMenus", "about"), null,
                () -> UiKit.openUrl(owner, AppInfo.SUPPORT_CHAT_URL)));
        c.add(new Command("update", UiText.get("mainMenus", "update"), UiText.get("mainMenus", "about"), null, () -> UpdateDialog.show(owner, settings)));

        for (String stage : stageIds) {
            c.add(new Command("stage:" + stage, UiText.get("mainMenus", "stage.go", StageSwitcher.displayName(stage)), UiText.get("mainMenus", "stages"), null, () -> goStage.accept(stage)));
        }
        c.removeIf(x -> !x.available());
        return c;
    }
}
