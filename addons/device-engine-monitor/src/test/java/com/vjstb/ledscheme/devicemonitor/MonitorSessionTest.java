package com.vjstb.ledscheme.devicemonitor;

import com.vjstb.ledscheme.addon.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.*;
import javax.swing.SwingUtilities;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

/** Guards shared collector ownership, bounded requests and source-specific failures. */
class MonitorSessionTest {
    static Map<String,Object> cache(){return MonitorSnapshotTest.snapshot(MonitorSnapshotTest.device(
            Map.of("process.running",MonitorSnapshotTest.field(true,"observed",2,100)),List.of()));}
    static Map<String,Object> target(){return Map.of("id","fixture:1","label","Fixture","deviceId","sim:1","adapterId","fixture","sourceKind","simulation");}
    static class Bridge implements AddonServices {
        volatile String generation="g1";volatile Map<String,Object> snapshot=cache(),targets=Map.of("targets",List.of(target()));
        volatile CompletableFuture<Map<String,Object>> blockedRead;
        volatile CompletableFuture<AutoCloseable> blockedRetain;
        volatile boolean failRead,failRelease;
        final AtomicInteger reads=new AtomicInteger(),opens=new AtomicInteger(),acquired=new AtomicInteger(),released=new AtomicInteger();
        final AtomicInteger handlesClosed=new AtomicInteger(),subscriptionsClosed=new AtomicInteger();
        final CountDownLatch reading=new CountDownLatch(1),retaining=new CountDownLatch(1);
        volatile Runnable notification=()->{};
        public Handle open(String publisher,String name,int major) {
            assertFalse(SwingUtilities.isEventDispatchThread());assertEquals("device-engine",publisher);assertEquals(1,major);
            opens.incrementAndGet();String openedGeneration=generation;
            return new Handle(){
                final Set<AutoCloseable> leases=ConcurrentHashMap.newKeySet();volatile boolean closed;
                public Descriptor descriptor(){return new Descriptor(publisher,name,major,openedGeneration,Set.of(name.equals("telemetry")?"snapshot":"targets"));}
                public CompletionStage<Map<String,Object>> read(String op,Map<String,Object> input) {
                    assertFalse(SwingUtilities.isEventDispatchThread());assertTrue(input.isEmpty());
                    if(closed||!generation.equals(openedGeneration)||failRead)return CompletableFuture.failedFuture(new AddonException("service_unavailable","Unavailable"));
                    if(name.equals("monitoring"))return CompletableFuture.completedFuture(targets);
                    reads.incrementAndGet();reading.countDown();
                    return blockedRead!=null?blockedRead:CompletableFuture.completedFuture(snapshot);
                }
                public CompletionStage<AutoCloseable> retain(Map<String,Object> input) {
                    assertFalse(SwingUtilities.isEventDispatchThread());assertEquals(Map.of("targetId","fixture:1"),input);retaining.countDown();
                    if(blockedRetain!=null)return blockedRetain.thenApply(lease->{if(closed){try{lease.close();}catch(Exception e){throw new CompletionException(e);}throw new AddonException("service_unavailable","Closed");}leases.add(lease);return lease;});
                    var lease=lease();leases.add(lease);return CompletableFuture.completedFuture(lease);
                }
                public AutoCloseable subscribe(Runnable listener){notification=listener;return subscriptionsClosed::incrementAndGet;}
                public void close(){
                    assertFalse(SwingUtilities.isEventDispatchThread());if(closed)return;closed=true;handlesClosed.incrementAndGet();
                    for(var lease:leases)try{lease.close();}catch(Exception failure){throw new AddonException("service_release_failed","Release failed");}
                    leases.clear();
                }
            };
        }
        AutoCloseable lease(){acquired.incrementAndGet();var once=new AtomicBoolean();return ()->{
            assertFalse(SwingUtilities.isEventDispatchThread());
            if(once.compareAndSet(false,true)){released.incrementAndGet();if(failRelease)throw new IllegalStateException("release");}
        };}
    }
    static <T>T get(CompletionStage<T> stage)throws Exception{return stage.toCompletableFuture().get(3,TimeUnit.SECONDS);}
    static void fails(String code,CompletionStage<?> stage) {
        Throwable failure=assertThrows(ExecutionException.class,()->get(stage));
        while(failure.getCause()!=null)failure=failure.getCause();
        assertInstanceOf(AddonException.class,failure);assertEquals(code,((AddonException)failure).code());
    }
    static void close(MonitorSession session)throws Exception {session.close();get(session.termination());}
    @Test void constructionAndPassiveReadDoNotAcquireMonitoringAndAllCallsStayOffEdt()throws Exception {
        var bridge=new Bridge();var session=new MonitorSession(bridge,()->{});
        assertEquals(0,bridge.opens.get());
        var result=new AtomicReference<CompletionStage<MonitorSession.State>>();
        SwingUtilities.invokeAndWait(()->result.set(session.refresh()));
        var state=get(result.get());assertEquals(1,state.snapshot().devices().size());assertEquals(1,state.targets().size());
        assertEquals(0,bridge.acquired.get());assertTrue(state.owned().isEmpty());assertNull(state.cacheProblem());
        SwingUtilities.invokeAndWait(session::close);get(session.termination());assertEquals(2,bridge.handlesClosed.get());assertEquals(1,bridge.subscriptionsClosed.get());
    }
    @Test void repeatedStartStopAreIdempotentAndClosingOneConsumerKeepsTheOther()throws Exception {
        var bridge=new Bridge();var first=new MonitorSession(bridge,()->{});var second=new MonitorSession(bridge,()->{});
        try {
            var a=get(first.refresh());var b=get(second.refresh());
            get(first.start(a,a.targets().getFirst()));get(first.start(a,a.targets().getFirst()));get(second.start(b,b.targets().getFirst()));
            assertEquals(2,bridge.acquired.get());assertEquals(Set.of("fixture:1"),get(first.refresh()).owned());
            close(first);assertEquals(1,bridge.released.get());assertEquals(Set.of("fixture:1"),get(second.refresh()).owned());
            get(second.stop("fixture:1"));get(second.stop("fixture:1"));assertEquals(2,bridge.released.get());
        }finally{close(first);close(second);}
    }
    @Test void refreshStormCoalescesWithoutStartingMoreCacheReads()throws Exception {
        var bridge=new Bridge();bridge.blockedRead=new CompletableFuture<>();var session=new MonitorSession(bridge,()->{});
        try {
            var first=session.refresh();assertTrue(bridge.reading.await(1,TimeUnit.SECONDS));
            var waiting=new ArrayList<CompletionStage<MonitorSession.State>>();
            for(int i=0;i<100;i++)waiting.add(session.refresh());
            bridge.blockedRead.complete(cache());var expected=get(first);
            for(var item:waiting)assertSame(expected,get(item));assertEquals(1,bridge.reads.get());
        }finally{close(session);}
    }
    @Test void staleTargetAndRestartedEngineCannotStartFromOldControls()throws Exception {
        var bridge=new Bridge();var session=new MonitorSession(bridge,()->{});
        try {
            var state=get(session.refresh());var target=state.targets().getFirst();
            bridge.targets=Map.of("targets",List.of());fails("target_changed",session.start(state,target));assertEquals(0,bridge.acquired.get());
            bridge.targets=Map.of("targets",List.of(target()));bridge.generation="g2";get(session.refresh());get(session.refresh());
            fails("engine_changed",session.start(state,target));assertEquals(0,bridge.acquired.get());
        }finally{close(session);}
    }
    @Test void failedCacheKeepsOldValuesStaleWithoutSyntheticProcessFault()throws Exception {
        var bridge=new Bridge();var clock=new AtomicLong();var session=new MonitorSession(bridge,()->{},clock::get,500);
        try {
            get(session.refresh());clock.set(TimeUnit.MILLISECONDS.toNanos(20));bridge.failRead=true;
            var state=get(session.refresh());var data=state.snapshotAt(TimeUnit.MILLISECONDS.toNanos(30)).devices().getFirst();
            assertNotNull(state.cacheProblem());assertEquals(1,data.fields().size());
            var process=data.fields().get("process.running");assertEquals(true,process.value());assertEquals(MonitorSnapshot.Quality.STALE,process.quality());assertEquals(32L,process.ageMs());
            assertEquals(0,bridge.acquired.get());
        }finally{close(session);}
    }
    @Test void corruptCacheIsAnErrorAndRetainsNoHealthyReplacement()throws Exception {
        var bridge=new Bridge();bridge.snapshot=Map.of();var session=new MonitorSession(bridge,()->{});
        try{var state=get(session.refresh());assertNull(state.snapshot());assertEquals("invalid_snapshot",state.cacheProblem().code());}
        finally{close(session);}
    }
    @Test void duplicateTargetsCannotBeSilentlyMergedOrAcquired()throws Exception {
        var bridge=new Bridge();bridge.targets=Map.of("targets",List.of(target(),target()));var session=new MonitorSession(bridge,()->{});
        try{var state=get(session.refresh());assertEquals("invalid_targets",state.controlProblem().code());assertTrue(state.targets().isEmpty());assertEquals(0,bridge.acquired.get());}
        finally{close(session);}
    }
    @Test void notificationDoesNotReadOrAcquireAndStopsAtClose()throws Exception {
        var bridge=new Bridge();var notifications=new AtomicInteger();var session=new MonitorSession(bridge,notifications::incrementAndGet);
        get(session.refresh());bridge.notification.run();assertEquals(1,notifications.get());assertEquals(1,bridge.reads.get());assertEquals(0,bridge.acquired.get());
        close(session);bridge.notification.run();assertEquals(1,notifications.get());
    }
    @Test void closeDuringReadRejectsQueuedWorkImmediatelyAndReleasesOnWorker()throws Exception {
        var bridge=new Bridge();bridge.blockedRead=new CompletableFuture<>();var session=new MonitorSession(bridge,()->{},System::nanoTime,1000);
        var pending=session.refresh();assertTrue(bridge.reading.await(1,TimeUnit.SECONDS));
        SwingUtilities.invokeAndWait(session::close);fails("monitor_closed",pending);fails("monitor_closed",session.refresh());
        bridge.blockedRead.complete(cache());get(session.termination());assertEquals(0,bridge.acquired.get());assertTrue(bridge.handlesClosed.get()>0);
    }
    @Test void commandsHaveABoundedQueueAndClosingCancelsEveryQueuedAction()throws Exception {
        var bridge=new Bridge();bridge.blockedRead=new CompletableFuture<>();var session=new MonitorSession(bridge,()->{},System::nanoTime,1000);
        var read=session.refresh();assertTrue(bridge.reading.await(1,TimeUnit.SECONDS));
        var queued=new ArrayList<CompletionStage<Void>>();for(int i=0;i<8;i++)queued.add(session.stop("fixture:1"));
        fails("monitor_busy",session.stop("fixture:1"));session.close();
        fails("monitor_closed",read);for(var action:queued)fails("monitor_closed",action);
        bridge.blockedRead.complete(cache());get(session.termination());assertEquals(0,bridge.acquired.get());
    }
    @Test void closeDuringAcquisitionCannotLeakItsLateLease()throws Exception {
        var bridge=new Bridge();var session=new MonitorSession(bridge,()->{},System::nanoTime,1000);
        var state=get(session.refresh());bridge.blockedRetain=new CompletableFuture<>();
        var pending=session.start(state,state.targets().getFirst());assertTrue(bridge.retaining.await(1,TimeUnit.SECONDS));
        SwingUtilities.invokeAndWait(session::close);fails("monitor_closed",pending);
        bridge.blockedRetain.complete(bridge.lease());get(session.termination());assertEquals(1,bridge.released.get());
    }
    @Test void acquisitionTimeoutClosesHandleAndHostRevokesLateResources()throws Exception {
        var bridge=new Bridge();var session=new MonitorSession(bridge,()->{},System::nanoTime,50);
        try {
            var state=get(session.refresh());bridge.blockedRetain=new CompletableFuture<>();
            assertThrows(ExecutionException.class,()->get(session.start(state,state.targets().getFirst())));
            bridge.blockedRetain.complete(bridge.lease());assertEquals(1,bridge.released.get());
            assertTrue(get(session.refresh()).owned().isEmpty());
        }finally{close(session);}
    }
    @Test void failedReleaseRequiresRestartAndIsNotReportedAsSuccessfulShutdown()throws Exception {
        var bridge=new Bridge();var session=new MonitorSession(bridge,()->{});
        var state=get(session.refresh());get(session.start(state,state.targets().getFirst()));bridge.failRelease=true;
        fails("service_restart_required",session.stop("fixture:1"));
        var failed=get(session.refresh());assertEquals("service_restart_required",failed.controlProblem().code());
        fails("service_restart_required",session.start(state,state.targets().getFirst()));
        session.close();fails("service_restart_required",session.termination());assertEquals(1,bridge.acquired.get());
    }
}
