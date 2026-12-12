package com.vjstb.ledscheme.service;

import com.vjstb.ledscheme.model.FreeStructure.*;
import java.util.ArrayList;
import java.util.List;

/** Renderer/export boundary for the future interactive window and montage sources. No Swing/GL or library lookup.
 * PhysicalPart authoring coordinates are x=right, y=front, z=bottom; they map to (X,Y,Z)=(x,z,y), in mm.
 * Unlike RoomShape.fromModel, this adapter neither recentres nor rescales nor discards malformed geometry. */
public final class FreeStructureGeometry {
    private FreeStructureGeometry() { }
    public record Box(String instanceId, String snapshotSha256, int partIndex, String name,
                      Pose centre, double widthMm, double heightMm, double depthMm, Double weightKg) {
        public List<Vec> corners() {
            var result=new ArrayList<Vec>();
            for (int x : new int[]{-1,1}) for (int y : new int[]{-1,1}) for (int z : new int[]{-1,1})
                result.add(centre.point(x*widthMm/2,y*heightMm/2,z*depthMm/2));
            return List.copyOf(result);
        }
    }
    public record Frame(String instanceId, String connectorId, String group, Pose worldPose) { }
    public record Geometry(String assemblyId, List<Box> boxes, List<Frame> connectors) {
        public Geometry { boxes=List.copyOf(boxes); connectors=List.copyOf(connectors); }
        /** Exact oriented boxes, not axis-aligned bounds; preserves instance ownership for picking. */
        public List<com.vjstb.ledscheme.service.stageviz.WorldMesh> worldMeshes() {
            return boxes.stream().map(b -> new com.vjstb.ledscheme.service.stageviz.WorldMesh(b.instanceId(),b.partIndex(),
                    b.corners().stream().map(p -> new com.vjstb.ledscheme.service.stageviz.WorldMesh.Point(p.x(),p.y(),p.z())).toList(),
                    List.of(List.of(0,1,3,2),List.of(4,6,7,5),List.of(0,4,5,1),
                            List.of(2,3,7,6),List.of(0,2,6,4),List.of(1,5,7,3)))).toList();
        }
        /** null for an empty assembly, never a made-up zero-size object. */
        public Bounds bounds() {
            if (boxes.isEmpty()) return null;
            double x=Double.POSITIVE_INFINITY,y=x,z=x,xx=-x,yy=-x,zz=-x;
            for (Box b : boxes) for (Vec p : b.corners()) {
                x=Math.min(x,p.x()); y=Math.min(y,p.y()); z=Math.min(z,p.z());
                xx=Math.max(xx,p.x()); yy=Math.max(yy,p.y()); zz=Math.max(zz,p.z());
            }
            return new Bounds(new Vec(x,y,z),new Vec(xx,yy,zz));
        }
    }
    public record Bounds(Vec min, Vec max) { }
    /** The same nominal origin used by StructureLayoutMath, with the screen's vertical placement. */
    public static Pose screenFrame(com.vjstb.ledscheme.model.Screen screen) {
        return Pose.of(screen.getStructurePoseXMm(),screen.getStructureScreenElevationMm(),
                screen.getStructurePoseZMm(),screen.getStructurePoseYawDeg(),0,0);
    }
    public static Pose frame(Assembly assembly, com.vjstb.ledscheme.model.Scene scene) {
        if(assembly.screenId()==null)return Pose.IDENTITY;
        return screenFrame(scene.getScreens().stream().filter(s->s.getId().equals(assembly.screenId())).findFirst()
                .orElseThrow(()->new IllegalArgumentException("Missing symbol screen: "+assembly.screenId())));
    }
    public static Geometry evaluate(Assembly assembly, com.vjstb.ledscheme.model.Scene scene) {
        return evaluate(assembly,frame(assembly,scene));
    }
    /** A venue layout may place the same screen differently. Apply that exact placement delta once. */
    public static Geometry evaluate(Assembly assembly, com.vjstb.ledscheme.model.Scene scene,
            com.vjstb.ledscheme.model.StageVizLayout layout,
            java.util.function.Function<com.vjstb.ledscheme.model.Screen,com.vjstb.ledscheme.model.CabinetType> types,
            com.vjstb.ledscheme.model.Workspace workspace) {
        Pose frame=frame(assembly,scene);
        if(assembly.screenId()!=null && layout!=null) {
            var screen=scene.getScreens().stream().filter(s->s.getId().equals(assembly.screenId())).findFirst().orElseThrow();
            var target=layout.placementFor(screen.getId());
            if(target==null||!target.isVisible())throw new IllegalArgumentException("Symbol screen is not visible in this layout");
            var source=PrerigLayouts.placement(screen,types.apply(screen),workspace);
            Pose from=Pose.of(source.getXMm(),source.getYMm(),source.getZMm(),source.getYawDeg(),0,0);
            Pose to=Pose.of(target.getXMm(),target.getYMm(),target.getZMm(),target.getYawDeg(),0,0);
            frame=to.compose(from.inverse()).compose(frame);
        }
        return evaluate(assembly,frame);
    }
    public static Geometry evaluate(Assembly assembly) {
        return evaluate(assembly,Pose.IDENTITY);
    }
    private static Geometry evaluate(Assembly assembly, Pose frame) {
        FreeStructureOps.validate(assembly);
        var boxes=new ArrayList<Box>(); var connectors=new ArrayList<Frame>();
        for (Instance i : assembly.instances()) {
            var parts=i.templateSnapshot().parts();
            for (int p=0; p<parts.size(); p++) {
                if (i.templateSnapshot().hiddenParts().contains(p)) continue;
                var b=parts.get(p);
                Pose centre=frame.compose(i.pose()).compose(i.templateSnapshot().partPose(p)).compose(new Pose(b.getXMm(),b.getZMm()+b.getHeightMm()/2,b.getYMm(),0,0,0,1));
                boxes.add(new Box(i.id(),i.snapshotSha256(),p,b.getName(),centre,b.getWidthMm(),b.getHeightMm(),b.getDepthMm(),b.getWeightKg()));
            }
            for (Connector c : i.templateSnapshot().connectors()) connectors.add(new Frame(i.id(),c.connectorId(),c.group(),frame.compose(FreeStructureOps.worldConnector(i,c.connectorId()))));
        }
        return new Geometry(assembly.id(),boxes,connectors);
    }
}
