package com.vjstb.ledscheme.ui;

import com.vjstb.ledscheme.i18n.UiText;
import com.vjstb.ledscheme.service.Modules;
import com.vjstb.ledscheme.service.content.FfmpegInstaller;
import com.vjstb.ledscheme.service.content.FfmpegTool;
import java.awt.BorderLayout;
import java.awt.FlowLayout;
import java.awt.Window;
import java.io.IOException;
import java.util.LinkedHashMap;
import java.util.Map;
import javax.swing.BorderFactory;
import javax.swing.BoxLayout;
import javax.swing.JButton;
import javax.swing.JCheckBox;
import javax.swing.JDialog;
import javax.swing.JLabel;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.SwingUtilities;

/**
 * Окно «Модули…» (установщик, фаза 0): включить или выключить необязательные модули (выбор пишется в
 * {@code modules.properties}, меню и этапы обновляются сразу) и докачать ffmpeg для «Контента превью», если установщик его не
 * поставил. Основной комплект, импорт и облако не выключаются. Отключённый модуль только прячет свои пункты — данные
 * проекта остаются.
 */
public class ModulesDialog extends JDialog {

    private final Map<String, JCheckBox> boxes = new LinkedHashMap<>();
    private final JLabel ffmpegLabel = new JLabel();
    private final JButton downloadBtn = new JButton(UiText.get("optionalModules", "ffmpeg.download"));
    private final javax.swing.JTextField pathField = new javax.swing.JTextField();
    private final JLabel checkLabel = new JLabel(" ");
    private final JButton completeBtn = new JButton(UiText.get("optionalModules", "ffmpeg.complete"));
    private final JButton ourBuildBtn = new JButton(UiText.get("optionalModules", "ffmpeg.bundled"));

    public ModulesDialog(Window owner) {
        super(owner, UiText.get("optionalModules", "modules"), ModalityType.APPLICATION_MODAL);
        JPanel body = new JPanel();
        body.setLayout(new BoxLayout(body, BoxLayout.Y_AXIS));
        body.setBorder(BorderFactory.createEmptyBorder(12, 14, 8, 14));
        body.add(new JLabel(UiText.get("optionalModules", "modules.base")));
        body.add(javax.swing.Box.createVerticalStrut(8));
        for (Modules.Info i : Modules.optional()) {
            JCheckBox cb = new JCheckBox("<html><b>" + i.title() + "</b> — " + i.description() + "</html>",
                    Modules.isEnabled(i.id()));
            cb.setAlignmentX(LEFT_ALIGNMENT);
            boxes.put(i.id(), cb);
            body.add(cb);
        }
        body.add(javax.swing.Box.createVerticalStrut(10));
        JPanel ff = new JPanel(new FlowLayout(FlowLayout.LEFT, 6, 0));
        ff.setAlignmentX(LEFT_ALIGNMENT);
        ff.add(ffmpegLabel);
        ff.add(downloadBtn);
        body.add(ff);
        JPanel own = new JPanel(new FlowLayout(FlowLayout.LEFT, 6, 0));
        own.setAlignmentX(LEFT_ALIGNMENT);
        own.add(new JLabel(UiText.get("optionalModules", "ffmpeg.custom")));
        pathField.setColumns(28);
        pathField.setText(Modules.ffmpegDir() != null ? Modules.ffmpegDir() : "");
        own.add(pathField);
        JButton browse = new JButton(UiText.get("optionalModules", "browse"));
        browse.addActionListener(e -> browseFfmpeg());
        own.add(browse);
        JButton check = new JButton(UiText.get("optionalModules", "check"));
        check.setToolTipText(UiText.get("optionalModules", "ffmpeg.check.tip"));
        check.addActionListener(e -> checkFfmpeg());
        own.add(check);
        body.add(own);
        JPanel fix = new JPanel(new FlowLayout(FlowLayout.LEFT, 6, 0));
        fix.setAlignmentX(LEFT_ALIGNMENT);
        fix.add(checkLabel);
        fix.add(completeBtn);
        fix.add(ourBuildBtn);
        completeBtn.setVisible(false);
        ourBuildBtn.setVisible(false);
        completeBtn.setToolTipText(UiText.get("optionalModules", "ffmpeg.complete.tip"));
        completeBtn.addActionListener(e -> completeMissing());
        ourBuildBtn.setToolTipText(UiText.get("optionalModules", "ffmpeg.bundled.tip"));
        ourBuildBtn.addActionListener(e -> useOurBuild());
        body.add(fix);
        downloadBtn.addActionListener(e -> downloadFfmpeg());
        refreshFfmpegStatus();

        JButton save = new JButton(UiText.get("optionalModules", "save"));
        save.addActionListener(e -> save());
        JButton cancel = new JButton(UiText.get("optionalModules", "cancel"));
        cancel.addActionListener(e -> dispose());
        JPanel buttons = new JPanel(new FlowLayout(FlowLayout.RIGHT));
        buttons.add(save);
        buttons.add(cancel);
        setLayout(new BorderLayout());
        add(body, BorderLayout.CENTER);
        add(buttons, BorderLayout.SOUTH);
        pack();
        setLocationRelativeTo(owner);
    }

    private void refreshFfmpegStatus() {
        FfmpegTool t = FfmpegTool.locate();
        ffmpegLabel.setText(t != null ? UiText.get("optionalModules", "ffmpeg.found", t.ffmpegFile().getParent()) : UiText.get("optionalModules", "ffmpeg.missing"));
        downloadBtn.setVisible(t == null);
    }

    private void downloadFfmpeg() {
        downloadBtn.setEnabled(false);
        ffmpegLabel.setText(UiText.get("optionalModules", "ffmpeg.downloading"));
        Thread t = new Thread(() -> {
            String result;
            try {
                FfmpegInstaller.install(p -> SwingUtilities.invokeLater(
                        () -> ffmpegLabel.setText(UiText.get("optionalModules", "ffmpeg.progress", Math.round(p * 100)))));
                result = null;
            } catch (IOException ex) {
                result = ex.getMessage();
            }
            String err = result;
            SwingUtilities.invokeLater(() -> {
                downloadBtn.setEnabled(true);
                refreshFfmpegStatus();
                if (err != null) {
                    JOptionPane.showMessageDialog(this, err, UiText.get("optionalModules", "ffmpeg.failed"), JOptionPane.WARNING_MESSAGE);
                }
            });
        }, "ffmpeg-download");
        t.setDaemon(true);
        t.start();
    }

    private void browseFfmpeg() {
        javax.swing.JFileChooser fc = new javax.swing.JFileChooser(pathField.getText().isBlank() ? null : new java.io.File(pathField.getText()));
        fc.setFileSelectionMode(javax.swing.JFileChooser.DIRECTORIES_ONLY);
        fc.setDialogTitle(UiText.get("optionalModules", "ffmpeg.chooseFolder"));
        if (fc.showOpenDialog(this) == javax.swing.JFileChooser.APPROVE_OPTION) {
            pathField.setText(fc.getSelectedFile().getAbsolutePath());
            checkFfmpeg();
        }
    }

    /** Проверка папки в фоне: файлы, запуск, нужные кодеки; предлагает докачать недостающее или взять нашу сборку. */
    private void checkFfmpeg() {
        String path = pathField.getText().trim();
        if (path.isEmpty()) {
            checkLabel.setText(UiText.get("optionalModules", "ffmpeg.specifyFolder"));
            return;
        }
        checkLabel.setText(UiText.get("optionalModules", "ffmpeg.checking"));
        completeBtn.setVisible(false);
        ourBuildBtn.setVisible(false);
        Thread t = new Thread(() -> {
            com.vjstb.ledscheme.service.content.FfmpegCheck.Report r =
                    com.vjstb.ledscheme.service.content.FfmpegCheck.check(new java.io.File(path));
            SwingUtilities.invokeLater(() -> {
                checkLabel.setText("<html>" + r.describe() + "</html>");
                boolean fileProblem = !r.missingFiles().isEmpty() || !r.runs();
                completeBtn.setVisible(fileProblem);
                ourBuildBtn.setVisible(!r.ok());
                pack();
            });
        }, "ffmpeg-check");
        t.setDaemon(true);
        t.start();
    }

    private void completeMissing() {
        String path = pathField.getText().trim();
        completeBtn.setEnabled(false);
        checkLabel.setText(UiText.get("optionalModules", "ffmpeg.completing"));
        Thread t = new Thread(() -> {
            String err = null;
            java.util.List<String> added = java.util.List.of();
            try {
                added = FfmpegInstaller.completeMissing(new java.io.File(path), p -> { });
            } catch (IOException ex) {
                err = ex.getMessage();
            }
            String e2 = err;
            java.util.List<String> a2 = added;
            SwingUtilities.invokeLater(() -> {
                completeBtn.setEnabled(true);
                if (e2 != null) {
                    JOptionPane.showMessageDialog(this, e2, UiText.get("optionalModules", "ffmpeg.completeFailed"), JOptionPane.WARNING_MESSAGE);
                } else {
                    JOptionPane.showMessageDialog(this, a2.isEmpty() ? UiText.get("optionalModules", "ffmpeg.noneInArchive")
                            : UiText.get("optionalModules", "ffmpeg.added", String.join(", ", a2)), UiText.get("optionalModules", "ffmpeg.missingDownload"), JOptionPane.INFORMATION_MESSAGE);
                }
                checkFfmpeg();
            });
        }, "ffmpeg-complete");
        t.setDaemon(true);
        t.start();
    }

    private void useOurBuild() {
        pathField.setText("");
        checkLabel.setText(" ");
        completeBtn.setVisible(false);
        ourBuildBtn.setVisible(false);
        downloadFfmpeg();
    }

    private void save() {
        Map<String, Boolean> flags = new LinkedHashMap<>();
        boxes.forEach((id, cb) -> flags.put(id, cb.isSelected()));
        try {
            Modules.save(flags, pathField.getText().trim());
        } catch (IOException ex) {
            JOptionPane.showMessageDialog(this, UiText.get("optionalModules", "save.failed", ex.getMessage()), UiText.get("optionalModules", "error"),
                    JOptionPane.ERROR_MESSAGE);
            return;
        }
        JOptionPane.showMessageDialog(this, UiText.get("optionalModules", "modules.saved"),
                UiText.get("optionalModules", "modules"), JOptionPane.INFORMATION_MESSAGE);
        dispose();
    }
}
