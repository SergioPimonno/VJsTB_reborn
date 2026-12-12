package com.vjstb.ledscheme.ui;

import com.vjstb.ledscheme.service.AppModel;
import java.awt.Dimension;
import java.awt.Window;
import javax.swing.JDialog;

/** Test-only host for the retained experimental editor; never a production UI entry. */
public class ExperimentalStructureDialog extends JDialog {
    final StructureWorkspacePanel workspace;
    private final AppModel model;
    private final AppModel.Listener listener=this::refresh;

    public ExperimentalStructureDialog(Window owner,AppModel model){this(owner,model,null);}
    public ExperimentalStructureDialog(Window owner,AppModel model,com.vjstb.ledscheme.settings.SettingsManager settings){this(owner,model,settings,null);}
    public ExperimentalStructureDialog(Window owner,AppModel model,com.vjstb.ledscheme.settings.SettingsManager settings,
            java.util.function.Consumer<com.vjstb.ledscheme.model.Screen> editScreen){
        super(owner,"",ModalityType.MODELESS);this.model=model;
        workspace=new StructureWorkspacePanel(model);setContentPane(workspace);
        setMinimumSize(new Dimension(900,620));setSize(1400,850);setLocationRelativeTo(owner);
        setDefaultCloseOperation(DISPOSE_ON_CLOSE);model.addListener(listener);refresh();
        javax.swing.SwingUtilities.invokeLater(()->{if(isDisplayable())workspace.frameAll();});
    }
    public void refresh(){setTitle(FreeStructureTemplatePanel.t("workspaceTitle")+" · "+
            (model.getCurrentScreen()==null?FreeStructureTemplatePanel.t("chooseScreen"):model.getCurrentScreen().getName()));}
    @Override public void dispose(){model.removeListener(listener);workspace.dispose();super.dispose();}
}
