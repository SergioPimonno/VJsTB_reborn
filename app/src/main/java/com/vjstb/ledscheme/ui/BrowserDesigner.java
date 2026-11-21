package com.vjstb.ledscheme.ui;

import com.vjstb.ledscheme.api.ExternalApi;
import com.vjstb.ledscheme.i18n.UiText;
import java.awt.Desktop;
import java.awt.Toolkit;
import java.awt.datatransfer.StringSelection;
import java.net.URI;
import javax.swing.JFrame;
import javax.swing.JOptionPane;

/**
 * Menu action "Interface designer in the browser": opens the designer page served by the local API with a fresh
 * one-time session. The secret goes in the address fragment, so it is not sent anywhere and not logged by a server.
 * Needs the external API to be switched on; if it is not, the user is told where to switch it on (the application
 * does not switch on a network port by itself).
 */
final class BrowserDesigner {
    private BrowserDesigner() {}

    /**
     * Opens the designer on a theme of the library: {@code id} edits that theme in place, {@code themeText} (a theme
     * copied from {@code id}) starts a new one, and both null starts a blank theme. The browser designer is the only
     * editor of themes; the library keeps only the preview.
     */
    static void openOn(JFrame owner, String id, String themeText) {
        if (ExternalApi.gui() == null) { // no API, no designer: tell where to switch it on, and keep the current draft
            open(owner);
            return;
        }
        ThemeStudioApi.startDraft(id == null ? com.vjstb.ledscheme.theme.BuiltInThemes.NEW : id, themeText);
        open(owner);
    }

    static void open(JFrame owner) {
        ExternalApi api = ExternalApi.gui();
        String url = api == null ? null : api.openDesigner();
        if (url == null) {
            JOptionPane.showMessageDialog(owner, UiText.get("netStudio", "needApi"), UiText.get("netStudio", "title"),
                    JOptionPane.INFORMATION_MESSAGE);
            return;
        }
        try {
            if (Desktop.isDesktopSupported() && Desktop.getDesktop().isSupported(Desktop.Action.BROWSE)) {
                Desktop.getDesktop().browse(new URI(url));
                return;
            }
        } catch (Exception ignored) {
            // fall through to the manual way
        }
        Toolkit.getDefaultToolkit().getSystemClipboard().setContents(new StringSelection(url), null);
        JOptionPane.showMessageDialog(owner, UiText.get("netStudio", "copied"), UiText.get("netStudio", "title"),
                JOptionPane.INFORMATION_MESSAGE);
    }
}
