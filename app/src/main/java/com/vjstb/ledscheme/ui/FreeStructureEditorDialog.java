package com.vjstb.ledscheme.ui;

import com.vjstb.ledscheme.service.AppModel;
import java.awt.Window;

/** Compatibility entry: all routes open the same primary constructor and optional legacy tower tools. */
public final class FreeStructureEditorDialog extends Structure3DDialog {
    FreeStructureEditorDialog(Window owner,AppModel model){super(owner,model);}
    public static void showWindow(Window owner,AppModel model){
        if(owner instanceof Structure3DDialog dialog){dialog.toFront();return;}
        new FreeStructureEditorDialog(owner,model).setVisible(true);
    }
}
