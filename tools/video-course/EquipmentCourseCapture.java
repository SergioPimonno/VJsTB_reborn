package com.vjstb.ledscheme.equipment.ui;
import com.vjstb.ledscheme.addon.AddonHost;
import com.vjstb.ledscheme.equipment.core.EquipmentService;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.nio.file.*;import java.util.*;import java.awt.*;import java.awt.image.*;
import java.util.List;
import javax.swing.*;import javax.imageio.ImageIO;

/** Demonstrates the engineering addon against fictional local stock only. */
public class EquipmentCourseCapture {
 static Path root;static EquipmentDialog dialog;static ObjectMapper json=new ObjectMapper();
 static void edt(Runnable r)throws Exception{SwingUtilities.invokeAndWait(r);}
 static void pause()throws Exception{Thread.sleep(800);while(dialog.busyForTest())Thread.sleep(200);}
 static AbstractButton find(Container c,String text){for(Component x:c.getComponents()){if(x instanceof AbstractButton b&&text.equals(b.getText()))return b;if(x instanceof Container cc){var b=find(cc,text);if(b!=null)return b;}}return null;}
 static void click(String t)throws Exception{edt(()->Objects.requireNonNull(find(dialog,t),t).doClick());pause();}
 static void shot(String name)throws Exception{pause();edt(()->{try{var r=dialog.getRootPane();var im=new BufferedImage(r.getWidth(),r.getHeight(),BufferedImage.TYPE_INT_RGB);var g=im.createGraphics();r.printAll(g);g.dispose();ImageIO.write(im,"png",root.resolve("frames/"+name+".png").toFile());}catch(Exception e){throw new RuntimeException(e);}});System.out.println("FRAME "+name);}
 public static void main(String[] args)throws Exception{
  root=Path.of(args[0]);Path data=root.resolve("source/equipment-demo-"+System.currentTimeMillis());Files.createDirectories(data);
  System.setProperty("ave.data",data.toString());System.setProperty("user.home",data.resolve("Demo").toString());
  System.setProperty("flatlaf.uiScale","1.25");com.vjstb.ledscheme.i18n.UiText.initialize("ru");
  EquipmentService service=new EquipmentService(data);
  Map snapshot=json.readValue(Path.of(args[1]).toFile(),Map.class);
  service.call("equipment.snapshot.import",Map.of("snapshot",snapshot,"mutationId",UUID.randomUUID().toString()));
  AddonHost host=new AddonHost(){
   public Path dataDirectory(){return data;}
   public ProjectContext currentProject(){return new ProjectContext("course","Учебный концерт","stage","Главная сцена");}
   public List<DemandSource> demandSources(){return List.of();}
   public DemandSnapshot readDemand(String id){throw new UnsupportedOperationException();}
  };
  edt(()->{try{UIManager.setLookAndFeel(com.vjstb.ledscheme.ui.LafStyle.byId(null).createLaf());}catch(Exception e){throw new RuntimeException(e);}dialog=new EquipmentDialog(null,host,service);dialog.setSize(1500,900);dialog.setLocation(-12000,-12000);dialog.setVisible(true);});
  shot("equipment-source");edt(()->dialog.presetListNameForTest("Учебная потребность"));click("Новый список");shot("equipment-list");
  click("Добавить строку");edt(()->{if(dialog.demandForTest().isEditing())dialog.demandForTest().getCellEditor().cancelCellEditing();dialog.demandForTest().setValueAt("NovaStar MCTRL4K",0,0);dialog.demandForTest().setValueAt(4,0,1);});
  click("Сохранить и проверить список");shot("equipment-questions");
  edt(()->dialog.warehousesForTest().setSelectedIndex(1));click("Сохранить и проверить список");shot("equipment-shortage");
  json.writerWithDefaultPrettyPrinter().writeValue(root.resolve("materials/equipment-check.json").toFile(),dialog.checkForTest());
  SwingUtilities.invokeLater(()->find(dialog,"Опросник площадки").doClick());Thread.sleep(1500);
  edt(()->{for(Window w:Window.getWindows())if(w!=dialog&&w instanceof JDialog d&&d.isShowing())try{d.setLocation(-12000,-12000);var r=d.getRootPane();var im=new BufferedImage(r.getWidth(),r.getHeight(),BufferedImage.TYPE_INT_RGB);var g=im.createGraphics();r.printAll(g);g.dispose();ImageIO.write(im,"png",root.resolve("frames/equipment-questionnaire.png").toFile());d.dispose();}catch(Exception e){throw new RuntimeException(e);}});
  edt(dialog::dispose);System.out.println("COMPLETE equipment");System.exit(0);
 }
}
