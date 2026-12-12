package com.vjstb.ledscheme.service;

import static org.junit.jupiter.api.Assertions.*;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.vjstb.ledscheme.model.*;
import com.vjstb.ledscheme.model.FreeStructure.*;
import com.vjstb.ledscheme.store.WorkspaceStore;
import java.nio.file.*;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class ScreenBoundStructureTest {
    @TempDir Path dir;
    private static final ObjectMapper JSON=new ObjectMapper();
    private static Template symbol(){return new Template("support",1,"Support",List.of(new PhysicalPart("plate",600,400,60,0,0,0,null)),
            List.of(new Connector("top","Top","visual",Pose.of(0,60,0,15,20,30))));}
    private AppModel fixture(){
        AppModel m=new AppModel(new WorkspaceStore(dir.resolve("workspace.json").toFile()));m.selectProject(m.addProject("P"));m.selectScene(m.addScene("S"));
        CabinetType c=new CabinetType();c.setName("500");c.setWidthMm(500);c.setHeightMm(500);c.setDepthMm(100d);m.addCabinetType(c);
        StructureFrameType f=new StructureFrameType();f.setName("950");f.setHeightMm(950d);f.setWidthMm(500d);f.setDepthMm(50d);f.setKind(StructureFrameType.Kind.FRAME);m.addStructureFrameType(f);
        for(int k=0;k<2;k++){Screen s=m.addScreen("Screen "+k,c.getId(),3,8,0,0,ScreenMountType.STRUCTURE);
            m.updateScreenStructure(s,2000,4,2,2,1,500,.6,f.getId(),null,null,0,"",ScreenCurveType.FLAT,10000,false,500,2);
            s.setStructurePoseXMm(k*5000);}
        m.selectScreen(m.getCurrentScene().getScreens().getFirst());return m;
    }
    @Test void boundFrameMovesOnlyItsScreenAndCopiesRemapScreenReferences() throws Exception {
        AppModel m=fixture();var scene=m.getCurrentScene();Screen a=scene.getScreens().get(0),b=scene.getScreens().get(1);
        Pose local=Pose.of(700,300,-250,23,15,-9);Assembly aa=m.insertScreenSymbol(a,symbol(),local),bb=m.insertScreenSymbol(b,symbol(),Pose.IDENTITY);
        Assembly legacy=FreeStructureOps.add(Assembly.empty("Legacy"),symbol(),Pose.of(80,90,100,10,20,30));m.setFreeStructureAssembly(legacy);
        var oldB=FreeStructureGeometry.evaluate(bb,scene);var oldLegacy=FreeStructureGeometry.evaluate(legacy,scene);
        int undo=m.undoDepth();m.setStructureScreenPose(a,1400,-800,67,true,true);
        assertEquals(undo+1,m.undoDepth());assertEquals(oldB,FreeStructureGeometry.evaluate(bb,scene));assertEquals(oldLegacy,FreeStructureGeometry.evaluate(legacy,scene));
        var frame=FreeStructureGeometry.evaluate(aa,scene).connectors().getFirst().worldPose();
        assertTrue(FreeStructureOps.coincident(FreeStructureGeometry.screenFrame(a).compose(local).compose(symbol().connector("top").localPose()),frame));
        m.undo();assertEquals(0,a.getStructurePoseXMm());assertEquals(aa,scene.getFreeStructureAssemblies().getFirst());
        for(Scene copy:List.of(ProjectCopies.copyScene(scene,"Scene copy"),ProjectCopies.copy(m.getCurrentProject(),"Project copy").getScenes().getFirst())){
            assertNotEquals(a.getId(),copy.getScreens().getFirst().getId());assertEquals(copy.getScreens().getFirst().getId(),copy.getFreeStructureAssemblies().getFirst().screenId());
            assertEquals(local,copy.getFreeStructureAssemblies().getFirst().instances().getFirst().pose());assertNull(copy.getFreeStructureAssemblies().getLast().screenId());
        }
        m.flushPendingSave();AppModel reopened=new AppModel(new WorkspaceStore(dir.resolve("workspace.json").toFile()));
        var saved=reopened.getProjects().getFirst().getScenes().getFirst();assertEquals(JSON.valueToTree(scene),JSON.valueToTree(saved));
        m.deleteScreen(a);assertEquals(2,m.getCurrentScene().getFreeStructureAssemblies().size());m.undo();
        assertEquals(3,m.getCurrentScene().getFreeStructureAssemblies().size());assertEquals(a.getId(),m.getCurrentScene().getFreeStructureAssemblies().getFirst().screenId());
    }
    @Test void stageLayoutUsesExactScreenTransformAndMissingReferenceIsAnError(){
        AppModel m=fixture();Screen a=m.getCurrentScreen();a.setStructurePoseXMm(300);a.setStructurePoseYawDeg(25);a.setStructureScreenElevationMm(150);
        Assembly assembly=m.insertScreenSymbol(a,symbol(),Pose.of(200,20,50,10,15,20));StageVizLayout layout=new StageVizLayout();
        var from=PrerigLayouts.placement(a,m.typeOf(a),m.getWorkspace());var to=new StageVizPlacement(a.getId(),7000,500,9000,80);layout.getPlacements().add(to);
        Pose delta=Pose.of(to.getXMm(),to.getYMm(),to.getZMm(),to.getYawDeg(),0,0).compose(Pose.of(from.getXMm(),from.getYMm(),from.getZMm(),from.getYawDeg(),0,0).inverse());
        var original=FreeStructureGeometry.evaluate(assembly,m.getCurrentScene());var placed=FreeStructureGeometry.evaluate(assembly,m.getCurrentScene(),layout,m::typeOf,m.getWorkspace());
        assertTrue(FreeStructureOps.coincident(delta.compose(original.boxes().getFirst().centre()),placed.boxes().getFirst().centre()));
        layout.getPlacements().clear();assertThrows(IllegalArgumentException.class,()->FreeStructureGeometry.evaluate(assembly,m.getCurrentScene(),layout,m::typeOf,m.getWorkspace()));
    }
    @Test void materializationOnEditPreservesMissingHiddenAndCustomPartsWithOneUndo(){
        AppModel m=fixture();Screen s=m.getCurrentScreen();s.getStructureFrameCells().getFirst().setHidden(true);s.getStructureFrameCells().removeLast();
        s.getStructureFrameCells().get(1).setFrameTypeId("custom-stored-frame");
        var cells=JSON.valueToTree(s.getStructureFrameCells());var before=JSON.valueToTree(s);int depth=m.undoDepth();
        m.setStructureTowerPose(s,0,333,444,55,15,8,9,true,true);assertEquals(depth+1,m.undoDepth());assertTrue(s.isStructureManualLayout());assertEquals(cells,JSON.valueToTree(s.getStructureFrameCells()));
        var placements=JSON.valueToTree(s.getStructureTowerPlacements());m.updateScreenCurveLive(s,ScreenCurveType.CONCAVE,9000,true,true);
        assertEquals(placements,JSON.valueToTree(s.getStructureTowerPlacements()));assertEquals(cells,JSON.valueToTree(s.getStructureFrameCells()));
        m.undo();m.undo();assertEquals(before,JSON.valueToTree(s));
    }
    @Test void automaticProposalIsReadOnlyAndApplyIsOneManualTransactionKeepingSymbols(){
        AppModel m=fixture();Screen s=m.getCurrentScreen();Assembly a=m.insertScreenSymbol(s,symbol(),Pose.IDENTITY);
        var before=JSON.valueToTree(s);int depth=m.undoDepth();Screen proposed=m.previewAutomaticStructure(s,3,200);
        assertEquals(depth,m.undoDepth());assertEquals(before,JSON.valueToTree(s));assertTrue(proposed.isStructureManualLayout());assertEquals(3,proposed.getStructureTowerPlacements().size());
        m.arrangeStructureOnce(s,3,200);assertEquals(depth+1,m.undoDepth());assertEquals(JSON.valueToTree(proposed),JSON.valueToTree(s));assertEquals(a,m.getCurrentScene().getFreeStructureAssemblies().getFirst());
        m.setStructureTowerPose(s,0,100,200,30,40,5,6,true,true);var manual=JSON.valueToTree(s.getStructureTowerPlacements());
        m.updateScreenCurveLive(s,ScreenCurveType.CONCAVE,8000,true,true);assertEquals(manual,JSON.valueToTree(s.getStructureTowerPlacements()));
        m.undo();m.undo();m.undo();assertEquals(before,JSON.valueToTree(s));assertEquals(a,m.getCurrentScene().getFreeStructureAssemblies().getFirst());
    }
    @Test void legacyWallCannotLosePartsImplicitlyAndOldJsonRemainsUnbound() throws Exception {
        AppModel m=fixture();Screen s=m.getCurrentScreen();s.setStructureTowerGapMm(0);s.setStructureCurveType(ScreenCurveType.FLAT);
        var before=JSON.valueToTree(s);int depth=m.undoDepth();assertThrows(IllegalArgumentException.class,()->m.setStructureTowerPose(s,0,2,3,4,5,6,7,true,true));
        assertEquals(before,JSON.valueToTree(s));assertEquals(depth,m.undoDepth());m.arrangeStructureOnce(s,2,100);m.undo();assertEquals(before,JSON.valueToTree(s));
        var node=(com.fasterxml.jackson.databind.node.ObjectNode)JSON.valueToTree(Assembly.empty("Old"));node.remove("screenId");
        assertNull(JSON.treeToValue(node,Assembly.class).screenId());
    }
    @Test void firstCopyDeleteAndAddMaterializeWithoutRegeneratingEditedOldParts(){
        AppModel m=fixture();Screen s=m.getCurrentScreen();s.getStructureFrameCells().getFirst().setHidden(true);
        s.getStructureFrameCells().remove(2);s.getStructureFrameCells().get(1).setFrameTypeId("custom-stored-frame");
        var before=JSON.valueToTree(s);var cells=JSON.valueToTree(s.getStructureFrameCells());int depth=m.undoDepth();
        assertEquals(2,m.copyStructureTower(s,0));assertEquals(depth+1,m.undoDepth());assertTrue(s.isStructureManualLayout());
        assertEquals(cells,JSON.valueToTree(s.getStructureFrameCells().stream().filter(c->c.getTowerIndex()<4).toList()));
        m.undo();assertEquals(before,JSON.valueToTree(s));
        assertEquals(1,m.removeStructureTowers(s,List.of(1)));assertEquals(depth+1,m.undoDepth());assertEquals(1,s.getStructureTowerPlacements().size());
        m.undo();assertEquals(before,JSON.valueToTree(s));
        assertTrue(m.removeStructureTower(s,1));assertEquals(depth+1,m.undoDepth());m.undo();assertEquals(before,JSON.valueToTree(s));
        assertEquals(2,m.addStructureTowerFlush(s,1,StructureLayoutMath.Side.RIGHT,false));assertEquals(depth+1,m.undoDepth());
        assertEquals(cells,JSON.valueToTree(s.getStructureFrameCells().stream().filter(c->c.getTowerIndex()<4).toList()));
        assertTrue(s.getStructureFrameCells().stream().anyMatch(c->c.getTowerIndex()>=4));m.undo();assertEquals(before,JSON.valueToTree(s));
    }
}
