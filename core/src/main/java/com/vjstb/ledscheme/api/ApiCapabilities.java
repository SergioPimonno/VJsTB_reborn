package com.vjstb.ledscheme.api;

import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.vjstb.ledscheme.AppInfo;
import com.vjstb.ledscheme.service.Modules;

/**
 * Ответ {@code GET /api/v1/capabilities}: что за приложение, какие модули включены и какие операции можно вызвать
 * (имя, подпись, описание, право, модуль, экспериментальность, JSON Schema параметров). Это первая точка, которую
 * читает ИИ-агент или интеграция: из неё же строятся инструменты MCP (фаза 4).
 */
public final class ApiCapabilities {

    private ApiCapabilities() {
    }

    public static ObjectNode build(ApiRegistry registry, boolean headless) {
        ObjectNode root = ApiJson.MAPPER.createObjectNode();
        ObjectNode app = root.putObject("app");
        app.put("name", com.vjstb.ledscheme.ProductIdentity.name());
        app.put("version", AppInfo.VERSION);
        app.put("headless", headless);
        root.put("apiVersion", HttpApiServer.API_VERSION);
        if (registry.available().stream().anyMatch(op -> op.name().equals("agent.bootstrap"))) {
            root.putObject("agent").put("bootstrapOperation", "agent.bootstrap")
                    .put("operationsReference", "agent.operations").put("libraryCatalog", "library.catalog")
                    .put("preferencesOperation", "agent.preferences.get")
                    .put("instructions", "При каждом подключении сначала вызовите agent.bootstrap и загрузите правила "
                            + "инженера через agent.preferences.get. Полные инструкции и справочник — agent.guide. "
                            + "После явных исправлений инженера обновляйте его профиль по инструкции preferences.");
        }
        ArrayNode modules = root.putArray("modules");
        for (Modules.Info i : Modules.optional()) {
            ObjectNode m = modules.addObject();
            m.put("id", i.id());
            m.put("title", i.title());
            m.put("enabled", Modules.isEnabled(i.id()));
        }
        ArrayNode ops = root.putArray("operations");
        java.util.Set<String> listedModules = new java.util.HashSet<>();
        for (com.fasterxml.jackson.databind.JsonNode module : modules) listedModules.add(module.path("id").asText());
        for (ApiOperation op : registry.available()) {
            ObjectNode o = ops.addObject();
            o.put("name", op.name());
            o.put("title", op.title());
            o.put("description", op.description());
            o.put("scope", op.scope().id());
            o.put("requiresRevision", op.requiresRevision());
            if (op.module() != null) {
                o.put("module", op.module());
            }
            if (op.independentState()) {
                o.put("revisionDomain", "addon");
                o.put("sceneUndo", false);
                if (op.module() != null && listedModules.add(op.module())) {
                    modules.addObject().put("id", op.module()).put("title", op.module())
                            .put("enabled", true).put("externalAddon", true);
                }
            }
            if (op.experimental()) {
                o.put("experimental", true);
            }
            o.set("inputSchema", op.inputSchema());
        }
        return root;
    }
}
