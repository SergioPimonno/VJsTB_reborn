package com.vjstb.ledscheme.ui;

import static org.junit.jupiter.api.Assertions.*;
import com.jogamp.opengl.*;
import com.jogamp.opengl.util.awt.AWTGLReadBufferUtil;
import com.vjstb.ledscheme.model.*;
import com.vjstb.ledscheme.service.AppModel;
import com.vjstb.ledscheme.service.stageviz.StageVizMath;
import com.vjstb.ledscheme.store.WorkspaceStore;
import java.awt.image.BufferedImage;
import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;

/** Reuse the same GL context: labels and camera motion must not change the next render of the same arch. */
@EnabledIfSystemProperty(named = "ave.gl.tests", matches = "true")
class StageVizRenderStabilityTest {
    private static void field(Object target, String name, Object value) throws Exception {
        var f = target.getClass().getDeclaredField(name); f.setAccessible(true); f.set(target, value);
    }

    @Test void archSurvivesLabelsMaskSwitchesAndCameraReturn(@TempDir Path dir) throws Exception {
        String fixture = System.getProperty("ave.gl.fixture");
        if (fixture != null) {
            for (String file : new String[]{"workspace.json", "library.json"})
                java.nio.file.Files.copy(Path.of(fixture, file), dir.resolve(file));
        }
        var model = new AppModel(new WorkspaceStore(dir.resolve("workspace.json").toFile()));
        Screen screen;
        if (fixture == null) {
        var type = new CabinetType(); type.setName("Arch"); type.setWidthMm(500); type.setHeightMm(500);
        type.setResolutionWidth(128); type.setResolutionHeight(128); model.addCabinetType(type);
        model.selectProject(model.addProject("Render regression")); model.selectScene(model.addScene("Scene"));
        screen = model.addScreen("Arch", type.getId(), 44, 13, 0, 0);
        for (var cabinet : screen.getCabinets())
            cabinet.setHidden(cabinet.getRowIndex() > 2 && cabinet.getColIndex() > 9 && cabinet.getColIndex() < 34);
        } else {
            Project project = model.getProjects().stream().filter(p -> p.getName().contains("Жара")).findFirst().orElseThrow();
            model.selectProject(project);
            Scene scene = project.getScenes().stream().filter(s -> s.getScreens().stream().anyMatch(sc -> "Arch".equals(sc.getName())))
                    .findFirst().orElseThrow();
            model.selectScene(scene);
            screen = scene.getScreens().stream().filter(s -> "Arch".equals(s.getName())).findFirst().orElseThrow();
            model.selectScreen(screen);
        }
        // The reported camera artefact affects the black/white preset specifically.
        screen.setBackground(MaskColorPreset.BLACK_WHITE);
        var layout = model.addStageVizLayout("3D");
        if (layout.getPlacements().isEmpty()) layout.getPlacements().add(new StageVizPlacement(screen.getId(),0,0,0,0));
        var constructor = StageViz3DPanel.class.getDeclaredConstructor(StageViz3DPanel.Host.class, boolean.class);
        constructor.setAccessible(true);
        var renderer = constructor.newInstance(null, true);
        field(renderer, "layout", layout);
        field(renderer, "items", StageVizSceneItems.build(model, model.getCurrentScene(), layout, 0, 1024, 1024));
        var profile = GLProfile.get(GLProfile.GL2);
        var caps = new GLCapabilities(profile); caps.setOnscreen(false); caps.setFBO(true);
        caps.setDoubleBuffered(false); caps.setDepthBits(24);
        var drawable = GLDrawableFactory.getFactory(profile).createOffscreenAutoDrawable(null, caps, null, 640, 360);
        var ctxClass = Class.forName(StageViz3DPanel.class.getName() + "$Ctx");
        var ctxConstructor = ctxClass.getDeclaredConstructor(GLProfile.class, boolean.class, String.class);
        ctxConstructor.setAccessible(true); var ctx = ctxConstructor.newInstance(profile, true, null);
        var draw = StageViz3DPanel.class.getDeclaredMethod("drawScene", GL2.class, StageVizCamera.class,
                double.class, int.class, int.class, ctxClass); draw.setAccessible(true);
        var camera = StageVizMath.lookAt("Front", new double[]{0,3250,0}, 0, 5, 30000);
        var other = StageVizMath.lookAt("Side", new double[]{0,3250,0}, 30, 20, 26000);
        try {
            drawable.display();
            drawable.invoke(true, d -> {
                try {
                    GL2 gl = d.getGL().getGL2();
                    var read = new AWTGLReadBufferUtil(profile, false);
                    for (boolean mask : new boolean[]{false,true}) for (boolean labels : new boolean[]{false,true}) {
                        layout.setMaskOverlay(mask); layout.setShowLabels(labels);
                        draw.invoke(renderer, gl, camera, 640.0/360,640,360,ctx);
                        BufferedImage before = read.readPixelsToBufferedImage(gl,true);
                        draw.invoke(renderer, gl, other, 640.0/360,640,360,ctx);
                        draw.invoke(renderer, gl, camera, 640.0/360,640,360,ctx);
                        BufferedImage after = read.readPixelsToBufferedImage(gl,true);
                        assertNotNull(before); assertNotNull(after);
                        assertTrue(java.util.Arrays.stream(before.getRGB(0,0,640,360,null,0,640)).distinct().count() > 20,
                                "render must contain real scene content");
                        assertArrayEquals(before.getRGB(0,0,640,360,null,0,640),
                                after.getRGB(0,0,640,360,null,0,640), "mask="+mask+", labels="+labels);
                        if (System.getProperty("ave.gl.output") != null) {
                            Path output = Path.of(System.getProperty("ave.gl.output")); java.nio.file.Files.createDirectories(output);
                            javax.imageio.ImageIO.write(after,"png",output.resolve("arch-mask-"+mask+"-labels-"+labels+".png").toFile());
                        }
                    }
                    read.dispose(gl);
                    return true;
                } catch (Exception ex) { throw new RuntimeException(ex); }
            });
        } finally { drawable.destroy(); renderer.dispose(); }
    }
}
