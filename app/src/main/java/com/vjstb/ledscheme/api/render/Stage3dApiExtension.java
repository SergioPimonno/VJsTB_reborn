package com.vjstb.ledscheme.api.render;

import com.fasterxml.jackson.databind.JsonNode;
import com.vjstb.ledscheme.api.*;
import com.vjstb.ledscheme.api.ops.ContentPreviewOps;
import com.vjstb.ledscheme.model.*;
import com.vjstb.ledscheme.service.*;
import com.vjstb.ledscheme.service.content.ContentLibrary;
import com.vjstb.ledscheme.service.stageviz.StageVizMath;
import com.vjstb.ledscheme.ui.*;
import java.awt.image.BufferedImage;
import java.io.*;
import java.util.*;
import javax.imageio.ImageIO;

/** Offscreen GL only: a snapshot, private textures and context, no live view or timeline changes. */
public final class Stage3dApiExtension implements ApiExtension {
 @Override public void register(ApiRegistry r){for(boolean export:List.of(false,true))r.register(ApiOperation.op(export?"export.stage3d.png":"stage3d.render",export?ApiScope.EXPORT:ApiScope.READ)
  .module(Modules.SCENE_3D).title(export?"Экспорт 3D-кадра":"3D-кадр сцены")
  .description("Кадр штатного OpenGL-рендерера на отдельном снимке. sceneId/layoutId обязательны, cameraId необязателен: последний вид или кадрирование всех видимых объектов. width/height 64..3840, timeSec 0..3600; content задаёт контент вместо масок. Без окон, смены выбора/камеры/таймлайна. Нужен доступный OpenGL; 503 render_unavailable при отсутствии. Неготовый контент — 409. "+(export?"Новый PNG в разрешённой папке.":"HTTP ApiImage; MCP image, без файлов."))
  .params(ApiJson.object().string("sceneId","Сцена",true).string("layoutId","Раскладка",true).string("cameraId","Камера",false).integer("width","Ширина, стандарт 1600",false).integer("height","Высота, стандарт 900",false).bool("content","Контент, стандарт из раскладки",false).number("timeSec","Время, стандарт 0",false).build())
  .handler((c,p)->{AppModel copy=snapshot(c.model(),ApiJson.requireText(p,"sceneId"));StageVizLayout layout=layout(copy,ApiJson.requireText(p,"layoutId"));int w=side(p,"width",1600),h=side(p,"height",900);double time=p.path("timeSec").asDouble(0);if(time<0||time>3600)throw ApiException.badRequest("timeSec: 0..3600");boolean content=p.path("content").asBoolean(layout.isContentMode());ContentLibrary library=c.model().contentLibrary();var root=c.runtime().settings().exportDirectory();String camera=ApiJson.optText(p,"cameraId");
   return (ApiWork)()->{BufferedImage image=render(copy,layout,camera,content,time,w,h,library);return export?ApiExports.write(root,List.of(),dir->ImageIO.write(image,"png",ApiExports.file(dir,"stage3d.png").toFile())):encode(image);};}));}
 static AppModel snapshot(AppModel m,String id){for(Project p:m.getProjects())for(Scene s:p.getScenes())if(s.getId().equals(id))return m.snapshotForScene(s);throw ApiException.notFound("Нет сцены");}
 static StageVizLayout layout(AppModel m,String id){return m.getCurrentScene().getStageVizLayouts().stream().filter(l->l.getId().equals(id)).findFirst().orElseThrow(()->ApiException.notFound("Нет 3D-раскладки"));}
 static int side(JsonNode p,String key,int def){int n=p.path(key).asInt(def);if(n<64||n>3840)throw ApiException.badRequest(key+": 64..3840");return n;}
 static BufferedImage render(AppModel copy,StageVizLayout layout,String cameraId,boolean content,double time,int w,int h,ContentLibrary library)throws Exception {
  if(!Modules.isEnabled(Modules.SCENE_3D))throw new ApiException(404,"module_disabled","Модуль 3D выключен");
  if(content&&!Modules.isEnabled(Modules.CONTENT_PREVIEW))throw new ApiException(404,"module_disabled","Модуль контента выключен");
  layout.setContentMode(content);int textureSide=Math.max(32,Math.min(2048,(int)Math.sqrt(16000000.0/Math.max(1,layout.getPlacements().size()))));var items=StageVizSceneItems.build(copy,copy.getCurrentScene(),layout,time,textureSide,textureSide);
  if(items.stream().noneMatch(i->i.placement.isVisible()&&!i.cabinets.isEmpty()))throw new ApiException(409,"empty_geometry","Нет видимых объектов 3D");
  if(items.stream().mapToInt(i->i.cabinets.size()).sum()>100000)throw ApiException.badRequest("Не более 100000 кабинетов в кадре");
  if(content){var replaced=new ArrayList<StageViz3DPanel.Item>();for(var i:items){if(!i.placement.isVisible()){replaced.add(i);continue;}ApiImage a=ContentPreviewOps.render(copy,library,i.screenId,time,textureSide,textureSide);BufferedImage frame=ImageIO.read(new ByteArrayInputStream(Base64.getDecoder().decode(a.data())));BufferedImage black=StageVizTextures.contentOnBlack(frame,frame.getWidth(),frame.getHeight());replaced.add(new StageViz3DPanel.Item(i.screenId,i.name,i.subtitle,i.widthMm,i.heightMm,i.placement,i.cabinets,i.maskRectMm,i.maskOnMissingRectsMm,i.cabinetsTexture,()->black,i.ghost,i.solids));}items=replaced;}
  StageVizCamera camera=cameraId==null?layout.getLastCamera():layout.getCameras().stream().filter(c->c.getId().equals(cameraId)).findFirst().orElseThrow(()->ApiException.notFound("Нет камеры"));
  if(camera==null){List<double[][]> bounds=new ArrayList<>();for(var i:items)if(i.placement.isVisible())bounds.add(StageVizMath.screenCorners(i.placement,i.widthMm,i.heightMm));camera=StageVizMath.frameBounds(StageVizMath.bounds(bounds),w/(double)h,60);}
  try{return StageViz3DPanel.renderDetached(layout,items,camera,w,h);}catch(RuntimeException|LinkageError e){throw new ApiException(503,"render_unavailable","OpenGL-кадр недоступен: "+e.getClass().getSimpleName()+": "+e.getMessage());}
 }
 static ApiImage encode(BufferedImage image)throws IOException{ByteArrayOutputStream bytes=new ByteArrayOutputStream();ImageIO.write(image,"png",bytes);return new ApiImage("image/png",image.getWidth(),image.getHeight(),image.getWidth(),image.getHeight(),Base64.getEncoder().encodeToString(bytes.toByteArray()));}
}
