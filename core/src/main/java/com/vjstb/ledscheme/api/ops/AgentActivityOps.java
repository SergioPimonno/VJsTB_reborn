package com.vjstb.ledscheme.api.ops;

import com.vjstb.ledscheme.api.*;
import com.vjstb.ledscheme.service.Modules;

/** Explicit presence supplements real API call events while the agent plans outside the app. */
public final class AgentActivityOps {
    private AgentActivityOps() { }
    public static void register(ApiRegistry r) {
        r.register(ApiOperation.op("agent.presence", ApiScope.READ).title("Сообщить этап агента")
                .module(Modules.AGENT_VISUALIZER)
                .description("Короткая публичная подпись для собственного курсора. THINKING — обдумывание, WORKING — работа вне API, "
                        + "WAITING — ожидание инженера, DONE/ERROR — итог. Это сообщение агента, не наблюдаемое состояние модели. "
                        + "Не передавайте внутренние рассуждения, секреты и токены. summary 1–240 символов, percent 0–100 только "
                        + "при известном объёме; ttlSeconds 10–300, по умолчанию 90. Обновляйте перед этапом и раз в 30–60 с, если возможно. "
                        + "Просроченное сообщение перестаёт анимироваться. Цель необязательна, иначе курсор в зоне статусов. "
                        + "Один курсор на токен; отдельным агентам нужны отдельные подключения с разными токенами. "
                        + "Только временная память, без файлов, смены выбора, ревизии и отмены; разрешено с read.")
                .params(ApiJson.object().enumString("state", "Этап", true, "THINKING", "WORKING", "WAITING", "DONE", "ERROR")
                        .string("summary", "Краткий публичный статус без секретов", true).integer("percent", "Известный прогресс 0–100", false)
                        .integer("ttlSeconds", "Срок актуальности 10–300 секунд", false)
                        .string("sceneId", "Сцена цели", false).string("screenId", "Экран цели", false)
                        .string("sheetId", "Лист схемы цели (со sceneId)", false).string("nodeId", "Блок цели (со sceneId/sheetId)", false).build())
                .handler((c, p) -> {
                    if (p.has("sceneId")) ProjectOps.scene(c.model(), ApiJson.requireText(p, "sceneId"));
                    if (p.has("screenId")) {
                        var located = ProjectOps.screen(c.model(), ApiJson.requireText(p, "screenId"));
                        if (p.has("sceneId") && !located.scene().getId().equals(p.path("sceneId").asText())) throw ApiException.badRequest("Экран другой сцены");
                    }
                    if (p.has("sheetId")) SchemaEditOps.sheet(c.model(), p);
                    if (p.has("nodeId")) SchemaEditOps.node(c.model(), p, "nodeId");
                    if (p.has("percent") && (!p.path("percent").canConvertToInt() || p.path("percent").asInt() < 0 || p.path("percent").asInt() > 100))
                        throw ApiException.badRequest("percent: 0–100");
                    if (p.has("ttlSeconds") && (!p.path("ttlSeconds").canConvertToInt() || p.path("ttlSeconds").asInt() < 10 || p.path("ttlSeconds").asInt() > 300))
                        throw ApiException.badRequest("ttlSeconds: 10–300");
                    c.runtime().activity().report(c.caller(), p.path("state").asText(), ApiJson.requireText(p, "summary"),
                            p.has("percent") ? p.path("percent").asInt() : null, ApiRuntime.activityTarget(p), p.path("ttlSeconds").asInt(90));
                    return c.runtime().activity().snapshot(c.caller());
                }));
        r.register(ApiOperation.op("agent.presence.get", ApiScope.READ).title("Прочитать свой статус агента")
                .module(Modules.AGENT_VISUALIZER).description("Текущие/последние реальные вызовы и собственный сообщённый этап. "
                        + "Не создаёт активности и не продлевает срок сообщения. Чужие подключения не показывает.")
                .handler((c, p) -> c.runtime().activity().snapshot(c.caller())));
    }
}
