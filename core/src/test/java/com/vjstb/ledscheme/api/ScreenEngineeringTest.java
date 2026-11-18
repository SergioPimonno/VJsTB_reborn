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

/** Setup editor parity: atomic multi-cell changes, electrical remapping, explicit targets and future-only defaults. */
class ScreenEngineeringTest {
    @TempDir Path dir;
    AppModel model; ApiRuntime api; String sceneId, selectedId, targetId; CabinetType base, alternate; EquipmentPreset controller;
    final ApiCaller writer=new ApiCaller("engineer","test",EnumSet.of(ApiScope.READ,ApiScope.WRITE));
    @BeforeEach void setup() {
        model=new AppModel(new WorkspaceStore(dir.resolve("workspace.json").toFile())); api=new ApiRuntime(model,ExternalApi.defaultRegistry());
        api.onModelThread(()-> {
            model.selectProject(model.addProject("Project")); model.selectScene(model.addScene("Scene")); sceneId=model.getCurrentScene().getId();
            base=type("Base"); alternate=type("Alternate"); alternate.setAllowedShapes(Set.of(CabinetShape.RECTANGLE,CabinetShape.TRIANGLE));
            model.addCabinetType(base); model.addCabinetType(alternate);
            controller=model.addControllerPreset("Controller","Synthetic",4,1000,1,false,List.of());
            Screen selected=model.addScreen("Engineer",base.getId(),1,1,0,0); selectedId=selected.getId();
            targetId=model.addScreen("Target",base.getId(),2,2,1500,200).getId(); model.selectScreen(selected); return null;
        });
    }
    CabinetType type(String name) {
        CabinetType t=new CabinetType();t.setName(name);t.setWidthMm(500);t.setHeightMm(500);t.setResolutionWidth(128);t.setResolutionHeight(128);
        t.setPowerConsumptionW(100);t.setPowerConnectorType(PowerConnectorType.POWERCON);return t;
    }
    ObjectNode p(Object... pairs) {ObjectNode p=ApiJson.MAPPER.createObjectNode().put("sceneId",sceneId);for(int i=0;i<pairs.length;i+=2)p.set((String)pairs[i],ApiJson.MAPPER.valueToTree(pairs[i+1]));return p;}
    JsonNode call(String op,JsonNode p) {return ApiJson.MAPPER.valueToTree(api.invoke(writer,op,p,null).result());}
    ObjectNode sp(Object... pairs) {return p(pairs).put("screenId",targetId);}
    JsonNode geometry() {return call("screen.cabinets.get",sp());}
    JsonNode settings() {return call("screen.settings.get",sp());}
    void undo() {call("model.undo",ApiJson.MAPPER.createObjectNode());}
    String cell(int index) {return geometry().path("cabinets").get(index).path("id").asText();}
    JsonNode edit(Object... pairs) {ObjectNode n=p(pairs);n.remove("sceneId");return n;}
    JsonNode state() {ObjectNode n=(ObjectNode)call("model.state",ApiJson.MAPPER.createObjectNode());n.remove("revision");return n;}

    @Test void settingsOnAnotherScreenAreAtomicUndoableAndDoNotNotifyTemporarySelection() {
        JsonNode before=settings();int depth=model.undoDepth();List<String> selections=new ArrayList<>();
        model.addListener(()->selections.add(model.getCurrentScreen().getId()));
        JsonNode updated=call("screen.settings.update",sp("notes","Engineer rule", "mountType","FLOOR","refreshRateHz",50,"colorBitDepth",10,"tagColor","BLUE"));
        assertEquals("FLOOR",updated.path("mountType").asText());assertEquals(50,updated.path("refreshRateHz").asInt());
        assertEquals(depth+1,model.undoDepth());assertEquals(selectedId,model.getCurrentScreen().getId());assertTrue(selections.stream().allMatch(selectedId::equals));
        undo();assertEquals(before,settings());JsonNode history=state();
        assertThrows(ApiException.class,()->call("screen.settings.update",sp("notes","must not leak","refreshRateHz",0)));
        assertEquals(before,settings());assertEquals(history,state());
        ApiCaller reader=new ApiCaller("reader","test",EnumSet.of(ApiScope.READ));
        assertEquals(403,assertThrows(ApiException.class,()->api.invoke(reader,"screen.settings.update",sp("notes","forbidden"),null)).status());
    }
    @Test void mixedCabinetsValidateWholeBatchAndUndoWiringRemovalAndGeometryTogether() {
        call("chains.auto",sp("mode","power"));JsonNode wires=call("screen.get",ApiJson.MAPPER.createObjectNode().put("screenId",targetId));
        JsonNode before=geometry();String id=cell(0);JsonNode history=state();
        assertThrows(ApiException.class,()->call("screen.cabinets.update",sp("edits",List.of(edit("cabinetId",id,"offsetXMm",30),edit("cabinetId",cell(1),"shape","TRIANGLE")))));
        assertEquals(before,geometry());assertEquals(history,state());
        call("screen.cabinets.update",sp("edits",List.of(edit("cabinetId",id,"cabinetTypeId",alternate.getId(),"shape","TRIANGLE","rotation",90,"offsetXMm",25,"hidden",true))));
        JsonNode changed=geometry().path("cabinets").get(0);assertTrue(changed.path("hidden").asBoolean());assertEquals("TRIANGLE",changed.path("shapeOverride").asText());
        assertEquals(selectedId,model.getCurrentScreen().getId());
        assertFalse(call("screen.get",ApiJson.MAPPER.createObjectNode().put("screenId",targetId)).path("cells").get(0).hasNonNull("powerChainId"));
        undo();assertEquals(before,geometry());assertEquals(wires,call("screen.get",ApiJson.MAPPER.createObjectNode().put("screenId",targetId)));
        call("screen.cabinets.update",sp("edits",List.of(edit("cabinetId",id,"cabinetTypeId",alternate.getId(),"shape","TRIANGLE","rotation",90,"offsetXMm",25))));
        call("screen.cabinets.align",sp());JsonNode aligned=geometry().path("cabinets").get(0);
        assertEquals(0,aligned.path("offsetXMm").asDouble());assertEquals(90,aligned.path("rotationOverride").asInt());assertEquals("TRIANGLE",aligned.path("shapeOverride").asText());
        call("screen.cabinets.update",sp("edits",List.of(edit("cabinetId",id,"resetType",true,"resetShape",true,"resetRotation",true))));
        JsonNode reset=geometry().path("cabinets").get(0);assertFalse(reset.has("cabinetTypeId"));assertFalse(reset.has("shapeOverride"));assertFalse(reset.has("rotationOverride"));
    }
    @Test void cellMovesAndNegativeAdditionsPreserveIdsAndWorldCoordinatesAndRejectHugeGrids() {
        String id=cell(0);JsonNode before=geometry(), history=state();
        assertEquals("cells_occupied",assertThrows(ApiException.class,()->call("screen.cabinets.move",sp("cabinetIds",List.of(id),"dRow",0,"dCol",1))).code());
        assertThrows(ApiException.class,()->call("screen.cabinets.move",sp("cabinetIds",List.of(id),"dRow",Integer.MAX_VALUE,"dCol",Integer.MIN_VALUE)));
        assertThrows(ApiException.class,()->call("screen.cabinets.add",sp("cells",List.of(Map.of("row",Integer.MIN_VALUE,"col",0)))));
        assertEquals(before,geometry());assertEquals(history,state());
        call("screen.cabinets.move",sp("cabinetIds",List.of(id),"dRow",0,"dCol",-1));
        assertTrue(geometry().path("cabinets").findValuesAsText("id").contains(id));assertEquals(selectedId,model.getCurrentScreen().getId());
        undo();assertEquals(before,geometry());
        call("screen.cabinets.add",sp("cells",List.of(Map.of("row",-1,"col",-2))));
        JsonNode grown=geometry();JsonNode original=null;
        for(JsonNode cab:grown.path("cabinets"))if(cab.path("id").asText().equals(id))original=cab;
        assertNotNull(original);assertEquals(1,original.path("row").asInt());assertEquals(2,original.path("col").asInt());
        assertEquals(before.path("posXMm").asDouble(),grown.path("posXMm").asDouble()+original.path("col").asInt()*500);
        assertEquals(before.path("posYMm").asDouble(),grown.path("posYMm").asDouble()+original.path("row").asInt()*500);
        undo();assertEquals(before,geometry());
    }
    @Test void groupsAndReorderKeepPhysicalControllerConnectionsAndUndoAsOneOperation() {
        call("controller.add",p("screenId",selectedId,"presetId",controller.getId()));call("controller.add",sp("presetId",controller.getId()));
        call("chains.auto",sp("mode","signal","ports",List.of(5)));
        var scene=model.getCurrentScene();var chain=scene.getSignalChains().get(0);var owner=model.controllerForPort(scene.getScreens().get(1),chain.getPortNumber());
        call("screen.reorder",p("screenIds",List.of(targetId),"beforeScreenId",selectedId));
        var reorderedChain=scene.getSignalChains().get(0);
        assertEquals(owner.getId(),model.controllerForPort(scene.getScreens().get(0),reorderedChain.getPortNumber()).getId());assertEquals(1,reorderedChain.getPortNumber());
        undo();assertEquals(selectedId,scene.getScreens().get(0).getId());assertEquals(5,scene.getSignalChains().get(0).getPortNumber());
        String group=call("screen.groups.create",p("screenIds",List.of(selectedId,targetId),"name","Stage")).get(0).path("id").asText();
        call("screen.groups.update",p("groupId",group,"name","Main stage","tagColor","GREEN","collapsed",true));
        assertTrue(call("screen.groups.list",p()).get(0).path("collapsed").asBoolean());
        assertTrue(scene.getScreens().stream().allMatch(s->s.getTagColor()==ScreenTagColor.GREEN));
        undo();assertEquals("Stage",call("screen.groups.list",p()).get(0).path("name").asText());
        call("screen.reorder",p("screenIds",List.of(targetId),"ungroup",true));assertNull(scene.getScreens().get(1).getGroupId());
        undo();assertEquals(2,call("screen.groups.list",p()).get(0).path("screenIds").size());
        call("screen.groups.dissolve",p("groupIds",List.of(group)));assertTrue(call("screen.groups.list",p()).isEmpty());
        assertEquals(2,scene.getScreens().size());undo();assertEquals(1,call("screen.groups.list",p()).size());
    }
    @Test void defaultsOnlyAffectFutureScreensAndExplicitCreationOverridesThem() {
        JsonNode old=settings(),history=state();
        call("scene.screenDefaults.update",p("cabinetTypeId",alternate.getId(),"mountType","FLOOR","refreshRateHz",50,"colorBitDepth",10,"tagColor","BLUE","structureTowerHeightMm",4000));
        assertEquals(old,settings());assertEquals(history,state());
        JsonNode defaults=call("scene.screenDefaults.get",p());
        assertThrows(ApiException.class,()->call("scene.screenDefaults.update",p("refreshRateHz",75,"structureFrameTypeId","missing")));
        assertThrows(ApiException.class,()->call("scene.screenDefaults.update",p("refreshRateHz",75,"resetFields",List.of("refreshRateHz"))));
        assertEquals(defaults,call("scene.screenDefaults.get",p()));
        String first=call("screen.create",p("name","From defaults","rows",1,"cols",1)).path("id").asText();
        assertEquals("FLOOR",call("screen.settings.get",p("screenId",first)).path("mountType").asText());
        assertEquals(50,call("screen.settings.get",p("screenId",first)).path("refreshRateHz").asInt());
        assertEquals(alternate.getId(),call("screen.cabinets.get",p("screenId",first)).path("cabinets").get(0).path("effectiveCabinetTypeId").asText());
        String explicit=call("screen.create",p("name","Explicit","rows",1,"cols",1,"cabinetTypeId",base.getId(),"mountType","RIGGED")).path("id").asText();
        assertEquals("RIGGED",call("screen.settings.get",p("screenId",explicit)).path("mountType").asText());
        call("scene.screenDefaults.update",p("resetFields",List.of("mountType","cabinetTypeId","refreshRateHz")));
        assertFalse(call("scene.screenDefaults.get",p()).has("refreshRateHz"));assertEquals(50,call("screen.settings.get",p("screenId",first)).path("refreshRateHz").asInt());
    }
    @Test void templateDuplicationAndArrangementAreExplicitAndUndoable() {
        call("screen.settings.update",sp("notes","Not part of a template","refreshRateHz",25));
        call("scene.screenDefaults.update",p("refreshRateHz",50));
        JsonNode oldGeometry=geometry();int depth=model.undoDepth();
        JsonNode duplicate=call("screen.duplicate",p("screenIds",List.of(targetId))).get(0);String id=duplicate.path("id").asText();
        assertNotEquals(targetId,id);assertEquals(50,call("screen.settings.get",p("screenId",id)).path("refreshRateHz").asInt());
        assertNotEquals("Not part of a template",call("screen.settings.get",p("screenId",id)).path("notes").asText());
        assertEquals(depth+1,model.undoDepth());undo();assertEquals(2,model.getCurrentScene().getScreens().size());
        call("screen.arrange",p());assertEquals(700,geometry().path("posXMm").asDouble());
        undo();assertEquals(oldGeometry,geometry());
    }
}
