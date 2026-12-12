package com.vjstb.ledscheme.service;

import com.vjstb.ledscheme.model.ScreenPath;
import java.util.List;

/** Close a rigid chain at both requested ends, without stretching panels or bypassing angle grids.
 * A bounded local search may leave a residual: callers must reject approval in that case. */
final class ScreenEndpointFit {
    private ScreenEndpointFit() { }

    static List<ScreenGeometry.Pose> close(ScreenPath path, List<ScreenGeometry.Column> specs,
            List<ScreenGeometry.Pose> seed, List<Double> joints) {
        if (seed.isEmpty()) return seed;
        var end=path.segments().getLast().end();
        double tx=end.x()-path.start().x(),tz=end.z()-path.start().z(),target=Math.hypot(tx,tz);
        double[] angles=joints.stream().mapToDouble(Double::doubleValue).toArray();
        double total=specs.stream().mapToDouble(ScreenGeometry.Column::widthMm).sum();
        if(Math.abs(total-target)<=ScreenGeometry.ENDPOINT_TOLERANCE_MM)java.util.Arrays.fill(angles,0);
        boolean[] straight=new boolean[angles.length];
        for(int i=0;i<angles.length;i++)straight[i]=Math.abs(angles[i])<1e-8;
        // For fixed joints the start yaw is free: rotate the whole chain toward the requested end.
        // The remaining error is scalar (distance between the ends).
        for(int pass=0;pass<96 && angles.length>0;pass++) {
            double[][] edges=edges(specs,angles);
            double ex=edges[specs.size()][0],ez=edges[specs.size()][1];
            double error=Math.abs(Math.hypot(ex,ez)-target);
            if(error<=ScreenGeometry.ENDPOINT_TOLERANCE_MM)break;
            int best=-1;double bestAngle=0,bestError=error,bestChange=Double.POSITIVE_INFINITY;
            for(int j=0;j<angles.length;j++) {
                // Do not solve a short straight section by folding it into a zigzag.
                if(straight[j])continue;
                double ax=edges[j+1][0],az=edges[j+1][1],bx=ex-ax,bz=ez-az;
                double product=Math.hypot(ax,az)*Math.hypot(bx,bz);
                if(product<1e-12)continue;
                double c=Math.max(-1,Math.min(1,(target*target-ax*ax-az*az-bx*bx-bz*bz)/(2*product)));
                double root=Math.acos(c),relative=Math.atan2(bz,bx)-Math.atan2(az,ax);
                for(double sign:new double[]{-1,1}) {
                    double wanted=angles[j]-ScreenGeometry.normalize(Math.toDegrees(sign*root-relative));
                    double grid=path.angleStepEnabled()?path.angleStepDeg():0;
                    for(int adjacent=-1;adjacent<=1;adjacent++) {
                        if(grid==0&&adjacent!=0)continue;
                        double candidate=constrain(wanted+adjacent*grid,j,specs,path);
                        double delta=Math.toRadians(candidate-angles[j]),cos=Math.cos(delta),sin=Math.sin(delta);
                        double x=ax+cos*bx+sin*bz,z=az-sin*bx+cos*bz;
                        double next=Math.abs(Math.hypot(x,z)-target),change=Math.abs(candidate-angles[j]);
                        if(next<bestError-1e-8 || next<=ScreenGeometry.ENDPOINT_TOLERANCE_MM&&bestError<=ScreenGeometry.ENDPOINT_TOLERANCE_MM&&change<bestChange) {
                            best=j;bestAngle=candidate;bestError=next;bestChange=change;
                        }
                    }
                }
            }
            if(best<0){
                // On an angle grid, two small changes may close the end even when either change
                // alone makes it worse. Bound this neighbourhood to keep dragging responsive.
                double[] pair=path.angleStepEnabled()?pairedStep(path,specs,angles,straight,edges,target,error):null;
                if(pair==null)break;
                angles[(int)pair[0]]=pair[1];angles[(int)pair[2]]=pair[3];continue;
            }
            angles[best]=bestAngle;
        }
        double[][] edge=edges(specs,angles);double[] endEdge=edge[specs.size()];
        double yaw=seed.getFirst().yawDeg();
        if(target>1e-10&&Math.hypot(endEdge[0],endEdge[1])>1e-10)
            yaw=Math.toDegrees(Math.atan2(endEdge[1],endEdge[0])-Math.atan2(tz,tx));
        joints.clear();for(double angle:angles)joints.add(angle);
        return ScreenGeometry.approved(path.approved(yaw,joints),specs);
    }
    private static double[] pairedStep(ScreenPath path,List<ScreenGeometry.Column> specs,double[] angles,
            boolean[] straight,double[][] edges,double target,double error){
        double[] best=null;double bestError=error,bestChange=Double.POSITIVE_INFINITY;
        double[] end=edges[specs.size()];int stride=Math.max(1,(angles.length+63)/64);double step=path.angleStepDeg();
        for(int j=0;j<angles.length;j+=stride){
            if(straight[j])continue;
            for(int direction:new int[]{-1,1}){
                double first=constrain(angles[j]+direction*step,j,specs,path);
                if(Math.abs(first-angles[j])<1e-8)continue;
                double delta=Math.toRadians(first-angles[j]),cos=Math.cos(delta),sin=Math.sin(delta);
                double ax=edges[j+1][0],az=edges[j+1][1];
                for(int k=j+1;k<angles.length;k+=stride){
                    if(straight[k])continue;
                    double bx=edges[k+1][0]-ax,bz=edges[k+1][1]-az,cx=end[0]-edges[k+1][0],cz=end[1]-edges[k+1][1];
                    double px=ax+cos*bx+sin*bz,pz=az-sin*bx+cos*bz,qx=cos*cx+sin*cz,qz=-sin*cx+cos*cz;
                    double product=Math.hypot(px,pz)*Math.hypot(qx,qz);if(product<1e-12)continue;
                    double c=Math.max(-1,Math.min(1,(target*target-px*px-pz*pz-qx*qx-qz*qz)/(2*product)));
                    double root=Math.acos(c),relative=Math.atan2(qz,qx)-Math.atan2(pz,px);
                    for(double sign:new double[]{-1,1})for(int adjacent=-1;adjacent<=1;adjacent++){
                        double wanted=angles[k]-ScreenGeometry.normalize(Math.toDegrees(sign*root-relative));
                        double second=constrain(wanted+adjacent*step,k,specs,path),d=Math.toRadians(second-angles[k]);
                        double next=Math.abs(Math.hypot(px+Math.cos(d)*qx+Math.sin(d)*qz,pz-Math.sin(d)*qx+Math.cos(d)*qz)-target);
                        double change=Math.abs(first-angles[j])+Math.abs(second-angles[k]);
                        if(next<bestError-1e-8||next<=ScreenGeometry.ENDPOINT_TOLERANCE_MM&&bestError<=ScreenGeometry.ENDPOINT_TOLERANCE_MM&&change<bestChange){
                            best=new double[]{j,first,k,second};bestError=next;bestChange=change;
                        }
                    }
                }
            }
        }
        return best;
    }
    private static double constrain(double angle,int j,List<ScreenGeometry.Column> specs,ScreenPath path) {
        var a=specs.get(j);var b=specs.get(j+1);
        Double limit=ScreenGeometry.stricter(angle<0?a.concaveDeg():a.convexDeg(),angle<0?b.concaveDeg():b.convexDeg());
        return ScreenGeometry.constrainedAngle(angle,a.widthMm(),b.widthMm(),limit,path);
    }
    private static double[][] edges(List<ScreenGeometry.Column> specs,double[] angles) {
        double[][] points=new double[specs.size()+1][2];double yaw=0;
        for(int i=0;i<specs.size();i++) {
            if(i>0)yaw+=Math.toRadians(angles[i-1]);
            points[i+1][0]=points[i][0]+specs.get(i).widthMm()*Math.cos(yaw);
            points[i+1][1]=points[i][1]-specs.get(i).widthMm()*Math.sin(yaw);
        }
        return points;
    }
}
