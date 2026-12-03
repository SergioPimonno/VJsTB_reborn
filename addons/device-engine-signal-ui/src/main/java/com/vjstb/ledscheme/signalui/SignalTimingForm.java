package com.vjstb.ledscheme.signalui;

import com.vjstb.ledscheme.devicesignal.SignalInspector.*;
import com.vjstb.ledscheme.service.VideoTimingCalc;
import com.vjstb.ledscheme.service.VideoTimingCalc.*;
import com.vjstb.ledscheme.ui.MathExpr;
import java.awt.*;
import java.awt.event.ActionEvent;
import java.text.NumberFormat;
import java.util.*;
import java.util.List;
import java.util.function.Function;
import javax.swing.*;
import javax.swing.event.*;
import javax.swing.undo.*;

/** Shared source/output timing form; delegates every formula and expression to existing host services. */
final class SignalTimingForm extends JPanel {
    private final Function<String,String> text;
    private final Runnable changed;
    private final NumberFormat numbers;
    private final Map<String,JTextField> fields = new LinkedHashMap<>();
    private final JComboBox<Standard> standard = new JComboBox<>(Standard.values());
    private final JComboBox<ColorFormat> color = new JComboBox<>(ColorFormat.values());
    private final UndoManager undo = new UndoManager();
    private Signal unchanged;
    private boolean undoing, populating, closed;
    SignalTimingForm(Locale locale, Function<String,String> text, Runnable changed) {
        super(new GridBagLayout()); this.text = text; this.changed = changed;
        numbers = NumberFormat.getNumberInstance(locale); numbers.setMaximumFractionDigits(12); numbers.setGroupingUsed(false);
        setBorder(BorderFactory.createTitledBorder(text.apply("signal"))); undo.setLimit(100);
        standard.setSelectedItem(Standard.CUSTOM); combo(standard, "standard"); combo(color, "color");
        row("standard", standard, 0); field("width", "1920", 1); field("height", "1080", 2);
        field("refresh", "59.94", 3); field("hBlank", "280", 4); field("vBlank", "45", 5);
        row("color", color, 6); field("depth", "8", 7);
        standard.setToolTipText(text.apply("standardHint"));
        fields.get("hBlank").setToolTipText(text.apply("blankHint")); fields.get("vBlank").setToolTipText(text.apply("blankHint"));
        standard.addActionListener(e -> blankEnabled());
        getInputMap(WHEN_ANCESTOR_OF_FOCUSED_COMPONENT).put(KeyStroke.getKeyStroke("control Z"), "undo");
        getActionMap().put("undo", new AbstractAction() { public void actionPerformed(ActionEvent e) { undo(); } });
        blankEnabled();
    }
    private void row(String key, JComponent input, int y) {
        var label = new JLabel(text.apply(key)); label.setLabelFor(input); input.setName(key); input.getAccessibleContext().setAccessibleName(label.getText());
        var c = new GridBagConstraints(); c.gridy = y; c.gridx = 0; c.anchor = GridBagConstraints.LINE_START; c.insets = new Insets(6, 8, 6, 8);
        add(label, c); c.gridx = 1; c.weightx = 1; c.fill = GridBagConstraints.HORIZONTAL; add(input, c);
    }
    private void edited() { if (!populating && !closed) { unchanged = null; changed.run(); } }
    private void field(String key, String value, int row) {
        var input = new JTextField(value, 9); fields.put(key, input); input.setToolTipText(text.apply("expressionHint")); row(key, input, row);
        // MathFields wraps spinners and rounds integers; use its MathExpr parser directly to reject fractional pixels.
        input.getDocument().addUndoableEditListener(e -> { if (!undoing && !populating) undo.addEdit(e.getEdit()); edited(); });
        input.getDocument().addDocumentListener(new DocumentListener() {
            public void insertUpdate(DocumentEvent e) { edited(); } public void removeUpdate(DocumentEvent e) { edited(); } public void changedUpdate(DocumentEvent e) { edited(); }
        });
    }
    private <T> void combo(JComboBox<T> combo, String key) {
        combo.setRenderer(new DefaultListCellRenderer() {
            public Component getListCellRendererComponent(JList<?> l, Object value, int i, boolean selected, boolean focus) {
                return super.getListCellRendererComponent(l, value == null ? "" : text.apply(key + "." + ((Enum<?>) value).name()), i, selected, focus);
            }
        });
        final Object[] previous = {combo.getSelectedItem()};
        combo.addActionListener(e -> {
            Object before = previous[0], after = combo.getSelectedItem(); previous[0] = after;
            if (!undoing && !populating && !Objects.equals(before, after)) undo.addEdit(new AbstractUndoableEdit() {
                public void undo() { super.undo(); combo.setSelectedItem(before); }
                public void redo() { super.redo(); combo.setSelectedItem(after); }
            });
            edited();
        });
    }
    private void blankEnabled() {
        boolean custom = standard.getSelectedItem() == Standard.CUSTOM;
        for (String key : List.of("hBlank", "vBlank")) fields.get(key).setEnabled(custom && !closed);
    }
    boolean canUndo() { return !closed && undo.canUndo(); }
    void undo() {
        if (!canUndo()) return; undoing = true;
        try { undo.undo(); } finally { undoing = false; edited(); }
    }
    private double value(String key, double min, double max, boolean integer) {
        var f = fields.get(key); String raw = f.getText(); Double n = raw.length() <= 128 ? MathExpr.tryEval(raw) : null;
        if (n == null || !Double.isFinite(n) || n < min || n > max || integer && n != Math.rint(n)) {
            f.requestFocusInWindow(); throw new IllegalArgumentException(text.apply(key) + ": " + text.apply(integer ? "integerRange" : "numberRange") + " " + numbers.format(min) + "–" + numbers.format(max));
        }
        return n;
    }
    Signal readSignal() {
        int width = (int) value("width", 1, 65535, true), height = (int) value("height", 1, 65535, true);
        double refresh = value("refresh", 0.001, 1000, false); boolean custom = standard.getSelectedItem() == Standard.CUSTOM;
        int hb = custom ? (int) value("hBlank", 0, 65535, true) : 0, vb = custom ? (int) value("vBlank", 0, 65535, true) : 0;
        int depth = (int) value("depth", 1, 32, true);
        if (unchanged != null) return unchanged;
        return new Signal(VideoTimingCalc.compute((Standard) standard.getSelectedItem(), new Input(width, height, refresh, false, false, false, hb, vb)),
                new Format((ColorFormat) color.getSelectedItem(), depth, Scan.PROGRESSIVE));
    }
    /** Preserve the exact clock/frequency fingerprint until the user actually edits a copied timing. */
    void setSignal(Signal signal) {
        if (signal.format().scan() != Scan.PROGRESSIVE) throw new IllegalArgumentException(text.apply("field.scan"));
        populating = true;
        try {
            standard.setSelectedItem(Standard.CUSTOM); color.setSelectedItem(signal.format().color());
            fields.get("width").setText(Integer.toString(signal.timing().hActive())); fields.get("height").setText(Integer.toString(signal.timing().vActive()));
            fields.get("refresh").setText(Double.toString(signal.timing().vFreqHz())); fields.get("hBlank").setText(Integer.toString(signal.timing().hBlank()));
            fields.get("vBlank").setText(Integer.toString(signal.timing().vBlank())); fields.get("depth").setText(Integer.toString(signal.format().bitsPerComponent()));
            undo.discardAllEdits(); unchanged = signal;
        } finally { populating = false; }
    }
    void close() { closed = true; undo.discardAllEdits(); standard.setEnabled(false); color.setEnabled(false); fields.values().forEach(f -> f.setEnabled(false)); }
}
