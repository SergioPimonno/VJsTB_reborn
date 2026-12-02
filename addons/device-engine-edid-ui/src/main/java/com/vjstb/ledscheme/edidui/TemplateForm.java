package com.vjstb.ledscheme.edidui;

import com.vjstb.ledscheme.deviceedid.EdidReader;
import static com.vjstb.ledscheme.edidui.EdidTemplateStore.*;
import java.awt.*;
import java.util.LinkedHashMap;
import java.util.Map;
import javax.swing.*;

/** Editable provenance; unknown identity is explicit and no hardware/official claim is preselected. */
final class TemplateForm extends JPanel {
    private final Map<String, JTextField> fields = new LinkedHashMap<>();
    private final JComboBox<Scope> scope = new JComboBox<>(Scope.values());
    private final JComboBox<Origin> origin = new JComboBox<>(Origin.values());
    private final JComboBox<Claim> claim = new JComboBox<>(Claim.values());
    private final EdidPanel parent;
    private int row;
    TemplateForm(EdidPanel parent, EdidReader.Document document) {
        this.parent = parent; setLayout(new GridBagLayout());
        field("templateTitle", "EDID"); combo("templateScope", scope, "scope."); field("templateOwner", "unknown");
        field("templateManufacturer", document.identity() != null && document.identity().manufacturer() != null ? document.identity().manufacturer() : "unknown");
        field("templateModel", "unknown"); field("templatePort", "unknown"); field("templateMode", "unknown"); field("templateVersion", "unknown");
        combo("templateOrigin", origin, "origin."); field("templateSource", "unknown"); combo("templateClaim", claim, "claim."); field("templateEvidence", "");
        var note = new JTextArea(parent.text("templateTrust"), 3, 42); note.setEditable(false); note.setLineWrap(true); note.setWrapStyleWord(true);
        note.setOpaque(false); note.setForeground(UIManager.getColor("Label.foreground"));
        var constraints = new GridBagConstraints(); constraints.gridx = 0; constraints.gridy = row; constraints.gridwidth = 2;
        constraints.fill = GridBagConstraints.HORIZONTAL; constraints.weightx = 1; constraints.insets = new Insets(10, 4, 4, 4); add(note, constraints);
    }
    private void field(String key, String value) { var field = new JTextField(value, 34); fields.put(key, field); addRow(key, field); }
    private <T extends Enum<T>> void combo(String key, JComboBox<T> combo, String prefix) {
        combo.setRenderer(new DefaultListCellRenderer() { @Override public Component getListCellRendererComponent(JList<?> list, Object value, int index, boolean selected, boolean focus) {
            return super.getListCellRendererComponent(list, value == null ? "" : parent.text(prefix + ((Enum<?>) value).name()), index, selected, focus);
        } }); addRow(key, combo);
    }
    private void addRow(String key, JComponent component) {
        component.setName(key); component.getAccessibleContext().setAccessibleName(parent.text(key));
        var label = new JLabel(parent.text(key)); label.setLabelFor(component);
        var c = new GridBagConstraints(); c.gridx = 0; c.gridy = row++; c.anchor = GridBagConstraints.LINE_START; c.insets = new Insets(4, 4, 4, 10); add(label, c);
        c.gridx = 1; c.weightx = 1; c.fill = GridBagConstraints.HORIZONTAL; c.insets = new Insets(4, 0, 4, 4); add(component, c);
    }
    private String value(String key) { return fields.get(key).getText(); }
    Metadata value() { return new Metadata(value("templateTitle"), (Scope) scope.getSelectedItem(), value("templateOwner"),
            value("templateManufacturer"), value("templateModel"), value("templatePort"), value("templateMode"), value("templateVersion"),
            (Origin) origin.getSelectedItem(), value("templateSource"), (Claim) claim.getSelectedItem(), value("templateEvidence")); }
}
