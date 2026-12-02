package com.vjstb.ledscheme.edidui;

import com.vjstb.ledscheme.addon.AddonHost;
import com.vjstb.ledscheme.addon.AddonOperation;
import com.vjstb.ledscheme.addon.AveAddon;
import com.vjstb.ledscheme.i18n.UiText;
import java.awt.Dimension;
import java.awt.Window;
import java.awt.event.ActionEvent;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;
import java.util.List;
import javax.swing.*;

/** One lazy entry point; install/initialize contributes no window, worker or device connection. */
public final class EdidManagerAddon implements AveAddon {
    private volatile boolean closed;
    private JDialog window;
    private EdidPanel panel;
    private java.nio.file.Path templates;
    public String id() { return "edid-manager"; }
    public String title() { return "EDID Manager"; }
    public int apiVersion() { return API_VERSION; }
    public void initialize(AddonHost host) { templates = host.dataDirectory().resolve("templates"); }
    public List<AddonOperation> operations() { return List.of(); }
    public void open(Window owner) {
        if (!SwingUtilities.isEventDispatchThread()) { SwingUtilities.invokeLater(() -> open(owner)); return; }
        if (closed) return;
        if (window == null || !window.isDisplayable()) {
            panel = new EdidPanel(UiText.locale(), null, templates, null);
            window = new JDialog(owner, title()); window.setDefaultCloseOperation(WindowConstants.DISPOSE_ON_CLOSE);
            window.setContentPane(panel); window.setMinimumSize(new Dimension(800, 560)); window.pack(); window.setLocationRelativeTo(owner);
            EdidPanel current = panel; JDialog dialog = window;
            window.addWindowListener(new WindowAdapter() { public void windowClosed(WindowEvent e) { current.close(); } });
            window.getRootPane().getInputMap(JComponent.WHEN_IN_FOCUSED_WINDOW).put(KeyStroke.getKeyStroke("ESCAPE"), "close");
            window.getRootPane().getActionMap().put("close", new AbstractAction() { public void actionPerformed(ActionEvent e) { current.close(); dialog.dispose(); } });
            window.getRootPane().getInputMap(JComponent.WHEN_IN_FOCUSED_WINDOW).put(KeyStroke.getKeyStroke("control Z"), "undoTiming");
            window.getRootPane().getActionMap().put("undoTiming", current.getActionMap().get("undoTiming"));
        }
        window.setVisible(true); window.toFront();
    }
    @Override public void close() throws Exception {
        closed = true;
        Runnable dispose = () -> { if (panel != null) panel.close(); if (window != null) window.dispose(); panel = null; window = null; };
        if (SwingUtilities.isEventDispatchThread()) dispose.run(); else SwingUtilities.invokeAndWait(dispose);
    }
}
