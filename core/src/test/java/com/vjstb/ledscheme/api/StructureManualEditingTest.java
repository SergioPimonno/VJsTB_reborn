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

class StructureManualEditingTest {
    @TempDir Path dir;
    AppModel model;ApiRuntime api;String sceneId,a,b,selected;String shortFrame;
    ApiCaller caller=new ApiCaller("engineer","test",EnumSet.of(ApiScope.READ,ApiScope.WRITE));
    @BeforeEach void setup() {
        model=new AppModel(new WorkspaceStore(dir.resolve("workspace.json").toFile()));api=new ApiRuntime(model,ExternalApi.defaultRegistry());
        api.onModelThread(()-> {
            model.selectProject(model.addProject("Project"));model.selectScene(model.addScene("Stage"));sceneId=model.getCurrentScene().getId();
            var type=new CabinetType();type.setName("Synthetic");type.setWidthMm(500);type.setHeightMm(500);type.setWeightKg(10);type.setResolutionWidth(128);type.setResolutionHeight(128);model.addCabinetType(type);
            selected=model.addScreen("Engineer",type.getId(),1,1,0,0).getId();a=model.addScreen("A",type.getId(),4,6,1000,0,ScreenMountType.STRUCTURE).getId();b=model.addScreen("B",type.getId(),4,6,5000,0,ScreenMountType.STRUCTURE).getId();
            model.selectScreen(model.getCurrentScene().getScreens().get(0));
            var frame=new StructureFrameType();frame.setName("Short");frame.setKind(StructureFrameType.Kind.SHORT_FRAME);frame.setHeightMm(850.0);frame.setWidthMm(500.0);model.addStructureFrameType(frame);shortFrame=frame.getId();return null;
        });
        for(String id:List.of(a,b)){call("screen.structure.update",p(id,"towerHeightMm",3000,"autoCounts",true));call("screen.structure.manual.set",p(id,"enabled",true));}
    }
    ObjectNode p(String id,Object... pairs){var p=ApiJson.MAPPER.createObjectNode().put("sceneId",sceneId);if(id!=null)p.put("screenId",id);for(int i=0;i<pairs.length;i+=2)p.set((String)pairs[i],ApiJson.MAPPER.valueToTree(pairs[i+1]));return p;}
    JsonNode call(String name,JsonNode p){return ApiJson.MAPPER.valueToTree(api.invoke(caller,name,p,null).result());}
    JsonNode inspect(String id){return call("screen.structure.get",p(id));}
    void undo(){call("model.undo",ApiJson.MAPPER.createObjectNode());}
    Screen screen(String id){return model.getCurrentScene().getScreens().stream().filter(s->s.getId().equals(id)).findFirst().orElseThrow();}
    JsonNode edit(Object... pairs){ObjectNode e=p(null,pairs);e.remove("sceneId");return e;}

    @Test void towerEditsAndFlushAdditionAreUndoableAndDoNotChangeEngineerSelection() {
        JsonNode before=inspect(a);int depth=model.undoDepth();
        JsonNode edited=call("screen.structure.tower.update",p(a,"towerIndex",0,"anchorXMm",250,"anchorZMm",350,"elevationMm",120,"yawDeg",450,"pitchDeg",15,"rollDeg",-12,"widthFrameTypeId",shortFrame));
        JsonNode pose=edited.path("towerPlacements").get(0);assertEquals(90,pose.path("yawDeg").asDouble());assertEquals(120,pose.path("elevationMm").asDouble());
        assertEquals(shortFrame,edited.path("towerWidths").get(0).path("frameTypeId").asText());assertEquals(depth+1,model.undoDepth());assertEquals(selected,model.getCurrentScreen().getId());
        undo();assertEquals(before,inspect(a));
        int count=before.path("towerPlacements").size();JsonNode added=call("screen.structure.tower.addFlush",p(a,"towerIndex",0,"side","RIGHT","perpendicular",true));
        assertEquals(count,added.path("towerIndex").asInt());assertEquals(count+1,added.path("structure").path("towerPlacements").size());
        call("screen.structure.tower.delete",p(a,"towerIndices",List.of(count)));undo();assertEquals(added.path("structure"),inspect(a));
        undo();assertEquals(before,inspect(a));
        JsonNode free=call("screen.structure.tower.add",p(a,"anchorXMm",4000,"anchorZMm",-2000,"yawDeg",25));
        assertEquals(count,free.path("towerIndex").asInt());undo();assertEquals(before,inspect(a));
        assertThrows(ApiException.class,()->call("screen.structure.tower.delete",p(a,"towerIndices",List.of(0,999))));assertEquals(before,inspect(a));
    }
    @Test void transferringTowerPreservesFullWorldPoseAndBothScreensUndoTogether() {
        call("screen.structure.pose.update",p(a,"xMm",1000,"zMm",250,"yawDeg",30));call("screen.structure.pose.update",p(b,"xMm",8000,"zMm",-400,"yawDeg",-25));
        call("screen.structure.tower.update",p(a,"towerIndex",0,"anchorXMm",120,"anchorZMm",-320,"elevationMm",180,"yawDeg",45,"pitchDeg",12,"rollDeg",-9,"widthFrameTypeId",shortFrame));
        JsonNode beforeA=inspect(a),beforeB=inspect(b);var old=StructureLayoutMath.towerPoseInGroup(screen(a),StructureCurveMath.setupOf(screen(a),model.typeOf(screen(a)),model.getWorkspace()),0);
        JsonNode moved=call("screen.structure.tower.moveToScreen",p(a,"towerIndex",0,"targetScreenId",b));int index=moved.path("towerIndex").asInt();
        var now=StructureLayoutMath.towerPoseInGroup(screen(b),StructureCurveMath.setupOf(screen(b),model.typeOf(screen(b)),model.getWorkspace()),index);
        assertEquals(old.x(),now.x(),1e-6);assertEquals(old.z(),now.z(),1e-6);assertEquals(old.yawDeg(),now.yawDeg(),1e-6);
        assertEquals(old.y(),now.y(),1e-6);assertEquals(old.pitchDeg(),now.pitchDeg(),1e-6);assertEquals(old.rollDeg(),now.rollDeg(),1e-6);
        assertEquals(shortFrame,screen(b).towerWidthFrameTypeOf(index));assertEquals(selected,model.getCurrentScreen().getId());
        undo();assertEquals(beforeA,inspect(a));assertEquals(beforeB,inspect(b));
    }
    @Test void attachmentsFollowTheirReferenceRejectCyclesAndUndoAllMovedScreens() {
        call("screen.structure.attach",p(b,"referenceScreenId",a,"toRight",true,"interiorAngleDeg",120,"towardViewer",true));
        JsonNode beforeA=inspect(a),beforeB=inspect(b);int depth=model.undoDepth();
        assertEquals("attachment_cycle",assertThrows(ApiException.class,()->call("screen.structure.attach",p(a,"referenceScreenId",b,"toRight",true,"interiorAngleDeg",180))).code());
        assertEquals(beforeA,inspect(a));assertEquals(beforeB,inspect(b));assertEquals(depth,model.undoDepth());
        call("screen.structure.pose.update",p(a,"xMm",2000,"zMm",500,"yawDeg",30));assertNotEquals(beforeB.path("pose"),inspect(b).path("pose"));
        undo();assertEquals(beforeA,inspect(a));assertEquals(beforeB,inspect(b));
        call("screen.structure.detach",p(b));assertTrue(inspect(b).path("pose").path("attachRefId").isNull());undo();assertEquals(beforeB,inspect(b));
        call("screen.structure.arrange",p(null,"screenIds",List.of(a,b),"gapMm",100));assertTrue(inspect(b).path("pose").path("attachRefId").isNull());
        undo();assertEquals(beforeA,inspect(a));assertEquals(beforeB,inspect(b));
        long rev=api.revision();JsonNode check=call("screen.structure.group.check",p(null,"screenIds",List.of(a,b)));assertTrue(check.has("warnings"));assertEquals(rev,api.revision());
    }
    @Test void detailBatchChangesCountsAndCupsAndRollsBackOnALateInvalidCell() {
        JsonNode before=inspect(a);JsonNode frame=before.path("frames").get(0),base=before.path("baseFrames").get(0);
        int post=frame.path("towerIndex").asInt(),row=frame.path("row").asInt(),segment=frame.path("segmentIndex").asInt();
        call("screen.structure.cells.set",p(a,"edits",List.of(edit("kind","FRAME","towerIndex",post,"row",row,"index",segment,"hidden",true),
                edit("kind","BASE","towerIndex",base.path("towerIndex").asInt(),"index",base.path("sectionIndex").asInt(),"hidden",true))));
        assertEquals(before.path("calculation").path("totalFrameCount").asInt()-2,inspect(a).path("calculation").path("totalFrameCount").asInt());
        undo();assertEquals(before,inspect(a));
        assertThrows(ApiException.class,()->call("screen.structure.cells.set",p(a,"edits",List.of(edit("kind","FRAME","towerIndex",post,"row",row,"index",segment,"hidden",true),
                edit("kind","BASE","towerIndex",0,"index",999,"hidden",true)))));assertEquals(before,inspect(a));
        call("screen.structure.cells.set",p(a,"edits",List.of(edit("kind","CUP","towerIndex",post,"row",row,"index",1,"hidden",true))));
        assertEquals(1,inspect(a).path("removedCups").size());undo();assertEquals(before,inspect(a));
        call("screen.structure.cells.set",p(a,"edits",List.of(edit("kind","FRAME","towerIndex",post,"row",row,"index",segment,"hidden",false,"frameTypeId",shortFrame))));
        assertEquals(shortFrame,inspect(a).path("frames").get(0).path("frameTypeId").asText());undo();assertEquals(before,inspect(a));
        call("screen.structure.cells.set",p(a,"edits",List.of(edit("kind","CROSSBAR","towerIndex",0,"row",0,"index",1499,"hidden",false))));
        var unsupported=inspect(a).path("crossbars");assertTrue(unsupported.get(unsupported.size()-1).has("supported"));
        assertFalse(unsupported.get(unsupported.size()-1).path("supported").asBoolean());
        assertEquals(before.path("calculation").path("peremychkaCount"),inspect(a).path("calculation").path("peremychkaCount"));
        undo();assertEquals(before,inspect(a));
    }
    @Test void disablingManualModeCanBeUndoneAndManualCommandsRejectAutomaticMode() {
        JsonNode before=inspect(a);call("screen.structure.manual.set",p(a,"enabled",false));assertFalse(inspect(a).path("settings").path("manualLayout").asBoolean());
        JsonNode automatic=inspect(a);assertEquals("manual_layout_required",assertThrows(ApiException.class,()->call("screen.structure.tower.add",p(a,"anchorXMm",0,"anchorZMm",0))).code());
        assertEquals(automatic,inspect(a));undo();assertEquals(before,inspect(a));
    }
}
