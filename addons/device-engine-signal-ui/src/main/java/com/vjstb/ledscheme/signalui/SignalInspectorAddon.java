package com.vjstb.ledscheme.signalui;

import com.vjstb.ledscheme.addon.*;
import com.vjstb.ledscheme.i18n.UiText;
import java.awt.Dimension;
import java.awt.Window;
import java.awt.event.*;
import java.util.List;
import javax.swing.*;

/** Optional and lazy: loading this addon creates neither a window nor a worker. */
public final class SignalInspectorAddon implements AveAddon {
    private volatile boolean closed;
    private JDialog window;
    private SignalPanel panel;
    private AddonHost host;
    public String id() { return "signal-inspector"; }
    public String title() { return "Signal Inspector"; }
    public int apiVersion() { return API_VERSION; }
    public void initialize(AddonHost host) { this.host = host; }
    public List<AddonOperation> operations() { return List.of(); }
    public void open(Window owner) {
        if (!SwingUtilities.isEventDispatchThread()) { SwingUtilities.invokeLater(() -> open(owner)); return; }
        if (closed) return;
        if (window == null || !window.isDisplayable()) {
            panel = new SignalPanel(UiText.locale(), null, host, null);
            window = new JDialog(owner, title()); window.setDefaultCloseOperation(WindowConstants.DISPOSE_ON_CLOSE);
            window.setContentPane(panel); window.setMinimumSize(new Dimension(900, 640)); window.pack(); window.setLocationRelativeTo(owner);
            SignalPanel current = panel; JDialog dialog = window;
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
        Runnable dispose = () -> { if (panel != null) panel.close(); if (window != null) window.dispose(); panel = null; window = null; host = null; };
        if (SwingUtilities.isEventDispatchThread()) dispose.run(); else SwingUtilities.invokeAndWait(dispose);
    }
}
