package com.vjstb.ledscheme.ui;

import static com.vjstb.ledscheme.ui.CourseCapture.*;
import com.vjstb.ledscheme.model.*;
import com.vjstb.ledscheme.service.*;
import java.awt.*;
import java.lang.reflect.*;
import java.util.*;
import java.util.List;
import javax.swing.*;

/** Additional real application views for the video course; never shipped. */
public final class CourseCaptureMore {
    interface Job { void run() throws Exception; }
    static void attempt(String id, Job job) {
        try { job.run(); } catch(Throwable e) { System.out.println("SKIPPED "+id+": "+e); }
    }
    static Object field(Object obj,String name) {
        try {var f=obj.getClass().getDeclaredField(name);f.setAccessible(true);return f.get(obj);}
        catch(Exception e){throw new RuntimeException(e);}
    }
    static JDialog reflected(String name,Class<?>[] types,Object...args) {
        try {var c=Class.forName("com.vjstb.ledscheme.ui."+name).getDeclaredConstructor(types);c.setAccessible(true);return (JDialog)c.newInstance(args);}
        catch(Exception e){throw new RuntimeException(e);}
    }
    static void show(JDialog d) {d.setModalityType(Dialog.ModalityType.MODELESS);d.setLocation(-12000,-12000);d.setVisible(true);}
    static void shoot(String name,JDialog d) throws Exception {Thread.sleep(350);edt(()->{neutralPaths(d.getRootPane());capture(name,d.getRootPane());});}
    static void panel(String name,java.util.function.Supplier<JPanel> factory,int w,int h)throws Exception {
        dialog(name,()->{var d=new JDialog(frame);d.setContentPane(factory.get());d.setSize(w,h);return d;});
    }
    static void run() throws Exception {
        edt(()->model.selectScreen(main));
        attempt("new-screen",()->{
            final NewScreenDialog[] d={null};
            edt(()->{d[0]=new NewScreenDialog(frame,model,List.of(cabinet),"Центральный",0,0);show(d[0]);});
            shoot("new-screen-default",d[0]);
            edt(()->{((JSpinner)field(d[0],"colsField")).setValue(8);((JSpinner)field(d[0],"rowsField")).setValue(4);});
            shoot("new-screen-grid",d[0]);
            edt(()->((JCheckBox)field(d[0],"byPixels")).doClick());shoot("new-screen-pixels",d[0]);
            edt(()->d[0].dispose());
        });
        for(String sec:new String[]{"general","scheme","wiring","modular","export","server","look"})
            attempt("settings-"+sec,()->dialog("settings-"+sec,()->{var d=new SettingsDialog(frame,settings);d.setSize(1100,780);d.showSection(sec);return d;}));
        attempt("hotkeys",()->dialog("hotkeys",()->new HotkeysDialog(frame,settings)));
        attempt("cabinet",()->dialog("cabinet",()->new CabinetTypeDialog(frame,model,cabinet)));
        attempt("equipment",()->dialog("equipment",()->new EquipmentPresetDialog(frame,model,null)));
        attempt("receiver-type",()->dialog("receiver-type",()->new ReceiverCardTypeDialog(frame,null)));
        attempt("psu-type",()->dialog("psu-type",()->new PowerSupplyTypeDialog(frame,null)));
        attempt("network-type",()->dialog("network-type",()->new NetworkDeviceTypeDialog(frame,null)));
        attempt("export-settings",()->dialog("export-settings",()->new ExportSettingsDialog(frame,settings)));
        attempt("archive",()->dialog("archive",()->reflected("LocalArchiveDialog",new Class<?>[]{Window.class,AppModel.class,com.vjstb.ledscheme.settings.SettingsManager.class},frame,model,settings)));
        attempt("account",()->dialog("account",()->reflected("AccountDialog",new Class<?>[]{Window.class,com.vjstb.ledscheme.settings.SettingsManager.class,Runnable.class},frame,settings,(Runnable)()->{})));
        attempt("mapping",()->dialog("mapping",()->new MappingEditorDialog(frame,model,settings)));
        attempt("network",()->panel("network",()->new NetworkManagerPanel(model,settings),1500,920));
        attempt("network-addresses",()->dialog("network-addresses",()->new NetworkAddressTableDialog(frame,model)));
        attempt("path",()->{
            final ScreenPathEditor[] p={null};final JDialog[] d={null};
            edt(()->{p[0]=new ScreenPathEditor(model,main,s->{},()->{});d[0]=new JDialog(frame);d[0].setContentPane(p[0]);d[0].setSize(1150,860);show(d[0]);});
            shoot("path-line",d[0]);
            edt(()->((JComboBox<?>)field(p[0],"kind")).setSelectedIndex(1));shoot("path-arc",d[0]);
            edt(()->((JComboBox<?>)field(p[0],"kind")).setSelectedIndex(2));shoot("path-bezier",d[0]);
            edt(()->d[0].dispose());
        });
        attempt("prerig",()->panel("prerig",()->new Prerig3DPanel(model),1540,950));
        attempt("structure",()->{
            edt(()->model.updateScreenMount(main,ScreenMountType.STRUCTURE,4,"",1.5,null,null));
            dialog("structure",()->{var d=new Structure3DDialog(frame,model,settings);d.setSize(1540,940);return d;});
        });
        attempt("floor",()->{
            edt(()->model.updateScreenMount(main,ScreenMountType.FLOOR,4,"",1.5,null,null));
            dialog("floor",()->new FloorPlanDialog(frame,model,main,settings));
            edt(()->model.updateScreenMount(main,ScreenMountType.RIGGED,4,"",1.5,null,null));
        });
        attempt("api",()->dialog("api",()->new ApiSettingsDialog(frame,new com.vjstb.ledscheme.api.ExternalApi(model,new com.vjstb.ledscheme.api.ApiSettings(),false))));
        attempt("shape",()->{
            stage("setup-before-cut",StageSwitcher.SETUP);
            edt(()->model.setCabinetsHidden(List.of(main.getCabinets().get(0).getId(),main.getCabinets().get(7).getId()),true));
            snap("setup-cut");edt(()->model.undo());snap("setup-undo");
        });
        attempt("views",()->{
            stage("setup-final",StageSwitcher.SETUP);
            for(String[] b:new String[][]{{"rigging","Подвес"},{"ground-controls","Наземный конструктив"},{"prerig-2d","Прериг"}})
                attempt(b[0],()->{clickPrefix(b[1]);snap(b[0]);});
        });
    }
}
