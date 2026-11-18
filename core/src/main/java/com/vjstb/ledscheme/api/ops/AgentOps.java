package com.vjstb.ledscheme.api.ops;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.vjstb.ledscheme.AppInfo;
import com.vjstb.ledscheme.api.*;
import com.vjstb.ledscheme.service.AppModel;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Locale;
import java.util.function.Function;

/**
 * A new engineering agent must not reverse engineer the application on every connection.
 * The short bootstrap points to complete, live operation schemas and paginated library records.
 * Documentation is packaged with the build; no project, selection, preference or token is changed by these reads.
 */
public final class AgentOps {
    private AgentOps() { }
    private static final String DOC_VERSION = "2026-11-18.21";
    private static final String START = guide("start");
    private static final String PREFERENCES = guide("preferences");

    private record Category(String id, String title, Function<AppModel, List<?>> entries) { }
    private static final List<Category> CATEGORIES = List.of(
            new Category("cabinets", "Кабинеты и LED-модули", m -> m.getCabinetTypes()),
            new Category("equipment", "Оборудование, контроллеры, карты и гнёзда", m -> m.getEquipmentPresets()),
            new Category("equipmentSeries", "Серии оборудования", m -> m.getEquipmentSeries()),
            new Category("cables", "Кабели", m -> m.getCableTypes()),
            new Category("interfaces", "Интерфейсы", m -> m.getInterfaceTypes()),
            new Category("powerConnectors", "Силовые разъёмы", m -> m.getPowerConnectorPresets()),
            new Category("cableLengths", "Профили длин кабелей", m -> m.getCableLengthProfiles()),
            new Category("hoists", "Лебёдки", m -> m.getHoistTypes()),
            new Category("trusses", "Фермы", m -> m.getTrussProfiles()),
            new Category("structureFrames", "Рамы конструктива", m -> m.getStructureFrameTypes()),
            new Category("cases", "Кофры", m -> m.getCaseTypes()),
            new Category("vehicles", "Транспорт", m -> m.getVehicleTypes()),
            new Category("roomEquipment", "Оборудование пультовой", m -> m.getRoomEquipmentTypes()),
            new Category("roomFurniture", "Мебель пультовой", m -> m.getRoomFurnitureTypes()),
            new Category("receiverCards", "Приёмные карты", m -> m.getReceiverCardTypes()),
            new Category("powerSupplies", "Блоки питания", m -> m.getPowerSupplyTypes()),
            new Category("networkDevices", "Сетевые устройства", m -> m.getNetworkDeviceTypes()));

    public static void register(ApiRegistry r) {
        r.register(ApiOperation.op("agent.bootstrap", ApiScope.READ).title("Старт агента")
                .description("Прочитайте первым: инструкция, правила памяти инженера, версии, текущее состояние, "
                        + "краткий каталог реально доступных операций и библиотек. Полные схемы — agent.operations; "
                        + "все записи библиотек — library.entries. Только чтение, без переключения сцены.")
                .handler((ctx, p) -> {
                    ObjectNode out = ApiJson.MAPPER.createObjectNode();
                    out.put("appVersion", AppInfo.VERSION).put("apiVersion", HttpApiServer.API_VERSION)
                            .put("documentationVersion", DOC_VERSION).put("instructions", START)
                            .put("engineerPreferencesInstructions", PREFERENCES)
                            .put("applicationPreferencesStorageAvailable", true)
                            .put("preferencesReadOperation", "agent.preferences.get")
                            .put("defaultPreferencesProfile", "default")
                            .put("presenceOperation", "agent.presence")
                            .put("presenceAvailable", com.vjstb.ledscheme.service.Modules.isEnabled(com.vjstb.ledscheme.service.Modules.AGENT_VISUALIZER));
                    out.set("state", ApiJson.MAPPER.valueToTree(CoreOps.state(ctx.model(), ctx.runtime().revision())));
                    out.set("operations", operations(ctx, null, null, false));
                    out.set("libraries", catalog(ctx.model()));
                    out.putArray("guides").add("start").add("preferences").add("reference").add("connection");
                    return out;
                }));
        r.register(ApiOperation.op("agent.guide", ApiScope.READ).title("Инструкции агенту")
                .description("Полный текст стартовой инструкции или правил долговременной памяти инженера; "
                        + "поставляется вместе с версией приложения.")
                .params(ApiJson.object().enumString("topic", "Раздел: вводная, память, справочник API, подключение", true,
                        "start", "preferences", "reference", "connection").build())
                .handler((ctx, p) -> ApiJson.MAPPER.createObjectNode().put("documentationVersion", DOC_VERSION)
                        .put("topic", p.path("topic").asText()).put("markdown",
                                guide(p.path("topic").asText()))));
        r.register(ApiOperation.op("agent.operations", ApiScope.READ).title("Справочник операций")
                .description("Полные описания и JSON Schema входа из живого реестра. Без фильтра — весь каталог; "
                        + "prefix/name ограничивают ответ. callable учитывает права вызывающего; отключённые модули "
                        + "не перечисляются. sceneGuard и отмена указаны явно.")
                .params(ApiJson.object().string("prefix", "Префикс имени, например canvas.", false)
                        .string("name", "Точное имя операции", false).build())
                .handler((ctx, p) -> operations(ctx, ApiJson.optText(p, "prefix"), ApiJson.optText(p, "name"), true)));
        r.register(ApiOperation.op("library.catalog", ApiScope.READ).title("Каталог библиотек")
                .description("Поддерживаемые API категории инженерных библиотек с количеством записей. Это локальная "
                        + "доступная библиотека, без сетевой синхронизации. Содержимое — library.entries.")
                .handler((ctx, p) -> catalog(ctx.model())));
        r.register(ApiOperation.op("library.entries", ApiScope.READ).title("Полные записи библиотеки")
                .description("Характеристики записей указанной категории, включая вложенные карты/гнёзда. "
                        + "Фильтры id/query необязательны; страницы offset/limit (1–200, по умолчанию 50), "
                        + "продолжать по nextOffset до null. total — количество после фильтра. Поля records следуют "
                        + "формату библиотеки текущей версии приложения (libraryFormatVersion). Чтение не синхронизирует "
                        + "сервер и не изменяет библиотеку. Между страницами проверяйте revision.")
                .params(ApiJson.object().string("category", "id категории из library.catalog", true)
                        .string("id", "Точный id записи", false).string("query", "Подстрока в характеристиках", false)
                        .integer("offset", "Смещение от 0", false).integer("limit", "Размер страницы 1–200", false).build())
                .handler((ctx, p) -> entries(ctx.model(), p)));
    }

    private static ArrayNode operations(ApiContext ctx, String prefix, String name, boolean details) {
        ArrayNode out = ApiJson.MAPPER.createArrayNode();
        for (ApiOperation op : ctx.runtime().registry().available()) {
            if (prefix != null && !op.name().startsWith(prefix) || name != null && !op.name().equals(name)) continue;
            ObjectNode item = out.addObject().put("name", op.name()).put("title", op.title())
                    .put("scope", op.scope().id()).put("callable", ctx.caller().can(op.scope()));
            if (op.module() != null) item.put("module", op.module());
            item.put("experimental", op.experimental());
            item.put("requiresRevision", op.requiresRevision());
            if (details) {
                item.put("description", op.description()).put("requiresCurrentScene", op.sceneGuard());
                item.put("undoPolicy", op.independentState() ? "addonState; no scene undo"
                        : !op.mutating() ? "readOnly" : op.ownUndo() ? "operationSpecific" : "sceneBatch; see description for exceptions");
                if (op.independentState()) item.put("revisionDomain", "addon").put("sceneUndo", false);
                item.set("inputSchema", op.inputSchema().deepCopy());
            }
        }
        if (name != null && out.isEmpty()) throw ApiException.notFound("Нет доступной операции " + name);
        return out;
    }

    private static ArrayNode catalog(AppModel model) {
        ArrayNode out = ApiJson.MAPPER.createArrayNode();
        for (Category c : CATEGORIES) {
            ObjectNode item = out.addObject().put("id", c.id()).put("title", c.title())
                    .put("count", c.entries().apply(model).size()).put("readOperation", "library.entries");
            if (c.id().equals("equipmentSeries")) item.put("editing", "admin_catalog_only");
            else if (c.id().equals("interfaces")) item.putArray("writeOperations").add("library.interfaces.setDefaultRole").add("library.interfaces.delete");
            else {
                item.put("previewOperation", "library." + c.id() + ".preview");
                var writes = item.putArray("writeOperations");
                for (String action : List.of("create", "update", "duplicate", "delete")) writes.add("library." + c.id() + "." + action);
            }
        }
        return out;
    }

    private static ObjectNode entries(AppModel model, JsonNode p) {
        String id = ApiJson.requireText(p, "category");
        Category category = CATEGORIES.stream().filter(c -> c.id().equals(id)).findFirst()
                .orElseThrow(() -> ApiException.notFound("Нет категории " + id + "; см. library.catalog"));
        int offset = p.path("offset").asInt(0), limit = p.path("limit").asInt(50);
        if (offset < 0 || limit < 1 || limit > 200) throw ApiException.badRequest("offset ≥ 0; limit 1–200");
        String query = p.path("query").asText("").toLowerCase(Locale.ROOT), entryId = ApiJson.optText(p, "id");
        ObjectNode out = ApiJson.MAPPER.createObjectNode().put("category", id).put("libraryFormatVersion", AppInfo.VERSION)
                .put("offset", offset).put("limit", limit);
        ArrayNode records = out.putArray("records");
        int total = 0;
        for (Object record : category.entries().apply(model)) {
            JsonNode node = ApiJson.MAPPER.valueToTree(record);
            if (entryId != null && !node.path("id").asText().equals(entryId)) continue;
            if (!query.isEmpty() && !node.toString().toLowerCase(Locale.ROOT).contains(query)) continue;
            if (total >= offset && records.size() < limit) records.add(node);
            total++;
        }
        out.put("total", total);
        long next = (long) offset + records.size();
        if (next < total) out.put("nextOffset", next); else out.putNull("nextOffset");
        return out;
    }

    private static String guide(String topic) {
        String resource = switch (topic) {
            case "start", "preferences" -> "/api/agent-" + topic + ".md";
            case "reference" -> "/api/reference/AGENT_API.md";
            case "connection" -> "/api/reference/USAGE.md";
            default -> throw ApiException.notFound("Нет раздела инструкции " + topic);
        };
        try (InputStream in = AgentOps.class.getResourceAsStream(resource)) {
            if (in == null) throw new IllegalStateException("Missing packaged agent guide: " + topic);
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        } catch (IOException e) { throw new IllegalStateException("Cannot load agent guide", e); }
    }
}
