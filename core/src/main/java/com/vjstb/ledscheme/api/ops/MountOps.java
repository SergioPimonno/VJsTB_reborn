package com.vjstb.ledscheme.api.ops;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.vjstb.ledscheme.api.*;
import com.vjstb.ledscheme.model.*;
import com.vjstb.ledscheme.service.*;
import java.util.*;

/** Mount configuration and the same numerical results used by the engineering editors; no separate API formulas. */
public final class MountOps {
    private MountOps() { }
    public record RiggingSettings(int pointsCount, String notes, double safetyFactorMin, Double hoistCapacityKg,
                                   String hoistTypeId, String trussProfileId, Double trussLengthMm,
                                   boolean symmetricOffset, Double manualLeftOffsetMm, String trussNotes) { }
    public record Rigging(String screenId, RiggingSettings settings, int suggestedPoints, Double effectiveHoistCapacityKg,
                           RiggingCalc.Result calculation, TrussCalc.Result truss) { }
    public record FloorSettings(String frameTypeId, String cupTypeId, int teethPerCabinet) { }
    public record FloorCell(int row, int col, boolean hidden) { }
    public record Floor(String screenId, FloorSettings settings, List<FloorCell> cells,
                         List<FloorCalc.FramePlacement> addablePositions, FloorCalc.Result calculation) { }

    public static void register(ApiRegistry r) {
        r.register(ApiOperation.op("screen.rigging.get",ApiScope.READ).title("Подвес и ферма: параметры и расчёт")
                .description("Все параметры подвеса, рекомендованное число точек, эффективная WLL лебёдки, "
                        + "нагрузки точек и комплект фермы с предупреждениями. Размеры мм, масса/WLL кг. Читает без изменений.")
                .params(MaskEditOps.screenParams().build()).handler((c,p)->rigging(c.model(),MaskEditOps.screen(c.model(),p))));
        r.register(ScreenEngineeringOps.screenWrite("screen.rigging.update","Настроить подвес и ферму")
                .description("Параметры сохраняются частично, resetFields сбрасывает hoistCapacityKg/hoistTypeId/" 
                        + "trussProfileId/trussLengthMm/manualLeftOffsetMm. pointsCount=0 — автоматически; autoPoints=true "
                        + "сохраняет рекомендацию по новым параметрам (не совмещать с pointsCount). symmetricOffset=true "
                        + "сбрасывает ручной отступ. Монтаж не переключается; один Ctrl+Z. Ответ как get, включая перегруз.")
                .params(MaskEditOps.screenParams().integer("pointsCount","Точек 0..500, 0 — авто",false).bool("autoPoints","Сохранить рекомендованное число точек",false)
                        .string("notes","Примечания к подвесу",false).number("safetyFactorMin","Запас прочности ≥1",false)
                        .number("hoistCapacityKg","Ручная WLL >0 кг, если нет модели лебёдки",false).string("hoistTypeId","Лебёдка из hoists",false)
                        .string("trussProfileId","Профиль из trusses",false).number("trussLengthMm","Требуемая длина >0 мм; reset — авто",false)
                        .bool("symmetricOffset","Симметричный отступ фермы",false).number("manualLeftOffsetMm","Левый отступ ≥0 мм",false)
                        .string("trussNotes","Примечания к ферме",false).array("resetFields","Сброс nullable-полей",false,ScreenEngineeringOps.stringItem()).build())
                .handler((c,p)-> {
                    AppModel m=c.model(); Screen s=MaskEditOps.screen(m,p);
                    Set<String> reset=resets(p,Set.of("hoistCapacityKg","hoistTypeId","trussProfileId","trussLengthMm","manualLeftOffsetMm"));
                    ScreenEngineeringOps.exclusive(p,"autoPoints","pointsCount");
                    int points=integer(p,"pointsCount",s.getRiggingPointsCount(),0,500);
                    double safety=number(p,"safetyFactorMin",s.getRiggingSafetyFactorMin(),1,1_000_000);
                    Double cap=optionalNumber(p,reset,"hoistCapacityKg",s.getRiggingHoistCapacityKg(),Double.MIN_VALUE,1_000_000_000);
                    Double length=optionalNumber(p,reset,"trussLengthMm",s.getRiggingTrussLengthMm(),Double.MIN_VALUE,1_000_000);
                    Double left=optionalNumber(p,reset,"manualLeftOffsetMm",s.getRiggingTrussManualLeftOffsetMm(),0,1_000_000);
                    String hoist=reference(m,p,reset,"hoistTypeId",s.getRiggingHoistTypeId(),"hoist");
                    String truss=reference(m,p,reset,"trussProfileId",s.getRiggingTrussProfileId(),"truss");
                    boolean symmetric=p.path("symmetricOffset").asBoolean(s.isRiggingTrussSymmetricOffset());
                    if(symmetric&&p.has("manualLeftOffsetMm"))throw ApiException.badRequest("Ручной отступ требует symmetricOffset=false");
                    String notes=notes(p,"notes",s.getRiggingNotes()), trussNotes=notes(p,"trussNotes",s.getRiggingTrussNotes());
                    m.updateScreenTruss(s,truss,length,symmetric,left,trussNotes);
                    m.updateScreenMount(s,s.getMountType(),points,notes,safety,cap,hoist);
                    if(p.path("autoPoints").asBoolean())m.updateScreenMount(s,s.getMountType(),RiggingCalc.suggestPointCount(s,m.typeOf(s),m.getWorkspace()),notes,safety,cap,hoist);
                    return rigging(m,s);
                }));
        r.register(ApiOperation.op("screen.floor.get",ApiScope.READ).module(Modules.STRUCTURE).title("Напольный каркас: параметры и расчёт")
                .description("Типы рамы/стакана, зубья, эффективные ячейки рам (включая скрытые), addablePositions, "
                        + "комплект деталей, нагрузки и unsupportedCabinets/предупреждения. Координаты row/col от 0 в сетке кабинетов; без изменений.")
                .params(MaskEditOps.screenParams().build()).handler((c,p)->floor(c.model(),MaskEditOps.screen(c.model(),p))));
        r.register(ScreenEngineeringOps.screenWrite("screen.floor.update","Рассчитать напольный каркас").module(Modules.STRUCTURE)
                .description("frameTypeId/cupTypeId, teethPerCabinet 2..4. resetFields сбрасывает выбранные типы к "
                        + "расчётным значениям по умолчанию. Пересобирает список рам, сохраняет допустимые ручные "
                        + "исключения, удаляет записи вне сетки. Монтаж не переключается. Один Ctrl+Z, ответ как get.")
                .params(MaskEditOps.screenParams().string("frameTypeId","Тип FRAME",false).string("cupTypeId","Тип CUP",false)
                        .integer("teethPerCabinet","2..4",false).array("resetFields","frameTypeId/cupTypeId",false,ScreenEngineeringOps.stringItem()).build())
                .handler((c,p)-> {
                    AppModel m=c.model();Screen s=MaskEditOps.screen(m,p);Set<String> reset=resets(p,Set.of("frameTypeId","cupTypeId"));
                    String frame=reference(m,p,reset,"frameTypeId",s.getStructureFrameTypeId(),"FRAME");
                    String cup=reference(m,p,reset,"cupTypeId",s.getStructureCupTypeId(),"CUP");
                    int teeth=integer(p,"teethPerCabinet",s.getFloorTeethPerCabinet(),FloorCalc.MIN_TEETH_PER_CABINET,FloorCalc.MAX_TEETH_PER_CABINET);
                    m.updateScreenFloor(s,frame,cup,teeth);return floor(m,s);
                }));
        r.register(ScreenEngineeringOps.cabinetWrite("screen.floor.cells.set","Изменить рамы пола").module(Modules.STRUCTURE)
                .description("Пакет cells:{row,col,hidden}, явное целевое состояние рамы. Ячейку берите из get.cells "
                        + "или addablePositions, без повторов. Недопустимое/пересекающееся размещение → 409, весь пакет "
                        + "откатывается. Один Ctrl+Z, выбор сохраняется; ответ как floor.get.")
                .params(MaskEditOps.screenParams().array("cells","Рамы и целевая видимость",true,ApiJson.object().integer("row","Строка кабинетов от 0",true)
                        .integer("col","Столбец от 0",true).bool("hidden","Убрать/вернуть раму",true).build()).build())
                .handler((c,p)-> {
                    AppModel m=c.model();Screen s=MaskEditOps.screen(m,p);ScreenEngineeringOps.arraySize(p.path("cells"),20_000);Set<String> seen=new HashSet<>();
                    for(JsonNode cell:p.path("cells")) {
                        int row=integer(cell,"row",-1,0,s.getRows()-1),col=integer(cell,"col",-1,0,s.getCols()-1);
                        if(!seen.add(row+":"+col))throw ApiException.badRequest("Повтор ячейки рамы");
                    }
                    for(JsonNode cell:p.path("cells")) {
                        int row=cell.path("row").asInt(),col=cell.path("col").asInt();boolean hidden=cell.path("hidden").asBoolean();
                        FloorCalc.Layout layout=FloorCalc.layout(s,m.typeOf(s),m.getWorkspace());var effective=FloorCalc.effectiveCells(s,layout);
                        var existing=effective.stream().filter(v->v.getRow()==row&&v.getCol()==col).findFirst();
                        if(existing.isPresent()&&existing.get().isHidden()==hidden)continue;
                        if(existing.isEmpty()&&hidden)throw ApiException.notFound("Рамы нет в указанной ячейке");
                        if(!m.toggleFloorFrameCell(s,row,col))throw new ApiException(409,"invalid_floor_position","Рама не помещается в указанной ячейке");
                    }
                    return floor(m,s);
                }));
    }

    static Rigging rigging(AppModel m,Screen s) {
        int suggested=RiggingCalc.suggestPointCount(s,m.typeOf(s),m.getWorkspace());
        return new Rigging(s.getId(),new RiggingSettings(s.getRiggingPointsCount(),s.getRiggingNotes(),s.getRiggingSafetyFactorMin(),
                s.getRiggingHoistCapacityKg(),s.getRiggingHoistTypeId(),s.getRiggingTrussProfileId(),s.getRiggingTrussLengthMm(),
                s.isRiggingTrussSymmetricOffset(),s.getRiggingTrussManualLeftOffsetMm(),s.getRiggingTrussNotes()),suggested,
                RiggingCalc.effectiveHoistCapacityKg(s,m.getWorkspace()),RiggingCalc.compute(s,m.typeOf(s),m.getWorkspace(),s.getRiggingPointsCount()>0?s.getRiggingPointsCount():suggested),
                TrussCalc.compute(s,m.typeOf(s),m.getWorkspace()));
    }
    static Floor floor(AppModel m,Screen s) {
        var layout=FloorCalc.layout(s,m.typeOf(s),m.getWorkspace());var cells=FloorCalc.effectiveCells(s,layout);
        return new Floor(s.getId(),new FloorSettings(s.getStructureFrameTypeId(),s.getStructureCupTypeId(),s.getFloorTeethPerCabinet()),
                cells.stream().map(v->new FloorCell(v.getRow(),v.getCol(),v.isHidden())).toList(),FloorCalc.addablePositions(layout,cells),FloorCalc.compute(s,m.typeOf(s),m.getWorkspace()));
    }
    static Set<String> resets(JsonNode p,Set<String> allowed) {
        Set<String> reset=new HashSet<>();for(JsonNode n:p.path("resetFields")){String f=n.asText();if(!allowed.contains(f)||!reset.add(f)||p.has(f))
            throw ApiException.badRequest("Неизвестное/повторное поле сброса или одновременно задано значение: "+f);}return reset;
    }
    static int integer(JsonNode p,String f,int fallback,int min,int max) {int v=p.path(f).asInt(fallback);if(v<min||v>max)throw ApiException.badRequest(f+": "+min+".."+max);return v;}
    static double number(JsonNode p,String f,double fallback,double min,double max) {double v=p.path(f).asDouble(fallback);if(!Double.isFinite(v)||v<min||v>max)throw ApiException.badRequest(f+": "+min+".."+max);return v;}
    static Double optionalNumber(JsonNode p,Set<String> reset,String f,Double fallback,double min,double max) {
        if(reset.contains(f))return null;return p.has(f)?Double.valueOf(number(p,f,0,min,max)):fallback;
    }
    static String notes(JsonNode p,String f,String fallback) {String v=p.has(f)?p.path(f).asText():fallback;if(v!=null&&v.length()>100_000)throw ApiException.badRequest(f+": максимум 100000 символов");return v;}
    static String reference(AppModel m,JsonNode p,Set<String> reset,String f,String fallback,String category) {
        if(reset.contains(f))return null;if(!p.has(f))return fallback;String id=ApiJson.requireText(p,f);
        boolean found=switch(category) {
            case "hoist" -> m.getHoistTypes().stream().anyMatch(v->v.getId().equals(id));
            case "truss" -> m.getTrussProfiles().stream().anyMatch(v->v.getId().equals(id));
            default -> m.getStructureFrameTypes().stream().anyMatch(v->v.getId().equals(id)&&v.getKind().name().equals(category));
        };
        if(!found)throw ApiException.notFound("Нет библиотечного объекта типа "+category+": "+id);return id;
    }
}
