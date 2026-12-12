package com.vjstb.ledscheme.ui.stage;

import com.vjstb.ledscheme.i18n.UiText;
import com.vjstb.ledscheme.ui.OutputPaths;

import com.vjstb.ledscheme.model.PowerChain;
import com.vjstb.ledscheme.model.Scene;
import com.vjstb.ledscheme.model.SchemaMode;
import com.vjstb.ledscheme.model.Screen;
import com.vjstb.ledscheme.service.AppModel;
import com.vjstb.ledscheme.service.ChainLinks;
import com.vjstb.ledscheme.service.ChainUnits;
import com.vjstb.ledscheme.service.ScreenLogic;
import com.vjstb.ledscheme.service.ScreenStats;
import com.vjstb.ledscheme.ui.CanvasPanel;
import com.vjstb.ledscheme.ui.ChainInteractionController;
import com.vjstb.ledscheme.ui.ChainPatterns;
import com.vjstb.ledscheme.ui.ContextBar;
import com.vjstb.ledscheme.ui.Palette;
import com.vjstb.ledscheme.ui.RadialMenu;
import com.vjstb.ledscheme.ui.CornerPreviewHost;
import com.vjstb.ledscheme.ui.SceneCanvasPanel;
import com.vjstb.ledscheme.ui.SchemaPanel;
import com.vjstb.ledscheme.ui.UiKit;
import com.vjstb.ledscheme.ui.receiver.PowerSuppliesView;
import java.awt.BorderLayout;
import java.awt.CardLayout;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.GridLayout;
import java.util.List;
import javax.swing.BorderFactory;
import javax.swing.BoxLayout;
import javax.swing.ButtonGroup;
import javax.swing.JButton;
import javax.swing.JCheckBox;
import javax.swing.JLabel;
import javax.swing.JLayeredPane;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JSplitPane;
import javax.swing.JToggleButton;

/** Этап «Питание»: холст + построение цепочек расключения питания по фазам L1/L2/L3,
 *  либо (по переключателю) общая yEd-подобная схема питания площадки. */
public class PowerStagePanel extends JPanel implements com.vjstb.ledscheme.ui.StagePanel {

    private static final String VIEW_SUPPLIES = "supplies";
    private static final String VIEW_CHAIN = "chain";
    private static final String VIEW_SCHEMA = "schema";

    private final AppModel model;
    /** Экран, который показывает эта панель (выбранный в модели или закреплённый оболочкой «Рабочие столы»). */
    private final com.vjstb.ledscheme.ui.ScreenSource screens;
    private final CanvasPanel canvas;
    private final ChainInteractionController chainCtrl;
    private final CardLayout viewCards = new CardLayout();
    private final JPanel viewContainer = new JPanel(viewCards);
    private final SchemaPanel schemaPanel;
    /** Вид «Блоки питания» (docs/receiver-cards/PLAN.md, D2): кнопка видна, только если в сцене есть модульный
     *  экран; стоит ПЕРЕД «Расключением экрана». Содержимое вида — {@link PowerSuppliesView} (трек C). */
    private final JToggleButton suppliesViewBtn = new JToggleButton(UiText.get("stageWiring", "supplies"));
    private final PowerSuppliesView suppliesView;
    /** Подсказка D26: клик по модулю без блока — в цепочку не идёт, ведёт в вид «Блоки питания». */
    private final JPanel moduleHintBar = UiKit.wrappingRow(FlowLayout.LEFT, 8, 2);
    private javax.swing.Timer moduleHintTimer;
    private final JToggleButton chainViewBtn = new JToggleButton(UiText.get("stageWiring", "screen.routing"), true);
    private final JToggleButton schemaViewBtn = new JToggleButton(UiText.get("stageWiring", "power.diagram"));
    /** Верхняя строка «Проект / Сцена / Экран|Схема» — в виде общей схемы показывает
     *  «Схема:» вместо «Экран:» (запрос 2026-09-30, несколько схем на сцену). */
    private final ContextBar contextBar;
    private final JCheckBox showAllScreens = new JCheckBox(UiText.get("stageWiring", "scene.showAll"));
    private final JToggleButton quickConnectBtn = new JToggleButton(UiText.get("stageWiring", "quick.toggle"));
    private final JButton exportSchemeBtn = new JButton(UiText.get("stageWiring", "diagram.export"));
    private final SceneCanvasPanel sceneOverview;
    private final JScrollPane canvasScroll;
    private final com.vjstb.ledscheme.settings.SettingsManager settings;
    private final SceneCanvasPanel cornerPreview;
    private final CornerPreviewHost cornerPreviewHost;

    /** Размер корнер-виджета по умолчанию (дальше его тянут мышью, см. CornerPreviewHost). */
    private static final int CORNER_W = 260;
    private static final int CORNER_H = 170;

    private JPanel phaseRowPanel;
    private com.vjstb.ledscheme.ui.SegmentedControl phaseSeg;
    private final JToggleButton phase1 = new JToggleButton("L1");
    private final JToggleButton phase2 = new JToggleButton("L2");
    private final JToggleButton phase3 = new JToggleButton("L3");
    private final JPanel chainListPanel = new JPanel();
    private javax.swing.JComponent chainsSection;
    private javax.swing.JComponent statsSection;

    private final JLabel statCabinetType = new JLabel("—");
    private final JLabel statRes = new JLabel("—");
    private final JLabel statSize = new JLabel("—");
    private final JLabel statCount = new JLabel("—");
    private final JLabel statPower = new JLabel("—");
    private final JLabel statWeight = new JLabel("—");
    private final JLabel statPhases = new JLabel();
    private javax.swing.JComponent sceneStatsSection;
    private final JLabel sceneStatScreens = new JLabel("—");
    private final JLabel sceneStatCount = new JLabel("—");
    private final JLabel sceneStatPower = new JLabel("—");
    private final JLabel sceneStatWeight = new JLabel("—");
    private final JLabel sceneStatPhases = new JLabel();
    private final JCheckBox phaseImbalanceEnabled = new JCheckBox(UiText.get("stageWiring", "balance.enabled"));
    private final javax.swing.JSpinner phaseImbalanceThreshold = new javax.swing.JSpinner(
            new javax.swing.SpinnerNumberModel(10.0, 0.0, 200.0, 0.1));
    private final JLabel statBalance = new JLabel();
    private final JLabel sceneStatBalance = new JLabel();
    private boolean updatingBalanceControls;

    public PowerStagePanel(AppModel model, com.vjstb.ledscheme.settings.SettingsManager settings) {
        this.model = model;
        this.screens = new com.vjstb.ledscheme.ui.ScreenSource(model);
        this.settings = settings;
        this.contextBar = new ContextBar(model, true);
        this.contextBar.setScreenSource(screens);
        this.chainCtrl = new ChainInteractionController(model, this::refresh);
        this.chainCtrl.setScreenSource(screens);
        // Клик по непрописанному кабинету сам начинает цепочку для ТЕКУЩЕЙ выбранной
        // фазы — кнопка фазы (или хоткей 1/2/3) только выбирает цель, не запускает
        // построение сама по себе (см. selectPhase ниже).
        this.chainCtrl.setStarter(cabId -> {
            Screen scr = screens.get();
            if (scr == null) {
                return null;
            }
            // По ВСЕЙ сцене, а не только этому экрану — силовая цепочка тоже может
            // физически продолжаться с одного экрана на другой (см. Task #64).
            if (model.isCabinetWiredForPower(cabId)) {
                return null;
            }
            int phase = model.getActivePhase();
            return ids -> model.addPowerChain(phase, ids);
        });
        // Баг-репорт: "выделение не только залезло на ячейки из другой цепочки, но
        // и включило их в текущую" — та же проверка занятости, что и при СТАРТЕ
        // цепочки выше, теперь применяется и к каждому кабинету, добавляемому по
        // ходу построения (клик/протяжка/стрелки) — см. javadoc setOccupancyCheck.
        this.chainCtrl.setOccupancyCheck(model::isCabinetWiredForPower);
        this.chainCtrl.setOnCommitError(msg ->
                JOptionPane.showMessageDialog(this, msg, UiText.get("stageWiring", "chain.finishError"),
                        JOptionPane.ERROR_MESSAGE));
        // Модульный экран: клик по модулю = его блок питания; модуль без блока в цепочку не попадает (D26).
        this.chainCtrl.setUnitMode(ChainUnits.Mode.POWER, mode -> showModuleHint());
        this.suppliesView = new PowerSuppliesView(model, settings);
        this.suppliesView.setScreenSource(screens);
        this.canvas = new CanvasPanel(model, settings, chainCtrl, com.vjstb.ledscheme.model.CanvasKind.POWER);
        this.canvas.setScreenSource(screens);
        // «Быстрое подключение» (как в NovaLCT) — протяжка выделяет прямоугольную
        // область кабинетов, радиальное меню выбирает шаблон серпантина, скрытые и
        // уже занятые кабинеты области просто выпадают из последовательности.
        this.canvas.setQuickConnectListener((rowStart, rowEnd, colStart, colEnd, screenX, screenY) ->
                showQuickConnectMenu(rowStart, rowEnd, colStart, colEnd, screenX, screenY));
        this.sceneOverview = new SceneCanvasPanel(model, settings);
        this.sceneOverview.setScreenSource(screens);
        // "Показать все экраны сцены" был только для просмотра — весь смысл режима
        // (видеть всю сцену и осознанно распределять нагрузку) требует уметь
        // прописывать активный экран прямо отсюда, не переключаясь на одиночный вид.
        this.sceneOverview.setChainController(chainCtrl);

        canvasScroll = new JScrollPane(canvas);
        canvasScroll.getVerticalScrollBar().setUnitIncrement(24);
        canvasScroll.getHorizontalScrollBar().setUnitIncrement(24);
        showAllScreens.addActionListener(e -> {
            boolean all = showAllScreens.isSelected();
            sceneOverview.setDetailMode(all, true);
            canvasScroll.setViewportView(all ? sceneOverview : canvas);
            updateCornerPreviewVisibility();
        });

        // Корнер-виджет (всегда видимый мини-обзор сцены в правом нижнем углу холста,
        // выключаемый в «Персонализации») — накладывается поверх canvasScroll через
        // JLayeredPane, а не встраивается в раскладку, чтобы не отнимать место у холста.
        cornerPreview = new SceneCanvasPanel(model, settings);
        cornerPreview.setScreenSource(screens);
        cornerPreview.setDetailMode(true, true, true);
        // Виджет только для навигации — см. SignalStagePanel/CornerPreviewHost.
        cornerPreviewHost = new CornerPreviewHost(cornerPreview, settings, CORNER_W, CORNER_H);

        JLayeredPane canvasLayered = new JLayeredPane();
        canvasLayered.setLayout(null);
        canvasLayered.add(canvasScroll, JLayeredPane.DEFAULT_LAYER);
        canvasLayered.add(cornerPreviewHost, JLayeredPane.PALETTE_LAYER);
        canvasLayered.addComponentListener(new java.awt.event.ComponentAdapter() {
            @Override
            public void componentResized(java.awt.event.ComponentEvent e) {
                canvasScroll.setBounds(0, 0, canvasLayered.getWidth(), canvasLayered.getHeight());
                cornerPreviewHost.placeInParent();
            }
        });
        settings.addListener(this::updateCornerPreviewVisibility);
        // Переключатель Вт/кВт (Персонализация) не меняет модель — без этого подписчик
        // statPower оставался бы со старым текстом до следующего model-триггерного
        // rebuild (баг-репорт: галочка включена, но «Мощность сцены» не поменялась).
        settings.addListener(this::refresh);

        JScrollPane sideScroll = new JScrollPane(buildSide());
        sideScroll.setBorder(null);
        canvas.putClientProperty(com.vjstb.ledscheme.ui.ThemeElementCatalog.CAPABILITY, "power.canvas");
        sideScroll.putClientProperty(com.vjstb.ledscheme.ui.ThemeElementCatalog.CAPABILITY, "power.chains");
        sideScroll.setMinimumSize(new Dimension(180, 100));

        JSplitPane perScreen = new JSplitPane(JSplitPane.HORIZONTAL_SPLIT, canvasLayered, sideScroll);
        perScreen.setContinuousLayout(true);
        perScreen.setResizeWeight(1.0);
        UiKit.persistentDivider(settings, "power.chainSplit", perScreen, 1.0 - (SIDE_WIDTH + 20) / 1360.0);

        schemaPanel = new SchemaPanel(model, SchemaMode.POWER, settings);
        schemaPanel.setOnScreenActivated(scr -> {
            model.selectScreen(scr);
            chainViewBtn.setSelected(true);
            contextBar.setSchemaMode(null);
            viewCards.show(viewContainer, VIEW_CHAIN);
        });

        viewContainer.add(suppliesView, VIEW_SUPPLIES);
        viewContainer.add(perScreen, VIEW_CHAIN);
        viewContainer.add(schemaPanel, VIEW_SCHEMA);
        schemaPanel.putClientProperty(com.vjstb.ledscheme.ui.ThemeElementCatalog.CAPABILITY, "power.schema");
        // CardLayout показывает ПЕРВУЮ добавленную карточку — это «Блоки питания», а выбрана кнопка «Расключение
        // экрана»: на старте этап открывался на чужом виде (и в проектах без модулей тоже).
        viewCards.show(viewContainer, VIEW_CHAIN);

        ButtonGroup viewGroup = new ButtonGroup();
        viewGroup.add(suppliesViewBtn);
        viewGroup.add(chainViewBtn);
        viewGroup.add(schemaViewBtn);
        suppliesViewBtn.addActionListener(e -> showSuppliesView());
        chainViewBtn.addActionListener(e -> {
            contextBar.setSchemaMode(null);
            viewCards.show(viewContainer, VIEW_CHAIN);
            updateSuppliesViewControls();
        });
        schemaViewBtn.addActionListener(e -> {
            if (settings.activeProfile().isPowerSchemaAutoPopulateEnabled()) {
                // Питание не идёт через порты контроллера (см. PowerChain) — вместо
                // этого autoConnect распределяет вводные кабинеты по свободным
                // разъёмам уже добавленных на схему узлов «Распределение».
                boolean autoConnect = settings.activeProfile().isPowerSocketWiringEnabled()
                        && settings.activeProfile().isPowerChainEndpointSocketsEnabled();
                model.autoPopulateSchema(SchemaMode.POWER, autoConnect);
            }
            contextBar.setSchemaMode(SchemaMode.POWER);
            viewCards.show(viewContainer, VIEW_SCHEMA);
            updateSuppliesViewControls();
        });
        quickConnectBtn.setToolTipText(UiText.get("stageWiring", "quick.tip"));
        quickConnectBtn.addActionListener(e -> canvas.setQuickConnectMode(quickConnectBtn.isSelected()));
        exportSchemeBtn.setToolTipText(UiText.get("stageWiring", "power.exportTip"));
        exportSchemeBtn.addActionListener(e -> exportCurrentScheme());
        JPanel toggleRow = UiKit.wrappingRow(FlowLayout.LEFT, 8, 2);
        toggleRow.add(suppliesViewBtn);
        toggleRow.add(chainViewBtn);
        toggleRow.add(schemaViewBtn);
        toggleRow.add(showAllScreens);
        toggleRow.add(quickConnectBtn);
        toggleRow.add(exportSchemeBtn);
        suppliesViewBtn.setVisible(false);
        suppliesViewBtn.setToolTipText(UiText.get("stageWiring", "supplies.tip"));

        JLabel hintText = new JLabel(UiText.get("stageWiring", "supplies.missing"));
        hintText.setForeground(Palette.WARN);
        JButton hintOpen = new JButton(UiText.get("stageWiring", "supplies.open"));
        hintOpen.addActionListener(e -> {
            moduleHintBar.setVisible(false);
            suppliesViewBtn.setSelected(true);
            showSuppliesView();
        });
        moduleHintBar.add(hintText);
        moduleHintBar.add(hintOpen);
        moduleHintBar.setVisible(false);

        JPanel south = new JPanel(new BorderLayout());
        south.add(toggleRow, BorderLayout.NORTH);
        south.add(moduleHintBar, BorderLayout.SOUTH);
        JPanel top = new JPanel(new BorderLayout());
        top.add(contextBar, BorderLayout.NORTH);
        top.add(south, BorderLayout.SOUTH);

        setLayout(new com.vjstb.ledscheme.ui.StageLayerLayout());
        add(top, BorderLayout.NORTH);
        add(viewContainer, BorderLayout.CENTER);

        model.addListener(this::refresh);
        refresh();
        updateCornerPreviewVisibility();
    }

    /** В виде «Блоки питания» (содержимое — трек C) нет ни «Показать все экраны», ни быстрого подключения, ни
     *  экспорта схемы расключения; во всех остальных видах всё как было. */
    private void updateSuppliesViewControls() {
        boolean supplies = suppliesViewBtn.isSelected();
        showAllScreens.setVisible(!supplies);
        quickConnectBtn.setVisible(!supplies);
        exportSchemeBtn.setVisible(!supplies);
        if (supplies || !chainViewBtn.isSelected()) {
            moduleHintBar.setVisible(false);
        }
    }

    /** Показывает вид «Блоки питания» и просит его перечитать модель (контракт с треком C). */
    private void showSuppliesView() {
        contextBar.setSchemaMode(null);
        viewCards.show(viewContainer, VIEW_SUPPLIES);
        suppliesView.refresh();
        updateSuppliesViewControls();
    }

    /** D26: модуль без блока в цепочку не попадает — подсказка с переходом в «Блоки питания», сама гаснет. */
    private void showModuleHint() {
        moduleHintBar.setVisible(true);
        if (moduleHintTimer != null) {
            moduleHintTimer.stop();
        }
        moduleHintTimer = new javax.swing.Timer(8000, e -> moduleHintBar.setVisible(false));
        moduleHintTimer.setRepeats(false);
        moduleHintTimer.start();
    }

    /** Кнопка «Блоки питания» видна, только если ВЫБРАННЫЙ экран модульный (D2); пропала — возврат в
     *  «Расключение экрана», чтобы не остаться на скрытом виде. */
    private void updateSuppliesViewAvailability() {
        // Кнопка нужна только на модульном ЭКРАНЕ: на обычном экране той же сцены вид пуст («Экран не
        // модульный»), и показывать лишнюю кнопку незачем.
        boolean modular = screens.get() != null
                && com.vjstb.ledscheme.service.ScreenModules.of(screens.get(), model.getWorkspace())
                .isModular();
        suppliesViewBtn.setVisible(modular && com.vjstb.ledscheme.service.Modules.isEnabled(com.vjstb.ledscheme.service.Modules.RECEIVERS));
        if (!modular && suppliesViewBtn.isSelected()) {
            chainViewBtn.setSelected(true);
            contextBar.setSchemaMode(null);
            viewCards.show(viewContainer, VIEW_CHAIN);
            updateSuppliesViewControls();
        } else if (modular && suppliesViewBtn.isSelected()) {
            suppliesView.refresh();
        }
    }

    /** Общая схема питания, если она сейчас показана (переключатель «Общая схема
     *  питания» выбран), иначе null — используется MainFrame для хоткея
     *  переключения инструмента Перемещение/Соединение (см. HotkeyAction
     *  .TOGGLE_SCHEMA_INTERACTION), который не должен срабатывать поверх этапа
     *  «Расключение экрана». */
    public SchemaPanel schemaPanelIfActive() {
        return schemaViewBtn.isSelected() ? schemaPanel : null;
    }

    /** Радиальное меню из 8 шаблонов серпантина (NovaLCT-style «Быстрая прописка») —
     *  выбор шаблона строит и сразу сохраняет цепочку для ТЕКУЩЕЙ выбранной фазы
     *  по всем не скрытым и ещё не занятым кабинетам выделенной области. */
    private void showQuickConnectMenu(int rowStart, int rowEnd, int colStart, int colEnd, int screenX, int screenY) {
        Screen scr = screens.get();
        if (scr == null) {
            return;
        }
        java.util.List<RadialMenu.Item> items = new java.util.ArrayList<>();
        for (ChainPatterns.Pattern pattern : ChainPatterns.Pattern.values()) {
            items.add(RadialMenu.Item.leaf(pattern.getLabel(), new com.vjstb.ledscheme.ui.ChainPatternIcon(pattern), () -> {
                java.util.List<String> ids = ChainPatterns.orderedIds(scr, rowStart, rowEnd, colStart, colEnd,
                        pattern, cabId -> !model.isCabinetWiredForPower(cabId));
                String error = chainCtrl.buildAndCommit(ids);
                if (error != null) {
                    JOptionPane.showMessageDialog(this, error, UiText.get("stageWiring", "quick.title"), JOptionPane.ERROR_MESSAGE);
                }
            }));
        }
        RadialMenu.show(canvas, screenX, screenY, items);
    }

    public ChainInteractionController chainController() {
        return chainCtrl;
    }

    public CanvasPanel canvas() {
        return canvas;
    }

    /** Кнопка «Экспорт схемы…» — сохраняет в JPEG ровно тот вид, что открыт сейчас:
     *  общую схему питания площадки (если выбран этот вид), обзор всех экранов сцены
     *  (если включено «Показать все экраны сцены») либо расключение текущего экрана.
     *  Стартовая папка и качество — те же, что у пакета документации на этапе
     *  «Вывод» (см. {@link CurrentSchemeExporter}). */
    private void exportCurrentScheme() {
        boolean english = settings.getSettings().isEnglishExportNames();
        Scene scene = model.getCurrentScene();
        if (schemaViewBtn.isSelected()) {
            com.vjstb.ledscheme.model.SchemaSheet sheet = model.currentSchemaSheet(SchemaMode.POWER);
            String name = CurrentSchemeExporter.currentSchemaFileName(scene != null ? scene.getName() : null,
                    sheet != null ? sheet.getName() : null, english);
            boolean screensAsWiring = settings.activeProfile().isSchemaScreensAsWiringDiagram();
            CurrentSchemeExporter.export(this, model, settings, name, dpiScale -> {
                com.vjstb.ledscheme.ui.SchemaCanvasPanel c =
                        new com.vjstb.ledscheme.ui.SchemaCanvasPanel(model, SchemaMode.POWER, settings);
                Dimension size = c.getPreferredSize();
                return c.renderImageWithMargin(size.width, size.height, screensAsWiring, dpiScale);
            }, (target,dpiScale) -> {
                var c = new com.vjstb.ledscheme.ui.SchemaCanvasPanel(model, SchemaMode.POWER, settings);
                Dimension size = c.getPreferredSize();
                c.writePdfWithMargin(target,size.width,size.height,screensAsWiring,dpiScale);
            });
            return;
        }
        Screen scr = screens.get();
        if (scr == null) {
            JOptionPane.showMessageDialog(this, UiText.get("stageWiring", "screen.choose"), UiText.get("stageWiring", "screen.none"),
                    JOptionPane.WARNING_MESSAGE);
            return;
        }
        if (showAllScreens.isSelected() && scene != null && scene.getScreens().size() > 1) {
            String name = scene.getName() + " " + OutputPaths.term(english, "Все экраны Сила", "All screens Power");
            CurrentSchemeExporter.export(this, model, settings, name, dpiScale -> {
                SceneCanvasPanel overview = new SceneCanvasPanel(model, settings);
                overview.setDetailMode(true, true, false);
                Dimension size = overview.getPreferredSize();
                return overview.renderImageWithLegend(size.width, size.height, dpiScale);
            });
            return;
        }
        com.vjstb.ledscheme.model.CabinetType type = model.typeOf(scr);
        java.util.List<PowerChain> pc = model.powerChainsTouchingScreen(scr);
        java.util.List<com.vjstb.ledscheme.model.SignalChain> sc = model.signalChainsTouchingScreen(scr);
        java.util.List<com.vjstb.ledscheme.model.ControllerInstance> ctrls = model.controllersInScene(scr);
        boolean kw = settings.activeProfile().isPowerUnitKw();
        String name = scr.getName() + " " + OutputPaths.term(english, "Сила", "Power");
        CurrentSchemeExporter.export(this, model, settings, name, dpiScale ->
                com.vjstb.ledscheme.ui.SchemeRenderer.renderImage(scr, type, true, 120, model.getWorkspace(),
                        pc, sc, ctrls, kw, dpiScale));
    }

    private static final int SIDE_WIDTH = 300;

    private JPanel buildSide() {
        JPanel body = UiKit.vboxFixedWidth(SIDE_WIDTH);
        body.setBorder(BorderFactory.createEmptyBorder(6, 8, 6, 8));

        JPanel phaseRow = new JPanel(new GridLayout(1, 3, 4, 0));
        phaseRowPanel = phaseRow;
        ButtonGroup g = new ButtonGroup();
        for (JToggleButton b : new JToggleButton[]{phase1, phase2, phase3}) {
            b.setName("phase." + b.getText()); // L1/L2/L3 are electrical phase identifiers.
            g.add(b);
            phaseRow.add(b);
        }
        phase1.addActionListener(e -> selectPhase(1));
        phase2.addActionListener(e -> selectPhase(2));
        phase3.addActionListener(e -> selectPhase(3));
        body.add(UiKit.section(UiText.get("stageWiring", "phase"), phaseRow));
        body.add(UiKit.vgap());

        JButton clear = new JButton(UiText.get("stageWiring", "power.clear"));
        clear.addActionListener(e -> {
            if (JOptionPane.showConfirmDialog(this, UiText.get("stageWiring", "power.clearPrompt"),
                    UiText.get("stageWiring", "confirm"), JOptionPane.OK_CANCEL_OPTION) == JOptionPane.OK_OPTION) {
                model.clearChainsOfMode(com.vjstb.ledscheme.model.CanvasKind.POWER);
            }
        });
        body.add(UiKit.vgap());
        body.add(clear);

        chainListPanel.setLayout(new BoxLayout(chainListPanel, BoxLayout.Y_AXIS));
        body.add(UiKit.vgap());
        chainsSection = UiKit.dynamicSection(UiText.get("stageWiring", "chain.list"), chainListPanel);
        body.add(chainsSection);

        JPanel statsBody = UiKit.vbox();
        statsBody.add(statRow(UiText.get("stageWiring", "stats.type"), statCabinetType));
        statsBody.add(statRow(UiText.get("stageWiring", "stats.resolution"), statRes));
        statsBody.add(statRow(UiText.get("stageWiring", "stats.size"), statSize));
        statsBody.add(statRow(UiText.get("stageWiring", "stats.cabinets"), statCount));
        statsBody.add(statRow(UiText.get("stageWiring", "stats.power"), statPower));
        statsBody.add(statRow(UiText.get("stageWiring", "stats.weight"), statWeight));
        statsBody.add(UiKit.vgap());
        statPhases.setForeground(Palette.MUTED);
        statsBody.add(statPhases);
        phaseImbalanceEnabled.setName("power.balance.enabled");
        phaseImbalanceThreshold.setName("power.balance.threshold");
        statBalance.setName("power.balance.screen");
        sceneStatBalance.setName("power.balance.scene");
        String balanceHint = UiText.get("stageWiring", "balance.hint");
        phaseImbalanceEnabled.setToolTipText(balanceHint);
        phaseImbalanceThreshold.setToolTipText(balanceHint);
        statBalance.setToolTipText(balanceHint);
        sceneStatBalance.setToolTipText(balanceHint);
        com.vjstb.ledscheme.ui.MathFields.enableExpressions(phaseImbalanceThreshold);
        phaseImbalanceEnabled.addActionListener(e -> {
            if (!updatingBalanceControls) settings.setPhaseImbalanceEnabled(phaseImbalanceEnabled.isSelected());
        });
        phaseImbalanceThreshold.addChangeListener(e -> {
            if (!updatingBalanceControls) settings.setPhaseImbalanceThresholdPercent(
                    ((Number) phaseImbalanceThreshold.getValue()).doubleValue());
        });
        statsBody.add(phaseImbalanceEnabled);
        JPanel thresholdRow = UiKit.wrappingRow(FlowLayout.LEFT, 4, 0);
        thresholdRow.add(new JLabel(UiText.get("stageWiring", "balance.threshold")));
        thresholdRow.add(phaseImbalanceThreshold);
        statsBody.add(thresholdRow);
        statsBody.add(statBalance);
        body.add(UiKit.vgap());
        // statPhases изначально пустой (текст на 3 строки появляется только в refresh()) —
        // поэтому тоже «динамическая» секция, пересчитываем высоту после заполнения.
        statsSection = UiKit.dynamicSection(UiText.get("stageWiring", "stats.screen"), statsBody);
        body.add(statsSection);

        // Статистика ПО ВСЕЙ СЦЕНЕ, отдельно от статистики активного экрана — раньше
        // такие же суммарные цифры показывались только ВЗАМЕН статистики экрана,
        // когда включена «Показать все экраны сцены» (Task #71) — приходилось
        // переключаться туда-сюда, чтобы увидеть и то, и другое. Теперь блок сцены
        // виден ВСЕГДА, независимо от этого чекбокса (запрос: «под статистикой
        // экрана показывать ещё статистику по сцене»).
        JPanel sceneStatsBody = UiKit.vbox();
        sceneStatsBody.add(statRow(UiText.get("stageWiring", "stats.screens"), sceneStatScreens));
        sceneStatsBody.add(statRow(UiText.get("stageWiring", "stats.cabinets"), sceneStatCount));
        sceneStatsBody.add(statRow(UiText.get("stageWiring", "stats.power"), sceneStatPower));
        sceneStatsBody.add(statRow(UiText.get("stageWiring", "stats.weight"), sceneStatWeight));
        sceneStatsBody.add(UiKit.vgap());
        sceneStatPhases.setForeground(Palette.MUTED);
        sceneStatsBody.add(sceneStatPhases);
        sceneStatsBody.add(sceneStatBalance);
        body.add(UiKit.vgap());
        sceneStatsSection = UiKit.dynamicSection(UiText.get("stageWiring", "stats.scene"), sceneStatsBody);
        body.add(sceneStatsSection);
        body.add(javax.swing.Box.createVerticalGlue());

        return body;
    }

    private void selectPhase(int phase) {
        model.setActivePhase(phase);
        // Завершает (сохраняет) то, что строилось для ПРЕЖНЕЙ фазы — новая цепочка
        // теперь начинается не здесь, а по клику на непрописанный кабинет (см.
        // ChainInteractionController.setStarter выше).
        chainCtrl.finish();
    }

    /** Хоткей 1/2/3 (глобальный обработчик в MainFrame) — то же самое, что клик по
     *  кнопке фазы, плюс визуально выделяет соответствующую кнопку. */
    public void selectPhaseByHotkey(int phase) {
        JToggleButton b = switch (phase) {
            case 1 -> phase1;
            case 2 -> phase2;
            case 3 -> phase3;
            default -> null;
        };
        if (b != null) {
            b.setSelected(true);
            selectPhase(phase);
        }
    }

    private void refresh() {
        Screen scr = screens.get();
        boolean has = scr != null;
        updateSuppliesViewAvailability();
        phase1.setEnabled(has);
        phase2.setEnabled(has);
        phase3.setEnabled(has);
        switch (model.getActivePhase()) {
            case 1 -> phase1.setSelected(true);
            case 2 -> phase2.setSelected(true);
            case 3 -> phase3.setSelected(true);
            default -> phase1.setSelected(true);
        }
        if (phaseSeg != null) {
            phaseSeg.select(Math.max(1, Math.min(3, model.getActivePhase())) - 1);
        }

        chainListPanel.removeAll();
        if (has) {
            // По всей сцене (не только scr.getPowerChains()) — цепочка, начатая на
            // ЭТОМ экране, но физически хранящаяся на другом (см. Task #64/#68),
            // иначе тут вообще не появлялась бы, хотя часть её кабинетов — свои.
            var chains = model.powerChainsTouchingScreen(scr);
            if (chains.isEmpty()) {
                chainListPanel.add(UiKit.muted(UiText.get("stageWiring", "chain.empty")));
            }
            boolean trackLoad = settings.activeProfile().isLoadTrackingEnabled();
            Scene scene = model.getCurrentScene();
            for (PowerChain c : chains) {
                boolean crossScreen = ChainLinks.leaves(scr, c.getCabinetInstanceIds());
                String suffix = crossScreen ? UiText.get("stageWiring", "chain.continued") : "";
                // Текущая нагрузка цепочки показывается ВСЕГДА (это и есть итоговое число,
                // с которым сравнивается ёмкость разъёма) — независимо от того, известен ли
                // сам номинал разъёма (см. capacityKnown) и включён ли контроль перегрузки
                // целиком; предупреждение/кнопка «Я знаю» — единственное, что зависит от
                // настройки «Контроль электрической нагрузки».
                AppModel.ChainLoadStatus status = model.powerChainLoadStatus(scene, c);
                boolean kw = settings.activeProfile().isPowerUnitKw();
                // D4: состав словами, как на экране — «4 блока, 1 каб.»; без блоков это прежнее «N каб.»
                String label = "L" + c.getPhase() + " · " + ChainLinks.countsText(scene, c.getCabinetInstanceIds()) + suffix
                        + " · " + UiKit.displayPower(status.loadWatts(), kw);
                AppModel.ChainLoadStatus warnStatus = trackLoad ? status : null;
                chainListPanel.add(chainRow(label, com.vjstb.ledscheme.ui.SchemeRenderer.chainColor(c), warnStatus,
                        () -> model.acknowledgePowerChainOverload(scene, c), () -> model.deletePowerChain(c.getId()),
                        c));
            }
        }
        UiKit.recapHeight(chainsSection);
        chainListPanel.revalidate();
        chainListPanel.repaint();

        updatingBalanceControls = true;
        try {
            phaseImbalanceEnabled.setSelected(settings.activeProfile().isPhaseImbalanceEnabled());
            phaseImbalanceThreshold.setValue(settings.activeProfile().getPhaseImbalanceThresholdPercent());
            phaseImbalanceThreshold.setEnabled(phaseImbalanceEnabled.isSelected());
        } finally {
            updatingBalanceControls = false;
        }
        if (has && showAllScreens.isSelected() && model.getCurrentScene() != null) {
            // Показана вся сцена — статистика одного активного экрана не даёт полной
            // картины нагрузки, показываем сумму по всем экранам сцены (Task #71).
            List<Screen> screens = model.getCurrentScene().getScreens();
            ScreenStats s = ScreenLogic.aggregateStats(screens, model::typeOf, model.getWorkspace());
            updatePhaseBalance(statBalance, s);
            statCabinetType.setText(cabinetTypeSummary(screens));
            statRes.setText(UiText.get("stageWiring", "stats.screenCount", screens.size()));
            statSize.setText("—");
            boolean kw = settings.activeProfile().isPowerUnitKw();
            statCount.setText(String.valueOf(s.activeCabinetCount()));
            statPower.setText(UiKit.displayPower(s.totalPowerW(), kw));
            statWeight.setText(UiText.get("stageWiring", "unit.kg", UiKit.fmt(s.totalWeightKg())));
            statPhases.setText(String.format(
                    UiText.get("stageWiring", "stats.phases"),
                    s.phaseCabinetCounts()[1], UiKit.displayPower(s.phasePowerW()[1], kw),
                    s.phaseCabinetCounts()[2], UiKit.displayPower(s.phasePowerW()[2], kw),
                    s.phaseCabinetCounts()[3], UiKit.displayPower(s.phasePowerW()[3], kw)));
        } else if (has) {
            ScreenStats s = ScreenLogic.stats(scr, model.typeOf(scr), model.getWorkspace());
            updatePhaseBalance(statBalance, s);
            com.vjstb.ledscheme.model.CabinetType ct = model.typeOf(scr);
            boolean kw = settings.activeProfile().isPowerUnitKw();
            statCabinetType.setText(ct != null ? ct.getName() : "—");
            statRes.setText(s.resolutionWidthPx() + " × " + s.resolutionHeightPx() + " px");
            double[] physicalMm = ScreenLogic.physicalSizeMm(scr, ct, model.getWorkspace());
            statSize.setText(UiText.get("stageWiring", "unit.dimensions", UiKit.fmt(physicalMm[0]), UiKit.fmt(physicalMm[1])));
            statCount.setText(String.valueOf(s.activeCabinetCount()));
            statPower.setText(UiKit.displayPower(s.totalPowerW(), kw));
            statWeight.setText(UiText.get("stageWiring", "unit.kg", UiKit.fmt(s.totalWeightKg())));
            statPhases.setText(String.format(
                    UiText.get("stageWiring", "stats.phases"),
                    s.phaseCabinetCounts()[1], UiKit.displayPower(s.phasePowerW()[1], kw),
                    s.phaseCabinetCounts()[2], UiKit.displayPower(s.phasePowerW()[2], kw),
                    s.phaseCabinetCounts()[3], UiKit.displayPower(s.phasePowerW()[3], kw)));
        } else {
            statCabinetType.setText("—");
            statRes.setText("—");
            statSize.setText("—");
            statCount.setText("—");
            statPower.setText("—");
            statWeight.setText("—");
            statPhases.setText("");
            updatePhaseBalance(statBalance, null);
        }
        UiKit.recapHeight(statsSection);

        boolean sceneStatsEnabled = settings.activeProfile().isPowerSceneStatsEnabled();
        sceneStatsSection.setVisible(sceneStatsEnabled);
        if (sceneStatsEnabled) {
            Scene sceneForStats = model.getCurrentScene();
            List<Screen> sceneScreens = sceneForStats != null ? sceneForStats.getScreens() : List.of();
            if (!sceneScreens.isEmpty()) {
                ScreenStats ss = ScreenLogic.aggregateStats(sceneScreens, model::typeOf, model.getWorkspace());
                updatePhaseBalance(sceneStatBalance, ss);
                boolean kwScene = settings.activeProfile().isPowerUnitKw();
                sceneStatScreens.setText(String.valueOf(sceneScreens.size()));
                sceneStatCount.setText(String.valueOf(ss.activeCabinetCount()));
                sceneStatPower.setText(UiKit.displayPower(ss.totalPowerW(), kwScene));
                sceneStatWeight.setText(UiText.get("stageWiring", "unit.kg", UiKit.fmt(ss.totalWeightKg())));
                sceneStatPhases.setText(String.format(
                        UiText.get("stageWiring", "stats.phases"),
                        ss.phaseCabinetCounts()[1], UiKit.displayPower(ss.phasePowerW()[1], kwScene),
                        ss.phaseCabinetCounts()[2], UiKit.displayPower(ss.phasePowerW()[2], kwScene),
                        ss.phaseCabinetCounts()[3], UiKit.displayPower(ss.phasePowerW()[3], kwScene)));
            } else {
                sceneStatScreens.setText("—");
                sceneStatCount.setText("—");
                sceneStatPower.setText("—");
                sceneStatWeight.setText("—");
                sceneStatPhases.setText("");
                updatePhaseBalance(sceneStatBalance, null);
            }
            UiKit.recapHeight(sceneStatsSection);
        }

        canvas.revalidate();
        canvas.repaint();
        sceneOverview.revalidate();
        sceneOverview.repaint();
        cornerPreview.repaint();
    }

    private void updateCornerPreviewVisibility() {
        cornerPreviewHost.setVisible(settings.activeProfile().isPreviewWidgetEnabled() && !showAllScreens.isSelected());
    }

    private void updatePhaseBalance(JLabel label, ScreenStats stats) {
        label.setVisible(settings.activeProfile().isPhaseImbalanceEnabled());
        label.setForeground(Palette.MUTED);
        if (stats == null) {
            label.setText("");
            return;
        }
        double[] phases = stats.phasePowerW();
        double assigned = phases[1] + phases[2] + phases[3];
        int[] counts = stats.phaseCabinetCounts();
        int unassigned = Math.max(0, stats.activeCabinetCount() - counts[1] - counts[2] - counts[3]);
        double percent = com.vjstb.ledscheme.service.PowerCalc.phaseImbalancePercent(phases[1], phases[2], phases[3]);
        boolean warning = assigned > 0 && percent > settings.activeProfile().getPhaseImbalanceThresholdPercent() + 1e-9;
        String message = assigned == 0 ? UiText.get("stageWiring", "balance.noLoad")
                : UiText.get("stageWiring", warning ? "balance.warning" : "balance.value", UiKit.fmt(percent));
        if (unassigned > 0) message += "<br>" + UiText.get("stageWiring", "balance.unassigned", unassigned);
        label.setText("<html><body style='width:210px'>" + message + "</body></html>");
        label.setForeground(warning ? Palette.WARN : Palette.MUTED);
    }

    private javax.swing.JComponent chainRow(String label, java.awt.Color dot, AppModel.ChainLoadStatus status,
                                             Runnable onAcknowledge, Runnable onDelete, PowerChain chain) {
        JPanel row = new JPanel(new BorderLayout(6, 0));
        row.putClientProperty(com.vjstb.ledscheme.ui.ThemeElementCatalog.ROLE, "powerChain." + chain.getId());
        row.setAlignmentX(LEFT_ALIGNMENT);
        row.setMaximumSize(new Dimension(Integer.MAX_VALUE, 28));
        JLabel dotLabel = new JLabel("●");
        dotLabel.setForeground(dot);
        boolean overloaded = status != null && status.overloaded();
        // Подтверждённая («Я знаю») перегрузка — серым с пометкой, а не тем же
        // жёлтым ⚠: баг-репорт — раньше подтверждённые и неподтверждённые строки
        // отличались только наличием кнопки, и найти ту, что ещё блокирует
        // экспорт, было почти невозможно.
        boolean acknowledged = overloaded && status.acknowledged();
        JLabel text = new JLabel((overloaded ? "⚠ " : "") + label + (acknowledged ? UiText.get("stageWiring", "chain.acknowledged") : ""));
        if (overloaded) {
            text.setForeground(acknowledged ? Palette.MUTED : Palette.WARN);
            boolean kw = settings.activeProfile().isPowerUnitKw();
            text.setToolTipText(UiText.get("stageWiring", "power.overload", UiKit.displayPower(status.loadWatts(), kw),
                    UiKit.displayPower(status.capacityWatts(), kw),
                    (acknowledged ? UiText.get("stageWiring", "chain.exportAllowed") : "")));
        }
        // ПКМ по строке — свой цвет цепочки (Task #4), по образцу SchemaCanvasPanel.showEdgeMenu.
        // ЛКМ по строке (не по кнопкам справа) — возобновить построение ЭТОЙ цепочки
        // (Task #11/v1.6), см. ChainInteractionController.resumeEditing. Слушатель
        // регистрируется на row, dotLabel И text — Swing доставляет событие клика
        // САМОМУ ГЛУБОКОМУ компоненту под курсором (обычно это как раз text, который
        // BorderLayout растягивает на всю видимую площадь строки), а не всплывает к
        // родителю без явного добавления того же слушателя на дочерние компоненты.
        java.awt.event.MouseAdapter rowMouse = new java.awt.event.MouseAdapter() {
            @Override
            public void mousePressed(java.awt.event.MouseEvent e) {
                maybeShowMenu(e);
            }

            @Override
            public void mouseReleased(java.awt.event.MouseEvent e) {
                if (maybeShowMenu(e)) {
                    return;
                }
                if (javax.swing.SwingUtilities.isLeftMouseButton(e)) {
                    chainCtrl.resumeEditing(new java.util.ArrayList<>(chain.getCabinetInstanceIds()),
                            ids -> model.updatePowerChain(chain.getId(), ids));
                }
            }

            private boolean maybeShowMenu(java.awt.event.MouseEvent e) {
                if (!e.isPopupTrigger()) {
                    return false;
                }
                javax.swing.JPopupMenu menu = new javax.swing.JPopupMenu();
                javax.swing.JMenuItem colorItem = new javax.swing.JMenuItem(UiText.get("stageWiring", "chain.color"));
                colorItem.addActionListener(ev -> {
                    java.awt.Color initial = chain.getColor() != null ? new java.awt.Color(chain.getColor()) : dot;
                    java.awt.Color chosen = UiKit.showColorChooser(PowerStagePanel.this,
                            UiText.get("stageWiring", "power.chainColor"), initial, settings);
                    if (chosen != null) {
                        model.setPowerChainColor(chain, chosen.getRGB());
                    }
                });
                menu.add(colorItem);
                if (chain.getColor() != null) {
                    javax.swing.JMenuItem reset = new javax.swing.JMenuItem(UiText.get("stageWiring", "chain.resetColor"));
                    reset.addActionListener(ev -> model.setPowerChainColor(chain, null));
                    menu.add(reset);
                }
                menu.show(e.getComponent(), e.getX(), e.getY());
                return true;
            }
        };
        row.addMouseListener(rowMouse);
        dotLabel.addMouseListener(rowMouse);
        text.addMouseListener(rowMouse);
        JPanel east = new JPanel(new FlowLayout(FlowLayout.RIGHT, 4, 0));
        if (overloaded && !status.acknowledged()) {
            JButton ack = new JButton(UiText.get("stageWiring", "chain.acknowledge"));
            ack.setToolTipText(UiText.get("stageWiring", "power.acknowledgeTip"));
            ack.addActionListener(e -> onAcknowledge.run());
            east.add(ack);
        }
        JButton del = new JButton("✕");
        del.setName("deleteChain");
        del.setMargin(new java.awt.Insets(0, 4, 0, 4));
        del.addActionListener(e -> onDelete.run());
        east.add(del);
        row.add(dotLabel, BorderLayout.WEST);
        row.add(text, BorderLayout.CENTER);
        row.add(east, BorderLayout.EAST);
        return row;
    }

    private JPanel statRow(String title, JLabel value) {
        JPanel row = new JPanel(new BorderLayout());
        row.setAlignmentX(LEFT_ALIGNMENT);
        JLabel t = new JLabel(title + ": ");
        t.setForeground(Palette.MUTED);
        row.add(t, BorderLayout.WEST);
        row.add(value, BorderLayout.CENTER);
        row.setMaximumSize(new Dimension(Integer.MAX_VALUE, 22));
        return row;
    }

    /** Тип кабинета для показанного набора экранов — единое название, если у всех
     *  один и тот же тип, иначе краткая сводка «разные (N)» (см. Task #101 —
     *  показывать тип кабинета экрана прямо в статистике для удобства). */
    private String cabinetTypeSummary(List<Screen> screens) {
        java.util.LinkedHashSet<String> names = new java.util.LinkedHashSet<>();
        for (Screen s : screens) {
            com.vjstb.ledscheme.model.CabinetType t = model.typeOf(s);
            names.add(t != null ? t.getName() : "?");
        }
        if (names.isEmpty()) {
            return "—";
        }
        return names.size() == 1 ? names.iterator().next() : UiText.get("stageWiring", "stats.mixedTypes", names.size());
    }

    @Override
    public String stageId() {
        return com.vjstb.ledscheme.ui.StageSwitcher.POWER;
    }

    @Override
    public boolean handleDigitHotkey(int digit) {
        if (digit >= 1 && digit <= 3) {
            selectPhaseByHotkey(digit);
            return true;
        }
        return false;
    }

    @Override
    public void adaptForShell(com.vjstb.ledscheme.ui.UiShellKind kind) {
        if (kind != com.vjstb.ledscheme.ui.UiShellKind.CLASSIC) {
            contextBar.hideProjectAndScene();
            // фазы одним сегментом вместо трёх кнопок; сами кнопки остаются как хранилище выбора и для горячих клавиш
            phaseSeg = new com.vjstb.ledscheme.ui.SegmentedControl(java.util.List.of("L1", "L2", "L3"),
                    Math.max(1, Math.min(3, model.getActivePhase())) - 1, kind == com.vjstb.ledscheme.ui.UiShellKind.GUIDE)
                    .onChange(i -> {
                        (switch (i) { case 0 -> phase1; case 1 -> phase2; default -> phase3; }).setSelected(true);
                        selectPhase(i + 1);
                    });
            phaseRowPanel.removeAll();
            phaseRowPanel.setLayout(new FlowLayout(FlowLayout.LEFT, 0, 0));
            phaseRowPanel.add(phaseSeg);
            com.vjstb.ledscheme.ui.CardBorder.restyleSections(this, kind);
            revalidate();
        }
    }

    @Override
    public boolean supportsScreenPin() {
        return true;
    }

    @Override
    public void setScreenOverride(java.util.function.Supplier<com.vjstb.ledscheme.model.Screen> screen) {
        screens.setOverride(screen);
        refresh();
        canvas.repaint();
    }
    @Override public boolean isOptimizedDrawingEnabled() {
        return !com.vjstb.ledscheme.ui.StageLayerLayout.hasLayers(this);
    }
    @Override public String requiredModule() { return com.vjstb.ledscheme.service.Modules.WIRING; }

}
