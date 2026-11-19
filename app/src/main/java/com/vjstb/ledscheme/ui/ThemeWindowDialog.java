package com.vjstb.ledscheme.ui;

import com.vjstb.ledscheme.i18n.UiText;
import com.vjstb.ledscheme.theme.VisualTheme.Label;
import com.vjstb.ledscheme.theme.VisualTheme.ThemeWindow;
import java.awt.BorderLayout;
import java.awt.Dimension;
import java.awt.Point;
import java.awt.GridLayout;
import java.awt.Window;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;
import java.util.List;
import javax.swing.BorderFactory;
import javax.swing.JButton;
import javax.swing.JDialog;
import javax.swing.JFrame;
import javax.swing.JMenu;
import javax.swing.JMenuItem;
import javax.swing.JPanel;
import javax.swing.JScrollPane;

/** Modeless shortcuts. The owner can rebuild its menu while several theme windows remain open. */
final class ThemeWindowDialog extends JDialog {
    private final String windowId;

    static JMenu createMenu(JFrame owner, List<ThemeWindow> windows) {
        JMenu menu = new JMenu(UiText.get("mainMenus", "theme.windows"));
        for (ThemeWindow definition : windows) {
            JMenuItem item = new JMenuItem();
            item.putClientProperty("html.disable", true);
            item.setText(localized(definition.title()));
            item.addActionListener(e -> open(owner, definition));
            menu.add(item);
        }
        return menu;
    }

    static void open(JFrame owner, ThemeWindow definition) {
        for (Window owned : owner.getOwnedWindows()) {
            if (owned instanceof ThemeWindowDialog dialog && dialog.isDisplayable()
                    && dialog.windowId.equals(definition.id())) {
                dialog.setVisible(true);
                dialog.toFront();
                return;
            }
        }
        new ThemeWindowDialog(owner, definition).setVisible(true);
    }

    ThemeWindowDialog(JFrame owner, ThemeWindow definition) {
        super(owner, localized(definition.title()), false);
        windowId = definition.id();
        setDefaultCloseOperation(DISPOSE_ON_CLOSE);
        JPanel buttons = new JPanel(buttonLayout(definition.columns()));
        buttons.setBorder(BorderFactory.createEmptyBorder(8, 8, 8, 8));
        var initial = commands(owner);
        for (var command : definition.buttons()) {
            JButton button = new JButton();
            button.putClientProperty("html.disable", true);
            button.setText(localized(command.label()));
            button.setActionCommand(command.action());
            ThemeControls.applyButtonStyle(button, command.style());
            updateButton(owner, initial, button);
            button.addActionListener(e -> {
                var action = resolve(owner, commands(owner), command.action());
                if (action != null && action.enabled().getAsBoolean()) action.run().run();
                else button.setEnabled(false);
            });
            buttons.add(button);
        }
        addWindowFocusListener(new WindowAdapter() {
            @Override public void windowGainedFocus(WindowEvent event) {
                var catalog = commands(owner);
                for (var component : buttons.getComponents()) {
                    JButton button = (JButton) component;
                    updateButton(owner, catalog, button);
                }
            }
        });
        JPanel body = new JPanel(new BorderLayout());
        body.add(buttons, BorderLayout.NORTH);
        setContentPane(new JScrollPane(body));
        pack();
        var bounds = owner.getGraphicsConfiguration().getBounds();
        setSize(new Dimension(Math.min(Math.max(200, getWidth()), bounds.width * 3 / 4),
                Math.min(getHeight(), bounds.height * 3 / 4)));
        setLocationRelativeTo(owner);
        if (definition.floating() != null) {
            Point origin = owner.getLocation();
            var desired = new java.awt.Rectangle(origin.x+definition.floating().x(),origin.y+definition.floating().y(),getWidth(),getHeight());
            for (var device : java.awt.GraphicsEnvironment.getLocalGraphicsEnvironment().getScreenDevices()) {
                var screen = device.getDefaultConfiguration().getBounds();
                if (screen.contains(desired.x+20, desired.y+10)) { setLocation(desired.x,desired.y); break; }
            }
        }
    }

    static GridLayout buttonLayout(int columns) {
        return new GridLayout(0, columns, 6, 6);
    }

    private static String localized(Label label) {
        return UiText.en() ? label.en() : label.ru();
    }

    private static java.util.Map<String,ThemeRadialCommands.Entry> commands(JFrame owner) {
        return owner instanceof MainFrame main ? ThemeRadialCommands.catalog(main) : java.util.Map.of();
    }

    private static void updateButton(JFrame owner, java.util.Map<String,ThemeRadialCommands.Entry> catalog, JButton button) {
        var action = resolve(owner, catalog, button.getActionCommand());
        boolean enabled = action != null && action.enabled().getAsBoolean();
        button.setEnabled(enabled);
        button.setToolTipText(enabled ? null : ThemeStudioTools.t("commandContext"));
    }

    private static ThemeRadialCommands.Entry resolve(JFrame owner, java.util.Map<String,ThemeRadialCommands.Entry> catalog,
                                                     String id) {
        if (id.contains(":")) return catalog.get(id);
        var target = owner.getJMenuBar() instanceof MainMenuBar bar ? bar.availableThemeAction(id) : null;
        return target == null ? null : new ThemeRadialCommands.Entry("", target.getText(), target::isEnabled, () -> target.doClick(0));
    }
}
