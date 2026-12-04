package com.vjstb.ledscheme.devicemonitor;

import com.vjstb.ledscheme.addon.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.function.LongSupplier;

/**
 * One monitor consumer. Reads only the shared cache; an explicit start retains
 * the existing Engine collector. All bridge calls and release run off EDT.
 * The host owns cancellation of late acquisitions and publisher restart safety.
 */
public final class MonitorSession implements AutoCloseable {
    public record Target(String id,String label,String deviceId,String adapterId,String sourceKind) {}
    public record Problem(String code,String message) {}
    public record State(MonitorSnapshot snapshot,long readNanos,List<Target> targets,Set<String> owned,
                        String generation,Problem cacheProblem,Problem controlProblem,MonitorProject.Data project,Problem projectProblem) {
        public State {targets=List.copyOf(targets);owned=Set.copyOf(owned);}
        public State(MonitorSnapshot snapshot,long readNanos,List<Target> targets,Set<String> owned,
                     String generation,Problem cacheProblem,Problem controlProblem){
            this(snapshot,readNanos,targets,owned,generation,cacheProblem,controlProblem,null,null);
        }
        /** The stored snapshot is the baseline; never add elapsed age twice. */
        public MonitorSnapshot snapshotAt(long nowNanos) {
            if(snapshot==null)return null;
            return snapshot.aged(TimeUnit.NANOSECONDS.toMillis(Math.max(0,nowNanos-readNanos)));
        }
    }
    private final AddonServices services;
    private final Runnable invalidated;
    private final LongSupplier nanos;
    private final long timeoutMs;
    private final ThreadPoolExecutor worker=new ThreadPoolExecutor(1,1,10,TimeUnit.SECONDS,
            new ArrayBlockingQueue<>(8),r->{var t=new Thread(r,"AVE-DeviceMonitor-io");t.setDaemon(true);return t;});
    private final Set<CompletableFuture<?>> pending=ConcurrentHashMap.newKeySet();
    private final CompletableFuture<Void> termination=new CompletableFuture<>();
    private final Map<String,AutoCloseable> retained=new LinkedHashMap<>();
    private volatile boolean closed;
    private CompletableFuture<State> refresh;
    // The following fields belong to the serial worker.
    private AddonServices.Handle telemetry,monitoring;
    private AutoCloseable subscription;
    private MonitorSnapshot last;
    private long lastReadNanos;
    private Problem cleanupProblem;
    private MonitorProject project;

    public MonitorSession(AddonServices services,Runnable invalidated) {
        this(services,invalidated,System::nanoTime,6000);
    }
    public MonitorSession(AddonHost host,Runnable invalidated){
        this(host.addonServices().orElseThrow(()->error("service_unavailable","Device Engine unavailable")),invalidated);
        project=new MonitorProject(host,services,invalidated);
    }
    public void selectDiagram(ProjectDiagrams.Key key){if(project!=null)project.select(key);}
    boolean projectCurrent(State state){return project!=null&&state!=null&&project.current(state.project());}
    MonitorSession(AddonServices services,Runnable invalidated,LongSupplier nanos,long timeoutMs) {
        this.services=Objects.requireNonNull(services);this.invalidated=Objects.requireNonNull(invalidated);
        this.nanos=Objects.requireNonNull(nanos);
        if(timeoutMs<1)throw new IllegalArgumentException("Invalid timeout");this.timeoutMs=timeoutMs;
        worker.allowCoreThreadTimeOut(true);
    }
    /** Concurrent refresh requests share one bounded read, not a growing queue. */
    public synchronized CompletionStage<State> refresh() {
        if(refresh!=null&&!refresh.isDone())return refresh.minimalCompletionStage();
        refresh=submit(this::readState);return refresh.minimalCompletionStage();
    }
    private State readState() {
        check();Problem cacheProblem=null,controlProblem=null;
        try {
            if(telemetry==null) {
                telemetry=services.open("device-engine","telemetry",1);
                subscription=telemetry.subscribe(()->{if(!closed)invalidated.run();});
            }
            long began=nanos.getAsLong();
            var raw=await(telemetry.read("snapshot",Map.of()));
            try { last=MonitorSnapshot.read(raw); }
            catch(IllegalArgumentException failure) {throw error("invalid_snapshot","Invalid Engine snapshot");}
            lastReadNanos=began;
        } catch(Exception failure) {
            cacheProblem=problem(failure);releaseTelemetry();
            // Preserve old values, but unavailable data must never remain current.
            if(last!=null) {
                last=unavailable(last.aged(TimeUnit.NANOSECONDS.toMillis(Math.max(0,nanos.getAsLong()-lastReadNanos))));
                lastReadNanos=nanos.getAsLong();
            }
        }
        List<Target> targets=List.of();String generation="";
        try {
            if(cleanupProblem!=null)throw error(cleanupProblem.code(),cleanupProblem.message());
            targets=targets();generation=monitoring.descriptor().generation();
        } catch(Exception failure) {
            controlProblem=problem(failure);
            try { releaseMonitoring(); } catch(RuntimeException cleanup) { controlProblem=problem(cleanup); }
        }
        MonitorProject.Data projectData=null;Problem projectProblem=null;
        if(project!=null)try{projectData=project.read();}
        catch(Exception failure){projectProblem=problem(failure);}
        check();return new State(last,lastReadNanos,targets,retained.keySet(),generation,cacheProblem,controlProblem,projectData,projectProblem);
    }
    public CompletionStage<Void> start(State expected,Target target) {
        Objects.requireNonNull(expected);Objects.requireNonNull(target);
        return this.<Void>submit(()->{
            if(cleanupProblem!=null)throw error(cleanupProblem.code(),cleanupProblem.message());
            List<Target> available;
            try {available=targets();}
            catch(Exception failure) {releaseMonitoring();throw failure;}
            if(!Objects.equals(expected.generation(),monitoring.descriptor().generation()))
                throw error("engine_changed","Device list changed");
            if(!available.contains(target))throw error("target_changed","Monitoring target changed");
            if(retained.containsKey(target.id()))return null;
            try {
                var lease=await(monitoring.retain(Map.of("targetId",target.id())));
                // Keep the acquired resource reachable even if close raced delivery.
                retained.put(target.id(),lease);check();
            } catch(Exception failure) {
                // Closing this scoped handle revokes pending/late acquisitions.
                releaseMonitoring();throw failure;
            }
            return null;
        }).minimalCompletionStage();
    }
    public CompletionStage<Void> stop(String targetId) {
        Objects.requireNonNull(targetId);
        return this.<Void>submit(()->{
            var lease=retained.remove(targetId);
            if(lease!=null)try {lease.close();}catch(Exception failure) {
                cleanupProblem=new Problem("service_restart_required","Monitoring resource cleanup failed");
                throw error(cleanupProblem.code(),cleanupProblem.message());
            }
            return null;
        }).minimalCompletionStage();
    }
    private List<Target> targets() throws Exception {
        check();if(monitoring==null)monitoring=services.open("device-engine","monitoring",1);
        var response=await(monitoring.read("targets",Map.of()));
        if(!(response.get("targets") instanceof List<?> list)||list.size()>4096)
            throw error("invalid_targets","Invalid monitoring targets");
        var result=new ArrayList<Target>();var ids=new HashSet<String>();
        for(var item:list) {
            if(!(item instanceof Map<?,?> target))throw error("invalid_targets","Invalid monitoring targets");
            var t=new Target(text(target.get("id")),text(target.get("label")),text(target.get("deviceId")),
                    text(target.get("adapterId")),text(target.get("sourceKind")));
            if(!ids.add(t.id()))throw error("invalid_targets","Duplicate monitoring target");result.add(t);
        }
        return List.copyOf(result);
    }
    private static String text(Object value) {
        if(!(value instanceof String text)||text.isBlank()||text.length()>256)
            throw error("invalid_targets","Invalid monitoring targets");
        return text;
    }
    private <T> T await(CompletionStage<T> stage) throws Exception {
        return stage.toCompletableFuture().get(timeoutMs,TimeUnit.MILLISECONDS);
    }
    private static MonitorSnapshot unavailable(MonitorSnapshot snapshot) {
        return new MonitorSnapshot(snapshot.epoch(),snapshot.revision(),snapshot.generatedAt(),snapshot.devices().stream()
                .map(d->new MonitorSnapshot.Device(d.id(),d.adapterId(),d.model(),d.firmware(),d.identityQuality(),
                        "unavailable",d.fields(),d.ports()).aged(0)).toList());
    }
    private void releaseTelemetry() {
        var oldSubscription=subscription;subscription=null;var old=telemetry;telemetry=null;
        try {if(oldSubscription!=null)oldSubscription.close();}catch(Exception ignored){}
        if(old!=null)old.close();
    }
    private void releaseMonitoring() {
        var old=monitoring;monitoring=null;retained.clear();
        if(old!=null)try {old.close();}catch(RuntimeException failure) {
            cleanupProblem=new Problem("service_restart_required","Monitoring resource cleanup failed");
            throw error(cleanupProblem.code(),cleanupProblem.message());
        }
    }
    private static Problem problem(Throwable failure) {
        while((failure instanceof ExecutionException||failure instanceof CompletionException)&&failure.getCause()!=null)failure=failure.getCause();
        if(failure instanceof AddonException known)return new Problem(known.code(),known.getMessage());
        return failure instanceof TimeoutException?new Problem("service_timeout","Engine request timed out"):
                new Problem("service_failed","Engine request failed");
    }
    private void check(){if(closed)throw error("monitor_closed","Monitor closed");}
    private static AddonException error(String code,String message){return new AddonException(code,message);}
    private synchronized <T> CompletableFuture<T> submit(Callable<T> action) {
        var result=new CompletableFuture<T>();
        if(closed){result.completeExceptionally(error("monitor_closed","Monitor closed"));return result;}
        pending.add(result);
        try {worker.execute(()->{
            try {check();var value=action.call();check();result.complete(value);}
            catch(Exception failure){result.completeExceptionally(closed?error("monitor_closed","Monitor closed"):failure);}
            finally {pending.remove(result);}
        });}catch(RejectedExecutionException full){pending.remove(result);result.completeExceptionally(error("monitor_busy","Monitor busy"));}
        return result;
    }
    /** Returns immediately. This future reports bounded cleanup, including failures. */
    public CompletionStage<Void> termination(){return termination.minimalCompletionStage();}
    @Override public synchronized void close() {
        if(closed)return;closed=true;worker.getQueue().clear();
        for(var future:pending)future.completeExceptionally(error("monitor_closed","Monitor closed"));pending.clear();
        worker.execute(()->{
            try {
                try {try {releaseTelemetry();}finally{releaseMonitoring();}}finally{if(project!=null)project.close();}
                if(cleanupProblem!=null)throw error(cleanupProblem.code(),cleanupProblem.message());
                termination.complete(null);
            }catch(RuntimeException failure){termination.completeExceptionally(failure);}
        });
        worker.shutdown();
    }
}
