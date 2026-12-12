package com.vjstb.ledscheme.service;

import com.vjstb.ledscheme.model.ScreenPath;
import com.vjstb.ledscheme.model.ScreenPath.*;
import java.util.ArrayList;
import java.util.List;

/** Draft trajectory operations. Shared boundaries are stored once; only explicitly pinned points resist editing. */
public final class ScreenPathEdits {
    private ScreenPathEdits() { }
    public static ScreenPath withSegments(ScreenPath path,List<Segment> segments) {
        return new ScreenPath(path.start(),segments,path.angleStepEnabled(),path.angleStepDeg(),
                path.radiusStepEnabled(),path.radiusStepMm(),0,List.of());
    }
    public static List<Point> points(ScreenPath path,int index) {
        var points=new ArrayList<Point>();
        points.add(index==0?path.start():path.segments().get(index-1).end());
        points.addAll(path.segments().get(index).controls());points.add(path.segments().get(index).end());
        return List.copyOf(points);
    }
    private static Segment segment(Kind kind,List<Point> points) {
        return switch(kind) {
            case LINE -> Segment.line(points.getLast());
            case ARC -> new Segment(Kind.ARC,points.get(1),null,points.getLast());
            case BEZIER -> Segment.bezier(points.subList(1,points.size()-1),points.getLast());
        };
    }
    public static boolean anchored(ScreenPath path,int index,int point) {
        return points(path,index).get(point).pinned();
    }
    public static boolean outerEdge(ScreenPath path,int index,int point) {
        return index==0&&point==0 || index==path.segments().size()-1&&point==points(path,index).size()-1;
    }
    public static ScreenPath move(ScreenPath path,int index,int point,Point position) {
        if(anchored(path,index,point))return path;
        return replacePoint(path,index,point,new Point(position.x(),position.z()),false);
    }
    public static ScreenPath setPinned(ScreenPath path,int index,int point,boolean pinned) {
        Point old=points(path,index).get(point);
        if(old.pinned()==pinned)return path;
        return replacePoint(path,index,point,new Point(old.x(),old.z(),pinned),true);
    }
    private static ScreenPath replacePoint(ScreenPath path,int index,int point,Point position,boolean keepApproval) {
        var segments=new ArrayList<>(path.segments());
        Point start=path.start();
        if(index==0&&point==0)start=position;
        else if(point==0) {
            var previous=new ArrayList<>(points(path,index-1));previous.set(previous.size()-1,position);
            segments.set(index-1,segment(segments.get(index-1).kind(),previous));
        } else {
            var points=new ArrayList<>(points(path,index));points.set(point,position);
            segments.set(index,segment(segments.get(index).kind(),points));
        }
        return new ScreenPath(start,segments,path.angleStepEnabled(),path.angleStepDeg(),path.radiusStepEnabled(),
                path.radiusStepMm(),keepApproval?path.startYawDeg():0,keepApproval?path.jointAnglesDeg():List.of());
    }
    public static boolean hasPinnedControls(ScreenPath path,int index) {
        return path.segments().get(index).controls().stream().anyMatch(Point::pinned);
    }
    public static boolean canRemoveSegment(ScreenPath path,int index) {
        if(path.segments().size()==1)return false;
        int join=index==0?0:index-1;
        return !path.segments().get(join).end().pinned()&&!hasPinnedControls(path,join)&&!hasPinnedControls(path,join+1);
    }
    public static ScreenPath convert(ScreenPath path,int index,Kind kind) {
        if(path.segments().get(index).kind()==kind||hasPinnedControls(path,index))return path;
        var points=points(path,index);Point a=points.getFirst(),b=points.getLast();
        Point middle=new Point((a.x()+b.x())/2,(a.z()+b.z())/2);
        if(kind==Kind.ARC) {
            double dx=b.x()-a.x(),dz=b.z()-a.z();
            middle=new Point(middle.x()-dz/4,middle.z()+dx/4);
        }
        var segments=new ArrayList<>(path.segments());
        segments.set(index,segment(kind,kind==Kind.LINE?List.of(a,b):List.of(a,middle,b)));
        return withSegments(path,segments);
    }
    public static ScreenPath split(ScreenPath path,int index) {
        if(hasPinnedControls(path,index))return path;
        var old=path.segments().get(index);var points=points(path,index);
        var segments=new ArrayList<>(path.segments());segments.remove(index);
        if(old.kind()==Kind.BEZIER) {
            var halves=ScreenGeometry.splitBezier(points);
            segments.add(index,segment(Kind.BEZIER,halves.get(1)));segments.add(index,segment(Kind.BEZIER,halves.get(0)));
        } else if(old.kind()==Kind.LINE) {
            var a=points.getFirst();var b=points.getLast();
            segments.add(index,old);segments.add(index,Segment.line(new Point((a.x()+b.x())/2,(a.z()+b.z())/2)));
        } else {
            // Use equal arc-length samples, including a new shared seam, instead of creating an extra tail.
            // A small arc still needs four equal subdivisions for two valid three-point arcs.
            Point a=points.getFirst(),v=points.get(1),b=points.getLast();
            double bx=v.x()-a.x(),bz=v.z()-a.z(),cx=b.x()-a.x(),cz=b.z()-a.z(),d=2*(bx*cz-bz*cx);
            double ox=a.x()+((bx*bx+bz*bz)*cz-(cx*cx+cz*cz)*bz)/d;
            double oz=a.z()+(bx*(cx*cx+cz*cz)-cx*(bx*bx+bz*bz))/d;
            double start=Math.atan2(a.z()-oz,a.x()-ox),end=Math.atan2(b.z()-oz,b.x()-ox);
            double sweep=(end-start+2*Math.PI)%(2*Math.PI),via=(Math.atan2(v.z()-oz,v.x()-ox)-start+2*Math.PI)%(2*Math.PI);
            if(via>sweep+1e-10)sweep-=2*Math.PI;
            double r=Math.hypot(a.x()-ox,a.z()-oz);var arc=new ArrayList<Point>();
            for(int i=1;i<4;i++)arc.add(new Point(ox+r*Math.cos(start+sweep*i/4),oz+r*Math.sin(start+sweep*i/4)));
            segments.add(index,new Segment(Kind.ARC,arc.get(2),null,b));
            segments.add(index,new Segment(Kind.ARC,arc.get(0),null,arc.get(1)));
        }
        return withSegments(path,segments);
    }
    public static ScreenPath removeSegment(ScreenPath path,int index) {
        if(!canRemoveSegment(path,index))return path;
        var segments=new ArrayList<>(path.segments());
        // Delete an internal boundary, retaining both outer edges and an explicit straight replacement.
        int join=index==0?0:index-1;
        Point end=segments.get(join+1).end();segments.remove(join+1);segments.set(join,Segment.line(end));
        return withSegments(path,segments);
    }
    /** Degree elevation adds a control point without changing the Bezier curve. */
    public static ScreenPath addPoint(ScreenPath path,int index) {
        if(path.segments().get(index).kind()!=Kind.BEZIER||hasPinnedControls(path,index))return path;
        var points=points(path,index);int degree=points.size()-1;
        var elevated=new ArrayList<Point>();elevated.add(points.getFirst());
        for(int i=1;i<=degree;i++) {
            double t=(double)i/(degree+1);var a=points.get(i-1);var b=points.get(i);
            elevated.add(new Point(t*a.x()+(1-t)*b.x(),t*a.z()+(1-t)*b.z()));
        }
        elevated.add(points.getLast());var segments=new ArrayList<>(path.segments());
        segments.set(index,segment(Kind.BEZIER,elevated));return withSegments(path,segments);
    }
    public static ScreenPath removePoint(ScreenPath path,int index,int point) {
        var points=new ArrayList<>(points(path,index));
        if(path.segments().get(index).kind()!=Kind.BEZIER||points.size()<=3||point<=0||point>=points.size()-1||points.get(point).pinned())return path;
        points.remove(point);var segments=new ArrayList<>(path.segments());segments.set(index,segment(Kind.BEZIER,points));
        return withSegments(path,segments);
    }
}
