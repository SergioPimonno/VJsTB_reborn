package com.vjstb.ledscheme.service;
import com.vjstb.ledscheme.model.*;
import java.util.List;
import java.util.function.Function;

/** Read-only magnetic edge candidate. Confirmation is a separate model command. */
public final class ScreenEdgeSnap {
    private ScreenEdgeSnap() { }
    public record Candidate(Screen reference,boolean right,double interiorAngle,boolean toward,double distanceMm) { }
    public static Candidate nearest(Screen mover,List<Screen> screens,Function<Screen,CabinetType> types,Workspace workspace,double thresholdMm) {
        if(mover==null||types.apply(mover)==null)return null;
        Candidate best=null;
        for(Screen ref:screens) {
            if(ref==mover||types.apply(ref)==null||Math.abs(ref.getStructureScreenElevationMm()-mover.getStructureScreenElevationMm())>thresholdMm)continue;
            for(boolean right:new boolean[]{false,true}) {
                var a=StructureLayoutMath.compose(StructureLayoutMath.screenPose(ref),StructureLayoutMath.screenEdgePose(ref,types.apply(ref),workspace,right));
                var b=StructureLayoutMath.compose(StructureLayoutMath.screenPose(mover),StructureLayoutMath.screenEdgePose(mover,types.apply(mover),workspace,!right));
                double distance=Math.hypot(a.anchorX()-b.anchorX(),a.anchorZ()-b.anchorZ());
                double delta=ScreenGeometry.normalize(b.yawDeg()-a.yawDeg());
                if(distance<=thresholdMm&&Math.abs(delta)<=179&&(best==null||distance<best.distanceMm()))
                    best=new Candidate(ref,right,180-Math.abs(delta),right?delta<=0:delta>=0,distance);
            }
        }
        return best;
    }
}
