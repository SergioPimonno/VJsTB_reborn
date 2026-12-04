package com.vjstb.ledscheme.blackbox;

import com.vjstb.ledscheme.addon.*;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.*;
import javax.swing.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import static org.junit.jupiter.api.Assertions.*;

class BlackBoxSessionTest {
    @TempDir Path temp;
    class Host implements AddonHost {
        volatile boolean fail;
        volatile CompletableFuture<Map<String,Object>> gate;
        volatile ProjectContext context=JournalProjectionTest.PROJECT;
        final AtomicInteger reads=new AtomicInteger(),opens=new AtomicInteger(),closed=new AtomicInteger();
        volatile Runnable notification=()->{};
        public Path dataDirectory(){return temp;}
        public ProjectContext currentProject(){throw new AssertionError("Use asynchronous context");}
        public List<DemandSource>demandSources(){return List.of();}
        public DemandSnapshot readDemand(String id){throw new AssertionError();}
        public Optional<ProjectReadView> projectReadView(){assertFalse(SwingUtilities.isEventDispatchThread());return Optional.of(new ProjectReadView(){
            public CompletionStage<Snapshot> readSnapshot(Context expected){assertFalse(SwingUtilities.isEventDispatchThread());return CompletableFuture.completedFuture(new Snapshot(new Context("view",1),1,context,List.of()));}
            public AutoCloseable subscribeInvalidations(java.util.function.Consumer<Invalidation> callback){return ()->{};}
            public void close(){closed.incrementAndGet();}
        });}
        public Optional<AddonServices> addonServices(){return Optional.of((publisher,service,major)->{
            assertFalse(SwingUtilities.isEventDispatchThread());assertEquals("device-engine",publisher);assertEquals("telemetry",service);opens.incrementAndGet();
            return new AddonServices.Handle(){
                public AddonServices.Descriptor descriptor(){return new AddonServices.Descriptor(publisher,service,1,"gen",Set.of("snapshot"));}
                public CompletionStage<Map<String,Object>> read(String op,Map<String,Object> input){assertFalse(SwingUtilities.isEventDispatchThread());reads.incrementAndGet();
                    return gate!=null?gate:fail?CompletableFuture.failedFuture(new AddonException("service_unavailable","Secret raw error")):CompletableFuture.completedFuture(JournalProjectionTest.values(false));}
                public CompletionStage<AutoCloseable> retain(Map<String,Object> input){throw new AssertionError("Recorder must not acquire physical monitoring");}
                public AutoCloseable subscribe(Runnable callback){notification=callback;return ()->notification=()->{};}
                public void close(){closed.incrementAndGet();}
            };
        });}
    }
    static <T>T get(CompletionStage<T> stage)throws Exception{return stage.toCompletableFuture().get(8,TimeUnit.SECONDS);}
    static void until(java.util.function.BooleanSupplier ready)throws Exception{long end=System.nanoTime()+TimeUnit.SECONDS.toNanos(4);while(!ready.getAsBoolean()&&System.nanoTime()<end)Thread.sleep(10);assertTrue(ready.getAsBoolean());}
    static void close(BlackBoxSession session)throws Exception{session.close();get(session.termination());}
    @Test void passiveHistoryAndConstructionDoNotStartRecordingOrDeviceReads()throws Exception{
        var host=new Host();var session=new BlackBoxSession(host,()->{});
        try{assertFalse(Files.exists(temp.resolve("journal")));assertTrue(get(session.history(JournalStore.Filter.all(),Long.MAX_VALUE)).entries().isEmpty());assertEquals(0,host.reads.get());assertFalse(Files.exists(temp.resolve("journal")));}
        finally{close(session);}
    }
    @Test void startIncidentStopAndRestartUseOnlyCacheAndPreserveDiskHistory()throws Exception{
        var host=new Host();var session=new BlackBoxSession(host,()->{});
        try{
            var start=new AtomicReference<CompletionStage<Void>>();SwingUtilities.invokeAndWait(()->start.set(session.start()));get(start.get());assertTrue(session.state().recording());
            get(session.start());assertEquals(1,host.opens.get());get(session.incident("Кабинет погас"));get(session.stop());assertFalse(session.state().recording());
            var page=get(session.history(new JournalStore.Filter(null,null,null,null,"incident"),Long.MAX_VALUE));assertEquals(1,page.entries().size());assertTrue(page.entries().getFirst().record().payload().contains("Кабинет погас"));
            long last=get(session.history(JournalStore.Filter.all(),Long.MAX_VALUE)).entries().getFirst().sequence();get(session.start());get(session.stop());
            assertTrue(get(session.history(JournalStore.Filter.all(),Long.MAX_VALUE)).entries().getFirst().sequence()>last);
        }finally{close(session);}
        assertTrue(host.closed.get()>=4);
    }
    @Test void sourceFailureIsLoggedWithoutSecretMessageAndRecoveryAddsSnapshot()throws Exception{
        var host=new Host();var session=new BlackBoxSession(host,()->{});
        try{
            get(session.start());host.fail=true;host.notification.run();until(()->"service_unavailable".equals(session.state().error()));
            assertTrue(session.state().recording());var faults=get(session.history(new JournalStore.Filter(null,null,null,null,"source_error"),Long.MAX_VALUE));
            assertEquals(1,faults.entries().size());assertFalse(faults.entries().getFirst().record().payload().contains("Secret"));
            host.fail=false;until(()->session.state().error()==null);get(session.stop());
            assertTrue(get(session.history(new JournalStore.Filter(null,null,null,null,"snapshot"),Long.MAX_VALUE)).entries().size()>=2);
        }finally{close(session);}
    }
    @Test void closeFlushesStopAndReleasesResourcesWithoutBlockingEdt()throws Exception{
        var host=new Host();var session=new BlackBoxSession(host,()->{});get(session.start());
        SwingUtilities.invokeAndWait(session::close);get(session.termination());assertFalse(session.state().recording());
        try(var store=new JournalStore(temp.resolve("journal"),JournalStore.Policy.defaults())){assertEquals("stopped",store.query(JournalStore.Filter.all(),Long.MAX_VALUE,1).getFirst().record().kind());}
        assertThrows(ExecutionException.class,()->get(session.start()));
    }
    @Test void exportContainsExactlySelectedPageEscapesTextAndNeverOverwrites()throws Exception{
        var host=new Host();var session=new BlackBoxSession(host,()->{});
        try{
            get(session.start());get(session.incident("<script>alert('x')</script>"));get(session.stop());
            var page=get(session.history(new JournalStore.Filter(null,null,null,null,"incident"),Long.MAX_VALUE));var target=temp.resolve("report.html");
            get(session.export(page,target,Locale.forLanguageTag("ru")));var html=Files.readString(target);
            assertTrue(html.contains("Записей: 1"));assertTrue(html.contains("&lt;script&gt;"));assertFalse(html.contains("<script>"));
            assertThrows(ExecutionException.class,()->get(session.export(page,target,Locale.ENGLISH)));assertEquals(html,Files.readString(target));
            try(var files=Files.list(temp)){assertFalse(files.anyMatch(p->p.getFileName().toString().endsWith(".part")));}
        }finally{close(session);}
    }
    @Test void slowSourceBoundsQueuedWorkAndReportsDelayedSamples()throws Exception{
        var host=new Host();var session=new BlackBoxSession(host,()->{});
        try{
            get(session.start());int initial=host.reads.get();var gate=new CompletableFuture<Map<String,Object>>();host.gate=gate;host.notification.run();
            until(()->host.reads.get()>initial);
            var requests=new ArrayList<CompletionStage<BlackBoxSession.Page>>();
            for(int i=0;i<20;i++)requests.add(session.history(JournalStore.Filter.all(),Long.MAX_VALUE));
            assertEquals(12,requests.stream().filter(r->r.toCompletableFuture().isCompletedExceptionally()).count());
            Thread.sleep(1100);host.gate=null;gate.complete(JournalProjectionTest.values(false));
            for(var request:requests)if(!request.toCompletableFuture().isCompletedExceptionally())get(request);
            until(()->session.state().delayedTicks()>0);get(session.stop());
            var gaps=get(session.history(new JournalStore.Filter(null,null,null,null,"gap"),Long.MAX_VALUE));
            assertTrue(gaps.entries().stream().anyMatch(e->e.record().payload().contains("sampling_delayed")));
        }finally{if(host.gate!=null)host.gate.complete(JournalProjectionTest.values(false));close(session);}
    }
}
