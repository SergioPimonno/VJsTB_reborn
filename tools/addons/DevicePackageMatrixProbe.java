package com.vjstb.ledscheme.addon;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.vjstb.ledscheme.service.AppModel;
import com.vjstb.ledscheme.store.WorkspaceStore;
import java.nio.file.*;
import java.util.*;
import static com.vjstb.ledscheme.addon.MonitorUiProbe.*;

/** Joint local package acceptance: activation, removal and immutable rollback cache. */
public final class DevicePackageMatrixProbe {
    static long allWorkers(){return Thread.getAllStackTraces().keySet().stream().filter(t->t.isAlive()&&(
            t.getName().startsWith("AVE-Device")||t.getName().startsWith("AVE-AddonServices")||t.getName().startsWith("AVE-ServerAgent")||t.getName().startsWith("AVE-BlackBox")||t.getName().startsWith("AVE-ATPG"))).count();}
    public static void main(String[] args)throws Exception{
        Path root=Path.of(args[0]);Files.createDirectory(root);var json=new ObjectMapper();
        System.setProperty("ave.data",root.resolve("data").toString());System.setProperty("ave.app",root.resolve("app").toString());
        var app=new AppModel(new WorkspaceStore(root.resolve("workspace.json").toFile()));
        edt(()->{app.selectProject(app.addProject("Matrix"));app.selectScene(app.addScene("A"));return null;});String before=edt(()->json.writeValueAsString(app.getCurrentScene()));
        java.util.function.Function<String,AddonHost> hosts=id->new ModelAddonHost(app,root.resolve("addon-data").resolve(id));
        Path addons=root.resolve("addons");
        try(var base=AddonManager.load(addons,hosts)){require(base.uiInstalled().isEmpty()&&base.operations().isEmpty(),"Absent packages exposed UI/API");require(allWorkers()==0,"Absent workers");}
        var inputs=new ArrayList<PackageInstaller.Input>();var expected=new LinkedHashMap<String,PackageDescriptor>();
        for(int i=1;i<args.length;i++){
            Path assetPath=Path.of(args[i]);var asset=PackageAsset.read(assetPath);Path archive=assetPath.getParent().resolve(asset.archive().file());
            inputs.add(new PackageInstaller.Input(archive,assetPath));
            try(var zip=new java.util.zip.ZipFile(archive.toFile())){var descriptor=PackageDescriptor.JSON.readValue(zip.getInputStream(zip.getEntry("package.json")),PackageDescriptor.class);expected.put(descriptor.id(),descriptor);}
        }
        var installed=PackageInstaller.install(addons,inputs);require(installed.packages().size()==expected.size(),"Missing installed package");
        var rows=new ArrayList<Map<String,Object>>();
        try(var manager=AddonManager.load(addons,hosts)){
            require(manager.problems().isEmpty(),manager.problems().toString());require(manager.uiInstalled().size()==expected.values().stream().filter(d->d.kind().equals("addon")&&d.entry().uiEntry()).count(),"UI set mismatch");
            require(allWorkers()==0,"Installing all modules starts workers");
            var engine=manager.installed().stream().filter(a->a.id().equals("device-engine")).findFirst().orElseThrow().instance();
            try(var lease=(AutoCloseable)invoke(engine,"startSimulation")){
                await(()->!((List<?>)call(manager,"deviceEngine.snapshot").get("devices")).isEmpty());require(consumers(manager)==1,"Joint modules auto-acquire collectors");
            }
            await(()->allWorkers()==0);
        }
        require(PackageInstaller.rollback(addons).packages().isEmpty(),"First install cannot roll back to absence");
        try(var removed=AddonManager.load(addons,hosts)){require(removed.uiInstalled().isEmpty()&&removed.operations().isEmpty()&&allWorkers()==0,"Empty generation retains runtime");}
        require(PackageInstaller.rollback(addons).equals(installed),"Restoring installed generation failed");
        // Well-formed archives with matching hashes still cannot bypass host compatibility.
        Path incompatible=Path.of(System.getProperty("ave.matrix.incompatible"));
        for(var id:expected.keySet()){
            Path assetPath=incompatible.resolve(id+".asset.json");var asset=PackageAsset.read(assetPath);
            try{PackageInstaller.install(addons,List.of(new PackageInstaller.Input(incompatible.resolve(asset.archive().file()),assetPath)));throw new AssertionError("Future capability accepted: "+id);}
            catch(IllegalArgumentException failure){require(failure.getMessage().contains("capabil"),"Unexpected rejection: "+failure.getMessage());}
            require(PackageDescriptor.readJson(addons.resolve("package-state/active-set.json"),ManagedPackageSet.Generation.class).equals(installed),"Incompatible install changed active generation");
        }
        var sentinel=root.resolve("addon-data/user-sentinel.txt");Files.createDirectories(sentinel.getParent());Files.writeString(sentinel,"preserve");
        for(var id:expected.keySet()){
            var disabled=PackageInstaller.select(addons,id,false,true);
            try(var manager=AddonManager.load(addons,hosts)){
                require(manager.problems().isEmpty(),manager.problems().toString());require(!manager.isActive(id),"Disabled module active");
                var active=ManagedPackageSet.load(addons,Set.of());require(active.ordered().stream().noneMatch(p->p.descriptor().id().equals(id)),"Disabled resource remains visible");
                require(allWorkers()==0,"Disabled module starts workers");
                rows.add(Map.of("id",id,"enabled",true,"disabled",true,"uninstalled",true,"incompatibleHostRejected",true,"cascadeDisabled",disabled.packages().stream().filter(p->!p.enabled()).map(ManagedPackageSet.Selection::id).toList(),"rollbackToEmptyRuntime",true));
            }
            require(PackageInstaller.rollback(addons).equals(installed),"Disable rollback changed versions");
            var removed=PackageInstaller.remove(addons,id,true);
            require(removed.packages().stream().noneMatch(p->p.id().equals(id)),"Removed package remains selected");
            try(var manager=AddonManager.load(addons,hosts)){
                require(manager.problems().isEmpty()&&!manager.isActive(id),"Removed module remains active");
                require(ManagedPackageSet.load(addons,Set.of()).ordered().stream().noneMatch(p->p.descriptor().id().equals(id)),"Removed resource remains visible");
                require(allWorkers()==0,"Removed module starts workers");
            }
            require(PackageInstaller.rollback(addons).equals(installed),"Remove rollback changed versions");
        }
        require(Files.readString(sentinel).equals("preserve"),"User data changed");
        // A modified payload is incompatible with its verified inventory: reject before class loading.
        var selected=ManagedPackageSet.load(addons,Set.of()).ordered().stream().filter(p->p.descriptor().id().equals("ave-server-agent")).findFirst().orElseThrow();
        var jar=selected.classpath().getFirst();byte[] saved=Files.readAllBytes(jar);Files.write(jar,new byte[]{0},StandardOpenOption.APPEND);
        try{
            var invalid=ManagedPackageSet.load(addons,Set.of());require(!invalid.problems().isEmpty()&&invalid.ordered().stream().noneMatch(p->p.descriptor().id().equals("ave-server-agent")),"Corrupt module loaded");
            try(var manager=AddonManager.load(addons,hosts)){require(manager.isActive("device-engine")&&allWorkers()==0,"Invalid optional module breaks base/starts workers");}
        }finally{Files.write(jar,saved);}
        for(var item:ManagedPackageSet.load(addons,Set.of()).ordered())for(var path:item.classpath()){
            Path renamed=path.resolveSibling(path.getFileName()+".released");Files.move(path,renamed);Files.move(renamed,path);
        }
        require(before.equals(edt(()->json.writeValueAsString(app.getCurrentScene()))),"Matrix changed project");
        require(allWorkers()==0&&java.awt.Window.getWindows().length==0,"Matrix leaked workers/windows");
        var report=Map.of("packages",rows,"totalPackages",expected.size(),"absentNoUiApiWorkers",true,"jointInstallPassive",true,
                "singleExplicitFixtureCollector",true,"invalidOptionalPayloadRejected",true,"allJarsReleased",true,"userDataPreserved",true,"projectUnchanged",true,
                "removalMechanism","PackageInstaller.remove; immutable payload cache retained for rollback, user data preserved");
        json.writerWithDefaultPrettyPrinter().writeValue(root.resolve("verification.json").toFile(),report);System.out.println(json.writeValueAsString(report));
    }
}
