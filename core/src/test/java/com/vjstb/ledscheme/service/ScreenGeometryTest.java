package com.vjstb.ledscheme.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.vjstb.ledscheme.model.*;
import com.vjstb.ledscheme.store.WorkspaceStore;
import java.nio.file.Path;
import java.util.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import static org.junit.jupiter.api.Assertions.*;

class ScreenGeometryTest {
    @TempDir Path dir;
    private ScreenPath path(boolean angle,boolean radius) {
        return new ScreenPath(new ScreenPath.Point(0,0),List.of(new ScreenPath.Segment(ScreenPath.Kind.BEZIER,
            new ScreenPath.Point(1000,1200),new ScreenPath.Point(2000,-1200),new ScreenPath.Point(3500,0))),
            angle,.5,radius,150,0,List.of());
    }
    @Test void manufacturerLimitsAreOptionalButZeroMeansRigidAndCopyAndJsonPreserveThem() throws Exception {
        CabinetType type=new CabinetType();
        assertNull(type.getMaxConcaveAngleDeg());
        type.setMaxConcaveAngleDeg(0.0);type.setMaxConvexAngleDeg(7.5);
        var copy=type.copy();
        assertEquals(0.0,copy.getMaxConcaveAngleDeg());assertEquals(7.5,copy.getMaxConvexAngleDeg());
        var mapper=new ObjectMapper();
        var restored=mapper.readValue(mapper.writeValueAsString(copy),CabinetType.class);
        assertEquals(0.0,restored.getMaxConcaveAngleDeg());assertEquals(7.5,restored.getMaxConvexAngleDeg());
        assertNull(mapper.readValue("{}",CabinetType.class).getMaxConvexAngleDeg());
        assertThrows(IllegalArgumentException.class,()->type.setMaxConcaveAngleDeg(-.1));
        assertThrows(IllegalArgumentException.class,()->type.setMaxConvexAngleDeg(Double.NaN));
        assertThrows(IllegalArgumentException.class,()->type.setMaxConvexAngleDeg(181.0));
    }
    @Test void bothStepsUseAngleGridAndStricterLimitWithoutCreatingOffGridAngle() {
        assertEquals(2.0,ScreenGeometry.constrainedAngle(8,500,500,2.3,path(true,true)),1e-9);
        assertEquals(0.0,ScreenGeometry.constrainedAngle(-8,500,500,0.0,path(true,true)),1e-9);
        assertEquals(2.0,ScreenGeometry.stricter(null,2.0));assertEquals(0.0,ScreenGeometry.stricter(5.0,0.0));
        assertEquals(ScreenGeometry.constrainedAngle(8,500,500,8.0,path(true,false)),
            ScreenGeometry.constrainedAngle(8,500,500,8.0,path(true,true)),1e-12);
    }
    @Test void fittingNeverStretchesMixedCabinetsAndEverySeamCloses() {
        List<ScreenGeometry.Column> specs=List.of(
            new ScreenGeometry.Column(500,3.0,4.0),new ScreenGeometry.Column(750,2.0,3.0),
            new ScreenGeometry.Column(500,0.0,1.0),new ScreenGeometry.Column(1000,7.0,7.0));
        var result=ScreenGeometry.fit(path(true,true),specs);
        for(int i=0;i<specs.size();i++){
            var a=result.columns().get(i).at(-specs.get(i).widthMm()/2);
            var b=result.columns().get(i).at(specs.get(i).widthMm()/2);
            assertEquals(specs.get(i).widthMm(),Math.hypot(b.x()-a.x(),b.z()-a.z()),1e-8);
            if(i>0){
                var previous=result.columns().get(i-1).at(specs.get(i-1).widthMm()/2);
                assertEquals(previous.x(),a.x(),1e-8);assertEquals(previous.z(),a.z(),1e-8);
                double joint=result.joints().get(i-1);
                Double limit=ScreenGeometry.stricter(joint<0?specs.get(i-1).concaveDeg():specs.get(i-1).convexDeg(),
                    joint<0?specs.get(i).concaveDeg():specs.get(i).convexDeg());
                assertTrue(Math.abs(joint)<=limit+1e-8);assertEquals(Math.rint(joint/.5),joint/.5,1e-8);
            }
        }
        var approved=path(true,true).approved(result.columns().getFirst().yawDeg(),result.joints());
        assertEquals(result.columns(),ScreenGeometry.approved(approved,specs));
        assertTrue(result.limited());
    }
    @Test void shortPathContinuesForwardInsteadOfFoldingBack() {
        var line=new ScreenPath(new ScreenPath.Point(0,0),List.of(ScreenPath.Segment.line(new ScreenPath.Point(300,0))),
            false,.5,false,150,0,List.of());
        var result=ScreenGeometry.fit(line,Collections.nCopies(4,new ScreenGeometry.Column(500,null,null)));
        assertTrue(result.targetTooShort());
        assertEquals(1750,result.columns().getLast().x(),1e-8);
        assertEquals(List.of(0.0,0.0,0.0),result.joints());
    }
    private AppModel model(){
        var m=new AppModel(new WorkspaceStore(dir.resolve("workspace.json").toFile()));
        CabinetType t=new CabinetType();t.setName("Test");t.setWidthMm(500);t.setHeightMm(500);
        t.setResolutionWidth(128);t.setResolutionHeight(128);t.setMaxConcaveAngleDeg(5.0);t.setMaxConvexAngleDeg(5.0);
        m.addCabinetType(t);m.selectProject(m.addProject("P"));m.selectScene(m.addScene("S"));return m;
    }
    private Screen add(AppModel m,String name){
        return m.addScreen(name,m.getWorkspace().getCabinetTypes().getLast().getId(),2,7,0,0,ScreenMountType.RIGGED);
    }
    @Test void pathApprovalRoundTripsAndUndoRestoresGeometryWithoutLosingHiddenCabinets() throws Exception {
        AppModel m=model();Screen s=add(m,"A");m.selectScreen(s);
        s.getCabinets().getFirst().setHidden(true);
        var draft = ScreenPathEdits.split(path(true,true), 0);
        draft = ScreenPathEdits.setPinned(draft, 0, 0, true);
        draft = ScreenPathEdits.setPinned(draft, 0, ScreenPathEdits.points(draft, 0).size() - 1, true);
        m.approveScreenPath(s,draft);
        assertNotNull(s.getScreenPath());assertTrue(s.getCabinets().getFirst().isHidden());
        var mapper=new ObjectMapper();
        Screen roundtrip=mapper.readValue(mapper.writeValueAsString(s),Screen.class);
        assertEquals(s.getScreenPath(),roundtrip.getScreenPath());
        assertEquals(s.getScreenPath(),s.copy().getScreenPath());
        var store = new WorkspaceStore(dir.resolve("saved-project.json").toFile());
        store.save(m.getWorkspace());
        var reopened = store.load().getProjects().getFirst().getScenes().getFirst().getScreens().getFirst();
        assertEquals(s.getScreenPath(), reopened.getScreenPath());
        assertTrue(reopened.getScreenPath().start().pinned());
        assertTrue(reopened.getScreenPath().segments().getFirst().end().pinned());
        var layout=m.addStageVizLayout("New");
        assertEquals(PrerigLayouts.placement(s,m.typeOf(s),m.getWorkspace()).getXMm(),layout.placementFor(s.getId()).getXMm(),1e-8);
        m.undo();assertNull(s.getScreenPath());assertTrue(s.getCabinets().getFirst().isHidden());
    }

    @Test void impossiblePathApprovalDoesNotMutateTheScreenOrConsumeUndo() {
        AppModel m = model(); Screen s = add(m,"A"); m.selectScreen(s);
        m.approveScreenPath(s, path(true,true));
        var approved = s.getScreenPath();
        var impossible = new ScreenPath(new ScreenPath.Point(0,0),
                List.of(ScreenPath.Segment.line(new ScreenPath.Point(8000,0))),
                true,.5,false,150,0,List.of());
        assertThrows(IllegalArgumentException.class, () -> m.approveScreenPath(s, impossible));
        assertEquals(approved, s.getScreenPath());
        m.undo();
        assertNull(s.getScreenPath(), "отмена должна относиться к последней успешной операции");
    }
    @Test void attachmentPreviewHasNoSideEffectsAndCommitAndUndoIncludeVenueAndFollower() {
        AppModel m=model();Screen a=add(m,"A"),b=add(m,"B");m.selectScreen(b);
        var layout=m.addStageVizLayout("Venue");
        layout.getPlacements().add(new StageVizPlacement(b.getId(),9000,20,30,45));
        var preview=m.previewScreenAttachment(b,a,true,120,true);
        assertNull(b.getStructureAttachRefId());assertEquals(0,b.getStructurePoseXMm());
        assertEquals(9000,layout.placementFor(b.getId()).getXMm());
        m.attachStructureScreen(b,a,true,120,true);
        assertEquals(preview.anchorX(),b.getStructurePoseXMm(),1e-8);
        assertEquals(a.getId(),b.getStructureAttachRefId());
        var edgeA=StructureLayoutMath.compose(StructureLayoutMath.screenPose(a),StructureLayoutMath.screenEdgePose(a,m.typeOf(a),m.getWorkspace(),true));
        var edgeB=StructureLayoutMath.compose(StructureLayoutMath.screenPose(b),StructureLayoutMath.screenEdgePose(b,m.typeOf(b),m.getWorkspace(),false));
        assertEquals(edgeA.anchorX(),edgeB.anchorX(),1e-8);assertEquals(edgeA.anchorZ(),edgeB.anchorZ(),1e-8);
        assertThrows(IllegalArgumentException.class,()->m.previewScreenAttachment(a,b,true,180,true));
        m.undo();assertNull(b.getStructureAttachRefId());assertEquals(0,b.getStructurePoseXMm());
        assertEquals(9000,layout.placementFor(b.getId()).getXMm());assertFalse(a.isPrerigPlaced());
    }
    @Test void mismatchedRowsRejectNewPathAndRetainManualOffsets() {
        AppModel m=model();Screen s=add(m,"A");m.selectScreen(s);s.getCabinets().getFirst().setOffsetXMm(30);
        assertThrows(IllegalArgumentException.class,()->m.approveScreenPath(s,path(true,true)));
        assertNull(s.getScreenPath());assertEquals(30,s.getCabinets().getFirst().getOffsetXMm());
    }
    @Test void circularSegmentPassesThroughRequestedArcAndPreservesEndpoints() {
        var arc=new ScreenPath(new ScreenPath.Point(0,0),List.of(new ScreenPath.Segment(ScreenPath.Kind.ARC,
            new ScreenPath.Point(1000,1000),null,new ScreenPath.Point(2000,0))),false,.5,false,150,0,List.of());
        var points=ScreenGeometry.sample(arc);
        assertEquals(new ScreenPath.Point(0,0),points.getFirst());
        assertEquals(new ScreenPath.Point(2000,0),points.getLast());
        for(var p:points)assertEquals(1000,Math.hypot(p.x()-1000,p.z()),1e-6);
        assertTrue(points.stream().mapToDouble(ScreenPath.Point::z).max().orElse(0)>999);
    }

    @Test void reshapingPreservesIndependentWorldPlacementAndJoiningUsesItsRotation() {
        AppModel m=model();Screen a=add(m,"A"),b=add(m,"B");m.selectScreen(a);
        var venue=m.addStageVizLayout("World");
        venue.getPlacements().add(new StageVizPlacement(a.getId(),9000,2500,-7000,35));
        m.approveScreenPath(a,path(true,true));
        var anchor=venue.placementFor(a.getId());
        assertEquals(9000,anchor.getXMm(),1e-8);assertEquals(2500,anchor.getYMm(),1e-8);
        assertEquals(-7000,anchor.getZMm(),1e-8);assertEquals(35,anchor.getYawDeg(),1e-8);
        m.selectScreen(b);m.attachStructureScreen(b,a,true,180,true);
        var localA=PrerigLayouts.placement(a,m.typeOf(a),m.getWorkspace());
        var localB=PrerigLayouts.placement(b,m.typeOf(b),m.getWorkspace());
        double angle=Math.toRadians(anchor.getYawDeg()-localA.getYawDeg());
        double dx=localB.getXMm()-localA.getXMm(),dz=localB.getZMm()-localA.getZMm();
        assertEquals(anchor.getXMm()+Math.cos(angle)*dx+Math.sin(angle)*dz,venue.placementFor(b.getId()).getXMm(),1e-8);
        assertEquals(anchor.getZMm()-Math.sin(angle)*dx+Math.cos(angle)*dz,venue.placementFor(b.getId()).getZMm(),1e-8);
    }

    @Test void reshapingTheLeftAttachedScreenKeepsItsRightSeamClosedAndOffersNearbySnap() {
        AppModel m=model();Screen a=add(m,"A"),b=add(m,"B");m.selectScreen(b);
        m.attachStructureScreen(b,a,false,150,true);
        m.approveScreenPath(b,path(true,true));
        var edgeA=StructureLayoutMath.compose(StructureLayoutMath.screenPose(a),StructureLayoutMath.screenEdgePose(a,m.typeOf(a),m.getWorkspace(),false));
        var edgeB=StructureLayoutMath.compose(StructureLayoutMath.screenPose(b),StructureLayoutMath.screenEdgePose(b,m.typeOf(b),m.getWorkspace(),true));
        assertEquals(edgeA.anchorX(),edgeB.anchorX(),1e-8);assertEquals(edgeA.anchorZ(),edgeB.anchorZ(),1e-8);
        b.setStructurePoseXMm(b.getStructurePoseXMm()+70);
        var candidate=ScreenEdgeSnap.nearest(b,List.of(a,b),m::typeOf,m.getWorkspace(),150);
        assertNotNull(candidate);assertSame(a,candidate.reference());assertFalse(candidate.right());
        assertEquals(70,candidate.distanceMm(),1e-7);
        b.setStructurePoseXMm(b.getStructurePoseXMm()+1000);
        assertNull(ScreenEdgeSnap.nearest(b,List.of(a,b),m::typeOf,m.getWorkspace(),150));
    }

}
