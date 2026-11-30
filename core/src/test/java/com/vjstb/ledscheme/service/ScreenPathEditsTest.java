package com.vjstb.ledscheme.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.vjstb.ledscheme.model.ScreenPath;
import com.vjstb.ledscheme.model.ScreenPath.*;
import java.util.List;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

/** Regression: arbitrary outer locks prevented a semicircle with one-metre straight ends. */
class ScreenPathEditsTest {
    private ScreenPath path(Segment segment){return new ScreenPath(new Point(0,0),List.of(segment),true,.5,false,150,0,List.of());}
    private ScreenPath curve(){return path(Segment.bezier(List.of(new Point(1000,900)),new Point(3000,0)));}
    @Test void outerEdgesAreEditableAndSplittingRetainsTheFullExtent(){
        var p=path(Segment.line(new Point(3000,0)));
        assertEquals(2,ScreenPathEdits.points(p,0).size());
        var left=ScreenPathEdits.move(p,0,0,new Point(50,70));
        assertEquals(new Point(50,70),left.start());assertEquals(p.segments(),left.segments());
        var right=ScreenPathEdits.move(p,0,1,new Point(3050,70));
        assertEquals(p.start(),right.start());assertEquals(new Point(3050,70),right.segments().getLast().end());
        var split=ScreenPathEdits.split(p,0);
        assertEquals(new Point(1500,0),split.segments().getFirst().end());
        assertEquals(p.start(),split.start());assertEquals(p.segments().getLast().end(),split.segments().getLast().end());
        var moved=ScreenPathEdits.move(split,1,0,new Point(1700,200));
        assertEquals(new Point(1700,200),ScreenPathEdits.points(moved,0).getLast());
        assertEquals(ScreenPathEdits.points(moved,0).getLast(),ScreenPathEdits.points(moved,1).getFirst());
        assertEquals(p,ScreenPathEdits.removeSegment(split,1));
    }
    @Test void semicircleKeepsItsArcWhenTheRightStraightEndIsSetToOneMetre(){
        var arc=new Segment(Kind.ARC,new Point(2000,3000),null,new Point(4000,1000));
        var p=new ScreenPath(new Point(0,0),List.of(Segment.line(new Point(0,1000)),arc,Segment.line(new Point(7000,500))),false,.5,false,150,0,List.of());
        var moved=ScreenPathEdits.move(p,2,1,new Point(4000,0));
        assertEquals(arc,moved.segments().get(1));
        assertEquals(p.segments().getFirst(),moved.segments().getFirst());
        assertEquals(1000,Math.hypot(moved.start().x(),moved.segments().getFirst().end().z()-moved.start().z()));
        var last=ScreenPathEdits.points(moved,2);
        assertEquals(1000,Math.hypot(last.getLast().x()-last.getFirst().x(),last.getLast().z()-last.getFirst().z()));
        // The requested circular span stays an exact semicircle after changing only the straight tail.
        var circle=new ScreenPath(new Point(0,1000),List.of(arc),false,.5,false,150,0,List.of());
        for(Point v:ScreenGeometry.sample(circle))assertEquals(2000,Math.hypot(v.x()-2000,v.z()-1000),.001);
    }
    @Test void explicitPinsProtectOuterPointsAndSharedSeamsUntilUnlocked() throws Exception {
        var p=ScreenPathEdits.split(path(Segment.line(new Point(3000,0))),0).approved(0,List.of(0.0));
        var pinned=ScreenPathEdits.setPinned(ScreenPathEdits.setPinned(ScreenPathEdits.setPinned(p,0,0,true),0,1,true),1,1,true);
        assertEquals(p.jointAnglesDeg(),pinned.jointAnglesDeg());
        assertEquals(pinned,ScreenPathEdits.move(pinned,0,0,new Point(-100,0)));
        assertEquals(pinned,ScreenPathEdits.move(pinned,0,1,new Point(1600,100)));
        assertEquals(pinned,ScreenPathEdits.move(pinned,1,0,new Point(1600,100)));
        assertEquals(pinned,ScreenPathEdits.move(pinned,1,1,new Point(3100,0)));
        assertTrue(ScreenPathEdits.anchored(pinned,1,0));
        var mapper=new ObjectMapper();
        assertEquals(pinned,mapper.readValue(mapper.writeValueAsString(pinned),ScreenPath.class));
        assertFalse(mapper.readValue("{\"x\":0,\"z\":0}",Point.class).pinned());
        var free=ScreenPathEdits.setPinned(pinned,1,0,false);
        var moved=ScreenPathEdits.move(free,0,1,new Point(1600,100));
        assertEquals(new Point(1600,100),ScreenPathEdits.points(moved,1).getFirst());
        assertTrue(moved.start().pinned());assertTrue(moved.segments().getLast().end().pinned());
    }
    @Test void topologyChangesNeverSilentlyDeleteOrMovePinnedControls(){
        var p=ScreenPathEdits.addPoint(curve(),0);
        var pinned=ScreenPathEdits.setPinned(p,0,1,true);
        assertEquals(pinned,ScreenPathEdits.convert(pinned,0,Kind.LINE));
        assertEquals(pinned,ScreenPathEdits.addPoint(pinned,0));
        assertEquals(pinned,ScreenPathEdits.removePoint(pinned,0,1));
        assertEquals(pinned,ScreenPathEdits.split(pinned,0));
        var split=ScreenPathEdits.split(p,0);
        var seam=ScreenPathEdits.setPinned(split,1,0,true);
        assertFalse(ScreenPathEdits.canRemoveSegment(seam,1));
        assertEquals(seam,ScreenPathEdits.removeSegment(seam,1));
        var edges=ScreenPathEdits.setPinned(ScreenPathEdits.setPinned(p,0,0,true),0,3,true);
        var subdivided=ScreenPathEdits.split(edges,0);
        assertEquals(edges.start(),subdivided.start());
        assertEquals(edges.segments().getLast().end(),subdivided.segments().getLast().end());
    }
    @Test void addingBezierPointPreservesCurveAndRemovalStopsAtThreePoints(){
        var p=curve();var elevated=ScreenPathEdits.addPoint(p,0);
        assertEquals(4,ScreenPathEdits.points(elevated,0).size());
        for(double t:new double[]{0,.1,.25,.5,.8,1}){
            Point before=evaluate(ScreenPathEdits.points(p,0),t),after=evaluate(ScreenPathEdits.points(elevated,0),t);
            assertEquals(before.x(),after.x(),1e-8);assertEquals(before.z(),after.z(),1e-8);
        }
        var removed=ScreenPathEdits.removePoint(elevated,0,1);
        assertEquals(3,ScreenPathEdits.points(removed,0).size());assertEquals(removed,ScreenPathEdits.removePoint(removed,0,1));
    }
    @Test void splittingBezierPreservesBothHalvesAndAllControlPoints(){
        var p=ScreenPathEdits.addPoint(ScreenPathEdits.addPoint(curve(),0),0);
        var split=ScreenPathEdits.split(p,0);
        for(double t:new double[]{0,.15,.5,.8,1}){
            Point expected=evaluate(ScreenPathEdits.points(p,0),t);
            Point actual=evaluate(ScreenPathEdits.points(split,t<=.5?0:1),t<=.5?t*2:(t-.5)*2);
            assertEquals(expected.x(),actual.x(),1e-8);assertEquals(expected.z(),actual.z(),1e-8);
        }
    }
    @Test void legacyCubicAndVariableDegreePathsRoundTripWithoutChangingApprovedJoints() throws Exception {
        var mapper=new ObjectMapper();
        Segment old=mapper.readValue("{\"kind\":\"BEZIER\",\"control1\":{\"x\":500,\"z\":100},\"control2\":{\"x\":1000,\"z\":-100},\"end\":{\"x\":3000,\"z\":0}}",Segment.class);
        assertEquals(2,old.controls().size());
        var p=ScreenPathEdits.addPoint(path(old),0).approved(2,List.of(.5,1.0));
        assertEquals(p,mapper.readValue(mapper.writeValueAsString(p),ScreenPath.class));
        var specs=java.util.Collections.nCopies(6,new ScreenGeometry.Column(500,3.0,3.0));
        var fit=ScreenGeometry.fit(p,specs);assertEquals(6,fit.columns().size());
        for(double joint:fit.joints()){assertTrue(Math.abs(joint)<=3);assertEquals(Math.rint(joint/.5),joint/.5,1e-9);}
    }
    @Test void splittingArcKeepsTheOriginalCircleAndBothOuterEdges(){
        var p=path(new Segment(Kind.ARC,new Point(1000,1000),null,new Point(2000,0)));
        var split=ScreenPathEdits.split(p,0);
        for(Point point:ScreenGeometry.sample(split))assertEquals(1000,Math.hypot(point.x()-1000,point.z()),.001);
        assertEquals(p.start(),split.start());assertEquals(p.segments().getLast().end(),split.segments().getLast().end());
    }
    private static Point evaluate(List<Point> points,double t){
        var row=new java.util.ArrayList<>(points);
        while(row.size()>1){var next=new java.util.ArrayList<Point>();for(int i=1;i<row.size();i++){
            var a=row.get(i-1);var b=row.get(i);next.add(new Point((1-t)*a.x()+t*b.x(),(1-t)*a.z()+t*b.z()));}row=next;}
        return row.getFirst();
    }
}
