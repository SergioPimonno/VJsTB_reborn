package com.vjstb.ledscheme.api.ops;

import com.vjstb.ledscheme.theme.ThemeCodec;

import com.vjstb.ledscheme.api.ApiException;
import com.vjstb.ledscheme.api.ApiJson;
import com.vjstb.ledscheme.api.ApiOperation;
import com.vjstb.ledscheme.api.ApiRegistry;
import com.vjstb.ledscheme.api.ApiScope;
import com.vjstb.ledscheme.theme.ThemeLibrary;
import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.vjstb.ledscheme.theme.VisualTheme;
import java.io.IOException;
import java.util.Map;

/** Theme import and selection affect the next launch and have no entry in scene undo; drafts live in the app module. */
public final class ThemeOps {
    private ThemeOps() { }

    /** Theme JSON as the editor stores it: absent optional fields are omitted. */
    private static final ObjectMapper THEME_JSON = new ObjectMapper().setSerializationInclusion(JsonInclude.Include.NON_NULL);

    /**
     * Review of a theme against the running application ("Проверка темы" of the designer). The desktop client installs
     * it; without one {@code theme.validate} answers with the format check only.
     */
    @FunctionalInterface
    public interface Reviewer { JsonNode review(ObjectNode theme); }
    private static volatile Reviewer reviewer;

    public static void reviewer(Reviewer value) { reviewer = value; }

    /** Theme JSON in the same shape the designer saves; used by {@code theme.get} and the draft operations. */
    public static ObjectNode toJson(VisualTheme theme) { return THEME_JSON.valueToTree(theme); }

    /**
     * The theme given by {@code json} (text) or {@code theme} (object), exactly one of them. The object form saves
     * agents from escaping a document inside a string.
     */
    public static String themeText(JsonNode params) {
        boolean text = params.has("json"), tree = params.has("theme");
        if (text == tree) throw ApiException.badRequest("Укажите ровно один из параметров: json (строка) или theme (объект)");
        if (text) return ApiJson.requireText(params, "json");
        JsonNode node = params.get("theme");
        if (node == null || !node.isObject()) throw ApiException.badRequest("theme: ожидается объект");
        return node.toString();
    }

    /** One line of the format; the full contract is docs/themes/AGENT_GUIDE.md and theme.catalog lists the allowed IDs. */
    static final String FORMAT_HINT = "{version:1, name, colors:{background,surface,text,accent: '#RRGGBB'}, windows:[{id, "
            + "title:{ru,en}, columns?:1..4, floating?:{x,y}, buttons:[{action, label:{ru,en}, style?}]}] — обязательные; "
            + "необязательные: shell(classic|guide|workspaces), stages[], navigation{position:top|bottom|left|right, order:"
            + "[шесть этапов]}, density, corners, backdrop, workflow, panelOptions, workspace, elements{id:{x,y,w,h,hidden,"
            + "anchor?}}, controls, cabinetMenu[], inspectors[{id,mode}], instruments[{id,stage,kind,binding}]}. "
            + "Допустимые идентификаторы кнопок, этапов и параметров приборов — в theme.catalog";

    /** Document schema for the {@code theme} parameter: top level only, deeper rules are checked by the format parser. */
    static final ObjectNode THEME_SCHEMA = themeSchema();

    private static ObjectNode themeSchema() {
        ObjectNode schema = ApiJson.MAPPER.createObjectNode().put("type", "object");
        ObjectNode props = schema.putObject("properties");
        props.putObject("version").put("type", "integer").put("description", "Всегда 1");
        props.putObject("name").put("type", "string").put("description", "Имя, 1..80 знаков без разметки");
        props.putObject("colors").put("type", "object").put("description", "background, surface, text, accent — «#RRGGBB»");
        props.putObject("windows").put("type", "array").put("description", "0..8 плавающих палитр кнопок");
        for (String optional : new String[]{"shell", "density", "corners", "backdrop", "workflow"})
            props.putObject(optional).put("type", "string");
        for (String optional : new String[]{"navigation", "controls", "panelOptions", "workspace", "elements"})
            props.putObject(optional).put("type", "object");
        for (String optional : new String[]{"stages", "cabinetMenu", "inspectors", "instruments"})
            props.putObject(optional).put("type", "array");
        schema.putArray("required").add("version").add("name").add("colors").add("windows");
        return schema;
    }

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
        var input = ApiJson.object()
                .string("json", "Полный текст темы (JSON-строка). Вместо него можно передать theme", false)
                .object("theme", "Тема объектом, в том же формате, что возвращает theme.get. Вместо json",
                        false, THEME_SCHEMA).build();
        registry.register(ApiOperation.op("theme.get", ApiScope.READ)
                .title("Получить тему оформления")
                .description("Возвращает JSON темы: встроенной (builtin-classic, builtin-guide, builtin-workspaces), "
                        + "сохранённой в библиотеке (id из theme.list) или, без id, выбранной для запуска. Если выбрано "
                        + "стандартное оформление профиля, theme=null и standard=true. Ответ: id, builtin, name, theme "
                        + "(объект в формате " + FORMAT_HINT + "). Объект можно править и вернуть через theme.draft.start, "
                        + "theme.validate или theme.import. Встроенные темы содержат только оболочку (shell), палитру и "
                        + "этапы: окна, элементы и приборы автор добавляет сам.")
                .params(ApiJson.object().string("id", "ID встроенной или сохранённой темы. Без него — выбранная для запуска",
                        false).build())
                .handler((ctx, params) -> {
                    String id = ApiJson.optText(params, "id");
                    try {
                        if (id == null) id = ThemeLibrary.selectedId();
                        if (id == null) {
                            ObjectNode none = ApiJson.MAPPER.createObjectNode();
                            none.putNull("id");
                            none.put("standard", true).putNull("theme");
                            return none;
                        }
                        VisualTheme theme = ThemeLibrary.load(id);
                        ObjectNode result = ApiJson.MAPPER.createObjectNode();
                        result.put("id", id).put("builtin", com.vjstb.ledscheme.theme.BuiltInThemes.contains(id))
                                .put("name", theme.name());
                        result.set("theme", toJson(theme));
                        return result;
                    } catch (ThemeLibrary.UnknownEntryException ex) {
                        throw ApiException.notFound("Неизвестный ID темы");
                    } catch (IOException ex) {
                        throw new ApiException(500, "theme_store", ex.getMessage());
                    }
                }));
        registry.register(ApiOperation.op("theme.validate", ApiScope.READ)
                .title("Проверить тему оформления")
                .description("Проверяет тему без сохранения: формат (при ошибке 400 с причиной) и, как «Проверка темы» "
                        + "конструктора, ссылки на возможности приложения. Тему передайте строкой json или объектом theme. "
                        + "Ответ: name, version и review {notes[] — замечания: скрытые панели нужного этапа, недоступные "
                        + "переходы, отключённые модули; ok; workflow; windowOpen — было ли открыто главное окно для "
                        + "точной проверки скрытых панелей}. Формат: " + FORMAT_HINT)
                .params(input)
                .handler((ctx, params) -> {
                    String text = themeText(params);
                    VisualTheme theme = parse(text);
                    ObjectNode result = ApiJson.MAPPER.createObjectNode().put("name", theme.name()).put("version", theme.version());
                    Reviewer review = reviewer;
                    if (review != null) {
                        try {
                            result.set("review", review.review((ObjectNode) ApiJson.MAPPER.readTree(text)));
                        } catch (IOException ex) {
                            throw ApiException.badRequest("Некорректная тема: " + ex.getMessage());
                        }
                    }
                    return result;
                }));
        registry.register(ApiOperation.op("theme.import", ApiScope.WRITE)
                .title("Импортировать тему оформления")
                .description("Сохраняет тему в библиотеку и выбирает её для следующего запуска приложения. Тему передайте "
                        + "строкой json или объектом theme. Возвращает name, version и restartRequired=true. Без "
                        + "перезапуска посмотреть тему можно через theme.draft.apply и theme.preview. Отмена сцены "
                        + "на тему не действует. Формат: " + FORMAT_HINT)
                .params(input).ownUndo()
                .handler((ctx, params) -> {
                    String json = themeText(params);
                    // The store reports both format and persistence failures as IOException.
                    // Validate first so only invalid input becomes a client error.
                    parse(json);
                    VisualTheme theme = ThemeLibrary.install(json);
                    return Map.of("name", theme.name(), "version", theme.version(), "restartRequired", true);
                }));
        registry.register(ApiOperation.op("theme.reset", ApiScope.WRITE)
                .title("Сбросить тему оформления")
                .description("Выбирает стандартное оформление, сохраняя темы библиотеки. Оно вступает в силу при следующем "
                        + "запуске приложения. Возвращает restartRequired=true. Отмена сцены на тему не действует.")
                .ownUndo()
                .handler((ctx, params) -> {
                    ThemeLibrary.select(null);
                    return Map.of("restartRequired", true);
                }));
    }

    private static VisualTheme parse(String json) {
        try {
            return ThemeCodec.parse(json);
        } catch (IOException e) {
            throw ApiException.badRequest("Некорректная тема: " + e.getMessage());
        }
    }
}
