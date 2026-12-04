package com.vjstb.ledscheme.devicemonitor;

import com.vjstb.ledscheme.addon.ProjectReadView;
import java.util.*;
import static com.vjstb.ledscheme.devicemonitor.MonitorProject.*;

/** Project scope and independent source facts. A current cache is not an equipment-health verdict. */
final class MonitorProjection {
    enum Status { ALL, CURRENT, PARTIAL, STALE, EMPTY, LINK_DOWN, BACKUP_ACTIVE }
    record Filter(String screen,String sheet,String adapter,Status status){
        static Filter all(){return new Filter(null,null,null,Status.ALL);}
    }
    static List<MonitorSnapshot.Device> devices(MonitorSnapshot snapshot,Data project,Filter filter,long now){
        if(snapshot==null)return List.of();
        Set<Binding> scope=null;
        if(filter.screen()!=null||filter.sheet()!=null){
            scope=new HashSet<>();
            if(project!=null){var refs=references(project,filter.screen(),filter.sheet());
                for(var entry:project.bindingsAt(now).entrySet())if(refs.contains(entry.getKey()))scope.add(entry.getValue());}
        }
        var result=new ArrayList<MonitorSnapshot.Device>();
        for(var device:snapshot.devices())if((scope==null||scope.contains(new Binding(device.id(),device.adapterId())))&&
                (filter.adapter()==null||filter.adapter().equals(device.adapterId()))&&matches(device,filter.status()))result.add(device);
        return List.copyOf(result);
    }
    static boolean matches(MonitorSnapshot.Device device,Status status){return switch(status){
        case ALL->true;
        case CURRENT,PARTIAL,STALE,EMPTY->device.coverage().name().equals(status.name());
        case LINK_DOWN->fact(device,"link",false)||fact(device,"link","down");
        case BACKUP_ACTIVE->fact(device,"backupActive",true);
    };}
    static boolean fact(MonitorSnapshot.Device device,String semantic,Object value){
        return device.ports().stream().map(port->device.metric(port,semantic)).filter(Objects::nonNull)
                .anyMatch(field->field.quality()==MonitorSnapshot.Quality.OBSERVED&&Objects.equals(value,field.value()));
    }
    /** Saved drawing connectivity; another screen is a boundary, not a transit device.
     * Undirected edges deliberately do not invent hardware signal-flow directions. */
    static Set<Reference> references(Data data,String screen,String sheet){
        var nodes=new HashMap<String,ProjectReadView.SignalNode>();var duplicate=new HashSet<String>();
        for(var node:data.topology().nodes())if(nodes.putIfAbsent(node.reference().sourceId(),node)!=null)duplicate.add(node.reference().sourceId());
        duplicate.forEach(nodes::remove);
        var selected=new HashSet<String>();
        if(screen==null)selected.addAll(nodes.keySet());
        else{
            var adjacent=new HashMap<String,Set<String>>();
            for(var edge:data.topology().edges()){
                var from=nodes.get(edge.fromNodeId());var to=nodes.get(edge.toNodeId());
                if(from==null||to==null||!Objects.equals(from.reference().sheetId(),to.reference().sheetId())||
                        !Objects.equals(edge.sheetId(),from.reference().sheetId()))continue;
                adjacent.computeIfAbsent(edge.fromNodeId(),k->new HashSet<>()).add(edge.toNodeId());
                adjacent.computeIfAbsent(edge.toNodeId(),k->new HashSet<>()).add(edge.fromNodeId());
            }
            var queue=new ArrayDeque<String>();
            nodes.forEach((id,node)->{if(screen.equals(node.screenId())){selected.add(id);queue.add(id);}});
            while(!queue.isEmpty())for(var next:adjacent.getOrDefault(queue.remove(),Set.of())){
                var node=nodes.get(next);
                if(node.screenId()!=null&&!node.screenId().equals(screen))continue;
                if(selected.add(next))queue.add(next);
            }
        }
        if(sheet!=null)selected.removeIf(id->!sheet.equals(nodes.get(id).reference().sheetId()));
        var result=new HashSet<Reference>();
        for(var ref:data.snapshot().devices()){
            boolean include=ref.sourceKind().equals("schemaNode")?selected.contains(ref.sourceId()):
                    ref.sourceKind().equals("networkPlacement")&&((screen==null&&sheet==null)||selected.contains(ref.linkedSchemaNodeId()));
            if(include)result.add(new Reference(ref.sourceKind(),ref.sourceId()));
        }
        return Set.copyOf(result);
    }
    static MonitorSnapshot.Device bound(Reference ref,Data project,MonitorSnapshot snapshot,long now){
        if(project==null||snapshot==null)return null;var binding=project.bindingsAt(now).get(ref);if(binding==null)return null;
        return snapshot.devices().stream().filter(d->d.id().equals(binding.deviceId())&&d.adapterId().equals(binding.adapterId())).findFirst().orElse(null);
    }
}
