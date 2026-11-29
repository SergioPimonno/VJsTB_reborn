package com.vjstb.ledscheme.ui;
import static com.vjstb.ledscheme.ui.CourseCapture.*;
import com.vjstb.ledscheme.model.*;import com.vjstb.ledscheme.service.*;import com.vjstb.ledscheme.settings.*;import com.vjstb.ledscheme.store.*;import com.vjstb.ledscheme.i18n.UiText;
import java.io.*;import java.awt.*;import java.util.*;import java.util.List;import javax.swing.*;
public class RichCourseCapture {
 public static void main(String[] args)throws Exception {
  File base=new File(args[0]);out=new File(base,"frames");File data=new File(base,"source/rich-demo-"+System.currentTimeMillis());data.mkdirs();
  System.setProperty("ave.data",data.getAbsolutePath());System.setProperty("user.home",new File(data,"Demo").getAbsolutePath());System.setProperty("flatlaf.uiScale","1.25");UiText.initialize("ru");
  edt(()->{try{UIManager.setLookAndFeel(LafStyle.byId(null).createLaf());}catch(Exception e){throw new RuntimeException(e);}Palette.applyTheme(true);
   model=new AppModel(new WorkspaceStore(new File(data,"workspace.json")));settings=new SettingsManager(new SettingsStore(new File(data,"settings.json")));
   new com.vjstb.ledscheme.ScenarioShotSpike().buildSampleWorkspace(model);main=model.getCurrentScreen();cabinet=model.typeOf(main);
   frame=new MainFrame(model,settings);frame.setSize(1600,960);frame.setLocation(-12000,-12000);frame.setVisible(true);
  });
  CourseCaptureMore.attempt("network",()->{CourseCaptureMore.panel("network",()->new NetworkManagerPanel(model,settings),1500,920);dialog("network-addresses",()->new NetworkAddressTableDialog(frame,model));});
  CourseCaptureMore.attempt("prerig",()->{
   edt(()->model.arrangeStructureScreensInLine(model.getCurrentScene().getScreens(),500));
   final JDialog[] d={null};final Prerig3DPanel[] p={null};
   edt(()->{p[0]=new Prerig3DPanel(model);d[0]=new JDialog(frame);d[0].setContentPane(p[0]);d[0].setSize(1540,950);CourseCaptureMore.show(d[0]);});
   Thread.sleep(1500);edt(()->{var list=new ArrayList<com.jogamp.opengl.awt.GLJPanel>();findGl(d[0].getRootPane(),list);for(var g:list)g.display();var view=(StageViz3DPanel)CourseCaptureMore.field(p[0],"view");view.setCamera(com.vjstb.ledscheme.service.stageviz.StageVizMath.lookAt("",new double[]{2500,1500,0},0,-10,18000));});CourseCaptureMore.shoot("prerig",d[0]);edt(()->d[0].dispose());
  });
  CourseCaptureMore.attempt("structure",()->{
   edt(()->{model.updateScreenMount(main,ScreenMountType.STRUCTURE,4,"",1.5,null,null);main.setStructureTowerHeightMm(2000);ScreenLogic.regenerateStructureCells(main,cabinet,3,4,3,2,1,2);});
   final Structure3DDialog[] d={null};edt(()->{d[0]=new Structure3DDialog(frame,model,settings);d[0].setSize(1540,940);CourseCaptureMore.show(d[0]);});Thread.sleep(800);edt(()->{var list=new ArrayList<com.jogamp.opengl.awt.GLJPanel>();findGl(d[0].getRootPane(),list);for(var g:list)g.display();try{Object panel=CourseCaptureMore.field(d[0],"panel");var f=panel.getClass().getDeclaredField("distanceMm");f.setAccessible(true);f.setDouble(panel,22000);}catch(Exception e){throw new RuntimeException(e);}});CourseCaptureMore.shoot("structure",d[0]);edt(()->d[0].dispose());
  });
  CourseCaptureMore.attempt("planner",()->{
   edt(()->{try{var c=Class.forName("com.vjstb.ledscheme.ui.room.PlannerSample");var m=c.getDeclaredMethod("build",AppModel.class);m.setAccessible(true);m.invoke(null,model);}catch(Exception e){throw new RuntimeException(e);}});
   final ControlRoomPlannerDialog[] d={null};edt(()->{d[0]=new ControlRoomPlannerDialog(frame,model,settings);d[0].setSize(1540,940);CourseCaptureMore.show(d[0]);});
   CourseCaptureMore.shoot("planner",d[0]);edt(()->find(d[0].getContentPane(),"План").doClick());CourseCaptureMore.shoot("planner-plan",d[0]);edt(()->find(d[0].getContentPane(),"Спереди").doClick());CourseCaptureMore.shoot("planner-front",d[0]);edt(()->d[0].dispose());
  });
  CourseCaptureMore.attempt("transport",()->{
   edt(()->{var c=new CaseType();c.setName("Учебный кофр 8 кабинетов");c.setLengthMm(1200);c.setWidthMm(650);c.setHeightMm(800);c.setWeightKg(25);c.setMaxStackCount(2);c.setCarriesCabinets(true);c.setCabinetsPerCase(8);model.addCaseType(c);var v=new VehicleType();v.setName("Учебный фургон 4 × 2 м");v.setCargoLengthMm(4000);v.setCargoWidthMm(2000);v.setCargoHeightMm(2200);v.setPayloadKg(1500);model.addVehicleType(v);});
   final VehicleCalculatorDialog[] d={null};edt(()->{d[0]=new VehicleCalculatorDialog(frame,model,settings);CourseCaptureMore.show(d[0]);find(d[0].getContentPane(),"Добавить строку").doClick();var combo=(JComboBox<CaseType>)CourseCaptureMore.field(d[0],"typeCombo");CaseType chosen=null;for(int i=0;i<combo.getItemCount();i++)if(combo.getItemAt(i).getName().startsWith("Учебный"))chosen=combo.getItemAt(i);setTable(d[0].getContentPane(),chosen);});CourseCaptureMore.shoot("transport",d[0]);edt(()->d[0].dispose());
  });
  var json=new com.fasterxml.jackson.databind.ObjectMapper();File mf=new File(out,"frames.json");Map old=json.readValue(mf,Map.class);old.putAll(manifest);json.writerWithDefaultPrettyPrinter().writeValue(mf,old);
  edt(()->{for(Window w:Window.getWindows())w.dispose();});System.out.println("COMPLETE rich "+manifest.size());System.exit(0);
 }
 static boolean setTable(Container c,CaseType chosen){for(Component x:c.getComponents()){if(x instanceof JTable t&&t.getRowCount()>0){t.getModel().setValueAt(chosen,0,0);return true;}if(x instanceof Container p&&setTable(p,chosen))return true;}return false;}
}
