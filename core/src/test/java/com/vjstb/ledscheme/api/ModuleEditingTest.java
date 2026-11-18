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

class ModuleEditingTest {
    @TempDir Path dir;
    AppModel model;ApiRuntime api;String sceneId,target,selected,cardType,psuType,ordinaryType;
    ApiCaller caller=new ApiCaller("engineer","test",EnumSet.of(ApiScope.READ,ApiScope.WRITE));
    @BeforeEach void setup() {
        model=new AppModel(new WorkspaceStore(dir.resolve("workspace.json").toFile()));api=new ApiRuntime(model,ExternalApi.defaultRegistry());
        api.onModelThread(()-> {
            model.selectProject(model.addProject("Project"));model.selectScene(model.addScene("Stage"));sceneId=model.getCurrentScene().getId();
            var module=new CabinetType();module.setName("Module");module.setWidthMm(250);module.setHeightMm(250);module.setResolutionWidth(64);module.setResolutionHeight(64);module.setReceiverCardSeparate(true);model.addCabinetType(module);
            var ordinary=new CabinetType();ordinary.setName("Cabinet");ordinary.setWidthMm(250);ordinary.setHeightMm(250);model.addCabinetType(ordinary);ordinaryType=ordinary.getId();
            selected=model.addScreen("Engineer",module.getId(),1,1,0,0).getId();target=model.addScreen("Target",module.getId(),2,4,1000,0).getId();model.selectScreen(model.getCurrentScene().getScreens().get(0));
            var rc=new ReceiverCardType();rc.setName("Card8");rc.setModuleOutputs(8);model.addReceiverCardType(rc);cardType=rc.getId();
            var psu=new PowerSupplyType();psu.setName("PSU8");psu.setOutputs(8);psu.setCardOutput(true);model.addPowerSupplyType(psu);psuType=psu.getId();return null;
        });
    }
    Screen screen(){return model.getCurrentScene().getScreens().stream().filter(s->s.getId().equals(target)).findFirst().orElseThrow();}
    ObjectNode p(Object... pairs){var p=ApiJson.MAPPER.createObjectNode().put("sceneId",sceneId).put("screenId",target);for(int i=0;i<pairs.length;i+=2)p.set((String)pairs[i],ApiJson.MAPPER.valueToTree(pairs[i+1]));return p;}
    Object rect(int r0,int c0,int r1,int c1){return Map.of("row0",r0,"col0",c0,"row1",r1,"col1",c1);}
    JsonNode call(String name,JsonNode p){return ApiJson.MAPPER.valueToTree(api.invoke(caller,name,p,null).result());}
    JsonNode inspect(){return call("screen.modules.get",p());}
    void undo(){call("model.undo",ApiJson.MAPPER.createObjectNode());}
    JsonNode assignCard(){return call("screen.receivers.assign",p("receiverCardTypeId",cardType,"mode","MANUAL","rect",rect(0,0,1,3)));}
    String card(){return screen().getReceiverCards().get(0).getId();}

    @Test void autoAssignmentSkipsHiddenAndOrdinaryCellsAndReadDoesNotMutate() {
        api.onModelThread(()-> {screen().cabinetAt(0,0).setHidden(true);screen().cabinetAt(1,3).setCabinetTypeId(ordinaryType);return null;});
        JsonNode before=inspect();int depth=model.undoDepth();List<String> observed=new ArrayList<>();api.onModelThread(()->{model.addListener(()->observed.add(model.getCurrentScreen().getId()));return null;});
        var result=call("screen.receivers.assign",p("receiverCardTypeId",cardType,"mode","AUTO","rect",rect(1,3,0,0),"width",2,"height",2));
        assertEquals(2,result.path("report").path("createdIds").size());assertEquals(6,result.path("modules").path("modules").size());assertEquals(1,result.path("modules").path("ordinaryCabinetIds").size());
        assertTrue(result.path("modules").path("checks").path("receiversOk").asBoolean());assertEquals(depth+1,model.undoDepth());assertEquals(List.of(selected),observed);
        long revision=api.revision();var read=call("screen.modules.get",p("naming","BR_COLUMNS"));assertEquals(revision,api.revision());assertEquals("BR_COLUMNS",read.path("unitNumbering").asText());
        undo();assertEquals(before,inspect());assertEquals(selected,model.getCurrentScreen().getId());
    }
    @Test void replacementReportsOrphansDropsChainLinksAndUndoRestoresAll() {
        assignCard();String old=card();api.onModelThread(()->{model.getCurrentScene().getSignalChains().add(new SignalChain(1,false,List.of(old)));return null;});
        JsonNode before=inspect();int depth=model.undoDepth();
        var repeat=assignCard();assertTrue(repeat.path("report").path("noop").asBoolean());assertEquals(old,card());assertEquals(1,model.getCurrentScene().getSignalChains().size());undo();
        var replaced=call("screen.receivers.assign",p("receiverCardTypeId",cardType,"mode","MANUAL","rect",rect(0,0,0,1)));
        assertEquals(6,replaced.path("report").path("orphaned").asInt());assertEquals(old,replaced.path("report").path("removedIds").get(0).asText());assertTrue(model.getCurrentScene().getSignalChains().isEmpty());
        assertEquals(depth+1,model.undoDepth());undo();assertEquals(before,inspect());assertEquals(List.of(old),model.getCurrentScene().getSignalChains().get(0).getCabinetInstanceIds());
        call("screen.receivers.delete",p("cardIds",List.of(old)));assertTrue(screen().getReceiverCards().isEmpty());assertTrue(model.getCurrentScene().getSignalChains().isEmpty());undo();assertEquals(before,inspect());
    }
    @Test void manualOrderPlaceAndScreenPatternAreIndependentAndFullyUndoable() {
        assignCard();String card=card(),first=screen().cabinetAt(0,0).getId(),last=screen().cabinetAt(1,3).getId();JsonNode before=inspect();
        call("screen.modules.numbering.update",p("corner","BOTTOM_RIGHT","axis","COLUMNS","snake",true));assertEquals(last,inspect().path("receiverCards").get(0).path("orderedModuleIds").get(0).asText());
        call("screen.receivers.order",p("cardId",card,"mode","REPLACE","moduleIds",List.of(first)));
        assertEquals(7,inspect().path("receiverCards").get(0).path("check").path("unnumberedModuleIds").size());assertFalse(inspect().path("checks").path("receiversOk").asBoolean());
        call("screen.receivers.order",p("cardId",card,"mode","APPEND","moduleIds",List.of(last)));assertEquals(List.of(first,last),screen().receiverCardById(card).getManualPortOrder());
        call("screen.receivers.place",p("cardId",card,"moduleId",last));assertEquals(last,inspect().path("receiverCards").get(0).path("placeModuleId").asText());
        call("screen.receivers.place",p("cardId",card,"automatic",true));assertNull(screen().receiverCardById(card).getHostModuleId());undo();assertEquals(last,screen().receiverCardById(card).getHostModuleId());
        call("screen.receivers.order",p("cardId",card,"mode","TEMPLATE"));assertNull(screen().receiverCardById(card).getManualPortOrder());undo();
        for(int i=0;i<4;i++)undo();assertEquals(before,inspect());
        call("screen.receivers.order",p("cardId",card,"mode","REPLACE","moduleIds",List.of()));assertEquals(8,inspect().path("receiverCards").get(0).path("check").path("unnumberedModuleIds").size());
    }
    @Test void supplyAutoConstraintsAndDeletionRestoreAreasAndChains() {
        assignCard();JsonNode before=inspect();
        var result=call("screen.powerSupplies.assign",p("powerSupplyTypeId",psuType,"mode","AUTO","rect",rect(0,0,1,3),"maxWidth",2,"maxHeight",1));
        assertEquals(4,result.path("report").path("createdIds").size());assertEquals(2,result.path("report").path("autoWidth").asInt());assertEquals(1,result.path("report").path("autoHeight").asInt());
        assertTrue(result.path("modules").path("checks").path("powerSuppliesOk").asBoolean());assertEquals(1,screen().getPowerAutoAreas().size());
        var psu=screen().getPowerSupplies().get(0);String id=psu.getId(),host=psu.getModuleIds().get(1);JsonNode assigned=inspect();
        call("screen.powerSupplies.place",p("supplyId",id,"moduleId",host));assertEquals(host,screen().powerSupplyById(id).getHostModuleId());
        call("screen.powerSupplies.place",p("supplyId",id,"automatic",true));assertNull(screen().powerSupplyById(id).getHostModuleId());undo();undo();assertEquals(assigned,inspect());
        api.onModelThread(()->{model.getCurrentScene().getPowerChains().add(new PowerChain(2,List.of(id)));return null;});
        call("screen.powerSupplies.delete",p("supplyIds",List.of(id)));assertTrue(screen().getPowerAutoAreas().isEmpty());assertTrue(model.getCurrentScene().getPowerChains().isEmpty());
        undo();assertEquals(assigned,inspect());assertEquals(List.of(id),model.getCurrentScene().getPowerChains().get(0).getCabinetInstanceIds());undo();assertEquals(before,inspect());
    }
    @Test void manualOverloadAndAutoFallbackAreExplicitAndMissingLimitIsRejected() {
        assignCard();api.onModelThread(()->{var type=model.getWorkspace().powerSupplyTypeById(psuType);type.setOutputs(1);type.setCardOutput(false);return null;});
        var manual=call("screen.powerSupplies.assign",p("powerSupplyTypeId",psuType,"mode","MANUAL","rect",rect(0,0,1,3)));
        assertEquals(8,manual.path("modules").path("powerSupplies").get(0).path("over").asInt());undo();
        var auto=call("screen.powerSupplies.assign",p("powerSupplyTypeId",psuType,"mode","AUTO","rect",rect(0,0,1,3)));
        assertFalse(auto.path("report").path("autoOk").asBoolean());assertEquals(8,screen().getPowerSupplies().size());assertFalse(auto.path("modules").path("checks").path("powerSuppliesOk").asBoolean());undo();
        api.onModelThread(()->{model.getWorkspace().powerSupplyTypeById(psuType).setOutputs(null);return null;});JsonNode before=inspect();int depth=model.undoDepth();
        assertEquals(400,assertThrows(ApiException.class,()->call("screen.powerSupplies.assign",p("powerSupplyTypeId",psuType,"mode","AUTO","rect",rect(0,0,1,3)))).status());assertEquals(before,inspect());assertEquals(depth,model.undoDepth());
    }
    @Test void invalidInputsScopesAndRevisionCannotLeavePartialEditsOrChangeSelection() {
        assignCard();JsonNode before=inspect();int depth=model.undoDepth();String id=card();
        List<ObjectNode> invalid=List.of(p("cardId",id,"mode","REPLACE","moduleIds",List.of("foreign")),p("cardId",id,"mode","TEMPLATE","moduleIds",List.of()),
                p("cardId",id,"mode","REPLACE","moduleIds",List.of(screen().cabinetAt(0,0).getId(),screen().cabinetAt(0,0).getId())));
        for(var p:invalid)assertEquals(400,assertThrows(ApiException.class,()->call("screen.receivers.order",p)).status());
        assertEquals(404,assertThrows(ApiException.class,()->call("screen.receivers.delete",p("cardIds",List.of(id,"missing")))).status());
        assertEquals(400,assertThrows(ApiException.class,()->call("screen.receivers.assign",p("receiverCardTypeId",cardType,"mode","AUTO","rect",rect(0,0,1,3),"width",Integer.MAX_VALUE,"height",2))).status());
        var badRect=p("receiverCardTypeId",cardType,"mode","MANUAL","rect",Map.of("row0",0,"col0",0,"row1",1,"col1",3,"typo",true));
        assertEquals(400,assertThrows(ApiException.class,()->call("screen.receivers.assign",badRect)).status());
        assertEquals(403,assertThrows(ApiException.class,()->api.invoke(new ApiCaller("read","test",EnumSet.of(ApiScope.READ)),"screen.receivers.delete",p("cardIds",List.of(id)),null)).status());
        assertEquals(409,assertThrows(ApiException.class,()->api.invoke(caller,"screen.receivers.delete",p("cardIds",List.of(id)),api.revision()-1)).status());
        assertEquals(before,inspect());assertEquals(depth,model.undoDepth());assertEquals(selected,model.getCurrentScreen().getId());
    }
}
