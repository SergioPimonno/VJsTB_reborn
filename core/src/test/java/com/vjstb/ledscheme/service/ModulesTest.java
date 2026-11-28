package com.vjstb.ledscheme.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.vjstb.ledscheme.AppPaths;
import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** Установщик (фаза 0): какие модули поставлены, решает файл modules.properties в папке приложения; файла нет — включено
 *  всё. Портативный режим: portable.flag рядом с приложением переносит данные в папку data. */
class ModulesTest {

    @Test
    void managerProfilePersistsAndCanRestoreEngineerTools(@TempDir Path dir) throws Exception {
        System.setProperty("ave.app", dir.toString());
        System.setProperty("ave.data", dir.resolve("data").toString());
        Modules.reload();
        Modules.save(Modules.profileDefaults(true));
        Modules.reload();
        assertFalse(Modules.isEnabled(Modules.WIRING));
        assertFalse(Modules.isEnabled(Modules.MASKS));
        assertFalse(Modules.isEnabled(Modules.SCENE_3D));
        assertTrue(Modules.isEnabled(Modules.EXTERNAL_API));
        Modules.save(Modules.profileDefaults(false));
        Modules.reload();
        for (Modules.Info info : Modules.optional()) assertTrue(Modules.isEnabled(info.id()));
    }

    @AfterEach
    void reset() {
        System.clearProperty("ave.app");
        System.clearProperty("ave.data");
        Modules.reload();
    }

    @Test
    void everythingIsEnabledWithoutAFileAndFlagsComeFromModulesProperties(@TempDir Path dir) throws Exception {
        System.setProperty("ave.app", dir.toString());
        System.setProperty("ave.data", dir.resolve("data").toString());
        Modules.reload();
        assertTrue(Modules.isEnabled(Modules.SCENE_3D));
        Files.writeString(dir.resolve("modules.properties"), "scene3d=false\nplanner=false\nvehicle=true\n");
        Modules.reload();
        assertFalse(Modules.isEnabled(Modules.SCENE_3D));
        assertFalse(Modules.isEnabled(Modules.PLANNER));
        assertTrue(Modules.isEnabled(Modules.VEHICLE));
        assertTrue(Modules.isEnabled(Modules.RECEIVERS), "не упомянутый модуль включён");
    }

    @Test
    void installerLanguageSeedsNewSettingsAndPreservesAnExistingLanguage(@TempDir Path dir) throws Exception {
        System.setProperty("ave.app", dir.toString());
        System.setProperty("ave.data", dir.resolve("data").toString());
        Files.writeString(dir.resolve("modules.properties"), "installer.language=en\n");
        Modules.reload();
        var store = new com.vjstb.ledscheme.settings.SettingsStore();
        var fresh = store.load();
        assertEquals("en", fresh.getInterfaceLanguage());
        assertEquals("Default", fresh.getProfiles().getFirst().getName());
        fresh.setInterfaceLanguage("ru");
        store.save(fresh);
        Modules.save(java.util.Map.of());
        assertEquals("en", Modules.installerLanguage());
        assertEquals("ru", store.load().getInterfaceLanguage());
    }

    @Test
    void portableFlagMovesDataNextToTheApplication(@TempDir Path dir) throws Exception {
        System.setProperty("ave.app", dir.toString());
        assertEquals(new File(System.getProperty("user.home"), ".led-scheme"), AppPaths.dataDir());
        Files.writeString(dir.resolve("portable.flag"), "");
        assertEquals(dir.resolve("data").toFile(), AppPaths.dataDir());
        System.setProperty("ave.data", dir.resolve("custom").toString());
        assertEquals(dir.resolve("custom").toFile(), AppPaths.dataDir(), "явное -Dave.data сильнее флага");
    }
}
