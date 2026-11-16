package com.vjstb.ledscheme.ui;

import com.vjstb.ledscheme.model.ContentCanvas;
import com.vjstb.ledscheme.model.ContentFit;
import com.vjstb.ledscheme.model.ContentLayer;
import com.vjstb.ledscheme.model.Scene;
import com.vjstb.ledscheme.service.AppModel;
import com.vjstb.ledscheme.service.content.ContentLibrary;
import java.awt.BorderLayout;
import java.awt.Component;
import java.awt.FlowLayout;
import java.awt.event.FocusAdapter;
import java.awt.event.FocusEvent;
import java.io.File;
import java.util.List;
import java.util.function.Supplier;
import javax.swing.BorderFactory;
import javax.swing.DefaultListCellRenderer;
import javax.swing.DefaultListModel;
import javax.swing.JButton;
import javax.swing.JCheckBox;
import javax.swing.JComboBox;
import javax.swing.JFileChooser;
import javax.swing.JLabel;
import javax.swing.JList;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JSpinner;
import javax.swing.JTextField;
import javax.swing.ListSelectionModel;
import javax.swing.SpinnerNumberModel;
import javax.swing.SwingUtilities;
import javax.swing.filechooser.FileNameExtensionFilter;

/**
 * Панель слоёв контента сцены («Маппинг», v3.0, {@code docs/next-version/MAPPING.md}): список слоёв сверху вниз как на
 * таймлайне (верхний слой первым — он перекрывает нижние), кнопки «добавить / удалить / выше / ниже» и форма выбранного
 * слоя: название, файл, канвас, вписывание, непрозрачность, начало на таймлайне, видимость, зацикливание. Сама ничего не
 * хранит — правит {@link ContentLayer} через {@link AppModel} (каждая правка отменяется Ctrl+Z) и перечитывается по
 * сигналу модели. Используется в редакторе канваса и в этапе «3D-сцена».
 */
public class ContentLayersPanel extends JPanel {

    private static File lastDir;

    private final AppModel model;
    private final Supplier<ContentCanvas> preferredCanvas;
    private final DefaultListModel<ContentLayer> listModel = new DefaultListModel<>();
    private final JList<ContentLayer> list = new JList<>(listModel);
    private final JTextField nameField = new JTextField();
    private final JComboBox<ContentCanvas> canvasCombo = new JComboBox<>();
    private final JComboBox<ContentFit> fitCombo = new JComboBox<>(ContentFit.values());
    private final JComboBox<com.vjstb.ledscheme.model.ContentProjection> projectionCombo =
            new JComboBox<>(new com.vjstb.ledscheme.model.ContentProjection[]{
                    com.vjstb.ledscheme.model.ContentProjection.CANVAS, com.vjstb.ledscheme.model.ContentProjection.MAPPING});
    private final JComboBox<com.vjstb.ledscheme.model.ContentMapping> mappingCombo = new JComboBox<>();
    private final JSpinner opacitySpin = new JSpinner(new SpinnerNumberModel(100, 0, 100, 5));
    private final JSpinner startSpin = new JSpinner(new SpinnerNumberModel(0.0, 0.0, 3600.0, 0.5));
    private final JSpinner durationSpin = new JSpinner(new SpinnerNumberModel(0.0, 0.0, 3600.0, 0.5));
    private final JSpinner trimSpin = new JSpinner(new SpinnerNumberModel(0.0, 0.0, 3600.0, 0.5));
    private final JCheckBox visibleCheck = new JCheckBox("Показывать слой");
    private final JCheckBox loopCheck = new JCheckBox("Зацикливать (GIF/видео)");
    private final JButton fileBtn = new JButton("Файл");
    private final JLabel statusLabel = new JLabel(" ");
    private boolean syncing;
    private MappingEditorDialog mappingDialog;
    private final com.vjstb.ledscheme.settings.SettingsManager settings;

    /** @param preferredCanvas канвас, на который выводится новый слой (например, выбранный в редакторе); может вернуть {@code null} */
    public ContentLayersPanel(AppModel model, Supplier<ContentCanvas> preferredCanvas) {
        this(model, preferredCanvas, null);
    }

    /** {@code settings} нужны окну маппингов для опорного изображения (маска канваса); {@code null} — без опоры. */
    public ContentLayersPanel(AppModel model, Supplier<ContentCanvas> preferredCanvas,
                              com.vjstb.ledscheme.settings.SettingsManager settings) {
        super(new BorderLayout(0, 6));
        this.model = model;
        this.settings = settings;
        this.preferredCanvas = preferredCanvas != null ? preferredCanvas : () -> null;
        setBorder(BorderFactory.createEmptyBorder(6, 6, 6, 6));

        list.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        list.setVisibleRowCount(5);
        list.setCellRenderer(new DefaultListCellRenderer() {
            @Override
            public Component getListCellRendererComponent(JList<?> l, Object value, int index, boolean sel, boolean focus) {
                ContentLayer layer = (ContentLayer) value;
                String text = (layer.isVisible() ? "" : "(скрыт) ") + layerName(layer) + " → " + canvasName(layer);
                return super.getListCellRendererComponent(l, text, index, sel, focus);
            }
        });
        list.addListSelectionListener(e -> {
            if (!e.getValueIsAdjusting() && !syncing) {
                syncForm();
            }
        });

        JButton add = new JButton("+ Слой");
        add.setToolTipText("Добавить файл контента (PNG, JPG, WebP, BMP, GIF) слоем поверх остальных");
        add.addActionListener(e -> onAdd());
        JButton del = new JButton("✕");
        del.setToolTipText("Удалить слой");
        del.addActionListener(e -> {
            ContentLayer l = list.getSelectedValue();
            if (l != null) {
                model.deleteContentLayer(l);
            }
        });
        JButton up = new JButton("↑");
        up.setToolTipText("Выше (перекрывает нижние слои)");
        up.addActionListener(e -> move(1));
        JButton down = new JButton("↓");
        down.setToolTipText("Ниже");
        down.addActionListener(e -> move(-1));
        JPanel btns = new JPanel(new FlowLayout(FlowLayout.LEFT, 4, 0));
        btns.add(add);
        btns.add(del);
        btns.add(up);
        btns.add(down);

        JPanel top = new JPanel(new BorderLayout(0, 4));
        top.add(new JLabel("Слои контента (верхний — первый)"), BorderLayout.NORTH);
        top.add(new JScrollPane(list), BorderLayout.CENTER);
        top.add(btns, BorderLayout.SOUTH);
        add(top, BorderLayout.NORTH);

        JPanel form = UiKit.vbox();
        form.add(UiKit.formRow("Название", nameField));
        form.add(UiKit.formRow("Файл", fileBtn));
        form.add(UiKit.formRow("Проекция", projectionCombo));
        form.add(UiKit.formRow("Канвас", canvasCombo));
        form.add(UiKit.formRow("Маппинг", mappingCombo));
        JButton editMappingsBtn = new JButton("Маппинги (создать и править)");
        editMappingsBtn.setToolTipText("Маппинги создаются и правятся только в отдельном окне");
        editMappingsBtn.addActionListener(e -> {
            if (mappingDialog == null) {
                mappingDialog = new MappingEditorDialog(SwingUtilities.getWindowAncestor(this), model, settings);
            }
            ContentLayer l = list.getSelectedValue();
            mappingDialog.open(l != null ? l.getMappingId() : null);
        });
        form.add(editMappingsBtn);
        form.add(UiKit.formRow("Вписывание", fitCombo));
        form.add(UiKit.formRow("Непрозрачность, %", opacitySpin));
        form.add(UiKit.formRow("Начало, с", startSpin));
        durationSpin.setToolTipText("Длина клипа на таймлайне; 0 — до конца таймлайна");
        form.add(UiKit.formRow("Длительность, с (0 = до конца)", durationSpin));
        trimSpin.setToolTipText("Сколько секунд начала файла пропущено");
        form.add(UiKit.formRow("Обрезка начала, с", trimSpin));
        form.add(visibleCheck);
        form.add(loopCheck);
        statusLabel.setForeground(Palette.WARN);
        form.add(statusLabel);
        add(form, BorderLayout.CENTER);

        canvasCombo.setRenderer(new DefaultListCellRenderer() {
            @Override
            public Component getListCellRendererComponent(JList<?> l, Object value, int index, boolean sel, boolean focus) {
                return super.getListCellRendererComponent(l,
                        value instanceof ContentCanvas c ? c.getName() + " (" + c.getWidthPx() + "×" + c.getHeightPx() + ")" : "—",
                        index, sel, focus);
            }
        });

        mappingCombo.setRenderer(new DefaultListCellRenderer() {
            @Override
            public Component getListCellRendererComponent(JList<?> l, Object value, int index, boolean sel, boolean focus) {
                return super.getListCellRendererComponent(l,
                        value instanceof com.vjstb.ledscheme.model.ContentMapping m ? m.getName() : "— не выбран —",
                        index, sel, focus);
            }
        });
        projectionCombo.setToolTipText("<html>По канвасу — экран берёт свой участок канваса;<br>по маске — файл целиком "
                + "на каждый экран;<br>по маппингу — участки контента для экранов задаёт маппинг.</html>");
        projectionCombo.addActionListener(e -> edit("Проекция слоя контента",
                l -> l.setProjection((com.vjstb.ledscheme.model.ContentProjection) projectionCombo.getSelectedItem())));
        mappingCombo.addActionListener(e -> edit("Маппинг слоя контента", l -> {
            com.vjstb.ledscheme.model.ContentMapping m = (com.vjstb.ledscheme.model.ContentMapping) mappingCombo.getSelectedItem();
            l.setMappingId(m != null ? m.getId() : null);
        }));
        for (JSpinner sp : new JSpinner[]{opacitySpin, startSpin, durationSpin, trimSpin}) {
            MathFields.enableExpressions(sp); // поля чисел принимают выражения, как везде в приложении
        }
        nameField.addActionListener(e -> commitName());
        nameField.addFocusListener(new FocusAdapter() {
            @Override
            public void focusLost(FocusEvent e) {
                commitName();
            }
        });
        fileBtn.addActionListener(e -> onChooseFile());
        canvasCombo.addActionListener(e -> edit("Канвас слоя контента", l -> {
            ContentCanvas c = (ContentCanvas) canvasCombo.getSelectedItem();
            l.setCanvasId(c != null ? c.getId() : null);
        }));
        fitCombo.addActionListener(e -> edit("Вписывание слоя контента", l -> l.setFit((ContentFit) fitCombo.getSelectedItem())));
        opacitySpin.addChangeListener(e -> edit("Непрозрачность слоя контента",
                l -> l.setOpacity(((Number) opacitySpin.getValue()).intValue())));
        startSpin.addChangeListener(e -> edit("Начало слоя контента",
                l -> l.setStartSec(((Number) startSpin.getValue()).doubleValue())));
        durationSpin.addChangeListener(e -> edit("Длительность слоя контента",
                l -> l.setDurationSec(((Number) durationSpin.getValue()).doubleValue())));
        trimSpin.addChangeListener(e -> edit("Обрезка слоя контента",
                l -> l.setTrimInSec(((Number) trimSpin.getValue()).doubleValue())));
        visibleCheck.addActionListener(e -> edit("Видимость слоя контента", l -> l.setVisible(visibleCheck.isSelected())));
        loopCheck.addActionListener(e -> edit("Зацикливание слоя контента", l -> l.setLoop(loopCheck.isSelected())));

        model.addListener(() -> SwingUtilities.invokeLater(this::refresh));
        refresh();
    }

    private String layerName(ContentLayer l) {
        return l.getName().isBlank() ? new File(l.getSourcePath()).getName() : l.getName();
    }

    private String canvasName(ContentLayer l) {
        if (l.getProjection() == com.vjstb.ledscheme.model.ContentProjection.MASK) {
            return "по маске";
        }
        Scene s = model.getCurrentScene();
        if (l.getProjection() == com.vjstb.ledscheme.model.ContentProjection.MAPPING) {
            com.vjstb.ledscheme.model.ContentMapping m = s != null ? s.contentMappingById(l.getMappingId()) : null;
            return m != null ? "маппинг «" + m.getName() + "»" : "маппинг не выбран";
        }
        if (s != null) {
            for (ContentCanvas c : s.getCanvases()) {
                if (c.getId().equals(l.getCanvasId())) {
                    return c.getName();
                }
            }
        }
        return "без канваса";
    }

    /** Перечитать слои и канвасы сцены; выбранный слой сохраняется по id. */
    public void refresh() {
        String keep = list.getSelectedValue() != null ? list.getSelectedValue().getId() : null;
        syncing = true;
        try {
            listModel.clear();
            List<ContentLayer> layers = model.contentLayers();
            for (int i = layers.size() - 1; i >= 0; i--) { // верхний слой первым
                listModel.addElement(layers.get(i));
            }
            int sel = -1;
            for (int i = 0; i < listModel.size(); i++) {
                if (listModel.get(i).getId().equals(keep)) {
                    sel = i;
                }
            }
            if (sel < 0 && !listModel.isEmpty()) {
                sel = 0;
            }
            if (sel >= 0) {
                list.setSelectedIndex(sel);
            }
            canvasCombo.removeAllItems();
            Scene s = model.getCurrentScene();
            if (s != null) {
                for (ContentCanvas c : s.getCanvases()) {
                    canvasCombo.addItem(c);
                }
            }
        } finally {
            syncing = false;
        }
        syncForm();
    }

    private void syncForm() {
        ContentLayer l = list.getSelectedValue();
        syncing = true;
        try {
            boolean has = l != null;
            for (Component c : new Component[]{nameField, fileBtn, projectionCombo, fitCombo, opacitySpin, startSpin,
                    durationSpin, trimSpin, visibleCheck, loopCheck}) {
                c.setEnabled(has);
            }
            canvasCombo.setEnabled(has && l.getProjection() == com.vjstb.ledscheme.model.ContentProjection.CANVAS);
            mappingCombo.setEnabled(has && l.getProjection() == com.vjstb.ledscheme.model.ContentProjection.MAPPING);
            Scene sc = model.getCurrentScene();
            mappingCombo.removeAllItems();
            mappingCombo.addItem(null);
            if (sc != null) {
                for (com.vjstb.ledscheme.model.ContentMapping m : sc.getContentMappings()) {
                    mappingCombo.addItem(m);
                }
            }
            statusLabel.setText(" ");
            if (!has) {
                return;
            }
            nameField.setText(l.getName());
            fileBtn.setText(l.getSourcePath().isBlank() ? "Файл" : new File(l.getSourcePath()).getName());
            fileBtn.setToolTipText(l.getSourcePath());
            canvasCombo.setSelectedItem(null);
            for (int i = 0; i < canvasCombo.getItemCount(); i++) {
                if (canvasCombo.getItemAt(i).getId().equals(l.getCanvasId())) {
                    canvasCombo.setSelectedIndex(i);
                }
            }
            // «По маске» заменён Direct-маппингом: у старого слоя выбор пуст, статус подсказывает, что сделать
            projectionCombo.setSelectedItem(l.getProjection() == com.vjstb.ledscheme.model.ContentProjection.MASK
                    ? null : l.getProjection());
            mappingCombo.setSelectedItem(sc != null ? sc.contentMappingById(l.getMappingId()) : null);
            fitCombo.setSelectedItem(l.getFit());
            opacitySpin.setValue(l.getOpacity());
            startSpin.setValue(l.getStartSec());
            durationSpin.setValue(l.getDurationSec());
            trimSpin.setValue(l.getTrimInSec());
            visibleCheck.setSelected(l.isVisible());
            loopCheck.setSelected(l.isLoop());
            ContentLibrary lib = model.contentLibrary();
            if (lib.get(l.getSourcePath()) == null) {
                statusLabel.setText(wrap(lib.errorFor(l.getSourcePath())));
            } else if (l.getProjection() == com.vjstb.ledscheme.model.ContentProjection.MASK) {
                statusLabel.setText(wrap("Режим «по маске» заменён: выберите «По маппингу» и Direct-маппинг"));
            }
        } finally {
            syncing = false;
        }
    }

    /** Длинное сообщение переносится по словам в 280 px, иначе растягивает всё окно. */
    private static String wrap(String text) {
        String t = text == null ? "" : text.replace("&", "&amp;").replace("<", "&lt;");
        if (t.length() > 400) {
            t = t.substring(0, 400) + "…";
        }
        return "<html><body style='width:280px'>" + t + "</body></html>";
    }

    private void edit(String label, java.util.function.Consumer<ContentLayer> change) {
        ContentLayer l = list.getSelectedValue();
        if (syncing || l == null) {
            return;
        }
        model.updateContentLayer(l, label, () -> change.accept(l));
    }

    private void commitName() {
        ContentLayer l = list.getSelectedValue();
        if (syncing || l == null || nameField.getText().equals(l.getName())) {
            return;
        }
        edit("Название слоя контента", x -> x.setName(nameField.getText().trim()));
    }

    private void move(int delta) {
        ContentLayer l = list.getSelectedValue();
        if (l != null) {
            model.moveContentLayer(l, delta);
        }
    }

    private static File chooseFile(Component parent) {
        JFileChooser fc = new JFileChooser(lastDir);
        fc.setDialogTitle("Файл контента");
        fc.setFileFilter(new FileNameExtensionFilter("Картинки, GIF и видео (до 60 с)", ContentLibrary.allExtensions()));
        if (fc.showOpenDialog(parent) != JFileChooser.APPROVE_OPTION) {
            return null;
        }
        lastDir = fc.getCurrentDirectory();
        return fc.getSelectedFile();
    }

    private File chooseFile() {
        return chooseFile(this);
    }

    /** «+ Слой…»: выбор файла и новый слой поверх остальных на выбранном (или первом) канвасе; {@code null} — отмена. */
    public static ContentLayer addFromChooser(Component parent, AppModel model, Supplier<ContentCanvas> preferred) {
        Scene s = model.getCurrentScene();
        if (s == null || s.getCanvases().isEmpty()) {
            JOptionPane.showMessageDialog(parent, "Сначала создайте канвас на этапе «Генерация масок»", "Нет канваса",
                    JOptionPane.WARNING_MESSAGE);
            return null;
        }
        File f = chooseFile(parent);
        if (f == null) {
            return null;
        }
        ContentCanvas c = preferred != null ? preferred.get() : null;
        if (c == null || !s.getCanvases().contains(c)) {
            c = s.getCanvases().get(0);
        }
        return model.addContentLayer(f.getAbsolutePath(), c.getId());
    }

    private void onAdd() {
        ContentLayer layer = addFromChooser(this, model, preferredCanvas);
        if (layer != null) {
            select(layer);
        }
    }

    /** Выбрать слой в списке панели (например, по клику в таймлайне). */
    public void selectLayer(ContentLayer layer) {
        if (layer != null) {
            select(layer);
        }
    }

    private void onChooseFile() {
        ContentLayer l = list.getSelectedValue();
        if (l == null) {
            return;
        }
        File f = chooseFile();
        if (f != null) {
            model.updateContentLayer(l, "Файл слоя контента", () -> l.setSourcePath(f.getAbsolutePath()));
        }
    }

    private void select(ContentLayer layer) {
        for (int i = 0; i < listModel.size(); i++) {
            if (listModel.get(i).getId().equals(layer.getId())) {
                list.setSelectedIndex(i);
            }
        }
    }
}
