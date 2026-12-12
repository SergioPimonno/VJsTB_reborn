package com.vjstb.ledscheme.service;

import static org.junit.jupiter.api.Assertions.*;
import com.vjstb.ledscheme.model.FreeStructure.*;
import com.vjstb.ledscheme.model.PhysicalPart;
import java.util.List;
import org.junit.jupiter.api.Test;

class FreeStructureWorldMeshTest {
    @Test void orientedMeshesUseExactSnapshotCornersAndPickAllSixFaces(){
        Template template=new Template("t",1,"Part",List.of(new PhysicalPart("Box",400,300,800,20,30,40,null)),List.of());
        Assembly a=FreeStructureOps.add(Assembly.empty("A"),template,Pose.of(100,300,-40,37,18,-23));
        var geometry=FreeStructureGeometry.evaluate(a);var box=geometry.boxes().getFirst();var mesh=geometry.worldMeshes().getFirst();
        assertEquals(a.instances().getFirst().id(),mesh.ownerId());assertEquals(6,mesh.faces().size());
        for(int i=0;i<8;i++){var v=box.corners().get(i);assertArrayEquals(new double[]{v.x(),v.y(),v.z()},mesh.vertices().get(i).array());}
        Pose centre=box.centre();
        for(int axis=0;axis<3;axis++)for(int sign:new int[]{-1,1}){
            double[] local={0,0,0};local[axis]=sign*2000;Vec origin=centre.point(local[0],local[1],local[2]);
            double[] ray={origin.x(),origin.y(),origin.z(),(centre.x()-origin.x())/2000,(centre.y()-origin.y())/2000,(centre.z()-origin.z())/2000};
            double half=new double[]{200,400,150}[axis];assertEquals(2000-half,mesh.hit(ray),1e-6,"axis "+axis+" sign "+sign);
        }
        assertTrue(Double.isInfinite(mesh.hit(new double[]{100000,100000,100000,1,0,0})));
        assertThrows(UnsupportedOperationException.class,()->mesh.vertices().clear());assertThrows(UnsupportedOperationException.class,()->mesh.faces().getFirst().clear());
    }
    @Test void emptyAssemblyHasNoFabricatedMesh(){assertTrue(FreeStructureGeometry.evaluate(Assembly.empty("Empty")).worldMeshes().isEmpty());}
}
