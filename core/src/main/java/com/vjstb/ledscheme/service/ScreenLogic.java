package com.vjstb.ledscheme.service;

import static com.vjstb.ledscheme.i18n.ModelMessages.modelMessage;

import com.vjstb.ledscheme.i18n.UiText;

import com.vjstb.ledscheme.model.CabinetInstance;
import com.vjstb.ledscheme.model.CabinetType;
import com.vjstb.ledscheme.model.ControllerInstance;
import com.vjstb.ledscheme.model.PowerChain;
import com.vjstb.ledscheme.model.Scene;
import com.vjstb.ledscheme.model.SchemaCard;
import com.vjstb.ledscheme.model.Screen;
import com.vjstb.ledscheme.model.SignalChain;
import com.vjstb.ledscheme.model.StructureBaseFrameCell;
import com.vjstb.ledscheme.model.StructureFrameCell;
import com.vjstb.ledscheme.model.StructurePeremychkaCell;
import com.vjstb.ledscheme.model.StructureTowerPlacement;
import com.vjstb.ledscheme.model.Workspace;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * Операции над экраном: построение/перестроение сетки кабинетов, пересчёт
 * характеристик, снимок/восстановление состояния (для «отменить»).
 * Не зависит от UI.
 */
public final class ScreenLogic {

    private ScreenLogic() {
    }

    /** Переводит свободное мм-смещение ячейки (см. {@link CabinetInstance#getOffsetXMm()}/
     *  {@code getOffsetYMm}) в экранные пиксели ТЕКУЩЕГО контекста отрисовки — единая
     *  формула для всех мест, что рисуют сетку кабинетов (Task #7/v1.6): большинство из
     *  них не имеют единого «мм на пиксель» масштаба (размер ячейки на экране считается
     *  по произвольному пиксельному бюджету, лишь СОХРАНЯЯ пропорцию ширина/высота типа
     *  кабинета — см. SchemeRenderer.cellSize/CanvasPanel.cabW), поэтому локальный
     *  масштаб выводится из уже посчитанного размера самой ячейки (cellPx/typeMm), а не
     *  берётся откуда-то извне. typeMm<=0 — защита от деления на 0 (некорректный тип). */
    public static double offsetPx(double offsetMm, double cellPx, double typeMm) {
        return typeMm > 0 ? offsetMm * (cellPx / typeMm) : 0;
    }

    /** Границы экрана В ЕГО ЛОКАЛЬНЫХ координатах (0,0 = левый верхний угол сетки
     *  без смещений) — [minX, minY, maxX, maxY] в мм. По умолчанию это просто
     *  номинальная сетка [0,0, cols*widthMm, rows*heightMm], НО если какой-то
     *  кабинет свободным смещением (см. {@link CabinetInstance#getOffsetXMm()}/
     *  {@code getOffsetYMm}, Task #7/v1.6) вытащен ЗА эти пределы, граница
     *  расширяется, чтобы включить его — иначе (баг-репорт) вытащенный за номинальную
     *  сетку кабинет становился недоступен для клика/перетаскивания (весь расчёт
     *  «попал ли курсор в экран» проверял только номинальный прямоугольник) или
     *  визуально обрезался масштабом миниатюры схемы, посчитанным без него. Общая
     *  точка правды для SceneCanvasPanel (обзор сцены/прериг) и SchemaCanvasPanel
     *  (миниатюра расключения экрана в общей схеме) — раньше каждый считал только
     *  свою локальную копию нужной геометрии, теперь одна и та же формула.
     *  workspace (может быть null — тогда переопределение типа по ячейке не
     *  разрешается) нужен, чтобы кабинет с ФАКТИЧЕСКИ БОЛЬШИМ типом (переопределение
     *  {@link CabinetInstance#getCabinetTypeId()}, например 500×1000мм ячейка в
     *  экране с типом 500×500мм по умолчанию) тоже расширял границы — иначе он
     *  просто не поместился бы в номинальную ячейку даже без всякого смещения. */
    public static double[] cabinetExtentMm(Screen s, CabinetType t, Workspace workspace) {
        double minX = 0, minY = 0;
        double maxX = s.getCols() * t.getWidthMm();
        double maxY = s.getRows() * t.getHeightMm();
        for (CabinetInstance cab : s.getCabinets()) {
            CabinetType eff = effectiveType(cab, t, workspace);
            double ew = eff != null ? eff.getWidthMm() : t.getWidthMm();
            double eh = eff != null ? eff.getHeightMm() : t.getHeightMm();
            double x0 = cab.getColIndex() * t.getWidthMm() + cab.getOffsetXMm();
            double y0 = cab.getRowIndex() * t.getHeightMm() + cab.getOffsetYMm();
            minX = Math.min(minX, x0);
            minY = Math.min(minY, y0);
            maxX = Math.max(maxX, x0 + ew);
            maxY = Math.max(maxY, y0 + eh);
        }
        return new double[]{minX, minY, maxX, maxY};
    }

    /** ФАКТИЧЕСКИЙ физический размер экрана, мм — {@code {ширина, высота}} прямоугольника,
     *  описанного вокруг ВИДИМЫХ кабинетов: скрытые («вырезанные») ячейки в него не входят,
     *  учитываются мм-смещения и фактический тип каждой ячейки (запрос 2026-10-02: Left 2 по
     *  настройкам — 14 колонок × 500 = 7 м, а кабинеты, реально стоящие в экране, дают 6,5 м, и
     *  таблица экранов/подписи/ригтех должны показывать именно эту цифру). Нет видимых
     *  кабинетов или типа — номинальная сетка ({@code cols × ширина, rows × высота}).
     *  Разрешение ({@link ScreenStats#resolutionWidthPx()}) и маски по-прежнему считаются по
     *  номинальной сетке — это размер холста, на который контент накладывается целиком. */
    public static double[] physicalSizeMm(Screen s, CabinetType t, Workspace workspace) {
        if (t == null) {
            return new double[]{0, 0};
        }
        double minX = Double.POSITIVE_INFINITY, minY = Double.POSITIVE_INFINITY;
        double maxX = Double.NEGATIVE_INFINITY, maxY = Double.NEGATIVE_INFINITY;
        for (CabinetInstance cab : s.getCabinets()) {
            if (cab.isHidden()) {
                continue;
            }
            CabinetType eff = effectiveType(cab, t, workspace);
            double ew = eff != null ? eff.getWidthMm() : t.getWidthMm();
            double eh = eff != null ? eff.getHeightMm() : t.getHeightMm();
            double x0 = cab.getColIndex() * t.getWidthMm() + cab.getOffsetXMm();
            double y0 = cab.getRowIndex() * t.getHeightMm() + cab.getOffsetYMm();
            minX = Math.min(minX, x0);
            minY = Math.min(minY, y0);
            maxX = Math.max(maxX, x0 + ew);
            maxY = Math.max(maxY, y0 + eh);
        }
        if (minX == Double.POSITIVE_INFINITY) {
            return new double[]{s.getCols() * t.getWidthMm(), s.getRows() * t.getHeightMm()};
        }
        return new double[]{maxX - minX, maxY - minY};
    }

    /** Перегрузка без workspace — не разрешает переопределение типа по ячейке
     *  (только свободное смещение). Оставлена для мест, где workspace недоступен
     *  или разрешение типа заведомо не нужно. */
    public static double[] cabinetExtentMm(Screen s, CabinetType t) {
        return cabinetExtentMm(s, t, null);
    }

    /** Экран физически представляет собой РОВНУЮ прямоугольную сетку одинаковых
     *  кабинетов — false, если у ЛЮБОЙ ВИДИМОЙ ячейки есть свободное мм-смещение
     *  (Task #7/v1.6) или переопределение типа (разный физический размер, Issue
     *  B/v1.6). Нужно экспорту в NovaLCT (см. NovaLctScrWriter) — формат "Standard
     *  Screen" (простая прямоугольная сетка, row/col-индекс на кабинет) и "Complex
     *  Screen" (произвольные прямоугольники, явные пиксельные X/Y/Width/Height на
     *  кабинет) в самом NovaLCT — РАЗНЫЕ бинарные структуры (подтверждено
     *  побайтовым разбором реального образца Complex Screen — там нет ни
     *  привычного 6-байтового якоря, ни JSON-маркера простого формата вовсе),
     *  выбор писать которую нужно делать ДО генерации байтов, а не пытаться
     *  впихнуть неровную форму в простой формат.
     *
     *  <p><b>Непрямоугольные типы с галочкой «прописывать как стандартный
     *  кабинет»</b> ({@link CabinetType#isExportAsStandardCabinet}) считаются
     *  обычными прямоугольными кабинетами того же пиксельного размера — см.
     *  {@link #exportsAsSameStandardCabinet}: экран, где нет непрямоугольных
     *  кабинетов «без галочки» (и нет смещений/разных разрешений), остаётся
     *  Standard.
     *
     *  <p><b>Скрытые ("вырезанные") ячейки НЕ форсируют Complex (2026-08-19,
     *  третий заход — см. ПОЛНУЮ историю в {@code NOVALCT_EXPORT.md})</b>. Коротко:
     *  первая попытка (тот же день) сделала ровно это же изменение БЕЗ изменения
     *  самой записи — реальный экспорт ДКФ (уличная сцена с арками) сломался у
     *  пользователя ("Failed to load screen information file!"), правку откатили.
     *  Вторая попытка (тоже тот же день) вернула прежнее поведение (скрытая ячейка
     *  форсирует Complex) — но пользователь объяснил, ЗАЧЕМ ему нужен именно
     *  Standard для таких экранов: Complex-конфигурация в самой NovaLCT кратно
     *  дольше и сложнее в настройке техником на площадке, чем Standard с
     *  blank-ячейками — то же самое, что реальные операторы NovaLCT делают сами
     *  (см. {@code NovaLctCombineHelper#combine}, реальный образец {@code 111.scr}).
     *  Третья попытка (эта) делает ОБЕ половины сразу: снимает Complex-гейт ЗДЕСЬ
     *  И реализует явную blank-запись ({@code card=0xFF}, ПОДТВЕРЖДЁННЫЙ сентинел
     *  из {@code 111.scr}) для скрытых ячеек в {@link NovaLctScrWriter#writeStandard}
     *  — то, чего не хватало в первой попытке (там ячейка просто НЕ писалась
     *  вовсе, а не помечалась blank-ом, отсюда и падение загрузки). НЕ повторяй
     *  первую попытку (просто снять гейт здесь) без проверки, что blank-запись
     *  в {@code NovaLctScrWriter} тоже на месте — они правятся ТОЛЬКО ВМЕСТЕ. */
    public static boolean isUniformRectangularGrid(Screen s, CabinetType defaultType, Workspace workspace) {
        return isUniformRectangularGrid(s, defaultType, workspace, null);
    }

    /** То же, но с учётом того, что Standard Screen хранит размер кабинета НА ПОРТ, а
     *  не на экран (подтверждено реальным образцом NovaLCT: порт 1 — 2×2 кабинета
     *  128×128, порт 2 — 2×2 кабинета 128×64 — в одном Standard-экране, см.
     *  {@code NOVALCT_EXPORT.md}). {@code portKeyByCabinetId} — id кабинета → ключ порта
     *  (карта+порт); кабинеты разных портов могут иметь разное разрешение, а на одном
     *  порту оно обязано совпадать, иначе экран — Complex. {@code null} — порты
     *  неизвестны/не поддержаны писателем этого пути (мультиэкранные Combine/Separate
     *  пишут один размер на блок): прежняя строгая проверка «одно разрешение на экран». */
    public static boolean isUniformRectangularGrid(Screen s, CabinetType defaultType, Workspace workspace,
                                                    java.util.Map<String, String> portKeyByCabinetId) {
        return complexReasons(s, defaultType, workspace, portKeyByCabinetId).isEmpty();
    }

    /** ПРИЧИНЫ, по которым экран нельзя записать как обычный (Standard) — человекочитаемый
     *  список для диалога экспорта («как прописывать экран»); пустой список — экран годится для
     *  Standard. Единственный источник правды: {@link #isUniformRectangularGrid} — это просто
     *  «причин нет». Критерии Standard:
     *  <ol>
     *    <li>кабинеты разных типов неотличимы при записи (оба прямоугольные либо с галочкой
     *    «прописывать как стандартный кабинет», хотя бы у одного она стоит); в режиме без карты
     *    портов ({@code portKeyByCabinetId == null}) — ещё и одно разрешение на весь экран;</li>
     *    <li>с картой портов: на ОДНОМ порту размер (px) кабинетов одинаковый — Standard хранит
     *    размер НА ПОРТ;</li>
     *    <li>кабинеты стоят ВСТЫК: каждый вплотную к правому краю левого соседа и к нижнему краю
     *    верхнего (по реальным мм-размерам типов и смещениям) — зазор или наезд даёт Complex,
     *    потому что Standard сам складывает размеры подряд ({@link #gridProblem});</li>
     *    <li>в сетке существуют все ячейки rows×cols (вырезанные — скрытые — допустимы).</li>
     *  </ol>
     *  Скрытые ячейки сами по себе Standard не мешают (см. javadoc выше), но вместе со смещениями
     *  плотность сетки проверить нельзя — это тоже причина. */
    public static java.util.List<String> complexReasons(Screen s, CabinetType defaultType, Workspace workspace,
                                                         java.util.Map<String, String> portKeyByCabinetId) {
        java.util.List<String> reasons = new ArrayList<>();
        boolean perPort = portKeyByCabinetId != null;
        java.util.Map<String, int[]> sizeByPort = new java.util.HashMap<>();
        java.util.Map<String, java.util.Set<String>> sizeNamesByPort = new java.util.LinkedHashMap<>();
        java.util.Set<String> badPorts = new java.util.LinkedHashSet<>();
        java.util.Set<String> typeProblems = new java.util.LinkedHashSet<>();
        for (CabinetInstance cab : s.getCabinets()) {
            if (cab.isHidden()) {
                continue;
            }
            CabinetType eff = effectiveType(cab, defaultType, workspace);
            if (eff != null && defaultType != null && !eff.getId().equals(defaultType.getId())
                    && !exportsAsSameStandardCabinet(eff, defaultType, perPort)) {
                typeProblems.add(describeTypeProblem(eff, defaultType, perPort));
            }
            String port = perPort ? portKeyByCabinetId.get(cab.getId()) : null;
            if (port != null) {
                CabinetType t = eff != null ? eff : defaultType;
                if (t != null) {
                    int[] size = {t.getResolutionWidth(), t.getResolutionHeight()};
                    sizeNamesByPort.computeIfAbsent(port, k -> new java.util.LinkedHashSet<>())
                            .add("«" + t.getName() + "» " + size[0] + "×" + size[1]);
                    int[] known = sizeByPort.putIfAbsent(port, size);
                    if (known != null && (known[0] != size[0] || known[1] != size[1])) {
                        badPorts.add(port);
                    }
                }
            }
        }
        reasons.addAll(typeProblems);
        for (String port : badPorts) {
            String[] cp = port.split(":");
            String label = cp.length == 2
                    ? modelMessage("nova.senderPort", (Integer.parseInt(cp[0]) + 1), (Integer.parseInt(cp[1]) + 1))
                    : port;
            reasons.add(modelMessage("nova.mixedPortCabinets", label, String.join(", ", sizeNamesByPort.get(port))));
        }
        if (s.getCabinets().size() != s.getRows() * s.getCols()) {
            reasons.add(modelMessage("nova.incompleteGrid", s.getCabinets().size(), (s.getRows() * s.getCols())));
        }
        String grid = gridProblem(s, defaultType, workspace);
        if (grid != null) {
            reasons.add(grid);
        }
        return reasons;
    }

    private static String describeTypeProblem(CabinetType eff, CabinetType def, boolean perPort) {
        if (!eff.isExportAsStandardCabinet() && !def.isExportAsStandardCabinet()) {
            return modelMessage("nova.differentTypes", eff.getName(), def.getName());
        }
        if (!isWritableAsStandard(eff)) {
            return modelMessage("nova.irregularCabinet", eff.getName());
        }
        if (!isWritableAsStandard(def)) {
            return modelMessage("nova.irregularScreenType", def.getName());
        }
        return modelMessage("nova.mixedResolution", eff.getName(), eff.getResolutionWidth(), eff.getResolutionHeight(),
                def.getName(), def.getResolutionWidth(), def.getResolutionHeight(),
                perPort ? "" : modelMessage("nova.oneScreenSize"));
    }

    /** Кабинеты стоят ВСТЫК? Standard раскладывает ячейки сам (x = сумма ширин левее в ряду,
     *  y = сумма высот выше в столбце), поэтому реальная геометрия обязана совпадать с такой
     *  укладкой. Смещения (Task #7/v1.6) НЕ мешают, если они лишь «подгоняют» кабинеты разного
     *  размера в плотную сетку (баг-репорт: у R1 верхний ряд кабинетов 320×160 в сетке 320×240
     *  сдвинут на 125 мм, чтобы стоять вплотную к следующему ряду — смещение само по себе
     *  отправляло экран в Complex).
     *
     *  <p>Проверка в мм по реальным размерам типов, только по ВИДИМЫМ ячейкам: каждая ячейка
     *  примыкает слева к правому краю левой соседки и сверху к нижнему краю верхней (допуск
     *  0.5 мм), все ячейки первого столбца стоят на одном X, первого ряда — на одном Y.
     *  Зазор/наезд/«ступенька» — не сетка. Скрытые ячейки в сочетании со смещениями — не
     *  проверяются (положение ячеек, из которых Standard складывает размеры, неизвестно).
     *  {@code null} — проблем нет (либо экран нельзя проверить: нет типа, неполная сетка — это
     *  отдельные причины). */
    static String gridProblem(Screen s, CabinetType defaultType, Workspace workspace) {
        if (defaultType == null || s.getCabinets().size() != s.getRows() * s.getCols()) {
            return null;
        }
        int rows = s.getRows();
        int cols = s.getCols();
        double[][] x0 = new double[rows][cols];
        double[][] y0 = new double[rows][cols];
        double[][] w = new double[rows][cols];
        double[][] h = new double[rows][cols];
        boolean[][] vis = new boolean[rows][cols];
        boolean hasOffsets = false;
        boolean hasHidden = false;
        for (CabinetInstance cab : s.getCabinets()) {
            int r = cab.getRowIndex();
            int c = cab.getColIndex();
            if (r < 0 || r >= rows || c < 0 || c >= cols) {
                return null;
            }
            if (cab.isHidden()) {
                hasHidden = true;
                continue;
            }
            if (cab.getOffsetXMm() != 0 || cab.getOffsetYMm() != 0) {
                hasOffsets = true;
            }
            CabinetType eff = effectiveType(cab, defaultType, workspace);
            if (eff == null) {
                eff = defaultType;
            }
            vis[r][c] = true;
            w[r][c] = eff.getWidthMm();
            h[r][c] = eff.getHeightMm();
            x0[r][c] = c * defaultType.getWidthMm() + cab.getOffsetXMm();
            y0[r][c] = r * defaultType.getHeightMm() + cab.getOffsetYMm();
        }
        if (hasOffsets && hasHidden) {
            return modelMessage("nova.hiddenOffsets");
        }
        final double eps = 0.5;
        double firstColX = Double.NaN;
        double firstRowY = Double.NaN;
        for (int r = 0; r < rows; r++) {
            for (int c = 0; c < cols; c++) {
                if (!vis[r][c]) {
                    continue;
                }
                if (c == 0) {
                    if (Double.isNaN(firstColX)) {
                        firstColX = x0[r][0];
                    } else if (Math.abs(x0[r][0] - firstColX) > eps) {
                        return modelMessage("grid.leftEdge", modelMessage("grid.cell", r + 1, c + 1));
                    }
                }
                if (r == 0) {
                    if (Double.isNaN(firstRowY)) {
                        firstRowY = y0[0][c];
                    } else if (Math.abs(y0[0][c] - firstRowY) > eps) {
                        return modelMessage("grid.topEdge", modelMessage("grid.cell", r + 1, c + 1));
                    }
                }
                if (c > 0 && vis[r][c - 1]) {
                    double gap = x0[r][c] - (x0[r][c - 1] + w[r][c - 1]);
                    if (Math.abs(gap) > eps) {
                        return gridGap("grid.horizontal", r, c, gap);
                    }
                }
                if (r > 0 && vis[r - 1][c]) {
                    double gap = y0[r][c] - (y0[r - 1][c] + h[r - 1][c]);
                    if (Math.abs(gap) > eps) {
                        return gridGap("grid.vertical", r, c, gap);
                    }
                }
            }
        }
        return null;
    }

    private static String gridGap(String key, int row, int column, double gap) {
        return modelMessage(key, modelMessage("grid.cell", row + 1, column + 1),
                gap > 0 ? modelMessage("grid.gap") : modelMessage("grid.overlap"), Math.round(Math.abs(gap)));
    }

    /** Два РАЗНЫХ типа кабинета в NovaLCT-экспорте неотличимы — оба пишутся как
     *  обычный прямоугольный кабинет одного и того же пиксельного размера, поэтому
     *  их смесь не вынуждает экран уходить в Complex Screen. Условия: хотя бы у
     *  одного из типов включено «прописывать как стандартный кабинет»
     *  ({@link CabinetType#isExportAsStandardCabinet}), каждый из двух либо
     *  прямоугольный, либо с этой галочкой (непрямоугольный БЕЗ галочки — прежний
     *  путь через Complex), и разрешение (px) совпадает — Standard хранит один
     *  cabW×cabH на весь экран. */
    static boolean exportsAsSameStandardCabinet(CabinetType a, CabinetType b) {
        return exportsAsSameStandardCabinet(a, b, false);
    }

    /** {@code ignoreResolution} — размер сверяется отдельно, по портам (см.
     *  {@link #isUniformRectangularGrid(Screen, CabinetType, Workspace, java.util.Map)}). */
    static boolean exportsAsSameStandardCabinet(CabinetType a, CabinetType b, boolean ignoreResolution) {
        if (!a.isExportAsStandardCabinet() && !b.isExportAsStandardCabinet()) {
            return false;
        }
        return isWritableAsStandard(a) && isWritableAsStandard(b)
                && (ignoreResolution
                || (a.getResolutionWidth() == b.getResolutionWidth()
                && a.getResolutionHeight() == b.getResolutionHeight()));
    }

    /** Список названий типов, из-за которых экран ушёл бы в Complex ТОЛЬКО потому, что
     *  кабинеты с галочкой «прописывать как стандартный» ({@link
     *  CabinetType#isExportAsStandardCabinet}) отличаются по разрешению (px) от типа
     *  экрана по умолчанию — Standard хранит один размер на порт, а не на кабинет,
     *  так что такой экран пишется как Complex (см. {@code NOVALCT_EXPORT.md}).
     *  Пустой список — предупреждать не о чем (в т.ч. если Complex вызван чем-то
     *  другим: смещением, непрямоугольным типом без галочки и т.п. — это прежнее,
     *  ожидаемое поведение). */
    public static java.util.List<String> standardSizeMismatchTypeNames(Screen s, CabinetType defaultType,
                                                                        Workspace workspace) {
        return standardSizeMismatchTypeNames(s, defaultType, workspace, null);
    }

    /** С {@code portKeyByCabinetId} (см. {@link #isUniformRectangularGrid(Screen,
     *  CabinetType, Workspace, java.util.Map)}) виноваты только типы, чьи кабинеты с
     *  РАЗНЫМ разрешением попали на ОДИН порт; без карты — любые типы с галочкой, чьё
     *  разрешение отличается от типа экрана. */
    public static java.util.List<String> standardSizeMismatchTypeNames(Screen s, CabinetType defaultType,
                                                                        Workspace workspace,
                                                                        java.util.Map<String, String> portKeyByCabinetId) {
        java.util.List<String> names = new ArrayList<>();
        if (defaultType == null) {
            return names;
        }
        if (portKeyByCabinetId == null) {
            for (CabinetInstance cab : s.getCabinets()) {
                if (cab.isHidden()) {
                    continue;
                }
                CabinetType eff = effectiveType(cab, defaultType, workspace);
                if (eff == null || eff.getId().equals(defaultType.getId()) || names.contains(eff.getName())) {
                    continue;
                }
                boolean flagged = eff.isExportAsStandardCabinet() || defaultType.isExportAsStandardCabinet();
                if (flagged && isWritableAsStandard(eff) && isWritableAsStandard(defaultType)
                        && (eff.getResolutionWidth() != defaultType.getResolutionWidth()
                        || eff.getResolutionHeight() != defaultType.getResolutionHeight())) {
                    names.add(eff.getName());
                }
            }
            return names;
        }
        java.util.Map<String, java.util.List<CabinetType>> typesByPort = new java.util.LinkedHashMap<>();
        for (CabinetInstance cab : s.getCabinets()) {
            String port = cab.isHidden() ? null : portKeyByCabinetId.get(cab.getId());
            CabinetType eff = effectiveType(cab, defaultType, workspace);
            if (port != null && eff != null) {
                typesByPort.computeIfAbsent(port, k -> new ArrayList<>()).add(eff);
            }
        }
        for (java.util.List<CabinetType> types : typesByPort.values()) {
            CabinetType first = types.get(0);
            boolean mixed = false;
            for (CabinetType t : types) {
                if (t.getResolutionWidth() != first.getResolutionWidth()
                        || t.getResolutionHeight() != first.getResolutionHeight()) {
                    mixed = true;
                }
            }
            if (!mixed) {
                continue;
            }
            for (CabinetType t : types) {
                if ((t.isExportAsStandardCabinet() || !t.isNonRectangular()) && !names.contains(t.getName())) {
                    names.add(t.getName());
                }
            }
        }
        return names;
    }

    private static boolean isWritableAsStandard(CabinetType t) {
        return !t.isNonRectangular() || t.isExportAsStandardCabinet();
    }

    /** Эффективный размер ячейки (px) для конкретного кабинета — если у него
     *  переопределён тип (см. {@link #effectiveType}) и он физически отличается по
     *  габаритам от типа экрана по умолчанию, ячейка рисуется ПРОПОРЦИОНАЛЬНО
     *  больше/меньше номинальной cellW/cellH, а не втискивается в неё — иначе
     *  комбинация кабинетов разных габаритов на одном экране визуально неотличима
     *  от однородной сетки (баг-репорт: добавил кабинет 500×1000мм в экран с типом
     *  500×500мм — «не изменил размеры модельки, которые должны были подстроиться
     *  под его габариты»). Привязка (левый верхний угол ячейки, см. cabX/cabY)
     *  остаётся номинальной — растёт/уменьшается только сам прямоугольник, поэтому
     *  более крупный кабинет визуально перекрывает соседние ячейки вместо
     *  перестройки всей сетки. */
    public static double effectiveCellW(CabinetType effective, CabinetType defaultType, double cellW) {
        if (effective == null || defaultType == null || defaultType.getWidthMm() <= 0) {
            return cellW;
        }
        return cellW * (effective.getWidthMm() / defaultType.getWidthMm());
    }

    public static double effectiveCellH(CabinetType effective, CabinetType defaultType, double cellH) {
        if (effective == null || defaultType == null || defaultType.getHeightMm() <= 0) {
            return cellH;
        }
        return cellH * (effective.getHeightMm() / defaultType.getHeightMm());
    }

    /** Заполняет экран сеткой rows x cols новых кабинетов. Цепочки теперь хранятся
     *  на уровне сцены (см. Task #78), а не экрана — для только что созданного
     *  экрана их всё равно ещё ни у кого нет, дополнительная очистка не нужна. */
    public static void buildGrid(Screen screen) {
        List<CabinetInstance> cabinets = new ArrayList<>();
        for (int r = 0; r < screen.getRows(); r++) {
            for (int c = 0; c < screen.getCols(); c++) {
                cabinets.add(new CabinetInstance(r, c));
            }
        }
        screen.setCabinets(cabinets);
    }

    /** При уменьшении сначала расходуем пустой край справа/снизу, затем слева/сверху.
     * Внутренние пустоты сохраняются. Сдвиг компенсируется в координатах сцены. */
    public static void resizeGrid(Screen screen, int newRows, int newCols, Scene scene) {
        resizeGrid(screen, newRows, newCols, scene, null);
    }

    private record Extent(int top, int left, int bottom, int right) { }

    private static Extent visibleExtent(Screen screen) {
        int top = screen.getRows(), left = screen.getCols(), bottom = -1, right = -1;
        for (CabinetInstance c : screen.getCabinets()) {
            if (c.isHidden()) continue;
            top = Math.min(top, c.getRowIndex());
            left = Math.min(left, c.getColIndex());
            bottom = Math.max(bottom, c.getRowIndex());
            right = Math.max(right, c.getColIndex());
        }
        return bottom < 0 ? null : new Extent(top, left, bottom, right);
    }

    /** Удаление в редакторе убирает целиком пустые поля. Совсем пустая сетка остаётся для повторной расстановки. */
    static void trimEmptyBorders(Screen screen, CabinetType type, Scene scene) {
        Extent e = visibleExtent(screen);
        if (e == null) return;
        int rows = e.bottom - e.top + 1, cols = e.right - e.left + 1;
        if (rows == screen.getRows() && cols == screen.getCols()) return;
        applyGridBounds(screen, rows, cols, scene, type, e.top, e.left);
    }

    static void resizeGrid(Screen screen, int newRows, int newCols, Scene scene, CabinetType type) {
        Extent e = visibleExtent(screen);
        int top = e == null ? 0 : Math.min(e.top, Math.max(0, e.bottom + 1 - newRows));
        int left = e == null ? 0 : Math.min(e.left, Math.max(0, e.right + 1 - newCols));
        applyGridBounds(screen, newRows, newCols, scene, type, top, left);
    }

    private static void applyGridBounds(Screen screen, int newRows, int newCols, Scene scene, CabinetType type,
                                        int top, int left) {
        Set<String> removedIds = new HashSet<>();
        List<CabinetInstance> kept = new ArrayList<>();
        java.util.BitSet occupied = new java.util.BitSet();
        for (CabinetInstance c : screen.getCabinets()) {
            int r = c.getRowIndex() - top, col = c.getColIndex() - left;
            if (r >= 0 && col >= 0 && r < newRows && col < newCols) {
                c.setRowIndex(r);
                c.setColIndex(col);
                occupied.set(r * newCols + col);
                kept.add(c);
            } else {
                removedIds.add(c.getId());
            }
        }
        for (int r = 0; r < newRows; r++) {
            for (int c = 0; c < newCols; c++) {
                if (!occupied.get(r * newCols + c)) kept.add(new CabinetInstance(r, c));
            }
        }
        if (type != null && (top != 0 || left != 0)) {
            screen.setPosXMm(screen.getPosXMm() + left * type.getWidthMm());
            screen.setPosYMm(screen.getPosYMm() + top * type.getHeightMm());
            if (left != 0) for (var tower : screen.getStructureTowerPlacements())
                tower.setAnchorXMm(tower.getAnchorXMm() - left * type.getWidthMm());
        }
        if (newRows < screen.getRows() || newCols < screen.getCols()) {
            var floor = new ArrayList<>(screen.getFloorFrameCells());
            floor.removeIf(f -> f.getRow() < top || f.getCol() < left || f.getRow() >= top + newRows
                    || f.getCol() >= left + newCols);
            for (var f : floor) {
                f.setRow(f.getRow() - top);
                f.setCol(f.getCol() - left);
            }
            screen.setFloorFrameCells(floor);
            var areas = new ArrayList<>(screen.getPowerAutoAreas());
            areas.removeIf(area -> {
                var rect = area.getRect();
                int r0 = Math.max(0, rect.getRow0() - top), c0 = Math.max(0, rect.getCol0() - left);
                int r1 = Math.min(newRows - 1, rect.getRow1() - top), c1 = Math.min(newCols - 1, rect.getCol1() - left);
                if (r0 > r1 || c0 > c1) return true;
                area.setRect(new com.vjstb.ledscheme.model.GridRect(r0, c0, r1, c1));
                return false;
            });
            screen.setPowerAutoAreas(areas);
        }
        screen.setCabinets(kept);
        screen.setRows(newRows);
        screen.setCols(newCols);

        if (!removedIds.isEmpty() && scene != null) {
            // An empty signal chain may reserve a backup port. Only drop chains emptied by this crop.
            scene.getPowerChains().removeIf(ch -> ch.getCabinetInstanceIds().removeAll(removedIds)
                    && ch.getCabinetInstanceIds().isEmpty());
            scene.getSignalChains().removeIf(ch -> ch.getCabinetInstanceIds().removeAll(removedIds)
                    && ch.getCabinetInstanceIds().isEmpty());
        }
    }

    /** Бросается {@link #addCabinetAt}, когда добавление невозможно (текст показывается пользователю). */
    public static final class CabinetAddException extends RuntimeException {
        public CabinetAddException(String message) {
            super(message);
        }
    }

    /** Переносит данные экрана, привязанные к сетке, при добавлении кабинета слева/сверху (индексы кабинетов уже
     *  сдвинуты). Напольные рамы адресуются {@code (ряд, колонка)} кабинета — сдвигаются вместе с ними. Ручные башни
     *  лежат в координатах экрана — при сдвиге влево едут на ширину ячейки. Ячейки автоматического конструктива
     *  адресуются индексом башни (x-геометрия, не колонка кабинета), поэтому при сдвиге влево сбрасываются и
     *  пересобираются {@code AppModel} по новой форме (ручные клики по рамам в этом случае теряются); сдвиг вверх
     *  башен не меняет — как и рост вниз, конструктив пересчитывается по новой высоте. */
    private static void shiftStructureData(Screen screen, CabinetType type, int shiftRows, int shiftCols) {
        for (com.vjstb.ledscheme.model.FloorFrameCell f : screen.getFloorFrameCells()) {
            f.setRow(f.getRow() + shiftRows);
            f.setCol(f.getCol() + shiftCols);
        }
        if (shiftCols > 0) {
            if (type != null) {
                for (com.vjstb.ledscheme.model.StructureTowerPlacement t : screen.getStructureTowerPlacements()) {
                    t.setAnchorXMm(t.getAnchorXMm() + shiftCols * type.getWidthMm());
                }
            }
            clearStructureCells(screen);
        }
    }

    /**
     * Добавляет кабинет в ячейку {@code (row, col)} сетки экрана — вплоть до одной ячейки за каждой границей
     * (запрос 2026-11-14: «добавить кабинет», а не «нарастить экран и удалить лишние»).
     *
     * <ul>
     * <li>Ячейка внутри сетки и скрыта — просто возвращается на место (как «Восстановить кабинет»); уже видимая —
     *     ничего не меняется.</li>
     * <li>Ячейка за правой/нижней границей — сетка растёт, новые ячейки, кроме нужной, создаются СКРЫТЫМИ (экран не
     *     обрастает лишними кабинетами). Остальные кабинеты не двигаются.</li>
     * <li>Ячейка за левой/верхней границей ({@code col < 0}, {@code row < 0}) — индексы всех кабинетов сдвигаются, а
     *     позиция экрана на сцене уменьшается на размер ячейки, чтобы существующие кабинеты физически остались на месте.
     *     Подписи «ряд,колонка» на масках пересчитываются (нумерация идёт от левого верхнего угла сетки, как всегда).</li>
     * </ul>
     * Разрешение экрана и маски всегда считаются по всей сетке {@code rows × cols} (скрытые ячейки занимают своё
     * место), поэтому после добавления оно меняется ровно на столбец/ряд ячеек. Цепочки ссылаются на кабинеты по id и
     * не затрагиваются.
     *
     * @return добавленный (или возвращённый) кабинет
     * @throws CabinetAddException ячейка дальше чем на одну за границей
     */
    public static CabinetInstance addCabinetAt(Screen screen, CabinetType defaultType, int row, int col) {
        if (row < -1 || col < -1 || row > screen.getRows() || col > screen.getCols()) {
            throw new CabinetAddException(UiText.get("stageModel", "cabinet.adjacent"));
        }
        int shiftRows = row < 0 ? 1 : 0;
        int shiftCols = col < 0 ? 1 : 0;
        int r = row + shiftRows;
        int c = col + shiftCols;
        int newRows = Math.max(screen.getRows() + shiftRows, r + 1);
        int newCols = Math.max(screen.getCols() + shiftCols, c + 1);
        CabinetInstance existing = findAt(screen.getCabinets(), row, col);
        if (existing != null) {
            existing.setHidden(false); // ячейка внутри сетки: восстановить, если была скрыта
            return existing;
        }
        if (shiftRows > 0 || shiftCols > 0) {
            for (CabinetInstance cab : screen.getCabinets()) {
                cab.setRowIndex(cab.getRowIndex() + shiftRows);
                cab.setColIndex(cab.getColIndex() + shiftCols);
            }
            if (defaultType != null) {
                screen.setPosXMm(screen.getPosXMm() - shiftCols * defaultType.getWidthMm());
                screen.setPosYMm(screen.getPosYMm() - shiftRows * defaultType.getHeightMm());
            }
            shiftStructureData(screen, defaultType, shiftRows, shiftCols);
        }
        List<CabinetInstance> all = new ArrayList<>(screen.getCabinets());
        CabinetInstance added = null;
        for (int rr = 0; rr < newRows; rr++) {
            for (int cc = 0; cc < newCols; cc++) {
                if (findAt(all, rr, cc) == null) {
                    CabinetInstance cab = new CabinetInstance(rr, cc);
                    boolean target = rr == r && cc == c;
                    cab.setHidden(!target);
                    all.add(cab);
                    if (target) {
                        added = cab;
                    }
                }
            }
        }
        screen.setCabinets(all);
        screen.setRows(newRows);
        screen.setCols(newCols);
        return added;
    }

    /** Башня в позиции {@code towerX} (мм, центр) поддерживает хотя бы один РЕАЛЬНО
     *  существующий (не {@code hidden}) кабинет НА САМОМ НИЖНЕМ РЯДУ экрана в своей зоне
     *  ответственности ({@code towerX} ± половина шага башен) — по прямому указанию
     *  пользователя (Phase 2.2): "если в экране есть отсутствующие кабинеты, то для них башни
     *  не строятся". Проверяется ИМЕННО нижний ряд (не любой ряд в столбце) — баг-репорт:
     *  экран с проёмом-аркой (вырезаны нижние ряды, верхние остались) всё равно "видел"
     *  видимый кабинет где-то выше в столбце и считал башню нужной, хотя башне, растущей от
     *  земли, физически нечего поддерживать под этим проёмом — башня опирается на землю и
     *  растёт вверх, а не "телепортируется" через пустоту к оставшимся верхним кабинетам.
     *  {@code type == null} — форма экрана неизвестна, не фильтруем (безопасный дефолт —
     *  строить, а не молча пропускать). */
    private static boolean towerHasCabinetContent(Screen screen, CabinetType type, double towerX, double spacing) {
        if (type == null) {
            return true;
        }
        double halfSpan = spacing / 2.0;
        double cellW = type.getWidthMm();
        int bottomRow = screen.getRows() - 1;
        for (CabinetInstance cab : screen.getCabinets()) {
            if (cab.isHidden() || cab.getRowIndex() != bottomRow) {
                continue;
            }
            double left = cab.getColIndex() * cellW;
            double right = left + cellW;
            if (right > towerX - halfSpan && left < towerX + halfSpan) {
                return true;
            }
        }
        return false;
    }

    /** Раздельная башня (2026-10-01) закрывает отрезок {@code [uMin, uMax]} развёрнутой ширины
     *  экрана — нужна, если на нём есть хотя бы один видимый кабинет НИЖНЕГО ряда (то же
     *  правило, что {@link #towerHasCabinetContent} для столба стены). */
    private static boolean spanHasCabinetContent(Screen screen, CabinetType type, double uMin, double uMax) {
        if (type == null) {
            return true;
        }
        double cellW = type.getWidthMm();
        int bottomRow = screen.getRows() - 1;
        for (CabinetInstance cab : screen.getCabinets()) {
            if (cab.isHidden() || cab.getRowIndex() != bottomRow) {
                continue;
            }
            double left = cab.getColIndex() * cellW;
            if (left + cellW > uMin && left < uMax) {
                return true;
            }
        }
        return false;
    }

    /** Пересобирает списки реально существующих ячеек ОБЪЁМНОЙ башни наземного конструктива
     *  ({@link Screen#getStructureFrameCells()}/{@code getStructurePeremychkaCells()}/
     *  {@code getStructureBaseFrameCells()}) под новые номинальные границы сетки — ТОТ ЖЕ
     *  приём, что {@link #resizeGrid} для {@link CabinetInstance}: позиции, всё ещё
     *  попадающие в новые границы, СОХРАНЯЮТ СВОЮ ЗАПИСЬ КАК ЕСТЬ (включая {@code hidden} —
     *  «Рассчитать конструктив» после правки только высоты башни не должно молча возвращать
     *  вручную убранные пользователем сегменты, тот же принцип, что {@code hidden} у
     *  {@link CabinetInstance} переживает resize сетки экрана), позиции без записи ВНУТРИ
     *  новых границ получают новую видимую (hidden=false) запись, а записи ВНЕ новых границ
     *  выбрасываются целиком (как у resizeGrid). Четыре независимые оси (Phase 2.1 — башня
     *  объёмная, не плоская; Phase 2.2 — добавлены усилительные рамы выноса): вертикальные рамы
     *  ядра по (башня × ряд[перед/зад] × сегмент), перемычки — по (башня × уровень), базовые
     *  рамы — по (башня × секция выноса, 0=ядро), усилительные рамы выноса — по (башня × секция
     *  выноса, начиная с 1, {@code row == 2} в том же списке, что и рамы ядра, см.
     *  {@code StructureFrameCell} class-javadoc). {@code Screen#isStructureIncludeBaseFrame()}
     *  сюда сознательно НЕ передаётся — этот чекбокс влияет только на то, показывает/считает ли
     *  конструктив базовые/усилительные рамы вообще (см. {@code StructureCalc}/
     *  {@code ui.Structure3DPanel}), сама расстановка внутри списка от него не зависит,
     *  вызывающая сторона ({@code AppModel#updateScreenStructure}) сохраняет флаг на
     *  {@code Screen} отдельно.
     *
     * <p><b>Round 5 — задний ряд короче переднего</b> (баг-репорт по фото реальной башни: с
     *  фронта видна ОДНА полноразмерная лестничная рама, задний ряд — просто короткая опора):
     *  {@code row == 0} (передний) ограничен {@code verticalFramesPerTower}, {@code row == 1}
     *  (задний) — отдельным, обычно намного меньшим {@code backRowSegments}.
     *
     * <p><b>Форма экрана (Phase 2.2)</b>: башня по номинальному шагу, под которой на экране НЕТ
     *  ни одного видимого кабинета (см. {@link #towerHasCabinetContent}), ПОЛНОСТЬЮ исключается
     *  из всех трёх осей — как если бы её индекс был вне {@code towerCount} — это касается и
     *  сохранения уже существующих (в т.ч. вручную отредактированных) ячеек: если форма экрана
     *  изменилась и башня осталась без кабинетов под собой, её ячейки выбрасываются при
     *  следующем «Рассчитать». Ручное добавление кликом в 3D ({@code AppModel
     *  #toggleStructureFrameCell}) этому правилу НЕ подчиняется — фильтр действует только здесь,
     *  при автогенерации.
     *
     * <p><b>Round 10 — {@code coreBaseSectionCount}</b> (баг-репорт: "плита должна не
     *  рендериться как N рам, а являться N отдельными рамами. Башни могут быть глубиной 0.5,
     *  в таком случае текущее основание не будет подходить по габаритам") — "ядро" базовой рамы
     *  (секция выноса, ближайшая к экрану) раньше было ВСЕГДА ровно одной {@code
     *  StructureBaseFrameCell} (index 0), покрывающей ВСЮ глубину под обоими рядами сразу
     *  (произвольный, не каталожный размер). Теперь вызывающая сторона ({@code
     *  AppModel#updateScreenStructure}, знающая реальные габариты выбранных типов рамы через
     *  {@code Workspace}) сама считает {@code StructureCalc#coreBaseSectionCount(frameW,
     *  sectionDepthMm)} и передаёт сюда — ядро занимает индексы {@code [0, coreBaseSectionCount)},
     *  каждый — РЕАЛЬНЫЙ, независимо переключаемый модуль каталожного размера, а не одна
     *  большая плита; секции выноса начинаются с {@code coreBaseSectionCount}, а не жёстко с 1.
     *  {@code ScreenLogic} сам не знает габаритов рамы (нет доступа к {@code Workspace}) —
     *  параметр всегда приходит уже вычисленным, как и остальные номинальные счётчики здесь. */
    public static void regenerateStructureCells(Screen screen, CabinetType type, int towerCount,
            int verticalFramesPerTower, int backRowSegments, int peremychkaLevels, int extendedBaseSections,
            int coreBaseSectionCount) {
        regenerateStructureCells(screen, type, towerCount, verticalFramesPerTower, backRowSegments,
                peremychkaLevels, extendedBaseSections, coreBaseSectionCount, null);
    }

    /** То же, с поддержкой РАЗДЕЛЬНЫХ башен (изогнутый экран или прямой с зазором, запрос
     *  2026-10-01, см. {@link StructureCurveMath}). {@code separateTowerSpansMm == null} —
     *  прежняя «стена»: столбы по шагу {@link StructureCalc#DEFAULT_TOWER_SPACING_MM} от левого
     *  края, перемычки/основание в КАЖДОМ промежутке между соседними столбами (поведение не
     *  менялось). Иначе {@code towerCount} — число СТОЛБОВ = 2 × число башен, башня {@code k}
     *  — столбы {@code 2k}/{@code 2k+1}, элемент списка {@code k} — отрезок развёрнутой
     *  ширины экрана {@code [uMin, uMax]}, который она закрывает
     *  ({@link StructureCurveMath#towerScreenSpanMm}). Башня валидна целиком (оба столба), если
     *  на этом отрезке есть видимый кабинет нижнего ряда — то же правило, что у столба стены.
     *  Перемычки и основание — ТОЛЬКО внутри башни (промежуток {@code 2k → 2k+1}); между
     *  башнями (промежуток {@code 2k+1 → 2k+2}) соединений нет — там зазор. */
    public static void regenerateStructureCells(Screen screen, CabinetType type, int towerCount,
            int verticalFramesPerTower, int backRowSegments, int peremychkaLevels, int extendedBaseSections,
            int coreBaseSectionCount, List<double[]> separateTowerSpansMm) {
        // номинальная рама 950 / стакан 50 (в этой сигнатуре габаритов рамы нет — их знает AppModel и
        // передаёт готовые списки перекладин в сигнатуре ниже)
        double cup = screen.isStructureWithoutCups() ? 0 : StructureCupMath.DEFAULT_CUP_HEIGHT_MM;
        double crossT = StructureCupMath.crossbarThicknessMm(StructureCalc.DEFAULT_FRAME_WIDTH_MM);
        double interval = screen.getStructurePeremychkaIntervalMm();
        regenerateStructureCells(screen, type, towerCount, verticalFramesPerTower, backRowSegments,
                peremychkaLevels, extendedBaseSections, coreBaseSectionCount, separateTowerSpansMm,
                StructureCupMath.autoRungs(950, cup, crossT, verticalFramesPerTower, interval, peremychkaLevels),
                StructureCupMath.autoRungs(950, cup, crossT, backRowSegments, interval, peremychkaLevels));
    }

    /** То же с готовыми АВТО-перекладинами перемычек (запрос 2026-10-22): {@code frontRungs}/{@code
     *  backRungs} — номера перекладин ({@code рама·3 + 0/1/2}), на которые «Предварительный расчёт»
     *  ставит перемычки переднего/заднего ряда (по интервалу {@link
     *  Screen#getStructurePeremychkaIntervalMm()}, {@link StructureCupMath#autoRungs}). Уже стоящие
     *  перемычки (в том числе поставленные руками на ЛЮБУЮ перекладину) сохраняются, пока рама их ряда
     *  существует номинально; недостающие авто-перекладины добавляются. */
    public static void regenerateStructureCells(Screen screen, CabinetType type, int towerCount,
            int verticalFramesPerTower, int backRowSegments, int peremychkaLevels, int extendedBaseSections,
            int coreBaseSectionCount, List<double[]> separateTowerSpansMm, List<Integer> frontRungs,
            List<Integer> backRungs) {
        dedupeStructureCells(screen);
        double spacing = StructureCalc.DEFAULT_TOWER_SPACING_MM;
        boolean separate = separateTowerSpansMm != null;
        Set<Integer> validTowers = new HashSet<>();
        if (separate) {
            for (int k = 0; k < separateTowerSpansMm.size() && 2 * k + 1 < towerCount; k++) {
                double[] span = separateTowerSpansMm.get(k);
                // span == null — ручная расстановка (2026-10-22): башня стоит там, куда её поставил
                // инженер, независимо от того, есть ли под ней кабинеты экрана.
                if (span == null || spanHasCabinetContent(screen, type, span[0], span[1])) {
                    validTowers.add(2 * k);
                    validTowers.add(2 * k + 1);
                }
            }
        } else {
            for (int t = 0; t < towerCount; t++) {
                if (towerHasCabinetContent(screen, type, t * spacing, spacing)) {
                    validTowers.add(t);
                }
            }
        }
        // Раздельные башни: перемычка/основание только в промежутке ВНУТРИ башни (чётный
        // левый столб), в стене -- в любом промежутке между валидными соседями.
        java.util.function.IntPredicate gapAllowed = separate ? t -> Math.floorMod(t, 2) == 0 : t -> true;

        List<StructureFrameCell> frames = screen.getStructureFrameCells();
        List<StructureFrameCell> keptFrames = new ArrayList<>();
        for (StructureFrameCell c : frames) {
            int rowLimit = c.getRow() == 0 ? verticalFramesPerTower : backRowSegments;
            if (validTowers.contains(c.getTowerIndex()) && c.getRow() < 2 && c.getSegmentIndex() < rowLimit) {
                keptFrames.add(c);
            }
        }
        for (int t : validTowers) {
            for (int row = 0; row < 2; row++) {
                int rowLimit = row == 0 ? verticalFramesPerTower : backRowSegments;
                for (int seg = 0; seg < rowLimit; seg++) {
                    int ft = t;
                    int fr = row;
                    int fs = seg;
                    if (keptFrames.stream().noneMatch(c -> c.matches(ft, fr, fs))) {
                        keptFrames.add(new StructureFrameCell(ft, fr, fs));
                    }
                }
            }
        }

        // Round 10 (баг-репорт: "эта пластина должна не рендериться как 2 рамы, а являться 2
        // отдельными рамами") -- "ядро" базовой рамы больше не ОДНА секция (index 0), а
        // {@code coreSections} штук РЕАЛЬНЫХ, независимо переключаемых модулей каталожного
        // размера (см. StructureCalc#coreBaseSectionCount) -- усилительные рамы выноса
        // (row == 2) по-прежнему идут ТОЛЬКО в секциях выноса, но те теперь начинаются с
        // {@code coreSections}, а не жёстко с 1.
        int coreSections = Math.max(1, coreBaseSectionCount);
        int sectionCount = coreSections + Math.max(0, extendedBaseSections);
        for (StructureFrameCell c : frames) {
            if (validTowers.contains(c.getTowerIndex()) && c.getRow() == 2
                    && c.getSegmentIndex() >= coreSections && c.getSegmentIndex() < sectionCount) {
                keptFrames.add(c);
            }
        }
        for (int t : validTowers) {
            for (int section = coreSections; section < sectionCount; section++) {
                int ft = t;
                int fsec = section;
                if (keptFrames.stream().noneMatch(c -> c.matches(ft, 2, fsec))) {
                    keptFrames.add(new StructureFrameCell(ft, 2, fsec));
                }
            }
        }
        screen.setStructureFrameCells(keptFrames);

        // Round 14 — откат Round 13: пользователь явно попросил вернуть сплошную стену
        // конструктива по умолчанию ("пусть для экрана генерится стена конструктива, при
        // необходимости инженер сам удалит ненужные рамы") — перемычка/база между СОСЕДНИМИ
        // башнями (Round 5-7) снова заполняют автоматически ЛЮБОЙ валидный зазор (обе башни
        // валидны, см. towerHasCabinetContent), а не только сохраняют то, что расставлено
        // вручную — убрать лишнее одним кликом по существующей детали в 3D проще, чем
        // достраивать недостающее по одному призраку за раз.
        List<StructurePeremychkaCell> peremychki = screen.getStructurePeremychkaCells();
        List<StructurePeremychkaCell> keptPeremychki = new ArrayList<>();
        for (StructurePeremychkaCell c : peremychki) {
            boolean gapValid = validTowers.contains(c.getTowerIndex()) && validTowers.contains(c.getTowerIndex() + 1)
                    && gapAllowed.test(c.getTowerIndex());
            // перекладина принадлежит раме ряда: рамы с таким номером номинально нет — перемычке не к чему
            // крепиться
            int rowSegments = c.getRow() == 0 ? verticalFramesPerTower : backRowSegments;
            if (gapValid && Math.floorDiv(c.getLevelIndex(), 3) < rowSegments) {
                keptPeremychki.add(c);
            }
        }
        for (int t : validTowers) {
            if (!validTowers.contains(t + 1) || !gapAllowed.test(t)) {
                continue;
            }
            for (int row = 0; row < 2; row++) {
                for (int rung : row == 0 ? frontRungs : backRungs) {
                    int ft = t;
                    int fr = row;
                    int fl = rung;
                    if (keptPeremychki.stream().noneMatch(c -> c.matches(ft, fr, fl))) {
                        keptPeremychki.add(new StructurePeremychkaCell(ft, fr, fl));
                    }
                }
            }
        }
        screen.setStructurePeremychkaCells(keptPeremychki);

        // То же самое для опорной рамы (Round 7) — соединение соседних башен основанием тоже
        // снова заполняется автоматически, тем же правилом, что и перемычка выше.
        List<StructureBaseFrameCell> baseCells = screen.getStructureBaseFrameCells();
        List<StructureBaseFrameCell> keptBase = new ArrayList<>();
        for (StructureBaseFrameCell c : baseCells) {
            boolean gapValid = validTowers.contains(c.getTowerIndex()) && validTowers.contains(c.getTowerIndex() + 1)
                    && gapAllowed.test(c.getTowerIndex());
            if (gapValid && c.getSectionIndex() < sectionCount) {
                keptBase.add(c);
            }
        }
        for (int t : validTowers) {
            if (!validTowers.contains(t + 1) || !gapAllowed.test(t)) {
                continue;
            }
            for (int section = 0; section < sectionCount; section++) {
                int ft = t;
                int fsec = section;
                if (keptBase.stream().noneMatch(c -> c.matches(ft, fsec))) {
                    keptBase.add(new StructureBaseFrameCell(ft, fsec));
                }
            }
        }
        screen.setStructureBaseFrameCells(keptBase);
    }

    /** Убирает башню {@code tower} (столбы {@code 2·tower}/{@code 2·tower+1}) ручной расстановки:
     *  её запись положения и ВСЕ её ячейки (рамы обоих столбов, усилительные рамы, перемычки и
     *  основание — у них {@code towerIndex} левого столба {@code 2·tower}), а башни с большими
     *  номерами сдвигаются на одну вниз — и записи положения, и ячейки: нумерация должна оставаться
     *  сплошной (столбы {@code 2k}/{@code 2k+1}, на этом держится регенерация и 3D). Номинальное
     *  число столбов {@code structureTowerCount} уменьшается на 2. Нет такой башни — ничего не
     *  делает и возвращает {@code false}. */
    public static boolean removeStructureTower(Screen screen, int tower) {
        List<StructureTowerPlacement> placements = screen.getStructureTowerPlacements();
        if (screen.towerPlacementOf(tower) == null) {
            return false;
        }
        List<StructureTowerPlacement> keptPlacements = new ArrayList<>();
        for (StructureTowerPlacement p : placements) {
            if (p.getTowerIndex() == tower) {
                continue;
            }
            if (p.getTowerIndex() > tower) {
                p.setTowerIndex(p.getTowerIndex() - 1);
            }
            keptPlacements.add(p);
        }
        screen.setStructureTowerPlacements(keptPlacements);
        int lo = 2 * tower;
        List<StructureFrameCell> frames = new ArrayList<>();
        for (StructureFrameCell c : screen.getStructureFrameCells()) {
            if (c.getTowerIndex() == lo || c.getTowerIndex() == lo + 1) {
                continue;
            }
            if (c.getTowerIndex() > lo + 1) {
                c.setTowerIndex(c.getTowerIndex() - 2);
            }
            frames.add(c);
        }
        screen.setStructureFrameCells(frames);
        List<StructurePeremychkaCell> peremychki = new ArrayList<>();
        for (StructurePeremychkaCell c : screen.getStructurePeremychkaCells()) {
            if (c.getTowerIndex() == lo || c.getTowerIndex() == lo + 1) {
                continue;
            }
            if (c.getTowerIndex() > lo + 1) {
                c.setTowerIndex(c.getTowerIndex() - 2);
            }
            peremychki.add(c);
        }
        screen.setStructurePeremychkaCells(peremychki);
        List<StructureBaseFrameCell> bases = new ArrayList<>();
        for (StructureBaseFrameCell c : screen.getStructureBaseFrameCells()) {
            if (c.getTowerIndex() == lo || c.getTowerIndex() == lo + 1) {
                continue;
            }
            if (c.getTowerIndex() > lo + 1) {
                c.setTowerIndex(c.getTowerIndex() - 2);
            }
            bases.add(c);
        }
        screen.setStructureBaseFrameCells(bases);
        List<com.vjstb.ledscheme.model.StructureCupRemoval> cups = new ArrayList<>();
        for (com.vjstb.ledscheme.model.StructureCupRemoval c : screen.getStructureRemovedCups()) {
            if (c.getTowerIndex() == lo || c.getTowerIndex() == lo + 1) {
                continue;
            }
            if (c.getTowerIndex() > lo + 1) {
                c.setTowerIndex(c.getTowerIndex() - 2);
            }
            cups.add(c);
        }
        screen.setStructureRemovedCups(cups);
        List<com.vjstb.ledscheme.model.StructureTowerWidth> widths = new ArrayList<>();
        for (com.vjstb.ledscheme.model.StructureTowerWidth w : screen.getStructureTowerWidths()) {
            if (w.getTowerIndex() == tower) {
                continue;
            }
            if (w.getTowerIndex() > tower) {
                w.setTowerIndex(w.getTowerIndex() - 1);
            }
            widths.add(w);
        }
        screen.setStructureTowerWidths(widths);
        screen.setStructureTowerCount(Math.max(0, screen.getStructureTowerCount() - 2));
        return true;
    }

    /** Перемычки до 2026-10-22 хранили «уровень» ({@code (L+1)·1,5} высоты рамы): 1,5 → середина второй
     *  рамы, 3 → стык второй и третьей и т.д. Теперь номер — НОМЕР ПЕРЕКЛАДИНЫ ({@code рама·3 + 0 низ / 1
     *  середина / 2 верх}): уровень L переводится в низ рамы {@code (L+1)·3/2} (целое) или её середину
     *  (полуцелое). Однократно, по флагу {@link Screen#isStructurePeremychkaByRung()}; пустой список —
     *  просто ставит флаг. */
    public static void migratePeremychkaToRungs(Screen screen) {
        if (screen.isStructurePeremychkaByRung()) {
            return;
        }
        for (StructurePeremychkaCell c : screen.getStructurePeremychkaCells()) {
            int twice = (c.getLevelIndex() + 1) * 3; // в половинках рамы: 1,5 рамы = 3 половинки
            int frame = twice / 2;
            c.setLevelIndex(frame * 3 + (twice % 2 == 0 ? 0 : 1));
        }
        screen.setStructurePeremychkaByRung(true);
    }

    /** Сбрасывает ВСЕ ячейки конструктива экрана (рамы, перемычки, основание) — следующая
     *  {@link #regenerateStructureCells} построит полную видимую сетку с нуля.
     *
     * <p><b>Зачем (баг-репорт 2026-10-01, «у раздельных башен не рисуются перемычки»)</b>:
     *  индексы ячеек в режиме «стена» и в режиме раздельных башен обозначают РАЗНЫЕ физические
     *  детали. У стены столб {@code t} стоит на {@code x = t·1000} и делит соседние промежутки,
     *  перемычка {@code t} — между общими столбами {@code t}/{@code t+1}; у раздельных башен
     *  столбы {@code 2k}/{@code 2k+1} — башня {@code k} на своём месте на дуге, а перемычка
     *  {@code 2k} — внутри этой башни. Merge-not-overwrite (Phase 2) при переключении «стена» →
     *  «раздельные башни» сохранял записи чётных промежутков стены КАК ЕСТЬ, вместе с
     *  {@code hidden}: всё, что пользователь убрал кликами в стене (в его проекте стена из 15
     *  столбов была отредактирована — следы видны в данных: скрытые верхние рамы заднего ряда
     *  ровно на 15 первых столбах), переезжало в новые башни 0…6, а «чистыми» получались только
     *  башни на месте промежутков, которых в стене не было (крайние 7–8) — картинка со
     *  скриншота пользователя: перемычки и основание только у крайней башни. Правки стены к раздельным
     *  башням не относятся, поэтому при смене режима сетка строится заново (вызывает
     *  {@code AppModel#updateScreenStructure}, в той же записи отмены — Ctrl+Z вернёт стену с её
     *  правками). Внутри одного режима (пересчёт стены; изменение радиуса/зазора/числа башен у
     *  раздельных) ручные правки по-прежнему сохраняются. */
    public static void clearStructureCells(Screen screen) {
        // убранные стаканы адресуются теми же индексами столбов — при смене режима они «чужие»
        screen.setStructureRemovedCups(new ArrayList<>());
        screen.setStructureTowerWidths(new ArrayList<>());
        screen.setStructureFrameCells(new ArrayList<>());
        screen.setStructurePeremychkaCells(new ArrayList<>());
        screen.setStructureBaseFrameCells(new ArrayList<>());
    }

    /** Убирает из списков ячеек конструктива записи с ОДИНАКОВЫМ ключом (рама — столб/ряд/
     *  сегмент, перемычка — промежуток/ряд/уровень, основание — промежуток/секция), оставляя по
     *  одной на ключ. Правило выбора: если среди дублей есть ВИДИМАЯ запись — остаётся она
     *  (первая видимая, со своим переопределением типа рамы): видимая запись рядом со скрытой
     *  означает, что деталь вернули/добавили руками, а рендер и спецификация и так считали её
     *  стоящей ({@code anyMatch(!hidden)}); иначе — первая по списку. Позиция в списке — позиция
     *  первого вхождения ключа.
     *
     * <p>Нормализация (запрос 2026-10-01): сами {@code AppModel#toggle*} и регенерация дублей не
     *  создают (ищут запись по полному ключу), но список приходит и из JSON (облако, импорт,
     *  ручная правка файла) — с дублем клик в 3D переключал бы только ПЕРВУЮ запись, а вторая
     *  продолжала бы рисоваться/прятаться независимо. Вызывается при загрузке проекта, в начале
     *  {@link #regenerateStructureCells} и перед каждым переключением ячейки в 3D.
     *
     * @return сколько записей удалено (0 — дублей не было, список не трогается). */
    public static int dedupeStructureCells(Screen screen) {
        migratePeremychkaToRungs(screen);
        int removed = 0;
        java.util.Map<String, StructureFrameCell> frames = new java.util.LinkedHashMap<>();
        for (StructureFrameCell c : screen.getStructureFrameCells()) {
            String key = c.getTowerIndex() + "/" + c.getRow() + "/" + c.getSegmentIndex();
            StructureFrameCell kept = frames.get(key);
            if (kept == null) {
                frames.put(key, c);
            } else {
                removed++;
                if (kept.isHidden() && !c.isHidden()) {
                    frames.put(key, c);
                }
            }
        }
        java.util.Map<String, StructurePeremychkaCell> peremychki = new java.util.LinkedHashMap<>();
        for (StructurePeremychkaCell c : screen.getStructurePeremychkaCells()) {
            String key = c.getTowerIndex() + "/" + c.getRow() + "/" + c.getLevelIndex();
            StructurePeremychkaCell kept = peremychki.get(key);
            if (kept == null) {
                peremychki.put(key, c);
            } else {
                removed++;
                if (kept.isHidden() && !c.isHidden()) {
                    peremychki.put(key, c);
                }
            }
        }
        java.util.Map<String, StructureBaseFrameCell> bases = new java.util.LinkedHashMap<>();
        for (StructureBaseFrameCell c : screen.getStructureBaseFrameCells()) {
            String key = c.getTowerIndex() + "/" + c.getSectionIndex();
            StructureBaseFrameCell kept = bases.get(key);
            if (kept == null) {
                bases.put(key, c);
            } else {
                removed++;
                if (kept.isHidden() && !c.isHidden()) {
                    bases.put(key, c);
                }
            }
        }
        if (removed > 0) {
            screen.setStructureFrameCells(new ArrayList<>(frames.values()));
            screen.setStructurePeremychkaCells(new ArrayList<>(peremychki.values()));
            screen.setStructureBaseFrameCells(new ArrayList<>(bases.values()));
        }
        return removed;
    }

    /** Фактический тип кабинета: переопределение по ячейке (если задано и разрешимо
     *  через workspace), иначе тип экрана по умолчанию. */
    public static CabinetType effectiveType(CabinetInstance c, CabinetType defaultType, Workspace workspace) {
        if (workspace != null && c.getCabinetTypeId() != null) {
            CabinetType override = workspace.cabinetTypeById(c.getCabinetTypeId());
            if (override != null) {
                return override;
            }
        }
        return defaultType;
    }

    /** Разбирает сквозной (в рамках экрана) номер порта сигнальной цепочки
     *  (см. {@link SignalChain#getPortNumber()}, нумеруется подряд по назначенным
     *  экрану контроллерам — тот же обход, что и SchemeRenderer.controllerForPort)
     *  на пару (индекс карты, локальный порт НА карте, оба 0-based) — так, как эту
     *  пару хранит бинарный формат NovaLCT .scr (см. {@link NovaLctScrWriter}).
     *  У контроллера без карт (плоский portCount) карта считается единственной
     *  нулевой. null — порт вне диапазона всех контроллеров экрана. */
    public static int[] cardAndLocalPort(Screen scr, Workspace workspace, int globalPort) {
        if (workspace == null) {
            return null;
        }
        int offset = 0;
        for (ControllerInstance ci : scr.getControllers()) {
            int count = ci.effectivePortCount();
            if (globalPort > offset && globalPort <= offset + count) {
                int local = globalPort - offset;
                if (ci.getCards().isEmpty()) {
                    return new int[]{0, local - 1};
                }
                int cardIdx = 0;
                for (SchemaCard c : ci.getCards()) {
                    int cardOutputs = c.totalOutputs();
                    if (local <= cardOutputs) {
                        return new int[]{cardIdx, local - 1};
                    }
                    local -= cardOutputs;
                    cardIdx++;
                }
                return new int[]{Math.max(0, cardIdx - 1), 0};
            }
            offset += count;
        }
        return null;
    }

    /** Прямоугольник ФАКТИЧЕСКИ занимаемого кабинетом места на сетке экрана, В ММ,
     *  в локальных координатах экрана (0,0 = номинальный левый верхний угол сетки) —
     *  [x, y, ширина, высота] — учитывает и свободное смещение (offsetXMm/YMm,
     *  Task #7/v1.6), и переопределение физического размера по ячейке (effectiveType,
     *  см. эффективный размер в SchemeRenderer/CanvasPanel/SceneCanvasPanel). Нужен
     *  для проверки наложения кабинетов друг на друга (см. AppModel.updateCabinetOffset/
     *  setCabinetTypeOverride) — оба источника наложения (сдвинули ИЛИ поменяли тип
     *  на другой физический размер) сводятся к одной и той же геометрии в мм, без
     *  привязки к какому-либо конкретному масштабу отрисовки. */
    public static double[] cabinetRectMm(CabinetInstance cab, CabinetType defaultType, Workspace workspace) {
        CabinetType eff = effectiveType(cab, defaultType, workspace);
        double w = eff != null ? eff.getWidthMm() : defaultType.getWidthMm();
        double h = eff != null ? eff.getHeightMm() : defaultType.getHeightMm();
        double x = cab.getColIndex() * defaultType.getWidthMm() + cab.getOffsetXMm();
        double y = cab.getRowIndex() * defaultType.getHeightMm() + cab.getOffsetYMm();
        return new double[]{x, y, w, h};
    }

    /** Пересекаются ли два прямоугольника [x,y,w,h] — строго (общая граница без
     *  общей площади наложением не считается), обычный AABB-тест. */
    public static boolean rectsOverlap(double[] a, double[] b) {
        return a[0] < b[0] + b[2] && b[0] < a[0] + a[2] && a[1] < b[1] + b[3] && b[1] < a[1] + a[3];
    }

    /** Допуск геометрии наложения (мм): касание встык/привязка с округлением наложением
     *  не считается. */
    private static final double OVERLAP_EPS_MM = 0.5;
    /** Минимальная площадь пересечения ФОРМ (мм²), чтобы считать наложение реальным —
     *  отсекает «занозы» вдоль общей гипотенузы двух комплементарных треугольников. */
    private static final double OVERLAP_MIN_AREA_MM2 = 100;

    /** Id кабинетов экрана, ПОД которыми (в порядке отрисовки) или на месте которых
     *  наползает другой видимый кабинет — их холст подсвечивает красным (см. {@code
     *  SchemeRenderer#paintOverlapWarnings}). Раньше такие кабинеты автоматически
     *  скрывались (баг-репорт: «чаще всего это происходит случайно и сильно бесит»).
     *  <p>Наложение считается по РЕАЛЬНЫМ формам (треугольник/эллипс/прямоугольник по
     *  фактическому размеру и углу ячейки, не по габаритному прямоугольнику): два
     *  комплементарных треугольника, сложенные в прямоугольник, — штатная раскладка, а
     *  не наложение (баг-репорт). Касание встык и слив в пределах {@value
     *  #OVERLAP_EPS_MM} мм тоже не считаются.
     *  <p>Кто «пострадавший» в паре: тот, что целиком лежит в границах своей
     *  номинальной ячейки ({@link #isWithinOwnCell}) — то есть стоит на своём месте, а
     *  наползает на него вытащенный/увеличенный сосед. Если ОБА выползли за свои ячейки
     *  (типично для плотных ручных раскладок с переопределёнными типами) — пострадавшим
     *  считается тот, что лежит ниже (раньше в списке ячеек экрана = раньше рисуется).
     *  Скрытые кабинеты не участвуют. Перебираются только пары, где хотя бы один
     *  «выползший» — их обычно единицы на сотни ячеек. */
    public static Set<String> overlappedCabinetIds(Screen scr, CabinetType defaultType, Workspace workspace) {
        Set<String> result = new LinkedHashSet<>();
        if (scr == null || defaultType == null) {
            return result;
        }
        List<CabinetInstance> cabs = new ArrayList<>();
        for (CabinetInstance c : scr.getCabinets()) {
            if (!c.isHidden()) {
                cabs.add(c);
            }
        }
        int n = cabs.size();
        double[][] rects = new double[n][];
        boolean[] displaced = new boolean[n];
        for (int i = 0; i < n; i++) {
            rects[i] = cabinetRectMm(cabs.get(i), defaultType, workspace);
            displaced[i] = !isWithinOwnCell(cabs.get(i), rects[i], defaultType);
        }
        for (int i = 0; i < n; i++) {
            if (!displaced[i]) {
                continue;
            }
            for (int j = 0; j < n; j++) {
                if (j == i || (displaced[j] && j < i)) {
                    continue; // пара двух выползших разбирается один раз, с меньшим индексом
                }
                if (!boundsOverlapMm(rects[i], rects[j])
                        || !shapesOverlapMm(cabs.get(i), rects[i], cabs.get(j), rects[j], defaultType, workspace)) {
                    continue;
                }
                // j не выползший — пострадавший он; оба выползли — i (лежит ниже, j > i)
                result.add(cabs.get(displaced[j] ? i : j).getId());
            }
        }
        return result;
    }

    /** Габаритный прямоугольник кабинета целиком внутри его номинальной ячейки сетки
     *  (с допуском {@value #OVERLAP_EPS_MM} мм). */
    private static boolean isWithinOwnCell(CabinetInstance cab, double[] rect, CabinetType defaultType) {
        double cx = cab.getColIndex() * defaultType.getWidthMm();
        double cy = cab.getRowIndex() * defaultType.getHeightMm();
        return rect[0] >= cx - OVERLAP_EPS_MM && rect[1] >= cy - OVERLAP_EPS_MM
                && rect[0] + rect[2] <= cx + defaultType.getWidthMm() + OVERLAP_EPS_MM
                && rect[1] + rect[3] <= cy + defaultType.getHeightMm() + OVERLAP_EPS_MM;
    }

    /** Быстрая отбраковка по габаритам: пересечение шире допуска по обеим осям. */
    private static boolean boundsOverlapMm(double[] a, double[] b) {
        double ox = Math.min(a[0] + a[2], b[0] + b[2]) - Math.max(a[0], b[0]);
        double oy = Math.min(a[1] + a[3], b[1] + b[3]) - Math.max(a[1], b[1]);
        return ox > OVERLAP_EPS_MM && oy > OVERLAP_EPS_MM;
    }

    private static boolean shapesOverlapMm(CabinetInstance a, double[] ra, CabinetInstance b, double[] rb,
                                           CabinetType defaultType, Workspace workspace) {
        java.awt.Shape sa = shapeMm(a, ra, defaultType, workspace);
        java.awt.Shape sb = shapeMm(b, rb, defaultType, workspace);
        if (sa instanceof java.awt.geom.Rectangle2D && sb instanceof java.awt.geom.Rectangle2D) {
            return true; // оба прямоугольные — габариты уже пересеклись шире допуска
        }
        java.awt.geom.Area inter = new java.awt.geom.Area(sa);
        inter.intersect(new java.awt.geom.Area(sb));
        return !inter.isEmpty() && areaMm2(inter) > OVERLAP_MIN_AREA_MM2;
    }

    /** Реальная форма ячейки в мм (координаты экрана) — те же правила выбора формы/угла
     *  и те же вершины треугольника (прямой угол в углу ячейки по четвертям), что у
     *  {@code SchemeRenderer#trianglePolygon}; CORNER рисуется прямоугольником. */
    private static java.awt.Shape shapeMm(CabinetInstance cab, double[] r, CabinetType defaultType,
                                          Workspace workspace) {
        CabinetType eff = effectiveType(cab, defaultType, workspace);
        com.vjstb.ledscheme.model.CabinetShape shape = cab.getShapeOverride() != null ? cab.getShapeOverride()
                : (eff != null ? eff.getShape() : null);
        double rotation = cab.getRotationOverride() != null ? cab.getRotationOverride()
                : (eff != null ? eff.getRotationDeg() : 0);
        double x = r[0], y = r[1], w = r[2], h = r[3];
        if (shape == com.vjstb.ledscheme.model.CabinetShape.TRIANGLE) {
            double[][] pts = switch ((int) Math.floorMod(Math.round(rotation / 90.0), 4L)) {
                case 1 -> new double[][]{{x, y + h}, {x + w, y}, {x, y}};
                case 2 -> new double[][]{{x, y}, {x + w, y}, {x + w, y + h}};
                case 3 -> new double[][]{{x + w, y}, {x, y + h}, {x + w, y + h}};
                default -> new double[][]{{x, y}, {x + w, y + h}, {x, y + h}};
            };
            java.awt.geom.Path2D.Double path = new java.awt.geom.Path2D.Double();
            path.moveTo(pts[0][0], pts[0][1]);
            path.lineTo(pts[1][0], pts[1][1]);
            path.lineTo(pts[2][0], pts[2][1]);
            path.closePath();
            return path;
        }
        if (shape == com.vjstb.ledscheme.model.CabinetShape.ROUND) {
            return new java.awt.geom.Ellipse2D.Double(x, y, w, h);
        }
        return new java.awt.geom.Rectangle2D.Double(x, y, w, h);
    }

    /** Площадь области (формула Гаусса по выпрямленному контуру пересечения). */
    private static double areaMm2(java.awt.geom.Area area) {
        double sum = 0;
        double[] c = new double[6];
        double sx = 0, sy = 0, px = 0, py = 0;
        java.awt.geom.PathIterator it = new java.awt.geom.FlatteningPathIterator(
                area.getPathIterator(null), 0.1);
        while (!it.isDone()) {
            int seg = it.currentSegment(c);
            if (seg == java.awt.geom.PathIterator.SEG_MOVETO) {
                sx = px = c[0];
                sy = py = c[1];
            } else if (seg == java.awt.geom.PathIterator.SEG_LINETO) {
                sum += px * c[1] - c[0] * py;
                px = c[0];
                py = c[1];
            } else if (seg == java.awt.geom.PathIterator.SEG_CLOSE) {
                sum += px * sy - sx * py;
                px = sx;
                py = sy;
            }
            it.next();
        }
        return Math.abs(sum) / 2;
    }

    /**
     * Сдвигает группу кабинетов по сетке на {@code (dRow, dCol)} ячеек (выделенная область целиком, запрос 2026-11-14).
     * Целевая ячейка, не входящая в группу, должна быть СКРЫТА (или за границей сетки — тогда сетка растёт, новые ячейки
     * скрытые); скрытая ячейка занимает освободившееся место. Сдвиг влево/вверх за границу сдвигает индексы всех
     * кабинетов, а позицию экрана компенсирует, как {@link #addCabinetAt}.
     *
     * @return {@code false}, если путь занят видимым кабинетом — тогда ничего не меняется
     */
    public static boolean moveCabinets(Screen screen, CabinetType type, java.util.Set<String> ids, int dRow, int dCol) {
        List<CabinetInstance> group = new ArrayList<>();
        for (CabinetInstance c : screen.getCabinets()) {
            if (ids.contains(c.getId()) && !c.isHidden()) { // пустые (удалённые) ячейки не двигаются
                group.add(c);
            }
        }
        if (group.isEmpty() || (dRow == 0 && dCol == 0)) {
            return false;
        }
        for (CabinetInstance c : group) {
            CabinetInstance occupant = findAt(screen.getCabinets(), c.getRowIndex() + dRow, c.getColIndex() + dCol);
            if (occupant != null && !group.contains(occupant) && !occupant.isHidden()) {
                return false;
            }
        }
        int minRow = Integer.MAX_VALUE;
        int minCol = Integer.MAX_VALUE;
        int maxRow = Integer.MIN_VALUE;
        int maxCol = Integer.MIN_VALUE;
        for (CabinetInstance c : group) {
            minRow = Math.min(minRow, c.getRowIndex() + dRow);
            minCol = Math.min(minCol, c.getColIndex() + dCol);
            maxRow = Math.max(maxRow, c.getRowIndex() + dRow);
            maxCol = Math.max(maxCol, c.getColIndex() + dCol);
        }
        java.util.Set<CabinetInstance> preEmpty = emptyEdgeCabinets(screen);
        int shiftRows = Math.max(0, -minRow);
        int shiftCols = Math.max(0, -minCol);
        growGrid(screen, type, shiftRows, shiftCols, Math.max(screen.getRows(), maxRow + shiftRows + 1),
                Math.max(screen.getCols(), maxCol + shiftCols + 1));
        List<int[]> vacated = new ArrayList<>();
        for (CabinetInstance c : group) {
            vacated.add(new int[]{c.getRowIndex(), c.getColIndex()});
        }
        List<CabinetInstance> swapped = new ArrayList<>();
        for (CabinetInstance c : group) {
            CabinetInstance occupant = findAt(screen.getCabinets(), c.getRowIndex() + dRow, c.getColIndex() + dCol);
            if (occupant != null && !group.contains(occupant)) {
                swapped.add(occupant);
            }
        }
        for (CabinetInstance c : group) {
            c.setRowIndex(c.getRowIndex() + dRow);
            c.setColIndex(c.getColIndex() + dCol);
        }
        // освободившиеся места (не занятые новыми позициями группы) достаются вытесненным скрытым ячейкам
        java.util.Iterator<CabinetInstance> it = swapped.iterator();
        for (int[] v : vacated) {
            boolean taken = false;
            for (CabinetInstance c : group) {
                taken |= c.getRowIndex() == v[0] && c.getColIndex() == v[1];
            }
            if (!taken && it.hasNext()) {
                CabinetInstance occ = it.next();
                occ.setRowIndex(v[0]);
                occ.setColIndex(v[1]);
            }
        }
        trimGrownEdges(screen, type, preEmpty);
        return true;
    }

    /** Кабинеты крайних рядов/колонок, которые ДО операции уже были целиком пустыми (пользователь оставил их сам). */
    private static java.util.Set<CabinetInstance> emptyEdgeCabinets(Screen screen) {
        java.util.Set<CabinetInstance> set = new java.util.HashSet<>();
        int[][] edges = {{1, 0}, {1, screen.getRows() - 1}, {0, 0}, {0, screen.getCols() - 1}};
        for (int[] e : edges) {
            boolean horizontal = e[0] == 1;
            if (lineHidden(screen, horizontal, e[1])) {
                for (CabinetInstance c : screen.getCabinets()) {
                    if ((horizontal ? c.getRowIndex() : c.getColIndex()) == e[1]) {
                        set.add(c);
                    }
                }
            }
        }
        return set;
    }

    /** Есть ли в линии кабинет, которого не было среди заранее пустых (нарощенный операцией или бывший видимым). */
    private static boolean lineIsOurs(Screen screen, boolean horizontal, int index, java.util.Set<CabinetInstance> pre) {
        for (CabinetInstance c : screen.getCabinets()) {
            if ((horizontal ? c.getRowIndex() : c.getColIndex()) == index && !pre.contains(c)) {
                return true;
            }
        }
        return false;
    }

    /** После сдвига убирает пустые края, которые появились из-за самой операции (нарощенные или опустевшие после
     *  сдвига), но не те пустые ряды/колонки, что пользователь оставил сам, — иначе экран разрастается пустой сеткой и
     *  начинает «перекрываться» с соседями. */
    private static void trimGrownEdges(Screen screen, CabinetType type, java.util.Set<CabinetInstance> pre) {
        boolean again = true;
        while (again) {
            again = false;
            int last = screen.getRows() - 1;
            int lastC = screen.getCols() - 1;
            if (screen.getRows() > 1 && lineHidden(screen, true, last) && lineIsOurs(screen, true, last, pre)) {
                deleteLine(screen, type, true, last);
                again = true;
            } else if (screen.getRows() > 1 && lineHidden(screen, true, 0) && lineIsOurs(screen, true, 0, pre)) {
                deleteLine(screen, type, true, 0);
                again = true;
            } else if (screen.getCols() > 1 && lineHidden(screen, false, lastC)
                    && lineIsOurs(screen, false, lastC, pre)) {
                deleteLine(screen, type, false, lastC);
                again = true;
            } else if (screen.getCols() > 1 && lineHidden(screen, false, 0) && lineIsOurs(screen, false, 0, pre)) {
                deleteLine(screen, type, false, 0);
                again = true;
            }
        }
    }

    private static boolean lineHidden(Screen screen, boolean horizontal, int index) {
        for (CabinetInstance c : screen.getCabinets()) {
            if ((horizontal ? c.getRowIndex() : c.getColIndex()) == index && !c.isHidden()) {
                return false;
            }
        }
        return true;
    }

    /**
     * Добавляет кабинеты в произвольные ячейки {@code (ряд, колонка)} относительно сетки экрана — в любой точке, не только
     * рядом с существующими (запрос 2026-11-14: «для выбранного экрана в любой точке можно добавить кабинет, а дальше
     * размещать куда нужно»). Сетка нарастает до нужных ячеек (слева/сверху — со сдвигом индексов и компенсацией позиции
     * экрана), промежуточные ячейки остаются скрытыми.
     *
     * @return id добавленных (или возвращённых) кабинетов
     * @throws CabinetAddException сетка получилась бы неоправданно большой
     */
    public static List<String> addCabinetsAt(Screen screen, CabinetType type, List<int[]> cells) {
        List<String> ids = new ArrayList<>();
        if (cells.isEmpty()) {
            return ids;
        }
        int minR = 0;
        int minC = 0;
        int maxR = screen.getRows() - 1;
        int maxC = screen.getCols() - 1;
        for (int[] cell : cells) {
            minR = Math.min(minR, cell[0]);
            minC = Math.min(minC, cell[1]);
            maxR = Math.max(maxR, cell[0]);
            maxC = Math.max(maxC, cell[1]);
        }
        long total = (long) (maxR - minR + 1) * (maxC - minC + 1);
        if (total > 20000) {
            throw new CabinetAddException(UiText.get("stageModel", "cabinet.tooFar"));
        }
        int shiftRows = -minR;
        int shiftCols = -minC;
        growGrid(screen, type, shiftRows, shiftCols, maxR + shiftRows + 1, maxC + shiftCols + 1);
        for (int[] cell : cells) {
            CabinetInstance cab = findAt(screen.getCabinets(), cell[0] + shiftRows, cell[1] + shiftCols);
            if (cab != null) {
                cab.setHidden(false);
                ids.add(cab.getId());
            }
        }
        return ids;
    }

    /** Наращивает сетку: {@code shiftRows/shiftCols} — на сколько сдвинуть существующие индексы (рост сверху/слева,
     *  позиция экрана компенсируется), {@code newRows/newCols} — итоговый размер; новые ячейки — скрытые. */
    private static void growGrid(Screen screen, CabinetType type, int shiftRows, int shiftCols, int newRows, int newCols) {
        if (shiftRows > 0 || shiftCols > 0) {
            for (CabinetInstance c : screen.getCabinets()) {
                c.setRowIndex(c.getRowIndex() + shiftRows);
                c.setColIndex(c.getColIndex() + shiftCols);
            }
            if (type != null) {
                screen.setPosXMm(screen.getPosXMm() - shiftCols * type.getWidthMm());
                screen.setPosYMm(screen.getPosYMm() - shiftRows * type.getHeightMm());
            }
            shiftStructureData(screen, type, shiftRows, shiftCols);
        }
        int rows = Math.max(newRows, screen.getRows() + shiftRows);
        int cols = Math.max(newCols, screen.getCols() + shiftCols);
        List<CabinetInstance> all = new ArrayList<>(screen.getCabinets());
        for (int r = 0; r < rows; r++) {
            for (int c = 0; c < cols; c++) {
                if (findAt(all, r, c) == null) {
                    CabinetInstance cab = new CabinetInstance(r, c);
                    cab.setHidden(true);
                    all.add(cab);
                }
            }
        }
        screen.setCabinets(all);
        screen.setRows(rows);
        screen.setCols(cols);
    }

    /** Удаляет ряд/колонку целиком (кабинеты вместе с ячейками, сетка уменьшается). Физическое положение оставшихся
     *  не меняется: при удалении первого ряда/колонки позиция экрана компенсируется. Последний ряд/колонку удалить нельзя.
     *  @return id удалённых кабинетов (для чистки цепочек), пусто — ничего не сделано */
    private static List<String> deleteLine(Screen screen, CabinetType type, boolean horizontal, int index) {
        int size = horizontal ? screen.getRows() : screen.getCols();
        List<String> removed = new ArrayList<>();
        if (size <= 1 || index < 0 || index >= size) {
            return removed;
        }
        List<CabinetInstance> keep = new ArrayList<>();
        for (CabinetInstance c : screen.getCabinets()) {
            int v = horizontal ? c.getRowIndex() : c.getColIndex();
            if (v == index) {
                removed.add(c.getId());
                continue;
            }
            if (v > index) {
                if (horizontal) {
                    c.setRowIndex(c.getRowIndex() - 1);
                } else {
                    c.setColIndex(c.getColIndex() - 1);
                }
            }
            keep.add(c);
        }
        screen.setCabinets(keep);
        if (horizontal) {
            screen.setRows(size - 1);
        } else {
            screen.setCols(size - 1);
        }
        if (index == 0 && type != null) {
            screen.setPosXMm(screen.getPosXMm() + (horizontal ? 0 : type.getWidthMm()));
            screen.setPosYMm(screen.getPosYMm() + (horizontal ? type.getHeightMm() : 0));
        }
        List<com.vjstb.ledscheme.model.FloorFrameCell> floor = new ArrayList<>();
        for (com.vjstb.ledscheme.model.FloorFrameCell f : screen.getFloorFrameCells()) {
            int v = horizontal ? f.getRow() : f.getCol();
            if (v == index) {
                continue;
            }
            if (v > index) {
                if (horizontal) {
                    f.setRow(f.getRow() - 1);
                } else {
                    f.setCol(f.getCol() - 1);
                }
            }
            floor.add(f);
        }
        screen.setFloorFrameCells(floor);
        return removed;
    }

    private static CabinetInstance findAt(List<CabinetInstance> list, int row, int col) {
        for (CabinetInstance c : list) {
            if (c.getRowIndex() == row && c.getColIndex() == col) {
                return c;
            }
        }
        return null;
    }

    /** Характеристики экрана без учёта переопределения типа кабинета по ячейкам. */
    public static ScreenStats stats(Screen screen, CabinetType defaultType) {
        return stats(screen, defaultType, null);
    }

    /** Суммарные характеристики НЕСКОЛЬКИХ экранов (вся сцена) — для режима «показать
     *  все экраны сцены» на этапах Питание/Сигнал, где статистика одного активного
     *  экрана не даёт полной картины по нагрузке всей сцены (см. Task #71).
     *  Разрешение/физический размер не агрегируются (экраны — не единый прямоугольник,
     *  просто список независимых сеток) — в возвращаемой записи это 0, UI показывает
     *  вместо них количество экранов отдельно. */
    public static ScreenStats aggregateStats(List<Screen> screens,
                                              java.util.function.Function<Screen, CabinetType> typeResolver,
                                              Workspace workspace) {
        int active = 0;
        int[] phaseCounts = new int[4];
        double[] phasePower = new double[4];
        double totalPower = 0;
        double totalWeight = 0;
        for (Screen s : screens) {
            ScreenStats st = stats(s, typeResolver.apply(s), workspace);
            active += st.activeCabinetCount();
            totalPower += st.totalPowerW();
            totalWeight += st.totalWeightKg();
            for (int i = 1; i <= 3; i++) {
                phaseCounts[i] += st.phaseCabinetCounts()[i];
                phasePower[i] += st.phasePowerW()[i];
            }
        }
        return new ScreenStats(0, 0, 0, 0, active, totalPower, totalWeight, phaseCounts, phasePower);
    }

    /**
     * Характеристики экрана. Разрешение/габариты считаются по типу экрана
     * (геометрия сетки — единая), а вес/мощность/нагрузка по фазам — по
     * ФАКТИЧЕСКОМУ типу каждого кабинета (с учётом переопределения по ячейкам,
     * если передан workspace для его разрешения).
     */
    public static ScreenStats stats(Screen screen, CabinetType defaultType, Workspace workspace) {
        double w = defaultType != null ? defaultType.getWidthMm() : 0;
        double h = defaultType != null ? defaultType.getHeightMm() : 0;
        int rw = defaultType != null ? defaultType.getResolutionWidth() : 0;
        int rh = defaultType != null ? defaultType.getResolutionHeight() : 0;

        int active = 0;
        int[] phaseCounts = new int[4];
        double[] phasePower = new double[4];
        double totalPower = 0;
        double totalWeight = 0;
        for (CabinetInstance c : screen.getCabinets()) {
            if (c.isHidden()) {
                continue;
            }
            active++;
            CabinetType effective = effectiveType(c, defaultType, workspace);
            double p = effective != null ? effective.getPowerConsumptionW() : 0;
            double wt = effective != null ? effective.getWeightKg() : 0;
            totalPower += p;
            totalWeight += wt;
            if (c.getPhase() >= 1 && c.getPhase() <= 3) {
                phaseCounts[c.getPhase()]++;
                phasePower[c.getPhase()] += p;
            }
        }
        // Модульный экран: приёмные карты и блоки питания тоже весят и (карты) потребляют — трек E плана
        // receiver-cards. Без карт и блоков добавка нулевая, прежние экраны считаются как раньше. На нагрузку по
        // фазам карты не раскладываются: фаза считается по блокам (D22), а не по сумме потребителей.
        if (workspace != null) {
            totalPower += ModularLoad.powerW(screen, workspace);
            totalWeight += ModularLoad.weightKg(screen, workspace);
        }

        return new ScreenStats(
                screen.getCols() * w,
                screen.getRows() * h,
                screen.getCols() * rw,
                screen.getRows() * rh,
                active,
                totalPower,
                totalWeight,
                phaseCounts,
                phasePower
        );
    }

    /** Базовая сводка по сцене (прериг): суммарный вес/мощность и разбивка кабинетов
     *  по фактическому типу (для отображения «128 (Base: 96, Heavy: 32)» в прериге). */
    public static SceneStats sceneStats(Scene scene, Workspace workspace) {
        int cabinets = 0;
        double power = 0;
        double weight = 0;
        java.util.Map<CabinetType, Integer> byType = new java.util.LinkedHashMap<>();
        for (Screen s : scene.getScreens()) {
            CabinetType defaultType = workspace.cabinetTypeById(s.getCabinetTypeId());
            ScreenStats st = stats(s, defaultType, workspace);
            cabinets += st.activeCabinetCount();
            power += st.totalPowerW();
            weight += st.totalWeightKg();
            for (CabinetInstance c : s.getCabinets()) {
                if (c.isHidden()) {
                    continue;
                }
                CabinetType effective = effectiveType(c, defaultType, workspace);
                if (effective != null) {
                    byType.merge(effective, 1, Integer::sum);
                }
            }
        }
        return new SceneStats(scene.getScreens().size(), cabinets, power, weight, byType);
    }

    /** Сумма {@link #sceneStats}{@code .totalCabinetCount()} по набору сцен —
     *  переиспользуется для ЛЮБОЙ области расчёта, которая не «одна сцена»
     *  (весь проект — все сцены разом, либо выбранное вручную подмножество,
     *  см. VehicleCalculatorDialog). Не record-обёртка вроде SceneStats —
     *  здесь из "проектного" расчёта нужно только число кабинетов, без
     *  веса/мощности/разбивки по типу. */
    public static int cabinetCountAcross(List<Scene> scenes, Workspace workspace) {
        int total = 0;
        for (Scene s : scenes) {
            total += sceneStats(s, workspace).totalCabinetCount();
        }
        return total;
    }

    /** Авторасчёт КОЛИЧЕСТВА точек подвеса — минимум из референсных таблиц риг-тех
     *  расчёта заказчика: «Hanging bar» = ширина экрана в модулях / 2 (стандартный
     *  сегмент несущей балки перекрывает 2 модуля по ширине), не меньше 2 (подвес
     *  не бывает на одной точке) — УВЕЛИЧЕННЫЙ, если реальная нагрузка на точку
     *  превышает грузоподъёмность выбранной лебёдки (см. javadoc
     *  {@link RiggingCalc#suggestPointCount}, которому этот метод делегирует —
     *  оставлен здесь для обратной совместимости вызывающего кода). Пользователь
     *  может скорректировать количество вручную под конкретную ферму/траверс. */
    public static int suggestRiggingPoints(Screen screen, com.vjstb.ledscheme.model.CabinetType defaultType,
                                            com.vjstb.ledscheme.model.Workspace workspace) {
        return RiggingCalc.suggestPointCount(screen, defaultType, workspace);
    }

    // ---- undo: снимок и восстановление состояния экрана ----

    public static Screen snapshot(Screen screen) {
        return screen.copy();
    }

    /** Восстанавливает изменяемое состояние экрана из снимка, сохраняя сам объект. */
    public static void restore(Screen live, Screen snapshot) {
        live.setName(snapshot.getName());
        live.setCabinetTypeId(snapshot.getCabinetTypeId());
        live.setRows(snapshot.getRows());
        live.setCols(snapshot.getCols());
        live.setPosXMm(snapshot.getPosXMm());
        live.setPosYMm(snapshot.getPosYMm());
        live.setSignalPortCount(snapshot.getSignalPortCount());
        live.setRefreshRateHz(snapshot.getRefreshRateHz());
        live.setColorBitDepth(snapshot.getColorBitDepth());
        live.setMountType(snapshot.getMountType());
        live.setRiggingPointsCount(snapshot.getRiggingPointsCount());
        live.setRiggingNotes(snapshot.getRiggingNotes());
        live.setRiggingSafetyFactorMin(snapshot.getRiggingSafetyFactorMin());
        live.setRiggingHoistCapacityKg(snapshot.getRiggingHoistCapacityKg());
        // API-проверка подвеса (2026-11-17): copy() сохранял эти поля, но Ctrl+Z их не возвращал.
        // Лебёдка/ферма и нагрузка должны откатываться вместе, иначе отмена показывала старые точки с новой WLL.
        live.setRiggingHoistTypeId(snapshot.getRiggingHoistTypeId());
        live.setRiggingTrussProfileId(snapshot.getRiggingTrussProfileId());
        live.setRiggingTrussLengthMm(snapshot.getRiggingTrussLengthMm());
        live.setRiggingTrussSymmetricOffset(snapshot.isRiggingTrussSymmetricOffset());
        live.setRiggingTrussManualLeftOffsetMm(snapshot.getRiggingTrussManualLeftOffsetMm());
        live.setRiggingTrussNotes(snapshot.getRiggingTrussNotes());
        live.setNotes(snapshot.getNotes());
        // Напольный каркас (2026-10-01, AppModel#updateScreenFloor): число зубов и выбор
        // рамы/стакана — без этого Ctrl+Z после «Рассчитать пол» молча ничего не возвращал
        // (снимок copy() их хранил, но сюда они не переносились). Рама/стакан — общие поля с
        // наземным конструктивом (см. javadoc Screen#floorTeethPerCabinet).
        live.setFloorTeethPerCabinet(snapshot.getFloorTeethPerCabinet());
        live.setStructureFrameTypeId(snapshot.getStructureFrameTypeId());
        live.setStructureCupTypeId(snapshot.getStructureCupTypeId());
        // Изогнутые экраны (запрос 2026-10-01): форма/радиус/зазор/число башен меняют саму
        // раскладку столбов (стена ↔ раздельные башни), поэтому вместе с ними откатываются и
        // номинальные границы сетки, и сами ячейки конструктива — иначе после Ctrl+Z экран
        // снова «прямой», а ячейки остались бы от раздельных башен (перемычки только внутри
        // пар столбов) и картинка в 3D не совпала бы ни с одним из состояний. Копии ячеек
        // берутся из снимка через copy() — со своими hidden/frameTypeId.
        live.setStructureCurveType(snapshot.getStructureCurveType());
        live.setStructureCurveRadiusMm(snapshot.getStructureCurveRadiusMm());
        live.setStructureCurveByAngle(snapshot.isStructureCurveByAngle());
        live.setScreenPath(snapshot.getScreenPath());
        live.setPrerigPlaced(snapshot.isPrerigPlaced());
        live.setStructureTowerGapMm(snapshot.getStructureTowerGapMm());
        live.setStructureSeparateTowerCount(snapshot.getStructureSeparateTowerCount());
        // Ручная расстановка башен и поза экрана в группе (2026-10-22) откатываются вместе с
        // ячейками: позиции башен без соответствующих ячеек (и наоборот) бессмысленны.
        live.setStructureManualLayout(snapshot.isStructureManualLayout());
        live.setStructureWithoutCups(snapshot.isStructureWithoutCups());
        live.setStructureAttachRefId(snapshot.getStructureAttachRefId());
        live.setStructureAttachRight(snapshot.isStructureAttachRight());
        live.setStructureAttachAngleDeg(snapshot.getStructureAttachAngleDeg());
        live.setStructureAttachToward(snapshot.isStructureAttachToward());
        live.setStructureCountTies(snapshot.isStructureCountTies());
        live.setStructureTiesPerContact(snapshot.getStructureTiesPerContact());
        live.setStructurePeremychkaIntervalMm(snapshot.getStructurePeremychkaIntervalMm());
        live.setStructurePeremychkaByRung(snapshot.isStructurePeremychkaByRung());
        live.setStructureTowerWidths(snapshot.copy().getStructureTowerWidths());
        live.setStructureRemovedCups(snapshot.copy().getStructureRemovedCups());
        live.setStructureTowerPlacements(snapshot.copy().getStructureTowerPlacements());
        live.setStructurePoseXMm(snapshot.getStructurePoseXMm());
        live.setStructurePoseZMm(snapshot.getStructurePoseZMm());
        live.setStructurePoseYawDeg(snapshot.getStructurePoseYawDeg());
        live.setStructureTowerHeightMm(snapshot.getStructureTowerHeightMm());
        live.setStructureTowerCount(snapshot.getStructureTowerCount());
        live.setStructureVerticalFramesPerTower(snapshot.getStructureVerticalFramesPerTower());
        live.setStructureBackRowSegments(snapshot.getStructureBackRowSegments());
        live.setStructurePeremychkaLevels(snapshot.getStructurePeremychkaLevels());
        live.setStructureExtendedBaseSections(snapshot.getStructureExtendedBaseSections());
        live.setStructureBaseExtensionMm(snapshot.getStructureBaseExtensionMm());
        // Состав деталей без исходных параметров расчёта давал смешанное состояние после отмены.
        live.setStructureBallastRatio(snapshot.getStructureBallastRatio());
        live.setStructureBallastTypeId(snapshot.getStructureBallastTypeId());
        live.setStructureScreenElevationMm(snapshot.getStructureScreenElevationMm());
        live.setStructureNotes(snapshot.getStructureNotes());
        Screen cellsCopy = snapshot.copy();
        live.setStructureFrameCells(cellsCopy.getStructureFrameCells());
        live.setStructurePeremychkaCells(cellsCopy.getStructurePeremychkaCells());
        live.setStructureBaseFrameCells(cellsCopy.getStructureBaseFrameCells());

        // Рамы напольного каркаса (3D-редактор пола, запрос 2026-10-01): без этого Ctrl+Z после
        // клика по раме в 3D ничего не возвращал бы — снимок их хранит (copy()), а восстановление
        // многих других полей здесь исторически пропущено. Глубокая копия: снимок может быть
        // восстановлен повторно (undo(count) берёт самый старый), его записи не должны стать
        // живыми.
        List<com.vjstb.ledscheme.model.FloorFrameCell> floorCells = new ArrayList<>();
        for (com.vjstb.ledscheme.model.FloorFrameCell c : snapshot.getFloorFrameCells()) {
            floorCells.add(c.copy());
        }
        live.setFloorFrameCells(floorCells);

        List<CabinetInstance> cabs = new ArrayList<>();
        for (CabinetInstance c : snapshot.getCabinets()) {
            cabs.add(c.copy());
        }
        live.setCabinets(cabs);

        // Приёмные карты, блоки питания, автообласти и шаблон нумерации модульного экрана
        // (docs/receiver-cards/PLAN.md): отмена одной операции возвращает ВСЁ вместе — карты без модулей
        // или блоки с чужими id были бы битым состоянием. Копии: снимок может быть восстановлен повторно.
        Screen modular = snapshot.copy();
        live.setReceiverCards(modular.getReceiverCards());
        live.setModuleNumbering(modular.getModuleNumbering());
        live.setPowerSupplies(modular.getPowerSupplies());
        live.setPowerAutoAreas(modular.getPowerAutoAreas());

        List<com.vjstb.ledscheme.model.ControllerInstance> ctrls = new ArrayList<>();
        for (com.vjstb.ledscheme.model.ControllerInstance c : snapshot.getControllers()) {
            ctrls.add(c.copy());
        }
        live.setControllers(ctrls);
        // Цепочки питания/сигнала больше не восстанавливаются здесь — они хранятся
        // на уровне сцены, а не экрана (см. Task #78); AppModel.undo() снимает и
        // восстанавливает их отдельно, вместе со снимком экрана.
    }
}
