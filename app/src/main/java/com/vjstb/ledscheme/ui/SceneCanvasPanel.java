package com.vjstb.ledscheme.ui;

import com.vjstb.ledscheme.i18n.UiText;

import com.vjstb.ledscheme.model.CabinetInstance;
import com.vjstb.ledscheme.model.CabinetType;
import com.vjstb.ledscheme.model.Scene;
import com.vjstb.ledscheme.model.Screen;
import com.vjstb.ledscheme.service.AppModel;
import com.vjstb.ledscheme.service.ScreenLogic;
import com.vjstb.ledscheme.service.ScreenStats;
import com.vjstb.ledscheme.settings.SettingsManager;
import java.awt.AlphaComposite;
import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Dimension;
import java.awt.Font;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.awt.event.MouseWheelEvent;
import java.awt.image.BufferedImage;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import javax.swing.JPanel;

/**
 * Раскладка всех экранов текущей сцены по их координатам (мм) на одном холсте —
 * обзор взаимного расположения, аналог общего плана сцены.
 */
public class SceneCanvasPanel extends JPanel {

    private static final int PADDING = 40;
    private static final int PADDING_COMPACT = 10;
    private static final int PADDING_DETAIL_FIT = 16;
    private static final double DETAIL_PX_PER_MM = 0.25;
    /** Ниже этой ширины ячейки кабинета детальная сетка/цепочки уже нечитаемы —
     *  показываем упрощённый прямоугольник с названием, как в обычном обзоре. */
    private static final int DETAIL_MIN_CELL_PX = 5;
    /** Заливка сегментов фермы подвеса (см. {@link #drawRiggingTruss}) — высококонтрастный
     *  светло-серый ("металл"), фиксированный (не переключается темой/профилем, как {@link
     *  Palette#WARN}) — прежний {@code Palette.MUTED} на тёмном фоне почти сливался с ним
     *  (баг-репорт "ферму почти не видно"). */
    private static final Color TRUSS_FILL = new Color(0xc9d1d9);
    private final AppModel model;
    private final AgentVisuals.CanvasLayer agentVisuals;
    private final SettingsManager settings;
    private boolean compact;
    private boolean detailMode;
    private boolean detailPower;
    private boolean detailFit;
    /** Нижний предел масштаба детального вида: раньше 0.2, и большая сцена (десятки экранов) не помещалась в окно. */
    static final double MIN_DETAIL_ZOOM = 0.02;
    private double detailZoom = 1.0;
    // По умолчанию true (Питание/Сигнал/Вывод должны видеть прописанные цепочки в
    // detailMode) — но этап Сетап использует эту же панель только для перестановки/
    // масштабирования отдельных кабинетов (см. SetupStagePanel), а рендер цепочек
    // приходил "бесплатно" вместе с paintScheme, скопированным с этапа Питание —
    // баг-репорт 2026-09-16 "в сетапе режим кабинетов по отдельности не должен
    // показывать цепочки расключения".
    private boolean showChains = true;
    /** Если задан — детальный режим ("Показать все экраны сцены") становится
     *  интерактивным: клик/протяжка по кабинету АКТИВНОГО экрана прописывает
     *  цепочку через тот же контроллер, что и одиночный CanvasPanel, — раньше
     *  «показать все» был только для просмотра, прописать экран в нём было
     *  нельзя, хотя весь смысл режима был именно в этом (видеть всю сцену и
     *  осознанно распределять нагрузку между экранами). Клик по ДРУГОМУ экрану
     *  просто переключает активный, как и раньше. */
    private CanvasPanel.Controller chainController;
    private String lastDragCabId;
    /** Точки подвеса нужны только в мини-превью прерига (Сетап) — в прописи
     *  питания/сигнала (в т.ч. корнер-виджет и «показать все экраны») это уже
     *  просто лишний визуальный шум, не относящийся к текущей задаче. */
    private boolean showRiggingPoints;

    /** v3.0: ферма/точки подвеса рисуются НАД экраном, клик по этой полосе открывает
     *  панель редактирования подвеса в {@code SetupStagePanel} (см. {@link
     *  #rigLevelListener}/{@link #rigLevelAt}) для ЭТОГО экрана, а не двигает его, как
     *  обычный клик. Экран — единственный отмеченный элемент (см. class-javadoc
     *  {@link #rigLevelAt}), поэтому колбэк передаёт только сам экран, без отдельного
     *  "уровня". */
    public interface RigLevelListener {
        void onRigLevelClicked(Screen screen);
    }

    private RigLevelListener rigLevelListener;

    public void setRigLevelListener(RigLevelListener listener) {
        this.rigLevelListener = listener;
    }

    /** Клик по проекционной плоскости на холсте ({@link #setShowSurfaces}) — хозяин выбирает её в дереве проекта и
     *  открывает инспектор. Саму плоскость холст не выделяет в модели: у модели «текущей поверхности» нет (она не
     *  экран), выделение живёт в дереве Сетапа и приходит сюда через {@link #setSelectedSurfaceId}. */
    public interface SurfaceListener {
        void onSurfaceClicked(com.vjstb.ledscheme.model.ProjectionSurface surface);
    }

    /** Проекционные плоскости (v3.0) рисует только прериг Сетапа: в превью Питания/Сигнала и в экспортах цепочек им
     *  нечего делать (у них нет ячеек и цепочек), поэтому по умолчанию выключено. Когда включено, плоскости входят в
     *  габариты и масштаб подгонки под окно, рисуются прямоугольниками {@code widthMm × heightMm} в позиции
     *  {@code posXMm/posYMm} (те же мм и ось Y вниз, что у экранов), выбираются кликом и таскаются мышью. Ограничение
     *  первой версии: у перетаскивания плоскости нет Shift-прилипания к соседям (оно есть только у экранов). */
    private boolean showSurfaces;
    private String selectedSurfaceId;
    private SurfaceListener surfaceListener;
    private com.vjstb.ledscheme.model.ProjectionSurface draggingSurface;
    private double dragSurfaceStartX, dragSurfaceStartY;
    private int dragSurfacePressPxX, dragSurfacePressPxY;
    private boolean dragSurfaceMoved;

    public void setShowSurfaces(boolean show) {
        this.showSurfaces = show;
        revalidate();
        repaint();
    }

    public void setSelectedSurfaceId(String id) {
        this.selectedSurfaceId = id;
        repaint();
    }

    public void setSurfaceListener(SurfaceListener listener) {
        this.surfaceListener = listener;
    }

    /** Перетаскивание ЦЕЛОГО экрана (Task #7/v1.6) — только когда chainController
     *  не задан (т.е. этот виджет используется как прериг-превью, а не как
     *  интерактивная пропись цепочек Питания/Сигнала — там клик по экрану/кабинету
     *  уже означает совсем другое, см. mousePressed). Перетаскивание — прямая
     *  мутация live-объекта для отклика "на лету" (как и перетаскивание узла схемы/
     *  размещения канваса — SchemaCanvasPanel/CanvasEditorPanel), коммит через
     *  AppModel только один раз по отпусканию кнопки (см. mouseReleased). */
    private Screen draggingScreen;
    private double dragScreenStartX, dragScreenStartY;
    private int dragScreenPressPxX, dragScreenPressPxY;
    private boolean dragScreenMoved;

    /** Перетаскивание ОТДЕЛЬНОГО кабинета (Task #7/v1.6) — доступно только в
     *  detailMode (там вообще видны отдельные кабинеты) и тоже только когда
     *  chainController не задан. Shift во время перетаскивания — привязка к
     *  соседним (по сетке) кабинетам, см. {@link #snapCabinetOffset}. */
    private CabinetInstance draggingCabinet;
    private Screen draggingCabinetScreen;
    private double dragCabStartOffX, dragCabStartOffY;
    private int dragCabPressPxX, dragCabPressPxY;
    private boolean dragCabMoved;
    /** Направляющая привязки кабинета (см. snapCabinetOffset) — в АБСОЛЮТНЫХ мм
     *  относительно начала сетки экрана (та же система координат, что candAbsX/Y
     *  внутри snapCabinetOffset), не в экранных px — переводится в px только при
     *  отрисовке (paintComponent), где уже есть готовый screenBoxes с офсетом
     *  сетки конкретного экрана в px. null — сейчас нет привязки по этой оси. */
    private Double snapGuideAbsMmX;
    private Double snapGuideAbsMmY;

    /** v3.0: Shift-прилипание ЦЕЛОГО экрана к соседним экранам сцены (не к сетке
     *  кабинетов внутри одного экрана, см. {@link #snapCabinetOffset}) — отдельная
     *  пара направляющих ({@link #snapScreenPosition}), т.к. цель тут в АБСОЛЮТНЫХ
     *  мм сцены, а не в мм относительно сетки одного экрана, как у {@link
     *  #snapGuideAbsMmX}/{@link #snapGuideAbsMmY}. */
    private Double screenSnapGuideAbsMmX;
    private Double screenSnapGuideAbsMmY;

    /** v3.0: панорамирование средней кнопкой мыши — двигает viewport окружающего
     *  JScrollPane напрямую (та же логика, что у полосы прокрутки), работает и в
     *  compact, и в detailMode. */
    private boolean panning;
    private int panPressScreenX, panPressScreenY;
    private java.awt.Point panViewStart;

    /** v3.0: ПКМ по кабинету в detailMode (прериг, не построение цепочки) открывает
     *  радиальное меню ячейки — перенесено из убранного отдельного окна «Форма
     *  экрана» (см. {@code ShapeEditorPanel}, баг-репорт 2026-09-14 "избавляемся от
     *  отдельного окна"; ЛКМ-перетаскивание кабинета в detailMode уже было и здесь,
     *  не менялось). {@code radialMenuActive} — тот же приём защиты от click-through
     *  RadialMenu (окно-попап на части платформ не перехватывает клик мыши само,
     *  см. showCabinetRadialMenu): пока меню открыто, обычные ЛКМ-клики по холсту
     *  игнорируются, иначе клик по пункту меню дополнительно долетал бы досюда и
     *  начинал перетаскивание/скрытие ячейки под меню как побочный эффект. */
    private boolean radialMenuActive;

    /** Режим «только навигация» — для корнер-виджета превью на этапах Питание/Сигнал
     *  (см. {@code CornerPreviewHost}): виджет нужен исключительно чтобы ориентироваться
     *  в сцене при расключении, поэтому здесь НЕЛЬЗЯ ни таскать кабинеты/экраны, ни
     *  вызывать радиальное меню ячейки (баг-репорт: «в превью можно схватить и перетащить
     *  кабинеты — такого быть не должно категорически»). Вместо этого: колесо — зум
     *  (вокруг курсора), протяжка ЛКМ/средней кнопкой — панорамирование, двойной клик —
     *  сброс вида, одиночный клик без протяжки — выбрать экран под курсором. Работает
     *  только в {@code detailMode} + {@code detailFit} (см. {@link #viewTransformActive}):
     *  зум — множитель к масштабу «вписать в окно», сдвиг применяется трансформацией
     *  графики, а не через JScrollPane (панель всегда равна размеру виджета). */
    private boolean viewOnly;
    private double viewZoom = 1.0;
    private int viewPanX, viewPanY;
    private boolean viewPressed;
    private boolean viewDragged;
    private int viewPressX, viewPressY, viewPanStartX, viewPanStartY;
    private static final double VIEW_ZOOM_MAX = 8.0;

    /** Групповое выделение кабинетов в Сетапе (ветка вариантов управления, см. {@link CabinetSelectionEditor}); {@code null} —
     *  выключено, поведение холста прежнее. */
    private CabinetSelectionEditor selectionEditor;

    void disposeSelectionEditor() {
        if (selectionEditor != null) selectionEditor.dispose();
    }

    public void setSelectionEditor(CabinetSelectionEditor editor) {
        this.selectionEditor = editor;
        repaint();
    }

    /** Геометрия сетки экрана в px для редактора выделения: {@code {x0, y0, cellW, cellH}} — как у хит-теста. */
    CabinetGrid gridGeometry(Screen s) {
        double[] b = boundsMm();
        CabinetType t = model.typeOf(s);
        if (b == null || t == null) {
            return null;
        }
        double sc = scaleFor(b, getWidth(), getHeight());
        double cellW = t.getWidthMm() * sc;
        double cellH = t.getHeightMm() * sc;
        if (cellW <= 0 || cellH <= 0) {
            return null;
        }
        int padding = padding();
        return new CabinetGrid(screenGridX(s, b, sc, padding), screenGridY(s, b, sc, padding), cellW, cellH);
    }

    /** Прямоугольник кабинета в px с учётом смещения и переопределённого типа (по {@link #gridGeometry}). */
    java.awt.Rectangle cabinetRect(Screen s, CabinetInstance cab, CabinetGrid geo) {
        CabinetType t = model.typeOf(s);
        return new java.awt.Rectangle(cabX(cab, t, geo.cellW(), geo.x()), cabY(cab, t, geo.cellH(), geo.y()),
                effW(cab, t, geo.cellW()), effH(cab, t, geo.cellH()));
    }

    Screen screenAtPoint(int px, int py) {
        return screenAt(px, py);
    }

    /** Какой экран подсвечивать как «свой» (в неактивной панели «Рабочих столов» это экран панели, а не выбранный в модели). */
    private ScreenSource screens;

    public void setScreenSource(ScreenSource source) {
        this.screens = source;
    }

    public SceneCanvasPanel(AppModel model, SettingsManager settings) {
        sceneView.setScale(DETAIL_PX_PER_MM);
        this.model = model;
        this.screens = new ScreenSource(model);
        this.settings = settings;
        this.agentVisuals = new AgentVisuals.CanvasLayer(this, model, this::agentTargetBounds);
        setBackground(Palette.BG);
        MouseAdapter mouse = new MouseAdapter() {
            @Override
            public void mousePressed(MouseEvent e) {
                requestFocusInWindow();
                if (viewOnly) {
                    if (javax.swing.SwingUtilities.isLeftMouseButton(e)
                            || javax.swing.SwingUtilities.isMiddleMouseButton(e)) {
                        viewPressed = true;
                        viewDragged = false;
                        viewPressX = e.getX();
                        viewPressY = e.getY();
                        viewPanStartX = viewPanX;
                        viewPanStartY = viewPanY;
                    }
                    return;
                }
                if (javax.swing.SwingUtilities.isMiddleMouseButton(e)) {
                    java.awt.Container parent = getParent();
                    if (parent instanceof javax.swing.JViewport viewport) {
                        panning = true;
                        panPressScreenX = e.getXOnScreen();
                        panPressScreenY = e.getYOnScreen();
                        panViewStart = viewport.getViewPosition();
                        setCursor(java.awt.Cursor.getPredefinedCursor(java.awt.Cursor.MOVE_CURSOR));
                    }
                    return;
                }
                if (selectionEditor != null && detailMode && chainController == null && !radialMenuActive
                        && selectionEditor.mousePressed(e)) {
                    return;
                }
                if (javax.swing.SwingUtilities.isRightMouseButton(e)) {
                    if (detailMode && chainController != null && chainController.isChainBuilding()) {
                        // Кабинет для удаления из строящейся цепочки может принадлежать
                        // ЛЮБОМУ экрану — цепочка сигнала может физически продолжаться
                        // с одного экрана на другой, не только текущему.
                        Object[] hit = screenAndCabinetAt(e.getX(), e.getY());
                        if (hit != null && hit[1] != null) {
                            chainController.removeFromActive(((CabinetInstance) hit[1]).getId());
                        }
                    } else if (detailMode && chainController == null) {
                        // v3.0: радиальное меню ячейки (скрыть/восстановить, форма, угол,
                        // тип) — переехало сюда из убранного отдельного «Форма экрана»
                        // (баг-репорт 2026-09-14 "избавляемся от отдельного окна"), только
                        // в контексте прерига (не при построении цепочки — там ПКМ уже
                        // занят удалением из цепочки, см. ветку выше).
                        Object[] hit = screenAndCabinetAt(e.getX(), e.getY());
                        if (hit != null && hit[1] != null && !((CabinetInstance) hit[1]).isHidden()) {
                            showCabinetRadialMenu(e, (Screen) hit[0], (CabinetInstance) hit[1]);
                        } else {
                            showEmptySpaceMenu(e);
                        }
                    }
                    return;
                }
                // Перетаскивание экрана/кабинета (Task #7/v1.6) — только когда виджет
                // используется как ПРОСМОТР/ПРЕРИГ (chainController не задан); при
                // реальной интерактивной прописке цепочек (Питание/Сигнал, chainController
                // задан) клик по экрану/кабинету означает совсем другое — ветка ниже.
                if (chainController == null && javax.swing.SwingUtilities.isLeftMouseButton(e)) {
                    if (radialMenuActive) {
                        return;
                    }
                    if (showSurfaces) {
                        // Проекционная плоскость рисуется поверх экранов — и перехватывает клик раньше них.
                        com.vjstb.ledscheme.model.ProjectionSurface hitSurface = surfaceAt(e.getX(), e.getY());
                        if (hitSurface != null) {
                            selectedSurfaceId = hitSurface.getId();
                            draggingSurface = hitSurface;
                            dragSurfaceStartX = hitSurface.getPosXMm();
                            dragSurfaceStartY = hitSurface.getPosYMm();
                            dragSurfacePressPxX = e.getX();
                            dragSurfacePressPxY = e.getY();
                            dragSurfaceMoved = false;
                            if (surfaceListener != null) {
                                surfaceListener.onSurfaceClicked(hitSurface);
                            }
                            repaint();
                            return;
                        }
                    }
                    if (!detailMode && showRiggingPoints) {
                        Screen rigHit = rigLevelAt(e.getX(), e.getY());
                        if (rigHit != null) {
                            model.selectScreen(rigHit);
                            if (rigLevelListener != null) {
                                rigLevelListener.onRigLevelClicked(rigHit);
                            }
                            return;
                        }
                    }
                    if (detailMode) {
                        Object[] hit = screenAndCabinetAt(e.getX(), e.getY());
                        if (hit != null) {
                            Screen s = (Screen) hit[0];
                            CabinetInstance cab = (CabinetInstance) hit[1];
                            model.selectScreen(s);
                            if (cab != null && cab.isHidden()) {
                                // Скрытый ("удалённый") кабинет невидим — левой кнопкой его
                                // не таскаем (ни его самого, ни, раз клик всё же попал именно
                                // в его ячейку, а не мимо — экран целиком): иначе клик по
                                // пустому на вид месту молча двигал бы offsetXMm/offsetYMm
                                // невидимого кабинета, и тот появлялся бы сдвинутым при
                                // восстановлении (баг-репорт: "удалённые кабинеты не должны
                                // перемещаться"). ПКМ по этой же точке по-прежнему находит
                                // его (см. screenAndCabinetAt без фильтра по isHidden) —
                                // «Восстановить кабинет» в радиальном меню остаётся доступен.
                            } else if (cab != null) {
                                draggingCabinetScreen = s;
                                draggingCabinet = cab;
                                dragCabStartOffX = cab.getOffsetXMm();
                                dragCabStartOffY = cab.getOffsetYMm();
                                dragCabPressPxX = e.getX();
                                dragCabPressPxY = e.getY();
                                dragCabMoved = false;
                            } else {
                                draggingScreen = s;
                                dragScreenStartX = s.getPosXMm();
                                dragScreenStartY = s.getPosYMm();
                                dragScreenPressPxX = e.getX();
                                dragScreenPressPxY = e.getY();
                                dragScreenMoved = false;
                            }
                            repaint();
                        }
                        return;
                    }
                    Screen s = screenAt(e.getX(), e.getY());
                    if (s != null) {
                        model.selectScreen(s);
                        draggingScreen = s;
                        dragScreenStartX = s.getPosXMm();
                        dragScreenStartY = s.getPosYMm();
                        dragScreenPressPxX = e.getX();
                        dragScreenPressPxY = e.getY();
                        dragScreenMoved = false;
                        repaint();
                    }
                    return;
                }
                Object[] hit = detailMode ? screenAndCabinetAt(e.getX(), e.getY()) : null;
                if (hit != null) {
                    Screen s = (Screen) hit[0];
                    CabinetInstance cab = (CabinetInstance) hit[1];
                    boolean building = chainController != null && chainController.isChainBuilding();
                    if (building && cab != null) {
                        // Пока идёт построение — не переключаем активный экран даже если
                        // кликнули по кабинету ДРУГОГО экрана: цепочка сигнала может
                        // физически продолжаться туда (общий даунлинк на смежный экран).
                        lastDragCabId = cab.getId();
                        chainController.cabinetClicked(cab.getId());
                    } else if (s != model.getCurrentScreen()) {
                        model.selectScreen(s);
                    }
                    return;
                }
                Screen s = screenAt(e.getX(), e.getY());
                if (s != null) {
                    model.selectScreen(s);
                }
            }

            @Override
            public void mouseReleased(MouseEvent e) {
                if (viewOnly) {
                    if (viewPressed) {
                        viewPressed = false;
                        setCursor(java.awt.Cursor.getDefaultCursor());
                        if (!viewDragged && javax.swing.SwingUtilities.isLeftMouseButton(e)) {
                            if (e.getClickCount() >= 2) {
                                resetView();
                            } else {
                                Screen hit = screenAt(e.getX() - viewPanX, e.getY() - viewPanY);
                                if (hit != null) {
                                    model.selectScreen(hit);
                                }
                            }
                        }
                    }
                    return;
                }
                if (panning) {
                    panning = false;
                    setCursor(java.awt.Cursor.getDefaultCursor());
                    return;
                }
                if (selectionEditor != null && selectionEditor.mouseReleased(e)) {
                    return;
                }
                lastDragCabId = null;
                snapGuideAbsMmX = null;
                snapGuideAbsMmY = null;
                screenSnapGuideAbsMmX = null;
                screenSnapGuideAbsMmY = null;
                if (draggingSurface != null) {
                    com.vjstb.ledscheme.model.ProjectionSurface ps = draggingSurface;
                    draggingSurface = null;
                    if (dragSurfaceMoved) {
                        // Тот же приём, что у экрана ниже: живая правка во время протяжки уже записала итоговую
                        // позицию — возвращаем исходную, чтобы запись отмены в модели снялась ДО перетаскивания.
                        double finalX = ps.getPosXMm();
                        double finalY = ps.getPosYMm();
                        ps.setPosXMm(dragSurfaceStartX);
                        ps.setPosYMm(dragSurfaceStartY);
                        model.updateProjectionSurface(ps, UiText.get("stageCanvas", "surface.move"), () -> {
                            ps.setPosXMm(finalX);
                            ps.setPosYMm(finalY);
                        });
                    }
                    repaint();
                    return;
                }
                if (draggingScreen != null) {
                    if (dragScreenMoved) {
                        // Тот же приём, что и у перетаскивания подписи связи в общей схеме
                        // (SchemaCanvasPanel, Task #3): live-мутация во время драга уже
                        // записала в объект ИТОГОВУЮ позицию — возвращаем поле к исходному
                        // значению ПЕРЕД вызовом AppModel-метода, чтобы его pushUndo()
                        // (снимающий состояние ДО мутации) на самом деле снял состояние
                        // ДО перетаскивания, а не уже сдвинутое.
                        double finalX = draggingScreen.getPosXMm();
                        double finalY = draggingScreen.getPosYMm();
                        draggingScreen.setPosXMm(dragScreenStartX);
                        draggingScreen.setPosYMm(dragScreenStartY);
                        model.updateScreenPosition(draggingScreen, finalX, finalY);
                    }
                    draggingScreen = null;
                    repaint();
                    return;
                }
                if (draggingCabinet != null) {
                    if (dragCabMoved) {
                        double finalOffX = draggingCabinet.getOffsetXMm();
                        double finalOffY = draggingCabinet.getOffsetYMm();
                        draggingCabinet.setOffsetXMm(dragCabStartOffX);
                        draggingCabinet.setOffsetYMm(dragCabStartOffY);
                        model.updateCabinetOffset(draggingCabinet, finalOffX, finalOffY);
                    }
                    draggingCabinet = null;
                    draggingCabinetScreen = null;
                    repaint();
                }
            }

            @Override
            public void mouseDragged(MouseEvent e) {
                if (viewOnly) {
                    if (viewPressed) {
                        int dx = e.getX() - viewPressX;
                        int dy = e.getY() - viewPressY;
                        if (!viewDragged && Math.hypot(dx, dy) > 3) {
                            viewDragged = true;
                            setCursor(java.awt.Cursor.getPredefinedCursor(java.awt.Cursor.MOVE_CURSOR));
                        }
                        if (viewDragged) {
                            viewPanX = viewPanStartX + dx;
                            viewPanY = viewPanStartY + dy;
                            clampViewPan();
                            repaint();
                        }
                    }
                    return;
                }
                if (panning) {
                    java.awt.Container parent = getParent();
                    if (parent instanceof javax.swing.JViewport viewport && panViewStart != null) {
                        int dx = e.getXOnScreen() - panPressScreenX;
                        int dy = e.getYOnScreen() - panPressScreenY;
                        int nx = Math.max(0, panViewStart.x - dx);
                        int ny = Math.max(0, panViewStart.y - dy);
                        viewport.setViewPosition(new java.awt.Point(nx, ny));
                    }
                    return;
                }
                if (selectionEditor != null && selectionEditor.mouseDragged(e)) {
                    return;
                }
                if (!javax.swing.SwingUtilities.isLeftMouseButton(e)) {
                    return;
                }
                if (draggingSurface != null) {
                    double[] b = boundsMm();
                    if (b == null) {
                        return;
                    }
                    double sc = scaleFor(b, getWidth(), getHeight());
                    if (!dragSurfaceMoved
                            && Math.hypot(e.getX() - dragSurfacePressPxX, e.getY() - dragSurfacePressPxY) > 3) {
                        dragSurfaceMoved = true;
                    }
                    draggingSurface.setPosXMm(dragSurfaceStartX + (e.getX() - dragSurfacePressPxX) / sc);
                    draggingSurface.setPosYMm(dragSurfaceStartY + (e.getY() - dragSurfacePressPxY) / sc);
                    repaint();
                    return;
                }
                if (draggingScreen != null) {
                    double[] b = boundsMm();
                    if (b == null) {
                        return;
                    }
                    double sc = scaleFor(b, getWidth(), getHeight());
                    double dxMm = (e.getX() - dragScreenPressPxX) / sc;
                    double dyMm = (e.getY() - dragScreenPressPxY) / sc;
                    if (!dragScreenMoved && Math.hypot(e.getX() - dragScreenPressPxX, e.getY() - dragScreenPressPxY) > 3) {
                        dragScreenMoved = true;
                    }
                    double candidateX = dragScreenStartX + dxMm;
                    double candidateY = dragScreenStartY + dyMm;
                    if (e.isShiftDown()) {
                        double[] snapped = snapScreenPosition(draggingScreen, candidateX, candidateY, sc);
                        candidateX = snapped[0];
                        candidateY = snapped[1];
                    } else {
                        screenSnapGuideAbsMmX = null;
                        screenSnapGuideAbsMmY = null;
                    }
                    draggingScreen.setPosXMm(candidateX);
                    draggingScreen.setPosYMm(candidateY);
                    repaint();
                    return;
                }
                if (draggingCabinet != null) {
                    double[] b = boundsMm();
                    if (b == null) {
                        return;
                    }
                    double sc = scaleFor(b, getWidth(), getHeight());
                    double dxMm = (e.getX() - dragCabPressPxX) / sc;
                    double dyMm = (e.getY() - dragCabPressPxY) / sc;
                    if (!dragCabMoved && Math.hypot(e.getX() - dragCabPressPxX, e.getY() - dragCabPressPxY) > 3) {
                        dragCabMoved = true;
                    }
                    double candidateOffX = dragCabStartOffX + dxMm;
                    double candidateOffY = dragCabStartOffY + dyMm;
                    if (e.isShiftDown()) {
                        double[] snapped = snapCabinetOffset(draggingCabinetScreen, draggingCabinet,
                                candidateOffX, candidateOffY, sc);
                        candidateOffX = snapped[0];
                        candidateOffY = snapped[1];
                    } else {
                        snapGuideAbsMmX = null;
                        snapGuideAbsMmY = null;
                    }
                    draggingCabinet.setOffsetXMm(candidateOffX);
                    draggingCabinet.setOffsetYMm(candidateOffY);
                    repaint();
                    return;
                }
                if (!detailMode || chainController == null || !chainController.isChainBuilding()) {
                    return;
                }
                Object[] hit = screenAndCabinetAt(e.getX(), e.getY());
                if (hit == null) {
                    return;
                }
                // Как и в mousePressed — протяжка может продолжить цепочку на другой
                // экран, поэтому кабинет не ограничен текущим активным экраном.
                CabinetInstance cab = (CabinetInstance) hit[1];
                if (cab != null && !cab.getId().equals(lastDragCabId)) {
                    lastDragCabId = cab.getId();
                    chainController.cabinetClicked(cab.getId());
                }
            }

            @Override
            public void mouseMoved(MouseEvent e) {
                if (!detailMode || chainController == null) {
                    return;
                }
                Object[] hit = screenAndCabinetAt(e.getX(), e.getY());
                CabinetInstance cab = hit != null ? (CabinetInstance) hit[1] : null;
                chainController.cabinetHovered(cab != null ? cab.getId() : null);
            }

            @Override
            public void mouseWheelMoved(MouseWheelEvent e) {
                if (viewOnly) {
                    zoomViewAt(e.getX(), e.getY(), Math.pow(1.15, -e.getPreciseWheelRotation()));
                    return;
                }
                if (stableViewInUse() && e.isControlDown()) {
                    zoomSceneAt(e.getPoint(), Math.pow(1.1, -e.getPreciseWheelRotation()));
                    e.consume();
                } else if (getParent() != null) {
                    getParent().dispatchEvent(e);
                }
            }
        };
        addMouseListener(mouse);
        addMouseMotionListener(mouse);
        addMouseWheelListener(mouse);
    }

    /** Включает интерактивную прописку цепочек в детальном режиме "Показать все
     *  экраны сцены" — вызывается только из Power/Signal StagePanel, где есть
     *  реальный ChainInteractionController; для мини-превью прерига/корнер-виджета
     *  не вызывается вовсе (остаются только для просмотра, как раньше). */
    public void setChainController(CanvasPanel.Controller controller) {
        this.chainController = controller;
        setFocusable(controller != null);
    }

    /** См. javadoc поля {@link #viewOnly}. */
    public void setViewOnly(boolean viewOnly) {
        this.viewOnly = viewOnly;
        viewPressed = false;
        resetView();
    }

    /** Зум/сдвиг вида применяются только в режиме «только навигация» поверх «вписать
     *  в окно» (корнер-виджет), в остальных режимах масштаб считается как раньше. */
    private boolean viewTransformActive() {
        return viewOnly && detailMode && detailFit;
    }

    /** Возврат к виду «вся сцена целиком» (двойной клик по виджету). */
    public void resetView() {
        viewZoom = 1.0;
        viewPanX = 0;
        viewPanY = 0;
        repaint();
    }

    /** Множитель зума вокруг точки (px, py) виджета — точка под курсором остаётся на
     *  месте: паддинг не масштабируется, поэтому «начало» контента — это {@code padding()},
     *  а не 0. */
    private void zoomViewAt(int px, int py, double factor) {
        double newZoom = Math.max(1.0, Math.min(VIEW_ZOOM_MAX, viewZoom * factor));
        double k = newZoom / viewZoom;
        if (k == 1.0) {
            return;
        }
        int p = padding();
        viewPanX = (int) Math.round(px - p - (px - viewPanX - p) * k);
        viewPanY = (int) Math.round(py - p - (py - viewPanY - p) * k);
        viewZoom = newZoom;
        clampViewPan();
        repaint();
    }

    /** Не даёт увести сцену за пределы виджета: контент (масштаб {@link #scaleFor} уже
     *  включает зум) всегда остаётся в пределах [размер виджета − размер контента, 0]. */
    private void clampViewPan() {
        double[] b = boundsMm();
        if (b == null || viewZoom == 1.0) {
            viewPanX = 0;
            viewPanY = 0;
            return;
        }
        double sc = scaleFor(b, getWidth(), getHeight());
        int p = padding();
        int contentW = (int) Math.round((b[2] - b[0]) * sc) + p * 2;
        int contentH = (int) Math.round((b[3] - b[1]) * sc) + p * 2;
        viewPanX = Math.max(Math.min(0, getWidth() - contentW), Math.min(0, viewPanX));
        viewPanY = Math.max(Math.min(0, getHeight() - contentH), Math.min(0, viewPanY));
    }

    /** См. javadoc поля {@link #showChains}. */
    public void setShowChains(boolean show) {
        this.showChains = show;
    }

    /** Экран и (если попали внутрь его сетки) конкретный кабинет под точкой — для
     *  интерактивной прописки из общего обзора сцены. Кабинет в результате может
     *  быть null (попали на экран, но не на кабинет — паддинг сетки/ячейка скрыта). */
    private Object[] screenAndCabinetAt(int px, int py) {
        Scene scene = model.getCurrentScene();
        double[] b = boundsMm();
        if (scene == null || b == null) {
            return null;
        }
        double sc = scaleFor(b, getWidth(), getHeight());
        int padding = padding();
        for (Screen s : scene.getScreens()) {
            CabinetType t = model.typeOf(s);
            if (t == null) {
                continue;
            }
            double cellW = t.getWidthMm() * sc;
            double cellH = t.getHeightMm() * sc;
            if (cellW <= 0 || cellH <= 0) {
                continue;
            }
            // Расширенный бокс (см. screenBoxPx) — та же грубая отбраковка "попал ли
            // курсор в экран вообще", что рисует paint(), иначе кабинет, вытащенный
            // свободным смещением ЗА номинальную сетку, был бы виден, но недоступен
            // для клика/перетаскивания (баг-репорт).
            int[] box = screenBoxPx(s, t, b, sc, padding, true);
            if (px >= box[0] && px <= box[0] + box[2] && py >= box[1] && py <= box[1] + box[3]) {
                int gridX = screenGridX(s, b, sc, padding);
                int gridY = screenGridY(s, b, sc, padding);
                CabinetInstance cab = cabinetAtPoint(s, t, px, py, cellW, cellH, gridX, gridY);
                return new Object[]{s, cab};
            }
        }
        return null;
    }

    /** Кабинет экрана под точкой — линейный перебор с учётом свободного мм-смещения
     *  ячейки (Task #7/v1.6): при офсете ячейка может физически оказаться не там, где
     *  её кладёт голая формула row*cellH/col*cellW (та годится лишь для грубой
     *  отбраковки экрана целиком, см. вызывающий код выше), поэтому точный кабинет
     *  под курсором ищем перебором актуальных прямоугольников — экраны обычно от
     *  единиц до сотен кабинетов, перебор на глаз не заметен. */
    private CabinetInstance cabinetAtPoint(Screen s, CabinetType t, int px, int py,
                                            double cellW, double cellH, int offX, int offY) {
        // Перебор С КОНЦА: кабинет, стоящий позже в списке, рисуется позже, то есть
        // сверху — при наложении хватается именно видимый верхний, а не тот, что под ним.
        // Габаритный прямоугольник даёт только запасной вариант: у треугольника/эллипса
        // «пустая» часть ячейки визуально свободна, и клик по ней должен уходить
        // реальной фигуре под ней (баг-репорт: плотные раскладки из треугольников и
        // узких кабинетов — не схватить нужный).
        CabinetInstance rectHit = null;
        List<CabinetInstance> all = s.getCabinets();
        for (int i = all.size() - 1; i >= 0; i--) {
            CabinetInstance cab = all.get(i);
            int cx = cabX(cab, t, cellW, offX);
            int cy = cabY(cab, t, cellH, offY);
            // Хит-тест — по ФАКТИЧЕСКОМУ (уменьшенному, если тип переопределён на
            // ячейке) размеру, а не номинальному cellW/cellH — иначе после починки
            // визуального уменьшения (баг-репорт: "поменял размер типа в библиотеке —
            // кабинет не уменьшился") клик по пустому месту РЯДОМ с уже маленьким
            // кабинетом (в оставшейся от номинальной ячейки области) продолжал бы
            // попадать в него же, а сам он не хватался бы под курсором, если сосед
            // визуально придвинут ближе (баг-репорт: "привязки для уменьшенных
            // кабинетов сломались"). См. те же effW/effH, что и у drawCabinetOverrideMarks/
            // drawChainBuildingOverlay.
            int ew = effW(cab, t, cellW);
            int eh = effH(cab, t, cellH);
            if (px >= cx && px < cx + ew && py >= cy && py < cy + eh) {
                if (rectHit == null) {
                    rectHit = cab;
                }
                CabinetType eff = ScreenLogic.effectiveType(cab, t, model.getWorkspace());
                com.vjstb.ledscheme.model.CabinetShape shape = cab.getShapeOverride() != null
                        ? cab.getShapeOverride() : (eff != null ? eff.getShape() : null);
                if (SchemeRenderer.cabinetShapeOutline(cx, cy, ew, eh, shape,
                        SchemeRenderer.effectiveRotationDeg(cab, eff)).contains(px, py)) {
                    return cab;
                }
            }
        }
        return rectHit;
    }

    /** ПКМ (зажать и повести к пункту, как в Krita) по кабинету в detailMode —
     *  2-уровневое радиальное меню: 1 уровень — скрыть/восстановить ячейку, «Форма»,
     *  «Угол», «Тип»; 2 уровень (для «Форма»/«Угол»/«Тип») — сам выбор конкретного
     *  значения. Перенесено дословно (та же логика веток/подпунктов) из убранного
     *  отдельного «Форма экрана» (см. class-javadoc {@link #radialMenuActive}). */
    private void showCabinetRadialMenu(MouseEvent e, Screen scr, CabinetInstance cab) {
        String cabId = cab.getId();
        var actions = new java.util.LinkedHashMap<String, RadialMenu.Item>();
        actions.put("visibility", RadialMenu.Item.leaf(cab.isHidden() ? UiText.get("stageCanvas", "cabinet.restore") : UiText.get("stageCanvas", "cabinet.remove"),
                Palette.MUTED, () -> {
                    // «Инженер»: кабинет из выделенной области — удаляется вся область; вне области — выделение
                    // сбрасывается и удаляется один кабинет
                    java.util.Set<String> group = selectionEditor != null && !cab.isHidden()
                            ? selectionEditor.groupFor(cabId) : java.util.Set.of();
                    if (group.isEmpty()) {
                        model.removeOrRestoreCabinet(cabId);
                    } else {
                        model.removeCabinets(group);
                        selectionEditor.clearSelection();
                    }
                }));
        if (!cab.isHidden()) {
            List<RadialMenu.Item> sides = addCabinetSubmenu(scr, cabId);
            if (!sides.isEmpty()) {
                actions.put("add", RadialMenu.Item.branch(UiText.get("stageCanvas", "add"), Palette.ACCENT, sides));
            }
        }
        // Пункт "Форма" виден только если у эффективного типа этого кабинета вообще
        // есть выбор — если физически возможна только одна форма (обычный случай),
        // пункт скрывается целиком: выбирать всё равно не из чего.
        CabinetType effective = ScreenLogic.effectiveType(cab, model.typeOf(scr), model.getWorkspace());
        if (effective != null && effective.getAllowedShapes().size() > 1) {
            actions.put("shape", RadialMenu.Item.branch(UiText.get("stageCanvas", "shape"), Palette.BORDER, shapeSubmenu(cabId, effective)));
        }
        // "Угол" — только если ФАКТИЧЕСКАЯ форма ячейки (с учётом переопределения)
        // вообще непрямоугольная: прямоугольнику ориентировать нечего.
        com.vjstb.ledscheme.model.CabinetShape effectiveShape = cab.getShapeOverride() != null
                ? cab.getShapeOverride() : (effective != null ? effective.getShape() : null);
        if (effectiveShape != null && effectiveShape != com.vjstb.ledscheme.model.CabinetShape.RECTANGLE) {
            actions.put("rotation", RadialMenu.Item.branch(UiText.get("stageCanvas", "angle"), Palette.ACCENT, rotationSubmenu(cabId, cab)));
        }
        java.awt.Point screenPt = e.getLocationOnScreen();
        // "Вид палитры" (радиалка/дропдаун, см. ui.PersonalizationDialog) — оба
        // режима показывают ОДИН и тот же отфильтрованный по палитре список
        // (typeSubmenu/paletteCabinetTypes), различается только форма выбора:
        // вложенное кольцо этого же RadialMenu, либо обычный выпадающий список
        // (см. showTypeDropdown) — актуально для больших библиотек, где кольцо
        // из всех типов сразу становится нечитаемым.
        if (settings.activeProfile().getCabinetPaletteViewMode()
                == com.vjstb.ledscheme.settings.CabinetPaletteViewMode.DROPDOWN) {
            actions.put("type", RadialMenu.Item.leaf(UiText.get("stageCanvas", "type.submenu"), Palette.ACCENT, () -> showTypeDropdown(cabId, screenPt)));
        } else {
            actions.put("type", RadialMenu.Item.branch(UiText.get("stageCanvas", "type"), Palette.ACCENT, typeSubmenu(cabId)));
        }

        if (javax.swing.SwingUtilities.getWindowAncestor(this) instanceof MainFrame frame)
            ThemeRadialCommands.addConfigured(frame, actions);
        var items = ThemeStudioTools.ring(ThemeStudioTools.cabinetItems(actions, StartupTheme.active()));
        radialMenuActive = true;
        // onClose срабатывает синхронно ВНУТРИ обработки того же события мыши, что
        // его вызвало — см. class-javadoc radialMenuActive про click-through.
        // SwingUtilities.invokeLater откладывает снятие флага на следующий проход
        // цикла событий, защита остаётся активной до конца обработки текущего клика.
        RadialMenu.show(this, screenPt.x, screenPt.y, items,
                () -> javax.swing.SwingUtilities.invokeLater(() -> radialMenuActive = false));
    }

    /** ПКМ по пустому месту при выбранном экране (запрос 2026-11-14): «Добавить кабинет» ставит кабинет в ячейку под
     *  курсором — в любой точке, сетка экрана нарастает сама (новые промежуточные ячейки скрыты). Дальше кабинет можно
     *  двигать как обычно. ПКМ по кабинету показывает его собственное меню, где «Добавить» даёт сторону. */
    private void showEmptySpaceMenu(MouseEvent e) {
        Screen scr = model.getCurrentScreen();
        CabinetGrid geo = scr == null ? null : gridGeometry(scr);
        if (geo == null) {
            return;
        }
        int col = (int) Math.floor((e.getX() - geo.x()) / geo.cellW());
        int row = (int) Math.floor((e.getY() - geo.y()) / geo.cellH());
        List<RadialMenu.Item> items = new ArrayList<>();
        items.add(RadialMenu.Item.leaf(UiText.get("stageCanvas", "cabinet.add"), Palette.ACCENT, () -> {
            try {
                model.addCabinetsAtCells(List.of(new int[]{row, col}));
            } catch (com.vjstb.ledscheme.service.ScreenLogic.CabinetAddException ex) {
                javax.swing.JOptionPane.showMessageDialog(SceneCanvasPanel.this, ex.getMessage(),
                        UiText.get("stageCanvas", "cabinet.add"), javax.swing.JOptionPane.INFORMATION_MESSAGE);
            }
        }));
        radialMenuActive = true;
        java.awt.Point screenPt = e.getLocationOnScreen();
        RadialMenu.show(this, screenPt.x, screenPt.y, items,
                () -> javax.swing.SwingUtilities.invokeLater(() -> radialMenuActive = false));
    }

    /** «Добавить» — кабинет рядом с выбранным с любой свободной стороны (занятая видимым кабинетом сторона не
     *  показывается). За границей сетки экран растёт на ряд/столбец, новые лишние ячейки остаются скрытыми, см.
     *  {@code ScreenLogic#addCabinetAt}. */
    private List<RadialMenu.Item> addCabinetSubmenu(Screen scr, String cabId) {
        List<RadialMenu.Item> items = new ArrayList<>();
        Object[][] sides = {
                {com.vjstb.ledscheme.service.AppModel.CabinetSide.LEFT, UiText.get("stageCanvas", "left")},
                {com.vjstb.ledscheme.service.AppModel.CabinetSide.TOP, UiText.get("stageCanvas", "top")},
                {com.vjstb.ledscheme.service.AppModel.CabinetSide.RIGHT, UiText.get("stageCanvas", "right")},
                {com.vjstb.ledscheme.service.AppModel.CabinetSide.BOTTOM, UiText.get("stageCanvas", "bottom")}};
        for (Object[] sd : sides) {
            com.vjstb.ledscheme.service.AppModel.CabinetSide side = (com.vjstb.ledscheme.service.AppModel.CabinetSide) sd[0];
            if (!model.canAddCabinetNextTo(scr, cabId, side)) {
                continue;
            }
            items.add(RadialMenu.Item.leaf((String) sd[1], Palette.ACCENT, () -> {
                try {
                    model.addCabinetNextTo(cabId, side);
                } catch (com.vjstb.ledscheme.service.ScreenLogic.CabinetAddException ex) {
                    javax.swing.JOptionPane.showMessageDialog(SceneCanvasPanel.this, ex.getMessage(),
                            UiText.get("stageCanvas", "cabinet.add"), javax.swing.JOptionPane.INFORMATION_MESSAGE);
                }
            }));
        }
        return items;
    }

    private List<RadialMenu.Item> shapeSubmenu(String cabId, CabinetType effective) {
        List<RadialMenu.Item> items = new ArrayList<>();
        items.add(RadialMenu.Item.leaf(UiText.get("stageCanvas", "default"), Palette.PHASE_NONE, () -> applyShape(cabId, null)));
        // Только формы, физически возможные для ЭТОГО типа кабинета.
        for (com.vjstb.ledscheme.model.CabinetShape shape : effective.getAllowedShapes()) {
            items.add(RadialMenu.Item.leaf(LibraryText.shapeLabel(shape), Palette.signalColor(shape.ordinal()),
                    () -> applyShape(cabId, shape)));
        }
        return items;
    }

    /** 5 пунктов: "По умолчанию" (снять переопределение — угол типа кабинета из
     *  библиотеки), 4 стандартных угла с шагом в четверть оборота, и "Другое…" —
     *  свободный ввод произвольного угла. */
    private List<RadialMenu.Item> rotationSubmenu(String cabId, CabinetInstance cab) {
        List<RadialMenu.Item> items = new ArrayList<>();
        items.add(RadialMenu.Item.leaf(UiText.get("stageCanvas", "default"), Palette.PHASE_NONE, () -> applyRotation(cabId, null)));
        for (int deg : new int[]{0, 90, 180, 270}) {
            items.add(RadialMenu.Item.leaf(deg + "°", Palette.signalColor(deg / 90), () -> applyRotation(cabId, deg)));
        }
        items.add(RadialMenu.Item.leaf(UiText.get("stageCanvas", "custom"), Palette.MUTED, () -> promptCustomRotation(cabId, cab)));
        return items;
    }

    private void promptCustomRotation(String cabId, CabinetInstance cab) {
        Integer current = cab.getRotationOverride();
        String initial = current != null ? String.valueOf(current) : "0";
        String input = javax.swing.JOptionPane.showInputDialog(this,
                UiText.get("stageCanvas", "angle.prompt"), initial);
        if (input == null) {
            return;
        }
        try {
            int deg = (int) Math.round(Double.parseDouble(input.trim().replace(',', '.')));
            applyRotation(cabId, deg);
        } catch (NumberFormatException ex) {
            javax.swing.JOptionPane.showMessageDialog(this, UiText.get("stageCanvas", "number.required"), UiText.get("stageCanvas", "validation"),
                    javax.swing.JOptionPane.WARNING_MESSAGE);
        }
    }

    private void applyRotation(String cabId, Integer rotationDeg) {
        model.setCabinetRotationOverride(cabId, rotationDeg);
    }

    private List<RadialMenu.Item> typeSubmenu(String cabId) {
        List<RadialMenu.Item> items = new ArrayList<>();
        // Палитра (CabinetType.isVisibleInPalette), не вся библиотека — см.
        // showCabinetRadialMenu javadoc про переполненное кольцо на большой
        // библиотеке; управляется в окне «Библиотеки» (LibrariesStagePanel).
        List<CabinetType> types = model.getPaletteCabinetTypes();
        items.add(RadialMenu.Item.leaf(UiText.get("stageCanvas", "default"), Palette.PHASE_NONE, () -> applyType(cabId, null)));
        for (CabinetType t : types) {
            // Тот же typeColor(...), что и при отрисовке ячеек в detailMode — иначе
            // цвет пункта меню и итоговый цвет закрашенной ячейки расходятся.
            items.add(RadialMenu.Item.leaf(t.getName(), typeColorFor(t), () -> applyType(cabId, t.getId())));
        }
        return items;
    }

    /** Дропдаун-эквивалент {@link #typeSubmenu} для {@link
     *  com.vjstb.ledscheme.settings.CabinetPaletteViewMode#DROPDOWN} — тот же
     *  отфильтрованный по палитре список, обычным {@link javax.swing.JPopupMenu}
     *  вместо вложенного кольца {@link RadialMenu}: при большой палитре список
     *  пролистать проще, чем разложить по кругу. */
    private void showTypeDropdown(String cabId, java.awt.Point screenPt) {
        javax.swing.JPopupMenu menu = new javax.swing.JPopupMenu();
        javax.swing.JMenuItem defaultItem = new javax.swing.JMenuItem(UiText.get("stageCanvas", "default"));
        defaultItem.addActionListener(ev -> applyType(cabId, null));
        menu.add(defaultItem);
        menu.addSeparator();
        for (CabinetType t : model.getPaletteCabinetTypes()) {
            javax.swing.JMenuItem item = new javax.swing.JMenuItem(t.getName());
            item.addActionListener(ev -> applyType(cabId, t.getId()));
            menu.add(item);
        }
        java.awt.Point local = new java.awt.Point(screenPt);
        javax.swing.SwingUtilities.convertPointFromScreen(local, this);
        menu.show(this, local.x, local.y);
    }

    private void applyType(String cabId, String typeId) {
        try {
            java.util.Set<String> group = selectionEditor != null ? selectionEditor.groupFor(cabId) : java.util.Set.of();
            if (group.isEmpty()) {
                model.setCabinetTypeOverride(cabId, typeId);
            } else {
                model.setCabinetsType(group, typeId); // кабинет из выделенной области — тип всей области
            }
        } catch (RuntimeException ex) {
            javax.swing.JOptionPane.showMessageDialog(this, ex.getMessage(), UiText.get("stageCanvas", "error"),
                    javax.swing.JOptionPane.ERROR_MESSAGE);
        }
    }

    private void applyShape(String cabId, com.vjstb.ledscheme.model.CabinetShape shape) {
        model.setCabinetShapeOverride(cabId, shape);
    }

    /** Цвет типа кабинета для подсветки/легенды и пункта радиального меню «Тип» —
     *  по ХЕШУ id типа, а не по его позиции в библиотеке (баг-репорт: "палитру нужно
     *  сохранять между перезапусками" — при индексе по позиции цвет ЛЮБОГО типа
     *  сдвигался, стоило добавить/удалить в библиотеке любой ДРУГОЙ тип раньше него
     *  по списку, и мог отличаться между запусками, если порядок слияния личной и
     *  общей библиотеки менялся). Хеш детерминирован для одного и того же id — тот
     *  же приём, что уже даёт {@code SchemaStyle#connectorDotColor}. */
    private static Color typeColorFor(CabinetType type) {
        return Palette.stableColorFor(type.getId());
    }

    /** Подсветка кабинетов с переопределением типа (см. {@link #showCabinetRadialMenu}
     *  → "Тип") — тонированная заливка цветом типа поверх обычной раскраски {@code
     *  paintScheme}, и переопределения формы (→ "Форма"/"Угол") — реальный контур
     *  формы, а не декоративная метка. Только в {@code detailMode}: тот же принцип,
     *  что был у убранного {@code ShapeEditorPanel} — переопределение должно быть
     *  видно СРАЗУ, не только через тултип/диалог параметров.
     *  <p>Разбит на два прохода ({@code fillPass}) — раньше вся подсветка (и заливка,
     *  и контур) рисовалась ОДНИМ проходом ПОСЛЕ {@code paintScheme} целиком, включая
     *  линии цепочек, и сплошная заливка молча перекрывала уже нарисованную линию
     *  цепочки — баг-репорт 2026-09-16 «синяя заливка кабинетов нестандартного типа/
     *  формы перекрывает цепочку расключения, а должна быть под цепочкой» (и для
     *  питания, и для сигнала). Теперь вызывающий код (см. {@code paint}) кладёт
     *  {@code fillPass=true} МЕЖДУ {@link SchemeRenderer#paintSchemeGrid} и {@link
     *  SchemeRenderer#paintSchemeChains} (заливка ложится под цепочку), а {@code
     *  fillPass=false} — уже ПОСЛЕ цепочек (контур подсветки/формы остаётся чётким
     *  поверх линии, это не тот же баг — контур не закрашивает цепочку целиком).
     *
     * <p>Баг-репорт 2026-09-30 (два раунда): сначала базовые (непереопределённые) ячейки
     *  экрана с частичным переопределением тоже стали получать заливку — сплошным цветом
     *  своего базового типа, чтобы легенда (см. {@link #drawCabinetTypeOverrideLegend})
     *  называла оба цвета, а не только меньшинство. Пользователь сразу отклонил результат
     *  («плохо выглядит») — сплошная заливка БОЛЬШИНСТВА ячеек экрана оказалась заметно
     *  более навязчивой, чем редкие переопределения, которые она должна была объяснять.
     *  Базовые ячейки заливку больше НЕ получают (прозрачно — как до всей этой истории),
     *  красится ТОЛЬКО реальное переопределение; имя базового типа при этом всё ещё
     *  называется в легенде — просто без закрашенного соответствия на самой сетке. */
    private void drawCabinetOverrideMarks(Graphics2D g2, Screen s, CabinetType defaultType,
                                           double cellW, double cellH, int offX, int offY, boolean fillPass) {
        for (CabinetInstance c : s.getCabinets()) {
            if (c.isHidden()) {
                continue;
            }
            int x = cabX(c, defaultType, cellW, offX);
            int y = cabY(c, defaultType, cellH, offY);
            // Эффективная форма/угол ячейки (переопределение формы, иначе форма
            // эффективного типа — с учётом возможного переопределения самого типа
            // ниже) — та же форма, что рисует paintScheme, а не всегда прямоугольник:
            // иначе заливка/контур подсветки перекрывают реальную (например,
            // треугольную) форму кабинета сплошным прямоугольником — баг-репорт
            // 2026-09-15 «заливка перекрывает/удаляет отрисовку формы (треугольники)».
            CabinetType effective = ScreenLogic.effectiveType(c, defaultType, model.getWorkspace());
            com.vjstb.ledscheme.model.CabinetShape effectiveShape = c.getShapeOverride() != null
                    ? c.getShapeOverride() : (effective != null ? effective.getShape() : null);
            double rotationDeg = SchemeRenderer.effectiveRotationDeg(c, effective);
            // Подсветка должна занимать РОВНО ту же площадь, что и реальный контур
            // ячейки в paintScheme, а не номинальную cellW/cellH — иначе для ячейки с
            // переопределённым типом ДРУГОГО физического размера (например, замена на
            // кабинет 250×500мм в сетке 500×500) сама ячейка на схеме уже рисуется
            // уменьшенной, а эта заливка/контур поверх неё — по-старому, нарисованной
            // во весь номинальный размер, и визуально маскирует уменьшение (баг-репорт:
            // "поменял размер типа в библиотеке — на схеме кабинет не уменьшился").
            // effW/effH — тот же расчёт (ScreenLogic.effectiveCellW/H), что уже
            // применяется рядом в drawChainBuildingOverlay.
            int ew = effW(c, defaultType, cellW);
            int eh = effH(c, defaultType, cellH);
            boolean overridden = c.getCabinetTypeId() != null;
            if (overridden && fillPass) {
                CabinetType override = model.getWorkspace().cabinetTypeById(c.getCabinetTypeId());
                Color typeColor = override != null ? typeColorFor(override) : Palette.ACCENT;
                g2.setColor(blend(Palette.PHASE_NONE, typeColor, 0.55f));
                SchemeRenderer.fillCabinetShape(g2, x + 1, y + 1, ew - 2, eh - 2, effectiveShape, rotationDeg);
                // Заливка кладётся между сеткой и цепочками (см. javadoc метода) и без
                // этого молча перекрывала бы подпись «строка,столбец» — баг-репорт
                // 2026-09-14.
                SchemeRenderer.drawCabinetIndexLabel(g2, c, x, y, ew, eh);
            } else if (overridden) {
                g2.setColor(Palette.ACCENT);
                SchemeRenderer.outlineCabinetShape(g2, x + 1, y + 1, ew - 2, eh - 2, effectiveShape, rotationDeg);
            }
            if (!fillPass) {
                com.vjstb.ledscheme.model.CabinetShape shape = c.getShapeOverride();
                if (shape != null && shape != com.vjstb.ledscheme.model.CabinetShape.RECTANGLE) {
                    g2.setColor(Palette.TEXT);
                    SchemeRenderer.outlineCabinetShape(g2, x + 1, y + 1, ew - 2, eh - 2, shape, rotationDeg);
                }
            }
        }
        // Наложение кабинетов — красная подсветка ПОСЛЕ цветной заливки/контура типа
        // (в этом же проходе), иначе заливка переопределённого типа перекрывала бы её
        // (баг-репорт). Раньше пострадавшие кабинеты автоматически скрывались
        // (AppModel.autoDisableOverlapping), теперь данные не трогаются. Общий код с
        // холстом расключения — SchemeRenderer.paintOverlapWarnings.
        SchemeRenderer.paintOverlapWarnings(g2, s, defaultType, cellW, cellH, offX, offY,
                model.getWorkspace(), fillPass);
    }

    private static Color blend(Color a, Color b, float t) {
        return new Color(
                Math.round(a.getRed() * (1 - t) + b.getRed() * t),
                Math.round(a.getGreen() * (1 - t) + b.getGreen() * t),
                Math.round(a.getBlue() * (1 - t) + b.getBlue() * t));
    }

    /** Режим «показать все экраны сцены» (Питание/Сигнал): вместо простого
     *  прямоугольника с названием — полная сетка кабинетов КАЖДОГО экрана сцены
     *  с текущей прописью цепочек этапа (питание или сигнал), как в SchemeRenderer.
     *  При fitToViewport=false панель становится «настоящего» размера (мм × масштаб)
     *  и рассчитана на прокрутку/зум колесом+Ctrl (общий обзор сцены в «Показать все
     *  экраны»); при fitToViewport=true масштаб всегда подгоняется под текущий размер
     *  контейнера — вся сцена целиком видна сразу, без скролла (для маленького всегда
     *  видимого корнер-виджета в углу холста). */
    public void setDetailMode(boolean enabled, boolean power) {
        setDetailMode(enabled, power, false);
    }

    /** id экранов, которые вообще рисуются и входят в габариты сцены; {@code null} — все экраны. Нужен
     *  экспорту «_Все экраны сцены» (запрос 2026-10-05): экраны без цепочек выбранного режима на этой
     *  схеме не рисуются и места не занимают. Живой просмотр фильтр не ставит. */
    private java.util.Set<String> screenFilter;

    public void setScreenFilter(java.util.Set<String> screenIds) {
        this.screenFilter = screenIds;
        revalidate();
        repaint();
    }

    /** Экраны сцены, которые участвуют в отрисовке/габаритах с учётом {@link #setScreenFilter}. */
    private List<Screen> shownScreens(Scene scene) {
        if (screenFilter == null) {
            return scene.getScreens();
        }
        List<Screen> shown = new ArrayList<>();
        for (Screen s : scene.getScreens()) {
            if (screenFilter.contains(s.getId())) {
                shown.add(s);
            }
        }
        return shown;
    }

    /** Подбирает масштаб детального режима так, чтобы вся сцена поместилась в видимую область; дальше Ctrl+колесо работает как обычно. */
    public void fitDetailToViewport() {
        if (!detailMode || detailFit) {
            return;
        }
        fitView();
    }

    public void setDetailMode(boolean enabled, boolean power, boolean fitToViewport) {
        int oldPadding = padding();
        int oldTop = oldPadding + rigHeadroomPx();
        this.detailMode = enabled;
        this.detailPower = power;
        this.detailFit = fitToViewport;
        if (cameraReady && stableViewInUse()) {
            // Keep the same world point at the same pixel even when rigging decorations disappear.
            worldMm[0] += (padding() - oldPadding) / sceneView.scale();
            worldMm[1] += (padding() + rigHeadroomPx() - oldTop) / sceneView.scale();
        }
        revalidate();
        repaint();
    }

    /** Включает отрисовку точек подвеса — используется только мини-превью прерига
     *  (Сетап), где именно эта информация нужна; по умолчанию выключено. */
    public void setShowRiggingPoints(boolean show) {
        this.showRiggingPoints = show;
        repaint();
    }

    @Override
    public Dimension getPreferredSize() {
        // Filtered canvases are used by export: size only the selected screens at the export scale.
        if (!stableViewInUse() && detailMode && !detailFit) {
            double[] b = liveBoundsMm();
            double sc = DETAIL_PX_PER_MM * detailZoom;
            return new Dimension(Math.max(200, b == null ? 600 : (int) Math.round((b[2] - b[0]) * sc) + PADDING * 2),
                    Math.max(200, b == null ? 400 : (int) Math.round((b[3] - b[1]) * sc) + PADDING * 2));
        }
        if (stableViewInUse()) {
            double[] b = boundsMm();
            if (b != null) {
                double sc = sceneView.scale();
                return new Dimension(Math.max(200, (int) Math.ceil((b[2] - b[0]) * sc) + padding() * 2),
                        Math.max(200, (int) Math.ceil((b[3] - b[1]) * sc) + padding() * 2 + rigHeadroomPx()));
            }
        }
        return super.getPreferredSize();
    }

    /** Размер окружающего {@link javax.swing.JViewport}, если панель внутри
     *  {@link javax.swing.JScrollPane} (обычный случай для этого класса) — иначе
     *  текущий собственный размер. Нужен для {@link #getPreferredSize} при зуме:
     *  масштаб "подгонки" должен считаться от размера ВЬЮПОРТА (что реально видно),
     *  а не от уже раздутого зумом текущего getWidth()/getHeight(). */
    private Dimension viewportSize() {
        java.awt.Container parent = getParent();
        if (parent instanceof javax.swing.JViewport viewport) {
            return viewport.getExtentSize();
        }
        return getSize();
    }

    // ---- устойчивый вид обзора (этап С5 плана docs/next-version/CANVAS_VIEWPORT.md) ----

    /** Camera scale is independent of content bounds. Bounds grow only to supply scroll space;
     *  removing content must not refit the view. Fit and a different scene are the only resets.
     *  Export and the navigation-only corner preview retain their separate fit-to-image behavior. */
    private final CanvasViewport sceneView = new CanvasViewport(0.0005, DETAIL_PX_PER_MM * 4);
    private double[] worldMm;
    private String worldSceneId;
    private boolean cameraReady;
    private boolean renderingImage;
    private static final double WORLD_GROWTH = 1.5;

    private boolean stableViewInUse() {
        return !renderingImage && !viewOnly && (!detailMode || !detailFit) && screenFilter == null;
    }

    /** Explicitly fit all current content; ordinary repaint, resize and model edits never refit. */
    public void fitView() {
        worldMm = null;
        cameraReady = false;
        boundsMm();
        revalidate();
        if (getParent() instanceof javax.swing.JViewport vp) {
            CanvasViewport.position(this, vp, new java.awt.Point());
        }
        repaint();
    }

    private void zoomSceneAt(java.awt.Point point, double factor) {
        double[] b = boundsMm();
        if (b == null) return;
        double mx = (point.x - padding()) / sceneView.scale();
        double my = (point.y - padding() - rigHeadroomPx()) / sceneView.scale();
        javax.swing.JViewport vp = getParent() instanceof javax.swing.JViewport v ? v : null;
        java.awt.Point pos = vp == null ? new java.awt.Point() : vp.getViewPosition();
        int cx = point.x - pos.x, cy = point.y - pos.y;
        if (!sceneView.zoomByFactor(factor)) return;
        if (vp != null) {
            double scale = sceneView.scale();
            double wantedX = mx * scale + padding() - cx;
            double wantedY = my * scale + padding() + rigHeadroomPx() - cy;
            int x = Math.max(0, (int) Math.round(wantedX));
            int y = Math.max(0, (int) Math.round(wantedY));
            // Zooming out from a fitted view can put the camera outside the content bounds.
            // Supply that empty space instead of clamping the scroll and pulling the screen
            // away from the cursor. The world is navigation space, not the content rectangle.
            // Keep the fractional remainder in the world origin: Swing scrollbars use integers,
            // and rounding their position on every wheel event otherwise accumulates visible drift.
            worldMm[0] += (wantedX - x) / scale;
            worldMm[1] += (wantedY - y) / scale;
            double[] live = liveBoundsMm();
            if (live != null && worldMm[0] > live[0]) {
                int extra = (int) Math.ceil((worldMm[0] - live[0]) * scale);
                worldMm[0] -= extra / scale;
                x += extra;
            }
            if (live != null && worldMm[1] > live[1]) {
                int extra = (int) Math.ceil((worldMm[1] - live[1]) * scale);
                worldMm[1] -= extra / scale;
                y += extra;
            }
            Dimension extent = vp.getExtentSize();
            worldMm[2] = Math.max(worldMm[2], worldMm[0] + (x + extent.width) / scale);
            worldMm[3] = Math.max(worldMm[3], worldMm[1] + (y + extent.height) / scale);
            CanvasViewport.position(this, vp, new java.awt.Point(x, y));
        }
        revalidate();
        repaint();
    }

    private double[] boundsMm() {
        double[] live = liveBoundsMm();
        if (!stableViewInUse()) return live;
        Scene scene = model.getCurrentScene();
        String id = scene == null ? null : scene.getId();
        if (!java.util.Objects.equals(id, worldSceneId)) {
            worldMm = null;
            cameraReady = false;
            worldSceneId = id;
            if (getParent() instanceof javax.swing.JViewport vp) vp.setViewPosition(new java.awt.Point());
        }
        if (live == null) return worldMm == null ? null : worldMm.clone();
        if (worldMm == null) worldMm = live.clone();
        Dimension extent = viewportSize();
        if (!cameraReady && extent.width > 0 && extent.height > 0) {
            sceneView.setScale(detailMode && !(getParent() instanceof javax.swing.JViewport)
                    ? DETAIL_PX_PER_MM : boundsToScale(live, extent.width, extent.height - rigHeadroomPx()));
            cameraReady = true;
        }
        double oldX = worldMm[0], oldY = worldMm[1];
        double oldRight = worldMm[2], oldBottom = worldMm[3];
        double spanX = Math.max(1, worldMm[2] - oldX), spanY = Math.max(1, worldMm[3] - oldY);
        // Even zero-sized content can grow; never multiply a zero span in these loops.
        while (live[2] > worldMm[2]) { spanX *= WORLD_GROWTH; worldMm[2] = worldMm[0] + spanX; }
        while (live[0] < worldMm[0]) { spanX *= WORLD_GROWTH; worldMm[0] = worldMm[2] - spanX; }
        while (live[3] > worldMm[3]) { spanY *= WORLD_GROWTH; worldMm[3] = worldMm[1] + spanY; }
        while (live[1] < worldMm[1]) { spanY *= WORLD_GROWTH; worldMm[1] = worldMm[3] - spanY; }
        if (oldX != worldMm[0] || oldY != worldMm[1] || oldRight != worldMm[2] || oldBottom != worldMm[3]) {
            revalidate(); // Growth may be discovered by painting after a drag, rather than during layout.
        }
        if (cameraReady && (oldX != worldMm[0] || oldY != worldMm[1])
                && getParent() instanceof javax.swing.JViewport vp) {
            java.awt.Point pos = vp.getViewPosition();
            // Bounds have already been updated, so getPreferredSize cannot repeat this compensation.
            int dx = (int) Math.round((oldX - worldMm[0]) * sceneView.scale());
            int dy = (int) Math.round((oldY - worldMm[1]) * sceneView.scale());
            dragSurfacePressPxX += dx;
            dragSurfacePressPxY += dy;
            dragScreenPressPxX += dx;
            dragScreenPressPxY += dy;
            dragCabPressPxX += dx;
            dragCabPressPxY += dy;
            CanvasViewport.position(this, vp, new java.awt.Point(pos.x + dx, pos.y + dy));
        }
        return worldMm.clone();
    }

    private double[] liveBoundsMm() {
        Scene scene = model.getCurrentScene();
        if (scene == null) {
            return null;
        }
        double minX = Double.MAX_VALUE, minY = Double.MAX_VALUE, maxX = -Double.MAX_VALUE, maxY = -Double.MAX_VALUE;
        boolean any = false;
        for (Screen s : shownScreens(scene)) {
            CabinetType t = model.typeOf(s);
            if (t == null) {
                continue;
            }
            double[] ext = screenExtentMm(s, t);
            minX = Math.min(minX, s.getPosXMm() + ext[0]);
            minY = Math.min(minY, s.getPosYMm() + ext[1]);
            maxX = Math.max(maxX, s.getPosXMm() + ext[2]);
            maxY = Math.max(maxY, s.getPosYMm() + ext[3]);
            any = true;
        }
        if (showSurfaces && screenFilter == null) {
            for (com.vjstb.ledscheme.model.ProjectionSurface ps : scene.getProjectionSurfaces()) {
                if (ps.isHiddenInSetup()) {
                    continue;
                }
                minX = Math.min(minX, ps.getPosXMm());
                minY = Math.min(minY, ps.getPosYMm());
                maxX = Math.max(maxX, ps.getPosXMm() + Math.max(1, ps.getWidthMm()));
                maxY = Math.max(maxY, ps.getPosYMm() + Math.max(1, ps.getHeightMm()));
                any = true;
            }
        }
        return any ? new double[]{minX, minY, maxX, maxY} : null;
    }

    /** Прямоугольник проекционной плоскости на холсте (px): {@code {x, y, w, h}} — те же координаты и масштаб, что у
     *  {@link #screenBoxPx} (отступ + полоса подвеса сверху), поэтому рисунок и хит-тест не расходятся. */
    private int[] surfaceBoxPx(com.vjstb.ledscheme.model.ProjectionSurface ps, double[] b, double sc, int padding) {
        int x = padding + (int) Math.round((ps.getPosXMm() - b[0]) * sc);
        int y = padding + rigHeadroomPx() + (int) Math.round((ps.getPosYMm() - b[1]) * sc);
        int w = Math.max(2, (int) Math.round(Math.max(1, ps.getWidthMm()) * sc));
        int h = Math.max(2, (int) Math.round(Math.max(1, ps.getHeightMm()) * sc));
        return new int[]{x, y, w, h};
    }

    /** Плоскость под курсором; рисуются они по порядку списка, поэтому при наложении побеждает последняя. */
    private com.vjstb.ledscheme.model.ProjectionSurface surfaceAt(int px, int py) {
        Scene scene = model.getCurrentScene();
        double[] b = boundsMm();
        if (!showSurfaces || scene == null || b == null) {
            return null;
        }
        double sc = scaleFor(b, getWidth(), getHeight());
        int padding = padding();
        List<com.vjstb.ledscheme.model.ProjectionSurface> all = scene.getProjectionSurfaces();
        for (int i = all.size() - 1; i >= 0; i--) {
            if (all.get(i).isHiddenInSetup()) {
                continue;
            }
            int[] box = surfaceBoxPx(all.get(i), b, sc, padding);
            if (px >= box[0] && px <= box[0] + box[2] && py >= box[1] && py <= box[1] + box[3]) {
                return all.get(i);
            }
        }
        return null;
    }

    /** Только для тестов — хит-тест {@link #surfaceAt} без разбора пикселей. */
    public com.vjstb.ledscheme.model.ProjectionSurface surfaceAtForTest(int px, int py) {
        return surfaceAt(px, py);
    }

    /** Проекционные плоскости сцены поверх экранов: заливка тонируется цветом метки, выбранная — рамка акцента,
     *  остальные — пунктир (так плоскость с первого взгляда отличается от светодиодного экрана). Подпись внутри, если
     *  помещается, иначе над рамкой; в обычном (не компактном) виде добавляются размер и разрешение. */
    private void paintSurfaces(Graphics2D g2, Scene scene, double[] b, double sc, int padding) {
        for (com.vjstb.ledscheme.model.ProjectionSurface ps : scene.getProjectionSurfaces()) {
            if (ps.isHiddenInSetup()) {
                continue;
            }
            int[] box = surfaceBoxPx(ps, b, sc, padding);
            int x = box[0], y = box[1], w = box[2], h = box[3];
            boolean selected = ps.getId().equals(selectedSurfaceId);
            Color tag = ps.getTagColor().color();
            Color fill = tag != null ? blendTag(Palette.CELL_FILL, tag) : Palette.CELL_FILL;
            g2.setColor(fill);
            g2.fillRect(x, y, w, h);
            g2.setColor(selected ? Palette.ACCENT : (tag != null ? tag : Palette.CELL_BORDER));
            g2.setStroke(selected ? new BasicStroke(2.5f)
                    : new BasicStroke(1.4f, BasicStroke.CAP_BUTT, BasicStroke.JOIN_ROUND, 0, new float[]{6, 3}, 0));
            g2.drawRect(x, y, w, h);
            g2.setStroke(new BasicStroke(1f));

            g2.setFont(getFont().deriveFont(Font.BOLD, compact ? 11f : 12f));
            java.awt.FontMetrics fm = g2.getFontMetrics();
            String name = ps.getName() == null ? "" : ps.getName();
            g2.setColor(selected ? Palette.ACCENT : new Color(0xc0, 0xc8, 0xd0));
            if (fm.stringWidth(name) <= w - 6 && h >= 18) {
                g2.drawString(name, x + 3, y + 13);
                if (!compact && h >= 44 && w >= 90) {
                    g2.setColor(Palette.MUTED);
                    g2.setFont(getFont().deriveFont(Font.PLAIN, 10f));
                    g2.drawString(ps.getResolutionWidth() + "×" + ps.getResolutionHeight() + " px", x + 4, y + 27);
                    g2.drawString(UiText.get("stageCanvas", "dimensions", Math.round(ps.getWidthMm()), Math.round(ps.getHeightMm())),
                            x + 4, y + 40);
                }
            } else {
                g2.drawString(name, x + 1, y - 3);
            }
        }
    }

    /** Границы экрана В ЕГО ЛОКАЛЬНЫХ координатах (0,0 = левый верхний угол сетки
     *  без смещений) — [minX, minY, maxX, maxY] в мм. По умолчанию это просто
     *  номинальная сетка [0,0, cols*widthMm, rows*heightMm], НО если какой-то
     *  кабинет свободным смещением (Task #7/v1.6) вытащен ЗА эти пределы, граница
     *  расширяется, чтобы включить его — иначе (баг-репорт) вытащенный за номинальную
     *  сетку кабинет становился недоступен для клика/перетаскивания (весь расчёт
     *  «попал ли курсор в экран» проверял только номинальный прямоугольник) и мог
     *  визуально обрезаться масштабом/паддингом всей сцены, посчитанными без него. */
    private double[] screenExtentMm(Screen s, CabinetType t) {
        return ScreenLogic.cabinetExtentMm(s, t, model.getWorkspace());
    }

    /** Прямоугольник экрана на экране (px) — РАСШИРЕННЫЙ до фактических границ его
     *  кабинетов (см. {@link #screenExtentMm}), используется для отрисовки рамки/
     *  заливки И для хит-теста (screenAt/screenAndCabinetAt) — обе стороны должны
     *  видеть ОДНИ И ТЕ ЖЕ границы, иначе клик и картинка разъедутся (тот же принцип,
     *  что и у SchemaCanvasPanel.computeSocketRects).
     *
     * <p>Баг-репорты 2026-09-30 и 2026-11-17: рамка, сетка и хит-тест должны округлять одинаково.
     * Раньше округление шага КАЖДОГО кабинета накапливалось с числом колонок: на 29 колонках изменение
     * шага на 1 px заставляло дальний край прыгать на 29 px. Теперь шаг дробный, округляются только
     * конечные границы каждого кабинета; тот же расчёт используют SchemeRenderer и редактор выделения. */
    private int[] screenBoxPx(Screen s, CabinetType t, double[] b, double sc, int padding) {
        return screenBoxPx(s, t, b, sc, padding, false);
    }

    /** {@code includeGrid=true} — габарит для хит-теста: вся сетка вместе с удалёнными ячейками (по ним тоже кликают);
     *  {@code false} — рамка экрана по видимым кабинетам. */
    private int[] screenBoxPx(Screen s, CabinetType t, double[] b, double sc, int padding, boolean includeGrid) {
        double cellW = t.getWidthMm() * sc;
        double cellH = t.getHeightMm() * sc;
        // Рамка = габарит ВИДИМЫХ кабинетов (запрос 2026-11-14: «рамка всегда пересчитывается от формы экрана»): удалённые
        // (скрытые) ячейки остаются в сетке и в разрешении, но рамку не растягивают и не создают ложных «наложений» экранов.
        // Экран без видимых кабинетов — прежняя рамка по всей сетке.
        int minX = Integer.MAX_VALUE, minY = Integer.MAX_VALUE;
        int maxX = Integer.MIN_VALUE, maxY = Integer.MIN_VALUE;
        for (CabinetInstance cab : s.getCabinets()) {
            if (cab.isHidden()) {
                continue;
            }
            int ew = SchemeRenderer.cabinetWidth(cab, t, cellW, model.getWorkspace());
            int eh = SchemeRenderer.cabinetHeight(cab, t, cellH, model.getWorkspace());
            int x0 = (int) Math.round(cab.getColIndex() * cellW
                    + ScreenLogic.offsetPx(cab.getOffsetXMm(), cellW, t.getWidthMm()));
            int y0 = (int) Math.round(cab.getRowIndex() * cellH
                    + ScreenLogic.offsetPx(cab.getOffsetYMm(), cellH, t.getHeightMm()));
            minX = Math.min(minX, x0);
            minY = Math.min(minY, y0);
            maxX = Math.max(maxX, x0 + ew);
            maxY = Math.max(maxY, y0 + eh);
        }
        if (minX == Integer.MAX_VALUE || includeGrid) {
            minX = Math.min(includeGrid && minX != Integer.MAX_VALUE ? minX : 0, 0);
            minY = Math.min(includeGrid && minY != Integer.MAX_VALUE ? minY : 0, 0);
            maxX = Math.max(maxX == Integer.MIN_VALUE ? 0 : maxX, (int) Math.round(s.getCols() * cellW));
            maxY = Math.max(maxY == Integer.MIN_VALUE ? 0 : maxY, (int) Math.round(s.getRows() * cellH));
        }
        int x = screenGridX(s, b, sc, padding) + minX;
        int y = screenGridY(s, b, sc, padding) + minY;
        int w = Math.max(2, maxX - minX);
        int h = Math.max(2, maxY - minY);
        return new int[]{x, y, w, h};
    }

    /** Номинальное начало сетки экрана (col=0,row=0, БЕЗ учёта того, что вытащенный
     *  наружу кабинет мог расширить видимый бокс, см. {@link #screenBoxPx}) — именно
     *  этот якорь передаётся в SchemeRenderer.paintScheme/cabX/cabY, у которых
     *  смещение каждой ячейки уже само по себе может быть отрицательным. */
    private int screenGridX(Screen s, double[] b, double sc, int padding) {
        return padding + (int) Math.round((s.getPosXMm() - b[0]) * sc);
    }

    private int screenGridY(Screen s, double[] b, double sc, int padding) {
        return padding + rigHeadroomPx() + (int) Math.round((s.getPosYMm() - b[1]) * sc);
    }

    /** Компактный режим для мини-превью (прериг): без подписей и без разметки под
     *  экраном, минимальные отступы, только выделение текущего экрана среди
     *  притушенных остальных — переиспользуется с этими же данными и в полноразмерном
     *  виде (обзор сцены), и в мини-виджете. */
    public void setCompact(boolean compact) {
        this.compact = compact;
        repaint();
    }

    private int padding() {
        if (detailMode && detailFit) {
            return PADDING_DETAIL_FIT;
        }
        return compact ? PADDING_COMPACT : PADDING;
    }

    private Screen screenAt(int px, int py) {
        Scene scene = model.getCurrentScene();
        double[] b = boundsMm();
        if (scene == null || b == null) {
            return null;
        }
        double sc = scaleFor(b, getWidth(), getHeight());
        int padding = padding();
        for (Screen s : scene.getScreens()) {
            CabinetType t = model.typeOf(s);
            if (t == null) {
                continue;
            }
            int[] box = screenBoxPx(s, t, b, sc, padding);
            if (px >= box[0] && px <= box[0] + box[2] && py >= box[1] && py <= box[1] + box[3]) {
                return s;
            }
        }
        return null;
    }

    private double scaleFor(double[] b, int width, int height) {
        if (stableViewInUse()) return sceneView.scale();
        if (detailMode && !detailFit) {
            return DETAIL_PX_PER_MM * detailZoom;
        }
        double fit = boundsToScale(b, width, Math.max(1, height - rigHeadroomPx()));
        return viewTransformActive() ? fit * viewZoom : fit;
    }

    /** v3.0: полосы уровня подвеса (лебёдки/ферма/точки, см. {@link #rigBands}) рисуются
     *  НАД прямоугольником экрана — резервируем эту высоту сверху КАЖДЫЙ раз, когда они
     *  вообще могут появиться (см. paint() — не рисуются в detailMode вовсе), иначе у
     *  экранов на самом верху раскладки полосы уезжают за пределы холста (баг-репорт
     *  2026-09-14 «ферма где-то за областью»). Централизованно здесь и в {@link
     *  #screenBoxPx}/{@link #screenGridY} (не на каждом отдельном вызывающем месте) —
     *  все места, где считается позиция экрана (отрисовка, хит-тест клика/драга),
     *  автоматически остаются согласованными друг с другом. */
    private int rigHeadroomPx() {
        return (showRiggingPoints && !detailMode) ? RIG_TOP_HEADROOM_PX : 0;
    }

    /** Только для тестов — открывает {@link #screenAndCabinetAt} (хит-тест клика по
     *  кабинету в detailMode, баг-репорт: "привязки/хитбоксы для уменьшенных
     *  кабинетов сломались"). Возвращает {@code {Screen, CabinetInstance}} (второй
     *  элемент может быть {@code null}), либо {@code null} целиком мимо любого
     *  экрана. */
    public Object[] screenAndCabinetAtForTest(int px, int py) {
        return screenAndCabinetAt(px, py);
    }

    /** Рендерит текущий вид в изображение заданного размера (для экспорта). */
    public BufferedImage renderImage(int width, int height) {
        return renderImage(width, height, 1.0);
    }

    /** {@code dpiScale} — множитель качества экспорта (см. {@code UserProfile#getDocExportDpi},
     *  1.0 = прежнее поведение), см. аналогичный параметр
     *  {@code SchemaCanvasPanel#renderImage(int, int, boolean, double)}. */
    public BufferedImage renderImage(int width, int height, double dpiScale) {
        return renderImage(width, height, dpiScale, false);
    }

    /** Export with a legend below the requested drawing area. Width is unchanged; height includes the footer. */
    public BufferedImage renderImageWithLegend(int width, int height, double dpiScale) {
        return renderImage(width, height, dpiScale, true);
    }

    private BufferedImage renderImage(int width, int height, double dpiScale, boolean includeLegend) {
        List<String> keys = includeLegend && detailMode && showChains
                ? List.of(DocumentText.get(detailPower ? "legend.wiring.power" : "legend.wiring.signal"))
                : List.of();
        var legend = DiagramLegend.layout(Math.max(1, width - 32), 14, keys);
        int extra = keys.isEmpty() ? 0 : legend.height() + 32;
        BufferedImage img = new BufferedImage(Math.max(1, (int) Math.round(width * dpiScale)),
                Math.max(1, (int) Math.round((height + extra) * dpiScale)), BufferedImage.TYPE_INT_RGB);
        Graphics2D g2 = img.createGraphics();
        g2.scale(dpiScale, dpiScale);
        renderingImage = true;
        try {
            Graphics2D drawing = (Graphics2D) g2.create();
            try { paint(drawing, width, height); }
            finally { drawing.dispose(); }
            if (extra > 0) {
                g2.setColor(Palette.BG); g2.fillRect(0, height, width, extra);
                legend.paint(g2, 16, height + 16, Palette.TEXT);
            }
        } finally {
            renderingImage = false;
            g2.dispose();
        }
        return img;
    }

    @Override
    protected void paintComponent(Graphics g) {
        super.paintComponent(g);
        agentVisuals.paint((Graphics2D) g, this::paintSceneContents);
    }

    @Override public void repaint(long tm, int x, int y, int width, int height) {
        if (agentVisuals != null) agentVisuals.invalidate();
        super.repaint(tm, x, y, width, height);
    }

    java.awt.geom.Rectangle2D agentTargetBounds(com.vjstb.ledscheme.api.ApiActivity.Target target) {
        Scene scene = model.getCurrentScene();
        if (scene == null || target == null || target.screenId() == null
                || target.sceneId() != null && !target.sceneId().equals(scene.getId())) return null;
        double[] bounds = boundsMm();
        if (bounds == null) return null;
        for (Screen screen : shownScreens(scene)) if (target.screenId().equals(screen.getId())) {
            CabinetType type = model.typeOf(screen);
            if (type == null) return null;
            int[] box = screenBoxPx(screen, type, bounds, scaleFor(bounds, getWidth(), getHeight()), padding());
            return new java.awt.geom.Rectangle2D.Double(box[0] + (viewTransformActive() ? viewPanX : 0),
                    box[1] + (viewTransformActive() ? viewPanY : 0), box[2], box[3]);
        }
        return null;
    }

    private void paintSceneContents(Graphics2D g) {
        Graphics2D g2 = (Graphics2D) g.create();
        if (settings != null) {
            UnitOverlayPainter.setNumbering(settings.activeProfile().getReceiverCardNumbering());
        }
        if (viewTransformActive()) {
            clampViewPan();
            g2.translate(viewPanX, viewPanY);
        }
        paint(g2, getWidth(), getHeight());
    }

    private void paint(Graphics2D g2, int width, int height) {
        g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g2.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
        g2.setColor(Palette.BG);
        g2.fillRect(0, 0, width, height);

        Scene scene = model.getCurrentScene();
        double[] b = boundsMm();
        if (scene == null || b == null) {
            g2.setColor(Palette.MUTED);
            g2.setFont(getFont().deriveFont(compact ? 11f : 14f));
            String msg = compact ? UiText.get("stageCanvas", "screens.none")
                    : (scene == null ? UiText.get("stageCanvas", "scene.choose") : UiText.get("stageCanvas", "scene.empty"));
            int tw = g2.getFontMetrics().stringWidth(msg);
            g2.drawString(msg, Math.max(4, (width - tw) / 2), height / 2);
            g2.dispose();
            return;
        }

        double sc = scaleFor(b, width, height);
        int padding = padding();
        Set<Screen> overlapping = overlappingScreens(scene);
        // Цепочки хранятся на уровне сцены (Task #78) — один и тот же полный список
        // передаётся paintScheme для КАЖДОГО экрана сцены ниже; каждый экран сам
        // рисует ровно тот кусок каждой цепочки, что резолвится на его кабинеты,
        // поэтому переход цепочки с одного экрана на другой корректно рисуется на
        // обоих без отдельного прохода "через границу" (см. также CanvasPanel).
        List<com.vjstb.ledscheme.model.PowerChain> scenePowerChains = scene.getPowerChains();
        List<com.vjstb.ledscheme.model.SignalChain> sceneSignalChains = scene.getSignalChains();
        // Экран + прямоугольник его детальной сетки — заполняется ниже для каждого
        // экрана, где реально нарисован paintScheme, нужно только чтобы потом
        // дорисовать САМ ПЕРЕХОД цепочки через границу между экранами (см.
        // drawCrossScreenBridges) — единственное, что paintScheme нарисовать не
        // может (обе точки перехода в разных локальных системах координат разных
        // экранов); внутренние отрезки цепочки внутри каждого экрана рисует сам
        // paintScheme, т.к. ему передаётся ПОЛНЫЙ список цепочек сцены.
        java.util.Map<String, CabinetGrid> screenBoxes = new java.util.HashMap<>();
        for (Screen s : shownScreens(scene)) {
            CabinetType t = model.typeOf(s);
            if (t == null) {
                continue;
            }
            int[] box = screenBoxPx(s, t, b, sc, padding);
            int x = box[0], y = box[1], w = box[2], h = box[3];
            int gridX = screenGridX(s, b, sc, padding);
            int gridY = screenGridY(s, b, sc, padding);

            boolean current = s == screens.get();
            boolean overlapped = overlapping.contains(s);
            // В detailMode сплошная заливка всего прямоугольника экрана избыточна —
            // SchemeRenderer.paintScheme ниже сам закрашивает каждый кабинет отдельно —
            // и, что важнее, при физическом наложении экранов эта заливка была бы
            // НЕПРОЗРАЧНОЙ и стирала бы уже нарисованную сетку соседнего экрана в
            // зоне пересечения (см. комментарий у paintScheme ниже), поэтому в
            // detailMode её не рисуем вовсе.
            if (!detailMode) {
                Color fill;
                if (overlapped) {
                    fill = blendRed(Palette.PHASE_NONE);
                } else if (compact) {
                    // Компактный обзор (мини-превью прерига) раньше показывал экран
                    // пустым НЕЗАВИСИМО от факта расключения — зелёный оттенок,
                    // пропорциональный доле уже расключённых кабинетов, даёт видеть
                    // текущее состояние расключения, не переключаясь на детальный вид.
                    // Цветная метка зоны/площадки (v3.0), если назначена, подмешивается
                    // В ТУ ЖЕ базу ДО зелёного оттенка расключения — оба сигнала должны
                    // читаться одновременно (метка не должна тонуть под "всё расключено").
                    java.awt.Color tag = s.getTagColor().color();
                    Color base = tag != null ? blendTag(current ? Palette.PHASE_NONE : Palette.CELL_FILL, tag)
                            : (current ? Palette.PHASE_NONE : Palette.CELL_FILL);
                    fill = blendGreen(base, wiredFraction(s) * 0.6);
                } else {
                    fill = Palette.PHASE_NONE;
                }
                g2.setColor(fill);
                g2.fillRect(x, y, w, h);
            }
            g2.setColor(overlapped ? Color.RED : (current ? Palette.ACCENT : Palette.CELL_BORDER));
            g2.setStroke(overlapped
                    ? new BasicStroke(2f, BasicStroke.CAP_BUTT, BasicStroke.JOIN_ROUND, 0, new float[]{6, 4}, 0)
                    : new BasicStroke(current ? 2.5f : 1.4f));
            g2.drawRect(x, y, w, h);

            if (showRiggingPoints && !detailMode && s.getMountType() == com.vjstb.ledscheme.model.ScreenMountType.RIGGED
                    && s.getRiggingPointsCount() > 0) {
                double screenWidthMm = t.getWidthMm() * s.getCols();
                com.vjstb.ledscheme.service.RiggingCalc.Result riggingResult =
                        com.vjstb.ledscheme.service.RiggingCalc.compute(s, t, model.getWorkspace(),
                                s.getRiggingPointsCount());
                com.vjstb.ledscheme.service.TrussCalc.Result trussResult =
                        com.vjstb.ledscheme.service.TrussCalc.compute(s, t, model.getWorkspace());
                RigBands rb = rigBands(y);
                int neededHeight = rb.trussBottom() - rb.pointsTop();
                if (hasRoomAboveForRigBand(scene, s, b, sc, padding, x, y, w, neededHeight)) {
                    drawRiggingPoints(g2, riggingResult, screenWidthMm, x, rb.pointsTop(), rb.pointsBottom(), w);
                    if (!trussResult.profileMissing() && !trussResult.catalogEmpty()) {
                        drawRiggingTruss(g2, trussResult, screenWidthMm, x, rb.trussTop(), rb.trussBottom(), w);
                    }
                } else {
                    // Полоса не влезает (см. hasRoomAboveForRigBand) -- тонкая белая
                    // черта прямо над экраном вместо полного исчезновения: знак "здесь
                    // есть ферма", без попытки нарисовать её в деталях там, где места
                    // объективно нет (баг-репорт 2026-09-14).
                    Color prevColor = g2.getColor();
                    g2.setColor(Color.WHITE);
                    g2.fillRect(x, y - WHITE_STRIP_H, w, WHITE_STRIP_H);
                    g2.setColor(prevColor);
                }
            }

            if (detailMode) {
                double cellW = t.getWidthMm() * sc;
                double cellH = t.getHeightMm() * sc;
                if (cellW >= DETAIL_MIN_CELL_PX && cellH >= DETAIL_MIN_CELL_PX) {
                    // Экраны, физически перекрывающиеся по координатам (мм), рисуются здесь
                    // друг за другом в одних и тех же пикселях — без прозрачности каждый
                    // следующий экран (кабинеты которого тоже красятся сплошной заливкой)
                    // полностью стирал бы уже нарисованную сетку предыдущего в зоне
                    // пересечения, и казалось бы, что там нет ни сетки, ни цепочки вовсе
                    // (хотя данные коммутации на самом деле никак не зависят от наложения —
                    // у каждого экрана своя независимая сетка кабинетов). Полупрозрачность
                    // делает оба экрана в зоне пересечения видимыми одновременно.
                    if (overlapped) {
                        Graphics2D go = (Graphics2D) g2.create();
                        go.setComposite(AlphaComposite.getInstance(AlphaComposite.SRC_OVER, 0.55f));
                        SchemeRenderer.paintSchemeGrid(go, s, t, cellW, cellH, gridX, gridY, model.getWorkspace());
                        drawCabinetOverrideMarks(go, s, t, cellW, cellH, gridX, gridY, true);
                        if (showChains) {
                            SchemeRenderer.paintSchemeChains(go, s, detailPower, cellW, cellH, gridX, gridY, t,
                                    model.getWorkspace(), scenePowerChains, sceneSignalChains,
                                    model.controllersInScene(scene));
                        }
                        if (chainController != null && chainController.isChainBuilding()) {
                            drawChainBuildingOverlay(go, s, cellW, cellH, gridX, gridY);
                        }
                        drawCabinetOverrideMarks(go, s, t, cellW, cellH, gridX, gridY, false);
                        go.dispose();
                    } else {
                        SchemeRenderer.paintSchemeGrid(g2, s, t, cellW, cellH, gridX, gridY, model.getWorkspace());
                        // v3.0: подсветка кабинетов с переопределением типа/формы — раньше
                        // это рисовал сам ShapeEditorPanel в своей отдельной упрощённой сетке
                        // (баг-репорт 2026-09-14: "поправь отображение изменённых кабинетов" —
                        // после переноса правки в этот, общий, рендер сетки типа/формы
                        // визуально никак не выделялись, хотя переопределение реально
                        // применялось). Заливка (fillPass=true) кладётся между сеткой и
                        // цепочками — см. javadoc drawCabinetOverrideMarks про баг-репорт
                        // 2026-09-16 (заливка перекрывала цепочку). Этот весь блок целиком
                        // общий с реальным холстом расключения (CanvasPanel), туда эту
                        // подсветку добавлять не нужно.
                        drawCabinetOverrideMarks(g2, s, t, cellW, cellH, gridX, gridY, true);
                        if (showChains) {
                            SchemeRenderer.paintSchemeChains(g2, s, detailPower, cellW, cellH, gridX, gridY, t,
                                    model.getWorkspace(), scenePowerChains, sceneSignalChains,
                                    model.controllersInScene(scene));
                        }
                        if (chainController != null && chainController.isChainBuilding()) {
                            drawChainBuildingOverlay(g2, s, cellW, cellH, gridX, gridY);
                        }
                        drawCabinetOverrideMarks(g2, s, t, cellW, cellH, gridX, gridY, false);
                    }
                    // NB: НОМИНАЛЬНОЕ начало сетки (gridX/gridY), не расширенный бокс x/y —
                    // locateCabinet ниже вызывает cabX/cabY, которые сами уже прибавляют
                    // (возможно отрицательное) мм-смещение конкретного кабинета поверх
                    // этого якоря, поэтому якорь должен оставаться «как если бы смещений
                    // не было», иначе смещение учлось бы дважды.
                    screenBoxes.put(s.getId(), new CabinetGrid(gridX, gridY, cellW, cellH));
                }
                g2.setColor(overlapped ? Color.RED : (current ? Palette.ACCENT : new Color(0xc0, 0xc8, 0xd0)));
                g2.setFont(getFont().deriveFont(Font.BOLD, detailFit ? 10f : 12f));
                g2.drawString(s.getName(), x + 3, y - (detailFit ? 3 : 4));
                continue;
            }

            if (compact) {
                if (current) {
                    g2.setColor(Palette.ACCENT);
                    g2.setFont(getFont().deriveFont(Font.BOLD, 11f));
                    String name = s.getName();
                    if (g2.getFontMetrics().stringWidth(name) <= w - 6 && h >= 18) {
                        g2.drawString(name, x + 3, y + 13);
                    }
                }
                continue;
            }

            ScreenStats st = ScreenLogic.stats(s, t, model.getWorkspace());
            g2.setColor(overlapped ? Color.RED : (current ? Palette.ACCENT : new Color(0xc0, 0xc8, 0xd0)));
            g2.setFont(getFont().deriveFont(Font.BOLD, 12f));
            g2.drawString(s.getName(), x + 4, y + 16);
            g2.setColor(Palette.MUTED);
            g2.setFont(getFont().deriveFont(Font.PLAIN, 10f));
            g2.drawString(st.resolutionWidthPx() + "×" + st.resolutionHeightPx() + " px", x + 4, y + 30);
            double[] physicalMm = ScreenLogic.physicalSizeMm(s, t, model.getWorkspace());
            g2.drawString(UiText.get("stageCanvas", "dimensions", Math.round(physicalMm[0]), Math.round(physicalMm[1])), x + 4, y + 43);
        }

        // Сам переход цепочки через границу между экранами — единственное, что
        // paintScheme нарисовать не может (см. комментарий выше). Регрессия Task #78:
        // раньше это рисовалось только для сигнала (drawCrossScreenChainSegments,
        // Task #69) — при переносе цепочек на уровень сцены весь метод был удалён
        // как якобы избыточный, но избыточной была только часть, дублирующая ВНУТРЕННИЕ
        // отрезки (это теперь и правда делает paintScheme) — сам переход границы
        // по-прежнему нужно рисовать отдельно, и для питания тоже (раньше не рисовался
        // вовсе). Только для РЕЖИМА, который сейчас показан (detailPower) — иначе
        // мост чужого режима протекал бы поверх текущего вида (см. Task #78 follow-up).
        // showChains=false (см. javadoc поля) — Сетап вообще не должен рисовать цепочки,
        // включая переход через границу экранов.
        if (detailMode && showChains) {
            if (detailPower) {
                drawCrossScreenBridges(g2, scene, scenePowerChains, List.of(), screenBoxes);
            } else {
                drawCrossScreenBridges(g2, scene, List.of(), sceneSignalChains, screenBoxes);
            }
            // Переход ЕЩЁ НЕ СОХРАНЁННОЙ (строящейся) цепочки через границу экранов —
            // тем же приёмом, что и для уже сохранённых цепочек выше, но по активному
            // списку кабинетов контроллера, а не по scene.getPowerChains()/getSignalChains()
            // (Task #8/v1.6: раньше сам переход между экранами при построении был
            // не виден, пока не завершишь Esc-ом и он не станет сохранённой цепочкой).
            if (chainController != null && chainController.isChainBuilding()) {
                Color activeColor = detailPower ? Palette.phaseColor(model.getActivePhase()) : Color.WHITE;
                drawBridgeSegments(g2, scene, chainController.activeChainCabIds(), activeColor, screenBoxes);
            }
        }

        if (showSurfaces && screenFilter == null) {
            paintSurfaces(g2, scene, b, sc, padding);
        }

        if (!overlapping.isEmpty() && !compact) {
            g2.setColor(Color.RED);
            g2.setFont(getFont().deriveFont(Font.BOLD, 12f));
            g2.drawString(UiText.get("stageCanvas", "screen.overlap"),
                    padding, height - 10);
        }

        if (detailMode) {
            drawCabinetTypeOverrideLegend(g2, scene, width, height);
        }

        drawSnapGuides(g2, screenBoxes, b, sc, padding, width, height);

        if (selectionEditor != null && detailMode && chainController == null) {
            selectionEditor.paintOverlay(g2);
        }

        g2.dispose();
    }

    /** Легенда типов кабинета (см. {@link #drawCabinetOverrideMarks}/{@link
     *  #typeColorFor}) — какой цвет какой ТИП означает, иначе цвет переопределения на
     *  схеме ничего не говорит без открытия радиального меню каждой ячейки (баг-репорт:
     *  "показывать в табличке к какой категории применялся конкретный цвет"). Состав —
     *  см. {@link #legendTypeIds}: значение {@code true} — тип реально закрашен на схеме
     *  (переопределение) → закрашенный квадратик; {@code false} — только БАЗОВЫЙ тип
     *  экрана с частичным переопределением, на схеме НЕ закрашен (баг-репорт 2026-09-30,
     *  второй раунд: закраска большинства ячеек экрана цветом базового типа оказалась
     *  навязчивой — от неё отказались, оставив только имя в легенде) → пустой контур,
     *  честно показывающий «на схеме этому имени не соответствует никакой заливки».
     *  Ничего не рисует, если легенде нечего показать. */
    private void drawCabinetTypeOverrideLegend(Graphics2D g2, Scene scene, int width, int height) {
        java.util.LinkedHashMap<String, Boolean> usedTypeIds = legendTypeIds(scene);
        if (usedTypeIds.isEmpty()) {
            return;
        }
        List<CabinetType> types = new ArrayList<>();
        for (String id : usedTypeIds.keySet()) {
            CabinetType t = model.getWorkspace().cabinetTypeById(id);
            if (t != null) {
                types.add(t);
            }
        }
        if (types.isEmpty()) {
            return;
        }
        g2.setFont(getFont().deriveFont(Font.PLAIN, 11f));
        java.awt.FontMetrics fm = g2.getFontMetrics();
        int swatch = 10, gap = 6, rowH = fm.getHeight() + 4;
        int legendW = 0;
        for (CabinetType t : types) {
            legendW = Math.max(legendW, swatch + gap + fm.stringWidth(t.getName()));
        }
        int legendH = types.size() * rowH + 8;
        int lx = width - legendW - 28, ly = height - legendH - 12;
        g2.setColor(new Color(0, 0, 0, 170));
        g2.fillRoundRect(lx - 6, ly - 4, legendW + 24, legendH, 8, 8);
        int y = ly + rowH - 4;
        for (CabinetType t : types) {
            if (Boolean.TRUE.equals(usedTypeIds.get(t.getId()))) {
                g2.setColor(typeColorFor(t));
                g2.fillRect(lx, y - swatch + 2, swatch, swatch);
            } else {
                g2.setColor(Palette.MUTED);
                g2.drawRect(lx, y - swatch + 2, swatch - 1, swatch - 1);
            }
            g2.setColor(Color.WHITE);
            g2.drawString(t.getName(), lx + swatch + gap, y);
            y += rowH;
        }
    }

    /** Состав легенды (см. {@link #drawCabinetTypeOverrideLegend}) — какие типы кабинетов
     *  ей нужно назвать и закрашен ли соответствующий квадратик (значение map): типы,
     *  РЕАЛЬНО использованные переопределением хотя бы одной видимой ячейки — {@code
     *  true}; плюс базовый (по умолчанию) тип каждого экрана, где переопределение есть
     *  хотя бы у одной ячейки И при этом остаются видимые базовые ячейки — {@code false}
     *  (на схеме он ничем не закрашен, см. {@link #drawCabinetOverrideMarks}, только
     *  назван в легенде). Тип, использованный И как чьё-то переопределение, И как чей-то
     *  базовый — {@code true} (закрашенный квадратик всё равно есть у переопределения).
     *  Порядок — по порядку обхода экранов/кабинетов сцены (не алфавитный). */
    private java.util.LinkedHashMap<String, Boolean> legendTypeIds(Scene scene) {
        java.util.LinkedHashMap<String, Boolean> usedTypeIds = new java.util.LinkedHashMap<>();
        for (Screen s : shownScreens(scene)) {
            boolean screenHasOverride = false;
            boolean screenHasDefault = false;
            for (CabinetInstance c : s.getCabinets()) {
                if (c.isHidden()) {
                    continue;
                }
                if (c.getCabinetTypeId() != null) {
                    usedTypeIds.put(c.getCabinetTypeId(), true);
                    screenHasOverride = true;
                } else {
                    screenHasDefault = true;
                }
            }
            if (screenHasOverride && screenHasDefault) {
                CabinetType defaultType = model.typeOf(s);
                if (defaultType != null) {
                    usedTypeIds.putIfAbsent(defaultType.getId(), false);
                }
            }
        }
        return usedTypeIds;
    }

    /** Только для тестов — состав легенды {@link #drawCabinetTypeOverrideLegend} как
     *  имена типов (стабильный порядок, см. {@link #legendTypeIds}), без разбора пикселей
     *  отрисованного изображения. */
    public List<String> legendTypeNamesForTest(Scene scene) {
        List<String> names = new ArrayList<>();
        for (String id : legendTypeIds(scene).keySet()) {
            CabinetType t = model.getWorkspace().cabinetTypeById(id);
            if (t != null) {
                names.add(t.getName());
            }
        }
        return names;
    }

    /** Направляющие линии Shift-прилипания кабинета (см. snapCabinetOffset) — тот же
     *  стиль, что и в SchemaCanvasPanel/CanvasEditorPanel. snapGuideAbsMmX/Y хранят
     *  цель в мм относительно начала СЕТКИ ЭКРАНА — переводим в экранные px через
     *  {@code screenBoxes} (тот же offset/масштаб, что уже посчитан для отрисовки
     *  сетки этого экрана чуть выше в этом же вызове paintComponent). */
    private void drawSnapGuides(Graphics2D g2, java.util.Map<String, CabinetGrid> screenBoxes, double[] b, double sc,
                                 int padding, int width, int height) {
        if ((snapGuideAbsMmX != null || snapGuideAbsMmY != null) && draggingCabinetScreen != null) {
            CabinetGrid box = screenBoxes.get(draggingCabinetScreen.getId());
            if (box != null) {
                int gridX = box.x();
                int gridY = box.y();
                g2.setColor(Color.MAGENTA);
                g2.setStroke(new BasicStroke(1f, BasicStroke.CAP_BUTT, BasicStroke.JOIN_ROUND, 0, new float[]{4, 4}, 0));
                if (snapGuideAbsMmX != null) {
                    int x = (int) Math.round(gridX + snapGuideAbsMmX * sc);
                    g2.drawLine(x, 0, x, height);
                }
                if (snapGuideAbsMmY != null) {
                    int y = (int) Math.round(gridY + snapGuideAbsMmY * sc);
                    g2.drawLine(0, y, width, y);
                }
            }
        }
        // v3.0: направляющие Shift-прилипания ЦЕЛОГО экрана (см. snapScreenPosition) —
        // цель в АБСОЛЮТНЫХ мм сцены (не мм относительно сетки одного экрана, как у
        // кабинетных направляющих выше), переводим в px той же формулой, что и
        // screenBoxPx/screenGridY для координаты экрана (padding + rigHeadroomPx()).
        if ((screenSnapGuideAbsMmX != null || screenSnapGuideAbsMmY != null) && draggingScreen != null) {
            g2.setColor(Color.MAGENTA);
            g2.setStroke(new BasicStroke(1f, BasicStroke.CAP_BUTT, BasicStroke.JOIN_ROUND, 0, new float[]{4, 4}, 0));
            if (screenSnapGuideAbsMmX != null) {
                int x = padding + (int) Math.round((screenSnapGuideAbsMmX - b[0]) * sc);
                g2.drawLine(x, 0, x, height);
            }
            if (screenSnapGuideAbsMmY != null) {
                int y = padding + rigHeadroomPx() + (int) Math.round((screenSnapGuideAbsMmY - b[1]) * sc);
                g2.drawLine(0, y, width, y);
            }
        }
    }

    /** Живая отрисовка ЕЩЁ НЕ сохранённой цепочки поверх детальной сетки конкретного
     *  экрана — аналог блока isChainBuilding() в CanvasPanel.paintComponent, которого
     *  раньше не было в общем обзоре сцены (Task #8/v1.6): построение цепочки из
     *  «показать все экраны» уже было возможно (см. setChainController), но сам
     *  процесс был не виден, пока не завершишь Esc-ом. active может содержать id
     *  кабинетов ДРУГИХ экранов сцены (цепочка сигнала может физически продолжаться
     *  туда) — SchemeRenderer.drawChain сам молча пропускает отрезки, где кабинет не
     *  резолвится на этот scr, как и paintScheme выше для сохранённых цепочек. */
    private void drawChainBuildingOverlay(Graphics2D g2, Screen s, double cellW, double cellH, int offX, int offY) {
        List<String> active = chainController.activeChainCabIds();
        Color c = detailPower ? Palette.phaseColor(model.getActivePhase()) : Color.WHITE;
        CabinetType type = model.typeOf(s);
        java.awt.Stroke prevStroke = g2.getStroke();
        Color prevColor = g2.getColor();
        for (String id : active) {
            // звено — кабинет либо карта/блок: подсвечиваем все его ячейки (трек D)
            for (CabinetInstance cab : com.vjstb.ledscheme.service.ChainLinks.cabinetsOf(s, id)) {
                int x = cabX(cab, type, cellW, offX);
                int y = cabY(cab, type, cellH, offY);
                int ew = effW(cab, type, cellW);
                int eh = effH(cab, type, cellH);
                g2.setColor(Color.WHITE);
                g2.setStroke(new BasicStroke(2f));
                g2.drawRect(x + 1, y + 1, ew - 2, eh - 2);
            }
        }
        SchemeRenderer.drawChain(g2, s, active, c, true, cellW, cellH, offX, offY, model.typeOf(s), model.getWorkspace());
        if (s == screens.get()) {
            int cr = chainController.cursorRow();
            int cc = chainController.cursorCol();
            if (cr >= 0 && cc >= 0) {
                java.awt.Rectangle r = new CabinetGrid(offX, offY, cellW, cellH).cell(cc, cr);
                g2.setColor(Color.YELLOW);
                g2.setStroke(new BasicStroke(2f, BasicStroke.CAP_BUTT, BasicStroke.JOIN_MITER, 10f, new float[]{4, 3}, 0));
                g2.drawRect(r.x + 3, r.y + 3, r.width - 6, r.height - 6);
            }
        }
        g2.setStroke(prevStroke);
        g2.setColor(prevColor);
    }

    /** Полосы подвеса НАД экраном, в пикселях текущей раскладки — сверху вниз: точки
     *  (жёлтые треугольники — то, что пользователь называет "лебёдками", верхняя
     *  точка подвеса), затем ферма прямо над экраном (баг-репорт 2026-09-14: раньше
     *  порядок был обратный — исправлено). Отдельного визуального "колпака" лебёдок
     *  больше нет (тоже баг-репорт — был лишним, самих лебёдок как таковых на схеме
     *  не рисуем, только точку подвеса). Общая геометрия и для отрисовки ({@link
     *  #paint}), и для хит-теста клика ({@link #rigLevelAt}) — один источник истины.
     *  <b>Экран — единственная помеченная/кликабельная сущность</b>: вся полоса
     *  целиком (или {@link #WHITE_STRIP_H заглушка}, если места не хватило) — ОДНА
     *  зона клика, относящаяся к экрану. */
    private record RigBands(int pointsTop, int pointsBottom, int trussTop, int trussBottom) {
    }

    private static final int RIG_POINTS_GAP = 6;
    private static final int RIG_BAND_GAP = 4;
    /** Фиксированные размеры — баг-репорт 2026-09-14: раньше высота полос/размер
     *  точек масштабировались от пиксельной ширины экрана ({@code w}), из-за чего
     *  крупные экраны получали заметно более крупные метки фермы/точек, чем мелкие —
     *  по фидбэку размер должен быть ОДИНАКОВЫМ для всех экранов независимо от их
     *  собственной ширины. */
    private static final int RIG_TRUSS_H = 10;
    private static final int RIG_POINT_SIZE = 9;
    /** Суммарная высота полос + зазоров (см. {@link #rigBands}): pointSize(9) +
     *  gap(4) + trussH(10) + gap(6) = 29, с запасом — см. {@link #rigHeadroomPx}. */
    private static final int RIG_TOP_HEADROOM_PX = 34;
    /** Высота полосы-заглушки ("здесь есть ферма, но полностью не показана из-за
     *  нехватки места") — см. {@link #hasRoomAboveForRigBand}/{@link #paint}. */
    private static final int WHITE_STRIP_H = 3;

    private static RigBands rigBands(int screenTopY) {
        int trussBottom = screenTopY - RIG_POINTS_GAP;
        int trussTop = trussBottom - RIG_TRUSS_H;
        int pointsBottom = trussTop - RIG_BAND_GAP;
        int pointsTop = pointsBottom - RIG_POINT_SIZE;
        return new RigBands(pointsTop, pointsBottom, trussTop, trussBottom);
    }

    /** true, если между верхним краем экрана ({@code y}) и {@code neededHeight}
     *  пикселей выше него НЕТ другого экрана сцены — при вертикальной стыковке
     *  экранов (см. "экраны могут располагаться друг под другом") полный размер
     *  полосы туда физически не влезает; вызывающий код рисует/кликает {@link
     *  #WHITE_STRIP_H заглушку} вместо полной полосы (баг-репорт 2026-09-14: по
     *  фидбэку — НЕ подсвечивать столкновение красным, как обычное физическое
     *  наложение кабинетов, а именно схлопывать полосу до тонкой белой черты; при
     *  приближении, когда места снова достаточно, полоса рисуется полностью).
     *  Смотрит на РЕАЛЬНЫЕ боксы всех экранов сцены (не только соседей по списку),
     *  совпадение по X — пересечение прямоугольников, не только точное совпадение
     *  краёв. */
    private boolean hasRoomAboveForRigBand(Scene scene, Screen self, double[] b, double sc, int padding,
                                            int x, int y, int w, int neededHeight) {
        int bandTop = y - neededHeight;
        for (Screen other : scene.getScreens()) {
            if (other == self) {
                continue;
            }
            CabinetType ot = model.typeOf(other);
            if (ot == null) {
                continue;
            }
            int[] ob = screenBoxPx(other, ot, b, sc, padding);
            int ox = ob[0], oy = ob[1], ow = ob[2], oh = ob[3];
            boolean overlapsX = x < ox + ow && ox < x + w;
            boolean bottomInBand = oy + oh > bandTop && oy + oh <= y;
            if (overlapsX && bottomInBand) {
                return false;
            }
        }
        return true;
    }

    /** Экран под пикселем ({@code px},{@code py}) в полосе подвеса НАД ним (ферма/
     *  точки — см. {@link #rigBands} — либо {@link #WHITE_STRIP_H заглушка}, если
     *  {@link #hasRoomAboveForRigBand} не хватило места), для клика на холсте.
     *  <b>Одна и та же метка на весь экран</b> (баг-репорт v3.0 2026-09-14: раньше
     *  лебёдки и ферма были самостоятельными кликабельными уровнями со своими
     *  карточками — по фидбэку экран должен быть единственным помеченным элементом):
     *  клик по любой части полосы (или заглушки) ЛЮБОГО RIGGED-экрана сцены
     *  возвращает {@code screen} — {@code SetupStagePanel} открывает для него ОДНУ
     *  карточку "Подвес" со всеми полями сразу. Геометрия — та же, что рисует {@link
     *  #paint}, пересчитанная заново из состояния модели (тот же приём, что {@link
     *  #screenAt}: без кэша между отрисовкой и кликом). {@code null}, если клик мимо
     *  полосы ЛЮБОГО экрана сцены — в т.ч. клик по самому прямоугольнику экрана (тот
     *  должен ловить обычный {@link #screenAt}, не эта функция). */
    private Screen rigLevelAt(int px, int py) {
        Scene scene = model.getCurrentScene();
        double[] b = boundsMm();
        if (scene == null || b == null) {
            return null;
        }
        double sc = scaleFor(b, getWidth(), getHeight());
        int padding = padding();
        for (Screen s : scene.getScreens()) {
            if (s.getMountType() != com.vjstb.ledscheme.model.ScreenMountType.RIGGED
                    || s.getRiggingPointsCount() <= 0) {
                continue;
            }
            CabinetType t = model.typeOf(s);
            if (t == null) {
                continue;
            }
            int[] box = screenBoxPx(s, t, b, sc, padding);
            int x = box[0], y = box[1], w = box[2];
            if (px < x || px > x + w) {
                continue;
            }
            RigBands rb = rigBands(y);
            int neededHeight = rb.trussBottom() - rb.pointsTop();
            boolean hasRoom = hasRoomAboveForRigBand(scene, s, b, sc, padding, x, y, w, neededHeight);
            int top = hasRoom ? rb.pointsTop() : y - WHITE_STRIP_H;
            if (py >= top && py <= y) {
                return s;
            }
        }
        return null;
    }

    /** Точки подвеса — маркеры-треугольники (визуализация результата «Рассчитать точки
     *  подвеса» из прерига), позиционированные по РЕАЛЬНЫМ координатам расчёта ({@link
     *  com.vjstb.ledscheme.service.RiggingCalc.PointLoad#xMm()}, считанным от краёв фермы —
     *  см. {@code RiggingCalc} class-javadoc), а не равномерным делением по числу точек, как
     *  раньше — иначе при свесе/отступе фермы (см. {@link #drawRiggingTruss}) точки на этой
     *  картинке визуально разъехались бы с фермой, нарисованной над ними. Полоса ({@code
     *  topY}..{@code bottomY}) — {@link #rigBands}, слегка НАД самим экраном (баг-репорт
     *  v3.0 — раньше треугольник начинался прямо на верхнем крае экрана, сливаясь с ним).
     *  {@code widthMm <= 0} (тип кабинета неизвестен) — точки не рисуются вовсе
     *  (масштабировать нечем). Рисуются в общей раскладке сцены (этот же класс — «Показать
     *  все экраны» и мини-превью прерига), а не только как число в поле. */
    private static void drawRiggingPoints(Graphics2D g2, com.vjstb.ledscheme.service.RiggingCalc.Result result,
            double widthMm, int x, int topY, int bottomY, int w) {
        int n = result.points().size();
        if (n == 0 || widthMm <= 0) {
            return;
        }
        int size = bottomY - topY;
        Color prevColor = g2.getColor();
        java.awt.Stroke prevStroke = g2.getStroke();
        g2.setColor(Color.YELLOW);
        g2.setStroke(new BasicStroke(1f));
        for (com.vjstb.ledscheme.service.RiggingCalc.PointLoad p : result.points()) {
            int px = x + (int) Math.round(p.xMm() / widthMm * w);
            int[] xs = {px - size / 2, px + size / 2, px};
            int[] ys = {topY, topY, bottomY};
            g2.fillPolygon(xs, ys, 3);
            g2.drawPolygon(xs, ys, 3);
        }
        g2.setColor(prevColor);
        g2.setStroke(prevStroke);
    }

    /** Ферма подвеса — сегменты каталожных длин (см. {@code service.TrussCalc}) рисуются в
     *  полосе ({@code topY}..{@code bottomY}, из {@link #rigBands}) НАД рядом точек, той же
     *  пиксельной шкалой (мм экрана → px), со сдвигом на {@code truss.leftOffsetMm()} — та
     *  же формула перевода координат, что {@code RiggingCalc.compute} использует для {@code
     *  PointLoad#xMm()}. {@code result.pieces()} разворачивается в ОТДЕЛЬНЫЕ сегменты (не
     *  один прямоугольник на группу одинаковых длин — иначе стык между двумя кусками одной
     *  длины визуально терялся бы), отсортированные по убыванию длины и уложенные слева
     *  направо в координатах, локальных для фермы — раскладка ДЕТЕРМИНИРОВАНА, но не
     *  привязана к реальному проектному порядку сегментов (тот нигде не хранится). Рисуются
     *  РЕАЛЬНОЙ физической длиной каждого куска, БЕЗ обрезки по целевой длине экрана —
     *  баг-репорт 2026-09-14: раньше последний сегмент клэмпился {@code
     *  Math.min(cursorMm+len, targetMm)}, из-за чего ферма из одного куска 2м на 1.5м экран
     *  визуально выглядела как ~1м (обрезанная по краю экрана), маскируя реальный физический
     *  излишек, который как раз важно ВИДЕТЬ. Диапазон закономерно может выходить за {@code
     *  [x, x+w]} и при свесе фермы, и при излишке комплекта — это ожидаемо, не обрезается. */
    private static void drawRiggingTruss(Graphics2D g2, com.vjstb.ledscheme.service.TrussCalc.Result truss,
            double widthMm, int x, int topY, int bottomY, int w) {
        if (truss.pieces() == null || truss.pieces().isEmpty() || widthMm <= 0) {
            return;
        }
        List<Double> segMm = new ArrayList<>();
        for (com.vjstb.ledscheme.service.CableSpecCalc.Piece p : truss.pieces()) {
            for (int i = 0; i < p.count(); i++) {
                segMm.add(p.lengthM() * 1000.0);
            }
        }
        segMm.sort(java.util.Comparator.reverseOrder());

        int trussH = bottomY - topY;
        double leftOffsetMm = truss.gridLeftOffsetMm();
        double cursorMm = 0;
        Color prevColor = g2.getColor();
        for (double len : segMm) {
            double startMm = cursorMm;
            double endMm = cursorMm + len;
            int px1 = x + (int) Math.round((startMm - leftOffsetMm) / widthMm * w);
            int px2 = x + (int) Math.round((endMm - leftOffsetMm) / widthMm * w);
            if (px2 > px1) {
                g2.setColor(TRUSS_FILL);
                g2.fillRect(px1, topY, px2 - px1, trussH);
                g2.setColor(Color.BLACK);
                g2.drawRect(px1, topY, px2 - px1, trussH);
            }
            cursorMm = endMm;
        }
        g2.setColor(prevColor);
    }

    /** Кабинет + экран, которому он принадлежит, + абсолютный центр в пикселях
     *  текущего обзора сцены — null, если кабинет не найден или его экран не
     *  отрисован детально (см. screenBoxes в paint()). */
    private record CabinetLoc(Screen screen, int cx, int cy) { }

    private CabinetLoc locateCabinet(Scene scene, java.util.Map<String, CabinetGrid> screenBoxes, String cabId) {
        for (Screen s : scene.getScreens()) {
            // звено моста между экранами — кабинет либо «место» карты/блока (трек D)
            CabinetInstance cab = com.vjstb.ledscheme.service.ChainLinks.place(s, cabId);
            if (cab == null) {
                continue;
            }
            CabinetGrid box = screenBoxes.get(s.getId());
            if (box == null) {
                return null;
            }
            CabinetType defaultType = model.typeOf(s);
            int x = cabX(cab, defaultType, box.cellW(), box.x());
            int y = cabY(cab, defaultType, box.cellH(), box.y());
            // Точка привязки моста между экранами — тот же принцип, что и внутри
            // одного экрана (см. SchemeRenderer.cabinetConnectionAnchor, Task #93/v1.5):
            // для непрямоугольного кабинета не геометрический центр ячейки, а центр
            // тяжести самой фигуры.
            CabinetType effective = cab.getCabinetTypeId() != null
                    ? model.getWorkspace().cabinetTypeById(cab.getCabinetTypeId()) : null;
            if (effective == null) {
                effective = defaultType;
            }
            com.vjstb.ledscheme.model.CabinetShape shape = cab.getShapeOverride() != null ? cab.getShapeOverride()
                    : (effective != null ? effective.getShape() : null);
            double rotationDeg = SchemeRenderer.effectiveRotationDeg(cab, effective);
            // box.cellW()/box.cellH() — НОМИНАЛЬНЫЙ размер ячейки экрана, тот же баг, что и в
            // cabinetAtPoint/drawCabinetOverrideMarks: для кабинета с переопределённым
            // типом другого физического размера точка моста между экранами должна
            // сходиться на ФАКТИЧЕСКОМ (уменьшенном) контуре, иначе после починки
            // визуального размера этот мост стал бы визуально утыкаться не в кабинет,
            // а в пустоту рядом с ним (баг-репорт: "привязки для уменьшенных
            // кабинетов сломались").
            int ew = effW(cab, defaultType, box.cellW());
            int eh = effH(cab, defaultType, box.cellH());
            java.awt.Point p = SchemeRenderer.cabinetConnectionAnchor(x, y, ew, eh, shape, rotationDeg);
            return new CabinetLoc(s, p.x, p.y);
        }
        return null;
    }

    /** Дорисовывает сам ПЕРЕХОД цепочки (питания или сигнала) через границу между
     *  двумя экранами сцены — единственный отрезок, который {@link SchemeRenderer#paintScheme}
     *  нарисовать не может (обе точки в разных локальных системах координат разных
     *  экранов). Внутренние отрезки цепочки внутри каждого отдельного экрана рисует
     *  сам paintScheme (ему передаётся полный список цепочек сцены — см. paint()). */
    private void drawCrossScreenBridges(Graphics2D g2, Scene scene,
                                         List<com.vjstb.ledscheme.model.PowerChain> powerChains,
                                         List<com.vjstb.ledscheme.model.SignalChain> signalChains,
                                         java.util.Map<String, CabinetGrid> screenBoxes) {
        for (com.vjstb.ledscheme.model.PowerChain chain : powerChains) {
            drawBridgeSegments(g2, scene, chain.getCabinetInstanceIds(),
                    Palette.phaseColor(chain.getPhase()), screenBoxes);
        }
        for (int i = 0; i < signalChains.size(); i++) {
            drawBridgeSegments(g2, scene, signalChains.get(i).getCabinetInstanceIds(),
                    SignalChainColors.color(signalChains.get(i), model.controllersInScene(scene)), screenBoxes);
        }
    }

    private void drawBridgeSegments(Graphics2D g2, Scene scene, List<String> ids, Color color,
                                     java.util.Map<String, CabinetGrid> screenBoxes) {
        for (int k = 0; k < ids.size() - 1; k++) {
            CabinetLoc a = locateCabinet(scene, screenBoxes, ids.get(k));
            CabinetLoc b = locateCabinet(scene, screenBoxes, ids.get(k + 1));
            if (a == null || b == null || a.screen() == b.screen()) {
                continue;
            }
            CabinetGrid boxA = screenBoxes.get(a.screen().getId());
            CabinetGrid boxB = screenBoxes.get(b.screen().getId());
            int minCell = (int) Math.round(Math.min(Math.min(boxA.cellW(), boxA.cellH()), Math.min(boxB.cellW(), boxB.cellH())));
            SchemeRenderer.drawCrossScreenSegment(g2, a.cx(), a.cy(), b.cx(), b.cy(), color, minCell);
        }
    }

    /** Экраны, чьи прямоугольники (мм) пересекаются хотя бы с одним другим экраном
     *  сцены — чисто физическое наложение кабинетов (без учёта полосы подвеса, см.
     *  {@link #hasRoomAboveForRigBand} — та коллизия обрабатывается отдельно, белой
     *  полосой-заглушкой, не этим красным/пунктирным выделением). */
    private Set<Screen> overlappingScreens(Scene scene) {
        Set<Screen> result = new HashSet<>();
        List<Screen> screens = scene.getScreens();
        for (int i = 0; i < screens.size(); i++) {
            Screen a = screens.get(i);
            CabinetType ta = model.typeOf(a);
            if (ta == null) {
                continue;
            }
            double[] ra = visibleRectMm(a, ta);
            for (int j = i + 1; j < screens.size(); j++) {
                Screen b = screens.get(j);
                CabinetType tb = model.typeOf(b);
                if (tb == null) {
                    continue;
                }
                double[] rb = visibleRectMm(b, tb);
                boolean disjoint = ra[2] <= rb[0] || rb[2] <= ra[0] || ra[3] <= rb[1] || rb[3] <= ra[1];
                if (!disjoint) {
                    result.add(a);
                    result.add(b);
                }
            }
        }
        return result;
    }

    /** Габарит ВИДИМЫХ кабинетов экрана на сцене, мм {@code {x0, y0, x1, y1}} — по нему считается наложение экранов:
     *  удалённые (скрытые) ячейки остаются в сетке, но физически экран не занимают. Без видимых кабинетов — вся сетка. */
    private static double[] visibleRectMm(Screen s, CabinetType t) {
        double x0 = Double.MAX_VALUE, y0 = Double.MAX_VALUE, x1 = -Double.MAX_VALUE, y1 = -Double.MAX_VALUE;
        for (CabinetInstance c : s.getCabinets()) {
            if (c.isHidden()) {
                continue;
            }
            double cx = s.getPosXMm() + c.getColIndex() * t.getWidthMm() + c.getOffsetXMm();
            double cy = s.getPosYMm() + c.getRowIndex() * t.getHeightMm() + c.getOffsetYMm();
            x0 = Math.min(x0, cx);
            y0 = Math.min(y0, cy);
            x1 = Math.max(x1, cx + t.getWidthMm());
            y1 = Math.max(y1, cy + t.getHeightMm());
        }
        if (x0 == Double.MAX_VALUE) {
            return new double[]{s.getPosXMm(), s.getPosYMm(), s.getPosXMm() + s.getCols() * t.getWidthMm(),
                    s.getPosYMm() + s.getRows() * t.getHeightMm()};
        }
        return new double[]{x0, y0, x1, y1};
    }

    private static Color blendRed(Color base) {
        return new Color(
                Math.round(base.getRed() * 0.6f + 255 * 0.4f),
                Math.round(base.getGreen() * 0.6f),
                Math.round(base.getBlue() * 0.6f));
    }

    private static Color blendGreen(Color base, double t) {
        float f = (float) Math.max(0, Math.min(1, t));
        return new Color(
                Math.round(base.getRed() * (1 - f)),
                Math.round(base.getGreen() * (1 - f) + 0xa0 * f),
                Math.round(base.getBlue() * (1 - f) + 0x40 * f));
    }

    /** Цветная метка зоны/площадки (v3.0) — тонирует базовую заливку в сторону цвета
     *  метки, не заменяет её целиком (иначе на тёмном фоне холста тусклые метки типа
     *  {@link com.vjstb.ledscheme.model.ScreenTagColor#YELLOW} выглядели бы грязно,
     *  а различить current/не-current экран по заливке стало бы нельзя). */
    private static Color blendTag(Color base, Color tag) {
        float f = 0.45f;
        return new Color(
                Math.round(base.getRed() * (1 - f) + tag.getRed() * f),
                Math.round(base.getGreen() * (1 - f) + tag.getGreen() * f),
                Math.round(base.getBlue() * (1 - f) + tag.getBlue() * f));
    }

    /** Доля НЕ скрытых кабинетов экрана, уже занятых какой-либо цепочкой (питания
     *  или сигнала, включая цепочку, физически продолжающуюся сюда с ДРУГОГО экрана
     *  сцены) — используется, чтобы в компактном обзоре (мини-превью прерига) экран
     *  визуально показывал текущее состояние расключения, а не выглядел пустым
     *  независимо от факта. Цепочки хранятся на уровне сцены (Task #78), поэтому
     *  здесь достаточно одного прохода по общему списку сцены — без перебора
     *  "чужих" экранов, как раньше. */
    private double wiredFraction(Screen s) {
        int total = 0;
        for (CabinetInstance c : s.getCabinets()) {
            if (!c.isHidden()) {
                total++;
            }
        }
        if (total == 0) {
            return 0;
        }
        Scene scene = model.getCurrentScene();
        java.util.Set<String> wired = new HashSet<>();
        if (scene != null) {
            for (com.vjstb.ledscheme.model.PowerChain pc : scene.getPowerChains()) {
                wired.addAll(pc.getCabinetInstanceIds());
            }
            for (com.vjstb.ledscheme.model.SignalChain sc : scene.getSignalChains()) {
                wired.addAll(sc.getCabinetInstanceIds());
            }
        }
        // модульный экран (трек D): модуль расключён, если в цепочке его карта или его блок питания
        for (var card : s.getReceiverCards()) {
            if (wired.contains(card.getId())) {
                wired.addAll(card.getModuleIds());
            }
        }
        for (var supply : s.getPowerSupplies()) {
            if (wired.contains(supply.getId())) {
                wired.addAll(supply.getModuleIds());
            }
        }
        int wiredCount = 0;
        for (CabinetInstance c : s.getCabinets()) {
            if (!c.isHidden() && wired.contains(c.getId())) {
                wiredCount++;
            }
        }
        return (double) wiredCount / total;
    }

    /** Привязка кандидата свободного мм-смещения кабинета к соседям по СЕТКЕ (те же
     *  4 непосредственных соседа, что даёт rowIndex±1/colIndex±1 — Task #7/v1.6):
     *  сравнивает абсолютную (относительно левого верхнего угла экрана, в мм) позицию
     *  кандидата с гранями каждого соседа (его собственная позиция ± ширина/высота
     *  типа) и с «родной» позицией сетки самого кабинета (без смещения — чтобы легко
     *  вернуть кабинет на штатное место), примерно как CanvasEditorPanel.snap() для
     *  размещений канваса, только здесь сравнение сразу в мм (без промежуточного
     *  перевода в px — то, что двигаем, само по себе мм-величина). Кросс-экранные
     *  соседи сознательно не учитываются (эта же ячейка может быть физически рядом
     *  с кабинетом другого экрана только по счастливой координате — надёжно определить
     *  такое соседство без дополнительной геометрии нельзя, разумный первый шаг —
     *  сетка одного экрана). */
    private double[] snapCabinetOffset(Screen s, CabinetInstance cab, double candidateOffX, double candidateOffY,
                                        double sc) {
        snapGuideAbsMmX = null;
        snapGuideAbsMmY = null;
        CabinetType t = model.typeOf(s);
        if (t == null || t.getWidthMm() <= 0 || t.getHeightMm() <= 0) {
            return new double[]{candidateOffX, candidateOffY};
        }
        // Порог задан в ЭКРАННЫХ пикселях (не в мм!), переводится в мм через текущий
        // масштаб здесь же — фиксированный порог в мм на практике оказывался то
        // слишком тугим, то почти неощутимым в зависимости от масштаба прериг-
        // превью: при сильном уменьшении (много экранов сразу) пара мм — это доля
        // экранного пикселя, курсором столько не поймать.
        double thresholdMm = settings.activeProfile().getSnapThresholdPx() / Math.max(0.0001, sc);
        int strength = settings.activeProfile().getSnapStrengthPercent();
        // ФАКТИЧЕСКИЕ габариты (тип ячейки может быть переопределён на другой физический
        // размер, см. ScreenLogic.cabinetRectMm) — раньше здесь везде стоял номинальный
        // размер типа экрана, и для кабинетов нестандартных габаритов грани соседей
        // считались от чужой ширины/высоты (баг-репорт: «привязки друг к другу снова
        // сломались для кабинетов нестандартной формы и габаритов»). Форма (треугольник
        // и т.п.) занимает тот же габаритный прямоугольник, поэтому отдельного учёта не
        // требует.
        double cellW = t.getWidthMm();
        double cellH = t.getHeightMm();
        double[] mine = ScreenLogic.cabinetRectMm(cab, t, model.getWorkspace());
        double myW = mine[2];
        double myH = mine[3];
        double baseX = cab.getColIndex() * cellW;
        double baseY = cab.getRowIndex() * cellH;
        double candAbsX = baseX + candidateOffX;
        double candAbsY = baseY + candidateOffY;
        // Цель — {положение ЛЕВОГО/ВЕРХНЕГО края кабинета, координата направляющей}: свой
        // левый край можно совместить с левым или правым краем соседа, а свой правый — с
        // его левым (встык) или правым краем; то же по вертикали. Плюс «родная» позиция
        // сетки (вернуть на штатное место) — по левому/верхнему краю ячейки и по
        // правому/нижнему (для кабинетов уже ячейки).
        List<double[]> xTargets = new java.util.ArrayList<>();
        List<double[]> yTargets = new java.util.ArrayList<>();
        xTargets.add(new double[]{baseX, baseX});
        xTargets.add(new double[]{baseX + cellW - myW, baseX + cellW});
        yTargets.add(new double[]{baseY, baseY});
        yTargets.add(new double[]{baseY + cellH - myH, baseY + cellH});
        for (CabinetInstance n : s.getCabinets()) {
            if (n == cab || n.isHidden()) {
                continue;
            }
            double[] nr = ScreenLogic.cabinetRectMm(n, t, model.getWorkspace());
            // Только ближние: в пределах одной ячейки вокруг кабинета (иначе привязка
            // хваталась бы за случайную грань на другом конце экрана).
            if (nr[0] > candAbsX + myW + cellW || nr[0] + nr[2] < candAbsX - cellW
                    || nr[1] > candAbsY + myH + cellH || nr[1] + nr[3] < candAbsY - cellH) {
                continue;
            }
            xTargets.add(new double[]{nr[0], nr[0]});
            xTargets.add(new double[]{nr[0] + nr[2], nr[0] + nr[2]});
            xTargets.add(new double[]{nr[0] - myW, nr[0]});
            xTargets.add(new double[]{nr[0] + nr[2] - myW, nr[0] + nr[2]});
            yTargets.add(new double[]{nr[1], nr[1]});
            yTargets.add(new double[]{nr[1] + nr[3], nr[1] + nr[3]});
            yTargets.add(new double[]{nr[1] - myH, nr[1]});
            yTargets.add(new double[]{nr[1] + nr[3] - myH, nr[1] + nr[3]});
        }
        double snappedAbsX = closestMm(candAbsX, xTargets, thresholdMm, strength, true);
        double snappedAbsY = closestMm(candAbsY, yTargets, thresholdMm, strength, false);
        return new double[]{snappedAbsX - baseX, snappedAbsY - baseY};
    }

    /** {@code targets} — пары {положение края кабинета, координата направляющей}. */
    private double closestMm(double value, List<double[]> targets, double threshold, int strengthPercent,
                              boolean isXAxis) {
        double best = value;
        double bestDist = threshold;
        double[] bestTarget = null;
        for (double[] target : targets) {
            double d = Math.abs(target[0] - value);
            if (d < bestDist) {
                bestDist = d;
                bestTarget = target;
            }
        }
        if (bestTarget != null) {
            best = SnapMath.blend(value, bestTarget[0], strengthPercent);
            if (isXAxis) {
                snapGuideAbsMmX = bestTarget[1];
            } else {
                snapGuideAbsMmY = bestTarget[1];
            }
        }
        return best;
    }

    /** Технологический зазор между экранами (кабель-каналы/обслуживание) — вторая
     *  "встык"-цель у {@link #snapScreenPosition}, рядом с полностью вплотную
     *  (0 мм): пользователь двигает экран — сначала ловит примыкание ВПЛОТНУЮ к
     *  соседу, чуть дальше (тот же порог, просто другая абсолютная позиция) —
     *  примыкание ЧЕРЕЗ этот зазор, а дальше отпускает и ищет следующего соседа.
     *  Фиксированное значение первой версии — не читается из профиля настроек
     *  (в отличие от {@code getSnapThresholdPx}/{@code getSnapStrengthPercent}). */
    private static final double SCREEN_GAP_MM = 20;

    /** v3.0: привязка кандидата позиции ЦЕЛОГО экрана (posXMm/posYMm, не свободного
     *  смещения кабинета внутри сетки — см. {@link #snapCabinetOffset} для того
     *  случая) к краям ДРУГИХ экранов сцены — тот же принцип (порог в px текущего
     *  масштаба, сила прилипания из профиля), но 6 целей на каждого соседа по
     *  каждой оси (экраны, в отличие от однотипных кабинетов, могут быть разной
     *  ширины/высоты, поэтому "выравнять по левому краю" и "выравнять по правому
     *  краю" — не взаимозаменяемые цели, как у кабинетов одного типа): левый край к
     *  левому краю соседа, левый край к правому краю соседа (встык вплотную справа
     *  от соседа), левый край к правому краю соседа + {@link #SCREEN_GAP_MM}
     *  (встык через зазор справа), правый край к правому краю соседа, правый край
     *  к левому краю соседа (встык вплотную слева), правый край к левому краю
     *  соседа − {@link #SCREEN_GAP_MM} (встык через зазор слева). {@link
     *  #closestScreenMm} сам находит ближайшую из ВСЕХ целей на каждый вызов (не
     *  запоминает "уже прилипло") — поэтому при продолжении перетаскивания мимо
     *  одной цели пользователь естественно попадает на следующую подходящую, без
     *  специальной логики "отпустить и искать дальше". Цели считаются сразу в
     *  терминах posXMm/posYMm (не "левый/верхний край"), поэтому результат можно
     *  писать в Screen#setPosXMm/setPosYMm без обратного пересчёта. */
    private double[] snapScreenPosition(Screen dragging, double candidateX, double candidateY, double sc) {
        screenSnapGuideAbsMmX = null;
        screenSnapGuideAbsMmY = null;
        Scene scene = model.getCurrentScene();
        CabinetType myType = model.typeOf(dragging);
        if (scene == null || myType == null) {
            return new double[]{candidateX, candidateY};
        }
        double[] myExt = screenExtentMm(dragging, myType);
        double thresholdMm = settings.activeProfile().getSnapThresholdPx() / Math.max(0.0001, sc);
        int strength = settings.activeProfile().getSnapStrengthPercent();
        List<Double> xTargets = new java.util.ArrayList<>();
        List<Double> yTargets = new java.util.ArrayList<>();
        for (Screen other : scene.getScreens()) {
            if (other == dragging) {
                continue;
            }
            CabinetType ot = model.typeOf(other);
            if (ot == null) {
                continue;
            }
            double[] oExt = screenExtentMm(other, ot);
            double oLeft = other.getPosXMm() + oExt[0];
            double oRight = other.getPosXMm() + oExt[2];
            double oTop = other.getPosYMm() + oExt[1];
            double oBottom = other.getPosYMm() + oExt[3];
            xTargets.add(oLeft - myExt[0]);
            xTargets.add(oRight - myExt[0]);
            xTargets.add(oRight + SCREEN_GAP_MM - myExt[0]);
            xTargets.add(oRight - myExt[2]);
            xTargets.add(oLeft - myExt[2]);
            xTargets.add(oLeft - SCREEN_GAP_MM - myExt[2]);
            yTargets.add(oTop - myExt[1]);
            yTargets.add(oBottom - myExt[1]);
            yTargets.add(oBottom + SCREEN_GAP_MM - myExt[1]);
            yTargets.add(oBottom - myExt[3]);
            yTargets.add(oTop - myExt[3]);
            yTargets.add(oTop - SCREEN_GAP_MM - myExt[3]);
        }
        double snappedX = closestScreenMm(candidateX, xTargets, thresholdMm, strength, true);
        double snappedY = closestScreenMm(candidateY, yTargets, thresholdMm, strength, false);
        return new double[]{snappedX, snappedY};
    }

    private double closestScreenMm(double value, List<Double> targets, double threshold, int strengthPercent,
                                    boolean isXAxis) {
        double best = value;
        double bestDist = threshold;
        Double bestTarget = null;
        for (double target : targets) {
            double d = Math.abs(target - value);
            if (d < bestDist) {
                bestDist = d;
                bestTarget = target;
            }
        }
        if (bestTarget != null) {
            best = SnapMath.blend(value, bestTarget, strengthPercent);
            if (isXAxis) {
                screenSnapGuideAbsMmX = bestTarget;
            } else {
                screenSnapGuideAbsMmY = bestTarget;
            }
        }
        return best;
    }

    /** Экранная позиция ячейки — сеточная позиция плюс свободное мм-смещение (см.
     *  CabinetInstance.getOffsetXMm/getOffsetYMm, Task #7/v1.6), переведённое в
     *  пиксели ТЕКУЩЕГО масштаба через {@link ScreenLogic#offsetPx} — тот же приём,
     *  что и в SchemeRenderer.cabX/cabY (независимая копия: этот класс сам не
     *  использует SchemeRenderer для отрисовки сетки в detailMode, паддинг/сетку
     *  считает сам). type может быть null — тогда смещение не применяется. */
    private static int cabX(CabinetInstance cab, CabinetType type, double cellW, int offX) {
        double dx = type != null ? ScreenLogic.offsetPx(cab.getOffsetXMm(), cellW, type.getWidthMm()) : 0;
        return offX + (int) Math.round(cab.getColIndex() * cellW + dx);
    }

    private static int cabY(CabinetInstance cab, CabinetType type, double cellH, int offY) {
        double dy = type != null ? ScreenLogic.offsetPx(cab.getOffsetYMm(), cellH, type.getHeightMm()) : 0;
        return offY + (int) Math.round(cab.getRowIndex() * cellH + dy);
    }

    /** Размер overlay-прямоугольника (подсветка строящейся цепочки) для ячейки с
     *  переопределённым типом другого физического размера — см. CanvasPanel.effW/
     *  effH и SchemeRenderer.paintScheme (ScreenLogic.effectiveCellW/H). */
    private int effW(CabinetInstance cab, CabinetType defaultType, double cellW) {
        return SchemeRenderer.cabinetWidth(cab, defaultType, cellW, model.getWorkspace());
    }

    private int effH(CabinetInstance cab, CabinetType defaultType, double cellH) {
        return SchemeRenderer.cabinetHeight(cab, defaultType, cellH, model.getWorkspace());
    }

    private double boundsToScale(double[] b, int width, int height) {
        double boundW = Math.max(1, b[2] - b[0]);
        double boundH = Math.max(1, b[3] - b[1]);
        int padding = padding();
        double availW = Math.max(50, width - padding * 2);
        double availH = Math.max(50, height - padding * 2);
        return Math.max(0.0005, Math.min(availW / boundW, availH / boundH));
    }
}
