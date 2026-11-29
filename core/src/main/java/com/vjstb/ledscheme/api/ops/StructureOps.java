package com.vjstb.ledscheme.api.ops;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.vjstb.ledscheme.api.*;
import com.vjstb.ledscheme.model.*;
import com.vjstb.ledscheme.service.*;
import java.util.*;

/** Ground structure configuration and explicit manual editor actions. Indices are the editor's indices, not ids. */
public final class StructureOps {
    private StructureOps() { }
    public static void register(ApiRegistry r) {
        r.register(ApiOperation.op("screen.structure.get",ApiScope.READ).module(Modules.STRUCTURE).title("Конструктив: параметры, детали и расчёт")
                .description("Версионный снимок formatVersion=1: settings, рамы/перемычки/базы/убранные стаканы, "
                        + "положения/ширины башен, поза экрана и привязка, calculation со всеми предупреждениями. "
                        + "Размеры мм, углы градусы, индексы от 0. Методы чтения не регенерируют детали.")
                .params(MaskEditOps.screenParams().build()).handler((c,p)->inspect(c.model(),MaskEditOps.screen(c.model(),p))));
        var params=MaskEditOps.screenParams().number("towerHeightMm","Высота башни, 0..50000 мм",false)
                .integer("towerCount","Число столбов стены 0..400; в раздельном режиме выводится",false)
                .integer("verticalFramesPerTower","Полных рам спереди 0..500",false).integer("backRowSegments","Рам сзади 0..500",false)
                .integer("peremychkaLevels","Уровней перемычек 0..500",false).number("peremychkaIntervalMm","Шаг авто-перемычек 300..50000 мм",false)
                .number("baseExtensionMm","Вынос базы 0..50000 мм",false).number("ballastRatio","Отгруз/масса >0, до 1000",false)
                .string("frameTypeId","FRAME из библиотеки",false).string("cupTypeId","CUP из библиотеки",false).string("ballastTypeId","BALLAST_CONTAINER",false)
                .number("screenElevationMm","Высота нижнего края, 0..50000 мм",false).string("notes","Примечания",false)
                .enumString("curveType","Форма в плане",false,ScreenEngineeringOps.names(ScreenCurveType.values()))
                .number("curveRadiusMm","Радиус в мм, >0 до 1000000. При явном curveByAngle=true устаревший ввод угла; используйте curveAngleDeg",false)
                .number("curveAngleDeg","Угол между кабинетами >0..180°, пересчитывается в радиус; несовместим с curveRadiusMm",false)
                .bool("curveByAngle","Режим UI; для старых клиентов явное true с curveRadiusMm означает угол",false).number("towerGapMm","Зазор 0..50000 мм",false)
                .integer("separateTowerCount","Число раздельных башен 0..200, 0 авто",false)
                .bool("autoCounts","Пересчитать towerCount/verticalFramesPerTower/backRowSegments/peremychkaLevels",false)
                .bool("cupsEnabled","Стаканы включены; включение возвращает отдельно убранные стыки",false)
                .bool("countTies","Считать стяжки",false).integer("tiesPerContact","Стяжек на стык 1..20",false)
                .array("resetFields","frameTypeId/cupTypeId/ballastTypeId",false,ScreenEngineeringOps.stringItem());
        r.register(write("screen.structure.update","Рассчитать наземный конструктив")
                .description("Частичная правка параметров и регенерация деталей по правилам UI. autoCounts=true "
                        + "не совмещать с явными четырьмя счётчиками. Смена стена/раздельные башни сбрасывает ручные "
                        + "детали старого режима; смена интервала пересоздаёт перемычки. Иначе ручные исключения "
                        + "сохраняются. Авто-добавление короткой верхней рамы может увеличить число сегментов. "
                        + "Монтаж и ручной режим не переключаются. Один Ctrl+Z, ответ structure.get.")
                .params(params.build()).handler((c,p)-> {
                    AppModel m=c.model();Screen s=MaskEditOps.screen(m,p);Set<String> reset=MountOps.resets(p,Set.of("frameTypeId","cupTypeId","ballastTypeId"));
                    String frame=MountOps.reference(m,p,reset,"frameTypeId",s.getStructureFrameTypeId(),"FRAME");
                    String cup=MountOps.reference(m,p,reset,"cupTypeId",s.getStructureCupTypeId(),"CUP");
                    String ballast=MountOps.reference(m,p,reset,"ballastTypeId",s.getStructureBallastTypeId(),"BALLAST_CONTAINER");
                    double height=MountOps.number(p,"towerHeightMm",s.getStructureTowerHeightMm(),0,50000);
                    double extension=MountOps.number(p,"baseExtensionMm",s.getStructureBaseExtensionMm(),0,50000);
                    double ratio=MountOps.number(p,"ballastRatio",s.getStructureBallastRatio(),Double.MIN_VALUE,1000);
                    double elevation=MountOps.number(p,"screenElevationMm",s.getStructureScreenElevationMm(),0,50000);
                    double radius=MountOps.number(p,"curveRadiusMm",s.getStructureCurveRadiusMm(),Double.MIN_VALUE,1_000_000);
                    double gap=MountOps.number(p,"towerGapMm",s.getStructureTowerGapMm(),0,50000);
                    double interval=MountOps.number(p,"peremychkaIntervalMm",s.getStructurePeremychkaIntervalMm(),Screen.MIN_PEREMYCHKA_INTERVAL_MM,50000);
                    int towers=MountOps.integer(p,"towerCount",s.getStructureTowerCount(),0,400);
                    int front=MountOps.integer(p,"verticalFramesPerTower",s.getStructureVerticalFramesPerTower(),0,500);
                    int back=MountOps.integer(p,"backRowSegments",s.getStructureBackRowSegments(),0,500);
                    int levels=MountOps.integer(p,"peremychkaLevels",s.getStructurePeremychkaLevels(),0,500);
                    int separate=MountOps.integer(p,"separateTowerCount",s.getStructureSeparateTowerCount(),0,200);
                    int ties=MountOps.integer(p,"tiesPerContact",s.getStructureTiesPerContact(),1,Screen.MAX_TIES_PER_CONTACT);
                    String notes=MountOps.notes(p,"notes",s.getStructureNotes());
                    ScreenCurveType curve=p.has("curveType")?ScreenCurveType.valueOf(p.path("curveType").asText()):s.getStructureCurveType();
                    boolean byAngle=p.path("curveByAngle").asBoolean(s.isStructureCurveByAngle());
                    if(p.has("curveAngleDeg") && p.has("curveRadiusMm"))throw ApiException.badRequest("Укажите curveAngleDeg или curveRadiusMm");
                    boolean legacyAngle=p.has("curveRadiusMm") && p.path("curveByAngle").asBoolean(false);
                    if(p.has("curveAngleDeg") || legacyAngle) {
                        double angle=MountOps.number(p,p.has("curveAngleDeg")?"curveAngleDeg":"curveRadiusMm",1,Double.MIN_VALUE,180);
                        if(m.typeOf(s)==null)throw ApiException.badRequest("Нет типа кабинета");
                        radius=StructureCurveMath.radiusFromCabinetAngle(m.typeOf(s).getWidthMm(),angle);
                        if(!Double.isFinite(radius)||radius>1_000_000)throw ApiException.badRequest("Угол даёт радиус больше 1000000 мм");
                        byAngle=true;
                    }
                    if(p.path("autoCounts").asBoolean()) {
                        for(String f:List.of("towerCount","verticalFramesPerTower","backRowSegments","peremychkaLevels"))ScreenEngineeringOps.exclusive(p,"autoCounts",f);
                        Screen draft=s.copy();draft.setStructureTowerHeightMm(height);draft.setStructureFrameTypeId(frame);draft.setStructureCupTypeId(cup);
                        draft.setStructureWithoutCups(!p.path("cupsEnabled").asBoolean(!s.isStructureWithoutCups()));
                        StructureFrameType ft=m.getWorkspace().structureFrameTypeById(frame);
                        double fh=ft!=null&&ft.getHeightMm()!=null&&ft.getHeightMm()>0?ft.getHeightMm():950;
                        towers=StructureCalc.suggestTowerCount(draft,m.typeOf(s));
                        front=StructureCalc.suggestVerticalFramesPerTower(draft,ft,StructureCupMath.cupHeightMm(draft,m.getWorkspace()));
                        back=StructureCalc.suggestBackRowSegments(fh);levels=StructureCalc.suggestPeremychkaLevelsByInterval(height,interval);
                    }
                    // Bound generated topology before invoking routines that allocate lists per post/segment.
                    int effectivePosts=towers;
                    if(s.isStructureManualLayout())effectivePosts=2*s.getStructureTowerPlacements().size();
                    else if(curve.isCurved()||gap>0) {
                        Screen draft=s.copy();draft.setStructureCurveType(curve);draft.setStructureCurveRadiusMm(radius);draft.setStructureCurveByAngle(byAngle);draft.setStructureFrameTypeId(frame);
                        effectivePosts=2*(separate>0?separate:StructureCurveMath.suggestTowerCount(StructureCurveMath.curveOf(draft,m.typeOf(s)),StructureCurveMath.towerSpecOf(draft,m.getWorkspace()),gap));
                    }
                    StructureFrameType ft=m.getWorkspace().structureFrameTypeById(frame);
                    double fw=ft!=null&&ft.getWidthMm()!=null&&ft.getWidthMm()>0?ft.getWidthMm():StructureCalc.DEFAULT_FRAME_WIDTH_MM;
                    int baseSections=StructureCalc.totalBaseSections(extension,fw,back);
                    if(effectivePosts>400||front>500||back>500||levels>500||baseSections>1000
                            ||(long)effectivePosts*(front+back+baseSections+2L*levels)>200_000)
                        throw ApiException.badRequest("Слишком большая сетка конструктива (до 400 столбов и 200000 деталей)");
                    m.updateScreenStructure(s,height,towers,front,back,levels,extension,ratio,frame,cup,ballast,elevation,notes,curve,radius,byAngle,gap,separate,interval);
                    // The cup toggle replans the stack from the final height and frame type; do not overwrite
                    // its new segment count afterwards with the pre-toggle nominal count.
                    if(p.has("cupsEnabled"))m.setStructureCupsEnabled(s,p.path("cupsEnabled").asBoolean());
                    if(p.has("countTies"))m.setStructureCountTies(s,p.path("countTies").asBoolean());
                    if(p.has("tiesPerContact"))m.setStructureTiesPerContact(s,ties,true);
                    return inspect(m,s);
                }));
    }

    static ApiOperation.Builder write(String name,String title) {return ScreenEngineeringOps.screenWrite(name,title).module(Modules.STRUCTURE);}
    static ObjectNode inspect(AppModel m,Screen s) {
        ObjectNode out=ApiJson.MAPPER.createObjectNode().put("formatVersion",1).put("screenId",s.getId());
        ObjectNode p=out.putObject("settings");p.put("towerHeightMm",s.getStructureTowerHeightMm()).put("towerCount",s.getStructureTowerCount())
                .put("verticalFramesPerTower",s.getStructureVerticalFramesPerTower()).put("backRowSegments",s.getStructureBackRowSegments())
                .put("peremychkaLevels",s.getStructurePeremychkaLevels()).put("peremychkaIntervalMm",s.getStructurePeremychkaIntervalMm())
                .put("peremychkaByRung",s.isStructurePeremychkaByRung()).put("extendedBaseSections",s.getStructureExtendedBaseSections())
                .put("baseExtensionMm",s.getStructureBaseExtensionMm()).put("ballastRatio",s.getStructureBallastRatio())
                .put("frameTypeId",s.getStructureFrameTypeId()).put("cupTypeId",s.getStructureCupTypeId()).put("ballastTypeId",s.getStructureBallastTypeId())
                .put("screenElevationMm",s.getStructureScreenElevationMm()).put("notes",s.getStructureNotes()).put("curveType",s.getStructureCurveType().name())
                .put("curveRadiusMm",s.getStructureCurveRadiusMm()).put("curveByAngle",s.isStructureCurveByAngle()).put("towerGapMm",s.getStructureTowerGapMm())
                .put("separateTowerCount",s.getStructureSeparateTowerCount()).put("manualLayout",s.isStructureManualLayout())
                .put("cupsEnabled",!s.isStructureWithoutCups()).put("countTies",s.isStructureCountTies()).put("tiesPerContact",s.getStructureTiesPerContact());
        if(m.typeOf(s)!=null)p.put("curveAngleDeg",Math.toDegrees(2*Math.asin(Math.min(1,m.typeOf(s).getWidthMm()/(2*s.getStructureCurveRadiusMm())))));
        out.putObject("pose").put("xMm",s.getStructurePoseXMm()).put("zMm",s.getStructurePoseZMm()).put("yawDeg",s.getStructurePoseYawDeg())
                .put("attachRefId",s.getStructureAttachRefId()).put("attachRight",s.isStructureAttachRight())
                .put("attachAngleDeg",s.getStructureAttachAngleDeg()).put("attachToward",s.isStructureAttachToward());
        var frames=out.putArray("frames");for(var v:s.getStructureFrameCells())frames.addObject().put("towerIndex",v.getTowerIndex()).put("row",v.getRow()).put("segmentIndex",v.getSegmentIndex()).put("hidden",v.isHidden()).put("frameTypeId",v.getFrameTypeId());
        var supported=StructureCalc.peremychkaSupport(s);
        var cross=out.putArray("crossbars");for(var v:s.getStructurePeremychkaCells())cross.addObject().put("towerIndex",v.getTowerIndex()).put("row",v.getRow()).put("levelIndex",v.getLevelIndex()).put("hidden",v.isHidden()).put("supported",supported.test(v));
        var bases=out.putArray("baseFrames");for(var v:s.getStructureBaseFrameCells())bases.addObject().put("towerIndex",v.getTowerIndex()).put("sectionIndex",v.getSectionIndex()).put("hidden",v.isHidden());
        var cups=out.putArray("removedCups");for(var v:s.getStructureRemovedCups())cups.addObject().put("towerIndex",v.getTowerIndex()).put("row",v.getRow()).put("segmentIndex",v.getSegmentIndex());
        var placements=out.putArray("towerPlacements");for(var v:s.getStructureTowerPlacements())placements.addObject().put("towerIndex",v.getTowerIndex()).put("anchorXMm",v.getAnchorXMm()).put("anchorZMm",v.getAnchorZMm()).put("elevationMm",v.getElevationMm()).put("yawDeg",v.getYawDeg()).put("pitchDeg",v.getPitchDeg()).put("rollDeg",v.getRollDeg());
        var widths=out.putArray("towerWidths");for(var v:s.getStructureTowerWidths())widths.addObject().put("towerIndex",v.getTowerIndex()).put("frameTypeId",v.getFrameTypeId());
        out.set("calculation",ApiJson.MAPPER.valueToTree(StructureCalc.compute(s,m.typeOf(s),m.getWorkspace())));return out;
    }
}
