package com.vjstb.ledscheme.ui;

import com.vjstb.ledscheme.i18n.UiText;
import com.vjstb.ledscheme.model.Scene;
import com.vjstb.ledscheme.service.AppModel;
import com.vjstb.ledscheme.service.tz.SceneTzDataSource;
import com.vjstb.ledscheme.model.TzBlock;
import com.vjstb.ledscheme.service.tz.TzDataSource;
import com.vjstb.ledscheme.service.tz.TzDocument;
import com.vjstb.ledscheme.service.tz.TzDocumentBuilder;
import com.vjstb.ledscheme.service.tz.TzDocxWriter;
import com.vjstb.ledscheme.service.tz.TzHtmlPreview;
import com.vjstb.ledscheme.service.tz.TzPdfWriter;
import com.vjstb.ledscheme.model.TzTemplate;
import com.vjstb.ledscheme.service.tz.TzTemplateStore;
import com.vjstb.ledscheme.settings.SettingsManager;
import java.awt.BorderLayout;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.GridBagConstraints;
import java.awt.GridBagLayout;
import java.awt.Insets;
import java.awt.Window;
import java.awt.image.BufferedImage;
import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import javax.swing.BorderFactory;
import javax.swing.DefaultListModel;
import javax.swing.JButton;
import javax.swing.JCheckBox;
import javax.swing.JComboBox;
import javax.swing.JComponent;
import javax.swing.JDialog;
import javax.swing.JEditorPane;
import javax.swing.JFileChooser;
import javax.swing.JLabel;
import javax.swing.JList;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JPopupMenu;
import javax.swing.JMenuItem;
import javax.swing.JScrollPane;
import javax.swing.JSpinner;
import javax.swing.JSplitPane;
import javax.swing.JTabbedPane;
import javax.swing.JTable;
import javax.swing.JTextArea;
import javax.swing.JTextField;
import javax.swing.ListSelectionModel;
import javax.swing.SpinnerNumberModel;
import javax.swing.SwingUtilities;
import javax.swing.SwingWorker;
import javax.swing.Timer;
import javax.swing.table.DefaultTableModel;

/**
 * Конструктор технического задания на контент (модуль «ТЗ на контент», {@code docs/next-version/TZ_GENERATOR.md}):
 * слева список блоков шаблона, в центре свойства блока и общие настройки шаблона, справа живое превью по текущей сцене.
 * Инженер меняет состав и тип блоков, тексты и переменные; эпизодов и списка файлов в шаблоне нет — только требования.
 * Шаблоны хранятся локально ({@link TzTemplateStore}), выход — документ Word. Правки шаблона не трогают проект, поэтому
 * в историю отмены проекта не попадают.
 */
public class TzEditorDialog extends JDialog {

    private static TzEditorDialog instance;

    private final AppModel model;
    private final SettingsManager settings;
    private final TzTemplateStore store = new TzTemplateStore();
    private final List<TzTemplate> templates;

    private final JComboBox<TzTemplate> templateCombo = new JComboBox<>();
    /** Шаблоны команды с сервера (копии для показа, только чтение); меняются синхронизацией библиотеки. */
    private final List<TzTemplate> shared = new ArrayList<>();
    private final java.util.Set<TzTemplate> sharedSet = java.util.Collections.newSetFromMap(new java.util.IdentityHashMap<>());
    private final List<JButton> editOnlyButtons = new ArrayList<>();
    private JButton proposeButton;
    private final List<JButton> blockButtons = new ArrayList<>();
    private JTabbedPane centerTabs;
    private AppModel.Listener modelListener;
    private final DefaultListModel<TzBlock> blockModel = new DefaultListModel<>();
    private final JList<TzBlock> blockList = new JList<>(blockModel);
    private final JEditorPane preview = new JEditorPane("text/html", "");
    private final JLabel status = new JLabel(" ");
    private final Timer previewTimer;
    private boolean loading;
    private boolean dirty;
    private long previewSeq;

    // свойства блока
    private final JCheckBox enabledBox = new JCheckBox(UiText.get("sceneMediaUi", "brief.enabled"));
    private final JComboBox<TzBlock.Type> typeCombo = new JComboBox<>(TzBlock.Type.values());
    private final JTextField titleField = new JTextField();
    private final JSpinner levelSpin = new JSpinner(new SpinnerNumberModel(2, 1, 3, 1));
    private final JTextArea textArea = new JTextArea(6, 30);
    private final JCheckBox bulletsBox = new JCheckBox(UiText.get("sceneMediaUi", "brief.bullets"));
    private final JComboBox<TzBlock.Source> sourceCombo = new JComboBox<>(TzBlock.Source.values());
    private final Map<TzBlock.Column, JCheckBox> columnBoxes = new EnumMap<>(TzBlock.Column.class);
    private final JComboBox<TzBlock.Image> imageCombo = new JComboBox<>(TzBlock.Image.values());
    private final JTextField imagePathField = new JTextField();
    private final JSpinner widthSpin = new JSpinner(new SpinnerNumberModel(100, 10, 100, 5));
    private final javax.swing.JCheckBox autoLayoutBox = new javax.swing.JCheckBox(UiText.get("sceneMediaUi", "brief.autoLayout"));
    private final JComboBox<String> cameraCombo = new JComboBox<>();
    private final JCheckBox contentBox = new JCheckBox(UiText.get("sceneMediaUi", "brief.showContent"));
    private final JSpinner timeSpin = new JSpinner(new SpinnerNumberModel(0.0, 0.0, 60.0, 0.5));
    private final JSpinner shotWidthSpin = new JSpinner(new SpinnerNumberModel(1600, 320, 3840, 100));
    private final JTextArea notesArea = new JTextArea(5, 30);
    private final Map<JComponent, java.util.Set<TzBlock.Type>> rowTypes = new LinkedHashMap<>();
    private final Map<JComponent, java.util.function.Predicate<TzBlock>> rowExtra = new LinkedHashMap<>();

    // настройки шаблона
    private final JTextField fontField = new JTextField();
    private final JTextField accentField = new JTextField();
    private final JTextField logoField = new JTextField();
    private final DefaultTableModel varModel = new DefaultTableModel(new Object[]{UiText.get("sceneMediaUi", "brief.variable"), UiText.get("sceneMediaUi", "brief.value")}, 0);

    /** API must not overwrite the editor's unsaved working copy. Read/export remain available. */
    public static boolean isEditing(AppModel model) {
        for (Window w : Window.getWindows()) if (w instanceof TzEditorDialog d && d.model == model && d.isDisplayable()) return true;
        return false;
    }

    public static void showWindow(Window owner, AppModel model, SettingsManager settings) {
        if (instance != null && instance.isDisplayable()) {
            instance.toFront();
            instance.schedulePreview();
            return;
        }
        instance = new TzEditorDialog(owner, model, settings);
        instance.setVisible(true);
    }

    public TzEditorDialog(Window owner, AppModel model, SettingsManager settings) {
        super(owner, UiText.get("sceneMediaUi", "brief.title"), ModalityType.MODELESS);
        this.model = model;
        this.settings = settings;
        this.templates = store.load();
        setDefaultCloseOperation(DISPOSE_ON_CLOSE);
        setSize(1380, 860);
        setLocationRelativeTo(owner);
        setLayout(new BorderLayout(6, 6));
        ((JPanel) getContentPane()).setBorder(BorderFactory.createEmptyBorder(8, 8, 8, 8));

        add(buildTopBar(), BorderLayout.NORTH);
        JSplitPane right = new JSplitPane(JSplitPane.HORIZONTAL_SPLIT, buildCenter(), buildPreview());
        right.setResizeWeight(0.42);
        right.setContinuousLayout(true);
        JSplitPane all = new JSplitPane(JSplitPane.HORIZONTAL_SPLIT, buildBlocks(), right);
        all.setResizeWeight(0.0);
        all.setContinuousLayout(true);
        add(all, BorderLayout.CENTER);
        add(buildBottom(), BorderLayout.SOUTH);

        com.vjstb.ledscheme.ui.MathFields.enableExpressions(levelSpin);
        com.vjstb.ledscheme.ui.MathFields.enableExpressions(widthSpin);
        com.vjstb.ledscheme.ui.MathFields.enableExpressions(timeSpin);
        com.vjstb.ledscheme.ui.MathFields.enableExpressions(shotWidthSpin);
        previewTimer = new Timer(400, e -> renderPreview());
        previewTimer.setRepeats(false);

        for (TzTemplate t : templates) {
            templateCombo.addItem(t);
        }
        reloadShared();
        templateCombo.setRenderer((list, v, i, sel, f) -> {
            JLabel l = new JLabel(v == null ? "" : (sharedSet.contains(v) ? UiText.get("sceneMediaUi", "brief.team") : "") + v.getName());
            l.setOpaque(true);
            l.setBorder(BorderFactory.createEmptyBorder(2, 4, 2, 4));
            l.setBackground(sel ? list.getSelectionBackground() : list.getBackground());
            l.setForeground(sel ? list.getSelectionForeground() : list.getForeground());
            return l;
        });
        // после синхронизации библиотеки (меню «База данных») шаблоны команды обновляются сами
        modelListener = () -> SwingUtilities.invokeLater(() -> {
            if (isDisplayable()) {
                reloadShared();
            }
        });
        model.addListener(modelListener);
        templateCombo.addActionListener(e -> {
            if (!loading) {
                loadTemplate();
            }
        });
        wireEditors();
        loadTemplate();
    }

    // ---- построение окна ----

    private JPanel buildTopBar() {
        JPanel bar = new JPanel(new FlowLayout(FlowLayout.LEFT, 6, 0));
        bar.add(new JLabel(UiText.get("sceneMediaUi", "brief.templateLabel")));
        templateCombo.setPreferredSize(new Dimension(320, templateCombo.getPreferredSize().height));
        bar.add(templateCombo);
        JButton add = new JButton(UiText.get("sceneMediaUi", "brief.new"));
        add.addActionListener(e -> {
            TzTemplate t = TzTemplate.defaultTemplate();
            t.setName(UiText.get("sceneMediaUi", "brief.newTemplateName", templates.size() + 1));
            addTemplate(t);
        });
        JButton copy = new JButton(UiText.get("sceneMediaUi", "brief.copy"));
        copy.setToolTipText(UiText.get("sceneMediaUi", "brief.copyHint"));
        copy.addActionListener(e -> {
            TzTemplate cur = current();
            TzTemplate c = cur.copy();
            c.setName(UiText.get("sceneMediaUi", "brief.copyName", cur.getName()));
            addTemplate(c);
        });
        JButton rename = new JButton(UiText.get("sceneMediaUi", "brief.rename"));
        editOnlyButtons.add(rename);
        rename.addActionListener(e -> {
            String name = JOptionPane.showInputDialog(this, UiText.get("sceneMediaUi", "brief.namePrompt"), current().getName());
            if (name != null && !name.isBlank()) {
                current().setName(name);
                dirty = true;
                templateCombo.repaint();
            }
        });
        JButton del = new JButton(UiText.get("sceneMediaUi", "brief.delete"));
        editOnlyButtons.add(del);
        del.addActionListener(e -> {
            if (templates.size() <= 1) {
                JOptionPane.showMessageDialog(this, UiText.get("sceneMediaUi", "brief.lastTemplate"));
                return;
            }
            if (JOptionPane.showConfirmDialog(this, UiText.get("sceneMediaUi", "brief.deletePrompt", current().getName()), UiText.get("sceneMediaUi", "brief.title"),
                    JOptionPane.OK_CANCEL_OPTION) == JOptionPane.OK_OPTION) {
                TzTemplate t = current();
                templates.remove(t);
                loading = true;
                templateCombo.removeItem(t);
                loading = false;
                dirty = true;
                loadTemplate();
            }
        });
        JButton save = new JButton(UiText.get("sceneMediaUi", "brief.save"));
        save.addActionListener(e -> saveTemplates());
        proposeButton = new JButton(UiText.get("sceneMediaUi", "brief.propose"));
        proposeButton.setToolTipText(UiText.get("sceneMediaUi", "brief.proposeHint"));
        proposeButton.addActionListener(e -> proposeToTeam());
        editOnlyButtons.add(proposeButton);
        JButton refresh = new JButton(UiText.get("sceneMediaUi", "brief.refreshTeam"));
        refresh.setToolTipText(UiText.get("sceneMediaUi", "brief.refreshHint"));
        refresh.addActionListener(e -> reloadShared());
        for (JButton b : new JButton[]{add, copy, rename, del, save, proposeButton, refresh}) {
            bar.add(b);
        }
        return bar;
    }

    private boolean isShared() {
        Object sel = templateCombo.getSelectedItem();
        return sel != null && sharedSet.contains(sel);
    }

    /** Подтягивает шаблоны команды из общей библиотеки; выбор сохраняется по id. */
    private void reloadShared() {
        Object before = templateCombo.getSelectedItem();
        String beforeId = before instanceof TzTemplate t ? t.getId() : null;
        boolean wasLoading = loading;
        loading = true;
        try {
            for (TzTemplate t : shared) {
                templateCombo.removeItem(t);
            }
            shared.clear();
            sharedSet.clear();
            for (TzTemplate t : model.getWorkspace().getLibrary().getSharedTzTemplates()) {
                TzTemplate c = t.copy();
                c.setId(t.getId());
                shared.add(c);
                sharedSet.add(c);
                templateCombo.addItem(c);
            }
            if (beforeId != null) {
                for (int i = 0; i < templateCombo.getItemCount(); i++) {
                    if (beforeId.equals(templateCombo.getItemAt(i).getId())) {
                        templateCombo.setSelectedIndex(i);
                    }
                }
            }
        } finally {
            loading = wasLoading;
        }
        if (templateCombo.getSelectedItem() != before && templateCombo.getItemCount() > 0 && blockModel != null) {
            loadTemplate();
        } else {
            applyReadOnly();
        }
    }

    /** Шаблон команды — только чтение: поля блока и шаблона, кнопки состава блоков и правки названия выключены. */
    private void applyReadOnly() {
        boolean ro = isShared();
        if (centerTabs != null) {
            setEnabledDeep(centerTabs, !ro);
        }
        for (JButton b : blockButtons) {
            b.setEnabled(!ro);
        }
        for (JButton b : editOnlyButtons) {
            b.setEnabled(!ro);
        }
        if (proposeButton != null) {
            proposeButton.setEnabled(!ro && settings != null && settings.getSettings().getAuthToken() != null);
        }
        if (ro) {
            status.setText(UiText.get("sceneMediaUi", "brief.readOnly"));
        }
    }

    private static void setEnabledDeep(java.awt.Component c, boolean on) {
        c.setEnabled(on);
        if (c instanceof java.awt.Container cont) {
            for (java.awt.Component ch : cont.getComponents()) {
                setEnabledDeep(ch, on);
            }
        }
    }

    private void proposeToTeam() {
        TzTemplate t = current();
        if (t == null || isShared()) {
            return;
        }
        if (settings == null || settings.getSettings().getAuthToken() == null) {
            JOptionPane.showMessageDialog(this, UiText.get("sceneMediaUi", "brief.signIn"), UiText.get("sceneMediaUi", "brief.signInTitle"),
                    JOptionPane.INFORMATION_MESSAGE);
            return;
        }
        String targetId = null;
        for (TzTemplate s : shared) {
            if (s.getName().trim().equalsIgnoreCase(t.getName().trim())) {
                targetId = s.getId();
            }
        }
        ProposeDialog.show(this, settings, "TZ_TEMPLATE", t.getName(), t, targetId);
    }

    private void addTemplate(TzTemplate t) {
        templates.add(t);
        loading = true;
        templateCombo.addItem(t);
        templateCombo.setSelectedItem(t);
        loading = false;
        dirty = true;
        loadTemplate();
    }

    private JPanel buildBlocks() {
        JPanel p = new JPanel(new BorderLayout(0, 6));
        p.setPreferredSize(new Dimension(260, 400));
        blockList.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        // Одна строка фиксированной высоты: перенос по ширине (п. 22) давал строки разной высоты с огромными пустыми полями,
        // т.к. высота ячейки кэшируется списком и считалась по устаревшей ширине. Название блока и так укорочено blockLabel.
        blockList.setFixedCellHeight(26);
        blockList.setCellRenderer((list, b, index, sel, focus) -> {
            JLabel l = new JLabel(blockLabel(b));
            l.setOpaque(true);
            l.setBorder(BorderFactory.createEmptyBorder(3, 6, 3, 6));
            l.setBackground(sel ? list.getSelectionBackground() : list.getBackground());
            l.setForeground(!b.isEnabled() ? java.awt.Color.GRAY : sel ? list.getSelectionForeground() : list.getForeground());
            l.setToolTipText(blockLabel(b));
            return l;
        });
        blockList.addListSelectionListener(e -> {
            if (!e.getValueIsAdjusting()) {
                showBlock();
            }
        });
        p.add(new JLabel(UiText.get("sceneMediaUi", "brief.blocks")), BorderLayout.NORTH);
        JScrollPane blocksScroll = new JScrollPane(blockList, JScrollPane.VERTICAL_SCROLLBAR_AS_NEEDED,
                JScrollPane.HORIZONTAL_SCROLLBAR_NEVER);
        p.add(blocksScroll, BorderLayout.CENTER);

        JPanel btns = new JPanel(new java.awt.GridLayout(0, 2, 4, 4));
        JButton add = new JButton(UiText.get("sceneMediaUi", "brief.add"));
        add.addActionListener(e -> {
            JPopupMenu menu = new JPopupMenu();
            for (TzBlock.Type t : TzBlock.Type.values()) {
                JMenuItem mi = new JMenuItem(typeName(t));
                mi.addActionListener(ev -> insertBlock(new TzBlock(t)));
                menu.add(mi);
            }
            menu.show(add, 0, add.getHeight());
        });
        JButton dup = new JButton(UiText.get("sceneMediaUi", "brief.duplicate"));
        dup.addActionListener(e -> {
            TzBlock b = blockList.getSelectedValue();
            if (b != null) {
                insertBlock(b.copy());
            }
        });
        JButton del = new JButton(UiText.get("sceneMediaUi", "brief.delete"));
        del.addActionListener(e -> {
            int i = blockList.getSelectedIndex();
            if (i >= 0) {
                current().getBlocks().remove(i);
                blockModel.remove(i);
                blockList.setSelectedIndex(Math.min(i, blockModel.size() - 1));
                changed();
            }
        });
        JButton up = new JButton(UiText.get("sceneMediaUi", "brief.up"));
        up.addActionListener(e -> move(-1));
        JButton down = new JButton(UiText.get("sceneMediaUi", "brief.down"));
        down.addActionListener(e -> move(1));
        for (JButton b : new JButton[]{add, dup, del, up, down}) {
            btns.add(b);
            blockButtons.add(b);
        }
        p.add(btns, BorderLayout.SOUTH);
        return p;
    }

    private void insertBlock(TzBlock b) {
        int at = blockList.getSelectedIndex() + 1;
        current().getBlocks().add(at, b);
        blockModel.add(at, b);
        blockList.setSelectedIndex(at);
        changed();
    }

    private void move(int delta) {
        int i = blockList.getSelectedIndex();
        int j = i + delta;
        List<TzBlock> blocks = current().getBlocks();
        if (i < 0 || j < 0 || j >= blocks.size()) {
            return;
        }
        TzBlock b = blocks.remove(i);
        blocks.add(j, b);
        blockModel.remove(i);
        blockModel.add(j, b);
        blockList.setSelectedIndex(j);
        changed();
    }

    private JTabbedPane buildCenter() {
        JTabbedPane tabs = new JTabbedPane();
        tabs.addTab(UiText.get("sceneMediaUi", "brief.blockTab"), UiKit.widthTrackingScroll(buildBlockForm()));
        tabs.addTab(UiText.get("sceneMediaUi", "brief.templateTab"), UiKit.widthTrackingScroll(buildTemplateForm()));
        centerTabs = tabs;
        return tabs;
    }

    private static final java.util.Set<TzBlock.Type> ALL = java.util.Set.of(TzBlock.Type.values());

    private JLabel row(JPanel form, int y, String label, JComponent comp, TzBlock.Type... types) {
        JLabel l = new JLabel(label);
        GridBagConstraints c = new GridBagConstraints();
        c.gridy = y;
        c.insets = new Insets(3, 4, 3, 4);
        c.anchor = GridBagConstraints.NORTHWEST;
        c.gridx = 0;
        form.add(l, c);
        c.gridx = 1;
        c.weightx = 1;
        c.fill = GridBagConstraints.HORIZONTAL;
        form.add(comp, c);
        java.util.Set<TzBlock.Type> set = types.length == 0 ? ALL : java.util.Set.of(types);
        rowTypes.put(l, set);
        rowTypes.put(comp, set);
        return l;
    }

    /** Строка формы, видимая только когда выполнено условие по блоку (например, «вид картинки — 3D-превью»). */
    private void rowIf(JPanel form, int y, String label, JComponent comp, java.util.function.Predicate<TzBlock> cond,
                       TzBlock.Type... types) {
        JLabel l = row(form, y, label, comp, types);
        rowExtra.put(l, cond);
        rowExtra.put(comp, cond);
    }

    private JPanel buildBlockForm() {
        JPanel form = new JPanel(new GridBagLayout());
        form.setBorder(BorderFactory.createEmptyBorder(8, 8, 8, 8));
        int y = 0;
        row(form, y++, UiText.get("sceneMediaUi", "brief.blockType"), typeCombo);
        row(form, y++, "", enabledBox);
        row(form, y++, UiText.get("sceneMediaUi", "brief.caption"), titleField, TzBlock.Type.HEADING, TzBlock.Type.TABLE, TzBlock.Type.IMAGE,
                TzBlock.Type.KEY_VALUE, TzBlock.Type.FILE_NAMING);
        row(form, y++, UiText.get("sceneMediaUi", "brief.level"), levelSpin, TzBlock.Type.HEADING);
        textArea.setLineWrap(true);
        textArea.setWrapStyleWord(true);
        row(form, y++, UiText.get("sceneMediaUi", "brief.textWithVariables"), new JScrollPane(textArea), TzBlock.Type.TEXT,
                TzBlock.Type.KEY_VALUE, TzBlock.Type.FILE_NAMING);
        row(form, y++, "", bulletsBox, TzBlock.Type.TEXT);
        rowIf(form, y++, UiText.get("sceneMediaUi", "brief.source"), sourceCombo, b -> b.getType() == TzBlock.Type.TABLE || b.getImage() == TzBlock.Image.MASK,
                TzBlock.Type.TABLE, TzBlock.Type.IMAGE);
        JPanel cols = new JPanel(new java.awt.GridLayout(0, 2));
        for (TzBlock.Column c : TzBlock.Column.values()) {
            JCheckBox cb = new JCheckBox(c.title());
            columnBoxes.put(c, cb);
            cols.add(cb);
        }
        row(form, y++, UiText.get("sceneMediaUi", "brief.columns"), cols, TzBlock.Type.TABLE);
        row(form, y++, UiText.get("sceneMediaUi", "brief.imageType"), imageCombo, TzBlock.Type.IMAGE);
        JPanel file = new JPanel(new BorderLayout(4, 0));
        file.add(imagePathField, BorderLayout.CENTER);
        JButton pick = new JButton(UiText.get("sceneMediaUi", "brief.chooseFile"));
        pick.addActionListener(e -> {
            JFileChooser fc = new JFileChooser();
            fc.setFileFilter(new javax.swing.filechooser.FileNameExtensionFilter(UiText.get("sceneMediaUi", "brief.imageFilter"), "png", "jpg", "jpeg"));
            if (fc.showOpenDialog(this) == JFileChooser.APPROVE_OPTION) {
                imagePathField.setText(fc.getSelectedFile().getPath());
            }
        });
        file.add(pick, BorderLayout.EAST);
        rowIf(form, y++, UiText.get("sceneMediaUi", "brief.imageFile"), file, b -> b.getImage() == TzBlock.Image.FILE, TzBlock.Type.IMAGE);
        cameraCombo.setEditable(true);
        rowIf(form, y++, UiText.get("sceneMediaUi", "brief.view"), cameraCombo, b -> b.getImage() == TzBlock.Image.PREVIEW_3D, TzBlock.Type.IMAGE);
        rowIf(form, y++, "", contentBox, b -> b.getImage() == TzBlock.Image.PREVIEW_3D, TzBlock.Type.IMAGE);
        rowIf(form, y++, UiText.get("sceneMediaUi", "brief.time"), timeSpin, b -> b.getImage() == TzBlock.Image.PREVIEW_3D, TzBlock.Type.IMAGE);
        rowIf(form, y++, UiText.get("sceneMediaUi", "brief.frameWidth"), shotWidthSpin, b -> b.getImage() == TzBlock.Image.PREVIEW_3D, TzBlock.Type.IMAGE);
        row(form, y++, UiText.get("sceneMediaUi", "brief.pageWidth"), widthSpin, TzBlock.Type.IMAGE);
        row(form, y++, "", autoLayoutBox, TzBlock.Type.IMAGE);
        notesArea.setLineWrap(true);
        notesArea.setWrapStyleWord(true);
        row(form, y++, UiText.get("sceneMediaUi", "brief.notes"), new JScrollPane(notesArea), TzBlock.Type.FILE_NAMING);
        GridBagConstraints filler = new GridBagConstraints();
        filler.gridy = y;
        filler.weighty = 1;
        form.add(new JPanel(), filler);
        return form;
    }

    private JPanel buildTemplateForm() {
        JPanel form = new JPanel(new GridBagLayout());
        form.setBorder(BorderFactory.createEmptyBorder(8, 8, 8, 8));
        GridBagConstraints c = new GridBagConstraints();
        c.insets = new Insets(3, 4, 3, 4);
        c.anchor = GridBagConstraints.NORTHWEST;
        String[][] rows = {{UiText.get("sceneMediaUi", "brief.font")}, {UiText.get("sceneMediaUi", "brief.accent")}, {UiText.get("sceneMediaUi", "brief.logo")}};
        JComponent[] comps = {fontField, accentField, logoField};
        for (int i = 0; i < rows.length; i++) {
            c.gridy = i;
            c.gridx = 0;
            c.weightx = 0;
            c.fill = GridBagConstraints.NONE;
            form.add(new JLabel(rows[i][0]), c);
            c.gridx = 1;
            c.weightx = 1;
            c.fill = GridBagConstraints.HORIZONTAL;
            form.add(comps[i], c);
        }
        c.gridy = 3;
        c.gridx = 0;
        c.gridwidth = 2;
        c.fill = GridBagConstraints.HORIZONTAL;
        form.add(new JLabel(UiText.get("sceneMediaUi", "brief.variableHint")), c);
        JTable vars = new JTable(varModel);
        vars.setRowHeight(22);
        c.gridy = 4;
        c.weighty = 1;
        c.fill = GridBagConstraints.BOTH;
        form.add(new JScrollPane(vars), c);
        JPanel btns = new JPanel(new FlowLayout(FlowLayout.LEFT, 6, 0));
        JButton add = new JButton(UiText.get("sceneMediaUi", "brief.addVariable"));
        add.addActionListener(e -> varModel.addRow(new Object[]{UiText.get("sceneMediaUi", "brief.variableName"), ""}));
        JButton del = new JButton(UiText.get("sceneMediaUi", "brief.removeVariable"));
        del.addActionListener(e -> {
            int r = vars.getSelectedRow();
            if (r >= 0) {
                varModel.removeRow(r);
            }
        });
        btns.add(add);
        btns.add(del);
        c.gridy = 5;
        c.weighty = 0;
        c.fill = GridBagConstraints.HORIZONTAL;
        form.add(btns, c);
        return form;
    }

    private JPanel buildPreview() {
        preview.setEditable(false);
        JPanel p = new JPanel(new BorderLayout(0, 4));
        p.add(new JLabel(UiText.get("sceneMediaUi", "brief.preview")), BorderLayout.NORTH);
        p.add(new JScrollPane(preview), BorderLayout.CENTER);
        return p;
    }

    private JPanel buildBottom() {
        JPanel p = new JPanel(new BorderLayout());
        p.add(status, BorderLayout.CENTER);
        JPanel btns = new JPanel(new FlowLayout(FlowLayout.RIGHT, 6, 0));
        JButton refreshBtn = new JButton(UiText.get("sceneMediaUi", "brief.refreshPreview"));
        refreshBtn.setToolTipText(UiText.get("sceneMediaUi", "brief.refreshPreviewHint"));
        refreshBtn.addActionListener(e -> {
            shotCache.clear();
            schedulePreview();
        });
        JButton export = new JButton(UiText.get("sceneMediaUi", "brief.exportWord"));
        export.addActionListener(e -> exportFile(false));
        JButton exportPdf = new JButton(UiText.get("sceneMediaUi", "brief.exportPdf"));
        exportPdf.addActionListener(e -> exportFile(true));
        JButton close = new JButton(UiText.get("sceneMediaUi", "brief.close"));
        close.addActionListener(e -> dispose());
        btns.add(refreshBtn);
        btns.add(export);
        btns.add(exportPdf);
        btns.add(close);
        p.add(btns, BorderLayout.EAST);
        return p;
    }

    // ---- привязка полей ----

    private void wireEditors() {
        typeCombo.setRenderer((list, v, i, s, f) -> {
            JLabel l = new JLabel(v == null ? "" : typeName(v));
            l.setOpaque(true);
            l.setBackground(s ? list.getSelectionBackground() : list.getBackground());
            return l;
        });
        sourceCombo.setRenderer((list, v, i, s, f) -> label(v == null ? "" : sourceName(v), s, list));
        imageCombo.setRenderer((list, v, i, s, f) -> label(v == null ? "" : imageName(v), s, list));
        typeCombo.addActionListener(e -> edit(b -> b.setType((TzBlock.Type) typeCombo.getSelectedItem()), true));
        enabledBox.addActionListener(e -> edit(b -> b.setEnabled(enabledBox.isSelected()), false));
        onText(titleField, b -> b.setTitle(titleField.getText()));
        levelSpin.addChangeListener(e -> edit(b -> b.setLevel(((Number) levelSpin.getValue()).intValue()), false));
        onText(textArea, b -> b.setText(textArea.getText()));
        bulletsBox.addActionListener(e -> edit(b -> b.setBullets(bulletsBox.isSelected()), false));
        sourceCombo.addActionListener(e -> edit(b -> b.setSource((TzBlock.Source) sourceCombo.getSelectedItem()), false));
        imageCombo.addActionListener(e -> edit(b -> b.setImage((TzBlock.Image) imageCombo.getSelectedItem()), true));
        contentBox.addActionListener(e -> edit(b -> b.setPreviewContent(contentBox.isSelected()), false));
        timeSpin.addChangeListener(e -> edit(b -> b.setPreviewTimeSec(((Number) timeSpin.getValue()).doubleValue()), false));
        shotWidthSpin.addChangeListener(e -> edit(b -> b.setPreviewWidthPx(((Number) shotWidthSpin.getValue()).intValue()), false));
        cameraCombo.addActionListener(e -> edit(b -> b.setPreviewCamera(String.valueOf(cameraCombo.getEditor().getItem())), false));
        onText(imagePathField, b -> b.setImagePath(imagePathField.getText().isBlank() ? null : imagePathField.getText().trim()));
        widthSpin.addChangeListener(e -> edit(b -> b.setImageWidthPercent(((Number) widthSpin.getValue()).intValue()), false));
        autoLayoutBox.addActionListener(e -> edit(b -> b.setImageAutoLayout(autoLayoutBox.isSelected()), false));
        onText(notesArea, b -> b.setNotes(splitLines(notesArea.getText())));
        for (var en : columnBoxes.entrySet()) {
            en.getValue().addActionListener(e -> edit(b -> {
                List<TzBlock.Column> cols = new ArrayList<>();
                for (TzBlock.Column c : TzBlock.Column.values()) {
                    if (columnBoxes.get(c).isSelected()) {
                        cols.add(c);
                    }
                }
                b.setColumns(cols);
            }, false));
        }
        onText(fontField, null);
        fontField.getDocument().addDocumentListener(docListener(() -> {
            if (!loading && !isShared()) {
                current().setFontName(fontField.getText());
                changed();
            }
        }));
        accentField.getDocument().addDocumentListener(docListener(() -> {
            if (!loading && !isShared() && accentField.getText().trim().matches("(?i)[0-9a-f]{6}")) {
                current().setAccentColor(accentField.getText().trim());
                changed();
            }
        }));
        logoField.getDocument().addDocumentListener(docListener(() -> {
            if (!loading && !isShared()) {
                current().setLogoPath(logoField.getText().isBlank() ? null : logoField.getText().trim());
                changed();
            }
        }));
        varModel.addTableModelListener(e -> {
            if (!loading && !isShared()) {
                Map<String, String> v = new LinkedHashMap<>();
                for (int i = 0; i < varModel.getRowCount(); i++) {
                    String k = String.valueOf(varModel.getValueAt(i, 0)).trim();
                    if (!k.isEmpty() && !"null".equals(k)) {
                        v.put(k, String.valueOf(varModel.getValueAt(i, 1) == null ? "" : varModel.getValueAt(i, 1)));
                    }
                }
                current().setVariables(v);
                changed();
            }
        });
    }

    private static JLabel label(String text, boolean sel, JList<?> list) {
        JLabel l = new JLabel(text);
        l.setOpaque(true);
        l.setBackground(sel ? list.getSelectionBackground() : list.getBackground());
        return l;
    }

    private interface BlockEdit {
        void apply(TzBlock b);
    }

    private void onText(javax.swing.text.JTextComponent field, BlockEdit edit) {
        if (edit == null) {
            return;
        }
        field.getDocument().addDocumentListener(docListener(() -> edit(edit, false)));
    }

    private static javax.swing.event.DocumentListener docListener(Runnable r) {
        return new javax.swing.event.DocumentListener() {
            @Override
            public void insertUpdate(javax.swing.event.DocumentEvent e) {
                r.run();
            }

            @Override
            public void removeUpdate(javax.swing.event.DocumentEvent e) {
                r.run();
            }

            @Override
            public void changedUpdate(javax.swing.event.DocumentEvent e) {
                r.run();
            }
        };
    }

    private static List<String> splitLines(String s) {
        List<String> out = new ArrayList<>();
        for (String l : s.split("\\R")) {
            if (!l.isBlank()) {
                out.add(l.trim());
            }
        }
        return out;
    }

    private void edit(BlockEdit e, boolean refreshForm) {
        TzBlock b = blockList.getSelectedValue();
        if (loading || b == null || isShared()) {
            return;
        }
        e.apply(b);
        int i = blockList.getSelectedIndex();
        blockModel.set(i, b);
        blockList.setSelectedIndex(i);
        if (refreshForm) {
            showBlock();
        }
        changed();
    }

    // ---- загрузка/показ ----

    private TzTemplate current() {
        return (TzTemplate) templateCombo.getSelectedItem();
    }

    private void loadTemplate() {
        TzTemplate t = current();
        loading = true;
        try {
            blockModel.clear();
            for (TzBlock b : t.getBlocks()) {
                blockModel.addElement(b);
            }
            fontField.setText(t.getFontName());
            accentField.setText(t.getAccentColor());
            logoField.setText(t.getLogoPath() == null ? "" : t.getLogoPath());
            varModel.setRowCount(0);
            t.getVariables().forEach((k, v) -> varModel.addRow(new Object[]{k, v}));
        } finally {
            loading = false;
        }
        if (!blockModel.isEmpty()) {
            blockList.setSelectedIndex(0);
        }
        showBlock();
        applyReadOnly();
        schedulePreview();
    }

    private void showBlock() {
        TzBlock b = blockList.getSelectedValue();
        loading = true;
        try {
            boolean has = b != null;
            for (var en : rowTypes.entrySet()) {
                en.getKey().setVisible(has && en.getValue().contains(b.getType())
                        && rowExtra.getOrDefault(en.getKey(), x -> true).test(b));
            }
            typeCombo.setEnabled(has);
            enabledBox.setEnabled(has);
            if (!has) {
                return;
            }
            typeCombo.setSelectedItem(b.getType());
            enabledBox.setSelected(b.isEnabled());
            titleField.setText(b.getTitle());
            levelSpin.setValue(b.getLevel());
            textArea.setText(b.getText());
            bulletsBox.setSelected(b.isBullets());
            sourceCombo.setSelectedItem(b.getSource());
            for (TzBlock.Column c : TzBlock.Column.values()) {
                columnBoxes.get(c).setSelected(b.getColumns().contains(c));
            }
            imageCombo.setSelectedItem(b.getImage());
            imagePathField.setText(b.getImagePath() == null ? "" : b.getImagePath());
            widthSpin.setValue(b.getImageWidthPercent());
            autoLayoutBox.setSelected(b.isImageAutoLayout());
            notesArea.setText(String.join("\n", b.getNotes()));
            contentBox.setSelected(b.isPreviewContent());
            timeSpin.setValue(b.getPreviewTimeSec());
            shotWidthSpin.setValue(b.getPreviewWidthPx());
            cameraCombo.removeAllItems();
            com.vjstb.ledscheme.service.tz.TzShotProvider sp = com.vjstb.ledscheme.service.tz.TzShotProvider.Registry.current();
            if (sp != null) {
                for (String n : sp.cameraNames()) {
                    cameraCombo.addItem(n);
                }
            }
            cameraCombo.setSelectedItem(b.getPreviewCamera());
            cameraCombo.getEditor().setItem(b.getPreviewCamera());
        } finally {
            loading = false;
        }
    }

    private void changed() {
        dirty = true;
        schedulePreview();
    }

    private void schedulePreview() {
        previewTimer.restart();
    }

    // ---- превью и экспорт ----

    private TzDataSource dataSource() {
        Scene scene = model.getCurrentScene();
        if (scene == null) {
            return new TzDataSource() {
                @Override
                public List<Item> items(TzBlock.Source s) {
                    return List.of();
                }

                @Override
                public BufferedImage mask(TzBlock.Source s, Item i, int m) {
                    return null;
                }

                @Override
                public BufferedImage canvasPlan(int m) {
                    return null;
                }

                @Override
                public Map<String, String> builtinVariables() {
                    return Map.of("date", java.time.LocalDate.now().toString());
                }
            };
        }
        return new SceneTzDataSource(model, scene, settings);
    }

    /** Кадры 3D-превью для живого просмотра: рендер дорогой, поэтому повторяется только по кнопке «Обновить превью». */
    private final Map<String, BufferedImage> shotCache = new java.util.concurrent.ConcurrentHashMap<>();

    /** Источник данных для живого превью: 3D-кадры берутся из кэша и рисуются уменьшенными (≤ 640 px). */
    private final class CachedShotSource implements TzDataSource {
        private final TzDataSource d;

        CachedShotSource(TzDataSource d) {
            this.d = d;
        }

        @Override
        public List<Item> items(TzBlock.Source s) {
            return d.items(s);
        }

        @Override
        public BufferedImage mask(TzBlock.Source s, Item i, int m) {
            return d.mask(s, i, m);
        }

        @Override
        public BufferedImage canvasPlan(int m) {
            return d.canvasPlan(m);
        }

        @Override
        public BufferedImage preview3d(String cam, boolean content, double t, int w) {
            int pw = Math.min(w, 640);
            String key = cam + "|" + content + "|" + t + "|" + pw;
            BufferedImage hit = shotCache.get(key);
            if (hit != null) {
                return hit;
            }
            BufferedImage img = d.preview3d(cam, content, t, pw);
            if (img != null) {
                shotCache.put(key, img);
            }
            return img;
        }

        @Override
        public List<String> warnings() {
            return d.warnings();
        }

        @Override
        public Map<String, String> builtinVariables() {
            return d.builtinVariables();
        }
    }

    private void renderPreview() {
        final long seq = ++previewSeq;
        final TzTemplate t = current().copy();
        final TzDataSource data = new CachedShotSource(dataSource());
        status.setText(model.getCurrentScene() == null ? UiText.get("sceneMediaUi", "brief.noScene") : UiText.get("sceneMediaUi", "brief.refreshing"));
        new SwingWorker<String[], Void>() {
            @Override
            protected String[] doInBackground() throws Exception {
                TzDocument doc = TzDocumentBuilder.build(t, data);
                File dir = Files.createTempDirectory("tz-preview").toFile();
                dir.deleteOnExit();
                return new String[]{TzHtmlPreview.toHtml(doc, dir), String.join(" ", data.warnings())};
            }

            @Override
            protected void done() {
                if (seq != previewSeq) {
                    return; // пока строилось, правка пошла дальше
                }
                try {
                    String[] r = get();
                    java.awt.Point pos = ((JScrollPane) preview.getParent().getParent()).getViewport().getViewPosition();
                    preview.setText(r[0]);
                    SwingUtilities.invokeLater(() -> ((JScrollPane) preview.getParent().getParent()).getViewport().setViewPosition(pos));
                    status.setText(!r[1].isBlank() ? r[1] : model.getCurrentScene() == null
                            ? UiText.get("sceneMediaUi", "brief.noScene") : " ");
                } catch (Exception ex) {
                    status.setText(UiText.get("sceneMediaUi", "brief.previewFailed", ex.getMessage()));
                }
            }
        }.execute();
    }

    private void exportFile(boolean pdf) {
        final String ext = pdf ? ".pdf" : ".docx";
        JFileChooser fc = new JFileChooser();
        Scene scene = model.getCurrentScene();
        boolean english = settings != null && settings.getSettings().isEnglishExportNames();
        String base = OutputPaths.term(english, "ТЗ на контент", "Content brief") + (scene != null ? " " + scene.getName() : "");
        String root = settings != null ? settings.activeProfile().getExportRootFolder() : null;
        if (root != null && new File(root).isDirectory()) {
            fc.setCurrentDirectory(new File(root));
        }
        fc.setSelectedFile(new File(OutputPaths.name(base, english) + ext));
        fc.setFileFilter(pdf ? new javax.swing.filechooser.FileNameExtensionFilter(UiText.get("sceneMediaUi", "brief.pdfFilter"), "pdf")
                : new javax.swing.filechooser.FileNameExtensionFilter(UiText.get("sceneMediaUi", "brief.docxFilter"), "docx"));
        if (fc.showSaveDialog(this) != JFileChooser.APPROVE_OPTION) {
            return;
        }
        File target = fc.getSelectedFile();
        if (!target.getName().toLowerCase().endsWith(ext)) {
            target = new File(target.getPath() + ext);
        }
        final File out = target;
        final TzTemplate t = current().copy();
        final TzDataSource data = dataSource();
        status.setText(UiText.get("sceneMediaUi", "brief.building"));
        new SwingWorker<Void, Void>() {
            @Override
            protected Void doInBackground() throws Exception {
                TzDocument built = TzDocumentBuilder.build(t, data);
                if (pdf) {
                    TzPdfWriter.write(built, out);
                } else {
                    TzDocxWriter.write(built, out);
                }
                return null;
            }

            @Override
            protected void done() {
                try {
                    get();
                    status.setText(UiText.get("sceneMediaUi", "brief.saved", out.getPath()));
                } catch (Exception ex) {
                    status.setText(" ");
                    JOptionPane.showMessageDialog(TzEditorDialog.this, UiText.get("sceneMediaUi", "brief.writeFailed", ex.getCause() != null ? ex.getCause().getMessage() : ex.getMessage()),
                            UiText.get("sceneMediaUi", "brief.title"), JOptionPane.ERROR_MESSAGE);
                }
            }
        }.execute();
    }

    private void saveTemplates() {
        try {
            store.save(templates);
            dirty = false;
            status.setText(UiText.get("sceneMediaUi", "brief.templatesSaved"));
        } catch (IOException ex) {
            JOptionPane.showMessageDialog(this, UiText.get("sceneMediaUi", "brief.saveFailed", ex.getMessage()), UiText.get("sceneMediaUi", "brief.title"),
                    JOptionPane.ERROR_MESSAGE);
        }
    }

    @Override
    public void dispose() {
        if (dirty) {
            int r = JOptionPane.showConfirmDialog(this, UiText.get("sceneMediaUi", "brief.saveChanges"), UiText.get("sceneMediaUi", "brief.title"),
                    JOptionPane.YES_NO_OPTION);
            if (r == JOptionPane.YES_OPTION) {
                saveTemplates();
            }
        }
        previewTimer.stop();
        previewSeq++;
        if (modelListener != null) {
            model.removeListener(modelListener);
        }
        super.dispose();
    }

    // ---- подписи ----

    private static String typeName(TzBlock.Type t) {
        return switch (t) {
            case HEADING -> UiText.get("sceneMediaUi", "brief.type.heading");
            case TEXT -> UiText.get("sceneMediaUi", "brief.type.text");
            case TABLE -> UiText.get("sceneMediaUi", "brief.type.table");
            case IMAGE -> UiText.get("sceneMediaUi", "brief.type.picture");
            case KEY_VALUE -> UiText.get("sceneMediaUi", "brief.type.keyValue");
            case FILE_NAMING -> UiText.get("sceneMediaUi", "brief.type.fileNaming");
            case PAGE_BREAK -> UiText.get("sceneMediaUi", "brief.type.pageBreak");
        };
    }

    private static String sourceName(TzBlock.Source s) {
        return switch (s) {
            case SCREENS -> UiText.get("sceneMediaUi", "brief.source.screens");
            case SURFACES -> UiText.get("sceneMediaUi", "brief.source.surfaces");
            case CANVASES -> UiText.get("sceneMediaUi", "brief.source.canvases");
        };
    }

    private static String imageName(TzBlock.Image i) {
        return switch (i) {
            case MASK -> UiText.get("sceneMediaUi", "brief.image.mask");
            case CANVAS_PLAN -> UiText.get("sceneMediaUi", "brief.image.canvasPlan");
            case FILE -> UiText.get("sceneMediaUi", "brief.image.file");
            case PREVIEW_3D -> UiText.get("sceneMediaUi", "brief.image.scene");
        };
    }

    private static String blockLabel(TzBlock b) {
        String detail = switch (b.getType()) {
            case HEADING, KEY_VALUE, FILE_NAMING -> b.getTitle();
            case TABLE -> (b.getTitle().isBlank() ? sourceName(b.getSource()) : b.getTitle());
            case IMAGE -> b.getTitle().isBlank() ? imageName(b.getImage()) : b.getTitle();
            case TEXT -> b.getText().replaceAll("\\s+", " ");
            case PAGE_BREAK -> "";
        };
        if (detail.length() > 34) {
            detail = detail.substring(0, 33) + "…";
        }
        return typeName(b.getType()) + (detail.isBlank() ? "" : ": " + detail);
    }

    @Override
    public String toString() {
        return "TzEditorDialog";
    }
}
