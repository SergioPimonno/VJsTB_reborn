package com.vjstb.ledscheme;

import com.vjstb.ledscheme.model.*;
import com.vjstb.ledscheme.service.AppModel;
import com.vjstb.ledscheme.store.WorkspaceStore;
import java.nio.file.Path;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.io.TempDir;
import static org.junit.jupiter.api.Assertions.*;

class UndoRedoRegressionTest {
    @TempDir Path dir;
    AppModel model;Screen a,b;
    @BeforeEach void fixture(){
        model=new AppModel(new WorkspaceStore(dir.resolve("workspace.json").toFile()));
        var type=new CabinetType();type.setName("500");model.addCabinetType(type);
        model.selectProject(model.addProject("P"));model.selectScene(model.addScene("S"));
        a=model.addScreen("A",type.getId(),1,1,0,0);b=model.addScreen("B",type.getId(),1,1,5000,0);
    }
    @AfterEach void close(){model.flushPendingSave();}
    @Test void multiUndoThenRedoUsesOriginalScreensDespiteSelectionChanges(){
        model.selectScreen(a);model.updateCabinetOffset(a.getCabinets().getFirst(),100,0);
        model.selectScreen(b);model.updateCabinetOffset(b.getCabinets().getFirst(),200,0);
        model.undo(2);model.selectScreen(a);model.redo();
        assertEquals(100,a.getCabinets().getFirst().getOffsetXMm());assertEquals(0,b.getCabinets().getFirst().getOffsetXMm());
        model.redo();assertEquals(200,b.getCabinets().getFirst().getOffsetXMm());
        model.undo(2);assertEquals(0,a.getCabinets().getFirst().getOffsetXMm());assertEquals(0,b.getCabinets().getFirst().getOffsetXMm());
    }
    @Test void redoOfStructuralDeleteAndEditKeepsRemainingScreenIntact(){
        model.selectScreen(a);model.updateCabinetOffset(a.getCabinets().getFirst(),100,0);
        model.selectScreen(b);model.deleteScreen(a);model.undo(2);
        assertTrue(model.getCurrentScene().getScreens().contains(a));assertEquals(0,a.getCabinets().getFirst().getOffsetXMm());
        model.redo();assertEquals(100,a.getCabinets().getFirst().getOffsetXMm());
        model.redo();assertFalse(model.getCurrentScene().getScreens().contains(a));assertEquals(0,b.getCabinets().getFirst().getOffsetXMm());
        model.undo();assertTrue(model.getCurrentScene().getScreens().contains(a));assertEquals(100,a.getCabinets().getFirst().getOffsetXMm());
    }
    @Test void newEditAndSceneSwitchInvalidateRedo(){
        model.selectScreen(a);model.updateCabinetOffset(a.getCabinets().getFirst(),100,0);model.undo();assertTrue(model.canRedo());
        model.updateCabinetOffset(a.getCabinets().getFirst(),300,0);assertFalse(model.canRedo());
        model.undo();assertTrue(model.canRedo());model.selectScene(model.addScene("Other"));assertFalse(model.canRedo());
    }
}
