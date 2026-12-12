package com.vjstb.ledscheme.service;

import com.vjstb.ledscheme.model.ScreenPath;
import com.vjstb.ledscheme.model.ScreenPath.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

/** Reported regression: the rightmost rigid panel stopped before or overshot the editable endpoint. */
class ScreenEndpointFitTest {
    private static List<ScreenGeometry.Column> columns(int count){return Collections.nCopies(count,new ScreenGeometry.Column(500,30.0,30.0));}
    private static ScreenPath semicircle(double rightZ,boolean stepped){
        double r=500/(2*Math.sin(Math.toRadians(7.5)));
        return new ScreenPath(new Point(0,0,true),List.of(Segment.line(new Point(0,1000,true)),
                new Segment(Kind.ARC,new Point(r,1000+r),null,new Point(2*r,1000,true)),
                Segment.line(new Point(2*r,rightZ,true))),stepped,.5,false,150,0,List.of());
    }
    private static void rigidAndClosed(ScreenPath path,ScreenGeometry.Result fit,List<ScreenGeometry.Column> specs){
        assertTrue(fit.endpointsClosed(),"Residual: "+fit.endpointDeviationMm());
        var first=fit.columns().getFirst().at(-specs.getFirst().widthMm()/2);
        var last=fit.columns().getLast().at(specs.getLast().widthMm()/2);
        assertEquals(path.start().x(),first.x(),1e-8);assertEquals(path.start().z(),first.z(),1e-8);
        assertEquals(path.segments().getLast().end().x(),last.x(),.1);assertEquals(path.segments().getLast().end().z(),last.z(),.1);
        for(int i=0;i<specs.size();i++){
            var a=fit.columns().get(i).at(-specs.get(i).widthMm()/2);var b=fit.columns().get(i).at(specs.get(i).widthMm()/2);
            assertEquals(specs.get(i).widthMm(),Math.hypot(b.x()-a.x(),b.z()-a.z()),1e-7);
            if(i>0){var prev=fit.columns().get(i-1).at(specs.get(i-1).widthMm()/2);assertEquals(prev.x(),a.x(),1e-7);assertEquals(prev.z(),a.z(),1e-7);}
        }
    }
    @Test void semicircleWithOneMetreStraightTailsMeetsBothPinnedEndsOnTheAngleGrid(){
        var path=semicircle(0,true);var specs=columns(16);var fit=ScreenGeometry.fit(path,specs);rigidAndClosed(path,fit,specs);
        assertEquals(0,fit.joints().getFirst(),1e-8);assertEquals(0,fit.joints().getLast(),1e-8);
        for(double angle:fit.joints())assertEquals(Math.rint(angle/.5),angle/.5,1e-8);
        assertEquals(1000,fit.columns().get(1).at(250).z(),.1);
    }
    @Test void movingEndBeforeOrBeyondTheOldPhysicalEdgeKeepsBothEndsConnected(){
        for(double z:new double[]{-100,100}){
            var path=semicircle(z,false);var specs=columns(16);rigidAndClosed(path,ScreenGeometry.fit(path,specs),specs);
        }
    }
    @Test void impossibleStraightLengthsKeepCoordinatesAndReportConflictInsteadOfStretchingOrFolding(){
        for(double x:new double[]{300,2100}){
            var path=new ScreenPath(new Point(0,0),List.of(Segment.line(new Point(x,0,true))),true,.5,false,150,0,List.of());
            var fit=ScreenGeometry.fit(path,columns(4));assertFalse(fit.endpointsClosed());
            assertEquals(x,path.segments().getLast().end().x());assertEquals(List.of(0.0,0.0,0.0),fit.joints());
            assertEquals(Math.abs(2000-x),fit.endpointDeviationMm(),1e-7);
        }
    }
    @Test void reportedTwentyFourCabinetExampleClosesUsingPairedHalfDegreeSteps(){
        var path=new ScreenPath(new Point(0,0,true),List.of(Segment.line(new Point(0,1000,true)),
                new Segment(Kind.ARC,new Point(3000,4300,true),null,new Point(6000,1000,true)),
                Segment.line(new Point(6000,0,true))),true,.5,false,150,0,List.of());
        var specs=columns(24);var fit=ScreenGeometry.fit(path,specs);rigidAndClosed(path,fit,specs);
        for(double angle:fit.joints()){assertTrue(Math.abs(angle)<=30);assertEquals(Math.rint(angle/.5),angle/.5,1e-8);}
    }
}
