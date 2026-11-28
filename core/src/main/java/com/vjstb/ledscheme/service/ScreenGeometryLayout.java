package com.vjstb.ledscheme.service;

import com.vjstb.ledscheme.model.*;
import java.util.ArrayList;
import java.util.List;

/** Resolves heterogeneous library cabinets into one plan column per physical seam.
 * Incompatible per-row widths/manual offsets are reported; the original cabinet grid is never rewritten. */
public final class ScreenGeometryLayout {
    private ScreenGeometryLayout() { }
    public record Columns(List<ScreenGeometry.Column> specs, List<Double> flatCenters, String incompatibility, boolean unknownLimits) {
        public boolean compatible() { return incompatibility == null; }
    }
    public static Columns columns(Screen screen, CabinetType fallback, Workspace workspace) {
        List<ScreenGeometry.Column> specs = new ArrayList<>();
        List<Double> centers = new ArrayList<>();
        String incompatible = null;
        boolean unknownLimits = false;
        double expectedX = 0;
        for (int col = 0; col < screen.getCols(); col++) {
            Double x = null, width = null, concave = null, convex = null;
            boolean unknownConcave = false, unknownConvex = false, found = false;
            for (CabinetInstance cab : screen.getCabinets()) {
                if (cab.getColIndex() != col || cab.isHidden()) continue;
                double[] r = ScreenLogic.cabinetRectMm(cab, fallback, workspace);
                CabinetType type = ScreenLogic.effectiveType(cab, fallback, workspace);
                if (x != null && (Math.abs(x-r[0]) > .01 || Math.abs(width-r[2]) > .01))
                    incompatible = "path.rowsIncompatible";
                if (x == null) { x = r[0]; width = r[2]; }
                found = true;
                unknownConcave |= type.getMaxConcaveAngleDeg() == null;
                unknownConvex |= type.getMaxConvexAngleDeg() == null;
                concave = ScreenGeometry.stricter(concave, type.getMaxConcaveAngleDeg());
                convex = ScreenGeometry.stricter(convex, type.getMaxConvexAngleDeg());
            }
            if (!found) {
                x = expectedX; width = fallback.getWidthMm();
                concave = fallback.getMaxConcaveAngleDeg(); convex = fallback.getMaxConvexAngleDeg();
            }
            unknownLimits |= unknownConcave || unknownConvex || concave == null || convex == null;
            if (Math.abs(x - expectedX) > .01) incompatible = "path.offsetsIncompatible";
            specs.add(new ScreenGeometry.Column(width, concave, convex));
            centers.add(x + width/2);
            expectedX = x + width;
        }
        return new Columns(List.copyOf(specs), List.copyOf(centers), incompatible, unknownLimits);
    }
    public static List<ScreenGeometry.Pose> poses(Screen screen, CabinetType type, Workspace workspace) {
        if (screen.getScreenPath() != null) {
            Columns columns = columns(screen,type,workspace);
            if (screen.getScreenPath().jointAnglesDeg().size() == Math.max(0, columns.specs().size()-1))
                return ScreenGeometry.approved(screen.getScreenPath(),columns.specs());
            // Preserve the stored joints that still exist if the grid changed; UI demands reapproval.
            List<Double> joints = new ArrayList<>(screen.getScreenPath().jointAnglesDeg());
            while(joints.size()<Math.max(0,columns.specs().size()-1)) joints.add(0.0);
            return ScreenGeometry.approved(screen.getScreenPath().approved(screen.getScreenPath().startYawDeg(),
                    joints.subList(0,Math.max(0,columns.specs().size()-1))), columns.specs());
        }
        return ScreenGeometry.circular(screen.getStructureCurveType(),screen.getStructureCurveRadiusMm(),type.getWidthMm(),screen.getCols());
    }
    public static String validation(Screen screen, CabinetType type, Workspace workspace) {
        Columns columns = columns(screen,type,workspace);
        if (screen.getScreenPath()!=null && !columns.compatible()) return columns.incompatibility();
        if (screen.getScreenPath()!=null && screen.getScreenPath().jointAnglesDeg().size()!=Math.max(0,screen.getCols()-1))
            return "path.countChanged";
        List<ScreenGeometry.Pose> poses=poses(screen,type,workspace);
        boolean unknown=false;
        for(int i=1;i<poses.size();i++) {
            double angle=ScreenGeometry.normalize(poses.get(i).yawDeg()-poses.get(i-1).yawDeg());
            if(Math.abs(angle)<1e-8)continue;
            var a=columns.specs().get(i-1);var b=columns.specs().get(i);
            Double left=angle<0?a.concaveDeg():a.convexDeg(),right=angle<0?b.concaveDeg():b.convexDeg();
            Double limit=ScreenGeometry.stricter(left,right);
            if(limit!=null && Math.abs(angle)>limit+1e-7)return "path.limitExceeded";
            unknown|=left==null||right==null||columns.unknownLimits();
        }
        return unknown?"path.unknownLimits":null;
    }
}
