package com.vjstb.ledscheme.ui;

import com.vjstb.ledscheme.model.Screen;
import com.vjstb.ledscheme.service.AppModel;
import com.vjstb.ledscheme.service.SceneStats;
import com.vjstb.ledscheme.service.ScreenLogic;
import com.vjstb.ledscheme.service.ScreenStats;
import com.vjstb.ledscheme.settings.SettingsManager;
import com.vjstb.ledscheme.theme.VisualTheme.Instrument;
import java.awt.BorderLayout;
import java.awt.Dimension;
import javax.swing.*;

import static com.vjstb.ledscheme.ui.ThemeStudioTools.t;

/** A presentation of an application value. Only its binding and layout belong to the theme. */
final class BoundInstrument extends JPanel {
    final Instrument definition;
    private final AppModel model;
    private final SettingsManager settings;
    private final JLabel value = new JLabel();
    private JProgressBar gauge;
    private JSlider slider;
    private JSpinner number;
    private boolean syncing, dragging;
    private Screen displayed, dragScreen;

    BoundInstrument(Instrument definition, AppModel model, SettingsManager settings) {
        super(new BorderLayout(4, 2));
        this.definition = definition;
        this.model = model;
        this.settings = settings;
        setName("instrument." + definition.id());
        putClientProperty(StageLayerLayout.SLOT, definition.id());
        putClientProperty(ThemeElementCatalog.ROLE, getName());
        setBorder(BorderFactory.createTitledBorder(t("value." + definition.binding())));
        add(value);
        if (definition.kind().equals("indicator") && (definition.binding().equals("patched") || definition.binding().equals("snapStrength"))) {
            gauge = new JProgressBar(0,100);
            gauge.getAccessibleContext().setAccessibleName(t("value."+definition.binding()));
            add(gauge, BorderLayout.SOUTH);
        }
        if (definition.kind().equals("slider")) {
            slider = new JSlider(min(), max());
            slider.getAccessibleContext().setAccessibleName(t("value."+definition.binding()));
            slider.addChangeListener(e -> {
                if (syncing) return;
                if (slider.getValueIsAdjusting()) {
                    if (!dragging) dragScreen = displayed;
                    dragging = true;
                    value.setText(format(slider.getValue()));
                } else {
                    if (!dragging || !position() || dragScreen == model.getCurrentScreen()) write(slider.getValue());
                    dragging = false;
                }
            });
            add(slider, BorderLayout.SOUTH);
        } else if (definition.kind().equals("number")) {
            number = new JSpinner(new SpinnerNumberModel(0d, null, null, 1d));
            if (!position()) number.setModel(new SpinnerNumberModel(min(), min(), max(), 1));
            MathFields.enableExpressions(number);
            number.getAccessibleContext().setAccessibleName(t("value."+definition.binding()));
            number.addChangeListener(e -> { if (!syncing) write(((Number)number.getValue()).doubleValue()); });
            add(number, BorderLayout.SOUTH);
        }
        setPreferredSize(new Dimension(244, definition.kind().equals("indicator") ? 65 : 96));
    }

    private boolean position() { return definition.binding().equals("screenX") || definition.binding().equals("screenY"); }
    private int min() { return position() ? -10000 : definition.binding().equals("snapDistance") ? 2 : 10; }
    private int max() { return position() ? 10000 : definition.binding().equals("snapDistance") ? 40 : 100; }

    private void write(double n) {
        if (position()) {
            if (displayed == null || displayed != model.getCurrentScreen() || !Double.isFinite(n)) return;
            double x = displayed.getPosXMm(), y = displayed.getPosYMm();
            boolean horizontal = definition.binding().equals("screenX");
            if (Double.compare(horizontal ? x : y, n) != 0)
                model.updateScreenPosition(displayed, horizontal ? n : x, horizontal ? y : n);
        } else if (definition.binding().equals("snapDistance")) {
            if (settings.activeProfile().getSnapThresholdPx() != (int)n) settings.setSnapThresholdPx((int)n);
        } else if (settings.activeProfile().getSnapStrengthPercent() != (int)n) settings.setSnapStrengthPercent((int)n);
    }

    /** Evaluate a scene or screen calculation at most once per window refresh. */
    static final class Values {
        final AppModel model;
        private SceneStats scene;
        private ScreenStats screen;
        Values(AppModel model) { this.model = model; }
        SceneStats scene() {
            if (scene == null) scene = ScreenLogic.sceneStats(model.getCurrentScene(), model.getWorkspace());
            return scene;
        }
        ScreenStats screen() {
            var s = model.getCurrentScreen();
            if (screen == null) screen = ScreenLogic.stats(s, model.typeOf(s), model.getWorkspace());
            return screen;
        }
    }

    private String format(double n) { return UiKit.fmt(n); }

    void refresh(Values v) {
        String binding = definition.binding();
        displayed = model.getCurrentScreen();
        var scene = model.getCurrentScene();
        Double n = switch (binding) {
            case "snapStrength" -> (double)settings.activeProfile().getSnapStrengthPercent();
            case "snapDistance" -> (double)settings.activeProfile().getSnapThresholdPx();
            case "patched" -> displayed == null ? null : com.vjstb.ledscheme.service.NovaLctScrWriter.patchedPercent(displayed,scene,model.getWorkspace());
            case "sceneScreens" -> scene == null ? null : (double)scene.getScreens().size();
            case "sceneCabinets" -> scene == null ? null : (double)v.scene().totalCabinetCount();
            case "sceneWeight" -> scene == null ? null : v.scene().totalWeightKg();
            case "scenePower" -> scene == null ? null : v.scene().totalPowerW();
            case "screenX" -> displayed == null ? null : displayed.getPosXMm();
            case "screenY" -> displayed == null ? null : displayed.getPosYMm();
            case "screenWeight" -> displayed == null ? null : v.screen().totalWeightKg();
            case "screenPower" -> displayed == null ? null : v.screen().totalPowerW();
            case "screenCabinets" -> displayed == null ? null : (double)v.screen().activeCabinetCount();
            case "phase1","phase2","phase3" -> displayed == null ? null : v.screen().phasePowerW()[binding.charAt(5)-'0'];
            default -> throw new IllegalArgumentException(binding);
        };
        syncing = true;
        try {
            String context = binding.startsWith("scene") && scene != null ? scene.getName()
                    : !binding.startsWith("snap") && displayed != null ? displayed.getName() : "";
            if (!dragging) value.setText(n == null ? t(binding.equals("patched") && displayed != null ? "value.noCabinets" : binding.startsWith("scene") ? "value.needScene" : "value.needScreen")
                    : (context == null || context.isBlank() ? "" : context + "  ·  ") + format(n));
            value.putClientProperty("html.disable", true);
            if (gauge != null) {
                gauge.setVisible(n != null);
                if (n != null) gauge.setValue((int)Math.round(n));
            }
            if (number != null) {
                number.setEnabled(n != null);
                if (n != null && Double.compare(((Number)number.getValue()).doubleValue(), n) != 0) {
                    if (position()) number.setValue(n); else number.setValue(n.intValue());
                }
            }
            if (slider != null) {
                slider.setEnabled(n != null);
                if (n != null && !dragging) {
                    // Keep the thumb on-scale even for installations outside the default +/-10 m window.
                    slider.setMinimum(Math.min(min(), (int)Math.floor(n)));
                    slider.setMaximum(Math.max(max(), (int)Math.ceil(n)));
                    slider.setValue((int)Math.round(n));
                }
            }
        } finally { syncing = false; }
    }
}
