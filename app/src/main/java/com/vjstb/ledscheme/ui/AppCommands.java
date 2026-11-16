package com.vjstb.ledscheme.ui;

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
            return module == null || Modules.isEnabled(module);
        }
    }

    private AppCommands() {
    }

    public static List<Command> build(JFrame owner, AppModel model, SettingsManager settings, Consumer<String> goStage,
                                      List<String> stageIds) {
        List<Command> c = new ArrayList<>();
        c.add(new Command("undo", "Отменить действие", "Правка", null, model::undo));
        c.add(new Command("settings", "Настройки", "Настройки", null, () -> SettingsDialog.open(owner, settings, null)));
        c.add(new Command("hotkeys", "Горячие клавиши", "Настройки", null, () -> new HotkeysDialog(owner, settings).setVisible(true)));
        c.add(new Command("modules", "Модули", "Настройки", null, () -> new ModulesDialog(owner).setVisible(true)));
        c.add(new Command("look", "Цвета, шрифт и профили", "Персонализация", null,
                () -> SettingsDialog.open(owner, settings, SettingsDialog.LOOK)));

        c.add(new Command("sync", "Синхронизировать библиотеку", "База данных", null,
                () -> LibrarySyncDialog.show(owner, model, settings)));
        c.add(new Command("archive", "Архив проектов", "База данных", null,
                () -> LocalArchiveDialog.show(owner, model, settings)));
        c.add(new Command("cloud", "Облачные проекты", "База данных", null,
                () -> CloudProjectsDialog.show(owner, model, settings)));
        c.add(new Command("moderation", "Модерация предложений", "База данных", null,
                () -> ModerationDialog.show(owner, settings)));
        c.add(new Command("account", "Аккаунт", "База данных", null, () -> AccountDialog.show(owner, settings,
                () -> com.vjstb.ledscheme.sync.LibrarySync.runInBackground(model, settings, null))));
        c.add(new Command("cabcfg", "Скачать конфиг приёмной карты", "База данных", Modules.RECEIVERS,
                () -> CabinetConfigPickerDialog.show(owner, model, settings)));

        c.add(new Command("novalct", "Экспорт NovaLCT для контроллера", "Инструменты", null,
                () -> NovaLctControllerExportDialog.showExportFlow(owner, model, settings)));
        c.add(new Command("vtiming", "Калькулятор видеотайминга", "Инструменты", null,
                () -> new VideoTimingCalculatorDialog(owner).setVisible(true)));
        c.add(new Command("vehicle", "Калькулятор транспорта", "Инструменты", Modules.VEHICLE,
                () -> new VehicleCalculatorDialog(owner, model, settings).setVisible(true)));
        c.add(new Command("planner", "Планер пультовой", "Инструменты", Modules.PLANNER,
                () -> ControlRoomPlannerDialog.showWindow(owner, model, settings)));

        c.add(new Command("guide", "Руководство", "О программе", null, () -> new GuideDialog(owner, model).setVisible(true)));
        c.add(new Command("welcome", "Показать приветствие снова", "О программе", null,
                () -> new OnboardingDialog(owner, model, settings).setVisible(true)));
        c.add(new Command("bug", "Сообщить о баге", "О программе", null, () -> UiKit.openUrl(owner, AppInfo.NEW_ISSUE_URL)));
        c.add(new Command("chat", "Чат поддержки (Telegram)", "О программе", null,
                () -> UiKit.openUrl(owner, AppInfo.SUPPORT_CHAT_URL)));
        c.add(new Command("update", "Обновить версию", "О программе", null, () -> UpdateDialog.show(owner, settings)));

        for (String stage : stageIds) {
            c.add(new Command("stage:" + stage, "Перейти: " + stage, "Этапы", null, () -> goStage.accept(stage)));
        }
        c.removeIf(x -> !x.available());
        return c;
    }
}
