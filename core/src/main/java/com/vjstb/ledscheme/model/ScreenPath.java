package com.vjstb.ledscheme.model;

import java.util.List;

/** Requested plan trajectory and approved rigid-cabinet joints. Millimetres, X right, Z toward viewer.
 * Approval stores joint angles: changing a library limit never silently reshapes an existing screen. */
public record ScreenPath(Point start, List<Segment> segments, boolean angleStepEnabled,
        double angleStepDeg, boolean radiusStepEnabled, double radiusStepMm,
        double startYawDeg, List<Double> jointAnglesDeg) {
    /** Explicit editing lock; old projects and generated geometry default to free points. */
    public record Point(double x, double z,
            @com.fasterxml.jackson.annotation.JsonInclude(com.fasterxml.jackson.annotation.JsonInclude.Include.NON_DEFAULT) boolean pinned) {
        public Point(double x, double z) { this(x, z, false); }
        public Point {
            if (!Double.isFinite(x) || !Double.isFinite(z)) throw new IllegalArgumentException("Finite coordinates required");
        }
    }
    public enum Kind { LINE, ARC, BEZIER }
    public record Segment(Kind kind, Point control1, Point control2, Point end, List<Point> additionalControls) {
        public Segment(Kind kind, Point control1, Point control2, Point end) {
            this(kind, control1, control2, end, List.of());
        }
        public Segment {
            additionalControls = additionalControls == null ? List.of() : List.copyOf(additionalControls);
            if (kind == null || end == null || kind == Kind.ARC && control1 == null || kind == Kind.BEZIER && control1 == null)
                throw new IllegalArgumentException("Incomplete path segment");
            if (kind != Kind.BEZIER && !additionalControls.isEmpty())
                throw new IllegalArgumentException("Only Bezier segments have additional controls");
        }
        public List<Point> controls() {
            if (kind == Kind.LINE) return List.of();
            var points = new java.util.ArrayList<Point>();
            points.add(control1);
            if (kind == Kind.BEZIER && control2 != null) points.add(control2);
            points.addAll(additionalControls);
            return List.copyOf(points);
        }
        public static Segment bezier(List<Point> controls, Point end) {
            if (controls.isEmpty()) throw new IllegalArgumentException("Bezier needs at least three points");
            return new Segment(Kind.BEZIER, controls.getFirst(), controls.size()>1?controls.get(1):null,
                    end, controls.size()>2?controls.subList(2,controls.size()):List.of());
        }
        public static Segment line(Point end) { return new Segment(Kind.LINE, null, null, end); }
    }
    public ScreenPath {
        if (start == null || segments == null || segments.isEmpty()) throw new IllegalArgumentException("Empty path");
        segments = List.copyOf(segments);
        if (!Double.isFinite(angleStepDeg) || angleStepDeg <= 0 || angleStepDeg > 180
                || !Double.isFinite(radiusStepMm) || radiusStepMm <= 0 || !Double.isFinite(startYawDeg))
            throw new IllegalArgumentException("Invalid adjustment step");
        jointAnglesDeg = jointAnglesDeg == null ? List.of() : List.copyOf(jointAnglesDeg);
        for (double a : jointAnglesDeg) if (!Double.isFinite(a) || Math.abs(a) > 180)
            throw new IllegalArgumentException("Invalid joint angle");
    }
    public ScreenPath approved(double yaw, List<Double> joints) {
        return new ScreenPath(start, segments, angleStepEnabled, angleStepDeg, radiusStepEnabled, radiusStepMm, yaw, joints);
    }
}
