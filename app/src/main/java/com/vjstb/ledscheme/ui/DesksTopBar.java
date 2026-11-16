package com.vjstb.ledscheme.ui;

import com.vjstb.ledscheme.service.AppModel;
import java.awt.BorderLayout;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Font;
import java.util.List;
import javax.swing.BorderFactory;
import javax.swing.JButton;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.SwingUtilities;

/**
 * Верхняя строка облика «Рабочие столы» (эскиз {@code docs/avetb-visuals}): название приложения и проекта слева, значки
 * частых команд и строка-подсказка палитры «Команды, этапы… Ctrl K» справа. Команды те же, что в палитре
 * ({@link AppCommands}); недоступные (отключённый модуль) не показываются.
 */
final class DesksTopBar extends JPanel {

    /** id команды, значок, подпись-подсказка. */
    private static final String[][] QUICK = {
        {"undo", "undo", "Отменить"}, {"vtiming", "clock", "Видеотайминг"}, {"planner", "layout", "Планер пультовой"},
        {"vehicle", "truck", "Транспорт"}, {"sync", "network", "Синхронизация"}};

    private final JLabel where = new JLabel();

    DesksTopBar(UiShell.Context ctx, java.util.function.Consumer<String> goStage) {
        super(new BorderLayout(12, 0));
        setBorder(BorderFactory.createCompoundBorder(BorderFactory.createMatteBorder(0, 0, 1, 0, Palette.BORDER),
                BorderFactory.createEmptyBorder(6, 12, 6, 12)));

        JLabel app = new JLabel("AVE_ToolBox");
        app.setFont(app.getFont().deriveFont(Font.BOLD));
        where.setForeground(Palette.MUTED);
        JPanel left = new JPanel(new FlowLayout(FlowLayout.LEFT, 10, 0));
        left.setOpaque(false);
        left.add(app);
        left.add(where);
        add(left, BorderLayout.WEST);

        JPanel right = new JPanel(new FlowLayout(FlowLayout.RIGHT, 4, 0));
        right.setOpaque(false);
        List<AppCommands.Command> all = ctx.commands();
        for (String[] q : QUICK) {
            AppCommands.Command c = all.stream().filter(x -> x.id().equals(q[0])).findFirst().orElse(null);
            if (c == null) {
                continue;
            }
            JButton b = new JButton(ShellIcons.of(q[1], 17));
            b.setToolTipText(q[2]);
            b.setFocusable(false);
            b.putClientProperty("JButton.buttonType", "toolBarButton");
            b.addActionListener(e -> c.run().run());
            right.add(b);
        }
        JButton libs = new JButton("Библиотеки", ShellIcons.of("layers", 16));
        libs.putClientProperty("JButton.buttonType", "toolBarButton");
        libs.setToolTipText("Оборудование, кабели, контроллеры и другие библиотеки");
        libs.setFocusable(false);
        libs.addActionListener(e -> goStage.accept(StageSwitcher.LIBRARIES));
        right.add(libs);
        JButton search = new JButton("  Команды, этапы…        Ctrl K", ShellIcons.of("search", 15));
        search.setHorizontalAlignment(JButton.LEFT);
        search.setFocusable(false);
        search.setForeground(Palette.MUTED);
        search.setPreferredSize(new Dimension(250, 30));
        search.setToolTipText("Палитра команд (Ctrl+K)");
        search.addActionListener(e -> ctx.openPalette());
        right.add(search);
        add(right, BorderLayout.EAST);

        AppModel model = ctx.model();
        model.addListener(() -> SwingUtilities.invokeLater(() -> refresh(model)));
        refresh(model);
    }

    private void refresh(AppModel model) {
        String project = model.getCurrentProject() != null ? model.getCurrentProject().getName() : "Нет проекта";
        String scene = model.getCurrentScene() != null ? " · " + model.getCurrentScene().getName() : "";
        where.setText(project + scene);
    }
}
