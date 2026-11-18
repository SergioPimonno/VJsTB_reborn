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

class ManualChainEditingTest {
    @TempDir Path dir;
    AppModel model;ApiRuntime api;String sceneId,a,b,modular,selected,typeId,cardType,psuType;
    ApiCaller caller=new ApiCaller("engineer","test",EnumSet.of(ApiScope.READ,ApiScope.WRITE));
    @BeforeEach void setup() {
        model=new AppModel(new WorkspaceStore(dir.resolve("workspace.json").toFile()));api=new ApiRuntime(model,ExternalApi.defaultRegistry());
        api.onModelThread(()-> {
            model.selectProject(model.addProject("Project"));model.selectScene(model.addScene("Scene"));sceneId=model.getCurrentScene().getId();
            var type=new CabinetType();type.setName("Cabinet");type.setWidthMm(500);type.setHeightMm(500);type.setResolutionWidth(64);type.setResolutionHeight(64);type.setPowerConsumptionW(100);type.setPowerConnectorType(PowerConnectorType.POWERCON);model.addCabinetType(type);typeId=type.getId();
            selected=model.addScreen("Selected",typeId,1,1,0,0).getId();a=model.addScreen("A",typeId,1,2,1000,0).getId();b=model.addScreen("B",typeId,1,2,3000,0).getId();
            var module=new CabinetType();module.setName("Module");module.setWidthMm(250);module.setHeightMm(250);module.setResolutionWidth(32);module.setResolutionHeight(32);module.setPowerConsumptionW(20);module.setPowerConnectorType(PowerConnectorType.POWERCON);module.setReceiverCardSeparate(true);model.addCabinetType(module);
            modular=model.addScreen("Modules",module.getId(),2,4,5000,0).getId();
            var ct=new ReceiverCardType();ct.setName("Card");ct.setModuleOutputs(4);model.addReceiverCardType(ct);cardType=ct.getId();
            var ps=new PowerSupplyType();ps.setName("Supply");ps.setOutputs(4);ps.setCardOutput(true);ps.setRatedPowerW(300.0);model.addPowerSupplyType(ps);psuType=ps.getId();
            var controller=model.addControllerPreset("Controller","Test",4,1000,1,false,List.of());model.addControllerToScreen(screen(a),controller.getId(),null);model.selectScreen(screen(selected));return null;
        });
    }
    Screen screen(String id){return model.getCurrentScene().getScreens().stream().filter(s->s.getId().equals(id)).findFirst().orElseThrow();}
    String unit(String screen,int col){return screen(screen).cabinetAt(0,col).getId();}
    ObjectNode p(String mode,Object... pairs){var p=ApiJson.MAPPER.createObjectNode().put("sceneId",sceneId);if(mode!=null)p.put("mode",mode);for(int i=0;i<pairs.length;i+=2)p.set((String)pairs[i],ApiJson.MAPPER.valueToTree(pairs[i+1]));return p;}
    JsonNode call(String name,JsonNode p){return ApiJson.MAPPER.valueToTree(api.invoke(caller,name,p,null).result());}
    JsonNode get(String mode){return call("chains.get",p(mode));}
    void undo(){call("model.undo",ApiJson.MAPPER.createObjectNode());}
    void assignModules(){var rect=Map.of("row0",0,"col0",0,"row1",1,"col1",3);call("screen.receivers.assign",p("AUTO","screenId",modular,"receiverCardTypeId",cardType,"rect",rect,"width",2,"height",2));call("screen.powerSupplies.assign",p("AUTO","screenId",modular,"powerSupplyTypeId",psuType,"rect",rect,"maxWidth",2,"maxHeight",2));}
    JsonNode schema(String screen,String mode) {
        var sheet=call("schema.sheet.create",p(mode,"name",mode+screen)).path("sheet");
        return call("schema.node.create",p(null,"sheetId",sheet.path("id").asText(),"type","SCREEN","label",screen,"screenId",screen,"x",0,"y",0));
    }
    SchemaNode node(String id){return model.getCurrentScene().getSchemaNodes().stream().filter(n->n.getId().equals(id)).findFirst().orElseThrow();}

    @Test void crossScreenPowerRouteSynchronizesBothSchemasPhasesAndUndo() {
        String na=schema(a,"POWER").path("id").asText(),nb=schema(b,"POWER").path("id").asText();int depth=model.undoDepth();
        var created=call("chains.create",p("power","unitIds",List.of(unit(a,0),unit(b,1)),"phase",2));String id=created.path("id").asText();
        assertEquals(200,created.path("load").path("loadWatts").asDouble());assertFalse(created.path("load").path("overloaded").asBoolean());assertEquals(2,screen(a).cabinetAt(0,0).getPhase());assertEquals(2,screen(b).cabinetAt(0,1).getPhase());
        assertEquals(1,node(na).getPowerConnectors().stream().filter(CardPort::isAutoTracked).mapToInt(CardPort::getCount).sum());assertEquals(1,node(nb).getPowerConnectors().stream().filter(CardPort::isAutoTracked).mapToInt(CardPort::getCount).sum());
        assertEquals(depth+1,model.undoDepth());assertEquals(selected,model.getCurrentScreen().getId());
        var changed=call("chains.update",p("power","chainId",id,"unitIds",List.of(unit(b,0),unit(a,1)),"phase",3,"color",0x112233));assertEquals(id,changed.path("id").asText());assertEquals(3,screen(b).cabinetAt(0,0).getPhase());
        undo();assertEquals(created,get("power").get(0));undo();assertTrue(get("power").isEmpty());assertEquals(0,node(na).getPowerConnectors().stream().filter(CardPort::isAutoTracked).count());assertEquals(0,node(nb).getPowerConnectors().stream().filter(CardPort::isAutoTracked).count());
    }
    @Test void signalSplitMergePreservesRouteColorReserveAndIndependentUndo() {
        var created=call("chains.create",p("signal","unitIds",List.of(unit(a,0),unit(a,1),unit(b,0),unit(b,1)),"port",1));String id=created.path("id").asText();
        call("chains.update",p("signal","chainId",id,"color",0xabcdef));
        api.onModelThread(()->{model.setSignalBackupPortLink(1,2);return null;});JsonNode before=get("signal");
        var split=call("chains.split",p("signal","chainId",id,"afterIndex",1));assertEquals(2,split.size());for(var part:split){assertEquals(2,part.path("backupPort").asInt());assertEquals(0xabcdef,part.path("color").asInt());assertEquals(1,part.path("port").asInt());}
        var first=split.get(0).path("id").asText();var second=split.get(1).path("id").asText();var merged=call("chains.merge",p("signal","chainIds",List.of(first,second)));
        assertEquals(first,merged.path("id").asText());assertEquals(created.path("unitIds"),merged.path("unitIds"));assertEquals(2,merged.path("backupPort").asInt());undo();assertEquals(split,get("signal"));undo();assertEquals(before,get("signal"));
    }
    @Test void modularAutoWiringAndClearUseCardAndSupplyIdsAndRollbackLatePortFailure() {
        assignModules();var powerUnits=call("chains.units",p("power","screenId",modular));var signalUnits=call("chains.units",p("signal","screenId",modular));assertEquals(2,powerUnits.size());assertEquals(2,signalUnits.size());
        assertEquals("POWER_SUPPLY",powerUnits.get(0).path("kind").asText());assertEquals("RECEIVER_CARD",signalUnits.get(0).path("kind").asText());
        var power=call("chains.auto",p("power","screenId",modular,"maxCabinets",1));var signal=call("chains.auto",p("signal","screenId",modular,"maxCabinets",1));assertEquals(2,power.size());assertEquals(2,signal.size());
        assertEquals(300,power.get(0).path("load").asDouble());assertEquals(4096,signal.get(0).path("load").asDouble());
        JsonNode before=get("signal");int depth=model.undoDepth();
        assertEquals("not_enough_ports",assertThrows(ApiException.class,()->call("chains.auto",p("signal","screenId",modular,"replace",true,"maxCabinets",1,"ports",List.of(1)))).code());assertEquals(before,get("signal"));assertEquals(depth,model.undoDepth());
        assertEquals(2,call("chains.clear",p("signal","screenId",modular)).asInt());assertTrue(get("signal").isEmpty());undo();assertEquals(before,get("signal"));
        JsonNode powerBefore=get("power");assertEquals(2,call("chains.clear",p("power","screenId",modular)).asInt());assertTrue(get("power").isEmpty());undo();assertEquals(powerBefore,get("power"));assertEquals(selected,model.getCurrentScreen().getId());
    }
    @Test void manualOverloadRequiresExplicitAcknowledgementAndGrowthWarnsAgain() {
        api.onModelThread(()->{model.getWorkspace().cabinetTypeById(typeId).setPowerConsumptionW(100_000);return null;});
        var created=call("chains.create",p("power","unitIds",List.of(unit(a,0))));String id=created.path("id").asText();assertTrue(created.path("load").path("overloaded").asBoolean());assertTrue(created.path("load").path("blocksExport").asBoolean());
        var ack=call("chains.acknowledge",p("power","chainId",id,"acknowledged",true));assertFalse(ack.path("load").path("blocksExport").asBoolean());assertEquals(100_000,ack.path("acknowledgedOverloadWatts").asDouble());
        var enlarged=call("chains.update",p("power","chainId",id,"unitIds",List.of(unit(a,0),unit(a,1))));assertTrue(enlarged.path("load").path("blocksExport").asBoolean());undo();assertEquals(ack,get("power").get(0));
        call("chains.acknowledge",p("power","chainId",id,"acknowledged",false));assertTrue(get("power").get(0).path("load").path("blocksExport").asBoolean());undo();assertEquals(ack,get("power").get(0));
    }
    @Test void invalidRoutesPortsAndBatchDeletionLeaveNoPartialChanges() {
        var created=call("chains.create",p("signal","unitIds",List.of(unit(a,0)),"port",1));String id=created.path("id").asText();JsonNode before=get("signal");int depth=model.undoDepth();
        assertEquals("unit_busy",assertThrows(ApiException.class,()->call("chains.create",p("signal","unitIds",List.of(unit(a,0)),"port",2))).code());
        assertEquals("port_busy",assertThrows(ApiException.class,()->call("chains.create",p("signal","unitIds",List.of(unit(b,0)),"port",1))).code());
        assertEquals(404,assertThrows(ApiException.class,()->call("chains.create",p("signal","unitIds",List.of(unit(b,0)),"port",999))).status());
        assertEquals(404,assertThrows(ApiException.class,()->call("chains.create",p("power","unitIds",List.of(unit(modular,0))))).status());
        assertEquals(400,assertThrows(ApiException.class,()->call("chains.update",p("signal","chainId",id,"unitIds",List.of(unit(b,0),unit(b,0))))).status());
        assertEquals(404,assertThrows(ApiException.class,()->call("chains.delete",p("signal","chainIds",List.of(id,"missing")))).status());
        assertEquals(before,get("signal"));assertEquals(depth,model.undoDepth());assertEquals(selected,model.getCurrentScreen().getId());
        call("chains.delete",p("signal","chainIds",List.of(id)));assertTrue(get("signal").isEmpty());undo();assertEquals(before,get("signal"));
    }
    @Test void readDoesNotChangeRevisionAndDistinctPowerPhasesCannotMerge() {
        long rev=api.revision();call("chains.units",p("power"));get("signal");assertEquals(rev,api.revision());
        String first=call("chains.create",p("power","unitIds",List.of(unit(a,0)),"phase",1)).path("id").asText();
        String second=call("chains.create",p("power","unitIds",List.of(unit(b,0)),"phase",2)).path("id").asText();JsonNode before=get("power");
        assertEquals(400,assertThrows(ApiException.class,()->call("chains.merge",p("power","chainIds",List.of(first,second)))).status());assertEquals(before,get("power"));
        assertEquals(403,assertThrows(ApiException.class,()->api.invoke(new ApiCaller("reader","test",EnumSet.of(ApiScope.READ)),"chains.delete",p("power","chainIds",List.of(first)),null)).status());
        assertEquals(409,assertThrows(ApiException.class,()->api.invoke(caller,"chains.delete",p("power","chainIds",List.of(first)),api.revision()-1)).status());assertEquals(before,get("power"));
    }
}
