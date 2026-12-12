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
        var screen=model.addScreen("Screen",type.getId(),2,8,0,0);model.selectScreen(screen);
        return new ScreenPathEditor(model,screen,ghost::set,()->{});
    }
    @Test void edgesAreEditableBezierPointsAreSeparateAndCoordinatesRoundToTenths() throws Exception {
        SwingUtilities.invokeAndWait(()->{
            var ghost=new AtomicReference<Screen>();var editor=editor(ghost);
            var table=(JTable)named(editor,"screenPathPoints");assertEquals(2,table.getRowCount());
            assertTrue(table.isCellEditable(0,1));assertTrue(table.isCellEditable(1,2));
            assertEquals(Boolean.class,table.getColumnClass(3));
            ((JComboBox<?>)named(editor,"screenPathKind")).setSelectedIndex(2);assertEquals(3,table.getRowCount());
            table.getModel().setValueAt("1000/3",1,1);table.getModel().setValueAt("500.6789",1,2);
            assertEquals("333.3",table.getValueAt(1,1));assertEquals("500.7",table.getValueAt(1,2));
            assertEquals(333.3,draft(editor).segments().getFirst().control1().x());
            ((JButton)named(editor,"addPathPoint")).doClick();assertEquals(4,table.getRowCount());
            table.setRowSelectionInterval(1,1);((JButton)named(editor,"removePathPoint")).doClick();assertEquals(3,table.getRowCount());
            assertFalse(((JButton)named(editor,"removePathPoint")).isEnabled());
            assertEquals("4000.0",table.getValueAt(2,1));
            assertEquals(4000,draft(editor).segments().getLast().end().x());
        });
    }
    @Test void pinsBlockTableAndMouseEditsAndUndoRestoresThePreviousPin() throws Exception {
        SwingUtilities.invokeAndWait(()->{
            var ghost=new AtomicReference<Screen>();var editor=editor(ghost);
            var table=(JTable)named(editor,"screenPathPoints");
            var plan=(ScreenPathPlan)named(editor,"screenPathPlan");plan.setSize(800,360);paint(plan);
            var original=ghost.get().getScreenPath();
            drag(plan,original.segments().getLast().end(),35,30);
            var moved=draft(editor);assertNotEquals(original.segments().getLast().end(),moved.segments().getLast().end());
            table.getModel().setValueAt(true,1,3);
            assertFalse(table.isCellEditable(1,1));assertTrue(table.isCellEditable(1,3));
            var pinned=draft(editor);
            table.getModel().setValueAt("8000",1,1);
            drag(plan,pinned.segments().getLast().end(),50,20);
            assertEquals(pinned,draft(editor));
            editor.getActionMap().get("undoDraft").actionPerformed(new ActionEvent(editor,0,"undo"));
            assertEquals(moved,draft(editor));assertTrue(table.isCellEditable(1,1));
            drag(plan,moved.start(),-20,-20);
            assertNotEquals(moved.start(),draft(editor).start());
            assertEquals(moved.segments(),draft(editor).segments());
        });
    }
    @Test void jointAngleToggleAddsActualAnglesToThePlanAndCanHideThem() throws Exception {
        SwingUtilities.invokeAndWait(()->{
            var editor=editor(new AtomicReference<>());var plan=(ScreenPathPlan)named(editor,"screenPathPlan");plan.setSize(800,360);
            var toggle=(JCheckBox)named(editor,"showPathJointAngles");assertFalse(toggle.isSelected());
            var before=paint(plan);toggle.doClick();var shown=paint(plan);assertTrue(toggle.isSelected());
            int difference=0;for(int y=0;y<before.getHeight();y++)for(int x=0;x<before.getWidth();x++)if(before.getRGB(x,y)!=shown.getRGB(x,y))difference++;
            assertTrue(difference>100,"Turning on actual joint angles must add visible labels");
            toggle.doClick();var hidden=paint(plan);
            for(int y=0;y<before.getHeight();y++)for(int x=0;x<before.getWidth();x++)assertEquals(before.getRGB(x,y),hidden.getRGB(x,y));
            assertEquals("0°",ScreenPathPlan.angleLabel(-0.00001));
            assertEquals("+15°",ScreenPathPlan.angleLabel(15));assertEquals("-15°",ScreenPathPlan.angleLabel(-15));
        });
    }
    private static void drag(ScreenPathPlan plan,ScreenPath.Point point,int dx,int dy){
        var origin=plan.worldAt(0,0);var unit=plan.worldAt(1,1);
        int x=(int)Math.round((point.x()-origin.x())/(unit.x()-origin.x()));
        int y=(int)Math.round((point.z()-origin.z())/(unit.z()-origin.z()));
        plan.dispatchEvent(new MouseEvent(plan,MouseEvent.MOUSE_PRESSED,1,InputEvent.BUTTON1_DOWN_MASK,x,y,1,false,MouseEvent.BUTTON1));
        plan.dispatchEvent(new MouseEvent(plan,MouseEvent.MOUSE_DRAGGED,2,InputEvent.BUTTON1_DOWN_MASK,x+dx,y+dy,0,false,MouseEvent.NOBUTTON));
        plan.dispatchEvent(new MouseEvent(plan,MouseEvent.MOUSE_RELEASED,3,0,x+dx,y+dy,1,false,MouseEvent.BUTTON1));
    }
    private static ScreenPath draft(ScreenPathEditor editor){
        try{var field=ScreenPathEditor.class.getDeclaredField("draft");field.setAccessible(true);return (ScreenPath)field.get(editor);}
        catch(ReflectiveOperationException e){throw new AssertionError(e);}
    }
    @Test void impossibleCoordinateStaysEditableButCannotBeAppliedAndUndoRecoversPreview() throws Exception {
        SwingUtilities.invokeAndWait(()->{
            var ghost=new AtomicReference<Screen>();var editor=editor(ghost);
            var table=(JTable)named(editor,"screenPathPoints");var apply=(JButton)named(editor,"applyScreenPath");
            var plan=(ScreenPathPlan)named(editor,"screenPathPlan");plan.setSize(800,360);
            savePreview(plan,"path-valid.png");
            assertTrue(apply.isEnabled());table.getModel().setValueAt("8000",1,1);
            assertEquals("8000.0",table.getValueAt(1,1));assertFalse(apply.isEnabled());assertNull(ghost.get());
            assertTrue(((JLabel)named(editor,"screenPathStatus")).getText().contains("4000"));
            savePreview(plan,"path-conflict.png");
            editor.getActionMap().get("undoDraft").actionPerformed(new ActionEvent(editor,0,"undo"));
            assertEquals("4000.0",table.getValueAt(1,1));assertTrue(apply.isEnabled());assertNotNull(ghost.get());
        });
    }
    @Test void splittingSharesThePinnedSeamAndUndoRestoresTheWholeSegment() throws Exception {
        SwingUtilities.invokeAndWait(()->{
            var editor=editor(new AtomicReference<>());
            var before=draft(editor);
            ((JButton)named(editor,"splitPathSegment")).doClick();
            var split=draft(editor);assertEquals(2,split.segments().size());
            var list=(JList<?>)named(editor,"screenPathSegments");list.setSelectedIndex(0);
            var table=(JTable)named(editor,"screenPathPoints");
            table.getModel().setValueAt(true,1,3);
            list.setSelectedIndex(1);
            assertEquals("2000.0",table.getValueAt(0,1));
            assertEquals(true,table.getValueAt(0,3));assertFalse(table.isCellEditable(0,1));
            assertFalse(((JButton)named(editor,"removePathSegment")).isEnabled());
            editor.getActionMap().get("undoDraft").actionPerformed(new ActionEvent(editor,0,"undo"));
            assertEquals(split,draft(editor));
            editor.getActionMap().get("undoDraft").actionPerformed(new ActionEvent(editor,0,"undo"));
            assertEquals(before,draft(editor));
        });
    }
    private static void savePreview(JComponent component,String file){
        String artifacts=System.getProperty("ave31.artifacts");if(artifacts==null)return;
        try{var folder=Path.of(artifacts);java.nio.file.Files.createDirectories(folder);
            javax.imageio.ImageIO.write(paint(component),"png",folder.resolve(file).toFile());
        }catch(java.io.IOException e){throw new AssertionError(e);}
    }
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
    private static BufferedImage paint(JComponent c){var image=new BufferedImage(c.getWidth(),c.getHeight(),BufferedImage.TYPE_INT_ARGB);var g=image.createGraphics();try{c.paint(g);}finally{g.dispose();}return image;}
}
