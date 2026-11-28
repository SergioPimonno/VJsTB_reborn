package com.vjstb.ledscheme.theme;

import static org.junit.jupiter.api.Assertions.*;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.api.parallel.ResourceLock;
import org.junit.jupiter.api.parallel.Resources;

@ResourceLock(Resources.SYSTEM_PROPERTIES)
class ThemeLibraryTest {
    private static final String THEME = """
            {"version":1,"name":"Night","colors":{"background":"#000000","surface":"#111111",
            "accent":"#dddddd","text":"#ffffff"},"windows":[]}
            """;
    @TempDir Path dir;
    private String previous;

    @BeforeEach void isolate() { previous = System.setProperty("ave.data", dir.toString()); }
    @AfterEach void restore() {
        if (previous == null) System.clearProperty("ave.data");
        else System.setProperty("ave.data", previous);
    }

    @Test void deletingStartupThemeSelectsClassicAndPreservesIndependentStyles() throws Exception {
        var entry = ThemeLibrary.save(null,THEME);
        ThemeLibrary.select(entry.id());
        String style = ThemeLibrary.saveStyle(THEME);
        ThemeLibrary.delete(entry.id());
        assertEquals("builtin-classic",ThemeLibrary.selectedId());
        assertTrue(ThemeLibrary.list().isEmpty());
        assertEquals("Night",ThemeLibrary.styles().get(style).name());
        assertThrows(java.io.IOException.class,() -> ThemeLibrary.delete("builtin-guide"));
        ThemeLibrary.deleteStyle(style);
        assertTrue(ThemeLibrary.styles().isEmpty());
    }

    @Test void legacySelectionMigratesOnceAndActiveEditsKeepTheirId() throws Exception {
        Path old = Files.writeString(dir.resolve("visual-theme.json"), THEME);
        var entries = ThemeLibrary.list();
        assertEquals(1, entries.size());
        var migrated = entries.getFirst();
        assertEquals("Night", migrated.name());
        assertEquals(migrated.id(), ThemeLibrary.selectedId());
        assertEquals(ThemeCodec.parse(THEME), ThemeLibrary.current());
        assertFalse(Files.exists(old));
        var duplicate = ThemeLibrary.save(null, THEME);
        assertNotEquals(migrated.id(), duplicate.id());
        assertEquals(migrated.id(), ThemeLibrary.selectedId());
        var edited = ThemeLibrary.save(migrated.id(), THEME.replace("Night", "Stage"));
        assertEquals(migrated.id(), edited.id());
        assertEquals("Stage", ThemeLibrary.current().name());
        assertEquals("Night", ThemeLibrary.load(duplicate.id()).name());
        ThemeLibrary.select(null);
        assertNull(ThemeLibrary.selectedId());
        assertEquals(List.of(edited, duplicate), ThemeLibrary.list());
        ThemeLibrary.select(duplicate.id());
        assertEquals(ThemeLibrary.load(duplicate.id()), ThemeLibrary.current());
        ThemeLibrary.install(THEME);
        assertEquals(3, ThemeLibrary.list().size());
        assertNotEquals(duplicate.id(), ThemeLibrary.selectedId());
    }

    @Test void invalidOperationsLeaveTheSavedDocumentsAndSelectionIntact() throws Exception {
        ThemeLibrary.install(THEME);
        var before = ThemeLibrary.snapshot();
        for (String id : List.of("", "../visual-theme.json", java.util.UUID.randomUUID().toString())) {
            assertThrows(IOException.class, () -> ThemeLibrary.select(id));
            assertThrows(IOException.class, () -> ThemeLibrary.load(id));
            assertThrows(IOException.class, () -> ThemeLibrary.save(id, THEME));
        }
        assertThrows(IOException.class, () -> ThemeLibrary.save(before.selectedId(), "{}"));
        assertEquals(before, ThemeLibrary.snapshot());
        assertEquals(ThemeCodec.parse(THEME), ThemeLibrary.current());
    }

    @Test void failedMigrationKeepsTheLegacyFileForRecovery() throws Exception {
        Path old = Files.writeString(dir.resolve("visual-theme.json"), "{");
        assertThrows(IOException.class, ThemeLibrary::list);
        assertEquals("{", Files.readString(old));
        assertFalse(Files.exists(dir.resolve("theme-library.json")));
        Files.writeString(old, THEME);
        assertEquals(1, ThemeLibrary.list().size());
    }

    @Test void concurrentSameNameImportsRetainEveryIndependentEntry() throws Exception {
        try (var pool = Executors.newFixedThreadPool(4)) {
            List<Future<ThemeLibrary.Entry>> jobs = new ArrayList<>();
            for (int i = 0; i < 12; i++) jobs.add(pool.submit(() -> ThemeLibrary.save(null, THEME)));
            var entries = new HashSet<ThemeLibrary.Entry>();
            for (var job : jobs) assertTrue(entries.add(job.get()));
            assertEquals(entries, new HashSet<>(ThemeLibrary.list()));
            assertNull(ThemeLibrary.selectedId());
        }
    }
}
