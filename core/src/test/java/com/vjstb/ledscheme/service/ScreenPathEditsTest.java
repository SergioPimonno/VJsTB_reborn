package com.vjstb.ledscheme.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.vjstb.ledscheme.model.ScreenPath;
import com.vjstb.ledscheme.model.ScreenPath.*;
import java.util.List;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

/** Prevents detached outer handles, fictitious line controls and destructive Bezier insertion. */
class ScreenPathEditsTest {
    private ScreenPath path(Segment segment){return new ScreenPath(new Point(0,0),List.of(segment),true,.5,false,150,0,List.of());}
    private ScreenPath curve(){return path(Segment.bezier(List.of(new Point(1000,900)),new Point(3000,0)));}
    @Test void outerAnchorsCannotBeMovedAndSplittingRetainsTheFullExtent(){
        var p=path(Segment.line(new Point(3000,0)));
        assertEquals(2,ScreenPathEdits.points(p,0).size());
        assertEquals(p,ScreenPathEdits.move(p,0,0,new Point(50,70)));
        assertEquals(p,ScreenPathEdits.move(p,0,1,new Point(50,70)));
        var split=ScreenPathEdits.split(p,0);
        assertEquals(new Point(1500,0),split.segments().getFirst().end());
        assertEquals(p.start(),split.start());assertEquals(p.segments().getLast().end(),split.segments().getLast().end());
        var moved=ScreenPathEdits.move(split,1,0,new Point(1700,200));
        assertEquals(new Point(1700,200),ScreenPathEdits.points(moved,0).getLast());
        assertEquals(ScreenPathEdits.points(moved,0).getLast(),ScreenPathEdits.points(moved,1).getFirst());
        assertEquals(p,ScreenPathEdits.removeSegment(split,1));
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
