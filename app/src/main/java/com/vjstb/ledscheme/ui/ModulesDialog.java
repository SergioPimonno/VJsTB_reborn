package com.vjstb.ledscheme.ui;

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
    private final JButton downloadBtn = new JButton("Скачать ffmpeg");
    private final javax.swing.JTextField pathField = new javax.swing.JTextField();
    private final JLabel checkLabel = new JLabel(" ");
    private final JButton completeBtn = new JButton("Докачать недостающее");
    private final JButton ourBuildBtn = new JButton("Использовать нашу сборку");

    public ModulesDialog(Window owner) {
        super(owner, "Модули", ModalityType.APPLICATION_MODAL);
        JPanel body = new JPanel();
        body.setLayout(new BoxLayout(body, BoxLayout.Y_AXIS));
        body.setBorder(BorderFactory.createEmptyBorder(12, 14, 8, 14));
        body.add(new JLabel("Основной комплект (Сетап, Питание, Сигнал, Генерация масок, Вывод, Библиотеки, импорт, облако) "
                + "включён всегда."));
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
        own.add(new JLabel("Свой ffmpeg (папка):"));
        pathField.setColumns(28);
        pathField.setText(Modules.ffmpegDir() != null ? Modules.ffmpegDir() : "");
        own.add(pathField);
        JButton browse = new JButton("Обзор");
        browse.addActionListener(e -> browseFfmpeg());
        own.add(browse);
        JButton check = new JButton("Проверить");
        check.setToolTipText("Есть ли ffmpeg и ffprobe, запускается ли сборка и умеет ли она кадры JPEG, DXV, HAP, H.264, HEVC, ProRes");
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
        completeBtn.setToolTipText("Скачивает только недостающие файлы (ffmpeg, ffprobe, DLL); ваши файлы не трогаются");
        completeBtn.addActionListener(e -> completeMissing());
        ourBuildBtn.setToolTipText("Скачивает нашу проверенную сборку в каталог данных и использует её вместо своей");
        ourBuildBtn.addActionListener(e -> useOurBuild());
        body.add(fix);
        downloadBtn.addActionListener(e -> downloadFfmpeg());
        refreshFfmpegStatus();

        JButton save = new JButton("Сохранить");
        save.addActionListener(e -> save());
        JButton cancel = new JButton("Отмена");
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
        ffmpegLabel.setText(t != null ? "ffmpeg найден: " + t.ffmpegFile().getParent() : "ffmpeg не найден (нужен для видео)");
        downloadBtn.setVisible(t == null);
    }

    private void downloadFfmpeg() {
        downloadBtn.setEnabled(false);
        ffmpegLabel.setText("Скачивание ffmpeg…");
        Thread t = new Thread(() -> {
            String result;
            try {
                FfmpegInstaller.install(p -> SwingUtilities.invokeLater(
                        () -> ffmpegLabel.setText("Скачивание ffmpeg… " + Math.round(p * 100) + " %")));
                result = null;
            } catch (IOException ex) {
                result = ex.getMessage();
            }
            String err = result;
            SwingUtilities.invokeLater(() -> {
                downloadBtn.setEnabled(true);
                refreshFfmpegStatus();
                if (err != null) {
                    JOptionPane.showMessageDialog(this, err, "ffmpeg не скачан", JOptionPane.WARNING_MESSAGE);
                }
            });
        }, "ffmpeg-download");
        t.setDaemon(true);
        t.start();
    }

    private void browseFfmpeg() {
        javax.swing.JFileChooser fc = new javax.swing.JFileChooser(pathField.getText().isBlank() ? null : new java.io.File(pathField.getText()));
        fc.setFileSelectionMode(javax.swing.JFileChooser.DIRECTORIES_ONLY);
        fc.setDialogTitle("Папка с ffmpeg.exe и ffprobe.exe");
        if (fc.showOpenDialog(this) == javax.swing.JFileChooser.APPROVE_OPTION) {
            pathField.setText(fc.getSelectedFile().getAbsolutePath());
            checkFfmpeg();
        }
    }

    /** Проверка папки в фоне: файлы, запуск, нужные кодеки; предлагает докачать недостающее или взять нашу сборку. */
    private void checkFfmpeg() {
        String path = pathField.getText().trim();
        if (path.isEmpty()) {
            checkLabel.setText("Укажите папку со своим ffmpeg");
            return;
        }
        checkLabel.setText("Проверка…");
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
        checkLabel.setText("Докачка недостающего…");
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
                    JOptionPane.showMessageDialog(this, e2, "Не удалось докачать", JOptionPane.WARNING_MESSAGE);
                } else {
                    JOptionPane.showMessageDialog(this, a2.isEmpty() ? "Недостающих файлов в нашем архиве нет."
                            : "Добавлено: " + String.join(", ", a2), "Докачка", JOptionPane.INFORMATION_MESSAGE);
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
            JOptionPane.showMessageDialog(this, "Не удалось сохранить: " + ex.getMessage(), "Ошибка",
                    JOptionPane.ERROR_MESSAGE);
            return;
        }
        JOptionPane.showMessageDialog(this, "Выбор сохранён. Меню и этапы обновлены; отдельные окна, уже открытые сейчас, подхватят его при следующем открытии.",
                "Модули", JOptionPane.INFORMATION_MESSAGE);
        dispose();
    }
}
