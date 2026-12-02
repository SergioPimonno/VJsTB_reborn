package com.vjstb.ledscheme.edidui;

import com.vjstb.ledscheme.deviceedid.EdidReader;
import com.vjstb.ledscheme.deviceedid.EdidTimingEditor;
import com.vjstb.ledscheme.ui.MathExpr;
import java.awt.*;
import java.util.LinkedHashMap;
import java.util.Map;
import javax.swing.*;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;

/** Explicit offline timings. Preview never edits the document; edits invalidate the previous preview. */
final class EdidTimingPanel extends JPanel {
    private final EdidPanel parent;
    private final JComboBox<Slot> slots = new JComboBox<>();
    private final Map<String, JTextField> fields = new LinkedHashMap<>();
    private final JCheckBox hPositive, vPositive;
    private final JTextArea result = new JTextArea(3, 1);
    private final JButton preview, apply, undo;
    private EdidReader.Document previewSource;
    private EdidTimingEditor.Result previewResult;
    private boolean available = true, canUndo;

    EdidTimingPanel(EdidPanel parent) {
        this.parent = parent; setName("timingEditor"); setLayout(new BorderLayout(8, 8));
        setBorder(BorderFactory.createEmptyBorder(8, 8, 8, 8));
        var top = new JPanel(new BorderLayout(8, 0));
        var label = new JLabel(parent.text("timingSlot")); label.setLabelFor(slots); top.add(label, BorderLayout.WEST);
        slots.setName("timingSlot"); slots.getAccessibleContext().setAccessibleName(label.getText()); top.add(slots, BorderLayout.CENTER); add(top, BorderLayout.NORTH);
        var form = new JPanel(new GridBagLayout());
        cell(form, new JLabel(parent.text("timingHorizontal")), 1, 0);
        cell(form, new JLabel(parent.text("timingVertical")), 2, 0);
        String[] parts = {"Active", "Blank", "Front", "Sync"};
        for (int r = 0; r < parts.length; r++) {
            cell(form, new JLabel(parent.text("timing" + parts[r])), 0, r + 1);
            field(form, "timingH" + parts[r], 1, r + 1); field(form, "timingV" + parts[r], 2, r + 1);
        }
        cell(form, new JLabel(parent.text("timingClock")), 0, 5); field(form, "timingClock", 1, 5);
        hPositive = new JCheckBox(parent.text("timingHPositive")); vPositive = new JCheckBox(parent.text("timingVPositive"));
        hPositive.setName("timingHPositive"); vPositive.setName("timingVPositive");
        cell(form, hPositive, 1, 6); cell(form, vPositive, 2, 6);
        var scroll = new JScrollPane(form); scroll.setBorder(null); scroll.getVerticalScrollBar().setUnitIncrement(24); add(scroll, BorderLayout.CENTER);
        var bottom = new JPanel(new BorderLayout(0, 8));
        result.setName("timingResult"); result.setEditable(false); result.setLineWrap(true); result.setWrapStyleWord(true);
        result.setOpaque(false); result.setForeground(UIManager.getColor("Label.foreground"));
        result.getAccessibleContext().setAccessibleName(parent.text("timingPreview")); bottom.add(result, BorderLayout.CENTER);
        var actions = new JPanel(new GridLayout(1, 3, 8, 0));
        preview = button(actions, "timingPreview", this::preview);
        apply = button(actions, "timingApply", () -> { if (previewResult != null) parent.applyTiming(previewSource, previewResult); });
        undo = button(actions, "timingUndo", () -> parent.getActionMap().get("undoTiming").actionPerformed(null));
        bottom.add(actions, BorderLayout.SOUTH); add(bottom, BorderLayout.SOUTH);
        slots.addActionListener(e -> populate()); hPositive.addActionListener(e -> invalidatePreview()); vPositive.addActionListener(e -> invalidatePreview());
    }
    private void cell(JPanel form, JComponent component, int x, int y) {
        var c = new GridBagConstraints(); c.gridx = x; c.gridy = y; c.weightx = x == 0 ? 0 : 1;
        c.fill = GridBagConstraints.HORIZONTAL; c.anchor = GridBagConstraints.LINE_START; c.insets = new Insets(2, 4, 2, 8); form.add(component, c);
    }
    private void field(JPanel form, String key, int x, int y) {
        var field = new JTextField(12); field.setName(key); field.getAccessibleContext().setAccessibleName(parent.text(key));
        field.setToolTipText(parent.text("timingExpression")); fields.put(key, field); cell(form, field, x, y);
        // MathFields only exposes rounding spinner/table editors. Use its existing MathExpr parser directly:
        // EDID integer fields must reject fractions and invalid suffixes rather than normalize them on focus loss.
        field.getDocument().addDocumentListener(new DocumentListener() {
            public void insertUpdate(DocumentEvent e) { invalidatePreview(); }
            public void removeUpdate(DocumentEvent e) { invalidatePreview(); }
            public void changedUpdate(DocumentEvent e) { invalidatePreview(); }
        });
    }
    private JButton button(JPanel actions, String key, Runnable action) {
        var button = new JButton(parent.text(key)); button.setName(key); button.addActionListener(e -> action.run()); actions.add(button); return button;
    }
    void sourceChanged() {
        var previous = (Slot) slots.getSelectedItem(); slots.removeAllItems();
        var document = parent.document();
        if (document != null) for (var timing : document.timings()) {
            try {
                EdidTimingEditor.replace(document, (timing.offset() - 54) / 18, from(timing));
                slots.addItem(new Slot((timing.offset() - 54) / 18, timing));
            } catch (IllegalArgumentException unsupported) { /* View-only modes stay visible in the DTD table. */ }
        }
        if (previous != null) for (int i = 0; i < slots.getItemCount(); i++) if (slots.getItemAt(i).index() == previous.index()) slots.setSelectedIndex(i);
        populate();
    }
    private static EdidTimingEditor.Timing from(EdidReader.Timing timing) {
        return new EdidTimingEditor.Timing(timing.pixelClockHz(), timing.horizontalActive(), timing.horizontalBlanking(),
                timing.verticalActiveEncoded(), timing.verticalBlankingEncoded(), timing.horizontalSyncOffset(), timing.horizontalSyncWidth(),
                timing.verticalSyncOffsetEncoded(), timing.verticalSyncWidthEncoded(), (timing.flags() & 2) != 0, (timing.flags() & 4) != 0);
    }
    private void populate() {
        var slot = (Slot) slots.getSelectedItem();
        if (slot == null) { fields.values().forEach(f -> f.setText("")); }
        else {
            var t = slot.timing(); long[] values = {t.horizontalActive(), t.verticalActiveEncoded(), t.horizontalBlanking(), t.verticalBlankingEncoded(),
                    t.horizontalSyncOffset(), t.verticalSyncOffsetEncoded(), t.horizontalSyncWidth(), t.verticalSyncWidthEncoded(), t.pixelClockHz()};
            int i = 0; for (var field : fields.values()) field.setText(Long.toString(values[i++]));
            hPositive.setSelected((t.flags() & 2) != 0); vPositive.setSelected((t.flags() & 4) != 0);
        }
        invalidatePreview();
    }
    private void invalidatePreview() {
        previewSource = null; previewResult = null;
        result.setText(parent.text(slots.getSelectedItem() == null ? "timingUnavailable" : "timingHint"));
        if (preview != null) updateActions(available, canUndo);
    }
    private int integer(String key) {
        var value = MathExpr.tryEval(fields.get(key).getText());
        if (value == null || !Double.isFinite(value) || value != Math.rint(value) || value < 0 || value > Integer.MAX_VALUE)
            throw new IllegalArgumentException(parent.text("timingInteger", parent.text(key)));
        return value.intValue();
    }
    private void preview() {
        invalidatePreview();
        try {
            int clock = range("timingClock", 10_000_000, 655_350_000);
            if (clock % 10_000 != 0) throw new IllegalArgumentException(parent.text("timingClockStep"));
            int ha = range("timingHActive", 1, 4095), hb = range("timingHBlank", 1, 4095);
            int va = range("timingVActive", 1, 4095), vb = range("timingVBlank", 1, 4095);
            int hf = range("timingHFront", 1, 1023), hs = range("timingHSync", 1, 1023);
            int vf = range("timingVFront", 1, 63), vs = range("timingVSync", 1, 63);
            if (hf + hs >= hb || vf + vs >= vb) throw new IllegalArgumentException(parent.text("timingPorches"));
            var timing = new EdidTimingEditor.Timing(clock, ha, hb, va, vb, hf, hs, vf, vs, hPositive.isSelected(), vPositive.isSelected());
            previewSource = parent.document(); previewResult = EdidTimingEditor.replace(previewSource, ((Slot) slots.getSelectedItem()).index(), timing);
            int ht = timing.horizontalActive() + timing.horizontalBlanking(), vt = timing.verticalActive() + timing.verticalBlanking();
            result.setText(parent.text("timingResult", ht, vt, (double) timing.pixelClockHz() / ht / vt,
                    timing.horizontalBlanking() - timing.horizontalFrontPorch() - timing.horizontalSyncWidth(),
                    timing.verticalBlanking() - timing.verticalFrontPorch() - timing.verticalSyncWidth(), previewResult.diff().changes().size()));
        } catch (IllegalArgumentException invalid) {
            previewSource = null; previewResult = null;
            result.setText(parent.text("timingInvalid") + " " + invalid.getMessage());
        }
        updateActions(available, canUndo);
    }
    private int range(String key, int min, int max) {
        int value = integer(key);
        if (value < min || value > max) throw new IllegalArgumentException(parent.text("timingRange", parent.text(key), min, max));
        return value;
    }
    void updateActions(boolean available, boolean canUndo) {
        this.available = available; this.canUndo = canUndo; boolean editable = available && slots.getSelectedItem() != null;
        slots.setEnabled(editable); fields.values().forEach(f -> f.setEnabled(editable)); hPositive.setEnabled(editable); vPositive.setEnabled(editable);
        preview.setEnabled(editable); apply.setEnabled(editable && previewResult != null && !previewResult.diff().identical()); undo.setEnabled(available && canUndo);
    }
    private record Slot(int index, EdidReader.Timing timing) {
        @Override public String toString() { return "DTD " + (index + 1) + " · " + timing.horizontalActive() + " × " + timing.verticalActiveEncoded(); }
    }
}
