package com.vjstb.ledscheme.service;

import com.vjstb.ledscheme.model.*;
import com.vjstb.ledscheme.service.stageviz.StageVizCabinetLayout;
import java.util.List;

/** Converts nominal screen origins into the visible-bounds centres used by the venue renderer. */
public final class PrerigLayouts {
    private PrerigLayouts() { }
    public static StageVizPlacement placement(Screen screen, CabinetType type, Workspace workspace) {
        var geometry=StageVizCabinetLayout.of(screen,type,workspace);
        return placement(screen, type, geometry);
    }
    public static StageVizPlacement placement(Screen screen, CabinetType type, StageVizCabinetLayout.Layout geometry) {
        double center=-geometry.maskRectMm()[0]+geometry.widthMm()/2;
        double a=Math.toRadians(screen.getStructurePoseYawDeg());
        double bottom=screen.getRows()*type.getHeightMm()+geometry.maskRectMm()[1]-geometry.heightMm();
        if(screen.getMountType()==ScreenMountType.FLOOR) {
            double z=-geometry.maskRectMm()[1];
            return new StageVizPlacement(screen.getId(),screen.getStructurePoseXMm()+Math.cos(a)*center+Math.sin(a)*z,
                    screen.getStructureScreenElevationMm(),screen.getStructurePoseZMm()-Math.sin(a)*center+Math.cos(a)*z,screen.getStructurePoseYawDeg());
        }
        return new StageVizPlacement(screen.getId(),screen.getStructurePoseXMm()+Math.cos(a)*center,
                screen.getStructureScreenElevationMm()+bottom,screen.getStructurePoseZMm()-Math.sin(a)*center,
                screen.getStructurePoseYawDeg());
    }
    /** Inverse of placement(), including hidden top/left cabinets and floor coordinates. */
    public static void projectPlacement(Screen screen, StageVizPlacement target, CabinetType type, Workspace workspace) {
        var geometry = StageVizCabinetLayout.of(screen, type, workspace);
        double center = -geometry.maskRectMm()[0] + geometry.widthMm()/2;
        double a = Math.toRadians(target.getYawDeg());
        boolean floor = screen.getMountType() == ScreenMountType.FLOOR;
        double bottom = floor ? 0 : screen.getRows()*type.getHeightMm()+geometry.maskRectMm()[1]-geometry.heightMm();
        double floorZ = floor ? -geometry.maskRectMm()[1] : 0;
        screen.setStructurePoseXMm(target.getXMm()-Math.cos(a)*center-Math.sin(a)*floorZ);
        screen.setStructurePoseZMm(target.getZMm()+Math.sin(a)*center-Math.cos(a)*floorZ);
        screen.setStructurePoseYawDeg(target.getYawDeg());
        screen.setStructureScreenElevationMm(target.getYMm()-bottom);
    }
    private static List<StageVizLayout> editableLayouts(Scene scene) {
        var active = SceneSpace.active(scene);
        return active == null ? scene.getStageVizLayouts() : List.of(active);
    }
    public static void apply(Scene scene,List<Screen> screens,java.util.function.Function<Screen,CabinetType> types,Workspace workspace) {
        for(Screen screen:screens) {
            CabinetType type=types.apply(screen);if(type==null)continue;
            screen.setPrerigPlaced(true);
            for(StageVizLayout layout:editableLayouts(scene)) {
                StageVizPlacement next=placement(screen,type,workspace),old=layout.placementFor(screen.getId());
                if(old==null)layout.getPlacements().add(next);
                else {old.setXMm(next.getXMm());old.setYMm(next.getYMm());old.setZMm(next.getZMm());old.setYawDeg(next.getYawDeg());}
                SceneSpace.captureAttachments(layout, List.of(screen));
            }
        }
    }
    /** Re-shaping or joining an assembly preserves its reference placement in each venue layout. */
    public static void applyRelativeTo(Scene scene,Screen reference,List<Screen> screens,
            java.util.function.Function<Screen,CabinetType> types,Workspace workspace) {
        CabinetType referenceType=types.apply(reference);if(referenceType==null)return;
        StageVizPlacement localReference=placement(reference,referenceType,workspace);
        for(Screen screen:screens)screen.setPrerigPlaced(true);
        for(StageVizLayout layout:editableLayouts(scene)){
            StageVizPlacement anchor=layout.placementFor(reference.getId());
            if(anchor==null)anchor=localReference;
            double yaw=anchor.getYawDeg()-localReference.getYawDeg(),a=Math.toRadians(yaw);
            double offsetX=anchor.getXMm()-Math.cos(a)*localReference.getXMm()-Math.sin(a)*localReference.getZMm();
            double offsetZ=anchor.getZMm()+Math.sin(a)*localReference.getXMm()-Math.cos(a)*localReference.getZMm();
            double offsetY=anchor.getYMm()-localReference.getYMm();
            for(Screen screen:screens){
                if(types.apply(screen)==null)continue;
                StageVizPlacement local=placement(screen,types.apply(screen),workspace);
                StageVizPlacement target=layout.placementFor(screen.getId());
                if(target==null){target=new StageVizPlacement(screen.getId(),0,0,0,0);layout.getPlacements().add(target);}
                target.setXMm(offsetX+Math.cos(a)*local.getXMm()+Math.sin(a)*local.getZMm());
                target.setZMm(offsetZ-Math.sin(a)*local.getXMm()+Math.cos(a)*local.getZMm());
                target.setYMm(offsetY+local.getYMm());target.setYawDeg(local.getYawDeg()+yaw);
            }
            SceneSpace.captureAttachments(layout, screens);
        }
        var active = SceneSpace.active(scene);
        if (active != null) SceneSpace.projectToScreens(scene, active, types, workspace);
    }

}
