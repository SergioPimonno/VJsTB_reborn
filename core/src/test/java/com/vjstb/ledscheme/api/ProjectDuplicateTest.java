package com.vjstb.ledscheme.api;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.vjstb.ledscheme.model.*;
import com.vjstb.ledscheme.service.AppModel;
import com.vjstb.ledscheme.service.ProjectCopies;
import com.vjstb.ledscheme.store.WorkspaceStore;
import java.nio.file.Path;
import java.util.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import static org.junit.jupiter.api.Assertions.*;

/** API-001: a tester needs a truly independent working copy, including every v3 section, not empty scenes.
 * The fixture deliberately reuses an owned id as a library id and literal text to catch global string replacement. */
class ProjectDuplicateTest {
    @TempDir Path dir;
    static final ObjectMapper JSON = new ObjectMapper();
    final ApiCaller writer = new ApiCaller("engineer", "test", EnumSet.of(ApiScope.READ, ApiScope.WRITE));
    final ApiCaller reader = new ApiCaller("reader", "read", EnumSet.of(ApiScope.READ));

    static Project fixture() throws Exception {
        return JSON.readValue("""
            {"id":"project","name":"Original","description":"screen-a","cloudId":"cloud-original","cloudRevision":7,
             "vehicleCaseCountsProject":{"case-lib":4},"vehicleCaseCountsCustom":{"case-lib":2},
             "vehicleCaseCustomSceneIds":["scene"],"vehicleCaseLastScope":"CUSTOM",
             "scenes":[{"id":"scene","name":"Stage","timelineDurationSec":42,
               "screenGroups":[{"id":"group","name":"Group"}],
               "screens":[{"id":"screen-a","name":"Screen","cabinetTypeId":"screen-a","rows":1,"cols":2,
                 "groupId":"group","notes":"screen-a","maskMesh":true,"maskColorA":1122867,"maskColorB":4478310,
                 "structureFrameTypeId":"frame-lib","structureAttachRefId":"screen-b",
                 "cabinets":[{"id":"module-a","rowIndex":0,"colIndex":0},{"id":"module-b","rowIndex":0,"colIndex":1}],
                 "receiverCards":[{"id":"receiver","receiverCardTypeId":"receiver-lib","moduleIds":["module-a","module-b"],"manualPortOrder":["module-b","module-a"],"hostModuleId":"module-b"}],
                 "powerSupplies":[{"id":"psu","powerSupplyTypeId":"psu-lib","moduleIds":["module-a","module-b"],"hostModuleId":"module-a"}],
                 "controllers":[{"id":"controller-a","controllerTypeId":"equipment-lib","backupControllerId":"controller-b",
                   "cardBackupLinks":{"0":{"controllerId":"controller-b","poolIndex":1}},
                   "cards":[{"id":"controller-card","name":"Output","ports":[{"id":"controller-port","connectorType":"Ethernet","direction":"OUT"}]}]},
                   {"id":"controller-b","controllerTypeId":"equipment-lib","cards":[]}]},
                 {"id":"screen-b","name":"Side","cabinetTypeId":"screen-a","rows":0,"cols":0}],
               "powerChains":[{"id":"power","cabinetInstanceIds":["psu"]}],
               "signalChains":[{"id":"signal","cabinetInstanceIds":["receiver"],"portNumber":1}],
               "schemaSheets":[{"id":"sheet1","mode":"SIGNAL","name":"Main","orderIndex":0},
                               {"id":"sheet2","mode":"SIGNAL","name":"Extra","orderIndex":1}],
               "schemaNodes":[{"id":"node-a","sheetId":"sheet2","mode":"SIGNAL","type":"CONTROLLER","label":"screen-a","x":31,"y":47,
                   "controllerInstanceRefId":"controller-a","cards":[{"id":"schema-card","name":"Ports","ports":[{"id":"port","connectorType":"Ethernet","direction":"OUT"}]}],
                   "portPlacements":[{"portId":"port","side":"RIGHT","order":0.5}],"mergedBusPortIds":["port"],"busLabelOffsets":{"port":[3,4]}},
                 {"id":"node-b","sheetId":"sheet2","mode":"SIGNAL","type":"SCREEN","screenRefId":"screen-a"}],
               "schemaEdges":[{"id":"edge","sheetId":"sheet2","mode":"SIGNAL","fromNodeId":"node-a","toNodeId":"node-b","fromPortId":"port","toCabinetInstanceId":"module-a","label":"screen-a"}],
               "canvases":[{"id":"canvas","name":"Output","widthPx":1920,"heightPx":1080,"placements":[{"id":"placement","screenId":"screen-a","x":10,"y":20}]}],
               "surfaceGroups":[{"id":"surface-group","name":"Projections"}],
               "projectionSurfaces":[{"id":"surface","name":"Wall","groupId":"surface-group","projectors":[{"presetId":"projector-lib","lensCardId":"lens-lib"}]}],
               "stageVizLayouts":[{"id":"layout3d","name":"3D","placements":[{"screenId":"screen-a","xmm":123},{"screenId":"surface","zmm":999}],
                   "cameras":[{"id":"camera","name":"Front"}],"lastCamera":{"id":"camera","name":"Front"}}],
               "contentMappings":[{"id":"mapping","name":"Feed","referenceId":"canvas","rects":[{"screenId":"surface"},{"screenId":"screen-a"}]}],
               "contentLayers":[{"id":"layer","name":"Content","canvasId":"canvas","mappingId":"mapping","sourcePath":"screen-a","durationSec":8}],
               "controlRoomLayouts":[{"id":"room","name":"FOH","roomWidthCm":900,
                   "towers":[{"id":"tower","segments":[{"id":"segment","caseRef":{"kind":"CASE","id":"case-lib"},"items":[{"id":"item","ref":{"kind":"EQUIPMENT","id":"screen-a"}}]}]}],
                   "runs":[{"id":"run","name":"Back"}],"loose":[{"id":"loose","runId":"run","ref":{"kind":"ROOM_EQUIPMENT","id":"screen-a"}}],
                   "furniture":[{"id":"desk","ref":{"kind":"ROOM_FURNITURE","id":"desk-lib"}}]}],
               "vehicleCaseCounts":{"case-lib":2},"vehicleLoadPlan":{"sections":[{"vehicleTypeId":"truck-lib","placements":[{"caseTypeId":"case-lib","xmm":12}]}]},
               "networkManagerPlan":{"networks":[{"id":"network","name":"Control"}],
                 "devices":[{"id":"device-a","linkedSchemaNodeId":"node-a","deviceTypeId":"device-lib","attachments":[{"id":"attachment","networkId":"network","ipAddress":"192.0.2.1"}]},
                            {"id":"device-b","deviceTypeId":"device-lib"}],
                 "links":[{"id":"network-link","fromDeviceId":"device-a","toDeviceId":"device-b","label":"screen-a"}]},
               "screenDefaults":{"cabinetTypeId":"screen-a","riggingHoistTypeId":"hoist-lib"},
               "projectors":[{"id":"old-projector"}]}]}
            """, Project.class);
    }

    @Test void remapsEveryDomainButKeepsLibraryIdsAndLiteralText() throws Exception {
        Project original = fixture(); JsonNode before = JSON.valueToTree(original);
        Project copy = ProjectCopies.copy(original, "Working copy");
        Scene a = original.getScenes().get(0), b = copy.getScenes().get(0);
        Screen screen = b.getScreens().get(0);
        assertNotEquals(original.getId(), copy.getId()); assertNotEquals(a.getId(), b.getId());
        assertNull(copy.getCloudId()); assertNull(copy.getCloudRevision());
        assertEquals(List.of(b.getId()), copy.getVehicleCaseCustomSceneIds());
        assertEquals(b.getScreenGroups().get(0).getId(), screen.getGroupId());
        assertEquals(b.getScreens().get(1).getId(), screen.getStructureAttachRefId());
        assertEquals("screen-a", screen.getCabinetTypeId()); assertEquals("screen-a", screen.getNotes());
        assertEquals("screen-a", b.getContentLayers().get(0).getSourcePath());
        assertEquals(screen.getCabinets().get(1).getId(), screen.getReceiverCards().get(0).getManualPortOrder().get(0));
        assertEquals(screen.getCabinets().get(1).getId(), screen.getReceiverCards().get(0).getHostModuleId());
        assertEquals(screen.getCabinets().get(0).getId(), screen.getPowerSupplies().get(0).getHostModuleId());
        assertEquals(screen.getPowerSupplies().get(0).getId(), b.getPowerChains().get(0).getCabinetInstanceIds().get(0));
        assertEquals(screen.getReceiverCards().get(0).getId(), b.getSignalChains().get(0).getCabinetInstanceIds().get(0));
        assertEquals(screen.getControllers().get(1).getId(), screen.getControllers().get(0).getBackupControllerId());
        assertEquals(screen.getControllers().get(1).getId(), screen.getControllers().get(0).getCardBackupLinks().get(0).getControllerId());
        SchemaNode node = b.getSchemaNodes().get(0); String port = node.getCards().get(0).getPorts().get(0).getId();
        assertEquals(screen.getControllers().get(0).getId(), node.getControllerInstanceRefId());
        assertEquals(port, node.getPortPlacements().get(0).getPortId());
        assertEquals(List.of(port), node.getMergedBusPortIds()); assertArrayEquals(new double[]{3,4}, node.getBusLabelOffsets().get(port));
        assertEquals(port, b.getSchemaEdges().get(0).getFromPortId());
        assertEquals(node.getId(), b.getSchemaEdges().get(0).getFromNodeId());
        assertEquals(screen.getCabinets().get(0).getId(), b.getSchemaEdges().get(0).getToCabinetInstanceId());
        assertEquals(b.getSchemaSheets().get(1).getId(), node.getSheetId());
        assertEquals(31, node.getX()); assertEquals(47, node.getY());
        assertEquals(screen.getId(), b.getCanvases().get(0).getPlacements().get(0).getScreenId());
        assertEquals(b.getCanvases().get(0).getId(), b.getContentMappings().get(0).getReferenceId());
        assertEquals(b.getContentMappings().get(0).getId(), b.getContentLayers().get(0).getMappingId());
        assertEquals(b.getProjectionSurfaces().get(0).getId(), b.getContentMappings().get(0).getRects().get(0).getScreenId());
        assertEquals(b.getProjectionSurfaces().get(0).getId(), b.getStageVizLayouts().get(0).getPlacements().get(1).getScreenId());
        assertEquals(b.getSurfaceGroups().get(0).getId(), b.getProjectionSurfaces().get(0).getGroupId());
        var room = b.getControlRoomLayouts().get(0);
        assertEquals(room.getRuns().get(0).getId(), room.getLoose().get(0).getRunId());
        assertEquals("screen-a", room.getLoose().get(0).getRef().getId());
        assertEquals("case-lib", room.getTowers().get(0).getSegments().get(0).getCaseRef().getId());
        var network = b.getNetworkManagerPlan();
        assertEquals(network.getNetworks().get(0).getId(), network.getDevices().get(0).getAttachments().get(0).getNetworkId());
        assertEquals(node.getId(), network.getDevices().get(0).getLinkedSchemaNodeId());
        assertEquals(network.getDevices().get(0).getId(), network.getLinks().get(0).getFromDeviceId());
        assertEquals(before, JSON.valueToTree(original));

        // Compare every persisted property, not just the explicitly asserted references. Normalize new ids by
        // matching owned objects at the same JSON locations, independent of the production reference allowlist.
        ObjectNode copied = JSON.valueToTree(copy); Map<String,String> reverse = new HashMap<>();
        gatherReverse(before, copied, reverse); reverseIds(copied, reverse);
        for (String field : List.of("name","createdAt","updatedAt","cloudId","cloudRevision")) copied.set(field, before.get(field));
        assertEquals(before, copied, "No unrelated field or section may be lost while copying");
    }

    @Test void apiCopyPreservesSelectionUndoAndPersistsIndependently() throws Exception {
        WorkspaceStore store = new WorkspaceStore(dir.resolve("workspace.json").toFile());
        AppModel m = new AppModel(store); ApiRuntime r = new ApiRuntime(m, ExternalApi.defaultRegistry());
        Project p = fixture();
        r.onModelThread(() -> { m.getProjects().add(p); m.selectProject(p); m.selectScene(p.getScenes().get(0));
            m.selectScreen(p.getScenes().get(0).getScreens().get(0)); m.updateScreenNotes(m.getCurrentScreen(), "Engineer note"); return null; });
        Scene selectedScene=m.getCurrentScene(); Screen selected=m.getCurrentScreen(); int undo=m.undoDepth();
        JsonNode before=JSON.valueToTree(p); long revision=r.revision();
        ObjectNode params=ApiJson.MAPPER.createObjectNode().put("projectId",p.getId()).put("name","Copy");
        assertEquals(403, assertThrows(ApiException.class,()->r.invoke(reader,"project.duplicate",params,null)).status());
        assertEquals(409, assertThrows(ApiException.class,()->r.invoke(writer,"project.duplicate",params,revision-1)).status());
        assertEquals(1,m.getProjects().size());
        JsonNode answer=ApiJson.MAPPER.valueToTree(r.invoke(writer,"project.duplicate",params,revision).result());
        Project copy=m.getProjects().stream().filter(v->v.getId().equals(answer.path("id").asText())).findFirst().orElseThrow();
        assertFalse(answer.path("current").asBoolean(true)); assertEquals(1,answer.path("sceneCount").asInt());
        assertSame(p,m.getCurrentProject());assertSame(selectedScene,m.getCurrentScene());assertSame(selected,m.getCurrentScreen());assertEquals(undo,m.undoDepth());
        assertEquals(before,JSON.valueToTree(p));assertTrue(r.revision()>revision);
        Workspace loaded=store.load();assertEquals(2,loaded.getProjects().size());
        Project restored=loaded.getProjects().stream().filter(v->v.getId().equals(copy.getId())).findFirst().orElseThrow();
        assertEquals(31,restored.getScenes().get(0).getSchemaNodes().get(0).getX());
        copy.getScenes().get(0).getScreens().get(0).getReceiverCards().get(0).getModuleIds().clear();
        copy.getScenes().get(0).getSchemaNodes().get(0).getBusLabelOffsets().values().iterator().next()[0]=999;
        assertEquals(before,JSON.valueToTree(p));
        r.onModelThread(()->{m.deleteProject(copy);return null;});assertEquals(before,JSON.valueToTree(p));
    }

    @Test void invalidNameDoesNotAppendPartialCopy() throws Exception {
        AppModel m=new AppModel(new WorkspaceStore(dir.resolve("workspace.json").toFile()));
        ApiRuntime r=new ApiRuntime(m,ExternalApi.defaultRegistry()); Project p=fixture();m.getProjects().add(p);
        ObjectNode params=ApiJson.MAPPER.createObjectNode().put("projectId",p.getId()).put("name","x".repeat(201));
        assertEquals(400,assertThrows(ApiException.class,()->r.invoke(writer,"project.duplicate",params,null)).status());
        assertEquals(1,m.getProjects().size());
    }

    static void gatherReverse(JsonNode original,JsonNode copy,Map<String,String> reverse) {
        if(original.isObject()) {if(original.hasNonNull("id")&&!original.path("id").equals(copy.path("id")))reverse.put(copy.path("id").asText(),original.path("id").asText());
            original.fields().forEachRemaining(e->gatherReverse(e.getValue(),copy.path(e.getKey()),reverse));}
        else if(original.isArray())for(int i=0;i<original.size();i++)gatherReverse(original.get(i),copy.path(i),reverse);
    }
    static void reverseIds(JsonNode node,Map<String,String> reverse) {
        if(node.isObject()) {ObjectNode obj=(ObjectNode)node;List<String> keys=new ArrayList<>();obj.fieldNames().forEachRemaining(keys::add);
            for(String key:keys){JsonNode v=obj.remove(key);if(v.isTextual())v=JSON.getNodeFactory().textNode(reverse.getOrDefault(v.asText(),v.asText()));else reverseIds(v,reverse);obj.set(reverse.getOrDefault(key,key),v);}}
        else if(node.isArray()){var a=(com.fasterxml.jackson.databind.node.ArrayNode)node;for(int i=0;i<a.size();i++){JsonNode v=a.get(i);if(v.isTextual())a.set(i,JSON.getNodeFactory().textNode(reverse.getOrDefault(v.asText(),v.asText())));else reverseIds(v,reverse);}}
    }
}
