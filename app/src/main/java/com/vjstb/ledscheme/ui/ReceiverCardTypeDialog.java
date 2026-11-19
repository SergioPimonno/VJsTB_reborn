package com.vjstb.ledscheme.ui;

import static com.vjstb.ledscheme.ui.LibraryText.libraryText;

import com.vjstb.ledscheme.i18n.UiText;
import com.vjstb.ledscheme.model.ReceiverCardType;
import java.awt.BorderLayout;
import java.awt.FlowLayout;
import java.awt.Window;
import javax.swing.BorderFactory;
import javax.swing.BoxLayout;
import javax.swing.JButton;
import javax.swing.JDialog;
import javax.swing.JLabel;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JTextArea;
import javax.swing.JTextField;

/** Создание/редактирование СВОЕЙ приёмной карты модульных экранов прямо в клиенте (по образцу {@link
 *  CaseTypeDialog}): модальная форма, {@link #showDialog()} возвращает заполненный объект или {@code null}
 *  при отмене; {@code AppModel.addReceiverCardType}/{@code updateReceiverCardType} и «Предложить» вызывает
 *  вызывающий код. Числа необязательны — пустое поле остаётся «не указано» (см. {@link OptionalNumberFields}).
 *  Физический блок (габариты) формой не редактируется — он сохраняется как есть и правится в админ-консоли. */
public class ReceiverCardTypeDialog extends JDialog {

    private final JTextField nameField = new JTextField();
    private final JTextField vendorField = new JTextField();
    private final JTextField companyField = new JTextField();
    private final JTextField outputsField = new JTextField();
    private final JTextField ribbonField = new JTextField();
    private final JTextField maxWidthField = new JTextField();
    private final JTextField maxHeightField = new JTextField();
    private final JTextField maxPixelsField = new JTextField();
    private final JTextField powerField = new JTextField();
    private final JTextField weightField = new JTextField();
    private final JTextArea notesArea = new JTextArea(3, 24);
    private final ReceiverCardType existing;
    private ReceiverCardType result;

    public ReceiverCardTypeDialog(Window owner, ReceiverCardType existing) {
        super(owner, existing == null ? libraryText("newReceivingCard") : libraryText("editReceivingCard"),
                ModalityType.APPLICATION_MODAL);
        this.existing = existing;
        if (existing != null) {
            nameField.setText(existing.getName());
            vendorField.setText(existing.getVendor() == null ? "" : existing.getVendor());
            companyField.setText(existing.getCompany() == null ? "" : existing.getCompany());
            outputsField.setText(OptionalNumberFields.text(existing.getModuleOutputs()));
            ribbonField.setText(OptionalNumberFields.text(existing.getRibbonLengthMm()));
            maxWidthField.setText(OptionalNumberFields.text(existing.getMaxWidthPx()));
            maxHeightField.setText(OptionalNumberFields.text(existing.getMaxHeightPx()));
            maxPixelsField.setText(OptionalNumberFields.text(existing.getMaxPixels()));
            powerField.setText(OptionalNumberFields.text(existing.getPowerW()));
            weightField.setText(OptionalNumberFields.text(existing.getWeightKg()));
            notesArea.setText(existing.getNotes() == null ? "" : existing.getNotes());
        }
        notesArea.setLineWrap(true);
        notesArea.setWrapStyleWord(true);

        JPanel content = new JPanel(new BorderLayout(8, 8));
        content.setBorder(BorderFactory.createEmptyBorder(12, 12, 12, 12));
        JPanel top = new JPanel();
        top.setLayout(new BoxLayout(top, BoxLayout.Y_AXIS));
        top.add(row(UiText.get("libraryForms", "receiver.name"), nameField));
        top.add(row(UiText.get("libraryForms", "receiver.manufacturer"), vendorField));
        top.add(row(UiText.get("libraryForms", "receiver.owner"), companyField));
        top.add(row(UiText.get("libraryForms", "receiver.outputs"), outputsField));
        top.add(row(UiText.get("libraryForms", "receiver.ribbonLength"), ribbonField));
        top.add(row(UiText.get("libraryForms", "receiver.maxWidth"), maxWidthField));
        top.add(row(UiText.get("libraryForms", "receiver.maxHeight"), maxHeightField));
        top.add(row(UiText.get("libraryForms", "receiver.maxPixels"), maxPixelsField));
        top.add(row(UiText.get("libraryForms", "receiver.power"), powerField));
        top.add(row(UiText.get("libraryForms", "receiver.weight"), weightField));
        top.add(row(UiText.get("libraryForms", "receiver.notes"), new JScrollPane(notesArea)));
        top.add(new JLabel(libraryText("leaveANumericFieldBlankToExclude")));
        content.add(top, BorderLayout.NORTH);

        JButton ok = new JButton(libraryText("save"));
        ok.addActionListener(e -> onOk());
        JButton cancel = new JButton(libraryText("cancel"));
        cancel.addActionListener(e -> {
            result = null;
            dispose();
        });
        JPanel buttons = new JPanel(new FlowLayout(FlowLayout.RIGHT, 6, 0));
        buttons.add(cancel);
        buttons.add(ok);
        content.add(buttons, BorderLayout.SOUTH);

        setContentPane(content);
        pack();
        setLocationRelativeTo(owner);
    }

    private static JPanel row(String label, java.awt.Component field) {
        JPanel row = new JPanel(new BorderLayout(6, 0));
        row.add(new JLabel(label), BorderLayout.WEST);
        row.add(field, BorderLayout.CENTER);
        return row;
    }

    private void onOk() {
        String name = nameField.getText().trim();
        if (name.isEmpty()) {
            JOptionPane.showMessageDialog(this, libraryText("enterAReceivingCardName"), libraryText("checkInput"),
                    JOptionPane.WARNING_MESSAGE);
            return;
        }
        try {
            ReceiverCardType t = new ReceiverCardType();
            if (existing != null) {
                t.setId(existing.getId());
                // Габариты формой не правятся — переносим как есть, иначе правка карты их бы стёрла.
                t.setPhysical(existing.getPhysical() != null ? existing.getPhysical().copy() : null);
            }
            t.setName(name);
            t.setVendor(vendorField.getText().trim());
            t.setCompany(companyField.getText().trim());
            t.setModuleOutputs(OptionalNumberFields.parseInt(outputsField, UiText.get("libraryForms", "receiver.field.outputs")));
            t.setRibbonLengthMm(OptionalNumberFields.parse(ribbonField, UiText.get("libraryForms", "receiver.field.ribbon")));
            t.setMaxWidthPx(OptionalNumberFields.parseInt(maxWidthField, UiText.get("libraryForms", "receiver.field.width")));
            t.setMaxHeightPx(OptionalNumberFields.parseInt(maxHeightField, UiText.get("libraryForms", "receiver.field.height")));
            t.setMaxPixels(OptionalNumberFields.parseInt(maxPixelsField, UiText.get("libraryForms", "receiver.field.pixels")));
            t.setPowerW(OptionalNumberFields.parse(powerField, UiText.get("libraryForms", "receiver.field.power")));
            t.setWeightKg(OptionalNumberFields.parse(weightField, UiText.get("libraryForms", "receiver.field.weight")));
            t.setNotes(notesArea.getText().trim());
            result = t;
            dispose();
        } catch (IllegalArgumentException ex) {
            JOptionPane.showMessageDialog(this, ex.getMessage(), libraryText("checkInput"), JOptionPane.WARNING_MESSAGE);
        }
    }

    /** Показывает диалог; возвращает заполненные данные (с id существующей записи, если редактируем,
     *  иначе новым сгенерированным) или null при отмене. */
    public ReceiverCardType showDialog() {
        setVisible(true);
        return result;
    }
}
