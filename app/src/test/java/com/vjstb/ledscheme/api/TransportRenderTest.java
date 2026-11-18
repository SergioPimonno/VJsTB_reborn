package com.vjstb.ledscheme.api;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.vjstb.ledscheme.model.*;
import com.vjstb.ledscheme.service.AppModel;
import com.vjstb.ledscheme.store.WorkspaceStore;
import com.vjstb.ledscheme.ui.Palette;
import java.awt.Color;
import java.io.ByteArrayInputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;
import javax.imageio.ImageIO;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.io.TempDir;
import static org.junit.jupiter.api.Assertions.*;

class TransportRenderTest {
    @TempDir Path dir;
    AppModel model;ApiRuntime api;Scene scene;String caseId,vehicleId;
    ApiCaller full=new ApiCaller("engineer","test",EnumSet.allOf(ApiScope.class));
    ApiCaller reader=new ApiCaller("reader","test",EnumSet.of(ApiScope.READ));
    @BeforeEach void setup(){model=new AppModel(new WorkspaceStore(dir.resolve("workspace.json").toFile()));var settings=new ApiSettings(dir.resolve("api.json").toFile());settings.setExportDirectory(dir.resolve("exports"));api=new ApiRuntime(model,ExternalApi.defaultRegistry(),settings);
        api.onModelThread(()->{model.selectProject(model.addProject("P"));model.selectScene(model.addScene("S"));scene=model.getCurrentScene();var c=new CaseType();c.setName("Case");c.setLengthMm(1800);c.setWidthMm(500);c.setHeightMm(400);c.setClearanceMm(0);c.setMaxStackCount(3);c.setWeightKg(20);caseId=model.addCaseType(c).getId();var v=new VehicleType();v.setName("Van");v.setCargoLengthMm(3000);v.setCargoWidthMm(2000);v.setCargoHeightMm(2000);v.setPayloadKg(1000);vehicleId=model.addVehicleType(v).getId();return null;});
        call("transport.counts.set",p("rows",List.of(Map.of("caseTypeId",caseId,"count",2))));call("transport.plan.set",p("sections",List.of(Map.of("vehicleTypeId",vehicleId,"placements",List.of(Map.of("caseTypeId",caseId,"vertical",true))),Map.of("vehicleTypeId",vehicleId,"placements",List.of(Map.of("caseTypeId",caseId,"rotated",true,"note","Other"))))));}
    ObjectNode p(Object... kv){var p=ApiJson.MAPPER.createObjectNode().put("sceneId",scene.getId());for(int i=0;i<kv.length;i+=2)p.set((String)kv[i],ApiJson.MAPPER.valueToTree(kv[i+1]));return p;}
    Object call(String op,JsonNode p){return api.invoke(full,op,p,api.revision()).result();}
    @Test void boundedPreviewsKeepModelFilesPaletteAndHistoryUntouchedAndMcpUsesImage() throws Exception {
        var state=ApiJson.MAPPER.valueToTree(scene);long revision=api.revision();int undo=model.undoDepth();byte[] saved=Files.readAllBytes(dir.resolve("workspace.json"));Color bg=Palette.BG;
        for(String style:List.of("PRINT","SCREEN")){var image=(ApiImage)api.invoke(reader,"transport.render",p("sectionIndex",0,"style",style,"maxWidth",320,"maxHeight",240),null).result();var png=ImageIO.read(new ByteArrayInputStream(Base64.getDecoder().decode(image.data())));assertNotNull(png);assertTrue(png.getWidth()<=320&&png.getHeight()<=240);assertEquals(style.equals("PRINT")?Color.WHITE.getRGB():bg.getRGB(),png.getRGB(0,0));}
        var req=ApiJson.MAPPER.createObjectNode().put("jsonrpc","2.0").put("id",1).put("method","tools/call");req.putObject("params").put("name","transport_render").set("arguments",p("sectionIndex",1));var result=new McpHandler(api).handle(req,reader).path("result");assertFalse(result.path("isError").asBoolean());assertEquals("image",result.path("content").get(0).path("type").asText());
        assertSame(bg,Palette.BG);assertEquals(state,ApiJson.MAPPER.valueToTree(scene));assertEquals(revision,api.revision());assertEquals(undo,model.undoDepth());assertArrayEquals(saved,Files.readAllBytes(dir.resolve("workspace.json")));assertFalse(Files.exists(dir.resolve("exports")));
    }
    @Test void exportsAllOrSelectedMachinesAsRealBoundedPngWithManifest() throws Exception {
        var export=(ApiExports.Manifest)call("export.transport",p("maxWidth",640,"maxHeight",480));assertEquals(2,export.files().size());assertFalse(export.warnings().isEmpty());for(var file:export.files()){var image=ImageIO.read(Path.of(file.path()).toFile());assertTrue(image.getWidth()<=640&&image.getHeight()<=480);assertTrue(Path.of(file.path()).startsWith(dir.resolve("exports").toRealPath()));assertEquals(64,file.sha256().length());}
        var selected=(ApiExports.Manifest)call("export.transport",p("sectionIndices",List.of(1)));assertEquals(List.of("vehicle-2.png"),selected.files().stream().map(ApiExports.FileInfo::name).toList());assertNotEquals(export.directory(),selected.directory());
    }
    @Test void invalidInputsMissingReferencesAndScopeAreRejectedBeforeCreatingFiles() {
        assertEquals(403,assertThrows(ApiException.class,()->api.invoke(reader,"export.transport",p(),null)).status());
        for(var params:List.of(p("sectionIndices",List.of()),p("sectionIndices",List.of(0,0)),p("path","outside.png"),p("dpi",601)))assertEquals(400,assertThrows(ApiException.class,()->call("export.transport",params)).status());
        assertEquals(413,assertThrows(ApiException.class,()->call("export.transport",p("maxWidth",8192,"maxHeight",8192))).status());
        scene.getVehicleLoadPlan().getSections().get(1).getPlacements().getFirst().setCaseTypeId("missing");assertEquals("transport_reference_missing",assertThrows(ApiException.class,()->call("export.transport",p())).code());assertFalse(Files.exists(dir.resolve("exports")));
    }
}
