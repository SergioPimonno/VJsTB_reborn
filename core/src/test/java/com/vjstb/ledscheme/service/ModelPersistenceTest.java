package com.vjstb.ledscheme.service;

import static org.junit.jupiter.api.Assertions.*;
import com.vjstb.ledscheme.model.CabinetType;
import com.vjstb.ledscheme.store.WorkspaceStore;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.util.concurrent.atomic.AtomicInteger;
import javax.swing.SwingUtilities;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** Scene edits must not rewrite the library; GUI bursts save one immutable, latest project before close. */
class ModelPersistenceTest {
    @Test void sceneEditLeavesLibraryUntouchedButLibraryEditIsDurable(@TempDir Path dir) throws Exception {
        var model = new AppModel(new WorkspaceStore(dir.resolve("workspace.json").toFile()));
        Path library = dir.resolve("library.json");
        var marker = FileTime.fromMillis(1000000);
        Files.setLastModifiedTime(library, marker);
        model.selectProject(model.addProject("A"));
        model.selectScene(model.addScene("B"));
        assertEquals(marker, Files.getLastModifiedTime(library));
        var type = new CabinetType(); type.setName("Saved cabinet"); model.addCabinetType(type);
        assertTrue(Files.readString(library).contains("Saved cabinet"));
    }

    @Test void guiBurstIsCapturedOnceAndFlushedBeforeReopening(@TempDir Path dir) throws Exception {
        var serializations = new AtomicInteger(); var writes = new AtomicInteger();
        var store = new WorkspaceStore(dir.resolve("workspace.json").toFile()) {
            @Override public byte[] serialize(com.vjstb.ledscheme.model.Workspace value) {
                serializations.incrementAndGet(); return super.serialize(value);
            }
            @Override public void writeBytes(byte[] bytes) { writes.incrementAndGet(); super.writeBytes(bytes); }
        };
        var model = new AppModel(store);
        serializations.set(0); writes.set(0);
        SwingUtilities.invokeAndWait(() -> {
            model.enableBackgroundSaving();
            model.selectProject(model.addProject("Latest"));
            for (int i = 0; i < 10; i++) model.addScene("Scene " + i);
            assertEquals(0, writes.get(), "no disk I/O in a burst of EDT edits");
            model.preparePendingSave();
        });
        model.awaitPendingSave();
        assertEquals(1, serializations.get()); assertEquals(1, writes.get());
        assertEquals(10, store.load().getProjects().getFirst().getScenes().size());
    }
}
