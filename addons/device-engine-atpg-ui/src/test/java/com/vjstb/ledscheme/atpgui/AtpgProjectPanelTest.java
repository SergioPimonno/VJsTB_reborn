package com.vjstb.ledscheme.atpgui;

import com.vjstb.ledscheme.addon.*;
import com.vjstb.ledscheme.addon.ProjectImages.*;
import java.awt.*;
import java.awt.image.BufferedImage;
import java.io.*;
import java.nio.file.*;
import java.util.*;
import java.util.List;
import java.util.concurrent.*;
import java.util.concurrent.atomic.*;
import java.util.function.*;
import javax.imageio.ImageIO;
import javax.swing.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.io.TempDir;
import static org.junit.jupiter.api.Assertions.*;

/** Host-image ownership and modal changes must not export stale geometry or hide completed files. */
class AtpgProjectPanelTest {
    @TempDir Path temp;
    final List<AutoCloseable> panels=new ArrayList<>();
    final FakeView view=new FakeView();
    final AtomicInteger opened=new AtomicInteger();
    static <T>T edt(Callable<T> code)throws Exception{return AtpgPanelTest.edt(code);}
    static Component find(Container p,String name){return AtpgPanelTest.find(p,name);}
    static void click(Container p,String key){((JButton)find(p,"project"+key)).doClick(0);}
    static String status(Container p){return ((JTextArea)find(p,"projectStatus")).getText();}
    AddonHost host(){return new AddonHost(){
        public Optional<ProjectReadView> projectReadView(){opened.incrementAndGet();return Optional.of(view);}
        public Path dataDirectory(){return temp;}public ProjectContext currentProject(){throw new AssertionError();}
        public List<DemandSource>demandSources(){throw new AssertionError();}public DemandSnapshot readDemand(String id){throw new AssertionError();}
    };}
    AtpgProjectPanel panel(AtpgPanel.SaveDialog save,AtpgProjectPanel.CropDialog crop)throws Exception{
        var p=edt(()->new AtpgProjectPanel(Locale.ENGLISH,host(),save,crop));panels.add(p);return p;
    }
    void settle(AtpgProjectPanel p)throws Exception{long end=System.nanoTime()+TimeUnit.SECONDS.toNanos(4);while(edt(p::busy)&&System.nanoTime()<end)Thread.sleep(5);assertFalse(edt(p::busy));}
    void ready(AtpgProjectPanel p)throws Exception{edt(()->{p.activate();return null;});settle(p);edt(()->{click(p,"Preview");return null;});settle(p);assertNotNull(edt(p::preview));}
    @AfterEach void close()throws Exception{edt(()->{for(var p:panels)p.close();return null;});}
    static final class FakeView implements ProjectReadView{
        final Context context=new Context("fixture",1);final AddonHost.ProjectContext project=new AddonHost.ProjectContext("p","Project","s","Scene");
        final Source source=new Source(new Key(Kind.CANVAS_MASK,"c"),"Canvas");
        Consumer<Invalidation> callback;int closed,unsubscribed;boolean cropped=true;volatile int previews,exports;boolean allow;
        CompletableFuture<Preview> delayed;Function<BooleanSupplier,Export> exportWork;
        public CompletionStage<Snapshot>readSnapshot(Context expected){return CompletableFuture.completedFuture(new Snapshot(context,1,project,List.of(),List.of()));}
        public CompletionStage<Catalog>readImageCatalog(Context expected,long revision){return CompletableFuture.completedFuture(new Catalog(context,1,project,List.of(source)));}
        public CompletionStage<Catalog>readWiringImageCatalog(Context expected,long revision){return CompletableFuture.completedFuture(new Catalog(context,1,project,List.of()));}
        Preview preview(){try{var bytes=new ByteArrayOutputStream();var image=new BufferedImage(10,6,BufferedImage.TYPE_INT_ARGB);image.setRGB(1,1,0xffff0000);ImageIO.write(image,"png",bytes);
            return new Preview(context,1,source,100,60,true,cropped,10,6,bytes.toByteArray());}catch(IOException e){throw new UncheckedIOException(e);}}
        public CompletionStage<Preview>renderImage(Context expected,long revision,Key key,int w,int h){previews++;return delayed!=null?delayed:CompletableFuture.completedFuture(preview());}
        public CompletionStage<Export>exportImage(Context expected,long revision,Key key,Path file,boolean crop,BooleanSupplier cancelled){exports++;allow=crop;
            try{if(exportWork!=null)return CompletableFuture.completedFuture(exportWork.apply(cancelled));if(cancelled.getAsBoolean())throw new CancellationException();Files.write(file,new byte[]{1,2,3},StandardOpenOption.CREATE_NEW);return CompletableFuture.completedFuture(new Export(context,1,source,100,60,true,cropped,file,3));}
            catch(Exception e){return CompletableFuture.failedFuture(e);}}
        public AutoCloseable subscribeInvalidations(Consumer<Invalidation> callback){this.callback=callback;SwingUtilities.invokeLater(()->{if(this.callback!=null)this.callback.accept(new Invalidation(context,1));});return ()->{unsubscribed++;this.callback=null;};}
        void change(){if(callback!=null)callback.accept(new Invalidation(new Context("fixture",2),2));}
        public void close(){closed++;}
    }
    @Test void workspaceAndPatternTabDoNotOpenProjectView()throws Exception{
        var workspace=edt(()->new AtpgWorkspace(Locale.ENGLISH,host()));panels.add(workspace);assertEquals(0,opened.get());
        edt(()->{((JTabbedPane)find(workspace,"atpgTabs")).setSelectedIndex(1);return null;});assertEquals(1,opened.get());
    }
    @Test void explicitCatalogPreviewAndCropExportKeepOriginalDimensions()throws Exception{
        var p=panel(owner->temp.resolve("out.png"),owner->true);assertEquals(0,opened.get());ready(p);
        assertEquals(100,edt(p::preview).sourceWidth());edt(()->{click(p,"Export");return null;});settle(p);
        assertTrue(view.allow);assertTrue(Files.exists(temp.resolve("out.png")));assertTrue(edt(()->status(p)).startsWith("PNG saved"));
    }
    @Test void declinedCropNeverOpensSaveChooserOrWrites()throws Exception{
        var p=panel(owner->{throw new AssertionError("Chooser after denied crop");},owner->false);ready(p);edt(()->{click(p,"Export");return null;});assertEquals(0,view.exports);
    }
    @Test void nonCroppedScreenDoesNotAskForCrop()throws Exception{
        view.cropped=false;var p=panel(owner->temp.resolve("screen.png"),owner->{throw new AssertionError("Unnecessary crop question");});ready(p);
        edt(()->{click(p,"Export");return null;});settle(p);assertFalse(view.allow);assertEquals(1,view.exports);
    }
    @Test void invalidationDuringSaveChooserCannotStartExport()throws Exception{
        var p=panel(owner->{view.change();return temp.resolve("stale.png");},owner->true);ready(p);edt(()->{click(p,"Export");return null;});
        assertEquals(0,view.exports);assertNull(edt(p::preview));assertEquals(1,view.closed);assertEquals(1,view.unsubscribed);assertFalse(Files.exists(temp.resolve("stale.png")));
    }
    @Test void closeDuringCropChooserCannotOpenSaveChooser()throws Exception{
        var p=panel(owner->{throw new AssertionError("Chooser after close");},owner->{((AtpgProjectPanel)owner).close();return true;});ready(p);
        edt(()->{click(p,"Export");return null;});assertEquals(0,view.exports);assertEquals(1,view.closed);
    }
    @Test void changedSceneDiscardsLatePreviewAndClosesSubscription()throws Exception{
        view.delayed=new CompletableFuture<>();var p=panel(owner->null,owner->false);edt(()->{p.activate();return null;});settle(p);
        edt(()->{click(p,"Preview");return null;});long end=System.nanoTime()+TimeUnit.SECONDS.toNanos(2);while(view.previews==0&&System.nanoTime()<end)Thread.sleep(5);assertEquals(1,view.previews);
        edt(()->{view.change();return null;});view.delayed.complete(view.preview());settle(p);assertNull(edt(p::preview));assertEquals(1,view.closed);assertEquals(1,view.unsubscribed);
        assertTrue(edt(()->status(p)).contains("changed"));
    }
    @Test void existingFileRemainsAndShowsSpecificError()throws Exception{
        Path target=temp.resolve("existing.png");Files.writeString(target,"keep");var p=panel(owner->target,owner->true);ready(p);edt(()->{click(p,"Export");return null;});settle(p);
        assertEquals("keep",Files.readString(target));assertTrue(edt(()->status(p)).contains("already exists"));
    }
    @Test void cancellationAfterPublicationStillReportsSavedFile()throws Exception{
        var started=new CountDownLatch(1);var released=new CountDownLatch(1);Path target=temp.resolve("saved.png");
        view.exportWork=cancelled->{try{Files.writeString(target,"saved");started.countDown();released.await();assertTrue(cancelled.getAsBoolean());return new Export(view.context,1,view.source,100,60,true,true,target,5);}catch(Exception e){throw new RuntimeException(e);}};
        var p=panel(owner->target,owner->true);ready(p);try{edt(()->{click(p,"Export");return null;});assertTrue(started.await(2,TimeUnit.SECONDS));edt(()->{click(p,"Cancel");return null;});released.countDown();settle(p);
            assertTrue(edt(()->status(p)).startsWith("PNG saved"));}finally{released.countDown();}
    }
    @Test void cancellationBeforePublicationReturnsNoFile()throws Exception{
        var started=new CountDownLatch(1);var released=new CountDownLatch(1);Path target=temp.resolve("cancelled.png");
        view.exportWork=cancelled->{started.countDown();try{released.await();}catch(InterruptedException e){Thread.currentThread().interrupt();}assertTrue(cancelled.getAsBoolean());throw new CancellationException();};
        var p=panel(owner->target,owner->true);ready(p);try{edt(()->{click(p,"Export");return null;});assertTrue(started.await(2,TimeUnit.SECONDS));edt(()->{click(p,"Cancel");return null;});released.countDown();settle(p);
            assertFalse(Files.exists(target));assertEquals("Operation cancelled",edt(()->status(p)));}finally{released.countDown();}
    }
    @Test void unavailableHostHasActionableStateWithoutWorker()throws Exception{
        var p=edt(()->new AtpgProjectPanel(Locale.ENGLISH,null,owner->null,owner->false));panels.add(p);edt(()->{p.activate();return null;});assertFalse(edt(p::busy));assertEquals("The project is unavailable.",edt(()->status(p)));
    }
    @Test void unsupportedLocaleFallsBackToEnglishWithoutOsLocale()throws Exception{
        var p=edt(()->new AtpgProjectPanel(Locale.JAPANESE,null,owner->null,owner->false));panels.add(p);edt(()->{p.activate();return null;});assertEquals("The project is unavailable.",edt(()->status(p)));
    }
}
