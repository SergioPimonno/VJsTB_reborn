package com.vjstb.ledscheme.service.stageviz;

import com.vjstb.ledscheme.model.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

/** Angles belong on real visible cabinet seams in the preview, once per column rather than per row. */
class StageVizJointAnglesTest {
    private StageVizCabinetLayout.Box box(double x,double y,double cx,double z,double yaw){
        return new StageVizCabinetLayout.Box(x,y,500,500,100,0,0,1,1,0,0,1,1,
                CabinetMesh.of(null,0,x,y,500,500,100,cx,z,yaw));
    }
    private StageVizCabinetLayout.Layout layout(List<StageVizCabinetLayout.Box> boxes){
        return new StageVizCabinetLayout.Layout(boxes,1000,1000,new double[]{0,0,1000,1000},List.of(),100);
    }
    @Test void actualSignedAngleHasOneLabelAtTheTopVisibleSeam(){
        for(double angle:new double[]{-15,0,15}){
            double a=Math.toRadians(angle),cx=500+250*Math.cos(a),z=-250*Math.sin(a);
            var joints=StageVizJointAngles.of(layout(List.of(box(0,0,250,0,0),box(500,0,cx,z,angle),box(0,500,250,0,0),box(500,500,cx,z,angle))));
            assertEquals(1,joints.size());var joint=joints.getFirst();assertEquals(angle,joint.angleDeg(),1e-8);
            assertEquals(500,joint.x(),1e-8);assertEquals(0,joint.y(),1e-8);assertEquals(0,joint.z(),1e-8);
        }
    }
    @Test void hiddenTopRowUsesTheRemainingSharedSeamAndMissingNeighbourAddsNoPhantomLabel(){
        var joints=StageVizJointAngles.of(layout(List.of(box(0,0,250,0,0),box(0,500,250,0,0),box(500,500,750,0,0))));
        assertEquals(1,joints.size());assertEquals(500,joints.getFirst().y());
        assertTrue(StageVizJointAngles.of(layout(List.of(box(0,0,250,0,0)))).isEmpty());
        assertTrue(StageVizJointAngles.of(layout(List.of(box(0,0,250,0,0),box(500,0,800,0,0)))).isEmpty());
    }
}
