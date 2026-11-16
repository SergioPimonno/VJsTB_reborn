package com.vjstb.ledscheme.ui;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.vjstb.ledscheme.service.AppModel;
import com.vjstb.ledscheme.settings.SettingsManager;
import com.vjstb.ledscheme.settings.SettingsStore;
import com.vjstb.ledscheme.store.WorkspaceStore;
import java.io.File;
import java.nio.file.Path;
import java.util.HashSet;
import java.util.List;
import java.util.stream.Collectors;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Реестр общих команд, палитра Ctrl+K и быстрая панель (ветка avetb_visuals): id команд уникальны (они хранятся в
 * профиле), команды этапов вроде автораспределения питания в реестр не попадают (их нельзя запускать вне своего этапа),
 * закреплённое переживает перезапуск, а профиль без новых полей открывается как раньше. Работает и без дисплея: окна
 * в реестре создаются только при запуске команды.
 */
class AppCommandsTest {

    private static List<AppCommands.Command> commands(Path dir) {
        AppModel model = new AppModel(new WorkspaceStore(new File(dir.toFile(), "ws.json")));
        SettingsManager settings = new SettingsManager(new SettingsStore(new File(dir.toFile(), "s.json")));
        return AppCommands.build(null, model, settings, st -> { }, List.of(StageSwitcher.SETUP, StageSwitcher.POWER));
    }

    @Test
    void commandIdsAreUniqueAndStageJumpsExistButStageActionsDoNot(@TempDir Path dir) {
        List<AppCommands.Command> all = commands(dir);
        List<String> ids = all.stream().map(AppCommands.Command::id).collect(Collectors.toList());
        assertEquals(ids.size(), new HashSet<>(ids).size(), "id хранятся в профиле и не должны повторяться");
        assertTrue(ids.contains("settings"));
        assertTrue(ids.contains("stage:" + StageSwitcher.POWER), "переход на этап есть");
        assertTrue(all.stream().noneMatch(c -> c.title().toLowerCase().contains("автораспределение")
                || c.title().toLowerCase().contains("построить цепочки")), "команды этапов в общий реестр не входят");
    }

    @Test
    void searchTokensFindCommandsByTitleOrGroup(@TempDir Path dir) {
        List<AppCommands.Command> all = commands(dir);
        long hits = all.stream().filter(c -> SettingsDialog.matches(c.title() + " " + c.group(), "база синхр")).count();
        assertEquals(1, hits, "«база синхр» находит только синхронизацию библиотеки");
    }

    @Test
    void pinnedCommandsAndGuideModeSurviveRestart(@TempDir Path dir) {
        File f = new File(dir.toFile(), "s.json");
        SettingsManager a = new SettingsManager(new SettingsStore(f));
        assertTrue(a.activeProfile().getQuickCommands().isEmpty(), "по умолчанию панель пуста, окно как раньше");
        assertTrue(a.activeProfile().isGuideSimple(), "«Маршрут» по умолчанию простой");
        a.setQuickCommands(List.of("sync", "settings"));
        a.setGuideSimple(false);
        SettingsManager b = new SettingsManager(new SettingsStore(f));
        assertEquals(List.of("sync", "settings"), b.activeProfile().getQuickCommands());
        assertFalse(b.activeProfile().isGuideSimple());
    }
}
