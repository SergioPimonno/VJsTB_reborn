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
 @Test void floorGeometryReachesNativeRendererAndPngExport()throws Exception {
  AppModel m=new AppModel(new WorkspaceStore(dir.resolve("floor.json").toFile()));
  ApiSettings settings=new ApiSettings(dir.resolve("floor-api/config.json").toFile());settings.setExportDirectory(dir.resolve("floor-exports"));
  ApiRuntime r=new ApiRuntime(m,ExternalApi.defaultRegistry(),settings);ApiCaller caller=new ApiCaller("floor-test","test",EnumSet.allOf(ApiScope.class));
  r.onModelThread(()->{
   m.selectProject(m.addProject("Floor regression"));m.selectScene(m.addScene("Floor"));
   CabinetType t=new CabinetType();t.setName("Floor 500");t.setWidthMm(500);t.setHeightMm(500);t.setResolutionWidth(128);t.setResolutionHeight(128);m.addCabinetType(t);
   StructureFrameType f=new StructureFrameType();f.setName("950x500");f.setKind(StructureFrameType.Kind.FRAME);f.setHeightMm(950.0);f.setWidthMm(500.0);f.setDepthMm(51.0);m.addStructureFrameType(f);
   Screen screen=m.addScreen("Floor 2 x 1.5 m",t.getId(),3,4,0,0);screen.setMountType(ScreenMountType.FLOOR);screen.setStructureFrameTypeId(f.getId());
   m.applyPrerigLayout(List.of(screen));return null;
  });
  ObjectNode p=ApiJson.MAPPER.createObjectNode().put("sceneId",m.getCurrentScene().getId()).put("name","Stage");
  r.invoke(caller,"stage3d.create",p,r.revision());var layout=m.getCurrentScene().getStageVizLayouts().getFirst();
  var screen=m.getCurrentScene().getScreens().getFirst();layout.getPlacements().getFirst().setXMm(1000);
  var items=com.vjstb.ledscheme.ui.StageVizSceneItems.build(m,m.getCurrentScene(),layout,0,1024,1024);
  assertFalse(items.getFirst().solids.isEmpty());assertEquals(12,items.getFirst().cabinets.size());
  var camera=com.vjstb.ledscheme.service.stageviz.StageVizMath.lookAt("Floor",new double[]{1000,150,750},30,-25,4500);
  layout.setLastCamera(camera);
  p.remove("name");p.put("layoutId",layout.getId()).put("width",1000).put("height",700).put("content",false);
  try{
   ApiImage image=(ApiImage)r.invoke(caller,"stage3d.render",p,null).result();byte[] png=Base64.getDecoder().decode(image.data());
   assertTrue(png.length>10000);
   var pixels=javax.imageio.ImageIO.read(new java.io.ByteArrayInputStream(png));int teeth=0;
   for(int y=0;y<pixels.getHeight();y++)for(int x=0;x<pixels.getWidth();x++)if((pixels.getRGB(x,y)&0xffffff)==0xe8e4a0)teeth++;
   assertTrue(teeth>20,"physical floor fasteners must be visible, not only the ground grid and labels");
   if(System.getProperty("ave.gl.output")!=null){Path out=Path.of(System.getProperty("ave.gl.output"));Files.createDirectories(out);Files.write(out.resolve("floor-shared-3d.png"),png);}
   System.out.println("FLOOR_NATIVE_RENDER_OK "+png.length);
  }catch(ApiException e){assertEquals("render_unavailable",e.code());if(Boolean.getBoolean("ave.test.requireGl"))throw e;}
 }
}
