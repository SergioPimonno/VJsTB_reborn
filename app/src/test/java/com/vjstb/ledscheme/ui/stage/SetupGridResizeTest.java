package com.vjstb.ledscheme.ui.stage;

import com.vjstb.ledscheme.i18n.UiText;
import com.vjstb.ledscheme.model.*;
import com.vjstb.ledscheme.service.AppModel;
import com.vjstb.ledscheme.settings.*;
import com.vjstb.ledscheme.store.WorkspaceStore;
import java.awt.*;
import java.nio.file.Path;
import javax.swing.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import static org.junit.jupiter.api.Assertions.*;

class SetupGridResizeTest {
    private static JButton findApply(Container parent) {
        for (Component child : parent.getComponents()) {
            if (child instanceof JButton b && UiText.get("stageSetup","screen.apply").equals(b.getText())) return b;
            if (child instanceof Container c) {
                JButton found=findApply(c);
                if (found!=null) return found;
            }
        }
        return null;
    }

    private static Object field(SetupStagePanel panel,String name) throws ReflectiveOperationException {
        var f=SetupStagePanel.class.getDeclaredField(name);
        f.setAccessible(true);
        return f.get(panel);
    }

    @Test void applyingEightRowsPreservesBottomAndOneUndoRestoresAllProperties(@TempDir Path dir) throws Exception {
        org.junit.jupiter.api.Assumptions.assumeFalse(GraphicsEnvironment.isHeadless());
        var model=new AppModel(new WorkspaceStore(dir.resolve("workspace.json").toFile()));
        var ct=new CabinetType();
        ct.setName("500x500");ct.setWidthMm(500);ct.setHeightMm(500);
        ct.setResolutionWidth(128);ct.setResolutionHeight(128);
        model.addCabinetType(ct);
        model.selectProject(model.addProject("P"));model.selectScene(model.addScene("S"));
        var screen=model.addScreen("Circle_R",ct.getId(),10,8,18097.542,8782.736);
        model.selectScreen(screen);
        var bottom=screen.cabinetAt(9,4).getId();
        model.setCabinetsHidden(screen.getCabinets().stream().filter(c->c.getRowIndex()<2)
                .map(CabinetInstance::getId).toList(),true);
        var settings=new SettingsManager(new SettingsStore(dir.resolve("settings.json").toFile()));
        var ref=new SetupStagePanel[1];
        SwingUtilities.invokeAndWait(()->ref[0]=new SetupStagePanel(model,settings));
        SwingUtilities.invokeAndWait(()->{});
        SwingUtilities.invokeAndWait(()->{
            try {
                var panel=ref[0];
                var apply=findApply((Container)field(panel,"screenCard"));
                assertNotNull(apply);
                int depth=model.undoDepth();
                ((JSpinner)field(panel,"pRows")).setValue(8);
                ((JTextField)field(panel,"pName")).setText("Circle 8");
                apply.doClick();
                assertEquals(8,screen.getRows());
                assertEquals("Circle 8",screen.getName());
                assertEquals(18097.542,screen.getPosXMm(),1e-6);
                assertEquals(9782.736,screen.getPosYMm(),1e-6);
                assertEquals(bottom,screen.cabinetAt(7,4).getId());
                assertEquals(depth+1,model.undoDepth());
                model.undo();
                assertEquals(10,screen.getRows());
                assertEquals(8782.736,screen.getPosYMm(),1e-6);
                assertEquals("Circle_R",screen.getName());
                assertEquals(bottom,screen.cabinetAt(9,4).getId());
            } catch(ReflectiveOperationException e) {throw new AssertionError(e);}
        });
        model.flushPendingSave();
    }
}
