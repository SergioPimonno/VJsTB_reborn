package com.vjstb.ledscheme.api.ops;

import com.fasterxml.jackson.databind.JsonNode;
import com.vjstb.ledscheme.api.ApiException;
import com.vjstb.ledscheme.api.ApiJson;
import com.vjstb.ledscheme.api.ApiOperation;
import com.vjstb.ledscheme.api.ApiRegistry;
import com.vjstb.ledscheme.api.ApiScope;
import com.vjstb.ledscheme.model.CabinetInstance;
import com.vjstb.ledscheme.model.ControllerInstance;
import com.vjstb.ledscheme.model.PowerChain;
import com.vjstb.ledscheme.model.Scene;
import com.vjstb.ledscheme.model.Screen;
import com.vjstb.ledscheme.model.SignalChain;
import com.vjstb.ledscheme.service.AppModel;
import com.vjstb.ledscheme.service.ScreenModules;
import com.vjstb.ledscheme.service.ChainUnits;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * Контроллеры и автоматическая раскладка цепочек. В самом приложении цепочки прокладываются вручную (кликами по
 * кабинетам); здесь — обход видимых кабинетов экрана «змейкой» от заданного угла и нарезка на цепочки по ёмкости:
 * питание — по номиналу разъёма кабинета ({@code AppModel.powerChainLoadStatus}), сигнал — по пропускной способности
 * порта контроллера ({@code signalChainPortCapacityPixels}). Это те же расчёты, что подсвечивают перегруз в окне, поэтому
 * собранная здесь цепочка в окне не окажется перегруженной. Модульные экраны используют карты/БП как звенья,
 * обычные кабинеты смешанного экрана остаются самостоятельными звеньями.
 */
public final class ChainOps {

    private ChainOps() {
    }

    public record ControllerInfo(String id, String label, String presetId, String screenId, List<Integer> ports,
                                 double portBandwidthMbps, List<Integer> portsWithChains) {
    }

    public static void register(ApiRegistry r) {
        r.register(ApiOperation.op("controller.list", ApiScope.READ)
                .title("Контроллеры")
                .description("Контроллеры сцены: id, подпись, модель (presetId), экран, на котором хранится, сквозные "
                        + "номера портов сцены, пропускная способность порта Мбит/с, порты, на которых уже есть цепочки.")
                .params(ApiJson.object().string("sceneId", "id сцены; не задан — текущая", false).build())
                .handler((ctx, p) -> {
                    String id = ApiJson.optText(p, "sceneId");
                    Scene s = id != null ? ProjectOps.scene(ctx.model(), id) : current(ctx.model());
                    return controllers(ctx.model(), s);
                }));

        r.register(ApiOperation.op("controller.add", ApiScope.WRITE)
                .title("Добавить контроллер")
                .description("Добавляет контроллер-модель из библиотеки (library.equipment, категория CONTROLLER) на "
                        + "экран текущей сцены. cardOrder — шаблоны из controller.assembly в физическом порядке, "
                        + "повтор id добавляет ещё одну карту; без параметра — все шаблоны модели/серии. "
                        + "Порты получают сквозные номера сцены (порты "
                        + "контроллеров следующих экранов сдвигаются). Отменяется Ctrl+Z. Возвращает контроллер.")
                .params(ApiJson.object()
                        .string("sceneId", "id текущей сцены (предохранитель)", true)
                        .string("screenId", "экран, к которому относится контроллер", true)
                        .string("presetId", "id модели контроллера", true)
                        .array("cardOrder", "Комплектация по шаблонам карт", false, ScreenEngineeringOps.stringItem()).build())
                .sceneGuard()
                .undoScreens((ctx, p) -> new ArrayList<>(ctx.model().getCurrentScene().getScreens()))
                .handler((ctx, p) -> {
                    AppModel m = ctx.model();
                    Screen s = screenInCurrent(m, p);
                    var preset = ControllerOps.preset(m, p);
                    ControllerInstance ci = m.addControllerToScreen(s, preset.getId(), ControllerOps.cardOrder(m, p, preset));
                    for (ControllerInfo info : controllers(m, m.getCurrentScene())) {
                        if (info.id().equals(ci.getId())) {
                            return info;
                        }
                    }
                    return null;
                }));

        r.register(ApiOperation.op("chains.auto", ApiScope.WRITE)
                .title("Автоцепочки")
                .description("Раскладывает цепочки питания или сигнала по видимым кабинетам экрана: обход от угла start "
                        + "по рядам (rows) или столбцам (cols), змейкой (snake, по умолчанию да); новая цепочка начинается, "
                        + "когда следующий кабинет перегрузил бы текущую (питание — номинал разъёма кабинета, сигнал — "
                        + "ёмкость порта контроллера) или достигнут maxCabinets. Питание — фазы по кругу из phases "
                        + "(по умолчанию 1,2,3). Сигнал — порты из ports (по умолчанию свободные порты сцены по порядку; "
                        + "нужен контроллер — controller.add). replace=true сначала удаляет цепочки этого режима, "
                        + "проходящие через экран (целиком, даже если они заходят на соседние); иначе кабинеты, уже "
                        + "стоящие в цепочках, пропускаются. Выбор экрана в окне сохраняется. Отменяется одним Ctrl+Z. "
                        + "Модульные экраны: сигнал — карты, питание — БП; maxCabinets ограничивает число звеньев. "
                        + "Порядок — по первому модулю звена в выбранном обходе. Возвращает созданные цепочки с нагрузкой.")
                .params(ApiJson.object()
                        .string("sceneId", "id текущей сцены (предохранитель)", true)
                        .string("screenId", "id экрана", true)
                        .enumString("mode", "power — питание, signal — сигнал", true, "power", "signal")
                        .enumString("start", "угол начала (по умолчанию TL — левый верхний)", false, "TL", "TR", "BL", "BR")
                        .enumString("direction", "обход по рядам или по столбцам (по умолчанию rows)", false, "rows", "cols")
                        .bool("snake", "змейка: соседние ряды в противоположные стороны (по умолчанию true)", false)
                        .integer("maxCabinets", "не больше кабинетов в цепочке (обязательно, если ёмкость неизвестна)", false)
                        .array("phases", "фазы питания по кругу (1–3)", false, intItem())
                        .array("ports", "сквозные номера портов сигнала по порядку", false, intItem())
                        .bool("replace", "удалить существующие цепочки этого режима на экране", false)
                        .build())
                .sceneGuard()
                .undoScreens((ctx, p) -> new ArrayList<>(ctx.model().getCurrentScene().getScreens()))
                .prepare((ctx, p) -> {
                    Screen s = screenInCurrent(ctx.model(), p);
                    if (ctx.model().getCurrentScreen() != s) {
                        ctx.model().selectScreen(s); // addPowerChain/addSignalChain работают с выбранным экраном
                    }
                    return null;
                })
                .handler(ChainOps::autoChains));

        r.register(ApiOperation.op("chains.clear", ApiScope.WRITE)
                .title("Удалить цепочки экрана")
                .description("Удаляет цепочки питания или сигнала, проходящие через экран (целиком, даже если заходят на "
                        + "соседние экраны). Отменяется Ctrl+Z. Возвращает число удалённых.")
                .params(ApiJson.object()
                        .string("sceneId", "id текущей сцены (предохранитель)", true)
                        .string("screenId", "id экрана", true)
                        .enumString("mode", "power или signal", true, "power", "signal").build())
                .sceneGuard()
                .undoScreens((ctx, p) -> new ArrayList<>(ctx.model().getCurrentScene().getScreens()))
                .handler((ctx, p) -> clear(ctx.model(), screenInCurrent(ctx.model(), p), power(p))));
    }

    // ---- автоцепочки ----

    private static Object autoChains(com.vjstb.ledscheme.api.ApiContext ctx, JsonNode p) {
        AppModel m = ctx.model();
        Scene scene = m.getCurrentScene();
        Screen screen = screenInCurrent(m, p);
        boolean power = power(p);
        if (p.path("replace").asBoolean(false)) {
            clear(m, screen, power);
        }
        Integer max = p.has("maxCabinets") ? p.get("maxCabinets").asInt() : null;
        if (max != null && max < 1) {
            throw ApiException.badRequest("maxCabinets — не меньше 1");
        }
        Set<String> taken = new HashSet<>();
        if (power) {
            scene.getPowerChains().forEach(c -> taken.addAll(c.getCabinetInstanceIds()));
        } else {
            scene.getSignalChains().forEach(c -> taken.addAll(c.getCabinetInstanceIds()));
        }
        var byCabinet = new java.util.HashMap<String,String>();
        for (var unit : ChainUnits.of(screen,m.getWorkspace()).units(power?ChainUnits.Mode.POWER:ChainUnits.Mode.SIGNAL))
            for (var cabinet : unit.cabinets()) byCabinet.put(cabinet.getId(),unit.id());
        var uniqueOrder = new java.util.LinkedHashSet<String>();
        for (CabinetInstance c : ordered(screen, text(p,"start","TL"), text(p,"direction","rows"),p.path("snake").asBoolean(true))) {
            String id=byCabinet.get(c.getId());if(id!=null&&!taken.contains(id))uniqueOrder.add(id);
        }
        List<String> order = new ArrayList<>(uniqueOrder);
        if (order.isEmpty()) {
            throw new ApiException(409, "invalid_state", "На экране нет свободных видимых кабинетов для цепочек");
        }
        List<Integer> phases = ints(p, "phases", List.of(1, 2, 3));
        List<Integer> ports = power ? List.of() : ints(p, "ports", freePorts(m, scene, screen));
        if (!power && ports.isEmpty()) {
            throw new ApiException(409, "invalid_state", "Нет свободных портов: добавьте контроллер (controller.add) "
                    + "или передайте ports");
        }

        if (phases.stream().anyMatch(phase -> phase < 1 || phase > 3)) {
            throw ApiException.badRequest("Фазы должны быть от 1 до 3");
        }
        if (!power) {
            if (new HashSet<>(ports).size() != ports.size() || ports.stream().anyMatch(port -> port < 1)) {
                throw ApiException.badRequest("Порты должны быть положительными и не повторяться");
            }
            Set<Integer> busy = new HashSet<>();
            scene.getSignalChains().stream().filter(c -> !c.getCabinetInstanceIds().isEmpty())
                    .forEach(c -> busy.add(c.getPortNumber()));
            for (int port : ports) {
                var controller = m.controllerForPort(screen, port);
                if (controller != null && !controller.isEffectivePortEthernet(port - m.portOffsetOf(scene, controller))) {
                    throw ApiException.badRequest("Порт " + port + " не Ethernet и не подходит для сигнальной цепочки");
                }
                if (busy.contains(port) || m.isPortReservedAsBackup(screen, port)) {
                    throw new ApiException(409, "port_busy", "Порт " + port + " занят или зарезервирован");
                }
            }
        }

        Set<String> before = chainIds(scene, power);
        List<String> current = new ArrayList<>();
        int chainIndex = 0;
        for (String id : order) {
            List<String> trial = new ArrayList<>(current);
            trial.add(id);
            int phaseOrPort = power ? phases.get(chainIndex % phases.size()) : port(ports, chainIndex);
            boolean full = !current.isEmpty() && ((max != null && trial.size() > max)
                    || overloaded(m, scene, power, trial, phaseOrPort, max));
            if (full) {
                commit(m, power, current, phases, ports, chainIndex++);
                current = new ArrayList<>();
                phaseOrPort = power ? phases.get(chainIndex % phases.size()) : port(ports, chainIndex);
            }
            if (current.isEmpty()) {
                if (max == null) requireKnownCapacity(m, scene, power, List.of(id), phaseOrPort);
                if (overloaded(m, scene, power, List.of(id), phaseOrPort, max)) {
                    throw new ApiException(409, "cabinet_overload", "Один кабинет превышает ёмкость линии/порта");
                }
            }
            current.add(id);
        }
        commit(m, power, current, phases, ports, chainIndex);

        List<CalcOps.ChainLoad> created = new ArrayList<>();
        for (CalcOps.ChainLoad c : CalcOps.chains(m, scene)) {
            if (c.kind().equals(power ? "power" : "signal") && !before.contains(c.id())) {
                created.add(c);
            }
        }
        return created;
    }

    private static void commit(AppModel m, boolean power, List<String> ids, List<Integer> phases, List<Integer> ports,
                               int index) {
        if (power) {
            m.addPowerChain(phases.get(index % phases.size()), ids);
        } else {
            m.addSignalChain(port(ports, index), false, ids);
        }
    }

    private static int port(List<Integer> ports, int index) {
        if (index >= ports.size()) {
            throw new ApiException(409, "not_enough_ports", "Не хватает портов: нужно больше " + ports.size()
                    + " — добавьте контроллер или передайте ports");
        }
        return ports.get(index);
    }

    private static boolean overloaded(AppModel m, Scene scene, boolean power, List<String> ids, int phaseOrPort,
                                      Integer max) {
        if (power) {
            AppModel.ChainLoadStatus st = m.powerChainLoadStatus(scene, new PowerChain(phaseOrPort, ids));
            return st.capacityKnown() && st.loadWatts() > st.capacityWatts();
        }
        SignalChain c = new SignalChain(phaseOrPort, false, ids);
        int cap = m.signalChainPortCapacityPixels(scene, c);
        return cap > 0 && m.signalChainPixelLoad(scene, c) > cap;
    }

    private static void requireKnownCapacity(AppModel m, Scene scene, boolean power, List<String> ids, int port) {
        boolean known = power
                ? m.powerChainLoadStatus(scene, new PowerChain(1, ids)).capacityKnown()
                : m.signalChainPortCapacityPixels(scene, new SignalChain(port, false, ids)) > 0;
        if (!known) {
            throw ApiException.badRequest(power
                    ? "У типа кабинета не задан разъём питания — ёмкость линии неизвестна; передайте maxCabinets"
                    : "Порт " + port + " не принадлежит контроллеру — ёмкость неизвестна; добавьте контроллер или "
                    + "передайте maxCabinets");
        }
    }

    /** Кабинеты экрана в порядке обхода: {@code start} — угол TL/TR/BL/BR, {@code direction} — rows/cols. */
    public static List<CabinetInstance> ordered(Screen s, String start, String direction, boolean snake) {
        boolean byRows = !"cols".equalsIgnoreCase(direction);
        String st = start.toUpperCase(Locale.ROOT);
        boolean fromBottom = st.startsWith("B");
        boolean fromRight = st.endsWith("R");
        int outerCount = byRows ? s.getRows() : s.getCols();
        List<CabinetInstance> out = new ArrayList<>();
        for (int i = 0; i < outerCount; i++) {
            int outer = byRows ? (fromBottom ? s.getRows() - 1 - i : i) : (fromRight ? s.getCols() - 1 - i : i);
            boolean reverse = (byRows ? fromRight : fromBottom) ^ (snake && i % 2 == 1);
            List<CabinetInstance> line = new ArrayList<>();
            for (CabinetInstance c : s.getCabinets()) {
                if ((byRows ? c.getRowIndex() : c.getColIndex()) == outer) {
                    line.add(c);
                }
            }
            Comparator<CabinetInstance> cmp = Comparator.comparingInt(byRows ? CabinetInstance::getColIndex
                    : CabinetInstance::getRowIndex);
            line.sort(reverse ? cmp.reversed() : cmp);
            out.addAll(line);
        }
        return out;
    }

    private static List<Integer> freePorts(AppModel m, Scene scene, Screen screen) {
        Set<Integer> used = new HashSet<>();
        for (SignalChain c : scene.getSignalChains()) {
            if (c.getPortNumber() != null && !c.getCabinetInstanceIds().isEmpty()) {
                used.add(c.getPortNumber());
            }
        }
        List<Integer> out = new ArrayList<>();
        int offset = 0;
        for (ControllerInstance ci : m.controllersInScene(scene)) {
            for (int local = 1; local <= ci.effectivePortCount(); local++) {
                int port = offset + local;
                if (ci.isEffectivePortEthernet(local) && !used.contains(port) && !m.isPortReservedAsBackup(screen, port)) {
                    out.add(port);
                }
            }
            offset += ci.effectivePortCount();
        }
        return out;
    }

    private static int clear(AppModel m, Screen screen, boolean power) {
        Set<String> cabs = new HashSet<>();
        screen.getCabinets().forEach(c -> cabs.add(c.getId()));
        if (power) screen.getPowerSupplies().forEach(c -> cabs.add(c.getId()));
        else screen.getReceiverCards().forEach(c -> cabs.add(c.getId()));
        Scene scene = m.getCurrentScene();
        List<String> drop = new ArrayList<>();
        if (power) {
            for (PowerChain c : scene.getPowerChains()) {
                if (c.getCabinetInstanceIds().stream().anyMatch(cabs::contains)) {
                    drop.add(c.getId());
                }
            }
            drop.forEach(m::deletePowerChain);
        } else {
            for (SignalChain c : scene.getSignalChains()) {
                if (c.getCabinetInstanceIds().stream().anyMatch(cabs::contains)) {
                    drop.add(c.getId());
                }
            }
            drop.forEach(m::deleteSignalChain);
        }
        return drop.size();
    }

    // ---- вспомогательное ----

    static List<ControllerInfo> controllers(AppModel m, Scene scene) {
        Set<Integer> withChains = new HashSet<>();
        for (SignalChain c : scene.getSignalChains()) {
            if (c.getPortNumber() != null && !c.getCabinetInstanceIds().isEmpty()) {
                withChains.add(c.getPortNumber());
            }
        }
        List<ControllerInfo> out = new ArrayList<>();
        int offset = 0;
        for (Screen s : scene.getScreens()) {
            for (ControllerInstance ci : s.getControllers()) {
                List<Integer> ports = new ArrayList<>();
                List<Integer> busy = new ArrayList<>();
                for (int i = 1; i <= ci.effectivePortCount(); i++) {
                    ports.add(offset + i);
                    if (withChains.contains(offset + i)) {
                        busy.add(offset + i);
                    }
                }
                offset += ci.effectivePortCount();
                out.add(new ControllerInfo(ci.getId(), ci.getLabel(), ci.getControllerTypeId(), s.getId(), ports,
                        ci.getPortBandwidthMbps(), busy));
            }
        }
        return out;
    }

    private static Set<String> chainIds(Scene scene, boolean power) {
        Set<String> ids = new HashSet<>();
        if (power) {
            scene.getPowerChains().forEach(c -> ids.add(c.getId()));
        } else {
            scene.getSignalChains().forEach(c -> ids.add(c.getId()));
        }
        return ids;
    }

    private static Scene current(AppModel m) {
        if (m.getCurrentScene() == null) {
            throw new ApiException(409, "invalid_state", "Сцена не выбрана — передайте sceneId");
        }
        return m.getCurrentScene();
    }

    static Screen screenInCurrent(AppModel m, JsonNode p) {
        String id = ApiJson.requireText(p, "screenId");
        for (Screen s : m.getCurrentScene().getScreens()) {
            if (id.equals(s.getId())) {
                return s;
            }
        }
        throw ApiException.notFound("В текущей сцене нет экрана " + id);
    }

    private static boolean power(JsonNode p) {
        String mode = ApiJson.requireText(p, "mode");
        if (!mode.equals("power") && !mode.equals("signal")) {
            throw ApiException.badRequest("mode — power или signal");
        }
        return mode.equals("power");
    }

    private static String text(JsonNode p, String field, String def) {
        String v = ApiJson.optText(p, field);
        return v == null ? def : v;
    }

    private static List<Integer> ints(JsonNode p, String field, List<Integer> def) {
        JsonNode n = p.get(field);
        if (n == null || !n.isArray() || n.isEmpty()) {
            return def;
        }
        List<Integer> out = new ArrayList<>();
        for (JsonNode x : n) {
            out.add(x.asInt());
        }
        return out;
    }

    private static com.fasterxml.jackson.databind.node.ObjectNode intItem() {
        com.fasterxml.jackson.databind.node.ObjectNode n = ApiJson.MAPPER.createObjectNode();
        n.put("type", "integer");
        return n;
    }
}
