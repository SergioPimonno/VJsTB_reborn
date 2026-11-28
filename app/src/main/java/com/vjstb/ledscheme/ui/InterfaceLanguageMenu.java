package com.vjstb.ledscheme.ui;

import com.vjstb.ledscheme.i18n.UiText;
import com.vjstb.ledscheme.settings.SettingsManager;
import java.awt.Component;
import javax.swing.ButtonGroup;
import javax.swing.JMenu;
import javax.swing.JOptionPane;
import javax.swing.JRadioButtonMenuItem;

final class InterfaceLanguageMenu extends JMenu {
    private final SettingsManager settings;

    InterfaceLanguageMenu(Component owner, SettingsManager settings) {
        super(UiText.get("application", "language.menu"));
        this.settings = settings;
        ButtonGroup group = new ButtonGroup();
        addLanguage("Русский", "ru", group, owner, settings);
        addLanguage("English", "en", group, owner, settings);
    }

    @Override
    public void setPopupMenuVisible(boolean visible) {
        if (visible) {
            getItem("en".equals(settings.getSettings().getInterfaceLanguage()) ? 1 : 0).setSelected(true);
        }
        super.setPopupMenuVisible(visible);
    }

    private void addLanguage(String label, String code, ButtonGroup group, Component owner, SettingsManager settings) {
        JRadioButtonMenuItem item = new JRadioButtonMenuItem(label, code.equals(settings.getSettings().getInterfaceLanguage()));
        group.add(item);
        add(item);
        item.addActionListener(e -> {
            if (code.equals(settings.getSettings().getInterfaceLanguage())) return;
            settings.setInterfaceLanguage(code);
            if (!code.equals(UiText.locale().getLanguage())) {
                JOptionPane.showMessageDialog(owner, UiText.get("application", "language.restart", com.vjstb.ledscheme.ProductIdentity.name()),
                        getText(), JOptionPane.INFORMATION_MESSAGE);
            }
        });
    }
}
