package com.vjstb.ledscheme.api;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.vjstb.ledscheme.model.*;
import com.vjstb.ledscheme.service.AppModel;
import com.vjstb.ledscheme.store.WorkspaceStore;
import java.nio.file.Path;
import java.util.*;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import static org.junit.jupiter.api.Assertions.*;

class SurfaceEditingTest {
    @TempDir Path dir;
    AppModel model;ApiRuntime api;String sceneId,selected,screenId,typeId,projectorId,lensId;
    ApiCaller caller=new ApiCaller("engineer","test",EnumSet.of(ApiScope.READ,ApiScope.WRITE));
    @BeforeEach void setup() {
        model=new AppModel(new WorkspaceStore(dir.resolve("workspace.json").toFile()));api=new ApiRuntime(model,ExternalApi.defaultRegistry());
        api.onModelThread(()-> {
            model.selectProject(model.addProject("Project"));model.selectScene(model.addScene("Scene"));sceneId=model.getCurrentScene().getId();
            var type=new CabinetType();type.setName("Cabinet");type.setWidthMm(500);type.setHeightMm(500);type.setResolutionWidth(64);type.setResolutionHeight(64);model.addCabinetType(type);typeId=type.getId();
            selected=model.addScreen("Selected",typeId,1,2,0,0).getId();screenId=model.addScreen("LED",typeId,2,3,1000,0).getId();
            var lens=new SchemaCard("Lens",List.of());var projector=model.addEquipmentPreset(SchemaMode.SIGNAL,SchemaNodeType.CUSTOM,"Projector","Test",List.of(lens));projector.setCustomCategoryLabel(SurfaceProjector.LIBRARY_CATEGORY);projectorId=projector.getId();lensId=projector.getCards().get(0).getId();
            model.selectScreen(screen(selected));return null;
        });
    }
    Scene scene(){return model.getCurrentScene();}
    Screen screen(String id){return scene().getScreens().stream().filter(v->v.getId().equals(id)).findFirst().orElseThrow();}
    ObjectNode p(Object... pairs){var p=ApiJson.MAPPER.createObjectNode().put("sceneId",sceneId);for(int i=0;i<pairs.length;i+=2)p.set((String)pairs[i],ApiJson.MAPPER.valueToTree(pairs[i+1]));return p;}
    JsonNode call(String name,JsonNode p){return ApiJson.MAPPER.valueToTree(api.invoke(caller,name,p,null).result());}
    JsonNode get(String id){return call("surface.get",p("surfaceId",id));}
    String create(String name){return call("surface.create",p("name",name)).path("id").asText();}
    JsonNode list(){return call("surface.list",p());}
    void undo(){call("model.undo",ApiJson.MAPPER.createObjectNode());}
    void rejected(String op,JsonNode p){var before=ApiJson.MAPPER.valueToTree(scene());int depth=model.undoDepth();assertThrows(ApiException.class,()->call(op,p));assertEquals(before,ApiJson.MAPPER.valueToTree(scene()));assertEquals(depth,model.undoDepth());assertEquals(selected,model.getCurrentScreen().getId());}
    String place(String id) {
        String canvas=call("canvas.create",p("name","Canvas","widthPx",4096,"heightPx",4096)).path("id").asText();call("canvas.place",p("canvasId",canvas,"screenId",id,"x",25,"y",50));
        api.onModelThread(()-> {var stage=new StageVizLayout("Stage");stage.getPlacements().add(new StageVizPlacement(id,100,200,300,45));scene().getStageVizLayouts().add(stage);
            var mapping=new ContentMapping("Mapping");mapping.getRects().add(new MappingRect(id,0,0,1,1));scene().getContentMappings().add(mapping);return null;});return canvas;
    }
    @Test void geometryMaskAndReadOnlyStatePreserveSelectionAndUndo() {
        String id=create("Surface");var before=get(id);assertEquals(1000,before.path("widthMm").asDouble());assertEquals(1080,before.path("resolutionWidth").asInt());int depth=model.undoDepth();long rev=api.revision();
        list();get(id);assertEquals(rev,api.revision());assertEquals(depth,model.undoDepth());
        var changed=call("surface.update",p("surfaceId",id,"name","Wide","widthMm",4200,"heightMm",2400,"depthMm",40,"resolutionWidth",1920,"resolutionHeight",1080,"posXMm",-20,"posYMm",30,"colorA",0x123456,"colorB",0xaabbcc,"mesh",true,"heightMultiplier",1,"tagColor","RED","hiddenInSetup",true,"notes","Engineering note"));
        assertEquals(4200,changed.path("widthMm").asDouble());assertEquals("CUSTOM",changed.path("background").asText());assertTrue(changed.path("maskMesh").asBoolean());assertEquals(0x123456,changed.path("maskColorA").asInt());assertEquals(selected,model.getCurrentScreen().getId());assertEquals(depth+1,model.undoDepth());
        undo();assertEquals(before,get(id));rejected("surface.update",p("surfaceId",id,"widthMm",0));rejected("surface.update",p("surfaceId",id,"colorA",0));rejected("surface.create",p("name","Bad","resolutionWidth",100001));
        String canvas=place(id);var view=call("canvas.list",p()).get(0);assertEquals(id,view.path("placements").get(0).path("screenId").asText());assertEquals(canvas,get(id).path("references").path("canvasIds").get(0).asText());
    }
    @Test void projectorRowsAreValidatedAndFullCopyIsIndependent() {
        String id=create("Projectors");var rows=List.of(Map.of("presetId",projectorId,"lensCardId",lensId,"count",2,"note","Main pair"));
        call("surface.projectors.set",p("surfaceId",id,"projectors",rows));var before=get(id);assertEquals(2,before.path("projectors").get(0).path("count").asInt());
        rejected("surface.projectors.set",p("surfaceId",id,"projectors",List.of(rows.get(0),Map.of("presetId",projectorId,"lensCardId","missing"))));
        var duplicate=call("surface.duplicate",p("surfaceId",id,"name","Copy"));String copy=duplicate.path("id").asText();assertNotEquals(id,copy);assertEquals(before.path("projectors"),duplicate.path("projectors"));
        call("surface.projectors.set",p("surfaceId",copy,"projectors",List.of()));assertEquals(before,get(id));undo();assertEquals(before.path("projectors"),get(copy).path("projectors"));
        var reopened=new AppModel(new WorkspaceStore(dir.resolve("workspace.json").toFile()));var saved=reopened.getWorkspace().getProjects().get(0).getScenes().get(0).getProjectionSurfaces();assertEquals(2,saved.size());assertEquals(lensId,saved.get(0).getProjectors().get(0).getLensCardId());
    }
    @Test void groupsTransferColourAndPruneEmptyGroupsWithAtomicUndo() {
        String a=create("A"),b=create("B"),c=create("C");var created=call("surface.groups.create",p("surfaceIds",List.of(a,b),"name","Pair"));String group=created.path("groups").get(0).path("id").asText();
        call("surface.groups.update",p("groupId",group,"name","Wall","tagColor","RED","collapsed",true,"hiddenInSetup",true));assertEquals("RED",get(a).path("tagColor").asText());assertTrue(get(b).path("hiddenInSetup").asBoolean());
        call("surface.groups.assign",p("surfaceIds",List.of(c),"groupId",group));assertEquals("RED",get(c).path("tagColor").asText());assertFalse(get(c).path("hiddenInSetup").asBoolean());
        var before=list();call("surface.groups.delete",p("groupId",group));assertTrue(list().path("groups").isEmpty());assertFalse(get(a).hasNonNull("groupId"));undo();assertEquals(before,list());
        call("surface.groups.assign",p("surfaceIds",List.of(a,b,c),"ungroup",true));assertTrue(list().path("groups").isEmpty());undo();assertEquals(before,list());
        rejected("surface.groups.assign",p("surfaceIds",List.of(a),"groupId","missing"));
    }
    @Test void screenConversionKeepsCanvasStageAndMappingIdentityAndUndoesLostEngineering() {
        String canvas=place(screenId);api.onModelThread(()-> {var preset=model.addControllerPreset("Four","Test",4,1000,1,false,List.of());model.addControllerToScreen(screen(screenId),preset.getId(),null);model.addControllerToScreen(screen(selected),preset.getId(),null);return null;});
        // Selected screen is first in scene order: its controller owns 1..4, converted owner's controller 5..8.
        call("chains.create",p("mode","signal","port",5,"unitIds",List.of(screen(selected).cabinetAt(0,0).getId())));
        call("chains.create",p("mode","signal","port",1,"unitIds",List.of(screen(selected).cabinetAt(0,1).getId())));
        var before=ApiJson.MAPPER.valueToTree(scene());rejected("surface.fromScreens",p("screenIds",List.of(screenId),"discardEngineering",false));
        var result=call("surface.fromScreens",p("screenIds",List.of(screenId),"discardEngineering",true)).get(0);assertEquals(screenId,result.path("id").asText());assertEquals(1500,result.path("widthMm").asDouble());assertEquals(1000,result.path("heightMm").asDouble());assertEquals(192,result.path("resolutionWidth").asInt());
        assertEquals(canvas,result.path("references").path("canvasIds").get(0).asText());assertEquals(1,result.path("references").path("stageLayoutIds").size());assertEquals(1,result.path("references").path("mappingIds").size());
        assertNull(scene().getSignalChains().get(0).getPortNumber());assertEquals(1,scene().getSignalChains().get(1).getPortNumber());assertEquals(selected,model.getCurrentScreen().getId());undo();assertEquals(before,ApiJson.MAPPER.valueToTree(scene()));
    }
    @Test void surfaceConversionRequiresProjectorLossFlagAndPreservesPropertiesAndReferences() {
        String id=create("Projection");call("surface.update",p("surfaceId",id,"colorA",0x112233,"colorB",0x445566,"mesh",true,"heightMultiplier",3,"notes","Keep note"));
        call("surface.projectors.set",p("surfaceId",id,"projectors",List.of(Map.of("presetId",projectorId,"count",1))));place(id);var before=ApiJson.MAPPER.valueToTree(scene());
        var args=p("surfaceId",id,"cabinetTypeId",typeId,"rows",2,"cols",2,"mountType","FLOOR");rejected("surface.toScreen",args);
        args.put("discardProjectors",true);call("surface.toScreen",args);var screen=screen(id);assertEquals(ScreenMountType.FLOOR,screen.getMountType());assertEquals(0x112233,screen.getMaskColorA());assertEquals(3,screen.getMaskHeightMultiplier());assertEquals("Keep note",screen.getNotes());assertTrue(scene().getProjectionSurfaces().isEmpty());assertEquals(id,scene().getCanvases().get(0).getPlacements().get(0).getScreenId());undo();assertEquals(before,ApiJson.MAPPER.valueToTree(scene()));
    }
    @Test void deleteCleansAllTargetReferencesAndUndoRestoresThem() {
        String id=create("Delete");place(id);var before=ApiJson.MAPPER.valueToTree(scene());
        rejected("surface.delete",p("surfaceIds",List.of(id,"missing")));call("surface.delete",p("surfaceIds",List.of(id)));
        assertTrue(scene().getProjectionSurfaces().isEmpty());assertTrue(scene().getCanvases().get(0).getPlacements().isEmpty());assertTrue(scene().getStageVizLayouts().get(0).getPlacements().isEmpty());assertTrue(scene().getContentMappings().get(0).getRects().isEmpty(),"Deleted targets must not remain in mapping rectangles");
        undo();assertEquals(before,ApiJson.MAPPER.valueToTree(scene()));assertEquals(selected,model.getCurrentScreen().getId());
    }
    @Test void ledDeletionAlsoCleansStageAndMappingReferencesAndUndoRestoresThem() {
        place(screenId);var before=ApiJson.MAPPER.valueToTree(scene());call("screen.delete",p("screenId",screenId));
        assertTrue(scene().getCanvases().get(0).getPlacements().isEmpty());assertTrue(scene().getStageVizLayouts().get(0).getPlacements().isEmpty());assertTrue(scene().getContentMappings().get(0).getRects().isEmpty());
        undo();assertEquals(before,ApiJson.MAPPER.valueToTree(scene()));
    }
}
