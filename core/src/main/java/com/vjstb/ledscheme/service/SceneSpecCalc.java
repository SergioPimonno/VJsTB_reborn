package com.vjstb.ledscheme.service;

import static com.vjstb.ledscheme.i18n.SpecificationText.specText;

import static com.vjstb.ledscheme.i18n.ModelMessages.modelMessage;

import com.vjstb.ledscheme.model.CabinetInstance;
import com.vjstb.ledscheme.model.CabinetType;
import com.vjstb.ledscheme.model.CableLengthProfile;
import com.vjstb.ledscheme.model.Scene;
import com.vjstb.ledscheme.model.SchemaEdge;
import com.vjstb.ledscheme.model.SchemaMode;
import com.vjstb.ledscheme.model.SchemaNode;
import com.vjstb.ledscheme.model.SchemaNodeType;
import com.vjstb.ledscheme.model.SchemaSheet;
import com.vjstb.ledscheme.model.Screen;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.BiFunction;
import java.util.function.Function;

/**
 * Агрегация спецификации ОДНОЙ СЦЕНЫ по её схемам — без POI, чтобы считать и
 * тестировать отдельно от {@code ui.stage.OutputStagePanel} (там остаётся только
 * раскладка готовых строк по листам .xlsx).
 *
 * <p>Запрос пользователя 2026-09-30 (docs/masks-and-schema-sheets/PLAN.md, пункт 8,
 * решения D1 и D6): на сцене может быть несколько блок-схем питания и сигнала
 * ({@link SchemaSheet}), а спецификация раньше была одним файлом на ВЕСЬ проект и
 * складывала все узлы/связи всех сцен в одну колонку «Кол-во». Теперь:
 * <ul>
 * <li>(D6) спецификация строится на каждую сцену отдельно — сюда вообще не попадают
 * экраны, узлы и связи других сцен (вызывающая сторона передаёт одну сцену);</li>
 * <li>(D1) внутри сцены КАЖДАЯ схема считается отдельно: одна и та же позиция в
 * разных схемах пишется в одну строку, а числа — в разные колонки, подписанные
 * названиями схем. Какие блоки разных схем «общие» (один и тот же физический щит
 * нарисован дважды) узнать нельзя, поэтому колонки «Итого» нет намеренно — сумма
 * вводила бы в заблуждение.</li>
 * </ul>
 *
 * <p>Все результаты индексируются порядком {@link #columns}: сначала схемы
 * питания, затем сигнала, внутри режима — по {@link SchemaSheet#getOrderIndex()}.
 * Массив {@code counts[i]} строки — число для {@code i}-й колонки; {@code 0}
 * означает «позиции нет в этой схеме» (ячейка остаётся пустой — настоящих нулевых
 * количеств в спецификации не бывает).
 */
public final class SceneSpecCalc {

    private SceneSpecCalc() {
    }

    /** Содержимое одной схемы сцены: узлы и связи листа в порядке колонок. */
    public record SheetData(String sheetId, SchemaMode mode, String name, List<SchemaNode> nodes,
            List<SchemaEdge> edges) {
    }

    /** Колонка спецификации — по одной на схему сцены. {@code title} — заголовок с
     *  уже разведёнными совпадениями имён (см. {@link #columns}). */
    public record Column(String sheetId, SchemaMode mode, String title) {
    }

    /** Строка оборудования: ключ (режим, тип узла, подпись) + количество по колонкам. */
    public record EquipmentRow(String modeLabel, String typeLabel, String label, int[] counts) {
    }

    /** Строка листа «Коммутация — сводная»: {@code lengthM == null} — куска нет (не
     *  зарегистрированный тип провода или пустой каталог), {@code note} — пояснение. */
    public record WirePurchaseRow(String modeLabel, WireType type, Double lengthM, int[] counts, String note,
                                  boolean missingLength) {
        public WirePurchaseRow(String modeLabel, String wireType, Double lengthM, int[] counts, String note) {
            this(modeLabel, new WireType(null, wireType, null), lengthM, counts, note, false);
        }

        public String wireType() { return type.label(); }
    }

    /** Строка листа «Коммутация — сплайсовка»: {@code lineCounts} линий требуемой длины
     *  {@code rawLengthM}, собранных комплектом {@code kit}, по колонкам. */
    public record WireSpliceRow(String modeLabel, String wireType, double rawLengthM, int[] lineCounts, String kit) {
    }

    /** Итог по типу провода для листа «Общий список»: число линий и их суммарный метраж
     *  по колонкам; {@code unit} — готовая подпись единицы. */
    public record WireTotalRow(String modeLabel, WireType type, int[] lineCounts, double[] lengthsM, String unit) {
        public WireTotalRow(String modeLabel, String wireType, int[] lineCounts, double[] lengthsM, String unit) {
            this(modeLabel, new WireType(null, wireType, null), lineCounts, lengthsM, unit);
        }

        public String wireType() { return type.label(); }
    }

    /** Строка «Коммутация» листа «Общий список»: наименование уже включает длину куска
     *  («Питание: CEE 32A — 10 м»), {@code counts} — число кусков по колонкам. */
    public record WireSpecRow(String modeLabel, String label, int[] counts, String unit) {
    }

    /** Результат разбора связей: оба листа коммутации и число связей без
     *  структурированной подписи (не учтены в подсчёте). */
    public record Wiring(List<WirePurchaseRow> purchase, List<WireSpliceRow> splices, int uncountedEdges) {
    }

    /** A named library cable and an unnamed line of the same displayed color are distinct items. */
    public record WireType(SchemaMode mode, String name, Integer color) {
        public WireType {
            if (color != null) color = color & 0xFFFFFF;
        }

        // Rows constructed with the original public constructor only have per-sheet counts.
        // Recover their mode from the sheet itself, independently of the supplied display label.
        private WireType inSheets(List<SheetData> sheets, int[] counts) {
            if (mode != null) return this;
            for (int col = 0; col < Math.min(counts.length, sheets.size()); col++) {
                if (counts[col] > 0) return new WireType(sheets.get(col).mode(), name, color);
            }
            return this;
        }

        String label() { return name == null ? unknownTypeLabel(color) : name; }
    }

    /** Тип провода для связи без подписи: «неизвестный тип, цвет красный (#E00000)»;
     *  {@code rgb == null} — линия нарисована цветом пресета по умолчанию (его RGB зависит от
     *  темы, поэтому в спецификацию не выносится). */
    static String unknownTypeLabel(Integer rgb) {
        return rgb == null ? modelMessage("wire.defaultColor")
                : modelMessage("wire.unknownColor", colorName(rgb), String.format("%06X", rgb & 0xFFFFFF));
    }

    /** Грубое русское название цвета по тону/насыщенности — чтобы в Excel было читаемо
     *  без расшифровки hex. */
    static String colorName(int rgb) {
        int r = (rgb >> 16) & 0xFF;
        int g = (rgb >> 8) & 0xFF;
        int b = rgb & 0xFF;
        float[] hsb = java.awt.Color.RGBtoHSB(r, g, b, null);
        if (hsb[2] < 0.2f) {
            return modelMessage("color.black");
        }
        if (hsb[1] < 0.15f) {
            return hsb[2] > 0.85f ? modelMessage("color.white") : modelMessage("color.gray");
        }
        float h = hsb[0] * 360f;
        if (h < 15 || h >= 345) {
            return modelMessage("color.red");
        }
        if (h < 40) {
            return hsb[2] < 0.7f ? modelMessage("color.brown") : modelMessage("color.orange");
        }
        if (h < 70) {
            return modelMessage("color.yellow");
        }
        if (h < 170) {
            return modelMessage("color.green");
        }
        if (h < 200) {
            return modelMessage("color.cyan");
        }
        if (h < 260) {
            return modelMessage("color.blue");
        }
        if (h < 290) {
            return modelMessage("color.purple");
        }
        return modelMessage("color.pink");
    }

    /** Подпись режима в первой колонке листов спецификации. */
    public static String modeLabel(SchemaMode mode) {
        return mode == SchemaMode.POWER ? modelMessage("wire.mode.power") : modelMessage("wire.mode.signal");
    }

    // ---- сбор данных сцены ----

    /** Схемы сцены с их узлами и связями в порядке колонок (питание, затем сигнал;
     *  внутри режима по порядку листов). Только ЭТА сцена — спецификация сцены не
     *  видит узлы/связи других сцен (решение D6). Каждая схема содержит узлы только
     *  своего листа (в разных схемах одни и те же id гнёзд не пересекаются, см.
     *  {@link AppModel#schemaNodesOfSheet}). */
    public static List<SheetData> sheetsOf(AppModel model, Scene scene) {
        List<SheetData> result = new ArrayList<>();
        for (SchemaMode mode : new SchemaMode[]{SchemaMode.POWER, SchemaMode.SIGNAL}) {
            for (SchemaSheet sheet : model.schemaSheets(scene, mode)) {
                result.add(new SheetData(sheet.getId(), mode, sheet.getName(),
                        model.schemaNodesOfSheet(scene, sheet.getId()),
                        model.schemaEdgesOfSheet(scene, sheet.getId())));
            }
        }
        return result;
    }

    /** Кабинеты СЦЕНЫ по эффективному типу (тип экрана или переопределение кабинета),
     *  скрытые не считаются — раньше это был цикл по всем сценам проекта в
     *  {@code OutputStagePanel}. */
    public static Map<CabinetType, Integer> cabinetCounts(AppModel model, Scene scene) {
        Map<CabinetType, Integer> cabinets = new LinkedHashMap<>();
        for (Screen scr : scene.getScreens()) {
            CabinetType defaultType = model.typeOf(scr);
            for (CabinetInstance c : scr.getCabinets()) {
                if (c.isHidden()) {
                    continue;
                }
                CabinetType effective = defaultType;
                if (c.getCabinetTypeId() != null) {
                    CabinetType override = model.getWorkspace().cabinetTypeById(c.getCabinetTypeId());
                    if (override != null) {
                        effective = override;
                    }
                }
                if (effective != null) {
                    cabinets.merge(effective, 1, Integer::sum);
                }
            }
        }
        return cabinets;
    }

    // ---- колонки ----

    /** Колонки по схемам в порядке {@code sheets}. Если имя схемы питания совпало с
     *  именем схемы сигнала (без учёта регистра и пробелов по краям), обоим
     *  заголовкам добавляется « (питание)»/« (сигнал)» — иначе в таблице две
     *  одинаковые колонки и не понять, где что. Пустое имя заменяется на «Схема
     *  питания»/«Схема сигнала». */
    public static List<Column> columns(List<SheetData> sheets) {
        List<String> base = new ArrayList<>();
        for (SheetData s : sheets) {
            String name = s.name() == null ? "" : s.name().trim();
            base.add(name.isEmpty() ? (s.mode() == SchemaMode.POWER ? specText("powerDiagram") : specText("signalDiagram")) : name);
        }
        List<Column> result = new ArrayList<>();
        for (int i = 0; i < sheets.size(); i++) {
            SheetData s = sheets.get(i);
            String title = base.get(i);
            boolean clash = false;
            for (int j = 0; j < sheets.size(); j++) {
                if (j != i && sheets.get(j).mode() != s.mode()
                        && base.get(j).toLowerCase(Locale.ROOT).equals(title.toLowerCase(Locale.ROOT))) {
                    clash = true;
                    break;
                }
            }
            if (clash) {
                title += s.mode() == SchemaMode.POWER ? specText("powerQualifier") : specText("signalQualifier");
            }
            result.add(new Column(s.sheetId(), s.mode(), title));
        }
        return result;
    }

    // ---- оборудование ----

    /** Оборудование схем: группировка по (режим, тип узла, подпись) — одинаково
     *  подписанные узлы одного типа считаются одной моделью. Узлы-экраны не считаются
     *  (это ссылка на уже посчитанный экран), авто-блок «Легенда портов» тоже (баг-
     *  репорт 2026-09-16: справочная таблица, не оборудование). Одна и та же позиция
     *  разных схем — одна строка, числа в разных колонках. */
    public static List<EquipmentRow> equipment(List<SheetData> sheets,
            Function<SchemaNodeType, String> categoryLabel) {
        record EquipmentKey(SchemaMode mode, String typeLabel, String label) {}
        Map<EquipmentKey, int[]> rows = new LinkedHashMap<>();
        for (int col = 0; col < sheets.size(); col++) {
            SheetData sheet = sheets.get(col);
            for (SchemaNode n : sheet.nodes()) {
                if (n.getType() == SchemaNodeType.SCREEN || n.isAutoPortLegend() || n.isVisualAnnotation()) {
                    continue;
                }
                String typeLabel = categoryLabel.apply(n.getType());
                String label = n.getLabel() == null || n.getLabel().isBlank() ? typeLabel : n.getLabel();
                rows.computeIfAbsent(new EquipmentKey(sheet.mode(), typeLabel, label),
                        k -> new int[sheets.size()])[col]++;
            }
        }
        List<EquipmentRow> result = new ArrayList<>();
        for (var e : rows.entrySet()) {
            result.add(new EquipmentRow(modeLabel(e.getKey().mode()), e.getKey().typeLabel(), e.getKey().label(), e.getValue()));
        }
        return result;
    }

    // ---- кабели схемы: подписанные связи и связи пучка без подписи ----

    /** Один учитываемый кабель(и): тип провода, число линий, метраж одной линии (null — не задан). */
    private record Wire(WireType type, int count, Double lengthM) {
    }

    private record WireList(List<Wire> wires, int uncounted) {
    }

    /** Кабели схемы для спецификации. Подписанная связь ({@link SchemaEdge#hasStructuredWire()}) —
     *  свои {@code wireCount}×тип. Связь БЕЗ подписи, которая входит в пучок (2+ связи в одном
     *  гнезде — то, что на схеме показывает чип шины «N×Тип»), считается за ОДИН кабель общего типа
     *  пучка — ровно как чип: иначе схема показывала «4×DP», а спецификация учитывала только
     *  подписанные три (баг-репорт 2026-10-03, проект «Лемана»: неподписанная линия к монитору
     *  из того же гнезда, что и три «1×DP», терялась — в Excel 6 DP вместо 8). Метраж у такой связи
     *  неизвестен. Неподписанная связь вне пучка, либо если в пучках на её концах разные типы
     *  провода, по-прежнему не учитывается (попадает в счётчик «связей без подписи»), если не
     *  задан {@code colorOf}: тогда такая связь идёт отдельной позицией «неизвестный тип, цвет …»
     *  — кабель известного цвета, но без подписи, классифицируется по цвету линии (запрос
     *  2026-10-04). */
    private static WireList wiresOf(SheetData sheet, BiFunction<SheetData, SchemaEdge, Integer> colorOf) {
        List<SchemaEdge> edges = sheet.edges();
        List<Wire> wires = new ArrayList<>();
        int uncounted = 0;
        for (SchemaEdge edge : edges) {
            if (edge.hasStructuredWire()) {
                wires.add(new Wire(new WireType(sheet.mode(), edge.getWireType(), null), edge.getWireCount(), edge.getLengthM()));
                continue;
            }
            String inherited = inheritedBundleType(edge, edges);
            if (inherited != null) {
                wires.add(new Wire(new WireType(sheet.mode(), inherited, null), 1, null));
            } else if (colorOf != null) {
                wires.add(new Wire(new WireType(sheet.mode(), null, colorOf.apply(sheet, edge)), 1, null));
            } else {
                uncounted++;
            }
        }
        return new WireList(wires, uncounted);
    }

    /** Общий тип провода пучков на концах {@code edge}; {@code null} — пучка нет, подписанных связей
     *  в нём нет или типы расходятся. Пучок — все связи листа, подходящие к тому же гнезду. */
    private static String inheritedBundleType(SchemaEdge edge, List<SchemaEdge> edges) {
        String result = null;
        for (boolean fromEnd : new boolean[]{true, false}) {
            String nodeId = fromEnd ? edge.getFromNodeId() : edge.getToNodeId();
            String portId = fromEnd ? edge.getFromPortId() : edge.getToPortId();
            if (nodeId == null || portId == null) {
                continue;
            }
            int size = 0;
            String type = null;
            boolean conflict = false;
            for (SchemaEdge other : edges) {
                boolean touches = (nodeId.equals(other.getFromNodeId()) && portId.equals(other.getFromPortId()))
                        || (nodeId.equals(other.getToNodeId()) && portId.equals(other.getToPortId()));
                if (!touches) {
                    continue;
                }
                size++;
                if (other.hasStructuredWire()) {
                    String t = other.getWireType().trim();
                    if (type == null) {
                        type = t;
                    } else if (!type.equals(t)) {
                        conflict = true;
                    }
                }
            }
            if (size < 2 || type == null) {
                continue;
            }
            if (conflict || (result != null && !result.equals(type))) {
                return null;
            }
            result = type;
        }
        return result;
    }

    // ---- коммутация ----

    /** Листы «Коммутация — сводная»/«сплайсовка» по схемам. Комплектация кусками
     *  кабеля ({@link CableSpecCalc}) выполняется для КАЖДОЙ схемы отдельно (решение
     *  D1: потребность двух схем не складывается в общий комплект), одинаковые
     *  позиции схем объединяются в строки.
     *
     *  @param profileOf  каталог длин по типу провода ({@code null} — не заведён)
     *  @param adapterFixedLengthOf  фиксированная длина зарегистрированного
     *         переходника по типу провода ({@code null} — не переходник) */
    public static Wiring wiring(List<SheetData> sheets, Function<String, CableLengthProfile> profileOf,
            Function<String, Double> adapterFixedLengthOf) {
        return wiring(sheets, profileOf, adapterFixedLengthOf, null);
    }

    /** {@link #wiring(List, Function, Function)} с учётом связей БЕЗ подписи: {@code colorOf}
     *  даёт цвет линии (RGB; {@code null} — цвет по умолчанию пресета) — такая связь считается
     *  кабелем «неизвестный тип, цвет …» ({@link #unknownTypeLabel}). {@code colorOf == null} —
     *  неподписанные связи не учитываются (счётчик {@link Wiring#uncountedEdges()}). */
    public static Wiring wiring(List<SheetData> sheets, Function<String, CableLengthProfile> profileOf,
            Function<String, Double> adapterFixedLengthOf, BiFunction<SheetData, SchemaEdge, Integer> colorOf) {
        List<Column> columns = columns(sheets);
        int n = sheets.size();
        int uncounted = 0;
        // (режим -> тип провода -> [линии по колонкам])
        Map<SchemaMode, Map<WireType, List<List<double[]>>>> byMode = new LinkedHashMap<>();
        for (SchemaMode mode : new SchemaMode[]{SchemaMode.POWER, SchemaMode.SIGNAL}) {
            byMode.put(mode, new LinkedHashMap<>());
        }
        for (int col = 0; col < n; col++) {
            SheetData sheet = sheets.get(col);
            WireList wl = wiresOf(sheet, colorOf);
            uncounted += wl.uncounted();
            for (Wire w : wl.wires()) {
                List<List<double[]>> perColumn = byMode.get(sheet.mode()).computeIfAbsent(w.type(), k -> {
                    List<List<double[]>> l = new ArrayList<>();
                    for (int i = 0; i < n; i++) {
                        l.add(new ArrayList<>());
                    }
                    return l;
                });
                perColumn.get(col).add(new double[]{w.lengthM() != null ? w.lengthM() : 0, w.count()});
            }
        }

        List<WirePurchaseRow> purchase = new ArrayList<>();
        List<WireSpliceRow> splices = new ArrayList<>();
        for (var modeEntry : byMode.entrySet()) {
            String modeLabel = modeLabel(modeEntry.getKey());
            for (var typeEntry : modeEntry.getValue().entrySet()) {
                WireType wireType = typeEntry.getKey();
                List<List<double[]>> perColumn = typeEntry.getValue();
                CableLengthProfile profile = wireType.name() == null ? null : profileOf.apply(wireType.name());
                Double fixed = profile == null && wireType.name() != null ? adapterFixedLengthOf.apply(wireType.name()) : null;

                // Строки этого типа провода — в порядке первого появления; ключ строки —
                // вид позиции (+ длина куска), чтобы одинаковые позиции схем сливались.
                Map<String, WirePurchaseRow> rows = new LinkedHashMap<>();
                record SpliceKey(double lengthM, List<CableSpecCalc.Piece> pieces) {}
                Map<SpliceKey, WireSpliceRow> spliceRows = new LinkedHashMap<>();
                double[] freeLengths = new double[n];
                for (int col = 0; col < n; col++) {
                    List<double[]> lines = perColumn.get(col);
                    if (lines.isEmpty()) {
                        continue;
                    }
                    int totalCount = 0;
                    double totalLength = 0;
                    for (double[] l : lines) {
                        totalCount += (int) Math.round(l[1]);
                        totalLength += l[0] * l[1];
                    }
                    if (profile == null) {
                        if (fixed != null) {
                            addPurchase(rows, "fixed:" + fixed, modeLabel, wireType, fixed, n, col, totalCount,
                                    modelMessage("wire.fixedLength"));
                        } else {
                            addPurchase(rows, "free", modeLabel, wireType, null, n, col, totalCount, null);
                            freeLengths[col] = totalLength;
                        }
                        continue;
                    }
                    // Линии без длины комплектовать нечем (нулевая длина дала бы кусок
                    // минимального номинала) — отдельная позиция «длина не указана».
                    List<double[]> sized = new ArrayList<>();
                    int unsizedCount = 0;
                    for (double[] l : lines) {
                        if (l[0] > 0) {
                            sized.add(l);
                        } else {
                            unsizedCount += (int) Math.round(l[1]);
                        }
                    }
                    if (unsizedCount > 0) {
                        addPurchase(rows, "nolen", modeLabel, wireType, null, n, col, unsizedCount, modelMessage("wire.noLength"));
                    }
                    CableSpecCalc.Breakdown breakdown = CableSpecCalc.breakdown(sized, profile);
                    for (var byLen : breakdown.countByRoundedLengthM().entrySet()) {
                        addPurchase(rows, "len:" + byLen.getKey(), modeLabel, wireType, byLen.getKey(), n, col,
                                byLen.getValue(), null);
                    }
                    if (breakdown.uncoveredCount() > 0) {
                        addPurchase(rows, "uncovered", modeLabel, wireType, null, n, col,
                                breakdown.uncoveredCount(), modelMessage("wire.noLengths"));
                    }
                    for (CableSpecCalc.SpliceInfo splice : breakdown.spliced()) {
                        StringBuilder kit = new StringBuilder();
                        for (CableSpecCalc.Piece piece : splice.pieces()) {
                            if (kit.length() > 0) {
                                kit.append(" + ");
                            }
                            kit.append(modelMessage("wire.kitPiece", piece.count(), fmt(piece.lengthM())));
                        }
                        var key = new SpliceKey(splice.rawLengthM(), splice.pieces());
                        spliceRows.computeIfAbsent(key,
                                k -> new WireSpliceRow(modeLabel, wireType.name(), splice.rawLengthM(), new int[n],
                                        kit.toString())).lineCounts()[col] += splice.lineCount();
                    }
                }
                WirePurchaseRow free = rows.get("free");
                if (free != null) {
                    rows.put("free", new WirePurchaseRow(free.modeLabel(), wireType, null, free.counts(),
                            wireType.name() == null ? modelMessage("wire.unspecifiedType") : freeNote(columns, freeLengths), false));
                }
                purchase.addAll(rows.values());
                splices.addAll(spliceRows.values());
            }
        }
        return new Wiring(purchase, splices, uncounted);
    }

    private static void addPurchase(Map<String, WirePurchaseRow> rows, String key, String modeLabel, WireType wireType,
            Double lengthM, int n, int col, int count, String note) {
        rows.computeIfAbsent(key, k -> new WirePurchaseRow(modeLabel, wireType, lengthM, new int[n], note, "nolen".equals(key)))
                .counts()[col] += count;
    }

    /** Пояснение для типа провода, не заведённого в библиотеку: суммарный метраж —
     *  одним числом, если длина задана только в одной схеме, иначе по схемам. */
    private static String freeNote(List<Column> columns, double[] lengths) {
        List<String> parts = new ArrayList<>();
        double sum = 0;
        for (int i = 0; i < lengths.length; i++) {
            if (lengths[i] > 0) {
                parts.add(modelMessage("wire.sheetLength", columns.get(i).title(), fmt(lengths[i])));
                sum += lengths[i];
            }
        }
        if (sum == 0) {
            return modelMessage("wire.noLibraryOrLength");
        }
        if (parts.size() <= 1) {
            return modelMessage("wire.unregisteredTotal", fmt(sum));
        }
        return modelMessage("wire.unregisteredTotals", String.join("; ", parts));
    }

    /** Строки «Коммутация» листа «Общий список» (запрос 2026-10-04: «общая спецификация на то и
     *  общая» — нужен кабель по длинам, а не «3 шт линий (~60 м суммарно)»).
     *  <ul>
     *  <li>Тип с каталогом длин ({@code profileOf != null}, к нему применима сплайсовка) —
     *  строка на КАЖДУЮ длину куска к закупке («Питание: CEE 32A — 10 м», кусков N шт); куски,
     *  ушедшие в сплайсовку, уже учтены в этих числах. Длины по возрастанию, затем отдельной
     *  позицией линии без указанной длины («… (длина не указана)») — их комплектовать нечем.</li>
     *  <li>Тип без каталога (переходник, незарегистрированный) — одна строка с числом
     *  ЛИНИЙ: «шт линий (~X м суммарно)» или «(длина не указана)».</li>
     *  </ul>
     *  Порядок типов сохраняется (питание, затем сигнал). */
    public static List<WireSpecRow> wireSpecRows(Wiring wiring, List<SheetData> sheets,
            Function<String, CableLengthProfile> profileOf, BiFunction<SheetData, SchemaEdge, Integer> colorOf) {
        Map<WireType, List<WirePurchaseRow>> byType = new LinkedHashMap<>();
        for (WirePurchaseRow r : wiring.purchase()) {
            byType.computeIfAbsent(r.type().inSheets(sheets, r.counts()), k -> new ArrayList<>()).add(r);
        }
        Map<WireType, WireTotalRow> totals = new LinkedHashMap<>();
        for (WireTotalRow t : wireTotals(sheets, colorOf)) {
            totals.put(t.type(), t);
        }
        List<WireSpecRow> result = new ArrayList<>();
        for (var entry : byType.entrySet()) {
            WirePurchaseRow first = entry.getValue().get(0);
            String mode = entry.getKey().mode() == null ? first.modeLabel() : modeLabel(entry.getKey().mode());
            String label = mode + ": " + first.wireType();
            if (first.type().name() == null || profileOf.apply(first.type().name()) == null) {
                WireTotalRow t = totals.get(entry.getKey());
                if (t != null) {
                    boolean anyLength = false;
                    for (double len : t.lengthsM()) {
                        anyLength |= len > 0;
                    }
                    result.add(new WireSpecRow(t.modeLabel(), label, t.lineCounts(),
                            t.type().name() == null ? modelMessage("wire.pieces")
                                    : anyLength ? t.unit() : modelMessage("wire.lineCountNote", modelMessage("wire.noLength"))));
                }
                continue;
            }
            List<WirePurchaseRow> rows = new ArrayList<>(entry.getValue());
            rows.sort(java.util.Comparator.comparing(WirePurchaseRow::lengthM,
                    java.util.Comparator.nullsLast(Double::compare)));
            for (WirePurchaseRow r : rows) {
                if (r.lengthM() != null) {
                    result.add(new WireSpecRow(mode, modelMessage("wire.sheetLength", label, fmt(r.lengthM())),
                            r.counts(), modelMessage("wire.pieces")));
                } else if (r.missingLength()) {
                    result.add(new WireSpecRow(mode, label + " (" + modelMessage("wire.noLength") + ")",
                            r.counts(), modelMessage("wire.lineCount")));
                } else {
                    result.add(new WireSpecRow(mode, label, r.counts(),
                            modelMessage("wire.lineCountNote", r.note())));
                }
            }
        }
        return result;
    }

    /** Строки «Коммутация» листа «Общий список»: по типу провода число линий и метраж
     *  по схемам (раньше одна сумма на проект). {@code unit} — «шт линий (~X м
     *  суммарно)»; если провод есть в нескольких схемах — метраж по схемам. В
     *  выгрузку больше не идёт (см. {@link #wireSpecRows}), оставлено для подсчёта
     *  линий по схемам. */
    public static List<WireTotalRow> wireTotals(List<SheetData> sheets) {
        return wireTotals(sheets, null);
    }

    /** {@link #wireTotals(List)} с неподписанными связями по цвету, см. {@link #wiring(List,
     *  Function, Function, BiFunction)}. */
    public static List<WireTotalRow> wireTotals(List<SheetData> sheets,
            BiFunction<SheetData, SchemaEdge, Integer> colorOf) {
        List<Column> columns = columns(sheets);
        int n = sheets.size();
        Map<WireType, WireTotalRow> rows = new LinkedHashMap<>();
        for (SchemaMode mode : new SchemaMode[]{SchemaMode.POWER, SchemaMode.SIGNAL}) {
            for (int col = 0; col < n; col++) {
                SheetData sheet = sheets.get(col);
                if (sheet.mode() != mode) {
                    continue;
                }
                for (Wire w : wiresOf(sheet, colorOf).wires()) {
                    WireTotalRow row = rows.computeIfAbsent(w.type(),
                            k -> new WireTotalRow(modeLabel(mode), w.type(), new int[n], new double[n], null));
                    row.lineCounts()[col] += w.count();
                    row.lengthsM()[col] += (w.lengthM() != null ? w.lengthM() : 0) * w.count();
                }
            }
        }
        List<WireTotalRow> result = new ArrayList<>();
        for (WireTotalRow row : rows.values()) {
            List<String> parts = new ArrayList<>();
            double sum = 0;
            for (int i = 0; i < n; i++) {
                if (row.lineCounts()[i] > 0) {
                    parts.add(modelMessage("wire.sheetLength", columns.get(i).title(), fmt(row.lengthsM()[i])));
                    sum += row.lengthsM()[i];
                }
            }
            String unit = parts.size() <= 1 ? modelMessage("wire.lineLength", fmt(sum))
                    : modelMessage("wire.lineLengths", String.join("; ", parts));
            result.add(new WireTotalRow(row.modeLabel(), row.type(), row.lineCounts(), row.lengthsM(), unit));
        }
        return result;
    }

    /** Число без хвоста «.0», как {@code UiKit.fmt} (сервис не зависит от UI). */
    static String fmt(double v) {
        if (v == Math.rint(v)) {
            return String.valueOf((long) v);
        }
        return String.format("%.1f", v);
    }

    /** Значение ячейки по колонке: {@code 0} -> {@code null} (пустая ячейка). */
    public static Integer cell(int[] counts, int col) {
        return counts[col] == 0 ? null : counts[col];
    }

    /** Все значения строки как ячейки, пустые вместо нулей. */
    public static List<Object> cells(int[] counts) {
        List<Object> out = new ArrayList<>(counts.length);
        for (int i = 0; i < counts.length; i++) {
            out.add(cell(counts, i));
        }
        return out;
    }
}
