package com.vjstb.ledscheme.service.stageviz;

import com.vjstb.ledscheme.service.ScreenGeometry;
import java.util.*;

/** One label at the highest visible shared edge of each cabinet column pair.
 * Values come from actual rigid meshes, including approved and legacy circular screens. */
public final class StageVizJointAngles {
    private StageVizJointAngles() { }
    public record Joint(double x,double y,double z,double normalX,double normalZ,double angleDeg) { }
    public static List<Joint> of(StageVizCabinetLayout.Layout layout) {
        Map<Double,Joint> seams=new TreeMap<>();
        NavigableMap<Double,List<StageVizCabinetLayout.Box>> byLeft=new TreeMap<>();
        for(var box:layout.boxes())byLeft.computeIfAbsent(box.xMm(),key->new ArrayList<>()).add(box);
        for(var left:layout.boxes()) {
            double boundary=left.xMm()+left.wMm();
            for(var neighbours:byLeft.subMap(boundary-.01,true,boundary+.01,true).values())for(var right:neighbours){
            double top=Math.max(left.yMm(),right.yMm()),bottom=Math.min(left.yMm()+left.hMm(),right.yMm()+right.hMm());
            if(bottom-top<.01)continue;
            double[] ll=corner(left.mesh(),0,0),lr=corner(left.mesh(),1,0),rl=corner(right.mesh(),0,0),rr=corner(right.mesh(),1,0);
            if(ll==null||lr==null||rl==null||rr==null)continue;
            if(Math.hypot(lr[0]-rl[0],lr[2]-rl[2])>.1)continue;
            double a=-Math.toDegrees(Math.atan2(lr[2]-ll[2],lr[0]-ll[0]));
            double b=-Math.toDegrees(Math.atan2(rr[2]-rl[2],rr[0]-rl[0]));
            double angle=ScreenGeometry.normalize(b-a),normal=Math.toRadians(a+angle/2);
            var joint=new Joint((lr[0]+rl[0])/2,top,(lr[2]+rl[2])/2,Math.sin(normal),Math.cos(normal),angle);
            if(!seams.containsKey(boundary)||top<seams.get(boundary).y())seams.put(boundary,joint);
            }
        }
        return List.copyOf(seams.values());
    }
    private static double[] corner(CabinetMesh mesh,double u,double v) {
        for(int i=0;i<mesh.uv().length;i++)if(Math.abs(mesh.uv()[i][0]-u)<1e-8&&Math.abs(mesh.uv()[i][1]-v)<1e-8)return mesh.vertices()[i];
        return null;
    }
}
