package com.vjstb.ledscheme.api.render;

import com.fasterxml.jackson.databind.JsonNode;
import com.vjstb.ledscheme.api.*;
import com.vjstb.ledscheme.model.*;
import com.vjstb.ledscheme.service.AppModel;
import com.vjstb.ledscheme.service.Modules;
import com.vjstb.ledscheme.ui.VehicleLoadSchemaImageWriter;
import java.io.ByteArrayOutputStream;
import java.nio.file.Path;
import java.util.*;
import javax.imageio.ImageIO;

/** Transport images resolve all references on a detached snapshot, never silently omit missing cases. */
public final class TransportVisualApiExtension implements ApiExtension {
    @Override public void register(ApiRegistry registry) {
        registry.register(op("transport.render",ApiScope.READ,"Изображение загрузки машины")
                .description("PNG одной машины, sectionIndex от нуля. Точная сохранённая ориентация/стопки/примечания. "
                        + "maxWidth/maxHeight 32..2048 (1280×960), style PRINT (default)/SCREEN. Без файлов или смены темы. "
                        + "Неизвестные библиотечные ссылки дают 409, не неполное изображение; проверки вместимости — transport.get.")
                .params(options(target().integer("sectionIndex","Индекс машины",true),2048).build()).handler((c,p)->{
                    var copy=snapshot(c.model(),p);var sections=sections(copy);int index=integer(p,"sectionIndex",-1,0,sections.size()-1);
                    var resolved=resolve(copy,sections.get(index));int w=integer(p,"maxWidth",1280,32,2048),h=integer(p,"maxHeight",960,32,2048);boolean print=print(p);
                    return (ApiWork)()->{var rendered=render(copy,resolved,index,1,w,h,print);var bytes=new ByteArrayOutputStream();ImageIO.write(rendered.image(),"png",bytes);return new ApiImage("image/png",rendered.image().getWidth(),rendered.image().getHeight(),rendered.sourceWidth(),rendered.sourceHeight(),Base64.getEncoder().encodeToString(bytes.toByteArray()));};
                }));
        registry.register(op("export.transport",ApiScope.EXPORT,"Экспорт схем загрузки машин")
                .description("PNG каждой выбранной машины (sectionIndices, без поля — все). В новый разрешённый каталог, манифест SHA-256. "
                        + "dpi=72..600 (144), maxWidth/maxHeight 32..8192 (4096), style PRINT/SCREEN. До 100 машин, верхняя граница суммарно 128 Мпикс. "
                        + "Уменьшение относительно dpi отмечается предупреждением; пустой план/выбор отклоняется до создания файлов.")
                .params(options(target().array("sectionIndices","Уникальные индексы выбранных машин",false,ApiJson.MAPPER.createObjectNode().put("type","integer")),8192).integer("dpi","72..600",false).build())
                .handler((c,p)->{var copy=snapshot(c.model(),p);var sections=sections(copy);LinkedHashMap<Integer,Resolved> selected=new LinkedHashMap<>();
                    if(p.has("sectionIndices")){for(JsonNode n:p.path("sectionIndices")){int i=n.asInt();if(i<0||i>=sections.size()||selected.containsKey(i))throw ApiException.badRequest("Недопустимые индексы машин");selected.put(i,resolve(copy,sections.get(i)));}}
                    else for(int i=0;i<sections.size();i++)selected.put(i,resolve(copy,sections.get(i)));
                    if(selected.isEmpty()||selected.size()>100)throw ApiException.badRequest("Нужно 1..100 машин");int w=integer(p,"maxWidth",4096,32,8192),h=integer(p,"maxHeight",4096,32,8192),dpi=integer(p,"dpi",144,72,600);
                    if((long)w*h*selected.size()>128_000_000)throw new ApiException(413,"export_too_large","Сумма maxWidth×maxHeight выбранных машин больше 128 Мпикс");boolean print=print(p);Path root=c.runtime().settings().exportDirectory();
                    return (ApiWork)()->{List<String> warnings=new ArrayList<>();return ApiExports.write(root,warnings,dir->{for(var entry:selected.entrySet()){var rendered=VisualApiExtension.documentContent(() -> render(copy,entry.getValue(),entry.getKey(),dpi/72.0,w,h,print));if(rendered.image().getWidth()<rendered.sourceWidth()||rendered.image().getHeight()<rendered.sourceHeight())warnings.add("Машина "+(entry.getKey()+1)+": изображение уменьшено до ограничения размера");ImageIO.write(rendered.image(),"png",ApiExports.file(dir,"vehicle-"+(entry.getKey()+1)+".png").toFile());}});};
                }));
    }
    private record Resolved(VehicleType vehicle,List<VehicleLoadSchemaImageWriter.PlacedCase> placements) { }
    private static Resolved resolve(AppModel model,VehicleLoadSection section){var vehicle=model.getWorkspace().vehicleTypeById(section.getVehicleTypeId());if(vehicle==null)throw new ApiException(409,"transport_reference_missing","Не найден тип машины");List<VehicleLoadSchemaImageWriter.PlacedCase> placements=new ArrayList<>();for(var p:section.getPlacements()){var type=model.getWorkspace().caseTypeById(p.getCaseTypeId());if(type==null)throw new ApiException(409,"transport_reference_missing","Не найден тип кофра "+p.getCaseTypeId());placements.add(new VehicleLoadSchemaImageWriter.PlacedCase(type,p.getXMm(),p.getYMm(),p.isRotated(),p.isVertical(),p.getStackCount(),p.getNote()));}return new Resolved(vehicle,placements);}
    private static VehicleLoadSchemaImageWriter.Rendered render(AppModel model,Resolved resolved,int index,double dpi,int width,int height,boolean print){try{return VehicleLoadSchemaImageWriter.renderBounded(resolved.vehicle,resolved.placements,model.getCurrentScene().getName()+" · "+com.vjstb.ledscheme.ui.DocumentText.get("vehicle.title")+(index+1),dpi,width,height,print);}catch(IllegalArgumentException e){throw new ApiException(413,"transport_geometry_invalid",e.getMessage());}}
    private static ApiOperation.Builder op(String name,ApiScope scope,String title){return ApiOperation.op(name,scope).module(Modules.VEHICLE).title(title);}
    private static ApiJson.SchemaBuilder target(){return ApiJson.object().string("sceneId","Сцена",true);}
    private static ApiJson.SchemaBuilder options(ApiJson.SchemaBuilder b,int max){return b.integer("maxWidth","32.."+max,false).integer("maxHeight","32.."+max,false).enumString("style","PRINT/SCREEN",false,"PRINT","SCREEN");}
    private static boolean print(JsonNode p){return !p.path("style").asText("PRINT").equals("SCREEN");}
    private static int integer(JsonNode p,String key,int fallback,int min,int max){int n=p.path(key).asInt(fallback);if(n<min||n>max)throw ApiException.badRequest(key+": "+min+".."+max);return n;}
    private static AppModel snapshot(AppModel model,JsonNode p){String id=ApiJson.requireText(p,"sceneId");for(var project:model.getWorkspace().getProjects())for(var scene:project.getScenes())if(id.equals(scene.getId()))return model.snapshotForScene(scene);throw ApiException.notFound("Нет сцены "+id);}
    private static List<VehicleLoadSection> sections(AppModel model){var plan=model.getCurrentScene().getVehicleLoadPlan();return plan==null?List.of():plan.getSections();}
}
