package com.vjstb.ledscheme.service;

import static com.vjstb.ledscheme.i18n.ModelMessages.modelMessage;

import com.vjstb.ledscheme.model.CabinetInstance;
import com.vjstb.ledscheme.model.CabinetType;
import com.vjstb.ledscheme.model.ControllerInstance;
import com.vjstb.ledscheme.model.Scene;
import com.vjstb.ledscheme.model.Screen;
import com.vjstb.ledscheme.model.SignalChain;
import com.vjstb.ledscheme.model.Workspace;

import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Экспорт шаблона расключения ОДНОГО экрана в бинарный формат NovaLCT (.scr) —
 * зеркало {@link NovaLctScrParser} в обратную сторону.
 *
 * <p><b>Standard Screen — статус: ПОЛНОСТЬЮ РЕШЕНО.</b> Формат подтверждён
 * ДО ПОСЛЕДНЕГО БАЙТА: побайтовое сравнение контролируемых образцов (различающихся
 * ровно одним параметром каждый — карта/порт/размер кабинета/координата экрана)
 * дало 100% побайтовое совпадение с РЕАЛЬНЫМИ файлами NovaLCT — и на тривиальном 1×1 экране,
 * и на сложном 4×3 с непростой (не построчной) цепочкой на 11 кабинетов. Обе
 * контрольные суммы (простая сумма байт, не CRC — см. комментарии у их вычисления
 * в {@link #writeStandardCore}), порядок кабинетных записей (COLUMN-MAJOR, см.
 * {@link #orderedCells}) и номер "Receiving Card" пропущенной ячейки (0,0)
 * (см. {@code originSeq} в {@link #writeStandardCore}) — всё подтверждено. Пользователь
 * подтвердил успешную загрузку сгенерированного файла в реальную NovaLCT (Load
 * from File) с полностью правильным порядком расключения всех кабинетов.
 *
 * <p><b>Complex Screen — статус: ПОЛНОСТЬЮ РЕШЕНО.</b> Раньше считался best-effort
 * (один образец, заголовок понят лишь частично, чек-сумма не найдена) — оказалось
 * ошибочно: сверка с реальными файлами показала, что преамбула
 * та же, что и у Standard Screen (оба — разные типы экрана в одном
 * общем контейнере), и делит с ним всю преамбулу/обе контрольные суммы/
 * {@link #TAIL_FOOTER}. Подтверждено побайтово ДВУМЯ реальными файлами NovaLCT
 * (экран 4×6, 24 приёмных карты, нижний ряд 128×64, отличаются ровно одним
 * Ethernet-портом) — см. {@link #writeComplex} и
 * {@code NovaLctComplexScrWriterTest}. Единственное НЕ проверенное реальным
 * образцом — {@code XInPort}/{@code YInPort} (в обоих образцах 0, назначение для
 * ненулевых значений неизвестно) и порядок карт при НЕСКОЛЬКИХ цепочках/портах на
 * одном Complex-экране (образец содержал ровно одну цепочку).
 *
 * <p>NovaLCT реально использует ДВЕ структурно разные раскладки байт под одним
 * и тем же расширением .scr:
 * <ul>
 *   <li><b>Standard Screen</b> ({@link #writeStandard}) — ровная прямоугольная
 *   сетка одинаковых кабинетов, каждый адресуется ПАРОЙ (row,col), 17-байтная
 *   запись с 6-байтовым якорем (см. {@link #buildAnchor}). Кабинет (row=0,col=0)
 *   в разобранных образцах ни разу не хранился отдельной записью — этот метод
 *   повторяет то же самое ТОЛЬКО если у этой ячейки вообще есть разрешимая
 *   цепочка.</li>
 *   <li><b>Complex Screen</b> ({@link #writeComplex}) — произвольные (в т.ч.
 *   разного размера/неровно расположенные) прямоугольники, каждый кабинет несёт
 *   ЯВНЫЕ пиксельные X/Y/Width/Height, а также СВОЙ card/port/seq (см. javadoc
 *   метода) — 16-байтная запись без 6-байтового якоря Standard-формата. Выбор
 *   формата — автоматический (см. {@link #write}), по факту, ровная ли сетка
 *   у экрана.</li>
 * </ul>
 */
public final class NovaLctScrWriter {

    private static final byte[] MAGIC = {'D', 'S', 'C', 'I'};

    /** 6-байтовый "якорь" перед каждой кабинетной записью И перед хвостовым JSON —
     *  ИЗНАЧАЛЬНО считался фиксированной константой {@code 00 80 00 80 00 01}
     *  (собрано по образцам с кабинетом 128×128) — ОШИБОЧНО: контролируемый образец
     *  с кабинетом 250×250 показал якорь {@code 00 FA 00 FA 00 01} (0xFA=250) —
     *  байты 1 и 3 это ШИРИНА и ВЫСОТА кабинета в пикселях, а не константа 128.
     *  <b>Кодировка — LE16 (байты 1..2 и 3..4)</b>: при <256 px старший байт 0, поэтому на
     *  образцах (128/192/250) это выглядело как «однобайтовое значение с нулевым префиксом»;
     *  кабинет 320 px при однобайтовой записи превращался в 64 (баг-репорт 2026-10-20).
     *  ВЫВЕДЕНО из структуры записи (все числа LE16); подтверждено загрузкой в
     *  NovaLCT экспорта с кабинетами 320×320 / 320×240 (2026-10-20). Байт 5 (флаг) — считался 0x01 при 0 записей и 0xFF
     *  при их наличии (по одному старому образцу 4×2/7 записей) — ОПРОВЕРГНУТО
     *  более надёжным новым образцом (4×3, 11 записей со сложной цепочкой,
     *  сверено побайтово): там байт = 0x01 ВО ВСЕХ 11 записях И в хвосте. В
     *  однoэкранном/несгруппированном случае байт = 0x01 всегда — подтверждено
     *  на нескольких реальных образцах, эта часть НЕ под вопросом.
     *
     * <p><b>Известная нерешённая проблема (см. NOVALCT_EXPORT.md)</b>: у
     * {@code splitSeparateGrouped}-групп (несколько экранов проекта слиты в один
     * NovaLCT-экран) реальный образец (2 экрана: Left отдельно, Center+Right
     * группой из 14×8 с 20 blank-ячейками) показывает НЕКОНСИСТЕНТНЫЕ результаты
     * побайтовой сверки МЕЖДУ РАЗНЫМИ прогонами этой сессии: в одном прогоне —
     * anchor[5]=0xFF у ВСЕХ 20 blank-записей (card=0xFF) и НИ У ОДНОЙ обычной; в
     * другом (тем же кодом, предположительно с устаревшей пересобранной jar,
     * см. баг с maven-shade-plugin в этой же сессии) — 0xFF у row==0 лишь части
     * колонок, включая обычные (не blank) записи, а часть blank-записей — 0x01.
     * Причина расхождения МЕЖДУ прогонами не выяснена (вероятно кэш сборки, но не
     * подтверждено намеренно повторным чистым прогоном) — пока оставлена
     * подтверждённая для одноэкранного случая константа 0x01 везде, это даёт от
     * 20 до 24 расходящихся байт против реального файла именно для этой группы
     * (остальное — card/port/seq/координаты/чек-суммы каждой записи, порядок
     * экранов, номера отдающих карт — сходится точно). Если после этого
     * загрузка в реальную NovaLCT всё ещё падает — нужен второй реальный образец
     * (в идеале с ДРУГОЙ раскладкой колонок/портов) для чистой, воспроизводимой
     * сверки без риска спутать со сборочным кэшем. */
    private static byte[] buildAnchor(int cabinetWidthPx, int cabinetHeightPx) {
        // Ширина/высота — LE16 (байты 1..2 и 3..4), а НЕ «однобайтовое значение с нулевым префиксом»:
        // баг-репорт — кабинет 320×320 после загрузки в NovaLCT стал 64×64 (320 & 0xff = 64),
        // 320×240 → 64×240. Нулевые байты 2 и 4 у всех прежних образцов (кабинеты < 256 px) — это
        // и есть старшие байты LE16, как у всех остальных числовых полей записи (seq/x/y).
        return new byte[]{
                0x00, (byte) (cabinetWidthPx & 0xff), (byte) ((cabinetWidthPx >> 8) & 0xff),
                (byte) (cabinetHeightPx & 0xff), (byte) ((cabinetHeightPx >> 8) & 0xff),
                0x01,
        };
    }

    /** Постоянный 173-байтный "хвост после хвоста" — ПОСЛЕ JSON warp-маркера, а не
     *  сразу после последней кабинетной записи (это отдельный, ранее вообще
     *  не замеченный блок: предыдущий анализ ошибочно считал, что файл кончается
     *  сразу после {@code "]"} JSON-массива). Побайтово идентичен в обоих образцах
     *  (1×1 пустой экран и 4×2 сетка) — при том, что итоговая длина файла и
     *  позиция JSON у них совершенно разные — т.е. это чистая константа
     *  фиксированной длины, не зависящая от содержимого экрана. Первый экспорт
     *  этим writer'ом (без этого блока — файл получался на 173 байта короче
     *  реального) реальный NovaLCT отклонил как "Failed to load screen information
     *  file!" — этот пропуск, скорее всего, и был основной причиной. */
    private static final byte[] TAIL_FOOTER = buildTailFooter();

    private static byte[] buildTailFooter() {
        byte[] f = new byte[173];
        f[0] = (byte) 0xea;
        f[1] = 0x03;
        f[2] = (byte) 0xe7;
        f[132] = 0x01;
        f[134] = 0x01;
        f[136] = 0x01;
        f[137] = (byte) 0xe4;
        return f;
    }

    /** Длина преамбулы ОДНОЭКРАННОГО Standard Screen файла (от начала MAGIC до
     *  первого 6-байтового якоря записи/хвоста) — подтверждено ПОБАЙТОВЫМ сравнением
     *  двух реальных образцов (1×1 пустой экран и 4×2 сетка): несмотря на радикально
     *  разный размер экрана и итоговую длину файла (587 vs 706 байт), это смещение
     *  ТОЧНО совпало в обоих (0x154) — преамбула фиксированного размера, не растёт
     *  с числом кабинетов. Из её 340 байт 328 оказались побитово идентичны в обоих
     *  образцах (см. HEADER_* поля ниже для расшифрованных полей внутри неё). */
    private static final int HEADER_LEN = 0x154;

    private NovaLctScrWriter() {
    }

    /** Пакетно-видимый (не private) — переиспользуется {@link NovaLctControllerResolver}/
     *  {@link NovaLctCombineHelper} для сборки контроллер-центричного экспорта без
     *  привязки к одному {@link Screen}.
     *
     * <p><b>{@code card = 0xFF (255)}</b> — ПОДТВЕРЖДЁННЫЙ (не догадка) сентинел
     * "blank"/"нет платы": найден побайтовым разбором реального файла NovaLCT
     * ({@code 111.scr}, прислан пользователем, сохранён самой NovaLCT из
     * конфигурации "несколько экранов одного типа кабинета внутри границ одного
     * NovaLCT-экрана" — ровно та же реальная задача, что решает
     * {@link NovaLctCombineHelper#combine}). Остальные поля такой записи (port/seq)
     * пишутся по той же формуле, что и обычная запись — значения не важны, т.к. у
     * записи нет реальной платы (см. {@link NovaLctCombineHelper#combine}). */
    record Rec(int row, int col, int card, int port, int seq) {
    }

    /** Ключ ячейки сетки для контроллер-центричной сборки (см. {@link #writeStandardCore},
     *  {@link NovaLctCombineHelper}) — тот же (col,row), что и в {@link Rec}, но как
     *  самостоятельный ключ карты, не завязанный на конкретный {@link CabinetInstance}
     *  одного экрана. */
    record CellKey(int col, int row) {
    }

    /** Контроллер-центричная версия {@link #hasUnwiredCabinets} — true, если на
     *  КАКОМ-ЛИБО из экранов, затронутых {@code controller} (см.
     *  {@link NovaLctControllerResolver#resolve}), есть видимый кабинет, которого
     *  нет среди резолвнутых для ЭТОГО контроллера записей. Кабинет, реально
     *  расключённый через ДРУГОЙ контроллер той же сцены (экран может делить
     *  контроллеры), тоже попадёт в это предупреждение — по сути "этот контроллер
     *  не покрывает весь экран целиком", что для пользователя достаточно честная
     *  формулировка без отдельного различения причины. */
    public static boolean hasUnwiredCabinetsForController(Scene scene, ControllerInstance controller,
                                                           AppModel model) {
        List<NovaLctControllerResolver.CabinetRec> recs = NovaLctControllerResolver.resolve(scene, controller, model);
        Map<Screen, java.util.Set<CellKey>> byScreen = new HashMap<>();
        for (NovaLctControllerResolver.CabinetRec r : recs) {
            byScreen.computeIfAbsent(r.sourceScreen(), s -> new java.util.HashSet<>()).add(new CellKey(r.col(), r.row()));
        }
        for (Map.Entry<Screen, java.util.Set<CellKey>> entry : byScreen.entrySet()) {
            Screen screen = entry.getKey();
            java.util.Set<CellKey> wired = new java.util.HashSet<>(entry.getValue());
            // Модульный экран (трек D): карта представлена в сетке NovaLCT первым модулем, остальные её модули
            // расключены вместе с ней — не «потеряны».
            for (var card : screen.getReceiverCards()) {
                List<CabinetInstance> mods = ChainLinks.cabinetsOf(screen, card.getId());
                if (!mods.isEmpty()
                        && wired.contains(new CellKey(mods.get(0).getColIndex(), mods.get(0).getRowIndex()))) {
                    for (CabinetInstance m : mods) {
                        wired.add(new CellKey(m.getColIndex(), m.getRowIndex()));
                    }
                }
            }
            for (CabinetInstance cab : screen.getCabinets()) {
                if (!cab.isHidden() && !wired.contains(new CellKey(cab.getColIndex(), cab.getRowIndex()))) {
                    return true;
                }
            }
        }
        return false;
    }

    /** true, если хотя бы один видимый кабинет экрана не входит ни в одну сигнальную
     *  цепочку с назначенным портом — тогда шаблон будет неполным (см. класс-javadoc):
     *  вызывающий код должен явно предупредить пользователя перед экспортом. */
    public static boolean hasUnwiredCabinets(Screen screen, Scene scene, Workspace workspace) {
        var covered = coveredCabinets(screen, scene, workspace);
        return screen.getCabinets().stream().anyMatch(c -> !c.isHidden() && !covered.contains(c.getId()));
    }

    /** Signal patch completeness in the same units used for the NovaLCT export check. */
    public static Double patchedPercent(Screen screen, Scene scene, Workspace workspace) {
        var covered = coveredCabinets(screen, scene, workspace);
        int total = 0, assigned = 0;
        for (var cabinet : screen.getCabinets()) {
            if (cabinet.isHidden()) continue;
            total++;
            if (covered.contains(cabinet.getId())) assigned++;
        }
        return total == 0 ? null : 100.0 * assigned / total;
    }

    private static java.util.Set<String> coveredCabinets(Screen screen, Scene scene, Workspace workspace) {
        Map<String, Rec> byId = resolve(screen, scene, workspace);
        java.util.Set<String> covered = new java.util.HashSet<>(byId.keySet());
        // Модульный экран (трек D): в цепочке порта стоит карта, а в сетке NovaLCT она представлена одной ячейкой
        // (первый модуль) — остальные модули карты расключены вместе с ней, а не «потеряны».
        for (var card : screen.getReceiverCards()) {
            List<CabinetInstance> mods = ChainLinks.cabinetsOf(screen, card.getId());
            if (!mods.isEmpty() && byId.containsKey(mods.get(0).getId())) {
                for (CabinetInstance m : mods) {
                    covered.add(m.getId());
                }
            }
        }
        return covered;
    }

    private static Map<String, Rec> resolve(Screen screen, Scene scene, Workspace workspace) {
        Map<String, Rec> byCabinetId = new HashMap<>();
        List<SignalChain> chains = scene != null ? scene.getSignalChains() : List.of();
        for (SignalChain chain : chains) {
            Integer port = chain.getPortNumber();
            if (port == null) {
                continue;
            }
            int[] cardPort = workspace != null ? ScreenLogic.cardAndLocalPort(screen, workspace, port) : new int[]{0, 0};
            if (cardPort == null) {
                continue;
            }
            List<String> ids = chain.getCabinetInstanceIds();
            for (int seq = 0; seq < ids.size(); seq++) {
                CabinetInstance cab = ChainLinks.anchorCabinet(screen, ids.get(seq));
                if (cab == null || cab.isHidden()) {
                    continue;
                }
                byCabinetId.put(cab.getId(), new Rec(cab.getRowIndex(), cab.getColIndex(), cardPort[0], cardPort[1], seq));
            }
        }
        return byCabinetId;
    }

    /** Собирает шаблон расключения ОДНОГО экрана в бинарный .scr — автоматически
     *  выбирает Standard- или Complex-раскладку (см. class-javadoc) по факту, ровная
     *  ли сетка кабинетов у экрана (см. {@link ScreenLogic#isUniformRectangularGrid}) —
     *  вызывающему коду (диалогу экспорта) не нужно знать про формат заранее. */
    public static byte[] write(Screen screen, Scene scene, Workspace workspace) {
        NovaLctModularGrid modular = NovaLctModularGrid.of(screen, workspace);
        if (modular != null) {
            return writeModular(modular, modular.wire(resolve(screen, scene, workspace), screen), null);
        }
        CabinetType defaultType = workspace != null ? workspace.cabinetTypeById(screen.getCabinetTypeId()) : null;
        if (defaultType != null && !ScreenLogic.isUniformRectangularGrid(screen, defaultType, workspace,
                portKeysOf(resolve(screen, scene, workspace)))) {
            return writeComplex(screen, scene, workspace, defaultType);
        }
        return writeStandard(screen, scene, workspace);
    }

    /** Ключ порта (карта:порт) по id кабинета — для проверки «один размер на порт»
     *  ({@link ScreenLogic#isUniformRectangularGrid(Screen, CabinetType, Workspace, Map)}).
     *  Blank-записи ({@code card=0xFF}) и сюда не попадают — {@link #resolve} их не строит. */
    private static Map<String, String> portKeysOf(Map<String, Rec> resolved) {
        Map<String, String> keys = new HashMap<>();
        for (Map.Entry<String, Rec> e : resolved.entrySet()) {
            keys.put(e.getKey(), e.getValue().card() + ":" + e.getValue().port());
        }
        return keys;
    }

    /** То же для резолвнутых записей контроллера ({@link NovaLctControllerResolver.CabinetRec}). */
    public static Map<String, String> portKeysOf(Screen screen, List<NovaLctControllerResolver.CabinetRec> recs) {
        Map<String, String> keys = new HashMap<>();
        for (NovaLctControllerResolver.CabinetRec r : recs) {
            if (r.sourceScreen() != screen) {
                continue;
            }
            CabinetInstance cab = screen.cabinetAt(r.row(), r.col());
            if (cab != null) {
                keys.put(cab.getId(), r.cardIndex() + ":" + r.portInPool());
            }
        }
        return keys;
    }

    /** Пиксельный размер каждой ВИДИМОЙ ячейки экрана по её эффективному типу
     *  (переопределение типа кабинета, см. {@link ScreenLogic#effectiveType}) — для
     *  Standard-записи размер по портам (см. {@link #writeCabinetRecords}). */
    static Map<CellKey, int[]> cellSizesOf(Screen screen, Workspace workspace) {
        CabinetType defaultType = workspace != null ? workspace.cabinetTypeById(screen.getCabinetTypeId()) : null;
        Map<CellKey, int[]> sizes = new HashMap<>();
        for (CabinetInstance cab : screen.getCabinets()) {
            if (cab.isHidden()) {
                continue;
            }
            CabinetType eff = ScreenLogic.effectiveType(cab, defaultType, workspace);
            if (eff != null) {
                sizes.put(new CellKey(cab.getColIndex(), cab.getRowIndex()),
                        new int[]{eff.getResolutionWidth(), eff.getResolutionHeight()});
            }
        }
        return sizes;
    }

    /** true — для ЭТОГО экрана экспорт пойдёт по Complex-раскладке (см. write) —
     *  вызывающий UI должен явно предупредить пользователя, что этот путь разобран
     *  всего по одному образцу и рискованнее обычного (см. class-javadoc). */
    public static boolean isComplexExport(Screen screen, Workspace workspace) {
        NovaLctModularGrid modular = NovaLctModularGrid.of(screen, workspace);
        if (modular != null) {
            return !modular.complexReasons(null).isEmpty();
        }
        CabinetType defaultType = workspace != null ? workspace.cabinetTypeById(screen.getCabinetTypeId()) : null;
        return defaultType == null || !ScreenLogic.isUniformRectangularGrid(screen, defaultType, workspace);
    }

    /** То же, но для ОДНОЭКРАННОГО контроллер-центричного экспорта
     *  ({@link #writeForResolvedScreen}), где известно, на какой порт какой кабинет
     *  расключён — Standard хранит размер на порт, поэтому кабинеты разных портов
     *  могут иметь разное разрешение, не уходя в Complex. */
    /** Причины, по которым экран нельзя записать как обычный (Standard), — для диалога «как
     *  прописывать экран». Пустой список — экран годится для Standard. {@code recs == null} —
     *  режим без карты портов (одно разрешение на весь экран), иначе размер сверяется по портам
     *  (см. {@link ScreenLogic#complexReasons}). */
    public static List<String> complexReasons(Screen screen, List<NovaLctControllerResolver.CabinetRec> recs,
                                               Workspace workspace) {
        NovaLctModularGrid modular = NovaLctModularGrid.of(screen, workspace);
        if (modular != null) {
            return modular.complexReasons(recs != null ? modular.wire(screen, recs) : null);
        }
        CabinetType defaultType = workspace != null ? workspace.cabinetTypeById(screen.getCabinetTypeId()) : null;
        if (defaultType == null) {
            return List.of(modelMessage("nova.missingType"));
        }
        return ScreenLogic.complexReasons(screen, defaultType, workspace,
                recs != null ? portKeysOf(screen, recs) : null);
    }

    public static boolean isComplexExport(Screen screen, List<NovaLctControllerResolver.CabinetRec> recs,
                                           Workspace workspace) {
        NovaLctModularGrid modular = NovaLctModularGrid.of(screen, workspace);
        if (modular != null) {
            return !modular.complexReasons(modular.wire(screen, recs)).isEmpty();
        }
        CabinetType defaultType = workspace != null ? workspace.cabinetTypeById(screen.getCabinetTypeId()) : null;
        return defaultType == null
                || !ScreenLogic.isUniformRectangularGrid(screen, defaultType, workspace, portKeysOf(screen, recs));
    }

    /** Контроллер-центричный экспорт РОВНО ОДНОГО экрана — использует уже
     *  разрешённые {@link NovaLctControllerResolver.CabinetRec} (сквозная по сцене
     *  нумерация портов через {@link AppModel#portOffsetOf}), а НЕ
     *  {@link #write(Screen, Scene, Workspace)}, который резолвит цепочки сам через
     *  {@link ScreenLogic#cardAndLocalPort}.
     *
     * <p><b>Зачем (баг-репорт)</b>: {@code cardAndLocalPort} суммирует ТОЛЬКО
     * контроллеры, физически лежащие под самим экраном, и отсчитывает локальный
     * порт с нуля. Если контроллер экрана не первый в сцене, а scene-wide номер
     * порта его цепочек больше его собственной ёмкости портов (напр. второй
     * MCTRL4k: цепочки на портах 17..32 при ёмкости 16), {@code cardAndLocalPort}
     * возвращает {@code null} для КАЖДОЙ цепочки — и {@link #write} отдаёт .scr
     * вообще без кабинетных записей, который реальная NovaLCT отклоняет при
     * импорте ("Failed to load screen information file!"). Реальный случай: проект
     * с 4 контроллерами MCTRL4k, по одному на экран — грузился только экран
     * первого контроллера. Резолвер ({@link NovaLctControllerResolver}) считает
     * смещение порта правильно, здесь его результат и используется напрямую.
     *
     * <p>Standard/Complex выбирается так же, как в {@link #write}. {@code recs}
     * относятся к одному {@code screen} (вызывающий код —
     * {@code NovaLctControllerExportDialog} — заходит сюда только когда
     * {@code involvedScreens.size() == 1}); записи с другого экрана игнорируются. */
    public static byte[] writeForResolvedScreen(Screen screen, List<NovaLctControllerResolver.CabinetRec> recs,
                                                 Workspace workspace) {
        return writeForResolvedScreen(screen, recs, workspace, null);
    }

    /** {@code forceComplex}: {@code null} — вид записи по критериям, {@code TRUE}/{@code FALSE} —
     *  пользователь выбрал в диалоге «как прописывать экран» (Complex / обычный); без типа
     *  кабинета Complex записать нельзя, поэтому выбор игнорируется. */
    public static byte[] writeForResolvedScreen(Screen screen, List<NovaLctControllerResolver.CabinetRec> recs,
                                                 Workspace workspace, Boolean forceComplex) {
        NovaLctModularGrid modular = NovaLctModularGrid.of(screen, workspace);
        if (modular != null) {
            return writeModular(modular, modular.wire(screen, recs), forceComplex);
        }
        CabinetType defaultType = workspace != null ? workspace.cabinetTypeById(screen.getCabinetTypeId()) : null;
        if (defaultType != null && (forceComplex != null ? forceComplex
                : !ScreenLogic.isUniformRectangularGrid(screen, defaultType, workspace,
                portKeysOf(screen, recs)))) {
            return writeComplexCore(complexCardsFromRecs(screen, recs, workspace, defaultType));
        }
        return writeStandardFromRecs(screen, recs, workspace);
    }

    /** Standard-ветка {@link #writeForResolvedScreen} — та же логика, что у
     *  {@link #writeStandard} (включая явные blank-записи {@code card=0xFF} для
     *  скрытых ячеек), но сетка (col,row)→{@link Rec} берётся из уже разрешённых
     *  {@link NovaLctControllerResolver.CabinetRec}, а не из {@link #resolve}. */
    private static byte[] writeStandardFromRecs(Screen screen, List<NovaLctControllerResolver.CabinetRec> recs,
                                                 Workspace workspace) {
        ScreenBlock b = resolvedStandardScreen(screen, recs, workspace);
        return writeStandardCore(b.cols(), b.rows(), b.cabW(), b.cabH(), b.screenXPx(), b.cells(),
                cellSizesOf(screen, workspace));
    }

    /** Complex-ветка {@link #writeForResolvedScreen} — пиксельная геометрия карт
     *  считается по {@link CabinetInstance} экрана (тот же расчёт, что у
     *  {@link #writeComplex}), а card/port/seq берутся из уже разрешённых
     *  {@link NovaLctControllerResolver.CabinetRec}. Порядок карт совпадает с тем,
     *  что дал бы {@link #writeComplex}: резолвер обходит цепочки сцены и кабинеты
     *  внутри цепочки в том же порядке, {@code seq} тоже per-chain от 0. */
    private static List<ComplexCard> complexCardsFromRecs(Screen screen,
                                                          List<NovaLctControllerResolver.CabinetRec> recs,
                                                          Workspace workspace, CabinetType defaultType) {
        int nativeCellW = defaultType.getResolutionWidth();
        int nativeCellH = defaultType.getResolutionHeight();
        List<ComplexCard> cards = new ArrayList<>();
        for (NovaLctControllerResolver.CabinetRec r : recs) {
            if (r.sourceScreen() != screen) {
                continue;
            }
            CabinetInstance cab = screen.cabinetAt(r.row(), r.col());
            if (cab == null || cab.isHidden()) {
                continue;
            }
            CabinetType eff = ScreenLogic.effectiveType(cab, defaultType, workspace);
            int x = (int) Math.round(cab.getColIndex() * nativeCellW
                    + ScreenLogic.offsetPx(cab.getOffsetXMm(), nativeCellW, defaultType.getWidthMm()));
            int y = (int) Math.round(cab.getRowIndex() * nativeCellH
                    + ScreenLogic.offsetPx(cab.getOffsetYMm(), nativeCellH, defaultType.getHeightMm()));
            int w = eff != null ? eff.getResolutionWidth() : nativeCellW;
            int h = eff != null ? eff.getResolutionHeight() : nativeCellH;
            cards.add(new ComplexCard(x, y, w, h, r.cardIndex(), r.portInPool(), r.seq()));
        }
        return cards;
    }

    /** Модульный экран (docs/receiver-cards, трек E): «кабинеты» NovaLCT — приёмные карты (и обычные кабинеты смешанного
     *  экрана), каждый размером с прямоугольник своих модулей в px. {@code forceComplex}: {@code null} — вид по
     *  критериям ({@link NovaLctModularGrid#complexReasons}), иначе выбор пользователя. Принудительный Standard при
     *  неровной укладке пишется по индексам сетки карт — положения и размеры в NovaLCT тогда не реальные, о чём
     *  предупреждает диалог выбора вида. Для немодульных экранов не вызывается — их байты не меняются. */
    private static byte[] writeModular(NovaLctModularGrid modular, List<NovaLctModularGrid.Wired> wired,
                                       Boolean forceComplex) {
        boolean complex = forceComplex != null ? forceComplex : !modular.complexReasons(wired).isEmpty();
        if (complex) {
            return writeComplexCore(complexCardsOfWired(wired));
        }
        return writeStandardCore(modular.cols(), modular.rows(), modular.cabW(), modular.cabH(), 0,
                modular.cells(wired), modular.cellSizes());
    }

    /** Complex-записи карт: пиксельный прямоугольник карты, порт и номер в цепочке; порядок — как у резолвера. */
    private static List<ComplexCard> complexCardsOfWired(List<NovaLctModularGrid.Wired> wired) {
        List<ComplexCard> cards = new ArrayList<>();
        for (NovaLctModularGrid.Wired w : wired) {
            NovaLctModularGrid.UnitRect u = w.unit();
            cards.add(new ComplexCard(u.x(), u.y(), u.w(), u.h(), w.card(), w.port(), w.seq()));
        }
        return cards;
    }

    /** Левый верхний угол (px) расключённых {@code recs} модульного экрана — подстановка по умолчанию для положения
     *  куска экрана на канвасе NovaLCT; {@code null}, если экран немодульный (тогда считает вызывающий по сетке). */
    public static int[] modularOriginPx(Screen screen, List<NovaLctControllerResolver.CabinetRec> recs,
                                        Workspace workspace) {
        NovaLctModularGrid modular = NovaLctModularGrid.of(screen, workspace);
        return modular != null ? NovaLctModularGrid.originOf(modular.wire(screen, recs)) : null;
    }

    /** true — экран модульный (хоть одна видимая ячейка с типом-модулем): NovaLCT получит карты, а не модули. */
    public static boolean isModularScreen(Screen screen, Workspace workspace) {
        return screen != null && workspace != null && ScreenModules.of(screen, workspace).isModular();
    }

    /** Контроллер-центричный экспорт ЧАСТИ экрана, расключённого НЕСКОЛЬКИМИ
     *  контроллерами сцены (см. {@link NovaLctControllerResolver#controllersWiringScreen}).
     *  В отличие от {@link #writeForResolvedScreen} (пишет полную сетку экрана и
     *  для не покрытых этим контроллером ВИДИМЫХ ячеек не пишет ничего — файл с
     *  «дырами» в сетке NovaLCT отклоняет), здесь берётся ГАБАРИТНЫЙ прямоугольник
     *  ячеек этого контроллера и пере-индексируется в собственную локальную сетку
     *  {@code (0,0)..(localCols-1, localRows-1)}. Не покрытые ячейки ВНУТРИ этого
     *  прямоугольника (L-образная зона и т.п.) получают подтверждённый blank-сентинел
     *  {@code card=0xFF} — как вырезы/{@code combine}.
     *
     * <p>{@code offsetXPx}/{@code offsetYPx} — положение левого верхнего угла куска
     * на общем контент-канвасе NovaLCT (поле Coordinate X/Y). Вызывающий диалог
     * подставляет {@code minCol×cabW}/{@code minRow×cabH} и даёт пользователю
     * изменить (режим «сохранить положение») либо передаёт {@code 0,0} (режим
     * «отдельный screen»).
     *
     * <p>Формат: <b>Standard</b> (Coordinate X в заголовке), если {@code offsetYPx == 0}
     * и кусок — ровный прямоугольник одинаковых кабинетов без свободных смещений
     * (Standard Screen не хранит Y-координату экрана — только X). Иначе —
     * <b>Complex</b>, где Y (и любой ненулевой X/сдвиг) вписывается прямо в
     * пиксельные X/Y каждой карты. */
    public static byte[] writeResolvedSubScreen(Screen screen, List<NovaLctControllerResolver.CabinetRec> recs,
                                                 Workspace workspace, int offsetXPx, int offsetYPx) {
        List<NovaLctControllerResolver.CabinetRec> mine = new ArrayList<>();
        for (NovaLctControllerResolver.CabinetRec r : recs) {
            if (r.sourceScreen() == screen) {
                mine.add(r);
            }
        }
        if (mine.isEmpty()) {
            return writeForResolvedScreen(screen, recs, workspace);
        }

        // Модульный экран: «кабинеты» NovaLCT — карты. Кусок всегда пишется как Complex с пиксельными прямоугольниками
        // карт относительно левого верхнего угла куска (Standard-укладка куска из карт не проверена загрузкой).
        NovaLctModularGrid modular = NovaLctModularGrid.of(screen, workspace);
        if (modular != null) {
            List<NovaLctModularGrid.Wired> wired = modular.wire(screen, mine);
            int[] origin = NovaLctModularGrid.originOf(wired);
            List<ComplexCard> cards = new ArrayList<>();
            for (NovaLctModularGrid.Wired w : wired) {
                NovaLctModularGrid.UnitRect u = w.unit();
                cards.add(new ComplexCard(u.x() - origin[0] + offsetXPx, u.y() - origin[1] + offsetYPx, u.w(), u.h(),
                        w.card(), w.port(), w.seq()));
            }
            return writeComplexCore(cards);
        }

        int minCol = Integer.MAX_VALUE;
        int minRow = Integer.MAX_VALUE;
        int maxCol = 0;
        int maxRow = 0;
        for (NovaLctControllerResolver.CabinetRec r : mine) {
            minCol = Math.min(minCol, r.col());
            maxCol = Math.max(maxCol, r.col());
            minRow = Math.min(minRow, r.row());
            maxRow = Math.max(maxRow, r.row());
        }
        int localCols = maxCol - minCol + 1;
        int localRows = maxRow - minRow + 1;

        CabinetType defaultType = workspace != null ? workspace.cabinetTypeById(screen.getCabinetTypeId()) : null;
        int cabW = defaultType != null ? defaultType.getResolutionWidth() : 128;
        int cabH = defaultType != null ? defaultType.getResolutionHeight() : 128;

        boolean pieceUniform = defaultType != null;
        for (NovaLctControllerResolver.CabinetRec r : mine) {
            CabinetInstance cab = screen.cabinetAt(r.row(), r.col());
            if (cab == null) {
                continue;
            }
            if (cab.getOffsetXMm() != 0 || cab.getOffsetYMm() != 0) {
                pieceUniform = false;
            }
            CabinetType eff = ScreenLogic.effectiveType(cab, defaultType, workspace);
            if (eff != null && defaultType != null && !eff.getId().equals(defaultType.getId())) {
                pieceUniform = false;
            }
        }

        if (offsetYPx == 0 && pieceUniform) {
            Map<CellKey, Rec> byCell = new HashMap<>();
            for (NovaLctControllerResolver.CabinetRec r : mine) {
                int lc = r.col() - minCol;
                int lr = r.row() - minRow;
                byCell.put(new CellKey(lc, lr), new Rec(lr, lc, r.cardIndex(), r.portInPool(), r.seq()));
            }
            for (int lc = 0; lc < localCols; lc++) {
                for (int lr = 0; lr < localRows; lr++) {
                    byCell.putIfAbsent(new CellKey(lc, lr), new Rec(lr, lc, 255, 0, 0));
                }
            }
            return writeStandardCore(localCols, localRows, cabW, cabH, offsetXPx, byCell);
        }

        List<ComplexCard> cards = new ArrayList<>();
        for (NovaLctControllerResolver.CabinetRec r : mine) {
            CabinetInstance cab = screen.cabinetAt(r.row(), r.col());
            CabinetType eff = cab != null ? ScreenLogic.effectiveType(cab, defaultType, workspace) : defaultType;
            double ox = cab != null && defaultType != null
                    ? ScreenLogic.offsetPx(cab.getOffsetXMm(), cabW, defaultType.getWidthMm()) : 0;
            double oy = cab != null && defaultType != null
                    ? ScreenLogic.offsetPx(cab.getOffsetYMm(), cabH, defaultType.getHeightMm()) : 0;
            int x = (int) Math.round((r.col() - minCol) * cabW + ox) + offsetXPx;
            int y = (int) Math.round((r.row() - minRow) * cabH + oy) + offsetYPx;
            int w = eff != null ? eff.getResolutionWidth() : cabW;
            int h = eff != null ? eff.getResolutionHeight() : cabH;
            cards.add(new ComplexCard(x, y, w, h, r.cardIndex(), r.portInPool(), r.seq()));
        }
        return writeComplexCore(cards);
    }

    /** Контроллер-центричный экспорт — все кабинеты, резолвнутые
     *  {@link NovaLctControllerResolver} для {@code controller} (с ЛЮБОГО экрана
     *  сцены), объединяются в ОДНУ виртуальную Standard Screen сетку по пиксельной
     *  геометрии {@code canvas} (см. {@link NovaLctCombineHelper}). Если резолвер
     *  вернул кабинеты РОВНО одного экрана — вызывающему коду (диалогу) выгоднее
     *  звонить в уже подтверждённый {@link #write(Screen, Scene, Workspace)}
     *  напрямую, а не сюда (см. {@code NovaLctControllerExportDialog}) — этот метод
     *  не проверяет вырожденный случай сам, чтобы не тянуть сюда лишнюю логику
     *  выбора одноэкранного/canvas-based пути. */
    public static byte[] writeStandardCombined(NovaLctCombineHelper.CombineResult combined) {
        return writeStandardCore(combined.cols(), combined.rows(), combined.cabW(), combined.cabH(), 0,
                combined.cells());
    }

    /** Standard Screen — ровная прямоугольная сетка, row/col-адресация (см.
     *  class-javadoc). Тонкая обёртка над {@link #writeStandardCore}: резолвит
     *  цепочки ОДНОГО экрана в {@code Map<CellKey,Rec>} и вызывает общее ядро —
     *  сохранена ради обратной совместимости существующего вызывающего кода
     *  ({@link #write}), само ядро экрана не знает.
     *
     * <p><b>Скрытые ("вырезанные") ячейки → явный blank-сентинел, НЕ пропуск
     * записи (2026-08-19, третий заход)</b>: первая попытка (пропустить проверку
     * {@code isUniformRectangularGrid} для скрытых ячеек, ничего не меняя в самой
     * записи) была ОТКАЧЕНА в тот же день — оставлять скрытую ячейку вовсе БЕЗ
     * записи (как для просто нерасключённого, но ВИДИМОГО кабинета) дало файл,
     * который реальная NovaLCT отказалась грузить ("Failed to load screen
     * information file!", баг-репорт на реальном проекте ДКФ — уличная сцена с
     * арками). Правильное решение подсказал пользователь: экран с "дырами"
     * (форма подразумевает отсутствие кабинетов) должен по-прежнему писаться как
     * Standard (прямоугольник по наибольшим размерам), а недостающие кабинеты —
     * помечаться ТЕМ ЖЕ blank-сентинелом ({@code card=0xFF/255}), что уже
     * ПОДТВЕРЖДЁН побайтовым разбором реального {@code 111.scr} для ДРУГОГО
     * (мультиэкранного) сценария — {@link NovaLctCombineHelper#combine}. Отличие
     * от простого "не расключено" (та ячейка по-прежнему не пишется вовсе, см.
     * {@link #resolve}) принципиальное: скрытая ячейка означает "кабинета тут
     * физически НЕТ" (сама форма экрана), а не "кабинет есть, но пока не
     * подключен проводом" — только первое соответствует семантике blank-дыры,
     * которую понимает реальная NovaLCT. */
    private static byte[] writeStandard(Screen screen, Scene scene, Workspace workspace) {
        Map<String, Rec> byCabinetId = resolve(screen, scene, workspace);
        Map<CellKey, Rec> byCell = new HashMap<>();
        for (Rec r : byCabinetId.values()) {
            byCell.put(new CellKey(r.col(), r.row()), r);
        }
        for (CabinetInstance cab : screen.getCabinets()) {
            if (cab.isHidden()) {
                byCell.putIfAbsent(new CellKey(cab.getColIndex(), cab.getRowIndex()),
                        new Rec(cab.getRowIndex(), cab.getColIndex(), 255, 0, 0));
            }
        }
        CabinetType defaultType = workspace != null ? workspace.cabinetTypeById(screen.getCabinetTypeId()) : null;
        int cabW = defaultType != null ? defaultType.getResolutionWidth() : 128;
        int cabH = defaultType != null ? defaultType.getResolutionHeight() : 128;
        return writeStandardCore(screen.getCols(), screen.getRows(), cabW, cabH, 0, byCell,
                cellSizesOf(screen, workspace));
    }

    /** Ядро сборки Standard Screen — не знает про {@link Screen}/{@link Scene}/
     *  {@link Workspace}, работает только с уже разрешённой сеткой (col,row)→{@link Rec}.
     *  Переиспользуется и одноэкранным {@link #writeStandard} (через {@code byCell}
     *  из {@link #resolve}), и контроллер-центричным экспортом
     *  ({@link NovaLctControllerResolver}/{@link NovaLctCombineHelper}) — байтовый
     *  вывод для уже подтверждённого одноэкранного случая должен оставаться
     *  ИДЕНТИЧНЫМ тому, что было до выделения этого метода (см. golden-тест
     *  {@code NovaLctScrWriterTest}).
     *
     *  @param screenX координата экрана на общем виртуальном холсте NovaLCT (поле
     *                 "Coordinate: X" в Screen Configuration) — 0 для одноэкранного
     *                 экспорта (в модели такого понятия нет, экран экспортируется
     *                 независимо); для объединённого контроллер-центричного экспорта
     *                 тоже 0 (объединённая сетка сама по себе — единственный "экран"
     *                 с точки зрения NovaLCT). */
    static byte[] writeStandardCore(int cols, int rows, int cabW, int cabH, int screenX,
                                     Map<CellKey, Rec> cellsByKey) {
        return writeStandardCore(cols, rows, cabW, cabH, screenX, cellsByKey, null);
    }

    /** {@code cellSizes} — пиксельный размер (w,h) отдельных ячеек, если он отличается
     *  от {@code cabW×cabH} (Standard хранит размер НА ПОРТ, см. {@link #writeCabinetRecords});
     *  {@code null}/нет ячейки в карте — {@code cabW×cabH}. */
    static byte[] writeStandardCore(int cols, int rows, int cabW, int cabH, int screenX,
                                     Map<CellKey, Rec> cellsByKey, Map<CellKey, int[]> cellSizes) {
        CellKey originKey = new CellKey(0, 0);

        // Число реально записываемых 17-байтных записей нужно ЗАРАНЕЕ (до самого
        // цикла записи), чтобы посчитать смещение хвоста (trailerOffset) для полей
        // заголовка, зависящих от него (см. HEADER_LEN javadoc) — origin(0,0)
        // никогда не хранится отдельной записью (см. class-javadoc), поэтому не
        // учитывается, даже если у него есть цепочка. Порядок обхода — COLUMN-MAJOR
        // (см. javadoc у самого цикла записи ниже) — здесь для подсчёта порядок не
        // важен, но проходим той же функцией orderedCells(...), чтобы не держать
        // два места, знающих про порядок обхода сетки.
        int recordCount = 0;
        for (CellKey k : orderedCells(cols, rows)) {
            if (!k.equals(originKey) && cellsByKey.containsKey(k)) {
                recordCount++;
            }
        }
        int trailerOffset = HEADER_LEN + recordCount * 17;

        // Sending Card / Ethernet Port экрана (0-based, как везде в этом классе) —
        // нужны для поля 0xb8 заголовка (см. ниже). Экран Standard-раскладки на
        // практике расключается ОДНИМ портом целиком — берём card/port ЛЮБОЙ уже
        // разрешённой записи (первая по COLUMN-MAJOR обходу, а не первая попавшаяся
        // из HashMap — детерминировано, важно для контроллеров с несколькими
        // картами/портами на разных ячейках одной объединённой сетки), т.к. в
        // подтверждённых одноэкранных образцах это всегда один и тот же порт для
        // всех кабинетов экрана — там разницы нет; если сетка вообще не расключена,
        // используем 0/0 (Sending Card 1 / Port 1 — дефолт NovaLCT). Пропускаем
        // BLANK-записи (card=0xFF, см. javadoc {@link Rec} про подтверждённый по
        // реальному 111.scr сентинел "нет платы") — иначе экран, у которого
        // первая по обходу ячейка оказалась blank-дырой (например, самый левый
        // из объединённых экранов короче остальных), ошибочно получил бы в
        // заголовке "Sending Card 256".
        int firstCard = 0;
        int firstPort = 0;
        for (CellKey k : orderedCells(cols, rows)) {
            Rec r = cellsByKey.get(k);
            if (r != null && r.card() != 255) {
                firstCard = r.card();
                firstPort = r.port();
                break;
            }
        }
        // Seq кабинета (0,0) — он единственный, для кого 17-байтная запись НЕ
        // пишется (см. class-javadoc), поэтому NovaLCT должна как-то узнать его
        // "Receiving Card" номер иначе — оказалось, что это ПРЯМО поле 0x14b
        // заголовка (см. ниже), а НЕ производная от cols/rows, как считалось раньше
        // (то совпадение было случайным на 2 из 3 проверенных образцов). Подтверждено
        // ТОЧНО на 3 образцах: 0, 3 и 2 — во всех случаях 0x14b буквально равно seq
        // кабинета (0,0) (0, если он вообще не расключён). Раскрыто по репорту
        // пользователя о неверном номере ИМЕННО у ячейки (0,0) после реального
        // импорта в NovaLCT остального 11-кабинетного экрана без единой ошибки.
        int originSeq = 0;
        Rec originRec = cellsByKey.get(originKey);
        if (originRec != null) {
            originSeq = originRec.seq();
        }

        ByteArrayOutputStream out = new ByteArrayOutputStream();

        // Фиксированная 340-байтная преамбула ОДНОЭКРАННОГО файла, ВКЛЮЧАЯ MAGIC в
        // начале (см. HEADER_LEN javadoc) — все смещения ниже АБСОЛЮТНЫЕ (от начала
        // файла), поэтому весь блок собирается в одном массиве, а не отдельно от
        // MAGIC (легко перепутать при вычитании 4 байт MAGIC вручную — так и
        // произошло при первой попытке, поймано побайтовой сверкой с образцами).
        // Подтверждено побайтовым сравнением образцов
        // (см. комментарий у контрольной суммы ниже, после сборки
        // тела файла): смещение 0x06 — LE32-длина секции "DVI info" (128 байт,
        // константа, пока в LED Scheme Designer нет настроек DVI/графики), смещение
        // 0x0a — LE32-длина секции "screen info" (=растёт на 17 байт за кабинетную
        // запись — это ЗНАЧЕНИЕ, а не совпадение с прежней формулой "trailerOffset-
        // 108": screenInfoLen = trailerOffset-108 тождественно верно алгебраически).
        // Поле 0x04 (контрольная сумма) заполняется позже, после того как известна
        // полная секция screen info (см. ниже).
        byte[] header = new byte[HEADER_LEN];
        System.arraycopy(MAGIC, 0, header, 0, MAGIC.length);
        putU16(header, 0x06, 0x0080); // LE32 длины DVI info (128), верхние 2 байта нулевые
        putU16(header, 0x0a, trailerOffset - 108); // LE32 длины screen info, верхние 2 байта нулевые
        putU16(header, 0x0e, 0x00ad); // константа во всех образцах
        header[0x36] = (byte) 0xe9; header[0x37] = 0x03; header[0x38] = (byte) 0xfc; // константа
        header[0x3a] = 0x01; header[0x3b] = 0x01; header[0x3c] = (byte) 0x90;
        header[0x3d] = 0x06; header[0x3e] = 0x60; header[0x3f] = 0x04; // константа
        header[0xb6] = (byte) 0xee; header[0xb7] = 0x03; // константа (тег перед полем 0xb8)
        // 0xb8 — ВЛОЖЕННАЯ контрольная сумма секции "screen info" (см. class-javadoc
        // про вложенную контрольную сумму, относительно начала секции
        // screen info на 0xb6): sum(body[0xBA : конец секции]) mod 65536, конец секции
        // = конец хвостового JSON (см. вычисление ниже, после сборки всего тела).
        // РАНЬШЕ считалась простой линейной функцией параметров экрана — это было
        // совпадением, верным только для образцов с 0 записей (там сумма реально
        // сводится к нескольким ненулевым полям). Заполняется нулём здесь, патчится
        // ниже.
        putU16(header, 0xd2, trailerOffset - 176); // подтверждено на 2 образцах
        header[0x13a] = 0x01; // константа
        // ПОЛНЫЙ LE16, не однобайтовое усечение & 0xff -- баг-репорт (мультиэкранный
        // писатель с этой же формулой ломал разбор Screen2 у реальной NovaLCT, когда
        // (trailerOffset-313) превышал 255): подтверждено на одноэкранных образцах
        // ТОЛЬКО потому, что там значение случайно помещалось в 1 байт, старший байт
        // никогда не проверялся -- см. подробности у мультиэкранной версии этого поля.
        putU16(header, 0x13b, trailerOffset - 313);
        header[0x13f] = 0x01; // константа
        // ПОЛНЫЙ LE16, не однобайтовое усечение & 0xff — та же раскладка "паспорта
        // экрана", что у мультиэкранного writeScreenDescriptor (base+2 / base+14,
        // оба putU16, подтверждено на 4 образцах). Раньше писался 1 байтом —
        // "подтверждено на 1 образце" держалось лишь потому, что для одноэкранного
        // экспорта screenX всегда был 0; для контроллер-центричного экспорта части
        // экрана со смещением (writeResolvedSubScreen) координата X уже может
        // превышать 255 px (напр. правый столбец кабинетов 192×192 → 768).
        putU16(header, 0x141, screenX); // X-координата экрана
        putU16(header, 0x145, cols);
        putU16(header, 0x147, rows);
        header[0x149] = (byte) (firstCard & 0xff); // Sending Card (0-based) — подтверждено на 2 образцах
        header[0x14a] = (byte) (firstPort & 0xff); // Ethernet Port (0-based) — подтверждено на 2 образцах
        putU16(header, 0x14b, originSeq); // seq кабинета (0,0) — см. комментарий выше
        putU16(header, 0x14d, screenX); // дубль X-координаты
        writeBytes(out, header);

        int[] lastSize = writeCabinetRecords(out, cols, rows, cabW, cabH, screenX, cellsByKey, cellSizes);
        byte[] anchor = buildAnchor(lastSize[0], lastSize[1]);

        // Завершающий блок warp-искажений (хвост секции "screen info"): тот же 6-байтовый якорь (см. buildAnchor), что
        // и у записей кабинетов, затем LE16-длина JSON-текста в байтах, затем сам
        // JSON. Схема объекта — 4 угловые точки (x1..x4/y1..y4).
        String json = "[{\"si\":0,\"x1\":0,\"y1\":0,\"x2\":0,\"y2\":0,\"x3\":0,\"y3\":0,\"x4\":0,\"y4\":0}]";
        byte[] jsonBytes = json.getBytes(StandardCharsets.US_ASCII);
        writeBytes(out, anchor);
        writeU16(out, jsonBytes.length);
        writeBytes(out, jsonBytes);

        // ДВЕ контрольные суммы (простая СУММА байт, не полиномиальный CRC),
        // ПРОВЕРЕНЫ побайтово на
        // 9 образцах (включая 2-экранный и сложный 4×3/11-записей файлы):
        //  1) 0xb8 — ВЛОЖЕННАЯ сумма секции "screen info" (от абсолютного 0xBA —
        //     сразу после её 4-байтного мини-заголовка версия+сумма — до конца этой
        //     же секции, т.е. до конца JSON, который уже накоплен в out).
        //  2) 0x04 — сумма ВСЕГО файла от смещения 6 до конца JSON (то же самое "до
        //     конца", но от смещения 6 — ВКЛЮЧАЕТ уже пропатченные байты 0xb8/0xb9).
        // Патчить нужно СТРОГО в этом порядке (сначала 0xb8, потом 0x04), т.к. сумма
        // для 0x04 включает байты самого 0xb8. Ни одна сумма не включает финальный
        // блок параметров коррекции (TAIL_FOOTER) — тот идёт уже после и не входит
        // ни в одну из них.
        byte[] body = out.toByteArray();
        int innerChecksum = 0;
        for (int i = 0xba; i < body.length; i++) {
            innerChecksum = (innerChecksum + (body[i] & 0xff)) & 0xffff;
        }
        body[0xb8] = (byte) (innerChecksum & 0xff);
        body[0xb9] = (byte) ((innerChecksum >> 8) & 0xff);
        int checksum = 0;
        for (int i = 6; i < body.length; i++) {
            checksum = (checksum + (body[i] & 0xff)) & 0xffff;
        }
        body[4] = (byte) (checksum & 0xff);
        body[5] = (byte) ((checksum >> 8) & 0xff);

        ByteArrayOutputStream result = new ByteArrayOutputStream();
        writeBytes(result, body);
        writeBytes(result, TAIL_FOOTER);

        return result.toByteArray();
    }

    /** Пишет 17-байтные кабинетные записи в COLUMN-MAJOR порядке, пропуская origin
     *  (0,0) (см. class-javadoc) — вынесено из {@link #writeStandardCore} в
     *  отдельный метод, ПЕРЕИСПОЛЬЗУЕМЫЙ мультиэкранным писателем
     *  {@link #writeStandardMultiScreen} (там записи каждого экрана идут в этом
     *  же формате, только сами экраны, в отличие от одноэкранного случая, не
     *  делят один общий header — см. javadoc метода). */
    private static void writeCabinetRecords(ByteArrayOutputStream out, byte[] anchor, int cols, int rows,
                                             int cabW, int cabH, Map<CellKey, Rec> cellsByKey) {
        writeCabinetRecords(out, cols, rows, cabW, cabH, 0, cellsByKey, null);
    }

    /** Версия с {@code screenXPx} — используется мультиэкранным писателем: дублирующая
     *  координата записи (см. ниже) для экранов 1..N-1 должна быть АБСОЛЮТНОЙ на общем
     *  канвасе ({@code col×cabW + screenXPx}), не локальной для экрана — подтверждено
     *  побайтово на 4 реальных многоэкранных образцах (см. javadoc
     *  {@link #writeStandardMultiScreen}). Для одноэкранного случая {@code screenXPx}
     *  всегда 0, поэтому формула не меняет уже подтверждённое поведение
     *  {@link #writeStandardCore}. {@code anchor} не используется — якорь строится из
     *  размера ячеек (см. основную версию), параметр оставлен ради существующих
     *  вызывающих. */
    private static void writeCabinetRecords(ByteArrayOutputStream out, byte[] anchor, int cols, int rows,
                                             int cabW, int cabH, int screenXPx, Map<CellKey, Rec> cellsByKey) {
        writeCabinetRecords(out, cols, rows, cabW, cabH, screenXPx, cellsByKey, null);
    }

    /** Основная версия. <b>Размер кабинета в Standard хранится НА ПОРТ, в 6-байтовом
     *  якоре</b> (подтверждено реальным образцом NovaLCT, экран 4×2: порт 1 — колонки
     *  0..1, кабинеты 128×128; порт 2 — колонки 2..3, кабинеты 128×64): якорь перед
     *  записью N — это размер кабинета записи N−1 (для самой первой записи — размера
     *  кабинета (0,0), чьи поля лежат в заголовке), а завершающий якорь перед JSON —
     *  размер последней записи. Иначе говоря, запись кабинета — это его поля, ЗА
     *  КОТОРЫМИ идёт якорь с ЕГО ЖЕ размером. При одном размере на весь экран это
     *  та же константа, что раньше.
     *
     * <p>Дублирующая координата X/Y — накопленная пиксельная позиция кабинета: X —
     * сумма ширин ячеек слева в той же строке, Y — сумма высот ячеек выше в том же
     * столбце ({@code col×cabW}/{@code row×cabH} при одном размере). На образце обе
     * трактовки («накопленная» и «col×собственный размер») дают одно и то же, поэтому
     * выбор накопленной для РАЗНОЙ ширины портов — предположение, не подтверждённое
     * реальным файлом.
     *
     * @return размер (w,h) последней записанной ячейки (или начальный, если записей нет) —
     *         вызывающий пишет его в завершающий якорь. */
    private static int[] writeCabinetRecords(ByteArrayOutputStream out, int cols, int rows, int cabW, int cabH,
                                              int screenXPx, Map<CellKey, Rec> cellsByKey,
                                              Map<CellKey, int[]> cellSizes) {
        CellKey originKey = new CellKey(0, 0);
        int[] prev = new int[]{cabW, cabH};
        if (cellSizes != null) {
            // Якорь перед первой записью — размер (0,0); если (0,0) не расключён, у него нет
            // порта, и образцов нет — берём размер первой записанной ячейки.
            CellKey first = cellsByKey.containsKey(originKey) ? originKey : null;
            if (first == null) {
                for (CellKey k : orderedCells(cols, rows)) {
                    if (cellsByKey.containsKey(k)) {
                        first = k;
                        break;
                    }
                }
            }
            if (first != null) {
                prev = sizeOf(cellSizes, first, cabW, cabH);
            }
        }
        for (CellKey k : orderedCells(cols, rows)) {
            if (k.equals(originKey)) {
                continue; // см. class-javadoc
            }
            Rec r = cellsByKey.get(k);
            if (r == null) {
                continue; // не расключён ни в одну сигнальную цепочку - нечего писать
            }
            // Последний байт якоря -- см. подробный class-javadoc buildAnchor про
            // ДВА самопротиворечащих результата сверки на одном и том же образце в
            // разных прогонах (подозрение на устаревшую сборку jar в одном из них,
            // не выяснено окончательно) -- не гадаем дальше, оставлена подтверждённая
            // для одноэкранного случая константа 0x01 везде.
            writeBytes(out, buildAnchor(prev[0], prev[1]));
            out.write(r.card() & 0xff);
            out.write(r.port() & 0xff);
            writeU16(out, r.seq());
            // Дублирующая координата — на образце с кабинетом 128×128 равнялась
            // col*128/row*128; после того как ширина/высота якоря оказались НЕ
            // константой 128, а реальным размером кабинета (см. buildAnchor javadoc),
            // разумно считать, что и здесь используется реальный cabW/cabH, а не
            // литеральные 128 — подтверждено на реальных многоэкранных образцах
            // (см. javadoc writeStandardMultiScreen): для экранов 1..N-1 это АБСОЛЮТНАЯ
            // координата на общем канвасе (+screenXPx), не локальная для экрана.
            int x = screenXPx;
            for (int c = 0; c < r.col(); c++) {
                x += sizeOf(cellSizes, new CellKey(c, r.row()), cabW, cabH)[0];
            }
            int y = 0;
            for (int rr = 0; rr < r.row(); rr++) {
                y += sizeOf(cellSizes, new CellKey(r.col(), rr), cabW, cabH)[1];
            }
            writeU16(out, x);
            writeU16(out, y);
            out.write(r.col() & 0xff);
            out.write(0); // неизвестно
            out.write(r.row() & 0xff);
            prev = sizeOf(cellSizes, k, cabW, cabH);
        }
        return prev;
    }

    private static int[] sizeOf(Map<CellKey, int[]> cellSizes, CellKey key, int cabW, int cabH) {
        int[] size = cellSizes != null ? cellSizes.get(key) : null;
        return size != null ? size : new int[]{cabW, cabH};
    }

    /** 21-байтный "паспорт экрана" — та же раскладка, встроена ли она в главный
     *  заголовок (экран 0 мультиэкранного файла, {@code arr}=заголовок,
     *  {@code base}=0x13f+shift) или записана отдельным блоком (экраны 1..N-1,
     *  {@code arr}=свежий 21-байтный массив, {@code base}=0) — см. javadoc
     *  {@link #writeStandardMultiScreen} про раскладку полей и её подтверждение. */
    private static void writeScreenDescriptor(byte[] arr, int base, int cols, int rows, int firstCard,
                                               int firstPort, int originSeq, int screenXPx) {
        arr[base] = 0x01;
        putU16(arr, base + 2, screenXPx);
        putU16(arr, base + 6, cols);
        putU16(arr, base + 8, rows);
        arr[base + 10] = (byte) (firstCard & 0xff);
        arr[base + 11] = (byte) (firstPort & 0xff);
        putU16(arr, base + 12, originSeq);
        putU16(arr, base + 14, screenXPx);
    }

    /** Один NovaLCT-"экран" внутри мультиэкранного файла (см. {@link #writeStandardMultiScreen}) —
     *  в отличие от {@link NovaLctCombineHelper.CombineResult}, где несколько экранов
     *  СЛИВАЮТСЯ в одну сетку, здесь каждый остаётся отдельным экраном со своим
     *  cols/rows/card/port, просто упакованным в тот же файл. */
    public record ScreenBlock(int cols, int rows, int cabW, int cabH, int screenXPx, Map<CellKey, Rec> cells,
                               Map<CellKey, int[]> cellSizes) {
        /** Блок с ОДНИМ размером кабинета на весь экран ({@code cellSizes == null}). */
        public ScreenBlock(int cols, int rows, int cabW, int cabH, int screenXPx, Map<CellKey, Rec> cells) {
            this(cols, rows, cabW, cabH, screenXPx, cells, null);
        }

    }

    /** {@code cellSizes} блока, если размеры кабинетов в нём РАЗНЫЕ; {@code null}, если все
     *  равны {@code cabW×cabH} — тогда блок пишется ровно как раньше (побайтовые golden-тесты). */
    static Map<CellKey, int[]> nonUniformSizesOrNull(Map<CellKey, int[]> sizes, int cabW, int cabH) {
        for (int[] s : sizes.values()) {
            if (s[0] != cabW || s[1] != cabH) {
                return sizes;
            }
        }
        return null;
    }

    /** <b>Статус: ПОЛНОСТЬЮ ПОДТВЕРЖДЕНО</b> — мультиэкранный Standard Screen
     *  (несколько экранов В ОДНОМ .scr файле). Ранее (до этой сессии) считался
     *  best-effort по единственному образцу {@code 2scr.scr} с двумя ПУСТЫМИ
     *  экранами — тот подтверждал только структуру контейнера, не семантику полей.
     *  Теперь перепроверено побайтово на 4 РЕАЛЬНЫХ, НЕПУСТЫХ образцах, сохранённых
     *  самой NovaLCT (2, 3 и 2 экрана соответственно, включая случай с двумя РАЗНЫМИ
     *  физическими Sending Card, не просто разными портами одной карты) — обе
     *  контрольные суммы, длина/содержимое хвостового блока коррекции и раскладка
     *  полей ниже сошлись ТОЧНО на всех четырёх.
     *
     *  <p><b>Ключевая поправка к прежней (best-effort) модели:</b> "компактный блок"
     *  есть ТОЛЬКО у экранов 1..N-1 — экран 0 продолжает использовать поля
     *  ГЛАВНОГО заголовка, КАК В {@link #writeStandardCore}, но эти поля (а вместе
     *  с ними и начало записей экрана 0) СДВИНУТЫ на {@code shift = 4×(N-1)} байт
     *  относительно их положения в одноэкранном файле. Ранее предполагавшиеся
     *  "4 нулевых байта перед КАЖДЫМ доп. экраном" — не существуют: экраны 1..N-1
     *  идут вплотную друг за другом БЕЗ зазора, единственный сдвиг на {@code 4×(N-1)}
     *  байт находится ОДИН РАЗ, внутри главного заголовка (между {@code 0x13e} и
     *  началом 21-байтного блок-дескриптора экрана 0, который в одноэкранном файле
     *  начинается на {@code 0x13f}). Формула элегантно сводится к одноэкранному
     *  случаю при {@code N=1} ({@code shift=0}) — то же самое место, что и
     *  {@link #writeStandardCore}.
     *
     *  <p><b>21-байтный блок-дескриптор</b> — ОДИНАКОВАЯ раскладка что для экрана 0
     *  (встроен в главный заголовок, начиная с {@code 0x13f+shift}), что для каждого
     *  экрана 1..N-1 (отдельным блоком сразу после его 6-байтного якоря
     *  ширина/высота, см. {@link #buildAnchor}) — по сути один и тот же "паспорт
     *  экрана", просто расположенный в разных местах файла. Раскладка (смещения
     *  ОТНОСИТЕЛЬНО начала дескриптора), подтверждена ТОЧНЫМ совпадением на всех
     *  образцах, где соответствующее поле варьировалось:
     *  <pre>
     *  +0      константа 0x01 (как {@code header[0x13f]} одноэкранного файла)
     *  +2..4   Coordinate X экрана, LE16, ПОЛНОЕ значение в пикселях контент-канваса
     *          (не усечённый байт, как ошибочно предполагалось раньше)
     *  +6..8   Columns, LE16
     *  +8..10  Rows, LE16
     *  +10     Sending Card (0-based)
     *  +11     Ethernet Port (0-based)
     *  +12..14 seq кабинета (0,0) этого экрана (тот единственный, для кого нет
     *          отдельной 17-байтной записи, см. class-javadoc), LE16
     *  +14..16 дубль Coordinate X, LE16 (тот же паттерн дублирования, что у
     *          {@code header[0x141]}/{@code header[0x14d]} одноэкранного файла)
     *  +1,+4..6,+16..21  во всех образцах нули; назначение не проверено (нечем
     *          варьировать), нули — не догадка, а то, что реально во всех 4 файлах
     *  </pre>
     *  Бонус-находка: 17-байтная запись кабинета доп. экрана хранит в поле "дубль
     *  координаты" (см. {@link #writeCabinetRecords}) {@code col×cabW + screenXPx}
     *  — АБСОЛЮТНУЮ координату на общем канвасе, а не локальную для экрана — что
     *  согласуется с тем, что Coordinate X в реальной NovaLCT задаёт область
     *  ЗАХВАТА КОНТЕНТА этим экраном на общем полотне, а не просто визуальный
     *  порядок экранов в списке.
     *
     *  <p><b>Сдвиговая зона</b> ({@code 0x13f} .. {@code descBase−1}, длиной
     *  {@code shift} байт) — НЕ нули, как предполагалось на первой итерации этой
     *  сессии (та версия провалила побайтовую сверку с реальными образцами): это
     *  {@code N−1} 4-байтных чанков, по одному на КАЖДЫЙ доп. экран {@code i=1..N-1}
     *  В ТОМ ЖЕ порядке — байты[0..1] каждого чанка = ПОЛНЫЙ LE16 (не однобайтовое
     *  усечение!) той же формулы, что и {@code header[0x13b..0x13c]}, но от
     *  {@code recordCount} ЭТОГО доп. экрана, а не экрана 0; байты[2..3] — нули.
     *  Усечение до 1 байта было ЕЩЁ ОДНОЙ ошибкой этой сессии, не пойманной
     *  проверкой на образцах (значение случайно помещалось в 1 байт на образцах,
     *  использованных для confirm) — вскрыто побайтовым сравнением уже ПОСЛЕ
     *  подтверждения формата, реальной загрузкой файла с {@code recordCount}
     *  доп. экрана, для которого {@code (HEADER_LEN+recordCount×17−313) > 255}
     *  (давало корректную загрузку Screen1, но полный мусор в Screen2 — 340+111×17−313=1914=0x077A,
     *  мы писали только {@code 7A}, оставляя старший байт {@code 0x140} нулём вместо {@code 07}).
     *
     *  <p><b>Прочее, подтверждённое на 4 образцах без изменений относительно
     *  прежней (best-effort) формулы</b> — т.е. прежняя догадка тут оказалась
     *  верна: {@code header[0x13a]} = SCREENCOUNT (реальное число экранов);
     *  {@code header[0x13b]} = {@code (HEADER_LEN + recordCount0×17 − 313) & 0xff}
     *  — ВАЖНО: использует СТАРЫЙ, НЕ сдвинутый {@code HEADER_LEN} (это
     *  подтверждённая особенность самой NovaLCT, а не наша ошибка — поле явно не
     *  учитывает {@code shift}, хотя реальное положение записей экрана 0 сдвинуто);
     *  {@code header[0x0a]} = {@code footerStart − 0xB6}; {@code header[0x0e]} =
     *  {@code 133+40×N}; {@code header[0xd2]} = {@code finalTrailerOffset − 176};
     *  хвостовой блок коррекции (см. {@link #buildMultiScreenTailFooter}) — длина,
     *  тег {@code 231×N} и повторяющийся паттерн {@code (1,_,1,0xE4)} на {@code +40}
     *  за экран — всё сошлось точно.
     *
     *  <p>Единственное, что остаётся неподтверждённым — поведение при combine
     *  ВНУТРИ одного из экранов 1..N-1 (в имеющихся образцах комбинировался только
     *  экран 0 — реальный кейс "группа экранов проекта → один из НЕСКОЛЬКИХ
     *  NovaLCT-экранов" пока проверен только для позиции экрана 0, см.
     *  {@code NOVALCT_EXPORT.md}) и поведение при НЕСКОЛЬКИХ цепочках на одном
     *  Complex-подобном доп. экране (не Standard — это отдельный, ещё не
     *  затронутый случай). */
    public static byte[] writeStandardMultiScreen(List<ScreenBlock> screens) {
        if (screens == null || screens.isEmpty()) {
            throw new IllegalArgumentException(modelMessage("nova.screenRequired"));
        }
        int screenCount = screens.size();
        CellKey originKey = new CellKey(0, 0);

        int[] recordCounts = new int[screenCount];
        int[] firstCards = new int[screenCount];
        int[] firstPorts = new int[screenCount];
        int[] originSeqs = new int[screenCount];
        for (int i = 0; i < screenCount; i++) {
            ScreenBlock s = screens.get(i);
            int rc = 0;
            int[] cardPort = firstCardPort(s);
            int fc = cardPort[0];
            int fp = cardPort[1];
            for (CellKey k : orderedCells(s.cols(), s.rows())) {
                Rec r = s.cells().get(k);
                if (!k.equals(originKey) && r != null) {
                    rc++;
                }
            }
            recordCounts[i] = rc;
            firstCards[i] = fc;
            firstPorts[i] = fp;
            Rec originRec = s.cells().get(originKey);
            originSeqs[i] = originRec != null ? originRec.seq() : 0;
        }

        // Сдвиг относительно одноэкранной раскладки (см. javadoc) -- 0 при N=1,
        // формула сводится к writeStandardCore.
        int shift = 4 * (screenCount - 1);
        int descBase = 0x13f + shift; // начало 21-байтного блок-дескриптора экрана 0
        int record0Start = HEADER_LEN + shift; // == descBase + 21 (0x13f+21 == HEADER_LEN)

        // Смещение начала ИТОГОВОГО общего якоря+JSON (после заголовка+сдвига+записей
        // экрана 0 И всех блоков экранов 1..N-1) -- используется для 0xd2 (подтверждено
        // точно на 4 реальных образцах, см. javadoc).
        int finalTrailerOffset = record0Start + recordCounts[0] * 17;
        for (int i = 1; i < screenCount; i++) {
            finalTrailerOffset += 6 + 21 + recordCounts[i] * 17;
        }
        // trailerOffset ТОЛЬКО экрана 0, но по СТАРОМУ (не сдвинутому) HEADER_LEN --
        // подтверждённая особенность самой NovaLCT (используется для 0x13b, см. javadoc).
        int screen0TrailerOffsetForHeader = HEADER_LEN + recordCounts[0] * 17;

        // JSON собирается ЗАРАНЕЕ (а не в потоке записи), чтобы знать его длину для
        // 0x0a (см. ниже) ДО того, как заголовок уже записан в out.
        StringBuilder jsonBuilder = new StringBuilder("[");
        for (int i = 0; i < screenCount; i++) {
            if (i > 0) {
                jsonBuilder.append(',');
            }
            jsonBuilder.append("{\"si\":").append(i)
                    .append(",\"x1\":0,\"y1\":0,\"x2\":0,\"y2\":0,\"x3\":0,\"y3\":0,\"x4\":0,\"y4\":0}");
        }
        jsonBuilder.append(']');
        byte[] jsonBytes = jsonBuilder.toString().getBytes(StandardCharsets.US_ASCII);
        // Смещение начала хвостового блока коррекции (= конец итогового JSON) --
        // используется для 0x0a (подтверждено точно на 4 реальных образцах, см. javadoc).
        int footerStart = finalTrailerOffset + 6 + 2 + jsonBytes.length;

        ByteArrayOutputStream out = new ByteArrayOutputStream();

        ScreenBlock s0 = screens.get(0);
        byte[] header = new byte[HEADER_LEN + shift];
        System.arraycopy(MAGIC, 0, header, 0, MAGIC.length);
        putU16(header, 0x06, 0x0080);
        putU16(header, 0x0a, footerStart - 0xb6);
        putU16(header, 0x0e, 133 + 40 * screenCount); // длина хвостового блока -- см. javadoc
        header[0x36] = (byte) 0xe9; header[0x37] = 0x03; header[0x38] = (byte) 0xfc;
        header[0x3a] = 0x01; header[0x3b] = 0x01; header[0x3c] = (byte) 0x90;
        header[0x3d] = 0x06; header[0x3e] = 0x60; header[0x3f] = 0x04;
        header[0xb6] = (byte) 0xee; header[0xb7] = 0x03;
        putU16(header, 0xd2, finalTrailerOffset - 176);
        header[0x13a] = (byte) (screenCount & 0xff); // SCREENCOUNT -- см. javadoc выше
        // ПОЛНЫЙ LE16 (0x13b..0x13c), не 1 байт с усечением -- баг-репорт: реальная
        // загрузка успешно проходила Screen1, но давала МУСОР в Screen2 (Columns=1,
        // Rows=512 и т.п.) -- побайтовое сравнение с образцом NovaLCT показало, что
        // 0x13b/0x13c вместе = ПОЛНОЕ (не &0xff) значение (screen0TrailerOffsetForHeader
        // - 313), напр. 554 (0x022A) → байты 2A 02, что мы раньше писали только как 2A,
        // оставляя 0x13c нулём. На одноэкранных/малых образцах это не проявлялось,
        // т.к. значение случайно помещалось в 1 байт.
        putU16(header, 0x13b, screen0TrailerOffsetForHeader - 313);
        // Сдвиговая зона (0x13f .. descBase-1) -- один 4-байтный чанк на КАЖДЫЙ доп.
        // экран i=1..N-1: байты[0..1] = ПОЛНЫЙ LE16 той же формулы, что и 0x13b/0x13c,
        // но от recordCount ЭТОГО доп. экрана (тот же баг с усечением, тот же фикс);
        // байты[2..3] по-прежнему 0 (подтверждено, не тронуто).
        for (int i = 1; i < screenCount; i++) {
            int chunkBase = 0x13f + 4 * (i - 1);
            putU16(header, chunkBase, HEADER_LEN + recordCounts[i] * 17 - 313);
        }
        writeScreenDescriptor(header, descBase, s0.cols(), s0.rows(), firstCards[0], firstPorts[0],
                originSeqs[0], s0.screenXPx());
        writeBytes(out, header);

        // Якорь после блока = размер его ПОСЛЕДНЕЙ записи (Standard хранит размер кабинета НА ПОРТ,
        // см. writeCabinetRecords); без cellSizes это просто cabW×cabH блока, как и раньше.
        int[] lastSize = writeCabinetRecords(out, s0.cols(), s0.rows(), s0.cabW(), s0.cabH(),
                s0.screenXPx(), s0.cells(), s0.cellSizes());

        for (int i = 1; i < screenCount; i++) {
            ScreenBlock s = screens.get(i);
            writeBytes(out, buildAnchor(lastSize[0], lastSize[1]));
            byte[] tail = new byte[21];
            writeScreenDescriptor(tail, 0, s.cols(), s.rows(), firstCards[i], firstPorts[i], originSeqs[i],
                    s.screenXPx());
            writeBytes(out, tail);
            lastSize = writeCabinetRecords(out, s.cols(), s.rows(), s.cabW(), s.cabH(), s.screenXPx(),
                    s.cells(), s.cellSizes());
        }

        byte[] finalAnchor = buildAnchor(lastSize[0], lastSize[1]);
        // jsonBytes уже собран выше (нужен был заранее для footerStart/0x0a).
        writeBytes(out, finalAnchor);
        writeU16(out, jsonBytes.length);
        writeBytes(out, jsonBytes);

        byte[] body = out.toByteArray();
        int innerChecksum = 0;
        for (int i = 0xba; i < body.length; i++) {
            innerChecksum = (innerChecksum + (body[i] & 0xff)) & 0xffff;
        }
        body[0xb8] = (byte) (innerChecksum & 0xff);
        body[0xb9] = (byte) ((innerChecksum >> 8) & 0xff);
        int checksum = 0;
        for (int i = 6; i < body.length; i++) {
            checksum = (checksum + (body[i] & 0xff)) & 0xffff;
        }
        body[4] = (byte) (checksum & 0xff);
        body[5] = (byte) ((checksum >> 8) & 0xff);

        ByteArrayOutputStream result = new ByteArrayOutputStream();
        writeBytes(result, body);
        writeBytes(result, buildMultiScreenTailFooter(screenCount));
        return result.toByteArray();
    }

    /** Длина {@code 133+40×N} и байты [2:4]/[132]/[134,136,137] (+ повтор на +40 за
     *  экран) — ВСЕ подтверждены точно по реальному {@code 2scr.scr} (N=2, см.
     *  javadoc {@link #writeStandardMultiScreen}). Только содержимое "своего" 40-байтного
     *  куска экранов 1..N-1 ЗА ВЫЧЕТОМ этого повторяющегося паттерна остаётся
     *  неизвестным (нули как наименее рискованная заглушка). */
    private static byte[] buildMultiScreenTailFooter(int screenCount) {
        byte[] f = new byte[133 + 40 * screenCount];
        f[0] = (byte) 0xea;
        f[1] = 0x03;
        int tag = 231 * screenCount; // подтверждено точно: 231 для N=1, 462 для N=2
        f[2] = (byte) (tag & 0xff);
        f[3] = (byte) ((tag >> 8) & 0xff);
        f[132] = (byte) (screenCount & 0xff); // подтверждено точно: N, не всегда 1
        f[134] = 0x01;
        f[136] = 0x01;
        f[137] = (byte) 0xe4;
        for (int i = 1; i < screenCount; i++) {
            f[134 + 40 * i] = 0x01;
            f[136 + 40 * i] = 0x01;
            f[137 + 40 * i] = (byte) 0xe4;
        }
        return f;
    }

    // ================= Смешанный мультиэкранный .scr (Standard + Complex в одном файле) =================

    /** Complex-экран как БЛОК внутри смешанного мультиэкранного .scr
     *  (см. {@link #writeMixedMultiScreen}) — в отличие от одноэкранного
     *  {@link #writeComplex}, тут только тело блока (Type/VirtualMode/Count +
     *  16-байтные записи), без файловой преамбулы/чек-сумм/хвоста. */
    public record ComplexScreenBlock(int cabW, int cabH, List<ComplexRec> cards) {
    }

    /** Одна пиксельная карта Complex-экрана — публичная (в отличие от внутреннего
     *  {@link ComplexCard}), чтобы диалог экспорта мог собрать
     *  {@link ComplexScreenBlock} из резолвнутых записей. */
    public record ComplexRec(int card, int port, int seq, int x, int y, int w, int h) {
    }

    /** Экран внутри смешанного мультиэкранного .scr: РОВНО одно из полей непусто —
     *  {@code standard} для Standard-блока (ровная сетка), {@code complex} для
     *  Complex-блока (произвольные пиксельные прямоугольники). */
    public record MixedScreen(ScreenBlock standard, ComplexScreenBlock complex) {
        public static MixedScreen of(ScreenBlock b) {
            return new MixedScreen(b, null);
        }

        public static MixedScreen of(ComplexScreenBlock b) {
            return new MixedScreen(null, b);
        }

        boolean isStandard() {
            return standard != null;
        }

        int firstCard() {
            if (standard != null) {
                return firstCardPort(standard)[0];
            }
            return complex != null && !complex.cards().isEmpty() ? complex.cards().get(0).card() : 0;
        }

        int firstPort() {
            if (standard != null) {
                return firstCardPort(standard)[1];
            }
            return complex != null && !complex.cards().isEmpty() ? complex.cards().get(0).port() : 0;
        }
    }

    /** {@link ScreenBlock} одного ЭКРАНА из резолвнутых {@link NovaLctControllerResolver.CabinetRec}
     *  — та же сетка (col,row)→{@link Rec} (+ blank-сентинелы скрытых ячеек), что
     *  строит {@link #writeStandardFromRecs}, но как переиспользуемый блок для
     *  {@link #writeMixedMultiScreen}. */
    public static ScreenBlock resolvedStandardScreen(Screen screen,
            List<NovaLctControllerResolver.CabinetRec> recs, Workspace workspace) {
        NovaLctModularGrid modular = NovaLctModularGrid.of(screen, workspace);
        if (modular != null) {
            return new ScreenBlock(modular.cols(), modular.rows(), modular.cabW(), modular.cabH(), 0,
                    modular.cells(modular.wire(screen, recs)),
                    nonUniformSizesOrNull(modular.cellSizes(), modular.cabW(), modular.cabH()));
        }
        Map<CellKey, Rec> byCell = new HashMap<>();
        for (NovaLctControllerResolver.CabinetRec r : recs) {
            if (r.sourceScreen() != screen) {
                continue;
            }
            byCell.put(new CellKey(r.col(), r.row()),
                    new Rec(r.row(), r.col(), r.cardIndex(), r.portInPool(), r.seq()));
        }
        for (CabinetInstance cab : screen.getCabinets()) {
            if (cab.isHidden()) {
                byCell.putIfAbsent(new CellKey(cab.getColIndex(), cab.getRowIndex()),
                        new Rec(cab.getRowIndex(), cab.getColIndex(), 255, 0, 0));
            }
        }
        CabinetType defaultType = workspace != null ? workspace.cabinetTypeById(screen.getCabinetTypeId()) : null;
        int cabW = defaultType != null ? defaultType.getResolutionWidth() : 128;
        int cabH = defaultType != null ? defaultType.getResolutionHeight() : 128;
        // Размеры по ячейкам — только если кабинеты РАЗНЫХ размеров (на разных портах, см.
        // ScreenLogic.isUniformRectangularGrid с картой портов); иначе блок пишется как раньше.
        return new ScreenBlock(screen.getCols(), screen.getRows(), cabW, cabH, 0, byCell,
                nonUniformSizesOrNull(cellSizesOf(screen, workspace), cabW, cabH));
    }

    /** {@link ComplexScreenBlock} одного Complex-экрана из резолвнутых
     *  {@link NovaLctControllerResolver.CabinetRec} — геометрия карт та же, что у
     *  {@link #complexCardsFromRecs}/{@link #writeComplex}. */
    public static ComplexScreenBlock resolvedComplexScreen(Screen screen,
            List<NovaLctControllerResolver.CabinetRec> recs, Workspace workspace) {
        NovaLctModularGrid modular = NovaLctModularGrid.of(screen, workspace);
        if (modular != null) {
            List<ComplexRec> cards = new ArrayList<>();
            for (ComplexCard c : complexCardsOfWired(modular.wire(screen, recs))) {
                cards.add(new ComplexRec(c.card(), c.port(), c.seq(), c.x(), c.y(), c.w(), c.h()));
            }
            return new ComplexScreenBlock(modular.cabW(), modular.cabH(), cards);
        }
        CabinetType defaultType = workspace != null ? workspace.cabinetTypeById(screen.getCabinetTypeId()) : null;
        int cabW = defaultType != null ? defaultType.getResolutionWidth() : 128;
        int cabH = defaultType != null ? defaultType.getResolutionHeight() : 128;
        List<ComplexRec> cards = new ArrayList<>();
        if (defaultType != null) {
            for (ComplexCard c : complexCardsFromRecs(screen, recs, workspace, defaultType)) {
                cards.add(new ComplexRec(c.card(), c.port(), c.seq(), c.x(), c.y(), c.w(), c.h()));
            }
        }
        return new ComplexScreenBlock(cabW, cabH, cards);
    }

    /** {@link ScreenBlock} из результата объединения экранов
     *  ({@link NovaLctCombineHelper#combine}) — для использования как ОДНОГО экрана
     *  в {@link #writeMixedMultiScreen} (эквивалент {@link #writeStandardCombined},
     *  но не финальный файл). */
    public static ScreenBlock standardBlock(NovaLctCombineHelper.CombineResult combined) {
        return new ScreenBlock(combined.cols(), combined.rows(), combined.cabW(), combined.cabH(), 0,
                combined.cells());
    }

    /** <b>Статус: ПОДТВЕРЖДЕНО побайтово на 2 реальных образцах NovaLCT</b>
     *  ({@code standart+complex.scr} — Screen1 Standard 2×2 + Screen2 Complex 4 карты
     *  с ненулевыми StartX/StartY; {@code complex+complex.scr} — оба экрана Complex).
     *  Пишет ОДИН .scr, содержащий несколько NovaLCT-экранов ЛЮБОГО типа (Standard
     *  и/или Complex) — то, чего не умеет {@link #writeStandardMultiScreen} (только
     *  Standard-подобные блоки). Экспорт одного контроллера, обслуживающего и
     *  Complex-, и обычные экраны, собирается ИМЕННО этим методом: импорт в NovaLCT
     *  ("Load from File") заменяет всю конфигурацию, поэтому у контроллера должен
     *  быть РОВНО один файл.
     *
     *  <p>Раскладка (все смещения/формулы сверены с образцами):
     *  <ul>
     *    <li>{@code shift = 4×(N−1)}, {@code descBase = 0x13f + shift}; фиксированный
     *    заголовок — байты {@code 0x00 .. descBase−1}.</li>
     *    <li>{@code 0x0e} = {@code 133 + 40×N} (длина хвостового блока,
     *    {@link #buildMultiScreenTailFooter}); {@code 0x13a} = N.</li>
     *    <li>{@code 0x13b} (LE16) = «инфо-длина» экрана 0; сдвиговая зона
     *    ({@code 0x13f + 4×(i−1)} для i=1..N−1, LE16) = «инфо-длина» экрана i.
     *    Для Standard это {@code HEADER_LEN + rc×17 − 313}, для Complex —
     *    {@code 6 + cards×16}.</li>
     *    <li>Блок экрана 0 начинается с {@code descBase}: Standard — 21-байтный
     *    дескриптор ({@link #writeScreenDescriptor}) + 17-байтные записи; Complex —
     *    {@code Type=2, VirtualMode=0, Count(LE32)} + 16-байтные записи.</li>
     *    <li>За записями КАЖДОГО Standard-экрана идёт 6-байтный якорь
     *    ({@link #buildAnchor}); за Complex-экраном — ничего. Перед экраном 0
     *    якоря нет.</li>
     *    <li>Итоговый JSON warp-координат: по одному {@code {"si":k,…}} на КАЖДЫЙ
     *    Standard-экран (k — его индекс среди всех экранов после сортировки), либо
     *    {@code "[]"}, если Standard-экранов нет.</li>
     *    <li>{@code 0x0a} (LE16) = {@code footerStart − 0xb6};
     *    {@code 0xd2} (LE16) = {@code (jsonlenOffset − 6) − 176}, где
     *    {@code jsonlenOffset} = конец записей последнего экрана {@code + (последний
     *    Standard ? 6 : 0)}.</li>
     *    <li>Обе чек-суммы и хвостовой блок — как в {@link #writeStandardMultiScreen}.</li>
     *  </ul>
     *
     *  <p>Экраны СОРТИРУЮТСЯ по {@code (Sending Card, Port)} первой записи —
     *  требование NovaLCT (иначе {@code LoadFromFile} отклоняет файл целиком, см.
     *  {@code NOVALCT_EXPORT.md} §9). */
    public static byte[] writeMixedMultiScreen(List<MixedScreen> screensIn) {
        return writeMixedMultiScreen(screensIn, false);
    }

    /** {@code keepOrder=true} — индексы Screen1..N берутся РОВНО в порядке {@code screensIn}
     *  (пользователь сам назначил проектные экраны на номера NovaLCT-экранов в
     *  {@code NovaLctScreenOrderDialog}, допустимость порядка проверяет
     *  {@link NovaLctScreenOrder#violation}); {@code false} — сортировка по
     *  (Sending Card, Port), как раньше. */
    public static byte[] writeMixedMultiScreen(List<MixedScreen> screensIn, boolean keepOrder) {
        if (screensIn == null || screensIn.isEmpty()) {
            throw new IllegalArgumentException(modelMessage("nova.screenRequired"));
        }
        List<MixedScreen> screens = new ArrayList<>(screensIn);
        if (!keepOrder) {
            screens.sort(Comparator.comparingInt(MixedScreen::firstCard).thenComparingInt(MixedScreen::firstPort));
        }

        int n = screens.size();
        int shift = 4 * (n - 1);
        int descBase = 0x13f + shift;

        int[] infoLen = new int[n];
        for (int i = 0; i < n; i++) {
            MixedScreen ms = screens.get(i);
            if (ms.isStandard()) {
                infoLen[i] = HEADER_LEN + standardRecordCount(ms.standard()) * 17 - 313;
            } else {
                infoLen[i] = 6 + ms.complex().cards().size() * 16;
            }
        }

        byte[] header = new byte[descBase];
        System.arraycopy(MAGIC, 0, header, 0, MAGIC.length);
        putU16(header, 0x06, 0x0080);
        putU16(header, 0x0e, 133 + 40 * n);
        header[0x36] = (byte) 0xe9; header[0x37] = 0x03; header[0x38] = (byte) 0xfc;
        header[0x3a] = 0x01; header[0x3b] = 0x01; header[0x3c] = (byte) 0x90;
        header[0x3d] = 0x06; header[0x3e] = 0x60; header[0x3f] = 0x04;
        header[0xb6] = (byte) 0xee; header[0xb7] = 0x03;
        header[0x13a] = (byte) (n & 0xff);
        putU16(header, 0x13b, infoLen[0] & 0xffff);
        for (int i = 1; i < n; i++) {
            putU16(header, 0x13f + 4 * (i - 1), infoLen[i] & 0xffff);
        }

        ByteArrayOutputStream out = new ByteArrayOutputStream();
        writeBytes(out, header);

        // Якорь после Standard-блока = размер его последней записи (размер кабинета хранится НА
        // ПОРТ); без cellSizes — cabW×cabH блока, как и раньше.
        int[] lastStdSize = null;
        for (int i = 0; i < n; i++) {
            MixedScreen ms = screens.get(i);
            if (i >= 1 && screens.get(i - 1).isStandard()) {
                writeBytes(out, buildAnchor(lastStdSize[0], lastStdSize[1]));
            }
            if (ms.isStandard()) {
                ScreenBlock sb = ms.standard();
                int[] fcp = firstCardPort(sb);
                Rec originRec = sb.cells().get(new CellKey(0, 0));
                int originSeq = originRec != null ? originRec.seq() : 0;
                byte[] desc = new byte[21];
                writeScreenDescriptor(desc, 0, sb.cols(), sb.rows(), fcp[0], fcp[1], originSeq, sb.screenXPx());
                writeBytes(out, desc);
                lastStdSize = writeCabinetRecords(out, sb.cols(), sb.rows(), sb.cabW(), sb.cabH(),
                        sb.screenXPx(), sb.cells(), sb.cellSizes());
            } else {
                ComplexScreenBlock cb = ms.complex();
                out.write(2); // Type -- Complex/IrRegular
                out.write(0); // VirtualMode
                writeU16(out, cb.cards().size());
                writeU16(out, 0); // старшие 2 байта Count (LE32)
                for (ComplexRec r : cb.cards()) {
                    out.write(r.card() & 0xff);
                    out.write(r.port() & 0xff);
                    writeU16(out, r.seq());
                    writeU16(out, r.x());
                    writeU16(out, r.y());
                    writeU16(out, 0); // XInPort
                    writeU16(out, 0); // YInPort
                    writeU16(out, r.w());
                    writeU16(out, r.h());
                }
            }
        }

        MixedScreen last = screens.get(n - 1);
        if (last.isStandard()) {
            writeBytes(out, buildAnchor(lastStdSize[0], lastStdSize[1]));
        }

        StringBuilder jsonBuilder = new StringBuilder("[");
        boolean firstJson = true;
        for (int i = 0; i < n; i++) {
            if (!screens.get(i).isStandard()) {
                continue;
            }
            if (!firstJson) {
                jsonBuilder.append(',');
            }
            firstJson = false;
            jsonBuilder.append("{\"si\":").append(i)
                    .append(",\"x1\":0,\"y1\":0,\"x2\":0,\"y2\":0,\"x3\":0,\"y3\":0,\"x4\":0,\"y4\":0}");
        }
        jsonBuilder.append(']');
        byte[] jsonBytes = jsonBuilder.toString().getBytes(StandardCharsets.US_ASCII);

        int jsonlenOffset = out.size();
        writeU16(out, jsonBytes.length);
        writeBytes(out, jsonBytes);

        byte[] body = out.toByteArray();
        int footerStart = body.length;
        putU16(body, 0x0a, footerStart - 0xb6);
        putU16(body, 0xd2, (jsonlenOffset - 6) - 176);

        int innerChecksum = 0;
        for (int i = 0xba; i < footerStart; i++) {
            innerChecksum = (innerChecksum + (body[i] & 0xff)) & 0xffff;
        }
        body[0xb8] = (byte) (innerChecksum & 0xff);
        body[0xb9] = (byte) ((innerChecksum >> 8) & 0xff);
        int checksum = 0;
        for (int i = 6; i < footerStart; i++) {
            checksum = (checksum + (body[i] & 0xff)) & 0xffff;
        }
        body[4] = (byte) (checksum & 0xff);
        body[5] = (byte) ((checksum >> 8) & 0xff);

        ByteArrayOutputStream result = new ByteArrayOutputStream();
        writeBytes(result, body);
        writeBytes(result, buildMultiScreenTailFooter(n));
        return result.toByteArray();
    }

    /** Число реально записываемых 17-байтных записей Standard-блока (все ячейки с
     *  {@link Rec}, кроме origin (0,0) — та в записи не пишется, её seq в дескрипторе),
     *  включая blank-сентинелы. Та же логика подсчёта, что в
     *  {@link #writeStandardMultiScreen}/{@link #writeStandardCore}. */
    private static int standardRecordCount(ScreenBlock sb) {
        int rc = 0;
        CellKey originKey = new CellKey(0, 0);
        for (CellKey k : orderedCells(sb.cols(), sb.rows())) {
            if (!k.equals(originKey) && sb.cells().containsKey(k)) {
                rc++;
            }
        }
        return rc;
    }

    private record ComplexCard(int x, int y, int w, int h, int card, int port, int seq) {
    }

    /** Длина преамбулы Complex Screen (от начала MAGIC до байта {@code Type} —
     *  см. {@link #writeComplex}) — ПОДТВЕРЖДЕНО побайтово сверкой с двумя реальными файлами
     *  ({@code ether1.scr}/{@code ether2.scr}, 4×6 экран, нижний ряд кабинетов
     *  128×64, отличаются РОВНО одним Ethernet-портом — оба совпали побайтово). */
    private static final int COMPLEX_HEADER_LEN = 0x13f;

    /** Complex Screen — произвольные прямоугольники, явные пиксельные X/Y/Width/
     *  Height на кабинет (см. class-javadoc). <b>Статус: ПОЛНОСТЬЮ ПОДТВЕРЖДЕНО</b> —
     *  раньше (best-effort, по одному образцу) считалось, что у Complex Screen нет
     *  вовсе никакого заголовка/чек-суммы; побайтовая сверка с реальными файлами
     *  (тот же контейнер, что у Standard Screen — оба формата суть разные ТИПЫ
     *  одного общего контейнера) показала, что Complex Screen делит РОВНО ТУ ЖЕ
     *  340-с-лишним-байтную преамбулу/чек-сумму/{@link #TAIL_FOOTER}, что и Standard —
     *  отличается только "тело" после байта {@code Type}. Побайтово сверено с
     *  ДВУМЯ реальными файлами (см. {@link #COMPLEX_HEADER_LEN}) — экран 4×6,
     *  24 приёмные карты (нижний ряд 128×64), 100% совпадение, включая обе
     *  контрольные суммы.
     *
     * <p>16-байтная запись на карту (порядок ПОДТВЕРЖДЁН сверкой):
     * <pre>
     * +0  SenderIndex  (1 байт)  -- Sending Card, 0-based
     * +1  PortIndex    (1 байт)  -- Ethernet Port, 0-based (ПОДТВЕРЖДЕНО: единственное
     *                               различие между ether1.scr/ether2.scr)
     * +2  ConnectIndex (u16 LE)  -- порядковый номер карты В ЦЕПОЧКЕ (см. {@code seq}
     *                               везде в этом классе) -- 0,1,2,... по порядку
     *                               расключения; при НЕСКОЛЬКИХ цепочках на одном
     *                               Complex-экране считается per-chain (по аналогии
     *                               со Standard) -- этот случай НЕ проверен реальным
     *                               образцом (образец содержал ровно одну цепочку)
     * +4  X             (u16 LE) -- ПОДТВЕРЖДЕНО побайтово (StartX в Receiving Card Settings)
     * +6  Y             (u16 LE) -- ПОДТВЕРЖДЕНО (StartY)
     * +8  XInPort       (u16 LE) -- в обоих образцах 0 (одна область на порт) -- НЕ
     *                               проверено для случая нескольких областей на один
     *                               физический порт (daisy-chain внутри порта)
     * +10 YInPort       (u16 LE) -- аналогично, 0 в образцах
     * +12 Width         (u16 LE) -- ПОДТВЕРЖДЕНО
     * +14 Height        (u16 LE) -- ПОДТВЕРЖДЕНО
     * </pre>
     * перед записями -- 6-байтный заголовок блока: {@code Type}(1)=2 (ПОДТВЕРЖДЕНО;
     * у Standard в этой же позиции было 1 -- т.е. это тип экрана,
     * общий для обоих форматов), {@code VirtualMode}(1)=0 (в образцах всегда 0 --
     * назначение ненулевых значений неизвестно), {@code Count}(u32 LE) = число карт. */
    private static byte[] writeComplex(Screen screen, Scene scene, Workspace workspace, CabinetType defaultType) {
        int nativeCellW = defaultType.getResolutionWidth();
        int nativeCellH = defaultType.getResolutionHeight();
        List<ComplexCard> cards = new ArrayList<>();
        List<SignalChain> chains = scene != null ? scene.getSignalChains() : List.of();
        for (SignalChain chain : chains) {
            Integer port = chain.getPortNumber();
            if (port == null) {
                continue;
            }
            int[] cardPort = workspace != null ? ScreenLogic.cardAndLocalPort(screen, workspace, port) : null;
            if (cardPort == null) {
                continue;
            }
            int seq = 0;
            for (String id : chain.getCabinetInstanceIds()) {
                CabinetInstance cab = ChainLinks.anchorCabinet(screen, id);
                if (cab == null || cab.isHidden()) {
                    continue; // не на этом экране, либо деактивирован -- нет физической карты
                }
                CabinetType eff = ScreenLogic.effectiveType(cab, defaultType, workspace);
                int x = (int) Math.round(cab.getColIndex() * nativeCellW
                        + ScreenLogic.offsetPx(cab.getOffsetXMm(), nativeCellW, defaultType.getWidthMm()));
                int y = (int) Math.round(cab.getRowIndex() * nativeCellH
                        + ScreenLogic.offsetPx(cab.getOffsetYMm(), nativeCellH, defaultType.getHeightMm()));
                int w = eff != null ? eff.getResolutionWidth() : nativeCellW;
                int h = eff != null ? eff.getResolutionHeight() : nativeCellH;
                cards.add(new ComplexCard(x, y, w, h, cardPort[0], cardPort[1], seq));
                seq++;
            }
        }

        return writeComplexCore(cards);
    }

    /** Сериализация Complex Screen из уже собранного списка карт — общая для
     *  экрана-центричного {@link #writeComplex} (резолв цепочек через
     *  {@link ScreenLogic#cardAndLocalPort}) и контроллер-центричного
     *  {@link #writeForResolvedScreen} (готовые
     *  {@link NovaLctControllerResolver.CabinetRec} со сквозной по сцене
     *  нумерацией портов). Байтовый вывод для экрана-центричного пути должен
     *  оставаться идентичным тому, что был до выделения этого метода. */
    private static byte[] writeComplexCore(List<ComplexCard> cards) {
        int recordsEnd = COMPLEX_HEADER_LEN + 6 + cards.size() * 16;
        byte[] json = "[]".getBytes(StandardCharsets.US_ASCII);
        int endOfJson = recordsEnd + 2 + json.length;

        byte[] header = new byte[COMPLEX_HEADER_LEN];
        System.arraycopy(MAGIC, 0, header, 0, MAGIC.length);
        putU16(header, 0x06, 0x0080);
        putU16(header, 0x0a, endOfJson - 0xb6);
        putU16(header, 0x0e, 133 + 40); // длина TAIL_FOOTER -- один экран, см. javadoc TAIL_FOOTER
        header[0x36] = (byte) 0xe9; header[0x37] = 0x03; header[0x38] = (byte) 0xfc;
        header[0x3a] = 0x01; header[0x3b] = 0x01; header[0x3c] = (byte) 0x90;
        header[0x3d] = 0x06; header[0x3e] = 0x60; header[0x3f] = 0x04;
        header[0xb6] = (byte) 0xee; header[0xb7] = 0x03;
        putU16(header, 0xd2, recordsEnd - 0xb6);
        header[0x13a] = 0x01; // SCREENCOUNT -- 1 экран
        putU16(header, 0x13b, 6 + cards.size() * 16); // SCREENLENINFOADDR -- длина Complex-блока (LE16, ПОДТВЕРЖДЕНО)

        ByteArrayOutputStream out = new ByteArrayOutputStream();
        writeBytes(out, header);
        out.write(2); // Type -- ПОДТВЕРЖДЕНО (Complex/IrRegular)
        out.write(0); // VirtualMode -- 0 в обоих образцах
        writeU16(out, cards.size());
        writeU16(out, 0); // старшие 2 байта Count (LE32) -- 0, пока карт < 65536

        for (ComplexCard c : cards) {
            out.write(c.card() & 0xff);
            out.write(c.port() & 0xff);
            writeU16(out, c.seq());
            writeU16(out, c.x());
            writeU16(out, c.y());
            writeU16(out, 0); // XInPort -- см. javadoc метода
            writeU16(out, 0); // YInPort
            writeU16(out, c.w());
            writeU16(out, c.h());
        }

        writeU16(out, json.length);
        writeBytes(out, json);

        byte[] body = out.toByteArray();
        int innerChecksum = 0;
        for (int i = 0xba; i < body.length; i++) {
            innerChecksum = (innerChecksum + (body[i] & 0xff)) & 0xffff;
        }
        body[0xb8] = (byte) (innerChecksum & 0xff);
        body[0xb9] = (byte) ((innerChecksum >> 8) & 0xff);
        int checksum = 0;
        for (int i = 6; i < body.length; i++) {
            checksum = (checksum + (body[i] & 0xff)) & 0xffff;
        }
        body[4] = (byte) (checksum & 0xff);
        body[5] = (byte) ((checksum >> 8) & 0xff);

        ByteArrayOutputStream result = new ByteArrayOutputStream();
        writeBytes(result, body);
        writeBytes(result, TAIL_FOOTER);
        return result.toByteArray();
    }

    /** Ячейки сетки cols×rows в COLUMN-MAJOR порядке (столбец 0 сверху вниз, затем
     *  столбец 1, и т.д.) — именно в таком порядке реальная NovaLCT пишет
     *  17-байтные записи Standard Screen (подтверждено побайтовым сравнением с
     *  реальным образцом 4×3 со сложной цепочкой: наши записи совпадали побайтово
     *  с реальными, но шли в другом порядке — row-major). Обобщено от прежнего
     *  {@code orderedCabinets(Screen)} до чистой функции без {@link Screen} —
     *  переиспользуется контроллер-центричным экспортом ({@link #writeStandardCore}
     *  вызывается и с объединённой сеткой нескольких экранов, не только с одним). */
    private static List<CellKey> orderedCells(int cols, int rows) {
        List<CellKey> ordered = new ArrayList<>();
        for (int col = 0; col < cols; col++) {
            for (int row = 0; row < rows; row++) {
                ordered.add(new CellKey(col, row));
            }
        }
        return ordered;
    }

    /** Первая (по COLUMN-MAJOR обходу, пропуская {@code card==255} blank-дыры —
     *  см. {@link Rec}) пара card/port экрана — {@code {card, port}}, {@code {0,0}}
     *  если экран вообще не расключён. Используется и для "паспорта экрана" в
     *  заголовке ({@link #writeStandardMultiScreen}), и — что критично —
     *  {@link NovaLctCombineHelper} сортирует по НЕЙ (а не по пространственному
     *  X, как считалось раньше) экраны перед присвоением индексов Screen0..N-1:
     *  подтверждено пользователем ручным экспериментом в самой NovaLCT — если
     *  экран с БОЛЬШИМ номером порта на общей Sending Card получает МЕНЬШИЙ
     *  индекс экрана (Screen0), чем экран с МЕНЬШИМ номером порта той же карты
     *  (Screen1) — реальная загрузка отклоняется целиком, независимо от того,
     *  где эти экраны физически расположены на холсте (см. {@code screenXPx}).
     *  Пакетно-видимый (не private) — переиспользуется {@link NovaLctCombineHelper}. */
    static int[] firstCardPort(ScreenBlock block) {
        for (CellKey k : orderedCells(block.cols(), block.rows())) {
            Rec r = block.cells().get(k);
            if (r != null && r.card() != 255) {
                return new int[]{r.card(), r.port()};
            }
        }
        return new int[]{0, 0};
    }

    private static void writeBytes(ByteArrayOutputStream out, byte[] b) {
        out.write(b, 0, b.length);
    }

    private static void writeU16(ByteArrayOutputStream out, int v) {
        out.write(v & 0xff);
        out.write((v >> 8) & 0xff);
    }

    private static void putU16(byte[] buf, int offset, int v) {
        buf[offset] = (byte) (v & 0xff);
        buf[offset + 1] = (byte) ((v >> 8) & 0xff);
    }
}
