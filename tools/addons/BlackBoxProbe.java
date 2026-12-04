package com.vjstb.ledscheme.addon;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.vjstb.ledscheme.service.AppModel;
import com.vjstb.ledscheme.store.WorkspaceStore;
import java.awt.*;
import java.awt.image.BufferedImage;
import java.nio.file.*;
import java.util.*;
import java.util.List;
import java.util.concurrent.*;
import javax.imageio.ImageIO;
import javax.swing.*;
import static com.vjstb.ledscheme.addon.MonitorUiProbe.*;

/** Host-only acceptance: private runtime, shared cache, actual SQLite, Swing, export and cleanup. */
public final class BlackBoxProbe {
    static void idleBox(JPanel panel)throws Exception{
        // A live refresh may start between two observations; do not recheck after success.
        long end=System.nanoTime()+TimeUnit.SECONDS.toNanos(5);
        do{if(edt(()->!(Boolean)field(panel,"busy")))return;Thread.sleep(5);}while(System.nanoTime()<end);
        throw new AssertionError("Journal remained busy");
    }
    static void boxClick(JPanel panel,String name)throws Exception{edt(()->{
        var b=(JButton)field(panel,name);require(b.isEnabled(),"Disabled "+name);b.doClick(0);return null;
    });idleBox(panel);}
    static void renderBox(JPanel panel,Path path)throws Exception{edt(()->{
        panel.setSize(1080,720);layout(panel);layout(panel);var image=new BufferedImage(1080,720,BufferedImage.TYPE_INT_RGB);
        var g=image.createGraphics();panel.printAll(g);g.dispose();ImageIO.write(image,"png",path.toFile());return null;
    });}
    static long ownedWorkers(){return Thread.getAllStackTraces().keySet().stream().filter(t->t.isAlive()&&(t.getName().startsWith("AVE-BlackBox")||t.getName().startsWith("AVE-Device")||t.getName().startsWith("AVE-AddonServices"))).count();}
    public static void main(String[] args)throws Exception{
        Path engine=Path.of(args[0]),bundle=Path.of(args[1]),root=Path.of(args[2]);Files.createDirectory(root);
        System.setProperty("ave.data",root.resolve("data").toString());System.setProperty("ave.app",root.resolve("app").toString());
        try{Class.forName("org.sqlite.JDBC");throw new AssertionError("SQLite in base host");}catch(ClassNotFoundException expected){}
        try{Class.forName("com.vjstb.ledscheme.blackbox.DeviceBlackBoxAddon");throw new AssertionError("Black Box in base host");}catch(ClassNotFoundException expected){}
        var app=new AppModel(new WorkspaceStore(root.resolve("workspace.json").toFile()));edt(()->{app.selectProject(app.addProject("Journal fixture"));app.selectScene(app.addScene("A"));return null;});
        var json=new ObjectMapper();String original=edt(()->json.writeValueAsString(app.getCurrentScene()));
        java.util.function.Function<String,AddonHost> hosts=id->new ModelAddonHost(app,root.resolve("addon-data").resolve(id));
        var input=new PackageInstaller.Input(bundle.resolve("device-blackbox-0.0.0-windows-x64.zip"),bundle.resolve("device-blackbox.asset.json"));
        try{PackageInstaller.install(root.resolve("missing"),List.of(input));throw new AssertionError("Missing Engine accepted");}catch(IllegalArgumentException expected){}
        Path addons=root.resolve("addons");install(addons,engine,"device-engine");install(addons,engine,"fixture-adapter");PackageInstaller.install(addons,List.of(input));
        List<Path> privateJars;
        try(var manager=AddonManager.load(addons,hosts)){
            require(manager.problems().isEmpty(),manager.problems().toString());require(ownedWorkers()==0,"Passive installation starts workers");
            require(!Files.exists(root.resolve("addon-data/device-blackbox/journal")),"Installation creates journal");
            var engineAddon=manager.installed().stream().filter(a->a.id().equals("device-engine")).findFirst().orElseThrow().instance();
            var addon=manager.installed().stream().filter(a->a.id().equals("device-blackbox")).findFirst().orElseThrow();
            var loader=addon.instance().getClass().getClassLoader();require(loader!=engineAddon.getClass().getClassLoader(),"Private loaders shared");
            privateJars=new ArrayList<>(List.of(addon.jar()));try(var files=Files.list(addon.jar().getParent().resolve("lib"))){privateJars.addAll(files.filter(p->p.toString().endsWith(".jar")).toList());}
            var host=(AddonHost)field(addon.instance(),"host");var panelClass=Class.forName("com.vjstb.ledscheme.blackbox.BlackBoxPanel",true,loader);
            try(var source=(AutoCloseable)invoke(engineAddon,"startSimulation")){
                await(()->!((List<?>)call(manager,"deviceEngine.snapshot").get("devices")).isEmpty());
                JPanel panel=edt(()->{UIManager.setLookAndFeel("com.formdev.flatlaf.FlatLightLaf");return (JPanel)panelClass.getConstructor(Locale.class,AddonHost.class).newInstance(Locale.forLanguageTag("ru"),host);});
                var owned=addon.instance().getClass().getDeclaredField("panel");owned.setAccessible(true);owned.set(addon.instance(),panel);
                try{
                    idleBox(panel);require(!Files.exists(root.resolve("addon-data/device-blackbox/journal")),"Passive window creates database");
                    boxClick(panel,"start");require(consumers(manager)==1,"Recorder acquires duplicate collector");
                    edt(()->{((JTextField)field(panel,"note")).setText("Симуляция: проверка цепочки LED 9/16");return null;});boxClick(panel,"incident");
                    renderBox(panel,root.resolve("ru-light-journal.png"));
                    edt(()->{((JComboBox<?>)field(panel,"kind")).setSelectedIndex(1);return null;});idleBox(panel);
                    require(edt(()->((JTable)field(panel,"table")).getRowCount())==1,"Incident filter mismatch");renderBox(panel,root.resolve("ru-light-incident.png"));
                    Object session=field(panel,"session"),page=field(panel,"page");
                    completed(invoke(session,"export",page,root.resolve("incident-report.html"),Locale.forLanguageTag("ru")));
                    require(Files.readString(root.resolve("incident-report.html")).contains("Симуляция"),"Export omitted note");
                    require(original.equals(edt(()->json.writeValueAsString(app.getCurrentScene()))),"Recorder mutated project");
                    var originalScene=edt(app::getCurrentScene);
                    edt(()->{app.selectScene(app.addScene("B"));return null;});idleBox(panel);
                    await(()->edt(()->((JTable)field(panel,"table")).getRowCount()==0));
                    edt(()->{app.selectScene(originalScene);return null;});idleBox(panel);
                    await(()->edt(()->((JTable)field(panel,"table")).getRowCount()==1));
                    JPanel english=edt(()->{UIManager.setLookAndFeel("com.formdev.flatlaf.FlatDarkLaf");return (JPanel)panelClass.getConstructor(Locale.class,AddonHost.class).newInstance(Locale.ENGLISH,host);});
                    try{idleBox(english);renderBox(english,root.resolve("en-dark-journal.png"));}
                    finally{edt(()->{((AutoCloseable)english).close();return null;});completed(invoke(english,"termination"));}
                    // Closing the actual module must flush and release while another consumer remains.
                    require(manager.disable("device-blackbox"),"Disable failed");completed(invoke(panel,"termination"));
                    require(consumers(manager)==1,"Disable stopped another consumer");
                }finally{edt(()->{((AutoCloseable)panel).close();return null;});completed(invoke(panel,"termination"));}
                // Read the persisted database with a fresh session in the same private loader.
                var sessionType=Class.forName("com.vjstb.ledscheme.blackbox.BlackBoxSession",true,loader);
                Object reader=sessionType.getConstructor(AddonHost.class,Runnable.class).newInstance(hosts.apply("device-blackbox"),(Runnable)()->{});
                try{
                    var filterType=Class.forName("com.vjstb.ledscheme.blackbox.JournalStore$Filter",true,loader);Object filter=filterType.getMethod("all").invoke(null);
                    var method=sessionType.getMethod("history",filterType,long.class);Object result=completed(method.invoke(reader,filter,Long.MAX_VALUE));
                    var rows=(List<?>)invoke(result,"entries");require(!rows.isEmpty(),"History disappeared after disable");
                    require(invoke(invoke(rows.getFirst(),"record"),"kind").equals("stopped"),"No flushed stop record");
                }finally{((AutoCloseable)reader).close();completed(invoke(reader,"termination"));}
            }
        }
        await(()->ownedWorkers()==0);require(Window.getWindows().length==0,"Created native window");
        for(var jar:privateJars){var moved=jar.resolveSibling(jar.getFileName()+".closed");Files.move(jar,moved);Files.move(moved,jar);}
        PackageInstaller.select(addons,"device-blackbox",false,false);
        try(var disabled=AddonManager.load(addons,hosts)){require(disabled.installed().stream().noneMatch(a->a.id().equals("device-blackbox")),"Disabled package loaded");}
        var report=Map.of("hostHasNoSqlite",true,"privateRuntime",true,"passiveInstallAndWindow",true,"sharedCollector",true,"projectUnchanged",true,
                "sqliteHistoryAfterDisable",true,"stopFlushed",true,"runtimeJarsReleased",true,"workersAfter",ownedWorkers(),"nativeWindows",Window.getWindows().length);
        json.writerWithDefaultPrettyPrinter().writeValue(root.resolve("verification.json").toFile(),report);System.out.println(json.writeValueAsString(report));
    }
}
