package com.vjstb.ledscheme.api.render;

import com.vjstb.ledscheme.i18n.UiText;
import com.fasterxml.jackson.databind.JsonNode;
import com.vjstb.ledscheme.api.*;
import com.vjstb.ledscheme.model.*;
import com.vjstb.ledscheme.service.*;
import com.vjstb.ledscheme.settings.*;
import com.vjstb.ledscheme.ui.*;
import com.vjstb.ledscheme.ui.stage.SceneSpecWorkbook;
import java.awt.Dimension;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Base64;
import java.util.LinkedHashSet;
import java.util.List;
import javax.imageio.ImageIO;

/** Desktop renderers exposed through core's SPI. Capture data on EDT; render and write on the caller thread.
 * No windows, selection changes, theme changes or writes to the user's workspace occur during export. */
public final class VisualApiExtension implements ApiExtension {
    private static final int MAX_PREVIEW_SIDE = 2048;
    private static final long MAX_EXPORT_PIXELS = 128_000_000;

    @Override public void register(ApiRegistry r) {
        r.register(ApiOperation.op("screen.render", ApiScope.READ).title("Изображение экрана")
                .description("PNG-превью маски, питания или сигнала экрана; проекционная плоскость поддерживает только mask. HTTP: base64 data; MCP: image. "
                        + "Размер ограничен maxWidth/maxHeight (по умолчанию 1280×960, максимум 2048); файлы не создаёт.")
                .params(preview(screenParams()).build()).handler((ctx, p) -> {
                    AppModel copy = snapshotForScreen(ctx.model(), text(p, "screenId"));
                    int w = side(p, "maxWidth", 1280), h = side(p, "maxHeight", 960);
                    return (ApiWork) () -> screenImage(copy, p, w, h);
                }));
        r.register(ApiOperation.op("canvas.render", ApiScope.READ).title("Изображение канваса")
                .description("PNG-превью итоговой маски канваса с размещениями. Без файлов и изменения выбора в окне.")
                .params(preview(canvasParams()).build()).handler((ctx, p) -> {
                    AppModel copy = snapshot(ctx.model(), p);
                    int w = side(p, "maxWidth", 1280), h = side(p, "maxHeight", 960);
                    return (ApiWork) () -> {
                        MaskImage mask = MaskImage.canvas(canvas(copy, p), copy.getCurrentScene(), copy, settings());
                        return image(mask.thumbnail(w, h), mask.width(), mask.height());
                    };
                }));
        r.register(ApiOperation.op("schema.render", ApiScope.READ).title("Изображение блок-схемы")
                .description("PNG-превью одного листа схемы питания/сигнала. Включает линии и подписи; выбор листа в окне сохраняется.")
                .params(preview(sheetParams()).build()).handler((ctx, p) -> {
                    AppModel copy = snapshot(ctx.model(), p);
                    int w = side(p, "maxWidth", 1280), h = side(p, "maxHeight", 960);
                    return (ApiWork) () -> {
                        BufferedImage img = schemaImage(copy, p, w, h);
                        return image(img, img.getWidth(), img.getHeight());
                    };
                }));

        r.register(ApiOperation.op("export.mask.png", ApiScope.EXPORT).title("Экспорт PNG-маски")
                .description("Нативная PNG-маска экрана/плоскости (screenId) ИЛИ канваса (sceneId + canvasId), ровно одна цель. "
                        + "Новый каталог внутри разрешённой папки, без перезаписи. При обрезке нужен allowCrop=true. "
                        + "Не более 128 Мпикс и 30000 px по стороне; ответ: файлы, SHA-256, предупреждения.")
                .params(ApiJson.object().string("screenId", "id экрана", false)
                        .string("sceneId", "id сцены канваса", false).string("canvasId", "id канваса", false)
                        .bool("allowCrop", "Разрешить обрезку размещений краями канваса", false).build())
                .handler((ctx, p) -> {
                    if (p.has("screenId") == p.has("canvasId")) throw ApiException.badRequest("Нужен screenId ИЛИ canvasId");
                    AppModel copy = p.has("screenId") ? snapshotForScreen(ctx.model(), text(p, "screenId")) : snapshot(ctx.model(), p);
                    Path root = ctx.runtime().settings().exportDirectory();
                    return (ApiWork) () -> {
                        List<String> warnings = new ArrayList<>();
                        MaskImage mask;
                        if (p.has("screenId")) mask = mask(copy, screen(copy, text(p, "screenId")));
                        else {
                            ContentCanvas canvas = canvas(copy, p);
                            checkCrop(copy, canvas, p, warnings);
                            mask = MaskImage.canvas(canvas, copy.getCurrentScene(), copy, settings());
                        }
                        checkMasks(List.of(mask));
                        return ApiExports.write(root, warnings, dir -> mask.writePng(ApiExports.file(dir, "mask.png").toFile()));
                    };
                }));
        r.register(ApiOperation.op("export.spec.xlsx", ApiScope.EXPORT).title("Экспорт спецификации XLSX")
                .description("Полная спецификация сцены тем же построителем, что на этапе «Вывод»: кабинеты, схемы, "
                        + "коммутация, конструктив, такелаж, общий список. Новый каталог в разрешённой папке.")
                .params(sceneParams().build()).handler((ctx, p) -> {
                    AppModel copy = snapshot(ctx.model(), p);
                    Path root = ctx.runtime().settings().exportDirectory();
                    return (ApiWork) () -> ApiExports.write(root, List.of(), dir -> {
                        try (var book = new SceneSpecWorkbook(copy, settings()).build(copy.getCurrentProject(), copy.getCurrentScene())) {
                            SpecXlsxWriter.write(book, ApiExports.file(dir, "specification.xlsx").toFile());
                        }
                    });
                }));
        r.register(ApiOperation.op("export.schema.png", ApiScope.EXPORT).title("Экспорт картинки блок-схемы")
                .description("PNG одного листа, вписанный в maxWidth/maxHeight (максимум 2048). Новый каталог в разрешённой папке.")
                .params(preview(sheetParams()).build()).handler((ctx, p) -> {
                    AppModel copy = snapshot(ctx.model(), p);
                    Path root = ctx.runtime().settings().exportDirectory();
                    int w = side(p, "maxWidth", 2048), h = side(p, "maxHeight", 2048);
                    return (ApiWork) () -> ApiExports.write(root, List.of(), dir ->
                            ImageIO.write(documentContent(() -> schemaImage(copy, p, w, h)), "png", ApiExports.file(dir, "schema.png").toFile()));
                }));
        r.register(ApiOperation.op("export.screen.png", ApiScope.EXPORT).title("Экспорт картинки расключения")
                .description("PNG расключения питания/сигнала или маски экрана, до 2048 px по стороне. Для нативной маски — export.mask.png.")
                .params(preview(screenParams()).build()).handler((ctx, p) -> {
                    AppModel copy = snapshotForScreen(ctx.model(), text(p, "screenId"));
                    Path root = ctx.runtime().settings().exportDirectory();
                    int w = side(p, "maxWidth", 2048), h = side(p, "maxHeight", 2048);
                    return (ApiWork) () -> ApiExports.write(root, List.of(), dir -> {
                        ApiImage img = documentContent(() -> screenImage(copy, p, w, h));
                        Files.write(ApiExports.file(dir, "screen.png"), Base64.getDecoder().decode(img.data()));
                    });
                }));
        for (String format : List.of("afterEffects", "resolume")) {
            r.register(ApiOperation.op("export." + format, ApiScope.EXPORT).title("Экспорт " + format)
                    .description("Пакет канваса: " + (format.equals("afterEffects") ? "JSX и все связанные PNG-маски" : "XML-пресет Resolume и PNG канваса")
                            + ". Новый каталог в разрешённой папке. При обрезке нужен allowCrop=true; без запуска внешней программы.")
                    .params(canvasParams().bool("allowCrop", "Разрешить выход размещений за канвас", false).build())
                    .handler((ctx, p) -> {
                        AppModel copy = snapshot(ctx.model(), p);
                        Path root = ctx.runtime().settings().exportDirectory();
                        return (ApiWork) () -> preset(copy, p, root, format);
                    }));
        }
        r.register(ApiOperation.op("export.novaLct", ApiScope.EXPORT).title("Экспорт NovaLCT SCR")
                .description("Файл .scr одного экрана. Неподключённые ячейки требуют allowUnwired=true; сложные/модульные "
                        + "экраны — allowExperimental=true (обратная загрузка на оборудовании не подтверждена).")
                .params(ApiJson.object().string("screenId", "id экрана", true)
                        .bool("allowUnwired", "Экспортировать неподключённые ячейки", false)
                        .bool("allowExperimental", "Разрешить экспериментальный вариант SCR", false).build())
                .experimental().handler((ctx, p) -> {
                    AppModel copy = snapshotForScreen(ctx.model(), text(p, "screenId"));
                    Path root = ctx.runtime().settings().exportDirectory();
                    return (ApiWork) () -> {
                        Screen screen = screen(copy, text(p, "screenId"));
                        if (ProjectionSurfaces.isSurfaceTypeId(screen.getCabinetTypeId())) throw ApiException.badRequest("NovaLCT предназначен для LED-экрана, не проекционной плоскости");
                        List<String> warnings = new ArrayList<>();
                        if (NovaLctScrWriter.hasUnwiredCabinets(screen, copy.getCurrentScene(), copy.getWorkspace())) {
                            acknowledge(p, "allowUnwired", "unwired_cabinets", "Есть неподключённые ячейки", warnings);
                        }
                        if (NovaLctScrWriter.isModularScreen(screen, copy.getWorkspace())
                                || NovaLctScrWriter.isComplexExport(screen, copy.getWorkspace())) {
                            acknowledge(p, "allowExperimental", "experimental_export", "Этот вариант SCR требует проверки в NovaLCT", warnings);
                        }
                        byte[] bytes = NovaLctScrWriter.write(screen, copy.getCurrentScene(), copy.getWorkspace());
                        return ApiExports.write(root, warnings, dir -> Files.write(ApiExports.file(dir, "screen.scr"), bytes));
                    };
                }));
    }

    private static ApiJson.SchemaBuilder sceneParams() { return ApiJson.object().string("sceneId", "id сцены", true); }
    private static ApiJson.SchemaBuilder canvasParams() { return sceneParams().string("canvasId", "id канваса", true); }
    private static ApiJson.SchemaBuilder sheetParams() { return sceneParams().string("sheetId", "id листа схемы", true); }
    private static ApiJson.SchemaBuilder screenParams() {
        return ApiJson.object().string("screenId", "id экрана или плоскости (только mask)", true)
                .enumString("mode", "mask (по умолчанию), power, signal", false, "mask", "power", "signal");
    }
    private static ApiJson.SchemaBuilder preview(ApiJson.SchemaBuilder b) {
        return b.integer("maxWidth", "Максимальная ширина PNG, 32–2048", false)
                .integer("maxHeight", "Максимальная высота PNG, 32–2048", false);
    }
    private static String text(JsonNode p, String field) { return ApiJson.requireText(p, field); }
    private static int side(JsonNode p, String field, int fallback) {
        int v = p.path(field).asInt(fallback);
        if (v < 32 || v > MAX_PREVIEW_SIDE) throw ApiException.badRequest(field + " — от 32 до " + MAX_PREVIEW_SIDE);
        return v;
    }
    /** Called on the transport worker rendering document content from the detached model. */
    static <T, E extends Exception> T documentContent(UiText.Scoped<T, E> render) throws E {
        return UiText.withExportLanguage(settings().getSettings().getExportTextLanguage(), render);
    }

    private static SettingsManager settings() { return new SettingsManager(new SettingsStore()); }
    private static AppModel snapshot(AppModel model, JsonNode p) {
        String id = text(p, "sceneId");
        for (Project project : model.getWorkspace().getProjects()) for (Scene scene : project.getScenes()) {
            if (id.equals(scene.getId())) return model.snapshotForScene(scene);
        }
        throw ApiException.notFound("Нет сцены " + id);
    }
    private static AppModel snapshotForScreen(AppModel model, String id) {
        for (Project project : model.getWorkspace().getProjects()) for (Scene scene : project.getScenes()) {
            if (scene.getScreens().stream().anyMatch(s -> id.equals(s.getId()))
                    || scene.getProjectionSurfaces().stream().anyMatch(s -> id.equals(s.getId()))) return model.snapshotForScene(scene);
        }
        throw ApiException.notFound("Нет экрана " + id);
    }
    private static Screen screen(AppModel m, String id) {
        Screen screen = m.screenOrSurfaceById(m.getCurrentScene(), id);
        if (screen == null) throw ApiException.notFound("Нет экрана или плоскости " + id);
        return screen;
    }
    private static ContentCanvas canvas(AppModel m, JsonNode p) {
        String id = text(p, "canvasId");
        return m.getCurrentScene().getCanvases().stream().filter(c -> id.equals(c.getId())).findFirst()
                .orElseThrow(() -> ApiException.notFound("Нет канваса " + id));
    }
    private static MaskImage mask(AppModel m, Screen screen) {
        return MaskImage.screen(screen, m.typeOf(screen), m.getWorkspace(), PixelGridRenderer.GridRenderOptions.defaultForScreen(screen));
    }
    private static ApiImage image(BufferedImage image, int width, int height) throws Exception {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        ImageIO.write(image, "png", bytes);
        return new ApiImage("image/png", image.getWidth(), image.getHeight(), width, height,
                Base64.getEncoder().encodeToString(bytes.toByteArray()));
    }
    private static ApiImage screenImage(AppModel m, JsonNode p, int width, int height) throws Exception {
        Screen screen = screen(m, text(p, "screenId"));
        String mode = p.path("mode").asText("mask");
        if (mode.equals("mask")) {
            MaskImage mask = mask(m, screen);
            return image(mask.thumbnail(width, height), mask.width(), mask.height());
        }
        if (ProjectionSurfaces.isSurfaceTypeId(screen.getCabinetTypeId())) throw ApiException.badRequest("У проекционной плоскости нет расключения: mode=mask");
        CabinetType type = m.typeOf(screen);
        Dimension cell = SchemeRenderer.cellSize(type, 60);
        long sourceW = (long) screen.getCols() * cell.width + 48;
        long sourceH = (long) screen.getRows() * cell.height + 152;
        if (sourceW > 10_000_000 || sourceH > 10_000_000) throw ApiException.badRequest("Слишком большая сетка для превью");
        Dimension natural = SchemeRenderer.wiringImageSize(screen, type, mode.equals("power"), 60);
        sourceH = natural.height;
        if (sourceH > 10_000_000) throw ApiException.badRequest("Слишком большая сетка для превью");
        double scale = Math.min(1, Math.min((double) width / sourceW, (double) height / sourceH));
        Scene scene = m.getCurrentScene();
        BufferedImage image = SchemeRenderer.renderImage(screen, type, mode.equals("power"), 60, m.getWorkspace(),
                scene.getPowerChains(), scene.getSignalChains(), m.controllersInScene(scene), false, scale);
        return image(image, (int) sourceW, (int) sourceH);
    }
    private static BufferedImage schemaImage(AppModel m, JsonNode p, int width, int height) {
        SchemaSheet sheet = m.schemaSheetById(m.getCurrentScene(), text(p, "sheetId"));
        if (sheet == null) throw ApiException.notFound("Нет листа " + text(p, "sheetId"));
        m.selectSchemaSheet(sheet);
        SchemaCanvasPanel panel = new SchemaCanvasPanel(m, sheet.getMode(), settings());
        return panel.renderThumbnail(width, height, true);
    }
    private static void acknowledge(JsonNode p, String flag, String code, String message, List<String> warnings) {
        if (!p.path(flag).asBoolean(false)) throw new ApiException(409, code, message + "; для продолжения " + flag + "=true");
        warnings.add(message);
    }
    private static void checkCrop(AppModel m, ContentCanvas c, JsonNode p, List<String> warnings) {
        String report = CanvasFit.report(c, m.getCurrentScene(), m, false);
        if (report != null) acknowledge(p, "allowCrop", "canvas_overflow", report, warnings);
    }
    private static void checkMasks(List<MaskImage> masks) {
        long total = 0;
        for (MaskImage mask : masks) {
            total += (long) mask.width() * mask.height();
            if (MaskLimits.exceedsMax(mask.width(), mask.height()) || total > MAX_EXPORT_PIXELS) {
                throw new ApiException(413, "export_too_large", "Набор больше лимита API: 128 Мпикс, сторона до 30000 px");
            }
        }
    }
    private static Object preset(AppModel m, JsonNode p, Path root, String format) throws Exception {
        ContentCanvas c = canvas(m, p);
        Scene scene = m.getCurrentScene();
        List<String> warnings = new ArrayList<>();
        checkCrop(m, c, p, warnings);
        if (format.equals("resolume")) {
            MaskImage mask = MaskImage.canvas(c, scene, m, settings());
            checkMasks(List.of(mask));
            String xml = ResolumePresetExporter.buildXml(c, scene, m);
            return ApiExports.write(root, warnings, dir -> {
                Files.writeString(ApiExports.file(dir, "resolume.xml"), xml, StandardCharsets.UTF_8);
                mask.writePng(ApiExports.file(dir, "canvas.png").toFile());
            });
        }
        List<String> names = new ArrayList<>();
        List<MaskImage> masks = new ArrayList<>();
        LinkedHashSet<String> ids = new LinkedHashSet<>();
        c.getPlacements().forEach(pl -> ids.add(pl.getScreenId()));
        if (ids.size() > 256) throw ApiException.badRequest("Не более 256 экранов в пакете API");
        for (String id : ids) {
            Screen s = m.screenOrSurfaceById(scene, id);
            if (s == null) throw ApiException.notFound("Размещение ссылается на удалённый экран " + id);
            MaskImage mask = mask(m, s);
            names.add(AfterEffectsJsxWriter.maskFilename("scene", s, mask.width(), mask.height()));
            masks.add(mask);
        }
        names.add(AfterEffectsJsxWriter.gapMaskFilename("scene", c));
        masks.add(MaskImage.canvasGap(c, scene, m));
        names.add(AfterEffectsJsxWriter.overlayFilename("scene", c));
        masks.add(MaskImage.canvasOverlay(c, scene, m));
        checkMasks(masks);
        String jsx = AfterEffectsJsxWriter.buildJsx(c, scene, m, "scene");
        return ApiExports.write(root, warnings, dir -> {
            for (int i = 0; i < masks.size(); i++) masks.get(i).writePng(ApiExports.file(dir, names.get(i)).toFile());
            Files.writeString(ApiExports.file(dir, "composition.jsx"), jsx, StandardCharsets.UTF_8);
        });
    }
}
