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

class StageVizEditingTest {
    @TempDir Path dir;
    AppModel model;ApiRuntime api;String sceneId,selected,other,surface,typeId;
    ApiCaller caller=new ApiCaller("engineer","test",EnumSet.of(ApiScope.READ,ApiScope.WRITE));
    @BeforeEach void setup() {
        model=new AppModel(new WorkspaceStore(dir.resolve("workspace.json").toFile()));api=new ApiRuntime(model,ExternalApi.defaultRegistry());
        api.onModelThread(()-> {model.selectProject(model.addProject("Project"));model.selectScene(model.addScene("Scene"));sceneId=model.getCurrentScene().getId();
            var type=new CabinetType();type.setWidthMm(500);type.setHeightMm(500);type.setDepthMm(100.0);type.setResolutionWidth(64);type.setResolutionHeight(64);model.addCabinetType(type);typeId=type.getId();
            selected=model.addScreen("Selected",typeId,1,1,0,0).getId();other=model.addScreen("Other",typeId,1,2,1000,0).getId();surface=model.addProjectionSurface("Surface").getId();model.selectScreen(model.getCurrentScene().getScreens().get(0));return null;});
    }
    Scene scene(){return model.getCurrentScene();}
    ObjectNode p(Object... pairs){var p=ApiJson.MAPPER.createObjectNode().put("sceneId",sceneId);for(int i=0;i<pairs.length;i+=2)p.set((String)pairs[i],ApiJson.MAPPER.valueToTree(pairs[i+1]));return p;}
    JsonNode call(String name,JsonNode p){return ApiJson.MAPPER.valueToTree(api.invoke(caller,name,p,null).result());}
    String create(){return call("stage3d.create",p("name","View")).path("layout").path("id").asText();}
    JsonNode get(String id){return call("stage3d.get",p("layoutId",id));}
    StageVizLayout layout(String id){return scene().getStageVizLayouts().stream().filter(v->v.getId().equals(id)).findFirst().orElseThrow();}
    void undo(){call("model.undo",ApiJson.MAPPER.createObjectNode());}
    void rejected(String op,JsonNode params){var before=ApiJson.MAPPER.valueToTree(scene());int depth=model.undoDepth();assertThrows(ApiException.class,()->call(op,params));assertEquals(before,ApiJson.MAPPER.valueToTree(scene()));assertEquals(depth,model.undoDepth());assertEquals(selected,model.getCurrentScreen().getId());}
    @Test void lifecycleHasCompleteUndoAndPreservesLayoutObjectIdentity() {
        int depth=model.undoDepth();String id=create();var original=layout(id);var first=get(id);assertEquals(3,first.path("layout").path("placements").size());assertTrue(first.path("checks").isEmpty());assertEquals(depth+1,model.undoDepth());
        call("stage3d.update",p("layoutId",id,"name","Changed","floorWidthMm",10000,"floorDepthMm",5000,"maskOverlay",true,"showLabels",false));undo();assertSame(original,layout(id));assertEquals(first,get(id));
        String copy=call("stage3d.duplicate",p("layoutId",id,"name","Copy")).path("layout").path("id").asText();assertNotEquals(id,copy);assertEquals(2,scene().getStageVizLayouts().size());
        call("stage3d.delete",p("layoutId",id));assertEquals(1,scene().getStageVizLayouts().size());undo();assertSame(original,layout(id));assertEquals(first,get(id));undo();assertEquals(1,scene().getStageVizLayouts().size());undo();assertTrue(scene().getStageVizLayouts().isEmpty());assertEquals(selected,model.getCurrentScreen().getId());
    }
    @Test void batchPlacementsUsePhysicalGeometryAndReportOverlapBelowFloorAndVisibility() {
        String id=create();var before=get(id);call("stage3d.placements.update",p("layoutId",id,"edits",List.of(Map.of("screenId",selected,"xMm",0,"yMm",-50,"zMm",0,"yawDeg",360),Map.of("screenId",other,"xMm",0,"yMm",-50,"zMm",0,"yawDeg",0))));
        var after=get(id);assertTrue(after.path("checks").findValuesAsText("level").contains("ERROR"));assertTrue(after.path("checks").findValuesAsText("level").contains("WARNING"));assertEquals(-50,after.path("layout").path("placements").get(0).path("yMm").asDouble());assertEquals(0,after.path("layout").path("placements").get(0).path("yawDeg").asDouble());
        call("stage3d.placements.update",p("layoutId",id,"edits",List.of(Map.of("screenId",other,"visible",false))));assertFalse(get(id).path("checks").findValuesAsText("level").contains("ERROR"));undo();undo();assertEquals(before,get(id));
        rejected("stage3d.placements.update",p("layoutId",id,"edits",List.of(Map.of("screenId",selected,"xMm",400),Map.of("screenId","missing","xMm",500))));
        call("stage3d.arrangeRow",p("layoutId",id,"screenIds",List.of(other,selected),"gapMm",250));assertEquals(-375,layout(id).placementFor(other).getXMm());assertEquals(625,layout(id).placementFor(selected).getXMm());undo();assertEquals(before,get(id));
    }
    @Test void cameraIdsAndLastViewAreIndependentAndFullUndoRestoresThem() {
        String id=create();var created=call("stage3d.camera.create",p("layoutId",id,"name","Front","xMm",123,"yMm",2000,"zMm",10000,"pitchDeg",-10,"fovDeg",50));String camera=created.path("id").asText();assertEquals(123,created.path("xMm").asDouble());
        call("stage3d.camera.activate",p("layoutId",id,"cameraId",camera));var before=get(id);call("stage3d.camera.update",p("layoutId",id,"cameraId",camera,"xMm",999,"name","Changed"));assertEquals(123,get(id).path("layout").path("lastCamera").path("xMm").asDouble());undo();assertEquals(before,get(id));
        call("stage3d.camera.delete",p("layoutId",id,"cameraId",camera));assertTrue(get(id).path("layout").path("cameras").isEmpty());undo();assertEquals(before,get(id));
        rejected("stage3d.camera.update",p("layoutId",id,"cameraId",camera,"name","Bad","pitchDeg",90));
        call("stage3d.camera.last.update",p("layoutId",id,"reset",true));assertTrue(get(id).path("layout").path("lastCamera").isNull());undo();assertEquals(before,get(id));
        String copy=call("stage3d.duplicate",p("layoutId",id)).path("layout").path("id").asText();call("stage3d.camera.update",p("layoutId",copy,"cameraId",camera,"xMm",700));assertEquals(before,get(id));
    }
    @Test void framingIsReadOnlyAndSynchronizationAddsNewTargetsWithoutMovingExistingOnes() {
        String id=create();var before=get(id);long revision=api.revision();int depth=model.undoDepth();var frame=call("stage3d.camera.frame",p("layoutId",id,"screenIds",List.of(surface),"aspect",1.5,"fovDeg",45));
        assertFalse(frame.has("id"));assertTrue(Double.isFinite(frame.path("zMm").asDouble()));assertEquals(45,frame.path("fovDeg").asDouble());assertEquals(revision,api.revision());assertEquals(depth,model.undoDepth());assertEquals(before,get(id));
        var newScreen=call("screen.create",p("name","Added","cabinetTypeId",typeId,"rows",1,"cols",1)).path("id").asText();assertEquals(newScreen,get(id).path("unplacedTargetIds").get(0).asText());var oldPositions=before.path("layout").path("placements");
        call("stage3d.sync",p("layoutId",id));var next=get(id);assertTrue(next.path("unplacedTargetIds").isEmpty());for(int i=0;i<oldPositions.size();i++)assertEquals(oldPositions.get(i),next.path("layout").path("placements").get(i));undo();assertEquals(1,get(id).path("unplacedTargetIds").size());
        var args=p("layoutId",id);frame.fields().forEachRemaining(e->args.set(e.getKey(),e.getValue()));call("stage3d.camera.last.update",args);assertEquals(frame.path("zMm"),get(id).path("layout").path("lastCamera").path("zMm"));
    }
    @Test void failedLifecycleOperationRollsBackCompleteStateAndHistory() {
        String id=create();call("stage3d.camera.create",p("layoutId",id,"name","Camera"));rejected("stage3d.duplicate",p("layoutId",id,"name"," "));
        api.onModelThread(()-> {var broken=new Screen();broken.setName("Missing library");broken.setCabinetTypeId("missing");broken.setRows(1);broken.setCols(1);scene().getScreens().add(broken);return null;});
        rejected("stage3d.create",p("name","Cannot initialize"));assertEquals(1,scene().getStageVizLayouts().size());
    }
    @Test void fullLayoutUndoFlagDoesNotLeakIntoAnUnrelatedUiUndo() {
        String id=create();call("stage3d.camera.last.update",p("layoutId",id,"xMm",100));
        call("screen.move",p("screenId",selected,"posXMm",900,"posYMm",0));
        api.onModelThread(()-> {layout(id).getLastCamera().setXMm(777);return null;});undo();assertEquals(777,layout(id).getLastCamera().getXMm());assertEquals(0,model.getCurrentScreen().getPosXMm());
    }
}
