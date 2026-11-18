package com.vjstb.ledscheme.api.ops;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.vjstb.ledscheme.api.*;
import com.vjstb.ledscheme.model.*;
import com.vjstb.ledscheme.service.AppModel;
import java.util.*;

/** Explicit editor commands, using the same reconciliation and ordering rules as SetupStagePanel.
 * Cabinet commands temporarily target their screen inside the atomic batch; listeners only see the restored selection. */
public final class ScreenEngineeringOps {
    private ScreenEngineeringOps() { }
    public record Settings(String screenId, String notes, String mountType, int refreshRateHz,
                           int colorBitDepth, String tagColor, String groupId) { }
    public record Cell(String id, int row, int col, boolean hidden, int phase, String cabinetTypeId,
                       String effectiveCabinetTypeId, String shapeOverride, Integer rotationOverride,
                       double offsetXMm, double offsetYMm, List<String> allowedShapes) { }
    public record Geometry(String screenId, int rows, int cols, double posXMm, double posYMm, List<Cell> cabinets) { }
    public record Group(String id, String name, String tagColor, boolean collapsed, List<String> screenIds) { }

    public static void register(ApiRegistry r) {
        r.register(ApiOperation.op("screen.settings.get", ApiScope.READ).title("Параметры экрана")
                .description("Примечания, монтаж, герцовка контента, глубина цвета, цвет зоны и группа.")
                .params(MaskEditOps.screenParams().build()).handler((c, p) -> settings(MaskEditOps.screen(c.model(), p))));
        // Tag colours are restored from the scene's structural metadata snapshot, not Screen.copyContentsFrom.
        r.register(screenWrite("screen.settings.update", "Настроить экран").structural()
                .description("Изменяет только переданные параметры, один Ctrl+Z. Частота контента и битность влияют "
                        + "на расчёт сигнала; после изменения выполните check.scene. Смена монтажа сохраняет прежние "
                        + "параметры подвеса/конструктива. Выбор инженера сохраняется. Ответ как screen.settings.get.")
                .params(MaskEditOps.screenParams().string("notes", "Примечания, пустая строка очищает", false)
                        .enumString("mountType", "Монтаж", false, names(ScreenMountType.values()))
                        .integer("refreshRateHz", "Частота контента, Гц >0", false)
                        .integer("colorBitDepth", "Глубина цвета, бит >0", false)
                        .enumString("tagColor", "Метка зоны", false, names(ScreenTagColor.values())).build())
                .handler((c, p) -> {
                    AppModel m = c.model(); Screen s = MaskEditOps.screen(m, p);
                    if (p.path("notes").asText("").length() > 100_000) throw ApiException.badRequest("notes: не более 100000 символов");
                    int hz = positive(p, "refreshRateHz", s.getRefreshRateHz()), bits = positive(p, "colorBitDepth", s.getColorBitDepth());
                    if (p.has("notes")) m.updateScreenNotes(s, p.path("notes").asText());
                    if (p.has("refreshRateHz") || p.has("colorBitDepth")) m.updateScreenSignalSpec(s, hz, bits);
                    if (p.has("mountType")) m.updateScreenMount(s, ScreenMountType.valueOf(p.path("mountType").asText()),
                            s.getRiggingPointsCount(), s.getRiggingNotes(), s.getRiggingSafetyFactorMin(), s.getRiggingHoistCapacityKg(), s.getRiggingHoistTypeId());
                    if (p.has("tagColor")) m.setScreenTagColor(s, ScreenTagColor.valueOf(p.path("tagColor").asText()));
                    return settings(s);
                }));
        r.register(ApiOperation.op("screen.cabinets.get", ApiScope.READ).title("Геометрия кабинетов")
                .description("Каждая ячейка: id, row/col от 0, скрытие, фаза, свой/эффективный тип, форма, угол и "
                        + "смещения в мм. Отсутствующее override-поле означает наследование от типа. allowedShapes — "
                        + "допустимые формы эффективного типа. Координаты сетки могут измениться после добавления/сдвига.")
                .params(MaskEditOps.screenParams().build()).handler((c, p) -> geometry(c.model(), MaskEditOps.screen(c.model(), p))));
        var edit = ApiJson.object().string("cabinetId", "id ячейки", true)
                .string("cabinetTypeId", "Свой тип из library.cabinets", false).bool("resetType", "Наследовать тип экрана", false)
                .enumString("shape", "Форма из allowedShapes", false, names(CabinetShape.values())).bool("resetShape", "Форма типа", false)
                .integer("rotation", "Угол 0/90/180/270", false).bool("resetRotation", "Угол типа", false)
                .number("offsetXMm", "Смещение X от сетки, мм", false).number("offsetYMm", "Смещение Y от сетки, мм", false)
                .bool("hidden", "Физически убрать/вернуть кабинет", false).build();
        r.register(cabinetWrite("screen.cabinets.update", "Изменить кабинеты")
                .description("Пакет edits по id ячеек: тип, форма, угол, свободное смещение и скрытие. Все параметры "
                        + "проверяются до изменения. resetType/Shape/Rotation нельзя совмещать с соответствующим "
                        + "значением. Скрытие удаляет подключения, назначения карт/БП; возврат их не восстанавливает. "
                        + "Наложение от смещения не скрывает соседей. Один Ctrl+Z, выбор сохраняется; ответ как cabinets.get.")
                .params(MaskEditOps.screenParams().array("edits", "Непустой пакет уникальных cabinetId", true, edit).build())
                .handler((c, p) -> {
                    AppModel m = c.model(); Screen s = MaskEditOps.screen(m, p); Set<String> seen = new HashSet<>();
                    JsonNode edits = p.path("edits"); arraySize(edits, 100_000);
                    for (JsonNode e : edits) {
                        CabinetInstance cab = cabinet(s, ApiJson.requireText(e, "cabinetId"));
                        if (!seen.add(cab.getId())) throw ApiException.badRequest("Повтор cabinetId");
                        exclusive(e, "resetType", "cabinetTypeId"); exclusive(e, "resetShape", "shape"); exclusive(e, "resetRotation", "rotation");
                        String typeId = e.path("resetType").asBoolean() ? s.getCabinetTypeId()
                                : e.has("cabinetTypeId") ? ApiJson.requireText(e, "cabinetTypeId")
                                : cab.getCabinetTypeId() != null ? cab.getCabinetTypeId() : s.getCabinetTypeId();
                        CabinetType type = m.getWorkspace().cabinetTypeById(typeId);
                        if (type == null) throw ApiException.notFound("Нет типа кабинета " + typeId);
                        if (e.has("shape") && !type.getAllowedShapes().contains(CabinetShape.valueOf(e.path("shape").asText())))
                            throw ApiException.badRequest("Форма недоступна для выбранного типа кабинета");
                        if (e.has("rotation") && !List.of(0, 90, 180, 270).contains(e.path("rotation").asInt()))
                            throw ApiException.badRequest("rotation: 0/90/180/270");
                    }
                    for (JsonNode e : edits) {
                        CabinetInstance cab = cabinet(s, e.path("cabinetId").asText()); String id = cab.getId();
                        if (e.has("cabinetTypeId") || e.path("resetType").asBoolean()) m.setCabinetTypeOverride(id,
                                e.path("resetType").asBoolean() ? null : e.path("cabinetTypeId").asText());
                        if (e.has("shape") || e.path("resetShape").asBoolean()) m.setCabinetShapeOverride(id,
                                e.path("resetShape").asBoolean() ? null : CabinetShape.valueOf(e.path("shape").asText()));
                        if (e.has("rotation") || e.path("resetRotation").asBoolean()) m.setCabinetRotationOverride(id,
                                e.path("resetRotation").asBoolean() ? null : Integer.valueOf(e.path("rotation").asInt()));
                        if (e.has("offsetXMm") || e.has("offsetYMm")) m.updateCabinetOffset(cab,
                                e.path("offsetXMm").asDouble(cab.getOffsetXMm()), e.path("offsetYMm").asDouble(cab.getOffsetYMm()));
                        if (e.has("hidden") && e.path("hidden").asBoolean() != cab.isHidden()) m.toggleCabinetHidden(id);
                    }
                    return geometry(m, s);
                }));
        r.register(cabinetWrite("screen.cabinets.move", "Сдвинуть кабинеты по сетке")
                .description("Сдвиг видимых cabinetIds на dRow/dCol (целые, не оба 0). Занятое место — 409, без "
                        + "изменений. Сетка расширяется, пустые края операции подрезаются, позиция экрана компенсируется. "
                        + "id двигаемых кабинетов и соединения сохраняются; один Ctrl+Z. Ответ cabinets.get.")
                .params(MaskEditOps.screenParams().array("cabinetIds", "Уникальные id видимых ячеек", true, stringItem())
                        .integer("dRow", "Сдвиг по строкам", true).integer("dCol", "Сдвиг по столбцам", true).build())
                .handler((c, p) -> {
                    Screen s = MaskEditOps.screen(c.model(), p); List<String> ids = ids(p.path("cabinetIds"));
                    int dr = p.path("dRow").asInt(), dc = p.path("dCol").asInt();
                    if (dr == 0 && dc == 0) throw ApiException.badRequest("Сдвиг должен быть ненулевым");
                    long minR = 0, minC = 0, maxR = s.getRows()-1L, maxC = s.getCols()-1L;
                    for (String id : ids) {
                        CabinetInstance cab = cabinet(s, id);
                        if (cab.isHidden()) throw ApiException.badRequest("Скрытые кабинеты не перемещаются");
                        long row = (long) cab.getRowIndex()+dr, col = (long) cab.getColIndex()+dc;
                        minR = Math.min(minR, row); minC = Math.min(minC, col); maxR = Math.max(maxR, row); maxC = Math.max(maxC, col);
                    }
                    gridLimit(minR, minC, maxR, maxC, 100_000);
                    if (!c.model().moveCabinets(ids, dr, dc)) throw new ApiException(409, "cells_occupied", "Целевые ячейки заняты");
                    return geometry(c.model(), s);
                }));
        r.register(cabinetWrite("screen.cabinets.add", "Добавить кабинеты в ячейки")
                .description("Ячейки row/col относительно текущей сетки, включая отрицательные. Сетка расширяется "
                        + "с компенсацией позиции; промежутки скрыты. Существующие видимые ячейки сохраняются. "
                        + "Предел итоговой сетки 20000, как в редакторе. Один Ctrl+Z; ответ cabinets.get, перечитайте индексы.")
                .params(MaskEditOps.screenParams().array("cells", "Координаты добавления", true,
                        ApiJson.object().integer("row", "Строка", true).integer("col", "Столбец", true).build()).build())
                .handler((c, p) -> {
                    Screen s = MaskEditOps.screen(c.model(), p); arraySize(p.path("cells"), 20_000);
                    List<int[]> cells = new ArrayList<>(); Set<String> seen = new HashSet<>();
                    long minR=0, minC=0, maxR=s.getRows()-1L, maxC=s.getCols()-1L;
                    for (JsonNode cell : p.path("cells")) {
                        int row=cell.path("row").asInt(), col=cell.path("col").asInt();
                        if (!seen.add(row+":"+col)) throw ApiException.badRequest("Повтор ячейки");
                        minR=Math.min(minR,row); minC=Math.min(minC,col); maxR=Math.max(maxR,row); maxC=Math.max(maxC,col);
                        cells.add(new int[]{row,col});
                    }
                    gridLimit(minR,minC,maxR,maxC,20_000); c.model().addCabinetsAtCells(cells); return geometry(c.model(),s);
                }));
        r.register(screenWrite("screen.cabinets.align", "Выровнять кабинеты по сетке")
                .description("Сбрасывает offsetXMm/offsetYMm всех ячеек в 0. Скрытие, тип, форма и угол сохраняются; один Ctrl+Z. Ответ cabinets.get.")
                .params(MaskEditOps.screenParams().build()).handler((c,p)-> {
                    Screen s=MaskEditOps.screen(c.model(),p); c.model().alignScreenCabinetsToGrid(s); return geometry(c.model(),s);
                }));
        r.register(ApiOperation.op("screen.groups.list", ApiScope.READ).title("Группы экранов")
                .description("Группы, метки, свёртка и участники в порядке сцены. Полный порядок экранов — scene.get.")
                .params(sceneParams().build()).handler((c,p)->groups(MaskEditOps.scene(c.model(),p))));
        r.register(sceneWrite("screen.groups.create", "Сгруппировать экраны")
                .description("Создаёт группу из screenIds, переносит из прежних групп; пустые группы удаляются. "
                        + "Члены собираются в непрерывный блок в порядке сцены. Один Ctrl+Z; ответ — список групп.")
                .params(screensParams().string("name", "Имя группы", true).build()).handler((c,p)-> {
                    Scene s=MaskEditOps.scene(c.model(),p); c.model().groupScreens(s,screens(s,p),ProjectLifecycleOps.name(ApiJson.requireText(p,"name"))); return groups(s);
                }));
        r.register(sceneWrite("screen.groups.update", "Настроить группу экранов")
                .description("Имя, свёртка, цвет зоны группы. tagColor применяется ко всем участникам, включая NONE. "
                        + "Неуказанные поля сохраняются. Один Ctrl+Z; ответ — список групп.")
                .params(sceneParams().string("groupId","id группы",true).string("name","Новое имя",false)
                        .enumString("tagColor","Метка зоны",false,names(ScreenTagColor.values())).bool("collapsed","Свёрнута в дереве",false).build())
                .handler((c,p)-> {
                    Scene s=MaskEditOps.scene(c.model(),p); ScreenGroup g=group(s,ApiJson.requireText(p,"groupId"));
                    String name=p.has("name")?ProjectLifecycleOps.name(ApiJson.requireText(p,"name")):g.getName();
                    if(p.has("name")) c.model().renameGroup(g,name);
                    if(p.has("tagColor")) c.model().setGroupColor(s,g,ScreenTagColor.valueOf(p.path("tagColor").asText()));
                    if(p.has("collapsed")) c.model().setGroupCollapsed(g,p.path("collapsed").asBoolean());
                    return groups(s);
                }));
        r.register(sceneWrite("screen.groups.dissolve", "Распустить группы экранов")
                .description("Удаляет только группы; экраны, порядок и цветовые метки остаются. Один Ctrl+Z; ответ — оставшиеся группы.")
                .params(sceneParams().array("groupIds","Уникальные id групп",true,stringItem()).build()).handler((c,p)-> {
                    Scene s=MaskEditOps.scene(c.model(),p); var targets=ids(p.path("groupIds")).stream().map(id->group(s,id)).toList();
                    c.model().dissolveGroups(s,targets); return groups(s);
                }));
        r.register(sceneWrite("screen.reorder", "Изменить порядок экранов")
                .description("Переносит screenIds в порядке сцены перед beforeScreenId (без него — в конец). "
                        + "groupId переносит в группу, ungroup=true выводит из группы; не совмещать. Без них членство "
                        + "сохраняется. Группы остаются непрерывными; глобальные порты сигнала перенумеровываются "
                        + "без смены физических подключений. Один Ctrl+Z; ответ — экраны в итоговом порядке.")
                .params(screensParams().string("beforeScreenId","Вставить перед экраном вне переносимого набора",false)
                        .string("groupId","Целевая группа",false).bool("ungroup","Вывести из группы",false).build()).handler((c,p)-> {
                    Scene s=MaskEditOps.scene(c.model(),p); List<Screen> moving=screens(s,p);
                    exclusive(p,"ungroup","groupId"); Screen before=p.has("beforeScreenId")?screen(s,ApiJson.requireText(p,"beforeScreenId")):null;
                    if(moving.contains(before)) throw ApiException.badRequest("beforeScreenId входит в переносимый набор");
                    ScreenGroup g=p.has("groupId")?group(s,ApiJson.requireText(p,"groupId")):null;
                    c.model().moveScreens(s,moving,before,g,p.has("groupId")||p.path("ungroup").asBoolean());
                    return s.getScreens().stream().map(v->ProjectOps.summary(c.model(),v)).toList();
                }));
        r.register(sceneWrite("screen.duplicate", "Дублировать шаблоны экранов")
                .description("Поведение команды Дублировать в UI: копирует ТОЛЬКО тип кабинета и rows×cols; "
                        + "остальные параметры — из defaults сцены. Новые id/имена, без цепочек, вырезов, контента и "
                        + "размещений; группа исходника сохраняется. Для полной копии используйте scene.duplicate "
                        + "или project.duplicate. Один Ctrl+Z; ответ — сводки созданных экранов.")
                .params(screensParams().build()).handler((c,p)-> {
                    Scene s=MaskEditOps.scene(c.model(),p); var targets=screens(s,p);
                    long cells=targets.stream().mapToLong(v->(long)v.getRows()*v.getCols()).sum();
                    if(cells>100_000) throw ApiException.badRequest("В одном пакете копируется не более 100000 ячеек");
                    return c.model().duplicateScreens(s,targets).stream().map(v->ProjectOps.summary(c.model(),v)).toList();
                }));
        r.register(ApiOperation.op("screen.arrange",ApiScope.WRITE).title("Расставить экраны в ряд")
                .description("Все экраны текущей сцены по порядку в ряд с зазором 200 мм и общим нижним краем, "
                        + "как команда UI. По габаритам номинальных сеток; один Ctrl+Z, выбор сохраняется. Ответ — сводки экранов.")
                .params(sceneParams().build()).sceneGuard().undoScreens((c,p)->new ArrayList<>(MaskEditOps.scene(c.model(),p).getScreens()))
                .handler((c,p)-> {c.model().autoArrangeScreensInScene(); return c.model().getCurrentScene().getScreens().stream().map(v->ProjectOps.summary(c.model(),v)).toList();}));
    }

    static ApiOperation.Builder screenWrite(String name,String title) {
        return ApiOperation.op(name,ApiScope.WRITE).title(title).sceneGuard().undoScreens((c,p)->List.of(MaskEditOps.screen(c.model(),p)));
    }
    static ApiOperation.Builder cabinetWrite(String name,String title) {
        return screenWrite(name,title).prepare((c,p)-> { c.model().selectScreen(MaskEditOps.screen(c.model(),p)); return null; });
    }
    static ApiOperation.Builder sceneWrite(String name,String title) { return ApiOperation.op(name,ApiScope.WRITE).title(title).sceneGuard().structural(); }
    static ApiJson.SchemaBuilder sceneParams() {return ApiJson.object().string("sceneId","id текущей сцены",true);}
    static ApiJson.SchemaBuilder screensParams() {return sceneParams().array("screenIds","Уникальные id экранов",true,stringItem());}
    static ObjectNode stringItem() {return ApiJson.MAPPER.createObjectNode().put("type","string");}
    static String[] names(Enum<?>[] values) {return Arrays.stream(values).map(Enum::name).toArray(String[]::new);}
    static void exclusive(JsonNode p,String reset,String field) {if(p.path(reset).asBoolean()&&p.has(field))throw ApiException.badRequest(reset+" несовместим с "+field);}
    static void arraySize(JsonNode a,int max) {if(a.isEmpty()||a.size()>max)throw ApiException.badRequest("Нужен непустой массив, не более "+max+" элементов");}
    static List<String> ids(JsonNode a) {arraySize(a,100_000);var list=new ArrayList<String>();var set=new HashSet<String>();for(JsonNode n:a){String id=n.asText();if(id.isBlank()||!set.add(id))throw ApiException.badRequest("Нужны непустые уникальные id");list.add(id);}return list;}
    static List<Screen> screens(Scene s,JsonNode p) {return ids(p.path("screenIds")).stream().map(id->screen(s,id)).toList();}
    static Screen screen(Scene s,String id) {return s.getScreens().stream().filter(v->v.getId().equals(id)).findFirst().orElseThrow(()->ApiException.notFound("Нет экрана в сцене "+id));}
    static ScreenGroup group(Scene s,String id) {ScreenGroup g=s.groupById(id);if(g==null)throw ApiException.notFound("Нет группы в сцене "+id);return g;}
    static CabinetInstance cabinet(Screen s,String id) {CabinetInstance cab=s.cabinetById(id);if(cab==null)throw ApiException.notFound("Нет кабинета в экране "+id);return cab;}
    static int positive(JsonNode p,String field,int fallback) {int v=p.path(field).asInt(fallback);if(v<1)throw ApiException.badRequest(field+" должен быть >0");return v;}
    static void gridLimit(long minR,long minC,long maxR,long maxC,int max) {
        long rows=maxR-minR+1,cols=maxC-minC+1;
        if(rows>max||cols>max||rows*cols>max)throw ApiException.badRequest("Итоговая сетка больше "+max+" ячеек");
    }
    static Settings settings(Screen s) {return new Settings(s.getId(),s.getNotes(),s.getMountType().name(),s.getRefreshRateHz(),s.getColorBitDepth(),s.getTagColor().name(),s.getGroupId());}
    static Geometry geometry(AppModel m,Screen s) {
        return new Geometry(s.getId(),s.getRows(),s.getCols(),s.getPosXMm(),s.getPosYMm(),s.getCabinets().stream().map(c->{
            String effective=c.getCabinetTypeId()!=null?c.getCabinetTypeId():s.getCabinetTypeId(); CabinetType type=m.getWorkspace().cabinetTypeById(effective);
            return new Cell(c.getId(),c.getRowIndex(),c.getColIndex(),c.isHidden(),c.getPhase(),c.getCabinetTypeId(),effective,
                    c.getShapeOverride()==null?null:c.getShapeOverride().name(),c.getRotationOverride(),c.getOffsetXMm(),c.getOffsetYMm(),
                    type==null?List.of():type.getAllowedShapes().stream().map(Enum::name).toList());
        }).toList());
    }
    static List<Group> groups(Scene s) {return s.getScreenGroups().stream().map(g->new Group(g.getId(),g.getName(),g.getTagColor().name(),g.isCollapsed(),s.screensOf(g).stream().map(Screen::getId).toList())).toList();}
}
