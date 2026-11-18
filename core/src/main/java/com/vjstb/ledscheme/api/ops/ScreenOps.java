package com.vjstb.ledscheme.api.ops;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.vjstb.ledscheme.api.ApiException;
import com.vjstb.ledscheme.api.ApiJson;
import com.vjstb.ledscheme.api.ApiOperation;
import com.vjstb.ledscheme.api.ApiRegistry;
import com.vjstb.ledscheme.api.ApiScope;
import com.vjstb.ledscheme.model.CabinetInstance;
import com.vjstb.ledscheme.model.Scene;
import com.vjstb.ledscheme.model.Screen;
import com.vjstb.ledscheme.model.ScreenMountType;
import com.vjstb.ledscheme.service.AppModel;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Фаза 2: правка сцен и экранов. Правки сцены требуют выбранной сцены и параметр {@code sceneId} (предохранитель
 * рантайма, решение 2026-11-16); каждая — один шаг отмены «API: …»: создание и удаление экрана — структурный снимок,
 * правка конкретного экрана — снимок его содержимого, даже если он не выбран в окне.
 *
 * <p>Исключения, о которых сказано в описаниях операций (так устроено приложение, не API): новая сцена не отменяется
 * (отмена живёт внутри сцены); смена сетки или типа кабинета ({@code AppModel.updateScreenGrid}) очищает историю
 * отмены — id кабинетов меняются, старые снимки недействительны. При скрытии ячеек исходный выбор экрана сохраняется.
 */
public final class ScreenOps {

    private ScreenOps() {
    }

    public static void register(ApiRegistry r) {
        r.register(ApiOperation.op("scene.create", ApiScope.WRITE)
                .title("Новая сцена")
                .description("Добавляет сцену в projectId или открытый проект, если projectId не задан; выбор не меняет. НЕ отменяется Ctrl+Z (отмена в "
                        + "приложении работает внутри сцены). Возвращает {id, name, screenCount, current}.")
                .params(ApiJson.object().string("name", "имя сцены", true).string("projectId", "Целевой проект; по умолчанию текущий", false).build())
                .ownUndo()
                .handler((ctx, p) -> {
                    var target = p.has("projectId") ? ProjectOps.project(ctx.model(), ApiJson.requireText(p, "projectId")) : ctx.model().getCurrentProject();
                    if (target == null) throw new ApiException(409, "invalid_state", "Передайте projectId или выберите проект");
                    Scene s = ctx.model().addScene(target, ProjectLifecycleOps.name(ApiJson.requireText(p, "name")));
                    return new ProjectOps.SceneInfo(s.getId(), s.getName(), 0, false);
                }));

        r.register(ApiOperation.op("screen.create", ApiScope.WRITE)
                .title("Новый экран")
                .description("Создаёт экран в текущей сцене: сетка rows×cols кабинетов одного типа (id из "
                        + "library.cabinets). Позиция в мм (левый верхний угол на плане сцены); не задана — правее "
                        + "существующих экранов. Начальные параметры берутся из «Параметров по умолчанию» сцены. "
                        + "Возвращает сводку экрана как в scene.get.")
                .params(ApiJson.object()
                        .string("sceneId", "id текущей сцены (предохранитель)", true)
                        .string("name", "имя экрана", true)
                        .string("cabinetTypeId", "id типа кабинета; без него — defaults сцены, затем первый в библиотеке", false)
                        .integer("rows", "рядов кабинетов (≥1)", true)
                        .integer("cols", "кабинетов в ряду (≥1)", true)
                        .number("posXMm", "X левого края, мм", false)
                        .number("posYMm", "Y верхнего края, мм", false)
                        .enumString("mountType", "способ монтажа (defaults сцены, затем RIGGED — подвес)", false,
                                "RIGGED", "STRUCTURE", "LAYER", "FLOOR")
                        .build())
                .sceneGuard()
                .structural()
                .handler((ctx, p) -> {
                    AppModel m = ctx.model();
                    int rows = positive(p, "rows");
                    int cols = positive(p, "cols");
                    if ((long) rows * cols > 100_000) throw ApiException.badRequest("Не более 100000 ячеек на экран");
                    String type = p.has("cabinetTypeId") ? ApiJson.requireText(p, "cabinetTypeId")
                            : m.getCurrentScene().getScreenDefaults() != null && m.getCurrentScene().getScreenDefaults().getCabinetTypeId() != null
                            ? m.getCurrentScene().getScreenDefaults().getCabinetTypeId()
                            : m.getCabinetTypes().isEmpty() ? null : m.getCabinetTypes().get(0).getId();
                    if (type == null) throw new ApiException(409, "invalid_state", "Нет типа кабинета: задайте cabinetTypeId или пополните библиотеку");
                    if (m.getWorkspace().cabinetTypeById(type) == null) throw ApiException.notFound("Нет типа кабинета " + type);
                    double[] pos = p.has("posXMm") || p.has("posYMm")
                            ? new double[]{p.path("posXMm").asDouble(0), p.path("posYMm").asDouble(0)}
                            : m.suggestedNextPosition(type, cols);
                    ScreenMountType mount = p.has("mountType")
                            ? ScreenMountType.valueOf(p.get("mountType").asText().toUpperCase(Locale.ROOT))
                            : m.getCurrentScene().getScreenDefaults() != null ? m.getCurrentScene().getScreenDefaults().getMountType() : null;
                    Screen s = m.addScreen(ApiJson.requireText(p, "name"), type, rows, cols, pos[0], pos[1], mount);
                    return ProjectOps.summary(m, s);
                }));

        r.register(ApiOperation.op("screen.delete", ApiScope.WRITE)
                .title("Удалить экран")
                .description("Удаляет экран текущей сцены вместе с его цепочками. Отменяется Ctrl+Z.")
                .params(ApiJson.object()
                        .string("sceneId", "id текущей сцены (предохранитель)", true)
                        .string("screenId", "id экрана", true).build())
                .sceneGuard()
                .structural()
                .handler((ctx, p) -> {
                    Screen s = inCurrentScene(ctx.model(), p);
                    ctx.model().deleteScreen(s);
                    return null;
                }));

        r.register(ApiOperation.op("screen.move", ApiScope.WRITE)
                .title("Переместить экран")
                .description("Задаёт позицию экрана на плане сцены (мм, левый верхний угол). Отменяется Ctrl+Z.")
                .params(ApiJson.object()
                        .string("sceneId", "id текущей сцены (предохранитель)", true)
                        .string("screenId", "id экрана", true)
                        .number("posXMm", "X левого края, мм", true)
                        .number("posYMm", "Y верхнего края, мм", true).build())
                .sceneGuard()
                .undoScreens((ctx, p) -> List.of(inCurrentScene(ctx.model(), p)))
                .handler((ctx, p) -> {
                    Screen s = inCurrentScene(ctx.model(), p);
                    ctx.model().updateScreenPosition(s, p.path("posXMm").asDouble(), p.path("posYMm").asDouble());
                    return ProjectOps.summary(ctx.model(), s);
                }));

        r.register(ApiOperation.op("screen.update", ApiScope.WRITE)
                .title("Изменить экран")
                .description("Имя, тип кабинета и сетка экрана. Только имя — отменяется Ctrl+Z. Смена типа кабинета "
                        + "или сетки ОЧИЩАЕТ историю отмены пользователя (id кабинетов меняются; так же в окне), "
                        + "кабинеты за новым краем уходят из цепочек, карт и блоков питания. Не заданные поля не меняются.")
                .params(ApiJson.object()
                        .string("sceneId", "id текущей сцены (предохранитель)", true)
                        .string("screenId", "id экрана", true)
                        .string("name", "новое имя", false)
                        .string("cabinetTypeId", "новый тип кабинета", false)
                        .integer("rows", "рядов кабинетов (≥1)", false)
                        .integer("cols", "кабинетов в ряду (≥1)", false).build())
                .sceneGuard()
                .undoScreens((ctx, p) -> List.of(inCurrentScene(ctx.model(), p)))
                .handler((ctx, p) -> {
                    Screen s = inCurrentScene(ctx.model(), p);
                    String name = p.has("name") ? ApiJson.requireText(p, "name") : s.getName();
                    String type = p.has("cabinetTypeId") ? ApiJson.requireText(p, "cabinetTypeId") : s.getCabinetTypeId();
                    int rows = p.has("rows") ? positive(p, "rows") : s.getRows();
                    int cols = p.has("cols") ? positive(p, "cols") : s.getCols();
                    if ((long) rows * cols > 100_000) throw ApiException.badRequest("Не более 100000 ячеек на экран");
                    if (ctx.model().getWorkspace().cabinetTypeById(type) == null) throw ApiException.notFound("Нет типа кабинета " + type);
                    if (type.equals(s.getCabinetTypeId()) && rows == s.getRows() && cols == s.getCols()) {
                        s.setName(name); // только имя: обычная правка в снимке экрана, отменяется
                    } else {
                        ctx.model().updateScreenGrid(s, name, type, rows, cols);
                    }
                    return ProjectOps.summary(ctx.model(), s);
                }));

        ObjectNode cell = ApiJson.object()
                .integer("row", "строка от 0 (сверху)", true)
                .integer("col", "столбец от 0 (слева)", true).build();
        r.register(ApiOperation.op("screen.setCellsHidden", ApiScope.WRITE)
                .title("Скрыть или показать кабинеты")
                .description("Вырезы формы экрана: скрытый кабинет физически отсутствует — уходит из цепочек, карт и "
                        + "блоков питания. Выбор экрана инженера сохраняется. Отменяется Ctrl+Z. Возвращает "
                        + "экран как в screen.get.")
                .params(ApiJson.object()
                        .string("sceneId", "id текущей сцены (предохранитель)", true)
                        .string("screenId", "id экрана", true)
                        .array("cells", "ячейки [{row, col}]", true, cell)
                        .bool("hidden", "true — скрыть, false — вернуть", true).build())
                .sceneGuard()
                .undoScreens((ctx, p) -> List.of(inCurrentScene(ctx.model(), p)))
                .prepare((ctx, p) -> {
                    Screen s = inCurrentScene(ctx.model(), p);
                    if (ctx.model().getCurrentScreen() != s) {
                        ctx.model().selectScreen(s); // toggleCabinetHidden работает с выбранным экраном
                    }
                    return null;
                })
                .handler((ctx, p) -> {
                    Screen s = inCurrentScene(ctx.model(), p);
                    boolean hidden = p.path("hidden").asBoolean();
                    JsonNode cells = p.get("cells");
                    if (cells == null || !cells.isArray()) {
                        throw ApiException.badRequest("cells — массив [{row, col}]");
                    }
                    List<String> toggle = new ArrayList<>();
                    for (JsonNode c : cells) {
                        CabinetInstance cab = cellAt(s, c.path("row").asInt(-1), c.path("col").asInt(-1));
                        if (cab.isHidden() != hidden && !toggle.contains(cab.getId())) {
                            toggle.add(cab.getId());
                        }
                    }
                    for (String id : toggle) {
                        ctx.model().toggleCabinetHidden(id);
                    }
                    return ProjectOps.screenDetails(ctx.model(), s.getId());
                }));
    }

    private static Screen inCurrentScene(AppModel m, JsonNode p) {
        String id = ApiJson.requireText(p, "screenId");
        for (Screen s : m.getCurrentScene().getScreens()) {
            if (id.equals(s.getId())) {
                return s;
            }
        }
        throw ApiException.notFound("В текущей сцене нет экрана " + id);
    }

    private static CabinetInstance cellAt(Screen s, int row, int col) {
        for (CabinetInstance c : s.getCabinets()) {
            if (c.getRowIndex() == row && c.getColIndex() == col) {
                return c;
            }
        }
        throw ApiException.badRequest("Нет ячейки row=" + row + ", col=" + col + " (сетка " + s.getRows() + "×"
                + s.getCols() + ", счёт от 0)");
    }

    private static int positive(JsonNode p, String field) {
        JsonNode n = p.get(field);
        if (n == null || !n.canConvertToInt() || n.asInt() < 1) {
            throw ApiException.badRequest("«" + field + "» — целое ≥ 1");
        }
        return n.asInt();
    }
}
