package com.vjstb.ledscheme.ui;

import com.vjstb.ledscheme.model.*;
import com.vjstb.ledscheme.service.AppModel;
import com.vjstb.ledscheme.settings.*;
import com.vjstb.ledscheme.store.WorkspaceStore;
import java.awt.*;
import java.awt.image.BufferedImage;
import java.nio.file.*;
import java.util.List;
import java.util.Map;
import javax.swing.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import static org.junit.jupiter.api.Assertions.*;

/** Samples only the gap between screens: cabinet labels cannot satisfy this regression. */
class CrossScreenBridgeColorTest {
    @Test void h2BridgeFollowsReassignedPortAndManualRgbWithIndependentPortStates(@TempDir Path dir) throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            var model = new AppModel(new WorkspaceStore(dir.resolve("workspace.json").toFile()));
            try {
                model.selectProject(model.addProject("Synthetic bridge"));
                model.selectScene(model.addScene("Two screens"));
                var type = new CabinetType(); type.setWidthMm(500); type.setHeightMm(500);
                type = model.addCabinetType(type);
                var left = model.addScreen("Left", type.getId(), 1, 1, 0, 0);
                var right = model.addScreen("Right", type.getId(), 1, 1, 1500, 0);
                model.selectScreen(left);
                var cards = List.of(
                        new SchemaCard("K1", List.of(new CardPort("Ethernet", PortDirection.OUT, 10))),
                        new SchemaCard("K2", List.of(new CardPort("Ethernet", PortDirection.OUT, 10))));
                var preset = model.addControllerPreset("H2", "", 0, 1000, 0, false, cards);
                var controller = model.addControllerToScreen(left, preset.getId(), null);
                var ids = List.of(left.getCabinets().getFirst().getId(), right.getCabinets().getFirst().getId());
                model.addSignalChain(controller.globalPortFor(1, 1), false, ids);
                var chain = model.getCurrentScene().getSignalChains().getFirst();
                var settings = new SettingsManager(new SettingsStore(dir.resolve("settings.json").toFile()));
                var canvas = new SceneCanvasPanel(model, settings);
                var boxes = Map.of(left.getId(), new CabinetGrid(40, 40, 100, 100),
                        right.getId(), new CabinetGrid(300, 40, 100, 100));
                var draw = SceneCanvasPanel.class.getDeclaredMethod("drawCrossScreenBridges",
                        Graphics2D.class, Scene.class, List.class, List.class, Map.class);
                draw.setAccessible(true);
                var controllers = model.controllersInScene(model.getCurrentScene());
                String originalKey = SignalChainColors.key(chain, controllers);
                assertBridge(draw, canvas, model, boxes, chain, dir, "initial");
                chain.setPortNumber(controller.globalPortFor(1, 5));
                assertNotEquals(originalKey, SignalChainColors.key(chain, controllers));
                assertBridge(draw, canvas, model, boxes, chain, dir, "reassigned");
                model.setSignalChainColor(chain, 0xff1234ab);
                chain.setBackupPortNumber(controller.globalPortFor(0, 2));
                assertBridge(draw, canvas, model, boxes, chain, dir, "manual-rgb");

                // Selection and reserve alter port controls, never the underlying bridge RGB.
                var picker = new PortPickerPanel(model, new PortPickerPanel.PortListener() {
                    public void onPortSelected(int p) { }
                    public void onPortBackupLinkRequested(int p) { }
                    public void onCardHeaderLeftClick(int p) { }
                    public void onCardHeaderRightClick(int p) { }
                });
                picker.rebuild(null, controller);
                Color rgb = new Color(0xff1234ab);
                var main = (JButton) DiagramNotesUiTest.find(picker, "signal.port." + chain.getPortNumber());
                var reserve = (JButton) DiagramNotesUiTest.find(picker, "signal.port." + chain.getBackupPortNumber());
                assertEquals(rgb, main.getBackground());
                assertEquals(new Color((rgb.getRed()+Palette.PANEL.getRed())/2,
                        (rgb.getGreen()+Palette.PANEL.getGreen())/2,
                        (rgb.getBlue()+Palette.PANEL.getBlue())/2), reserve.getBackground());
                picker.rebuild(chain.getPortNumber(), controller);
                assertEquals(Palette.ACCENT, ((JButton) DiagramNotesUiTest.find(picker,
                        "signal.port." + chain.getPortNumber())).getBackground());
                assertBridge(draw, canvas, model, boxes, chain, dir, "selected-with-reserve");
                chain.setColor(null); chain.setBackup(true);
                assertBridge(draw, canvas, model, boxes, chain, dir, "backup-chain");
                chain.getCabinetInstanceIds().clear();
                assertBridge(draw, canvas, model, boxes, chain, dir, "disconnected");
            } catch (Exception ex) { throw new RuntimeException(ex); }
            finally { model.flushPendingSave(); }
        });
    }

    private static void assertBridge(java.lang.reflect.Method draw, SceneCanvasPanel canvas, AppModel model,
            Map<String, CabinetGrid> boxes, SignalChain chain, Path dir, String phase) throws Exception {
        var image = new BufferedImage(440, 180, BufferedImage.TYPE_INT_ARGB);
        var g = image.createGraphics();
        try { draw.invoke(canvas, g, model.getCurrentScene(), List.of(), List.of(chain), boxes); }
        finally { g.dispose(); }
        Color expected = SignalChainColors.color(chain, model.controllersInScene(model.getCurrentScene()));
        int painted = 0;
        // Every nontransparent pixel in the gap must be the effective colour; check actual raster output.
        for (int y=0; y<image.getHeight(); y++) for (int x=150; x<290; x++) {
            int pixel=image.getRGB(x,y);
            if ((pixel >>> 24) != 0) { painted++; assertEquals(expected.getRGB(), pixel, phase+" bridge pixel"); }
        }
        if (chain.getCabinetInstanceIds().isEmpty()) assertEquals(0, painted);
        else assertTrue(painted>100, phase+" must draw a bridge across the screen gap");
        var out=Path.of(System.getProperty("ave31.artifacts", dir.toString())); Files.createDirectories(out);
        javax.imageio.ImageIO.write(image,"png",out.resolve("bridge-"+phase+".png").toFile());
    }
}
