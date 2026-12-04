package com.vjstb.ledscheme.blackbox;

import com.vjstb.ledscheme.addon.*;
import java.nio.file.*;
import java.time.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.*;
import java.util.function.LongSupplier;

/** One explicit recorder, reading only the existing Engine cache. No monitoring leases or device IO. */
public final class BlackBoxSession implements AutoCloseable {
    public record State(boolean recording,long written,long bytes,long delayedTicks,String error,String runId){}
    public record Page(List<JournalStore.Entry> entries,JournalStore.Filter filter,long beforeExclusive,boolean more){public Page{entries=List.copyOf(entries);}}
    private static final long POLL_MS=500,SNAPSHOT_MS=10_000;
    private final AddonHost host;
    private final Runnable invalidated;
    private final JournalStore.Policy policy;
    private final Clock clock;
    private final LongSupplier nanos;
    private final Path directory;
    private final ThreadPoolExecutor worker=new ThreadPoolExecutor(1,1,10,TimeUnit.SECONDS,new ArrayBlockingQueue<>(8),r->{var t=new Thread(r,"AVE-BlackBox-io");t.setDaemon(true);return t;});
    private final Set<CompletableFuture<?>> pending=ConcurrentHashMap.newKeySet();
    private final AtomicBoolean samplePending=new AtomicBoolean(),dirty=new AtomicBoolean(true);
    private final AtomicLong delayed=new AtomicLong();
    private final AtomicLong scopeVersion=new AtomicLong();
    private final CompletableFuture<Void> termination=new CompletableFuture<>();
    private volatile State state=new State(false,0,0,0,null,null);
    private volatile boolean closed,recording;
    // Worker-owned resources; the scheduler only enqueues bounded cache reads.
    private ScheduledExecutorService timer;
    private ProjectReadView project;
    private AutoCloseable projectSubscription;
    private volatile ProjectReadView.Context observedContext;
    private AddonServices.Handle telemetry;
    private AutoCloseable subscription;
    private JournalStore store;
    private JournalProjection projection;
    private AddonHost.ProjectContext context;
    private long written,lastSample,lastReportedDelay;
    private String sourceError;
    public BlackBoxSession(AddonHost host,Runnable invalidated){this(host,invalidated,JournalStore.Policy.defaults(),Clock.systemUTC(),System::nanoTime);}
    BlackBoxSession(AddonHost host,Runnable invalidated,JournalStore.Policy policy,Clock clock,LongSupplier nanos){
        this.host=Objects.requireNonNull(host);this.invalidated=Objects.requireNonNull(invalidated);this.policy=policy;this.clock=clock;this.nanos=nanos;
        directory=host.dataDirectory().resolve("journal");worker.allowCoreThreadTimeOut(true);
    }
    public State state(){return state;}
    public long scopeVersion(){return scopeVersion.get();}
    private ProjectReadView projectView(){
        if(project==null){
            project=host.projectReadView().orElseThrow(()->error("project_unavailable"));
            projectSubscription=project.subscribeInvalidations(token->{
                var previous=observedContext;observedContext=token.context();
                if(previous!=null&&!previous.equals(token.context())){scopeVersion.incrementAndGet();if(!closed)invalidated.run();}
            });
        }
        return project;
    }
    public CompletionStage<Void> start(){return submit(()->{
        if(recording)return null;
        try{
            store=new JournalStore(directory,policy);store.open();
            projectView();
            var snapshot=await(project.readSnapshot(null));context=snapshot.project();
            written=0;delayed.set(0);lastReportedDelay=0;sourceError=null;
            projection=new JournalProjection(nanos.getAsLong(),SNAPSHOT_MS);
            append(List.of(projection.marker("started",context,nanos.getAsLong(),clock.instant(),Map.of("pollIntervalMs",POLL_MS,"snapshotIntervalMs",SNAPSHOT_MS))));
            recording=true;dirty.set(true);capture();
            if(recording){
                timer=Executors.newSingleThreadScheduledExecutor(r->{var t=new Thread(r,"AVE-BlackBox-clock");t.setDaemon(true);return t;});
                timer.scheduleWithFixedDelay(this::tick,POLL_MS,POLL_MS,TimeUnit.MILLISECONDS);
            }
            publish(sourceError);return null;
        }catch(Exception failure){recording=false;cleanup();publish(code(failure));throw failure;}
    });}
    private void tick(){
        if(closed||!recording)return;
        if(!samplePending.compareAndSet(false,true)){delayed.incrementAndGet();return;}
        submit(()->{try{if(recording&&(dirty.getAndSet(false)||nanos.getAsLong()-lastSample>=1_000_000_000L))capture();return null;}
            finally{samplePending.set(false);}}).whenComplete((unused,failure)->{if(failure!=null)samplePending.set(false);});
    }
    private void capture()throws Exception{
        List<JournalRecord> events;
        try{
            if(telemetry==null){telemetry=host.addonServices().orElseThrow(()->error("service_unavailable")).open("device-engine","telemetry",1);
                subscription=telemetry.subscribe(()->dirty.set(true));}
            var before=await(project.readSnapshot(null));long readBegan=nanos.getAsLong();
            var snapshot=await(telemetry.read("snapshot",Map.of()));var after=await(project.readSnapshot(before.context()));
            if(after.revision()!=before.revision())throw error("context_changed");context=after.project();
            long now=nanos.getAsLong();boolean recovered=sourceError!=null;if(recovered)projection.requestSnapshot();
            events=new ArrayList<>(projection.sample(snapshot,context,now,clock.instant(),TimeUnit.NANOSECONDS.toMillis(Math.max(0,now-readBegan))));
            if(recovered)events.add(projection.marker("connection",context,now,clock.instant(),Map.of("source","available")));
            long count=delayed.get();if(count>lastReportedDelay){events.add(projection.marker("gap",context,now,clock.instant(),Map.of("reason","sampling_delayed","delayedTicks",count-lastReportedDelay)));lastReportedDelay=count;}
            sourceError=null;lastSample=now;
        }catch(Exception failure){
            String next=code(failure);releaseSource();context=null;
            events=next.equals(sourceError)?List.of():List.of(projection.marker("source_error",null,nanos.getAsLong(),clock.instant(),Map.of("code",next)));
            sourceError=next;lastSample=nanos.getAsLong();
        }
        try{append(events);publish(sourceError);}
        catch(Exception failure){recording=false;try{cleanup();}catch(Exception cleanup){failure.addSuppressed(cleanup);}publish(code(failure));throw failure;}
    }
    private void append(List<JournalRecord> events)throws Exception{
        var batch=new ArrayList<JournalRecord>();long bytes=0;
        for(var event:events){long size=event.payload().getBytes(java.nio.charset.StandardCharsets.UTF_8).length+2048;
            if(!batch.isEmpty()&&(batch.size()==256||bytes+size>policy.segmentBytes()/2)){written+=store.append(batch).size();batch.clear();bytes=0;}
            batch.add(event);bytes+=size;
        }
        if(!batch.isEmpty())written+=store.append(batch).size();
    }
    public CompletionStage<Void> incident(String note){
        if(note==null||note.length()>500||note.chars().anyMatch(c->Character.isISOControl(c)&&c!='\n'))return CompletableFuture.failedFuture(error("invalid_note"));
        return submit(()->{
            if(!recording)throw error("recording_stopped");
            var current=await(project.readSnapshot(null));context=current.project();
            try{append(List.of(projection.marker("incident",context,nanos.getAsLong(),clock.instant(),Map.of("note",note))));publish(sourceError);return null;}
            catch(Exception failure){recording=false;cleanup();publish(code(failure));throw failure;}
        });
    }
    public CompletionStage<Void> stop(){return submit(()->{stopOnWorker();return null;});}
    private void stopOnWorker()throws Exception{
        Exception failure=null;
        try{if(recording&&projection!=null)append(List.of(projection.marker("stopped",context,nanos.getAsLong(),clock.instant(),Map.of())));}
        catch(Exception failed){failure=failed;}finally{recording=false;try{cleanup();}catch(Exception cleanup){if(failure!=null)failure.addSuppressed(cleanup);else failure=cleanup;}}
        publish(failure==null?null:code(failure));if(failure!=null)throw failure;
    }
    public CompletionStage<Page> history(JournalStore.Filter filter,long beforeExclusive){return submit(()->{
        return historyOnWorker(filter,beforeExclusive);
    });}
    public CompletionStage<Page> history(JournalStore.Filter filter,long beforeExclusive,boolean currentScene){return submit(()->{
        var effective=filter;
        if(currentScene){
            ProjectReadView view=projectView();var before=await(view.readSnapshot(null));var scope=before.project();
            if(scope.projectId()==null||scope.sceneId()==null)throw error("project_unavailable");
            effective=new JournalStore.Filter(scope.projectId(),scope.sceneId(),filter.deviceId(),filter.portId(),filter.kind());
            var result=historyOnWorker(effective,beforeExclusive);var after=await(view.readSnapshot(before.context())).project();
            if(!Objects.equals(scope.projectId(),after.projectId())||!Objects.equals(scope.sceneId(),after.sceneId()))throw error("context_changed");
            return result;
        }
        return historyOnWorker(effective,beforeExclusive);
    });}
    private Page historyOnWorker(JournalStore.Filter filter,long beforeExclusive)throws Exception{
        List<JournalStore.Entry> rows;
        if(store!=null)rows=store.query(filter,beforeExclusive,501);
        else try(var reader=new JournalStore(directory,policy)){rows=reader.query(filter,beforeExclusive,501);}
        return new Page(rows.size()>500?rows.subList(0,500):rows,filter,beforeExclusive,rows.size()>500);
    }
    public CompletionStage<Path> export(Page page,Path target,Locale locale){
        Objects.requireNonNull(page);Objects.requireNonNull(target);
        return submit(()->JournalReport.write(page,target,locale));
    }
    private void releaseSource()throws Exception{
        var oldSubscription=subscription;subscription=null;var old=telemetry;telemetry=null;
        try{if(oldSubscription!=null)oldSubscription.close();}finally{if(old!=null)old.close();}
    }
    private void cleanup()throws Exception{
        if(timer!=null){timer.shutdownNow();timer=null;}
        Exception failure=null;
        try{releaseSource();}catch(Exception failed){failure=failed;}
        try{try{if(projectSubscription!=null)projectSubscription.close();}finally{if(project!=null)project.close();}}
        catch(Exception failed){if(failure==null)failure=failed;else failure.addSuppressed(failed);}finally{project=null;projectSubscription=null;observedContext=null;}
        try{if(store!=null)store.close();}catch(Exception failed){if(failure==null)failure=failed;else failure.addSuppressed(failed);}finally{store=null;}
        if(failure!=null)throw failure;
    }
    private void publish(String problem){
        long bytes=state.bytes();try{if(store!=null)bytes=store.bytes();}catch(Exception failed){problem="storage_failed";}
        state=new State(recording,written,bytes,delayed.get(),problem,projection==null?null:projection.runId());
        if(!closed)try{invalidated.run();}catch(RuntimeException ignored){}
    }
    private static <T>T await(CompletionStage<T> stage)throws Exception{return stage.toCompletableFuture().get(6,TimeUnit.SECONDS);}
    private static String code(Throwable error){
        while((error instanceof CompletionException||error instanceof ExecutionException)&&error.getCause()!=null)error=error.getCause();
        if(error instanceof AddonException known&&Set.of("project_unavailable","service_unavailable","context_changed","revision_changed","service_timeout").contains(known.code()))return known.code();
        if(error instanceof TimeoutException)return "service_timeout";
        if(error instanceof java.sql.SQLException||error instanceof java.io.IOException)return "storage_failed";
        if(error instanceof IllegalArgumentException)return "invalid_snapshot";
        return "operation_failed";
    }
    private static AddonException error(String code){return new AddonException(code,code);}
    private synchronized <T>CompletableFuture<T> submit(Callable<T> action){
        var result=new CompletableFuture<T>();if(closed){result.completeExceptionally(error("recorder_closed"));return result;}pending.add(result);
        try{worker.execute(()->{try{if(closed)throw error("recorder_closed");result.complete(action.call());}
            catch(Exception failure){result.completeExceptionally(failure);}finally{pending.remove(result);}});}
        catch(RejectedExecutionException full){pending.remove(result);result.completeExceptionally(error("recorder_busy"));}return result;
    }
    public CompletionStage<Void> termination(){return termination.minimalCompletionStage();}
    @Override public synchronized void close(){
        if(closed)return;closed=true;worker.getQueue().clear();
        for(var future:pending)future.completeExceptionally(error("recorder_closed"));pending.clear();
        worker.execute(()->{try{stopOnWorker();termination.complete(null);}catch(Exception failed){termination.completeExceptionally(failed);}});worker.shutdown();
    }
}
