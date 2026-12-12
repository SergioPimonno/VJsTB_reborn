package com.vjstb.ledscheme.ui;

import com.vjstb.ledscheme.service.AppModel;
import java.awt.Window;

/** AVE 3.1 working release: the established frame/layout editor. */
public class Structure3DDialog extends LegacyStructure3DDialog {

    public Structure3DDialog(Window owner,AppModel model){this(owner,model,null);}
    public Structure3DDialog(Window owner,AppModel model,com.vjstb.ledscheme.settings.SettingsManager settings){this(owner,model,settings,null);}
    public Structure3DDialog(Window owner,AppModel model,com.vjstb.ledscheme.settings.SettingsManager settings,
            java.util.function.Consumer<com.vjstb.ledscheme.model.Screen> editScreen){
        super(owner,model,settings,editScreen);
    }
}
