package com.vjstb.ledscheme.ui;

import static com.vjstb.ledscheme.ui.LibraryText.libraryText;
import static com.vjstb.ledscheme.ui.StructureText.structureText;

import com.vjstb.ledscheme.model.CabinetType;
import com.vjstb.ledscheme.model.Screen;
import com.vjstb.ledscheme.model.ScreenCurveType;
import com.vjstb.ledscheme.model.ScreenMountType;
import com.vjstb.ledscheme.service.AppModel;
import com.vjstb.ledscheme.service.StructureCalc;
import com.vjstb.ledscheme.service.StructureCurveMath;
import java.awt.BorderLayout;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.util.List;
import javax.swing.BorderFactory;
import javax.swing.JButton;
import javax.swing.SwingUtilities;
import javax.swing.Box;
import javax.swing.BoxLayout;
import javax.swing.JComboBox;
import javax.swing.JCheckBox;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JSlider;
import javax.swing.JSpinner;
import javax.swing.SpinnerNumberModel;
import javax.swing.Timer;

/**
 * Ползунки формы экрана, радиуса, зазора и числа башен в окне 3D-редактора конструктива
 * ({@link Structure3DDialog}) — запрос пользователя 2026-10-01: «давай параметры радиуса, зазора
 * и количества башен продублируем в 3д редакторе и сделаем их как в виджете ползунками, это очень
 * удобно». Те же значения, что поля блока «Наземный конструктив» в «Сетапе»: оба места показывают
 * одно состояние МОДЕЛИ (диалог подписан на {@link AppModel#addListener} и зовёт {@link
 * #syncFromModel}; «Сетап» перестраивает свои поля по тому же оповещению).
 *
 * <p>Изменение ползунка пересчитывает конструктив тем же путём, что «Предварительный расчёт»
 * ({@link StructureSliderController}) и сразу перерисовывает 3D. Во время перетаскивания события
 * ползунка КОАЛЕСЦИРУЮТСЯ таймером ({@link #LIVE_DELAY_MS}: пересчитывается только последнее
 * значение за интервал), отпускание пересчитывает сразу и завершает жест — одна запись отмены на
 * жест. Подписи — живые (значение и производные: угол между кабинетами, угол дуги), под
 * ползунками — строка предупреждений расчёта (коллизии оснований, минимальный зазор, край
 * экрана). Радиус неактивен у прямого экрана, число башен — пока башни не раздельные (стена).
 *
 * <p>Обычные Swing-компоненты — создаются и в headless-среде (тест {@code
 * Structure3DControlsPanelTest}); с 3D-видом не пересекаются: клики по рамам и орбита камеры —
 * на GL-панели, ползунки — отдельной строкой над ней.
 */
public class Structure3DControlsPanel extends JPanel {

    /** Интервал коалесцирования событий перетаскивания, мс. */
    static final int LIVE_DELAY_MS = 70;
    /** Ширина строки предупреждений в CSS-px (HTML переносит длинный текст расчёта по словам;
     *  Swing масштабирует CSS-px ~×1,3 — 680 даёт ~890 экранных px при окне 980). */
    private static final int STATUS_WIDTH_PX = 680;

    private final AppModel model;
    private final StructureSliderController controller;
    private final JComboBox<ScreenCurveType> shapeCombo = new JComboBox<>(ScreenCurveType.values());
    private final JSlider radiusSlider = new JSlider(0, StructureSliderMath.radiusTickCount(), 15);
    private final JSlider gapSlider = new JSlider(0, StructureSliderMath.gapTickCount(), 0);
    private final JSlider towersSlider = new JSlider(0, StructureSliderMath.TOWER_COUNT_MIN_MAX, 0);
    private final JCheckBox radiusSnap = new JCheckBox(structureText("snap.radius"));
    private final JCheckBox angleSnap = new JCheckBox(structureText("snap.angle"));
    private final JSpinner radiusStep = new JSpinner(new SpinnerNumberModel(150.0, 1.0, 30_000.0, 1.0));
    private final JSpinner angleStep = new JSpinner(new SpinnerNumberModel(0.5, 0.01, 179.0, 0.01));
    private final JLabel stepStatus = new JLabel(" ");
    /** Exact model value; the integer slider is a display/input projection only. */
    private double radiusMm = 10_000;
    private final JLabel radiusLabel = new JLabel(" ");
    private final JLabel gapLabel = new JLabel(" ");
    private final JLabel towersLabel = new JLabel(" ");
    private final JLabel statusLabel = new JLabel(" ");
    private final JLabel resultLabel = new JLabel(" ");
    private final JSpinner radiusValue = new JSpinner(new SpinnerNumberModel(10000.0,
            StructureSliderMath.RADIUS_MIN_MM, StructureSliderMath.RADIUS_MAX_MM, 1.0));
    private final JSpinner gapValue = new JSpinner(new SpinnerNumberModel(0, 0,
            (int) StructureSliderMath.GAP_MAX_MM, 1));
    private final JSpinner towersValue = new JSpinner(new SpinnerNumberModel(0, 0,
            StructureSliderMath.TOWER_COUNT_HARD_MAX, 1));
    private final Timer liveTimer;
    /** Идёт заполнение из модели — события компонентов не должны пересчитывать конструктив. */
    private boolean syncing;
    private JSlider wheelSlider;
    private double wheelRemainder;

    public Structure3DControlsPanel(AppModel model) {
        this(model,null);
    }
    Structure3DControlsPanel(AppModel model,Runnable openConstructor) {
        super(new BorderLayout(0, 2));
        this.model = model;
        this.controller = new StructureSliderController(model);
        liveTimer = new Timer(LIVE_DELAY_MS, e -> applyFromSliders(true));
        liveTimer.setRepeats(false);

        shapeCombo.setName("structure3dShape");
        radiusSlider.setName("structure3dRadius");
        gapSlider.setName("structure3dGap");
        towersSlider.setName("structure3dTowers");
        statusLabel.setName("structure3dStatus");
        resultLabel.setName("structure3dResult");
        configureValue(radiusValue, "structure3dRadiusValue", "input.radius");
        configureValue(gapValue, "structure3dGapValue", "input.gap");
        configureValue(towersValue, "structure3dTowersValue", "input.towers");
        shapeCombo.setToolTipText(libraryText("chooseTheScreenShapeAsInSetup"));
        radiusSlider.setToolTipText(structureText("radiusFineTip"));
        gapSlider.setToolTipText(structureText("gapFineTip"));
        towersSlider.setToolTipText(libraryText("numberOfSeparateTowersEachWithTwo"));

        JPanel row = new JPanel(new FlowLayout(FlowLayout.LEFT, 10, 0));
        JPanel shapeBox = column(new JLabel(libraryText("screenShape")), shapeCombo);
        row.add(shapeBox);
        row.add(column(radiusLabel, radiusSlider,
                valueRow(radiusValue, "snap.mm"),
                snapOptions(radiusSnap, radiusStep, "Radius", "snap.mm"),
                snapOptions(angleSnap, angleStep, "Angle", "snap.degrees"), stepStatus));
        row.add(column(gapLabel, gapSlider, valueRow(gapValue, "snap.mm")));
        row.add(column(towersLabel, towersSlider, valueRow(towersValue, "input.auto")));
        for (JSlider s : List.of(radiusSlider, gapSlider, towersSlider)) {
            s.setPreferredSize(new Dimension(200, s.getPreferredSize().height));
            // ширина колонки -- по подписи (у радиуса она длинная): ползунок тянется на всю колонку
            s.setMaximumSize(new Dimension(Integer.MAX_VALUE, s.getPreferredSize().height));
            s.setFocusable(true);
            s.addMouseListener(new java.awt.event.MouseAdapter() {
                @Override public void mouseClicked(java.awt.event.MouseEvent e) {
                    if (s.isEnabled() && javax.swing.SwingUtilities.isLeftMouseButton(e)) {
                        wheelSlider = s;
                        wheelRemainder = 0;
                        s.requestFocusInWindow();
                    }
                }
            });
            s.addFocusListener(new java.awt.event.FocusAdapter() {
                @Override public void focusLost(java.awt.event.FocusEvent e) {
                    if (wheelSlider == s) { wheelSlider = null; wheelRemainder = 0; }
                }
            });
            s.addMouseWheelListener(e -> {
                if (wheelSlider != s || !s.isEnabled() || s.getValueIsAdjusting()) return;
                e.consume(); // One wheel notch is one model tick, independent of OS scroll-line settings.
                wheelRemainder += e.getPreciseWheelRotation();
                int ticks = (int) wheelRemainder;
                wheelRemainder -= ticks;
                if (ticks == 0) return;
                if (s == radiusSlider) {
                    double next = StructureSliderMath.stepCurveRadius(radiusMm, cabinetWidthMm(),
                            radiusSnap.isSelected() ? stepValue(radiusStep) : 0,
                            angleSnap.isSelected() ? stepValue(angleStep) : 0, -ticks);
                    if (setRadiusValue(next)) {
                        liveTimer.stop();
                        updateLabelsFromSliders();
                        applyFromSliders(false);
                    }
                } else {
                    int value = (int) Math.max(s.getMinimum(), Math.min(s.getMaximum(), (long) s.getValue() - ticks));
                    s.setValue(value);
                }
            });
        }
        add(row, BorderLayout.CENTER);
        statusLabel.setForeground(Palette.WARN);
        statusLabel.setBorder(BorderFactory.createEmptyBorder(0, 10, 0, 0));
        JPanel feedback = new JPanel(new BorderLayout(0, 2));
        resultLabel.setBorder(BorderFactory.createEmptyBorder(0, 10, 0, 0));
        feedback.add(resultLabel, BorderLayout.NORTH);
        feedback.add(statusLabel, BorderLayout.CENTER);
        add(feedback, BorderLayout.SOUTH);

        shapeCombo.addActionListener(e -> {
            if (!syncing) {
                applyFromSliders(false);
            }
        });
        for (JSlider s : List.of(radiusSlider, gapSlider, towersSlider)) {
            s.addChangeListener(e -> onSliderChanged(s));
        }
        syncFromModel();
    }

    private JPanel valueRow(JSpinner field, String unit) {
        JPanel row = new JPanel(new FlowLayout(FlowLayout.LEFT, 4, 0));
        row.add(field);
        row.add(new JLabel(structureText(unit)));
        return row;
    }

    private void configureValue(JSpinner field, String name, String labelKey) {
        field.setName(name);
        field.setEditor(new JSpinner.NumberEditor(field, field == radiusValue ? "0.###" : "0"));
        field.setPreferredSize(new Dimension(108, field.getPreferredSize().height));
        field.getAccessibleContext().setAccessibleName(structureText(labelKey));
        field.setToolTipText(structureText("input.tip"));
        field.addChangeListener(e -> {
            if (syncing || !field.isEnabled()) return;
            Screen s = model.getCurrentScreen();
            if (s == null) return;
            double value = ((Number) field.getValue()).doubleValue();
            if (!Double.isFinite(value)) { syncFromModel(); return; }
            liveTimer.stop();
            double radius = field == radiusValue ? snapRadius(value, false) : s.getStructureCurveRadiusMm();
            double gap = field == gapValue ? value : s.getStructureTowerGapMm();
            int towers = field == towersValue ? (int) value : s.getStructureSeparateTowerCount();
            if (!Double.isFinite(radius)) { syncFromModel(); return; }
            controller.apply(s.getStructureCurveType(), radius, gap, towers, false);
            syncFromModel();
        });
    }

    private JPanel snapOptions(JCheckBox enabled, JSpinner step, String name, String unit) {
        enabled.setName("structure3d" + name + "Snap");
        step.setName("structure3d" + name + "Step");
        step.setPreferredSize(new Dimension(105, step.getPreferredSize().height));
        MathFields.enableExpressions(step);
        step.setEnabled(false);
        step.setToolTipText(structureText("snap.tip"));
        enabled.setToolTipText(structureText("snap.tip"));
        enabled.addActionListener(e -> {
            step.setEnabled(enabled.isEnabled() && enabled.isSelected());
            updateStepStatus();
        });
        step.addChangeListener(e -> updateStepStatus());
        JPanel row = new JPanel(new FlowLayout(FlowLayout.LEFT, 3, 0));
        row.add(enabled);
        row.add(step);
        row.add(new JLabel(structureText(unit)));
        return row;
    }

    private static double stepValue(JSpinner spinner) {
        return ((Number) spinner.getValue()).doubleValue();
    }

    private double cabinetWidthMm() {
        Screen screen = model.getCurrentScreen();
        CabinetType type = screen != null ? model.typeOf(screen) : null;
        return type != null && type.getWidthMm() > 0 ? type.getWidthMm() : 500;
    }

    private double snapRadius(double requested, boolean shift) {
        return StructureSliderMath.snapCurveRadius(requested, cabinetWidthMm(),
                radiusSnap.isSelected() ? stepValue(radiusStep) : shift ? 500 : 0,
                angleSnap.isSelected() ? stepValue(angleStep) : 0);
    }

    private void updateStepStatus() {
        boolean feasible = Double.isFinite(snapRadius(radiusMm, false));
        stepStatus.setText(structureText(!feasible ? "snap.unavailable"
                : angleSnap.isSelected() ? "snap.anglePriority"
                : radiusSnap.isSelected() ? "snap.radiusActive" : "snap.free"));
    }

    /** Preserve the exact angle-derived radius; round only the thumb position. */
    private boolean setRadiusValue(double next) {
        if (!Double.isFinite(next)) {
            updateStepStatus();
            next = radiusMm;
        }
        boolean changed = Math.abs(radiusMm - next) > 1e-9;
        radiusMm = next;
        boolean previous = syncing;
        syncing = true;
        try { radiusSlider.setValue(StructureSliderMath.radiusToTick(next)); }
        finally { syncing = previous; }
        return changed;
    }

    private static JPanel column(JLabel label, java.awt.Component control, java.awt.Component... options) {
        JPanel p = new JPanel();
        p.setLayout(new BoxLayout(p, BoxLayout.Y_AXIS));
        label.setAlignmentX(LEFT_ALIGNMENT);
        if (control instanceof javax.swing.JComponent jc) {
            jc.setAlignmentX(LEFT_ALIGNMENT);
        }
        p.add(label);
        p.add(Box.createVerticalStrut(2));
        p.add(control);
        for (var option : options) {
            if (option instanceof javax.swing.JComponent jc) jc.setAlignmentX(LEFT_ALIGNMENT);
            p.add(option);
        }
        return p;
    }

    private void onSliderChanged(JSlider source) {
        if (syncing) {
            return;
        }
        var event = java.awt.EventQueue.getCurrentEvent();
        boolean shift = event instanceof java.awt.event.InputEvent input && input.isShiftDown();
        if (source == radiusSlider) {
            setRadiusValue(snapRadius(StructureSliderMath.tickToRadiusMm(source.getValue()), shift));
        } else if (source == gapSlider && shift && !(event instanceof java.awt.event.MouseWheelEvent)) {
            int snapped = (int) Math.round(source.getValue() / 500.0) * 500;
            syncing = true;
            try { source.setValue(snapped); } finally { syncing = false; }
        }
        updateLabelsFromSliders();
        if (source.getValueIsAdjusting()) {
            liveTimer.restart(); // коалесцирование: пересчёт последнего значения за интервал
        } else {
            liveTimer.stop();
            applyFromSliders(false); // отпускание / щелчок — сразу и завершает жест
        }
    }

    /** Пересчитывает конструктив по текущим положениям ползунков. */
    private void applyFromSliders(boolean adjusting) {
        if (syncing || !controller.applicable()) {
            return;
        }
        ScreenCurveType type = selectedType();
        controller.apply(type, radiusMm,
                StructureSliderMath.tickToGapMm(gapSlider.getValue(), type), towersSlider.getValue(), adjusting);
    }

    private ScreenCurveType selectedType() {
        Object sel = shapeCombo.getSelectedItem();
        return sel instanceof ScreenCurveType t ? t : ScreenCurveType.FLAT;
    }

    /** Живые подписи по положению ползунков (до пересчёта модели), чтобы число под пальцем
     *  менялось без задержки коалесцирования. */
    private void updateLabelsFromSliders() {
        Screen s = model.getCurrentScreen();
        ScreenCurveType type = selectedType();
        double radius = radiusMm;
        double gap = StructureSliderMath.tickToGapMm(gapSlider.getValue(), type);
        boolean separate = StructureCurveMath.separateTowers(type, gap);
        radiusLabel.setText(radiusText(s, type.isCurved(), radius));
        gapLabel.setText(StructureSliderMath.gapLabel(separate, gap));
        int towers = towersSlider.getValue();
        towersLabel.setText(StructureSliderMath.towerLabel(separate, towers,
                towers > 0 ? towers : Math.max(1, controller.autoTowerCount())));
    }

    private String radiusText(Screen s, boolean curved, double radiusMm) {
        CabinetType t = s != null ? model.typeOf(s) : null;
        double w = t != null && t.getWidthMm() > 0 ? t.getWidthMm() : 500;
        double angle = StructureCurveMath.cabinetAngleDeg(w, radiusMm);
        double arc = Double.isNaN(angle) || s == null ? Double.NaN : angle * s.getCols();
        return StructureSliderMath.radiusLabel(curved, (angleSnap.isSelected() || s != null && s.isStructureCurveByAngle()), radiusMm, angle, arc);
    }

    /** Заполняет ползунки, подписи и строку предупреждений из ТЕКУЩЕГО экрана модели —
     *  вызывается при открытии и после каждого изменения модели (в т.ч. от полей «Сетапа»,
     *  Ctrl+Z и самих ползунков). Ползунок, который сейчас тянут мышью, не трогается — иначе
     *  он «дёргался» бы под пальцем. */
    public void syncFromModel() {
        Screen s = model.getCurrentScreen();
        boolean structure = s != null && s.getMountType() == ScreenMountType.STRUCTURE;
        syncing = true;
        try {
            shapeCombo.setEnabled(s != null && s.getScreenPath()==null);
            if (s == null) {
                resultLabel.setText(" ");
                radiusSlider.setEnabled(false);
                gapSlider.setEnabled(false);
                towersSlider.setEnabled(false);
                radiusLabel.setText(libraryText("radius"));
                gapLabel.setText(libraryText("towerSpacing"));
                towersLabel.setText(libraryText("towerCount"));
                statusLabel.setText(s == null ? libraryText("selectAScreen") : libraryText("slidersAreAvailableOnlyForGroundSupport"));
                return;
            }
            ScreenCurveType type = s.getStructureCurveType();
            boolean separate = StructureCurveMath.separateTowers(s);
            shapeCombo.setSelectedItem(type);
            if (!radiusSlider.getValueIsAdjusting()) radiusMm = s.getStructureCurveRadiusMm();
            setIfIdle(radiusSlider, StructureSliderMath.radiusToTick(s.getStructureCurveRadiusMm()));
            gapSlider.setMinimum(StructureSliderMath.minGapTick(type));
            setIfIdle(gapSlider, StructureSliderMath.gapToTick(s.getStructureTowerGapMm()));
            int auto = controller.autoTowerCount();
            int max = StructureSliderMath.maxTowerCount(auto);
            if (!towersSlider.getValueIsAdjusting()) {
                towersSlider.setMaximum(Math.max(max, s.getStructureSeparateTowerCount()));
            }
            setIfIdle(towersSlider, StructureSliderMath.clampTowerCount(s.getStructureSeparateTowerCount(),
                    towersSlider.getMaximum()));
            radiusSlider.setEnabled(type.isCurved() && s.getScreenPath()==null);
            gapSlider.setEnabled(structure && !s.isStructureManualLayout() && s.getScreenPath()==null);
            towersSlider.setEnabled(structure && separate && !s.isStructureManualLayout() && s.getScreenPath()==null);

            radiusValue.setValue(s.getStructureCurveRadiusMm());
            ((SpinnerNumberModel) gapValue.getModel()).setMinimum(StructureSliderMath.minGapTick(type));
            gapValue.setValue((int) Math.round(s.getStructureTowerGapMm()));
            towersValue.setValue(s.getStructureSeparateTowerCount());

            radiusLabel.setText(radiusText(s, type.isCurved(), s.getStructureCurveRadiusMm()));
            gapLabel.setText(StructureSliderMath.gapLabel(separate, s.getStructureTowerGapMm()));
            int standing = separate ? s.getStructureTowerCount() / 2 : s.getStructureTowerCount();
            towersLabel.setText(s.isStructureManualLayout()
                    ? structureText("result.manualTowers", s.getStructureTowerPlacements().size())
                    : StructureSliderMath.towerLabel(separate, s.getStructureSeparateTowerCount(),
                            separate ? Math.max(standing, auto) : standing));
            if (structure) {
                StructureCalc.Result result = StructureCalc.compute(s, model.typeOf(s), model.getWorkspace());
                resultLabel.setText(structureText(s.isStructureManualLayout() ? "result.manual" : "result.auto",
                        result.totalFrameCount(), result.cupCount(), result.boltCount()));
            } else {
                resultLabel.setText(" ");
            }
            List<String> warnings = controller.warnings();
            statusLabel.setText(warnings.isEmpty() ? " "
                    : "<html><div style='width:" + STATUS_WIDTH_PX + "px'>⚠ " + String.join("<br>⚠ ", warnings)
                    + "</div></html>");
        } finally {
            radiusValue.setEnabled(radiusSlider.isEnabled());
            gapValue.setEnabled(gapSlider.isEnabled());
            towersValue.setEnabled(towersSlider.isEnabled());
            radiusSnap.setEnabled(radiusSlider.isEnabled());
            angleSnap.setEnabled(radiusSlider.isEnabled());
            radiusStep.setEnabled(radiusSnap.isEnabled() && radiusSnap.isSelected());
            angleStep.setEnabled(angleSnap.isEnabled() && angleSnap.isSelected());
            updateStepStatus();
            syncing = false;
        }
    }

    private static void setIfIdle(JSlider slider, int value) {
        if (!slider.getValueIsAdjusting() && slider.getValue() != value) {
            slider.setValue(value);
        }
    }

    // ---- для тестов ----

    JSlider radiusSlider() {
        return radiusSlider;
    }

    JSlider gapSlider() {
        return gapSlider;
    }

    JSlider towersSlider() {
        return towersSlider;
    }

    JComboBox<ScreenCurveType> shapeCombo() {
        return shapeCombo;
    }

    String radiusText() {
        return radiusLabel.getText();
    }

    String gapText() {
        return gapLabel.getText();
    }

    String towersText() {
        return towersLabel.getText();
    }

    String statusText() {
        return statusLabel.getText();
    }

    StructureSliderController controller() {
        return controller;
    }

    JSpinner radiusValue() { return radiusValue; }
    JSpinner gapValue() { return gapValue; }
    JSpinner towersValue() { return towersValue; }
    String resultText() { return resultLabel.getText(); }
}
