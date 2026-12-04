package com.vjstb.ledscheme.devicemanager;

import com.vjstb.ledscheme.addon.*;
import java.awt.Window;
import java.util.List;
import javax.swing.SwingUtilities;

/** Optional entry point; no UI, project listeners or workers before open. */
public final class DeviceManagerAddon implements AveAddon {
    private volatile AddonHost host;
    private volatile ManagerWindow window;
    private volatile boolean closed;
    private BindingFeed bindings;
    public String id() { return "device-manager"; }
    public String title() { return "Device Manager"; }
    public int apiVersion() { return API_VERSION; }
    public void initialize(AddonHost host) { this.host = host; bindings = new BindingFeed(host); }
    public List<AddonService> services(){return bindings==null?List.of():List.of(bindings.service());}
    public List<AddonOperation> operations() { return List.of(); }
    public void open(Window owner) {
        if (!SwingUtilities.isEventDispatchThread()) { SwingUtilities.invokeLater(() -> open(owner)); return; }
        AddonHost activeHost = host;
        if (closed || activeHost == null) return;
        if (window == null || !window.isDisplayable()) window = new ManagerWindow(owner, activeHost);
        if (closed) { window.dispose(); window = null; return; }
        window.setVisible(true); window.toFront();
    }
    public void close() throws Exception {
        closed = true;
        if(bindings!=null)bindings.close();
        if (window == null) { host = null; return; }
        Runnable dispose = () -> { if (window != null) { window.dispose(); window = null; } host = null; };
        if (SwingUtilities.isEventDispatchThread()) dispose.run(); else SwingUtilities.invokeAndWait(dispose);
    }
}
