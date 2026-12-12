package com.vjstb.ledscheme.service;

import static org.junit.jupiter.api.Assertions.*;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.vjstb.ledscheme.model.*;
import com.vjstb.ledscheme.model.FreeStructure.*;
import com.vjstb.ledscheme.store.WorkspaceStore;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

class FreeStructureTest {
    private static final ObjectMapper JSON=new ObjectMapper().disable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES);
    @TempDir Path dir;
    private static PhysicalPart part(String name,double w,double d,double h,double x,double front,double bottom) {
        return new PhysicalPart(name,w,d,h,x,front,bottom,null);
    }
    private static Connector joint(String id,Pose p) { return new Connector(id,id,"fixture/flange",p); }
    private static Template plate() { return new Template("fixture-plate",1,"Plate",List.of(part("Plate",800,600,50,0,0,0)),
            List.of(joint("plate-top",Pose.of(120,50,-60,30,-10,20)))); }
    private static Template truss() { return new Template("fixture-truss",1,"Truss",List.of(
            part("Chord A",30,30,2000,-140,-140,0),part("Chord B",30,30,2000,140,-140,0),
            part("Chord C",30,30,2000,-140,140,0),part("Chord D",30,30,2000,140,140,0),
            part("End",310,310,30,0,0,1970)),List.of(
            joint("truss-bottom",Pose.of(-25,0,30,-20,15,90)),joint("truss-top",Pose.of(0,2000,0,70,30,-15)))); }
    private static Template support() { return new Template("fixture-flat",1,"Flat support",List.of(
            part("Flat",30,250,1800,0,0,40),part("Foot",400,400,40,0,0,0)),
            List.of(joint("support-side",Pose.of(20,900,60,10,-35,25)))); }
    private static Assembly mixed() {
        Assembly a=Assembly.empty("Flat support + truss on plate");
        a=FreeStructureOps.add(a,plate(),Pose.of(350,-20,700,37,18,-23));
        a=FreeStructureOps.add(a,truss(),Pose.IDENTITY);
        a=FreeStructureOps.add(a,support(),Pose.of(-300,0,800,0,0,0));
        a=FreeStructureOps.connect(a,a.instances().get(0).id(),"plate-top",a.instances().get(1).id(),"truss-bottom");
        return FreeStructureOps.connect(a,a.instances().get(1).id(),"truss-top",a.instances().get(2).id(),"support-side");
    }
    private AppModel model() {
        AppModel model=new AppModel(new WorkspaceStore(dir.resolve("workspace.json").toFile()));
        model.selectProject(model.addProject("Fixture")); model.selectScene(model.addScene("Scene")); return model;
    }
    private static void aligned(Assembly a) {
        FreeStructureOps.validate(a);
        for(Joint j:a.joints()) {
            Pose x=FreeStructureOps.worldConnector(a.instance(j.aInstanceId()),j.aConnectorId());
            Pose y=FreeStructureOps.worldConnector(a.instance(j.bInstanceId()),j.bConnectorId());
            assertEquals(x.x(),y.x(),1e-6); assertEquals(x.y(),y.y(),1e-6); assertEquals(x.z(),y.z(),1e-6);
            assertTrue(FreeStructureOps.coincident(x,y));
        }
    }

    @ParameterizedTest @CsvSource({"37,18,-23","-125,90,45","80,-90,-70","15,89.99999,32"})
    void fullOrientationMatchesExistingConventionAndInverse(double yaw,double pitch,double roll) {
        Pose p=Pose.of(100,300,-40,yaw,pitch,roll);
        double[] expected=new StructureOrient.TowerPose(100,300,-40,yaw,pitch,roll).toWorld(10,20,30);
        Vec actual=p.point(10,20,30);
        assertArrayEquals(expected,new double[]{actual.x(),actual.y(),actual.z()},1e-9);
        assertTrue(FreeStructureOps.coincident(Pose.IDENTITY,p.compose(p.inverse())));
    }
    @Test void mixedPartsAlignFramesAndExposeUnchangedGeometry() throws Exception {
        Assembly a=mixed(); aligned(a);
        var before=JSON.valueToTree(a);
        var geometry=FreeStructureGeometry.evaluate(a);
        assertEquals(8,geometry.boxes().size()); assertEquals(4,geometry.connectors().size());
        assertTrue(geometry.boxes().stream().allMatch(b->b.weightKg()==null));
        assertNotNull(geometry.bounds()); assertEquals(before,JSON.valueToTree(a));
        var plateBox=geometry.boxes().get(0);
        Vec expected=a.instances().get(0).pose().point(0,25,0);
        assertEquals(expected.x(),plateBox.centre().x(),1e-8);
        assertEquals(expected.y(),plateBox.centre().y(),1e-8);
        assertEquals(expected.z(),plateBox.centre().z(),1e-8);
        assertEquals(8,plateBox.corners().size());
        String out=System.getProperty("ave31.artifacts");
        if(out!=null){Files.createDirectories(Path.of(out)); JSON.writerWithDefaultPrettyPrinter().writeValue(Path.of(out,"mixed-assembly.json").toFile(),a);
            JSON.writerWithDefaultPrettyPrinter().writeValue(Path.of(out,"mixed-geometry.json").toFile(),geometry);}
    }
    @Test void movingConnectedComponentRetainsAllFramesAndSeparateParts() {
        Assembly a=FreeStructureOps.add(mixed(),plate(),Pose.of(8000,0,0,0,0,0));
        Instance separate=a.instances().get(3);
        String moved=a.instances().get(1).id(); Pose pose=Pose.of(10,20,30,80,40,10);
        Assembly after=FreeStructureOps.move(a,moved,pose); aligned(after);
        assertTrue(FreeStructureOps.coincident(pose,after.instance(moved).pose()));
        assertEquals(separate,after.instance(separate.id()));
        Assembly detached=FreeStructureOps.disconnect(after,after.joints().get(0).id());
        assertEquals(after.instances(),detached.instances()); assertEquals(1,detached.joints().size());
        assertTrue(FreeStructureOps.remove(after,moved).joints().isEmpty(),"removal prunes both incident links");
    }
    @Test void snapshotsAreDeepFrozenAndLibraryRevisionCannotChangeAnAssembly() throws Exception {
        AppModel model=model(); Template t=plate(); model.saveFreeStructureTemplate(t);
        Assembly a=FreeStructureOps.add(Assembly.empty("Frozen"),t,Pose.IDENTITY); model.setFreeStructureAssembly(a);
        String frozen=JSON.writeValueAsString(a); String hash=a.instances().get(0).snapshotSha256();
        t.parts().get(0).setWidthMm(99999); assertEquals(800,t.parts().get(0).getWidthMm());
        List<PhysicalPart> edited=t.parts(); edited.get(0).setWidthMm(1234);
        Template next=new Template(t.templateId(),2,"Plate edited",edited,t.connectors()); model.saveFreeStructureTemplate(next);
        assertNotEquals(hash,next.sha256()); assertEquals(frozen,JSON.writeValueAsString(a));
        assertThrows(IllegalArgumentException.class,()->model.saveFreeStructureTemplate(next),"stale revision must not replace current library");
        AppModel reopened=new AppModel(new WorkspaceStore(dir.resolve("workspace.json").toFile()));
        assertEquals(2,reopened.getFreeStructureTemplates().get(0).revision());
        model.deleteFreeStructureTemplate(t.templateId());
        reopened=new AppModel(new WorkspaceStore(dir.resolve("workspace.json").toFile()));
        assertTrue(reopened.getFreeStructureTemplates().isEmpty());
        Assembly loaded=reopened.getProjects().get(0).getScenes().get(0).getFreeStructureAssemblies().get(0);
        assertEquals(frozen,JSON.writeValueAsString(loaded)); assertEquals(800,FreeStructureGeometry.evaluate(loaded).boxes().get(0).widthMm());
    }
    @Test void saveReopenCopyAndUndoUseRealModelWithoutAScreen() throws Exception {
        AppModel model=model(); Assembly a=mixed(); model.setFreeStructureAssembly(a);
        int depth=model.undoDepth();
        Assembly moved=FreeStructureOps.move(a,a.instances().get(0).id(),Pose.of(-300,400,10,60,0,0));
        model.setFreeStructureAssembly(moved); assertEquals(depth+1,model.undoDepth()); model.undo();
        assertEquals(JSON.valueToTree(a),JSON.valueToTree(model.getCurrentScene().getFreeStructureAssemblies().get(0)));
        model.setFreeStructureAssembly(moved);
        AppModel reopened=new AppModel(new WorkspaceStore(dir.resolve("workspace.json").toFile()));
        var project=reopened.getProjects().get(0); var scene=project.getScenes().get(0);
        reopened.selectProject(project); reopened.selectScene(scene);
        Assembly loaded=scene.getFreeStructureAssemblies().get(0); aligned(loaded);
        assertEquals(JSON.valueToTree(moved),JSON.valueToTree(loaded));
        Assembly copied=FreeStructureOps.copy(loaded,"Copy"); reopened.setFreeStructureAssembly(copied);
        assertEquals(2,scene.getFreeStructureAssemblies().size());
        assertNotEquals(loaded.id(),copied.id()); assertNotEquals(loaded.instances().get(0).id(),copied.instances().get(0).id());
        assertEquals(loaded.instances().get(0).snapshotSha256(),copied.instances().get(0).snapshotSha256()); aligned(copied);
        reopened.undo(); assertEquals(1,scene.getFreeStructureAssemblies().size());
        reopened.deleteFreeStructureAssembly(loaded.id()); assertTrue(scene.getFreeStructureAssemblies().isEmpty());
        reopened.undo(); assertEquals(JSON.valueToTree(loaded),JSON.valueToTree(scene.getFreeStructureAssemblies().get(0)));
        Assembly duplicate=FreeStructureOps.duplicateInstance(loaded,loaded.instances().get(1).id(),Pose.IDENTITY);
        assertEquals(4,duplicate.instances().size()); assertEquals(loaded.joints(),duplicate.joints());
    }
    @Test void projectAndSceneCopyRemapOwnedIdsOnly() {
        AppModel model=model(); Assembly a=mixed(); model.setFreeStructureAssembly(a);
        Project copy=ProjectCopies.copy(model.getCurrentProject(),"Copy");
        Scene copyScene=ProjectCopies.copyScene(model.getCurrentScene(),"Scene copy");
        for(Scene scene:List.of(copy.getScenes().get(0),copyScene)) {
            Assembly b=scene.getFreeStructureAssemblies().get(0); aligned(b);
            assertNotEquals(a.id(),b.id()); assertNotEquals(a.instances().get(0).id(),b.instances().get(0).id());
            for(int i=0;i<a.instances().size();i++) {
                assertEquals(a.instances().get(i).snapshotSha256(),b.instances().get(i).snapshotSha256());
                assertEquals(JSON.valueToTree(a.instances().get(i).templateSnapshot()),JSON.valueToTree(b.instances().get(i).templateSnapshot()));
            }
        }
    }
    @Test void closedLoopsRequireCoincidentFramesAndNoImplicitRepositioning() {
        Template template=new Template("loop-part",1,"Loop fixture",plate().parts(),List.of(
                joint("one",Pose.IDENTITY),joint("two",Pose.of(100,0,0,0,0,0)),joint("bad",Pose.of(200,0,0,0,0,0))));
        Assembly a=FreeStructureOps.add(FreeStructureOps.add(Assembly.empty("Loop"),template,Pose.IDENTITY),template,Pose.IDENTITY);
        String x=a.instances().get(0).id(),y=a.instances().get(1).id();
        Assembly connected=FreeStructureOps.connect(a,x,"one",y,"one");
        assertThrows(IllegalArgumentException.class,()->FreeStructureOps.connect(connected,x,"two",y,"bad"));
        Assembly loop=FreeStructureOps.connect(connected,x,"two",y,"two");
        assertEquals(2,loop.joints().size()); assertEquals(connected.instances(),loop.instances());
        aligned(FreeStructureOps.move(loop,x,Pose.of(30,40,50,12,23,34)));
    }
    @Test void invalidGeometryReferencesOccupancyAndGroupsRejectWithoutPartialChanges() throws Exception {
        AppModel model=model(); Assembly a=mixed(); model.setFreeStructureAssembly(a); int depth=model.undoDepth();
        String saved=Files.readString(dir.resolve("workspace.json"));
        String x=a.instances().get(0).id(), y=a.instances().get(2).id();
        assertThrows(IllegalArgumentException.class,()->FreeStructureOps.connect(a,x,"plate-top",y,"support-side"));
        assertThrows(IllegalArgumentException.class,()->FreeStructureOps.connect(a,x,"missing",y,"support-side"));
        var bad=new Assembly(1,a.id(),a.name(),a.instances(),List.of(new Joint("broken",x,"plate-top","missing","x")));
        assertThrows(IllegalArgumentException.class,()->model.setFreeStructureAssembly(bad));
        assertEquals(depth,model.undoDepth()); assertEquals(saved,Files.readString(dir.resolve("workspace.json")));
        var p=part("Invalid",0,10,10,0,0,0);
        assertThrows(IllegalArgumentException.class,()->new Template("bad",1,"Bad",List.of(p),List.of()));
        assertThrows(IllegalArgumentException.class,()->new Pose(0,0,0,0,0,0,0));
        assertThrows(IllegalArgumentException.class,()->Pose.of(Double.NaN,0,0,0,0,0));
        assertThrows(IllegalArgumentException.class,()->new Instance("bad",plate(),"wrong-hash",Pose.IDENTITY));
        Template alien=new Template("alien",1,"Alien",plate().parts(),List.of(new Connector("joint","Joint","different",Pose.IDENTITY)));
        Assembly loose=FreeStructureOps.add(FreeStructureOps.add(Assembly.empty("Groups"),plate(),Pose.IDENTITY),alien,Pose.IDENTITY);
        assertThrows(IllegalArgumentException.class,()->FreeStructureOps.connect(loose,loose.instances().get(0).id(),"plate-top",loose.instances().get(1).id(),"joint"));
    }
    @Test void malformedOrFutureProjectDataFailsExplicitlyAndPreservesFile() throws Exception {
        AppModel model=model(); model.setFreeStructureAssembly(mixed()); Path file=dir.resolve("workspace.json");
        var tree=JSON.readTree(file.toFile()); var assembly=(com.fasterxml.jackson.databind.node.ObjectNode)tree.path("projects").get(0).path("scenes").get(0).path("freeStructureAssemblies").get(0);
        assembly.put("formatVersion",2); JSON.writeValue(file.toFile(),tree); byte[] before=Files.readAllBytes(file);
        assertThrows(IllegalArgumentException.class,()->new WorkspaceStore(file.toFile()).load()); assertArrayEquals(before,Files.readAllBytes(file));
        assembly.put("formatVersion",1);
        ((com.fasterxml.jackson.databind.node.ObjectNode)assembly.path("instances").get(0)).put("snapshotSha256","bad");
        JSON.writeValue(file.toFile(),tree); before=Files.readAllBytes(file);
        assertThrows(IllegalArgumentException.class,()->new WorkspaceStore(file.toFile()).load()); assertArrayEquals(before,Files.readAllBytes(file));
    }
    @Test void legacyProjectAndAutomaticStructureStaySeparateAndUndoable() throws Exception {
        // Minimal historical JSON has no new fields; loading must not populate templates or assemblies.
        Path legacy=dir.resolve("legacy.json"); Files.writeString(legacy,"{\"projects\":[{\"id\":\"p\",\"name\":\"old\",\"scenes\":[{\"id\":\"s\",\"name\":\"old\",\"screens\":[]}]}]}");
        var old=new WorkspaceStore(legacy.toFile()).load(); assertTrue(old.getProjects().get(0).getScenes().get(0).getFreeStructureAssemblies().isEmpty());
        AppModel model=model(); var type=new CabinetType(); type.setName("Existing cabinet");type.setWidthMm(500);type.setHeightMm(500);
        type.setResolutionWidth(128);type.setResolutionHeight(128);type.setWeightKg(10);
        type=model.addCabinetType(type);
        Screen screen=model.addScreen("Legacy auto",type.getId(),3,8,0,0,ScreenMountType.STRUCTURE); model.selectScreen(screen);
        model.updateScreenStructure(screen,1500,2,3,2,1,500,0.6,null,null,null,0,null,ScreenCurveType.FLAT,10000,false,600,2);
        var before=JSON.valueToTree(screen); var calc=StructureCalc.compute(screen,type,model.getWorkspace());
        Assembly a=mixed(); model.setFreeStructureAssembly(a); assertEquals(before,JSON.valueToTree(screen));
        assertEquals(calc,StructureCalc.compute(screen,type,model.getWorkspace()));
        model.updateScreenStructure(screen,1800,3,3,2,1,500,0.6,null,null,null,0,null,ScreenCurveType.FLAT,10000,false,700,3);
        assertEquals(a,model.getCurrentScene().getFreeStructureAssemblies().get(0)); model.undo();
        assertEquals(before,JSON.valueToTree(screen)); assertEquals(calc,StructureCalc.compute(screen,type,model.getWorkspace()));
        assertEquals(a,model.getCurrentScene().getFreeStructureAssemblies().get(0));
        AppModel reopened=new AppModel(new WorkspaceStore(dir.resolve("workspace.json").toFile()));
        assertEquals(before,JSON.valueToTree(reopened.getProjects().get(0).getScenes().get(0).getScreens().get(0)));
    }
}
