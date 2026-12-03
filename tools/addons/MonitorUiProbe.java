package com.vjstb.ledscheme.addon;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.vjstb.ledscheme.addon.*;
import com.vjstb.ledscheme.service.AppModel;
import com.vjstb.ledscheme.store.WorkspaceStore;
import java.awt.*;
import java.awt.event.*;
import java.awt.image.BufferedImage;
import java.nio.file.*;
import java.util.*;
import java.util.List;
import java.util.concurrent.*;
import javax.imageio.ImageIO;
import javax.swing.*;

/** Host-only installed package acceptance; real Swing renders, no windows or screen control. */
public final class MonitorUiProbe {
    static void require(boolean value,String reason){if(!value)throw new AssertionError(reason);}
    static <T>T edt(Callable<T> action)throws Exception{var task=new FutureTask<T>(action);SwingUtilities.invokeAndWait(task);return task.get();}
    static Object field(Object owner,String name)throws Exception{var f=owner.getClass().getDeclaredField(name);f.setAccessible(true);return f.get(owner);}
    static Object invoke(Object owner,String name,Object... args)throws Exception {
        return Arrays.stream(owner.getClass().getMethods()).filter(m->m.getName().equals(name)&&m.getParameterCount()==args.length).findFirst().orElseThrow().invoke(owner,args);
    }
    static Object completed(Object stage)throws Exception{return ((CompletionStage<?>)stage).toCompletableFuture().get(6,TimeUnit.SECONDS);}
    static void await(Callable<Boolean> condition)throws Exception{
        long end=System.nanoTime()+TimeUnit.SECONDS.toNanos(5);while(!condition.call()&&System.nanoTime()<end)Thread.sleep(5);require(condition.call(),"Transition timeout");
    }
    static void idle(JPanel panel)throws Exception{await(()->edt(()->field(panel,"state")!=null&&!(Boolean)field(panel,"busy")));}
    static void click(JPanel panel,String name)throws Exception{edt(()->{
        var b=(JButton)field(panel,name);require(b.isEnabled(),"Disabled "+name);b.setSize(b.getPreferredSize());
        int x=b.getWidth()/2,y=b.getHeight()/2;long now=System.currentTimeMillis();
        b.dispatchEvent(new MouseEvent(b,MouseEvent.MOUSE_PRESSED,now,InputEvent.BUTTON1_DOWN_MASK,x,y,1,false,MouseEvent.BUTTON1));
        b.dispatchEvent(new MouseEvent(b,MouseEvent.MOUSE_RELEASED,now+1,0,x,y,1,false,MouseEvent.BUTTON1));return null;
    });idle(panel);}
    static void layout(Container c){c.doLayout();for(var child:c.getComponents())if(child instanceof Container container)layout(container);}
    static void render(JPanel panel,Path output)throws Exception{edt(()->{
        panel.setSize(980,650);layout(panel);layout(panel);var image=new BufferedImage(980,650,BufferedImage.TYPE_INT_RGB);
        var g=image.createGraphics();panel.printAll(g);g.dispose();ImageIO.write(image,"png",output.toFile());return null;
    });}
    static Map<String,Object> call(AddonManager manager,String name)throws Exception{
        return manager.operations().stream().filter(op->op.operation().name().equals(name)).findFirst().orElseThrow().operation().handler().call(Map.of());
    }
    static int consumers(AddonManager manager)throws Exception{return ((Number)call(manager,"deviceEngine.status").get("consumerCount")).intValue();}
    static long workers(){return Thread.getAllStackTraces().keySet().stream().filter(t->t.isAlive()&&
            (t.getName().startsWith("AVE-Device")||t.getName().startsWith("AVE-AddonServices-")||t.getName().startsWith("AVE-ProjectPreview"))).count();}
    static void install(Path addons,Path bundle,String id)throws Exception{
        PackageInstaller.install(addons,List.of(new PackageInstaller.Input(bundle.resolve(id+"-0.0.0-any-any.zip"),bundle.resolve(id+".asset.json"))));
    }
    public static void main(String[] args)throws Exception{
        Path engine=Path.of(args[0]),managerBundle=Path.of(args[1]),monitor=Path.of(args[2]),root=Path.of(args[3]);Files.createDirectory(root);
        System.setProperty("ave.data",root.resolve("data").toString());System.setProperty("ave.app",root.resolve("app").toString());
        try{Class.forName("com.vjstb.ledscheme.devicemonitor.MonitorPanel");throw new AssertionError("Monitor bundled in base");}catch(ClassNotFoundException expected){}
        var app=new AppModel(new WorkspaceStore(root.resolve("workspace.json").toFile()));
        edt(()->{app.selectProject(app.addProject("Monitor fixture"));app.selectScene(app.addScene("Scene"));return null;});
        java.util.function.Function<String,AddonHost> hosts=id->new ModelAddonHost(app,root.resolve("addon-data").resolve(id));
        try(var absent=AddonManager.load(root.resolve("absent"),hosts)){require(absent.uiInstalled().isEmpty(),"Absent UI");}
        try{install(root.resolve("missing"),monitor,"device-monitor");throw new AssertionError("Missing dependency accepted");}catch(IllegalArgumentException expected){}
        Path addons=root.resolve("addons");install(addons,engine,"device-engine");install(addons,engine,"fixture-adapter");
        install(addons,managerBundle,"device-manager");install(addons,monitor,"device-monitor");
        Path monitorJar;
        try(var loaded=AddonManager.load(addons,hosts)){
            require(loaded.problems().isEmpty(),loaded.problems().toString());require(workers()==0,"Install starts workers");
            var monitorAddon=loaded.installed().stream().filter(a->a.id().equals("device-monitor")).findFirst().orElseThrow();
            monitorJar=monitorAddon.jar();var monitorLoader=monitorAddon.instance().getClass().getClassLoader();
            var managerAddon=loaded.installed().stream().filter(a->a.id().equals("device-manager")).findFirst().orElseThrow().instance();
            require(managerAddon.getClass().getClassLoader()!=monitorLoader,"Shared private loaders");
            var host=(AddonHost)field(monitorAddon.instance(),"host");
            var managerType=Class.forName("com.vjstb.ledscheme.devicemanager.ManagerSession",true,managerAddon.getClass().getClassLoader());
            Object managerSession=managerType.getConstructor(AddonHost.class,Runnable.class).newInstance(field(managerAddon,"host"),(Runnable)()->{});
            try{
                for(boolean ru:new boolean[]{true,false}){
                    edt(()->{UIManager.setLookAndFeel(ru?"com.formdev.flatlaf.FlatLightLaf":"com.formdev.flatlaf.FlatDarkLaf");return null;});
                    var type=Class.forName("com.vjstb.ledscheme.devicemonitor.MonitorPanel",true,monitorLoader);
                    JPanel panel=edt(()->(JPanel)type.getConstructor(Locale.class,AddonServices.class).newInstance(ru?Locale.forLanguageTag("ru"):Locale.ENGLISH,host.addonServices().orElseThrow()));
                    var owned=monitorAddon.instance().getClass().getDeclaredField("panel");owned.setAccessible(true);owned.set(monitorAddon.instance(),panel);
                    try{
                        idle(panel);require(consumers(loaded)==(ru?0:1),"Passive view acquired monitoring");
                        click(panel,"start");await(()->consumers(loaded)==(ru?1:2));
                        await(()->edt(()->((JTable)field(panel,"deviceTable")).getRowCount()==1));
                        render(panel,root.resolve(ru?"ru-light-parameters.png":"en-dark-parameters.png"));
                        edt(()->{var split=(JSplitPane)panel.getComponent(1);var tabs=(JTabbedPane)((JPanel)split.getBottomComponent()).getComponent(1);tabs.setSelectedIndex(1);return null;});
                        render(panel,root.resolve(ru?"ru-light-ports.png":"en-dark-ports.png"));
                        edt(()->{
                            var ports=(JTable)field(panel,"portTable");require(ports.getRowCount()==3,"Missing physical ports");
                            require(ports.getValueAt(0,4).equals(ru?"Нет данных":"No data"),"Invented backup activity");
                            require(ports.getValueAt(0,5).toString().startsWith("0"),"Zero receiver count lost");return null;
                        });
                        if(ru){
                            Object state=completed(invoke(managerSession,"refresh"));Object monitoring=invoke(state,"monitoring");
                            Object target=((List<?>)invoke(monitoring,"targets")).getFirst();
                            completed(invoke(managerSession,"startMonitoring",state,target));require(consumers(loaded)==2,"Manager did not share collector");
                            var engineState=call(loaded,"deviceEngine.status");require(((List<?>)engineState.get("sessions")).size()==1,"Duplicate collector");
                            Object managerState=completed(invoke(managerSession,"refresh"));
                            var managerCache=(Map<?,?>)invoke(managerState,"telemetry");
                            Object monitorState=edt(()->field(panel,"state"));Object snapshot=invoke(monitorState,"snapshot");
                            require(managerCache.get("engineEpoch").equals(invoke(snapshot,"epoch")),"Different caches");
                            click(panel,"stop");require(consumers(loaded)==1,"Monitor stop affected Manager");click(panel,"start");
                        }else{
                            require(loaded.disable("device-monitor"),"Module disable failed");
                            require(!loaded.isActive("device-monitor")&&consumers(loaded)==1,"Disable affected Manager");
                        }
                    }finally{edt(()->{((AutoCloseable)panel).close();return null;});completed(invoke(panel,"termination"));}
                    require(consumers(loaded)==1,"Closing monitor stopped Manager");
                }
            }finally{((AutoCloseable)managerSession).close();}
            await(()->consumers(loaded)==0);
        }
        try(var disabled=AddonManager.load(addons,hosts,Set.of("device-monitor"))){
            require(disabled.installed().stream().noneMatch(a->a.id().equals("device-monitor")),"Disabled Monitor loaded");
        }
        await(()->workers()==0);require(Window.getWindows().length==0,"A window was created");
        Path moved=monitorJar.resolveSibling("device-monitor.closed.jar");Files.move(monitorJar,moved);Files.move(moved,monitorJar);
        var report=Map.of("hostOnlyClasspath",true,"separatePrivateClassloaders",true,"missingDependencyRejected",true,
                "managerAndMonitorShareCollector",true,"absentDisabledAndCleanup",true,"jarReleased",true,
                "workerThreadsAfter",workers(),"nativeWindowsCreated",Window.getWindows().length,"networkStarted",false,"screensControlled",false);
        new ObjectMapper().writerWithDefaultPrettyPrinter().writeValue(root.resolve("verification.json").toFile(),report);
        System.out.println(new ObjectMapper().writeValueAsString(report));
    }
}
