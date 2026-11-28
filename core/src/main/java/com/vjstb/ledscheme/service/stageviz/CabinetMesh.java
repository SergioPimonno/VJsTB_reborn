package com.vjstb.ledscheme.service.stageviz;

import com.vjstb.ledscheme.model.CabinetShape;
import com.vjstb.ledscheme.model.StageVizPlacement;

/** Convex cabinet silhouette and its extrusion. UV coordinates follow the unfolded cabinet,
 * while vertices may be turned along the screen's existing curve. No GL state or user data. */
public record CabinetMesh(double[][] uv, double[][] vertices) {
    public static double[][] outline(CabinetShape shape, double rotationDeg) {
        if (shape == CabinetShape.TRIANGLE) {
            return switch (Math.floorMod(Math.round(rotationDeg / 90.0), 4)) {
                case 1 -> new double[][]{{0, 1}, {1, 0}, {0, 0}};
                case 2 -> new double[][]{{0, 0}, {1, 0}, {1, 1}};
                case 3 -> new double[][]{{1, 0}, {0, 1}, {1, 1}};
                default -> new double[][]{{0, 0}, {1, 1}, {0, 1}};
            };
        }
        if (shape == CabinetShape.ROUND) {
            double[][] points = new double[64][2];
            for (int i = 0; i < points.length; i++) {
                double a = i * Math.PI * 2 / points.length;
                points[i] = new double[]{0.5 + 0.5 * Math.cos(a), 0.5 + 0.5 * Math.sin(a)};
            }
            return points;
        }
        // CORNER has no cutout dimensions in the model; as in 2D it remains rectangular.
        return new double[][]{{0, 1}, {1, 1}, {1, 0}, {0, 0}};
    }

    public static CabinetMesh of(CabinetShape shape, double rotationDeg, double x, double y,
            double w, double h, double depth, double centerX, double centerZ, double yawDeg) {
        double[][] uv = outline(shape, rotationDeg);
        double[][] points = new double[uv.length * 2][3];
        double a = Math.toRadians(yawDeg), cos = Math.cos(a), sin = Math.sin(a);
        for (int i = 0; i < uv.length; i++) {
            double dx = (uv[i][0] - 0.5) * w;
            points[i] = new double[]{centerX + cos * dx, y + uv[i][1] * h, centerZ - sin * dx};
            points[i + uv.length] = new double[]{points[i][0] - sin * depth, points[i][1], points[i][2] - cos * depth};
        }
        return new CabinetMesh(uv, points);
    }

    /** Convert top-down local coordinates to the scene's Y-up coordinates and apply screen placement. */
    public double[][] world(StageVizPlacement p, double width, double height) {
        double a = Math.toRadians(p.getYawDeg()), cos = Math.cos(a), sin = Math.sin(a);
        double[][] result = new double[vertices.length][3];
        for (int i = 0; i < vertices.length; i++) {
            double x = vertices[i][0] - width / 2, z = vertices[i][2];
            result[i] = new double[]{p.getXMm() + cos * x + sin * z,
                    p.getYMm() + height - vertices[i][1], p.getZMm() - sin * x + cos * z};
        }
        return result;
    }
}
