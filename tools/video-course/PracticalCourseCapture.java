package com.vjstb.ledscheme.ui;
import static com.vjstb.ledscheme.ui.CourseCapture.*;
import com.vjstb.ledscheme.model.*;import com.vjstb.ledscheme.service.*;
import com.vjstb.ledscheme.settings.*;import com.vjstb.ledscheme.store.*;import com.vjstb.ledscheme.i18n.UiText;
import java.io.*;import java.awt.*;import java.awt.event.*;import java.util.*;import java.util.List;import javax.swing.*;
public class PracticalCourseCapture {
 static Object f(Object o,String n){return CourseCaptureMore.field(o,n);}
 static void press(CanvasPanel canvas,int row,int col,int button)throws Exception {
  edt(()->{try{var wm=CanvasPanel.class.getDeclaredMethod("cabW");wm.setAccessible(true);var hm=CanvasPanel.class.getDeclaredMethod("cabH");hm.setAccessible(true);var pm=CanvasPanel.class.getDeclaredField("PADDING");pm.setAccessible(true);int pad=pm.getInt(null),cw=(int)wm.invoke(canvas),ch=(int)hm.invoke(canvas);int x=pad+col*cw+cw/2,y=pad+row*ch+ch/2;long t=System.currentTimeMillis();canvas.dispatchEvent(new MouseEvent(canvas,MouseEvent.MOUSE_PRESSED,t,0,x,y,1,false,button));canvas.dispatchEvent(new MouseEvent(canvas,MouseEvent.MOUSE_RELEASED,t+80,0,x,y,1,false,button));}catch(Exception e){throw new RuntimeException(e);}});
 }
 public static void main(String[] args)throws Exception {
  File base=new File(args[0]);out=new File(base,"frames");File data=new File(base,"source/practical-demo-"+System.currentTimeMillis());data.mkdirs();
  System.setProperty("ave.data",data.getAbsolutePath());System.setProperty("user.home",new File(data,"Demo").getAbsolutePath());System.setProperty("flatlaf.uiScale","1.25");UiText.initialize("ru");
  edt(()->{try{UIManager.setLookAndFeel(LafStyle.byId(null).createLaf());}catch(Exception e){throw new RuntimeException(e);}Palette.applyTheme(true);
   model=new AppModel(new WorkspaceStore(new File(data,"workspace.json")));settings=new SettingsManager(new SettingsStore(new File(data,"settings.json")));
   model.selectProject(model.addProject("Учебный концерт"));model.selectScene(model.addScene("Главная сцена"));
   cabinet=new CabinetType();cabinet.setName("Учебный 500 × 500");cabinet.setWidthMm(500);cabinet.setHeightMm(500);cabinet.setResolutionWidth(192);cabinet.setResolutionHeight(192);cabinet.setPowerConsumptionW(140);cabinet.setWeightKg(7.5);model.addCabinetType(cabinet);
   main=model.addScreen("Центральный",cabinet.getId(),4,8,0,0);model.selectScreen(main);
   frame=new MainFrame(model,settings);frame.setSize(1600,960);frame.setLocation(-12000,-12000);frame.setVisible(true);
  });
  try{
   stage("c01-start",StageSwitcher.POWER);
   var power=(com.vjstb.ledscheme.ui.stage.PowerStagePanel)f(frame,"powerStage");var canvas=power.canvas();var controller=(ChainInteractionController)f(power,"chainCtrl");
   press(canvas,0,0,MouseEvent.BUTTON1);snap("c01-one");
   for(int i=1;i<4;i++)press(canvas,0,i,MouseEvent.BUTTON1);snap("c01-four");
   press(canvas,0,3,MouseEvent.BUTTON3);snap("c01-remove");press(canvas,0,3,MouseEvent.BUTTON1);snap("c01-restore");
   edt(controller::finish);snap("c01-saved");
   clickPrefix("L2");for(int i=0;i<4;i++)press(canvas,1,i,MouseEvent.BUTTON1);edt(controller::finish);snap("c01-l2");
   clickPrefix("L3");for(int i=0;i<4;i++)press(canvas,2,i,MouseEvent.BUTTON1);edt(controller::finish);snap("c01-l3");
  }catch(Throwable e){e.printStackTrace();}
  try{
   final ScreenPathEditor[] p={null};final JDialog[] d={null};
   edt(()->{p[0]=new ScreenPathEditor(model,main,s->{},()->{});d[0]=new JDialog(frame);d[0].setContentPane(p[0]);d[0].setSize(1150,860);CourseCaptureMore.show(d[0]);});
   CourseCaptureMore.shoot("path-line",d[0]);
   edt(()->{((JList<?>)f(p[0],"segments")).setSelectedIndex(0);((JComboBox<?>)f(p[0],"kind")).setSelectedIndex(1);find(d[0].getContentPane(),"Показать всё").doClick();});CourseCaptureMore.shoot("path-arc",d[0]);
   edt(()->{((JComboBox<?>)f(p[0],"kind")).setSelectedIndex(2);find(d[0].getContentPane(),"Показать всё").doClick();});CourseCaptureMore.shoot("path-bezier",d[0]);edt(()->d[0].dispose());
  }catch(Throwable e){e.printStackTrace();}
  var json=new com.fasterxml.jackson.databind.ObjectMapper();File manifestFile=new File(out,"frames.json");Map old=json.readValue(manifestFile,Map.class);old.putAll(manifest);json.writerWithDefaultPrettyPrinter().writeValue(manifestFile,old);
  edt(()->{for(Window w:Window.getWindows())w.dispose();});System.out.println("COMPLETE practical "+manifest.size());System.exit(0);
 }
}
