package com.vjstb.ledscheme.api.ops;

import com.vjstb.ledscheme.api.ApiException;
import com.vjstb.ledscheme.api.ApiJson;
import com.vjstb.ledscheme.api.ApiOperation;
import com.vjstb.ledscheme.api.ApiRegistry;
import com.vjstb.ledscheme.api.ApiScope;
import com.vjstb.ledscheme.theme.ThemeStore;
import com.vjstb.ledscheme.theme.ThemeLibrary;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.vjstb.ledscheme.theme.VisualTheme;
import java.io.IOException;
import java.util.Map;

/** Theme changes affect the next launch of the application and have no entry in scene undo. */
public final class ThemeOps {
    private ThemeOps() { }

    public static void register(ApiRegistry registry) {
        registry.register(ApiOperation.op("theme.list", ApiScope.READ)
                .title("Список сохранённых тем")
                .description("Возвращает entries (id, name) и selectedId. null означает стандартное оформление.")
                .params(ApiJson.noParams())
                .handler((ctx, params) -> {
                    var snapshot = ThemeLibrary.snapshot();
                    ObjectNode result = ApiJson.MAPPER.createObjectNode().put("selectedId", snapshot.selectedId());
                    result.set("builtins", ApiJson.MAPPER.valueToTree(com.vjstb.ledscheme.theme.BuiltInThemes.IDS.stream().map(id -> new ThemeLibrary.Entry(id,com.vjstb.ledscheme.theme.BuiltInThemes.load(id).name())).toList()));
                    result.set("entries", ApiJson.MAPPER.valueToTree(snapshot.entries()));
                    return result;
                }));
        var select = ApiJson.object().string("id", "ID темы из theme.list или null для стандартного оформления", true)
                .build();
        ((ObjectNode) select.path("properties").get("id")).putArray("type").add("string").add("null");
        registry.register(ApiOperation.op("theme.select", ApiScope.WRITE)
                .title("Выбрать тему для следующего запуска")
                .description("Выбирает сохранённую тему по id. Передайте null для стандартного оформления.")
                .params(select).ownUndo()
                .handler((ctx, params) -> {
                    String id = ApiJson.optText(params, "id");
                    try {
                        ThemeLibrary.select(id);
                    } catch (ThemeLibrary.UnknownEntryException ex) {
                        throw ApiException.badRequest("Неизвестный ID темы");
                    }
                    return ApiJson.MAPPER.createObjectNode().put("selectedId", id).put("restartRequired", true);
                }));
        var input = ApiJson.object().string("json", "Полный текст темы в формате JSON", true).build();
        registry.register(ApiOperation.op("theme.validate", ApiScope.READ)
                .title("Проверить тему оформления")
                .description("Проверяет JSON темы без сохранения. Возвращает name и version. "
                        + "При ошибке формата возвращает 400.")
                .params(input)
                .handler((ctx, params) -> {
                    VisualTheme theme = parse(ApiJson.requireText(params, "json"));
                    return Map.of("name", theme.name(), "version", theme.version());
                }));
        registry.register(ApiOperation.op("theme.import", ApiScope.WRITE)
                .title("Импортировать тему оформления")
                .description("Сохраняет тему для следующего запуска приложения. Возвращает name, version "
                        + "и restartRequired=true. Отмена сцены на тему не действует.")
                .params(input).ownUndo()
                .handler((ctx, params) -> {
                    String json = ApiJson.requireText(params, "json");
                    // The store reports both format and persistence failures as IOException.
                    // Validate first so only invalid input becomes a client error.
                    parse(json);
                    VisualTheme theme = ThemeStore.install(json);
                    return Map.of("name", theme.name(), "version", theme.version(), "restartRequired", true);
                }));
        registry.register(ApiOperation.op("theme.reset", ApiScope.WRITE)
                .title("Сбросить тему оформления")
                .description("Выбирает стандартное оформление, сохраняя темы библиотеки. Оно вступает в силу при следующем "
                        + "запуске приложения. Возвращает restartRequired=true. Отмена сцены на тему не действует.")
                .ownUndo()
                .handler((ctx, params) -> {
                    ThemeStore.reset();
                    return Map.of("restartRequired", true);
                }));
    }

    private static VisualTheme parse(String json) {
        try {
            return ThemeStore.parse(json);
        } catch (IOException e) {
            throw ApiException.badRequest("Некорректная тема: " + e.getMessage());
        }
    }
}
