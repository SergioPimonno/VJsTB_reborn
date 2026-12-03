package com.vjstb.ledscheme.atpgui;

import com.vjstb.ledscheme.addon.*;
import com.vjstb.ledscheme.i18n.UiText;
import java.awt.Dimension;
import java.awt.Window;
import java.awt.event.*;
import java.util.List;
import javax.swing.*;

/** Optional local ATPG: no window or work until explicitly opened. */
public final class AtpgAddon implements AveAddon {
    private volatile boolean closed;
    private JDialog window;
    private AtpgWorkspace panel;
    private AddonHost host;
    public String id() { return "atpg"; }
    public String title() { return "ATPG"; }
    public int apiVersion() { return API_VERSION; }
    public void initialize(AddonHost host) { this.host = host; }
    public List<AddonOperation> operations() { return List.of(); }
    public void open(Window owner) {
        if (!SwingUtilities.isEventDispatchThread()) { SwingUtilities.invokeLater(() -> open(owner)); return; }
        if (closed) return;
        if (window == null || !window.isDisplayable()) {
            panel = new AtpgWorkspace(UiText.locale(), host);
            window = new JDialog(owner, title()); window.setDefaultCloseOperation(WindowConstants.DISPOSE_ON_CLOSE);
            window.setContentPane(panel); window.setMinimumSize(new Dimension(820, 600)); window.pack(); window.setLocationRelativeTo(owner);
            var current = panel; var dialog = window;
            window.addWindowListener(new WindowAdapter() { public void windowClosed(WindowEvent e) { current.close(); } });
            window.getRootPane().getInputMap(JComponent.WHEN_IN_FOCUSED_WINDOW).put(KeyStroke.getKeyStroke("ESCAPE"), "close");
            window.getRootPane().getActionMap().put("close", new AbstractAction() {
                public void actionPerformed(ActionEvent e) { current.close(); dialog.dispose(); }
            });
        }
        window.setVisible(true); window.toFront();
    }
    public void close() throws Exception {
        closed = true;
        Runnable dispose = () -> { if (panel != null) panel.close(); if (window != null) window.dispose(); panel = null; window = null; };
        if (SwingUtilities.isEventDispatchThread()) dispose.run(); else SwingUtilities.invokeAndWait(dispose);
    }
}
