package com.vjstb.ledscheme.api.ops;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.vjstb.ledscheme.api.*;
import com.vjstb.ledscheme.model.*;
import com.vjstb.ledscheme.service.*;
import java.util.*;

/** Projection surfaces have their own geometry and projector rows; never write through a temporary Screen adapter. */
public final class SurfaceOps {
    private SurfaceOps() { }
    public static void register(ApiRegistry r) {
        r.register(ApiOperation.op("surface.list",ApiScope.READ).title("Проекционные плоскости сцены")
                .description("formatVersion=1, surfaces со всеми параметрами и ссылками размещений, groups. "
                        + "Плоскости отдельны от LED-экранов, их id можно передавать в canvas.place/autoLayout.")
                .params(ScreenEngineeringOps.sceneParams().build()).handler((c,p)->list(MaskEditOps.scene(c.model(),p))));
        r.register(ApiOperation.op("surface.get",ApiScope.READ).title("Параметры проекционной плоскости")
                .description("Размеры/позиция мм, разрешение px, маска/цвета, метка, группа, скрытие только в Сетапе, "
                        + "строки проекторов/линз/количества/примечаний, ссылки канвасов/3D/маппингов. Только чтение.")
                .params(params().build()).handler((c,p)->info(MaskEditOps.scene(c.model(),p),surface(c.model(),p))));
        r.register(write("surface.create","Создать проекционную плоскость")
                .description("По умолчанию 1000×1000×20 мм, 1080×1080 px, справа от остальных плоскостей. "
                        + "Необязательные свойства как surface.update. Имя уникализируется штатным правилом. "
                        + "Один Ctrl+Z; ответ как surface.get, выбор окна сохраняется.")
                .params(properties(ScreenEngineeringOps.sceneParams().string("name","Имя",true),false).build()).handler((c,p)-> {
                    var m=c.model();var s=m.addProjectionSurface(ProjectLifecycleOps.name(ApiJson.requireText(p,"name")));edit(m,s,p);return info(m.getCurrentScene(),s);
                }));
        r.register(write("surface.update","Изменить проекционную плоскость")
                .description("Меняет только переданные поля. Размеры 1..1000000 мм, разрешение 1..100000 px; "
                        + "положительный heightMultiplier до 1000. colorA/colorB задаются вместе и включают CUSTOM. "
                        + "hiddenInSetup влияет только на план Сетапа. notes='' очищает примечания. Один Ctrl+Z.")
                .params(properties(params(),true).build()).handler((c,p)-> {var m=c.model();var s=surface(m,p);edit(m,s,p);return info(m.getCurrentScene(),s);}));
        r.register(write("surface.projectors.set","Назначить проекторы и линзы плоскости")
                .description("Полностью заменяет список projectors; [] очищает. Каждый presetId — оборудование "
                        + "CUSTOM категории «Проекторы», lensCardId — карта именно этого пресета, необязателен. "
                        + "count 1..999, note необязателен. Порядок/повтор строк допустимы. Эти строки описывают "
                        + "оборудование плоскости, а не позиции отдельных 3D-проекторов. Один Ctrl+Z.")
                .params(params().array("projectors","Полный список до 1000 строк",true,ApiJson.object()
                        .string("presetId","Проектор из библиотеки",true).string("lensCardId","Линза/карта пресета",false)
                        .integer("count","Количество 1..999, по умолчанию 1",false).string("note","Примечание",false).build()).build())
                .handler((c,p)-> {
                    var m=c.model();var s=surface(m,p);if(p.path("projectors").size()>1000)throw ApiException.badRequest("Не более 1000 строк проекторов");var rows=new ArrayList<SurfaceProjector>();
                    for(var row:p.path("projectors")) {
                        String id=ApiJson.requireText(row,"presetId");var preset=m.getEquipmentPresets().stream().filter(v->v.getId().equals(id)&&isProjector(v)).findFirst().orElseThrow(()->ApiException.notFound("Нет проектора "+id));
                        String lens=row.has("lensCardId")?ApiJson.requireText(row,"lensCardId"):null;if(lens!=null&&preset.getCards().stream().noneMatch(v->v.getId().equals(lens)))throw ApiException.notFound("Нет линзы в выбранном проекторе: "+lens);
                        var projector=new SurfaceProjector(id,lens,MountOps.integer(row,"count",1,1,999));if(row.has("note"))projector.setNote(text(row,"note",10000));rows.add(projector);
                    }
                    m.updateProjectionSurface(s,"Проекторы плоскости",()->s.setProjectors(rows));return info(m.getCurrentScene(),s);
                }));
        r.register(write("surface.duplicate","Дублировать плоскость")
                .description("Полная независимая копия свойств/проекторов с новым id; та же группа, справа от "
                        + "исходника с зазором 200 мм. Размещения на канвасах/в 3D и маппинги не копируются. "
                        + "name необязателен, иначе имя с «(копия)». Один Ctrl+Z.")
                .params(params().string("name","Имя копии",false).build()).handler((c,p)-> {
                    var m=c.model();var copy=m.duplicateProjectionSurface(surface(m,p));if(p.has("name"))m.renameProjectionSurface(copy,ProjectLifecycleOps.name(ApiJson.requireText(p,"name")));return info(m.getCurrentScene(),copy);
                }));
        r.register(write("surface.delete","Удалить плоскости")
                .description("Пакет уникальных surfaceIds. Удаляет плоскости, размещения на канвасах/в 3D и участки маппинга, "
                        + "опустевшие группы; проверяет все id до удаления. Один Ctrl+Z. Ответ — surface.list.")
                .params(members().build()).handler((c,p)-> {var m=c.model();for(var s:surfaces(m.getCurrentScene(),p))m.deleteProjectionSurface(s);return list(m.getCurrentScene());}));
        r.register(write("surface.groups.create","Сгруппировать плоскости")
                .description("Новая группа для surfaceIds; переносит из прежних групп, удаляет опустевшие. "
                        + "Группы плоскостей отдельны от групп LED-экранов. Один Ctrl+Z; ответ surface.list.")
                .params(members().string("name","Имя группы",true).build()).handler((c,p)-> {var m=c.model();m.groupSurfaces(m.getCurrentScene(),surfaces(m.getCurrentScene(),p),ProjectLifecycleOps.name(ApiJson.requireText(p,"name")));return list(m.getCurrentScene());}));
        r.register(write("surface.groups.update","Настроить группу плоскостей")
                .description("name, tagColor, collapsed и hiddenInSetup её плоскостей. Цвет применяется ко всем "
                        + "членам; NONE снимает метку. Один Ctrl+Z; ответ surface.list.")
                .params(groupParams().string("name","Имя",false).enumString("tagColor","Цвет метки",false,names(ScreenTagColor.values()))
                        .bool("collapsed","Свёрнута в дереве",false).bool("hiddenInSetup","Скрытие всех членов на плане",false).build()).handler((c,p)-> {
                    var m=c.model();var s=m.getCurrentScene();var g=group(s,ApiJson.requireText(p,"groupId"));
                    if(p.has("name"))m.renameSurfaceGroup(g,ProjectLifecycleOps.name(ApiJson.requireText(p,"name")));
                    if(p.has("tagColor"))m.setSurfaceGroupColor(s,g,ScreenTagColor.valueOf(p.path("tagColor").asText()));
                    if(p.has("collapsed"))m.setSurfaceGroupCollapsed(g,p.path("collapsed").asBoolean());
                    if(p.has("hiddenInSetup"))m.setSurfacesHiddenInSetup(s,s.surfacesOf(g),p.path("hiddenInSetup").asBoolean());return list(s);
                }));
        r.register(write("surface.groups.assign","Перенести плоскости в группу")
                .description("surfaceIds + groupId или ungroup=true. При переносе наследуется цвет группы, "
                        + "при выводе текущая метка сохраняется. Пустые группы удаляются. Один Ctrl+Z.")
                .params(members().string("groupId","Целевая группа",false).bool("ungroup","Вывести из групп",false).build()).handler((c,p)-> {
                    var m=c.model();var s=m.getCurrentScene();var members=surfaces(s,p);boolean ungroup=p.path("ungroup").asBoolean();if(ungroup==p.has("groupId"))throw ApiException.badRequest("Нужен groupId или ungroup=true");
                    if(ungroup)m.ungroupSurfaces(s,members);else m.addSurfacesToGroup(s,members,group(s,ApiJson.requireText(p,"groupId")));return list(s);
                }));
        r.register(write("surface.groups.delete","Распустить группу плоскостей")
                .description("Снимает группу, сохраняет плоскости, их метки и размещения. Один Ctrl+Z; ответ surface.list.")
                .params(groupParams().build()).handler((c,p)-> {var m=c.model();var s=m.getCurrentScene();m.dissolveSurfaceGroups(s,List.of(group(s,ApiJson.requireText(p,"groupId"))));return list(s);}));
        r.register(write("surface.fromScreens","Преобразовать LED-экраны в плоскости")
                .description("Штатное преобразование с сохранением id, маски/метки/примечаний и размещений на "
                        + "канвасах/в 3D. Прямоугольник по видимым индексам сетки и ОСНОВНОМУ типу кабинета; "
                        + "не повторяет смешанные размеры, изгибы, вырезы, повороты/смещения ячеек. Стирает "
                        + "кабинеты, контроллеры, монтаж, звенья цепочек и связанные блоки схемы; другие порты "
                        + "сохраняют физическую привязку. Нужен discardEngineering=true. Один Ctrl+Z.")
                .params(ScreenEngineeringOps.sceneParams().array("screenIds","Уникальные LED-экраны",true,ScreenEngineeringOps.stringItem())
                        .bool("discardEngineering","Явно разрешить потерю инженерных деталей",true).build()).handler((c,p)-> {
                    if(!p.path("discardEngineering").asBoolean())throw ApiException.badRequest("Преобразование требует discardEngineering=true");var m=c.model();var s=m.getCurrentScene();
                    return m.convertScreensToSurfaces(ScreenEngineeringOps.screens(s,p)).stream().map(v->info(s,v)).toList();
                }));
        r.register(write("surface.toScreen","Преобразовать плоскость в LED-экран")
                .description("Сохраняет id, имя/позицию (если не переопределены), маску/метку/примечания, размещения "
                        + "на канвасах/в 3D. Размер/разрешение нового экрана задаются cabinetTypeId и rows×cols; "
                        + "цепочки/монтаж создаются заново. Назначения проекторов/группа плоскости теряются: нужен "
                        + "discardProjectors=true, если projectors не пуст. Один Ctrl+Z, ответ как scene.get.screens[].")
                .params(params().string("cabinetTypeId","Тип кабинета",true).integer("rows","Ряды ≥1",true).integer("cols","Столбцы ≥1",true)
                        .string("name","Новое имя",false).number("posXMm","Новый X, мм",false).number("posYMm","Новый Y, мм",false)
                        .enumString("mountType","Монтаж, по умолчанию RIGGED",false,names(ScreenMountType.values())).bool("discardProjectors","Разрешить потерю назначений проекторов",false).build())
                .handler((c,p)-> {
                    var m=c.model();var s=surface(m,p);int rows=MountOps.integer(p,"rows",-1,1,100000),cols=MountOps.integer(p,"cols",-1,1,100000);if((long)rows*cols>100000)throw ApiException.badRequest("Не более 100000 ячеек");
                    if(!s.getProjectors().isEmpty()&&!p.path("discardProjectors").asBoolean())throw new ApiException(409,"projectors_assigned","Нужен discardProjectors=true");
                    String type=ApiJson.requireText(p,"cabinetTypeId");if(m.getWorkspace().cabinetTypeById(type)==null)throw ApiException.notFound("Нет типа кабинета "+type);
                    var screen=m.convertSurfaceToScreen(s,p.has("name")?ProjectLifecycleOps.name(ApiJson.requireText(p,"name")):s.getName(),type,rows,cols,
                            number(p,"posXMm",s.getPosXMm(),-1e9,1e9),number(p,"posYMm",s.getPosYMm(),-1e9,1e9),ScreenMountType.valueOf(p.path("mountType").asText("RIGGED")));return ProjectOps.summary(m,screen);
                }));
    }
    private static ApiOperation.Builder write(String name,String title){return ApiOperation.op(name,ApiScope.WRITE).title(title).sceneGuard().structural().undoScreens((c,p)->new ArrayList<>(c.model().getCurrentScene().getScreens()));}
    private static ApiJson.SchemaBuilder params(){return ScreenEngineeringOps.sceneParams().string("surfaceId","Плоскость сцены",true);}
    private static ApiJson.SchemaBuilder members(){return ScreenEngineeringOps.sceneParams().array("surfaceIds","Уникальные плоскости",true,ScreenEngineeringOps.stringItem());}
    private static ApiJson.SchemaBuilder groupParams(){return ScreenEngineeringOps.sceneParams().string("groupId","Группа плоскостей",true);}
    private static String[] names(Enum<?>[] values){return Arrays.stream(values).map(Enum::name).toArray(String[]::new);}
    private static ApiJson.SchemaBuilder properties(ApiJson.SchemaBuilder b,boolean name) {
        if(name)b.string("name","Имя",false);return b.number("widthMm","Ширина мм",false).number("heightMm","Высота мм",false).number("depthMm","Толщина мм",false)
                .integer("resolutionWidth","Разрешение X, px",false).integer("resolutionHeight","Разрешение Y, px",false)
                .number("posXMm","X плана, мм",false).number("posYMm","Y плана вниз, мм",false).enumString("background","Цветовой пресет",false,names(MaskColorPreset.values()))
                .integer("colorA","Первый RGB 0..16777215",false).integer("colorB","Второй RGB",false).bool("mesh","Маска-сетка",false)
                .integer("heightMultiplier","Множитель высоты 1..1000",false).enumString("tagColor","Метка",false,names(ScreenTagColor.values()))
                .bool("hiddenInSetup","Скрыта на плане",false).string("notes","Примечания; пусто — очистить",false);
    }
    private static void edit(AppModel m,ProjectionSurface s,JsonNode p) {
        double width=number(p,"widthMm",s.getWidthMm(),1,1e6),height=number(p,"heightMm",s.getHeightMm(),1,1e6),depth=number(p,"depthMm",s.getDepthMm(),1,1e6);
        double x=number(p,"posXMm",s.getPosXMm(),-1e9,1e9),y=number(p,"posYMm",s.getPosYMm(),-1e9,1e9);
        int rw=MountOps.integer(p,"resolutionWidth",s.getResolutionWidth(),1,100000),rh=MountOps.integer(p,"resolutionHeight",s.getResolutionHeight(),1,100000),mult=MountOps.integer(p,"heightMultiplier",s.getMaskHeightMultiplier(),1,1000);
        boolean custom=p.has("colorA")||p.has("colorB");if(custom&&(!p.has("colorA")||!p.has("colorB")))throw ApiException.badRequest("Нужны colorA и colorB вместе");
        if(custom&&p.has("background")&&!p.path("background").asText().equals("CUSTOM"))throw ApiException.badRequest("Свои цвета требуют CUSTOM");
        Integer a=custom?Integer.valueOf(MountOps.integer(p,"colorA",0,0,0xffffff)):s.getMaskColorA(),b=custom?Integer.valueOf(MountOps.integer(p,"colorB",0,0,0xffffff)):s.getMaskColorB();
        String notes=p.has("notes")?text(p,"notes",100000):s.getNotes();if(p.has("name"))m.renameProjectionSurface(s,ProjectLifecycleOps.name(ApiJson.requireText(p,"name")));
        m.updateProjectionSurface(s,"Параметры плоскости",()-> {
            s.setWidthMm(width);s.setHeightMm(height);s.setDepthMm(depth);s.setResolutionWidth(rw);s.setResolutionHeight(rh);s.setPosXMm(x);s.setPosYMm(y);s.setMaskHeightMultiplier(mult);
            if(custom){s.setMaskColorA(a);s.setMaskColorB(b);s.setBackground(MaskColorPreset.CUSTOM);}else if(p.has("background"))s.setBackground(MaskColorPreset.valueOf(p.path("background").asText()));
            if(p.has("mesh"))s.setMaskMesh(p.path("mesh").asBoolean());if(p.has("tagColor"))s.setTagColor(ScreenTagColor.valueOf(p.path("tagColor").asText()));
            if(p.has("hiddenInSetup"))s.setHiddenInSetup(p.path("hiddenInSetup").asBoolean());s.setNotes(notes);
        });
    }
    private static double number(JsonNode p,String key,double def,double min,double max){double v=p.has(key)?p.path(key).asDouble():def;if(!Double.isFinite(v)||v<min||v>max)throw ApiException.badRequest(key+": "+min+".."+max);return v;}
    private static String text(JsonNode p,String key,int max){String value=p.path(key).asText();if(value.length()>max)throw ApiException.badRequest(key+": не более "+max+" символов");return value.isEmpty()?null:value;}
    private static boolean isProjector(EquipmentPreset p){return p.getCategory()==SchemaNodeType.CUSTOM&&p.getCustomCategoryLabel()!=null&&SurfaceProjector.LIBRARY_CATEGORY.equalsIgnoreCase(p.getCustomCategoryLabel().trim());}
    private static ProjectionSurface surface(AppModel m,JsonNode p){return surface(MaskEditOps.scene(m,p),ApiJson.requireText(p,"surfaceId"));}
    private static ProjectionSurface surface(Scene s,String id){return s.getProjectionSurfaces().stream().filter(v->v.getId().equals(id)).findFirst().orElseThrow(()->ApiException.notFound("Нет плоскости "+id));}
    private static List<ProjectionSurface> surfaces(Scene s,JsonNode p){return ScreenEngineeringOps.ids(p.path("surfaceIds")).stream().map(id->surface(s,id)).toList();}
    private static SurfaceGroup group(Scene s,String id){return s.getSurfaceGroups().stream().filter(v->v.getId().equals(id)).findFirst().orElseThrow(()->ApiException.notFound("Нет группы плоскостей "+id));}
    private static ObjectNode list(Scene s){var n=ApiJson.MAPPER.createObjectNode().put("formatVersion",1);n.set("surfaces",ApiJson.MAPPER.valueToTree(s.getProjectionSurfaces().stream().map(v->info(s,v)).toList()));n.set("groups",ApiJson.MAPPER.valueToTree(s.getSurfaceGroups()));return n;}
    private static ObjectNode info(Scene scene,ProjectionSurface s) {
        ObjectNode n=ApiJson.MAPPER.valueToTree(s);n.put("formatVersion",1);var refs=n.putObject("references");
        refs.set("canvasIds",ApiJson.MAPPER.valueToTree(scene.getCanvases().stream().filter(v->v.getPlacements().stream().anyMatch(p->s.getId().equals(p.getScreenId()))).map(ContentCanvas::getId).toList()));
        refs.set("stageLayoutIds",ApiJson.MAPPER.valueToTree(scene.getStageVizLayouts().stream().filter(v->v.getPlacements().stream().anyMatch(p->s.getId().equals(p.getScreenId()))).map(StageVizLayout::getId).toList()));
        refs.set("mappingIds",ApiJson.MAPPER.valueToTree(scene.getContentMappings().stream().filter(v->v.getRects().stream().anyMatch(p->s.getId().equals(p.getScreenId()))).map(ContentMapping::getId).toList()));return n;
    }
}
