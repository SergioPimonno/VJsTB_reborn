package com.vjstb.ledscheme.api.ops;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.vjstb.ledscheme.api.*;
import com.vjstb.ledscheme.model.*;
import com.vjstb.ledscheme.service.AppModel;
import java.util.*;

/** Scene defaults are not part of the application's scene undo snapshot. Validate a detached replacement first. */
public final class ScreenDefaultsOps {
    private ScreenDefaultsOps() { }
    private static final Set<String> FIELDS = Set.of("cabinetTypeId", "mountType", "refreshRateHz", "colorBitDepth",
            "background", "tagColor", "riggingSafetyFactorMin", "riggingHoistTypeId", "riggingTrussProfileId",
            "structureTowerHeightMm", "structureBaseExtensionMm", "structureBallastRatio", "structureFrameTypeId",
            "structureCupTypeId", "structureBallastTypeId");
    public record Defaults(String cabinetTypeId, String mountType, Integer refreshRateHz, Integer colorBitDepth,
                           String background, String tagColor, Double riggingSafetyFactorMin, String riggingHoistTypeId,
                           String riggingTrussProfileId, Double structureTowerHeightMm, Double structureBaseExtensionMm,
                           Double structureBallastRatio, String structureFrameTypeId, String structureCupTypeId, String structureBallastTypeId) { }

    public static void register(ApiRegistry r) {
        r.register(ApiOperation.op("scene.screenDefaults.get", ApiScope.READ).title("Стартовые параметры экранов")
                .description("Все настройки новых экранов сцены. Отсутствующее поле означает стандартное значение приложения.")
                .params(ScreenEngineeringOps.sceneParams().build()).handler((c,p)->info(MaskEditOps.scene(c.model(),p).getScreenDefaults())));
        r.register(ApiOperation.op("scene.screenDefaults.update", ApiScope.WRITE).title("Настроить новые экраны сцены")
                .description("Меняет только переданные поля, resetFields сбрасывает перечисленные поля (не совмещать с их "
                        + "значениями). Применяется только к будущим экранам. Для screen.create явные cabinetTypeId/mountType "
                        + "имеют приоритет над defaults. CUSTOM не допускается: цветовая пара задаётся на самом экране. "
                        + "Как в UI, Ctrl+Z эти defaults не отменяет: сохраните get и верните значения/resetFields. "
                        + "Выбор и история отмены сохраняются. Ответ как get.")
                .params(ScreenEngineeringOps.sceneParams().string("cabinetTypeId","Тип кабинета из библиотеки",false)
                        .enumString("mountType","Монтаж",false,ScreenEngineeringOps.names(ScreenMountType.values()))
                        .integer("refreshRateHz","Герцовка контента >0",false).integer("colorBitDepth","Глубина цвета >0",false)
                        .enumString("background","Цветовой пресет, кроме CUSTOM",false,Arrays.stream(MaskColorPreset.values()).filter(v->v!=MaskColorPreset.CUSTOM).map(Enum::name).toArray(String[]::new))
                        .enumString("tagColor","Метка зоны",false,ScreenEngineeringOps.names(ScreenTagColor.values()))
                        .number("riggingSafetyFactorMin","Коэффициент запаса ≥1",false)
                        .string("riggingHoistTypeId","Лебёдка из библиотеки hoists",false)
                        .string("riggingTrussProfileId","Ферма из библиотеки trusses",false)
                        .number("structureTowerHeightMm","Высота башни, мм ≥0",false)
                        .number("structureBaseExtensionMm","Вынос базы, мм ≥0",false)
                        .number("structureBallastRatio","Отгруз/масса >0",false)
                        .string("structureFrameTypeId","Рама из structureFrames",false)
                        .string("structureCupTypeId","Стакан из structureFrames",false)
                        .string("structureBallastTypeId","Контейнер балласта из structureFrames",false)
                        .array("resetFields","Поля для сброса",false,ScreenEngineeringOps.stringItem()).build())
                .sceneGuard().ownUndo().handler((c,p)-> {
                    Scene scene=MaskEditOps.scene(c.model(),p);
                    ObjectNode replacement=ApiJson.MAPPER.valueToTree(info(scene.getScreenDefaults()));
                    Set<String> reset=new HashSet<>();
                    for(JsonNode n:p.path("resetFields")) {
                        String field=n.asText();
                        if(!FIELDS.contains(field)||!reset.add(field))throw ApiException.badRequest("Неизвестное/повторное поле resetFields: "+field);
                        if(p.has(field))throw ApiException.badRequest("Сброс несовместим со значением "+field);
                        replacement.remove(field);
                    }
                    for(String field:FIELDS)if(p.has(field)) {
                        validate(c.model(),p,field); replacement.set(field,p.get(field));
                    }
                    // This JSON contains only the explicit fifteen-field DTO, never arbitrary caller model fields.
                    ScreenDefaults next=ApiJson.MAPPER.convertValue(replacement,ScreenDefaults.class);
                    c.model().updateScreenDefaults(scene,next); return info(next);
                }));
    }

    private static void validate(AppModel m,JsonNode p,String field) {
        if(field.equals("refreshRateHz")||field.equals("colorBitDepth")) ScreenEngineeringOps.positive(p,field,0);
        if(field.equals("riggingSafetyFactorMin")&&p.path(field).asDouble()<1)throw ApiException.badRequest(field+" ≥1");
        if((field.equals("structureTowerHeightMm")||field.equals("structureBaseExtensionMm"))&&p.path(field).asDouble()<0)throw ApiException.badRequest(field+" ≥0");
        if(field.equals("structureBallastRatio")&&p.path(field).asDouble()<=0)throw ApiException.badRequest(field+" >0");
        if(!field.endsWith("Id"))return;
        String id=ApiJson.requireText(p,field);
        boolean found=switch(field) {
            case "cabinetTypeId" -> m.getWorkspace().cabinetTypeById(id)!=null;
            case "riggingHoistTypeId" -> m.getHoistTypes().stream().anyMatch(v->v.getId().equals(id));
            case "riggingTrussProfileId" -> m.getTrussProfiles().stream().anyMatch(v->v.getId().equals(id));
            case "structureFrameTypeId", "structureCupTypeId", "structureBallastTypeId" -> m.getStructureFrameTypes().stream()
                    .anyMatch(v->v.getId().equals(id) && v.getKind()==switch(field) {
                        case "structureCupTypeId" -> StructureFrameType.Kind.CUP;
                        case "structureBallastTypeId" -> StructureFrameType.Kind.BALLAST_CONTAINER;
                        default -> StructureFrameType.Kind.FRAME;
                    });
            default -> false;
        };
        if(!found)throw ApiException.notFound("Нет библиотечного объекта "+field+"="+id);
    }

    static Defaults info(ScreenDefaults d) {
        if(d==null)d=new ScreenDefaults();
        return new Defaults(d.getCabinetTypeId(),d.getMountType()==null?null:d.getMountType().name(),d.getRefreshRateHz(),d.getColorBitDepth(),
                d.getBackground()==null?null:d.getBackground().name(),d.getTagColor()==null?null:d.getTagColor().name(),d.getRiggingSafetyFactorMin(),
                d.getRiggingHoistTypeId(),d.getRiggingTrussProfileId(),d.getStructureTowerHeightMm(),d.getStructureBaseExtensionMm(),
                d.getStructureBallastRatio(),d.getStructureFrameTypeId(),d.getStructureCupTypeId(),d.getStructureBallastTypeId());
    }
}
