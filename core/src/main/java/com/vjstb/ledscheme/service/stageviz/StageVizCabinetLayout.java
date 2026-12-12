package com.vjstb.ledscheme.service.stageviz;

import com.vjstb.ledscheme.model.CabinetInstance;
import com.vjstb.ledscheme.model.CabinetType;
import com.vjstb.ledscheme.model.Screen;
import com.vjstb.ledscheme.model.Workspace;
import com.vjstb.ledscheme.model.ScreenMountType;
import com.vjstb.ledscheme.service.FloorCalc;
import com.vjstb.ledscheme.service.FloorGeometry;
import com.vjstb.ledscheme.service.FloorPickMath;
import com.vjstb.ledscheme.service.ScreenLogic;
import com.vjstb.ledscheme.service.StructureCurveMath;
import java.util.ArrayList;
import java.util.List;

/**
 * Геометрия экрана для 3D-сцены: видимые кабинеты как коробки (прямоугольник в плоскости экрана + глубина) и
 * прямоугольник номинальной сетки маски. Запрос пользователя 2026-11-12: экран в сцене — это кабинеты с
 * глубиной, а не плоский прямоугольник; вырезанных/отсутствующих кабинетов в сцене нет, а часть маски, легшая на
 * них, показывается полупрозрачной с предупреждением.
 *
 * <p>Координаты — мм в плоскости экрана от левого верхнего угла описанного прямоугольника ВИДИМЫХ кабинетов (y
 * вниз, как в проекте). UV — доли текстур: «кабинеты» покрывает описанный прямоугольник
 * ({@code StageVizTextures#cabinets}), «маска» — номинальную сетку {@code cols × ширина типа} на {@code rows ×
 * высота типа}. Чистая логика без Swing и GL.
 */
public final class StageVizCabinetLayout {

    /** Глубина кабинета, если в типе она не задана, мм. */
    public static final double DEFAULT_DEPTH_MM = 100;

    /** Один кабинет-коробка. */
    public record Box(double xMm, double yMm, double wMm, double hMm, double depthMm,
                      double cabU0, double cabV0, double cabU1, double cabV1,
                      double maskU0, double maskV0, double maskU1, double maskV1, CabinetMesh mesh) {
    }

    /**
     * @param boxes           видимые кабинеты
     * @param widthMm         ширина описанного прямоугольника видимых кабинетов
     * @param heightMm        его высота
     * @param maskRectMm      {x, y, w, h} номинальной сетки маски в тех же координатах (может выходить за описанный
     *                        прямоугольник)
     * @param maskOnMissingRectsMm участки ({x, y, w, h}), где КОНТЕНТ маски лежит на отсутствующем кабинете: они
     *                        показываются полупрозрачными с красной рамкой и дают замечание. Чёрные зоны маски — это
     *                        отсутствие контента (запрос 2026-11-12), они сюда не входят: у вырезанных/отсутствующих
     *                        ячеек маска чёрная ({@code PixelGridRenderer#paintMask} красит только видимые кабинеты),
     *                        поэтому сегодня список всегда пуст — механизм нужен, когда на экраны ляжет контент
     *                        (обрезка по форме маски) и контент окажется над отсутствующим кабинетом
     * @param maxDepthMm      наибольшая глубина кабинета
     */
    public record Solid(CabinetMesh mesh, int rgb) { }

    public record Layout(List<Box> boxes, double widthMm, double heightMm, double[] maskRectMm,
                         List<double[]> maskOnMissingRectsMm, double maxDepthMm, List<Solid> solids) {
        public Layout(List<Box> boxes, double widthMm, double heightMm, double[] maskRectMm,
                List<double[]> missing, double depth) {
            this(boxes,widthMm,heightMm,maskRectMm,missing,depth,List.of());
        }
        public double[][] worldBoundsCorners(com.vjstb.ledscheme.model.StageVizPlacement placement) {
            if(boxes.isEmpty())return new double[0][3];
            List<double[][]> meshes=new ArrayList<>();
            for(var box:boxes)meshes.add(box.mesh().world(placement,widthMm,heightMm));
            for(var solid:solids)meshes.add(solid.mesh().world(placement,widthMm,heightMm));
            double[] b=StageVizMath.bounds(meshes);
            return new double[][]{{b[0],b[1],b[2]},{b[3],b[1],b[2]},{b[3],b[4],b[2]},{b[0],b[4],b[2]},
                    {b[0],b[1],b[5]},{b[3],b[1],b[5]},{b[3],b[4],b[5]},{b[0],b[4],b[5]}};
        }
        public boolean isEmpty() {
            return boxes.isEmpty();
        }
    }

    private StageVizCabinetLayout() {
    }

    public static Layout of(Screen screen, CabinetType defaultType, Workspace workspace) {
        if (defaultType == null) {
            return new Layout(List.of(), 0, 0, new double[]{0, 0, 0, 0}, List.of(), 0);
        }
        List<double[]> rects = new ArrayList<>();
        List<Double> depths = new ArrayList<>();
        List<CabinetInstance> visible = new ArrayList<>();
        double minX = Double.POSITIVE_INFINITY;
        double minY = Double.POSITIVE_INFINITY;
        double maxX = Double.NEGATIVE_INFINITY;
        double maxY = Double.NEGATIVE_INFINITY;
        for (CabinetInstance cab : screen.getCabinets()) {
            if (cab.isHidden()) {
                continue;
            }
            double[] r = ScreenLogic.cabinetRectMm(cab, defaultType, workspace);
            CabinetType eff = ScreenLogic.effectiveType(cab, defaultType, workspace);
            Double d = eff != null ? eff.getDepthMm() : defaultType.getDepthMm();
            rects.add(r);
            depths.add(d != null && d > 0 ? d : DEFAULT_DEPTH_MM);
            visible.add(cab);
            minX = Math.min(minX, r[0]);
            minY = Math.min(minY, r[1]);
            maxX = Math.max(maxX, r[0] + r[2]);
            maxY = Math.max(maxY, r[1] + r[3]);
        }
        double gridW = Math.max(1, screen.getCols() * defaultType.getWidthMm());
        double gridH = Math.max(1, screen.getRows() * defaultType.getHeightMm());
        if (visible.isEmpty()) {
            return new Layout(List.of(), 0, 0, new double[]{0, 0, gridW, gridH}, List.of(), 0);
        }
        boolean floor = screen.getMountType() == ScreenMountType.FLOOR;
        double floorTop = floor ? FloorGeometry.frameTop(FloorCalc.layout(screen,defaultType,workspace)) : 0;
        double w = maxX - minX;
        double h = maxY - minY;
        List<Box> boxes = new ArrayList<>(visible.size());
        var columns = com.vjstb.ledscheme.service.ScreenGeometryLayout.poses(screen, defaultType, workspace);
        var physicalColumns = screen.getScreenPath() != null ? com.vjstb.ledscheme.service.ScreenGeometryLayout.columns(screen,defaultType,workspace) : null;
        double maxDepth = 0;
        for (int i = 0; i < visible.size(); i++) {
            double[] r = rects.get(i);
            CabinetInstance cab = visible.get(i);
            double depth=floor?FloorPickMath.DISPLAY_CABINET_THICKNESS_MM:depths.get(i);
            maxDepth = Math.max(maxDepth, depth);
            double x = r[0] - minX;
            double y = r[1] - minY;
            CabinetType effective = ScreenLogic.effectiveType(cab, defaultType, workspace);
            var shape = cab.getShapeOverride() != null ? cab.getShapeOverride() : effective.getShape();
            double rotation = cab.getRotationOverride() != null ? cab.getRotationOverride() : effective.getRotationDeg();
            double cx = x + r[2] / 2, cz = 0, yaw = 0;
            if (!floor && (screen.getScreenPath() != null || screen.getStructureCurveType().isCurved()) && cab.getColIndex() >= 0 && cab.getColIndex() < columns.size()) {
                var col = columns.get(cab.getColIndex());
                double flatCenter = physicalColumns != null ? physicalColumns.flatCenters().get(cab.getColIndex()) : (cab.getColIndex()+0.5)*defaultType.getWidthMm();
                var center = col.at(r[0] + r[2] / 2 - flatCenter);
                cx = center.x() - minX;
                cz = center.z();
                yaw = col.yawDeg();
            }
            CabinetMesh mesh = CabinetMesh.of(shape, rotation, x, y, r[2], r[3], depths.get(i), cx, cz, yaw);
            if (floor) {
                // The same display thickness as the dedicated floor editor; texture UVs remain flat.
                double thickness=FloorPickMath.DISPLAY_CABINET_THICKNESS_MM;
                mesh=CabinetMesh.of(shape,rotation,x+4,y+4,Math.max(1,r[2]-8),Math.max(1,r[3]-8),thickness,x+r[2]/2,0,0);
                double[][] vertices=mesh.vertices();
                for(double[] v:vertices){double planY=v[1],extrusion=v[2];v[1]=h-floorTop-thickness-extrusion;v[2]=planY;}
            }
            boxes.add(new Box(x, y, r[2], r[3], depth,
                    x / w, y / h, (x + r[2]) / w, (y + r[3]) / h,
                    r[0] / gridW, r[1] / gridH, (r[0] + r[2]) / gridW, (r[1] + r[3]) / gridH, mesh));
        }
        List<Solid> solids=new ArrayList<>();
        if(floor) for(var part:FloorGeometry.parts(screen,defaultType,workspace,true)) {
            var mesh=CabinetMesh.of(null,0,
                    part.x()-minX,h-part.y()-part.height(),part.width(),part.height(),part.depth(),
                    part.x()-minX+part.width()/2,part.z()-minY+part.depth(),0);
            solids.add(new Solid(mesh,part.rgb()));
        }
        return new Layout(boxes, w, h, new double[]{-minX, -minY, gridW, gridH}, List.of(), maxDepth, List.copyOf(solids));
    }
}
