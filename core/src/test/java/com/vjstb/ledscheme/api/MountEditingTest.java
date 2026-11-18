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

class MountEditingTest {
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

    @Test void riggingUsesNewHoistAndTrussAndUndoRestoresEveryFieldWithoutSelectingTarget() {
        JsonNode before=call("screen.rigging.get",p());int depth=model.undoDepth();long rev=api.revision();
        assertEquals(before,call("screen.rigging.get",p()));assertEquals(rev,api.revision());
        JsonNode result=call("screen.rigging.update",p("hoistTypeId",hoist.getId(),"hoistCapacityKg",1,"trussProfileId",truss.getId(),"trussLengthMm",3500,
                "symmetricOffset",false,"manualLeftOffsetMm",500,"autoPoints",true,"notes","Load plan","trussNotes","Assemble kit"));
        assertEquals(200,result.path("effectiveHoistCapacityKg").asDouble());assertEquals(4000,result.path("truss").path("totalKitLengthMm").asDouble());
        assertEquals(result.path("suggestedPoints").asInt(),result.path("settings").path("pointsCount").asInt());
        assertEquals(96,result.path("calculation").path("totalWeightWithHardwareKg").asDouble(),1e-6);
        assertEquals(depth+1,model.undoDepth());assertEquals(selectedId,model.getCurrentScreen().getId());
        undo();assertEquals(before,call("screen.rigging.get",p()));
        JsonNode overload=call("screen.rigging.update",p("hoistCapacityKg",1,"pointsCount",1));
        assertTrue(overload.path("calculation").path("points").get(0).path("overCapacity").asBoolean());
    }
    @Test void invalidRiggingFieldsAndResetConflictsNeverApplyPartialChanges() {
        JsonNode before=call("screen.rigging.get",p());int depth=model.undoDepth();
        assertThrows(ApiException.class,()->call("screen.rigging.update",p("notes","must not leak","hoistTypeId","missing")));
        assertThrows(ApiException.class,()->call("screen.rigging.update",p("notes","must not leak","symmetricOffset",true,"manualLeftOffsetMm",50)));
        assertThrows(ApiException.class,()->call("screen.rigging.update",p("trussLengthMm",3000,"resetFields",List.of("trussLengthMm"))));
        assertEquals(before,call("screen.rigging.get",p()));assertEquals(depth,model.undoDepth());
        call("screen.rigging.update",p("symmetricOffset",false,"manualLeftOffsetMm",50,"hoistTypeId",hoist.getId()));
        JsonNode reset=call("screen.rigging.update",p("symmetricOffset",true,"resetFields",List.of("hoistTypeId")));
        assertFalse(reset.path("settings").has("manualLeftOffsetMm"));assertFalse(reset.path("settings").has("hoistTypeId"));
    }
    @Test void floorManualRemovalReportsUnsupportedCabinetsAndRestoresAsOneAction() {
        JsonNode before=call("screen.floor.get",p());call("screen.floor.update",p("frameTypeId",frame.getId(),"cupTypeId",cup.getId(),"teethPerCabinet",3));
        JsonNode calculated=call("screen.floor.get",p());assertEquals(4,calculated.path("calculation").path("frameCount").asInt());
        assertTrue(calculated.path("calculation").path("unsupportedCabinets").isEmpty());
        JsonNode cell=calculated.path("cells").get(0);var removal=Map.of("row",cell.path("row").asInt(),"col",cell.path("col").asInt(),"hidden",true);
        call("screen.floor.cells.set",p("cells",List.of(removal)));JsonNode hidden=call("screen.floor.get",p());
        assertEquals(3,hidden.path("calculation").path("frameCount").asInt());assertEquals(2,hidden.path("calculation").path("unsupportedCabinets").size());
        assertEquals(selectedId,model.getCurrentScreen().getId());undo();assertEquals(calculated,call("screen.floor.get",p()));
        assertThrows(ApiException.class,()->call("screen.floor.cells.set",p("cells",List.of(removal,Map.of("row",1,"col",1,"hidden",false)))));
        assertEquals(calculated,call("screen.floor.get",p()));undo();assertEquals(before,call("screen.floor.get",p()));
    }
    @Test void structureRegenerationUsesLibraryDimensionsAndIsFullyUndoable() {
        JsonNode before=call("screen.structure.get",p());int depth=model.undoDepth();
        JsonNode result=call("screen.structure.update",p("frameTypeId",frame.getId(),"cupTypeId",cup.getId(),"towerHeightMm",3000,"autoCounts",true,"baseExtensionMm",1000,"countTies",true,"tiesPerContact",3,
                "ballastRatio",0.8,"screenElevationMm",200,"notes","Structure notes"));
        assertFalse(result.path("frames").isEmpty());assertTrue(result.path("calculation").path("totalFrameCount").asInt()>0);
        assertEquals(ApiJson.MAPPER.valueToTree(StructureCalc.compute(target(),model.typeOf(target()),model.getWorkspace())),result.path("calculation"));
        assertEquals(depth+1,model.undoDepth());assertEquals(selectedId,model.getCurrentScreen().getId());
        long revision=api.revision();assertEquals(result,call("screen.structure.get",p()));assertEquals(revision,api.revision());
        undo();assertEquals(before,call("screen.structure.get",p()));
    }
    @Test void structureRejectsWrongLibraryKindsAndExplosiveCountsAndPreservesManualExceptions() {
        call("screen.structure.update",p("frameTypeId",frame.getId(),"cupTypeId",cup.getId(),"towerHeightMm",3000,"autoCounts",true));
        api.onModelThread(()-> {var first=target().getStructureFrameCells().get(0);model.toggleStructureFrameCell(target(),first.getTowerIndex(),first.getRow(),first.getSegmentIndex());return null;});
        JsonNode before=call("screen.structure.get",p());int depth=model.undoDepth();
        assertThrows(ApiException.class,()->call("screen.structure.update",p("notes","must not leak","frameTypeId",cup.getId())));
        assertThrows(ApiException.class,()->call("screen.structure.update",p("towerCount",400,"verticalFramesPerTower",500,"backRowSegments",500,"peremychkaLevels",500)));
        assertThrows(ApiException.class,()->call("screen.structure.update",p("autoCounts",true,"towerCount",10)));
        assertEquals(before,call("screen.structure.get",p()));assertEquals(depth,model.undoDepth());
        JsonNode updated=call("screen.structure.update",p("notes","Recalculate without losing exclusions"));
        assertEquals(before.path("frames"),updated.path("frames"));undo();assertEquals(before,call("screen.structure.get",p()));
    }
    @Test void disablingCupsReplansStackUsingTheFinalHeightInsteadOfKeepingOldSegmentCount() {
        JsonNode withCups=call("screen.structure.update",p("frameTypeId",frame.getId(),"cupTypeId",cup.getId(),"towerHeightMm",2850,"autoCounts",true));
        assertEquals(2,withCups.path("settings").path("verticalFramesPerTower").asInt());
        JsonNode withoutCups=call("screen.structure.update",p("cupsEnabled",false));
        assertEquals(3,withoutCups.path("settings").path("verticalFramesPerTower").asInt());
        assertEquals(2850,withoutCups.path("calculation").path("totalTowerHeightMm").asDouble());
        undo();assertEquals(withCups,call("screen.structure.get",p()));
    }
}
