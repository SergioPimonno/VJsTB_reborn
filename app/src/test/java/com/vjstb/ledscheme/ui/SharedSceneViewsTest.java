package com.vjstb.ledscheme.ui;

import com.vjstb.ledscheme.model.*;
import com.vjstb.ledscheme.service.*;
import com.vjstb.ledscheme.service.stageviz.StageVizMath;
import com.vjstb.ledscheme.store.WorkspaceStore;
import com.vjstb.ledscheme.ui.stage.Scene3DStagePanel;
import java.awt.*;
import java.awt.event.*;
import java.nio.file.*;
import java.util.*;
import java.util.List;
import javax.swing.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.io.TempDir;
import static org.junit.jupiter.api.Assertions.*;

/** Real Swing mouse delivery into the GL component: a drag in either editor must reach the other view,
 * including the first reverse edit that the old one-way adapter silently lost. */
class SharedSceneViewsTest {
    @TempDir Path dir;
    private JFrame frame;
    private Prerig3DPanel setup;
    private Scene3DStagePanel preview;
    private AppModel model;
    private Screen screen;
    private StageViz3DPanel setupView, previewView;
    private static <T extends Component> T find(Container root, Class<T> type) {
        for(Component child:root.getComponents()) {
            if(type.isInstance(child))return type.cast(child);
            if(child instanceof Container c){T result=find(c,type);if(result!=null)return result;}
        }return null;
    }
    private static Object field(Object owner,String name) throws Exception {
        var f=owner.getClass().getDeclaredField(name);f.setAccessible(true);return f.get(owner);
    }
    private static Point project(StageViz3DPanel view,Component gl,double[] world) {
        var p=StageVizMath.project(view.getCamera(),(double)gl.getWidth()/gl.getHeight(),world);
        return new Point((int)Math.round((p[0]+1)*gl.getWidth()/2),(int)Math.round((1-p[1])*gl.getHeight()/2));
    }
    private static void drag(Component target,Point from,Point to) {
        long time=System.currentTimeMillis();
        target.dispatchEvent(new MouseEvent(target,MouseEvent.MOUSE_PRESSED,time,InputEvent.BUTTON1_DOWN_MASK,from.x,from.y,1,false,MouseEvent.BUTTON1));
        target.dispatchEvent(new MouseEvent(target,MouseEvent.MOUSE_DRAGGED,time+20,InputEvent.BUTTON1_DOWN_MASK,to.x,to.y,0,false,MouseEvent.NOBUTTON));
        target.dispatchEvent(new MouseEvent(target,MouseEvent.MOUSE_RELEASED,time+40,0,to.x,to.y,1,false,MouseEvent.BUTTON1));
    }
    @BeforeEach void openEditors() throws Exception {
        Assumptions.assumeFalse(GraphicsEnvironment.isHeadless());
        SwingUtilities.invokeAndWait(()->{
            model=new AppModel(new WorkspaceStore(dir.resolve("workspace.json").toFile()));
            CabinetType type=new CabinetType();type.setName("Test");type.setWidthMm(500);type.setHeightMm(500);model.addCabinetType(type);
            model.selectProject(model.addProject("P"));model.selectScene(model.addScene("S"));
            screen=model.addScreen("Wall",type.getId(),3,4,0,0);model.selectScreen(screen);
            model.ensureSceneSpace(); // Explicit shared-space fixture; opening an independent 3.1 editor must not migrate.
            setup=new Prerig3DPanel(model);preview=new Scene3DStagePanel(model,null,null);
            setupView=find(setup,StageViz3DPanel.class);previewView=find(preview,StageViz3DPanel.class);
            frame=new JFrame("AVE_ToolBox shared scene verification");frame.setLayout(new GridLayout(1,2));
            frame.add(setup);frame.add(preview);frame.setSize(1700,850);frame.setLocation(0,0);frame.setVisible(true);
        });
        SwingUtilities.invokeAndWait(()->{});
        Assumptions.assumeTrue(setupView.isAvailable()&&previewView.isAvailable());
    }
    @AfterEach void closeEditors() throws Exception {
        if(frame!=null)SwingUtilities.invokeAndWait(()->{setup.dispose();previewView.dispose();frame.dispose();model.flushPendingSave();});
    }
    private void assertBothViews() {
        var expected=model.activeStageVizLayout().placementFor(screen.getId());
        assertTrue(SceneSpace.samePose(expected,PrerigLayouts.placement(screen,model.typeOf(screen),model.getWorkspace())));
        assertTrue(SceneSpace.samePose(expected,setupView.placementEdits().get(screen.getId())));
        assertTrue(SceneSpace.samePose(expected,previewView.placementEdits().get(screen.getId())));
    }
    @Test void draggingSetupAxisAndPreviewBodyUpdatesBothViewsWithOneUndoEach() throws Exception {
        SwingUtilities.invokeAndWait(()->{
            try {
                var p=model.activeStageVizLayout().placementFor(screen.getId());
                var before=p.copy();int depth=model.undoDepth();
                setupView.setCamera(StageVizMath.lookAt("",new double[]{p.getXMm(),650,p.getZMm()},30,-25,5500));
                Component gl=(Component)field(setupView,"gl");
                double[] origin={p.getXMm(),p.getYMm(),p.getZMm()};
                double len=StageVizMath.gizmoLengthMm(setupView.getCamera(),origin);
                Point from=project(setupView,gl,new double[]{origin[0]+len*.8,origin[1],origin[2]});
                Point to=project(setupView,gl,new double[]{origin[0]+len*.8+650,origin[1],origin[2]});
                drag(gl,from,to);
                assertTrue(Math.abs(p.getXMm()-before.getXMm())>100,"Setup gizmo must move the screen");
                assertEquals(depth+1,model.undoDepth());
            }catch(Exception e){throw new RuntimeException(e);}
        });
        SwingUtilities.invokeAndWait(this::assertBothViews);
        SwingUtilities.invokeAndWait(()->{
            try {
                var p=model.activeStageVizLayout().placementFor(screen.getId());var before=p.copy();int depth=model.undoDepth();
                previewView.setCamera(StageVizMath.lookAt("",new double[]{p.getXMm(),650,p.getZMm()},25,-25,5500));
                Component gl=(Component)field(previewView,"gl");
                Point from=project(previewView,gl,new double[]{p.getXMm(),p.getYMm()+750,p.getZMm()+1});
                drag(gl,from,new Point(from.x+85,from.y+18));
                assertFalse(SceneSpace.samePose(before,p),"Preview drag must commit back into the shared space");
                assertEquals(depth+1,model.undoDepth());
            }catch(Exception e){throw new RuntimeException(e);}
        });
        SwingUtilities.invokeAndWait(this::assertBothViews);
        SwingUtilities.invokeAndWait(()->model.undo());
        SwingUtilities.invokeAndWait(this::assertBothViews);
    }
    @Test void hiddenSetupRebuildsOnReturnAndPositionOnlyChangesKeepItsTextureStamp() throws Exception {
        SwingUtilities.invokeAndWait(()->{
            var old=setupView.placementEdits().get(screen.getId());setup.setVisible(false);
            var moved=old.copy();moved.setXMm(old.getXMm()+900);
            model.moveSceneScreens(model.activeStageVizLayout(),Map.of(screen.getId(),moved));
            assertTrue(SceneSpace.samePose(old,setupView.placementEdits().get(screen.getId())),"Hidden view should defer rebuilding");
            setup.setVisible(true);
            var textures=new SceneTextureChanges();assertFalse(textures.changed(model,List.of(screen)).isEmpty());
            moved.setXMm(moved.getXMm()+500);model.moveSceneScreens(model.activeStageVizLayout(),Map.of(screen.getId(),moved));
            assertTrue(textures.changed(model,List.of(screen)).isEmpty(),"Moving must retain textures");
        });
        SwingUtilities.invokeAndWait(this::assertBothViews);
    }
}
