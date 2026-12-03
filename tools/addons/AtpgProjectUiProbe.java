package com.vjstb.ledscheme.addon;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.vjstb.ledscheme.model.CabinetType;
import com.vjstb.ledscheme.model.ControllerInstance;
import com.vjstb.ledscheme.model.SignalChain;
import com.vjstb.ledscheme.service.AppModel;
import com.vjstb.ledscheme.store.WorkspaceStore;
import java.awt.*;
import java.awt.image.BufferedImage;
import java.lang.reflect.Proxy;
import java.nio.file.*;
import java.util.*;
import java.util.List;
import java.util.concurrent.*;
import java.util.concurrent.atomic.*;
import javax.imageio.ImageIO;
import javax.swing.*;

/** Installed optional ATPG over the actual host project API, without windows or display control. */
public final class AtpgProjectUiProbe {
    static void require(boolean value,String message){if(!value)throw new AssertionError(message);}
    static <T>T edt(Callable<T> code)throws Exception{var task=new FutureTask<T>(code);SwingUtilities.invokeAndWait(task);return task.get();}
    static Component find(Container p,String name){for(var c:p.getComponents()){if(name.equals(c.getName()))return c;if(c instanceof Container child){var result=find(child,name);if(result!=null)return result;}}return null;}
    static void click(Container p,String name){((JButton)Objects.requireNonNull(find(p,"project"+name),name)).doClick(0);}
    static void layout(Container root){root.doLayout();for(var c:root.getComponents())if(c instanceof Container child)layout(child);}
    static void render(JPanel panel,Path file)throws Exception{edt(()->{panel.setSize(820,600);layout(panel);layout(panel);var image=new BufferedImage(820,600,BufferedImage.TYPE_INT_RGB);var g=image.createGraphics();panel.printAll(g);g.dispose();ImageIO.write(image,"png",file.toFile());return null;});}
    static void settle(Object panel)throws Exception{long end=System.nanoTime()+TimeUnit.SECONDS.toNanos(5);while(edt(()->(Boolean)panel.getClass().getMethod("busy").invoke(panel))&&System.nanoTime()<end)Thread.sleep(5);require(!edt(()->(Boolean)panel.getClass().getMethod("busy").invoke(panel)),"Busy timeout");}
    static long workers(){return Thread.getAllStackTraces().keySet().stream().filter(t->t.isAlive()&&(t.getName().startsWith("AVE-ATPG-")||t.getName().equals("AVE-ProjectImage"))).count();}
    static int listeners(AppModel app)throws Exception{var f=AppModel.class.getDeclaredField("listeners");f.setAccessible(true);return edt(()->((Collection<?>)f.get(app)).size());}
    public static void main(String[] args)throws Exception{
        Path bundle=Path.of(args[0]),run=Path.of(args[1]);Files.createDirectory(run);System.setProperty("ave.app",run.resolve("app").toString());System.setProperty("ave.data",run.resolve("data").toString());
        var app=new AppModel(new WorkspaceStore(run.resolve("workspace.json").toFile()));
        edt(()->{var type=new CabinetType();type.setName("Fixture");type.setResolutionWidth(128);type.setResolutionHeight(128);app.addCabinetType(type);app.selectProject(app.addProject("ATPG fixture"));app.selectScene(app.addScene("A"));
            var screen=app.addScreen("Экран сцены",type.getId(),3,2,0,0);var canvas=app.addCanvas("Основной канвас",420,300);app.addScreenToCanvas(canvas,screen.getId(),80,70);
            var controller=new ControllerInstance(null,"Controller");controller.setPortCount(16);screen.getControllers().add(controller);
            var chain=new SignalChain(9,false,screen.getCabinets().stream().map(c->c.getId()).toList());chain.setBackupPortNumber(16);app.getCurrentScene().getSignalChains().add(chain);return null;});
        var mapper=new ObjectMapper();String original=edt(()->mapper.writeValueAsString(app.getCurrentScene()));int baseline=listeners(app);Path addons=run.resolve("addons");
        PackageInstaller.install(addons,List.of(new PackageInstaller.Input(bundle.resolve("atpg-0.0.0-any-any.zip"),bundle.resolve("atpg.asset.json"))));Path jar;
        try(var manager=AddonManager.load(addons,id->new ModelAddonHost(app,run.resolve("private")))){
            require(manager.problems().isEmpty(),manager.problems().toString());var installed=manager.installed().getFirst();jar=installed.jar();var loader=installed.instance().getClass().getClassLoader();
            require(workers()==0&&listeners(app)==baseline&&Window.getWindows().length==0,"Idle side effect");
            var hostField=installed.instance().getClass().getDeclaredField("host");hostField.setAccessible(true);AddonHost owner=(AddonHost)hostField.get(installed.instance());
            var workspaceType=Class.forName("com.vjstb.ledscheme.atpgui.AtpgWorkspace",true,loader);
            JPanel workspace=edt(()->(JPanel)workspaceType.getConstructor(Locale.class,AddonHost.class).newInstance(Locale.ENGLISH,owner));
            try{
                require(listeners(app)==baseline&&workers()==0,"Workspace initial tab read project");
                render(workspace,run.resolve("en-workspace-patterns.png"));
                edt(()->{((JTabbedPane)find(workspace,"atpgTabs")).setSelectedIndex(1);return null;});
                var projectField=workspaceType.getDeclaredField("project");projectField.setAccessible(true);JPanel projectPanel=(JPanel)projectField.get(workspace);settle(projectPanel);
                edt(()->{click(projectPanel,"Preview");return null;});settle(projectPanel);render(workspace,run.resolve("en-workspace-project.png"));
            }finally{edt(()->{((AutoCloseable)workspace).close();return null;});}
            long idleEnd=System.nanoTime()+TimeUnit.SECONDS.toNanos(2);while(workers()>0&&System.nanoTime()<idleEnd)Thread.sleep(5);
            require(listeners(app)==baseline&&workers()==0,"Closed workspace leaked resources");
            var type=Class.forName("com.vjstb.ledscheme.atpgui.AtpgProjectPanel",true,loader);var saveType=Class.forName("com.vjstb.ledscheme.atpgui.AtpgPanel$SaveDialog",true,loader);var cropType=Class.forName("com.vjstb.ledscheme.atpgui.AtpgProjectPanel$CropDialog",true,loader);
            var target=new AtomicReference<>(run.resolve("canvas.png"));var allow=new AtomicBoolean(false);var saves=new AtomicInteger();var crops=new AtomicInteger();
            Object save=Proxy.newProxyInstance(loader,new Class<?>[]{saveType},(p,m,a)->{saves.incrementAndGet();return target.get();});
            Object crop=Proxy.newProxyInstance(loader,new Class<?>[]{cropType},(p,m,a)->{crops.incrementAndGet();return allow.get();});
            edt(()->{UIManager.setLookAndFeel("com.formdev.flatlaf.FlatLightLaf");return null;});
            JPanel panel=edt(()->(JPanel)type.getConstructor(Locale.class,AddonHost.class,saveType,cropType).newInstance(Locale.forLanguageTag("ru"),owner,save,crop));
            try{
                require(workers()==0&&listeners(app)==baseline,"Construction read project");edt(()->{type.getMethod("activate").invoke(panel);return null;});settle(panel);
                edt(()->{var source=(JComboBox<?>)find(panel,"projectSource");require(source.getItemCount()==6,"Catalog mismatch: "+source.getItemCount()+" / "+((JTextArea)find(panel,"projectStatus")).getText());source.setSelectedIndex(1);click(panel,"Preview");return null;});settle(panel);
                var preview=edt(()->(ProjectImages.Preview)type.getMethod("preview").invoke(panel));require(preview.cropped()&&preview.sourceWidth()==420&&preview.sourceHeight()==300,"Preview mismatch");
                render(panel,run.resolve("ru-light-project.png"));
                edt(()->{click(panel,"Export");return null;});require(saves.get()==0&&crops.get()==1&&!Files.exists(target.get()),"Declined crop wrote file");allow.set(true);
                edt(()->{click(panel,"Export");return null;});settle(panel);var png=ImageIO.read(target.get().toFile());require(png.getWidth()==420&&png.getHeight()==300,"Export dimensions changed");
                byte[] originalFile=Files.readAllBytes(target.get());edt(()->{click(panel,"Export");return null;});settle(panel);require(Arrays.equals(originalFile,Files.readAllBytes(target.get())),"Existing file replaced");
                edt(()->{UIManager.setLookAndFeel("com.formdev.flatlaf.FlatDarkLaf");SwingUtilities.updateComponentTreeUI(panel);((JComboBox<?>)find(panel,"projectSource")).setSelectedIndex(3);click(panel,"Preview");return null;});settle(panel);
                render(panel,run.resolve("ru-dark-overlay.png"));target.set(run.resolve("overlay.png"));edt(()->{click(panel,"Export");return null;});settle(panel);require(ImageIO.read(target.get().toFile()).getColorModel().hasAlpha(),"Alpha lost");
                edt(()->{((JComboBox<?>)find(panel,"projectSource")).setSelectedIndex(4);click(panel,"Preview");return null;});settle(panel);render(panel,run.resolve("ru-dark-screen-wiring.png"));
                target.set(run.resolve("screen-wiring.png"));edt(()->{click(panel,"Export");return null;});settle(panel);var wiring=ImageIO.read(target.get().toFile());require(wiring.getWidth()==256&&wiring.getHeight()==384,"Wiring dimensions changed");
                edt(()->{((JComboBox<?>)find(panel,"projectSource")).setSelectedIndex(5);click(panel,"Preview");return null;});settle(panel);target.set(run.resolve("canvas-wiring.png"));edt(()->{click(panel,"Export");return null;});settle(panel);
                require(ImageIO.read(target.get().toFile()).getWidth()==420,"Canvas wiring dimensions changed");
                require(original.equals(edt(()->mapper.writeValueAsString(app.getCurrentScene()))),"Source scene mutated");
                edt(()->{app.selectScene(app.addScene("Empty"));return null;});edt(()->null);require(edt(()->type.getMethod("preview").invoke(panel))==null&&listeners(app)==baseline,"Stale scene retained");
                edt(()->{click(panel,"Refresh");return null;});settle(panel);require(manager.disable("atpg"),"Disable failed");edt(()->null);require(listeners(app)==baseline,"Disabled owner listener leak");
            }finally{edt(()->{((AutoCloseable)panel).close();return null;});}
        }
        long end=System.nanoTime()+TimeUnit.SECONDS.toNanos(3);while(workers()>0&&System.nanoTime()<end)Thread.sleep(5);require(workers()==0&&listeners(app)==baseline&&Window.getWindows().length==0,"Final resource leak");
        for(Path source:List.of(jar,jar.resolveSibling("atpg-patterns.jar"))){Path moved=source.resolveSibling(source.getFileName()+".closed");Files.move(source,moved);Files.move(moved,source);}
        var report=new LinkedHashMap<String,Object>(Map.of("hostOnlyClasspath",true,"actualHostProjectImages",true,"cropDeclineAndAccept",true,"fullSizeAlphaAndNoOverwrite",true,"sourceSceneUnchanged",true,"sceneChangeClearsPreview",true,"disableClosesView",true,"jarRelease",true,"windowsAndWorkersAfterClose",0,"liveWindowAcceptance",false));report.put("wiringScreenAndCanvas",true);
        mapper.writerWithDefaultPrettyPrinter().writeValue(run.resolve("verification.json").toFile(),report);System.out.println(mapper.writeValueAsString(report));
    }
}
