package com.vjstb.ledscheme.devicemonitor;

import com.vjstb.ledscheme.addon.*;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicReference;
import javax.imageio.ImageIO;

/** Owned by the session worker. Uses confirmed Manager bindings, never addresses or labels. */
final class MonitorProject implements AutoCloseable {
    record Reference(String kind,String id) {}
    record Binding(String deviceId,String adapterId) {}
    record Data(ProjectReadView.Snapshot snapshot,ProjectReadView.SignalTopology topology,
                ProjectDiagrams.Catalog catalog,Map<Reference,Binding> bindings,
                ProjectDiagrams.Preview preview,BufferedImage image,long bindingsExpireNanos,String problem) {
        Data {bindings=Map.copyOf(bindings);}
        Map<Reference,Binding> bindingsAt(long now){return now-bindingsExpireNanos>=0?Map.of():bindings;}
    }
    private final AddonHost host;
    private final AddonServices services;
    private final Runnable invalidated;
    private final AtomicReference<ProjectReadView.Invalidation> observed=new AtomicReference<>();
    private ProjectReadView view;
    private AutoCloseable subscription,lease;
    private AddonServices.Handle feed;
    private Data last;
    private volatile ProjectDiagrams.Key requested;
    MonitorProject(AddonHost host,AddonServices services,Runnable invalidated){
        this.host=host;this.services=services;this.invalidated=invalidated;
    }
    void select(ProjectDiagrams.Key key){requested=key;}
    boolean current(Data data){
        var token=observed.get();return data!=null&&(token==null||
                token.context().equals(data.snapshot().context())&&token.revision()==data.snapshot().revision());
    }
    Data read() throws Exception {
        if(view==null){
            view=host.projectReadView().orElseThrow(()->new AddonException("project_unavailable","Project unavailable"));
            subscription=view.subscribeInvalidations(token->{observed.set(token);invalidated.run();});
        }
        var snapshot=await(view.readSnapshot(null));
        if(snapshot.project().projectId()==null||snapshot.project().sceneId()==null)
            throw new AddonException("no_project","No project open");
        boolean same=last!=null&&last.snapshot().context().equals(snapshot.context())&&last.snapshot().revision()==snapshot.revision();
        var topology=same?last.topology():await(view.readSignalTopology(snapshot.context(),snapshot.revision()));
        var catalog=same?last.catalog():await(view.readDiagramCatalog(snapshot.context(),snapshot.revision()));
        ProjectDiagrams.Key key=requested;
        if(key==null||catalog.sources().stream().map(ProjectDiagrams.Source::key).noneMatch(key::equals))
            key=catalog.sources().isEmpty()?null:catalog.sources().getFirst().key();
        ProjectDiagrams.Preview preview=null;BufferedImage image=null;
        if(key!=null){
            if(same&&last.preview()!=null&&last.preview().key().equals(key)){preview=last.preview();image=last.image();}
            else{
                preview=await(view.renderDiagram(snapshot.context(),snapshot.revision(),key,1600,1000));
                image=ImageIO.read(new ByteArrayInputStream(preview.png()));
                if(image==null||image.getWidth()!=preview.width()||image.getHeight()!=preview.height())
                    throw new AddonException("invalid_image","Invalid project image");
            }
        }
        Map<Reference,Binding> bindings=Map.of();long expiry=System.nanoTime();String problem=null;
        try{
            if(feed==null){feed=services.open("device-manager","bindings",1);lease=await(feed.retain(Map.of()));}
            long start=System.nanoTime();var raw=await(feed.read("snapshot",Map.of()));
            try{
                bindings=parse(raw,snapshot);
                long remaining=((Number)raw.get("ttlMs")).longValue()-((Number)raw.get("ageMs")).longValue();
                expiry=start+TimeUnit.MILLISECONDS.toNanos(remaining);
            }catch(RuntimeException invalid){problem="bindings_unavailable";}
        }catch(Exception failure){problem="bindings_unavailable";releaseFeed();}
        var after=await(view.readSnapshot(snapshot.context()));
        if(after.revision()!=snapshot.revision())throw new AddonException("context_changed","Project changed");
        var data=new Data(snapshot,topology,catalog,bindings,preview,image,expiry,problem);
        if(!current(data))throw new AddonException("context_changed","Project changed");
        last=data;return data;
    }
    static Map<Reference,Binding> parse(Map<String,Object> raw,ProjectReadView.Snapshot snapshot){
        if(!Objects.equals(raw.get("schemaVersion"),1)||!Objects.equals(raw.get("state"),"ready")||
                !Objects.equals(raw.get("projectId"),snapshot.project().projectId())||
                !Objects.equals(raw.get("sceneId"),snapshot.project().sceneId())||
                !(raw.get("ageMs") instanceof Number age)||!(raw.get("ttlMs") instanceof Number ttl)||
                age.longValue()<0||ttl.longValue()<1||ttl.longValue()>60_000||age.longValue()>=ttl.longValue()||
                !(raw.get("bindings") instanceof List<?> rows)||rows.size()>10000)
            throw new AddonException("bindings_unavailable","Project bindings unavailable");
        var refs=new HashMap<Reference,Integer>();
        for(var ref:snapshot.devices())refs.merge(new Reference(ref.sourceKind(),ref.sourceId()),1,Integer::sum);
        var result=new HashMap<Reference,Binding>();var seen=new HashSet<Reference>();
        for(var item:rows){
            if(!(item instanceof Map<?,?> row))throw new IllegalArgumentException("Invalid binding");
            var ref=new Reference(text(row.get("sourceKind")),text(row.get("sourceId")));
            var binding=new Binding(text(row.get("deviceId")),text(row.get("adapterId")));
            if(!seen.add(ref))throw new IllegalArgumentException("Duplicate binding");
            if(refs.getOrDefault(ref,0)==1)result.put(ref,binding);
        }
        return Map.copyOf(result);
    }
    private static String text(Object value){if(!(value instanceof String text)||text.isBlank()||text.length()>256)throw new IllegalArgumentException("Invalid binding ID");return text;}
    private static <T>T await(CompletionStage<T> stage)throws Exception{return stage.toCompletableFuture().get(6,TimeUnit.SECONDS);}
    private void releaseFeed(){var old=feed;feed=null;lease=null;if(old!=null)old.close();}
    @Override public void close(){
        try{releaseFeed();}finally{try{if(subscription!=null)subscription.close();}catch(Exception ignored){}
            if(view!=null)view.close();last=null;}
    }
}
