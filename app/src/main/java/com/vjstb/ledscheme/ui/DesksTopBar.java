package com.vjstb.ledscheme.ui;

import com.vjstb.ledscheme.i18n.UiText;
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
        {"undo", "undo", UiText.get("mainMenus", "undo.short")}, {"vtiming", "clock", UiText.get("mainMenus", "timing.short")}, {"planner", "layout", UiText.get("mainMenus", "planner")},
        {"vehicle", "truck", UiText.get("mainMenus", "transport.short")}, {"sync", "network", UiText.get("mainMenus", "sync.short")}};

    private final JLabel where = new JLabel();

    DesksTopBar(UiShell.Context ctx) {
        this(ctx, false);
    }

    DesksTopBar(UiShell.Context ctx, boolean vertical) {
        super(new BorderLayout(12, 0));
        setBorder(BorderFactory.createCompoundBorder(BorderFactory.createMatteBorder(0, 0, 1, 0, Palette.BORDER),
                BorderFactory.createEmptyBorder(6, 12, 6, 12)));

        JLabel app = new JLabel(com.vjstb.ledscheme.ProductIdentity.name());
        app.setFont(app.getFont().deriveFont(Font.BOLD));
        where.setForeground(Palette.MUTED);
        JPanel left = new JPanel(new FlowLayout(FlowLayout.LEFT, 10, 0));
        left.setOpaque(false);
        left.add(app);
        left.add(where);
        add(left, vertical ? BorderLayout.NORTH : BorderLayout.WEST);

        JPanel right = new JPanel(new FlowLayout(FlowLayout.RIGHT, 4, 0));
        if (vertical) right.setLayout(new javax.swing.BoxLayout(right, javax.swing.BoxLayout.Y_AXIS));
        right.setOpaque(false);
        List<AppCommands.Command> all = ctx.commands();
        for (String[] q : QUICK) {
            AppCommands.Command c = all.stream().filter(x -> x.id().equals(q[0])).findFirst().orElse(null);
            if (c == null) {
                continue;
            }
            JButton b = new JButton(ShellIcons.of(q[1], 17));
            b.putClientProperty("ave.theme.id", "toolbar." + c.id());
            b.setToolTipText(q[2]);
            b.setFocusable(false);
            b.putClientProperty("JButton.buttonType", "toolBarButton");
            b.addActionListener(e -> c.run().run());
            right.add(b);
        }
        JButton search = new JButton(UiText.get("mainMenus", "palette.button"), ShellIcons.of("search", 15));
        search.setHorizontalAlignment(JButton.LEFT);
        search.setFocusable(false);
        search.setForeground(Palette.MUTED);
        if (!vertical) search.setPreferredSize(new Dimension(250, 30));
        search.setToolTipText(UiText.get("mainMenus", "palette.tip"));
        search.addActionListener(e -> ctx.openPalette());
        right.add(search);
        add(right, vertical ? BorderLayout.CENTER : BorderLayout.EAST);

        AppModel model = ctx.model();
        model.addListener(() -> SwingUtilities.invokeLater(() -> refresh(model)));
        refresh(model);
    }

    private void refresh(AppModel model) {
        String project = model.getCurrentProject() != null ? model.getCurrentProject().getName() : UiText.get("mainMenus", "project.none");
        String scene = model.getCurrentScene() != null ? " · " + model.getCurrentScene().getName() : "";
        where.setText(project + scene);
    }
}
