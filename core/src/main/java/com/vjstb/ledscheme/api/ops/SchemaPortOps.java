package com.vjstb.ledscheme.api.ops;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.vjstb.ledscheme.api.*;
import com.vjstb.ledscheme.model.*;
import com.vjstb.ledscheme.service.AppModel;
import java.util.*;
import static com.vjstb.ledscheme.api.ops.SchemaEditOps.*;

/** Cards and sockets are first-class editing targets; do not leave dangling connections when removing them. */
public final class SchemaPortOps {
    private SchemaPortOps() { }
    public static void register(ApiRegistry r) {
        ObjectNode port = ApiJson.object().string("id", "Существующий id только при обновлении карты; для нового гнезда не задавать", false)
                .string("connectorType", "Тип разъёма из библиотеки интерфейсов", true)
                .enumString("direction", "Направление", true, names(PortDirection.values())).integer("count", "Количество 1–10000", true)
                .integer("phaseCount", "Фаз 1–3; по умолчанию 1", false).number("breakerAmps", "Номинал автомата >0 A", false)
                .enumString("role", "Роль; не задана — автоматическая", false, names(InterfaceRole.values()))
                .bool("thru", "Явный проходной порт; не задан — автоматический", false).build();
        write(r, "schema.card.add", "Добавить карту в блок", "Добавляет сигнальную карту с группами гнёзд. Для новых групп id не задавать. Ответ — полный блок.",
                nodeParams().string("name", "Имя карты", true).array("ports", "Группы гнёзд", true, port), (c, p) -> {
                    SchemaNode n = node(c.model(), p, "nodeId"); requireSignal(n);
                    List<CardPort> ports = parsePorts(p.path("ports"), Set.of());
                    c.model().addCardToNode(n, ApiJson.requireText(p, "name"), ports); return tree(n);
                });
        write(r, "schema.card.update", "Изменить карту блока", "Заменяет имя и весь состав групп карты. Для сохраняемых гнёзд передайте прежний id, "
                        + "иначе группа считается новой. Удаление подключённых групп требует disconnect=true и удаляет их связи одним действием. Ответ — блок.",
                nodeParams().string("cardId", "id карты", true).string("name", "Имя карты", true)
                        .array("ports", "Полный новый состав групп", true, port).bool("disconnect", "Удалить связи удаляемых групп", false), (c, p) -> {
                    SchemaNode n = node(c.model(), p, "nodeId"); requireSignal(n); SchemaCard card = card(n, p);
                    Set<String> oldIds = new HashSet<>(); card.getPorts().forEach(v -> oldIds.add(v.getId()));
                    List<CardPort> ports = parsePorts(p.path("ports"), oldIds);
                    Set<String> removed = new HashSet<>(oldIds); ports.forEach(v -> removed.remove(v.getId()));
                    disconnect(c.model(), n, removed, p.path("disconnect").asBoolean());
                    c.model().updateCardOnNode(n, card.getId(), ApiJson.requireText(p, "name"), ports); return tree(n);
                });
        write(r, "schema.card.delete", "Удалить карту блока", "Удаляет карту. При наличии соединений требуется disconnect=true; связи удаляются вместе с картой. Ответ — блок.",
                nodeParams().string("cardId", "id карты", true).bool("disconnect", "Удалить подключённые связи", false), (c, p) -> {
                    SchemaNode n = node(c.model(), p, "nodeId"); SchemaCard card = card(n, p);
                    Set<String> ids = new HashSet<>(); card.getPorts().forEach(v -> ids.add(v.getId()));
                    disconnect(c.model(), n, ids, p.path("disconnect").asBoolean()); c.model().removeCardFromNode(n, card.getId()); return tree(n);
                });
        var power = nodeParams().string("connectorType", "Силовой разъём", true).enumString("direction", "Направление", true, names(PortDirection.values()))
                .integer("count", "Количество 1–10000", true).integer("phaseCount", "Фаз 1–3", true).number("breakerAmps", "Автомат >0 A; не задан — номинал разъёма", false);
        write(r, "schema.powerPort.add", "Добавить силовые гнёзда", "Добавляет группу силовых гнёзд в блок питания. Ответ — блок с id новой группы.", power, (c, p) -> {
            SchemaNode n = node(c.model(), p, "nodeId"); requirePower(n); validatePort(p);
            c.model().addPowerConnectorToNode(n, ApiJson.requireText(p, "connectorType"), PortDirection.valueOf(p.path("direction").asText()), p.path("count").asInt(), p.path("phaseCount").asInt(), numberOrNull(p, "breakerAmps"));
            return tree(n);
        });
        write(r, "schema.powerPort.update", "Изменить силовые гнёзда", "Изменяет параметры группы с сохранением id/соединений. Полный набор параметров; отсутствие breakerAmps сбрасывает автомат. Ответ — блок.",
                nodeParams().string("portId", "id силовой группы", true).string("connectorType", "Разъём", true)
                        .enumString("direction", "Направление", true, names(PortDirection.values())).integer("count", "Количество", true)
                        .integer("phaseCount", "Фаз 1–3", true).number("breakerAmps", "Автомат >0 A", false), (c, p) -> {
                    SchemaNode n = node(c.model(), p, "nodeId"); requirePower(n); String id = ApiJson.requireText(p, "portId");
                    if (n.getPowerConnectors().stream().noneMatch(v -> v.getId().equals(id))) throw ApiException.notFound("Нет силовой группы");
                    validatePort(p); c.model().updatePowerConnectorOnNode(n, id, ApiJson.requireText(p, "connectorType"), PortDirection.valueOf(p.path("direction").asText()),
                            p.path("count").asInt(), p.path("phaseCount").asInt(), numberOrNull(p, "breakerAmps")); return tree(n);
                });
        write(r, "schema.powerPort.delete", "Удалить силовые гнёзда", "Удаляет силовую группу. Соединённые гнёзда требуют disconnect=true. Ответ — блок.",
                nodeParams().string("portId", "id группы", true).bool("disconnect", "Удалить связи", false), (c, p) -> {
                    SchemaNode n = node(c.model(), p, "nodeId"); requirePower(n); String id = ApiJson.requireText(p, "portId");
                    if (n.getPowerConnectors().stream().noneMatch(v -> v.getId().equals(id))) throw ApiException.notFound("Нет силовой группы");
                    disconnect(c.model(), n, Set.of(id), p.path("disconnect").asBoolean()); c.model().removePowerConnectorFromNode(n, id); return tree(n);
                });
        write(r, "schema.port.layout", "Настроить гнёзда на блоке", "Сторона/порядок, свёртка, роль, проходной режим и объединение в шину, смещение подписи шины. "
                        + "resetPlacement/resetCollapsed/resetRole/resetThru возвращают автоматические правила. Ответ — полный блок.",
                nodeParams().string("portId", "id группы гнёзд", true).enumString("side", "Сторона", false, names(NodeSide.values()))
                        .number("order", "Порядок на стороне", false).bool("resetPlacement", "Автосторона и порядок", false)
                        .bool("collapsed", "Свернуть группу", false).bool("resetCollapsed", "Автосвёртка", false)
                        .enumString("role", "Роль в проекте", false, names(InterfaceRole.values())).bool("resetRole", "Автороль", false)
                        .bool("thru", "Проходной", false).bool("resetThru", "Автотранзит", false).bool("mergedBus", "Объединить линии в шину", false)
                        .number("busLabelDx", "Смещение подписи шины X", false).number("busLabelDy", "Смещение подписи шины Y", false), (c, p) -> {
                    AppModel m = c.model(); SchemaNode n = node(m, p, "nodeId"); String id = ApiJson.requireText(p, "portId"); port(n, id);
                    resetExclusive(p, "resetPlacement", "side", "order"); resetExclusive(p, "resetCollapsed", "collapsed");
                    resetExclusive(p, "resetRole", "role"); resetExclusive(p, "resetThru", "thru");
                    PortPlacement old = n.findPortPlacement(id);
                    if (p.has("side") || p.has("order") || p.path("resetPlacement").asBoolean()) {
                        NodeSide side = p.path("resetPlacement").asBoolean() ? null : p.has("side") ? NodeSide.valueOf(p.path("side").asText()) : old == null ? null : old.getSide();
                        Double order = p.path("resetPlacement").asBoolean() ? null : p.has("order") ? Double.valueOf(p.path("order").asDouble()) : old == null ? null : old.getOrder();
                        m.setPortPlacement(n, id, side, order);
                    }
                    if (p.has("collapsed") || p.path("resetCollapsed").asBoolean()) m.setGroupCollapsed(n, id, p.path("resetCollapsed").asBoolean() ? null : Boolean.valueOf(p.path("collapsed").asBoolean()));
                    if (p.has("role") || p.path("resetRole").asBoolean()) m.setPortRoleOverride(n, id, p.path("resetRole").asBoolean() ? null : InterfaceRole.valueOf(p.path("role").asText()));
                    if (p.has("thru") || p.path("resetThru").asBoolean()) m.setPortThruOverride(n, id, p.path("resetThru").asBoolean() ? null : Boolean.valueOf(p.path("thru").asBoolean()));
                    if (p.has("mergedBus")) m.setSchemaBusMerged(n, id, p.path("mergedBus").asBoolean());
                    if (p.has("busLabelDx") || p.has("busLabelDy")) { double[] previous = n.getBusLabelOffsets().getOrDefault(id, new double[]{0, 0}); m.setSchemaBusLabelOffset(n, id, p.path("busLabelDx").asDouble(previous[0]), p.path("busLabelDy").asDouble(previous[1])); }
                    return tree(n);
                });
    }
    private static void requireSignal(SchemaNode n) { if (n.getMode() != SchemaMode.SIGNAL) throw ApiException.badRequest("Карты добавляются в сигнальный блок"); }
    private static void requirePower(SchemaNode n) { if (n.getMode() != SchemaMode.POWER) throw ApiException.badRequest("Нужен блок питания"); }
    private static SchemaCard card(SchemaNode n, JsonNode p) {
        String id = ApiJson.requireText(p, "cardId"); return n.getCards().stream().filter(c -> c.getId().equals(id)).findFirst().orElseThrow(() -> ApiException.notFound("Нет карты в блоке"));
    }
    private static Double numberOrNull(JsonNode p, String key) { return p.has(key) ? Double.valueOf(p.path(key).asDouble()) : null; }
    private static void validatePort(JsonNode p) {
        if (ApiJson.requireText(p, "connectorType").length() > 200) throw ApiException.badRequest("Слишком длинный тип разъёма");
        if (p.path("count").asInt() < 1 || p.path("count").asInt() > 10000) throw ApiException.badRequest("count: 1–10000");
        if (p.path("phaseCount").asInt(1) < 1 || p.path("phaseCount").asInt(1) > 3) throw ApiException.badRequest("phaseCount: 1–3");
        if (p.has("breakerAmps") && p.path("breakerAmps").asDouble() <= 0) throw ApiException.badRequest("breakerAmps >0");
    }
    private static List<CardPort> parsePorts(JsonNode items, Set<String> allowedIds) {
        if (items.size() > 1000) throw ApiException.badRequest("Не более 1000 групп гнёзд");
        List<CardPort> out = new ArrayList<>(); Set<String> seen = new HashSet<>();
        for (JsonNode p : items) {
            validatePort(p); CardPort port = new CardPort(ApiJson.requireText(p, "connectorType"), PortDirection.valueOf(p.path("direction").asText()), p.path("count").asInt());
            if (p.has("id")) { String id = ApiJson.requireText(p, "id"); if (!allowedIds.contains(id)) throw ApiException.badRequest("id не принадлежит редактируемой карте"); port.setId(id); }
            if (!seen.add(port.getId())) throw ApiException.badRequest("Повтор id гнезда");
            port.setPhaseCount(p.path("phaseCount").asInt(1)); port.setBreakerAmps(numberOrNull(p, "breakerAmps"));
            if (p.has("role")) port.setRole(InterfaceRole.valueOf(p.path("role").asText()));
            if (p.has("thru")) port.setThru(p.path("thru").asBoolean()); out.add(port);
        }
        return out;
    }
    private static void disconnect(AppModel m, SchemaNode n, Set<String> ids, boolean allowed) {
        List<SchemaEdge> edges = m.schemaEdgesOfSheet(m.getCurrentScene(), n.getSheetId()).stream()
                .filter(e -> n.getId().equals(e.getFromNodeId()) && e.getFromPortId() != null && ids.contains(e.getFromPortId())
                        || n.getId().equals(e.getToNodeId()) && e.getToPortId() != null && ids.contains(e.getToPortId())).toList();
        if (!edges.isEmpty() && !allowed) throw new ApiException(409, "ports_connected", "Удаляемые гнёзда подключены; disconnect=true удалит их связи");
        if (!edges.isEmpty()) m.deleteSchemaEdges(edges);
    }
}
