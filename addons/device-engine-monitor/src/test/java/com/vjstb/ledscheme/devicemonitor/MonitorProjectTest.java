package com.vjstb.ledscheme.devicemonitor;

import com.vjstb.ledscheme.addon.*;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.nio.file.Path;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.*;
import java.util.function.Consumer;
import javax.imageio.ImageIO;
import javax.swing.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
import static com.vjstb.ledscheme.devicemonitor.MonitorSessionTest.get;

class MonitorProjectTest {
    static ProjectReadView.DeviceReference ref(String kind,String id,String link,String sheet){
        return new ProjectReadView.DeviceReference(kind,id,link,null,null,sheet,id,"controller",List.of(),List.of());
    }
    static ProjectReadView.Snapshot snapshot(long revision){return new ProjectReadView.Snapshot(new ProjectReadView.Context("view",1),revision,
            new AddonHost.ProjectContext("project","Show","scene","Main"),List.of(new ProjectReadView.Sheet("main","Main","SIGNAL")),
            List.of(ref("schemaNode","screen1",null,"main"),ref("schemaNode","controller",null,"main"),
                    ref("schemaNode","screen2",null,"main"),ref("schemaNode","other",null,"other-sheet"),
                    ref("networkPlacement","net1","controller",null)));}
    static ProjectReadView.SignalEdge edge(String id,String from,String to){return new ProjectReadView.SignalEdge(id,"main",from,to,null,null,null,null,"",1,null,null);}
    static ProjectReadView.SignalTopology topology(ProjectReadView.Snapshot s){
        return new ProjectReadView.SignalTopology(s.context(),s.revision(),s.project(),s.sheets(),s.devices().stream().filter(r->r.sourceKind().equals("schemaNode"))
                .map(r->new ProjectReadView.SignalNode(r,r.sourceId().startsWith("screen")?r.sourceId():null)).toList(),
                List.of(edge("a","controller","screen1"),edge("b","screen2","controller"),edge("dangling","missing","controller")));
    }
    static ProjectDiagrams.Key key(){return new ProjectDiagrams.Key(ProjectDiagrams.Kind.SIGNAL,"main");}
    static ProjectDiagrams.Catalog catalog(ProjectReadView.Snapshot s){return new ProjectDiagrams.Catalog(s.context(),s.revision(),s.project(),
            List.of(new ProjectDiagrams.Source(key(),"Main")),List.of(new ProjectDiagrams.Screen("screen1","Screen 1"),new ProjectDiagrams.Screen("screen2","Screen 2")));}
    static Map<String,Object> binding(String kind,String id,String device){return Map.of("sourceKind",kind,"sourceId",id,"deviceId",device,"adapterId","fixture");}
    static Map<String,Object> feed(){return new LinkedHashMap<>(Map.of("schemaVersion",1,"state","ready","projectId","project","sceneId","scene","ageMs",0,"ttlMs",2500,
            "bindings",List.of(binding("schemaNode","controller","fixture:1"),binding("networkPlacement","net1","fixture:1"),binding("schemaNode","other","fixture:2"))));}
    static MonitorSnapshot cache(){var one=MonitorSnapshotTest.device(Map.of("process.running",MonitorSnapshotTest.field(true,"observed",0,60_000)),List.of());
        var two=new LinkedHashMap<>(one);two.put("deviceId","fixture:2");var raw=MonitorSnapshotTest.snapshot(one);raw.put("devices",List.of(one,two));return MonitorSnapshot.read(raw);}
    static MonitorProject.Data data(){var s=snapshot(1);return new MonitorProject.Data(s,topology(s),catalog(s),MonitorProject.parse(feed(),s),null,null,Long.MAX_VALUE,null);}
    static class Host implements AddonHost,AddonServices {
        volatile ProjectReadView.Snapshot snapshot=MonitorProjectTest.snapshot(1);
        volatile Map<String,Object> bindings=feed();
        volatile Consumer<ProjectReadView.Invalidation> invalidate=token->{};
        final MonitorSessionTest.Bridge engine=new MonitorSessionTest.Bridge();
        final AtomicInteger images=new AtomicInteger(),viewClosed=new AtomicInteger(),acquired=new AtomicInteger(),released=new AtomicInteger();
        volatile boolean changeDuringRender;
        public Path dataDirectory(){throw new AssertionError("No private files");}
        public ProjectContext currentProject(){throw new AssertionError("No synchronous context");}
        public List<DemandSource>demandSources(){return List.of();}
        public DemandSnapshot readDemand(String id){throw new AssertionError();}
        public Optional<AddonServices> addonServices(){return Optional.of(this);}
        public Optional<ProjectReadView> projectReadView(){assertFalse(SwingUtilities.isEventDispatchThread());return Optional.of(new ProjectReadView(){
            public CompletionStage<Snapshot> readSnapshot(Context expected){assertFalse(SwingUtilities.isEventDispatchThread());return CompletableFuture.completedFuture(snapshot);}
            public CompletionStage<SignalTopology> readSignalTopology(Context c,long r){return CompletableFuture.completedFuture(topology(snapshot));}
            public CompletionStage<ProjectDiagrams.Catalog> readDiagramCatalog(Context c,long r){return CompletableFuture.completedFuture(catalog(snapshot));}
            public CompletionStage<ProjectDiagrams.Preview> renderDiagram(Context c,long r,ProjectDiagrams.Key key,int w,int h){
                assertFalse(SwingUtilities.isEventDispatchThread());images.incrementAndGet();
                try{var bytes=new ByteArrayOutputStream();ImageIO.write(new BufferedImage(600,300,BufferedImage.TYPE_INT_RGB),"PNG",bytes);
                    var preview=new ProjectDiagrams.Preview(c,r,key,600,300,bytes.toByteArray(),List.of(new ProjectDiagrams.Anchor("schemaNode","controller",80,80,150,60)));
                    if(changeDuringRender)snapshot=MonitorProjectTest.snapshot(r+1);
                    return CompletableFuture.completedFuture(preview);
                }catch(Exception e){return CompletableFuture.failedFuture(e);}
            }
            public AutoCloseable subscribeInvalidations(Consumer<Invalidation> callback){invalidate=callback;return ()->invalidate=token->{};}
            public void close(){viewClosed.incrementAndGet();}
        });}
        public Handle open(String publisher,String name,int major){
            assertFalse(SwingUtilities.isEventDispatchThread());if(publisher.equals("device-engine"))return engine.open(publisher,name,major);
            assertEquals("device-manager",publisher);assertEquals("bindings",name);
            return new Handle(){boolean retained,closed;
                public Descriptor descriptor(){return new Descriptor(publisher,name,1,"gen",Set.of("snapshot"));}
                public CompletionStage<Map<String,Object>> read(String op,Map<String,Object> input){return CompletableFuture.completedFuture(bindings);}
                public CompletionStage<AutoCloseable> retain(Map<String,Object> input){assertEquals(Map.of(),input);retained=true;acquired.incrementAndGet();return CompletableFuture.completedFuture(()->{});}
                public AutoCloseable subscribe(Runnable r){return ()->{};}
                public void close(){if(!closed){closed=true;if(retained)released.incrementAndGet();}}
            };
        }
    }
    @Test void scopeUsesSavedEdgesAndExplicitNetworkLinksWithoutCrossingAnotherScreen(){
        var data=data();var refs=MonitorProjection.references(data,"screen1",null);
        assertTrue(refs.contains(new MonitorProject.Reference("schemaNode","controller")));
        assertTrue(refs.contains(new MonitorProject.Reference("networkPlacement","net1")));
        assertFalse(refs.contains(new MonitorProject.Reference("schemaNode","screen2")));
        assertEquals(List.of("fixture:1"),MonitorProjection.devices(cache(),data,new MonitorProjection.Filter("screen1",null,null,MonitorProjection.Status.ALL),0).stream().map(MonitorSnapshot.Device::id).toList());
        assertTrue(MonitorProjection.devices(cache(),data,new MonitorProjection.Filter("screen1","other-sheet",null,MonitorProjection.Status.ALL),0).isEmpty());
    }
    @Test void filtersCombineSourceScopeAndActualDataQuality(){
        var snapshot=cache();var data=data();
        assertEquals(2,MonitorProjection.devices(snapshot,data,MonitorProjection.Filter.all(),0).size());
        assertEquals(1,MonitorProjection.devices(snapshot,data,new MonitorProjection.Filter(null,"main","fixture",MonitorProjection.Status.CURRENT),0).size());
        assertTrue(MonitorProjection.devices(snapshot,data,new MonitorProjection.Filter(null,null,"wrong",MonitorProjection.Status.ALL),0).isEmpty());
        assertTrue(MonitorProjection.devices(snapshot.aged(70_000),data,new MonitorProjection.Filter(null,null,null,MonitorProjection.Status.CURRENT),0).isEmpty());
        assertEquals(2,MonitorProjection.devices(snapshot.aged(70_000),data,new MonitorProjection.Filter(null,null,null,MonitorProjection.Status.STALE),0).size());
    }
    @Test void backupReadyIsNotBackupActiveAndExpiredFactsAreNotActiveFaults(){
        var device=MonitorSnapshot.read(MonitorPanelTest.portCache()).devices().getFirst();
        assertFalse(MonitorProjection.matches(device,MonitorProjection.Status.BACKUP_ACTIVE));
        var fields=new LinkedHashMap<String,Object>();fields.put("active",MonitorSnapshotTest.field(true,"observed",0,100));fields.put("link",MonitorSnapshotTest.field("down","observed",0,100));
        device=MonitorSnapshot.read(MonitorSnapshotTest.snapshot(MonitorSnapshotTest.device(fields,List.of(Map.of("id","p","label","LED","role","LED_DATA","metrics",Map.of("backupActive","active","link","link")))))).devices().getFirst();
        assertTrue(MonitorProjection.matches(device,MonitorProjection.Status.BACKUP_ACTIVE));assertTrue(MonitorProjection.matches(device,MonitorProjection.Status.LINK_DOWN));
        assertFalse(MonitorProjection.matches(device.aged(101),MonitorProjection.Status.BACKUP_ACTIVE));assertFalse(MonitorProjection.matches(device.aged(101),MonitorProjection.Status.LINK_DOWN));
    }
    @Test void malformedStaleForeignAndDuplicateBindingsCannotReachOverlay(){
        for(var change:List.<Map<String,Object>>of(Map.of("sceneId","other"),Map.of("ageMs",2500),Map.of("bindings",List.of(binding("schemaNode","controller","fixture:1"),binding("schemaNode","controller","fixture:2"))))){
            var raw=feed();raw.putAll(change);assertThrows(RuntimeException.class,()->MonitorProject.parse(raw,snapshot(1)));
        }
        var raw=feed();raw.put("bindings",List.of(binding("schemaNode","deleted","fixture:1")));assertTrue(MonitorProject.parse(raw,snapshot(1)).isEmpty());
        var d=data();assertNull(MonitorProjection.bound(new MonitorProject.Reference("schemaNode","controller"),d,cache(),Long.MAX_VALUE));
    }
    @Test void imageIsCachedPerRevisionAndInvalidationRejectsOldDiagramImmediately()throws Exception{
        var host=new Host();var session=new MonitorSession((AddonHost)host,()->{});
        try{var first=get(session.refresh());assertNotNull(first.project());assertTrue(session.projectCurrent(first));get(session.refresh());assertEquals(1,host.images.get());
            host.snapshot=snapshot(2);host.invalidate.accept(new ProjectReadView.Invalidation(host.snapshot.context(),2));
            assertFalse(session.projectCurrent(first));var next=get(session.refresh());assertTrue(session.projectCurrent(next));assertEquals(2,host.images.get());
        }finally{MonitorSessionTest.close(session);}
        assertEquals(1,host.acquired.get());assertEquals(1,host.released.get());assertEquals(1,host.viewClosed.get());assertEquals(0,host.engine.acquired.get());
    }
    @Test void loadingBindingFeedKeepsItsLeaseUntilReadyInsteadOfRestartingForever()throws Exception{
        var host=new Host();host.bindings=Map.of("state","loading");var session=new MonitorSession((AddonHost)host,()->{});
        try{assertEquals("bindings_unavailable",get(session.refresh()).project().problem());host.bindings=feed();
            assertNull(get(session.refresh()).project().problem());assertEquals(1,host.acquired.get());
        }finally{MonitorSessionTest.close(session);}
    }
    @Test void projectChangedDuringImageReadReturnsNoMixedSnapshot()throws Exception{
        var host=new Host();host.changeDuringRender=true;var session=new MonitorSession((AddonHost)host,()->{});
        try{var state=get(session.refresh());assertNull(state.project());assertEquals("context_changed",state.projectProblem().code());}
        finally{MonitorSessionTest.close(session);}
    }
}
