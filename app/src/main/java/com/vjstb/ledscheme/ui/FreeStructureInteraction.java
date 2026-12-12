package com.vjstb.ledscheme.ui;

import static com.vjstb.ledscheme.ui.FreeStructureTemplatePanel.t;
import com.vjstb.ledscheme.model.FreeStructure.*;
import com.vjstb.ledscheme.model.Scene;
import com.vjstb.ledscheme.model.StageVizCamera;
import com.vjstb.ledscheme.service.FreeStructureOps;
import com.vjstb.ledscheme.service.stageviz.StageVizMath;
import java.awt.Color;
import java.awt.event.MouseEvent;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/** World-space picking and XYZ gizmos using the shared camera/ray math. Preview never mutates the project. */
final class FreeStructureInteraction implements StageViz3DPanel.WorldInput {
    private static final double[][] AXES={{1,0,0},{0,1,0},{0,0,1}};
    private static final Color[] COLORS={new Color(255,135,125),new Color(140,240,160),new Color(130,185,255)};
    private final FreeStructureEditorPanel editor;
    boolean rotate;
    private Assembly start;
    private Scene startScene;
    private String movingId;
    private Pose pose;
    private double[] origin, planeNormal, grab;
    private int axis=-1, pressX,pressY;
    private double axisStart, lastAngle, totalAngle;
    private boolean towerGesture;
    private record Face(String owner,Pose world) { }
    private Face hover;
    private Assembly surfaceStart;
    private Scene surfaceScene;
    private String surfaceOwner,surfaceConnector;

    FreeStructureInteraction(FreeStructureEditorPanel editor){this.editor=editor;}
    private StageVizCamera camera(){return editor.view.getCamera();}
    private int width(){return Math.max(1,editor.view.viewport().getWidth());}
    private int height(){return Math.max(1,editor.view.viewport().getHeight());}
    private double[] ray(MouseEvent e){return StageVizMath.pickRay(camera(),(double)width()/height(),2.0*e.getX()/width()-1,1-2.0*e.getY()/height());}
    double[] pixel(double[] point){double[] p=StageVizMath.project(camera(),(double)width()/height(),point);return new double[]{(p[0]+1)*width()/2,(1-p[1])*height()/2,p[2]};}
    private static double[] point(Pose p){return new double[]{p.x(),p.y(),p.z()};}
    private static double[] offset(double[] o,int axis,double distance){double[] p=o.clone();p[axis]+=distance;return p;}
    private double[] currentOrigin(){
        if(editor.workspace!=null&&editor.workspace.towerSelected())return point(editor.workspace.towerWorldPose());
        Assembly a=editor.assembly();return a==null||editor.selectedId()==null?null:point(editor.worldPose(a.instance(editor.selectedId()).pose()));}
    private static double[] ring(double[] o,int axis,double radius,double angle){double[] p=o.clone();p[(axis+1)%3]+=Math.cos(angle)*radius;p[(axis+2)%3]+=Math.sin(angle)*radius;return p;}

    List<StageViz3DPanel.WorldLine> lines(StageVizCamera camera){
        var result=new ArrayList<StageViz3DPanel.WorldLine>();double[] o=currentOrigin();
        if(hover!=null&&editor.tools.surfaceMode()>0)frameLines(result,surfaceFrame(hover),camera);
        else if(editor.assembly()!=null&&editor.selectedId()!=null&&editor.connectorId()!=null)
            frameLines(result,editor.connectorWorld(editor.assembly().instance(editor.selectedId()),editor.connectorId()),camera);
        if(o!=null){double len=StageVizMath.gizmoLengthMm(camera,o);
            for(int ax=0;ax<3;ax++)if(rotate){for(int k=0;k<64;k++)result.add(new StageViz3DPanel.WorldLine(
                    ring(o,ax,len*.8,k*Math.PI/32),ring(o,ax,len*.8,(k+1)*Math.PI/32),COLORS[ax],k==0?"XYZ".substring(ax,ax+1):null));}
            else result.add(new StageViz3DPanel.WorldLine(o,offset(o,ax,len),COLORS[ax],"XYZ".substring(ax,ax+1)));
        }
        Assembly a=editor.assembly();var fixed=editor.fixed();
        if(a!=null && editor.selectedId()!=null && editor.connectorId()!=null && fixed!=null){
            try{Pose f=editor.connectorWorld(a.instance(fixed.instanceId()),fixed.connectorId());
                Pose m=editor.connectorWorld(a.instance(editor.selectedId()),editor.connectorId());
                if(!Objects.equals(fixed.instanceId(),editor.selectedId()))result.add(new StageViz3DPanel.WorldLine(point(f),point(m),Color.CYAN,null));
            }catch(IllegalArgumentException ignored){/* A removed endpoint is not a fabricated frame. */}
        }
        return result;
    }
    private static void frameLines(List<StageViz3DPanel.WorldLine> lines,Pose p,StageVizCamera camera){
        double len=StageVizMath.gizmoLengthMm(camera,point(p))*.45;
        for(int k=0;k<3;k++){Vec end=p.point(AXES[k][0]*len,AXES[k][1]*len,AXES[k][2]*len);
            lines.add(new StageViz3DPanel.WorldLine(point(p),new double[]{end.x(),end.y(),end.z()},COLORS[k],"xyz".substring(k,k+1)));}
    }
    List<StageViz3DPanel.WorldMarker> markers(){
        var result=new ArrayList<StageViz3DPanel.WorldMarker>();Assembly a=editor.assembly();if(a==null)return result;
        for(int index=0;index<a.instances().size();index++) {Instance i=a.instances().get(index);int cindex=0;
            for(Connector c:i.templateSnapshot().connectors()) {cindex++;
                boolean selected=Objects.equals(i.id(),editor.selectedId())&&Objects.equals(c.connectorId(),editor.connectorId());
                var fixed=editor.fixed();boolean target=fixed!=null&&fixed.instanceId().equals(i.id())&&fixed.connectorId().equals(c.connectorId());
                Joint joint=a.joints().stream().filter(j->uses(j,i.id(),c.connectorId())).findFirst().orElse(null);
                String label=(index+1)+"."+cindex;
                if(joint!=null){
                    // A real joint has coincident endpoints. Draw its pair once, never two overlapping labels.
                    if(!joint.aInstanceId().equals(i.id())||!joint.aConnectorId().equals(c.connectorId()))continue;
                    Instance other=a.instance(joint.bInstanceId());
                    int otherConnector=other.templateSnapshot().connectors().indexOf(other.templateSnapshot().connector(joint.bConnectorId()))+1;
                    label+=" [=] "+(a.instances().indexOf(other)+1)+"."+otherConnector;
                    selected|=Objects.equals(other.id(),editor.selectedId())&&Objects.equals(joint.bConnectorId(),editor.connectorId());
                    target|=fixed!=null&&fixed.instanceId().equals(other.id())&&fixed.connectorId().equals(joint.bConnectorId());
                }
                result.add(new StageViz3DPanel.WorldMarker(point(editor.connectorWorld(i,c.connectorId())),
                        selected?Color.YELLOW:target?Color.CYAN:joint!=null?Color.LIGHT_GRAY:Color.WHITE,label,selected||target));
            }
        }
        if(hover!=null&&editor.tools.surfaceMode()>0)result.add(new StageViz3DPanel.WorldMarker(point(surfaceFrame(hover)),Color.CYAN,"+",true));
        return result;
    }
    private static boolean uses(Joint j,String i,String c){return j.aInstanceId().equals(i)&&j.aConnectorId().equals(c)||j.bInstanceId().equals(i)&&j.bConnectorId().equals(c);}

    @Override public void pressed(MouseEvent e){
        if(editor.workspace!=null&&editor.workspace.inserting()){editor.workspace.confirmInsertion();return;}
        cancel();Assembly a=editor.assembly();if(a==null&&editor.workspace==null)return;
        if(editor.tools.surfaceMode()>0){
            hover=face(e);if(hover==null)return;
            surfaceStart=editor.savedAssembly();surfaceScene=editor.scene();surfaceOwner=hover.owner();
            surfaceConnector=editor.tools.surfaceMode()==2?editor.connectorId():com.vjstb.ledscheme.model.FreeStructure.newId();
            if(surfaceConnector==null){cancel();return;}updateSurface(e);return;
        }
        int handle=pickHandle(e.getX(),e.getY());
        if(handle<0){
            Instance nearestInstance=null;Connector nearestConnector=null;double nearest=11;
            for(Instance i:a==null?List.<Instance>of():a.instances())for(Connector c:i.templateSnapshot().connectors()){
                double[] p=pixel(point(editor.connectorWorld(i,c.connectorId())));
                double d=Math.hypot(p[0]-e.getX(),p[1]-e.getY());
                if(p[2]>0 && d<nearest){nearest=d;nearestInstance=i;nearestConnector=c;}
            }
            if(nearestConnector!=null){editor.select(nearestInstance.id(),nearestConnector.connectorId());return;}
            String id=null;double distance=Double.POSITIVE_INFINITY;double[] ray=ray(e);
            for(var mesh:editor.workspace==null?editor.symbolMeshes():editor.displayMeshes()){double d=mesh.hit(ray);if(d<distance){distance=d;id=mesh.ownerId();}}
            if(editor.workspace!=null&&editor.workspace.pickTower(id)){
                if(rotate)return;
            }else{
            editor.selectOwnerAssembly(id);
            if(e.isShiftDown()){editor.select(id,null,true);return;}
            if(id==null||!editor.selectedIds.contains(id))editor.select(id,null);
            if(id==null||rotate)return;
            }
        }
        towerGesture=editor.workspace!=null&&editor.workspace.towerSelected();
        if(towerGesture){editor.workspace.beginTowerGesture();pose=editor.workspace.towerWorldPose();}
        else {movingId=editor.selectedId();if(movingId==null)return;
            start=editor.savedAssembly();pose=editor.worldPose(start.instance(movingId).pose());}
        startScene=editor.scene();origin=point(pose);
        axis=handle;pressX=e.getX();pressY=e.getY();lastAngle=totalAngle=0;
        if(rotate){planeNormal=AXES[axis];grab=plane(ray(e),origin,planeNormal);}
        else if(axis>=0){axisStart=StageVizMath.closestParamOnAxis(ray(e),origin,AXES[axis]);if(!Double.isFinite(axisStart)){cancel();return;}}
        else {planeNormal=StageVizMath.forward(camera());grab=plane(ray(e),origin,planeNormal);}
        if((rotate||axis<0)&&grab==null)cancel();
    }
    private int pickHandle(int x,int y){double[] o=currentOrigin();if(o==null)return -1;double len=StageVizMath.gizmoLengthMm(camera(),o);int best=-1;double distance=8;
        for(int ax=0;ax<3;ax++){int count=rotate?64:1;for(int k=0;k<count;k++){
            // Leave a small central dead zone so the selected joint can still be clicked.
            double[] p=pixel(rotate?ring(o,ax,len*.8,k*Math.PI/32):offset(o,ax,len*.18));
            double[] q=pixel(rotate?ring(o,ax,len*.8,(k+1)*Math.PI/32):offset(o,ax,len));
            if(p[2]<=0||q[2]<=0)continue;double d=StageVizMath.distToSegmentPx(x,y,p[0],p[1],q[0],q[1]);
            if(d<distance){distance=d;best=ax;}
        }}return best;
    }
    @Override public void dragged(MouseEvent e){
        if(surfaceStart!=null){updateSurface(e);return;}
        if(start==null&&!towerGesture||Math.hypot(e.getX()-pressX,e.getY()-pressY)<3)return;
        if(editor.scene()!=startScene || (!towerGesture&&editor.savedAssembly()!=start)){cancel();return;}
        try{Pose next;
            if(rotate){double[] hit=plane(ray(e),origin,planeNormal);if(hit==null)return;
                double[] u=subtract(grab,origin),v=subtract(hit,origin),cross=cross(u,v);
                double angle=Math.toDegrees(Math.atan2(dot(planeNormal,cross),dot(u,v)));
                totalAngle+=StageVizMath.normalizeDeg(angle-lastAngle);lastAngle=angle;
                double radians=Math.toRadians(e.isControlDown()?totalAngle:StageVizMath.snap(totalAngle,5))/2;
                double sin=Math.sin(radians);Pose rotation=new Pose(0,0,0,AXES[axis][0]*sin,AXES[axis][1]*sin,AXES[axis][2]*sin,Math.cos(radians));
                Pose q=rotation.compose(new Pose(0,0,0,pose.qx(),pose.qy(),pose.qz(),pose.qw()));
                next=new Pose(pose.x(),pose.y(),pose.z(),q.qx(),q.qy(),q.qz(),q.qw());
            }else{double[] p=origin.clone();double step=e.isControlDown()?0:10;
                if(axis>=0){double v=StageVizMath.closestParamOnAxis(ray(e),origin,AXES[axis]);if(!Double.isFinite(v))return;p[axis]+=StageVizMath.snap(v-axisStart,step);}
                else{double[] hit=plane(ray(e),origin,planeNormal);if(hit==null)return;for(int k=0;k<3;k++)p[k]+=StageVizMath.snap(hit[k]-grab[k],step);}
                next=new Pose(p[0],p[1],p[2],pose.qx(),pose.qy(),pose.qz(),pose.qw());
            }
            if(towerGesture)editor.workspace.previewTower(next);
            else editor.preview(FreeStructureOps.moveSelection(start,editor.selectedIds,movingId,editor.localPose(next)));
        }catch(RuntimeException failure){cancel();editor.showError(failure.getMessage());}
    }
    @Override public void released(MouseEvent e){
        if(towerGesture){towerGesture=false;editor.workspace.finishTowerGesture();return;}
        if(surfaceStart!=null){Assembly before=surfaceStart,after=editor.assembly();String owner=surfaceOwner,id=surfaceConnector;
            boolean current=editor.scene()==surfaceScene&&editor.savedAssembly()==before;surfaceStart=null;editor.clearPreview();
            if(current&&after!=before){try{editor.commit(after);editor.selectConnector(owner,id);editor.tools.surfaceMode(0);}catch(RuntimeException failure){editor.showError(failure.getMessage());}}
            return;
        }
        if(start==null)return;
        Assembly before=start,after=editor.assembly();boolean current=editor.scene()==startScene&&editor.savedAssembly()==before;
        start=null;editor.clearPreview();
        if(current&&after!=before&&!FreeStructureOps.coincident(before.instance(movingId).pose(),after.instance(movingId).pose())){
            try{editor.commit(after);}catch(RuntimeException failure){editor.showError(failure.getMessage());}
        }
    }
    @Override public void cancel(){boolean active=start!=null||surfaceStart!=null;start=null;surfaceStart=null;hover=null;
        if(towerGesture){towerGesture=false;editor.workspace.cancelTowerGesture();}
        if(editor.workspace!=null){editor.workspace.cancelInsertion();editor.workspace.cancelAutomaticPreview();}
        if(active)editor.clearPreview();}
    @Override public void moved(MouseEvent e){
        if(editor.workspace!=null&&editor.workspace.inserting()){editor.workspace.moveInsertion(ray(e));return;}
        if(editor.tools.surfaceMode()>0)hover=face(e);else hover=null;}
    private Pose surfaceFrame(Face face){return face.world().compose(Pose.of(0,0,0,0,0,editor.tools.twist()));}
    private Face face(MouseEvent e){if(editor.geometry()==null)return null;double nearest=Double.POSITIVE_INFINITY;Face result=null;
        for(var mesh:editor.geometry().worldMeshes()){
            if(editor.tools.surfaceMode()==2&&!Objects.equals(mesh.ownerId(),editor.selectedId()))continue;
            var hit=mesh.hitSurface(ray(e));if(hit!=null&&hit.distance()<nearest){nearest=hit.distance();result=new Face(mesh.ownerId(),FreeStructureOps.surfacePose(hit));}
        }return result;
    }
    private void updateSurface(MouseEvent e){
        if(editor.scene()!=surfaceScene||editor.savedAssembly()!=surfaceStart){cancel();return;}
        Face hit=face(e);if(hit==null||!hit.owner().equals(surfaceOwner)){hover=null;editor.clearPreview();return;}
        hover=hit;
        try{Instance i=surfaceStart.instance(surfaceOwner);
            Connector c=new Connector(surfaceConnector,editor.tools.connectorName(),editor.tools.compatibility(),editor.worldPose(i.pose()).inverse().compose(surfaceFrame(hit)));
            editor.preview(FreeStructureOps.connector(surfaceStart,surfaceOwner,c));
        }catch(RuntimeException failure){cancel();editor.showError(failure.getMessage());}
    }
    private static double[] plane(double[] r,double[] o,double[] normal){double denom=normal[0]*r[3]+normal[1]*r[4]+normal[2]*r[5];if(Math.abs(denom)<1e-8)return null;
        double d=(normal[0]*(o[0]-r[0])+normal[1]*(o[1]-r[1])+normal[2]*(o[2]-r[2]))/denom;if(d<0)return null;
        return new double[]{r[0]+r[3]*d,r[1]+r[4]*d,r[2]+r[5]*d};}
    private static double[] subtract(double[] a,double[] b){return new double[]{a[0]-b[0],a[1]-b[1],a[2]-b[2]};}
    private static double dot(double[] a,double[] b){return a[0]*b[0]+a[1]*b[1]+a[2]*b[2];}
    private static double[] cross(double[] a,double[] b){return new double[]{a[1]*b[2]-a[2]*b[1],a[2]*b[0]-a[0]*b[2],a[0]*b[1]-a[1]*b[0]};}
}
