package com.vjstb.ledscheme.api;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.vjstb.ledscheme.model.*;
import com.vjstb.ledscheme.service.*;
import com.vjstb.ledscheme.store.WorkspaceStore;
import java.nio.file.Path;
import java.util.*;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import static org.junit.jupiter.api.Assertions.*;

class RoomEditingTest {
    @TempDir Path dir;
    AppModel model;ApiRuntime api;String sceneId,layoutId;Map<String,String> caseRef,rackRef,looseRef,tableRef,deckRef;
    ApiCaller caller=new ApiCaller("engineer","test",EnumSet.of(ApiScope.READ,ApiScope.WRITE));
    @BeforeEach void setup(){model=new AppModel(new WorkspaceStore(dir.resolve("workspace.json").toFile()));api=new ApiRuntime(model,ExternalApi.defaultRegistry());
        api.onModelThread(()->{model.selectProject(model.addProject("Project"));model.selectScene(model.addScene("Scene"));sceneId=model.getCurrentScene().getId();
            var box=new CaseType();box.setName("Rack 4U");box.setWidthMm(600);box.setLengthMm(700);box.setHeightMm(300);box.setWeightKg(10);var ph=new PhysicalSpec();ph.setRackUnits(4);ph.setDepthMm(500.0);box.setPhysical(ph);model.addCaseType(box);caseRef=ref("CASE",box.getId());
            var rack=new RoomEquipmentType();rack.setName("Rack unit");ph=new PhysicalSpec();ph.setFormFactor(PhysicalSpec.FormFactor.RACK);ph.setRackUnits(2);ph.setDepthMm(400.0);ph.setWeightKg(12.0);ph.setPowerW(200.0);ph.setWidthTwelfths(12);rack.setPhysical(ph);model.addRoomEquipmentType(rack);rackRef=ref("ROOM_EQUIPMENT",rack.getId());
            var loose=new RoomEquipmentType();loose.setName("Converter");ph=new PhysicalSpec();ph.setFormFactor(PhysicalSpec.FormFactor.LOOSE);ph.setWidthMm(100.0);ph.setDepthMm(80.0);ph.setHeightMm(30.0);loose.setPhysical(ph);model.addRoomEquipmentType(loose);looseRef=ref("ROOM_EQUIPMENT",loose.getId());
            tableRef=addFurniture("Table",RoomFurnitureType.Kind.FURNITURE,1600,800,750);deckRef=addFurniture("Deck",RoomFurnitureType.Kind.DECK,1000,1000,400);return null;});
        layoutId=call("room.create",p("name","Room")).path("layout").path("id").asText();}
    @AfterEach void flush(){if(model!=null)api.onModelThread(()->{model.flushPendingSave();return null;});}
    Map<String,String> ref(String kind,String id){return Map.of("kind",kind,"id",id);}
    Map<String,String> addFurniture(String name,RoomFurnitureType.Kind kind,double w,double d,double h){var f=new RoomFurnitureType();f.setName(name);f.setKind(kind);f.setRole(RoomFurnitureType.Role.TABLE);f.setWidthMm(w);f.setDepthMm(d);f.setHeightMm(h);model.addRoomFurnitureType(f);return ref("ROOM_FURNITURE",f.getId());}
    ObjectNode p(Object... pairs){var p=ApiJson.MAPPER.createObjectNode().put("sceneId",sceneId);if(layoutId!=null)p.put("layoutId",layoutId);for(int i=0;i<pairs.length;i+=2)p.set((String)pairs[i],ApiJson.MAPPER.valueToTree(pairs[i+1]));return p;}
    JsonNode call(String op,JsonNode p){return ApiJson.MAPPER.valueToTree(api.invoke(caller,op,p,null).result());}
    JsonNode get(){return call("room.get",p());}
    JsonNode state(){return get().path("layout");}
    void undo(){call("room.undo",p());}
    String add(Map<String,String> ref){return call("room.add",p("ref",ref)).path("action").path("selection").path("id").asText();}
    String segment(String tower){for(var t:state().path("towers"))if(t.path("id").asText().equals(tower))return t.path("segments").get(0).path("id").asText();throw new AssertionError("No tower");}
    void rejected(String op,JsonNode params){var before=get();long revision=api.revision();assertThrows(ApiException.class,()->call(op,params));assertEquals(before,get());assertEquals(revision,api.revision());assertNull(model.getCurrentScreen());}
    @Test void lifecycleCopiesAreIndependentAndRoomHistoryDoesNotConsumeSceneUndo() {
        String tower=add(caseRef);int sceneDepth=model.undoDepth();var before=state();call("room.update",p("roomWidthCm",1000,"roomDepthCm",800));assertEquals(sceneDepth,model.undoDepth());undo();assertEquals(before,state());call("room.redo",p());assertEquals(1000,state().path("roomWidthCm").asDouble());undo();
        String copy=call("room.duplicate",p("name","Copy")).path("layout").path("id").asText();call("room.tower.update",p("layoutId",copy,"towerId",tower,"name","Other","xCm",20,"yCm",30,"snap",false));assertEquals(before,state());
        call("room.rename",p("layoutId",copy,"name","Renamed"));call("room.delete",p("layoutId",copy));assertEquals(1,model.getCurrentScene().getControlRoomLayouts().size());assertEquals(sceneDepth,model.undoDepth());
        var query=ApiJson.MAPPER.createObjectNode().put("limit",2);var page=call("room.catalog",query);assertEquals(2,page.path("records").size());assertTrue(page.path("nextOffset").isNumber());long rev=api.revision();get();assertEquals(rev,api.revision());
    }
    @Test void exactSlotsDragInsertionCrossTowerMovesAndUndoPreservePhysicalItems() {
        String a=add(caseRef),b=add(caseRef),sa=segment(a),sb=segment(b);var args=p("towerId",a,"segmentId",sa,"ref",rackRef,"u0",0);
        assertTrue(call("room.rack.preview",args).path("ok").asBoolean());String first=call("room.rack.place",args).path("action").path("id").asText();assertFalse(call("room.rack.preview",args).path("ok").asBoolean());rejected("room.rack.place",args);
        var drag=p("towerId",a,"segmentId",sa,"ref",rackRef,"mode","DRAG","yRows",0,"relX",0.5);assertTrue(call("room.rack.preview",drag).path("insert").asBoolean());call("room.rack.place",drag);
        var before=state();var moved=call("room.rack.place",p("towerId",b,"segmentId",sb,"itemId",first,"u0",0));assertEquals(first,moved.path("action").path("id").asText());undo();assertEquals(before,state());
        assertEquals(2,state().path("towers").get(0).path("segments").get(0).path("items").size());assertEquals(400,get().path("calculation").path("totals").path("powerW").asDouble());
        rejected("room.rack.place",p("towerId",a,"segmentId",sa,"ref",rackRef,"u0",4));rejected("room.rack.place",p("towerId",a,"segmentId",sa,"ref",looseRef,"u0",0));
    }
    @Test void stackOrderSegmentTransferLiftAndDeleteRestoreAllContents() {
        String a=add(caseRef),b=add(caseRef);var one=call("room.stack.place",p("towerId",a,"ref",rackRef)).path("action");String stack=one.path("segId").asText(),first=one.path("id").asText();String second=call("room.stack.place",p("towerId",a,"segmentId",stack,"ref",looseRef,"posTop",0)).path("action").path("id").asText();
        var before=state();call("room.stack.reorder",p("towerId",a,"segmentId",stack,"itemIds",List.of(second,first)));undo();assertEquals(before,state());
        call("room.segment.move",p("towerId",a,"segmentId",stack,"targetTowerId",b,"posTop",0));String lifted=call("room.segment.lift",p("towerId",b,"segmentId",stack)).path("action").path("id").asText();assertEquals(3,state().path("towers").size());
        rejected("room.segment.delete",p("towerId",lifted,"segmentId",stack));call("room.segment.delete",p("towerId",lifted,"segmentId",stack,"discardItems",true));assertEquals(2,state().path("towers").size());undo();undo();undo();assertEquals(before,state());
        String extra=call("room.segment.add",p("towerId",a,"kind","STACK","posTop",0)).path("action").path("segmentId").asText();call("room.segment.delete",p("towerId",a,"segmentId",extra));undo();assertTrue(state().toString().contains(extra));
    }
    @Test void runAnchorsReverseAndRemovalKeepTheSamePhysicalPosition() {
        String run=call("room.run.create",p("kind","net","points",List.of(Map.of("x",0,"y",0),Map.of("x",100,"y",0)),"snap",false)).path("action").path("runId").asText();
        String item=call("room.add",p("ref",looseRef,"mode","BOX")).path("action").path("selection").path("id").asText();call("room.loose.update",p("looseId",item,"mode","RUN","runId",run,"sCm",25));var before=state();
        call("room.run.reverse",p("runId",run));assertEquals(75,state().path("loose").get(0).path("sCm").asDouble());call("room.remove",p("objectId",run));assertEquals("FREE",state().path("loose").get(0).path("mode").asText());assertEquals(25,state().path("loose").get(0).path("xCm").asDouble());undo();undo();assertEquals(before,state());
        rejected("room.loose.update",p("looseId",item,"mode","RUN","runId",run,"sCm",101));rejected("room.run.update",p("runId",run,"name","Partial","points",List.of(Map.of("x",0,"y",0))));
    }
    @Test void objectOverridesSupportAndLateFailureAreIsolatedFromLibraryAndOtherHistory() {
        String table=call("room.add",p("ref",tableRef,"mode","PLAN","xCm",400,"yCm",200)).path("action").path("selection").path("id").asText();String tower=add(caseRef);
        call("room.tower.update",p("towerId",tower,"xCm",400,"yCm",200,"snap",false));call("room.elevation.place",p("objectId",tower,"xCm",400,"bottomCm",75));assertEquals("ON",state().path("towers").get(0).path("lay").asText());
        var before=state();call("room.furniture.overrides",p("furnitureId",table,"widthCm",200,"name","Custom"));assertEquals(200,state().path("furniture").get(0).path("overrides").path("widthCm").asDouble());assertEquals(1600,model.getRoomFurnitureTypes().get(0).getWidthMm());
        call("room.furniture.overrides",p("furnitureId",table,"clear",List.of("name","widthCm")));assertFalse(state().path("furniture").get(0).path("overrides").hasNonNull("widthCm"));undo();undo();assertEquals(before,state());
        rejected("room.furniture.overrides",p("furnitureId",table,"name","Partial","widthCm",0));rejected("room.furniture.update",p("furnitureId",table,"xCm",100,"onTop",true));
        var h=model.roomHistory(model.getCurrentScene().getControlRoomLayouts().get(0));api.onModelThread(()->{h.beginLive();return null;});rejected("room.update",p("roomWidthCm",900));api.onModelThread(()->{h.endLive();return null;});
        var reader=new ApiCaller("reader","test",EnumSet.of(ApiScope.READ));assertEquals(403,assertThrows(ApiException.class,()->api.invoke(reader,"room.delete",p(),null)).status());assertEquals(409,assertThrows(ApiException.class,()->api.invoke(caller,"room.update",p("roomWidthCm",900),api.revision()-1)).status());
    }
}
