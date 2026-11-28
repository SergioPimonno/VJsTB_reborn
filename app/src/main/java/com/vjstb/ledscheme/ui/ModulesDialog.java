package com.vjstb.ledscheme.ui;

import com.vjstb.ledscheme.i18n.UiText;
import com.vjstb.ledscheme.service.Modules;
import com.vjstb.ledscheme.service.WorkstationProfile;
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

    private final Map<String, JPanel> groupHeadings = new LinkedHashMap<>();
    private WorkstationProfile selectedProfile = Modules.profile();
    private final JLabel profileLabel = new JLabel();
    private final Map<String, JCheckBox> boxes = new LinkedHashMap<>();
    private final JLabel ffmpegLabel = new JLabel();
    private final JButton downloadBtn = new JButton(UiText.get("optionalModules", "ffmpeg.download"));
    private final javax.swing.JTextField pathField = new javax.swing.JTextField();
    private final JLabel checkLabel = new JLabel(" ");
    private final JButton completeBtn = new JButton(UiText.get("optionalModules", "ffmpeg.complete"));
    private final JButton ourBuildBtn = new JButton(UiText.get("optionalModules", "ffmpeg.bundled"));

    /** Which group a module stands in; anything not listed goes to "other". */
    static final Map<String, String> GROUPS = Map.ofEntries(
            Map.entry(Modules.WIRING, "stages"), Map.entry(Modules.MASKS, "stages"), Map.entry(Modules.SCENE_3D, "stages"), Map.entry(Modules.STRUCTURE, "stages"), Map.entry(Modules.RECEIVERS, "stages"),
            Map.entry(Modules.PLANNER, "tools"), Map.entry(Modules.VEHICLE, "tools"),
            Map.entry(Modules.CONTENT_PREVIEW, "content"), Map.entry(Modules.CONTENT_TZ, "content"),
            Map.entry(Modules.THEME_DESIGNER, "look"), Map.entry(Modules.AGENT_VISUALIZER, "agents"), Map.entry(Modules.EXTERNAL_API, "agents"));
    private static final java.util.List<String> GROUP_ORDER = java.util.List.of("stages", "tools", "content", "look", "agents", "other");

    /** A group heading: bold caption with a thin line under it and room above. */
    private static JPanel heading(String text) {
        JPanel p = new JPanel(new BorderLayout());
        p.setAlignmentX(LEFT_ALIGNMENT);
        p.setBorder(BorderFactory.createEmptyBorder(12, 0, 4, 0));
        JLabel l = new JLabel(text);
        l.setFont(l.getFont().deriveFont(java.awt.Font.BOLD));
        p.add(l, BorderLayout.NORTH);
        p.add(new javax.swing.JSeparator(), BorderLayout.SOUTH);
        p.setMaximumSize(new java.awt.Dimension(Integer.MAX_VALUE, p.getPreferredSize().height));
        return p;
    }

    public ModulesDialog(Window owner) {
        super(owner, UiText.get("optionalModules", "modules"), ModalityType.APPLICATION_MODAL);
        JPanel body = new JPanel();
        body.setLayout(new BoxLayout(body, BoxLayout.Y_AXIS));
        body.setBorder(BorderFactory.createEmptyBorder(12, 14, 8, 14));
        JLabel base = new JLabel(UiText.get("optionalModules", "modules.base"));
        base.setAlignmentX(LEFT_ALIGNMENT);
        body.add(base);
        JPanel profiles = new JPanel(new FlowLayout(FlowLayout.LEFT));
        for (boolean manager : new boolean[]{false, true}) {
            JButton preset = new JButton(UiText.get("optionalModules", manager ? "profile.manager" : "profile.engineer"));
            preset.addActionListener(e -> {
                selectedProfile = manager ? WorkstationProfile.MANAGER : WorkstationProfile.ENGINEER;
                Modules.profileDefaults(manager).forEach((id, on) -> boxes.get(id).setSelected(on));
                refreshProfile();
            });
            preset.setEnabled(!com.vjstb.ledscheme.ProductIdentity.isInstalledProduct());
            profiles.add(preset);
        }
        profiles.setAlignmentX(LEFT_ALIGNMENT); profiles.setVisible(!com.vjstb.ledscheme.ProductIdentity.isInstalledProduct()); body.add(profiles);
        profileLabel.setAlignmentX(LEFT_ALIGNMENT);
        body.add(profileLabel);
        // modules grouped by what they are for, each group under its own heading
        Map<String, java.util.List<Modules.Info>> groups = new LinkedHashMap<>();
        for (String g : GROUP_ORDER) groups.put(g, new java.util.ArrayList<>());
        for (Modules.Info i : Modules.optional()) groups.get(GROUPS.getOrDefault(i.id(), "other")).add(i);
        for (var entry : groups.entrySet()) {
            if (entry.getValue().isEmpty()) continue;
            JPanel groupHeading = heading(UiText.get("optionalModules", "group." + entry.getKey()));
            groupHeadings.put(entry.getKey(), groupHeading);
            body.add(groupHeading);
            for (Modules.Info i : entry.getValue()) {
                JCheckBox cb = new JCheckBox("<html><b>" + i.title() + "</b> — " + i.description() + "</html>",
                        Modules.isEnabled(i.id()));
                cb.setAlignmentX(LEFT_ALIGNMENT);
                cb.setBorder(BorderFactory.createEmptyBorder(2, 12, 2, 0));
                boxes.put(i.id(), cb);
                body.add(cb);
            }
        }
        refreshProfile();
        body.add(heading(UiText.get("optionalModules", "group.ffmpeg")));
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
        var scroll = new javax.swing.JScrollPane(body);
        scroll.setBorder(BorderFactory.createEmptyBorder());
        scroll.setPreferredSize(new java.awt.Dimension(850, 580));
        add(scroll, BorderLayout.CENTER);
        add(buttons, BorderLayout.SOUTH);
        pack();
        setLocationRelativeTo(owner);
    }

    private void refreshProfile() {
        profileLabel.setText(UiText.get("optionalModules", "profile.selected",
                UiText.get("optionalModules", "profile." + selectedProfile.id())));
        boxes.forEach((id, cb) -> {
            boolean required = selectedProfile.requires(id);
            cb.setVisible(selectedProfile.offers(id));
            cb.setEnabled(!required);
            if (required) cb.setSelected(true);
            cb.setToolTipText(required ? UiText.get("optionalModules", "profile.required") : null);
        });
        groupHeadings.forEach((group, heading) -> heading.setVisible(boxes.entrySet().stream()
                .anyMatch(e -> group.equals(GROUPS.getOrDefault(e.getKey(), "other")) && e.getValue().isVisible())));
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
            Modules.saveProfile(selectedProfile, flags, pathField.getText().trim());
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
