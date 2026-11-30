package com.vjstb.ledscheme.api;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.vjstb.ledscheme.model.*;
import com.vjstb.ledscheme.service.*;
import com.vjstb.ledscheme.store.WorkspaceStore;
import java.nio.file.Path;
import java.util.*;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import static org.junit.jupiter.api.Assertions.*;

class ScreenPathEditingTest {
    @TempDir Path dir;
    AppModel model; ApiRuntime api; String sceneId,screenId,selectedId; HoistType hoist; TrussProfile truss; StructureFrameType frame,cup;
    ApiCaller caller=new ApiCaller("engineer","test",EnumSet.of(ApiScope.READ,ApiScope.WRITE));
    @BeforeEach void setup() {
        model=new AppModel(new WorkspaceStore(dir.resolve("workspace.json").toFile()));api=new ApiRuntime(model,ExternalApi.defaultRegistry());
        api.onModelThread(()-> {
            model.selectProject(model.addProject("Project"));model.selectScene(model.addScene("Stage"));sceneId=model.getCurrentScene().getId();
            CabinetType type=new CabinetType();type.setName("Synthetic");type.setWidthMm(500);type.setHeightMm(500);type.setWeightKg(10);type.setResolutionWidth(128);type.setResolutionHeight(128);model.addCabinetType(type);
            selectedId=model.addScreen("Engineer",type.getId(),1,1,0,0).getId();screenId=model.addScreen("Mount",type.getId(),2,4,1000,0).getId();
            model.selectScreen(model.getCurrentScene().getScreens().get(0));
            hoist=new HoistType();hoist.setName("Test WLL");hoist.setWllKg(200);model.addHoistType(hoist);
            truss=new TrussProfile();truss.setName("Test truss");truss.setAvailableLengthsM(List.of(1.0,2.0));model.addTrussProfile(truss);
            frame=new StructureFrameType();frame.setName("Test frame");frame.setKind(StructureFrameType.Kind.FRAME);frame.setHeightMm(950.0);frame.setWidthMm(500.0);frame.setDepthMm(51.0);frame.setWeightKg(10);model.addStructureFrameType(frame);
            cup=new StructureFrameType();cup.setName("Test cup");cup.setKind(StructureFrameType.Kind.CUP);cup.setHeightMm(50.0);model.addStructureFrameType(cup);return null;
        });
    }
    ObjectNode p(Object... pairs) {var p=ApiJson.MAPPER.createObjectNode().put("sceneId",sceneId).put("screenId",screenId);for(int i=0;i<pairs.length;i+=2)p.set((String)pairs[i],ApiJson.MAPPER.valueToTree(pairs[i+1]));return p;}
    JsonNode call(String name,JsonNode p) {return ApiJson.MAPPER.valueToTree(api.invoke(caller,name,p,null).result());}
    void undo() {call("model.undo",ApiJson.MAPPER.createObjectNode());}
    Screen target() {return model.getCurrentScene().getScreens().stream().filter(s->s.getId().equals(screenId)).findFirst().orElseThrow();}

    Map<String,Object> point(double x,double z){return Map.of("x",x,"z",z);}
    Map<String,Object> path(boolean angle,boolean radius){return Map.of("start",point(0,0),"segments",List.of(
        Map.of("kind","BEZIER","controls",List.of(point(700,600),point(1300,-600)),"end",point(2000,0))),
        "angleStepEnabled",angle,"angleStepDeg",.5,"radiusStepEnabled",radius,"radiusStepMm",150);}
    @Test void previewApproveReadUndoAndClearUseSamePhysicalGeometry() {
        long revision=api.revision();int undoDepth=model.undoDepth();
        var request=p("path",path(true,true));var preview=call("screen.path.preview",request);
        assertEquals(revision,api.revision());assertEquals(undoDepth,model.undoDepth());assertNull(target().getScreenPath());
        assertEquals(4,preview.path("fitted").path("columns").size());
        var approved=call("screen.path.approve",request);
        assertEquals(preview.path("fitted").path("columns"),approved.path("columns"));
        assertEquals(preview.path("rightEdge"),approved.path("rightEdge"));
        assertEquals(preview.path("path"),approved.path("path"));
        assertEquals(preview.path("fitted"),call("screen.path.preview",p("path",approved.path("path"))).path("fitted"));
        for(var joint:target().getScreenPath().jointAnglesDeg())assertEquals(Math.rint(joint/.5),joint/.5,1e-8);
        assertEquals(undoDepth+1,model.undoDepth());assertEquals(selectedId,model.getCurrentScreen().getId());
        call("screen.path.clear",p());assertNull(target().getScreenPath());undo();assertEquals(approved,call("screen.path.get",p()));
        undo();assertNull(target().getScreenPath());
    }
    @Test void stepPriorityLimitsInvalidPointsAndFloorRejectionAreAtomic() {
        model.typeOf(target()).setMaxConcaveAngleDeg(2.3);model.typeOf(target()).setMaxConvexAngleDeg(2.3);
        var both=call("screen.path.preview",p("path",path(true,true)));
        var angle=call("screen.path.preview",p("path",path(true,false)));
        assertEquals(angle.path("fitted"),both.path("fitted"));
        for(var joint:both.path("fitted").path("joints"))assertTrue(Math.abs(joint.asDouble())<=2.0);
        var before=call("screen.path.get",p());int depth=model.undoDepth();
        var invalid=Map.of("start",point(0,0),"segments",List.of(Map.of("kind","LINE","end",point(2000,0),"controls",List.of(point(1,2)))));
        assertThrows(ApiException.class,()->call("screen.path.approve",p("path",invalid)));
        assertEquals(before,call("screen.path.get",p()));assertEquals(depth,model.undoDepth());
        target().setMountType(ScreenMountType.FLOOR);
        assertThrows(ApiException.class,()->call("screen.path.approve",p("path",path(true,true))));
    }
    @Test void pinMetadataSurvivesApiReadPreviewApproveAndUndoWithoutChangingCabinetGeometry() {
        var request=p("path",path(true,false));
        var unpinned=call("screen.path.preview",request);
        ((ObjectNode)request.path("path").path("start")).put("pinned",true);
        ((ObjectNode)request.path("path").path("segments").get(0).path("end")).put("pinned",true);
        var preview=call("screen.path.preview",request);
        assertEquals(unpinned.path("fitted"),preview.path("fitted"));
        var approved=call("screen.path.approve",request);
        assertTrue(target().getScreenPath().start().pinned());
        assertTrue(target().getScreenPath().segments().getLast().end().pinned());
        assertEquals(preview.path("path"),approved.path("path"));
        assertEquals(preview.path("path"),call("screen.path.preview",p("path",approved.path("path"))).path("path"));
        undo();assertNull(target().getScreenPath());
    }
    @Test void endpointConflictCannotBeApprovedThroughApiAndDoesNotChangeProjectOrUndo(){
        var before=call("screen.path.get",p());int depth=model.undoDepth();
        var request=p("path",Map.of("start",point(0,0),"segments",List.of(Map.of("kind","LINE","end",point(2500,0)))));
        var preview=call("screen.path.preview",request);assertEquals(500,preview.path("fitted").path("endpointDeviationMm").asDouble(),1e-8);
        assertThrows(ApiException.class,()->call("screen.path.approve",request));
        assertEquals(before,call("screen.path.get",p()));assertEquals(depth,model.undoDepth());
    }
    @Test void circularAngleConversionAndPartialStructureEditsNeverReinterpretStoredRadius() {
        double expected=StructureCurveMath.radiusFromCabinetAngle(500,5);
        var result=call("screen.structure.update",p("curveType","CONCAVE","curveRadiusMm",5,"curveByAngle",true));
        assertEquals(expected,result.path("settings").path("curveRadiusMm").asDouble(),1e-8);
        call("screen.structure.update",p("notes","keep geometry"));assertEquals(expected,target().getStructureCurveRadiusMm(),1e-8);
        call("screen.structure.update",p("curveAngleDeg",10));assertEquals(StructureCurveMath.radiusFromCabinetAngle(500,10),target().getStructureCurveRadiusMm(),1e-8);
        call("screen.curve.update",p("curveType","CONVEX","radiusMm",6000));assertEquals(6000,target().getStructureCurveRadiusMm());
        call("screen.curve.update",p("curveType","CONCAVE","cabinetAngleDeg",5));assertEquals(expected,target().getStructureCurveRadiusMm(),1e-8);
        assertThrows(ApiException.class,()->call("screen.curve.update",p("curveType","CONCAVE","radiusMm",6000,"cabinetAngleDeg",5)));
    }
    @Test void attachmentPreviewIsReadOnlyAndApprovalMatchesGhost() {
        var request=p("referenceScreenId",selectedId,"toRight",true,"interiorAngleDeg",150);
        long rev=api.revision();var preview=call("screen.assembly.attach.preview",request);assertEquals(rev,api.revision());assertNull(target().getStructureAttachRefId());
        call("screen.assembly.attach",request);assertEquals(preview.path("anchorX").asDouble(),target().getStructurePoseXMm(),1e-8);
        assertEquals(preview.path("anchorZ").asDouble(),target().getStructurePoseZMm(),1e-8);
        assertEquals(selectedId,target().getStructureAttachRefId());undo();assertNull(target().getStructureAttachRefId());
    }
    @Test void floorMeshIsHorizontalAndSupportsMatchCalculatorAndMovementRoundTrips() {
        call("screen.floor.update",p("frameTypeId",frame.getId(),"cupTypeId",cup.getId(),"teethPerCabinet",4));
        target().setMountType(ScreenMountType.FLOOR);var s=target();var type=model.typeOf(s);
        var geometry=com.vjstb.ledscheme.service.stageviz.StageVizCabinetLayout.of(s,type,model.getWorkspace());
        var placement=PrerigLayouts.placement(s,type,model.getWorkspace());
        double top=FloorGeometry.frameTop(FloorCalc.layout(s,type,model.getWorkspace()))+FloorPickMath.DISPLAY_CABINET_THICKNESS_MM;
        for(var box:geometry.boxes()) {
            var vertices=box.mesh().world(placement,geometry.widthMm(),geometry.heightMm());
            for(int i=0;i<box.mesh().uv().length;i++)assertEquals(top,vertices[i][1],1e-8);
        }
        var parts=FloorGeometry.parts(s,type,model.getWorkspace(),true);var result=FloorCalc.compute(s,type,model.getWorkspace());
        assertEquals(result.legCount(),parts.stream().filter(x->x.kind()==FloorGeometry.Kind.LEG).count());
        assertEquals(result.toothCount(),parts.stream().filter(x->x.kind()==FloorGeometry.Kind.TOOTH).count());
        assertEquals(result.cupCount(),parts.stream().filter(x->x.kind()==FloorGeometry.Kind.CUP).count());
        assertEquals(parts.size(),geometry.solids().size());
        var move=new StageVizPlacement(s.getId(),3500,250,1700,37);
        model.movePrerigScreens(Map.of(s.getId(),move));var actual=PrerigLayouts.placement(s,type,model.getWorkspace());
        assertEquals(move.getXMm(),actual.getXMm(),1e-8);assertEquals(move.getYMm(),actual.getYMm(),1e-8);assertEquals(move.getZMm(),actual.getZMm(),1e-8);
        assertEquals(move.getYawDeg(),actual.getYawDeg(),1e-8);
    }
}
