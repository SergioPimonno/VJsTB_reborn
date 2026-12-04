package com.vjstb.ledscheme.blackbox;

import com.vjstb.ledscheme.addon.*;
import com.vjstb.ledscheme.i18n.UiText;
import java.awt.*;
import java.awt.event.*;
import javax.swing.*;

/** No SQLite, worker, data directory or window is created on installation. */
public final class DeviceBlackBoxAddon implements AveAddon {
    private AddonHost host;
    private volatile boolean closed;
    private JDialog window;
    private BlackBoxPanel panel;
    public String id(){return "device-blackbox";}
    public String title(){return "Show Black Box";}
    public int apiVersion(){return API_VERSION;}
    public java.util.List<AddonOperation> operations(){return java.util.List.of();}
    public void initialize(AddonHost host){this.host=host;}
    public void open(Window owner){
        if(!SwingUtilities.isEventDispatchThread()){SwingUtilities.invokeLater(()->open(owner));return;}if(closed||host==null)return;
        if(window==null||!window.isDisplayable()){
            panel=new BlackBoxPanel(UiText.locale(),host);window=new JDialog(owner,title());window.setDefaultCloseOperation(WindowConstants.DISPOSE_ON_CLOSE);
            window.setContentPane(panel);window.setMinimumSize(new Dimension(1080,720));window.pack();window.setLocationRelativeTo(owner);
            var owned=panel;var dialog=window;window.addWindowListener(new WindowAdapter(){public void windowClosed(WindowEvent e){owned.close();}});
            window.getRootPane().getInputMap(JComponent.WHEN_IN_FOCUSED_WINDOW).put(KeyStroke.getKeyStroke("ESCAPE"),"close");
            window.getRootPane().getActionMap().put("close",new AbstractAction(){public void actionPerformed(ActionEvent e){owned.close();dialog.dispose();}});
        }
        window.setVisible(true);window.toFront();
    }
    public void close()throws Exception{
        closed=true;Runnable dispose=()->{if(panel!=null)panel.close();if(window!=null)window.dispose();panel=null;window=null;host=null;};
        if(SwingUtilities.isEventDispatchThread())dispose.run();else SwingUtilities.invokeAndWait(dispose);
    }
}
