package com.vjstb.ledscheme.ui.stage;

import com.vjstb.ledscheme.i18n.UiText;
import com.vjstb.ledscheme.ui.OutputPaths;
import com.vjstb.ledscheme.model.CabinetType;
import com.vjstb.ledscheme.model.Scene;
import com.vjstb.ledscheme.model.Screen;
import com.vjstb.ledscheme.model.StageVizCamera;
import com.vjstb.ledscheme.model.StageVizLayout;
import com.vjstb.ledscheme.model.StageVizPlacement;
import com.vjstb.ledscheme.service.AppModel;
import com.vjstb.ledscheme.service.ScreenLogic;
import com.vjstb.ledscheme.service.ScreenStats;
import com.vjstb.ledscheme.service.stageviz.StageVizCabinetLayout;
import com.vjstb.ledscheme.service.stageviz.StageVizChecks;
import com.vjstb.ledscheme.service.stageviz.StageVizLayouts;
import com.vjstb.ledscheme.service.stageviz.StageVizMath;
import com.vjstb.ledscheme.settings.SettingsManager;
import com.vjstb.ledscheme.theme.VisualTheme.PanelOption;
import com.vjstb.ledscheme.ui.ContextBar;
import com.vjstb.ledscheme.ui.StageViz3DPanel;
import com.vjstb.ledscheme.ui.StageVizTextures;
import com.vjstb.ledscheme.ui.StartupTheme;
import com.vjstb.ledscheme.ui.ThemeDockPanel;
import com.vjstb.ledscheme.ui.UiKit;
import java.awt.BorderLayout;
import java.awt.Component;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.event.HierarchyEvent;
import java.awt.image.BufferedImage;
import java.io.File;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;
import javax.imageio.ImageIO;
import javax.swing.BorderFactory;
import javax.swing.Box;
import javax.swing.BoxLayout;
import javax.swing.DefaultComboBoxModel;
import javax.swing.DefaultListCellRenderer;
import javax.swing.JButton;
import javax.swing.JCheckBox;
import javax.swing.JComponent;
import javax.swing.JComboBox;
import javax.swing.JFileChooser;
import javax.swing.JLabel;
import javax.swing.JList;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JSpinner;
import javax.swing.SpinnerNumberModel;
import javax.swing.SwingUtilities;

/**
 * Этап «3D-сцена» (v3.0, {@code docs/next-version/3D_VISUALIZER.md}): экраны проекта расставляются в трёхмерном
 * пространстве площадки, камера свободная (мышь + WASD, см. {@link StageViz3DPanel}), выбранный ракурс
 * рендерится в PNG-превью сцены. Параметры экранов, цвета и маски берутся из проекта; здесь хранятся только
 * положения и повороты ({@link StageVizLayout}). У каждой сцены проекта свой список раскладок.
 *
 * <p>Положение редактируется в общей модели пространства вместе с Сетапом. Один жест — одна отмена;
 * остальные этапы обновляются после завершения жеста. Камера и флаги вида сохраняются отдельно через
 * {@link AppModel#stageVizLayoutEdited()}, без перестройки данных на каждом кадре.
 */
public class Scene3DStagePanel extends JPanel implements com.vjstb.ledscheme.ui.StagePanel {

    private static final int TEXTURE_MAX_PX = 4096;

    private final AppModel model;
    private final SettingsManager settings;
    private final StageViz3DPanel viewer;
    /** Серия правок полей положения — одна точка отмены (сбрасывается через паузу после последнего щелчка). */
    private boolean spinnerEditOpen;
    private final javax.swing.Timer spinnerEditTimer = new javax.swing.Timer(900, e -> spinnerEditOpen = false);

    private final JComboBox<StageVizLayout> layoutCombo = new JComboBox<>();
    private final JList<Screen> screenList = new JList<>(new javax.swing.DefaultListModel<>());
    private final JSpinner xSpin = metersSpinner(-200, 200);
    private final JSpinner ySpin = metersSpinner(-20, 200);
    private final JSpinner zSpin = metersSpinner(-200, 200);
    private final JSpinner yawSpin = new JSpinner(new SpinnerNumberModel(0.0, -180.0, 180.0, 5.0));
    private final JCheckBox visibleCheck = new JCheckBox(UiText.get("sceneMediaUi", "scene.showScreen"));
    private final JCheckBox maskCheck = new JCheckBox(UiText.get("sceneMediaUi", "scene.overlay"));
    private final JCheckBox contentCheck = new JCheckBox(UiText.get("sceneMediaUi", "scene.layers"));
    private final JCheckBox labelsCheck = new JCheckBox(UiText.get("sceneMediaUi", "scene.labels"));
    /** Момент таймлайна для кадров контента, секунды (воспроизведение — следующая волна). */
    private volatile double contentTimeSec;
    private final JComboBox<StageVizCamera> cameraCombo = new JComboBox<>();
    private final JSpinner renderW = new JSpinner(new SpinnerNumberModel(3840, 320, 16384, 160));
    private final JSpinner renderH = new JSpinner(new SpinnerNumberModel(2160, 240, 16384, 90));
    private final JLabel statusLabel = new JLabel(" ");

    /** Подавляет обратные вызовы контролов при программной синхронизации. */
    private boolean syncing;
    private boolean ensuring;
    private String selectedId;
    private String shownSceneId;
    private String shownLayoutId;
    private final com.vjstb.ledscheme.ui.SceneTextureChanges textureChanges = new com.vjstb.ledscheme.ui.SceneTextureChanges();

    /** Открывает окно «Параметры экрана» (готовый инспектор Сетапа) для экрана. */
    private final Consumer<Screen> openScreenParams;
    private final StageVizWarningsBar warningsBar;
    private final com.vjstb.ledscheme.ui.TimelinePanel timeline;
    private final ThemeDockPanel themeDock;
    private com.vjstb.ledscheme.ui.MappingEditorDialog mappingDialog;
    private javax.swing.JComponent mappingsSection;
    /** Потолок размера текстуры контента: во время воспроизведения она пересобирается каждый кадр, 4096 было бы тяжело. */
    private static final int CONTENT_TEXTURE_MAX_PX = 1024;

    public Scene3DStagePanel(AppModel model, SettingsManager settings, Consumer<Screen> openScreenParams) {
        this(model, settings, openScreenParams, StartupTheme.active() == null ? Map.of() : StartupTheme.active().panelOptions());
    }

    Scene3DStagePanel(AppModel model, SettingsManager settings, Consumer<Screen> openScreenParams,
                      Map<String, PanelOption> panelOptions) {
        this.model = model;
        this.settings = settings;
        this.openScreenParams = openScreenParams;
        this.warningsBar = new StageVizWarningsBar(id -> selectScreen(id, true));
        this.viewer = new StageViz3DPanel(new StageViz3DPanel.Host() {
            @Override
            public List<StageViz3DPanel.Item> items() {
                return buildItems();
            }

            @Override
            public List<com.vjstb.ledscheme.service.stageviz.WorldMesh> worldMeshes() {
                var scene=model.getCurrentScene();var layout=currentLayout();
                if(scene==null||layout==null)return List.of();
                var meshes=new java.util.ArrayList<com.vjstb.ledscheme.service.stageviz.WorldMesh>();
                for(var assembly:scene.getFreeStructureAssemblies()) {
                    // Legacy scene assemblies retain their standalone display workflow.
                    if(assembly.screenId()==null)continue;
                    var placement=layout.placementFor(assembly.screenId());
                    if(placement!=null&&placement.isVisible())meshes.addAll(com.vjstb.ledscheme.service.FreeStructureGeometry
                            .evaluate(assembly,scene,layout,model::typeOf,model.getWorkspace()).worldMeshes());
                }
                return meshes;
            }

            @Override
            public StageVizLayout layout() {
                return currentLayout();
            }

            @Override
            public void onSelected(String screenId) {
                selectScreen(screenId, false);
            }

            @Override
            public void beforePlacementEdit(String label) {
                model.stageVizBeforeEdit(label);
            }

            @Override
            public boolean showGizmo() {
                return Scene3DStagePanel.this.settings != null
                        && Scene3DStagePanel.this.settings.activeProfile().isStageVizGizmo();
            }

            @Override
            public void onPlacementChanged(String screenId, boolean finished) {
                if (finished) {
                    model.stageVizPlacementsEdited(currentLayout(), viewer.placementEdits());
                    syncPlacementControls();
                    viewer.reload();
                    updateWarnings();
                }
            }
        });
        setLayout(new com.vjstb.ledscheme.ui.StageLayerLayout());
        JPanel top = new JPanel(new BorderLayout());
        top.add(new ContextBar(model, false), BorderLayout.CENTER);
        add(top, BorderLayout.NORTH);
        // таймлайн контента — сворачиваемая панель над «Замечаниями», по умолчанию открыта
        this.timeline = new com.vjstb.ledscheme.ui.TimelinePanel(model, settings, () -> null, t -> {
            contentTimeSec = t;
            StageVizLayout l = currentLayout();
            if (l != null && l.isContentMode()) {
                viewer.invalidateTextures();
            }
        });
        themeDock = installWorkspace(top, panelOptions);
        viewer.putClientProperty(com.vjstb.ledscheme.ui.ThemeElementCatalog.CAPABILITY, "scene3d.view");
        warningsBar.putClientProperty("ave.theme.dock","issues");
        timeline.putClientProperty(com.vjstb.ledscheme.ui.ThemeElementCatalog.CAPABILITY, "scene3d.timeline");
        var inspectorScroll = UiKit.scrollExistingPanel(buildSidePanel());
        inspectorScroll.setPreferredSize(new Dimension(308, 0));
        add(inspectorScroll, BorderLayout.EAST);

        com.vjstb.ledscheme.service.tz.TzShotProvider.Registry.register(new com.vjstb.ledscheme.service.tz.TzShotProvider() {
            @Override
            public List<String> cameraNames() {
                StageVizLayout l = currentLayout();
                List<String> names = new ArrayList<>();
                if (l != null) {
                    for (StageVizCamera c : l.getCameras()) {
                        names.add(c.getName());
                    }
                }
                return names;
            }

            @Override
            public java.awt.image.BufferedImage render(String cameraName, boolean content, double timeSec, int w, int h) {
                return renderShot(cameraName, content, timeSec, w, h);
            }
        });
        applyContentModule();
        com.vjstb.ledscheme.service.Modules.addChangeListener(() -> SwingUtilities.invokeLater(this::applyContentModule));
        model.addListener(() -> SwingUtilities.invokeLater(this::refresh));
        // раскладка создаётся и расстановка подтягивается, когда этап реально показан (а не при старте окна)
        addHierarchyListener(e -> {
            if ((e.getChangeFlags() & HierarchyEvent.SHOWING_CHANGED) != 0) {
                if (isShowing()) {
                    refresh();
                } else {
                    timeline.setPlaying(false);
                    rememberCamera();
                }
            }
        });
    }

    private ThemeDockPanel installWorkspace(JPanel top, Map<String, PanelOption> panelOptions) {
        PanelOption timelineRule = panelOptions.get("timeline");
        PanelOption issuesRule = panelOptions.get("issues");
        if (timelineRule == null && issuesRule == null) {
            add(withFooter(viewer, withFooter(timeline, warningsBar)), BorderLayout.CENTER);
            return null;
        }

        JButton panels = new JButton(UiText.get("themeDock", "panels"));
        top.add(panels, BorderLayout.LINE_END);
        // При одном правиле сохраняем порядок: таймлайн всегда над замечаниями.
        ThemeDockPanel dock = new ThemeDockPanel(timelineRule == null ? withFooter(viewer, timeline) : viewer, panels);
        if (timelineRule != null) {
            timeline.useDockHeader();
            dock.addDock("timeline", UiText.get("sceneMediaUi", "timeline.title"), timeline, BorderLayout.SOUTH, timelineRule);
        }
        if (issuesRule != null) {
            warningsBar.useDockHeader();
            dock.addDock("issues", UiText.get("sceneMediaUi", "warnings.title"), warningsBar, BorderLayout.SOUTH, issuesRule);
        }
        add(issuesRule == null ? withFooter(dock, warningsBar) : dock, BorderLayout.CENTER);
        return dock;
    }

    private static JPanel withFooter(JComponent center, JComponent footer) {
        JPanel panel = new JPanel(new BorderLayout());
        panel.add(center, BorderLayout.CENTER);
        panel.add(footer, BorderLayout.SOUTH);
        return panel;
    }

    // ---- боковая панель ----

    private JPanel buildSidePanel() {
        for (JSpinner sp : new JSpinner[]{yawSpin, renderW, renderH}) {
            com.vjstb.ledscheme.ui.MathFields.enableExpressions(sp); // поля чисел принимают выражения
        }
        JPanel side = UiKit.vboxFixedWidth(290);
        side.setBorder(BorderFactory.createEmptyBorder(6, 6, 6, 6));

        layoutCombo.addActionListener(e -> {
            if (!syncing) {
                if (model.activeStageVizLayout() != null && layoutCombo.getSelectedItem() instanceof StageVizLayout selected) model.selectStageVizLayout(selected);
                loadLayout(true);
            }
        });
        JPanel layoutRow = new JPanel(new BorderLayout(4, 0));
        layoutRow.add(layoutCombo, BorderLayout.CENTER);
        JPanel layoutBtns = UiKit.wrappingRow(FlowLayout.LEFT, 2, 0);
        JButton add = new JButton("+");
        add.setToolTipText(UiText.get("sceneMediaUi", "scene.newLayout"));
        add.addActionListener(e -> onAddLayout());
        JButton rename = new JButton(UiText.get("sceneMediaUi", "scene.rename"));
        rename.addActionListener(e -> onRenameLayout());
        JButton dup = new JButton(UiText.get("sceneMediaUi", "scene.duplicate"));
        dup.addActionListener(e -> onDuplicateLayout());
        JButton del = new JButton("✕");
        del.setToolTipText(UiText.get("sceneMediaUi", "scene.deleteLayout"));
        del.addActionListener(e -> onDeleteLayout());
        layoutBtns.add(add);
        layoutBtns.add(rename);
        layoutBtns.add(dup);
        layoutBtns.add(del);
        JPanel layoutBox = UiKit.vbox();
        layoutBox.add(layoutRow);
        layoutBox.add(layoutBtns);
        side.add(UiKit.dynamicSection(UiText.get("sceneMediaUi", "scene.layout"), layoutBox));

        screenList.setCellRenderer(new DefaultListCellRenderer() {
            @Override
            public Component getListCellRendererComponent(JList<?> list, Object value, int index, boolean sel, boolean focus) {
                Screen s = (Screen) value;
                StageVizLayout l = currentLayout();
                StageVizPlacement p = l != null ? l.placementFor(s.getId()) : null;
                String text = p != null && !p.isVisible()
                        ? UiText.get("sceneMediaUi", "scene.hidden", s.getName()) : s.getName();
                return super.getListCellRendererComponent(list, text, index, sel, focus);
            }
        });
        screenList.addListSelectionListener(e -> {
            if (!e.getValueIsAdjusting() && !syncing) {
                Screen s = screenList.getSelectedValue();
                selectScreen(s != null ? s.getId() : null, true);
            }
        });
        JScrollPane listScroll = new JScrollPane(screenList);
        listScroll.setPreferredSize(new Dimension(260, 130));
        side.add(UiKit.section(UiText.get("sceneMediaUi", "scene.screens"), listScroll));

        JPanel pos = UiKit.vbox();
        pos.add(UiKit.formRow(UiText.get("sceneMediaUi", "scene.x"), xSpin));
        pos.add(UiKit.formRow(UiText.get("sceneMediaUi", "scene.bottomHeight"), ySpin));
        pos.add(UiKit.formRow(UiText.get("sceneMediaUi", "scene.depth"), zSpin));
        pos.add(UiKit.formRow(UiText.get("sceneMediaUi", "scene.yaw"), yawSpin));
        pos.add(visibleCheck);
        JButton params = new JButton(UiText.get("sceneMediaUi", "scene.screenSettings"));
        params.setToolTipText(UiText.get("sceneMediaUi", "scene.screenSettingsHint"));
        params.addActionListener(e -> {
            // выбор мог прийти из 3D-вида (а не из списка) — берём по id выбранного, а не по выделению в списке
            Scene scene = model.getCurrentScene();
            if (scene != null && selectedId != null) {
                for (Screen s : model.screensWithSurfaces(scene)) {
                    if (s.getId().equals(selectedId)) {
                        openScreenParams.accept(s);
                        return;
                    }
                }
            }
        });
        pos.add(params);
        side.add(UiKit.section(UiText.get("sceneMediaUi", "scene.position"), pos));
        for (JSpinner sp : new JSpinner[]{xSpin, ySpin, zSpin, yawSpin}) {
            sp.addChangeListener(e -> onPlacementSpinner());
        }
        visibleCheck.addActionListener(e -> onPlacementSpinner());

        JPanel view = UiKit.vbox();
        view.add(maskCheck);
        view.add(contentCheck);
        view.add(labelsCheck);
        maskCheck.addActionListener(e -> onViewFlags());
        contentCheck.addActionListener(e -> onViewFlags());
        labelsCheck.addActionListener(e -> onViewFlags());
        side.add(UiKit.section(UiText.get("sceneMediaUi", "scene.view"), view));
        JButton mappingsBtn = new JButton(UiText.get("sceneMediaUi", "scene.mappings"));
        mappingsBtn.setToolTipText(UiText.get("sceneMediaUi", "scene.mappingsHint"));
        mappingsBtn.addActionListener(e -> {
            if (mappingDialog == null) {
                mappingDialog = new com.vjstb.ledscheme.ui.MappingEditorDialog(SwingUtilities.getWindowAncestor(this), model, settings);
            }
            mappingDialog.open(null);
        });
        mappingsSection = UiKit.section(UiText.get("sceneMediaUi", "scene.contentMappings"), mappingsBtn);
        side.add(mappingsSection);
        mappingsBtn.putClientProperty(com.vjstb.ledscheme.ui.ThemeElementCatalog.CAPABILITY, "scene3d.mapping");

        JPanel cams = UiKit.vbox();
        cams.add(cameraCombo);
        JPanel camBtns = UiKit.wrappingRow(FlowLayout.LEFT, 2, 0);
        JButton saveCam = new JButton(UiText.get("sceneMediaUi", "scene.saveView"));
        saveCam.addActionListener(e -> onSaveCamera());
        JButton delCam = new JButton("✕");
        delCam.setToolTipText(UiText.get("sceneMediaUi", "scene.deleteView"));
        delCam.addActionListener(e -> onDeleteCamera());
        JButton frame = new JButton(UiText.get("sceneMediaUi", "scene.frameAll"));
        frame.addActionListener(e -> viewer.frameAll());
        camBtns.add(saveCam);
        camBtns.add(delCam);
        camBtns.add(frame);
        cams.add(camBtns);
        cameraCombo.addActionListener(e -> {
            if (!syncing && cameraCombo.getSelectedItem() instanceof StageVizCamera c) {
                viewer.setCamera(c.copy());
            }
        });
        cameraCombo.setRenderer(new DefaultListCellRenderer() {
            @Override
            public Component getListCellRendererComponent(JList<?> list, Object value, int index, boolean sel, boolean focus) {
                return super.getListCellRendererComponent(list,
                        value instanceof StageVizCamera c ? c.getName() : UiText.get("sceneMediaUi", "scene.savedViews"), index, sel, focus);
            }
        });
        side.add(UiKit.dynamicSection(UiText.get("sceneMediaUi", "scene.views"), cams));

        JPanel render = UiKit.vbox();
        JPanel size = UiKit.wrappingRow(FlowLayout.LEFT, 4, 0);
        size.add(renderW);
        size.add(new JLabel("×"));
        size.add(renderH);
        size.add(new JLabel("px"));
        render.add(size);
        JPanel rb = UiKit.wrappingRow(FlowLayout.LEFT, 2, 0);
        JButton one = new JButton(UiText.get("sceneMediaUi", "scene.renderView"));
        one.addActionListener(e -> onRender(false));
        JButton all = new JButton(UiText.get("sceneMediaUi", "scene.allViews"));
        all.addActionListener(e -> onRender(true));
        rb.add(one);
        rb.add(all);
        render.add(rb);
        side.add(UiKit.dynamicSection(UiText.get("sceneMediaUi", "scene.renderPng"), render));

        statusLabel.setForeground(com.vjstb.ledscheme.ui.Palette.MUTED);
        side.add(statusLabel);
        side.add(Box.createVerticalGlue());
        return side;
    }

    // ---- данные ----

    /** Detached export layout for scenes whose 3D tab has never been opened. */
    private StageVizLayout shotLayout;

    private StageVizLayout currentLayout() {
        if (shotLayout != null) return shotLayout;
        if (model.activeStageVizLayout() != null) return model.activeStageVizLayout();
        Object sel = layoutCombo.getSelectedItem();
        if (sel instanceof StageVizLayout l && model.stageVizLayouts().contains(l)) {
            return l;
        }
        List<StageVizLayout> all = model.stageVizLayouts();
        return all.isEmpty() ? null : all.get(0);
    }

    private double screenWidthMm(Screen s) {
        CabinetType t = model.typeOf(s);
        return t == null ? 0 : model.sceneGeometry(s).widthMm();
    }

    private List<StageViz3DPanel.Item> buildItems() {
        return com.vjstb.ledscheme.ui.StageVizSceneItems.build(model, model.getCurrentScene(), currentLayout(),
                () -> contentTimeSec, TEXTURE_MAX_PX, CONTENT_TEXTURE_MAX_PX);
    }

    /** Текстура экрана в режиме «Контент»: кадр слоёв поверх чёрного, в размере маски экрана (не больше лимита текстуры). */
    private java.awt.image.BufferedImage contentTexture(Screen s, CabinetType t) {
        com.vjstb.ledscheme.service.MaskGeometry geo = com.vjstb.ledscheme.service.MaskGeometry.of(s, t, model.getWorkspace());
        double k = Math.min(1.0, CONTENT_TEXTURE_MAX_PX / (double) Math.max(1, Math.max(geo.width(), geo.height())));
        java.awt.image.BufferedImage frame = model.contentFrame(s, contentTimeSec, k);
        return StageVizTextures.contentOnBlack(frame, (int) Math.round(geo.width() * k), (int) Math.round(geo.height() * k));
    }

    /**
     * Кадр сцены для блока «Превью 3D-сцены» в ТЗ на контент ({@code service.tz.TzShotProvider}): ракурс по имени (иначе
     * текущий), контент слоёв или маски на экранах, момент таймлайна. Режим контента и время на время рендера подменяются
     * и возвращаются; рендер идёт в потоке интерфейса, как и «Рендер превью».
     */
    private java.awt.image.BufferedImage renderShot(String cameraName, boolean content, double timeSec, int w, int h) {
        final java.awt.image.BufferedImage[] out = new java.awt.image.BufferedImage[1];
        final RuntimeException[] err = new RuntimeException[1];
        Runnable job = () -> {
            StageVizLayout l = currentLayout();
            Scene scene = model.getCurrentScene();
            boolean temporary = l == null && scene != null;
            if (temporary) {
                l = new StageVizLayout("");
                for (Screen screen : scene.getScreens()) if (model.typeOf(screen) != null)
                    l.getPlacements().add(com.vjstb.ledscheme.service.PrerigLayouts.placement(screen, model.typeOf(screen), model.getWorkspace()));
                StageVizLayouts.syncWithScreens(l, model.screensWithSurfaces(scene), this::screenWidthMm);
                shotLayout = l;
            }
            if (l == null) {
                err[0] = new IllegalStateException(UiText.get("sceneMediaUi", "scene.missingLayout"));
                return;
            }
            if (l.getPlacements().isEmpty() && !model.getCurrentScene().getScreens().isEmpty()) {
                shotLayout = null;
                err[0] = new IllegalStateException(UiText.get("sceneMediaUi", "scene.missingPositions"));
                return;
            }
            boolean oldContent = l.isContentMode();
            double oldTime = contentTimeSec;
            StageVizCamera oldCamera = viewer.getCamera();
            try {
                viewer.reload(); // панель могла ни разу не показываться: подтянуть экраны и раскладку без побочных правок сцены
                if (temporary) viewer.frameAll();
                viewer.invalidateTextures();
                StageVizCamera cam = null;
                if (cameraName != null && !cameraName.isBlank()) {
                    for (StageVizCamera c : l.getCameras()) {
                        if (cameraName.equals(c.getName())) {
                            cam = c;
                        }
                    }
                }
                if (cam == null) {
                    cam = viewer.getCamera();
                }
                l.setContentMode(content);
                contentTimeSec = timeSec;
                out[0] = viewer.renderImage(cam, w, h);
            } catch (RuntimeException e) {
                err[0] = e;
            } finally {
                l.setContentMode(oldContent);
                contentTimeSec = oldTime;
                if (temporary) { shotLayout = null; viewer.reload(); viewer.setCamera(oldCamera); }
                viewer.invalidateTextures(); // живая панель вернётся к своим текстурам
            }
        };
        if (SwingUtilities.isEventDispatchThread()) {
            job.run();
        } else {
            try {
                SwingUtilities.invokeAndWait(job);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new IllegalStateException(UiText.get("sceneMediaUi", "scene.renderInterrupted"));
            } catch (java.lang.reflect.InvocationTargetException e) {
                throw new IllegalStateException(e.getCause() != null ? e.getCause().getMessage() : e.getMessage());
            }
        }
        if (err[0] != null) {
            throw err[0];
        }
        return out[0];
    }

    /** Пересчитывает полосу «Замечания» по текущей раскладке и экранам сцены. */
    private void updateWarnings() {
        StageVizLayout layout = currentLayout();
        Scene scene = model.getCurrentScene();
        if (layout == null || scene == null) {
            warningsBar.setWarnings(List.of());
            return;
        }
        List<StageVizChecks.Item> items = new ArrayList<>();
        for (Screen s : model.screensWithSurfaces(scene)) {
            CabinetType t = model.typeOf(s);
            StageVizPlacement p = layout.placementFor(s.getId());
            if (t == null || p == null) {
                continue;
            }
            StageVizCabinetLayout.Layout lay = model.sceneGeometry(s);
            items.add(StageVizChecks.item(s.getId(),s.getName(),p,lay));
        }
        warningsBar.setWarnings(StageVizChecks.check(layout, items));
    }

    /** Перечитывает проект: список раскладок, экраны, размещения; создаёт первую раскладку, если её нет. */
    private void refresh() {
        if (ensuring || !isShowing()) {
            return;
        }
        Scene scene = model.getCurrentScene();
        if (scene == null) {
            statusLabel.setText(UiText.get("sceneMediaUi", "scene.selectScene"));
            viewer.reload();
            return;
        }
        if (model.activeStageVizLayout() != null) model.ensureSceneSpace();
        if (scene.getStageVizLayouts().isEmpty() && !model.screensWithSurfaces(scene).isEmpty()) {
            ensuring = true;
            try {
                model.addStageVizLayout("");
            } finally {
                ensuring = false;
            }
        }
        syncing = true;
        try {
            StageVizLayout keep = currentLayout();
            layoutCombo.setModel(new DefaultComboBoxModel<>(model.stageVizLayouts().toArray(new StageVizLayout[0])));
            layoutCombo.setRenderer(new DefaultListCellRenderer() {
                @Override
                public Component getListCellRendererComponent(JList<?> list, Object value, int index, boolean sel, boolean focus) {
                    return super.getListCellRendererComponent(list,
                            value instanceof StageVizLayout l ? l.getName() : "—", index, sel, focus);
                }
            });
            layoutCombo.setSelectedItem(keep);
            if (layoutCombo.getSelectedItem() == null && layoutCombo.getItemCount() > 0) {
                layoutCombo.setSelectedIndex(0);
            }
        } finally {
            syncing = false;
        }
        loadLayout(!scene.getId().equals(shownSceneId));
        shownSceneId = scene.getId();
    }

    /** Подгружает выбранную раскладку в элементы и 3D-вид; {@code resetCamera} — взять сохранённую камеру. */
    private void loadLayout(boolean resetCamera) {
        StageVizLayout layout = currentLayout();
        if (layout == null || !java.util.Objects.equals(shownLayoutId, layout.getId())) {
            spinnerEditOpen = false;
            spinnerEditTimer.stop();
        }
        Scene scene = model.getCurrentScene();
        syncing = true;
        try {
            javax.swing.DefaultListModel<Screen> lm = (javax.swing.DefaultListModel<Screen>) screenList.getModel();
            lm.clear();
            if (scene != null) {
                for (Screen s : model.screensWithSurfaces(scene)) {
                    lm.addElement(s);
                }
            }
            if (layout != null && scene != null) {
                if (StageVizLayouts.syncWithScreens(layout, model.screensWithSurfaces(scene), this::screenWidthMm)) {
                    model.stageVizLayoutEdited();
                }
                maskCheck.setSelected(layout.isMaskOverlay());
                contentCheck.setSelected(layout.isContentMode()
                        && com.vjstb.ledscheme.service.Modules.isEnabled(com.vjstb.ledscheme.service.Modules.CONTENT_PREVIEW));
                labelsCheck.setSelected(layout.isShowLabels());
                cameraCombo.setModel(new DefaultComboBoxModel<>(layout.getCameras().toArray(new StageVizCamera[0])));
                cameraCombo.setSelectedItem(null);
            }
        } finally {
            syncing = false;
        }
        if (layout != null && (layout.isContentMode() || !java.util.Objects.equals(shownLayoutId, layout.getId()))) viewer.invalidateTextures();
        viewer.invalidateTextures(textureChanges.changed(model, scene == null ? List.of() : model.screensWithSurfaces(scene)));
        shownLayoutId = layout == null ? null : layout.getId();
        viewer.reload();
        if (layout != null && resetCamera) {
            if (layout.getLastCamera() != null) {
                viewer.setCamera(layout.getLastCamera().copy());
            } else {
                viewer.frameAll();
            }
        }
        selectScreen(selectedId, true);
        updateWarnings();
    }

    private void rememberCamera() {
        StageVizLayout l = currentLayout();
        if (l != null && viewer.isAvailable()) {
            l.setLastCamera(viewer.getCamera());
            model.stageVizLayoutEdited();
        }
    }

    // ---- выбор и положение ----

    private void selectScreen(String screenId, boolean fromList) {
        selectedId = screenId;
        syncing = true;
        try {
            Screen found = null;
            Scene scene = model.getCurrentScene();
            if (scene != null && screenId != null) {
                for (Screen s : model.screensWithSurfaces(scene)) {
                    if (s.getId().equals(screenId)) {
                        found = s;
                    }
                }
            }
            if (found != null) {
                // поверхности приходят в список новыми временными экранами при каждой перестройке — ищем по id, не по ссылке
                javax.swing.DefaultListModel<Screen> lm = (javax.swing.DefaultListModel<Screen>) screenList.getModel();
                int idx = -1;
                for (int i = 0; i < lm.size(); i++) {
                    if (lm.get(i).getId().equals(screenId)) {
                        idx = i;
                    }
                }
                if (idx >= 0) {
                    screenList.setSelectedIndex(idx);
                    screenList.ensureIndexIsVisible(idx);
                } else {
                    screenList.clearSelection();
                }
            } else {
                screenList.clearSelection();
            }
        } finally {
            syncing = false;
        }
        viewer.setSelected(screenId);
        syncPlacementControls();
    }

    private StageVizPlacement selectedPlacement() {
        StageVizLayout l = currentLayout();
        return l != null && selectedId != null ? l.placementFor(selectedId) : null;
    }

    private void syncPlacementControls() {
        StageVizPlacement p = selectedPlacement();
        syncing = true;
        try {
            boolean has = p != null;
            for (JSpinner sp : new JSpinner[]{xSpin, ySpin, zSpin, yawSpin}) {
                sp.setEnabled(has);
            }
            visibleCheck.setEnabled(has);
            if (has) {
                xSpin.setValue(p.getXMm() / 1000.0);
                ySpin.setValue(p.getYMm() / 1000.0);
                zSpin.setValue(p.getZMm() / 1000.0);
                yawSpin.setValue(StageVizMath.normalizeDeg(p.getYawDeg()));
                visibleCheck.setSelected(p.isVisible());
            }
        } finally {
            syncing = false;
        }
        screenList.repaint();
    }

    private void onPlacementSpinner() {
        StageVizPlacement p = selectedPlacement();
        if (syncing || p == null) {
            return;
        }
        if (!spinnerEditOpen) {
            spinnerEditOpen = true;
            model.stageVizBeforeEdit(UiText.get("sceneMediaUi", "scene.editPosition"));
        }
        spinnerEditTimer.setRepeats(false);
        spinnerEditTimer.restart();
        p = p.copy();
        p.setXMm(((Number) xSpin.getValue()).doubleValue() * 1000);
        p.setYMm(((Number) ySpin.getValue()).doubleValue() * 1000);
        p.setZMm(((Number) zSpin.getValue()).doubleValue() * 1000);
        p.setYawDeg(((Number) yawSpin.getValue()).doubleValue());
        p.setVisible(visibleCheck.isSelected());
        model.stageVizPlacementsEdited(currentLayout(), Map.of(p.getScreenId(),p));
        viewer.reload();
        screenList.repaint();
        updateWarnings();
    }

    /** Всё, что относится к КОНТЕНТУ (таймлайн, слои, маппинги, показ контента на экранах), принадлежит модулю «Контент
     *  превью»; в «3D-сцене» без него остаются экраны, маски и камера (запрос 2026-11-16: «в превью мы наблюдаем экраны и
     *  маски на них, всё остальное относится к контенту»). */
    private void applyContentModule() {
        boolean on = com.vjstb.ledscheme.service.Modules.isEnabled(com.vjstb.ledscheme.service.Modules.CONTENT_PREVIEW);
        timeline.setVisible(on);
        if (themeDock != null) {
            themeDock.setDockAvailable("timeline", on);
        }
        contentCheck.setVisible(on);
        if (mappingsSection != null) {
            mappingsSection.setVisible(on);
        }
        if (!on) {
            StageVizLayout l = currentLayout();
            if (l != null && l.isContentMode()) {
                l.setContentMode(false);
                contentCheck.setSelected(false);
                viewer.invalidateTextures();
                viewer.reload();
            }
        }
        revalidate();
        repaint();
    }

    private void onViewFlags() {
        StageVizLayout l = currentLayout();
        if (syncing || l == null) {
            return;
        }
        l.setMaskOverlay(maskCheck.isSelected());
        l.setContentMode(contentCheck.isSelected());
        l.setShowLabels(labelsCheck.isSelected());
        viewer.invalidateTextures();
        viewer.reload();
        updateWarnings();
        model.stageVizLayoutEdited();
    }

    // ---- раскладки ----

    private void onAddLayout() {
        if (model.getCurrentScene() == null) {
            return;
        }
        StageVizLayout l = model.addStageVizLayout("");
        refreshAndSelect(l);
    }

    private void onRenameLayout() {
        StageVizLayout l = currentLayout();
        if (l == null) {
            return;
        }
        String name = JOptionPane.showInputDialog(this, UiText.get("sceneMediaUi", "scene.layoutName"), l.getName());
        if (name != null) {
            model.renameStageVizLayout(l, name);
            refreshAndSelect(l);
        }
    }

    private void onDuplicateLayout() {
        StageVizLayout l = currentLayout();
        if (l != null) {
            refreshAndSelect(model.duplicateStageVizLayout(l));
        }
    }

    private void onDeleteLayout() {
        StageVizLayout l = currentLayout();
        if (l == null || JOptionPane.showConfirmDialog(this, UiText.get("sceneMediaUi", "scene.confirmDelete", l.getName()),
                UiText.get("sceneMediaUi", "scene.deleteTitle"), JOptionPane.OK_CANCEL_OPTION) != JOptionPane.OK_OPTION) {
            return;
        }
        model.deleteStageVizLayout(l);
        refreshAndSelect(null);
    }

    private void refreshAndSelect(StageVizLayout l) {
        if (l != null && model.activeStageVizLayout() != null) model.selectStageVizLayout(l);
        refresh();
        if (l != null) {
            syncing = true;
            layoutCombo.setSelectedItem(l);
            syncing = false;
            loadLayout(true);
        }
    }

    // ---- ракурсы и рендер ----

    private void onSaveCamera() {
        StageVizLayout l = currentLayout();
        if (l == null || !viewer.isAvailable()) {
            return;
        }
        String name = JOptionPane.showInputDialog(this, UiText.get("sceneMediaUi", "scene.viewName"), UiText.get("sceneMediaUi", "scene.defaultViewName", l.getCameras().size() + 1));
        if (name == null || name.isBlank()) {
            return;
        }
        StageVizCamera c = viewer.getCamera();
        c.setName(name.trim());
        l.getCameras().add(c);
        model.stageVizLayoutEdited();
        syncing = true;
        cameraCombo.setModel(new DefaultComboBoxModel<>(l.getCameras().toArray(new StageVizCamera[0])));
        cameraCombo.setSelectedItem(c);
        syncing = false;
    }

    private void onDeleteCamera() {
        StageVizLayout l = currentLayout();
        if (l != null && cameraCombo.getSelectedItem() instanceof StageVizCamera c) {
            l.getCameras().remove(c);
            model.stageVizLayoutEdited();
            syncing = true;
            cameraCombo.setModel(new DefaultComboBoxModel<>(l.getCameras().toArray(new StageVizCamera[0])));
            cameraCombo.setSelectedItem(null);
            syncing = false;
        }
    }

    private void onRender(boolean allCameras) {
        StageVizLayout l = currentLayout();
        if (l == null) {
            return;
        }
        if (!viewer.isAvailable()) {
            JOptionPane.showMessageDialog(this, UiText.get("sceneMediaUi", "scene.unavailable"));
            return;
        }
        int w = ((Number) renderW.getValue()).intValue();
        int h = ((Number) renderH.getValue()).intValue();
        boolean english = settings != null && settings.getSettings().isEnglishExportNames();
        JFileChooser fc = new JFileChooser();
        if (allCameras) {
            if (l.getCameras().isEmpty()) {
                JOptionPane.showMessageDialog(this, UiText.get("sceneMediaUi", "scene.noViews"));
                return;
            }
            fc.setFileSelectionMode(JFileChooser.DIRECTORIES_ONLY);
            fc.setDialogTitle(UiText.get("sceneMediaUi", "scene.previewFolder"));
        } else {
            fc.setSelectedFile(new File(previewName(l.getName(), english) + ".png"));
            fc.setDialogTitle(UiText.get("sceneMediaUi", "scene.savePreview"));
        }
        if (fc.showSaveDialog(this) != JFileChooser.APPROVE_OPTION) {
            return;
        }
        setCursor(java.awt.Cursor.getPredefinedCursor(java.awt.Cursor.WAIT_CURSOR));
        try {
            if (allCameras) {
                java.util.Set<String> used = new java.util.HashSet<>();
                String layoutName = previewName(l.getName(), english);
                for (StageVizCamera c : l.getCameras()) {
                    String base = layoutName + " - " + previewName(c.getName(), english);
                    String candidate = base;
                    for (int i = 2; !used.add(candidate.toLowerCase(java.util.Locale.ROOT)); i++) {
                        candidate = base + " " + i;
                    }
                    write(viewer.renderImage(c, w, h), new File(fc.getSelectedFile(),
                            candidate + ".png"));
                }
                statusLabel.setText(UiText.get("sceneMediaUi", "scene.renderedAll", l.getCameras().size(), fc.getSelectedFile()));
            } else {
                File f = fc.getSelectedFile();
                if (!f.getName().toLowerCase().endsWith(".png")) {
                    f = new File(f.getPath() + ".png");
                }
                write(viewer.renderImage(viewer.getCamera(), w, h), f);
                statusLabel.setText(UiText.get("sceneMediaUi", "scene.saved", f));
            }
        } catch (Exception ex) {
            JOptionPane.showMessageDialog(this, UiText.get("sceneMediaUi", "scene.renderFailed", ex.getMessage()), UiText.get("sceneMediaUi", "scene.render"),
                    JOptionPane.ERROR_MESSAGE);
        } finally {
            setCursor(java.awt.Cursor.getDefaultCursor());
        }
    }

    private static void write(BufferedImage img, File f) throws java.io.IOException {
        if (f.getParentFile() != null) {
            f.getParentFile().mkdirs();
        }
        ImageIO.write(img, "png", f);
    }

    private static String previewName(String name, boolean english) {
        return name == null || name.isBlank() ? OutputPaths.term(english, "3D-сцена", "3D scene")
                : OutputPaths.name(name, english);
    }

    private static JSpinner metersSpinner(double min, double max) {
        JSpinner sp = new JSpinner(new SpinnerNumberModel(0.0, min, max, 0.1));
        com.vjstb.ledscheme.ui.MathFields.enableExpressions(sp);
        return sp;
    }

    @Override
    public String stageId() {
        return com.vjstb.ledscheme.ui.StageSwitcher.SCENE_3D;
    }

    @Override
    public String requiredModule() {
        return com.vjstb.ledscheme.service.Modules.SCENE_3D;
    }
    @Override public boolean isOptimizedDrawingEnabled() {
        return !com.vjstb.ledscheme.ui.StageLayerLayout.hasLayers(this);
    }
}
