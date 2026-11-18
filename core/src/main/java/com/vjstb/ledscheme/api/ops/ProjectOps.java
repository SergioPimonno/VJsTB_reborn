package com.vjstb.ledscheme.api.ops;

import com.fasterxml.jackson.databind.JsonNode;
import com.vjstb.ledscheme.api.ApiException;
import com.vjstb.ledscheme.api.ApiJson;
import com.vjstb.ledscheme.api.ApiOperation;
import com.vjstb.ledscheme.api.ApiRegistry;
import com.vjstb.ledscheme.api.ApiScope;
import com.vjstb.ledscheme.model.CabinetInstance;
import com.vjstb.ledscheme.model.CabinetType;
import com.vjstb.ledscheme.model.Project;
import com.vjstb.ledscheme.model.Scene;
import com.vjstb.ledscheme.model.Screen;
import com.vjstb.ledscheme.service.AppModel;
import com.vjstb.ledscheme.service.ScreenLogic;
import com.vjstb.ledscheme.service.ScreenStats;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Фаза 1: чтение структуры проектов (проекты → сцены → экраны) и выбор проекта/сцены. Все ответы — свои DTO, а не
 * модель: внешние клиенты не должны зависеть от внутренних полей v3.0.
 *
 * <p>Выбор сцены — обязательный шаг перед правками сцены (решение 2026-11-16: отмена {@code AppModel} снимает только
 * текущую сцену). {@code AppModel.selectScene/selectProject} очищают стек отмены пользователя, поэтому выбор той же
 * сцены — no-op, а описание операции предупреждает агента.
 */
public final class ProjectOps {

    private ProjectOps() {
    }

    public record ProjectInfo(String id, String name, int sceneCount, boolean current) {
    }

    public record SceneInfo(String id, String name, int screenCount, boolean current) {
    }

    public record ScreenSummary(String id, String name, String cabinetTypeId, String cabinetTypeName, int rows,
                                int cols, double posXMm, double posYMm, double widthMm, double heightMm,
                                int resolutionWidthPx, int resolutionHeightPx, int activeCabinets, double powerW,
                                double weightKg, String groupId) {
    }

    public record SceneDetails(String id, String name, String projectId, boolean current, List<ScreenSummary> screens,
                               int totalCabinets, double totalPowerW, double totalWeightKg,
                               Map<String, Integer> cabinetsByType, int powerChains, int signalChains,
                               int canvases, int schemaSheets, int schemaNodes, int projectionSurfaces,
                               int contentLayers, int contentMappings) {
    }

    public record Cell(int row, int col) {
    }

    /** Ячейка экрана целиком: скрыта ли, фаза, свой тип (если переопределён) и в каких цепочках стоит под каким
     *  номером звена (от 0) — чтобы ИИ видел результат правок поячеечно, а не только итоги. */
    public record CellInfo(String cabinetId, int row, int col, boolean hidden, int phase, String typeOverrideId,
                           String powerChainId, Integer powerLink, String signalChainId, Integer signalLink) {
    }

    public record ScreenDetails(ScreenSummary summary, String sceneId, List<Cell> hiddenCells, int controllers,
                                int receiverCards, int powerSupplies, int refreshRateHz, String notes,
                                List<CellInfo> cells) {
    }

    public static void register(ApiRegistry r) {
        r.register(ApiOperation.op("project.duplicate", ApiScope.WRITE).title("Полная копия проекта")
                .description("Копирует все сцены и разделы проекта с новыми внутренними id и перепривязкой связей. "
                        + "Ссылки на библиотеку и внешние медиафайлы сохраняются; сами файлы не копируются. "
                        + "Облачная привязка сбрасывается. Текущий проект/сцена/экран и история отмены не меняются. "
                        + "Создание копии не входит в сценовый Ctrl+Z. Ответ: id/name/sceneCount/current новой копии.")
                .params(ApiJson.object().string("projectId", "id исходного проекта", true)
                        .string("name", "Имя независимой копии, 1–200 символов", true).build()).ownUndo()
                .handler((ctx, p) -> {
                    Project copy = ctx.model().duplicateProject(project(ctx.model(), ApiJson.requireText(p, "projectId")),
                            ApiJson.requireText(p, "name"));
                    return new ProjectInfo(copy.getId(), copy.getName(), copy.getScenes().size(), false);
                }));
        r.register(ApiOperation.op("project.create", ApiScope.WRITE).title("Создать проект")
                .description("Создаёт пустой локальный проект. Не меняет выбор в окне; для работы вызовите project.select. "
                        + "Создание проекта не входит в сценовую историю отмены.")
                .params(ApiJson.object().string("name", "Имя проекта", true).build()).ownUndo()
                .handler((ctx, p) -> {
                    String name = ApiJson.requireText(p, "name").trim();
                    if (name.length() > 200) throw ApiException.badRequest("Имя проекта длиннее 200 символов");
                    Project project = ctx.model().addProject(name);
                    return new ProjectInfo(project.getId(), project.getName(), 0,
                            project == ctx.model().getCurrentProject());
                }));

        r.register(ApiOperation.op("project.list", ApiScope.READ)
                .title("Проекты")
                .description("Список проектов: id, имя, число сцен, открыт ли проект сейчас.")
                .handler((ctx, p) -> {
                    List<ProjectInfo> out = new ArrayList<>();
                    for (Project pr : ctx.model().getWorkspace().getProjects()) {
                        out.add(new ProjectInfo(pr.getId(), pr.getName(), pr.getScenes().size(),
                                pr == ctx.model().getCurrentProject()));
                    }
                    return out;
                }));

        r.register(ApiOperation.op("scene.list", ApiScope.READ)
                .title("Сцены")
                .description("Сцены проекта (по умолчанию — открытого сейчас): id, имя, число экранов, выбрана ли.")
                .params(ApiJson.object().string("projectId", "id проекта; не задан — текущий", false).build())
                .handler((ctx, p) -> {
                    String pid = ApiJson.optText(p, "projectId");
                    Project pr = pid == null ? ctx.model().getCurrentProject() : project(ctx.model(), pid);
                    if (pr == null) {
                        throw new ApiException(409, "invalid_state", "Проект не открыт — передайте projectId");
                    }
                    List<SceneInfo> out = new ArrayList<>();
                    for (Scene s : pr.getScenes()) {
                        out.add(new SceneInfo(s.getId(), s.getName(), s.getScreens().size(),
                                s == ctx.model().getCurrentScene()));
                    }
                    return out;
                }));

        r.register(ApiOperation.op("scene.get", ApiScope.READ)
                .title("Сцена")
                .description("Сводка сцены: экраны (тип кабинета, сетка, размер в мм, разрешение, мощность, вес, позиция), "
                        + "итоги по сцене, число кабинетов по типам, количество цепочек, канвасов, листов схем, "
                        + "проекционных плоскостей, слоёв контента и маппингов. Выбирать сцену не нужно.")
                .params(ApiJson.object().string("sceneId", "id сцены; не задан — текущая", false).build())
                .handler((ctx, p) -> sceneDetails(ctx.model(), sceneOrCurrent(ctx.model(), p))));

        r.register(ApiOperation.op("screen.get", ApiScope.READ)
                .title("Экран")
                .description("Экран целиком: сводка, скрытые ячейки (вырезы формы, строка/столбец от 0), число "
                        + "контроллеров, приёмных карт и блоков питания, частота, заметки и все ячейки: скрыта ли, фаза, "
                        + "свой тип кабинета, в какой цепочке питания/сигнала и каким по счёту звеном (от 0).")
                .params(ApiJson.object().string("screenId", "id экрана", true).build())
                .handler((ctx, p) -> screenDetails(ctx.model(), ApiJson.requireText(p, "screenId"))));

        r.register(ApiOperation.op("project.select", ApiScope.WRITE)
                .title("Открыть проект")
                .description("Открывает проект в приложении (у пользователя на экране тоже). ВНИМАНИЕ: сбрасывает стек "
                        + "отмены пользователя и выбор сцены. Уже открытый проект — ничего не делает.")
                .params(ApiJson.object().string("projectId", "id проекта", true).build())
                .ownUndo()
                .handler((ctx, p) -> {
                    Project pr = project(ctx.model(), ApiJson.requireText(p, "projectId"));
                    if (pr != ctx.model().getCurrentProject()) {
                        ctx.model().selectProject(pr);
                    }
                    return CoreOps.state(ctx.model(), ctx.runtime().revision());
                }));

        r.register(ApiOperation.op("scene.select", ApiScope.WRITE)
                .title("Выбрать сцену")
                .description("Делает сцену текущей (у пользователя на экране тоже; при необходимости открывает её проект). "
                        + "Обязательный шаг перед правками сцены: правки сцены принимают sceneId и работают только с "
                        + "текущей. ВНИМАНИЕ: смена сцены сбрасывает стек отмены пользователя; уже выбранная — ничего не делает.")
                .params(ApiJson.object().string("sceneId", "id сцены", true).build())
                .ownUndo()
                .handler((ctx, p) -> {
                    AppModel m = ctx.model();
                    Scene s = scene(m, ApiJson.requireText(p, "sceneId"));
                    if (s != m.getCurrentScene()) {
                        Project owner = projectOf(m, s);
                        if (owner != m.getCurrentProject()) {
                            m.selectProject(owner);
                        }
                        m.selectScene(s);
                    }
                    return CoreOps.state(m, ctx.runtime().revision());
                }));

        r.register(ApiOperation.op("library.cabinets", ApiScope.READ)
                .title("Кабинеты библиотеки")
                .description("Типы кабинетов (общая и личная библиотека): id, имя, компания, размер мм, разрешение, "
                        + "мощность Вт, вес кг. Поиск query — по подстроке имени/компании без учёта регистра.")
                .params(ApiJson.object().string("query", "подстрока имени или компании", false)
                        .integer("limit", "максимум записей (по умолчанию 50, не больше 500)", false).build())
                .handler((ctx, p) -> {
                    String q = lower(ApiJson.optText(p, "query"));
                    int limit = limit(p);
                    List<CabinetTypeInfo> out = new ArrayList<>();
                    for (CabinetType t : ctx.model().getCabinetTypes()) {
                        if (out.size() >= limit) {
                            break;
                        }
                        if (q == null || lower(t.getName()).contains(q) || lower(t.getCompany()).contains(q)) {
                            out.add(new CabinetTypeInfo(t.getId(), t.getName(), t.getCompany(), t.getWidthMm(),
                                    t.getHeightMm(), t.getResolutionWidth(), t.getResolutionHeight(),
                                    t.getPowerConsumptionW(), t.getWeightKg()));
                        }
                    }
                    return out;
                }));

        r.register(ApiOperation.op("library.equipment", ApiScope.READ)
                .title("Оборудование библиотеки")
                .description("Модели оборудования (контроллеры, медиасерверы, сеть, питание…): id, имя, компания, "
                        + "производитель, категория, режим схемы (POWER/SIGNAL). Поиск query — по имени/компании/производителю.")
                .params(ApiJson.object().string("query", "подстрока имени, компании или производителя", false)
                        .integer("limit", "максимум записей (по умолчанию 50, не больше 500)", false).build())
                .handler((ctx, p) -> {
                    String q = lower(ApiJson.optText(p, "query"));
                    int limit = limit(p);
                    List<EquipmentInfo> out = new ArrayList<>();
                    for (var e : ctx.model().getEquipmentPresets()) {
                        if (out.size() >= limit) {
                            break;
                        }
                        if (q == null || lower(e.getName()).contains(q) || lower(e.getCompany()).contains(q)
                                || lower(e.getVendor()).contains(q)) {
                            out.add(new EquipmentInfo(e.getId(), e.getName(), e.getCompany(), e.getVendor(),
                                    e.getCategory() == null ? null : e.getCategory().name(),
                                    e.getMode() == null ? null : e.getMode().name()));
                        }
                    }
                    return out;
                }));
    }

    public record CabinetTypeInfo(String id, String name, String company, double widthMm, double heightMm,
                                  int resolutionWidthPx, int resolutionHeightPx, double powerW, double weightKg) {
    }

    public record EquipmentInfo(String id, String name, String company, String vendor, String category, String mode) {
    }

    // ---- поиск ----

    static Project project(AppModel m, String id) {
        for (Project p : m.getWorkspace().getProjects()) {
            if (id.equals(p.getId())) {
                return p;
            }
        }
        throw ApiException.notFound("Нет проекта " + id);
    }

    static Scene scene(AppModel m, String id) {
        for (Project p : m.getWorkspace().getProjects()) {
            for (Scene s : p.getScenes()) {
                if (id.equals(s.getId())) {
                    return s;
                }
            }
        }
        throw ApiException.notFound("Нет сцены " + id);
    }

    static Project projectOf(AppModel m, Scene scene) {
        for (Project p : m.getWorkspace().getProjects()) {
            if (p.getScenes().contains(scene)) {
                return p;
            }
        }
        throw ApiException.notFound("Сцена вне проектов");
    }

    private static Scene sceneOrCurrent(AppModel m, JsonNode p) {
        String id = ApiJson.optText(p, "sceneId");
        if (id != null) {
            return scene(m, id);
        }
        if (m.getCurrentScene() == null) {
            throw new ApiException(409, "invalid_state", "Сцена не выбрана — передайте sceneId");
        }
        return m.getCurrentScene();
    }

    record Located(Scene scene, Screen screen) {
    }

    static Located screen(AppModel m, String id) {
        for (Project p : m.getWorkspace().getProjects()) {
            for (Scene s : p.getScenes()) {
                for (Screen sc : s.getScreens()) {
                    if (id.equals(sc.getId())) {
                        return new Located(s, sc);
                    }
                }
            }
        }
        throw ApiException.notFound("Нет экрана " + id);
    }

    // ---- DTO ----

    static ScreenSummary summary(AppModel m, Screen s) {
        CabinetType t = m.typeOf(s);
        ScreenStats st = ScreenLogic.stats(s, t, m.getWorkspace());
        return new ScreenSummary(s.getId(), s.getName(), s.getCabinetTypeId(), t == null ? null : t.getName(),
                s.getRows(), s.getCols(), s.getPosXMm(), s.getPosYMm(), st.physicalWidthMm(), st.physicalHeightMm(),
                st.resolutionWidthPx(), st.resolutionHeightPx(), st.activeCabinetCount(), st.totalPowerW(),
                st.totalWeightKg(), s.getGroupId());
    }

    static SceneDetails sceneDetails(AppModel m, Scene s) {
        List<ScreenSummary> screens = new ArrayList<>();
        for (Screen sc : s.getScreens()) {
            screens.add(summary(m, sc));
        }
        var stats = ScreenLogic.sceneStats(s, m.getWorkspace());
        Map<String, Integer> byType = new java.util.LinkedHashMap<>();
        stats.cabinetCountByType().forEach((type, n) -> byType.put(type.getName(), n));
        return new SceneDetails(s.getId(), s.getName(), projectOf(m, s).getId(), s == m.getCurrentScene(), screens,
                stats.totalCabinetCount(), stats.totalPowerW(), stats.totalWeightKg(), byType,
                s.getPowerChains().size(), s.getSignalChains().size(), s.getCanvases().size(),
                s.getSchemaSheets().size(), s.getSchemaNodes().size(), s.getProjectionSurfaces().size(),
                s.getContentLayers().size(), s.getContentMappings().size());
    }

    static ScreenDetails screenDetails(AppModel m, String screenId) {
        Located loc = screen(m, screenId);
        Screen s = loc.screen();
        Map<String, Object[]> power = new java.util.HashMap<>();
        for (var ch : loc.scene().getPowerChains()) {
            for (int i = 0; i < ch.getCabinetInstanceIds().size(); i++) {
                power.put(ch.getCabinetInstanceIds().get(i), new Object[]{ch.getId(), i});
            }
        }
        Map<String, Object[]> signal = new java.util.HashMap<>();
        for (var ch : loc.scene().getSignalChains()) {
            for (int i = 0; i < ch.getCabinetInstanceIds().size(); i++) {
                signal.put(ch.getCabinetInstanceIds().get(i), new Object[]{ch.getId(), i});
            }
        }
        List<Cell> hidden = new ArrayList<>();
        List<CellInfo> cells = new ArrayList<>();
        for (CabinetInstance c : s.getCabinets()) {
            if (c.isHidden()) {
                hidden.add(new Cell(c.getRowIndex(), c.getColIndex()));
            }
            Object[] pw = power.get(c.getId());
            Object[] sg = signal.get(c.getId());
            cells.add(new CellInfo(c.getId(), c.getRowIndex(), c.getColIndex(), c.isHidden(), c.getPhase(),
                    c.getCabinetTypeId(), pw == null ? null : (String) pw[0], pw == null ? null : (Integer) pw[1],
                    sg == null ? null : (String) sg[0], sg == null ? null : (Integer) sg[1]));
        }
        return new ScreenDetails(summary(m, s), loc.scene().getId(), hidden, s.getControllers().size(),
                s.getReceiverCards().size(), s.getPowerSupplies().size(), s.getRefreshRateHz(), s.getNotes(), cells);
    }

    private static String lower(String s) {
        return s == null ? "" : s.toLowerCase(Locale.ROOT);
    }

    private static int limit(JsonNode p) {
        int l = p.has("limit") ? p.get("limit").asInt(50) : 50;
        return Math.max(1, Math.min(500, l));
    }
}
