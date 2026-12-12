package com.vjstb.ledscheme.service;

import com.vjstb.ledscheme.model.*;
import java.util.ArrayList;
import java.util.List;

/** Physical floor parts shared by the floor editor, assembly and venue views. X/Z are plan
 * coordinates, Y is height above the feet. Display leg height follows the existing floor editor. */
public final class FloorGeometry {
    public enum Kind { LEG, RAIL, CROSSBAR, CUP, TOOTH }
    public record Part(Kind kind, double x, double y, double z, double width, double height, double depth) {
        public int rgb() {
            return switch (kind) {
                case LEG -> 0x4d4f54;
                case RAIL -> 0x9ea1a6;
                case CROSSBAR -> 0x8c8f94;
                case CUP -> 0xb3261e;
                case TOOTH -> 0xe8e4a0;
            };
        }
    }
    private FloorGeometry() { }
    public static double frameTop(FloorCalc.Layout layout) {
        return FloorCalc.DISPLAY_LEG_HEIGHT_MM + layout.frameDepthMm();
    }
    public static List<Part> parts(Screen screen, CabinetType type, Workspace workspace, boolean cabinets) {
        var layout = FloorCalc.layout(screen, type, workspace);
        if (!layout.valid()) return List.of();
        var result = FloorCalc.compute(screen, type, workspace);
        var parts = new ArrayList<Part>();
        double leg = FloorCalc.DISPLAY_LEG_HEIGHT_MM, thickness = layout.frameDepthMm();
        for (var frame : result.frames()) {
            double[] f = FloorPickMath.frameFootprint(layout, frame);
            for (double x : new double[]{f[0]+10, f[0]+f[2]-50})
                for (double z : new double[]{f[1]+10, f[1]+f[3]-50})
                    parts.add(new Part(Kind.LEG,x,0,z,40,leg,40));
            double rail = Math.min(Math.max(20,Math.min(60,f[3]*.1)),f[3]*.45);
            parts.add(new Part(Kind.RAIL,f[0],leg,f[1],f[2],thickness,rail));
            parts.add(new Part(Kind.RAIL,f[0],leg,f[1]+f[3]-rail,f[2],thickness,rail));
            double cross = rail*.8;
            for (double x : new double[]{f[0],f[0]+f[2]/2-cross/2,f[0]+f[2]-cross})
                parts.add(new Part(Kind.CROSSBAR,x,leg,f[1]+rail,cross,thickness*.9,f[3]-2*rail));
        }
        for (var joint : result.shortSideJoints()) {
            double[] a=FloorPickMath.frameFootprint(layout,joint.a()), b=FloorPickMath.frameFootprint(layout,joint.b());
            double start=a[0]+a[2], width=Math.max(30,b[0]-start+20), cx=(start+b[0])/2;
            for (double z : new double[]{a[1]+a[3]*.18,a[1]+a[3]*.82})
                parts.add(new Part(Kind.CUP,cx-width/2,leg-10,z-25,width,thickness+20,50));
        }
        double cw=layout.cabinetWidthMm(), ch=layout.cabinetHeightMm();
        double inset=Math.min(70,Math.min(cw,ch)/4);
        for (var frame : result.frames()) for(int r=frame.row();r<frame.row()+frame.rowCount();r++)
            for(int c=frame.col();c<frame.colEnd();c++) {
                double y=frameTop(layout);
                if (cabinets) y+=FloorPickMath.DISPLAY_CABINET_THICKNESS_MM;
                double x0=c*cw+inset-18,x1=(c+1)*cw-inset-18,z0=r*ch+inset-18,z1=(r+1)*ch-inset-18;
                double[][] corners=result.teethPerCabinet()>=4?new double[][]{{x0,z0},{x1,z0},{x0,z1},{x1,z1}}
                        :result.teethPerCabinet()==3?new double[][]{{x0,z0},{x1,z0},{x0,z1}}:new double[][]{{x0,z0},{x1,z1}};
                for(var p:corners)parts.add(new Part(Kind.TOOTH,p[0],y,p[1],36,10,36));
            }
        return List.copyOf(parts);
    }
}
