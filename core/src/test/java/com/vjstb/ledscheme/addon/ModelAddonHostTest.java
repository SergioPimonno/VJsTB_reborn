package com.vjstb.ledscheme.addon;

import com.vjstb.ledscheme.model.SchemaMode;
import com.vjstb.ledscheme.model.SchemaNodeType;
import com.vjstb.ledscheme.service.AppModel;
import com.vjstb.ledscheme.store.WorkspaceStore;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.FutureTask;
import javax.swing.SwingUtilities;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import static org.junit.jupiter.api.Assertions.*;

/** Source IDs bind project, scene and sheet so copied scene IDs cannot silently select another project. */
class ModelAddonHostTest {
    @TempDir Path temporary;

    @Test void backgroundReadReturnsNeutralDemandAndRejectsSourceAfterSceneSwitch() throws Exception {
        AppModel model = new AppModel(new WorkspaceStore(temporary.resolve("workspace.json").toFile()));
        FutureTask<Void> create = new FutureTask<>(() -> {
            model.selectProject(model.addProject("Test project"));
            model.selectScene(model.addScene("First scene"));
            var sheet = model.addSchemaSheet(SchemaMode.SIGNAL, "Equipment");
            model.selectSchemaSheet(sheet);
            model.addSchemaNode(SchemaMode.SIGNAL, SchemaNodeType.CUSTOM, "Controller", 0, 0, null);
            return null;
        });
        SwingUtilities.invokeAndWait(create);
        create.get();
        AddonHost host = new ModelAddonHost(model, temporary.resolve("addon-data"));
        var source = host.demandSources().stream().filter(s -> s.title().contains("Equipment")).findFirst().orElseThrow();
        var demand = host.readDemand(source.id());
        assertEquals("Test project", host.currentProject().projectName());
        assertEquals(1, demand.lines().size());
        assertEquals("Controller", demand.lines().getFirst().label());
        assertEquals(1, demand.lines().getFirst().quantity());
        assertEquals(source.sceneId(), demand.sceneId());
        assertFalse(Files.exists(host.dataDirectory()));
        SwingUtilities.invokeAndWait(() -> model.selectScene(model.addScene("Second scene")));
        AddonException error = assertThrows(AddonException.class, () -> host.readDemand(source.id()));
        assertEquals("source_changed", error.code());
    }

    @Test void copiedSceneAndSheetIdsInAnotherProjectDoNotReuseOriginalSource() throws Exception {
        AppModel model = new AppModel(new WorkspaceStore(temporary.resolve("copy-workspace.json").toFile()));
        FutureTask<AddonHost.DemandSource> setup = new FutureTask<>(() -> {
            model.selectProject(model.addProject("Original project"));
            model.selectScene(model.addScene("Original scene"));
            var originalScene = model.getCurrentScene();
            var originalSheet = model.addSchemaSheet(SchemaMode.SIGNAL, "Equipment");
            AddonHost host = new ModelAddonHost(model, temporary.resolve("addon-data"));
            var source = host.demandSources().stream().filter(s -> s.title().contains("Equipment")).findFirst().orElseThrow();
            model.selectProject(model.addProject("Copied project"));
            model.selectScene(model.addScene("Copied scene"));
            model.getCurrentScene().setId(originalScene.getId());
            var copiedSheet = model.addSchemaSheet(SchemaMode.SIGNAL, "Equipment");
            copiedSheet.setId(originalSheet.getId());
            return source;
        });
        SwingUtilities.invokeAndWait(setup);
        var originalSource = setup.get();
        AddonHost host = new ModelAddonHost(model, temporary.resolve("addon-data"));
        assertEquals(originalSource.sceneId(), host.currentProject().sceneId());
        assertNotEquals(originalSource.projectId(), host.currentProject().projectId());
        AddonException error = assertThrows(AddonException.class, () -> host.readDemand(originalSource.id()));
        assertEquals("source_changed", error.code());
    }
}
