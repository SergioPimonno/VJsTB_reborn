package com.vjstb.ledscheme.ui;

import com.vjstb.ledscheme.model.*;
import com.vjstb.ledscheme.service.*;
import com.vjstb.ledscheme.settings.*;
import com.vjstb.ledscheme.store.*;
import com.vjstb.ledscheme.i18n.UiText;
import java.io.*;
import java.awt.*;
import javax.swing.*;

/** Starts an ordinary visible MainFrame with a separate fictional course profile.
 * No lesson actions are automated here: the operator uses the actual desktop UI.
 */
public final class CourseLiveSession {
  public static void main(String[] args) throws Exception {
    File data=new File(args[0]);data.mkdirs();
    System.setProperty("ave.data",data.getAbsolutePath());
    System.setProperty("user.home",new File(data,"Demo").getAbsolutePath());
    System.setProperty("flatlaf.uiScale","1.0");
    UiText.initialize("ru");
    SwingUtilities.invokeAndWait(()->{
      try {UIManager.setLookAndFeel(LafStyle.byId(null).createLaf());}catch(Exception e){throw new RuntimeException(e);}
      Palette.applyTheme(true);
      AppModel model=new AppModel(new WorkspaceStore(new File(data,"workspace.json")));
      SettingsManager settings=new SettingsManager(new SettingsStore(new File(data,"settings.json")));
      settings.setUiShell("classic");settings.setOnboardingCompleted(true);
      if(model.getCabinetTypes().isEmpty()){
        CabinetType c=new CabinetType();c.setName("Учебный 500 × 500");c.setWidthMm(500);c.setHeightMm(500);
        c.setResolutionWidth(192);c.setResolutionHeight(192);c.setPowerConsumptionW(140);c.setWeightKg(7.5);model.addCabinetType(c);
        model.addControllerPreset("Учебный контроллер · 8 портов","Демо",8,3900,2,false,java.util.List.of());
      }
      MainFrame frame=new MainFrame(model,settings);
      frame.setTitle("AVE_ToolBox 3.0 — Учебная запись");
      frame.setBounds(0,0,1680,1000);frame.setVisible(true);
      System.out.println("READY visible isolated AVE_ToolBox course session");
    });
  }
}
