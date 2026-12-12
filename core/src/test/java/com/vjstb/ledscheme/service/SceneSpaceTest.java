package com.vjstb.ledscheme.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.vjstb.ledscheme.model.*;
import com.vjstb.ledscheme.store.WorkspaceStore;
import java.nio.file.Path;
import java.util.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import static org.junit.jupiter.api.Assertions.*;

/** Regression: moving a screen in the textured preview used to leave Setup at its old position.
 * Tests cover the common command, legacy migration, attachments, variant isolation and persistence. */
class SceneSpaceTest {
    @TempDir Path dir;
    private AppModel model() {
        var m = new AppModel(new WorkspaceStore(dir.resolve("workspace.json").toFile()));
        var t = new CabinetType(); t.setName("500mm"); t.setWidthMm(500); t.setHeightMm(500);
        m.addCabinetType(t); m.selectProject(m.addProject("P")); m.selectScene(m.addScene("S"));
        m.selectScreen(m.addScreen("Wall", t.getId(), 3, 4, 0, 0));
        return m;
    }
    private StageVizPlacement pose(AppModel m, Screen s) { return PrerigLayouts.placement(s, m.typeOf(s), m.getWorkspace()); }
    private void assertPose(StageVizPlacement a, StageVizPlacement b) {
        assertTrue(SceneSpace.samePose(a,b), () -> "Expected " + a.getXMm()+","+a.getYMm()+","+a.getZMm()+","+a.getYawDeg()
                + " got " + b.getXMm()+","+b.getYMm()+","+b.getZMm()+","+b.getYawDeg());
    }
    @Test void bothEditorsCommitToTheSameSpaceAndUndoOncePerGesture() {
        var m=model(); var screen=m.getCurrentScreen(); var layout=m.ensureSceneSpace();
        var initial=pose(m,screen); int depth=m.undoDepth();
        var fromSetup=new StageVizPlacement(screen.getId(),3200,850,-1200,35);
        m.movePrerigScreens(Map.of(screen.getId(),fromSetup));
        assertPose(fromSetup,layout.placementFor(screen.getId())); assertPose(fromSetup,pose(m,screen));
        assertEquals(depth+1,m.undoDepth());
        var fromPreview=new StageVizPlacement(screen.getId(),-2800,1700,2900,-70);
        m.stageVizBeforeEdit("Preview drag"); m.stageVizPlacementsEdited(layout,Map.of(screen.getId(),fromPreview));
        assertPose(fromPreview,pose(m,screen)); assertEquals(depth+2,m.undoDepth());
        m.undo(); assertPose(fromSetup,pose(m,screen)); assertPose(fromSetup,layout.placementFor(screen.getId()));
        m.undo(); assertPose(initial,pose(m,screen)); assertPose(initial,layout.placementFor(screen.getId()));
    }
    @Test void legacyDivergenceIsPreservedOnceAndBothVariantsRemainEditable() throws Exception {
        var m=model(); var s=m.getCurrentScreen(); var original=pose(m,s);
        var old=m.addStageVizLayout("Old preview");
        old.getPlacements().add(new StageVizPlacement(s.getId(),9500,800,-700,30));
        var preview=old.placementFor(s.getId()).copy(); var setup=m.ensureSceneSpace();
        assertNotSame(old,setup); assertEquals(2,m.stageVizLayouts().size()); assertPose(original,setup.placementFor(s.getId()));
        assertPose(preview,old.placementFor(s.getId())); assertSame(setup,m.ensureSceneSpace());
        m.selectStageVizLayout(old); assertPose(preview,pose(m,s));
        var moved=preview.copy(); moved.setXMm(12000); m.movePrerigScreens(Map.of(s.getId(),moved));
        assertPose(moved,old.placementFor(s.getId())); assertPose(original,setup.placementFor(s.getId()));
        m.selectStageVizLayout(setup); assertPose(original,pose(m,s));
        m.undo(); // Undo restores the variant where the edit happened, together with the old pose.
        assertSame(old,m.activeStageVizLayout()); assertPose(preview,pose(m,s));
        var mapper=new ObjectMapper(); var restored=mapper.readValue(mapper.writeValueAsString(m.getCurrentScene()),Scene.class);
        assertEquals(old.getId(),restored.getActiveStageVizLayoutId()); assertEquals(2,restored.getStageVizLayouts().size());
        assertEquals(old.getAttachments(),SceneSpace.active(restored).getAttachments());
    }
    @Test void matchingLegacyLayoutIsReusedAndTheConversionDoesNotCreateUndo() {
        var m=model(); var s=m.getCurrentScreen(); var old=m.addStageVizLayout("Same");
        old.getPlacements().add(pose(m,s)); int depth=m.undoDepth();
        assertSame(old,m.ensureSceneSpace()); assertEquals(1,m.stageVizLayouts().size()); assertEquals(depth,m.undoDepth());
    }
    @Test void previewMovingReferenceAlsoMovesAndRotatesAttachedScreensAndUndoRestoresTheSeam() {
        var m=model(); var a=m.getCurrentScreen();
        var b=m.addScreen("Follower",a.getCabinetTypeId(),3,4,0,0);
        m.ensureSceneSpace(); m.attachStructureScreen(b,a,true,90,true);
        var layout=m.activeStageVizLayout(); var before=pose(m,b); var aBefore=pose(m,a);
        var moved=new StageVizPlacement(a.getId(),6000,1300,-3000,45);
        m.moveSceneScreens(layout,Map.of(a.getId(),moved));
        assertPose(moved,pose(m,a)); assertEquals(a.getId(),b.getStructureAttachRefId());
        assertFalse(SceneSpace.samePose(before,pose(m,b))); assertPose(pose(m,b),layout.placementFor(b.getId()));
        var preview=m.previewScreenAttachment(b,a,true,90,true);
        assertEquals(preview.anchorX(),b.getStructurePoseXMm(),1e-8); assertEquals(preview.anchorZ(),b.getStructurePoseZMm(),1e-8);
        assertEquals(a.getStructureScreenElevationMm(),b.getStructureScreenElevationMm(),1e-8);
        m.undo(); assertPose(before,pose(m,b)); assertPose(aBefore,pose(m,a));
    }
    @Test void movingOnlyTheFollowerDetachesOnlyInThatVariantAndUndoRestoresItsConnection() {
        var m=model(); var a=m.getCurrentScreen(); var b=m.addScreen("B",a.getCabinetTypeId(),3,4,0,0);
        m.ensureSceneSpace(); m.attachStructureScreen(b,a,true,120,true);
        var first=m.activeStageVizLayout(); var second=m.duplicateStageVizLayout(first); m.selectStageVizLayout(second);
        var moved=pose(m,b); moved.setXMm(moved.getXMm()+1000); m.moveSceneScreens(second,Map.of(b.getId(),moved));
        assertNull(b.getStructureAttachRefId()); m.selectStageVizLayout(first); assertEquals(a.getId(),b.getStructureAttachRefId());
        m.selectStageVizLayout(second); assertNull(b.getStructureAttachRefId()); m.undo(); assertEquals(a.getId(),b.getStructureAttachRefId());
    }
    @Test void floorAndHiddenCabinetOriginsRoundTripInBothDirections() {
        var m=model(); var s=m.getCurrentScreen(); s.setMountType(ScreenMountType.FLOOR);
        for(var c:s.getCabinets())if(c.getRowIndex()==0||c.getColIndex()==0)c.setHidden(true);
        var layout=m.ensureSceneSpace(); var target=new StageVizPlacement(s.getId(),2300,600,4900,123);
        m.moveSceneScreens(layout,Map.of(s.getId(),target)); assertPose(target,pose(m,s));
        target=new StageVizPlacement(s.getId(),-950,210,-2000,-45);
        m.movePrerigScreens(Map.of(s.getId(),target)); assertPose(target,layout.placementFor(s.getId())); assertPose(target,pose(m,s));
    }
    @Test void reopenedProjectRetainsActiveVariantPoseAndConnections() {
        var m=model(); var s=m.getCurrentScreen(); var layout=m.ensureSceneSpace();
        var target=new StageVizPlacement(s.getId(),4400,750,9200,60); m.moveSceneScreens(layout,Map.of(s.getId(),target));
        m.flushPendingSave();
        var reopened=new AppModel(new WorkspaceStore(dir.resolve("workspace.json").toFile()));
        var project=reopened.getWorkspace().getProjects().getFirst(); reopened.selectProject(project); reopened.selectScene(project.getScenes().getFirst());
        var screen=reopened.getCurrentScene().getScreens().getFirst();
        assertEquals(layout.getId(),reopened.ensureSceneSpace().getId()); assertPose(target,pose(reopened,screen));
    }
    @Test void invalidPlacementBatchLeavesEveryScreenAndUndoUnchanged() {
        var m=model(); var s=m.getCurrentScreen(); var layout=m.ensureSceneSpace(); var before=pose(m,s); int depth=m.undoDepth();
        var edits=new LinkedHashMap<String,StageVizPlacement>(); edits.put(s.getId(),new StageVizPlacement(s.getId(),900,0,0,0));
        edits.put("absent",new StageVizPlacement("absent",0,Double.NaN,0,0));
        assertThrows(IllegalArgumentException.class,()->m.moveSceneScreens(layout,edits));
        assertPose(before,pose(m,s)); assertPose(before,layout.placementFor(s.getId())); assertEquals(depth,m.undoDepth());
    }
    @Test void geometryIsSharedAcrossViewsAndMovementButChangesAfterCabinetEdits() {
        var m=model(); var s=m.getCurrentScreen(); var layout=m.ensureSceneSpace();
        var first=m.sceneGeometry(s); assertSame(first,m.sceneGeometry(s));
        m.moveSceneScreens(layout,Map.of(s.getId(),new StageVizPlacement(s.getId(),8000,2000,-3000,75)));
        assertSame(first,m.sceneGeometry(s));
        s.getCabinets().getFirst().setHidden(true);
        var changed=m.sceneGeometry(s); assertNotSame(first,changed); assertEquals(first.boxes().size()-1,changed.boxes().size());
        m.typeOf(s).setWidthMm(600); assertNotSame(changed,m.sceneGeometry(s));
    }
}
