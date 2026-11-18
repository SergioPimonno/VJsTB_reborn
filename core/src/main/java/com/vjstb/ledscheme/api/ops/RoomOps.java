package com.vjstb.ledscheme.api.ops;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.vjstb.ledscheme.api.*;
import com.vjstb.ledscheme.model.*;
import com.vjstb.ledscheme.service.*;
import com.vjstb.ledscheme.service.room.*;
import java.util.*;

/** Planner commands use its shared per-layout undo/redo history, not the scene's screen history. */
public final class RoomOps {
    private RoomOps() { }
    @FunctionalInterface interface Edit { Object apply(AppModel m,ControlRoomLayout l,RoomLibraryAdapter cat,JsonNode p); }
    public static void register(ApiRegistry r) {
        r.register(read("room.catalog","Каталог планера","Нормализованные позиции: габариты в см, юниты/доли ширины, мощность/вес, части, missing. "
                        + "Условные размеры при missing не считать подтверждёнными. offset/limit для полного обхода, чтение без синхронизации сервера.")
                .params(ApiJson.object().string("query","Поиск имени",false).enumString("type","Тип поведения",false,enums(RoomItemSpec.Type.values())).integer("offset","Отступ",false).integer("limit","1..200",false).build())
                .handler((c,p)-> {var all=RoomLibraryAdapter.of(c.model()).all().stream().filter(s->!p.has("type")||s.type().name().equals(p.path("type").asText())).filter(s->s.name().toLowerCase(Locale.ROOT).contains(p.path("query").asText("").toLowerCase(Locale.ROOT))).toList();int offset=integer(p,"offset",0,0,Integer.MAX_VALUE),limit=integer(p,"limit",50,1,200),end=(int)Math.min(all.size(),(long)offset+limit);var n=ApiJson.MAPPER.createObjectNode().put("formatVersion",1).put("total",all.size());n.set("records",tree(all.subList(Math.min(offset,all.size()),end)));n.set("nextOffset",end<all.size()?ApiJson.MAPPER.getNodeFactory().numberNode(end):ApiJson.MAPPER.nullNode());return n;}));
        r.register(read("room.list","Раскладки пультовой","Полные сохранённые раскладки; сантиметры, без изменения выбранного окна.").params(sceneParams().build()).handler((c,p)->tree(MaskEditOps.scene(c.model(),p).getControlRoomLayouts())));
        r.register(read("room.get","Раскладка и расчёт пультовой","formatVersion=1, layout, calculation (нагрузки, габариты, предупреждения, кофр мелочи), history. "
                        + "Чтение не исправляет и не перемещает объекты; xCm/yCm — сантиметры от левого верхнего угла, центр предмета.")
                .params(params().build()).handler((c,p)->info(c.model(),layout(c.model(),p))));
        r.register(read("room.spec","Спецификация пультовой","Текст как в кнопке копирования спецификации UI. Без буфера обмена, файлов и изменения раскладки.")
                .params(params().build()).handler((c,p)-> {var l=layout(c.model(),p);var cat=RoomLibraryAdapter.of(c.model());return ApiJson.MAPPER.createObjectNode().put("text",RoomSpecText.of(l,cat,RoomPlanCalc.calc(l,cat)));}));
        r.register(lifecycle("room.create","Создать раскладку пультовой","Пустая раскладка 700×450 см, имя уникализируется. Как в UI, жизненный цикл раскладок без Ctrl+Z; окно не переключается.")
                .params(sceneParams().string("name","Имя",true).build()).handler((c,p)->info(c.model(),c.model().addControlRoomLayout(name(p,"name")))));
        r.register(lifecycle("room.rename","Переименовать раскладку","Имя уникализируется как в UI. Не входит в историю содержимого раскладки.").params(params().string("name","Имя",true).build())
                .handler((c,p)-> {var l=layout(c.model(),p);idle(c.model(),l);c.model().renameControlRoomLayout(l,name(p,"name"));return info(c.model(),l);}));
        r.register(lifecycle("room.duplicate","Копировать раскладку пультовой","Независимая копия после оригинала с новым layoutId; внутренние id локальны для раскладки. Имя необязательно, без Ctrl+Z.")
                .params(params().string("name","Имя копии",false).build()).handler((c,p)-> {var m=c.model();var l=layout(m,p);idle(m,l);String name=p.has("name")?name(p,"name"):null;var copy=m.duplicateControlRoomLayout(l);if(name!=null)m.renameControlRoomLayout(copy,name);return info(m,copy);}));
        r.register(lifecycle("room.delete","Удалить раскладку пультовой","Удаляет всё содержимое этой раскладки; другие варианты сохраняются. Без Ctrl+Z: при необходимости сначала room.duplicate.")
                .params(params().build()).handler((c,p)-> {var m=c.model();var l=layout(m,p);idle(m,l);m.deleteControlRoomLayout(l);return tree(m.getCurrentScene().getControlRoomLayouts());}));
        edit(r,"room.update","Размер помещения","Частичная правка roomWidthCm/roomDepthCm, 100..6000 см (как UI 1..60 м). Объекты не масштабируются.",params().number("roomWidthCm","Ширина см",false).number("roomDepthCm","Глубина см",false),(m,l,cat,p)-> {l.setRoomWidthCm(number(p,"roomWidthCm",l.getRoomWidthCm(),100,6000));l.setRoomDepthCm(number(p,"roomDepthCm",l.getRoomDepthCm(),100,6000));return null;});
        for(String op:List.of("undo","redo"))r.register(lifecycle("room."+op,op.equals("undo")?"Отменить правку пультовой":"Вернуть правку пультовой","Общая с окном история этой раскладки, до 60 снимков. Не использовать model.undo. "
                        + "Может отменить ручную правку инженера; передавайте актуальную baseRevision и проверяйте контекст.").params(params().build()).handler((c,p)-> {var m=c.model();var l=layout(m,p);idle(m,l);var h=m.roomHistory(l);boolean changed=op.equals("undo")?h.undo(l):h.redo(l);if(changed)m.controlRoomLayoutEdited();return info(m,l);}));
        edit(r,"room.add","Добавить оборудование в пультовую","ref из room.catalog. mode=AUTO (как кнопка +), PLAN (план с привязкой), ELEVATION (вид спереди), BOX (мелочь в кофр). "
                        + "AUTO может положить блок сверху стопкой при нехватке места; результат action содержит selection/message, UI-выбор не меняется.",
                params().object("ref","Библиотечная ссылка",true,refSchema()).enumString("mode","Способ размещения",false,"AUTO","PLAN","ELEVATION","BOX")
                        .string("targetTowerId","Для AUTO выбранная башня; без id первая",false).bool("frontView","AUTO: вид спереди",false).number("xCm","Центр X для PLAN/ELEVATION",false).number("yCm","Центр Y для PLAN",false).number("bottomCm","Высота низа для ELEVATION",false),
                (m,l,cat,p)-> {var spec=spec(cat,ref(p.path("ref")));String mode=p.path("mode").asText("AUTO");if(p.has("targetTowerId"))tower(l,p.path("targetTowerId").asText());var added=switch(mode){
                    case "PLAN"->RoomEditor.dropOnPlan(l,cat,spec,requiredNumber(p,"xCm",-1e5,1e5),requiredNumber(p,"yCm",-1e5,1e5));
                    case "ELEVATION"->RoomEditor.dropOnElevation(l,cat,spec,requiredNumber(p,"xCm",-1e5,1e5),requiredNumber(p,"bottomCm",-1e5,1e5));
                    case "BOX"->{if(spec.type()!=RoomItemSpec.Type.LOOSE)throw ApiException.badRequest("В кофр мелочи добавляется LOOSE");var item=RoomEditor.addLooseToBox(l,spec.ref());yield new RoomEditor.Added(RoomSelection.loose(item.getId()),"В кофре мелочи");}
                    default->RoomEditor.addFromLibrary(l,cat,spec,p.has("targetTowerId")?RoomSelection.tower(p.path("targetTowerId").asText()):null,p.path("frontView").asBoolean());};if(added==null)throw ApiException.badRequest("Тип не поддерживает такое размещение");return added;});
        edit(r,"room.remove","Удалить объект пультовой","objectId башни/предмета/мебели/мелочи/трассы. Удаление трассы переводит привязанную мелочь в FREE на прежних координатах.",params().string("objectId","Объект",true),(m,l,cat,p)-> {RoomEditor.removeSelection(l,selection(l,ApiJson.requireText(p,"objectId")));return null;});
        edit(r,"room.tower.update","Настроить башню","Имя/буква, положение, поворот 0/90/180/270, lay=AUTO/ON/UNDER. snap=true по умолчанию привязывает позицию как UI; false — точно.",
                pose(params().string("towerId","Башня",true)).string("name","Имя",false).string("tag","Буква/метка",false).enumString("lay","Положение к опоре",false,"AUTO","ON","UNDER"),(m,l,cat,p)-> {
                    var t=tower(l,ApiJson.requireText(p,"towerId"));double x=number(p,"xCm",t.getXCm(),-1e5,1e5),y=number(p,"yCm",t.getYCm(),-1e5,1e5);if(p.has("xCm")||p.has("yCm")){if(p.path("snap").asBoolean(true))RoomEditor.moveTower(l,t.getId(),x,y);else{t.setXCm(x);t.setYCm(y);}}
                    if(p.has("rotation"))t.setRotation(rotation(p));if(p.has("name"))t.setName(label(p,"name"));if(p.has("tag"))t.setTag(label(p,"tag"));if(p.has("lay"))t.setLay(p.path("lay").asText().equals("AUTO")?null:RoomTower.Lay.valueOf(p.path("lay").asText()));return null;});
        edit(r,"room.furniture.update","Поставить мебель/станок/монитор","Положение, поворот и onTop для станка-стола. Привязка как в UI; onTop для других типов отклоняется.",pose(params().string("furnitureId","Объект плана",true)).bool("onTop","Станок-стол",false),(m,l,cat,p)-> {
            var f=furniture(l,ApiJson.requireText(p,"furnitureId"));double x=number(p,"xCm",f.getXCm(),-1e5,1e5),y=number(p,"yCm",f.getYCm(),-1e5,1e5);if(p.has("xCm")||p.has("yCm")){if(p.path("snap").asBoolean(true))RoomEditor.moveFurniture(l,cat,f.getId(),x,y);else{f.setXCm(x);f.setYCm(y);}}if(p.has("rotation"))f.setRotation(rotation(p));if(p.has("onTop")){if(cat.resolve(f.getRef()).type()!=RoomItemSpec.Type.DECK)throw ApiException.badRequest("onTop только для станка");f.setOnTop(p.path("onTop").asBoolean());}return null;});
        var overrides=params().string("furnitureId","Объект плана",true).string("name","Имя только этого объекта",false).array("clear","Снять выбранные переопределения",false,ApiJson.MAPPER.createObjectNode().put("type","string"));
        for(String key:List.of("widthCm","depthCm","heightCm","weightKg","powerW"))overrides.number(key,key+" только этого объекта",false);
        edit(r,"room.furniture.overrides","Габариты отдельного объекта","Частичные переопределения name/widthCm/depthCm/heightCm/weightKg/powerW. clear — имена полей для возврата к библиотеке; "
                + "значение и clear одного поля несовместимы. Общая/личная библиотека не меняется.",overrides,(m,l,cat,p)-> {
            var f=furniture(l,ApiJson.requireText(p,"furnitureId"));var o=f.getOverrides()==null?new RoomOverrides():f.getOverrides();var clear=new HashSet<String>();for(var n:p.path("clear")){String key=n.asText();if(!List.of("name","widthCm","depthCm","heightCm","weightKg","powerW").contains(key)||p.has(key))throw ApiException.badRequest("Неверное/одновременно заданное поле clear: "+key);clear.add(key);}
            if(p.has("name")||clear.contains("name"))o.setName(clear.contains("name")?null:label(p,"name"));
            if(p.has("widthCm")||clear.contains("widthCm"))o.setWidthCm(clear.contains("widthCm")?null:number(p,"widthCm",0,0.01,1e5));
            if(p.has("depthCm")||clear.contains("depthCm"))o.setDepthCm(clear.contains("depthCm")?null:number(p,"depthCm",0,0.01,1e5));
            if(p.has("heightCm")||clear.contains("heightCm"))o.setHeightCm(clear.contains("heightCm")?null:number(p,"heightCm",0,0.01,1e5));
            if(p.has("weightKg")||clear.contains("weightKg"))o.setWeightKg(clear.contains("weightKg")?null:number(p,"weightKg",0,0,1e6));
            if(p.has("powerW")||clear.contains("powerW"))o.setPowerW(clear.contains("powerW")?null:number(p,"powerW",0,0,1e9));f.setOverrides(o);return null;});
        edit(r,"room.loose.update","Разместить мелочь","mode=FREE/RUN/BOX; RUN требует runId и sCm вдоль трассы от начала; FREE — xCm/yCm. "
                        + "Для привязки к ближайшей трассе задайте FREE + snapToRun=true. Без смены mode частичная правка полей текущего режима.",
                params().string("looseId","Предмет",true).enumString("mode","Режим",false,"FREE","RUN","BOX").string("runId","Трасса",false).number("sCm","Расстояние от начала см",false).number("xCm","X см",false).number("yCm","Y см",false).bool("snapToRun","FREE: привязать к трассе в 30 см",false),
                (m,l,cat,p)-> {var item=loose(l,ApiJson.requireText(p,"looseId"));var mode=p.has("mode")?RoomLooseItem.Mode.valueOf(p.path("mode").asText()):item.getMode();var here=RoomEditor.locationOf(l,item);
                    switch(mode){case BOX->{if(p.has("xCm")||p.has("yCm")||p.has("runId")||p.has("sCm")||p.path("snapToRun").asBoolean())throw ApiException.badRequest("BOX без координат/трассы");RoomEditor.setLooseMode(l,item,mode,null);}
                        case FREE->{if(p.has("runId")||p.has("sCm"))throw ApiException.badRequest("FREE без runId/sCm");double x=number(p,"xCm",here.getX(),-1e5,1e5),y=number(p,"yCm",here.getY(),-1e5,1e5);RoomEditor.setLooseMode(l,item,mode,null);item.setXCm(x);item.setYCm(y);if(p.path("snapToRun").asBoolean())RoomEditor.dropLoose(l,item,x,y);}
                        case RUN->{if(p.has("xCm")||p.has("yCm")||p.path("snapToRun").asBoolean())throw ApiException.badRequest("RUN использует runId/sCm");String id=p.has("runId")?ApiJson.requireText(p,"runId"):item.getRunId();var run=run(l,id);double distance=number(p,"sCm",item.getSCm()==null?0:item.getSCm(),0,RoomRunMath.length(run));item.setMode(mode);item.setRunId(id);item.setSCm(distance);item.setXCm(null);item.setYCm(null);}}
                    return null;});
        edit(r,"room.elevation.place","Поставить объект на виде спереди","objectId башни или мебели; xCm и bottomCm — координаты отпускания. Штатный подбор опоры/пола, ON/UNDER и станка-стола.",params().string("objectId","Башня/мебель",true).number("xCm","Центр X см",true).number("bottomCm","Высота низа см",true),(m,l,cat,p)-> {
            var sel=selection(l,ApiJson.requireText(p,"objectId"));if(sel.type()!=RoomSelection.Type.TOWER&&sel.type()!=RoomSelection.Type.FURN)throw ApiException.badRequest("Нужна башня или мебель");var snap=RoomEditor.elevationSnap(l,cat,sel.type(),sel.id(),requiredNumber(p,"xCm",-1e5,1e5),requiredNumber(p,"bottomCm",-1e5,1e5));RoomEditor.applyElevation(l,sel.type(),sel.id(),snap);return snap;});
        edit(r,"room.run.create","Создать кабельную трассу","kind=optic/sdi/net/pwr/misc, points[{x,y}] в см, 2..1000 вершин. snap=true по умолчанию привязывает к стенам/шагу UI; false — точно.",runFields(params(),true),(m,l,cat,p)-> {var points=points(l,p);var run=RoomEditor.addRun(l,RoomRunKind.of(p.path("kind").asText("misc")),points);if(p.has("name"))run.setName(name(p,"name"));return Map.of("runId",run.getId());});
        edit(r,"room.run.update","Изменить кабельную трассу","Частичная правка имени/типа, полная замена points. Привязанные предметы сохраняют расстояние от начала; положение после конца ограничено концом трассы.",runFields(params().string("runId","Трасса",true),false),(m,l,cat,p)-> {var run=run(l,ApiJson.requireText(p,"runId"));if(p.has("points"))run.setPoints(points(l,p));if(p.has("kind"))run.setKind(p.path("kind").asText());if(p.has("name"))run.setName(name(p,"name"));return null;});
        edit(r,"room.run.reverse","Развернуть направление трассы","Меняет начало/конец и расстояния привязанной мелочи, сохраняя физические положения.",params().string("runId","Трасса",true),(m,l,cat,p)-> {RoomRunMath.reverse(run(l,ApiJson.requireText(p,"runId")),l.getLoose());return null;});
        RoomRackOps.register(r);
    }
    static ApiOperation.Builder read(String name,String title,String desc){return ApiOperation.op(name,ApiScope.READ).module(Modules.PLANNER).title(title).description(desc);}
    static ApiOperation.Builder lifecycle(String name,String title,String desc){return ApiOperation.op(name,ApiScope.WRITE).module(Modules.PLANNER).title(title).description(desc).sceneGuard().ownUndo();}
    static void edit(ApiRegistry registry,String name,String title,String desc,ApiJson.SchemaBuilder schema,Edit edit){registry.register(lifecycle(name,title,desc+" Одна запись общей с окном истории room.undo/redo; model.undo не применять. Ответ room.get + action.").params(schema.build()).handler((c,p)-> {
        var m=c.model();var l=layout(m,p);idle(m,l);var cat=RoomLibraryAdapter.of(m);var history=m.roomHistory(l);
        var out=history.editAtomically(l,()->{var action=edit.apply(m,l,cat,p);var result=info(m,l);result.set("action",tree(action));return result;});
        ((ObjectNode)out.path("history")).put("undo",history.canUndo()).put("redo",history.canRedo());m.controlRoomLayoutEdited();return out;}));}
    static ApiJson.SchemaBuilder sceneParams(){return ScreenEngineeringOps.sceneParams();}
    static ApiJson.SchemaBuilder params(){return sceneParams().string("layoutId","Раскладка пультовой",true);}
    static ObjectNode refSchema(){return ApiJson.object().enumString("kind","Категория ссылки",true,enums(RoomLibRef.Kind.values())).string("id","Id библиотеки",true).build();}
    static RoomLibRef ref(JsonNode p){return new RoomLibRef(RoomLibRef.Kind.valueOf(ApiJson.requireText(p,"kind")),ApiJson.requireText(p,"id"));}
    static RoomItemSpec spec(RoomCatalog cat,RoomLibRef ref){return cat.all().stream().filter(v->v.ref().equals(ref)).findFirst().orElseThrow(()->ApiException.notFound("Нет позиции в каталоге планера"));}
    static ControlRoomLayout layout(AppModel m,JsonNode p){return MaskEditOps.scene(m,p).getControlRoomLayouts().stream().filter(l->l.getId().equals(ApiJson.requireText(p,"layoutId"))).findFirst().orElseThrow(()->ApiException.notFound("Нет раскладки пультовой"));}
    static void idle(AppModel m,ControlRoomLayout l){if(m.roomHistory(l).isLive())throw new ApiException(409,"room_busy","Завершите перетаскивание в этой раскладке");}
    static ObjectNode info(AppModel m,ControlRoomLayout l){var n=ApiJson.MAPPER.createObjectNode().put("formatVersion",1);n.set("layout",tree(l));n.set("calculation",tree(RoomPlanCalc.calc(l,RoomLibraryAdapter.of(m))));var h=m.roomHistory(l);n.putObject("history").put("undo",h.canUndo()).put("redo",h.canRedo()).put("live",h.isLive()).put("limit",RoomHistory.LIMIT);return n;}
    static JsonNode tree(Object value){JsonNode n=ApiJson.MAPPER.valueToTree(value);normalizeCoordinates(n);return n;}
    private static void normalizeCoordinates(JsonNode n){if(n==null)return;if(n.isObject()){var o=(ObjectNode)n;for(String key:List.of("xcm","ycm","scm"))if(o.has(key))o.set(key.substring(0,1)+"Cm",o.remove(key));}for(var child:n)normalizeCoordinates(child);}
    static RoomTower tower(ControlRoomLayout l,String id){var t=RoomEditor.tower(l,id);if(t==null)throw ApiException.notFound("Нет башни");return t;}
    static RoomFurniture furniture(ControlRoomLayout l,String id){var f=RoomEditor.furniture(l,id);if(f==null)throw ApiException.notFound("Нет мебели/станка/монитора");return f;}
    static RoomLooseItem loose(ControlRoomLayout l,String id){var item=RoomEditor.loose(l,id);if(item==null)throw ApiException.notFound("Нет мелочи");return item;}
    static RoomRun run(ControlRoomLayout l,String id){var run=RoomEditor.run(l,id);if(run==null)throw ApiException.notFound("Нет трассы");return run;}
    static RoomSelection selection(ControlRoomLayout l,String id){if(RoomEditor.tower(l,id)!=null)return RoomSelection.tower(id);if(RoomEditor.furniture(l,id)!=null)return RoomSelection.furniture(id);if(RoomEditor.loose(l,id)!=null)return RoomSelection.loose(id);if(RoomEditor.run(l,id)!=null)return RoomSelection.run(id);var item=RoomEditor.locateItem(l,id);if(item!=null)return item.segment().isStack()?RoomSelection.stackItem(id,item.tower().getId(),item.segment().getId()):RoomSelection.rackItem(id,item.tower().getId(),item.segment().getId());throw ApiException.notFound("Нет объекта раскладки");}
    static double number(JsonNode p,String key,double def,double min,double max){double n=p.has(key)?p.path(key).asDouble():def;if(!Double.isFinite(n)||n<min||n>max)throw ApiException.badRequest(key+": "+min+".."+max);return n;}
    static double requiredNumber(JsonNode p,String key,double min,double max){if(!p.has(key))throw ApiException.badRequest("Нужен "+key);return number(p,key,0,min,max);}
    static int integer(JsonNode p,String key,int def,int min,int max){return (int)number(p,key,def,min,max);}
    static String name(JsonNode p,String key){return ProjectLifecycleOps.name(ApiJson.requireText(p,key));}
    static String label(JsonNode p,String key){String value=p.path(key).asText().trim();if(value.length()>200)throw ApiException.badRequest(key+": не более 200 символов");return value;}
    static String[] enums(Enum<?>[] values){return Arrays.stream(values).map(Enum::name).toArray(String[]::new);}
    private static int rotation(JsonNode p){int r=p.path("rotation").asInt();if(!List.of(0,90,180,270).contains(r))throw ApiException.badRequest("rotation: 0/90/180/270");return r;}
    private static ApiJson.SchemaBuilder pose(ApiJson.SchemaBuilder b){return b.number("xCm","Центр X см",false).number("yCm","Центр Y см",false).integer("rotation","0/90/180/270",false).bool("snap","Привязка позиции как в UI",false);}
    private static ApiJson.SchemaBuilder runFields(ApiJson.SchemaBuilder b,boolean points){return b.string("name","Имя трассы",false).enumString("kind","Тип трассы",false,"optic","sdi","net","pwr","misc").array("points","Вершины см",points,ApiJson.object().number("x","X см",true).number("y","Y см",true).build()).bool("snap","Привязка точек как в UI",false);}
    private static List<RoomPoint> points(ControlRoomLayout l,JsonNode p){var a=p.path("points");if(a.size()<2||a.size()>1000)throw ApiException.badRequest("2..1000 вершин");var points=new ArrayList<RoomPoint>();for(var row:a){double x=requiredNumber(row,"x",-1e5,1e5),y=requiredNumber(row,"y",-1e5,1e5);points.add(p.path("snap").asBoolean(true)?RoomRunMath.snapPoint(l.getRoomWidthCm(),l.getRoomDepthCm(),x,y):new RoomPoint(x,y));}return points;}
}
