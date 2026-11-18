package com.vjstb.ledscheme.api;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.vjstb.ledscheme.model.*;
import com.vjstb.ledscheme.service.AppModel;
import com.vjstb.ledscheme.store.WorkspaceStore;
import java.nio.file.Path;
import java.util.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.io.TempDir;
import static org.junit.jupiter.api.Assertions.*;

class TransportEditingTest {
    @TempDir Path dir;
    AppModel model;ApiRuntime api;Scene scene,second;CaseType box,wideGap;VehicleType van,small;Screen screen;
    ApiCaller caller=new ApiCaller("engineer","test",EnumSet.of(ApiScope.READ,ApiScope.WRITE));
    @BeforeEach void setup(){model=new AppModel(new WorkspaceStore(dir.resolve("workspace.json").toFile()));api=new ApiRuntime(model,ExternalApi.defaultRegistry());
        api.onModelThread(()->{model.selectProject(model.addProject("P"));model.selectScene(model.addScene("First"));scene=model.getCurrentScene();
            var ct=new CabinetType();ct.setName("Cabinet");ct.setWidthMm(500);ct.setHeightMm(500);ct.setResolutionWidth(100);ct.setResolutionHeight(100);model.addCabinetType(ct);screen=model.addScreen("Screen",ct.getId(),2,3,0,0);model.selectScreen(screen);
            second=model.addScene("Second");model.selectScene(second);model.addScreen("Other",ct.getId(),2,5,0,0);model.selectScene(scene);model.selectScreen(screen);
            box=new CaseType();box.setName("Cabinets");box.setLengthMm(800);box.setWidthMm(400);box.setHeightMm(400);box.setWeightKg(10);box.setMaxStackCount(4);box.setClearanceMm(0);box.setCarriesCabinets(true);box.setCabinetsPerCase(4);model.addCaseType(box);
            wideGap=new CaseType();wideGap.setName("Cable case");wideGap.setLengthMm(600);wideGap.setWidthMm(300);wideGap.setHeightMm(400);wideGap.setWeightKg(10);wideGap.setClearanceMm(200);model.addCaseType(wideGap);
            van=vehicle("Van",3000,1500,1800,10000);small=vehicle("Small",500,500,500,20);return null;});}
    VehicleType vehicle(String name,double l,double w,double h,double kg){var v=new VehicleType();v.setName(name);v.setCargoLengthMm(l);v.setCargoWidthMm(w);v.setCargoHeightMm(h);v.setPayloadKg(kg);return model.addVehicleType(v);}
    ObjectNode p(Object... kv){var p=ApiJson.MAPPER.createObjectNode().put("sceneId",scene.getId());for(int i=0;i<kv.length;i+=2)p.set((String)kv[i],ApiJson.MAPPER.valueToTree(kv[i+1]));return p;}
    JsonNode call(String op,JsonNode p){return ApiJson.MAPPER.valueToTree(api.invoke(caller,op,p,api.revision()).result());}
    JsonNode get(){return call("transport.get",p());}
    Map<String,Object> row(CaseType t,int count){return Map.of("caseTypeId",t.getId(),"count",count);}
    Map<String,Object> place(int count,double x,double y){return Map.of("caseTypeId",box.getId(),"stackCount",count,"xMm",x,"yMm",y,"note","case note");}
    Map<String,Object> section(VehicleType v,Map<String,Object>... placements){return Map.of("vehicleTypeId",v.getId(),"placements",List.of(placements));}
    void counts(int n){call("transport.counts.set",p("rows",List.of(row(box,n))));}
    void rejected(String op,ObjectNode params){var before=get();long revision=api.revision();assertThrows(ApiException.class,()->call(op,params));assertEquals(before,get());assertEquals(revision,api.revision());assertSame(scene,model.getCurrentScene());assertSame(screen,model.getCurrentScreen());}

    @Test void scopedCountsSuggestionsAndCalculationDoNotRecalculateSavedOverrides() {
        counts(7);assertEquals(2,get().path("suggestedCounts").path(box.getId()).asInt());assertEquals(7,get().path("counts").path(box.getId()).asInt());
        var project=call("transport.counts.set",p("scope","PROJECT","rows",List.of(Map.of("caseTypeId",box.getId(),"autoCount",true)),"rememberScope",true));assertEquals(4,project.path("counts").path(box.getId()).asInt());assertEquals("PROJECT",model.getCurrentProject().getVehicleCaseLastScope());
        var custom=call("transport.counts.set",p("scope","CUSTOM","sceneIds",List.of(second.getId()),"rows",List.of(Map.of("caseTypeId",box.getId(),"autoCount",true))));assertEquals(3,custom.path("counts").path(box.getId()).asInt());
        assertTrue(call("transport.get",p("scope","CUSTOM","sceneIds",List.of(scene.getId()))).path("counts").isEmpty());assertEquals(7,get().path("counts").path(box.getId()).asInt());
        long revision=api.revision();var calc=call("transport.calculate",p());assertTrue(calc.path("approximate").asBoolean());assertEquals(van.getId(),calc.path("recommendedVehicleTypeId").asText());assertEquals(revision,api.revision());
        rejected("transport.counts.set",p("rows",List.of(row(box,1),row(box,2))));rejected("transport.counts.set",p("scope","CUSTOM","sceneIds",List.of("missing"),"rows",List.of()));
        counts(0);assertTrue(call("transport.calculate",p()).path("recommendedVehicleTypeId").isNull());
    }
    @Test void typedPlanMovesStacksWithoutLosingUnitsAndLateErrorsAreAtomic() {
        counts(6);int undo=model.undoDepth();call("transport.plan.set",p("sections",List.of(section(van,place(4,0,0),place(2,1000,0)),section(van))));
        rejected("transport.stack.merge",p("sectionIndex",0,"placementIndex",1,"targetPlacementIndex",0));
        call("transport.stack.split",p("sectionIndex",0,"placementIndex",0,"count",2,"targetSectionIndex",1,"xMm",0,"yMm",0));assertEquals(6,get().path("placed").path(box.getId()).asInt());
        call("transport.stack.merge",p("sectionIndex",0,"placementIndex",1,"targetPlacementIndex",0));assertEquals(4,get().path("sections").get(0).path("placements").get(0).path("stackCount").asInt());
        call("transport.placements.move",p("sectionIndex",1,"placementIndex",0,"targetSectionIndex",0,"xMm",1000,"yMm",0));assertEquals(6,get().path("placed").path(box.getId()).asInt());assertTrue(get().path("checks").isEmpty());
        rejected("transport.sections.update",p("sectionIndex",0,"vehicleTypeId",small.getId()));
        rejected("transport.plan.set",p("sections",List.of(section(van,place(1,0,0)),Map.of("vehicleTypeId","missing","placements",List.of()))));
        assertEquals(undo,model.undoDepth());assertSame(screen,model.getCurrentScreen());
        call("transport.sections.reorder",p("sectionIndices",List.of(1,0)));assertTrue(get().path("sections").get(0).path("placements").isEmpty());
        call("transport.sections.delete",p("sectionIndex",1));assertEquals(6,get().path("remaining").path(box.getId()).asInt());
    }
    @Test void budgetGeometryHeightVerticalAndOverloadAreCheckedBeforeSave() {
        counts(4);call("transport.sections.add",p("vehicleTypeId",van.getId()));
        rejected("transport.placements.set",p("sectionIndex",0,"placements",List.of(place(1,0,0),place(1,10,10))));
        rejected("transport.placements.set",p("sectionIndex",0,"placements",List.of(place(5,0,0))));
        rejected("transport.placements.set",p("sectionIndex",0,"placements",List.of(place(1,2999,0))));
        rejected("transport.placements.set",p("sectionIndex",0,"placements",List.of(Map.of("caseTypeId",box.getId(),"vertical",true,"stackCount",2))));
        api.onModelThread(()->{van.setPayloadKg(20);return null;});
        rejected("transport.placements.set",p("sectionIndex",0,"placements",List.of(place(4,0,0))));
        var allowed=call("transport.placements.set",p("sectionIndex",0,"placements",List.of(place(4,0,0)),"allowOverload",true));assertEquals("payload_exceeded",allowed.path("checks").get(0).path("code").asText());
        call("transport.placements.set",p("sectionIndex",0,"placements",List.of()));assertTrue(get().path("checks").isEmpty());
    }
    @Test void revisionAndVisibleEditorGuardsPreventWrongIndexedTargetAndMcpAdvertisesRequirement() {
        counts(1);long revision=api.revision();
        assertEquals("revision_required",assertThrows(ApiException.class,()->api.invoke(caller,"transport.sections.add",p("vehicleTypeId",van.getId()),null)).code());
        call("transport.sections.add",p("vehicleTypeId",van.getId()));assertEquals("revision_conflict",assertThrows(ApiException.class,()->api.invoke(caller,"transport.sections.delete",p("sectionIndex",0),revision)).code());
        Runnable first=api.onModelThread(model::holdVehicleEditor),secondGuard=api.onModelThread(model::holdVehicleEditor);
        assertEquals("transport_busy",assertThrows(ApiException.class,()->call("transport.sections.delete",p("sectionIndex",0))).code());assertTrue(get().path("editorOpen").asBoolean());
        api.onModelThread(()->{first.run();first.run();return null;});assertTrue(get().path("editorOpen").asBoolean());api.onModelThread(()->{secondGuard.run();return null;});assertFalse(get().path("editorOpen").asBoolean());
        var request=ApiJson.MAPPER.createObjectNode().put("jsonrpc","2.0").put("id",1).put("method","tools/list");var tools=new McpHandler(api).handle(request,caller).path("result").path("tools");boolean found=false;for(var tool:tools)if(tool.path("name").asText().equals("transport_sections_delete")){assertTrue(tool.path("inputSchema").path("required").toString().contains("baseRevision"));found=true;}assertTrue(found);
        call("transport.sections.delete",p("sectionIndex",0));assertTrue(get().path("sections").isEmpty());
    }
    @Test void autoPackingUsesOtherVehiclesBudgetAndRequiresExplicitReplace() {
        counts(7);call("transport.plan.set",p("sections",List.of(section(van,place(2,0,0)),section(van))));
        var packed=call("transport.autoPlace",p("sectionIndex",1));assertEquals(7,packed.path("placed").path(box.getId()).asInt());assertEquals(0,packed.path("remaining").path(box.getId()).asInt());
        rejected("transport.autoPlace",p("sectionIndex",1));call("transport.autoPlace",p("sectionIndex",1,"replace",true,"preferVertical",true));
        var placements=get().path("sections").get(1).path("placements");for(var item:placements){assertTrue(item.path("vertical").asBoolean());assertEquals(1,item.path("stackCount").asInt());}
    }
    @Test void mixedClearancesNeverPlaceCasesCloserThanTheManualCollisionRule() {
        call("transport.counts.set",p("rows",List.of(row(box,1),row(wideGap,1))));call("transport.sections.add",p("vehicleTypeId",van.getId()));
        var packed=call("transport.autoPlace",p("sectionIndex",0));assertTrue(packed.path("checks").isEmpty());assertEquals(0,packed.path("remaining").path(wideGap.getId()).asInt());
        var placements=packed.path("sections").get(0).path("placements");assertTrue(placements.get(1).path("xMm").asDouble()-placements.get(0).path("xMm").asDouble()-800>=100);
    }
}
