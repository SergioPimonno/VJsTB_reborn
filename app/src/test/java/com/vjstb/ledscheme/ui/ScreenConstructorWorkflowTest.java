package com.vjstb.ledscheme.ui;

import static org.junit.jupiter.api.Assertions.*;
import static com.vjstb.ledscheme.ui.FreeStructureEditorTest.*;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.vjstb.ledscheme.i18n.UiText;
import com.vjstb.ledscheme.model.*;
import com.vjstb.ledscheme.model.FreeStructure.*;
import com.vjstb.ledscheme.service.*;
import com.vjstb.ledscheme.service.stageviz.StageVizMath;
import com.vjstb.ledscheme.store.WorkspaceStore;
import java.awt.*;
import java.awt.event.*;
import java.awt.image.BufferedImage;
import java.nio.file.*;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;
import javax.imageio.ImageIO;
import javax.swing.*;
import javax.swing.tree.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/** Production entry workflow. Geometry/authoring component regressions remain in their own test classes. */
class ScreenConstructorWorkflowTest {
    @TempDir Path dir;
    private final String language=UiText.locale().getLanguage();
    @AfterEach void restore(){UiText.initialize(language);}
    private static final ObjectMapper JSON=new ObjectMapper();
    private AppModel fixture(){AppModel m=new AppModel(new WorkspaceStore(dir.resolve("workspace.json").toFile()));StructureStandalone.seed(m);return m;}
    private static void press(Container c,String name){AbstractButton b=(AbstractButton)named(c,name);assertNotNull(b,name);assertTrue(b.isEnabled(),name);assertTrue(b.isShowing(),name+" visible");b.doClick();}
    private static void drain(){SecondaryLoop loop=Toolkit.getDefaultToolkit().getSystemEventQueue().createSecondaryLoop();Timer timer=new Timer(200,e->loop.exit());timer.setRepeats(false);timer.start();loop.enter();}
    private static void selectRow(StructureWorkspacePanel w,int row){w.tree.setSelectionRow(row);}
    private static List<Assembly> assemblies(AppModel m){return List.copyOf(m.getCurrentScene().getFreeStructureAssemblies());}
    private static void escape(StructureWorkspacePanel w){w.editor.view.viewport().dispatchEvent(new KeyEvent(w.editor.view.viewport(),KeyEvent.KEY_PRESSED,System.currentTimeMillis(),0,KeyEvent.VK_ESCAPE,(char)27));w.getActionMap().get("cancel").actionPerformed(new ActionEvent(w,0,"cancel"));}
    static void capture(String name,ExperimentalStructureDialog dialog) throws Exception {
        drain();Container root=dialog.getContentPane();BufferedImage image=new BufferedImage(root.getWidth(),root.getHeight(),BufferedImage.TYPE_INT_RGB);
        Graphics2D g=image.createGraphics();root.paintAll(g);captureGl(root,root,g);g.dispose();
        Path out=Path.of(System.getProperty("ave31.artifacts"));Files.createDirectories(out);ImageIO.write(image,"png",out.resolve(name+".png").toFile());
    }
    private static void captureGl(Container parent,Container root,Graphics2D g){for(Component c:parent.getComponents())if(c.isShowing()){
        if(c instanceof com.jogamp.opengl.awt.GLJPanel gl){AtomicReference<BufferedImage> frame=new AtomicReference<>();
            var listener=new com.jogamp.opengl.GLEventListener(){public void init(com.jogamp.opengl.GLAutoDrawable d){}public void dispose(com.jogamp.opengl.GLAutoDrawable d){}public void reshape(com.jogamp.opengl.GLAutoDrawable d,int x,int y,int w,int h){}
                public void display(com.jogamp.opengl.GLAutoDrawable d){var read=new com.jogamp.opengl.util.awt.AWTGLReadBufferUtil(d.getGLProfile(),false);frame.set(read.readPixelsToBufferedImage(d.getGL(),true));read.dispose(d.getGL());}};
            gl.addGLEventListener(listener);try{gl.display();}finally{gl.removeGLEventListener(listener);}assertNotNull(frame.get());
            Point location=SwingUtilities.convertPoint(gl,0,0,root);g.drawImage(frame.get(),location.x,location.y,gl.getWidth(),gl.getHeight(),null);
            assertTrue(java.util.Arrays.stream(frame.get().getRGB(0,0,frame.get().getWidth(),frame.get().getHeight(),null,0,frame.get().getWidth())).distinct().count()>50);
        }else if(c instanceof Container box)captureGl(box,root,g);
    }}
    private static double[][] axis(StructureWorkspacePanel w,int axis,double delta){Pose p=w.towerWorldPose();double[] o={p.x(),p.y(),p.z()};double length=StageVizMath.gizmoLengthMm(w.editor.view.getCamera(),o);
        double[] a=o.clone();a[axis]+=length*.7;double[] b=a.clone();b[axis]+=delta;return new double[][]{w.editor.interaction.pixel(a),w.editor.interaction.pixel(b)};}

    @ParameterizedTest @ValueSource(strings={"ru","en"})
    void directTowerPickGizmoAndUndoPreserveLegacyUntilRelease(String lang) throws Exception {edt(()->{
        UiText.initialize(lang);AppModel m=fixture();Screen s=m.getCurrentScreen(),other=m.getCurrentScene().getScreens().get(1);
        var before=JSON.valueToTree(m.getCurrentScene());byte[] file=Files.readAllBytes(dir.resolve("workspace.json"));int depth=m.undoDepth();
        ExperimentalStructureDialog d=new ExperimentalStructureDialog(null,m);d.setVisible(true);d.validate();StructureWorkspacePanel w=d.workspace;var p=w.editor;
        try{drain();assertTrue(p.view.isAvailable());assertEquals(before,JSON.valueToTree(m.getCurrentScene()));assertEquals(depth,m.undoDepth());assertArrayEquals(file,Files.readAllBytes(dir.resolve("workspace.json")));
            assertNull(named(d,"layoutManual"));assertNull(named(d,"free3dParts"));assertTrue(w.tree.isShowing());
            // Ray-hit an actual narrow frame rail, no programmatic selection shortcut.
            var mesh=p.displayMeshes().stream().filter(x->x.ownerId().equals("tower:"+s.getId()+":0")).findFirst().orElseThrow();
            var face=mesh.faces().get(1);double[] centre=new double[3];for(int idx:face){var v=mesh.vertices().get(idx);centre[0]+=v.x()/face.size();centre[1]+=v.y()/face.size();centre[2]+=v.z()/face.size();}
            camera(p,Pose.of(centre[0],centre[1],centre[2],0,0,0));pointClick(p,Pose.of(centre[0],centre[1],centre[2],0,0,0));assertTrue(w.towerSelected());assertEquals(depth,m.undoDepth());
            assertTrue(w.tree.getSelectionPath().getLastPathComponent().toString().contains("1"));
            Pose original=w.towerWorldPose();camera(p,original);double[][] xy=axis(w,0,600);
            drag(p,xy[0],xy[1],false);assertEquals(before,JSON.valueToTree(m.getCurrentScene()),"gesture is a detached preview");
            assertEquals(depth,m.undoDepth());assertTrue(w.towerWorldPose().x()>original.x()+500);capture("tower-drag-"+lang,d);
            event(p,MouseEvent.MOUSE_RELEASED,xy[1],0,MouseEvent.BUTTON1);assertEquals(depth+1,m.undoDepth());assertTrue(s.isStructureManualLayout());
            assertEquals(before.path("screens").get(1),JSON.valueToTree(other));
            press(w,"structure.undo");assertEquals(before,JSON.valueToTree(m.getCurrentScene()));
            selectRow(w,1);camera(p,w.towerWorldPose());xy=axis(w,2,400);drag(p,xy[0],xy[1],false);escape(w);assertEquals(before,JSON.valueToTree(m.getCurrentScene()));assertEquals(depth,m.undoDepth());
            selectRow(w,1);press(w,"structure.rotate");camera(p,w.towerWorldPose());Pose origin=w.towerWorldPose();double r=StageVizMath.gizmoLengthMm(p.view.getCamera(),new double[]{origin.x(),origin.y(),origin.z()})*.8;
            double[] from=p.interaction.pixel(new double[]{origin.x()+Math.sin(.6)*r,origin.y(),origin.z()+Math.cos(.6)*r});double[] to=p.interaction.pixel(new double[]{origin.x()+Math.sin(1.1)*r,origin.y(),origin.z()+Math.cos(1.1)*r});
            drag(p,from,to,true);assertEquals(depth+1,m.undoDepth());assertTrue(Math.abs(s.towerPlacementOf(0).getYawDeg())>10);assertEquals(origin.x(),w.towerWorldPose().x(),.001);assertEquals(origin.z(),w.towerWorldPose().z(),.001);press(w,"structure.undo");assertEquals(before,JSON.valueToTree(m.getCurrentScene()));
            d.setSize(940,680);d.validate();capture("entry-narrow-"+lang,d);assertTrue(named(w,"structure.addTower").isShowing());assertTrue(named(w,"structure.addSymbol").isShowing());assertNull(named(w,"structure.applyPose"));assertTrue(named(w,"structure.pose0").isShowing());
        }finally{d.dispose();}
    });}

    @ParameterizedTest @ValueSource(strings={"ru","en"})
    void insertionPreviewCancelCommitAutoProposalAndReopen(String lang) throws Exception {edt(()->{
        UiText.initialize(lang);AppModel m=fixture();ExperimentalStructureDialog d=new ExperimentalStructureDialog(null,m);d.setVisible(true);d.validate();var w=d.workspace;var s=m.getCurrentScreen();
        try{var before=JSON.valueToTree(m.getCurrentScene());int depth=m.undoDepth();press(w,"structure.addSymbol");assertTrue(w.palette.isShowing());
            ((JTextField)named(w,"structure.symbolSearch")).setText("zz-no-match");assertEquals(0,w.palette.getModel().getSize());((JTextField)named(w,"structure.symbolSearch")).setText("");
            press(w,"structure.insertToScreen");assertTrue(w.inserting());assertFalse(w.insertionMeshes().isEmpty());assertEquals(before,JSON.valueToTree(m.getCurrentScene()));capture("insert-preview-"+lang,d);escape(w);assertFalse(w.inserting());assertEquals(depth,m.undoDepth());
            press(w,"structure.addSymbol");press(w,"structure.insertToScreen");
            w.moveInsertion(new double[]{800,1000,700,0,-1,0});event(w.editor,MouseEvent.MOUSE_PRESSED,new double[]{400,300},InputEvent.BUTTON1_DOWN_MASK,MouseEvent.BUTTON1);event(w.editor,MouseEvent.MOUSE_RELEASED,new double[]{400,300},0,MouseEvent.BUTTON1);
            assertFalse(w.inserting());assertEquals(depth+1,m.undoDepth());Assembly a=assemblies(m).getFirst();assertEquals(s.getId(),a.screenId());assertEquals(800,a.instances().getLast().pose().x());assertEquals(700,a.instances().getLast().pose().z());
            var symbolState=assemblies(m);var form=s.getScreenPath();var screenBefore=JSON.valueToTree(s);depth=m.undoDepth();press(w,"structure.arrangeOnce");
            ((JSpinner)named(w,"structure.autoCount")).setValue(3);assertEquals(screenBefore,JSON.valueToTree(s));assertFalse(((JButton)named(w,"structure.applyArrangement")).isEnabled());d.setSize(940,680);d.validate();capture("auto-preview-"+lang,d);assertTrue(named(w,"structure.autoCount").getHeight()<50);
            press(w,"structure.cancelArrangement");assertEquals(depth,m.undoDepth());assertEquals(screenBefore,JSON.valueToTree(s));
            press(w,"structure.arrangeOnce");((JSpinner)named(w,"structure.autoCount")).setValue(3);press(w,"structure.replaceTowers");press(w,"structure.applyArrangement");
            assertEquals(depth+1,m.undoDepth());assertEquals(3,s.getStructureTowerPlacements().size());assertEquals(symbolState,assemblies(m));assertEquals(form,s.getScreenPath());
            selectRow(w,1);((JTextField)named(w,"structure.pose0")).setText("1234");((JTextField)named(w,"structure.pose0")).postActionEvent();var poses=JSON.valueToTree(s.getStructureTowerPlacements());
            // Next ordinary selection and screen form action must not run auto again.
            selectRow(w,0);press(w,"structure.screenForm");d.validate();var path=(ScreenPathEditor)named(d,"structureScreenPathEditor");press(path,"splitPathSegment");press(path,"applyScreenPath");assertEquals(poses,JSON.valueToTree(s.getStructureTowerPlacements()));
            m.flushPendingSave();AppModel reopened=new AppModel(new WorkspaceStore(dir.resolve("workspace.json").toFile()));assertEquals(JSON.valueToTree(m.getCurrentScene()),JSON.valueToTree(reopened.getProjects().getFirst().getScenes().getFirst()));
            Files.copy(dir.resolve("workspace.json"),Path.of(System.getProperty("ave31.artifacts")).resolve("workspace-"+lang+".json"),StandardCopyOption.REPLACE_EXISTING);
            Scene copied=m.duplicateScene(m.getCurrentScene(),m.getCurrentProject(),"Copy");assertNotEquals(s.getId(),copied.getScreens().getFirst().getId());assertEquals(copied.getScreens().getFirst().getId(),copied.getFreeStructureAssemblies().getFirst().screenId());
        }finally{d.dispose();}
    });}

    @ParameterizedTest @ValueSource(strings={"ru","en"})
    void screenPropertiesCancelFormAndOverlappingScreensStayReachable(String lang) throws Exception {edt(()->{
        UiText.initialize(lang);AppModel m=fixture();Screen first=m.getCurrentScreen(),second=m.getCurrentScene().getScreens().get(1);second.setStructurePoseXMm(0);m.flushPendingSave();
        var before=JSON.valueToTree(m.getCurrentScene());int depth=m.undoDepth();ExperimentalStructureDialog d=new ExperimentalStructureDialog(null,m);d.setVisible(true);d.validate();var w=d.workspace;
        try{assertEquals(before,JSON.valueToTree(m.getCurrentScene()));assertEquals(depth,m.undoDepth());selectRow(w,4);assertEquals(second,m.getCurrentScreen());
            ((JTextField)named(w,"structure.pose0")).setText("7000");((JTextField)named(w,"structure.pose0")).postActionEvent();assertEquals(7000,second.getStructurePoseXMm());assertEquals(0,first.getStructurePoseXMm());assertEquals(depth+1,m.undoDepth());press(w,"structure.undo");
            selectRow(w,0);press(w,"structure.screenForm");d.validate();var path=(ScreenPathEditor)named(d,"structureScreenPathEditor");var table=(JTable)named(path,"screenPathPoints");((JComboBox<?>)named(path,"screenPathKind")).setSelectedIndex(2);
            table.getModel().setValueAt("300",1,2);table.getModel().setValueAt("3900",2,1);capture("form-draft-"+lang,d);
            path.getActionMap().get("undoDraft").actionPerformed(new ActionEvent(path,0,"undo"));path.getActionMap().get("undoDraft").actionPerformed(new ActionEvent(path,0,"undo"));assertEquals("0.0",table.getValueAt(1,2));
            press(d,"structure.formBack");assertEquals(before,JSON.valueToTree(m.getCurrentScene()));assertEquals(depth,m.undoDepth());
            press(w,"structure.screenForm");path=(ScreenPathEditor)named(d,"structureScreenPathEditor");press(path,"splitPathSegment");press(path,"applyScreenPath");assertNotNull(first.getScreenPath());press(w,"structure.undo");assertEquals(before,JSON.valueToTree(m.getCurrentScene()));
        }finally{d.dispose();}
    });}

    @Test void templateAuthoringIsDetachedAndReturnsWithoutRewritingInstances() throws Exception {edt(()->{
        AppModel m=fixture();var before=JSON.valueToTree(m.getCurrentScene());Template original=m.getFreeStructureTemplates().getFirst();ExperimentalStructureDialog d=new ExperimentalStructureDialog(null,m);d.setVisible(true);d.validate();var w=d.workspace;
        try{press(w,"structure.addSymbol");press(w,"structure.paletteEditTemplate");d.validate();var author=(FreeStructureEditorPanel)named(d,"structure.templateEditor");assertNotNull(author);assertTrue(author.isShowing());
            press(author,"constructor.part.box");assertEquals(before,JSON.valueToTree(m.getCurrentScene()));assertEquals(original,m.getFreeStructureTemplates().getFirst());
            capture("template-context",d);press(d,"structure.saveTemplateReturn");assertEquals(original.revision()+1,m.getFreeStructureTemplates().getFirst().revision());assertEquals(before,JSON.valueToTree(m.getCurrentScene()));assertTrue(w.tree.isShowing());
            assertEquals(original.sha256(),assemblies(m).getFirst().instances().getFirst().snapshotSha256());
            // Cancel a second authoring attempt; only the explicitly saved revision exists.
            Template saved=m.getFreeStructureTemplates().getFirst();press(w,"structure.paletteEditTemplate");author=(FreeStructureEditorPanel)named(d,"structure.templateEditor");press(author,"constructor.part.column");press(d,"structure.returnConstructor");assertEquals(saved,m.getFreeStructureTemplates().getFirst());assertEquals(before,JSON.valueToTree(m.getCurrentScene()));
        }finally{d.dispose();}
    });}

    @Test void ownedSymbolsUseExactScreenTransformAndMontageGeometry() throws Exception {edt(()->{
        AppModel m=fixture();Screen a=m.getCurrentScreen(),b=m.getCurrentScene().getScreens().get(1);Assembly assembly=assemblies(m).getFirst();
        var bBefore=JSON.valueToTree(b);int depth=m.undoDepth();m.setStructureScreenPose(a,7000,-2200,90,true,true);
        var expected=FreeStructureGeometry.evaluate(assembly,m.getCurrentScene()).worldMeshes();var block=new MontageDocument.Block();block.kind=MontageDocument.Kind.STRUCTURE_PREVIEW;block.screenId=a.getId();
        assertTrue(MontageSpatialRenderer.prepare(m,block).worldMeshes().containsAll(expected));assertEquals(bBefore,JSON.valueToTree(b));
        ExperimentalStructureDialog d=new ExperimentalStructureDialog(null,m);d.setVisible(true);d.validate();
        try{assertTrue(d.workspace.editor.displayMeshes().containsAll(expected));assertEquals(depth+1,m.undoDepth());m.undo();assertEquals(0,a.getStructurePoseXMm());
            Assembly extra=FreeStructureOps.add(Assembly.forScreen("Extra",a.getId()),m.getFreeStructureTemplates().getFirst(),Pose.of(1800,0,-2000,0,0,0));m.setFreeStructureAssembly(extra);
            assertTrue(d.workspace.editor.symbolMeshes().containsAll(FreeStructureGeometry.evaluate(extra,m.getCurrentScene()).worldMeshes()));
            m.selectScreen(b);assertTrue(d.workspace.editor.symbolMeshes().isEmpty());m.selectScreen(a);
            d.workspace.selectTower(0);var before=JSON.valueToTree(a);int n=StructureWorkspacePanel.placements(m,a).size();press(d.workspace,"structure.remove");assertEquals(n-1,StructureWorkspacePanel.placements(m,a).size());press(d.workspace,"structure.undo");assertEquals(before,JSON.valueToTree(a));
            press(d.workspace,"structure.addTower");assertEquals(n+1,StructureWorkspacePanel.placements(m,a).size());press(d.workspace,"structure.undo");assertEquals(before,JSON.valueToTree(a));
        }finally{d.dispose();}
    });}
}
