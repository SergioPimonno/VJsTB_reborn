package com.vjstb.ledscheme.api.ops;

import com.fasterxml.jackson.databind.JsonNode;
import com.vjstb.ledscheme.api.*;
import com.vjstb.ledscheme.model.*;
import com.vjstb.ledscheme.service.*;
import java.util.*;

/** Manual structure editor. All linked screens are checkpointed because screen poses can propagate through attachments. */
public final class StructureManualOps {
    private StructureManualOps() { }
    public static void register(ApiRegistry r) {
        r.register(ApiOperation.op("screen.structure.group.check",ApiScope.READ).module(Modules.STRUCTURE).title("Проверить группу конструктива")
                .description("Предупреждения пересечений/расстановки и количество контактов/стяжек для screenIds "
                        + "одной сцены. Все размеры берутся из текущих деталей и пространственных поз. Без изменений.")
                .params(ScreenEngineeringOps.screensParams().build()).handler((c,p)-> {
                    AppModel m=c.model();var targets=ScreenEngineeringOps.screens(MaskEditOps.scene(m,p),p);
                    var result=ApiJson.MAPPER.createObjectNode();result.set("warnings",ApiJson.MAPPER.valueToTree(StructureLayoutMath.analyzeGroup(targets,m::typeOf,m.getWorkspace())));
                    result.put("tieContacts",StructureLayoutMath.tieContacts(targets,m::typeOf,m.getWorkspace()));
                    result.put("tieCount",StructureLayoutMath.tieCount(targets,m::typeOf,m.getWorkspace()));return result;
                }));
        r.register(write("screen.structure.manual.set","Режим расстановки башен")
                .description("enabled=true материализует автоматические положения башен. false возвращает авто-режим "
                        + "и очищает ручные позиции/исключения деталей, как UI. Один Ctrl+Z. Ответ structure.get.")
                .params(MaskEditOps.screenParams().bool("enabled","Ручная расстановка",true).build()).handler((c,p)-> {
                    AppModel m=c.model();Screen s=screen(m,p);boolean enabled=p.path("enabled").asBoolean();
                    if(enabled&&!s.isStructureManualLayout()) {
                        var curve=StructureCurveMath.curveOf(s,m.typeOf(s));var spec=StructureCurveMath.towerSpecOf(s,m.getWorkspace());
                        double gap=Math.max(StructureCurveMath.MIN_TOWER_GAP_MM,StructureCurveMath.effectiveGapMm(s.getStructureCurveType(),s.getStructureTowerGapMm()));
                        int count=StructureCurveMath.separateTowers(s)&&s.getStructureSeparateTowerCount()>0?s.getStructureSeparateTowerCount():StructureCurveMath.suggestTowerCount(curve,spec,gap);
                        capacity(s,count);
                    }
                    m.setStructureManualLayout(s,enabled);return StructureOps.inspect(m,s);
                }));
        r.register(write("screen.structure.tower.add","Добавить башню")
                .description("Новая башня ручной расстановки с номинальным комплектом деталей. anchorX/Z в мм "
                        + "в системе экрана; yawDeg — угол в плане. Ответ {towerIndex,structure}. Индексы могут измениться после удаления.")
                .params(MaskEditOps.screenParams().number("anchorXMm","X, мм",true).number("anchorZMm","Z, мм",true).number("yawDeg","Угол в плане",false).build())
                .handler((c,p)-> {
                    Screen s=manual(c.model(),p);capacity(s,s.getStructureTowerPlacements().size()+1);
                    int index=c.model().addStructureTower(s,p.path("anchorXMm").asDouble(),p.path("anchorZMm").asDouble(),p.path("yawDeg").asDouble(0));
                    return added(c.model(),s,index);
                }));
        r.register(write("screen.structure.tower.addFlush","Добавить башню встык")
                .description("Новая башня встык со стороной существующей (FRONT/BACK/LEFT/RIGHT), параллельно или "
                        + "под 90° (perpendicular=true). Ручной режим, один Ctrl+Z. Ответ {towerIndex,structure}.")
                .params(towerParams().enumString("side","Сторона целевой башни",true,ScreenEngineeringOps.names(StructureLayoutMath.Side.values()))
                        .bool("perpendicular","Перпендикулярно",false).build()).handler((c,p)-> {
                    Screen s=manual(c.model(),p);int index=tower(s,p);capacity(s,s.getStructureTowerPlacements().size()+1);
                    int added=c.model().addStructureTowerFlush(s,index,StructureLayoutMath.Side.valueOf(p.path("side").asText()),p.path("perpendicular").asBoolean());
                    return added(c.model(),s,added);
                }));
        r.register(write("screen.structure.tower.update","Положение и ширина башни")
                .description("Частичная правка ручной башни: положение мм, высота основания над землёй, yaw/pitch/roll "
                        + "в градусах. Углы нормализуются в (−180,180]. widthFrameTypeId (FRAME/SHORT_FRAME) задаёт "
                        + "ширину, resetWidth возвращает номинальную. Один Ctrl+Z. Ответ structure.get.")
                .params(towerParams().number("anchorXMm","X в системе экрана, мм",false).number("anchorZMm","Z, мм",false)
                        .number("elevationMm","Высота основания над землёй, мм",false).number("yawDeg","Поворот в плане",false)
                        .number("pitchDeg","Наклон вперёд/назад",false).number("rollDeg","Наклон вбок",false)
                        .string("widthFrameTypeId","Тип рамы ширины",false).bool("resetWidth","Номинальная ширина",false).build())
                .handler((c,p)-> {
                    AppModel m=c.model();Screen s=manual(m,p);int index=tower(s,p);var old=s.towerPlacementOf(index);
                    ScreenEngineeringOps.exclusive(p,"resetWidth","widthFrameTypeId");
                    String width=p.has("widthFrameTypeId")?frameType(m,ApiJson.requireText(p,"widthFrameTypeId")):null;
                    if(List.of("anchorXMm","anchorZMm","elevationMm","yawDeg","pitchDeg","rollDeg").stream().anyMatch(p::has))
                        m.setStructureTowerPose(s,index,p.path("anchorXMm").asDouble(old.getAnchorXMm()),p.path("anchorZMm").asDouble(old.getAnchorZMm()),
                                p.path("elevationMm").asDouble(old.getElevationMm()),p.path("yawDeg").asDouble(old.getYawDeg()),
                                p.path("pitchDeg").asDouble(old.getPitchDeg()),p.path("rollDeg").asDouble(old.getRollDeg()),true,true);
                    if(p.has("widthFrameTypeId")||p.path("resetWidth").asBoolean())m.setStructureTowerWidth(s,index,width);
                    return StructureOps.inspect(m,s);
                }));
        r.register(write("screen.structure.tower.delete","Удалить башни")
                .description("Удаляет towerIndices и их детали в ручном режиме; остальные индексы сдвигаются. "
                        + "Перечитайте structure.get. Один Ctrl+Z, ответ structure.get.")
                .params(MaskEditOps.screenParams().array("towerIndices","Уникальные индексы башен",true,ApiJson.MAPPER.createObjectNode().put("type","integer")).build())
                .handler((c,p)-> {
                    Screen s=manual(c.model(),p);ScreenEngineeringOps.arraySize(p.path("towerIndices"),200);Set<Integer> ids=new LinkedHashSet<>();
                    for(JsonNode n:p.path("towerIndices")){int i=n.asInt();if(s.towerPlacementOf(i)==null)throw ApiException.notFound("Нет башни "+i);if(!ids.add(i))throw ApiException.badRequest("Повтор индекса башни");}
                    c.model().removeStructureTowers(s,ids);return StructureOps.inspect(c.model(),s);
                }));
        r.register(write("screen.structure.tower.moveToScreen","Передать башню другому экрану")
                .description("Оба экрана текущей сцены в ручном режиме. Башня вместе с деталями, шириной и "
                        + "исключениями переходит к targetScreenId с сохранением мировой позы. Индексы исходника "
                        + "сдвигаются. Один Ctrl+Z на оба экрана. Ответ {towerIndex,source,target}.")
                .params(towerParams().string("targetScreenId","Новый владелец башни",true).build()).handler((c,p)-> {
                    AppModel m=c.model();Screen from=manual(m,p);int index=tower(from,p);Screen to=ScreenEngineeringOps.screen(m.getCurrentScene(),ApiJson.requireText(p,"targetScreenId"));
                    requireManual(to);if(from==to)throw ApiException.badRequest("Нужен другой целевой экран");capacity(to,to.getStructureTowerPlacements().size()+1);
                    int moved=m.moveStructureTowerToScreen(from,index,to);
                    var result=ApiJson.MAPPER.createObjectNode().put("towerIndex",moved);result.set("source",StructureOps.inspect(m,from));result.set("target",StructureOps.inspect(m,to));return result;
                }));
        r.register(write("screen.structure.pose.update","Положение экрана в конструктиве")
                .description("Частичная правка xMm/zMm/yawDeg в системе группы конструктива и elevationMm нижнего "
                        + "края экрана. Правка x/z/yaw разрывает собственную привязку; привязанные к нему экраны "
                        + "едут следом. Не меняет координаты сетапа/масок/канвасов. Один Ctrl+Z на всех затронутых.")
                .params(MaskEditOps.screenParams().number("xMm","X группы, мм",false).number("zMm","Z группы, мм",false)
                        .number("yawDeg","Угол в плане",false).number("elevationMm","Высота экрана 0..50000 мм",false).build()).handler((c,p)-> {
                    AppModel m=c.model();Screen s=screen(m,p);double elevation=MountOps.number(p,"elevationMm",s.getStructureScreenElevationMm(),0,50000);
                    if(p.has("xMm")||p.has("zMm")||p.has("yawDeg"))m.setStructureScreenPose(s,p.path("xMm").asDouble(s.getStructurePoseXMm()),p.path("zMm").asDouble(s.getStructurePoseZMm()),p.path("yawDeg").asDouble(s.getStructurePoseYawDeg()),true,true);
                    if(p.has("elevationMm"))m.setStructureScreenElevation(s,elevation);return StructureOps.inspect(m,s);
                }));
        r.register(write("screen.structure.attach","Стыковать экраны")
                .description("Ставит экран справа/слева от referenceScreenId по краям под interiorAngleDeg (180° "
                        + "в линию); towardViewer задаёт направление загиба. Привязка сохраняется и следует за "
                        + "перемещением опоры. Цикл запрещён (409 attachment_cycle). Один Ctrl+Z.")
                .params(MaskEditOps.screenParams().string("referenceScreenId","Опорный экран текущей сцены",true)
                        .bool("toRight","Разместить справа от опоры",true).number("interiorAngleDeg","Внутренний угол 0..360°",true)
                        .bool("towardViewer","Загиб к зрителю",false).build()).handler((c,p)-> {
                    AppModel m=c.model();Screen mover=screen(m,p),ref=ScreenEngineeringOps.screen(m.getCurrentScene(),ApiJson.requireText(p,"referenceScreenId"));
                    if(mover==ref)throw ApiException.badRequest("Нельзя стыковать экран с собой");
                    double angle=MountOps.number(p,"interiorAngleDeg",180,0,360);Set<String> seen=new HashSet<>();Screen cursor=ref;
                    while(cursor!=null) {
                        if(cursor==mover||!seen.add(cursor.getId()))throw new ApiException(409,"attachment_cycle","Циклическая привязка экранов");
                        String next=cursor.getStructureAttachRefId();cursor=next==null?null:m.getCurrentScene().getScreens().stream().filter(v->v.getId().equals(next)).findFirst().orElse(null);
                    }
                    m.attachStructureScreen(mover,ref,p.path("toRight").asBoolean(),angle,p.path("towardViewer").asBoolean(true));return StructureOps.inspect(m,mover);
                }));
        r.register(write("screen.structure.detach","Разорвать привязку экрана")
                .description("Удаляет связь с опорным экраном, сохраняя положение. Один Ctrl+Z, ответ structure.get.")
                .params(MaskEditOps.screenParams().build()).handler((c,p)-> {Screen s=screen(c.model(),p);c.model().detachStructureScreen(s);return StructureOps.inspect(c.model(),s);}));
        r.register(write("screen.structure.arrange","Расставить конструктив экранов в ряд")
                .description("Расстановка screenIds в указанном порядке от (0,0), gapMm ≥0. Сбрасывает привязки "
                        + "переставляемых экранов; привязанные внешние экраны следуют за опорами. Координаты сетапа "
                        + "не меняются. Один Ctrl+Z. Ответ — structure.get для каждого переданного экрана.")
                .params(ScreenEngineeringOps.screensParams().number("gapMm","Зазор 0..1000000 мм",false).build()).handler((c,p)-> {
                    AppModel m=c.model();var targets=ScreenEngineeringOps.screens(m.getCurrentScene(),p);double gap=MountOps.number(p,"gapMm",0,0,1_000_000);
                    if(targets.size()<2)throw ApiException.badRequest("Для расстановки нужны хотя бы два экрана");
                    // Clear old attachment chains before arranging, then propagate the final poses to external followers.
                    for(Screen s:targets)m.detachStructureScreen(s);m.arrangeStructureScreensInLine(targets,gap);
                    for(Screen s:targets)m.setStructureScreenPose(s,s.getStructurePoseXMm(),s.getStructurePoseZMm(),s.getStructurePoseYawDeg(),true,true);
                    return targets.stream().map(s->StructureOps.inspect(m,s)).toList();
                }));
        registerCells(r);
    }

    private static void registerCells(ApiRegistry r) {
        var cell=ApiJson.object().enumString("kind","FRAME/CROSSBAR/BASE/CUP",true,"FRAME","CROSSBAR","BASE","CUP")
                .integer("towerIndex","Индекс СТОЛБА (у ручной башни два столба: 2k и 2k+1)",true)
                .integer("row","FRAME:0/1/2; CROSSBAR/CUP:0/1; BASE не нужен",false)
                .integer("index","FRAME/CUP:segmentIndex; CROSSBAR:levelIndex; BASE:sectionIndex",true)
                .bool("hidden","Убрать/вернуть элемент",true).string("frameTypeId","FRAME: собственный тип FRAME/SHORT_FRAME",false)
                .bool("resetFrameType","FRAME: сбросить собственный тип",false).build();
        r.register(write("screen.structure.cells.set","Изменить детали конструктива")
                .description("Пакет edits с явным состоянием рам, перемычек, секций основания и стаканов. Для "
                        + "существующих деталей берите индексы из structure.get. У CUP index≥1 — стык перед рамой. "
                        + "Можно добавить FRAME/CROSSBAR/BASE в пределах существующих столбов; у перемычек "
                        + "supported=false означает отсутствие опоры и исключение из ведомости. Повторы запрещены; ошибка откатывает пакет. Один Ctrl+Z.")
                .params(MaskEditOps.screenParams().array("edits","Детали",true,cell).build()).handler((c,p)-> {
                    AppModel m=c.model();Screen s=screen(m,p);ScreenEngineeringOps.arraySize(p.path("edits"),20_000);Set<String> keys=new HashSet<>();
                    for(JsonNode e:p.path("edits")) {
                        String kind=e.path("kind").asText();int post=MountOps.integer(e,"towerIndex",-1,0,s.getStructureTowerCount()-1);
                        int row=kind.equals("BASE")?0:MountOps.integer(e,"row",-1,0,kind.equals("FRAME")?2:1);
                        if(kind.equals("BASE")&&e.has("row"))throw ApiException.badRequest("У BASE нет row");
                        int index=MountOps.integer(e,"index",-1,kind.equals("CUP")?1:0,kind.equals("CROSSBAR")?1499:kind.equals("BASE")?999:499);
                        if(!keys.add(kind+":"+post+":"+row+":"+index))throw ApiException.badRequest("Повтор детали");
                        if(!kind.equals("FRAME")&&(e.has("frameTypeId")||e.has("resetFrameType")))throw ApiException.badRequest("Тип рамы задаётся только FRAME");
                        ScreenEngineeringOps.exclusive(e,"resetFrameType","frameTypeId");if(e.has("frameTypeId"))frameType(m,ApiJson.requireText(e,"frameTypeId"));
                        if(kind.equals("CROSSBAR")&&post+1>=s.getStructureTowerCount())throw ApiException.badRequest("Перемычке нужен соседний столб");
                        if(kind.equals("CUP")) {
                            if(s.isStructureWithoutCups())throw new ApiException(409,"cups_disabled","Сначала включите стаканы");
                            if(s.getStructureFrameCells().stream().noneMatch(v->v.matches(post,row,index))||s.getStructureFrameCells().stream().noneMatch(v->v.matches(post,row,index-1)))
                                throw ApiException.badRequest("Нет двух рам для стыка стакана");
                        }
                    }
                    if((long)s.getStructureFrameCells().size()+s.getStructurePeremychkaCells().size()+s.getStructureBaseFrameCells().size()+p.path("edits").size()>200_000)
                        throw ApiException.badRequest("Не более 200000 деталей");
                    for(JsonNode e:p.path("edits")) {
                        String kind=e.path("kind").asText();int post=e.path("towerIndex").asInt(),row=e.path("row").asInt(0),index=e.path("index").asInt();boolean hidden=e.path("hidden").asBoolean();
                        switch(kind) {
                            case "FRAME" -> {
                                var found=s.getStructureFrameCells().stream().filter(v->v.matches(post,row,index)).findFirst();
                                if(found.isEmpty()&&hidden)throw ApiException.notFound("Нет рамы для скрытия");
                                if(found.isEmpty()||found.get().isHidden()!=hidden)m.toggleStructureFrameCell(s,post,row,index);
                                var target=s.getStructureFrameCells().stream().filter(v->v.matches(post,row,index)).findFirst().orElseThrow();
                                if(e.path("resetFrameType").asBoolean())target.setFrameTypeId(null);else if(e.has("frameTypeId"))target.setFrameTypeId(e.path("frameTypeId").asText());
                            }
                            case "CROSSBAR" -> {
                                var found=s.getStructurePeremychkaCells().stream().filter(v->v.matches(post,row,index)).findFirst();
                                if(found.isEmpty()&&hidden)throw ApiException.notFound("Нет перемычки для скрытия");
                                if(found.isEmpty()||found.get().isHidden()!=hidden)m.toggleStructurePeremychkaCell(s,post,row,index);
                            }
                            case "BASE" -> {
                                var found=s.getStructureBaseFrameCells().stream().filter(v->v.matches(post,index)).findFirst();
                                if(found.isEmpty()&&hidden)throw ApiException.notFound("Нет секции основания для скрытия");
                                if(found.isEmpty()||found.get().isHidden()!=hidden)m.toggleStructureBaseFrameSection(s,post,index);
                            }
                            case "CUP" -> {if(StructureCupMath.isRemoved(s,post,row,index)!=hidden)m.toggleStructureCup(s,post,row,index);}
                            default -> throw ApiException.badRequest("Неизвестный вид детали");
                        }
                    }
                    return StructureOps.inspect(m,s);
                }));
    }
    static ApiOperation.Builder write(String name,String title) {
        return ApiOperation.op(name,ApiScope.WRITE).title(title).module(Modules.STRUCTURE).sceneGuard()
                .undoScreens((c,p)->new ArrayList<>(c.model().getCurrentScene().getScreens()));
    }
    static ApiJson.SchemaBuilder towerParams() {return MaskEditOps.screenParams().integer("towerIndex","Индекс БАШНИ ручной расстановки от 0",true);}
    static Screen screen(AppModel m,JsonNode p) {return MaskEditOps.screen(m,p);}
    static Screen manual(AppModel m,JsonNode p) {Screen s=screen(m,p);requireManual(s);return s;}
    static void requireManual(Screen s) {if(!s.isStructureManualLayout())throw new ApiException(409,"manual_layout_required","Включите ручной режим расстановки башен");}
    static int tower(Screen s,JsonNode p) {int index=p.path("towerIndex").asInt(-1);if(s.towerPlacementOf(index)==null)throw ApiException.notFound("Нет башни "+index);return index;}
    static String frameType(AppModel m,String id) {
        var type=m.getWorkspace().structureFrameTypeById(id);if(type==null||(type.getKind()!=StructureFrameType.Kind.FRAME&&type.getKind()!=StructureFrameType.Kind.SHORT_FRAME))
            throw ApiException.notFound("Нет рамы FRAME/SHORT_FRAME "+id);return id;
    }
    static void capacity(Screen s,int count) {
        long perTower=2L*(s.getStructureVerticalFramesPerTower()+s.getStructureBackRowSegments()+s.getStructurePeremychkaLevels()+s.getStructureExtendedBaseSections()+2L);
        if(count>200||count*perTower>200_000)throw ApiException.badRequest("До 200 башен и 200000 деталей");
    }
    static Object added(AppModel m,Screen s,int index) {var result=ApiJson.MAPPER.createObjectNode().put("towerIndex",index);result.set("structure",StructureOps.inspect(m,s));return result;}
}
