package com.vjstb.ledscheme.ui;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.vjstb.ledscheme.model.*;
import com.vjstb.ledscheme.service.*;
import com.vjstb.ledscheme.settings.*;
import com.vjstb.ledscheme.store.WorkspaceStore;
import com.vjstb.ledscheme.ui.stage.Scene3DStagePanel;
import java.awt.*;
import java.nio.file.Path;
import javax.swing.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.io.TempDir;
import static org.junit.jupiter.api.Assertions.*;

/** Restore published navigation without opening the Academy or converting independent 3.1 poses. */
class PublishedCompatibilityTest {
    @TempDir Path dir;
    @Test void academyTopicsAndModesKeepThePublishedUrls() {
        assertEquals("https://ledschemedesigner.ru/#academy/text", AcademyLinks.address(null, false));
        assertEquals("https://ledschemedesigner.ru/#academy/H03/video", AcademyLinks.address("H03", true));
        assertEquals("https://ledschemedesigner.ru/#academy/text", AcademyLinks.address("../H03", false));
    }
    @Test void pinnedTreeSurvivesProfileCopyAndRestart() {
        var file = dir.resolve("settings.json").toFile(); var manager = new SettingsManager(new SettingsStore(file));
        manager.setProjectTreePinned(true);
        assertTrue(manager.activeProfile().copy().isProjectTreePinned());
        assertTrue(new SettingsManager(new SettingsStore(file)).activeProfile().isProjectTreePinned());
    }
    @Test void openingBothEditorsKeepsIndependentLayoutAndEngineeringPoses() throws Exception {
        Assumptions.assumeFalse(GraphicsEnvironment.isHeadless());
        SwingUtilities.invokeAndWait(() -> {
            var model = new AppModel(new WorkspaceStore(dir.resolve("workspace.json").toFile()));
            CabinetType t = new CabinetType(); model.addCabinetType(t);
            model.selectProject(model.addProject("Independent")); model.selectScene(model.addScene("S"));
            Screen screen = model.addScreen("Wall", t.getId(), 2, 4, 0, 0); model.selectScreen(screen);
            screen.setStructurePoseXMm(777); screen.setStructurePoseYawDeg(23);
            var a = model.addStageVizLayout("A"); a.getPlacements().add(new StageVizPlacement(screen.getId(),9000,800,-500,45));
            var b = model.addStageVizLayout("B"); b.getPlacements().add(new StageVizPlacement(screen.getId(),-4000,300,700,70));
            var json = new ObjectMapper(); var before = json.valueToTree(model.getCurrentScene());
            Prerig3DPanel setup = new Prerig3DPanel(model); Scene3DStagePanel preview = new Scene3DStagePanel(model,null,null);
            try {
                assertNull(model.activeStageVizLayout());
                assertEquals(before, json.valueToTree(model.getCurrentScene()));
            } finally { setup.dispose(); disposeViews(preview); model.flushPendingSave(); }
        });
    }
    private static void disposeViews(Container parent) {
        for (Component child : parent.getComponents()) {
            if (child instanceof StageViz3DPanel view) view.dispose();
            else if (child instanceof Container container) disposeViews(container);
        }
    }
}
