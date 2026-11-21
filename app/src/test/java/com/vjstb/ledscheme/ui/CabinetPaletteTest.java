package com.vjstb.ledscheme.ui;

import static org.junit.jupiter.api.Assertions.assertTrue;

import com.vjstb.ledscheme.model.CabinetType;
import com.vjstb.ledscheme.service.AppModel;
import com.vjstb.ledscheme.settings.SettingsManager;
import com.vjstb.ledscheme.settings.SettingsStore;
import com.vjstb.ledscheme.store.WorkspaceStore;
import java.awt.GraphicsEnvironment;
import java.awt.Window;
import java.nio.file.Path;
import javax.swing.JFrame;
import javax.swing.SwingUtilities;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** The artist tools panel: it comes with the mode, and choosing the mode again brings it back after it was closed. */
class CabinetPaletteTest {
    private static boolean paletteShowing() {
        for (Window w : Window.getWindows()) {
            if (w instanceof javax.swing.JDialog d && d.isShowing() && d.getType() == Window.Type.UTILITY) return true;
        }
        return false;
    }

    @Test
    void artistModeShowsAndRestoresThePalette(@TempDir Path dir) throws Exception {
        Assumptions.assumeFalse(GraphicsEnvironment.isHeadless());
        var model = new AppModel(new WorkspaceStore(dir.resolve("w.json").toFile()));
        var settings = new SettingsManager(new SettingsStore(dir.resolve("s.json").toFile()));
        SwingUtilities.invokeAndWait(() -> {
            var cabinet = new CabinetType();
            cabinet.setName("c"); cabinet.setWidthMm(500); cabinet.setHeightMm(500);
            cabinet.setResolutionWidth(128); cabinet.setResolutionHeight(128);
            model.addCabinetType(cabinet);
            model.selectProject(model.addProject("P"));
            model.selectScene(model.addScene("S"));
            model.selectScreen(model.addScreen("A", cabinet.getId(), 2, 2, 0, 0));
            var canvas = new SceneCanvasPanel(model, settings);
            var editor = new CabinetSelectionEditor(model, canvas);
            canvas.setSelectionEditor(editor);
            var frame = new JFrame();
            frame.add(canvas);
            frame.setSize(600, 400);
            frame.setVisible(true);
            try {
                editor.setMode(CabinetSelectionEditor.Mode.ARTIST);
                editor.setActive(true);
                assertTrue(paletteShowing(), "the palette comes with the artist mode");
                for (Window w : Window.getWindows()) if (w instanceof javax.swing.JDialog d && d.getType() == Window.Type.UTILITY) d.setVisible(false);
                assertTrue(!paletteShowing());
                editor.setMode(CabinetSelectionEditor.Mode.ARTIST); // the radio chosen again
                assertTrue(paletteShowing(), "choosing the mode again brings the closed palette back");
            } finally {
                for (Window w : Window.getWindows()) if (w instanceof javax.swing.JDialog d && d.getType() == Window.Type.UTILITY) d.dispose();
                frame.dispose();
            }
        });
    }
}
