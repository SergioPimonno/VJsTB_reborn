package com.vjstb.ledscheme.addon;
import com.vjstb.ledscheme.service.AppModel;
import com.vjstb.ledscheme.store.WorkspaceStore;
import com.vjstb.ledscheme.model.Library;
import com.vjstb.ledscheme.sync.LibrarySyncClient;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import java.nio.file.Path;
import java.util.List;
import static org.junit.jupiter.api.Assertions.*;
/** The optional package must see server questionnaire changes, persisted values and deletion through the SDK. */
class EquipmentChecklistSyncTest {
    @TempDir Path dir;
    @Test void syncPersistsQuestionnaireAndDeletionRestoresFallback()throws Exception{
        var model=new AppModel(new WorkspaceStore(dir.resolve("workspace.json").toFile()));
        String json="{\"version\":1,\"questions\":[],\"rules\":[]}";
        model.applyLibrarySyncItems(List.of(new LibrarySyncClient.LibraryItemDto("global-equipment-checklist","EQUIPMENT_CHECKLIST","Checklist",json,1,false)));
        var host=new ModelAddonHost(model,dir);assertEquals(json,host.equipmentChecklistJson());
        var mapper=new ObjectMapper();assertEquals(json,mapper.readValue(mapper.writeValueAsString(model.getWorkspace().getLibrary()),Library.class).getEquipmentChecklistJson());
        model.applyLibrarySyncItems(List.of(new LibrarySyncClient.LibraryItemDto("global-equipment-checklist","EQUIPMENT_CHECKLIST","Checklist","{\"version\":2}",2,false)));
        assertEquals(json,host.equipmentChecklistJson());
        var summary=model.applyLibrarySyncItems(List.of(new LibrarySyncClient.LibraryItemDto("global-equipment-checklist","EQUIPMENT_CHECKLIST","Checklist",null,3,true)));
        assertNull(host.equipmentChecklistJson());assertEquals(1,summary.deleted());
    }
}
