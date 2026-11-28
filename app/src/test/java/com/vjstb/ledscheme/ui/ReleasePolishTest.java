package com.vjstb.ledscheme.ui;

import com.vjstb.ledscheme.model.*;
import com.vjstb.ledscheme.service.AppModel;
import com.vjstb.ledscheme.store.WorkspaceStore;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import static org.junit.jupiter.api.Assertions.*;

/** Release regressions: pixel fitting must not silently truncate, batch placement must be
 * undoable and idempotent, and a projection surface must keep its identity on the diagram. */
class ReleasePolishTest {
    @Test void pixelDimensionsRoundUpAndRejectImpossibleGrid() {
        assertEquals(15, NewScreenDialog.cabinetsForPixels(1920,128));
        assertEquals(16, NewScreenDialog.cabinetsForPixels(1921,128));
        assertEquals(1, NewScreenDialog.cabinetsForPixels(1,128));
        assertThrows(IllegalArgumentException.class,()->NewScreenDialog.cabinetsForPixels(25700,128));
        assertThrows(IllegalArgumentException.class,()->NewScreenDialog.cabinetsForPixels(1920,0));
    }

    private AppModel model(Path dir) {
        var m = new AppModel(new WorkspaceStore(dir.resolve("workspace.json").toFile()));
        m.selectProject(m.addProject("P")); m.selectScene(m.addScene("S"));
        return m;
    }

    @Test void addAllAddsOnlyMissingScreensAndUndoesAsOneAction(@TempDir Path dir) {
        var m=model(dir); var type=new CabinetType(); type.setWidthMm(500);type.setHeightMm(500);
        m.addCabinetType(type);
        var a=m.addScreen("A",type.getId(),2,3,0,0);m.addScreen("B",type.getId(),2,3,2000,0);
        var prior=m.addSchemaNode(SchemaMode.SIGNAL,SchemaNodeType.SCREEN,"A",50,50,a.getId());
        int undo=m.undoDepth();
        assertEquals(1,m.addAllScreenNodes(SchemaMode.SIGNAL,50,50,600));
        assertEquals(undo+1,m.undoDepth());
        assertEquals(0,m.addAllScreenNodes(SchemaMode.SIGNAL,50,50,600));
        assertEquals(undo+1,m.undoDepth());
        var added=m.getCurrentScene().getSchemaNodes().stream().filter(n->!n.getId().equals(prior.getId())).findFirst().orElseThrow();
        assertFalse(new java.awt.geom.Rectangle2D.Double(prior.getX(),prior.getY(),prior.getWidth(),prior.getHeight())
                .intersects(added.getX(),added.getY(),added.getWidth(),added.getHeight()));
        m.undo();assertEquals(1,m.getCurrentScene().getSchemaNodes().size());
    }

    @Test void surfaceRenameAndDeletionKeepDiagramReferencesConsistent(@TempDir Path dir) {
        var m=model(dir);var surface=m.addProjectionSurface("Surface");
        var node=m.addSchemaNode(SchemaMode.SIGNAL,SchemaNodeType.SCREEN,surface.getName(),0,0,surface.getId());
        assertNotNull(m.screenOrSurfaceById(m.getCurrentScene(),node.getScreenRefId()));
        m.renameProjectionSurface(surface,"Renamed");assertEquals("Renamed",node.getLabel());
        m.deleteProjectionSurface(surface);assertTrue(m.getCurrentScene().getSchemaNodes().isEmpty());
        m.undo();assertEquals(1,m.getCurrentScene().getSchemaNodes().size());
        assertNotNull(m.screenOrSurfaceById(m.getCurrentScene(),node.getScreenRefId()));
    }

    @Test void projectorCategoryWorksInBothExistingLanguages() {
        var p=new EquipmentPreset(SchemaMode.SIGNAL,SchemaNodeType.CUSTOM,"Projector","");
        for (String name : new String[]{"PROJECTORS"," Проекторы "}) {
            p.setCustomCategoryLabel(name);assertTrue(com.vjstb.ledscheme.ui.stage.SurfaceInspectorPanel.isProjectorPreset(p));
        }
    }
}
