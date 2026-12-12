package com.vjstb.ledscheme.ui;

import com.vjstb.ledscheme.i18n.UiText;
import java.awt.Component;
import java.awt.Desktop;
import java.net.URI;
import javax.swing.JOptionPane;

/** Stable topic links; video files can be replaced without rebuilding desktop clients. */
final class AcademyLinks {
    private AcademyLinks() {}
    static String address(String topic, boolean video) {
        String safeTopic = topic != null && topic.matches("[A-Za-z0-9]+") ? topic + "/" : "";
        return "https://ledschemedesigner.ru/#academy/" + safeTopic + (video ? "video" : "text");
    }
    static void open(Component owner, String topic, boolean video) {
        String address = address(topic, video);
        try {
            if (!Desktop.isDesktopSupported() || !Desktop.getDesktop().isSupported(Desktop.Action.BROWSE))
                throw new UnsupportedOperationException();
            Desktop.getDesktop().browse(URI.create(address));
        } catch (Exception ex) {
            JOptionPane.showMessageDialog(owner, UiText.get("helpUi", "academy.openFailed") + "\n" + address,
                    UiText.get("helpUi", "academy.title"), JOptionPane.INFORMATION_MESSAGE);
        }
    }
}
