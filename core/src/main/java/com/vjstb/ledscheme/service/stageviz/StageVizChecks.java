package com.vjstb.ledscheme.service.stageviz;

import com.vjstb.ledscheme.i18n.UiText;
import com.vjstb.ledscheme.model.StageVizLayout;
import com.vjstb.ledscheme.model.StageVizPlacement;
import java.util.ArrayList;
import java.util.List;

/**
 * Замечания к раскладке 3D-сцены (полоса «Замечания» снизу этапа, по образцу планера пультовой): экран без
 * кабинетов, маска на отсутствующих кабинетах, пересечения экранов, экран под полом или за пределами пола. Чистая
 * логика: входные данные — {@link Item}, собранные этапом из проекта.
 */
public final class StageVizChecks {

    public enum Level { ERROR, WARNING, INFO }

    /** Одно замечание; {@code screenId} — к какому экрану относится (клик выбирает его), может быть {@code null}. */
    public record Warning(Level level, String text, String screenId) {
    }

    /** Данные экрана для проверок: размеры описанного прямоугольника видимых кабинетов и глубина — мм. */
    public record Item(String screenId, String name, StageVizPlacement placement, double widthMm, double heightMm,
                       double depthMm, int cabinetCount, int missingMaskCells) {
    }

    /** Use the actual mesh bounds, including floor depth and support height, in collision checks. */
    public static Item item(String id,String name,StageVizPlacement placement,StageVizCabinetLayout.Layout geometry) {
        var meshes=new ArrayList<double[][]>();var origin=new StageVizPlacement(id,0,0,0,0);
        for(var box:geometry.boxes())meshes.add(box.mesh().world(origin,geometry.widthMm(),geometry.heightMm()));
        for(var solid:geometry.solids())meshes.add(solid.mesh().world(origin,geometry.widthMm(),geometry.heightMm()));
        if(meshes.isEmpty())return new Item(id,name,placement,0,0,0,0,geometry.maskOnMissingRectsMm().size());
        double[] b=StageVizMath.bounds(meshes);double x=(b[0]+b[3])/2,z=b[5],a=Math.toRadians(placement.getYawDeg());
        var shifted=new StageVizPlacement(id,placement.getXMm()+Math.cos(a)*x+Math.sin(a)*z,
                placement.getYMm()+b[1],placement.getZMm()-Math.sin(a)*x+Math.cos(a)*z,placement.getYawDeg());
        shifted.setVisible(placement.isVisible());
        return new Item(id,name,shifted,b[3]-b[0],b[4]-b[1],b[5]-b[2],geometry.boxes().size(),geometry.maskOnMissingRectsMm().size());
    }

    private StageVizChecks() {
    }

    public static List<Warning> check(StageVizLayout layout, List<Item> items) {
        List<Warning> out = new ArrayList<>();
        List<Item> shown = new ArrayList<>();
        for (Item it : items) {
            if (it.cabinetCount() == 0) {
                out.add(new Warning(Level.WARNING, UiText.get("sceneMedia", "checks.noCabinets", it.name()), it.screenId()));
                continue;
            }
            if (!it.placement().isVisible()) {
                continue;
            }
            shown.add(it);
            if (layout.isMaskOverlay() && it.missingMaskCells() > 0) {
                out.add(new Warning(Level.WARNING, UiText.get("sceneMedia", "checks.missingCells", it.name(), it.missingMaskCells(), cells(it.missingMaskCells())),
                        it.screenId()));
            }
            if (it.placement().getYMm() < -1) {
                out.add(new Warning(Level.WARNING, UiText.get("sceneMedia", "checks.belowFloor", it.name(), Math.round(-it.placement().getYMm())), it.screenId()));
            }
            double halfW = layout.getFloorWidthMm() / 2;
            double halfD = layout.getFloorDepthMm() / 2;
            if (Math.abs(it.placement().getXMm()) > halfW || Math.abs(it.placement().getZMm()) > halfD) {
                out.add(new Warning(Level.INFO, UiText.get("sceneMedia", "checks.outsideFloor", it.name(),
                        Math.round(layout.getFloorWidthMm() / 1000), Math.round(layout.getFloorDepthMm() / 1000)),
                        it.screenId()));
            }
        }
        for (int i = 0; i < shown.size(); i++) {
            for (int j = i + 1; j < shown.size(); j++) {
                if (overlaps(shown.get(i), shown.get(j))) {
                    out.add(new Warning(Level.ERROR, UiText.get("sceneMedia", "checks.overlap", shown.get(i).name(), shown.get(j).name()), shown.get(i).screenId()));
                }
            }
        }
        return out;
    }

    /**
     * Пересечение двух экранов-коробок: ориентированные прямоугольники в плане (X–Z, ширина × глубина, глубина — назад
     * от лицевой плоскости) методом разделяющих осей плюс пересечение по высоте. Касание (общая грань) не считается.
     */
    static boolean overlaps(Item a, Item b) {
        double eps = 1.0;
        double a0 = a.placement().getYMm();
        double b0 = b.placement().getYMm();
        if (a0 + a.heightMm() <= b0 + eps || b0 + b.heightMm() <= a0 + eps) {
            return false;
        }
        double[][] pa = footprint(a);
        double[][] pb = footprint(b);
        for (double[][] poly : new double[][][]{pa, pb}) {
            for (int i = 0; i < 4; i++) {
                double[] p = poly[i];
                double[] q = poly[(i + 1) % 4];
                double nx = q[1] - p[1];
                double nz = p[0] - q[0];
                double[] ra = project(pa, nx, nz);
                double[] rb = project(pb, nx, nz);
                double len = Math.sqrt(nx * nx + nz * nz);
                if (ra[1] <= rb[0] + eps * len || rb[1] <= ra[0] + eps * len) {
                    return false;
                }
            }
        }
        return true;
    }

    private static double[][] footprint(Item it) {
        StageVizPlacement p = it.placement();
        double[][] c = StageVizMath.screenCorners(p, it.widthMm(), it.heightMm());
        double[] n = StageVizMath.screenNormal(p);
        double d = Math.max(1, it.depthMm());
        return new double[][]{
                {c[0][0], c[0][2]}, {c[1][0], c[1][2]},
                {c[1][0] - n[0] * d, c[1][2] - n[2] * d}, {c[0][0] - n[0] * d, c[0][2] - n[2] * d}};
    }

    private static double[] project(double[][] poly, double nx, double nz) {
        double min = Double.POSITIVE_INFINITY;
        double max = Double.NEGATIVE_INFINITY;
        for (double[] p : poly) {
            double v = p[0] * nx + p[1] * nz;
            min = Math.min(min, v);
            max = Math.max(max, v);
        }
        return new double[]{min, max};
    }

    private static String cells(int n) {
        if (UiText.en()) {
            return n == 1 ? UiText.get("sceneMedia", "checks.cell") : UiText.get("sceneMedia", "checks.cellsMany");
        }
        int m10 = n % 10;
        int m100 = n % 100;
        if (m10 == 1 && m100 != 11) {
            return UiText.get("sceneMedia", "checks.cell");
        }
        if (m10 >= 2 && m10 <= 4 && (m100 < 12 || m100 > 14)) {
            return UiText.get("sceneMedia", "checks.cellsFew");
        }
        return UiText.get("sceneMedia", "checks.cellsMany");
    }
}
