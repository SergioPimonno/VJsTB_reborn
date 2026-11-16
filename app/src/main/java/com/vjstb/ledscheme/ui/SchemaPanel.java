package com.vjstb.ledscheme.ui;

import com.vjstb.ledscheme.model.EquipmentPreset;
import com.vjstb.ledscheme.model.NetworkDeviceType;
import com.vjstb.ledscheme.model.Scene;
import com.vjstb.ledscheme.model.SchemaMode;
import com.vjstb.ledscheme.model.SchemaNodeType;
import com.vjstb.ledscheme.model.Screen;
import com.vjstb.ledscheme.service.AppModel;
import com.vjstb.ledscheme.ui.stage.CurrentSchemeExporter;
import java.awt.BorderLayout;
import java.awt.Dimension;
import java.util.List;
import java.util.function.Consumer;
import javax.swing.BorderFactory;
import javax.swing.ButtonGroup;
import javax.swing.DefaultComboBoxModel;
import javax.swing.JButton;
import javax.swing.JComboBox;
import javax.swing.JLabel;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JSplitPane;
import javax.swing.JTextField;
import javax.swing.JToggleButton;
import javax.swing.SwingUtilities;

/**
 * Общая схема площадки (yEd-подобная): холст с узлами оборудования и связями
 * + панель добавления узлов. Показывает либо схему питания, либо сигнала —
 * определяется полем mode; узлы двух схем хранятся раздельно в той же сцене.
 */
public class SchemaPanel extends JPanel {

    private static final int SIDE_WIDTH = 260;
    /** Сентинел в presetCombo — «свой текст» вместо пресета библиотеки. */
    private static final String OTHER_SENTINEL = "Другое (свой текст)";

    private final AppModel model;
    private final SchemaMode mode;
    private final SchemaCanvasPanel canvas;
    private final com.vjstb.ledscheme.settings.SettingsManager settings;

    private final JComboBox<SchemaNodeType> typeCombo = new JComboBox<>(SchemaNodeType.values());
    /** Для не-SCREEN типов: сначала пресеты библиотеки этой категории, затем OTHER_SENTINEL. */
    private final JComboBox<Object> presetCombo = new JComboBox<>();
    private final JComboBox<Screen> screenCombo = new JComboBox<>();
    /** Только для {@code SchemaMode.SIGNAL} — «Сетевое оборудование» из библиотеки
     *  {@link NetworkDeviceType} (docs/schema-ports-rework/PLAN.md, D11/T3.4): свитчи/
     *  роутеры/прочее сетевое оборудование ставятся на схему сигнала как обычные
     *  блоки, отдельно от пресетов {@link EquipmentPreset} выше — своя, более узкая
     *  библиотека, не годится смешивать с общим списком пресетов категории. */
    private final JComboBox<NetworkDeviceType> networkDeviceCombo = new JComboBox<>();
    private final JTextField labelField = new JTextField();
    /** Подпись и зазор над {@link #labelField} -- прячутся вместе с полем, см.
     *  {@link #updateAddFormEnablement()}. */
    private final JLabel labelCaption = new JLabel("Подпись (свой текст)");
    private final java.awt.Component labelGap = UiKit.vgap();
    /** Секция «Добавить узел» -- её максимальную высоту надо пересчитывать, когда
     *  поле подписи появляется/исчезает (иначе BoxLayout отдаёт лишнее место полю). */
    private javax.swing.JComponent addSection;
    private final JToggleButton moveBtn = new JToggleButton("Перемещение", true);
    private final JToggleButton connectBtn = new JToggleButton("Соединение");
    private final JLabel selectionHint = new JLabel(" ");
    /** «Перетрассировать выделенные/все» — переводят связи в {@code
     *  EdgeRouteMode.AUTO} (ортогональная трассировка через {@code
     *  OrthogonalRouter}), которой в CLASSIC не существует (docs/schema-ports-
     *  rework/PLAN.md, задача T5.5) — скрываются в этом режиме, а не показываются
     *  неработающими, см. {@link #updateRenderModeControls()}. */
    private JButton rerouteSelectedBtn;
    private JButton rerouteAllBtn;

    public SchemaPanel(AppModel model, SchemaMode mode, com.vjstb.ledscheme.settings.SettingsManager settings) {
        this.model = model;
        this.mode = mode;
        this.settings = settings;
        this.canvas = new SchemaCanvasPanel(model, mode, settings);
        canvas.setOnChanged(this::refresh);

        setLayout(new BorderLayout());
        JScrollPane canvasScroll = new JScrollPane(canvas);
        canvasScroll.getVerticalScrollBar().setUnitIncrement(24);
        canvasScroll.getHorizontalScrollBar().setUnitIncrement(24);

        JScrollPane sideScroll = new JScrollPane(buildSide());
        sideScroll.setBorder(null);
        sideScroll.setMinimumSize(new Dimension(180, 100));

        // Строка действий над холстом, по правому краю (запрос 2026-10-01): «Шрифт схемы…» и
        // «Очистить схему» -- действия над схемой целиком, не над выбранными блоками.
        JPanel canvasArea = new JPanel(new BorderLayout());
        canvasArea.add(buildSchemeActionsBar(), BorderLayout.NORTH);
        canvasArea.add(canvasScroll, BorderLayout.CENTER);

        JSplitPane split = new JSplitPane(JSplitPane.HORIZONTAL_SPLIT, canvasArea, sideScroll);
        split.setContinuousLayout(true);
        split.setResizeWeight(1.0);
        UiKit.persistentDivider(settings, "schema." + mode.name().toLowerCase() + ".split", split,
                1.0 - (SIDE_WIDTH + 20) / 1360.0);
        add(split, BorderLayout.CENTER);

        model.addListener(this::refresh);
        // Переключатель «способ отрисовки схемы» (docs/schema-ports-rework/
        // PLAN.md, задача T5.5) применяется без перезапуска — панель должна сразу
        // скрыть/показать кнопки перетрассировки, а не только на следующем открытии.
        settings.addListener(this::updateRenderModeControls);
        refresh();
        updateRenderModeControls();
    }

    /** Скрывает элементы управления, которых не было до переработки гнёзд/связей
     *  (docs/schema-ports-rework/PLAN.md, задача T5.5) — сейчас это только кнопки
     *  перетрассировки ({@code EdgeRouteMode.AUTO}/{@code OrthogonalRouter}).
     *  Ориентация блока/«только задействованные»/перетаскивание групп — пункты
     *  контекстного меню самого холста, скрываются там же ({@link
     *  SchemaCanvasPanel#classicMode()}), сюда не относятся. */
    private void updateRenderModeControls() {
        boolean classic = settings.activeProfile().getSchemaRenderMode()
                == com.vjstb.ledscheme.settings.SchemaRenderMode.CLASSIC;
        rerouteSelectedBtn.setVisible(!classic);
        rerouteAllBtn.setVisible(!classic);
        rerouteSelectedBtn.revalidate();
        rerouteAllBtn.revalidate();
    }

    public void setOnScreenActivated(Consumer<Screen> listener) {
        canvas.setOnScreenActivated(listener);
    }

    /** Переключает инструмент холста Перемещение↔Соединение по горячей клавише
     *  (см. HotkeyAction.TOGGLE_SCHEMA_INTERACTION, диспетчер — MainFrame) — в
     *  отличие от прямого canvas.setInteraction(...), синхронизирует ещё и вид
     *  переключателей moveBtn/connectBtn ниже, которые иначе остались бы показывать
     *  старый инструмент. */
    public void toggleInteraction() {
        SchemaCanvasPanel.Interaction next = canvas.getInteraction() == SchemaCanvasPanel.Interaction.MOVE
                ? SchemaCanvasPanel.Interaction.CONNECT : SchemaCanvasPanel.Interaction.MOVE;
        canvas.setInteraction(next);
        moveBtn.setSelected(next == SchemaCanvasPanel.Interaction.MOVE);
        connectBtn.setSelected(next == SchemaCanvasPanel.Interaction.CONNECT);
    }

    /** Строка «Шрифт схемы…» / «Очистить схему» над холстом, прижатая вправо.
     *  «Шрифт схемы…» (запрос 2026-09-30, пункт 1) -- размер по умолчанию для блоков и
     *  подписей линий ТЕКУЩЕЙ схемы; «Очистить схему» -- только текущая схема режима.
     *  Раньше обе кнопки стояли внизу боковой панели под длинным списком других
     *  (запрос 2026-10-01: вынести наверх, строкой над холстом, вправо). */
    private JPanel buildSchemeActionsBar() {
        JButton fontBtn = new JButton("Шрифт схемы");
        fontBtn.setToolTipText("Размер шрифта по умолчанию для блоков и подписей линий этой схемы."
                + " Блоки и линии с собственным размером (ПКМ → «Размер шрифта…») не меняются.");
        fontBtn.addActionListener(e -> editSchemeFont());
        JButton clear = new JButton("Очистить схему");
        clear.addActionListener(e -> {
            if (JOptionPane.showConfirmDialog(this,
                    "Удалить все узлы и связи этой схемы (" + (mode == SchemaMode.POWER ? "питание" : "сигнал") + ")?",
                    "Подтверждение", JOptionPane.OK_CANCEL_OPTION) == JOptionPane.OK_OPTION) {
                model.clearSchema(mode);
            }
        });
        JButton fitBtn = new JButton("Подогнать блоки");
        fitBtn.setToolTipText("Подогнать размер ВСЕХ блоков открытой схемы под их содержимое (по текущим настройкам"
                + " отображения групп гнёзд). Размеры, заданные вручную, будут заменены; отменяется Ctrl+Z."
                + " Для одного блока — ПКМ → «Подогнать размер под содержимое».");
        fitBtn.addActionListener(e -> {
            if (JOptionPane.showConfirmDialog(this,
                    "Подогнать размер всех блоков схемы под содержимое? Размеры, заданные вручную, будут заменены.",
                    "Подтверждение", JOptionPane.OK_CANCEL_OPTION) == JOptionPane.OK_OPTION) {
                canvas.fitNodesToContent(model.schemaNodesForCurrentScene(mode));
            }
        });
        JButton arrangeBtn = new JButton("Расставить блоки");
        arrangeBtn.setToolTipText(mode == SchemaMode.POWER
                ? "Автоматически расставить блоки слева направо: источники без входных разъёмов → источники с"
                + " входными → распределение → экраны и всё остальное. Размеры блоков не меняются; отменяется Ctrl+Z."
                : "Автоматически расставить блоки слева направо: серверы → другое оборудование → контроллеры →"
                + " конвертеры → экраны. Размеры блоков не меняются; отменяется Ctrl+Z.");
        arrangeBtn.addActionListener(e -> {
            if (model.schemaNodesForCurrentScene(mode).isEmpty()) {
                return;
            }
            if (JOptionPane.showConfirmDialog(this,
                    "Расставить все блоки схемы колонками по типу оборудования? Текущее положение блоков будет"
                            + " заменено, а связи с ручными изломами станут «Авто под 90°».",
                    "Расставить блоки", JOptionPane.OK_CANCEL_OPTION) == JOptionPane.OK_OPTION) {
                model.arrangeSchemaNodes(mode);
            }
        });
        JButton importBtn = new JButton("Импорт .graphml");
        importBtn.setToolTipText("Перенести схему из файла yEd (.graphml) на НОВЫЙ лист: блоки подбираются из библиотеки"
                + " оборудования по названию, экраны вы сопоставляете с экранами проекта, связи подключаются к гнёздам"
                + " по типу разъёма. Текущие схемы не меняются; весь импорт отменяется одним Ctrl+Z.");
        importBtn.addActionListener(e -> SchemaGraphImportDialog.run(this, model, mode, settings));
        JButton viewFitBtn = new JButton("Вписать");
        viewFitBtn.setToolTipText("Показать всю схему в окне (Ctrl+0). Единственная команда, которая сжимает холст;"
                + " при перетаскивании блоков и обычной работе вид не пересчитывается.");
        viewFitBtn.addActionListener(e -> canvas.fitToWindow());
        JButton viewActualBtn = new JButton("100 %");
        viewActualBtn.setToolTipText("Масштаб 1:1 вокруг центра видимой области (Ctrl+1). Колесо с Ctrl — масштаб вокруг курсора.");
        viewActualBtn.addActionListener(e -> canvas.zoomToActualSize());
        JPanel bar = new JPanel(new java.awt.FlowLayout(java.awt.FlowLayout.RIGHT, 4, 2));
        bar.add(viewFitBtn);
        bar.add(viewActualBtn);
        bar.add(importBtn);
        bar.add(arrangeBtn);
        bar.add(fitBtn);
        bar.add(fontBtn);
        bar.add(clear);
        return bar;
    }

    /** Выравнивает всех потомков вертикального BoxLayout-бокса по левому краю
     *  (запрос 2026-10-01). Без этого подписи, кнопки и поле ввода с выравниванием по
     *  умолчанию (центр) в BoxLayout смещались вправо относительно комбобоксов,
     *  растянутых на всю ширину секции. */
    private static void leftAlignChildren(JPanel box) {
        for (java.awt.Component c : box.getComponents()) {
            if (c instanceof javax.swing.JComponent jc) {
                jc.setAlignmentX(LEFT_ALIGNMENT);
            }
        }
    }

    private JPanel buildSide() {
        JPanel body = UiKit.vboxFixedWidth(SIDE_WIDTH);
        body.setBorder(BorderFactory.createEmptyBorder(6, 8, 6, 8));

        typeCombo.setRenderer(new javax.swing.DefaultListCellRenderer() {
            @Override
            public java.awt.Component getListCellRendererComponent(javax.swing.JList<?> list, Object value,
                    int index, boolean isSelected, boolean cellHasFocus) {
                super.getListCellRendererComponent(list, value, index, isSelected, cellHasFocus);
                if (value instanceof SchemaNodeType t) {
                    setText(model.categoryLabel(t));
                }
                return this;
            }
        });
        typeCombo.addActionListener(e -> { refreshPresetCombo(); updateAddFormEnablement(); });

        JPanel addBody = UiKit.vbox();
        addBody.add(new JLabel("Тип узла"));
        addBody.add(typeCombo);
        addBody.add(UiKit.vgap());
        addBody.add(new JLabel("Экран (для типа «Экран»)"));
        screenCombo.setRenderer(new javax.swing.DefaultListCellRenderer() {
            @Override
            public java.awt.Component getListCellRendererComponent(javax.swing.JList<?> list, Object value,
                    int index, boolean isSelected, boolean cellHasFocus) {
                super.getListCellRendererComponent(list, value, index, isSelected, cellHasFocus);
                if (value instanceof Screen s) {
                    setText(s.getName());
                }
                return this;
            }
        });
        addBody.add(screenCombo);
        addBody.add(UiKit.vgap());
        addBody.add(new JLabel("Пресет (для прочих типов)"));
        presetCombo.setRenderer(new javax.swing.DefaultListCellRenderer() {
            @Override
            public java.awt.Component getListCellRendererComponent(javax.swing.JList<?> list, Object value,
                    int index, boolean isSelected, boolean cellHasFocus) {
                super.getListCellRendererComponent(list, value, index, isSelected, cellHasFocus);
                if (value instanceof EquipmentPreset p) {
                    setText(p.getName());
                } else if (value instanceof String s) {
                    setText(s);
                }
                return this;
            }
        });
        presetCombo.addActionListener(e -> updateAddFormEnablement());
        addBody.add(presetCombo);
        addBody.add(UiKit.vgap());
        // Поле подписи нужно только при выборе «Другое (свой текст)» (запрос
        // 2026-10-01): иначе оно просто занимает место, а раньше ещё и растягивалось на
        // всю свободную высоту панели -- поэтому высота поля ограничена одной строкой.
        addBody.add(labelGap);
        addBody.add(labelCaption);
        labelField.putClientProperty("JTextField.placeholderText", "например, «Щит А1»…");
        labelField.setMaximumSize(new Dimension(Integer.MAX_VALUE, labelField.getPreferredSize().height));
        labelField.setAlignmentX(LEFT_ALIGNMENT);
        addBody.add(labelField);
        addBody.add(UiKit.vgap());
        JButton addBtn = new JButton("+ Добавить узел");
        addBtn.addActionListener(e -> addNode());
        addBody.add(addBtn);
        leftAlignChildren(addBody);
        addSection = UiKit.dynamicSection("Добавить узел", addBody);
        body.add(addSection);
        body.add(UiKit.vgap());

        JButton lineLegendBtn = new JButton("+ Легенда линий");
        lineLegendBtn.setToolTipText("Автоблок: цвет — " + (mode == SchemaMode.SIGNAL ? "роль" : "номинал разъёма")
                + " для линий, реально присутствующих на этой схеме. Содержимое пересчитывается само,"
                + " перетаскивается и масштабируется как любой узел.");
        lineLegendBtn.addActionListener(e -> addLineLegendNode());
        body.add(lineLegendBtn);
        body.add(UiKit.vgap());

        if (mode == SchemaMode.SIGNAL) {
            JButton legendBtn = new JButton("+ Легенда портов");
            legendBtn.setToolTipText("Автоблок: по каждому экрану — основной и резервный контроллер/порты."
                    + " Содержимое пересчитывается само, перетаскивается и масштабируется как любой узел.");
            legendBtn.addActionListener(e -> addPortLegendNode());
            body.add(legendBtn);
            body.add(UiKit.vgap());

            JButton exportLegendBtn = new JButton("Экспорт легенды портов");
            exportLegendBtn.setToolTipText("Сохранить ту же таблицу (экран / main / backup) отдельным PNG-файлом"
                    + " — для передачи заказчику/монтажникам без открытия программы");
            exportLegendBtn.addActionListener(e -> exportPortLegend());
            body.add(exportLegendBtn);
            body.add(UiKit.vgap());

            JPanel netBody = UiKit.vbox();
            networkDeviceCombo.setRenderer(new javax.swing.DefaultListCellRenderer() {
                @Override
                public java.awt.Component getListCellRendererComponent(javax.swing.JList<?> list, Object value,
                        int index, boolean isSelected, boolean cellHasFocus) {
                    super.getListCellRendererComponent(list, value, index, isSelected, cellHasFocus);
                    if (value instanceof NetworkDeviceType t) {
                        setText(t.getName() + " (" + t.getCategory().getLabel() + ")");
                    }
                    return this;
                }
            });
            // Высота комбобокса и секции ограничена одной строкой (запрос 2026-10-01): без
            // предела BoxLayout отдавал секции свободное место панели, и комбобокс
            // растягивался на пол-экрана.
            networkDeviceCombo.setMaximumSize(
                    new Dimension(Integer.MAX_VALUE, networkDeviceCombo.getPreferredSize().height));
            networkDeviceCombo.setAlignmentX(LEFT_ALIGNMENT);
            netBody.add(networkDeviceCombo);
            netBody.add(UiKit.vgap());
            JButton addNetworkBtn = new JButton("+ Добавить из библиотеки");
            addNetworkBtn.addActionListener(e -> addNetworkDeviceNode());
            netBody.add(addNetworkBtn);
            leftAlignChildren(netBody);
            javax.swing.JComponent netSection = UiKit.dynamicSection("Сетевое оборудование", netBody);
            UiKit.recapHeight(netSection);
            body.add(netSection);
            body.add(UiKit.vgap());
        }

        ButtonGroup g = new ButtonGroup();
        g.add(moveBtn);
        g.add(connectBtn);
        JPanel modeRow = new JPanel(new java.awt.GridLayout(1, 2, 4, 0));
        moveBtn.addActionListener(e -> canvas.setInteraction(SchemaCanvasPanel.Interaction.MOVE));
        connectBtn.addActionListener(e -> canvas.setInteraction(SchemaCanvasPanel.Interaction.CONNECT));
        modeRow.add(moveBtn);
        modeRow.add(connectBtn);
        modeRow.setAlignmentX(LEFT_ALIGNMENT);
        modeRow.setMaximumSize(new Dimension(Integer.MAX_VALUE, modeRow.getPreferredSize().height));
        body.add(modeRow);
        body.add(UiKit.vgap());

        selectionHint.setForeground(Palette.MUTED);
        body.add(selectionHint);
        JButton delSelected = new JButton("Удалить выбранное");
        delSelected.addActionListener(e -> canvas.deleteSelected());
        UiKit.bindDeleteKey(canvas, canvas::deleteSelected);
        body.add(UiKit.vgap());
        body.add(delSelected);

        // «Перетрассировать выделенные/все» (docs/schema-ports-rework/PLAN.md,
        // задача T4.4/§2.6) — переводит связи в EdgeRouteMode.AUTO, стирает
        // сохранённые изломы (см. AppModel#rerouteEdges).
        body.add(UiKit.vgap());
        rerouteSelectedBtn = new JButton("Перетрассировать выделенные");
        rerouteSelectedBtn.setToolTipText(
                "Выделенные связи (Shift/Ctrl+клик по связи — несколько; или все связи выделенных узлов) — под 90°, автоматически");
        rerouteSelectedBtn.addActionListener(e -> canvas.rerouteSelected());
        body.add(rerouteSelectedBtn);
        body.add(UiKit.vgap());
        rerouteAllBtn = new JButton("Перетрассировать все");
        rerouteAllBtn.setToolTipText("Все связи этой схемы (" + (mode == SchemaMode.POWER ? "питание" : "сигнал")
                + ") — под 90°, автоматически");
        rerouteAllBtn.addActionListener(e -> canvas.rerouteAll());
        body.add(rerouteAllBtn);

        body.add(javax.swing.Box.createVerticalGlue());

        return body;
    }

    /** «Шрифт схемы…»: диалог двух размеров и запись в текущую схему режима одной
     *  записью отмены ({@link AppModel#setSchemaSheetFontSizes}). */
    private void editSchemeFont() {
        com.vjstb.ledscheme.model.SchemaSheet sheet = model.currentSchemaSheet(mode);
        if (sheet == null) {
            JOptionPane.showMessageDialog(this, "Сначала выберите сцену", "Нет сцены", JOptionPane.WARNING_MESSAGE);
            return;
        }
        SchemaFontSizeDialog.Result r = SchemaFontSizeDialog.show(this, sheet.getName(),
                sheet.getDefaultFontSize(), sheet.getDefaultEdgeFontSize());
        if (r != null) {
            model.setSchemaSheetFontSizes(sheet, r.nodeSize(), r.edgeSize());
        }
    }

    private void updateAddFormEnablement() {
        boolean isScreen = typeCombo.getSelectedItem() == SchemaNodeType.SCREEN;
        screenCombo.setEnabled(isScreen);
        presetCombo.setEnabled(!isScreen);
        boolean customText = isScreen || presetCombo.getSelectedItem() == null
                || OTHER_SENTINEL.equals(presetCombo.getSelectedItem());
        labelField.setEnabled(!isScreen && customText);
        // видно только когда подпись реально вводится: «Другое (свой текст)» либо в
        // библиотеке для категории нет ни одного пресета (тогда другого способа
        // задать подпись нет); у типа «Экран» подпись берётся из имени экрана
        boolean showLabel = !isScreen && customText;
        labelCaption.setVisible(showLabel);
        labelField.setVisible(showLabel);
        labelGap.setVisible(showLabel);
        if (addSection != null) {
            addSection.revalidate();
            UiKit.recapHeight(addSection);
        }
    }

    /** Пресеты библиотеки для выбранной категории узла + сентинел «свой текст» —
     *  библиотека предлагается первой, чтобы не вводить одно и то же оборудование
     *  (Barco E2, PixelHue Q8 и т.п.) повторно на каждой сцене. */
    private void refreshPresetCombo() {
        SchemaNodeType type = (SchemaNodeType) typeCombo.getSelectedItem();
        Object prevSelection = presetCombo.getSelectedItem();
        DefaultComboBoxModel<Object> m = new DefaultComboBoxModel<>();
        if (type != null && type != SchemaNodeType.SCREEN) {
            for (EquipmentPreset p : model.presetsForCategory(mode, type)) {
                m.addElement(p);
            }
        }
        m.addElement(OTHER_SENTINEL);
        presetCombo.setModel(m);
        if (prevSelection instanceof EquipmentPreset prevPreset && model.getEquipmentPresets().contains(prevPreset)
                && prevPreset.getCategory() == type) {
            presetCombo.setSelectedItem(prevPreset);
        }
    }

    private void addNode() {
        Scene scene = model.getCurrentScene();
        if (scene == null) {
            JOptionPane.showMessageDialog(this, "Сначала выберите сцену", "Нет сцены", JOptionPane.WARNING_MESSAGE);
            return;
        }
        SchemaNodeType type = (SchemaNodeType) typeCombo.getSelectedItem();

        if (type == SchemaNodeType.SCREEN) {
            Screen sel = (Screen) screenCombo.getSelectedItem();
            if (sel == null) {
                JOptionPane.showMessageDialog(this, "На сцене нет экранов", "Нет экранов", JOptionPane.WARNING_MESSAGE);
                return;
            }
            canvas.beginPlacement(sel.getName(), 175, 56,
                    p -> model.addSchemaNode(mode, type, sel.getName(), p.x, p.y, sel.getId()));
            return;
        }

        Object presetSel = presetCombo.getSelectedItem();
        if (presetSel instanceof EquipmentPreset preset) {
            if (!model.cardTemplatesOf(preset).isEmpty()) {
                // У пресета есть карты-шаблоны — даём собрать реальную конфигурацию
                // узла (сколько экземпляров каждой карты), а не копировать пресет
                // один-в-один как есть (одинаковых карт в устройстве может быть
                // несколько, см. Task #59).
                java.util.List<com.vjstb.ledscheme.model.SchemaCard> templates = model.cardTemplatesOf(preset);
                java.util.List<String> defaults = preset.getDefaultCardTemplateIds();
                java.util.List<String> cardOrder;
                if (templates.size() == 1 && (defaults == null || defaults.isEmpty()
                        || defaults.equals(java.util.List.of(templates.get(0).getId())))) {
                    // единственная карта и она же по умолчанию — выбирать нечего: блок сразу на схему (To-Do v3.0, п. 14);
                    // не хватает карты — редактор карт открывается уже из созданного блока
                    cardOrder = java.util.List.of(templates.get(0).getId());
                } else {
                    cardOrder = new AssembleCardsDialog(
                            SwingUtilities.getWindowAncestor(this), preset, templates,
                            defaults, "Состав карт — " + preset.getName(), "Добавить узел")
                            .showDialog();
                    if (cardOrder == null) {
                        return;
                    }
                }
                java.util.List<String> order = cardOrder;
                canvas.beginPlacement(preset.getName(), 220, 130,
                        p -> model.addSchemaNodeFromPresetWithCardOrder(mode, preset, p.x, p.y, order));
            } else {
                canvas.beginPlacement(preset.getName(), 220, 130,
                        p -> model.addSchemaNodeFromPreset(mode, preset, p.x, p.y));
            }
            return;
        }

        String label = labelField.getText().trim();
        if (label.isEmpty()) {
            label = model.categoryLabel(type);
        }
        String nodeLabel = label;
        canvas.beginPlacement(nodeLabel, 175, 56, p -> model.addSchemaNode(mode, type, nodeLabel, p.x, p.y, null));
        labelField.setText("");
    }

    /** «+ Добавить из библиотеки» в разделе «Сетевое оборудование» (D11/T3.4) —
     *  тот же расчёт позиции по счётчику узлов, что и {@link #addNode()}/{@link
     *  #addPortLegendNode()}, чтобы новые блоки не накладывались друг на друга. */
    private void addNetworkDeviceNode() {
        Scene scene = model.getCurrentScene();
        if (scene == null) {
            JOptionPane.showMessageDialog(this, "Сначала выберите сцену", "Нет сцены", JOptionPane.WARNING_MESSAGE);
            return;
        }
        NetworkDeviceType type = (NetworkDeviceType) networkDeviceCombo.getSelectedItem();
        if (type == null) {
            JOptionPane.showMessageDialog(this, "В библиотеке нет сетевого оборудования — добавьте его на"
                    + " вкладке «Библиотеки»", "Библиотека пуста", JOptionPane.WARNING_MESSAGE);
            return;
        }
        canvas.beginPlacement(type.getName(), 220, 110, p -> model.addSchemaNodeFromNetworkDevice(type, p.x, p.y));
    }

    private void addPortLegendNode() {
        Scene scene = model.getCurrentScene();
        if (scene == null) {
            JOptionPane.showMessageDialog(this, "Сначала выберите сцену", "Нет сцены", JOptionPane.WARNING_MESSAGE);
            return;
        }
        canvas.beginPlacement("Легенда портов", 340, 160, p -> model.addSignalPortLegendNode(p.x, p.y));
    }

    private void addLineLegendNode() {
        Scene scene = model.getCurrentScene();
        if (scene == null) {
            JOptionPane.showMessageDialog(this, "Сначала выберите сцену", "Нет сцены", JOptionPane.WARNING_MESSAGE);
            return;
        }
        canvas.beginPlacement("Легенда линий", 220, 160, p -> model.addLineLegendNode(mode, p.x, p.y));
    }

    /** Сохраняет ТУ ЖЕ таблицу, что рисует авто-блок «Легенда портов» на холсте (см.
     *  {@link AppModel#signalPortLegendRows(Scene)}), отдельным PNG-файлом — не
     *  привязано к тому, добавлен ли сам блок на схему. По аналогии с «Экспорт
     *  схемы…» ({@link CurrentSchemeExporter#export}): та же стартовая папка и
     *  настройка качества (DPI), тот же диалог «готово/открыть папку», только PNG
     *  вместо JPEG ({@link CurrentSchemeExporter#exportPng}) — без потерь на резких
     *  границах текста/линий таблицы, которых на фотографичной схеме расключения не
     *  так заметно, а тут были бы. */
    private void exportPortLegend() {
        Scene scene = model.getCurrentScene();
        if (scene == null) {
            JOptionPane.showMessageDialog(this, "Сначала выберите сцену", "Нет сцены", JOptionPane.WARNING_MESSAGE);
            return;
        }
        List<AppModel.SignalPortLegendRow> rows = model.signalPortLegendRows(scene);
        if (rows.isEmpty()) {
            JOptionPane.showMessageDialog(this, "На сцене нет расключённых экранов — нечего экспортировать",
                    "Легенда пуста", JOptionPane.WARNING_MESSAGE);
            return;
        }
        CurrentSchemeExporter.export(this, model, settings, scene.getName() + " — легенда портов",
                dpiScale -> SchemeRenderer.renderPortLegendImage(scene.getName(), rows, dpiScale));
    }

    private void refresh() {
        // Смена текущей схемы режима сбрасывает выделение холста (см.
        // SchemaCanvasPanel#syncWithCurrentSheet) — до чтения выделения ниже.
        canvas.syncWithCurrentSheet();
        Scene scene = model.getCurrentScene();
        DefaultComboBoxModel<Screen> screenModel = new DefaultComboBoxModel<>();
        if (scene != null) {
            for (Screen s : scene.getScreens()) {
                screenModel.addElement(s);
            }
        }
        screenCombo.setModel(screenModel);
        refreshPresetCombo();
        updateAddFormEnablement();
        if (mode == SchemaMode.SIGNAL) {
            Object prevDevice = networkDeviceCombo.getSelectedItem();
            DefaultComboBoxModel<NetworkDeviceType> deviceModel = new DefaultComboBoxModel<>();
            for (NetworkDeviceType t : model.getNetworkDeviceTypes()) {
                deviceModel.addElement(t);
            }
            networkDeviceCombo.setModel(deviceModel);
            if (prevDevice instanceof NetworkDeviceType prevType) {
                for (int i = 0; i < deviceModel.getSize(); i++) {
                    if (deviceModel.getElementAt(i).getId().equals(prevType.getId())) {
                        networkDeviceCombo.setSelectedIndex(i);
                        break;
                    }
                }
            }
        }

        int selectedCount = canvas.getSelectedNodes().size();
        int selectedEdgeCount = canvas.getSelectedEdges().size();
        if (selectedCount > 1) {
            selectionHint.setText("Выбрано узлов: " + selectedCount
                    + " (Shift/Ctrl+клик или протяжка по пустому месту — изменить выделение)");
        } else if (canvas.getSelectedNode() != null) {
            selectionHint.setText("Выбран узел: " + safeLabel(canvas.getSelectedNode().getLabel()));
        } else if (selectedEdgeCount > 1) {
            selectionHint.setText("Выбрано связей: " + selectedEdgeCount + " (Shift/Ctrl+клик — изменить выделение)");
        } else if (canvas.getSelectedEdge() != null) {
            selectionHint.setText("Выбрана связь");
        } else {
            selectionHint.setText("Ничего не выбрано");
        }

        canvas.revalidate();
        canvas.repaint();
    }

    private static String safeLabel(String s) {
        return s == null || s.isEmpty() ? "(без подписи)" : s;
    }
}
