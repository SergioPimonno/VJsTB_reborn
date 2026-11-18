package com.vjstb.ledscheme.api.ops;

import com.vjstb.ledscheme.api.*;

/** Shared engineering preferences survive agent/token changes and do not enter scene undo history. */
public final class PreferenceOps {
    private PreferenceOps() { }
    public static void register(ApiRegistry r) {
        r.register(ApiOperation.op("agent.preferences.get", ApiScope.READ).title("Правила инженера")
                .description("Постоянные правила профиля, общий для всех агентов этого экземпляра приложения. "
                        + "По умолчанию profileId=default; для другого инженера используйте его стабильный профиль. "
                        + "Загрузите при подключении; правила project/scene/task применяйте только к соответствующей цели. "
                        + "Ответ: profileId, memoryRevision, rules[{id,text,scope,targetId?,status,source,updatedAt,ruleVersion}]. "
                        + "Возвращённый JSON также подходит для переноса/сохранения профиля. Проект и выбор не меняются.")
                .params(ApiJson.object().string("profileId", "Стабильный id инженера; не токен; default по умолчанию", false).build())
                .handler((ctx, p) -> EngineerPreferences.read(ctx.model(), EngineerPreferences.profile(p))));
        r.register(ApiOperation.op("agent.preferences.set", ApiScope.WRITE).title("Сохранить правило инженера")
                .description("Создаёт или заменяет одно правило по устойчивому ruleId, сохраняет атомарно в локальном "
                        + "профиле инженера. Передайте memoryRevision из get; конфликт → 409 preferences_conflict без записи. "
                        + "explicit — явная установка инженера, proposed — предположение, которое нельзя считать обязательным. "
                        + "Для project/scene/task обязателен targetId. Исправление того же правила увеличивает ruleVersion. "
                        + "Не сохраняйте токены/пароли или разговор целиком. В сценовый Ctrl+Z не входит; ответ как get.")
                .params(ApiJson.object().string("profileId", "Профиль; default по умолчанию", false)
                        .string("ruleId", "Устойчивый ключ правила, 1–80 латинских букв/цифр/._-", true)
                        .integer("memoryRevision", "Ревизия профилей из get", true)
                        .string("text", "Инструкция, до 4000 символов", true)
                        .enumString("scope", "Область действия", true, "engineer", "project", "scene", "task")
                        .string("targetId", "id проекта/сцены/задачи для соответствующей области", false)
                        .enumString("status", "Подтверждение инженером или предположение", true, "explicit", "proposed")
                        .string("source", "Краткое основание/явное указание инженера, до 1000 символов", true).build())
                .ownUndo().handler((ctx, p) -> EngineerPreferences.set(ctx.model(), p)));
        r.register(ApiOperation.op("agent.preferences.delete", ApiScope.WRITE).title("Забыть правило инженера")
                .description("Удаляет правило из профиля по просьбе инженера, без скрытой истории содержимого. "
                        + "Требует актуальную memoryRevision; ответ как get. Не отменяется сценовым Ctrl+Z.")
                .params(ApiJson.object().string("profileId", "Профиль; default по умолчанию", false)
                        .string("ruleId", "Ключ удаляемого правила", true)
                        .integer("memoryRevision", "Ревизия из get", true).build())
                .ownUndo().handler((ctx, p) -> EngineerPreferences.delete(ctx.model(), p)));
    }
}
