package com.vjstb.ledscheme.api.ops;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.vjstb.ledscheme.api.*;
import com.vjstb.ledscheme.model.*;
import com.vjstb.ledscheme.service.AppModel;
import java.util.*;
import java.util.function.Supplier;

/** Sheet-scoped engineering edits. Temporary sheet selection stays inside the atomic model batch, so callers
 * can edit a specified sheet without stealing the engineer's open tab. Endpoints are validated before linking. */
public final class SchemaEditOps {
    private SchemaEditOps() { }
    public static void register(ApiRegistry r) {
        r.register(ApiOperation.op("schema.inspect", ApiScope.READ).title("Полная структура листа")
                .description("Снимок листа с полными свойствами узлов, карт/гнёзд, размещений портов и связей/маршрутов. "
                        + "Координаты локальные, в единицах холста схемы при масштабе 100%, не миллиметры. "
                        + "Снимок formatVersion=1; поля объектов соответствуют текущему формату приложения. Чтение не выбирает лист.")
                .params(base().build()).handler((c, p) -> inspect(c.model(), sheet(c.model(), p))));
        write(r, "schema.sheet.create", "Новый лист схемы", "Создаёт лист питания или сигнала; сохраняет текущую вкладку. Ответ — полный снимок нового листа.",
                ApiJson.object().string("sceneId", "Текущая сцена", true).enumString("mode", "Режим", true, "POWER", "SIGNAL")
                        .string("name", "Уникальное имя в режиме", true), (c, p) -> {
                    SchemaMode mode = SchemaMode.valueOf(p.path("mode").asText());
                    return preserve(c.model(), mode, () -> inspect(c.model(), c.model().addSchemaSheet(mode, ApiJson.requireText(p, "name"))));
                });
        write(r, "schema.sheet.update", "Настроить лист", "Имя, порядок от 0, размеры шрифта узлов/связей. resetFonts=true сбрасывает оба размера; не совмещать со значениями. Ответ — снимок листа.",
                base().string("name", "Имя", false).integer("orderIndex", "Позиция листа от 0", false)
                        .integer("nodeFontSize", "Шрифт узлов, 0–72; 0 — стандартный", false).integer("edgeFontSize", "Шрифт связей, 0–72", false)
                        .bool("resetFonts", "Вернуть стандартные шрифты", false), (c, p) -> {
                    AppModel m = c.model(); SchemaSheet s = sheet(m, p);
                    resetExclusive(p, "resetFonts", "nodeFontSize", "edgeFontSize");
                    Integer nf = p.path("resetFonts").asBoolean() ? null : p.has("nodeFontSize") ? font(p, "nodeFontSize") : s.getDefaultFontSize();
                    Integer ef = p.path("resetFonts").asBoolean() ? null : p.has("edgeFontSize") ? font(p, "edgeFontSize") : s.getDefaultEdgeFontSize();
                    if (p.has("orderIndex") && (p.path("orderIndex").asInt() < 0 || p.path("orderIndex").asInt() >= m.schemaSheets(s.getMode()).size())) throw ApiException.badRequest("orderIndex вне списка листов");
                    if (p.has("name")) m.renameSchemaSheet(s, ApiJson.requireText(p, "name"));
                    if (p.has("orderIndex")) m.moveSchemaSheet(s, p.path("orderIndex").asInt());
                    if (p.has("nodeFontSize") || p.has("edgeFontSize") || p.path("resetFonts").asBoolean()) m.setSchemaSheetFontSizes(s, nf, ef);
                    return inspect(m, s);
                });
        write(r, "schema.sheet.duplicate", "Копировать лист", "Копирует лист с независимыми узлами/связями; сохраняет открытую вкладку. Ответ — новая схема.", base(),
                (c, p) -> { SchemaSheet s = sheet(c.model(), p); return preserve(c.model(), s.getMode(), () -> inspect(c.model(), c.model().duplicateSchemaSheet(s))); });
        write(r, "schema.sheet.delete", "Удалить лист", "Удаляет лист с содержимым; последний лист режима удалить нельзя. Отмена восстанавливает содержимое.", base(),
                (c, p) -> { SchemaSheet s = sheet(c.model(), p); c.model().deleteSchemaSheet(s); return Map.of("deletedSheetId", s.getId()); });
        write(r, "schema.node.create", "Добавить блок", "Добавляет блок по presetId из library.equipment или по type. "
                        + "Для SCREEN требуется screenId текущей сцены. x/y — координаты холста. presetId и type не совмещать. Ответ — полные свойства блока.",
                base().string("presetId", "Модель оборудования из библиотеки", false).enumString("type", "Тип собственного блока", false, names(SchemaNodeType.values()))
                        .string("label", "Подпись (обязательна без presetId)", false).string("screenId", "Экран для блока SCREEN", false)
                        .number("x", "X на холсте", true).number("y", "Y на холсте", true), (c, p) -> {
                    AppModel m = c.model(); SchemaSheet s = sheet(m, p);
                    if (p.has("presetId") && (p.has("type") || p.has("screenId"))) throw ApiException.badRequest("presetId нельзя совмещать с type/screenId");
                    return inSheet(m, s, () -> {
                        SchemaNode n;
                        if (p.has("presetId")) {
                            var preset = m.equipmentPresetById(ApiJson.requireText(p, "presetId"));
                            if (preset == null) throw ApiException.notFound("Нет модели оборудования");
                            if (preset.getMode() != s.getMode()) throw ApiException.badRequest("Модель оборудования другого режима");
                            n = m.addSchemaNodeFromPreset(s.getMode(), preset, p.path("x").asDouble(), p.path("y").asDouble());
                            if (p.has("label")) m.updateSchemaNode(n, p.path("label").asText(), n.getType(), n.getScreenRefId());
                        } else {
                            SchemaNodeType type = SchemaNodeType.valueOf(ApiJson.requireText(p, "type"));
                            String screenId = ApiJson.optText(p, "screenId");
                            if (type == SchemaNodeType.SCREEN) {
                                if (screenId == null || m.getCurrentScene().getScreens().stream().noneMatch(x -> x.getId().equals(screenId))) throw ApiException.badRequest("Нужен screenId текущей сцены");
                            } else if (screenId != null) throw ApiException.badRequest("screenId допустим только для SCREEN");
                            n = m.addSchemaNode(s.getMode(), type, ApiJson.requireText(p, "label"), p.path("x").asDouble(), p.path("y").asDouble(), screenId);
                        }
                        return tree(n);
                    });
                });
        write(r, "schema.node.update", "Настроить блок", "Подпись, тип/внешний вид, положение/размер, ориентация, блокировка, показ портов, шрифт, запас нагрузки. Цвет блока определяется типом и оформлением схемы; произвольного RGB у блока нет. "
                        + "Заблокированный блок нельзя переместить без positionLocked=false. Ответ — блок; неуказанные поля сохраняются.",
                nodeParams().string("label", "Подпись", false).enumString("type", "Тип/внешний вид как в меню блока; SCREEN нельзя менять или назначать", false, names(SchemaNodeType.values())).number("x", "X", false).number("y", "Y", false)
                        .number("width", "Ширина >0", false).number("height", "Высота >0", false)
                        .enumString("orientation", "Ориентация", false, names(NodeOrientation.values())).bool("positionLocked", "Запрет перемещения", false)
                        .bool("onlyUsedPorts", "Только используемые порты", false).bool("unitsWhenSmall", "Гнёзда при малом масштабе", false)
                        .integer("fontSize", "Шрифт 0–72; 0 — стандартный", false).bool("resetFont", "Сброс шрифта", false)
                        .number("loadDeratingPercent", "Запас нагрузки 0–100%", false).bool("resetLoadDerating", "Сброс запаса", false), (c, p) -> {
                    AppModel m = c.model(); SchemaNode n = node(m, p, "nodeId");
                    resetExclusive(p, "resetFont", "fontSize"); resetExclusive(p, "resetLoadDerating", "loadDeratingPercent");
                    if (p.has("type") && (n.getType() == SchemaNodeType.SCREEN || p.path("type").asText().equals("SCREEN"))) throw ApiException.badRequest("Тип SCREEN нельзя менять через оформление блока");
                    if (p.has("fontSize")) font(p, "fontSize");
                    for (String dim : List.of("width", "height")) if (p.has(dim) && p.path(dim).asDouble() <= 0) throw ApiException.badRequest(dim + " >0");
                    if (p.has("loadDeratingPercent") && (p.path("loadDeratingPercent").asDouble() < 0 || p.path("loadDeratingPercent").asDouble() > 100)) throw ApiException.badRequest("Запас 0–100%");
                    if ((p.has("x") || p.has("y")) && n.isPositionLocked() && (!p.has("positionLocked") || p.path("positionLocked").asBoolean())) throw new ApiException(409, "node_locked", "Блок заблокирован");
                    if (p.has("positionLocked") && !p.path("positionLocked").asBoolean()) m.setSchemaNodesPositionLocked(List.of(n), false);
                    if (p.has("label") || p.has("type")) m.updateSchemaNode(n, p.path("label").asText(n.getLabel()), p.has("type") ? SchemaNodeType.valueOf(p.path("type").asText()) : n.getType(), n.getScreenRefId());
                    if (p.has("x") || p.has("y")) m.moveSchemaNode(n, p.path("x").asDouble(n.getX()), p.path("y").asDouble(n.getY()));
                    if (p.has("width") || p.has("height")) m.resizeSchemaNode(n, p.path("width").asDouble(n.getWidth()), p.path("height").asDouble(n.getHeight()));
                    if (p.has("orientation")) m.setSchemaNodesOrientation(List.of(n), NodeOrientation.valueOf(p.path("orientation").asText()));
                    if (p.has("onlyUsedPorts")) m.setOnlyUsedPorts(List.of(n), p.path("onlyUsedPorts").asBoolean());
                    if (p.has("unitsWhenSmall")) m.setSchemaNodesUnitsWhenSmall(List.of(n), p.path("unitsWhenSmall").asBoolean());
                    if (p.has("fontSize") || p.path("resetFont").asBoolean()) m.setSchemaNodesFontSize(List.of(n), p.path("resetFont").asBoolean() ? null : font(p, "fontSize"));
                    if (p.has("loadDeratingPercent") || p.path("resetLoadDerating").asBoolean()) m.setSchemaNodeLoadDeratingPercent(n, p.path("resetLoadDerating").asBoolean() ? null : Double.valueOf(p.path("loadDeratingPercent").asDouble()));
                    if (p.path("positionLocked").asBoolean()) m.setSchemaNodesPositionLocked(List.of(n), true);
                    return tree(n);
                });
        write(r, "schema.node.delete", "Удалить блок", "Удаляет блок и его связи. Ответ — снимок листа.", nodeParams(),
                (c, p) -> { SchemaSheet s = sheet(c.model(), p); c.model().deleteSchemaNode(node(c.model(), p, "nodeId")); return inspect(c.model(), s); });
        write(r, "schema.nodes.align", "Выровнять блоки", "Выравнивает выбранные блоки в пределах листа с учётом блокировки положения; один Ctrl+Z.",
                base().array("nodeIds", "id блоков", true, stringItem()).enumString("alignment", "Выравнивание", true, names(AppModel.SchemaNodeAlignment.values())),
                (c, p) -> { List<SchemaNode> nodes = new ArrayList<>(); for (JsonNode id : p.path("nodeIds")) nodes.add(node(c.model(), p, id.asText(), true)); c.model().alignSchemaNodes(nodes, AppModel.SchemaNodeAlignment.valueOf(p.path("alignment").asText())); return inspect(c.model(), sheet(c.model(), p)); });
        write(r, "schema.arrange", "Расставить блоки", "Автоматически расставляет блоки указанного листа, сохраняя выбранную вкладку; ответ — снимок листа.", base(),
                (c, p) -> { SchemaSheet s = sheet(c.model(), p); return inSheet(c.model(), s, () -> { c.model().arrangeSchemaNodes(s.getMode()); return inspect(c.model(), s); }); });
        write(r, "schema.populate", "Заполнить схему", "Добавляет отсутствующие блоки расключённых экранов/контроллеров в ПЕРВЫЙ лист выбранного режима, как UI. "
                        + "Остальные листы не меняет. autoConnectSockets включает автосоединение гнёзд. Ответ — первый лист.",
                ApiJson.object().string("sceneId", "Текущая сцена", true).enumString("mode", "Режим", true, "POWER", "SIGNAL")
                        .bool("autoConnectSockets", "Соединить гнёзда", false), (c, p) -> {
                    SchemaMode mode = SchemaMode.valueOf(p.path("mode").asText()); c.model().autoPopulateSchema(mode, p.path("autoConnectSockets").asBoolean());
                    return inspect(c.model(), c.model().schemaSheets(mode).get(0));
                });
        write(r, "schema.edge.create", "Соединить блоки", "Соединяет узлы одного листа, опционально конкретные группы гнёзд или кабинеты-вводы. "
                        + "Гнездо и кабинет на одном конце несовместимы. Проверяет существование концов; инженерную совместимость/нагрузку проверяйте check.scene. Ответ — связь.",
                base().string("fromNodeId", "Источник", true).string("toNodeId", "Приёмник", true)
                        .string("fromPortId", "Группа гнёзд источника", false).string("toPortId", "Группа гнёзд приёмника", false)
                        .string("fromCabinetId", "Кабинет-ввод источника", false).string("toCabinetId", "Кабинет-ввод приёмника", false)
                        .string("label", "Подпись", false).enumString("routeMode", "Режим маршрута", false, names(EdgeRouteMode.values())), (c, p) -> {
                    AppModel m = c.model(); SchemaNode a = node(m, p, "fromNodeId"), b = node(m, p, "toNodeId");
                    endpoint(m, a, ApiJson.optText(p, "fromPortId"), ApiJson.optText(p, "fromCabinetId"));
                    endpoint(m, b, ApiJson.optText(p, "toPortId"), ApiJson.optText(p, "toCabinetId"));
                    return tree(m.addSchemaEdge(a.getMode(), a.getId(), ApiJson.optText(p, "fromPortId"), ApiJson.optText(p, "fromCabinetId"),
                            b.getId(), ApiJson.optText(p, "toPortId"), ApiJson.optText(p, "toCabinetId"), p.path("label").asText(""),
                            p.has("routeMode") ? EdgeRouteMode.valueOf(p.path("routeMode").asText()) : EdgeRouteMode.AUTO));
                });
        write(r, "schema.edge.update", "Настроить связь", "Подпись, кабель/число/метраж, пунктир/RGB, шрифт, смещение подписи, маршрут и точки. "
                        + "Новые waypoints включают MANUAL; не совмещать с другим routeMode. resetColor/resetFont/resetLength сбрасывают соответствующее значение. Ответ — связь.",
                edgeParams().string("label", "Свободная подпись (не совмещать с параметрами кабеля)", false)
                        .string("wireType", "Тип кабеля; обязателен, если ещё не задан", false).integer("wireCount", "Количество ≥1", false).number("lengthM", "Длина ≥0 м; 0 — неизвестна", false)
                        .bool("resetLength", "Сброс метража", false).bool("dashed", "Пунктир", false).integer("color", "RGB 0..16777215", false)
                        .bool("resetColor", "Стандартный цвет", false).integer("fontSize", "Шрифт 0–72; 0 — стандартный", false).bool("resetFont", "Сброс шрифта", false)
                        .number("labelDx", "Смещение подписи X", false).number("labelDy", "Смещение подписи Y", false)
                        .enumString("routeMode", "Режим маршрута", false, names(EdgeRouteMode.values()))
                        .array("waypoints", "Локальные точки маршрута", false, ApiJson.object().number("x", "X", true).number("y", "Y", true).build()), (c, p) -> {
                    AppModel m = c.model(); SchemaEdge e = edge(m, p);
                    resetExclusive(p, "resetColor", "color"); resetExclusive(p, "resetFont", "fontSize"); resetExclusive(p, "resetLength", "lengthM");
                    if (p.has("label") && (p.has("wireType") || p.has("wireCount") || p.has("lengthM") || p.path("resetLength").asBoolean())) throw ApiException.badRequest("Свободная подпись или структурированный кабель");
                    if (p.has("wireCount") && p.path("wireCount").asInt() < 1) throw ApiException.badRequest("wireCount ≥1");
                    if (p.has("lengthM") && p.path("lengthM").asDouble() < 0) throw ApiException.badRequest("lengthM ≥0");
                    if (p.has("color")) MaskEditOps.rgb(p, "color"); if (p.has("fontSize")) font(p, "fontSize");
                    if (p.has("waypoints") && p.has("routeMode") && !p.path("routeMode").asText().equals("MANUAL")) throw ApiException.badRequest("waypoints требуют MANUAL");
                    if (p.path("waypoints").size() > 1000) throw ApiException.badRequest("Не более 1000 точек");
                    if (p.has("label")) m.updateSchemaEdgeLabel(e, p.path("label").asText());
                    if (p.has("wireType") || p.has("wireCount") || p.has("lengthM") || p.path("resetLength").asBoolean())
                        m.updateSchemaEdgeWire(e, p.path("wireCount").asInt(e.getWireCount() == null ? 1 : e.getWireCount()),
                                p.path("wireType").asText(e.getWireType()), p.path("resetLength").asBoolean() ? null : p.has("lengthM") ? Double.valueOf(p.path("lengthM").asDouble()) : e.getLengthM());
                    if (p.has("dashed")) m.setSchemaEdgeDashed(e, p.path("dashed").asBoolean());
                    if (p.has("color") || p.path("resetColor").asBoolean()) m.setSchemaEdgeColor(e, p.path("resetColor").asBoolean() ? null : Integer.valueOf(MaskEditOps.rgb(p, "color")));
                    if (p.has("fontSize") || p.path("resetFont").asBoolean()) m.setSchemaEdgeFontSize(e, p.path("resetFont").asBoolean() ? null : font(p, "fontSize"));
                    if (p.has("labelDx") || p.has("labelDy")) m.setSchemaEdgeLabelOffset(e, p.path("labelDx").asDouble(e.getLabelDx()), p.path("labelDy").asDouble(e.getLabelDy()));
                    if (p.has("waypoints")) { List<EdgeWaypoint> points = new ArrayList<>(); p.path("waypoints").forEach(v -> points.add(new EdgeWaypoint(v.path("x").asDouble(), v.path("y").asDouble()))); m.convertEdgeToManualWithRoute(e, points); }
                    else if (p.has("routeMode")) m.setEdgeRouteMode(e, EdgeRouteMode.valueOf(p.path("routeMode").asText()));
                    return tree(e);
                });
        write(r, "schema.edge.delete", "Удалить связь", "Удаляет связь; ответ — снимок листа.", edgeParams(), (c, p) -> { c.model().deleteSchemaEdge(edge(c.model(), p)); return inspect(c.model(), sheet(c.model(), p)); });
        write(r, "schema.edges.reroute", "Перетрассировать связи", "Сбрасывает маршруты выбранных связей одного листа как команда UI; ответ — снимок листа.",
                base().array("edgeIds", "id связей", true, stringItem()), (c, p) -> {
                    List<SchemaEdge> edges = new ArrayList<>(); for (JsonNode id : p.path("edgeIds")) { ObjectNode v = ((ObjectNode) p).deepCopy(); v.put("edgeId", id.asText()); edges.add(edge(c.model(), v)); }
                    c.model().rerouteEdges(edges); return inspect(c.model(), sheet(c.model(), p));
                });
    }

    static void write(ApiRegistry r, String name, String title, String desc, ApiJson.SchemaBuilder params, ApiOperation.Handler handler) {
        r.register(ApiOperation.op(name, ApiScope.WRITE).title(title).description(desc + " Правка текущей сцены, один шаг отмены.").params(params.build()).sceneGuard().handler(handler));
    }
    static ApiJson.SchemaBuilder base() { return ApiJson.object().string("sceneId", "id сцены", true).string("sheetId", "id листа", true); }
    static ApiJson.SchemaBuilder nodeParams() { return base().string("nodeId", "id блока", true); }
    static ApiJson.SchemaBuilder edgeParams() { return base().string("edgeId", "id связи", true); }
    static String[] names(Enum<?>[] values) { return Arrays.stream(values).map(Enum::name).toArray(String[]::new); }
    static ObjectNode stringItem() { return ApiJson.MAPPER.createObjectNode().put("type", "string"); }
    static SchemaSheet sheet(AppModel m, JsonNode p) {
        Scene scene = ProjectOps.scene(m, ApiJson.requireText(p, "sceneId"));
        SchemaSheet s = m.schemaSheetById(scene, ApiJson.requireText(p, "sheetId"));
        if (s == null) throw ApiException.notFound("Нет листа в указанной сцене"); return s;
    }
    static SchemaNode node(AppModel m, JsonNode p, String field) { return node(m, p, ApiJson.requireText(p, field), true); }
    static SchemaNode node(AppModel m, JsonNode p, String id, boolean literal) {
        SchemaSheet s = sheet(m, p);
        return m.schemaNodesOfSheet(ProjectOps.scene(m, p.path("sceneId").asText()), s.getId()).stream()
                .filter(n -> n.getId().equals(id)).findFirst().orElseThrow(() -> ApiException.notFound("Нет блока на листе " + id));
    }
    static SchemaEdge edge(AppModel m, JsonNode p) {
        SchemaSheet s = sheet(m, p); String id = ApiJson.requireText(p, "edgeId");
        return m.schemaEdgesOfSheet(ProjectOps.scene(m, p.path("sceneId").asText()), s.getId()).stream()
                .filter(e -> e.getId().equals(id)).findFirst().orElseThrow(() -> ApiException.notFound("Нет связи на листе " + id));
    }
    static ObjectNode tree(Object object) { return ApiJson.MAPPER.valueToTree(object); }
    static ObjectNode inspect(AppModel m, SchemaSheet s) {
        ObjectNode out = ApiJson.MAPPER.createObjectNode().put("formatVersion", 1);
        out.set("sheet", tree(s));
        Scene scene = m.getProjects().stream().flatMap(p -> p.getScenes().stream()).filter(v -> v.getSchemaSheets().contains(s)).findFirst().orElseThrow();
        out.set("nodes", ApiJson.MAPPER.valueToTree(m.schemaNodesOfSheet(scene, s.getId())));
        out.set("edges", ApiJson.MAPPER.valueToTree(m.schemaEdgesOfSheet(scene, s.getId())));
        return out;
    }
    static <T> T preserve(AppModel m, SchemaMode mode, Supplier<T> action) {
        SchemaSheet before = m.currentSchemaSheet(mode);
        try { return action.get(); } finally { if (before != null && m.schemaSheetById(m.getCurrentScene(), before.getId()) != null) m.selectSchemaSheet(before); }
    }
    static <T> T inSheet(AppModel m, SchemaSheet sheet, Supplier<T> action) {
        return preserve(m, sheet.getMode(), () -> { m.selectSchemaSheet(sheet); return action.get(); });
    }
    static Integer font(JsonNode p, String key) {
        int v = p.path(key).asInt(); if (v < 0 || v > 72) throw ApiException.badRequest(key + ": 0–72"); return v == 0 ? null : Integer.valueOf(v);
    }
    static void resetExclusive(JsonNode p, String reset, String... fields) {
        if (p.path(reset).asBoolean()) for (String field : fields) if (p.has(field)) throw ApiException.badRequest(reset + " нельзя совмещать с " + field);
    }
    static List<CardPort> ports(SchemaNode n) { List<CardPort> ports = new ArrayList<>(n.getPowerConnectors()); n.getCards().forEach(c -> ports.addAll(c.getPorts())); return ports; }
    static CardPort port(SchemaNode n, String id) { return ports(n).stream().filter(p -> p.getId().equals(id)).findFirst().orElseThrow(() -> ApiException.notFound("Нет гнезда " + id)); }
    private static void endpoint(AppModel m, SchemaNode n, String portId, String cabinetId) {
        if (portId != null && cabinetId != null) throw ApiException.badRequest("Укажите гнездо или кабинет, не оба");
        if (portId != null) port(n, portId);
        if (cabinetId != null) {
            Screen screen = m.getCurrentScene().getScreens().stream().filter(s -> s.getId().equals(n.getScreenRefId())).findFirst().orElseThrow(() -> ApiException.badRequest("Блок не связан с экраном"));
            if (!m.chainEndpointSocketCabinetIds(n.getMode(), screen).contains(cabinetId)) throw ApiException.badRequest("Кабинет не является вводом цепочки");
        }
    }
}
