package com.vjstb.ledscheme.ui;

import com.vjstb.ledscheme.i18n.UiText;

import com.vjstb.ledscheme.model.CabinetInstance;
import com.vjstb.ledscheme.model.CabinetType;
import com.vjstb.ledscheme.model.CardPort;
import com.vjstb.ledscheme.model.EdgeRouteMode;
import com.vjstb.ledscheme.model.EdgeWaypoint;
import com.vjstb.ledscheme.model.InterfaceRole;
import com.vjstb.ledscheme.model.NodeOrientation;
import com.vjstb.ledscheme.model.NodeSide;
import com.vjstb.ledscheme.model.PortDirection;
import com.vjstb.ledscheme.model.PortPlacement;
import com.vjstb.ledscheme.model.PowerChain;
import com.vjstb.ledscheme.model.PowerConnectorType;
import com.vjstb.ledscheme.model.Scene;
import com.vjstb.ledscheme.model.SchemaCard;
import com.vjstb.ledscheme.model.SchemaEdge;
import com.vjstb.ledscheme.ui.SchemaHitTester.SegmentHit;
import com.vjstb.ledscheme.ui.SchemaHitTester.WaypointHit;
import com.vjstb.ledscheme.model.SchemaMode;
import com.vjstb.ledscheme.model.SchemaNode;
import com.vjstb.ledscheme.model.SchemaNodeType;
import com.vjstb.ledscheme.model.Screen;
import com.vjstb.ledscheme.model.SignalChain;
import com.vjstb.ledscheme.service.AppModel;
import com.vjstb.ledscheme.service.ScreenLogic;
import com.vjstb.ledscheme.service.SignalFiberLegend;
import com.vjstb.ledscheme.settings.ArrowPlacement;
import com.vjstb.ledscheme.settings.ConnectorDisplayMode;
import com.vjstb.ledscheme.settings.SchemaRenderMode;
import com.vjstb.ledscheme.settings.SchemaStylePreset;
import com.vjstb.ledscheme.settings.WireHopStyle;
import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Cursor;
import java.awt.Dimension;
import java.awt.Font;
import java.awt.FontMetrics;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.Point;
import java.awt.RenderingHints;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.awt.image.BufferedImage;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Consumer;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JPopupMenu;
import javax.swing.SwingUtilities;

/**
 * Содержимое блоков особых видов на общей схеме (этап Р5 плана docs/next-version/CANVAS_VIEWPORT.md, вынесено из
 * {@code SchemaCanvasPanel}): подписи блоков контроллера и конвертера, блок экрана с миниатюрой расключения, таблицы
 * «Легенда портов» и «Легенда линий» и окно «Цвета кабелей».
 */
final class SchemaNodeContent {

    private final SchemaCanvasPanel panel;

    SchemaNodeContent(SchemaCanvasPanel panel) {
        this.panel = panel;
    }

    /** Дописывает к подписи узла-контроллера, автозаполненного из реального
     *  экземпляра (см. {@link SchemaNode#getControllerInstanceRefId()}), в скобках то
     *  же обозначение ("Контроллер N"), которым его называет легенда портов (см. {@link
     *  AppModel#signalPortLegendRows(Scene)}) — подпись узла ("MCTRL4k" и т.п.) редактируется
     *  свободно и от метки контроллера не зависит, без этого сопоставить блок на холсте
     *  со строкой легенды было нечем. Ничего не делает для узлов без связи с реальным
     *  контроллером или если метка уже совпадает с подписью (не дублировать "N (N)"). */
    String withControllerLegendTag(SchemaNode n, String title) {
        if (n.getType() != SchemaNodeType.CONTROLLER || n.getControllerInstanceRefId() == null) {
            return title;
        }
        Scene scene = panel.model.getCurrentScene();
        String legendLabel = scene != null
                ? panel.model.controllerInstanceLabel(scene, n.getControllerInstanceRefId()) : null;
        if (legendLabel == null || legendLabel.isEmpty() || legendLabel.equals(title)) {
            return title;
        }
        return title + " (" + legendLabel + ")";
    }

    private AppModel.SignalDiagramLegend cachedLegend;
    private long cachedRevision;
    private java.util.Locale cachedLocale;
    private AppModel.SignalDiagramLegend frameLegend;
    private long socketRevision = Long.MIN_VALUE;
    private final Map<String, Integer> occupied = new HashMap<>();
    private final Map<String, java.util.BitSet> assignedPins = new HashMap<>();
    private Color inputFill;
    private Color outputFill;
    private final AppModel.Listener modelListener = this::refreshLegend;

    /** Only subscribe while visible. A model change includes scene/sheet selection, batch
     * completion, undo and redo. Hover, zoom and mouse movement only request repaint. */
    void showingChanged() {
        panel.model.removeListener(modelListener);
        cachedLegend = null;
        socketRevision = Long.MIN_VALUE;
        if (panel.isShowing() && panel.mode == SchemaMode.SIGNAL) {
            panel.model.addListener(modelListener);
            refreshLegend();
        }
    }

    void refreshLegend() {
        if (panel.mode != SchemaMode.SIGNAL || !panel.isShowing()) return;
        if (needsLegend()) cacheLegend(panel.model.schemaNodesForCurrentScene(panel.mode));
        panel.repaint();
    }

    private boolean needsLegend() {
        return cachedLegend == null || cachedRevision != panel.model.signalLegendRevision()
                || !UiText.locale().equals(cachedLocale);
    }

    private void cacheLegend(List<SchemaNode> nodes) {
        cachedLegend = evaluate(nodes);
        cachedRevision = panel.model.signalLegendRevision();
        cachedLocale = UiText.locale();
    }

    private AppModel.SignalDiagramLegend evaluate(List<SchemaNode> nodes) {
        boolean converters = false, rows = false;
        for (SchemaNode node : nodes) {
            converters |= node.getType() == SchemaNodeType.CONVERTER;
            rows |= node.isAutoPortLegend();
        }
        if (!converters && !rows) return EMPTY;
        return panel.model.signalDiagramLegend(panel.model.getCurrentScene(), nodes.get(0).getSheetId(), converters, rows);
    }

    private static final AppModel.SignalDiagramLegend EMPTY = new AppModel.SignalDiagramLegend(Map.of(), List.of());

    void beginFrame(List<SchemaNode> nodes) {
        // Detached exports never depend on the last sheet shown in the editor.
        if (panel.mode != SchemaMode.SIGNAL) {
            frameLegend = EMPTY;
        } else if (panel.exporting) {
            frameLegend = evaluate(nodes);
        } else {
            // A detached canvas (tests, preview) has no showing listener.
            if (needsLegend()) cacheLegend(nodes);
            frameLegend = cachedLegend;
        }
        var profile = panel.settings.activeProfile();
        inputFill = SchemaStyle.inputSocketFill(profile);
        outputFill = SchemaStyle.outputSocketFill(profile);
        if (panel.exporting || socketRevision != panel.model.signalLegendRevision()) {
            indexSockets();
            socketRevision = panel.exporting ? Long.MIN_VALUE : panel.model.signalLegendRevision();
        }
    }

    /** One occupancy index for both renderers. A grouped dot represents the whole bank,
     * an expanded dot represents only its slot. Respect explicit Fiber placements. */
    private void indexSockets() {
        occupied.clear();
        assignedPins.clear();
        for (var edge : panel.edges()) {
            int count = edge.getWireCount() == null ? 1 : Math.max(1, edge.getWireCount());
            String from = edge.getFromPortId(), to = edge.getToPortId();
            if (from != null) occupied.merge(from, count, Integer::sum);
            if (to != null && !to.equals(from)) occupied.merge(to, count, Integer::sum);
        }
        frameLegend.pins().forEach((pin, index) ->
                assignedPins.computeIfAbsent(pin.group(), k -> new java.util.BitSet()).set(index));
    }

    Color socketFill(CardPort port, PortDirection direction, int slot, boolean grouped) {
        int count = occupied.getOrDefault(port.getId(), 0);
        var pins = assignedPins.get(port.getId());
        if (count > 0 && (grouped || count >= port.getCount() || (pins == null ? slot < count : pins.get(slot))))
            return panel.connectorColor(port.getConnectorType());
        if (direction == PortDirection.IN) return inputFill;
        if (direction == PortDirection.OUT) return outputFill;
        return panel.style.socketEmptyFill;
    }

    void endFrame() {
        frameLegend = null;
    }

    int edgeOrdinal(SchemaEdge edge, String group) {
        if (panel.mode == SchemaMode.SIGNAL) {
            if (frameLegend == null && needsLegend()) cacheLegend(panel.nodes());
            var pins = (frameLegend != null ? frameLegend : cachedLegend).pins();
            if (!pins.isEmpty()) {
                Integer slot = pins.get(new SignalFiberLegend.Pin(edge.getId(), group));
                if (slot != null) return slot;
            }
        }
        return com.vjstb.ledscheme.service.schemalayout.SchemaUsage.edgeOrdinalForPort(panel.edges(), edge, group);
    }

    /** The suffix describes verified downstream routes. Mixed or unproven roles have no suffix. */
    String withConverterModeTag(SchemaNode n, String title) {
        if (n.getType() != SchemaNodeType.CONVERTER) {
            return title;
        }
        String converterMode = frameLegend == null ? panel.model.converterModeLabel(panel.model.getCurrentScene(), n)
                : frameLegend.converterModes().get(n.getId());
        if (converterMode == null || title.endsWith("(" + converterMode + ")")) {
            return title;
        }
        return title + " (" + converterMode + ")";
    }

    String screenMeta(SchemaNode n) {
        Screen scr = panel.screenById(n.getScreenRefId());
        if (scr == null) {
            return UiText.get("stageDetails", "node.invalidLink");
        }
        if (com.vjstb.ledscheme.service.ProjectionSurfaces.isSurfaceTypeId(scr.getCabinetTypeId())) {
            CabinetType type = panel.model.typeOf(scr);
            return "Проекционная поверхность · " + (int)type.getWidthMm() + " × " + (int)type.getHeightMm() + " мм";
        }
        if (panel.mode == SchemaMode.POWER) {
            String sockets = inSocketsSummary(n.getPowerConnectors());
            return UiText.get("stageDetails", "node.power", scr.getCols(), scr.getRows(),
                    panel.model.powerChainsTouchingScreen(scr).size(),
                    (sockets.isEmpty() ? "" : " (" + sockets + ")"));
        }
        // Резерв порта (витая пара) подразумевается по умолчанию на используемом
        // контроллере — в блок-схеме площадки это лишняя детализация, не нужно
        // отдельно выводить её здесь (в отличие от самой прописи сигнала экрана).
        // Резерв целого контроллера — структурный факт про оборудование площадки,
        // его в общей схеме показать стоит.
        int controllerBackups = 0;
        for (com.vjstb.ledscheme.model.ControllerInstance ci : panel.model.controllersInScene(panel.model.getCurrentScene())) {
            if (ci.getBackupControllerId() != null) {
                controllerBackups++;
            }
        }
        String signalSockets = "";
        for (SchemaCard c : n.getCards()) {
            if ("Вводы сигнала".equals(c.getName())) {
                signalSockets = inSocketsSummary(c.getPorts());
                break;
            }
        }
        return UiText.get("stageDetails", "node.signal", panel.model.effectiveSignalPortCount(scr),
                panel.model.signalChainsTouchingScreen(scr).size(),
                (signalSockets.isEmpty() ? "" : " (" + signalSockets + ")"),
                (controllerBackups > 0 ? UiText.get("stageDetails", "node.backups", controllerBackups) : ""));
    }

    /** Краткая сводка ВХОДНЫХ гнёзд узла-экрана вида «2×PowerCon, 1×Ethernet» —
     *  показывает автоматически отслеженные гнёзда (см. AppModel.addPowerChain/
     *  addSignalChain) прямо в блоке экрана, без переключения на подробную схему
     *  расключения. */
    static String inSocketsSummary(List<CardPort> ports) {
        StringBuilder sb = new StringBuilder();
        for (CardPort p : ports) {
            if (p.getDirection() != PortDirection.IN) {
                continue;
            }
            if (sb.length() > 0) {
                sb.append(", ");
            }
            sb.append(p.getCount()).append('×').append(p.getConnectorType());
        }
        return sb.toString();
    }

    /** "Тестовая" замена обычного текста статистики узла-экрана (см. renderScreenWiring
     *  в {@link #paint}) — рисует уменьшенную схему расключения ЭТОГО экрана (сетка
     *  кабинетов + цепочки текущего режима) внутри того же прямоугольника узла, где
     *  обычно был бы текст "20×10 каб. · N вводных". Масштаб подбирается так, чтобы
     *  вся сетка кабинетов экрана поместилась в доступную область узла (под заголовком
     *  с именем экрана) — если узел маленький, сетка мелкая (как и было бы у любой
     *  миниатюры); чтобы получить более подробную картинку, нужно заранее увеличить
     *  узел в редакторе (см. уголок изменения размера). Не выходит за границы узла —
     *  область рисования обрезается по прямоугольнику узла. */
    /** Геометрия миниатюры расключения узла-экрана — вынесена из
     *  {@link #drawScreenWiringThumbnail} отдельным методом, чтобы гнёзда-кабинеты
     *  (см. {@link #cabinetSocketRect}) могли получить ТУ ЖЕ позицию/масштаб ячейки
     *  без дублирования математики (иначе рисунок и хит-тест/привязка линии могли бы
     *  незаметно разойтись при будущей правке одного из двух мест). null — миниатюру
     *  показать нечем (нет экрана/типа кабинета/сетки, либо узел слишком мал). */
    record ThumbGeometry(Screen screen, CabinetType type, int left, int top, int cellW, int cellH) {
    }

    ThumbGeometry wiringThumbGeometry(SchemaNode n) {
        Screen scr = panel.screenById(n.getScreenRefId());
        if (scr == null) {
            return null;
        }
        CabinetType t = panel.model.typeOf(scr);
        if (t == null || t.getWidthMm() <= 0 || t.getHeightMm() <= 0 || scr.getCols() <= 0 || scr.getRows() <= 0) {
            return null;
        }
        int nw = (int) n.getWidth(), nh = (int) n.getHeight();
        int pad = 4;
        int top = (int) n.getY() + 34;
        int left = (int) n.getX() + pad;
        int availW = nw - pad * 2;
        int gridBottom = (int) (n.getY() + nh) - pad;
        int availH = gridBottom - top;
        if (availW < 10 || availH < 10) {
            return null;
        }
        // Границы могут выходить за номинальную сетку (кабинет вытащен свободным
        // смещением, Task #7/v1.6) — считаем масштаб/якорь по ФАКТИЧЕСКОМУ охвату,
        // иначе такой кабинет обрезается клипом узла или рисуется поверх соседей
        // не вписавшись в миниатюру (баг-репорт: "блок схема не включает в себя
        // смещённый кабинет").
        double[] ext = ScreenLogic.cabinetExtentMm(scr, t, panel.model.getWorkspace());
        double extW = ext[2] - ext[0], extH = ext[3] - ext[1];
        double scale = Math.min(availW / extW, availH / extH);
        if (scale <= 0) {
            return null;
        }
        int cellW = Math.max(1, (int) Math.round(t.getWidthMm() * scale));
        int cellH = Math.max(1, (int) Math.round(t.getHeightMm() * scale));
        // left/top должны оставаться якорем ИМЕННО ячейки (col=0,row=0) — как и
        // ожидает paintWiringDiagram/cabX/cabY (та же развязка "номинальный якорь
        // сетки" vs "расширенная рамка охвата", что и в SceneCanvasPanel.screenGridX/
        // screenGridY) — поэтому сдвигаем left/top НАЗАД на -ext[0]/-ext[1], давая
        // место кабинетам, ушедшим в отрицательные локальные координаты (выше/левее
        // номинального угла), вместо того чтобы сдвигать саму точку (0,0).
        left -= (int) Math.round(ext[0] * scale);
        top -= (int) Math.round(ext[1] * scale);
        return new ThumbGeometry(scr, t, left, top, cellW, cellH);
    }

    void drawScreenWiringThumbnail(Graphics2D g2, SchemaNode n, int nw, int nh) {
        ThumbGeometry g = wiringThumbGeometry(n);
        if (g == null) {
            return;
        }
        Scene scene = panel.model.getCurrentScene();
        List<PowerChain> powerChains = scene != null ? scene.getPowerChains() : List.of();
        List<SignalChain> signalChains = scene != null ? scene.getSignalChains() : List.of();
        Graphics2D clipped = (Graphics2D) g2.create();
        clipped.clipRect((int) n.getX(), (int) n.getY(), nw, nh);
        // Пока подписи на модулях не помещаются — рисуем карты/блоки, а не тысячи мелких модулей; когда блок
        // увеличили настолько, что подписи помещаются, — отдельные модули (отключается в меню блока).
        boolean unitsOnly = n.isUnitsWhenSmall() && !SchemeRenderer.cellLabelsFit(g.cellW(), g.cellH())
                && com.vjstb.ledscheme.service.ScreenModules.of(g.screen(), panel.model.getWorkspace()).isModular();
        try (com.vjstb.ledscheme.service.ChainLinks.Scope ignored =
                     com.vjstb.ledscheme.service.ChainLinks.scope(g.screen())) {
            SchemeRenderer.paintWiringDiagram(clipped, g.screen(), g.type(), panel.mode == SchemaMode.POWER,
                    g.cellW(), g.cellH(), g.left(), g.top(), panel.model.getWorkspace(), powerChains, signalChains,
                    panel.model.controllersInScene(scene), panel.settings.activeProfile().isPowerUnitKw(), unitsOnly);
            drawChainEndpointSockets(clipped, n, g);
        }
        clipped.dispose();
    }

    /** Содержимое авто-блока «Легенда портов» (см. {@link SchemaNode#isAutoPortLegend()},
     *  {@link AppModel#signalPortLegendRows(Scene)}) — таблица "Экран/Main/Backup".
     *  Колонка "Экран" — по ширине самого длинного имени экрана (+ отступ), чтобы не
     *  тратить на неё больше места, чем реально нужно; оставшаяся ширина делится
     *  ПОРОВНУ между Main и Backup. Строки, не поместившиеся по высоте узла, просто
     *  обрезаются (растянуть блок ниже — уголком, как у любого другого узла). Ничего
     *  не показывает в режиме ПИТАНИЯ — деление на main/backup имеет смысл только для
     *  сигнала. */
    private static String clipToWidth(Graphics2D g2, String text, int maxWidth) {
        return SchemaCanvasPanel.clipToWidth(g2, text, maxWidth);
    }

    void drawPortLegendContent(Graphics2D g2, SchemaNode n, int nw, int nh) {
        int left = (int) n.getX() + 8;
        int top = (int) n.getY() + 38;
        int maxY = (int) n.getY() + nh - 4;
        int tableW = nw - 16;
        if (panel.mode == SchemaMode.POWER) {
            panel.drawClipped(g2, UiText.get("stageDetails", "legend.signalOnly"), left, top, tableW);
            return;
        }
        Scene scene = panel.model.getCurrentScene();
        List<AppModel.SignalPortLegendRow> rows = frameLegend == null
                ? panel.model.signalPortLegendRows(scene, n.getSheetId()) : frameLegend.rows();
        if (rows.isEmpty()) {
            panel.drawClipped(g2, UiText.get("stageDetails", "legend.empty"), left, top, tableW);
            return;
        }
        Graphics2D clipped = (Graphics2D) g2.create();
        clipped.clipRect((int) n.getX(), (int) n.getY(), nw, nh);
        Font base = clipped.getFont();
        Font boldFont = base.deriveFont(Font.BOLD);

        clipped.setFont(boldFont);
        int col1W = clipped.getFontMetrics().stringWidth(UiText.get("stageDetails", "legend.screen"));
        clipped.setFont(base);
        java.awt.FontMetrics regularFm = clipped.getFontMetrics();
        for (AppModel.SignalPortLegendRow row : rows) {
            col1W = Math.max(col1W, regularFm.stringWidth(row.screenName()));
        }
        int cellPad = 4;
        col1W += cellPad * 2 + 6;
        int portColsW = Math.max(120, tableW - col1W);
        col1W = tableW - portColsW;
        int col2W = portColsW / 2;
        int col3W = portColsW - col2W;
        int x0 = left;
        int x1 = x0 + col1W;
        int x2 = x1 + col2W;
        int x3 = x0 + tableW;

        // Таблица начинается под заголовком блока по ФАКТИЧЕСКОМУ шрифту заголовка, а не с фиксированной отметки «+38»:
        // с крупным шрифтом заголовок налезал на шапку «Экран / Main / Backup» (To-Do v3.0, п. 17).
        java.awt.FontMetrics titleFm = clipped.getFontMetrics(panel.nodeTitleFont(n));
        int titleBottom = (int) n.getY() + 20 + panel.labelPaddingPx() + titleFm.getDescent();
        int tableTop = Math.max((int) n.getY() + 30, titleBottom + 6);
        int lineH = regularFm.getHeight();
        int vPad = 2;
        java.awt.Color grid = new Color(0, 0, 0, 70);

        // шапка
        clipped.setFont(boldFont);
        java.awt.FontMetrics boldFm = clipped.getFontMetrics();
        int headH = boldFm.getHeight() + vPad * 2;
        clipped.setColor(new Color(0, 0, 0, 200));
        int hb = tableTop + vPad + boldFm.getAscent();
        clipped.drawString(clipToWidth(clipped, UiText.get("stageDetails", "legend.screen"), x1 - x0 - cellPad * 2), x0 + cellPad, hb);
        clipped.drawString(clipToWidth(clipped, "Main", col2W - cellPad * 2), x1 + cellPad, hb);
        clipped.drawString(clipToWidth(clipped, "Backup", col3W - cellPad * 2), x2 + cellPad, hb);
        clipped.setFont(base);

        // строки: текст ячейки переносится по ширине колонки (по запятым, затем по словам), строка таблицы растёт по
        // высоте — раньше длинное значение обрезалось «…» (п. 11)
        int y = tableTop + headH;
        java.util.List<int[]> rowBounds = new java.util.ArrayList<>();
        int shown = 0;
        for (AppModel.SignalPortLegendRow row : rows) {
            List<String> c1 = wrapCell(regularFm, row.screenName(), x1 - x0 - cellPad * 2);
            List<String> c2 = wrapCell(regularFm, row.main(), col2W - cellPad * 2);
            List<String> c3 = wrapCell(regularFm, row.backup(), col3W - cellPad * 2);
            int lines = Math.max(c1.size(), Math.max(c2.size(), c3.size()));
            int rowH = lines * lineH + vPad * 2;
            if (y + rowH > maxY) {
                break;
            }
            clipped.setColor(new Color(0, 0, 0, 170));
            drawCellLines(clipped, regularFm, c1, x0 + cellPad, y + vPad, lineH);
            drawCellLines(clipped, regularFm, c2, x1 + cellPad, y + vPad, lineH);
            drawCellLines(clipped, regularFm, c3, x2 + cellPad, y + vPad, lineH);
            rowBounds.add(new int[]{y, y + rowH});
            y += rowH;
            shown++;
        }
        // границы: рамка, линия под шапкой, линии между строками и колонками
        int tableBottom = y;
        clipped.setColor(grid);
        clipped.setStroke(new java.awt.BasicStroke(1f));
        clipped.drawRect(x0, tableTop, tableW, tableBottom - tableTop);
        clipped.drawLine(x0, tableTop + headH, x3, tableTop + headH);
        for (int[] rb : rowBounds) {
            clipped.drawLine(x0, rb[1], x3, rb[1]);
        }
        clipped.drawLine(x1, tableTop, x1, tableBottom);
        clipped.drawLine(x2, tableTop, x2, tableBottom);
        if (shown < rows.size()) {
            clipped.setColor(new Color(0, 0, 0, 150));
            clipped.drawString(UiText.get("stageDetails", "legend.more", (rows.size() - shown)), x0 + cellPad,
                    Math.min((int) n.getY() + nh - 4, tableBottom + lineH));
        }
        clipped.dispose();
    }

    private static void drawCellLines(Graphics2D g2, java.awt.FontMetrics fm, List<String> lines, int x, int top, int lineH) {
        int base = top + fm.getAscent();
        for (int i = 0; i < lines.size(); i++) {
            g2.drawString(lines.get(i), x, base + i * lineH);
        }
    }

    /** Переносит текст ячейки по ширине: сначала по границам «, » (запись «Контроллер 2 P1-13» остаётся целой), затем, если
     *  одна запись шире колонки, по словам и, в крайнем случае, по символам. */
    static List<String> wrapCell(java.awt.FontMetrics fm, String text, int width) {
        List<String> out = new ArrayList<>();
        if (text == null || text.isEmpty()) {
            out.add("");
            return out;
        }
        StringBuilder line = new StringBuilder();
        for (String part : text.split("(?<=,)\s+")) {
            String candidate = line.length() == 0 ? part : line + " " + part;
            if (fm.stringWidth(candidate) <= width) {
                line = new StringBuilder(candidate);
                continue;
            }
            if (line.length() > 0) {
                out.add(line.toString());
                line = new StringBuilder();
            }
            // запись длиннее колонки — по словам, затем по символам
            for (String word : part.split(" ")) {
                String cand = line.length() == 0 ? word : line + " " + word;
                if (fm.stringWidth(cand) <= width) {
                    line = new StringBuilder(cand);
                    continue;
                }
                if (line.length() > 0) {
                    out.add(line.toString());
                    line = new StringBuilder();
                }
                String rest = word;
                while (fm.stringWidth(rest) > width && rest.length() > 1) {
                    int k = rest.length() - 1;
                    while (k > 1 && fm.stringWidth(rest.substring(0, k)) > width) {
                        k--;
                    }
                    out.add(rest.substring(0, k));
                    rest = rest.substring(k);
                }
                line = new StringBuilder(rest);
            }
        }
        if (line.length() > 0) {
            out.add(line.toString());
        }
        return out;
    }

    /** Строки легенды линий: по ТИПАМ кабелей (цвет — по таблице «Цвета кабелей», иначе цвет роли/номинала первой связи
     *  этого типа), затем по ролям (сигнал) или номиналам разъёмов (питание) связей БЕЗ типа кабеля. Связи с собственным
     *  цветом ({@code SchemaEdge#getColor()}) в легенду не попадают — их цвет назначен вручную. Раньше легенда была только по
     *  ролям (запрос 2026-11-16: «легенда должна работать по цветам кабелей, а не их ролям»). */
    void legendRows(Scene scene, String sheetId, List<String> labels, List<Color> colors) {
        java.util.LinkedHashMap<String, Color> typed = new java.util.LinkedHashMap<>();
        record LegendRow(String displayLabel, Color color) {}
        java.util.LinkedHashMap<String, LegendRow> untyped = new java.util.LinkedHashMap<>();
        for (SchemaEdge e : panel.model.schemaEdgesOfSheet(scene, sheetId)) {
            if (e.getMode() != panel.mode || e.getColor() != null) {
                continue;
            }
            String wire = e.getWireType();
            if (wire != null && !wire.isBlank()) {
                typed.putIfAbsent(wire.trim(), panel.edgeDefaultColor(e));
                continue;
            }
            CardPort fromPort = panel.findPort(e.getFromNodeId(), e.getFromPortId());
            String key;
            String label;
            if (panel.mode == SchemaMode.POWER) {
                key = fromPort != null ? fromPort.getConnectorType() : null;
                label = key;
            } else {
                InterfaceRole role = panel.roleOf(panel.nodeById(e.getFromNodeId()), fromPort);
                key = role != null ? role.getLabel() : null;
                label = role != null ? SettingsChoices.label(role) : null;
            }
            if (label != null && !label.isBlank()) {
                untyped.putIfAbsent(key, new LegendRow(label, panel.edgeDefaultColor(e)));
            }
        }
        for (var en : typed.entrySet()) {
            labels.add(en.getKey());
            colors.add(en.getValue());
        }
        for (var en : untyped.entrySet()) {
            if (!typed.containsKey(en.getKey())) {
                labels.add(en.getValue().displayLabel());
                colors.add(en.getValue().color());
            }
        }
    }

    /** Таблица «Цвета кабелей» (ПКМ по легенде линий): тип кабеля → цвет. Меняет цвет всех связей типа, кроме тех, у кого
     *  цвет назначен вручную. */
    void showCableColorsDialog() {
        java.awt.Window owner = javax.swing.SwingUtilities.getWindowAncestor(panel);
        javax.swing.JDialog dlg = new javax.swing.JDialog(owner, UiText.get("stageDetails", "cables.colors"), java.awt.Dialog.ModalityType.APPLICATION_MODAL);
        java.util.LinkedHashSet<String> types = new java.util.LinkedHashSet<>();
        for (com.vjstb.ledscheme.model.CableType ct : panel.model.cableTypesForMode(panel.mode)) {
            if (ct.getLabel() != null && !ct.getLabel().isBlank()) {
                types.add(ct.getLabel().trim());
            }
        }
        Scene scene = panel.model.getCurrentScene();
        if (scene != null) {
            for (SchemaEdge e : scene.getSchemaEdges()) {
                if (e.getMode() == panel.mode && e.getWireType() != null && !e.getWireType().isBlank()) {
                    types.add(e.getWireType().trim());
                }
            }
        }
        javax.swing.JPanel rows = new javax.swing.JPanel(new java.awt.GridBagLayout());
        rows.setBorder(javax.swing.BorderFactory.createEmptyBorder(10, 12, 10, 12));
        java.awt.GridBagConstraints gc = new java.awt.GridBagConstraints();
        gc.insets = new java.awt.Insets(3, 4, 3, 4);
        gc.gridy = 0;
        if (types.isEmpty()) {
            rows.add(new javax.swing.JLabel(UiText.get("stageDetails", "cables.empty")), gc);
        }
        for (String type : types) {
            javax.swing.JLabel name = new javax.swing.JLabel(type);
            javax.swing.JButton swatch = new javax.swing.JButton();
            swatch.setPreferredSize(new java.awt.Dimension(56, 24));
            javax.swing.JButton reset = new javax.swing.JButton(UiText.get("stageDetails", "cables.byRole"));
            reset.setToolTipText(UiText.get("stageDetails", "cables.reset"));
            Runnable refresh = () -> {
                Integer rgb = panel.settings.activeProfile().getSchemaCableLineColor(type);
                swatch.setBackground(rgb != null ? new Color(rgb) : null);
                swatch.setText(rgb != null ? "" : UiText.get("stageDetails", "cables.auto"));
                reset.setEnabled(rgb != null);
            };
            refresh.run();
            swatch.addActionListener(ev -> {
                Integer cur = panel.settings.activeProfile().getSchemaCableLineColor(type);
                Color picked = javax.swing.JColorChooser.showDialog(dlg, UiText.get("stageDetails", "cables.colorFor", type),
                        cur != null ? new Color(cur) : panel.style.defaultEdgeColor);
                if (picked != null) {
                    panel.settings.setSchemaCableLineColor(type, picked.getRGB());
                    refresh.run();
                    panel.onChanged.run();
                    panel.repaint();
                }
            });
            reset.addActionListener(ev -> {
                panel.settings.setSchemaCableLineColor(type, null);
                refresh.run();
                panel.onChanged.run();
                panel.repaint();
            });
            gc.gridx = 0;
            gc.anchor = java.awt.GridBagConstraints.WEST;
            gc.weightx = 1;
            rows.add(name, gc);
            gc.gridx = 1;
            gc.weightx = 0;
            rows.add(swatch, gc);
            gc.gridx = 2;
            rows.add(reset, gc);
            gc.gridy++;
        }
        javax.swing.JLabel hint = new javax.swing.JLabel(UiText.get("stageDetails", "cables.tip"));
        hint.setBorder(javax.swing.BorderFactory.createEmptyBorder(0, 12, 8, 12));
        dlg.getContentPane().add(new javax.swing.JScrollPane(rows), java.awt.BorderLayout.CENTER);
        dlg.getContentPane().add(hint, java.awt.BorderLayout.SOUTH);
        dlg.pack();
        dlg.setSize(Math.max(dlg.getWidth(), 420), Math.min(Math.max(dlg.getHeight(), 200), 520));
        dlg.setLocationRelativeTo(owner);
        dlg.setVisible(true);
    }

    /** Содержимое авто-блока «Легенда линий» (docs/schema-ports-rework/PLAN.md, задача
     *  T5.4, см. {@link SchemaNode#isAutoLineLegend()}) — список "цветной штрих —
     *  подпись": роли (режим сигнала, {@link AppModel#lineLegendRoles}) или номиналы
     *  разъёмов (режим питания, {@link AppModel#lineLegendPowerNominals}) — только те,
     *  что РЕАЛЬНО используются связями текущей сцены (не весь набор ролей/номиналов),
     *  чтобы легенда не разрасталась строками про то, чего на схеме и так нет. Цвет
     *  каждой строки — тот же {@link SchemaStyle#roleLineColor}/{@link
     *  SchemaStyle#powerNominalLineColor}, что реально красит линию (см. {@link
     *  #edgeDefaultColor}), с тем же откатом на {@link SchemaStyle#defaultEdgeColor}. */
    void drawLineLegendContent(Graphics2D g2, SchemaNode n, int nw, int nh) {
        int left = (int) n.getX() + 8;
        int top = (int) n.getY() + 38;
        int maxY = (int) n.getY() + nh - 4;
        int tableW = nw - 16;
        Scene scene = panel.model.getCurrentScene();
        List<String> labels = new ArrayList<>();
        List<Color> colors = new ArrayList<>();
        if (scene != null) {
            legendRows(scene, n.getSheetId(), labels, colors);
        }
        if (labels.isEmpty()) {
            panel.drawClipped(g2, UiText.get("stageDetails", "legend.noColors"), left, top, tableW);
            return;
        }
        Graphics2D clipped = (Graphics2D) g2.create();
        clipped.clipRect((int) n.getX(), (int) n.getY(), nw, nh);
        int swatch = 12;
        int y = top;
        int lineH = Math.max(swatch + 4, clipped.getFontMetrics().getHeight() + 4);
        for (int i = 0; i < labels.size(); i++) {
            if (y - swatch > maxY) {
                break;
            }
            clipped.setColor(colors.get(i));
            clipped.fillRect(left, y - swatch + 2, swatch, swatch);
            clipped.setColor(panel.style.nodeBorder);
            clipped.drawRect(left, y - swatch + 2, swatch, swatch);
            clipped.setColor(new Color(0, 0, 0, 170));
            panel.drawClipped(clipped, labels.get(i), left + swatch + 6, y, tableW - swatch - 6);
            y += lineH;
        }
        clipped.dispose();
    }

    /** Кабинеты-«гнёзда» (см. AppModel.chainEndpointSocketCabinetIds) поверх миниатюры
     *  расключения — видны, только когда включены ОБА тумблера: «коммутация через
     *  гнёзда разъёмов» и «вводные кабинеты цепочек — тоже гнёзда подключения» (см.
     *  Preferences). Чисто наложение поверх уже нарисованной миниатюры — сама миниатюра
     *  не меняется, никакой новой геометрии кроме уже вычисленной {@code g}. */
    void drawChainEndpointSockets(Graphics2D g2, SchemaNode n, ThumbGeometry g) {
        if (!panel.settings.activeProfile().isSocketWiringEnabled(panel.mode)
                || !panel.settings.activeProfile().isChainEndpointSocketsEnabled(panel.mode)) {
            return;
        }
        Set<String> socketIds = panel.model.chainEndpointSocketCabinetIds(panel.mode, g.screen());
        if (socketIds.isEmpty()) {
            return;
        }
        Graphics2D g3 = (Graphics2D) g2.create();
        g3.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        for (String cabId : socketIds) {
            CabinetInstance cab = com.vjstb.ledscheme.service.ChainLinks.place(g.screen(), cabId);
            if (cab == null) {
                continue;
            }
            java.awt.Rectangle r = SchemeRenderer.cabinetScreenRect(cab, g.type(), g.cellW(), g.cellH(),
                    g.left(), g.top(), panel.model.getWorkspace());
            boolean pending = cabId.equals(panel.connectPendingCabinetInstanceId) && n.getId().equals(panel.connectPendingId);
            boolean hovered = panel.hoveredCabinetSocket != null && panel.hoveredCabinetSocket.node() == n
                    && cabId.equals(panel.hoveredCabinetSocket.cabinetInstanceId());
            int d = Math.max(6, Math.min(r.width, r.height) / 2);
            int cx = r.x + r.width / 2, cy = r.y + r.height / 2;
            g3.setColor(pending ? panel.style.cabinetSocketPending : (hovered ? panel.style.cabinetSocketHovered : panel.style.cabinetSocketFill));
            g3.fillOval(cx - d / 2, cy - d / 2, d, d);
            g3.setColor(panel.style.cabinetSocketBorder);
            g3.setStroke(new BasicStroke(1.2f));
            g3.drawOval(cx - d / 2, cy - d / 2, d, d);
        }
        g3.dispose();
    }
}
