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
import com.vjstb.ledscheme.ui.SchemaNodeContent.ThumbGeometry;
import com.vjstb.ledscheme.ui.SchemaHitTester.WaypointHit;
import com.vjstb.ledscheme.model.SchemaMode;
import com.vjstb.ledscheme.model.SchemaNode;
import com.vjstb.ledscheme.model.SchemaNodeType;
import com.vjstb.ledscheme.model.Screen;
import com.vjstb.ledscheme.model.SignalChain;
import com.vjstb.ledscheme.service.AppModel;
import com.vjstb.ledscheme.service.ScreenLogic;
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
 * Холст общей схемы площадки (yEd-подобный): узлы-оборудование (источник,
 * распределение, конвертер, медиасервер, контроллер, прочее) и узлы-ссылки на
 * реальные экраны сцены, соединённые линиями. Один и тот же класс используется
 * и для схемы питания, и для схемы сигнала — какая именно определяется полем mode.
 */
public class SchemaCanvasPanel extends JPanel {

    static final int MARGIN = 40;
    static final int RESIZE_HANDLE = 14;
    static final double MIN_NODE_W = 110;
    static final double MIN_NODE_H = 44;
    private static final double MIN_SCALE = 0.3;
    private static final double MAX_SCALE = 2.5;
    final AppModel model;
    private final AgentVisuals.CanvasLayer agentVisuals;
    final SchemaMode mode;
    final com.vjstb.ledscheme.settings.SettingsManager settings;
    Runnable onChanged = () -> { };
    Consumer<Screen> onScreenActivated;

    public enum Interaction { MOVE, CONNECT }

    Interaction interaction = Interaction.MOVE;
    SchemaNode dragNode;
    double dragOffX, dragOffY;
    /** Стартовые (x,y) КАЖДОГО выделенного узла на момент начала перетаскивания
     *  {@link #dragNode} — позволяет тащить ВСЕ выделенные узлы разом, сохраняя
     *  их взаимное расположение (см. mouseDragged): дельта считается по anchor'у
     *  ({@link #dragNode}), затем применяется ко всем остальным от их собственных
     *  стартовых координат. Очищается по отпусканию кнопки. */
    final java.util.Map<SchemaNode, double[]> dragStartPositions = new java.util.LinkedHashMap<>();
    /** Исходные координаты ручных изломов на время перетаскивания блоков. Нужны,
     *  чтобы кадры драга пересчитывались от одной базы, а не сдвигали трассу
     *  повторно от уже изменённых точек. */
    final Map<SchemaEdge, List<double[]>> dragStartWaypoints = new IdentityHashMap<>();
    SchemaNode resizeNode;
    /** Точка излома связи, которую сейчас тащат мышью (см. Task #85/v1.4) — null,
     *  если ничего не тащат. */
    SchemaEdge draggingWaypointEdge;
    int draggingWaypointIndex = -1;
    /** Отрезок маршрута ВЫДЕЛЕННОЙ связи, который тащат целиком — null, если не
     *  тащат. Двигаются обе его точки излома ({@link #draggingSegmentWpA} и
     *  {@link #draggingSegmentWpB}, индексы в {@code edge.getWaypoints()}) на одну
     *  дельту; крайние отрезки, упирающиеся в гнездо/узел, за целое не тащатся —
     *  при необходимости пользователь сам добавит точку излома. */
    SchemaEdge draggingSegmentEdge;
    int draggingSegmentWpA = -1;
    int draggingSegmentWpB = -1;
    Point draggingSegmentPressMp;
    double[] draggingSegmentStartA;
    double[] draggingSegmentStartB;
    /** Был ли реальный сдвиг за время нажатия на отрезок — как у чипа подписи
     *  ({@link #draggingLabelMoved}): клик без движения не должен ни писать снимок
     *  в отмену, ни менять маршрут, просто оставляет связь выделенной. */
    boolean draggingSegmentMoved;
    /** Чип подписи связи, который сейчас тащат мышью (Task #3) — null, если ничего
     *  не тащат. Отличие от точки излома: короткий клик без реального сдвига должен
     *  по-прежнему открывать редактор подписи (см. draggingLabelMoved), а не просто
     *  сбрасывать смещение в исходное. */
    SchemaEdge draggingLabelEdge;
    /** Перетаскивание чипа подписи ОБЪЕДИНЁННОЙ шины (запрос 2026-10-01, «ее тоже я должен
     *  мочь двигать»): та же схема, что у {@link #draggingLabelEdge} — клик без сдвига
     *  открывает редактор общей подписи, перетаскивание сохраняет смещение. */
    BundleChipHit draggingBusHit;
    double draggingBusStartDx;
    double draggingBusStartDy;
    Point draggingBusPressMp;
    boolean draggingBusMoved;
    double draggingLabelStartDx;
    double draggingLabelStartDy;
    Point draggingLabelPressMp;
    boolean draggingLabelMoved;

    /** Перетаскивание ГРУППЫ гнёзд на другую сторону/позицию (docs/schema-ports-
     *  rework/PLAN.md, задача T3.3) — начинается нажатием на пин В РЕЖИМЕ
     *  «Перемещение» (см. mousePressed: проверяется РАНЬШЕ обычного перетаскивания
     *  узла, симметрично {@link #handleRightClick}, который так же проверяет
     *  {@link #socketAt} раньше {@link #nodeAt}). {@code null} — сейчас не тащат.
     *  В режиме «Соединение» нажатие на пин по-прежнему начинает связь (см. ветку
     *  {@code Interaction.CONNECT} выше в mousePressed) — эти два поля друг друга
     *  не касаются. */
    SchemaNode draggingGroupNode;
    CardPort draggingGroupPort;
    Point draggingGroupPressMp;
    boolean draggingGroupMoved;
    /** Текущее превью цели драга группы (см. {@link
     *  com.vjstb.ledscheme.service.schemalayout.GroupDropTarget}) — пересчитывается
     *  на каждый mouseDragged, используется и для рамки-подсказки в paint(), и как
     *  окончательное значение на mouseReleased (сторона+порядок фиксируются РОВНО
     *  там, куда указывало последнее превью, что видел пользователь). */
    com.vjstb.ledscheme.model.NodeSide draggingGroupPreviewSide;
    Double draggingGroupPreviewOrder;

    String connectPendingId;
    /** Гнездо (CardPort), от которого начато соединение — только когда включена
     *  настройка «коммутация через гнёзда разъёмов»; null — соединение идёт от
     *  узла целиком, как раньше. */
    String connectPendingPortId;
    /** Кабинет-«гнездо» (см. AppModel.chainEndpointSocketCabinetIds), от которого
     *  начато соединение — независимая ось от {@link #connectPendingPortId} (у одного
     *  начатого соединения задан не более чем один из двух). null — как раньше. */
    String connectPendingCabinetInstanceId;
    SocketHit hoveredSocket;
    CabinetSocketHit hoveredCabinetSocket;
    /** Связь под курсором в режиме «Перемещение» (docs/schema-ports-rework/PLAN.md,
     *  задача T4.5/D14) — нужна ТОЛЬКО чтобы решить, показывать ли пустой чип-
     *  приглашение «+ подпись» (см. {@link #shouldShowEmptyLabelChip}); саму связь
     *  под курсором (для перетаскивания/меню) по-прежнему находит {@link #edgeAt}
     *  напрямую в момент клика, этот кэш — только для перерисовки при наведении. */
    SchemaEdge hoveredEdge;
    Point lastMouse;
    /** true — текущая отрисовка идёт в {@link #renderImage} (экспорт), а не на
     *  живой холст (docs/schema-ports-rework/PLAN.md, задача T4.5/D14) — пустой чип-
     *  приглашение «+ подпись» в экспорт не идёт вовсе (некликабелен на статичной
     *  картинке, только шум), см. {@link #shouldShowEmptyLabelChip}. */
    boolean exporting;

    /** Вид холста: масштаб и перевод экранных координат в модельные (этап Р1 плана docs/next-version/CANVAS_VIEWPORT.md).
     *  1.0 = как раньше; Ctrl+колесо меняет масштаб (см. mouseWheelMoved), применяется как Graphics2D.scale в paint().
     *  Только через него переводятся координаты мыши — не делить на масштаб самостоятельно. */
    final CanvasViewport view = new CanvasViewport(MIN_SCALE, MAX_SCALE);
    /** Прилипание при Shift-перетаскивании (блоки, размеры, изломы) и его направляющие — этап Р2 плана
     *  docs/next-version/CANVAS_VIEWPORT.md; сама логика в {@link SchemaSnapper}. */
    /** Маршруты связей — {@link SchemaRouting}, этап Р4. */
    final SchemaRouting routing = new SchemaRouting(this);

    /** Вынесено в {@link ClassicSchemaRenderer} (этап Р5). */
    final ClassicSchemaRenderer classic = new ClassicSchemaRenderer(this);

    /** Вынесено в {@link SchemaExporter} (этап Р5). */
    final SchemaExporter exporter = new SchemaExporter(this);

    /** Вынесено в {@link SchemaContextMenus} (этап Р5). */
    final SchemaContextMenus menus = new SchemaContextMenus(this);

    /** Вынесено в {@link SchemaNodeContent} (этап Р5). */
    final SchemaNodeContent content = new SchemaNodeContent(this);
    private final Runnable settingsRefresh = this::refreshSettings;

    private void refreshSettings() {
        if (mode == SchemaMode.SIGNAL) content.refreshLegend();
        else repaint();
    }

    final SchemaSnapper snapper = new SchemaSnapper(new SchemaSnapper.Context() {
        @Override
        public List<SchemaNode> nodes() {
            return SchemaCanvasPanel.this.nodes();
        }

        @Override
        public List<SchemaEdge> edges() {
            return SchemaCanvasPanel.this.edges();
        }

        @Override
        public List<double[]> routePoints(SchemaEdge edge) {
            return SchemaCanvasPanel.this.routePoints(edge);
        }

        @Override
        public double thresholdPx() {
            return settings.activeProfile().getSnapThresholdPx();
        }

        @Override
        public int strengthPercent() {
            return settings.activeProfile().getSnapStrengthPercent();
        }

        @Override
        public boolean isGroupDragged(SchemaNode node) {
            return dragStartPositions.containsKey(node);
        }
    }, MIN_NODE_W, MIN_NODE_H);

    /** Что под точкой (модельные координаты) — {@link SchemaHitTester}, этап Р2. */
    private final SchemaHitTester hits = new SchemaHitTester(new SchemaHitTester.Context() {
        @Override
        public List<SchemaNode> nodes() {
            return SchemaCanvasPanel.this.nodes();
        }

        @Override
        public List<SchemaEdge> edges() {
            return SchemaCanvasPanel.this.edges();
        }

        @Override
        public List<double[]> routePoints(SchemaEdge edge) {
            return SchemaCanvasPanel.this.routePoints(edge);
        }

        @Override
        public SchemaEdge selectedEdge() {
            return selectedEdge;
        }

        @Override
        public java.awt.Rectangle labelChipBounds(SchemaEdge edge) {
            return SchemaCanvasPanel.this.labelChipBounds(edge);
        }
    }, RESIZE_HANDLE);

    /** Зажатая СКМ — перемещение вьюпорта охватывающего JScrollPane (см.
     *  mousePressed/mouseDragged/mouseReleased ниже); null — сейчас не тащим. */
    Point panStartScreen;
    Point panStartViewPosition;

    /** Множественное выделение узлов (баг-репорт: "возможность выделять несколько
     *  блоков... для перетаскивания и удаления") — клик по узлу с зажатым Shift
     *  или Ctrl добавляет/убирает его из выделения без начала перетаскивания;
     *  протяжка мышью по ПУСТОМУ месту холста рисует прямоугольник-«резинку»
     *  (см. {@link #rubberBandStart}) и выделяет все узлы, пересекшиеся с ним.
     *  Порядок вставки (LinkedHashSet) не используется для логики, просто
     *  предсказуем при отладке. */
    final Set<SchemaNode> selectedNodes = new LinkedHashSet<>();
    SchemaEdge selectedEdge;
    /** Многовыделение связей (баг-репорт пользователя 2026-09-18: "не работает
     *  групповое выделение линий, только по одной") — Shift/Ctrl+клик по связи
     *  добавляет/убирает её из набора, как уже работало для {@link #selectedNodes}.
     *  {@link #selectedEdge} остаётся «главной»/последней кликнутой связью для
     *  одиночных детальных операций, для которых многовыделение не имеет смысла —
     *  перетаскивание ТОЧКИ ИЗЛОМА или ОТРЕЗКА, редактирование подписи (см. {@link
     *  #waypointAt}/{@link #segmentAt}/{@link #edgeLabelChipAt} — не тронуты, как и
     *  видимость точек излома только у {@code selectedEdge}). {@link #selectedEdges}
     *  — источник истины для подсветки (какие связи рисуются акцентным цветом) и
     *  групповых операций (удаление, «Перетрассировать выделенные» — см. {@link
     *  #rerouteSelected}/{@link #getSelectedEdges}); ВСЕГДА содержит {@code
     *  selectedEdge}, если тот не {@code null} (инвариант поддерживается на каждом
     *  присваивании {@code selectedEdge}, а не проверяется отдельно). */
    final Set<SchemaEdge> selectedEdges = new LinkedHashSet<>();

    /** Устанавливает ОДНУ связь как единственное выделение (обычный клик без
     *  Shift/Ctrl, либо программное выделение) — синхронизирует {@link
     *  #selectedEdge}/{@link #selectedEdges} одним вызовом вместо ручной
     *  поддержки инварианта в каждом месте. {@code null} снимает выделение
     *  связей целиком (клик попал во что-то другое — узел, гнездо, resize-хват
     *  и т.п. — те продолжают явно вызывать {@code selectSingleEdge(null)}, а не
     *  просто {@code selectedEdge = null}, чтобы не забыть про {@link
     *  #selectedEdges}). */
    void selectSingleEdge(SchemaEdge edge) {
        selectedEdge = edge;
        selectedEdges.clear();
        if (edge != null) {
            selectedEdges.add(edge);
        }
    }

    /** Shift/Ctrl+клик по связи — добавить/убрать её из многовыделения, без
     *  сброса остальных (баг-репорт пользователя 2026-09-18: "не работает
     *  групповое выделение линий, только по одной") — тот же приём, что уже был
     *  у {@link #selectedNodes} (см. обработчик клика по узлу чуть выше). {@link
     *  #selectedEdge} после такого клика — сама связь, если её ДОБАВИЛИ (новая
     *  «главная» для детальных операций типа перетаскивания точки излома), иначе
     *  (убрали) — любая оставшаяся связь набора, либо {@code null}, если набор
     *  опустел. */
    void toggleEdgeSelection(SchemaEdge edge) {
        if (!selectedEdges.remove(edge)) {
            selectedEdges.add(edge);
            selectedEdge = edge;
        } else {
            selectedEdge = selectedEdges.isEmpty() ? null : selectedEdges.iterator().next();
        }
    }

    /** Внутренний буфер обмена схемы (Ctrl+C / Ctrl+V по многовыделению) — общий
     *  для всех холстов схемы в сессии (static), поэтому скопировать можно на одной
     *  панели, а вставить на другой (в т.ч. в другом режиме — {@code mode}
     *  перештамповывается при вставке в {@code AppModel.pasteSchemaNodes}). Хранит
     *  ГЛУБОКИЕ копии узлов (с полной комплектацией карт/разъёмов, см.
     *  {@link SchemaNode#copy()}) и связей строго МЕЖДУ ними на момент Ctrl+C —
     *  ссылок на живую модель тут нет, поэтому копия переживает удаление оригинала. */
    private static final List<SchemaNode> clipboardNodes = new ArrayList<>();
    private static final List<SchemaEdge> clipboardEdges = new ArrayList<>();
    /** Сколько раз подряд вставляли текущий буфер — каждая следующая вставка
     *  смещается чуть дальше (см. {@link #PASTE_OFFSET}), чтобы копии не ложились
     *  ровно одна на другую (как в yEd). Сбрасывается при каждом Ctrl+C. */
    private static int clipboardPasteSequence = 0;
    /** Смещение вставленных копий от оригинала, модельные пиксели (на каждую
     *  последующую вставку подряд — кратное). */
    private static final double PASTE_OFFSET = 24;
    /** Начало/текущая точка прямоугольника-«резинки» выделения (модельные
     *  координаты) — null, если сейчас не тянется. См. {@link #selectedNodes}. */
    Point rubberBandStart;
    Point rubberBandCurrent;

    /** Область наведения значка загрузки (кольцо или треугольник перегрузки, см.
     *  {@link LoadBadge}) для каждого узла с известной ёмкостью на ПОСЛЕДНЕЙ отрисовке —
     *  в модельных координатах, используется только для наведения мыши (getToolTipText),
     *  пересчитывается заново в каждом paintComponent. */
    final java.util.Map<SchemaNode, java.awt.Rectangle> loadBadgeRects = new java.util.HashMap<>();

    /** One filtered view per paint: routing, port layout and labels must not repeatedly
     * migrate and scan the entire scene for every node and edge. */
    private List<SchemaNode> paintingNodes;
    private List<SchemaEdge> paintingEdges;
    private Map<String, SchemaNode> paintingNodeById;
    private Map<SchemaEdge, int[]> paintingEdgeSlots;
    /** Routes from the last paint also serve hover hit testing until the next repaint.
     * Dragging and model changes request repaint, which invalidates this snapshot. */
    private Map<SchemaEdge, List<double[]>> paintedRoutes;

    /** Одна "шина" (пучок 2+ связей в одно гнездо, см. {@link #drawEdgeBundleMarkers})
     *  на ПОСЛЕДНЕЙ отрисовке — чип у точки РЕАЛЬНОГО расхождения маршрутов (см.
     *  {@link com.vjstb.ledscheme.service.schemalayout.EdgeBundles#divergencePoint}),
     *  используется для хит-теста ПКМ ({@link #handleRightClick}, запрос
     *  пользователя 2026-09-30: "шину можно подписать"). {@code editable} — все
     *  связи пучка имеют один и тот же непустой {@code wireType} (иначе подпись
     *  общая не имеет смысла — пользователь подписывает каждый кабель отдельно,
     *  как раньше, через обычное меню связи). */
    record BundleChipHit(SchemaNode node, String portId, java.awt.Rectangle rect,
                                  List<SchemaEdge> edges, boolean editable, boolean merged) { }

    private final List<BundleChipHit> bundleChipHits = new ArrayList<>();

    /** Одно гнездо разъёма конкретного узла — попадание клика/наведения мыши. */
    record SocketHit(SchemaNode node, CardPort port) { }

    /** Все цвета/толщины текущей отрисовки (docs/schema-ports-rework/PLAN.md,
     *  задача T3.1) — пересчитывается в начале каждого {@link #paint(Graphics2D,
     *  int, int, boolean)} (см. {@link #currentStyle()}), т.к. "Экранный" пресет
     *  следует живой теме/акценту {@link Palette}, которые могут смениться между
     *  кадрами. Поле, а не параметр во всех приватных методах отрисовки — тот же
     *  приём, что уже используют {@link #mode}/{@link #model}. Дефолт на случай
     *  вызова геттеров вне {@code paint()} (например, {@link #nodeColor}, см. его
     *  javadoc). */
    SchemaStyle style = SchemaStyle.screen();

    public SchemaCanvasPanel(AppModel model, SchemaMode mode, com.vjstb.ledscheme.settings.SettingsManager settings) {
        this.model = model;
        this.mode = mode;
        this.settings = settings;
        this.agentVisuals = new AgentVisuals.CanvasLayer(this, model, this::agentTargetBounds);
        setBackground(Palette.BG);
        setFocusable(true);
        // Переключатель "экран блоком/схемой" в Персонализации должен сразу
        // отразиться на уже открытой схеме, не только при следующем открытии панели
        // (тот же слушатель ловит и смену пресета оформления схемы, см. SchemaStyle).
        addHierarchyListener(e -> {
            if ((e.getChangeFlags() & java.awt.event.HierarchyEvent.SHOWING_CHANGED) == 0) return;
            settings.removeListener(settingsRefresh);
            if (isShowing()) settings.addListener(settingsRefresh);
            content.showingChanged();
        });
        // Непустое значение включает механизм подсказок Swing вообще — сам текст
        // подставляется динамически через переопределённый getToolTipText(MouseEvent)
        // ниже (наведение на значок загрузки/перегрузки узла).
        setToolTipText("");

        SchemaInteractionController mouse = new SchemaInteractionController(this);
        addMouseListener(mouse);
        addMouseMotionListener(mouse);
        addMouseWheelListener(mouse);

        // Ctrl+C / Ctrl+V (Cmd на macOS) — копирование и вставка выделенной группы
        // блоков. WHEN_FOCUSED, как и Delete (см. UiKit.bindDeleteKey) — клавиша
        // ловится только пока холст схемы в фокусе, не конфликтует с копированием
        // где-либо ещё. Действия сами проверяют, есть ли что копировать/вставлять.
        // The same renderer is used for background exports/API without a desktop toolkit.
        int menuMask = java.awt.GraphicsEnvironment.isHeadless() ? java.awt.event.InputEvent.CTRL_DOWN_MASK
                : java.awt.Toolkit.getDefaultToolkit().getMenuShortcutKeyMaskEx();
        javax.swing.InputMap im = getInputMap(WHEN_FOCUSED);
        javax.swing.ActionMap am = getActionMap();
        im.put(javax.swing.KeyStroke.getKeyStroke(java.awt.event.KeyEvent.VK_C, menuMask), "schema-copy");
        im.put(javax.swing.KeyStroke.getKeyStroke(java.awt.event.KeyEvent.VK_V, menuMask), "schema-paste");
        int[][] arrows = {{java.awt.event.KeyEvent.VK_LEFT, -1, 0}, {java.awt.event.KeyEvent.VK_RIGHT, 1, 0},
                {java.awt.event.KeyEvent.VK_UP, 0, -1}, {java.awt.event.KeyEvent.VK_DOWN, 0, 1}};
        for (int[] ar : arrows) {
            for (int fast = 0; fast < 2; fast++) {
                String name = "schema-nudge-" + ar[0] + "-" + fast;
                int step = fast == 0 ? 10 : 50;
                im.put(javax.swing.KeyStroke.getKeyStroke(ar[0], fast == 0 ? 0 : java.awt.event.InputEvent.SHIFT_DOWN_MASK), name);
                am.put(name, new javax.swing.AbstractAction() {
                    @Override
                    public void actionPerformed(java.awt.event.ActionEvent e) {
                        nudgeSelectedNodes(ar[1] * step, ar[2] * step);
                    }
                });
            }
        }
        im.put(javax.swing.KeyStroke.getKeyStroke(java.awt.event.KeyEvent.VK_0, menuMask), "schema-fit");
        im.put(javax.swing.KeyStroke.getKeyStroke(java.awt.event.KeyEvent.VK_1, menuMask), "schema-actual");
        am.put("schema-fit", new javax.swing.AbstractAction() {
            @Override
            public void actionPerformed(java.awt.event.ActionEvent e) {
                fitToWindow();
            }
        });
        am.put("schema-actual", new javax.swing.AbstractAction() {
            @Override
            public void actionPerformed(java.awt.event.ActionEvent e) {
                zoomToActualSize();
            }
        });
        am.put("schema-copy", new javax.swing.AbstractAction() {
            @Override
            public void actionPerformed(java.awt.event.ActionEvent e) {
                copySelectedNodes();
            }
        });
        am.put("schema-paste", new javax.swing.AbstractAction() {
            @Override
            public void actionPerformed(java.awt.event.ActionEvent e) {
                pasteClipboardNodes();
            }
        });
        // Ctrl+R — «Повернуть по часовой» (PLAN.md, задача T3.3), на многовыделение,
        // тем же WHEN_FOCUSED, что и копирование/вставка выше.
        im.put(javax.swing.KeyStroke.getKeyStroke(java.awt.event.KeyEvent.VK_R, menuMask), "schema-rotate");
        am.put("schema-rotate", new javax.swing.AbstractAction() {
            @Override
            public void actionPerformed(java.awt.event.ActionEvent e) {
                rotateSelectedNodes();
            }
        });
        // Esc — отмена перетаскивания ГРУППЫ гнёзд без применения (PLAN.md, задача
        // T3.3: "Esc отменяет"). Мышь может остаться зажатой ещё какое-то время —
        // mouseDragged/mouseReleased дальше молча ничего не делают, раз
        // draggingGroupNode уже null (см. их ветки "else if (draggingGroupNode != null)").
        im.put(javax.swing.KeyStroke.getKeyStroke(java.awt.event.KeyEvent.VK_ESCAPE, 0), "schema-cancel-group-drag");
        am.put("schema-cancel-group-drag", new javax.swing.AbstractAction() {
            @Override
            public void actionPerformed(java.awt.event.ActionEvent e) {
                cancelPlacement();
                if (draggingGroupNode != null) {
                    draggingGroupNode = null;
                    draggingGroupPort = null;
                    draggingGroupPressMp = null;
                    draggingGroupMoved = false;
                    draggingGroupPreviewSide = null;
                    draggingGroupPreviewOrder = null;
                    repaint();
                }
            }
        });
    }

    /** Ctrl+R / пункт меню «Повернуть по часовой» — на пустом выделении не делает
     *  ничего (нет узла, для которого была бы осмысленна ориентация). */
    void rotateSelectedNodes() {
        // Ориентация блока не существует в CLASSIC (docs/schema-ports-rework/
        // PLAN.md, задача T5.5) — Ctrl+R там ничего не делает, а не молча меняет
        // данные без видимого эффекта.
        if (classicMode() || selectedNodes.isEmpty()) {
            return;
        }
        model.rotateSchemaNodes(selectedNodes);
        onChanged.run();
        repaint();
    }

    /** Ctrl+C — глубокая копия выделенных узлов и связей строго между ними в
     *  статический буфер обмена схемы ({@link #clipboardNodes}). Комплектация
     *  карт/разъёмов входит в копию (см. {@link SchemaNode#copy()}). Модель не
     *  меняется. Если выделения нет — ничего не делает (буфер сохраняется). */
    public void copySelectedNodes() {
        if (selectedNodes.isEmpty()) {
            return;
        }
        clipboardNodes.clear();
        clipboardEdges.clear();
        clipboardPasteSequence = 0;
        Set<String> ids = new java.util.HashSet<>();
        for (SchemaNode n : selectedNodes) {
            clipboardNodes.add(n.copy());
            ids.add(n.getId());
        }
        for (SchemaEdge e : edges()) {
            if (ids.contains(e.getFromNodeId()) && ids.contains(e.getToNodeId())) {
                clipboardEdges.add(e.copy());
            }
        }
    }

    /** Ctrl+V — вставляет копии из буфера обмена схемы со смещением (см.
     *  {@link AppModel#pasteSchemaNodes}) и делает вставленные узлы новым
     *  выделением, чтобы их можно было сразу перетащить на место. Повторные
     *  вставки подряд смещаются каскадом. Пустой буфер — no-op. */
    public void pasteClipboardNodes() {
        if (clipboardNodes.isEmpty()) {
            return;
        }
        clipboardPasteSequence++;
        double off = PASTE_OFFSET * clipboardPasteSequence;
        List<SchemaNode> pasted = model.pasteSchemaNodes(mode, clipboardNodes, clipboardEdges, off, off);
        selectedNodes.clear();
        selectedNodes.addAll(pasted);
        selectSingleEdge(null);
        onChanged.run();
        repaint();
    }

    /** Id схемы (листа), для которой холст последний раз синхронизировался — см.
     *  {@link #syncWithCurrentSheet}. */
    private String shownSheetId;

    /**
     * Вызывается панелью-хозяином при каждом обновлении модели: если ТЕКУЩАЯ схема
     * режима сменилась (комбобокс «Схема:» в {@code ContextBar}, «＋», «⧉», удаление
     * схемы — запрос пользователя 2026-09-30, несколько схем на сцену), сбрасывает
     * выделение и незавершённое соединение. Без этого выделенные блоки прежней схемы
     * оставались бы в {@link #selectedNodes}: на экране их уже нет, но «Удалить
     * выбранное»/Delete удалило бы их по id из ДРУГОЙ схемы.
     */
    public void syncWithCurrentSheet() {
        com.vjstb.ledscheme.model.SchemaSheet cur = model.currentSchemaSheet(mode);
        String id = cur == null ? null : cur.getId();
        if (java.util.Objects.equals(id, shownSheetId)) {
            return;
        }
        shownSheetId = id;
        view.resetWorld(); // другой лист — границы мира заново по его содержимому
        revalidate();
        selectedNodes.clear();
        selectSingleEdge(null);
        connectPendingId = null;
        connectPendingPortId = null;
        connectPendingCabinetInstanceId = null;
        repaint();
    }

    public void setOnChanged(Runnable onChanged) {
        this.onChanged = onChanged != null ? onChanged : () -> { };
    }

    public void setOnScreenActivated(Consumer<Screen> listener) {
        this.onScreenActivated = listener;
    }

    public Interaction getInteraction() {
        return interaction;
    }

    public void setInteraction(Interaction interaction) {
        this.interaction = interaction;
        this.connectPendingId = null;
        this.connectPendingPortId = null;
        this.connectPendingCabinetInstanceId = null;
        repaint();
    }

    /** "Главный" выделенный узел — только когда выделен РОВНО один (иначе, при
     *  множественном выделении, null: нет однозначного "того самого" узла, см.
     *  {@link #getSelectedNodes()} для полного набора). */
    public SchemaNode getSelectedNode() {
        return selectedNodes.size() == 1 ? selectedNodes.iterator().next() : null;
    }

    /** Полный набор выделенных узлов (см. {@link #selectedNodes}) — неизменяемый
     *  снимок, пустой, если ничего не выделено. */
    public Set<SchemaNode> getSelectedNodes() {
        return java.util.Collections.unmodifiableSet(new LinkedHashSet<>(selectedNodes));
    }

    public SchemaEdge getSelectedEdge() {
        return selectedEdge;
    }

    /** Полный набор выделенных связей (см. {@link #selectedEdges}) — неизменяемый
     *  снимок, пустой, если ничего не выделено; всегда содержит {@link
     *  #getSelectedEdge()}, если тот не {@code null}. */
    public Set<SchemaEdge> getSelectedEdges() {
        return java.util.Collections.unmodifiableSet(new LinkedHashSet<>(selectedEdges));
    }

    /** Только для тестов — открывает {@link #toggleEdgeSelection} (Shift/Ctrl+клик
     *  по связи), без необходимости эмулировать реальное {@code MouseEvent}. */
    public void toggleEdgeSelectionForTest(SchemaEdge edge) {
        toggleEdgeSelection(edge);
    }

    /** Только для тестов — открывает {@link #selectSingleEdge}. */
    public void selectSingleEdgeForTest(SchemaEdge edge) {
        selectSingleEdge(edge);
    }

    /** Удаляет ВСЁ текущее выделение (узлы и/или связи) — при нескольких
     *  выделенных узлах/связях ОДНИМ действием отмены (см. {@code AppModel
     *  .deleteSchemaNodes}/{@code deleteSchemaEdges}), не по одному, иначе Ctrl+Z
     *  вернул бы только последний удалённый элемент. */
    public void deleteSelected() {
        if (selectedNodes.size() > 1) {
            model.deleteSchemaNodes(new ArrayList<>(selectedNodes));
            selectedNodes.clear();
            onChanged.run();
        } else if (!selectedNodes.isEmpty()) {
            model.deleteSchemaNode(selectedNodes.iterator().next());
            selectedNodes.clear();
            onChanged.run();
        } else if (selectedEdges.size() > 1) {
            model.deleteSchemaEdges(new ArrayList<>(selectedEdges));
            selectSingleEdge(null);
            onChanged.run();
        } else if (selectedEdge != null) {
            model.deleteSchemaEdge(selectedEdge);
            selectSingleEdge(null);
            onChanged.run();
        }
        repaint();
    }

    /** «Перетрассировать выделенные» (docs/schema-ports-rework/PLAN.md, задача T4.4/
     *  §2.6) — выделены связи (одна или несколько, см. {@link #selectedEdges}):
     *  перетрассировываются они все; выделены узлы (без выделенных связей): все
     *  связи ЭТОЙ схемы, у которых любой из выделенных узлов на любом конце; ничего
     *  не выделено — ничего не делает (по аналогии с {@link #deleteSelected}, но
     *  без «нечего перетрассировывать» диалога — кнопка просто бездействует, как и
     *  «Удалить выбранное» в этом случае). */
    public void rerouteSelected() {
        List<SchemaEdge> targets = new ArrayList<>();
        if (!selectedEdges.isEmpty()) {
            targets.addAll(selectedEdges);
        } else if (!selectedNodes.isEmpty()) {
            for (SchemaEdge e : edges()) {
                boolean touches = selectedNodes.stream()
                        .anyMatch(n -> n.getId().equals(e.getFromNodeId()) || n.getId().equals(e.getToNodeId()));
                if (touches) {
                    targets.add(e);
                }
            }
        }
        if (!targets.isEmpty()) {
            model.rerouteEdges(targets);
            onChanged.run();
            repaint();
        }
    }

    /** «Перетрассировать все» — все связи текущего режима схемы (сигнал/питание),
     *  независимо от выделения (см. {@link #rerouteSelected}). */
    public void rerouteAll() {
        List<SchemaEdge> targets = new ArrayList<>(edges());
        if (!targets.isEmpty()) {
            model.rerouteEdges(targets);
            onChanged.run();
            repaint();
        }
    }

    Screen screenById(String id) {
        return model.screenOrSurfaceById(model.getCurrentScene(), id);
    }

    List<SchemaNode> nodes() {
        return paintingNodes != null ? paintingNodes : model.schemaNodesForCurrentScene(mode);
    }

    List<SchemaEdge> edges() {
        return paintingEdges != null ? paintingEdges : model.schemaEdgesForCurrentScene(mode);
    }

    /** Завершает протяжку прямоугольника-«резинки» (см. {@link #rubberBandStart}) —
     *  добавляет к {@link #selectedNodes} все узлы, чей прямоугольник ПЕРЕСЕКАЕТСЯ
     *  с областью протяжки (не обязательно ЦЕЛИКОМ внутри — как в большинстве
     *  редакторов схем). Протяжка короче нескольких пикселей игнорируется — это
     *  был просто клик по пустому месту без реального намерения выделить область
     *  (выделение уже сброшено в mousePressed, если не был зажат Shift/Ctrl). */
    void finishRubberBandSelection() {
        double x1 = Math.min(rubberBandStart.x, rubberBandCurrent.x);
        double y1 = Math.min(rubberBandStart.y, rubberBandCurrent.y);
        double x2 = Math.max(rubberBandStart.x, rubberBandCurrent.x);
        double y2 = Math.max(rubberBandStart.y, rubberBandCurrent.y);
        if (x2 - x1 < 3 && y2 - y1 < 3) {
            return;
        }
        for (SchemaNode n : nodes()) {
            double nx1 = n.getX(), ny1 = n.getY();
            double nx2 = nx1 + n.getWidth(), ny2 = ny1 + n.getHeight();
            if (nx1 < x2 && nx2 > x1 && ny1 < y2 && ny2 > y1) {
                selectedNodes.add(n);
            }
        }
    }

    void paintPictogram(Graphics2D graphics, SchemaNode node) {
        SchemaPictograms.paint(graphics, node, selectedNodes.contains(node), style.selectedOutline, style.resizeHandle);
        if (node.getId().equals(connectPendingId)) {
            Graphics2D g = (Graphics2D) graphics.create();
            try {
                g.setColor(style.pendingOutline);
                g.setStroke(new BasicStroke(2.5f));
                g.drawRoundRect((int) node.getX(), (int) node.getY(), (int) node.getWidth(), (int) node.getHeight(), 10, 10);
            } finally { g.dispose(); }
        }
    }

    /** Экранная точка мыши → координата в модельном (немасштабированном)
     *  пространстве, где хранятся координаты узлов/точек излома — все хит-тесты и
     *  запись позиций работают в этом пространстве независимо от текущего scale. */
    Point toModel(Point screenPt) {
        return view.toModel(screenPt);
    }

    double[] snapPosition(SchemaNode moving, double candidateX, double candidateY) {
        return snapper.position(moving, candidateX, candidateY);
    }

    double[] snapResize(SchemaNode moving, double candidateW, double candidateH) {
        return snapper.resize(moving, candidateW, candidateH);
    }

    double[] snapWaypointPosition(SchemaEdge movingEdge, int movingIndex, double candidateX, double candidateY) {
        return snapper.waypoint(movingEdge, movingIndex, candidateX, candidateY);
    }

    /** Открывает {@link #snapWaypointPosition} тесту (аналогично {@code
     *  socketPositionForTest}) — приватность самого метода не нужна тесту, но
     *  ломать инкапсуляцию наружу нет смысла, у теста прямой доступ по пакету. */
    double[] snapWaypointPositionForTest(SchemaEdge movingEdge, int movingIndex,
                                          double candidateX, double candidateY) {
        return snapWaypointPosition(movingEdge, movingIndex, candidateX, candidateY);
    }

    SchemaNode nodeAt(Point p) {
        return hits.nodeAt(p);
    }

    SchemaNode resizeHandleAt(Point p) {
        return hits.resizeHandleAt(p);
    }

    SchemaNode nodeById(String id) {
        if (paintingNodeById != null) {
            return paintingNodeById.get(id);
        }
        for (SchemaNode n : nodes()) {
            if (n.getId().equals(id)) {
                return n;
            }
        }
        return null;
    }

    // Подписи связей — это «чипы» высотой ~20px (шрифт EDGE_FONT + отступы); при
    // старом шаге в 16px соседние чипы у одной пары узлов лежали внахлёст друг на
    // друга (расстояние между центрами меньше суммы их полувысот). 28px даёт зазор.
    static final double EDGE_OFFSET_STEP = 28;

    static double[] clipToBorder(SchemaNode node, double[] center, double[] toward) {
        return SchemaRouting.clipToBorder(node, center, toward);
    }

    List<double[]> routePoints(SchemaEdge edge) {
        if (!exporting && paintedRoutes != null && paintedRoutes.containsKey(edge)) {
            return paintedRoutes.get(edge);
        }
        return routing.routePoints(edge);
    }

    int[] edgeSlotForPaint(SchemaEdge edge) {
        return paintingEdgeSlots == null ? null : paintingEdgeSlots.get(edge);
    }

    static Map<SchemaEdge, List<double[]>> computeWireHops(
            List<SchemaEdge> es, Map<SchemaEdge, List<double[]>> routeCache) {
        return SchemaRouting.computeWireHops(es, routeCache);
    }

    static double[] midOfRoute(List<double[]> pts) {
        return SchemaRouting.midOfRoute(pts);
    }

    SchemaEdge edgeAt(Point p) {
        return hits.edgeAt(p);
    }

    WaypointHit waypointAt(Point p) {
        return hits.waypointAt(p);
    }

    /** Если {@code edge} сейчас {@link EdgeRouteMode#AUTO} — фиксирует ТЕКУЩИЙ
     *  посчитанный маршрут как обычные {@link com.vjstb.ledscheme.model.EdgeWaypoint}
     *  и переводит связь в {@link EdgeRouteMode#MANUAL} (PLAN.md §2.6: "перетаскивание
     *  излома или отрезка у AUTO-связи превращает её в MANUAL с текущим маршрутом в
     *  качестве изломов, одна запись отмены" — запись отмены даёт {@link
     *  AppModel#convertEdgeToManualWithRoute}). Вызывать РОВНО в момент начала
     *  перетаскивания (после {@link #waypointAt}/{@link #segmentAt} нашли, ЧТО тащить,
     *  но до первого чтения {@code edge.getWaypoints()} по индексу) — НЕ из mouseMoved/
     *  hover-проверки (там только читают {@link #waypointAt}/{@link #segmentAt}, не
     *  меняя модель, иначе наведение мышью на AUTO-связь незаметно конвертировало бы
     *  её и засоряло историю отмены). Для уже-MANUAL/STRAIGHT связи или связи без
     *  посчитанного авто-маршрута — не делает ничего. */
    void materializeAutoRouteIfNeeded(SchemaEdge edge) {
        if (edge.effectiveRouteMode() != EdgeRouteMode.AUTO) {
            return;
        }
        List<double[]> pts = routePoints(edge);
        if (pts == null || pts.size() < 3) {
            return;
        }
        List<EdgeWaypoint> wps = new ArrayList<>();
        for (int i = 1; i < pts.size() - 1; i++) {
            wps.add(new EdgeWaypoint(pts.get(i)[0], pts.get(i)[1]));
        }
        model.convertEdgeToManualWithRoute(edge, wps);
    }

    /** Режим «ортогональные связи» (docs/schema-ports-rework/PLAN.md, задача T4.4/
     *  §2.6, настройка {@code orthogonalEdgeEditing}, по умолчанию вкл.) — при
     *  перемещении узла {@code node} у ВСЕХ его {@link EdgeRouteMode#MANUAL}-связей
     *  с конкретным гнездом на этом конце сдвигает БЛИЖНИЙ (первый/последний) излом
     *  ПО ОДНОЙ ОСИ так, чтобы отрезок от него к пину остался перпендикулярен стороне
     *  пина — без этого при переносе блока вбок отрезок к сохранённому излому просто
     *  наклонялся бы. {@link EdgeRouteMode#AUTO}-связи тут не нужны — они и так
     *  пересчитываются с нуля на новую позицию узла при каждой отрисовке ({@link
     *  #routePoints}). Ничего не мутирует, кроме координат самого излома — как и
     *  сам перенос узла (см. вызывающий {@code mouseDragged}), фиксация в истории
     *  отмены произойдёт ОДНИМ действием при отпускании кнопки мыши ({@code
     *  AppModel#moveSchemaNode}/{@code moveSchemaNodes}, тот же приём, что и у
     *  перетаскивания излома, см. {@link #materializeAutoRouteIfNeeded}). */
    private void keepOrthogonalWaypointsForNode(SchemaNode node) {
        if (!settings.activeProfile().isOrthogonalEdgeEditing()) {
            return;
        }
        for (SchemaEdge edge : edges()) {
            if (edge.effectiveRouteMode() != EdgeRouteMode.MANUAL || edge.getWaypoints().isEmpty()) {
                continue;
            }
            if (node.getId().equals(edge.getFromNodeId())) {
                alignNearEndWaypoint(edge, node, edge.getFromPortId(), true);
            }
            if (node.getId().equals(edge.getToNodeId())) {
                alignNearEndWaypoint(edge, node, edge.getToPortId(), false);
            }
        }
    }

    /** Восстанавливает ручные точки маршрутов к состоянию в момент нажатия и
     *  переносит целую ломаную вместе с группой, если перемещаются ОБА её конца
     *  одинаково. Это сохраняет кропотливо расставленные пользователем изломы;
     *  когда движется только один конец, остаётся прежняя ортогональная подстройка
     *  ближайшей точки у соответствующего порта. */
    void adjustManualWaypointsForNodeDrag() {
        for (Map.Entry<SchemaEdge, List<double[]>> entry : dragStartWaypoints.entrySet()) {
            SchemaEdge edge = entry.getKey();
            List<EdgeWaypoint> waypoints = edge.getWaypoints();
            List<double[]> start = entry.getValue();
            for (int i = 0; i < waypoints.size(); i++) {
                waypoints.get(i).setX(start.get(i)[0]);
                waypoints.get(i).setY(start.get(i)[1]);
            }
            double[] fromDelta = dragDeltaFor(edge.getFromNodeId());
            double[] toDelta = dragDeltaFor(edge.getToNodeId());
            if (fromDelta != null && toDelta != null
                    && Math.abs(fromDelta[0] - toDelta[0]) < 1e-6
                    && Math.abs(fromDelta[1] - toDelta[1]) < 1e-6) {
                for (EdgeWaypoint waypoint : waypoints) {
                    waypoint.setX(waypoint.getX() + fromDelta[0]);
                    waypoint.setY(waypoint.getY() + fromDelta[1]);
                }
            } else if (settings.activeProfile().isOrthogonalEdgeEditing()) {
                SchemaNode from = nodeById(edge.getFromNodeId());
                SchemaNode to = nodeById(edge.getToNodeId());
                if (fromDelta != null && from != null) {
                    alignNearEndWaypoint(edge, from, edge.getFromPortId(), true);
                }
                if (toDelta != null && to != null) {
                    alignNearEndWaypoint(edge, to, edge.getToPortId(), false);
                }
            }
        }
    }

    private double[] dragDeltaFor(String nodeId) {
        SchemaNode node = nodeById(nodeId);
        double[] start = node != null ? dragStartPositions.get(node) : null;
        return start != null ? new double[]{node.getX() - start[0], node.getY() - start[1]} : null;
    }

    void captureDragStartWaypoints() {
        dragStartWaypoints.clear();
        for (SchemaEdge edge : edges()) {
            if (edge.effectiveRouteMode() != EdgeRouteMode.MANUAL || edge.getWaypoints().isEmpty()) {
                continue;
            }
            List<double[]> copy = new ArrayList<>();
            for (EdgeWaypoint waypoint : edge.getWaypoints()) {
                copy.add(new double[]{waypoint.getX(), waypoint.getY()});
            }
            dragStartWaypoints.put(edge, copy);
        }
    }

    private void alignNearEndWaypoint(SchemaEdge edge, SchemaNode node, String portId, boolean nearStart) {
        var pin = pinFor(node, portId, edge);
        if (pin == null) {
            return;
        }
        double pinX = node.getX() + pin.x(), pinY = node.getY() + pin.y();
        List<EdgeWaypoint> wps = edge.getWaypoints();
        EdgeWaypoint w = nearStart ? wps.get(0) : wps.get(wps.size() - 1);
        if (pin.side() == NodeSide.LEFT || pin.side() == NodeSide.RIGHT) {
            w.setY(pinY);
        } else {
            w.setX(pinX);
        }
    }

    /** Отрезок любой из ВЫДЕЛЕННЫХ связей под точкой (главная — первой): раньше искался только у главной, и нажатие на
     *  другую выделенную линию сбрасывало многовыделение до одной (To-Do v3.0, п. 22). */
    SegmentHit segmentAmongSelected(Point p) {
        SegmentHit hit = hits.segmentAt(p);
        if (hit != null) {
            return hit;
        }
        for (SchemaEdge e : selectedEdges) {
            if (e != selectedEdge && (hit = hits.segmentAt(p, e)) != null) {
                return hit;
            }
        }
        return null;
    }

    /** Остальные выделенные связи, тянущиеся вместе с главной за один отрезок: связь, её индексы изломов и исходные
     *  координаты (для отката при записи и для расчёта сдвига). */
    record SegmentGroupMember(SchemaEdge edge, int wpA, int wpB, double[] startA, double[] startB) { }

    java.util.List<SegmentGroupMember> draggingSegmentGroup = new ArrayList<>();
    /** Исходные ломаные всех тянущихся связей (глубокие копии) — снимок отмены берётся «до». */
    java.util.Map<SchemaEdge, List<com.vjstb.ledscheme.model.EdgeWaypoint>> draggingSegmentOriginals = new java.util.LinkedHashMap<>();

    SegmentHit segmentAt(Point p) {
        return hits.segmentAt(p);
    }

    /** Добавляет новую точку излома в связь на месте клика — вставляется в список
     *  ровно на позицию отрезка ломаной, к которому клик ближе всего, чтобы новая
     *  точка встала в правильное место маршрута, а не всегда в конец списка. */
    void insertWaypoint(SchemaEdge edge, Point p) {
        List<double[]> pts = routePoints(edge);
        if (pts == null) {
            return;
        }
        int insertAt = 0;
        double best = Double.MAX_VALUE;
        for (int i = 0; i < pts.size() - 1; i++) {
            double d = distanceToSegment(p.x, p.y, pts.get(i)[0], pts.get(i)[1], pts.get(i + 1)[0], pts.get(i + 1)[1]);
            if (d < best) {
                best = d;
                insertAt = i;
            }
        }
        List<com.vjstb.ledscheme.model.EdgeWaypoint> newWps = new ArrayList<>();
        for (com.vjstb.ledscheme.model.EdgeWaypoint w : edge.getWaypoints()) {
            newWps.add(w.copy());
        }
        newWps.add(insertAt, new com.vjstb.ledscheme.model.EdgeWaypoint(p.x, p.y));
        model.setSchemaEdgeWaypoints(edge, newWps);
        selectSingleEdge(edge);
        selectedNodes.clear();
        onChanged.run();
        repaint();
    }

    static final Font EDGE_FONT = new Font(Font.SANS_SERIF, Font.PLAIN, 10);

    /** Шрифт подписи ЭТОЙ связи — {@link EDGE_FONT}, изменённый на {@link
     *  SchemaEdge#getFontSize()}, если размер задан вручную через контекстное меню
     *  линии («Размер шрифта…»), иначе на умолчание схемы для линий («Шрифт схемы…»,
     *  запрос 2026-09-30, пункт 1), иначе стандартный {@link #EDGE_FONT} как раньше.
     *  Разрешение — единое, {@link AppModel#schemaEdgeFontSizeOverride}. */
    Font edgeFont(SchemaEdge edge) {
        Integer size = model.schemaEdgeFontSizeOverride(edge);
        return size != null ? EDGE_FONT.deriveFont((float) size) : EDGE_FONT;
    }

    /** Границы кликабельного «чипа» подписи связи (на середине ЛОМАНОЙ линии, не
     *  просто между началом и концом) — используются и при отрисовке, и при
     *  хит-тесте клика, чтобы не разъезжались. */
    java.awt.Rectangle labelChipBounds(SchemaEdge edge) {
        List<double[]> pts = routePoints(edge);
        if (pts == null) {
            return null;
        }
        double[] mid = midOfRoute(pts);
        // Смещение, заданное перетаскиванием чипа (Task #3) — 0,0 по умолчанию,
        // т.е. поведение не меняется для всех связей, у которых чип не двигали.
        int mx = (int) (mid[0] + edge.getLabelDx());
        int my = (int) (mid[1] + edge.getLabelDy());
        String display = edge.displayLabel();
        boolean hasLabel = display != null && !display.isEmpty();
        String text = hasLabel ? display : UiText.get("blockDiagram", "label.add");
        java.awt.FontMetrics fm = getFontMetrics(edgeFont(edge));
        int w = fm.stringWidth(text) + 14;
        int h = fm.getHeight() + 6;
        return new java.awt.Rectangle(mx - w / 2, my - h / 2, w, h);
    }

    /** Показывать ли ПУСТОЙ чип-приглашение «+ подпись» для связи без назначенной
     *  подписи (docs/schema-ports-rework/PLAN.md, задача T4.5, D14) — да, если это
     *  живой холст (не {@link #exporting}) И связь либо выделена, либо под курсором.
     *  Связь с УЖЕ назначенной подписью сюда не попадает вовсе — её чип решается
     *  отдельно в цикле отрисовки (видна всегда, это содержимое схемы). */
    private boolean shouldShowEmptyLabelChip(SchemaEdge edge, boolean selected) {
        return !exporting && (selected || edge == hoveredEdge);
    }

    SchemaEdge edgeLabelChipAt(Point p) {
        for (SchemaEdge edge : edges()) {
            if (suppressedByBundleLabel(edge)) {
                continue;
            }
            java.awt.Rectangle r = labelChipBounds(edge);
            if (r != null && r.contains(p)) {
                return edge;
            }
        }
        return null;
    }

    /** Чип общей подписи шины под курсором — см. {@link #bundleChipHits},
     *  заполняется на КАЖДОЙ отрисовке в {@link #drawEdgeBundleMarkers}. */
    BundleChipHit bundleChipAt(Point p) {
        for (BundleChipHit hit : bundleChipHits) {
            if (hit.rect().contains(p)) {
                return hit;
            }
        }
        return null;
    }

    void editEdgeLabel(SchemaEdge edge) {
        CardPort fromPort = findPort(edge.getFromNodeId(), edge.getFromPortId());
        CardPort toPort = findPort(edge.getToNodeId(), edge.getToPortId());
        String lockedType = null;
        Integer maxCount = null;
        // Ограничение — минимум из ДВУХ концов связи: гнездо на одном узле может
        // иметь больше свободных разъёмов, чем гнездо на другом (например, щит на
        // 4×CEE32A, но у конкретной проходной всего один физический ввод 32А —
        // тогда лимит для ЭТОЙ связи правомерно 1, даже если у щита ещё есть
        // свободные разъёмы для ДРУГИХ проходных). Показываем, КАКОЙ именно узел
        // сейчас определяет предел — иначе кажется багом, когда лимит меньше
        // ожидаемого числа на противоположном конце (см. Task #70).
        String maxCountReason = null;
        if (fromPort != null) {
            lockedType = fromPort.getConnectorType();
            int remaining = fromPort.getCount() - usedCount(edge.getFromPortId(), edge);
            maxCount = Math.max(1, remaining);
            maxCountReason = limitReason(edge.getFromNodeId(), fromPort, remaining);
        }
        if (toPort != null) {
            if (lockedType == null) {
                lockedType = toPort.getConnectorType();
            }
            int remaining = toPort.getCount() - usedCount(edge.getToPortId(), edge);
            int toMax = Math.max(1, remaining);
            if (maxCount == null || toMax < maxCount) {
                maxCount = toMax;
                maxCountReason = limitReason(edge.getToNodeId(), toPort, remaining);
            }
        }
        // Узел-ссылка на реальный экран не имеет гнёзд (CardPort) вовсе — раньше
        // связи, ведущие к экрану, вообще не проверялись на лимит числа линий (для
        // сигнала — совсем никак, для питания — см. screenChainCapacity). "N
        // вводных"/"N цепочек" экрана — это фактическое число независимых линий
        // (силовых цепочек, либо цепочек сигнала СЧИТАЯ backup — см.
        // screenChainCapacity), уже расключённых на кабинетах экрана, а значит и
        // максимум того, сколько отдельных линий схема вправе подвести к этому
        // экрану суммарно от всех источников (см. также screenUsedCount ниже).
        for (String nodeId : new String[]{edge.getFromNodeId(), edge.getToNodeId()}) {
            SchemaNode node = nodeById(nodeId);
            Integer capacity = node != null ? screenChainCapacity(node) : null;
            if (capacity == null) {
                continue;
            }
            int used = screenUsedCount(nodeId, edge);
            int rem = Math.max(1, capacity - used);
            if (maxCount == null || rem < maxCount) {
                maxCount = rem;
                String unit = mode == SchemaMode.POWER ? UiText.get("blockDiagram", "sockets.feeds") : UiText.get("blockDiagram", "sockets.chains");
                maxCountReason = UiText.get("blockDiagram", "sockets.free", node.getLabel(), Math.max(0, capacity - used), capacity, unit);
            }
        }
        // Гнездо распределения промаркировано только "голым" номиналом кабеля (см.
        // PowerConnectorsConfigDialog) без адаптера — WireLabelDialog сам предложит
        // и голый номинал, и переходник(и) под тип разъёма кабинета экрана на другом
        // конце связи (см. connectorHints/lockedOptionsFor), а не молча подменит
        // значение без права выбора.
        Set<PowerConnectorType> hints = connectorHintsFor(edge);
        // INDIVIDUAL-режим (Task #2/v1.6): каждая точка-гнездо — отдельный физический
        // разъём, поэтому «сколько кабелей» перестаёт быть выбором инженера — всегда 1
        // (см. WireLabelDialog(..., forceSingleCable)). Проверяем именно эту связь, а не
        // узел целиком — связь без привязки к гнезду (fromPortId/toPortId оба null)
        // продолжает работать как обычная связь узел-узел, режим на неё не влияет.
        boolean forceSingleCable = settings.activeProfile().getConnectorDisplayMode(mode) == ConnectorDisplayMode.INDIVIDUAL
                && (edge.getFromPortId() != null || edge.getToPortId() != null);
        WireLabelDialog dlg = new WireLabelDialog(SwingUtilities.getWindowAncestor(this), model, settings, mode, edge,
                hints, lockedType, maxCount, maxCountReason, settings.activeProfile().isFoolProofWiringEnabled(),
                forceSingleCable);
        dlg.setVisible(true);
        if (!dlg.isConfirmed()) {
            return;
        }
        if (dlg.isClearRequested()) {
            model.updateSchemaEdgeLabel(edge, null);
        } else {
            try {
                model.updateSchemaEdgeWire(edge, dlg.getCount(), dlg.getWireType(), dlg.getLengthM());
            } catch (RuntimeException ex) {
                JOptionPane.showMessageDialog(dialogOwner(), ex.getMessage(), UiText.get("blockDiagram", "error"), JOptionPane.ERROR_MESSAGE);
                return;
            }
        }
        onChanged.run();
        repaint();
    }

    /** Меню чипа шины по ПКМ — «Подпись шины…» (только когда кабели пучка ещё не
     *  разошлись типом, см. {@link BundleChipHit#editable()}/{@link
     *  #bundleLabelEditable}) и «Размер шрифта…» (ВСЕГДА — ортогонален типу
     *  кабеля, запрос пользователя 2026-09-30: "для плашки шины недоступно
     *  изменение высоты шрифта"). Пишет в {@link
     *  com.vjstb.ledscheme.service.AppModel#setSchemaEdgesFontSize} сразу на ВСЕ
     *  связи пучка, одна запись отмены — тот же приём, что {@link
     *  #updateSchemaEdgesWireShared}. */
    void showBundleChipMenu(BundleChipHit hit, int x, int y) {
        JPopupMenu menu = new JPopupMenu();
        if (hit.merged()) {
            if (hit.editable()) {
                javax.swing.JMenuItem label = new javax.swing.JMenuItem(UiText.get("blockDiagram", "bus.label"));
                label.addActionListener(ev -> editBundleLabel(hit));
                menu.add(label);
            }
            javax.swing.JMenuItem split = new javax.swing.JMenuItem(UiText.get("blockDiagram", "bus.split"));
            split.addActionListener(ev -> {
                model.setSchemaBusMerged(hit.node(), hit.portId(), false);
                onChanged.run();
                repaint();
            });
            menu.add(split);
            if (hit.node().getBusLabelOffsets().containsKey(hit.portId())) {
                javax.swing.JMenuItem reset = new javax.swing.JMenuItem(UiText.get("blockDiagram", "bus.resetLabel"));
                reset.addActionListener(ev -> {
                    model.setSchemaBusLabelOffset(hit.node(), hit.portId(), 0, 0);
                    onChanged.run();
                    repaint();
                });
                menu.add(reset);
            }
        } else {
            javax.swing.JMenuItem merge = new javax.swing.JMenuItem(UiText.get("blockDiagram", "bus.merge"));
            boolean canMerge = bundleLabelEditable(hit.edges());
            merge.setEnabled(canMerge);
            merge.setToolTipText(canMerge
                    ? UiText.get("blockDiagram", "bus.mergeTip")
                    : UiText.get("blockDiagram", "bus.differentTypes"));
            merge.addActionListener(ev -> {
                model.setSchemaBusMerged(hit.node(), hit.portId(), true);
                onChanged.run();
                repaint();
            });
            menu.add(merge);
        }
        javax.swing.JMenuItem fontSizeItem = new javax.swing.JMenuItem(UiText.get("blockDiagram", "font.size"));
        fontSizeItem.addActionListener(ev -> promptFontSize(UiText.get("blockDiagram", "font.bus"),
                sharedFontSize(hit.edges()), schemeEdgeFontSize(), size -> {
                    model.setSchemaEdgesFontSize(hit.edges(), size);
                    onChanged.run();
                    repaint();
                }));
        menu.add(fontSizeItem);
        menu.show(this, x, y);
    }

    /** Диалог общей подписи ШИНЫ — тип+метраж один раз на ВСЕ связи пучка сразу
     *  (запрос пользователя 2026-09-30: "если кабели в шине одинаковые — подпишет
     *  1 раз"). Сознательно проще {@link WireLabelDialog} (тот привязан к ОДНОЙ
     *  связи — гнёзда/лимиты/переходники другого конца считаются per-edge, а у
     *  каждой связи пучка СВОЙ второй конец, единого смысла для них нет) — только
     *  тип и метраж; число линий КАЖДОЙ связи не спрашивается здесь вовсе (см.
     *  {@link com.vjstb.ledscheme.service.AppModel#updateSchemaEdgesWireShared} —
     *  показанное на чипе "N×Тип" это сумма, а не отдельно вводимое поле). Список
     *  типов в выпадающем списке — те же ДВЕ библиотеки, что и в {@link
     *  WireLabelDialog} без намёков на разъём (каталог длин + переходники) —
     *  сузить до конкретного разъёма кабинета тут нельзя (у разных связей пучка
     *  разные вторые концы), поэтому список не фильтруется, только предлагается
     *  (комбобокс остаётся редактируемым — запрос пользователя 2026-09-30: "нет
     *  дропдауна с доступными типами кабеля"). */
    void editBundleLabel(BundleChipHit hit) {
        String sharedType = sharedWireType(hit.edges());
        Double sharedLength = null;
        boolean lengthConsistent = true;
        for (SchemaEdge e : hit.edges()) {
            Double len = e.getLengthM();
            if (sharedLength == null) {
                sharedLength = len;
            } else if (len == null || Math.abs(len - sharedLength) > 1e-6) {
                lengthConsistent = false;
            }
        }
        java.util.LinkedHashSet<String> presets = new java.util.LinkedHashSet<>();
        for (com.vjstb.ledscheme.model.CableLengthProfile p : model.cableLengthProfilesForMode(mode)) {
            presets.add(p.getName());
        }
        for (com.vjstb.ledscheme.model.CableType t : model.cableTypesForMode(mode)) {
            presets.add(t.getLabel());
        }
        javax.swing.JComboBox<String> typeCombo = new javax.swing.JComboBox<>(presets.toArray(new String[0]));
        typeCombo.setEditable(true);
        if (sharedType != null) {
            typeCombo.getEditor().setItem(sharedType);
        }
        javax.swing.JTextField lengthField = new javax.swing.JTextField(
                lengthConsistent && sharedLength != null ? UiKit.fmt(sharedLength) : "", 8);
        JPanel panel = new JPanel(new java.awt.GridLayout(0, 2, 8, 6));
        panel.setBorder(javax.swing.BorderFactory.createEmptyBorder(6, 0, 6, 0));
        panel.add(new javax.swing.JLabel(UiText.get("blockDiagram", "bus.type", hit.edges().size())));
        panel.add(typeCombo);
        panel.add(new javax.swing.JLabel(UiText.get("blockDiagram", "bus.length")));
        panel.add(lengthField);
        Object[] options = {UiText.get("blockDiagram", "save"), UiText.get("blockDiagram", "label.clear"), UiText.get("blockDiagram", "cancel")};
        int result = JOptionPane.showOptionDialog(dialogOwner(), panel, UiText.get("blockDiagram", "bus.title"),
                JOptionPane.YES_NO_CANCEL_OPTION, JOptionPane.PLAIN_MESSAGE, null, options, options[0]);
        if (result == 1) {
            model.clearSchemaEdgesWireShared(hit.edges());
            onChanged.run();
            repaint();
            return;
        }
        if (result != 0) {
            return;
        }
        String type = String.valueOf(typeCombo.getEditor().getItem()).trim();
        if (type.isEmpty()) {
            JOptionPane.showMessageDialog(dialogOwner(), UiText.get("blockDiagram", "type.required"), UiText.get("blockDiagram", "validation"), JOptionPane.WARNING_MESSAGE);
            return;
        }
        Double length = MathExpr.tryEval(lengthField.getText());
        try {
            model.updateSchemaEdgesWireShared(hit.edges(), type, length);
        } catch (RuntimeException ex) {
            JOptionPane.showMessageDialog(dialogOwner(), ex.getMessage(), UiText.get("blockDiagram", "error"), JOptionPane.ERROR_MESSAGE);
            return;
        }
        onChanged.run();
        repaint();
    }

    /** Если связь ведёт к узлу-ссылке на реальный экран — типы разъёма питания
     *  кабинетов ЭТОГО экрана (сужает/подбирает список доступных кабелей в
     *  WireLabelDialog: ввод в кабинет — это адаптер вида CEE16A→TrueCON или
     *  CEE16A→PowerCon, а не сам разъём кабинета напрямую). Возвращает МНОЖЕСТВО,
     *  а не одно значение — экран может смешивать несколько типов кабинетов
     *  (переопределение типа по ячейке, см. Task #28), тогда список кабелей должен
     *  предложить варианты под ВСЕ реально присутствующие типы, а не молча выбрать
     *  только первый попавшийся (что могло бы подсунуть неверный тип адаптера для
     *  части кабинетов экрана). Для питания единственная связь узла-экрана
     *  трактуется как ввод в кабинет, поэтому оба конца проверяются одинаково —
     *  какой из них экран, не важно. */
    private Set<PowerConnectorType> connectorHintsFor(SchemaEdge edge) {
        if (mode != SchemaMode.POWER) {
            return Set.of();
        }
        for (String nodeId : new String[]{edge.getFromNodeId(), edge.getToNodeId()}) {
            SchemaNode n = nodeById(nodeId);
            if (n == null || n.getType() != SchemaNodeType.SCREEN || n.getScreenRefId() == null) {
                continue;
            }
            Screen scr = screenById(n.getScreenRefId());
            if (scr == null) {
                continue;
            }
            CabinetType defaultType = model.typeOf(scr);
            Set<PowerConnectorType> types = new LinkedHashSet<>();
            for (CabinetInstance c : scr.getCabinets()) {
                if (c.isHidden()) {
                    continue;
                }
                CabinetType effective = ScreenLogic.effectiveType(c, defaultType, model.getWorkspace());
                if (effective != null) {
                    types.add(effective.getPowerConnectorType());
                }
            }
            if (!types.isEmpty()) {
                return types;
            }
        }
        return Set.of();
    }

    /** Для узла-ссылки на экран (SchemaNodeType.SCREEN) — сколько всего независимых
     *  линий (питания или сигнала, смотря по текущему режиму схемы) может физически
     *  прийти в этот узел: то же число, что фактически расключено на кабинетах
     *  экрана в «Расключение экрана» — для питания это силовые цепочки, для
     *  сигнала — цепочки контроллера, ОСНОВНЫЕ и РЕЗЕРВНЫЕ вместе (backup-цепочка —
     *  такая же реальная линия коммутации, ограничивающая число входов экрана, как
     *  и основная — раньше связь схемы сигнала, ведущая к экрану, вообще не
     *  проверялась на этот лимит). null — понятие неприменимо (не экран, экран не
     *  найден). */
    private Integer screenChainCapacity(SchemaNode node) {
        if (node.getType() != SchemaNodeType.SCREEN || node.getScreenRefId() == null) {
            return null;
        }
        Screen scr = screenById(node.getScreenRefId());
        if (scr == null) {
            return null;
        }
        return switch (mode) {
            case POWER -> model.powerChainsTouchingScreen(scr).size();
            case SIGNAL -> {
                // Резервный ПОРТ (chain.getBackupPortNumber()) — это loop-through на
                // том же ряду кабинетов основной цепочки, а не отдельный объект
                // SignalChain (в отличие от отдельной backup-цепочки, которая уже
                // считается сама по себе) — физически это ВТОРОЙ кабель до экрана,
                // который .size() ниже не видит вообще. Раньше это означало, что
                // экран с одной цепочкой + резервным портом на ней показывал
                // ёмкость "1", хотя по факту уже разведено 2 отдельных кабеля.
                List<SignalChain> chains = model.signalChainsTouchingScreen(scr);
                int backupPorts = 0;
                for (SignalChain c : chains) {
                    if (c.getBackupPortNumber() != null) {
                        backupPorts++;
                    }
                }
                yield chains.size() + backupPorts;
            }
        };
    }

    /** Сколько линий уже подведено к узлу-экрану ДРУГИМИ связями схемы (кроме
     *  exclude) — суммарно от всех источников, а не по одному конкретному гнезду,
     *  т.к. у узла-экрана нет отдельных гнёзд (см. screenChainCapacity). */
    private int screenUsedCount(String nodeId, SchemaEdge exclude) {
        int used = 0;
        for (SchemaEdge e2 : edges()) {
            if (e2 == exclude) {
                continue;
            }
            if (nodeId.equals(e2.getFromNodeId()) || nodeId.equals(e2.getToNodeId())) {
                used += e2.getWireCount() != null ? e2.getWireCount() : 1;
            }
        }
        return used;
    }

    /** Находит гнездо (карта или разъём питания) узла по id порта — используется
     *  для автоопределения типа кабеля и ограничения числа линий по факту
     *  доступных разъёмов группы (см. Task #60). */
    CardPort findPort(String nodeId, String portId) {
        if (nodeId == null || portId == null) {
            return null;
        }
        SchemaNode n = nodeById(nodeId);
        if (n == null) {
            return null;
        }
        for (SchemaCard c : n.getCards()) {
            for (CardPort p : c.getPorts()) {
                if (p.getId().equals(portId)) {
                    return p;
                }
            }
        }
        for (CardPort p : n.getPowerConnectors()) {
            if (p.getId().equals(portId)) {
                return p;
            }
        }
        return null;
    }

    /** Человекочитаемая причина лимита — какой узел и сколько разъёмов у него
     *  свободно из скольки всего (см. Task #70). */
    private String limitReason(String nodeId, CardPort port, int remaining) {
        SchemaNode n = nodeById(nodeId);
        String name = n != null ? n.getLabel() : "?";
        return UiText.get("blockDiagram", "socket.available", name, Math.max(0, remaining), port.getCount());
    }

    /** Сколько линий уже занято на этом гнезде другими связями (кроме exclude) —
     *  см. {@link com.vjstb.ledscheme.service.schemalayout.SchemaUsage#usedCount}
     *  (перенесено туда в задаче T2.3, здесь только тонкая обёртка над {@link
     *  #edges()}, docs/schema-ports-rework/PLAN.md). */
    int usedCount(String portId, SchemaEdge exclude) {
        return com.vjstb.ledscheme.service.schemalayout.SchemaUsage.usedCount(edges(), portId, exclude);
    }

    /** Проверка при создании НОВОЙ связи через гнёзда: нельзя подключить кабель,
     *  если на одном из гнёзд уже заняты все разъёмы группы (например, в проходной
     *  с 6×CEE16 на выход нельзя завести седьмой кабель). */
    String capacityError(CardPort fromPort, String fromPortId, CardPort toPort, String toPortId) {
        if (fromPort != null && fromPort.getCount() - usedCount(fromPortId, null) <= 0) {
            return UiText.get("blockDiagram", "socket.full", fromPort.getConnectorType(), fromPort.getCount());
        }
        if (toPort != null && toPort.getCount() - usedCount(toPortId, null) <= 0) {
            return UiText.get("blockDiagram", "socket.full", toPort.getConnectorType(), toPort.getCount());
        }
        return null;
    }

    /** "Защита от дурака" (см. Personalization) — при создании НОВОЙ связи через
     *  гнёзда запрещает соединять ВХОД со ВХОДОМ или ВЫХОД с ВЫХОДОМ, если у обоих
     *  гнёзд направление вообще определено (сравнение по {@link CardPort#getDirection()}).
     *  Двунаправленное гнездо ({@link PortDirection#IN_OUT} — например, SDI loop-through)
     *  совместимо с чем угодно (может сыграть роль недостающей стороны), поэтому
     *  запрет срабатывает, только если ОБА гнезда СТРОГО одного однонаправленного
     *  направления. Ничего не проверяет, если настройка выключена или хотя бы одно
     *  из гнёзд не найдено (обычная связь узел-узел без привязки к конкретному гнезду).
     *  <p>Роль {@link InterfaceRole#NETWORK} (docs/schema-ports-rework/PLAN.md, D11/
     *  T3.4) отключает проверку направления вовсе, даже если оба гнезда СТРОГО
     *  однонаправленные: сетевое оборудование в общей схеме — это конечные блоки
     *  (свитчи, серверы), а не полноценная топология сети с известным направлением
     *  трафика по каждому порту, поэтому "вход"/"выход" здесь не несёт смысла,
     *  который бы стоило защищать (см. DIALOG.md, "Свитчи"). Роль читается из уже
     *  посчитанной раскладки узла ({@link #nodeLayout}), а не напрямую с {@link
     *  CardPort#getRole()} — иначе не сработало бы на гнёздах, получивших роль
     *  NETWORK через библиотеку/эвристику (см. {@link
     *  com.vjstb.ledscheme.service.schemalayout.PortRoleResolver}), а не явным
     *  переопределением на самом гнезде (типичный случай — Ethernet у медиасервера
     *  вроде Disguise D3). */
    String directionError(SchemaNode fromNode, CardPort fromPort, SchemaNode toNode, CardPort toPort) {
        if (!settings.activeProfile().isFoolProofWiringEnabled() || fromPort == null || toPort == null) {
            return null;
        }
        if (roleOf(fromNode, fromPort) == InterfaceRole.NETWORK || roleOf(toNode, toPort) == InterfaceRole.NETWORK) {
            return null;
        }
        PortDirection fd = fromPort.getDirection();
        PortDirection td = toPort.getDirection();
        boolean bothIn = fd == PortDirection.IN && td == PortDirection.IN;
        boolean bothOut = fd == PortDirection.OUT && td == PortDirection.OUT;
        if (bothIn || bothOut) {
            String dir = bothIn ? UiText.get("blockDiagram", "socket.inputs") : UiText.get("blockDiagram", "socket.outputs");
            return UiText.get("blockDiagram", "socket.direction", dir);
        }
        return null;
    }

    /** Открывает {@link #directionError} тесту (аналогично {@code
     *  snapWaypointPositionForTest}) — "защита от дурака" не завязана на реальные
     *  мышиные события, чистая функция от узлов/гнёзд. */
    String directionErrorForTest(SchemaNode fromNode, CardPort fromPort, SchemaNode toNode, CardPort toPort) {
        return directionError(fromNode, fromPort, toNode, toPort);
    }

    /** Роль гнезда КАК ОНА ПОСЧИТАНА раскладкой узла (см. {@link #nodeLayout}) — то
     *  же значение, что определяет сторону рамки и (см. {@link #edgeDefaultColor})
     *  цвет линии. {@code null}, если узел/гнездо не найдены в текущей раскладке. */
    InterfaceRole roleOf(SchemaNode node, CardPort port) {
        if (node == null || port == null) {
            return null;
        }
        for (var pin : nodeLayout(node).pins()) {
            if (pin.port().getId().equals(port.getId())) {
                return pin.role();
            }
        }
        return null;
    }

    /** Оптическая ли связь: разъём гнезда-источника или приёмника — Fiber/оптика/Optical, либо в названии типа кабеля есть
     *  «оптик»/«fiber»/«optic». */
    boolean isOpticalEdge(SchemaEdge edge) {
        String wire = edge.getWireType();
        if (wire != null && wire.toLowerCase(java.util.Locale.ROOT).matches(".*(оптик|fiber|optic).*")) {
            return true;
        }
        for (CardPort port : new CardPort[]{findPort(edge.getFromNodeId(), edge.getFromPortId()),
                findPort(edge.getToNodeId(), edge.getToPortId())}) {
            String ct = port != null ? port.getConnectorType() : null;
            if (ct != null && ct.toLowerCase(java.util.Locale.ROOT).matches(".*(fiber|optical|оптик|opticalcon).*")) {
                return true;
            }
        }
        return false;
    }

    private static Color mixColors(Color a, Color b, double t) {
        return new Color((int) Math.round(a.getRed() * (1 - t) + b.getRed() * t),
                (int) Math.round(a.getGreen() * (1 - t) + b.getGreen() * t),
                (int) Math.round(a.getBlue() * (1 - t) + b.getBlue() * t));
    }

    /** Стеклянный штрих оптической линии (запрос 2026-11-16): слои поверх друг друга по одному и тому же пути. Тёмный
     *  контур обязателен — на светлом фоне и в ч/б печати светлая сердцевина без него теряется. */
    private void drawOpticalLine(Graphics2D g2, java.awt.Shape path, Color c,
                                 com.vjstb.ledscheme.settings.OpticalLineStyle os, boolean dashed) {
        java.awt.Stroke old = g2.getStroke();
        Color bg = style.background;
        boolean darkBg = (bg.getRed() * 299 + bg.getGreen() * 587 + bg.getBlue() * 114) / 1000 < 128;
        float[] dash = dashed ? new float[]{7, 5} : null;
        if (os == com.vjstb.ledscheme.settings.OpticalLineStyle.TUBE) {
            g2.setColor(darkBg ? mixColors(c, Color.WHITE, 0.55) : mixColors(c, Color.BLACK, 0.45));
            g2.setStroke(opticalStroke(7f, dash));
            g2.draw(path);
            g2.setColor(darkBg ? mixColors(c, Color.BLACK, 0.8) : mixColors(c, Color.WHITE, 0.88));
            g2.setStroke(opticalStroke(4.6f, dash));
            g2.draw(path);
            g2.setColor(darkBg ? mixColors(c, Color.WHITE, 0.3) : c);
            g2.setStroke(opticalStroke(1.8f, dash));
            g2.draw(path);
        } else {
            g2.setColor(mixColors(c, Color.BLACK, 0.6));
            g2.setStroke(opticalStroke(6f, dash));
            g2.draw(path);
            g2.setColor(mixColors(c, Color.WHITE, 0.45));
            g2.setStroke(opticalStroke(3.4f, dash));
            g2.draw(path);
            g2.setColor(new Color(255, 255, 255, 230));
            g2.setStroke(new BasicStroke(1.2f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND, 0, new float[]{12, 16}, 0));
            g2.draw(path);
        }
        g2.setStroke(old);
    }

    private static BasicStroke opticalStroke(float w, float[] dash) {
        return dash == null ? new BasicStroke(w, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND)
                : new BasicStroke(w, BasicStroke.CAP_BUTT, BasicStroke.JOIN_ROUND, 0, dash, 0);
    }

    /** Цвет связи БЕЗ пользовательского {@code edge.getColor()} (docs/schema-ports-
     *  rework/PLAN.md, D9/§2.6, задача T4.4): для сигнала — цвет РОЛИ гнезда-
     *  источника ({@link SchemaStyle#roleLineColor}), для питания — цвет НОМИНАЛА
     *  разъёма-источника ({@link SchemaStyle#powerNominalLineColor}); если источник —
     *  обычный узел без конкретного гнезда (нет `fromPortId`, коммутация через гнёзда
     *  выключена) или для этой роли/номинала в активном пресете цвета нет —
     *  {@link SchemaStyle#defaultEdgeColor}, как и раньше у ЛЮБОЙ связи без своего
     *  цвета. Источник (не приёмник) — связь визуально "начинается" от него, поэтому
     *  его роль интуитивно и определяет цвет линии, как её тип сигнала/питания. */
    Color edgeDefaultColor(SchemaEdge edge) {
        // цвет по ТИПУ кабеля (таблица «Цвета кабелей») — выше цвета роли/номинала, ниже собственного цвета связи
        Integer cableRgb = edge.getWireType() != null ? settings.activeProfile().getSchemaCableLineColor(edge.getWireType()) : null;
        if (cableRgb != null) {
            return new Color(cableRgb);
        }
        CardPort fromPort = findPort(edge.getFromNodeId(), edge.getFromPortId());
        if (mode == SchemaMode.POWER) {
            Color nominal = fromPort != null ? style.powerNominalLineColor(fromPort.getConnectorType()) : null;
            return nominal != null ? nominal : style.defaultEdgeColor;
        }
        InterfaceRole role = roleOf(nodeById(edge.getFromNodeId()), fromPort);
        Integer configured = role != null ? settings.activeProfile().getSchemaRoleLineColor(role) : null;
        Color roleColor = configured != null ? new Color(configured) : role != null ? style.roleLineColor(role) : null;
        return roleColor != null ? roleColor : style.defaultEdgeColor;
    }

    /** T6.1 (docs/schema-ports-rework/PLAN.md, «Печатный» пресет, §2.7): синхро на
     *  печатном пресете рисуется не только фиолетовым, но и пунктиром — так эта
     *  роль остаётся различимой и в чёрно-белой распечатке, где цвет теряется, а
     *  штрих остаётся. Пользовательский переключатель связи «Пунктиром» (Task #85)
     *  не про роль — про конкретную резервную/мониторинговую связь; тут не
     *  подменяем его, а ДОБАВЛЯЕМ пунктир поверх, когда роль требует. Только
     *  MODERN — в CLASSIC роли вообще не участвуют в отрисовке (см. paintClassic). */
    private boolean autoDashedForPrintSync(SchemaEdge edge) {
        if (classicMode() || mode != SchemaMode.SIGNAL) {
            return false;
        }
        if (activePreset() != SchemaStylePreset.PRINT) {
            return false;
        }
        CardPort fromPort = findPort(edge.getFromNodeId(), edge.getFromPortId());
        return roleOf(nodeById(edge.getFromNodeId()), fromPort) == InterfaceRole.SYNC;
    }

    private static double distanceToSegment(double px, double py, double ax, double ay, double bx, double by) {
        return SchemaHitTester.distanceToSegment(px, py, ax, ay, bx, by);
    }

    /** Небольшой значок в углу — положение, а не содержимое блока, закреплено. */
    void drawPositionLock(Graphics2D g2, SchemaNode node, int nodeWidth) {
        if (!node.isPositionLocked()) {
            return;
        }
        int x = (int) node.getX() + nodeWidth - 16;
        int y = (int) node.getY() + 7;
        g2.setColor(style.nodeBorder);
        g2.setStroke(new BasicStroke(1.4f));
        g2.drawArc(x + 3, y, 8, 9, 0, 180);
        g2.fillRoundRect(x + 1, y + 6, 12, 9, 2, 2);
    }

    void handleRightClick(MouseEvent e) {
        menus.handleRightClick(e);
    }

    int schemeEdgeFontSize() {
        return menus.schemeEdgeFontSize();
    }

    void promptFontSize(String title, Integer current, int schemeSize,
                                java.util.function.Consumer<Integer> apply) {
        menus.promptFontSize(title, current, schemeSize, apply);
    }

    /** Значок загрузки силового блока в его углу (см. {@link LoadBadge}): при перегрузке —
     *  предупреждающий треугольник, иначе круговой индикатор доли загрузки. На экране кольцо
     *  рисуется всегда, в экспорте (PDF/PNG) — только если включена настройка «Рисовать кольца
     *  загрузки в экспорте» ({@code UserProfile#isExportLoadRingsEnabled}): в печатной схеме оно
     *  может быть шумом, а может быть нужно (проект «Жара», 2026-10-22, «кольца не рисуются»).
     *  Треугольник перегрузки остаётся в экспорте при любом значении. Без значка — узлы без известной ёмкости ({@code nodeLoad
     *  == null} или нераспознанные входные разъёмы). */
    void paintLoadBadge(Graphics2D g2, SchemaNode n, com.vjstb.ledscheme.service.SchemaLoadCalc.NodeLoad nodeLoad) {
        if (nodeLoad == null || !nodeLoad.capacityKnown()) {
            return;
        }
        boolean overloaded = nodeLoad.overloaded();
        if (!overloaded && exporting && !settings.activeProfile().isExportLoadRingsEnabled()) {
            return;
        }
        int cx = LoadBadge.centerX((int) n.getX(), (int) n.getWidth());
        int cy = LoadBadge.centerY((int) n.getY());
        if (overloaded) {
            LoadBadge.paintWarning(g2, cx, cy);
        } else {
            LoadBadge.paintRing(g2, cx, cy, nodeLoad.fraction());
        }
        if (!exporting) {
            loadBadgeRects.put(n, LoadBadge.hitRect(cx, cy));
        }
    }

    /** Подсказка при наведении на значок загрузки узла: при перегрузке (Task #102) — чем именно
     *  вызвано предупреждение (раньше приходилось открывать «Разъёмы питания…»), иначе — текущая
     *  доля загрузки. */
    @Override
    public String getToolTipText(MouseEvent e) {
        // loadBadgeRects хранит координаты в МОДЕЛЬНОМ пространстве (как и все
        // остальные хит-тесты) — курсор нужно перевести через вид (view.toModel), иначе
        // подсказка перестаёт совпадать со значком при отличном от 1.0 масштабе.
        Point mp = toModel(e.getPoint());
        SchemaEdge edge = edgeAt(mp);
        if (edge == null) edge = edgeLabelChipAt(mp);
        if (edge != null && !edge.getNote().isEmpty()) {
            String preview = edge.getNote().replaceAll("\\R", " ");
            if (preview.length() > 160) preview = preview.substring(0,160) + "…";
            return "<html>" + escapeHtml(preview) + "<br>" + SchemaNotes.t("edge.hint") + "</html>";
        }
        SchemaNode noteNode = nodeAt(mp);
        if (noteNode != null && noteNode.getNote() != null) return SchemaNotes.t("open.hint");
        if (noteNode != null && noteNode.getPictogram() != null) return SchemaPictograms.t(interaction == Interaction.CONNECT ? "connect" : "hint");
        for (var entry : loadBadgeRects.entrySet()) {
            if (entry.getValue().contains(mp)) {
                SchemaNode n = entry.getKey();
                Scene loadScene = model.getCurrentScene();
                if (loadScene == null) {
                    return null;
                }
                com.vjstb.ledscheme.service.SchemaLoadCalc.NodeLoad load =
                        com.vjstb.ledscheme.service.SchemaLoadCalc.evaluate(n, loadScene, model);
                boolean kw = settings.activeProfile().isPowerUnitKw();
                String name = escapeHtml(n.getLabel() != null && !n.getLabel().isEmpty()
                        ? n.getLabel() : model.categoryDisplayLabel(n.getType()));
                if (!load.overloaded()) {
                    return UiText.get("blockDiagram", "load.tip", name, Math.round(load.fraction() * 100),
                            UiKit.displayPower(load.loadWatts(), kw), UiKit.displayPower(load.capacityWatts(), kw));
                }
                return UiText.get("blockDiagram", "load.overload", name, UiKit.displayPower(load.loadWatts(), kw),
                        UiKit.displayPower(load.capacityWatts(), kw));
            }
        }
        return null;
    }

    private static String escapeHtml(String s) {
        return s == null ? "" : s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;");
    }

    @Override
    public Dimension getPreferredSize() {
        // Этап С2 плана docs/next-version/CANVAS_VIEWPORT.md: размер холста — РАСТУЩИЕ границы мира, а не габарит блоков
        // «как сейчас»: подвинули крайний блок назад — холст не сжимается и вид не прыгает. Сжимается только по команде
        // «Вписать» и при смене листа.
        double maxX = 0, maxY = 0;
        for (SchemaNode n : nodes()) {
            maxX = Math.max(maxX, n.getX() + n.getWidth() + MARGIN);
            maxY = Math.max(maxY, n.getY() + n.getHeight() + MARGIN);
        }
        view.growToContain(maxX, maxY);
        return view.worldScreenSize();
    }

    // ---- режим «призрак»: новый блок летает за курсором, клик ставит, Esc отменяет (этап С4, п. 19 To-Do v3.0) ----

    private String placementLabel;
    private double placementW;
    private double placementH;
    private java.util.function.Consumer<Point> placementAction;
    private Point placementCursor; // модельные координаты

    /**
     * Включает режим вставки: пока блок не поставлен, он «летает» призраком за курсором, левый клик ставит его (колбэк
     * получает ЛЕВЫЙ ВЕРХНИЙ угол блока в модельных координатах), правый клик и Esc отменяют. Раньше новый блок падал в угол
     * схемы по счётчику узлов — неудобно искать и таскать (запрос 2026-11-15: «после «Добавить узел» кликаю по точке в окне,
     * блок вставляется туда»). Модель не меняется, пока блок не поставлен: отмены вставки в истории нет.
     */
    public void beginPlacement(String label, double width, double height, java.util.function.Consumer<Point> onPlace) {
        cancelPlacement();
        placementLabel = label;
        placementW = width;
        placementH = height;
        placementAction = onPlace;
        javax.swing.JViewport vp = viewportOrNull();
        // призрак сразу виден: в центре видимой области (курсор подхватит при первом движении)
        placementCursor = vp != null
                ? toModel(new Point(vp.getViewPosition().x + vp.getWidth() / 2, vp.getViewPosition().y + vp.getHeight() / 2))
                : new Point(120, 80);
        setCursor(java.awt.Cursor.getPredefinedCursor(java.awt.Cursor.CROSSHAIR_CURSOR));
        requestFocusInWindow();
        repaint();
    }

    boolean placementActive() {
        return placementAction != null;
    }

    void movePlacement(Point modelPoint) {
        placementCursor = modelPoint;
        repaint();
    }

    void commitPlacement(Point modelPoint) {
        java.util.function.Consumer<Point> action = placementAction;
        double w = placementW;
        double h = placementH;
        endPlacement();
        if (action != null) {
            action.accept(new Point(Math.max(0, (int) Math.round(modelPoint.x - w / 2)),
                    Math.max(0, (int) Math.round(modelPoint.y - h / 2))));
        }
    }

    public void cancelPlacement() {
        if (placementAction != null) {
            endPlacement();
        }
    }

    private void endPlacement() {
        placementAction = null;
        placementLabel = null;
        placementCursor = null;
        setCursor(java.awt.Cursor.getDefaultCursor());
        repaint();
    }

    private void drawPlacementGhost(Graphics2D g2) {
        if (placementAction == null || placementCursor == null) {
            return;
        }
        int x = Math.max(0, (int) Math.round(placementCursor.x - placementW / 2));
        int y = Math.max(0, (int) Math.round(placementCursor.y - placementH / 2));
        int w = (int) Math.round(placementW);
        int h = (int) Math.round(placementH);
        g2.setColor(new Color(style.accent.getRed(), style.accent.getGreen(), style.accent.getBlue(), 60));
        g2.fillRect(x, y, w, h);
        g2.setColor(style.accent);
        g2.setStroke(new BasicStroke(1.5f, BasicStroke.CAP_BUTT, BasicStroke.JOIN_MITER, 10f, new float[]{6f, 4f}, 0f));
        g2.drawRect(x, y, w, h);
        g2.setFont(getFont().deriveFont(Font.BOLD, 12f));
        g2.drawString(placementLabel == null ? "" : placementLabel, x + 8, y + 18);
        g2.setFont(getFont().deriveFont(Font.PLAIN, 11f));
        g2.drawString(UiText.get("blockDiagram", "place.hint"), x + 8, y + h - 8);
    }

    /** Стрелки клавиатуры двигают выделенные незакреплённые блоки на {@code dx, dy} (10 px; с Shift — 50). Одна запись
     *  отмены на нажатие; связи с ручными изломами сохраняют форму благодаря обычному перемещению группы. */
    void nudgeSelectedNodes(double dx, double dy) {
        java.util.Map<SchemaNode, double[]> moves = new java.util.LinkedHashMap<>();
        for (SchemaNode n : selectedNodes) {
            if (!n.isPositionLocked()) {
                moves.put(n, new double[]{Math.max(0, n.getX() + dx), Math.max(0, n.getY() + dy)});
            }
        }
        if (moves.isEmpty()) {
            return;
        }
        model.moveSchemaNodes(moves);
        onChanged.run();
        repaint();
    }

    /** Родитель для диалогов: окно приложения, а не сам холст. Холст огромный и прокручивается — окно, центрированное
     *  по нему, вылетало за край экрана (To-Do v3.0, п. 16). */
    java.awt.Component dialogOwner() {
        java.awt.Window w = SwingUtilities.getWindowAncestor(this);
        return w != null ? w : this;
    }

    javax.swing.JViewport viewportOrNull() {
        return getParent() instanceof javax.swing.JViewport vp ? vp : null;
    }

    /**
     * Меняет масштаб ВОКРУГ точки {@code panelPoint} (координаты компонента): то, что под курсором, остаётся на месте
     * (этап С2). Без охватывающего вьюпорта (экспорт, тесты) просто меняет масштаб.
     *
     * @return {@code true}, если масштаб изменился
     */
    boolean zoomAround(java.util.function.DoubleUnaryOperator newScale, Point panelPoint) {
        double mx = panelPoint.x / view.scale();
        double my = panelPoint.y / view.scale();
        javax.swing.JViewport vp = viewportOrNull();
        Point viewPos = vp != null ? vp.getViewPosition() : new Point();
        Point cursorInView = new Point(panelPoint.x - viewPos.x, panelPoint.y - viewPos.y);
        if (!view.setScale(newScale.applyAsDouble(view.scale()))) {
            return false;
        }
        revalidate();
        repaint();
        if (vp != null) {
            CanvasViewport.position(this, vp, view.viewPositionKeeping(mx, my, cursorInView));
            if (placementActive()) {
                Point pos = vp.getViewPosition();
                movePlacement(toModel(new Point(pos.x + cursorInView.x, pos.y + cursorInView.y)));
            }
        }
        return true;
    }

    /** «Вписать»: масштаб, при котором вся схема видна в окне (не крупнее 100 %), границы мира подгоняются под
     *  содержимое (единственное место, где холст сжимается), вид — в левый верхний угол содержимого. */
    public void fitToWindow() {
        double minX = Double.MAX_VALUE, minY = Double.MAX_VALUE, maxX = 0, maxY = 0;
        for (SchemaNode n : nodes()) {
            minX = Math.min(minX, n.getX());
            minY = Math.min(minY, n.getY());
            maxX = Math.max(maxX, n.getX() + n.getWidth());
            maxY = Math.max(maxY, n.getY() + n.getHeight());
        }
        view.resetWorld();
        javax.swing.JViewport vp = viewportOrNull();
        if (minX != Double.MAX_VALUE && vp != null) {
            view.setScale(view.fitScale(maxX - minX + 2 * MARGIN, maxY - minY + 2 * MARGIN, vp.getWidth(), vp.getHeight(), 1.0));
        }
        revalidate();
        repaint();
        if (vp != null && minX != Double.MAX_VALUE) {
            double fx = Math.max(0, minX - MARGIN), fy = Math.max(0, minY - MARGIN);
            CanvasViewport.position(this, vp, new Point((int) Math.round(fx * view.scale()),
                    (int) Math.round(fy * view.scale())));
        }
    }

    /** «100 %»: масштаб 1:1 вокруг центра видимой области. */
    public void zoomToActualSize() {
        javax.swing.JViewport vp = viewportOrNull();
        Point center = vp != null
                ? new Point(vp.getViewPosition().x + vp.getWidth() / 2, vp.getViewPosition().y + vp.getHeight() / 2)
                : new Point(0, 0);
        zoomAround(sc -> 1.0, center);
    }

    @Override
    protected void paintComponent(Graphics g) {
        super.paintComponent(g);
        agentVisuals.paint((Graphics2D) g, this::paintSchemaContents);
    }

    @Override public void repaint(long tm, int x, int y, int width, int height) {
        paintedRoutes = null;
        if (agentVisuals != null) agentVisuals.invalidate();
        super.repaint(tm, x, y, width, height);
    }

    java.awt.geom.Rectangle2D agentTargetBounds(com.vjstb.ledscheme.api.ApiActivity.Target target) {
        Scene scene = model.getCurrentScene();
        if (scene == null || target == null || target.sceneId() != null && !target.sceneId().equals(scene.getId())) return null;
        var sheet = model.currentSchemaSheet(mode);
        if (target.sheetId() != null && (sheet == null || !target.sheetId().equals(sheet.getId()))) return null;
        for (SchemaNode node : nodes()) if (target.nodeId() != null ? target.nodeId().equals(node.getId())
                : target.screenId() != null && target.screenId().equals(node.getScreenRefId())) {
            return new java.awt.geom.Rectangle2D.Double(node.getX() * view.scale(), node.getY() * view.scale(),
                    node.getWidth() * view.scale(), node.getHeight() * view.scale());
        }
        return null;
    }

    private void paintSchemaContents(Graphics2D g) {
        Graphics2D g2 = (Graphics2D) g.create();
        // Масштаб — только для ИНТЕРАКТИВНОГО вида (Ctrl+колесо, см. mouseWheelMoved);
        // renderImage (экспорт пакета документации) вызывает paint(...) напрямую в
        // обход этого метода и всегда рендерит в полном/логическом масштабе 1:1,
        // независимо от того, что сейчас видно на экране у инженера.
        g2.scale(view.scale(), view.scale());
        int logicalW = view.logicalSize(getWidth());
        int logicalH = view.logicalSize(getHeight());
        // Content renderers borrow their context; overlays must not inherit their clip/stroke/transform.
        Graphics2D content = (Graphics2D) g2.create();
        try {
            paint(content, logicalW, logicalH, settings.activeProfile().isSchemaScreensAsWiringDiagram());
        } finally {
            content.dispose();
        }
        drawSnapGuides(g2, logicalW, logicalH);
        drawPlacementGhost(g2);
        drawRubberBand(g2);
        drawGroupDragPreview(g2);
        g2.dispose();
    }

    /** Подсветка целевой стороны при перетаскивании группы гнёзд (см. {@link
     *  #draggingGroupNode}, PLAN.md, задача T3.3) — толстая линия вдоль всей
     *  стороны, куда попадёт группа, если отпустить сейчас, плюс метка в самой
     *  точке курсора (порядок вставки среди других групп ТОЙ же стороны на глаз не
     *  проверить, но само место — да). Ничего не рисует, пока порог сдвига (см.
     *  {@link #draggingGroupMoved}) не пройден — короткий клик остаётся просто
     *  выделением узла, без визуального шума. */
    private void drawGroupDragPreview(Graphics2D g2) {
        if (draggingGroupNode == null || !draggingGroupMoved || draggingGroupPreviewSide == null) {
            return;
        }
        double x = draggingGroupNode.getX(), y = draggingGroupNode.getY();
        double w = draggingGroupNode.getWidth(), h = draggingGroupNode.getHeight();
        g2.setColor(style.accent);
        g2.setStroke(new BasicStroke(3f));
        switch (draggingGroupPreviewSide) {
            case TOP -> g2.drawLine((int) x, (int) y, (int) (x + w), (int) y);
            case BOTTOM -> g2.drawLine((int) x, (int) (y + h), (int) (x + w), (int) (y + h));
            case LEFT -> g2.drawLine((int) x, (int) y, (int) x, (int) (y + h));
            case RIGHT -> g2.drawLine((int) (x + w), (int) y, (int) (x + w), (int) (y + h));
        }
        if (lastMouse != null) {
            int r = 5;
            g2.fillOval(lastMouse.x - r, lastMouse.y - r, r * 2, r * 2);
        }
    }

    /** Прямоугольник-«резинка» протяжки выделения (см. {@link #selectedNodes}) —
     *  полупрозрачная заливка + пунктирная рамка, как в большинстве редакторов
     *  схем; ничего не рисует, пока протяжка не идёт. */
    private void drawRubberBand(Graphics2D g2) {
        if (rubberBandStart == null || rubberBandCurrent == null) {
            return;
        }
        int x1 = Math.min(rubberBandStart.x, rubberBandCurrent.x);
        int y1 = Math.min(rubberBandStart.y, rubberBandCurrent.y);
        int w = Math.abs(rubberBandCurrent.x - rubberBandStart.x);
        int h = Math.abs(rubberBandCurrent.y - rubberBandStart.y);
        g2.setColor(style.rubberBandFill);
        g2.fillRect(x1, y1, w, h);
        g2.setColor(style.rubberBandBorder);
        g2.setStroke(new BasicStroke(1f, BasicStroke.CAP_BUTT, BasicStroke.JOIN_ROUND, 0, new float[]{4, 4}, 0));
        g2.drawRect(x1, y1, w, h);
    }

    /** Направляющие линии привязки (Shift-перетаскивание, см. snapPosition) — яркая
     *  пунктирная линия через всю видимую область, как в yEd Graph Editor, показывает
     *  С ЧЕМ ИМЕННО сейчас выровнен перетаскиваемый узел. */
    private void drawSnapGuides(Graphics2D g2, int width, int height) {
        if (snapper.guideX() == null && snapper.guideY() == null) {
            return;
        }
        g2.setColor(Color.MAGENTA);
        g2.setStroke(new BasicStroke(1f, BasicStroke.CAP_BUTT, BasicStroke.JOIN_ROUND, 0, new float[]{4, 4}, 0));
        if (snapper.guideX() != null) {
            int x = (int) Math.round(snapper.guideX());
            g2.drawLine(x, 0, x, height);
        }
        if (snapper.guideY() != null) {
            int y = (int) Math.round(snapper.guideY());
            g2.drawLine(0, y, width, y);
        }
    }

    /** Рендерит схему в изображение заданного размера, не завися от размера и видимости компонента (экспорт пакета
     *  документации, см. {@link SchemaExporter}); {@code renderScreenWiring} — вместо текста в блоках экранов рисовать
     *  уменьшенную схему расключения. */
    public BufferedImage renderImage(int width, int height, boolean renderScreenWiring) {
        return exporter.renderImage(width, height, renderScreenWiring);
    }

    public BufferedImage renderImage(int width, int height, boolean renderScreenWiring, double dpiScale) {
        return exporter.renderImage(width, height, renderScreenWiring, dpiScale);
    }

    double[] exportContentBounds(int width, int height) {
        return exporter.exportContentBounds(width, height);
    }

    /** Рендер для экспорта: картинка охватывает всё содержимое и поля, см. {@link SchemaExporter}. */
    public BufferedImage renderImageWithMargin(int width, int height, boolean renderScreenWiring, double dpiScale) {
        return exporter.renderImageWithMargin(width, height, renderScreenWiring, dpiScale);
    }

    /** Existing diagram raster with local pictograms retained as PDF paths, in canvas order. */
    public void writePdfWithMargin(java.io.File file,int width,int height,boolean wiring,double dpiScale) throws java.io.IOException {
        PictogramPdfLayers.write(file,dpiScale,()->exporter.renderImageWithMargin(width,height,wiring,dpiScale));
    }

    /** Bounded API preview: scale before allocating the bitmap, including routes/labels beyond node bounds. */
    public BufferedImage renderThumbnail(int maxWidth, int maxHeight, boolean renderScreenWiring) {
        return renderThumbnail(maxWidth, maxHeight, renderScreenWiring, true);
    }

    BufferedImage renderThumbnail(int maxWidth, int maxHeight, boolean renderScreenWiring, boolean includeLegend) {
        return exporter.renderImageWithMargin(1, 1, renderScreenWiring,
                thumbnailScale(maxWidth, maxHeight, renderScreenWiring, includeLegend), includeLegend);
    }

    /** Shared with diagram overlay anchors: the footer must reduce both by the same scale. */
    double thumbnailScale(int maxWidth, int maxHeight, boolean renderScreenWiring) {
        return thumbnailScale(maxWidth, maxHeight, renderScreenWiring, true);
    }

    private double thumbnailScale(int maxWidth, int maxHeight, boolean renderScreenWiring, boolean includeLegend) {
        double[] b = exporter.exportContentBounds(1, 1);
        double width = b[2] - b[0], height = b[3] - b[1];
        if (!Double.isFinite(width) || !Double.isFinite(height) || width > 10_000_000 || height > 10_000_000) {
            throw new IllegalArgumentException(UiText.get("blockDiagram", "preview.tooLarge"));
        }
        int contentW = (int) Math.ceil(b[2]) - (int) Math.floor(b[0]);
        int contentH = (int) Math.ceil(b[3]) - (int) Math.floor(b[1]);
        int framedWidth = contentW + 2 * (int) Math.round(contentW * SchemaExporter.EXPORT_MARGIN_FRACTION);
        int framedHeight = contentH + 2 * (int) Math.round(contentH * SchemaExporter.EXPORT_MARGIN_FRACTION)
                + (includeLegend ? exporter.legendHeight(framedWidth, renderScreenWiring) : 0);
        return Math.min(1, Math.min(maxWidth / (double) framedWidth, maxHeight / (double) framedHeight));
    }

    /** {@code true}, если в «Предпочтениях» выбран классический (дорефакторинговый,
     *  «как до этого плана») рендер и хит-тестинг общей схемы (docs/schema-ports-
     *  rework/PLAN.md, задача T5.5, решение D16) — по умолчанию {@code false}
     *  (см. {@link com.vjstb.ledscheme.settings.UserProfile#getSchemaRenderMode()}). */
    boolean classicMode() {
        return settings.activeProfile().getSchemaRenderMode() == SchemaRenderMode.CLASSIC;
    }

    /** Пресет оформления текущей отрисовки: при экспорте — из «Параметров экспорта» (по умолчанию тот
     *  же, что в Персонализации), на экране — всегда из Персонализации. */
    SchemaStylePreset activePreset() {
        return exporting ? settings.activeProfile().effectiveExportSchemaStylePreset()
                : settings.activeProfile().getSchemaStylePreset();
    }

    void paint(Graphics2D g2, int width, int height, boolean renderScreenWiring) {
        paintedRoutes = null;
        layoutCache.clear();
        paintingNodes = model.schemaNodesForCurrentScene(mode);
        paintingEdges = model.schemaEdgesForCurrentScene(mode);
        paintingNodeById = new java.util.HashMap<>();
        for (SchemaNode node : paintingNodes) {
            paintingNodeById.put(node.getId(), node);
        }
        paintingEdgeSlots = new IdentityHashMap<>();
        Map<String, Integer> pairCounts = new java.util.HashMap<>();
        for (SchemaEdge edge : paintingEdges) {
            String pair = SchemaRouting.pairKey(edge.getFromNodeId(), edge.getToNodeId());
            int ordinal = pairCounts.merge(pair, 1, Integer::sum) - 1;
            paintingEdgeSlots.put(edge, new int[]{ordinal, 0});
        }
        for (SchemaEdge edge : paintingEdges) {
            paintingEdgeSlots.get(edge)[1] = pairCounts.get(SchemaRouting.pairKey(edge.getFromNodeId(), edge.getToNodeId()));
        }
        try {
            content.beginFrame(paintingNodes);
            paintCurrent(g2, width, height, renderScreenWiring);
        } finally {
            content.endFrame();
            paintingNodes = null;
            paintingEdges = null;
            paintingNodeById = null;
            paintingEdgeSlots = null;
            if (exporting) {
                paintedRoutes = null;
            }
        }
    }

    private void paintCurrent(Graphics2D g2, int width, int height, boolean renderScreenWiring) {
        // При экспорте оформление выбирается в «Параметрах экспорта» (по умолчанию — то же, что в
        // Персонализации), на экране — всегда из Персонализации.
        style = SchemaStyle.forPreset(activePreset());
        if (classicMode()) {
            // Классический режим (T5.5) — полностью отдельный путь отрисовки/
            // хит-тестинга, см. paintClassic() и соседние *Classic-методы в конце
            // файла; сюда доходит только выбор пресета оформления (style) — он
            // общий для обоих режимов (T3.1 — ортогональная переработка).
            paintClassic(g2, width, height, renderScreenWiring);
            return;
        }
        g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g2.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
        g2.setColor(style.background);
        g2.fillRect(0, 0, width, height);

        List<SchemaNode> ns = nodes();
        List<SchemaEdge> es = edges();

        if (ns.isEmpty() && es.isEmpty()) {
            g2.setColor(style.mutedText);
            g2.setFont(getFont().deriveFont(14f));
            String msg = UiText.get("blockDiagram", "canvas.empty");
            g2.drawString(msg, MARGIN, MARGIN + 20);
            return;
        }

        // связи — под узлами
        g2.setStroke(new BasicStroke(2f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
        g2.setFont(EDGE_FONT);
        // Маршрут каждой связи считаем один раз — и для отрисовки, и для поиска
        // пересечений («мостики», см. ниже) нужна одна и та же ломаная.
        Map<SchemaEdge, List<double[]>> routeCache = new IdentityHashMap<>();
        for (SchemaEdge edge : es) {
            routeCache.put(edge, routing.routePoints(edge));
        }
        paintedRoutes = routeCache;
        WireHopStyle hopStyle = settings.activeProfile().getSchemaWireHopStyle();
        Map<SchemaEdge, List<double[]>> hopMap = hopStyle != WireHopStyle.NONE
                ? computeWireHops(es, routeCache) : null;
        WireHopGeometry.ArcShape arcShape = hopStyle == WireHopStyle.TRUNCATED
                ? WireHopGeometry.ArcShape.FLAT_TOP : WireHopGeometry.ArcShape.CUBIC;
        for (SchemaEdge edge : es) {
            List<double[]> pts = routeCache.get(edge);
            if (pts == null) {
                continue;
            }
            // Подсветка — ЛЮБАЯ связь из многовыделения (docs/schema-ports-rework/
            // PLAN.md доводка, баг-репорт пользователя 2026-09-18: "не работает
            // групповое выделение линий"); точки излома (ниже) — только у "главной"
            // {@link #selectedEdge}, тащить сразу несколько смысла не имеет.
            boolean selected = selectedEdges.contains(edge);
            Color customColor = edge.getColor() != null ? new Color(edge.getColor()) : null;
            Color lineColor = customColor != null ? customColor : edgeDefaultColor(edge);
            g2.setColor(selected ? style.accent : lineColor);
            float strokeWidth = selected ? 3f : 2f;
            com.vjstb.ledscheme.settings.OpticalLineStyle opticalStyle = !selected && isOpticalEdge(edge)
                    ? settings.activeProfile().getOpticalLineStyle() : com.vjstb.ledscheme.settings.OpticalLineStyle.STANDARD;
            // Пунктир — переключатель "Пунктиром" в контекстном меню связи (Task #85/v1.4),
            // например для обходного/резервного/мониторингового пути, как в референсном PDF;
            // ИЛИ автоматически для роли "Синхро" на печатном пресете (T6.1, см.
            // autoDashedForPrintSync) — сложение, а не замена одного другим.
            g2.setStroke(edge.isDashed() || autoDashedForPrintSync(edge)
                    ? new BasicStroke(strokeWidth, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND, 0, new float[]{7, 5}, 0)
                    : new BasicStroke(strokeWidth, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
            // Ломаная линия через точки излома (см. EdgeWaypoint) вместо одной прямой —
            // ортогональная/произвольная маршрутизация. Если включены «мостики» и на
            // этой связи есть пересечения, где она сверху — рисуем её единым путём с
            // дугами-обходами (см. WireHopGeometry), иначе обычными отрезками. Форма
            // дуги — из настройки (полукруглая / усечённая с плоской вершиной);
            // близкие пересечения сливаются в один расширенный пролёт.
            List<double[]> hops = hopMap == null ? null : hopMap.get(edge);
            List<WireHopGeometry.HopSpan> hopSpans = hops == null || hops.isEmpty()
                    ? List.of()
                    : WireHopGeometry.hopSpans(pts, hops, SchemaRouting.HOP_RADIUS);
            java.awt.Shape edgePath;
            if (!hopSpans.isEmpty()) {
                edgePath = WireHopGeometry.hoppedPathFromSpans(pts, hopSpans, SchemaRouting.HOP_RADIUS, arcShape);
            } else {
                java.awt.geom.Path2D.Double poly = new java.awt.geom.Path2D.Double();
                for (int i = 0; i < pts.size(); i++) {
                    double px = Math.round(pts.get(i)[0]);
                    double py = Math.round(pts.get(i)[1]);
                    if (i == 0) {
                        poly.moveTo(px, py);
                    } else {
                        poly.lineTo(px, py);
                    }
                }
                edgePath = poly;
            }
            if (opticalStyle == com.vjstb.ledscheme.settings.OpticalLineStyle.STANDARD) {
                g2.draw(edgePath);
            } else {
                drawOpticalLine(g2, edgePath, lineColor, opticalStyle, edge.isDashed() || autoDashedForPrintSync(edge));
            }
            // Стрелка направления (docs/schema-ports-rework/PLAN.md, задача T4.5, D15):
            // по умолчанию — ОДНА, на последнем (ближайшем к приёмнику) отрезке
            // расширенной ломаной, кроме тех, что лежат под дугой (границы дуги дают
            // две неинтерактивные точки излома — стрелка встаёт до/после дуги, не на
            // ней); настройка «на каждом отрезке» — прежнее поведение целиком (читается
            // как «поток идёт по всей линии», не только «откуда куда»).
            WireHopGeometry.RenderRoute rr = WireHopGeometry.renderPoints(pts, hopSpans);
            List<double[]> rpts = rr.points();
            boolean[] onArc = rr.arcSegment();
            for (int i : arrowSegmentIndices(rpts.size(), onArc, settings.activeProfile().getSchemaArrowPlacement())) {
                drawArrow(g2, rpts.get(i)[0], rpts.get(i)[1], rpts.get(i + 1)[0], rpts.get(i + 1)[1]);
            }
            // Точки излома видны и хватаются мышью только у "ГЛАВНОЙ" связи
            // ({@link #selectedEdge}, не у всего многовыделения {@link
            // #selectedEdges}) — тащить точку излома сразу у нескольких связей не
            // имеет смысла (у каждой свои собственные точки), да и {@link
            // #waypointAt} ищет только среди точек ИМЕННО {@code selectedEdge}.
            if (edge == selectedEdge) {
                for (int i = 1; i < pts.size() - 1; i++) {
                    int wx = (int) pts.get(i)[0], wy = (int) pts.get(i)[1];
                    g2.setColor(Color.WHITE);
                    g2.fillOval(wx - 4, wy - 4, 8, 8);
                    g2.setColor(style.accent);
                    g2.drawOval(wx - 4, wy - 4, 8, 8);
                }
            }
            g2.setStroke(new BasicStroke(strokeWidth));

            // Кликабельный «чип» подписи — клик сразу открывает ввод подписи, без
            // необходимости искать тонкую линию и знать про ПКМ. У связи с УЖЕ
            // назначенной подписью чип виден всегда (это содержимое схемы — то же,
            // что видно и в экспорте). Пустое приглашение «+ подпись» — только пока
            // с этой связью реально взаимодействуют (наведение/выделение) и НИКОГДА в
            // экспорте (там некликабельно, только шум) — PLAN.md D14, задача T4.5:
            // до этой правки чип рисовался ВСЕГДА для КАЖДОЙ связи, что на плотной
            // схеме перекрывало соседние линии сплошным полем приглашений.
            java.awt.Rectangle chip = labelChipBounds(edge);
            String display = edge.displayLabel();
            boolean hasLabel = display != null && !display.isEmpty();
            boolean showChip = visibleEdgeLabel(edge, display) || shouldShowEmptyLabelChip(edge, selected);
            if (chip != null && showChip) {
                g2.setColor(selected ? style.accent : hasLabel ? style.labelChipBackground : style.labelChipBackgroundEmpty);
                g2.fillRoundRect(chip.x, chip.y, chip.width, chip.height, 8, 8);
                g2.setColor(selected ? style.selectedOutline : style.labelChipBorder);
                g2.setStroke(new BasicStroke(1f));
                g2.drawRoundRect(chip.x, chip.y, chip.width, chip.height, 8, 8);
                g2.setColor(hasLabel || selected ? style.labelChipText : style.labelChipTextEmpty);
                String text = hasLabel ? display : UiText.get("blockDiagram", "label.add");
                Font edgeLabelFont = edgeFont(edge);
                g2.setFont(edgeLabelFont);
                g2.drawString(text, chip.x + 7, chip.y + chip.height - g2.getFontMetrics().getDescent() - 2);
                g2.setFont(EDGE_FONT);
            }
        }

        // превью соединения в режиме CONNECT
        if (interaction == Interaction.CONNECT && connectPendingId != null && lastMouse != null) {
            SchemaNode pending = nodeById(connectPendingId);
            if (pending != null) {
                Point socket = connectPendingCabinetInstanceId != null
                        ? cabinetSocketPosition(pending, connectPendingCabinetInstanceId)
                        : socketPosition(pending, connectPendingPortId, null);
                int px, py;
                if (socket != null) {
                    px = socket.x;
                    py = socket.y;
                } else {
                    double[] center = {pending.getX() + pending.getWidth() / 2.0, pending.getY() + pending.getHeight() / 2.0};
                    double[] clipped = clipToBorder(pending, center, new double[]{lastMouse.x, lastMouse.y});
                    px = (int) clipped[0];
                    py = (int) clipped[1];
                }
                g2.setColor(style.accent);
                g2.setStroke(new BasicStroke(1.5f, BasicStroke.CAP_BUTT, BasicStroke.JOIN_ROUND, 0,
                        new float[]{5, 4}, 0));
                g2.drawLine(px, py, lastMouse.x, lastMouse.y);
            }
        }

        loadBadgeRects.clear();
        bundleChipHits.clear();
        Scene loadScene = model.getCurrentScene();
        com.vjstb.ledscheme.service.SchemaLoadCalc.Evaluator loadEvaluator =
                mode == SchemaMode.POWER && loadScene != null && settings.activeProfile().isLoadTrackingEnabled()
                        ? new com.vjstb.ledscheme.service.SchemaLoadCalc.Evaluator(loadScene, model) : null;
        for (SchemaNode n : ns) {
            Font titleFont = nodeTitleFont(n);
            if (n.getPictogram() != null) {
                paintPictogram(g2, n);
                continue;
            }
            if (n.getNote() != null) {
                SchemaNotes.paint(g2,n,selectedNodes.contains(n),style.selectedOutline,style.resizeHandle);
                continue;
            }
            Font metaFont = nodeMetaFont(n);
            boolean selected = selectedNodes.contains(n);
            boolean pending = n.getId().equals(connectPendingId);
            int nw = (int) n.getWidth(), nh = (int) n.getHeight();
            Color fill = style.nodeFill(n.getType());
            g2.setColor(fill);
            g2.fillRoundRect((int) n.getX(), (int) n.getY(), nw, nh, 10, 10);
            g2.setColor(pending ? style.pendingOutline : (selected ? style.selectedOutline : style.nodeBorder));
            g2.setStroke(new BasicStroke(selected || pending ? 2.5f : 1.4f));
            g2.drawRoundRect((int) n.getX(), (int) n.getY(), nw, nh, 10, 10);
            drawPositionLock(g2, n, nw);

            // Перегрузка силового узла (Task #87) — суммарная нагрузка, уходящая через
            // исходящие связи узла, превышает ёмкость его входных разъёмов (см.
            // SchemaLoadCalc). Отдельный контур поверх обычной рамки + значок в углу —
            // не заменяет обычное выделение, а накладывается на него.
            com.vjstb.ledscheme.service.SchemaLoadCalc.NodeLoad nodeLoad = null;
            if (loadEvaluator != null && n.getType() != SchemaNodeType.SCREEN) {
                nodeLoad = loadEvaluator.evaluate(n);
            }
            boolean overloaded = nodeLoad != null && nodeLoad.overloaded();
            if (overloaded) {
                g2.setColor(style.warn);
                g2.setStroke(new BasicStroke(3f));
                g2.drawRoundRect((int) n.getX() - 1, (int) n.getY() - 1, nw + 2, nh + 2, 12, 12);
            }

            String title = n.getType() == SchemaNodeType.SCREEN ? resolveScreenLabel(n) : n.getLabel();
            if (title == null || title.isEmpty()) {
                title = model.categoryDisplayLabel(n.getType());
            }
            title = withConverterModeTag(n, withControllerLegendTag(n, title));
            g2.setColor(style.titleText);
            g2.setFont(titleFont);
            // Гнёзда теперь на РАМКЕ блока (docs/schema-ports-rework/PLAN.md, задача
            // T3.2) — для узла с гнёздами название ставим ПО ЦЕНТРУ, в отведённой под
            // него полосе СРАЗУ ПОСЛЕ строки гнёзд верхней стороны, если она есть (см.
            // SchemaLayoutMetrics.TITLE_BAND) — раньше центрирование включалось только
            // в вертикальном режиме (где строка гнёзд сверху была всегда), теперь оно
            // не зависит от ориентации: она может увести "верхнюю" роль на любую из
            // четырёх сторон рамки. Узлы без гнёзд (экран, легенда портов, прочее без
            // комплектации) — как раньше, название в углу.
            boolean hasPorts = hasPorts(n);
            if (hasPorts) {
                boolean hasTopPins = nodeLayout(n).pins().stream()
                        .anyMatch(p -> p.side() == com.vjstb.ledscheme.model.NodeSide.TOP);
                double topOffset = hasTopPins ? horizontalDepth(n) : 0;
                String clippedTitle = clipToWidth(g2, title, nw - 16);
                int titleW = g2.getFontMetrics().stringWidth(clippedTitle);
                int titleX = (int) n.getX() + (nw - titleW) / 2;
                // Базовая линия — от ВЕРХА полосы (topOffset) + отступ + ascent этого
                // шрифта, а не фиксированный "TITLE_BAND - 6": тот подбирался под 12pt
                // и у жирного заголовка со спусками кириллицы ("Контроллер") съедал
                // почти весь зазор до первой строки гнезда/шапки карты, расположенной
                // сразу после TITLE_BAND — текст visuально налезал (баг-репорт со
                // скриншотом, 2026-10-01). Ascent-привязка держит одинаковый зазор
                // независимо от размера шрифта (в т.ч. при "Размер шрифта…" на блоке).
                int titleY = (int) (n.getY() + topOffset) + labelPaddingPx() + g2.getFontMetrics().getAscent();
                g2.drawString(clippedTitle, titleX, titleY);
            } else {
                drawClipped(g2, title, (int) n.getX() + 8 + labelPaddingPx(), (int) n.getY() + 20 + labelPaddingPx(),
                        nw - 16);
            }
            g2.setFont(metaFont);
            g2.setColor(style.metaText);
            if (n.getType() == SchemaNodeType.SCREEN) {
                if (renderScreenWiring) {
                    drawScreenWiringThumbnail(g2, n, nw, nh);
                } else {
                    drawClipped(g2, screenMeta(n), (int) n.getX() + 8, (int) n.getY() + 38, nw - 16);
                }
            } else if (n.isAutoPortLegend()) {
                drawPortLegendContent(g2, n, nw, nh);
            } else if (n.isAutoLineLegend()) {
                drawLineLegendContent(g2, n, nw, nh);
            } else if (hasPorts) {
                drawNodeSockets(g2, n);
                drawEdgeBundleMarkers(g2, n, es);
            } else {
                drawClipped(g2, model.categoryDisplayLabel(n.getType()), (int) n.getX() + 8, (int) n.getY() + 38, nw - 16);
            }

            paintLoadBadge(g2, n, nodeLoad);

            // Уголок изменения размера — маленький треугольник в правом нижнем углу,
            // виден только у выделенного узла, чтобы не загромождать обычный вид.
            if (selected) {
                int hx = (int) n.getX() + nw, hy = (int) n.getY() + nh;
                int[] xs = {hx - RESIZE_HANDLE, hx, hx};
                int[] ys = {hy, hy - RESIZE_HANDLE, hy};
                g2.setColor(style.resizeHandle);
                g2.fillPolygon(xs, ys, 3);
            }
        }

    }

    String resolveScreenLabel(SchemaNode n) {
        Screen scr = screenById(n.getScreenRefId());
        return scr != null ? scr.getName() : UiText.get("blockDiagram", "screen.deleted");
    }

    String withControllerLegendTag(SchemaNode n, String title) {
        return content.withControllerLegendTag(n, title);
    }

    String withConverterModeTag(SchemaNode n, String title) {
        return content.withConverterModeTag(n, title);
    }

    String screenMeta(SchemaNode n) {
        return content.screenMeta(n);
    }

    ThumbGeometry wiringThumbGeometry(SchemaNode n) {
        return content.wiringThumbGeometry(n);
    }

    void drawScreenWiringThumbnail(Graphics2D g2, SchemaNode n, int nw, int nh) {
        content.drawScreenWiringThumbnail(g2, n, nw, nh);
    }

    void drawPortLegendContent(Graphics2D g2, SchemaNode n, int nw, int nh) {
        content.drawPortLegendContent(g2, n, nw, nh);
    }

    void showCableColorsDialog() {
        content.showCableColorsDialog();
    }

    void drawLineLegendContent(Graphics2D g2, SchemaNode n, int nw, int nh) {
        content.drawLineLegendContent(g2, n, nw, nh);
    }

    /** Гнездо-кабинет под точкой клика/курсора — только когда сама миниатюра
     *  расключения показана (см. {@link #wiringThumbGeometry}) и оба тумблера гнёзд
     *  включены (см. {@link #drawChainEndpointSockets}). Хит-тест — по прямоугольнику
     *  ячейки кабинета целиком (как и рисуется), без отдельного запаса — ячейка и так
     *  обычно достаточно крупная цель. */
    record CabinetSocketHit(SchemaNode node, String cabinetInstanceId) {
    }

    CabinetSocketHit cabinetSocketAt(Point p) {
        if (!settings.activeProfile().isSocketWiringEnabled(mode)
                || !settings.activeProfile().isChainEndpointSocketsEnabled(mode)) {
            return null;
        }
        for (SchemaNode n : nodes()) {
            if (n.getType() != SchemaNodeType.SCREEN) {
                continue;
            }
            ThumbGeometry g = wiringThumbGeometry(n);
            if (g == null) {
                continue;
            }
            Set<String> socketIds = model.chainEndpointSocketCabinetIds(mode, g.screen());
            for (String cabId : socketIds) {
                CabinetInstance cab = com.vjstb.ledscheme.service.ChainLinks.place(g.screen(), cabId);
                if (cab == null) {
                    continue;
                }
                java.awt.Rectangle r = SchemeRenderer.cabinetScreenRect(cab, g.type(), g.cellW(), g.cellH(),
                        g.left(), g.top(), model.getWorkspace());
                if (r.contains(p)) {
                    return new CabinetSocketHit(n, cabId);
                }
            }
        }
        return null;
    }

    /** Экранный центр кабинета-«гнезда» {@code cabinetInstanceId} на миниатюре
     *  расключения узла {@code n} — null, если миниатюра не показана/кабинет не
     *  найден (узел изменился), тогда вызывающий код (см. endpointsFor) откатывается
     *  к обычной привязке от узла целиком. */
    Point cabinetSocketPosition(SchemaNode n, String cabinetInstanceId) {
        if (cabinetInstanceId == null) {
            return null;
        }
        ThumbGeometry g = wiringThumbGeometry(n);
        if (g == null) {
            return null;
        }
        CabinetInstance cab = com.vjstb.ledscheme.service.ChainLinks.place(g.screen(), cabinetInstanceId);
        if (cab == null) {
            return null;
        }
        java.awt.Rectangle r = SchemeRenderer.cabinetScreenRect(cab, g.type(), g.cellW(), g.cellH(), g.left(), g.top(),
                model.getWorkspace());
        return new Point(r.x + r.width / 2, r.y + r.height / 2);
    }

    /** Диаметр рисуемой точки-гнезда — независим от шага раскладки {@link
     *  com.vjstb.ledscheme.service.schemalayout.SchemaLayoutMetrics#ROW_STEP} (та
     *  же независимость, что была у прежних CONNECTOR_DOT_D/CONNECTOR_ROW_H). */
    private static final int PIN_DOT_D = 7;
    /** Запас вокруг гнезда для хит-теста клика/наведения. */
    private static final int SOCKET_HIT_PAD = 8;

    /** Отступ текста шапки карты/подписи гнезда от гнезда и от края отсека --
     *  "для красоты", запрос пользователя: раньше текст сидел вплотную. Настройка
     *  пользователя ({@code Настройки → Отступ подписей от края блока/гнезда}, см.
     *  {@link com.vjstb.ledscheme.settings.UserProfile#getSchemaLabelPaddingPx()}),
     *  не константа -- общая для MODERN ({@link #drawBay}/{@link #drawPin}) и
     *  CLASSIC ({@link #paintCardBlockHeaderClassic}/{@link #drawConnectorRowsClassic}). */
    int labelPaddingPx() {
        return settings.activeProfile().getSchemaLabelPaddingPx();
    }

    /** Цвет точки-гнезда по типу разъёма — см. {@link SchemaStyle#connectorDotColor}
     *  (docs/schema-ports-rework/PLAN.md, задача T3.1 — раньше палитра/хэш были
     *  захардкожены прямо здесь, теперь часть пресета оформления). */
    Color connectorColor(String type) {
        return style.connectorDotColor(type);
    }

    /** Список гнёзд узла (карты для сигнала, разъёмы для питания) — пусто, если
     *  комплектация не задана. Раньше отрисовка карт была ошибочно ограничена
     *  типами "Медиасервер"/"Контроллер" — но карты может нести ЛЮБОЙ тип узла
     *  (например, узел из пресета с картами, впоследствии переклассифицированный
     *  в "Прочее оборудование"/"Конвертер" через "Изменить тип"), и раз карты уже
     *  назначены — их гнёзда должны отрисовываться независимо от типа узла. */
    static boolean hasPorts(SchemaNode n) {
        return !n.getCards().isEmpty() || !n.getPowerConnectors().isEmpty();
    }

    /** Шрифт заголовка блока — {@link SchemaNode#getFontSize()}+2pt (жирный), если
     *  размер задан вручную через контекстное меню блока («Размер шрифта…») ИЛИ
     *  для всей схемы («Шрифт схемы…», запрос 2026-09-30, пункт 1 — тогда это размер
     *  схемы, см. {@link AppModel#schemaNodeFontSizeOverride}), иначе
     *  стандартные 12pt (как метка/гнёзда узла — см. {@link #nodeMetaFont}). */
    Font nodeTitleFont(SchemaNode n) {
        Integer size = model.schemaNodeFontSizeOverride(n);
        return getFont().deriveFont(Font.BOLD, size != null ? size + 2f : 12f);
    }

    /** Шрифт подписей содержимого блока (гнёзда/метаданные) — {@link
     *  SchemaNode#getFontSize()}, если задан, иначе стандартные 10pt. Тот же размер
     *  передаётся в {@link #drawNodeSockets} для подписей гнёзд/карт этого узла. */
    Font nodeMetaFont(SchemaNode n) {
        Integer size = model.schemaNodeFontSizeOverride(n);
        return getFont().deriveFont(size != null ? (float) size : 10f);
    }

    private static List<com.vjstb.ledscheme.service.schemalayout.NodePortLayout.CardGroup> cardGroupsOf(SchemaNode n) {
        List<com.vjstb.ledscheme.service.schemalayout.NodePortLayout.CardGroup> groups = new ArrayList<>();
        for (SchemaCard c : n.getCards()) {
            groups.add(new com.vjstb.ledscheme.service.schemalayout.NodePortLayout.CardGroup(
                    c.getId(), c.getName(), c.getPorts()));
        }
        if (!n.getPowerConnectors().isEmpty()) {
            groups.add(new com.vjstb.ledscheme.service.schemalayout.NodePortLayout.CardGroup(
                    null, null, n.getPowerConnectors()));
        }
        return groups;
    }

    /** Раскладка гнёзд узла на рамке блока (docs/schema-ports-rework/PLAN.md,
     *  задача T3.2) — общая для отрисовки, хит-теста клика/наведения и привязки
     *  конца линии связи к конкретному гнезду: все три должны видеть ОДНУ И ТУ ЖЕ
     *  геометрию, иначе клик и картинка разъедутся (тот же принцип, что был у
     *  прежнего {@code computeSocketRects}). Сама раскладка — целиком в {@link
     *  com.vjstb.ledscheme.service.schemalayout.NodePortLayout}; здесь только
     *  сборка входных данных узла и кэш на время ОДНОГО кадра отрисовки ({@link
     *  #layoutCache}, очищается в начале {@link #paint(Graphics2D, int, int,
     *  boolean)}) — раскладка запрашивается много раз за кадр (сама отрисовка узла
     *  + оба конца КАЖДОЙ связи, ссылающейся на него, + хит-тест клика). */
    private final Map<SchemaNode, com.vjstb.ledscheme.service.schemalayout.NodePortLayout.Result> layoutCache =
            new IdentityHashMap<>();

    com.vjstb.ledscheme.service.schemalayout.NodePortLayout.Result nodeLayout(SchemaNode n) {
        return layoutCache.computeIfAbsent(n, node -> {
            List<com.vjstb.ledscheme.service.schemalayout.NodePortLayout.CardGroup> groups = cardGroupsOf(node);
            if (groups.isEmpty()) {
                return new com.vjstb.ledscheme.service.schemalayout.NodePortLayout.Result(List.of(), List.of(),
                        List.of(), new com.vjstb.ledscheme.service.schemalayout.NodePortLayout.Size(
                                node.getWidth(), node.getHeight()));
            }
            com.vjstb.ledscheme.model.NodeOrientation orientation = node.getOrientation() != null
                    ? node.getOrientation() : settings.activeProfile().getDefaultOrientation(mode);
            Boolean defaultCollapsed = switch (settings.activeProfile().getGroupDisplay(mode)) {
                case ALWAYS_COLLAPSED -> Boolean.TRUE;
                case ALWAYS_EXPANDED -> Boolean.FALSE;
                case AUTO -> null;
            };
            // тот же размер, что у отрисовки подписей и у AppModel.autoFitNodeToPorts —
            // иначе гнёзда разложатся под один шрифт, а подписаны будут другим
            int labelFontSize = model.effectiveNodeFontSize(node);
            var in = new com.vjstb.ledscheme.service.schemalayout.NodePortLayout.Input(mode, node.getType(),
                    orientation, groups, edges(), node.getPortPlacements(), node.isOnlyUsedPorts(), defaultCollapsed,
                    model.getInterfaceTypes(), com.vjstb.ledscheme.service.schemalayout.TextMeasure.awt(),
                    labelFontSize, labelPaddingPx());
            return com.vjstb.ledscheme.service.schemalayout.NodePortLayout.layout(in, node.getWidth(), node.getHeight());
        });
    }

    /** Размер блока, ровно вмещающий его гнёзда при ТЕКУЩИХ настройках отображения групп
     *  (свёрнутые/развёрнутые — как у {@link #nodeLayout}); {@code null}, если у блока нет
     *  карт/разъёмов (подгонять нечего: экраны, легенды, пустые блоки). */
    double[] contentFitSize(SchemaNode node) {
        if (node.getPictogram() != null) return new double[]{node.getWidth(),node.getHeight()};
        if (node.getNote() != null) return new double[]{node.getWidth(),
                Math.max(30, Math.ceil(SchemaNotes.contentHeight(node.getNote(),node.getWidth())+20))};
        List<com.vjstb.ledscheme.service.schemalayout.NodePortLayout.CardGroup> groups = cardGroupsOf(node);
        if (groups.isEmpty() || node.getType() == SchemaNodeType.SCREEN || node.isAutoPortLegend()
                || node.isAutoLineLegend()) {
            return null;
        }
        com.vjstb.ledscheme.model.NodeOrientation orientation = node.getOrientation() != null
                ? node.getOrientation() : settings.activeProfile().getDefaultOrientation(mode);
        Boolean defaultCollapsed = switch (settings.activeProfile().getGroupDisplay(mode)) {
            case ALWAYS_COLLAPSED -> Boolean.TRUE;
            case ALWAYS_EXPANDED -> Boolean.FALSE;
            case AUTO -> null;
        };
        var in = new com.vjstb.ledscheme.service.schemalayout.NodePortLayout.Input(mode, node.getType(),
                orientation, groups, edges(), node.getPortPlacements(), node.isOnlyUsedPorts(), defaultCollapsed,
                model.getInterfaceTypes(), com.vjstb.ledscheme.service.schemalayout.TextMeasure.awt(),
                model.effectiveNodeFontSize(node), labelPaddingPx());
        var size = com.vjstb.ledscheme.service.schemalayout.NodePortLayout.minimumSize(in);
        return new double[]{size.width(), size.height()};
    }

    /** «Подогнать размер» для набора блоков (запрос 2026-10-02: после перезапуска блоки
     *  оказались раздутыми под развёрнутые группы) — одна запись отмены. Возвращает число
     *  блоков, которым нашёлся размер. */
    public int fitNodesToContent(java.util.Collection<SchemaNode> nodes) {
        java.util.Map<SchemaNode, double[]> sizes = new java.util.LinkedHashMap<>();
        for (SchemaNode n : nodes) {
            double[] s = contentFitSize(n);
            if (s != null) {
                sizes.put(n, s);
            }
        }
        model.setSchemaNodesSizes(sizes);
        if (!sizes.isEmpty()) {
            onChanged.run();
            repaint();
        }
        return sizes.size();
    }

    /** Гнёзда узла НА РАМКЕ блока — отсеки карт (шапка/скобка), точки-гнёзда,
     *  строки "ещё …" при нехватке места/включённой «только задействованные» (см.
     *  {@link com.vjstb.ledscheme.service.schemalayout.NodePortLayout}, docs/
     *  schema-ports-rework/PLAN.md, задача T3.2). Координаты раскладки — в системе
     *  узла [0,w]×[0,h], здесь переводятся в абсолютные координаты холста. */
    private void drawNodeSockets(Graphics2D g2, SchemaNode n) {
        var layout = nodeLayout(n);
        double ox = n.getX(), oy = n.getY();
        Integer nodeFontSize = model.schemaNodeFontSizeOverride(n);
        double depth = horizontalDepth(n);
        for (var bay : layout.bays()) {
            drawBayBackground(g2, bay, layout.pins(), ox, oy, (int) n.getWidth(), (int) n.getHeight(), depth);
        }
        for (var bay : layout.bays()) {
            drawBay(g2, bay, layout.pins(), ox, oy, (int) n.getWidth(), (int) n.getHeight(), nodeFontSize, depth);
        }
        drawGroupBrackets(g2, layout, ox, oy, (int) n.getHeight(), nodeFontSize, depth);
        for (var pin : layout.pins()) {
            drawPin(g2, n, pin, ox, oy, nodeFontSize);
        }
        for (var overflow : layout.overflow()) {
            drawOverflow(g2, overflow, ox, oy, (int) n.getWidth(), (int) n.getHeight(), depth);
        }
    }

    /** Глубина полосы TOP/BOTTOM (две строки: номера гнёзд + скобка с названием группы) —
     *  ровно та же величина, что резервирует {@link
     *  com.vjstb.ledscheme.service.schemalayout.NodePortLayout} (масштаб от размера шрифта
     *  узла и «Отступа подписей»). Раньше отрисовка брала константу {@code
     *  HORIZONTAL_SIDE_DEPTH} = 28, а раскладка при стандартных настройках резервировала 32:
     *  скобка и название группы вставали на строку номеров гнёзд (баг-репорт со скриншотом
     *  2026-10-03, нижние карточки «Genlock (SDI)» и «Genlock Tri-Level»). */
    private double horizontalDepth(SchemaNode n) {
        return com.vjstb.ledscheme.service.schemalayout.NodePortLayout.horizontalSideDepth(
                model.effectiveNodeFontSize(n), labelPaddingPx());
    }

    /** Шрифт подписей узла для скобок/шапок/номеров TOP/BOTTOM: тот же, что у {@link #drawPin}
     *  (у отрисовки скобок собственного размера шрифта раньше не было вовсе). */
    private Font withNodeFont(Graphics2D g2, Integer nodeFontSize) {
        Font original = g2.getFont();
        if (nodeFontSize != null) {
            g2.setFont(original.deriveFont((float) nodeFontSize));
        }
        return original;
    }

    /** Общее название развёрнутой группы гнёзд на TOP/BOTTOM — рисуется ОДИН раз
     *  над/под всей группой колонок, а не на каждой (см. {@link #pinLabel}: там для
     *  TOP/BOTTOM оставлен только номер слота именно ПОТОМУ, что полное название
     *  показывает эта скобка — иначе близко стоящие колонки визуально сливались бы,
     *  докcs/schema-ports-rework/PLAN.md, задача T3.2). Группы находятся простым
     *  проходом по уже готовым пинам — соседние пины с {@code slotCount()>1} и тем
     *  же {@code CardPort} всегда идут подряд (гарантия {@link
     *  com.vjstb.ledscheme.service.schemalayout.NodePortLayout}). */
    private void drawGroupBrackets(Graphics2D g2, com.vjstb.ledscheme.service.schemalayout.NodePortLayout.Result layout,
                                    double ox, double oy, int nh, Integer nodeFontSize, double depth) {
        List<com.vjstb.ledscheme.service.schemalayout.NodePortLayout.Pin> pins = layout.pins();
        Font original = withNodeFont(g2, nodeFontSize);
        int i = 0;
        while (i < pins.size()) {
            var p = pins.get(i);
            boolean topOrBottom = p.side() == com.vjstb.ledscheme.model.NodeSide.TOP
                    || p.side() == com.vjstb.ledscheme.model.NodeSide.BOTTOM;
            if (!topOrBottom || p.slotCount() <= 1) {
                i++;
                continue;
            }
            int runEnd = i + 1;
            while (runEnd < pins.size() && pins.get(runEnd).side() == p.side() && pins.get(runEnd).port() == p.port()) {
                runEnd++;
            }
            double xStart = ox + pins.get(i).x();
            double xEnd = ox + pins.get(runEnd - 1).x();
            boolean top = p.side() == com.vjstb.ledscheme.model.NodeSide.TOP;
            // Вторая строка полосы (глубина = две строки): у TOP — под строкой номеров, у BOTTOM —
            // над ней. Скобка у верхней кромки строки, подпись сразу под скобкой.
            int bracketY = (int) Math.round(oy + (top ? depth / 2 + 1 : nh - depth + 1));
            g2.setColor(style.cardBlockHeaderText);
            g2.setStroke(new BasicStroke(1f));
            g2.drawLine((int) xStart, bracketY, (int) xEnd, bracketY);
            String label = clipToWidth(g2, p.port().getConnectorType(), (int) (xEnd - xStart) + 20);
            int tw = g2.getFontMetrics().stringWidth(label);
            g2.drawString(label, (int) ((xStart + xEnd) / 2 - tw / 2.0), bracketY + 2 + g2.getFontMetrics().getAscent());
            i = runEnd;
        }
        g2.setFont(original);
    }

    /** Рамка-подложка отсека карты — визуально выделяет границы карты внутри блока
     *  (была в дорефакторинговой версии — {@code computeSocketRects}/{@code
     *  drawCardBlockBorders}, потерялась при переходе на {@link
     *  com.vjstb.ledscheme.service.schemalayout.NodePortLayout} в T3.2; вернул
     *  обратно по отзыву пользователя: "не нравится что пропала подложка карт,
     *  обозначающая границы карточек внутри блока... облегчали чтение", реплика
     *  2026-09-17). Как и {@link #drawBay}, ничего не рисует для {@code bay.label()
     *  == null} (питание/единственная карта узла — рамка от самого блока уже
     *  достаточна). Для TOP/BOTTOM глубина фиксирована ({@link
     *  com.vjstb.ledscheme.service.schemalayout.SchemaLayoutMetrics
     *  #HORIZONTAL_SIDE_DEPTH}); для LEFT/RIGHT — по факту содержимого этого
     *  ОТСЕКА (шапка + подписи его пинов), тем же {@link FontMetrics}, что и сама
     *  отрисовка текста — без изменения публичного API раскладки ради одной
     *  декоративной рамки. */
    private void drawBayBackground(Graphics2D g2, com.vjstb.ledscheme.service.schemalayout.NodePortLayout.Bay bay,
                                    List<com.vjstb.ledscheme.service.schemalayout.NodePortLayout.Pin> pins,
                                    double ox, double oy, int nw, int nh, double sideDepth) {
        if (bay.label() == null) {
            return;
        }
        FontMetrics fm = g2.getFontMetrics();
        boolean horizontal = bay.side() == com.vjstb.ledscheme.model.NodeSide.TOP
                || bay.side() == com.vjstb.ledscheme.model.NodeSide.BOTTOM;
        g2.setColor(style.cardBlockBorder);
        g2.setStroke(new BasicStroke(1f));
        if (horizontal) {
            int depth = (int) Math.round(sideDepth);
            int y = bay.side() == com.vjstb.ledscheme.model.NodeSide.TOP ? (int) oy : (int) (oy + nh - depth);
            int x = (int) (ox + bay.alongStart());
            int w = Math.max(1, (int) (bay.alongEnd() - bay.alongStart()));
            g2.drawRect(x, y, w, depth);
        } else {
            int depth = bayDepth(fm, bay, pins);
            int x = bay.side() == com.vjstb.ledscheme.model.NodeSide.LEFT ? (int) ox : (int) (ox + nw - depth);
            int y = (int) (oy + bay.alongStart());
            int h = Math.max(1, (int) (bay.alongEnd() - bay.alongStart()));
            g2.drawRect(x, y, depth, h);
        }
    }

    /** Глубина рамки-подложки LEFT/RIGHT отсека — максимум ширины его собственных
     *  подписей (шапка карты + подписи ЕГО пинов, не всей стороны), плюс тот же
     *  отступ, что у самого текста ({@link
     *  com.vjstb.ledscheme.service.schemalayout.SchemaLayoutMetrics#LABEL_PAD}
     *  дважды — с обеих сторон подписи). */
    private int bayDepth(FontMetrics fm, com.vjstb.ledscheme.service.schemalayout.NodePortLayout.Bay bay,
                          List<com.vjstb.ledscheme.service.schemalayout.NodePortLayout.Pin> pins) {
        int max = fm.stringWidth(bay.label());
        for (var p : pins) {
            if (p.side() == bay.side() && Objects.equals(p.cardId(), bay.cardId())) {
                max = Math.max(max, fm.stringWidth(pinLabel(p)));
            }
        }
        int pad = (int) com.vjstb.ledscheme.service.schemalayout.SchemaLayoutMetrics.LABEL_PAD;
        return Math.max((int) com.vjstb.ledscheme.service.schemalayout.SchemaLayoutMetrics.VERTICAL_SIDE_DEPTH_MIN,
                max + pad * 2);
    }

    /** Шапка/скобка отсека карты — только название (текст ВСЕГДА горизонтальный,
     *  PLAN.md §2.4), без рамки-заливки: для LEFT/RIGHT — надпись у ближнего края
     *  над первым гнездом отсека; для TOP/BOTTOM — надпись со скобкой по ширине
     *  группы, второй строкой за номерами гнёзд (см. {@code SchemaLayoutMetrics
     *  .HORIZONTAL_SIDE_DEPTH}). Питание/единственная карта узла — без шапки
     *  ({@code bay.label() == null}, см. NodePortLayout). Если весь отсек TOP/BOTTOM
     *  — это ОДНА группа (развёрнутая или свёрнутая), шапку карты не рисуем вовсе:
     *  для развёрнутой группы на том же месте уже рисует скобку с названием типа
     *  разъёма {@link #drawGroupBrackets}, для свёрнутой — сам пин показывает полную
     *  подпись ("N×Тип") {@link #drawPin}; в обоих случаях шапка карты — дублирующая
     *  подпись В ТОЙ ЖЕ "второй строке" под/над гнёздами, а не отдельная полезная
     *  строка (см. DIALOG.md/PLAN.md, задача T3.2, найдено пиксельным просмотром
     *  рендера Disguise D3: сперва "Basic Set" наложилось на скобку "Ethernet Cat6"
     *  у развёрнутой группы, затем — на собственную подпись "3×Ethernet Cat6" у
     *  свёрнутой).
     *
     * <p>{@code nodeFontSize} -- {@link SchemaNode#getFontSize()} узла, если задан
     *  через контекстное меню блока («Размер шрифта…»), либо размер всей схемы
     *  («Шрифт схемы…», {@link AppModel#schemaNodeFontSizeOverride}), иначе {@code null} и
     *  используется унаследованный шрифт. Отступ — см. {@link #labelPaddingPx()}. */
    private void drawBay(Graphics2D g2, com.vjstb.ledscheme.service.schemalayout.NodePortLayout.Bay bay,
                          List<com.vjstb.ledscheme.service.schemalayout.NodePortLayout.Pin> pins,
                          double ox, double oy, int nw, int nh, Integer nodeFontSize, double sideDepth) {
        if (bay.label() == null) {
            return;
        }
        boolean topOrBottom = bay.side() == com.vjstb.ledscheme.model.NodeSide.TOP
                || bay.side() == com.vjstb.ledscheme.model.NodeSide.BOTTOM;
        // Название карты не рисуем, только если на её месте уже стоит скобка развёрнутой группы (то же место, наложение).
        // У свёрнутой или одногнёздной группы скобки нет — вторая строка свободна, и название карты ДОЛЖНО быть видно
        // (баг-репорт 2026-11-15: «перетащил MVR-карту вниз — пропало название»).
        if (topOrBottom && baySpanIsSingleGroup(pins, bay) && singleGroupHasBracket(pins, bay)) {
            return;
        }
        int pad = labelPaddingPx();
        Font original = g2.getFont();
        if (nodeFontSize != null) {
            g2.setFont(original.deriveFont((float) nodeFontSize));
        }
        g2.setColor(style.cardBlockHeaderText);
        switch (bay.side()) {
            case LEFT -> {
                String clipped = clipToWidth(g2, bay.label(), nw - 16 - pad * 2);
                g2.drawString(clipped, (int) ox + 4 + pad, bayHeaderBaseline(g2, oy, bay));
            }
            case RIGHT -> {
                String clipped = clipToWidth(g2, bay.label(), nw - 16 - pad * 2);
                int w = g2.getFontMetrics().stringWidth(clipped);
                g2.drawString(clipped, (int) (ox + nw) - 4 - pad - w, bayHeaderBaseline(g2, oy, bay));
            }
            case TOP, BOTTOM -> {
                String clipped = clipToWidth(g2, bay.label(), (int) (bay.alongEnd() - bay.alongStart()));
                int tw = g2.getFontMetrics().stringWidth(clipped);
                int textX = (int) (ox + (bay.alongStart() + bay.alongEnd()) / 2 - tw / 2.0);
                boolean top = bay.side() == com.vjstb.ledscheme.model.NodeSide.TOP;
                int bracketY = (int) Math.round(oy + (top ? sideDepth / 2 + 1 : nh - sideDepth + 1));
                int textY = bracketY + 2 + g2.getFontMetrics().getAscent();
                g2.setStroke(new BasicStroke(1f));
                g2.drawLine((int) (ox + bay.alongStart()), bracketY, (int) (ox + bay.alongEnd()), bracketY);
                g2.drawString(clipped, textX, textY);
            }
        }
        g2.setFont(original);
    }

    /** Базовая линия шапки карты на LEFT/RIGHT: от верхней рамки отсека — внутренний отступ
     *  + ascent ТЕКУЩЕГО шрифта (запрос 2026-10-01, «заголовки карт сдвинулись»: прежнее
     *  фиксированное «+9» подбиралось под один размер шрифта, у крупного/serif-шрифта текст
     *  садился ровно на верхнюю линию рамки). Шапка занимает строку {@code BAY_HEADER_STEP},
     *  поэтому baseline не уходит ниже неё. */
    private static int bayHeaderBaseline(Graphics2D g2,
            double oy, com.vjstb.ledscheme.service.schemalayout.NodePortLayout.Bay bay) {
        FontMetrics fm = g2.getFontMetrics();
        double frameTop = oy + bay.alongStart();
        return (int) Math.round(frameTop + com.vjstb.ledscheme.service.schemalayout.SchemaLayoutMetrics.BAY_PAD
                + fm.getAscent());
    }

    /** {@code true}, если ВСЕ пины отсека (та же сторона и та же карта, что у
     *  {@code bay}) принадлежат ОДНОЙ группе {@link CardPort} — см. javadoc {@link
     *  #drawBay} про то, почему в этом случае шапку карты не рисуем. */
    private static boolean baySpanIsSingleGroup(
            List<com.vjstb.ledscheme.service.schemalayout.NodePortLayout.Pin> pins,
            com.vjstb.ledscheme.service.schemalayout.NodePortLayout.Bay bay) {
        CardPort sole = null;
        for (var p : pins) {
            if (p.side() != bay.side() || !Objects.equals(p.cardId(), bay.cardId())) {
                continue;
            }
            if (sole == null) {
                sole = p.port();
            } else if (sole != p.port()) {
                return false;
            }
        }
        return sole != null;
    }

    /** У единственной группы отсека есть скобка с названием типа разъёма ({@link #drawGroupBrackets} рисует её при
     *  {@code slotCount > 1}) — тогда вторая строка занята и шапку карты рисовать нельзя. */
    private static boolean singleGroupHasBracket(
            List<com.vjstb.ledscheme.service.schemalayout.NodePortLayout.Pin> pins,
            com.vjstb.ledscheme.service.schemalayout.NodePortLayout.Bay bay) {
        for (var p : pins) {
            if (p.side() == bay.side() && Objects.equals(p.cardId(), bay.cardId()) && p.slotCount() > 1) {
                return true;
            }
        }
        return false;
    }

    /** {@code nodeFontSize} -- см. class-javadoc {@link #drawBay}: тот же принцип,
     *  применяется к подписи этого гнезда. */
    private void drawPin(Graphics2D g2, SchemaNode node, com.vjstb.ledscheme.service.schemalayout.NodePortLayout.Pin pin,
                          double ox, double oy, Integer nodeFontSize) {
        int cx = (int) Math.round(ox + pin.x());
        int cy = (int) Math.round(oy + pin.y());
        boolean hovered = hoveredSocket != null && hoveredSocket.node() == node && hoveredSocket.port() == pin.port();
        g2.setColor(content.socketFill(pin.port(), pin.direction(), pin.slotIndex(), pin.slotCount() == 1));
        g2.fillOval(cx - PIN_DOT_D / 2, cy - PIN_DOT_D / 2, PIN_DOT_D, PIN_DOT_D);
        g2.setColor(hovered ? style.socketRingHovered : style.socketRingDefault);
        g2.setStroke(new BasicStroke(hovered ? 2f : 1f));
        int ring = hovered ? 2 : 0;
        g2.drawOval(cx - PIN_DOT_D / 2 - ring, cy - PIN_DOT_D / 2 - ring, PIN_DOT_D + ring * 2, PIN_DOT_D + ring * 2);

        String label = pinLabel(pin);
        g2.setColor(style.socketLabelText);
        int pad = labelPaddingPx();
        Font original = g2.getFont();
        if (nodeFontSize != null) {
            g2.setFont(original.deriveFont((float) nodeFontSize));
        }
        FontMetrics fm = g2.getFontMetrics();
        switch (pin.side()) {
            case LEFT -> g2.drawString(clipToWidth(g2, label, 160), cx + PIN_DOT_D + pad,
                    cy + fm.getAscent() / 2 - 1);
            case RIGHT -> {
                String clipped = clipToWidth(g2, label, 160);
                g2.drawString(clipped, cx - PIN_DOT_D - pad - fm.stringWidth(clipped),
                        cy + fm.getAscent() / 2 - 1);
            }
            // Номера — в ПЕРВОЙ строке полосы (у самой кромки, сразу за точкой-гнездом), скобка с
            // названием группы — во второй; прежнее «PIN_DOT_D + 2 + pad» опускало цифры в
            // строку скобки (см. horizontalDepth).
            case TOP -> {
                String clipped = clipToWidth(g2, label, topBottomLabelMaxWidth(pin));
                g2.drawString(clipped, cx - fm.stringWidth(clipped) / 2,
                        cy + PIN_DOT_D / 2 + 1 + fm.getAscent());
            }
            case BOTTOM -> {
                String clipped = clipToWidth(g2, label, topBottomLabelMaxWidth(pin));
                g2.drawString(clipped, cx - fm.stringWidth(clipped) / 2, cy - PIN_DOT_D / 2 - 1 - pad);
            }
        }
        g2.setFont(original);
    }

    /** Максимальная ширина подписи пина TOP/BOTTOM — свёрнутая группа (один пин,
     *  полный текст "N×Тип") получает столько же места, сколько LEFT/RIGHT: {@link
     *  com.vjstb.ledscheme.service.schemalayout.NodePortLayout} уже зарезервировал
     *  под неё СВОЙ, достаточно широкий шаг (см. его {@code groupStep} для
     *  свёрнутых горизонтальных групп) — раньше здесь был жёстко зашит один и тот же
     *  узкий предел 40px и для длинного "1×Genlock Blackburst", и для короткого
     *  номера слота развёрнутой группы, из-за чего первое обрезалось почти всегда
     *  (баг-репорт пользователя, DIALOG.md/PLAN.md, задача T3.2). Развёрнутая группа
     *  (несколько узких колонок) по-прежнему получает узкий предел — там подпись
     *  это только номер слота, а полное название рисует {@link #drawGroupBrackets}
     *  один раз на всю группу. */
    private static int topBottomLabelMaxWidth(com.vjstb.ledscheme.service.schemalayout.NodePortLayout.Pin pin) {
        return pin.slotCount() <= 1 ? 160 : 24;
    }

    /** Подпись гнезда: "N×Тип" (свёрнуто) или "Тип #N" (развёрнуто) — см. §2.4
     *  PLAN.md. У ПИТАНИЯ дополнительно фазы и автомат («CEE 32A · 3ф · авт. 40А»,
     *  задача T3.2) — тех же полей {@link CardPort#getPhaseCount()}/{@link
     *  CardPort#getBreakerAmps()}, что уже показывает {@code
     *  PowerConnectorsConfigDialog}, просто теперь и на самой схеме, не только в
     *  диалоге комплектации. */
    private String pinLabel(com.vjstb.ledscheme.service.schemalayout.NodePortLayout.Pin pin) {
        CardPort port = pin.port();
        boolean topOrBottom = pin.side() == com.vjstb.ledscheme.model.NodeSide.TOP
                || pin.side() == com.vjstb.ledscheme.model.NodeSide.BOTTOM;
        String base;
        if (pin.slotCount() <= 1) {
            base = port.getCount() + "×" + port.getConnectorType();
        } else if (topOrBottom) {
            // TOP/BOTTOM ставит гнёзда КОЛОНКАМИ вплотную друг к другу — полная подпись
            // "Тип #N" на КАЖДОЙ колонке гарантированно налезала бы на соседние (см.
            // DIALOG.md/PLAN.md, задача T3.2, найдено пиксельным просмотром рендера
            // Blackmagic: 6 колонок "Genlock (SDI) #N" слились в нечитаемое пятно).
            // Только номер слота — общее название группы показывает {@link
            // #drawGroupBracket} ОДИН раз на всю группу, как заголовок отсека карты.
            base = String.valueOf(pin.slotIndex() + 1);
        } else {
            base = port.getConnectorType() + " #" + (pin.slotIndex() + 1);
        }
        if (mode != SchemaMode.POWER) {
            return base;
        }
        StringBuilder sb = new StringBuilder(base);
        if (port.getPhaseCount() > 1) {
            sb.append(" · ").append(port.getPhaseCount()).append(UiText.get("blockDiagram", "unit.phase"));
        }
        if (port.getBreakerAmps() != null) {
            sb.append(UiText.get("blockDiagram", "breaker")).append(formatAmps(port.getBreakerAmps())).append(UiText.get("blockDiagram", "unit.amp"));
        }
        return sb.toString();
    }

    private static String formatAmps(double v) {
        return v == Math.rint(v) ? String.valueOf((long) v) : String.valueOf(v);
    }

    private void drawOverflow(Graphics2D g2, com.vjstb.ledscheme.service.schemalayout.NodePortLayout.Overflow o,
                               double ox, double oy, int nw, int nh, double sideDepth) {
        g2.setColor(style.cardBlockHeaderText);
        switch (o.side()) {
            case LEFT -> g2.drawString(o.text(), (int) ox + 4, (int) (oy + nh) - 6);
            case RIGHT -> {
                int w = g2.getFontMetrics().stringWidth(o.text());
                g2.drawString(o.text(), (int) (ox + nw) - 4 - w, (int) (oy + nh) - 6);
            }
            case TOP -> g2.drawString(o.text(), (int) ox + 4, (int) (oy + sideDepth) - 2);
            case BOTTOM -> g2.drawString(o.text(), (int) ox + 4, (int) (oy + nh) - 2);
        }
    }

    /** Экранные координаты (центр) гнезда с указанным id разъёма — null, если
     *  разъём не найден (узел изменился/разъём удалён) или portId не задан, тогда
     *  вызывающий код обычно откатывается к привязке от узла целиком. forEdge —
     *  КАКАЯ связь запрашивает точку (null — для превью ещё не созданной связи,
     *  см. mouseDragged/CONNECT): у развёрнутой группы одному portId соответствует
     *  НЕСКОЛЬКО гнёзд — тогда нужно выбрать ИМЕННО ТО, что физически соответствует
     *  этой связи (по порядку создания среди связей на этом portId, см. {@link
     *  com.vjstb.ledscheme.service.schemalayout.SchemaUsage#edgeOrdinalForPort}), а
     *  не всегда первое — иначе несколько параллельных линий одной группы визуально
     *  сходились бы в одну точку. IN_OUT (сквозной проход) даёт РОВНО одно гнездо
     *  на слот (см. PLAN.md D-решения) — попадает в ту же ветку "одно совпадение",
     *  отдельного случая для него больше не нужно (было нужно, пока IN_OUT рисовал
     *  ДВЕ точки на гнездо). */
    Point socketPosition(SchemaNode node, String portId, SchemaEdge forEdge) {
        // Развилка MODERN/CLASSIC (docs/schema-ports-rework/PLAN.md, задача T5.5) —
        // единая точка входа для отрисовки (endpointsFor/routePoints), превью
        // соединения и хит-теста; см. socketPositionClassic в конце файла.
        return classicMode() ? socketPositionClassic(node, portId, forEdge) : socketPositionModern(node, portId, forEdge);
    }

    private Point socketPositionModern(SchemaNode node, String portId, SchemaEdge forEdge) {
        var p = pinFor(node, portId, forEdge);
        return p == null ? null : new Point((int) Math.round(node.getX() + p.x()), (int) Math.round(node.getY() + p.y()));
    }

    /** Пин раскладки для гнезда — общая логика для {@link #socketPosition} (нужна
     *  только точка) и {@link #autoRoutePoints} (нужна ещё и {@link
     *  com.vjstb.ledscheme.model.NodeSide сторона} для {@code OrthogonalRouter},
     *  docs/schema-ports-rework/PLAN.md, задача T4.4). См. javadoc {@link
     *  #socketPosition} про выбор конкретного пина у развёрнутой группы. */
    com.vjstb.ledscheme.service.schemalayout.NodePortLayout.Pin pinFor(
            SchemaNode node, String portId, SchemaEdge forEdge) {
        if (portId == null) {
            return null;
        }
        List<com.vjstb.ledscheme.service.schemalayout.NodePortLayout.Pin> matches = new ArrayList<>();
        for (var p : nodeLayout(node).pins()) {
            if (p.port().getId().equals(portId)) {
                matches.add(p);
            }
        }
        if (matches.isEmpty()) {
            return null;
        }
        if (matches.size() == 1) {
            return matches.get(0);
        }
        int ordinal = forEdge != null
                ? content.edgeOrdinal(forEdge, portId)
                : usedCount(portId, null);
        ordinal = Math.max(0, Math.min(ordinal, matches.size() - 1));
        return matches.get(ordinal);
    }

    /** Число связей, сходящихся в ОДНО свёрнутое гнездо узла (docs/schema-ports-
     *  rework/PLAN.md, D8/задача T4.3 {@link
     *  com.vjstb.ledscheme.service.schemalayout.EdgeBundles}) — 0, если гнездо не
     *  свёрнуто (тогда у раскладки несколько отдельных пинов на этот portId, см.
     *  {@link #pinFor}, и сливать нечего — у каждой связи уже свой пин) либо на
     *  него приходится меньше двух связей (пучок из одной не нужен). Найдено при
     *  разборе вопроса пользователя 2026-09-18 (DIALOG.md, реплика 5, T6.2 —
     *  «шина/Ring»): геометрия пучка (T4.3) была готова и покрыта тестами, но
     *  ни разу не вызывалась из отрисовки холста (T4.4 забыл её подключить) —
     *  этот метод и {@link #drawEdgeBundleMarkers} закрывают этот пробел, что и
     *  снимает нужду в отдельном блоке-«шине»: слияние нескольких линий уже
     *  визуально то же самое, что просили под именем "Ring". */
    private int bundleCount(SchemaNode node, String portId) {
        if (classicMode() || portId == null) {
            return 0;
        }
        int pinMatches = 0;
        for (var p : nodeLayout(node).pins()) {
            if (p.port().getId().equals(portId)) {
                pinMatches++;
            }
        }
        if (pinMatches != 1) {
            return 0;
        }
        int count = bundledEdges(node, portId).size();
        return count >= 2 ? count : 0;
    }

    /** Связи пучка узла {@code node}/{@code portId} — те же условия отбора, что
     *  {@link #bundleCount}, но нужны сами связи (для маршрутов/общей подписи), не
     *  только их число. НЕ проверяет "гнездо свёрнуто в один пин" (это уже сделано
     *  в {@link #bundleCount}) — вызывающий код сам решает, что делать с < 2. */
    private List<SchemaEdge> bundledEdges(SchemaNode node, String portId) {
        List<SchemaEdge> result = new ArrayList<>();
        for (SchemaEdge e : edges()) {
            boolean asFrom = node.getId().equals(e.getFromNodeId()) && portId.equals(e.getFromPortId());
            boolean asTo = node.getId().equals(e.getToNodeId()) && portId.equals(e.getToPortId());
            if (asFrom || asTo) {
                result.add(e);
            }
        }
        return result;
    }

    /** Маршрут связи, развёрнутый так, чтобы индекс 0 был В ГНЕЗДЕ узла {@code node} —
     *  у самой связи это гнездо может быть и НАЧАЛОМ, и КОНЦОМ маршрута (см. {@link
     *  #routePoints}: индекс 0 всегда у {@code fromNode}). Нужно, чтобы передать все
     *  маршруты пучка в {@link com.vjstb.ledscheme.service.schemalayout.EdgeBundles
     *  #divergencePoint} "от одного и того же гнезда". */
    private List<double[]> normalizedRouteFromNode(SchemaEdge edge, SchemaNode node) {
        List<double[]> pts = routePoints(edge);
        if (pts == null || pts.isEmpty()) {
            return List.of();
        }
        if (node.getId().equals(edge.getFromNodeId())) {
            return pts;
        }
        List<double[]> reversed = new ArrayList<>(pts);
        java.util.Collections.reverse(reversed);
        return reversed;
    }

    /** Общий тип кабеля пучка — {@link SchemaEdge#getWireType()}, если у ВСЕХ
     *  подписанных связей пучка один и тот же (непустые сравниваются по trim()),
     *  {@code null} — если хотя бы две подписанные связи расходятся типом (тогда
     *  общая подпись не имеет смысла, каждый кабель подписывается отдельно, как
     *  раньше). Связи БЕЗ подписи (wireType == null) не мешают — пучок остаётся
     *  "общим" (просто ещё не подписан целиком), см. {@link #bundleLabelEditable}. */
    private static String sharedWireType(List<SchemaEdge> bundle) {
        String type = null;
        for (SchemaEdge e : bundle) {
            String t = e.getWireType();
            if (t == null || t.isBlank()) {
                continue;
            }
            String trimmed = t.trim();
            if (type == null) {
                type = trimmed;
            } else if (!type.equals(trimmed)) {
                return null;
            }
        }
        return type;
    }

    /** Общий размер шрифта пучка — {@link SchemaEdge#getFontSize()}, если у ВСЕХ
     *  связей пучка, у которых он вообще задан, одно и то же значение; {@code null}
     *  — ничей размер не задан ИЛИ они расходятся (тогда чип рисуется стандартным
     *  {@link #EDGE_FONT}, как обычная связь без своего размера). Задаётся через
     *  {@link #setSchemaEdgesFontSize} на пункт «Размер шрифта…» контекстного меню
     *  чипа шины (запрос пользователя 2026-09-30: "для плашки шины недоступно
     *  изменение высоты шрифта"). */
    private static Integer sharedFontSize(List<SchemaEdge> bundle) {
        Integer size = null;
        for (SchemaEdge e : bundle) {
            Integer s = e.getFontSize();
            if (s == null) {
                continue;
            }
            if (size == null) {
                size = s;
            } else if (!size.equals(s)) {
                return null;
            }
        }
        return size;
    }

    /** true — подпись ЭТОЙ связи не нужно показывать отдельным чипом: связь входит
     *  в пучок (см. {@link #bundleCount}), у которого уже ЕСТЬ общая подпись (см.
     *  {@link #sharedWireType}) — та подпись уже показана единым чипом на стволе
     *  пучка (см. {@link #drawEdgeBundleMarkers}), повторять её на КАЖДОЙ отдельной
     *  связи избыточно (запрос пользователя 2026-09-30: "если я подписал чип шины,
     *  чипы отдельных линий... нужно скрывать"). Симметрично: как только хотя бы
     *  одна связь пучка получает СВОЙ, отличный от общего, тип (обычным меню связи)
     *  — {@link #sharedWireType} пучка становится {@code null}, подавление снимается
     *  само собой ("если пользователь руками выставит чип отдельной линии — чип
     *  шины скрыть" — тут же перестаёт быть единым и общий чип, см. {@link
     *  #bundleLabelText}/{@code editable} в {@link #drawEdgeBundleMarkers}). */
    private boolean suppressedByBundleLabel(SchemaEdge edge) {
        return suppressedByBundleLabelAtEnd(edge, edge.getFromNodeId(), edge.getFromPortId())
                || suppressedByBundleLabelAtEnd(edge, edge.getToNodeId(), edge.getToPortId());
    }

    boolean visibleEdgeLabel(SchemaEdge edge, String display) {
        return classicMode() || (display != null && !display.isEmpty() && !suppressedByBundleLabel(edge));
    }

    private boolean suppressedByBundleLabelAtEnd(SchemaEdge edge, String nodeId, String portId) {
        if (portId == null) {
            return false;
        }
        SchemaNode node = nodeById(nodeId);
        return node != null && busMerged(node, portId);
    }

    /** Шина гнезда ОБЪЕДИНЕНА пользователем (запрос 2026-10-01, «подпись шины —
     *  опциональная»): в пучке 2+ связей И гнездо помечено {@link SchemaNode#isBusMerged}.
     *  Пока не объединено — каждая связь рисуется и подписывается отдельно, рядом с
     *  гнездом остаётся лишь значок «×N» с меню «Объединить в шину». */
    private boolean busMerged(SchemaNode node, String portId) {
        return node.isBusMerged(portId) && bundleCount(node, portId) >= 2;
    }

    /** Можно ли подписать пучок ОДНИМ чипом — да, если связи ещё вовсе не
     *  подписаны (чистый лист, только предстоит указать тип целиком) ИЛИ уже
     *  подписаны ОДНИМ и тем же типом; нет — если хотя бы две связи пучка уже
     *  подписаны РАЗНЫМИ типами (запрос пользователя 2026-09-30: "если разные —
     *  подпишет каждый кабель отдельно", как обычным меню связи). */
    private static boolean bundleLabelEditable(List<SchemaEdge> bundle) {
        String type = null;
        for (SchemaEdge e : bundle) {
            String t = e.getWireType();
            if (t == null || t.isBlank()) {
                continue;
            }
            String trimmed = t.trim();
            if (type == null) {
                type = trimmed;
            } else if (!type.equals(trimmed)) {
                return false;
            }
        }
        return true;
    }

    /** "N×Тип[, Lм]" для чипа шины — N это СУММА {@code wireCount} всех связей
     *  пучка (реальное число проводов: каждая связь и сама может нести несколько
     *  одинаковых, не только одну на пучок), метраж показан, только если у ВСЕХ
     *  связей пучка один и тот же (иначе неясно, какой из них показать). Неподписанная
     *  связь пучка считается за один кабель общего типа пучка — спецификация считает так
     *  же ({@code SceneSpecCalc#wiresOf}, баг-репорт 2026-10-03, проект «Лемана»). */
    private static String bundleLabelText(List<SchemaEdge> bundle, String sharedType) {
        int totalCount = 0;
        Double sharedLength = null;
        boolean lengthConsistent = true;
        for (SchemaEdge e : bundle) {
            Integer c = e.getWireCount();
            totalCount += c != null && c > 0 ? c : 1;
            Double len = e.getLengthM();
            if (sharedLength == null) {
                sharedLength = len;
            } else if (len == null || Math.abs(len - sharedLength) > 1e-6) {
                lengthConsistent = false;
            }
        }
        StringBuilder sb = new StringBuilder();
        sb.append(totalCount).append('×').append(sharedType);
        if (lengthConsistent && sharedLength != null && sharedLength > 0) {
            sb.append(", ").append(UiKit.fmt(sharedLength)).append(UiText.get("blockDiagram", "unit.meter"));
        }
        return sb.toString();
    }

    /** Рисует общий маркер для каждого гнезда узла {@code node}, в которое сходится
     *  2+ связи (см. {@link #bundleCount}) — один раз на гнездо, а не на связь
     *  (иначе подпись повторялась бы N раз друг на друге). Индивидуальные маршруты
     *  связей при этом не меняются — они и так сходятся в ту же самую точку (общий
     *  пин свёрнутой группы). Маркер стоит не у самого гнезда фиксированным
     *  коротким "усом", а в точке РЕАЛЬНОГО расхождения маршрутов (см. {@link
     *  com.vjstb.ledscheme.service.schemalayout.EdgeBundles#commonPrefix}), а сам
     *  общий участок дополнительно обведён пунктиром акцентного цвета ПОВЕРХ
     *  обычных (цветных) линий связей — запрос пользователя 2026-09-30: "индикация
     *  шины — синяя линия/пунктир — шла до точки расхождения линий", а не была
     *  одной точкой у гнезда. Когда все связи пучка либо ещё не подписаны, либо
     *  подписаны ОДНИМ и тем же типом (см. {@link #bundleLabelEditable}) — маркер
     *  рисуется как настоящий кликабельный чип (см. {@link #bundleChipHits},
     *  {@link #handleRightClick}) с общей подписью "N×Тип"; иначе — как раньше,
     *  простой текст "×N" без рамки (кабели разные, шину целиком не подписать,
     *  каждая связь редактируется своим обычным меню). */
    private void drawEdgeBundleMarkers(Graphics2D g2, SchemaNode node, List<SchemaEdge> es) {
        if (classicMode()) {
            return;
        }
        Set<String> portIds = new LinkedHashSet<>();
        for (SchemaEdge edge : es) {
            if (node.getId().equals(edge.getFromNodeId()) && edge.getFromPortId() != null) {
                portIds.add(edge.getFromPortId());
            }
            if (node.getId().equals(edge.getToNodeId()) && edge.getToPortId() != null) {
                portIds.add(edge.getToPortId());
            }
        }
        for (String portId : portIds) {
            BundleMarker marker = bundleMarker(node, portId);
            if (marker == null) {
                continue;
            }
            BundleChipHit hit = marker.hit();
            boolean merged = hit.merged();
            List<double[]> prefix = marker.prefix();
            if (merged && prefix.size() >= 2) {
                g2.setColor(style.accent);
                g2.setStroke(new BasicStroke(2.5f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND, 0,
                        new float[]{6, 4}, 0));
                for (int i = 0; i < prefix.size() - 1; i++) {
                    g2.drawLine((int) Math.round(prefix.get(i)[0]), (int) Math.round(prefix.get(i)[1]),
                            (int) Math.round(prefix.get(i + 1)[0]), (int) Math.round(prefix.get(i + 1)[1]));
                }
            }
            if (merged) {
                g2.setColor(style.accent);
                int dotD = PIN_DOT_D + 4;
                g2.fillOval((int) Math.round(marker.pinX() - dotD / 2.0),
                        (int) Math.round(marker.pinY() - dotD / 2.0), dotD, dotD);
            }
            if (exporting && !merged) {
                continue; // Значок необъединённой шины нужен только для входа в меню редактора.
            }
            g2.setFont(marker.font());
            var rect = hit.rect();
            if (hit.editable()) {
                g2.setColor(marker.hasLabel() ? style.labelChipBackground : style.labelChipBackgroundEmpty);
                g2.fillRoundRect(rect.x, rect.y, rect.width, rect.height, 8, 8);
                g2.setColor(style.labelChipBorder);
                g2.setStroke(new BasicStroke(1f));
                g2.drawRoundRect(rect.x, rect.y, rect.width, rect.height, 8, 8);
                g2.setColor(marker.hasLabel() ? style.labelChipText : style.labelChipTextEmpty);
            } else {
                g2.setColor(style.mutedText);
            }
            g2.drawString(marker.text(), marker.textX(), marker.textY());
            bundleChipHits.add(hit);
        }
    }

    private record BundleMarker(BundleChipHit hit, List<double[]> prefix, double pinX, double pinY,
                                Font font, String text, boolean hasLabel, int textX, int textY) { }

    /** Одна геометрия для отрисовки, выбора мышью и расчёта полей экспортируемого листа. */
    private BundleMarker bundleMarker(SchemaNode node, String portId) {
        List<SchemaEdge> bundle = bundledEdges(node, portId);
        if (bundle.size() < 2) {
            return null;
        }
        var pin = pinFor(node, portId, null);
        if (pin == null) {
            return null;
        }
        double pinX = node.getX() + pin.x(), pinY = node.getY() + pin.y();
        List<List<double[]>> routes = new ArrayList<>();
        for (SchemaEdge edge : bundle) {
            List<double[]> route = normalizedRouteFromNode(edge, node);
            if (!route.isEmpty()) {
                routes.add(route);
            }
        }
        List<double[]> prefix = routes.size() < 2 ? List.of()
                : com.vjstb.ledscheme.service.schemalayout.EdgeBundles.commonPrefix(routes);
        double[] at = prefix.isEmpty() ? new double[]{pinX, pinY} : prefix.get(prefix.size() - 1);
        Integer size = sharedFontSize(bundle);
        if (size == null) {
            size = model.schemaEdgeFontSizeOverride(bundle.get(0));
        }
        Font font = size == null ? EDGE_FONT : EDGE_FONT.deriveFont(size.floatValue());
        FontMetrics fm = getFontMetrics(font);
        String shared = sharedWireType(bundle);
        String text = shared == null ? "×" + bundle.size() : bundleLabelText(bundle, shared);
        boolean merged = busMerged(node, portId);
        boolean editable = merged && bundleLabelEditable(bundle);
        int textX = (int) Math.round(at[0]) + 4, textY = (int) Math.round(at[1]) - 3;
        java.awt.Rectangle rect;
        if (editable) {
            int w = fm.stringWidth(text) + 14, h = fm.getHeight() + 6;
            double[] off = node.getBusLabelOffsets().get(portId);
            int x = textX + (off == null ? 0 : (int) Math.round(off[0]));
            int y = textY + 1 - h + (off == null ? 0 : (int) Math.round(off[1]));
            rect = new java.awt.Rectangle(x, y, w, h);
            textX = x + 7;
            textY = y + h - fm.getDescent() - 2;
        } else {
            rect = new java.awt.Rectangle(textX - 2, textY - fm.getAscent() - 2, fm.stringWidth(text) + 4, fm.getHeight() + 4);
        }
        var hit = new BundleChipHit(node, portId, rect, bundle, editable, merged);
        return new BundleMarker(hit, prefix, pinX, pinY, font, text, shared != null, textX, textY);
    }

    java.awt.Rectangle exportBundleLabelBounds(SchemaNode node) {
        if (node.getMergedBusPortIds().isEmpty() || classicMode() || node.getType() == SchemaNodeType.SCREEN
                || node.isAutoPortLegend() || node.isAutoLineLegend() || !hasPorts(node)) {
            return null;
        }
        java.awt.Rectangle bounds = null;
        for (String portId : node.getMergedBusPortIds()) {
            BundleMarker marker = bundleMarker(node, portId);
            if (marker != null && marker.hit().merged()) {
                var rect = marker.hit().rect();
                bounds = bounds == null ? rect : bounds.union(rect);
            }
        }
        return bounds;
    }

    /** Только для тестов — открывает {@link #bundleCount} (T4.3/T4.4 доводка, T6.2). */
    public int bundleSizeForTest(SchemaNode node, String portId) {
        return bundleCount(node, portId);
    }

    /** Только для тестов — открывает {@link #suppressedByBundleLabel}. */
    public boolean suppressedByBundleLabelForTest(SchemaEdge edge) {
        return suppressedByBundleLabel(edge);
    }

    /** Только для тестов — прямоугольник маркера пучка (см. {@link
     *  #bundleChipHits}, заполняется при отрисовке — вызывающий тест должен сперва
     *  вызвать {@link #renderImage}) для гнезда {@code node}/{@code portId},
     *  {@code null} — маркера нет вовсе (не пучок/пучок из < 2 связей). Есть и для
     *  кабелей пучка, подписанных РАЗНЫМИ типами (размер шрифта применим всегда) —
     *  см. {@link #bundleChipEditableForTest}, чтобы различить эти два случая. */
    public java.awt.Rectangle bundleChipRectForTest(SchemaNode node, String portId) {
        for (BundleChipHit hit : bundleChipHits) {
            if (hit.node() == node && hit.portId().equals(portId)) {
                return hit.rect();
            }
        }
        return null;
    }

    /** Только для тестов — {@link BundleChipHit#editable()} для гнезда {@code
     *  node}/{@code portId}, {@code null} — маркера нет вовсе (см. {@link
     *  #bundleChipRectForTest}). */
    public Boolean bundleChipEditableForTest(SchemaNode node, String portId) {
        for (BundleChipHit hit : bundleChipHits) {
            if (hit.node() == node && hit.portId().equals(portId)) {
                return hit.editable();
            }
        }
        return null;
    }

    /** Гнездо разъёма под точкой клика/курсора — учитывает только реально
     *  отрисованные (видимые) гнёзда, как и {@link #nodeLayout}. Кликабельна
     *  область {@link #SOCKET_HIT_PAD} вокруг самой точки (гнёзда лежат на рамке
     *  блока, не растянуты в строку на всю ширину, как в прежнем горизонтальном
     *  режиме — см. DIALOG.md/PLAN.md). */
    SocketHit socketAt(Point p) {
        // Развилка MODERN/CLASSIC (docs/schema-ports-rework/PLAN.md, задача T5.5) —
        // см. socketAtClassic в конце файла.
        return classicMode() ? socketAtClassic(p) : socketAtModern(p);
    }

    private SocketHit socketAtModern(Point p) {
        for (SchemaNode n : nodes()) {
            if (!hasPorts(n)) {
                continue;
            }
            int nx = (int) n.getX(), ny = (int) n.getY(), nw = (int) n.getWidth(), nh = (int) n.getHeight();
            if (p.x < nx - SOCKET_HIT_PAD || p.x > nx + nw + SOCKET_HIT_PAD
                    || p.y < ny - SOCKET_HIT_PAD || p.y > ny + nh + SOCKET_HIT_PAD) {
                continue;
            }
            for (var pin : nodeLayout(n).pins()) {
                int cx = (int) Math.round(n.getX() + pin.x());
                int cy = (int) Math.round(n.getY() + pin.y());
                if (Math.abs(p.x - cx) <= SOCKET_HIT_PAD && Math.abs(p.y - cy) <= SOCKET_HIT_PAD) {
                    return new SocketHit(n, pin.port());
                }
            }
        }
        return null;
    }

    /** Только для тестов (docs/schema-ports-rework/PLAN.md, задача T3.2, пункт
     *  приёмки "клик по пину и привязка линии совпадают с нарисованным") — открывает
     *  {@link #socketPosition} и {@link #nodeLayout} пакетному тесту без рефлексии;
     *  сама раскладка/привязка остаются приватными для остального кода. */
    /** Хит-тесты в МОДЕЛЬНЫХ координатах — страховочные тесты рефакторинга (docs/next-version/CANVAS_VIEWPORT.md, этап Р0). */
    SchemaNode nodeAtForTest(Point modelPoint) {
        return nodeAt(modelPoint);
    }

    SchemaNode resizeHandleAtForTest(Point modelPoint) {
        return resizeHandleAt(modelPoint);
    }

    SchemaEdge edgeAtForTest(Point modelPoint) {
        return edgeAt(modelPoint);
    }

    /** {@code {edge, index}} или null. */
    Object[] waypointAtForTest(Point modelPoint) {
        WaypointHit h = waypointAt(modelPoint);
        return h == null ? null : new Object[]{h.edge(), h.index()};
    }

    /** {@code {edge, wpA, wpB}} или null. */
    Object[] segmentAtForTest(Point modelPoint) {
        SegmentHit h = segmentAt(modelPoint);
        return h == null ? null : new Object[]{h.edge(), h.wpA(), h.wpB()};
    }

    /** Экранная точка → модельная при текущем масштабе. */
    Point toModelForTest(Point screenPoint) {
        return toModel(screenPoint);
    }

    Point socketPositionForTest(SchemaNode node, String portId, SchemaEdge forEdge) {
        return socketPosition(node, portId, forEdge);
    }

    /** Только для тестов — см. {@link #socketPositionForTest}. */
    com.vjstb.ledscheme.service.schemalayout.NodePortLayout.Result nodeLayoutForTest(SchemaNode node) {
        return nodeLayout(node);
    }

    /** Только для тестов (docs/schema-ports-rework/PLAN.md, задача T4.4) — открывает
     *  {@link #routePoints} (переключение AUTO/MANUAL/STRAIGHT, ортогональная
     *  трассировка). */
    List<double[]> routePointsForTest(SchemaEdge edge) {
        return routePoints(edge);
    }

    /** Только для тестов — открывает {@link #materializeAutoRouteIfNeeded} (T4.4:
     *  "перетаскивание излома у AUTO-связи превращает её в MANUAL"). */
    void materializeAutoRouteIfNeededForTest(SchemaEdge edge) {
        materializeAutoRouteIfNeeded(edge);
    }

    /** Только для тестов — открывает {@link #keepOrthogonalWaypointsForNode} (T4.4:
     *  режим «ортогональные связи» при переносе блока). */
    void keepOrthogonalWaypointsForNodeForTest(SchemaNode node) {
        keepOrthogonalWaypointsForNode(node);
    }

    /** Только для тестов — открывает {@link #edgeDefaultColor} (T4.4/D9: разрешение
     *  цвета связи без пользовательского {@code edge.getColor()}). */
    Color edgeDefaultColorForTest(SchemaEdge edge) {
        return edgeDefaultColor(edge);
    }

    /** Только для тестов — открывает {@link #autoDashedForPrintSync} (T6.1). */
    public boolean autoDashedForPrintSyncForTest(SchemaEdge edge) {
        return autoDashedForPrintSync(edge);
    }

    /** Только для тестов — открывает {@link #shouldShowEmptyLabelChip} (T4.5/D14). */
    boolean shouldShowEmptyLabelChipForTest(SchemaEdge edge, boolean selected) {
        return shouldShowEmptyLabelChip(edge, selected);
    }

    /** Только для тестов — имитирует наведение курсора на связь (см. {@link
     *  #hoveredEdge}) без реальных мышиных событий. */
    void setHoveredEdgeForTest(SchemaEdge edge) {
        this.hoveredEdge = edge;
    }

    /** Только для тестов — имитирует состояние "идёт экспорт" (см. {@link
     *  #exporting}) без вызова {@link #renderImage}, который сбрасывает флаг сразу
     *  по завершении отрисовки и не даёт проверить его эффект отдельно. */
    void setExportingForTest(boolean exporting) {
        this.exporting = exporting;
    }

    Point socketPositionClassic(SchemaNode node, String portId, SchemaEdge forEdge) {
        return classic.socketPositionClassic(node, portId, forEdge);
    }

    SocketHit socketAtClassic(Point p) {
        return classic.socketAtClassic(p);
    }

    void paintClassic(Graphics2D g2, int width, int height, boolean renderScreenWiring) {
        classic.paintClassic(g2, width, height, renderScreenWiring);
    }

    /** Только для тестов (docs/schema-ports-rework/PLAN.md, задача T5.5) —
     *  открывает {@link #socketPositionClassic}. */
    Point socketPositionClassicForTest(SchemaNode node, String portId, SchemaEdge forEdge) {
        return socketPositionClassic(node, portId, forEdge);
    }

    /** Только для тестов — открывает {@link #socketAtClassic}, но возвращает
     *  найденный {@link CardPort} (публичный тип модели), а не приватный {@code
     *  SocketHit} — он недоступен по имени вызывающему тесту в другом файле
     *  того же пакета. {@code null}, если под точкой ничего не нашлось. */
    CardPort socketAtClassicPortForTest(Point p) {
        SocketHit hit = socketAtClassic(p);
        return hit == null ? null : hit.port();
    }

    /** Только для тестов — узел, которому принадлежит гнездо под точкой в
     *  классической раскладке (см. {@link #socketAtClassicPortForTest}). */
    SchemaNode socketAtClassicNodeForTest(Point p) {
        SocketHit hit = socketAtClassic(p);
        return hit == null ? null : hit.node();
    }

    static String clipToWidth(Graphics2D g2, String text, int maxWidth) {
        FontMetrics fm = g2.getFontMetrics();
        String s = text;
        if (fm.stringWidth(s) > maxWidth) {
            while (s.length() > 1 && fm.stringWidth(s + "…") > maxWidth) {
                s = s.substring(0, s.length() - 1);
            }
            s = s + "…";
        }
        return s;
    }

    static void drawClipped(Graphics2D g2, String text, int x, int y, int maxWidth) {
        g2.drawString(clipToWidth(g2, text, maxWidth), x, y);
    }

    /** Индексы сегментов расширенной ломаной {@code [i, i+1)}, на которых нужно
     *  нарисовать стрелку направления (docs/schema-ports-rework/PLAN.md, задача
     *  T4.5, D15) — {@link ArrowPlacement#SEGMENTS}: все, кроме лежащих под дугой
     *  мостика; {@link ArrowPlacement#TARGET} (по умолчанию): ровно один — ПОСЛЕДНИЙ
     *  (ближайший к приёмнику) НЕ-дуговой сегмент, если такой есть. Чистая функция —
     *  без Graphics2D, чтобы тест мог проверить набор индексов напрямую (флагом
     *  отрисовки, не OCR по итоговой картинке, см. критерий приёмки T4.5). */
    private static List<Integer> arrowSegmentIndices(int pointCount, boolean[] onArc, ArrowPlacement placement) {
        List<Integer> indices = new ArrayList<>();
        if (placement == ArrowPlacement.SEGMENTS) {
            for (int i = 0; i < pointCount - 1; i++) {
                if (!onArc[i]) {
                    indices.add(i);
                }
            }
        } else {
            for (int i = pointCount - 2; i >= 0; i--) {
                if (!onArc[i]) {
                    indices.add(i);
                    break;
                }
            }
        }
        return indices;
    }

    /** Только для тестов — см. {@link #arrowSegmentIndices}. */
    static List<Integer> arrowSegmentIndicesForTest(int pointCount, boolean[] onArc, ArrowPlacement placement) {
        return arrowSegmentIndices(pointCount, onArc, placement);
    }

    static void drawArrow(Graphics2D g2, double ax, double ay, double bx, double by) {
        double dx = bx - ax, dy = by - ay;
        double len = Math.hypot(dx, dy);
        // Стрелка рисуется на каждом сегменте маршрута; на совсем коротком стубе
        // (между близким изломом и гнездом) треугольник был бы длиннее самого
        // сегмента — такие пропускаем.
        if (len < 14) {
            return;
        }
        double ux = dx / len, uy = dy / len;
        double tipX = ax + ux * (len / 2 + 6), tipY = ay + uy * (len / 2 + 6);
        double backX = ax + ux * (len / 2 - 6), backY = ay + uy * (len / 2 - 6);
        double leftX = backX - uy * 5, leftY = backY + ux * 5;
        double rightX = backX + uy * 5, rightY = backY - ux * 5;
        int[] xs = {(int) tipX, (int) leftX, (int) rightX};
        int[] ys = {(int) tipY, (int) leftY, (int) rightY};
        g2.fillPolygon(xs, ys, 3);
    }

    /** Цвет заливки по типу узла — для меню "Изменить тип" (пункт контекстного
     *  меню, не сама схема): всегда "Экранный" пресет, независимо от активного
     *  оформления схемы ({@link SchemaStyle#print()}) — это чисто UI-переключатель
     *  типа, а не элемент самой схемы (docs/schema-ports-rework/PLAN.md, задача T3.1). */
    static Color nodeColor(SchemaNodeType type) {
        return SchemaStyle.screen().nodeFill(type);
    }
}
