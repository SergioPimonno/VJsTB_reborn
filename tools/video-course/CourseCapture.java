package com.vjstb.ledscheme.ui;

import com.vjstb.ledscheme.model.*;
import com.vjstb.ledscheme.service.*;
import com.vjstb.ledscheme.settings.*;
import com.vjstb.ledscheme.store.WorkspaceStore;
import com.vjstb.ledscheme.i18n.UiText;
import java.awt.*;
import java.awt.image.BufferedImage;
import java.io.*;
import java.nio.file.*;
import java.util.*;
import java.util.List;
import javax.swing.*;
import javax.imageio.ImageIO;

/** Course production helper, not shipped in the client. Renders real Swing
 * components from an isolated, fictional project. No network or user workspace.
 * These are staged native UI frames, not a recording of mouse interaction. */
public class CourseCapture {
    static File out;
    static MainFrame frame;
    static AppModel model;
    static SettingsManager settings;
    static Map<String, Object> manifest = new LinkedHashMap<>();
    static Screen main;
    static CabinetType cabinet;

    public static void main(String[] args) throws Exception {
        out = new File(args[0]);
        out.mkdirs();
        File data = new File(out.getParentFile(), "demo-data-" + System.currentTimeMillis());
        data.mkdirs();
        System.setProperty("ave.data", data.getAbsolutePath());
        System.setProperty("user.home", new File(data, "Demo").getAbsolutePath());
        System.setProperty("flatlaf.uiScale", "1.25");
        UiText.initialize("ru");
        try {
            edt(() -> {
                try { UIManager.setLookAndFeel(LafStyle.byId(null).createLaf()); }
                catch (Exception e) { throw new RuntimeException(e); }
                Palette.applyTheme(true);
                model = new AppModel(new WorkspaceStore(new File(data, "workspace.json")));
                settings = new SettingsManager(new SettingsStore(new File(data, "settings.json")));
                settings.setUiShell("classic");
                frame = new MainFrame(model, settings);
                frame.setSize(1600, 960);
                frame.setLocation(-12000, -12000);
                frame.setVisible(true);
            });
            snap("00-empty");
            edt(() -> model.selectProject(model.addProject("Учебный концерт")));
            snap("01-project");
            edt(() -> model.selectScene(model.addScene("Главная сцена")));
            snap("02-scene");
            edt(() -> {
                cabinet = new CabinetType();
                cabinet.setName("Учебный 500 × 500");
                cabinet.setWidthMm(500); cabinet.setHeightMm(500);
                cabinet.setResolutionWidth(192); cabinet.setResolutionHeight(192);
                cabinet.setPowerConsumptionW(140); cabinet.setWeightKg(7.5);
                model.addCabinetType(cabinet);
                main = model.addScreen("Центральный", cabinet.getId(), 4, 8, 0, 0);
                model.selectScreen(main);
            });
            snap("03-screen");
            clickPrefix("Кабинеты по отдельности");snap("03-screen-cabinets");
            click("Параметры экрана");snap("03-screen-properties");
            click("Параметры экрана");
            edt(() -> { model.addScreenAutoPosition("Боковой", cabinet.getId(), 3, 4); model.selectScreen(main); });
            snap("04-two-screens");
            stage("power-empty", StageSwitcher.POWER);
            List<String> c = main.getCabinets().stream().map(x -> x.getId()).toList();
            edt(() -> model.addPowerChain(1, c.subList(0, 4)));
            snap("power-chain-one");
            edt(() -> model.addPowerChain(2, c.subList(4, 8)));
            snap("power-chain-two");
            edt(() -> model.addPowerChain(3, c.subList(8, 12)));
            snap("power-chain-three");
            stage("signal-empty", StageSwitcher.SIGNAL);
            edt(() -> {
                var ctrl = model.addControllerPreset("Учебный контроллер · 8 портов", "Демо", 8, 3900, 2, false, List.of());
                model.addControllerToScreen(main, ctrl.getId(), null);
            });
            snap("signal-controller");
            edt(() -> model.addSignalChain(1, false, c.subList(0,8)));
            snap("signal-chain-one");
            edt(() -> model.addSignalChain(2, false, c.subList(8,16)));
            snap("signal-chain-two");
            edt(() -> {
                SchemaNode server = model.addSchemaNode(SchemaMode.SIGNAL, SchemaNodeType.SERVER, "Медиасервер", 60, 100, null);
                SchemaNode ctrl = model.addSchemaNode(SchemaMode.SIGNAL, SchemaNodeType.CONTROLLER, "Контроллер", 420, 100, null);
                SchemaNode screen = model.addSchemaNode(SchemaMode.SIGNAL, SchemaNodeType.SCREEN, "Центральный", 760, 100, main.getId());
                model.addSchemaEdge(SchemaMode.SIGNAL, server.getId(), ctrl.getId(), "Видеосигнал");
                model.addSchemaEdge(SchemaMode.SIGNAL, ctrl.getId(), screen.getId(), "LED-данные");
            });
            click("Общая схема сигнала"); snap("signal-schema");
            stage("power", StageSwitcher.POWER);
            edt(() -> {
                var a=model.addSchemaNode(SchemaMode.POWER, SchemaNodeType.SOURCE,"Ввод питания",60,100,null);
                var b=model.addSchemaNode(SchemaMode.POWER, SchemaNodeType.DISTRO,"Распределение",420,100,null);
                var s=model.addSchemaNode(SchemaMode.POWER, SchemaNodeType.SCREEN,"Центральный",760,100,main.getId());
                model.addSchemaEdge(SchemaMode.POWER,a.getId(),b.getId(),"Вводной кабель");
                model.addSchemaEdge(SchemaMode.POWER,b.getId(),s.getId(),"Питание экрана");
            });
            click("Общая схема питания"); snap("power-schema");
            edt(() -> {
                ContentCanvas cv=model.addCanvas("Основной 1920 × 1080",1920,1080);
                model.addScreenToCanvas(cv,main.getId(),0,0);
            });
            stage("masks",StageSwitcher.VISUALIZATION);
            stage("output",StageSwitcher.OUTPUT);
            stage("libraries",StageSwitcher.LIBRARIES);
            stage("setup",StageSwitcher.SETUP);
            dialog("modules",()->new ModulesDialog(frame));
            dialog("preferences",()->new PreferencesDialog(frame,settings));
            dialog("personalization",()->new PersonalizationDialog(frame,settings));
            dialog("timing",()->new VideoTimingCalculatorDialog(frame));
            dialog("transport",()->new VehicleCalculatorDialog(frame,model,settings));
            dialog("planner",()->new ControlRoomPlannerDialog(frame,model,settings));
            dialog("brief",()->new TzEditorDialog(frame,model,settings));
            edt(() -> {
                var mt=new CabinetType(); mt.setName("Учебный модуль 250 × 250");
                mt.setWidthMm(250);mt.setHeightMm(250);mt.setResolutionWidth(96);mt.setResolutionHeight(96);
                mt.setPowerConsumptionW(40);mt.setWeightKg(1.2);mt.setReceiverCardSeparate(true);
                model.addCabinetType(mt);
                var rc=new ReceiverCardType();rc.setName("Учебная карта · 8 выходов");rc.setModuleOutputs(8);model.addReceiverCardType(rc);
                var ps=new PowerSupplyType();ps.setName("Учебный БП · 200 Вт");ps.setOutputs(4);ps.setRatedPowerW(200.0);model.addPowerSupplyType(ps);
                var s=model.addScreen("Модульный",mt.getId(),4,8,0,20);model.selectScreen(s);
                var all=new GridRect(0,0,3,7); model.assignReceiverCardsAuto(all,rc.getId(),4,2);model.assignPowerSuppliesAuto(all,ps.getId());
            });
            stage("modular-signal",StageSwitcher.SIGNAL);click("Приёмные карты");snap("modular-cards");
            stage("modular-power",StageSwitcher.POWER);click("Блоки питания");snap("modular-psu");
            edt(() -> { model.selectScreen(main); var p=model.addProjectionSurface("Проекционная поверхность"); });
            stage("surface",StageSwitcher.SETUP);
            stage("scene3d-controls",StageSwitcher.SCENE_3D);
            if (Boolean.getBoolean("course.extended")) CourseCaptureMore.run();
            edt(() -> model.flushPendingSave());
            new com.fasterxml.jackson.databind.ObjectMapper().writerWithDefaultPrettyPrinter().writeValue(new File(out,"frames.json"),manifest);
        } finally {
            new com.fasterxml.jackson.databind.ObjectMapper().writerWithDefaultPrettyPrinter().writeValue(new File(out,"frames.json"),manifest);
            edt(() -> { for(Window w:Window.getWindows())w.dispose(); });
        }
        System.out.println("COMPLETE frames="+manifest.size());
        System.exit(0);
    }
    static void edt(Runnable r)throws Exception{SwingUtilities.invokeAndWait(r);}
    static void stage(String name,String id)throws Exception{edt(()->frame.gotoStage(id));snap(name);}
    static void snap(String name)throws Exception{Thread.sleep(450);edt(()->capture(name,frame.getRootPane()));}
    static void capture(String name,Container root){
        root.validate();
        BufferedImage im=new BufferedImage(root.getWidth(),root.getHeight(),BufferedImage.TYPE_INT_RGB);
        java.util.List<com.jogamp.opengl.awt.GLJPanel> gl=new ArrayList<>();findGl(root,gl);
        Graphics2D g=im.createGraphics();
        try{
            for(var panel:gl){panel.display();panel.setupPrint(1,1,0,-1,-1);}
            root.printAll(g);
        }finally{
            for(var panel:gl)panel.releasePrint();
            g.dispose();
        }
        try{ImageIO.write(im,"png",new File(out,name+".png"));}catch(IOException e){throw new RuntimeException(e);}
        List<Object> controls=new ArrayList<>(); collect(root,root,controls);
        manifest.put(name,Map.of("width",im.getWidth(),"height",im.getHeight(),"controls",controls,"type","native-staged-frame"));
        System.out.println("FRAME "+name+" "+im.getWidth()+"x"+im.getHeight());
    }
    static void collect(Container c,Container root,List<Object> result){
        for(Component x:c.getComponents()){
            if(!x.isShowing())continue;
            String text=x instanceof AbstractButton b?b.getText():x instanceof JLabel l?l.getText():null;
            if(text!=null&&!text.isBlank()){
                Point p=SwingUtilities.convertPoint(x.getParent(),x.getLocation(),root);
                result.add(Map.of("text",text,"x",p.x,"y",p.y,"w",x.getWidth(),"h",x.getHeight()));
            }
            if(x instanceof Container k)collect(k,root,result);
        }
    }
    static void findGl(Container c,List<com.jogamp.opengl.awt.GLJPanel> result){
        for(Component x:c.getComponents()){
            if(!x.isShowing())continue;
            if(x instanceof com.jogamp.opengl.awt.GLJPanel p)result.add(p);
            else if(x instanceof Container k)findGl(k,result);
        }
    }
    static AbstractButton find(Container c,String text){
        for(Component x:c.getComponents()){
            if(x instanceof AbstractButton b && text.equals(b.getText()) && b.isShowing())return b;
            if(x instanceof Container k){var v=find(k,text);if(v!=null)return v;}
        }return null;
    }
    static void click(String text)throws Exception{edt(()->{var b=find(frame.getContentPane(),text);if(b==null)throw new IllegalStateException("Button not found: "+text);b.doClick();});Thread.sleep(300);}
    static AbstractButton findPrefix(Container c,String text){
        for(Component x:c.getComponents()){
            if(x instanceof AbstractButton b&&b.getText()!=null&&b.getText().startsWith(text)&&b.isShowing())return b;
            if(x instanceof Container k){var v=findPrefix(k,text);if(v!=null)return v;}
        }return null;
    }
    static void clickPrefix(String text)throws Exception{edt(()->{var b=findPrefix(frame.getContentPane(),text);if(b==null)throw new IllegalStateException("Button prefix not found: "+text);b.doClick();});Thread.sleep(300);}
    interface Factory{JDialog create();}
    static void dialog(String name,Factory factory)throws Exception{
        final JDialog[] d={null};
        edt(()->{d[0]=factory.create();d[0].setModalityType(Dialog.ModalityType.MODELESS);d[0].setLocation(-12000,-12000);d[0].setVisible(true);});
        Thread.sleep(600);edt(()->{neutralPaths(d[0].getRootPane());capture(name,d[0].getRootPane());d[0].dispose();});
    }
    static void neutralPaths(Container c){
        for(Component x:c.getComponents()){
            if(x instanceof JLabel l&&l.getText()!=null&&l.getText().startsWith("ffmpeg найден:"))
                l.setText("ffmpeg найден: C:/Учебный-комплект/ffmpeg/bin");
            if(x instanceof Container k)neutralPaths(k);
        }
    }
}
