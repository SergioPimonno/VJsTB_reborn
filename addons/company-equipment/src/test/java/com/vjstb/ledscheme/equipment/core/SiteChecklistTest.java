package com.vjstb.ledscheme.equipment.core;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import java.nio.file.Path;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;
import static com.vjstb.ledscheme.equipment.EquipmentValues.*;
/** Conditional suggestions and imported warehouse labels must survive storage without becoming verified stock. */
class SiteChecklistTest {
    @TempDir Path directory;
    @Test void unknownAnswerCannotSilentlyOmitHangingEquipment()throws Exception{
        var c=SiteChecklist.parse(SiteChecklist.defaults());assertThrows(IllegalArgumentException.class,()->SiteChecklist.evaluate(c,Map.of()));
        var rows=SiteChecklist.evaluate(c,Map.of("hanging",true,"trusses",false,"outdoor",false));assertEquals(1,rows.size());assertEquals("screen_beams",rows.getFirst().id());assertNull(rows.getFirst().quantity());
    }
    @Test void unknownQuestionsAndDuplicateRuleIdsAreRejected(){
        var q=List.of(new SiteChecklist.Question("q","Question"));
        assertThrows(IllegalArgumentException.class,()->SiteChecklist.validate(new SiteChecklist.Config(1,q,List.of(new SiteChecklist.Rule("r","missing",true,"Item",1)))));
        var rule=new SiteChecklist.Rule("r","q",false,"Item",1);
        assertThrows(IllegalArgumentException.class,()->SiteChecklist.validate(new SiteChecklist.Config(1,q,List.of(rule,rule))));
    }
    @Test void catalogueWarehouseAndAnswersSurviveReopenButDifferentWarehouseHasUnknownStock(){
        var s=new EquipmentService(directory);
        var snapshot=s.call("equipment.catalog.import",object("mutationId",UUID.randomUUID().toString(),"profileId","test","source",object("name","a.xlsx","sheet","S","sha256","a".repeat(64)),"rows",List.of(object("sourceRow",2,"name","Beam","article","B","reportedWarehouse","Main","free",4))));
        var item=rows(s.call("equipment.search",object("snapshotId",snapshot.get("snapshotId"),"query","Beam")).get("items")).getFirst();
        assertEquals("Main",item.get("reportedWarehouse"));
        var draft=s.call("equipment.draft.create",object("mutationId",UUID.randomUUID().toString(),"snapshotId",snapshot.get("snapshotId"),"lines",List.of(object("lineId","L","text","Beam","quantity",2,"itemId",item.get("itemId"),"warehouseLabel","Other"))));
        s.call("equipment.draft.update",object("mutationId",UUID.randomUUID().toString(),"draftId",draft.get("draftId"),"draftRevision",draft.get("draftRevision"),"checklistAnswers",object("hanging",true)));
        var check=new EquipmentService(directory).call("equipment.draft.check",object("draftId",draft.get("draftId")));
        assertEquals(true,map(check.get("checklistAnswers")).get("hanging"));var line=rows(check.get("lines")).getFirst();assertEquals("Other",line.get("warehouseName"));assertNull(line.get("selectedQuantity"));assertEquals("unknown_stock",line.get("status"));
    }
}
