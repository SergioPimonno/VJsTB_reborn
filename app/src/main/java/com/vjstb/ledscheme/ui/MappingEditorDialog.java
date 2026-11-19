package com.vjstb.ledscheme.ui;

import com.vjstb.ledscheme.i18n.UiText;
import com.vjstb.ledscheme.model.ContentCanvas;
import com.vjstb.ledscheme.model.ContentLayer;
import com.vjstb.ledscheme.model.ContentMapping;
import com.vjstb.ledscheme.model.MappingRect;
import com.vjstb.ledscheme.model.Scene;
import com.vjstb.ledscheme.model.Screen;
import com.vjstb.ledscheme.service.AppModel;
import com.vjstb.ledscheme.service.content.ContentSource;
import java.awt.BasicStroke;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Component;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Font;
import java.awt.FontMetrics;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.Window;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.awt.geom.Rectangle2D;
import java.awt.image.BufferedImage;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import javax.swing.BorderFactory;
import javax.swing.DefaultListCellRenderer;
import javax.swing.DefaultListModel;
import javax.swing.JButton;
import javax.swing.JCheckBox;
import javax.swing.JComboBox;
import javax.swing.JDialog;
import javax.swing.JLabel;
import javax.swing.JList;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JSpinner;
import javax.swing.ListSelectionModel;
import javax.swing.SpinnerNumberModel;
import javax.swing.SwingUtilities;

/**
 * Редактор маппингов («Маппинг», v3.0, {@code docs/next-version/MAPPING.md}, волна М2): слева список маппингов сцены,
 * в центре «страница» контента (кадр файла слоя, а если файла нет — серая сетка 16:9), на которой каждый экран или
 * плоскость нарисован прямоугольником участка-источника: перетаскивание, растягивание за углы, Shift — прилипание к
 * краям/середине/другим прямоугольникам. Справа карточка выбранного вхождения (экран, участок в %, поворот, зеркало).
 * Один экран может входить несколько раз. Каждая правка — одна запись отмены (Ctrl+Z).
 */
public class MappingEditorDialog extends JDialog {

    private static final double MIN_SIZE = 0.01;

    private final AppModel model;
    private final com.vjstb.ledscheme.settings.SettingsManager settings;
    private final DefaultListModel<ContentMapping> listModel = new DefaultListModel<>();
    private final JList<ContentMapping> list = new JList<>(listModel);
    private final PageCanvas canvas = new PageCanvas();
    private final JComboBox<Screen> screenCombo = new JComboBox<>();
    private final JSpinner xSpin = pct();
    private final JSpinner ySpin = pct();
    private final JSpinner wSpin = pct();
    private final JSpinner hSpin = pct();
    private final JComboBox<Integer> rotCombo = new JComboBox<>(new Integer[]{0, 90, 180, 270});
    private final JCheckBox flipXCheck = new JCheckBox(UiText.get("sceneMediaUi", "mapping.flipX"));
    private final JCheckBox flipYCheck = new JCheckBox(UiText.get("sceneMediaUi", "mapping.flipY"));
    private final JComboBox<Screen> addCombo = new JComboBox<>();
    /** Единицы размеров и положений вхождений: пиксели кадра маппинга (по умолчанию, как в SMODE) или проценты. */
    private static boolean unitPx = true;
    private final JComboBox<String> unitCombo = new JComboBox<>(new String[]{"px", "%"});
    private final OccurrencesModel occModel = new OccurrencesModel();
    private final javax.swing.JTable occTable = new javax.swing.JTable(occModel);
    private final JLabel hint = new JLabel(" ");
    private final JSpinner resW = new JSpinner(new SpinnerNumberModel(1920, 1, 30000, 1));
    private final JSpinner resH = new JSpinner(new SpinnerNumberModel(1080, 1, 30000, 1));
    private final JComboBox<Ref> refCombo = new JComboBox<>();
    /** Кеш опорного изображения: ключ (канвас, размеры, размещения) → картинка. */
    private String refKey;
    private BufferedImage refImage;

    /** Вариант опоры в выпадающем списке. */
    private record Ref(String id, String label) {
        @Override
        public String toString() {
            return label;
        }
    }
    private boolean syncing;
    private int selectedRect = -1;

    public MappingEditorDialog(Window owner, AppModel model, com.vjstb.ledscheme.settings.SettingsManager settings) {
        super(owner, UiText.get("sceneMediaUi", "mapping.title"), ModalityType.MODELESS);
        this.model = model;
        this.settings = settings;
        setDefaultCloseOperation(HIDE_ON_CLOSE);
        setSize(1200, 860);
        setLocationRelativeTo(owner);
        setLayout(new BorderLayout(8, 0));
        ((JPanel) getContentPane()).setBorder(BorderFactory.createEmptyBorder(8, 8, 8, 8));

        // окно пополам: сверху список маппингов, страница и карточка, снизу — список вхождений
        JPanel upper = new JPanel(new BorderLayout(8, 0));
        upper.add(buildLeft(), BorderLayout.WEST);
        upper.add(buildCenter(), BorderLayout.CENTER);
        upper.add(buildRight(), BorderLayout.EAST);
        javax.swing.JSplitPane split = new javax.swing.JSplitPane(javax.swing.JSplitPane.VERTICAL_SPLIT, upper, buildOccurrences());
        split.setResizeWeight(0.62);
        split.setContinuousLayout(true);
        add(split, BorderLayout.CENTER);
        bindKeys(canvas, true);
        // Ctrl+Z в этом окне: главное окно ловит отмену, только пока оно активно, а здесь активно оно само
        getRootPane().getInputMap(javax.swing.JComponent.WHEN_IN_FOCUSED_WINDOW)
                .put(javax.swing.KeyStroke.getKeyStroke(java.awt.event.KeyEvent.VK_Z, java.awt.event.InputEvent.CTRL_DOWN_MASK),
                        "mappingUndo");
        getRootPane().getActionMap().put("mappingUndo", new javax.swing.AbstractAction() {
            @Override
            public void actionPerformed(java.awt.event.ActionEvent e) {
                model.undo();
            }
        });
        MathFields.enableExpressions(resW);
        MathFields.enableExpressions(resH);
        unitCombo.setSelectedItem(unitPx ? "px" : "%");
        applyUnits();
        unitCombo.addActionListener(e -> {
            unitPx = "px".equals(unitCombo.getSelectedItem());
            applyUnits();
            syncView();
        });

        model.addListener(() -> SwingUtilities.invokeLater(() -> {
            if (isShowing()) {
                refresh();
            }
        }));
        refresh();
    }

    private static JSpinner pct() {
        return new JSpinner(new SpinnerNumberModel(0.0, -400.0, 400.0, 1.0));
    }

    /** Открыть редактор с выбранным маппингом (или первым). */
    public void open(String mappingId) {
        refresh();
        for (int i = 0; i < listModel.size(); i++) {
            if (listModel.get(i).getId().equals(mappingId)) {
                list.setSelectedIndex(i);
            }
        }
        setVisible(true);
        toFront();
    }

    // ---- построение ----

    private JPanel buildLeft() {
        JPanel p = new JPanel(new BorderLayout(0, 6));
        p.setPreferredSize(new Dimension(230, 100));
        list.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        list.setCellRenderer(new DefaultListCellRenderer() {
            @Override
            public Component getListCellRendererComponent(JList<?> l, Object value, int index, boolean sel, boolean focus) {
                ContentMapping m = (ContentMapping) value;
                return super.getListCellRendererComponent(l,
                        m.getName() + " [" + m.getType().getLabel() + "] (" + m.getRects().size() + ")", index, sel, focus);
            }
        });
        list.addListSelectionListener(e -> {
            if (!e.getValueIsAdjusting() && !syncing) {
                selectedRect = -1;
                syncView();
            }
        });
        p.add(new JLabel(UiText.get("sceneMediaUi", "mapping.list")), BorderLayout.NORTH);
        p.add(new JScrollPane(list), BorderLayout.CENTER);

        JPanel btns = new JPanel(new java.awt.GridLayout(0, 1, 0, 4));
        JButton direct = new JButton(UiText.get("sceneMediaUi", "mapping.addDirect"));
        direct.setToolTipText(UiText.get("sceneMediaUi", "mapping.directHint"));
        direct.addActionListener(e -> {
            if (model.getCurrentScene() != null) {
                select(model.addDirectMapping(null));
            }
        });
        JButton empty = new JButton(UiText.get("sceneMediaUi", "mapping.emptyFeed"));
        empty.addActionListener(e -> {
            if (model.getCurrentScene() != null) {
                select(model.addContentMapping(null));
            }
        });
        JButton full = new JButton(UiText.get("sceneMediaUi", "mapping.fullFeed"));
        full.setToolTipText(UiText.get("sceneMediaUi", "mapping.fullFeedHint"));
        full.addActionListener(e -> {
            if (model.getCurrentScene() != null) {
                select(model.addFullFrameMapping(null));
            }
        });
        btns.add(direct);
        btns.add(empty);
        btns.add(full);
        p.add(btns, BorderLayout.SOUTH);
        list.addMouseListener(new java.awt.event.MouseAdapter() {
            @Override
            public void mousePressed(java.awt.event.MouseEvent e) {
                maybePopup(e);
            }

            @Override
            public void mouseReleased(java.awt.event.MouseEvent e) {
                maybePopup(e);
            }

            private void maybePopup(java.awt.event.MouseEvent e) {
                if (!e.isPopupTrigger()) {
                    return;
                }
                int idx = list.locationToIndex(e.getPoint());
                if (idx >= 0) {
                    list.setSelectedIndex(idx);
                    mappingPopup().show(list, e.getX(), e.getY());
                }
            }
        });
        return p;
    }

    private JPanel buildCenter() {
        JPanel p = new JPanel(new BorderLayout(0, 6));
        JPanel top = new JPanel(new FlowLayout(FlowLayout.LEFT, 6, 0));
        top.add(new JLabel(UiText.get("sceneMediaUi", "mapping.resolutionLabel")));
        top.add(resW);
        top.add(new JLabel("×"));
        top.add(resH);
        JButton fromCanvas = new JButton(UiText.get("sceneMediaUi", "mapping.matchCanvas"));
        fromCanvas.setToolTipText(UiText.get("sceneMediaUi", "mapping.matchCanvasHint"));
        fromCanvas.addActionListener(e -> {
            ContentMapping m = list.getSelectedValue();
            ContentCanvas c = referenceCanvas(m);
            if (m != null && c != null) {
                model.updateContentMapping(m, UiText.get("sceneMediaUi", "mapping.resolution"), () -> {
                    m.setWidthPx(c.getWidthPx());
                    m.setHeightPx(c.getHeightPx());
                });
            }
        });
        top.add(fromCanvas);
        JPanel row2 = new JPanel(new FlowLayout(FlowLayout.LEFT, 6, 0));
        row2.add(new JLabel(UiText.get("sceneMediaUi", "mapping.referenceCanvas")));
        refCombo.setToolTipText(UiText.get("sceneMediaUi", "mapping.referenceHint"));
        row2.add(refCombo);
        resW.addChangeListener(e -> editMapping(UiText.get("sceneMediaUi", "mapping.resolution"),
                m -> m.setWidthPx(((Number) resW.getValue()).intValue())));
        resH.addChangeListener(e -> editMapping(UiText.get("sceneMediaUi", "mapping.resolution"),
                m -> m.setHeightPx(((Number) resH.getValue()).intValue())));
        refCombo.addActionListener(e -> editMapping(UiText.get("sceneMediaUi", "mapping.reference"), m -> {
            Ref r = (Ref) refCombo.getSelectedItem();
            m.setReferenceId(r != null ? r.id() : null);
        }));
        JPanel north = new JPanel(new BorderLayout(0, 4));
        north.add(top, BorderLayout.NORTH);
        north.add(row2, BorderLayout.SOUTH);
        p.add(north, BorderLayout.NORTH);
        p.add(canvas, BorderLayout.CENTER);
        hint.setForeground(Palette.MUTED);
        JPanel south = new JPanel(new BorderLayout(0, 4));
        JPanel viewRow = new JPanel(new FlowLayout(FlowLayout.LEFT, 6, 0));
        JButton fit = new JButton(UiText.get("sceneMediaUi", "mapping.fit"));
        fit.setToolTipText(UiText.get("sceneMediaUi", "mapping.fitHint"));
        fit.addActionListener(e -> canvas.fit());
        JButton one = new JButton("1:1");
        one.setToolTipText(UiText.get("sceneMediaUi", "mapping.actualSizeHint"));
        one.addActionListener(e -> canvas.oneToOne());
        viewRow.add(fit);
        viewRow.add(one);
        viewRow.add(new JLabel(UiText.get("sceneMediaUi", "mapping.shortcuts")));
        JPanel rowsPanel = new JPanel(new BorderLayout(0, 4));
        rowsPanel.add(viewRow, BorderLayout.NORTH);
        JPanel row = new JPanel(new FlowLayout(FlowLayout.LEFT, 6, 0));
        row.add(new JLabel(UiText.get("sceneMediaUi", "mapping.addLabel")));
        addCombo.setRenderer(screenRenderer());
        row.add(addCombo);
        JButton add = new JButton(UiText.get("sceneMediaUi", "mapping.addRegion"));
        add.addActionListener(e -> {
            ContentMapping m = list.getSelectedValue();
            Screen s = (Screen) addCombo.getSelectedItem();
            if (m != null && s != null) {
                model.updateContentMapping(m, UiText.get("sceneMediaUi", "mapping.region"), () -> m.getRects().add(new MappingRect(s.getId(), 0, 0, 1, 1)));
                selectedRect = m.getRects().size() - 1;
            }
        });
        row.add(add);
        JButton dupRect = new JButton(UiText.get("sceneMediaUi", "mapping.duplicateRegion"));
        dupRect.addActionListener(e -> duplicateRect());
        row.add(dupRect);
        JButton delRect = new JButton(UiText.get("sceneMediaUi", "mapping.removeRegion"));
        delRect.addActionListener(e -> deleteRect());
        row.add(delRect);
        JPanel layouts = new JPanel(new FlowLayout(FlowLayout.LEFT, 6, 0));
        layouts.add(new JLabel(UiText.get("sceneMediaUi", "mapping.layoutAll")));
        layouts.add(layoutButton(UiText.get("sceneMediaUi", "mapping.fullFrameAll"), 0));
        layouts.add(layoutButton(UiText.get("sceneMediaUi", "mapping.row"), 1));
        layouts.add(layoutButton(UiText.get("sceneMediaUi", "mapping.column"), 2));
        layouts.add(layoutButton(UiText.get("sceneMediaUi", "mapping.grid"), 3));
        rowsPanel.add(row, BorderLayout.CENTER);
        south.add(rowsPanel, BorderLayout.NORTH);
        south.add(layouts, BorderLayout.CENTER);
        south.add(hint, BorderLayout.SOUTH);
        p.add(south, BorderLayout.SOUTH);
        return p;
    }

    private JButton layoutButton(String text, int kind) {
        JButton b = new JButton(text);
        b.setToolTipText(UiText.get("sceneMediaUi", "mapping.arrangeHint"));
        b.addActionListener(e -> autoLayout(kind));
        return b;
    }

    private JPanel buildRight() {
        JPanel p = UiKit.vbox();
        p.setPreferredSize(new Dimension(260, 100));
        p.add(new JLabel(UiText.get("sceneMediaUi", "mapping.selectedRegion")));
        screenCombo.setRenderer(screenRenderer());
        p.add(UiKit.formRow(UiText.get("sceneMediaUi", "mapping.screen"), screenCombo));
        unitCombo.setToolTipText(UiText.get("sceneMediaUi", "mapping.unitsHint"));
        p.add(UiKit.formRow(UiText.get("sceneMediaUi", "mapping.units"), unitCombo));
        p.add(UiKit.formRow("X", xSpin));
        p.add(UiKit.formRow("Y", ySpin));
        p.add(UiKit.formRow(UiText.get("sceneMediaUi", "mapping.width"), wSpin));
        p.add(UiKit.formRow(UiText.get("sceneMediaUi", "mapping.height"), hSpin));
        p.add(UiKit.formRow(UiText.get("sceneMediaUi", "mapping.rotationDegrees"), rotCombo));
        p.add(flipXCheck);
        p.add(flipYCheck);
        screenCombo.addActionListener(e -> editRect(UiText.get("sceneMediaUi", "mapping.regionScreen"), r -> {
            Screen s = (Screen) screenCombo.getSelectedItem();
            if (s != null) {
                r.setScreenId(s.getId());
            }
        }));
        xSpin.addChangeListener(e -> editRect(UiText.get("sceneMediaUi", "mapping.bounds"), r -> r.setX(fromUi(xSpin, true))));
        ySpin.addChangeListener(e -> editRect(UiText.get("sceneMediaUi", "mapping.bounds"), r -> r.setY(fromUi(ySpin, false))));
        wSpin.addChangeListener(e -> editRect(UiText.get("sceneMediaUi", "mapping.bounds"), r -> r.setW(Math.max(MIN_SIZE, fromUi(wSpin, true)))));
        hSpin.addChangeListener(e -> editRect(UiText.get("sceneMediaUi", "mapping.bounds"), r -> r.setH(Math.max(MIN_SIZE, fromUi(hSpin, false)))));
        rotCombo.addActionListener(e -> editRect(UiText.get("sceneMediaUi", "mapping.rotate"), r -> r.setRotation((Integer) rotCombo.getSelectedItem())));
        flipXCheck.addActionListener(e -> editRect(UiText.get("sceneMediaUi", "mapping.flip"), r -> r.setFlipX(flipXCheck.isSelected())));
        flipYCheck.addActionListener(e -> editRect(UiText.get("sceneMediaUi", "mapping.flip"), r -> r.setFlipY(flipYCheck.isSelected())));
        return p;
    }

    /** Доля кадра → значение в текущих единицах (px кадра маппинга или %). */
    private double toUi(double frac, boolean horizontal) {
        ContentMapping m = list.getSelectedValue();
        if (!unitPx || m == null) {
            return frac * 100;
        }
        return frac * (horizontal ? m.getWidthPx() : m.getHeightPx());
    }

    /** Значение поля в текущих единицах → доля кадра. */
    private double fromUi(JSpinner s, boolean horizontal) {
        double v = ((Number) s.getValue()).doubleValue();
        ContentMapping m = list.getSelectedValue();
        if (!unitPx || m == null) {
            return v / 100.0;
        }
        return v / Math.max(1, horizontal ? m.getWidthPx() : m.getHeightPx());
    }

    /** Модели полей X/Y/ширина/высота под выбранные единицы (px — шаг 1, % — шаг 0,5). */
    private void applyUnits() {
        boolean wasSyncing = syncing;
        syncing = true;
        try {
            for (JSpinner sp : new JSpinner[]{xSpin, ySpin, wSpin, hSpin}) {
                sp.setModel(unitPx ? new SpinnerNumberModel(0.0, -1_000_000.0, 1_000_000.0, 1.0)
                        : new SpinnerNumberModel(0.0, -400.0, 400.0, 0.5));
                MathFields.enableExpressions(sp); // новая модель — новый редактор: включаем калькулятор заново
            }
        } finally {
            syncing = wasSyncing;
        }
        occModel.fireTableStructureChanged(); // заголовки колонок содержат единицы
    }

    private DefaultListCellRenderer screenRenderer() {
        return new DefaultListCellRenderer() {
            @Override
            public Component getListCellRendererComponent(JList<?> l, Object value, int index, boolean sel, boolean focus) {
                return super.getListCellRendererComponent(l, value instanceof Screen s ? s.getName() : "—", index, sel, focus);
            }
        };
    }

    // ---- состояние ----

    private void select(ContentMapping m) {
        refresh();
        for (int i = 0; i < listModel.size(); i++) {
            if (listModel.get(i).getId().equals(m.getId())) {
                list.setSelectedIndex(i);
            }
        }
    }

    private MappingRect currentRect() {
        ContentMapping m = list.getSelectedValue();
        return m != null && selectedRect >= 0 && selectedRect < m.getRects().size() ? m.getRects().get(selectedRect) : null;
    }

    // ---- действия над вхождением (кнопки, меню, клавиши) ----

    private void duplicateRect() {
        MappingRect r = currentRect();
        ContentMapping m = list.getSelectedValue();
        if (r != null) {
            model.updateContentMapping(m, UiText.get("sceneMediaUi", "mapping.copyRegion"), () -> m.getRects().add(r.copy()));
            selectedRect = m.getRects().size() - 1;
            syncView();
        }
    }

    private void deleteRect() {
        MappingRect r = currentRect();
        ContentMapping m = list.getSelectedValue();
        if (r != null) {
            model.updateContentMapping(m, UiText.get("sceneMediaUi", "mapping.removeRegion"), () -> m.getRects().remove(r));
            selectedRect = -1;
            syncView();
        }
    }

    /** Сдвиг выбранного вхождения на целые пиксели кадра маппинга. */
    private void nudge(int dxPx, int dyPx) {
        MappingRect r = currentRect();
        ContentMapping m = list.getSelectedValue();
        if (r == null || m == null || m.getType() != com.vjstb.ledscheme.model.MappingType.FEED) {
            return;
        }
        model.updateContentMapping(m, UiText.get("sceneMediaUi", "mapping.nudge"), () -> {
            r.setX(r.getX() + dxPx / (double) Math.max(1, m.getWidthPx()));
            r.setY(r.getY() + dyPx / (double) Math.max(1, m.getHeightPx()));
        });
    }

    private void rotateRect() {
        editRectNow(UiText.get("sceneMediaUi", "mapping.rotate"), r -> r.setRotation(r.getRotation() + 90));
    }

    private void editRectNow(String label, Consumer<MappingRect> change) {
        MappingRect r = currentRect();
        ContentMapping m = list.getSelectedValue();
        if (r != null && m != null) {
            model.updateContentMapping(m, label, () -> change.accept(r));
        }
    }

    /** Меню маппинга в списке слева: копия, имя, удаление (вместо кнопок). */
    private javax.swing.JPopupMenu mappingPopup() {
        javax.swing.JPopupMenu menu = new javax.swing.JPopupMenu();
        ContentMapping m = list.getSelectedValue();
        addItem(menu, UiText.get("sceneMediaUi", "mapping.duplicateMapping"), () -> {
            if (m != null) {
                select(model.duplicateContentMapping(m));
            }
        });
        addItem(menu, UiText.get("sceneMediaUi", "mapping.rename"), () -> {
            String name = m != null ? JOptionPane.showInputDialog(this, UiText.get("sceneMediaUi", "mapping.namePrompt"), m.getName()) : null;
            if (name != null && !name.isBlank()) {
                model.updateContentMapping(m, UiText.get("sceneMediaUi", "mapping.name"), () -> m.setName(name.trim()));
            }
        });
        menu.addSeparator();
        addItem(menu, UiText.get("sceneMediaUi", "mapping.delete"), () -> {
            if (m != null) {
                model.deleteContentMapping(m);
            }
        });
        return menu;
    }

    /** Меню вхождения (на странице и в списке): дубль, удаление, поворот, зеркала. */
    private javax.swing.JPopupMenu rectPopup() {
        javax.swing.JPopupMenu menu = new javax.swing.JPopupMenu();
        addItem(menu, UiText.get("sceneMediaUi", "mapping.duplicateShortcut"), this::duplicateRect);
        addItem(menu, UiText.get("sceneMediaUi", "mapping.rotateShortcut"), this::rotateRect);
        addItem(menu, UiText.get("sceneMediaUi", "mapping.flipX"), () -> editRectNow(UiText.get("sceneMediaUi", "mapping.flip"), r -> r.setFlipX(!r.isFlipX())));
        addItem(menu, UiText.get("sceneMediaUi", "mapping.flipY"), () -> editRectNow(UiText.get("sceneMediaUi", "mapping.flip"), r -> r.setFlipY(!r.isFlipY())));
        addItem(menu, UiText.get("sceneMediaUi", "mapping.fullFrame"), () -> editRectNow(UiText.get("sceneMediaUi", "mapping.expand"), r -> {
            r.setX(0);
            r.setY(0);
            r.setW(1);
            r.setH(1);
        }));
        menu.addSeparator();
        addItem(menu, UiText.get("sceneMediaUi", "mapping.deleteShortcut"), this::deleteRect);
        return menu;
    }

    private static void addItem(javax.swing.JPopupMenu menu, String text, Runnable action) {
        javax.swing.JMenuItem it = new javax.swing.JMenuItem(text);
        it.addActionListener(e -> action.run());
        menu.add(it);
    }

    /** Нижняя половина окна: список вхождений выбранного маппинга. */
    private JPanel buildOccurrences() {
        JPanel p = new JPanel(new BorderLayout(0, 4));
        p.add(new JLabel(UiText.get("sceneMediaUi", "mapping.regions")), BorderLayout.NORTH);
        occTable.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        occTable.setFillsViewportHeight(true);
        occTable.setRowHeight(22);
        occTable.getSelectionModel().addListSelectionListener(e -> {
            if (!e.getValueIsAdjusting() && !syncing) {
                selectedRect = occTable.getSelectedRow();
                syncView();
            }
        });
        occTable.addMouseListener(new java.awt.event.MouseAdapter() {
            @Override
            public void mousePressed(java.awt.event.MouseEvent e) {
                maybePopup(e);
            }

            @Override
            public void mouseReleased(java.awt.event.MouseEvent e) {
                maybePopup(e);
            }

            private void maybePopup(java.awt.event.MouseEvent e) {
                if (e.isPopupTrigger()) {
                    int row = occTable.rowAtPoint(e.getPoint());
                    if (row >= 0) {
                        occTable.setRowSelectionInterval(row, row);
                        rectPopup().show(occTable, e.getX(), e.getY());
                    }
                }
            }
        });
        bindKeys(occTable, false);
        p.add(new JScrollPane(occTable), BorderLayout.CENTER);
        return p;
    }

    /** Клавиши вхождения: Delete/Backspace — удалить, Ctrl+D — дубль, стрелки — сдвиг (Shift — ×10), R — поворот, F — вписать. */
    private void bindKeys(javax.swing.JComponent c, boolean arrows) {
        javax.swing.InputMap im = c.getInputMap(javax.swing.JComponent.WHEN_FOCUSED);
        javax.swing.ActionMap am = c.getActionMap();
        bind(im, am, "DELETE", "delRect", this::deleteRect);
        bind(im, am, "BACK_SPACE", "delRect2", this::deleteRect);
        bind(im, am, "ctrl D", "dupRect", this::duplicateRect);
        bind(im, am, "R", "rot", this::rotateRect);
        bind(im, am, "F", "fit", () -> canvas.fit());
        if (!arrows) {
            return; // в таблице стрелки листают строки
        }
        bind(im, am, "LEFT", "nl", () -> nudge(-1, 0));
        bind(im, am, "RIGHT", "nr", () -> nudge(1, 0));
        bind(im, am, "UP", "nu", () -> nudge(0, -1));
        bind(im, am, "DOWN", "nd", () -> nudge(0, 1));
        bind(im, am, "shift LEFT", "nl10", () -> nudge(-10, 0));
        bind(im, am, "shift RIGHT", "nr10", () -> nudge(10, 0));
        bind(im, am, "shift UP", "nu10", () -> nudge(0, -10));
        bind(im, am, "shift DOWN", "nd10", () -> nudge(0, 10));
    }

    private static void bind(javax.swing.InputMap im, javax.swing.ActionMap am, String key, String name, Runnable r) {
        im.put(javax.swing.KeyStroke.getKeyStroke(key), name);
        am.put(name, new javax.swing.AbstractAction() {
            @Override
            public void actionPerformed(java.awt.event.ActionEvent e) {
                r.run();
            }
        });
    }

    /** Таблица вхождений выбранного маппинга: экран, положение и размер в выбранных единицах, поворот, зеркала. */
    private final class OccurrencesModel extends javax.swing.table.AbstractTableModel {
        private final String[] cols = {
                "№", UiText.get("sceneMediaUi", "mapping.screen"), "X", "Y",
                UiText.get("sceneMediaUi", "mapping.width"), UiText.get("sceneMediaUi", "mapping.height"),
                UiText.get("sceneMediaUi", "mapping.rotation"), UiText.get("sceneMediaUi", "mapping.mirror")
        };

        private java.util.List<MappingRect> rects() {
            ContentMapping m = list.getSelectedValue();
            return m != null ? m.getRects() : java.util.List.of();
        }

        @Override
        public int getRowCount() {
            return rects().size();
        }

        @Override
        public int getColumnCount() {
            return cols.length;
        }

        @Override
        public String getColumnName(int c) {
            return c >= 2 && c <= 5 ? cols[c] + (unitPx ? ", px" : ", %") : cols[c];
        }

        @Override
        public Object getValueAt(int row, int col) {
            MappingRect r = rects().get(row);
            return switch (col) {
                case 0 -> row + 1;
                case 1 -> screenName(r.getScreenId());
                case 2 -> fmt(toUi(r.getX(), true));
                case 3 -> fmt(toUi(r.getY(), false));
                case 4 -> fmt(toUi(r.getW(), true));
                case 5 -> fmt(toUi(r.getH(), false));
                case 6 -> r.getRotation() + "°";
                default -> (r.isFlipX() ? "↔ " : "") + (r.isFlipY() ? "↕" : "");
            };
        }

        private String fmt(double v) {
            return unitPx ? String.valueOf(Math.round(v)) : String.format(java.util.Locale.ROOT, "%.1f", v);
        }
    }


    private void editMapping(String label, Consumer<ContentMapping> change) {
        ContentMapping m = list.getSelectedValue();
        if (syncing || m == null) {
            return;
        }
        model.updateContentMapping(m, label, () -> change.accept(m));
    }

    /** Опорный канвас маппинга: выбранный, иначе первый канвас сцены; {@code null} — опора не канвас. */
    private ContentCanvas referenceCanvas(ContentMapping m) {
        Scene scene = model.getCurrentScene();
        if (m == null || scene == null || scene.getCanvases().isEmpty()) {
            return null;
        }
        String id = m.getReferenceId();
        if (ContentMapping.REFERENCE_NONE.equals(id) || ContentMapping.REFERENCE_FILE.equals(id)) {
            return null;
        }
        for (ContentCanvas c : scene.getCanvases()) {
            if (c.getId().equals(id)) {
                return c;
            }
        }
        return scene.getCanvases().get(0);
    }

    private void editRect(String label, Consumer<MappingRect> change) {
        MappingRect r = currentRect();
        ContentMapping m = list.getSelectedValue();
        if (syncing || r == null) {
            return;
        }
        model.updateContentMapping(m, label, () -> change.accept(r));
    }

    /** Перечитать маппинги и экраны сцены; выбранный маппинг сохраняется по id, выбранное вхождение — по индексу. */
    public void refresh() {
        String keep = list.getSelectedValue() != null ? list.getSelectedValue().getId() : null;
        syncing = true;
        try {
            listModel.clear();
            for (ContentMapping m : model.contentMappings()) {
                listModel.addElement(m);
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
            screenCombo.removeAllItems();
            addCombo.removeAllItems();
            Scene scene = model.getCurrentScene();
            if (scene != null) {
                for (Screen s : model.screensWithSurfaces(scene)) {
                    screenCombo.addItem(s);
                    addCombo.addItem(s);
                }
            }
        } finally {
            syncing = false;
        }
        syncView();
    }

    private void syncView() {
        ContentMapping m = list.getSelectedValue();
        if (m != null && selectedRect >= m.getRects().size()) {
            selectedRect = -1;
        }
        canvas.setState(m, selectedRect, previewSource(m));
        syncing = true;
        try {
            occModel.fireTableDataChanged();
            if (selectedRect >= 0 && selectedRect < occTable.getRowCount()) {
                occTable.setRowSelectionInterval(selectedRect, selectedRect);
            } else {
                occTable.clearSelection();
            }
        } finally {
            syncing = false;
        }
        syncing = true;
        try {
            boolean feed = m != null && m.getType() == com.vjstb.ledscheme.model.MappingType.FEED;
            resW.setEnabled(feed);
            resH.setEnabled(feed);
            refCombo.setEnabled(feed);
            if (m != null) {
                resW.setValue(m.getWidthPx());
                resH.setValue(m.getHeightPx());
                refCombo.removeAllItems();
                Scene sc = model.getCurrentScene();
                if (sc != null) {
                    for (ContentCanvas c : sc.getCanvases()) {
                        refCombo.addItem(new Ref(c.getId(), UiText.get("sceneMediaUi", "mapping.canvasName", c.getName())));
                    }
                }
                refCombo.addItem(new Ref(ContentMapping.REFERENCE_FILE, UiText.get("sceneMediaUi", "mapping.layerFile")));
                refCombo.addItem(new Ref(ContentMapping.REFERENCE_NONE, UiText.get("sceneMediaUi", "mapping.noReference")));
                ContentCanvas rc = referenceCanvas(m);
                String want = rc != null ? rc.getId() : m.getReferenceId() != null ? m.getReferenceId()
                        : ContentMapping.REFERENCE_NONE;
                for (int i = 0; i < refCombo.getItemCount(); i++) {
                    if (refCombo.getItemAt(i).id().equals(want)) {
                        refCombo.setSelectedIndex(i);
                    }
                }
            }
        } finally {
            syncing = false;
        }
        MappingRect r = currentRect();
        syncing = true;
        try {
            boolean has = r != null;
            boolean feedCard = has && m.getType() == com.vjstb.ledscheme.model.MappingType.FEED;
            screenCombo.setEnabled(has);
            for (Component c : new Component[]{xSpin, ySpin, wSpin, hSpin, rotCombo, flipXCheck, flipYCheck}) {
                c.setEnabled(feedCard);
            }
            if (has) {
                for (int i = 0; i < screenCombo.getItemCount(); i++) {
                    if (screenCombo.getItemAt(i).getId().equals(r.getScreenId())) {
                        screenCombo.setSelectedIndex(i);
                    }
                }
                xSpin.setValue(toUi(r.getX(), true));
                ySpin.setValue(toUi(r.getY(), false));
                wSpin.setValue(toUi(r.getW(), true));
                hSpin.setValue(toUi(r.getH(), false));
                rotCombo.setSelectedItem(r.getRotation());
                flipXCheck.setSelected(r.isFlipX());
                flipYCheck.setSelected(r.isFlipY());
            }
        } finally {
            syncing = false;
        }
        hint.setText(m == null ? UiText.get("sceneMediaUi", "mapping.empty")
                : UiText.get("sceneMediaUi", "mapping.editHint"));
    }

    /** Опорное изображение страницы: маска опорного канваса (по умолчанию первый канвас), кадр файла слоя или ничего. */
    private BufferedImage previewSource(ContentMapping m) {
        if (m == null) {
            return null;
        }
        ContentCanvas rc = referenceCanvas(m);
        if (rc != null) {
            return canvasReference(rc);
        }
        if (!ContentMapping.REFERENCE_FILE.equals(m.getReferenceId())) {
            return null;
        }
        for (ContentLayer l : model.contentLayers()) {
            if (m.getId().equals(l.getMappingId())) {
                ContentSource src = model.contentLibrary().get(l.getSourcePath());
                if (src != null) {
                    return src.frame(0, true);
                }
            }
        }
        return null;
    }

    /** Маска канваса, уменьшенная до ~1100 px по длинной стороне; кеш по канвасу, размерам и размещениям. */
    private BufferedImage canvasReference(ContentCanvas c) {
        if (settings == null) {
            return null;
        }
        StringBuilder key = new StringBuilder(c.getId()).append(c.getWidthPx()).append('x').append(c.getHeightPx());
        c.getPlacements().forEach(p -> key.append(p.getScreenId()).append(p.getX()).append(',').append(p.getY()));
        if (key.toString().equals(refKey)) {
            return refImage;
        }
        double k = Math.min(1.0, 1100.0 / Math.max(c.getWidthPx(), c.getHeightPx()));
        BufferedImage img = new BufferedImage(Math.max(1, (int) Math.round(c.getWidthPx() * k)),
                Math.max(1, (int) Math.round(c.getHeightPx() * k)), BufferedImage.TYPE_INT_RGB);
        Graphics2D g = img.createGraphics();
        try {
            g.scale(k, k);
            PixelGridRenderer.paintCanvasMask(g, c, model.getCurrentScene(), model, settings);
        } catch (RuntimeException ex) {
            img = null;
        } finally {
            g.dispose();
        }
        refKey = key.toString();
        refImage = img;
        return img;
    }

    /** Быстрая раскладка: по одному вхождению на экран/плоскость: 0 — весь кадр, 1 — в ряд, 2 — в столбец, 3 — сеткой. */
    private void autoLayout(int kind) {
        ContentMapping m = list.getSelectedValue();
        Scene scene = model.getCurrentScene();
        if (m == null || scene == null) {
            return;
        }
        List<Screen> all = model.screensWithSurfaces(scene);
        int n = all.size();
        if (n == 0) {
            return;
        }
        int cols = kind == 1 ? n : kind == 2 ? 1 : kind == 3 ? (int) Math.ceil(Math.sqrt(n)) : 1;
        int rows = kind == 1 ? 1 : kind == 2 ? n : kind == 3 ? (int) Math.ceil(n / (double) cols) : 1;
        model.updateContentMapping(m, UiText.get("sceneMediaUi", "mapping.arrange"), () -> {
            List<MappingRect> rects = new ArrayList<>();
            for (int i = 0; i < n; i++) {
                if (kind == 0) {
                    rects.add(new MappingRect(all.get(i).getId(), 0, 0, 1, 1));
                } else {
                    rects.add(new MappingRect(all.get(i).getId(), (i % cols) / (double) cols, (i / cols) / (double) rows,
                            1.0 / cols, 1.0 / rows));
                }
            }
            m.setRects(rects);
        });
        selectedRect = -1;
        syncView();
    }

    private String screenName(String id) {
        Scene scene = model.getCurrentScene();
        if (scene != null) {
            for (Screen s : model.screensWithSurfaces(scene)) {
                if (s.getId().equals(id)) {
                    return s.getName();
                }
            }
        }
        return "?";
    }

    // ---- холст «страницы» контента ----

    private final class PageCanvas extends JPanel {
        private static final int PAD = 24;
        private static final int HANDLE = 9;
        private static final int DIRECT_TOP = 44;
        private static final int DIRECT_ROW = 22;

        private ContentMapping mapping;
        private int selected = -1;
        private BufferedImage preview;

        private int dragMode; // 0 нет, 1 перенос, 2 растяжение
        private int corner; // 0 лв, 1 пв, 2 пн, 3 лн
        private double startMx;
        private double startMy;
        private double sx;
        private double sy;
        private double sw;
        private double sh;
        private boolean moved;
        /** Масштаб относительно «вписать» (1 — страница целиком) и сдвиг страницы, px экрана. */
        private double zoom = 1;
        private double panX;
        private double panY;
        private boolean panning;
        private boolean panMoved;
        private int panLastX;
        private int panLastY;

        PageCanvas() {
            setBackground(Palette.BG);
            setPreferredSize(new Dimension(520, 380));
            MouseAdapter ma = new MouseAdapter() {
                @Override
                public void mousePressed(MouseEvent e) {
                    press(e);
                }

                @Override
                public void mouseDragged(MouseEvent e) {
                    drag(e);
                }

                @Override
                public void mouseReleased(MouseEvent e) {
                    release(e);
                }
            };
            addMouseListener(ma);
            addMouseMotionListener(ma);
            addMouseWheelListener(e -> zoomAt(e.getX(), e.getY(), Math.pow(1.15, -e.getPreciseWheelRotation())));
        }

        /** Масштаб колесом вокруг курсора: точка страницы под курсором остаётся на месте. */
        void zoomAt(int mx, int my, double factor) {
            Rectangle2D.Double p = page();
            double fx = (mx - p.x) / p.width;
            double fy = (my - p.y) / p.height;
            zoom = Math.max(0.2, Math.min(60, zoom * factor));
            Rectangle2D.Double q = page();
            panX += mx - (q.x + fx * q.width);
            panY += my - (q.y + fy * q.height);
            repaint();
        }

        /** Страница целиком по центру. */
        void fit() {
            zoom = 1;
            panX = 0;
            panY = 0;
            repaint();
        }

        /** Один пиксель маппинга — один пиксель экрана. */
        void oneToOne() {
            if (mapping != null) {
                panX = 0;
                panY = 0;
                zoom = mapping.getWidthPx() / baseWidth();
                repaint();
            }
        }

        private double baseWidth() {
            double aw = Math.max(50, getWidth() - 2.0 * PAD);
            double ah = Math.max(50, getHeight() - 2.0 * PAD);
            return Math.min(aw, ah * aspect());
        }

        void setState(ContentMapping m, int sel, BufferedImage img) {
            this.mapping = m;
            this.selected = sel;
            this.preview = img;
            repaint();
        }

        private double aspect() {
            return mapping != null ? mapping.getWidthPx() / (double) mapping.getHeightPx() : 16.0 / 9;
        }

        private Rectangle2D.Double page() {
            double w = baseWidth() * zoom;
            double h = w / aspect();
            return new Rectangle2D.Double((getWidth() - w) / 2 + panX, (getHeight() - h) / 2 + panY, w, h);
        }

        private Rectangle2D.Double box(MappingRect r) {
            Rectangle2D.Double p = page();
            return new Rectangle2D.Double(p.x + r.getX() * p.width, p.y + r.getY() * p.height, r.getW() * p.width,
                    r.getH() * p.height);
        }

        @Override
        protected void paintComponent(Graphics g0) {
            super.paintComponent(g0);
            Graphics2D g = (Graphics2D) g0.create();
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            Rectangle2D.Double p = page();
            if (preview != null) {
                g.drawImage(preview, (int) p.x, (int) p.y, (int) p.width, (int) p.height, null);
            } else {
                g.setColor(new Color(0x2c2f34));
                g.fill(p); // без опоры — просто пустой прямоугольник заданного разрешения
            }
            g.setColor(Palette.MUTED);
            g.draw(p);
            if (mapping == null) {
                g.dispose();
                return;
            }
            g.setFont(getFont().deriveFont(Font.BOLD, 12f));
            FontMetrics fm = g.getFontMetrics();
            if (mapping.getType() == com.vjstb.ledscheme.model.MappingType.DIRECT) {
                // Direct: страницы и прямоугольников нет — список экранов, каждый из которых показывает весь контент
                g.setColor(Palette.BG);
                g.fillRect(0, 0, getWidth(), getHeight());
                g.setColor(Color.WHITE);
                g.drawString(UiText.get("sceneMediaUi", "mapping.directHelp"), 16, 24);
                g.setFont(getFont().deriveFont(Font.PLAIN, 12f));
                for (int i = 0; i < mapping.getRects().size(); i++) {
                    int y = DIRECT_TOP + i * DIRECT_ROW;
                    if (i == selected) {
                        g.setColor(new Color(255, 255, 255, 40));
                        g.fillRect(8, y - 2, getWidth() - 16, DIRECT_ROW);
                    }
                    g.setColor(Color.WHITE);
                    g.drawString(screenName(mapping.getRects().get(i).getScreenId()), 20, y + 14);
                }
                g.dispose();
                return;
            }
            for (int i = 0; i < mapping.getRects().size(); i++) {
                MappingRect r = mapping.getRects().get(i);
                Rectangle2D.Double b = box(r);
                Color c = Color.getHSBColor((i * 0.17f) % 1f, 0.55f, 0.85f);
                g.setColor(new Color(c.getRed(), c.getGreen(), c.getBlue(), 70));
                g.fill(b);
                g.setColor(i == selected ? Color.WHITE : c);
                g.setStroke(new BasicStroke(i == selected ? 2.5f : 1.5f));
                g.draw(b);
                String label = screenName(r.getScreenId()) + (r.getRotation() != 0 ? "  ⟳" + r.getRotation() + "°" : "")
                        + (r.isFlipX() ? " ⇋" : "") + (r.isFlipY() ? " ⇅" : "");
                g.setColor(Color.WHITE);
                g.drawString(label, (float) (b.x + 4), (float) (b.y + fm.getAscent() + 2));
                // верх экрана — стрелка к верхней грани прямоугольника с учётом поворота
                double cx = b.getCenterX();
                double cy = b.getCenterY();
                double ang = Math.toRadians(r.getRotation());
                double len = Math.min(b.width, b.height) / 3;
                double dx = Math.sin(ang) * len * (r.isFlipX() ? -1 : 1);
                double dy = -Math.cos(ang) * len * (r.isFlipY() ? -1 : 1);
                g.setStroke(new BasicStroke(2f));
                g.drawLine((int) cx, (int) cy, (int) (cx + dx), (int) (cy + dy));
                g.fillOval((int) (cx + dx) - 3, (int) (cy + dy) - 3, 6, 6);
                if (i == selected) {
                    g.setColor(Color.WHITE);
                    for (double[] h : handles(b)) {
                        g.fillRect((int) h[0] - HANDLE / 2, (int) h[1] - HANDLE / 2, HANDLE, HANDLE);
                    }
                }
            }
            g.dispose();
        }

        private double[][] handles(Rectangle2D.Double b) {
            return new double[][]{{b.x, b.y}, {b.x + b.width, b.y}, {b.x + b.width, b.y + b.height}, {b.x, b.y + b.height}};
        }

        private void press(MouseEvent e) {
            requestFocusInWindow();
            dragMode = 0;
            moved = false;
            panning = false;
            if (SwingUtilities.isMiddleMouseButton(e) || SwingUtilities.isRightMouseButton(e)) {
                // СКМ/ПКМ — сдвиг страницы; ПКМ без движения по вхождению — его меню
                panning = true;
                panMoved = false;
                panLastX = e.getX();
                panLastY = e.getY();
                if (SwingUtilities.isRightMouseButton(e) && mapping != null
                        && mapping.getType() == com.vjstb.ledscheme.model.MappingType.FEED) {
                    for (int i = mapping.getRects().size() - 1; i >= 0; i--) {
                        if (box(mapping.getRects().get(i)).contains(e.getX(), e.getY())) {
                            selectedRect = i;
                            selected = i;
                            syncView();
                            break;
                        }
                    }
                }
                return;
            }
            if (mapping == null) {
                return;
            }
            if (mapping.getType() == com.vjstb.ledscheme.model.MappingType.DIRECT) {
                int idx = (e.getY() - DIRECT_TOP + 2) / DIRECT_ROW;
                selectedRect = idx >= 0 && idx < mapping.getRects().size() ? idx : -1;
                selected = selectedRect;
                syncView();
                return;
            }
            MappingRect sel = selected >= 0 && selected < mapping.getRects().size() ? mapping.getRects().get(selected) : null;
            if (sel != null) {
                double[][] hs = handles(box(sel));
                for (int i = 0; i < 4; i++) {
                    if (Math.abs(e.getX() - hs[i][0]) <= HANDLE && Math.abs(e.getY() - hs[i][1]) <= HANDLE) {
                        dragMode = 2;
                        corner = i;
                    }
                }
            }
            if (dragMode == 0) {
                int hit = -1;
                for (int i = mapping.getRects().size() - 1; i >= 0 && hit < 0; i--) {
                    if (box(mapping.getRects().get(i)).contains(e.getX(), e.getY())) {
                        hit = i;
                    }
                }
                selectedRect = hit;
                selected = hit;
                if (hit >= 0) {
                    dragMode = 1;
                }
                syncView();
            }
            MappingRect r = currentRect();
            if (r != null && dragMode != 0) {
                startMx = e.getX();
                startMy = e.getY();
                sx = r.getX();
                sy = r.getY();
                sw = r.getW();
                sh = r.getH();
            }
        }

        private void drag(MouseEvent e) {
            if (panning) {
                if (Math.abs(e.getX() - panLastX) + Math.abs(e.getY() - panLastY) > 0) {
                    panMoved = panMoved || Math.hypot(e.getX() - panLastX, e.getY() - panLastY) > 2;
                    panX += e.getX() - panLastX;
                    panY += e.getY() - panLastY;
                    panLastX = e.getX();
                    panLastY = e.getY();
                    repaint();
                }
                return;
            }
            MappingRect r = currentRect();
            if (r == null || dragMode == 0) {
                return;
            }
            Rectangle2D.Double p = page();
            double dx = (e.getX() - startMx) / p.width;
            double dy = (e.getY() - startMy) / p.height;
            if (!moved && Math.hypot(e.getX() - startMx, e.getY() - startMy) < 3) {
                return;
            }
            moved = true;
            double thr = 6 / p.width;
            if (dragMode == 1) {
                double nx = sx + dx;
                double ny = sy + dy;
                if (e.isShiftDown()) {
                    nx = snapEdge(nx, nx + sw, sw, true, r, thr);
                    ny = snapEdge(ny, ny + sh, sh, false, r, thr);
                }
                r.setX(nx);
                r.setY(ny);
            } else {
                double l = sx;
                double t = sy;
                double rt = sx + sw;
                double bt = sy + sh;
                if (corner == 0 || corner == 3) {
                    l = sx + dx;
                } else {
                    rt = sx + sw + dx;
                }
                if (corner == 0 || corner == 1) {
                    t = sy + dy;
                } else {
                    bt = sy + sh + dy;
                }
                if (e.isShiftDown()) {
                    // Shift при растяжении — сохранить исходное соотношение сторон (в пикселях страницы); противоположный
                    // угол неподвижен, размер определяет ось с большим относительным изменением
                    double ratio = (sw * p.width) / (sh * p.height);
                    double nw = rt - l;
                    double nh = bt - t;
                    double kw = nw / sw;
                    double kh = nh / sh;
                    double k = Math.max(Math.abs(kw), Math.abs(kh));
                    nw = Math.max(MIN_SIZE, sw * k);
                    nh = Math.max(MIN_SIZE, nw * p.width / (ratio * p.height));
                    boolean left = corner == 0 || corner == 3;
                    boolean top = corner == 0 || corner == 1;
                    l = left ? sx + sw - nw : sx;
                    rt = l + nw;
                    t = top ? sy + sh - nh : sy;
                    bt = t + nh;
                }
                r.setX(Math.min(l, rt - MIN_SIZE));
                r.setY(Math.min(t, bt - MIN_SIZE));
                r.setW(Math.max(MIN_SIZE, rt - l));
                r.setH(Math.max(MIN_SIZE, bt - t));
            }
            repaint();
        }

        /** Прилипание значения к 0, 0,5, 1 и краям других вхождений. */
        private double snapValue(double v, boolean horizontal, MappingRect self, double thr) {
            List<Double> targets = new ArrayList<>(List.of(0.0, 0.5, 1.0));
            for (MappingRect o : mapping.getRects()) {
                if (o != self) {
                    targets.add(horizontal ? o.getX() : o.getY());
                    targets.add(horizontal ? o.getX() + o.getW() : o.getY() + o.getH());
                }
            }
            double best = v;
            double bd = thr;
            for (double t : targets) {
                if (Math.abs(t - v) < bd) {
                    bd = Math.abs(t - v);
                    best = t;
                }
            }
            return best;
        }

        /** Прилипание перетаскиваемого прямоугольника: к цели прилипает ближайший из его краёв. */
        private double snapEdge(double start, double end, double size, boolean horizontal, MappingRect self, double thr) {
            double a = snapValue(start, horizontal, self, thr);
            double b = snapValue(end, horizontal, self, thr);
            if (a != start) {
                return a;
            }
            if (b != end) {
                return b - size;
            }
            return start;
        }

        private void release(MouseEvent e) {
            if (panning) {
                panning = false;
                if (SwingUtilities.isRightMouseButton(e) && !panMoved && currentRect() != null) {
                    rectPopup().show(this, e.getX(), e.getY());
                }
                return;
            }
            MappingRect r = currentRect();
            ContentMapping m = mapping;
            if (r != null && dragMode != 0 && moved) {
                double fx = r.getX();
                double fy = r.getY();
                double fw = r.getW();
                double fh = r.getH();
                r.setX(sx);
                r.setY(sy);
                r.setW(sw);
                r.setH(sh);
                model.updateContentMapping(m, dragMode == 1 ? UiText.get("sceneMediaUi", "mapping.move") : UiText.get("sceneMediaUi", "mapping.resize"), () -> {
                    r.setX(fx);
                    r.setY(fy);
                    r.setW(fw);
                    r.setH(fh);
                });
            }
            dragMode = 0;
        }
    }
}
