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
import java.nio.file.*;
import java.util.List;
import javax.swing.*;
import javax.imageio.ImageIO;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class UnifiedStructureWorkflowTest {
    @TempDir Path dir;
    private final String language=UiText.locale().getLanguage();
    @AfterEach void restore(){UiText.initialize(language);}
    private static final ObjectMapper JSON=new ObjectMapper();
    private AppModel fixture(){
        AppModel m=new AppModel(new WorkspaceStore(dir.resolve("workspace.json").toFile()));
        m.selectProject(m.addProject("Unified constructor"));m.selectScene(m.addScene("Blocks and towers"));
        CabinetType t=new CabinetType();t.setName("500x500");t.setWidthMm(500);t.setHeightMm(500);t.setDepthMm(100d);t.setResolutionWidth(128);t.setResolutionHeight(128);m.addCabinetType(t);
        StructureFrameType f=new StructureFrameType();f.setName("950x500 frame");f.setKind(StructureFrameType.Kind.FRAME);f.setHeightMm(950d);f.setWidthMm(500d);f.setDepthMm(51d);m.addStructureFrameType(f);
        Screen s=m.addScreen("Existing tower layout",t.getId(),3,4,0,0,ScreenMountType.STRUCTURE);m.selectScreen(s);
        m.updateScreenStructure(s,2000,4,2,2,1,500,.6,f.getId(),null,null,0,"",ScreenCurveType.FLAT,10000,false,600,2);
        m.addStageVizLayout("Scene");return m;
    }
    // Component regression for the reused authoring engine; the production context is covered by ScreenConstructorWorkflowTest.
    private static JDialog hostAuthor(FreeStructureEditorPanel p){JDialog d=new JDialog();d.setContentPane(p);d.setSize(1400,850);d.setVisible(true);d.validate();return d;}
    private static void action(FreeStructureEditorPanel p,String name){AbstractButton b=(AbstractButton)named(p,"constructor."+name);assertNotNull(b,name);assertTrue(b.isEnabled(),name);b.doClick();}
    private static void text(FreeStructureEditorPanel p,String name,String value){JTextField f=(JTextField)named(p,"constructor."+name);assertNotNull(f);f.setText(value);}
    private static void tab(FreeStructureEditorPanel p,int index){((JTabbedPane)named(p,"constructorInspector")).setSelectedIndex(index);p.validate();}
    private static Assembly assembly(AppModel m){return m.getCurrentScene().getFreeStructureAssemblies().getFirst();}
    private static double[] project(FreeStructureEditorPanel p,Vec v){return p.interaction.pixel(new double[]{v.x(),v.y(),v.z()});}
    private static void mouseClick(FreeStructureEditorPanel p,double[] xy,int mods){event(p,MouseEvent.MOUSE_PRESSED,xy,InputEvent.BUTTON1_DOWN_MASK|mods,MouseEvent.BUTTON1);event(p,MouseEvent.MOUSE_RELEASED,xy,mods,MouseEvent.BUTTON1);}
    private static void windowCapture(String name,JDialog dialog,FreeStructureEditorPanel p) throws Exception {
        save(name,p);var root=dialog.getContentPane();var image=new java.awt.image.BufferedImage(root.getWidth(),root.getHeight(),java.awt.image.BufferedImage.TYPE_INT_RGB);
        var g=image.createGraphics();root.paintAll(g);Point position=SwingUtilities.convertPoint(p,0,0,root);
        var path=Path.of(System.getProperty("ave31.artifacts"));g.drawImage(ImageIO.read(path.resolve(name+".png").toFile()),position.x,position.y,null);g.dispose();
        ImageIO.write(image,"png",path.resolve(name+"-window.png").toFile());
    }
    private static void renderSource(AppModel m,Path out) throws Exception {
        var b=MontageSources.spatialChoices(m.getCurrentScene()).stream().map(MontageSources.Choice::block)
            .filter(x->x.kind==MontageDocument.Kind.STRUCTURE_PREVIEW&&x.freeStructureAssemblyId!=null).findFirst().orElseThrow();
        var prepared=MontageSpatialRenderer.prepare(m,b);assertEquals(FreeStructureGeometry.evaluate(assembly(m)).worldMeshes(),prepared.worldMeshes());
        var image=StageViz3DPanel.renderDetached(prepared.layout(),prepared.items(),prepared.worldMeshes(),prepared.camera(),1200,800);
        var empty=StageViz3DPanel.renderDetached(prepared.layout(),prepared.items(),List.of(),prepared.camera(),1200,800);
        long changed=0;for(int y=0;y<800;y++)for(int x=0;x<1200;x++)if(image.getRGB(x,y)!=empty.getRGB(x,y))changed++;
        assertTrue(changed>1000,"real symbol pixels, not just a header");ImageIO.write(image,"png",out.toFile());
    }
    @Test void replacingLastTowerKeepsMixedMontageAndDoesNotInventEmptyFrameSource() throws Exception {edt(()->{
        AppModel m=fixture();m.saveFreeStructureTemplate(new Template("symbol",1,"Tilted support",
                List.of(new PhysicalPart("Upright",150,200,1700,0,0,0,null),new PhysicalPart("Foot",750,700,60,0,0,0,null)),
                List.of(),List.of(Pose.of(0,0,0,15,0,-12),Pose.IDENTITY),List.of()));
        m.getCurrentScene().getStageVizLayouts().getFirst().getPlacements().add(
                PrerigLayouts.placement(m.getCurrentScreen(),m.typeOf(m.getCurrentScreen()),m.getWorkspace()));
        FreeStructureEditorPanel p=new FreeStructureEditorPanel(m,true);JDialog dialog=hostAuthor(p);
        try{tab(p,3);while(StructureCurveMath.setupOf(m.getCurrentScreen(),m.typeOf(m.getCurrentScreen()),m.getWorkspace()).towerCount()>0)action(p,"symbolInstead");
            assertTrue(new Structure3DPanel(m,false).worldMeshes(m.getCurrentScreen()).isEmpty());
            assertEquals(2,assembly(m).instances().size());assertEquals(FreeStructureGeometry.evaluate(assembly(m)).worldMeshes(),p.displayMeshes());
            var choices=MontageSources.spatialChoices(m.getCurrentScene()).stream().map(MontageSources.Choice::block).toList();
            var mixed=choices.stream().filter(b->b.kind==MontageDocument.Kind.SCENE_PREVIEW&&b.freeStructureAssemblyId!=null).findFirst().orElseThrow();
            assertTrue(mixed.includeFrameStructure);assertEquals(p.geometry().worldMeshes(),MontageSpatialRenderer.prepare(m,mixed).worldMeshes());
            var frame=choices.stream().filter(b->b.kind==MontageDocument.Kind.STRUCTURE_PREVIEW&&b.screenId!=null).findFirst().orElseThrow();
            assertEquals(p.geometry().worldMeshes(),MontageSpatialRenderer.prepare(m,frame).worldMeshes(),"screen source retains its bound symbols after all towers are replaced");
            var free=choices.stream().filter(b->b.kind==MontageDocument.Kind.STRUCTURE_PREVIEW&&b.freeStructureAssemblyId!=null).findFirst().orElseThrow();
            MontageDocument doc=new MontageDocument();for(var b:List.of(free,mixed)){var page=new MontageDocument.Page();page.paper=doc.pages.isEmpty()?MontageDocument.Paper.A3:MontageDocument.Paper.A4;
                b.x=10;b.y=25;b.width=page.widthMm()-20;b.height=page.heightMm()-40;page.blocks.add(b);doc.pages.add(page);}
            m.setMontageDocument(doc);Path out=Path.of(System.getProperty("ave31.artifacts"));Files.createDirectories(out);
            var settings=new com.vjstb.ledscheme.settings.SettingsManager(new com.vjstb.ledscheme.settings.SettingsStore(dir.resolve("settings.json").toFile()));
            var sources=new MontageSources(m.snapshotForScene(m.getCurrentScene()),settings);Path pdf=out.resolve("symbols-only-montage.pdf");
            com.vjstb.ledscheme.service.tz.MontagePdfWriter.write(doc,pdf,sources::image);
            try(var document=org.apache.pdfbox.Loader.loadPDF(pdf.toFile())){assertEquals(2,document.getNumberOfPages());for(int k=0;k<2;k++)
                ImageIO.write(new org.apache.pdfbox.rendering.PDFRenderer(document).renderImageWithDPI(k,100),"png",out.resolve("symbols-pdf-"+(k+1)+".png").toFile());}
            click(p,"frameAll");windowCapture("all-towers-replaced",dialog,p);
            m.flushPendingSave();Files.copy(dir.resolve("workspace.json"),out.resolve("symbols-only-project.json"),StandardCopyOption.REPLACE_EXISTING);
        }finally{p.dispose();dialog.dispose();}
    });}
    @ParameterizedTest @ValueSource(strings={"ru","en"})
    void oneMainWindowAuthorsFaceJointsGroupsSymbolsAndTowerPlacement(String lang) throws Exception {edt(()->{
        UiText.initialize(lang);AppModel m=fixture();var originalScreen=JSON.valueToTree(m.getCurrentScreen());
        byte[] beforeOpen=Files.readAllBytes(dir.resolve("workspace.json"));FreeStructureEditorPanel p=new FreeStructureEditorPanel(m,true);JDialog dialog=hostAuthor(p);assertTrue(p.view.isAvailable(),"real GL required");
        long windows=java.util.Arrays.stream(Window.getWindows()).filter(Window::isShowing).count();
        try{
            assertArrayEquals(beforeOpen,Files.readAllBytes(dir.resolve("workspace.json")));assertTrue(p.displayMeshes().size()>20,"real towers in main constructor before adding blocks");
            action(p,"part.box");String first=p.selectedId();text(p,"dimension0","640");text(p,"dimension1","480");text(p,"dimension2","240");action(p,"applyBlock");
            camera(p,Pose.of(0,240,0,0,0,0));((JToggleButton)named(p,"free3d.rotate")).doClick();
            double radius=StageVizMath.gizmoLengthMm(p.view.getCamera(),new double[]{0,0,0})*.8;
            double[] from=p.interaction.pixel(new double[]{Math.sin(.6)*radius,0,Math.cos(.6)*radius});
            double[] to=p.interaction.pixel(new double[]{Math.sin(1.1)*radius,0,Math.cos(1.1)*radius});int depth=m.undoDepth();
            drag(p,from,to,true);assertEquals(depth+1,m.undoDepth());Pose rotated=assembly(m).instance(first).pose();assertTrue(Math.abs(rotated.qy())>.1);
            ((JToggleButton)named(p,"free3d.move")).doClick();
            // Mouse hit lands on the actual rotated +Z face, not the screen plane or world bounds.
            tab(p,2);text(p,"connectorName","Face joint");action(p,"pointOnFace");
            double[] face=project(p,rotated.point(40,220,120));event(p,MouseEvent.MOUSE_MOVED,face,0,MouseEvent.NOBUTTON);
            save("face-preview-"+lang,p);depth=m.undoDepth();mouseClick(p,face,0);assertEquals(depth+1,m.undoDepth());
            Connector point=assembly(m).instance(first).templateSnapshot().connectors().getFirst();assertEquals(120,point.localPose().z(),3);
            Pose joint=FreeStructureOps.worldConnector(assembly(m).instance(first),point.connectorId());Vec normal=joint.point(0,0,1);Vec expected=rotated.point(0,0,1);
            assertArrayEquals(new double[]{expected.x()-rotated.x(),expected.y()-rotated.y(),expected.z()-rotated.z()},new double[]{normal.x()-joint.x(),normal.y()-joint.y(),normal.z()-joint.z()},1e-8);
            String id=point.connectorId();Assembly beforeMove=assembly(m);action(p,"movePointOnFace");double[] dest=project(p,rotated.point(-100,300,120));
            depth=m.undoDepth();drag(p,face,dest,true);assertEquals(depth+1,m.undoDepth());assertEquals(id,p.connectorId());assertNotEquals(point.localPose(),assembly(m).instance(first).templateSnapshot().connector(id).localPose());
            click(p,"undo");assertEquals(JSON.valueToTree(beforeMove),JSON.valueToTree(assembly(m)));
            // A cancelled surface gesture has neither a write nor an undo record.
            tab(p,2);action(p,"pointOnFace");depth=m.undoDepth();event(p,MouseEvent.MOUSE_PRESSED,dest,InputEvent.BUTTON1_DOWN_MASK,MouseEvent.BUTTON1);
            p.getActionMap().get("cancelGesture").actionPerformed(new ActionEvent(p,0,"escape"));event(p,MouseEvent.MOUSE_RELEASED,dest,0,MouseEvent.BUTTON1);
            assertEquals(depth,m.undoDepth());assertEquals(JSON.valueToTree(beforeMove),JSON.valueToTree(assembly(m)));
            tab(p,0);action(p,"part.column");String second=p.selectedId();camera(p,Pose.IDENTITY);double[][] shift=axisPixels(p,0,950);drag(p,shift[0],shift[1],true);
            assertTrue(assembly(m).instance(second).pose().x()>800,"mouse movement");
            // Multiselect through the real list, then a group moves rigidly from its gizmo.
            ((JList<?>)named(p,"free3dParts")).setSelectionInterval(0,1);tab(p,1);text(p,"groupName","Support symbol");action(p,"makeGroup");
            assertEquals(1,assembly(m).groups().size());assertEquals(2,p.selectedIds.size());
            text(p,"groupName","Renamed support");action(p,"renameGroup");assertEquals("Renamed support",assembly(m).groups().getFirst().name());
            Pose relative=assembly(m).instance(first).pose().inverse().compose(assembly(m).instance(second).pose());
            camera(p,assembly(m).instance(first).pose());shift=axisPixels(p,0,300);depth=m.undoDepth();drag(p,shift[0],shift[1],true);assertEquals(depth+1,m.undoDepth());
            assertTrue(FreeStructureOps.coincident(relative,assembly(m).instance(first).pose().inverse().compose(assembly(m).instance(second).pose())));
            click(p,"undo");
            click(p,"copy");assertEquals(4,assembly(m).instances().size());assertEquals(2,assembly(m).groups().size());assertEquals(2,p.selectedIds.size());
            click(p,"remove");assertEquals(2,assembly(m).instances().size());assertEquals(1,assembly(m).groups().size());
            click(p,"undo");click(p,"undo");part(p,0);
            windowCapture("group-"+lang,dialog,p);
            action(p,"saveSymbol");assertEquals(1,m.getFreeStructureTemplates().size());Template symbol=m.getFreeStructureTemplates().getFirst();
            assertEquals(2,symbol.partPoses().size());assertEquals(1,symbol.connectors().size());
            action(p,"ungroup");assertTrue(assembly(m).groups().isEmpty());click(p,"undo");assertEquals(1,assembly(m).groups().size());
            click(p,"addPart");assertEquals(3,assembly(m).instances().size());assertEquals(symbol.sha256(),assembly(m).instances().getLast().snapshotSha256());
            // Project snapshot editing must not modify the source or repeated library symbol.
            tab(p,0);text(p,"dimension0","701");action(p,"applyBlock");assertEquals(symbol.sha256(),m.getFreeStructureTemplates().getFirst().sha256());assertEquals(640,assembly(m).instance(first).templateSnapshot().parts().getFirst().getWidthMm());
            click(p,"undo");assertEquals(originalScreen,JSON.valueToTree(m.getCurrentScreen()),"blocks and groups never regenerate towers");
            tab(p,3);int beforeTowers=StructureCurveMath.setupOf(m.getCurrentScreen(),m.typeOf(m.getCurrentScreen()),m.getWorkspace()).towerCount();
            depth=m.undoDepth();action(p,"symbolAlongside");assertEquals(depth+1,m.undoDepth());assertEquals(originalScreen,JSON.valueToTree(m.getCurrentScreen()));
            assertEquals(4,assembly(m).instances().size());assertTrue(p.displayMeshes().size()>p.geometry().worldMeshes().size());
            click(p,"frameAll");save("symbol-alongside-"+lang,p);
            var manual=JSON.valueToTree(m.getCurrentScreen());
            var tp=StructureLayoutMath.towerPoseInGroup(m.getCurrentScreen(),StructureCurveMath.setupOf(m.getCurrentScreen(),m.typeOf(m.getCurrentScreen()),m.getWorkspace()),0);
            depth=m.undoDepth();action(p,"symbolInstead");assertEquals(depth+1,m.undoDepth());
            assertEquals(beforeTowers-1,m.getCurrentScreen().getStructureTowerPlacements().size());
            assertTrue(FreeStructureOps.coincident(Pose.of(tp.x(),tp.y(),tp.z(),tp.yawDeg(),tp.pitchDeg(),tp.rollDeg()),assembly(m).instances().getLast().pose()));
            click(p,"frameAll");windowCapture("symbol-instead-"+lang,dialog,p);click(p,"undo");assertEquals(manual,JSON.valueToTree(m.getCurrentScreen()));assertEquals(4,assembly(m).instances().size());
            action(p,"symbolInstead");
            Path out=Path.of(System.getProperty("ave31.artifacts"));Files.copy(dir.resolve("workspace.json"),out.resolve("unified-project-"+lang+".json"),StandardCopyOption.REPLACE_EXISTING);
            AppModel reopened=new AppModel(new WorkspaceStore(dir.resolve("workspace.json").toFile()));reopened.selectProject(reopened.getProjects().getFirst());reopened.selectScene(reopened.getCurrentProject().getScenes().getFirst());
            assertEquals(JSON.valueToTree(m.getCurrentScene()),JSON.valueToTree(reopened.getCurrentScene()));
            Scene original=m.getCurrentScene();Scene copied=m.duplicateScene(original,m.getCurrentProject(),"Copy");m.selectScene(copied);
            assertEquals(1,assembly(m).groups().size());FreeStructureOps.validate(assembly(m));assertNotEquals(original.getFreeStructureAssemblies().getFirst().groups().getFirst().id(),assembly(m).groups().getFirst().id());m.selectScene(original);
            renderSource(m,out.resolve("montage-symbol-"+lang+".png"));
            assertEquals(windows,java.util.Arrays.stream(Window.getWindows()).filter(Window::isShowing).count(),"no extra authoring windows in the workflow");
        }finally{p.dispose();dialog.dispose();}
    });}
}
