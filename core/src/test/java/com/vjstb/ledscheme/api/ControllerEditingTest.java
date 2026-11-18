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

class ControllerEditingTest {
    @TempDir Path dir;
    AppModel model;ApiRuntime api;String sceneId,a,b,selected,main,backup,third,flatId,smallId,singleId,modularId,cardId,mixedId;
    ApiCaller caller=new ApiCaller("engineer","test",EnumSet.of(ApiScope.READ,ApiScope.WRITE));
    @BeforeEach void setup() {
        model=new AppModel(new WorkspaceStore(dir.resolve("workspace.json").toFile()));api=new ApiRuntime(model,ExternalApi.defaultRegistry());
        api.onModelThread(()-> {
            model.selectProject(model.addProject("Project"));model.selectScene(model.addScene("Scene"));sceneId=model.getCurrentScene().getId();
            var type=new CabinetType();type.setName("Cabinet");type.setWidthMm(500);type.setHeightMm(500);type.setResolutionWidth(64);type.setResolutionHeight(64);model.addCabinetType(type);
            selected=model.addScreen("Selected",type.getId(),1,1,0,0).getId();a=model.addScreen("A",type.getId(),1,4,1000,0).getId();b=model.addScreen("B",type.getId(),1,4,4000,0).getId();
            flatId=model.addControllerPreset("Four ports","Test",4,1000,1,false,List.of()).getId();
            smallId=model.addControllerPreset("Two ports","Test",2,1000,1,false,List.of()).getId();
            singleId=model.addControllerPreset("One port","Test",1,1000,1,false,List.of()).getId();
            var card=new SchemaCard("Ethernet card",List.of(new CardPort("Ethernet",PortDirection.OUT,2)));cardId=card.getId();
            var modular=model.addControllerPreset("Modular","Test",0,1000,1,false,List.of(card));modular.setMaxOutputCards(2);modularId=modular.getId();
            var mixed=new SchemaCard("Mixed",List.of(new CardPort("HDMI",PortDirection.OUT,1),new CardPort("Ethernet",PortDirection.OUT,2)));
            mixedId=model.addControllerPreset("Mixed outputs","Test",0,1000,1,false,List.of(mixed)).getId();
            main=model.addControllerToScreen(screen(a),flatId,null).getId();backup=model.addControllerToScreen(screen(b),flatId,null).getId();third=model.addControllerToScreen(screen(b),flatId,null).getId();
            model.selectScreen(screen(selected));return null;
        });
    }
    Screen screen(String id){return model.getCurrentScene().getScreens().stream().filter(v->v.getId().equals(id)).findFirst().orElseThrow();}
    ObjectNode p(Object... pairs){var p=ApiJson.MAPPER.createObjectNode().put("sceneId",sceneId);for(int i=0;i<pairs.length;i+=2)p.set((String)pairs[i],ApiJson.MAPPER.valueToTree(pairs[i+1]));return p;}
    JsonNode call(String name,JsonNode p){return ApiJson.MAPPER.valueToTree(api.invoke(caller,name,p,null).result());}
    JsonNode get(String id){return call("controller.get",p("controllerId",id));}
    JsonNode chains(){return call("chains.get",p("mode","signal"));}
    JsonNode chain(int port,int... cols){var ids=Arrays.stream(cols).mapToObj(i->screen(a).cabinetAt(0,i).getId()).toList();return call("chains.create",p("mode","signal","unitIds",ids,"port",port));}
    void undo(){call("model.undo",ApiJson.MAPPER.createObjectNode());}
    void rejected(String op,JsonNode params) {var before=ApiJson.MAPPER.valueToTree(model.getCurrentScene());int depth=model.undoDepth();assertThrows(ApiException.class,()->call(op,params));assertEquals(before,ApiJson.MAPPER.valueToTree(model.getCurrentScene()));assertEquals(depth,model.undoDepth());assertEquals(selected,model.getCurrentScreen().getId());}

    @Test void assemblyHasTemplatesAndLimitsAndStrictlyRejectsPartialOrOverLimitBuilds() {
        var assembly=call("controller.assembly",ApiJson.MAPPER.createObjectNode().put("presetId",modularId));assertEquals(2,assembly.path("maxOutputCards").asInt());assertEquals(cardId,assembly.path("templates").get(0).path("id").asText());
        var added=call("controller.add",p("screenId",a,"presetId",modularId,"cardOrder",List.of(cardId,cardId)));var id=added.path("id").asText();var info=get(id);
        assertEquals(4,info.path("portCount").asInt());assertEquals(2,info.path("pools").size());assertEquals(2,info.path("cards").size());assertNotEquals(cardId,info.path("cards").get(0).path("id").asText());assertNotEquals(info.path("cards").get(0).path("id"),info.path("cards").get(1).path("id"));
        rejected("controller.add",p("screenId",a,"presetId",modularId,"cardOrder",List.of(cardId,"missing")));
        rejected("controller.add",p("screenId",a,"presetId",modularId,"cardOrder",List.of(cardId,cardId,cardId)));
        rejected("controller.add",p("screenId",a,"presetId",modularId,"cardOrder",List.of()));undo();assertEquals(3,model.controllersInScene(model.getCurrentScene()).size());
    }
    @Test void deletingAndReorderingControllersPreservesPhysicalWiringAndOneUndoAcrossScreens() {
        chain(1,0);chain(5,1);call("signal.portBackup.set",p("port",1,"backupPort",6));var before=chains();int depth=model.undoDepth();
        call("controller.delete",p("controllerId",main));assertEquals(depth+1,model.undoDepth());assertTrue(chains().get(0).path("port").isNull());assertEquals(2,chains().get(0).path("backupPort").asInt());assertEquals(1,chains().get(1).path("port").asInt());assertEquals(selected,model.getCurrentScreen().getId());
        undo();assertEquals(before,chains());assertEquals(a,get(main).path("screenId").asText());
        call("controller.reorder",p("controllerId",main));assertEquals(b,get(main).path("screenId").asText());assertEquals(9,chains().get(0).path("port").asInt());assertEquals(2,chains().get(0).path("backupPort").asInt());assertEquals(1,chains().get(1).path("port").asInt());
        undo();assertEquals(before,chains());assertEquals(a,get(main).path("screenId").asText());assertEquals(selected,model.getCurrentScreen().getId());
    }
    @Test void wholeControllerReservationAppliesToExistingAndFutureChainsAndRejectsResourceSharing() {
        chain(1,0);call("controller.backup.set",p("controllerId",main,"backupControllerId",backup));assertEquals(5,chains().get(0).path("backupPort").asInt());
        chain(2,1);assertEquals(6,chains().get(1).path("backupPort").asInt());assertTrue(get(backup).path("ports").get(3).path("reservedAsBackup").asBoolean());
        call("controller.backup.set",p("controllerId",main,"backupControllerId",backup));
        rejected("controller.backup.set",p("controllerId",third,"backupControllerId",backup));
        rejected("controller.backup.set",p("controllerId",backup,"backupControllerId",main));
        rejected("signal.portBackup.set",p("port",1,"backupPort",10));
        rejected("controller.cardBackup.set",p("controllerId",main,"poolIndex",0,"backupControllerId",third,"backupPoolIndex",0));
        rejected("controller.backup.set",p("controllerId",main,"backupControllerId",main));
        call("controller.backup.set",p("controllerId",main,"clear",true));assertTrue(chains().get(0).path("backupPort").isNull());assertTrue(chains().get(1).path("backupPort").isNull());undo();assertEquals(backup,get(main).path("backupControllerId").asText());
    }
    @Test void cardReservationSupportsTwoPoolsInOneControllerAndIdempotentAssignment() {
        String id=call("controller.add",p("screenId",b,"presetId",modularId,"cardOrder",List.of(cardId,cardId))).path("id").asText();var info=get(id);
        int first=info.path("pools").get(0).path("ports").get(0).asInt(),reserve=info.path("pools").get(1).path("ports").get(0).asInt();chain(first,0);
        var params=p("controllerId",id,"poolIndex",0,"backupControllerId",id,"backupPoolIndex",1);call("controller.cardBackup.set",params);assertEquals(reserve,chains().get(0).path("backupPort").asInt());
        call("controller.cardBackup.set",params);rejected("controller.cardBackup.set",p("controllerId",id,"poolIndex",1,"backupControllerId",id,"backupPoolIndex",0));
        rejected("controller.cardBackup.set",p("controllerId",id,"poolIndex",9,"backupControllerId",id,"backupPoolIndex",1));
        call("controller.cardBackup.set",p("controllerId",id,"poolIndex",0,"clear",true));assertTrue(chains().get(0).path("backupPort").isNull());undo();assertEquals(reserve,chains().get(0).path("backupPort").asInt());assertEquals(selected,model.getCurrentScreen().getId());
    }
    @Test void portReservationUpdatesAllSplitFragmentsAndClearDoesNotCreateSpuriousChains() {
        var route=chain(1,0,1);call("chains.split",p("mode","signal","chainId",route.path("id").asText(),"afterIndex",0));
        call("signal.portBackup.set",p("port",1,"backupPort",5));for(var c:chains())assertEquals(5,c.path("backupPort").asInt());
        rejected("signal.portBackup.set",p("port",2,"backupPort",5));rejected("signal.portBackup.set",p("port",5,"backupPort",1));
        chain(6,2);rejected("signal.portBackup.set",p("port",1,"backupPort",6));
        call("signal.portBackup.set",p("port",1,"clear",true));assertTrue(chains().get(0).path("backupPort").isNull());assertTrue(chains().get(1).path("backupPort").isNull());undo();assertEquals(5,chains().get(1).path("backupPort").asInt());
        int count=chains().size();call("signal.portBackup.set",p("port",4,"clear",true));assertEquals(count,chains().size());
        call("signal.portBackup.set",p("port",4,"backupPort",8));assertEquals(count+1,chains().size());assertEquals(0,chains().get(count).path("unitIds").size());
    }
    @Test void replacementPreviewIsReadOnlyAndReplacementCompactsPortsAndRequiresExplicitRouteLoss() {
        chain(1,0);chain(4,1);chain(5,2);call("signal.portBackup.set",p("port",1,"backupPort",6));var before=chains();int depth=model.undoDepth();
        var preview=call("controller.replacement.preview",p("controllerId",main,"presetId",smallId));assertTrue(preview.path("wiringProblem").isNull());assertEquals(depth,model.undoDepth());assertEquals(before,chains());
        var result=call("controller.replace",p("controllerId",main,"presetId",smallId));assertEquals(main,result.path("controller").path("id").asText());assertEquals(2,result.path("localPortMapping").path("4").asInt());assertTrue(result.path("deletedChainIds").isEmpty());
        assertEquals(2,chains().get(1).path("port").asInt());assertEquals(3,chains().get(2).path("port").asInt());assertEquals(4,chains().get(0).path("backupPort").asInt());undo();assertEquals(before,chains());
        assertFalse(call("controller.replacement.preview",p("controllerId",main,"presetId",singleId)).path("wiringProblem").isNull());
        rejected("controller.replace",p("controllerId",main,"presetId",singleId));
        var reset=call("controller.replace",p("controllerId",main,"presetId",singleId,"resetWiringIfShort",true));assertEquals(2,reset.path("deletedChainIds").size());assertEquals(1,chains().size());assertEquals(2,chains().get(0).path("port").asInt());undo();assertEquals(before,chains());
    }
    @Test void replacementReportsStructuralReservationsAndMixedOutputsRejectNonEthernetReserve() {
        call("controller.backup.set",p("controllerId",main,"backupControllerId",backup));var preview=call("controller.replacement.preview",p("controllerId",backup,"presetId",smallId));assertEquals("controller:"+main,preview.path("reservationsToClear").get(0).asText());
        rejected("controller.replace",p("controllerId",backup,"presetId",smallId));
        call("controller.backup.set",p("controllerId",main,"clear",true));call("controller.replace",p("controllerId",backup,"presetId",smallId));
        rejected("controller.backup.set",p("controllerId",main,"backupControllerId",backup));
        String mixed=call("controller.add",p("screenId",b,"presetId",mixedId)).path("id").asText();var info=get(mixed);assertEquals(2,info.path("ethernetPortCount").asInt());int hdmi=info.path("ports").get(0).path("port").asInt();
        assertFalse(info.path("ports").get(0).path("ethernet").asBoolean());rejected("signal.portBackup.set",p("port",1,"backupPort",hdmi));
        rejected("controller.delete",p("controllerId",main,"sceneId","other-scene"));
    }
    @Test void mixedOutputAssemblyNeverRoutesScreenChainsThroughHdmi() {
        for(String id:List.of(main,backup,third))call("controller.delete",p("controllerId",id));
        call("controller.add",p("screenId",a,"presetId",mixedId));
        rejected("chains.create",p("mode","signal","unitIds",List.of(screen(a).cabinetAt(0,0).getId()),"port",1));
        rejected("chains.auto",p("screenId",a,"mode","signal","maxCabinets",2,"ports",List.of(1,2)));
        call("chains.auto",p("screenId",a,"mode","signal","maxCabinets",2));
        assertEquals(2,chains().size());assertEquals(2,chains().get(0).path("port").asInt());assertEquals(3,chains().get(1).path("port").asInt());
    }
}
