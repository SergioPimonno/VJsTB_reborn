import com.fasterxml.jackson.databind.ObjectMapper;
import com.vjstb.ledscheme.addon.*;
import java.awt.*;
import java.lang.reflect.Proxy;
import java.nio.file.*;
import java.util.*;
import java.util.List;
import java.util.concurrent.TimeUnit;
import java.util.function.Supplier;
import javax.swing.*;

/** Actual optional video UI and encoder, with injected file choice and no native windows. */
public final class AtpgVideoUiProbe {
    static long workers(){return Thread.getAllStackTraces().keySet().stream().filter(t->t.isAlive()&&t.getName().startsWith("AVE-ATPG-")).count();}
    public static void main(String[] args)throws Exception{
        Path bundle=Path.of(args[0]),run=Path.of(args[1]);Files.createDirectory(run);System.setProperty("ave.app",run.resolve("app").toString());System.setProperty("ave.data",run.resolve("data").toString());Path addons=run.resolve("addons");
        PackageInstaller.install(addons,List.of(new PackageInstaller.Input(bundle.resolve("atpg-0.0.0-any-any.zip"),bundle.resolve("atpg.asset.json"))));Path jar;
        try(var manager=AddonManager.load(addons,id->AtpgUiProbe.host())){
            AtpgUiProbe.require(manager.problems().isEmpty(),manager.problems().toString());var installed=manager.installed().getFirst();jar=installed.jar();var loader=installed.instance().getClass().getClassLoader();
            AtpgUiProbe.require(workers()==0&&ProcessHandle.current().descendants().noneMatch(ProcessHandle::isAlive),"Idle process/worker");
            var workspaceType=Class.forName("com.vjstb.ledscheme.atpgui.AtpgWorkspace",true,loader);
            AtpgUiProbe.edt(()->{UIManager.setLookAndFeel("com.formdev.flatlaf.FlatLightLaf");return null;});
            JPanel workspace=AtpgUiProbe.edt(()->(JPanel)workspaceType.getConstructor(Locale.class,AddonHost.class).newInstance(Locale.forLanguageTag("ru"),AtpgUiProbe.host()));
            Object spec;
            try{
                var pf=workspaceType.getDeclaredField("patterns");pf.setAccessible(true);JPanel patterns=(JPanel)pf.get(workspace);
                AtpgUiProbe.edt(()->{AtpgUiProbe.pattern(patterns,"MOVING_BAR");for(var e:Map.of("width","127","height","63","bar","7","step","3","frame","17").entrySet())AtpgUiProbe.field(patterns,e.getKey(),e.getValue());return null;});
                spec=AtpgUiProbe.edt(()->patterns.getClass().getMethod("spec").invoke(patterns));
                AtpgUiProbe.edt(()->{((JTabbedPane)AtpgUiProbe.find(workspace,"atpgTabs")).setSelectedIndex(2);return null;});
                AtpgUiProbe.render(workspace,820,600,run.resolve("ru-video-workspace.png"));
                AtpgUiProbe.require(workers()==0&&ProcessHandle.current().descendants().noneMatch(ProcessHandle::isAlive),"Video tab starts work");
            }finally{AtpgUiProbe.edt(()->{((AutoCloseable)workspace).close();return null;});}
            Class<?> type=Class.forName("com.vjstb.ledscheme.atpgui.AtpgVideoPanel",true,loader),dialogType=Class.forName("com.vjstb.ledscheme.atpgui.AtpgPanel$SaveDialog",true,loader);
            Supplier<Object> source=()->spec;
            for(boolean russian:new boolean[]{true,false}){
                Path target=run.resolve(russian?"fractional.avi":"decimal.avi");
                Object dialog=Proxy.newProxyInstance(loader,new Class<?>[]{dialogType},(p,m,a)->target);
                AtpgUiProbe.edt(()->{UIManager.setLookAndFeel(russian?"com.formdev.flatlaf.FlatLightLaf":"com.formdev.flatlaf.FlatDarkLaf");return null;});
                JPanel panel=AtpgUiProbe.edt(()->(JPanel)type.getConstructor(Locale.class,Supplier.class,dialogType).newInstance(russian?Locale.forLanguageTag("ru"):Locale.ENGLISH,source,dialog));
                try{
                    AtpgUiProbe.edt(()->{type.getMethod("activate").invoke(panel);((JTextField)AtpgUiProbe.find(panel,"videoFrames")).setText("2+3");if(!russian)((JTextField)AtpgUiProbe.find(panel,"videoFps")).setText("59.94");AtpgUiProbe.click(panel,"videoSave");return null;});AtpgUiProbe.settle(panel);
                    AtpgUiProbe.require(Files.size(target)>0,"Video not saved");byte[] original=Files.readAllBytes(target);
                    AtpgUiProbe.render(panel,820,600,run.resolve(russian?"ru-light-video.png":"en-dark-video.png"));
                    AtpgUiProbe.edt(()->{AtpgUiProbe.click(panel,"videoSave");return null;});AtpgUiProbe.settle(panel);AtpgUiProbe.require(Arrays.equals(original,Files.readAllBytes(target)),"Existing AVI changed");
                }finally{AtpgUiProbe.edt(()->{((AutoCloseable)panel).close();return null;});}
            }
            AtpgUiProbe.require(manager.disable("atpg"),"Disable failed");
        }
        long end=System.nanoTime()+TimeUnit.SECONDS.toNanos(3);while(workers()>0&&System.nanoTime()<end)Thread.sleep(5);
        AtpgUiProbe.require(workers()==0&&ProcessHandle.current().descendants().noneMatch(ProcessHandle::isAlive)&&Window.getWindows().length==0,"Video resource leak");
        for(Path source:List.of(jar,jar.resolveSibling("atpg-patterns.jar"))){Path moved=source.resolveSibling(source.getFileName()+".closed");Files.move(source,moved);Files.move(moved,source);}
        var report=Map.of("hostOnlyClasspath",true,"idleVideoTab",true,"actualUiExports",List.of("fractional.avi","decimal.avi"),"existingFilesPreserved",true,"jarRelease",true,"workersAndChildrenAfterClose",0,"windowsCreated",0,"liveWindowAcceptance",false);
        new ObjectMapper().writerWithDefaultPrettyPrinter().writeValue(run.resolve("verification.json").toFile(),report);System.out.println(new ObjectMapper().writeValueAsString(report));
    }
}
