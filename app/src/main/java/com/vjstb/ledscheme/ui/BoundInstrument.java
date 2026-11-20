package com.vjstb.ledscheme.ui;

import com.vjstb.ledscheme.i18n.UiText;
import com.vjstb.ledscheme.model.Screen;
import com.vjstb.ledscheme.service.AppModel;
import com.vjstb.ledscheme.settings.SettingsManager;
import com.vjstb.ledscheme.theme.ParameterCatalog;
import com.vjstb.ledscheme.theme.ParameterContext;
import com.vjstb.ledscheme.theme.ThemeParameter;
import com.vjstb.ledscheme.theme.VisualTheme.Instrument;
import java.awt.BorderLayout;
import java.awt.Dimension;
import javax.swing.*;

import static com.vjstb.ledscheme.ui.ThemeStudioTools.t;

/**
 * A presentation of a catalog value ({@link ThemeParameter}). Only the reference to the value, the followed object
 * and the layout belong to the theme; reading and writing go through the catalog, so a slider here and the source
 * panel's field run the same command. A value that cannot be resolved (module off, object deleted) keeps its place
 * and says why.
 */
final class BoundInstrument extends JPanel {
    final Instrument definition;
    private final AppModel model;
    private final SettingsManager settings;
    private final ThemeParameter parameter;
    /** The control actually built: what the theme asks for, if the value allows it. */
    private final String view;
    private final JLabel value = new JLabel();
    private JProgressBar gauge;
    private JSlider slider;
    private JSpinner number;
    private JCheckBox toggle;
    private JComboBox<String> list;
    private boolean syncing, dragging;
    private Screen dragScreen;
    private String shownTitle;

    BoundInstrument(Instrument definition, AppModel model, SettingsManager settings) {
        super(new BorderLayout(4, 2));
        this.definition = definition;
        this.model = model;
        this.settings = settings;
        this.parameter = ParameterCatalog.find(definition.parameter());
        this.view = parameter != null && parameter.views().contains(definition.kind()) ? definition.kind() : "indicator";
        setName("instrument." + definition.id());
        putClientProperty(StageLayerLayout.SLOT, definition.id());
        putClientProperty(ThemeElementCatalog.ROLE, getName());
        add(value);
        value.putClientProperty("html.disable", true);
        if (parameter != null) build();
        updateTitle();
        setPreferredSize(new Dimension(244, view.equals("indicator") ? 65 : 96));
    }

    private void build() {
        String name = parameter.display(english());
        switch (view) {
            case "indicator" -> {
                if (parameter.gauge() && parameter.min() != null && parameter.max() != null) {
                    gauge = new JProgressBar(0, 100);
                    gauge.getAccessibleContext().setAccessibleName(name);
                    add(gauge, BorderLayout.SOUTH);
                }
            }
            case "slider" -> {
                slider = new JSlider((int) Math.round(parameter.min()), (int) Math.round(parameter.max()));
                slider.getAccessibleContext().setAccessibleName(name);
                slider.addChangeListener(e -> {
                    if (syncing) return;
                    if (slider.getValueIsAdjusting()) {
                        if (!dragging) dragScreen = followedScreen();
                        dragging = true;
                        value.setText(UiKit.fmt(slider.getValue()));
                    } else {
                        // A drag that outlived its screen (selection changed meanwhile) must not move the new one.
                        if (!dragging || !positional() || dragScreen == followedScreen()) write((double) slider.getValue());
                        dragging = false;
                    }
                });
                add(slider, BorderLayout.SOUTH);
            }
            case "number" -> {
                double step = parameter.step() == null ? 1 : parameter.step();
                number = new JSpinner(parameter.integer()
                        ? new SpinnerNumberModel((int) Math.round(parameter.min() == null ? 0 : parameter.min()),
                                parameter.min() == null ? Integer.MIN_VALUE : (int) Math.round(parameter.min()),
                                parameter.max() == null ? Integer.MAX_VALUE : (int) Math.round(parameter.max()), (int) Math.max(1, step))
                        : new SpinnerNumberModel(0d, null, null, step));
                MathFields.enableExpressions(number);
                number.getAccessibleContext().setAccessibleName(name);
                number.addChangeListener(e -> { if (!syncing) write(((Number) number.getValue()).doubleValue()); });
                add(number, BorderLayout.SOUTH);
            }
            case "toggle" -> {
                toggle = new JCheckBox(t("value.on"));
                toggle.getAccessibleContext().setAccessibleName(name);
                toggle.addActionListener(e -> { if (!syncing) write(toggle.isSelected()); });
                add(toggle, BorderLayout.SOUTH);
            }
            case "list" -> {
                list = new JComboBox<>(parameter.choices().stream().map(c -> english() ? c.label().en() : c.label().ru())
                        .toArray(String[]::new));
                list.getAccessibleContext().setAccessibleName(name);
                list.addActionListener(e -> {
                    if (!syncing && list.getSelectedIndex() >= 0) write(parameter.choices().get(list.getSelectedIndex()).id());
                });
                add(list, BorderLayout.SOUTH);
            }
            default -> { }
        }
    }

    private static boolean english() { return "en".equals(UiText.locale().getLanguage()); }

    private boolean positional() { return parameter != null && parameter.id().startsWith("screen."); }

    private ParameterContext context(ParameterContext.Cache cache) {
        return ParameterContext.of(model, settings, definition.objectContext(), cache);
    }

    private Screen followedScreen() { return context(new ParameterContext.Cache()).screen(); }

    /** True when the catalog now knows a different set of facts about this value than when the widget was built. */
    boolean stale() {
        return (ParameterCatalog.find(definition.parameter()) == null) != (parameter == null);
    }

    private void write(Object n) {
        if (parameter == null) return;
        parameter.set(context(new ParameterContext.Cache()), n);
    }

    private void updateTitle() {
        String title = parameter == null ? String.valueOf(definition.parameter()) : parameter.display(english());
        if (title.equals(shownTitle)) return;
        shownTitle = title;
        setBorder(BorderFactory.createTitledBorder(title));
    }

    void refresh(ParameterContext.Cache cache) {
        updateTitle();
        var ctx = context(cache);
        // A value whose provider disappeared meanwhile (module removed) keeps its place and says so.
        boolean gone = parameter == null || ParameterCatalog.find(definition.parameter()) == null;
        String reason = gone ? "value.unknown" : parameter.unavailable(ctx);
        Object now = null;
        if (reason == null) {
            now = parameter.read().apply(ctx);
            if (now == null) reason = parameter.empty() != null ? parameter.empty()
                    : parameter.scope() == ThemeParameter.Scope.SCENE ? "value.needScene" : "value.needScreen";
        }
        syncing = true;
        try {
            if (!dragging) {
                if (reason != null) value.setText(t(reason, definition.parameter()));
                else {
                    String where = ctx.objectName(parameter.scope());
                    value.setText((where.isBlank() ? "" : where + "  ·  ") + text(now));
                }
            }
            boolean ok = reason == null;
            Double n = ok && now instanceof Double d ? d : null;
            if (gauge != null) {
                gauge.setVisible(n != null);
                if (n != null) gauge.setValue((int) Math.round((n - parameter.min()) * 100 / (parameter.max() - parameter.min())));
            }
            if (number != null) {
                number.setEnabled(n != null);
                if (n != null && Double.compare(((Number) number.getValue()).doubleValue(), n) != 0)
                    number.setValue(parameter.integer() ? (Object) (int) Math.round(n) : (Object) n);
            }
            if (slider != null) {
                slider.setEnabled(n != null);
                if (n != null && !dragging) {
                    // Keep the thumb on-scale even for installations outside the default window.
                    slider.setMinimum(Math.min((int) Math.round(parameter.min()), (int) Math.floor(n)));
                    slider.setMaximum(Math.max((int) Math.round(parameter.max()), (int) Math.ceil(n)));
                    slider.setValue((int) Math.round(n));
                }
            }
            if (toggle != null) {
                toggle.setEnabled(ok);
                if (ok) toggle.setSelected(Boolean.TRUE.equals(now));
            }
            if (list != null) {
                list.setEnabled(ok);
                if (ok && now instanceof String id) {
                    for (int i = 0; i < parameter.choices().size(); i++)
                        if (parameter.choices().get(i).id().equals(id)) list.setSelectedIndex(i);
                }
            }
        } finally { syncing = false; }
    }

    private String text(Object now) {
        if (now instanceof Boolean b) return t(b ? "value.on" : "value.off");
        if (now instanceof String id) {
            var choice = parameter.choice(id);
            return choice == null ? id : english() ? choice.label().en() : choice.label().ru();
        }
        return UiKit.fmt(((Number) now).doubleValue());
    }
}
