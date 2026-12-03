package com.vjstb.ledscheme.addon;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.vjstb.ledscheme.addon.ProjectImages.*;
import com.vjstb.ledscheme.model.*;
import com.vjstb.ledscheme.service.AppModel;
import com.vjstb.ledscheme.settings.*;
import com.vjstb.ledscheme.store.WorkspaceStore;
import com.vjstb.ledscheme.ui.*;
import java.awt.image.BufferedImage;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.CancellationException;
import java.util.concurrent.atomic.AtomicInteger;
import javax.imageio.ImageIO;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.io.TempDir;
import static org.junit.jupiter.api.Assertions.*;

/** Use the existing renderer as the reference: project images must not create another mask implementation. */
class MaskProjectImageRendererTest {
    @TempDir Path temp;
    AppModel app; SettingsManager settings; CabinetType type; Screen screen; ContentCanvas canvas;
    @BeforeEach void fixture() {
        app=new AppModel(new WorkspaceStore(temp.resolve("workspace.json").toFile()));
        settings=new SettingsManager(new SettingsStore(temp.resolve("settings.json").toFile()));
        type=new CabinetType();type.setName("Fixture");type.setResolutionWidth(128);type.setResolutionHeight(128);app.addCabinetType(type);
        app.selectProject(app.addProject("P"));app.selectScene(app.addScene("A"));
        screen=app.addScreen("Screen",type.getId(),2,2,0,0);screen.getCabinets().get(1).setHidden(true);
        canvas=app.addCanvas("Canvas",320,240);app.addScreenToCanvas(canvas,screen.getId(),100,60);
    }
    MaskProjectImageRenderer renderer(){return new MaskProjectImageRenderer(()->settings);}
    static void samePixels(BufferedImage expected,BufferedImage actual){
        assertEquals(expected.getWidth(),actual.getWidth());assertEquals(expected.getHeight(),actual.getHeight());
        for(int y=0;y<expected.getHeight();y++)for(int x=0;x<expected.getWidth();x++)assertEquals(expected.getRGB(x,y),actual.getRGB(x,y),x+","+y);
    }
    @Test void catalogListsSourcesWithoutReadingPreferencesOrMutatingScene() throws Exception {
        var calls=new AtomicInteger();var renderer=new MaskProjectImageRenderer(()->{calls.incrementAndGet();return settings;});
        var mapper=new ObjectMapper();String original=mapper.writeValueAsString(app.getCurrentScene());var sources=renderer.catalog(app);
        assertEquals(4,sources.size());assertEquals(Set.of(Kind.SCREEN_MASK,Kind.CANVAS_MASK,Kind.CANVAS_GAPS,Kind.CANVAS_OVERLAY),new HashSet<>(sources.stream().map(s->s.key().kind()).toList()));
        assertEquals(0,calls.get());assertEquals(original,mapper.writeValueAsString(app.getCurrentScene()));
    }
    @Test void screenMaskMatchesExistingThumbnailAndPngPixelsIncludingHiddenCabinet() throws Exception {
        var prepared=renderer().prepare(app,new Key(Kind.SCREEN_MASK,screen.getId()));
        var existing=MaskImage.screen(screen,type,app.getWorkspace(),PixelGridRenderer.GridRenderOptions.defaultForScreen(screen));
        assertEquals(256,prepared.width());assertEquals(256,prepared.height());assertFalse(prepared.alpha());assertFalse(prepared.cropped());
        samePixels(existing.thumbnail(140,90),prepared.thumbnail(140,90));Path png=temp.resolve("mask.png");prepared.writePng(png,()->false);
        samePixels(existing.render(1),ImageIO.read(png.toFile()));
    }
    @Test void allCanvasKindsReuseExistingMasksAndKeepAlphaCropAndPixelDimensions() throws Exception {
        for(Kind kind:List.of(Kind.CANVAS_MASK,Kind.CANVAS_GAPS,Kind.CANVAS_OVERLAY)){
            var prepared=renderer().prepare(app,new Key(kind,canvas.getId()));MaskImage existing=switch(kind){
                case CANVAS_MASK->MaskImage.canvas(canvas,app.getCurrentScene(),app,settings);
                case CANVAS_GAPS->MaskImage.canvasGap(canvas,app.getCurrentScene(),app);
                case CANVAS_OVERLAY->MaskImage.canvasOverlay(canvas,app.getCurrentScene(),app);
                default->throw new AssertionError();};
            assertTrue(prepared.cropped());assertEquals(existing.alpha(),prepared.alpha());samePixels(existing.thumbnail(130,100),prepared.thumbnail(130,100));
            Path png=temp.resolve(kind+".png");prepared.writePng(png,()->false);samePixels(existing.render(1),ImageIO.read(png.toFile()));
        }
    }
    @Test void missingTypeOrDanglingPlacementIsReportedInsteadOfSilentlyDisappearing() {
        var renderer=renderer();canvas.getPlacements().getFirst().setScreenId("missing");
        assertEquals("image_source_missing",assertThrows(AddonException.class,()->renderer.prepare(app,new Key(Kind.CANVAS_MASK,canvas.getId()))).code());
        screen.setCabinetTypeId("missing");assertEquals("image_type_missing",assertThrows(AddonException.class,()->renderer.prepare(app,new Key(Kind.SCREEN_MASK,screen.getId()))).code());
    }
    @Test void meshHeightAndVeryWideCanvasKeepNativeResolution() throws Exception {
        app.setMaskMesh(screen,true);var prepared=renderer().prepare(app,new Key(Kind.SCREEN_MASK,screen.getId()));assertEquals(512,prepared.height());
        // Existing imported/legacy dimensions: the editor's 30K creation policy is not a renderer limit.
        var wide=app.addCanvas("Wide",30_000,3);wide.setWidthPx(30_001);var image=renderer().prepare(app,new Key(Kind.CANVAS_GAPS,wide.getId()));Path file=temp.resolve("wide.png");image.writePng(file,()->false);
        var png=ImageIO.read(file.toFile());assertEquals(30_001,png.getWidth());assertEquals(3,png.getHeight());assertEquals(0xff000000,png.getRGB(30_000,2));
    }
    @Test void cancelledStreamingWriteCleansItsTemporaryDestination() throws Exception {
        var prepared=renderer().prepare(app,new Key(Kind.SCREEN_MASK,screen.getId()));Path file=temp.resolve("cancelled.png");
        assertThrows(CancellationException.class,()->prepared.writePng(file,()->true));assertFalse(Files.exists(file));
    }
    @Test void extremePlacementCoordinatesCannotHideClippingThroughIntegerOverflow() {
        for(int x:new int[]{Integer.MAX_VALUE,Integer.MIN_VALUE}) {
            canvas.getPlacements().getFirst().setX(x);
            assertEquals("invalid_image",assertThrows(AddonException.class,()->renderer().prepare(app,new Key(Kind.CANVAS_MASK,canvas.getId()))).code());
        }
    }
}
