package com.vjstb.ledscheme.addon;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.vjstb.ledscheme.service.AppModel;
import com.vjstb.ledscheme.store.WorkspaceStore;
import java.nio.file.*;
import java.util.*;
import javax.swing.*;
import static com.vjstb.ledscheme.addon.MonitorUiProbe.*;

/** Host-only acceptance: packaged provider, explicit configuration, real native
 * TLS and actual Monitor UI, no desktop windows or hardware endpoints. */
public final class ServerAgentPackageProbe {
    static long agentWorkers(){return Thread.getAllStackTraces().keySet().stream().filter(t->t.isAlive()&&t.getName().startsWith("AVE-ServerAgent")).count();}
    static void idleAgent(JPanel panel)throws Exception{
        long end=System.nanoTime()+5_000_000_000L;
        do{if(edt(()->field(panel,"state")!=null&&!(Boolean)field(panel,"busy")))return;Thread.sleep(5);}while(System.nanoTime()<end);
        throw new AssertionError("Monitor refresh: "+edt(()->"busy="+field(panel,"busy")+", state="+(field(panel,"state")!=null)+", status="+((JTextArea)field(panel,"status")).getText()));
    }
    public static void main(String[] args)throws Exception{
        int port=Integer.parseInt(args[0]);Path identity=Path.of(args[1]),root=Path.of(args[2]);Files.createDirectory(root);String agentId=args[3];
        Path engine=Path.of(args[4]),adapter=Path.of(args[5]),monitor=Path.of(args[6]);
        System.setProperty("ave.data",root.resolve("data").toString());System.setProperty("ave.app",root.resolve("app").toString());
        try{Class.forName("com.vjstb.ledscheme.serveragent.ServerAgentProvider");throw new AssertionError("Agent in base");}catch(ClassNotFoundException expected){}
        var json=new ObjectMapper();var app=new AppModel(new WorkspaceStore(root.resolve("workspace.json").toFile()));
        edt(()->{app.selectProject(app.addProject("Agent fixture"));app.selectScene(app.addScene("A"));return null;});String original=edt(()->json.writeValueAsString(app.getCurrentScene()));
        java.util.function.Function<String,AddonHost> hosts=id->new ModelAddonHost(app,root.resolve("addon-data").resolve(id));
        Path addons=root.resolve("addons");
        try{install(root.resolve("missing"),adapter,"ave-server-agent");throw new AssertionError("Missing Engine accepted");}catch(IllegalArgumentException expected){}
        install(addons,engine,"device-engine");install(addons,adapter,"ave-server-agent");install(addons,monitor,"device-monitor");
        String pin=Files.readString(identity.resolve("certificate.sha256")).trim();
        Path configuration=root.resolve("addon-data/device-engine/monitoring-targets.json");Files.createDirectories(configuration.getParent());
        json.writeValue(configuration.toFile(),Map.of("schemaVersion",1,"targets",List.of(Map.of("id","server:fixture","label","Сервер сцены","adapterId","ave-server-agent",
                "settings",Map.of("agentId",agentId,"address","127.0.0.1","port",Integer.toString(port),"certificateSha256",pin,"tokenFile",identity.resolve("client.token").toString())))));
        try(var absent=AddonManager.load(addons,hosts,Set.of("ave-server-agent"))){
            var monitorAddon=absent.installed().stream().filter(a->a.id().equals("device-monitor")).findFirst().orElseThrow().instance();
            var host=(AddonHost)field(monitorAddon,"host");try(var handle=host.addonServices().orElseThrow().open("device-engine","monitoring",1)){
                var targets=handle.read("targets",Map.of()).toCompletableFuture().get();require(((List<?>)targets.get("targets")).isEmpty(),"Disabled adapter has target");
            }
        }
        Path agentJar;
        try(var loaded=AddonManager.load(addons,hosts)){
            require(loaded.problems().isEmpty(),loaded.problems().toString());require(workers()==0&&agentWorkers()==0,"Passive installation created workers");
            require(loaded.uiInstalled().stream().noneMatch(a->a.id().equals("ave-server-agent")),"Adapter adds UI entry");
            var monitorAddon=loaded.installed().stream().filter(a->a.id().equals("device-monitor")).findFirst().orElseThrow().instance();var host=(AddonHost)field(monitorAddon,"host");
            agentJar=ManagedPackageSet.load(addons,Set.of()).ordered().stream().filter(p->p.descriptor().id().equals("ave-server-agent")).findFirst().orElseThrow().classpath().getFirst();
            try(var first=host.addonServices().orElseThrow().open("device-engine","monitoring",1)){
                var catalog=first.read("targets",Map.of()).toCompletableFuture().get();String publicJson=json.writeValueAsString(catalog);
                require(((List<?>)catalog.get("targets")).size()==1&&!catalog.containsKey("configurationError"),"Configured target missing");
                require(!publicJson.contains(pin)&&!publicJson.contains("client.token")&&!publicJson.contains("127.0.0.1"),"Private settings leaked");
                require(consumers(loaded)==0&&agentWorkers()==0,"Catalogue read connects");
                var firstLease=first.retain(Map.of("targetId","server:fixture")).toCompletableFuture().get();
                await(()->{var devices=(List<?>)call(loaded,"deviceEngine.snapshot").get("devices");return !devices.isEmpty()&&"connected".equals(((Map<?,?>)devices.getFirst()).get("connection"));});
                var type=Class.forName("com.vjstb.ledscheme.devicemonitor.MonitorPanel",true,monitorAddon.getClass().getClassLoader());
                JPanel panel=edt(()->{UIManager.setLookAndFeel("com.formdev.flatlaf.FlatLightLaf");return (JPanel)type.getConstructor(Locale.class,AddonServices.class).newInstance(Locale.forLanguageTag("ru"),host.addonServices().orElseThrow());});
                var owned=monitorAddon.getClass().getDeclaredField("panel");owned.setAccessible(true);owned.set(monitorAddon,panel);
                try{
                    idleAgent(panel);edt(()->{((JButton)field(panel,"start")).doClick(0);return null;});idleAgent(panel);
                    await(()->consumers(loaded)==2);await(()->edt(()->((JTable)field(panel,"deviceTable")).getRowCount()==1));
                    render(panel,root.resolve("agent-monitor-ru.png"));require(agentWorkers()==1,"Two consumers duplicate TLS client");
                    var device=(Map<?,?>)((List<?>)call(loaded,"deviceEngine.snapshot").get("devices")).getFirst();
                    require(((Map<?,?>)device.get("fields")).size()>20,"Native fields absent from managed Engine");
                    firstLease.close();require(consumers(loaded)==1,"Closing first consumer stops Monitor");
                    require(loaded.disable("device-engine"),"Engine disable failed");await(()->agentWorkers()==0);
                    require(edt(()->(Boolean)field(panel,"closed"))&&!loaded.isActive("device-monitor"),"Dependent Monitor was not closed");
                }finally{edt(()->{((AutoCloseable)panel).close();return null;});}
            }
            require(original.equals(edt(()->json.writeValueAsString(app.getCurrentScene()))),"Agent changed project");
        }
        await(()->workers()==0&&agentWorkers()==0);Path renamed=agentJar.resolveSibling("released.jar");Files.move(agentJar,renamed);Files.move(renamed,agentJar);
        var report=Map.of("configuredNativeTarget",true,"missingDependencyRejected",true,"disabledAdapterHasNoTargets",true,"cataloguePassive",true,
                "privateSettingsHidden",true,"sharedNativeConnection",true,"monitorNativeFields",true,"engineDisableCloses",true,"workersAfter",0,"jarReleased",true);
        json.writerWithDefaultPrettyPrinter().writeValue(root.resolve("verification.json").toFile(),report);System.out.println(json.writeValueAsString(report));
    }
}
