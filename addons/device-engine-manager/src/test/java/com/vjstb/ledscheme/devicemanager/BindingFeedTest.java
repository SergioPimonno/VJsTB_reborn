package com.vjstb.ledscheme.devicemanager;

import com.vjstb.ledscheme.addon.*;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import static org.junit.jupiter.api.Assertions.*;
import static com.vjstb.ledscheme.devicemanager.DeviceBindings.*;

/** Other packages may consume confirmed bindings, but never read Manager's private files. */
class BindingFeedTest {
    @TempDir Path temp;
    class Host implements AddonHost {
        final AtomicInteger opened=new AtomicInteger(),reads=new AtomicInteger(),closed=new AtomicInteger();
        volatile ProjectReadView.Snapshot snapshot=ManagerSessionTest.project(1);
        public Path dataDirectory(){return temp;}
        public ProjectContext currentProject(){return snapshot.project();}
        public List<DemandSource>demandSources(){return List.of();}
        public DemandSnapshot readDemand(String id){throw new AssertionError();}
        public Optional<ProjectReadView> projectReadView(){opened.incrementAndGet();return Optional.of(new ProjectReadView(){
            public CompletionStage<Snapshot> readSnapshot(Context expected){reads.incrementAndGet();return CompletableFuture.completedFuture(snapshot);}
            public AutoCloseable subscribeInvalidations(java.util.function.Consumer<Invalidation> callback){return ()->{};}
            public void close(){closed.incrementAndGet();}
        });}
    }
    static Map<String,Object> ready(BindingFeed feed)throws Exception{
        long end=System.nanoTime()+TimeUnit.SECONDS.toNanos(3);Map<String,Object> value;
        do{value=feed.snapshot();if(value.get("state").equals("ready"))return value;Thread.sleep(5);}while(System.nanoTime()<end);
        throw new AssertionError(value);
    }
    @Test void installReadAndSubscriptionArePassiveAndTwoLeasesShareOneView()throws Exception{
        var host=new Host();try(var feed=new BindingFeed(host)){
            var service=feed.service();try(var sub=service.invalidations().subscribe(()->{})){
                assertEquals("idle",service.reader().read("snapshot",Map.of()).get("state"));assertEquals(0,host.opened.get());
                var first=feed.retain();var second=feed.retain();ready(feed);assertEquals(1,host.opened.get());first.close();assertEquals(0,host.closed.get());
                second.close();assertEquals(1,host.closed.get());assertEquals("idle",feed.snapshot().get("state"));
            }
        }
        assertFalse(Files.exists(temp.resolve("bindings")));
    }
    @Test void persistedBindingsArePublishedWithExactScopeAndDeletedReferencesDisappear()throws Exception{
        var host=new Host();var store=new BindingStore(temp.resolve("bindings"));var ref=Reference.of(ManagerSessionTest.SOURCE);
        store.bind(host.snapshot,host.snapshot.context(),0,new Binding(ref,"sim:1","fixture-adapter"));
        try(var feed=new BindingFeed(host);var lease=feed.retain()){
            var snapshot=ready(feed);assertEquals("p",snapshot.get("projectId"));assertEquals("s",snapshot.get("sceneId"));
            var row=(Map<?,?>)((List<?>)snapshot.get("bindings")).getFirst();assertEquals("sim:1",row.get("deviceId"));assertEquals("schemaNode",row.get("sourceKind"));
        }
        host.snapshot=new ProjectReadView.Snapshot(host.snapshot.context(),2,host.snapshot.project(),List.of(),List.of());
        try(var feed=new BindingFeed(host);var lease=feed.retain()){assertTrue(((List<?>)ready(feed).get("bindings")).isEmpty());}
    }
    @Test void ambiguousProjectReferencesNeverPublishADeviceAssociation()throws Exception{
        var host=new Host();var store=new BindingStore(temp.resolve("bindings"));store.bind(host.snapshot,host.snapshot.context(),0,new Binding(Reference.of(ManagerSessionTest.SOURCE),"sim:1","fixture-adapter"));
        host.snapshot=new ProjectReadView.Snapshot(host.snapshot.context(),2,host.snapshot.project(),List.of(),List.of(ManagerSessionTest.SOURCE,ManagerSessionTest.SOURCE));
        try(var feed=new BindingFeed(host);var lease=feed.retain()){assertTrue(((List<?>)ready(feed).get("bindings")).isEmpty());}
    }
    @Test void contextChangeDuringReadDoesNotPublishOldSceneBindings()throws Exception{
        var host=new Host(){public Optional<ProjectReadView> projectReadView(){return Optional.of(new ProjectReadView(){
            int calls;
            public CompletionStage<Snapshot> readSnapshot(Context expected){return CompletableFuture.completedFuture(
                    new Snapshot(new Context("host",1),++calls,snapshot.project(),List.of(),List.of(ManagerSessionTest.SOURCE)));}
            public AutoCloseable subscribeInvalidations(java.util.function.Consumer<Invalidation> callback){return ()->{};}
            public void close(){}
        });}};
        try(var feed=new BindingFeed(host);var lease=feed.retain()){
            long end=System.nanoTime()+TimeUnit.SECONDS.toNanos(2);
            while(!feed.snapshot().get("state").equals("error")&&System.nanoTime()<end)Thread.sleep(5);
            assertEquals("error",feed.snapshot().get("state"));assertFalse(feed.snapshot().containsKey("bindings"));
        }
    }
}
