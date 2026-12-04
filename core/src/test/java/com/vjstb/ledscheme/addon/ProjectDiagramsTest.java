package com.vjstb.ledscheme.addon;

import java.awt.image.BufferedImage;
import java.nio.file.Path;
import java.util.*;
import java.util.concurrent.*;
import javax.swing.SwingUtilities;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import static org.junit.jupiter.api.Assertions.*;

/** Diagram geometry and pixels must belong to one immutable project revision. */
class ProjectDiagramsTest {
    @TempDir Path temp;
    static final ProjectDiagrams.Key KEY=new ProjectDiagrams.Key(ProjectDiagrams.Kind.SIGNAL,"sheet");
    static class Renderer extends ProjectImagesTest.Renderer {
        public List<ProjectDiagrams.Source> diagrams(com.vjstb.ledscheme.service.AppModel snapshot){
            assertFalse(SwingUtilities.isEventDispatchThread());captured=snapshot;return List.of(new ProjectDiagrams.Source(KEY,"Signal"));
        }
        public ProjectDiagrams.Rendered diagram(com.vjstb.ledscheme.service.AppModel snapshot,ProjectDiagrams.Key key,int width,int height){
            assertFalse(SwingUtilities.isEventDispatchThread());captured=snapshot;
            return new ProjectDiagrams.Rendered(new BufferedImage(32,32,BufferedImage.TYPE_INT_RGB),
                    List.of(new ProjectDiagrams.Anchor("schemaNode","node",4,5,8,9)));
        }
    }
    @Test void catalogAndPixelsAreDetachedAndAnchorsRemainImmutable()throws Exception{
        var fixture=new ProjectImagesTest();fixture.temp=temp;var app=fixture.model();var renderer=new Renderer();
        try(var view=new ModelProjectReadView(app,null,renderer)){
            var s=ProjectImagesTest.get(view.readSnapshot(null));var c=ProjectImagesTest.get(view.readDiagramCatalog(s.context(),s.revision()));
            assertEquals(KEY,c.sources().getFirst().key());assertNotSame(app,renderer.captured);
            var p=ProjectImagesTest.get(view.renderDiagram(s.context(),s.revision(),KEY,64,64));
            assertEquals(4,p.anchors().getFirst().x());assertEquals(32,p.width());
            byte[] data=p.png();data[0]=0;assertEquals((byte)0x89,p.png()[0]);
            assertThrows(UnsupportedOperationException.class,()->p.anchors().clear());
        }
    }
    @Test void changedContextRevisionAndOversizedRasterAreRejected()throws Exception{
        var fixture=new ProjectImagesTest();fixture.temp=temp;var app=fixture.model();
        try(var view=new ModelProjectReadView(app,null,new Renderer())){
            var s=ProjectImagesTest.get(view.readSnapshot(null));
            ProjectImagesTest.fails("revision_changed",view.renderDiagram(s.context(),s.revision()+1,KEY,64,64));
            ProjectImagesTest.fails("invalid_image",view.renderDiagram(s.context(),s.revision(),KEY,2049,64));
            ProjectImagesTest.edt(()->app.selectScene(app.addScene("Other")));
            ProjectImagesTest.fails("context_changed",view.readDiagramCatalog(s.context(),s.revision()));
        }
    }
    @Test void inFlightDiagramIsRevokedWhenOwnerCloses()throws Exception{
        var fixture=new ProjectImagesTest();fixture.temp=temp;var app=fixture.model();var started=new CountDownLatch(1);var released=new CountDownLatch(1);
        var renderer=new Renderer(){public ProjectDiagrams.Rendered diagram(com.vjstb.ledscheme.service.AppModel copy,ProjectDiagrams.Key key,int w,int h){
            started.countDown();try{released.await();}catch(InterruptedException ignored){}return super.diagram(copy,key,w,h);
        }};
        try(var scope=new ScopedAddonHost(new ModelAddonHost(app,temp))){
            var view=scope.projectReadView().orElseThrow(); // Scoped defaults delegate to an actual model view.
            view.close();
        }
        try(var view=new ModelProjectReadView(app,null,renderer)){
            var s=ProjectImagesTest.get(view.readSnapshot(null));var result=view.renderDiagram(s.context(),s.revision(),KEY,64,64);
            assertTrue(started.await(2,TimeUnit.SECONDS));view.close();ProjectImagesTest.fails("host_closed",result);
        }finally{released.countDown();}
    }
    @Test void legacyRendererReportsUnavailableAndBadAnchorsAreRejected()throws Exception{
        var fixture=new ProjectImagesTest();fixture.temp=temp;var app=fixture.model();
        try(var view=new ModelProjectReadView(app,null,new ProjectImagesTest.Renderer())){
            var s=ProjectImagesTest.get(view.readSnapshot(null));ProjectImagesTest.fails("project_diagrams_unavailable",view.readDiagramCatalog(s.context(),s.revision()));
        }
        assertThrows(IllegalArgumentException.class,()->new ProjectDiagrams.Anchor("schemaNode","n",Double.NaN,0,1,1));
    }
}
