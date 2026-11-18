package com.vjstb.ledscheme.api;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.vjstb.ledscheme.model.*;
import com.vjstb.ledscheme.service.*;
import com.vjstb.ledscheme.store.WorkspaceStore;
import java.awt.image.BufferedImage;
import java.nio.file.*;
import java.util.*;
import javax.imageio.ImageIO;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import static org.junit.jupiter.api.Assertions.*;

class ContentEditingTest {
    @TempDir Path dir;
    AppModel model;ApiRuntime api;String sceneId,screenId,surfaceId,canvasId;Path red,blue;
    ApiCaller caller=new ApiCaller("engineer","test",EnumSet.of(ApiScope.READ,ApiScope.WRITE));
    @BeforeEach void setup() throws Exception {
        red=image("red.png",0xffff0000);blue=image("blue.png",0xff0000ff);
        model=new AppModel(new WorkspaceStore(dir.resolve("workspace.json").toFile()));api=new ApiRuntime(model,ExternalApi.defaultRegistry());
        api.onModelThread(()-> {model.selectProject(model.addProject("Project"));model.selectScene(model.addScene("Scene"));sceneId=scene().getId();
            var type=new CabinetType();type.setWidthMm(500);type.setHeightMm(500);type.setResolutionWidth(16);type.setResolutionHeight(16);model.addCabinetType(type);
            screenId=model.addScreen("LED",type.getId(),1,1,0,0).getId();surfaceId=model.addProjectionSurface("Surface").getId();var canvas=model.addCanvas("Canvas",16,16);canvasId=canvas.getId();model.addScreenToCanvas(canvas,screenId,0,0);model.selectScreen(scene().getScreens().get(0));return null;});
    }
    Path image(String name,int color)throws Exception{var image=new BufferedImage(16,16,BufferedImage.TYPE_INT_ARGB);for(int y=0;y<16;y++)for(int x=0;x<16;x++)image.setRGB(x,y,color);var file=dir.resolve(name);ImageIO.write(image,"png",file.toFile());return file;}
    Scene scene(){return model.getCurrentScene();}
    ObjectNode p(Object... pairs){var p=ApiJson.MAPPER.createObjectNode().put("sceneId",sceneId);for(int i=0;i<pairs.length;i+=2)p.set((String)pairs[i],ApiJson.MAPPER.valueToTree(pairs[i+1]));return p;}
    JsonNode call(String op,JsonNode p){return ApiJson.MAPPER.valueToTree(api.invoke(caller,op,p,null).result());}
    String create(Path file){return call("content.layers.create",p("sourcePath",file.toString(),"canvasId",canvasId)).path("id").asText();}
    JsonNode layer(String id){return call("content.layers.get",p("layerId",id));}
    JsonNode mapping(String id){return call("mapping.get",p("mappingId",id));}
    void undo(){call("model.undo",ApiJson.MAPPER.createObjectNode());}
    void rejected(String op,JsonNode params){var before=ApiJson.MAPPER.valueToTree(scene());int depth=model.undoDepth();assertThrows(ApiException.class,()->call(op,params));assertEquals(before,ApiJson.MAPPER.valueToTree(scene()));assertEquals(depth,model.undoDepth());assertEquals(screenId,model.getCurrentScreen().getId());}
    int pixel(double time){return api.onModelThread(()->{var image=model.contentFrame(model.getCurrentScreen(),time,1);return image==null?0:image.getRGB(8,8);});}
    @Test void layerOrderTimelineOpacityAndUndoChangeActualPixels() {
        String a=create(red),b=create(blue);assertEquals(0xff0000ff,pixel(0));var before=layer(b);
        call("content.layers.update",p("layerId",b,"startSec",2,"durationSec",3,"trimInSec",0.5,"opacity",50,"loop",false,"fit","STRETCH"));
        assertEquals(0xffff0000,pixel(1));int composite=pixel(2);assertTrue(((composite>>16)&255)>=126&&((composite>>16)&255)<=128);assertTrue((composite&255)>=127&&(composite&255)<=129);assertEquals(0xffff0000,pixel(5));undo();assertEquals(before,layer(b));
        call("content.layers.reorder",p("layerIds",List.of(b,a)));assertEquals(0xffff0000,pixel(0));undo();assertEquals(0xff0000ff,pixel(0));
        call("content.layers.update",p("layerId",b,"visible",false));assertEquals(0xffff0000,pixel(0));undo();assertEquals(0xff0000ff,pixel(0));
        long revision=api.revision();int depth=model.undoDepth();call("content.layers.list",p());call("content.sources.formats",ApiJson.MAPPER.createObjectNode());assertEquals(revision,api.revision());assertEquals(depth,model.undoDepth());assertEquals(screenId,model.getCurrentScreen().getId());
    }
    @Test void sourcesDuplicatesDeletesAndInvalidLateFieldsAreAtomic()throws Exception {
        String id=create(red);var before=layer(id);String copy=call("content.layers.duplicate",p("layerId",id,"name","Copy")).path("id").asText();assertNotEquals(id,copy);
        call("content.layers.update",p("layerId",copy,"sourcePath",blue.toString()));assertEquals(before,layer(id));assertEquals(0xff0000ff,pixel(0));undo();assertEquals(0xffff0000,pixel(0));
        rejected("content.layers.update",p("layerId",id,"name","Partial","opacity",200));rejected("content.layers.update",p("layerId",id,"sourcePath","\\\\server\\share\\a.png"));rejected("content.layers.update",p("layerId",id,"sourcePath","relative.png"));
        var text=Files.writeString(dir.resolve("not-media.txt"),"fixture");rejected("content.layers.create",p("sourcePath",text.toString()));
        rejected("content.layers.create",p("sourcePath",red.toString(),"canvasId","missing"));rejected("content.layers.reorder",p("layerIds",List.of(id)));rejected("content.layers.delete",p("layerIds",List.of(id,"missing")));
        call("content.layers.delete",p("layerIds",List.of(id,copy)));assertEquals(0,pixel(0));assertTrue(Files.exists(red));undo();assertEquals(2,scene().getContentLayers().size());
        call("content.layers.update",p("layerId",id,"canvasId","","sourcePath",""));assertTrue(layer(id).path("checks").toString().contains("source_unassigned"));undo();assertEquals(before,layer(id));
    }
    @Test void mappingPresetsReferencesAndLifecycleRestoreDependentLayers() {
        String direct=call("mapping.create",p("name","Direct","mode","DIRECT")).path("id").asText();assertEquals(2,mapping(direct).path("rects").size());assertEquals("DIRECT",mapping(direct).path("type").asText());
        String feed=call("mapping.create",p("name","Feed","mode","FULL_FRAME")).path("id").asText();assertEquals(16,mapping(feed).path("widthPx").asInt());assertEquals(2,mapping(feed).path("rects").size());
        String layer=create(red);call("content.layers.update",p("layerId",layer,"projection","MAPPING","mappingId",feed));assertEquals(0xffff0000,pixel(0));var beforeMap=mapping(feed);var beforeLayer=layer(layer);
        call("mapping.update",p("mappingId",feed,"widthPx",3840,"heightPx",2160,"referenceId","file","name","Changed","type","DIRECT"));undo();assertEquals(beforeMap,mapping(feed));
        String copy=call("mapping.duplicate",p("mappingId",feed)).path("id").asText();call("mapping.rects.set",p("mappingId",copy,"rects",List.of()));assertEquals(beforeMap,mapping(feed));undo();
        call("mapping.delete",p("mappingId",feed));assertEquals(0,pixel(0));assertFalse(layer(layer).hasNonNull("mappingId"));undo();assertEquals(beforeMap,mapping(feed));assertEquals(beforeLayer,layer(layer));
        call("mapping.update",p("mappingId",feed,"referenceId",canvasId));assertEquals(canvasId,mapping(feed).path("referenceId").asText());call("mapping.update",p("mappingId",feed,"referenceId","auto"));assertFalse(mapping(feed).hasNonNull("referenceId"));
        rejected("mapping.update",p("mappingId",feed,"name","Partial","referenceId","missing"));
    }
    @Test void orderedRepeatedRectsTransformPixelsAndAllowExplicitOutOfFrameAreas()throws Exception {
        var image=new BufferedImage(16,16,BufferedImage.TYPE_INT_ARGB);for(int y=0;y<16;y++)for(int x=0;x<16;x++)image.setRGB(x,y,x<8?0xffff0000:0xff0000ff);var file=dir.resolve("halves.png");ImageIO.write(image,"png",file.toFile());
        String map=call("mapping.create",p("name","Cut","widthPx",16,"heightPx",16)).path("id").asText();String layer=create(file);call("content.layers.update",p("layerId",layer,"projection","MAPPING","mappingId",map,"fit","STRETCH"));
        call("mapping.rects.set",p("mappingId",map,"rects",List.of(Map.of("screenId",screenId,"x",0.5,"w",0.5,"rotation",90,"flipX",true))));assertEquals(0xff0000ff,pixel(0));var before=mapping(map);
        call("mapping.rects.set",p("mappingId",map,"rects",List.of(Map.of("screenId",screenId,"x",0.5,"w",0.5),Map.of("screenId",screenId,"x",0,"w",0.5))));assertEquals(0xffff0000,pixel(0));undo();assertEquals(before,mapping(map));
        call("mapping.rects.set",p("mappingId",map,"rects",List.of(Map.of("screenId",screenId,"x",-0.5,"w",2))));assertEquals("outside_frame",mapping(map).path("checks").get(0).path("code").asText());undo();
        rejected("mapping.rects.set",p("mappingId",map,"rects",List.of(Map.of("screenId",screenId),Map.of("screenId","missing"))));rejected("mapping.rects.set",p("mappingId",map,"rects",List.of(Map.of("screenId",screenId,"w",0))));rejected("mapping.rects.set",p("mappingId",map,"rects",List.of(Map.of("screenId",screenId,"rotation",45))));
    }
    @Test void sourceDiagnosticsAndBoundedPreviewPreserveModelAndRejectPartialResults()throws Exception {
        String id=create(red);var before=ApiJson.MAPPER.valueToTree(scene());int depth=model.undoDepth();long revision=api.revision();
        var source=call("content.source.get",p("layerId",id));assertEquals("OPEN",source.path("state").asText());assertEquals(16,source.path("width").asInt());
        var result=call("content.render",p("screenId",screenId,"maxWidth",32,"maxHeight",32));assertEquals(16,result.path("sourceWidth").asInt());assertEquals(0xffff0000,decode(result).getRGB(8,8));
        assertEquals(before,ApiJson.MAPPER.valueToTree(scene()));assertEquals(depth,model.undoDepth());assertEquals(revision,api.revision());assertEquals(screenId,model.getCurrentScreen().getId());
        call("content.layers.update",p("layerId",id,"projection","MASK"));var surface=call("content.render",p("screenId",surfaceId,"maxWidth",64,"maxHeight",32));assertTrue(surface.path("width").asInt()<=64);assertTrue(surface.path("height").asInt()<=32);assertEquals(0xffff0000,decode(surface).getRGB(16,16));undo();
        String empty=call("content.layers.create",p("sourcePath","")).path("id").asText();assertEquals("EMPTY",call("content.source.get",p("layerId",empty)).path("state").asText());assertEquals(0xffff0000,decode(call("content.render",p("screenId",screenId))).getRGB(8,8));
        Files.delete(red);assertEquals("ERROR",call("content.source.get",p("layerId",id)).path("state").asText());var ex=assertThrows(ApiException.class,()->call("content.render",p("screenId",screenId)));assertEquals(409,ex.status());assertEquals("content_source_unavailable",ex.code());
        call("content.layers.update",p("layerId",id,"visible",false));assertEquals(0,decode(call("content.render",p("screenId",screenId))).getRGB(8,8));
        rejected("content.render",p("screenId",screenId,"timeSec",-1));rejected("content.render",p("screenId",screenId,"maxWidth",99999));
    }
    BufferedImage decode(JsonNode image)throws Exception{return ImageIO.read(new java.io.ByteArrayInputStream(Base64.getDecoder().decode(image.path("data").asText())));}
    @Test void autoLayoutUsesRequestedTargetOrderAndSceneGuardAndRights() {
        String map=call("mapping.create",p("name","Grid")).path("id").asText();call("mapping.autoLayout",p("mappingId",map,"mode","ROW","screenIds",List.of(surfaceId,screenId)));var rects=mapping(map).path("rects");assertEquals(surfaceId,rects.get(0).path("screenId").asText());assertEquals(0.5,rects.get(1).path("x").asDouble());assertEquals(0.5,rects.get(1).path("w").asDouble());
        call("mapping.autoLayout",p("mappingId",map,"mode","COLUMN"));assertEquals(0.5,mapping(map).path("rects").get(1).path("y").asDouble());undo();assertEquals(rects,mapping(map).path("rects"));
        rejected("mapping.autoLayout",p("mappingId",map,"mode","GRID","screenIds",List.of(screenId,screenId)));var wrong=p("mappingId",map,"name","Wrong");wrong.put("sceneId","other");rejected("mapping.update",wrong);
        var reader=new ApiCaller("reader","test",EnumSet.of(ApiScope.READ));assertEquals(403,assertThrows(ApiException.class,()->api.invoke(reader,"mapping.delete",p("mappingId",map),null)).status());
        assertEquals(409,assertThrows(ApiException.class,()->api.invoke(caller,"mapping.delete",p("mappingId",map),api.revision()-1)).status());
    }
}
