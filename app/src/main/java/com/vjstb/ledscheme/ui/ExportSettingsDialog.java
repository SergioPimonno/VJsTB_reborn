package com.vjstb.ledscheme.ui;

import com.vjstb.ledscheme.i18n.UiText;

import com.vjstb.ledscheme.settings.ExportSchemaStyle;
import com.vjstb.ledscheme.settings.SettingsManager;
import com.vjstb.ledscheme.settings.UserProfile;
import java.awt.BorderLayout;
import java.awt.Component;
import java.awt.FlowLayout;
import java.awt.GridBagConstraints;
import java.awt.GridBagLayout;
import java.awt.Insets;
import java.util.List;
import javax.swing.BorderFactory;
import javax.swing.JButton;
import javax.swing.JComboBox;
import javax.swing.JDialog;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JSlider;
import javax.swing.SwingUtilities;

/**
 * «Параметры экспорта» этапа «Вывод»: формат схем (JPG/PNG/WebP/PDF), DPI, способ
 * отрисовки (оформление: как в Персонализации / экранный / печатный) и качество сжатия. Раньше на самом этапе был только выпадающий DPI; по запросу
 * пользователя всё вынесено сюда. Сохраняется в профиль (переживает перезапуск) по
 * «Сохранить»; языки имён файлов и содержимого документов сохраняются той же кнопкой в общих настройках.
 * «Отмена» ничего не меняет.
 */
public final class ExportSettingsDialog extends JDialog {

    private static final Integer[] DPI_CHOICES = {72, 150, 200, 300, 600};
    private static final List<String> TEXT_LANGUAGES = List.of("default", "ru", "en");

    private final SettingsManager settings;
    private final JComboBox<SchemeImageWriter.Format> formatCombo =
            new JComboBox<>(SchemeImageWriter.Format.values());
    private final JComboBox<Integer> dpiCombo = new JComboBox<>(DPI_CHOICES);
    private final JComboBox<String> filenameLanguage = new JComboBox<>(new String[]{
            UiText.get("stageOutput", "filenameLanguage.original"), UiText.get("stageOutput", "filenameLanguage.english")
    });
    private final JComboBox<ExportSchemaStyle> styleCombo = SettingsChoices.combo(ExportSchemaStyle.values());
    private final JComboBox<String> textLanguage = new JComboBox<>();
    private final JSlider qualitySlider = new JSlider(10, 100);
    private final JLabel qualityValue = new JLabel();
    private final JLabel formatNote = new JLabel();
    private boolean saved;

    ExportSettingsDialog(Component owner, SettingsManager settings) {
        super(SwingUtilities.getWindowAncestor(owner), UiText.get("stageOutput", "settings.open"), ModalityType.APPLICATION_MODAL);
        this.settings = settings;
        UserProfile p = settings.activeProfile();

        formatCombo.setSelectedItem(SchemeImageWriter.Format.fromId(p.getDocExportFormat()));
        dpiCombo.setEditable(true);
        dpiCombo.setSelectedItem(p.getDocExportDpi());
        filenameLanguage.setSelectedIndex(settings.getSettings().isEnglishExportNames() ? 1 : 0);
        for (String language : TEXT_LANGUAGES) {
            textLanguage.addItem(UiText.get("stageOutput", "textLanguage." + language));
        }
        textLanguage.setSelectedIndex(TEXT_LANGUAGES.indexOf(settings.getSettings().getExportTextLanguage()));
        dpiCombo.setToolTipText(UiText.get("stageOutput", "dpi.tip"));
        styleCombo.setSelectedItem(p.getExportSchemaStyle());
        styleCombo.setToolTipText(UiText.get("stageOutput", "style.tip"));
        qualitySlider.setValue(p.getDocExportQuality());
        qualitySlider.addChangeListener(e -> qualityValue.setText(qualitySlider.getValue() + "%"));
        qualityValue.setText(qualitySlider.getValue() + "%");
        formatCombo.addActionListener(e -> syncFormat());
        formatNote.setForeground(Palette.MUTED);

        JPanel form = new JPanel(new GridBagLayout());
        GridBagConstraints c = new GridBagConstraints();
        c.insets = new Insets(4, 4, 4, 4);
        c.anchor = GridBagConstraints.WEST;
        c.fill = GridBagConstraints.HORIZONTAL;

        c.gridy = 0;
        c.gridx = 0;
        c.weightx = 0;
        form.add(new JLabel(UiText.get("stageOutput", "format")), c);
        c.gridx = 1;
        c.gridwidth = 2;
        c.weightx = 1;
        form.add(formatCombo, c);

        c.gridy = 1;
        c.gridx = 1;
        form.add(formatNote, c);

        c.gridy = 2;
        c.gridx = 0;
        c.gridwidth = 1;
        c.weightx = 0;
        form.add(new JLabel(UiText.get("stageOutput", "dpi")), c);
        c.gridx = 1;
        c.gridwidth = 2;
        c.weightx = 1;
        form.add(dpiCombo, c);

        c.gridy = 3;
        c.gridx = 0;
        c.gridwidth = 1;
        c.weightx = 0;
        form.add(new JLabel(UiText.get("stageOutput", "style")), c);
        c.gridx = 1;
        c.gridwidth = 2;
        c.weightx = 1;
        form.add(styleCombo, c);

        c.gridy = 4;
        c.gridx = 0;
        c.gridwidth = 1;
        c.weightx = 0;
        form.add(new JLabel(UiText.get("stageOutput", "compression")), c);
        c.gridx = 1;
        c.weightx = 1;
        form.add(qualitySlider, c);
        c.gridx = 2;
        c.weightx = 0;
        form.add(qualityValue, c);

        c.gridy = 5;
        c.gridx = 0;
        JLabel filenameLabel = new JLabel(UiText.get("stageOutput", "filenameLanguage"));
        filenameLabel.setLabelFor(filenameLanguage);
        form.add(filenameLabel, c);
        c.gridx = 1;
        c.gridwidth = 2;
        c.weightx = 1;
        form.add(filenameLanguage, c);

        c.gridy = 6;
        c.gridx = 0;
        c.gridwidth = 1;
        c.weightx = 0;
        JLabel textLanguageLabel = new JLabel(UiText.get("stageOutput", "textLanguage"));
        textLanguageLabel.setLabelFor(textLanguage);
        form.add(textLanguageLabel, c);
        c.gridx = 1;
        c.gridwidth = 2;
        c.weightx = 1;
        form.add(textLanguage, c);

        c.gridy = 7;
        c.gridx = 0;
        c.weightx = 0;
        c.gridwidth = 3;
        JLabel masksNote = new JLabel(UiText.get("stageOutput", "formats.tip"));
        masksNote.setForeground(Palette.MUTED);
        form.add(masksNote, c);

        JButton ok = new JButton(UiText.get("stageOutput", "save"));
        ok.addActionListener(e -> save());
        JButton cancel = new JButton(UiText.get("stageOutput", "cancel"));
        cancel.addActionListener(e -> dispose());
        JPanel buttons = new JPanel(new FlowLayout(FlowLayout.RIGHT, 6, 0));
        buttons.add(ok);
        buttons.add(cancel);

        JPanel root = new JPanel(new BorderLayout(0, 12));
        root.setBorder(BorderFactory.createEmptyBorder(12, 12, 12, 12));
        root.add(form, BorderLayout.CENTER);
        root.add(buttons, BorderLayout.SOUTH);
        setContentPane(root);
        getRootPane().setDefaultButton(ok);
        syncFormat();
        pack();
        setMinimumSize(getSize());
        setLocationRelativeTo(owner);
    }

    private void syncFormat() {
        SchemeImageWriter.Format f = (SchemeImageWriter.Format) formatCombo.getSelectedItem();
        boolean lossy = f != null && f.lossy();
        qualitySlider.setEnabled(lossy);
        qualityValue.setEnabled(lossy);
        formatNote.setText(f == SchemeImageWriter.Format.WEBP
                ? UiText.get("stageOutput", "format.maxSize")
                : f == SchemeImageWriter.Format.PDF
                        ? UiText.get("stageOutput", "format.pdf")
                        : " ");
    }

    private void save() {
        int dpi;
        try {
            Object v = dpiCombo.getEditor().getItem();
            dpi = Integer.parseInt(String.valueOf(v).trim());
        } catch (NumberFormatException ex) {
            dpi = -1;
        }
        if (dpi < 36 || dpi > 1200) {
            javax.swing.JOptionPane.showMessageDialog(this, UiText.get("stageOutput", "dpi.range"),
                    UiText.get("stageOutput", "invalid"), javax.swing.JOptionPane.WARNING_MESSAGE);
            return;
        }
        SchemeImageWriter.Format f = (SchemeImageWriter.Format) formatCombo.getSelectedItem();
        settings.setDocExportOptions(f.name(), dpi, qualitySlider.getValue());
        settings.setExportSchemaStyle((ExportSchemaStyle) styleCombo.getSelectedItem());
        boolean englishNames = filenameLanguage.getSelectedIndex() == 1;
        if (englishNames != settings.getSettings().isEnglishExportNames()) {
            settings.setEnglishExportNames(englishNames);
        }
        String language = TEXT_LANGUAGES.get(textLanguage.getSelectedIndex());
        if (!language.equals(settings.getSettings().getExportTextLanguage())) {
            settings.setExportTextLanguage(language);
        }
        saved = true;
        dispose();
    }

    /** Показывает окно модально; true — пользователь сохранил изменения. */
    public static boolean show(Component owner, SettingsManager settings) {
        ExportSettingsDialog d = new ExportSettingsDialog(owner, settings);
        d.setVisible(true);
        return d.saved;
    }
}
