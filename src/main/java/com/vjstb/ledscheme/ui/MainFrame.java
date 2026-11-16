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
    private StageSwitcher stageSwitcher;
    private final OutputStagePanel outputStage;
    private final LibrariesStagePanel librariesStage;

    private final CardLayout cards = new CardLayout();
    private final JPanel content = new JPanel(cards);
    private final JLabel statusBar = new JLabel(" ");
    private final javax.swing.JButton undoButton = new javax.swing.JButton("↶ Отменить");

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

        setJMenuBar(new MainMenuBar(this, model, settings, this::showShortcuts));
        // выключили/включили модуль в окне «Модули» — меню и этапы обновляются сразу, без перезапуска
        com.vjstb.ledscheme.service.Modules.addChangeListener(() -> SwingUtilities.invokeLater(() -> {
            setJMenuBar(new MainMenuBar(this, model, settings, this::showShortcuts));
            if (stageSwitcher != null) {
                String stage = stageSwitcher.refreshModules();
                if (!stage.equals(currentStage)) {
                    switchStage(stage);
                }
            }
            revalidate();
            repaint();
        }));

        JPanel top = new JPanel(new BorderLayout());
        StageSwitcher switcher = new StageSwitcher(this::switchStage);
        this.stageSwitcher = switcher;
        if (SetupVariant.onlySetup()) {
            // тестовая сборка варианта управления Сетапом: остальные этапы скрыты
            switcher.setVisible(false);
        }
        top.add(switcher, BorderLayout.CENTER);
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
        toolRow.add(undoButton);
        toolRow.add(guideBtn);
        toolRow.add(shortcutsBtn);
        top.add(toolRow, BorderLayout.EAST);
        top.setBorder(BorderFactory.createEmptyBorder(4, 6, 4, 6));
        add(top, BorderLayout.NORTH);

        content.add(setupStage, StageSwitcher.SETUP);
        content.add(powerStage, StageSwitcher.POWER);
        content.add(signalStage, StageSwitcher.SIGNAL);
        content.add(visualizationStage, StageSwitcher.VISUALIZATION);
        content.add(scene3dStage, StageSwitcher.SCENE_3D);
        content.add(outputStage, StageSwitcher.OUTPUT);
        content.add(librariesStage, StageSwitcher.LIBRARIES);
        add(content, BorderLayout.CENTER);

        statusBar.setBorder(BorderFactory.createEmptyBorder(4, 10, 4, 10));
        statusBar.setForeground(Palette.MUTED);
        add(statusBar, BorderLayout.SOUTH);

        model.addListener(this::refresh);
        // после смены палитры (Персонализация) поля Palette обновляются, но холсты
        // рисуются через Graphics2D напрямую и сами не перерисуются — просим окно целиком.
        settings.addListener(this::repaint);
        installShortcuts();
        refresh();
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
        // переключение на цепочко-строящий этап завершает построение, начатое на другом
        if (!stage.equals(StageSwitcher.POWER)) {
            powerStage.chainController().finish();
        }
        if (!stage.equals(StageSwitcher.SIGNAL)) {
            signalStage.chainController().finish();
        }
        currentStage = stage;
        if (stage.equals(StageSwitcher.POWER)) {
            model.setMode(AppModel.Mode.POWER);
        } else if (stage.equals(StageSwitcher.SIGNAL)) {
            model.setMode(AppModel.Mode.SIGNAL);
        }
        cards.show(content, stage);
        refresh();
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
                    if (currentStage.equals(StageSwitcher.POWER) && digit >= 1 && digit <= 3) {
                        powerStage.selectPhaseByHotkey(digit);
                        return true;
                    }
                    if (currentStage.equals(StageSwitcher.SIGNAL)) {
                        signalStage.selectPortByHotkey(digit == 0 ? 10 : digit);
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
        if (currentStage.equals(StageSwitcher.POWER)) {
            return powerStage.chainController();
        }
        if (currentStage.equals(StageSwitcher.SIGNAL)) {
            return signalStage.chainController();
        }
        return null;
    }

    private SchemaPanel activeSchemaPanelIfShowing() {
        if (currentStage.equals(StageSwitcher.POWER)) {
            return powerStage.schemaPanelIfActive();
        }
        if (currentStage.equals(StageSwitcher.SIGNAL)) {
            return signalStage.schemaPanelIfActive();
        }
        return null;
    }

    private String hoveredCabinetOnActiveStage() {
        if (currentStage.equals(StageSwitcher.POWER)) {
            return powerStage.chainController().hoveredCabinetId();
        }
        if (currentStage.equals(StageSwitcher.SIGNAL)) {
            return signalStage.chainController().hoveredCabinetId();
        }
        return null;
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
