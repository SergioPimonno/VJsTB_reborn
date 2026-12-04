package com.vjstb.ledscheme.addon;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.vjstb.ledscheme.model.*;
import com.vjstb.ledscheme.service.*;
import com.vjstb.ledscheme.store.WorkspaceStore;
import java.awt.*;
import java.awt.image.BufferedImage;
import java.nio.file.*;
import java.util.*;
import java.util.List;
import javax.swing.*;
import javax.imageio.ImageIO;
import static com.vjstb.ledscheme.addon.MonitorUiProbe.*;

/** Installed private packages + existing host painters; no native windows or device network. */
public final class MonitorOverlaysProbe {
    static Object access(Object owner,String name,Object... args)throws Exception{
        var method=Arrays.stream(owner.getClass().getMethods()).filter(m->m.getName().equals(name)&&m.getParameterCount()==args.length).findFirst().orElseThrow();
        method.setAccessible(true);return method.invoke(owner,args);
    }
    static JTabbedPane tabs(JPanel panel){var split=(JSplitPane)panel.getComponent(1);return (JTabbedPane)((JPanel)split.getBottomComponent()).getComponent(1);}
    static Object project(JPanel panel)throws Exception{return access(field(panel,"state"),"project");}
    static boolean ready(JPanel panel)throws Exception{return edt(()->project(panel)!=null&&access(project(panel),"problem")==null&&!((Map<?,?>)access(project(panel),"bindings")).isEmpty());}
    public static void main(String[] args)throws Exception{
        Path engine=Path.of(args[0]),managerBundle=Path.of(args[1]),monitorBundle=Path.of(args[2]),root=Path.of(args[3]);Files.createDirectory(root);
        System.setProperty("ave.data",root.resolve("data").toString());System.setProperty("ave.app",root.resolve("app").toString());
        var app=new AppModel(new WorkspaceStore(root.resolve("workspace.json").toFile()));
        edt(()->{
            app.selectProject(app.addProject("Live monitor fixture"));app.selectScene(app.addScene("Main scene"));
            var scene=app.getCurrentScene();var sheet=SchemaSheetMigration.firstSheet(scene,SchemaMode.SIGNAL);sheet.setName("Основной тракт");
            var screen=new Screen();screen.setName("Экран сцены");scene.getScreens().add(screen);
            var node=new SchemaNode(SchemaMode.SIGNAL,SchemaNodeType.CONTROLLER,"Fixture processor",-100,40,null);node.setId("processor");node.setSheetId(sheet.getId());
            var sink=new SchemaNode(SchemaMode.SIGNAL,SchemaNodeType.CUSTOM,"Экран сцены",400,40,screen.getId());sink.setId("screen-node");sink.setSheetId(sheet.getId());
            scene.getSchemaNodes().add(node);scene.getSchemaNodes().add(sink);
            var edge=new SchemaEdge(SchemaMode.SIGNAL,node.getId(),sink.getId(),"LED");edge.setSheetId(sheet.getId());scene.getSchemaEdges().add(edge);
            var plan=new NetworkManagerPlan();scene.setNetworkManagerPlan(plan);var network=new Network();network.setName("Control");plan.getNetworks().add(network);
            var placement=new NetworkDevicePlacement();placement.setId("processor-network");placement.setLinkedSchemaNodeId(node.getId());placement.setCustomLabel("Fixture processor");placement.setXMm(-50);placement.setYMm(20);
            placement.getAttachments().add(new NetworkAttachment(network.getId()));plan.getDevices().add(placement);return null;
        });
        var json=new ObjectMapper();String original=edt(()->json.writeValueAsString(app.getCurrentScene()));
        java.util.function.Function<String,AddonHost> hosts=id->new ModelAddonHost(app,root.resolve("addon-data").resolve(id));
        Path addons=root.resolve("addons");install(addons,engine,"device-engine");install(addons,engine,"fixture-adapter");install(addons,managerBundle,"device-manager");install(addons,monitorBundle,"device-monitor");
        try(var loaded=AddonManager.load(addons,hosts)){
            require(loaded.problems().isEmpty(),loaded.problems().toString());require(workers()==0,"Installation starts workers");
            var managerAddon=loaded.installed().stream().filter(a->a.id().equals("device-manager")).findFirst().orElseThrow().instance();
            var managerLoader=managerAddon.getClass().getClassLoader();var managerType=Class.forName("com.vjstb.ledscheme.devicemanager.ManagerSession",true,managerLoader);
            Object manager=managerType.getConstructor(AddonHost.class,Runnable.class).newInstance(field(managerAddon,"host"),(Runnable)()->{});
            try{
                Object state=completed(invoke(manager,"refresh"));var target=((List<?>)invoke(invoke(state,"monitoring"),"targets")).getFirst();completed(invoke(manager,"startMonitoring",state,target));
                await(()->!((List<?>)call(loaded,"deviceEngine.snapshot").get("devices")).isEmpty());
                var dataType=Class.forName("com.vjstb.ledscheme.devicemanager.ManagerData",true,managerLoader);
                var refType=Class.forName("com.vjstb.ledscheme.devicemanager.DeviceBindings$Reference",true,managerLoader);
                for(var ref:List.of(new String[]{"schemaNode","processor"},new String[]{"networkPlacement","processor-network"})){
                    state=completed(invoke(manager,"refresh"));var devices=(List<?>)dataType.getMethod("devices",Map.class).invoke(null,invoke(state,"telemetry"));
                    require(!devices.isEmpty(),"No fixture cache");var reference=refType.getConstructor(String.class,String.class).newInstance(ref[0],ref[1]);completed(invoke(manager,"bind",state,reference,devices.getFirst()));
                }
                var monitorAddon=loaded.installed().stream().filter(a->a.id().equals("device-monitor")).findFirst().orElseThrow().instance();
                var type=Class.forName("com.vjstb.ledscheme.devicemonitor.MonitorPanel",true,monitorAddon.getClass().getClassLoader());
                var host=(AddonHost)field(monitorAddon,"host");
                JPanel panel=edt(()->{UIManager.setLookAndFeel("com.formdev.flatlaf.FlatLightLaf");return (JPanel)type.getConstructor(Locale.class,AddonHost.class).newInstance(Locale.forLanguageTag("ru"),host);});
                try{
                    idle(panel);await(()->ready(panel));require(consumers(loaded)==1,"Passive overlay starts second collector");
                    edt(()->{tabs(panel).setSelectedIndex(2);return null;});render(panel,root.resolve("signal-ru-light.png"));
                    var hitMap=edt(()->(Map<?,?>)field(field(panel,"diagram"),"hits"));require(hitMap.size()==1,"Missing bound node label");
                    edt(()->{((JComboBox<?>)field(panel,"screenFilter")).setSelectedIndex(1);((JComboBox<?>)field(panel,"sheetFilter")).setSelectedIndex(1);
                        require(((JTable)field(panel,"deviceTable")).getRowCount()==1,"Scope filters lose linked device");return null;});
                    render(panel,root.resolve("filtered-ru-light.png"));
                    edt(()->{var combo=(JComboBox<?>)field(panel,"stateFilter");combo.setSelectedIndex(6);require(((JTable)field(panel,"deviceTable")).getRowCount()==0,"Unknown active reserve matched filter");combo.setSelectedIndex(0);return null;});
                    edt(()->{var combo=(JComboBox<?>)field(panel,"diagramChoice");for(int i=0;i<combo.getItemCount();i++)if(((ProjectDiagrams.Source)combo.getItemAt(i)).key().kind()==ProjectDiagrams.Kind.NETWORK){combo.setSelectedIndex(i);break;}return null;});
                    idle(panel);render(panel,root.resolve("network-ru-light.png"));require(edt(()->((Map<?,?>)field(field(panel,"diagram"),"hits")).size())==1,"Network placement overlay missing");
                    state=completed(invoke(manager,"refresh"));require(((List<?>)invoke(state,"networkAnchors")).size()==1,"Manager missing same network anchors");
                    var networkType=Class.forName("com.vjstb.ledscheme.devicemanager.NetworkPreviewPanel",true,managerLoader);
                    var constructor=networkType.getDeclaredConstructor();constructor.setAccessible(true);JPanel networkPanel=(JPanel)constructor.newInstance();
                    var update=networkType.getDeclaredMethod("update",state.getClass(),java.util.function.BooleanSupplier.class);update.setAccessible(true);Object managerState=state;
                    edt(()->{update.invoke(networkPanel,managerState,(java.util.function.BooleanSupplier)()->true);networkPanel.setSize(980,440);var image=new BufferedImage(980,440,BufferedImage.TYPE_INT_RGB);
                        var g=image.createGraphics();networkPanel.printAll(g);g.dispose();ImageIO.write(image,"png",root.resolve("manager-network.png").toFile());return null;});
                    require(original.equals(edt(()->json.writeValueAsString(app.getCurrentScene()))),"Monitor mutated project");
                    edt(()->{app.renameSchemaSheet(SchemaSheetMigration.firstSheet(app.getCurrentScene(),SchemaMode.SIGNAL),"Переименованный тракт");return null;});
                    await(()->ready(panel));idle(panel);click(panel,"refresh");
                    require(edt(()->((JComboBox<?>)field(panel,"sheetFilter")).getSelectedIndex())==1,"Rename lost stable selection");
                    edt(()->{app.selectScene(app.addScene("Other scene"));return null;});
                    await(()->edt(()->project(panel)!=null&&((Map<?,?>)access(project(panel),"bindings")).isEmpty()));
                    render(panel,root.resolve("switched-scene.png"));require(edt(()->((Map<?,?>)field(field(panel,"diagram"),"hits")).isEmpty()),"Old overlay leaked into new scene");
                }finally{edt(()->{((AutoCloseable)panel).close();return null;});completed(invoke(panel,"termination"));}
            }finally{((AutoCloseable)manager).close();}
            await(()->consumers(loaded)==0);
        }
        await(()->workers()==0);require(Window.getWindows().length==0,"Created native window");
        var report=Map.of("realHostPainters",true,"confirmedBindingsOnly",true,"screenSheetStatusFilters",true,"signalAndNetworkOverlays",true,
                "managerUsesSameEngine",true,"projectUnchanged",true,"renamePreservesSelection",true,"sceneSwitchClearsOverlay",true,
                "workersAfter",workers(),"nativeWindows",Window.getWindows().length);
        json.writerWithDefaultPrettyPrinter().writeValue(root.resolve("verification.json").toFile(),report);System.out.println(json.writeValueAsString(report));
    }
}
