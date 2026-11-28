package com.vjstb.ledscheme.ui;

import com.vjstb.ledscheme.i18n.UiText;
import com.vjstb.ledscheme.model.CanvasPlacement;
import com.vjstb.ledscheme.model.ContentCanvas;
import com.vjstb.ledscheme.model.Project;
import com.vjstb.ledscheme.model.Scene;
import com.vjstb.ledscheme.model.Screen;
import com.vjstb.ledscheme.model.Workspace;
import com.vjstb.ledscheme.settings.SettingsManager;
import com.vjstb.ledscheme.settings.SettingsStore;
import com.vjstb.ledscheme.store.WorkspaceStore;
import java.io.Reader;
import java.nio.file.Files;
import java.nio.file.FileSystems;
import java.nio.file.Path;
import java.util.HashSet;
import java.util.Properties;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Pattern;
import javax.swing.SwingUtilities;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import static org.junit.jupiter.api.Assertions.*;

/** Language resources must remain consistent both in class directories and packaged reactor dependencies. */
class InterfaceLanguageTest {
    @TempDir Path temporary;

    @Test
    void languageIsLocalToTheInstallationAndAppliedAtStartup() throws Exception {
        Path path = temporary.resolve("settings.json");
        Files.writeString(path, """
                {"profiles":[{"id":"existing","name":"Пультовая {1} O'Brien"}],"activeProfileId":"existing"}
                """);
        SettingsStore store = new SettingsStore(path.toFile());
        String previous = UiText.locale().getLanguage();
        try {
            SettingsManager manager = new SettingsManager(store);
            UiText.initialize(manager.getSettings().getInterfaceLanguage());
            assertFalse(UiText.en());
            manager.setInterfaceLanguage("en");
            assertFalse(UiText.en());
            SettingsManager restarted = new SettingsManager(store);
            UiText.initialize(restarted.getSettings().getInterfaceLanguage());
            assertTrue(UiText.en());
            assertEquals("Пультовая {1} O'Brien", restarted.activeProfile().getName());
            assertEquals("Setup", StageSwitcher.displayName(StageSwitcher.SETUP));
            assertEquals("Revision 1080", LibraryText.libraryText("history.revision", 1080));
            assertEquals("Downloaded as a new copy, “Пультовая {1} O'Brien”.",
                    LibraryText.libraryText("cloud.downloaded", restarted.activeProfile().getName()));
            SwingUtilities.invokeAndWait(() -> {
                var menu = new InterfaceLanguageMenu(null, restarted);
                assertEquals("Interface language", menu.getText());
                assertTrue(menu.getItem(1).isSelected());
                assertEquals("Русский", menu.getItem(0).getText());
            });
            restarted.setInterfaceLanguage("ru");
            UiText.initialize(store.load().getInterfaceLanguage());
            assertEquals("Сетап", StageSwitcher.displayName(StageSwitcher.SETUP));
        } finally {
            UiText.initialize(previous);
        }
    }

    @Test
    void openingAndSavingInEnglishPreservesAuthoredNamesAndCanvasReferences() {
        WorkspaceStore store = new WorkspaceStore(temporary.resolve("workspace.json").toFile());
        String previous = UiText.locale().getLanguage();
        try {
            UiText.initialize("ru");
            Workspace workspace = new Workspace();
            Project project = new Project("Экран {2} O'Brien");
            Scene scene = new Scene("Репетиция");
            Screen screen = new Screen();
            screen.setName("Правый портал");
            ContentCanvas canvas = new ContentCanvas();
            canvas.setName("Общий канвас");
            canvas.getPlacements().add(new CanvasPlacement(screen.getId(), 20, 40));
            scene.getScreens().add(screen);
            scene.getCanvases().add(canvas);
            project.getScenes().add(scene);
            workspace.getProjects().add(project);
            store.save(workspace);

            UiText.initialize("en");
            store.save(store.load());
            UiText.initialize("ru");
            Project restored = store.load().getProjects().getFirst();
            Scene restoredScene = restored.getScenes().getFirst();
            assertEquals(project.getName(), restored.getName());
            assertEquals(scene.getName(), restoredScene.getName());
            assertEquals(screen.getName(), restoredScene.getScreens().getFirst().getName());
            assertEquals(canvas.getName(), restoredScene.getCanvases().getFirst().getName());
            assertEquals(screen.getId(), restoredScene.getCanvases().getFirst().getPlacements().getFirst().getScreenId());
        } finally {
            UiText.initialize(previous);
        }
    }

    @Test
    void everyBundledCatalogueHasBothLanguagesAndMatchingArguments() throws Exception {
        Set<Path> roots = new HashSet<>();
        for (Class<?> type : new Class<?>[]{UiText.class, InterfaceLanguageMenu.class}) {
            roots.add(Path.of(type.getProtectionDomain().getCodeSource().getLocation().toURI()));
        }
        for (Path root : roots) {
            // During `mvn package`, core is already a JAR when the app tests run.
            if (Files.isDirectory(root)) {
                verifyCatalogueRoot(root.resolve("i18n"));
            } else {
                try (var jar = FileSystems.newFileSystem(root)) {
                    verifyCatalogueRoot(jar.getPath("/i18n"));
                }
            }
        }
    }

    private static void verifyCatalogueRoot(Path root) throws Exception {
        try (var files = Files.list(root)) {
            Set<String> names = new TreeSet<>();
            files.map(path -> path.getFileName().toString()).filter(name -> name.endsWith(".properties"))
                    .map(name -> name.replaceFirst("_(ru|en)\\.properties$", "")).forEach(names::add);
            assertFalse(names.isEmpty(), root.toString());
            for (String name : names) {
                var russian = read(root.resolve(name + "_ru.properties"));
                var english = read(root.resolve(name + "_en.properties"));
                assertEquals(russian.stringPropertyNames(), english.stringPropertyNames(), name);
                for (String key : russian.stringPropertyNames()) {
                    String message = english.getProperty(key);
                    assertFalse(message.isEmpty(), name + "." + key);
                    assertEquals(arguments(russian.getProperty(key)), arguments(message), name + "." + key);
                }
            }
        }
    }

    private static Properties read(Path file) throws Exception {
        Properties values = new Properties();
        try (Reader reader = Files.newBufferedReader(file)) {
            values.load(reader);
        }
        return values;
    }

    private static Set<String> arguments(String value) {
        Set<String> result = new TreeSet<>();
        Pattern.compile("\\{(\\d+)(?:[,}])").matcher(value).results().forEach(match -> result.add(match.group(1)));
        return result;
    }
}
