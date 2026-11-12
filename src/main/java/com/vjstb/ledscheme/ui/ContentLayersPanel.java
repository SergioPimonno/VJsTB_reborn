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
    private final JSpinner opacitySpin = new JSpinner(new SpinnerNumberModel(100, 0, 100, 5));
    private final JSpinner startSpin = new JSpinner(new SpinnerNumberModel(0.0, 0.0, 3600.0, 0.5));
    private final JCheckBox visibleCheck = new JCheckBox("Показывать слой");
    private final JCheckBox loopCheck = new JCheckBox("Зацикливать (GIF/видео)");
    private final JButton fileBtn = new JButton("Файл…");
    private final JLabel statusLabel = new JLabel(" ");
    private boolean syncing;

    /** @param preferredCanvas канвас, на который выводится новый слой (например, выбранный в редакторе); может вернуть {@code null} */
    public ContentLayersPanel(AppModel model, Supplier<ContentCanvas> preferredCanvas) {
        super(new BorderLayout(0, 6));
        this.model = model;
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

        JButton add = new JButton("+ Слой…");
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
        form.add(UiKit.formRow("Канвас", canvasCombo));
        form.add(UiKit.formRow("Вписывание", fitCombo));
        form.add(UiKit.formRow("Непрозрачность, %", opacitySpin));
        form.add(UiKit.formRow("Начало, с", startSpin));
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
        visibleCheck.addActionListener(e -> edit("Видимость слоя контента", l -> l.setVisible(visibleCheck.isSelected())));
        loopCheck.addActionListener(e -> edit("Зацикливание слоя контента", l -> l.setLoop(loopCheck.isSelected())));

        model.addListener(() -> SwingUtilities.invokeLater(this::refresh));
        refresh();
    }

    private String layerName(ContentLayer l) {
        return l.getName().isBlank() ? new File(l.getSourcePath()).getName() : l.getName();
    }

    private String canvasName(ContentLayer l) {
        Scene s = model.getCurrentScene();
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
            for (Component c : new Component[]{nameField, fileBtn, canvasCombo, fitCombo, opacitySpin, startSpin,
                    visibleCheck, loopCheck}) {
                c.setEnabled(has);
            }
            statusLabel.setText(" ");
            if (!has) {
                return;
            }
            nameField.setText(l.getName());
            fileBtn.setText(l.getSourcePath().isBlank() ? "Файл…" : new File(l.getSourcePath()).getName());
            fileBtn.setToolTipText(l.getSourcePath());
            canvasCombo.setSelectedItem(null);
            for (int i = 0; i < canvasCombo.getItemCount(); i++) {
                if (canvasCombo.getItemAt(i).getId().equals(l.getCanvasId())) {
                    canvasCombo.setSelectedIndex(i);
                }
            }
            fitCombo.setSelectedItem(l.getFit());
            opacitySpin.setValue(l.getOpacity());
            startSpin.setValue(l.getStartSec());
            visibleCheck.setSelected(l.isVisible());
            loopCheck.setSelected(l.isLoop());
            ContentLibrary lib = model.contentLibrary();
            if (lib.get(l.getSourcePath()) == null) {
                statusLabel.setText(lib.errorFor(l.getSourcePath()));
            }
        } finally {
            syncing = false;
        }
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

    private File chooseFile() {
        JFileChooser fc = new JFileChooser(lastDir);
        fc.setDialogTitle("Файл контента");
        fc.setFileFilter(new FileNameExtensionFilter("Картинки и GIF", ContentLibrary.IMAGE_EXTENSIONS));
        if (fc.showOpenDialog(this) != JFileChooser.APPROVE_OPTION) {
            return null;
        }
        lastDir = fc.getCurrentDirectory();
        return fc.getSelectedFile();
    }

    private void onAdd() {
        Scene s = model.getCurrentScene();
        if (s == null || s.getCanvases().isEmpty()) {
            JOptionPane.showMessageDialog(this, "Сначала создайте канвас на этапе «Генерация масок»", "Нет канваса",
                    JOptionPane.WARNING_MESSAGE);
            return;
        }
        File f = chooseFile();
        if (f == null) {
            return;
        }
        ContentCanvas c = preferredCanvas.get();
        if (c == null || !s.getCanvases().contains(c)) {
            c = s.getCanvases().get(0);
        }
        ContentLayer layer = model.addContentLayer(f.getAbsolutePath(), c.getId());
        select(layer);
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
