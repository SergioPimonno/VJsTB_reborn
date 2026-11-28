package com.vjstb.ledscheme.ui.stage;

import com.vjstb.ledscheme.i18n.UiText;

import com.vjstb.ledscheme.model.EquipmentPreset;
import com.vjstb.ledscheme.model.MaskColorPreset;
import com.vjstb.ledscheme.model.ProjectionSurface;
import com.vjstb.ledscheme.model.SchemaCard;
import com.vjstb.ledscheme.model.SchemaNodeType;
import com.vjstb.ledscheme.model.ScreenTagColor;
import com.vjstb.ledscheme.model.SurfaceProjector;
import com.vjstb.ledscheme.service.AppModel;
import com.vjstb.ledscheme.service.ProjectionSurfaces;
import com.vjstb.ledscheme.settings.SettingsManager;
import com.vjstb.ledscheme.ui.MathFields;
import com.vjstb.ledscheme.ui.Palette;
import com.vjstb.ledscheme.ui.RecentColorsChooserPanel;
import com.vjstb.ledscheme.ui.UiKit;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Component;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Graphics;
import java.awt.event.FocusAdapter;
import java.awt.event.FocusEvent;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import javax.swing.BorderFactory;
import javax.swing.BoxLayout;
import javax.swing.DefaultComboBoxModel;
import javax.swing.DefaultListCellRenderer;
import javax.swing.Icon;
import javax.swing.JButton;
import javax.swing.JComboBox;
import javax.swing.JLabel;
import javax.swing.JList;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JSpinner;
import javax.swing.JTextArea;
import javax.swing.JTextField;
import javax.swing.SpinnerNumberModel;
import javax.swing.SwingUtilities;

/**
 * Инспектор «Параметры поверхности» этапа «Сетап» (v3.0): правка {@link ProjectionSurface} — проекционной плоскости под
 * проектор. Размеры и разрешение редактируются прямо здесь (решение пользователя 2026-11-12: у плоскости нет кабинетов,
 * по умолчанию 1 м × 1 м), от них же считается маска (через адаптер {@link ProjectionSurfaces#asScreen}).
 *
 * <p>Панель не держит копии данных: хранит только id показываемой плоскости и каждый раз берёт живой объект из текущей
 * сцены — после отмены (Ctrl+Z) модель подменяет объекты поверхностей снимком, и ссылка на старый объект тихо правила
 * бы уже не существующую копию. Каждая правка — одна запись отмены через {@link AppModel#updateProjectionSurface}.
 * Поля обновляются подпиской на модель; флаг {@link #syncing} не даёт обновлению полей породить новую правку, а строки
 * проекторов при неизменном числе обновляются на месте (а не пересоздаются), иначе у поля, в котором крутят колесо,
 * пропадал бы фокус после первого же щелчка.
 *
 * <p>Проекторы — пресеты оборудования категории «Проекторы» ({@link SurfaceProjector#LIBRARY_CATEGORY}), линза —
 * одна из «карт» пресета ({@link SchemaCard}): так линзы живут в библиотеке рядом с проектором, а не отдельным справочником.
 */
public class SurfaceInspectorPanel extends JPanel {

    static final double MIN_SIZE_MM = 1;
    static final double MAX_SIZE_MM = 1_000_000;
    static final int MIN_RESOLUTION_PX = 1;
    static final int MAX_RESOLUTION_PX = 100_000;

    private static final String EDIT_LABEL = UiText.get("stageSetup", "surface.properties");
    private static final String PROJECTORS_LABEL = UiText.get("stageSetup", "surface.projectors");

    private final AppModel model;
    private final SettingsManager settings;
    /** Id показываемой плоскости; {@code null} — ничего не выбрано. */
    private String surfaceId;
    private boolean syncing;
    private boolean reloadPending;

    private final JLabel emptyLabel = UiKit.muted(UiText.get("stageSetup", "surface.none"));
    private final JPanel content = UiKit.vbox();
    private final JTextField nameField = new JTextField(10);
    private final JSpinner widthSpinner = mmSpinner(ProjectionSurface.DEFAULT_SIZE_MM, MIN_SIZE_MM);
    private final JSpinner heightSpinner = mmSpinner(ProjectionSurface.DEFAULT_SIZE_MM, MIN_SIZE_MM);
    private final JSpinner depthSpinner = mmSpinner(ProjectionSurface.DEFAULT_DEPTH_MM, 1);
    private final JSpinner resXSpinner = pxSpinner();
    private final JSpinner resYSpinner = pxSpinner();
    private final JComboBox<MaskColorPreset> backgroundCombo = new JComboBox<>(MaskColorPreset.values());
    private final JButton colorAButton = new JButton();
    private final JButton colorBButton = new JButton();
    private final JPanel customColorsRow = new JPanel(new FlowLayout(FlowLayout.LEFT, 4, 0));
    private final JComboBox<ScreenTagColor> tagCombo = new JComboBox<>(ScreenTagColor.values());
    private final JTextArea notesArea = new JTextArea(3, 10);
    private final JPanel projectorsBox = UiKit.vbox();
    private final JLabel projectorsHint = UiKit.muted(
            UiText.get("stageSetup", "surface.libraryHint", SurfaceProjector.LIBRARY_CATEGORY));
    private final List<ProjectorRow> rows = new ArrayList<>();

    public SurfaceInspectorPanel(AppModel model, SettingsManager settings) {
        this.model = model;
        this.settings = settings;
        setLayout(new BorderLayout());
        setBorder(BorderFactory.createEmptyBorder(8, 8, 8, 8));
        buildContent();
        // content — в NORTH обёртки: иначе при высоком окне BoxLayout растягивал бы блок проекторов на всю высоту
        JPanel top = new JPanel(new BorderLayout());
        top.add(emptyLabel, BorderLayout.NORTH);
        top.add(content, BorderLayout.CENTER);
        add(top, BorderLayout.NORTH);
        content.setVisible(false);
        model.addListener(this::onModelChanged);
    }

    // ---- чистая логика (тестируется без Swing-окна) ----

    /** Пресет оборудования — проектор: пользовательская категория с названием «Проекторы» (регистр и пробелы по краям
     *  не важны — название вводит человек). */
    public static boolean isProjectorPreset(EquipmentPreset p) {
        return p != null && p.getCategory() == SchemaNodeType.CUSTOM && p.getCustomCategoryLabel() != null
                && (SurfaceProjector.LIBRARY_CATEGORY.equalsIgnoreCase(p.getCustomCategoryLabel().trim())
                    || "PROJECTORS".equalsIgnoreCase(p.getCustomCategoryLabel().trim()));
    }

    public static List<EquipmentPreset> projectorPresets(List<EquipmentPreset> all) {
        List<EquipmentPreset> out = new ArrayList<>();
        for (EquipmentPreset p : all) {
            if (isProjectorPreset(p)) {
                out.add(p);
            }
        }
        return out;
    }

    /** Размер в мм допустим: конечное число больше нуля (нулевая и отрицательная плоскость маску не построит). */
    public static boolean isValidSizeMm(double v) {
        return Double.isFinite(v) && v > 0;
    }

    public static boolean isValidResolution(int v) {
        return v > 0;
    }

    /** Толщина плиты в 3D — не меньше 1 мм. */
    public static double clampDepthMm(double v) {
        return Double.isFinite(v) ? Math.max(1, v) : ProjectionSurface.DEFAULT_DEPTH_MM;
    }

    /** «1000×1000 мм · 1080×1080 px» — серая приписка узла дерева проекта. */
    public static String nodeMeta(ProjectionSurface s) {
        return UiText.get("stageSetup", "surface.summary", UiKit.fmt(s.getWidthMm()), UiKit.fmt(s.getHeightMm()),
                s.getResolutionWidth(), s.getResolutionHeight());
    }

    /** Подпись узла одной строкой: «название · 1000×1000 мм · 1080×1080 px». */
    public static String nodeLabel(ProjectionSurface s) {
        return s.getName() + " · " + nodeMeta(s);
    }

    // ---- публичный интерфейс ----

    /** Показывает плоскость {@code s} ({@code null} — «ничего не выбрано»). */
    public void setSurface(ProjectionSurface s) {
        String id = s != null ? s.getId() : null;
        if (id != null && !id.equals(surfaceId)) {
            commitPendingEdits(); // недописанное поле прежней плоскости не должно уйти в новую
        }
        surfaceId = id;
        reload();
    }

    /** Показываемая плоскость — живой объект текущей сцены, либо {@code null}. */
    public ProjectionSurface current() {
        return surfaceId == null ? null : ProjectionSurfaces.byId(model.getCurrentScene(), surfaceId);
    }

    private void onModelChanged() {
        if (reloadPending) {
            return;
        }
        reloadPending = true;
        SwingUtilities.invokeLater(() -> {
            reloadPending = false;
            reload();
        });
    }

    private void commitPendingEdits() {
        commitName();
        commitNotes();
    }

    // ---- построение ----

    private static JSpinner mmSpinner(double value, double min) {
        JSpinner sp = new JSpinner(new SpinnerNumberModel(value, min, MAX_SIZE_MM, 10.0));
        sp.setEditor(new JSpinner.NumberEditor(sp, "0.##"));
        MathFields.enableExpressions(sp);
        return sp;
    }

    private static JSpinner pxSpinner() {
        JSpinner sp = new JSpinner(new SpinnerNumberModel(ProjectionSurface.DEFAULT_RESOLUTION_PX, MIN_RESOLUTION_PX,
                MAX_RESOLUTION_PX, 1));
        sp.setEditor(new JSpinner.NumberEditor(sp, "0"));
        MathFields.enableExpressions(sp);
        return sp;
    }

    private void buildContent() {
        nameField.setToolTipText(UiText.get("stageSetup", "surface.nameTip"));
        nameField.addActionListener(e -> commitName());
        nameField.addFocusListener(new FocusAdapter() {
            @Override
            public void focusLost(FocusEvent e) {
                commitName();
            }
        });
        content.add(UiKit.formRow(UiText.get("stageSetup", "name"), nameField));
        content.add(UiKit.vgap(10));

        widthSpinner.setToolTipText(UiText.get("stageSetup", "surface.widthTip"));
        heightSpinner.setToolTipText(UiText.get("stageSetup", "surface.heightTip"));
        depthSpinner.setToolTipText(UiText.get("stageSetup", "surface.depthTip"));
        content.add(UiKit.formRow(UiText.get("stageSetup", "surface.width"), widthSpinner));
        content.add(UiKit.vgap());
        content.add(UiKit.formRow(UiText.get("stageSetup", "surface.height"), heightSpinner));
        content.add(UiKit.vgap());
        content.add(UiKit.formRow(UiText.get("stageSetup", "surface.depth"), depthSpinner));
        content.add(UiKit.vgap(10));
        resXSpinner.setToolTipText(UiText.get("stageSetup", "surface.resXTip"));
        resYSpinner.setToolTipText(UiText.get("stageSetup", "surface.resYTip"));
        content.add(UiKit.formRow(UiText.get("stageSetup", "surface.resX"), resXSpinner));
        content.add(UiKit.vgap());
        content.add(UiKit.formRow(UiText.get("stageSetup", "surface.resY"), resYSpinner));
        content.add(UiKit.vgap(10));

        widthSpinner.addChangeListener(e -> onSizeChanged(widthSpinner, true));
        heightSpinner.addChangeListener(e -> onSizeChanged(heightSpinner, false));
        depthSpinner.addChangeListener(e -> {
            if (syncing) {
                return;
            }
            double v = clampDepthMm(((Number) depthSpinner.getValue()).doubleValue());
            edit(EDIT_LABEL, s -> {
                if (v != s.getDepthMm()) {
                    s.setDepthMm(v);
                }
            }, s -> v != s.getDepthMm());
        });
        resXSpinner.addChangeListener(e -> onResolutionChanged(resXSpinner, true));
        resYSpinner.addChangeListener(e -> onResolutionChanged(resYSpinner, false));

        backgroundCombo.setToolTipText(UiText.get("stageSetup", "surface.maskTip"));
        backgroundCombo.addActionListener(e -> onBackgroundChanged());
        content.add(UiKit.formRow(UiText.get("stageSetup", "surface.mask"), backgroundCombo));
        colorAButton.addActionListener(e -> pickCustomColor(true));
        colorBButton.addActionListener(e -> pickCustomColor(false));
        customColorsRow.add(colorAButton);
        customColorsRow.add(colorBButton);
        customColorsRow.setAlignmentX(Component.LEFT_ALIGNMENT);
        customColorsRow.setVisible(false);
        content.add(customColorsRow);
        content.add(UiKit.vgap(10));

        tagCombo.setRenderer(new DefaultListCellRenderer() {
            @Override
            public Component getListCellRendererComponent(JList<?> list, Object value, int index, boolean isSelected,
                                                          boolean cellHasFocus) {
                Component c = super.getListCellRendererComponent(list, value, index, isSelected, cellHasFocus);
                if (value instanceof ScreenTagColor tag && c instanceof JLabel lbl) {
                    lbl.setText(tag.toString());
                    lbl.setIcon(new SwatchIcon(tag.color()));
                }
                return c;
            }
        });
        tagCombo.setToolTipText(UiText.get("stageSetup", "surface.zoneTip"));
        tagCombo.addActionListener(e -> {
            if (syncing) {
                return;
            }
            ScreenTagColor tag = (ScreenTagColor) tagCombo.getSelectedItem();
            edit(EDIT_LABEL, s -> s.setTagColor(tag), s -> tag != null && tag != s.getTagColor());
        });
        content.add(UiKit.formRow(UiText.get("stageSetup", "zone.label"), tagCombo));
        content.add(UiKit.vgap(10));

        notesArea.setLineWrap(true);
        notesArea.setWrapStyleWord(true);
        notesArea.addFocusListener(new FocusAdapter() {
            @Override
            public void focusLost(FocusEvent e) {
                commitNotes();
            }
        });
        content.add(UiKit.formRow(UiText.get("stageSetup", "surface.notes"), new JScrollPane(notesArea)));
        content.add(UiKit.vgap(10));

        JLabel projectorsTitle = new JLabel(UiText.get("stageSetup", "projectors"));
        projectorsTitle.setFont(projectorsTitle.getFont().deriveFont(java.awt.Font.BOLD));
        projectorsTitle.setAlignmentX(Component.LEFT_ALIGNMENT);
        content.add(projectorsTitle);
        content.add(UiKit.vgap(4));
        content.add(projectorsBox);
        content.add(projectorsHint);
        content.add(UiKit.vgap(4));
        JButton add = new JButton(UiText.get("stageSetup", "projector.add"));
        add.setAlignmentX(Component.LEFT_ALIGNMENT);
        add.setToolTipText(UiText.get("stageSetup", "projector.addTip", SurfaceProjector.LIBRARY_CATEGORY));
        add.addActionListener(e -> addProjector());
        content.add(add);
    }

    // ---- правки ----

    /** Одна запись отмены на правку: {@code change} выполняется внутри {@link AppModel#updateProjectionSurface}, но
     *  только если {@code needed} подтверждает, что значение реально отличается (без пустых записей в истории). */
    private void edit(String label, Consumer<ProjectionSurface> change,
                      java.util.function.Predicate<ProjectionSurface> needed) {
        ProjectionSurface s = current();
        if (s == null || !needed.test(s)) {
            return;
        }
        model.updateProjectionSurface(s, label, () -> change.accept(s));
    }

    private void commitName() {
        if (syncing) {
            return;
        }
        ProjectionSurface s = current();
        if (s == null) {
            return;
        }
        String text = nameField.getText() == null ? "" : nameField.getText().trim();
        if (text.isEmpty()) {
            reload(); // пустое название отклоняем: возвращаем прежнее
        } else if (!text.equals(s.getName())) {
            model.renameProjectionSurface(s, text);
        }
    }

    private void commitNotes() {
        if (syncing) {
            return;
        }
        String text = notesArea.getText() == null ? "" : notesArea.getText();
        edit(EDIT_LABEL, s -> s.setNotes(text.isEmpty() ? null : text),
                s -> !text.equals(s.getNotes() == null ? "" : s.getNotes()));
    }

    private void onSizeChanged(JSpinner spinner, boolean width) {
        if (syncing) {
            return;
        }
        double v = ((Number) spinner.getValue()).doubleValue();
        if (!isValidSizeMm(v)) {
            reload(); // откат поля
            return;
        }
        edit(EDIT_LABEL, s -> {
            if (width) {
                s.setWidthMm(v);
            } else {
                s.setHeightMm(v);
            }
        }, s -> v != (width ? s.getWidthMm() : s.getHeightMm()));
    }

    private void onResolutionChanged(JSpinner spinner, boolean x) {
        if (syncing) {
            return;
        }
        int v = ((Number) spinner.getValue()).intValue();
        if (!isValidResolution(v)) {
            reload();
            return;
        }
        edit(EDIT_LABEL, s -> {
            if (x) {
                s.setResolutionWidth(v);
            } else {
                s.setResolutionHeight(v);
            }
        }, s -> v != (x ? s.getResolutionWidth() : s.getResolutionHeight()));
    }

    private void onBackgroundChanged() {
        if (syncing) {
            return;
        }
        MaskColorPreset preset = (MaskColorPreset) backgroundCombo.getSelectedItem();
        ProjectionSurface s = current();
        if (preset == null || s == null || preset == s.getBackground()) {
            return;
        }
        // Своя пара стартует с цветов, которыми плоскость красится сейчас, — выбор «Свои цвета…» ничего не меняет на глаз.
        Color a = maskColor(s, 0);
        Color b = maskColor(s, 1);
        model.updateProjectionSurface(s, EDIT_LABEL, () -> {
            if (preset == MaskColorPreset.CUSTOM) {
                if (s.getMaskColorA() == null) {
                    s.setMaskColorA(a.getRGB() & 0xFFFFFF);
                }
                if (s.getMaskColorB() == null) {
                    s.setMaskColorB(b.getRGB() & 0xFFFFFF);
                }
            }
            s.setBackground(preset);
        });
    }

    private void pickCustomColor(boolean first) {
        ProjectionSurface s = current();
        if (s == null) {
            return;
        }
        Color initial = maskColor(s, first ? 0 : 1);
        Color picked = UiKit.showColorChooser(this, first ? UiText.get("stageSetup", "mask.first") : UiText.get("stageSetup", "mask.second"), initial, settings,
                RecentColorsChooserPanel.Channel.MASKS);
        if (picked == null) {
            return;
        }
        // обе краски фиксируем явно: вторая остаётся такой, какой плоскость красится сейчас (в т.ч. из пресета)
        Integer rgbA = first ? Integer.valueOf(picked.getRGB() & 0xFFFFFF)
                : Integer.valueOf(maskColor(s, 0).getRGB() & 0xFFFFFF);
        Integer rgbB = first ? Integer.valueOf(maskColor(s, 1).getRGB() & 0xFFFFFF)
                : Integer.valueOf(picked.getRGB() & 0xFFFFFF);
        model.updateProjectionSurface(s, EDIT_LABEL, () -> {
            s.setMaskColorA(rgbA);
            s.setMaskColorB(rgbB);
            s.setBackground(MaskColorPreset.CUSTOM);
        });
    }

    /** Цвет клетки маски по чётности — ровно тот, которым плоскость красится (см. {@code Screen#maskColor}). */
    private static Color maskColor(ProjectionSurface s, int parity) {
        return ProjectionSurfaces.asScreen(s).maskColor(parity);
    }

    private void addProjector() {
        ProjectionSurface s = current();
        if (s == null) {
            return;
        }
        List<EquipmentPreset> presets = projectorPresets(model.getEquipmentPresets());
        String presetId = presets.isEmpty() ? null : presets.get(0).getId();
        model.updateProjectionSurface(s, PROJECTORS_LABEL,
                () -> s.getProjectors().add(new SurfaceProjector(presetId, null, 1)));
    }

    private void removeProjector(ProjectorRow row) {
        ProjectionSurface s = current();
        int idx = rows.indexOf(row);
        if (s == null || idx < 0 || idx >= s.getProjectors().size()) {
            return;
        }
        model.updateProjectionSurface(s, PROJECTORS_LABEL, () -> s.getProjectors().remove(idx));
    }

    private void editProjector(ProjectorRow row, Consumer<SurfaceProjector> change,
                               java.util.function.Predicate<SurfaceProjector> needed) {
        ProjectionSurface s = current();
        int idx = rows.indexOf(row);
        if (s == null || idx < 0 || idx >= s.getProjectors().size() || !needed.test(s.getProjectors().get(idx))) {
            return;
        }
        model.updateProjectionSurface(s, PROJECTORS_LABEL, () -> change.accept(s.getProjectors().get(idx)));
    }

    // ---- обновление полей из модели ----

    private void reload() {
        ProjectionSurface s = current();
        syncing = true;
        try {
            content.setVisible(s != null);
            emptyLabel.setVisible(s == null);
            if (s == null) {
                return;
            }
            if (!s.getName().equals(nameField.getText())) {
                nameField.setText(s.getName());
            }
            setIfDiffers(widthSpinner, s.getWidthMm());
            setIfDiffers(heightSpinner, s.getHeightMm());
            setIfDiffers(depthSpinner, s.getDepthMm());
            setIfDiffers(resXSpinner, s.getResolutionWidth());
            setIfDiffers(resYSpinner, s.getResolutionHeight());
            if (backgroundCombo.getSelectedItem() != s.getBackground()) {
                backgroundCombo.setSelectedItem(s.getBackground());
            }
            boolean custom = s.getBackground() == MaskColorPreset.CUSTOM;
            customColorsRow.setVisible(custom);
            if (custom) {
                styleSwatch(colorAButton, UiText.get("stageSetup", "color.first"), maskColor(s, 0));
                styleSwatch(colorBButton, UiText.get("stageSetup", "color.second"), maskColor(s, 1));
            }
            if (tagCombo.getSelectedItem() != s.getTagColor()) {
                tagCombo.setSelectedItem(s.getTagColor());
            }
            String notes = s.getNotes() == null ? "" : s.getNotes();
            if (!notes.equals(notesArea.getText())) {
                notesArea.setText(notes);
            }
            reloadProjectors(s);
        } finally {
            syncing = false;
            revalidate();
            repaint();
        }
    }

    private static void setIfDiffers(JSpinner spinner, double value) {
        Object cur = spinner.getValue();
        boolean same = cur instanceof Number n && n.doubleValue() == value;
        if (!same) {
            spinner.setValue(spinner.getModel() instanceof SpinnerNumberModel m && m.getValue() instanceof Integer
                    ? (Object) (int) value : (Object) value);
        }
    }

    private static void styleSwatch(JButton b, String title, Color c) {
        b.setText(title + "  #" + String.format("%06X", c.getRGB() & 0xFFFFFF));
        b.setBackground(c);
        b.setOpaque(true);
        double lum = 0.299 * c.getRed() + 0.587 * c.getGreen() + 0.114 * c.getBlue();
        b.setForeground(lum > 140 ? Color.BLACK : Color.WHITE);
    }

    private void reloadProjectors(ProjectionSurface s) {
        List<EquipmentPreset> all = model.getEquipmentPresets();
        List<EquipmentPreset> presets = projectorPresets(all);
        projectorsHint.setVisible(presets.isEmpty());
        List<SurfaceProjector> list = s.getProjectors();
        if (rows.size() != list.size()) {
            projectorsBox.removeAll();
            rows.clear();
            for (int i = 0; i < list.size(); i++) {
                ProjectorRow row = new ProjectorRow();
                rows.add(row);
                projectorsBox.add(row.panel);
                projectorsBox.add(UiKit.vgap(6));
            }
        }
        for (int i = 0; i < list.size(); i++) {
            rows.get(i).load(list.get(i), presets, all);
        }
    }

    // ---- строка проектора ----

    /** Элемент комбобокса «id + подпись»: пресет проектора или линза. {@code id == null} — «не выбрано». */
    private record Item(String id, String label) {
        @Override
        public String toString() {
            return label;
        }
    }

    private final class ProjectorRow {
        final JPanel panel = new JPanel() {
            @Override
            public Dimension getMaximumSize() {
                return new Dimension(Integer.MAX_VALUE, getPreferredSize().height);
            }
        };
        final JComboBox<Item> presetCombo = new JComboBox<>();
        final JComboBox<Item> lensCombo = new JComboBox<>();
        final JSpinner countSpinner = new JSpinner(new SpinnerNumberModel(1, 1, 999, 1));
        private String presetSig = null;
        private String lensSig = null;

        ProjectorRow() {
            MathFields.enableExpressions(countSpinner);
            panel.setLayout(new BoxLayout(panel, BoxLayout.Y_AXIS));
            panel.setAlignmentX(Component.LEFT_ALIGNMENT);
            panel.setBorder(BorderFactory.createCompoundBorder(BorderFactory.createLineBorder(Palette.BORDER),
                    BorderFactory.createEmptyBorder(4, 6, 4, 6)));
            presetCombo.setPrototypeDisplayValue(new Item(null, UiText.get("stageSetup", "projector.prototype")));
            lensCombo.setPrototypeDisplayValue(new Item(null, UiText.get("stageSetup", "lens.prototype")));
            presetCombo.setToolTipText(UiText.get("stageSetup", "projector.tip", SurfaceProjector.LIBRARY_CATEGORY));
            lensCombo.setToolTipText(UiText.get("stageSetup", "lens.tip"));
            countSpinner.setToolTipText(UiText.get("stageSetup", "projector.quantityTip"));
            panel.add(UiKit.formRow(UiText.get("stageSetup", "projector"), presetCombo));
            panel.add(UiKit.vgap(4));
            panel.add(UiKit.formRow(UiText.get("stageSetup", "lens"), lensCombo));
            panel.add(UiKit.vgap(4));
            JPanel countRow = new JPanel(new BorderLayout(6, 0));
            countRow.setAlignmentX(Component.LEFT_ALIGNMENT);
            JButton remove = new JButton(UiText.get("stageSetup", "delete.selected"));
            remove.setToolTipText(UiText.get("stageSetup", "projector.remove"));
            remove.addActionListener(e -> removeProjector(this));
            countRow.add(countSpinner, BorderLayout.CENTER);
            countRow.add(remove, BorderLayout.EAST);
            countRow.setMaximumSize(new Dimension(Integer.MAX_VALUE, countRow.getPreferredSize().height));
            panel.add(UiKit.formRow(UiText.get("stageSetup", "quantity"), countRow));

            presetCombo.addActionListener(e -> {
                if (syncing) {
                    return;
                }
                Item it = (Item) presetCombo.getSelectedItem();
                String id = it != null ? it.id() : null;
                editProjector(this, p -> {
                    p.setPresetId(id);
                    p.setLensCardId(null); // карты другого проектора — другие линзы
                }, p -> !java.util.Objects.equals(id, p.getPresetId()));
            });
            lensCombo.addActionListener(e -> {
                if (syncing) {
                    return;
                }
                Item it = (Item) lensCombo.getSelectedItem();
                String id = it != null ? it.id() : null;
                editProjector(this, p -> p.setLensCardId(id), p -> !java.util.Objects.equals(id, p.getLensCardId()));
            });
            countSpinner.addChangeListener(e -> {
                if (syncing) {
                    return;
                }
                int v = ((Number) countSpinner.getValue()).intValue();
                editProjector(this, p -> p.setCount(v), p -> v != p.getCount());
            });
        }

        void load(SurfaceProjector p, List<EquipmentPreset> presets, List<EquipmentPreset> all) {
            // проектор
            List<Item> presetItems = new ArrayList<>();
            presetItems.add(new Item(null, UiText.get("stageSetup", "projector.none")));
            boolean found = p.getPresetId() == null;
            for (EquipmentPreset ep : presets) {
                presetItems.add(new Item(ep.getId(), presetLabel(ep)));
                found |= ep.getId().equals(p.getPresetId());
            }
            if (!found) {
                presetItems.add(new Item(p.getPresetId(), UiText.get("stageSetup", "projector.missing")));
            }
            String sig = signature(presetItems);
            if (!sig.equals(presetSig)) {
                presetCombo.setModel(new DefaultComboBoxModel<>(presetItems.toArray(new Item[0])));
                presetSig = sig;
            }
            select(presetCombo, p.getPresetId());

            // линза — карты выбранного пресета (он может быть и вне категории «Проекторы», если её переименовали)
            List<Item> lensItems = new ArrayList<>();
            lensItems.add(new Item(null, UiText.get("stageSetup", "lens.none")));
            boolean lensFound = p.getLensCardId() == null;
            EquipmentPreset owner = null;
            for (EquipmentPreset ep : all) {
                if (ep.getId().equals(p.getPresetId())) {
                    owner = ep;
                    break;
                }
            }
            if (owner != null) {
                for (SchemaCard c : owner.getCards()) {
                    lensItems.add(new Item(c.getId(), c.getName()));
                    lensFound |= c.getId().equals(p.getLensCardId());
                }
            }
            if (!lensFound) {
                lensItems.add(new Item(p.getLensCardId(), UiText.get("stageSetup", "lens.missing")));
            }
            String lsig = signature(lensItems);
            if (!lsig.equals(lensSig)) {
                lensCombo.setModel(new DefaultComboBoxModel<>(lensItems.toArray(new Item[0])));
                lensSig = lsig;
            }
            select(lensCombo, p.getLensCardId());
            lensCombo.setEnabled(owner != null);

            if (((Number) countSpinner.getValue()).intValue() != p.getCount()) {
                countSpinner.setValue(p.getCount());
            }
        }

        private String signature(List<Item> items) {
            StringBuilder sb = new StringBuilder();
            for (Item it : items) {
                sb.append(it.id()).append('|').append(it.label()).append('\n');
            }
            return sb.toString();
        }

        private void select(JComboBox<Item> combo, String id) {
            for (int i = 0; i < combo.getItemCount(); i++) {
                if (java.util.Objects.equals(combo.getItemAt(i).id(), id)) {
                    if (combo.getSelectedIndex() != i) {
                        combo.setSelectedIndex(i);
                    }
                    return;
                }
            }
        }
    }

    private static String presetLabel(EquipmentPreset p) {
        String company = p.getCompany();
        return company != null && !company.isBlank() ? p.getName() + " — " + company : p.getName();
    }

    /** Квадратик цвета метки в списке (прозрачный для «Без метки» — строки остаются выровненными). */
    private static final class SwatchIcon implements Icon {
        private final Color color;

        SwatchIcon(Color color) {
            this.color = color;
        }

        @Override
        public void paintIcon(Component c, Graphics g, int x, int y) {
            if (color != null) {
                g.setColor(color);
                g.fillRect(x, y + 2, 12, 12);
                g.setColor(Color.BLACK);
                g.drawRect(x, y + 2, 12, 12);
            }
        }

        @Override
        public int getIconWidth() {
            return 16;
        }

        @Override
        public int getIconHeight() {
            return 16;
        }
    }
}
