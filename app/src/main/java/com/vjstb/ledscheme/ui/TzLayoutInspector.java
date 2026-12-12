package com.vjstb.ledscheme.ui;

import com.vjstb.ledscheme.i18n.UiText;
import com.vjstb.ledscheme.model.TzLayout;
import java.awt.*;
import java.util.function.Consumer;
import javax.swing.*;

/** Numeric alternatives to preview gestures, in the same units as PDF and Word. */
final class TzLayoutInspector extends JPanel {
    private final JSpinner width = spin(100, 5, 100), left = spin(-1, -1, 95), height = spin(0, 0, 650), before = spin(0, 0, 650), after = spin(0, 0, 650);
    private final JCheckBox caption = new JCheckBox(text("captionVisible")), crop = new JCheckBox(text("crop"));
    private final JLabel heightLabel = new JLabel();
    private final JCheckBox beside = new JCheckBox(text("beside"));
    private final JComboBox<TzLayout.VerticalAlign> vertical = new JComboBox<>(TzLayout.VerticalAlign.values());
    private final JLabel verticalLabel = new JLabel(text("vertical"));
    private boolean loading;
    Consumer<TzLayout> edited = l -> { };
    Runnable reset = () -> { };
    TzLayoutInspector() {
        super(new GridBagLayout()); setBorder(BorderFactory.createEmptyBorder(10, 10, 10, 10));
        row(0, new JLabel(text("width")), width); row(1, new JLabel(text("left")), left);
        row(2, heightLabel, height); row(3, new JLabel(text("before")), before); row(4, new JLabel(text("after")), after);
        fullRow(5, beside); row(6, verticalLabel, vertical);
        fullRow(7, caption); fullRow(8, crop);
        JButton restore = new JButton(text("reset")); restore.addActionListener(e -> reset.run()); fullRow(9, restore);
        JLabel hint = new JLabel("<html><body style='width:230px'>" + text("hint")); fullRow(10, hint);
        GridBagConstraints end = new GridBagConstraints(); end.gridy = 11; end.weighty = 1; add(new JPanel(), end);
        beside.setName("tz.layout.beside"); vertical.setName("tz.layout.vertical");
        vertical.setRenderer((list, value, index, selected, focused) -> {
            JLabel label = new JLabel(value == null ? "" : text("vertical." + value.name())); label.setOpaque(true);
            label.setBackground(selected ? list.getSelectionBackground() : list.getBackground()); label.setForeground(selected ? list.getSelectionForeground() : list.getForeground()); return label;
        });
        width.setName("tz.layout.width"); left.setName("tz.layout.left"); height.setName("tz.layout.height");
        for (JSpinner s : new JSpinner[]{width, left, height, before, after}) { MathFields.enableExpressions(s); s.addChangeListener(e -> publish()); }
        caption.addActionListener(e -> publish()); crop.addActionListener(e -> publish());
        beside.addActionListener(e -> publish()); vertical.addActionListener(e -> publish());
    }
    private static String text(String key) { return UiText.get("sceneMediaUi", "brief.layout." + key); }
    private static JSpinner spin(double value, double min, double max) { return new JSpinner(new SpinnerNumberModel(value, min, max, 1.0)); }
    private void row(int n, JComponent label, JComponent field) {
        GridBagConstraints c = new GridBagConstraints(); c.gridy = n; c.insets = new Insets(5, 2, 5, 6); c.anchor = GridBagConstraints.WEST;
        c.gridx = 0; add(label, c); c.gridx = 1; c.fill = GridBagConstraints.HORIZONTAL; c.weightx = 1; add(field, c);
    }
    private void fullRow(int n, JComponent field) {
        GridBagConstraints c = new GridBagConstraints(); c.gridy = n; c.gridx = 0; c.gridwidth = 2;
        c.insets = new Insets(5, 2, 5, 6); c.anchor = GridBagConstraints.WEST; c.fill = GridBagConstraints.HORIZONTAL; c.weightx = 1; add(field, c);
    }
    void showLayout(TzLayout layout, boolean image, boolean section) {
        loading = true;
        try {
            width.setValue(layout.getWidthPercent()); left.setValue(layout.getLeftPercent()); height.setValue(layout.getHeightPt());
            before.setValue(layout.getBeforePt()); after.setValue(layout.getAfterPt()); caption.setSelected(layout.isCaptionVisible()); crop.setSelected(layout.isCrop());
            caption.setVisible(image); crop.setVisible(image); heightLabel.setText(text(image ? "imageHeight" : "minHeight"));
            beside.setVisible(section); vertical.setVisible(section); verticalLabel.setVisible(section);
            beside.setSelected(layout.isBesidePrevious()); vertical.setSelectedItem(layout.getVerticalAlign());
        } finally { loading = false; }
    }
    private void publish() {
        if (loading) return;
        TzLayout l = new TzLayout(); l.setWidthPercent(((Number) width.getValue()).doubleValue()); l.setLeftPercent(((Number) left.getValue()).doubleValue());
        l.setHeightPt(((Number) height.getValue()).doubleValue()); l.setBeforePt(((Number) before.getValue()).doubleValue()); l.setAfterPt(((Number) after.getValue()).doubleValue());
        l.setCaptionVisible(caption.isSelected()); l.setCrop(crop.isSelected());
        l.setBesidePrevious(beside.isSelected()); l.setVerticalAlign((TzLayout.VerticalAlign) vertical.getSelectedItem()); edited.accept(l);
    }
}
