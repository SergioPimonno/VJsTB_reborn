package com.vjstb.ledscheme.api.ops;

import com.fasterxml.jackson.databind.JsonNode;
import com.vjstb.ledscheme.api.ApiException;
import com.vjstb.ledscheme.api.ApiJson;
import com.vjstb.ledscheme.api.ApiOperation;
import com.vjstb.ledscheme.api.ApiRegistry;
import com.vjstb.ledscheme.api.ApiScope;
import com.vjstb.ledscheme.model.CanvasPlacement;
import com.vjstb.ledscheme.model.ContentCanvas;
import com.vjstb.ledscheme.model.Scene;
import com.vjstb.ledscheme.model.Screen;
import com.vjstb.ledscheme.service.AppModel;
import com.vjstb.ledscheme.service.CanvasFit;
import com.vjstb.ledscheme.service.MaskGeometry;
import java.util.ArrayList;
import java.util.List;

/**
 * Канвасы (выходной кадр медиасервера, из которого режутся маски): список с размещениями и вылезаниями, создание,
 * правка, удаление, размещение экранов и авторазкладка. Размер размещения на канвасе — размер маски экрана
 * ({@link MaskGeometry}: разрешение с учётом множителя высоты), как в редакторе канваса. Канвасы входят в снимок отмены
 * сцены, поэтому каждая правка — один шаг Ctrl+Z.
 */
public final class CanvasOps {

    private CanvasOps() {
    }

    public record PlacementInfo(String placementId, String screenId, String screenName, int x, int y, int widthPx,
                                int heightPx, int rotation, boolean flipX, boolean flipY, int overflowX, int overflowY) {
    }

    public record CanvasInfo(String id, String name, int widthPx, int heightPx, List<PlacementInfo> placements,
                             boolean fits) {
    }

    public static void register(ApiRegistry r) {
        r.register(ApiOperation.op("canvas.list", ApiScope.READ)
                .title("Канвасы")
                .description("Канвасы сцены: размер px, размещённые экраны (позиция и размер маски в px, поворот, "
                        + "зеркало) и насколько маска вылезает за канвас (overflowX/Y > 0 — в экспорте обрежется); "
                        + "fits=false — есть вылезания.")
                .params(ApiJson.object().string("sceneId", "id сцены; не задан — текущая", false).build())
                .handler((ctx, p) -> {
                    String id = ApiJson.optText(p, "sceneId");
                    Scene s = id != null ? ProjectOps.scene(ctx.model(), id) : current(ctx.model());
                    List<CanvasInfo> out = new ArrayList<>();
                    for (ContentCanvas c : s.getCanvases()) {
                        out.add(info(ctx.model(), s, c));
                    }
                    return out;
                }));

        r.register(ApiOperation.op("canvas.create", ApiScope.WRITE)
                .title("Новый канвас")
                .description("Создаёт канвас в текущей сцене. Сторона ограничена пределом масок приложения. "
                        + "Отменяется Ctrl+Z. Возвращает канвас как в canvas.list.")
                .params(ApiJson.object()
                        .string("sceneId", "id текущей сцены (предохранитель)", true)
                        .string("name", "имя канваса", true)
                        .integer("widthPx", "ширина px", true)
                        .integer("heightPx", "высота px", true).build())
                .sceneGuard()
                .handler((ctx, p) -> {
                    ContentCanvas c = ctx.model().addCanvas(ApiJson.requireText(p, "name"), px(p, "widthPx"),
                            px(p, "heightPx"));
                    return info(ctx.model(), ctx.model().getCurrentScene(), c);
                }));

        r.register(ApiOperation.op("canvas.update", ApiScope.WRITE)
                .title("Изменить канвас")
                .description("Имя и размер канваса; не заданные поля не меняются. Отменяется Ctrl+Z.")
                .params(ApiJson.object()
                        .string("sceneId", "id текущей сцены (предохранитель)", true)
                        .string("canvasId", "id канваса", true)
                        .string("name", "новое имя", false)
                        .integer("widthPx", "ширина px", false)
                        .integer("heightPx", "высота px", false).build())
                .sceneGuard()
                .handler((ctx, p) -> {
                    ContentCanvas c = canvas(ctx.model(), p);
                    ctx.model().updateCanvas(c, p.has("name") ? ApiJson.requireText(p, "name") : c.getName(),
                            p.has("widthPx") ? px(p, "widthPx") : c.getWidthPx(),
                            p.has("heightPx") ? px(p, "heightPx") : c.getHeightPx());
                    return info(ctx.model(), ctx.model().getCurrentScene(), c);
                }));

        r.register(ApiOperation.op("canvas.delete", ApiScope.WRITE)
                .title("Удалить канвас")
                .description("Удаляет канвас и слои контента, выведенные на него. Отменяется Ctrl+Z.")
                .params(ApiJson.object()
                        .string("sceneId", "id текущей сцены (предохранитель)", true)
                        .string("canvasId", "id канваса", true).build())
                .sceneGuard()
                .handler((ctx, p) -> {
                    ctx.model().deleteCanvas(canvas(ctx.model(), p));
                    return null;
                }));

        r.register(ApiOperation.op("canvas.place", ApiScope.WRITE)
                .title("Разместить экран на канвасе")
                .description("Ставит экран (или проекционную плоскость) на канвас в точку x,y px (левый верхний угол "
                        + "маски); уже размещённый — перемещает. Отменяется Ctrl+Z. Возвращает канвас.")
                .params(ApiJson.object()
                        .string("sceneId", "id текущей сцены (предохранитель)", true)
                        .string("canvasId", "id канваса", true)
                        .string("screenId", "id экрана или плоскости", true)
                        .integer("x", "X px", true)
                        .integer("y", "Y px", true).build())
                .sceneGuard()
                .handler((ctx, p) -> {
                    AppModel m = ctx.model();
                    ContentCanvas c = canvas(m, p);
                    String screenId = ApiJson.requireText(p, "screenId");
                    if (m.screenOrSurfaceById(m.getCurrentScene(), screenId) == null) {
                        throw ApiException.notFound("В текущей сцене нет экрана или плоскости " + screenId);
                    }
                    int x = p.path("x").asInt();
                    int y = p.path("y").asInt();
                    CanvasPlacement existing = placementOf(c, screenId);
                    if (existing == null) {
                        m.addScreenToCanvas(c, screenId, x, y);
                    } else {
                        m.movePlacement(existing, x, y);
                    }
                    return info(m, m.getCurrentScene(), c);
                }));

        r.register(ApiOperation.op("canvas.unplace", ApiScope.WRITE)
                .title("Убрать экран с канваса")
                .description("Убирает размещение экрана с канваса. Отменяется Ctrl+Z. Возвращает канвас.")
                .params(ApiJson.object()
                        .string("sceneId", "id текущей сцены (предохранитель)", true)
                        .string("canvasId", "id канваса", true)
                        .string("screenId", "id экрана или плоскости", true).build())
                .sceneGuard()
                .handler((ctx, p) -> {
                    ContentCanvas c = canvas(ctx.model(), p);
                    CanvasPlacement pl = placementOf(c, ApiJson.requireText(p, "screenId"));
                    if (pl == null) {
                        throw ApiException.notFound("Экран не размещён на этом канвасе");
                    }
                    ctx.model().removePlacement(c, pl.getId());
                    return info(ctx.model(), ctx.model().getCurrentScene(), c);
                }));

        r.register(ApiOperation.op("canvas.autoLayout", ApiScope.WRITE)
                .title("Разложить экраны на канвасе")
                .description("Раскладывает экраны по канвасу рядами слева направо с зазором gapPx: следующий экран не "
                        + "влезает по ширине — новый ряд. screenIds — какие и в каком порядке (по умолчанию все экраны "
                        + "сцены по порядку); уже размещённые перемещаются. Если не влезает по высоте — экраны всё равно "
                        + "размещаются, вылезания видны в ответе (fits=false): увеличьте канвас (canvas.update). "
                        + "Отменяется одним Ctrl+Z. Возвращает канвас.")
                .params(ApiJson.object()
                        .string("sceneId", "id текущей сцены (предохранитель)", true)
                        .string("canvasId", "id канваса", true)
                        .array("screenIds", "экраны по порядку", false, stringItem())
                        .integer("gapPx", "зазор между масками, px (по умолчанию 0)", false).build())
                .sceneGuard()
                .handler((ctx, p) -> {
                    AppModel m = ctx.model();
                    Scene scene = m.getCurrentScene();
                    ContentCanvas c = canvas(m, p);
                    int gap = Math.max(0, p.path("gapPx").asInt(0));
                    List<Screen> screens = new ArrayList<>();
                    JsonNode ids = p.get("screenIds");
                    if (ids != null && ids.isArray() && !ids.isEmpty()) {
                        for (JsonNode id : ids) {
                            Screen s = m.screenOrSurfaceById(scene, id.asText());
                            if (s == null) {
                                throw ApiException.notFound("В текущей сцене нет экрана или плоскости " + id.asText());
                            }
                            screens.add(s);
                        }
                    } else {
                        screens.addAll(scene.getScreens());
                    }
                    int x = 0;
                    int y = 0;
                    int rowH = 0;
                    for (Screen s : screens) {
                        MaskGeometry g = MaskGeometry.of(s, m.typeOf(s), m.getWorkspace());
                        if (x > 0 && x + g.width() > c.getWidthPx()) {
                            x = 0;
                            y += rowH + gap;
                            rowH = 0;
                        }
                        CanvasPlacement existing = placementOf(c, s.getId());
                        if (existing == null) {
                            m.addScreenToCanvas(c, s.getId(), x, y);
                        } else {
                            m.movePlacement(existing, x, y);
                        }
                        x += g.width() + gap;
                        rowH = Math.max(rowH, g.height());
                    }
                    return info(m, scene, c);
                }));
    }

    static CanvasInfo info(AppModel m, Scene scene, ContentCanvas c) {
        List<CanvasFit.Overflow> over = CanvasFit.overflows(c, scene, m);
        List<PlacementInfo> pls = new ArrayList<>();
        for (CanvasPlacement pl : c.getPlacements()) {
            Screen s = m.screenOrSurfaceById(scene, pl.getScreenId());
            int w = 0;
            int h = 0;
            if (s != null) {
                MaskGeometry g = MaskGeometry.of(s, m.typeOf(s), m.getWorkspace());
                w = g.width();
                h = g.height();
            }
            int ox = 0;
            int oy = 0;
            for (CanvasFit.Overflow o : over) {
                if (o.placement() == pl) {
                    ox = o.overflowX();
                    oy = o.overflowY();
                }
            }
            pls.add(new PlacementInfo(pl.getId(), pl.getScreenId(), s == null ? null : s.getName(), pl.getX(),
                    pl.getY(), w, h, pl.getRotation(), pl.isFlipX(), pl.isFlipY(), ox, oy));
        }
        return new CanvasInfo(c.getId(), c.getName(), c.getWidthPx(), c.getHeightPx(), pls, over.isEmpty());
    }

    private static CanvasPlacement placementOf(ContentCanvas c, String screenId) {
        for (CanvasPlacement pl : c.getPlacements()) {
            if (pl.getScreenId().equals(screenId)) {
                return pl;
            }
        }
        return null;
    }

    private static ContentCanvas canvas(AppModel m, JsonNode p) {
        String id = ApiJson.requireText(p, "canvasId");
        for (ContentCanvas c : m.getCurrentScene().getCanvases()) {
            if (id.equals(c.getId())) {
                return c;
            }
        }
        throw ApiException.notFound("В текущей сцене нет канваса " + id);
    }

    private static Scene current(AppModel m) {
        if (m.getCurrentScene() == null) {
            throw new ApiException(409, "invalid_state", "Сцена не выбрана — передайте sceneId");
        }
        return m.getCurrentScene();
    }

    private static int px(JsonNode p, String field) {
        JsonNode n = p.get(field);
        if (n == null || !n.canConvertToInt() || n.asInt() < 1) {
            throw ApiException.badRequest("«" + field + "» — целое ≥ 1");
        }
        return n.asInt();
    }

    private static com.fasterxml.jackson.databind.node.ObjectNode stringItem() {
        com.fasterxml.jackson.databind.node.ObjectNode n = ApiJson.MAPPER.createObjectNode();
        n.put("type", "string");
        return n;
    }
}
