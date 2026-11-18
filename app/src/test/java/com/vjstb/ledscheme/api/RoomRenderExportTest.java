package com.vjstb.ledscheme.api;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.vjstb.ledscheme.model.*;
import com.vjstb.ledscheme.service.AppModel;
import com.vjstb.ledscheme.store.WorkspaceStore;
import com.vjstb.ledscheme.ui.Palette;
import com.vjstb.ledscheme.ui.room.ControlRoomExporter;
import java.io.ByteArrayInputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;
import javax.imageio.ImageIO;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.io.TempDir;
import static org.junit.jupiter.api.Assertions.*;

class RoomRenderExportTest {
    @TempDir Path dir;
    AppModel model;ApiRuntime api;Scene scene;ControlRoomLayout layout;
    ApiCaller full=new ApiCaller("engineer","test",EnumSet.allOf(ApiScope.class));
    ApiCaller read=new ApiCaller("reader","test",EnumSet.of(ApiScope.READ));
    @BeforeEach void setup() {
        model=new AppModel(new WorkspaceStore(dir.resolve("workspace.json").toFile()));
        ApiSettings settings=new ApiSettings(dir.resolve("api.json").toFile());settings.setExportDirectory(dir.resolve("exports"));
        api=new ApiRuntime(model,ExternalApi.defaultRegistry(),settings);
        api.onModelThread(()->{
            model.selectProject(model.addProject("P"));model.selectScene(model.addScene("S"));scene=model.getCurrentScene();
            var box=new CaseType();box.setName("Rack case");box.setWidthMm(600);box.setLengthMm(700);box.setHeightMm(300);
            var ph=new PhysicalSpec();ph.setRackUnits(4);ph.setDepthMm(500.0);box.setPhysical(ph);model.addCaseType(box);
            layout=model.addControlRoomLayout("FOH");return null;
        });
        call("room.add",p("ref",Map.of("kind","CASE","id",model.getCaseTypes().getFirst().getId())));
        api.onModelThread(()->{model.flushPendingSave();return null;});
    }
    @AfterEach void flush(){api.onModelThread(()->{model.flushPendingSave();return null;});}
    ObjectNode p(Object... kv){var p=ApiJson.MAPPER.createObjectNode().put("sceneId",scene.getId()).put("layoutId",layout.getId());for(int i=0;i<kv.length;i+=2)p.set((String)kv[i],ApiJson.MAPPER.valueToTree(kv[i+1]));return p;}
    Object call(String op,JsonNode params){return api.invoke(full,op,params,null).result();}
    @Test void allFourViewsAreBoundedRealPngAndReadDoesNotTouchWorkspaceOrHistory() throws Exception {
        long revision=api.revision();var state=ApiJson.MAPPER.valueToTree(layout);int undo=model.undoDepth();boolean roomUndo=model.roomHistory(layout).canUndo();
        byte[] saved=Files.readAllBytes(dir.resolve("workspace.json"));var color=Palette.BG;
        for(String view:List.of("PLAN","ELEVATION","RACKS_FRONT","RACKS_TOP")){
            ApiImage image=(ApiImage)api.invoke(read,"room.render",p("view",view,"maxWidth",320,"maxHeight",240),null).result();
            var png=ImageIO.read(new ByteArrayInputStream(Base64.getDecoder().decode(image.data())));
            assertNotNull(png);assertEquals(image.width(),png.getWidth());assertTrue(png.getWidth()<=320&&png.getHeight()<=240);
            assertTrue(image.sourceWidth()>=png.getWidth());assertTrue(image.sourceHeight()>=png.getHeight());
            Set<Integer> colors=new HashSet<>();for(int y=0;y<png.getHeight();y+=3)for(int x=0;x<png.getWidth();x+=3)colors.add(png.getRGB(x,y));assertTrue(colors.size()>10,view);
        }
        assertTrue(ApiJson.MAPPER.valueToTree(call("room.spec",p())).path("text").asText().contains("Кофр 4U"));
        assertEquals(revision,api.revision());assertEquals(state,ApiJson.MAPPER.valueToTree(layout));assertEquals(undo,model.undoDepth());
        assertEquals(roomUndo,model.roomHistory(layout).canUndo());assertSame(color,Palette.BG);assertSame(scene,model.getCurrentScene());
        assertArrayEquals(saved,Files.readAllBytes(dir.resolve("workspace.json")));assertFalse(Files.exists(dir.resolve("exports")));
    }
    @Test void exportContainsFourPngAndSameSpecificationAndMcpReturnsNativeImage() throws Exception {
        var manifest=(ApiExports.Manifest)call("export.room",p("maxWidth",640,"maxHeight",480,"units","CM"));
        assertEquals(5,manifest.files().size());assertFalse(manifest.warnings().isEmpty());
        for(var file:manifest.files()){
            assertTrue(Path.of(file.path()).startsWith(dir.resolve("exports").toRealPath()));assertEquals(Files.size(Path.of(file.path())),file.bytes());assertEquals(64,file.sha256().length());
            if(file.name().endsWith(".png")){var image=ImageIO.read(Path.of(file.path()).toFile());assertTrue(image.getWidth()<=640&&image.getHeight()<=480);}
        }
        assertEquals(ApiJson.MAPPER.valueToTree(call("room.spec",p())).path("text").asText(),Files.readString(Path.of(manifest.directory()).resolve("specification.txt")));
        var onlyText=(ApiExports.Manifest)call("export.room",p("views",List.of()));assertEquals(1,onlyText.files().size());assertNotEquals(manifest.directory(),onlyText.directory());
        var request=ApiJson.MAPPER.createObjectNode().put("jsonrpc","2.0").put("id",1).put("method","tools/call");
        request.putObject("params").put("name","room_render").set("arguments",p("view","PLAN"));
        var result=new McpHandler(api).handle(request,read).path("result");assertFalse(result.path("isError").asBoolean());assertEquals("image",result.path("content").get(0).path("type").asText());
    }
    @Test void limitsEmptyViewsAndScopesFailBeforeCreatingFiles() {
        assertEquals(403,assertThrows(ApiException.class,()->api.invoke(read,"export.room",p(),null)).status());
        for(var params:List.of(p("path","outside.png"),p("views",List.of("PLAN","PLAN")),p("dpi",601),p("maxWidth",8193)))assertEquals(400,assertThrows(ApiException.class,()->call("export.room",params)).status());
        assertEquals(413,assertThrows(ApiException.class,()->call("export.room",p("maxWidth",8192,"maxHeight",8192))).status());
        layout.getTowers().clear();
        assertEquals("room_view_empty",assertThrows(ApiException.class,()->call("room.render",p("view","RACKS_FRONT"))).code());
        assertEquals(404,assertThrows(ApiException.class,()->call("room.render",p("view","PLAN","layoutId","missing"))).status());
        assertFalse(Files.exists(dir.resolve("exports")));
    }
    @Test void largeRoomAndLegacyLooseRecordAreReadWithoutMigration() {
        // A library change to a standalone device used to make setLayout() migrate it during export.
        api.onModelThread(()->{
            var device=new RoomEquipmentType();device.setName("Legacy console");var ph=new PhysicalSpec();ph.setFormFactor(PhysicalSpec.FormFactor.STANDALONE);ph.setWidthMm(1000.0);ph.setDepthMm(500.0);ph.setHeightMm(700.0);device.setPhysical(ph);model.addRoomEquipmentType(device);
            var item=new RoomLooseItem();item.setRef(new RoomLibRef(RoomLibRef.Kind.ROOM_EQUIPMENT,device.getId()));item.setXCm(100.0);item.setYCm(200.0);layout.getLoose().add(item);
            layout.setRoomWidthCm(6000);layout.setRoomDepthCm(6000);return null;
        });
        var before=ApiJson.MAPPER.valueToTree(layout);long revision=api.revision();
        var copy=model.snapshotForScene(scene);var copied=copy.getCurrentScene().getControlRoomLayouts().getFirst();
        assertEquals(1,com.vjstb.ledscheme.service.room.RoomEditor.promoteStandaloneLoose(copied,
                com.vjstb.ledscheme.service.room.RoomLibraryAdapter.of(copy)),"fixture exercises the migration formerly reached through setLayout");
        // Direct UI exporter also must be observational, including when given the live model.
        ControlRoomExporter.specText(model,layout);
        var image=(ApiImage)call("room.render",p("view","PLAN","maxWidth",64,"maxHeight",64));assertTrue(image.sourceWidth()>7000);assertTrue(image.width()<=64);
        assertEquals(before,ApiJson.MAPPER.valueToTree(layout));assertEquals(revision,api.revision());
    }
}
