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
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import static org.junit.jupiter.api.Assertions.*;

class LibraryWriteApiTest {
    @TempDir Path dir;
    AppModel model;ApiRuntime runtime;
    final ApiCaller writer=new ApiCaller("library-test","engineer",EnumSet.allOf(ApiScope.class));
    @BeforeEach void setup(){model=new AppModel(new WorkspaceStore(dir.resolve("workspace.json").toFile()));runtime=new ApiRuntime(model,ExternalApi.defaultRegistry());}
    ObjectNode json(String s){try{return (ObjectNode)ApiJson.MAPPER.readTree(s);}catch(Exception e){throw new AssertionError(e);}}
    JsonNode call(String op,JsonNode p){return ApiJson.MAPPER.valueToTree(runtime.invoke(writer,op,p,runtime.revision()).result());}
    JsonNode create(String category,ObjectNode fields){return call("library."+category+".create",ApiJson.MAPPER.createObjectNode().set("fields",fields)).path("record");}
    @ParameterizedTest @CsvSource({"cabinets","equipment","cables","powerConnectors","cableLengths","hoists","trusses","structureFrames","cases","vehicles","roomEquipment","roomFurniture","receiverCards","powerSupplies","networkDevices"})
    void allEditableCategoriesRoundTripCopyAndPersist(String category){
        ObjectNode fields=json("{}");String key=category.equals("cables")?"label":"name";fields.put(key,"Unique engineering "+category);
        if(category.equals("cases")){fields.put("lengthMm",600).put("widthMm",500).put("heightMm",800);}
        if(category.equals("vehicles")){fields.put("cargoLengthMm",6000).put("cargoWidthMm",2400).put("cargoHeightMm",2700).put("payloadKg",10000);}
        JsonNode made=create(category,fields);String id=made.path("id").asText();assertFalse(id.isBlank());
        ObjectNode edit=json("{}");edit.put(key,"Edited engineering "+category);
        JsonNode updated=call("library."+category+".update",json("{}").put("id",id).set("fields",edit)).path("record");assertEquals(id,updated.path("id").asText());assertEquals(edit.path(key),updated.path(key));
        JsonNode read=call("library.entries",json("{}").put("category",category).put("id",id)).path("records").get(0);assertEquals(updated,read);
        JsonNode copy=call("library."+category+".duplicate",json("{}").put("id",id).put("name","Copied engineering "+category)).path("record");assertNotEquals(id,copy.path("id").asText());
        runtime.onModelThread(()->{model.flushPendingSave();return null;});
        AppModel reopened=new AppModel(new WorkspaceStore(dir.resolve("workspace.json").toFile()));ApiRuntime r2=new ApiRuntime(reopened,ExternalApi.defaultRegistry());
        JsonNode disk=ApiJson.MAPPER.valueToTree(r2.invoke(writer,"library.entries",json("{}").put("category",category).put("id",id),null).result());assertEquals(updated,disk.path("records").get(0));
        call("library."+category+".delete",json("{}").put("id",id));
        assertEquals(404,assertThrows(ApiException.class,()->call("library."+category+".preview",json("{}").put("id",id))).status());
        assertEquals(copy,call("library."+category+".preview",json("{}").put("id",copy.path("id").asText())).path("record"));
    }
    @Test void cardsLoadoutAndPhysicalCopyHaveIndependentIdsAndReferences(){
        JsonNode made=create("equipment",json("{\"name\":\"Studio\",\"mode\":\"SIGNAL\",\"category\":\"SERVER\",\"cards\":[{\"name\":\"Output\",\"kind\":\"OUTPUT\",\"ports\":[{\"connectorType\":\"SDI\",\"direction\":\"OUT\",\"count\":4,\"role\":\"VIDEO\"}]}],\"powerConnectors\":[{\"connectorType\":\"PowerCON\",\"direction\":\"IN\"}],\"physical\":{\"widthMm\":440,\"heightMm\":88,\"depthMm\":600}}"));
        String id=made.path("id").asText(),cardId=made.path("cards").get(0).path("id").asText();ObjectNode edit=json("{}");edit.putArray("defaultCardTemplateIds").add(cardId).add(cardId);
        call("library.equipment.update",json("{}").put("id",id).set("fields",edit));
        JsonNode copy=call("library.equipment.duplicate",json("{}").put("id",id).put("name","Studio copy")).path("record");String newCard=copy.path("cards").get(0).path("id").asText();assertNotEquals(cardId,newCard);
        assertEquals(newCard,copy.path("defaultCardTemplateIds").get(0).asText());assertEquals(newCard,copy.path("defaultCardTemplateIds").get(1).asText());
        assertNotEquals(made.path("cards").get(0).path("ports").get(0).path("id"),copy.path("cards").get(0).path("ports").get(0).path("id"));
        assertEquals(made.path("physical"),copy.path("physical"));
        JsonNode before=call("library.equipment.preview",json("{}").put("id",id)).path("record");
        assertEquals(400,assertThrows(ApiException.class,()->call("library.equipment.update",json("{}").put("id",id).set("fields",json("{\"name\":\"Must not change\",\"defaultCardTemplateIds\":[\"missing\"]}")))).status());
        assertEquals(before,call("library.equipment.preview",json("{}").put("id",id)).path("record"));
        assertEquals(400,assertThrows(ApiException.class,()->create("equipment",json("{\"name\":\"Forged\",\"cards\":[{\"id\":\"forged\"}]}"))).status());
    }
    @Test void sharedRecordsPermissionsStaleRevisionAndUnknownFieldsAreProtected(){
        CabinetType shared=new CabinetType();shared.setName("Shared module");runtime.onModelThread(()->{model.getWorkspace().getSharedCabinetTypes().add(shared);return null;});
        ObjectNode p=json("{}").put("id",shared.getId()).set("fields",json("{\"name\":\"Attack\"}"));
        assertEquals(403,assertThrows(ApiException.class,()->call("library.cabinets.update",p)).status());
        JsonNode copied=call("library.cabinets.duplicate",json("{}").put("id",shared.getId()).put("name","Personal module")).path("record");assertNotEquals(shared.getId(),copied.path("id").asText());assertEquals("Shared module",shared.getName());
        long revision=runtime.revision();ObjectNode create=json("{\"fields\":{\"name\":\"Denied\"}}");
        assertEquals(400,assertThrows(ApiException.class,()->runtime.invoke(writer,"library.cabinets.create",create,null)).status());
        assertEquals(409,assertThrows(ApiException.class,()->runtime.invoke(writer,"library.cabinets.create",create,revision-1)).status());
        ApiCaller reader=new ApiCaller("reader","reader",EnumSet.of(ApiScope.READ));assertEquals(403,assertThrows(ApiException.class,()->runtime.invoke(reader,"library.cabinets.create",create,revision)).status());
        assertEquals(400,assertThrows(ApiException.class,()->create("cabinets",json("{\"name\":\"Denied\",\"id\":\"forged\"}"))).status());
        assertEquals(400,assertThrows(ApiException.class,()->create("equipment",json("{\"name\":\"Denied\",\"physical\":{\"secretField\":1}}"))).status());assertEquals(revision,runtime.revision());
    }
    @Test void changesWithGlobalEffectsRequireExplicitAcknowledgementAndPreserveSelection(){
        runtime.onModelThread(()->{model.selectProject(model.addProject("Current"));model.selectScene(model.addScene("Current scene"));return null;});Scene selected=model.getCurrentScene();int depth=model.undoDepth();
        JsonNode made=create("cabinets",json("{\"name\":\"Module\",\"receiverCardSeparate\":true}"));String id=made.path("id").asText();ObjectNode p=json("{}").put("id",id).set("fields",json("{\"receiverCardSeparate\":false}"));long rev=runtime.revision();
        assertTrue(call("library.cabinets.preview",p).path("requiresAcknowledgement").asBoolean());assertEquals(rev,runtime.revision());
        assertEquals("library_consequences",assertThrows(ApiException.class,()->call("library.cabinets.update",p)).code());
        assertTrue(call("library.cabinets.preview",json("{}").put("id",id)).path("record").path("receiverCardSeparate").asBoolean());
        assertFalse(call("library.cabinets.update",p.put("acknowledgeConsequences",true)).path("record").path("receiverCardSeparate").asBoolean());assertSame(selected,model.getCurrentScene());assertEquals(depth,model.undoDepth());
        JsonNode psu=create("powerSupplies",json("{\"name\":\"Supply\"}"));ObjectNode q=json("{}").put("id",psu.path("id").asText()).set("fields",json("{\"cardOutput\":true}"));assertTrue(call("library.powerSupplies.preview",q).path("requiresAcknowledgement").asBoolean());assertEquals("library_consequences",assertThrows(ApiException.class,()->call("library.powerSupplies.update",q)).code());
    }
    @Test void invalidDimensionsAndNullRequiredFieldsCannotPartiallyMutate(){
        JsonNode made=create("cabinets",json("{\"name\":\"Cabinet\",\"depthMm\":150}"));String id=made.path("id").asText();
        assertEquals(400,assertThrows(ApiException.class,()->call("library.cabinets.update",json("{}").put("id",id).set("fields",json("{\"name\":\"Wrong\",\"widthMm\":-1}")))).status());
        assertEquals(made,call("library.cabinets.preview",json("{}").put("id",id)).path("record"));
        assertFalse(call("library.cabinets.update",json("{}").put("id",id).set("fields",json("{\"depthMm\":null}"))).path("record").has("depthMm"));
        assertEquals(400,assertThrows(ApiException.class,()->call("library.cabinets.update",json("{}").put("id",id).set("fields",json("{\"widthMm\":null}")))).status());
    }

    @Test void referencedCabinetCannotBeDeletedAndPhysicalOverrideCanBeCleared(){
        JsonNode made=create("cabinets",json("{\"name\":\"Used\"}"));String id=made.path("id").asText();
        runtime.onModelThread(()->{model.selectProject(model.addProject("P"));model.selectScene(model.addScene("S"));model.addScreen("Wall",id,2,2,0,0);return null;});
        assertTrue(call("library.cabinets.preview",json("{}").put("id",id)).path("referenceCount").asInt()>0);
        assertEquals("library_in_use",assertThrows(ApiException.class,()->call("library.cabinets.delete",json("{}").put("id",id).put("acknowledgeReferences",true))).code());
        JsonNode device=create("roomEquipment",json("{\"name\":\"Rack unit\"}"));ObjectNode ref=json("{}").put("kind","ROOM_EQUIPMENT").put("id",device.path("id").asText());
        call("library.physical.set",ref.deepCopy().set("fields",json("{\"physical\":{\"widthMm\":440,\"heightMm\":44,\"depthMm\":600}}")));
        assertEquals(440,call("library.physical.get",ref).path("override").path("widthMm").asInt());
        call("library.physical.set",ref.deepCopy().set("fields",json("{\"physical\":null}")));assertTrue(call("library.physical.get",ref).path("override").isNull());
    }

    @Test void paletteAndInterfaceActionsMatchEngineerControls(){
        JsonNode cabinet=create("cabinets",json("{\"name\":\"Hidden personal\",\"visibleInPalette\":false}"));
        call("library.cabinets.palette.enableAll",json("{}"));assertTrue(model.getPaletteCabinetTypes().stream().anyMatch(t->t.getId().equals(cabinet.path("id").asText())));
        var type=model.getInterfaceTypes().get(0);String id=type.getId();ObjectNode params=json("{}").put("id",id).set("fields",json("{\"defaultRole\":\"SYNC\"}"));
        assertEquals("SYNC",call("library.interfaces.setDefaultRole",params).path("defaultRole").asText());
        call("library.interfaces.delete",json("{}").put("id",id));assertTrue(model.getInterfaceTypes().stream().noneMatch(t->t.getId().equals(id)));
    }
}
