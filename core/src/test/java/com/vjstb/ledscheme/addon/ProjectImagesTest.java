package com.vjstb.ledscheme.addon;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.vjstb.ledscheme.addon.ProjectImages.*;
import com.vjstb.ledscheme.service.AppModel;
import com.vjstb.ledscheme.store.WorkspaceStore;
import java.awt.image.BufferedImage;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.*;
import java.util.function.BooleanSupplier;
import javax.imageio.ImageIO;
import javax.swing.SwingUtilities;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.io.TempDir;
import static org.junit.jupiter.api.Assertions.*;

/** Async capture, source/revision boundaries, resource ownership and non-destructive file publication. */
class ProjectImagesTest {
    @TempDir Path temp;
    static final Key KEY = new Key(Kind.SCREEN_MASK, "screen");
    static final Source SOURCE = new Source(KEY, "Fixture");
    static <T> T get(CompletionStage<T> future) throws Exception { return future.toCompletableFuture().get(4, TimeUnit.SECONDS); }
    static void edt(Runnable action) throws Exception { ProjectReadViewTest.edt(action); }
    static void fails(String code, CompletionStage<?> future) { ProjectReadViewTest.fails(code, future); }
    AppModel model() throws Exception {
        var app = new AppModel(new WorkspaceStore(temp.resolve(UUID.randomUUID() + ".json").toFile()));
        edt(() -> { app.selectProject(app.addProject("P")); app.selectScene(app.addScene("A")); }); return app;
    }
    static class Renderer implements ProjectImageRenderer {
        int width=4,height=3,catalogCalls; boolean cropped; AppModel captured; BooleanSupplier duringWrite=()->false;
        public List<Source> catalog(AppModel snapshot) { assertFalse(SwingUtilities.isEventDispatchThread()); captured=snapshot;catalogCalls++;return List.of(SOURCE); }
        public Prepared prepare(AppModel snapshot, Key key) {
            assertFalse(SwingUtilities.isEventDispatchThread());captured=snapshot;
            return new Prepared() {
                public Source source(){return SOURCE;} public int width(){return width;}public int height(){return height;}public boolean alpha(){return false;}public boolean cropped(){return cropped;}
                public BufferedImage thumbnail(int w,int h){return new BufferedImage(Math.min(width,w),Math.min(height,h),BufferedImage.TYPE_INT_RGB);}
                public void writePng(Path target,BooleanSupplier cancelled)throws Exception{duringWrite.getAsBoolean();if(cancelled.getAsBoolean())throw new CancellationException();ImageIO.write(thumbnail(width,height),"png",target.toFile());}
            };
        }
    }
    @Test void catalogAndPreviewUseDetachedModelOffEdtAndCopyPayload() throws Exception {
        var app=model();var renderer=new Renderer();var mapper=new ObjectMapper();String original=mapper.writeValueAsString(app.getCurrentScene());
        try(var view=new ModelProjectReadView(app,null,renderer)){
            var before=get(view.readSnapshot(null));var catalog=get(view.readImageCatalog(before.context(),before.revision()));
            assertEquals(List.of(SOURCE),catalog.sources());assertNotSame(app,renderer.captured);
            var preview=get(view.renderImage(before.context(),before.revision(),KEY,100,100));assertEquals(4,preview.sourceWidth());assertEquals(3,preview.height());
            byte[] png=preview.png();png[0]=0;assertEquals((byte)0x89,preview.png()[0]);
            renderer.captured.getCurrentScene().setName("Copy only");assertEquals(original,mapper.writeValueAsString(app.getCurrentScene()));
        }
    }
    @Test void catalogCompletionCanImmediatelyChainPreviewAndExport() throws Exception {
        var app=model();var started=new CountDownLatch(1);var released=new CountDownLatch(1);
        var renderer=new Renderer(){public List<Source> catalog(AppModel copy){started.countDown();try{released.await();}catch(InterruptedException e){Thread.currentThread().interrupt();}return super.catalog(copy);}};
        try(var view=new ModelProjectReadView(app,null,renderer)){
            var s=get(view.readSnapshot(null));var catalog=view.readImageCatalog(s.context(),s.revision());assertTrue(started.await(2,TimeUnit.SECONDS));
            var exported=catalog.thenCompose(c -> view.renderImage(c.context(),c.revision(),KEY,100,100))
                    .thenCompose(p -> view.exportImage(p.context(),p.revision(),KEY,temp.resolve("chained.png"),false,()->false));
            released.countDown();assertTrue(Files.exists(get(exported).file()));
        }finally{released.countDown();}
    }
    @Test void staleContextRevisionAndMissingInitialContextFailBeforeRenderer() throws Exception {
        var app=model();var renderer=new Renderer();try(var view=new ModelProjectReadView(app,null,renderer)){
            var snapshot=get(view.readSnapshot(null));fails("invalid_context",view.readImageCatalog(null,0));
            fails("revision_changed",view.readImageCatalog(snapshot.context(),snapshot.revision()+1));
            var a=app.getCurrentScene();edt(()->{app.selectScene(app.addScene("B"));app.selectScene(a);});
            fails("context_changed",view.renderImage(snapshot.context(),snapshot.revision(),KEY,100,100));assertEquals(0,renderer.catalogCalls);
        }
    }
    @Test void concurrentRequestRejectedAndStaleCompletedPreviewNeverReturns() throws Exception {
        var app=model();var started=new CountDownLatch(1);var released=new CountDownLatch(1);
        var renderer=new Renderer(){public List<Source> catalog(AppModel snapshot){started.countDown();try{released.await();}catch(InterruptedException ignored){}return super.catalog(snapshot);}};
        try(var view=new ModelProjectReadView(app,null,renderer)){
            var s=get(view.readSnapshot(null));var pending=view.readImageCatalog(s.context(),s.revision());assertTrue(started.await(2,TimeUnit.SECONDS));
            fails("image_busy",view.renderImage(s.context(),s.revision(),KEY,100,100));edt(()->app.selectScene(app.addScene("B")));released.countDown();fails("context_changed",pending);
        }finally{released.countDown();}
    }
    @Test void exportRequiresExplicitCropAndNeverReplacesExistingOrRacingTarget() throws Exception {
        var app=model();var renderer=new Renderer();renderer.cropped=true;
        try(var view=new ModelProjectReadView(app,null,renderer)){
            var s=get(view.readSnapshot(null));Path target=temp.resolve("mask.png");fails("canvas_overflow",view.exportImage(s.context(),s.revision(),KEY,target,false,()->false));assertFalse(Files.exists(target));
            var result=get(view.exportImage(s.context(),s.revision(),KEY,target,true,()->false));assertEquals(4,result.width());assertEquals(3,ImageIO.read(target.toFile()).getHeight());assertTrue(result.cropped());
            byte[] original=Files.readAllBytes(target);var exists=assertThrows(ExecutionException.class,()->get(view.exportImage(s.context(),s.revision(),KEY,target,true,()->false)));assertInstanceOf(FileAlreadyExistsException.class,exists.getCause());assertArrayEquals(original,Files.readAllBytes(target));
            Path race=temp.resolve("race.png");renderer.duringWrite=()->{try{Files.writeString(race,"keep");}catch(Exception e){throw new RuntimeException(e);}return false;};
            var failure=assertThrows(ExecutionException.class,()->get(view.exportImage(s.context(),s.revision(),KEY,race,true,()->false)));assertInstanceOf(FileAlreadyExistsException.class,failure.getCause());assertEquals("keep",Files.readString(race));
            try(var files=Files.list(temp)){assertFalse(files.anyMatch(p->p.getFileName().toString().startsWith(".ave-project-image-")));}
        }
    }
    @Test void cancellationAndOversizeExportFailWithoutTargetOrTemporaryFiles() throws Exception {
        var app=model();var renderer=new Renderer();try(var view=new ModelProjectReadView(app,null,renderer)){
            var s=get(view.readSnapshot(null));Path target=temp.resolve("out.png");
            var failure=assertThrows(ExecutionException.class,()->get(view.exportImage(s.context(),s.revision(),KEY,target,false,()->true)));assertInstanceOf(CancellationException.class,failure.getCause());
            renderer.width=1_000_001;fails("image_export_limit",view.exportImage(s.context(),s.revision(),KEY,target,false,()->false));assertFalse(Files.exists(target));
        }
    }
    @Test void exportKeepsItsCapturedRevisionWhenSceneChangesWhileWriting() throws Exception {
        var app=model();var renderer=new Renderer();var started=new CountDownLatch(1);var released=new CountDownLatch(1);
        renderer.duringWrite=()->{started.countDown();try{released.await();}catch(InterruptedException e){Thread.currentThread().interrupt();}return false;};
        try(var view=new ModelProjectReadView(app,null,renderer)){
            var s=get(view.readSnapshot(null));Path target=temp.resolve("snapshot.png");var pending=view.exportImage(s.context(),s.revision(),KEY,target,false,()->false);
            assertTrue(started.await(2,TimeUnit.SECONDS));edt(()->app.selectScene(app.addScene("B")));released.countDown();var saved=get(pending);
            assertEquals(s.context(),saved.context());assertEquals(s.revision(),saved.revision());assertTrue(Files.exists(saved.file()));
        }finally{released.countDown();}
    }
    @Test void closingPendingViewRevokesCompletionAndRemovesItsModelListener() throws Exception {
        var app=model();int before=ProjectReadViewTest.listeners(app);var started=new CountDownLatch(1);var released=new CountDownLatch(1);
        var renderer=new Renderer(){public List<Source> catalog(AppModel copy){started.countDown();try{released.await();}catch(InterruptedException ignored){}return List.of(SOURCE);}};
        var view=new ModelProjectReadView(app,null,renderer);try{
            var s=get(view.readSnapshot(null));var pending=view.readImageCatalog(s.context(),s.revision());assertTrue(started.await(2,TimeUnit.SECONDS));view.close();fails("host_closed",pending);released.countDown();edt(()->{});
            assertEquals(before,ProjectReadViewTest.listeners(app));fails("host_closed",view.readImageCatalog(s.context(),s.revision()));
        }finally{view.close();released.countDown();}
    }
    @Test void ambiguousSourceOrWrongPreparedKeyCannotReturnAnImage() throws Exception {
        var app=model();var renderer=new Renderer();try(var view=new ModelProjectReadView(app,null,renderer)){
            var s=get(view.readSnapshot(null));fails("invalid_image",view.renderImage(s.context(),s.revision(),new Key(Kind.SCREEN_MASK,"other"),100,100));
            assertThrows(IllegalArgumentException.class,()->new Catalog(s.context(),s.revision(),s.project(),List.of(SOURCE,SOURCE)));
            fails("invalid_image",view.renderImage(s.context(),s.revision(),KEY,4096,100));
        }
    }
    @Test void scopedOwnerRevokesAllNewMethodsWithoutChangingProject() throws Exception {
        var app=model();var raw=new ModelProjectReadView(app,null,new Renderer());
        AddonHost delegate=new AddonHost(){
            public Optional<ProjectReadView> projectReadView(){return Optional.of(raw);}public Path dataDirectory(){return temp;}
            public ProjectContext currentProject(){throw new AssertionError();}public List<DemandSource>demandSources(){throw new AssertionError();}public DemandSnapshot readDemand(String id){throw new AssertionError();}
        };
        try(var owner=new ScopedAddonHost(delegate)){
            var view=owner.projectReadView().orElseThrow();var s=get(view.readSnapshot(null));
            assertEquals(1,get(view.readImageCatalog(s.context(),s.revision())).sources().size());assertEquals(4,get(view.renderImage(s.context(),s.revision(),KEY,100,100)).width());
            assertTrue(Files.exists(get(view.exportImage(s.context(),s.revision(),KEY,temp.resolve("owned.png"),false,()->false)).file()));
            owner.close();fails("module_disabled",view.readImageCatalog(s.context(),s.revision()));fails("module_disabled",view.renderImage(s.context(),s.revision(),KEY,100,100));
            fails("module_disabled",view.exportImage(s.context(),s.revision(),KEY,temp.resolve("closed.png"),false,()->false));assertFalse(Files.exists(temp.resolve("closed.png")));
        }
    }
    @Test void legacyApiOneViewReportsImagesUnavailableThroughDefaults() {
        ProjectReadView old=new ProjectReadView(){public CompletionStage<Snapshot>readSnapshot(Context expected){throw new AssertionError();}
            public AutoCloseable subscribeInvalidations(java.util.function.Consumer<Invalidation> callback){throw new AssertionError();}public void close(){}};
        fails("project_images_unavailable",old.readImageCatalog(new ProjectReadView.Context("old",1),1));
        fails("project_wiring_images_unavailable",old.readWiringImageCatalog(new ProjectReadView.Context("old",1),1));
        fails("project_images_unavailable",old.renderImage(new ProjectReadView.Context("old",1),1,KEY,100,100));
        fails("project_images_unavailable",old.exportImage(new ProjectReadView.Context("old",1),1,KEY,temp.resolve("old.png"),false,()->false));
    }
    @Test void wiringKindsAreOptInAndOwnedWithoutChangingLegacyCatalog() throws Exception {
        var app=model();var wiring=new Source(new Key(Kind.SCREEN_WIRING,"screen"),"Signal");
        var renderer=new Renderer(){public List<Source> catalog(AppModel snapshot){return List.of(SOURCE,wiring);}};
        var raw=new ModelProjectReadView(app,null,renderer);
        AddonHost delegate=new AddonHost(){public Optional<ProjectReadView>projectReadView(){return Optional.of(raw);}public Path dataDirectory(){return temp;}
            public ProjectContext currentProject(){throw new AssertionError();}public List<DemandSource>demandSources(){throw new AssertionError();}public DemandSnapshot readDemand(String id){throw new AssertionError();}};
        try(var owner=new ScopedAddonHost(delegate)){
            var view=owner.projectReadView().orElseThrow();var s=get(view.readSnapshot(null));
            assertEquals(List.of(SOURCE),get(view.readImageCatalog(s.context(),s.revision())).sources());
            assertEquals(List.of(wiring),get(view.readWiringImageCatalog(s.context(),s.revision())).sources());
            owner.close();fails("module_disabled",view.readWiringImageCatalog(s.context(),s.revision()));
        }
    }
}
