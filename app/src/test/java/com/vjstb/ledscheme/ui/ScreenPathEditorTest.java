package com.vjstb.ledscheme.ui;

import com.vjstb.ledscheme.model.*;
import com.vjstb.ledscheme.service.*;
import com.vjstb.ledscheme.store.WorkspaceStore;
import java.awt.*;
import java.awt.event.*;
import java.awt.image.BufferedImage;
import java.nio.file.Path;
import java.util.concurrent.atomic.AtomicReference;
import javax.swing.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import static org.junit.jupiter.api.Assertions.*;

/** User regression: viewport jumping after point edits, unlabeled/detached edges and excess coordinate precision. */
class ScreenPathEditorTest {
    @TempDir Path dir;
    private static Component named(Container root,String name){
        for(Component c:root.getComponents()){if(name.equals(c.getName()))return c;if(c instanceof Container box){var found=named(box,name);if(found!=null)return found;}}return null;
    }
    private ScreenPathEditor editor(AtomicReference<Screen> ghost){
        var model=new AppModel(new WorkspaceStore(dir.resolve("ws.json").toFile()));
        var type=new CabinetType();type.setName("Rauss");type.setWidthMm(500);type.setHeightMm(500);type.setMaxConcaveAngleDeg(15.0);type.setMaxConvexAngleDeg(15.0);
        model.addCabinetType(type);model.selectProject(model.addProject("P"));model.selectScene(model.addScene("S"));
        var screen=model.addScreen("Screen",type.getId(),8,2,0,0);model.selectScreen(screen);
        return new ScreenPathEditor(model,screen,ghost::set,()->{});
    }
    @Test void lineHasTwoLockedEdgesBezierPointsAreSeparateAndCoordinatesRoundToTenths() throws Exception {
        SwingUtilities.invokeAndWait(()->{
            var ghost=new AtomicReference<Screen>();var editor=editor(ghost);
            var table=(JTable)named(editor,"screenPathPoints");assertEquals(2,table.getRowCount());
            assertFalse(table.isCellEditable(0,1));assertFalse(table.isCellEditable(1,2));
            ((JComboBox<?>)named(editor,"screenPathKind")).setSelectedIndex(2);assertEquals(3,table.getRowCount());
            table.getModel().setValueAt("1000/3",1,1);table.getModel().setValueAt("500.6789",1,2);
            assertEquals("333.3",table.getValueAt(1,1));assertEquals("500.7",table.getValueAt(1,2));
            assertEquals(333.3,ghost.get().getScreenPath().segments().getFirst().control1().x());
            ((JButton)named(editor,"addPathPoint")).doClick();assertEquals(4,table.getRowCount());
            table.setRowSelectionInterval(1,1);((JButton)named(editor,"removePathPoint")).doClick();assertEquals(3,table.getRowCount());
            assertFalse(((JButton)named(editor,"removePathPoint")).isEnabled());
            var fit=ScreenGeometryLayout.poses(ghost.get(),newType(),null);
            var last=fit.getLast().at(250);
            assertEquals(String.format(java.util.Locale.ROOT,"%.1f",last.x()),table.getValueAt(2,1));
        });
    }
    private CabinetType newType(){var type=new CabinetType();type.setWidthMm(500);type.setHeightMm(500);return type;}
    @Test void panZoomAndEditingKeepTheViewportUntilExplicitFit() throws Exception {
        SwingUtilities.invokeAndWait(()->{
            var editor=editor(new AtomicReference<>());var plan=(ScreenPathPlan)named(editor,"screenPathPlan");plan.setSize(800,360);paint(plan);
            var initial=plan.worldAt(400,180);
            plan.dispatchEvent(new MouseEvent(plan,MouseEvent.MOUSE_PRESSED,1,InputEvent.BUTTON2_DOWN_MASK,400,180,1,false,MouseEvent.BUTTON2));
            plan.dispatchEvent(new MouseEvent(plan,MouseEvent.MOUSE_DRAGGED,2,InputEvent.BUTTON2_DOWN_MASK,500,210,0,false,MouseEvent.NOBUTTON));
            plan.dispatchEvent(new MouseEvent(plan,MouseEvent.MOUSE_RELEASED,3,0,500,210,1,false,MouseEvent.BUTTON2));
            assertEquals(initial,plan.worldAt(500,210));
            var anchor=plan.worldAt(310,120);
            plan.dispatchEvent(new MouseWheelEvent(plan,MouseEvent.MOUSE_WHEEL,4,0,310,120,0,false,MouseWheelEvent.WHEEL_UNIT_SCROLL,1,-3));
            assertEquals(anchor.x(),plan.worldAt(310,120).x(),1e-8);assertEquals(anchor.z(),plan.worldAt(310,120).z(),1e-8);
            var before=plan.worldAt(0,0);((JComboBox<?>)named(editor,"screenPathKind")).setSelectedIndex(2);
            ((JTable)named(editor,"screenPathPoints")).getModel().setValueAt("10000",1,2);paint(plan);
            assertEquals(before,plan.worldAt(0,0));plan.frameAll();assertNotEquals(before,plan.worldAt(0,0));
        });
    }
    private static void paint(JComponent c){var image=new BufferedImage(c.getWidth(),c.getHeight(),BufferedImage.TYPE_INT_ARGB);var g=image.createGraphics();try{c.paint(g);}finally{g.dispose();}}
}
