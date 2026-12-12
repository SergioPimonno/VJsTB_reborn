package com.vjstb.ledscheme.ui;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.vjstb.ledscheme.model.*;
import com.vjstb.ledscheme.service.*;
import com.vjstb.ledscheme.store.WorkspaceStore;
import com.vjstb.ledscheme.settings.*;
import java.awt.*;
import java.nio.file.*;
import javax.swing.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.io.TempDir;
import static org.junit.jupiter.api.Assertions.*;

class LegacyStructureScopeTest {
    @Test void workingMenusAndControlsHaveNoNewEditorEntrances(@TempDir Path dir) throws Exception {
        SwingUtilities.invokeAndWait(()->{
            AppModel model=new AppModel(new WorkspaceStore(dir.resolve("workspace.json").toFile()));
            SettingsManager settings=new SettingsManager(new SettingsStore(dir.resolve("settings.json").toFile()));
            MainMenuBar menu=new MainMenuBar(null,model,settings,()->{});
            assertNull(find(menu,"freeStructureLibrary"));assertNull(find(menu,"freeStructureEditor"));
            Structure3DControlsPanel controls=new Structure3DControlsPanel(model);
            assertNull(find(controls,"structureFreeEditor"));model.flushPendingSave();
        });
    }
    @Test void legacyManualSwitchAndSelectionArePreservedWithoutEditingOnOpen(@TempDir Path dir) throws Exception {
        SwingUtilities.invokeAndWait(()->{
            AppModel model=new AppModel(new WorkspaceStore(dir.resolve("workspace.json").toFile()));
            StructureStandalone.seed(model);var screen=model.getCurrentScreen();
            var before=new ObjectMapper().valueToTree(model.getCurrentScene());int depth=model.undoDepth();
            Structure3DPanel view=new Structure3DPanel(model,false);view.setLegacyWorkflow(true);
            StructureLayoutPanel layout=new StructureLayoutPanel(model,view,true);layout.syncFromModel();
            assertEquals(before,new ObjectMapper().valueToTree(model.getCurrentScene()));assertEquals(depth,model.undoDepth());
            JCheckBox manual=(JCheckBox)find(layout,"layoutManual");assertNotNull(manual);assertFalse(manual.isSelected());
            assertNull(find(layout,"layoutCopyTower"));assertFalse(layout.addTowerButton().isEnabled());
            manual.doClick();assertTrue(screen.isStructureManualLayout());
            view.selectTower(0);assertEquals(0,view.selectedTower());
            model.undo();assertFalse(screen.isStructureManualLayout());assertEquals(-1,view.selectedTower());
            model.redo();assertTrue(screen.isStructureManualLayout());
            assertEquals(before.get("freeStructureAssemblies"),new ObjectMapper().valueToTree(model.getCurrentScene()).get("freeStructureAssemblies"));
            model.flushPendingSave();
        });
    }
    @Test void publicProductionDialogReallyUsesTheOldWindow(@TempDir Path dir) throws Exception {
        Assumptions.assumeFalse(GraphicsEnvironment.isHeadless());
        SwingUtilities.invokeAndWait(()->{
            AppModel model=new AppModel(new WorkspaceStore(dir.resolve("workspace.json").toFile()));
            model.selectProject(model.addProject("Window probe"));model.selectScene(model.addScene("S"));
            int depth=model.undoDepth();Structure3DDialog dialog=new Structure3DDialog(null,model);
            try {
                assertTrue(dialog instanceof LegacyStructure3DDialog);
                assertNotNull(find(dialog,"layoutModeFrames"));assertNotNull(find(dialog,"layoutModeLayout"));
                assertNotNull(find(dialog,"layoutManual"));assertFalse(contains(dialog,StructureWorkspacePanel.class));
                assertFalse(contains(dialog,FreeStructureEditorPanel.class));assertEquals(depth,model.undoDepth());
                assertEquals("3.1",com.vjstb.ledscheme.AppInfo.VERSION);
            } finally {dialog.dispose();model.flushPendingSave();}
        });
    }
    private static Component find(Container parent,String name) {
        if(parent instanceof JMenu menu)for(Component c:menu.getMenuComponents()){if(name.equals(c.getName()))return c;if(c instanceof Container child){var f=find(child,name);if(f!=null)return f;}}
        return DiagramNotesUiTest.find(parent,name);
    }
    private static boolean contains(Container parent,Class<?> type) {
        for(Component c:parent.getComponents())if(type.isInstance(c)||c instanceof Container child&&contains(child,type))return true;
        return false;
    }
}
