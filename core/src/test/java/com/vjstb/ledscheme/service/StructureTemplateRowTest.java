package com.vjstb.ledscheme.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.vjstb.ledscheme.model.*;
import com.vjstb.ledscheme.model.FreeStructure.*;
import java.util.List;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class StructureTemplateRowTest {
    private static final ObjectMapper JSON=new ObjectMapper();
    private Screen screen(){Screen s=new Screen();s.setCols(8);return s;}
    private CabinetType type(){CabinetType c=new CabinetType();c.setWidthMm(500);return c;}
    private Template template(double step,Pose rotation){
        return new Template("row",1,"Asymmetric",List.of(new PhysicalPart("body",600,200,800,80,40,0,null)),
                List.of(new Connector("L","Left","g",Pose.of(-200,100,80,0,0,0)),
                        new Connector("R","Right","g",new Pose(-200+step,100,80,rotation.qx(),rotation.qy(),rotation.qz(),rotation.qw()))),
                List.of(),List.of(),new RowPair("L","R"));
    }
    @Test void fullRotatedJointFramesCoincideAndDifferentTemplateChangesPitch(){
        Screen s=screen();var before=JSON.valueToTree(s);
        // 180-degree twist around X: alternating full body rotations, still a straight connector row.
        Template a=template(1000,Pose.of(0,0,0,0,180,0));
        var row=StructureTemplateRow.preview(s,type(),a);
        assertEquals(4,row.assembly().instances().size());assertEquals(4000,row.end(),1e-6);
        assertEquals(200,row.assembly().instances().getFirst().pose().x());
        assertEquals(-100,row.assembly().instances().getFirst().pose().y());
        for(Joint j:row.assembly().joints())assertTrue(FreeStructureOps.coincident(
                FreeStructureOps.worldConnector(row.assembly().instance(j.aInstanceId()),j.aConnectorId()),
                FreeStructureOps.worldConnector(row.assembly().instance(j.bInstanceId()),j.bConnectorId())));
        Pose second=row.assembly().instances().get(1).pose();assertTrue(Math.abs(second.qx())>.99);
        assertEquals(80,second.z(),1e-6); // Translation uses asymmetric connector + rotated inverse, not a gap.
        var b=StructureTemplateRow.preview(s,type(),template(1250,Pose.IDENTITY));
        assertEquals(4,b.assembly().instances().size());assertEquals(5000,b.end(),1e-6);
        assertEquals(1250,b.assembly().instances().get(1).pose().x()-b.assembly().instances().getFirst().pose().x(),1e-6);
        assertEquals(before,JSON.valueToTree(s));
        s.setStructurePoseXMm(7000);s.setStructurePoseZMm(-2000);s.setStructurePoseYawDeg(90);
        Scene scene=new Scene();scene.getScreens().add(s);
        var geometry=FreeStructureGeometry.evaluate(row.assembly(),scene);
        Pose start=geometry.connectors().stream().filter(c->c.instanceId().equals(row.assembly().instances().getFirst().id())&&c.connectorId().equals("L")).findFirst().orElseThrow().worldPose();
        assertEquals(7000,start.x(),1e-6);assertEquals(-2000,start.z(),1e-6);
    }
    @Test void optionalPairRoundTripsWithoutChangingLegacyFingerprintOrSnapshot() throws Exception {
        Template paired=template(1000,Pose.IDENTITY);
        Template legacy=new Template(paired.templateId(),1,paired.name(),paired.parts(),paired.connectors());
        ObjectNode old=(ObjectNode)JSON.valueToTree(legacy);old.remove("rowPair");
        Template read=JSON.treeToValue(old,Template.class);assertNull(read.rowPair());assertEquals(legacy.sha256(),read.sha256());
        Instance frozen=Instance.of(legacy,Pose.IDENTITY);assertEquals(legacy.sha256(),frozen.snapshotSha256());
        assertNotEquals(legacy.sha256(),paired.sha256());assertEquals(JSON.valueToTree(paired),JSON.valueToTree(JSON.readValue(JSON.writeValueAsBytes(paired),Template.class)));
        var row=StructureTemplateRow.preview(screen(),type(),paired).assembly();
        assertEquals(JSON.valueToTree(row),JSON.valueToTree(JSON.readValue(JSON.writeValueAsBytes(row),Assembly.class)));
        assertEquals(legacy.sha256(),frozen.templateSnapshot().sha256());
    }
    @Test void rejectsMissingIncompatibleNonProgressingOffAxisAndUnsupportedRows(){
        Template t=template(1000,Pose.IDENTITY);Screen s=screen();
        assertThrows(IllegalArgumentException.class,()->StructureTemplateRow.preview(s,type(),new Template("old",1,"old",t.parts(),t.connectors())));
        for(RowPair p:List.of(new RowPair("L","gone"),new RowPair("L","L")))assertThrows(IllegalArgumentException.class,()->StructureTemplateRow.preview(s,type(),new Template("bad",1,"bad",t.parts(),t.connectors(),List.of(),List.of(),p)));
        assertThrows(IllegalArgumentException.class,()->StructureTemplateRow.preview(s,type(),template(0,Pose.IDENTITY)));
        assertThrows(IllegalArgumentException.class,()->StructureTemplateRow.preview(s,type(),template(-100,Pose.IDENTITY)));
        assertThrows(IllegalArgumentException.class,()->StructureTemplateRow.preview(s,type(),template(1,Pose.IDENTITY)));
        assertThrows(IllegalArgumentException.class,()->StructureTemplateRow.preview(s,type(),template(1000,Pose.of(0,0,0,45,0,0))));
        var incompatible=List.of(t.connectors().getFirst(),new Connector("R","Right","other",t.connectors().getLast().localPose()));
        assertThrows(IllegalArgumentException.class,()->StructureTemplateRow.preview(s,type(),new Template("bad",1,"bad",t.parts(),incompatible,List.of(),List.of(),t.rowPair())));
        assertThrows(IllegalArgumentException.class,()->StructureTemplateRow.preview(s,type(),new Template("hidden",1,"hidden",t.parts(),t.connectors(),List.of(),List.of(0),t.rowPair())));
        s.setStructureCurveType(ScreenCurveType.CONCAVE);
        assertThrows(IllegalArgumentException.class,()->StructureTemplateRow.preview(s,type(),t));
    }
    @Test void authoringRolesSurviveFlatteningOfRotatedPartsAndRejectInternalEndpoints(){
        Template t=template(1000,Pose.IDENTITY);Assembly a=FreeStructureOps.add(Assembly.empty("draft"),t,Pose.of(200,40,100,90,20,0));
        Instance i=a.instances().getFirst();Endpoint left=new Endpoint(i.id(),"L"),right=new Endpoint(i.id(),"R");
        Template symbol=FreeStructureOps.symbol(a,java.util.Set.of(i.id()),"saved",left,right);
        assertNotNull(symbol.rowPair());assertTrue(FreeStructureOps.coincident(t.connector("L").localPose(),symbol.connector(symbol.rowPair().leftConnectorId()).localPose()));
        a=FreeStructureOps.add(a,t,Pose.IDENTITY);String second=a.instances().getLast().id();
        a=FreeStructureOps.connect(a,i.id(),"R",second,"L");Assembly joined=a;
        assertThrows(IllegalArgumentException.class,()->FreeStructureOps.symbol(joined,java.util.Set.of(i.id(),second),"bad",left,right));
    }
}
