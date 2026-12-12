package com.vjstb.ledscheme.ui;

import static org.junit.jupiter.api.Assertions.*;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.vjstb.ledscheme.i18n.UiText;
import com.vjstb.ledscheme.model.*;
import com.vjstb.ledscheme.model.FreeStructure.*;
import com.vjstb.ledscheme.model.MontageDocument.*;
import com.vjstb.ledscheme.service.*;
import com.vjstb.ledscheme.service.stageviz.*;
import com.vjstb.ledscheme.service.tz.MontagePdfWriter;
import com.vjstb.ledscheme.settings.*;
import com.vjstb.ledscheme.store.WorkspaceStore;
import java.awt.*;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.nio.file.*;
import java.util.List;
import java.util.*;
import java.util.concurrent.atomic.AtomicReference;
import javax.imageio.ImageIO;
import javax.swing.*;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.rendering.PDFRenderer;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class MontageStructureSourcesTest {
    @org.junit.jupiter.api.AfterEach
    void restoreLanguage() { UiText.initialize(previousLanguage); }

    private final String previousLanguage = UiText.locale().getLanguage();

    private static final ObjectMapper JSON = new ObjectMapper();
    @TempDir Path dir;
    private static Connector joint(String id, Pose pose) { return new Connector(id,id,"fixture/flange",pose); }
    /** Same three authored templates and rotated connectors as SLICE-11, saved as a real workspace below. */
    private static Assembly mixed() {
        var plate = new Template("plate",1,"Plate",List.of(new PhysicalPart("Plate",800,600,50,0,0,0,null)),
                List.of(joint("top",Pose.of(120,50,-60,30,-10,20))));
        var truss = new Template("truss",1,"Truss",List.of(new PhysicalPart("A",40,40,1800,-140,-140,0,null),
                new PhysicalPart("B",40,40,1800,140,-140,0,null),new PhysicalPart("C",40,40,1800,-140,140,0,null),
                new PhysicalPart("D",40,40,1800,140,140,0,null),new PhysicalPart("End",320,320,40,0,0,1760,null)),
                List.of(joint("bottom",Pose.of(-25,0,30,-20,15,90)),joint("top",Pose.of(0,1800,0,70,30,-15))));
        var flat = new Template("flat",1,"Flat support",List.of(new PhysicalPart("Flat",30,250,1800,0,0,40,null),new PhysicalPart("Foot",400,400,40,0,0,0,null)),
                List.of(joint("side",Pose.of(20,900,60,10,-35,25))));
        Assembly a=FreeStructureOps.add(Assembly.empty("Plate + truss + flat support"),plate,Pose.of(3500,0,700,37,18,-23));
        a=FreeStructureOps.add(a,truss,Pose.IDENTITY);
        a=FreeStructureOps.connect(a,a.instances().get(0).id(),"top",a.instances().get(1).id(),"bottom");
        a=FreeStructureOps.add(a,flat,Pose.IDENTITY);
        return FreeStructureOps.connect(a,a.instances().get(1).id(),"top",a.instances().get(2).id(),"side");
    }
    private AppModel fixture() {
        AppModel m=new AppModel(new WorkspaceStore(dir.resolve("workspace.json").toFile()));
        m.selectProject(m.addProject("Montage structure acceptance"));m.selectScene(m.addScene("Mixed scene"));
        CabinetType t=new CabinetType();t.setName("500x500");t.setWidthMm(500);t.setHeightMm(500);t.setDepthMm(100d);t.setResolutionWidth(128);t.setResolutionHeight(128);m.addCabinetType(t);
        StructureFrameType f=new StructureFrameType();f.setName("950x500 frame");f.setKind(StructureFrameType.Kind.FRAME);f.setHeightMm(950d);f.setWidthMm(500d);f.setDepthMm(51d);m.addStructureFrameType(f);
        Screen screen=m.addScreen("Frame screen",t.getId(),4,4,0,0,ScreenMountType.STRUCTURE);m.selectScreen(screen);
        m.updateScreenStructure(screen,2000,3,2,2,1,500,.6,f.getId(),null,null,0,"",ScreenCurveType.FLAT,10000,false,0,0);
        screen.setStructurePoseXMm(700);screen.setStructurePoseZMm(350);screen.setStructurePoseYawDeg(23);screen.setStructureScreenElevationMm(200);
        var layout=m.addStageVizLayout("Venue A");layout.getPlacements().clear();layout.getPlacements().add(new StageVizPlacement(screen.getId(),-1400,300,800,-15));
        m.setFreeStructureAssembly(mixed());return m;
    }
    private static Assembly assembly(AppModel m){return m.getCurrentScene().getFreeStructureAssemblies().getFirst();}
    private static Block free(AppModel m){return choice(m,Kind.STRUCTURE_PREVIEW,true);}
    private static Block choice(AppModel m,Kind kind,boolean free){return MontageSources.spatialChoices(m.getCurrentScene()).stream().map(MontageSources.Choice::block)
        .filter(b->b.kind==kind && (b.freeStructureAssemblyId!=null)==free && (kind!=Kind.SCENE_PREVIEW || free || !b.includeFrameStructure)).findFirst().orElseThrow();}
    private SettingsManager settings(String lang){SettingsManager s=new SettingsManager(new SettingsStore(dir.resolve("settings-"+lang+".json").toFile()));s.getSettings().setExportTextLanguage(lang);return s;}
    private MontageSources sources(AppModel m){return new MontageSources(m.snapshotForScene(m.getCurrentScene()),settings("en"));}
    private static MontageDocument document(List<Block> blocks){MontageDocument d=new MontageDocument();for(Block b:blocks){Page p=new Page();p.paper=d.pages.size()%2==0?Paper.A3:Paper.A4;p.title="Structure / "+b.kind;
        b=b.copy();b.x=10;b.y=26;b.width=p.widthMm()-20;b.height=p.heightMm()-42;p.blocks.add(b);d.pages.add(p);}return d;}
    private static Path output() throws IOException {Path p=Path.of(System.getProperty("ave31.artifacts"));Files.createDirectories(p);return p;}
    private static long different(BufferedImage a,BufferedImage b,int top,int bottom){assertEquals(a.getWidth(),b.getWidth());assertEquals(a.getHeight(),b.getHeight());long n=0;
        for(int y=top;y<bottom;y++)for(int x=0;x<a.getWidth();x++)if(a.getRGB(x,y)!=b.getRGB(x,y))n++;return n;}
    private static int hash(BufferedImage a){return Arrays.hashCode(a.getRGB(0,0,a.getWidth(),a.getHeight(),null,0,a.getWidth()));}
    private static BufferedImage bare(MontageSpatialRenderer.Prepared p){return StageViz3DPanel.renderDetached(p.layout(),p.items(),List.of(),p.camera(),1600,900);}

    @Test void worldTransformsAreExactDistinctAndFramedWithoutChangingPrerigOrOldSources() throws Exception {
        AppModel m=fixture();String before=JSON.writeValueAsString(m.getCurrentScene());
        var solo=MontageSpatialRenderer.prepare(m,free(m));assertEquals(FreeStructureGeometry.evaluate(assembly(m)).worldMeshes(),solo.worldMeshes());assertEquals(8,solo.worldMeshes().size());
        var scene=MontageSpatialRenderer.prepare(m,choice(m,Kind.SCENE_PREVIEW,true));
        List<WorldMesh> legacy=new Structure3DPanel(m,false).worldMeshes(m.getCurrentScreen());assertFalse(legacy.isEmpty());
        var from=PrerigLayouts.placement(m.getCurrentScreen(),m.typeOf(m.getCurrentScreen()),m.getWorkspace());var to=scene.items().getFirst().placement;
        for(int i=0;i<legacy.size();i++)assertEquals(MontageSpatialRenderer.relocate(legacy.get(i),from,to),scene.worldMeshes().get(i));
        assertEquals(solo.worldMeshes(),scene.worldMeshes().subList(legacy.size(),scene.worldMeshes().size()),"free world coordinates are not shifted twice");
        for(var p:List.of(solo,scene,MontageSpatialRenderer.prepare(m,choice(m,Kind.STRUCTURE_PREVIEW,false))))for(WorldMesh mesh:p.worldMeshes())for(double[] point:mesh.points()){
            double[] projected=StageVizMath.project(p.camera(),1600d/900,point);assertTrue(Math.abs(projected[0])<.98&&Math.abs(projected[1])<.98,"frame includes every real vertex");}
        assertTrue(MontageSpatialRenderer.prepare(m,choice(m,Kind.SCENE_PREVIEW,false)).worldMeshes().isEmpty(),"legacy saved preview unchanged");
        for(Kind kind:List.of(Kind.PRERIG,Kind.SCREEN_PREVIEW)){Block b=choice(m,kind,false);b.freeStructureAssemblyId=assembly(m).id();b.includeFrameStructure=true;assertTrue(MontageSpatialRenderer.prepare(m,b).worldMeshes().isEmpty());}
        assertEquals(before,JSON.writeValueAsString(m.getCurrentScene()));
        // Independent, known quarter-turn transform; not just a comparison with the same helper.
        WorldMesh test=new WorldMesh("test",0,List.of(new WorldMesh.Point(110,25,220)),List.of());
        var v=MontageSpatialRenderer.relocate(test,new StageVizPlacement("s",100,5,200,0),new StageVizPlacement("s",1000,30,2000,90)).vertices().getFirst();
        assertEquals(1020,v.x(),1e-8);assertEquals(50,v.y(),1e-8);assertEquals(1990,v.z(),1e-8);
    }

    @Test void framePrimitivesRespectHiddenPartsCupsAndFullTowerPose() throws Exception {
        AppModel m=fixture();Screen s=m.getCurrentScreen();Structure3DPanel panel=new Structure3DPanel(m,false);
        var before=panel.worldMeshes(s);long visible=s.getStructureFrameCells().stream().filter(c->!c.isHidden()).count();assertTrue(visible>0);
        s.getStructureFrameCells().getFirst().setHidden(true);var hidden=panel.worldMeshes(s);assertTrue(hidden.size()<=before.size()-5,"five rails/rungs and dependent cups removed");
        s.getStructureFrameCells().getFirst().setHidden(false);s.setStructureWithoutCups(true);assertTrue(panel.worldMeshes(s).size()<before.size());s.setStructureWithoutCups(false);
        m.setStructureManualLayout(s,true);var manual=panel.worldMeshes(s);assertFalse(manual.isEmpty());
        m.setStructureTowerPose(s,0,1234,-876,200,37,17,-23,true,true);assertNotEquals(manual,panel.worldMeshes(s));
        m.undo();assertEquals(manual,panel.worldMeshes(m.getCurrentScreen()));
    }

    @Test void referencesUndoSaveReopenCopyAndIndependentCache() throws Exception {
        AppModel m=fixture();var blocks=List.of(free(m),choice(m,Kind.SCENE_PREVIEW,true),choice(m,Kind.STRUCTURE_PREVIEW,false));m.setMontageDocument(document(blocks));
        String doc=JSON.writeValueAsString(m.getCurrentScene().getMontageDocument());var edited=m.getCurrentScene().getMontageDocument().copy();edited.pages.getFirst().blocks.getFirst().freeStructureAssemblyId="missing";
        m.setMontageDocument(edited);m.undo();assertEquals(doc,JSON.writeValueAsString(m.getCurrentScene().getMontageDocument()));m.flushPendingSave();
        AppModel reopened=new AppModel(new WorkspaceStore(dir.resolve("workspace.json").toFile()));Scene stored=reopened.getWorkspace().getProjects().getFirst().getScenes().getFirst();
        reopened.selectProject(reopened.getWorkspace().getProjects().getFirst());reopened.selectScene(stored);assertEquals(doc,JSON.writeValueAsString(stored.getMontageDocument()));
        Scene copied=ProjectCopies.copyScene(stored,"Copy");assertNotEquals(assembly(m).id(),copied.getFreeStructureAssemblies().getFirst().id());
        assertEquals(copied.getFreeStructureAssemblies().getFirst().id(),copied.getMontageDocument().pages.getFirst().blocks.getFirst().freeStructureAssemblyId);
        assertEquals(copied.getStageVizLayouts().getFirst().getId(),copied.getMontageDocument().pages.get(1).blocks.getFirst().stageVizLayoutId);
        MontageSources images=sources(reopened);Block plain=choice(reopened,Kind.SCENE_PREVIEW,false),mixed=choice(reopened,Kind.SCENE_PREVIEW,true);
        assertNotEquals(hash(images.image(plain)),hash(images.image(mixed)),"variant participates in cache key");
        Assembly second=FreeStructureOps.copy(assembly(reopened),"Second");String id=second.instances().getFirst().id();second=FreeStructureOps.move(second,id,Pose.of(-2500,100,900,5,30,80));reopened.setFreeStructureAssembly(second);
        MontageSources two=sources(reopened);Block b=free(reopened),c=b.copy();c.freeStructureAssemblyId=second.id();assertNotEquals(hash(two.image(b)),hash(two.image(c)),"assembly id participates in cache key");
        Block old=JSON.readValue("{\"kind\":\"SCENE_PREVIEW\",\"stageVizLayoutId\":\"old\"}",Block.class);assertFalse(old.includeFrameStructure);assertNull(old.freeStructureAssemblyId);
    }

    @Test void realGeometryPixelsSurvivePdfAndSourceUpdates() throws Exception {
        AppModel m=fixture();List<Block> blocks=List.of(free(m),choice(m,Kind.SCENE_PREVIEW,true),choice(m,Kind.STRUCTURE_PREVIEW,false));MontageDocument doc=document(blocks);m.setMontageDocument(doc);m.flushPendingSave();
        Files.copy(dir.resolve("workspace.json"),output().resolve("mixed-project.json"),StandardCopyOption.REPLACE_EXISTING);
        String before=JSON.writeValueAsString(m.getCurrentScene());MontageSources images=sources(m);Map<String,BufferedImage> blank=new HashMap<>();
        for(int i=0;i<blocks.size();i++){Block b=blocks.get(i);var p=UiText.withExportLanguage("en",()->MontageSpatialRenderer.prepare(m,b));BufferedImage empty=UiText.withExportLanguage("en",()->MontageSpatialRenderer.annotate(p,bare(p)));BufferedImage real=images.image(b);
            assertTrue(different(real,empty,100,900)>1000,"structure pixels, excluding title and key");blank.put(b.id,empty);ImageIO.write(real,"png",output().resolve("source-"+i+".png").toFile());}
        Path pdf=output().resolve("montage-structure.pdf"),control=dir.resolve("no-structure.pdf");MontagePdfWriter.write(doc,pdf,images::image);MontagePdfWriter.write(doc,control,b->blank.get(b.id));
        try(var a=Loader.loadPDF(pdf.toFile());var b=Loader.loadPDF(control.toFile())){assertEquals(3,a.getNumberOfPages());for(int i=0;i<3;i++){
            assertEquals(doc.pages.get(i).widthMm()*MontagePdfWriter.PT,a.getPage(i).getMediaBox().getWidth(),.1);
            BufferedImage actual=new PDFRenderer(a).renderImageWithDPI(i,100),empty=new PDFRenderer(b).renderImageWithDPI(i,100);assertTrue(different(actual,empty,60,actual.getHeight()-60)>500,"PDF has actual structure pixels");ImageIO.write(actual,"png",output().resolve("pdf-page-"+(i+1)+".png").toFile());}}
        assertEquals(before,JSON.writeValueAsString(m.getCurrentScene()));int old=hash(images.image(blocks.getFirst()));Assembly a=assembly(m);m.setFreeStructureAssembly(FreeStructureOps.move(a,a.instances().getFirst().id(),Pose.of(5000,350,400,70,15,20)));
        assertEquals(old,hash(images.image(blocks.getFirst())),"detached old snapshot remains stable");assertNotEquals(old,hash(sources(m).image(blocks.getFirst())),"new snapshot follows current geometry");
    }

    @Test void missingEmptyAndAmbiguousSourcesReportErrorsAndPreservePdf() throws Exception {
        AppModel m=fixture();Block b=free(m);MontageDocument doc=document(List.of(b));Path pdf=dir.resolve("previous.pdf");MontagePdfWriter.write(doc,pdf,sources(m)::image);byte[] previous=Files.readAllBytes(pdf);
        m.deleteFreeStructureAssembly(b.freeStructureAssemblyId);MontageSources missing=sources(m);assertThrows(IOException.class,()->MontagePdfWriter.write(doc,pdf,missing::image));assertArrayEquals(previous,Files.readAllBytes(pdf));
        assertFalse(MontagePdfWriter.preview(doc.pages.getFirst(),1,1,missing::image).problems().isEmpty());
        Assembly empty=Assembly.empty("Empty");m.setFreeStructureAssembly(empty);b.freeStructureAssemblyId=empty.id();assertThrows(IOException.class,()->sources(m).image(b));
        b.screenId=m.getCurrentScreen().getId();assertThrows(IOException.class,()->sources(m).image(b));
        Block legacy=choice(m,Kind.STRUCTURE_PREVIEW,false);m.getCurrentScene().getScreens().clear();assertThrows(IOException.class,()->sources(m).image(legacy));
    }

    @ParameterizedTest @ValueSource(strings={"ru","en"})
    void realAddSourceControlsShowBothVariantsAndAutomaticallyRefresh(String lang) throws Exception {
        AppModel m=fixture();AtomicReference<MontageEditorDialog> ref=new AtomicReference<>();
        edt(()->{UiText.initialize(lang);m.setMontageDocument(document(List.of()));MontageDocument doc=new MontageDocument();doc.pages.add(new Page());m.setMontageDocument(doc);
            MontageEditorDialog editor=new MontageEditorDialog(null,m,settings(lang));ref.set(editor);editor.setVisible(true);});
        try {MontageEditorDialog editor=ref.get();Block f=free(m),s=choice(m,Kind.SCENE_PREVIEW,true);
            edt(()->pickSource(editor,m,f,"picker-"+lang));awaitPreview(editor);saveWindow(editor,"editor-free-"+lang);
            edt(()->{button(editor,"Новый лист").doClick();pickSource(editor,m,s,null);});awaitPreview(editor);saveWindow(editor,"editor-scene-"+lang);
            MontageDocument saved=m.getCurrentScene().getMontageDocument();assertEquals(2,saved.pages.size());assertEquals(f.freeStructureAssemblyId,saved.pages.getFirst().blocks.getFirst().freeStructureAssemblyId);
            assertTrue(saved.pages.get(1).blocks.getFirst().includeFrameStructure);Object oldSources=field(editor,"sources");int oldImage=hash((BufferedImage)field(field(editor,"canvas"),"image"));
            edt(()->{Assembly a=assembly(m);m.setFreeStructureAssembly(FreeStructureOps.move(a,a.instances().getFirst().id(),Pose.of(6500,500,700,65,10,35)));});
            awaitPreview(editor);assertNotSame(oldSources,field(editor,"sources"));assertNotEquals(oldImage,hash((BufferedImage)field(field(editor,"canvas"),"image")));saveWindow(editor,"editor-updated-"+lang);
            edt(m::undo);awaitPreview(editor);assertEquals(oldImage,hash((BufferedImage)field(field(editor,"canvas"),"image")),"undo restores rendered geometry");
            edt(()->{m.getCurrentScene().getStageVizLayouts().clear();pickSource(editor,m,f,"no-layout-"+lang);});
        } finally {edt(()->ref.get().dispose());}
    }
    @FunctionalInterface interface Work{void run() throws Exception;}
    private static void edt(Work w) throws Exception{AtomicReference<Throwable> fail=new AtomicReference<>();SwingUtilities.invokeAndWait(()->{try{w.run();}catch(Throwable e){fail.set(e);}});if(fail.get()!=null)throw new AssertionError(fail.get());}
    private static Object field(Object o,String name) throws Exception {var f=o.getClass().getDeclaredField(name);f.setAccessible(true);return f.get(o);}
    private static Component find(Container c,String name){for(Component x:c.getComponents()){if(name.equals(x.getName()))return x;if(x instanceof Container n){Component v=find(n,name);if(v!=null)return v;}}return null;}
    private static JButton button(Container c,String text){for(Component x:c.getComponents()){if(x instanceof JButton b&&text.equals(b.getText()))return b;if(x instanceof Container n){JButton v=button(n,text);if(v!=null)return v;}}return null;}
    private static void saveWindow(Window w,String name) throws Exception {edt(()->saveOnEdt(w,name));}
    private static void saveOnEdt(Window w,String name) throws Exception {BufferedImage image=new BufferedImage(w.getWidth(),w.getHeight(),BufferedImage.TYPE_INT_RGB);var g=image.createGraphics();w.paintAll(g);g.dispose();ImageIO.write(image,"png",output().resolve(name+".png").toFile());}
    private static void pickSource(MontageEditorDialog editor,AppModel model,Block desired,String screenshot) throws Exception {
        String label=MontageSources.spatialChoices(model.getCurrentScene()).stream().filter(c->c.block().kind==desired.kind&&Objects.equals(c.block().freeStructureAssemblyId,desired.freeStructureAssemblyId)&&c.block().includeFrameStructure==desired.includeFrameStructure).findFirst().orElseThrow().name();
        AtomicReference<Throwable> fail=new AtomicReference<>();javax.swing.Timer timer=new javax.swing.Timer(100,null);long deadline=System.nanoTime()+10_000_000_000L;
        timer.addActionListener(e->{for(Window window:Window.getWindows())if(window.isShowing()&&window instanceof JDialog dialog){JComboBox<?> pick=(JComboBox<?>)find(dialog,"montage.sourcePicker");if(pick==null)continue;timer.stop();try{
            pick.setSelectedItem(label);assertEquals(label,pick.getSelectedItem());JLabel hint=(JLabel)find(dialog,"montage.sourceHint");assertNotNull(hint);
            if(model.getCurrentScene().getStageVizLayouts().isEmpty()){assertTrue(hint.getText().contains(MontageSources.text("montage.layout.hint")));for(int i=0;i<pick.getItemCount();i++)assertFalse(pick.getItemAt(i).toString().contains("Venue A"));}
            if(screenshot!=null)saveOnEdt(dialog,screenshot);JButton ok=button(dialog,UIManager.getString("OptionPane.okButtonText"));assertNotNull(ok);ok.doClick();
        }catch(Throwable failure){fail.set(failure);dialog.dispose();}return;}
            if(System.nanoTime()>deadline){timer.stop();fail.set(new AssertionError("source picker did not open"));for(Window w:editor.getOwnedWindows())w.dispose();}});
        timer.start();try{button(editor,"Схема из проекта").doClick();}finally{timer.stop();}if(fail.get()!=null)throw new AssertionError(fail.get());
    }
    private static void awaitPreview(MontageEditorDialog editor) throws Exception {long end=System.nanoTime()+20_000_000_000L;while(System.nanoTime()<end){AtomicReference<Boolean> ready=new AtomicReference<>(false);edt(()->ready.set(field(editor,"previewWorker")==null&&!((javax.swing.Timer)field(editor,"renderDelay")).isRunning()&&field(field(editor,"canvas"),"image")!=null));if(ready.get())return;Thread.sleep(100);}fail("preview did not finish");}
}
