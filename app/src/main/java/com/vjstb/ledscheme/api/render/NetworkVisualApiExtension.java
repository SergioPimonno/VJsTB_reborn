package com.vjstb.ledscheme.api.render;
import com.fasterxml.jackson.databind.JsonNode;
import com.vjstb.ledscheme.api.*;
import com.vjstb.ledscheme.api.ops.NetworkOps;
import com.vjstb.ledscheme.service.AppModel;
import com.vjstb.ledscheme.ui.NetworkCanvasPanel;
import com.vjstb.ledscheme.ui.SchemeImageWriter;
import java.io.ByteArrayOutputStream;
import java.nio.file.Path;
import java.util.*;
import javax.imageio.ImageIO;

/** Actual UI network renderer on an isolated scene. Never constructs the polling NetworkManagerPanel. */
public final class NetworkVisualApiExtension implements ApiExtension {
 /** Shared by the optional Device Manager preview. The caller supplies an isolated
  * snapshot; this path validates and draws without constructing a polling panel. */
 public static NetworkCanvasPanel.Rendered preview(AppModel snapshot,int maxWidth,int maxHeight){
  if(maxWidth<32||maxHeight<32||maxWidth>2048||maxHeight>2048)throw ApiException.badRequest("Размер изображения: 32..2048");
  validate(snapshot);var canvas=new NetworkCanvasPanel(snapshot,null);canvas.setPlan(snapshot.getCurrentScene().getNetworkManagerPlan(),null);
  try{return canvas.renderContentBounded(maxWidth,maxHeight);}catch(IllegalArgumentException e){throw new ApiException(413,"network_geometry_invalid",e.getMessage());}
 }
 @Override public void register(ApiRegistry r) {
  r.register(ApiOperation.op("network.render",ApiScope.READ).title("Изображение сетевого плана").description("Все сети и ручные маршруты, включая отрицательные координаты точек. PNG/MCP image без файлов, запросов к устройствам и изменения проекта. Цвета текущей темы, статусы доступности не проверяются. maxWidth/maxHeight 32..2048, default 1280×960.").params(options(2048).build()).handler((c,p)->{var copy=snapshot(c.model(),p);validate(copy);int w=integer(p,"maxWidth",1280,32,2048),h=integer(p,"maxHeight",960,32,2048);return (ApiWork)()->{var rendered=render(copy,1,w,h);var bytes=new ByteArrayOutputStream();ImageIO.write(rendered.image(),"png",bytes);return new ApiImage("image/png",rendered.image().getWidth(),rendered.image().getHeight(),rendered.sourceWidth(),rendered.sourceHeight(),Base64.getEncoder().encodeToString(bytes.toByteArray()));};}));
  r.register(ApiOperation.op("export.network",ApiScope.EXPORT).title("Экспорт сетевого плана").description("Штатные PNG/JPG/WEBP/PDF, явные dpi=72..600 (144), quality=1..100 (90), maxWidth/maxHeight 32..8192 (4096). Новый разрешённый каталог и SHA-256 manifest. Уменьшение по лимиту отмечается в warnings, DPI корректируется для сохранения размера печати. Без сетевого опроса/смены профиля/окон; несуществующие ссылки и некорректные порты отклоняются до файлов.").params(options(8192).enumString("format","PNG(default)/JPG/WEBP/PDF",false,"PNG","JPG","WEBP","PDF").integer("dpi","72..600",false).integer("quality","1..100",false).build()).handler((c,p)->{var copy=snapshot(c.model(),p);validate(copy);int w=integer(p,"maxWidth",4096,32,8192),h=integer(p,"maxHeight",4096,32,8192),dpi=integer(p,"dpi",144,72,600),quality=integer(p,"quality",90,1,100);var format=SchemeImageWriter.Format.valueOf(p.path("format").asText("PNG"));Path root=c.runtime().settings().exportDirectory();return (ApiWork)()->{var rendered=VisualApiExtension.documentContent(() -> render(copy,dpi/72.0,w,h));var warnings=new ArrayList<String>();double k=Math.min((double)rendered.image().getWidth()/rendered.sourceWidth(),(double)rendered.image().getHeight()/rendered.sourceHeight());if(k<1)warnings.add("Сетевой план уменьшен до maxWidth/maxHeight; DPI печати скорректирован");return ApiExports.write(root,warnings,dir->SchemeImageWriter.write(rendered.image(),dir.toFile(),"network",format,Math.max(1,(int)Math.round(dpi*k)),quality));};}));
 }
 private static ApiJson.SchemaBuilder options(int max){return ApiJson.object().string("sceneId","Сцена",true).integer("maxWidth","32.."+max,false).integer("maxHeight","32.."+max,false);}
 private static int integer(JsonNode p,String key,int def,int min,int max){var n=p.get(key);if(n==null)return def;if(!n.canConvertToInt()||n.asInt()<min||n.asInt()>max)throw ApiException.badRequest(key+": "+min+".."+max);return n.asInt();}
 private static AppModel snapshot(AppModel m,JsonNode p){String id=ApiJson.requireText(p,"sceneId");for(var project:m.getWorkspace().getProjects())for(var s:project.getScenes())if(id.equals(s.getId()))return m.snapshotForScene(s);throw ApiException.notFound("Нет сцены");}
 private static void validate(AppModel m){var s=m.getCurrentScene();var p=s.getNetworkManagerPlan();if(p==null||p.getDevices().isEmpty())throw new ApiException(409,"network_empty","Сетевой план пуст");if(p.getDevices().size()>1000||p.getLinks().size()>3000)throw new ApiException(413,"network_too_large","Слишком большой план для изображения");for(var d:p.getDevices())if(com.vjstb.ledscheme.service.NetworkPlanLogic.totalPorts(m.getWorkspace(),d)>512||d.getAttachments().size()>32)throw new ApiException(413,"network_too_large","Слишком много портов/подключений");for(var l:p.getLinks())if(l.getWaypoints().size()>256)throw new ApiException(413,"network_too_large","Слишком много точек маршрута");for(var issue:NetworkOps.checks(m,s,p))if(issue.severity().equals("error"))throw new ApiException(409,"network_invalid_plan",issue.message());}
 private static NetworkCanvasPanel.Rendered render(AppModel m,double dpi,int w,int h){var canvas=new NetworkCanvasPanel(m,null);canvas.setPlan(m.getCurrentScene().getNetworkManagerPlan(),null);try{return canvas.renderBounded(dpi,w,h);}catch(IllegalArgumentException e){throw new ApiException(413,"network_geometry_invalid",e.getMessage());}}
}
