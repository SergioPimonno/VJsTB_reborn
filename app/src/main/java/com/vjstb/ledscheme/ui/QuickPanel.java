package com.vjstb.ledscheme.ui;

import com.vjstb.ledscheme.i18n.UiText;
import com.vjstb.ledscheme.settings.SettingsManager;
import java.awt.FlowLayout;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Supplier;
import javax.swing.JButton;
import javax.swing.JMenuItem;
import javax.swing.JPanel;
import javax.swing.JPopupMenu;
import javax.swing.SwingUtilities;

/**
 * Быстрая панель (ветка {@code avetb_visuals}): кнопки закреплённых пользователем общих команд ({@link AppCommands}) в
 * верхней полосе окна, во всех обликах. Список id хранится в профиле ({@code quickCommands}) и по умолчанию пуст, поэтому
 * без закрепления окно выглядит как раньше. Закрепляют из палитры Ctrl+K правым кликом; здесь правый клик по кнопке убирает её.
 * Команда отключённого модуля пропускается и вернётся, когда модуль включат.
 */
final class QuickPanel extends JPanel {

    private final SettingsManager settings;
    private final Supplier<List<AppCommands.Command>> commands;

    QuickPanel(SettingsManager settings, Supplier<List<AppCommands.Command>> commands) {
        super(new FlowLayout(FlowLayout.RIGHT, 4, 0));
        this.settings = settings;
        this.commands = commands;
        setOpaque(false);
        settings.addListener(() -> SwingUtilities.invokeLater(this::rebuild));
        rebuild();
    }

    private void rebuild() {
        removeAll();
        List<AppCommands.Command> all = commands.get();
        for (String id : settings.activeProfile().getQuickCommands()) {
            AppCommands.Command c = all.stream().filter(x -> x.id().equals(id)).findFirst().orElse(null);
            if (c == null) {
                continue;
            }
            JButton b = new JButton(c.title());
            b.putClientProperty("ave.theme.id", "quick." + c.id());
            b.setToolTipText(UiText.get("mainMenus", "palette.pinnedTip", c.title()));
            b.setFocusable(false);
            b.addActionListener(e -> c.run().run());
            b.addMouseListener(new MouseAdapter() {
                @Override
                public void mousePressed(MouseEvent e) {
                    menu(e, c);
                }

                @Override
                public void mouseReleased(MouseEvent e) {
                    menu(e, c);
                }
            });
            add(b);
        }
        setVisible(getComponentCount() > 0);
        revalidate();
        repaint();
    }

    private void menu(MouseEvent e, AppCommands.Command c) {
        if (!e.isPopupTrigger()) {
            return;
        }
        JPopupMenu m = new JPopupMenu();
        JMenuItem remove = new JMenuItem(UiText.get("mainMenus", "palette.unpin"));
        remove.addActionListener(ev -> {
            List<String> ids = new ArrayList<>(settings.activeProfile().getQuickCommands());
            ids.remove(c.id());
            settings.setQuickCommands(ids);
        });
        m.add(remove);
        m.show(e.getComponent(), e.getX(), e.getY());
    }
}
