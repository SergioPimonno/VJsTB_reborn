package com.vjstb.ledscheme.ui;

import com.vjstb.ledscheme.i18n.UiText;
import com.jogamp.opengl.GL;
import com.jogamp.opengl.GL2;
import com.jogamp.opengl.GLAutoDrawable;
import com.jogamp.opengl.GLCapabilities;
import com.jogamp.opengl.GLDrawableFactory;
import com.jogamp.opengl.GLEventListener;
import com.jogamp.opengl.GLOffscreenAutoDrawable;
import com.jogamp.opengl.GLProfile;
import com.jogamp.opengl.awt.GLJPanel;
import com.jogamp.opengl.glu.GLU;
import com.jogamp.opengl.util.awt.AWTGLReadBufferUtil;
import com.jogamp.opengl.util.awt.TextRenderer;
import com.jogamp.opengl.util.texture.Texture;
import com.jogamp.opengl.util.texture.TextureCoords;
import com.jogamp.opengl.util.texture.awt.AWTTextureIO;
import com.vjstb.ledscheme.model.StageVizCamera;
import com.vjstb.ledscheme.model.StageVizLayout;
import com.vjstb.ledscheme.model.StageVizPlacement;
import com.vjstb.ledscheme.service.stageviz.StageVizMath;
import com.vjstb.ledscheme.service.stageviz.CabinetMesh;
import com.vjstb.ledscheme.service.stageviz.WorldMesh;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Component;
import java.awt.Dimension;
import java.awt.Font;
import java.awt.Graphics2D;
import java.awt.GraphicsEnvironment;
import java.awt.KeyboardFocusManager;
import java.awt.RenderingHints;
import java.awt.event.FocusAdapter;
import java.awt.event.FocusEvent;
import java.awt.event.KeyAdapter;
import java.awt.event.KeyEvent;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.awt.event.MouseWheelEvent;
import java.awt.geom.Rectangle2D;
import java.awt.image.BufferedImage;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Supplier;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.SwingConstants;
import javax.swing.SwingUtilities;
import javax.swing.Timer;
import javax.swing.text.JTextComponent;

/**
 * 3D-вид раскладки экранов этапа «3D-сцена» ({@code docs/next-version/3D_VISUALIZER.md}): пол-сетка и плоские
 * текстурированные экраны проекта в свободно управляемой камере. Вся математика (камера, лучи, плоскости, шаги) —
 * в {@link StageVizMath} и покрыта тестами; здесь только GL-обвязка и обработка ввода.
 *
 * <p><b>Управление</b> (запрос пользователя: полноценная свободная камера, как в игровом редакторе):
 * <ul>
 *   <li>ПКМ зажата + движение мыши — поворот взгляда; при этом (и без ПКМ, если панель в фокусе) W/A/S/D —
 *       вперёд/влево/назад/вправо по горизонтали, Q/E — вниз/вверх, Shift — в 4 раза быстрее, Ctrl — в 4 раза
 *       медленнее; базовая скорость {@value #BASE_SPEED_MM_S} мм/с. Раскладка клавиш распознаётся и в русской
 *       раскладке (ц/ф/ы/в/й/у/а), иначе пользователь с включённым русским «не летает».</li>
 *   <li>Колесо — движение вдоль взгляда, шаг зависит от расстояния до ближайшего экрана
 *       ({@link StageVizMath#dollyStepMm}), поэтому вплотную подъезжать так же удобно, как отлетать.</li>
 *   <li>Средняя кнопка — панорамирование; Alt + ЛКМ — орбита вокруг центра выбранного экрана (или сцены).</li>
 *   <li>Двойной клик по экрану — плавный (~{@value #FLY_MS} мс) перелёт к экрану спереди. F и Home — «показать
 *       всё».</li>
 *   <li>ЛКМ по экрану — выбор. ЛКМ-перетаскивание: по горизонтальной плоскости на высоте нижнего края экрана
 *       (X/Z); с Shift — по вертикали (Y, плоскость повёрнута к камере). Привязка к сетке
 *       {@value StageVizMath#SNAP_MM} мм, Ctrl — без привязки (тонкая подгонка). Колесо с Ctrl над выбранным
 *       экраном — поворот на 5° вокруг его опорной точки (Shift — на 1°). Клик без сдвига ничего не пишет в
 *       раскладку.</li>
 * </ul>
 *
 * <p><b>Ввод и глобальные горячие клавиши</b>: клавиши полёта читает {@link KeyAdapter} панели с таймером ~16 мс
 * и реальным временем кадра (а не автоповтором ОС — он даёт рывки и паузу после первого нажатия). Панель берёт
 * фокус кликом и при наведении мыши (кроме случая, когда фокус в текстовом поле — чтобы не отнимать ввод).
 * События не поглощаются: если у приложения есть глобальный аксельратор на ту же клавишу с Ctrl, сработают оба —
 * поэтому Ctrl здесь только меняет скорость, а не заводит свои сочетания.
 *
 * <p><b>Перерисовка</b> только по необходимости: GLJPanel без постоянной анимации, кадр запрашивается событиями
 * мыши/клавиш и {@link #reload()}; таймер работает лишь пока зажаты клавиши полёта или идёт перелёт.
 *
 * <p><b>Текстуры</b> берутся из {@link Item#cabinetsTexture}/{@link Item#maskTexture} лениво, в {@code display()}
 * (нужен текущий GL-контекст), кешируются по (экран, режим) и пересоздаются через {@link #invalidateTextures()}
 * или при смене габаритов экрана в {@link #reload()}; слишком большие картинки уменьшаются до
 * {@code GL_MAX_TEXTURE_SIZE}. Тяжёлый Supplier поэтому вызывается один раз, а не каждый кадр.
 *
 * <p><b>Без GL</b> (headless или нет нативов JOGL — только windows-amd64 в pom.xml) конструктор ловит
 * {@code Throwable} и показывает заглушку «3D недоступно на этой системе»; весь API при этом безопасен
 * (пустые операции), кроме {@link #renderImage}, который бросает {@link IllegalStateException}.
 */
public class StageViz3DPanel extends JPanel {

    /** Источник данных этапа: панель только отображает и двигает размещения, ничего не хранит сама. */
    public interface Host {
        /** Экраны для отрисовки (порядок любой). */
        List<Item> items();

        default List<WorldMesh> worldMeshes() { return List.of(); }
        default List<WorldLine> worldLines(StageVizCamera camera) { return List.of(); }
        default List<WorldMarker> worldMarkers() { return List.of(); }
        default WorldInput worldInput() { return null; }
        default String inputHint() { return HINT; }

        /** Раскладка (флаги maskOverlay/showLabels, размер пола floorWidthMm/floorDepthMm). */
        StageVizLayout layout();

        /** Выбор экрана мышью; {@code null} — выбор снят. */
        void onSelected(String screenId);

        /**
         * Размещение экрана изменено перетаскиванием/поворотом. {@code finished = true} — жест закончен (отпускание
         * кнопки или пауза после поворота колесом): тут пишут в undo/сохранение.
         */
        void onPlacementChanged(String screenId, boolean finished);

        /** Перед первой правкой расстановки в жесте (перетаскивание, гизмо, поворот): точка отмены. */
        default void beforePlacementEdit(String label) {
        }

        /** Рисовать гизмо (стрелки осей и кольцо поворота) у выбранных экранов; настройка профиля. */
        default boolean showGizmo() {
            return false;
        }
    }

    /**
     * Один кабинет экрана: прямоугольник в плоскости экрана (мм, относительно ЛЕВОГО ВЕРХНЕГО угла описанного
     * прямоугольника видимых кабинетов, y вниз — как в проекте), глубина назад от лицевой плоскости и UV его
     * лицевой грани в обеих текстурах экрана ({@code v = 0} — верх картинки).
     */
    public static final class CabinetBox {
        public final double xMm;
        public final double yMm;
        public final double wMm;
        public final double hMm;
        public final double depthMm;
        public final double cabU0;
        public final double cabV0;
        public final double cabU1;
        public final double cabV1;
        public final double maskU0;
        public final double maskV0;
        public final double maskU1;
        public final double maskV1;

        public CabinetBox(double xMm, double yMm, double wMm, double hMm, double depthMm, double cabU0, double cabV0,
                double cabU1, double cabV1, double maskU0, double maskV0, double maskU1, double maskV1) {
            this(xMm, yMm, wMm, hMm, depthMm, cabU0, cabV0, cabU1, cabV1, maskU0, maskV0, maskU1, maskV1,
                    CabinetMesh.of(null, 0, xMm, yMm, wMm, hMm, depthMm, xMm + wMm / 2, 0, 0));
        }

        public final CabinetMesh mesh;

        public CabinetBox(double xMm, double yMm, double wMm, double hMm, double depthMm, double cabU0, double cabV0,
                double cabU1, double cabV1, double maskU0, double maskV0, double maskU1, double maskV1, CabinetMesh mesh) {
            this.mesh = mesh;
            this.xMm = xMm;
            this.yMm = yMm;
            this.wMm = wMm;
            this.hMm = hMm;
            this.depthMm = depthMm;
            this.cabU0 = cabU0;
            this.cabV0 = cabV0;
            this.cabU1 = cabU1;
            this.cabV1 = cabV1;
            this.maskU0 = maskU0;
            this.maskV0 = maskV0;
            this.maskU1 = maskU1;
            this.maskV1 = maskV1;
        }
    }

    /**
     * Экран для отрисовки как набор кабинетов-коробок. {@link #placement} — ЖИВОЙ объект раскладки: панель правит
     * его при перетаскивании; он задаёт середину НИЖНЕГО края описанного прямоугольника видимых кабинетов
     * ({@link #widthMm} × {@link #heightMm}). Экран без кабинетов не рисуется, не выбирается лучом и без подписи
     * (в списке этапа он при этом остаётся).
     */
    public static final class Item {
        public final String screenId;
        public final boolean ghost;
        public final String name;
        /** Мелкая подпись под именем, например «8064×2496 px». */
        public final String subtitle;
        public final double widthMm;
        public final double heightMm;
        public final StageVizPlacement placement;
        public final List<CabinetBox> cabinets;
        public final List<com.vjstb.ledscheme.service.stageviz.StageVizCabinetLayout.Solid> solids;
        public final List<com.vjstb.ledscheme.service.stageviz.StageVizJointAngles.Joint> jointAngles;
        /** Прямоугольник номинальной сетки маски {@code {x, y, w, h}} в координатах {@link CabinetBox}; может
         *  выходить за описанный прямоугольник (часть ячеек вырезана). {@code null} — призрака нет. */
        public final double[] maskRectMm;
        /** Участки {@code {x, y, w, h}} (те же координаты), где контент маски лежит на ОТСУТСТВУЮЩИХ кабинетах:
         *  только они рисуются призраком с красной рамкой. Пусто — призрака нет. */
        public final List<double[]> maskOnMissingRectsMm;
        /** Наибольшая глубина кабинетов — для габаритов с учётом глубины. */
        public final double maxDepthMm;
        /** Вид «кабинеты»; вызывается лениво в GL-потоке, результат кешируется панелью. */
        public final Supplier<BufferedImage> cabinetsTexture;
        /** Вид «маска сверху»; вызывается лениво в GL-потоке, результат кешируется панелью. */
        public final Supplier<BufferedImage> maskTexture;

        public Item(String screenId, String name, String subtitle, double widthMm, double heightMm,
                StageVizPlacement placement, List<CabinetBox> cabinets, double[] maskRectMm,
                List<double[]> maskOnMissingRectsMm, Supplier<BufferedImage> cabinetsTexture,
                Supplier<BufferedImage> maskTexture) {
            this(screenId,name,subtitle,widthMm,heightMm,placement,cabinets,maskRectMm,maskOnMissingRectsMm,cabinetsTexture,maskTexture,false);
        }

        public Item(String screenId, String name, String subtitle, double widthMm, double heightMm,
                StageVizPlacement placement, List<CabinetBox> cabinets, double[] maskRectMm,
                List<double[]> maskOnMissingRectsMm, Supplier<BufferedImage> cabinetsTexture,
                Supplier<BufferedImage> maskTexture, boolean ghost) {
            this(screenId,name,subtitle,widthMm,heightMm,placement,cabinets,maskRectMm,maskOnMissingRectsMm,
                    cabinetsTexture,maskTexture,ghost,List.of());
        }
        public Item(String screenId,String name,String subtitle,double widthMm,double heightMm,
                StageVizPlacement placement,List<CabinetBox> cabinets,double[] maskRectMm,
                List<double[]> maskOnMissingRectsMm,Supplier<BufferedImage> cabinetsTexture,
                Supplier<BufferedImage> maskTexture,boolean ghost,
                List<com.vjstb.ledscheme.service.stageviz.StageVizCabinetLayout.Solid> solids) {
            this(screenId,name,subtitle,widthMm,heightMm,placement,cabinets,maskRectMm,maskOnMissingRectsMm,
                    cabinetsTexture,maskTexture,ghost,solids,List.of());
        }
        public Item(String screenId,String name,String subtitle,double widthMm,double heightMm,
                StageVizPlacement placement,List<CabinetBox> cabinets,double[] maskRectMm,
                List<double[]> maskOnMissingRectsMm,Supplier<BufferedImage> cabinetsTexture,
                Supplier<BufferedImage> maskTexture,boolean ghost,
                List<com.vjstb.ledscheme.service.stageviz.StageVizCabinetLayout.Solid> solids,
                List<com.vjstb.ledscheme.service.stageviz.StageVizJointAngles.Joint> jointAngles) {
            this.jointAngles=List.copyOf(jointAngles);
            this.solids=List.copyOf(solids);
            this.ghost = ghost;
            this.screenId = screenId;
            this.name = name;
            this.subtitle = subtitle;
            this.widthMm = widthMm;
            this.heightMm = heightMm;
            this.placement = placement;
            this.cabinets = cabinets != null ? List.copyOf(cabinets) : List.of();
            this.maskRectMm = maskRectMm;
            this.maskOnMissingRectsMm = maskOnMissingRectsMm != null ? List.copyOf(maskOnMissingRectsMm) : List.of();
            double d = 0;
            for (CabinetBox c : this.cabinets) {
                d = Math.max(d, c.depthMm);
            }
            this.maxDepthMm = d;
            this.cabinetsTexture = cabinetsTexture;
            this.maskTexture = maskTexture;
        }
    }

    static final double BASE_SPEED_MM_S = 3000;
    static final int FLY_MS = 300;
    private static final double LOOK_DEG_PER_PX = 0.18;
    private static final double ORBIT_DEG_PER_PX = 0.3;
    private static final int DRAG_THRESHOLD_PX = 3;
    private static final int TICK_MS = 16;
    private static final int ROTATE_COMMIT_MS = 400;
    private static final double NEAR_MM = 50;
    private static final double FAR_MM = 500_000;
    private static final String HINT = UiText.get("sceneMediaUi", "viewer.navigation");
    private static final int H_NONE = -1;
    private static final int H_X = 0;
    private static final int H_Y = 1;
    private static final int H_Z = 2;
    private static final int H_RING = 3;
    /** Дальше скольких пикселей от линии гизмо курсор уже не «держит» его. */
    private static final double GIZMO_PICK_PX = 10;
    private static final double[][] AXES = {{1, 0, 0}, {0, 1, 0}, {0, 0, 1}};

    private enum Mode { NONE, LOOK, PAN, ORBIT, DRAG }

    private final Host host;
    private GLJPanel gl;

    private volatile List<Item> items = new ArrayList<>();
    private volatile StageVizLayout layout = new StageVizLayout();
    private final StageVizCamera camera = new StageVizCamera(UiText.get("sceneMediaUi", "viewer.view"), 0, 1700, 15000, 0, 0);
    private boolean cameraInitialized;
    /** Главный выбранный экран (его читает боковая панель этапа); всегда входит в {@link #selectedIds}. */
    private String selectedId;
    /** Все выбранные экраны (Shift+клик добавляет/снимает); читается и потоком GL, поэтому потокобезопасный набор. */
    private final Set<String> selectedIds = new java.util.concurrent.CopyOnWriteArraySet<>();
    private final Map<String, double[]> knownSizes = new HashMap<>();

    // Инвалидация текстур: помечается из EDT, исполняется в display() (там есть GL-контекст).
    private volatile boolean invalidateAll;
    private final Set<String> staleScreens = ConcurrentHashMap.newKeySet();

    // Ввод
    private Mode mode = Mode.NONE;
    private int lastX;
    private int lastY;
    private int pressX;
    private int pressY;
    private boolean moved;
    private boolean clearOnRelease;
    private boolean rmbDown;
    private String dragId;
    private boolean dragVertical;
    private double[] grab;
    /** В текущем жесте расстановка уже менялась (точка отмены записана, на отпускании — «готово»). */
    private boolean editOpen;
    /** Клик по уже выбранному экрану среди нескольких без перетаскивания сужает выбор до него. */
    private String collapseTo;
    private boolean zDown;
    private int gizmoHot = H_NONE;
    private int gizmoActive = H_NONE;
    private double gizmoStartParam;
    private double gizmoApplied;
    private double gizmoStartAngle;
    private double gizmoLastAngle;
    private double gizmoAccumAngle;
    private double gizmoMinY;
    private double[] gizmoOrigin0;
    private boolean wheelEditOpen;
    private final Set<Character> keys = new HashSet<>();
    private boolean shiftDown;
    private boolean ctrlDown;
    private final Timer ticker;
    private long lastTickNanos;
    private StageVizCamera flyFrom;
    private StageVizCamera flyTo;
    private long flyStartNanos;
    private final Timer rotateCommit;
    private String rotateId;

    private volatile boolean showJointAngles;
    public void setShowJointAngles(boolean value){showJointAngles=value;if(gl!=null)gl.repaint();}
    public boolean isShowJointAngles(){return showJointAngles;}

    /** Optional editor interaction; camera navigation stays owned by the shared view. */
    public interface WorldInput {
        default void moved(MouseEvent event) { }
        void pressed(MouseEvent event);
        void dragged(MouseEvent event);
        void released(MouseEvent event);
        void cancel();
    }
    public record WorldLine(double[] from, double[] to, Color color, String label) { }
    public record WorldMarker(double[] point, Color color, String label, boolean selected) { }
    private List<WorldMesh> worldMeshes = List.of();
    private boolean worldGesture;

    /** Logical pixel viewport for picking, distinct from HiDPI framebuffer pixels. */
    public Component viewport() { return gl != null ? gl : this; }

    public StageViz3DPanel(Host host) {
        this(host, false);
    }

    private StageViz3DPanel(Host host, boolean detached) {
        super(new BorderLayout());
        this.host = host;
        setPreferredSize(new Dimension(900, 560));
        ticker = new Timer(TICK_MS, e -> tick());
        ticker.setCoalesce(true);
        rotateCommit = new Timer(ROTATE_COMMIT_MS, e -> {
            wheelEditOpen = false;
            if (rotateId != null) {
                host.onPlacementChanged(rotateId, true);
                rotateId = null;
            }
        });
        rotateCommit.setRepeats(false);
        if (detached) return; // No GLJPanel, input listeners, timer starts or native window for API export.
        addHierarchyListener(e -> {
            if ((e.getChangeFlags() & java.awt.event.HierarchyEvent.SHOWING_CHANGED) != 0 && !isShowing()) {
                ticker.stop(); keys.clear(); flyTo = null;
            }
        });
        if (GraphicsEnvironment.isHeadless()) {
            add(unavailableLabel(null), BorderLayout.CENTER);
            return;
        }
        try {
            GLProfile profile = GLProfile.get(GLProfile.GL2);
            GLCapabilities caps = new GLCapabilities(profile);
            caps.setDepthBits(24);
            caps.setSampleBuffers(true);
            caps.setNumSamples(4);
            gl = new GLJPanel(caps);
            gl.setFocusable(true);
            gl.addGLEventListener(new LiveRenderer());
            wireInput(gl);
            add(gl, BorderLayout.CENTER);
        } catch (Throwable t) {
            gl = null;
            add(unavailableLabel(t), BorderLayout.CENTER);
        }
        reload();
    }

    private static JLabel unavailableLabel(Throwable t) {
        String detail = t != null ? "<br>(" + t.getClass().getSimpleName() + ")" : "";
        return new JLabel(UiText.get("sceneMediaUi", "viewer.unavailableHtml", detail),
                SwingConstants.CENTER) {
            {
                setForeground(Palette.MUTED);
            }
        };
    }

    /** {@code false}, если GL не поднялся (показана заглушка). */
    public boolean isAvailable() {
        return gl != null;
    }

    // ---- публичное управление ----

    /**
     * Перечитать {@link Host#items()} и {@link Host#layout()}. Текстуры сбрасываются у экранов, которые исчезли или
     * сменили габариты (картинка тогда точно другая); если содержимое картинки изменилось при тех же размерах —
     * вызывающий обязан позвать {@link #invalidateTextures()}.
     */
    public void reload() {
        List<Item> supplied = host.items();
        List<Item> fresh = new ArrayList<>(supplied != null ? supplied : List.of());
        StageVizLayout l = host.layout();
        items = fresh;
        worldMeshes = List.copyOf(host.worldMeshes());
        layout = l != null ? l : new StageVizLayout();
        Set<String> present = new HashSet<>();
        for (Item it : fresh) {
            present.add(it.screenId);
            double[] old = knownSizes.put(it.screenId, new double[]{it.widthMm, it.heightMm});
            if (old != null && (old[0] != it.widthMm || old[1] != it.heightMm)) {
                staleScreens.add(it.screenId);
            }
        }
        for (Iterator<Map.Entry<String, double[]>> i = knownSizes.entrySet().iterator(); i.hasNext(); ) {
            Map.Entry<String, double[]> e = i.next();
            if (!present.contains(e.getKey())) {
                staleScreens.add(e.getKey());
                i.remove();
            }
        }
        if (!cameraInitialized && (!visibleItems().isEmpty() || !worldMeshes.isEmpty())) {
            frameAll();
        }
        repaintGl();
    }

    /** Сбросить все текстуры (смена вида/маски/содержимого). */
    public void invalidateTextures() {
        invalidateAll = true;
        repaintGl();
    }

    /** Copies of the current gesture, committed by the host through the shared model command. */
    public Map<String, com.vjstb.ledscheme.model.StageVizPlacement> placementEdits() {
        Map<String, com.vjstb.ledscheme.model.StageVizPlacement> result = new java.util.LinkedHashMap<>();
        for (Item item : items) if (!item.ghost) result.put(item.screenId, item.placement.copy());
        return result;
    }

    /** Movement alone does not invalidate cabinet/mask images. */
    public void invalidateTextures(Set<String> ids) {
        staleScreens.addAll(ids);
        if (!ids.isEmpty()) repaintGl();
    }

    /** Выбор снаружи (из списка этапа); {@link Host#onSelected} при этом не вызывается. */
    public void setSelected(String screenId) {
        if (screenId != null && screenId.equals(selectedId) && selectedIds.contains(screenId)) {
            repaintGl(); // уже главный: группу (Shift+клик) не сбрасываем
            return;
        }
        setSingle(screenId);
        repaintGl();
    }
    public void setWorldSelection(java.util.Collection<String> ids, String primary) {
        selectedIds.clear();selectedIds.addAll(ids);selectedId=primary;repaintGl();
    }

    private void setSingle(String screenId) {
        selectedIds.clear();
        selectedId = screenId;
        if (screenId != null) {
            selectedIds.add(screenId);
        }
    }

    /** Выбранные экраны, которые сейчас рисуются (скрытые и без кабинетов двигать нельзя). */
    private List<Item> selectedDrawable() {
        List<Item> r = new ArrayList<>();
        for (Item it : items) {
            if (selectedIds.contains(it.screenId) && isDrawable(it)) {
                r.add(it);
            }
        }
        return r;
    }

    /** Копия текущей камеры. */
    public StageVizCamera getCamera() {
        return camera.copy();
    }

    public void setCamera(StageVizCamera c) {
        if (c == null) {
            return;
        }
        flyTo = null;
        applyCamera(c);
        cameraInitialized = true;
        repaintGl();
    }

    /** «Показать всё»: камера спереди по габаритам видимых экранов. */
    public void frameAll() {
        flyTo = null;
        List<double[][]> screens = new ArrayList<>();
        for (Item it : visibleItems()) {
            screens.add(corners(it));
        }
        worldMeshes.forEach(mesh -> screens.add(mesh.points()));
        applyCamera(StageVizMath.frameBounds(StageVizMath.bounds(screens), aspect(), camera.getFovDeg()));
        cameraInitialized = true;
        repaintGl();
    }

    /** Освободить таймеры и GL-ресурсы (панель можно не вызывать: {@code removeNotify} делает то же). */
    public void dispose() {
        ticker.stop();
        rotateCommit.stop();
        if (gl != null) {
            gl.destroy();
        }
    }

    @Override
    public void removeNotify() {
        ticker.stop();
        keys.clear();
        super.removeNotify();
    }

    private void applyCamera(StageVizCamera c) {
        camera.setXMm(c.getXMm());
        camera.setYMm(c.getYMm());
        camera.setZMm(c.getZMm());
        camera.setYawDeg(c.getYawDeg());
        camera.setPitchDeg(c.getPitchDeg());
        camera.setFovDeg(c.getFovDeg());
    }

    private void repaintGl() {
        if (gl != null) {
            gl.repaint();
        }
    }

    private double aspect() {
        return gl != null && gl.getHeight() > 0 ? (double) gl.getWidth() / gl.getHeight() : 16.0 / 9;
    }

    private List<Item> visibleItems() {
        List<Item> r = new ArrayList<>();
        for (Item it : items) {
            if (isDrawable(it)) {
                r.add(it);
            }
        }
        return r;
    }

    /** Рисуется, выбирается и подписывается только видимый экран, у которого есть кабинеты. */
    private static boolean isDrawable(Item it) {
        return it.placement != null && it.placement.isVisible() && !it.cabinets.isEmpty();
    }

    private Item findItem(String id) {
        for (Item it : items) {
            if (it.screenId.equals(id)) {
                return it;
            }
        }
        return null;
    }

    /** Описанная коробка экрана (8 точек, с учётом глубины) — для габаритов, расстояний и центра орбиты. */
    private static double[][] corners(Item it) {
        var boxes = new java.util.ArrayList<double[][]>();
        for (CabinetBox c : it.cabinets) boxes.add(c.mesh.world(it.placement, it.widthMm, it.heightMm));
        for(var solid:it.solids)boxes.add(solid.mesh().world(it.placement,it.widthMm,it.heightMm));
        double[] b = StageVizMath.bounds(boxes);
        return new double[][]{{b[0],b[1],b[2]}, {b[3],b[1],b[2]}, {b[3],b[4],b[2]}, {b[0],b[4],b[2]},
                {b[0],b[1],b[5]}, {b[3],b[1],b[5]}, {b[3],b[4],b[5]}, {b[0],b[4],b[5]}};
    }

    /** Лицевые четыре угла кабинета в мире. */
    private static double[][] cabinetFront(Item it, CabinetBox c) {
        return java.util.Arrays.copyOf(c.mesh.world(it.placement, it.widthMm, it.heightMm), c.mesh.uv().length);
    }

    /** Расстояние вдоль луча до лицевых граней кабинетов экрана или {@code NaN}. */
    private static double hitItem(double[] ray, Item it) {
        double best = Double.NaN;
        for (CabinetBox c : it.cabinets) {
            double t = StageVizMath.rayHitScreen(ray, cabinetFront(it, c));
            if (!Double.isNaN(t) && (Double.isNaN(best) || t < best)) {
                best = t;
            }
        }
        return best;
    }

    /** Ближайший к камере экран под лучом (по лицевым граням кабинетов) или {@code null}. */
    private Item pickItem(double[] ray) {
        Item best = null;
        double bestT = Double.POSITIVE_INFINITY;
        for (Item it : visibleItems()) {
            if (it.ghost) continue;
            double t = hitItem(ray, it);
            if (!Double.isNaN(t) && t < bestT) {
                bestT = t;
                best = it;
            }
        }
        return best;
    }

    // ---- ввод ----

    private void wireInput(GLJPanel c) {
        MouseAdapter mouse = new MouseAdapter() {
            @Override
            public void mouseEntered(MouseEvent e) {
                Component owner = KeyboardFocusManager.getCurrentKeyboardFocusManager().getFocusOwner();
                if (!(owner instanceof JTextComponent)) {
                    c.requestFocusInWindow();
                }
            }

            @Override
            public void mousePressed(MouseEvent e) {
                c.requestFocusInWindow();
                lastX = pressX = e.getX();
                lastY = pressY = e.getY();
                moved = false;
                clearOnRelease = false;
                updateModifiers(e);
                if (SwingUtilities.isRightMouseButton(e)) {
                    rmbDown = true;
                    flyTo = null;
                    mode = Mode.LOOK;
                } else if (SwingUtilities.isMiddleMouseButton(e)) {
                    flyTo = null;
                    mode = Mode.PAN;
                } else if (SwingUtilities.isLeftMouseButton(e)) {
                    flyTo = null;
                    if (e.isAltDown()) {
                        mode = Mode.ORBIT;
                    } else if (host.worldInput() != null) {
                        worldGesture = true;
                        mode = Mode.NONE;
                        host.worldInput().pressed(e);
                    } else {
                        pressLeft(e);
                    }
                }
            }

            @Override
            public void mouseDragged(MouseEvent e) {
                if (worldGesture) { host.worldInput().dragged(e); repaintGl(); return; }
                int dx = e.getX() - lastX;
                int dy = e.getY() - lastY;
                lastX = e.getX();
                lastY = e.getY();
                updateModifiers(e);
                switch (mode) {
                    case LOOK -> StageVizMath.look(camera, dx, dy, LOOK_DEG_PER_PX);
                    case ORBIT -> StageVizMath.orbit(camera, orbitTarget(), dx, dy, ORBIT_DEG_PER_PX);
                    case PAN -> StageVizMath.pan(camera, dx, dy, StageVizMath.mmPerPixel(focusDistance(),
                            camera.getFovDeg(), Math.max(1, c.getHeight())));
                    case DRAG -> dragTo(e);
                    default -> {
                        return;
                    }
                }
                repaintGl();
            }

            @Override
            public void mouseReleased(MouseEvent e) {
                if (worldGesture && SwingUtilities.isLeftMouseButton(e)) {
                    worldGesture = false;
                    host.worldInput().released(e); repaintGl(); return;
                }
                if (SwingUtilities.isRightMouseButton(e)) {
                    rmbDown = false;
                }
                if (mode == Mode.DRAG) {
                    if (editOpen) {
                        host.onPlacementChanged(selectedId != null ? selectedId : dragId, true);
                    } else if (!moved && collapseTo != null) {
                        setSingle(collapseTo);
                        host.onSelected(collapseTo);
                    } else if (!moved && clearOnRelease) {
                        setSingle(null);
                        host.onSelected(null);
                    }
                }
                dragId = null;
                grab = null;
                editOpen = false;
                collapseTo = null;
                gizmoActive = H_NONE;
                mode = Mode.NONE;
                gizmoHot = pickGizmo(e.getX(), e.getY());
                repaintGl();
            }

            @Override
            public void mouseMoved(MouseEvent e) {
                if(host.worldInput()!=null){host.worldInput().moved(e);repaintGl();return;}
                if (mode != Mode.NONE) {
                    return;
                }
                int h = pickGizmo(e.getX(), e.getY());
                if (h != gizmoHot) {
                    gizmoHot = h;
                    repaintGl();
                }
            }
        };
        c.addMouseListener(mouse);
        c.addMouseMotionListener(mouse);
        c.addMouseWheelListener(this::onWheel);
        c.addKeyListener(new KeyAdapter() {
            @Override
            public void keyPressed(KeyEvent e) {
                if (e.getKeyCode() == KeyEvent.VK_ESCAPE && host.worldInput() != null) {
                    worldGesture = false; host.worldInput().cancel(); repaintGl(); return;
                }
                updateModifiers(e);
                char k = keyOf(e);
                if (k == 'z') {
                    zDown = true;
                } else if (k == 'f' || e.getKeyCode() == KeyEvent.VK_HOME) {
                    frameAll();
                } else if ("wasdqe".indexOf(k) >= 0 && k != 0) {
                    flyTo = null;
                    keys.add(k);
                    startTicker();
                }
            }

            @Override
            public void keyReleased(KeyEvent e) {
                updateModifiers(e);
                char k = keyOf(e);
                if (k == 'z') {
                    zDown = false;
                }
                if (k != 0) {
                    keys.remove(k);
                }
            }
        });
        c.addFocusListener(new FocusAdapter() {
            @Override
            public void focusLost(FocusEvent e) {
                if (worldGesture && host.worldInput() != null) {
                    worldGesture = false; host.worldInput().cancel(); repaintGl();
                }
                keys.clear();
                rmbDown = false;
                zDown = false;
            }
        });
    }

    private void updateModifiers(java.awt.event.InputEvent e) {
        shiftDown = e.isShiftDown();
        ctrlDown = e.isControlDown();
    }

    /**
     * Какая клавиша полёта нажата (латиница или русская раскладка по расширенному коду) либо {@code 0}. Берётся
     * extendedKeyCode, а не keyChar: на отпускании keyChar не определён, и «залипнет» движение.
     */
    private static char keyOf(KeyEvent e) {
        int ext = e.getExtendedKeyCode();
        int cp = (ext & 0x01000000) != 0 ? ext & 0xFFFFFF : e.getKeyCode();
        if (cp <= 0 || cp > 0xFFFF) {
            return 0;
        }
        return switch (Character.toLowerCase((char) cp)) {
            case 'w', 'ц' -> 'w';
            case 'a', 'ф' -> 'a';
            case 's', 'ы' -> 's';
            case 'd', 'в' -> 'd';
            case 'q', 'й' -> 'q';
            case 'e', 'у' -> 'e';
            case 'f', 'а' -> 'f';
            case 'z', 'я' -> 'z';
            default -> 0;
        };
    }

    /**
     * ЛКМ: сначала ручки гизмо (если включено), затем экран под курсором. Shift+клик добавляет экран в выбор или
     * снимает его; перетаскивание выбранного двигает всю группу. Пустое место снимает выбор (с Shift — нет).
     * При включённом гизмо корпус экрана только выбирается — двигают за стрелки и кольцо.
     */
    private void pressLeft(MouseEvent e) {
        int hnd = pickGizmo(e.getX(), e.getY());
        if (hnd != H_NONE && startGizmoDrag(hnd, e)) {
            return;
        }
        Item it = pickItem(rayAt(e.getX(), e.getY()));
        mode = Mode.DRAG;
        if (it == null) {
            clearOnRelease = !e.isShiftDown();
            return;
        }
        if (e.getClickCount() == 2 && !e.isShiftDown()) {
            selectItem(it);
            flyToItem(it);
            mode = Mode.NONE;
            return;
        }
        String id = it.screenId;
        if (e.isShiftDown()) {
            if (selectedIds.remove(id)) {
                if (id.equals(selectedId)) {
                    selectedId = null;
                    for (String s : selectedIds) {
                        selectedId = s;
                    }
                }
                host.onSelected(selectedId);
                mode = Mode.NONE;
                repaintGl();
                return;
            }
            selectedIds.add(id);
            selectedId = id;
            host.onSelected(id);
        } else if (!selectedIds.contains(id)) {
            setSingle(id);
            host.onSelected(id);
        } else {
            if (selectedIds.size() > 1) {
                collapseTo = id;
            }
            if (!id.equals(selectedId)) {
                selectedId = id;
                host.onSelected(id);
            }
        }
        if (host.showGizmo()) {
            return;
        }
        dragId = id;
        dragVertical = zDown;
        grab = computeGrab(rayAt(e.getX(), e.getY()), it, dragVertical);
    }

    private void selectItem(Item it) {
        if (!it.screenId.equals(selectedId) || selectedIds.size() != 1) {
            setSingle(it.screenId);
            host.onSelected(it.screenId);
        }
    }

    // ---- гизмо ----

    private boolean gizmoOn() {
        return gl != null && host.showGizmo();
    }

    /** Точка привязки гизмо — центр опорных точек (середин нижних краёв) выбранных экранов; {@code null} — нет выбора. */
    private double[] gizmoOrigin() {
        List<Item> sel = selectedDrawable();
        if (sel.isEmpty()) {
            return null;
        }
        double x = 0;
        double y = 0;
        double z = 0;
        for (Item it : sel) {
            x += it.placement.getXMm();
            y += it.placement.getYMm();
            z += it.placement.getZMm();
        }
        return new double[]{x / sel.size(), y / sel.size(), z / sel.size()};
    }

    private double[] projectPx(double[] p) {
        double[] n = StageVizMath.project(camera, aspect(), p);
        if (n[2] <= NEAR_MM) {
            return null;
        }
        return new double[]{(n[0] + 1) / 2 * gl.getWidth(), (1 - n[1]) / 2 * gl.getHeight()};
    }

    /** Ручка гизмо под курсором ({@code H_X/H_Y/H_Z/H_RING}) или {@code H_NONE}. */
    private int pickGizmo(int px, int py) {
        if (!gizmoOn()) {
            return H_NONE;
        }
        double[] o = gizmoOrigin();
        double[] po = o != null ? projectPx(o) : null;
        if (po == null) {
            return H_NONE;
        }
        double len = StageVizMath.gizmoLengthMm(camera, o);
        int best = H_NONE;
        double bestD = GIZMO_PICK_PX;
        for (int i = 0; i < 3; i++) {
            double[] tip = projectPx(new double[]{o[0] + AXES[i][0] * len, o[1] + AXES[i][1] * len,
                    o[2] + AXES[i][2] * len});
            if (tip == null) {
                continue;
            }
            double d = StageVizMath.distToSegmentPx(px, py, po[0], po[1], tip[0], tip[1]);
            if (d < bestD) {
                bestD = d;
                best = i;
            }
        }
        double r = len * RING_RATIO;
        double[] prev = null;
        for (int k = 0; k <= RING_SEGMENTS; k++) {
            double a = 2 * Math.PI * k / RING_SEGMENTS;
            double[] cur = projectPx(new double[]{o[0] + r * Math.cos(a), o[1], o[2] - r * Math.sin(a)});
            if (prev != null && cur != null) {
                double d = StageVizMath.distToSegmentPx(px, py, prev[0], prev[1], cur[0], cur[1]);
                if (d < bestD - 2) { // оси приоритетнее кольца там, где они пересекаются
                    bestD = d;
                    best = H_RING;
                }
            }
            prev = cur;
        }
        return best;
    }

    private boolean startGizmoDrag(int handle, MouseEvent e) {
        double[] o = gizmoOrigin();
        if (o == null) {
            return false;
        }
        double[] ray = rayAt(e.getX(), e.getY());
        if (handle == H_RING) {
            double[] hit = StageVizMath.rayHitHorizontalPlane(ray, o[1]);
            if (hit == null) {
                return false;
            }
            gizmoStartAngle = StageVizMath.planAngleDeg(o, hit);
            gizmoLastAngle = gizmoStartAngle;
            gizmoAccumAngle = 0;
        } else {
            double s = StageVizMath.closestParamOnAxis(ray, o, AXES[handle]);
            if (Double.isNaN(s)) {
                return false;
            }
            gizmoStartParam = s;
        }
        double minY = Double.MAX_VALUE;
        for (Item it : selectedDrawable()) {
            minY = Math.min(minY, it.placement.getYMm());
        }
        gizmoMinY = minY == Double.MAX_VALUE ? 0 : minY;
        gizmoOrigin0 = o;
        gizmoApplied = 0;
        gizmoActive = handle;
        gizmoHot = handle;
        mode = Mode.DRAG;
        dragId = null;
        return true;
    }

    /** Тянут ручку гизмо: ось — сдвиг группы вдоль неё, кольцо — поворот группы вокруг центра. */
    private void gizmoDrag(MouseEvent e) {
        if (!moved && Math.abs(e.getX() - pressX) + Math.abs(e.getY() - pressY) < DRAG_THRESHOLD_PX) {
            return;
        }
        moved = true;
        double[] ray = rayAt(e.getX(), e.getY());
        double[] o = gizmoOrigin0;
        if (gizmoActive == H_RING) {
            double[] hit = StageVizMath.rayHitHorizontalPlane(ray, o[1]);
            if (hit == null) {
                return;
            }
            double a = StageVizMath.planAngleDeg(o, hit);
            gizmoAccumAngle += StageVizMath.normalizeDeg(a - gizmoLastAngle);
            gizmoLastAngle = a;
            double total = StageVizMath.snap(gizmoAccumAngle, StageVizMath.rotationStepDeg(e.isControlDown()));
            double delta = total - gizmoApplied;
            if (delta != 0) {
                beginEdit(UiText.get("sceneMediaUi", "viewer.rotate"));
                rotateSelection(o, delta);
                gizmoApplied = total;
                host.onPlacementChanged(selectedId, false);
            }
            return;
        }
        double s = StageVizMath.closestParamOnAxis(ray, o, AXES[gizmoActive]);
        if (Double.isNaN(s)) {
            return;
        }
        double total = StageVizMath.snap(s - gizmoStartParam, StageVizMath.dragSnapMm(e.isControlDown()));
        if (gizmoActive == H_Y) {
            total = Math.max(total, -gizmoMinY); // ниже пола не опускаем
        }
        double delta = total - gizmoApplied;
        if (delta != 0) {
            beginEdit(UiText.get("sceneMediaUi", "viewer.move"));
            translateSelection(selectedDrawable(), AXES[gizmoActive][0] * delta, AXES[gizmoActive][1] * delta,
                    AXES[gizmoActive][2] * delta);
            gizmoApplied = total;
            host.onPlacementChanged(selectedId, false);
        }
    }

    /** Точка отмены — один раз на жест, перед первой реальной правкой. */
    private void beginEdit(String label) {
        if (!editOpen) {
            editOpen = true;
            host.beforePlacementEdit(label);
        }
    }

    private static void translateSelection(List<Item> group, double dx, double dy, double dz) {
        double minY = Double.MAX_VALUE;
        for (Item it : group) {
            minY = Math.min(minY, it.placement.getYMm());
        }
        double ddy = group.isEmpty() ? dy : Math.max(dy, -minY);
        for (Item it : group) {
            StageVizPlacement p = it.placement;
            p.setXMm(p.getXMm() + dx);
            p.setYMm(p.getYMm() + ddy);
            p.setZMm(p.getZMm() + dz);
        }
    }

    /** Поворот выбранных экранов на {@code deg} вокруг вертикали через {@code center} (один экран — на месте). */
    private void rotateSelection(double[] center, double deg) {
        for (Item it : selectedDrawable()) {
            StageVizPlacement p = it.placement;
            double[] xz = StageVizMath.rotateOnPlan(p.getXMm(), p.getZMm(), center, deg);
            p.setXMm(xz[0]);
            p.setZMm(xz[1]);
            p.setYawDeg(StageVizMath.normalizeDeg(p.getYawDeg() + deg));
        }
    }

    private static final double RING_RATIO = 0.7;
    private static final int RING_SEGMENTS = 64;

    private double[] rayAt(int px, int py) {
        double w = Math.max(1, gl.getWidth());
        double h = Math.max(1, gl.getHeight());
        return StageVizMath.pickRay(camera, w / h, px / w * 2 - 1, 1 - py / h * 2);
    }

    /**
     * Смещение «точка захвата − опорная точка экрана» в плоскости перетаскивания, чтобы экран не прыгал под
     * курсором: горизонтально {@code {dx, -, dz}} на высоте нижнего края, вертикально {@code {-, dy, -}}.
     */
    private double[] computeGrab(double[] ray, Item it, boolean vertical) {
        StageVizPlacement p = it.placement;
        double[] hit = vertical
                ? StageVizMath.rayHitPlane(ray, new double[]{p.getXMm(), p.getYMm(), p.getZMm()},
                        StageVizMath.verticalPlaneNormal(camera))
                : StageVizMath.rayHitHorizontalPlane(ray, p.getYMm());
        return hit == null ? null : new double[]{hit[0] - p.getXMm(), hit[1] - p.getYMm(), hit[2] - p.getZMm()};
    }

    private void dragTo(MouseEvent e) {
        if (gizmoActive != H_NONE) {
            gizmoDrag(e);
            return;
        }
        Item it = dragId != null ? findItem(dragId) : null;
        if (it == null) {
            return;
        }
        if (!moved && Math.abs(e.getX() - pressX) + Math.abs(e.getY() - pressY) < DRAG_THRESHOLD_PX) {
            return;
        }
        moved = true;
        double[] ray = rayAt(e.getX(), e.getY());
        if (zDown != dragVertical || grab == null) {
            dragVertical = zDown;
            grab = computeGrab(ray, it, dragVertical);
            if (grab == null) {
                return;
            }
        }
        StageVizPlacement p = it.placement;
        double step = StageVizMath.dragSnapMm(e.isControlDown());
        double nx = p.getXMm();
        double ny = p.getYMm();
        double nz = p.getZMm();
        if (dragVertical) {
            double[] hit = StageVizMath.rayHitPlane(ray, new double[]{p.getXMm(), p.getYMm(), p.getZMm()},
                    StageVizMath.verticalPlaneNormal(camera));
            if (hit == null) {
                return;
            }
            ny = Math.max(0, StageVizMath.snap(hit[1] - grab[1], step));
        } else {
            double[] hit = StageVizMath.rayHitHorizontalPlane(ray, p.getYMm());
            if (hit == null) {
                return;
            }
            nx = StageVizMath.snap(hit[0] - grab[0], step);
            nz = StageVizMath.snap(hit[2] - grab[2], step);
        }
        double dx = nx - p.getXMm();
        double dy = ny - p.getYMm();
        double dz = nz - p.getZMm();
        if (dx != 0 || dy != 0 || dz != 0) {
            beginEdit(UiText.get("sceneMediaUi", "viewer.move"));
            // тянут один из выбранных — двигается вся группа на тот же сдвиг
            translateSelection(selectedIds.contains(it.screenId) ? selectedDrawable() : List.of(it), dx, dy, dz);
            host.onPlacementChanged(it.screenId, false);
        }
    }

    private void onWheel(MouseWheelEvent e) {
        double rot = e.getPreciseWheelRotation();
        Item under = e.isControlDown() ? pickItem(rayAt(e.getX(), e.getY())) : null;
        if (under != null && selectedIds.contains(under.screenId)) {
            // Ctrl+колесо над выбранным экраном: поворот всех выбранных вокруг их общего центра
            double[] center = gizmoOrigin();
            if (center != null) {
                if (!wheelEditOpen) {
                    wheelEditOpen = true;
                    host.beforePlacementEdit(UiText.get("sceneMediaUi", "viewer.rotate"));
                }
                rotateSelection(center, -Math.signum(rot) * StageVizMath.rotationStepDeg(e.isShiftDown()));
                host.onPlacementChanged(under.screenId, false);
                rotateId = under.screenId;
                rotateCommit.restart();
            }
        } else {
            flyTo = null;
            List<double[][]> cs = new ArrayList<>();
            for (Item it : visibleItems()) {
                cs.add(corners(it));
            }
            worldMeshes.forEach(mesh -> cs.add(mesh.points()));
            double step = StageVizMath.dollyStepMm(StageVizMath.nearestDistanceMm(camera, cs), camera.getYMm());
            StageVizMath.dolly(camera, -rot * step);
        }
        repaintGl();
    }

    /** Центр орбиты: выбранный экран или центр габаритов сцены. */
    private double[] orbitTarget() {
        Item sel = selectedId != null ? findItem(selectedId) : null;
        if (sel != null && isDrawable(sel)) {
            return StageVizMath.center(corners(sel));
        }
        List<double[][]> cs = new ArrayList<>();
        for (Item it : visibleItems()) {
            cs.add(corners(it));
        }
        for (WorldMesh mesh : worldMeshes) if (selectedIds.contains(mesh.ownerId())) return StageVizMath.center(mesh.points());
        worldMeshes.forEach(mesh -> cs.add(mesh.points()));
        double[] b = StageVizMath.bounds(cs);
        return new double[]{(b[0] + b[3]) / 2, (b[1] + b[4]) / 2, (b[2] + b[5]) / 2};
    }

    /** Расстояние для масштаба панорамирования: до центра орбиты, но не меньше полуметра. */
    private double focusDistance() {
        double[] t = orbitTarget();
        double dx = t[0] - camera.getXMm();
        double dy = t[1] - camera.getYMm();
        double dz = t[2] - camera.getZMm();
        return Math.max(500, Math.sqrt(dx * dx + dy * dy + dz * dz));
    }

    private void flyToItem(Item it) {
        flyFrom = camera.copy();
        flyTo = StageVizMath.frontView(it.placement, it.widthMm, it.heightMm, aspect(), camera.getFovDeg());
        flyStartNanos = System.nanoTime();
        startTicker();
    }

    private void startTicker() {
        if (!ticker.isRunning()) {
            lastTickNanos = System.nanoTime();
            ticker.start();
        }
    }

    /** Кадр таймера: перелёт и/или движение клавишами; по окончании таймер останавливается сам. */
    private void tick() {
        long now = System.nanoTime();
        double dt = Math.min(0.1, (now - lastTickNanos) / 1e9);
        lastTickNanos = now;
        boolean changed = false;
        if (flyTo != null) {
            double t = (now - flyStartNanos) / 1e6 / FLY_MS;
            if (t >= 1) {
                applyCamera(flyTo);
                flyTo = null;
            } else {
                applyCamera(StageVizMath.interpolate(flyFrom, flyTo, StageVizMath.smoothstep(t)));
            }
            changed = true;
        }
        if (!keys.isEmpty()) {
            double speed = BASE_SPEED_MM_S * (shiftDown ? 4 : ctrlDown ? 0.25 : 1) * dt;
            double f = (keys.contains('w') ? 1 : 0) - (keys.contains('s') ? 1 : 0);
            double r = (keys.contains('d') ? 1 : 0) - (keys.contains('a') ? 1 : 0);
            double u = (keys.contains('e') ? 1 : 0) - (keys.contains('q') ? 1 : 0);
            if (f != 0 || r != 0 || u != 0) {
                StageVizMath.moveHorizontal(camera, f * speed, r * speed, u * speed);
                changed = true;
            }
        }
        if (changed) {
            repaintGl();
        }
        if (flyTo == null && keys.isEmpty()) {
            ticker.stop();
        }
    }

    // ---- отрисовка ----

    /** Всё, что нужно одной «сцене» рисования: свои текстуры/шрифты (у живой панели и offscreen контексты разные). */
    private static final class Ctx {
        final GLU glu = new GLU();
        final TextureCache tex;
        final LabelPainter labels = new LabelPainter();
        /** Живой вид: рисуются выделение и подсказка; в рендере файла — нет. */
        final boolean live;
        /** Выбор меняется между кадрами — выставляется перед каждым кадром живой панели. */
        String selectedId;
        Set<String> selectedIds = Set.of();
        /** Центр гизмо ({@code null} — гизмо не рисуется) и ручка под курсором/в работе ({@code H_*}). */
        double[] gizmoOrigin;
        int gizmoHot = H_NONE;

        Ctx(GLProfile profile, boolean live, String selectedId) {
            this.tex = new TextureCache(profile);
            this.live = live;
            this.selectedId = selectedId;
        }
    }

    /** Кеш текстур одного GL-контекста: ключ «экран#режим»; значение {@code null} — картинки нет (не спрашивать снова). */
    private static final class TextureCache {
        private final GLProfile profile;
        private final Map<String, Texture> map = new HashMap<>();
        private int maxSize = 2048;
        private float aniso = 1;

        TextureCache(GLProfile profile) {
            this.profile = profile;
        }

        void init(GL2 gl) {
            int[] v = new int[1];
            gl.glGetIntegerv(GL.GL_MAX_TEXTURE_SIZE, v, 0);
            maxSize = v[0] > 0 ? v[0] : 2048;
            aniso = 1;
            if (gl.isExtensionAvailable("GL_EXT_texture_filter_anisotropic")) {
                float[] f = new float[1];
                gl.glGetFloatv(0x84FF, f, 0); // GL_MAX_TEXTURE_MAX_ANISOTROPY_EXT
                aniso = Math.max(1, Math.min(8, f[0]));
            }
        }

        Texture get(GL2 gl, String screenId, boolean mask, Supplier<BufferedImage> source) {
            String key = screenId + (mask ? "#m" : "#c");
            if (map.containsKey(key)) {
                return map.get(key);
            }
            Texture t = null;
            try {
                BufferedImage img = source != null ? source.get() : null;
                if (img != null) {
                    t = AWTTextureIO.newTexture(profile, fit(img, maxSize), true);
                    t.setTexParameteri(gl, GL.GL_TEXTURE_MIN_FILTER, GL.GL_LINEAR_MIPMAP_LINEAR);
                    t.setTexParameteri(gl, GL.GL_TEXTURE_MAG_FILTER, GL.GL_LINEAR);
                    t.setTexParameteri(gl, GL.GL_TEXTURE_WRAP_S, GL.GL_CLAMP_TO_EDGE);
                    t.setTexParameteri(gl, GL.GL_TEXTURE_WRAP_T, GL.GL_CLAMP_TO_EDGE);
                    if (aniso > 1) {
                        t.setTexParameterf(gl, 0x84FE, aniso); // GL_TEXTURE_MAX_ANISOTROPY_EXT
                    }
                }
            } catch (RuntimeException ex) {
                t = null;
            }
            map.put(key, t);
            return t;
        }

        void remove(GL2 gl, String screenId) {
            for (Iterator<Map.Entry<String, Texture>> i = map.entrySet().iterator(); i.hasNext(); ) {
                Map.Entry<String, Texture> e = i.next();
                if (e.getKey().startsWith(screenId + "#")) {
                    if (e.getValue() != null) {
                        e.getValue().destroy(gl);
                    }
                    i.remove();
                }
            }
        }

        void clear(GL2 gl) {
            for (Texture t : map.values()) {
                if (t != null) {
                    t.destroy(gl);
                }
            }
            map.clear();
        }
    }

    /**
     * Уменьшить картинку до {@code max} по большей стороне. Шагами вдвое с билинейной интерполяцией — за один
     * прыжок в 8 раз билинейный фильтр пропускает пиксели и тонкие линии маски рвутся.
     */
    static BufferedImage fit(BufferedImage img, int max) {
        int w = img.getWidth();
        int h = img.getHeight();
        if (w <= max && h <= max) {
            return img;
        }
        double s = Math.min((double) max / w, (double) max / h);
        int tw = Math.max(1, (int) Math.floor(w * s));
        int th = Math.max(1, (int) Math.floor(h * s));
        BufferedImage cur = img;
        while (cur.getWidth() != tw || cur.getHeight() != th) {
            int nw = Math.max(tw, cur.getWidth() / 2);
            int nh = Math.max(th, cur.getHeight() / 2);
            BufferedImage next = new BufferedImage(nw, nh, BufferedImage.TYPE_INT_ARGB);
            Graphics2D g = next.createGraphics();
            g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
            g.drawImage(cur, 0, 0, nw, nh, null);
            g.dispose();
            cur = next;
        }
        return cur;
    }

    /** Подписи через TextRenderer: по одному рендереру на размер шрифта, освобождаются вместе с контекстом. */
    private static final class LabelPainter {
        private final Map<Integer, TextRenderer> renderers = new HashMap<>();

        void draw(String text, int size, boolean bold, int vw, int vh, double cx, double y, Color color) {
            TextRenderer tr = renderers.computeIfAbsent(size * (bold ? -1 : 1),
                    k -> new TextRenderer(new Font(Font.SANS_SERIF, bold ? Font.BOLD : Font.PLAIN, size), true, true));
            Rectangle2D b = tr.getBounds(text);
            tr.beginRendering(vw, vh);
            tr.setColor(color);
            tr.draw(text, (int) Math.round(cx - b.getWidth() / 2), (int) Math.round(y));
            tr.endRendering();
        }

        void dispose() {
            for (TextRenderer tr : renderers.values()) {
                tr.dispose();
            }
            renderers.clear();
        }
    }

    /**
     * Единая функция рисования сцены — и для живой панели, и для {@link #renderImage}, чтобы файл совпадал с тем,
     * что видит пользователь. Фиксированный конвейер, без освещения.
     */
    private void drawScene(GL2 gl2, StageVizCamera cam, double aspect, int w, int h, Ctx ctx) {
        List<Item> its = items;
        StageVizLayout lay = layout;
        gl2.glViewport(0, 0, w, h);
        gl2.glClearColor(0.07f, 0.08f, 0.10f, 1f);
        gl2.glClear(GL.GL_COLOR_BUFFER_BIT | GL.GL_DEPTH_BUFFER_BIT);
        gl2.glEnable(GL.GL_DEPTH_TEST);
        gl2.glDisable(GL2.GL_LIGHTING);
        gl2.glDisable(GL.GL_CULL_FACE);
        gl2.glEnable(GL.GL_BLEND);
        gl2.glBlendFunc(GL.GL_SRC_ALPHA, GL.GL_ONE_MINUS_SRC_ALPHA);

        gl2.glMatrixMode(GL2.GL_PROJECTION);
        gl2.glLoadIdentity();
        ctx.glu.gluPerspective(cam.getFovDeg(), aspect, NEAR_MM, FAR_MM);
        gl2.glMatrixMode(GL2.GL_MODELVIEW);
        gl2.glLoadIdentity();
        double[] f = StageVizMath.forward(cam);
        double yaw = Math.toRadians(cam.getYawDeg());
        double pit = Math.toRadians(cam.getPitchDeg());
        ctx.glu.gluLookAt(cam.getXMm(), cam.getYMm(), cam.getZMm(),
                cam.getXMm() + f[0], cam.getYMm() + f[1], cam.getZMm() + f[2],
                Math.sin(yaw) * Math.sin(pit), Math.cos(pit), Math.cos(yaw) * Math.sin(pit));

        drawFloor(gl2, lay);
        drawWorldMeshes(gl2, ctx);

        // 1) Непрозрачное: коробки кабинетов. Заливка чуть отодвинута вглубь, чтобы рёбра и рамка выбора,
        //    лежащие в тех же плоскостях, не мерцали (z-fighting).
        gl2.glEnable(GL2.GL_POLYGON_OFFSET_FILL);
        gl2.glPolygonOffset(1f, 1f);
        List<Item> labelled = new ArrayList<>();
        for (Item it : its) {
            if (!isDrawable(it) || it.ghost) {
                continue;
            }
            drawCabinets(gl2, it, lay.isMaskOverlay() || lay.isContentMode(), ctx);
            labelled.add(it);
        }
        gl2.glDisable(GL2.GL_POLYGON_OFFSET_FILL);
        // 2) Рёбра и контур выбранного.
        for (Item it : labelled) {
            drawEdges(gl2, it);
            if (ctx.live && ctx.selectedIds.contains(it.screenId)) {
                drawSelection(gl2, it);
            }
        }
        // 3) Призрак маски только на участках без кабинетов — после непрозрачного, с тестом глубины, без записи
        //    глубины. Никакого polygonOffset: он зависит от расстояния и давал «плиты»; вместо него подъём на
        //    фиксированные мм вдоль нормали (см. GHOST_LIFT_MM).
        if (lay.isMaskOverlay() && !lay.isContentMode()) {
            gl2.glDepthMask(false);
            for (Item it : labelled) {
                drawMaskGhost(gl2, cam, it, ctx);
            }
            gl2.glDepthMask(true);
        }

        gl2.glDepthMask(false);
        for (Item it : its) if (it.ghost && isDrawable(it)) drawPlacementGhost(gl2,it);
        gl2.glDepthMask(true);
        gl2.glDisable(GL.GL_DEPTH_TEST);
        if (ctx.live && ctx.gizmoOrigin != null) {
            drawGizmo(gl2, cam, ctx);
        }
        double scale = Math.max(0.75, Math.min(4, h / 720.0));
        if (lay.isShowLabels()) {
            drawLabels(gl2, cam, labelled, w, h, scale, ctx);
        }
        if(showJointAngles)drawJointAngles(gl2,cam,its,w,h,scale,ctx);
        if (ctx.live) {
            if (host != null) drawWorldOverlay(gl2, cam, w, h, ctx);
            ctx.labels.draw(host != null ? host.inputHint() : HINT, 12, false, w, h, w / 2.0, 8, new Color(150, 156, 166));
        }
        gl2.glEnable(GL.GL_DEPTH_TEST);
    }

    /** Пол: сетка 1 м, крупная линия каждые 5 м, оси X (красная) и Z (синяя). Размер — из раскладки. */
    private static void drawFloor(GL2 gl, StageVizLayout lay) {
        double hw = StageVizMath.clamp(lay.getFloorWidthMm(), 1000, 500_000) / 2;
        double hd = StageVizMath.clamp(lay.getFloorDepthMm(), 1000, 500_000) / 2;
        gl.glColor4f(0.10f, 0.11f, 0.13f, 1f);
        gl.glBegin(GL2.GL_QUADS);
        gl.glVertex3d(-hw, -2, -hd);
        gl.glVertex3d(-hw, -2, hd);
        gl.glVertex3d(hw, -2, hd);
        gl.glVertex3d(hw, -2, -hd);
        gl.glEnd();
        gl.glLineWidth(1f);
        gl.glBegin(GL.GL_LINES);
        for (long k = (long) Math.ceil(-hw / 1000); k <= (long) Math.floor(hw / 1000); k++) {
            if (k == 0) {
                continue;
            }
            gl.glColor4f(0.35f, 0.38f, 0.43f, k % 5 == 0 ? 0.9f : 0.35f);
            gl.glVertex3d(k * 1000.0, 0, -hd);
            gl.glVertex3d(k * 1000.0, 0, hd);
        }
        for (long k = (long) Math.ceil(-hd / 1000); k <= (long) Math.floor(hd / 1000); k++) {
            if (k == 0) {
                continue;
            }
            gl.glColor4f(0.35f, 0.38f, 0.43f, k % 5 == 0 ? 0.9f : 0.35f);
            gl.glVertex3d(-hw, 0, k * 1000.0);
            gl.glVertex3d(hw, 0, k * 1000.0);
        }
        gl.glEnd();
        gl.glLineWidth(2f);
        gl.glBegin(GL.GL_LINES);
        gl.glColor4f(0.9f, 0.28f, 0.28f, 1f);
        gl.glVertex3d(-hw, 0, 0);
        gl.glVertex3d(hw, 0, 0);
        gl.glColor4f(0.3f, 0.5f, 0.95f, 1f);
        gl.glVertex3d(0, 0, -hd);
        gl.glVertex3d(0, 0, hd);
        gl.glEnd();
        gl.glLineWidth(1f);
    }

    /** Грани коробки как индексы в {@code rectBox} (0-3 лицо, 4-7 тыл): сверху, снизу, слева, справа, тыл. */
    private static final int[][] SIDE_FACES = {{3, 2, 6, 7}, {0, 1, 5, 4}, {0, 3, 7, 4}, {1, 2, 6, 5}, {4, 5, 6, 7}};
    /** Лёгкое затенение боковых граней по ориентации вместо освещения (сверху светлее, снизу темнее). */
    private static final float[] SIDE_SHADE = {0.30f, 0.12f, 0.21f, 0.17f, 0.10f};
    private static final int[][] BOX_EDGES = {{0, 1}, {1, 2}, {2, 3}, {3, 0}, {4, 5}, {5, 6}, {6, 7}, {7, 4},
            {0, 4}, {1, 5}, {2, 6}, {3, 7}};

    /**
     * Экран как набор кабинетов-коробок. Грани каждого типа рисуются одним {@code glBegin} на экран (сотни
     * кабинетов — это несколько вызовов, а не тысячи): сначала все боковые/тыловые тёмно-серые, затем все лицевые
     * с текстурой. Соседние кабинеты стыкуются без щелей, потому что берут углы из одной и той же сетки мм.
     * Внутренние грани между соседями тоже рисуются — их скрывают глубина и лицевые грани, а логика «нет соседа»
     * не нужна.
     */
    private static void drawCabinets(GL2 gl, Item it, boolean mask, Ctx ctx) {
        drawSolids(gl,it);
        // Explicit texture state: text rendering in the preceding frame may bind its own atlas.
        gl.glActiveTexture(GL.GL_TEXTURE0);
        gl.glDisable(GL.GL_TEXTURE_2D);
        gl.glBegin(GL.GL_TRIANGLES);
        for (CabinetBox c : it.cabinets) {
            double[][] b = c.mesh.world(it.placement, it.widthMm, it.heightMm);
            int n = c.mesh.uv().length;
            for (int i = 0; i < n; i++) {
                int j = (i + 1) % n;
                gl.glColor4f(0.21f, 0.21f, 0.23f, 1f);
                for (int v : new int[]{i, j, j + n, i, j + n, i + n}) gl.glVertex3dv(b[v], 0);
            }
            gl.glColor4f(0.10f, 0.10f, 0.11f, 1f);
            for (int i = 1; i + 1 < n; i++) {
                for (int v : new int[]{n, n + i, n + i + 1}) gl.glVertex3dv(b[v], 0);
            }
        }
        gl.glEnd();

        Texture tex = ctx.tex.get(gl, it.screenId, mask, mask ? it.maskTexture : it.cabinetsTexture);
        TextureCoords tc = null;
        if (tex != null) {
            tc = tex.getImageTexCoords();
            tex.enable(gl);
            tex.bind(gl);
            gl.glTexEnvi(GL2.GL_TEXTURE_ENV, GL2.GL_TEXTURE_ENV_MODE, GL2.GL_REPLACE);
            gl.glColor4f(1, 1, 1, 1);
        } else {
            gl.glColor4f(0.18f, 0.22f, 0.30f, 1f);
        }
        // Physical cabinet faces are opaque, even outside mask coverage; only the ghost uses alpha.
        gl.glDisable(GL.GL_BLEND);
        gl.glDisable(GL2.GL_ALPHA_TEST);
        gl.glBegin(GL.GL_TRIANGLES);
        for (CabinetBox c : it.cabinets) {
            double[][] f = cabinetFront(it, c);
            double[][] uv = c.mesh.uv();
            double u0 = mask ? c.maskU0 : c.cabU0, v0 = mask ? c.maskV0 : c.cabV0;
            double u1 = mask ? c.maskU1 : c.cabU1, v1 = mask ? c.maskV1 : c.cabV1;
            for (int i = 1; i + 1 < f.length; i++) {
                for (int v : new int[]{0, i, i + 1}) {
                    if (tc != null) {
                        double u = u0 + uv[v][0] * (u1 - u0), t = v0 + uv[v][1] * (v1 - v0);
                        gl.glTexCoord2d(tc.left() + u * (tc.right() - tc.left()), tc.top() + t * (tc.bottom() - tc.top()));
                    }
                    gl.glVertex3dv(f[v], 0);
                }
            }
        }
        gl.glEnd();
        gl.glEnable(GL.GL_BLEND);
        if (tex != null) {
            tex.disable(gl);
        }
    }

    private static void drawSolids(GL2 gl, Item it) {
        gl.glActiveTexture(GL.GL_TEXTURE0);
        gl.glDisable(GL.GL_TEXTURE_2D);
        gl.glBegin(GL.GL_TRIANGLES);
        for(var solid:it.solids) {
            double[][] v=solid.mesh().world(it.placement,it.widthMm,it.heightMm);
            int color=solid.rgb(),n=solid.mesh().uv().length;
            gl.glColor3f(((color>>16)&255)/255f,((color>>8)&255)/255f,(color&255)/255f);
            for(int i=1;i+1<n;i++)for(int k:new int[]{0,i,i+1,n,n+i+1,n+i})gl.glVertex3dv(v[k],0);
            for(int i=0;i<n;i++){int j=(i+1)%n;for(int k:new int[]{i,j,j+n,i,j+n,i+n})gl.glVertex3dv(v[k],0);}
        }
        gl.glEnd();
    }

    private static void drawPlacementGhost(GL2 gl,Item it) {
        gl.glDisable(GL2.GL_TEXTURE_2D);
        gl.glEnable(GL.GL_BLEND);
        gl.glColor4f(.15f,.75f,1f,.28f);
        gl.glBegin(GL2.GL_TRIANGLES);
        for(CabinetBox cabinet:it.cabinets) {
            double[][] b=cabinet.mesh.world(it.placement,it.widthMm,it.heightMm);
            int n=cabinet.mesh.uv().length;
            for(int i=1;i+1<n;i++) for(int v:new int[]{0,i,i+1}) gl.glVertex3dv(b[v],0);
        }
        gl.glEnd();
        drawEdges(gl,it);
    }

    /** Тонкие светлые рёбра всех кабинетов — одним батчем линий. */
    private static void drawEdges(GL2 gl, Item it) {
        gl.glLineWidth(1f);
        gl.glColor4f(0.85f, 0.87f, 0.9f, 0.45f);
        gl.glBegin(GL.GL_LINES);
        for (CabinetBox c : it.cabinets) {
            double[][] b = c.mesh.world(it.placement, it.widthMm, it.heightMm);
            int n = c.mesh.uv().length;
            for (int i = 0; i < n; i++) {
                int j = (i + 1) % n;
                for (int v : new int[]{i, j, i + n, j + n, i, i + n}) gl.glVertex3dv(b[v], 0);
            }
        }
        gl.glEnd();
    }

    /** Выбранный экран — яркий синий контур описанной коробки (проще и читаемее, чем рамка у каждого кабинета). */
    private static void drawSelection(GL2 gl, Item it) {
        double[][] b = corners(it);
        gl.glLineWidth(4f);
        gl.glColor4f(0.25f, 0.55f, 1f, 1f);
        gl.glBegin(GL.GL_LINES);
        for (int[] e : BOX_EDGES) {
            gl.glVertex3d(b[e[0]][0], b[e[0]][1], b[e[0]][2]);
            gl.glVertex3d(b[e[1]][0], b[e[1]][1], b[e[1]][2]);
        }
        gl.glEnd();
        gl.glLineWidth(1f);
    }

    /**
     * Гизмо поверх сцены (без теста глубины, чтобы не терялось за экраном): стрелки X (красная), высота (зелёная),
     * глубина Z (синяя) и жёлто-оранжевое кольцо поворота на уровне опорной точки; ручка под курсором — жёлтая.
     */
    private void drawWorldMeshes(GL2 gl, Ctx ctx) {
        drawWorldMeshes(gl, worldMeshes, ctx.live ? ctx.selectedIds : java.util.Set.of());
    }

    /** Shared mesh drawing for the symbol, tower and montage views. */
    static void drawWorldMeshes(GL2 gl, List<WorldMesh> meshes, java.util.Set<String> selectedIds) {
        for (WorldMesh mesh : meshes) {
            boolean selected=selectedIds.contains(mesh.ownerId());
            gl.glEnable(GL2.GL_POLYGON_OFFSET_FILL); gl.glPolygonOffset(1,1);
            for (var face : mesh.faces()) {
                double[] a=mesh.vertices().get(face.get(0)).array(), b=mesh.vertices().get(face.get(1)).array(), c=mesh.vertices().get(face.get(2)).array();
                double nx=(b[1]-a[1])*(c[2]-a[2])-(b[2]-a[2])*(c[1]-a[1]);
                double ny=(b[2]-a[2])*(c[0]-a[0])-(b[0]-a[0])*(c[2]-a[2]);
                double nz=(b[0]-a[0])*(c[1]-a[1])-(b[1]-a[1])*(c[0]-a[0]);
                double shade=.45+.45*Math.abs((nx*.3+ny*.8+nz*.5)/Math.max(1,Math.sqrt(nx*nx+ny*ny+nz*nz)));
                gl.glColor3d(shade*.75,shade*.83,shade*.9); gl.glBegin(GL2.GL_POLYGON);
                for(int index:face)gl.glVertex3dv(mesh.vertices().get(index).array(),0);
                gl.glEnd();
            }
            gl.glDisable(GL2.GL_POLYGON_OFFSET_FILL);
            gl.glLineWidth(selected?3:1);
            if(selected)gl.glColor3d(1,.8,.2);else gl.glColor3d(.18,.22,.28);
            for(var face:mesh.faces()) { gl.glBegin(GL2.GL_LINE_LOOP);
                for(int index:face)gl.glVertex3dv(mesh.vertices().get(index).array(),0); gl.glEnd(); }
        }
        gl.glLineWidth(1);
    }

    private void drawWorldOverlay(GL2 gl, StageVizCamera cam, int w, int h, Ctx ctx) {
        gl.glDisable(GL.GL_DEPTH_TEST);
        double pixelScale=Math.max(1,(double)w/Math.max(1,viewport().getWidth()));
        var lines=host.worldLines(cam);
        var markers=host.worldMarkers();
        for(WorldLine line:lines) {
            Color color=line.color(); gl.glColor3d(color.getRed()/255.0,color.getGreen()/255.0,color.getBlue()/255.0);
            gl.glLineWidth((float)(3*pixelScale)); gl.glBegin(GL2.GL_LINES); gl.glVertex3dv(line.from(),0); gl.glVertex3dv(line.to(),0); gl.glEnd();
        }
        for(WorldMarker marker:markers) {
            Color color=marker.color(); gl.glColor3d(color.getRed()/255.0,color.getGreen()/255.0,color.getBlue()/255.0);
            gl.glPointSize((float)((marker.selected()?13:8)*pixelScale)); gl.glBegin(GL2.GL_POINTS); gl.glVertex3dv(marker.point(),0); gl.glEnd();
        }
        gl.glLineWidth(1); gl.glPointSize(1);
        for(WorldLine line:lines) drawWorldLabel(line.label(),line.to(),line.color(),cam,w,h,pixelScale,ctx);
        for(WorldMarker marker:markers) drawWorldLabel(marker.label(),marker.point(),marker.color(),cam,w,h,pixelScale,ctx);
    }
    private static void drawWorldLabel(String label,double[] point,Color color,StageVizCamera cam,int w,int h,double pixelScale,Ctx ctx) {
        if(label==null || label.isEmpty())return;
        double[] p=StageVizMath.project(cam,(double)w/h,point);
        if(p[2]>0)ctx.labels.draw(label,(int)Math.round(13*pixelScale),true,w,h,(p[0]+1)*w/2,(p[1]+1)*h/2+12*pixelScale,color);
    }

    private static void drawGizmo(GL2 gl, StageVizCamera cam, Ctx ctx) {
        double[] o = ctx.gizmoOrigin;
        double len = StageVizMath.gizmoLengthMm(cam, o);
        float[][] col = {{0.95f, 0.25f, 0.25f}, {0.30f, 0.85f, 0.35f}, {0.30f, 0.50f, 0.98f}};
        for (int i = 0; i < 3; i++) {
            boolean hot = ctx.gizmoHot == i;
            float[] c = hot ? new float[]{1f, 0.9f, 0.2f} : col[i];
            double[] a = AXES[i];
            gl.glLineWidth(hot ? 5f : 3.5f);
            gl.glColor4f(c[0], c[1], c[2], 1f);
            gl.glBegin(GL.GL_LINES);
            gl.glVertex3d(o[0], o[1], o[2]);
            gl.glVertex3d(o[0] + a[0] * len, o[1] + a[1] * len, o[2] + a[2] * len);
            gl.glEnd();
            // наконечник: конус из 12 граней
            double[] helper = i == H_Y ? new double[]{1, 0, 0} : new double[]{0, 1, 0};
            double[] u = {a[1] * helper[2] - a[2] * helper[1], a[2] * helper[0] - a[0] * helper[2],
                    a[0] * helper[1] - a[1] * helper[0]};
            double[] v = {a[1] * u[2] - a[2] * u[1], a[2] * u[0] - a[0] * u[2], a[0] * u[1] - a[1] * u[0]};
            double r = len * 0.06;
            double bx = o[0] + a[0] * len * 0.8;
            double by = o[1] + a[1] * len * 0.8;
            double bz = o[2] + a[2] * len * 0.8;
            gl.glBegin(GL2.GL_TRIANGLE_FAN);
            gl.glVertex3d(o[0] + a[0] * len * 1.08, o[1] + a[1] * len * 1.08, o[2] + a[2] * len * 1.08);
            for (int k = 0; k <= 12; k++) {
                double t = 2 * Math.PI * k / 12;
                gl.glVertex3d(bx + r * (u[0] * Math.cos(t) + v[0] * Math.sin(t)),
                        by + r * (u[1] * Math.cos(t) + v[1] * Math.sin(t)),
                        bz + r * (u[2] * Math.cos(t) + v[2] * Math.sin(t)));
            }
            gl.glEnd();
        }
        boolean hotRing = ctx.gizmoHot == H_RING;
        gl.glLineWidth(hotRing ? 5f : 3f);
        if (hotRing) {
            gl.glColor4f(1f, 0.9f, 0.2f, 1f);
        } else {
            gl.glColor4f(0.95f, 0.65f, 0.2f, 1f);
        }
        double rr = len * RING_RATIO;
        gl.glBegin(GL.GL_LINE_LOOP);
        for (int k = 0; k < RING_SEGMENTS; k++) {
            double t = 2 * Math.PI * k / RING_SEGMENTS;
            gl.glVertex3d(o[0] + rr * Math.cos(t), o[1], o[2] - rr * Math.sin(t));
        }
        gl.glEnd();
        gl.glLineWidth(1f);
    }

    /** Подъём призрака над плоскостью лицевых граней вдоль нормали, мм (фиксированный, не зависит от расстояния). */
    private static final double GHOST_LIFT_MM = 4;
    /** Рамка-предупреждение лежит ещё чуть ближе к зрителю, чем призрак, — без z-fighting между ними. */
    private static final double GHOST_FRAME_LIFT_MM = 8;

    /**
     * Призрак маски: только на участках {@link Item#maskOnMissingRectsMm} (контент маски на отсутствующих
     * кабинетах) — полупрозрачный квад с UV из номинальной сетки {@link Item#maskRectMm} и красная рамка-
     * предупреждение. Прозрачные пиксели текстуры маски (там, где контента нет) отсекаются альфа-тестом, иначе
     * чёрные зоны маски ложились бы тёмной плёнкой. Квад приподнят на {@value #GHOST_LIFT_MM} мм вдоль нормали
     * (а не polygonOffset, который зависит от расстояния) и не пишет глубину. Рисуется лишь со стороны лица
     * (сзади текстура была бы зеркальной); пустой список — ничего не рисуется.
     */
    private static void drawMaskGhost(GL2 gl, StageVizCamera cam, Item it, Ctx ctx) {
        if (it.maskOnMissingRectsMm.isEmpty() || it.maskRectMm == null || it.maskRectMm.length < 4
                || it.maskRectMm[2] <= 0 || it.maskRectMm[3] <= 0) {
            return;
        }
        double[] n = StageVizMath.screenNormal(it.placement);
        double[] mid = StageVizMath.center(corners(it));
        if ((cam.getXMm() - mid[0]) * n[0] + (cam.getYMm() - mid[1]) * n[1] + (cam.getZMm() - mid[2]) * n[2] < 0) {
            return;
        }
        double[] m = it.maskRectMm;
        Texture tex = ctx.tex.get(gl, it.screenId, true, it.maskTexture);
        TextureCoords tc = null;
        if (tex != null) {
            tc = tex.getImageTexCoords();
            tex.enable(gl);
            tex.bind(gl);
            gl.glTexEnvi(GL2.GL_TEXTURE_ENV, GL2.GL_TEXTURE_ENV_MODE, GL2.GL_MODULATE);
            gl.glEnable(GL2.GL_ALPHA_TEST);
            gl.glAlphaFunc(GL.GL_GREATER, 0.02f);
            gl.glColor4f(1, 1, 1, 0.3f);
            gl.glBegin(GL2.GL_QUADS);
            for (double[] r : it.maskOnMissingRectsMm) {
                if (r == null || r.length < 4 || r[2] <= 0 || r[3] <= 0) {
                    continue;
                }
                double[][] b = StageVizMath.rectBox(it.placement, it.widthMm, it.heightMm, r[0], r[1], r[2], r[3],
                        -GHOST_LIFT_MM);
                double u0 = (r[0] - m[0]) / m[2];
                double u1 = (r[0] + r[2] - m[0]) / m[2];
                double v0 = (r[1] - m[1]) / m[3];
                double v1 = (r[1] + r[3] - m[1]) / m[3];
                float s0 = tc.left() + (float) u0 * (tc.right() - tc.left());
                float s1 = tc.left() + (float) u1 * (tc.right() - tc.left());
                float t0 = tc.top() + (float) v0 * (tc.bottom() - tc.top());
                float t1 = tc.top() + (float) v1 * (tc.bottom() - tc.top());
                float[][] uv = {{s0, t1}, {s1, t1}, {s1, t0}, {s0, t0}};
                // Отрицательная глубина rectBox сдвигает «тыловые» точки (4..7) вперёд по нормали.
                for (int i = 0; i < 4; i++) {
                    gl.glTexCoord2f(uv[i][0], uv[i][1]);
                    gl.glVertex3d(b[i + 4][0], b[i + 4][1], b[i + 4][2]);
                }
            }
            gl.glEnd();
            gl.glDisable(GL2.GL_ALPHA_TEST);
            tex.disable(gl);
        }
        gl.glLineWidth(2f);
        gl.glColor4f(1f, 0.1f, 0.1f, 1f);
        for (double[] r : it.maskOnMissingRectsMm) {
            if (r == null || r.length < 4 || r[2] <= 0 || r[3] <= 0) {
                continue;
            }
            double[][] b = StageVizMath.rectBox(it.placement, it.widthMm, it.heightMm, r[0], r[1], r[2], r[3],
                    -GHOST_FRAME_LIFT_MM);
            gl.glBegin(GL2.GL_LINE_LOOP);
            for (int i = 4; i < 8; i++) {
                gl.glVertex3d(b[i][0], b[i][1], b[i][2]);
            }
            gl.glEnd();
        }
        gl.glLineWidth(1f);
    }

    /**
     * Подписи над экранами. Рисуются в экранных координатах (проекция центра верхнего края), поэтому всегда
     * лицом к камере и одного пиксельного размера на любом расстоянии; за камерой не рисуются.
     */
    private void drawLabels(GL2 gl, StageVizCamera cam, List<Item> its, int w, int h, double scale, Ctx ctx) {
        double[] mv = new double[16];
        double[] pr = new double[16];
        int[] vp = new int[4];
        gl.glGetDoublev(GL2.GL_MODELVIEW_MATRIX, mv, 0);
        gl.glGetDoublev(GL2.GL_PROJECTION_MATRIX, pr, 0);
        gl.glGetIntegerv(GL.GL_VIEWPORT, vp, 0);
        double[] fw = StageVizMath.forward(cam);
        double[] win = new double[3];
        int big = (int) Math.round(18 * scale);
        int small = (int) Math.round(13 * scale);
        for (Item it : its) {
            double[][] c = StageVizMath.screenCorners(it.placement, it.widthMm, it.heightMm);
            double tx =(c[2][0] + c[3][0]) / 2;
            double ty = c[2][1];
            double tz = (c[2][2] + c[3][2]) / 2;
            double depth = (tx - cam.getXMm()) * fw[0] + (ty - cam.getYMm()) * fw[1] + (tz - cam.getZMm()) * fw[2];
            if (depth < NEAR_MM || !ctx.glu.gluProject(tx, ty, tz, mv, 0, pr, 0, vp, 0, win, 0)) {
                continue;
            }
            if (win[0] < -w || win[0] > 2 * w || win[1] < -h || win[1] > 2 * h) {
                continue;
            }
            double y = win[1] + 8 * scale;
            boolean hasSub = it.subtitle != null && !it.subtitle.isEmpty();
            if (hasSub) {
                ctx.labels.draw(it.subtitle, small, false, w, h, win[0], y, new Color(190, 196, 206));
                y += small * 1.35;
            }
            if (it.name != null && !it.name.isEmpty()) {
                ctx.labels.draw(it.name, big, true, w, h, win[0], y, Color.WHITE);
            }
        }
    }

    private void drawJointAngles(GL2 gl,StageVizCamera cam,List<Item> its,int w,int h,double scale,Ctx ctx) {
        // The embedded preview can be short: keep angle labels readable instead of shrinking below 14 px.
        scale=Math.max(1,scale);
        List<java.awt.geom.Rectangle2D> occupied=new ArrayList<>();
        var ghosts=its.stream().filter(it->it.ghost).map(it->it.screenId.replaceFirst("^ghost:","")).collect(java.util.stream.Collectors.toSet());
        for(Item item:its){
            if(!item.ghost&&ghosts.contains(item.screenId))continue;
            double a=Math.toRadians(item.placement.getYawDeg()),cos=Math.cos(a),sin=Math.sin(a);
            for(var joint:item.jointAngles){
                double x=joint.x()-item.widthMm/2,z=joint.z();
                double[] point={item.placement.getXMm()+cos*x+sin*z,item.placement.getYMm()+item.heightMm-joint.y(),item.placement.getZMm()-sin*x+cos*z};
                double[] normal={cos*joint.normalX()+sin*joint.normalZ(),0,-sin*joint.normalX()+cos*joint.normalZ()};
                double[] p=StageVizMath.project(cam,(double)w/h,point);
                double[] q=StageVizMath.project(cam,(double)w/h,new double[]{point[0]+normal[0]*150,point[1],point[2]+normal[2]*150});
                if(p==null||q==null||p[2]<NEAR_MM)continue;
                double px=(p[0]+1)*w/2,py=(p[1]+1)*h/2;
                if(px<0||px>w||py<0||py>h)continue;
                double dx=(q[0]-p[0])*w,dy=(q[1]-p[1])*h,len=Math.hypot(dx,dy);
                if(len<.1){dx=0;dy=1;len=1;}dx/=len;dy/=len;
                String text=ScreenPathPlan.angleLabel(joint.angleDeg());int size=(int)Math.round(14*scale);
                double bw=(text.length()*8+10)*scale,bh=20*scale,cx=px,cy=py;
                java.awt.geom.Rectangle2D box=null;
                for(int lane=0;lane<8;lane++){
                    double offset=(24+lane*20)*scale;cx=Math.max(bw/2,Math.min(w-bw/2,px+dx*offset));cy=Math.max(bh/2,Math.min(h-bh/2,py+dy*offset));
                    box=new java.awt.geom.Rectangle2D.Double(cx-bw/2,cy-bh/2,bw,bh);boolean collision=false;
                    for(var previous:occupied)if(previous.intersects(box)){collision=true;break;}
                    if(!collision)break;
                }
                occupied.add(box);
                gl.glMatrixMode(GL2.GL_PROJECTION);gl.glPushMatrix();gl.glLoadIdentity();gl.glOrtho(0,w,0,h,-1,1);
                gl.glMatrixMode(GL2.GL_MODELVIEW);gl.glPushMatrix();gl.glLoadIdentity();
                gl.glColor4f(.55f,.65f,.75f,.85f);gl.glLineWidth(1);gl.glBegin(GL2.GL_LINES);gl.glVertex2d(px,py);gl.glVertex2d(cx,cy);gl.glEnd();
                gl.glColor4f(.05f,.06f,.08f,.93f);gl.glBegin(GL2.GL_QUADS);
                gl.glVertex2d(box.getMinX(),box.getMinY());gl.glVertex2d(box.getMaxX(),box.getMinY());gl.glVertex2d(box.getMaxX(),box.getMaxY());gl.glVertex2d(box.getMinX(),box.getMaxY());gl.glEnd();
                gl.glPopMatrix();gl.glMatrixMode(GL2.GL_PROJECTION);gl.glPopMatrix();gl.glMatrixMode(GL2.GL_MODELVIEW);
                ctx.labels.draw(text,size,true,w,h,cx,cy-size*.35,new Color(220,235,250));
            }
        }
    }

    /** Слушатель живой панели: текстуры и шрифты привязаны к её контексту и освобождаются в dispose. */
    private final class LiveRenderer implements GLEventListener {
        private Ctx ctx;

        @Override
        public void init(GLAutoDrawable d) {
            GL2 g = d.getGL().getGL2();
            ctx = new Ctx(GLProfile.get(GLProfile.GL2), true, null);
            ctx.tex.init(g);
        }

        @Override
        public void dispose(GLAutoDrawable d) {
            if (ctx != null) {
                ctx.tex.clear(d.getGL().getGL2());
                ctx.labels.dispose();
                ctx = null;
            }
        }

        @Override
        public void reshape(GLAutoDrawable d, int x, int y, int width, int height) {
        }

        @Override
        public void display(GLAutoDrawable d) {
            if (ctx == null) {
                return;
            }
            GL2 g = d.getGL().getGL2();
            if (invalidateAll) {
                invalidateAll = false;
                staleScreens.clear();
                ctx.tex.clear(g);
            }
            for (Iterator<String> i = staleScreens.iterator(); i.hasNext(); ) {
                ctx.tex.remove(g, i.next());
                i.remove();
            }
            int w = Math.max(1, d.getSurfaceWidth());
            int h = Math.max(1, d.getSurfaceHeight());
            ctx.selectedId = selectedId;
            ctx.selectedIds = Set.copyOf(selectedIds);
            ctx.gizmoOrigin = gizmoOn() ? gizmoOrigin() : null;
            ctx.gizmoHot = gizmoActive != H_NONE ? gizmoActive : gizmoHot;
            drawScene(g, camera.copy(), (double) w / h, w, h, ctx);
        }
    }

    // ---- рендер в файл ----

    /**
     * Нарисовать сцену из камеры {@code cam} в картинку {@code widthPx × heightPx} (RGB). Отдельный offscreen
     * контекст (FBO, MSAA 4x, если видеокарта даёт; иначе без сглаживания) — состояние живой панели не
     * затрагивается; текстуры загружаются заново и освобождаются сразу после кадра. Блокирует вызывающий поток
     * на время рендера. Выбор и подсказка в картинку не попадают, подписи — по флагу раскладки.
     *
     * <p><b>Не проверено вживую на реальном GL</b>: чтение MSAA-FBO опирается на то, что после {@code display()}
     * автоподмена буферов уже разрешила (resolve) мультисэмплы в читаемый буфер.
     *
     * @throws IllegalStateException GL недоступен, размер больше лимита видеокарты или рендер не удался
     */
    /** Render immutable snapshot data in a private offscreen GL context. Does not construct a native window. */
    public static BufferedImage renderDetached(StageVizLayout layout, List<Item> items, StageVizCamera camera, int width, int height) {
        return renderDetached(layout, items, List.of(), camera, width, height);
    }

    public static BufferedImage renderDetached(StageVizLayout layout, List<Item> items, List<WorldMesh> meshes,
            StageVizCamera camera, int width, int height) {
        StageViz3DPanel renderer = new StageViz3DPanel(null, true);
        renderer.layout = layout;
        renderer.items = List.copyOf(items);
        renderer.worldMeshes = List.copyOf(meshes);
        return renderer.renderOffscreen(camera, width, height);
    }

    public BufferedImage renderImage(StageVizCamera cam, int widthPx, int heightPx) {
        if (!isAvailable()) {
            throw new IllegalStateException(UiText.get("sceneMediaUi", "viewer.unavailable"));
        }
        return renderOffscreen(cam, widthPx, heightPx);
    }

    private BufferedImage renderOffscreen(StageVizCamera cam, int widthPx, int heightPx) {
        if (cam == null || widthPx < 1 || heightPx < 1) {
            throw new IllegalArgumentException(UiText.get("sceneMediaUi", "viewer.invalidFrame"));
        }
        GLProfile profile = GLProfile.get(GLProfile.GL2);
        GLOffscreenAutoDrawable d = null;
        try {
            try {
                d = createOffscreen(profile, widthPx, heightPx, true);
            } catch (RuntimeException msaaFailed) {
                d = createOffscreen(profile, widthPx, heightPx, false);
            }
            OffscreenListener l = new OffscreenListener(profile, cam.copy(), widthPx, heightPx);
            d.addGLEventListener(l);
            d.display();
            if (l.error != null) {
                throw new IllegalStateException(l.error);
            }
            BufferedImage[] out = new BufferedImage[1];
            d.invoke(true, drawable -> {
                GL2 g = drawable.getGL().getGL2();
                AWTGLReadBufferUtil util = new AWTGLReadBufferUtil(profile, false);
                out[0] = util.readPixelsToBufferedImage(g, true);
                util.dispose(g);
                return true;
            });
            if (out[0] == null) {
                throw new IllegalStateException(UiText.get("sceneMediaUi", "viewer.readFailed"));
            }
            BufferedImage rgb = new BufferedImage(widthPx, heightPx, BufferedImage.TYPE_INT_RGB);
            Graphics2D g2 = rgb.createGraphics();
            g2.drawImage(out[0], 0, 0, widthPx, heightPx, null);
            g2.dispose();
            return rgb;
        } catch (IllegalStateException e) {
            throw e;
        } catch (RuntimeException e) {
            throw new IllegalStateException(UiText.get("sceneMediaUi", "viewer.renderFailed", widthPx, heightPx, e.getMessage()), e);
        } finally {
            if (d != null) {
                d.destroy();
            }
        }
    }

    private static GLOffscreenAutoDrawable createOffscreen(GLProfile profile, int w, int h, boolean msaa) {
        GLCapabilities caps = new GLCapabilities(profile);
        caps.setDepthBits(24);
        caps.setOnscreen(false);
        caps.setFBO(true);
        if (msaa) {
            caps.setSampleBuffers(true);
            caps.setNumSamples(4);
        }
        return GLDrawableFactory.getFactory(profile).createOffscreenAutoDrawable(null, caps, null, w, h);
    }

    /** Слушатель offscreen-рендера: проверяет лимит, рисует один кадр, освобождает ресурсы в dispose. */
    private final class OffscreenListener implements GLEventListener {
        private final GLProfile profile;
        private final StageVizCamera cam;
        private final int w;
        private final int h;
        private Ctx ctx;
        String error;

        OffscreenListener(GLProfile profile, StageVizCamera cam, int w, int h) {
            this.profile = profile;
            this.cam = cam;
            this.w = w;
            this.h = h;
        }

        @Override
        public void init(GLAutoDrawable d) {
            GL2 g = d.getGL().getGL2();
            int[] v = new int[1];
            g.glGetIntegerv(GL2.GL_MAX_RENDERBUFFER_SIZE, v, 0);
            int[] vp = new int[2];
            g.glGetIntegerv(GL2.GL_MAX_VIEWPORT_DIMS, vp, 0);
            int limit = Math.min(v[0] > 0 ? v[0] : Integer.MAX_VALUE, vp[0] > 0 ? vp[0] : Integer.MAX_VALUE);
            if (w > limit || h > limit) {
                error = UiText.get("sceneMediaUi", "viewer.frameTooLarge", w, h, limit);
                return;
            }
            ctx = new Ctx(profile, false, null);
            ctx.tex.init(g);
        }

        @Override
        public void dispose(GLAutoDrawable d) {
            if (ctx != null) {
                ctx.tex.clear(d.getGL().getGL2());
                ctx.labels.dispose();
                ctx = null;
            }
        }

        @Override
        public void reshape(GLAutoDrawable d, int x, int y, int width, int height) {
        }

        @Override
        public void display(GLAutoDrawable d) {
            if (ctx != null) {
                drawScene(d.getGL().getGL2(), cam, (double) w / h, w, h, ctx);
            }
        }
    }
}
