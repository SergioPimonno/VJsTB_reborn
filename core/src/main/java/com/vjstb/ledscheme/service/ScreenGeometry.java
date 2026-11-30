package com.vjstb.ledscheme.service;

import com.vjstb.ledscheme.model.ScreenPath;
import com.vjstb.ledscheme.model.ScreenPath.Point;
import java.util.ArrayList;
import java.util.List;

/** Pure rigid-panel geometry. No renderer, workspace, structure calculator or UI dependency. */
public final class ScreenGeometry {
    private ScreenGeometry() { }
    public record Column(double widthMm, Double concaveDeg, Double convexDeg) {
        public Column {
            if (!Double.isFinite(widthMm) || widthMm <= 0) throw new IllegalArgumentException("Invalid cabinet width");
            checkLimit(concaveDeg); checkLimit(convexDeg);
        }
        private static void checkLimit(Double v) {
            if (v != null && (!Double.isFinite(v) || v < 0 || v > 180))
                throw new IllegalArgumentException("Invalid cabinet bend limit");
        }
    }
    public record Pose(double x, double z, double yawDeg) {
        public Point at(double localX) {
            double a = Math.toRadians(yawDeg);
            return new Point(x + Math.cos(a) * localX, z - Math.sin(a) * localX);
        }
    }
    public static final double ENDPOINT_TOLERANCE_MM = .1;
    public record Result(List<Pose> columns, List<Double> joints, double maxDeviationMm,
                         boolean unknownLimits, boolean limited, boolean targetTooShort, double endpointDeviationMm) {
        public boolean endpointsClosed() { return endpointDeviationMm <= ENDPOINT_TOLERANCE_MM; }
    }
    /** Historical chord-based circular geometry, shared without depending on the structure calculator. */
    public static List<Pose> circular(com.vjstb.ledscheme.model.ScreenCurveType type, double radius, double width, int count) {
        List<Pose> poses = new ArrayList<>();
        double theta = type.isCurved() ? 2*Math.asin(Math.min(1,width/(2*radius))) : 0;
        double apothem = Math.sqrt(Math.max(0,radius*radius-width*width/4));
        for(int i=0;i<count;i++) {
            double gamma=(i+.5-count/2.0)*theta;
            poses.add(switch(type) {
                case CONCAVE -> new Pose(count*width/2+apothem*Math.sin(gamma),radius-apothem*Math.cos(gamma),-Math.toDegrees(gamma));
                case CONVEX -> new Pose(count*width/2+apothem*Math.sin(gamma),-radius+apothem*Math.cos(gamma),Math.toDegrees(gamma));
                default -> new Pose((i+.5)*width,0,0);
            });
        }
        return List.copyOf(poses);
    }
    public static Double stricter(Double a, Double b) {
        if (a == null) return b;
        if (b == null) return a;
        return Math.min(a, b);
    }
    /** Quantize first, then choose the largest permitted grid angle; never clamp off the grid. */
    public static double constrainedAngle(double requested, double previousWidth, double width,
            Double limit, ScreenPath path) {
        double sign = Math.signum(requested), a = Math.abs(requested);
        if (path.angleStepEnabled()) {
            a = Math.rint(a / path.angleStepDeg()) * path.angleStepDeg();
            if (limit != null) a = Math.min(a, Math.floor((limit + 1e-10) / path.angleStepDeg()) * path.angleStepDeg());
        } else {
            if (path.radiusStepEnabled() && a > 1e-9) {
                double chord = (previousWidth + width) / 2;
                double r = chord / (2 * Math.sin(Math.toRadians(a) / 2));
                r = Math.max(chord / 2, Math.rint(r / path.radiusStepMm()) * path.radiusStepMm());
                a = Math.toDegrees(2 * Math.asin(Math.min(1, chord / (2 * r))));
                if (limit != null && a > limit && limit > 0) {
                    r = Math.ceil(chord / (2 * Math.sin(Math.toRadians(limit) / 2)) / path.radiusStepMm()) * path.radiusStepMm();
                    a = Math.toDegrees(2 * Math.asin(Math.min(1, chord / (2 * r))));
                }
            }
            if (limit != null) a = Math.min(a, limit);
        }
        return sign * Math.min(180, a);
    }
    /** Fit each rigid chord toward the requested path. Constraints apply to the actual adjacent columns. */
    public static Result fit(ScreenPath path, List<Column> specs) {
        List<Point> target = sample(path);
        List<Pose> poses = new ArrayList<>();
        List<Double> joints = new ArrayList<>();
        Point edge = path.start();
        double cursor = 0, yaw = 0, maxError = 0;
        boolean unknown = false, limited = false;
        double totalLength = length(target);
        for (int i = 0; i < specs.size(); i++) {
            Column col = specs.get(i);
            Point goal = along(target, cursor + col.widthMm());
            double requestedYaw = -Math.toDegrees(Math.atan2(goal.z() - edge.z(), goal.x() - edge.x()));
            if (i == 0) yaw = requestedYaw;
            else {
                Column previous = specs.get(i - 1);
                double requested = normalize(requestedYaw - yaw);
                Double left = requested < 0 ? previous.concaveDeg() : previous.convexDeg();
                Double right = requested < 0 ? col.concaveDeg() : col.convexDeg();
                if (Math.abs(requested) > 1e-8 && (left == null || right == null)) unknown = true;
                double actual = constrainedAngle(requested, previous.widthMm(), col.widthMm(), stricter(left, right), path);
                limited |= Math.abs(actual - requested) > 1e-7;
                joints.add(actual);
                yaw += actual;
            }
            Pose fromEdge = new Pose(edge.x(), edge.z(), yaw);
            Point center = fromEdge.at(col.widthMm() / 2);
            poses.add(new Pose(center.x(), center.z(), yaw));
            edge = fromEdge.at(col.widthMm());
            maxError = Math.max(maxError, distanceToPolyline(edge, target));
            cursor += col.widthMm();
        }
        poses=ScreenEndpointFit.close(path,specs,poses,joints);
        maxError=0;
        for(int i=0;i<poses.size();i++)maxError=Math.max(maxError,distanceToPolyline(poses.get(i).at(specs.get(i).widthMm()/2),target));
        double endpointError=poses.isEmpty()?Double.POSITIVE_INFINITY:distance(poses.getLast().at(specs.getLast().widthMm()/2),path.segments().getLast().end());
        return new Result(List.copyOf(poses), List.copyOf(joints), maxError, unknown, limited,
                cursor > totalLength + Math.max(1, cursor * .001),endpointError);
    }
    /** Reconstruct approved joints without refitting or changing the cabinet widths. */
    public static List<Pose> approved(ScreenPath path, List<Column> specs) {
        if (path.jointAnglesDeg().size() != Math.max(0, specs.size() - 1))
            throw new IllegalArgumentException("Cabinet count changed: approve the path again");
        List<Pose> result = new ArrayList<>();
        Point edge = path.start();
        double yaw = path.startYawDeg();
        for (int i = 0; i < specs.size(); i++) {
            if (i > 0) yaw += path.jointAnglesDeg().get(i - 1);
            Pose p = new Pose(edge.x(), edge.z(), yaw);
            Point center = p.at(specs.get(i).widthMm() / 2);
            result.add(new Pose(center.x(), center.z(), yaw));
            edge = p.at(specs.get(i).widthMm());
        }
        return List.copyOf(result);
    }
    public static List<Point> sample(ScreenPath path) {
        List<Point> out = new ArrayList<>(); out.add(path.start());
        Point start = path.start();
        for (var segment : path.segments()) {
            if (segment.kind() == ScreenPath.Kind.LINE) out.add(segment.end());
            else if(segment.kind()==ScreenPath.Kind.ARC) sampleArc(start,segment.control1(),segment.end(),out);
            else {
                List<Point> polygon=new ArrayList<>();polygon.add(start);polygon.addAll(segment.controls());polygon.add(segment.end());
                flatten(polygon,out,0);
            }
            start = segment.end();
        }
        return List.copyOf(out);
    }
    /** Circular arc through start, control1 (a point on the arc), and end. */
    private static void sampleArc(Point a,Point via,Point end,List<Point> out) {
        double bx=via.x()-a.x(),bz=via.z()-a.z(),cx=end.x()-a.x(),cz=end.z()-a.z();
        double d=2*(bx*cz-bz*cx);
        if(Math.abs(d)<1e-8)throw new IllegalArgumentException("Arc points must not be collinear");
        double b2=bx*bx+bz*bz,c2=cx*cx+cz*cz;
        double ox=a.x()+(b2*cz-c2*bz)/d,oz=a.z()+(bx*c2-cx*b2)/d;
        double radius=Math.hypot(a.x()-ox,a.z()-oz);
        double from=Math.atan2(a.z()-oz,a.x()-ox),middle=Math.atan2(via.z()-oz,via.x()-ox),to=Math.atan2(end.z()-oz,end.x()-ox);
        double ccw=positiveRadians(to-from),through=positiveRadians(middle-from);
        double sweep=through<=ccw+1e-10?ccw:ccw-2*Math.PI;
        double increment=2*Math.acos(Math.max(-1,1-.25/radius));
        int count=Math.max(2,Math.min(65536,(int)Math.ceil(Math.abs(sweep)/Math.max(1e-6,increment))));
        for(int i=1;i<count;i++){double angle=from+sweep*i/count;out.add(new Point(ox+radius*Math.cos(angle),oz+radius*Math.sin(angle)));}
        out.add(end);
    }
    private static double positiveRadians(double a){return (a%(2*Math.PI)+2*Math.PI)%(2*Math.PI);}
    private static void flatten(List<Point> polygon, List<Point> out, int depth) {
        Point a=polygon.getFirst(),b=polygon.getLast();
        double error=0;
        for(Point p:polygon)error=Math.max(error,distanceToSegment(p,a,b));
        if(depth>=16 || error<=.25){out.add(b);return;}
        var halves=splitBezier(polygon);
        flatten(halves.get(0),out,depth+1);flatten(halves.get(1),out,depth+1);
    }
    /** De Casteljau split: both resulting curves describe exactly the same trajectory. */
    public static List<List<Point>> splitBezier(List<Point> polygon) {
        List<Point> row=new ArrayList<>(polygon),left=new ArrayList<>(),right=new ArrayList<>();
        while(!row.isEmpty()) {
            left.add(row.getFirst());right.addFirst(row.getLast());
            List<Point> next=new ArrayList<>();for(int i=1;i<row.size();i++)next.add(mid(row.get(i-1),row.get(i)));
            row=next;
        }
        return List.of(List.copyOf(left),List.copyOf(right));
    }
    private static Point mid(Point a, Point b) { return new Point((a.x()+b.x())/2, (a.z()+b.z())/2); }
    private static double distance(Point a, Point b) { return Math.hypot(a.x()-b.x(),a.z()-b.z()); }
    private static double length(List<Point> p) {
        double s=0; for(int i=1;i<p.size();i++) s+=distance(p.get(i-1),p.get(i)); return s;
    }
    private static Point along(List<Point> p, double distance) {
        for(int i=1;i<p.size();i++) {
            Point a=p.get(i-1),b=p.get(i); double len=distance(a,b);
            if(len>0 && distance<=len) return new Point(a.x()+(b.x()-a.x())*distance/len,a.z()+(b.z()-a.z())*distance/len);
            distance-=len;
        }
        // Extend the last non-degenerate tangent; a short target must not fold remaining cabinets backwards.
        Point end=p.getLast();
        for(int i=p.size()-2;i>=0;i--) {
            Point a=p.get(i); double len=distance(a,end);
            if(len>0) return new Point(end.x()+(end.x()-a.x())*distance/len,end.z()+(end.z()-a.z())*distance/len);
        }
        return new Point(end.x()+distance,end.z());
    }
    private static double distanceToPolyline(Point q,List<Point> p) {
        double d=Double.POSITIVE_INFINITY;for(int i=1;i<p.size();i++)d=Math.min(d,distanceToSegment(q,p.get(i-1),p.get(i)));return d;
    }
    private static double distanceToSegment(Point q,Point a,Point b) {
        double dx=b.x()-a.x(),dz=b.z()-a.z(),den=dx*dx+dz*dz;
        double t=den==0?0:Math.max(0,Math.min(1,((q.x()-a.x())*dx+(q.z()-a.z())*dz)/den));
        return Math.hypot(q.x()-a.x()-t*dx,q.z()-a.z()-t*dz);
    }
    public static double normalize(double a) { return ((a+180)%360+360)%360-180; }
}
