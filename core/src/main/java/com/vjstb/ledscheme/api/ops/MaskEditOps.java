package com.vjstb.ledscheme.api.ops;

import com.fasterxml.jackson.databind.JsonNode;
import com.vjstb.ledscheme.api.*;
import com.vjstb.ledscheme.model.*;
import com.vjstb.ledscheme.service.AppModel;
import java.awt.Color;
import java.util.Arrays;
import java.util.List;

/** All current mask-table switches are explicit API fields; deprecated raster/background-on-placement are not exposed.
 * Screen colours are shared across canvases, while labels and test patterns belong to each placement. */
public final class MaskEditOps {
    private MaskEditOps() { }
    public record ScreenMask(String screenId, String background, Integer colorA, Integer colorB,
                             boolean mesh, int heightMultiplier) { }
    public record CanvasAppearance(String canvasId, boolean largeGridNames, Integer textColorRgb, boolean dropShadow) { }
    public record Placement(String canvasId, String placementId, String screenId, String name,
                            boolean showGrid, boolean showIds, boolean showNameLabel, boolean showResolution,
                            boolean showCircle, boolean showCross, boolean showCorner, boolean showLogo,
                            Integer srcW, Integer srcH, int rotation, boolean flipX, boolean flipY) { }

    public static void register(ApiRegistry r) {
        r.register(ApiOperation.op("screen.mask.get", ApiScope.READ).title("Настройки маски экрана")
                .description("Цветовая пара, режим сетки и множитель высоты. Общие для экрана во всех канвасах.")
                .params(screenParams().build()).handler((c, p) -> screenInfo(screen(c.model(), p))));
        r.register(ApiOperation.op("screen.mask.update", ApiScope.WRITE).title("Настроить маску экрана")
                .description("Цветовой пресет или собственная пара RGB 0..16777215 (colorA и colorB вместе), режим "
                        + "сетки и положительный множитель высоты. Свои цвета включают CUSTOM; другой background "
                        + "одновременно с ними запрещён. Настройки общие для всех канвасов экрана. Один Ctrl+Z; "
                        + "неуказанные поля сохраняются. Ответ как screen.mask.get. Размеры маски проверяются при экспорте.")
                .params(screenParams().enumString("background", "Пресет цветовой пары", false,
                                Arrays.stream(MaskColorPreset.values()).map(Enum::name).toArray(String[]::new))
                        .integer("colorA", "Первый RGB 0..16777215", false).integer("colorB", "Второй RGB", false)
                        .bool("mesh", "Экран-сетка", false).integer("heightMultiplier", "Множитель высоты ≥1", false).build())
                .sceneGuard().undoScreens((c, p) -> List.of(screen(c.model(), p)))
                .handler((c, p) -> {
                    AppModel m = c.model(); Screen s = screen(m, p);
                    boolean custom = p.has("colorA") || p.has("colorB");
                    if (custom && (!p.has("colorA") || !p.has("colorB"))) throw ApiException.badRequest("Нужны оба цвета: colorA и colorB");
                    if (custom && p.has("background") && !p.path("background").asText().equals("CUSTOM"))
                        throw ApiException.badRequest("Собственные цвета несовместимы с другим пресетом");
                    if (p.has("heightMultiplier") && p.path("heightMultiplier").asInt() < 1) throw ApiException.badRequest("heightMultiplier ≥1");
                    Integer a = custom ? rgb(p, "colorA") : null, b = custom ? rgb(p, "colorB") : null;
                    if (custom) m.setMaskCustomColors(s, new Color(a), new Color(b));
                    else if (p.has("background")) m.setMaskColor(s, MaskColorPreset.valueOf(p.path("background").asText()));
                    if (p.has("mesh")) m.setMaskMesh(s, p.path("mesh").asBoolean());
                    if (p.has("heightMultiplier")) m.setMaskHeightMultiplier(s, p.path("heightMultiplier").asInt());
                    return screenInfo(s);
                }));
        r.register(ApiOperation.op("canvas.appearance.get", ApiScope.READ).title("Подписи канваса")
                .description("Крупные имена гридов, общий RGB текста и тень подписей канваса.")
                .params(canvasParams().build()).handler((c, p) -> canvasInfo(canvas(c.model(), p))));
        r.register(ApiOperation.op("canvas.appearance.update", ApiScope.WRITE).title("Настроить подписи канваса")
                .description("Крупные имена, общий RGB текста, тень. resetTextColor=true возвращает стандартный "
                        + "цвет; не совмещать с textColorRgb. Остальные поля сохраняются; один Ctrl+Z. Ответ как get.")
                .params(canvasParams().bool("largeGridNames", "Крупные имена", false)
                        .integer("textColorRgb", "RGB текста 0..16777215", false).bool("resetTextColor", "Сброс цвета", false)
                        .bool("dropShadow", "Тень подписей", false).build()).sceneGuard()
                .handler((c, p) -> {
                    ContentCanvas canvas = canvas(c.model(), p);
                    if (p.path("resetTextColor").asBoolean() && p.has("textColorRgb")) throw ApiException.badRequest("Выберите цвет или сброс");
                    Integer color = p.path("resetTextColor").asBoolean() ? null : p.has("textColorRgb") ? Integer.valueOf(rgb(p, "textColorRgb")) : canvas.getTextColorRgb();
                    c.model().updateCanvasMaskSettings(canvas, p.path("largeGridNames").asBoolean(canvas.isLargeGridNames()),
                            color, p.path("dropShadow").asBoolean(canvas.isDropShadow()));
                    return canvasInfo(canvas);
                }));
        r.register(ApiOperation.op("canvas.placement.get", ApiScope.READ).title("Оформление размещения")
                .description("Все переключатели маски конкретного размещения, имя, исходная область контента, "
                        + "поворот и зеркала. Цвета маски — отдельно screen.mask.get.")
                .params(placementParams().build()).handler((c, p) -> placementInfo(p, placement(c.model(), p))));
        var params = placementParams().string("name", "Имя на маске; пустое — имя экрана", false);
        for (String flag : List.of("showGrid", "showIds", "showNameLabel", "showResolution", "showCircle", "showCross", "showCorner", "showLogo", "flipX", "flipY"))
            params.bool(flag, "Переключатель " + flag, false);
        r.register(ApiOperation.op("canvas.placement.update", ApiScope.WRITE).title("Настроить размещение и маску")
                .description("Переключатели: сетка, номера, имя/разрешение, круг, крест, углы, логотип; имя на маске. "
                        + "srcW/srcH — положительный размер участка контента в px, resetSourceSize=true — 1:1. "
                        + "rotation=0/90/180/270, flipX/Y трансформируют КОНТЕНТ, на экспорт тестовых масок не влияют "
                        + "(как в UI). Неуказанные поля сохраняются; один Ctrl+Z; ответ как canvas.placement.get.")
                .params(params.integer("srcW", "Ширина участка контента px", false).integer("srcH", "Высота участка px", false)
                        .bool("resetSourceSize", "Вернуть размер источника 1:1", false).integer("rotation", "0/90/180/270", false).build())
                .sceneGuard().handler((c, p) -> {
                    CanvasPlacement pl = placement(c.model(), p);
                    if (p.path("resetSourceSize").asBoolean() && (p.has("srcW") || p.has("srcH"))) throw ApiException.badRequest("Размер источника или сброс, не оба");
                    for (String dim : List.of("srcW", "srcH")) if (p.has(dim) && p.path(dim).asInt() < 1) throw ApiException.badRequest(dim + " ≥1");
                    int rotation = p.path("rotation").asInt(pl.getRotation());
                    if (!List.of(0, 90, 180, 270).contains(rotation)) throw ApiException.badRequest("rotation: 0/90/180/270");
                    if (p.path("name").asText("").length() > 500) throw ApiException.badRequest("Имя длиннее 500 символов");
                    c.model().updatePlacementMask(pl, v -> {
                        if (p.has("name")) v.setName(p.path("name").asText().isBlank() ? null : p.path("name").asText());
                        if (p.has("showGrid")) v.setShowGrid(p.path("showGrid").asBoolean());
                        if (p.has("showIds")) v.setShowIds(p.path("showIds").asBoolean());
                        if (p.has("showNameLabel")) v.setShowNameLabel(p.path("showNameLabel").asBoolean());
                        if (p.has("showResolution")) v.setShowResolution(p.path("showResolution").asBoolean());
                        if (p.has("showCircle")) v.setShowCircle(p.path("showCircle").asBoolean());
                        if (p.has("showCross")) v.setShowCross(p.path("showCross").asBoolean());
                        if (p.has("showCorner")) v.setShowCorner(p.path("showCorner").asBoolean());
                        if (p.has("showLogo")) v.setShowLogo(p.path("showLogo").asBoolean());
                    });
                    boolean reset = p.path("resetSourceSize").asBoolean();
                    c.model().updatePlacementContentTransform(pl, reset ? null : p.has("srcW") ? Integer.valueOf(p.path("srcW").asInt()) : pl.getSrcW(),
                            reset ? null : p.has("srcH") ? Integer.valueOf(p.path("srcH").asInt()) : pl.getSrcH(), rotation,
                            p.path("flipX").asBoolean(pl.isFlipX()), p.path("flipY").asBoolean(pl.isFlipY()));
                    return placementInfo(p, pl);
                }));
    }

    static ApiJson.SchemaBuilder screenParams() { return ApiJson.object().string("sceneId", "id сцены", true).string("screenId", "id экрана", true); }
    static ApiJson.SchemaBuilder canvasParams() { return ApiJson.object().string("sceneId", "id сцены", true).string("canvasId", "id канваса", true); }
    static ApiJson.SchemaBuilder placementParams() { return canvasParams().string("placementId", "id размещения из canvas.list", true); }
    static Scene scene(AppModel m, JsonNode p) { return ProjectOps.scene(m, ApiJson.requireText(p, "sceneId")); }
    static Screen screen(AppModel m, JsonNode p) {
        String id = ApiJson.requireText(p, "screenId");
        return scene(m, p).getScreens().stream().filter(s -> s.getId().equals(id)).findFirst().orElseThrow(() -> ApiException.notFound("Нет экрана в сцене " + id));
    }
    static ContentCanvas canvas(AppModel m, JsonNode p) {
        String id = ApiJson.requireText(p, "canvasId");
        return scene(m, p).getCanvases().stream().filter(c -> c.getId().equals(id)).findFirst().orElseThrow(() -> ApiException.notFound("Нет канваса в сцене " + id));
    }
    static CanvasPlacement placement(AppModel m, JsonNode p) {
        String id = ApiJson.requireText(p, "placementId");
        return canvas(m, p).getPlacements().stream().filter(v -> v.getId().equals(id)).findFirst().orElseThrow(() -> ApiException.notFound("Нет размещения " + id));
    }
    static int rgb(JsonNode p, String field) { int v = p.path(field).asInt(-1); if (v < 0 || v > 0xffffff) throw ApiException.badRequest(field + ": RGB 0..16777215"); return v; }
    static ScreenMask screenInfo(Screen s) { return new ScreenMask(s.getId(), s.getBackground().name(), s.getMaskColorA(), s.getMaskColorB(), s.isMaskMesh(), s.getMaskHeightMultiplier()); }
    static CanvasAppearance canvasInfo(ContentCanvas c) { return new CanvasAppearance(c.getId(), c.isLargeGridNames(), c.getTextColorRgb(), c.isDropShadow()); }
    static Placement placementInfo(JsonNode p, CanvasPlacement v) {
        return new Placement(p.path("canvasId").asText(), v.getId(), v.getScreenId(), v.getName(), v.isShowGrid(), v.isShowIds(), v.isShowNameLabel(),
                v.isShowResolution(), v.isShowCircle(), v.isShowCross(), v.isShowCorner(), v.isShowLogo(), v.getSrcW(), v.getSrcH(), v.getRotation(), v.isFlipX(), v.isFlipY());
    }
}
