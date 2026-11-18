package com.vjstb.ledscheme.api.ops;

import com.fasterxml.jackson.databind.JsonNode;
import com.vjstb.ledscheme.api.*;
import com.vjstb.ledscheme.model.*;
import com.vjstb.ledscheme.service.*;
import com.vjstb.ledscheme.service.content.*;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.util.*;
import javax.imageio.ImageIO;

/** Decode outside the model thread; video preparation uses the existing reusable media cache. */
public final class ContentPreviewOps {
    private ContentPreviewOps() { }
    public static void register(ApiRegistry r) {
        r.register(ApiOperation.op("content.source.get",ApiScope.READ).module(Modules.CONTENT_PREVIEW).title("Состояние источника контента")
                .description("layerId этой сцены: OPEN/EMPTY/PREPARING/ERROR, размеры/длительность или ошибка. Открывает только файл уже назначенного слоя. "
                        + "Видео подготавливается штатным FFmpeg в локальном кеше: повторите чтение после PREPARING. Модель/таймлайн/выбор не меняются; декодирование вне EDT.")
                .params(ScreenEngineeringOps.sceneParams().string("layerId","Слой",true).build()).handler((c,p)-> {
                    var s=MaskEditOps.scene(c.model(),p);String id=ApiJson.requireText(p,"layerId");var l=s.getContentLayers().stream().filter(v->id.equals(v.getId())).findFirst().orElseThrow(()->ApiException.notFound("Нет слоя в сцене"));
                    String path=l.getSourcePath();var library=c.model().contentLibrary();return (ApiWork)()->sourceInfo(id,path,library);
                }));
        r.register(ApiOperation.op("content.render",ApiScope.READ).module(Modules.CONTENT_PREVIEW).title("Кадр контента экрана")
                .description("PNG композиции на LED-экране или плоскости в timeSec (0..3600, по умолчанию 0); maxWidth/maxHeight 32..2048, стандарт 1280×960. "
                        + "Учитывает слой/время/trim/loop/alpha, канвас и Feed/Direct/повороты/зеркало. Без активного контента — прозрачный PNG. "
                        + "HTTP: ApiImage, MCP: image. Если активный источник не готов — 409 content_source_unavailable, сначала content.source.get. "
                        + "Снимок проекта, без воспроизведения/файлов экспорта; видео может готовить штатный кеш.")
                .params(ScreenEngineeringOps.sceneParams().string("screenId","Экран или плоскость",true).number("timeSec","Время, секунды",false)
                        .integer("maxWidth","Максимальная ширина 32..2048",false).integer("maxHeight","Максимальная высота 32..2048",false).build())
                .handler((c,p)-> {
                    var scene=MaskEditOps.scene(c.model(),p);String id=ApiJson.requireText(p,"screenId");if(c.model().screenOrSurfaceById(scene,id)==null)throw ApiException.notFound("Нет цели в сцене");
                    double time=p.path("timeSec").asDouble(0);if(!Double.isFinite(time)||time<0||time>3600)throw ApiException.badRequest("timeSec: 0..3600");int w=side(p,"maxWidth",1280),h=side(p,"maxHeight",960);
                    var copy=c.model().snapshotForScene(scene);var library=c.model().contentLibrary();return (ApiWork)()->render(copy,library,id,time,w,h);
                }));
    }
    private static Object sourceInfo(String id,String path,ContentLibrary library) {
        var out=ApiJson.MAPPER.createObjectNode().put("layerId",id).put("formatVersion",1);if(path.isBlank())return out.put("state","EMPTY");
        var status=library.inspect(path);var src=status.source();if(src!=null)return out.put("state","OPEN").put("width",src.width()).put("height",src.height()).put("durationSec",src.durationSec());
        return out.put("state",status.preparing()?"PREPARING":"ERROR").put("message",status.error());
    }
    private static int side(JsonNode p,String key,int def){int n=p.path(key).asInt(def);if(n<32||n>2048)throw ApiException.badRequest(key+": 32..2048");return n;}
    private static boolean touches(Scene s,ContentLayer l,String id){return switch(l.getProjection()) {
        case MASK->true;
        case CANVAS->s.getCanvases().stream().filter(c->c.getId().equals(l.getCanvasId())).anyMatch(c->c.getPlacements().stream().anyMatch(pl->id.equals(pl.getScreenId())));
        case MAPPING->{var map=s.contentMappingById(l.getMappingId());yield map!=null&&map.getRects().stream().anyMatch(rect->id.equals(rect.getScreenId()));}
    };}
    public static ApiImage render(AppModel copy,ContentLibrary library,String id,double time,int maxW,int maxH)throws Exception {
        var scene=copy.getCurrentScene();var screen=copy.screenOrSurfaceById(scene,id);var type=copy.typeOf(screen);if(type==null)throw ApiException.notFound("Нет типа кабинета цели");
        var geo=MaskGeometry.of(screen,type,copy.getWorkspace());int w=geo.width(),h=geo.height();if(w<1||h<1)throw new ApiException(409,"empty_geometry","У цели нет размера маски");
        double scale=Math.min(1,Math.min(maxW/(double)w,maxH/(double)h));var sources=new HashMap<String,ContentSource>();var failed=new ArrayList<String>();
        for(var l:scene.getContentLayers())if(l.isVisible()&&l.getOpacity()>0&&time>=l.getStartSec()&&time<l.endSec()&&touches(scene,l,id)) {
            var status=library.inspect(l.getSourcePath());var src=status.source();if(src==null)failed.add(l.getId()+":"+(l.getSourcePath().isBlank()?"EMPTY":status.preparing()?"PREPARING":"ERROR"));else sources.put(l.getSourcePath(),src);
        }
        if(!failed.isEmpty())throw new ApiException(409,"content_source_unavailable","Не готов контент слоёв: "+String.join(", ",failed)+"; вызовите content.source.get");
        BufferedImage img=ContentCompositor.renderScreen(scene.getContentLayers(),cid->scene.getCanvases().stream().filter(c->c.getId().equals(cid)).findFirst().orElse(null),scene::contentMappingById,sources::get,id,w,h,time,scale);
        if(img==null)img=new BufferedImage(Math.max(1,(int)Math.round(w*scale)),Math.max(1,(int)Math.round(h*scale)),BufferedImage.TYPE_INT_ARGB);
        var bytes=new ByteArrayOutputStream();ImageIO.write(img,"png",bytes);return new ApiImage("image/png",img.getWidth(),img.getHeight(),w,h,Base64.getEncoder().encodeToString(bytes.toByteArray()));
    }
}
