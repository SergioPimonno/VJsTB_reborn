package com.vjstb.ledscheme.service;

import static org.junit.jupiter.api.Assertions.*;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.vjstb.ledscheme.model.FreeStructure.*;
import com.vjstb.ledscheme.model.PhysicalPart;
import java.util.*;
import org.junit.jupiter.api.Test;

class StructureSymbolTest {
    private static final ObjectMapper JSON=new ObjectMapper();
    private static Connector c(String id,Pose p){return new Connector(id,id,"visual",p);}
    private static Template template(String id){return new Template(id,1,id,
        List.of(new PhysicalPart("block",300,200,600,0,0,0,null),new PhysicalPart("hidden",20,30,40,10,20,30,null)),
        List.of(c("in",Pose.of(100,300,0,20,30,40)),c("out",Pose.of(-100,600,10,-10,20,-30))),
        List.of(Pose.of(0,0,0,15,20,25),Pose.of(30,40,50,45,20,10)),List.of(1));}
    private static void sameGeometry(Assembly expected,Assembly actual){
        var a=FreeStructureGeometry.evaluate(expected).worldMeshes();var b=FreeStructureGeometry.evaluate(actual).worldMeshes();assertEquals(a.size(),b.size());
        for(int k=0;k<a.size();k++)for(int j=0;j<a.get(k).vertices().size();j++)assertArrayEquals(a.get(k).vertices().get(j).array(),b.get(k).vertices().get(j).array(),1e-7);
    }
    @Test void symbolKeepsOrientedHiddenBlocksAndOnlyExternalConnectors() throws Exception {
        Assembly a=FreeStructureOps.add(Assembly.empty("A"),template("first"),Pose.of(200,300,400,40,10,-20));
        a=FreeStructureOps.add(a,template("second"),Pose.of(-300,0,500,80,40,10));
        String x=a.instances().get(0).id(),y=a.instances().get(1).id();a=FreeStructureOps.connect(a,x,"out",y,"in");
        Assembly selected=a;a=FreeStructureOps.add(a,template("outside"),Pose.IDENTITY);String z=a.instances().getLast().id();a=FreeStructureOps.connect(a,y,"out",z,"in");
        Template symbol=FreeStructureOps.symbol(a,Set.of(x,y),"Symbol");assertEquals(4,symbol.parts().size());assertEquals(2,symbol.hiddenParts().size());
        assertEquals(2,symbol.connectors().size(),"unused input and boundary output, no internal mating pair");
        Assembly inserted=FreeStructureOps.add(Assembly.empty("copy"),symbol,a.instance(x).pose());assertTrue(inserted.joints().isEmpty());
        sameGeometry(selected,inserted);
        var reread=JSON.readValue(JSON.writeValueAsBytes(inserted),Assembly.class);sameGeometry(inserted,reread);assertEquals(symbol.sha256(),reread.instances().getFirst().snapshotSha256());
        // Changing a source snapshot cannot alter the symbol or its repeated instances.
        String hash=symbol.sha256();var mutable=symbol.parts();mutable.getFirst().setWidthMm(999);assertEquals(hash,symbol.sha256());
        Pose external=FreeStructureOps.worldConnector(a.instance(y),"out");
        assertTrue(symbol.connectors().stream().map(c->inserted.instances().getFirst().pose().compose(c.localPose())).anyMatch(p->FreeStructureOps.coincident(p,external)));
    }
    @Test void groupsMoveRigidlyCopyWithNewIdsRenameUngroupAndDoNotInventJoints() throws Exception {
        Assembly a=FreeStructureOps.add(FreeStructureOps.add(Assembly.empty("A"),template("one"),Pose.IDENTITY),template("two"),Pose.of(1000,200,300,15,30,45));
        String x=a.instances().getFirst().id(),y=a.instances().getLast().id();a=FreeStructureOps.group(a,Set.of(x,y),"Group");
        Pose relative=a.instance(x).pose().inverse().compose(a.instance(y).pose());
        Assembly moved=FreeStructureOps.move(a,x,Pose.of(10,20,30,-40,60,15));assertTrue(moved.joints().isEmpty());
        assertTrue(FreeStructureOps.coincident(relative,moved.instance(x).pose().inverse().compose(moved.instance(y).pose())));
        Assembly copy=FreeStructureOps.copy(moved,"Copy");assertNotEquals(moved.groups().getFirst().id(),copy.groups().getFirst().id());
        assertEquals(copy.instances().stream().map(Instance::id).collect(java.util.stream.Collectors.toSet()),Set.copyOf(copy.groups().getFirst().members()));
        sameGeometry(moved,copy);assertEquals(JSON.valueToTree(copy),JSON.valueToTree(JSON.readValue(JSON.writeValueAsBytes(copy),Assembly.class)));
        copy=FreeStructureOps.renameGroup(copy,copy.groups().getFirst().id(),"Renamed");assertEquals("Renamed",copy.groups().getFirst().name());
        Assembly ungrouped=FreeStructureOps.ungroup(copy,copy.groups().getFirst().id());assertTrue(ungrouped.groups().isEmpty());sameGeometry(copy,ungrouped);
        assertTrue(FreeStructureOps.remove(a,x).groups().isEmpty(),"no dangling one-element groups");
        Assembly doubled=FreeStructureOps.duplicateSelection(a,Set.of(x,y),Pose.of(500,0,0,0,0,0));
        assertEquals(4,doubled.instances().size());assertEquals(2,doubled.groups().size());assertTrue(doubled.joints().isEmpty());
        Assembly remaining=FreeStructureOps.removeSelection(doubled,Set.of(x,y));assertEquals(2,remaining.instances().size());assertEquals(1,remaining.groups().size());
    }
    @Test void faceRayHasExactNormalAndRightHandedAxesAtRotatedSurface(){
        Assembly a=FreeStructureOps.add(Assembly.empty("A"),template("rotated"),Pose.of(400,-50,200,31,-22,47));
        var mesh=FreeStructureGeometry.evaluate(a).worldMeshes().getFirst();
        Pose centre=FreeStructureGeometry.evaluate(a).boxes().getFirst().centre();
        for(double[] axis:new double[][]{{1,0,0},{-1,0,0},{0,1,0},{0,-1,0},{0,0,1},{0,0,-1}}){
            Vec start=centre.point(axis[0]*2000,axis[1]*2000,axis[2]*2000),end=centre.point(0,0,0);
            double[] ray={start.x(),start.y(),start.z(),(end.x()-start.x())/2000,(end.y()-start.y())/2000,(end.z()-start.z())/2000};
            var hit=mesh.hitSurface(ray);assertNotNull(hit);Pose p=FreeStructureOps.surfacePose(hit);Vec z=p.point(0,0,1);
            assertArrayEquals(hit.normal().array(),new double[]{z.x()-p.x(),z.y()-p.y(),z.z()-p.z()},1e-8);
            Pose local=centre.inverse().compose(p);assertEquals(1,Math.sqrt(local.qx()*local.qx()+local.qy()*local.qy()+local.qz()*local.qz()+local.qw()*local.qw()),1e-12);
            assertEquals(0,hit.normal().x()*hit.tangent().x()+hit.normal().y()*hit.tangent().y()+hit.normal().z()*hit.tangent().z(),1e-10);
        }
        assertNull(mesh.hitSurface(new double[]{100000,100000,100000,1,0,0}));
    }
    @Test void historicalJsonDefaultsPreserveSnapshotFingerprint() throws Exception {
        Template old=new Template("legacy",1,"Legacy",List.of(new PhysicalPart("box",30,40,50,0,0,0,null)),List.of());
        Assembly a=FreeStructureOps.add(Assembly.empty("Old"),old,Pose.IDENTITY);ObjectNode json=JSON.valueToTree(a);json.remove("groups");
        ((ObjectNode)json.withArray("instances").get(0).get("templateSnapshot")).remove(List.of("partPoses","hiddenParts"));
        Assembly read=JSON.treeToValue(json,Assembly.class);assertTrue(read.groups().isEmpty());assertEquals(old.sha256(),read.instances().getFirst().snapshotSha256());sameGeometry(a,read);
        ObjectNode damaged=json.deepCopy();((ObjectNode)damaged.withArray("instances").get(0).get("templateSnapshot").get("parts").get(0)).put("widthMm",31);
        assertThrows(Exception.class,()->JSON.treeToValue(damaged,Assembly.class));
    }
}
