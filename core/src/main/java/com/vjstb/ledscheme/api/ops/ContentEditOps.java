package com.vjstb.ledscheme.api.ops;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.vjstb.ledscheme.api.*;
import com.vjstb.ledscheme.model.*;
import com.vjstb.ledscheme.service.*;
import com.vjstb.ledscheme.service.content.ContentLibrary;
import java.nio.file.*;
import java.util.*;

/** Explicit layer/mapping editing. Media is referenced, never copied or decoded by these commands. */
public final class ContentEditOps {
    private ContentEditOps() { }
    public static void register(ApiRegistry r) {
        r.register(read("content.sources.formats","Форматы тестового контента","Поддержанные расширения; видео до 60 секунд требует штатный FFmpeg. Доступность декодера проверяется отдельно при чтении источника.")
                .params(ApiJson.noParams()).handler((c,p)->Map.of("extensions",ContentLibrary.allExtensions(),"maxVideoDurationSec",60,"storage","absolute local file reference")));
        r.register(read("content.layers.list","Слои контента сцены","Полные слои снизу вверх (индекс 0 — нижний), без загрузки файлов и воспроизведения.")
                .params(sceneParams().build()).handler((c,p)->layers(MaskEditOps.scene(c.model(),p))));
        r.register(read("content.layers.get","Слой контента","Все параметры клипа/источника/проекции, индекс и проблемы ссылок; файл не открывается.")
                .params(layerParams().build()).handler((c,p)->layerInfo(MaskEditOps.scene(c.model(),p),layer(c.model(),p))));
        r.register(write("content.layers.create","Добавить слой контента","Новый верхний слой. sourcePath — абсолютный путь к существующему локальному медиафайлу или пустая строка для пустого слоя. "
                        + "Файл не копируется/не декодируется, сетевые пути не поддержаны. Проекция по умолчанию CANVAS без цели; задайте canvasId или mappingId и projection. Один Ctrl+Z.")
                .params(layerFields(sceneParams().string("sourcePath","Локальный файл или пусто",true),false).build()).handler((c,p)-> {
                    var m=c.model();String path=sourcePath(p.path("sourcePath").asText());var l=m.addContentLayer(path,null);editLayer(m,l,p);return layerInfo(m.getCurrentScene(),l);
                }));
        r.register(write("content.layers.update","Изменить слой контента","Частичная правка всех свойств. Пустая строка canvasId/mappingId/sourcePath снимает соответствующую ссылку. "
                        + "Время в секундах 0..3600; durationSec=0 до конца таймлайна, trimInSec — обрезка начала источника. Один Ctrl+Z.")
                .params(layerFields(layerParams(),true).build()).handler((c,p)-> {
                    var m=c.model();var l=layer(m,p);m.updateContentLayer(l,"API: слой контента",()->editLayer(m,l,p));return layerInfo(m.getCurrentScene(),l);
                }));
        r.register(write("content.layers.duplicate","Дублировать слой","Копия сразу над исходным с новым id; ссылка на тот же файл. Имя необязательно, один Ctrl+Z.")
                .params(layerParams().string("name","Имя копии",false).build()).handler((c,p)-> {
                    var m=c.model();var l=m.duplicateContentLayer(layer(m,p));if(p.has("name"))l.setName(name(p));return layerInfo(m.getCurrentScene(),l);
                }));
        r.register(write("content.layers.delete","Удалить слои контента","Удаляет перечисленные layerIds; медиафайлы сохраняются. Один Ctrl+Z.")
                .params(sceneParams().array("layerIds","Уникальные id слоёв",true,ScreenEngineeringOps.stringItem()).build()).handler((c,p)-> {
                    var m=c.model();var s=m.getCurrentScene();var ids=ScreenEngineeringOps.ids(p.path("layerIds"));var targets=ids.stream().map(id->layer(s,id)).toList();targets.forEach(m::deleteContentLayer);return layers(s);
                }));
        r.register(write("content.layers.reorder","Порядок слоёв контента","layerIds — точная перестановка всех слоёв снизу вверх. Один Ctrl+Z, выбор слоя UI не меняется этой командой.")
                .params(sceneParams().array("layerIds","Полный порядок",true,ScreenEngineeringOps.stringItem()).build()).handler((c,p)-> {
                    var s=c.model().getCurrentScene();var ids=idsOrEmpty(p.path("layerIds"));if(ids.size()!=s.getContentLayers().size())throw ApiException.badRequest("Нужны id всех слоёв");
                    var ordered=ids.stream().map(id->layer(s,id)).toList();s.setContentLayers(new ArrayList<>(ordered));return layers(s);
                }));
        r.register(read("mapping.list","Маппинги сцены","Все Feed/Direct-маппинги, участки и ссылки слоёв; без загрузки файлов.")
                .params(sceneParams().build()).handler((c,p)->mappings(MaskEditOps.scene(c.model(),p))));
        r.register(read("mapping.get","Маппинг контента","formatVersion=1, все параметры/rects, usedByLayerIds и checks. Участки в долях кадра, индекс — порядок наложения.")
                .params(mappingParams().build()).handler((c,p)->mappingInfo(MaskEditOps.scene(c.model(),p),mapping(c.model(),p))));
        r.register(write("mapping.create","Создать маппинг","mode=FEED (пустой), DIRECT (весь кадр на все цели), FULL_FRAME (Feed с участком 0/0/1/1 для каждой цели). "
                        + "Feed-разрешение по первому канвасу или 1920×1080; Direct стандартно 1920×1080. Один Ctrl+Z.")
                .params(mappingFields(sceneParams().string("name","Имя",true).enumString("mode","Режим создания",false,"FEED","DIRECT","FULL_FRAME"),false).build())
                .handler((c,p)-> {var m=c.model();String name=name(p);var map=switch(p.path("mode").asText("FEED")){case "DIRECT"->m.addDirectMapping(name);case "FULL_FRAME"->m.addFullFrameMapping(name);default->m.addContentMapping(name);};editMapping(m,map,p);return mappingInfo(m.getCurrentScene(),map);}));
        r.register(write("mapping.update","Настроить маппинг","Имя, тип, разрешение 1..30000 px и опора редактора. referenceId: auto (первый канвас), none, file или id канваса. "
                        + "Опора влияет только на редактор. Смена типа сохраняет участки; Direct игнорирует их геометрию/повороты. Один Ctrl+Z.")
                .params(mappingFields(mappingParams(),true).build()).handler((c,p)-> {var m=c.model();var map=mapping(m,p);m.updateContentMapping(map,"API: маппинг",()->editMapping(m,map,p));return mappingInfo(m.getCurrentScene(),map);}));
        r.register(write("mapping.duplicate","Дублировать маппинг","Независимая копия после исходного с новым id. Слои на копию автоматически не переключаются; один Ctrl+Z.")
                .params(mappingParams().string("name","Имя копии",false).build()).handler((c,p)-> {var m=c.model();var map=m.duplicateContentMapping(mapping(m,p));if(p.has("name"))map.setName(name(p));return mappingInfo(m.getCurrentScene(),map);}));
        r.register(write("mapping.delete","Удалить маппинг","Связанные слои сохраняются с mappingId=null и перестают показываться в MAPPING. Один Ctrl+Z возвращает и ссылки.")
                .params(mappingParams().build()).handler((c,p)-> {var m=c.model();m.deleteContentMapping(mapping(m,p));return mappings(m.getCurrentScene());}));
        r.register(write("mapping.rects.set","Задать участки маппинга","Полная замена rects (до 10000) в порядке наложения: screenId, x/y/w/h в долях кадра, rotation=0/90/180/270, flipX/flipY. "
                        + "Одна цель может встречаться несколько раз; [] очищает. Выход за 0..1 допустим и выдаёт check; отрицательный размер запрещён. Один Ctrl+Z.")
                .params(mappingParams().array("rects","Полный список участков",true,ApiJson.object().string("screenId","Экран или плоскость этой сцены",true)
                        .number("x","Левый край (доля кадра)",false).number("y","Верхний край",false).number("w","Ширина",false).number("h","Высота",false)
                        .integer("rotation","0/90/180/270 по часовой стрелке",false).bool("flipX","Зеркало X",false).bool("flipY","Зеркало Y",false).build()).build())
                .handler((c,p)-> {var m=c.model();var map=mapping(m,p);if(p.path("rects").size()>10000)throw ApiException.badRequest("Не более 10000 участков");var rects=new ArrayList<MappingRect>();for(var row:p.path("rects")){
                    String id=ApiJson.requireText(row,"screenId");target(m,id);var rect=new MappingRect(id,number(row,"x",0,-1e6,1e6),number(row,"y",0,-1e6,1e6),number(row,"w",1,1e-6,1e6),number(row,"h",1,1e-6,1e6));
                    int rot=row.path("rotation").asInt(0);if(!List.of(0,90,180,270).contains(rot))throw ApiException.badRequest("rotation: 0/90/180/270");rect.setRotation(rot);rect.setFlipX(row.path("flipX").asBoolean());rect.setFlipY(row.path("flipY").asBoolean());rects.add(rect);
                }m.updateContentMapping(map,"API: участки маппинга",()->map.setRects(rects));return mappingInfo(m.getCurrentScene(),map);}));
        r.register(write("mapping.autoLayout","Разложить участки маппинга","Полная замена участков по UI-алгоритму: FULL_FRAME, ROW, COLUMN, GRID (ceil(sqrt(N)) колонок). "
                        + "screenIds задаёт порядок, без списка — все экраны/плоскости. Равные доли кадра, геометрия целей не масштабирует ячейки. Один Ctrl+Z.")
                .params(mappingParams().enumString("mode","Раскладка",true,"FULL_FRAME","ROW","COLUMN","GRID").array("screenIds","Цели в нужном порядке",false,ScreenEngineeringOps.stringItem()).build())
                .handler((c,p)-> {var m=c.model();var map=mapping(m,p);var ids=p.has("screenIds")?idsOrEmpty(p.path("screenIds")):m.screensWithSurfaces(m.getCurrentScene()).stream().map(Screen::getId).toList();ids.forEach(id->target(m,id));int n=ids.size();String mode=p.path("mode").asText();
                    int cols=mode.equals("ROW")?Math.max(1,n):mode.equals("GRID")?Math.max(1,(int)Math.ceil(Math.sqrt(n))):1;int rows=mode.equals("COLUMN")?Math.max(1,n):mode.equals("GRID")?Math.max(1,(int)Math.ceil(n/(double)cols)):1;
                    var rects=new ArrayList<MappingRect>();for(int i=0;i<n;i++)rects.add(new MappingRect(ids.get(i),mode.equals("FULL_FRAME")?0:(i%cols)/(double)cols,mode.equals("FULL_FRAME")?0:(i/cols)/(double)rows,1.0/cols,1.0/rows));
                    m.updateContentMapping(map,"API: раскладка маппинга",()->map.setRects(rects));return mappingInfo(m.getCurrentScene(),map);
                }));
    }
    private static ApiOperation.Builder read(String op,String title,String desc){return ApiOperation.op(op,ApiScope.READ).module(Modules.CONTENT_PREVIEW).title(title).description(desc);}
    private static ApiOperation.Builder write(String op,String title,String desc){return ApiOperation.op(op,ApiScope.WRITE).module(Modules.CONTENT_PREVIEW).title(title).description(desc).sceneGuard();}
    private static ApiJson.SchemaBuilder sceneParams(){return ScreenEngineeringOps.sceneParams();}
    private static ApiJson.SchemaBuilder layerParams(){return sceneParams().string("layerId","Слой сцены",true);}
    private static ApiJson.SchemaBuilder mappingParams(){return sceneParams().string("mappingId","Маппинг сцены",true);}
    private static ApiJson.SchemaBuilder layerFields(ApiJson.SchemaBuilder b,boolean source){if(source)b.string("sourcePath","Локальный медиафайл или пусто",false);return b.string("name","Имя слоя",false).string("canvasId","Канвас или пусто",false).string("mappingId","Маппинг или пусто",false)
            .enumString("projection","Проекция; MASK — совместимость со старым режимом на все экраны",false,"CANVAS","MAPPING","MASK").enumString("fit","Вписывание",false,Arrays.stream(ContentFit.values()).map(Enum::name).toArray(String[]::new))
            .integer("opacity","0..100 процентов",false).bool("visible","Видимость",false).number("startSec","Начало клипа 0..3600 с",false).number("durationSec","Длина 0..3600 с, 0 без конца",false).number("trimInSec","Обрезка источника 0..3600 с",false).bool("loop","Повтор анимации",false);}
    private static ApiJson.SchemaBuilder mappingFields(ApiJson.SchemaBuilder b,boolean update){if(update)b.string("name","Имя",false).enumString("type","Тип маппинга",false,"FEED","DIRECT");return b.integer("widthPx","Ширина кадра 1..30000",false).integer("heightPx","Высота кадра 1..30000",false).string("referenceId","auto/none/file/id канваса",false);}
    private static void editLayer(AppModel m,ContentLayer l,JsonNode p){
        if(p.has("sourcePath"))l.setSourcePath(sourcePath(p.path("sourcePath").asText()));if(p.has("name"))l.setName(name(p));
        if(p.has("canvasId")){String id=emptyToNull(p.path("canvasId").asText());if(id!=null)canvas(m.getCurrentScene(),id);l.setCanvasId(id);}
        if(p.has("mappingId")){String id=emptyToNull(p.path("mappingId").asText());if(id!=null)mapping(m.getCurrentScene(),id);l.setMappingId(id);}
        if(p.has("projection"))l.setProjection(ContentProjection.valueOf(p.path("projection").asText()));if(p.has("fit"))l.setFit(ContentFit.valueOf(p.path("fit").asText()));
        if(p.has("opacity"))l.setOpacity((int)number(p,"opacity",100,0,100));if(p.has("visible"))l.setVisible(p.path("visible").asBoolean());if(p.has("loop"))l.setLoop(p.path("loop").asBoolean());
        l.setStartSec(number(p,"startSec",l.getStartSec(),0,3600));l.setDurationSec(number(p,"durationSec",l.getDurationSec(),0,3600));l.setTrimInSec(number(p,"trimInSec",l.getTrimInSec(),0,3600));
    }
    private static void editMapping(AppModel m,ContentMapping map,JsonNode p){if(p.has("name"))map.setName(name(p));if(p.has("type"))map.setType(MappingType.valueOf(p.path("type").asText()));
        map.setWidthPx((int)number(p,"widthPx",map.getWidthPx(),1,30000));map.setHeightPx((int)number(p,"heightPx",map.getHeightPx(),1,30000));
        if(p.has("referenceId")){String id=ApiJson.requireText(p,"referenceId");if(!List.of("auto","none","file").contains(id))canvas(m.getCurrentScene(),id);map.setReferenceId(id.equals("auto")?null:id);}}
    private static String sourcePath(String text){if(text.isEmpty())return "";if(text.length()>4096||text.startsWith("\\\\")||text.startsWith("//"))throw ApiException.badRequest("Нужен локальный медиафайл, не сетевой путь");
        try{var path=Path.of(text);String file=path.getFileName()==null?"":path.getFileName().toString();int dot=file.lastIndexOf('.');String ext=dot<0?"":file.substring(dot+1).toLowerCase(Locale.ROOT);
            if(!path.isAbsolute()||!Files.isRegularFile(path)||!Arrays.asList(ContentLibrary.allExtensions()).contains(ext))throw ApiException.badRequest("Нужен абсолютный путь к существующему медиафайлу поддержанного формата");return path.normalize().toString();
        }catch(InvalidPathException e){throw ApiException.badRequest("Некорректный путь к медиафайлу");}}
    private static List<String> idsOrEmpty(JsonNode a){return a.isEmpty()?List.of():ScreenEngineeringOps.ids(a);}
    private static String emptyToNull(String s){return s.isEmpty()?null:s;}
    private static String name(JsonNode p){return ProjectLifecycleOps.name(ApiJson.requireText(p,"name"));}
    private static double number(JsonNode p,String key,double def,double min,double max){double n=p.has(key)?p.path(key).asDouble():def;if(!Double.isFinite(n)||n<min||n>max)throw ApiException.badRequest(key+": "+min+".."+max);return n;}
    private static ContentCanvas canvas(Scene s,String id){return s.getCanvases().stream().filter(v->v.getId().equals(id)).findFirst().orElseThrow(()->ApiException.notFound("Нет канваса в этой сцене"));}
    private static Screen target(AppModel m,String id){var screen=m.screenOrSurfaceById(m.getCurrentScene(),id);if(screen==null)throw ApiException.notFound("Нет экрана/плоскости в этой сцене");return screen;}
    private static ContentLayer layer(AppModel m,JsonNode p){return layer(MaskEditOps.scene(m,p),ApiJson.requireText(p,"layerId"));}
    private static ContentLayer layer(Scene s,String id){return s.getContentLayers().stream().filter(v->v.getId().equals(id)).findFirst().orElseThrow(()->ApiException.notFound("Нет слоя в этой сцене"));}
    private static ContentMapping mapping(AppModel m,JsonNode p){return mapping(MaskEditOps.scene(m,p),ApiJson.requireText(p,"mappingId"));}
    private static ContentMapping mapping(Scene s,String id){var map=s.contentMappingById(id);if(map==null)throw ApiException.notFound("Нет маппинга в этой сцене");return map;}
    private static ObjectNode layers(Scene s){var n=ApiJson.MAPPER.createObjectNode().put("formatVersion",1).put("order","bottom-to-top");n.set("layers",ApiJson.MAPPER.valueToTree(s.getContentLayers().stream().map(l->layerInfo(s,l)).toList()));return n;}
    private static ObjectNode layerInfo(Scene s,ContentLayer l){ObjectNode n=ApiJson.MAPPER.valueToTree(l);n.put("formatVersion",1).put("index",s.getContentLayers().indexOf(l));var checks=n.putArray("checks");
        if(l.getSourcePath().isBlank())checks.add("source_unassigned");if(l.getProjection()==ContentProjection.CANVAS&&(l.getCanvasId()==null||s.getCanvases().stream().noneMatch(c->c.getId().equals(l.getCanvasId()))))checks.add("canvas_unassigned_or_missing");
        if(l.getProjection()==ContentProjection.MAPPING&&(l.getMappingId()==null||s.contentMappingById(l.getMappingId())==null))checks.add("mapping_unassigned_or_missing");return n;}
    private static ObjectNode mappings(Scene s){var n=ApiJson.MAPPER.createObjectNode().put("formatVersion",1);n.set("mappings",ApiJson.MAPPER.valueToTree(s.getContentMappings().stream().map(m->mappingInfo(s,m)).toList()));return n;}
    private static ObjectNode mappingInfo(Scene s,ContentMapping map){ObjectNode n=ApiJson.MAPPER.valueToTree(map);n.put("formatVersion",1);n.set("usedByLayerIds",ApiJson.MAPPER.valueToTree(s.getContentLayers().stream().filter(l->map.getId().equals(l.getMappingId())).map(ContentLayer::getId).toList()));
        var ids=new HashSet<String>();s.getScreens().forEach(v->ids.add(v.getId()));s.getProjectionSurfaces().forEach(v->ids.add(v.getId()));var checks=n.putArray("checks");for(int i=0;i<map.getRects().size();i++){var r=map.getRects().get(i);if(!ids.contains(r.getScreenId()))checks.addObject().put("code","target_missing").put("index",i);
            if(map.getType()==MappingType.FEED&&(r.getX()<0||r.getY()<0||r.getX()+r.getW()>1+1e-9||r.getY()+r.getH()>1+1e-9))checks.addObject().put("code","outside_frame").put("index",i);}return n;}
}
