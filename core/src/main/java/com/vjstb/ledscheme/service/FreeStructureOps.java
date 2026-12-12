package com.vjstb.ledscheme.service;

import com.vjstb.ledscheme.model.FreeStructure;
import com.vjstb.ledscheme.model.FreeStructure.*;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/** Pure, atomic visual assembly edits. Connected components move rigidly; no load or collision solver. */
public final class FreeStructureOps {
    private FreeStructureOps() { }

    public static void validate(Assembly a) {
        Set<String> ids = new HashSet<>();
        for (Instance i : a.instances()) if (!ids.add(i.id())) throw new IllegalArgumentException("Duplicate instance ID");
        Set<String> grouped=new HashSet<>(), groupIds=new HashSet<>();
        for(Group g:a.groups()) {
            if(!groupIds.add(g.id()))throw new IllegalArgumentException("Duplicate group ID");
            for(String id:g.members())if(!ids.contains(id)||!grouped.add(id))throw new IllegalArgumentException("Invalid group membership");
        }
        Set<List<String>> occupied = new HashSet<>();
        Set<String> jointIds = new HashSet<>();
        for (Joint j : a.joints()) {
            if (!jointIds.add(j.id())) throw new IllegalArgumentException("Duplicate joint ID");
            if (j.aInstanceId().equals(j.bInstanceId())) throw new IllegalArgumentException("Self connection");
            Instance x=a.instance(j.aInstanceId()), y=a.instance(j.bInstanceId());
            Connector cx=x.templateSnapshot().connector(j.aConnectorId()), cy=y.templateSnapshot().connector(j.bConnectorId());
            if (!cx.group().equals(cy.group())) throw new IllegalArgumentException("Incompatible connector groups");
            if (!occupied.add(List.of(x.id(),cx.connectorId())) || !occupied.add(List.of(y.id(),cy.connectorId())))
                throw new IllegalArgumentException("Connector already occupied");
            if (!coincident(worldConnector(x,cx.connectorId()), worldConnector(y,cy.connectorId())))
                throw new IllegalArgumentException("Joint frames do not coincide");
        }
    }
    public static Pose worldConnector(Instance i, String connectorId) {
        return i.pose().compose(i.templateSnapshot().connector(connectorId).localPose());
    }
    public static Pose alignConnector(Pose target, Connector moving) {
        return target.compose(moving.localPose().inverse());
    }
    public static boolean coincident(Pose a, Pose b) {
        if (Math.hypot(Math.hypot(a.x()-b.x(),a.y()-b.y()),a.z()-b.z()) > 1e-6) return false;
        // Compare rotation matrices without subtracting nearly equal quaternion dot products.
        Pose ar=new Pose(0,0,0,a.qx(),a.qy(),a.qz(),a.qw()), br=new Pose(0,0,0,b.qx(),b.qy(),b.qz(),b.qw());
        for (double[] axis : new double[][]{{1,0,0},{0,1,0},{0,0,1}}) {
            Vec u=ar.point(axis[0],axis[1],axis[2]), v=br.point(axis[0],axis[1],axis[2]);
            if (Math.hypot(Math.hypot(u.x()-v.x(),u.y()-v.y()),u.z()-v.z()) > 1e-9) return false;
        }
        return true;
    }
    public static Assembly add(Assembly a, Template t, Pose pose) {
        var instances=new ArrayList<>(a.instances()); instances.add(Instance.of(t,pose));
        return result(a,instances,a.joints());
    }
    public static Assembly duplicateInstance(Assembly a, String instanceId, Pose pose) {
        return add(a,a.instance(instanceId).templateSnapshot(),pose);
    }
    /** Copy selected elements and their internal relations only. Never copy a joint to an unselected element. */
    public static Assembly duplicateSelection(Assembly a, Set<String> selected, Pose delta) {
        validate(a);selected.forEach(a::instance);var ids=new HashMap<String,String>();selected.forEach(id->ids.put(id,FreeStructure.newId()));
        var instances=new ArrayList<>(a.instances());
        for(Instance i:a.instances())if(selected.contains(i.id()))instances.add(new Instance(ids.get(i.id()),i.templateSnapshot(),i.snapshotSha256(),delta.compose(i.pose())));
        var joints=new ArrayList<>(a.joints());
        for(Joint j:a.joints())if(selected.contains(j.aInstanceId())&&selected.contains(j.bInstanceId()))
            joints.add(new Joint(FreeStructure.newId(),ids.get(j.aInstanceId()),j.aConnectorId(),ids.get(j.bInstanceId()),j.bConnectorId()));
        var groups=new ArrayList<>(a.groups());
        for(Group g:a.groups()){var members=g.members().stream().filter(selected::contains).map(ids::get).toList();
            if(members.size()>1)groups.add(new Group(FreeStructure.newId(),g.name(),members));}
        var result=new Assembly(a.formatVersion(),a.id(),a.name(),instances,joints,groups,a.screenId());validate(result);return result;
    }
    public static Assembly removeSelection(Assembly a, Set<String> selected) {
        selected.forEach(a::instance);
        return result(a,a.instances().stream().filter(i->!selected.contains(i.id())).toList(),
                a.joints().stream().filter(j->!selected.contains(j.aInstanceId())&&!selected.contains(j.bInstanceId())).toList());
    }
    /** Moves the entire connected component of the selected instance, preserving every existing joint. */
    public static Assembly move(Assembly a, String instanceId, Pose pose) {
        validate(a);
        Pose delta=pose.compose(a.instance(instanceId).pose().inverse());
        return transform(a,component(a,instanceId),delta);
    }
    public static Assembly moveSelection(Assembly a, Set<String> selected, String anchor, Pose pose) {
        var moving=new HashSet<String>();for(String id:selected)moving.addAll(component(a,id));
        moving.addAll(component(a,anchor));
        return transform(a,moving,pose.compose(a.instance(anchor).pose().inverse()));
    }
    /** Z follows the outward face normal; X follows its stable edge, Y completes a right-handed frame. */
    public static Pose surfacePose(com.vjstb.ledscheme.service.stageviz.WorldMesh.Surface hit) {
        var x=hit.tangent();var z=hit.normal();
        double[] y={z.y()*x.z()-z.z()*x.y(),z.z()*x.x()-z.x()*x.z(),z.x()*x.y()-z.y()*x.x()};
        double[] angles=StructureOrient.euler(new double[][]{{x.x(),y[0],z.x()},{x.y(),y[1],z.y()},{x.z(),y[2],z.z()}});
        return Pose.of(hit.point().x(),hit.point().y(),hit.point().z(),angles[0],angles[1],angles[2]);
    }
    /** Aligns authored frames exactly. A closed loop is accepted only if already geometrically consistent. */
    public static Assembly connect(Assembly a, String fixedId, String fixedConnector, String movingId, String movingConnector) {
        validate(a);
        if (fixedId.equals(movingId)) throw new IllegalArgumentException("Self connection");
        Instance f=a.instance(fixedId), m=a.instance(movingId);
        Connector fc=f.templateSnapshot().connector(fixedConnector), mc=m.templateSnapshot().connector(movingConnector);
        if (!fc.group().equals(mc.group())) throw new IllegalArgumentException("Incompatible connector groups");
        for (Joint j : a.joints()) {
            if (uses(j,fixedId,fixedConnector) || uses(j,movingId,movingConnector)) throw new IllegalArgumentException("Connector already occupied");
        }
        Pose target=worldConnector(f,fixedConnector), source=worldConnector(m,movingConnector);
        Set<String> moving=component(a,movingId);
        if (moving.contains(fixedId) && !coincident(target,source)) throw new IllegalArgumentException("Inconsistent closed loop");
        Assembly aligned=moving.contains(fixedId) ? a : transform(a,moving,alignConnector(target,mc).compose(m.pose().inverse()));
        var joints=new ArrayList<>(a.joints()); joints.add(new Joint(FreeStructure.newId(),fixedId,fixedConnector,movingId,movingConnector));
        return result(a,aligned.instances(),joints);
    }
    public static Assembly disconnect(Assembly a, String jointId) {
        if (a.joints().stream().noneMatch(j -> j.id().equals(jointId))) throw new IllegalArgumentException("Missing joint");
        return result(a,a.instances(),a.joints().stream().filter(j -> !j.id().equals(jointId)).toList());
    }
    public static Assembly remove(Assembly a, String instanceId) {
        a.instance(instanceId);
        return result(a,a.instances().stream().filter(i -> !i.id().equals(instanceId)).toList(),
                a.joints().stream().filter(j -> !j.aInstanceId().equals(instanceId) && !j.bInstanceId().equals(instanceId)).toList());
    }
    /** New assembly/instance/joint IDs; stable template/connector identities and frozen snapshots. */
    public static Assembly copy(Assembly a, String name) {
        validate(a);
        var ids=new HashMap<String,String>(); a.instances().forEach(i -> ids.put(i.id(),FreeStructure.newId()));
        Assembly copied=new Assembly(1,FreeStructure.newId(),name,
                a.instances().stream().map(i -> new Instance(ids.get(i.id()),i.templateSnapshot(),i.snapshotSha256(),i.pose())).toList(),
                a.joints().stream().map(j -> new Joint(FreeStructure.newId(),ids.get(j.aInstanceId()),j.aConnectorId(),ids.get(j.bInstanceId()),j.bConnectorId())).toList(),
                a.groups().stream().map(g->new Group(FreeStructure.newId(),g.name(),g.members().stream().map(ids::get).toList())).toList(),a.screenId());
        validate(copied); return copied;
    }
    private static boolean uses(Joint j, String id, String connector) {
        return (j.aInstanceId().equals(id) && j.aConnectorId().equals(connector))
                || (j.bInstanceId().equals(id) && j.bConnectorId().equals(connector));
    }
    public static Set<String> component(Assembly a, String id) {
        a.instance(id); var visited=new HashSet<String>(); visited.add(id);
        boolean changed;
        do {
            changed=false;
            for (Joint j : a.joints()) {
                if (visited.contains(j.aInstanceId())) changed |= visited.add(j.bInstanceId());
                if (visited.contains(j.bInstanceId())) changed |= visited.add(j.aInstanceId());
            }
            for(Group g:a.groups())if(g.members().stream().anyMatch(visited::contains))changed|=visited.addAll(g.members());
        } while (changed);
        return visited;
    }
    private static Assembly transform(Assembly a, Set<String> ids, Pose delta) {
        return result(a,a.instances().stream().map(i -> ids.contains(i.id()) ? i.withPose(delta.compose(i.pose())) : i).toList(),a.joints());
    }
    private static Assembly result(Assembly a, List<Instance> instances, List<Joint> joints) {
        Set<String> ids=new HashSet<>();instances.forEach(i->ids.add(i.id()));
        var groups=a.groups().stream().map(g->new java.util.AbstractMap.SimpleEntry<>(g,g.members().stream().filter(ids::contains).toList()))
                .filter(e->e.getValue().size()>1).map(e->new Group(e.getKey().id(),e.getKey().name(),e.getValue())).toList();
        Assembly result=new Assembly(a.formatVersion(),a.id(),a.name(),instances,joints,groups,a.screenId());
        validate(result); return result;
    }

    public static Assembly group(Assembly a, Set<String> selected, String name) {
        validate(a); var members=new java.util.LinkedHashSet<>(selected);
        for(Group g:a.groups())if(g.members().stream().anyMatch(members::contains))members.addAll(g.members());
        members.forEach(a::instance);
        var groups=new ArrayList<>(a.groups().stream().filter(g->g.members().stream().noneMatch(members::contains)).toList());
        groups.add(new Group(FreeStructure.newId(),name,List.copyOf(members)));
        var result=new Assembly(a.formatVersion(),a.id(),a.name(),a.instances(),a.joints(),groups,a.screenId());validate(result);return result;
    }
    public static Assembly ungroup(Assembly a, String id) {
        return new Assembly(a.formatVersion(),a.id(),a.name(),a.instances(),a.joints(),a.groups().stream().filter(g->!g.id().equals(id)).toList(),a.screenId());
    }
    public static Assembly renameGroup(Assembly a, String id, String name) {
        return new Assembly(a.formatVersion(),a.id(),a.name(),a.instances(),a.joints(),a.groups().stream().map(g->g.id().equals(id)?new Group(id,name,g.members()):g).toList(),a.screenId());
    }
    /** Edits only this project snapshot. Library revisions and other instances remain untouched. */
    public static Assembly replaceSnapshot(Assembly a, String id, Template t) {
        return result(a,a.instances().stream().map(i->i.id().equals(id)?new Instance(id,t,t.sha256(),i.pose()):i).toList(),a.joints());
    }
    public static Assembly connector(Assembly a, String id, Connector c) {
        Instance i=a.instance(id);Template t=i.templateSnapshot();var points=new ArrayList<>(t.connectors());
        points.removeIf(p->p.connectorId().equals(c.connectorId()));points.add(c);
        return replaceSnapshot(a,id,new Template(t.templateId(),t.revision()+1,t.name(),t.parts(),points,t.partPoses(),t.hiddenParts(),t.rowPair()));
    }
    /** Frozen symbol with exact relative block transforms. Only unused or boundary connectors are exposed;
     * external scene joints never become internal symbol joints. */
    public static Template symbol(Assembly a, Set<String> selected, String name) {
        return symbol(a,selected,name,null,null);
    }
    public static Template symbol(Assembly a, Set<String> selected, String name, Endpoint left, Endpoint right) {
        validate(a);if(selected.isEmpty())throw new IllegalArgumentException("Empty selection");
        var chosen=a.instances().stream().filter(i->selected.contains(i.id())).toList();
        if(chosen.size()!=selected.size())throw new IllegalArgumentException("Missing selected element");
        Pose origin=chosen.getFirst().pose().inverse();
        var parts=new ArrayList<com.vjstb.ledscheme.model.PhysicalPart>();var poses=new ArrayList<Pose>();
        var hidden=new ArrayList<Integer>();var connectors=new ArrayList<Connector>();
        var connectorIds=new HashMap<Endpoint,String>();
        for(Instance i:chosen){Template t=i.templateSnapshot();Pose relative=origin.compose(i.pose());var blocks=t.parts();
            for(int k=0;k<blocks.size();k++){if(t.hiddenParts().contains(k))hidden.add(parts.size());parts.add(blocks.get(k));poses.add(relative.compose(t.partPose(k)));}
            for(Connector c:t.connectors()){
                boolean internal=a.joints().stream().anyMatch(j->uses(j,i.id(),c.connectorId())&&selected.contains(j.aInstanceId())&&selected.contains(j.bInstanceId()));
                if(!internal){String id=FreeStructure.newId();connectorIds.put(new Endpoint(i.id(),c.connectorId()),id);
                    connectors.add(new Connector(id,i.templateSnapshot().name()+" / "+c.name(),c.group(),relative.compose(c.localPose())));}
            }
        }
        RowPair pair=null;
        if(left!=null||right!=null){
            if(!connectorIds.containsKey(left)||!connectorIds.containsKey(right))throw new IllegalArgumentException(com.vjstb.ledscheme.i18n.UiText.get("freeStructure","rowMissing"));
            pair=new RowPair(connectorIds.get(left),connectorIds.get(right));
        }
        return new Template(FreeStructure.newId(),1,name,parts,connectors,poses,hidden,pair);
    }
}
