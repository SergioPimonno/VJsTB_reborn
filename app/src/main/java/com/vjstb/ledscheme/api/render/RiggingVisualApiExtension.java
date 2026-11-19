package com.vjstb.ledscheme.api.render;

import com.fasterxml.jackson.databind.JsonNode;
import com.vjstb.ledscheme.api.*;
import com.vjstb.ledscheme.model.Screen;
import com.vjstb.ledscheme.service.*;
import com.vjstb.ledscheme.ui.RiggingSchemaImageWriter;
import com.vjstb.ledscheme.ui.SchemeImageWriter;
import java.io.ByteArrayOutputStream;
import java.util.*;
import javax.imageio.ImageIO;

/** Native mounting diagram, computed from a snapshot; never applies a point count or opens the setup dialog. */
public final class RiggingVisualApiExtension implements ApiExtension {
    private record Snapshot(AppModel model, Screen screen, int points) { }
    @Override public void register(ApiRegistry registry) {
        registry.register(ApiOperation.op("screen.rigging.render", ApiScope.READ)
                .title("Изображение схемы подвеса")
                .description("Штатная сетка кабинетов, ферма и нагрузки точек; PNG/MCP image на снимке. "
                        + "При pointsCount=0 используется рекомендация без её сохранения. Расчёт и предупреждения "
                        + "читайте screen.rigging.get. maxWidth/maxHeight 32..2048, стандарт 1280×960. Без окон и смены темы.")
                .params(options(2048).build()).handler((context, params) -> {
                    Snapshot snapshot = snapshot(context.model(), params);
                    int width = integer(params, "maxWidth", 1280, 32, 2048);
                    int height = integer(params, "maxHeight", 960, 32, 2048);
                    return (ApiWork) () -> {
                        var image = render(snapshot, 1, width, height, false);
                        var bytes = new ByteArrayOutputStream();
                        ImageIO.write(image.image(), "png", bytes);
                        return new ApiImage("image/png", image.image().getWidth(), image.image().getHeight(),
                                image.sourceWidth(), image.sourceHeight(), Base64.getEncoder().encodeToString(bytes.toByteArray()));
                    };
                }));
        registry.register(ApiOperation.op("export.rigging", ApiScope.EXPORT)
                .title("Экспорт схемы подвеса")
                .description("Штатная схема и таблица нагрузок: PNG/JPG/WEBP/PDF. Цвета печати локальны, "
                        + "dpi 72..600 (144), quality 1..100 (90), maxWidth/maxHeight 32..8192 (4096). "
                        + "Перегруз, короткая/неопределённая ферма, неизвестная WLL требуют allowWarnings=true; "
                        + "предупреждения остаются в манифесте. Уменьшение отмечается, DPI корректируется. "
                        + "Новый разрешённый каталог, SHA-256, без изменения параметров/выбора/истории.")
                .params(options(8192).enumString("format", "Формат, стандарт PNG", false, "PNG", "JPG", "WEBP", "PDF")
                        .integer("dpi", "72..600", false).integer("quality", "1..100", false)
                        .bool("allowWarnings", "Принять предупреждения расчёта", false).build())
                .handler((context, params) -> {
                    Snapshot snapshot = snapshot(context.model(), params);
                    int width = integer(params, "maxWidth", 4096, 32, 8192);
                    int height = integer(params, "maxHeight", 4096, 32, 8192);
                    int dpi = integer(params, "dpi", 144, 72, 600);
                    int quality = integer(params, "quality", 90, 1, 100);
                    var format = SchemeImageWriter.Format.valueOf(params.path("format").asText("PNG"));
                    var root = context.runtime().settings().exportDirectory();
                    boolean allow = params.path("allowWarnings").asBoolean();
                    return (ApiWork) () -> {
                        List<String> warnings = warnings(snapshot);
                        if (!warnings.isEmpty() && !allow)
                            throw new ApiException(409, "rigging_warnings", String.join("; ", warnings)
                                    + ". Проверьте screen.rigging.get; для вывода требуется allowWarnings=true");
                        var image = VisualApiExtension.documentContent(() -> render(snapshot, dpi / 72.0, width, height, true));
                        double scale = Math.min((double) image.image().getWidth() / image.sourceWidth(),
                                (double) image.image().getHeight() / image.sourceHeight());
                        if (scale < 1) warnings.add("Схема уменьшена до maxWidth/maxHeight; DPI печати скорректирован");
                        return ApiExports.write(root, warnings, directory -> SchemeImageWriter.write(image.image(),
                                directory.toFile(), "rigging", format, Math.max(1, (int) Math.round(dpi * scale)), quality));
                    };
                }));
    }
    private static ApiJson.SchemaBuilder options(int max) {
        return ApiJson.object().string("screenId", "Экран", true)
                .integer("maxWidth", "32.." + max, false).integer("maxHeight", "32.." + max, false);
    }
    private static int integer(JsonNode p, String key, int fallback, int min, int max) {
        JsonNode node = p.get(key);
        if (node == null) return fallback;
        if (!node.canConvertToInt() || node.intValue() < min || node.intValue() > max)
            throw ApiException.badRequest(key + ": " + min + ".." + max);
        return node.intValue();
    }
    private static Snapshot snapshot(AppModel model, JsonNode p) {
        String id = ApiJson.requireText(p, "screenId");
        for (var project : model.getProjects()) for (var scene : project.getScenes()) for (var screen : scene.getScreens()) {
            if (!id.equals(screen.getId())) continue;
            if (screen.getCabinets().isEmpty() || screen.getCabinets().size() > 100_000
                    || screen.getCols() < 1 || screen.getCols() > 1_000_000 || screen.getRows() < 1 || screen.getRows() > 1_000_000
                    || screen.getRiggingPointsCount() < 0 || screen.getRiggingPointsCount() > 500)
                throw new ApiException(413, "rigging_geometry_invalid", "Пустая или слишком большая геометрия подвеса");
            if (model.typeOf(screen) == null)
                throw new ApiException(409, "cabinet_type_missing", "Тип кабинета отсутствует в библиотеке");
            var copy = model.snapshotForScene(scene);
            Screen copied = copy.getCurrentScene().getScreens().stream().filter(s -> id.equals(s.getId())).findFirst().orElseThrow();
            int points = copied.getRiggingPointsCount() > 0 ? copied.getRiggingPointsCount()
                    : RiggingCalc.suggestPointCount(copied, copy.typeOf(copied), copy.getWorkspace());
            return new Snapshot(copy, copied, points);
        }
        throw ApiException.notFound("Экран не найден");
    }
    private static List<String> warnings(Snapshot s) {
        var warnings = new ArrayList<String>();
        var model = s.model(); var screen = s.screen();
        var result = RiggingCalc.compute(screen, model.typeOf(screen), model.getWorkspace(), s.points());
        var truss = TrussCalc.compute(screen, model.typeOf(screen), model.getWorkspace());
        if (result.points().stream().anyMatch(RiggingCalc.PointLoad::overCapacity)) warnings.add("Превышена грузоподъёмность точек подвеса");
        Double capacity = RiggingCalc.effectiveHoistCapacityKg(screen, model.getWorkspace());
        if (capacity == null || capacity <= 0) warnings.add("Грузоподъёмность лебёдки не задана");
        if (truss.shorterThanScreenWarning()) warnings.add("Ферма короче ширины экрана");
        if (truss.pieces() == null || truss.pieces().isEmpty()) warnings.add("Комплект фермы не определён");
        return warnings;
    }
    private static RiggingSchemaImageWriter.Rendered render(Snapshot s, double dpi, int w, int h, boolean print) {
        var model = s.model(); var screen = s.screen();
        try {
            return RiggingSchemaImageWriter.renderBounded(screen, model.typeOf(screen),
                    RiggingCalc.compute(screen, model.typeOf(screen), model.getWorkspace(), s.points()),
                    TrussCalc.compute(screen, model.typeOf(screen), model.getWorkspace()), dpi, w, h, print);
        } catch (IllegalArgumentException | ArithmeticException error) {
            throw new ApiException(413, "rigging_geometry_invalid", error.getMessage());
        }
    }
}
