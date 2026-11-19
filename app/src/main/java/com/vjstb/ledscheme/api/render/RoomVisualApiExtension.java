package com.vjstb.ledscheme.api.render;

import com.fasterxml.jackson.databind.JsonNode;
import com.vjstb.ledscheme.api.*;
import com.vjstb.ledscheme.model.*;
import com.vjstb.ledscheme.service.AppModel;
import com.vjstb.ledscheme.ui.room.ControlRoomExporter;
import com.vjstb.ledscheme.ui.room.ControlRoomExporter.View;
import com.vjstb.ledscheme.ui.room.RoomUnitsFormat;
import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;
import javax.imageio.ImageIO;

/** Planner output uses a detached scene/library snapshot; neither read nor export touches a live session. */
public final class RoomVisualApiExtension implements ApiExtension {
    @Override public void register(ApiRegistry registry) {
        registry.register(op("room.render", ApiScope.READ, "Изображение пультовой")
                .description("PNG вида PLAN/ELEVATION/RACKS_FRONT/RACKS_TOP. До 2048 px, без файлов и изменения окна. "
                        + "style=PRINT по умолчанию, SCREEN — текущие цвета; units=U/CM/BOTH. Пустые стойки: 409 room_view_empty.")
                .params(options(target().enumString("view", "Вид", true, views()), 2048).build())
                .handler((c,p) -> {
                    AppModel copy = snapshot(c.model(), p); ControlRoomLayout layout = layout(copy,p);
                    View view = View.valueOf(ApiJson.requireText(p,"view")); applicable(view,layout);
                    Options options = options(p,2048,1280,960,72);
                    return (ApiWork) () -> {
                        var rendered = render(copy,layout,view,options);
                        ByteArrayOutputStream png = new ByteArrayOutputStream(); ImageIO.write(rendered.image(),"png",png);
                        return new ApiImage("image/png",rendered.image().getWidth(),rendered.image().getHeight(),
                                rendered.sourceWidth(),rendered.sourceHeight(),Base64.getEncoder().encodeToString(png.toByteArray()));
                    };
                }));
        registry.register(op("export.room", ApiScope.EXPORT, "Экспорт пультовой")
                .description("PNG выбранных views и specification.txt в новом разрешённом каталоге; без изменения проекта. "
                        + "Без views — все применимые виды, [] — только спецификация. dpi=72..600 (144), maxWidth/maxHeight=32..8192 (4096); "
                        + "сумма верхних границ изображений до 128 Мпикс, при вписывании в лимит возвращает предупреждение. "
                        + "style=PRINT/SCREEN, units=U/CM/BOTH. Путь задаёт оператор, не запрос.")
                .params(options(target().array("views","Виды; уникальные, до четырёх",false,
                        ApiJson.MAPPER.createObjectNode().put("type","string").set("enum",ApiJson.MAPPER.valueToTree(views()))),8192)
                        .integer("dpi","72..600",false).build())
                .handler((c,p) -> {
                    AppModel copy=snapshot(c.model(),p);ControlRoomLayout layout=layout(copy,p);
                    LinkedHashSet<View> selected=new LinkedHashSet<>();
                    if(p.has("views")) {
                        if(p.path("views").size()>4)throw ApiException.badRequest("Не более четырёх видов");
                        for(JsonNode v:p.path("views"))if(!selected.add(View.valueOf(v.asText())))throw ApiException.badRequest("Виды повторяются");
                    } else for(View v:View.values())if(v.applicableTo(layout))selected.add(v);
                    for(View v:selected)applicable(v,layout);
                    Options options=options(p,8192,4096,4096,144);
                    if((long)options.width*options.height*selected.size()>128_000_000)
                        throw new ApiException(413,"export_too_large","Сумма maxWidth × maxHeight выбранных видов больше 128 Мпикс");
                    Path root=c.runtime().settings().exportDirectory();
                    return (ApiWork) () -> {
                        List<String> warnings=new ArrayList<>();
                        return ApiExports.write(root,warnings,dir -> {
                            Files.writeString(ApiExports.file(dir,"specification.txt"),VisualApiExtension.documentContent(() -> ControlRoomExporter.specText(copy,layout)),StandardCharsets.UTF_8);
                            for(View view:selected) {
                                var rendered=VisualApiExtension.documentContent(() -> render(copy,layout,view,options));
                                if(rendered.image().getWidth()<rendered.sourceWidth()||rendered.image().getHeight()<rendered.sourceHeight())
                                    warnings.add(view.name()+": изображение вписано в ограничение размера; для деталей увеличьте maxWidth/maxHeight");
                                ImageIO.write(rendered.image(),"png",ApiExports.file(dir,view.name().toLowerCase(Locale.ROOT)+".png").toFile());
                            }
                        });
                    };
                }));
    }
    private static ApiOperation.Builder op(String name,ApiScope scope,String title) {
        return ApiOperation.op(name,scope).title(title).module("planner");
    }
    private static String[] views(){return Arrays.stream(View.values()).map(Enum::name).toArray(String[]::new);}
    private static ApiJson.SchemaBuilder target(){return ApiJson.object().string("sceneId","Сцена",true).string("layoutId","Раскладка",true);}
    private static ApiJson.SchemaBuilder options(ApiJson.SchemaBuilder b,int max){return b.integer("maxWidth","32.."+max,false).integer("maxHeight","32.."+max,false)
            .enumString("style","PRINT (по умолчанию) / SCREEN",false,"PRINT","SCREEN").enumString("units","Подписи размеров",false,"U","CM","BOTH");}
    private record Options(int width,int height,int dpi,boolean print,RoomUnitsFormat.Mode units) { }
    private static Options options(JsonNode p,int max,int w,int h,int dpi){return new Options(integer(p,"maxWidth",w,32,max),integer(p,"maxHeight",h,32,max),
            integer(p,"dpi",dpi,72,600),!p.path("style").asText("PRINT").equals("SCREEN"),RoomUnitsFormat.Mode.valueOf(p.path("units").asText("BOTH")));}
    private static int integer(JsonNode p,String key,int fallback,int min,int max){int n=p.path(key).asInt(fallback);if(n<min||n>max)throw ApiException.badRequest(key+": "+min+".."+max);return n;}
    private static AppModel snapshot(AppModel model,JsonNode p){String id=ApiJson.requireText(p,"sceneId");for(Project project:model.getWorkspace().getProjects())for(Scene scene:project.getScenes())if(id.equals(scene.getId()))return model.snapshotForScene(scene);throw ApiException.notFound("Нет сцены "+id);}
    private static ControlRoomLayout layout(AppModel model,JsonNode p){String id=ApiJson.requireText(p,"layoutId");return model.getCurrentScene().getControlRoomLayouts().stream().filter(l->id.equals(l.getId())).findFirst().orElseThrow(()->ApiException.notFound("Нет раскладки "+id));}
    private static void applicable(View view,ControlRoomLayout layout){if(!view.applicableTo(layout))throw new ApiException(409,"room_view_empty","В раскладке нет башен для "+view);}
    private static ControlRoomExporter.Rendered render(AppModel model,ControlRoomLayout layout,View view,Options options){return ControlRoomExporter.renderBounded(model,model.getCurrentScene().getName(),layout,view,options.dpi/72.0,options.width,options.height,options.print,options.units);}
}
