package com.vjstb.ledscheme.ui.stage;

import static com.vjstb.ledscheme.i18n.SpecificationText.specText;

import com.vjstb.ledscheme.i18n.UiText;
import com.vjstb.ledscheme.model.*;
import com.vjstb.ledscheme.service.AppModel;
import com.vjstb.ledscheme.settings.SettingsManager;
import com.vjstb.ledscheme.ui.UiKit;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.List;
import org.apache.poi.ss.usermodel.Workbook;
import org.apache.poi.ss.usermodel.Sheet;

/** Shared specification workbook builder for the Output UI and background API. No Swing components are created. */
public final class SceneSpecWorkbook {
    private final AppModel model;
    private final SettingsManager settings;

    public SceneSpecWorkbook(AppModel model, SettingsManager settings) {
        this.model = model;
        this.settings = settings;
    }

    private List<com.vjstb.ledscheme.service.ModularSpecCalc.Row> sceneExtraSpecRows(Scene scene) {
        List<com.vjstb.ledscheme.service.ModularSpecCalc.Row> rows = new java.util.ArrayList<>(
                com.vjstb.ledscheme.service.ModularSpecCalc.rows(scene, model.getWorkspace()));
        rows.addAll(com.vjstb.ledscheme.service.ProjectorSpecCalc.rows(scene, model::equipmentPresetById));
        return rows;
    }

    /** The API can call the builder directly. An enclosing document export takes precedence. */
    public Workbook build(Project project, Scene scene) {
        if (UiText.hasExportLanguage()) return buildWorkbook(project, scene);
        return UiText.withExportLanguage(settings.getSettings().getExportTextLanguage(),
                () -> buildWorkbook(project, scene));
    }

    private Workbook buildWorkbook(Project project, Scene scene) {
        Workbook wb = com.vjstb.ledscheme.service.SpecXlsxWriter.newWorkbook();

        Sheet info = com.vjstb.ledscheme.service.SpecXlsxWriter.addSheet(wb, specText("info"), specText("parameter"), specText("value"));
        com.vjstb.ledscheme.service.SpecXlsxWriter.addRow(info, specText("project"), project.getName());
        com.vjstb.ledscheme.service.SpecXlsxWriter.addRow(info, specText("scene"), scene.getName());
        com.vjstb.ledscheme.service.SpecXlsxWriter.addRow(info, specText("date"),
                LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm")));
        com.vjstb.ledscheme.service.SpecXlsxWriter.autoSizeColumns(info, 2);

        // Схемы сцены (питание, затем сигнал, по порядку листов) — колонки оборудования и
        // коммутации, решение D1; кабинеты/конструктив/фермы от схем не зависят.
        List<com.vjstb.ledscheme.service.SceneSpecCalc.SheetData> sheets =
                com.vjstb.ledscheme.service.SceneSpecCalc.sheetsOf(model, scene);
        List<com.vjstb.ledscheme.service.SceneSpecCalc.Column> columns =
                com.vjstb.ledscheme.service.SceneSpecCalc.columns(sheets);

        java.util.Map<CabinetType, Integer> cabinets =
                com.vjstb.ledscheme.service.SceneSpecCalc.cabinetCounts(model, scene);
        // Заголовок и числовые ячейки мощности переключаются вместе (Вт<->кВт) --
        // единица в заголовке обязана совпадать с тем, что реально лежит в ячейках,
        // иначе таблица врёт молча (в отличие от текстовых мест выше, здесь нельзя
        // просто использовать UiKit.fmtPower -- ячейка должна остаться числом для
        // формул/сортировки в Excel, не строкой с суффиксом единицы).
        boolean xlsxKw = settings.activeProfile().isPowerUnitKw();
        double powerScale = xlsxKw ? 1.0 / 1000.0 : 1.0;
        String powerUnit = xlsxKw ? specText("kw") : specText("w");
        Sheet cabinetsSheet = com.vjstb.ledscheme.service.SpecXlsxWriter.addSheet(wb, specText("cabinets"),
                specText("type"), specText("pieceQuantity"), specText("powerPerPiecePrefix") + powerUnit + specText("perPiece"), specText("totalPower") + powerUnit,
                specText("weightKgPc"), specText("totalWeightKg"),
                specText("powerLinesPerCabinet"), specText("totalPowerLines"), specText("signalLinesPerCabinet"), specText("totalSignalLines"));
        for (var entry : cabinets.entrySet()) {
            CabinetType t = entry.getKey();
            int qty = entry.getValue();
            // Линии питания/сигнала на кабинет (CabinetType#powerConnectorsNeeded/
            // signalConnectorsNeeded, 0 = встроено/сквозная коммутация) — раньше в
            // спецификацию не попадали вообще, хотя это параметр каждого типа кабинета
            // (баг-репорт 2026-09-25, проект «Бармицва»: все кабинеты Dicolor с 1 линией
            // питания и 1 линией сигнала, а в спецификации про линки ни слова).
            com.vjstb.ledscheme.service.SpecXlsxWriter.addRow(cabinetsSheet, t.getName(), qty,
                    t.getPowerConsumptionW() * powerScale, t.getPowerConsumptionW() * qty * powerScale,
                    t.getWeightKg(), t.getWeightKg() * qty,
                    t.getPowerConnectorsNeeded(), t.getPowerConnectorsNeeded() * qty,
                    t.getSignalConnectorsNeeded(), t.getSignalConnectorsNeeded() * qty);
        }
        com.vjstb.ledscheme.service.SpecXlsxWriter.autoSizeColumns(cabinetsSheet, 10);

        // Оборудование общей схемы (щиты/дистрибьюторы/конвертеры/медиасерверы/
        // контроллеры/прочее) — узлы-экраны не считаются: это ссылка на уже
        // посчитанный выше экран, а не отдельная физическая единица оборудования.
        // Группируется по (режим схемы, тип узла, подпись) — одинаково подписанные
        // узлы одного типа считаются одной моделью оборудования; каждая схема сцены —
        // отдельная колонка (запрос 2026-09-30, решение D1, см. SceneSpecCalc#equipment).
        List<com.vjstb.ledscheme.service.SceneSpecCalc.EquipmentRow> equipment =
                com.vjstb.ledscheme.service.SceneSpecCalc.equipment(sheets,
                        UiText.hasExportLanguage() ? model::categoryDisplayLabel : model::categoryLabel);
        // Модульные экраны (docs/receiver-cards/PLAN.md, раздел 7): приёмные карты, блоки питания, шлейфы и кабели
        // питания по моделям. Они стоят на ЭКРАНЕ, а не в схеме, поэтому для них отдельный последний столбец
        // «Экраны сцены»; в сцене без модульных экранов столбца нет и лист прежний.
        List<com.vjstb.ledscheme.service.ModularSpecCalc.Row> modularRows = sceneExtraSpecRows(scene);
        String[] equipmentHeaders = schemaColumnHeaders(columns, specText("diagram"), specText("nodeType"), specText("label"));
        if (!modularRows.isEmpty()) {
            equipmentHeaders = java.util.Arrays.copyOf(equipmentHeaders, equipmentHeaders.length + 1);
            equipmentHeaders[equipmentHeaders.length - 1] = specText("sceneScreens");
        }
        Sheet equipmentSheet = com.vjstb.ledscheme.service.SpecXlsxWriter.addSheet(wb, specText("equipment"),
                equipmentHeaders);
        for (var row : equipment) {
            com.vjstb.ledscheme.service.SpecXlsxWriter.addRow(equipmentSheet,
                    specRow(new Object[]{row.modeLabel(), row.typeLabel(), row.label()}, row.counts()));
        }
        for (var m : modularRows) {
            Object[] cells = new Object[equipmentHeaders.length];
            cells[0] = m.modeLabel();
            cells[1] = m.category();
            cells[2] = m.label();
            cells[equipmentHeaders.length - 1] = m.count();
            com.vjstb.ledscheme.service.SpecXlsxWriter.addRow(equipmentSheet, cells);
        }
        com.vjstb.ledscheme.service.SpecXlsxWriter.autoSizeColumns(equipmentSheet, equipmentHeaders.length);

        java.util.function.BiFunction<com.vjstb.ledscheme.service.SceneSpecCalc.SheetData,
                com.vjstb.ledscheme.model.SchemaEdge, Integer> edgeColor = unlabeledEdgeColorResolver();
        com.vjstb.ledscheme.service.SceneSpecCalc.Wiring wiring = com.vjstb.ledscheme.service.SceneSpecCalc.wiring(
                sheets, model::cableLengthProfileByName, wireType -> {
                    com.vjstb.ledscheme.model.CableType adapter = model.cableTypeByLabel(wireType);
                    return adapter == null ? null : adapter.getFixedLengthM();
                }, edgeColor);
        addWiringSheets(wb, wiring, columns);
        addStructureSheet(wb, scene);
        addFloorSheet(wb, scene);
        addTrussSheet(wb, scene);
        addOverallEquipmentSheet(wb, scene, cabinets, equipment, wiring, sheets, edgeColor, columns);
        // Лист "Общий список" физически создаётся последним (нужны уже посчитанные
        // выше карты/агрегаты остальных листов), но по прямому запросу пользователя
        // должен идти визуально СРАЗУ ПОСЛЕ "Инфо" — переставляем позицию листа в
        // книге отдельно от порядка его заполнения (POI: индекс 0 = "Инфо").
        wb.setSheetOrder(specText("overallList"), 1);
        return wb;
    }

    /** Цвет линии связи БЕЗ подписи для спецификации (RGB) — тот же, которым она нарисована на
     *  схеме: свой цвет связи, иначе цвет роли гнезда-источника (сигнал) / номинала разъёма
     *  (питание) активного пресета оформления ({@code SchemaCanvasPanel#edgeDefaultColor}).
     *  {@code null} — линия цвета пресета по умолчанию (зависит от темы, в спецификацию не
     *  выносится). */
    private java.util.function.BiFunction<com.vjstb.ledscheme.service.SceneSpecCalc.SheetData,
            com.vjstb.ledscheme.model.SchemaEdge, Integer> unlabeledEdgeColorResolver() {
        com.vjstb.ledscheme.ui.SchemaStyle style = com.vjstb.ledscheme.ui.SchemaStyle
                .forPreset(settings.activeProfile().effectiveExportSchemaStylePreset());
        return (sheet, edge) -> {
            if (edge.getColor() != null) {
                return edge.getColor() & 0xFFFFFF;
            }
            com.vjstb.ledscheme.model.SchemaNode from = null;
            for (com.vjstb.ledscheme.model.SchemaNode n : sheet.nodes()) {
                if (n.getId().equals(edge.getFromNodeId())) {
                    from = n;
                    break;
                }
            }
            java.awt.Color c;
            if (sheet.mode() == com.vjstb.ledscheme.model.SchemaMode.POWER) {
                c = style.powerNominalLineColor(model.edgeSourceConnectorType(from, edge.getFromPortId()));
            } else {
                var role = model.edgeSourceRole(from, edge.getFromPortId());
                c = role != null ? style.roleLineColor(role) : null;
            }
            return c != null ? c.getRGB() & 0xFFFFFF : null;
        };
    }

    /** Заголовки листа: фиксированные колонки + по колонке на схему сцены (названия схем
     *  уже разведены в {@code SceneSpecCalc#columns}), опционально завершающие. */
    private static String[] schemaColumnHeaders(
            List<com.vjstb.ledscheme.service.SceneSpecCalc.Column> columns, String... fixed) {
        String[] headers = new String[fixed.length + columns.size()];
        System.arraycopy(fixed, 0, headers, 0, fixed.length);
        for (int i = 0; i < columns.size(); i++) {
            headers[fixed.length + i] = columns.get(i).title();
        }
        return headers;
    }

    /** Значения строки: фиксированные ячейки + число по каждой схеме ({@code 0} — пустая
     *  ячейка: позиции нет в этой схеме). */
    private static Object[] specRow(Object[] fixed, int[] counts) {
        Object[] row = new Object[fixed.length + counts.length];
        System.arraycopy(fixed, 0, row, 0, fixed.length);
        for (int i = 0; i < counts.length; i++) {
            row[fixed.length + i] = com.vjstb.ledscheme.service.SceneSpecCalc.cell(counts, i);
        }
        return row;
    }

    /** Спецификация наземного конструктива (см. {@code service.StructureCalc},
     *  STRUCTURE_CALC_NOTES.md) — по одной строке на КАЖДЫЙ экран сцены с {@code mountType ==
     *  STRUCTURE}, посчитанной от РЕАЛЬНО расставленных в 3D деталей ({@code
     *  StructureCalc.compute}, тот же вызов, что и {@code SetupStagePanel
     *  #buildStructureSpec} — единственный источник правды, не отдельно
     *  накапливаемый список). Экранов без этого способа монтажа просто нет в списке —
     *  лист может остаться пустым (только заголовок), это нормально для сцены без
     *  ни одного конструктива.
     *
     * <p>Столбец «Рам, шт» — ОБЩЕЕ число (вертикальные + перемычки + секции базы, см.
     * {@code StructureCalc.Result#totalFrameCount} javadoc), не три отдельных столбца, как
     * раньше — по прямому указанию пользователя (2026-08-20): это физически один и тот же
     * каталожный тип рамы. */
    private void addStructureSheet(Workbook wb, Scene scene) {
        Sheet sheet = com.vjstb.ledscheme.service.SpecXlsxWriter.addSheet(wb, specText("groundSupport"),
                specText("scene"), specText("screen"), specText("framesPcs"), specText("cupsPcs"), specText("boltsPcs"), specText("requiredBallastKg"),
                specText("ballastContainersPcs"));
        for (Screen scr : scene.getScreens()) {
            if (scr.getMountType() != com.vjstb.ledscheme.model.ScreenMountType.STRUCTURE) {
                continue;
            }
            CabinetType type = model.typeOf(scr);
            com.vjstb.ledscheme.service.StructureCalc.Result r =
                    com.vjstb.ledscheme.service.StructureCalc.compute(scr, type, model.getWorkspace());
            com.vjstb.ledscheme.service.SpecXlsxWriter.addRow(sheet, scene.getName(), scr.getName(),
                    r.totalFrameCount(), r.cupCount(), r.boltCount(), r.requiredBallastKg(),
                    r.ballastContainerCount());
        }
        com.vjstb.ledscheme.service.SpecXlsxWriter.autoSizeColumns(sheet, 7);
    }

    /** Название рамы/стакана пола для спецификации: запись библиотеки не выбрана (или
     *  удалена) — явная пометка, а не пустая ячейка, чтобы позиция не потерялась в закупке. */
    private static String floorFrameLabel(com.vjstb.ledscheme.service.FloorCalc.Result r) {
        return r.frameTypeName() != null ? r.frameTypeName() : specText("frameNotSelectedInLibrary");
    }

    private static String floorCupLabel(com.vjstb.ledscheme.service.FloorCalc.Result r) {
        return r.cupTypeName() != null ? r.cupTypeName() : specText("cupNotSelectedInLibrary");
    }

    /** Спецификация напольного каркаса (см. {@code service.FloorCalc}, запрос 2026-10-01) —
     *  по строке на каждый экран сцены с {@code mountType == FLOOR}, тот же {@code
     *  FloorCalc.compute}, что и «Рассчитать пол» в «Сетапе». ОТДЕЛЬНЫЙ лист, а не строки в
     *  «Конструктиве»: у башен свои столбцы (балласт/отгрузы), у пола — ножки/зубы, смешение в
     *  одной таблице давало бы пустые столбцы у половины строк, а сумма «Рам» по листу
     *  складывала бы башенные и напольные рамы, которые считаются по разным правилам.
     *
     * <p>Только ПОЗИЦИИ закупки — рамы, стаканы, болты, ножки, зубы. Число стыков и
     * неопёртые кабинеты сюда сознательно не выводятся (правка пользователя 2026-10-01: это
     * вспомогательная информация калькулятора, она есть в окне «Рассчитать пол»). */
    private void addFloorSheet(Workbook wb, Scene scene) {
        Sheet sheet = com.vjstb.ledscheme.service.SpecXlsxWriter.addSheet(wb, specText("floorFrame"),
                specText("scene"), specText("screen"), specText("frame"), specText("framesPcs"), specText("cup"), specText("cupsPcs"), specText("boltsPcs"), specText("legsPcs"),
                specText("teethPcs"));
        for (Screen scr : scene.getScreens()) {
            if (scr.getMountType() != com.vjstb.ledscheme.model.ScreenMountType.FLOOR) {
                continue;
            }
            com.vjstb.ledscheme.service.FloorCalc.Result r =
                    com.vjstb.ledscheme.service.FloorCalc.compute(scr, model.typeOf(scr), model.getWorkspace());
            com.vjstb.ledscheme.service.SpecXlsxWriter.addRow(sheet, scene.getName(), scr.getName(),
                    floorFrameLabel(r), r.frameCount(), floorCupLabel(r), r.cupCount(), r.boltCount(),
                    r.legCount(), r.toothCount());
        }
        com.vjstb.ledscheme.service.SpecXlsxWriter.autoSizeColumns(sheet, 9);
    }

    /** Спецификация фермы подвеса (см. {@code service.TrussCalc}, RIGGING_CALC_NOTES.md) —
     *  по одной строке на каждый экран сцены с {@code mountType == RIGGED} и выбранным {@code
     *  riggingTrussProfileId} (по образцу {@link #addStructureSheet} — экраны без выбранного
     *  профиля просто отсутствуют в списке, лист может остаться пустым). Тот же {@code
     *  TrussCalc.compute}, что и {@code SetupStagePanel#buildTrussSpec} — единственный
     *  источник правды. */
    private void addTrussSheet(Workbook wb, Scene scene) {
        Sheet sheet = com.vjstb.ledscheme.service.SpecXlsxWriter.addSheet(wb, specText("trusses"),
                specText("scene"), specText("screen"), specText("trussType"), specText("targetLengthMm"), specText("leftOffsetMm"), specText("rightOffsetMm"),
                specText("kit"), specText("segmentsPcs"), specText("jointsPcs"), specText("pinsPcs"), specText("clipsPcs"),
                specText("spigotsPcsIncludedWithTruss"));
        for (Screen scr : scene.getScreens()) {
            if (scr.getMountType() != com.vjstb.ledscheme.model.ScreenMountType.RIGGED
                    || scr.getRiggingTrussProfileId() == null) {
                continue;
            }
            com.vjstb.ledscheme.model.TrussProfile profile =
                    model.getWorkspace().trussProfileById(scr.getRiggingTrussProfileId());
            com.vjstb.ledscheme.service.TrussCalc.Result r = com.vjstb.ledscheme.service.TrussCalc.compute(
                    scr, model.typeOf(scr), model.getWorkspace());
            String kitText = r.pieces() == null ? specText("emptyCatalog")
                    : r.pieces().stream()
                            .map(p -> UiKit.fmt(p.lengthM()) + specText("metersTimes") + p.count())
                            .collect(java.util.stream.Collectors.joining(", "));
            com.vjstb.ledscheme.service.SpecXlsxWriter.addRow(sheet, scene.getName(), scr.getName(),
                    profile != null ? profile.getName() : specText("entryDeleted"), r.targetLengthMm(),
                    r.leftOffsetMm(), r.rightOffsetMm(), kitText, r.totalPieceCount(), r.jointCount(),
                    r.pinCount(), r.clipCount(), r.spigotCount());
        }
        com.vjstb.ledscheme.service.SpecXlsxWriter.autoSizeColumns(sheet, 12);
    }

    /** Лист «Общий список» — по прямому запросу пользователя, ОДНА сводная таблица
     *  абсолютно всего оборудования сцены сразу, а не по отдельным листам ниже
     *  (Кабинеты/Оборудование/Конструктив/Коммутация — те остаются, это ДОПОЛНИТЕЛЬНЫЙ
     *  обзорный лист, не замена). Каждая категория — те же данные, что и в
     *  соответствующем детальном листе, просто агрегированные в одну плоскую таблицу
     *  «Категория / Наименование / Кол-во / Ед.»; строки «Оборудование» и «Коммутация»
     *  зависят от схем, поэтому для них «Кол-во» пусто, а числа лежат в колонках-схемах
     *  справа (запрос 2026-09-30, решение D1: одна позиция разных схем — одна строка,
     *  «Итого» нет — не знаем, какие блоки схем общие):
     *  <ul>
     *  <li>Кабинеты — из уже посчитанной карты {@code cabinets} (см. вызывающий метод);</li>
     *  <li>Оборудование общей схемы — из {@code equipment} (те же строки, что у листа
     *  «Оборудование»);</li>
     *  <li>Такелаж — лебёдки/тали (по {@code riggingHoistTypeId}), количество = сумма
     *  {@code riggingPointsCount} экранов сцены с этой моделью (одна лебёдка на точку подвеса);</li>
     *  <li>Конструктив — просуммированные по ВСЕМ экранам сцены с {@code mountType == STRUCTURE}
     *  счётчики {@code StructureCalc.compute} (детализация по экранам — на листе
     *  «Конструктив»);</li>
     *  <li>Напольный каркас — экраны с {@code mountType == FLOOR}, {@code FloorCalc.compute}:
     *  рамы и стаканы по названию из библиотеки, болты/ножки/зубы суммами (детализация — лист
     *  «Напольный каркас»; стыки не выводятся);</li>
     *  <li>Коммутация — по типу провода и длине куска количество кусков по схемам (с учётом
     *  сплайсовки, как на листе «Коммутация — сводная»; состав сплайсованных линий — на
     *  листе «Коммутация — сплайсовка»).</li>
     *  </ul>
     */
    private void addOverallEquipmentSheet(Workbook wb, Scene scene,
            java.util.Map<CabinetType, Integer> cabinets,
            List<com.vjstb.ledscheme.service.SceneSpecCalc.EquipmentRow> equipment,
            com.vjstb.ledscheme.service.SceneSpecCalc.Wiring wiring,
            List<com.vjstb.ledscheme.service.SceneSpecCalc.SheetData> sheets,
            java.util.function.BiFunction<com.vjstb.ledscheme.service.SceneSpecCalc.SheetData,
                    com.vjstb.ledscheme.model.SchemaEdge, Integer> edgeColor,
            List<com.vjstb.ledscheme.service.SceneSpecCalc.Column> columns) {
        Sheet sheet = com.vjstb.ledscheme.service.SpecXlsxWriter.addSheet(wb, specText("overallList"),
                schemaColumnHeaders(columns, specText("category"), specText("item"), specText("quantity"), specText("unit")));
        int schemaCols = columns.size();

        for (var entry : cabinets.entrySet()) {
            com.vjstb.ledscheme.service.SpecXlsxWriter.addRow(sheet, specText("cabinets"), entry.getKey().getName(),
                    entry.getValue(), specText("pcs"));
        }
        // Линки кабинетов (число отдельных линий питания/сигнала, которые нужно развести
        // на каждый тип кабинета) — по строке на тип, где они заданы (0 = встроено, не
        // считаем); см. лист «Кабинеты».
        for (var entry : cabinets.entrySet()) {
            CabinetType t = entry.getKey();
            if (t.getPowerConnectorsNeeded() > 0) {
                com.vjstb.ledscheme.service.SpecXlsxWriter.addRow(sheet, specText("links"),
                        specText("powerLines") + t.getName(), t.getPowerConnectorsNeeded() * entry.getValue(), specText("pcs"));
            }
            if (t.getSignalConnectorsNeeded() > 0) {
                com.vjstb.ledscheme.service.SpecXlsxWriter.addRow(sheet, specText("links"),
                        specText("signalLines") + t.getName(), t.getSignalConnectorsNeeded() * entry.getValue(), specText("pcs"));
            }
        }
        for (var row : equipment) {
            com.vjstb.ledscheme.service.SpecXlsxWriter.addRow(sheet, specRow(
                    new Object[]{specText("equipment"), row.typeLabel() + ": " + row.label() + " (" + row.modeLabel() + ")",
                            null, specText("pcs")}, row.counts()));
        }

        // Модульные экраны: карты, блоки питания, шлейфы и кабели питания (см. лист «Оборудование»)
        for (var m : sceneExtraSpecRows(scene)) {
            com.vjstb.ledscheme.service.SpecXlsxWriter.addRow(sheet, m.category(), m.label(), m.count(), specText("pcs"));
        }

        java.util.LinkedHashMap<String, Integer> hoists = new java.util.LinkedHashMap<>();
        for (Screen scr : scene.getScreens()) {
            if (scr.getMountType() != com.vjstb.ledscheme.model.ScreenMountType.RIGGED
                    || scr.getRiggingHoistTypeId() == null) {
                continue;
            }
            com.vjstb.ledscheme.model.HoistType hoist =
                    model.getWorkspace().hoistTypeById(scr.getRiggingHoistTypeId());
            if (hoist != null) {
                hoists.merge(hoist.getName(), scr.getRiggingPointsCount(), Integer::sum);
            }
        }
        for (var entry : hoists.entrySet()) {
            com.vjstb.ledscheme.service.SpecXlsxWriter.addRow(sheet, specText("rigging"), entry.getKey(), entry.getValue(),
                    specText("pcs"));
        }

        // Фермы -- сегменты/крепёж стыков, просуммированные по каждому профилю библиотеки
        // (см. addTrussSheet за детализацией по экранам). Сегменты -- отдельная строка НА
        // КАЖДУЮ длину куска (см. trussSegmentsByLength), не одна общая сумма -- общее число
        // сегментов бесполезно для закупки, нужно знать именно сколько кусков какой длины
        // (баг-репорт 2026-09-16 "важно видеть количества по длинам сегментов"). Крепёж -- 3
        // отдельные строки, не одна: бобышки обычно уже установлены в торцах фермы заводом
        // (не закупаются отдельно), а пальцы/шпильки -- расходники, которые нужно добрать
        // (см. javadoc TrussCalc.SPIGOTS_PER_JOINT/PINS_PER_JOINT/CLIPS_PER_JOINT).
        java.util.LinkedHashMap<String, int[]> trusses = new java.util.LinkedHashMap<>();
        java.util.LinkedHashMap<String, java.util.LinkedHashMap<Double, Integer>> trussSegmentsByLength =
                new java.util.LinkedHashMap<>();
        for (Screen scr : scene.getScreens()) {
            if (scr.getMountType() != com.vjstb.ledscheme.model.ScreenMountType.RIGGED
                    || scr.getRiggingTrussProfileId() == null) {
                continue;
            }
            com.vjstb.ledscheme.model.TrussProfile profile =
                    model.getWorkspace().trussProfileById(scr.getRiggingTrussProfileId());
            if (profile == null) {
                continue;
            }
            com.vjstb.ledscheme.service.TrussCalc.Result r = com.vjstb.ledscheme.service.TrussCalc.compute(
                    scr, model.typeOf(scr), model.getWorkspace());
            if (r.pieces() == null) {
                continue;
            }
            trusses.merge(profile.getName(),
                    new int[]{r.pinCount(), r.clipCount(), r.spigotCount()},
                    (a, bb) -> new int[]{a[0] + bb[0], a[1] + bb[1], a[2] + bb[2]});
            java.util.LinkedHashMap<Double, Integer> byLength =
                    trussSegmentsByLength.computeIfAbsent(profile.getName(), k -> new java.util.LinkedHashMap<>());
            for (com.vjstb.ledscheme.service.CableSpecCalc.Piece piece : r.pieces()) {
                byLength.merge(piece.lengthM(), piece.count(), Integer::sum);
            }
        }
        for (var entry : trusses.entrySet()) {
            String trussName = entry.getKey();
            for (var lenEntry : trussSegmentsByLength.get(trussName).entrySet()) {
                com.vjstb.ledscheme.service.SpecXlsxWriter.addRow(sheet, specText("trusses"),
                        trussName + specText("segmentsOf") + UiKit.fmt(lenEntry.getKey()) + specText("meters"), lenEntry.getValue(), specText("pcs"));
            }
            com.vjstb.ledscheme.service.SpecXlsxWriter.addRow(sheet, specText("trusses"), trussName + specText("trussPins"),
                    entry.getValue()[0], specText("pcs"));
            com.vjstb.ledscheme.service.SpecXlsxWriter.addRow(sheet, specText("trusses"), trussName + specText("trussClips"),
                    entry.getValue()[1], specText("pcs"));
            com.vjstb.ledscheme.service.SpecXlsxWriter.addRow(sheet, specText("trusses"),
                    trussName + specText("trussSpigots"), entry.getValue()[2], specText("pcs"));
        }

        // Рамы -- ОДНО общее число (вертикальные + перемычки + секции базы), не три строки, по
        // прямому указанию пользователя (2026-08-20, см. StructureCalc.Result#totalFrameCount
        // javadoc) -- физически один и тот же каталожный тип рамы.
        int structureFrames = 0;
        int structureCups = 0;
        int structureBolts = 0;
        int structureBallastContainers = 0;
        double structureBallastKg = 0;
        for (Screen scr : scene.getScreens()) {
            if (scr.getMountType() != com.vjstb.ledscheme.model.ScreenMountType.STRUCTURE) {
                continue;
            }
            com.vjstb.ledscheme.service.StructureCalc.Result r = com.vjstb.ledscheme.service.StructureCalc
                    .compute(scr, model.typeOf(scr), model.getWorkspace());
            structureFrames += r.totalFrameCount();
            structureCups += r.cupCount();
            structureBolts += r.boltCount();
            structureBallastContainers += r.ballastContainerCount();
            structureBallastKg += r.requiredBallastKg();
        }
        if (structureFrames + structureCups + structureBolts + structureBallastContainers > 0) {
            com.vjstb.ledscheme.service.SpecXlsxWriter.addRow(sheet, specText("groundSupport"), specText("frames"), structureFrames, specText("pcs"));
            com.vjstb.ledscheme.service.SpecXlsxWriter.addRow(sheet, specText("groundSupport"), specText("cups"), structureCups, specText("pcs"));
            com.vjstb.ledscheme.service.SpecXlsxWriter.addRow(sheet, specText("groundSupport"), specText("bolts"), structureBolts, specText("pcs"));
            com.vjstb.ledscheme.service.SpecXlsxWriter.addRow(sheet, specText("groundSupport"), specText("ballastContainers"),
                    structureBallastContainers, specText("piecesWithBallast") + UiKit.fmt(structureBallastKg) + specText("ballastWeightSuffix"));
        }

        // Напольный каркас (FLOOR, см. addFloorSheet) -- своя категория, НЕ слита с
        // «Конструктивом»: башенные рамы выше считаются по другим правилам, и пользователь
        // должен видеть, сколько рам уходит именно под пол. Рамы и стаканы -- по названию
        // записи библиотеки (у разных экранов могут быть разные), болты/ножки/зубы -- общими
        // суммами. Стыки не выводятся (правка пользователя 2026-10-01, см. addFloorSheet).
        java.util.LinkedHashMap<String, Integer> floorFrames = new java.util.LinkedHashMap<>();
        java.util.LinkedHashMap<String, Integer> floorCups = new java.util.LinkedHashMap<>();
        int floorBolts = 0;
        int floorLegs = 0;
        int floorTeeth = 0;
        for (Screen scr : scene.getScreens()) {
            if (scr.getMountType() != com.vjstb.ledscheme.model.ScreenMountType.FLOOR) {
                continue;
            }
            com.vjstb.ledscheme.service.FloorCalc.Result r =
                    com.vjstb.ledscheme.service.FloorCalc.compute(scr, model.typeOf(scr), model.getWorkspace());
            if (r.frameCount() > 0) {
                floorFrames.merge(floorFrameLabel(r), r.frameCount(), Integer::sum);
            }
            if (r.cupCount() > 0) {
                floorCups.merge(floorCupLabel(r), r.cupCount(), Integer::sum);
            }
            floorBolts += r.boltCount();
            floorLegs += r.legCount();
            floorTeeth += r.toothCount();
        }
        for (var entry : floorFrames.entrySet()) {
            com.vjstb.ledscheme.service.SpecXlsxWriter.addRow(sheet, specText("floorFrame"), specText("framesPrefix") + entry.getKey(),
                    entry.getValue(), specText("pcs"));
        }
        for (var entry : floorCups.entrySet()) {
            com.vjstb.ledscheme.service.SpecXlsxWriter.addRow(sheet, specText("floorFrame"),
                    specText("cupsPrefix") + entry.getKey(), entry.getValue(), specText("pcs"));
        }
        if (floorBolts > 0) {
            com.vjstb.ledscheme.service.SpecXlsxWriter.addRow(sheet, specText("floorFrame"), specText("bolts"), floorBolts, specText("pcs"));
        }
        if (floorLegs > 0) {
            com.vjstb.ledscheme.service.SpecXlsxWriter.addRow(sheet, specText("floorFrame"), specText("legs"), floorLegs, specText("pcs"));
        }
        if (floorTeeth > 0) {
            com.vjstb.ledscheme.service.SpecXlsxWriter.addRow(sheet, specText("floorFrame"), specText("teeth"), floorTeeth, specText("pcs"));
        }

        // Кабель с каталогом длин — итоговое количество кусков по длинам (с учётом сплайсовки),
        // как на листе «Коммутация — сводная»; без каталога — число линий (запрос 2026-10-04).
        for (var row : com.vjstb.ledscheme.service.SceneSpecCalc.wireSpecRows(wiring, sheets,
                model::cableLengthProfileByName, edgeColor)) {
            com.vjstb.ledscheme.service.SpecXlsxWriter.addRow(sheet, specRow(
                    new Object[]{specText("wiring"), row.label(), null, row.unit()}, row.counts()));
        }

        com.vjstb.ledscheme.service.SpecXlsxWriter.autoSizeColumns(sheet, 4 + schemaCols);
    }

    /** Спецификация коммутации: провода/линии, подписанные структурированно (N×тип)
     *  на стрелках общих схем питания/сигнала СЦЕНЫ. Два листа: «Коммутация — сводная»
     *  (минимально необходимый комплект кусков кабеля каждой длины) и «Коммутация —
     *  сплайсовка» (какие именно линии не покрылись одним куском и из чего собран их
     *  комплект — для наглядности). Каждая схема сцены — своя колонка, комплект кусков
     *  считается по схеме отдельно (запрос 2026-09-30, решение D1; расчёт — {@link
     *  com.vjstb.ledscheme.service.SceneSpecCalc#wiring}). Для типа провода с каталогом
     *  длин в библиотеке (см. model.CableLengthProfile — однородный кабель) связь
     *  комплектуется минимально необходимым набором кусков каталога, иначе, если это
     *  зарегистрированный переходник (см. model.CableType) с фиксированной длиной,
     *  показывается она; иначе — свободный текст, просто количество и метраж. */
    private void addWiringSheets(Workbook wb,
            com.vjstb.ledscheme.service.SceneSpecCalc.Wiring wiring,
            List<com.vjstb.ledscheme.service.SceneSpecCalc.Column> columns) {
        int n = columns.size();

        String[] purchaseHeaders = new String[3 + n + 1];
        purchaseHeaders[0] = specText("diagram");
        purchaseHeaders[1] = specText("cableType");
        purchaseHeaders[2] = specText("pieceLengthM");
        for (int i = 0; i < n; i++) {
            purchaseHeaders[3 + i] = columns.get(i).title();
        }
        purchaseHeaders[3 + n] = specText("note");
        Sheet purchase = com.vjstb.ledscheme.service.SpecXlsxWriter.addSheet(wb, specText("wiringSummary"),
                purchaseHeaders);
        Sheet splices = com.vjstb.ledscheme.service.SpecXlsxWriter.addSheet(wb, specText("wiringSplices"),
                schemaColumnHeaders(columns, specText("diagram"), specText("cableType"), specText("requiredLineLengthM"), specText("kitContents")));

        for (var row : wiring.purchase()) {
            Object[] cells = new Object[3 + n + 1];
            cells[0] = row.modeLabel();
            cells[1] = row.wireType();
            cells[2] = row.lengthM();
            for (int i = 0; i < n; i++) {
                cells[3 + i] = com.vjstb.ledscheme.service.SceneSpecCalc.cell(row.counts(), i);
            }
            cells[3 + n] = row.note();
            com.vjstb.ledscheme.service.SpecXlsxWriter.addRow(purchase, cells);
        }
        for (var row : wiring.splices()) {
            com.vjstb.ledscheme.service.SpecXlsxWriter.addRow(splices, specRow(
                    new Object[]{row.modeLabel(), row.wireType(), row.rawLengthM(), row.kit()}, row.lineCounts()));
        }

        if (wiring.uncountedEdges() > 0) {
            Object[] cells = new Object[3 + n + 1];
            cells[3 + n] = wiring.uncountedEdges() + specText("connectionsWithoutStructuredLabelsExcluded");
            com.vjstb.ledscheme.service.SpecXlsxWriter.addRow(purchase, cells);
        }

        com.vjstb.ledscheme.service.SpecXlsxWriter.autoSizeColumns(purchase, 4 + n);
        com.vjstb.ledscheme.service.SpecXlsxWriter.autoSizeColumns(splices, 4 + n);
    }

}
