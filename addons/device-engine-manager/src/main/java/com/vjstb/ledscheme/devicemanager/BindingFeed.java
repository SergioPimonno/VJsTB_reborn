package com.vjstb.ledscheme.devicemanager;

import com.vjstb.ledscheme.addon.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicBoolean;
import static com.vjstb.ledscheme.devicemanager.DeviceBindings.*;

/** Publishes a cached read-only view of the existing private BindingStore.
 * The first explicit resource lease starts one collector; no file/EDT access
 * occurs in service.read, and no physical monitoring is acquired. */
public final class BindingFeed implements AutoCloseable {
    private final AddonHost host;
    private final BindingStore store;
    private final List<Runnable> listeners=new CopyOnWriteArrayList<>();
    private ProjectReadView view;
    private ScheduledExecutorService worker;
    private int consumers;
    private long generation,revision,receivedNanos;
    private boolean closed;
    private Map<String,Object> cache=Map.of("state","idle");
    public BindingFeed(AddonHost host){this.host=Objects.requireNonNull(host);store=new BindingStore(host.dataDirectory().resolve("bindings"));}
    public AddonService service(){return new AddonService("bindings",1,Set.of("snapshot"),(operation,input)->{
        if(!operation.equals("snapshot")||!input.isEmpty())throw new IllegalArgumentException("Invalid binding read");
        return snapshot();
    },callback->{listeners.add(callback);return ()->listeners.remove(callback);},input->{
        if(!input.isEmpty())throw new IllegalArgumentException("No binding acquisition arguments");return retain();
    });}
    public synchronized Map<String,Object> snapshot(){
        var result=new LinkedHashMap<String,Object>(cache);result.put("schemaVersion",1);result.put("generation",generation);
        result.put("revision",revision);result.put("ageMs",receivedNanos==0?null:TimeUnit.NANOSECONDS.toMillis(Math.max(0,System.nanoTime()-receivedNanos)));
        result.put("ttlMs",2500L);return Collections.unmodifiableMap(result);
    }
    public synchronized AutoCloseable retain(){
        if(closed)throw new AddonException("module_disabled","Device Manager closed");
        if(consumers==0){
            view=host.projectReadView().orElseThrow(()->new AddonException("project_unavailable","Project unavailable"));
            generation++;cache=Map.of("state","loading");receivedNanos=0;
            long token=generation;ProjectReadView active=view;
            worker=Executors.newSingleThreadScheduledExecutor(r->{var t=new Thread(r,"AVE-DeviceBindings-read");t.setDaemon(true);return t;});
            worker.scheduleWithFixedDelay(()->collect(active,token),0,1000,TimeUnit.MILLISECONDS);
        }
        consumers++;long token=generation;var once=new AtomicBoolean();
        return ()->{if(once.compareAndSet(false,true))release(token);};
    }
    private void collect(ProjectReadView active,long token){
        Map<String,Object> next;
        try {
            var project=active.readSnapshot(null).toCompletableFuture().get(5,TimeUnit.SECONDS);
            if(project.project().projectId()==null||project.project().sceneId()==null)next=Map.of("state","no_project");
            else{
                var document=store.read(Scope.of(project));var resolution=resolve(project,document);var rows=new ArrayList<Map<String,Object>>();
                for(var row:resolution.rows())if(!row.ambiguous()&&row.binding()!=null){
                    var binding=row.binding();boolean portsValid=true;
                    for(var link:binding.ports())try{BindingStore.requirePort(row.source(),link);}catch(AddonException invalid){portsValid=false;break;}
                    var ports=portsValid?binding.ports().stream().map(p->Map.<String,Object>of("groupId",p.groupId(),"index",p.index(),
                            "physicalPortId",p.physicalPortId(),"projectRole",p.projectRole(),"physicalRole",p.physicalRole())).toList():List.<Map<String,Object>>of();
                    rows.add(Map.of("sourceKind",binding.reference().sourceKind(),"sourceId",binding.reference().sourceId(),
                            "deviceId",binding.deviceId(),"adapterId",binding.adapterId(),"ports",ports,"portsValid",portsValid));
                }
                var after=active.readSnapshot(project.context()).toCompletableFuture().get(5,TimeUnit.SECONDS);
                if(after.revision()!=project.revision())throw new AddonException("context_changed","Project changed during binding read");
                next=Map.of("state","ready","projectId",document.scope().projectId(),"sceneId",document.scope().sceneId(),
                        "bindingRevision",document.revision(),"bindings",List.copyOf(rows));
            }
        }catch(Exception failure){
            if(failure instanceof InterruptedException)Thread.currentThread().interrupt();
            next=Map.of("state","error","error","bindings_unavailable");
        }
        synchronized(this){if(closed||token!=generation||consumers==0)return;cache=next;receivedNanos=System.nanoTime();revision++;}
        for(var callback:listeners)try{callback.run();}catch(RuntimeException ignored){}
    }
    private synchronized void release(long token){
        if(token!=generation||consumers==0)return;if(--consumers==0)stop();
    }
    private void stop(){
        generation++;cache=Map.of("state","idle");receivedNanos=0;
        if(worker!=null){worker.shutdownNow();worker=null;}
        if(view!=null){view.close();view=null;}
    }
    @Override public synchronized void close(){
        if(closed)return;closed=true;consumers=0;stop();listeners.clear();
    }
}
