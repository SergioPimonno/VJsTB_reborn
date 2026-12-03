import com.fasterxml.jackson.databind.ObjectMapper;
import com.vjstb.ledscheme.addon.*;
import java.awt.*;
import java.awt.image.BufferedImage;
import java.nio.file.*;
import java.util.*;
import java.util.List;
import java.util.concurrent.TimeUnit;
import javax.imageio.ImageIO;
import javax.swing.*;

/** Installed optional playback under actual Swing EDT; no native window or physical output. */
public final class AtpgPlaybackUiProbe {
    static long workers(){return Thread.getAllStackTraces().keySet().stream().filter(t->t.isAlive()&&t.getName().startsWith("AVE-ATPG-")).count();}
    static BufferedImage frame(JPanel panel)throws Exception {
        Object canvas=AtpgUiProbe.find(panel,"playbackPreview");var method=canvas.getClass().getDeclaredMethod("frame");method.setAccessible(true);
        return AtpgUiProbe.edt(()->(BufferedImage)method.invoke(canvas));
    }
    public static void main(String[] args)throws Exception {
        Path bundle=Path.of(args[0]),run=Path.of(args[1]);Files.createDirectory(run);
        System.setProperty("ave.app",run.resolve("app").toString());System.setProperty("ave.data",run.resolve("data").toString());
        AtpgUiProbe.absent("com.vjstb.ledscheme.atpgui.AtpgPlaybackPanel");Path addons=run.resolve("addons"),jar;
        PackageInstaller.install(addons,List.of(new PackageInstaller.Input(bundle.resolve("atpg-0.0.0-any-any.zip"),bundle.resolve("atpg.asset.json"))));
        try(var manager=AddonManager.load(addons,id->AtpgUiProbe.host())) {
            AtpgUiProbe.require(manager.problems().isEmpty(),manager.problems().toString());
            var installed=manager.installed().getFirst();jar=installed.jar();var loader=installed.instance().getClass().getClassLoader();
            var workspaceType=Class.forName("com.vjstb.ledscheme.atpgui.AtpgWorkspace",true,loader);
            for(boolean ru:new boolean[]{true,false}) {
                AtpgUiProbe.edt(()->{UIManager.setLookAndFeel(ru?"com.formdev.flatlaf.FlatLightLaf":"com.formdev.flatlaf.FlatDarkLaf");return null;});
                JPanel workspace=AtpgUiProbe.edt(()->(JPanel)workspaceType.getConstructor(Locale.class,AddonHost.class)
                        .newInstance(ru?Locale.forLanguageTag("ru"):Locale.ENGLISH,AtpgUiProbe.host()));
                // Attach through the actual addon's ownership field so manager.disable also closes this workspace.
                var ownerPanel=installed.instance().getClass().getDeclaredField("panel");ownerPanel.setAccessible(true);ownerPanel.set(installed.instance(),workspace);
                try {
                    var tabs=(JTabbedPane)AtpgUiProbe.find(workspace,"atpgTabs");JPanel patterns=(JPanel)tabs.getComponentAt(0),player=(JPanel)tabs.getComponentAt(3);
                    AtpgUiProbe.edt(()->{
                        AtpgUiProbe.pattern(patterns,"MOVING_BAR");
                        for(var entry:Map.of("width","127","height","63","bar","7","step","3","frame","17").entrySet())AtpgUiProbe.field(patterns,entry.getKey(),entry.getValue());
                        tabs.setSelectedIndex(3);return null;
                    });
                    AtpgUiProbe.require(workers()==0&&Window.getWindows().length==0,"Idle playback starts resources");
                    AtpgUiProbe.edt(()->{
                        AtpgUiProbe.field(player,"playbackFrames","2+3");
                        ((JCheckBox)AtpgUiProbe.find(player,"playbackLoop")).setSelected(false);
                        AtpgUiProbe.click(player,"playbackPlay");return null;
                    });
                    AtpgUiProbe.settle(player);BufferedImage image=frame(player);
                    AtpgUiProbe.require(image!=null&&image.getWidth()==127&&image.getHeight()==63,"Final frame missing");
                    // Independent expected position for frame21, step3, width127.
                    int pos=21*3%127;
                    for(int y=0;y<63;y++)for(int x=0;x<127;x++)
                        AtpgUiProbe.require((image.getRGB(x,y)&0xffffff)==(Math.floorMod(x-pos,127)<7?0xffffff:0),"Final frame geometry");
                    ImageIO.write(image,"png",run.resolve(ru?"ru-final-frame-21.png":"en-final-frame-21.png").toFile());
                    AtpgUiProbe.render(workspace,820,600,run.resolve(ru?"ru-light-playback.png":"en-dark-playback.png"));
                    AtpgUiProbe.edt(()->{
                        var canvas=AtpgUiProbe.find(player,"playbackPreview");var shot=new BufferedImage(canvas.getWidth(),canvas.getHeight(),BufferedImage.TYPE_INT_RGB);
                        var g=shot.createGraphics();canvas.paint(g);g.dispose();
                        ImageIO.write(shot,"png",run.resolve(ru?"ru-preview.png":"en-preview.png").toFile());
                        return null;
                    });
                    AtpgUiProbe.edt(()->{
                        ((JCheckBox)AtpgUiProbe.find(player,"playbackLoop")).setSelected(true);
                        AtpgUiProbe.click(player,"playbackPlay");tabs.setSelectedIndex(0);return null;
                    });
                    AtpgUiProbe.require(!(Boolean)AtpgUiProbe.edt(()->player.getClass().getMethod("busy").invoke(player))&&frame(player)==null,"Tab switch leaves playback");
                    AtpgUiProbe.edt(()->{tabs.setSelectedIndex(3);AtpgUiProbe.click(player,"playbackPlay");return null;});
                    if(!ru)AtpgUiProbe.require(manager.disable("atpg"),"Disable failed");
                } finally {AtpgUiProbe.edt(()->{((AutoCloseable)workspace).close();return null;});}
            }
        }
        long end=System.nanoTime()+TimeUnit.SECONDS.toNanos(3);while(workers()>0&&System.nanoTime()<end)Thread.sleep(5);
        AtpgUiProbe.require(workers()==0&&Window.getWindows().length==0&&ProcessHandle.current().descendants().noneMatch(ProcessHandle::isAlive),"Playback resource leak");
        for(Path source:List.of(jar,jar.resolveSibling("atpg-patterns.jar"))){Path moved=source.resolveSibling(source.getFileName()+".closed");Files.move(source,moved);Files.move(moved,source);}
        var report=Map.of("hostOnlyClasspath",true,"idleWorkersWindows",0,"independentFinalPixels",true,"tabSwitchStops",true,
                "moduleDisableStops",true,"jarRelease",true,"workersAndChildrenAfterClose",0,"windowsCreated",0,"physicalOutputAcceptance",false);
        new ObjectMapper().writerWithDefaultPrettyPrinter().writeValue(run.resolve("verification.json").toFile(),report);
        System.out.println(new ObjectMapper().writeValueAsString(report));
    }
}
