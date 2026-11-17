package com.vjstb.ledscheme.ui;

import com.vjstb.ledscheme.service.AppModel;
import com.vjstb.ledscheme.settings.HotkeyAction;
import com.vjstb.ledscheme.settings.SettingsManager;
import com.vjstb.ledscheme.ui.stage.LibrariesStagePanel;
import com.vjstb.ledscheme.ui.stage.OutputStagePanel;
import com.vjstb.ledscheme.ui.stage.PowerStagePanel;
import com.vjstb.ledscheme.ui.stage.SetupStagePanel;
import com.vjstb.ledscheme.ui.stage.SignalStagePanel;
import com.vjstb.ledscheme.ui.stage.VisualizationStagePanel;
import java.awt.BorderLayout;
import java.awt.CardLayout;
import java.awt.Component;
import java.awt.Dimension;
import java.awt.KeyEventDispatcher;
import java.awt.KeyboardFocusManager;
import java.awt.event.KeyEvent;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.util.List;
import javax.swing.BorderFactory;
import javax.swing.JFrame;
import javax.swing.JLabel;
import javax.swing.JMenuItem;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JPopupMenu;
import javax.swing.SwingUtilities;
import javax.swing.text.JTextComponent;

/**
 * Главное окно: верхнее меню, переключатель этапов работы (Сетап/Питание/Сигнал/
 * Генерация масок/Вывод) и область содержимого текущего этапа. Координирует общие
 * горячие клавиши (отмена, построение цепочек на активном этапе).
 */
public class MainFrame extends JFrame {

    private final AppModel model;
    private final SettingsManager settings;

    private final SetupStagePanel setupStage;
    private final PowerStagePanel powerStage;
    private final SignalStagePanel signalStage;
    private final VisualizationStagePanel visualizationStage;
    private final com.vjstb.ledscheme.ui.stage.Scene3DStagePanel scene3dStage;
    private final OutputStagePanel outputStage;
    private final LibrariesStagePanel librariesStage;

    private final JLabel statusBar = new JLabel(" ");
    private final javax.swing.JButton undoButton = new javax.swing.JButton("↶ Отменить");

    /** Панели этапов, доступные при установленных модулях, в порядке показа ({@link StagePanel}). */
    private final List<StagePanel> stagePanels = new java.util.ArrayList<>();
    private final java.util.Map<String, StagePanel> stageById = new java.util.HashMap<>();
    private UiShell uiShell;
    /** Панель, в которой сейчас фокус (у этапа может быть несколько экземпляров); {@code null} — как у {@code stageById}. */
    private StagePanel currentPanel;
    /** Все панели этапов, включая отключённые модулем: список {@code stagePanels} пересчитывается при смене модулей. */
    private List<StagePanel> allStagePanels = List.of();
    private final List<StagePanel> extraPanels = new java.util.ArrayList<>();
    private CommandPalette palette;

    private String currentStage = StageSwitcher.SETUP;

    public MainFrame(AppModel model, SettingsManager settings) {
        super("AVE_ToolBox");
        this.model = model;
        this.settings = settings;
        // подгонка блоков под гнёзда учитывает режим свёртки групп из профиля (п. 1: блоки растягивались под «всё развёрнуто»)
        model.setGroupCollapseDefault(mode -> switch (settings.activeProfile().getGroupDisplay(mode)) {
            case ALWAYS_COLLAPSED -> Boolean.TRUE;
            case ALWAYS_EXPANDED -> Boolean.FALSE;
            case AUTO -> null;
        });
        // колесо мыши в активном числовом поле меняет значение (все поля приложения)
        SpinnerWheel.installGlobally();

        setupStage = new SetupStagePanel(model, settings);
        powerStage = new PowerStagePanel(model, settings);
        signalStage = new SignalStagePanel(model, settings);
        visualizationStage = new VisualizationStagePanel(model, settings);
        scene3dStage = new com.vjstb.ledscheme.ui.stage.Scene3DStagePanel(model, settings,
                screen -> {
                    com.vjstb.ledscheme.model.ProjectionSurface surface = com.vjstb.ledscheme.service.ProjectionSurfaces
                            .byId(model.getCurrentScene(), screen.getId());
                    if (surface != null) {
                        // поверхность — не экран: свой инспектор в окне поверх 3D-сцены, без перехода в Сетап
                        setupStage.showSurfaceParamsDialog(this, surface);
                    } else {
                        setupStage.showScreenParamsDialog(this, screen);
                    }
                });
        outputStage = new OutputStagePanel(model, settings);
        librariesStage = new LibrariesStagePanel(model, settings);

        setDefaultCloseOperation(EXIT_ON_CLOSE);
        setSize(1360, 900);
        // Без явного минимума окно можно было схлопнуть настолько, что секции этапа
        // «Сетап» (прериг + форма экрана) перестают помещаться и обрезаются НИЖНИМ
        // краем окна без какой-либо прокрутки/индикации (баг-репорт) — значения
        // подобраны по факту, во сколько реально помещаются оба блока с их
        // минимальным разумным содержимым (см. SetupStagePanel.buildPrerig/
        // buildShapeEditor).
        setMinimumSize(new Dimension(1100, 760));
        setLocationRelativeTo(null);
        setLayout(new BorderLayout());
        setIconImages(AppIcons.loadAppIconImages());

        setJMenuBar(buildMenuBar());
        // выключили/включили модуль в окне «Модули» — меню и этапы обновляются сразу, без перезапуска
        com.vjstb.ledscheme.service.Modules.addChangeListener(() -> SwingUtilities.invokeLater(() -> {
            setJMenuBar(buildMenuBar());
            stagePanels.clear();
            for (StagePanel p : allStagePanels) {
                if (p.requiredModule() == null || com.vjstb.ledscheme.service.Modules.isEnabled(p.requiredModule())) {
                    stagePanels.add(p);
                }
            }
            if (uiShell != null) {
                uiShell.modulesChanged();
            }
            revalidate();
            repaint();
        }));

        JPanel top = new JPanel(new BorderLayout());
        UiShellKind shell = SetupVariant.onlySetup() ? UiShellKind.CLASSIC
                : UiShellKind.byId(settings.activeProfile().getUiShell());
        JPanel toolRow = new JPanel(new java.awt.FlowLayout(java.awt.FlowLayout.RIGHT, 8, 4));
        undoButton.setToolTipText("Отменить последнее действие (Ctrl+Z). ПКМ — список действий для отмены сразу нескольких");
        undoButton.addActionListener(e -> model.undo());
        undoButton.addMouseListener(new MouseAdapter() {
            @Override
            public void mousePressed(MouseEvent e) {
                maybeShowUndoMenu(e);
            }

            @Override
            public void mouseReleased(MouseEvent e) {
                maybeShowUndoMenu(e);
            }
        });
        javax.swing.JButton shortcutsBtn = new javax.swing.JButton("⌨");
        shortcutsBtn.setToolTipText("Горячие клавиши");
        shortcutsBtn.addActionListener(e -> showShortcuts());
        javax.swing.JButton guideBtn = new javax.swing.JButton("📖 Руководство");
        guideBtn.setToolTipText("Как пользоваться: построение цепочек, контроллеры/порты, радиальное меню,"
                + " коммутация через гнёзда, библиотека карт");
        guideBtn.addActionListener(e -> new GuideDialog(this, model).setVisible(true));
        java.util.function.Supplier<List<AppCommands.Command>> commandList = () -> AppCommands.build(this, model, settings,
                this::switchStage, stagePanels.stream().map(StagePanel::stageId).toList());
        palette = new CommandPalette(this, settings, commandList);
        toolRow.add(new QuickPanel(settings, commandList));
        toolRow.add(undoButton);
        toolRow.add(guideBtn);
        toolRow.add(shortcutsBtn);
        top.add(toolRow, BorderLayout.EAST);
        top.setBorder(BorderFactory.createEmptyBorder(4, 6, 4, 6));
        add(top, BorderLayout.NORTH);

        allStagePanels = List.of(setupStage, powerStage, signalStage, visualizationStage, scene3dStage, outputStage,
                librariesStage);
        for (StagePanel p : allStagePanels) {
            // этап скрывается вместе со своим модулем (3D-сцена)
            if (p.requiredModule() == null || com.vjstb.ledscheme.service.Modules.isEnabled(p.requiredModule())) {
                stagePanels.add(p);
            }
            stageById.put(p.stageId(), p);
        }

        statusBar.setBorder(BorderFactory.createEmptyBorder(4, 10, 4, 10));
        statusBar.setForeground(Palette.MUTED);
        JPanel south = new JPanel(new BorderLayout());
        south.add(statusBar, BorderLayout.SOUTH);
        add(south, BorderLayout.SOUTH);

        uiShell = UiShells.create(shell, SetupVariant.onlySetup());
        uiShell.install(new UiShell.Context() {
            @Override
            public java.awt.Container frame() {
                return MainFrame.this.getContentPane();
            }

            @Override
            public JPanel topBar() {
                return top;
            }

            @Override
            public JPanel southBar() {
                return south;
            }

            @Override
            public List<StagePanel> panels() {
                return stagePanels;
            }

            @Override
            public SettingsManager settings() {
                return settings;
            }

            @Override
            public AppModel model() {
                return model;
            }

            @Override
            public List<AppCommands.Command> commands() {
                return commandList.get();
            }

            @Override
            public void openPalette() {
                palette.open();
            }

            @Override
            public void hideTopBar() {
                top.setVisible(false);
            }

            @Override
            public void activate(String stage) {
                activateStage(stage);
            }

            @Override
            public void activatePanel(StagePanel panel) {
                activatePanelInternal(panel);
            }

            @Override
            public StagePanel createExtra(String stage) {
                StagePanel p = null;
                if (StageSwitcher.POWER.equals(stage)) {
                    p = new PowerStagePanel(model, settings);
                } else if (StageSwitcher.SIGNAL.equals(stage)) {
                    p = new SignalStagePanel(model, settings);
                }
                if (p != null) {
                    extraPanels.add(p);
                }
                return p;
            }
        });

        model.addListener(this::refresh);
        // после смены палитры (Персонализация) поля Palette обновляются, но холсты
        // рисуются через Graphics2D напрямую и сами не перерисуются — просим окно целиком.
        settings.addListener(this::repaint);
        installShortcuts();
        refresh();
    }

    /** Строка меню с кнопками справа; пересоздаётся при смене набора модулей. */
    private MainMenuBar buildMenuBar() {
        MainMenuBar menuBar = new MainMenuBar(this, model, settings, this::showShortcuts);
        // справа в строке меню, в одном ряду с кнопками окна: «Библиотеки» (вспомогательный раздел, не этап) и синхронизация
        menuBar.add(javax.swing.Box.createHorizontalGlue());
        javax.swing.JButton librariesBtn = new javax.swing.JButton("Библиотеки", ShellIcons.of("layers", 16));
        librariesBtn.setToolTipText("Оборудование, кабели, контроллеры и другие библиотеки");
        librariesBtn.setFocusable(false);
        librariesBtn.putClientProperty("JButton.buttonType", "toolBarButton");
        librariesBtn.setMaximumSize(librariesBtn.getPreferredSize());
        librariesBtn.addActionListener(e -> switchStage(StageSwitcher.LIBRARIES));
        menuBar.add(librariesBtn);
        SyncButton syncBtn = new SyncButton();
        syncBtn.addActionListener(e -> syncLibrary(syncBtn));
        menuBar.add(syncBtn);
        return menuBar;
    }

    /** ПКМ по кнопке «Отменить» — выпадающий список отменяемых действий (сверху
     *  самое свежее). Выбор пункта N отменяет все действия вплоть до него
     *  включительно ({@link AppModel#undo(int)}). */
    private void maybeShowUndoMenu(MouseEvent e) {
        if (!e.isPopupTrigger()) {
            return;
        }
        List<String> labels = model.undoLabels();
        JPopupMenu menu = new JPopupMenu();
        if (labels.isEmpty()) {
            JMenuItem empty = new JMenuItem("Нет действий для отмены");
            empty.setEnabled(false);
            menu.add(empty);
        } else {
            for (int i = 0; i < labels.size(); i++) {
                int steps = i + 1;
                JMenuItem item = new JMenuItem(steps + ". " + labels.get(i)
                        + (steps > 1 ? "   (отменить действий: " + steps + ")" : ""));
                item.addActionListener(ev -> model.undo(steps));
                menu.add(item);
            }
        }
        menu.show(e.getComponent(), e.getX(), e.getY());
    }

    private void switchStage(String stage) {
        uiShell.showStage(stage);
    }

    /** Синхронизация общей библиотеки с сервера по кнопке в строке меню: стрелки вращаются, пока идёт обмен. */
    private void syncLibrary(SyncButton button) {
        button.setBusy(true);
        new javax.swing.SwingWorker<com.vjstb.ledscheme.sync.LibrarySyncClient.ChangesResult, Void>() {
            @Override
            protected com.vjstb.ledscheme.sync.LibrarySyncClient.ChangesResult doInBackground() throws Exception {
                return com.vjstb.ledscheme.sync.LibrarySync.fetch(settings);
            }

            @Override
            protected void done() {
                String message;
                try {
                    com.vjstb.ledscheme.sync.LibrarySyncClient.ChangesResult result = get();
                    model.applyLibrarySyncItems(result.items());
                    com.vjstb.ledscheme.sync.LibrarySync.remember(settings, result);
                    message = "Библиотека синхронизирована";
                } catch (Exception ex) {
                    Throwable c = ex.getCause() != null ? ex.getCause() : ex;
                    message = "Не удалось синхронизировать библиотеку: " + c.getMessage();
                }
                button.setBusy(false);
                statusBar.setText(message);
            }
        }.execute();
    }

    /** Переход на этап для тестов и скриншотов (то же, что переход из меню). */
    void gotoStage(String stage) {
        switchStage(stage);
    }

    /** Делает этап текущим (классическая оболочка и «Маршрут»: у этапа один экземпляр). */
    private void activateStage(String stage) {
        activatePanelInternal(stageById.get(stage));
    }

    /** Делает панель текущей: завершает построение цепочки в других панелях и запоминает её для горячих клавиш. */
    private void activatePanelInternal(StagePanel panel) {
        if (panel == null) {
            return;
        }
        // переключение на другую панель завершает построение цепочки, начатое в другой
        List<StagePanel> all = new java.util.ArrayList<>(stagePanels);
        all.addAll(extraPanels);
        for (StagePanel p : all) {
            if (p != panel && p.chainController() != null) {
                p.chainController().finish();
            }
        }
        currentPanel = panel;
        currentStage = panel.stageId();
        refresh();
    }

    private StagePanel currentPanel() {
        return currentPanel != null ? currentPanel : stageById.get(currentStage);
    }

    private void installShortcuts() {
        KeyboardFocusManager.getCurrentKeyboardFocusManager().addKeyEventDispatcher(new KeyEventDispatcher() {
            @Override
            public boolean dispatchKeyEvent(KeyEvent e) {
                if (e.getID() != KeyEvent.KEY_PRESSED || !isActive()) {
                    return false;
                }
                // Действия ниже переназначаемы (см. HotkeysDialog) — раньше были
                // жёстко зашиты на конкретные коды клавиш,
                // из-за чего пользователь с нерабочей физической клавишей Esc не мог
                // ничем её заменить и физически не мог завершить построение цепочки.
                if (e.isControlDown() && !e.isAltDown() && e.getKeyCode() == KeyEvent.VK_K) {
                    palette.open(); // палитра команд Ctrl+K работает и в полях ввода
                    return true;
                }
                if (settings.bindingFor(HotkeyAction.UNDO).matchesKey(e)) {
                    model.undo();
                    return true;
                }
                Component focus = KeyboardFocusManager.getCurrentKeyboardFocusManager().getFocusOwner();
                if (focus instanceof JTextComponent) {
                    return false; // не мешаем вводу текста
                }
                // Переключатель инструмента общей схемы (Перемещение/Соединение,
                // по умолчанию Пробел) — не привязан к конкретному этапу построения
                // цепочки, поэтому проверяется отдельно от блока ниже, до выхода
                // из метода при отсутствии активного chainController.
                SchemaPanel activeSchema = activeSchemaPanelIfShowing();
                if (activeSchema != null && settings.bindingFor(HotkeyAction.TOGGLE_SCHEMA_INTERACTION).matchesKey(e)) {
                    activeSchema.toggleInteraction();
                    return true;
                }
                // Цифровые хоткеи фазы (Питание, 1-3) / порта (Сигнал, 1-9, 0 = 10) —
                // выбирают цель для следующей цепочки без клика мышью по кнопке фазы/
                // порта (см. PowerStagePanel.selectPhaseByHotkey/SignalStagePanel
                // .selectPortByHotkey). Не переназначаемы — их 10 штук, отдельная
                // горячая клавиша на каждую избыточна.
                if (!e.isControlDown() && !e.isAltDown() && e.getKeyCode() >= KeyEvent.VK_0
                        && e.getKeyCode() <= KeyEvent.VK_9) {
                    int digit = e.getKeyCode() - KeyEvent.VK_0;
                    StagePanel cur = currentPanel();
                    if (cur != null && cur.handleDigitHotkey(digit)) {
                        return true;
                    }
                }
                ChainInteractionController ctrl = activeChainController();
                if (ctrl == null) {
                    return false;
                }
                if (settings.bindingFor(HotkeyAction.FINISH_CHAIN).matchesKey(e)) {
                    ctrl.finish();
                    return true;
                }
                if (settings.bindingFor(HotkeyAction.MOVE_UP).matchesKey(e)) {
                    ctrl.moveCursor(-1, 0);
                    return true;
                }
                if (settings.bindingFor(HotkeyAction.MOVE_DOWN).matchesKey(e)) {
                    ctrl.moveCursor(1, 0);
                    return true;
                }
                if (settings.bindingFor(HotkeyAction.MOVE_LEFT).matchesKey(e)) {
                    ctrl.moveCursor(0, -1);
                    return true;
                }
                if (settings.bindingFor(HotkeyAction.MOVE_RIGHT).matchesKey(e)) {
                    ctrl.moveCursor(0, 1);
                    return true;
                }
                if (settings.bindingFor(HotkeyAction.TOGGLE_HIDDEN).matchesKey(e)
                        || e.getKeyCode() == KeyEvent.VK_BACK_SPACE) {
                    if (!ctrl.isChainBuilding()) {
                        String hovered = hoveredCabinetOnActiveStage();
                        if (hovered != null) {
                            model.toggleCabinetHidden(hovered);
                            return true;
                        }
                    }
                    return false;
                }
                return false;
            }
        });
    }

    private ChainInteractionController activeChainController() {
        StagePanel cur = currentPanel();
        return cur != null ? cur.chainController() : null;
    }

    private SchemaPanel activeSchemaPanelIfShowing() {
        StagePanel cur = currentPanel();
        return cur != null ? cur.schemaPanelIfActive() : null;
    }

    private String hoveredCabinetOnActiveStage() {
        ChainInteractionController ctrl = activeChainController();
        return ctrl != null ? ctrl.hoveredCabinetId() : null;
    }

    private void showShortcuts() {
        String msg = settings.bindingFor(HotkeyAction.UNDO).label() + " — отменить действие (везде)\n\n"
                + "На этапах «Питание» / «Сигнал»:\n"
                + "Клик по фазе/порту — начать новую цепочку\n"
                + "Клик, зажатая ЛКМ или стрелки — добавить кабинеты\n"
                + settings.bindingFor(HotkeyAction.FINISH_CHAIN).label() + " — завершить цепочку\n"
                + "ПКМ по порту (Сигнал) — переключить бэкап\n"
                + settings.bindingFor(HotkeyAction.TOGGLE_HIDDEN).label()
                + " — скрыть/показать кабинет под курсором (вне построения)\n"
                + "Ctrl+колесо — масштаб холста\n\n"
                + "На «Общей схеме» (Питание/Сигнал):\n"
                + settings.bindingFor(HotkeyAction.TOGGLE_SCHEMA_INTERACTION).label()
                + " — переключить инструмент «Перемещение»/«Соединение»\n\n"
                + "В окне 3D-превью конструктива:\n"
                + settings.bindingFor(HotkeyAction.TOGGLE_STRUCTURE_MODE).label()
                + " — переключить режим «Рамы»/«Раскладка»\n"
                + "Shift/Ctrl+клик по башне — выбрать несколько, Delete — удалить выбранные, Esc — снять выбор\n\n"
                + "Все горячие клавиши выше можно переназначить: Персонализация → «Горячие клавиши».";
        JOptionPane.showMessageDialog(this, msg, "Горячие клавиши", JOptionPane.INFORMATION_MESSAGE);
    }

    private void refresh() {
        SwingUtilities.invokeLater(() -> {
            undoButton.setEnabled(model.canUndo());
            undoButton.setText(model.undoDepth() > 0 ? "↶ Отменить (" + model.undoDepth() + ")" : "↶ Отменить");
            updateStatus();
        });
    }

    private void updateStatus() {
        if (model.getCurrentScreen() != null) {
            statusBar.setText("Экран «" + model.getCurrentScreen().getName() + "»  ·  этап: " + currentStage);
        } else if (model.getCurrentScene() != null) {
            statusBar.setText("Сцена «" + model.getCurrentScene().getName() + "»  ·  этап: " + currentStage);
        } else if (model.getCurrentProject() != null) {
            statusBar.setText("Проект «" + model.getCurrentProject().getName() + "»  ·  этап: " + currentStage);
        } else {
            statusBar.setText("Создайте или выберите проект в разделе «Сетап»  ·  этап: " + currentStage);
        }
    }
}
