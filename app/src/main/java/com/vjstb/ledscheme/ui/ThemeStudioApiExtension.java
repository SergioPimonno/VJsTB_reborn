package com.vjstb.ledscheme.ui;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.vjstb.ledscheme.api.*;
import com.vjstb.ledscheme.api.ops.ThemeOps;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.util.Base64;
import java.util.List;
import javax.imageio.ImageIO;

/**
 * External API of the theme designer: the catalog of everything a theme may reference, a draft that is edited point
 * by point, the designer's own "theme check", a preview window and a picture. See {@link ThemeStudioApi}. Registered
 * through ServiceLoader next to the render extensions; the read/write base operations stay in {@link ThemeOps}.
 */
public final class ThemeStudioApiExtension implements ApiExtension {
    private static final String DRAFT_NOTE = "Черновик хранится в памяти работающего приложения, не меняет установленную тему "
            + "и пропадает при выходе. Каждый ответ содержит review (замечания «Проверки темы»).";

    /** The application hands over its main window so the catalog, review and snapshots see the real interface. */
    public static void attach(MainFrame main, com.vjstb.ledscheme.settings.SettingsManager profile) {
        ThemeStudioApi.attach(main, profile);
    }

    @Override public void register(ApiRegistry r) {
        ThemeOps.reviewer(ThemeStudioApi::review);

        r.register(ApiOperation.op("theme.catalog", ApiScope.READ).title("Справочник конструктора тем")
                .description("Всё, на что тема может ссылаться, из тех же каталогов, что у конструктора. Разделы (sections, "
                        + "по умолчанию все): limits — пределы; modules — включённые модули; stages — id этапов "
                        + "(setup, power, signal, masks, scene3d, output + libraries) и команда перехода stage:<id>; "
                        + "format — допустимые значения shell, navigation.position, density, corners, backdrop, "
                        + "buttonStyles, workflow, panelOptions, действия палитр, ключи cabinetMenu; inspectors — режимы "
                        + "слоёв инспектора; commands — id команд для windows[].buttons[].action и cabinetMenu "
                        + "(stage:*, menu:*, app:*, element:*, key:*, popup:*) с группой, подписью и enabled; elements — "
                        + "видимые сейчас элементы окна: id (ключ elements{}), подпись, положение в долях 0..10000; "
                        + "parameters — значения для instruments[] (binding, подписи ru/en, scope, unit, диапазон, "
                        + "writable, допустимые kinds). Разделы commands и elements требуют открытого главного окна "
                        + "(windowOpen); идентификаторы привязаны к shell окна. Ответ зависит от языка интерфейса.")
                .params(ApiJson.object().array("sections", "Какие разделы вернуть: "
                        + String.join(", ", ThemeStudioApi.SECTIONS), false, ApiJson.MAPPER.createObjectNode().put("type", "string")).build())
                .handler((ctx, p) -> {
                    var wanted = new java.util.ArrayList<String>();
                    p.path("sections").forEach(n -> wanted.add(n.asText()));
                    return ThemeStudioApi.catalog(wanted);
                }));

        var source = ApiJson.object()
                .string("id", "builtin-classic | builtin-guide | builtin-workspaces | id из theme.list | «new» — пустая тема с "
                        + "этапом Сетап. Без id и без theme/json — выбранная для запуска тема", false)
                .string("json", "Тема JSON-строкой. Вместо id", false)
                .object("theme", "Тема объектом (формат theme.get). Вместо id", false, themeSchema()).build();
        r.register(ApiOperation.op("theme.draft.start", ApiScope.WRITE).title("Начать черновик темы")
                .description("Начинает правку: берёт встроенную/сохранённую тему, пустую («new») или переданный документ. "
                        + "Предыдущий черновик и история отмены сбрасываются. Ответ: name, revision, modified, theme, review. "
                        + DRAFT_NOTE)
                .params(source).ownUndo().handler((ctx, p) -> {
                    String text = p.has("json") || p.has("theme") ? ThemeOps.themeText(p) : null;
                    if (text != null && p.has("id")) throw ApiException.badRequest("Укажите id или json/theme, не оба");
                    return ThemeStudioApi.startDraft(ApiJson.optText(p, "id"), text);
                }));

        r.register(ApiOperation.op("theme.draft.get", ApiScope.READ).title("Текущий черновик темы")
                .description("Возвращает active, name, revision, modified, undoDepth, source, previewWindowOpen, theme "
                        + "(полный JSON) и review. active=false, если черновик не начат.")
                .params(ApiJson.noParams()).handler((ctx, p) -> ThemeStudioApi.get()));

        ObjectNode opSchema = ApiJson.object()
                .enumString("op", "set — записать value по path (создаёт недостающие объекты; «-» в конце добавляет в массив, "
                        + "индекс заменяет элемент); remove — удалить ключ или элемент; merge — слить объект value "
                        + "(RFC 7386: null удаляет ключ)", true, "set", "remove", "merge")
                .string("path", "JSON Pointer в документе темы: /navigation, /windows/0/buttons/-, /elements/<id>/hidden. "
                        + "Пустая строка — только для merge", true).build();
        opSchema.with("properties").putObject("value").put("description",
                "Любое JSON-значение для set и merge: объект, массив, строка, число, true/false");
        r.register(ApiOperation.op("theme.draft.patch", ApiScope.WRITE).title("Точечные правки черновика")
                .description("Применяет список правок атомарно: если хоть одна не удалась или тема после них не проходит "
                        + "проверку формата — 400, черновик не меняется. Примеры: перенести панель этапов влево — "
                        + "{op:set,path:/navigation,value:{position:left,order:[setup,power,signal,masks,scene3d,output]}}; "
                        + "новая палитра — {op:set,path:/windows/-,value:{id:tools,title:{ru:Инструменты,en:Tools},"
                        + "floating:{x:20,y:80},buttons:[]}}; кнопка в неё — {op:set,path:/windows/0/buttons/-,value:{action:"
                        + "app:…,label:{ru:…,en:…}}} (action из theme.catalog); прибор — {op:set,path:/instruments/-,value:{id:"
                        + "w1,stage:signal,kind:indicator,binding:patched}}; цвет — {op:set,path:/colors/accent,value:#3DDC97}; "
                        + "скрыть элемент — {op:set,path:/elements/<id>,value:{x:0,y:0,w:10000,h:10000,hidden:true}}. "
                        + "Ответ: revision, modified, undoDepth, review. " + DRAFT_NOTE)
                .params(ApiJson.object().array("ops", "Правки по порядку, 1..200", true, opSchema).build()).ownUndo()
                .handler((ctx, p) -> {
                    if (p.path("ops").isEmpty() || p.path("ops").size() > 200) throw ApiException.badRequest("ops: 1..200 правок");
                    return ThemeStudioApi.patch(p.path("ops"));
                }));

        r.register(ApiOperation.op("theme.draft.undo", ApiScope.WRITE).title("Отменить правку черновика")
                .description("Возвращает черновик на steps правок назад (по умолчанию 1, до 50 в истории). 409, если история пуста.")
                .params(ApiJson.object().integer("steps", "Сколько правок отменить, 1..50", false).build()).ownUndo()
                .handler((ctx, p) -> {
                    int steps = p.path("steps").asInt(1);
                    if (steps < 1 || steps > 50) throw ApiException.badRequest("steps: 1..50");
                    return ThemeStudioApi.undo(steps);
                }));

        r.register(ApiOperation.op("theme.draft.reset", ApiScope.WRITE).title("Сбросить черновик к исходному")
                .description("Возвращает черновик к состоянию на момент theme.draft.start (или последнего сохранения). "
                        + "Сброс сам можно отменить через theme.draft.undo.")
                .params(ApiJson.noParams()).ownUndo().handler((ctx, p) -> ThemeStudioApi.resetDraft()));

        r.register(ApiOperation.op("theme.draft.apply", ApiScope.WRITE).title("Показать черновик в окне")
                .description("Применяет черновик без перезапуска: открывает отдельное окно предпросмотра приложения с этой "
                        + "темой (оболочка, навигация, палитры, элементы, приборы), заменяя предыдущее окно предпросмотра. "
                        + "Основное окно сохраняет установленную тему: тема читается при запуске. stage — этап, который "
                        + "откроется (setup, power, signal, masks, scene3d, output). close=true закрывает окно предпросмотра. "
                        + "Нужно открытое главное окно (иначе 409). Снимок вместо окна — theme.preview.")
                .params(ApiJson.object().string("stage", "Этап в окне предпросмотра; по умолчанию текущий", false)
                        .bool("close", "Только закрыть окно предпросмотра", false).build()).ownUndo()
                .handler((ctx, p) -> ThemeStudioApi.apply(ApiJson.optText(p, "stage"), p.path("close").asBoolean(false))));

        r.register(ApiOperation.op("theme.draft.save", ApiScope.WRITE).title("Сохранить черновик в библиотеку тем")
                .description("Сохраняет черновик в библиотеку. overwrite=true перезаписывает сохранённую тему, из которой "
                        + "он начат (встроенные не перезаписываются — создаётся новая запись). select=true выбирает её для "
                        + "следующего запуска (restartRequired=true). Ответ: id, name, selected.")
                .params(ApiJson.object().bool("overwrite", "Перезаписать исходную сохранённую тему, по умолчанию false", false)
                        .bool("select", "Выбрать для следующего запуска, по умолчанию false", false).build()).ownUndo()
                .handler((ctx, p) -> ThemeStudioApi.save(p.path("overwrite").asBoolean(false), p.path("select").asBoolean(false))));

        r.register(ApiOperation.op("theme.preview", ApiScope.READ).title("Снимок окна с темой")
                .description("PNG главного окна приложения (около 1192×760), отрисованного с темой в отдельном процессе, "
                        + "включая плавающие палитры: для сравнения с эталоном. Тема — из черновика (по умолчанию), либо "
                        + "id (встроенная или из библиотеки), либо json/theme. stage — этап для снимка. Нужно открытое "
                        + "главное окно (409 window_unavailable без него), один снимок за раз (409 busy), до 35 секунд. "
                        + "HTTP возвращает ApiImage с base64-PNG, MCP — изображение.")
                .params(ApiJson.object().string("id", "Тема из библиотеки или встроенная вместо черновика", false)
                        .string("json", "Тема JSON-строкой вместо черновика", false)
                        .object("theme", "Тема объектом вместо черновика", false, themeSchema())
                        .string("stage", "setup | power | signal | masks | scene3d | output; по умолчанию текущий этап", false).build())
                .handler((ctx, p) -> {
                    int sources = (p.has("id") ? 1 : 0) + (p.has("json") ? 1 : 0) + (p.has("theme") ? 1 : 0);
                    if (sources > 1) throw ApiException.badRequest("Укажите не более одного из id, json, theme");
                    String text = p.has("json") || p.has("theme") ? ThemeOps.themeText(p) : null;
                    var task = ThemeStudioApi.preview(ApiJson.optText(p, "id"), text, ApiJson.optText(p, "stage"));
                    return (ApiWork) () -> encode(task.call());
                }));
    }

    private static ObjectNode themeSchema() {
        // Same top-level shape as the base operations; the format parser enforces the rest.
        ObjectNode schema = ApiJson.MAPPER.createObjectNode().put("type", "object");
        schema.putObject("properties");
        return schema;
    }

    private static ApiImage encode(BufferedImage image) throws java.io.IOException {
        if (image == null) throw new ApiException(500, "preview_failed", "Снимок не получен");
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        ImageIO.write(image, "png", bytes);
        return new ApiImage("image/png", image.getWidth(), image.getHeight(), image.getWidth(), image.getHeight(),
                Base64.getEncoder().encodeToString(bytes.toByteArray()));
    }
}
