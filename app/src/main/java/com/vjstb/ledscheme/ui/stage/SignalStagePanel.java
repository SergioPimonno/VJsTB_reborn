package com.vjstb.ledscheme.ui.stage;

import com.vjstb.ledscheme.i18n.UiText;
import com.vjstb.ledscheme.ui.OutputPaths;

import com.vjstb.ledscheme.model.ControllerInstance;
import com.vjstb.ledscheme.model.EquipmentPreset;
import com.vjstb.ledscheme.model.Scene;
import com.vjstb.ledscheme.model.SchemaMode;
import com.vjstb.ledscheme.model.SchemaNodeType;
import com.vjstb.ledscheme.model.Screen;
import com.vjstb.ledscheme.model.SignalChain;
import com.vjstb.ledscheme.service.AppModel;
import com.vjstb.ledscheme.service.ChainLinks;
import com.vjstb.ledscheme.service.ChainUnits;
import com.vjstb.ledscheme.service.ScreenLogic;
import com.vjstb.ledscheme.service.ScreenStats;
import com.vjstb.ledscheme.ui.CanvasPanel;
import com.vjstb.ledscheme.ui.ChainInteractionController;
import com.vjstb.ledscheme.ui.ChainPatterns;
import com.vjstb.ledscheme.ui.ContextBar;
import com.vjstb.ledscheme.ui.EquipmentPresetDialog;
import com.vjstb.ledscheme.ui.NetworkManagerPanel;
import com.vjstb.ledscheme.ui.Palette;
import com.vjstb.ledscheme.ui.CornerPreviewHost;
import com.vjstb.ledscheme.ui.PortPickerPanel;
import com.vjstb.ledscheme.ui.RadialMenu;
import com.vjstb.ledscheme.ui.SceneCanvasPanel;
import com.vjstb.ledscheme.ui.SchemaPanel;
import com.vjstb.ledscheme.ui.UiKit;
import com.vjstb.ledscheme.ui.receiver.ReceiverCardsView;
import java.awt.BorderLayout;
import java.awt.CardLayout;
import java.awt.Color;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.GridLayout;
import java.util.List;
import javax.swing.BorderFactory;
import javax.swing.BoxLayout;
import javax.swing.ButtonGroup;
import javax.swing.DefaultComboBoxModel;
import javax.swing.JButton;
import javax.swing.JCheckBox;
import javax.swing.JComboBox;
import javax.swing.JLabel;
import javax.swing.JLayeredPane;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JSpinner;
import javax.swing.JSplitPane;
import javax.swing.JToggleButton;
import javax.swing.SpinnerNumberModel;

/**
 * Этап «Сигнал»: холст + расключение по портам контроллера. ЛКМ по порту — начать
 * цепочку, ПКМ — переключить бэкап (без прорисовки кабинетов для резервного порта);
 * либо (по переключателю) общая yEd-подобная схема сигнала площадки.
 */
public class SignalStagePanel extends JPanel implements com.vjstb.ledscheme.ui.StagePanel {

    private static final String VIEW_CARDS = "cards";
    private static final String VIEW_CHAIN = "chain";
    private static final String VIEW_SCHEMA = "schema";
    private static final String VIEW_NETWORK = "network";

    private final AppModel model;
    /** Экран, который показывает эта панель (выбранный в модели или закреплённый оболочкой «Рабочие столы»). */
    private final com.vjstb.ledscheme.ui.ScreenSource screens;
    private final CanvasPanel canvas;
    private final ChainInteractionController chainCtrl;
    private final PortPickerPanel portPicker;
    private final CardLayout viewCards = new CardLayout();
    private final JPanel viewContainer = new JPanel(viewCards);
    private final SchemaPanel schemaPanel;
    private final NetworkManagerPanel networkManagerPanel;
    /** Вид «Приёмные карты» (docs/receiver-cards/PLAN.md, D2): кнопка видна, только если в сцене есть модульный
     *  экран; стоит ПЕРЕД «Расключением экрана». Содержимое вида — {@link ReceiverCardsView} (трек C). */
    private final JToggleButton cardsViewBtn = new JToggleButton(UiText.get("stageWiring", "cards"));
    private final ReceiverCardsView cardsView;
    /** Подсказка D26: клик по модулю без карты — в цепочку не идёт, ведёт в вид «Приёмные карты». */
    private final JPanel moduleHintBar = UiKit.wrappingRow(FlowLayout.LEFT, 8, 2);
    private final JToggleButton chainViewBtn = new JToggleButton(UiText.get("stageWiring", "screen.routing"), true);
    private final JToggleButton schemaViewBtn = new JToggleButton(UiText.get("stageWiring", "signal.diagram"));
    private final JToggleButton networkViewBtn = new JToggleButton(UiText.get("stageWiring", "network"));
    /** Верхняя строка «Проект / Сцена / Экран|Схема» — в виде общей схемы показывает
     *  «Схема:» вместо «Экран:»; в «Расключении» и «Сетевом менеджере» — обычный вид
     *  с экраном (запрос 2026-09-30, несколько схем на сцену). */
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

    private Integer activePort;
    private com.vjstb.ledscheme.model.OpticalRoute.Port activeRoutedPort;
    /** id контроллера, помеченного ПКМ как «в резерв» — следующий ЛКМ по ДРУГОМУ
     *  контроллеру в списке создаёт связку main→backup между ними (весь контроллер
     *  целиком подхватывает сигнал другого, см. AppModel.setControllerBackupLink). */
    private String pendingBackupControllerId;
    /** Тот же механизм, что и {@link #pendingBackupControllerId}, но на уровне ОДНОЙ
     *  КАРТЫ (пула Ethernet-портов) вместо всего контроллера — ПКМ по заголовку карты
     *  в сетке портов ({@link PortPickerPanel}) помечает {@code pendingCardBackup...}
     *  парой (контроллер, индекс пула), следующий ЛКМ по ЛЮБОМУ (в т.ч. другого
     *  контроллера) заголовку карты завершает связку через
     *  {@link AppModel#setCardBackupLink} — контроллеры с несколькими картами
     *  (например, Novastar H2) резервируют их зачастую по отдельности, а не весь
     *  контроллер разом. */
    private String pendingCardBackupControllerId;
    private Integer pendingCardBackupPoolIdx;
    /** id контроллера, чьи порты сейчас показаны в сетке (ЛКМ по строке контроллера
     *  выбирает его) — расключение всегда идёт по ОДНОМУ конкретному контроллеру,
     *  локальными номерами портов, а не сквозной суммой по всем контроллерам сцены
     *  (см. Task #73). null — контроллеров в сцене нет вовсе (старый ручной режим). */
    private String selectedControllerId;
    /** Индекс пула/карты (0-based, см. ControllerInstance.ethernetPoolCount), которую
     *  сейчас "показывают" цифровые хоткеи 1-9/0 и выбор по умолчанию — раньше
     *  хоткеи всегда целили в пул 0, а первая карта контроллера часто входная
     *  (без единого выходного Ethernet-порта, например у Novastar H-серии) — тогда
     *  хоткеи молча не делали вообще ничего (баг-репорт). null — ещё не выбрано
     *  явно, тогда берётся первый непустой пул (см. resolveCardPool). Сбрасывается
     *  при смене выбранного контроллера. */
    private Integer selectedCardPool;

    private final JPanel chainListPanel = new JPanel();
    private javax.swing.JComponent portsSection;
    private javax.swing.JComponent chainsSection;
    private final JComboBox<Integer> cardPoolCombo = new JComboBox<>();
    private JPanel cardPoolRow;

    private final JComboBox<EquipmentPreset> controllerTypeCombo = new JComboBox<>();
    private final JPanel controllerListPanel = new JPanel();
    private javax.swing.JComponent controllersSection;
    private final JLabel portCountLabel = new JLabel(" ");

    private final JLabel statCabinetType = new JLabel("—");
    private final JLabel statRes = new JLabel("—");
    private final JLabel statSize = new JLabel("—");
    private final JLabel statCount = new JLabel("—");
    private final JLabel statPower = new JLabel("—");
    private final JLabel statWeight = new JLabel("—");
    private javax.swing.JComponent sceneStatsSection;
    private final JLabel sceneStatScreens = new JLabel("—");
    private final JLabel sceneStatCount = new JLabel("—");
    private final JLabel sceneStatPower = new JLabel("—");
    private final JLabel sceneStatWeight = new JLabel("—");

    public SignalStagePanel(AppModel model, com.vjstb.ledscheme.settings.SettingsManager settings) {
        this.model = model;
        this.screens = new com.vjstb.ledscheme.ui.ScreenSource(model);
        this.settings = settings;
        this.contextBar = new ContextBar(model, true);
        this.contextBar.setScreenSource(screens);
        this.chainCtrl = new ChainInteractionController(model, this::refresh);
        this.chainCtrl.setScreenSource(screens);
        // Клик по непрописанному кабинету сам начинает цепочку для ТЕКУЩЕГО
        // выбранного порта — кнопка порта (или цифровой хоткей) только выбирает
        // цель, не запуская построение сама по себе (см. selectPort ниже).
        this.chainCtrl.setStarter(cabId -> {
            Screen scr = screens.get();
            if (scr != null && activeRoutedPort != null) {
                var routed = activeRoutedPort;
                if (!com.vjstb.ledscheme.service.OpticalRouting.valid(model, model.getCurrentScene(), routed)
                        || model.isCabinetWiredForSignal(cabId)) return null;
                return ids -> {
                    model.addRoutedSignalChain(routed, ids);
                    var next = com.vjstb.ledscheme.service.OpticalRouting.ports(model, model.getCurrentScene(), routed.controllerId()).stream()
                            .filter(p -> p.routeId().equals(routed.routeId()) && p.port() > routed.port()
                                    && !com.vjstb.ledscheme.service.OpticalRouting.occupied(model.getCurrentScene(), p, null)).findFirst();
                    activeRoutedPort = next.orElse(routed);
                };
            }
            if (scr == null || activePort == null) {
                return null;
            }
            if (model.isPortReservedAsBackup(scr, activePort)) {
                return null;
            }
            // Проверяем по ВСЕЙ сцене, а не только этому экрану — кабинет мог быть
            // занят цепочкой, которая физически продолжается сюда с другого экрана.
            if (model.isCabinetWiredForSignal(cabId)) {
                return null;
            }
            int port = activePort;
            return ids -> {
                model.addSignalChain(port, false, ids);
                // Автопереход на следующий свободный порт ТОЙ ЖЕ карты после
                // сохранения цепочки — раньше activePort оставался прежним, пока
                // пользователь явно не кликал другую кнопку; при быстрой прописке
                // нескольких серпантинов подряд («Быстрое подключение» много раз без
                // выбора нового порта между ними) это тихо сажало ВТОРУЮ цепочку на
                // ТОТ ЖЕ порт первой (баг-репорт: два "Порт К2·1" в списке цепочек).
                advanceActivePortAfterCommit(port);
            };
        });
        // Баг-репорт: "выделение не только залезло на ячейки из другой цепочки, но
        // и включило их в текущую" — та же проверка занятости, что и при СТАРТЕ
        // цепочки выше, теперь применяется и к каждому кабинету, добавляемому по
        // ходу построения (клик/протяжка/стрелки) — см. javadoc setOccupancyCheck.
        this.chainCtrl.setOccupancyCheck(model::isCabinetWiredForSignal);
        this.chainCtrl.setOnCommitError(msg ->
                JOptionPane.showMessageDialog(this, msg, UiText.get("stageWiring", "chain.finishError"),
                        JOptionPane.ERROR_MESSAGE));
        // Модульный экран: клик по модулю = его приёмная карта; модуль без карты в цепочку не попадает (D26).
        this.chainCtrl.setUnitMode(ChainUnits.Mode.SIGNAL, mode -> showModuleHint());
        this.cardsView = new ReceiverCardsView(model, settings);
        this.cardsView.setScreenSource(screens);
        this.canvas = new CanvasPanel(model, settings, chainCtrl, com.vjstb.ledscheme.model.CanvasKind.SIGNAL);
        this.canvas.setScreenSource(screens);
        // «Быстрое подключение» (как в NovaLCT) — протяжка выделяет прямоугольную
        // область кабинетов, радиальное меню выбирает шаблон серпантина, скрытые и
        // уже занятые кабинеты области просто выпадают из последовательности.
        this.canvas.setQuickConnectListener((rowStart, rowEnd, colStart, colEnd, screenX, screenY) ->
                showQuickConnectMenu(rowStart, rowEnd, colStart, colEnd, screenX, screenY));
        this.portPicker = new PortPickerPanel(model, new PortPickerPanel.PortListener() {
            @Override
            public void onPortSelected(int port) {
                selectPort(port);
            }
            @Override public void onRoutedPortSelected(com.vjstb.ledscheme.model.OpticalRoute.Port port) {
                chainCtrl.finish();
                if (chainCtrl.isChainBuilding()) return;
                activePort = null; activeRoutedPort = port; selectedControllerId = port.controllerId();
                refresh();
            }
            @Override public void onRoutedBackupRequested(com.vjstb.ledscheme.model.OpticalRoute.Port port) {
                chooseBackupChain(port, null);
            }
            @Override public void onDirectBackupRequested(int port) { chooseBackupChain(null, port); }

            @Override
            public void onPortBackupLinkRequested(int port) {
                // Диалог работает номером В ПРЕДЕЛАХ ETHERNET-ПУЛА той же карты, что и
                // сам исходный порт (см. ControllerInstance.ethernetPoolLocalPort/
                // ethernetPoolCount, Task #17 follow-up: "отдельные пулы нумерации на
                // карту") — так же, как и сама сетка портов; раньше номер был локальным
                // ко ВСЕМУ контроллеру сквозным числом с "дырками" от fiber-портов
                // (см. Task #73/#75), что не совпадало с новой пер-карточной нумерацией
                // сетки. Резерв на ДРУГОЙ карте/контроллере этим диалогом не назначить —
                // для подавляющего большинства контроллеров (одна карта или без карт)
                // никакого ограничения на самом деле нет.
                Screen scr = screens.get();
                if (scr == null) return;
                ControllerInstance selected = selectedController(scr);
                if (selected == null) return;
                int offset = model.portOffsetOf(scr, selected);
                int[] pool = selected.ethernetPoolLocalPort(port - offset);
                if (pool == null) return;
                int poolIdx = pool[0];
                int maxLocal = selected.ethernetPortCountInPool(poolIdx);
                SignalChain main = model.signalChainByPort(scr, port, false);
                Integer currentGlobal = main != null ? main.getBackupPortNumber() : null;
                Integer currentLocal = null;
                String crossControllerNote = "";
                if (currentGlobal != null) {
                    int[] currentPool = selected.ethernetPoolLocalPort(currentGlobal - offset);
                    if (currentPool != null && currentPool[0] == poolIdx) {
                        currentLocal = currentPool[1];
                    } else {
                        crossControllerNote = UiText.get("stageWiring", "backup.crossController");
                    }
                }
                String cardNote = selected.ethernetPoolCount() > 1 ? UiText.get("stageWiring", "backup.card", (poolIdx + 1)) : "";
                String input = JOptionPane.showInputDialog(SignalStagePanel.this,
                        UiText.get("stageWiring", "backup.prompt", cardNote, pool[1], crossControllerNote),
                        currentLocal != null ? String.valueOf(currentLocal) : "");
                if (input == null) return;
                input = input.trim();
                try {
                    Integer backupLocal = input.isEmpty() ? null : Integer.valueOf(input);
                    if (backupLocal != null && (backupLocal < 1 || backupLocal > maxLocal)) {
                        JOptionPane.showMessageDialog(SignalStagePanel.this,
                                UiText.get("stageWiring", "backup.range", maxLocal),
                                UiText.get("stageWiring", "error"), JOptionPane.ERROR_MESSAGE);
                        return;
                    }
                    Integer backupGlobal = backupLocal != null ? offset + selected.globalPortFor(poolIdx, backupLocal) : null;
                    model.setSignalBackupPortLink(port, backupGlobal);
                } catch (NumberFormatException ex) {
                    JOptionPane.showMessageDialog(SignalStagePanel.this, UiText.get("stageWiring", "backup.number"),
                            UiText.get("stageWiring", "error"), JOptionPane.ERROR_MESSAGE);
                } catch (RuntimeException ex) {
                    JOptionPane.showMessageDialog(SignalStagePanel.this, ex.getMessage(),
                            UiText.get("stageWiring", "error"), JOptionPane.ERROR_MESSAGE);
                }
            }

            @Override
            public void onCardHeaderRightClick(int poolIdx) {
                Screen scr = screens.get();
                ControllerInstance selected = scr != null ? selectedController(scr) : null;
                if (selected == null) {
                    return;
                }
                boolean pending = selected.getId().equals(pendingCardBackupControllerId)
                        && Integer.valueOf(poolIdx).equals(pendingCardBackupPoolIdx);
                if (pending) {
                    pendingCardBackupControllerId = null;
                    pendingCardBackupPoolIdx = null;
                } else {
                    pendingCardBackupControllerId = selected.getId();
                    pendingCardBackupPoolIdx = poolIdx;
                }
                refresh();
            }

            @Override
            public void onCardHeaderLeftClick(int poolIdx) {
                Screen scr = screens.get();
                ControllerInstance selected = scr != null ? selectedController(scr) : null;
                if (selected == null || pendingCardBackupControllerId == null) {
                    return;
                }
                String backupId = pendingCardBackupControllerId;
                int backupPoolIdx = pendingCardBackupPoolIdx;
                pendingCardBackupControllerId = null;
                pendingCardBackupPoolIdx = null;
                if (!(backupId.equals(selected.getId()) && backupPoolIdx == poolIdx)) {
                    try {
                        model.setCardBackupLink(scr, selected.getId(), poolIdx, backupId, backupPoolIdx);
                    } catch (RuntimeException ex) {
                        JOptionPane.showMessageDialog(SignalStagePanel.this, ex.getMessage(),
                                UiText.get("stageWiring", "error"), JOptionPane.ERROR_MESSAGE);
                    }
                }
                refresh();
            }
        });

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
            sceneOverview.setDetailMode(all, false);
            canvasScroll.setViewportView(all ? sceneOverview : canvas);
            updateCornerPreviewVisibility();
        });

        // Корнер-виджет (всегда видимый мини-обзор сцены в правом нижнем углу холста,
        // выключаемый в «Персонализации») — накладывается поверх canvasScroll через
        // JLayeredPane, а не встраивается в раскладку, чтобы не отнимать место у холста.
        cornerPreview = new SceneCanvasPanel(model, settings);
        cornerPreview.setScreenSource(screens);
        cornerPreview.setDetailMode(true, false, true);
        // Виджет только для навигации при расключении — кабинеты в нём не двигаются;
        // размер тянется за левый/верхний край, зум колесом, перемещение протяжкой
        // (см. CornerPreviewHost/SceneCanvasPanel#setViewOnly).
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
        canvas.putClientProperty(com.vjstb.ledscheme.ui.ThemeElementCatalog.CAPABILITY, "signal.canvas");
        sideScroll.putClientProperty(com.vjstb.ledscheme.ui.ThemeElementCatalog.CAPABILITY, "signal.ports");
        // Без явного шага Swing брал 1 px на единицу колеса (buildSide() — обычный
        // JPanel, не Scrollable) — у контроллера со многими картами сетка портов
        // высокая, и прокрутка вниз еле ползла. Шаг настраивается в «Персонализации».
        Runnable applySideScrollStep = () ->
                sideScroll.getVerticalScrollBar().setUnitIncrement(settings.activeProfile().getSignalSideScrollUnitPx());
        applySideScrollStep.run();
        settings.addListener(applySideScrollStep);
        sideScroll.setBorder(null);
        sideScroll.setMinimumSize(new Dimension(180, 100));

        JSplitPane perScreen = new JSplitPane(JSplitPane.HORIZONTAL_SPLIT, canvasLayered, sideScroll);
        perScreen.setContinuousLayout(true);
        perScreen.setResizeWeight(1.0);
        UiKit.persistentDivider(settings, "signal.chainSplit", perScreen, 1.0 - (SIDE_WIDTH + 20) / 1360.0);

        schemaPanel = new SchemaPanel(model, SchemaMode.SIGNAL, settings);
        schemaPanel.setOnScreenActivated(scr -> {
            model.selectScreen(scr);
            chainViewBtn.setSelected(true);
            contextBar.setSchemaMode(null);
            viewCards.show(viewContainer, VIEW_CHAIN);
            updateChainOnlyControlsVisibility();
        });

        networkManagerPanel = new NetworkManagerPanel(model, settings);

        viewContainer.add(cardsView, VIEW_CARDS);
        viewContainer.add(perScreen, VIEW_CHAIN);
        viewContainer.add(schemaPanel, VIEW_SCHEMA);
        schemaPanel.putClientProperty(com.vjstb.ledscheme.ui.ThemeElementCatalog.CAPABILITY, "signal.schema");
        viewContainer.add(networkManagerPanel, VIEW_NETWORK);
        // CardLayout показывает ПЕРВУЮ добавленную карточку — это «Приёмные карты», а выбрана кнопка «Расключение
        // экрана»: на старте этап открывался на чужом виде (и в проектах без модулей тоже).
        viewCards.show(viewContainer, VIEW_CHAIN);

        ButtonGroup viewGroup = new ButtonGroup();
        viewGroup.add(cardsViewBtn);
        viewGroup.add(chainViewBtn);
        viewGroup.add(schemaViewBtn);
        viewGroup.add(networkViewBtn);
        cardsViewBtn.addActionListener(e -> showCardsView());
        chainViewBtn.addActionListener(e -> {
            contextBar.setSchemaMode(null);
            viewCards.show(viewContainer, VIEW_CHAIN);
            updateChainOnlyControlsVisibility();
        });
        schemaViewBtn.addActionListener(e -> {
            if (settings.activeProfile().isSignalSchemaAutoPopulateEnabled()) {
                boolean autoConnect = settings.activeProfile().isSignalSocketWiringEnabled()
                        && settings.activeProfile().isSignalChainEndpointSocketsEnabled();
                model.autoPopulateSchema(SchemaMode.SIGNAL, autoConnect);
            }
            contextBar.setSchemaMode(SchemaMode.SIGNAL);
            viewCards.show(viewContainer, VIEW_SCHEMA);
            updateChainOnlyControlsVisibility();
        });
        networkViewBtn.addActionListener(e -> {
            contextBar.setSchemaMode(null);
            viewCards.show(viewContainer, VIEW_NETWORK);
            updateChainOnlyControlsVisibility();
        });
        quickConnectBtn.setToolTipText(UiText.get("stageWiring", "quick.tip"));
        quickConnectBtn.addActionListener(e -> canvas.setQuickConnectMode(quickConnectBtn.isSelected()));
        exportSchemeBtn.setToolTipText(UiText.get("stageWiring", "signal.exportTip"));
        exportSchemeBtn.addActionListener(e -> exportCurrentScheme());
        JPanel toggleRow = UiKit.wrappingRow(FlowLayout.LEFT, 8, 2);
        toggleRow.add(cardsViewBtn);
        toggleRow.add(chainViewBtn);
        toggleRow.add(schemaViewBtn);
        toggleRow.add(networkViewBtn);
        toggleRow.add(showAllScreens);
        toggleRow.add(quickConnectBtn);
        toggleRow.add(exportSchemeBtn);
        cardsViewBtn.setVisible(false);
        cardsViewBtn.setToolTipText(UiText.get("stageWiring", "cards.tip"));

        JLabel hintText = new JLabel(UiText.get("stageWiring", "cards.missing"));
        hintText.setForeground(Palette.WARN);
        JButton hintOpen = new JButton(UiText.get("stageWiring", "cards.open"));
        hintOpen.addActionListener(e -> {
            moduleHintBar.setVisible(false);
            cardsViewBtn.setSelected(true);
            showCardsView();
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
        updateChainOnlyControlsVisibility();
    }

    /** «Показать все экраны сцены» и «Быстрое подключение» осмысленны только в
     *  режиме «Расключение экрана» (радиальное меню серпантина/отображение соседних
     *  экранов относятся к канвасу ОДНОГО экрана) — в «Общей схеме сигнала» и
     *  «Сетевом менеджере» это чужеродные, ничего не делающие элементы управления,
     *  поэтому скрываются там целиком, а не просто становятся неактивными
     *  (баг-репорт: были видны во всех трёх режимах вкладки «Сигнал»). Вызывается
     *  из каждого переключателя вида и один раз при инициализации. */
    private void updateChainOnlyControlsVisibility() {
        boolean chainView = chainViewBtn.isSelected();
        showAllScreens.setVisible(chainView);
        quickConnectBtn.setVisible(chainView);
        // «Сетевой менеджер» — не схема (список устройств/скан сети), рисовать и
        // сохранять нечего; в двух других видах («Расключение экрана», «Общая схема
        // сигнала») экспорт осмыслен. Вид «Приёмные карты» (трек C) — рабочий вид
        // назначения, «Экспорт схемы…» экспортирует расключение, поэтому там скрыт.
        exportSchemeBtn.setVisible(!networkViewBtn.isSelected() && !cardsViewBtn.isSelected());
        if (!chainView) {
            moduleHintBar.setVisible(false);
        }
    }

    /** Показывает вид «Приёмные карты» и просит его перечитать модель (контракт с треком C). */
    private void showCardsView() {
        contextBar.setSchemaMode(null);
        viewCards.show(viewContainer, VIEW_CARDS);
        cardsView.refresh();
        updateChainOnlyControlsVisibility();
    }

    /** D26: модуль без карты в цепочку не попадает — подсказка с переходом в «Приёмные карты», сама гаснет. */
    private void showModuleHint() {
        moduleHintBar.setVisible(true);
        if (moduleHintTimer != null) {
            moduleHintTimer.stop();
        }
        moduleHintTimer = new javax.swing.Timer(8000, e -> moduleHintBar.setVisible(false));
        moduleHintTimer.setRepeats(false);
        moduleHintTimer.start();
    }

    private javax.swing.Timer moduleHintTimer;

    /** Кнопка «Приёмные карты» видна, только если ВЫБРАННЫЙ экран модульный (D2); пропала (модуль убрали, сцену
     *  сменили) — возврат в «Расключение экрана», чтобы не остаться на скрытом виде. */
    private void updateCardsViewAvailability() {
        // Кнопка нужна только на модульном ЭКРАНЕ: на обычном экране той же сцены вид пуст («Экран не
        // модульный»), и показывать лишнюю кнопку незачем.
        boolean modular = screens.get() != null
                && com.vjstb.ledscheme.service.ScreenModules.of(screens.get(), model.getWorkspace())
                .isModular();
        cardsViewBtn.setVisible(modular && com.vjstb.ledscheme.service.Modules.isEnabled(com.vjstb.ledscheme.service.Modules.RECEIVERS));
        if (!modular && cardsViewBtn.isSelected()) {
            chainViewBtn.setSelected(true);
            contextBar.setSchemaMode(null);
            viewCards.show(viewContainer, VIEW_CHAIN);
            updateChainOnlyControlsVisibility();
        } else if (modular && cardsViewBtn.isSelected()) {
            cardsView.refresh();
        }
    }

    /** Радиальное меню из 8 шаблонов серпантина (NovaLCT-style «Быстрая прописка») —
     *  выбор шаблона строит и сразу сохраняет цепочку для ТЕКУЩЕГО выбранного порта
     *  по всем не скрытым и ещё не занятым (для сигнала) кабинетам выделенной области. */
    private void showQuickConnectMenu(int rowStart, int rowEnd, int colStart, int colEnd, int screenX, int screenY) {
        Screen scr = screens.get();
        if (scr == null) {
            return;
        }
        java.util.List<RadialMenu.Item> items = new java.util.ArrayList<>();
        for (ChainPatterns.Pattern pattern : ChainPatterns.Pattern.values()) {
            items.add(RadialMenu.Item.leaf(pattern.getLabel(), new com.vjstb.ledscheme.ui.ChainPatternIcon(pattern), () -> {
                java.util.List<String> ids = ChainPatterns.orderedIds(scr, rowStart, rowEnd, colStart, colEnd,
                        pattern, cabId -> !model.isCabinetWiredForSignal(cabId));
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
     *  общую схему сигнала площадки (если выбран этот вид), обзор всех экранов сцены
     *  (если включено «Показать все экраны сцены») либо расключение текущего экрана.
     *  В «Сетевом менеджере» кнопка скрыта (см. {@link #updateChainOnlyControlsVisibility}).
     *  Стартовая папка и качество — те же, что у пакета документации на этапе
     *  «Вывод» (см. {@link CurrentSchemeExporter}). */
    private void exportCurrentScheme() {
        boolean english = settings.getSettings().isEnglishExportNames();
        Scene scene = model.getCurrentScene();
        if (schemaViewBtn.isSelected()) {
            com.vjstb.ledscheme.model.SchemaSheet sheet = model.currentSchemaSheet(SchemaMode.SIGNAL);
            String name = CurrentSchemeExporter.currentSchemaFileName(scene != null ? scene.getName() : null,
                    sheet != null ? sheet.getName() : null, english);
            boolean screensAsWiring = settings.activeProfile().isSchemaScreensAsWiringDiagram();
            CurrentSchemeExporter.export(this, model, settings, name, dpiScale -> {
                com.vjstb.ledscheme.ui.SchemaCanvasPanel c =
                        new com.vjstb.ledscheme.ui.SchemaCanvasPanel(model, SchemaMode.SIGNAL, settings);
                Dimension size = c.getPreferredSize();
                return c.renderImageWithMargin(size.width, size.height, screensAsWiring, dpiScale);
            }, (target,dpiScale) -> {
                var c = new com.vjstb.ledscheme.ui.SchemaCanvasPanel(model, SchemaMode.SIGNAL, settings);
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
            String name = scene.getName() + " " + OutputPaths.term(english, "Все экраны Сигнал", "All screens Signal");
            CurrentSchemeExporter.export(this, model, settings, name, dpiScale -> {
                SceneCanvasPanel overview = new SceneCanvasPanel(model, settings);
                overview.setDetailMode(true, false, false);
                Dimension size = overview.getPreferredSize();
                return overview.renderImageWithLegend(size.width, size.height, dpiScale);
            });
            return;
        }
        com.vjstb.ledscheme.model.CabinetType type = model.typeOf(scr);
        java.util.List<com.vjstb.ledscheme.model.PowerChain> pc = model.powerChainsTouchingScreen(scr);
        java.util.List<SignalChain> sc = model.signalChainsTouchingScreen(scr);
        java.util.List<ControllerInstance> ctrls = model.controllersInScene(scr);
        boolean kw = settings.activeProfile().isPowerUnitKw();
        String name = scr.getName() + " " + OutputPaths.term(english, "Сигнал", "Signal");
        CurrentSchemeExporter.export(this, model, settings, name, dpiScale ->
                com.vjstb.ledscheme.ui.SchemeRenderer.renderImage(scr, type, false, 120, model.getWorkspace(),
                        pc, sc, ctrls, kw, dpiScale));
    }

    /** Общая схема сигнала, если она сейчас показана (переключатель «Общая схема
     *  сигнала» выбран), иначе null — см. PowerStagePanel.schemaPanelIfActive
     *  (симметричный метод) за подробностями назначения. */
    public SchemaPanel schemaPanelIfActive() {
        return schemaViewBtn.isSelected() ? schemaPanel : null;
    }

    /** Человекочитаемая подпись ГЛОБАЛЬНОГО номера порта — локальный номер в пределах
     *  его собственного контроллера (плюс "C{n}·" перед ним, если контроллеров в
     *  сцене несколько — иначе к какому контроллеру относится порт неоднозначно),
     *  а не сквозной номер по всей сцене. Раньше список "Существующие цепочки"
     *  показывал сквозной номер, который не соответствовал локальным номерам сетки
     *  портов (см. Task #75) — выглядело так, будто цепочка "потеряла" свой порт. */
    private String portDisplayLabel(Screen scr, int globalPort) {
        List<ControllerInstance> sceneControllers = model.controllersInScene(model.getCurrentScene());
        ControllerInstance owner = model.controllerForPort(scr, globalPort);
        if (owner == null) {
            return String.valueOf(globalPort);
        }
        int offset = model.portOffsetOf(scr, owner);
        int controllerLocal = globalPort - offset;
        // Раскладываем на (пул/карта, номер В ПРЕДЕЛАХ ETHERNET-пула) — та же формула,
        // что и сетка портов (см. PortPickerPanel/ControllerInstance.ethernetPoolLocalPort) —
        // раньше здесь показывался номер, сквозной по ВСЕМУ контроллеру (с "дырками"
        // от fiber-портов), не совпадающий с новой пер-карточной нумерацией сетки.
        int[] pool = owner.ethernetPoolLocalPort(controllerLocal);
        String portPart;
        if (pool != null && owner.ethernetPoolCount() > 1) {
            portPart = UiText.get("stageWiring", "port.cardNumber", (pool[0] + 1), pool[1]);
        } else {
            portPart = String.valueOf(pool != null ? pool[1] : controllerLocal);
        }
        if (sceneControllers.size() <= 1) {
            return portPart;
        }
        int idx = sceneControllers.indexOf(owner) + 1;
        return "C" + idx + "·" + portPart;
    }

    /** Индексы карт/пулов КОНТРОЛЛЕРА, у которых реально есть хотя бы один выходной
     *  Ethernet-порт — карты только со входными портами (например, входная карта
     *  H2) или только с fiber-портами дают пустой пул и не участвуют в выборе
     *  "текущей карты" (незачем предлагать переключиться на карту, где вообще
     *  нечего расключать). Пустой список — у контроллера вовсе нет выходных
     *  Ethernet-портов (t == null или все карты входные/оптические). */
    private static List<Integer> nonEmptyEthernetPools(ControllerInstance t) {
        if (t == null) {
            return List.of();
        }
        List<Integer> result = new java.util.ArrayList<>();
        for (int p = 0; p < t.ethernetPoolCount(); p++) {
            if (t.ethernetPortCountInPool(p) > 0) {
                result.add(p);
            }
        }
        return result;
    }

    /** Меню «Заменить…»: что можно поставить вместо выбранного контроллера (подбор и правила —
     *  {@link com.vjstb.ledscheme.service.AppModel#controllerReplacementOptions}). */
    private void showReplaceControllerMenu(java.awt.Component anchor) {
        Screen scr = screens.get();
        ControllerInstance current = scr != null ? selectedController(scr) : null;
        if (current == null) {
            JOptionPane.showMessageDialog(this, UiText.get("stageWiring", "controller.choose"),
                    UiText.get("stageWiring", "controller.replace"), JOptionPane.INFORMATION_MESSAGE);
            return;
        }
        var options = model.controllerReplacementOptions(model.getCurrentScene(), current.getId());
        javax.swing.JPopupMenu menu = new javax.swing.JPopupMenu();
        javax.swing.JMenuItem header = new javax.swing.JMenuItem(UiText.get("stageWiring", "controller.replaceWith", current.getLabel()));
        header.setEnabled(false);
        menu.add(header);
        menu.addSeparator();
        if (options.suitable().isEmpty()) {
            javax.swing.JMenuItem none = new javax.swing.JMenuItem(UiText.get("stageWiring", "controller.noMatch"));
            none.setEnabled(false);
            menu.add(none);
        }
        for (EquipmentPreset p : options.suitable()) {
            javax.swing.JMenuItem item = new javax.swing.JMenuItem(UiText.get("stageWiring", "controller.portCount", p.getName(), p.previewPortCount()));
            item.addActionListener(e -> replaceControllerWith(current, p));
            menu.add(item);
        }
        if (options.hidden() > 0) {
            menu.addSeparator();
            javax.swing.JMenuItem hidden = new javax.swing.JMenuItem(UiText.get("stageWiring", "controller.hidden", options.hidden()));
            hidden.setEnabled(false);
            menu.add(hidden);
        }
        menu.show(anchor, 0, anchor.getHeight());
    }

    private static String cardsWord(int n) {
        String key = UiText.en() ? (n == 1 ? "cards.one" : "cards.plural")
                : ChainLinks.plural(n, "cards.one", "cards.few", "cards.plural");
        return UiText.get("stageWiring", key);
    }

    private void replaceControllerWith(ControllerInstance current, EquipmentPreset preset) {
        List<String> cardOrder = null;
        Scene scene = model.getCurrentScene();
        if (model.cardTemplatesOf(preset).size() > 1) {
            // Модульная модель (H-серия): порты появятся только после сборки карт — заранее говорим,
            // сколько карт нужно, чтобы расключение не сломалось
            var need = model.minimumCardsToKeepWiring(scene, current.getId(), preset);
            if (need.occupied() > 0) {
                String msg;
                if (need.cardsNeeded() < 0) {
                    msg = UiText.get("stageWiring", "controller.tooFewPorts", need.occupied(), preset.getName(),
                            (need.maxOutputCards() != null
                            ? UiText.get("stageWiring", "controller.cardLimit", need.maxOutputCards()) : ""));
                } else {
                    msg = UiText.get("stageWiring", "controller.requiredCards", need.occupied(), need.cardsNeeded(),
                            cardsWord(need.cardsNeeded()), need.cardName(), need.portsPerCard());
                }
                JOptionPane.showMessageDialog(this, msg, UiText.get("stageWiring", "controller.replace"), JOptionPane.WARNING_MESSAGE);
            }
            cardOrder = new com.vjstb.ledscheme.ui.AssembleCardsDialog(
                    javax.swing.SwingUtilities.getWindowAncestor(this), preset, model.cardTemplatesOf(preset),
                    preset.getDefaultCardTemplateIds(), UiText.get("stageWiring", "controller.configure", preset.getName()),
                    UiText.get("stageWiring", "controller.replace")).showDialog();
            if (cardOrder == null) {
                return;
            }
        }
        try {
            boolean reset = false;
            String problem = model.controllerReplacementProblem(scene, current.getId(), preset.getId(), cardOrder);
            if (problem != null) {
                int chains = model.chainsOnController(scene, current.getId());
                int answer = JOptionPane.showConfirmDialog(this, UiText.get("stageWiring", "controller.resetPrompt", problem, chains), UiText.get("stageWiring", "controller.replace"),
                        JOptionPane.YES_NO_OPTION, JOptionPane.WARNING_MESSAGE);
                if (answer != JOptionPane.YES_OPTION) {
                    return;
                }
                reset = true;
            }
            var mapping = model.replaceController(scene, current.getId(), preset.getId(), cardOrder, reset);
            boolean renumbered = mapping.entrySet().stream().anyMatch(en -> !en.getKey().equals(en.getValue()));
            if (renumbered) {
                StringBuilder sb = new StringBuilder(UiText.get("stageWiring", "controller.remapped"));
                mapping.forEach((from, to) -> {
                    if (!from.equals(to)) {
                        sb.append(UiText.get("stageWiring", "controller.remappedPort")).append(from).append(" → ").append(to).append('\n');
                    }
                });
                sb.append(UiText.get("stageWiring", "controller.canUndo"));
                JOptionPane.showMessageDialog(this, sb.toString(), UiText.get("stageWiring", "controller.replaced"),
                        JOptionPane.INFORMATION_MESSAGE);
            }
        } catch (RuntimeException ex) {
            JOptionPane.showMessageDialog(this, ex.getMessage(), UiText.get("stageWiring", "controller.replace"), JOptionPane.ERROR_MESSAGE);
        }
    }

    /** Контроллер, чьи порты сейчас показаны — выбранный явно (ЛКМ по строке), или
     *  первый в сцене по умолчанию, если выбор ещё не сделан/устарел (контроллер
     *  удалён). null — контроллеров в сцене нет вовсе. */
    private ControllerInstance selectedController(Screen scr) {
        List<ControllerInstance> sceneControllers = model.controllersInScene(model.getCurrentScene());
        if (sceneControllers.isEmpty()) {
            return null;
        }
        if (selectedControllerId != null) {
            for (ControllerInstance ci : sceneControllers) {
                if (ci.getId().equals(selectedControllerId)) {
                    return ci;
                }
            }
        }
        return sceneControllers.get(0);
    }

    /** Выбирает порт как цель для СЛЕДУЮЩЕЙ цепочки — сама цепочка теперь
     *  начинается по клику на непрописанный кабинет (см. ChainInteractionController
     *  .setStarter в конструкторе), а не здесь. */
    private String routedLabel(com.vjstb.ledscheme.model.OpticalRoute.Port port) {
        return com.vjstb.ledscheme.service.OpticalRouting.label(model.getCurrentScene(), port)
                + (com.vjstb.ledscheme.service.OpticalRouting.valid(model, model.getCurrentScene(), port) ? ""
                : " [" + UiText.get("opticalRouting", "unavailable") + "]");
    }

    private void chooseBackupChain(com.vjstb.ledscheme.model.OpticalRoute.Port port, Integer direct) {
        chainCtrl.finish();
        if (chainCtrl.isChainBuilding() || model.getCurrentScene() == null) return;
        backupChainMenu(port, direct).show(portPicker, 0, 0);
    }

    private javax.swing.JPopupMenu backupChainMenu(com.vjstb.ledscheme.model.OpticalRoute.Port port, Integer direct) {
        javax.swing.JPopupMenu menu = new javax.swing.JPopupMenu();
        for (SignalChain chain : model.getCurrentScene().getSignalChains()) {
            if (chain.getCabinetInstanceIds().isEmpty()) continue;
            String label = chain.getRoutedPort() != null ? routedLabel(chain.getRoutedPort())
                    : chain.getPortNumber() != null ? portDisplayLabel(screens.get(), chain.getPortNumber()) : UiText.get("stageWiring", "port.none");
            javax.swing.JMenuItem item = new javax.swing.JMenuItem(UiText.get("opticalRouting", "backupFor", label));
            item.addActionListener(e -> {
                try {
                    if (port != null) model.setRoutedSignalBackup(chain.getId(), port);
                    else model.setDirectSignalBackup(chain.getId(), direct);
                } catch (IllegalArgumentException ex) { JOptionPane.showMessageDialog(this, ex.getMessage()); }
                refresh();
            });
            menu.add(item);
        }
        return menu;
    }

    private void selectPort(int port) {
        Screen scr = screens.get();
        if (scr == null) {
            return;
        }
        if (model.controllersInScene(model.getCurrentScene()).isEmpty()) {
            JOptionPane.showMessageDialog(this,
                    UiText.get("stageWiring", "controller.missing"),
                    UiText.get("stageWiring", "controller.unassigned"), JOptionPane.WARNING_MESSAGE);
            return;
        }
        if (model.isPortReservedAsBackup(scr, port)) {
            JOptionPane.showMessageDialog(this,
                    UiText.get("stageWiring", "backup.portInUse", port),
                    UiText.get("stageWiring", "backup.reserved"), JOptionPane.WARNING_MESSAGE);
            return;
        }
        activeRoutedPort = null;
        activePort = port;
        // Завершает (сохраняет) то, что строилось для ПРЕЖНЕГО порта.
        chainCtrl.finish();
        refresh();
    }

    /** После сохранения цепочки на {@code justCommittedPort} — переводит activePort
     *  на СЛЕДУЮЩИЙ свободный (без своей цепочки, не зарезервированный под бэкап)
     *  Ethernet-порт ТОЙ ЖЕ карты/пула. Не находит такой — activePort остаётся как
     *  есть (пул исчерпан или контроллер без карт/пулов), клик по кнопке порта
     *  по-прежнему остаётся основным способом переключиться. Без этого при
     *  нескольких «Быстрых подключениях» подряд (протяжка → выбор шаблона серпантина
     *  → повтор, без явного клика по новой кнопке порта между ними) вторая цепочка
     *  молча садилась на ТОТ ЖЕ порт, что и первая (баг-репорт: два одинаковых
     *  "Порт К2·1" в списке цепочек при быстрой последовательной прописке). */
    private void advanceActivePortAfterCommit(int justCommittedPort) {
        Screen scr = screens.get();
        ControllerInstance owner = scr != null ? model.controllerForPort(scr, justCommittedPort) : null;
        if (owner == null) {
            return;
        }
        int offset = model.portOffsetOf(scr, owner);
        int[] pool = owner.ethernetPoolLocalPort(justCommittedPort - offset);
        if (pool == null) {
            return;
        }
        int poolIdx = pool[0];
        int poolSize = owner.ethernetPortCountInPool(poolIdx);
        for (int local = pool[1] + 1; local <= poolSize; local++) {
            int candidateGlobal = offset + owner.globalPortFor(poolIdx, local);
            if (model.signalChainByPort(scr, candidateGlobal, false) == null
                    && !model.isPortReservedAsBackup(scr, candidateGlobal)) {
                activePort = candidateGlobal;
                return;
            }
        }
    }

    /** После удаления возвращаемся к освободившемуся порту, а не оставляем
     *  автопереход на следующий. Восстанавливаем также контроллер и карту:
     *  номера портов в цепочках сквозные по сцене, а в сетке и хоткеях — локальные. */
    private void deleteChainAndSelectFreedPort(String chainId) {
        Scene scene = model.getCurrentScene();
        if (scene == null) {
            return;
        }
        SignalChain chain = scene.getSignalChains().stream()
                .filter(c -> c.getId().equals(chainId)).findFirst().orElse(null);
        if (chain == null) {
            return;
        }
        Integer port = chain.getPortNumber();
        var routed = chain.getRoutedPort();
        // Закончить текущий жест до смены порта, чтобы его обработчик не продолжил
        // писать в удалённую цепочку и не перезаписал новый выбор автопереходом.
        chainCtrl.finish();
        if (chainCtrl.isChainBuilding()) {
            return; // Ошибка сохранения: пользователь должен иметь возможность исправить жест.
        }
        model.deleteSignalChain(chainId);
        if (routed != null) {
            activePort = null;
            activeRoutedPort = com.vjstb.ledscheme.service.OpticalRouting.valid(model, model.getCurrentScene(), routed) ? routed : null;
            selectedControllerId = routed.controllerId();
        } else { activeRoutedPort = null; }
        Screen scr = screens.get();
        ControllerInstance owner = scr != null && port != null ? model.controllerForPort(scr, port) : null;
        if (owner != null && model.signalChainByPort(scr, port, false) == null
                && !model.isPortReservedAsBackup(scr, port)) {
            int[] pool = owner.ethernetPoolLocalPort(port - model.portOffsetOf(scr, owner));
            if (pool != null) {
                selectedControllerId = owner.getId();
                selectedCardPool = pool[0];
                activePort = port;
            }
        }
        refresh();
    }

    /** Хоткей 1-9/0 (глобальный обработчик в MainFrame) — то же самое, что клик по
     *  кнопке порта в сетке портов контроллера. Цифра — номер порта В ПРЕДЕЛАХ
     *  Ethernet-пула ТЕКУЩЕЙ выбранной карты показанного контроллера (см.
     *  selectedCardPool/ControllerInstance.ethernetPoolLocalPort/globalPortFor) — не
     *  обязательно первой: у многих контроллеров (например Novastar H-серии)
     *  первая карта входная и не имеет вообще ни одного выходного Ethernet-порта,
     *  раньше хоткей был жёстко привязан к пулу 0 и на таких контроллерах молча
     *  ничего не делал (баг-репорт: "первые карты обычно входные"). Для
     *  контроллеров с одной (или без) картой выбор не показывается пользователю
     *  и всегда указывает на единственный существующий пул — поведение не
     *  меняется. */
    public void selectPortByHotkey(int poolLocalPort) {
        Screen scr = screens.get();
        if (scr == null) {
            return;
        }
        ControllerInstance selected = selectedController(scr);
        if (selected == null) {
            // Контроллеров в сцене нет вовсе — раньше здесь падали на legacy
            // Screen.signalPortCount и хоткей мог создать цепочку на несуществующий
            // порт (тот же баг, что и в selectPort/PortPickerPanel).
            return;
        }
        int offset = model.portOffsetOf(scr, selected);
        List<Integer> nonEmptyPools = nonEmptyEthernetPools(selected);
        if (nonEmptyPools.isEmpty()) {
            return;
        }
        int pool = selectedCardPool != null && nonEmptyPools.contains(selectedCardPool)
                ? selectedCardPool : nonEmptyPools.get(0);
        int controllerLocal = selected.globalPortFor(pool, poolLocalPort);
        if (controllerLocal < 0) {
            return;
        }
        selectPort(offset + controllerLocal);
    }

    private static final int SIDE_WIDTH = 300;

    private JPanel buildSide() {
        JPanel body = UiKit.vboxFixedWidth(SIDE_WIDTH);
        body.setBorder(BorderFactory.createEmptyBorder(6, 8, 6, 8));

        controllerListPanel.setLayout(new BoxLayout(controllerListPanel, BoxLayout.Y_AXIS));
        JPanel controllersBody = UiKit.vbox();
        controllersBody.add(controllerListPanel);
        JPanel addRow = new JPanel(new BorderLayout(4, 0));
        addRow.setAlignmentX(LEFT_ALIGNMENT);
        addRow.setMaximumSize(new Dimension(Integer.MAX_VALUE, 28));
        controllerTypeCombo.setRenderer(new javax.swing.DefaultListCellRenderer() {
            @Override
            public java.awt.Component getListCellRendererComponent(javax.swing.JList<?> list, Object value,
                    int index, boolean isSelected, boolean cellHasFocus) {
                super.getListCellRendererComponent(list, value, index, isSelected, cellHasFocus);
                if (value instanceof EquipmentPreset ct) {
                    setText(UiText.get("stageWiring", "controller.portCount", ct.getName(), ct.previewPortCount()));
                }
                return this;
            }
        });
        JButton addCtrl = new JButton(UiText.get("stageWiring", "controller.addShort"));
        addCtrl.addActionListener(e -> {
            Screen scr = screens.get();
            EquipmentPreset sel = (EquipmentPreset) controllerTypeCombo.getSelectedItem();
            if (scr == null || sel == null) {
                return;
            }
            // Комплектация карт собирается пользователем ТОЛЬКО когда у пресета
            // РЕАЛЬНО есть выбор (>1 шаблона карт) — тот же AssembleCardsDialog,
            // что и у остального оборудования (SchemaPanel.addNode), просто с
            // порогом ">1" вместо "не пусто": контроллер с 0 или 1 шаблоном
            // копируется целиком без лишнего диалога (см. class-javadoc
            // ControllerInstance/AppModel#addControllerToScreen).
            List<String> cardOrder = null;
            if (model.cardTemplatesOf(sel).size() > 1) {
                cardOrder = new com.vjstb.ledscheme.ui.AssembleCardsDialog(
                        javax.swing.SwingUtilities.getWindowAncestor(this), sel, model.cardTemplatesOf(sel),
                        sel.getDefaultCardTemplateIds(), UiText.get("stageWiring", "controller.configure", sel.getName()),
                        UiText.get("stageWiring", "controller.add")).showDialog();
                if (cardOrder == null) {
                    return;
                }
            }
            List<String> finalCardOrder = cardOrder;
            try {
                model.addControllerToScreen(scr, sel.getId(), finalCardOrder);
            } catch (RuntimeException ex) {
                JOptionPane.showMessageDialog(this, ex.getMessage(), UiText.get("stageWiring", "error"), JOptionPane.ERROR_MESSAGE);
            }
        });
        JButton editCtrl = new JButton(UiText.get("stageWiring", "controller.copyEdit"));
        editCtrl.setToolTipText(UiText.get("stageWiring", "controller.copyTip"));
        editCtrl.addActionListener(e -> {
            EquipmentPreset sel = (EquipmentPreset) controllerTypeCombo.getSelectedItem();
            if (sel == null) {
                return;
            }
            EquipmentPreset copy = model.addEquipmentPresetCopy(sel, UiText.get("stageWiring", "controller.copyName", sel.getName()));
            EquipmentPresetDialog.Result r = new EquipmentPresetDialog(
                    javax.swing.SwingUtilities.getWindowAncestor(this), model, copy).showDialog();
            if (r != null) {
                try {
                    model.updateEquipmentPreset(copy, SchemaMode.SIGNAL, r.category(), r.name(), r.description(),
                            r.customCategoryLabel(), r.company());
                    model.setEquipmentPresetSeries(copy, r.seriesId(), r.maxInputCards(), r.maxOutputCards());
                    if (r.category() == SchemaNodeType.CONTROLLER) {
                        model.setControllerPresetFields(copy, r.vendor(), r.portCount(), r.portBandwidthMbps(),
                                r.inputPortCount(), r.loopPort());
                    }
                } catch (RuntimeException ex) {
                    JOptionPane.showMessageDialog(this, ex.getMessage(), UiText.get("stageWiring", "error"), JOptionPane.ERROR_MESSAGE);
                }
            }
        });
        JButton cardsCtrl = new JButton(UiText.get("stageWiring", "controller.cards"));
        cardsCtrl.setToolTipText(UiText.get("stageWiring", "controller.cardsTip"));
        cardsCtrl.addActionListener(e -> {
            EquipmentPreset sel = (EquipmentPreset) controllerTypeCombo.getSelectedItem();
            if (sel == null) {
                return;
            }
            boolean shared = model.isSharedEquipmentPreset(sel.getId());
            com.vjstb.ledscheme.ui.CardsConfigDialog dlg = new com.vjstb.ledscheme.ui.CardsConfigDialog(
                    javax.swing.SwingUtilities.getWindowAncestor(this),
                    sel.getName(), com.vjstb.ledscheme.ui.CardsConfigDialog.forPreset(model, sel), model, shared);
            dlg.setVisible(true);
        });
        // Комбобокс — на СВОЕЙ строке во всю ширину сайдбара, кнопки — отдельной
        // строкой ПОД ним (FlowLayout сам переносит на вторую строку, если не
        // помещаются) — раньше оба делили одну BorderLayout-строку (комбобокс
        // CENTER, кнопки EAST), и с тремя кнопками (особенно "Скопировать и
        // править…" — длиннее старого "Редактировать…") комбобокс выдавливался
        // почти до нулевой ширины в фиксированной ширине сайдбара (SIDE_WIDTH) —
        // баг-репорт: "пропала возможность выбирать тип контроллера в прописи".
        addRow.add(controllerTypeCombo, BorderLayout.CENTER);
        JPanel addButtons = new JPanel(new FlowLayout(FlowLayout.LEFT, 4, 0));
        addButtons.setAlignmentX(LEFT_ALIGNMENT);
        JButton replaceCtrl = new JButton(UiText.get("stageWiring", "controller.replaceShort"));
        replaceCtrl.setToolTipText(UiText.get("stageWiring", "controller.replaceTip"));
        replaceCtrl.addActionListener(e -> showReplaceControllerMenu(replaceCtrl));
        addButtons.add(addCtrl);
        addButtons.add(replaceCtrl);
        addButtons.add(editCtrl);
        addButtons.add(cardsCtrl);
        controllersBody.add(UiKit.vgap());
        controllersBody.add(addRow);
        controllersBody.add(UiKit.vgap(4));
        controllersBody.add(addButtons);
        controllersSection = UiKit.dynamicSection(UiText.get("stageWiring", "controller.scene"), controllersBody);
        body.add(controllersSection);
        body.add(UiKit.vgap());

        portCountLabel.setForeground(Palette.MUTED);
        body.add(portCountLabel);
        body.add(UiKit.vgap());

        // Видна, только если у контроллера НЕСКОЛЬКО карт с выходными Ethernet-
        // портами — выбирает, какую из них показывают хоткеи 1-9/0 (сама сетка
        // портов справа всегда рисует ВСЕ карты сразу, этот выбор влияет только
        // на хоткеи, см. selectPortByHotkey).
        cardPoolCombo.setRenderer(new javax.swing.DefaultListCellRenderer() {
            @Override
            public java.awt.Component getListCellRendererComponent(javax.swing.JList<?> list, Object value,
                    int index, boolean isSelected, boolean cellHasFocus) {
                super.getListCellRendererComponent(list, value, index, isSelected, cellHasFocus);
                if (value instanceof Integer poolIdx) {
                    Screen scr = screens.get();
                    ControllerInstance sel = scr != null ? selectedController(scr) : null;
                    // Тот же баг-репорт/фикс, что в PortPickerPanel.rebuild -- t.getCards()
                    // .get(poolIdx) считает СЫРОЙ индекс (все карты подряд, включая чисто
                    // входные), sendingCardAt(poolIdx) резолвит ТЕМ ЖЕ способом, что и сама
                    // нумерация Ethernet-пулов (см. её javadoc в ControllerInstance).
                    com.vjstb.ledscheme.model.SchemaCard sendingCard = sel != null ? sel.sendingCardAt(poolIdx) : null;
                    String cardName = sendingCard != null ? sendingCard.getName() : "";
                    setText(UiText.get("stageWiring", "card.title", (poolIdx + 1), (cardName.isEmpty() ? "" : " — " + cardName)));
                }
                return this;
            }
        });
        cardPoolCombo.addActionListener(e -> {
            Integer sel = (Integer) cardPoolCombo.getSelectedItem();
            if (sel != null && !sel.equals(selectedCardPool)) {
                selectedCardPool = sel;
                refresh();
            }
        });
        cardPoolRow = new JPanel(new BorderLayout(6, 0));
        cardPoolRow.setAlignmentX(LEFT_ALIGNMENT);
        cardPoolRow.setMaximumSize(new Dimension(Integer.MAX_VALUE, 28));
        cardPoolRow.add(new JLabel(UiText.get("stageWiring", "card.current")), BorderLayout.WEST);
        cardPoolRow.add(cardPoolCombo, BorderLayout.CENTER);
        body.add(cardPoolRow);
        body.add(UiKit.vgap());

        // portPicker наполняется кнопками в rebuild(), уже после первой сборки — динамическая секция.
        portsSection = UiKit.dynamicSection(UiText.get("stageWiring", "controller.ports"), portPicker);
        body.add(portsSection);
        body.add(UiKit.vgap());

        JButton clear = new JButton(UiText.get("stageWiring", "signal.clear"));
        clear.addActionListener(e -> {
            if (JOptionPane.showConfirmDialog(this, UiText.get("stageWiring", "signal.clearPrompt"),
                    UiText.get("stageWiring", "confirm"), JOptionPane.OK_CANCEL_OPTION) == JOptionPane.OK_OPTION) {
                model.clearChainsOfMode(com.vjstb.ledscheme.model.CanvasKind.SIGNAL);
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
        body.add(UiKit.vgap());
        body.add(UiKit.section(UiText.get("stageWiring", "stats.screen"), statsBody));

        // Статистика ПО ВСЕЙ СЦЕНЕ, отдельно от статистики активного экрана — см.
        // тот же блок и его javadoc в PowerStagePanel (запрос: «под статистикой
        // экрана показывать ещё статистику по сцене», распространён и на Сигнал).
        JPanel sceneStatsBody = UiKit.vbox();
        sceneStatsBody.add(statRow(UiText.get("stageWiring", "stats.screens"), sceneStatScreens));
        sceneStatsBody.add(statRow(UiText.get("stageWiring", "stats.cabinets"), sceneStatCount));
        sceneStatsBody.add(statRow(UiText.get("stageWiring", "stats.power"), sceneStatPower));
        sceneStatsBody.add(statRow(UiText.get("stageWiring", "stats.weight"), sceneStatWeight));
        body.add(UiKit.vgap());
        sceneStatsSection = UiKit.dynamicSection(UiText.get("stageWiring", "stats.scene"), sceneStatsBody);
        body.add(sceneStatsSection);
        body.add(javax.swing.Box.createVerticalGlue());

        return body;
    }

    private void refresh() {
        Screen scr = screens.get();
        boolean has = scr != null;
        updateCardsViewAvailability();

        DefaultComboBoxModel<EquipmentPreset> ctrlModel = new DefaultComboBoxModel<>();
        for (EquipmentPreset ct : model.getEquipmentPresets()) {
            if (ct.getCategory() == SchemaNodeType.CONTROLLER) {
                ctrlModel.addElement(ct);
            }
        }
        controllerTypeCombo.setModel(ctrlModel);

        controllerListPanel.removeAll();
        // Контроллеры общие для ВСЕЙ сцены (см. Task #58) — экраны одной сцены
        // должны видеть все добавленные в сцену контроллеры, а не только те,
        // что физически хранятся под текущим экраном.
        List<ControllerInstance> sceneControllers = has
                ? model.controllersInScene(model.getCurrentScene()) : List.of();
        if (has) {
            if (sceneControllers.isEmpty()) {
                controllerListPanel.add(UiKit.muted(UiText.get("stageWiring", "controller.empty")));
            }
            for (int i = 0; i < sceneControllers.size(); i++) {
                ControllerInstance ci = sceneControllers.get(i);
                int px = ControllerInstance.maxPixelsFor(ci.getPortBandwidthMbps(), scr.getRefreshRateHz(),
                        scr.getColorBitDepth());
                // Имя типа-источника — ТОЛЬКО для показа (см. class-javadoc
                // ControllerInstance: карты/порты уже заморожены на самом экземпляре,
                // а не резолвятся из этого поиска) — просто находим пресет по id
                // среди уже загруженного списка библиотеки, без нового API.
                String typeName = model.getEquipmentPresets().stream()
                        .filter(p -> p.getId().equals(ci.getControllerTypeId()))
                        .map(EquipmentPreset::getName).findFirst().orElse(null);
                String label = UiText.get("stageWiring", "controller.summary", ci.getLabel(), (typeName != null ? " — " + typeName : ""),
                        ci.effectivePortCount(), px, scr.getRefreshRateHz(), scr.getColorBitDepth());
                controllerListPanel.add(controllerRow(scr, ci, label, i));
            }
        }
        UiKit.recapHeight(controllersSection);
        // Баг-репорт: добавленный контроллер (напр. 4-й) не появлялся в списке и
        // список не скроллился/растягивался — recapHeight() пересчитывает только
        // maximumSize секции, но без revalidate() BoxLayout родителя (и, выше по
        // дереву, JScrollPane боковой панели) не переразмечается, поэтому новый
        // preferredSize так и не долетал до вьюпорта. У chainsSection/chainListPanel
        // ниже эта пара вызовов уже была — здесь её просто не хватало.
        controllerListPanel.revalidate();
        controllerListPanel.repaint();

        ControllerInstance selected = has ? selectedController(scr) : null;
        if (has && selected != null) {
            // Порты показанной сетки — ТОЛЬКО выбранного контроллера, локальными
            // номерами, а не сквозная сумма по всем контроллерам сцены (Task #73).
            int total = selected.effectivePortCount();
            int usable = selected.effectiveEthernetPortCount();
            // Если на картах есть fiber-группы — они физически существуют (считаются
            // в total, влияют на смещение портов следующего контроллера сцены), но не
            // предлагаются для расключения экрана (см. PortPickerPanel, Task #17):
            // явно показываем оба числа, иначе "Портов: 18" выглядит как расхождение
            // с сеткой, где реально доступно меньше (баг-репорт: "всё ещё 18 портов").
            String countText = usable == total ? String.valueOf(total)
                    : UiText.get("stageWiring", "controller.ethernetPorts", usable, total, (total - usable));
            portCountLabel.setText(UiText.get("stageWiring", "controller.portSummary", countText, selected.getLabel()));
        } else if (has) {
            portCountLabel.setText(UiText.get("stageWiring", "controller.addHint"));
        } else {
            portCountLabel.setText(" ");
        }
        portPicker.setActiveRoutedPort(activeRoutedPort);
        portPicker.rebuild(activePort, selected, pendingCardBackupControllerId, pendingCardBackupPoolIdx);
        UiKit.recapHeight(portsSection);

        // Выбор "текущей карты" для хоткеев — показываем переключатель, только если
        // у контроллера реально ЕСТЬ выбор (2+ карты с выходными Ethernet-портами);
        // сама сетка портов выше рисует ВСЕ карты одновременно независимо от этого.
        List<Integer> nonEmptyPools = nonEmptyEthernetPools(has ? selected : null);
        if (selectedCardPool == null || !nonEmptyPools.contains(selectedCardPool)) {
            selectedCardPool = nonEmptyPools.isEmpty() ? null : nonEmptyPools.get(0);
        }
        cardPoolRow.setVisible(nonEmptyPools.size() > 1);
        if (nonEmptyPools.size() > 1) {
            DefaultComboBoxModel<Integer> poolModel = new DefaultComboBoxModel<>();
            for (int p : nonEmptyPools) {
                poolModel.addElement(p);
            }
            cardPoolCombo.setModel(poolModel);
            cardPoolCombo.setSelectedItem(selectedCardPool);
        }

        chainListPanel.removeAll();
        if (has) {
            // По всей сцене (не только scr.getSignalChains()) — та же причина, что
            // и для питания (Task #64/#68): цепочка хранится на ОДНОМ экране, а
            // начаться могла на этом.
            var chains = model.signalChainsTouchingScreen(scr);
            if (chains.isEmpty()) {
                chainListPanel.add(UiKit.muted(UiText.get("stageWiring", "chain.empty")));
            }
            boolean trackLoad = settings.activeProfile().isLoadTrackingEnabled();
            Scene scene = model.getCurrentScene();
            for (int i = 0; i < chains.size(); i++) {
                SignalChain c = chains.get(i);
                boolean crossScreen = ChainLinks.leaves(scr, c.getCabinetInstanceIds());
                // Как и в Питании (Task #80) — текущая нагрузка (в пикселях) показывается
                // ВСЕГДА, предупреждение/кнопка «Я знаю» — только если включён контроль
                // нагрузки в Предпочтениях (см. AppModel.signalChainLoadStatus, дублирует
                // уже готовый паттерн PowerStagePanel.refresh()).
                AppModel.SignalChainLoadStatus status = model.signalChainLoadStatus(scene, c);
                String label = (c.getRoutedPort() != null ? routedLabel(c.getRoutedPort()) : c.getPortNumber() != null ? UiText.get("stageWiring", "port.label", portDisplayLabel(scr, c.getPortNumber())) : UiText.get("stageWiring", "port.none"))
                        + (c.isBackup() ? UiText.get("stageWiring", "backup.suffix") : "") + " · "
                        // D4: состав словами, как на экране — «3 карты, 2 каб.»; без карт это прежнее «N каб.»
                        + ChainLinks.countsText(scene, c.getCabinetInstanceIds())
                        + (c.getBackupRoutedPort() != null ? UiText.get("stageWiring", "backup.port", routedLabel(c.getBackupRoutedPort())) : c.getBackupPortNumber() != null
                                ? UiText.get("stageWiring", "backup.port", portDisplayLabel(scr, c.getBackupPortNumber())) : "")
                        + (crossScreen ? UiText.get("stageWiring", "chain.continued") : "")
                        + " · " + UiKit.fmt(status.loadPixels()) + " px";
                AppModel.SignalChainLoadStatus warnStatus = trackLoad ? status : null;
                chainListPanel.add(chainRow(label, com.vjstb.ledscheme.ui.SignalChainColors.color(c, model.controllersInScene(scene)), warnStatus,
                        () -> model.acknowledgeSignalChainOverload(scene, c), () -> deleteChainAndSelectFreedPort(c.getId()),
                        c));
            }
        }
        UiKit.recapHeight(chainsSection);
        chainListPanel.revalidate();
        chainListPanel.repaint();

        if (has && showAllScreens.isSelected() && model.getCurrentScene() != null) {
            // Показана вся сцена — статистика одного активного экрана не даёт полной
            // картины, показываем сумму по всем экранам сцены (Task #71).
            java.util.List<Screen> screens = model.getCurrentScene().getScreens();
            ScreenStats s = ScreenLogic.aggregateStats(screens, model::typeOf, model.getWorkspace());
            statCabinetType.setText(cabinetTypeSummary(screens));
            statRes.setText(UiText.get("stageWiring", "stats.screenCount", screens.size()));
            statSize.setText("—");
            statCount.setText(String.valueOf(s.activeCabinetCount()));
            statPower.setText(UiKit.displayPower(s.totalPowerW(), settings.activeProfile().isPowerUnitKw()));
            statWeight.setText(UiText.get("stageWiring", "unit.kg", UiKit.fmt(s.totalWeightKg())));
        } else if (has) {
            ScreenStats s = ScreenLogic.stats(scr, model.typeOf(scr), model.getWorkspace());
            com.vjstb.ledscheme.model.CabinetType ct = model.typeOf(scr);
            statCabinetType.setText(ct != null ? ct.getName() : "—");
            statRes.setText(s.resolutionWidthPx() + " × " + s.resolutionHeightPx() + " px");
            double[] physicalMm = ScreenLogic.physicalSizeMm(scr, ct, model.getWorkspace());
            statSize.setText(UiText.get("stageWiring", "unit.dimensions", UiKit.fmt(physicalMm[0]), UiKit.fmt(physicalMm[1])));
            statCount.setText(String.valueOf(s.activeCabinetCount()));
            statPower.setText(UiKit.displayPower(s.totalPowerW(), settings.activeProfile().isPowerUnitKw()));
            statWeight.setText(UiText.get("stageWiring", "unit.kg", UiKit.fmt(s.totalWeightKg())));
        } else {
            statCabinetType.setText("—");
            statRes.setText("—");
            statSize.setText("—");
            statCount.setText("—");
            statPower.setText("—");
            statWeight.setText("—");
        }

        boolean sceneStatsEnabled = settings.activeProfile().isSignalSceneStatsEnabled();
        sceneStatsSection.setVisible(sceneStatsEnabled);
        if (sceneStatsEnabled) {
            Scene sceneForStats = model.getCurrentScene();
            java.util.List<Screen> sceneScreens = sceneForStats != null ? sceneForStats.getScreens() : List.of();
            if (!sceneScreens.isEmpty()) {
                ScreenStats ss = ScreenLogic.aggregateStats(sceneScreens, model::typeOf, model.getWorkspace());
                sceneStatScreens.setText(String.valueOf(sceneScreens.size()));
                sceneStatCount.setText(String.valueOf(ss.activeCabinetCount()));
                sceneStatPower.setText(UiKit.displayPower(ss.totalPowerW(), settings.activeProfile().isPowerUnitKw()));
                sceneStatWeight.setText(UiText.get("stageWiring", "unit.kg", UiKit.fmt(ss.totalWeightKg())));
            } else {
                sceneStatScreens.setText("—");
                sceneStatCount.setText("—");
                sceneStatPower.setText("—");
                sceneStatWeight.setText("—");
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

    /** Строка контроллера: ПКМ помечает его «в резерв» (ждём цель), ЛКМ по ДРУГОМУ
     *  контроллеру, пока метка ждёт, создаёт связку основной→резерв между ними —
     *  весь контроллер целиком дублирует порты другого (см. AppModel.setControllerBackupLink),
     *  в отличие от резерва отдельного порта (2×клик по кнопке порта). */
    private javax.swing.JComponent controllerRow(Screen scr, ControllerInstance ci, String baseLabel, int index) {
        List<ControllerInstance> sceneControllers = model.controllersInScene(model.getCurrentScene());
        String suffix = "";
        if (ci.getBackupControllerId() != null) {
            ControllerInstance backup = findController(sceneControllers, ci.getBackupControllerId());
            suffix = UiText.get("stageWiring", "backup.target", (backup != null ? backup.getLabel() : "?"));
        } else {
            for (ControllerInstance other : sceneControllers) {
                if (ci.getId().equals(other.getBackupControllerId())) {
                    suffix = UiText.get("stageWiring", "backup.for", other.getLabel());
                    break;
                }
            }
        }
        boolean pending = ci.getId().equals(pendingBackupControllerId);
        ControllerInstance currentSelection = selectedController(scr);
        boolean selected = currentSelection != null && ci.getId().equals(currentSelection.getId());

        JPanel row = new JPanel(new BorderLayout(6, 0));
        row.putClientProperty(com.vjstb.ledscheme.ui.ThemeElementCatalog.ROLE, "controller." + ci.getId());
        row.setAlignmentX(LEFT_ALIGNMENT);
        row.setMaximumSize(new Dimension(Integer.MAX_VALUE, 28));
        // Рамка — резерв (ПКМ, ждём цель); заливка — выбран для показа/расключения
        // портов в сетке справа (ЛКМ, см. Task #73). Оба состояния различимы одновременно.
        row.setBorder(pending ? BorderFactory.createLineBorder(Color.ORANGE, 2) : null);
        row.setBackground(selected ? Palette.ACCENT.darker() : getBackground());
        row.setOpaque(selected);
        JLabel dotLabel = new JLabel("●");
        dotLabel.setForeground(suffix.isEmpty() ? Palette.ACCENT : Color.ORANGE);
        JLabel text = new JLabel(baseLabel + suffix);
        if (selected) {
            text.setForeground(Palette.TEXT);
        }
        JButton del = new JButton("✕");
        del.setName("removeController");
        del.setMargin(new java.awt.Insets(0, 4, 0, 4));
        del.addActionListener(e -> model.removeControllerFromScene(model.getCurrentScene(), ci.getId()));

        // Перетаскивание строки мышью за этот значок — меняет порядок контроллеров
        // сцены (влияет на сквозную нумерацию портов, см. AppModel
        // .reorderControllerInScene, который сам пересчитывает уже расключённые
        // цепочки). Отдельный компонент, а не жест на всей строке — у строки уже
        // занят mousePressed (ЛКМ выбирает контроллер для сетки портов, ПКМ метит
        // резерв, см. ниже), конфликтовать с перетаскиванием было бы нечем различить.
        JLabel dragHandle = new JLabel("⠿");
        dragHandle.setForeground(Palette.MUTED);
        dragHandle.setCursor(java.awt.Cursor.getPredefinedCursor(java.awt.Cursor.MOVE_CURSOR));
        dragHandle.setToolTipText(UiText.get("stageWiring", "controller.reorder"));
        dragHandle.addMouseListener(new java.awt.event.MouseAdapter() {
            @Override
            public void mouseReleased(java.awt.event.MouseEvent e) {
                java.awt.Point dropPoint = javax.swing.SwingUtilities.convertPoint(
                        dragHandle, e.getPoint(), controllerListPanel);
                int dropIndex = controllerDropIndexForY(dropPoint.y);
                if (dropIndex != index) {
                    model.reorderControllerInScene(model.getCurrentScene(), index, dropIndex);
                }
            }
        });
        JPanel west = new JPanel(new FlowLayout(FlowLayout.LEFT, 4, 0));
        west.setOpaque(false);
        west.add(dragHandle);
        west.add(dotLabel);

        row.add(west, BorderLayout.WEST);
        row.add(text, BorderLayout.CENTER);
        row.add(del, BorderLayout.EAST);
        row.setToolTipText(UiText.get("stageWiring", "controller.selectTip"));

        row.addMouseListener(new java.awt.event.MouseAdapter() {
            @Override
            public void mousePressed(java.awt.event.MouseEvent e) {
                if (javax.swing.SwingUtilities.isRightMouseButton(e)) {
                    pendingBackupControllerId = pending ? null : ci.getId();
                    refresh();
                } else if (javax.swing.SwingUtilities.isLeftMouseButton(e) && pendingBackupControllerId != null) {
                    String backupId = pendingBackupControllerId;
                    pendingBackupControllerId = null;
                    if (!backupId.equals(ci.getId())) {
                        try {
                            model.setControllerBackupLink(scr, ci.getId(), backupId);
                        } catch (RuntimeException ex) {
                            JOptionPane.showMessageDialog(SignalStagePanel.this, ex.getMessage(),
                                    UiText.get("stageWiring", "error"), JOptionPane.ERROR_MESSAGE);
                        }
                    }
                    refresh();
                } else if (javax.swing.SwingUtilities.isLeftMouseButton(e)) {
                    // Обычный ЛКМ (не в режиме назначения резерва) — выбрать этот
                    // контроллер для сетки портов (Task #73).
                    selectedControllerId = ci.getId();
                    selectedCardPool = null; // сброс -- при новом контроллере снова первая непустая карта
                    refresh();
                }
            }
        });
        return row;
    }

    /** Индекс вставки для {@link AppModel#reorderControllerInScene} по Y-координате
     *  отпускания мыши В КООРДИНАТАХ {@code controllerListPanel} — тот же приём, что
     *  {@code JList.DropLocation.getIndex()} даёт даром для настоящего JList (тут
     *  список — ряд самодельных панелей на BoxLayout, не JList, поэтому считаем
     *  вручную): первая строка, чей вертикальный центр НИЖЕ точки отпускания —
     *  вставить перед ней; ни одной такой — вставить в конец. */
    private int controllerDropIndexForY(int panelY) {
        int count = controllerListPanel.getComponentCount();
        for (int i = 0; i < count; i++) {
            java.awt.Component c = controllerListPanel.getComponent(i);
            if (panelY < c.getY() + c.getHeight() / 2) {
                return i;
            }
        }
        return count;
    }

    private static ControllerInstance findController(List<ControllerInstance> controllers, String id) {
        for (ControllerInstance ci : controllers) {
            if (ci.getId().equals(id)) {
                return ci;
            }
        }
        return null;
    }

    private javax.swing.JComponent chainRow(String label, java.awt.Color dot, AppModel.SignalChainLoadStatus status,
                                             Runnable onAcknowledge, Runnable onDelete, SignalChain chain) {
        JPanel row = new JPanel(new BorderLayout(6, 0));
        row.putClientProperty(com.vjstb.ledscheme.ui.ThemeElementCatalog.ROLE, "signalChain." + chain.getId());
        row.setName("signal.chain." + chain.getId());
        row.setAlignmentX(LEFT_ALIGNMENT);
        row.setMaximumSize(new Dimension(Integer.MAX_VALUE, 28));
        JLabel dotLabel = new JLabel("●");
        dotLabel.setName("signal.chain.color." + chain.getId());
        dotLabel.setForeground(dot);
        boolean overloaded = status != null && status.overloaded();
        // Подтверждённая перегрузка — серым с пометкой (см. PowerStagePanel.chainRow).
        boolean acknowledged = overloaded && status.acknowledged();
        JLabel text = new JLabel((overloaded ? "⚠ " : "") + label + (acknowledged ? UiText.get("stageWiring", "chain.acknowledged") : ""));
        if (overloaded) {
            text.setForeground(acknowledged ? Palette.MUTED : Palette.WARN);
            text.setToolTipText(UiText.get("stageWiring", "signal.overload", UiKit.fmt(status.loadPixels()),
                    UiKit.fmt(status.capacityPixels()),
                    (acknowledged ? UiText.get("stageWiring", "chain.exportAllowed") : "")));
        }
        // ПКМ по строке — свой цвет цепочки вместо цвета по индексу (Task #4), тот же
        // приём, что и в PowerStagePanel.chainRow/SchemaCanvasPanel.showEdgeMenu.
        // ЛКМ по строке (не по кнопкам справа) — возобновить построение ЭТОЙ цепочки
        // (Task #11/v1.6). Слушатель регистрируется на row, dotLabel И text — см.
        // комментарий в PowerStagePanel.chainRow про то, почему одного row мало.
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
                            ids -> model.updateSignalChain(chain.getId(), ids));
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
                    java.awt.Color chosen = UiKit.showColorChooser(SignalStagePanel.this,
                            UiText.get("stageWiring", "signal.chainColor"), initial, settings);
                    if (chosen != null) {
                        model.setSignalChainColor(chain, chosen.getRGB());
                    }
                });
                menu.add(colorItem);
                if (chain.getColor() != null) {
                    javax.swing.JMenuItem reset = new javax.swing.JMenuItem(UiText.get("stageWiring", "chain.resetColor"));
                    reset.addActionListener(ev -> model.setSignalChainColor(chain, null));
                    menu.add(reset);
                }
                if (chain.getBackupRoutedPort() != null || chain.getBackupPortNumber() != null) {
                    javax.swing.JMenuItem clear = new javax.swing.JMenuItem(UiText.get("opticalRouting", "clearBackup"));
                    clear.addActionListener(ev -> model.setRoutedSignalBackup(chain.getId(), null));
                    menu.add(clear);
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
            ack.setToolTipText(UiText.get("stageWiring", "signal.acknowledgeTip"));
            ack.addActionListener(e -> onAcknowledge.run());
            east.add(ack);
        }
        JButton del = new JButton("✕");
        del.setMargin(new java.awt.Insets(0, 4, 0, 4));
        del.addActionListener(e -> onDelete.run());
        del.setName("deleteChain");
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
    private String cabinetTypeSummary(java.util.List<Screen> screens) {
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
        return com.vjstb.ledscheme.ui.StageSwitcher.SIGNAL;
    }

    @Override
    public boolean handleDigitHotkey(int digit) {
        selectPortByHotkey(digit == 0 ? 10 : digit);
        return true;
    }

    @Override
    public void adaptForShell(com.vjstb.ledscheme.ui.UiShellKind kind) {
        if (kind != com.vjstb.ledscheme.ui.UiShellKind.CLASSIC) {
            contextBar.hideProjectAndScene();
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
