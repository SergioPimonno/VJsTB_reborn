package com.vjstb.ledscheme.ui;

import static org.junit.jupiter.api.Assertions.*;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.vjstb.ledscheme.i18n.UiText;
import com.vjstb.ledscheme.model.*;
import com.vjstb.ledscheme.model.FreeStructure.*;
import com.vjstb.ledscheme.service.*;
import com.vjstb.ledscheme.service.stageviz.StageVizMath;
import com.vjstb.ledscheme.settings.*;
import com.vjstb.ledscheme.store.WorkspaceStore;
import java.awt.*;
import java.awt.event.*;
import java.awt.image.BufferedImage;
import java.nio.file.*;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;
import javax.imageio.ImageIO;
import javax.swing.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

class FreeStructureEditorTest {
    @org.junit.jupiter.api.AfterEach
    void restoreLanguage() { UiText.initialize(previousLanguage); }

    private final String previousLanguage = UiText.locale().getLanguage();

    @TempDir Path dir;
    private static final ObjectMapper JSON=new ObjectMapper();
    private static Connector joint(String id,Pose p){return new Connector(id,id,"fixture/flange",p);}
    private static List<Template> templates(){return List.of(
        new Template("plate",1,"Plate",List.of(new PhysicalPart("Plate",800,600,50,0,0,0,null)),
            List.of(joint("top",Pose.of(120,50,-60,30,-10,20)))),
        new Template("truss",1,"Truss",List.of(new PhysicalPart("A",40,40,1800,-140,-140,0,null),
            new PhysicalPart("B",40,40,1800,140,-140,0,null),new PhysicalPart("C",40,40,1800,-140,140,0,null),
            new PhysicalPart("D",40,40,1800,140,140,0,null),new PhysicalPart("End",320,320,40,0,0,1760,null)),
            List.of(joint("bottom",Pose.of(-25,0,30,-20,15,90)),joint("top",Pose.of(0,1800,0,70,30,-15)))),
        new Template("flat",1,"Flat support",List.of(new PhysicalPart("Flat",30,250,1800,0,0,40,null),new PhysicalPart("Foot",400,400,40,0,0,0,null)),
            List.of(joint("side",Pose.of(20,900,60,10,-35,25)))));}
    private AppModel model(){AppModel m=new AppModel(new WorkspaceStore(dir.resolve("workspace.json").toFile()));
        m.selectProject(m.addProject("Fixture"));m.selectScene(m.addScene("Mixed scene"));templates().forEach(m::saveFreeStructureTemplate);return m;}
    private static JDialog host(FreeStructureEditorPanel p){JDialog d=new JDialog();d.setContentPane(p);d.setSize(1280,850);d.setLocation(10,10);d.setVisible(true);d.validate();
        assertTrue(p.view.isAvailable(),"real OpenGL is required for this interactive acceptance check");
        ((com.jogamp.opengl.awt.GLJPanel)p.view.viewport()).display();return d;}
    static Component named(Container c,String name){for(Component x:c instanceof JMenu menu?menu.getMenuComponents():c.getComponents()){if(name.equals(x.getName()))return x;if(x instanceof Container n){Component found=named(n,name);if(found!=null)return found;}}return null;}
    static void click(Container p,String key){JButton b=(JButton)named(p,"free3d."+key);assertNotNull(b,key);assertTrue(b.isEnabled(),key);b.doClick();}
    @SuppressWarnings("unchecked") static <T> JComboBox<T> combo(Container p,String key){return (JComboBox<T>)named(p,"free3d"+key);}
    static void value(Container p,int index,String text){((JTextField)named(p,"free3dValue"+index)).setText(text);}
    static void part(FreeStructureEditorPanel p,int index){((JList<?>)named(p,"free3dParts")).setSelectedIndex(index);}
    private static Assembly assembly(AppModel m){return m.getCurrentScene().getFreeStructureAssemblies().getFirst();}
    private static void aligned(Assembly a){FreeStructureOps.validate(a);for(Joint j:a.joints())assertTrue(FreeStructureOps.coincident(
        FreeStructureOps.worldConnector(a.instance(j.aInstanceId()),j.aConnectorId()),FreeStructureOps.worldConnector(a.instance(j.bInstanceId()),j.bConnectorId())));}
    private static void add(FreeStructureEditorPanel p,int index){combo(p,"Templates").setSelectedIndex(index);click(p,"addPart");}
    private static void chooseConnector(FreeStructureEditorPanel p,String id){JComboBox<Connector> c=combo(p,"Connectors");for(int k=0;k<c.getItemCount();k++)if(c.getItemAt(k).connectorId().equals(id)){c.setSelectedIndex(k);return;}fail("connector "+id);}
    static void event(FreeStructureEditorPanel p,int type,double[] pixel,int modifiers,int button){p.view.viewport().dispatchEvent(new MouseEvent(p.view.viewport(),type,System.currentTimeMillis(),modifiers,(int)Math.round(pixel[0]),(int)Math.round(pixel[1]),1,false,button));}
    static void pointClick(FreeStructureEditorPanel p,Pose pose){double[] xy=p.interaction.pixel(new double[]{pose.x(),pose.y(),pose.z()});
        event(p,MouseEvent.MOUSE_PRESSED,xy,InputEvent.BUTTON1_DOWN_MASK,MouseEvent.BUTTON1);event(p,MouseEvent.MOUSE_RELEASED,xy,0,MouseEvent.BUTTON1);}
    static void drag(FreeStructureEditorPanel p,double[] from,double[] to,boolean finish){
        event(p,MouseEvent.MOUSE_PRESSED,from,InputEvent.BUTTON1_DOWN_MASK,MouseEvent.BUTTON1);
        event(p,MouseEvent.MOUSE_DRAGGED,new double[]{(from[0]+to[0])/2,(from[1]+to[1])/2},InputEvent.BUTTON1_DOWN_MASK,MouseEvent.NOBUTTON);
        event(p,MouseEvent.MOUSE_DRAGGED,to,InputEvent.BUTTON1_DOWN_MASK,MouseEvent.NOBUTTON);
        if(finish)event(p,MouseEvent.MOUSE_RELEASED,to,0,MouseEvent.BUTTON1);
    }
    static void camera(FreeStructureEditorPanel p,Pose pose){p.view.setCamera(StageVizMath.lookAt("Fixture",new double[]{pose.x(),pose.y(),pose.z()},-35,-25,5500));}
    static double[][] axisPixels(FreeStructureEditorPanel p,int axis,double delta){Pose pose=p.assembly().instance(p.selectedId()).pose();double[] o={pose.x(),pose.y(),pose.z()};
        double len=StageVizMath.gizmoLengthMm(p.view.getCamera(),o);double[] a=o.clone();a[axis]+=len*.7;double[] b=a.clone();b[axis]+=delta;
        return new double[][]{p.interaction.pixel(a),p.interaction.pixel(b)};}
    static void save(String name,FreeStructureEditorPanel p) throws Exception {
        // Let normal peer/layout/paint events run; the scenario itself executes on the EDT.
        SecondaryLoop loop=Toolkit.getDefaultToolkit().getSystemEventQueue().createSecondaryLoop();
        Timer ready=new Timer(200,e->loop.exit());ready.setRepeats(false);ready.start();loop.enter();
        p.paintImmediately(0,0,p.getWidth(),p.getHeight());
        // Capture the actual live GL framebuffer after the shared renderer, not the desktop compositor.
        var gl=(com.jogamp.opengl.awt.GLJPanel)p.view.viewport();AtomicReference<BufferedImage> frame=new AtomicReference<>();
        var capture=new com.jogamp.opengl.GLEventListener(){
            public void init(com.jogamp.opengl.GLAutoDrawable d) { }
            public void dispose(com.jogamp.opengl.GLAutoDrawable d) { }
            public void reshape(com.jogamp.opengl.GLAutoDrawable d,int x,int y,int w,int h) { }
            public void display(com.jogamp.opengl.GLAutoDrawable d){var read=new com.jogamp.opengl.util.awt.AWTGLReadBufferUtil(d.getGLProfile(),false);
                frame.set(read.readPixelsToBufferedImage(d.getGL(),true));read.dispose(d.getGL());}
        };gl.addGLEventListener(capture);try{gl.display();}finally{gl.removeGLEventListener(capture);}
        BufferedImage live=frame.get();assertNotNull(live);
        BufferedImage image=new BufferedImage(p.getWidth(),p.getHeight(),BufferedImage.TYPE_INT_RGB);
        var graphics=image.createGraphics();p.paintAll(graphics);Point loc=SwingUtilities.convertPoint(gl,0,0,p);
        graphics.drawImage(live,loc.x,loc.y,gl.getWidth(),gl.getHeight(),null);graphics.dispose();
        Path root=Path.of(System.getProperty("ave31.artifacts"));Files.createDirectories(root);ImageIO.write(image,"png",root.resolve(name+".png").toFile());
        ImageIO.write(p.view.renderImage(p.view.getCamera(),900,650),"png",root.resolve(name+"-geometry.png").toFile());
        long colours=java.util.Arrays.stream(live.getRGB(0,0,live.getWidth(),live.getHeight(),null,0,live.getWidth())).distinct().count();
        assertTrue(colours>100,"live GL contains geometry, markers and handles; colours="+colours);
    }
    @FunctionalInterface interface Work {void run() throws Exception;}
    static void edt(Work work) throws Exception {AtomicReference<Throwable> error=new AtomicReference<>();SwingUtilities.invokeAndWait(()->{try{work.run();}catch(Throwable e){error.set(e);}});
        if(error.get()!=null)throw new AssertionError(error.get());}

    @ParameterizedTest @ValueSource(strings={"ru","en"})
    void realControlsBuildMixedAssemblyAndPreserveSnapshotsUndoSaveAndSceneCopy(String language) throws Exception {edt(()->{
        UiText.initialize(language);AppModel m=model();FreeStructureEditorPanel p=new FreeStructureEditorPanel(m);JDialog d=host(p);
        try{
            assertTrue(m.getCurrentScene().getFreeStructureAssemblies().isEmpty(),"opening must not create data");
            add(p,0);String plate=assembly(m).instances().getFirst().id();
            value(p,0,"350.125");value(p,1,"-20");value(p,2,"700");value(p,3,"37");value(p,4,"18");value(p,5,"-23");click(p,"applyPose");
            Pose platePose=assembly(m).instance(plate).pose();assertTrue(FreeStructureOps.coincident(platePose,Pose.of(350.125,-20,700,37,18,-23)));
            pointClick(p,FreeStructureOps.worldConnector(assembly(m).instance(plate),"top"));assertEquals("top",p.connectorId());click(p,"anchor");
            add(p,1);String truss=assembly(m).instances().get(1).id();chooseConnector(p,"bottom");
            assertNotNull(combo(p,"Targets").getSelectedItem(),"explicit fixed point is preserved");click(p,"connect");aligned(assembly(m));assertEquals(1,assembly(m).joints().size());
            chooseConnector(p,"top");click(p,"anchor");add(p,2);click(p,"connect");aligned(assembly(m));
            assertEquals(2,assembly(m).joints().size());assertEquals(8,p.geometry().worldMeshes().size());
            assertEquals(2,p.interaction.markers().size(),"each real joined pair has one visible label");
            assertTrue(p.interaction.markers().stream().allMatch(marker->marker.label().contains("[=]")));
            part(p,1);Assembly before=assembly(m);int depth=m.undoDepth();value(p,0,"1234.56789");value(p,1,"456.75");value(p,2,"-82.125");click(p,"applyPose");
            assertEquals(1234.56789,assembly(m).instance(truss).pose().x(),1e-8);aligned(assembly(m));assertEquals(depth+1,m.undoDepth());
            assertEquals(before.instance(truss).pose().qx(),assembly(m).instance(truss).pose().qx(),1e-14,"translation keeps exact orientation");
            click(p,"undo");assertEquals(JSON.valueToTree(before),JSON.valueToTree(assembly(m)));
            int count=assembly(m).instances().size();click(p,"copy");assertEquals(count+1,assembly(m).instances().size());assertEquals(2,assembly(m).joints().size());
            click(p,"remove");assertEquals(count,assembly(m).instances().size());click(p,"undo");assertEquals(count+1,assembly(m).instances().size());click(p,"undo");
            part(p,1);chooseConnector(p,"bottom");click(p,"disconnect");assertEquals(1,assembly(m).joints().size());click(p,"undo");aligned(assembly(m));
            part(p,1);chooseConnector(p,"bottom");click(p,"frameAll");save("mixed-"+language,p);
            if(language.equals("en")){d.setSize(1000,700);d.validate();save("compact-en",p);}
            String snapshot=JSON.writeValueAsString(assembly(m));Scene original=m.getCurrentScene();
            Scene copied=m.duplicateScene(original,m.getCurrentProject(),"Copy");m.selectScene(copied);assertNotEquals(assembly(m).id(),original.getFreeStructureAssemblies().getFirst().id());
            assertEquals(3,((JList<?>)named(p,"free3dParts")).getModel().getSize());aligned(assembly(m));m.selectScene(original);
            assertEquals(snapshot,JSON.writeValueAsString(assembly(m)));
            AppModel reopened=new AppModel(new WorkspaceStore(dir.resolve("workspace.json").toFile()));reopened.selectProject(reopened.getProjects().getFirst());reopened.selectScene(reopened.getCurrentProject().getScenes().getFirst());
            assertEquals(snapshot,JSON.writeValueAsString(assembly(reopened)));aligned(assembly(reopened));
            var old=m.getFreeStructureTemplates().getFirst();m.deleteFreeStructureTemplate(old.templateId());assertEquals(snapshot,JSON.writeValueAsString(assembly(m)));
        }finally{p.dispose();d.dispose();}
    });}

    @ParameterizedTest @CsvSource({"0,false","1,false","2,false","0,true","1,true","2,true"})
    void xyzGizmosCommitOneUndoForWholeComponent(int axis,boolean rotation) throws Exception {edt(()->{
        AppModel m=model();Assembly a=FreeStructureOps.add(FreeStructureOps.add(Assembly.empty("Gizmo"),templates().get(0),Pose.IDENTITY),templates().get(1),Pose.IDENTITY);
        a=FreeStructureOps.connect(a,a.instances().get(0).id(),"top",a.instances().get(1).id(),"bottom");m.setFreeStructureAssembly(a);
        FreeStructureEditorPanel p=new FreeStructureEditorPanel(m);JDialog d=host(p);
        try{part(p,0);camera(p,a.instances().getFirst().pose());int depth=m.undoDepth();Assembly before=assembly(m);double[][] points;
            if(rotation){((JToggleButton)named(p,"free3d.rotate")).doClick();double[] origin={0,0,0};double radius=StageVizMath.gizmoLengthMm(p.view.getCamera(),origin)*.8;
                double[] from=origin.clone(),to=origin.clone();double angle=.6;
                from[(axis+1)%3]=Math.cos(angle)*radius;from[(axis+2)%3]=Math.sin(angle)*radius;
                to[(axis+1)%3]=Math.cos(angle+.5)*radius;to[(axis+2)%3]=Math.sin(angle+.5)*radius;
                points=new double[][]{p.interaction.pixel(from),p.interaction.pixel(to)};
            }else points=axisPixels(p,axis,320);
            drag(p,points[0],points[1],false);assertSame(before,assembly(m),"drag is preview only");assertEquals(depth,m.undoDepth());
            assertNotEquals(JSON.valueToTree(before),JSON.valueToTree(p.assembly()),"visible preview must move");
            event(p,MouseEvent.MOUSE_RELEASED,points[1],0,MouseEvent.BUTTON1);assertEquals(depth+1,m.undoDepth());aligned(assembly(m));
            Pose moved=assembly(m).instances().getFirst().pose();assertFalse(FreeStructureOps.coincident(before.instances().getFirst().pose(),moved));
            if(!rotation){double[] xyz={moved.x(),moved.y(),moved.z()};assertEquals(320,xyz[axis],20);for(int k=0;k<3;k++)if(k!=axis)assertEquals(0,xyz[k],1e-8);}
            else {double[] q={moved.qx(),moved.qy(),moved.qz()};assertTrue(Math.abs(q[axis])>.1);for(int k=0;k<3;k++)if(k!=axis)assertEquals(0,q[k],1e-7);}
            if(axis==1 && rotation)save("rotation-gizmo",p);
            click(p,"undo");assertEquals(JSON.valueToTree(before),JSON.valueToTree(assembly(m)));
        }finally{p.dispose();d.dispose();}
    });}

    @Test void cancelledOrStaleGestureCannotWriteIntoAnotherSceneAndCameraNavigationDoesNotEdit() throws Exception {edt(()->{
        AppModel m=model();m.setFreeStructureAssembly(FreeStructureOps.add(Assembly.empty("A"),templates().getFirst(),Pose.IDENTITY));
        FreeStructureEditorPanel p=new FreeStructureEditorPanel(m);JDialog d=host(p);
        try{part(p,0);camera(p,Pose.IDENTITY);Assembly before=assembly(m);int depth=m.undoDepth();double[][] xy=axisPixels(p,0,400);
            drag(p,xy[0],xy[1],false);p.getActionMap().get("cancelGesture").actionPerformed(new ActionEvent(p,0,"escape"));
            event(p,MouseEvent.MOUSE_RELEASED,xy[1],0,MouseEvent.BUTTON1);assertSame(before,assembly(m));assertEquals(depth,m.undoDepth());
            drag(p,xy[0],xy[1],false);Scene old=m.getCurrentScene(),other=m.addScene("Other");m.selectScene(other);
            event(p,MouseEvent.MOUSE_RELEASED,xy[1],0,MouseEvent.BUTTON1);assertTrue(other.getFreeStructureAssemblies().isEmpty());assertSame(before,old.getFreeStructureAssemblies().getFirst());
            assertEquals(0,((JList<?>)named(p,"free3dParts")).getModel().getSize());m.selectScene(old);part(p,0);camera(p,Pose.IDENTITY);
            var camera=p.view.getCamera();double[] from={400,300},to={450,330};
            event(p,MouseEvent.MOUSE_PRESSED,from,InputEvent.ALT_DOWN_MASK|InputEvent.BUTTON1_DOWN_MASK,MouseEvent.BUTTON1);
            event(p,MouseEvent.MOUSE_DRAGGED,to,InputEvent.ALT_DOWN_MASK|InputEvent.BUTTON1_DOWN_MASK,MouseEvent.NOBUTTON);
            event(p,MouseEvent.MOUSE_RELEASED,to,InputEvent.ALT_DOWN_MASK,MouseEvent.BUTTON1);
            assertNotEquals(camera.getYawDeg(),p.view.getCamera().getYawDeg());assertSame(before,assembly(m));assertEquals(0,m.undoDepth());
            value(p,0,"NaN");click(p,"applyPose");assertSame(before,assembly(m));assertFalse(((JLabel)named(p,"free3dStatus")).getText().isBlank());
        }finally{p.dispose();d.dispose();}
    });}

    @ParameterizedTest @ValueSource(strings={"ru","en"})
    void experimentalHostOpensRealModelessEditorWithoutChangingLegacyOrAutomaticLayout(String language) throws Exception {edt(()->{
        UiText.initialize(language);
        AppModel m=model();CabinetType type=new CabinetType();type.setName("Existing cabinet");type.setWidthMm(500);type.setHeightMm(500);type.setResolutionWidth(128);type.setResolutionHeight(128);type.setWeightKg(10);type=m.addCabinetType(type);
        Screen screen=m.addScreen("Automatic",type.getId(),3,8,0,0,ScreenMountType.STRUCTURE);m.selectScreen(screen);
        m.updateScreenStructure(screen,1500,2,3,2,1,500,.6,null,null,null,0,null,ScreenCurveType.FLAT,10000,false,600,2);
        var before=JSON.valueToTree(screen);var result=StructureCalc.compute(screen,type,m.getWorkspace());byte[] file=Files.readAllBytes(dir.resolve("workspace.json"));
        var settings=new SettingsManager(new SettingsStore(dir.resolve("settings.json").toFile()));
        MainMenuBar menu=new MainMenuBar(null,m,settings,()->{});
        assertNull(named(menu,"freeStructureEditor"));assertNull(named(menu,"freeStructureLibrary"));
        assertNull(named(new Structure3DControlsPanel(m),"structureFreeEditor"));
        ExperimentalStructureDialog dialog=new ExperimentalStructureDialog(null,m);
        dialog.setVisible(true);dialog.validate();
        try{assertFalse(dialog.isModal());StructureWorkspacePanel workspace=(StructureWorkspacePanel)dialog.getContentPane();
            assertTrue(workspace.tree.isShowing(),"one selection tree on entry");
            FreeStructureEditorPanel p=workspace.editor;assertTrue(p.view.isAvailable());assertArrayEquals(file,Files.readAllBytes(dir.resolve("workspace.json")));
            workspace.beginInsertion(m.getFreeStructureTemplates().getFirst());workspace.confirmInsertion();assertEquals(before,JSON.valueToTree(screen));assertEquals(result,StructureCalc.compute(screen,type,m.getWorkspace()));Assembly free=assembly(m);
            Structure3DControlsPanel controls=new Structure3DControlsPanel(m);controls.gapValue().setValue(731);
            assertEquals(free,assembly(m));m.undo();assertEquals(before,JSON.valueToTree(screen));assertEquals(free,assembly(m));
        }finally{dialog.dispose();}
    });}

    @Test void legacyMissingFieldsOpensUnchangedAndMeshesCanBePickedAndDraggedInViewPlane() throws Exception {edt(()->{
        Path legacy=dir.resolve("legacy.json");Files.writeString(legacy,"{\"projects\":[{\"id\":\"old-p\",\"name\":\"Legacy\",\"scenes\":[{\"id\":\"old-s\",\"name\":\"Old scene\",\"screens\":[]}]}]}");
        AppModel m=new AppModel(new WorkspaceStore(legacy.toFile()));m.selectProject(m.getProjects().getFirst());m.selectScene(m.getCurrentProject().getScenes().getFirst());
        byte[] beforeFile=Files.readAllBytes(legacy);FreeStructureEditorPanel p=new FreeStructureEditorPanel(m);JDialog d=host(p);
        try{assertArrayEquals(beforeFile,Files.readAllBytes(legacy));assertTrue(m.getCurrentScene().getFreeStructureAssemblies().isEmpty());
            Template block=new Template("pick",1,"Pick fixture",List.of(new PhysicalPart("Box",1000,600,500,0,0,0,null)),List.of());
            Assembly a=FreeStructureOps.add(Assembly.empty("Pick"),block,Pose.IDENTITY);m.setFreeStructureAssembly(a);
            camera(p,Pose.of(0,250,0,0,0,0));assertNull(p.selectedId());
            double[] from=p.interaction.pixel(new double[]{0,250,300});double[] to={from[0]+35,from[1]-20};int depth=m.undoDepth();
            drag(p,from,to,false);assertEquals(a.instances().getFirst().id(),p.selectedId(),"mesh face is picked without the list");
            assertSame(a,assembly(m));assertNotEquals(JSON.valueToTree(a),JSON.valueToTree(p.assembly()));
            event(p,MouseEvent.MOUSE_RELEASED,to,0,MouseEvent.BUTTON1);assertEquals(depth+1,m.undoDepth());
            assertFalse(FreeStructureOps.coincident(Pose.IDENTITY,assembly(m).instances().getFirst().pose()));click(p,"undo");
            assertEquals(JSON.valueToTree(a),JSON.valueToTree(assembly(m)));
            // Clicking without motion is selection only, not a new undo transaction.
            p.select(null,null);depth=m.undoDepth();event(p,MouseEvent.MOUSE_PRESSED,from,InputEvent.BUTTON1_DOWN_MASK,MouseEvent.BUTTON1);
            event(p,MouseEvent.MOUSE_RELEASED,from,0,MouseEvent.BUTTON1);assertEquals(depth,m.undoDepth());
        }finally{p.dispose();d.dispose();}
    });}
}
