package com.vjstb.ledscheme.ui;

import com.vjstb.ledscheme.i18n.UiText;
import com.vjstb.ledscheme.model.NetworkDeviceCategory;
import com.vjstb.ledscheme.model.NetworkDeviceType;
import com.vjstb.ledscheme.service.NetworkDeviceLabels;
import java.awt.BorderLayout;
import java.awt.FlowLayout;
import java.awt.Window;
import javax.swing.BorderFactory;
import javax.swing.DefaultListCellRenderer;
import javax.swing.BoxLayout;
import javax.swing.JButton;
import javax.swing.JComboBox;
import javax.swing.JDialog;
import javax.swing.JLabel;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JSpinner;
import javax.swing.JTextField;
import javax.swing.SpinnerNumberModel;

/** Создание/редактирование СВОЕГО типа сетевого оборудования прямо в клиенте
 *  (тот же приём, что {@link CaseTypeDialog} — Сетевой менеджер не должен
 *  упираться в то, что библиотека не предусмотрела конкретный свитч/роутер).
 *  Модальная форма, {@link #showDialog()} возвращает заполненный объект или
 *  {@code null} при отмене — вызывающий код сам решает, {@code
 *  AppModel.addNetworkDeviceType}/{@code updateNetworkDeviceType} и
 *  предлагать ли результат на модерацию (см. {@link ProposeDialog}). */
public class NetworkDeviceTypeDialog extends JDialog {

    private final JTextField nameField = new JTextField();
    private final JComboBox<NetworkDeviceCategory> categoryCombo =
            new JComboBox<>(NetworkDeviceCategory.values());
    private final JTextField descriptionField = new JTextField();
    private final JTextField companyField = new JTextField();
    private final JSpinner ethernetPortCountSpinner = new JSpinner(new SpinnerNumberModel(4, 1, 128, 1));
    private final JSpinner opticalPortCountSpinner = new JSpinner(new SpinnerNumberModel(0, 0, 128, 1));
    private final String existingId;
    private NetworkDeviceType result;

    public NetworkDeviceTypeDialog(Window owner, NetworkDeviceType existing) {
        super(owner, existing == null ? UiText.get("network", "type.new") : UiText.get("network", "type.edit"),
                ModalityType.APPLICATION_MODAL);
        DefaultListCellRenderer categoryRenderer = new DefaultListCellRenderer();
        categoryCombo.setRenderer((list, value, index, selected, focus) -> categoryRenderer.getListCellRendererComponent(
                list, NetworkDeviceLabels.categoryLabel(value), index, selected, focus));
        existingId = existing != null ? existing.getId() : null;
        if (existing != null) {
            nameField.setText(existing.getName());
            categoryCombo.setSelectedItem(existing.getCategory());
            descriptionField.setText(existing.getDescription());
            companyField.setText(existing.getCompany());
            ethernetPortCountSpinner.setValue(Math.max(1, existing.getEthernetPortCount()));
            opticalPortCountSpinner.setValue(Math.max(0, existing.getOpticalPortCount()));
        }

        JPanel content = new JPanel(new BorderLayout(8, 8));
        content.setBorder(BorderFactory.createEmptyBorder(12, 12, 12, 12));

        JPanel top = new JPanel();
        top.setLayout(new BoxLayout(top, BoxLayout.Y_AXIS));
        top.add(row(UiText.get("network", "name"), nameField));
        top.add(row(UiText.get("network", "category"), categoryCombo));
        top.add(row(UiText.get("network", "type.ethernet"), ethernetPortCountSpinner));
        top.add(row(UiText.get("network", "type.fiber"), opticalPortCountSpinner));
        top.add(row(UiText.get("network", "description"), descriptionField));
        top.add(row(UiText.get("network", "manufacturer"), companyField));
        content.add(top, BorderLayout.NORTH);

        JButton ok = new JButton(UiText.get("network", "save"));
        ok.addActionListener(e -> onOk());
        JButton cancel = new JButton(UiText.get("network", "cancel"));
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

    private static JPanel row(String label, JComboBox<?> field) {
        JPanel row = new JPanel(new BorderLayout(6, 0));
        row.add(new JLabel(label), BorderLayout.WEST);
        row.add(field, BorderLayout.CENTER);
        return row;
    }

    private static JPanel row(String label, JTextField field) {
        JPanel row = new JPanel(new BorderLayout(6, 0));
        row.add(new JLabel(label), BorderLayout.WEST);
        row.add(field, BorderLayout.CENTER);
        return row;
    }

    private static JPanel row(String label, JSpinner field) {
        JPanel row = new JPanel(new BorderLayout(6, 0));
        row.add(new JLabel(label), BorderLayout.WEST);
        row.add(field, BorderLayout.CENTER);
        return row;
    }

    private void onOk() {
        String name = nameField.getText().trim();
        if (name.isEmpty()) {
            JOptionPane.showMessageDialog(this, UiText.get("network", "type.nameRequired"), UiText.get("network", "validation"),
                    JOptionPane.WARNING_MESSAGE);
            return;
        }
        result = new NetworkDeviceType();
        if (existingId != null) {
            result.setId(existingId);
        }
        result.setName(name);
        result.setCategory((NetworkDeviceCategory) categoryCombo.getSelectedItem());
        result.setDescription(descriptionField.getText().trim());
        result.setCompany(companyField.getText().trim());
        result.setEthernetPortCount((Integer) ethernetPortCountSpinner.getValue());
        result.setOpticalPortCount((Integer) opticalPortCountSpinner.getValue());
        dispose();
    }

    /** Показывает диалог; возвращает заполненные данные (с id существующей записи,
     *  если редактируем, иначе новым сгенерированным) или null при отмене. */
    public NetworkDeviceType showDialog() {
        setVisible(true);
        return result;
    }
}
