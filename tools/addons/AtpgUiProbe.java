import com.fasterxml.jackson.databind.ObjectMapper;
import com.vjstb.ledscheme.addon.*;
import java.awt.*;
import java.awt.image.BufferedImage;
import java.lang.reflect.Proxy;
import java.nio.file.*;
import java.util.*;
import java.util.List;
import java.util.concurrent.*;
import javax.imageio.ImageIO;
import javax.swing.*;

/** Host-only installed ATPG workflow; no windows, screen use, device or SDK. */
public final class AtpgUiProbe {
    static void require(boolean value,String message){if(!value)throw new AssertionError(message);}
    static <T>T edt(Callable<T> code)throws Exception{var task=new FutureTask<T>(code);SwingUtilities.invokeAndWait(task);return task.get();}
    static Component find(Container p,String name){for(var c:p.getComponents()){if(name.equals(c.getName()))return c;if(c instanceof Container child){var result=find(child,name);if(result!=null)return result;}}return null;}
    static void click(Container p,String name){((JButton)Objects.requireNonNull(find(p,name),name)).doClick(0);}
    static void field(Container p,String name,String value){((JTextField)Objects.requireNonNull(find(p,name),name)).setText(value);}
    static void pattern(Container p,String name){var combo=(JComboBox<?>)find(p,"pattern");for(int i=0;i<combo.getItemCount();i++)if(combo.getItemAt(i).toString().equals(name)){combo.setSelectedIndex(i);return;}throw new AssertionError(name);}
    static long workers(){return Thread.getAllStackTraces().keySet().stream().filter(t->t.isAlive()&&t.getName().equals("AVE-ATPG-work")).count();}
    static void settle(Object panel)throws Exception{long end=System.nanoTime()+TimeUnit.SECONDS.toNanos(4);while(edt(()->(Boolean)panel.getClass().getMethod("busy").invoke(panel))&&System.nanoTime()<end)Thread.sleep(5);require(!edt(()->(Boolean)panel.getClass().getMethod("busy").invoke(panel)),"Worker did not finish");}
    static void layout(Container root){root.doLayout();for(var c:root.getComponents())if(c instanceof Container child)layout(child);}
    static void render(JPanel panel,int width,int height,Path file)throws Exception{edt(()->{panel.setSize(width,height);layout(panel);layout(panel);var image=new BufferedImage(width,height,BufferedImage.TYPE_INT_RGB);var g=image.createGraphics();panel.printAll(g);g.dispose();require(ImageIO.write(image,"png",file.toFile()),"PNG missing");return null;});}
    static AddonHost host(){return new AddonHost(){public Path dataDirectory(){throw new AssertionError("No storage needed");}public ProjectContext currentProject(){throw new AssertionError();}public List<DemandSource>demandSources(){throw new AssertionError();}public DemandSnapshot readDemand(String id){throw new AssertionError();}};}
    static void absent(String name)throws Exception{try{Class.forName(name);throw new AssertionError("Optional class in host");}catch(ClassNotFoundException expected){}}
    public static void main(String[] args)throws Exception{
        Path bundle=Path.of(args[0]),run=Path.of(args[1]);Files.createDirectory(run);Path addons=run.resolve("addons"),target=run.resolve("export.png");
        System.setProperty("ave.app",run.resolve("app").toString());System.setProperty("ave.data",run.resolve("data").toString());
        absent("com.vjstb.ledscheme.atpgui.AtpgPanel");absent("com.vjstb.ledscheme.deviceatpg.PatternFrame");
        try(var empty=AddonManager.load(run.resolve("absent"),id->host())){require(empty.uiInstalled().isEmpty()&&empty.operations().isEmpty()&&workers()==0,"Absent side effects");}
        PackageInstaller.install(addons,List.of(new PackageInstaller.Input(bundle.resolve("atpg-0.0.0-any-any.zip"),bundle.resolve("atpg.asset.json"))));Path jar;
        try(var manager=AddonManager.load(addons,id->host())){
            require(manager.problems().isEmpty(),manager.problems().toString());require(manager.uiInstalled().size()==1&&manager.operations().isEmpty(),"Addon registration mismatch");
            require(workers()==0&&Window.getWindows().length==0,"Idle addon has side effects");var installed=manager.installed().getFirst();jar=installed.jar();var loader=installed.instance().getClass().getClassLoader();
            Class<?> type=Class.forName("com.vjstb.ledscheme.atpgui.AtpgPanel",true,loader),dialogType=Class.forName("com.vjstb.ledscheme.atpgui.AtpgPanel$SaveDialog",true,loader);
            Object dialog=Proxy.newProxyInstance(loader,new Class<?>[]{dialogType},(p,m,a)->{if(!m.getName().equals("choose"))throw new AssertionError(m);return target;});
            edt(()->{UIManager.setLookAndFeel("com.formdev.flatlaf.FlatLightLaf");return null;});
            JPanel panel=edt(()->(JPanel)type.getConstructor(Locale.class,dialogType).newInstance(Locale.forLanguageTag("ru"),dialog));
            try{
                require(workers()==0,"Opening panel starts work");
                edt(()->{field(panel,"width","641");field(panel,"height","129");pattern(panel,"GAMMA_RAMP_H");field(panel,"gamma","2");click(panel,"preview");return null;});settle(panel);
                var preview=edt(()->(BufferedImage)type.getMethod("preview").invoke(panel));require(preview.getWidth()==641&&(preview.getRGB(160,0)&0xffffff)==0x808080,"Gamma preview mismatch");
                render(panel,1000,660,run.resolve("ru-light-gamma.png"));
                edt(()->{click(panel,"export");return null;});settle(panel);var png=ImageIO.read(target.toFile());require(png.getWidth()==641&&png.getHeight()==129&&(png.getRGB(160,128)&0xffffff)==0x808080,"Export mismatch");
                byte[] original=Files.readAllBytes(target);edt(()->{click(panel,"export");return null;});settle(panel);require(Arrays.equals(original,Files.readAllBytes(target)),"Existing file replaced");
                edt(()->{pattern(panel,"FRAME_LABEL");field(panel,"width","640");field(panel,"height","360");field(panel,"cell","5");field(panel,"frame","18446744073709551615");click(panel,"preview");return null;});settle(panel);
                edt(()->{UIManager.setLookAndFeel("com.formdev.flatlaf.FlatDarkLaf");SwingUtilities.updateComponentTreeUI(panel);return null;});
                render(panel,820,600,run.resolve("ru-dark-frame.png"));
                edt(()->{var id=(JTextField)find(panel,"frame");var insets=id.getInsets();require(id.getWidth()>=id.getFontMetrics(id.getFont()).stringWidth(id.getText())+insets.left+insets.right+2,
                        "Frame ID is clipped at minimum window size");return null;});
                edt(()->{click(panel,"nextFrame");require(((JTextField)find(panel,"frame")).getText().equals("0"),"Counter did not wrap");click(panel,"undo");require(((JTextField)find(panel,"frame")).getText().equals("18446744073709551615"),"Counter undo failed");return null;});
            }finally{edt(()->{((AutoCloseable)panel).close();return null;});}
            JPanel english=edt(()->(JPanel)type.getConstructor(Locale.class).newInstance(Locale.ENGLISH));
            try{render(english,820,600,run.resolve("en-dark-idle.png"));}finally{edt(()->{((AutoCloseable)english).close();return null;});}
            require(manager.disable("atpg")&&manager.uiInstalled().isEmpty(),"Disable failed");
        }
        long end=System.nanoTime()+TimeUnit.SECONDS.toNanos(2);while(workers()>0&&System.nanoTime()<end)Thread.sleep(5);
        require(workers()==0&&Window.getWindows().length==0,"Worker/window leak");
        for(Path source:List.of(jar,jar.resolveSibling("atpg-patterns.jar"))){Path moved=source.resolveSibling(source.getFileName()+".closed");Files.move(source,moved);Files.move(moved,source);}
        PackageInstaller.select(addons,"atpg",false,false);
        try(var disabled=AddonManager.load(addons,id->host())){require(disabled.installed().isEmpty()&&disabled.uiInstalled().isEmpty(),"Disabled addon loaded");}
        PackageInstaller.rollback(addons);
        try(var restored=AddonManager.load(addons,id->host())){require(restored.installed().size()==1&&restored.problems().isEmpty(),"Rollback failed");}
        var report=new LinkedHashMap<String,Object>();report.put("hostOnlyClasspath",true);report.put("absentClassesUiWorkers",true);report.put("idleWindowsWorkers",0);report.put("previewAndExactExport",true);
        report.put("existingFilePreserved",true);report.put("fullUnsignedCounterUndo",true);report.put("disableRollbackJarRelease",true);report.put("windowsCreated",Window.getWindows().length);report.put("workersAfterClose",workers());report.put("liveWindowAcceptance",false);
        report.put("renders",List.of("ru-light-gamma.png","ru-dark-frame.png","en-dark-idle.png"));
        new ObjectMapper().writerWithDefaultPrettyPrinter().writeValue(run.resolve("verification.json").toFile(),report);System.out.println(new ObjectMapper().writeValueAsString(report));
    }
}
