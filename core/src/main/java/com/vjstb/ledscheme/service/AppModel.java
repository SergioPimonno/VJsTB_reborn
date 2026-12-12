package com.vjstb.ledscheme.service;

import static com.vjstb.ledscheme.i18n.ModelMessages.modelMessage;

import com.vjstb.ledscheme.i18n.UiText;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.vjstb.ledscheme.model.CabinetInstance;
import com.vjstb.ledscheme.model.CabinetType;
import com.vjstb.ledscheme.model.CableLengthProfile;
import com.vjstb.ledscheme.model.CaseType;
import com.vjstb.ledscheme.model.PowerSupplyType;
import com.vjstb.ledscheme.model.ReceiverCardType;
import com.vjstb.ledscheme.model.RoomEquipmentType;
import com.vjstb.ledscheme.model.RoomFurnitureType;
import com.vjstb.ledscheme.model.HoistType;
import com.vjstb.ledscheme.model.StructureFrameType;
import com.vjstb.ledscheme.model.StructureCupRemoval;
import com.vjstb.ledscheme.model.StructureFrameCell;
import com.vjstb.ledscheme.model.StructureTowerPlacement;
import com.vjstb.ledscheme.model.StructureTowerWidth;
import com.vjstb.ledscheme.model.TrussProfile;
import com.vjstb.ledscheme.model.VehicleType;
import com.vjstb.ledscheme.model.CableType;
import com.vjstb.ledscheme.model.CanvasPlacement;
import com.vjstb.ledscheme.model.CardPort;
import com.vjstb.ledscheme.model.ContentCanvas;
import com.vjstb.ledscheme.model.ControllerInstance;
import com.vjstb.ledscheme.model.ControllerType;
import com.vjstb.ledscheme.model.EdgeRouteMode;
import com.vjstb.ledscheme.model.EquipmentPreset;
import com.vjstb.ledscheme.model.EquipmentSeries;
import com.vjstb.ledscheme.model.InterfaceRole;
import com.vjstb.ledscheme.model.InterfaceType;
import com.vjstb.ledscheme.model.ContentSection;
import com.vjstb.ledscheme.model.Scenario;
import com.vjstb.ledscheme.model.Library;
import com.vjstb.ledscheme.model.LibraryBundle;
import com.vjstb.ledscheme.model.MaskColorPreset;
import com.vjstb.ledscheme.model.NetworkDeviceType;
import com.vjstb.ledscheme.model.NetworkManagerPlan;
import com.vjstb.ledscheme.model.NodeOrientation;
import com.vjstb.ledscheme.model.NodeSide;
import com.vjstb.ledscheme.model.PortDirection;
import com.vjstb.ledscheme.model.PortPlacement;
import com.vjstb.ledscheme.model.OpticalRoute;
import com.vjstb.ledscheme.model.PowerChain;
import com.vjstb.ledscheme.model.PowerConnectorPreset;
import com.vjstb.ledscheme.model.Project;
import com.vjstb.ledscheme.model.ProjectorInstance;
import com.vjstb.ledscheme.model.Scene;
import com.vjstb.ledscheme.model.VehicleLoadPlan;
import com.vjstb.ledscheme.model.Screen;
import com.vjstb.ledscheme.model.ScreenDefaults;
import com.vjstb.ledscheme.model.SchemaCard;
import com.vjstb.ledscheme.model.SchemaEdge;
import com.vjstb.ledscheme.model.SchemaMode;
import com.vjstb.ledscheme.model.SchemaNode;
import com.vjstb.ledscheme.model.SchemaNodeType;
import com.vjstb.ledscheme.model.SchemaSheet;
import com.vjstb.ledscheme.model.SignalPortMapping;
import com.vjstb.ledscheme.model.SignalCardMapping;
import com.vjstb.ledscheme.model.ScreenCurveType;
import com.vjstb.ledscheme.model.ScreenGroup;
import com.vjstb.ledscheme.model.ScreenMountType;
import com.vjstb.ledscheme.model.ScreenTagColor;
import com.vjstb.ledscheme.model.SignalChain;
import com.vjstb.ledscheme.model.Workspace;
import com.vjstb.ledscheme.store.LibraryStore;
import com.vjstb.ledscheme.store.WorkspaceStore;
import com.vjstb.ledscheme.service.room.RoomRefMigration;
import com.vjstb.ledscheme.sync.LibrarySyncClient;
import java.io.File;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;

/**
 * Центральное состояние приложения и все операции над данными. Держит рабочее
 * пространство, текущий выбор (проект/сцена/экран), режим схемы, стек «отменить»,
 * автосохранение и оповещение UI об изменениях.
 */
public class AppModel {

    /** Геометрические команды для выделения блоков общей схемы. */
    public enum SchemaNodeAlignment {
        LEFT, CENTER_HORIZONTAL, RIGHT, TOP, CENTER_VERTICAL, BOTTOM, DISTRIBUTE_HORIZONTAL, DISTRIBUTE_VERTICAL
    }

    public interface Listener {
        void onModelChanged();
    }

    private static final int UNDO_LIMIT = 200;

    private final WorkspaceStore store;
    private final LibraryStore libraryStore;
    private Workspace workspace;

    private Project currentProject;
    private Scene currentScene;
    private Screen currentScreen;

    private int activePhase = 1;

    /** Текущий лист общей схемы по режиму (id {@link SchemaSheet}) — transient, не
     *  сохраняется (запрос 2026-09-30, несколько схем на сцену). Нет записи или лист
     *  исчез — текущим считается первый лист режима (см. {@link #currentSchemaSheet}). */
    private final Map<SchemaMode, String> currentSchemaSheetIds = new java.util.EnumMap<>(SchemaMode.class);
    /** Лист, в который ВРЕМЕННО пишут добавления узлов вместо текущего — только на
     *  время {@link #autoPopulateSchema} (решение D2: автозаполнение — только в
     *  ПЕРВЫЙ лист режима, независимо от того, какой лист открыт). */
    private String schemaSheetOverrideId;

    /** Снимок для «отменить»: состояние текущего экрана (null, если на момент записи
     *  экран не был выбран — например, правка велась на этапе «Генерация масок», где
     *  выбор экрана не требуется) + цепочки, канвасы И общая схема площадки (узлы +
     *  связи) сцены на тот момент. Всё это хранится на уровне сцены, а не экрана (см.
     *  Task #78 про цепочки/канвасы), поэтому снимок ОДНОГО экрана (как было раньше)
     *  не покрывает их отмену — нужен отдельный снимок списков сцены.
     *
     * <p>Баг-репорт: "удаление блока не отменяется через ctrl+Z" — узлы/связи общей
     * схемы ({@code schemaNodesSnapshot}/{@code schemaEdgesSnapshot}) добавлены
     * позже цепочек/канвасов и раньше сюда не попадали вовсе (см. старый комментарий
     * у {@code schemaNodesForCurrentScene}: "схема... не проходит через pushUndo()" —
     * рассуждение было верным на момент, когда сам {@code pushUndo} снимал только
     * ОДИН экран, но устарело, как только он расширился до снимка ВСЕЙ сцены ради
     * цепочек/канвасов — с тех пор ничто технически не мешало добавить сюда и схему,
     * просто не сделали). {@code actionLabel} — человекочитаемое описание для
     *  будущего UI истории действий (по образцу лога команд grandMA) — пока не
     *  проставляется на всех местах вызова, только там, где уже осмысленно (маски).
     *
     *  <p>СТРУКТУРНЫЙ снимок ({@code screensSnapshot != null}: удаление/дублирование/
     *  вставка/группировка/перенос экранов, дерево навигации «Сетапа») дополнительно
     *  хранит список экранов сцены (ссылки на сами объекты — удалённый экран
     *  возвращается целиком, вместе с контроллерами), копии групп и группу/метку
     *  каждого экрана; {@code screenSnapshot} у него всегда {@code null} (снимок
     *  ОДНОГО экрана к структурной правке не относится). В отличие от снимков правок
     *  экрана такие записи переживают смену выбранного экрана — иначе после
     *  Ctrl+D (новый экран сразу выбирается) отменять было бы нечего, см. {@link
     *  #selectScreen}.
     *
     *  <p>{@code schemaSheetsSnapshot} — копии листов общей схемы (запрос 2026-09-30,
     *  несколько схем на сцену): добавление/удаление/переименование/перемещение листа
     *  отменяется тем же Ctrl+Z, что и правки узлов, а удалённый лист возвращается
     *  вместе со своими узлами/связями (они в {@code schemaNodesSnapshot}/{@code
     *  schemaEdgesSnapshot}). */
    /* screenId — id экрана, чьим снимком является screenSnapshot (null у структурных записей). Отмена восстанавливает именно
     * этот экран, а не тот, что выбран к моменту Ctrl+Z: поэтому смена выбранного экрана (в том числе клик между двумя
     * панелями одного этапа) историю не стирает. Стек живёт только в памяти и в проект не пишется. */
    private record UndoEntry(Screen screenSnapshot, List<PowerChain> powerChainsSnapshot,
                              List<SignalChain> signalChainsSnapshot, List<ContentCanvas> canvasesSnapshot,
                              List<SchemaNode> schemaNodesSnapshot, List<SchemaEdge> schemaEdgesSnapshot,
                              List<SchemaSheet> schemaSheetsSnapshot,
                              String actionLabel, List<Screen> screensSnapshot, List<ScreenGroup> groupsSnapshot,
                              java.util.Map<Screen, ScreenMeta> screenMetaSnapshot,
                              java.util.Map<Screen, MaskProps> maskPropsSnapshot,
                              java.util.Map<Screen, Object[]> structurePoseSnapshot,
                              java.util.Map<Screen, Screen> extraScreensSnapshot,
                              List<com.vjstb.ledscheme.model.ProjectionSurface> surfacesSnapshot,
                              java.util.Map<com.vjstb.ledscheme.model.StageVizLayout,
                                      List<com.vjstb.ledscheme.model.StageVizPlacement>> stageVizPlacementsSnapshot,
                              List<com.vjstb.ledscheme.model.ContentLayer> contentLayersSnapshot,
                              List<com.vjstb.ledscheme.model.SurfaceGroup> surfaceGroupsSnapshot,
                              List<com.vjstb.ledscheme.model.ContentMapping> contentMappingsSnapshot,
                              java.util.Map<Screen, List<ControllerInstance>> controllersSnapshot,
                              com.vjstb.ledscheme.service.stageviz.StageVizState stageVizState,
                              String screenId, com.vjstb.ledscheme.model.MontageDocument montageDocument,
                              List<com.vjstb.ledscheme.model.FreeStructure.Assembly> freeStructures) {
    }

    /** Свойства маски экрана на момент снимка отмены (2026-09-30: пресет/своя пара цветов и
     *  экран-«сетка»). Снимаются по ВСЕМ экранам сцены, а не только по текущему, как
     *  {@code screenSnapshot}, — таблица гридов на этапе «Генерация масок» правит маски
     *  любого экрана, не обязательно выбранного, и иначе такая правка не откатывалась бы. */
    private record MaskProps(MaskColorPreset background, Integer colorA, Integer colorB,
                              boolean mesh, int heightMultiplier) {
        static MaskProps of(Screen s) {
            return new MaskProps(s.getBackground(), s.getMaskColorA(), s.getMaskColorB(),
                    s.isMaskMesh(), s.getMaskHeightMultiplier());
        }

        void applyTo(Screen s) {
            s.setBackground(background);
            s.setMaskColorA(colorA);
            s.setMaskColorB(colorB);
            s.setMaskMesh(mesh);
            s.setMaskHeightMultiplier(heightMultiplier);
        }
    }

    /** Принадлежность экрана группе и цветная метка на момент структурного снимка. */
    private record ScreenMeta(String groupId, ScreenTagColor tagColor) {
    }

    private final Deque<UndoEntry> undoStack = new ArrayDeque<>();
    private final Deque<UndoEntry> redoStack = new ArrayDeque<>();
    private boolean historyTraversal;
    private final List<Listener> listeners = new ArrayList<>();
    /** Planner commits need revision/UI updates without rebuilding every application stage. EDT only. */
    private final List<Listener> layoutListeners = new ArrayList<>();
    private int networkDialogsOpen;
    private final List<java.util.function.BooleanSupplier> networkEditGuards = new ArrayList<>();

    /** EDT only: nested modal dialogs and live canvas gestures keep references to editable plan objects. */
    public Runnable holdNetworkEditor() {
        networkDialogsOpen++;
        boolean[] released={false};
        return ()->{if(!released[0]){released[0]=true;networkDialogsOpen--;}};
    }
    public Runnable watchNetworkEditor(java.util.function.BooleanSupplier busy) {
        networkEditGuards.add(busy);
        return ()->networkEditGuards.remove(busy);
    }
    public boolean isNetworkEditorBusy() {
        return networkDialogsOpen>0 || networkEditGuards.stream().anyMatch(java.util.function.BooleanSupplier::getAsBoolean);
    }

    private int vehicleEditorsOpen;

    /** Transport dialogs keep independent working copies. API writes must not race their later saves.
     * EDT only. The returned idempotent release belongs to one visible dialog, including hide/dispose. */
    public Runnable holdVehicleEditor() {
        vehicleEditorsOpen++;
        boolean[] released = {false};
        return () -> { if (!released[0]) { released[0] = true; vehicleEditorsOpen--; } };
    }

    public boolean isVehicleEditorOpen() { return vehicleEditorsOpen > 0; }
    private final Map<com.vjstb.ledscheme.model.ControlRoomLayout, com.vjstb.ledscheme.service.room.RoomHistory>
            roomHistories = new java.util.WeakHashMap<>();

    public AppModel(WorkspaceStore store) {
        this.store = store;
        this.libraryStore = new LibraryStore(new File(store.getWorkspaceFile().getParentFile(), "library.json"));
        this.workspace = store.load();
        this.workspace.setLibrary(libraryStore.loadOrMigrate(store.getWorkspaceFile()));
        seedDefaultInterfaceTypesIfEmpty();
        for (Project project : workspace.getProjects()) {
            seedScreenMaskColorsFromLegacyPlacements(project);
            ensureSchemaSheets(project);
            pruneUnknownChainUnits(project);
        }
        normalizeStructureCells(workspace.getProjects());
    }

    private AppModel(Workspace detached, Project project, Scene scene) {
        this.store = null;
        this.libraryStore = null;
        this.workspace = detached;
        this.currentProject = project;
        this.currentScene = scene;
    }

    private boolean transientStructureDraft;

    /** Editable, undoable template context without any project or library storage side effects. */
    public AppModel createStructureTemplateDraft() {
        var mapper = new com.fasterxml.jackson.databind.ObjectMapper();
        Workspace detached = new Workspace();
        detached.setLibrary(mapper.convertValue(workspace.getLibrary(), com.vjstb.ledscheme.model.Library.class));
        Project project = new Project();
        Scene scene = new Scene();
        project.getScenes().add(scene);
        detached.getProjects().add(project);
        AppModel draft = new AppModel(detached, project, scene);
        draft.transientStructureDraft = true;
        return draft;
    }

    /** Detached scene + library for background rendering/export. Capture on the model thread, then use only
     * the returned instance in the worker. It has no storage or GUI listeners and cannot save over user files. */
    public AppModel snapshotForScene(Scene scene) {
        var mapper = new com.fasterxml.jackson.databind.ObjectMapper()
                .disable(com.fasterxml.jackson.databind.DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES);
        Workspace detached = new Workspace();
        detached.setLibrary(mapper.convertValue(workspace.getLibrary(), com.vjstb.ledscheme.model.Library.class));
        Project parent = workspace.getProjects().stream().filter(p -> p.getScenes().contains(scene)).findFirst()
                .orElseThrow(() -> new IllegalArgumentException("Scene is not in this workspace"));
        Project project = new Project();
        project.setId(parent.getId());
        project.setName(parent.getName());
        Scene copy = mapper.convertValue(scene, Scene.class);
        project.getScenes().add(copy);
        detached.getProjects().add(project);
        return new AppModel(detached, project, copy);
    }

    /** Evaluate library-only edits on an independent copy. No projects, listeners, undo or disk writes.
     * Import must reject changes requiring project reconciliation before committing this library. */
    public <T> T previewLibraryEdit(java.util.function.Function<AppModel,T> body) {
        var mapper = new com.fasterxml.jackson.databind.ObjectMapper()
                .disable(com.fasterxml.jackson.databind.DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES);
        Workspace detached = new Workspace();
        detached.setLibrary(mapper.convertValue(workspace.getLibrary(), com.vjstb.ledscheme.model.Library.class));
        AppModel shadow = new AppModel(detached, null, null);
        shadow.batchDepth = 1;
        return body.apply(shadow);
    }

    /** Commit a fully validated library-only import: durable atomic file replacement precedes visibility.
     * Project objects and scene selection/undo are untouched. No module/PSU reconciliation is allowed here. */
    public void commitLibraryImport(com.vjstb.ledscheme.model.Library prepared) {
        flushPendingSave();
        libraryStore.save(prepared);
        workspace.setLibrary(prepared);
        fireChanged();
    }

    /** Нормализация ячеек наземного конструктива при загрузке (запрос 2026-10-01): дубли
     *  одного ключа сводятся к одной записи по правилу {@link ScreenLogic#dedupeStructureCells}
     *  (видимая побеждает скрытую). Без undo и без сохранения — часть загрузки; на диск
     *  исправленный список попадёт со следующим сохранением. */
    private static void normalizeStructureCells(List<Project> projects) {
        for (Project project : projects) {
            if (project == null) {
                continue;
            }
            for (Scene scene : project.getScenes()) {
                for (Screen screen : scene.getScreens()) {
                    ScreenLogic.dedupeStructureCells(screen);
                }
            }
        }
    }

    /** Листы общей схемы у всех сцен проекта (запрос 2026-09-30, см. {@link
     *  SchemaSheetMigration}) — при загрузке и при появлении проекта в рабочем списке
     *  (импорт/архив/облако). Без undo и без сохранения, как {@link
     *  #seedScreenMaskColorsFromLegacyPlacements}: часть загрузки, а не действие. */
    private static void ensureSchemaSheets(Project project) {
        if (project == null) {
            return;
        }
        for (Scene scene : project.getScenes()) {
            SchemaSheetMigration.ensure(scene);
        }
    }

    /** Звенья цепочек, которым не соответствует ни кабинет, ни карта, ни блок экранов сцены, молча отбрасываются при
     *  загрузке (docs/receiver-cards/PLAN.md, 4.2): так проект, пересохранённый старым клиентом (тот карт и блоков не
     *  знает и теряет, а цепочки с их id остаются), открывается без битых звеньев. Без undo и без сохранения — часть
     *  загрузки; на диск исправленное попадёт со следующим сохранением. */
    private static void pruneUnknownChainUnits(Project project) {
        if (project == null) {
            return;
        }
        for (Scene scene : project.getScenes()) {
            ChainUnits.pruneUnknown(scene);
        }
    }

    /** Заполняет справочник видов интерфейса встроенными значениями при первом
     *  запуске (пустой список — и для только что созданного workspace, и для
     *  файла, сохранённого до появления этого справочника, т.к. Jackson просто
     *  оставляет для отсутствующего в JSON поля значение по умолчанию из
     *  инициализатора поля — пустой список). Дальше список полностью
     *  редактируемый (см. AdminDialog) — это лишь стартовые данные, а не
     *  зашитая жёстко таблица. */
    private void seedDefaultInterfaceTypesIfEmpty() {
        if (!workspace.getInterfaceTypes().isEmpty()) {
            return;
        }
        List<InterfaceType> defaults = new ArrayList<>();
        defaults.add(new InterfaceType("HDMI", List.of("1.4", "2.0", "2.1")));
        defaults.add(new InterfaceType("DisplayPort", List.of("1.2", "1.4", "2.0", "2.1")));
        defaults.add(new InterfaceType("SDI", List.of("SD-SDI", "HD-SDI", "3G-SDI", "6G-SDI", "12G-SDI", "24G-SDI")));
        defaults.add(new InterfaceType("DVI", List.of("DVI-D Single Link", "DVI-D Dual Link",
                "DVI-I Single Link", "DVI-I Dual Link")));
        defaults.add(new InterfaceType("Ethernet", List.of("Cat5e", "Cat6", "Cat6a", "Cat7", "Cat8")));
        defaults.add(new InterfaceType("USB-C", List.of("USB 3.2 Gen1", "USB 3.2 Gen2", "USB4", "USB4 v2")));
        defaults.add(new InterfaceType("Thunderbolt", List.of("3", "4", "5")));
        defaults.add(new InterfaceType("Fiber", List.of("Multimode OM3", "Multimode OM4", "Multimode OM5", "Singlemode OS2")));
        defaults.add(new InterfaceType("Genlock", List.of("Blackburst", "Tri-Level")));
        defaults.add(new InterfaceType("XLR", List.of()));
        defaults.add(new InterfaceType("BNC", List.of()));
        workspace.getInterfaceTypes().addAll(defaults);
        libraryDirty = true;
        persist();
    }

    // ---- listeners ----

    public void addListener(Listener l) {
        listeners.add(l);
    }

    public void addLayoutListener(Listener l) { layoutListeners.add(l); }
    public void removeLayoutListener(Listener l) { layoutListeners.remove(l); }

    /** The same per-layout undo/redo stack is used by the planner window and external engineering agents. */
    public com.vjstb.ledscheme.service.room.RoomHistory roomHistory(com.vjstb.ledscheme.model.ControlRoomLayout layout) {
        return roomHistories.computeIfAbsent(layout, ignored -> new com.vjstb.ledscheme.service.room.RoomHistory());
    }

    /** Отписка — для немодальных окон, создаваемых заново при каждом открытии (окно плана
     *  пола {@code ui.FloorPlanDialog}, 2026-10-01): без неё каждое открытие оставляло бы
     *  висящего слушателя. */
    public void removeListener(Listener l) {
        listeners.remove(l);
    }

    /** Own all listeners registered synchronously while constructing a disposable view (EDT only).
     * The returned handle does not affect subscriptions belonging to existing application panels. */
    public Runnable captureListeners(Runnable construct) {
        var before = new ArrayList<>(listeners);
        var layoutsBefore = new ArrayList<>(layoutListeners);
        try { construct.run(); }
        catch (RuntimeException | Error ex) {
            listeners.removeIf(l -> !before.contains(l));
            layoutListeners.removeIf(l -> !layoutsBefore.contains(l));
            throw ex;
        }
        var owned = new ArrayList<>(listeners); owned.removeAll(before);
        var ownedLayouts = new ArrayList<>(layoutListeners); ownedLayouts.removeAll(layoutsBefore);
        return () -> { listeners.removeAll(owned); layoutListeners.removeAll(ownedLayouts); };
    }

    // Rendering state only. Prefer a conservative invalidation on any new edit path.
    private long signalLegendRevision;

    public long signalLegendRevision() { return signalLegendRevision; }

    private void fireChanged() {
        fireChanged(true);
    }

    private void fireChanged(boolean invalidateLegend) {
        if (batchDepth > 0) return;
        if (invalidateLegend) signalLegendRevision++;
        // Копия — слушатель может отписаться (закрыть своё окно) прямо из оповещения.
        for (Listener l : new ArrayList<>(listeners)) {
            l.onModelChanged();
        }
    }

    private void persist() {
        if (transientStructureDraft) return;
        if (store == null) throw new IllegalStateException(modelMessage("model.renderReadOnly"));
        workspaceDirty = true;
        if (backgroundSaving && javax.swing.SwingUtilities.isEventDispatchThread()) {
            saveTimer().restart();
        } else {
            // CLI/import callers historically return only after durable persistence.
            capturePendingSave(false);
        }
    }

    /** Debounce snapshots on the model thread, then write their immutable bytes in one ordered queue. */
    private javax.swing.Timer layoutSaveTimer;
    private boolean workspaceDirty;
    private boolean libraryDirty;
    private boolean backgroundSaving;

    /** The GUI opts into debounced writes; standalone model/CLI calls retain their durable return contract. */
    public void enableBackgroundSaving() { backgroundSaving = true; }
    private volatile RuntimeException saveFailure;
    private java.util.function.Consumer<RuntimeException> saveErrorHandler = ex -> { };
    private final com.vjstb.ledscheme.store.PendingSaveQueue saveQueue =
            new com.vjstb.ledscheme.store.PendingSaveQueue(this::reportSaveFailure);

    public void setSaveErrorHandler(java.util.function.Consumer<RuntimeException> handler) {
        saveErrorHandler = java.util.Objects.requireNonNull(handler);
    }

    private void reportSaveFailure(RuntimeException ex) {
        saveFailure = ex;
        javax.swing.SwingUtilities.invokeLater(() -> saveErrorHandler.accept(ex));
    }

    private javax.swing.Timer saveTimer() {
        if (layoutSaveTimer == null) {
            layoutSaveTimer = new javax.swing.Timer(250, e -> {
                try { capturePendingSave(true); } catch (RuntimeException ex) { reportSaveFailure(ex); }
            });
            layoutSaveTimer.setRepeats(false);
        }
        return layoutSaveTimer;
    }

    private void capturePendingSave(boolean background) {
        if (layoutSaveTimer != null) layoutSaveTimer.stop();
        // Serialize both before clearing dirty flags: serialization failures must remain retryable.
        byte[] project = workspaceDirty ? store.serialize(workspace) : null;
        byte[] library = libraryDirty ? libraryStore.serialize(workspace.getLibrary()) : null;
        if (background) {
            if (project != null) saveQueue.submit("workspace", () -> store.writeBytes(project));
            if (library != null) saveQueue.submit("library", () -> libraryStore.writeBytes(library));
        } else {
            saveQueue.flush();
            if (project != null) store.writeBytes(project);
            if (library != null) libraryStore.writeBytes(library);
        }
        workspaceDirty = false;
        libraryDirty = false;
    }

    private void libraryChanged() {
        sceneGeometryCache.clear();
        libraryDirty = true;
        changed();
    }

    private void changed() {
        changed(true);
    }

    /** Layout and style changes still save and notify all listeners, without reinterpreting ports. */
    private void schemaAppearanceChanged() {
        changed(false);
    }

    private void changed(boolean invalidateLegend) {
        if (!historyTraversal) redoStack.clear();
        if (batchDepth > 0) {
            return; // внутри runBatch: одно сохранение и одно оповещение — на выходе из пакета
        }
        var space = SceneSpace.active(currentScene);
        if (space != null) SceneSpace.captureAttachments(space, currentScene.getScreens());
        persist();
        fireChanged(invalidateLegend);
    }

    /** Глубина вложенности {@link #runBatch}; пока больше нуля, {@link #pushUndo} и {@link #changed} ничего не делают. */
    private int batchDepth;

    /** Выполняет {@code body} как ОДНУ правку: одна запись отмены (снимок до начала), одно сохранение проекта и одно
     *  оповещение слушателей в конце — вместо записи на КАЖДУЮ мелкую операцию внутри. Нужно массовым действиям
     *  (импорт схемы из файла создаёт десятки узлов и связей; без пакета это десятки снимков сцены и записей
     *  многомегабайтного проекта на диск). Вложенные вызовы допустимы. Ошибка внутри пакета оставляет сделанное до неё
     *  (его можно откатить одним Ctrl+Z) и всё равно сохраняет/оповещает. */
    public <T> T runBatch(String undoLabel, java.util.function.Supplier<T> body) {
        if (batchDepth == 0) {
            pushUndo(undoLabel);
        }
        batchDepth++;
        try {
            return body.get();
        } finally {
            batchDepth--;
            if (batchDepth == 0) {
                changed();
            }
        }
    }

    /** An API scene edit is atomic, including failures after the undo history reaches its limit.
     * Keep the actual snapshot and the previous history rather than comparing stack depths (a full stack
     * has the same depth after pushing). The temporary screen selection is never exposed to UI listeners. */
    public <T> T runAtomicBatch(String label, boolean structural, List<Screen> screens, Runnable prepare,
                               java.util.function.Supplier<T> body) {
        if (batchDepth != 0 || currentScene == null) {
            throw new IllegalStateException(modelMessage("model.atomicScene"));
        }
        var history = new java.util.ArrayDeque<>(undoStack);
        Screen selected = currentScreen;
        undoExtraScreens = screens == null || screens.isEmpty() ? null : new ArrayList<>(screens);
        pushUndo(label, structural);
        UndoEntry checkpoint = undoStack.peek();
        batchDepth++;
        try {
            if (prepare != null) prepare.run();
            return body.get();
        } catch (RuntimeException | Error e) {
            restore(checkpoint);
            undoStack.clear(); redoStack.clear();
            undoStack.addAll(history);
            throw e;
        } finally {
            currentScreen = selected != null && currentScene.getScreens().contains(selected) ? selected : null;
            // A nested editor command may prepare its own extra-screen snapshot while pushUndo is suppressed.
            // The atomic batch already owns its checkpoint; do not leak that pending list into the next UI action.
            undoExtraScreens = null;
            batchDepth--;
            changed();
        }
    }

    /** One atomic full 3D layout edit, including layout lifecycle/cameras. The flag cannot leak to another UI undo. */
    public <T> T runAtomicStageVizBatch(String label, java.util.function.Supplier<T> body) {
        boolean previous = captureFullStageVizUndo;
        captureFullStageVizUndo = true;
        try {
            return runAtomicBatch(label, false, List.of(), null, body);
        } finally {
            captureFullStageVizUndo = previous;
        }
    }

    // ---- раскладки пультовой (Планер пультовой, docs/control-room-planner/PLAN.md) ----

    /** Раскладки текущей сцены (у каждой сцены свой список); без сцены — пустой список. */
    public List<com.vjstb.ledscheme.model.ControlRoomLayout> controlRoomLayouts() {
        return currentScene != null ? currentScene.getControlRoomLayouts() : List.of();
    }

    public com.vjstb.ledscheme.model.ControlRoomLayout addControlRoomLayout(String name) {
        requireSceneForLayouts();
        com.vjstb.ledscheme.model.ControlRoomLayout l =
                com.vjstb.ledscheme.service.room.RoomLayouts.create(currentScene, name);
        changed();
        return l;
    }

    public void renameControlRoomLayout(com.vjstb.ledscheme.model.ControlRoomLayout layout, String name) {
        requireSceneForLayouts();
        com.vjstb.ledscheme.service.room.RoomLayouts.rename(currentScene, layout, name);
        changed();
    }

    public com.vjstb.ledscheme.model.ControlRoomLayout duplicateControlRoomLayout(
            com.vjstb.ledscheme.model.ControlRoomLayout layout) {
        requireSceneForLayouts();
        com.vjstb.ledscheme.model.ControlRoomLayout copy =
                com.vjstb.ledscheme.service.room.RoomLayouts.duplicate(currentScene, layout);
        changed();
        return copy;
    }

    public void deleteControlRoomLayout(com.vjstb.ledscheme.model.ControlRoomLayout layout) {
        requireSceneForLayouts();
        com.vjstb.ledscheme.service.room.RoomLayouts.delete(currentScene, layout);
        changed();
    }

    // ---- раскладки 3D-сцены (этап «3D-сцена», docs/next-version/3D_VISUALIZER.md) ----

    /** Раскладки 3D-сцены текущей сцены; без сцены — пустой список. */
    public List<com.vjstb.ledscheme.model.StageVizLayout> stageVizLayouts() {
        return currentScene != null ? currentScene.getStageVizLayouts() : List.of();
    }

    /** Upgrade only on entering an editor. Read-only API/export never migrates or saves a project. */
    public com.vjstb.ledscheme.model.StageVizLayout ensureSceneSpace() {
        String oldId = currentScene == null ? null : currentScene.getActiveStageVizLayoutId();
        var before = SceneSpace.active(currentScene);
        int count = before == null ? 0 : before.getPlacements().size();
        var layout = SceneSpace.ensure(currentScene, this::typeOf, workspace);
        if (layout != null && (!java.util.Objects.equals(oldId, layout.getId()) || count != layout.getPlacements().size()))
            controlRoomLayoutEdited();
        return layout;
    }

    public com.vjstb.ledscheme.model.StageVizLayout activeStageVizLayout() { return SceneSpace.active(currentScene); }

    private final com.vjstb.ledscheme.service.stageviz.SceneGeometryCache sceneGeometryCache =
            new com.vjstb.ledscheme.service.stageviz.SceneGeometryCache();

    public com.vjstb.ledscheme.service.stageviz.StageVizCabinetLayout.Layout sceneGeometry(Screen screen) {
        return sceneGeometryCache.get(screen, typeOf(screen), workspace);
    }

    /** Selection is shared by the two views and survives reopening the project. */
    public void selectStageVizLayout(com.vjstb.ledscheme.model.StageVizLayout layout) {
        if (currentScene == null || layout == null || !stageVizLayouts().contains(layout)) return;
        ensureSceneSpace();
        if (layout == activeStageVizLayout()) return;
        currentScene.setActiveStageVizLayoutId(layout.getId());
        // A newly created variant initially uses the current assembly, including its connections.
        for (Screen s : currentScene.getScreens()) if (typeOf(s) != null && layout.placementFor(s.getId()) == null)
            layout.getPlacements().add(PrerigLayouts.placement(s, typeOf(s), workspace));
        SceneSpace.projectToScreens(currentScene, layout, this::typeOf, workspace);
        changed();
    }

    /** Both editors commit through this command; renderers only mutate gesture-local placements. */
    public void moveSceneScreens(com.vjstb.ledscheme.model.StageVizLayout layout,
            java.util.Map<String, com.vjstb.ledscheme.model.StageVizPlacement> edits) {
        if (layout == null || currentScene == null || !stageVizLayouts().contains(layout)) return;
        if (edits.entrySet().stream().noneMatch(e -> placementDiffers(layout.placementFor(e.getKey()), e.getValue()))) return;
        runScreenAssemblyEdit(UiText.get("prerig", "layout.undo"), () -> {
            applyScenePlacements(layout, edits);
            return null;
        });
    }

    /** A gesture/spinner group already called stageVizBeforeEdit: do not add another undo entry. */
    public void stageVizPlacementsEdited(com.vjstb.ledscheme.model.StageVizLayout layout,
            java.util.Map<String, com.vjstb.ledscheme.model.StageVizPlacement> edits) {
        if (layout == null || currentScene == null || !stageVizLayouts().contains(layout)) return;
        applyScenePlacements(layout, edits);
        changed();
    }

    private static boolean placementDiffers(com.vjstb.ledscheme.model.StageVizPlacement old,
            com.vjstb.ledscheme.model.StageVizPlacement next) {
        return !SceneSpace.samePose(old, next) || old.isVisible() != next.isVisible();
    }

    private void applyScenePlacements(com.vjstb.ledscheme.model.StageVizLayout layout,
            java.util.Map<String, com.vjstb.ledscheme.model.StageVizPlacement> edits) {
        // Validate the entire batch before modifying its first target.
        for (var entry : edits.entrySet()) {
            var p = entry.getValue();
            if (p == null || !entry.getKey().equals(p.getScreenId()) || screenOrSurfaceById(currentScene, entry.getKey()) == null
                    || !Double.isFinite(p.getXMm()) || !Double.isFinite(p.getYMm()) || !Double.isFinite(p.getZMm()) || !Double.isFinite(p.getYawDeg()))
                throw new IllegalArgumentException("Invalid scene placement: " + entry.getKey());
        }
        java.util.Set<Screen> moved = new java.util.LinkedHashSet<>();
        for (var entry : edits.entrySet()) {
            var next = entry.getValue(); var old = layout.placementFor(entry.getKey());
            if (!placementDiffers(old, next)) continue;
            Screen screen = screenById(currentScene, entry.getKey());
            if (layout == activeStageVizLayout() && screen != null && typeOf(screen) != null && !SceneSpace.samePose(old, next)) {
                PrerigLayouts.projectPlacement(screen, next, typeOf(screen), workspace);
                screen.setPrerigPlaced(true);
                moved.add(screen);
            }
            if (old == null) layout.getPlacements().add(next.copy());
            else { SceneSpace.copyPose(next, old); old.setVisible(next.isVisible()); }
        }
        var ids = moved.stream().map(Screen::getId).collect(java.util.stream.Collectors.toSet());
        for (Screen screen : moved) if (!ids.contains(screen.getStructureAttachRefId())) screen.setStructureAttachRefId(null);
        var visited = new java.util.HashSet<String>();
        for (Screen screen : moved) if (!ids.contains(screen.getStructureAttachRefId())) propagateAttachments(screen, visited);
        java.util.Set<Screen> affected = new java.util.LinkedHashSet<>(moved);
        for (Screen screen : moved) affected.addAll(attachmentFamily(screen));
        if (!affected.isEmpty()) PrerigLayouts.apply(currentScene, new ArrayList<>(affected), this::typeOf, workspace);
    }

    public com.vjstb.ledscheme.model.StageVizLayout addStageVizLayout(String name) {
        requireSceneForLayouts();
        com.vjstb.ledscheme.model.StageVizLayout l =
                com.vjstb.ledscheme.service.stageviz.StageVizLayouts.create(currentScene, name);
        for(Screen screen:currentScene.getScreens())if(screen.isPrerigPlaced() && typeOf(screen)!=null)
            l.getPlacements().add(PrerigLayouts.placement(screen,typeOf(screen),getWorkspace()));
        if (activeStageVizLayout() != null) SceneSpace.captureAttachments(l, currentScene.getScreens());
        changed();
        return l;
    }

    public void renameStageVizLayout(com.vjstb.ledscheme.model.StageVizLayout layout, String name) {
        requireSceneForLayouts();
        com.vjstb.ledscheme.service.stageviz.StageVizLayouts.rename(currentScene, layout, name);
        changed();
    }

    public com.vjstb.ledscheme.model.StageVizLayout duplicateStageVizLayout(
            com.vjstb.ledscheme.model.StageVizLayout layout) {
        requireSceneForLayouts();
        com.vjstb.ledscheme.model.StageVizLayout copy =
                com.vjstb.ledscheme.service.stageviz.StageVizLayouts.duplicate(currentScene, layout);
        changed();
        return copy;
    }

    public void deleteStageVizLayout(com.vjstb.ledscheme.model.StageVizLayout layout) {
        requireSceneForLayouts();
        com.vjstb.ledscheme.service.stageviz.StageVizLayouts.delete(currentScene, layout);
        if (java.util.Objects.equals(currentScene.getActiveStageVizLayoutId(), layout.getId())) {
            currentScene.setActiveStageVizLayoutId(null);
            if (!stageVizLayouts().isEmpty()) {
                var next = stageVizLayouts().getFirst();
                currentScene.setActiveStageVizLayoutId(next.getId());
                SceneSpace.projectToScreens(currentScene, next, this::typeOf, workspace);
            }
        }
        changed();
    }

    // ---- проекционные плоскости (v3.0): отдельный список сцены, не экраны и не кабинеты ----

    public List<com.vjstb.ledscheme.model.ProjectionSurface> projectionSurfaces() {
        return currentScene != null ? currentScene.getProjectionSurfaces() : List.of();
    }

    public com.vjstb.ledscheme.model.ProjectionSurface addProjectionSurface(String name) {
        requireSceneForLayouts();
        pushUndo(UiText.get("stageActions", "surface.new"), true);
        com.vjstb.ledscheme.model.ProjectionSurface s =
                ProjectionSurfaces.create(currentScene, name, ProjectionSurfaces.nextFreeX(currentScene));
        changed();
        return s;
    }

    public com.vjstb.ledscheme.model.ProjectionSurface duplicateProjectionSurface(
            com.vjstb.ledscheme.model.ProjectionSurface source) {
        requireSceneForLayouts();
        pushUndo(UiText.get("stageActions", "surface.copy"), true);
        com.vjstb.ledscheme.model.ProjectionSurface copy = ProjectionSurfaces.duplicate(currentScene, source);
        changed();
        return copy;
    }

    /** Правка поверхности одной записью отмены: {@code edit} меняет её поля (размеры, разрешение, маска, проекторы…). */
    public void updateProjectionSurface(com.vjstb.ledscheme.model.ProjectionSurface surface, String label,
                                        Runnable edit) {
        requireSceneForLayouts();
        pushUndo(label, true);
        edit.run();
        for (SchemaNode node : currentScene.getSchemaNodes())
            if (surface.getId().equals(node.getScreenRefId())) node.setLabel(surface.getName());
        changed();
    }

    public void renameProjectionSurface(com.vjstb.ledscheme.model.ProjectionSurface surface, String name) {
        updateProjectionSurface(surface, modelMessage("undo.surface.rename"),
                () -> ProjectionSurfaces.rename(currentScene, surface, name));
    }

    /** Удаляет поверхность вместе с её размещениями на канвасах и в раскладках 3D-сцены. */
    public void deleteProjectionSurface(com.vjstb.ledscheme.model.ProjectionSurface surface) {
        requireSceneForLayouts();
        pushUndo(UiText.get("stageActions", "surface.delete"), true);
        String id = surface.getId();
        currentScene.getProjectionSurfaces().remove(surface);
        Set<String> surfaceNodes = new HashSet<>();
        for (SchemaNode node : currentScene.getSchemaNodes()) if (id.equals(node.getScreenRefId())) surfaceNodes.add(node.getId());
        currentScene.getSchemaEdges().removeIf(edge -> surfaceNodes.contains(edge.getFromNodeId()) || surfaceNodes.contains(edge.getToNodeId()));
        currentScene.getSchemaNodes().removeIf(node -> surfaceNodes.contains(node.getId()));
        removeTargetPlacements(id);
        surfaceTypes.remove(ProjectionSurfaces.TYPE_ID_PREFIX + id);
        pruneEmptySurfaceGroups(currentScene);
        changed();
    }

    /** Remove target references only on deletion; screen/surface conversion preserves the shared id. */
    private void removeTargetPlacements(String id) {
        for (ContentCanvas canvas : currentScene.getCanvases()) {
            canvas.getPlacements().removeIf(p -> id.equals(p.getScreenId()));
        }
        for (var layout : currentScene.getStageVizLayouts()) {
            layout.getPlacements().removeIf(p -> id.equals(p.getScreenId()));
        }
        for (var mapping : currentScene.getContentMappings()) {
            mapping.getRects().removeIf(p -> id.equals(p.getScreenId()));
        }
    }

    // ---- группы проекционных плоскостей (отдельно от групп экранов, см. model.SurfaceGroup) ----

    /** Убирает группы без плоскостей и ссылки плоскостей на несуществующие группы. */
    private static void pruneEmptySurfaceGroups(Scene scene) {
        for (com.vjstb.ledscheme.model.ProjectionSurface s : scene.getProjectionSurfaces()) {
            if (s.getGroupId() != null && scene.surfaceGroupById(s.getGroupId()) == null) {
                s.setGroupId(null);
            }
        }
        scene.getSurfaceGroups().removeIf(g -> scene.surfacesOf(g).isEmpty());
    }

    public com.vjstb.ledscheme.model.SurfaceGroup groupSurfaces(Scene scene,
            List<com.vjstb.ledscheme.model.ProjectionSurface> members, String name) {
        pushUndo(UiText.get("stageActions", "surface.group"), true, scene);
        com.vjstb.ledscheme.model.SurfaceGroup g = new com.vjstb.ledscheme.model.SurfaceGroup(name);
        scene.getSurfaceGroups().add(g);
        for (com.vjstb.ledscheme.model.ProjectionSurface s : members) {
            s.setGroupId(g.getId());
        }
        pruneEmptySurfaceGroups(scene);
        changed();
        return g;
    }

    public void addSurfacesToGroup(Scene scene, List<com.vjstb.ledscheme.model.ProjectionSurface> surfaces,
                                   com.vjstb.ledscheme.model.SurfaceGroup group) {
        pushUndo(UiText.get("stageActions", "surface.addToGroup"), true, scene);
        for (com.vjstb.ledscheme.model.ProjectionSurface s : surfaces) {
            s.setGroupId(group.getId());
            if (group.getTagColor() != com.vjstb.ledscheme.model.ScreenTagColor.NONE) {
                s.setTagColor(group.getTagColor());
            }
        }
        pruneEmptySurfaceGroups(scene);
        changed();
    }

    public void ungroupSurfaces(Scene scene, List<com.vjstb.ledscheme.model.ProjectionSurface> surfaces) {
        pushUndo(UiText.get("stageActions", "surface.removeFromGroup"), true, scene);
        for (com.vjstb.ledscheme.model.ProjectionSurface s : surfaces) {
            s.setGroupId(null);
        }
        pruneEmptySurfaceGroups(scene);
        changed();
    }

    public void dissolveSurfaceGroups(Scene scene, List<com.vjstb.ledscheme.model.SurfaceGroup> groups) {
        pushUndo(UiText.get("stageActions", "surface.ungroup"), true, scene);
        for (com.vjstb.ledscheme.model.SurfaceGroup g : groups) {
            for (com.vjstb.ledscheme.model.ProjectionSurface s : scene.surfacesOf(g)) {
                s.setGroupId(null);
            }
        }
        pruneEmptySurfaceGroups(scene);
        changed();
    }

    public void renameSurfaceGroup(com.vjstb.ledscheme.model.SurfaceGroup group, String name) {
        pushUndo(UiText.get("stageActions", "surface.renameGroup"), true);
        group.setName(name);
        changed();
    }

    /** Цвет группы = метка всех её плоскостей. */
    public void setSurfaceGroupColor(Scene scene, com.vjstb.ledscheme.model.SurfaceGroup group,
                                     com.vjstb.ledscheme.model.ScreenTagColor color) {
        com.vjstb.ledscheme.model.ScreenTagColor c = color != null ? color : com.vjstb.ledscheme.model.ScreenTagColor.NONE;
        pushUndo(UiText.get("stageActions", "surface.groupColor"), true, scene);
        group.setTagColor(c);
        for (com.vjstb.ledscheme.model.ProjectionSurface s : scene.surfacesOf(group)) {
            s.setTagColor(c);
        }
        changed();
    }

    /** Скрыть/показать плоскости на плане Сетапа (только вид: на канвасы, 3D и экспорты не влияет). */
    public void setSurfacesHiddenInSetup(Scene scene, List<com.vjstb.ledscheme.model.ProjectionSurface> surfaces,
                                         boolean hidden) {
        pushUndo(hidden ? UiText.get("stageActions", "surface.hide") : UiText.get("stageActions", "surface.show"), true, scene);
        for (com.vjstb.ledscheme.model.ProjectionSurface s : surfaces) {
            s.setHiddenInSetup(hidden);
        }
        changed();
    }

    /** Сворачивание узла группы плоскостей в дереве — только сохранение (как у {@link #setGroupCollapsed}). */
    public void setSurfaceGroupCollapsed(com.vjstb.ledscheme.model.SurfaceGroup group, boolean collapsed) {
        if (group.isCollapsed() != collapsed) {
            group.setCollapsed(collapsed);
            persist();
        }
    }

    /**
     * «Экран → поверхность» (ПКМ в дереве Сетапа): светодиодный экран заменяется проекционной плоскостью с тем же id,
     * поэтому размещения на канвасах и в раскладках 3D-сцены остаются на месте. Размер и разрешение — по занятой
     * (не скрытой) части сетки; цвета, параметры маски, метка и примечания переносятся. Цепочки питания/сигнала,
     * карты, блоки и узлы схемы экрана пропадают (у плоскости их нет); отмена вернёт всё одной записью.
     */
    public com.vjstb.ledscheme.model.ProjectionSurface convertScreenToSurface(Screen screen) {
        return convertScreensToSurfaces(List.of(screen)).get(0);
    }

    /** Несколько экранов сразу — одна запись отмены и одно сохранение. */
    public List<com.vjstb.ledscheme.model.ProjectionSurface> convertScreensToSurfaces(List<Screen> screens) {
        requireSceneForLayouts();
        for (Screen s : screens) {
            if (typeOf(s) == null) {
                throw new IllegalStateException(UiText.get("stageModel", "screen.noCabinetType", s.getName()));
            }
        }
        pushUndo(screens.size() == 1 ? UiText.get("stageActions", "screen.toSurface") : UiText.get("stageActions", "screen.toSurfaces"), true);
        List<com.vjstb.ledscheme.model.ProjectionSurface> result = new ArrayList<>();
        for (Screen s : new ArrayList<>(screens)) {
            result.add(screenToSurfaceNoNotify(s));
        }
        pruneEmptyGroups(currentScene);
        changed();
        return result;
    }

    private com.vjstb.ledscheme.model.ProjectionSurface screenToSurfaceNoNotify(Screen screen) {
        CabinetType type = typeOf(screen);
        int minR = Integer.MAX_VALUE;
        int maxR = -1;
        int minC = Integer.MAX_VALUE;
        int maxC = -1;
        for (CabinetInstance c : screen.getCabinets()) {
            if (c.isHidden()) {
                continue;
            }
            minR = Math.min(minR, c.getRowIndex());
            maxR = Math.max(maxR, c.getRowIndex());
            minC = Math.min(minC, c.getColIndex());
            maxC = Math.max(maxC, c.getColIndex());
        }
        if (maxR < 0) { // все кабинеты скрыты — берём всю сетку
            minR = 0;
            maxR = Math.max(0, screen.getRows() - 1);
            minC = 0;
            maxC = Math.max(0, screen.getCols() - 1);
        }
        int cols = maxC - minC + 1;
        int rows = maxR - minR + 1;
        com.vjstb.ledscheme.model.ProjectionSurface s = new com.vjstb.ledscheme.model.ProjectionSurface(screen.getName());
        s.setId(screen.getId());
        s.setWidthMm(cols * type.getWidthMm());
        s.setHeightMm(rows * type.getHeightMm());
        s.setResolutionWidth(Math.max(1, cols * type.getResolutionWidth()));
        s.setResolutionHeight(Math.max(1, rows * type.getResolutionHeight()));
        s.setPosXMm(screen.getPosXMm() + minC * type.getWidthMm());
        s.setPosYMm(screen.getPosYMm() + minR * type.getHeightMm());
        s.setBackground(screen.getBackground());
        s.setMaskColorA(screen.getMaskColorA());
        s.setMaskColorB(screen.getMaskColorB());
        s.setMaskMesh(screen.isMaskMesh());
        s.setMaskHeightMultiplier(screen.getMaskHeightMultiplier());
        s.setTagColor(screen.getTagColor());
        s.setNotes(screen.getNotes());
        removeScreenNoNotify(screen, false);
        currentScene.getProjectionSurfaces().add(s);
        return s;
    }

    /**
     * «Поверхность → экран»: проекционная плоскость заменяется светодиодным экраном с тем же id (размещения на канвасах
     * и в 3D сохраняются). Кабинет, сетку и монтаж выбирает пользователь; название, положение, цвета, параметры маски,
     * метка и примечания переносятся. Проекторы плоскости теряются (у экрана их нет).
     */
    public Screen convertSurfaceToScreen(com.vjstb.ledscheme.model.ProjectionSurface surface, String name,
                                         String cabinetTypeId, int rows, int cols, double posX, double posY,
                                         ScreenMountType mountType) {
        requireSceneForLayouts();
        if (workspace.cabinetTypeById(cabinetTypeId) == null) {
            throw new IllegalArgumentException(UiText.get("stageModel", "screen.pickCabinet"));
        }
        pushUndo(UiText.get("stageActions", "surface.toScreen"), true);
        Screen scr = buildNewScreen(currentScene, name, cabinetTypeId, rows, cols, posX, posY, mountType);
        scr.setId(surface.getId());
        scr.setBackground(surface.getBackground());
        scr.setMaskColorA(surface.getMaskColorA());
        scr.setMaskColorB(surface.getMaskColorB());
        scr.setMaskMesh(surface.isMaskMesh());
        scr.setMaskHeightMultiplier(surface.getMaskHeightMultiplier());
        scr.setTagColor(surface.getTagColor());
        scr.setNotes(surface.getNotes());
        currentScene.getProjectionSurfaces().remove(surface);
        surfaceTypes.remove(ProjectionSurfaces.TYPE_ID_PREFIX + surface.getId());
        currentScene.getScreens().add(scr);
        pruneEmptySurfaceGroups(currentScene);
        changed();
        return scr;
    }

    private static List<com.vjstb.ledscheme.model.StageVizPlacement> copyPlacements(
            List<com.vjstb.ledscheme.model.StageVizPlacement> src) {
        List<com.vjstb.ledscheme.model.StageVizPlacement> out = new ArrayList<>(src.size());
        for (com.vjstb.ledscheme.model.StageVizPlacement p : src) {
            out.add(p.copy());
        }
        return out;
    }

    /**
     * Перед правкой расстановки в 3D-сцене (перетаскивание, гизмо, поворот, поля положения): записывает точку
     * отмены, чтобы Ctrl+Z вернул экраны на прежние места. Один вызов на жест, а не на каждый кадр перетаскивания.
     */
    public void stageVizBeforeEdit(String label) {
        pushUndo(label, false);
    }

    /** Этап «3D-сцена» изменил раскладку (перетаскивание экрана, камера, флаги вида): слушателей НЕ будим — как у
     *  планера пультовой, раскладка не нужна остальному приложению, а перестройка всех этапов на каждый кадр
     *  перетаскивания тормозила бы окно; проект пишется отложенно одним разом на серию правок. */
    public void stageVizLayoutEdited() {
        controlRoomLayoutEdited();
    }

    /** Планер изменил содержимое раскладки (свой undo у окна планера, общий {@code pushUndo} к
     *  нему не относится): сохранить проект и оповестить слушателей. */
    public void controlRoomLayoutEdited() {
        workspaceDirty = true;
        saveTimer().restart();
        for (Listener listener : new ArrayList<>(layoutListeners)) listener.onModelChanged();
    }

    /** Capture pending edits on the owning model thread before waiting on disk I/O. */
    public void preparePendingSave() {
        if (store == null) return;
        if (saveFailure != null) {
            workspaceDirty = true;
            libraryDirty = true;
        }
        capturePendingSave(true);
    }

    /** Wait for all captured snapshots; no timeout and no competing synchronous replacement. */
    public void awaitPendingSave() {
        saveQueue.flush();
        saveFailure = null;
    }

    /** Called on the model thread: edits arriving while the close worker waited need another drain. */
    public boolean hasPendingSave() {
        return workspaceDirty || libraryDirty || saveFailure != null || !saveQueue.isIdle();
    }

    /** Used by explicit save/close paths. Call on the model thread before destroying the UI. */
    public void flushPendingSave() {
        preparePendingSave();
        awaitPendingSave();
    }

    private void requireSceneForLayouts() {
        if (currentScene == null) {
            throw new IllegalStateException(UiText.get("sceneMedia", "edit.noScene"));
        }
    }

    // ---- getters ----

    public Workspace getWorkspace() {
        return workspace;
    }

    public WorkspaceStore getStore() {
        return store;
    }

    /** Нужен снаружи ради пути {@code library.json} на диске (см. {@code
     *  ClientBackupSync} — та же папка, что и у {@link #getStore()}, но отдельный
     *  файл, см. конструктор AppModel). */
    public LibraryStore getLibraryStore() {
        return libraryStore;
    }

    /** Общая библиотека ("GTO") ++ личная (Task #135/v2.0) — см. class-javadoc
     *  Library про разделение. Личная свободно редактируется через add/update/delete
     *  ниже (всегда пишут только в workspace.getCabinetTypes()), общая — только
     *  через синк (см. applyOne) или админ-консоль. */
    public List<CabinetType> getCabinetTypes() {
        List<CabinetType> union = new ArrayList<>(workspace.getSharedCabinetTypes());
        union.addAll(workspace.getCabinetTypes());
        return union;
    }

    public boolean isSharedCabinetType(String id) {
        return id != null && workspace.getSharedCabinetTypes().stream().anyMatch(ct -> ct.getId().equals(id));
    }

    /** Подмножество {@link #getCabinetTypes()}, отмеченное «видимым в палитре»
     *  (см. {@code CabinetType#isVisibleInPalette()}) — источник для меню выбора
     *  типа кабинета на ячейке (радиальное/выпадающее, см. {@code
     *  ui.SceneCanvasPanel#typeSubmenu}), а не сама библиотека целиком: при
     *  большой библиотеке выбор из ВСЕХ типов там неудобен, палитра — ручное
     *  сужение до реально нужных на этом проекте моделей. */
    public List<CabinetType> getPaletteCabinetTypes() {
        List<CabinetType> palette = new ArrayList<>();
        for (CabinetType ct : getCabinetTypes()) {
            if (ct.isVisibleInPalette()) {
                palette.add(ct);
            }
        }
        return palette;
    }

    /** Включает видимость в палитре для ВСЕХ личных типов кабинетов разом —
     *  быстрый способ вернуться к «всё видно», не отмечая каждый вручную (запрос
     *  пользователя). Общие (синхронизированные) типы не трогает — они
     *  редактируются только через синк/админ-консоль, как и остальные поля
     *  общей библиотеки (см. {@link #updateCabinetType}); по умолчанию они и так
     *  видны в палитре, если админ явно не скрыл. */
    public void enableAllInPalette() {
        boolean anyChanged = false;
        for (CabinetType ct : workspace.getCabinetTypes()) {
            if (!ct.isVisibleInPalette()) {
                ct.setVisibleInPalette(true);
                anyChanged = true;
            }
        }
        if (anyChanged) {
            libraryChanged();
        }
    }

    /** Все уже встречавшиеся значения поля "Компания" (кабинеты/контроллеры/пресеты
     *  оборудования — физическая техника, см. class-javadoc CabinetType.company) —
     *  для автодополнения в диалогах, без отдельного управляемого справочника
     *  компаний. Отсортировано, без дублей и пустых значений. */
    public List<String> getKnownCompanies() {
        java.util.TreeSet<String> companies = new java.util.TreeSet<>(String.CASE_INSENSITIVE_ORDER);
        for (CabinetType ct : getCabinetTypes()) {
            addIfNotBlank(companies, ct.getCompany());
        }
        for (EquipmentPreset p : getEquipmentPresets()) {
            addIfNotBlank(companies, p.getCompany());
        }
        return new ArrayList<>(companies);
    }

    private static void addIfNotBlank(java.util.Set<String> set, String value) {
        if (value != null && !value.isBlank()) {
            set.add(value.trim());
        }
    }

    public List<Project> getProjects() {
        return workspace.getProjects();
    }

    public Project getCurrentProject() {
        return currentProject;
    }

    public Scene getCurrentScene() {
        return currentScene;
    }

    public List<com.vjstb.ledscheme.model.FreeStructure.Template> getFreeStructureTemplates() {
        return workspace.getLibrary().getFreeStructureTemplates();
    }

    /** New IDs start at revision 1. Editing requires exactly the next revision, rejecting stale dialogs. */
    public void saveFreeStructureTemplate(com.vjstb.ledscheme.model.FreeStructure.Template template) {
        var templates = new ArrayList<>(getFreeStructureTemplates());
        var old = templates.stream().filter(t -> t.templateId().equals(template.templateId())).findFirst().orElse(null);
        if (template.revision() != (old == null ? 1 : old.revision() + 1))
            throw new IllegalArgumentException(UiText.get("freeStructure", "staleRevision"));
        if (old == null) templates.add(template); else templates.set(templates.indexOf(old), template);
        workspace.getLibrary().setFreeStructureTemplates(templates);
        libraryChanged();
    }

    public void deleteFreeStructureTemplate(String id) {
        workspace.getLibrary().setFreeStructureTemplates(getFreeStructureTemplates().stream()
                .filter(t -> !t.templateId().equals(id)).toList());
        libraryChanged();
    }

    /** Validated immutable transaction: one user edit, one undo step; works without a selected screen. */
    public void setFreeStructureAssembly(com.vjstb.ledscheme.model.FreeStructure.Assembly assembly) {
        if (currentScene == null) throw new IllegalStateException("No scene selected");
        FreeStructureOps.validate(assembly);
        var assemblies = new ArrayList<>(currentScene.getFreeStructureAssemblies());
        int index = -1;
        for (int i=0; i<assemblies.size(); i++) if (assemblies.get(i).id().equals(assembly.id())) index=i;
        if (index >= 0 && assemblies.get(index).equals(assembly)) return;
        pushUndo(UiText.get("freeStructure", "assembly"));
        if (index < 0) assemblies.add(assembly); else assemblies.set(index,assembly);
        currentScene.setFreeStructureAssemblies(assemblies);
        changed();
    }

    public void deleteFreeStructureAssembly(String id) {
        if (currentScene == null) throw new IllegalStateException("No scene selected");
        var before = currentScene.getFreeStructureAssemblies();
        var after = before.stream().filter(a -> !a.id().equals(id)).toList();
        if (after.size() == before.size()) return;
        pushUndo(UiText.get("freeStructure", "assembly"));
        currentScene.setFreeStructureAssemblies(after);
        changed();
    }

    /** Place a frozen symbol in the same coordinate system as the real tower layout. Replacement is
     * explicit and atomic, and only available for manual towers (no implicit regeneration of cell edits). */
    public com.vjstb.ledscheme.model.FreeStructure.Assembly placeStructureSymbol(
            com.vjstb.ledscheme.model.FreeStructure.Assembly assembly,
            com.vjstb.ledscheme.model.FreeStructure.Template symbol, Screen screen, int tower, boolean replace) {
        if(currentScene==null || !currentScene.getScreens().contains(screen))throw new IllegalArgumentException("No current screen");
        var setup=StructureCurveMath.setupOf(screen,typeOf(screen),getWorkspace());
        if(tower<0||tower>=setup.towerCount())throw new IllegalArgumentException("Missing tower");
        if(replace)checkStructureMaterialization(screen);
        var p=StructureLayoutMath.towerPoseInGroup(screen,setup,tower);
        var pose=com.vjstb.ledscheme.model.FreeStructure.Pose.of(p.x(),p.y(),p.z(),p.yawDeg(),p.pitchDeg(),p.rollDeg());
        if(!replace)pose=pose.compose(com.vjstb.ledscheme.model.FreeStructure.Pose.of(
                StructureCurveMath.towerSpecOf(screen,getWorkspace(),tower).outerWidthMm()+500,0,0,0,0,0));
        if(!java.util.Objects.equals(assembly.screenId(),screen.getId())) {
            if(!assembly.instances().isEmpty())throw new IllegalArgumentException("Choose a symbol assembly belonging to this screen");
            assembly=com.vjstb.ledscheme.model.FreeStructure.Assembly.forScreen(assembly.name(),screen.getId());
        }
        var next=FreeStructureOps.add(assembly,symbol,FreeStructureGeometry.screenFrame(screen).inverse().compose(pose));
        var assemblies=new ArrayList<>(currentScene.getFreeStructureAssemblies());
        assemblies.removeIf(a->a.id().equals(next.id()));assemblies.add(next);
        pushUndo(UiText.get("freeStructure","placeSymbol"));
        if(replace){materializeStructureNoUndo(screen);ScreenLogic.removeStructureTower(screen,tower);}
        currentScene.setFreeStructureAssemblies(assemblies);changed();return next;
    }

    /** New inserts never attach an existing scene assembly implicitly. */
    public com.vjstb.ledscheme.model.FreeStructure.Assembly insertScreenSymbol(Screen screen,
            com.vjstb.ledscheme.model.FreeStructure.Template symbol,
            com.vjstb.ledscheme.model.FreeStructure.Pose relativePose) {
        if(currentScene==null||!currentScene.getScreens().contains(screen))throw new IllegalArgumentException("No current screen");
        var a=currentScene.getFreeStructureAssemblies().stream().filter(x->screen.getId().equals(x.screenId())).findFirst()
                .orElseGet(()->com.vjstb.ledscheme.model.FreeStructure.Assembly.forScreen(screen.getName(),screen.getId()));
        var next=FreeStructureOps.add(a,symbol,relativePose);setFreeStructureAssembly(next);return next;
    }

    /** Detached proposal. The existing calculator supplies parts; only explicit application replaces a layout. */
    public Screen previewAutomaticStructure(Screen screen, int count, double gap) {
        Screen draft=screen.copy();draft.setStructureManualLayout(false);draft.setStructureTowerPlacements(new ArrayList<>());
        draft.setStructureTowerWidths(new ArrayList<>());ScreenLogic.clearStructureCells(draft);
        double height=screen.getStructureTowerHeightMm();if(height<=0)height=StructureCalc.suggestTowerHeightMm(screen,typeOf(screen));
        draft.setStructureTowerHeightMm(height);
        var frame=getWorkspace().structureFrameTypeById(screen.getStructureFrameTypeId());
        double frameH=frame!=null&&frame.getHeightMm()!=null?frame.getHeightMm():950;
        applyScreenStructure(draft,height,StructureCalc.suggestTowerCount(screen,typeOf(screen)),
                StructureCalc.suggestVerticalFramesPerTower(draft,frame),StructureCalc.suggestBackRowSegments(frameH),
                StructureCalc.suggestPeremychkaLevelsByInterval(height,screen.getStructurePeremychkaIntervalMm()),
                screen.getStructureBaseExtensionMm(),screen.getStructureBallastRatio(),screen.getStructureFrameTypeId(),
                screen.getStructureCupTypeId(),screen.getStructureBallastTypeId(),screen.getStructureScreenElevationMm(),
                screen.getStructureNotes(),screen.getStructureCurveType(),screen.getStructureCurveRadiusMm(),screen.isStructureCurveByAngle(),
                Math.max(StructureCurveMath.MIN_TOWER_GAP_MM,gap),Math.max(0,count),screen.getStructurePeremychkaIntervalMm());
        draft.setStructureTowerPlacements(StructureLayoutMath.autoLayoutOf(draft,typeOf(draft),getWorkspace()));
        draft.setStructureManualLayout(true);return draft;
    }
    public void arrangeStructureOnce(Screen screen,int count,double gap) {
        Screen draft=previewAutomaticStructure(screen,count,gap);
        pushUndo(UiText.get("freeStructure","arrangeOnce"));ScreenLogic.restore(screen,draft);changed();
    }
    /** Separate legacy towers already have compatible indices. Freeze exactly, without regenerating missing parts. */
    public void checkStructureMaterialization(Screen screen) {
        if(screen.getMountType()!=ScreenMountType.STRUCTURE||screen.isStructureManualLayout())return;
        if(!StructureCurveMath.separateTowers(screen)&&!screen.getStructureFrameCells().isEmpty())
            throw new IllegalArgumentException(UiText.get("freeStructure","wallMaterialization"));
    }
    private void materializeStructureNoUndo(Screen screen) {
        if(screen.getMountType()!=ScreenMountType.STRUCTURE||screen.isStructureManualLayout())return;
        screen.setStructureTowerPlacements(new ArrayList<>(editableTowerPlacements(screen)));
        screen.setStructureManualLayout(true);
    }
    private List<StructureTowerPlacement> editableTowerPlacements(Screen screen) {
        if (screen == null || screen.getMountType() != ScreenMountType.STRUCTURE) return List.of();
        checkStructureMaterialization(screen);
        if (screen.isStructureManualLayout()) return screen.getStructureTowerPlacements();
        // A calculator proposal is not an existing target. Match the layout that editing will freeze.
        if (screen.getStructureFrameCells().isEmpty()) return List.of();
        return StructureLayoutMath.autoLayoutOf(screen,typeOf(screen),getWorkspace());
    }

    /** One document gesture is one project undo step; the editor never mutates scene-owned blocks. */
    public void setMontageDocument(com.vjstb.ledscheme.model.MontageDocument document) {
        if (currentScene == null) throw new IllegalStateException("No scene selected");
        pushUndo("ТЗ на монтаж");
        currentScene.setMontageDocument(document == null ? null : document.copy());
        changed();
    }

    public Screen getCurrentScreen() {
        return currentScreen;
    }

    public int getActivePhase() {
        return activePhase;
    }

    public CabinetType typeOf(Screen screen) {
        if (screen == null) {
            return null;
        }
        CabinetType t = workspace.cabinetTypeById(screen.getCabinetTypeId());
        return t != null ? t : surfaceTypes.get(screen.getCabinetTypeId());
    }

    /** Служебные типы-«кабинеты» адаптеров проекционных плоскостей по id ({@link ProjectionSurfaces#asType}); в
     *  рабочей области их нет, обновляются при каждом обращении к поверхности как к экрану. */
    private final java.util.Map<String, CabinetType> surfaceTypes = new java.util.concurrent.ConcurrentHashMap<>();

    /** Экран сцены по id; если такого экрана нет — проекционная плоскость с этим id в виде временного экрана из одной
     *  ячейки ({@link ProjectionSurfaces#asScreen}). Для канвасов, масок, экспортов и 3D: они ссылаются на
     *  {@code CanvasPlacement.screenId} и не должны знать, что это поверхность. {@code null} — нет ни того, ни другого. */
    public Screen screenOrSurfaceById(Scene scene, String id) {
        if (scene == null || id == null) {
            return null;
        }
        for (Screen s : scene.getScreens()) {
            if (id.equals(s.getId())) {
                return s;
            }
        }
        com.vjstb.ledscheme.model.ProjectionSurface surface = ProjectionSurfaces.byId(scene, id);
        if (surface == null) {
            return null;
        }
        surfaceTypes.put(ProjectionSurfaces.TYPE_ID_PREFIX + surface.getId(), ProjectionSurfaces.asType(surface));
        return ProjectionSurfaces.asScreen(surface);
    }

    /** Экраны сцены и следом проекционные плоскости как временные экраны (для списков «что можно разместить на канвасе»). */
    public List<Screen> screensWithSurfaces(Scene scene) {
        List<Screen> all = new ArrayList<>(scene.getScreens());
        for (com.vjstb.ledscheme.model.ProjectionSurface s : scene.getProjectionSurfaces()) {
            surfaceTypes.put(ProjectionSurfaces.TYPE_ID_PREFIX + s.getId(), ProjectionSurfaces.asType(s));
            all.add(ProjectionSurfaces.asScreen(s));
        }
        return all;
    }

    /** Базовая сводка по текущей сцене (прериг): суммарный вес/мощность экранов. */
    public SceneStats currentSceneStats() {
        return currentScene == null ? null : ScreenLogic.sceneStats(currentScene, workspace);
    }

    public boolean canUndo() {
        return currentScene != null && !undoStack.isEmpty();
    }

    public boolean canRedo() { return currentScene != null && !redoStack.isEmpty(); }

    public int undoDepth() {
        return undoStack.size();
    }

    // ---- selection ----

    public void selectProject(Project p) {
        currentProject = p;
        currentScene = null;
        currentScreen = null;
        currentSchemaSheetIds.clear();
        undoStack.clear(); redoStack.clear();
        fireChanged();
    }

    /** Смена сцены сбрасывает текущий лист общей схемы на ПЕРВЫЙ лист каждого режима
     *  (запрос 2026-09-30, трек C1) — выбор листа transient и привязан к сцене;
     *  повторный выбор ТОЙ ЖЕ сцены (перестройка UI) выбранный лист не сбрасывает. */
    public void selectScene(Scene s) {
        if (s != currentScene) {
            currentSchemaSheetIds.clear();
        }
        SchemaSheetMigration.ensure(s);
        currentScene = s;
        var activeSpace = SceneSpace.active(s);
        if (activeSpace != null) SceneSpace.projectToScreens(s, activeSpace, this::typeOf, workspace);
        currentScreen = null;
        undoStack.clear(); redoStack.clear();
        fireChanged();
    }

    /** «Подогнать размер» блоков под содержимое: каждому узлу задаётся РОВНО указанный размер
     *  (рассчитанный холстом по ТЕКУЩИМ настройкам отображения групп гнёзд), как вырост, так и
     *  усадка — одна запись отмены. Нужна, когда размер блока записан «с запасом» (после
     *  добавления карт блок растёт под развёрнутые группы, а в схеме они свёрнуты) или когда
     *  после смены метрик раскладки у тесного блока пропали строки. */
    public void setSchemaNodesSizes(java.util.Map<SchemaNode, double[]> sizes) {
        if (sizes == null || sizes.isEmpty()) {
            return;
        }
        pushUndo(UiText.get("stageActions", "blocks.fit"));
        sizes.forEach((node, wh) -> {
            node.setWidth(Math.max(SCHEMA_NODE_MIN_WIDTH, wh[0]));
            node.setHeight(Math.max(SCHEMA_NODE_MIN_HEIGHT, wh[1]));
        });
        schemaAppearanceChanged();
    }

    public void selectScreen(Screen s) {
        currentScreen = s;
        fireChanged();
    }



    public void setActivePhase(int phase) {
        activePhase = phase;
        fireChanged();
    }

    // ---- cabinet library ----

    public CabinetType addCabinetType(CabinetType type) {
        requireUniqueName(type.getName(), null);
        workspace.getCabinetTypes().add(type);
        libraryChanged();
        return type;
    }

    public void updateCabinetType(CabinetType edited) {
        requireUniqueName(edited.getName(), edited.getId());
        CabinetType existing = workspace.cabinetTypeById(edited.getId());
        if (existing == null) {
            throw new IllegalArgumentException(modelMessage("cabinet.missing"));
        }
        boolean flagCleared = existing.isReceiverCardSeparate() && !edited.isReceiverCardSeparate();
        existing.applyEditedValues(edited);
        if (flagCleared) {
            // Тип перестал быть модулем: его ячейки выпадают из карт и блоков, звенья — из цепочек (подтверждение
            // «N карт, M блоков будут удалены» — на стороне UI по moduleFlagRemovalImpact до вызова). Правка
            // библиотеки не отменяется, как и остальные правки типов.
            ModuleIntegrity.reconcileWorkspace(workspace);
        }
        libraryChanged();
    }

    /** Что случится с картами и блоками питания во ВСЕХ проектах, если у типа кабинета снять флаг «Приёмная карта
     *  отдельно» (docs/receiver-cards/PLAN.md, раздел 5): UI показывает «N карт, M блоков и их цепочки будут
     *  удалены» и просит подтверждения до {@link #updateCabinetType}. */
    public ModuleIntegrity.Impact moduleFlagRemovalImpact(String cabinetTypeId) {
        return ModuleIntegrity.impactOfClearingModuleFlag(workspace, cabinetTypeId);
    }

    public void deleteCabinetType(String id) {
        if (isCabinetTypeInUse(id)) {
            throw new IllegalStateException(modelMessage("cabinet.inUse"));
        }
        workspace.getCabinetTypes().removeIf(ct -> ct.getId().equals(id));
        libraryChanged();
    }

    public boolean isCabinetTypeInUse(String id) {
        for (Project p : workspace.getProjects()) {
            for (Scene s : p.getScenes()) {
                for (Screen scr : s.getScreens()) {
                    if (id.equals(scr.getCabinetTypeId())) {
                        return true;
                    }
                }
            }
        }
        return false;
    }

    private void requireUniqueName(String name, String ignoreId) {
        for (CabinetType ct : getCabinetTypes()) {
            if (ct.getName().equalsIgnoreCase(name) && !ct.getId().equals(ignoreId)) {
                throw new IllegalStateException(modelMessage("cabinet.duplicate", name));
            }
        }
    }

    /** Импорт: существующие по имени обновляются, новые добавляются. */
    public int importCabinetLibrary(File file) {
        List<CabinetType> incoming = store.importList(file, CabinetType.class);
        for (CabinetType inc : incoming) {
            CabinetType match = null;
            for (CabinetType ct : workspace.getCabinetTypes()) {
                if (ct.getName().equalsIgnoreCase(inc.getName())) {
                    match = ct;
                    break;
                }
            }
            if (match != null) {
                inc.setId(match.getId());
                updateCabinetTypeNoFire(match, inc);
            } else {
                workspace.getCabinetTypes().add(inc);
            }
        }
        libraryChanged();
        return incoming.size();
    }

    private void updateCabinetTypeNoFire(CabinetType existing, CabinetType edited) {
        existing.applyEditedValues(edited);
    }

    public void exportCabinetLibrary(File file) {
        store.exportList(workspace.getCabinetTypes(), file, "CABINET");
    }

    // ---- контроллеры, общие для СЦЕНЫ (не для одного экрана — см. Task #58) ----
    //      Библиотека контроллеров слита в EquipmentPreset (category == CONTROLLER,
    //      2026-09-23) — типовой CRUD (add/update/delete/import/export) живёт там же,
    //      что и для остального оборудования. workspace.getControllerTypes()/
    //      getSharedControllerTypes() (устаревший ControllerType) остаются только
    //      ради десериализации старых сохранений — см. одноразовую миграцию
    //      (migrateControllerLibraryToEquipmentPresets) ниже.

    /** Сцена, содержащая указанный экран — контроллеры общие для всей сцены, у
     *  Screen нет обратной ссылки на Scene, поэтому ищем по всем проектам. */
    private Scene sceneContaining(Screen screen) {
        for (Project p : workspace.getProjects()) {
            for (Scene s : p.getScenes()) {
                if (s.getScreens().contains(screen)) {
                    return s;
                }
            }
        }
        return null;
    }

    /** Все контроллеры, добавленные к ЛЮБОМУ экрану этой сцены — хранятся физически
     *  под конкретными экранами (без миграции формата на диске), но используются
     *  как ОБЩИЙ для сцены пул: экраны одной сцены должны видеть все добавленные
     *  в сцену контроллеры, а не только те, что добавили именно на этом экране. */
    public List<ControllerInstance> controllersInScene(Scene scene) {
        List<ControllerInstance> all = new ArrayList<>();
        if (scene != null) {
            for (Screen s : scene.getScreens()) {
                all.addAll(s.getControllers());
            }
        }
        return all;
    }

    /** Публичная версия {@link #controllersInScene(Scene)} для UI, когда под рукой
     *  только {@link Screen} — нужна {@code SchemeRenderer}, чтобы резолвить метки
     *  портов ("К{карта}·{порт}") ТОЙ ЖЕ сценовой нумерацией, что и сайдбар
     *  {@code SignalStagePanel.portDisplayLabel} (см. {@link #controllerForPort},
     *  {@link #portOffsetOf(Screen, ControllerInstance)}). Баг-репорт: "почему на
     *  расключении нумерация порта не совпадает с выбранным портом в контроллере"
     *  — {@code SchemeRenderer} искал владельца порта только среди {@code
     *  scr.getControllers()} (контроллеров, физически хранящихся именно под ЭТИМ
     *  экраном), а не по всей сцене — если контроллер был добавлен, пока был выбран
     *  ДРУГОЙ экран сцены, канвас вообще не находил его (владелец порта — null) и
     *  тихо показывал СЫРОЙ номер порта без какого-либо резолва пула/карты. */
    public List<ControllerInstance> controllersInScene(Screen screen) {
        return controllersInScene(sceneContaining(screen));
    }

    /** Добавляет сцене (физически — переданному экрану, см. {@link #controllersInScene})
     *  контроллер из пресета библиотеки ({@code category == CONTROLLER}). {@code
     *  assembledCardOrder} — id карт-шаблонов пресета В ПОРЯДКЕ размещения, собранные
     *  через {@code ui.AssembleCardsDialog} в вызывающем UI, когда у пресета больше
     *  одного шаблона (см. {@code ui.stage.SignalStagePanel}); {@code null}/пусто —
     *  пресет без карт или ровно с одним шаблоном (диалог сборки не показывался,
     *  нечего выбирать) — копируются ВСЕ карты пресета как есть. Комплектация
     *  ЗАМОРАЖИВАЕТСЯ на экземпляре контроллера в момент добавления, не резолвится
     *  заново из библиотеки при каждом расчёте нумерации — см. class-javadoc
     *  {@link ControllerInstance}. */
    public ControllerInstance addControllerToScreen(Screen screen, String presetId, List<String> assembledCardOrder) {
        EquipmentPreset preset = equipmentPresetById(presetId);
        if (preset == null || preset.getCategory() != SchemaNodeType.CONTROLLER) {
            throw new IllegalArgumentException(UiText.get("stageModel", "controller.noType"));
        }
        pushUndo(UiText.get("stageActions", "controller.add"));
        Scene scene = sceneContaining(screen);
        // Новый контроллер встаёт в сквозной сценовой нумерации портов (см.
        // portOffsetOf) сразу ПОСЛЕ уже существующих контроллеров ЭТОГО экрана —
        // если у сцены есть другие экраны ПОСЛЕ текущего, их контроллеры (и уже
        // расключенные на них цепочки) окажутся дальше по сквозной нумерации, чем
        // были до добавления. offsetBeforeInsertion — сумма портов всех
        // контроллеров вплоть до конца текущего экрана включительно (ДО добавления).
        int offsetBeforeInsertion = 0;
        for (Screen s : scene.getScreens()) {
            for (ControllerInstance ci : s.getControllers()) {
                offsetBeforeInsertion += ci.effectivePortCount();
            }
            if (s == screen) {
                break;
            }
        }
        // Метка переприсваивается ниже в renumberControllers — здесь достаточно
        // плейсхолдера (баг-репорт: было "Контроллер " + size()+1, что после
        // удаления контроллера из середины списка давало дубликат номера —
        // размер списка меньше максимального выданного номера).
        String automaticLabel = modelMessage("controller.defaultLabel", "?");
        ControllerInstance ci = new ControllerInstance(presetId, automaticLabel);
        ci.setLastAutoLabel(automaticLabel);
        freezeControllerInstanceCards(ci, preset, assembledCardOrder);
        screen.getControllers().add(ci);
        // Освобождаем место под новые порты — сдвигаем уже сохранённые сквозные
        // номера портов существующих цепочек сигнала, которые оказались ПОСЛЕ
        // точки вставки (см. shiftSceneChainPorts).
        shiftSceneChainPorts(scene, offsetBeforeInsertion, ci.effectivePortCount());
        renumberControllers(scene);
        changed();
        return ci;
    }

    /** Резолвит пресет оборудования по id — общая ++ личная библиотека, как
     *  {@link #cabinetTypeById}/{@code workspace.controllerTypeById} для остальных
     *  видов. */
    public EquipmentPreset equipmentPresetById(String id) {
        if (id == null) {
            return null;
        }
        for (EquipmentPreset p : getEquipmentPresets()) {
            if (p.getId().equals(id)) {
                return p;
            }
        }
        return null;
    }

    /** Заполняет {@code ci} замороженной копией карт/плоских портов {@code preset} —
     *  см. class-javadoc {@link ControllerInstance}. {@code cardOrder} пуст/{@code
     *  null} — копирует ВСЕ карты пресета как есть; иначе резолвит id шаблонов (с
     *  повторами) против {@code preset.getCards()}, тем же алгоритмом, что {@link
     *  #addSchemaNodeFromPresetWithCardOrder}. */
    private void freezeControllerInstanceCards(ControllerInstance ci, EquipmentPreset preset, List<String> cardOrder) {
        List<SchemaCard> cards = new ArrayList<>();
        List<SchemaCard> picked = cardOrder != null && !cardOrder.isEmpty()
                ? resolveTemplates(preset, cardOrder) : cardTemplatesOf(preset);
        requireWithinCardLimits(preset, picked);
        for (SchemaCard template : picked) {
            cards.add(duplicateCardWithFreshIds(template));
        }
        ci.setCards(cards);
        ci.setPortCount(preset.getPortCount());
        ci.setPortBandwidthMbps(preset.getPortBandwidthMbps());
        ci.setInputPortCount(preset.getInputPortCount());
    }

    /** Удаляет контроллер из сцены — ищет его среди ВСЕХ экранов сцены (физическое
     *  место хранения не важно вызывающему коду, контроллеры общие для сцены). */
    public void removeControllerFromScene(Scene scene, String controllerInstanceId) {
        if (scene == null) {
            return;
        }
        for (Screen s : scene.getScreens()) {
            if (s.getControllers().stream().anyMatch(c -> c.getId().equals(controllerInstanceId))) {
                removeControllerFromScreen(s, controllerInstanceId);
                return;
            }
        }
    }

    public void removeControllerFromScreen(Screen screen, String controllerInstanceId) {
        pushUndo(UiText.get("stageActions", "controller.remove"));
        removeControllerNoNotify(screen, controllerInstanceId);
        changed();
    }

    /** Shared with owner-screen deletion/conversion: no nested history or intermediate notifications. */
    private void removeControllerNoNotify(Screen screen, String controllerInstanceId) {
        Scene scene = sceneContaining(screen);
        // Сквозной сценовой offset/размер удаляемого контроллера — ДО удаления,
        // чтобы сдвинуть номера портов контроллеров, стоящих за ним (см.
        // shiftSceneChainPorts). Сначала снимаем привязки к его собственным портам:
        // оставленный номер после сдвига стал бы портом СЛЕДУЮЩЕГО контроллера.
        // Маршруты сохраняются без порта для переназначения (баг-репорт: удаление из середины
        // списка "ломало" расключение следующих контроллеров — они физически
        // остаются на своих портах, а offset других контроллеров уменьшился).
        ControllerInstance removed = controllerById(scene, controllerInstanceId);
        int removedOffset = removed != null ? portOffsetOf(scene, removed) : -1;
        int removedCount = removed != null ? removed.effectivePortCount() : 0;

        screen.getControllers().removeIf(c -> c.getId().equals(controllerInstanceId));
        // Не оставляем висячую ссылку — если удаляемый контроллер был чьим-то
        // резервом (или чей-то резерв удаляли), связка снимается вместе с ним.
        // Резерв мог указывать на контроллер с ДРУГОГО экрана той же сцены.
        for (ControllerInstance ci : controllersInScene(scene)) {
            if (controllerInstanceId.equals(ci.getBackupControllerId())) {
                ci.setBackupControllerId(null);
            }
            // Как и с backupControllerId выше — карточные связки (см.
            // setCardBackupLink), указывавшие на удаляемый контроллер, тоже не
            // должны остаться висячей ссылкой.
            ci.getCardBackupLinks().values().removeIf(link ->
                    link != null && controllerInstanceId.equals(link.getControllerId()));
        }
        if (removed != null && removedCount > 0) {
            for (SignalChain chain : scene.getSignalChains()) {
                Integer port = chain.getPortNumber();
                if (port != null && port > removedOffset && port <= removedOffset + removedCount) {
                    chain.setPortNumber(null);
                }
                Integer backupPort = chain.getBackupPortNumber();
                if (backupPort != null && backupPort > removedOffset && backupPort <= removedOffset + removedCount) {
                    chain.setBackupPortNumber(null);
                }
            }
            shiftSceneChainPorts(scene, removedOffset + removedCount, -removedCount);
        }
        renumberControllers(scene);
    }

    // ---- замена контроллера (запрос 2026-10-03) ----

    /** Подходящие для замены пресеты контроллеров ({@link #suitable}) и сколько скрыто
     *  как неподходящих ({@link #hidden}). */
    public record ControllerReplacementOptions(List<EquipmentPreset> suitable, int hidden) {
    }

    /** Занятые контроллером {@code ci} ЛОКАЛЬНЫЕ порты (1-based, по возрастанию): и
     *  основные порты цепочек сцены, и резервные ({@link SignalChain#getBackupPortNumber()}),
     *  если они попадают в диапазон этого контроллера — резерв тоже физически занимает порт. */
    private List<Integer> occupiedLocalPorts(Scene scene, int offset, int count) {
        java.util.TreeSet<Integer> used = new java.util.TreeSet<>();
        for (SignalChain c : scene.getSignalChains()) {
            Integer p = c.getPortNumber();
            if (p != null && p > offset && p <= offset + count) {
                used.add(p - offset);
            }
            Integer bp = c.getBackupPortNumber();
            if (bp != null && bp > offset && bp <= offset + count) {
                used.add(bp - offset);
            }
        }
        return new ArrayList<>(used);
    }

    /** Локальные порты кандидата, пригодные под цепочки (Ethernet), по возрастанию. */
    private static List<Integer> usableLocalPorts(ControllerInstance candidate) {
        List<Integer> avail = new ArrayList<>();
        int total = candidate.effectivePortCount();
        for (int i = 1; i <= total; i++) {
            if (candidate.isEffectivePortEthernet(i)) {
                avail.add(i);
            }
        }
        return avail;
    }

    /** Причина, по которой {@code candidate} не может заменить {@code current}, либо
     *  {@code null}. Единственное правило (решение пользователя 2026-10-03): Ethernet-портов
     *  столько, чтобы вместились ВСЕ занятые порты (основные и резервные); номера при этом могут
     *  уплотниться, см. {@link #planPortMapping}. Число ВХОДОВ не проверяется: сначала оно
     *  было условием, но из-за него нельзя было заменить любой контроллер моделью модульной
     *  серии (H-серия), у которой входы появляются только вместе с картами при сборке. */
    private String replacementProblem(Scene scene, ControllerInstance current, ControllerInstance candidate) {
        int offset = portOffsetOf(scene, current);
        int occupied = occupiedLocalPorts(scene, offset, current.effectivePortCount()).size();
        int available = usableLocalPorts(candidate).size();
        if (available < occupied) {
            return UiText.get("stageModel", "controller.capacity", occupied, available);
        }
        return null;
    }

    /** Куда уходят занятые порты: если все они помещаются на свои же номера (и там Ethernet) —
     *  номера сохраняются; иначе занятые порты ПО ПОРЯДКУ ложатся на младшие доступные
     *  порты нового контроллера (уплотнение, решение пользователя). */
    private static java.util.Map<Integer, Integer> planPortMapping(List<Integer> occupied,
                                                                    ControllerInstance candidate) {
        List<Integer> avail = usableLocalPorts(candidate);
        java.util.Map<Integer, Integer> map = new java.util.LinkedHashMap<>();
        if (avail.containsAll(occupied)) {
            for (int p : occupied) {
                map.put(p, p);
            }
        } else {
            for (int i = 0; i < occupied.size(); i++) {
                map.put(occupied.get(i), avail.get(i));
            }
        }
        return map;
    }

    private ControllerInstance scratchControllerFor(EquipmentPreset preset, List<String> cardOrder) {
        ControllerInstance scratch = new ControllerInstance(preset.getId(), "");
        freezeControllerInstanceCards(scratch, preset, cardOrder);
        return scratch;
    }

    /** Пресеты контроллеров, которыми можно заменить {@code controllerInstanceId}: простые
     *  проверяются по числу портов сразу, модульные (несколько шаблонов карт) предлагаются без
     *  проверки — их комплектация собирается при самой замене и проверяется тогда. */
    public ControllerReplacementOptions controllerReplacementOptions(Scene scene, String controllerInstanceId) {
        ControllerInstance current = controllerById(scene, controllerInstanceId);
        if (current == null) {
            return new ControllerReplacementOptions(List.of(), 0);
        }
        List<EquipmentPreset> suitable = new ArrayList<>();
        int hidden = 0;
        for (EquipmentPreset p : getEquipmentPresets()) {
            if (p.getCategory() != SchemaNodeType.CONTROLLER || p.getId().equals(current.getControllerTypeId())) {
                continue;
            }
            // Модульные модели (несколько шаблонов карт, как H-серия) предлагаются всегда: число
            // портов зависит от комплектации, которую инженер собирает уже после выбора, —
            // окончательная проверка идёт в replaceController по собранной комплектации.
            if (cardTemplatesOf(p).size() > 1) {
                suitable.add(p);
                continue;
            }
            try {
                if (replacementProblem(scene, current, scratchControllerFor(p, null)) == null) {
                    suitable.add(p);
                } else {
                    hidden++;
                }
            } catch (RuntimeException ex) {
                hidden++;
            }
        }
        return new ControllerReplacementOptions(suitable, hidden);
    }

    /** Один контроллер-конец связи блока общей схемы, который надо перенести на новую группу
     *  портов после замены (см. {@link #replaceController}). */
    private record EdgeFix(SchemaEdge edge, boolean controllerIsTo, SchemaNode node, SignalChain chain,
                           boolean backupEnd, int[] oldGroup) {
    }

    private static int[] groupOfPortOnNode(SchemaNode node, String portId) {
        if (portId == null) {
            return null;
        }
        for (int ci = 0; ci < node.getCards().size(); ci++) {
            List<CardPort> ports = node.getCards().get(ci).getPorts();
            for (int pi = 0; pi < ports.size(); pi++) {
                if (portId.equals(ports.get(pi).getId())) {
                    return new int[]{ci, pi};
                }
            }
        }
        return null;
    }

    /** Заменяет контроллер {@code controllerInstanceId} другим пресетом ПО МЕСТУ — это тот же
     *  экземпляр (id, подпись «Контроллер N», позиция в списке, связки резерва), а не
     *  добавление ещё одного: число контроллеров в списке не растёт. Расключение переносится
     *  по номерам портов; если занятые порты не помещаются на свои номера, они уплотняются
     *  (см. {@link #planPortMapping}). Номера портов контроллеров ПОСЛЕ заменённого сдвигаются
     *  на разницу в числе портов, как при вставке/удалении ({@link #shiftSceneChainPorts}).
     *  Блоки общей схемы, привязанные к этому контроллеру, получают его новые карты, а их
     *  связи с кабинетами переприсоединяются к соответствующим группам портов.
     *  @return соответствие «старый локальный порт → новый» занятых портов
     *  @throws IllegalArgumentException замена невозможна (текст — для показа пользователю) */
    public java.util.Map<Integer, Integer> replaceController(Scene scene, String controllerInstanceId,
                                                              String presetId, List<String> cardOrder) {
        return replaceController(scene, controllerInstanceId, presetId, cardOrder, false);
    }

    /** Проверка перед заменой по уже собранной комплектации: текст причины (сейчас — не хватает
     *  портов под занятые) либо {@code null}, если замена пройдёт без потери расключения. */
    public String controllerReplacementProblem(Scene scene, String controllerInstanceId, String presetId,
                                               List<String> cardOrder) {
        ControllerInstance ci = scene != null ? controllerById(scene, controllerInstanceId) : null;
        EquipmentPreset preset = equipmentPresetById(presetId);
        if (ci == null || preset == null) {
            return UiText.get("stageModel", "controller.orTypeMissing");
        }
        return replacementProblem(scene, ci, scratchControllerFor(preset, cardOrder));
    }

    /** Сколько цепочек сцены обслуживает контроллер (основным или резервным портом) — для
     *  предупреждения о сбросе. */
    public int chainsOnController(Scene scene, String controllerInstanceId) {
        ControllerInstance ci = scene != null ? controllerById(scene, controllerInstanceId) : null;
        if (ci == null) {
            return 0;
        }
        int offset = portOffsetOf(scene, ci);
        int count = ci.effectivePortCount();
        int n = 0;
        for (SignalChain c : scene.getSignalChains()) {
            Integer p = c.getPortNumber();
            Integer bp = c.getBackupPortNumber();
            if ((p != null && p > offset && p <= offset + count) || (bp != null && bp > offset && bp <= offset + count)) {
                n++;
            }
        }
        return n;
    }

    /** Подсказка для модульной модели (H-серия): сколько занято портов и какое минимальное число
     *  карт с наибольшим числом Ethernet-портов нужно собрать, чтобы расключение не сломалось.
     *  {@code cardsNeeded == 0} — занятых портов нет (подсказка не нужна); {@code cardsNeeded < 0}
     *  — набрать нужное число портов нельзя (нет выходных Ethernet-карт или упёрлись в лимит
     *  выходных карт модели). */
    public record CardsNeeded(int occupied, int cardsNeeded, int portsPerCard, String cardName,
                              Integer maxOutputCards) {
    }

    public CardsNeeded minimumCardsToKeepWiring(Scene scene, String controllerInstanceId, EquipmentPreset preset) {
        ControllerInstance ci = scene != null ? controllerById(scene, controllerInstanceId) : null;
        if (ci == null) {
            return new CardsNeeded(0, 0, 0, null, null);
        }
        int occupied = occupiedLocalPorts(scene, portOffsetOf(scene, ci), ci.effectivePortCount()).size();
        if (occupied == 0) {
            return new CardsNeeded(0, 0, 0, null, preset.getMaxOutputCards());
        }
        int best = 0;
        String bestName = null;
        for (SchemaCard t : cardTemplatesOf(preset)) {
            ControllerInstance probe = new ControllerInstance(preset.getId(), "");
            probe.setCards(List.of(t));
            int ports = usableLocalPorts(probe).size();
            if (ports > best) {
                best = ports;
                bestName = t.getName();
            }
        }
        if (best == 0) {
            return new CardsNeeded(occupied, -1, 0, null, preset.getMaxOutputCards());
        }
        int needed = (occupied + best - 1) / best;
        Integer limit = preset.getMaxOutputCards();
        if (limit != null && needed > limit) {
            needed = -1;
        }
        return new CardsNeeded(occupied, needed, best, bestName, limit);
    }

    /** Как {@link #replaceController(Scene, String, String, List)}; {@code resetWiringIfShort} —
     *  если у новой комплектации не хватает портов под занятые, не отказывать, а СБРОСИТЬ
     *  цепочки этого контроллера (решение пользователя 2026-10-03: так получается при замене на
     *  модульную модель с малым числом карт). Сбрасываются цепочки, чей основной порт на этом
     *  контроллере (вместе с блоками связей на схеме); у цепочек других контроллеров, чей
     *  резерв лежал на нём, резерв снимается. */
    public java.util.Map<Integer, Integer> replaceController(Scene scene, String controllerInstanceId,
                                                              String presetId, List<String> cardOrder,
                                                              boolean resetWiringIfShort) {
        ControllerInstance ci = scene != null ? controllerById(scene, controllerInstanceId) : null;
        if (ci == null) {
            throw new IllegalArgumentException(UiText.get("stageModel", "controller.missing"));
        }
        EquipmentPreset preset = equipmentPresetById(presetId);
        if (preset == null || preset.getCategory() != SchemaNodeType.CONTROLLER) {
            throw new IllegalArgumentException(UiText.get("stageModel", "controller.noType"));
        }
        ControllerInstance scratch = scratchControllerFor(preset, cardOrder);
        String problem = replacementProblem(scene, ci, scratch);
        boolean shortage = problem != null;
        if (shortage && !resetWiringIfShort) {
            throw new IllegalArgumentException(problem);
        }
        pushUndo(UiText.get("stageActions", "controller.replace"));
        int offset = portOffsetOf(scene, ci);
        int oldCount = ci.effectivePortCount();
        int newCount = scratch.effectivePortCount();
        java.util.Map<Integer, Integer> mapping = shortage ? new java.util.LinkedHashMap<>()
                : planPortMapping(occupiedLocalPorts(scene, offset, oldCount), scratch);
        ControllerInstance oldSnapshot = ci.copy();
        java.util.Set<SignalChain> removedChains = java.util.Collections.newSetFromMap(new java.util.IdentityHashMap<>());
        if (shortage) {
            for (SignalChain c : scene.getSignalChains()) {
                Integer p = c.getPortNumber();
                if (p != null && p > offset && p <= offset + oldCount) {
                    removedChains.add(c);
                }
            }
        }

        // Фаза 1 (до правки): какие связи блоков общей схемы шли к портам этого контроллера
        List<EdgeFix> fixes = new ArrayList<>();
        for (SchemaNode n : scene.getSchemaNodes()) {
            if (n.getMode() != SchemaMode.SIGNAL || n.getType() != SchemaNodeType.CONTROLLER
                    || !ci.getId().equals(n.getControllerInstanceRefId())) {
                continue;
            }
            for (SchemaEdge e : scene.getSchemaEdges()) {
                if (e.getMode() != SchemaMode.SIGNAL) {
                    continue;
                }
                boolean toEnd = n.getId().equals(e.getToNodeId());
                if (!toEnd && !n.getId().equals(e.getFromNodeId())) {
                    continue;
                }
                int[] oldGroup = groupOfPortOnNode(n, toEnd ? e.getToPortId() : e.getFromPortId());
                if (oldGroup == null) {
                    continue;
                }
                String cab = toEnd ? e.getFromCabinetInstanceId() : e.getToCabinetInstanceId();
                SignalChain chain = null;
                boolean backupEnd = false;
                for (SignalChain c : scene.getSignalChains()) {
                    List<String> ids = c.getCabinetInstanceIds();
                    if (cab == null || ids.isEmpty()) {
                        continue;
                    }
                    for (int pass = 0; pass < 2 && chain == null; pass++) {
                        boolean backup = pass == 1;
                        Integer g = backup ? c.getBackupPortNumber() : c.getPortNumber();
                        String endCab = backup ? ids.get(ids.size() - 1) : ids.get(0);
                        if (g == null || !cab.equals(endCab)) {
                            continue;
                        }
                        int[] grp = cardPortGroupForLocalPort(oldSnapshot, g - offset);
                        if (grp != null && grp[0] == oldGroup[0] && grp[1] == oldGroup[1]) {
                            chain = c;
                            backupEnd = backup;
                        }
                    }
                    if (chain != null) {
                        break;
                    }
                }
                fixes.add(new EdgeFix(e, toEnd, n, chain, backupEnd, oldGroup));
            }
        }

        // Номера портов цепочек: считаем ДО правки, применяем после сдвига остальных
        record ChainUpdate(SignalChain chain, Integer port, Integer backup) {
        }
        List<ChainUpdate> updates = new ArrayList<>();
        List<SignalChain> backupsToClear = new ArrayList<>();
        for (SignalChain c : scene.getSignalChains()) {
            if (removedChains.contains(c)) {
                continue;
            }
            Integer p = c.getPortNumber();
            Integer bp = c.getBackupPortNumber();
            boolean backupHere = bp != null && bp > offset && bp <= offset + oldCount;
            if (shortage) {
                if (backupHere) {
                    backupsToClear.add(c);
                }
                continue;
            }
            Integer np = p != null && p > offset && p <= offset + oldCount ? offset + mapping.get(p - offset) : null;
            Integer nb = backupHere ? offset + mapping.get(bp - offset) : null;
            if (np != null || nb != null) {
                updates.add(new ChainUpdate(c, np, nb));
            }
        }

        // Фаза 2: сам контроллер
        ci.setControllerTypeId(preset.getId());
        ci.setCards(scratch.getCards());
        ci.setPortCount(scratch.getPortCount());
        ci.setPortBandwidthMbps(scratch.getPortBandwidthMbps());
        ci.setInputPortCount(scratch.getInputPortCount());
        scene.getSignalChains().removeIf(removedChains::contains);
        for (SignalChain c : backupsToClear) {
            c.setBackupPortNumber(null);
        }
        shiftSceneChainPorts(scene, offset + oldCount, newCount - oldCount);
        for (ChainUpdate u : updates) {
            if (u.port() != null) {
                u.chain().setPortNumber(u.port());
            }
            if (u.backup() != null) {
                u.chain().setBackupPortNumber(u.backup());
            }
        }
        // Резерв по картам привязан к номерам пулов — связки на пулы, которых больше нет, снимаем
        int pools = ci.ethernetPoolCount();
        ci.getCardBackupLinks().keySet().removeIf(k -> k == null || k >= pools);
        for (ControllerInstance other : controllersInScene(scene)) {
            other.getCardBackupLinks().values().removeIf(link -> link != null
                    && ci.getId().equals(link.getControllerId()) && link.getPoolIndex() >= pools);
        }

        // Блоки общей схемы: новые карты и переподключение связей
        for (SchemaNode n : scene.getSchemaNodes()) {
            if (n.getMode() == SchemaMode.SIGNAL && n.getType() == SchemaNodeType.CONTROLLER
                    && ci.getId().equals(n.getControllerInstanceRefId())) {
                String label = n.getLabel() != null && !n.getLabel().isEmpty() ? n.getLabel() : "Контроллер";
                mirrorControllerCardsOntoNode(n, ci, label);
                n.getPortPlacements().clear();
                if (currentScene == scene) {
                    autoFitNodeToPorts(n);
                }
            }
        }
        for (EdgeFix f : fixes) {
            int[] group = f.oldGroup();
            if (f.chain() != null) {
                Integer g = f.backupEnd() ? f.chain().getBackupPortNumber() : f.chain().getPortNumber();
                group = g != null ? cardPortGroupForLocalPort(ci, g - offset) : null;
            }
            if (f.chain() != null && removedChains.contains(f.chain())) {
                group = null;
            }
            String newPortId = null;
            if (group != null && group[0] < f.node().getCards().size()
                    && group[1] < f.node().getCards().get(group[0]).getPorts().size()) {
                newPortId = f.node().getCards().get(group[0]).getPorts().get(group[1]).getId();
            }
            if (newPortId == null) {
                scene.getSchemaEdges().remove(f.edge());
            } else if (f.controllerIsTo()) {
                f.edge().setToPortId(newPortId);
            } else {
                f.edge().setFromPortId(newPortId);
            }
        }
        changed();
        return mapping;
    }

    /** Сдвигает сквозные (сценовые) номера портов уже сохранённых цепочек
     *  сигнала сцены — {@link #portOffsetOf} пересчитывается на лету по
     *  текущему порядку/составу контроллеров сцены, поэтому сохранённый
     *  {@link SignalChain#getPortNumber()} (абсолютный сквозной номер) без
     *  сдвига начинает указывать не на тот контроллер/порт, как только
     *  меняется offset контроллеров, стоящих ПОСЛЕ изменённого (баг-репорт:
     *  "после удаления контроллера из середины списка остальные контроллеры
     *  не переопределяют номера своих портов" — расключение, сделанное на
     *  контроллерах ПОСЛЕ удалённого, съезжало на чужие порты). Цепочки
     *  хранятся на уровне СЦЕНЫ (см. {@link Scene#getSignalChains()} и её
     *  javadoc, Task #78), не по отдельным экранам.
     *
     *  @param fromOffsetExclusive старый offset, ПОСЛЕ которого сдвигаем (порты
     *                             самого изменённого контроллера в диапазон не
     *                             входят — см. вызовы ниже)
     *  @param delta               на сколько сдвинуть (отрицательное при удалении,
     *                             положительное при вставке контроллера не в конец) */
    private void shiftSceneChainPorts(Scene scene, int fromOffsetExclusive, int delta) {
        if (scene == null || delta == 0) {
            return;
        }
        for (SignalChain chain : scene.getSignalChains()) {
            Integer p = chain.getPortNumber();
            if (p != null && p > fromOffsetExclusive) {
                chain.setPortNumber(p + delta);
            }
            Integer bp = chain.getBackupPortNumber();
            if (bp != null && bp > fromOffsetExclusive) {
                chain.setBackupPortNumber(bp + delta);
            }
        }
    }

    private static final java.util.regex.Pattern AUTO_CONTROLLER_LABEL =
            java.util.regex.Pattern.compile("^Контроллер (?:[1-9][0-9]*|\\?)$");

    /** Пересчитывает подписи "Контроллер N" по текущему порядку контроллеров
     *  сцены (см. {@link #controllersInScene(Scene)}) — вызывается после
     *  добавления/удаления, иначе номера не сдвигаются при удалении из
     *  середины списка, а следующее добавление берёт номер по размеру списка
     *  и дублирует уже существующий (баг-репорт: два "Контроллер 7" после
     *  удаления контроллера №4 и добавления нового). У новых экземпляров сверяем
     *  подпись с последней выданной автоматически, чтобы сохранить язык подписи и
     *  ручные переименования. У старых проектов признаком служит формат «Контроллер N». */
    private void renumberControllers(Scene scene) {
        if (scene == null) {
            return;
        }
        int n = 1;
        for (ControllerInstance ci : controllersInScene(scene)) {
            String label = ci.getLabel();
            if (label != null && (ci.getLastAutoLabel() == null
                    ? AUTO_CONTROLLER_LABEL.matcher(label).matches() : ci.getLastAutoLabel().equals(label))) {
                // Keep the language in which the controller was created, even after switching the UI.
                String numbered = label.substring(0, label.lastIndexOf(' ') + 1) + n;
                ci.setLabel(numbered);
                ci.setLastAutoLabel(numbered);
            }
            n++;
        }
    }

    /** Переставляет экран {@code fromIndex} на позицию {@code dropIndex} в списке
     *  экранов сцены (перетаскивание в «Экраны на сцене», см. {@code UiKit
     *  .enableListReorder}) — {@code dropIndex} БЕЗ поправки на то, что сам
     *  перемещаемый экран временно покинет список (та же договорённость, что у
     *  {@code UiKit.enableListReorder}: поправка на "-1" применяется здесь, а не на
     *  стороне UI). Порядок экранов сцены — часть сквозной нумерации портов сигнала
     *  (см. {@link #controllersInScene(Scene)}: контроллеры обходятся экран за
     *  экраном), поэтому переставленным экранам вслед пересчитываются номера портов
     *  ВСЕХ сигнальных цепочек сцены (см. {@link #remapSignalChainPorts}) — иначе
     *  расключение осталось бы физически тем же, но сдвинулось на чужие порты. */
    public void reorderScreens(Scene scene, int fromIndex, int dropIndex) {
        if (scene == null) {
            return;
        }
        List<Screen> screens = scene.getScreens();
        int insertAt = fromIndex < dropIndex ? dropIndex - 1 : dropIndex;
        if (fromIndex < 0 || fromIndex >= screens.size() || insertAt == fromIndex) {
            return;
        }
        List<ControllerInstance> oldOrder = controllersInScene(scene);
        pushUndo(UiText.get("stageActions", "screen.reorder"));
        Screen moved = screens.remove(fromIndex);
        screens.add(Math.max(0, Math.min(insertAt, screens.size())), moved);
        remapSignalChainPorts(scene, oldOrder);
        changed();
    }

    /** Переставляет контроллер {@code fromIndex} (индекс в СКВОЗНОМ, по всей сцене,
     *  списке {@link #controllersInScene(Scene)} — том же, что показывает "Контроллеры
     *  сцены" в SignalStagePanel одним общим списком поверх экранов) на позицию
     *  {@code dropIndex} — та же договорённость по {@code dropIndex}, что у {@link
     *  #reorderScreens}. Контроллер физически хранится под КАКИМ-ТО одним экраном
     *  ({@link Screen#getControllers()}), но это деталь хранения, а не смысловое
     *  свойство (контроллер — общий пул сцены, см. {@link #controllersInScene}) —
     *  поэтому перестановка при необходимости молча переносит контроллер и МЕЖДУ
     *  экранами (снимается с экрана, где физически лежал, и добавляется тому, в
     *  чьих контроллерах окажется по соседству на новой позиции), а не только внутри
     *  списка одного экрана. Пересчитывает сквозную нумерацию портов сигнала (см.
     *  {@link #remapSignalChainPorts}) и подписи "Контроллер N" ({@link
     *  #renumberControllers}), т.к. и то, и другое следует за этим же порядком. */
    public void reorderControllerInScene(Scene scene, int fromIndex, int dropIndex) {
        if (scene == null) {
            return;
        }
        List<ControllerInstance> oldOrder = controllersInScene(scene);
        int insertAt = fromIndex < dropIndex ? dropIndex - 1 : dropIndex;
        if (fromIndex < 0 || fromIndex >= oldOrder.size() || insertAt == fromIndex) {
            return;
        }
        ControllerInstance moved = oldOrder.get(fromIndex);
        Screen ownerScreen = screenOwningController(scene, moved);
        if (ownerScreen == null) {
            return;
        }
        pushUndo(UiText.get("stageActions", "controller.reorder"));
        ownerScreen.getControllers().remove(moved);
        List<ControllerInstance> withoutMoved = controllersInScene(scene);
        insertAt = Math.max(0, Math.min(insertAt, withoutMoved.size()));
        Screen targetScreen;
        int localIndex;
        if (withoutMoved.isEmpty()) {
            targetScreen = ownerScreen;
            localIndex = 0;
        } else if (insertAt >= withoutMoved.size()) {
            Screen lastOwner = screenOwningController(scene, withoutMoved.get(withoutMoved.size() - 1));
            targetScreen = lastOwner != null ? lastOwner : ownerScreen;
            localIndex = targetScreen.getControllers().size();
        } else {
            ControllerInstance atPos = withoutMoved.get(insertAt);
            Screen atPosOwner = screenOwningController(scene, atPos);
            targetScreen = atPosOwner != null ? atPosOwner : ownerScreen;
            localIndex = targetScreen.getControllers().indexOf(atPos);
        }
        targetScreen.getControllers().add(localIndex, moved);
        remapSignalChainPorts(scene, oldOrder);
        renumberControllers(scene);
        changed();
    }

    private Screen screenOwningController(Scene scene, ControllerInstance ci) {
        for (Screen s : scene.getScreens()) {
            if (s.getControllers().contains(ci)) {
                return s;
            }
        }
        return null;
    }

    /** Пересчитывает {@link SignalChain#getPortNumber()}/{@link
     *  SignalChain#getBackupPortNumber()} ВСЕЙ сцены после того, как порядок
     *  контроллеров (сквозная нумерация портов, см. {@link #controllersInScene})
     *  изменился — переставили экраны ({@link #reorderScreens}) или сами контроллеры
     *  ({@link #reorderControllerInScene}). Каждый СТАРЫЙ сквозной номер порта
     *  резолвится в (контроллер, локальный порт) по {@code oldOrder} (порядок ДО
     *  перестановки), затем переводится в НОВЫЙ сквозной номер по ТЕКУЩЕМУ (уже
     *  переставленному) порядку контроллеров — так расключение остаётся физически
     *  тем же (тот же контроллер, тот же локальный порт), меняются только номера. */
    private void remapSignalChainPorts(Scene scene, List<ControllerInstance> oldOrder) {
        java.util.Map<ControllerInstance, Integer> oldOffsets = controllerOffsets(oldOrder);
        java.util.Map<ControllerInstance, Integer> newOffsets = controllerOffsets(controllersInScene(scene));
        for (SignalChain c : scene.getSignalChains()) {
            Integer p = c.getPortNumber();
            if (p != null) {
                c.setPortNumber(remapSceneWidePort(p, oldOrder, oldOffsets, newOffsets));
            }
            Integer bp = c.getBackupPortNumber();
            if (bp != null) {
                c.setBackupPortNumber(remapSceneWidePort(bp, oldOrder, oldOffsets, newOffsets));
            }
        }
    }

    private java.util.Map<ControllerInstance, Integer> controllerOffsets(List<ControllerInstance> order) {
        java.util.Map<ControllerInstance, Integer> offsets = new java.util.LinkedHashMap<>();
        int offset = 0;
        for (ControllerInstance ci : order) {
            offsets.put(ci, offset);
            offset += ci.effectivePortCount();
        }
        return offsets;
    }

    /** {@code oldPort} не найден ни у одного контроллера {@code oldOrder} (ручной
     *  порт без контроллеров сцены) — возвращается БЕЗ изменений. */
    private Integer remapSceneWidePort(int oldPort, List<ControllerInstance> oldOrder,
            java.util.Map<ControllerInstance, Integer> oldOffsets, java.util.Map<ControllerInstance, Integer> newOffsets) {
        for (ControllerInstance ci : oldOrder) {
            int offset = oldOffsets.get(ci);
            int count = ci.effectivePortCount();
            if (oldPort > offset && oldPort <= offset + count) {
                Integer newOffset = newOffsets.get(ci);
                return newOffset != null ? newOffset + (oldPort - offset) : oldPort;
            }
        }
        return oldPort;
    }

    /** Контроллер, которому принадлежит порт {@code port} (порты нумеруются подряд
     *  по всем контроллерам СЦЕНЫ экрана: 1..N1 — первый, N1+1..N1+N2 — второй и
     *  т.д.); null — контроллеров в сцене нет (порты вручную) или порт вне диапазона. */
    public ControllerInstance controllerForPort(Screen screen, int port) {
        return controllerForPortInScene(sceneContaining(screen), port);
    }

    /** Как {@link #controllerForPort(Screen, int)}, но по сцене напрямую — нужен
     *  местам вроде {@link #autoPopulateSchema}, у которых нет конкретного
     *  {@link Screen} под рукой (порт — сквозное сценовое понятие, см.
     *  {@link #controllersInScene}, цепочка физически может лежать на любом экране). */
    ControllerInstance controllerForPortInScene(Scene scene, int port) {
        int offset = 0;
        for (ControllerInstance ci : controllersInScene(scene)) {
            int count = ci.effectivePortCount();
            if (port > offset && port <= offset + count) {
                return ci;
            }
            offset += count;
        }
        return null;
    }

    /**
     * Назначает/снимает для контроллера {@code mainId} резервный контроллер
     * {@code backupId}, который целиком подхватывает сигнал при отказе основного —
     * один контроллер полностью дублирует все порты другого (в отличие от
     * {@link #setSignalBackupPortLink}, где резерв назначается отдельному порту).
     * Оба контроллера ищутся по всей СЦЕНЕ экрана, не только по нему самому.
     *
     * <p>Баг-репорт: "если контроллер назначается бекапным для другого, то порты
     * основного все еще не знают, что порты бекапного контроллера становятся их
     * бекапными, из-за этого ломается схема рисования схем" — раньше этот метод
     * только проставлял {@code backupControllerId}, а {@link SignalChain
     * #getBackupPortNumber()} на уже существующих цепочках основного контроллера
     * оставался {@code null} (см. {@link #applyControllerLevelBackupPort}, которую
     * вызывает {@link #addSignalChain} только для НОВЫХ цепочек). Теперь при
     * установке связки backupPortNumber пересчитывается на всех уже существующих
     * цепочках основного контроллера сразу; при снятии связки — сбрасывается на
     * тех из них, что указывали именно на порт СТАРОГО резервного контроллера
     * (а не на независимый ручной резерв через {@link #setSignalBackupPortLink}).
     */
    public void setControllerBackupLink(Screen screen, String mainId, String backupId) {
        Scene scene = sceneContaining(screen);
        ControllerInstance main = controllerById(scene, mainId);
        if (main == null) {
            throw new IllegalArgumentException(UiText.get("stageActions", "backup.noPrimary"));
        }
        if (backupId != null) {
            if (backupId.equals(mainId)) {
                throw new IllegalArgumentException(UiText.get("stageModel", "controller.same"));
            }
            ControllerInstance backup = controllerById(scene, backupId);
            if (backup == null) {
                throw new IllegalArgumentException(UiText.get("stageActions", "backup.missingController"));
            }
            if (backup.getBackupControllerId() != null) {
                throw new IllegalArgumentException(UiText.get("stageModel", "controller.inUse"));
            }
            int offset = portOffsetOf(scene, backup);
            int count = backup.effectivePortCount();
            // По всей сцене, а не только screen.getSignalChains() — цепочка на порту
            // резервируемого контроллера могла быть построена (и физически храниться,
            // до Task #78 — привязанной к экрану, где она была ЗАВЕРШЕНА) при
            // просмотре ЛЮБОГО экрана сцены, не только этого.
            for (SignalChain c : scene.getSignalChains()) {
                if (c.getPortNumber() != null && c.getPortNumber() > offset && c.getPortNumber() <= offset + count
                        && !c.getCabinetInstanceIds().isEmpty()) {
                    throw new IllegalArgumentException(UiText.get("stageModel", "controller.hasChain", c.getPortNumber()));
                }
            }
        }
        pushUndo(UiText.get("stageActions", "controller.backup"));
        String oldBackupId = main.getBackupControllerId();
        main.setBackupControllerId(backupId);
        int mainOffset = portOffsetOf(scene, main);
        int mainCount = main.effectivePortCount();
        ControllerInstance oldBackup = oldBackupId != null ? controllerById(scene, oldBackupId) : null;
        int oldBackupOffset = oldBackup != null ? portOffsetOf(scene, oldBackup) : 0;
        int oldBackupCount = oldBackup != null ? oldBackup.effectivePortCount() : 0;
        for (SignalChain c : scene.getSignalChains()) {
            if (c.isBackup() || c.getPortNumber() == null) {
                continue;
            }
            int p = c.getPortNumber();
            if (p <= mainOffset || p > mainOffset + mainCount) {
                continue;
            }
            if (backupId != null) {
                applyControllerLevelBackupPort(scene, c, p);
            } else if (oldBackup != null && c.getBackupPortNumber() != null) {
                int bp = c.getBackupPortNumber();
                if (bp > oldBackupOffset && bp <= oldBackupOffset + oldBackupCount) {
                    c.setBackupPortNumber(null);
                }
            }
        }
        changed();
    }

    private ControllerInstance controllerById(Scene scene, String id) {
        for (ControllerInstance ci : controllersInScene(scene)) {
            if (ci.getId().equals(id)) {
                return ci;
            }
        }
        return null;
    }

    /** Метка (обычно "Контроллер N") реального экземпляра контроллера сцены по
     *  {@code controllerInstanceId} — нужна узлам общей схемы (см. {@link
     *  SchemaNode#getControllerInstanceRefId()}), чтобы подписать блок тем же
     *  обозначением, что использует легенда портов ({@link
     *  #signalPortLegendLines(Scene)}) — иначе визуально сопоставить блок на холсте
     *  со строкой легенды нечем: подпись узла — отдельное, свободно редактируемое
     *  поле ("MCTRL4k" и т.п.), не совпадающее с меткой контроллера напрямую. {@code
     *  null} — экземпляр не найден (удалён) или {@code controllerInstanceId == null}. */
    public String controllerInstanceLabel(Scene scene, String controllerInstanceId) {
        if (controllerInstanceId == null) {
            return null;
        }
        ControllerInstance ci = controllerById(scene, controllerInstanceId);
        return ci != null ? ci.getLabel() : null;
    }

    /** Смещение первого порта {@code target} в сквозной сценовой нумерации (см.
     *  {@link #controllersInScene}) — публичный, т.к. нужен
     *  {@link NovaLctControllerResolver} для контроллер-центричного экспорта, где
     *  известен КОНКРЕТНЫЙ контроллер сразу, без промежуточного {@link Screen}. */
    public int portOffsetOf(Scene scene, ControllerInstance target) {
        int offset = 0;
        for (ControllerInstance ci : controllersInScene(scene)) {
            if (ci == target) {
                return offset;
            }
            offset += ci.effectivePortCount();
        }
        return offset;
    }

    /** Публичная версия {@link #portOffsetOf(Scene, ControllerInstance)} для UI —
     *  нужна, чтобы показать/расключать порты КОНКРЕТНОГО выбранного контроллера
     *  локальными номерами (1..N), а не суммарным сквозным номером по сцене (см.
     *  Task #73: суммирование портов по всем контроллерам сцены сильно дизориентирует). */
    public int portOffsetOf(Screen screen, ControllerInstance target) {
        return portOffsetOf(sceneContaining(screen), target);
    }

    /** true, если этот контроллер уже назначен чьим-то резервным (backupControllerId
     *  другого контроллера) — такой контроллер целиком отдан под подхват сигнала
     *  основного и не должен получать собственную независимую прописку портов. */
    public boolean isControllerReservedAsBackup(Screen screen, String controllerInstanceId) {
        for (ControllerInstance ci : controllersInScene(sceneContaining(screen))) {
            if (controllerInstanceId.equals(ci.getBackupControllerId())) {
                return true;
            }
        }
        return false;
    }

    /** Суммарное число портов сигнала: по контроллерам, добавленным в СЦЕНУ этого
     *  экрана (если они есть), иначе — по вручную заданному signalPortCount. */
    public int effectiveSignalPortCount(Screen screen) {
        List<ControllerInstance> all = controllersInScene(sceneContaining(screen));
        if (all.isEmpty()) {
            return screen.getSignalPortCount();
        }
        int total = 0;
        for (ControllerInstance ci : all) {
            total += ci.effectivePortCount();
        }
        return Math.max(total, 1);
    }

    // ---- projects ----

    public Project addProject(String name) {
        Project p = new Project(name);
        workspace.getProjects().add(p);
        changed();
        return p;
    }

    /** Full independent local copy (API-001). Construct and remap first, then add once; preserve selection/undo.
     * Library entries and media files stay referenced, while all project-owned objects receive fresh ids.
     * A copy is never linked to the original cloud revision. Project creation has no scene-level undo. */
    public Project duplicateProject(Project source, String name) {
        if (!workspace.getProjects().contains(source)) throw new IllegalArgumentException(modelMessage("project.missing"));
        Project copy = ProjectCopies.copy(source, name);
        workspace.getProjects().add(copy);
        changed();
        return copy;
    }

    public void deleteProject(Project p) {
        workspace.getProjects().remove(p);
        if (currentProject == p) {
            currentProject = null;
            currentScene = null;
            currentScreen = null;
            undoStack.clear(); redoStack.clear();
        }
        changed();
    }

    /** Project metadata is outside scene undo. Explicit target keeps another open project selected. */
    public void updateProject(Project project, String name, String description) {
        if (!workspace.getProjects().contains(project)) throw new IllegalArgumentException(modelMessage("project.missing"));
        project.setName(name);
        project.setDescription(description);
        project.setUpdatedAt(System.currentTimeMillis());
        changed();
    }

    /** Проект, скачанный из облачного архива (см. CloudProjectsDialog) — всегда
     *  свежий id, а не id из архива, иначе скачивание того же облачного проекта
     *  повторно (или на другой машине, где уже есть локальная копия) столкнулось
     *  бы с существующим локальным id; вложенные id сцен/экранов внутри не трогаем. */
    public Project importProject(Project incoming) {
        incoming.setId(java.util.UUID.randomUUID().toString());
        ensureSchemaSheets(incoming);
        pruneUnknownChainUnits(incoming);
        normalizeStructureCells(List.of(incoming));
        workspace.getProjects().add(incoming);
        changed();
        return incoming;
    }

    /** Убирает проект из рабочего списка в локальный архив (см. ui.LocalArchiveDialog/
     *  store.LocalArchiveStore) — файл архива должен быть УЖЕ записан на диск
     *  вызывающей стороной ДО этого вызова (тот же порядок, что и у скачивания из
     *  облака наоборот), иначе при сбое записи проект бы просто исчез, не попав в
     *  архив. Механически совпадает с {@link #deleteProject}, но означает не удаление
     *  данных, а перемещение — сам проект здесь не трогаем. */
    public void removeProjectForArchive(Project p) {
        workspace.getProjects().remove(p);
        if (currentProject == p) {
            currentProject = null;
            currentScene = null;
            currentScreen = null;
            undoStack.clear(); redoStack.clear();
        }
        changed();
    }

    /** Возвращает проект из локального архива обратно в рабочий список — С ТЕМ ЖЕ
     *  id, с которым он туда попал (в отличие от {@link #importProject}: это не
     *  чужая скачанная копия, а тот же самый локальный проект, коллизий id при
     *  извлечении не бывает). После этого вызова файл архива уже не нужен —
     *  {@code LocalArchiveDialog} удаляет его отдельно через LocalArchiveStore. */
    public Project restoreProjectFromArchive(Project p) {
        ensureSchemaSheets(p);
        pruneUnknownChainUnits(p);
        normalizeStructureCells(List.of(p));
        workspace.getProjects().add(p);
        changed();
        return p;
    }

    /** Проект только что впервые сохранён в облако (см. CloudProjectsDialog.upload) —
     *  запоминаем id и ревизию локально, чтобы следующее сохранение уже слало
     *  правильную baseRevision, а не создавало дубликат в облаке. */
    public void linkProjectToCloud(Project p, String cloudId, int revision) {
        p.setCloudId(cloudId);
        p.setCloudRevision(revision);
        changed();
    }

    /** Локальная копия обновлена после успешного сохранения/скачивания — новая
     *  ревизия, на которой она теперь основана (см. class-javadoc Project.cloudRevision). */
    public void updateProjectCloudRevision(Project p, int revision) {
        p.setCloudRevision(revision);
        changed();
    }

    // ---- scenes ----

    public Scene addScene(String name) {
        if (currentProject == null) {
            throw new IllegalStateException(modelMessage("project.select"));
        }
        return addScene(currentProject, name);
    }

    /** Create in an explicitly named project without selecting it (agent working in the background). */
    public Scene addScene(Project project, String name) {
        if (!workspace.getProjects().contains(project)) throw new IllegalArgumentException(modelMessage("project.missing"));
        Scene s = new Scene(name);
        s.setOrderIndex(project.getScenes().stream().mapToInt(Scene::getOrderIndex).max().orElse(-1) + 1);
        SchemaSheetMigration.ensure(s); // по листу «Схема питания»/«Схема сигнала» сразу
        project.getScenes().add(s);
        project.setUpdatedAt(System.currentTimeMillis());
        changed();
        return s;
    }

    public Scene duplicateScene(Scene source, Project target, String name) {
        if (!workspace.getProjects().contains(target) || workspace.getProjects().stream().noneMatch(p -> p.getScenes().contains(source)))
            throw new IllegalArgumentException(modelMessage("scene.orProjectMissing"));
        Scene copy = ProjectCopies.copyScene(source, name);
        copy.setOrderIndex(target.getScenes().stream().mapToInt(Scene::getOrderIndex).max().orElse(-1) + 1);
        target.getScenes().add(copy);
        target.setUpdatedAt(System.currentTimeMillis());
        changed();
        return copy;
    }

    /** Renaming/reordering scenes is project metadata, not a scene edit. Validate before mutating any field. */
    public void updateScene(Project owner, Scene scene, String name, Integer orderIndex) {
        if (!workspace.getProjects().contains(owner) || !owner.getScenes().contains(scene)) throw new IllegalArgumentException(modelMessage("scene.notInProject"));
        if (orderIndex != null && (orderIndex < 0 || orderIndex >= owner.getScenes().size())) throw new IllegalArgumentException(modelMessage("scene.orderIndex"));
        scene.setName(name);
        if (orderIndex != null) {
            List<Scene> ordered = new ArrayList<>(owner.getScenes());
            ordered.sort(java.util.Comparator.comparingInt(Scene::getOrderIndex));
            ordered.remove(scene); ordered.add(orderIndex, scene);
            for (int i = 0; i < ordered.size(); i++) ordered.get(i).setOrderIndex(i);
            owner.setScenes(ordered);
        }
        owner.setUpdatedAt(System.currentTimeMillis());
        changed();
    }

    public void deleteScene(Scene s) {
        if (currentProject == null) {
            return;
        }
        deleteScene(currentProject, s);
    }

    public void deleteScene(Project owner, Scene s) {
        if (!workspace.getProjects().contains(owner) || !owner.getScenes().contains(s)) throw new IllegalArgumentException(modelMessage("scene.notInProject"));
        owner.getScenes().remove(s);
        owner.getVehicleCaseCustomSceneIds().remove(s.getId());
        owner.setUpdatedAt(System.currentTimeMillis());
        if (currentScene == s) {
            currentScene = null;
            currentScreen = null;
            undoStack.clear(); redoStack.clear();
            currentSchemaSheetIds.clear();
        }
        changed();
    }

    // ---- screens ----

    /**
     * Добавляет экран, автоматически размещая его правее уже существующих на сцене
     * (без наложения) — по умолчанию новые экраны иначе оказались бы все в (0,0).
     */
    public Screen addScreenAutoPosition(String name, String cabinetTypeId, int rows, int cols) {
        double[] pos = suggestedNextPosition(cabinetTypeId, cols);
        return addScreen(name, cabinetTypeId, rows, cols, pos[0], pos[1]);
    }

    /** Предлагаемая позиция (X, Y мм) для нового экрана — правее уже существующих
     *  на текущей сцене, без наложения. Используется для предзаполнения диалога
     *  создания экрана. */
    public double[] suggestedNextPosition(String cabinetTypeId, int cols) {
        return suggestedNextPosition(currentScene);
    }

    private double[] suggestedNextPosition(Scene scene) {
        if (scene == null || scene.getScreens().isEmpty()) {
            return new double[]{0, 0};
        }
        double gapMm = 200;
        double maxRight = 0;
        for (Screen s : scene.getScreens()) {
            CabinetType t = workspace.cabinetTypeById(s.getCabinetTypeId());
            if (t == null) {
                continue;
            }
            double right = s.getPosXMm() + s.getCols() * t.getWidthMm();
            maxRight = Math.max(maxRight, right);
        }
        return new double[]{maxRight + gapMm, 0};
    }

    public Screen addScreen(String name, String cabinetTypeId, int rows, int cols, double posX, double posY) {
        return addScreen(name, cabinetTypeId, rows, cols, posX, posY, ScreenMountType.RIGGED);
    }

    /** Способ монтажа задаётся СРАЗУ при создании (запрос пользователя: "при
     *  создании экрана тип монтажа выбирать сразу, а не только при
     *  корректировке параметров экрана" — см. {@code
     *  ui.NewScreenDialog#mountTypeField}), не только позже через {@link
     *  #updateScreenMount}. {@code null} — тот же дефолт {@link
     *  ScreenMountType#RIGGED}, что и раньше у 6-аргументного overload'а (тот
     *  делегирует сюда, оставлен ради существующих вызывающих мест —
     *  многочисленные тесты, которым способ монтажа не важен). */
    public Screen addScreen(String name, String cabinetTypeId, int rows, int cols, double posX, double posY,
                             ScreenMountType mountType) {
        if (currentScene == null) {
            throw new IllegalStateException(UiText.get("stageActions", "scene.required"));
        }
        if (workspace.cabinetTypeById(cabinetTypeId) == null) {
            throw new IllegalArgumentException(UiText.get("stageModel", "screen.pickCabinet"));
        }
        Screen scr = buildNewScreen(currentScene, name, cabinetTypeId, rows, cols, posX, posY, mountType);
        currentScene.getScreens().add(scr);
        changed();
        return scr;
    }

    /** Собирает новый экран сцены (без добавления в список): стартовые значения
     *  сцены (см. ScreenDefaults, кнопка «Параметры по умолчанию» в
     *  SetupStagePanel) — ПЕРЕД явными параметрами ниже, чтобы конкретный выбор
     *  диалога создания экрана (кабинет/сетка/позиция/способ монтажа) всегда
     *  побеждал. cabinetTypeId/mountType в ScreenDefaults#applyTo намеренно не
     *  входят — см. javadoc ScreenDefaults. */
    private Screen buildNewScreen(Scene scene, String name, String cabinetTypeId, int rows, int cols,
                                   double posX, double posY, ScreenMountType mountType) {
        Screen scr = new Screen();
        ScreenDefaults defaults = scene.getScreenDefaults();
        if (defaults != null) {
            defaults.applyTo(scr);
        }
        scr.setName(name);
        scr.setCabinetTypeId(cabinetTypeId);
        scr.setRows(rows);
        scr.setCols(cols);
        scr.setPosXMm(posX);
        scr.setPosYMm(posY);
        scr.setMountType(mountType != null ? mountType : ScreenMountType.RIGGED);
        ScreenLogic.buildGrid(scr);
        scr.setRiggingPointsCount(ScreenLogic.suggestRiggingPoints(scr, typeOf(scr), workspace));
        return scr;
    }

    public void updateScreenGrid(Screen screen, String name, String cabinetTypeId, int rows, int cols) {
        if (workspace.cabinetTypeById(cabinetTypeId) == null) {
            throw new IllegalArgumentException(UiText.get("stageModel", "screen.pickCabinet"));
        }
        Scene owner = sceneContaining(screen);
        if (owner == currentScene && owner != null && batchDepth == 0) {
            if (screen != currentScreen) undoExtraScreens = List.of(screen);
            pushUndo(UiText.get("stageActions", "screen.grid"));
        }
        ScreenLogic.resizeGrid(screen, rows, cols, owner, typeOf(screen));
        screen.setName(name);
        screen.setCabinetTypeId(cabinetTypeId);
        // Смена сетки/типа экрана: ячейки за краем и ячейки, переставшие быть модулями, уходят из карт и блоков.
        reconcileModules(screen);
        resyncPowerSockets(screen);
        resyncSignalSockets(screen);
        changed();
    }

    public void updateScreenPosition(Screen screen, double posX, double posY) {
        pushUndo(UiText.get("stageActions", "screen.move"));
        screen.setPosXMm(posX);
        screen.setPosYMm(posY);
        changed();
    }

    /** Свободные примечания к экрану (см. {@link Screen#getNotes()}) — независимо
     *  от способа монтажа, в отличие от {@link #updateScreenMount}/{@link
     *  #updateScreenStructure}, чьи заметки видны только при соответствующем
     *  {@code mountType} (баг-репорт: "для экранов сейчас негде писать
     *  примечания"). */
    public void updateScreenNotes(Screen screen, String notes) {
        pushUndo(UiText.get("stageActions", "screen.notes"));
        screen.setNotes(notes);
        changed();
    }

    /** Способ монтажа + количество/заметки точек подвеса (см. {@link RiggingCalc}
     *  для авторасчёта распределения нагрузки) + требуемый минимальный коэффициент
     *  запаса прочности сертификации оборудования и грузоподъёмность (WLL, кг)
     *  реально выбранной лебёдки/тали — null, если ещё не выбрана (расчёт тогда
     *  только показывает нагрузку, без проверки превышения). {@code riggingHoistTypeId} —
     *  FK на библиотечный {@link HoistType} (см. {@link RiggingCalc#effectiveHoistCapacityKg}),
     *  {@code null} — оборудование не выбрано из каталога, используется
     *  {@code riggingHoistCapacityKg} напрямую (ручной ввод/fallback для старых проектов). */
    public void updateScreenMount(Screen screen, ScreenMountType mountType, int riggingPointsCount,
                                   String riggingNotes, double riggingSafetyFactorMin, Double riggingHoistCapacityKg,
                                   String riggingHoistTypeId) {
        pushUndo(UiText.get("stageActions", "rigging.edit"));
        screen.setMountType(mountType);
        screen.setRiggingPointsCount(Math.max(0, riggingPointsCount));
        screen.setRiggingNotes(riggingNotes);
        screen.setRiggingSafetyFactorMin(riggingSafetyFactorMin);
        screen.setRiggingHoistCapacityKg(riggingHoistCapacityKg);
        screen.setRiggingHoistTypeId(riggingHoistTypeId);
        changed();
    }

    /** Параметры фермы подвеса (см. {@link TrussCalc}, RIGGING_CALC_NOTES.md) — отдельный
     *  метод-сосед {@link #updateScreenMount}, тем же принципом, что и {@link
     *  #updateScreenStructure} для полей конструктива. {@code trussLengthMmOverride <= 0}
     *  трактуется как "авто" (сбрасывается в {@code null} — см. {@link
     *  TrussCalc#effectiveTrussLengthMm}). {@code manualLeftOffsetMm} персистится только
     *  при {@code symmetricOffset == false} — иначе устаревшее ручное число не должно
     *  молча "проснуться", если пользователь позже снова снимет галочку симметрии. */
    public void updateScreenTruss(Screen screen, String trussProfileId, Double trussLengthMmOverride,
                                   boolean symmetricOffset, Double manualLeftOffsetMm, String trussNotes) {
        pushUndo(UiText.get("stageActions", "truss.edit"));
        screen.setRiggingTrussProfileId(trussProfileId);
        screen.setRiggingTrussLengthMm(trussLengthMmOverride != null && trussLengthMmOverride > 0
                ? trussLengthMmOverride : null);
        screen.setRiggingTrussSymmetricOffset(symmetricOffset);
        screen.setRiggingTrussManualLeftOffsetMm(symmetricOffset ? null : manualLeftOffsetMm);
        screen.setRiggingTrussNotes(trussNotes);
        changed();
    }

    /** Параметры наземного конструктива (см. {@link StructureCalc}, STRUCTURE_CALC_NOTES.md)
     *  — все числа/FK-поля, осмысленные только при {@code mountType == STRUCTURE}, тем же
     *  единым вызовом, что и {@link #updateScreenMount} для rigging-полей. Phase 2.1 — объёмная
     *  башня: {@code peremychkaLevels}/{@code extendedBaseSections} заменили прежние
     *  {@code horizontalBraceRows}/расчёт ветра (см. {@code StructureCalc} class-javadoc). Round
     *  4 — параметр {@code includeBaseFrame} убран целиком: опорная рама теперь ВСЕГДА строится
     *  (прямое указание пользователя — "опорные рамы должны быть всегда"), больше не вкл/выкл.
     *  Round 5 — добавлен {@code backRowSegments}: задний ряд (row=1) теперь короткий (~1-2м),
     *  независимый от {@code verticalFramesPerTower} переднего ряда (см. {@code StructureCalc
     *  #suggestBackRowSegments}). Round 10 — "ядро" базовой рамы больше не одна секция
     *  произвольного размера, а целое число каталожных модулей (Round 19 зафиксировала это
     *  число константой {@code StructureCalc#CORE_BASE_SECTION_COUNT}, не зависящей от габаритов
     *  рамы — см. её javadoc). Round 16 — отдельный {@code shortFrameTypeId}-параметр убран
     *  целиком (баг-репорт: "уберём короткие рамы, переделываем всё под обычные") — перемычка/
     *  база/усилительные рамы теперь берут габариты из ЭТОГО ЖЕ {@code frameTypeId}, см.
     *  {@code ui.Structure3DPanel#computeGeometry}.
     *
     * <p><b>2026-08-19 — {@code towerSpacingMm} убран, {@code extendedBaseSections(int)}
     *  заменён на {@code baseExtensionMm(double)}, добавлен {@code ballastRatio}</b>: шаг башен
     *  оказался параметром, ни на что не влияющим в итоговой ведомости материалов (см. {@code
     *  StructureCalc#DEFAULT_TOWER_SPACING_MM} за полным обоснованием) — убран целиком, больше
     *  не персистится. Число секций выноса базы теперь ВЫВОДИТСЯ здесь из ручного «выноса» в
     *  мм ({@link StructureCalc#extendedBaseSectionsFromOverhang}, которая сама вычитает
     *  обязательный модуль {@code StructureCalc#CORE_BASE_SECTION_COUNT} — введённое значение
     *  включает в себя обязательную часть, не идёт сверх неё, см. её javadoc) через {@code
     *  frameW}, переиспользуемый ниже без повторного вычисления. Коэффициент балласта
     *  персистится напрямую на
     *  {@link Screen#setStructureBallastRatio}, в генерацию ячеек не участвует (используется
     *  только в {@code StructureCalc#compute}). */
    public void updateScreenStructure(Screen screen, double towerHeightMm,
                                       int towerCount, int verticalFramesPerTower, int backRowSegments,
                                       int peremychkaLevels, double baseExtensionMm, double ballastRatio,
                                       String frameTypeId, String cupTypeId, String ballastTypeId,
                                       double screenElevationMm, String notes) {
        updateScreenStructure(screen, towerHeightMm, towerCount, verticalFramesPerTower, backRowSegments,
                peremychkaLevels, baseExtensionMm, ballastRatio, frameTypeId, cupTypeId, ballastTypeId,
                screenElevationMm, notes, screen.getStructureCurveType(), screen.getStructureCurveRadiusMm(),
                screen.isStructureCurveByAngle(), screen.getStructureTowerGapMm(),
                screen.getStructureSeparateTowerCount());
    }

    /** То же, плюс форма экрана и раздельные башни (запрос 2026-10-01, см. {@link
     *  StructureCurveMath}) — одной записью отмены. Прежняя 13-аргументная версия делегирует
     *  сюда с ТЕКУЩИМИ значениями экрана, т.е. для прямого экрана с зазором 0 (значения по
     *  умолчанию) всё считается ровно как раньше.
     *
     * <p><b>Число башен</b>: в раздельном режиме ({@link StructureCurveMath#separateTowers})
     *  параметр {@code towerCount} (число СТОЛБОВ стены, его по-прежнему предлагает {@link
     *  StructureCalc#suggestTowerCount}) игнорируется — столбов ставится {@code 2 × n}, где
     *  {@code n} — {@code separateTowerCount} пользователя или, если там 0, авто-подбор {@link
     *  StructureCurveMath#suggestTowerCount}; {@code Screen.structureTowerCount} сохраняет
     *  именно число столбов (как и раньше — его читают 3D-панель и регенерация).
     *
     * <p><b>Смена режима «стена» ↔ «раздельные башни»</b> (багфикс 2026-10-01): ячейки строятся
     *  заново, ручные правки другого режима не переносятся (см. {@link
     *  ScreenLogic#clearStructureCells}); пересчёт внутри режима по-прежнему их сохраняет. */
    public void updateScreenStructure(Screen screen, double towerHeightMm,
                                       int towerCount, int verticalFramesPerTower, int backRowSegments,
                                       int peremychkaLevels, double baseExtensionMm, double ballastRatio,
                                       String frameTypeId, String cupTypeId, String ballastTypeId,
                                       double screenElevationMm, String notes,
                                       ScreenCurveType curveType, double curveRadiusMm, boolean curveByAngle,
                                       double towerGapMm, int separateTowerCount) {
        updateScreenStructure(screen, towerHeightMm, towerCount, verticalFramesPerTower, backRowSegments,
                peremychkaLevels, baseExtensionMm, ballastRatio, frameTypeId, cupTypeId, ballastTypeId,
                screenElevationMm, notes, curveType, curveRadiusMm, curveByAngle, towerGapMm, separateTowerCount,
                screen.getStructurePeremychkaIntervalMm());
    }

    /** То же + интервал авто-расстановки перемычек, мм (запрос 2026-10-22, поле «Интервал перемычек» формы
     *  расчёта; по умолчанию 1500). Интервал изменился — перемычки строятся заново по новому интервалу
     *  (ручная расстановка перемычек сбрасывается; Ctrl+Z вернёт), иначе пересчёт их сохраняет. */
    public void updateScreenStructure(Screen screen, double towerHeightMm,
                                       int towerCount, int verticalFramesPerTower, int backRowSegments,
                                       int peremychkaLevels, double baseExtensionMm, double ballastRatio,
                                       String frameTypeId, String cupTypeId, String ballastTypeId,
                                       double screenElevationMm, String notes,
                                       ScreenCurveType curveType, double curveRadiusMm, boolean curveByAngle,
                                       double towerGapMm, int separateTowerCount, double peremychkaIntervalMm) {
        pushUndo(UiText.get("stageActions", "structure.edit"));
        applyScreenStructure(screen, towerHeightMm, towerCount, verticalFramesPerTower, backRowSegments,
                peremychkaLevels, baseExtensionMm, ballastRatio, frameTypeId, cupTypeId, ballastTypeId,
                screenElevationMm, notes, curveType, curveRadiusMm, curveByAngle, towerGapMm, separateTowerCount,
                peremychkaIntervalMm);
        changed();
    }

    /** Ползунки 3D-редактора конструктива (запрос 2026-10-01: «радиус, зазор и количество башен
     *  … ползунками»): тот же пересчёт, что {@link #updateScreenStructure}, но запись отмены —
     *  ОДНА на жест перетаскивания. {@code gestureStart} (первое событие жеста) кладёт снимок
     *  «до жеста» в стек отмены, остальные шаги считают поверх живого экрана без новых записей;
     *  Ctrl+Z после отпускания возвращает состояние до начала перетаскивания целиком.
     *  Промежуточные шаги только оповещают слушателей (3D и форма перерисовываются), а файл
     *  рабочей области пишется один раз — на {@code gestureEnd}: иначе каждое событие ползунка
     *  перезаписывало бы весь workspace.json. Одиночный щелчок по шкале — оба флага сразу.
     *  Почему не «считать на копии, а сохранить по отпусканию»: 3D-панель рисует модель, а
     *  пересчёт ячеек (merge-not-overwrite) должен идти от тех же данных, что и итог, — иначе
     *  картинка во время перетаскивания расходилась бы с результатом. */
    public void updateScreenStructureLive(Screen screen, boolean gestureStart, boolean gestureEnd,
                                           double towerHeightMm,
                                           int towerCount, int verticalFramesPerTower, int backRowSegments,
                                           int peremychkaLevels, double baseExtensionMm, double ballastRatio,
                                           String frameTypeId, String cupTypeId, String ballastTypeId,
                                           double screenElevationMm, String notes,
                                           ScreenCurveType curveType, double curveRadiusMm, boolean curveByAngle,
                                           double towerGapMm, int separateTowerCount) {
        if (gestureStart) {
            pushUndo(UiText.get("stageActions", "structure.slider"));
        }
        applyScreenStructure(screen, towerHeightMm, towerCount, verticalFramesPerTower, backRowSegments,
                peremychkaLevels, baseExtensionMm, ballastRatio, frameTypeId, cupTypeId, ballastTypeId,
                screenElevationMm, notes, curveType, curveRadiusMm, curveByAngle, towerGapMm, separateTowerCount,
                screen.getStructurePeremychkaIntervalMm());
        if (gestureEnd) {
            changed();
        } else {
            fireChanged();
        }
    }

    /** Change screen geometry independently of its manually positioned supports. One undo entry per gesture. */
    public void updateScreenCurveLive(Screen screen, ScreenCurveType curve, double radiusMm, boolean start, boolean end) {
        checkStructureMaterialization(screen);
        if (start) pushUndo(UiText.get("stageActions", "structure.slider"));
        materializeStructureNoUndo(screen);
        screen.setScreenPath(null);
        screen.setStructureCurveType(curve);
        if (Double.isFinite(radiusMm) && radiusMm > 0) screen.setStructureCurveRadiusMm(radiusMm);
        enforceScreenCurveLimit(screen);
        if(screen.isPrerigPlaced())refreshScreenAssemblyGeometry(screen);
        else propagateAttachments(screen,new java.util.HashSet<>());
        if (end) changed(); else fireChanged();
    }

    // ---- ручная расстановка башен и поза экрана в группе (запрос 2026-10-22) ----

    /** Включает/выключает РУЧНУЮ расстановку башен экрана (одна запись отмены).
     *
     * <p><b>Вкл</b>: текущая авто-раскладка копируется в {@link Screen#getStructureTowerPlacements()}
     *  стартовой ({@link StructureLayoutMath#autoLayoutOf}) — дальше инженер двигает башни сам.
     *  Раздельные башни (изогнутый экран / зазор) сохраняют свои ячейки и ручные правки рам как
     *  есть: нумерация ячеек не меняется. «Стена» с общими столбами переводится в раздельные
     *  башни — ячейки строятся заново (индексы стены и раздельных башен означают разные детали,
     *  см. {@link ScreenLogic#clearStructureCells}).
     *
     * <p><b>Выкл</b>: записи положений сбрасываются, башни снова считаются по форме экрана; ячейки
     *  строятся заново (ручная расстановка могла дать любое число башен, и сохранить их правки
     *  рам при пересчёте нечем) — Ctrl+Z вернёт всё как было.
     *
     * <p>Ячейки строятся по сохранённым номинальным полям конструктива: экран, ни разу не
     *  прошедший «Предварительный расчёт» (нет рядов рам), получит башни без рам. */
    public void setStructureManualLayout(Screen screen, boolean manual) {
        if (screen.isStructureManualLayout() == manual) {
            return;
        }
        pushUndo(manual ? UiText.get("stageActions", "tower.place") : UiText.get("stageActions", "tower.arrange"));
        if (manual) {
            boolean wasSeparate = StructureCurveMath.separateTowers(screen);
            List<StructureTowerPlacement> auto = StructureLayoutMath.autoLayoutOf(screen, typeOf(screen),
                    getWorkspace());
            if (!wasSeparate) {
                ScreenLogic.clearStructureCells(screen);
            }
            screen.setStructureTowerPlacements(auto);
            screen.setStructureManualLayout(true);
            if(wasSeparate){changed();return;}
        } else {
            screen.setStructureManualLayout(false);
            screen.setStructureTowerPlacements(new ArrayList<>());
            ScreenLogic.clearStructureCells(screen);
        }
        regenerateStructure(screen);
        changed();
    }

    /** Новое положение башни {@code tower} ручной расстановки (система экрана, см. {@link
     *  StructureTowerPlacement}). Жест перетаскивания/поворота — ОДНА запись отмены: первое
     *  событие ({@code gestureStart}) кладёт снимок, промежуточные только оповещают слушателей,
     *  файл пишется на {@code gestureEnd} (тот же приём, что {@link #updateScreenStructureLive}).
     *  Одиночная правка (поле ввода) — оба флага {@code true}. Первая правка фиксирует существующую
     *  раздельную раскладку без пересоздания деталей; без такой башни ничего не делает.
     *  Угол нормализуется в {@code (−180°, 180°]}. */
    public void setStructureTowerPlacement(Screen screen, int tower, double anchorXMm, double anchorZMm,
                                            double yawDeg, boolean gestureStart, boolean gestureEnd) {
        var available=editableTowerPlacements(screen);
        if(tower<0||tower>=available.size())return;
        StructureTowerPlacement p = available.get(tower);
        if (p == null) {
            return;
        }
        if (gestureStart) {
            pushUndo(UiText.get("stageActions", "tower.move"));
        }
        materializeStructureNoUndo(screen);p=screen.towerPlacementOf(tower);
        p.setAnchorXMm(anchorXMm);
        p.setAnchorZMm(anchorZMm);
        p.setYawDeg(StructureLayoutMath.normalizeDeg(yawDeg));
        if (gestureEnd) {
            changed();
        } else {
            fireChanged();
        }
    }

    /** Полная поза башни ручной расстановки (система экрана): положение в плане, высота точки привязки над землёй,
     *  рыскание, наклон и крен — для гизмо и полей панели (запрос 2026-10-22: вращать башню по всем осям). Жест —
     *  одна запись отмены, как у {@link #setStructureTowerPlacement}. Углы нормализуются в {@code (−180°, 180°]}. */
    public void setStructureTowerPose(Screen screen, int tower, double anchorXMm, double anchorZMm,
                                       double elevationMm, double yawDeg, double pitchDeg, double rollDeg,
                                       boolean gestureStart, boolean gestureEnd) {
        var available=editableTowerPlacements(screen);
        if(tower<0||tower>=available.size())return;
        StructureTowerPlacement p = available.get(tower);
        if (p == null) {
            return;
        }
        if (gestureStart) {
            pushUndo(UiText.get("stageActions", "tower.position"));
        }
        materializeStructureNoUndo(screen);p=screen.towerPlacementOf(tower);
        p.setAnchorXMm(anchorXMm);
        p.setAnchorZMm(anchorZMm);
        p.setElevationMm(elevationMm);
        p.setYawDeg(StructureLayoutMath.normalizeDeg(yawDeg));
        p.setPitchDeg(StructureLayoutMath.normalizeDeg(pitchDeg));
        p.setRollDeg(StructureLayoutMath.normalizeDeg(rollDeg));
        if (gestureEnd) {
            changed();
        } else {
            fireChanged();
        }
    }

    /** Добавляет башню в ручную расстановку на заданное положение (система экрана) — с полным
     *  комплектом рам по номинальным полям конструктива. Старую раздельную раскладку фиксирует
     *  при этой явной правке. Возвращает номер новой башни или -1 для экрана без конструктива.
     *  Одна запись отмены. */
    public int addStructureTower(Screen screen, double anchorXMm, double anchorZMm, double yawDeg) {
        if (screen == null || screen.getMountType() != ScreenMountType.STRUCTURE) return -1;
        checkStructureMaterialization(screen);
        pushUndo(UiText.get("stageActions", "tower.add"));
        materializeStructureNoUndo(screen);
        int index = screen.getStructureTowerPlacements().size();
        screen.getStructureTowerPlacements().add(new StructureTowerPlacement(index, anchorXMm, anchorZMm,
                StructureLayoutMath.normalizeDeg(yawDeg)));
        // Generate only the added tower. Regenerating the existing ones would restore deleted cells.
        Screen planned=screen.copy();regenerateStructure(planned);
        screen.setStructureTowerCount(planned.getStructureTowerCount());
        planned.getStructureFrameCells().stream().filter(c->c.getTowerIndex()>=2*index).forEach(screen.getStructureFrameCells()::add);
        planned.getStructurePeremychkaCells().stream().filter(c->c.getTowerIndex()>=2*index).forEach(screen.getStructurePeremychkaCells()::add);
        planned.getStructureBaseFrameCells().stream().filter(c->c.getTowerIndex()>=2*index).forEach(screen.getStructureBaseFrameCells()::add);
        changed();
        return index;
    }

    /** Copies one tower, including cell edits, beside its source with one undo entry.
     * The offset is an editing convenience; existing layout analysis still reports collisions.
     * No regeneration: absent and hidden parts must stay absent and hidden. */
    public int copyStructureTower(Screen screen, int tower) {
        if (screen == null || screen.getMountType() != ScreenMountType.STRUCTURE) return -1;
        var placements=editableTowerPlacements(screen);
        if(tower<0||tower>=placements.size())return -1;
        StructureTowerPlacement source = placements.get(tower);
        int index = placements.size();
        int lo = 2 * tower;
        int newLo = 2 * index;
        double width = StructureCurveMath.towerSpecOf(screen, getWorkspace(), tower).outerWidthMm();
        double[] anchor = new StructureCurveMath.Placement(tower, source.getAnchorXMm(),
                source.getAnchorZMm(), source.getYawDeg()).toWorld(width + StructureCurveMath.MIN_TOWER_GAP_MM, 0);
        pushUndo(UiText.get("stageActions", "tower.copy"));
        materializeStructureNoUndo(screen);
        StructureTowerPlacement copy = source.copy();
        copy.setTowerIndex(index);
        copy.setAnchorXMm(anchor[0]);
        copy.setAnchorZMm(anchor[1]);
        screen.getStructureTowerPlacements().add(copy);
        for (StructureFrameCell c : new ArrayList<>(screen.getStructureFrameCells())) {
            if (c.getTowerIndex() == lo || c.getTowerIndex() == lo + 1) {
                StructureFrameCell cell = new StructureFrameCell(newLo + c.getTowerIndex() - lo,
                        c.getRow(), c.getSegmentIndex());
                cell.setHidden(c.isHidden());
                cell.setFrameTypeId(c.getFrameTypeId());
                screen.getStructureFrameCells().add(cell);
            }
        }
        for (var c : new ArrayList<>(screen.getStructurePeremychkaCells())) {
            if (c.getTowerIndex() == lo) {
                var cell = new com.vjstb.ledscheme.model.StructurePeremychkaCell(newLo, c.getRow(), c.getLevelIndex());
                cell.setHidden(c.isHidden());
                screen.getStructurePeremychkaCells().add(cell);
            }
        }
        for (var c : new ArrayList<>(screen.getStructureBaseFrameCells())) {
            if (c.getTowerIndex() == lo) {
                var cell = new com.vjstb.ledscheme.model.StructureBaseFrameCell(newLo, c.getSectionIndex());
                cell.setHidden(c.isHidden());
                screen.getStructureBaseFrameCells().add(cell);
            }
        }
        for (var c : new ArrayList<>(screen.getStructureRemovedCups())) {
            if (c.getTowerIndex() == lo || c.getTowerIndex() == lo + 1) {
                screen.getStructureRemovedCups().add(new StructureCupRemoval(newLo + c.getTowerIndex() - lo,
                        c.getRow(), c.getSegmentIndex()));
            }
        }
        String widthType = screen.towerWidthFrameTypeOf(tower);
        if (widthType != null) screen.getStructureTowerWidths().add(new StructureTowerWidth(index, widthType));
        screen.setStructureTowerCount(2 * (index + 1));
        changed();
        return index;
    }

    /** Убирает башню {@code tower} ручной расстановки вместе с её рамами, остальные сдвигаются
     *  (см. {@link ScreenLogic#removeStructureTower}). Одна запись отмены. */
    public boolean removeStructureTower(Screen screen, int tower) {
        var placements=editableTowerPlacements(screen);
        if (tower<0||tower>=placements.size()) {
            return false;
        }
        pushUndo(UiText.get("stageActions", "tower.delete"));
        materializeStructureNoUndo(screen);
        ScreenLogic.removeStructureTower(screen, tower);
        changed();
        return true;
    }

    /** Убирает сразу несколько башен ручной расстановки одной записью отмены (Delete по выбору в редакторе
     *  конструктива). Удаляются от большего номера к меньшему: после каждого удаления остальные сдвигаются
     *  ({@link ScreenLogic#removeStructureTower}), так номера ещё не удалённых остаются верными. Возвращает число
     *  удалённых башен. */
    public int removeStructureTowers(Screen screen, java.util.Collection<Integer> towers) {
        var placements=editableTowerPlacements(screen);
        List<Integer> sorted = new java.util.ArrayList<>(new java.util.TreeSet<>(towers));
        sorted.removeIf(k -> k<0||k>=placements.size());
        if (sorted.isEmpty()) {
            return 0;
        }
        pushUndo(sorted.size() == 1 ? UiText.get("stageActions", "tower.delete") : UiText.get("stageActions", "tower.deleteMany"));
        materializeStructureNoUndo(screen);
        for (int i = sorted.size() - 1; i >= 0; i--) {
            ScreenLogic.removeStructureTower(screen, sorted.get(i));
        }
        changed();
        return sorted.size();
    }

    /** Поза экрана в плане конструктива ГРУППЫ ({@link Screen#getStructurePoseXMm()} и др.). Жест
     *  — одна запись отмены, как у {@link #setStructureTowerPlacement}. На сигнал, питание, маски и
     *  канвас сцены не влияет — это положение только для конструктива. */
    public void setStructureScreenPose(Screen screen, double poseXMm, double poseZMm, double poseYawDeg,
                                        boolean gestureStart, boolean gestureEnd) {
        if (gestureStart) {
            pushUndo(UiText.get("stageActions", "structure.screenPosition"));
        }
        screen.setStructurePoseXMm(poseXMm);
        screen.setStructurePoseZMm(poseZMm);
        screen.setStructurePoseYawDeg(StructureLayoutMath.normalizeDeg(poseYawDeg));
        // ручная правка позы разрывает связь «примыкает к…» этого экрана, а примкнутые к нему едут следом
        screen.setStructureAttachRefId(null);
        propagateAttachments(screen, new java.util.HashSet<>());
        if(screen.isPrerigPlaced())PrerigLayouts.apply(currentScene,attachmentFamily(screen),this::typeOf,getWorkspace());
        if (gestureEnd) {
            changed();
        } else {
            fireChanged();
        }
    }

    /** Высота нижнего края экрана над землёй ({@link Screen#getStructureScreenElevationMm()}) одной
     *  правкой с записью отмены — для панели параметров 3D-редактора (через «Предварительный расчёт»
     *  это поле пишется вместе с остальными, здесь — отдельно и без пересчёта ячеек). */
    public void setStructureScreenElevation(Screen screen, double elevationMm) {
        setStructureScreenElevation(screen, elevationMm, true);
    }

    /** То же; {@code newUndoStep == false} — продолжение серии правок (вращение колеса в поле): новая запись
     *  отмены не кладётся, вся серия откатывается одним Ctrl+Z. */
    public void setStructureScreenElevation(Screen screen, double elevationMm, boolean newUndoStep) {
        double clamped = Math.max(0, elevationMm);
        if (clamped == screen.getStructureScreenElevationMm()) {
            return;
        }
        if (newUndoStep) {
            pushUndo(UiText.get("stageActions", "screen.height"));
        }
        screen.setStructureScreenElevationMm(clamped);
        propagateAttachments(screen,new java.util.HashSet<>());
        if(screen.isPrerigPlaced())PrerigLayouts.apply(currentScene,attachmentFamily(screen),this::typeOf,getWorkspace());
        changed();
    }

    /** Новая башня ручной расстановки, поставленная ВСТЫК к башне {@code targetTower}: её сторона
     *  {@code perpendicular ? (FRONT или LEFT) : противоположная} прилегает к стороне {@code
     *  targetSide} цели (см. {@link StructureLayoutMath#attachTowerFlush}), угол получается сам —
     *  90° при {@code perpendicular}, иначе рядом параллельно. Возвращает номер новой башни или -1
     *  (нет такой башни). Одна запись отмены, включая фиксацию старой раздельной раскладки. */
    public int addStructureTowerFlush(Screen screen, int targetTower, StructureLayoutMath.Side targetSide,
                                       boolean perpendicular) {
        var placements=editableTowerPlacements(screen);
        if (targetTower<0||targetTower>=placements.size()) {
            return -1;
        }
        StructureTowerPlacement t = placements.get(targetTower);
        StructureLayoutMath.Side moverSide;
        if (perpendicular) {
            moverSide = targetSide == StructureLayoutMath.Side.LEFT || targetSide == StructureLayoutMath.Side.RIGHT
                    ? StructureLayoutMath.Side.FRONT : StructureLayoutMath.Side.LEFT;
        } else {
            moverSide = switch (targetSide) {
                case LEFT -> StructureLayoutMath.Side.RIGHT;
                case RIGHT -> StructureLayoutMath.Side.LEFT;
                case FRONT -> StructureLayoutMath.Side.BACK;
                case BACK -> StructureLayoutMath.Side.FRONT;
            };
        }
        int newIndex = placements.size();
        StructureCurveMath.TowerSpec targetSpec = StructureCurveMath.towerSpecOf(screen, getWorkspace(),
                targetTower);
        // у новой башни ячеек ещё нет, поэтому её габариты — номинальные (по полям конструктива)
        StructureCurveMath.TowerSpec newSpec = StructureCurveMath.towerSpecOf(screen, getWorkspace(), newIndex);
        StructureCurveMath.Placement placed = StructureLayoutMath.attachTowerFlush(
                new StructureCurveMath.Placement(targetTower, t.getAnchorXMm(), t.getAnchorZMm(), t.getYawDeg()),
                targetSpec, targetSide, newSpec, moverSide, 0, 0);
        return addStructureTower(screen, placed.anchorX(), placed.anchorZ(), placed.yawDeg());
    }

    /** Ставит экран {@code mover} в плане группы краем к краю экрана {@code reference} под углом
     *  (запрос 2026-10-22: левая и правая группы собираются под 90°, центральная — под 120°). {@code
     *  moverToRight} — экран справа от опоры (иначе слева); {@code interiorAngleDeg} — угол между
     *  лицевыми поверхностями (180° — в линию); {@code towardViewer} — загиб к зрителю. Считает абсолютную
     *  позу и запоминает привязку: при перемещении опоры экран следует за ней; собственная ручная правка позы
     *  или detachStructureScreen разрывают связь. Одна запись отмены. */
    private <T> T runScreenAssemblyEdit(String label,java.util.function.Supplier<T> action) {
        // An external API batch already owns rollback and the scene snapshot.
        return batchDepth>0?action.get():runAtomicBatch(label,false,currentScene.getScreens(),null,action);
    }

    public StructureCurveMath.Placement previewScreenAttachment(Screen mover, Screen reference,
            boolean right, double angleDeg, boolean toward) {
        if(mover==null || reference==null || mover==reference || isAttachedThrough(reference,mover))
            throw new IllegalArgumentException(UiText.get("prerig","attach.cycle"));
        var ref=StructureLayoutMath.compose(StructureLayoutMath.screenPose(reference),
                StructureLayoutMath.screenEdgePose(reference,typeOf(reference),getWorkspace(),right));
        var edge=StructureLayoutMath.screenEdgePose(mover,typeOf(mover),getWorkspace(),!right);
        return StructureLayoutMath.attachScreenByEdges(ref,right,edge,angleDeg,toward);
    }

    public void attachStructureScreen(Screen mover, Screen reference, boolean moverToRight,
                                       double interiorAngleDeg, boolean towardViewer) {
        if(mover==reference || isAttachedThrough(reference,mover))return;
        var pose=previewScreenAttachment(mover,reference,moverToRight,interiorAngleDeg,towardViewer);
        runScreenAssemblyEdit(UiText.get("prerig","attach.undo"),()->{
            mover.setStructurePoseXMm(pose.anchorX());mover.setStructurePoseZMm(pose.anchorZ());
            mover.setStructurePoseYawDeg(pose.yawDeg());
            mover.setStructureAttachRefId(reference.getId());mover.setStructureAttachRight(moverToRight);
            mover.setStructureAttachAngleDeg(interiorAngleDeg);mover.setStructureAttachToward(towardViewer);
            mover.setStructureScreenElevationMm(reference.getStructureScreenElevationMm());
            propagateAttachments(mover,new java.util.HashSet<>());
            PrerigLayouts.applyRelativeTo(currentScene,reference,attachmentFamily(reference),this::typeOf,getWorkspace());
            return null;
        });
    }

    private void refreshScreenAssemblyGeometry(Screen screen) {
        Screen root=screen;java.util.Set<String> seen=new java.util.HashSet<>();
        while(root.getStructureAttachRefId()!=null && seen.add(root.getId())){
            Screen parent=screenById(currentScene,root.getStructureAttachRefId());if(parent==null)break;root=parent;
        }
        propagateAttachments(root,new java.util.HashSet<>());
        PrerigLayouts.applyRelativeTo(currentScene,root,attachmentFamily(root),this::typeOf,getWorkspace());
    }

    private List<Screen> attachmentFamily(Screen root) {
        List<Screen> result=new ArrayList<>();result.add(root);
        for(Screen s:currentScene.getScreens())if(s!=root && isAttachedThrough(s,root))result.add(s);
        return result;
    }

    private void enforceScreenCurveLimit(Screen screen) {
        if(!screen.getStructureCurveType().isCurved() || typeOf(screen)==null)return;
        var columns=ScreenGeometryLayout.columns(screen,typeOf(screen),getWorkspace()).specs();
        Double limit=null;
        for(var column:columns)limit=ScreenGeometry.stricter(limit,
                screen.getStructureCurveType()==ScreenCurveType.CONCAVE?column.concaveDeg():column.convexDeg());
        if(limit==null)return;
        if(limit==0){screen.setStructureCurveType(ScreenCurveType.FLAT);return;}
        double minimumRadius=StructureCurveMath.radiusFromCabinetAngle(typeOf(screen).getWidthMm(),limit);
        if(Double.isFinite(minimumRadius))screen.setStructureCurveRadiusMm(Math.max(screen.getStructureCurveRadiusMm(),minimumRadius));
    }

    public void approveScreenPath(Screen screen, com.vjstb.ledscheme.model.ScreenPath draft) {
        var columns=ScreenGeometryLayout.columns(screen,typeOf(screen),getWorkspace());
        if(!columns.compatible())throw new IllegalArgumentException(UiText.get("prerig",columns.incompatibility()));
        var fit=ScreenGeometry.fit(draft,columns.specs());
        if(fit.columns().isEmpty())throw new IllegalArgumentException(UiText.get("prerig","path.empty"));
        if(!fit.endpointsClosed())throw new IllegalArgumentException(UiText.get("prerig","path.endpointConflict",String.format(UiText.locale(),"%.1f",fit.endpointDeviationMm())));
        var approved=draft.approved(fit.columns().getFirst().yawDeg(),fit.joints());
        checkStructureMaterialization(screen);
        runScreenAssemblyEdit(UiText.get("prerig","path.undo"),()->{
            materializeStructureNoUndo(screen);
            screen.setScreenPath(approved);
            refreshScreenAssemblyGeometry(screen);
            return null;
        });
    }

    public void movePrerigScreens(java.util.Map<String,com.vjstb.ledscheme.model.StageVizPlacement> placements) {
        if (activeStageVizLayout() != null) { moveSceneScreens(activeStageVizLayout(), placements); return; }
        var moved=currentScene.getScreens().stream().filter(screen->{
            var target=placements.get(screen.getId());if(target==null||typeOf(screen)==null)return false;
            var current=PrerigLayouts.placement(screen,typeOf(screen),getWorkspace());
            return Math.abs(target.getXMm()-current.getXMm())+Math.abs(target.getYMm()-current.getYMm())
                +Math.abs(target.getZMm()-current.getZMm())+Math.abs(target.getYawDeg()-current.getYawDeg())>.0001;
        }).toList();
        if(moved.isEmpty())return;
        runScreenAssemblyEdit(UiText.get("prerig","layout.undo"),()->{
            for(Screen screen:moved){
                var target=placements.get(screen.getId());var type=typeOf(screen);
                var geometry=com.vjstb.ledscheme.service.stageviz.StageVizCabinetLayout.of(screen,type,getWorkspace());
                double center=-geometry.maskRectMm()[0]+geometry.widthMm()/2,a=Math.toRadians(target.getYawDeg());
                double bottom=screen.getRows()*type.getHeightMm()+geometry.maskRectMm()[1]-geometry.heightMm();
                double floorZ=screen.getMountType()==ScreenMountType.FLOOR?-geometry.maskRectMm()[1]:0;
                if(screen.getMountType()==ScreenMountType.FLOOR)bottom=0;
                screen.setStructurePoseXMm(target.getXMm()-Math.cos(a)*center-Math.sin(a)*floorZ);
                screen.setStructurePoseZMm(target.getZMm()+Math.sin(a)*center-Math.cos(a)*floorZ);
                screen.setStructurePoseYawDeg(target.getYawDeg());
                screen.setStructureScreenElevationMm(target.getYMm()-bottom);
                screen.setStructureAttachRefId(null);
            }
            for(Screen screen:moved)propagateAttachments(screen,new java.util.HashSet<>());
            java.util.Set<Screen> affected=new java.util.LinkedHashSet<>(moved);
            for(Screen screen:moved)affected.addAll(attachmentFamily(screen));
            PrerigLayouts.apply(currentScene,new ArrayList<>(affected),this::typeOf,getWorkspace());return null;
        });
    }

    public void applyPrerigLayout(List<Screen> screens) {
        runScreenAssemblyEdit(UiText.get("prerig","layout.undo"),()->{
            PrerigLayouts.apply(currentScene,screens,this::typeOf,getWorkspace());return null;
        });
    }


    /** {@code screen} примкнут к {@code target} прямо или цепочкой связей. */
    private boolean isAttachedThrough(Screen screen, Screen target) {
        java.util.Set<String> seen = new java.util.HashSet<>();
        Screen cur = screen;
        while (cur != null && cur.getStructureAttachRefId() != null && seen.add(cur.getId())) {
            if (cur.getStructureAttachRefId().equals(target.getId())) {
                return true;
            }
            cur = screenById(currentScene, cur.getStructureAttachRefId());
        }
        return false;
    }

    /** Пересчитывает позы экранов, примкнутых к {@code changed} (рекурсивно, цепочкой), по их запомненной связи. */
    private void propagateAttachments(Screen changed, java.util.Set<String> visited) {
        if (currentScene == null || !visited.add(changed.getId())) {
            return;
        }
        for (Screen s : currentScene.getScreens()) {
            if (changed.getId().equals(s.getStructureAttachRefId()) && s != changed) {
                StructureCurveMath.Placement refEdge = StructureLayoutMath.compose(
                        StructureLayoutMath.screenPose(changed),
                        StructureLayoutMath.screenEdgePose(changed, typeOf(changed), getWorkspace(), s.isStructureAttachRight()));
                StructureCurveMath.Placement edge = StructureLayoutMath.screenEdgePose(s, typeOf(s), getWorkspace(),
                        !s.isStructureAttachRight());
                StructureCurveMath.Placement pose = StructureLayoutMath.attachScreenByEdges(refEdge,
                        s.isStructureAttachRight(), edge, s.getStructureAttachAngleDeg(), s.isStructureAttachToward());
                s.setStructurePoseXMm(pose.anchorX());
                s.setStructurePoseZMm(pose.anchorZ());
                s.setStructurePoseYawDeg(pose.yawDeg());
                s.setStructureScreenElevationMm(changed.getStructureScreenElevationMm());
                propagateAttachments(s, visited);
            }
        }
    }

    /** Разрывает связь «примыкает к…» экрана (поза остаётся как есть). Одна запись отмены. */
    public void detachStructureScreen(Screen screen) {
        if (screen.getStructureAttachRefId() == null) {
            return;
        }
        pushUndo(UiText.get("stageActions", "screen.unlink"));
        screen.setStructureAttachRefId(null);
        changed();
    }

    /** Пометка «считать стяжки между башнями» (по умолчанию нет). Одна запись отмены. */
    public void setStructureCountTies(Screen screen, boolean count) {
        if (screen.isStructureCountTies() == count) {
            return;
        }
        pushUndo(UiText.get("stageActions", "tower.ties"));
        screen.setStructureCountTies(count);
        changed();
    }

    /** Число стяжек на стык башен экрана (редактируемый параметр, 1…20). {@code newUndoStep == false} — продолжение
     *  серии правок (колесо в поле): одна запись отмены на серию. */
    public void setStructureTiesPerContact(Screen screen, int perContact, boolean newUndoStep) {
        int clamped = Math.max(1, Math.min(Screen.MAX_TIES_PER_CONTACT, perContact));
        if (clamped == screen.getStructureTiesPerContact()) {
            return;
        }
        if (newUndoStep) {
            pushUndo(UiText.get("stageActions", "tower.jointTies"));
        }
        screen.setStructureTiesPerContact(clamped);
        changed();
    }

    /** Передаёт башню {@code tower} экрана {@code from} экрану {@code to} (оба — с ручной расстановкой, из одной
     *  сцены): башня остаётся на том же месте в плане (положение пересчитывается в систему нового экрана), едут её
     *  рамы, перемычки, основание, убранные стаканы и ширина; в {@code from} остальные башни перенумеровываются.
     *  Балласт и спецификация следуют за владельцем (они считаются по экрану). Возвращает номер башни в {@code to}
     *  или -1. Одна запись отмены (на оба экрана). */
    public int moveStructureTowerToScreen(Screen from, int tower, Screen to) {
        if (from == to || !from.isStructureManualLayout() || !to.isStructureManualLayout()
                || from.towerPlacementOf(tower) == null) {
            return -1;
        }
        undoExtraScreens = new ArrayList<>(List.of(from, to));
        pushUndo(UiText.get("stageActions", "tower.owner"));
        StructureTowerPlacement p = from.towerPlacementOf(tower);
        StructureCurveMath.Placement world = StructureLayoutMath.compose(StructureLayoutMath.screenPose(from),
                new StructureCurveMath.Placement(0, p.getAnchorXMm(), p.getAnchorZMm(), p.getYawDeg()));
        StructureCurveMath.Placement local = StructureLayoutMath.toFrame(StructureLayoutMath.screenPose(to), world);
        int n = to.getStructureTowerPlacements().size();
        int lo = 2 * tower;
        int newLo = 2 * n;
        for (StructureFrameCell c : from.getStructureFrameCells()) {
            if (c.getTowerIndex() == lo || c.getTowerIndex() == lo + 1) {
                StructureFrameCell copy = new StructureFrameCell(newLo + (c.getTowerIndex() - lo), c.getRow(),
                        c.getSegmentIndex());
                copy.setHidden(c.isHidden());
                copy.setFrameTypeId(c.getFrameTypeId());
                to.getStructureFrameCells().add(copy);
            }
        }
        for (com.vjstb.ledscheme.model.StructurePeremychkaCell c : from.getStructurePeremychkaCells()) {
            if (c.getTowerIndex() == lo) {
                com.vjstb.ledscheme.model.StructurePeremychkaCell copy =
                        new com.vjstb.ledscheme.model.StructurePeremychkaCell(newLo, c.getRow(), c.getLevelIndex());
                copy.setHidden(c.isHidden());
                to.getStructurePeremychkaCells().add(copy);
            }
        }
        for (com.vjstb.ledscheme.model.StructureBaseFrameCell c : from.getStructureBaseFrameCells()) {
            if (c.getTowerIndex() == lo) {
                com.vjstb.ledscheme.model.StructureBaseFrameCell copy =
                        new com.vjstb.ledscheme.model.StructureBaseFrameCell(newLo, c.getSectionIndex());
                copy.setHidden(c.isHidden());
                to.getStructureBaseFrameCells().add(copy);
            }
        }
        for (StructureCupRemoval r : from.getStructureRemovedCups()) {
            if (r.getTowerIndex() == lo || r.getTowerIndex() == lo + 1) {
                to.getStructureRemovedCups().add(new StructureCupRemoval(newLo + (r.getTowerIndex() - lo), r.getRow(),
                        r.getSegmentIndex()));
            }
        }
        String width = from.towerWidthFrameTypeOf(tower);
        if (width != null) {
            to.getStructureTowerWidths().add(new StructureTowerWidth(n, width));
        }
        StructureTowerPlacement transferred = new StructureTowerPlacement(n, local.anchorX(), local.anchorZ(),
                local.yawDeg());
        // Смена владельца сохраняет всю мировую позу (2026-11-17, API-регрессия): плоский конструктор
        // раньше обнулял подъём, наклон и крен, хотя X/Z/yaw пересчитывались правильно.
        // Поза экрана меняет только X/Z/yaw; высота основания и pitch/roll башни остаются прежними.
        transferred.setElevationMm(p.getElevationMm());
        transferred.setPitchDeg(p.getPitchDeg());
        transferred.setRollDeg(p.getRollDeg());
        to.getStructureTowerPlacements().add(transferred);
        to.setStructureTowerCount(2 * (n + 1));
        ScreenLogic.removeStructureTower(from, tower);
        changed();
        return n;
    }

    /** Расставляет экраны группы в ряд слева направо в порядке списка (каждый следующий — в линию с
     *  предыдущим, с зазором {@code gapMm}): стартовая раскладка, пока инженер не задал углы. Одна запись
     *  отмены на всю расстановку. */
    public void arrangeStructureScreensInLine(List<Screen> screens, double gapMm) {
        if (screens.size() < 2) {
            return;
        }
        runScreenAssemblyEdit(UiText.get("stageActions", "group.arrange"), () -> {
        for (Screen screen : screens) screen.setStructureAttachRefId(null);
        Screen first = screens.get(0);
        first.setStructurePoseXMm(0);
        first.setStructurePoseZMm(0);
        first.setStructurePoseYawDeg(0);
        for (int i = 1; i < screens.size(); i++) {
            Screen prev = screens.get(i - 1);
            Screen cur = screens.get(i);
            StructureCurveMath.Placement refEdge = StructureLayoutMath.compose(
                    StructureLayoutMath.screenPose(prev), StructureLayoutMath.screenEdgePose(prev, typeOf(prev), getWorkspace(), true));
            StructureCurveMath.Placement curEdge = StructureLayoutMath.screenEdgePose(cur, typeOf(cur), getWorkspace(), false);
            StructureCurveMath.Placement pose = StructureLayoutMath.attachScreenByEdges(refEdge, true, curEdge, 180,
                    true);
            double[] shifted = new StructureCurveMath.Placement(0, pose.anchorX(), pose.anchorZ(), pose.yawDeg())
                    .toWorld(gapMm, 0);
            cur.setStructurePoseXMm(shifted[0]);
            cur.setStructurePoseZMm(shifted[1]);
            cur.setStructurePoseYawDeg(pose.yawDeg());
        }
        java.util.Set<Screen> affected = new java.util.LinkedHashSet<>(screens);
        for (Screen screen : screens) {
            propagateAttachments(screen, new java.util.HashSet<>());
            affected.addAll(attachmentFamily(screen));
        }
        PrerigLayouts.apply(currentScene, new ArrayList<>(affected), this::typeOf, getWorkspace());
        return null;
        });
    }

    private void applyScreenStructure(Screen screen, double towerHeightMm,
                                      int towerCount, int verticalFramesPerTower, int backRowSegments,
                                      int peremychkaLevels, double baseExtensionMm, double ballastRatio,
                                      String frameTypeId, String cupTypeId, String ballastTypeId,
                                      double screenElevationMm, String notes,
                                      ScreenCurveType curveType, double curveRadiusMm, boolean curveByAngle,
                                      double towerGapMm, int separateTowerCount, double peremychkaIntervalMm) {
        // Баг-репорт 2026-10-01 («у раздельных башен не рисуются перемычки»): ячейки стены и
        // раздельных башен с одинаковыми индексами -- РАЗНЫЕ детали (см. ScreenLogic
        // #clearStructureCells). При смене режима сетка строится заново, а не мержится со
        // скрытыми записями другого режима. Режим «до» -- по полям, сохранённым вместе с
        // ячейками прошлым расчётом (форма/зазор меняются только здесь и в undo-restore).
        boolean wasSeparate = StructureCurveMath.separateTowers(screen);
        // Ручная расстановка (2026-10-22) — тоже раздельные башни, смена формы/зазора её не выключает.
        boolean nowSeparate = StructureCurveMath.separateTowers(curveType, towerGapMm)
                || screen.isStructureManualLayout();
        if (wasSeparate != nowSeparate) {
            ScreenLogic.clearStructureCells(screen);
        }
        screen.setStructureCurveType(curveType);
        screen.setStructureCurveRadiusMm(curveRadiusMm);
        if(screen.getScreenPath()==null)enforceScreenCurveLimit(screen);
        screen.setStructureCurveByAngle(curveByAngle);
        screen.setStructureTowerGapMm(towerGapMm);
        screen.setStructureSeparateTowerCount(separateTowerCount);
        screen.setStructureTowerHeightMm(towerHeightMm);
        screen.setStructureTowerCount(towerCount);
        screen.setStructureBackRowSegments(backRowSegments);
        screen.setStructurePeremychkaLevels(peremychkaLevels);
        screen.setStructureBaseExtensionMm(baseExtensionMm);
        screen.setStructureBallastRatio(ballastRatio);
        screen.setStructureFrameTypeId(frameTypeId);
        screen.setStructureCupTypeId(cupTypeId);
        screen.setStructureBallastTypeId(ballastTypeId);
        screen.setStructureScreenElevationMm(screenElevationMm);
        screen.setStructureNotes(notes);
        // Интервал авто-перемычек изменился — перемычки перестраиваются по новому (старая авто-расстановка
        // на другом интервале иначе осталась бы рядом с новой)
        double interval = Math.max(Screen.MIN_PEREMYCHKA_INTERVAL_MM, peremychkaIntervalMm);
        if (Math.abs(interval - screen.getStructurePeremychkaIntervalMm()) > 1e-6) {
            screen.setStructurePeremychkaIntervalMm(interval);
            screen.setStructurePeremychkaCells(new ArrayList<>());
        }
        StructureFrameType shortTop = planVerticalFrames(screen, verticalFramesPerTower);
        regenerateStructure(screen);
        markShortTop(screen, shortTop);
    }

    /** Число вертикальных рам башни под заданную высоту (2026-10-22): {@code fullFrames} полных рам и,
     *  если в библиотеке есть короткая рама ({@code SHORT_FRAME}, у пользователя 850 мм) и она помещается
     *  в остаток высоты вместе со стаканом, — ещё одна короткая сверху (башня точнее по высоте).
     *  Записывает число в {@link Screen#setStructureVerticalFramesPerTower}; возвращает короткую раму,
     *  если она добавлена, иначе {@code null}. */
    private StructureFrameType planVerticalFrames(Screen screen, int fullFrames) {
        int frames = fullFrames;
        StructureFrameType shortTop = null;
        StructureFrameType nominal = getWorkspace().structureFrameTypeById(screen.getStructureFrameTypeId());
        StructureFrameType candidate = StructureCupMath.shortTopType(getStructureFrameTypes());
        if (fullFrames > 0 && candidate != null && nominal != null && nominal.getHeightMm() != null
                && nominal.getHeightMm() > 0) {
            double cup = screen.isStructureWithoutCups() ? 0 : StructureCupMath.cupHeightMm(screen, getWorkspace());
            double used = fullFrames * nominal.getHeightMm() + Math.max(0, fullFrames - 1) * cup;
            if (used + cup + candidate.getHeightMm() <= screen.getStructureTowerHeightMm() + 1e-6) {
                shortTop = candidate;
                frames = fullFrames + 1;
            }
        }
        screen.setStructureVerticalFramesPerTower(frames);
        return shortTop;
    }

    /** Верхняя рама переднего ряда каждого столба — короткая (переопределение типа ячейки), если
     *  {@link #planVerticalFrames} её добавила; уже заданное вручную переопределение не трогается. */
    private void markShortTop(Screen screen, StructureFrameType shortTop) {
        if (shortTop == null) {
            return;
        }
        int top = screen.getStructureVerticalFramesPerTower() - 1;
        for (StructureFrameCell c : screen.getStructureFrameCells()) {
            if (c.getRow() == 0 && c.getSegmentIndex() == top && c.getFrameTypeId() == null) {
                c.setFrameTypeId(shortTop.getId());
            }
        }
    }

    /** Ширина башни {@code tower} раздельной/ручной расстановки: {@code frameTypeId} — рама, из которой
     *  собраны горизонтальные элементы башни (короткая 850 — башня уже: шаг столбов 900 вместо 1000 мм),
     *  {@code null} — стандартная ширина. Центр башни и положение не меняются. Одна запись отмены. */
    public void setStructureTowerWidth(Screen screen, int tower, String frameTypeId) {
        if (java.util.Objects.equals(screen.towerWidthFrameTypeOf(tower), frameTypeId)) {
            return;
        }
        pushUndo(UiText.get("stageActions", "tower.width"));
        screen.getStructureTowerWidths().removeIf(w -> w.getTowerIndex() == tower);
        if (frameTypeId != null) {
            screen.getStructureTowerWidths().add(new StructureTowerWidth(tower, frameTypeId));
        }
        changed();
    }

    // ---- стаканы (запрос 2026-10-22) ----

    /** Убирает стакан на стыке перед рамой {@code seg} столба {@code post} ряда {@code row} (ПКМ по
     *  стакану в 3D) или возвращает его, если он был убран (Ctrl+клик по призраку). Рамы выше стыка
     *  опускаются/поднимаются на высоту стакана (50 мм), высота башни и ведомость пересчитываются сами —
     *  они считаются от списка убранных стыков. Одна запись отмены. */
    public void toggleStructureCup(Screen screen, int post, int row, int seg) {
        pushUndo(UiText.get("stageActions", "structure.coupler"));
        StructureCupRemoval existing = null;
        for (StructureCupRemoval r : screen.getStructureRemovedCups()) {
            if (r.matches(post, row, seg)) {
                existing = r;
                break;
            }
        }
        if (existing != null) {
            screen.getStructureRemovedCups().remove(existing);
        } else {
            screen.getStructureRemovedCups().add(new StructureCupRemoval(post, row, seg));
        }
        changed();
    }

    /** Включает/выключает стаканы на всём экране (собирать без стаканов). Башня пересчитывается: число
     *  рам подбирается заново под высоту с новым шагом (рама + стакан или одна рама; при выключенных
     *  стаканах 2850 мм — три рамы по 950 вместо двух), ручные правки рам при этом сохраняются.
     *  Включение возвращает и отдельно убранные стыки. Экран, ни разу не считавшийся (рам нет), — только
     *  флаг. Одна запись отмены. */
    public void setStructureCupsEnabled(Screen screen, boolean enabled) {
        if (screen.isStructureWithoutCups() == !enabled) {
            return;
        }
        pushUndo(enabled ? UiText.get("stageActions", "structure.enableCouplers") : UiText.get("stageActions", "structure.disableCouplers"));
        screen.setStructureWithoutCups(!enabled);
        if (enabled) {
            screen.setStructureRemovedCups(new ArrayList<>());
        }
        if (screen.getStructureVerticalFramesPerTower() > 0) {
            StructureFrameType ft = getWorkspace().structureFrameTypeById(screen.getStructureFrameTypeId());
            int n = StructureCalc.suggestVerticalFramesPerTower(screen, ft,
                    StructureCupMath.cupHeightMm(screen, getWorkspace()));
            if (n > 0) {
                StructureFrameType shortTop = planVerticalFrames(screen, n);
                regenerateStructure(screen);
                markShortTop(screen, shortTop);
            }
        }
        changed();
    }

    /** Пересобирает ячейки конструктива экрана по ЕГО УЖЕ СОХРАНЁННЫМ номинальным полям (высота,
     *  число рядов, перемычки, вынос, форма, ручная расстановка) — общий хвост {@link
     *  #applyScreenStructure} и операций ручной расстановки башен. */
    private void regenerateStructure(Screen screen) {
        int towerCount = screen.getStructureTowerCount();
        int verticalFramesPerTower = screen.getStructureVerticalFramesPerTower();
        int backRowSegments = screen.getStructureBackRowSegments();
        int peremychkaLevels = screen.getStructurePeremychkaLevels();
        double baseExtensionMm = screen.getStructureBaseExtensionMm();
        StructureFrameType frameType = getWorkspace().structureFrameTypeById(screen.getStructureFrameTypeId());
        double frameW = frameType != null && frameType.getWidthMm() != null && frameType.getWidthMm() > 0
                ? frameType.getWidthMm() : StructureCalc.DEFAULT_FRAME_WIDTH_MM;
        // Round 16 -- "короткая рама" как отдельный тип упразднена (баг-репорт: "изменение
        // типа рамы не влияет на перемычки... давай уберём короткие рамы, переделываем всё под
        // обычные"). sectionDepthMm (глубина одной секции выноса базы) теперь тоже = ширина
        // ОБЫЧНОЙ рамы, не отдельного "короткого" типа. Round 19 -- обязательная часть базы
        // больше не зависит от frameW (StructureCalc.CORE_BASE_SECTION_COUNT -- всегда 1
        // модуль, см. её javadoc), extendedBaseSectionsFromOverhang сама вычитает этот модуль
        // из baseExtensionMm (значение включает в себя обязательную часть, не идёт сверх неё).
        // Round 25 (баг-репорт 2026-10-01, фото: задний ряд башни стоял без рамы основания) --
        // база не может быть короче, чем занимают по глубине сами вертикальные рамы
        // (StructureCalc.totalBaseSections/baseFootprintSectionCount). Персистентное
        // structureExtendedBaseSections по-прежнему = секции сверх 1 обязательного модуля
        // (totalSections - CORE, его читает 3D-панель), а регенерации "ядро" передаётся как
        // ВЕСЬ footprint -- усилительные рамы (row 2) не должны появляться над секцией, на
        // которой уже стоит задний ряд.
        int footprintSections = StructureCalc.baseFootprintSectionCount(backRowSegments);
        int totalBaseSections = StructureCalc.totalBaseSections(baseExtensionMm, frameW, backRowSegments);
        int extendedBaseSections = totalBaseSections - StructureCalc.CORE_BASE_SECTION_COUNT;
        screen.setStructureExtendedBaseSections(extendedBaseSections);
        CabinetType cabinetType = typeOf(screen);
        List<double[]> separateSpans = null;
        int posts = towerCount;
        if (StructureCurveMath.separateTowers(screen)) {
            // Раздельные башни (2026-10-01): число башен -- пользовательское или авто, столбов
            // вдвое больше; отрезки экрана под каждой башней -- для правила «нет кабинетов
            // нижнего ряда -- башня не строится».
            StructureCurveMath.Curve curve = StructureCurveMath.curveOf(screen, cabinetType);
            StructureCurveMath.TowerSpec spec = StructureCurveMath.towerSpecOf(screen, getWorkspace());
            double gap = StructureCurveMath.effectiveGapMm(screen.getStructureCurveType(),
                    screen.getStructureTowerGapMm());
            int n;
            separateSpans = new ArrayList<>();
            if (screen.isStructureManualLayout()) {
                // Ручная расстановка: башен ровно столько, сколько записей положения, и все они
                // валидны (null-отрезок) — кабинеты под ними не требуются.
                n = screen.getStructureTowerPlacements().size();
                for (int k = 0; k < n; k++) {
                    separateSpans.add(null);
                }
            } else {
                n = screen.getStructureSeparateTowerCount() > 0 ? screen.getStructureSeparateTowerCount()
                        : StructureCurveMath.suggestTowerCount(curve, spec, gap);
                for (int k = 0; k < n; k++) {
                    separateSpans.add(StructureCurveMath.towerScreenSpanMm(curve, spec, n, gap, k));
                }
            }
            posts = 2 * n;
        }
        screen.setStructureTowerCount(posts);
        // Авто-перекладины перемычек (2026-10-22): через интервал из формы (1500), каждая — на ближайшей
        // перекладине номинальной стопки ряда; руками перемычку можно на любую перекладину.
        double nominalH = frameType != null && frameType.getHeightMm() != null && frameType.getHeightMm() > 0
                ? frameType.getHeightMm() : 950;
        double cup = screen.isStructureWithoutCups() ? 0 : StructureCupMath.cupHeightMm(screen, getWorkspace());
        double crossT = StructureCupMath.crossbarThicknessMm(frameW);
        double interval = screen.getStructurePeremychkaIntervalMm();
        List<Integer> frontRungs = StructureCupMath.autoRungs(nominalH, cup, crossT, verticalFramesPerTower,
                interval, peremychkaLevels);
        List<Integer> backRungs = StructureCupMath.autoRungs(nominalH, cup, crossT, backRowSegments, interval,
                peremychkaLevels);
        ScreenLogic.regenerateStructureCells(screen, cabinetType, posts, verticalFramesPerTower,
                backRowSegments, peremychkaLevels, totalBaseSections - footprintSections, footprintSections,
                separateSpans, frontRungs, backRungs);
    }

    /** Параметры напольного каркаса ({@link ScreenMountType#FLOOR}, см. {@link FloorCalc},
     *  запрос 2026-10-01) одним вызовом с записью отмены — по образцу {@link
     *  #updateScreenStructure}/{@link #updateScreenMount}. Рама и стакан пишутся в ТЕ ЖЕ поля
     *  {@code structureFrameTypeId}/{@code structureCupTypeId}, что и у наземного конструктива
     *  (одни и те же библиотечные записи; у экрана активен только один способ монтажа — см.
     *  javadoc {@code Screen#floorTeethPerCabinet}), поэтому ячейки башен и прочие поля
     *  STRUCTURE здесь не трогаются. Число зубов зажимается в 2..4.
     *
     * <p>С 2026-10-01 (3D-редактор пола) «Рассчитать пол» ещё и СОХРАНЯЕТ действующий список
     *  рам {@link Screen#getFloorFrameCells()} — merge-not-overwrite ({@link
     *  FloorCalc#mergeCells}): ручные правки в допустимых позициях сохраняются (включая
     *  спрятанные рамы), новые позиции автоматики получают видимую запись, записи вне новой
     *  сетки отбрасываются. Старый проект без списка получает его здесь впервые. В той же
     *  записи отмены. */
    public void updateScreenFloor(Screen screen, String frameTypeId, String cupTypeId, int teethPerCabinet) {
        pushUndo(UiText.get("stageActions", "floor.edit"));
        screen.setStructureFrameTypeId(frameTypeId);
        screen.setStructureCupTypeId(cupTypeId);
        screen.setFloorTeethPerCabinet(teethPerCabinet);
        screen.setFloorFrameCells(FloorCalc.effectiveCells(screen,
                FloorCalc.layout(screen, typeOf(screen), getWorkspace())));
        changed();
    }

    /** Правка 3D-редактора пола (запрос 2026-10-01, {@code ui.FloorPlan3DPanel}): клик по раме
     *  прячет её, Ctrl+клик по «призраку» возвращает/добавляет — логика в {@link
     *  FloorCalc#toggle}. Своя запись отмены (Ctrl+Z, по образцу {@link
     *  #toggleStructureFrameCell}); откат списка рам — {@code ScreenLogic#restore}. Снимок отмены
     *  берётся с ТЕКУЩЕГО экрана, поэтому правка разрешена только для него — иначе Ctrl+Z
     *  откатил бы не тот экран. Недопустимая позиция — ничего не меняет и не пишет отмену.
     *
     * @return {@code true}, если рама переключилась. */
    public boolean toggleFloorFrameCell(Screen screen, int row, int col) {
        if (screen == null || screen != currentScreen) {
            return false;
        }
        CabinetType type = typeOf(screen);
        FloorCalc.Layout layout = FloorCalc.layout(screen, type, getWorkspace());
        if (!FloorCalc.canToggle(layout, FloorCalc.effectiveCells(screen, layout), row, col)) {
            return false;
        }
        pushUndo(UiText.get("stageActions", "floor.frame"));
        boolean done = FloorCalc.toggle(screen, type, getWorkspace(), row, col);
        changed();
        return done;
    }

    /** Точечно включает/выключает ОДИН сегмент вертикальной рамы башни, в переднем ИЛИ заднем
     *  ряду, либо усилительную раму выноса ({@code row == 2}, Phase 2.2 — см.
     *  STRUCTURE_CALC_NOTES.md) — клик по существующему сегменту в {@code ui.Structure3DPanel}
     *  прячет его ({@code hidden=true}, запись НЕ удаляется — см. {@code StructureFrameCell
     *  #isHidden} и {@code ScreenLogic#regenerateStructureCells} про то, почему это важно при
     *  следующем «Рассчитать»), клик по пустому/призрачному месту либо снимает {@code hidden} с
     *  уже существующей записи, либо (если позиция ещё вообще не встречалась — например, новая
     *  башня за пределами номинальной сетки) создаёт новую видимую запись. */
    public void toggleStructureFrameCell(Screen screen, int towerIndex, int row, int segmentIndex) {
        toggleStructureFrameCell(screen, towerIndex, row, segmentIndex, null);
    }

    /** То же самое, но для НОВОЙ ячейки позволяет сразу задать переопределение типа рамы (см.
     *  {@code StructureFrameCell#getFrameTypeId()}) — "менюшка с выбором текущей рамы для
     *  построения" ({@code ui.Structure3DDialog}), нужна для мест, где номинальная рама физически
     *  не помещается (край экрана) или где нужна конкретно короткая/метровая рама. У УЖЕ
     *  существующей ячейки тип НЕ трогается при «выключении», а при ВКЛЮЧЕНИИ спрятанной берётся выбранный в
     *  селекторе тип (отзыв 2026-10-25: «заменил 2 рамы на короткие» — спрятал обычную и поставил короткую, но
     *  запись ячейки уже была и возвращалась прежним типом). Селектор «как обычно» ({@code null}) тип не меняет. */
    public void toggleStructureFrameCell(Screen screen, int towerIndex, int row, int segmentIndex,
            String frameTypeIdForNewCell) {
        pushUndo(UiText.get("stageActions", "structure.frame"));
        ScreenLogic.dedupeStructureCells(screen); // дубль ключа -> переключалась бы не та запись
        List<com.vjstb.ledscheme.model.StructureFrameCell> cells = screen.getStructureFrameCells();
        var existing = cells.stream().filter(c -> c.matches(towerIndex, row, segmentIndex)).findFirst();
        if (existing.isPresent()) {
            boolean showing = existing.get().isHidden();
            existing.get().setHidden(!showing);
            if (showing && frameTypeIdForNewCell != null) {
                existing.get().setFrameTypeId(frameTypeIdForNewCell);
            }
        } else {
            com.vjstb.ledscheme.model.StructureFrameCell cell =
                    new com.vjstb.ledscheme.model.StructureFrameCell(towerIndex, row, segmentIndex);
            cell.setFrameTypeId(frameTypeIdForNewCell);
            cells.add(cell);
        }
        changed();
    }

    /** Точечно включает/выключает ОДНУ перемычку — Round 5: соединяет ДВЕ СОСЕДНИЕ БАШНИ
     *  {@code towerIndex}/{@code towerIndex+1} В ПРЕДЕЛАХ ОДНОГО ряда ({@code row}), не
     *  передний↔задний ряд одной башни (эта роль упразднена, см. {@code
     *  StructurePeremychkaCell} class-javadoc) — см. {@link #toggleStructureFrameCell}. */
    public void toggleStructurePeremychkaCell(Screen screen, int towerIndex, int row, int levelIndex) {
        pushUndo(UiText.get("stageActions", "structure.braces"));
        ScreenLogic.dedupeStructureCells(screen); // дубль ключа -> переключалась бы не та запись
        List<com.vjstb.ledscheme.model.StructurePeremychkaCell> cells = screen.getStructurePeremychkaCells();
        var existing = cells.stream().filter(c -> c.matches(towerIndex, row, levelIndex)).findFirst();
        if (existing.isPresent()) {
            existing.get().setHidden(!existing.get().isHidden());
        } else {
            cells.add(new com.vjstb.ledscheme.model.StructurePeremychkaCell(towerIndex, row, levelIndex));
        }
        changed();
    }

    /** Точечно включает/выключает ОДНУ секцию базовой (опорной) рамы ОДНОЙ башни (0 = ядро под
     *  объёмом башни, 1+ = вынос под балласт) — см. {@link #toggleStructureFrameCell}. */
    public void toggleStructureBaseFrameSection(Screen screen, int towerIndex, int sectionIndex) {
        pushUndo(UiText.get("stageActions", "structure.base"));
        ScreenLogic.dedupeStructureCells(screen); // дубль ключа -> переключалась бы не та запись
        List<com.vjstb.ledscheme.model.StructureBaseFrameCell> cells = screen.getStructureBaseFrameCells();
        var existing = cells.stream().filter(c -> c.matches(towerIndex, sectionIndex)).findFirst();
        if (existing.isPresent()) {
            existing.get().setHidden(!existing.get().isHidden());
        } else {
            cells.add(new com.vjstb.ledscheme.model.StructureBaseFrameCell(towerIndex, sectionIndex));
        }
        changed();
    }

    /** Герцовка/глубина цвета контента экрана — влияют на реальную ёмкость порта
     *  контроллера в пикселях (см. {@link ControllerInstance#maxPixelsFor}). */
    public void updateScreenSignalSpec(Screen screen, int refreshRateHz, int colorBitDepth) {
        if (refreshRateHz <= 0) {
            throw new IllegalArgumentException(modelMessage("signal.refreshRate"));
        }
        if (colorBitDepth <= 0) {
            throw new IllegalArgumentException(modelMessage("signal.colorDepth"));
        }
        pushUndo(UiText.get("stageActions", "screen.signal"));
        screen.setRefreshRateHz(refreshRateHz);
        screen.setColorBitDepth(colorBitDepth);
        changed();
    }

    /** Переставляет все экраны текущей сцены в ряд без наложения (по X, Y=0). */
    /**
     * Расставляет все экраны сцены в один ряд слева направо без наложения,
     * выравнивая их по нижнему краю (по полу) — как реальные экраны разной
     * высоты, стоящие рядом на одном уровне. Не проходит через pushUndo():
     * это массовая перестановка всей сцены, а не изменение одного экрана.
     */
    public void autoArrangeScreensInScene() {
        if (currentScene == null) {
            return;
        }
        double gapMm = 200;
        double maxHeight = 0;
        for (Screen s : currentScene.getScreens()) {
            CabinetType t = workspace.cabinetTypeById(s.getCabinetTypeId());
            if (t != null) {
                maxHeight = Math.max(maxHeight, s.getRows() * t.getHeightMm());
            }
        }
        double x = 0;
        for (Screen s : currentScene.getScreens()) {
            CabinetType t = workspace.cabinetTypeById(s.getCabinetTypeId());
            double h = t != null ? s.getRows() * t.getHeightMm() : 0;
            s.setPosXMm(x);
            s.setPosYMm(maxHeight - h);
            x += (t != null ? s.getCols() * t.getWidthMm() : 0) + gapMm;
        }
        changed();
    }

    /** true, если хотя бы два экрана текущей сцены перекрываются по прямоугольникам (мм). */
    public boolean currentSceneHasOverlap() {
        if (currentScene == null) {
            return false;
        }
        List<Screen> screens = currentScene.getScreens();
        for (int i = 0; i < screens.size(); i++) {
            CabinetType ti = workspace.cabinetTypeById(screens.get(i).getCabinetTypeId());
            if (ti == null) {
                continue;
            }
            Screen a = screens.get(i);
            double aw = a.getCols() * ti.getWidthMm();
            double ah = a.getRows() * ti.getHeightMm();
            for (int j = i + 1; j < screens.size(); j++) {
                Screen b = screens.get(j);
                CabinetType tj = workspace.cabinetTypeById(b.getCabinetTypeId());
                if (tj == null) {
                    continue;
                }
                double bw = b.getCols() * tj.getWidthMm();
                double bh = b.getRows() * tj.getHeightMm();
                boolean disjoint = a.getPosXMm() + aw <= b.getPosXMm()
                        || b.getPosXMm() + bw <= a.getPosXMm()
                        || a.getPosYMm() + ah <= b.getPosYMm()
                        || b.getPosYMm() + bh <= a.getPosYMm();
                if (!disjoint) {
                    return true;
                }
            }
        }
        return false;
    }

    // ---- общая схема площадки (питание/сигнал): узлы-оборудование + связи, yEd-подобный редактор ----
    // Схема живёт на уровне СЦЕНЫ (площадки), а не экрана, поэтому не проходит через
    // pushUndo()/undoStack (тот снимает состояние только текущего экрана) — как и
    // autoArrangeScreensInScene() выше.

    /** Узлы ТЕКУЩЕГО листа режима {@code mode} текущей сцены (см. {@link
     *  #currentSchemaSheet}). До 2026-09-30 — все узлы режима сцены; с появлением
     *  нескольких схем на сцену холст/палитры видят только открытый лист. У старого
     *  проекта лист на режим один — поведение не меняется. */
    public List<SchemaNode> schemaNodesForCurrentScene(SchemaMode mode) {
        SchemaSheet sheet = currentSchemaSheet(mode);
        return sheet == null ? List.of() : schemaNodesOfSheet(currentScene, sheet.getId());
    }

    /** Связи ТЕКУЩЕГО листа режима {@code mode}, см. {@link #schemaNodesForCurrentScene}. */
    public List<SchemaEdge> schemaEdgesForCurrentScene(SchemaMode mode) {
        SchemaSheet sheet = currentSchemaSheet(mode);
        return sheet == null ? List.of() : schemaEdgesOfSheet(currentScene, sheet.getId());
    }

    /** Узлы листа {@code sheetId} сцены {@code scene} (любой сцены, не только
     *  текущей — для экспорта каждого листа отдельным файлом и спецификации по
     *  листам, треки C2/C3). Наводит инвариант листов (см. {@link SchemaSheetMigration}). */
    public List<SchemaNode> schemaNodesOfSheet(Scene scene, String sheetId) {
        List<SchemaNode> result = new ArrayList<>();
        if (scene == null || sheetId == null) {
            return result;
        }
        SchemaSheetMigration.ensure(scene);
        for (SchemaNode n : scene.getSchemaNodes()) {
            if (sheetId.equals(n.getSheetId())) {
                result.add(n);
            }
        }
        return result;
    }

    /** Связи листа {@code sheetId} сцены {@code scene}, см. {@link #schemaNodesOfSheet}. */
    public List<SchemaEdge> schemaEdgesOfSheet(Scene scene, String sheetId) {
        List<SchemaEdge> result = new ArrayList<>();
        if (scene == null || sheetId == null) {
            return result;
        }
        SchemaSheetMigration.ensure(scene);
        for (SchemaEdge e : scene.getSchemaEdges()) {
            if (sheetId.equals(e.getSheetId())) {
                result.add(e);
            }
        }
        return result;
    }

    // ---- листы общей схемы: несколько блок-схем на сцену (запрос 2026-09-30,
    //      docs/masks-and-schema-sheets/PLAN.md, пункт 8, трек C1) ----
    //
    // Лист (SchemaSheet) — заголовок схемы: имя, режим, порядок. Узлы/связи остаются
    // плоскими списками сцены со ссылкой sheetId (см. javadoc SchemaSheet). Текущий
    // лист режима — transient (currentSchemaSheetIds), при смене сцены — первый.
    // Все мутаторы ниже — с pushUndo и changed(), отменяются Ctrl+Z (листы входят в
    // снимок UndoEntry). Аргумент-лист резолвится по id в ТЕКУЩЕЙ сцене — ссылка,
    // которую UI держал до отмены (объекты листов после undo — копии), остаётся рабочей.

    /** Листы режима {@code mode} текущей сцены по порядку ({@link
     *  SchemaSheet#getOrderIndex()}); пусто, если сцена не выбрана. Всегда не меньше
     *  одного листа на режим (инвариант наводится лениво). */
    public List<SchemaSheet> schemaSheets(SchemaMode mode) {
        return schemaSheets(currentScene, mode);
    }

    /** Листы режима {@code mode} ЛЮБОЙ сцены по порядку — для спецификации по сценам
     *  и экспорта (треки C2/C3). */
    public List<SchemaSheet> schemaSheets(Scene scene, SchemaMode mode) {
        if (scene == null) {
            return List.of();
        }
        SchemaSheetMigration.ensure(scene);
        return SchemaSheetMigration.sheetsOf(scene, mode);
    }

    /** Лист сцены по id или {@code null}. */
    public SchemaSheet schemaSheetById(Scene scene, String sheetId) {
        return SchemaSheetMigration.sheetById(scene, sheetId);
    }

    /** Текущий (открытый) лист режима {@code mode} текущей сцены; первый лист режима,
     *  если лист ещё не выбирали в этой сцене или выбранный исчез (удалён/отменён).
     *  {@code null} — сцена не выбрана. */
    public SchemaSheet currentSchemaSheet(SchemaMode mode) {
        if (currentScene == null) {
            return null;
        }
        SchemaSheetMigration.ensure(currentScene);
        SchemaSheet selected = SchemaSheetMigration.sheetById(currentScene, currentSchemaSheetIds.get(mode));
        if (selected != null && selected.getMode() == mode) {
            return selected;
        }
        return SchemaSheetMigration.firstSheet(currentScene, mode);
    }

    /** Делает лист текущим для его режима. Выбор не сохраняется в файл и не пишется
     *  в историю отмены — только оповещает UI. Лист чужой сцены игнорируется. */
    public void selectSchemaSheet(SchemaSheet sheet) {
        SchemaSheet live = liveSheet(sheet);
        if (live == null) {
            return;
        }
        currentSchemaSheetIds.put(live.getMode(), live.getId());
        fireChanged();
    }

    /** Проблема с названием листа для режима {@code mode} текущей сцены — русский
     *  текст ошибки или {@code null}, если название годится: не пустое (после trim) и
     *  не совпадает (без учёта регистра) с другим листом ТОГО ЖЕ режима; {@code
     *  ignore} — переименовываемый лист (его собственное имя совпадением не считается).
     *  Совпадение с листом ДРУГОГО режима допустимо («Сцена» у питания и у сигнала).
     *  Публично — чтобы диалог названия (трек C2) показывал ту же ошибку до OK. */
    public String schemaSheetNameProblem(SchemaMode mode, String name, SchemaSheet ignore) {
        String trimmed = name == null ? "" : name.trim();
        if (trimmed.isEmpty()) {
            return UiText.get("stageActions", "sheet.emptyName");
        }
        for (SchemaSheet s : schemaSheets(mode)) {
            if (ignore != null && s.getId().equals(ignore.getId())) {
                continue;
            }
            if (s.getName() != null && s.getName().trim().equalsIgnoreCase(trimmed)) {
                return UiText.get("stageActions", "sheet.duplicateName", trimmed);
            }
        }
        return null;
    }

    /** Свободное имя вида «Схема питания 2» для нового листа режима — подсказка для
     *  диалога названия (трек C2). */
    public String suggestSchemaSheetName(SchemaMode mode) {
        String base = UiText.get("stageModel", mode == SchemaMode.POWER ? "sheet.power" : "sheet.signal");
        if (schemaSheetNameProblem(mode, base, null) == null) {
            return base;
        }
        for (int i = 2; ; i++) {
            String candidate = base + " " + i;
            if (schemaSheetNameProblem(mode, candidate, null) == null) {
                return candidate;
            }
        }
    }

    /** Новый пустой лист режима {@code mode} в конце списка; сразу становится текущим.
     *  @throws IllegalArgumentException пустое/занятое название (см. {@link
     *  #schemaSheetNameProblem}) */
    public SchemaSheet addSchemaSheet(SchemaMode mode, String name) {
        if (currentScene == null) {
            throw new IllegalStateException(UiText.get("stageActions", "scene.required"));
        }
        requireSchemaSheetName(mode, name, null);
        pushUndo(UiText.get("stageActions", "sheet.add"));
        SchemaSheet sheet = new SchemaSheet(mode, name.trim(), schemaSheets(mode).size());
        currentScene.getSchemaSheets().add(sheet);
        SchemaSheetMigration.renumber(currentScene, mode);
        currentSchemaSheetIds.put(mode, sheet.getId());
        changed();
        return sheet;
    }

    /** Переименование листа. @throws IllegalArgumentException пустое/занятое
     *  название (см. {@link #schemaSheetNameProblem}) */
    public void renameSchemaSheet(SchemaSheet sheet, String name) {
        SchemaSheet live = requireLiveSheet(sheet);
        requireSchemaSheetName(live.getMode(), name, live);
        if (name.trim().equals(live.getName())) {
            return;
        }
        pushUndo(UiText.get("stageActions", "sheet.rename"));
        live.setName(name.trim());
        changed();
    }

    /** Удаление листа вместе с его узлами и связями. Последний лист режима удалить
     *  нельзя (инвариант «хотя бы одна схема на режим», см. {@link
     *  SchemaSheetMigration}) — {@link IllegalStateException}.
     *
     *  <p>Ссылки Сетевого менеджера ({@code NetworkDevicePlacement.linkedSchemaNodeId})
     *  на удалённые узлы НЕ трогаются — ровно как при {@link #deleteSchemaNodes}: по
     *  контракту {@code NetworkDevicePlacement} ссылка на исчезнувший узел молча
     *  игнорируется (блок показывает своё имя/заглушку), а план сети в снимок отмены
     *  не входит — удалив размещения здесь, Ctrl+Z вернул бы лист, но не блоки сети. */
    public void deleteSchemaSheet(SchemaSheet sheet) {
        SchemaSheet live = requireLiveSheet(sheet);
        if (schemaSheets(live.getMode()).size() <= 1) {
            throw new IllegalStateException(UiText.get("stageActions", "sheet.last"));
        }
        pushUndo(UiText.get("stageActions", "sheet.delete", live.getName()));
        String id = live.getId();
        currentScene.getSchemaNodes().removeIf(n -> id.equals(n.getSheetId()));
        currentScene.getSchemaEdges().removeIf(e -> id.equals(e.getSheetId()));
        currentScene.getSchemaSheets().remove(live);
        SchemaSheetMigration.renumber(currentScene, live.getMode());
        if (id.equals(currentSchemaSheetIds.get(live.getMode()))) {
            currentSchemaSheetIds.remove(live.getMode());
        }
        changed();
    }

    /** Копия листа сразу ПОСЛЕ исходного, имя «&lt;имя&gt; (копия)» (при занятом — с
     *  номером); становится текущей. Узлы и связи копируются со СВЕЖИМИ id, {@code
     *  from/toNodeId} связей перепривязаны на копии узлов. id гнёзд (CardPort) и
     *  раскладка гнёзд НЕ меняются (план трека C1) — гнёзда уникальны в пределах
     *  узла, а все подсчёты занятости гнёзд идут по связям ОДНОГО листа (см. {@link
     *  #schemaEdgesOfSheet}), так что одинаковые id гнёзд в разных листах друг другу
     *  не мешают. Привязки к экрану/контроллеру ({@code screenRefId}/{@code
     *  controllerInstanceRefId}) сохраняются — копия изображает то же оборудование;
     *  автозаполнение ищет узлы-якоря только в ПЕРВОМ листе (D2), дублей не будет. */
    public SchemaSheet duplicateSchemaSheet(SchemaSheet sheet) {
        SchemaSheet src = requireLiveSheet(sheet);
        pushUndo(UiText.get("stageActions", "sheet.duplicate", src.getName()));
        SchemaMode mode = src.getMode();
        String name = UiText.get("stageModel", "sheet.copy", src.getName());
        for (int i = 2; schemaSheetNameProblem(mode, name, null) != null; i++) {
            name = UiText.get("stageModel", "sheet.copyNumber", src.getName(), Integer.toString(i));
        }
        SchemaSheet copy = new SchemaSheet(mode, name, src.getOrderIndex());
        copy.setDefaultFontSize(src.getDefaultFontSize());
        copy.setDefaultEdgeFontSize(src.getDefaultEdgeFontSize());
        // вставка сразу после исходного: всё, что правее, сдвигается на 1
        for (SchemaSheet s : schemaSheets(mode)) {
            if (s.getOrderIndex() > src.getOrderIndex()) {
                s.setOrderIndex(s.getOrderIndex() + 1);
            }
        }
        copy.setOrderIndex(src.getOrderIndex() + 1);
        currentScene.getSchemaSheets().add(copy);
        Map<String, String> nodeIdMap = new HashMap<>();
        for (SchemaNode n : schemaNodesOfSheet(currentScene, src.getId())) {
            SchemaNode c = n.copy();
            c.setId(java.util.UUID.randomUUID().toString());
            c.setSheetId(copy.getId());
            nodeIdMap.put(n.getId(), c.getId());
            currentScene.getSchemaNodes().add(c);
        }
        Map<String, String> edgeIdMap = new HashMap<>();
        for (SchemaEdge e : schemaEdgesOfSheet(currentScene, src.getId())) {
            SchemaEdge c = e.copy();
            c.setId(java.util.UUID.randomUUID().toString());
            edgeIdMap.put(e.getId(), c.getId());
            c.setSheetId(copy.getId());
            c.setFromNodeId(nodeIdMap.getOrDefault(e.getFromNodeId(), e.getFromNodeId()));
            c.setToNodeId(nodeIdMap.getOrDefault(e.getToNodeId(), e.getToNodeId()));
            currentScene.getSchemaEdges().add(c);
        }
        copy.setOpticalRoutes(src.getOpticalRoutes().stream().map(r -> r.remap(nodeIdMap, edgeIdMap)).toList());
        copy.setConverterPortLegend(src.isConverterPortLegend());
        copy.setSignalPortMappings(src.getSignalPortMappings().stream()
                .filter(java.util.Objects::nonNull).map(m -> m.remapSheet(nodeIdMap, edgeIdMap)).toList());
        copy.setSignalCardMappings(src.getSignalCardMappings().stream()
                .filter(java.util.Objects::nonNull).map(m -> m.remapSheet(nodeIdMap, edgeIdMap)).toList());
        SchemaSheetMigration.renumber(currentScene, mode);
        currentSchemaSheetIds.put(mode, copy.getId());
        changed();
        return copy;
    }

    /** Перемещение листа на позицию {@code newIndex} (0-based, в пределах листов его
     *  режима; вне диапазона — прижимается к краю). Порядок важен: ПЕРВЫЙ лист режима
     *  — тот, куда пишет автозаполнение (D2), и первый в экспорте/спецификации. */
    public void moveSchemaSheet(SchemaSheet sheet, int newIndex) {
        SchemaSheet live = requireLiveSheet(sheet);
        List<SchemaSheet> ordered = new ArrayList<>(schemaSheets(live.getMode()));
        int from = ordered.indexOf(live);
        int to = Math.max(0, Math.min(ordered.size() - 1, newIndex));
        if (from == to) {
            return;
        }
        pushUndo(UiText.get("stageActions", "sheet.reorder"));
        ordered.remove(from);
        ordered.add(to, live);
        for (int i = 0; i < ordered.size(); i++) {
            ordered.get(i).setOrderIndex(i);
        }
        changed();
    }

    private void requireSchemaSheetName(SchemaMode mode, String name, SchemaSheet ignore) {
        String problem = schemaSheetNameProblem(mode, name, ignore);
        if (problem != null) {
            throw new IllegalArgumentException(problem);
        }
    }

    private SchemaSheet liveSheet(SchemaSheet sheet) {
        if (sheet == null || currentScene == null) {
            return null;
        }
        SchemaSheetMigration.ensure(currentScene);
        return SchemaSheetMigration.sheetById(currentScene, sheet.getId());
    }

    private SchemaSheet requireLiveSheet(SchemaSheet sheet) {
        SchemaSheet live = liveSheet(sheet);
        if (live == null) {
            throw new IllegalArgumentException(modelMessage("diagram.missing"));
        }
        return live;
    }

    /** Лист, в который пишут добавления узлов режима {@code mode}: текущий лист, а на
     *  время автозаполнения — первый (см. {@link #schemaSheetOverrideId}). */
    private String targetSchemaSheetId(SchemaMode mode) {
        if (schemaSheetOverrideId != null) {
            SchemaSheet override = SchemaSheetMigration.sheetById(currentScene, schemaSheetOverrideId);
            if (override != null && override.getMode() == mode) {
                return override.getId();
            }
        }
        SchemaSheet sheet = currentSchemaSheet(mode);
        return sheet != null ? sheet.getId() : null;
    }

    /** Лист узла: сам {@code sheetId}, либо (узел без листа — собран в обход модели)
     *  первый лист его режима после наведения инварианта. */
    private String sheetIdOf(Scene scene, SchemaNode node) {
        if (node.getSheetId() == null && scene != null) {
            SchemaSheetMigration.ensure(scene);
        }
        return node.getSheetId();
    }

    /** Add each screen missing from the active sheet, with one undo entry and no duplicate nodes. */
    public int addAllScreenNodes(SchemaMode mode, double x, double y, double rowWidth) {
        if (currentScene == null) return 0;
        String sheetId = targetSchemaSheetId(mode);
        List<SchemaNode> existing = new ArrayList<>(schemaNodesOfSheet(currentScene, sheetId));
        Set<String> present = new HashSet<>();
        for (SchemaNode node : existing) if (node.getScreenRefId() != null) present.add(node.getScreenRefId());
        List<Screen> missing = currentScene.getScreens().stream().filter(screen -> !present.contains(screen.getId())).toList();
        if (missing.isEmpty()) return 0;
        return runBatch("Добавить все экраны", () -> {
            double px = x, py = y, rowHeight = 0;
            for (Screen screen : missing) {
                SchemaNode node = addSchemaNode(mode, SchemaNodeType.SCREEN, screen.getName(), px, py, screen.getId());
                autoFitScreenNode(node, screen);
                boolean occupied;
                do {
                    if (px > x && px + node.getWidth() > x + Math.max(200, rowWidth)) { px = x; py += rowHeight + 24; rowHeight = 0; }
                    occupied = false;
                    for (SchemaNode other : existing) {
                        if (px < other.getX()+other.getWidth()+24 && px+node.getWidth()+24 > other.getX()
                                && py < other.getY()+other.getHeight()+24 && py+node.getHeight()+24 > other.getY()) {
                            rowHeight = Math.max(rowHeight, other.getY()+other.getHeight()-py);
                            px = other.getX()+other.getWidth()+24; occupied = true; break;
                        }
                    }
                } while (occupied);
                node.setX(px); node.setY(py); existing.add(node);
                px += node.getWidth()+24; rowHeight = Math.max(rowHeight,node.getHeight());
            }
            return missing.size();
        });
    }

    public SchemaNode addSchemaNode(SchemaMode mode, SchemaNodeType type, String label, double x, double y,
                                     String screenRefId) {
        if (currentScene == null) {
            throw new IllegalStateException(UiText.get("stageActions", "scene.required"));
        }
        pushUndo(UiText.get("stageActions", "node.add"));
        SchemaNode n = new SchemaNode(mode, type, label, x, y, screenRefId);
        n.setSheetId(targetSchemaSheetId(mode)); // в открытый лист (2026-09-30)
        currentScene.getSchemaNodes().add(n);
        if (type == SchemaNodeType.SCREEN && screenRefId != null) {
            // Экран мог быть расключен ДО того, как для него завели блок в общей
            // схеме — тогда гнёзда нужно сразу подтянуть по факту уже существующих
            // цепочек, а не ждать следующего изменения расключения (баг-репорт).
            Screen scr = screenById(currentScene, screenRefId);
            if (scr != null) {
                if (mode == SchemaMode.POWER) {
                    resyncPowerSockets(scr);
                } else {
                    resyncSignalSockets(scr);
                }
            }
        }
        changed();
        return n;
    }

    private Screen screenById(Scene scene, String id) {
        if (scene == null || id == null) {
            return null;
        }
        for (Screen s : scene.getScreens()) {
            if (s.getId().equals(id)) {
                return s;
            }
        }
        return null;
    }

    /** Перемещение узла (драг мышью) — вызывать один раз по отпусканию кнопки, не на каждый кадр. */
    public void moveSchemaNode(SchemaNode node, double x, double y) {
        if (node.isPositionLocked()) {
            return;
        }
        pushUndo(UiText.get("stageActions", "node.move"));
        node.setX(x);
        node.setY(y);
        schemaAppearanceChanged();
    }

    /** Перемещение НЕСКОЛЬКИХ узлов ОДНИМ действием отмены — групповое
     *  перетаскивание многовыделения на общей схеме (баг-репорт: "возможность
     *  выделять несколько блоков... для перетаскивания и удаления"): без этого
     *  метода {@link #moveSchemaNode}, вызванный по кругу для каждого узла, дал
     *  бы ОТДЕЛЬНУЮ запись в истории на каждый узел — Ctrl+Z вернул бы только
     *  последний из них, а не всю группу разом. Вызывать один раз по отпусканию
     *  кнопки, как и {@link #moveSchemaNode}. */
    public void moveSchemaNodes(java.util.Map<SchemaNode, double[]> positions) {
        if (positions.isEmpty()) {
            return;
        }
        pushUndo(UiText.get("stageActions", "node.moveMany"));
        for (java.util.Map.Entry<SchemaNode, double[]> e : positions.entrySet()) {
            if (e.getKey().isPositionLocked()) {
                continue;
            }
            e.getKey().setX(e.getValue()[0]);
            e.getKey().setY(e.getValue()[1]);
        }
        schemaAppearanceChanged();
    }

    /** Закрепляет/освобождает положение группы блоков одной записью отмены. */
    public void setSchemaNodesPositionLocked(Collection<SchemaNode> nodes, boolean locked) {
        List<SchemaNode> changedNodes = nodes.stream()
                .filter(n -> n.isPositionLocked() != locked).toList();
        if (changedNodes.isEmpty()) {
            return;
        }
        pushUndo(locked ? UiText.get("stageActions", "node.lock") : UiText.get("stageActions", "node.unlock"));
        changedNodes.forEach(n -> n.setPositionLocked(locked));
        schemaAppearanceChanged();
    }

    /** Выравнивает незакреплённые блоки выбранной группы. Для распределения
     *  сохраняются крайние блоки, а промежутки между границами становятся равными. */
    public void alignSchemaNodes(Collection<SchemaNode> nodes, SchemaNodeAlignment alignment) {
        List<SchemaNode> targets = nodes.stream().filter(n -> !n.isPositionLocked()).toList();
        if (targets.size() < 2 || (alignment == SchemaNodeAlignment.DISTRIBUTE_HORIZONTAL
                || alignment == SchemaNodeAlignment.DISTRIBUTE_VERTICAL) && targets.size() < 3) {
            return;
        }
        pushUndo(UiText.get("stageActions", "node.align"));
        switch (alignment) {
            case LEFT -> {
                double x = targets.stream().mapToDouble(SchemaNode::getX).min().orElseThrow();
                targets.forEach(n -> n.setX(x));
            }
            case CENTER_HORIZONTAL -> {
                double min = targets.stream().mapToDouble(SchemaNode::getX).min().orElseThrow();
                double max = targets.stream().mapToDouble(n -> n.getX() + n.getWidth()).max().orElseThrow();
                double center = (min + max) / 2;
                targets.forEach(n -> n.setX(center - n.getWidth() / 2));
            }
            case RIGHT -> {
                double x = targets.stream().mapToDouble(n -> n.getX() + n.getWidth()).max().orElseThrow();
                targets.forEach(n -> n.setX(x - n.getWidth()));
            }
            case TOP -> {
                double y = targets.stream().mapToDouble(SchemaNode::getY).min().orElseThrow();
                targets.forEach(n -> n.setY(y));
            }
            case CENTER_VERTICAL -> {
                double min = targets.stream().mapToDouble(SchemaNode::getY).min().orElseThrow();
                double max = targets.stream().mapToDouble(n -> n.getY() + n.getHeight()).max().orElseThrow();
                double center = (min + max) / 2;
                targets.forEach(n -> n.setY(center - n.getHeight() / 2));
            }
            case BOTTOM -> {
                double y = targets.stream().mapToDouble(n -> n.getY() + n.getHeight()).max().orElseThrow();
                targets.forEach(n -> n.setY(y - n.getHeight()));
            }
            case DISTRIBUTE_HORIZONTAL -> distributeSchemaNodes(targets, true);
            case DISTRIBUTE_VERTICAL -> distributeSchemaNodes(targets, false);
        }
        schemaAppearanceChanged();
    }

    private static void distributeSchemaNodes(List<SchemaNode> targets, boolean horizontal) {
        List<SchemaNode> sorted = new ArrayList<>(targets);
        sorted.sort(java.util.Comparator.comparingDouble(n -> horizontal ? n.getX() : n.getY()));
        double firstEnd = horizontal ? sorted.get(0).getX() + sorted.get(0).getWidth()
                : sorted.get(0).getY() + sorted.get(0).getHeight();
        SchemaNode last = sorted.get(sorted.size() - 1);
        double lastStart = horizontal ? last.getX() : last.getY();
        double middleSize = 0;
        for (int i = 1; i < sorted.size() - 1; i++) {
            middleSize += horizontal ? sorted.get(i).getWidth() : sorted.get(i).getHeight();
        }
        double gap = (lastStart - firstEnd - middleSize) / (sorted.size() - 1);
        double next = firstEnd + gap;
        for (int i = 1; i < sorted.size() - 1; i++) {
            SchemaNode n = sorted.get(i);
            if (horizontal) {
                n.setX(next);
                next += n.getWidth() + gap;
            } else {
                n.setY(next);
                next += n.getHeight() + gap;
            }
        }
    }

    /** «Расставить блоки»: авторасстановка ВСЕХ блоков открытого листа режима {@code mode} колонками
     *  слева направо по типу оборудования (правила — {@link
     *  com.vjstb.ledscheme.service.schemalayout.SchemaAutoArrange}), одна запись отмены. Связи с
     *  ручными изломами ({@link EdgeRouteMode#MANUAL}) после переноса блоков повисли бы в воздухе —
     *  они переводятся в «Авто под 90°» с очисткой изломов (как «Перетрассировать»); автоматические и
     *  прямые связи не затрагиваются. Возвращает число перемещённых блоков. */
    public int arrangeSchemaNodes(SchemaMode mode) {
        java.util.Map<SchemaNode, double[]> positions =
                com.vjstb.ledscheme.service.schemalayout.SchemaAutoArrange.arrange(
                        schemaNodesForCurrentScene(mode), mode);
        positions.entrySet().removeIf(e -> e.getKey().isPositionLocked());
        if (positions.isEmpty()) {
            return 0;
        }
        pushUndo(UiText.get("stageActions", "node.arrange"));
        positions.forEach((node, xy) -> {
            node.setX(xy[0]);
            node.setY(xy[1]);
        });
        for (SchemaEdge edge : schemaEdgesForCurrentScene(mode)) {
            boolean endpointMoved = positions.keySet().stream().anyMatch(node -> node.getId().equals(edge.getFromNodeId())
                    || node.getId().equals(edge.getToNodeId()));
            if (endpointMoved && edge.effectiveRouteMode() == EdgeRouteMode.MANUAL) {
                edge.setRouteMode(EdgeRouteMode.AUTO);
                edge.setWaypoints(List.of());
            }
        }
        changed();
        return positions.size();
    }

    private static final double SCHEMA_NODE_MIN_WIDTH = 110;
    private static final double SCHEMA_NODE_MIN_HEIGHT = 44;

    /** Изменение размера узла (драг за угол) — вызывать один раз по отпусканию кнопки. */
    public void resizeSchemaNode(SchemaNode node, double width, double height) {
        pushUndo(UiText.get("stageActions", "node.resize"));
        node.setWidth(Math.max(SCHEMA_NODE_MIN_WIDTH, width));
        node.setHeight(Math.max(SCHEMA_NODE_MIN_HEIGHT, height));
        schemaAppearanceChanged();
    }

    /** Растягивает узел так, чтобы были видны ВСЕ его гнёзда (карты сигнала или
     *  разъёмы питания) без наложений и без обрезки в overflow — вызывается при
     *  создании узла из пресета и при добавлении карты/разъёма к уже существующему
     *  узлу. Только РАСТЯГИВАЕТ по ОБЕИМ осям (docs/schema-ports-rework/PLAN.md,
     *  задача T2.2 — раньше растягивала только высоту, что и было одной из причин
     *  неудобного вертикального режима, см. DIALOG.md реплика 1, п.5), не уменьшает
     *  то, что пользователь уже подстроил вручную крупнее необходимого.
     *
     *  <p>Геометрия — целиком в {@link com.vjstb.ledscheme.service.schemalayout.NodePortLayout}
     *  (раньше числа шага строки/шапки карты были продублированы здесь И в {@code
     *  SchemaCanvasPanel} и незаметно разошлись — 13 и 14, см. DIALOG.md). Ориентация
     *  берётся с самого узла ({@code null} — как {@link
     *  com.vjstb.ledscheme.model.NodeOrientation#RIGHT}, у {@code AppModel} нет
     *  доступа к умолчанию профиля — та настройка живёт в {@code SettingsManager}
     *  на стороне UI). Свёртка незадействованных групп считается как БЫ ВСЕГДА
     *  развёрнутой ({@code defaultCollapsed=Boolean.FALSE}, см. {@code
     *  GroupDisplayMode#ALWAYS_EXPANDED}) — это заведомо не МЕНЬШИЙ размер, чем при
     *  любом ДРУГОМ режиме отображения групп ({@code ALWAYS_COLLAPSED}/{@code AUTO}
     *  всегда дают ту же или меньшую ширину/высоту, развёрнутая группа не бывает
     *  занимает меньше места, чем свёрнутая), поэтому блок гарантированно не
     *  окажется тесным ни при каком реальном режиме. */
    /** Связи того же режима на листе узла {@code node} текущей сцены. */
    private List<SchemaEdge> schemaEdgesInSheetOf(SchemaNode node) {
        if (currentScene == null) {
            return List.of();
        }
        String sheetId = sheetIdOf(currentScene, node);
        if (sheetId == null) {
            return schemaEdgesForCurrentScene(node.getMode());
        }
        List<SchemaEdge> result = new ArrayList<>();
        for (SchemaEdge e : schemaEdgesOfSheet(currentScene, sheetId)) {
            if (e.getMode() == node.getMode()) {
                result.add(e);
            }
        }
        return result;
    }

    // ---- размер шрифта схемы (запрос 2026-09-30, пункт 1, трек C4) ----

    /** Лист, к которому относится узел/связь режима {@code mode}, БЕЗ наведения
     *  инварианта листов ({@link SchemaSheetMigration#ensure} обходит все узлы и связи
     *  сцены — а это вызывается на КАЖДЫЙ узел и КАЖДУЮ связь при каждой перерисовке
     *  холста, получился бы квадрат). Узел без/с битым {@code sheetId} принадлежит
     *  первому листу режима — то же правило, что у самого инварианта. */
    private SchemaSheet sheetForFontLookup(SchemaMode mode, String sheetId) {
        if (currentScene == null) {
            return null;
        }
        SchemaSheet sheet = SchemaSheetMigration.sheetById(currentScene, sheetId);
        if (sheet != null && (mode == null || sheet.getMode() == mode)) {
            return sheet;
        }
        List<SchemaSheet> sheets = SchemaSheetMigration.sheetsOf(currentScene, mode != null ? mode : SchemaMode.POWER);
        return sheets.isEmpty() ? null : sheets.get(0);
    }

    /** Размер шрифта блока, заданный явно: свой {@link SchemaNode#getFontSize()},
     *  иначе умолчание его схемы ({@link SchemaSheet#getDefaultFontSize()}); {@code
     *  null} — стандартный (в этом случае холст не подменяет унаследованный шрифт). */
    public Integer schemaNodeFontSizeOverride(SchemaNode node) {
        return com.vjstb.ledscheme.service.schemalayout.SchemaFontSizes.nodeOverride(node,
                sheetForFontLookup(node.getMode(), node.getSheetId()));
    }

    /** Итоговый размер шрифта подписей блока (пункты): свой → умолчание схемы →
     *  стандарт. ЕДИНАЯ точка чтения — отрисовка, раскладка гнёзд и минимальный
     *  размер блока обязаны брать размер отсюда, иначе блок нарисуется одним шрифтом,
     *  а подогнан будет под другой. */
    public int effectiveNodeFontSize(SchemaNode node) {
        return com.vjstb.ledscheme.service.schemalayout.SchemaFontSizes.nodeSize(node,
                sheetForFontLookup(node.getMode(), node.getSheetId()));
    }

    /** Размер шрифта подписи линии, заданный явно: свой, иначе умолчание схемы
     *  ({@link SchemaSheet#getDefaultEdgeFontSize()}); {@code null} — стандартный. */
    public Integer schemaEdgeFontSizeOverride(SchemaEdge edge) {
        return com.vjstb.ledscheme.service.schemalayout.SchemaFontSizes.edgeOverride(edge,
                sheetForFontLookup(edge.getMode(), edge.getSheetId()));
    }

    /** Итоговый размер шрифта подписи линии (пункты): свой → умолчание схемы →
     *  стандарт. См. {@link #effectiveNodeFontSize}. */
    public int effectiveEdgeFontSize(SchemaEdge edge) {
        return com.vjstb.ledscheme.service.schemalayout.SchemaFontSizes.edgeSize(edge,
                sheetForFontLookup(edge.getMode(), edge.getSheetId()));
    }

    /** Кнопка «Шрифт схемы…»: размер шрифта по умолчанию для блоков ({@code
     *  nodeSize}) и подписей линий ({@code edgeSize}) листа; {@code null}/0 —
     *  стандартный. Блоки и линии с СОБСТВЕННЫМ размером (контекстное меню) не
     *  меняются, а число в узлы/связи не пишется вовсе — иначе они стали бы
     *  «кастомными» (см. {@link com.vjstb.ledscheme.service.schemalayout.SchemaFontSizes}).
     *  Блоки листа затем подгоняются под новый шрифт ({@link #autoFitNodeToPorts},
     *  только растут — как после смены шрифта одного блока), всё одной записью
     *  отмены. Без изменений (оба значения те же) — ни отмены, ни оповещения. */
    public void setSchemaSheetFontSizes(SchemaSheet sheet, Integer nodeSize, Integer edgeSize) {
        SchemaSheet live = requireLiveSheet(sheet);
        Integer n = com.vjstb.ledscheme.service.schemalayout.SchemaFontSizes.normalize(nodeSize);
        Integer e = com.vjstb.ledscheme.service.schemalayout.SchemaFontSizes.normalize(edgeSize);
        if (java.util.Objects.equals(n, live.getDefaultFontSize())
                && java.util.Objects.equals(e, live.getDefaultEdgeFontSize())) {
            return;
        }
        pushUndo(UiText.get("stageActions", "sheet.font"));
        live.setDefaultFontSize(n);
        live.setDefaultEdgeFontSize(e);
        for (SchemaNode node : schemaNodesOfSheet(currentScene, live.getId())) {
            autoFitNodeToPorts(node);
        }
        schemaAppearanceChanged();
    }

    /** Умолчание свёртки групп гнёзд для режима схемы (из профиля пользователя; AppModel профиль не видит). Задаёт UI;
     *  {@code null} в ответе — «авто» (свёрнуты незадействованные). По умолчанию — как раньше, «всегда развёрнуто». */
    private java.util.function.Function<SchemaMode, Boolean> groupCollapseDefault = m -> Boolean.FALSE;

    public void setGroupCollapseDefault(java.util.function.Function<SchemaMode, Boolean> f) {
        this.groupCollapseDefault = f != null ? f : m -> Boolean.FALSE;
    }

    public void autoFitNodeToPorts(SchemaNode node) {
        List<com.vjstb.ledscheme.service.schemalayout.NodePortLayout.CardGroup> cardGroups = new ArrayList<>();
        for (SchemaCard c : node.getCards()) {
            cardGroups.add(new com.vjstb.ledscheme.service.schemalayout.NodePortLayout.CardGroup(
                    c.getId(), c.getName(), c.getPorts()));
        }
        if (!node.getPowerConnectors().isEmpty()) {
            cardGroups.add(new com.vjstb.ledscheme.service.schemalayout.NodePortLayout.CardGroup(
                    null, null, node.getPowerConnectors()));
        }
        if (cardGroups.isEmpty()) {
            return;
        }
        com.vjstb.ledscheme.model.NodeOrientation orientation = node.getOrientation() != null
                ? node.getOrientation() : com.vjstb.ledscheme.model.NodeOrientation.RIGHT;
        // размер шрифта блока -- единое разрешение «свой -> умолчание схемы -> стандарт»
        // (запрос 2026-09-30, пункт 1, трек C4), а не node.getFontSize() напрямую
        int labelFontSize = effectiveNodeFontSize(node);
        // labelPaddingPx -- как и ориентация выше, AppModel не видит текущий профиль
        // (SettingsManager -- дело UI); берём максимум спиннера "Отступ подписей..."
        // в PreferencesDialog (0..20), а не 0 -- тем же принципом "заведомо не
        // МЕНЬШИЙ размер", что и defaultCollapsed=FALSE ниже (0 занизил бы минимум
        // для любого пользователя с реально ненулевым отступом).
        var in = new com.vjstb.ledscheme.service.schemalayout.NodePortLayout.Input(
                node.getMode(), node.getType(), orientation, cardGroups,
                // связи ЛИСТА узла, а не открытого листа: узел может стоять не на
                // текущем листе (автозаполнение пишет в первый, D2 — 2026-09-30)
                schemaEdgesInSheetOf(node), node.getPortPlacements(), node.isOnlyUsedPorts(),
                groupCollapseDefault.apply(node.getMode()), getInterfaceTypes(),
                com.vjstb.ledscheme.service.schemalayout.TextMeasure.awt(), labelFontSize, 20);
        com.vjstb.ledscheme.service.schemalayout.NodePortLayout.Size size =
                com.vjstb.ledscheme.service.schemalayout.NodePortLayout.minimumSize(in);
        if (node.getWidth() < size.width()) {
            node.setWidth(size.width());
        }
        if (node.getHeight() < size.height()) {
            node.setHeight(size.height());
        }
    }

    /** Целевой размер одной ячейки-кабинета (px) на миниатюре расключения узла
     *  общей схемы — ориентир для {@link #autoFitScreenNode}. Сама миниатюра
     *  (SchemaCanvasPanel.wiringThumbGeometry) вписывает содержимое в ЛЮБОЙ заданный
     *  размер узла равномерным масштабом по ОБОИМ измерениям сразу — поэтому, чтобы
     *  узел получился "чуть больше" содержимого СИММЕТРИЧНО (не только по одной оси),
     *  здесь используются РОВНО ТЕ ЖЕ константы отступов (top/pad), что и в
     *  wiringThumbGeometry, а не независимо подобранные — раньше (баг-репорт: "для
     *  вертикальных схем это работает нормально, а для горизонтальных кривовато")
     *  ширина считалась от {@code cols*cellW} (просто число колонок), а высота — от
     *  {@code rows*cellH + 46} (просто число строк), с РАЗНЫМИ фиксированными
     *  добавками (8px справа, 46px снизу) независимо от формы охвата кабинетов —
     *  для НИЗКОЙ широкой сетки (мало строк, много столбцов) фиксированная высотная
     *  добавка 46 составляла ЗАМЕТНУЮ долю итоговой высоты блока, тогда как узкая
     *  добавка 8 у ширины — нет, из-за чего пропорции блока расходились с реальными
     *  пропорциями содержимого (охват в мм через {@link ScreenLogic#cabinetExtentMm})
     *  именно на широких экранах — для высоких узких экранов та же абсолютная
     *  рассинхронизация тонула в большом числе строк и была незаметна. */
    private static final double SCREEN_THUMB_TARGET_CELL_PX = 22;
    /** Ровно {@code top(34) + pad(4)} из {@code SchemaCanvasPanel.wiringThumbGeometry}
     *  (полоса контроллеров сигнала/{@code barH} сюда сознательно не включена — та
     *  же приблизительность, что была и раньше, только РАСТЯГИВАЕТ высоту, не
     *  обрезает). */
    private static final double SCREEN_THUMB_HEADER_PAD = 38;
    /** Ровно {@code pad*2(=4*2)} из wiringThumbGeometry (запас слева/справа). */
    private static final double SCREEN_THUMB_SIDE_PAD = 8;
    private static final double SCREEN_THUMB_MIN_WIDTH = 140;

    /** Целевые ширина/высота блока под миниатюру расключения этого экрана — "чуть
     *  больше" реального охвата кабинетов (мм) при фиксированном целевом масштабе
     *  ячейки (не подогнанные ПОД произвольный аспект). Используется только как
     *  СТАРТОВЫЙ размер нового узла (см. {@link #autoFitScreenNode}) — сам блок
     *  пользователь потом свободно тянет за уголок (см. {@link
     *  #screenWiringHeightForWidth}/{@link #screenWiringWidthForHeight} — ими
     *  ограничен именно ЭТОТ drag, чтобы миниатюра при перетаскивании всегда
     *  заполняла блок без пустот, а не оставалась зафиксированной на этом
     *  стартовом масштабе). {@code null} — нет данных о типе кабинета/сетке
     *  экрана. */
    public double[] screenNodeFitSize(Screen scr) {
        CabinetType t = typeOf(scr);
        if (t == null || t.getWidthMm() <= 0 || t.getHeightMm() <= 0 || scr.getCols() <= 0 || scr.getRows() <= 0) {
            return null;
        }
        // Тот же охват (мм), что вычисляет сама миниатюра при отрисовке (учитывает
        // кабинеты, вытащенные свободным смещением за номинальную сетку) — целевой
        // масштаб фиксирует ШИРИНУ ячейки в SCREEN_THUMB_TARGET_CELL_PX, высота
        // ячейки следует из реального соотношения сторон типа кабинета САМА, без
        // отдельного пересчёта — ровно так же, как cellW/cellH в wiringThumbGeometry.
        double scale = SCREEN_THUMB_TARGET_CELL_PX / t.getWidthMm();
        double[] ext = ScreenLogic.cabinetExtentMm(scr, t, workspace);
        double contentW = (ext[2] - ext[0]) * scale;
        double contentH = (ext[3] - ext[1]) * scale;
        double neededW = Math.max(SCREEN_THUMB_MIN_WIDTH, contentW + SCREEN_THUMB_SIDE_PAD);
        double neededH = contentH + SCREEN_THUMB_HEADER_PAD;
        return new double[]{neededW, neededH};
    }

    /** Высота блока, В ТОЧНОСТИ вмещающая миниатюру расключения БЕЗ пустого поля,
     *  если ширина блока равна {@code desiredWidth} — та же формула, что {@link
     *  #screenNodeFitSize}, но масштаб миниатюры выводится ИЗ заданной ширины
     *  (то, что реально тянет пользователь мышью), а не из фиксированного целевого
     *  размера ячейки. Так перетаскивание уголка узла-экрана в режиме «схема
     *  расключения» (см. {@code SchemaCanvasPanel}, mouseDragged) одновременно и
     *  меняет масштаб миниатюры (крупнее/детальнее ИЛИ мельче/символичнее — запрос
     *  пользователя: "если схема большая, схема расключения нужна чисто
     *  символическая, а если не слишком большая — подробная"), и держит обводку
     *  блока БЕЗ пустот на любом выбранном размере (запрос: "общий размер блока
     *  должен выравниваться в зависимости от текущего размера схемы расключения с
     *  учётом шапки с названием экрана вверху блока" — шапка/боковой отступ здесь
     *  учтены как фиксированные {@link #SCREEN_THUMB_HEADER_PAD}/{@link
     *  #SCREEN_THUMB_SIDE_PAD}, НЕ масштабируются вместе с сеткой кабинетов, как и
     *  в реальной отрисовке {@code SchemaCanvasPanel.wiringThumbGeometry}).
     *  {@code null} — нет данных (тип кабинета/сетка) или {@code desiredWidth}
     *  не оставляет места под сетку за вычетом бокового отступа. */
    public Double screenWiringHeightForWidth(Screen scr, double desiredWidth) {
        CabinetType t = typeOf(scr);
        if (t == null || t.getWidthMm() <= 0 || t.getHeightMm() <= 0 || scr.getCols() <= 0 || scr.getRows() <= 0) {
            return null;
        }
        double[] ext = ScreenLogic.cabinetExtentMm(scr, t, workspace);
        double extW = ext[2] - ext[0], extH = ext[3] - ext[1];
        double availW = desiredWidth - SCREEN_THUMB_SIDE_PAD;
        if (extW <= 0 || availW <= 0) {
            return null;
        }
        double scale = availW / extW;
        return extH * scale + SCREEN_THUMB_HEADER_PAD;
    }

    /** Обратное к {@link #screenWiringHeightForWidth} — ширина блока, В ТОЧНОСТИ
     *  вмещающая миниатюру без пустого поля при заданной высоте (для drag'а,
     *  начатого преимущественно по вертикали). */
    public Double screenWiringWidthForHeight(Screen scr, double desiredHeight) {
        CabinetType t = typeOf(scr);
        if (t == null || t.getWidthMm() <= 0 || t.getHeightMm() <= 0 || scr.getCols() <= 0 || scr.getRows() <= 0) {
            return null;
        }
        double[] ext = ScreenLogic.cabinetExtentMm(scr, t, workspace);
        double extW = ext[2] - ext[0], extH = ext[3] - ext[1];
        double availH = desiredHeight - SCREEN_THUMB_HEADER_PAD;
        if (extH <= 0 || availH <= 0) {
            return null;
        }
        double scale = availH / extH;
        return extW * scale + SCREEN_THUMB_SIDE_PAD;
    }

    /** Растягивает свежедобавленный узел-ссылку на экран (см. {@link #autoPopulateSchema})
     *  до размера, в котором миниатюра его расключения (см.
     *  {@link com.vjstb.ledscheme.settings.UserProfile#isSchemaScreensAsWiringDiagram()})
     *  реально читаема — дефолтный размер нового узла (175×56, см. конструктор
     *  {@link SchemaNode}) рассчитан на компактный блок оборудования без деталей.
     *  ТОЛЬКО стартовый ("сохранённый") размер узла — реальная отрисовка блока в
     *  режиме "схема расключения" на этот сохранённый размер уже не смотрит вовсе
     *  (см. {@link #screenNodeFitSize}, вызывается СВЕЖО на каждый кадр из
     *  {@code SchemaCanvasPanel}); здесь как и раньше — только РАСТЯГИВАЕТ, не
     *  уменьшает, полезно ГЛАВНЫМ ОБРАЗОМ как разумный default для обычного (не
     *  wiring-diagram) отображения узла и как размер, из которого стартует resize
     *  мышью, если пользователь позже выключит "схему расключения" для этого узла. */
    private void autoFitScreenNode(SchemaNode node, Screen scr) {
        double[] size = screenNodeFitSize(scr);
        if (size == null) {
            return;
        }
        if (node.getWidth() < size[0]) {
            node.setWidth(size[0]);
        }
        if (node.getHeight() < size[1]) {
            node.setHeight(size[1]);
        }
    }

    public void updateSchemaNode(SchemaNode node, String label, SchemaNodeType type, String screenRefId) {
        pushUndo(UiText.get("stageActions", "node.edit"));
        node.setLabel(label);
        node.setType(type);
        node.setScreenRefId(screenRefId);
        changed();
    }

    // ---- T3.3: ориентация/раскладка гнёзд узла (docs/schema-ports-rework/PLAN.md) ----

    /** Явная ориентация НЕСКОЛЬКИХ узлов ОДНИМ действием отмены — как {@link
     *  #moveSchemaNodes}/{@link #deleteSchemaNodes}, меню блока может быть вызвано
     *  на многовыделении. {@code orientation == null} возвращает узел к умолчанию
     *  профиля (см. {@link SchemaNode#getOrientation()}). */
    public void setSchemaNodesOrientation(Collection<SchemaNode> nodes, NodeOrientation orientation) {
        if (nodes.isEmpty()) {
            return;
        }
        pushUndo(UiText.get("stageActions", "node.orient"));
        for (SchemaNode n : nodes) {
            n.setOrientation(orientation);
        }
        schemaAppearanceChanged();
    }

    /** «Повернуть по часовой» (Ctrl+R) — на многовыделение, одна запись отмены.
     *  Узел без явной ориентации поворачивается от базовой {@link
     *  NodeOrientation#RIGHT} (тот же базис, что {@link #autoFitNodeToPorts}). */
    public void rotateSchemaNodes(Collection<SchemaNode> nodes) {
        if (nodes.isEmpty()) {
            return;
        }
        pushUndo(UiText.get("stageActions", "node.rotate"));
        NodeOrientation[] values = NodeOrientation.values();
        for (SchemaNode n : nodes) {
            NodeOrientation current = n.getOrientation() != null ? n.getOrientation() : NodeOrientation.RIGHT;
            n.setOrientation(values[(current.ordinal() + 1) % values.length]);
        }
        schemaAppearanceChanged();
    }

    /** «Только задействованные гнёзда» — на многовыделение, одна запись отмены. */
    public void setOnlyUsedPorts(Collection<SchemaNode> nodes, boolean onlyUsedPorts) {
        if (nodes.isEmpty()) {
            return;
        }
        pushUndo(UiText.get("stageActions", "socket.used"));
        for (SchemaNode n : nodes) {
            n.setOnlyUsedPorts(onlyUsedPorts);
        }
        schemaAppearanceChanged();
    }

    /** «Карты вместо мелких модулей» на блоке(ах) экрана — см. {@link SchemaNode#isUnitsWhenSmall()}. */
    public void setSchemaNodesUnitsWhenSmall(Collection<SchemaNode> nodes, boolean unitsWhenSmall) {
        if (nodes.isEmpty()) {
            return;
        }
        pushUndo(UiText.get("stageActions", "module.compact"));
        for (SchemaNode n : nodes) {
            n.setUnitsWhenSmall(unitsWhenSmall);
        }
        schemaAppearanceChanged();
    }

    /** Размер шрифта заголовка/подписей блока(ов) — на многовыделение, одна запись
     *  отмены, как {@link #setSchemaNodesOrientation}. {@code fontSize == null}
     *  возвращает блок к размеру ЕГО СХЕМЫ (а если у схемы он не задан — к стандартному,
     *  см. {@link #effectiveNodeFontSize}). */
    public void setSchemaNodesFontSize(Collection<SchemaNode> nodes, Integer fontSize) {
        if (nodes.isEmpty()) {
            return;
        }
        pushUndo(UiText.get("stageActions", "node.font"));
        for (SchemaNode n : nodes) {
            n.setFontSize(fontSize);
            // как и при смене шрифта схемы (setSchemaSheetFontSizes, запрос 2026-09-30):
            // блок подгоняется под новый размер подписей (только растёт) — иначе
            // «0 = как у схемы» мог бы оставить блок тесным
            autoFitNodeToPorts(n);
        }
        schemaAppearanceChanged();
    }

    /** «Вернуть раскладку гнёзд по умолчанию» — удаляет ВСЕ {@link PortPlacement}
     *  узла (сторона/порядок/свёртка/роль/транзит), не только по одной группе;
     *  на многовыделение, одна запись отмены. Узлы без единой записи пропускаются,
     *  чтобы не засорять историю отмены действием, которое ничего не меняет. */
    public void resetPortPlacements(Collection<SchemaNode> nodes) {
        List<SchemaNode> affected = new ArrayList<>();
        for (SchemaNode n : nodes) {
            if (!n.getPortPlacements().isEmpty()) {
                affected.add(n);
            }
        }
        if (affected.isEmpty()) {
            return;
        }
        pushUndo(UiText.get("stageActions", "socket.reset"));
        for (SchemaNode n : affected) {
            n.getPortPlacements().clear();
        }
        changed();
    }

    /** Существующая или новая запись {@link PortPlacement} группы {@code portId} узла
     *  {@code node} — точечные мутаторы группы ниже читают-правят-пишут через неё, а
     *  не через отдельные поля {@link SchemaNode}, поэтому и хранится ровно так же,
     *  как загружается из старого проекта (см. {@link PortPlacement} javadoc). */
    private PortPlacement placementOrCreate(SchemaNode node, String portId) {
        PortPlacement existing = node.findPortPlacement(portId);
        if (existing != null) {
            return existing;
        }
        PortPlacement created = new PortPlacement(portId);
        node.getPortPlacements().add(created);
        return created;
    }

    /** Запись без единого переопределения бесполезно хранить (и она пережила бы
     *  {@link #resetPortPlacements}, если бы формально осталась в списке) — см.
     *  {@link PortPlacement#isEmpty()}. */
    private void prunePlacementIfEmpty(SchemaNode node, PortPlacement p) {
        if (p.isEmpty()) {
            node.getPortPlacements().remove(p);
        }
    }

    /** Перенос группы {@code portId} на сторону {@code side} с позицией {@code order}
     *  среди остальных групп той же стороны — целевой мутатор перетаскивания группы
     *  мышью (PLAN.md, задача T3.3). {@code side == null} возвращает сторону группы
     *  под автоматическое правило ({@code SideRules}), {@code order == null} —
     *  под естественный порядок карт узла. */
    public void setPortPlacement(SchemaNode node, String portId, NodeSide side, Double order) {
        pushUndo(UiText.get("stageActions", "socket.move"));
        PortPlacement p = placementOrCreate(node, portId);
        p.setSide(side);
        p.setOrder(order);
        prunePlacementIfEmpty(node, p);
        changed();
    }

    /** «Свернуть / Развернуть / Авто» в меню группы — {@code collapsed == null}
     *  возвращает группу под автоматическое правило (свёрнута, если не задействована,
     *  см. {@code GroupDisplayMode}/{@code NodePortLayout}). */
    public void setGroupCollapsed(SchemaNode node, String portId, Boolean collapsed) {
        pushUndo(UiText.get("stageActions", "socket.collapse"));
        PortPlacement p = placementOrCreate(node, portId);
        p.setCollapsed(collapsed);
        prunePlacementIfEmpty(node, p);
        changed();
    }

    /** «Роль в этом проекте ▸» в меню группы — {@code role == null} возвращает роль
     *  под библиотеку/эвристику ({@code PortRoleResolver}). */
    public void setPortRoleOverride(SchemaNode node, String portId, InterfaceRole role) {
        pushUndo(UiText.get("stageActions", "socket.role"));
        PortPlacement p = placementOrCreate(node, portId);
        p.setRoleOverride(role);
        prunePlacementIfEmpty(node, p);
        changed();
    }

    /** «Транзит ▸ авто / да / нет» в меню группы — {@code thru == null} возвращает
     *  транзит под авто-угадывание ({@code ThruResolver}). */
    public void setOpticalSocketRole(SchemaNode node, String groupId, int socket, OpticalRoute.Role role) {
        SchemaNode live = OpticalRouting.node(currentScene, node.getId());
        CardPort group = live == null ? null : OpticalRouting.group(live.getCards(), groupId);
        if (live == null || live.getType() != SchemaNodeType.CONTROLLER || group == null
                || !OpticalRouting.fiber(group) || socket < 1 || socket > group.getCount())
            throw new IllegalArgumentException(UiText.get("opticalRouting", "invalid"));
        PortPlacement previous = live.findPortPlacement(groupId);
        if (java.util.Objects.equals(previous == null ? null : previous.getOpticalRoles().get(socket), role)) return;
        pushUndo(UiText.get("opticalRouting", "role"));
        PortPlacement placement = placementOrCreate(live, groupId);
        if (role == null) placement.getOpticalRoles().remove(socket); else placement.getOpticalRoles().put(socket, role);
        prunePlacementIfEmpty(live, placement);
        changed();
    }

    public void setOpticalRoute(SchemaSheet sheet, OpticalRoute route) {
        SchemaSheet live = requireLiveSheet(sheet);
        if (live.getMode() != SchemaMode.SIGNAL || !OpticalRouting.valid(this, currentScene, live.getId(), route))
            throw new IllegalArgumentException(UiText.get("opticalRouting", "invalid"));
        // One declaration per frozen physical source socket; aliases may share destination outputs.
        if (live.getOpticalRoutes().stream().anyMatch(r -> !r.id().equals(route.id())
                && ((r.controllerId().equals(route.controllerId()) && r.cardId().equals(route.cardId())
                && r.fiberGroupId().equals(route.fiberGroupId()) && r.fiberSocket() == route.fiberSocket())
                || java.util.Objects.equals(OpticalRouting.sourceSocket(currentScene, r), OpticalRouting.sourceSocket(currentScene, route)))))
            throw new IllegalArgumentException(UiText.get("opticalRouting", "conflict"));
        pushUndo(UiText.get("opticalRouting", "configure"));
        live.getOpticalRoutes().removeIf(r -> r.id().equals(route.id()));
        live.getOpticalRoutes().add(route);
        changed();
    }

    public void addRoutedSignalChain(OpticalRoute.Port port, List<String> cabinetIds) {
        if (currentScene == null || currentScreen == null || cabinetIds.isEmpty()) return;
        requireRoutedPort(port, null);
        if (!OpticalRouting.allowsEndpoint(this, currentScene, port, cabinetIds, false))
            throw new IllegalArgumentException(UiText.get("opticalRouting", "invalid"));
        validateCabinetIdsAcrossScene(cabinetIds, ChainUnits.Mode.SIGNAL);
        if (cabinetIds.stream().anyMatch(this::isCabinetWiredForSignal))
            throw new IllegalArgumentException(UiText.get("opticalRouting", "conflict"));
        pushUndo(UiText.get("stageActions", "signal.add"));
        SignalChain chain = new SignalChain(null, false, cabinetIds);
        chain.setRoutedPort(port);
        currentScene.getSignalChains().add(chain);
        resyncSignalSockets(currentScreen);
        changed();
    }

    private void requireRoutedPort(OpticalRoute.Port port, SignalChain except) {
        if (!OpticalRouting.valid(this, currentScene, port))
            throw new IllegalArgumentException(UiText.get("opticalRouting", "invalid"));
        if (OpticalRouting.occupied(currentScene, port, except))
            throw new IllegalArgumentException(UiText.get("opticalRouting", "conflict"));
        // An existing explicit legacy mapping also owns the physical Ethernet socket.
        for (SchemaSheet sheet : currentScene.getSchemaSheets()) for (SignalPortMapping m :
                new SignalPortLegend.Routes(this, currentScene, sheet.getId()).resolve(sheet).effective()) {
            if (m != null && m.converterNodeId().equals(port.converterNodeId())
                    && m.converterPortGroupId().equals(port.groupId()) && m.converterPort() == port.port()
                    && SignalPortLegend.inputs(this, currentScene).stream().anyMatch(i -> i.source().equals(SignalPortLegend.source(m))))
                throw new IllegalArgumentException(UiText.get("opticalRouting", "conflict"));
        }
    }

    public void setDirectSignalBackup(String chainId, Integer port) {
        SignalChain chain = currentScene.getSignalChains().stream().filter(c -> c.getId().equals(chainId)).findFirst().orElseThrow();
        if (port != null) {
            ControllerInstance owner = controllerForPortInScene(currentScene, port);
            if (owner == null || owner.ethernetPoolLocalPort(port - portOffsetOf(currentScene, owner)) == null
                    || java.util.Objects.equals(chain.getPortNumber(), port)
                    || currentScene.getSignalChains().stream().filter(c -> c != chain).anyMatch(c ->
                    java.util.Objects.equals(c.getPortNumber(), port) || java.util.Objects.equals(c.getBackupPortNumber(), port)))
                throw new IllegalArgumentException(UiText.get("opticalRouting", "conflict"));
        }
        pushUndo(UiText.get("opticalRouting", "backup"));
        chain.setBackupRoutedPort(null); chain.setBackupPortNumber(port);
        resyncSignalSockets(currentScreen); changed();
    }

    public void setRoutedSignalBackup(String chainId, OpticalRoute.Port port) {
        SignalChain chain = currentScene.getSignalChains().stream().filter(c -> c.getId().equals(chainId)).findFirst().orElseThrow();
        if (port != null) {
            requireRoutedPort(port, chain);
            if (!OpticalRouting.allowsEndpoint(this, currentScene, port, chain.getCabinetInstanceIds(), true))
                throw new IllegalArgumentException(UiText.get("opticalRouting", "invalid"));
            if (OpticalRouting.sameOutput(chain.getRoutedPort(), port))
                throw new IllegalArgumentException(UiText.get("opticalRouting", "conflict"));
        }
        pushUndo(UiText.get("opticalRouting", "backup"));
        chain.setBackupRoutedPort(port);
        chain.setBackupPortNumber(null);
        resyncSignalSockets(currentScreen);
        changed();
    }

    public void setPortThruOverride(SchemaNode node, String portId, Boolean thru) {
        pushUndo(UiText.get("stageActions", "socket.thru"));
        PortPlacement p = placementOrCreate(node, portId);
        p.setThruOverride(thru);
        prunePlacementIfEmpty(node, p);
        changed();
    }

    /** Баг-репорт: "удаление блока не отменяется через ctrl+Z" — см. {@link #pushUndo()}. */
    public void deleteSchemaNode(SchemaNode node) {
        if (currentScene == null) {
            return;
        }
        pushUndo(UiText.get("stageActions", "node.delete"));
        currentScene.getSchemaNodes().remove(node);
        currentScene.getSchemaEdges().removeIf(e ->
                node.getId().equals(e.getFromNodeId()) || node.getId().equals(e.getToNodeId()));
        changed();
    }

    /** Удаление НЕСКОЛЬКИХ узлов ОДНИМ действием отмены — многовыделение на общей
     *  схеме (см. {@link #moveSchemaNodes} — тот же мотив: по одному через {@link
     *  #deleteSchemaNode} дал бы отдельную запись истории на каждый узел). */
    public void deleteSchemaNodes(java.util.Collection<SchemaNode> nodesToDelete) {
        if (currentScene == null || nodesToDelete.isEmpty()) {
            return;
        }
        pushUndo(UiText.get("stageActions", "node.deleteMany"));
        Set<String> ids = new java.util.HashSet<>();
        for (SchemaNode n : nodesToDelete) {
            ids.add(n.getId());
        }
        currentScene.getSchemaNodes().removeIf(n -> ids.contains(n.getId()));
        currentScene.getSchemaEdges().removeIf(e ->
                ids.contains(e.getFromNodeId()) || ids.contains(e.getToNodeId()));
        changed();
    }

    /** Вставка КОПИЙ узлов схемы (Ctrl+V после Ctrl+C по многовыделению на общей
     *  схеме, см. {@code SchemaCanvasPanel}) — ОДНИМ действием отмены (тот же мотив,
     *  что у {@link #moveSchemaNodes}/{@link #deleteSchemaNodes}).
     *
     *  <p>Каждому вставленному узлу и КАЖДОМУ его гнезду (CardPort во всех
     *  {@code cards} и в {@code powerConnectors}) выдаётся свежий id — иначе
     *  коммутация через гнёзда и подсчёт занятых линий (портовый id — ключ
     *  сравнения) путали бы копию с оригиналом (та же причина, что у
     *  {@link #duplicateCardWithFreshIds}). Вся остальная комплектация
     *  (имя/тип карты, тип разъёма, направление, count, phaseCount, breakerAmps,
     *  autoTracked) переносится как есть — глубокая копия через {@link SchemaNode#copy()}.
     *
     *  <p>{@code controllerInstanceRefId} сбрасывается: это уникальный якорь
     *  автозаполнения (см. {@link SchemaNode}), двух узлов с одним якорем быть не
     *  должно. {@code screenRefId} сохраняется — вставленная копия узла-экрана
     *  остаётся привязанной к тому же реальному экрану (авто-гнёзда такого узла
     *  ресинкаются по экрану, дубль безвреден).
     *
     *  <p>Связи копируются ТОЛЬКО между узлами внутри самого набора (оба конца
     *  скопированы); {@code fromNodeId}/{@code toNodeId} и {@code fromPortId}/
     *  {@code toPortId} ремапятся на новые id. Привязка конца связи к кабинету-
     *  «гнезду» ({@code from/toCabinetInstanceId}) сохраняется только у концов,
     *  оставшихся узлами-экранами.
     *
     *  @return вставленные узлы (для выделения на холсте) */
    public List<SchemaNode> pasteSchemaNodes(SchemaMode mode, List<SchemaNode> nodeCopies,
                                              List<SchemaEdge> edgeCopies,
                                              double offsetX, double offsetY) {
        if (currentScene == null || nodeCopies == null || nodeCopies.isEmpty()) {
            return List.of();
        }
        pushUndo(UiText.get("stageActions", "node.paste"));
        // Вставка — всегда в ОТКРЫТЫЙ лист (2026-09-30): копии из буфера несут sheetId
        // листа-источника, Ctrl+C на одном листе и Ctrl+V на другом переносит узлы сюда.
        String targetSheetId = targetSchemaSheetId(mode);
        Map<String, String> nodeIdMap = new HashMap<>();
        Map<String, String> portIdMap = new HashMap<>();
        Map<String, Boolean> pastedNodeIsScreen = new HashMap<>();
        List<SchemaNode> inserted = new ArrayList<>();
        for (SchemaNode src : nodeCopies) {
            SchemaNode n = src.copy();
            String newId = java.util.UUID.randomUUID().toString();
            nodeIdMap.put(src.getId(), newId);
            n.setId(newId);
            n.setMode(mode);
            n.setSheetId(targetSheetId);
            n.setControllerInstanceRefId(null);
            n.setX(n.getX() + offsetX);
            n.setY(n.getY() + offsetY);
            for (SchemaCard c : n.getCards()) {
                c.setId(java.util.UUID.randomUUID().toString());
                for (CardPort p : c.getPorts()) {
                    String np = java.util.UUID.randomUUID().toString();
                    portIdMap.put(p.getId(), np);
                    p.setId(np);
                }
            }
            for (CardPort p : n.getPowerConnectors()) {
                String np = java.util.UUID.randomUUID().toString();
                portIdMap.put(p.getId(), np);
                p.setId(np);
            }
            // Раскладка гнёзд (docs/schema-ports-rework/PLAN.md, задача T1.2) хранит
            // ссылку на портовый id внутри самого узла (см. PortPlacement.portId) —
            // без ремапа копия унаследовала бы записи, указывающие на СТАРЫЕ (уже не
            // существующие в этом узле) id гнёзд, и раскладка вставленной копии тихо
            // потерялась бы. portIdMap на этот момент уже содержит все гнёзда ЭТОГО
            // узла (обе карты и разъёмы питания скопированы циклами выше).
            for (PortPlacement pp : n.getPortPlacements()) {
                String mapped = portIdMap.get(pp.getPortId());
                if (mapped != null) {
                    pp.setPortId(mapped);
                }
            }
            pastedNodeIsScreen.put(newId, n.getScreenRefId() != null);
            currentScene.getSchemaNodes().add(n);
            inserted.add(n);
        }
        if (edgeCopies != null) {
            for (SchemaEdge src : edgeCopies) {
                String from = nodeIdMap.get(src.getFromNodeId());
                String to = nodeIdMap.get(src.getToNodeId());
                if (from == null || to == null) {
                    continue; // связь наружу выделения — не переносим
                }
                SchemaEdge e = src.copy();
                e.setId(java.util.UUID.randomUUID().toString());
                e.setMode(mode);
                e.setSheetId(targetSheetId);
                e.setFromNodeId(from);
                e.setToNodeId(to);
                e.setFromPortId(src.getFromPortId() != null ? portIdMap.get(src.getFromPortId()) : null);
                e.setToPortId(src.getToPortId() != null ? portIdMap.get(src.getToPortId()) : null);
                if (!Boolean.TRUE.equals(pastedNodeIsScreen.get(from))) {
                    e.setFromCabinetInstanceId(null);
                }
                if (!Boolean.TRUE.equals(pastedNodeIsScreen.get(to))) {
                    e.setToCabinetInstanceId(null);
                }
                currentScene.getSchemaEdges().add(e);
            }
        }
        changed();
        return inserted;
    }

    /**
     * Добавляет связь между узлами. Между одной и той же парой узлов может быть
     * несколько связей разного типа/цвета (например, отдельно силовая линия и
     * отдельно резервная) — они не дедуплицируются, каждый клик «Соединение»
     * создаёт новую связь; на холсте параллельные связи разносятся визуально.
     */
    public SchemaEdge addSchemaEdge(SchemaMode mode, String fromNodeId, String toNodeId, String label) {
        return addSchemaEdge(mode, fromNodeId, null, toNodeId, null, label);
    }

    /** То же самое, но привязано к конкретным гнёздам (CardPort) на каждом узле —
     *  используется, когда включена настройка «коммутация через гнёзда разъёмов»:
     *  тогда связь на схеме показывает, какой именно разъём с каким соединён,
     *  а не просто «узел с узлом». fromPortId/toPortId — null для обычного соединения. */
    public SchemaEdge addSchemaEdge(SchemaMode mode, String fromNodeId, String fromPortId,
                                     String toNodeId, String toPortId, String label) {
        return addSchemaEdge(mode, fromNodeId, fromPortId, null, toNodeId, toPortId, null, label);
    }

    /** То же самое, но привязано к конкретным кабинетам-«гнёздам» на миниатюре
     *  расключения узла-экрана (см. {@link #chainEndpointSocketCabinetIds}) —
     *  fromCabinetInstanceId/toCabinetInstanceId null, если этот конец связи не
     *  привязан к кабинету (обычный узел/разъём, как в 5-аргументной версии). */
    public SchemaEdge addSchemaEdge(SchemaMode mode, String fromNodeId, String fromPortId, String fromCabinetInstanceId,
                                     String toNodeId, String toPortId, String toCabinetInstanceId, String label) {
        return addSchemaEdge(mode, fromNodeId, fromPortId, fromCabinetInstanceId,
                toNodeId, toPortId, toCabinetInstanceId, label, null);
    }

    /** Как выше, но с явным начальным {@link EdgeRouteMode} — используется ТОЛЬКО при
     *  создании связи через клик по гнёздам в редакторе схемы (docs/schema-ports-rework/
     *  PLAN.md, задача T4.4/§2.6: "новые связи — авто под 90° (настраивается)"),
     *  {@code initialRouteMode = settings.newEdgeRouteMode}. Установка режима — то же
     *  мутирование СВЕЖЕГО объекта {@code edge} до возврата, что и у {@code
     *  fromPortId}/{@code toPortId} выше: отдельного {@link #pushUndo} не требует,
     *  попадает в ТУ ЖЕ запись отмены, что и создание связи (одно действие — одно
     *  Ctrl+Z). {@code null} — как раньше, режим не задаётся явно (связь резолвится
     *  как {@link EdgeRouteMode#STRAIGHT} через {@link SchemaEdge#effectiveRouteMode()},
     *  ровно текущее поведение прочих вызывающих кодов, которые про AUTO ничего не
     *  знают — тестов, автозаполнения и т.п.). */
    public SchemaEdge addSchemaEdge(SchemaMode mode, String fromNodeId, String fromPortId, String fromCabinetInstanceId,
                                     String toNodeId, String toPortId, String toCabinetInstanceId, String label,
                                     EdgeRouteMode initialRouteMode) {
        if (currentScene == null) {
            throw new IllegalStateException(UiText.get("stageActions", "scene.required"));
        }
        if (fromNodeId.equals(toNodeId)) {
            throw new IllegalArgumentException(modelMessage("connection.self"));
        }
        for (SchemaNode node : currentScene.getSchemaNodes()) {
            boolean from = fromNodeId.equals(node.getId());
            if (!from && !toNodeId.equals(node.getId())) continue;
            if (node.getNote() != null)
                throw new IllegalArgumentException(UiText.get("diagramNotes","connection.invalid"));
            // Pictograms accept node-level cables without becoming equipment.
            if (node.getPictogram() != null && (node.getMode() != mode || (from
                    ? fromPortId != null || fromCabinetInstanceId != null
                    : toPortId != null || toCabinetInstanceId != null)))
                throw new IllegalArgumentException(UiText.get("diagramPictograms","connection.invalid"));
        }
        pushUndo(UiText.get("stageActions", "edge.add"));
        SchemaEdge edge = new SchemaEdge(mode, fromNodeId, toNodeId, label);
        // Лист связи — лист её узла-источника (связь всегда внутри одного листа), а не
        // «текущий» напрямую: автозаполнение проводит связи в ПЕРВОМ листе, даже когда
        // открыт другой (D2). Узел не найден — текущий лист, как для узлов.
        SchemaNode fromNode = null;
        for (SchemaNode n : currentScene.getSchemaNodes()) {
            if (n.getId().equals(fromNodeId)) {
                fromNode = n;
                break;
            }
        }
        String fromSheetId = fromNode != null ? sheetIdOf(currentScene, fromNode) : null;
        edge.setSheetId(fromSheetId != null ? fromSheetId : targetSchemaSheetId(mode));
        edge.setFromPortId(fromPortId);
        edge.setToPortId(toPortId);
        edge.setFromCabinetInstanceId(fromCabinetInstanceId);
        edge.setToCabinetInstanceId(toCabinetInstanceId);
        if (initialRouteMode != null) {
            edge.setRouteMode(initialRouteMode);
        }
        currentScene.getSchemaEdges().add(edge);
        changed();
        return edge;
    }

    public void updateSchemaEdgeLabel(SchemaEdge edge, String label) {
        pushUndo(UiText.get("stageActions", "edge.label"));
        edge.setLabel(label);
        edge.setWireCount(null);
        edge.setWireType(null);
        edge.setLengthM(null);
        if (label != null && !label.isBlank()) {
            dropBusMergeAtEdgeEnds(edge);
        }
        changed();
    }

    /** Подпись у отдельной линии выключает шину этой группы (запрос пользователя 2026-10-01:
     *  «появление подписи линии выключает подпись шины») — вызывается из правки ПОДПИСИ ОДНОЙ
     *  связи; общая подпись шины ({@link #updateSchemaEdgesWireShared}) сюда не попадает.
     *  Не пишет отдельной записи отмены: вызывается внутри уже начатой правки подписи. */
    private void dropBusMergeAtEdgeEnds(SchemaEdge edge) {
        if (currentScene == null) {
            return;
        }
        for (SchemaNode n : currentScene.getSchemaNodes()) {
            if (n.getMergedBusPortIds().isEmpty()) {
                continue;
            }
            if (n.getId().equals(edge.getFromNodeId())) {
                n.getMergedBusPortIds().remove(edge.getFromPortId());
            }
            if (n.getId().equals(edge.getToNodeId())) {
                n.getMergedBusPortIds().remove(edge.getToPortId());
            }
        }
    }

    /** «Объединить в шину» / «Разделить шину» для гнезда {@code portId} узла {@code node}
     *  (запрос пользователя 2026-10-01): по умолчанию шина выключена, подписи отдельных
     *  линий видны; объединение включает шину (общий ствол, подпись шины), подписи линий при
     *  этом НЕ стираются, а только не показываются. Одна запись отмены. */
    public void setSchemaBusMerged(SchemaNode node, String portId, boolean merged) {
        if (node == null || portId == null || node.isBusMerged(portId) == merged) {
            return;
        }
        pushUndo(merged ? UiText.get("stageActions", "bus.merge") : UiText.get("stageActions", "bus.split"));
        if (merged) {
            node.getMergedBusPortIds().add(portId);
        } else {
            node.getMergedBusPortIds().remove(portId);
        }
        changed();
    }

    /** Смещение подписи шины гнезда {@code portId} (перетаскивание чипа мышью) — как
     *  {@link #setSchemaEdgeLabelOffset} для линии. Нулевое смещение удаляет запись. */
    public void setSchemaBusLabelOffset(SchemaNode node, String portId, double dx, double dy) {
        if (node == null || portId == null) {
            return;
        }
        pushUndo(UiText.get("stageActions", "bus.moveLabel"));
        if (dx == 0 && dy == 0) {
            node.getBusLabelOffsets().remove(portId);
        } else {
            node.getBusLabelOffsets().put(portId, new double[]{dx, dy});
        }
        schemaAppearanceChanged();
    }

    /** Структурированная подпись связи «N×тип» (+ метраж для питания) — коммутация,
     *  которую обозначает стрелка. Такие связи учитываются в спецификации на «Выводе». */
    public void updateSchemaEdgeWire(SchemaEdge edge, int count, String wireType, Double lengthM) {
        if (count <= 0) {
            throw new IllegalArgumentException(modelMessage("connection.lineCount"));
        }
        if (wireType == null || wireType.isBlank()) {
            throw new IllegalArgumentException(modelMessage("connection.lineType"));
        }
        pushUndo(UiText.get("stageActions", "edge.wire"));
        edge.setWireCount(count);
        edge.setWireType(wireType.trim());
        edge.setLengthM(lengthM != null && lengthM > 0 ? lengthM : null);
        edge.setLabel(edge.displayLabel());
        dropBusMergeAtEdgeEnds(edge);
        changed();
    }

    /** Общая подпись НЕСКОЛЬКИХ связей одного пучка сразу (см. {@code
     *  com.vjstb.ledscheme.service.schemalayout.EdgeBundles}, запрос пользователя
     *  2026-09-30: "шину" можно подписать один раз, если все её кабели одинаковые) —
     *  один и тот же тип/метраж пишется В КАЖДУЮ связь пучка, одна запись отмены на
     *  весь пучок. Число линий каждой отдельной связи ({@code wireCount}) НЕ
     *  перезаписывается, если уже задано (то, что показывает "N×Тип" на стволе
     *  пучка, — это СУММА count всех связей, а не отдельное вводимое поле: явный
     *  ввод общего числа пользователем рисковал бы разойтись с реальным числом
     *  связей пучка и испортить расчёт нагрузки/спецификацию кабелей, см. решение
     *  с пользователем) — только выставляется в 1, если у связи ещё не задано
     *  (первая подпись пучка целиком с нуля). */
    public void updateSchemaEdgesWireShared(Collection<SchemaEdge> bundleEdges, String wireType, Double lengthM) {
        if (bundleEdges.isEmpty()) {
            return;
        }
        if (wireType == null || wireType.isBlank()) {
            throw new IllegalArgumentException(modelMessage("connection.lineType"));
        }
        pushUndo(UiText.get("stageActions", "bus.label"));
        for (SchemaEdge edge : bundleEdges) {
            int count = edge.getWireCount() != null && edge.getWireCount() > 0 ? edge.getWireCount() : 1;
            edge.setWireCount(count);
            edge.setWireType(wireType.trim());
            edge.setLengthM(lengthM != null && lengthM > 0 ? lengthM : null);
            edge.setLabel(edge.displayLabel());
        }
        changed();
    }

    /** «Очистить подпись» для ВСЕХ связей пучка сразу — симметрично {@link
     *  #updateSchemaEdgeLabel} для одной связи, одна запись отмены на весь пучок. */
    public void clearSchemaEdgesWireShared(Collection<SchemaEdge> bundleEdges) {
        if (bundleEdges.isEmpty()) {
            return;
        }
        pushUndo(UiText.get("stageActions", "bus.clearLabel"));
        for (SchemaEdge edge : bundleEdges) {
            edge.setLabel(null);
            edge.setWireCount(null);
            edge.setWireType(null);
            edge.setLengthM(null);
        }
        changed();
    }

    /** Размер шрифта чипа подписи ВСЕХ связей пучка сразу — симметрично {@link
     *  #setSchemaNodesFontSize} для узлов, одна запись отмены на весь пучок (запрос
     *  пользователя 2026-09-30: "для плашки шины недоступно изменение высоты
     *  шрифта"). {@code null} возвращает чип к стандартному размеру. */
    public void setSchemaEdgesFontSize(Collection<SchemaEdge> bundleEdges, Integer fontSize) {
        if (bundleEdges.isEmpty()) {
            return;
        }
        pushUndo(UiText.get("stageActions", "bus.font"));
        for (SchemaEdge edge : bundleEdges) {
            edge.setFontSize(fontSize);
        }
        schemaAppearanceChanged();
    }

    /** Точки излома маршрута связи (см. {@link com.vjstb.ledscheme.model.EdgeWaypoint}) —
     *  пустой список сбрасывает её к прямой линии узел-узел (см. пункт «Выпрямить»
     *  в контекстном меню связи схемы). */
    public void setSchemaEdgeWaypoints(SchemaEdge edge, List<com.vjstb.ledscheme.model.EdgeWaypoint> waypoints) {
        pushUndo(UiText.get("stageActions", "edge.editRoute"));
        edge.setWaypoints(waypoints);
        schemaAppearanceChanged();
    }

    /** Итоговые маршруты НЕСКОЛЬКИХ связей одним действием отмены — групповой перенос отрезков выделенных линий
     *  (To-Do v3.0, п. 22). Вызывающий код возвращает связям ИСХОДНЫЕ изломы перед вызовом, чтобы снимок отмены был «до». */
    public void setSchemaEdgesWaypoints(java.util.Map<SchemaEdge, List<com.vjstb.ledscheme.model.EdgeWaypoint>> finals) {
        if (finals.isEmpty()) {
            return;
        }
        pushUndo(UiText.get("stageActions", "edge.editRoutes"));
        finals.forEach(SchemaEdge::setWaypoints);
        schemaAppearanceChanged();
    }

    public void setSchemaEdgeDashed(SchemaEdge edge, boolean dashed) {
        pushUndo(UiText.get("stageActions", "edge.dash"));
        edge.setDashed(dashed);
        schemaAppearanceChanged();
    }

    /** null — сбросить на стандартный цвет режима схемы (см. SchemaCanvasPanel.edgeColor). */
    public void setSchemaEdgeColor(SchemaEdge edge, Integer rgb) {
        setSchemaEdgesColor(List.of(edge), rgb);
    }

    /** Общий цвет многовыделения (2026-11-17): один снимок отмены, одно сохранение и оповещение.
     * null снимает собственный цвет каждой линии и возвращает её цвет кабеля/роли из оформления схемы. */
    public void setSchemaEdgesColor(java.util.Collection<SchemaEdge> edges, Integer rgb) {
        if (currentScene == null || edges == null) return;
        List<SchemaEdge> targets = edges.stream().filter(java.util.Objects::nonNull).distinct()
                .filter(currentScene.getSchemaEdges()::contains)
                .filter(edge -> !java.util.Objects.equals(edge.getColor(), rgb)).toList();
        if (targets.isEmpty()) return;
        pushUndo(targets.size() == 1 ? UiText.get("stageActions", "edge.color") : UiText.get("stageActions", "edge.colors"));
        targets.forEach(edge -> edge.setColor(rgb));
        schemaAppearanceChanged();
    }

    /** null — сбросить на стандартный размер подписи линии (см. SchemaCanvasPanel.EDGE_FONT). */
    public void setSchemaEdgeNote(SchemaEdge edge, String note) {
        if (currentScene == null || !currentScene.getSchemaEdges().contains(edge)) return;
        String value = note == null ? "" : note;
        if (value.equals(edge.getNote())) return;
        pushUndo(UiText.get("diagramNotes", "edge.title"));
        edge.setNote(value);
        schemaAppearanceChanged();
    }

    public SchemaNode addSchemaNote(SchemaMode mode, com.vjstb.ledscheme.model.SchemaNote note,
                                    double x, double y, double width, double height) {
        if (currentScene == null) throw new IllegalStateException(UiText.get("stageActions", "scene.required"));
        validateSchemaNote(note, x, y, width, height);
        pushUndo(UiText.get("diagramNotes", "add"));
        SchemaNode node = new SchemaNode(mode, SchemaNodeType.CUSTOM, UiText.get("diagramNotes", "title"), x, y, null);
        node.setNote(note.copy()); node.setWidth(width); node.setHeight(height);
        node.setSheetId(targetSchemaSheetId(mode));
        currentScene.getSchemaNodes().add(node);
        changed();
        return node;
    }

    public SchemaNode addSchemaPictogram(SchemaMode mode, com.vjstb.ledscheme.model.SchemaPictogram pictogram,
                                         String label, double x, double y, double width, double height) {
        if (currentScene == null) throw new IllegalStateException(UiText.get("stageActions", "scene.required"));
        validatePictogram(pictogram, x, y, width, height);
        pushUndo(UiText.get("diagramPictograms", "add"));
        SchemaNode node = new SchemaNode(mode, SchemaNodeType.CUSTOM, label == null ? "" : label, x, y, null);
        node.setPictogram(pictogram.copy()); node.setWidth(width); node.setHeight(height);
        node.setSheetId(targetSchemaSheetId(mode)); currentScene.getSchemaNodes().add(node); changed(); return node;
    }

    public void updateSchemaPictogram(SchemaNode node, com.vjstb.ledscheme.model.SchemaPictogram pictogram,
                                      String label, double x, double y, double width, double height) {
        if (currentScene == null || !currentScene.getSchemaNodes().contains(node) || node.getPictogram() == null) return;
        validatePictogram(pictogram, x, y, width, height);
        pushUndo(UiText.get("diagramPictograms", "edit"));
        node.setPictogram(pictogram.copy()); node.setLabel(label == null ? "" : label);
        node.setWidth(width); node.setHeight(height);
        if (!node.isPositionLocked()) { node.setX(x); node.setY(y); }
        changed();
    }

    private static void validatePictogram(com.vjstb.ledscheme.model.SchemaPictogram value,
                                           double x, double y, double width, double height) {
        if (value == null || value.iconId == null || !com.vjstb.ledscheme.model.SchemaPictogram.ICONS.contains(value.iconId)
                || !Double.isFinite(x+y+width+height) || width < 32 || height < 32)
            throw new IllegalArgumentException(UiText.get("diagramPictograms", "invalid"));
    }

    public void updateSchemaNote(SchemaNode node, com.vjstb.ledscheme.model.SchemaNote note,
                                 double x, double y, double width, double height) {
        if (currentScene == null || !currentScene.getSchemaNodes().contains(node) || node.getNote() == null) return;
        validateSchemaNote(note, x, y, width, height);
        pushUndo(UiText.get("diagramNotes", "edit"));
        node.setNote(note.copy()); node.setWidth(width); node.setHeight(height);
        if (!node.isPositionLocked()) { node.setX(x); node.setY(y); }
        changed();
    }

    private static void validateSchemaNote(com.vjstb.ledscheme.model.SchemaNote note,
                                            double x, double y, double width, double height) {
        if (note == null || note.text == null || note.fontSize < 6 || note.fontSize > 96
                || !Double.isFinite(x + y + width + height) || width < 40 || height < 30)
            throw new IllegalArgumentException(UiText.get("diagramNotes", "invalid"));
    }

    public void setSchemaEdgeFontSize(SchemaEdge edge, Integer fontSize) {
        pushUndo(UiText.get("stageActions", "edge.font"));
        edge.setFontSize(fontSize);
        schemaAppearanceChanged();
    }

    /** Смещение чипа подписи связи от расчётной точки, экранные пиксели схемы
     *  (Task #3) — задаётся перетаскиванием в SchemaCanvasPanel. */
    public void setSchemaEdgeLabelOffset(SchemaEdge edge, double dx, double dy) {
        pushUndo(UiText.get("stageActions", "edge.moveLabel"));
        edge.setLabelDx(dx);
        edge.setLabelDy(dy);
        schemaAppearanceChanged();
    }

    /** Перетаскивание излома/отрезка {@link EdgeRouteMode#AUTO}-связи (docs/schema-
     *  ports-rework/PLAN.md, задача T4.4/§2.6: "превращается в MANUAL с текущим
     *  маршрутом в качестве изломов, одна запись отмены") — вызывается САМИМ холстом
     *  ({@code SchemaCanvasPanel}) в момент начала перетаскивания (не при наведении:
     *  см. его javadoc {@code materializeAutoRouteIfNeeded}), {@code waypoints} — уже
     *  посчитанные точки текущего авто-маршрута между гнёздами, как обычные изломы. */
    public void convertEdgeToManualWithRoute(SchemaEdge edge, List<com.vjstb.ledscheme.model.EdgeWaypoint> waypoints) {
        pushUndo(UiText.get("stageActions", "edge.manualRoute"));
        edge.setRouteMode(EdgeRouteMode.MANUAL);
        edge.setWaypoints(waypoints);
        changed();
    }

    /** Меню связи «Маршрут ▸ Авто под 90° / Вручную / Прямая» (docs/schema-ports-
     *  rework/PLAN.md, задача T4.4/§2.6). Переключение НА {@link EdgeRouteMode#MANUAL}
     *  не трогает уже сохранённые {@link SchemaEdge#getWaypoints()} — если их нет
     *  (связь только что была AUTO/STRAIGHT), маршрут станет прямой линией до первого
     *  перетаскивания излома, как и раньше у {@link EdgeRouteMode#STRAIGHT}. */
    public void setEdgeRouteMode(SchemaEdge edge, EdgeRouteMode mode) {
        pushUndo(UiText.get("stageActions", "edge.route"));
        edge.setRouteMode(mode);
        changed();
    }

    /** «Перетрассировать выделенные»/«Перетрассировать все» (PLAN.md §2.6) — переводит
     *  связи в {@link EdgeRouteMode#AUTO} и стирает сохранённые изломы (в режиме AUTO
     *  они не используются, см. {@link SchemaEdge#effectiveRouteMode()} — оставлять их
     *  висеть в данных незачем, следующее переключение обратно на {@link
     *  EdgeRouteMode#MANUAL} и так начнёт с чистого места, как у только что созданной
     *  связи). Одна запись отмены на весь набор связей, а не одна на каждую. */
    public void rerouteEdges(Collection<SchemaEdge> edgesToReroute) {
        if (edgesToReroute.isEmpty()) {
            return;
        }
        pushUndo(UiText.get("stageActions", "edge.reroute"));
        for (SchemaEdge edge : edgesToReroute) {
            edge.setRouteMode(EdgeRouteMode.AUTO);
            edge.setWaypoints(List.of());
        }
        changed();
    }

    public void deleteSchemaEdge(SchemaEdge edge) {
        if (currentScene == null) {
            return;
        }
        pushUndo(UiText.get("stageActions", "edge.delete"));
        currentScene.getSchemaEdges().remove(edge);
        changed();
    }

    /** Групповое удаление НЕСКОЛЬКИХ связей ОДНИМ действием отмены (docs/schema-
     *  ports-rework/PLAN.md, задача T4.4 доводка, многовыделение связей — баг-
     *  репорт пользователя 2026-09-18) — тот же приём, что {@link
     *  #deleteSchemaNodes} для узлов: по одной {@link #deleteSchemaEdge} на связь
     *  Ctrl+Z вернул бы только последнюю. */
    public void deleteSchemaEdges(Collection<SchemaEdge> edgesToDelete) {
        if (currentScene == null || edgesToDelete.isEmpty()) {
            return;
        }
        pushUndo(UiText.get("stageActions", "edge.deleteMany"));
        currentScene.getSchemaEdges().removeAll(edgesToDelete);
        changed();
    }

    /** «Очистить схему» — только ТЕКУЩИЙ лист режима (2026-09-30: на сцене может быть
     *  несколько схем, очистка открытой не должна стирать соседние). Сам лист
     *  остаётся, пустым. */
    public void clearSchema(SchemaMode mode) {
        SchemaSheet sheet = currentSchemaSheet(mode);
        if (currentScene == null || sheet == null) {
            return;
        }
        pushUndo(UiText.get("stageActions", "sheet.clear"));
        String sheetId = sheet.getId();
        currentScene.getSchemaNodes().removeIf(n -> n.getMode() == mode && sheetId.equals(n.getSheetId()));
        currentScene.getSchemaEdges().removeIf(e -> e.getMode() == mode && sheetId.equals(e.getSheetId()));
        changed();
    }

    // ---- карты ввода/вывода узла (медиасерверы/видеопроцессоры) ----

    public SchemaCard addCardToNode(SchemaNode node, String name, List<CardPort> ports) {
        pushUndo(UiText.get("stageActions", "node.addCard"));
        SchemaCard card = new SchemaCard(name, ports);
        node.getCards().add(card);
        autoFitNodeToPorts(node);
        changed();
        return card;
    }

    public void removeCardFromNode(SchemaNode node, String cardId) {
        pushUndo(UiText.get("stageActions", "node.removeCard"));
        node.getCards().removeIf(c -> c.getId().equals(cardId));
        changed();
    }

    /** Правит уже существующую карту узла НА МЕСТЕ (сохраняя id карты) — см.
     *  {@link #updateCardOnPreset}. */
    public void updateCardOnNode(SchemaNode node, String cardId, String name, List<CardPort> ports) {
        SchemaCard card = node.getCards().stream().filter(c -> c.getId().equals(cardId)).findFirst().orElse(null);
        if (card == null) {
            throw new IllegalArgumentException(modelMessage("node.cardMissing"));
        }
        pushUndo(UiText.get("stageActions", "node.editCard"));
        card.setName(name);
        card.setPorts(ports);
        autoFitNodeToPorts(node);
        changed();
    }

    // ---- разъёмы питания узла (щиты/дистрибьюторы и т.п., схема ПИТАНИЯ) ----

    public CardPort addPowerConnectorToNode(SchemaNode node, String connectorType, PortDirection direction, int count) {
        return addPowerConnectorToNode(node, connectorType, direction, count, 1, null);
    }

    /** Как выше, но с числом фаз и номиналом автомата (Task #80/#86) заданными сразу —
     *  чтобы оба свойства попали в тот же changed()/автосохранение, что и сам разъём,
     *  а не потерялись бы при мутации уже возвращённого объекта постфактум. */
    public CardPort addPowerConnectorToNode(SchemaNode node, String connectorType, PortDirection direction,
                                             int count, int phaseCount, Double breakerAmps) {
        pushUndo(UiText.get("stageActions", "node.addConnector"));
        CardPort port = new CardPort(connectorType, direction, count);
        port.setPhaseCount(phaseCount);
        port.setBreakerAmps(breakerAmps);
        node.getPowerConnectors().add(port);
        autoFitNodeToPorts(node);
        changed();
        return port;
    }

    public void removePowerConnectorFromNode(SchemaNode node, String portId) {
        pushUndo(UiText.get("stageActions", "node.removeConnector"));
        node.getPowerConnectors().removeIf(p -> p.getId().equals(portId));
        changed();
    }

    /** Правит уже существующий разъём НА МЕСТЕ (сохраняя id), а не удаляет и
     *  добавляет заново — иначе провод схемы, уже подключённый к этому разъёму
     *  (SchemaEdge.fromPortId/toPortId ссылается на CardPort.id), потерял бы
     *  соединение при простом remove+add под капотом «редактирования». */
    public void updatePowerConnectorOnNode(SchemaNode node, String portId, String connectorType,
                                            PortDirection direction, int count, int phaseCount, Double breakerAmps) {
        CardPort port = node.getPowerConnectors().stream().filter(p -> p.getId().equals(portId))
                .findFirst().orElse(null);
        if (port == null) {
            throw new IllegalArgumentException(modelMessage("node.connectorMissing"));
        }
        pushUndo(UiText.get("stageActions", "node.editConnector"));
        port.setConnectorType(connectorType);
        port.setDirection(direction);
        port.setCount(count);
        port.setPhaseCount(phaseCount);
        port.setBreakerAmps(breakerAmps);
        autoFitNodeToPorts(node);
        changed();
    }

    /** Запас (%) для проверки суммарной нагрузки этого силового узла (Task #86/#87) —
     *  null сбрасывает на значение по умолчанию (см. PowerCalc.defaultDeratingPercentFor). */
    public void setSchemaNodeLoadDeratingPercent(SchemaNode node, Double percent) {
        pushUndo(UiText.get("stageActions", "node.margin"));
        node.setLoadDeratingPercent(percent);
        changed();
    }

    // ---- пресеты оборудования (библиотека, для быстрой вставки узлов схемы) ----

    /** Общая ++ личная — см. getCabinetTypes(). */
    public List<EquipmentPreset> getEquipmentPresets() {
        List<EquipmentPreset> union = new ArrayList<>(workspace.getSharedEquipmentPresets());
        union.addAll(workspace.getEquipmentPresets());
        return union;
    }

    // ---- серии оборудования (запрос 2026-10-02: H-серия Novastar, VFC Disguise D3) ----

    /** Общие серии (с сервера) ++ личные. */
    public List<EquipmentSeries> getEquipmentSeries() {
        List<EquipmentSeries> union = new ArrayList<>(workspace.getSharedEquipmentSeries());
        union.addAll(workspace.getEquipmentSeries());
        return union;
    }

    /** Серия модели ({@link EquipmentPreset#getSeriesId()}) или {@code null}: модель вне серии либо серии
     *  (ещё) нет в локальной библиотеке — тогда модель работает только со своими картами. */
    public EquipmentSeries seriesOf(EquipmentPreset preset) {
        if (preset == null || preset.getSeriesId() == null) {
            return null;
        }
        for (EquipmentSeries s : getEquipmentSeries()) {
            if (s.getId().equals(preset.getSeriesId())) {
                return s;
            }
        }
        return null;
    }

    /** Карты-шаблоны, доступные модели для сборки узла: карты её серии, затем собственные карты модели
     *  (карта с повторяющимся id берётся один раз). Везде, где раньше брали {@code preset.getCards()}
     *  как «библиотеку карт для сборки», нужно это. */
    public List<SchemaCard> cardTemplatesOf(EquipmentPreset preset) {
        List<SchemaCard> result = new ArrayList<>();
        java.util.Set<String> seen = new java.util.HashSet<>();
        EquipmentSeries series = seriesOf(preset);
        if (series != null) {
            for (SchemaCard c : series.getCards()) {
                if (seen.add(c.getId())) {
                    result.add(c);
                }
            }
        }
        for (SchemaCard c : preset.getCards()) {
            if (seen.add(c.getId())) {
                result.add(c);
            }
        }
        return result;
    }

    /** Карта принадлежит серии модели (а не самой модели) — такие карты правятся только в админ-консоли. */
    public boolean isSeriesCard(EquipmentPreset preset, String cardId) {
        EquipmentSeries series = seriesOf(preset);
        return series != null && series.getCards().stream().anyMatch(c -> c.getId().equals(cardId))
                && preset.getCards().stream().noneMatch(c -> c.getId().equals(cardId));
    }

    /** Резолвит id шаблонов (с повторами, в порядке размещения) в карты-шаблоны модели; неизвестные id
     *  пропускаются. */
    private List<SchemaCard> resolveTemplates(EquipmentPreset preset, List<String> templateIds) {
        List<SchemaCard> templates = cardTemplatesOf(preset);
        List<SchemaCard> result = new ArrayList<>();
        for (String id : templateIds) {
            for (SchemaCard t : templates) {
                if (t.getId().equals(id)) {
                    result.add(t);
                    break;
                }
            }
        }
        return result;
    }

    /** Жёсткий лимит модели на число входных/выходных карт: бросает {@link IllegalArgumentException}
     *  с понятным текстом, если набор карт превышает лимиты (диалог сборки не даёт превысить, это
     *  страховка для остальных путей). */
    private void requireWithinCardLimits(EquipmentPreset preset, List<SchemaCard> cards) {
        String problem = CardLoadout.problem(preset, cards);
        if (problem != null) {
            throw new IllegalArgumentException(problem);
        }
    }

    public boolean isSharedEquipmentPreset(String id) {
        return id != null && workspace.getSharedEquipmentPresets().stream().anyMatch(p -> p.getId().equals(id));
    }

    public List<EquipmentPreset> presetsForCategory(SchemaMode mode, SchemaNodeType category) {
        List<EquipmentPreset> result = new ArrayList<>();
        for (EquipmentPreset p : getEquipmentPresets()) {
            if (p.getMode() == mode && p.getCategory() == category) {
                result.add(p);
            }
        }
        return result;
    }

    public EquipmentPreset addEquipmentPreset(SchemaMode mode, SchemaNodeType category, String name,
                                               String description, List<SchemaCard> cards) {
        return addEquipmentPreset(mode, category, name, description, cards, null);
    }

    public EquipmentPreset addEquipmentPreset(SchemaMode mode, SchemaNodeType category, String name,
                                               String description, List<SchemaCard> cards, String customCategoryLabel) {
        return addEquipmentPreset(mode, category, name, description, cards, customCategoryLabel, null);
    }

    /** {@code company} — только для физического оборудования, заводимого через
     *  библиотечные диалоги (см. class-javadoc EquipmentPreset.company); вызов со
     *  схемы (см. SchemaPanel — быстрое "сохранить как пресет") продолжает идти
     *  через более короткую перегрузку выше, company там не задаётся. */
    public EquipmentPreset addEquipmentPreset(SchemaMode mode, SchemaNodeType category, String name,
                                               String description, List<SchemaCard> cards, String customCategoryLabel,
                                               String company) {
        String trimmed = name == null ? "" : name.trim();
        if (trimmed.isEmpty()) {
            throw new IllegalArgumentException(modelMessage("preset.nameRequired"));
        }
        EquipmentPreset preset = new EquipmentPreset(mode, category, trimmed,
                description == null ? "" : description.trim());
        preset.setCustomCategoryLabel(customCategoryLabel);
        preset.setCompany(company);
        if (cards != null) {
            for (SchemaCard c : cards) {
                preset.getCards().add(c.copy());
            }
        }
        workspace.getEquipmentPresets().add(preset);
        libraryChanged();
        return preset;
    }

    /** Независимая личная копия пресета (в т.ч. общего/расшаренного) — карты, разъёмы
     *  питания и комплектация по умолчанию копируются целиком через {@link
     *  EquipmentPreset#copy()}, id и название — новые, чтобы не путать копию с
     *  исходником (правило 4 CLAUDE.md, "Скопировать и править…" в LibrariesStagePanel
     *  для общих элементов библиотеки — chat 2026-09-23). В отличие от {@code
     *  addEquipmentPreset(...)} выше, которая всегда строит пресет с нуля из отдельных
     *  полей и не умеет принять разъёмы питания, здесь нужен ИМЕННО полный дубликат. */
    public EquipmentPreset addEquipmentPresetCopy(EquipmentPreset source, String newName) {
        EquipmentPreset copy = source.copy();
        copy.setId(java.util.UUID.randomUUID().toString());
        copy.setName(newName);
        workspace.getEquipmentPresets().add(copy);
        libraryChanged();
        return copy;
    }

    /** Сохраняет блок общей схемы в ЛИЧНУЮ библиотеку как новый пресет вместе со ВСЕМИ
     *  его картами и разъёмами питания (запрос пользователя 2026-09-30, п. 9). Раньше
     *  кнопка «Сохранить как пресет» в форме «Добавить узел» брала только подпись из
     *  поля ввода и вызывала {@code addEquipmentPreset(..., null)} — в библиотеку
     *  попадали ПУСТЫЕ пресеты, а карты/разъёмы, которые пользователь уже собрал блоку
     *  на схеме, приходилось заводить заново руками в «Библиотеках».
     *  <p>Карты и разъёмы копируются теми же {@code duplicateCardWithFreshIds}/{@code
     *  duplicatePortWithFreshId}, что и в обратном направлении ({@link
     *  #addSchemaNodeFromPreset}): глубокая копия со свежими id (в т.ч. у портов внутри
     *  карт) — правка карт узла ПОСЛЕ сохранения пресет не меняет, а два узла, созданных
     *  из пресета, не делят id гнёзд с исходным. Раскладка гнёзд ({@code PortPlacement}),
     *  размер, ориентация и привязки узла в пресет не переносятся: у {@code
     *  EquipmentPreset} таких полей нет, а {@code ledscheme-model} не менялся.
     *  @throws IllegalArgumentException пустое название либо узел без карт и разъёмов
     *  (пустой пресет сохранять бессмысленно — именно это и было жалобой). */
    public EquipmentPreset saveSchemaNodeAsPreset(SchemaNode node, String name, String description) {
        String trimmed = name == null ? "" : name.trim();
        if (trimmed.isEmpty()) {
            throw new IllegalArgumentException(modelMessage("preset.nameRequired"));
        }
        requireNodeHasContentForPreset(node);
        EquipmentPreset preset = new EquipmentPreset(node.getMode(), node.getType(), trimmed,
                description == null ? "" : description.trim());
        for (SchemaCard c : node.getCards()) {
            preset.getCards().add(duplicateCardWithFreshIds(c));
        }
        for (CardPort p : node.getPowerConnectors()) {
            preset.getPowerConnectors().add(duplicatePortWithFreshId(p));
        }
        workspace.getEquipmentPresets().add(preset);
        libraryChanged();
        return preset;
    }

    /** Личный пресет того же режима и категории, что у узла, с таким же названием
     *  (без учёта регистра и крайних пробелов), или {@code null}. Нужен диалогу
     *  «Сохранить блок в библиотеку…», чтобы предложить «Заменить» вместо создания
     *  дубля (запрос 2026-09-30, п. 9). Общие (shared) пресеты НЕ ищутся — их заменять
     *  нельзя, они приходят с сервера и переписались бы при следующей синхронизации. */
    public EquipmentPreset findPersonalPresetForNode(SchemaNode node, String name) {
        String trimmed = name == null ? "" : name.trim();
        for (EquipmentPreset p : workspace.getEquipmentPresets()) {
            if (p.getMode() == node.getMode() && p.getCategory() == node.getType()
                    && p.getName() != null && p.getName().trim().equalsIgnoreCase(trimmed)) {
                return p;
            }
        }
        return null;
    }

    /** Заменяет карты и разъёмы питания ЛИЧНОГО пресета содержимым узла, сохраняя id,
     *  название, описание, компанию и прочие поля пресета (запрос 2026-09-30, п. 9:
     *  повторное «Сохранить блок в библиотеку…» под тем же именем обновляет пресет, а
     *  не плодит копии; id сохраняется, чтобы не терять ссылки на него — например,
     *  типы контроллеров сцен). Копии свежие, как в {@link #saveSchemaNodeAsPreset}.
     *  {@code defaultCardTemplateIds} сбрасывается: он ссылался на id прежних карт,
     *  которых после замены нет.
     *  @throws IllegalArgumentException пустой узел либо пресет общий (shared) —
     *  общие пресеты не заменяются никогда. */
    public void replaceEquipmentPresetContents(EquipmentPreset preset, SchemaNode node) {
        if (isSharedEquipmentPreset(preset.getId())) {
            throw new IllegalArgumentException(modelMessage("preset.sharedReplacement"));
        }
        requireNodeHasContentForPreset(node);
        List<SchemaCard> cards = new ArrayList<>();
        for (SchemaCard c : node.getCards()) {
            cards.add(duplicateCardWithFreshIds(c));
        }
        List<CardPort> connectors = new ArrayList<>();
        for (CardPort p : node.getPowerConnectors()) {
            connectors.add(duplicatePortWithFreshId(p));
        }
        preset.setCards(cards);
        preset.setPowerConnectors(connectors);
        preset.setDefaultCardTemplateIds(new ArrayList<>());
        libraryChanged();
    }

    private static void requireNodeHasContentForPreset(SchemaNode node) {
        if (node.getCards().isEmpty() && node.getPowerConnectors().isEmpty()) {
            throw new IllegalArgumentException(
                    modelMessage("preset.empty"));
        }
    }

    public void updateEquipmentPreset(EquipmentPreset preset, SchemaMode mode, SchemaNodeType category, String name,
                                       String description) {
        updateEquipmentPreset(preset, mode, category, name, description, preset.getCustomCategoryLabel());
    }

    public void updateEquipmentPreset(EquipmentPreset preset, SchemaMode mode, SchemaNodeType category, String name,
                                       String description, String customCategoryLabel) {
        updateEquipmentPreset(preset, mode, category, name, description, customCategoryLabel, preset.getCompany());
    }

    public void updateEquipmentPreset(EquipmentPreset preset, SchemaMode mode, SchemaNodeType category, String name,
                                       String description, String customCategoryLabel, String company) {
        String trimmed = name == null ? "" : name.trim();
        if (trimmed.isEmpty()) {
            throw new IllegalArgumentException(modelMessage("preset.nameRequired"));
        }
        preset.setMode(mode);
        preset.setCategory(category);
        preset.setName(trimmed);
        preset.setCompany(company);
        preset.setDescription(description == null ? "" : description.trim());
        preset.setCustomCategoryLabel(customCategoryLabel);
        libraryChanged();
    }

    /** Complete personal preset edit prepared and validated before this single notification.
     * Existing nodes/controllers are assembled copies and intentionally are not rebuilt. */
    public EquipmentPreset savePersonalEquipmentPreset(EquipmentPreset edited, boolean create) {
        if (isSharedEquipmentPreset(edited.getId())) throw new IllegalArgumentException(modelMessage("preset.sharedReadOnly"));
        EquipmentPreset target = create ? edited : workspace.getEquipmentPresets().stream()
                .filter(p -> p.getId().equals(edited.getId())).findFirst()
                .orElseThrow(() -> new IllegalArgumentException(modelMessage("preset.missingPersonal")));
        if (create) workspace.getEquipmentPresets().add(edited);
        else {
            target.setName(edited.getName()); target.setMode(edited.getMode()); target.setCategory(edited.getCategory());
            target.setCompany(edited.getCompany()); target.setDescription(edited.getDescription());
            target.setCustomCategoryLabel(edited.getCustomCategoryLabel()); target.setVendor(edited.getVendor());
            target.setPortCount(edited.getPortCount()); target.setPortBandwidthMbps(edited.getPortBandwidthMbps());
            target.setInputPortCount(edited.getInputPortCount()); target.setLoopPort(edited.isLoopPort());
            target.setSeriesId(edited.getSeriesId()); target.setMaxInputCards(edited.getMaxInputCards()); target.setMaxOutputCards(edited.getMaxOutputCards());
            target.setCards(edited.getCards()); target.setPowerConnectors(edited.getPowerConnectors());
            target.setDefaultCardTemplateIds(edited.getDefaultCardTemplateIds()); target.setPhysical(edited.getPhysical());
        }
        libraryChanged(); return target;
    }

    /** Interface names/versions belong to the admin catalog; engineers can edit the default role. */
    public void updateInterfaceTypeDefaultRole(InterfaceType type, InterfaceRole role) {
        if (!getInterfaceTypes().contains(type)) throw new IllegalArgumentException(modelMessage("interface.missing"));
        type.setDefaultRole(role); libraryChanged();
    }

    public void deleteEquipmentPreset(EquipmentPreset preset) {
        workspace.getEquipmentPresets().remove(preset);
        libraryChanged();
    }

    /** Серия оборудования модели и лимиты её карт (запрос 2026-10-02): {@code seriesId == null} — вне
     *  серии (лимиты тогда сбрасываются), {@code null}-лимит — без ограничения. */
    public void setEquipmentPresetSeries(EquipmentPreset preset, String seriesId, Integer maxInputCards,
                                          Integer maxOutputCards) {
        preset.setSeriesId(seriesId);
        preset.setMaxInputCards(seriesId == null ? null : maxInputCards);
        preset.setMaxOutputCards(seriesId == null ? null : maxOutputCards);
        libraryChanged();
    }

    /** Поля, значимые только для {@code category == CONTROLLER} (перенесены из
     *  бывшего {@code ControllerType} при слиянии библиотеки контроллеров в
     *  пресеты, 2026-09-23) — отдельный метод, а не часть {@link #updateEquipmentPreset},
     *  чтобы редактирование ЛЮБОЙ другой категории пресета не трогало эти поля
     *  вовсе (см. {@code ui.EquipmentPresetDialog}, вызывающий этот метод ТОЛЬКО
     *  когда выбранная категория — CONTROLLER). */
    public void setControllerPresetFields(EquipmentPreset preset, String vendor, int portCount,
                                           double portBandwidthMbps, int inputPortCount, boolean loopPort) {
        preset.setVendor(vendor);
        preset.setPortCount(portCount);
        preset.setPortBandwidthMbps(portBandwidthMbps);
        preset.setInputPortCount(inputPortCount);
        preset.setLoopPort(loopPort);
        libraryChanged();
    }

    /** Строит и добавляет в личную библиотеку {@link EquipmentPreset} (category ==
     *  CONTROLLER) со всеми полями сразу одним вызовом — короткий путь для кода,
     *  которому не нужен UI-диалог (тесты, скрипты), аналог {@link
     *  #addEquipmentPreset} для остальных видов, но сразу с контроллерными
     *  полями/картами. */
    public EquipmentPreset addControllerPreset(String name, String vendor, int portCount, double portBandwidthMbps,
                                                int inputPortCount, boolean loopPort, List<SchemaCard> cards) {
        EquipmentPreset preset = new EquipmentPreset(SchemaMode.SIGNAL, SchemaNodeType.CONTROLLER, name, "");
        preset.setVendor(vendor);
        preset.setPortCount(portCount);
        preset.setPortBandwidthMbps(portBandwidthMbps);
        preset.setInputPortCount(inputPortCount);
        preset.setLoopPort(loopPort);
        List<SchemaCard> copiedCards = new ArrayList<>();
        for (SchemaCard c : cards) {
            copiedCards.add(c.copy());
        }
        preset.setCards(copiedCards);
        workspace.getEquipmentPresets().add(preset);
        libraryChanged();
        return preset;
    }

    // ---- библиотека кабелей/переходников (WireLabelDialog/PowerConnectorsConfigDialog) ----

    /** Общая ++ личная — см. getCabinetTypes(). */
    public List<CableType> getCableTypes() {
        List<CableType> union = new ArrayList<>(workspace.getSharedCableTypes());
        union.addAll(workspace.getCableTypes());
        return union;
    }

    public boolean isSharedCableType(String id) {
        return id != null && workspace.getSharedCableTypes().stream().anyMatch(c -> c.getId().equals(id));
    }

    public List<CableType> cableTypesForMode(SchemaMode mode) {
        List<CableType> result = new ArrayList<>();
        for (CableType c : getCableTypes()) {
            if (c.getMode() == mode) {
                result.add(c);
            }
        }
        return result;
    }

    /** Переходник (см. class-javadoc CableType) по подписи, без учёта регистра —
     *  тот же ключ совпадения, что и у {@link #cableLengthProfileByName}, для
     *  вывода его фиксированной длины в спецификацию коммутации (см.
     *  ui.stage.OutputStagePanel), когда подпись линии не совпала ни с одним
     *  каталогом длин (значит это, скорее всего, переходник, а не однородный кабель). */
    public CableType cableTypeByLabel(String label) {
        if (label == null) {
            return null;
        }
        for (CableType c : getCableTypes()) {
            if (c.getLabel().equalsIgnoreCase(label)) {
                return c;
            }
        }
        return null;
    }

    public CableType addCableType(SchemaMode mode, String label) {
        return addCableType(mode, label, null);
    }

    /** Добавляет кабель в библиотеку, если такой подписи для этого режима ещё нет
     *  (без исключения — просто ничего не делает повторно, вызывается и из "Сохранить
     *  как кабель" в диалогах, где случайное повторное сохранение не должно мешать). */
    public CableType addCableType(SchemaMode mode, String label, Double fixedLengthM) {
        String trimmed = label == null ? "" : label.trim();
        if (trimmed.isEmpty()) {
            throw new IllegalArgumentException(modelMessage("cable.labelRequired"));
        }
        for (CableType c : getCableTypes()) {
            if (c.getMode() == mode && c.getLabel().equalsIgnoreCase(trimmed)) {
                return c;
            }
        }
        CableType cable = new CableType(mode, trimmed);
        cable.setFixedLengthM(fixedLengthM);
        workspace.getCableTypes().add(cable);
        libraryChanged();
        return cable;
    }

    public void updateCableType(CableType cable, SchemaMode mode, String label, Double fixedLengthM) {
        String trimmed = label == null ? "" : label.trim();
        if (trimmed.isEmpty()) {
            throw new IllegalArgumentException(modelMessage("cable.labelRequired"));
        }
        cable.setMode(mode);
        cable.setLabel(trimmed);
        cable.setFixedLengthM(fixedLengthM);
        libraryChanged();
    }

    public void deleteCableType(CableType cable) {
        workspace.getCableTypes().remove(cable);
        libraryChanged();
    }

    // ---- каталог "Тип разъёма" в диалоге разъёмов питания распределения
    //      (PowerConnectorsConfigDialog) — баг-репорт 2026-09-30: раньше жёстко
    //      зашитый список без возможности редактирования. Пока только личный
    //      список, без sharedPowerConnectorPresets-пары/синхронизации с сервером
    //      (см. class-javadoc PowerConnectorPreset) — добавится отдельно позже. ----

    public List<PowerConnectorPreset> getPowerConnectorPresets() {
        return workspace.getPowerConnectorPresets();
    }

    public PowerConnectorPreset addPowerConnectorPreset(String name) {
        String trimmed = name == null ? "" : name.trim();
        if (trimmed.isEmpty()) {
            throw new IllegalArgumentException(modelMessage("connector.nameRequired"));
        }
        for (PowerConnectorPreset p : workspace.getPowerConnectorPresets()) {
            if (p.getName().equalsIgnoreCase(trimmed)) {
                return p;
            }
        }
        PowerConnectorPreset preset = new PowerConnectorPreset(trimmed);
        workspace.getPowerConnectorPresets().add(preset);
        libraryChanged();
        return preset;
    }

    public void renamePowerConnectorPreset(PowerConnectorPreset preset, String name) {
        String trimmed = name == null ? "" : name.trim();
        if (trimmed.isEmpty()) {
            throw new IllegalArgumentException(modelMessage("connector.nameRequired"));
        }
        preset.setName(trimmed);
        libraryChanged();
    }

    public void deletePowerConnectorPreset(PowerConnectorPreset preset) {
        workspace.getPowerConnectorPresets().remove(preset);
        libraryChanged();
    }

    /** Импорт: существующие по (режим, подпись) обновляются, новые добавляются
     *  (тот же ключ совпадения, что и у {@link #addCableType}). */
    public int importCableLibrary(File file) {
        List<CableType> incoming = store.importList(file, CableType.class);
        for (CableType inc : incoming) {
            CableType match = null;
            for (CableType c : workspace.getCableTypes()) {
                if (c.getMode() == inc.getMode() && c.getLabel().equalsIgnoreCase(inc.getLabel())) {
                    match = c;
                    break;
                }
            }
            if (match != null) {
                match.setLabel(inc.getLabel());
            } else {
                workspace.getCableTypes().add(inc);
            }
        }
        libraryChanged();
        return incoming.size();
    }

    public void exportCableLibrary(File file) {
        store.exportList(workspace.getCableTypes(), file, "CABLE");
    }

    /**
     * Значения, которые уже есть в библиотеке, для выпадающих списков шаблона Excel и для разбора таблицы:
     * подписи категорий (с переименованиями сервера), подкатегории «Прочего оборудования», компании и
     * производители (см. {@link LibraryXlsx.Vocabulary}).
     */
    public LibraryXlsx.Vocabulary libraryXlsxVocabulary() {
        Map<String, String> labels = new java.util.LinkedHashMap<>();
        for (SchemaNodeType t : SchemaNodeType.values()) {
            labels.put(t.name(), categoryLabel(t));
        }
        java.util.TreeSet<String> custom = new java.util.TreeSet<>(String.CASE_INSENSITIVE_ORDER);
        for (String c : getCustomEquipmentCategories()) {
            addIfNotBlank(custom, c);
        }
        java.util.TreeSet<String> vendors = new java.util.TreeSet<>(String.CASE_INSENSITIVE_ORDER);
        for (EquipmentPreset p : getEquipmentPresets()) {
            if (p.getCategory() == SchemaNodeType.CUSTOM) {
                addIfNotBlank(custom, p.getCustomCategoryLabel());
            }
            addIfNotBlank(vendors, p.getVendor());
        }
        return new LibraryXlsx.Vocabulary(labels, new ArrayList<>(custom), getKnownCompanies(),
                new ArrayList<>(vendors));
    }

    /** Импорт кабинетов (в т.ч. флага «Приёмная карта отдельно»), оборудования, кабелей, приёмных карт и блоков
     *  питания из Excel-таблицы по шаблону (см. {@link LibraryXlsx}) в ЛИЧНУЮ
     *  библиотеку: записи общей библиотеки не затрагиваются. {@link IllegalArgumentException} с текстом для
     *  пользователя, если файл не читается или это не шаблон. */
    public LibraryXlsx.Report importLibraryXlsx(File file) {
        LibraryXlsx.Parsed parsed = LibraryXlsx.parse(file, libraryXlsxVocabulary());
        LibraryXlsx.Report report = LibraryXlsx.merge(parsed, new LibraryXlsx.Libraries(
                workspace.getSharedCabinetTypes(), workspace.getCabinetTypes(),
                workspace.getSharedEquipmentPresets(), workspace.getEquipmentPresets(),
                workspace.getSharedCableTypes(), workspace.getCableTypes(),
                workspace.getSharedReceiverCardTypes(), workspace.getReceiverCardTypes(),
                workspace.getSharedPowerSupplyTypes(), workspace.getPowerSupplyTypes()));
        if (report.total() > 0) {
            libraryChanged();
        }
        return report;
    }

    /** Импорт: существующие по (режим, категория, имя) обновляются, новые добавляются. */
    public int importEquipmentPresetLibrary(File file) {
        List<EquipmentPreset> incoming = store.importList(file, EquipmentPreset.class);
        for (EquipmentPreset inc : incoming) {
            EquipmentPreset match = null;
            for (EquipmentPreset p : workspace.getEquipmentPresets()) {
                if (p.getMode() == inc.getMode() && p.getCategory() == inc.getCategory()
                        && p.getName().equalsIgnoreCase(inc.getName())) {
                    match = p;
                    break;
                }
            }
            if (match != null) {
                inc.setId(match.getId());
                workspace.getEquipmentPresets().remove(match);
            }
            workspace.getEquipmentPresets().add(inc);
        }
        libraryChanged();
        return incoming.size();
    }

    public void exportEquipmentPresetLibrary(File file) {
        store.exportList(workspace.getEquipmentPresets(), file, "EQUIPMENT");
    }

    // ---- справочник видов интерфейса и их версий (InterfaceType) ----

    /** Общая ++ личная — см. getCabinetTypes(). Дедуплицирует по имени (без учёта
     *  регистра/пробелов по краям) — иначе личный дефолт (см.
     *  {@link #seedDefaultInterfaceTypesIfEmpty}) и одноимённая запись, пришедшая
     *  синком в общую библиотеку, показывались бы в списке ОБА СРАЗУ, если синк
     *  не "продвинул" личную (например, из-за лишнего пробела в имени на
     *  сервере — {@link #applyOne} сверяет имя без учёта регистра, но раньше не
     *  обрезал пробелы). Общая запись побеждает при совпадении имени. */
    public List<InterfaceType> getInterfaceTypes() {
        List<InterfaceType> union = new ArrayList<>(workspace.getSharedInterfaceTypes());
        java.util.Set<String> seenNames = new java.util.HashSet<>();
        for (InterfaceType t : union) {
            seenNames.add(normalizedName(t.getName()));
        }
        for (InterfaceType t : workspace.getInterfaceTypes()) {
            if (seenNames.add(normalizedName(t.getName()))) {
                union.add(t);
            }
        }
        return union;
    }

    private static String normalizedName(String name) {
        return name == null ? "" : name.trim().toLowerCase(java.util.Locale.ROOT);
    }

    public boolean isSharedInterfaceType(String id) {
        return id != null && workspace.getSharedInterfaceTypes().stream().anyMatch(t -> t.getId().equals(id));
    }

    public InterfaceType interfaceTypeByName(String name) {
        if (name == null) {
            return null;
        }
        for (InterfaceType t : getInterfaceTypes()) {
            if (t.getName().equalsIgnoreCase(name)) {
                return t;
            }
        }
        return null;
    }

    /** Удаляет ЛИЧНЫЙ вид интерфейса (общие — только через админ-консоль, см.
     *  ниже); безопасно вызывать с id общей записи — removeIf просто ничего не
     *  найдёт в личном списке, т.к. общие туда не попадают. */
    public void deleteInterfaceType(String id) {
        workspace.getInterfaceTypes().removeIf(t -> t.getId().equals(id));
        libraryChanged();
    }

    // Добавление/изменение вида интерфейса — только через отдельную
    // админ-консоль (ledscheme-admin, Task #135/v2.0), не отсюда: это общая
    // справочная данные (как и остальные библиотеки), обычный клиент может только
    // читать её, удалять свои личные записи и предлагать новый вид (см.
    // ProposeDialog в LibrariesStagePanel).

    // ---- каталоги доступных длин катушек кабеля (CableLengthProfile, для CableSpecCalc) ----

    /** Общая ++ личная — см. getCabinetTypes(). */
    public List<CableLengthProfile> getCableLengthProfiles() {
        List<CableLengthProfile> union = new ArrayList<>(workspace.getSharedCableLengthProfiles());
        union.addAll(workspace.getCableLengthProfiles());
        return union;
    }

    public boolean isSharedCableLengthProfile(String id) {
        return id != null && workspace.getSharedCableLengthProfiles().stream().anyMatch(p -> p.getId().equals(id));
    }

    /** Без учёта регистра — метка типа провода (см. CableLengthProfile.name) сравнивается
     *  так же, как и {@code SchemaEdge.wireType}, который выбирается пользователем
     *  из свободного текста/комбобокса в WireLabelDialog. */
    public CableLengthProfile cableLengthProfileByName(String name) {
        if (name == null) {
            return null;
        }
        for (CableLengthProfile p : getCableLengthProfiles()) {
            if (p.getName().equalsIgnoreCase(name)) {
                return p;
            }
        }
        return null;
    }

    /** Каталоги длин этого режима — включая записи без явного режима (см. javadoc
     *  CableLengthProfile.mode: созданы до появления этого поля, показываются в
     *  обоих режимах до первого явного редактирования). */
    public List<CableLengthProfile> cableLengthProfilesForMode(SchemaMode mode) {
        List<CableLengthProfile> result = new ArrayList<>();
        for (CableLengthProfile p : getCableLengthProfiles()) {
            if (p.getMode() == null || p.getMode() == mode) {
                result.add(p);
            }
        }
        return result;
    }

    private void requireUniqueCableLengthProfileName(String name, String ignoreId) {
        for (CableLengthProfile p : getCableLengthProfiles()) {
            if (p.getName().equalsIgnoreCase(name) && !p.getId().equals(ignoreId)) {
                throw new IllegalStateException(modelMessage("library.lengthsDuplicate", name));
            }
        }
    }

    public CableLengthProfile addCableLengthProfile(CableLengthProfile profile) {
        requireUniqueCableLengthProfileName(profile.getName(), null);
        workspace.getCableLengthProfiles().add(profile);
        libraryChanged();
        return profile;
    }

    public void updateCableLengthProfile(CableLengthProfile edited) {
        requireUniqueCableLengthProfileName(edited.getName(), edited.getId());
        CableLengthProfile existing = getCableLengthProfiles().stream()
                .filter(p -> p.getId().equals(edited.getId())).findFirst()
                .orElseThrow(() -> new IllegalArgumentException(modelMessage("library.lengthsMissing")));
        existing.applyEditedValues(edited);
        libraryChanged();
    }

    public void deleteCableLengthProfile(String id) {
        workspace.getCableLengthProfiles().removeIf(p -> p.getId().equals(id));
        libraryChanged();
    }

    /** Общая библиотека ("GTO") ++ личная — см. javadoc {@link #getCabinetTypes()}
     *  про то же разделение. */
    public List<HoistType> getHoistTypes() {
        List<HoistType> union = new ArrayList<>(workspace.getSharedHoistTypes());
        union.addAll(workspace.getHoistTypes());
        return union;
    }

    public boolean isSharedHoistType(String id) {
        return id != null && workspace.getSharedHoistTypes().stream().anyMatch(h -> h.getId().equals(id));
    }

    private void requireUniqueHoistTypeName(String name, String ignoreId) {
        for (HoistType h : getHoistTypes()) {
            if (h.getName().equalsIgnoreCase(name) && !h.getId().equals(ignoreId)) {
                throw new IllegalStateException(modelMessage("library.hoistDuplicate", name));
            }
        }
    }

    public HoistType addHoistType(HoistType hoist) {
        requireUniqueHoistTypeName(hoist.getName(), null);
        workspace.getHoistTypes().add(hoist);
        libraryChanged();
        return hoist;
    }

    public void updateHoistType(HoistType edited) {
        requireUniqueHoistTypeName(edited.getName(), edited.getId());
        HoistType existing = getHoistTypes().stream()
                .filter(h -> h.getId().equals(edited.getId())).findFirst()
                .orElseThrow(() -> new IllegalArgumentException(modelMessage("library.hoistMissing")));
        existing.applyEditedValues(edited);
        libraryChanged();
    }

    public void deleteHoistType(String id) {
        workspace.getHoistTypes().removeIf(h -> h.getId().equals(id));
        libraryChanged();
    }

    /** Общая библиотека ("GTO") ++ личная — см. javadoc {@link #getCabinetTypes()}
     *  про то же разделение. */
    public List<TrussProfile> getTrussProfiles() {
        List<TrussProfile> union = new ArrayList<>(workspace.getSharedTrussProfiles());
        union.addAll(workspace.getTrussProfiles());
        return union;
    }

    public boolean isSharedTrussProfile(String id) {
        return id != null && workspace.getSharedTrussProfiles().stream().anyMatch(t -> t.getId().equals(id));
    }

    private void requireUniqueTrussProfileName(String name, String ignoreId) {
        for (TrussProfile t : getTrussProfiles()) {
            if (t.getName().equalsIgnoreCase(name) && !t.getId().equals(ignoreId)) {
                throw new IllegalStateException(modelMessage("library.trussDuplicate", name));
            }
        }
    }

    public TrussProfile addTrussProfile(TrussProfile profile) {
        requireUniqueTrussProfileName(profile.getName(), null);
        workspace.getTrussProfiles().add(profile);
        libraryChanged();
        return profile;
    }

    public void updateTrussProfile(TrussProfile edited) {
        requireUniqueTrussProfileName(edited.getName(), edited.getId());
        TrussProfile existing = getTrussProfiles().stream()
                .filter(t -> t.getId().equals(edited.getId())).findFirst()
                .orElseThrow(() -> new IllegalArgumentException(modelMessage("library.trussMissing")));
        existing.applyEditedValues(edited);
        libraryChanged();
    }

    public void deleteTrussProfile(String id) {
        workspace.getTrussProfiles().removeIf(t -> t.getId().equals(id));
        libraryChanged();
    }

    /** Общая библиотека ("GTO") ++ личная — см. javadoc {@link #getCabinetTypes()}
     *  про то же разделение. */
    public List<StructureFrameType> getStructureFrameTypes() {
        List<StructureFrameType> union = new ArrayList<>(workspace.getSharedStructureFrameTypes());
        union.addAll(workspace.getStructureFrameTypes());
        return union;
    }

    public boolean isSharedStructureFrameType(String id) {
        return id != null
                && workspace.getSharedStructureFrameTypes().stream().anyMatch(t -> t.getId().equals(id));
    }

    private void requireUniqueStructureFrameTypeName(String name, String ignoreId) {
        for (StructureFrameType t : getStructureFrameTypes()) {
            if (t.getName().equalsIgnoreCase(name) && !t.getId().equals(ignoreId)) {
                throw new IllegalStateException(modelMessage("library.structureDuplicate", name));
            }
        }
    }

    public StructureFrameType addStructureFrameType(StructureFrameType type) {
        requireUniqueStructureFrameTypeName(type.getName(), null);
        workspace.getStructureFrameTypes().add(type);
        libraryChanged();
        return type;
    }

    public void updateStructureFrameType(StructureFrameType edited) {
        requireUniqueStructureFrameTypeName(edited.getName(), edited.getId());
        StructureFrameType existing = getStructureFrameTypes().stream()
                .filter(t -> t.getId().equals(edited.getId())).findFirst()
                .orElseThrow(() -> new IllegalArgumentException(modelMessage("library.structureMissing")));
        existing.applyEditedValues(edited);
        libraryChanged();
    }

    public void deleteStructureFrameType(String id) {
        workspace.getStructureFrameTypes().removeIf(t -> t.getId().equals(id));
        libraryChanged();
    }

    /** Общая библиотека ("GTO") ++ личная — см. javadoc {@link #getCabinetTypes()}
     *  про то же разделение. */
    public List<CaseType> getCaseTypes() {
        List<CaseType> union = new ArrayList<>(workspace.getSharedCaseTypes());
        union.addAll(workspace.getCaseTypes());
        return union;
    }

    public boolean isSharedCaseType(String id) {
        return id != null && workspace.getSharedCaseTypes().stream().anyMatch(c -> c.getId().equals(id));
    }

    private void requireUniqueCaseTypeName(String name, String ignoreId) {
        for (CaseType c : getCaseTypes()) {
            if (c.getName().equalsIgnoreCase(name) && !c.getId().equals(ignoreId)) {
                throw new IllegalStateException(modelMessage("library.caseDuplicate", name));
            }
        }
    }

    public CaseType addCaseType(CaseType caseType) {
        requireUniqueCaseTypeName(caseType.getName(), null);
        workspace.getCaseTypes().add(caseType);
        libraryChanged();
        return caseType;
    }

    public void updateCaseType(CaseType edited) {
        requireUniqueCaseTypeName(edited.getName(), edited.getId());
        CaseType existing = getCaseTypes().stream()
                .filter(c -> c.getId().equals(edited.getId())).findFirst()
                .orElseThrow(() -> new IllegalArgumentException(modelMessage("library.caseMissing")));
        existing.applyEditedValues(edited);
        libraryChanged();
    }

    public void deleteCaseType(String id) {
        workspace.getCaseTypes().removeIf(c -> c.getId().equals(id));
        libraryChanged();
    }

    // ---- библиотека Планера пультовой: оборудование и мебель/станки/мониторы ----

    /** Сколько раз позиция библиотеки стоит в раскладках пультовой всех проектов и сцен — для предупреждения
     *  перед удалением личной позиции. */
    public int countRoomLayoutReferences(com.vjstb.ledscheme.model.RoomLibRef ref) {
        int n = 0;
        for (Project project : workspace.getProjects()) {
            for (Scene scene : project.getScenes()) {
                for (com.vjstb.ledscheme.model.ControlRoomLayout layout : scene.getControlRoomLayouts()) {
                    n += RoomRefMigration.count(layout, ref.getKind(), ref.getId());
                }
            }
        }
        return n;
    }

    /** Личные габариты позиций библиотеки (ключ — {@code RoomLibRef.key()}), только для чтения. */
    public java.util.Map<String, com.vjstb.ledscheme.model.PhysicalSpec> getPhysicalOverrides() {
        return java.util.Collections.unmodifiableMap(workspace.getPhysicalOverrides());
    }

    /** Запоминает личные габариты позиции библиотеки; {@code null} убирает их. Работает и для общих позиций
     *  (их саму запись менять нельзя), и для личных. */
    public void setPhysicalOverride(com.vjstb.ledscheme.model.RoomLibRef ref,
                                    com.vjstb.ledscheme.model.PhysicalSpec spec) {
        if (ref == null || ref.getId() == null) {
            throw new IllegalArgumentException(modelMessage("library.selectItem"));
        }
        if (spec == null) {
            workspace.getPhysicalOverrides().remove(ref.key());
        } else {
            workspace.getPhysicalOverrides().put(ref.key(), spec.copy());
        }
        libraryChanged();
    }

    /** Общая библиотека ++ личная — см. javadoc {@link #getCabinetTypes()}. */
    public List<RoomEquipmentType> getRoomEquipmentTypes() {
        List<RoomEquipmentType> union = new ArrayList<>(workspace.getSharedRoomEquipmentTypes());
        union.addAll(workspace.getRoomEquipmentTypes());
        return union;
    }

    public boolean isSharedRoomEquipmentType(String id) {
        return id != null && workspace.getSharedRoomEquipmentTypes().stream().anyMatch(t -> t.getId().equals(id));
    }

    private void requireUniqueRoomEquipmentName(String name, String ignoreId) {
        for (RoomEquipmentType t : getRoomEquipmentTypes()) {
            if (t.getName().equalsIgnoreCase(name) && !t.getId().equals(ignoreId)) {
                throw new IllegalStateException(modelMessage("library.roomEquipmentDuplicate", name));
            }
        }
    }

    public RoomEquipmentType addRoomEquipmentType(RoomEquipmentType type) {
        requireUniqueRoomEquipmentName(type.getName(), null);
        workspace.getRoomEquipmentTypes().add(type);
        libraryChanged();
        return type;
    }

    public void updateRoomEquipmentType(RoomEquipmentType edited) {
        requireUniqueRoomEquipmentName(edited.getName(), edited.getId());
        RoomEquipmentType existing = workspace.getRoomEquipmentTypes().stream()
                .filter(t -> t.getId().equals(edited.getId())).findFirst()
                .orElseThrow(() -> new IllegalArgumentException(
                        modelMessage("library.personalEquipmentMissing")));
        existing.applyEditedValues(edited);
        libraryChanged();
    }

    public void deleteRoomEquipmentType(String id) {
        workspace.getRoomEquipmentTypes().removeIf(t -> t.getId().equals(id));
        workspace.getPhysicalOverrides().remove(new com.vjstb.ledscheme.model.RoomLibRef(
                com.vjstb.ledscheme.model.RoomLibRef.Kind.ROOM_EQUIPMENT, id).key());
        libraryChanged();
    }

    /** Общая библиотека ++ личная — см. javadoc {@link #getCabinetTypes()}. */
    public List<RoomFurnitureType> getRoomFurnitureTypes() {
        List<RoomFurnitureType> union = new ArrayList<>(workspace.getSharedRoomFurnitureTypes());
        union.addAll(workspace.getRoomFurnitureTypes());
        return union;
    }

    public boolean isSharedRoomFurnitureType(String id) {
        return id != null && workspace.getSharedRoomFurnitureTypes().stream().anyMatch(t -> t.getId().equals(id));
    }

    private void requireUniqueRoomFurnitureName(String name, String ignoreId) {
        for (RoomFurnitureType t : getRoomFurnitureTypes()) {
            if (t.getName().equalsIgnoreCase(name) && !t.getId().equals(ignoreId)) {
                throw new IllegalStateException(modelMessage("library.furnishingDuplicate", name));
            }
        }
    }

    public RoomFurnitureType addRoomFurnitureType(RoomFurnitureType type) {
        requireUniqueRoomFurnitureName(type.getName(), null);
        workspace.getRoomFurnitureTypes().add(type);
        libraryChanged();
        return type;
    }

    public void updateRoomFurnitureType(RoomFurnitureType edited) {
        requireUniqueRoomFurnitureName(edited.getName(), edited.getId());
        RoomFurnitureType existing = workspace.getRoomFurnitureTypes().stream()
                .filter(t -> t.getId().equals(edited.getId())).findFirst()
                .orElseThrow(() -> new IllegalArgumentException(
                        modelMessage("library.personalItemMissing")));
        existing.applyEditedValues(edited);
        libraryChanged();
    }

    public void deleteRoomFurnitureType(String id) {
        workspace.getRoomFurnitureTypes().removeIf(t -> t.getId().equals(id));
        workspace.getPhysicalOverrides().remove(new com.vjstb.ledscheme.model.RoomLibRef(
                com.vjstb.ledscheme.model.RoomLibRef.Kind.ROOM_FURNITURE, id).key());
        libraryChanged();
    }

    // ---- библиотека модульных экранов: приёмные карты и блоки питания (docs/receiver-cards/PLAN.md) ----
    //      На id этих типов ссылаются экземпляры карт/блоков на экране (трек B плана): удаление типа и
    //      синк-удаление общего типа защищены от ссылок так же, как у CABINET/HOIST (removeSharedIfUnreferenced),
    //      продвижение личного типа в общий переносит ссылки (migrateReceiverCardTypeReferences и т.д.).

    /** Общая библиотека ++ личная — см. javadoc {@link #getCabinetTypes()}. */
    public List<ReceiverCardType> getReceiverCardTypes() {
        List<ReceiverCardType> union = new ArrayList<>(workspace.getSharedReceiverCardTypes());
        union.addAll(workspace.getReceiverCardTypes());
        return union;
    }

    public boolean isSharedReceiverCardType(String id) {
        return id != null && workspace.getSharedReceiverCardTypes().stream().anyMatch(t -> t.getId().equals(id));
    }

    private void requireUniqueReceiverCardName(String name, String ignoreId) {
        for (ReceiverCardType t : getReceiverCardTypes()) {
            if (t.getName().equalsIgnoreCase(name) && !t.getId().equals(ignoreId)) {
                throw new IllegalStateException(modelMessage("library.receiverDuplicate", name));
            }
        }
    }

    public ReceiverCardType addReceiverCardType(ReceiverCardType type) {
        requireUniqueReceiverCardName(type.getName(), null);
        workspace.getReceiverCardTypes().add(type);
        libraryChanged();
        return type;
    }

    public void updateReceiverCardType(ReceiverCardType edited) {
        requireUniqueReceiverCardName(edited.getName(), edited.getId());
        ReceiverCardType existing = workspace.getReceiverCardTypes().stream()
                .filter(t -> t.getId().equals(edited.getId())).findFirst()
                .orElseThrow(() -> new IllegalArgumentException(
                        modelMessage("library.personalReceiverMissing")));
        existing.applyEditedValues(edited);
        libraryChanged();
    }

    /** Тип карты, на который ссылается хоть одна карта хоть одного экрана, удалить нельзя — как у типа кабинета
     *  ({@link #deleteCabinetType}): иначе у карт молча пропали бы лимиты выходов и длина шлейфа. */
    public void deleteReceiverCardType(String id) {
        if (isReceiverCardTypeReferenced(id)) {
            throw new IllegalStateException(modelMessage("library.receiverInUse"));
        }
        workspace.getReceiverCardTypes().removeIf(t -> t.getId().equals(id));
        libraryChanged();
    }

    public boolean isReceiverCardTypeReferenced(String id) {
        if (id == null) {
            return false;
        }
        for (Project project : workspace.getProjects()) {
            for (Scene scene : project.getScenes()) {
                for (Screen screen : scene.getScreens()) {
                    for (com.vjstb.ledscheme.model.ReceiverCardInstance card : screen.getReceiverCards()) {
                        if (id.equals(card.getReceiverCardTypeId())) {
                            return true;
                        }
                    }
                }
            }
        }
        return false;
    }

    private void migrateReceiverCardTypeReferences(String oldId, String newId) {
        for (Project project : workspace.getProjects()) {
            for (Scene scene : project.getScenes()) {
                for (Screen screen : scene.getScreens()) {
                    for (com.vjstb.ledscheme.model.ReceiverCardInstance card : screen.getReceiverCards()) {
                        if (oldId.equals(card.getReceiverCardTypeId())) {
                            card.setReceiverCardTypeId(newId);
                        }
                    }
                }
            }
        }
    }

    /** Общая библиотека ++ личная — см. javadoc {@link #getCabinetTypes()}. */
    public List<PowerSupplyType> getPowerSupplyTypes() {
        List<PowerSupplyType> union = new ArrayList<>(workspace.getSharedPowerSupplyTypes());
        union.addAll(workspace.getPowerSupplyTypes());
        return union;
    }

    public boolean isSharedPowerSupplyType(String id) {
        return id != null && workspace.getSharedPowerSupplyTypes().stream().anyMatch(t -> t.getId().equals(id));
    }

    private void requireUniquePowerSupplyName(String name, String ignoreId) {
        for (PowerSupplyType t : getPowerSupplyTypes()) {
            if (t.getName().equalsIgnoreCase(name) && !t.getId().equals(ignoreId)) {
                throw new IllegalStateException(modelMessage("library.psuDuplicate", name));
            }
        }
    }

    public PowerSupplyType addPowerSupplyType(PowerSupplyType type) {
        requireUniquePowerSupplyName(type.getName(), null);
        workspace.getPowerSupplyTypes().add(type);
        libraryChanged();
        return type;
    }

    public void updatePowerSupplyType(PowerSupplyType edited) {
        requireUniquePowerSupplyName(edited.getName(), edited.getId());
        PowerSupplyType existing = workspace.getPowerSupplyTypes().stream()
                .filter(t -> t.getId().equals(edited.getId())).findFirst()
                .orElseThrow(() -> new IllegalArgumentException(
                        modelMessage("library.personalPsuMissing")));
        boolean cardOutputChanged = existing.isCardOutput() != edited.isCardOutput();
        existing.applyEditedValues(edited);
        if (cardOutputChanged) {
            // D19 плана receiver-cards: «Отдельный выход на карту» меняет, хватает ли блоку шлейфов, —
            // автоматически разбитые области этого типа разбиваются заново сразу (ручные блоки не трогаются);
            // пересозданные блоки теряют фазы (D23). Правка библиотеки не отменяется, как и остальные.
            recalcPowerAutoAreas(edited.getId());
        }
        libraryChanged();
    }

    /** Пересчитывает автоматически разбитые области блоков питания типа {@code typeId} на всех экранах всех
     *  проектов и вычищает из цепочек сцен звенья блоков, которые при этом пересозданы. */
    private void recalcPowerAutoAreas(String typeId) {
        for (Project project : workspace.getProjects()) {
            for (Scene scene : project.getScenes()) {
                for (Screen screen : scene.getScreens()) {
                    if (screen.getPowerAutoAreas().isEmpty()) {
                        continue;
                    }
                    EditReport r = PowerSupplyEditor.onTypeChanged(screen, workspace, typeId);
                    ModuleIntegrity.dropFromChains(scene, r.removedIds());
                }
            }
        }
    }

    /** Как {@link #deleteReceiverCardType}: тип, на который ссылается блок экрана, удалить нельзя. */
    public void deletePowerSupplyType(String id) {
        if (isPowerSupplyTypeReferenced(id)) {
            throw new IllegalStateException(modelMessage("library.psuInUse"));
        }
        workspace.getPowerSupplyTypes().removeIf(t -> t.getId().equals(id));
        libraryChanged();
    }

    public boolean isPowerSupplyTypeReferenced(String id) {
        if (id == null) {
            return false;
        }
        for (Project project : workspace.getProjects()) {
            for (Scene scene : project.getScenes()) {
                for (Screen screen : scene.getScreens()) {
                    for (com.vjstb.ledscheme.model.PowerSupplyInstance s : screen.getPowerSupplies()) {
                        if (id.equals(s.getPowerSupplyTypeId())) {
                            return true;
                        }
                    }
                }
            }
        }
        return false;
    }

    private void migratePowerSupplyTypeReferences(String oldId, String newId) {
        for (Project project : workspace.getProjects()) {
            for (Scene scene : project.getScenes()) {
                for (Screen screen : scene.getScreens()) {
                    for (com.vjstb.ledscheme.model.PowerSupplyInstance s : screen.getPowerSupplies()) {
                        if (oldId.equals(s.getPowerSupplyTypeId())) {
                            s.setPowerSupplyTypeId(newId);
                        }
                    }
                    for (com.vjstb.ledscheme.model.PowerAutoArea a : screen.getPowerAutoAreas()) {
                        if (oldId.equals(a.getPowerSupplyTypeId())) {
                            a.setPowerSupplyTypeId(newId);
                        }
                    }
                }
            }
        }
    }

    /** Общая библиотека ("GTO") ++ личная — см. javadoc {@link #getCabinetTypes()}
     *  про то же разделение. */
    public List<VehicleType> getVehicleTypes() {
        List<VehicleType> union = new ArrayList<>(workspace.getSharedVehicleTypes());
        union.addAll(workspace.getVehicleTypes());
        return union;
    }

    public boolean isSharedVehicleType(String id) {
        return id != null && workspace.getSharedVehicleTypes().stream().anyMatch(v -> v.getId().equals(id));
    }

    private void requireUniqueVehicleTypeName(String name, String ignoreId) {
        for (VehicleType v : getVehicleTypes()) {
            if (v.getName().equalsIgnoreCase(name) && !v.getId().equals(ignoreId)) {
                throw new IllegalStateException(modelMessage("library.vehicleDuplicate", name));
            }
        }
    }

    public VehicleType addVehicleType(VehicleType vehicle) {
        requireUniqueVehicleTypeName(vehicle.getName(), null);
        workspace.getVehicleTypes().add(vehicle);
        libraryChanged();
        return vehicle;
    }

    public void updateVehicleType(VehicleType edited) {
        requireUniqueVehicleTypeName(edited.getName(), edited.getId());
        VehicleType existing = getVehicleTypes().stream()
                .filter(v -> v.getId().equals(edited.getId())).findFirst()
                .orElseThrow(() -> new IllegalArgumentException(modelMessage("library.vehicleMissing")));
        existing.applyEditedValues(edited);
        libraryChanged();
    }

    public void deleteVehicleType(String id) {
        workspace.getVehicleTypes().removeIf(v -> v.getId().equals(id));
        libraryChanged();
    }

    /** Общая библиотека ("GTO") ++ личная — см. javadoc {@link #getCabinetTypes()}
     *  про то же разделение. */
    public List<NetworkDeviceType> getNetworkDeviceTypes() {
        List<NetworkDeviceType> union = new ArrayList<>(workspace.getSharedNetworkDeviceTypes());
        union.addAll(workspace.getNetworkDeviceTypes());
        return union;
    }

    public boolean isSharedNetworkDeviceType(String id) {
        return id != null && workspace.getSharedNetworkDeviceTypes().stream().anyMatch(t -> t.getId().equals(id));
    }

    private void requireUniqueNetworkDeviceTypeName(String name, String ignoreId) {
        for (NetworkDeviceType t : getNetworkDeviceTypes()) {
            if (t.getName().equalsIgnoreCase(name) && !t.getId().equals(ignoreId)) {
                throw new IllegalStateException(modelMessage("library.deviceDuplicate", name));
            }
        }
    }

    public NetworkDeviceType addNetworkDeviceType(NetworkDeviceType deviceType) {
        requireUniqueNetworkDeviceTypeName(deviceType.getName(), null);
        workspace.getNetworkDeviceTypes().add(deviceType);
        libraryChanged();
        return deviceType;
    }

    public void updateNetworkDeviceType(NetworkDeviceType edited) {
        requireUniqueNetworkDeviceTypeName(edited.getName(), edited.getId());
        NetworkDeviceType existing = getNetworkDeviceTypes().stream()
                .filter(t -> t.getId().equals(edited.getId())).findFirst()
                .orElseThrow(() -> new IllegalArgumentException(modelMessage("library.deviceMissing")));
        existing.applyEditedValues(edited);
        libraryChanged();
    }

    public void deleteNetworkDeviceType(String id) {
        workspace.getNetworkDeviceTypes().removeIf(t -> t.getId().equals(id));
        libraryChanged();
    }

    /** Тип библиотеки, которым файл экспорта себя маркирует (Task #5) — null, если
     *  файл в старом формате или маркер не распознан; тогда UI возвращается к
     *  ручному выбору типа в комбобоксе, как раньше. */
    public String detectLibraryKind(File file) {
        return store.detectKind(file);
    }

    // ---- синхронизация библиотеки с сервером (см. sync.LibrarySyncClient) ----

    private static final ObjectMapper SYNC_MAPPER = new ObjectMapper()
            .disable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES);

    public record LibrarySyncSummary(int added, int updated, int deleted, int skippedDeleted) {
    }

    /** Применяет дельту, полученную от {@link LibrarySyncClient#fetchChanges}, к
     *  локальной библиотеке. {@code dto.id()} (id записи на сервере) становится
     *  ЕДИНСТВЕННЫМ id объекта локально — сервер всегда генерирует свой новый id
     *  при создании записи, никак не связанный с id объекта, вложенного в
     *  payloadJson на момент отправки (см. LibraryService.create на сервере),
     *  поэтому перезапись id при получении — то, что делает повторную
     *  синхронизацию ЭТОЙ ЖЕ записи идемпотентной (find-by-id находит её снова
     *  вместо создания дубликата). Удалённые на сервере записи (deleted=true) —
     *  см. {@link #applyDeletion} — удаляются локально из общей библиотеки, КРОМЕ
     *  случая, когда вид ссылается на реальные данные сцены (CABINET/CONTROLLER)
     *  И хотя бы один экран/цепочка сцены на неё ссылается: тогда запись остаётся,
     *  чтобы не обрушить расчёты уже вставленных экранов тихим фоновым шагом
     *  (см. skippedDeleted; баг-репорт: "ROE 7mm new" — тестовая запись, удалённая
     *  на сервере, годами не пропадала из личной копии клиента при повторных
     *  синках, раз ничего не ссылалось — теперь пропадает). */
    public LibrarySyncSummary applyLibrarySyncItems(List<LibrarySyncClient.LibraryItemDto> items) {
        int added = 0;
        int updated = 0;
        int deletedCount = 0;
        int skippedDeleted = 0;
        for (LibrarySyncClient.LibraryItemDto dto : items) {
            if (dto.deleted()) {
                if ("EQUIPMENT_CHECKLIST".equals(dto.kind())) { workspace.getLibrary().setEquipmentChecklistJson(null); deletedCount++; continue; }
                if (applyDeletion(dto)) {
                    deletedCount++;
                } else {
                    skippedDeleted++;
                }
                continue;
            }
            try {
                Boolean wasAdded = switch (dto.kind()) {
                    case "CABINET" -> applyOne(workspace.getSharedCabinetTypes(), workspace.getCabinetTypes(), dto,
                            CabinetType.class, CabinetType::getId, CabinetType::setId, CabinetType::getName,
                            this::migrateCabinetTypeReferences);
                    // "CONTROLLER" больше не отдельный вид — библиотека контроллеров
                    // слита в EQUIPMENT (category == CONTROLLER, 2026-09-23); пока сервер
                    // не обновлён (отдельный заход), такие dto молча пропускаются веткой
                    // default ниже — существующие локальные данные это не затрагивает,
                    // задерживаются только БУДУЩИЕ правки ещё не мигрированных на сервере
                    // общих записей.
                    // referenceMigrator — migrateControllerInstanceReferences, а не
                    // NO_REFERENCE_MIGRATION: EQUIPMENT теперь тоже вид, на id которого
                    // ссылаются (ControllerInstance#getControllerTypeId(), см. её
                    // class-javadoc) — тот же класс бага, что раньше был только у
                    // CABINET/CONTROLLER (см. javadoc applyOne), promotion личного
                    // пресета-контроллера иначе тихо оставил бы контроллеры сцены
                    // указывающими на удалённый id.
                    case "EQUIPMENT" -> applyOne(workspace.getSharedEquipmentPresets(), workspace.getEquipmentPresets(),
                            dto, EquipmentPreset.class, EquipmentPreset::getId, EquipmentPreset::setId, EquipmentPreset::getName,
                            (oldId, newId) -> {
                                migrateControllerInstanceReferences(oldId, newId);
                                migrateRoomReferences(com.vjstb.ledscheme.model.RoomLibRef.Kind.EQUIPMENT, oldId, newId);
                            });
                    case "CABLE" -> applyOne(workspace.getSharedCableTypes(), workspace.getCableTypes(), dto,
                            CableType.class, CableType::getId, CableType::setId, CableType::getLabel,
                            NO_REFERENCE_MIGRATION);
                    case "INTERFACE" -> applyOne(workspace.getSharedInterfaceTypes(), workspace.getInterfaceTypes(),
                            dto, InterfaceType.class, InterfaceType::getId, InterfaceType::setId, InterfaceType::getName,
                            NO_REFERENCE_MIGRATION);
                    case "CABLE_LENGTH_PROFILE" -> applyOne(workspace.getSharedCableLengthProfiles(),
                            workspace.getCableLengthProfiles(), dto, CableLengthProfile.class,
                            CableLengthProfile::getId, CableLengthProfile::setId, CableLengthProfile::getName,
                            NO_REFERENCE_MIGRATION);
                    case "HOIST" -> applyOne(workspace.getSharedHoistTypes(), workspace.getHoistTypes(), dto,
                            HoistType.class, HoistType::getId, HoistType::setId, HoistType::getName,
                            this::migrateHoistTypeReferences);
                    case "TRUSS_PROFILE" -> applyOne(workspace.getSharedTrussProfiles(), workspace.getTrussProfiles(),
                            dto, TrussProfile.class, TrussProfile::getId, TrussProfile::setId, TrussProfile::getName,
                            this::migrateTrussProfileReferences);
                    case "STRUCTURE_FRAME" -> applyOne(workspace.getSharedStructureFrameTypes(),
                            workspace.getStructureFrameTypes(), dto, StructureFrameType.class,
                            StructureFrameType::getId, StructureFrameType::setId, StructureFrameType::getName,
                            this::migrateStructureFrameTypeReferences);
                    case "CASE" -> applyOne(workspace.getSharedCaseTypes(), workspace.getCaseTypes(), dto,
                            CaseType.class, CaseType::getId, CaseType::setId, CaseType::getName,
                            (oldId, newId) -> migrateRoomReferences(
                                    com.vjstb.ledscheme.model.RoomLibRef.Kind.CASE, oldId, newId));
                    case "ROOM_EQUIPMENT" -> applyOne(workspace.getSharedRoomEquipmentTypes(),
                            workspace.getRoomEquipmentTypes(), dto, RoomEquipmentType.class,
                            RoomEquipmentType::getId, RoomEquipmentType::setId, RoomEquipmentType::getName,
                            (oldId, newId) -> migrateRoomReferences(
                                    com.vjstb.ledscheme.model.RoomLibRef.Kind.ROOM_EQUIPMENT, oldId, newId));
                    case "ROOM_FURNITURE" -> applyOne(workspace.getSharedRoomFurnitureTypes(),
                            workspace.getRoomFurnitureTypes(), dto, RoomFurnitureType.class,
                            RoomFurnitureType::getId, RoomFurnitureType::setId, RoomFurnitureType::getName,
                            (oldId, newId) -> migrateRoomReferences(
                                    com.vjstb.ledscheme.model.RoomLibRef.Kind.ROOM_FURNITURE, oldId, newId));
                    // Приёмные карты и блоки питания модульных экранов: на их id ссылаются экземпляры
                    // карт/блоков экранов (и записи автообластей) — продвижение личного типа в общий переносит ссылки.
                    case "RECEIVER_CARD" -> applyOne(workspace.getSharedReceiverCardTypes(),
                            workspace.getReceiverCardTypes(), dto, ReceiverCardType.class,
                            ReceiverCardType::getId, ReceiverCardType::setId, ReceiverCardType::getName,
                            this::migrateReceiverCardTypeReferences);
                    case "POWER_SUPPLY" -> applyOne(workspace.getSharedPowerSupplyTypes(),
                            workspace.getPowerSupplyTypes(), dto, PowerSupplyType.class,
                            PowerSupplyType::getId, PowerSupplyType::setId, PowerSupplyType::getName,
                            this::migratePowerSupplyTypeReferences);
                    // Шаблоны ТЗ на контент команды: личные лежат в отдельном файле (TzTemplateStore), поэтому в качестве
                    // «личного списка» — пустой: продвижение по имени там не нужно, ссылок на id в проектах нет.
                    case "TZ_TEMPLATE" -> applyOne(workspace.getLibrary().getSharedTzTemplates(), new ArrayList<>(), dto,
                            com.vjstb.ledscheme.model.TzTemplate.class, com.vjstb.ledscheme.model.TzTemplate::getId,
                            com.vjstb.ledscheme.model.TzTemplate::setId, com.vjstb.ledscheme.model.TzTemplate::getName,
                            NO_REFERENCE_MIGRATION);
                    case "VEHICLE" -> applyOne(workspace.getSharedVehicleTypes(), workspace.getVehicleTypes(), dto,
                            VehicleType.class, VehicleType::getId, VehicleType::setId, VehicleType::getName,
                            NO_REFERENCE_MIGRATION);
                    case "NETWORK_DEVICE" -> applyOne(workspace.getSharedNetworkDeviceTypes(),
                            workspace.getNetworkDeviceTypes(), dto, NetworkDeviceType.class,
                            NetworkDeviceType::getId, NetworkDeviceType::setId, NetworkDeviceType::getName,
                            (oldId, newId) -> migrateRoomReferences(
                                    com.vjstb.ledscheme.model.RoomLibRef.Kind.NETWORK_DEVICE, oldId, newId));
                    case "EQUIPMENT_SERIES" -> applyOne(workspace.getSharedEquipmentSeries(),
                            workspace.getEquipmentSeries(), dto, EquipmentSeries.class,
                            EquipmentSeries::getId, EquipmentSeries::setId, EquipmentSeries::getName,
                            NO_REFERENCE_MIGRATION);
                    case "EQUIPMENT_CUSTOM_CATEGORY" -> applyCustomCategory(dto);
                    case "GUIDE_TEXT" -> applySingletonSections(dto, workspace.getLibrary()::setGuideSections);
                    case "ONBOARDING_TEXT" -> applySingletonSections(dto, workspace.getLibrary()::setOnboardingSections);
                    case "INTERACTIVE_SCENARIOS" -> applySingletonScenarios(dto, workspace.getLibrary()::setInteractiveScenarios);
                    case "EQUIPMENT_CATEGORY_LABELS" -> applyCategoryLabels(dto);
                    case "CALC_DEFAULTS" -> applyCalcDefaults(dto);
                    case "EQUIPMENT_CHECKLIST" -> {
                        var json = SYNC_MAPPER.readTree(dto.payloadJson());
                        if (json.path("version").asInt() != 1 || !json.path("questions").isArray() || !json.path("rules").isArray())
                            yield null;
                        workspace.getLibrary().setEquipmentChecklistJson(dto.payloadJson());
                        yield true;
                    }
                    default -> null; // незнакомый вид -- задел на будущее, тихо пропускаем
                };
                if (wasAdded == null) {
                    continue;
                }
                if (wasAdded) {
                    added++;
                } else {
                    updated++;
                }
            } catch (JsonProcessingException malformedPayload) {
                // Битый payloadJson одной записи не должен рушить синхронизацию остальных.
            }
        }
        if (added > 0 || updated > 0 || deletedCount > 0) {
            // Сервер мог снять флаг «Приёмная карта отдельно» у общего типа кабинета: модули, переставшие быть
            // модулями, уходят из карт и блоков (для проектов без карт — мгновенный выход).
            ModuleIntegrity.reconcileWorkspace(workspace);
            libraryChanged();
        }
        return new LibrarySyncSummary(added, updated, deletedCount, skippedDeleted);
    }

    /** Обрабатывает {@code dto.deleted()==true}: удаляет запись из ОБЩЕЙ библиотеки
     *  соответствующего вида, если она там есть. Для CABINET — только
     *  если ни один экран/кабинет локально на неё НЕ ссылается (см.
     *  {@link #isCabinetTypeReferenced}) —
     *  иначе тихий фоновый синк молча обнулил бы мощность/вес живых экранов.
     *  Остальные виды (EQUIPMENT/CABLE/INTERFACE/CABLE_LENGTH_PROFILE) нигде в
     *  workspace по id не хранятся (см. migrate*References — там же обоснование),
     *  поэтому удаляются безусловно. Возвращает false (запись остаётся,
     *  учитывается в skippedDeleted), если её не было локально, или она есть, но
     *  защищена ссылкой. */
    private boolean applyDeletion(LibrarySyncClient.LibraryItemDto dto) {
        return switch (dto.kind()) {
            case "CABINET" -> removeSharedIfUnreferenced(workspace.getSharedCabinetTypes(), dto.id(),
                    CabinetType::getId, this::isCabinetTypeReferenced);
            case "EQUIPMENT" -> workspace.getSharedEquipmentPresets().removeIf(p -> p.getId().equals(dto.id()));
            case "CABLE" -> workspace.getSharedCableTypes().removeIf(c -> c.getId().equals(dto.id()));
            case "INTERFACE" -> workspace.getSharedInterfaceTypes().removeIf(t -> t.getId().equals(dto.id()));
            case "CABLE_LENGTH_PROFILE" ->
                    workspace.getSharedCableLengthProfiles().removeIf(p -> p.getId().equals(dto.id()));
            case "HOIST" -> removeSharedIfUnreferenced(workspace.getSharedHoistTypes(), dto.id(),
                    HoistType::getId, this::isHoistTypeReferenced);
            case "TRUSS_PROFILE" -> removeSharedIfUnreferenced(workspace.getSharedTrussProfiles(), dto.id(),
                    TrussProfile::getId, this::isTrussProfileReferenced);
            case "STRUCTURE_FRAME" -> removeSharedIfUnreferenced(workspace.getSharedStructureFrameTypes(), dto.id(),
                    StructureFrameType::getId, this::isStructureFrameTypeReferenced);
            case "CASE" -> workspace.getSharedCaseTypes().removeIf(c -> c.getId().equals(dto.id()));
            case "ROOM_EQUIPMENT" -> workspace.getSharedRoomEquipmentTypes().removeIf(t -> t.getId().equals(dto.id()));
            case "ROOM_FURNITURE" -> workspace.getSharedRoomFurnitureTypes().removeIf(t -> t.getId().equals(dto.id()));
            case "RECEIVER_CARD" -> removeSharedIfUnreferenced(workspace.getSharedReceiverCardTypes(), dto.id(),
                    ReceiverCardType::getId, this::isReceiverCardTypeReferenced);
            case "POWER_SUPPLY" -> removeSharedIfUnreferenced(workspace.getSharedPowerSupplyTypes(), dto.id(),
                    PowerSupplyType::getId, this::isPowerSupplyTypeReferenced);
            case "TZ_TEMPLATE" -> workspace.getLibrary().getSharedTzTemplates().removeIf(t -> t.getId().equals(dto.id()));
            case "VEHICLE" -> workspace.getSharedVehicleTypes().removeIf(v -> v.getId().equals(dto.id()));
            case "NETWORK_DEVICE" -> workspace.getSharedNetworkDeviceTypes().removeIf(t -> t.getId().equals(dto.id()));
            case "EQUIPMENT_SERIES" -> workspace.getSharedEquipmentSeries().removeIf(s -> s.getId().equals(dto.id()));
            case "EQUIPMENT_CUSTOM_CATEGORY" ->
                    workspace.getServerCustomEquipmentCategoriesById().remove(dto.id()) != null;
            default -> false; // остальные виды (тексты/сценарии/параметры) не поддерживают удаление синком
        };
    }

    private <T> boolean removeSharedIfUnreferenced(List<T> sharedList, String id, Function<T, String> idOf,
                                                     java.util.function.Predicate<String> isReferenced) {
        T found = null;
        for (T item : sharedList) {
            if (idOf.apply(item).equals(id)) {
                found = item;
                break;
            }
        }
        if (found == null || isReferenced.test(id)) {
            return false;
        }
        sharedList.remove(found);
        return true;
    }

    private boolean isCabinetTypeReferenced(String id) {
        for (Project project : workspace.getProjects()) {
            for (Scene scene : project.getScenes()) {
                for (Screen screen : scene.getScreens()) {
                    if (id.equals(screen.getCabinetTypeId())) {
                        return true;
                    }
                    for (CabinetInstance cabinet : screen.getCabinets()) {
                        if (id.equals(cabinet.getCabinetTypeId())) {
                            return true;
                        }
                    }
                }
            }
        }
        return false;
    }

    private boolean isHoistTypeReferenced(String id) {
        for (Project project : workspace.getProjects()) {
            for (Scene scene : project.getScenes()) {
                for (Screen screen : scene.getScreens()) {
                    if (id.equals(screen.getRiggingHoistTypeId())) {
                        return true;
                    }
                }
            }
        }
        return false;
    }

    private boolean isTrussProfileReferenced(String id) {
        for (Project project : workspace.getProjects()) {
            for (Scene scene : project.getScenes()) {
                for (Screen screen : scene.getScreens()) {
                    if (id.equals(screen.getRiggingTrussProfileId())) {
                        return true;
                    }
                }
            }
        }
        return false;
    }

    /** Один вид библиотеки (STRUCTURE_FRAME) обслуживает ТРИ разных FK-поля Screen (рама/
     *  стакан/балласт — все ссылаются на записи ОДНОЙ библиотеки, различаемые по {@code
     *  StructureFrameType.kind}, см. class-javadoc модели) — поэтому проверка ссылок и перенос
     *  при "продвижении" смотрят на все три сразу, а не на одно поле, как у HOIST/CABINET.
     *  Round 16 — четвёртое поле, {@code structureShortFrameTypeId}, упразднено (см. {@link
     *  #updateScreenStructure} javadoc); отдельные записи {@code Kind.SHORT_FRAME} в
     *  библиотеке НИКУДА не делись, просто больше не привязаны к отдельному FK-полю экрана —
     *  их по-прежнему можно выбрать per-cell (см. {@code StructureFrameCell#getFrameTypeId()}
     *  и {@code ui.Structure3DDialog}), эта проверка на это не смотрит (per-cell override —
     *  свободный текст, не отдельное защищённое FK-поле). */
    private boolean isStructureFrameTypeReferenced(String id) {
        for (Project project : workspace.getProjects()) {
            for (Scene scene : project.getScenes()) {
                for (Screen screen : scene.getScreens()) {
                    if (id.equals(screen.getStructureFrameTypeId())
                            || id.equals(screen.getStructureCupTypeId())
                            || id.equals(screen.getStructureBallastTypeId())) {
                        return true;
                    }
                }
            }
        }
        return false;
    }

    /** Нет-оп для {@code referenceMigrator} у видов, на id которых нигде в
     *  workspace не ссылаются (см. {@link #migrateCabinetTypeReferences} /
     *  {@link #migrateControllerInstanceReferences} — виды, где такие
     *  ссылки реально есть). */
    private static final java.util.function.BiConsumer<String, String> NO_REFERENCE_MIGRATION = (oldId, newId) -> {
    };

    /** {@code sharedList} — куда пишет синхронизация (общая библиотека, "GTO"),
     *  {@code personalList} — личная библиотека этого же вида: как только запись с
     *  таким же именем (без учёта регистра) появляется в общей, она "продвигается" —
     *  удаляется из личной, раз теперь это часть общей (Task #135/v2.0: "личная
     *  библиотека у каждого нулевая" — так она естественно держится на нуле по мере
     *  того, как предложения одобряются/админ заводит то же имя напрямую).
     *  {@code referenceMigrator} вызывается (oldId, newId) для КАЖДОЙ продвигаемой
     *  личной записи — переносит существующие ссылки на неё (например,
     *  Screen.cabinetTypeId) на новый id общей записи, иначе они молча повисают
     *  (реальный баг, найденный на живых данных пользователя: экраны переставали
     *  считать мощность/вес и пропадали из прерига после синхронизации). */
    private <T> Boolean applyOne(List<T> sharedList, List<T> personalList, LibrarySyncClient.LibraryItemDto dto,
                                  Class<T> type, Function<T, String> idOf,
                                  java.util.function.BiConsumer<T, String> idSetter, Function<T, String> nameOf,
                                  java.util.function.BiConsumer<String, String> referenceMigrator)
            throws JsonProcessingException {
        T parsed = SYNC_MAPPER.readValue(dto.payloadJson(), type);
        idSetter.accept(parsed, dto.id());
        Boolean wasAdded = null;
        for (int i = 0; i < sharedList.size(); i++) {
            if (idOf.apply(sharedList.get(i)).equals(dto.id())) {
                sharedList.set(i, parsed);
                wasAdded = false;
                break;
            }
        }
        if (wasAdded == null) {
            // Совпадения по id не нашлось — но эта же запись может уже существовать
            // в общей библиотеке под ДРУГИМ id (например, массово залита на сервер
            // через админ-консоль заново) — сверяем по имени (без учёта регистра),
            // чтобы не завести дубликат в общей библиотеке, а "принять" id сервера.
            String dtoName = nameOf.apply(parsed);
            if (dtoName != null && !dtoName.isBlank()) {
                for (int i = 0; i < sharedList.size(); i++) {
                    String existingName = nameOf.apply(sharedList.get(i));
                    if (existingName != null && existingName.trim().equalsIgnoreCase(dtoName.trim())) {
                        sharedList.set(i, parsed);
                        wasAdded = false;
                        break;
                    }
                }
            }
        }
        if (wasAdded == null) {
            sharedList.add(parsed);
            wasAdded = true;
        }
        // Продвижение: личная запись с тем же именем больше не нужна — но перед
        // удалением переносим ссылки на неё на новый id общей записи (dto.id()).
        String promotedName = nameOf.apply(parsed);
        if (promotedName != null && !promotedName.isBlank()) {
            List<String> promotedOldIds = new ArrayList<>();
            personalList.removeIf(item -> {
                String itemName = nameOf.apply(item);
                if (itemName != null && promotedName.trim().equalsIgnoreCase(itemName.trim())) {
                    promotedOldIds.add(idOf.apply(item));
                    return true;
                }
                return false;
            });
            for (String oldId : promotedOldIds) {
                if (oldId != null && !oldId.equals(dto.id())) {
                    referenceMigrator.accept(oldId, dto.id());
                }
            }
        }
        return wasAdded;
    }

    /** Переносит {@link Screen#getCabinetTypeId()} и {@link CabinetInstance#getCabinetTypeId()}
     *  по всем проектам/сценам/экранам workspace с {@code oldId} на {@code newId} —
     *  см. javadoc {@link #applyOne}. */
    private void migrateCabinetTypeReferences(String oldId, String newId) {
        for (Project project : workspace.getProjects()) {
            for (Scene scene : project.getScenes()) {
                for (Screen screen : scene.getScreens()) {
                    if (oldId.equals(screen.getCabinetTypeId())) {
                        screen.setCabinetTypeId(newId);
                    }
                    for (CabinetInstance cabinet : screen.getCabinets()) {
                        if (oldId.equals(cabinet.getCabinetTypeId())) {
                            cabinet.setCabinetTypeId(newId);
                        }
                    }
                }
            }
        }
    }

    /** Переносит {@link ControllerInstance#getControllerTypeId()} (id пресета-
     *  источника, см. её class-javadoc) по всем проектам/сценам/экранам workspace с
     *  {@code oldId} на {@code newId} — см. javadoc {@link #applyOne}. Используется
     *  ТОЛЬКО веткой "EQUIPMENT" (после слияния библиотеки контроллеров в
     *  EquipmentPreset, 2026-09-23) — раньше была парной к отдельной ветке
     *  "CONTROLLER". */
    /** Переносит ссылки раскладок пультовой и личные габариты с {@code oldId} на {@code newId} — см. javadoc
     *  {@link #applyOne} и {@link RoomRefMigration}. */
    private void migrateRoomReferences(com.vjstb.ledscheme.model.RoomLibRef.Kind kind, String oldId, String newId) {
        for (Project project : workspace.getProjects()) {
            for (Scene scene : project.getScenes()) {
                for (com.vjstb.ledscheme.model.ControlRoomLayout layout : scene.getControlRoomLayouts()) {
                    RoomRefMigration.migrate(layout, kind, oldId, newId);
                }
            }
        }
        java.util.Map<String, com.vjstb.ledscheme.model.PhysicalSpec> overrides = workspace.getPhysicalOverrides();
        String oldKey = new com.vjstb.ledscheme.model.RoomLibRef(kind, oldId).key();
        String newKey = new com.vjstb.ledscheme.model.RoomLibRef(kind, newId).key();
        com.vjstb.ledscheme.model.PhysicalSpec moved = overrides.remove(oldKey);
        if (moved != null) {
            overrides.putIfAbsent(newKey, moved);
        }
    }

    private void migrateControllerInstanceReferences(String oldId, String newId) {
        for (Project project : workspace.getProjects()) {
            for (Scene scene : project.getScenes()) {
                for (Screen screen : scene.getScreens()) {
                    for (ControllerInstance controller : screen.getControllers()) {
                        if (oldId.equals(controller.getControllerTypeId())) {
                            controller.setControllerTypeId(newId);
                        }
                    }
                }
            }
        }
    }

    /** Переносит {@link Screen#getRiggingHoistTypeId()} по всем проектам/сценам/
     *  экранам workspace с {@code oldId} на {@code newId} — см. javadoc {@link #applyOne}. */
    private void migrateHoistTypeReferences(String oldId, String newId) {
        for (Project project : workspace.getProjects()) {
            for (Scene scene : project.getScenes()) {
                for (Screen screen : scene.getScreens()) {
                    if (oldId.equals(screen.getRiggingHoistTypeId())) {
                        screen.setRiggingHoistTypeId(newId);
                    }
                }
            }
        }
    }

    private void migrateTrussProfileReferences(String oldId, String newId) {
        for (Project project : workspace.getProjects()) {
            for (Scene scene : project.getScenes()) {
                for (Screen screen : scene.getScreens()) {
                    if (oldId.equals(screen.getRiggingTrussProfileId())) {
                        screen.setRiggingTrussProfileId(newId);
                    }
                }
            }
        }
    }

    /** Переносит ЛЮБОЕ из трёх FK-полей Screen на элементы STRUCTURE_FRAME — см.
     *  javadoc {@link #isStructureFrameTypeReferenced} про то же разделение на 3 поля. */
    private void migrateStructureFrameTypeReferences(String oldId, String newId) {
        for (Project project : workspace.getProjects()) {
            for (Scene scene : project.getScenes()) {
                for (Screen screen : scene.getScreens()) {
                    if (oldId.equals(screen.getStructureFrameTypeId())) {
                        screen.setStructureFrameTypeId(newId);
                    }
                    if (oldId.equals(screen.getStructureCupTypeId())) {
                        screen.setStructureCupTypeId(newId);
                    }
                    if (oldId.equals(screen.getStructureBallastTypeId())) {
                        screen.setStructureBallastTypeId(newId);
                    }
                }
            }
        }
    }

    /** Payload {@code EQUIPMENT_CUSTOM_CATEGORY} — с 2026-08-21 также несёт
     *  {@code "mode":"SIGNAL"|"POWER"|null} (см. javadoc {@code
     *  LibraryItemKind} на сервере и {@code EquipmentCustomCategoryFormPanel}
     *  в ledscheme-admin), но здесь намеренно НЕ читается — эта пометка сейчас
     *  используется только для отображения заметки в списке админки, клиент её
     *  никак не применяет. {@code SYNC_MAPPER} не падает на лишнем поле
     *  ({@code FAIL_ON_UNKNOWN_PROPERTIES} отключен) — это не забытая доработка,
     *  а сознательно нечитаемое поле. */
    private record CustomCategoryPayload(String name) {
    }

    private Boolean applyCustomCategory(LibrarySyncClient.LibraryItemDto dto) throws JsonProcessingException {
        CustomCategoryPayload payload = SYNC_MAPPER.readValue(dto.payloadJson(), CustomCategoryPayload.class);
        Map<String, String> byId = workspace.getServerCustomEquipmentCategoriesById();
        boolean isNew = !byId.containsKey(dto.id());
        String name = payload.name();
        if (name == null || name.isBlank()) name = dto.name();
        if (name == null || name.isBlank()) { byId.remove(dto.id()); return false; }
        byId.put(dto.id(), name.trim());
        return isNew;
    }

    private record SectionsPayload(List<ContentSection> sections) {
    }

    private Boolean applySingletonSections(LibrarySyncClient.LibraryItemDto dto,
                                            java.util.function.Consumer<List<ContentSection>> setter)
            throws JsonProcessingException {
        SectionsPayload payload = SYNC_MAPPER.readValue(dto.payloadJson(), SectionsPayload.class);
        setter.accept(payload.sections() != null ? payload.sections() : List.of());
        return true;
    }

    private record ScenariosPayload(List<Scenario> scenarios) {
    }

    private Boolean applySingletonScenarios(LibrarySyncClient.LibraryItemDto dto,
                                             java.util.function.Consumer<List<Scenario>> setter)
            throws JsonProcessingException {
        ScenariosPayload payload = SYNC_MAPPER.readValue(dto.payloadJson(), ScenariosPayload.class);
        setter.accept(payload.scenarios() != null ? payload.scenarios() : List.of());
        return true;
    }

    private record CategoryLabelsPayload(Map<String, String> overrides) {
    }

    private Boolean applyCategoryLabels(LibrarySyncClient.LibraryItemDto dto) throws JsonProcessingException {
        CategoryLabelsPayload payload = SYNC_MAPPER.readValue(dto.payloadJson(), CategoryLabelsPayload.class);
        workspace.getLibrary().setServerEquipmentCategoryLabels(
                payload.overrides() != null ? new java.util.LinkedHashMap<>(payload.overrides()) : new java.util.LinkedHashMap<>());
        return true;
    }

    private record CalcDefaultsPayload(double voltageV, double cabinetConnectorDefaultAmps,
                                        double defaultDeratingPercent, double distroDefaultDeratingPercent) {
    }

    private Boolean applyCalcDefaults(LibrarySyncClient.LibraryItemDto dto) throws JsonProcessingException {
        CalcDefaultsPayload payload = SYNC_MAPPER.readValue(dto.payloadJson(), CalcDefaultsPayload.class);
        PowerCalc.Defaults.apply(payload.voltageV(), payload.cabinetConnectorDefaultAmps(),
                payload.defaultDeratingPercent(), payload.distroDefaultDeratingPercent());
        return true;
    }

    // ---- подкатегории оборудования и метки встроенных категорий — общая
    //      справочная данные, синхронизируется с сервера (Task #135/v2.0),
    //      правится только через отдельную админ-консоль (ledscheme-admin) ----

    public List<String> getCustomEquipmentCategories() {
        java.util.Set<String> names = new java.util.TreeSet<>(String.CASE_INSENSITIVE_ORDER);
        for (String name : workspace.getServerCustomEquipmentCategoriesById().values())
            if (name != null && !name.isBlank()) names.add(name.trim());
        for (EquipmentPreset preset : getEquipmentPresets())
            if (preset.getCategory() == SchemaNodeType.CUSTOM && preset.getCustomCategoryLabel() != null
                    && !preset.getCustomCategoryLabel().isBlank()) names.add(preset.getCustomCategoryLabel().trim());
        return new java.util.ArrayList<>(names);
    }

    /** Подпись встроенной категории для отображения пользователю — переопределённая
     *  на сервере (см. Library.serverEquipmentCategoryLabels), иначе стандартная
     *  SchemaNodeType.getLabel(). Единая точка правды: ВСЯ UI-отрисовка названия
     *  категории (дерево библиотеки, комбобоксы выбора типа узла, подпись узла на
     *  холсте схемы) должна вызывать именно этот метод, а не category.getLabel()
     *  напрямую — иначе переименование было бы видно не везде. */
    public String categoryLabel(SchemaNodeType type) {
        String override = workspace.getServerEquipmentCategoryLabels().get(type.name());
        return override != null && !override.isEmpty() ? override : type.getLabel();
    }

    /** Localizes only the built-in category fallback. A team can supply any display name, in any language. */
    public String categoryDisplayLabel(SchemaNodeType type) {
        String override = workspace.getServerEquipmentCategoryLabels().get(type.name());
        return override != null && !override.isEmpty() ? override : UiText.get("stageModel", "category." + type.name());
    }

    // ---- экспорт/импорт ВСЕХ библиотек разом ----

    public void exportAllLibraries(File file) {
        LibraryBundle bundle = new LibraryBundle();
        bundle.setCabinetTypes(workspace.getCabinetTypes());
        // bundle.controllerTypes НЕ заполняется больше — контроллеры экспортируются
        // как обычные EquipmentPreset (category == CONTROLLER), вместе с остальным
        // оборудованием, ниже; поле в LibraryBundle остаётся ради чтения СТАРЫХ
        // файлов экспорта (см. importAllLibraries).
        bundle.setEquipmentPresets(workspace.getEquipmentPresets());
        bundle.setCableTypes(workspace.getCableTypes());
        store.exportBundle(bundle, file);
    }

    /** Импортирует все библиотеки из файла, сохранённого через
     *  {@link #exportAllLibraries}, по тем же правилам совпадения, что и у
     *  импорта одного типа. Возвращает суммарное число обработанных записей.
     *  {@code bundle.getControllerTypes()} (старый формат, до слияния библиотеки
     *  контроллеров в пресеты, 2026-09-23) конвертируется в {@link EquipmentPreset}
     *  налету тем же способом, что и одноразовая миграция workspace (см. {@link
     *  #equipmentPresetFromLegacyControllerType}) — новые файлы экспорта такого
     *  поля уже не пишут, но старые сохранённые где-то файлы должны продолжать
     *  импортироваться корректно. */
    public int importAllLibraries(File file) {
        LibraryBundle bundle = store.importBundle(file);
        int total = 0;
        for (CabinetType inc : bundle.getCabinetTypes()) {
            CabinetType match = null;
            for (CabinetType ct : workspace.getCabinetTypes()) {
                if (ct.getName().equalsIgnoreCase(inc.getName())) {
                    match = ct;
                    break;
                }
            }
            if (match != null) {
                inc.setId(match.getId());
                updateCabinetTypeNoFire(match, inc);
            } else {
                workspace.getCabinetTypes().add(inc);
            }
            total++;
        }
        List<EquipmentPreset> incomingPresets = new ArrayList<>(bundle.getEquipmentPresets());
        for (ControllerType legacy : bundle.getControllerTypes()) {
            incomingPresets.add(equipmentPresetFromLegacyControllerType(legacy));
        }
        for (EquipmentPreset inc : incomingPresets) {
            EquipmentPreset match = null;
            for (EquipmentPreset p : workspace.getEquipmentPresets()) {
                if (p.getMode() == inc.getMode() && p.getCategory() == inc.getCategory()
                        && p.getName().equalsIgnoreCase(inc.getName())) {
                    match = p;
                    break;
                }
            }
            if (match != null) {
                inc.setId(match.getId());
                workspace.getEquipmentPresets().remove(match);
            }
            workspace.getEquipmentPresets().add(inc);
            total++;
        }
        for (CableType inc : bundle.getCableTypes()) {
            CableType match = null;
            for (CableType c : workspace.getCableTypes()) {
                if (c.getMode() == inc.getMode() && c.getLabel().equalsIgnoreCase(inc.getLabel())) {
                    match = c;
                    break;
                }
            }
            if (match != null) {
                match.setLabel(inc.getLabel());
            } else {
                workspace.getCableTypes().add(inc);
            }
            total++;
        }
        changed();
        return total;
    }

    /** Строит {@link EquipmentPreset} (mode=SIGNAL, category=CONTROLLER), эквивалентный
     *  устаревшему {@link ControllerType} — ЕДИНАЯ точка конвертации, используется и
     *  одноразовой миграцией библиотеки ({@link #controllerLibraryMigrationPreview()}/
     *  {@link #migrateControllerLibraryToEquipmentPresets()}), и импортом старых
     *  bundle-файлов ({@link #importAllLibraries}). id СОХРАНЯЕТСЯ — при миграции
     *  workspace это позволяет существующим {@link ControllerInstance#getControllerTypeId()}
     *  резолвиться без переноса ссылок (см. javadoc миграции ниже); при импорте
     *  старого файла совпадение/несовпадение id неважно — импорт сопоставляет по
     *  имени, как и остальные виды. */
    public static EquipmentPreset equipmentPresetFromLegacyControllerType(ControllerType t) {
        EquipmentPreset p = new EquipmentPreset(SchemaMode.SIGNAL, SchemaNodeType.CONTROLLER, t.getName(), "");
        p.setId(t.getId());
        p.setVendor(t.getVendor());
        p.setPortCount(t.getPortCount());
        p.setPortBandwidthMbps(t.getPortBandwidthMbps());
        p.setInputPortCount(t.getInputPortCount());
        p.setLoopPort(t.isLoopPort());
        p.setCompany(t.getCompany());
        // Legacy files may already contain planner dimensions; conversion must not discard them.
        p.setPhysical(t.getPhysical() == null ? null : t.getPhysical().copy());
        List<SchemaCard> cards = new ArrayList<>();
        for (SchemaCard c : t.getCards()) {
            cards.add(c.copy());
        }
        p.setCards(cards);
        return p;
    }

    /** Один пункт предпросмотра одноразовой миграции библиотеки контроллеров — см.
     *  {@link #controllerLibraryMigrationPreview()}. */
    public record ControllerMigrationPreviewItem(String name, int portCount, boolean shared) {
    }

    /** Предпросмотр для {@code ui.ControllerLibraryMigrationDialog} (по явному
     *  требованию — миграция НЕ делается тихо в фоне, пользователь видит и
     *  подтверждает список ДО записи, см. class-javadoc AppSettings#isControllerLibraryMigrated). */
    public record ControllerMigrationPreview(List<ControllerMigrationPreviewItem> types,
                                               List<String> affectedControllerLabels) {
        public boolean isEmpty() {
            return types.isEmpty();
        }
    }

    /** Что покажет диалог миграции ДО применения — см. {@link ControllerMigrationPreview}. */
    public ControllerMigrationPreview controllerLibraryMigrationPreview() {
        List<ControllerMigrationPreviewItem> types = new ArrayList<>();
        for (ControllerType t : workspace.getSharedControllerTypes()) {
            types.add(new ControllerMigrationPreviewItem(t.getName(), t.effectivePortCount(), true));
        }
        for (ControllerType t : workspace.getControllerTypes()) {
            types.add(new ControllerMigrationPreviewItem(t.getName(), t.effectivePortCount(), false));
        }
        List<String> affected = new ArrayList<>();
        for (Project project : workspace.getProjects()) {
            for (Scene scene : project.getScenes()) {
                for (Screen screen : scene.getScreens()) {
                    for (ControllerInstance ci : screen.getControllers()) {
                        affected.add((screen.getName() == null || screen.getName().isEmpty()
                                ? modelMessage("screen.unnamed") : screen.getName()) + " — " + ci.getLabel());
                    }
                }
            }
        }
        return new ControllerMigrationPreview(types, affected);
    }

    /** Выполняет одноразовую миграцию: библиотека контроллеров (устаревший {@link
     *  ControllerType}) → {@link EquipmentPreset} (category=CONTROLLER). Вызывается
     *  ТОЛЬКО из {@code ui.ControllerLibraryMigrationDialog} по явному подтверждению
     *  пользователя ("Выполнить"), не автоматически в фоне.
     *
     *  <p>Шаг 1 — каждый {@link ControllerType} общей/личной библиотеки становится
     *  {@link EquipmentPreset} С ТЕМ ЖЕ id (см. {@link #equipmentPresetFromLegacyControllerType}),
     *  поэтому {@link ControllerInstance#getControllerTypeId()} продолжает резолвиться
     *  без переноса ссылок (в отличие от {@link #migrateControllerInstanceReferences},
     *  та — для ДРУГОГО случая, смены id при синхронизации).
     *
     *  <p>Шаг 2 — у КАЖДОГО существующего {@link ControllerInstance} замораживается
     *  копия карт/portCount ЭТОГО ЖЕ (уже мигрированного, тот же id) пресета — см.
     *  {@link #freezeControllerInstanceCards} — тем самым воспроизводится ТОЧНО ТО
     *  ЖЕ значение, которое раньше давал живой резолв типа: миграция численно
     *  НЕ меняет нумерацию портов ни одного существующего проекта. Отсутствующая
     *  ссылка (повреждённые данные) замораживается как контроллер без портов —
     *  тот же принцип "молча ноль", что и было при {@code t != null ? ... : 0}.
     *
     *  <p>Шаг 3 — старые списки {@code controllerTypes}/{@code sharedControllerTypes}
     *  очищаются. */
    public void migrateControllerLibraryToEquipmentPresets() {
        for (ControllerType t : workspace.getSharedControllerTypes()) {
            migrateOneLegacyController(t, workspace.getSharedEquipmentPresets());
        }
        for (ControllerType t : workspace.getControllerTypes()) {
            migrateOneLegacyController(t, workspace.getEquipmentPresets());
        }
        for (Project project : workspace.getProjects()) {
            for (Scene scene : project.getScenes()) {
                for (Screen screen : scene.getScreens()) {
                    for (ControllerInstance ci : screen.getControllers()) {
                        EquipmentPreset preset = equipmentPresetById(ci.getControllerTypeId());
                        if (preset != null) {
                            freezeControllerInstanceCards(ci, preset, null);
                        } else {
                            ci.setCards(new ArrayList<>());
                            ci.setPortCount(0);
                            ci.setInputPortCount(0);
                        }
                    }
                }
            }
        }
        workspace.getControllerTypes().clear();
        workspace.getSharedControllerTypes().clear();
        libraryChanged();
    }

    /** Мигрирует ОДИН устаревший {@link ControllerType} в {@code targetList} — если
     *  там УЖЕ есть пресет-контроллер (category == CONTROLLER) с тем же именем без
     *  учёта регистра, НЕ создаёт дубликат: переносит ссылки {@link
     *  ControllerInstance#getControllerTypeId()} на СУЩЕСТВУЮЩИЙ пресет тем же
     *  способом, что {@link #migrateControllerInstanceReferences} (та же причина —
     *  id меняется, ссылки должны переехать). Баг-репорт 2026-09-24: до полного
     *  слияния библиотек CONTROLLER уже был доступной категорией у обычных
     *  пресетов оборудования — у пользователя одновременно существовал общий
     *  декоративный пресет "MCTRL4k" (с реальными картами, но никогда не
     *  участвовавший в расключении) И отдельная библиотека контроллеров с "MCTRL4k"
     *  того же названия — миграция "в лоб" создавала ВТОРОЙ пресет с тем же именем
     *  и без карт (плоский portCount), а новые контроллеры сцены иногда
     *  привязывались к нему — порты "терялись" (0 Ethernet, комплектация как у
     *  болванки). Обычный случай (имя ещё не занято) — просто добавляет
     *  мигрированный пресет с ТЕМ ЖЕ id, как и раньше. */
    private void migrateOneLegacyController(ControllerType t, List<EquipmentPreset> targetList) {
        String name = t.getName() == null ? "" : t.getName().trim();
        if (!name.isEmpty()) {
            for (EquipmentPreset existing : targetList) {
                if (existing.getCategory() == SchemaNodeType.CONTROLLER
                        && name.equalsIgnoreCase(existing.getName() == null ? "" : existing.getName().trim())) {
                    migrateControllerInstanceReferences(t.getId(), existing.getId());
                    return;
                }
            }
        }
        targetList.add(equipmentPresetFromLegacyControllerType(t));
    }

    public SchemaCard addCardToPreset(EquipmentPreset preset, String name, List<CardPort> ports) {
        SchemaCard card = new SchemaCard(name, ports);
        preset.getCards().add(card);
        changed();
        return card;
    }

    /** Копирует карты-шаблоны {@code sources} (обычно из ДРУГОГО оборудования) в {@code target}
     *  (запрос 2026-10-02: «возможность копировать карты между оборудованием»): каждая копия получает
     *  новый id карты и новые id портов, исходные пресеты не меняются; одна запись изменения на все
     *  карты. Возвращает добавленные карты в порядке источника. */
    public List<SchemaCard> copyCardsToPreset(EquipmentPreset target, List<SchemaCard> sources) {
        List<SchemaCard> added = new ArrayList<>();
        for (SchemaCard src : sources) {
            SchemaCard c = src.copy();
            c.setId(java.util.UUID.randomUUID().toString());
            for (CardPort p : c.getPorts()) {
                p.setId(java.util.UUID.randomUUID().toString());
            }
            target.getCards().add(c);
            added.add(c);
        }
        if (!added.isEmpty()) {
            changed();
        }
        return added;
    }

    public void removeCardFromPreset(EquipmentPreset preset, String cardId) {
        preset.getCards().removeIf(c -> c.getId().equals(cardId));
        changed();
    }

    /** Правит уже существующую карту пресета НА МЕСТЕ (сохраняя id карты) — см.
     *  {@link #updatePowerConnectorOnNode} про ту же причину (не терять ссылки на
     *  неё, если такие появятся). */
    public void updateCardOnPreset(EquipmentPreset preset, String cardId, String name, List<CardPort> ports) {
        SchemaCard card = preset.getCards().stream().filter(c -> c.getId().equals(cardId)).findFirst().orElse(null);
        if (card == null) {
            throw new IllegalArgumentException(modelMessage("node.cardMissing"));
        }
        card.setName(name);
        card.setPorts(ports);
        changed();
    }

    /** Задаёт комплектацию по умолчанию пресета (см. EquipmentPreset.defaultCardTemplateIds) —
     *  список id карт-шаблонов ЭТОГО ЖЕ пресета в порядке размещения (см. AssembleCardsDialog).
     *  Не проверяет, что id реально существуют среди preset.getCards() — устаревшая ссылка
     *  на удалённый шаблон просто безвредно пропускается при следующем открытии диалога
     *  сборки (см. AssembleCardsDialog конструктор), а не бросает исключение здесь. */
    public void setDefaultCardLoadout(EquipmentPreset preset, List<String> templateIds) {
        preset.setDefaultCardTemplateIds(new ArrayList<>(templateIds));
        changed();
    }

    public CardPort addPowerConnectorToPreset(EquipmentPreset preset, String connectorType, PortDirection direction,
                                               int count) {
        return addPowerConnectorToPreset(preset, connectorType, direction, count, 1, null);
    }

    /** Как выше, но с числом фаз и номиналом автомата заданными сразу — см.
     *  {@link #addPowerConnectorToNode(SchemaNode, String, PortDirection, int, int, Double)}. */
    public CardPort addPowerConnectorToPreset(EquipmentPreset preset, String connectorType, PortDirection direction,
                                               int count, int phaseCount, Double breakerAmps) {
        CardPort port = new CardPort(connectorType, direction, count);
        port.setPhaseCount(phaseCount);
        port.setBreakerAmps(breakerAmps);
        preset.getPowerConnectors().add(port);
        changed();
        return port;
    }

    /** Правит уже существующий разъём пресета НА МЕСТЕ (сохраняя id) — см.
     *  {@link #updatePowerConnectorOnNode}. */
    public void updatePowerConnectorOnPreset(EquipmentPreset preset, String portId, String connectorType,
                                              PortDirection direction, int count, int phaseCount,
                                              Double breakerAmps) {
        CardPort port = preset.getPowerConnectors().stream().filter(p -> p.getId().equals(portId))
                .findFirst().orElse(null);
        if (port == null) {
            throw new IllegalArgumentException(modelMessage("node.connectorMissing"));
        }
        port.setConnectorType(connectorType);
        port.setDirection(direction);
        port.setCount(count);
        port.setPhaseCount(phaseCount);
        port.setBreakerAmps(breakerAmps);
        changed();
    }

    public void removePowerConnectorFromPreset(EquipmentPreset preset, String portId) {
        preset.getPowerConnectors().removeIf(p -> p.getId().equals(portId));
        changed();
    }

    /** Создаёт узел схемы из пресета: копирует название, карты и разъёмы питания в
     *  новый узел (для type == SCREEN пресеты не применяются — там имя/данные берутся
     *  из экрана). */
    public SchemaNode addSchemaNodeFromPreset(SchemaMode mode, EquipmentPreset preset, double x, double y) {
        SchemaNode node = addSchemaNode(mode, preset.getCategory(), preset.getName(), x, y, null);
        for (SchemaCard c : preset.getCards()) {
            node.getCards().add(duplicateCardWithFreshIds(c));
        }
        appendCardNamesToLabel(node, preset.getCards());
        for (CardPort p : preset.getPowerConnectors()) {
            node.getPowerConnectors().add(duplicatePortWithFreshId(p));
        }
        autoFitNodeToPorts(node);
        changed();
        return node;
    }

    /** Как {@link #addSchemaNodeFromPreset}, но карты собираются из ШАБЛОНОВ
     *  пресета в ЯВНО заданном порядке (шаблон может повторяться в списке — так
     *  задаются несколько одинаковых карт в одном устройстве, см. Task #59), а не
     *  копируются один-в-один как есть. Порядок списка — это и порядок размещения/
     *  отрисовки карт в получившемся узле (см. Task #66: пользователь собирает
     *  этот список в AssembleCardsDialog двойным кликом/перетаскиванием карт
     *  из библиотеки, в любой нужной последовательности). templateIdsInOrder —
     *  id шаблонов (preset.getCards()[i].getId()), с повторами при дублях. */
    public SchemaNode addSchemaNodeFromPresetWithCardOrder(SchemaMode mode, EquipmentPreset preset,
                                                            double x, double y, List<String> templateIdsInOrder) {
        List<SchemaCard> picked = resolveTemplates(preset, templateIdsInOrder);
        requireWithinCardLimits(preset, picked);
        SchemaNode node = addSchemaNode(mode, preset.getCategory(), preset.getName(), x, y, null);
        for (SchemaCard template : picked) {
            node.getCards().add(duplicateCardWithFreshIds(template));
        }
        appendCardNamesToLabel(node, picked);
        for (CardPort p : preset.getPowerConnectors()) {
            node.getPowerConnectors().add(duplicatePortWithFreshId(p));
        }
        autoFitNodeToPorts(node);
        changed();
        return node;
    }

    // ---- сетевое оборудование на общей схеме (D11, docs/schema-ports-rework/PLAN.md, T3.4) ----

    /** Добавляет на схему СИГНАЛА блок сетевого устройства из библиотеки
     *  ({@link NetworkDeviceType}) — узел {@link SchemaNodeType#CUSTOM} с
     *  {@link SchemaNode#setNetworkDeviceTypeId} и одной картой "Сеть": группа
     *  "Ethernet" (двунаправленная, {@link PortDirection#IN_OUT}) на
     *  {@link NetworkDeviceType#getEthernetPortCount()} гнёзд и, если задано,
     *  "Fiber" на {@link NetworkDeviceType#getOpticalPortCount()} — обе с ролью
     *  {@link InterfaceRole#NETWORK} (защита от дурака не проверяет направление
     *  для этой роли, см. {@code SchemaCanvasPanel#directionError}). Свитч/
     *  роутер на схеме — конечный блок оборудования, а не особая сущность (см.
     *  DIALOG.md, "Свитчи") — та же {@code NetworkDevicePlacement.linkedSchemaNodeId}
     *  впоследствии свяжет его с Менеджером сети (задача T5.4). */
    public SchemaNode addSchemaNodeFromNetworkDevice(NetworkDeviceType type, double x, double y) {
        SchemaNode node = addSchemaNode(SchemaMode.SIGNAL, SchemaNodeType.CUSTOM, type.getName(), x, y, null);
        node.setNetworkDeviceTypeId(type.getId());
        node.getCards().add(new SchemaCard(NETWORK_DEVICE_CARD_NAME, networkDevicePorts(type)));
        autoFitNodeToPorts(node);
        changed();
        return node;
    }

    private static final String NETWORK_DEVICE_CARD_NAME = "Сеть";

    /** Пересобирает карту "Сеть" уже существующего узла по ТЕКУЩИМ данным его
     *  {@link NetworkDeviceType} из библиотеки (пункт меню «Обновить порты из
     *  библиотеки», PLAN.md T3.4) — например, число портов в библиотеке
     *  поправили УЖЕ ПОСЛЕ того, как блок поставили на схему. Карта заменяется
     *  целиком, СВЕЖИМИ id гнёзд (как при первом добавлении) — уже нарисованные
     *  связи на старые гнёзда этого узла осиротеют, как и при любой другой
     *  правке количества портов карты (см. {@link #updateCardOnNode}). Бросает,
     *  если у узла нет привязки к типу устройства, тип удалён из библиотеки или
     *  у узла нет самой карты "Сеть" (кто-то удалил её вручную). */
    public void refreshNetworkDevicePorts(SchemaNode node) {
        String typeId = node.getNetworkDeviceTypeId();
        if (typeId == null) {
            throw new IllegalStateException(modelMessage("network.unlinked"));
        }
        NetworkDeviceType type = getNetworkDeviceTypes().stream()
                .filter(t -> t.getId().equals(typeId)).findFirst()
                .orElseThrow(() -> new IllegalStateException(modelMessage("network.typeRemoved")));
        SchemaCard card = node.getCards().stream()
                .filter(c -> NETWORK_DEVICE_CARD_NAME.equals(c.getName())).findFirst()
                .orElseThrow(() -> new IllegalStateException(modelMessage("network.noCard", NETWORK_DEVICE_CARD_NAME)));
        updateCardOnNode(node, card.getId(), NETWORK_DEVICE_CARD_NAME, networkDevicePorts(type));
    }

    private static List<CardPort> networkDevicePorts(NetworkDeviceType type) {
        List<CardPort> ports = new ArrayList<>();
        if (type.getEthernetPortCount() > 0) {
            CardPort eth = new CardPort("Ethernet", PortDirection.IN_OUT, type.getEthernetPortCount());
            eth.setRole(InterfaceRole.NETWORK);
            ports.add(eth);
        }
        if (type.getOpticalPortCount() > 0) {
            CardPort fiber = new CardPort("Fiber", PortDirection.IN_OUT, type.getOpticalPortCount());
            fiber.setRole(InterfaceRole.NETWORK);
            ports.add(fiber);
        }
        return ports;
    }

    /** Копия карты с НОВЫМИ id (у самой карты и у каждого её разъёма) — в отличие
     *  от {@link SchemaCard#copy()} (сохраняет id как есть — годится для "редактировать
     *  как новый" в библиотеке, где копия ЗАМЕНЯЕТ оригинал, а не сосуществует с ним),
     *  эта версия обязательна всякий раз, когда из ОДНОГО пресета/шаблона создаётся
     *  НЕСКОЛЬКО независимых узлов схемы (или несколько карт одного шаблона в одном
     *  узле): с одинаковыми id гнёзда разных физических блоков были бы неразличимы
     *  для коммутации через гнёзда (Task #52) и для подсчёта занятых/свободных линий
     *  гнезда (SchemaCanvasPanel.usedCount сравнивает по portId) — без этого лимит
     *  на гнездо одного блока (например "Проходная") ошибочно делился бы на ВСЕ
     *  узлы, созданные из того же пресета, вместо того чтобы считаться отдельно для
     *  каждого физического экземпляра. */
    /** To-Do v3.0, п. 14: карты с флагом «Добавлять название карты к названию блока» дописывают своё название к подписи
     *  блока в скобках (один раз; повтор карты не дублирует). */
    static void appendCardNamesToLabel(SchemaNode node, List<SchemaCard> cards) {
        StringBuilder suffix = new StringBuilder();
        java.util.Set<String> seen = new java.util.LinkedHashSet<>();
        for (SchemaCard c : cards) {
            if (c.isAppendToNodeName() && c.getName() != null && !c.getName().isBlank() && seen.add(c.getName())) {
                suffix.append(suffix.length() == 0 ? "" : ", ").append(c.getName());
            }
        }
        if (suffix.length() > 0) {
            node.setLabel(node.getLabel() + " (" + suffix + ")");
        }
    }

    private static SchemaCard duplicateCardWithFreshIds(SchemaCard template) {
        SchemaCard c = template.copy();
        c.setId(java.util.UUID.randomUUID().toString());
        for (CardPort p : c.getPorts()) {
            p.setId(java.util.UUID.randomUUID().toString());
        }
        return c;
    }

    /** Копия одиночного гнезда (разъём питания вне карты) с НОВЫМ id — см.
     *  {@link #duplicateCardWithFreshIds}, та же причина. */
    private static CardPort duplicatePortWithFreshId(CardPort template) {
        CardPort p = template.copy();
        p.setId(java.util.UUID.randomUUID().toString());
        return p;
    }

    // ---- канвасы компоновки контента (выходные кадры сигнала, сцена-scoped) ----

    public List<ContentCanvas> canvasesForCurrentScene() {
        return currentScene == null ? List.of() : currentScene.getCanvases();
    }

    /** 2026-09-30 (запрос пользователя, решение D7): прежний предел 16384 px на сторону был
     *  только в спиннерах UI; теперь сторона до {@link MaskLimits#MAX_SIDE_PX} допустима
     *  (≥ {@link MaskLimits#WARN_SIDE_PX} — лишь предупреждение в UI), больше — отказ здесь,
     *  в модели, чтобы ни один путь в обход спиннеров не создал канвас, который нельзя
     *  экспортировать в After Effects. */
    public ContentCanvas addCanvas(String name, int widthPx, int heightPx) {
        if (currentScene == null) {
            throw new IllegalStateException(UiText.get("sceneMedia", "edit.noScene"));
        }
        MaskLimits.checkCanvasSize(widthPx, heightPx);
        pushUndo(UiText.get("sceneMedia", "edit.canvas.add", name));
        ContentCanvas c = new ContentCanvas();
        c.setName(name);
        c.setWidthPx(Math.max(1, widthPx));
        c.setHeightPx(Math.max(1, heightPx));
        currentScene.getCanvases().add(c);
        changed();
        return c;
    }

    /** Предел стороны — как у {@link #addCanvas} (см. его javadoc). */
    public void updateCanvas(ContentCanvas canvas, String name, int widthPx, int heightPx) {
        MaskLimits.checkCanvasSize(widthPx, heightPx);
        pushUndo(UiText.get("sceneMedia", "edit.canvas.edit", canvas.getName()));
        canvas.setName(name);
        canvas.setWidthPx(Math.max(1, widthPx));
        canvas.setHeightPx(Math.max(1, heightPx));
        changed();
    }

    public void deleteCanvas(ContentCanvas canvas) {
        if (currentScene == null) {
            return;
        }
        pushUndo(UiText.get("sceneMedia", "edit.canvas.delete", canvas.getName()));
        currentScene.getCanvases().remove(canvas);
        currentScene.getContentLayers().removeIf(l -> canvas.getId().equals(l.getCanvasId()));
        changed();
    }

    // ---- слои контента («Маппинг», v3.0): таймлайн сцены, см. model.ContentLayer ----

    /** Открытые файлы контента (кеш по пути); общий для редактора канваса, 3D-сцены и экспортов. */
    private final com.vjstb.ledscheme.service.content.ContentLibrary contentLibrary =
            new com.vjstb.ledscheme.service.content.ContentLibrary();

    {
        // видео раскладывается на кадры в фоне: по готовности (или ошибке) перерисовываем интерфейс
        contentLibrary.setOnReady(() -> javax.swing.SwingUtilities.invokeLater(this::fireChanged));
    }

    public com.vjstb.ledscheme.service.content.ContentLibrary contentLibrary() {
        return contentLibrary;
    }

    /** Слои текущей сцены, индекс 0 — нижний. */
    public List<com.vjstb.ledscheme.model.ContentLayer> contentLayers() {
        return currentScene != null ? currentScene.getContentLayers() : List.of();
    }

    /**
     * Трансформация контента размещения экрана на канвасе («Маппинг», режим «по канвасу»): участок канваса {@code srcW × srcH}
     * (px; {@code null} — размер маски экрана), поворот 0/90/180/270° и зеркала. На маску и экспорт масок не влияет.
     */
    public void updatePlacementContentTransform(com.vjstb.ledscheme.model.CanvasPlacement pl, Integer srcW, Integer srcH,
                                                int rotation, boolean flipX, boolean flipY) {
        requireSceneForLayouts();
        pushUndo(UiText.get("sceneMedia", "edit.canvas.transform"));
        pl.setSrcW(srcW);
        pl.setSrcH(srcH);
        pl.setRotation(rotation);
        pl.setFlipX(flipX);
        pl.setFlipY(flipY);
        changed();
    }

    /** Длина таймлайна контента (1–60 с); одной записью отмены. */
    public void setTimelineDurationSec(double sec) {
        requireSceneForLayouts();
        currentScene.setTimelineDurationSec(sec);
        changed();
    }

    // ---- маппинги контента (v3.0, «Маппинг»): см. model.ContentMapping ----

    public List<com.vjstb.ledscheme.model.ContentMapping> contentMappings() {
        return currentScene != null ? currentScene.getContentMappings() : List.of();
    }

    /** Новый пустой маппинг; пустое имя — «Маппинг N». */
    public com.vjstb.ledscheme.model.ContentMapping addContentMapping(String name) {
        requireSceneForLayouts();
        pushUndo(UiText.get("sceneMedia", "edit.mapping.add"));
        com.vjstb.ledscheme.model.ContentMapping m = new com.vjstb.ledscheme.model.ContentMapping(
                name == null || name.isBlank() ? UiText.get("sceneMedia", "edit.mapping.defaultName", currentScene.getContentMappings().size() + 1) : name.trim());
        applyDefaultMappingResolution(m);
        currentScene.getContentMappings().add(m);
        changed();
        return m;
    }

    /** Разрешение нового маппинга по умолчанию — размер первого канваса сцены (опорного), иначе 1920×1080. */
    private void applyDefaultMappingResolution(com.vjstb.ledscheme.model.ContentMapping m) {
        if (!currentScene.getCanvases().isEmpty()) {
            m.setWidthPx(currentScene.getCanvases().get(0).getWidthPx());
            m.setHeightPx(currentScene.getCanvases().get(0).getHeightPx());
        }
    }

    /** Direct-маппинг: каждый экран и плоскость сцены показывает весь контент целиком (как «по маске» раньше). */
    public com.vjstb.ledscheme.model.ContentMapping addDirectMapping(String name) {
        requireSceneForLayouts();
        pushUndo(UiText.get("sceneMedia", "edit.mapping.direct"));
        com.vjstb.ledscheme.model.ContentMapping m = new com.vjstb.ledscheme.model.ContentMapping(
                name == null || name.isBlank() ? "Direct " + (currentScene.getContentMappings().size() + 1) : name.trim());
        m.setType(com.vjstb.ledscheme.model.MappingType.DIRECT);
        for (Screen s : screensWithSurfaces(currentScene)) {
            m.getRects().add(new com.vjstb.ledscheme.model.MappingRect(s.getId(), 0, 0, 1, 1));
        }
        currentScene.getContentMappings().add(m);
        changed();
        return m;
    }

    /** Маппинг «все экраны и плоскости сцены — каждый на весь кадр контента» (быстрый старт для «один файл на все экраны»). */
    public com.vjstb.ledscheme.model.ContentMapping addFullFrameMapping(String name) {
        requireSceneForLayouts();
        pushUndo(UiText.get("sceneMedia", "edit.mapping.add"));
        com.vjstb.ledscheme.model.ContentMapping m = new com.vjstb.ledscheme.model.ContentMapping(
                name == null || name.isBlank() ? UiText.get("sceneMedia", "edit.mapping.defaultName", currentScene.getContentMappings().size() + 1) : name.trim());
        applyDefaultMappingResolution(m);
        for (Screen s : screensWithSurfaces(currentScene)) {
            m.getRects().add(new com.vjstb.ledscheme.model.MappingRect(s.getId(), 0, 0, 1, 1));
        }
        currentScene.getContentMappings().add(m);
        changed();
        return m;
    }

    public com.vjstb.ledscheme.model.ContentMapping duplicateContentMapping(
            com.vjstb.ledscheme.model.ContentMapping source) {
        requireSceneForLayouts();
        pushUndo(UiText.get("sceneMedia", "edit.mapping.copy"));
        com.vjstb.ledscheme.model.ContentMapping c = source.copy();
        c.setId(java.util.UUID.randomUUID().toString());
        c.setName(UiText.get("sceneMedia", "edit.copyName", source.getName()));
        currentScene.getContentMappings().add(Math.min(currentScene.getContentMappings().size(),
                currentScene.getContentMappings().indexOf(source) + 1), c);
        changed();
        return c;
    }

    /** Правка маппинга одной записью отмены: {@code edit} меняет имя/прямоугольники. */
    public void updateContentMapping(com.vjstb.ledscheme.model.ContentMapping mapping, String label, Runnable edit) {
        requireSceneForLayouts();
        pushUndo(label);
        edit.run();
        changed();
    }

    /** Удаляет маппинг; слои, которые на него ссылались, остаются без маппинга (ничего не показывают). */
    public void deleteContentMapping(com.vjstb.ledscheme.model.ContentMapping mapping) {
        requireSceneForLayouts();
        pushUndo(UiText.get("sceneMedia", "edit.mapping.delete"));
        currentScene.getContentMappings().remove(mapping);
        for (com.vjstb.ledscheme.model.ContentLayer l : currentScene.getContentLayers()) {
            if (mapping.getId().equals(l.getMappingId())) {
                l.setMappingId(null);
            }
        }
        changed();
    }

    /** Новый слой поверх остальных; имя — по файлу. */
    public com.vjstb.ledscheme.model.ContentLayer addContentLayer(String sourcePath, String canvasId) {
        requireSceneForLayouts();
        pushUndo(UiText.get("sceneMedia", "edit.layer.add"));
        String name = new java.io.File(sourcePath).getName();
        int dot = name.lastIndexOf('.');
        com.vjstb.ledscheme.model.ContentLayer layer = new com.vjstb.ledscheme.model.ContentLayer(
                dot > 0 ? name.substring(0, dot) : name, sourcePath, canvasId);
        currentScene.getContentLayers().add(layer);
        changed();
        return layer;
    }

    /** Копия слоя поверх исходного (тот же файл, канвас, проекция, клип). */
    public com.vjstb.ledscheme.model.ContentLayer duplicateContentLayer(com.vjstb.ledscheme.model.ContentLayer source) {
        requireSceneForLayouts();
        pushUndo(UiText.get("sceneMedia", "edit.layer.copy"));
        com.vjstb.ledscheme.model.ContentLayer c = source.copy();
        c.setId(java.util.UUID.randomUUID().toString());
        c.setName(UiText.get("sceneMedia", "edit.copyName", source.getName()));
        List<com.vjstb.ledscheme.model.ContentLayer> list = currentScene.getContentLayers();
        list.add(Math.min(list.size(), list.indexOf(source) + 1), c);
        changed();
        return c;
    }

    /** Правка слоя одной записью отмены: {@code edit} меняет его поля. */
    public void updateContentLayer(com.vjstb.ledscheme.model.ContentLayer layer, String label, Runnable edit) {
        requireSceneForLayouts();
        pushUndo(label);
        edit.run();
        changed();
    }

    public void deleteContentLayer(com.vjstb.ledscheme.model.ContentLayer layer) {
        requireSceneForLayouts();
        pushUndo(UiText.get("sceneMedia", "edit.layer.delete"));
        currentScene.getContentLayers().remove(layer);
        changed();
    }

    /** Двигает слой на {@code delta} позиций списка (отрицательное — вниз по таймлайну, положительное — вверх). */
    public void moveContentLayer(com.vjstb.ledscheme.model.ContentLayer layer, int delta) {
        requireSceneForLayouts();
        List<com.vjstb.ledscheme.model.ContentLayer> list = currentScene.getContentLayers();
        int from = list.indexOf(layer);
        int to = Math.max(0, Math.min(list.size() - 1, from + delta));
        if (from < 0 || from == to) {
            return;
        }
        pushUndo(UiText.get("sceneMedia", "edit.layer.order"));
        list.remove(from);
        list.add(to, layer);
        changed();
    }

    /**
     * Кадр контента для экрана или проекционной плоскости текущей сцены (см. {@code ContentCompositor}); {@code null}, если
     * ни один слой экран не касается.
     */
    public java.awt.image.BufferedImage contentFrame(Screen screen, double tSec, double scale) {
        if (currentScene == null) {
            return null;
        }
        MaskGeometry geo = MaskGeometry.of(screen, typeOf(screen), workspace);
        Scene scene = currentScene;
        return com.vjstb.ledscheme.service.content.ContentCompositor.renderScreen(scene.getContentLayers(),
                id -> scene.getCanvases().stream().filter(c -> c.getId().equals(id)).findFirst().orElse(null),
                scene::contentMappingById, contentLibrary, screen.getId(), geo.width(), geo.height(), tSec, scale);
    }

    // ---- проекторы (сцена-scoped данные; UI-калькулятор выпилен, модель и её
    //      отображение в спецификации OutputStagePanel оставлены) ----

    public List<ProjectorInstance> projectorsForCurrentScene() {
        return currentScene == null ? List.of() : currentScene.getProjectors();
    }

    public ProjectorInstance addProjector(ProjectorInstance p) {
        if (currentScene == null) {
            throw new IllegalStateException(UiText.get("stageActions", "scene.required"));
        }
        currentScene.getProjectors().add(p);
        changed();
        return p;
    }

    public void deleteProjector(String projectorId) {
        if (currentScene == null) {
            return;
        }
        currentScene.getProjectors().removeIf(p -> p.getId().equals(projectorId));
        changed();
    }

    public CanvasPlacement addScreenToCanvas(ContentCanvas canvas, String screenId, int x, int y) {
        for (CanvasPlacement p : canvas.getPlacements()) {
            if (p.getScreenId().equals(screenId)) {
                return p; // уже размещён — не дублируем
            }
        }
        pushUndo(UiText.get("sceneMedia", "edit.canvas.addScreen", canvas.getName()));
        CanvasPlacement p = new CanvasPlacement(screenId, x, y);
        canvas.getPlacements().add(p);
        changed();
        return p;
    }

    public void movePlacement(CanvasPlacement placement, int x, int y) {
        pushUndo(UiText.get("sceneMedia", "edit.canvas.move"));
        placement.setX(x);
        placement.setY(y);
        changed();
    }

    public void removePlacement(ContentCanvas canvas, String placementId) {
        pushUndo(UiText.get("sceneMedia", "edit.canvas.removeScreen", canvas.getName()));
        canvas.getPlacements().removeIf(p -> p.getId().equals(placementId));
        changed();
    }

    /** Сохраняет текущую раскладку визуализатора загрузки машины (см.
     *  {@code ui.VehicleLoadVisualizerDialog}) в сцену — персистится/уходит в
     *  облако вместе с остальным проектом (обычная генерическая Jackson-
     *  сериализация Scene, см. VEHICLE_CALC_NOTES.md), без отдельного кода
     *  синхронизации. Вызывается на каждое дискретное изменение раскладки
     *  (отпускание перетаскивания, добавление/удаление кофра, поворот,
     *  правка примечания) — НЕ на каждый кадр перетаскивания мышью (см.
     *  вызывающий код, там это уже так). Сознательно БЕЗ pushUndo — раскладка
     *  меняется слишком часто (каждый чих в визуализаторе) для содержательных
     *  записей в отменяемой истории проекта; интеграция с undo не запрашивалась. */
    public void saveVehicleLoadPlan(Scene scene, VehicleLoadPlan plan) {
        if (scene == null) {
            return;
        }
        scene.setVehicleLoadPlan(plan);
        changed();
    }

    /** Персистит Сетевой менеджер сцены (см. {@link Scene#getNetworkManagerPlan()}) —
     *  тот же приём, что {@link #saveVehicleLoadPlan}: раскладка мутирует слишком
     *  часто (каждое перетаскивание блока) для содержательных записей в отменяемой
     *  истории, поэтому без интеграции с undo-стеком. */
    public void saveNetworkManagerPlan(Scene scene, NetworkManagerPlan plan) {
        if (scene == null) {
            return;
        }
        scene.setNetworkManagerPlan(plan);
        changed();
    }

    /** Сохраняет стартовые значения для НОВЫХ экранов сцены (кнопка «Параметры по
     *  умолчанию», см. {@link ScreenDefaults}) — только на будущее создание через
     *  {@link #addScreen}, уже существующих экранов сцены не касается. Без
     *  pushUndo — как и {@link #saveVehicleLoadPlan}/{@link #saveNetworkManagerPlan},
     *  это настройка сцены, а не правка конкретного экрана/схемы. */
    public void updateScreenDefaults(Scene scene, ScreenDefaults defaults) {
        if (scene == null) {
            return;
        }
        scene.setScreenDefaults(defaults);
        changed();
    }

    /** Персистит строки калькулятора транспорта (тип кофра → количество) для
     *  {@code scene} — см. {@link Scene#getVehicleCaseCounts()} за мотивацией.
     *  Вызывается из {@code ui.VehicleCalculatorDialog} на каждое дискретное
     *  изменение таблицы строк, тем же приёмом, что {@link #saveVehicleLoadPlan}. */
    public void saveVehicleCaseCounts(Scene scene, Map<String, Integer> counts) {
        if (scene == null) {
            return;
        }
        scene.setVehicleCaseCounts(counts);
        changed();
    }

    /** То же самое, для области расчёта "Весь проект" — см. {@link
     *  Project#getVehicleCaseCountsProject()}. */
    public void saveVehicleCaseCountsProject(Project project, Map<String, Integer> counts) {
        if (project == null) {
            return;
        }
        project.setVehicleCaseCountsProject(counts);
        changed();
    }

    /** То же самое, для области расчёта "Несколько сцен…" — вместе с {@code
     *  sceneIds} (какой именно набор сцен был выбран), см. {@link
     *  Project#getVehicleCaseCountsCustom()}/{@link Project#getVehicleCaseCustomSceneIds()}. */
    public void saveVehicleCaseCountsCustom(Project project, List<String> sceneIds, Map<String, Integer> counts) {
        if (project == null) {
            return;
        }
        project.setVehicleCaseCustomSceneIds(sceneIds);
        project.setVehicleCaseCountsCustom(counts);
        changed();
    }

    /** Запоминает, какая область расчёта калькулятора транспорта использовалась
     *  последней для {@code project} — см. {@link Project#getVehicleCaseLastScope()}
     *  за мотивацию (восстановление выбора в комбобоксе при переоткрытии). */
    public void saveVehicleCaseLastScope(Project project, String scopeName) {
        if (project == null) {
            return;
        }
        project.setVehicleCaseLastScope(scopeName);
        changed();
    }

    /** Настройка маски одного грида (размещённого на канвасе экрана) — имя-override,
     *  набор включённых элементов (см. class-javadoc CanvasPlacement/
     *  PixelGridRenderer.GridRenderOptions). Цвет чек-борда сюда не входит (2026-08-13) —
     *  он общий для экрана, см. {@link #setMaskColor}.
     *
     *  <p>2026-09-30 (запрос пользователя: убрать «Растр», добавить «Плашка»/«Разрешение»):
     *  вместо прежнего 9-аргументного метода с позиционными boolean'ами (каждая новая
     *  галочка требовала править все вызовы таблицы) — {@code edit} меняет нужные поля
     *  размещения, а запись отмены одна на всю правку. */
    public void updatePlacementMask(CanvasPlacement pl, java.util.function.Consumer<CanvasPlacement> edit) {
        String label = pl.getName() == null || pl.getName().isBlank() ? pl.getId() : pl.getName();
        pushUndo(UiText.get("sceneMedia", "edit.mask.edit", label));
        edit.accept(pl);
        changed();
    }

    /** Цвет чек-борда маски — ОДИН на экран, применяется во ВСЕХ канвасах, где он
     *  размещён (см. class-javadoc {@link Screen#getBackground()} про историю этого
     *  поля — раньше хранился per-{@link CanvasPlacement}). */
    public void setMaskColor(Screen screen, MaskColorPreset color) {
        pushUndo(UiText.get("sceneMedia", "edit.mask.color", screen.getName()));
        screen.setBackground(color);
        changed();
    }

    /** Собственная пара цветов маски экрана (2026-09-30, запрос пользователя: «своя пара
     *  цветов для маски») — записывает обе и переключает экран на {@link
     *  MaskColorPreset#CUSTOM}. Как и пресет, пара общая для экрана во всех канвасах. Цвета
     *  берутся без альфы. */
    public void setMaskCustomColors(Screen screen, java.awt.Color a, java.awt.Color b) {
        pushUndo(UiText.get("sceneMedia", "edit.mask.colors", screen.getName()));
        screen.setMaskColorA(a.getRGB() & 0xFFFFFF);
        screen.setMaskColorB(b.getRGB() & 0xFFFFFF);
        screen.setBackground(MaskColorPreset.CUSTOM);
        changed();
    }

    /** Включает/выключает экран-«сетку» (маска выше в {@link Screen#getMaskHeightMultiplier()}
     *  раз, запрос пользователя 2026-09-30). Множитель при этом не меняется. */
    public void setMaskMesh(Screen screen, boolean mesh) {
        pushUndo(UiText.get("sceneMedia", "edit.mask.mesh", screen.getName()));
        screen.setMaskMesh(mesh);
        changed();
    }

    /** Множитель высоты маски экрана-сетки (минимум 1; по умолчанию 2). */
    public void setMaskHeightMultiplier(Screen screen, int multiplier) {
        pushUndo(UiText.get("sceneMedia", "edit.mask.height", screen.getName()));
        screen.setMaskHeightMultiplier(multiplier);
        changed();
    }

    /** Цветная метка зоны/площадки (v3.0) — чисто визуальная тонировка заливки экрана
     *  на схеме сцены прерига, см. {@link com.vjstb.ledscheme.model.ScreenTagColor}. */
    public void setScreenTagColor(Screen screen, com.vjstb.ledscheme.model.ScreenTagColor tagColor) {
        pushUndo(modelMessage("undo.screen.label", screen.getName()));
        screen.setTagColor(tagColor);
        changed();
    }

    /** Одноразовая миграция при загрузке проекта (2026-08-13, см. class-javadoc
     *  {@link CanvasPlacement}): раньше цвет чек-борда хранился per-{@link
     *  CanvasPlacement}, теперь общий на {@link Screen}. Не молча обнуляет уже
     *  выбранные пользователем цвета в старых проектах — для каждого экрана без
     *  явно установленного (дефолтного NORMAL) цвета ищет ПЕРВОЕ размещение этого
     *  экрана в любом канвасе любой сцены проекта и переносит его цвет; если экран
     *  нигде не размещён (или его размещения тоже все NORMAL) — остаётся NORMAL,
     *  что и так было дефолтом, реального решения не теряем. Идемпотентно: повторный
     *  вызов на уже смигрированном проекте ничего не меняет (условие "== NORMAL").
     *  Не использует pushUndo/changed() — часть загрузки, не пользовательское
     *  действие, не должно попадать в историю отмены. */
    private void seedScreenMaskColorsFromLegacyPlacements(Project project) {
        for (Scene scene : project.getScenes()) {
            Map<String, Screen> screensById = new HashMap<>();
            for (Screen screen : scene.getScreens()) {
                screensById.put(screen.getId(), screen);
            }
            for (ContentCanvas canvas : scene.getCanvases()) {
                for (CanvasPlacement pl : canvas.getPlacements()) {
                    Screen screen = screensById.get(pl.getScreenId());
                    if (screen == null || screen.getBackground() != MaskColorPreset.NORMAL) {
                        continue; // уже смигрирован/явно оставлен NORMAL, либо экран не найден
                    }
                    MaskColorPreset legacy = pl.getBackground();
                    if (legacy != MaskColorPreset.NORMAL) {
                        screen.setBackground(legacy);
                    }
                }
            }
        }
    }

    /** Настройки подписи имени, общие для ВСЕХ гридов этого канваса (в отличие от
     *  updatePlacementMask — per-грид). */
    public void updateCanvasMaskSettings(ContentCanvas canvas, boolean largeGridNames, Integer textColorRgb,
                                          boolean dropShadow) {
        pushUndo(UiText.get("sceneMedia", "edit.canvas.labels", canvas.getName()));
        canvas.setLargeGridNames(largeGridNames);
        canvas.setTextColorRgb(textColorRgb);
        canvas.setDropShadow(dropShadow);
        changed();
    }

    public void deleteScreen(Screen screen) {
        if (currentScene == null) {
            return;
        }
        pushUndo(UiText.get("stageActions", "screen.delete"), true);
        removeScreenNoNotify(screen);
        pruneEmptyGroups(currentScene);
        changed();
    }

    /** Удаляет сразу несколько экранов текущей сцены одним сохранением/уведомлением
     *  (мультивыбор в дереве навигации — вместо N вызовов {@link #deleteScreen},
     *  каждый из которых писал бы файл и перестраивал UI). */
    public void deleteScreens(List<Screen> screens) {
        if (currentScene == null || screens.isEmpty()) {
            return;
        }
        pushUndo(screens.size() == 1 ? UiText.get("stageActions", "screen.delete") : UiText.get("stageActions", "screen.deleteMany", screens.size()), true);
        for (Screen s : new ArrayList<>(screens)) {
            removeScreenNoNotify(s);
        }
        pruneEmptyGroups(currentScene);
        changed();
    }

    private void removeScreenNoNotify(Screen screen) {
        removeScreenNoNotify(screen, true);
    }

    /** {@code dropPlacements = false} — экран превращается в поверхность с тем же id: размещения на канвасах остаются. */
    private void removeScreenNoNotify(Screen screen, boolean dropPlacements) {
        // Controllers are stored on screens but their routes span the whole scene. Remove
        // their physical port ranges before the owner, without intermediate notifications.
        for (ControllerInstance controller : new ArrayList<>(screen.getControllers())) {
            removeControllerNoNotify(screen, controller.getId());
        }
        currentScene.getScreens().remove(screen);
        currentScene.setFreeStructureAssemblies(currentScene.getFreeStructureAssemblies().stream().filter(a->!screen.getId().equals(a.screenId())).toList());
        // Карты и блоки удалённого экрана пропадают вместе с ним — их звенья уходят из цепочек сцены
        // (отмена структурной правки вернёт и экран, и цепочки: они в снимке).
        ModuleIntegrity.onScreenRemoved(currentScene, screen);
        if (currentScreen == screen) {
            currentScreen = null;
        }
        // узлы схемы, ссылавшиеся на удалённый экран, тоже теряют смысл
        List<String> orphanNodeIds = new ArrayList<>();
        for (SchemaNode n : currentScene.getSchemaNodes()) {
            if (screen.getId().equals(n.getScreenRefId())) {
                orphanNodeIds.add(n.getId());
            }
        }
        currentScene.getSchemaNodes().removeIf(n -> orphanNodeIds.contains(n.getId()));
        currentScene.getSchemaEdges().removeIf(e ->
                orphanNodeIds.contains(e.getFromNodeId()) || orphanNodeIds.contains(e.getToNodeId()));
        if (dropPlacements) {
            removeTargetPlacements(screen.getId());
        }
    }

    // ---- группы экранов (дерево навигации «Сетапа», см. model.ScreenGroup) ----
    //
    // Инвариант: члены группы идут в Scene#getScreens() ПОДРЯД — порядок строк в
    // дереве совпадает с порядком экранов (а значит, и со сквозной нумерацией
    // портов, см. reorderScreens). Операции ниже, которые могут этот инвариант
    // нарушить, вызывают normalizeScreenOrder. Все они (и удаление/дублирование/
    // вставка экранов) отменяемы через СТРУКТУРНЫЙ снимок (см. javadoc UndoEntry):
    // он хранит и порядок экранов, и цепочки сцены с прежними номерами портов,
    // поэтому откат возвращает расключение согласованным с прежним порядком.

    /** Шаблон экрана для дублирования/вставки: только «что за экран» (тип
     *  кабинета и сетка), остальное берётся из параметров по умолчанию сцены. */
    public record ScreenTemplate(String cabinetTypeId, int rows, int cols) {
        public static ScreenTemplate of(Screen s) {
            return new ScreenTemplate(s.getCabinetTypeId(), s.getRows(), s.getCols());
        }
    }

    /** Объединяет экраны в новую группу сцены. Экраны, уже состоявшие в других
     *  группах, переходят в новую (опустевшие группы удаляются). Если выбранные
     *  экраны в списке шли не подряд — группа собирается в позиции первого из них
     *  (см. {@link #normalizeScreenOrder}). */
    public ScreenGroup groupScreens(Scene scene, List<Screen> members, String name) {
        if (scene == null || members.isEmpty()) {
            throw new IllegalArgumentException(modelMessage("screen.groupEmpty"));
        }
        pushUndo(UiText.get("stageActions", "group.screens"), true, scene);
        ScreenGroup group = new ScreenGroup(name);
        scene.getScreenGroups().add(group);
        for (Screen s : members) {
            s.setGroupId(group.getId());
        }
        pruneEmptyGroups(scene);
        normalizeScreenOrder(scene);
        changed();
        return group;
    }

    /** Переносит экраны в конец существующей группы; если у группы задан цвет —
     *  он проставляется экранам как метка. */
    public void addScreensToGroup(Scene scene, List<Screen> screens, ScreenGroup group) {
        if (scene == null || group == null || screens.isEmpty()) {
            return;
        }
        moveScreens(scene, screens, null, group, true);
    }

    /** Выводит экраны из групп (остаются на сцене, метка цвета сохраняется). */
    public void ungroupScreens(Scene scene, List<Screen> screens) {
        if (scene == null) {
            return;
        }
        pushUndo(UiText.get("stageActions", "group.removeScreens"), true, scene);
        for (Screen s : screens) {
            s.setGroupId(null);
        }
        pruneEmptyGroups(scene);
        normalizeScreenOrder(scene);
        changed();
    }

    /** Распускает группы целиком (экраны остаются на сцене). */
    public void dissolveGroups(Scene scene, List<ScreenGroup> groups) {
        if (scene == null) {
            return;
        }
        pushUndo(UiText.get("stageActions", "group.dissolve"), true, scene);
        for (ScreenGroup g : groups) {
            for (Screen s : scene.screensOf(g)) {
                s.setGroupId(null);
            }
        }
        pruneEmptyGroups(scene);
        changed();
    }

    public void renameGroup(ScreenGroup group, String name) {
        pushUndo(UiText.get("stageActions", "group.rename"), true);
        group.setName(name);
        changed();
    }

    /** Цвет группы = цветная метка ВСЕХ её экранов (включая {@code NONE} — снять
     *  метку со всех); экраны, добавленные позже, получают его же. */
    public void setGroupColor(Scene scene, ScreenGroup group, ScreenTagColor color) {
        ScreenTagColor c = color != null ? color : ScreenTagColor.NONE;
        pushUndo(UiText.get("stageActions", "group.color"), true, scene);
        group.setTagColor(c);
        for (Screen s : scene.screensOf(group)) {
            s.setTagColor(c);
        }
        changed();
    }

    /** Сворачивание узла группы в дереве — только сохранение, без уведомления
     *  слушателей (перестраивать дерево незачем: оно уже показывает это состояние). */
    public void setGroupCollapsed(ScreenGroup group, boolean collapsed) {
        if (group.isCollapsed() == collapsed) {
            return;
        }
        group.setCollapsed(collapsed);
        persist();
    }

    /** Создаёт по одному новому экрану на каждый исходный (Ctrl+D): тот же тип
     *  кабинета и сетка, параметры по умолчанию сцены, стандартное имя со
     *  следующим номером; новый экран встаёт в конец той же группы, что и
     *  исходный (или в конец сцены, если исходный вне групп). */
    public List<Screen> duplicateScreens(Scene scene, List<Screen> sources) {
        List<Screen> created = new ArrayList<>();
        if (scene == null) {
            return created;
        }
        List<ScreenTemplate> templates = sources.stream().map(ScreenTemplate::of).toList();
        requireTemplateTypes(templates);
        if (!templates.isEmpty()) {
            pushUndo(UiText.get("stageActions", "screen.duplicate"), true, scene);
        }
        for (Screen src : sources) {
            created.add(addScreenLike(scene, ScreenTemplate.of(src), scene.groupOf(src)));
        }
        if (!created.isEmpty()) {
            changed();
        }
        return created;
    }

    /** Вставка скопированных экранов (Ctrl+V) в группу {@code target} (или на
     *  сцену без группы, если {@code null}) — те же правила, что у {@link
     *  #duplicateScreens}. */
    public List<Screen> pasteScreens(Scene scene, List<ScreenTemplate> templates, ScreenGroup target) {
        List<Screen> created = new ArrayList<>();
        if (scene == null) {
            return created;
        }
        requireTemplateTypes(templates);
        if (!templates.isEmpty()) {
            pushUndo(UiText.get("stageActions", "screen.paste"), true, scene);
        }
        for (ScreenTemplate t : templates) {
            created.add(addScreenLike(scene, t, target));
        }
        if (!created.isEmpty()) {
            changed();
        }
        return created;
    }

    /** Проверка ДО записи снимка отмены и до создания первого экрана — иначе при
     *  ошибке на середине списка часть экранов уже была бы создана. */
    private void requireTemplateTypes(List<ScreenTemplate> templates) {
        for (ScreenTemplate t : templates) {
            if (workspace.cabinetTypeById(t.cabinetTypeId()) == null) {
                throw new IllegalArgumentException(modelMessage("screen.copiedTypeMissing"));
            }
        }
    }

    private Screen addScreenLike(Scene scene, ScreenTemplate t, ScreenGroup target) {
        int n = scene.getScreens().size() + 1;
        while (screenNameTaken(scene, "Экран " + n)) {
            n++;
        }
        ScreenDefaults defaults = scene.getScreenDefaults();
        double[] pos = suggestedNextPosition(scene);
        Screen scr = buildNewScreen(scene, "Экран " + n, t.cabinetTypeId(), t.rows(), t.cols(), pos[0], pos[1],
                defaults != null ? defaults.getMountType() : null);
        if (target != null) {
            scr.setGroupId(target.getId());
            if (target.getTagColor() != ScreenTagColor.NONE) {
                scr.setTagColor(target.getTagColor());
            }
        }
        scene.getScreens().add(indexAfterGroup(scene.getScreens(), target), scr);
        return scr;
    }

    private static boolean screenNameTaken(Scene scene, String name) {
        for (Screen s : scene.getScreens()) {
            if (name.equals(s.getName())) {
                return true;
            }
        }
        return false;
    }

    /** Индекс вставки «в конец группы» (после её последнего члена) либо конец
     *  списка, если группы нет/она пуста. */
    private static int indexAfterGroup(List<Screen> screens, ScreenGroup group) {
        if (group != null) {
            for (int i = screens.size() - 1; i >= 0; i--) {
                if (group.getId().equals(screens.get(i).getGroupId())) {
                    return i + 1;
                }
            }
        }
        return screens.size();
    }

    /** Перенос экранов drag&drop'ом в дереве навигации (и «добавить в группу»).
     *  {@code insertBefore} — экран, ПЕРЕД которым вставить (не из {@code moving});
     *  {@code null} — в конец контейнера: конец группы {@code targetGroup}, если
     *  {@code changeGroup}, иначе конец сцены. {@code changeGroup} — менять ли
     *  принадлежность к группам: {@code true} — экраны переходят в {@code
     *  targetGroup} ({@code null} = вне групп); {@code false} — принадлежность
     *  сохраняется (перетаскивание целых групп). */
    public void moveScreens(Scene scene, List<Screen> moving, Screen insertBefore, ScreenGroup targetGroup,
                            boolean changeGroup) {
        if (scene == null || moving.isEmpty()) {
            return;
        }
        pushUndo(changeGroup && targetGroup != null ? UiText.get("stageActions", "screen.moveGroup") : UiText.get("stageActions", "screen.moveMany"), true, scene);
        List<Screen> ordered = new ArrayList<>();
        for (Screen s : scene.getScreens()) {
            if (moving.contains(s)) {
                ordered.add(s);
            }
        }
        if (changeGroup) {
            for (Screen s : ordered) {
                s.setGroupId(targetGroup != null ? targetGroup.getId() : null);
                if (targetGroup != null && targetGroup.getTagColor() != ScreenTagColor.NONE) {
                    s.setTagColor(targetGroup.getTagColor());
                }
            }
        }
        List<Screen> rest = new ArrayList<>(scene.getScreens());
        rest.removeAll(ordered);
        int at = insertBefore != null && rest.contains(insertBefore) ? rest.indexOf(insertBefore)
                : changeGroup ? indexAfterGroup(rest, targetGroup) : rest.size();
        rest.addAll(at, ordered);
        applyScreenOrder(scene, rest);
        pruneEmptyGroups(scene);
        normalizeScreenOrder(scene);
        changed();
    }

    private void pruneEmptyGroups(Scene scene) {
        // ссылки на несуществующие группы (например, после ручной правки файла)
        for (Screen s : scene.getScreens()) {
            if (s.getGroupId() != null && scene.groupById(s.getGroupId()) == null) {
                s.setGroupId(null);
            }
        }
        scene.getScreenGroups().removeIf(g -> scene.screensOf(g).isEmpty());
    }

    /** Собирает члены каждой группы в непрерывный блок на месте её первого
     *  члена (сохраняя относительный порядок); экраны вне групп остаются как
     *  были. Порядок в дереве == порядок в списке. */
    private void normalizeScreenOrder(Scene scene) {
        List<Screen> newOrder = new ArrayList<>();
        java.util.Set<String> emitted = new java.util.HashSet<>();
        for (Screen s : scene.getScreens()) {
            String gid = s.getGroupId();
            if (gid == null) {
                newOrder.add(s);
            } else if (emitted.add(gid)) {
                for (Screen m : scene.getScreens()) {
                    if (gid.equals(m.getGroupId())) {
                        newOrder.add(m);
                    }
                }
            }
        }
        applyScreenOrder(scene, newOrder);
    }

    /** Ставит новый порядок экранов; если он реально отличается — пересчитывает
     *  сквозные номера портов цепочек (см. {@link #reorderScreens}); отмену
     *  обеспечивает структурный снимок вызывающей операции. */
    private void applyScreenOrder(Scene scene, List<Screen> newOrder) {
        if (newOrder.equals(scene.getScreens())) {
            return;
        }
        List<ControllerInstance> oldOrder = controllersInScene(scene);
        List<Screen> target = new ArrayList<>(newOrder);
        scene.getScreens().clear();
        scene.getScreens().addAll(target);
        remapSignalChainPorts(scene, oldOrder);
    }

    // ---- cabinet edits ----

    // ---- массовые операции над кабинетами текущего экрана (выделение в Сетапе, 2026-11-14); каждая — ОДНА запись отмены ----

    private List<CabinetInstance> cabinetsByIds(Screen screen, java.util.Collection<String> ids) {
        List<CabinetInstance> list = new ArrayList<>();
        for (CabinetInstance c : screen.getCabinets()) {
            if (ids.contains(c.getId())) {
                list.add(c);
            }
        }
        return list;
    }

    /** Прячет («удаляет») или возвращает выбранные кабинеты; спрятанные убираются из цепочек, карт и блоков питания. */
    public int setCabinetsHidden(java.util.Collection<String> ids, boolean hidden) {
        return setCabinetsHidden(ids, hidden, false);
    }

    /** Удаление на холсте подрезает пустую рамку. Явное скрытие сохраняет адресуемые ячейки для восстановления. */
    public int removeCabinets(java.util.Collection<String> ids) {
        return setCabinetsHidden(ids, true, true);
    }

    public void removeOrRestoreCabinet(String id) {
        CabinetInstance c = currentScreen == null ? null : currentScreen.cabinetById(id);
        if (c == null) return;
        if (c.isHidden()) toggleCabinetHidden(id);
        else removeCabinets(List.of(id));
    }

    private int setCabinetsHidden(java.util.Collection<String> ids, boolean hidden, boolean trim) {
        Screen screen = currentScreen;
        if (screen == null) {
            return 0;
        }
        List<CabinetInstance> targets = new ArrayList<>();
        for (CabinetInstance c : cabinetsByIds(screen, ids)) {
            if (c.isHidden() != hidden) {
                targets.add(c);
            }
        }
        if (targets.isEmpty()) {
            return 0;
        }
        pushUndo(hidden ? UiText.get("stageActions", "cabinet.removeMany") : UiText.get("stageActions", "cabinet.addMany"));
        List<String> changedIds = new ArrayList<>();
        for (CabinetInstance c : targets) {
            c.setHidden(hidden);
            changedIds.add(c.getId());
            if (hidden) {
                removeCabinetFromAllChains(c.getId());
            }
        }
        if (hidden) {
            dropModulesFromCardsAndSupplies(screen, changedIds);
            if (trim) ScreenLogic.trimEmptyBorders(screen, typeOf(screen), currentScene);
        }
        resyncPowerSockets(screen);
        resyncSignalSockets(screen);
        changed();
        return targets.size();
    }

    /** Назначает тип кабинета всем выбранным видимым ячейкам (null — тип экрана по умолчанию). */
    public int setCabinetsType(java.util.Collection<String> ids, String cabinetTypeId) {
        Screen screen = currentScreen;
        if (screen == null) {
            return 0;
        }
        if (cabinetTypeId != null && workspace.cabinetTypeById(cabinetTypeId) == null) {
            throw new IllegalArgumentException(modelMessage("library.cabinetTypeMissing"));
        }
        List<CabinetInstance> targets = new ArrayList<>();
        for (CabinetInstance c : cabinetsByIds(screen, ids)) {
            if (!c.isHidden()) {
                targets.add(c);
            }
        }
        if (targets.isEmpty()) {
            return 0;
        }
        pushUndo(UiText.get("stageActions", "cabinet.changeMany"));
        for (CabinetInstance cab : targets) {
            cab.setCabinetTypeId(cabinetTypeId);
            if (cab.getShapeOverride() != null) {
                CabinetType effective = cabinetTypeId != null ? workspace.cabinetTypeById(cabinetTypeId) : typeOf(screen);
                if (effective != null && !effective.getAllowedShapes().contains(cab.getShapeOverride())) {
                    cab.setShapeOverride(null);
                }
            }
        }
        reconcileModules(screen);
        changed();
        return targets.size();
    }

    /** Сдвигает выбранные кабинеты по сетке на {@code (dRow, dCol)}; {@code false} — путь занят видимым кабинетом. */
    public boolean moveCabinets(java.util.Collection<String> ids, int dRow, int dCol) {
        Screen screen = currentScreen;
        if (screen == null) {
            return false;
        }
        Screen probe = screen.copy();
        if (!ScreenLogic.moveCabinets(probe, typeOf(screen), new java.util.HashSet<>(ids), dRow, dCol)) {
            return false;
        }
        pushUndo(UiText.get("stageActions", "cabinet.moveMany"));
        ScreenLogic.moveCabinets(screen, typeOf(screen), new java.util.HashSet<>(ids), dRow, dCol);
        reconcileModules(screen);
        resyncPowerSockets(screen);
        resyncSignalSockets(screen);
        changed();
        return true;
    }

    /** Добавляет кабинеты в произвольные ячейки {@code (ряд, колонка)} текущего экрана (см. {@link
     *  ScreenLogic#addCabinetsAt}); одна запись отмены. Возвращает id добавленных кабинетов. */
    public List<String> addCabinetsAtCells(List<int[]> cells) {
        Screen screen = currentScreen;
        if (screen == null || cells.isEmpty()) {
            return new ArrayList<>();
        }
        ScreenLogic.addCabinetsAt(screen.copy(), typeOf(screen), cells); // проба: исключение не оставляет записи отмены
        pushUndo(UiText.get("stageActions", "cabinet.addMany"));
        List<String> ids = ScreenLogic.addCabinetsAt(screen, typeOf(screen), cells);
        reconcileModules(screen);
        resyncPowerSockets(screen);
        resyncSignalSockets(screen);
        changed();
        return ids;
    }

    /** Сторона, с которой добавляется кабинет рядом с выбранным. */
    public enum CabinetSide {
        LEFT(0, -1), RIGHT(0, 1), TOP(-1, 0), BOTTOM(1, 0);

        public final int dRow;
        public final int dCol;

        CabinetSide(int dRow, int dCol) {
            this.dRow = dRow;
            this.dCol = dCol;
        }
    }

    /** Можно ли добавить кабинет рядом с {@code cabId} с этой стороны: соседняя ячейка вне сетки или скрыта (занятая
     *  видимым кабинетом — нельзя). */
    public boolean canAddCabinetNextTo(Screen screen, String cabId, CabinetSide side) {
        CabinetInstance cab = screen == null ? null : screen.cabinetById(cabId);
        if (cab == null) {
            return false;
        }
        int r = cab.getRowIndex() + side.dRow;
        int c = cab.getColIndex() + side.dCol;
        for (CabinetInstance other : screen.getCabinets()) {
            if (other.getRowIndex() == r && other.getColIndex() == c) {
                return other.isHidden();
            }
        }
        return true; // за границей сетки
    }

    /** Добавляет кабинет рядом с {@code cabId} (см. {@link ScreenLogic#addCabinetAt}); одна запись отмены. Возвращает
     *  добавленный кабинет; {@link ScreenLogic.CabinetAddException} — если добавить нельзя (текст — пользователю). */
    public CabinetInstance addCabinetNextTo(String cabId, CabinetSide side) {
        Screen screen = currentScreen;
        CabinetInstance cab = screen == null ? null : screen.cabinetById(cabId);
        if (cab == null) {
            return null;
        }
        int r = cab.getRowIndex() + side.dRow;
        int c = cab.getColIndex() + side.dCol;
        // сначала проверка без изменений (исключение не должно оставлять запись отмены)
        Screen probe = screen.copy();
        ScreenLogic.addCabinetAt(probe, typeOf(screen), r, c);
        pushUndo(UiText.get("stageActions", "cabinet.add"));
        boolean rebuildStructure = c < 0 && screen.getStructureVerticalFramesPerTower() > 0;
        CabinetInstance added = ScreenLogic.addCabinetAt(screen, typeOf(screen), r, c);
        if (rebuildStructure) {
            regenerateStructure(screen); // сдвиг влево сбросил ячейки башен — собрать заново по новой форме
        }
        reconcileModules(screen);
        resyncPowerSockets(screen);
        resyncSignalSockets(screen);
        changed();
        return added;
    }

    public void toggleCabinetHidden(String cabId) {
        if (currentScreen == null) {
            return;
        }
        CabinetInstance cab = currentScreen.cabinetById(cabId);
        if (cab == null) {
            return;
        }
        pushUndo(UiText.get("stageActions", "cabinet.visibility"));
        boolean nowHidden = !cab.isHidden();
        cab.setHidden(nowHidden);
        if (nowHidden) {
            // Скрытый кабинет физически "убран" — он не должен оставаться прописанным
            // ни в одной уже сохранённой цепочке (иначе она продолжает рисоваться и
            // считаться так, будто кабинет всё ещё на месте, см. баг-репорт: "удалённый"
            // кабинет оставался доступен в цепочках).
            removeCabinetFromAllChains(cabId);
            // Скрытый модуль выпадает из своей карты и своего блока питания; опустевшие карта/блок удаляются
            // вместе со звеньями в цепочках (docs/receiver-cards/PLAN.md, раздел 5).
            dropModulesFromCardsAndSupplies(currentScreen, List.of(cabId));
            resyncPowerSockets(currentScreen);
            resyncSignalSockets(currentScreen);
        }
        changed();
    }

    // ---- модульные экраны: приёмные карты и блоки питания (docs/receiver-cards/PLAN.md, треки B–C) ----
    //      Каждая операция — ОДНА запись отмены (runBatch): снимок текущего экрана вместе с картами, блоками,
    //      автообластями и шаблоном нумерации + снимок цепочек сцены. Повторная протяжка, ничего не менявшая
    //      (EditReport.noop), записи отмены не оставляет. Работают с ТЕКУЩИМ экраном (как остальные правки экрана).

    /** Выполняет правку карт/блоков текущего экрана одной записью отмены; id исчезнувших звеньев убираются из цепочек
     *  сцены. {@code noop}-отчёт и исключение откатывают саму запись отмены (пустое «Отменить» сбивает с толку). */
    private EditReport runModularEdit(String undoLabel, java.util.function.Function<Screen, EditReport> op) {
        if (currentScreen == null || currentScene == null) {
            return EditReport.nothing();
        }
        Screen screen = currentScreen;
        Scene scene = currentScene;
        int depth = undoStack.size();
        EditReport report;
        try {
            report = runBatch(undoLabel, () -> {
                EditReport r = op.apply(screen);
                if (!r.noop() && !r.removedIds().isEmpty()) {
                    ModuleIntegrity.dropFromChains(scene, r.removedIds());
                    resyncPowerSockets(screen);
                    resyncSignalSockets(screen);
                }
                return r;
            });
        } catch (RuntimeException e) {
            if (undoStack.size() > depth) {
                undoStack.pop();
            }
            throw e;
        }
        if (report.noop() && undoStack.size() > depth) {
            undoStack.pop();
        }
        return report;
    }

    /** «Вручную»: одна приёмная карта типа {@code typeId} на модули прямоугольника (правило замены D10). */
    public EditReport assignReceiverCardsManual(com.vjstb.ledscheme.model.GridRect rect, String typeId) {
        return runModularEdit(modelMessage("undo.receiver.assign"),
                s -> ReceiverCardEditor.assignManual(s, workspace, rect, typeId));
    }

    /** «Автоматически»: разбиение прямоугольника на карты {@code w × h} модулей, остаток — меньшими картами. */
    public EditReport assignReceiverCardsAuto(com.vjstb.ledscheme.model.GridRect rect, String typeId, int w, int h) {
        return runModularEdit(modelMessage("undo.receiver.autoAssign"),
                s -> ReceiverCardEditor.assignAuto(s, workspace, rect, typeId, w, h));
    }

    public EditReport removeReceiverCard(String cardId) {
        return runModularEdit(modelMessage("undo.receiver.unassign"), s -> ReceiverCardEditor.remove(s, cardId));
    }

    /** «Место карты…» (D11). */
    public void setReceiverCardPlace(String cardId, String moduleId) {
        runModularEdit(modelMessage("undo.receiver.position"), s -> {
            com.vjstb.ledscheme.model.ReceiverCardInstance card = s.receiverCardById(cardId);
            if (card != null && java.util.Objects.equals(card.getHostModuleId(), moduleId)) {
                return EditReport.nothing();
            }
            ReceiverCardEditor.setHost(s, cardId, moduleId);
            return EditReport.done();
        });
    }

    /** Полный ручной порядок подключения модулей карты (D8); {@code null} — сбросить к шаблону. */
    public void setReceiverCardManualOrder(String cardId, List<String> moduleIds) {
        runModularEdit(modelMessage("undo.receiver.moduleOrder"), s -> {
            ReceiverCardEditor.setManualOrder(s, cardId, moduleIds);
            return EditReport.done();
        });
    }

    /** Один клик режима «Порядок вручную»: модуль получает следующий номер. */
    public void appendReceiverCardManualOrder(String cardId, String moduleId) {
        runModularEdit(modelMessage("undo.receiver.moduleOrder"), s -> {
            ReceiverCardEditor.appendManualOrder(s, cardId, moduleId);
            return EditReport.done();
        });
    }

    /** «Сбросить к шаблону». */
    public void resetReceiverCardOrder(String cardId) {
        runModularEdit(modelMessage("undo.receiver.resetOrder"), s -> {
            ReceiverCardEditor.resetOrder(s, cardId);
            return EditReport.done();
        });
    }

    /** Шаблон нумерации модулей экрана (палитра под холстом + «змейка», D7). */
    public void setModuleNumbering(com.vjstb.ledscheme.model.ModuleNumberingPattern pattern) {
        runModularEdit(modelMessage("undo.screen.numberModules"), s -> {
            if (s.getModuleNumbering().equals(pattern)) {
                return EditReport.nothing();
            }
            ReceiverCardEditor.setPattern(s, pattern);
            return EditReport.done();
        });
    }

    /** «Вручную»: один блок питания типа {@code typeId} на модули прямоугольника (правило замены D18). */
    public EditReport assignPowerSuppliesManual(com.vjstb.ledscheme.model.GridRect rect, String typeId) {
        return runModularEdit(modelMessage("undo.psu.assign"),
                s -> PowerSupplyEditor.assignManual(s, workspace, rect, typeId));
    }

    /** «Автоматически»: область дробится на блоки подобранного размера (D18); итог — в {@link EditReport#autoInfo()}. */
    public EditReport assignPowerSuppliesAuto(com.vjstb.ledscheme.model.GridRect rect, String typeId) {
        return assignPowerSuppliesAuto(rect, typeId, null, null);
    }

    /** С ограничениями размера блока (модулей не больше по горизонтали / вертикали); {@code null} — не задано. */
    public EditReport assignPowerSuppliesAuto(com.vjstb.ledscheme.model.GridRect rect, String typeId,
                                              Integer maxWidth, Integer maxHeight) {
        return runModularEdit(modelMessage("undo.psu.autoAssign"),
                s -> PowerSupplyEditor.assignAuto(s, workspace, rect, typeId, maxWidth, maxHeight));
    }

    public EditReport removePowerSupply(String supplyId) {
        return runModularEdit(modelMessage("undo.psu.unassign"), s -> PowerSupplyEditor.remove(s, supplyId));
    }

    /** «Место блока…» (D20). */
    public void setPowerSupplyPlace(String supplyId, String moduleId) {
        runModularEdit(modelMessage("undo.psu.position"), s -> {
            com.vjstb.ledscheme.model.PowerSupplyInstance supply = s.powerSupplyById(supplyId);
            if (supply != null && java.util.Objects.equals(supply.getHostModuleId(), moduleId)) {
                return EditReport.nothing();
            }
            PowerSupplyEditor.setHost(s, supplyId, moduleId);
            return EditReport.done();
        });
    }

    /** Приводит карты и блоки экрана в согласие с реальными модулями ({@link ModuleIntegrity#reconcile}), звенья
     *  исчезнувших карт/блоков убирает из цепочек сцены. */
    private void reconcileModules(Screen screen) {
        ModuleIntegrity.Lost lost = ModuleIntegrity.reconcile(screen, workspace);
        if (!lost.isEmpty()) {
            ModuleIntegrity.dropFromChains(sceneContaining(screen), lost.all());
        }
    }

    /** Убирает модули из карт и блоков питания экрана, а исчезнувшие при этом звенья — из цепочек сцены. */
    private void dropModulesFromCardsAndSupplies(Screen screen, java.util.Collection<String> moduleIds) {
        ModuleIntegrity.Lost lost = ModuleIntegrity.onModulesLost(screen, moduleIds);
        if (!lost.isEmpty()) {
            ModuleIntegrity.dropFromChains(sceneContaining(screen), lost.all());
        }
    }

    /** Убирает id кабинета из ЛЮБОЙ силовой/сигнальной цепочки сцены, где он встречается
     *  (не только на текущем экране — цепочка может продолжаться на другой); цепочка,
     *  опустевшая после этого, удаляется целиком. */
    private void removeCabinetFromAllChains(String cabId) {
        Scene scene = sceneContaining(currentScreen);
        if (scene == null) {
            return;
        }
        scene.getPowerChains().removeIf(c -> c.getCabinetInstanceIds().remove(cabId)
                && c.getCabinetInstanceIds().isEmpty());
        scene.getSignalChains().removeIf(c -> c.getCabinetInstanceIds().remove(cabId)
                && c.getCabinetInstanceIds().isEmpty());
    }

    /** Назначает конкретной ячейке отдельный тип кабинета (null — вернуть тип экрана по умолчанию). */
    public void setCabinetTypeOverride(String cabId, String cabinetTypeId) {
        if (currentScreen == null) {
            return;
        }
        CabinetInstance cab = currentScreen.cabinetById(cabId);
        if (cab == null) {
            return;
        }
        if (cabinetTypeId != null && workspace.cabinetTypeById(cabinetTypeId) == null) {
            throw new IllegalArgumentException(modelMessage("library.cabinetTypeMissing"));
        }
        pushUndo(UiText.get("stageActions", "cabinet.change"));
        cab.setCabinetTypeId(cabinetTypeId);
        // Ячейка могла перестать быть модулем — тогда она уходит из карты и блока питания.
        reconcileModules(currentScreen);
        // Форма по умолчанию (без ручного переопределения) и так автоматически
        // следует за типом — см. эффективное разрешение формы в ShapeEditorPanel.
        // Но если на этой ячейке РАНЬШЕ вручную выбрали конкретную форму (например
        // "Треугольная"), а новый тип такую форму физически не может иметь — эта
        // форма больше не входит в допустимые, и её нужно сбросить к умолчанию
        // нового типа, а не оставлять невозможную комбинацию висеть (см. Task #79/v1.4).
        if (cab.getShapeOverride() != null) {
            CabinetType effective = cabinetTypeId != null ? workspace.cabinetTypeById(cabinetTypeId) : typeOf(currentScreen);
            if (effective != null && !effective.getAllowedShapes().contains(cab.getShapeOverride())) {
                cab.setShapeOverride(null);
            }
        }
        // Наложение (в т.ч. от нового, более крупного типа) соседей не скрывает —
        // только подсвечивается на холсте, см. updateCabinetOffset.
        changed();
    }

    /** Назначает конкретной ячейке отдельную форму (null — вернуть форму эффективного типа кабинета). */
    public void setCabinetShapeOverride(String cabId, com.vjstb.ledscheme.model.CabinetShape shape) {
        if (currentScreen == null) {
            return;
        }
        CabinetInstance cab = currentScreen.cabinetById(cabId);
        if (cab == null) {
            return;
        }
        pushUndo(UiText.get("stageActions", "cabinet.shape"));
        cab.setShapeOverride(shape);
        changed();
    }

    /** Назначает конкретной ячейке отдельный угол непрямоугольной формы (Task #92/v1.5;
     *  null — вернуть угол эффективного типа кабинета, см. CabinetType.getRotationDeg). */
    public void setCabinetRotationOverride(String cabId, Integer rotationDeg) {
        if (currentScreen == null) {
            return;
        }
        CabinetInstance cab = currentScreen.cabinetById(cabId);
        if (cab == null) {
            return;
        }
        pushUndo(UiText.get("stageActions", "cabinet.rotate"));
        cab.setRotationOverride(rotationDeg);
        changed();
    }

    /** Свободное смещение конкретной ячейки от её сеточной позиции (мм) — Task #7/v1.6:
     *  задаётся перетаскиванием в детальном режиме прерига (SceneCanvasPanel), 0,0 —
     *  сброс на обычную сетку. Коммитится один раз по отпусканию кнопки мыши — во
     *  время самого перетаскивания вызывающий код меняет поля кабинета напрямую для
     *  живого превью (тот же приём, что и у перетаскивания узлов схемы/размещений
     *  канваса), не дёргая этот метод (и pushUndo()) на каждый кадр драга. */
    public void updateCabinetOffset(CabinetInstance cab, double offsetXMm, double offsetYMm) {
        pushUndo(UiText.get("stageActions", "cabinet.move"));
        cab.setOffsetXMm(offsetXMm);
        cab.setOffsetYMm(offsetYMm);
        // Наложение на соседей больше НЕ скрывает их (раньше — autoDisableOverlapping,
        // баг-репорт: случайный сдвиг мышью молча отключал лежащие под кабинетом ячейки).
        // Теперь оно только подсвечивается красным на холсте — см. ScreenLogic
        // .overlappedCabinetIds.
        changed();
    }

    /** Возвращает ВСЕ кабинеты экрана на номинальную сеточную позицию (сбрасывает
     *  {@code offsetXMm}/{@code offsetYMm} каждого в 0, см. {@link #updateCabinetOffset})
     *  ОДНИМ действием — кнопка «Выровнять кабинеты по сетке» рядом с чекбоксом
     *  «Кабинеты по отдельности» в {@code SetupStagePanel} (баг-репорт: случайно
     *  сдвинутый мышью кабинет уводит {@code NovaLctScrWriter.write} в Complex-раскладку
     *  — см. {@link ScreenLogic#isUniformRectangularGrid}, которая считает экран
     *  "неровным" при ЛЮБОМ ненулевом смещении — а вручную попасть перетаскиванием
     *  обратно ровно в 0,0 у каждого кабинета неудобно/ненадёжно). Трогает ТОЛЬКО
     *  позицию — {@code isHidden}/{@code rotationOverride}/переопределение типа
     *  кабинета не сбрасываются (это осознанные пользовательские решения, не
     *  случайность драга, и сами по себе не форсируют Complex — {@code isHidden}
     *  пишется явной blank-записью прямо в Standard, см. {@code
     *  NovaLctScrWriter.writeStandard}/{@code isUniformRectangularGrid} за полной
     *  историей трёх попыток этого же дня). Один {@link #pushUndo()} на всю
     *  операцию, не по кабинету; ничего не делает (и не пишет пустую запись в
     *  undo), если ни у одного кабинета экрана смещения и так не было. */
    public void alignScreenCabinetsToGrid(Screen screen) {
        if (screen == null) {
            return;
        }
        boolean anyOffset = screen.getCabinets().stream()
                .anyMatch(c -> c.getOffsetXMm() != 0 || c.getOffsetYMm() != 0);
        if (!anyOffset) {
            return;
        }
        pushUndo(UiText.get("stageActions", "cabinet.align"));
        for (CabinetInstance cab : screen.getCabinets()) {
            cab.setOffsetXMm(0);
            cab.setOffsetYMm(0);
        }
        changed();
    }

    // ---- chains ----

    public void addPowerChain(int phase, List<String> cabinetIds) {
        if (currentScreen == null || currentScene == null || cabinetIds.isEmpty()) {
            return;
        }
        // Как и сигнальная цепочка, силовая цепочка физически может продолжаться с
        // одного экрана на другой (общий ввод/проходной щит на смежные экраны) —
        // раньше проверка была строго по текущему экрану (validateCabinetIds), из-за
        // чего ЛЮБАЯ попытка завершить цепочку, зашедшую на другой экран, бросала
        // исключение и застревала (ChainInteractionController.finish() не ожидал
        // ошибки от commitHandler) — пользователь физически не мог завершить
        // построение (см. Task #64).
        validateCabinetIdsAcrossScene(cabinetIds, ChainUnits.Mode.POWER);
        pushUndo(UiText.get("stageActions", "power.add"));
        applyPhaseToLinks(cabinetIds, phase);
        // Цепочка хранится на уровне СЦЕНЫ, а не конкретного экрана (см. Task #78,
        // независимый менеджер цепочек) — раньше привязка к "текущему на момент
        // завершения" экрану была источником повторяющихся багов: экран, где
        // цепочка физически НАЧИНАЛАСЬ, но не был активен при завершении, не видел
        // её вовсе (список цепочек, поиск по порту, отрисовка) — а теперь она
        // принадлежит сцене целиком, и каждый экран сам решает, какую её часть
        // рисовать, по факту наличия своих кабинетов в списке.
        currentScene.getPowerChains().add(new PowerChain(phase, cabinetIds));
        resyncPowerSockets(currentScreen);
        changed();
    }

    /** Фаза хранится на самих ячейках (статистика экрана по фазам, подписи, экспорт читают {@code
     *  CabinetInstance#getPhase}), поэтому для звена-блока питания фаза ставится на все его модули — иначе
     *  «L1: N каб.» в статистике и фазы модулей в экспорте остались бы пустыми (трек D, D22/D25). */
    private void applyPhaseToLinks(List<String> linkIds, int phase) {
        for (String id : linkIds) {
            for (CabinetInstance cab : ChainLinks.cabinetsOf(currentScene, id)) {
                cab.setPhase(phase);
            }
        }
    }

    /** Имя авто-карты сигнальных вводов узла-экрана (см. resyncSignalSockets) —
     *  отделена от карт, которые инженер добавляет вручную через «Комплектация
     *  карт…», чтобы не путать одно с другим при редактировании. */
    private static final String AUTO_SIGNAL_CARD_NAME = "Вводы сигнала";
    /** Тип разъёма для авто-добавленного сигнального гнезда — типовой Ethernet-вход
     *  большинства LED-контроллеров (см. Task #43); модель не хранит фактический тип
     *  кабеля по порту, поэтому при другом типе (например, оптика) инженер поправит
     *  гнездо вручную через «Комплектация карт…» этого узла. */
    private static final String DEFAULT_SIGNAL_SOCKET_TYPE = "Ethernet";

    private List<SchemaNode> schemaNodesForScreen(Scene scene, SchemaMode mode, String screenId) {
        List<SchemaNode> result = new ArrayList<>();
        if (scene == null) {
            return result;
        }
        for (SchemaNode n : scene.getSchemaNodes()) {
            if (n.getMode() == mode && n.getType() == SchemaNodeType.SCREEN && screenId.equals(n.getScreenRefId())) {
                result.add(n);
            }
        }
        return result;
    }

    /** Пересчитывает АВТО-гнёзда питания (см. {@link CardPort#isAutoTracked()}) блока
     *  экрана в общей схеме заново, по факту ТЕКУЩИХ силовых цепочек, касающихся
     *  этого экрана — сгруппированных по типу разъёма кабинетов каждой цепочки.
     *  Полная пересборка, а не наращивание счётчика: пересоздание цепочки (удалить
     *  и провести заново) не должно плодить гнёзда безлимитно (см. баг-репорт), а
     *  добавление схемного блока для УЖЕ расключённого экрана должно сразу увидеть
     *  его фактические гнёзда, а не только будущие изменения (тоже баг-репорт).
     *  Вручную добавленные гнёзда (autoTracked=false) не трогаются. */
    private void resyncPowerSockets(Screen screen) {
        Scene scene = sceneContaining(screen);
        if (scene == null) {
            return;
        }
        java.util.Map<String, Integer> countsByType = new java.util.LinkedHashMap<>();
        for (PowerChain c : powerChainsTouchingScreen(screen)) {
            if (c.getCabinetInstanceIds().isEmpty()) {
                continue;
            }
            String firstId = c.getCabinetInstanceIds().get(0);
            CabinetInstance first = cabinetInScene(scene, firstId);
            Screen ownerScreen = screenOfCabinet(scene, firstId);
            if (first == null || ownerScreen == null) {
                continue;
            }
            CabinetType effective = ScreenLogic.effectiveType(first, typeOf(ownerScreen), workspace);
            if (effective == null) {
                continue;
            }
            countsByType.merge(effective.getPowerConnectorType().getLabel(), 1, Integer::sum);
        }
        for (SchemaNode n : schemaNodesForScreen(scene, SchemaMode.POWER, screen.getId())) {
            applyAutoTrackedCounts(n.getPowerConnectors(), countsByType);
            autoFitNodeToPorts(n);
        }
    }

    /** Как {@link #resyncPowerSockets}, но для сигнальных гнёзд узла-экрана — считает
     *  число цепочек сигнала (обычных и резервных — каждая физическая линия), все
     *  одного типового разъёма ({@link #DEFAULT_SIGNAL_SOCKET_TYPE}), хранит их в
     *  отдельной авто-карте getCards() (см. {@link #AUTO_SIGNAL_CARD_NAME}), т.к. у
     *  экрана нет отдельного списка "разъёмов сигнала" (в отличие от питания). */
    private void resyncSignalSockets(Screen screen) {
        Scene scene = sceneContaining(screen);
        if (scene == null) {
            return;
        }
        int count = 0;
        for (SignalChain c : signalChainsTouchingScreen(screen)) {
            if (!c.getCabinetInstanceIds().isEmpty()) {
                count++;
            }
        }
        java.util.Map<String, Integer> countsByType = count > 0
                ? java.util.Map.of(DEFAULT_SIGNAL_SOCKET_TYPE, count) : java.util.Map.of();
        for (SchemaNode n : schemaNodesForScreen(scene, SchemaMode.SIGNAL, screen.getId())) {
            SchemaCard card = null;
            for (SchemaCard c : n.getCards()) {
                if (AUTO_SIGNAL_CARD_NAME.equals(c.getName())) {
                    card = c;
                    break;
                }
            }
            if (card == null) {
                if (count == 0) {
                    continue;
                }
                card = new SchemaCard(AUTO_SIGNAL_CARD_NAME, new ArrayList<>());
                n.getCards().add(card);
            }
            applyAutoTrackedCounts(card.getPorts(), countsByType);
        }
    }

    /** Приводит АВТО-гнёзда (см. {@link CardPort#isAutoTracked()}) списка разъёмов
     *  в точное соответствие с targetCountsByType (тип → количество, IN): убирает
     *  авто-гнёзда типов, которых больше нет, обновляет count у оставшихся, добавляет
     *  недостающие. Вручную добавленные гнёзда (autoTracked=false) не трогаются —
     *  поэтому это безопасно вызывать многократно (полная пересборка, не сложение). */
    private void applyAutoTrackedCounts(List<CardPort> connectors, java.util.Map<String, Integer> targetCountsByType) {
        connectors.removeIf(p -> p.isAutoTracked() && p.getDirection() == PortDirection.IN
                && !targetCountsByType.containsKey(p.getConnectorType()));
        for (var entry : targetCountsByType.entrySet()) {
            CardPort existing = null;
            for (CardPort p : connectors) {
                if (p.isAutoTracked() && p.getDirection() == PortDirection.IN && entry.getKey().equals(p.getConnectorType())) {
                    existing = p;
                    break;
                }
            }
            if (existing != null) {
                existing.setCount(entry.getValue());
            } else {
                CardPort p = new CardPort(entry.getKey(), PortDirection.IN, entry.getValue());
                p.setAutoTracked(true);
                connectors.add(p);
            }
        }
    }

    /** Ячейка звена цепочки: сам кабинет либо «место» карты/блока (трек D — звено может быть картой или блоком). */
    private CabinetInstance cabinetInScene(Scene scene, String id) {
        return ChainLinks.place(scene, id);
    }

    /** Экран, которому принадлежит звено цепочки (кабинет, карта или блок). */
    private Screen screenOfCabinet(Scene scene, String id) {
        return ChainLinks.screenOf(scene, id);
    }

    public void addSignalChain(Integer port, boolean backup, List<String> cabinetIds) {
        if (currentScreen == null || currentScene == null || cabinetIds.isEmpty()) {
            return;
        }
        // Проверка здесь, а не только в UI-колбэке (SignalStagePanel.onPortSelected) —
        // защита от любого другого пути вызова (сейчас или в будущем), а не только
        // от клика по кнопке порта. Зарезервированный порт (порт-уровневый резерв
        // ЛИБО весь контроллер отдан под резерв) не может получить собственную
        // цепочку — резервный порт физически подключён к тому же прогону кабеля,
        // что и основной, просто с противоположного конца (см. SchemeRenderer
        // .signalChainEndLabel, chainEndpointSocketCabinetIds) — отдельная проводка
        // не нужна и была бы противоречивой.
        if (port != null && isPortReservedAsBackup(currentScreen, port)) {
            throw new IllegalStateException(UiText.get("stageActions", "port.reserved", port));
        }
        // Сигнальная цепочка (в отличие от питания) физически может продолжаться с
        // одного экрана на другой (общий даунлинк на смежные экраны) — поэтому
        // кабинет ищется по ВСЕЙ сцене, а не только на текущем экране.
        validateCabinetIdsAcrossScene(cabinetIds, ChainUnits.Mode.SIGNAL);
        pushUndo(UiText.get("stageActions", "signal.add"));
        // Если для порта уже есть цепочка-заглушка (создана setSignalBackupPortLink
        // только чтобы было куда сохранить резервный порт, кабинетов ещё нет) —
        // заполняем именно её, а не добавляем вторую запись того же порта: резерв
        // и реальная прокладка — один и тот же порт, а не два разных.
        SignalChain existing = port != null ? signalChainByPortInScene(currentScene, port, backup) : null;
        SignalChain chain;
        if (existing != null && existing.getCabinetInstanceIds().isEmpty()) {
            existing.setCabinetInstanceIds(new ArrayList<>(cabinetIds));
            chain = existing;
        } else {
            chain = new SignalChain(port, backup, cabinetIds);
            currentScene.getSignalChains().add(chain);
        }
        // Баг-репорт: "если контроллер назначается бекапным для другого, то порты
        // основного все еще не знают, что порты бекапного контроллера становятся их
        // бекапными" — если у контроллера ЭТОГО порта есть {@code
        // ControllerInstance#getBackupControllerId()} (см. setControllerBackupLink),
        // проставляем backupPortNumber сразу при создании/заполнении цепочки, а не
        // только когда пользователь явно вызовет setSignalBackupPortLink вручную.
        if (!backup && port != null) {
            applyAutoBackupPort(currentScene, chain, port);
        }
        resyncSignalSockets(currentScreen);
        changed();
    }

    /** Если контроллер порта {@code port} целиком отдан под резерв другого (см.
     *  {@link #setControllerBackupLink}), проставляет цепочке {@code chain}
     *  {@code backupPortNumber} на СООТВЕТСТВУЮЩИЙ порт резервного контроллера (тот
     *  же локальный индекс порта, просто на другом контроллере) — иначе рендер схемы
     *  ({@link com.vjstb.ledscheme.ui.SchemeRenderer#signalChainEndLabel},
     *  {@link #chainEndpointSocketCabinetIds}) не знает, куда физически заведён
     *  резерв: {@code backupPortNumber} остаётся {@code null}, и резервная проводка
     *  просто не рисуется, хотя контроллер-резерв уже назначен. Ничего не делает,
     *  если у контроллера порта нет резервного контроллера — тогда действует только
     *  ручной порт-уровневый резерв ({@link #setSignalBackupPortLink}), эта
     *  автоматика ему не мешает. */
    private void applyControllerLevelBackupPort(Scene scene, SignalChain chain, int port) {
        ControllerInstance owner = controllerForPortInScene(scene, port);
        if (owner == null || owner.getBackupControllerId() == null) {
            return;
        }
        ControllerInstance backupCi = controllerById(scene, owner.getBackupControllerId());
        if (backupCi == null) {
            return;
        }
        int backupPort = portOffsetOf(scene, backupCi) + (port - portOffsetOf(scene, owner));
        chain.setBackupPortNumber(backupPort);
    }

    /** Пробует автоматически проставить {@code backupPortNumber} новой/дозаполняемой
     *  цепочке порта {@code port} — сначала по резерву ВСЕГО контроллера ({@link
     *  #applyControllerLevelBackupPort}, {@link #setControllerBackupLink}), если его
     *  нет — по резерву ОТДЕЛЬНОЙ КАРТЫ ({@link #applyCardLevelBackupPort}, {@link
     *  #setCardBackupLink}). Оба уровня взаимоисключающие для одного порта: если у
     *  контроллера порта есть {@code backupControllerId}, ВСЕ его карты (и порты)
     *  уже резервируются целиком, отдельная связка на карту для него бессмысленна
     *  (собственную цепочку такой порт вообще не может получить, см. {@link
     *  #isPortReservedAsBackup}, так что до этого метода дело не дойдёт). */
    private void applyAutoBackupPort(Scene scene, SignalChain chain, int port) {
        ControllerInstance owner = controllerForPortInScene(scene, port);
        if (owner != null && owner.getBackupControllerId() != null) {
            applyControllerLevelBackupPort(scene, chain, port);
        } else {
            applyCardLevelBackupPort(scene, chain, port);
        }
    }

    /** Как {@link #applyControllerLevelBackupPort}, но резерв назначен не всему
     *  контроллеру порта {@code port}, а только ОДНОЙ ЕГО КАРТЕ (пулу Ethernet-
     *  портов, см. {@link ControllerInstance#getCardBackupLinks()}) — резервный порт
     *  ищется тем же ЛОКАЛЬНЫМ номером внутри резервной карты, что и {@code port}
     *  внутри своей (см. {@link #setCardBackupLink}). Ничего не делает, если у карты
     *  этого порта резервной связки нет. */
    private void applyCardLevelBackupPort(Scene scene, SignalChain chain, int port) {
        ControllerInstance owner = controllerForPortInScene(scene, port);
        if (owner == null) {
            return;
        }
        int controllerLocal = port - portOffsetOf(scene, owner);
        int[] pool = owner.ethernetPoolLocalPort(controllerLocal);
        if (pool == null) {
            return;
        }
        ControllerInstance.CardBackupLink link = owner.getCardBackupLinks().get(pool[0]);
        if (link == null) {
            return;
        }
        ControllerInstance backupCi = controllerById(scene, link.getControllerId());
        if (backupCi == null) {
            return;
        }
        int backupControllerLocal = backupCi.globalPortFor(link.getPoolIndex(), pool[1]);
        chain.setBackupPortNumber(portOffsetOf(scene, backupCi) + backupControllerLocal);
    }

    /**
     * Назначает/снимает для КАРТЫ {@code mainPoolIdx} контроллера {@code mainId}
     * резервную карту {@code backupPoolIdx} контроллера {@code backupId}, которая
     * подхватывает сигнал именно этой карты при отказе — резерв на уровне ОДНОЙ
     * карты, а не всего контроллера (см. {@link #setControllerBackupLink}), нужен
     * контроллерам с несколькими независимыми выходными картами (например, Novastar
     * H2 — 2 карты), которые резервируют их по отдельности, а не разом. Оба
     * контроллера ищутся по всей СЦЕНЕ экрана, не только по нему самому.
     * {@code backupId == null} снимает связку (тогда {@code backupPoolIdx}
     * игнорируется).
     */
    public void setCardBackupLink(Screen screen, String mainId, int mainPoolIdx, String backupId, Integer backupPoolIdx) {
        Scene scene = sceneContaining(screen);
        ControllerInstance main = controllerById(scene, mainId);
        if (main == null) {
            throw new IllegalArgumentException(UiText.get("stageActions", "backup.noPrimary"));
        }
        if (mainPoolIdx < 0 || mainPoolIdx >= main.ethernetPoolCount()) {
            throw new IllegalArgumentException(UiText.get("stageActions", "backup.noPrimaryCard"));
        }
        int mainPoolPorts = main.ethernetPortCountInPool(mainPoolIdx);
        ControllerInstance.CardBackupLink oldLink = main.getCardBackupLinks().get(mainPoolIdx);

        ControllerInstance backup = null;
        if (backupId != null) {
            if (backupPoolIdx == null) {
                throw new IllegalArgumentException(UiText.get("stageActions", "backup.selectCard"));
            }
            if (backupId.equals(mainId) && backupPoolIdx == mainPoolIdx) {
                throw new IllegalArgumentException(UiText.get("stageActions", "backup.sameCard"));
            }
            backup = controllerById(scene, backupId);
            if (backup == null) {
                throw new IllegalArgumentException(UiText.get("stageActions", "backup.missingController"));
            }
            if (backupPoolIdx < 0 || backupPoolIdx >= backup.ethernetPoolCount()) {
                throw new IllegalArgumentException(UiText.get("stageActions", "backup.missingCard"));
            }
            if (isCardReservedAsBackup(scene, backupId, backupPoolIdx)) {
                throw new IllegalArgumentException(UiText.get("stageActions", "backup.inUse"));
            }
            int backupPoolPorts = backup.ethernetPortCountInPool(backupPoolIdx);
            if (backupPoolPorts < mainPoolPorts) {
                throw new IllegalArgumentException(UiText.get("stageActions", "backup.tooFewPorts"));
            }
            int backupOffset = portOffsetOf(scene, backup);
            for (int local = 1; local <= mainPoolPorts; local++) {
                int backupPort = backupOffset + backup.globalPortFor(backupPoolIdx, local);
                for (SignalChain c : scene.getSignalChains()) {
                    if (c.getPortNumber() != null && c.getPortNumber() == backupPort
                            && !c.getCabinetInstanceIds().isEmpty()) {
                        throw new IllegalArgumentException(UiText.get("stageActions", "backup.cardHasChain", backupPort));
                    }
                }
            }
        }

        pushUndo(modelMessage("undo.signal.cardBackup"));
        if (backupId != null) {
            main.getCardBackupLinks().put(mainPoolIdx, new ControllerInstance.CardBackupLink(backupId, backupPoolIdx));
        } else {
            main.getCardBackupLinks().remove(mainPoolIdx);
        }

        int mainOffset = portOffsetOf(scene, main);
        ControllerInstance oldBackup = oldLink != null ? controllerById(scene, oldLink.getControllerId()) : null;
        int oldBackupOffset = oldBackup != null ? portOffsetOf(scene, oldBackup) : 0;
        for (int local = 1; local <= mainPoolPorts; local++) {
            int p = mainOffset + main.globalPortFor(mainPoolIdx, local);
            for (SignalChain c : scene.getSignalChains()) {
                if (c.isBackup() || c.getPortNumber() == null || c.getPortNumber() != p) {
                    continue;
                }
                if (backupId != null) {
                    applyCardLevelBackupPort(scene, c, p);
                } else if (oldBackup != null && c.getBackupPortNumber() != null) {
                    int bp = c.getBackupPortNumber();
                    int oldBackupPort = oldBackupOffset + oldBackup.globalPortFor(oldLink.getPoolIndex(), local);
                    if (bp == oldBackupPort) {
                        c.setBackupPortNumber(null);
                    }
                }
            }
        }
        changed();
    }

    /** true, если карта {@code poolIdx} контроллера {@code controllerId} уже назначена
     *  чьей-то резервной картой (см. {@link #setCardBackupLink}) — такая карта целиком
     *  отдана под подхват сигнала другой и не должна получать собственную независимую
     *  прописку портов (аналог {@link #isControllerReservedAsBackup}, но на уровне
     *  карты, а не всего контроллера). */
    public boolean isCardReservedAsBackup(Scene scene, String controllerId, int poolIdx) {
        for (ControllerInstance ci : controllersInScene(scene)) {
            for (ControllerInstance.CardBackupLink link : ci.getCardBackupLinks().values()) {
                if (link != null && controllerId.equals(link.getControllerId()) && link.getPoolIndex() == poolIdx) {
                    return true;
                }
            }
        }
        return false;
    }

    /** true — карта (пул Ethernet-портов) этого порта целиком отдана под резерв
     *  другой карты сцены (см. {@link #setCardBackupLink}) — тогда каждый её порт
     *  дублирует соответствующий порт основной карты один в один. Часть общей
     *  проверки {@link #isPortReservedAsBackup}. */
    public boolean isCardLevelBackupPort(Screen screen, int port) {
        Scene scene = sceneContaining(screen);
        ControllerInstance owner = controllerForPortInScene(scene, port);
        if (owner == null) {
            return false;
        }
        int controllerLocal = port - portOffsetOf(scene, owner);
        int[] pool = owner.ethernetPoolLocalPort(controllerLocal);
        return pool != null && isCardReservedAsBackup(scene, owner.getId(), pool[0]);
    }

    public void deletePowerChain(String chainId) {
        if (currentScene == null) {
            return;
        }
        PowerChain chain = currentScene.getPowerChains().stream()
                .filter(c -> c.getId().equals(chainId)).findFirst().orElse(null);
        pushUndo(UiText.get("stageActions", "power.remove"));
        currentScene.getPowerChains().removeIf(c -> c.getId().equals(chainId));
        if (chain != null) {
            resyncPowerSocketsForScreensOf(currentScene, chain.getCabinetInstanceIds());
        }
        changed();
    }

    public void deleteSignalChain(String chainId) {
        if (currentScene == null) {
            return;
        }
        SignalChain chain = currentScene.getSignalChains().stream()
                .filter(c -> c.getId().equals(chainId)).findFirst().orElse(null);
        pushUndo(UiText.get("stageActions", "signal.remove"));
        currentScene.getSignalChains().removeIf(c -> c.getId().equals(chainId));
        if (chain != null) {
            resyncSignalSocketsForScreensOf(currentScene, chain.getCabinetInstanceIds());
        }
        changed();
    }

    /** Обновляет список кабинетов УЖЕ существующей цепочки питания по её id (Task
     *  #11/v1.6) — в отличие от {@link #addPowerChain} не создаёт новую запись, а
     *  значит сохраняются id/цвет/подтверждение перегрузки уже существующей
     *  цепочки (см. Task #4). Используется при возобновлении редактирования из
     *  списка цепочек (см. ChainInteractionController.resumeEditing). Резинк гнёзд
     *  затрагивает экраны и старого, и нового маршрута — старый мог остаться
     *  без единого кабинета этой цепочки (гнездо нужно убрать), новый — получить
     *  цепочку впервые (гнездо нужно добавить). */
    public void updatePowerChain(String chainId, List<String> cabinetIds) {
        if (currentScene == null || cabinetIds == null || cabinetIds.isEmpty()) {
            return;
        }
        PowerChain chain = currentScene.getPowerChains().stream()
                .filter(c -> c.getId().equals(chainId)).findFirst().orElse(null);
        if (chain == null) {
            return;
        }
        validateCabinetIdsAcrossScene(cabinetIds, ChainUnits.Mode.POWER);
        pushUndo(UiText.get("stageActions", "power.edit"));
        List<String> oldIds = new ArrayList<>(chain.getCabinetInstanceIds());
        applyPhaseToLinks(cabinetIds, chain.getPhase());
        chain.setCabinetInstanceIds(new ArrayList<>(cabinetIds));
        java.util.LinkedHashSet<String> touched = new java.util.LinkedHashSet<>(oldIds);
        touched.addAll(cabinetIds);
        resyncPowerSocketsForScreensOf(currentScene, new ArrayList<>(touched));
        changed();
    }

    /** То же для сигнала (см. {@link #updatePowerChain}) — порт/бэкап-флаг
     *  остаются прежними, меняется только маршрут кабинетов. */
    public void updateSignalChain(String chainId, List<String> cabinetIds) {
        if (currentScene == null || cabinetIds == null || cabinetIds.isEmpty()) {
            return;
        }
        SignalChain chain = currentScene.getSignalChains().stream()
                .filter(c -> c.getId().equals(chainId)).findFirst().orElse(null);
        if (chain == null) {
            return;
        }
        validateCabinetIdsAcrossScene(cabinetIds, ChainUnits.Mode.SIGNAL);
        pushUndo(UiText.get("stageActions", "signal.edit"));
        List<String> oldIds = new ArrayList<>(chain.getCabinetInstanceIds());
        chain.setCabinetInstanceIds(new ArrayList<>(cabinetIds));
        java.util.LinkedHashSet<String> touched = new java.util.LinkedHashSet<>(oldIds);
        touched.addAll(cabinetIds);
        resyncSignalSocketsForScreensOf(currentScene, new ArrayList<>(touched));
        changed();
    }

    /** Пересчитывает авто-гнёзда питания всех экранов, которых касаются эти кабинеты
     *  (цепочка может затрагивать несколько экранов сразу, см. Task #64/#68). */
    private void resyncPowerSocketsForScreensOf(Scene scene, List<String> cabinetIds) {
        java.util.Set<Screen> screens = new java.util.LinkedHashSet<>();
        for (String id : cabinetIds) {
            Screen s = screenOfCabinet(scene, id);
            if (s != null) {
                screens.add(s);
            }
        }
        for (Screen s : screens) {
            resyncPowerSockets(s);
        }
    }

    /** Как {@link #resyncPowerSocketsForScreensOf}, но для сигнала. */
    private void resyncSignalSocketsForScreensOf(Scene scene, List<String> cabinetIds) {
        java.util.Set<Screen> screens = new java.util.LinkedHashSet<>();
        for (String id : cabinetIds) {
            Screen s = screenOfCabinet(scene, id);
            if (s != null) {
                screens.add(s);
            }
        }
        for (Screen s : screens) {
            resyncSignalSockets(s);
        }
    }

    /** Разрывает цепочку питания в указанном месте (между кабинетами linkIndex и
     *  linkIndex+1), не удаляя всю цепочку — вместо неё остаются одна или две
     *  цепочки по обе стороны разрыва (та же фаза). */
    public void splitPowerChainLink(String chainId, int linkIndex) {
        if (currentScene == null) {
            return;
        }
        PowerChain chain = currentScene.getPowerChains().stream()
                .filter(c -> c.getId().equals(chainId)).findFirst().orElse(null);
        if (chain == null) {
            return;
        }
        List<String> ids = chain.getCabinetInstanceIds();
        if (linkIndex < 0 || linkIndex >= ids.size() - 1) {
            return;
        }
        List<String> first = new ArrayList<>(ids.subList(0, linkIndex + 1));
        List<String> second = new ArrayList<>(ids.subList(linkIndex + 1, ids.size()));
        pushUndo(UiText.get("stageActions", "power.split"));
        currentScene.getPowerChains().removeIf(c -> c.getId().equals(chainId));
        if (!first.isEmpty()) {
            currentScene.getPowerChains().add(new PowerChain(chain.getPhase(), first));
        }
        if (!second.isEmpty()) {
            currentScene.getPowerChains().add(new PowerChain(chain.getPhase(), second));
        }
        resyncPowerSocketsForScreensOf(currentScene, ids);
        changed();
    }

    /** То же для цепочки сигнала (см. {@link #splitPowerChainLink}) — порт/бэкап
     *  сохраняются на обеих половинах. */
    public void splitSignalChainLink(String chainId, int linkIndex) {
        if (currentScene == null) {
            return;
        }
        SignalChain chain = currentScene.getSignalChains().stream()
                .filter(c -> c.getId().equals(chainId)).findFirst().orElse(null);
        if (chain == null) {
            return;
        }
        List<String> ids = chain.getCabinetInstanceIds();
        if (linkIndex < 0 || linkIndex >= ids.size() - 1) {
            return;
        }
        List<String> first = new ArrayList<>(ids.subList(0, linkIndex + 1));
        List<String> second = new ArrayList<>(ids.subList(linkIndex + 1, ids.size()));
        pushUndo(UiText.get("stageActions", "signal.split"));
        currentScene.getSignalChains().removeIf(c -> c.getId().equals(chainId));
        if (chain.getRoutedPort() != null || chain.getBackupRoutedPort() != null) {
            // Cutting a route retains each physical input on its original end. A second
            // disconnected half must not silently acquire a clone of the Ethernet output.
            SignalChain start = new SignalChain(chain.getPortNumber(), chain.isBackup(), first);
            start.setRoutedPort(chain.getRoutedPort()); start.setColor(chain.getColor());
            SignalChain end = new SignalChain(null, chain.isBackup(), second);
            end.setBackupPortNumber(chain.getBackupPortNumber());
            end.setBackupRoutedPort(chain.getBackupRoutedPort()); end.setColor(chain.getColor());
            currentScene.getSignalChains().add(start); currentScene.getSignalChains().add(end);
            resyncSignalSocketsForScreensOf(currentScene, ids); changed(); return;
        }
        if (!first.isEmpty()) {
            currentScene.getSignalChains().add(new SignalChain(chain.getPortNumber(), chain.isBackup(), first));
        }
        if (!second.isEmpty()) {
            currentScene.getSignalChains().add(new SignalChain(chain.getPortNumber(), chain.isBackup(), second));
        }
        resyncSignalSocketsForScreensOf(currentScene, ids);
        changed();
    }

    /**
     * Назначает/снимает для порта {@code port} резервный порт {@code backupPort}
     * (другой номер порта, который подхватит сигнал при отказе основного).
     * Если у порта ещё нет основной цепочки — создаётся пустая (только с портом),
     * чтобы было куда сохранить ссылку.
     */
    public void setSignalBackupPortLink(int port, Integer backupPort) {
        if (currentScreen == null || currentScene == null) {
            return;
        }
        if (backupPort != null && backupPort == port) {
            throw new IllegalArgumentException(UiText.get("stageActions", "backup.samePort"));
        }
        if (backupPort != null) {
            SignalChain backupMain = signalChainByPortInScene(currentScene, backupPort, false);
            if (backupMain != null && !backupMain.getCabinetInstanceIds().isEmpty()) {
                throw new IllegalArgumentException(UiText.get("stageActions", "backup.portHasChain", backupPort));
            }
        }
        pushUndo(UiText.get("stageActions", "backup.edit"));
        SignalChain main = signalChainByPortInScene(currentScene, port, false);
        if (main == null) {
            main = new SignalChain(port, false, List.of());
            currentScene.getSignalChains().add(main);
        }
        main.setBackupPortNumber(backupPort);
        main.setBackupRoutedPort(null);
        changed();
    }

    /** Как {@link Screen#signalChainByPort} раньше — но по ВСЕЙ сцене экрана, а не
     *  только по его собственному списку (цепочки теперь хранятся на сцене, см.
     *  Task #78). Публичная версия — для UI (порт-пикер, диалог резерва), которому
     *  нужен поиск по конкретному экрану, а не по currentScene напрямую. */
    public SignalChain signalChainByPort(Screen screen, int port, boolean backup) {
        return signalChainByPortInScene(sceneContaining(screen), port, backup);
    }

    private SignalChain signalChainByPortInScene(Scene scene, int port, boolean backup) {
        if (scene == null) {
            return null;
        }
        for (SignalChain c : scene.getSignalChains()) {
            if (c.getPortNumber() != null && c.getPortNumber() == port && c.isBackup() == backup) {
                return c;
            }
        }
        return null;
    }

    /** true, если этот порт уже назначен чьим-то резервным (backupPortNumber другого
     *  порта), либо весь его контроллер отдан под резерв другого контроллера сцены
     *  (см. {@link #isControllerLevelBackupPort}) — в обоих случаях порт не может
     *  получить собственную цепочку (см. {@link #addSignalChain}). */
    public boolean isPortReservedAsBackup(Screen screen, int port) {
        Scene scene = sceneContaining(screen);
        if (scene != null) {
            for (SignalChain c : scene.getSignalChains()) {
                if (c.getBackupPortNumber() != null && c.getBackupPortNumber() == port) {
                    return true;
                }
            }
        }
        return isControllerLevelBackupPort(screen, port) || isCardLevelBackupPort(screen, port);
    }

    /** true — весь контроллер этого порта целиком отдан под резерв другого
     *  контроллера сцены (см. {@link #setControllerBackupLink}) — тогда каждый его
     *  порт дублирует соответствующий порт основного контроллера один в один.
     *  Часть общей проверки {@link #isPortReservedAsBackup} (которая также
     *  учитывает порт-уровневый резерв, {@link #setSignalBackupPortLink}). */
    public boolean isControllerLevelBackupPort(Screen screen, int port) {
        ControllerInstance owner = controllerForPort(screen, port);
        return owner != null && isControllerReservedAsBackup(screen, owner.getId());
    }

    /** Число активных резервных связок портов сцены этого экрана (для учёта в общей
     *  схеме сигнала — на каждую нужна отдельная витая пара между основным и
     *  резервным портом). */
    public int backupPortLinkCount(Screen screen) {
        Scene scene = sceneContaining(screen);
        if (scene == null) {
            return 0;
        }
        int n = 0;
        for (SignalChain c : scene.getSignalChains()) {
            if (c.getBackupPortNumber() != null) {
                n++;
            }
        }
        return n;
    }

    /** Id кабинетов этого экрана, которые считаются «гнёздами подключения» на общей
     *  схеме РЕЖИМА {@code mode} (см. {@link com.vjstb.ledscheme.settings.UserProfile#isChainEndpointSocketsEnabled(SchemaMode)})
     *  — для {@link SchemaMode#POWER}: вводной (первый в {@code cabinetInstanceIds})
     *  кабинет каждой силовой цепочки сцены; для {@link SchemaMode#SIGNAL}: вводной
     *  кабинет основной цепочки, плюс, если у неё задан резервный порт, вводной
     *  кабинет цепочки этого резервного порта. Режимы НЕ смешиваются — общая схема
     *  питания не должна показывать гнёзда сигнальных цепочек и наоборот (баг-репорт:
     *  на схеме питания рядом с настоящим вводным кабинетом появлялось лишнее гнездо
     *  от сигнальной цепочки на том же экране). Цепочки, которые сами являются
     *  чьим-то назначенным резервом, отдельно не считаются — их вводной кабинет уже
     *  добавлен вместе с "хозяйской" цепочкой. Отфильтровано только кабинетами
     *  {@code screen} (цепочка может физически уходить на другой экран сцены — гнездо
     *  тогда рисуется там, где кабинет реально стоит). */
    public Set<String> chainEndpointSocketCabinetIds(SchemaMode mode, Screen screen) {
        Scene scene = sceneContaining(screen);
        if (scene == null) {
            return Set.of();
        }
        Set<String> ownIds = ownLinkIds(screen);
        Set<String> result = new LinkedHashSet<>();
        if (mode == SchemaMode.POWER) {
            for (PowerChain c : scene.getPowerChains()) {
                List<String> ids = c.getCabinetInstanceIds();
                if (!ids.isEmpty() && ownIds.contains(ids.get(0))) {
                    result.add(ids.get(0));
                }
            }
        } else {
            // Резерв здесь НЕ отдельная цепочка — это тот же физический прогон,
            // просто резервный кабель заходит с ПРОТИВОПОЛОЖНОГО конца (см.
            // SchemeRenderer.signalChainEndLabel: последний кабинет цепочки с
            // заданным backupPortNumber подписывается номером РЕЗЕРВНОГО порта —
            // существующая, уже отрисовываемая конвенция, без отдельных данных под
            // ней). Поэтому гнездо резерва — это ПОСЛЕДНИЙ кабинет ТОЙ ЖЕ цепочки,
            // а не первый кабинет какой-то отдельно расключённой цепочки резервного
            // порта (такой цепочки в модели вообще не существует и заводить её не
            // нужно — резервный порт остаётся чисто логической меткой, как и был).
            for (SignalChain c : scene.getSignalChains()) {
                List<String> ids = c.getCabinetInstanceIds();
                if (ids.isEmpty()) {
                    continue;
                }
                if (ownIds.contains(ids.get(0))) {
                    result.add(ids.get(0));
                }
                if (c.getBackupPortNumber() != null || c.getBackupRoutedPort() != null) {
                    String lastId = ids.get(ids.size() - 1);
                    if (ownIds.contains(lastId)) {
                        result.add(lastId);
                    }
                }
            }
        }
        return result;
    }

    /** Предзаполнение общей схемы РЕЖИМА {@code mode} (см.
     *  {@link com.vjstb.ledscheme.settings.UserProfile#isSignalSchemaAutoPopulateEnabled()}/
     *  {@link com.vjstb.ledscheme.settings.UserProfile#isPowerSchemaAutoPopulateEnabled()}) —
     *  вызывается UI при переходе с расключения экрана на общую схему: добавляет
     *  узлы уже расключенных экранов (хоть один кабинет занят цепочкой этого режима)
     *  и, для {@link SchemaMode#SIGNAL}, использованных контроллеров сцены (чей порт
     *  реально прописан хотя бы одной цепочкой — основным или резервным). Не трогает
     *  узлы, уже присутствующие в схеме (сравнение по {@code screenRefId}/
     *  {@code controllerInstanceRefId}) — повторный вызов не создаёт дублей.
     *  {@code autoConnectSockets} — вызывающая сторона (UI) передаёт true, только
     *  если у пользователя включены ОБА нужных переключателя (socketWiringEnabled и
     *  chainEndpointSocketsEnabled): сама модель не имеет доступа к настройкам
     *  профиля. Для {@link SchemaMode#SIGNAL} — проводит связи от гнёзд вводных/
     *  резервных кабинетов к соответствующей группе портов узла-контроллера, которому
     *  прописана эта цепочка (см. {@link #autoConnectChainEndpoint}). У питания нет
     *  понятия контроллера (см. {@link PowerChain}) — для {@link SchemaMode#POWER}
     *  вместо этого вводные кабинеты распределяются по свободным разъёмам уже
     *  существующих на схеме узлов типа {@link SchemaNodeType#DISTRO} (щиты/проходные),
     *  максимально заполняя каждый по очереди (см.
     *  {@link #autoConnectPowerChainEndpoints}) — новые такие узлы НЕ создаются.
     *  <p>Автосоединение проводится ТОЛЬКО для узлов-экранов, которых не было в схеме
     *  ДО этого вызова (см. {@code freshlyAddedScreenIds} ниже) — то есть ровно один
     *  раз, в момент первого появления блока экрана на общей схеме. Для уже
     *  присутствовавших узлов новые связи не проводятся, даже если у них появился
     *  новый непрописанный порт/кабинет: инженер мог сознательно разорвать
     *  автосвязь и оставить порт свободным — молчаливое автозаполнение на каждый
     *  последующий переход стёрло бы это решение (баг-репорт). */
    /** <p>Несколько схем на сцену (запрос 2026-09-30, решение пользователя D2):
     *  автозаполнение работает ТОЛЬКО с ПЕРВЫМ листом режима, независимо от того,
     *  какой лист сейчас открыт — и поиск уже присутствующих узлов (дедупликация),
     *  и добавление узлов/связей, и подбор щитов под автосвязь питания. Остальные
     *  листы пользователь рисует сам. Первый лист подставляется в добавления через
     *  {@link #schemaSheetOverrideId} на время вызова. */
    public void autoPopulateSchema(SchemaMode mode, boolean autoConnectSockets) {
        if (currentScene == null) {
            return;
        }
        SchemaSheet first = SchemaSheetMigration.firstSheet(currentScene, mode);
        String previousOverride = schemaSheetOverrideId;
        schemaSheetOverrideId = first.getId();
        try {
            autoPopulateSheet(mode, autoConnectSockets, first.getId());
        } finally {
            schemaSheetOverrideId = previousOverride;
        }
    }

    private void autoPopulateSheet(SchemaMode mode, boolean autoConnectSockets, String sheetId) {
        List<SchemaNode> nodes = new ArrayList<>();
        for (SchemaNode n : schemaNodesOfSheet(currentScene, sheetId)) {
            if (n.getMode() == mode) {
                nodes.add(n);
            }
        }
        Map<String, SchemaNode> screenNodesByScreenId = new java.util.LinkedHashMap<>();
        Map<String, SchemaNode> controllerNodesByInstanceId = new java.util.LinkedHashMap<>();
        for (SchemaNode n : nodes) {
            if (n.getType() == SchemaNodeType.SCREEN && n.getScreenRefId() != null) {
                screenNodesByScreenId.put(n.getScreenRefId(), n);
            } else if (n.getType() == SchemaNodeType.CONTROLLER && n.getControllerInstanceRefId() != null) {
                controllerNodesByInstanceId.put(n.getControllerInstanceRefId(), n);
            }
        }

        Set<String> freshlyAddedScreenIds = new HashSet<>();
        for (Screen scr : currentScene.getScreens()) {
            if (screenNodesByScreenId.containsKey(scr.getId()) || !isScreenWiredFor(mode, scr)) {
                continue;
            }
            int count = nodes.size();
            SchemaNode node = addSchemaNode(mode, SchemaNodeType.SCREEN, scr.getName(),
                    40 + (count % 6) * 170, 40 + (count / 6) * 130, scr.getId());
            // Дефолтный размер узла (175×56) слишком мал для читаемой миниатюры
            // расключения (см. schemaScreensAsWiringDiagram) — вручную добавленный
            // узел пользователь обычно сразу растягивает мышью сам, а автозаполнение
            // должно давать сразу читаемый результат без этого шага.
            autoFitScreenNode(node, scr);
            nodes.add(node);
            screenNodesByScreenId.put(scr.getId(), node);
            freshlyAddedScreenIds.add(scr.getId());
        }

        if (mode == SchemaMode.POWER) {
            if (autoConnectSockets) {
                autoConnectPowerChainEndpoints(screenNodesByScreenId, freshlyAddedScreenIds, sheetId);
            }
            return;
        }
        for (ControllerInstance ci : controllersInScene(currentScene)) {
            if (controllerNodesByInstanceId.containsKey(ci.getId()) || !isControllerUsedForSignal(ci)) {
                continue;
            }
            int count = nodes.size();
            SchemaNode node = addSchemaNodeForController(ci, 40 + (count % 6) * 170, 260 + (count / 6) * 160);
            nodes.add(node);
            controllerNodesByInstanceId.put(ci.getId(), node);
        }

        if (!autoConnectSockets) {
            return;
        }
        for (SignalChain c : currentScene.getSignalChains()) {
            List<String> ids = c.getCabinetInstanceIds();
            if (ids.isEmpty()) {
                continue;
            }
            if (c.getPortNumber() != null) {
                autoConnectChainEndpoint(screenNodesByScreenId, controllerNodesByInstanceId, freshlyAddedScreenIds,
                        ids.get(0), c.getPortNumber());
            }
            if (c.getBackupPortNumber() != null) {
                autoConnectChainEndpoint(screenNodesByScreenId, controllerNodesByInstanceId, freshlyAddedScreenIds,
                        ids.get(ids.size() - 1), c.getBackupPortNumber());
            }
        }
    }

    /** id всех возможных звеньев цепочек экрана: кабинеты, а на модульном экране ещё и карты с блоками питания. */
    private static Set<String> ownLinkIds(Screen screen) {
        Set<String> ids = new HashSet<>();
        for (CabinetInstance ci : screen.getCabinets()) {
            ids.add(ci.getId());
        }
        for (var card : screen.getReceiverCards()) {
            ids.add(card.getId());
        }
        for (var supply : screen.getPowerSupplies()) {
            ids.add(supply.getId());
        }
        return ids;
    }

    /** true — хотя бы один кабинет экрана {@code scr} занят цепочкой режима {@code mode}. */
    private boolean isScreenWiredFor(SchemaMode mode, Screen scr) {
        Set<String> ownIds = ownLinkIds(scr);
        if (mode == SchemaMode.POWER) {
            for (PowerChain c : currentScene.getPowerChains()) {
                for (String id : c.getCabinetInstanceIds()) {
                    if (ownIds.contains(id)) {
                        return true;
                    }
                }
            }
        } else {
            for (SignalChain c : currentScene.getSignalChains()) {
                for (String id : c.getCabinetInstanceIds()) {
                    if (ownIds.contains(id)) {
                        return true;
                    }
                }
            }
        }
        return false;
    }

    /** true — контроллеру {@code ci} реально прописана хотя бы одна цепочка сцены
     *  (как основной ИЛИ как резервный порт) — «использованный» контроллер для
     *  {@link #autoPopulateSchema}, в отличие от просто добавленного в сцену. */
    private boolean isControllerUsedForSignal(ControllerInstance ci) {
        for (SignalChain c : currentScene.getSignalChains()) {
            if (c.getCabinetInstanceIds().isEmpty()) {
                continue;
            }
            if (c.getPortNumber() != null && controllerForPortInScene(currentScene, c.getPortNumber()) == ci) {
                return true;
            }
            if (c.getBackupPortNumber() != null
                    && controllerForPortInScene(currentScene, c.getBackupPortNumber()) == ci) {
                return true;
            }
        }
        return false;
    }

    /** Строит узел общей схемы (тип CONTROLLER), зеркалящий РЕАЛЬНУЮ (уже
     *  замороженную на экземпляре при добавлении на экран — см. class-javadoc
     *  {@link ControllerInstance}) комплектацию карт контроллера {@code ci} — карты
     *  копируются со свежими id (см. {@link #duplicateCardWithFreshIds}), чтобы
     *  группы портов этого узла не путались с группами портов другого узла того же
     *  типа. Простой (немодульный, без карт) контроллер получает ОДНУ синтетическую
     *  выходную группу по {@link ControllerInstance#getPortCount()} — иначе узлу
     *  было бы вовсе некуда подвести связь (см. {@link #cardPortGroupForLocalPort},
     *  зеркальный случай). {@link SchemaNode#getControllerInstanceRefId()} хранит
     *  ссылку на исходный экземпляр — по ней {@link #autoPopulateSchema} находит
     *  узел повторно (не создаёт дублей) и {@link #autoConnectChainEndpoint} —
     *  узел-цель для связи. */
    private SchemaNode addSchemaNodeForController(ControllerInstance ci, double x, double y) {
        String label = ci.getLabel() != null && !ci.getLabel().isEmpty() ? ci.getLabel() : "Контроллер";
        SchemaNode node = new SchemaNode(SchemaMode.SIGNAL, SchemaNodeType.CONTROLLER, label, x, y, null);
        node.setSheetId(targetSchemaSheetId(SchemaMode.SIGNAL));
        node.setControllerInstanceRefId(ci.getId());
        mirrorControllerCardsOntoNode(node, ci, label);
        currentScene.getSchemaNodes().add(node);
        autoFitNodeToPorts(node);
        changed();
        return node;
    }

    /** Заменяет карты {@code node} копией (свежие id, см. {@link
     *  #duplicateCardWithFreshIds}) РЕАЛЬНОЙ (уже замороженной, см. class-javadoc
     *  {@link ControllerInstance}) комплектации {@code ci} — общая точка для
     *  {@link #addSchemaNodeForController} (автозаполнение) и {@link
     *  #linkSchemaNodeToController} (ручная привязка блока к контроллеру) — оба
     *  случая должны показывать одну и ту же реальную раскладку карт, не только id
     *  ссылку. Простой (немодульный, без карт) контроллер получает ОДНУ
     *  синтетическую выходную группу по {@link ControllerInstance#getPortCount()} —
     *  иначе узлу было бы вовсе некуда подвести связь (см. {@link
     *  #cardPortGroupForLocalPort}, зеркальный случай). */
    private void mirrorControllerCardsOntoNode(SchemaNode node, ControllerInstance ci, String fallbackCardName) {
        List<CardPort> oldPorts = new ArrayList<>();
        for (SchemaCard c : node.getCards()) {
            oldPorts.addAll(c.getPorts());
        }
        node.getCards().clear();
        if (!ci.getCards().isEmpty()) {
            for (SchemaCard c : ci.getCards()) {
                node.getCards().add(duplicateCardWithFreshIds(c));
            }
        } else if (ci.getPortCount() > 0) {
            SchemaCard synthetic = new SchemaCard(fallbackCardName, new ArrayList<>());
            synthetic.getPorts().add(new CardPort("Ethernet", PortDirection.OUT, ci.getPortCount()));
            node.getCards().add(synthetic);
        }
        keepPortIdsAcrossRebuild(node, oldPorts);
    }

    /** После пересборки карт блока (привязка к контроллеру) связи, проведённые ДО неё, больше не ломаются (баг-репорт
     *  2026-11-15: «сначала вставил контроллеры и нарисовал связи, потом связал их с контроллерами в расключении — связи
     *  сломались»): новые гнёзда получали свежие id, и связи указывали в пустоту. Теперь k-е гнездо старого блока с тем же
     *  разъёмом и направлением отдаёт свой id k-му новому (затем — повторный проход по одному разъёму без учёта
     *  направления); связи на гнёзда, которым пары не нашлось (такого разъёма у реального контроллера нет), переходят на
     *  сам блок (без привязки к гнезду) вместо висящего id. */
    private void keepPortIdsAcrossRebuild(SchemaNode node, List<CardPort> oldPorts) {
        if (oldPorts.isEmpty()) {
            return;
        }
        List<CardPort> fresh = new ArrayList<>();
        for (SchemaCard c : node.getCards()) {
            fresh.addAll(c.getPorts());
        }
        java.util.Set<CardPort> usedFresh = java.util.Collections.newSetFromMap(new java.util.IdentityHashMap<>());
        java.util.Set<CardPort> matchedOld = java.util.Collections.newSetFromMap(new java.util.IdentityHashMap<>());
        for (int pass = 0; pass < 2; pass++) {
            for (CardPort old : oldPorts) {
                if (matchedOld.contains(old)) {
                    continue;
                }
                for (CardPort np : fresh) {
                    if (usedFresh.contains(np)) {
                        continue;
                    }
                    boolean sameType = java.util.Objects.equals(
                            old.getConnectorType() == null ? "" : old.getConnectorType().trim().toLowerCase(java.util.Locale.ROOT),
                            np.getConnectorType() == null ? "" : np.getConnectorType().trim().toLowerCase(java.util.Locale.ROOT));
                    if (sameType && (pass == 1 || old.getDirection() == np.getDirection())) {
                        np.setId(old.getId());
                        usedFresh.add(np);
                        matchedOld.add(old);
                        break;
                    }
                }
            }
        }
        java.util.Set<String> lost = new java.util.HashSet<>();
        for (CardPort old : oldPorts) {
            if (!matchedOld.contains(old)) {
                lost.add(old.getId());
            }
        }
        if (lost.isEmpty()) {
            return;
        }
        for (SchemaEdge e : schemaEdgesInSheetOf(node)) {
            if (node.getId().equals(e.getFromNodeId()) && e.getFromPortId() != null && lost.contains(e.getFromPortId())) {
                e.setFromPortId(null);
            }
            if (node.getId().equals(e.getToNodeId()) && e.getToPortId() != null && lost.contains(e.getToPortId())) {
                e.setToPortId(null);
            }
        }
    }

    /** Проводит связь от гнезда кабинета {@code cabinetId} (узел-экран, которому он
     *  принадлежит, ищется по факту через {@link #screenOfCabinet}) к группе портов
     *  узла-контроллера, которому прописан {@code globalPort} — молча ничего не
     *  делает, если экран НЕ входит в {@code freshlyAddedScreenIds} (см.
     *  {@link #autoPopulateSchema} — автосоединение только при первом появлении
     *  блока экрана), соответствующие узлы ещё не добавлены в схему, порт вне карт
     *  контроллера (fiber/неизвестный тип) или такая же связь уже существует. */
    private void autoConnectChainEndpoint(Map<String, SchemaNode> screenNodesByScreenId,
                                           Map<String, SchemaNode> controllerNodesByInstanceId,
                                           Set<String> freshlyAddedScreenIds,
                                           String cabinetId, int globalPort) {
        Screen owner = screenOfCabinet(currentScene, cabinetId);
        if (owner == null || !freshlyAddedScreenIds.contains(owner.getId())) {
            return;
        }
        SchemaNode screenNode = screenNodesByScreenId.get(owner.getId());
        ControllerInstance ci = controllerForPortInScene(currentScene, globalPort);
        if (screenNode == null || ci == null) {
            return;
        }
        SchemaNode controllerNode = controllerNodesByInstanceId.get(ci.getId());
        if (controllerNode == null) {
            return;
        }
        int localPort = globalPort - portOffsetOf(currentScene, ci);
        int[] group = cardPortGroupForLocalPort(ci, localPort);
        if (group == null || group[0] >= controllerNode.getCards().size()) {
            return;
        }
        List<CardPort> mirroredPorts = controllerNode.getCards().get(group[0]).getPorts();
        if (group[1] >= mirroredPorts.size()) {
            return;
        }
        String toPortId = mirroredPorts.get(group[1]).getId();
        // только связи листа узла-контроллера: у дубликата листа те же id гнёзд
        // (duplicateSchemaSheet), связь на другом листе дублем не считается
        for (SchemaEdge e : schemaEdgesInSheetOf(controllerNode)) {
            if (e.getMode() != SchemaMode.SIGNAL) {
                continue;
            }
            boolean sameForward = cabinetId.equals(e.getFromCabinetInstanceId()) && toPortId.equals(e.getToPortId());
            boolean sameReverse = cabinetId.equals(e.getToCabinetInstanceId()) && toPortId.equals(e.getFromPortId());
            if (sameForward || sameReverse) {
                return;
            }
        }
        addSchemaEdge(SchemaMode.SIGNAL, screenNode.getId(), null, cabinetId, controllerNode.getId(), toPortId,
                null, null);
    }

    /** Распределяет вводные кабинеты силовых цепочек СВЕЖЕДОБАВЛЕННЫХ узлов-экранов
     *  (см. {@code freshlyAddedScreenIds}, {@link #autoPopulateSchema} — автосвязь
     *  только при первом появлении блока экрана) по свободным разъёмам уже
     *  существующих на схеме узлов типа {@link SchemaNodeType#DISTRO} (щиты/проходные).
     *  Узлы перебираются в порядке их добавления на схему (см.
     *  {@code currentScene.getSchemaNodes()}): узел заполняется МАКСИМАЛЬНО, прежде
     *  чем перейти к следующему (см. {@link #autoConnectPowerCabinetToDistro}) — не
     *  равномерно "размазывается" по всем сразу. Кабинетам, которым не хватило
     *  свободных разъёмов ни на одном узле (щитов на схеме ещё нет или их ёмкость
     *  исчерпана), связь не проводится — новые узлы «Распределение» автоматически
     *  НЕ создаются, инженер размещает их сам. */
    private void autoConnectPowerChainEndpoints(Map<String, SchemaNode> screenNodesByScreenId,
                                                 Set<String> freshlyAddedScreenIds, String sheetId) {
        List<SchemaNode> distroNodes = new ArrayList<>();
        // щиты — только того же (первого, D2) листа: связь не может уйти на другой лист
        for (SchemaNode n : schemaNodesOfSheet(currentScene, sheetId)) {
            if (n.getMode() == SchemaMode.POWER && n.getType() == SchemaNodeType.DISTRO) {
                distroNodes.add(n);
            }
        }
        if (distroNodes.isEmpty()) {
            return;
        }
        for (PowerChain c : currentScene.getPowerChains()) {
            List<String> ids = c.getCabinetInstanceIds();
            if (ids.isEmpty()) {
                continue;
            }
            autoConnectPowerCabinetToDistro(screenNodesByScreenId, freshlyAddedScreenIds, distroNodes, ids.get(0),
                    sheetId);
        }
    }

    /** Проводит связь от гнезда кабинета {@code cabinetId} к СВОБОДНОМУ разъёму
     *  ОСНОВНОЙ группы (см. {@link #dominantOutputConnectorType}) среди
     *  {@code distroNodes} (по порядку, см. {@link #autoConnectPowerChainEndpoints}) —
     *  молча ничего не делает, если экран НЕ входит в {@code freshlyAddedScreenIds},
     *  узел-экран ещё не добавлен в схему, у кабинета уже есть связь силовой схемы
     *  или свободных разъёмов основной группы не осталось нигде. Разъёмы ДРУГОГО
     *  типа/номинала на том же узле (например, одиночный запасной транзитный CEE 32A
     *  рядом с основным банком 6×CEE 16A) сознательно пропускаются целиком — не
     *  годятся кабинету экрана физически, в приоритете аналогичный разъём на
     *  СЛЕДУЮЩЕЙ проходной, а не случайный несовместимый разъём на этой же
     *  (баг-репорт). */
    private void autoConnectPowerCabinetToDistro(Map<String, SchemaNode> screenNodesByScreenId,
                                                  Set<String> freshlyAddedScreenIds,
                                                  List<SchemaNode> distroNodes, String cabinetId,
                                                  String sheetId) {
        Screen owner = screenOfCabinet(currentScene, cabinetId);
        if (owner == null || !freshlyAddedScreenIds.contains(owner.getId())) {
            return;
        }
        SchemaNode screenNode = screenNodesByScreenId.get(owner.getId());
        if (screenNode == null) {
            return;
        }
        List<SchemaEdge> sheetEdges = schemaEdgesOfSheet(currentScene, sheetId);
        for (SchemaEdge e : sheetEdges) {
            if (e.getMode() == SchemaMode.POWER
                    && (cabinetId.equals(e.getFromCabinetInstanceId()) || cabinetId.equals(e.getToCabinetInstanceId()))) {
                return;
            }
        }
        for (SchemaNode distro : distroNodes) {
            String dominantType = dominantOutputConnectorType(distro);
            if (dominantType == null) {
                continue;
            }
            for (CardPort p : distro.getPowerConnectors()) {
                if (p.getDirection() == PortDirection.IN || !dominantType.equals(p.getConnectorType())) {
                    continue;
                }
                if (countPowerEdgesForPort(sheetEdges, p.getId()) < p.getCount()) {
                    addSchemaEdge(SchemaMode.POWER, screenNode.getId(), null, cabinetId, distro.getId(), p.getId(),
                            null, null);
                    return;
                }
            }
        }
    }

    /** Тип разъёма ОСНОВНОЙ группы узла — тот, у которого наибольшая ёмкость
     *  ({@code count}) среди ВЫХОДНЫХ разъёмов узла (при равенстве — первый по
     *  порядку); null — у узла вообще нет выходных разъёмов. Реальная проходная —
     *  это в первую очередь банк из N одинаковых розеток (например, 6×CEE 16A),
     *  а не единственный запасной разъём другого номинала/типа для транзита —
     *  см. {@link #autoConnectPowerCabinetToDistro}. */
    private String dominantOutputConnectorType(SchemaNode distro) {
        CardPort best = null;
        for (CardPort p : distro.getPowerConnectors()) {
            if (p.getDirection() == PortDirection.IN) {
                continue;
            }
            if (best == null || p.getCount() > best.getCount()) {
                best = p;
            }
        }
        return best != null ? best.getConnectorType() : null;
    }

    /** Число связей силовой схемы (в любом направлении), уже ссылающихся на разъём
     *  {@code portId} — используется для проверки остатка ёмкости группы разъёмов
     *  (см. {@link CardPort#getCount()}). {@code edges} — связи ОДНОГО листа (2026-09-30:
     *  у дубликата листа те же id гнёзд, см. {@link #duplicateSchemaSheet}). */
    private int countPowerEdgesForPort(List<SchemaEdge> edges, String portId) {
        int used = 0;
        for (SchemaEdge e : edges) {
            if (e.getMode() == SchemaMode.POWER
                    && (portId.equals(e.getFromPortId()) || portId.equals(e.getToPortId()))) {
                used++;
            }
        }
        return used;
    }

    /** Локальный (в пределах контроллера, 1-based, только среди ВЫХОДНЫХ портов — та
     *  же нумерация, что и {@link ControllerInstance#isEffectivePortEthernet}) № порта →
     *  координаты (индекс карты, индекс группы разъёмов внутри неё) в
     *  {@link ControllerInstance#getCards()} — нужны, чтобы найти СООТВЕТСТВУЮЩУЮ группу
     *  портов в узле общей схемы, зеркалящем этот контроллер (см.
     *  {@link #addSchemaNodeForController}, копирует карты в том же порядке; для
     *  контроллера без карт зеркалит единственную синтетическую группу — индекс
     *  {0,0} всегда, если порт в пределах portCount). null — порт входной или вне
     *  диапазона. */
    private int[] cardPortGroupForLocalPort(ControllerInstance t, int controllerLocalPort1Based) {
        if (t.getCards().isEmpty()) {
            return controllerLocalPort1Based >= 1 && controllerLocalPort1Based <= t.getPortCount()
                    ? new int[]{0, 0} : null;
        }
        int seen = 0;
        for (int ci = 0; ci < t.getCards().size(); ci++) {
            List<CardPort> ports = t.getCards().get(ci).getPorts();
            for (int pi = 0; pi < ports.size(); pi++) {
                CardPort p = ports.get(pi);
                if (p.getDirection() == PortDirection.IN) {
                    continue;
                }
                int groupStart = seen + 1;
                int groupEnd = seen + p.getCount();
                if (controllerLocalPort1Based >= groupStart && controllerLocalPort1Based <= groupEnd) {
                    return new int[]{ci, pi};
                }
                seen = groupEnd;
            }
        }
        return null;
    }

    public void updateSignalPortCount(Screen screen, int count) {
        if (count < 1) {
            throw new IllegalArgumentException(modelMessage("signal.minPorts"));
        }
        pushUndo(UiText.get("stageActions", "screen.ports"));
        screen.setSignalPortCount(count);
        changed();
    }

    /** Очищает цепочки ТЕКУЩЕГО режима, которые физически затрагивают текущий
     *  экран (кнопка «Очистить цепочки…» — сформулирована как «на этом экране»).
     *  Цепочки теперь общие для сцены (см. Task #78), поэтому "весь список
     *  очистить" больше не то же самое, что "на этом экране" — фильтруем по
     *  касанию кабинетов текущего экрана, а не берём список целиком. Кросс-
     *  экранная цепочка, затрагивающая и другой экран, тоже удалится целиком —
     *  как и раньше, когда она физически "жила" на одном экране. */
    public void clearChainsOfMode(com.vjstb.ledscheme.model.CanvasKind kind) {
        if (currentScreen == null || currentScene == null) {
            return;
        }
        pushUndo(UiText.get("stageActions", "chain.clear"));
        if (kind == com.vjstb.ledscheme.model.CanvasKind.POWER) {
            currentScene.getPowerChains().removeIf(c ->
                    ChainLinks.touches(currentScreen, c.getCabinetInstanceIds()));
        } else {
            currentScene.getSignalChains().removeIf(c ->
                    ChainLinks.touches(currentScreen, c.getCabinetInstanceIds()));
        }
        changed();
    }

    /** И силовая, и сигнальная цепочка могут физически продолжаться с одного экрана
     *  сцены на другой — кабинет ищется по всей сцене, а не только по текущему экрану. */
    private void validateCabinetIdsAcrossScene(List<String> ids, ChainUnits.Mode linkMode) {
        for (String id : ids) {
            if (cabinetInScene(id) == null) {
                throw new IllegalArgumentException(modelMessage("cabinet.missingFromScene"));
            }
            // Трек D: на модульном экране звено — карта (сигнал) или блок (питание), а не сам модуль (D26);
            // карта в цепочке питания и блок в цепочке сигнала так же бессмысленны.
            Screen owner = ChainLinks.screenOf(currentScene, id);
            if (owner != null && owner.cabinetById(id) != null
                    && ChainLinks.isModule(owner, workspace, id)) {
                throw new IllegalArgumentException(linkMode == ChainUnits.Mode.SIGNAL
                        ? modelMessage("chain.useReceiver")
                        : modelMessage("chain.usePsu"));
            }
            if (owner != null && (linkMode == ChainUnits.Mode.SIGNAL
                    ? owner.powerSupplyById(id) != null : owner.receiverCardById(id) != null)) {
                throw new IllegalArgumentException(linkMode == ChainUnits.Mode.SIGNAL
                        ? modelMessage("chain.psuInSignal")
                        : modelMessage("chain.receiverInPower"));
            }
        }
    }

    private CabinetInstance cabinetInScene(String id) {
        return cabinetInScene(currentScene, id);
    }

    /** true, если этот кабинет (на любом экране текущей сцены) уже используется
     *  какой-либо сигнальной цепочкой — в т.ч. цепочкой, которая физически
     *  продолжается сюда с ДРУГОГО экрана. Цепочки хранятся на уровне сцены (см.
     *  Task #78), поэтому это просто прямая проверка одного списка, а не обход
     *  всех экранов сцены, как было раньше. */
    public boolean isCabinetWiredForSignal(String cabinetId) {
        if (currentScene == null) {
            return false;
        }
        // Трек D: id может быть и картой, и ячейкой-модулем — модуль занят, если занята его карта.
        String card = null;
        for (Screen s : currentScene.getScreens()) {
            card = ChainLinks.unitContaining(s, cabinetId, ChainUnits.Mode.SIGNAL);
            if (card != null) {
                break;
            }
        }
        for (SignalChain c : currentScene.getSignalChains()) {
            if (c.getCabinetInstanceIds().contains(cabinetId)
                    || (card != null && c.getCabinetInstanceIds().contains(card))) {
                return true;
            }
        }
        return false;
    }

    /** Как {@link #isCabinetWiredForSignal}, но для силовой цепочки (модуль занят, если занят его блок). */
    public boolean isCabinetWiredForPower(String cabinetId) {
        if (currentScene == null) {
            return false;
        }
        String supply = null;
        for (Screen s : currentScene.getScreens()) {
            supply = ChainLinks.unitContaining(s, cabinetId, ChainUnits.Mode.POWER);
            if (supply != null) {
                break;
            }
        }
        for (PowerChain c : currentScene.getPowerChains()) {
            if (c.getCabinetInstanceIds().contains(cabinetId)
                    || (supply != null && c.getCabinetInstanceIds().contains(supply))) {
                return true;
            }
        }
        return false;
    }

    /** Все цепочки питания сцены, которые физически затрагивают этот экран (т.е.
     *  среди их кабинетов есть хотя бы один кабинет этого экрана) — не только
     *  экраны, на которых цепочка "хранится", раз хранение больше не привязано к
     *  конкретному экрану (см. Task #78: цепочки — общий список сцены). */
    public List<PowerChain> powerChainsTouchingScreen(Screen screen) {
        List<PowerChain> result = new ArrayList<>();
        Scene scene = sceneContaining(screen);
        if (scene == null) {
            return result;
        }
        for (PowerChain c : scene.getPowerChains()) {
            if (ChainLinks.touches(screen, c.getCabinetInstanceIds())) {
                result.add(c);
            }
        }
        return result;
    }

    /** Суммарная электрическая нагрузка цепочки питания, Вт — сумма мощности
     *  ФАКТИЧЕСКОГО типа каждого кабинета цепочки (с учётом переопределения по
     *  ячейке); кабинеты ищутся по всей ПЕРЕДАННОЙ сцене — цепочка может физически
     *  продолжаться на другом экране (см. Task #64/#68). Сцена передаётся явно (не
     *  берётся из currentScene), чтобы экспорт мог проверить нагрузку цепочек ЛЮБОЙ
     *  сцены проекта, а не только той, что сейчас открыта в редакторе (Task #80/#81). */
    public double powerChainLoadWatts(Scene scene, PowerChain chain) {
        if (scene == null) {
            return 0;
        }
        double total = 0;
        for (String id : chain.getCabinetInstanceIds()) {
            for (Screen s : scene.getScreens()) {
                CabinetInstance c = s.cabinetById(id);
                if (c != null) {
                    CabinetType effective = ScreenLogic.effectiveType(c, typeOf(s), workspace);
                    if (effective != null) {
                        total += effective.getPowerConsumptionW();
                    }
                    break;
                }
                // Звено-блок питания (трек D, D22): нагрузка фазы — номинальная мощность блока, а не сумма модулей.
                if (s.powerSupplyById(id) != null || s.receiverCardById(id) != null) {
                    ChainUnits units = ChainUnits.of(s, workspace);
                    ChainUnits.Unit u = units.unitOf(id);
                    if (u != null) {
                        total += units.watts(u);
                    }
                    break;
                }
            }
        }
        return total;
    }

    /** Номинал разъёма (А), ограничивающий цепочку питания — по типу разъёма ПЕРВОГО
     *  кабинета цепочки (цепочка — один физический ввод, кабинеты в ней одного
     *  типа разъёма на практике). 0, если цепочка пуста или тип не определён. */
    public double powerChainConnectorAmps(Scene scene, PowerChain chain) {
        if (scene == null || chain.getCabinetInstanceIds().isEmpty()) {
            return 0;
        }
        String firstId = chain.getCabinetInstanceIds().get(0);
        for (Screen s : scene.getScreens()) {
            // звено-блок: номинал разъёма — по типу модуля на месте блока (кабели питания идут от блока к модулям)
            CabinetInstance c = ChainLinks.owns(s, firstId) ? ChainLinks.place(s, firstId) : null;
            if (c != null) {
                CabinetType effective = ScreenLogic.effectiveType(c, typeOf(s), workspace);
                return PowerCalc.cabinetConnectorAmps(effective);
            }
        }
        return 0;
    }

    /** Подтверждает перегрузку цепочки (кнопка «Я знаю», Task #81) — снимает
     *  предупреждение/блокировку экспорта, пока нагрузка не вырастет ещё больше. */
    public void acknowledgePowerChainOverload(Scene scene, PowerChain chain) {
        chain.setAcknowledgedOverloadWatts(powerChainLoadWatts(scene, chain));
        changed();
    }

    /** Свой цвет цепочки питания (Task #4) — null сбрасывает на цвет по фазе, как
     *  и было раньше (см. SchemeRenderer.chainColor). По образцу setSchemaEdgeColor. */
    public void setPowerChainColor(PowerChain chain, Integer rgb) {
        chain.setColor(rgb);
        changed();
    }

    /** Свой цвет цепочки сигнала (Task #4) — null сбрасывает на цвет по индексу,
     *  как и было раньше. По образцу setSchemaEdgeColor/setPowerChainColor. */
    public void setSignalChainColor(SignalChain chain, Integer rgb) {
        chain.setColor(rgb);
        changed();
    }

    /** capacityKnown=false — тип разъёма кабинета не позволяет посчитать номинал
     *  (см. PowerCalc.cabinetConnectorAmps), контроль для цепочки не проводится. */
    public record ChainLoadStatus(double loadWatts, double capacityWatts, boolean capacityKnown,
                                   boolean acknowledged) {
        public boolean overloaded() {
            return capacityKnown && loadWatts > capacityWatts;
        }

        public boolean blocksExport() {
            return overloaded() && !acknowledged;
        }
    }

    /** Статус нагрузки цепочки питания относительно ёмкости разъёма её кабинетов
     *  (Task #80/#81) — используется и списком цепочек (цвет/значок), и экспортом
     *  (блокировка при неподтверждённой перегрузке). */
    public ChainLoadStatus powerChainLoadStatus(Scene scene, PowerChain chain) {
        double load = powerChainLoadWatts(scene, chain);
        double ampRating = powerChainConnectorAmps(scene, chain);
        boolean capacityKnown = ampRating > 0;
        double capacity = capacityKnown ? PowerCalc.capacityWatts(ampRating, PowerCalc.distroDefaultDeratingPercent()) : 0;
        boolean overloaded = capacityKnown && load > capacity;
        boolean acknowledged = !overloaded || (chain.getAcknowledgedOverloadWatts() != null
                && chain.getAcknowledgedOverloadWatts() >= load);
        return new ChainLoadStatus(load, capacity, capacityKnown, acknowledged);
    }

    /** Суммарная сигнальная нагрузка цепочки, пикселей — сумма разрешения ФАКТИЧЕСКОГО
     *  типа каждого кабинета цепочки (аналогично {@link #powerChainLoadWatts}). */
    public double signalChainPixelLoad(Scene scene, SignalChain chain) {
        if (scene == null) {
            return 0;
        }
        double total = 0;
        for (String id : chain.getCabinetInstanceIds()) {
            for (Screen s : scene.getScreens()) {
                CabinetInstance c = s.cabinetById(id);
                if (c != null) {
                    CabinetType effective = ScreenLogic.effectiveType(c, typeOf(s), workspace);
                    if (effective != null) {
                        total += (double) effective.getResolutionWidth() * effective.getResolutionHeight();
                    }
                    break;
                }
                // Звено-карта (трек D, D24): пиксели карты — сумма пикселей её модулей.
                if (s.receiverCardById(id) != null || s.powerSupplyById(id) != null) {
                    ChainUnits units = ChainUnits.of(s, workspace);
                    ChainUnits.Unit u = units.unitOf(id);
                    if (u != null) {
                        total += units.pixels(u);
                    }
                    break;
                }
            }
        }
        return total;
    }

    /** Ёмкость (пикселей) порта контроллера, на который заведена цепочка — по формуле
     *  NovaStar ({@link ControllerInstance#maxPixelsFor}) для пропускной способности
     *  порта назначенного контроллера при герцовке экрана ПЕРВОГО кабинета цепочки и
     *  опорной глубине цвета (см. Task #80 — модель не хранит битность контента по
     *  цепочке). 0, если порт не назначен цепочке или не принадлежит ни одному
     *  контроллеру сцены. */
    public int signalChainPortCapacityPixels(Scene scene, SignalChain chain) {
        if (scene == null || chain.getPortNumber() == null || chain.getCabinetInstanceIds().isEmpty()) {
            return 0;
        }
        String firstId = chain.getCabinetInstanceIds().get(0);
        Screen homeScreen = ChainLinks.screenOf(scene, firstId);
        if (homeScreen == null) {
            return 0;
        }
        ControllerInstance ci = controllerForPort(homeScreen, chain.getPortNumber());
        if (ci == null) {
            return 0;
        }
        return ControllerInstance.maxPixelsFor(ci.getPortBandwidthMbps(), homeScreen.getRefreshRateHz(),
                ControllerInstance.REFERENCE_BIT_DEPTH);
    }

    /** Подтверждает перегрузку сигнальной цепочки (кнопка «Я знаю») — как
     *  {@link #acknowledgePowerChainOverload}, но по пикселям вместо ватт. */
    public void acknowledgeSignalChainOverload(Scene scene, SignalChain chain) {
        chain.setAcknowledgedOverloadPixels(signalChainPixelLoad(scene, chain));
        changed();
    }

    /** capacityKnown=false — цепочке не назначен порт, либо порт не принадлежит ни
     *  одному контроллеру сцены (ручной signalPortCount без контроллеров) — контроль
     *  для такой цепочки не проводится. */
    public record SignalChainLoadStatus(double loadPixels, double capacityPixels, boolean capacityKnown,
                                         boolean acknowledged) {
        public boolean overloaded() {
            return capacityKnown && loadPixels > capacityPixels;
        }

        public boolean blocksExport() {
            return overloaded() && !acknowledged;
        }
    }

    /** Статус нагрузки сигнальной цепочки относительно ёмкости назначенного порта
     *  контроллера (Task v1.4) — используется и списком цепочек (цвет/значок), и
     *  экспортом (блокировка при неподтверждённой перегрузке), как и для питания. */
    public SignalChainLoadStatus signalChainLoadStatus(Scene scene, SignalChain chain) {
        double load = signalChainPixelLoad(scene, chain);
        int capacity = signalChainPortCapacityPixels(scene, chain);
        boolean capacityKnown = capacity > 0;
        boolean overloaded = capacityKnown && load > capacity;
        boolean acknowledged = !overloaded || (chain.getAcknowledgedOverloadPixels() != null
                && chain.getAcknowledgedOverloadPixels() >= load);
        return new SignalChainLoadStatus(load, capacity, capacityKnown, acknowledged);
    }

    /** Как {@link #powerChainsTouchingScreen}, но для сигнала. */
    public List<SignalChain> signalChainsTouchingScreen(Screen screen) {
        List<SignalChain> result = new ArrayList<>();
        Scene scene = sceneContaining(screen);
        if (scene == null) {
            return result;
        }
        for (SignalChain c : scene.getSignalChains()) {
            if (ChainLinks.touches(screen, c.getCabinetInstanceIds())) {
                result.add(c);
            }
        }
        return result;
    }

    /** Main/Backup describes this converter's downstream screen paths, never an optical alias. */
    public String converterModeLabel(Scene scene, SchemaNode node) {
        return SignalPortLegend.converterMode(this, scene, node);
    }

    /** Одна строка табличной авто-легенды сигнальных портов (см. {@link
     *  #signalPortLegendRows(Scene)}) — по экрану, main- и backup-обозначения уже
     *  отформатированы ("—" вместо пустого), готовы для колонок таблицы как есть. */
    public record SignalPortLegendRow(String screenName, String main, String backup) {
    }

    /** Строки табличной авто-легенды сигнальных портов (см. {@link
     *  SchemaNode#isAutoPortLegend()}) — по каждому экрану сцены с хотя бы одной
     *  сигнальной цепочкой: main-контроллер+порты и backup-контроллер+порты. Считает
     *  теми же сквозными номерами портов, что и реальное расключение ({@link
     *  #controllerForPortInScene}, {@link #portOffsetOf(Scene, ControllerInstance)}),
     *  поэтому не расходится с фактическими цепочками сцены, даже если сама линия
     *  backup на холсте общей схемы ещё не проведена (баг-репорт: у экрана backup-порт
     *  прописан в цепочке, но связь Контроллер→Экран для него забыли нарисовать — эта
     *  легенда остаётся источником правды независимо от того, что дорисовано на холсте). */
    public List<SignalPortLegendRow> signalPortLegendRows(Scene scene) {
        return signalPortLegendRows(scene, legendSheetId(scene, SchemaMode.SIGNAL));
    }

    /** The node's sheet is explicit so off-screen exports do not use the currently selected sheet. */
    public List<SignalPortLegendRow> signalPortLegendRows(Scene scene, String sheetId) {
        return signalPortLegendRows(scene, sheetId, new SignalPortLegend.Routes(this, scene, sheetId));
    }

    /** Immutable render data shared by both canvases and the exporter. */
    public record SignalDiagramLegend(Map<String, String> converterModes, List<SignalPortLegendRow> rows,
                                      Map<SignalFiberLegend.Pin, Integer> pins) {
        public SignalDiagramLegend(Map<String, String> converterModes, List<SignalPortLegendRow> rows) {
            this(converterModes, rows, Map.of());
        }
    }

    public SignalDiagramLegend signalDiagramLegend(Scene scene, String sheetId, boolean converters, boolean rows) {
        var index = new SignalPortLegend.Routes(this, scene, sheetId);
        var sheet = scene == null ? null : schemaSheetById(scene, sheetId);
        boolean assigned = sheet != null && sheet.isConverterPortLegend() && sheet.getSignalCardMappings().stream()
                .anyMatch(m -> m != null && !m.fibers().isEmpty());
        return new SignalDiagramLegend(converters && scene != null ? index.converterModes() : Map.of(),
                rows ? List.copyOf(signalPortLegendRows(scene, sheetId, index)) : List.of(),
                assigned ? SignalFiberLegend.pins(index.resolve(sheet), schemaEdgesOfSheet(scene, sheetId)) : Map.of());
    }

    private List<SignalPortLegendRow> signalPortLegendRows(Scene scene, String sheetId, SignalPortLegend.Routes index) {
        List<SignalPortLegendRow> rows = new ArrayList<>();
        if (scene == null) {
            return rows;
        }
        for (Screen scr : scene.getScreens()) {
            // The legend is rebuilt during every canvas repaint. Reuse one cabinet index
            // while checking all chains of this screen instead of scanning its cabinets
            // again for every chain link.
            List<SignalChain> touching;
            try (ChainLinks.Scope ignored = ChainLinks.scope(scr)) {
                touching = signalChainsTouchingScreen(scr);
            }
            if (touching.isEmpty()) {
                continue;
            }
            SchemaSheet sheet = schemaSheetById(scene, sheetId);
            String main = formatSignalPortGroups(scene, touching, false, sheet, index);
            String backup = formatSignalPortGroups(scene, touching, true, sheet, index);
            rows.add(new SignalPortLegendRow(scr.getName(), main.isEmpty() ? "—" : main,
                    backup.isEmpty() ? "—" : backup));
        }
        return rows;
    }

    /** Группирует порты (основные или резервные, по {@code backup}) цепочек {@code
     *  chains}, касающихся одного экрана, по владеющему контроллеру — несколько
     *  экранов нередко делят один контроллер (например, соседние маленькие экраны на
     *  свободных портах контроллера более крупного соседа), поэтому группировка именно
     *  по контроллеру, а не предположение "один экран — один контроллер". Внутри
     *  контроллера — ЕЩЁ по отдающей карте/пулу нумерации Ethernet-портов (см.
     *  {@link ControllerInstance#ethernetPoolLocalPort(int)}) — у модульных контроллеров
     *  (Novastar H-серии и т.п.) с несколькими Ethernet+Fiber картами сырой сквозной
     *  номер порта контроллера считает и fiber-порты тоже, из-за чего Ethernet-порт
     *  №1 второй карты имел бы сырой номер вроде 17, а не 1 — баг-репорт: "легенда
     *  портов считает неверно, начинается счёт с fiber портов", хотя сама раскладка
     *  портов ({@code PortPickerPanel}, {@code NovaLctControllerResolver}) уже верно
     *  переводит сквозной номер в (карта, номер В ПРЕДЕЛАХ карты) через тот же
     *  {@code ethernetPoolLocalPort} — легенда была единственным местом, которое
     *  этого не делало и печатало сырой номер как есть. */
    private String formatSignalPortGroups(Scene scene, List<SignalChain> chains, boolean backup, SchemaSheet sheet,
                                          SignalPortLegend.Routes index) {
        record ConverterGroup(String nodeId, String groupId, String label) { }
        java.util.Map<ConverterGroup, List<Integer>> converters = new java.util.LinkedHashMap<>();
        java.util.Set<String> unresolved = new java.util.LinkedHashSet<>();
        record MissingGroup(String controllerId, int pool, String label) { }
        java.util.Map<MissingGroup, List<Integer>> unmappedPorts = new java.util.LinkedHashMap<>();
        java.util.Map<ControllerInstance, java.util.Map<Integer, List<Integer>>> byControllerAndPool =
                new java.util.LinkedHashMap<>();
        for (SignalChain c : chains) {
            OpticalRoute.Port routed = backup ? c.getBackupRoutedPort() : c.getRoutedPort();
            if (routed != null) {
                String label = OpticalRouting.label(scene, routed);
                if (!OpticalRouting.valid(this, scene, routed) || !OpticalRouting.allowsEndpoint(this, scene, routed, c.getCabinetInstanceIds(), backup)) {
                    unresolved.add(label + " [" + UiText.get("opticalRouting", "unavailable") + "]");
                } else {
                    String prefix = label.substring(0, label.length() - (" P" + routed.port()).length());
                    converters.computeIfAbsent(new ConverterGroup(routed.converterNodeId(), routed.groupId(), prefix), k -> new ArrayList<>()).add(routed.port());
                }
                continue;
            }
            Integer port = backup ? c.getBackupPortNumber() : c.getPortNumber();
            if (port == null) {
                continue;
            }
            ControllerInstance ci = controllerForPortInScene(scene, port);
            if (ci == null) {
                continue;
            }
            int controllerLocal = port - portOffsetOf(scene, ci);
            int[] pool = ci.ethernetPoolLocalPort(controllerLocal);
            if (pool == null) {
                // fiber-порт или вне диапазона — сигнальная цепочка на такой порт
                // указывать не должна вовсе, но на всякий случай не показываем
                // заведомо неверный номер вместо тихого пропуска строки.
                continue;
            }
            int poolIndex = pool[0];
            int poolLocal = pool[1];
            if (sheet != null && sheet.isConverterPortLegend()) {
                var source = SignalPortLegend.source(ci, controllerLocal, backup);
                String prefix = SignalPortLegend.mappedPrefix(index, sheet, source);
                if (prefix != null) {
                    if (prefix.isEmpty()) {
                        String name = ci.getLabel() + (ci.ethernetPoolCount() > 1
                                ? " " + UiText.get("portLegend", "card", poolIndex + 1) : "");
                        unmappedPorts.computeIfAbsent(new MissingGroup(ci.getId(), poolIndex, name),
                                k -> new ArrayList<>()).add(poolLocal);
                    } else {
                        SignalPortMapping mapping = index.resolve(sheet).effective().stream()
                                .filter(java.util.Objects::nonNull).filter(m -> SignalPortLegend.source(m).equals(source))
                                .findFirst().orElseThrow();
                        converters.computeIfAbsent(new ConverterGroup(mapping.converterNodeId(),
                                mapping.converterPortGroupId(), prefix), k -> new ArrayList<>()).add(mapping.converterPort());
                    }
                    continue;
                }
            }
            byControllerAndPool.computeIfAbsent(ci, k -> new java.util.LinkedHashMap<>())
                    .computeIfAbsent(poolIndex, k -> new ArrayList<>()).add(poolLocal);
        }
        List<String> parts = new ArrayList<>();
        for (var ciEntry : byControllerAndPool.entrySet()) {
            java.util.Map<Integer, List<Integer>> pools = ciEntry.getValue();
            // "Карта N" добавляется, только если у ЭТОГО экрана реально задействовано
            // больше одного пула нумерации того же контроллера — простые (немодульные)
            // контроллеры и однокарточные модульные остаются в прежнем компактном виде
            // "Контроллер X PN" без лишнего уточнения.
            boolean multiPool = pools.size() > 1;
            for (var poolEntry : pools.entrySet()) {
                String prefix = ciEntry.getKey().getLabel() + (multiPool ? " Карта " + (poolEntry.getKey() + 1) : "");
                parts.add(prefix + " P" + formatPortRanges(poolEntry.getValue()));
            }
        }
        converters.forEach((group, ports) -> parts.add(group.label() + " P" + formatPortRanges(ports)));
        unmappedPorts.forEach((group, ports) -> parts.add(group.label() + " P" + formatPortRanges(ports)
                + " [" + UiText.get("portLegend", "unavailable") + "]"));
        parts.addAll(unresolved);
        return String.join(", ", parts);
    }

    /** One undoable sheet setting, no mutation of chains, devices, generation or port numbering. */
    public void setSignalPortLegend(SchemaSheet sheet, boolean converters, List<SignalPortMapping> mappings) {
        setSignalPortLegend(sheet, converters, mappings, requireLiveSheet(sheet).getSignalCardMappings());
    }

    public void setSignalPortLegend(SchemaSheet sheet, boolean converters, List<SignalPortMapping> mappings,
                                    List<SignalCardMapping> cards) {
        SchemaSheet live = requireLiveSheet(sheet);
        List<SignalPortMapping> values = mappings == null ? List.of() : new ArrayList<>(mappings);
        if (live.getMode() != SchemaMode.SIGNAL) throw new IllegalArgumentException(UiText.get("portLegend", "signalOnly"));
        var index = new SignalPortLegend.Routes(this, currentScene, live.getId());
        if (converters) {
            var plan = SignalPortLegend.cardPlan(index, cards, values);
            if (!plan.valid() || plan.effective().stream().anyMatch(m -> !SignalPortLegend.valid(index, m, plan.effective())))
                throw new IllegalArgumentException(UiText.get("portLegend", "invalid"));
        }
        if (live.isConverterPortLegend() == converters && live.getSignalPortMappings().equals(values)
                && live.getSignalCardMappings().equals(cards)) return;
        pushUndo(UiText.get("portLegend", "settings"));
        live.setConverterPortLegend(converters);
        live.setSignalPortMappings(values);
        live.setSignalCardMappings(cards);
        changed();
    }

    /** "1,3-5,9" из {1,3,4,5,9} — компактная запись номеров локальных портов. */
    private static String formatPortRanges(List<Integer> localPorts) {
        List<Integer> sorted = new ArrayList<>(new java.util.TreeSet<>(localPorts));
        StringBuilder sb = new StringBuilder();
        int i = 0;
        while (i < sorted.size()) {
            int start = sorted.get(i);
            int end = start;
            while (i + 1 < sorted.size() && sorted.get(i + 1) == end + 1) {
                end = sorted.get(++i);
            }
            if (sb.length() > 0) {
                sb.append(',');
            }
            sb.append(start);
            if (end != start) {
                sb.append('-').append(end);
            }
            i++;
        }
        return sb.toString();
    }

    /** Добавляет авто-блок легенды сигнальных портов на холст общей схемы (см. {@link
     *  SchemaNode#isAutoPortLegend()}) — заменяет собой построчный текст про
     *  контроллеры, который раньше рисовался под каждым ОТДЕЛЬНЫМ блоком экрана в
     *  режиме «схема расключения» (см. Preferences «Экраны как схема расключения»,
     *  показывался только у экранов, владеющих контроллером напрямую — баг-репорт:
     *  "для некоторых экранов текст есть, для некоторых нет"). Один общий блок на
     *  всю сцену вместо этого, перетаскиваемый и масштабируемый как любой узел схемы. */
    public SchemaNode addSignalPortLegendNode(double x, double y) {
        SchemaNode node = addSchemaNode(SchemaMode.SIGNAL, SchemaNodeType.CUSTOM, "Легенда портов", x, y, null);
        node.setAutoPortLegend(true);
        node.setWidth(340);
        node.setHeight(200);
        changed();
        return node;
    }

    /** Добавляет авто-блок легенды линий (docs/schema-ports-rework/PLAN.md, задача
     *  T5.4, см. {@link SchemaNode#isAutoLineLegend()}) — таблица "цвет → роль/номинал"
     *  по факту реально используемых схемой цветов линий, рядом по духу с {@link
     *  #addSignalPortLegendNode} (тоже {@code CUSTOM}-узел, тоже пересчитывается на
     *  каждой отрисовке, а не хранит содержимое). {@code mode} — на какой холст
     *  (сигнал/питание) ставится блок; содержимое зависит от режима (см. {@link
     *  #lineLegendRoles}/{@link #lineLegendPowerNominals}) — у питания нет понятия
     *  "роль гнезда" (PLAN.md §2.3: "в схеме питания роль всегда POWER"), там легенда
     *  по номиналу разъёма, а не по роли. */
    public SchemaNode addLineLegendNode(SchemaMode mode, double x, double y) {
        SchemaNode node = addSchemaNode(mode, SchemaNodeType.CUSTOM, "Легенда линий", x, y, null);
        node.setAutoLineLegend(true);
        node.setWidth(220);
        node.setHeight(160);
        changed();
        return node;
    }

    /** Роли сигнальных связей, РЕАЛЬНО присутствующие на схеме сигнала сцены (для
     *  содержимого авто-блока «Легенда линий», см. {@link #addLineLegendNode}) — не
     *  весь {@link InterfaceRole}, а только те, что определяют цвет хотя бы одной
     *  СУЩЕСТВУЮЩЕЙ связи (см. {@code SchemaCanvasPanel#edgeDefaultColor}: роль гнезда-
     *  ИСТОЧНИКА связи). Порядок — по первому появлению связи в списке сцены
     *  (детерминированно, без произвольной сортировки по enum). */
    public List<InterfaceRole> lineLegendRoles(Scene scene) {
        return lineLegendRoles(scene, legendSheetId(scene, SchemaMode.SIGNAL));
    }

    /** Лист, по которому считается легенда при вызове без явного листа: открытый лист
     *  режима для текущей сцены, первый — для любой другой. */
    private String legendSheetId(Scene scene, SchemaMode mode) {
        if (scene == null) {
            return null;
        }
        SchemaSheet sheet = scene == currentScene ? currentSchemaSheet(mode)
                : SchemaSheetMigration.firstSheet(scene, mode);
        return sheet != null ? sheet.getId() : null;
    }

    /** {@link #lineLegendRoles(Scene)} в пределах ЛИСТА {@code sheetId} (запрос
     *  2026-09-30, несколько схем на сцену): легенда стоит на конкретной схеме и
     *  описывает цвета ЕЁ линий — роли, встречающиеся только на соседнем листе, в неё
     *  не попадают. Холст передаёт лист самого блока-легенды. */
    public List<InterfaceRole> lineLegendRoles(Scene scene, String sheetId) {
        List<InterfaceRole> roles = new ArrayList<>();
        if (scene == null) {
            return roles;
        }
        java.util.Map<String, SchemaNode> byId = new java.util.LinkedHashMap<>();
        for (SchemaNode n : schemaNodesOfSheet(scene, sheetId)) {
            byId.put(n.getId(), n);
        }
        for (SchemaEdge e : schemaEdgesOfSheet(scene, sheetId)) {
            if (e.getMode() != SchemaMode.SIGNAL) {
                continue;
            }
            SchemaNode fromNode = byId.get(e.getFromNodeId());
            InterfaceRole role = edgeSourceRole(fromNode, e.getFromPortId());
            if (role == null) {
                continue;
            }
            if (!roles.contains(role)) {
                roles.add(role);
            }
        }
        return roles;
    }

    /** Роль гнезда-источника сигнальной связи (то, что красит линию, см. {@link
     *  #lineLegendRoles}); {@code null} — узла/гнезда нет (связь без конкретного гнезда). */
    public InterfaceRole edgeSourceRole(SchemaNode fromNode, String fromPortId) {
        CardPort fromPort = fromNode != null ? findPortOnNode(fromNode, fromPortId) : null;
        if (fromPort == null) {
            return null;
        }
        return com.vjstb.ledscheme.service.schemalayout.PortRoleResolver.resolve(
                SchemaMode.SIGNAL, fromNode.getType(), fromPort, portPlacementFor(fromNode, fromPortId),
                getInterfaceTypes());
    }

    /** Тип разъёма гнезда-источника силовой связи (по нему красится линия питания);
     *  {@code null} — гнезда нет. */
    public String edgeSourceConnectorType(SchemaNode fromNode, String fromPortId) {
        CardPort fromPort = fromNode != null ? findPortOnNode(fromNode, fromPortId) : null;
        return fromPort != null ? fromPort.getConnectorType() : null;
    }

    /** Номиналы (типы разъёмов) силовых связей, РЕАЛЬНО присутствующие на схеме
     *  питания сцены (для авто-блока «Легенда линий» в режиме питания, см. {@link
     *  #addLineLegendNode}) — аналог {@link #lineLegendRoles}, но по {@link
     *  CardPort#getConnectorType()} гнезда-источника (у питания цвет линии по
     *  номиналу разъёма, не по роли, см. {@code SchemaCanvasPanel#edgeDefaultColor}). */
    public List<String> lineLegendPowerNominals(Scene scene) {
        return lineLegendPowerNominals(scene, legendSheetId(scene, SchemaMode.POWER));
    }

    /** {@link #lineLegendPowerNominals(Scene)} в пределах листа {@code sheetId} — см.
     *  {@link #lineLegendRoles(Scene, String)}. */
    public List<String> lineLegendPowerNominals(Scene scene, String sheetId) {
        List<String> nominals = new ArrayList<>();
        if (scene == null) {
            return nominals;
        }
        java.util.Map<String, SchemaNode> byId = new java.util.LinkedHashMap<>();
        for (SchemaNode n : schemaNodesOfSheet(scene, sheetId)) {
            byId.put(n.getId(), n);
        }
        for (SchemaEdge e : schemaEdgesOfSheet(scene, sheetId)) {
            if (e.getMode() != SchemaMode.POWER) {
                continue;
            }
            SchemaNode fromNode = byId.get(e.getFromNodeId());
            CardPort fromPort = fromNode != null ? findPortOnNode(fromNode, e.getFromPortId()) : null;
            String connectorType = fromPort != null ? fromPort.getConnectorType() : null;
            if (connectorType != null && !nominals.contains(connectorType)) {
                nominals.add(connectorType);
            }
        }
        return nominals;
    }

    private PortPlacement portPlacementFor(SchemaNode node, String portId) {
        if (portId == null) {
            return null;
        }
        for (PortPlacement p : node.getPortPlacements()) {
            if (portId.equals(p.getPortId())) {
                return p;
            }
        }
        return null;
    }

    private CardPort findPortOnNode(SchemaNode node, String portId) {
        if (portId == null) {
            return null;
        }
        for (SchemaCard c : node.getCards()) {
            for (CardPort p : c.getPorts()) {
                if (p.getId().equals(portId)) {
                    return p;
                }
            }
        }
        for (CardPort p : node.getPowerConnectors()) {
            if (p.getId().equals(portId)) {
                return p;
            }
        }
        return null;
    }

    /** Заготовка API «сеть из схемы» (docs/schema-ports-rework/PLAN.md, D11/задача
     *  T5.4) — без UI сетевого менеджера (это будущая работа вне этого плана), только
     *  чистая функция для последующей автосборки: {@code devices} — блоки с хотя бы
     *  одним ЗАДЕЙСТВОВАННЫМ (подключённым связью) гнездом роли {@link
     *  InterfaceRole#NETWORK}; {@code switches} — блоки сетевого оборудования из
     *  библиотеки ({@link SchemaNode#getNetworkDeviceTypeId()} задан, см. {@link
     *  #addSchemaNodeFromNetworkDevice}), ВНЕ ЗАВИСИМОСТИ от того, подключены ли уже
     *  их гнёзда (свитч на схеме — уже сетевое устройство, даже до прокладки кабеля);
     *  {@code links} — сами связи. Данные LED (роль {@link InterfaceRole#LED_DATA}
     *  контроллеров/конвертеров/экранов, PLAN.md §2.3) в граф не попадают — это другой
     *  вид данных, не IP-сеть. */
    public record NetworkGraphDevice(String nodeId, String label) {
    }

    public record NetworkGraphLink(String fromNodeId, String toNodeId) {
    }

    public record NetworkGraph(List<NetworkGraphDevice> devices, List<NetworkGraphLink> links,
                                List<NetworkGraphDevice> switches) {
    }

    /** Старая сигнатура (до листов, 2026-09-30) — граф ПЕРВОЙ схемы сигнала сцены, что
     *  для проекта с одной схемой сигнала совпадает с прежним «вся сцена». Выбор
     *  листа в «Перенести из схемы…» — трек C3, он переводит вызовы на {@link
     *  #networkGraphFromSheet}. */
    public NetworkGraph networkGraphFromScene(Scene scene) {
        if (scene == null) {
            return new NetworkGraph(List.of(), List.of(), List.of());
        }
        return networkGraphFromSheet(scene, SchemaSheetMigration.firstSheet(scene, SchemaMode.SIGNAL).getId());
    }

    /** Граф сети по ОДНОМУ листу сигнала {@code sheetId} (запрос 2026-09-30: при
     *  импорте в сетевой менеджер пользователь выбирает схему сигнала) — устройства
     *  и связи только этого листа. */
    public NetworkGraph networkGraphFromSheet(Scene scene, String sheetId) {
        if (scene == null || sheetId == null) {
            return new NetworkGraph(List.of(), List.of(), List.of());
        }
        List<InterfaceType> library = getInterfaceTypes();
        List<SchemaNode> sheetNodes = schemaNodesOfSheet(scene, sheetId);
        java.util.Map<String, SchemaNode> byId = new java.util.LinkedHashMap<>();
        for (SchemaNode n : sheetNodes) {
            byId.put(n.getId(), n);
        }
        List<NetworkGraphLink> links = new ArrayList<>();
        java.util.LinkedHashSet<String> connectedIds = new java.util.LinkedHashSet<>();
        for (SchemaEdge e : schemaEdgesOfSheet(scene, sheetId)) {
            if (e.getMode() != SchemaMode.SIGNAL) {
                continue;
            }
            SchemaNode fromNode = byId.get(e.getFromNodeId());
            SchemaNode toNode = byId.get(e.getToNodeId());
            if (fromNode == null || toNode == null) {
                continue;
            }
            if (!isNetworkRole(fromNode, e.getFromPortId(), library) && !isNetworkRole(toNode, e.getToPortId(), library)) {
                continue;
            }
            links.add(new NetworkGraphLink(e.getFromNodeId(), e.getToNodeId()));
            connectedIds.add(e.getFromNodeId());
            connectedIds.add(e.getToNodeId());
        }
        List<NetworkGraphDevice> devices = new ArrayList<>();
        List<NetworkGraphDevice> switches = new ArrayList<>();
        for (SchemaNode n : sheetNodes) {
            if (n.getMode() != SchemaMode.SIGNAL) {
                continue;
            }
            if (n.getNetworkDeviceTypeId() != null) {
                switches.add(new NetworkGraphDevice(n.getId(), n.getLabel()));
            }
            if (connectedIds.contains(n.getId())) {
                devices.add(new NetworkGraphDevice(n.getId(), n.getLabel()));
            }
        }
        return new NetworkGraph(devices, links, switches);
    }

    private boolean isNetworkRole(SchemaNode node, String portId, List<InterfaceType> library) {
        CardPort port = findPortOnNode(node, portId);
        if (port == null) {
            return false;
        }
        InterfaceRole role = com.vjstb.ledscheme.service.schemalayout.PortRoleResolver.resolve(
                SchemaMode.SIGNAL, node.getType(), port, portPlacementFor(node, portId), library);
        return role == InterfaceRole.NETWORK;
    }

    /** Вручную привязывает узел общей схемы (обычно type == CONTROLLER) к реальному
     *  экземпляру контроллера сцены — {@code controllerInstanceId == null} снимает
     *  связь. Тот же эффект, что даёт автозаполнение ({@link #autoPopulateSchema} →
     *  {@link #addSchemaNodeForController}), но для блока, заведённого руками: после
     *  привязки его подпись на холсте получает то же обозначение "(Контроллер N)",
     *  что видно в легенде портов ({@link #signalPortLegendRows}, см.
     *  {@code SchemaCanvasPanel.withControllerLegendTag}) — не заставлять пользоваться
     *  автозаполнением только ради этой подписи. Также подхватывает РЕАЛЬНУЮ
     *  замороженную комплектацию карт контроллера (см. {@link
     *  #mirrorControllerCardsOntoNode}, class-javadoc {@link ControllerInstance}) —
     *  чтобы вручную нарисованный блок сразу показывал уже собранную при добавлении
     *  на экран комплектацию, а не оставался с тем, что было нарисовано вручную (в
     *  т.ч. пустым) до привязки (запрос пользователя, чат 2026-09-23: "при
     *  добавлении контроллера в общую схему и связывании контроллера с
     *  использованным в расключении должны автоматически применяться уже выбранные
     *  карты"). Снятие связки ({@code controllerInstanceId == null}) карты узла НЕ
     *  трогает — они остаются как есть, кроме привязки. */
    public void linkSchemaNodeToController(SchemaNode node, String controllerInstanceId) {
        pushUndo(UiText.get("stageActions", "node.linkController"));
        node.setControllerInstanceRefId(controllerInstanceId);
        if (controllerInstanceId != null && currentScene != null) {
            ControllerInstance ci = controllerById(currentScene, controllerInstanceId);
            if (ci != null) {
                String label = node.getLabel() != null && !node.getLabel().isEmpty() ? node.getLabel() : "Контроллер";
                mirrorControllerCardsOntoNode(node, ci, label);
                autoFitNodeToPorts(node);
            }
        }
        changed();
    }

    // ---- undo ----

    /** Записывает снимок без метки (большинство существующих ~25 точек вызова —
     *  снимки состояния экрана/схемы/цепочек, где имя действия пока не нужно UI). */
    private void pushUndo() {
        pushUndo(null);
    }

    /** Экраны, чьё содержимое правит ближайшая операция и которые нужно вернуть при отмене (кроме текущего):
     *  ставится ПЕРЕД {@code pushUndo}, сбрасывается им. */
    private List<Screen> undoExtraScreens;
    private boolean captureFullStageVizUndo;

    /** Снимает текущее состояние сцены (экран, если выбран, + цепочки + канвасы) для
     *  «отменить». Требует только currentScene — НЕ currentScreen, т.к. правка масок
     *  (см. {@link #updatePlacementMask}/{@link #updateCanvasMaskSettings} и
     *  канвас-CRUD ниже) идёт без выбора конкретного экрана. */
    private void pushUndo(String actionLabel) {
        pushUndo(actionLabel, false);
    }

    private void pushUndo(String actionLabel, boolean structural, Scene scene) {
        if (scene == currentScene) {
            pushUndo(actionLabel, structural);
        }
    }

    private void pushUndo(String actionLabel, boolean structural) {
        if (currentScene == null || batchDepth > 0) {
            return;
        }
        if (!historyTraversal) redoStack.clear();
        Screen screenSnap = !structural && currentScreen != null ? ScreenLogic.snapshot(currentScreen) : null;
        String screenSnapId = screenSnap != null ? currentScreen.getId() : null;
        List<PowerChain> pc = new ArrayList<>();
        for (PowerChain c : currentScene.getPowerChains()) {
            pc.add(c.copy());
        }
        List<SignalChain> sc = new ArrayList<>();
        for (SignalChain c : currentScene.getSignalChains()) {
            sc.add(c.copy());
        }
        List<ContentCanvas> cv = new ArrayList<>();
        for (ContentCanvas c : currentScene.getCanvases()) {
            cv.add(c.copy());
        }
        List<SchemaNode> sn = new ArrayList<>();
        for (SchemaNode n : currentScene.getSchemaNodes()) {
            sn.add(n.copy());
        }
        List<SchemaEdge> se = new ArrayList<>();
        for (SchemaEdge e : currentScene.getSchemaEdges()) {
            se.add(e.copy());
        }
        List<SchemaSheet> sh = new ArrayList<>();
        for (SchemaSheet s : currentScene.getSchemaSheets()) {
            sh.add(s.copy());
        }
        List<Screen> screens = null;
        List<ScreenGroup> groups = null;
        java.util.Map<Screen, ScreenMeta> meta = null;
        if (structural) {
            screens = new ArrayList<>(currentScene.getScreens());
            groups = new ArrayList<>();
            for (ScreenGroup g : currentScene.getScreenGroups()) {
                groups.add(g.copy());
            }
            meta = new java.util.IdentityHashMap<>();
            for (Screen s : screens) {
                meta.put(s, new ScreenMeta(s.getGroupId(), s.getTagColor()));
            }
        }
        java.util.Map<Screen, MaskProps> maskProps = new java.util.IdentityHashMap<>();
        for (Screen scr : currentScene.getScreens()) {
            maskProps.put(scr, MaskProps.of(scr));
        }
        // Поза экранов в плане конструктива группы (2026-10-22): как маски — по ВСЕМ экранам сцены,
        // потому что стык/расстановка экранов группы правит позы не только выбранного экрана.
        java.util.Map<Screen, Object[]> poses = new java.util.IdentityHashMap<>();
        for (Screen scr : currentScene.getScreens()) {
            poses.put(scr, new Object[]{scr.getStructurePoseXMm(), scr.getStructurePoseZMm(),
                    scr.getStructurePoseYawDeg(), scr.getStructureAttachRefId(), scr.isStructureAttachRight(),
                    scr.getStructureAttachAngleDeg(), scr.isStructureAttachToward(), scr.getStructureScreenElevationMm(), scr.isPrerigPlaced(), scr.getScreenPath()});
        }
        // экраны, чьё СОДЕРЖИМОЕ правит операция (смена владельца башни): снимок целиком, не только текущего
        java.util.Map<Screen, Screen> extra = null;
        if (undoExtraScreens != null) {
            extra = new java.util.IdentityHashMap<>();
            for (Screen scr : undoExtraScreens) {
                extra.put(scr, ScreenLogic.snapshot(scr));
            }
            undoExtraScreens = null;
        }
        List<com.vjstb.ledscheme.model.ProjectionSurface> surf = new ArrayList<>();
        for (com.vjstb.ledscheme.model.ProjectionSurface s : currentScene.getProjectionSurfaces()) {
            surf.add(s.copy());
        }
        // Размещения экранов в раскладках 3D-сцены (запрос 2026-11-12: перемещение в 3D должно отменяться): копии
        // по каждой раскладке; сами объекты раскладок не заменяются — окно 3D держит на них ссылки.
        java.util.Map<com.vjstb.ledscheme.model.StageVizLayout, List<com.vjstb.ledscheme.model.StageVizPlacement>>
                vizPlacements = new java.util.IdentityHashMap<>();
        for (com.vjstb.ledscheme.model.StageVizLayout l : currentScene.getStageVizLayouts()) {
            vizPlacements.put(l, copyPlacements(l.getPlacements()));
        }
        List<com.vjstb.ledscheme.model.ContentMapping> mapSnap = new ArrayList<>();
        for (com.vjstb.ledscheme.model.ContentMapping m : currentScene.getContentMappings()) {
            mapSnap.add(m.copy());
        }
        List<com.vjstb.ledscheme.model.SurfaceGroup> sgSnap = new ArrayList<>();
        for (com.vjstb.ledscheme.model.SurfaceGroup g : currentScene.getSurfaceGroups()) {
            sgSnap.add(g.copy());
        }
        List<com.vjstb.ledscheme.model.ContentLayer> layersSnap = new ArrayList<>();
        for (com.vjstb.ledscheme.model.ContentLayer l : currentScene.getContentLayers()) {
            layersSnap.add(l.copy());
        }
        // Controller routes and reservations are scene-wide even though instances live on screens.
        // Owner deletion mutates the removed screen too, so structural reference-only snapshots
        // cannot restore them. Copy controller lists for every screen without copying all grids.
        java.util.Map<Screen, List<ControllerInstance>> controllers = new java.util.IdentityHashMap<>();
        for (Screen scr : currentScene.getScreens()) {
            controllers.put(scr, scr.getControllers().stream().map(ControllerInstance::copy).toList());
        }
        undoStack.push(new UndoEntry(screenSnap, pc, sc, cv, sn, se, sh, actionLabel, screens, groups, meta,
                maskProps, poses, extra, surf, vizPlacements, layersSnap, sgSnap, mapSnap, controllers,
                captureFullStageVizUndo || currentScene.getActiveStageVizLayoutId() != null
                        ? com.vjstb.ledscheme.service.stageviz.StageVizState.capture(currentScene) : null, screenSnapId,
                currentScene.getMontageDocument() == null ? null : currentScene.getMontageDocument().copy(),
                currentScene.getFreeStructureAssemblies()));
        while (undoStack.size() > UNDO_LIMIT) {
            undoStack.removeLast();
        }
    }

    public void undo() {
        undo(1);
    }

    /** Отменяет {@code count} последних действий разом: снимает {@code count}
     *  записей со стека и восстанавливает снимок САМОЙ СТАРОЙ из снятых (он
     *  зафиксировал состояние до первого из отменяемых действий). {@code count}
     *  больше глубины стека — отматываем на сколько есть; {@code count <= 0} или
     *  пустой стек — ничего не делаем. Питает ПКМ-меню кнопки «Отменить»
     *  (см. {@code MainFrame}) — выбор пункта N отменяет действия вплоть до него
     *  включительно. */
    public void undo(int count) {
        if (currentScene == null || undoStack.isEmpty() || count <= 0) {
            return;
        }
        // Записи могут относиться к разным экранам, поэтому снимаются все отменяемые, от новой к старой: каждая возвращает
        // свой экран, а сценовые части последней (самой старой) дают итоговое состояние сцены.
        List<UndoEntry> popped = new ArrayList<>();
        for (int i = 0; i < count && !undoStack.isEmpty(); i++) {
            popped.add(undoStack.pop());
        }
        historyTraversal=true;
        try {
            for (UndoEntry snap : popped) {
                redoStack.push(inverseSnapshot(snap));
                restore(snap);
            }
            changed();
        } finally { historyTraversal=false; }
    }

    /** Capture the same scope as the historical operation before restoring it. */
    private UndoEntry inverseSnapshot(UndoEntry target) {
        Screen selected=currentScreen;
        List<Screen> extra=undoExtraScreens;
        boolean full=captureFullStageVizUndo;
        try {
            currentScreen=target.screenId()==null ? null : screenById(currentScene,target.screenId());
            undoExtraScreens=target.extraScreensSnapshot()==null ? null : new ArrayList<>(target.extraScreensSnapshot().keySet());
            captureFullStageVizUndo=target.stageVizState()!=null;
            pushUndo(target.actionLabel(),target.screensSnapshot()!=null);
            return undoStack.pop();
        } finally { currentScreen=selected;undoExtraScreens=extra;captureFullStageVizUndo=full; }
    }

    public void redo() {
        if (!canRedo()) return;
        historyTraversal=true;
        try {
            UndoEntry target=redoStack.pop();
            UndoEntry inverse=inverseSnapshot(target);
            undoStack.push(inverse);
            restore(target);
            changed();
        } finally {historyTraversal=false;}
    }

    private void restore(UndoEntry snap) {
        if (snap.stageVizState() != null) snap.stageVizState().restore(currentScene);
        if (snap.screensSnapshot() != null) {
            currentScene.getScreens().clear();
            currentScene.getScreens().addAll(snap.screensSnapshot());
            currentScene.setScreenGroups(new ArrayList<>(snap.groupsSnapshot()));
            snap.screenMetaSnapshot().forEach((screen, m) -> {
                screen.setGroupId(m.groupId());
                screen.setTagColor(m.tagColor());
            });
            if (currentScreen != null && !currentScene.getScreens().contains(currentScreen)) {
                currentScreen = null;
            }
        }
        if (snap.screenSnapshot() != null) {
            Screen target = currentScreen;
            if (snap.screenId() != null) {
                target = null;
                for (Screen sc : currentScene.getScreens()) {
                    if (snap.screenId().equals(sc.getId())) {
                        target = sc;
                        break;
                    }
                }
            }
            if (target != null) {
                ScreenLogic.restore(target, snap.screenSnapshot());
            }
        }
        currentScene.setPowerChains(snap.powerChainsSnapshot());
        currentScene.setSignalChains(snap.signalChainsSnapshot());
        currentScene.setCanvases(snap.canvasesSnapshot());
        currentScene.setSchemaNodes(snap.schemaNodesSnapshot());
        currentScene.setSchemaEdges(snap.schemaEdgesSnapshot());
        currentScene.setSchemaSheets(snap.schemaSheetsSnapshot());
        currentScene.setProjectionSurfaces(new ArrayList<>(snap.surfacesSnapshot()));
        currentScene.setContentLayers(new ArrayList<>(snap.contentLayersSnapshot()));
        currentScene.setSurfaceGroups(new ArrayList<>(snap.surfaceGroupsSnapshot()));
        currentScene.setContentMappings(new ArrayList<>(snap.contentMappingsSnapshot()));
        currentScene.setMontageDocument(snap.montageDocument() == null ? null : snap.montageDocument().copy());
        currentScene.setFreeStructureAssemblies(snap.freeStructures());
        if (snap.stageVizPlacementsSnapshot() != null) {
            snap.stageVizPlacementsSnapshot().forEach((layout, placements) -> {
                if (currentScene.getStageVizLayouts().contains(layout)) { // раскладку могли удалить после снимка
                    layout.setPlacements(copyPlacements(placements));
                }
            });
        }
        // Текущий лист мог исчезнуть (отмена «Новая схема») — currentSchemaSheet сам
        // откатится на первый лист режима; явно ничего сбрасывать не нужно.
        // Маски экранов (2026-09-30) -- только для экранов, что есть в снимке: вернувшийся
        // структурной отменой экран уже в нём, новый (созданный после снимка) не трогаем.
        if (snap.maskPropsSnapshot() != null) {
            snap.maskPropsSnapshot().forEach((screen, props) -> props.applyTo(screen));
        }
        if (snap.structurePoseSnapshot() != null) {
            snap.structurePoseSnapshot().forEach((screen, pose) -> {
                screen.setStructurePoseXMm((Double) pose[0]);
                screen.setStructurePoseZMm((Double) pose[1]);
                screen.setStructurePoseYawDeg((Double) pose[2]);
                screen.setStructureAttachRefId((String) pose[3]);
                screen.setStructureAttachRight((Boolean) pose[4]);
                screen.setStructureAttachAngleDeg((Double) pose[5]);
                screen.setStructureAttachToward((Boolean) pose[6]);
                screen.setStructureScreenElevationMm((Double) pose[7]);
                screen.setPrerigPlaced((Boolean) pose[8]);
                screen.setScreenPath((com.vjstb.ledscheme.model.ScreenPath) pose[9]);
            });
        }
        if (snap.extraScreensSnapshot() != null) {
            snap.extraScreensSnapshot().forEach(ScreenLogic::restore);
        }
        snap.controllersSnapshot().forEach((screen, controllers) ->
                screen.setControllers(new ArrayList<>(controllers)));
    }

    /** Подписи отменяемых действий, сверху — самое свежее (индекс 0 = «отменить
     *  один шаг»). Где действие записывалось без метки (большинство точек вызова
     *  {@code pushUndo()}, см. javadoc {@code UndoEntry}) — «предыдущее
     *  состояние». Для ПКМ-меню кнопки «Отменить». */
    public List<String> undoLabels() {
        List<String> labels = new ArrayList<>(undoStack.size());
        for (UndoEntry e : undoStack) { // итератор Deque идёт с вершины стека
            labels.add(e.actionLabel() != null ? e.actionLabel() : modelMessage("undo.previous"));
        }
        return labels;
    }
}
