package com.vjstb.ledscheme.ui.stage;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.vjstb.ledscheme.model.CabinetType;
import com.vjstb.ledscheme.model.ContentCanvas;
import com.vjstb.ledscheme.model.Project;
import com.vjstb.ledscheme.model.Scene;
import com.vjstb.ledscheme.model.Screen;
import com.vjstb.ledscheme.service.AppModel;
import com.vjstb.ledscheme.store.WorkspaceStore;
import com.vjstb.ledscheme.ui.MaskExportSet;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.regex.Pattern;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** Разные сцены, канвасы и экраны могут получить одно имя после транслитерации. */
class VisualizationStagePanelExportTest {
    @Test
    void directExportsWriteDistinctFilesAndImportEachPlacedScreensOwnMask(@TempDir Path dir) throws Exception {
        AppModel model = new AppModel(new WorkspaceStore(dir.resolve("workspace.json").toFile()));
        CabinetType cabinet = new CabinetType();
        cabinet.setResolutionWidth(64);
        cabinet.setResolutionHeight(64);
        model.addCabinetType(cabinet);
        Project project = model.addProject("Test");
        model.selectProject(project);
        Scene scene = model.addScene("Зал");
        Scene otherScene = model.addScene("Zal");
        model.selectScene(scene);
        Screen first = model.addScreen("Зал", cabinet.getId(), 1, 1, 0, 0);
        Screen second = model.addScreen("Zal", cabinet.getId(), 1, 1, 0, 0);
        ContentCanvas left = model.addCanvas("Зал", 128, 64);
        ContentCanvas right = model.addCanvas("Zal", 128, 64);
        model.addScreenToCanvas(left, first.getId(), 0, 0);
        model.addScreenToCanvas(right, second.getId(), 0, 0);
        model.addScreenToCanvas(right, first.getId(), 64, 0);

        var plan = VisualizationStagePanel.SceneExportNames.forProject(project, model, true);
        assertEquals("Zal (2)", plan.get(otherScene).sceneName);
        var names = plan.get(scene);
        MaskExportSet pngs = new MaskExportSet();
        assertEquals(2, VisualizationStagePanel.collectAeMasks(model, scene, names, true, pngs));
        assertEquals(6, pngs.entries().size());
        for (var entry : pngs.entries()) {
            entry.image().writePng(dir.resolve(entry.filename()).toFile());
        }
        assertEquals(2, VisualizationStagePanel.writeAeScripts(dir.toFile(), model, scene, names, true));
        assertEquals(2, VisualizationStagePanel.writeResolumePresets(dir.toFile(), model, scene, names));
        assertTrue(Files.isRegularFile(dir.resolve("Resolume_Zal_Zal.xml")));
        assertTrue(Files.isRegularFile(dir.resolve("Resolume_Zal_Zal (2).xml")));
        assertImports(dir, "Zal", Set.of("Zal_Zal_Mask_64x64.png"));
        assertImports(dir, "Zal (2)", Set.of("Zal_Zal_Mask_64x64.png", "Zal_Zal (2)_Mask_64x64.png"));
    }

    private static void assertImports(Path dir, String canvas, Set<String> masks) throws Exception {
        String jsx = Files.readString(dir.resolve("AE_Zal_" + canvas + ".jsx"));
        var imports = Pattern.compile("importPng\\(\"([^\"]+)\"\\)").matcher(jsx).results()
                .map(match -> match.group(1)).collect(Collectors.toSet());
        assertTrue(imports.remove("Zal_" + canvas + "_Gaps_128x64.png"));
        assertTrue(imports.remove("Zal_" + canvas + "_Layout_128x64.png"));
        assertEquals(masks, imports);
        for (String filename : masks) {
            assertTrue(Files.size(dir.resolve(filename)) > 0);
        }
        assertTrue(Files.size(dir.resolve("Zal_" + canvas + "_Gaps_128x64.png")) > 0);
        assertTrue(Files.size(dir.resolve("Zal_" + canvas + "_Layout_128x64.png")) > 0);
    }
}
