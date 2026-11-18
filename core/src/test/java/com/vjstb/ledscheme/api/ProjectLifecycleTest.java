package com.vjstb.ledscheme.api;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.vjstb.ledscheme.model.*;
import com.vjstb.ledscheme.service.AppModel;
import com.vjstb.ledscheme.store.WorkspaceStore;
import java.nio.file.Path;
import java.util.EnumSet;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import static org.junit.jupiter.api.Assertions.*;

/** An agent working in another project must not steal the engineer's selection or delete from the wrong owner. */
class ProjectLifecycleTest {
    @TempDir Path dir;
    AppModel model; ApiRuntime runtime; Project current,target;Scene selected;Screen selectedScreen;
    final ApiCaller writer=new ApiCaller("engineer","test",EnumSet.of(ApiScope.READ,ApiScope.WRITE));
    @BeforeEach void setup() throws Exception {
        model=new AppModel(new WorkspaceStore(dir.resolve("workspace.json").toFile()));
        runtime=new ApiRuntime(model,ExternalApi.defaultRegistry());current=ProjectDuplicateTest.fixture();
        runtime.onModelThread(()->{model.getProjects().add(current);target=model.addProject("Target");
            model.selectProject(current);selected=current.getScenes().get(0);model.selectScene(selected);
            selectedScreen=selected.getScreens().get(0);model.selectScreen(selectedScreen);model.updateScreenNotes(selectedScreen,"Keep my undo");return null;});
    }
    ObjectNode p(Object... values){ObjectNode p=ApiJson.MAPPER.createObjectNode();for(int i=0;i<values.length;i+=2)p.set((String)values[i],ApiJson.MAPPER.valueToTree(values[i+1]));return p;}
    JsonNode call(String name,JsonNode p){return ApiJson.MAPPER.valueToTree(runtime.invoke(writer,name,p,null).result());}
    void selectionUnchanged(int depth){assertSame(current,model.getCurrentProject());assertSame(selected,model.getCurrentScene());assertSame(selectedScreen,model.getCurrentScreen());assertEquals(depth,model.undoDepth());}

    @Test void explicitProjectCreationAndMetadataPreserveTheEngineersContext(){
        int depth=model.undoDepth();
        String first=call("scene.create",p("projectId",target.getId(),"name","First")).path("id").asText();
        String second=call("scene.create",p("projectId",target.getId(),"name","Second")).path("id").asText();
        call("project.update",p("projectId",target.getId(),"name","Agent project","description","Work notes"));
        call("scene.update",p("sceneId",second,"name","Front","orderIndex",0));
        JsonNode details=call("project.get",p("projectId",target.getId()));
        assertEquals("Agent project",details.path("name").asText());assertEquals("Work notes",details.path("description").asText());
        assertEquals(second,details.path("scenes").get(0).path("id").asText());assertEquals(first,details.path("scenes").get(1).path("id").asText());
        assertEquals(0,details.path("scenes").get(0).path("orderIndex").asInt());selectionUnchanged(depth);
        assertEquals(400,assertThrows(ApiException.class,()->call("scene.update",p("sceneId",first,"name","Must not leak","orderIndex",99))).status());
        assertEquals("First",target.getScenes().get(1).getName());selectionUnchanged(depth);
        call("project.update",p("projectId",target.getId(),"description",""));assertEquals("",target.getDescription());
    }

    @Test void copiesSceneIntoAnotherProjectWithFreshReferencesAndUnchangedSource(){
        int depth=model.undoDepth();JsonNode before=ApiJson.MAPPER.valueToTree(selected);
        JsonNode response=call("scene.duplicate",p("sceneId",selected.getId(),"targetProjectId",target.getId(),"name","Independent stage"));
        Scene copy=target.getScenes().get(0);assertEquals(copy.getId(),response.path("id").asText());
        assertNotEquals(selected.getId(),copy.getId());assertNotEquals(selectedScreen.getId(),copy.getScreens().get(0).getId());
        assertEquals(copy.getScreens().get(0).getId(),copy.getCanvases().get(0).getPlacements().get(0).getScreenId());
        assertEquals(copy.getSchemaNodes().get(0).getId(),copy.getNetworkManagerPlan().getDevices().get(0).getLinkedSchemaNodeId());
        copy.getContentMappings().clear();assertEquals(before,ApiJson.MAPPER.valueToTree(selected));selectionUnchanged(depth);
    }

    @Test void deletingOtherScenesAndProjectsLeavesCurrentUndoIntact(){
        int depth=model.undoDepth();String id=call("scene.create",p("projectId",target.getId(),"name","Temporary")).path("id").asText();
        target.getVehicleCaseCustomSceneIds().add(id);call("scene.delete",p("sceneId",id));
        assertTrue(target.getScenes().isEmpty());assertEquals(List.of(),target.getVehicleCaseCustomSceneIds());selectionUnchanged(depth);
        target.setCloudId("external-cloud-copy");call("project.delete",p("projectId",target.getId()));
        assertEquals(List.of(current),model.getProjects());assertEquals("external-cloud-copy",target.getCloudId());selectionUnchanged(depth);
        assertEquals(404,assertThrows(ApiException.class,()->call("project.delete",p("projectId",target.getId()))).status());
    }

    @Test void deletingCurrentSceneOrProjectClearsOnlyTheExpectedContext(){
        call("scene.delete",p("sceneId",selected.getId()));assertSame(current,model.getCurrentProject());
        assertNull(model.getCurrentScene());assertNull(model.getCurrentScreen());assertEquals(0,model.undoDepth());
        assertTrue(current.getVehicleCaseCustomSceneIds().isEmpty());
        call("project.delete",p("projectId",current.getId()));assertNull(model.getCurrentProject());assertEquals(List.of(target),model.getProjects());
    }
}
