package com.vjstb.ledscheme.ui;

import com.vjstb.ledscheme.model.*;
import com.vjstb.ledscheme.service.*;
import com.vjstb.ledscheme.service.stageviz.StageVizMath;
import com.vjstb.ledscheme.store.WorkspaceStore;
import java.awt.*;
import java.awt.image.BufferedImage;
import java.nio.file.Path;
import javax.swing.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.io.TempDir;
import static org.junit.jupiter.api.Assertions.*;

/** The requested angle switch must affect the actual 3D preview, not only the form editor. */
class PrerigJointAnglesTest {
    @TempDir Path dir;
    private static <T extends Component>T component(Container root,Class<T> type,String name){
        for(var c:root.getComponents()){
            if(type.isInstance(c)&&(name==null||name.equals(c.getName())))return type.cast(c);
            if(c instanceof Container box){var found=component(box,type,name);if(found!=null)return found;}
        }return null;
    }
    @Test void previewToggleDrawsAnglesFromTopAndObliqueViewsAndDoesNotEditTheProject() throws Exception {
        Assumptions.assumeFalse(GraphicsEnvironment.isHeadless());
        SwingUtilities.invokeAndWait(()->{
            var model=new AppModel(new WorkspaceStore(dir.resolve("ws.json").toFile()));
            var type=new CabinetType();type.setName("Test");type.setWidthMm(500);type.setHeightMm(500);model.addCabinetType(type);
            model.selectProject(model.addProject("P"));model.selectScene(model.addScene("S"));
            model.selectScreen(model.addScreen("Preview",type.getId(),2,4,0,0));int undo=model.undoDepth();
            var panel=new Prerig3DPanel(model);
            try{
                var toggle=component(panel,JCheckBox.class,"showPreviewJointAngles");var view=component(panel,StageViz3DPanel.class,null);
                assertNotNull(toggle);assertFalse(toggle.isSelected());
                Assumptions.assumeTrue(view.isAvailable());
                for(double pitch:new double[]{-80,-30}){
                    var camera=StageVizMath.lookAt("",new double[]{1000,500,0},20,pitch,4000);
                    var hidden=view.renderImage(camera,800,600);toggle.doClick();assertTrue(view.isShowJointAngles());
                    var shown=view.renderImage(camera,800,600);
                    assertTrue(difference(hidden,shown)>200,"Joint labels must be rendered in the 3D view");
                    toggle.doClick();assertFalse(view.isShowJointAngles());
                    assertEquals(0,difference(hidden,view.renderImage(camera,800,600)));
                }
                assertEquals(undo,model.undoDepth());
            }finally{panel.dispose();}
        });
    }
    private int difference(BufferedImage a,BufferedImage b){int count=0;for(int y=0;y<a.getHeight();y++)for(int x=0;x<a.getWidth();x++)if(a.getRGB(x,y)!=b.getRGB(x,y))count++;return count;}
}
