package com.vjstb.ledscheme.devicemonitor;

import com.vjstb.ledscheme.addon.*;
import com.vjstb.ledscheme.i18n.UiText;
import java.awt.*;
import java.awt.event.*;
import javax.swing.*;

/** Installation has no UI, session or workers; opening owns one monitor consumer. */
public final class DeviceMonitorAddon implements AveAddon {
    private volatile boolean closed;
    private AddonHost host;
    private JDialog window;
    private MonitorPanel panel;
    public String id(){return "device-monitor";}
    public String title(){return "Live System Monitor";}
    public int apiVersion(){return API_VERSION;}
    public java.util.List<AddonOperation> operations(){return java.util.List.of();}
    public void initialize(AddonHost host){this.host=host;}
    public void open(Window owner) {
        if(!SwingUtilities.isEventDispatchThread()){SwingUtilities.invokeLater(()->open(owner));return;}
        if(closed||host==null)return;
        if(window==null||!window.isDisplayable()) {
            panel=new MonitorPanel(UiText.locale(),host.addonServices().orElseThrow(()->new AddonException("service_unavailable","Device Engine unavailable")));
            window=new JDialog(owner,title());window.setDefaultCloseOperation(WindowConstants.DISPOSE_ON_CLOSE);
            window.setContentPane(panel);window.setMinimumSize(new Dimension(980,650));window.pack();window.setLocationRelativeTo(owner);
            var current=panel;var dialog=window;
            window.addWindowListener(new WindowAdapter(){public void windowClosed(WindowEvent event){current.close();}});
            window.getRootPane().getInputMap(JComponent.WHEN_IN_FOCUSED_WINDOW).put(KeyStroke.getKeyStroke("ESCAPE"),"close");
            window.getRootPane().getActionMap().put("close",new AbstractAction(){public void actionPerformed(ActionEvent event){current.close();dialog.dispose();}});
        }
        window.setVisible(true);window.toFront();
    }
    public void close()throws Exception {
        closed=true;
        Runnable dispose=()->{if(panel!=null)panel.close();if(window!=null)window.dispose();panel=null;window=null;host=null;};
        if(SwingUtilities.isEventDispatchThread())dispose.run();else SwingUtilities.invokeAndWait(dispose);
    }
}
