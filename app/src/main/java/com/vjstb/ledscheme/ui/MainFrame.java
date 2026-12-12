package com.vjstb.ledscheme.ui;

import com.vjstb.ledscheme.i18n.UiText;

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
    private final javax.swing.JButton undoButton = new javax.swing.JButton(UiText.get("stageNavigation", "undo.button"));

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
    private boolean closingAfterSave;
    private final boolean managerWorkplace = com.vjstb.ledscheme.service.Modules.profile()
            == com.vjstb.ledscheme.service.WorkstationProfile.MANAGER;

    public MainFrame(AppModel model, SettingsManager settings) {
        super(com.vjstb.ledscheme.ProductIdentity.name());
        this.model = model;
        model.enableBackgroundSaving();
        this.settings = settings;
        // подгонка блоков под гнёзда учитывает режим свёртки групп из профиля (п. 1: блоки растягивались под «всё развёрнуто»)
        model.setGroupCollapseDefault(mode -> switch (settings.activeProfile().getGroupDisplay(mode)) {
            case ALWAYS_COLLAPSED -> Boolean.TRUE;
            case ALWAYS_EXPANDED -> Boolean.FALSE;
            case AUTO -> null;
        });
        // колесо мыши в активном числовом поле меняет значение (все поля приложения)
        SpinnerWheel.installGlobally();

        com.vjstb.ledscheme.startup.StartupProgress.note(panelNote(StageSwitcher.SETUP));
        setupStage = new SetupStagePanel(model, settings);
        com.vjstb.ledscheme.startup.StartupProgress.note(panelNote(StageSwitcher.POWER));
        powerStage = new PowerStagePanel(model, settings);
        com.vjstb.ledscheme.startup.StartupProgress.note(panelNote(StageSwitcher.SIGNAL));
        signalStage = new SignalStagePanel(model, settings);
        com.vjstb.ledscheme.startup.StartupProgress.note(panelNote(StageSwitcher.VISUALIZATION));
        visualizationStage = new VisualizationStagePanel(model, settings);
        com.vjstb.ledscheme.startup.StartupProgress.note(panelNote(StageSwitcher.SCENE_3D));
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

        setDefaultCloseOperation(DO_NOTHING_ON_CLOSE);
        model.setSaveErrorHandler(error -> {
            statusBar.setText(UiText.get("stageNavigation", "save.failed", error.getMessage()));
            statusBar.setToolTipText(statusBar.getText());
        });
        addWindowListener(new java.awt.event.WindowAdapter() {
            @Override public void windowClosing(java.awt.event.WindowEvent event) { closeAfterSaving(); }
        });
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
        Runnable refreshModules = () -> SwingUtilities.invokeLater(() -> {
            if (closingAfterSave || !isDisplayable()) return;
            setJMenuBar(buildMenuBar());
            filterThemeStages();
            if (uiShell != null) {
                if (stagePanels.stream().anyMatch(p -> !StageSwitcher.LIBRARIES.equals(p.stageId()))) uiShell.modulesChanged();
                syncThemeContent();
            }
            revalidate();
            repaint();
        });
        com.vjstb.ledscheme.service.Modules.addChangeListener(refreshModules);
        com.vjstb.ledscheme.addon.AddonManager.forModel(model).onChange(refreshModules);

        JPanel top = new JPanel(new BorderLayout());
        UiShellKind shell = SetupVariant.onlySetup() ? UiShellKind.CLASSIC
                : StartupTheme.shell(settings.activeProfile().getUiShell());
        getRootPane().putClientProperty("ave.theme.shell", shell.id());
        JPanel toolRow = new JPanel(new java.awt.FlowLayout(java.awt.FlowLayout.RIGHT, 8, 4));
        undoButton.putClientProperty(ThemeControls.ID, "toolbar.undo");
        undoButton.setToolTipText(UiText.get("stageNavigation", "undo.tip"));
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
        shortcutsBtn.putClientProperty(ThemeControls.ID, "toolbar.shortcuts");
        shortcutsBtn.setToolTipText(UiText.get("stageNavigation", "shortcuts"));
        shortcutsBtn.addActionListener(e -> showShortcuts());
        javax.swing.JButton guideBtn = new javax.swing.JButton(UiText.get("stageNavigation", "guide"));
        guideBtn.putClientProperty(ThemeControls.ID, "toolbar.guide");
        guideBtn.setToolTipText(UiText.get("stageNavigation", "guide.tip"));
        guideBtn.addActionListener(e -> new GuideDialog(this, model).setVisible(true));
        StageNavigation navigation = StageNavigation.atStartup();
        java.util.function.Supplier<List<AppCommands.Command>> commandList = () -> AppCommands.build(this, model, settings,
                this::switchStage, navigation.ordered(stagePanels.stream().map(StagePanel::stageId).toList()));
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

            stageById.put(p.stageId(), p);
        }

        filterThemeStages();
        statusBar.setBorder(BorderFactory.createEmptyBorder(4, 10, 4, 10));
        statusBar.setForeground(Palette.MUTED);
        JPanel south = new JPanel(new BorderLayout());
        south.add(statusBar, BorderLayout.SOUTH);
        add(south, BorderLayout.SOUTH);

        var theme = StartupTheme.active();
        uiShell = managerWorkplace ? new ManagerShell()
                : theme != null && theme.net() != null && !SetupVariant.onlySetup()
                ? new NetShell(theme.net(), theme.colors())
                : UiShells.create(shell, SetupVariant.onlySetup(), navigation, theme == null ? null : theme.workspace());
        if (managerWorkplace) setupStage.setInspectorLayers(List.of());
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
            public Runnable action(String name) {
                return name.equals("shortcuts") ? MainFrame.this::showShortcuts : null;
            }

            @Override
            public void popup(String name, java.awt.Component invoker, int x, int y) {
                if (name.equals("undo.history")) showUndoMenu(invoker, x, y);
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
            public JMenuItem availableThemeAction(String action) {
                return getJMenuBar() instanceof MainMenuBar menu ? menu.availableThemeAction(action) : null;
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
                if (!StageSwitcher.moduleEnabled(stage)) return null;
                StagePanel p = null;
                if (StageSwitcher.POWER.equals(stage)) {
                    p = new PowerStagePanel(model, settings);
                } else if (StageSwitcher.SIGNAL.equals(stage)) {
                    p = new SignalStagePanel(model, settings);
                }
                if (p != null) {
                    extraPanels.add(p);
                    configureInstruments(p);
                }
                return p;
            }

            @Override public void releaseExtra(StagePanel panel) {
                extraPanels.remove(panel);
                if (currentPanel == panel) currentPanel = null;
            }
        });

        model.addListener(this::refresh);
        // после смены палитры (Персонализация) поля Palette обновляются, но холсты
        // рисуются через Graphics2D напрямую и сами не перерисуются — просим окно целиком.
        settings.addListener(this::repaint);
        if (System.getProperty("ave.studio.session") == null) {
            installShortcuts();
            ThemeRadialCommands.installShortcut(this);
        }
        syncInstruments();
        settings.addListener(this::refreshInstrumentValues);
        refresh();
        syncThemeContent();
        if (!managerWorkplace && theme != null && !theme.elements().isEmpty()) ThemeElementRuntime.install(this, theme.elements());
        if (!managerWorkplace && theme != null && System.getProperty("ave.studio.session") == null)
            SwingUtilities.invokeLater(() -> theme.windows().stream().filter(w -> w.floating() != null).forEach(w -> ThemeWindowDialog.open(this,w)));
    }

    /** Keep the window and its data alive if disk persistence fails; do not block the EDT on a slow disk. */
    private void closeAfterSaving() {
        if (closingAfterSave) return;
        try {
            model.preparePendingSave();
        } catch (RuntimeException error) {
            setEnabled(true);
            getGlassPane().setVisible(false);
            JOptionPane.showMessageDialog(this, UiText.get("stageNavigation", "save.failed", error.getMessage()),
                    UiText.get("stageNavigation", "save.title"), JOptionPane.ERROR_MESSAGE);
            return;
        }
        closingAfterSave = true;
        getGlassPane().setVisible(true);
        getGlassPane().setCursor(java.awt.Cursor.getPredefinedCursor(java.awt.Cursor.WAIT_CURSOR));
        setEnabled(false);
        new javax.swing.SwingWorker<Void, Void>() {
            @Override protected Void doInBackground() {
                model.awaitPendingSave();
                if (!model.hasPendingSave()) com.vjstb.ledscheme.addon.AddonManager.closeForModel(model);
                return null;
            }
            @Override protected void done() {
                try {
                    get();
                    if (model.hasPendingSave()) {
                        closingAfterSave = false;
                        closeAfterSaving();
                        return;
                    }
                    dispose();
                    System.exit(0);
                } catch (Exception error) {
                    closingAfterSave = false;
                    setEnabled(true);
                    getGlassPane().setVisible(false);
                    Throwable cause = error.getCause() == null ? error : error.getCause();
                    JOptionPane.showMessageDialog(MainFrame.this,
                            UiText.get("stageNavigation", "save.failed", cause.getMessage()),
                            UiText.get("stageNavigation", "save.title"), JOptionPane.ERROR_MESSAGE);
                }
            }
        }.execute();
    }

    private static String panelNote(String stage) {
        return UiText.get("splash", "panel", StageSwitcher.displayName(stage));
    }

    /** Строка меню с кнопками справа; пересоздаётся при смене набора модулей. */
    private MainMenuBar buildMenuBar() {
        MainMenuBar menuBar = new MainMenuBar(this, model, settings, this::showShortcuts);
        // справа в строке меню, в одном ряду с кнопками окна: «Библиотеки» (вспомогательный раздел, не этап) и синхронизация
        menuBar.add(javax.swing.Box.createHorizontalGlue());
        javax.swing.JButton librariesBtn = new javax.swing.JButton(UiText.get("stageNavigation", "stage.libraries"), ShellIcons.of("layers", 16));
        librariesBtn.putClientProperty(ThemeControls.ID, "toolbar.libraries");
        librariesBtn.setToolTipText(UiText.get("stageNavigation", "libraries.tip"));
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
        if (e.isPopupTrigger()) showUndoMenu(e.getComponent(), e.getX(), e.getY());
    }

    private void showUndoMenu(java.awt.Component invoker, int x, int y) {
        List<String> labels = model.undoLabels();
        JPopupMenu menu = new JPopupMenu();
        if (labels.isEmpty()) {
            JMenuItem empty = new JMenuItem(UiText.get("stageNavigation", "undo.empty"));
            empty.setEnabled(false);
            menu.add(empty);
        } else {
            for (int i = 0; i < labels.size(); i++) {
                int steps = i + 1;
                JMenuItem item = new JMenuItem(steps + ". " + labels.get(i)
                        + (steps > 1 ? UiText.get("stageNavigation", "undo.count", steps) : ""));
                item.addActionListener(ev -> model.undo(steps));
                menu.add(item);
            }
        }
        menu.show(invoker, x, y);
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
                    message = UiText.get("stageNavigation", "sync.done");
                } catch (Exception ex) {
                    message = UiText.get("stageNavigation", "sync.failed", UiKit.errorMessage(ex));
                }
                button.setBusy(false);
                statusBar.setText(message);
            }
        }.execute();
    }

    private final java.util.Map<Component,Boolean> blankVisibility = new java.util.IdentityHashMap<>();

    private void filterThemeStages() {
        stagePanels.clear();
        var theme = StartupTheme.active();
        for (var p:allStagePanels) {
            if (p.requiredModule()!=null && !com.vjstb.ledscheme.service.Modules.isEnabled(p.requiredModule())) continue;
            String control = StageNavigation.controlId(p.stageId());
            // a theme made of nodes places its stages itself (tabs, buttons, slots): every enabled stage stays available to it,
            // whatever list of stages an older draft carried (a new draft starts with Setup alone)
            boolean netTheme = theme != null && "net".equals(theme.shell());
            if (managerWorkplace || netTheme || theme==null || theme.stages()==null || control==null || theme.stages().contains(control.substring(6))) stagePanels.add(p);
        }
    }
    private void syncThemeContent() {
        var available=stagePanels.stream().filter(p->!p.stageId().equals(StageSwitcher.LIBRARIES)).toList();
        if (available.isEmpty()) {
            for (var child:getContentPane().getComponents()) {blankVisibility.putIfAbsent(child,child.isVisible());child.setVisible(false);}
        } else {
            blankVisibility.forEach(Component::setVisible);
            blankVisibility.clear();
            if(available.stream().noneMatch(p->p.stageId().equals(currentStage))) gotoStage(available.getFirst().stageId());
        }
        getContentPane().revalidate(); repaint();
    }
    void studioStagesChanged() {
        var theme = StartupTheme.active();
        setupStage.setInspectorLayers(managerWorkplace || theme == null ? List.of() : theme.inspectors());
        var previous = List.copyOf(stagePanels);
        filterThemeStages();
        syncInstruments();
        if(!previous.equals(stagePanels) && stagePanels.stream().anyMatch(p->!p.stageId().equals(StageSwitcher.LIBRARIES))) uiShell.modulesChanged();
        syncThemeContent();
    }

    private final java.util.Map<StagePanel,java.util.List<BoundInstrument>> instruments = new java.util.IdentityHashMap<>();

    private void syncInstruments() {
        for (StagePanel stage : studioPanels()) configureInstruments(stage);
        refreshInstrumentValues();
    }

    private void configureInstruments(StagePanel stage) {
        if (managerWorkplace) return;
        var theme = StartupTheme.active();
        String role = StageNavigation.controlId(stage.stageId());
        String key = role == null ? "libraries" : role.substring(6);
        var wanted = theme == null ? List.<com.vjstb.ledscheme.theme.VisualTheme.Instrument>of()
                : theme.instruments().stream().filter(x -> x.stage().equals(key)).toList();
        var previous = instruments.getOrDefault(stage,List.of());
        if (previous.stream().map(x -> x.definition).toList().equals(wanted) && previous.stream().noneMatch(BoundInstrument::stale)) return;
        for (var widget : previous) stage.component().remove(widget);
        var next = new java.util.ArrayList<BoundInstrument>();
        var values = new com.vjstb.ledscheme.theme.ParameterContext.Cache();
        for (var definition : wanted) {
            var widget = new BoundInstrument(definition,model,settings);
            widget.refresh(values);
            stage.component().add(widget,StageLayerLayout.SLOT,0);
            next.add(widget);
        }
        if (next.isEmpty()) instruments.remove(stage); else instruments.put(stage,next);
        stage.component().revalidate();
        stage.component().repaint();
    }

    private void refreshInstrumentValues() {
        if (instruments.isEmpty()) return;
        var values = new com.vjstb.ledscheme.theme.ParameterContext.Cache();
        instruments.values().forEach(list -> list.forEach(widget -> widget.refresh(values)));
    }

    List<AppCommands.Command> themeCommands() {
        return AppCommands.build(this,model,settings,this::gotoStage,designerStages());
    }

    List<StagePanel> studioPanels() {
        var panels = new java.util.ArrayList<>(allStagePanels);
        panels.addAll(extraPanels);
        return panels;
    }

    AppModel studioModel() { return model; }

    List<String> designerStages() {
        if (SetupVariant.onlySetup()) return List.of(StageSwitcher.SETUP);
        return stagePanels.stream().map(StagePanel::stageId).toList();
    }

    String designerStage() { return currentStage; }

    /** Переход из конструктора и из тестов использует обычную навигацию приложения. */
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
                if (settings.bindingFor(HotkeyAction.REDO).matchesKey(e)) {
                    model.redo();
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
                            model.removeOrRestoreCabinet(hovered);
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
        String msg = UiText.get("stageNavigation", "shortcuts.help", settings.bindingFor(HotkeyAction.UNDO).label(),
                settings.bindingFor(HotkeyAction.FINISH_CHAIN).label(),
                settings.bindingFor(HotkeyAction.TOGGLE_HIDDEN).label(),
                settings.bindingFor(HotkeyAction.TOGGLE_SCHEMA_INTERACTION).label(),
                settings.bindingFor(HotkeyAction.TOGGLE_STRUCTURE_MODE).label());
        JOptionPane.showMessageDialog(this, msg, UiText.get("stageNavigation", "shortcuts"), JOptionPane.INFORMATION_MESSAGE);
    }

    private void refresh() {
        SwingUtilities.invokeLater(() -> {
            undoButton.setEnabled(model.canUndo());
            undoButton.setText(model.undoDepth() > 0 ? UiText.get("stageNavigation", "undo.depth", model.undoDepth()) : UiText.get("stageNavigation", "undo.button"));
            refreshInstrumentValues();
            updateStatus();
        });
    }

    private void updateStatus() {
        if (model.getCurrentScreen() != null) {
            statusBar.setText(UiText.get("stageNavigation", "status.screen", model.getCurrentScreen().getName(), StageSwitcher.displayName(currentStage)));
        } else if (model.getCurrentScene() != null) {
            statusBar.setText(UiText.get("stageNavigation", "status.scene", model.getCurrentScene().getName(), StageSwitcher.displayName(currentStage)));
        } else if (model.getCurrentProject() != null) {
            statusBar.setText(UiText.get("stageNavigation", "status.project", model.getCurrentProject().getName(), StageSwitcher.displayName(currentStage)));
        } else {
            statusBar.setText(UiText.get("stageNavigation", "status.empty", StageSwitcher.displayName(currentStage)));
        }
    }
}
