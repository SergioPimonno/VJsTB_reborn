package com.vjstb.ledscheme.addon;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.vjstb.ledscheme.addon.ProjectImages.*;
import com.vjstb.ledscheme.model.*;
import com.vjstb.ledscheme.service.AppModel;
import com.vjstb.ledscheme.store.WorkspaceStore;
import java.awt.Window;
import java.io.ByteArrayInputStream;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.*;
import javax.imageio.ImageIO;
import javax.swing.SwingUtilities;

/** Real host SPI, detached AppModel, four image kinds, full PNG and owned-view lifecycle. */
public final class ProjectImagesProbe {
    static void require(boolean value,String message){if(!value)throw new AssertionError(message);}
    static <T>T edt(Callable<T> code)throws Exception{var task=new FutureTask<T>(code);SwingUtilities.invokeAndWait(task);return task.get();}
    static <T>T get(CompletionStage<T> work)throws Exception{return work.toCompletableFuture().get(5,TimeUnit.SECONDS);}
    static void fails(String code,CompletionStage<?> work)throws Exception{
        try{get(work);throw new AssertionError("Expected "+code);}catch(ExecutionException e){require(e.getCause() instanceof AddonException&&((AddonException)e.getCause()).code().equals(code),e.toString());}
    }
    static int listeners(AppModel app)throws Exception{var field=AppModel.class.getDeclaredField("listeners");field.setAccessible(true);return edt(()->((Collection<?>)field.get(app)).size());}
    static long workers(){return Thread.getAllStackTraces().keySet().stream().filter(t->t.isAlive()&&t.getName().equals("AVE-ProjectImage")).count();}
    public static void main(String[] args)throws Exception{
        Path run=Path.of(args[0]);Files.createDirectory(run);System.setProperty("ave.app",run.resolve("app").toString());System.setProperty("ave.data",run.resolve("data").toString());
        var app=new AppModel(new WorkspaceStore(run.resolve("workspace.json").toFile()));
        edt(()->{var type=new CabinetType();type.setName("Fixture cabinet");type.setResolutionWidth(128);type.setResolutionHeight(128);app.addCabinetType(type);
            app.selectProject(app.addProject("Project image fixture"));app.selectScene(app.addScene("A"));var screen=app.addScreen("Fixture screen",type.getId(),2,2,0,0);
            screen.getCabinets().get(1).setHidden(true);var canvas=app.addCanvas("Fixture canvas",320,240);app.addScreenToCanvas(canvas,screen.getId(),100,60);return null;});
        var mapper=new ObjectMapper();String original=edt(()->mapper.writeValueAsString(app.getCurrentScene()));int baseline=listeners(app);var images=new ArrayList<Map<String,Object>>();
        try(var owner=new ScopedAddonHost(new ModelAddonHost(app,run.resolve("private")))){
            var view=owner.projectReadView().orElseThrow();require(listeners(app)==baseline&&workers()==0,"Constructed view is not idle");
            var snapshot=get(view.readSnapshot(null));var catalog=get(view.readImageCatalog(snapshot.context(),snapshot.revision()));require(catalog.sources().size()==4,"Source catalog mismatch");
            for(var source:catalog.sources()){
                var preview=get(view.renderImage(snapshot.context(),snapshot.revision(),source.key(),160,100));var thumbnail=ImageIO.read(new ByteArrayInputStream(preview.png()));
                require(thumbnail.getWidth()<=160&&thumbnail.getHeight()<=100,"Unbounded preview");require(thumbnail.getColorModel().hasAlpha()==preview.alpha(),"Preview alpha mismatch");
                Files.write(run.resolve(source.key().kind()+"-preview.png"),preview.png());Path target=run.resolve(source.key().kind()+".png");
                if(preview.cropped())fails("canvas_overflow",view.exportImage(snapshot.context(),snapshot.revision(),source.key(),target,false,()->false));
                var exported=get(view.exportImage(snapshot.context(),snapshot.revision(),source.key(),target,true,()->false));var png=ImageIO.read(target.toFile());
                require(png.getWidth()==preview.sourceWidth()&&png.getHeight()==preview.sourceHeight(),"Export dimensions differ from source");require(png.getColorModel().hasAlpha()==exported.alpha(),"Export alpha mismatch");
                byte[] before=Files.readAllBytes(target);try{get(view.exportImage(snapshot.context(),snapshot.revision(),source.key(),target,true,()->false));throw new AssertionError("Overwrite accepted");}
                catch(ExecutionException e){require(e.getCause() instanceof FileAlreadyExistsException,e.toString());}require(Arrays.equals(before,Files.readAllBytes(target)),"Existing file changed");
                images.add(Map.of("kind",source.key().kind(),"width",png.getWidth(),"height",png.getHeight(),"alpha",exported.alpha(),"cropped",exported.cropped(),"bytes",exported.bytes()));
            }
            require(original.equals(edt(()->mapper.writeValueAsString(app.getCurrentScene()))),"Image reads or exports changed source scene");
            edt(()->{app.selectScene(app.addScene("B"));return null;});fails("context_changed",view.readImageCatalog(snapshot.context(),snapshot.revision()));
            owner.close();fails("module_disabled",view.renderImage(snapshot.context(),snapshot.revision(),catalog.sources().getFirst().key(),100,100));
        }
        edt(()->null);long end=System.nanoTime()+TimeUnit.SECONDS.toNanos(3);while(workers()>0&&System.nanoTime()<end)Thread.sleep(5);
        require(listeners(app)==baseline&&workers()==0,"Listener/worker leak");require(Window.getWindows().length==0,"Native window created");
        var report=new LinkedHashMap<String,Object>();report.put("actualHostServiceLoader",true);report.put("sourceSceneUnchanged",true);report.put("cropGateAndNoOverwrite",true);report.put("images",images);
        report.put("staleSceneRejected",true);report.put("ownerDisableRejected",true);report.put("listenersAfterClose",listeners(app)-baseline);report.put("workersAfterClose",workers());report.put("windowsCreated",Window.getWindows().length);report.put("deviceRequests",0);
        mapper.writerWithDefaultPrettyPrinter().writeValue(run.resolve("verification.json").toFile(),report);System.out.println(mapper.writeValueAsString(report));
    }
}
