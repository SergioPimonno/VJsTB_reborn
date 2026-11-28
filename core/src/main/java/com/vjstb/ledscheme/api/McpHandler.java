package com.vjstb.ledscheme.api;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.vjstb.ledscheme.AppInfo;
import java.util.List;

/**
 * Model Context Protocol поверх реестра операций: JSON-RPC 2.0, методы {@code initialize}, {@code ping},
 * {@code tools/list}, {@code tools/call}. Один инструмент = одна операция ({@code scene.get} → {@code scene_get}), описание и
 * JSON Schema — те же, что в {@code /capabilities}, поэтому ИИ-клиенту не нужно угадывать API.
 *
 * <p>Зачем (2026-11-16): пользователь подключал ChatGPT, тот написал на Python свой мост, который не знал API и умел
 * только GET. MCP встроен в приложение: клиенты с HTTP-транспортом ходят в {@code POST /api/v1/mcp}, клиенты, умеющие
 * только запускать процесс, — через {@code AVE_ToolBox --mcp} ({@link McpStdio}). Обработчик не знает транспорта.
 */
public final class McpHandler {

    /** Версии протокола, которые понимаем; клиенту отвечаем его версией, если она в списке, иначе — первой. */
    static final List<String> PROTOCOL_VERSIONS = List.of("2025-06-18", "2025-03-26", "2024-11-05");

    static final String INSTRUCTIONS = "Сначала вызовите agent_bootstrap: стартовая инструкция, правила сохранения "
            + "предпочтений инженера, доступные функции и библиотеки. Полные параметры — agent_operations; "
            + "характеристики оборудования — library_catalog/library_entries. В каждой сессии загружайте и обновляйте "
            + "долговременные установки инженера через agent_preferences_get/set/delete по agent_guide(topic=preferences). "
            + "AVE_ToolBox — проектирование LED-экранов и видеосистем площадок. "
            + "Проект → сцены → экраны (сетки кабинетов), цепочки питания/сигнала, канвасы и маски, схемы, 3D, контент. "
            + "Начните с model_state и project_list/scene_list/scene_get. Правки сцены: сначала scene_select (сцена "
            + "переключится и у пользователя на экране, его стек отмены сбросится), затем правки с sceneId. Передавайте "
            + "baseRevision из последнего ответа — при конфликте с правками пользователя придёт ошибка revision_conflict, "
            + "тогда перечитайте состояние. Сценовые правки группируются в шаг отмены «API: …»; "
            + "исключения и ограничения указаны в описании операции. Правила инженера имеют отдельную memoryRevision "
            + "и не входят в сценовый Ctrl+Z. Операции устанавливаемой надстройки с revisionDomain=addon также "
            + "не входят в сценовый Ctrl+Z; используйте их draftRevision в params, baseRevision им не передавайте.";

    private final ApiRuntime runtime;

    public McpHandler(ApiRuntime runtime) {
        this.runtime = runtime;
    }

    /**
     * Обработать сообщение (объект или массив). Возвращает ответ или {@code null}, если отвечать не нужно (только
     * уведомления/ответы клиента).
     */
    public JsonNode handle(JsonNode message, ApiCaller caller) {
        if (message != null && message.isArray()) {
            ArrayNode out = ApiJson.MAPPER.createArrayNode();
            for (JsonNode m : message) {
                JsonNode r = handleOne(m, caller);
                if (r != null) {
                    out.add(r);
                }
            }
            return out.isEmpty() ? null : out;
        }
        return handleOne(message, caller);
    }

    private JsonNode handleOne(JsonNode m, ApiCaller caller) {
        if (m == null || !m.isObject()) {
            return error(null, -32600, "Ожидался JSON-RPC объект");
        }
        JsonNode id = m.get("id");
        String method = m.path("method").asText(null);
        if (method == null) {
            return null; // ответ клиента на наш запрос — мы запросов не шлём
        }
        boolean notification = id == null || id.isNull();
        if (notification) {
            return null; // notifications/initialized, notifications/cancelled…
        }
        try {
            return switch (method) {
                case "initialize" -> result(id, initialize(m.path("params")));
                case "ping" -> result(id, ApiJson.MAPPER.createObjectNode());
                case "tools/list" -> result(id, toolsList());
                case "tools/call" -> result(id, toolsCall(m.path("params"), caller));
                default -> error(id, -32601, "Метод не поддерживается: " + method);
            };
        } catch (McpError e) {
            return error(id, e.code, e.getMessage());
        }
    }

    private ObjectNode initialize(JsonNode params) {
        String asked = params.path("protocolVersion").asText("");
        ObjectNode r = ApiJson.MAPPER.createObjectNode();
        r.put("protocolVersion", PROTOCOL_VERSIONS.contains(asked) ? asked : PROTOCOL_VERSIONS.get(0));
        r.putObject("capabilities").putObject("tools").put("listChanged", false);
        ObjectNode info = r.putObject("serverInfo");
        info.put("name", "ave-toolbox");
        info.put("title", com.vjstb.ledscheme.ProductIdentity.name());
        info.put("version", AppInfo.VERSION);
        r.put("instructions", INSTRUCTIONS);
        return r;
    }

    static String toolName(String operation) {
        return operation.replace('.', '_');
    }

    private ObjectNode toolsList() {
        ObjectNode r = ApiJson.MAPPER.createObjectNode();
        ArrayNode tools = r.putArray("tools");
        for (ApiOperation op : runtime.registry().available()) {
            ObjectNode t = tools.addObject();
            t.put("name", toolName(op.name()));
            t.put("title", op.title());
            t.put("description", op.description() + " [право: " + op.scope().id()
                    + (op.experimental() ? "; экспериментально" : "") + "]");
            ObjectNode schema = op.inputSchema().deepCopy();
            if (op.mutating() && !op.independentState()) {
                ObjectNode props = schema.has("properties") ? (ObjectNode) schema.get("properties")
                        : schema.putObject("properties");
                ObjectNode br = props.putObject("baseRevision");
                br.put("type", "integer");
                br.put("description", "Ревизия из последнего ответа; если проект с тех пор изменился — ошибка "
                        + "revision_conflict вместо правки");
                if (op.requiresRevision()) {
                    ArrayNode required = schema.has("required") ? (ArrayNode) schema.get("required") : schema.putArray("required");
                    required.add("baseRevision");
                }
            }
            t.set("inputSchema", schema);
            ObjectNode ann = t.putObject("annotations");
            ann.put("readOnlyHint", !op.mutating() && op.scope() != ApiScope.EXPORT);
            ann.put("destructiveHint", false);
            ann.put("openWorldHint", false);
        }
        return r;
    }

    private ObjectNode toolsCall(JsonNode params, ApiCaller caller) {
        String name = params.path("name").asText(null);
        if (name == null) {
            throw new McpError(-32602, "Нет имени инструмента");
        }
        ApiOperation op = null;
        for (ApiOperation o : runtime.registry().available()) {
            if (toolName(o.name()).equals(name)) {
                op = o;
                break;
            }
        }
        if (op == null) {
            throw new McpError(-32602, "Нет инструмента " + name + " (список — tools/list)");
        }
        if (params.has("arguments") && !params.get("arguments").isObject()) {
            throw new McpError(-32602, "arguments — JSON-объект");
        }
        ObjectNode args = params.path("arguments").isObject() ? ((ObjectNode) params.get("arguments")).deepCopy()
                : ApiJson.MAPPER.createObjectNode();
        Long base = null;
        if (args.has("baseRevision")) {
            JsonNode b = args.remove("baseRevision");
            try { base = ApiJson.revision(b); }
            catch (ApiException e) { throw new McpError(-32602, e.getMessage()); }
        }
        ObjectNode r = ApiJson.MAPPER.createObjectNode();
        ObjectNode payload = ApiJson.MAPPER.createObjectNode();
        try {
            ApiRuntime.Result res = runtime.invoke(caller, op.name(), args, base);
            payload.set("result", ApiJson.MAPPER.valueToTree(res.result()));
            payload.put("revision", res.revision());
            r.put("isError", false);
        } catch (ApiException e) {
            ObjectNode err = payload.putObject("error");
            err.put("code", e.code());
            err.put("message", e.getMessage());
            if (!e.details().isEmpty()) err.set("details", ApiJson.MAPPER.valueToTree(e.details()));
            payload.put("revision", runtime.revision());
            r.put("isError", true);
        }
        ArrayNode content = r.putArray("content");
        JsonNode image = payload.path("result");
        ObjectNode textPayload = payload.deepCopy();
        if (!r.path("isError").asBoolean() && image.has("data") && "image/png".equals(image.path("mimeType").asText())) {
            content.addObject().put("type", "image").put("mimeType", "image/png").put("data", image.path("data").asText());
            ((ObjectNode) textPayload.get("result")).remove("data");
            payload = textPayload; // image lives once, in the native content block, not duplicated in JSON/text
        }
        content.addObject().put("type", "text").put("text", textPayload.toPrettyString());
        r.set("structuredContent", payload);
        return r;
    }

    private static ObjectNode result(JsonNode id, JsonNode result) {
        ObjectNode r = ApiJson.MAPPER.createObjectNode();
        r.put("jsonrpc", "2.0");
        r.set("id", id);
        r.set("result", result);
        return r;
    }

    static ObjectNode error(JsonNode id, int code, String message) {
        ObjectNode r = ApiJson.MAPPER.createObjectNode();
        r.put("jsonrpc", "2.0");
        r.set("id", id == null ? ApiJson.MAPPER.nullNode() : id);
        ObjectNode e = r.putObject("error");
        e.put("code", code);
        e.put("message", message);
        return r;
    }

    private static final class McpError extends RuntimeException {
        final int code;

        McpError(int code, String message) {
            super(message);
            this.code = code;
        }
    }
}
