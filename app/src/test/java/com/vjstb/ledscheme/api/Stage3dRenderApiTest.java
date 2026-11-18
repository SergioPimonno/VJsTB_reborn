package com.vjstb.ledscheme.api;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.vjstb.ledscheme.model.*;
import com.vjstb.ledscheme.service.AppModel;
import com.vjstb.ledscheme.store.WorkspaceStore;
import java.nio.file.*;
import java.util.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.io.TempDir;
import static org.junit.jupiter.api.Assertions.*;
class Stage3dRenderApiTest {
 @TempDir Path dir;
 @Test void nativeOffscreenFrameOrExplicitUnavailableNeverChangesSceneOrOpensWindow()throws Exception{
 AppModel m=new AppModel(new WorkspaceStore(dir.resolve("workspace.json").toFile()));ApiSettings settings=new ApiSettings(dir.resolve("api/config.json").toFile());settings.setExportDirectory(dir.resolve("exports"));ApiRuntime r=new ApiRuntime(m,ExternalApi.defaultRegistry(),settings);ApiCaller caller=new ApiCaller("3d-test","test",EnumSet.allOf(ApiScope.class));
 r.onModelThread(()->{m.selectProject(m.addProject("P"));m.selectScene(m.addScene("S"));CabinetType t=new CabinetType();t.setName("Tile");t.setDepthMm(100.0);m.addCabinetType(t);m.addScreen("Wall",t.getId(),4,8,0,0);return null;});
 ObjectNode p=ApiJson.MAPPER.createObjectNode().put("sceneId",m.getCurrentScene().getId()).put("name","Stage");r.invoke(caller,"stage3d.create",p,r.revision());String layout=m.getCurrentScene().getStageVizLayouts().get(0).getId();p.remove("name");p.put("layoutId",layout).put("width",640).put("height",360).put("content",false);
 String before=ApiJson.MAPPER.writeValueAsString(m.getProjects());int windows=java.awt.Window.getWindows().length;long rev=r.revision();
 try{ApiImage image=(ApiImage)r.invoke(caller,"stage3d.render",p,null).result();assertEquals(640,image.width());assertEquals(360,image.height());var pixels=javax.imageio.ImageIO.read(new java.io.ByteArrayInputStream(Base64.getDecoder().decode(image.data())));Set<Integer> colors=new HashSet<>();for(int y=0;y<360;y+=10)for(int x=0;x<640;x+=10)colors.add(pixels.getRGB(x,y));assertTrue(colors.size()>4,"frame must contain rendered geometry");
 JsonNode result=ApiJson.MAPPER.valueToTree(r.invoke(caller,"export.stage3d.png",p,null).result());assertTrue(Files.size(Path.of(result.path("files").get(0).path("path").asText()))>1000);System.out.println("NATIVE_OFFSCREEN_FRAME_OK 640x360");
 }catch(ApiException e){assertEquals(503,e.status());assertEquals("render_unavailable",e.code());if(Boolean.getBoolean("ave.test.requireGl"))throw e;System.out.println("NATIVE_OFFSCREEN_UNAVAILABLE "+e.getMessage());}
 assertEquals(before,ApiJson.MAPPER.writeValueAsString(m.getProjects()));assertEquals(rev,r.revision());assertEquals(windows,java.awt.Window.getWindows().length);
 }
}
