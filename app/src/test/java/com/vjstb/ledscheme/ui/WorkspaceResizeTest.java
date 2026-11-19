package com.vjstb.ledscheme.ui;

import com.vjstb.ledscheme.i18n.UiText;
import com.vjstb.ledscheme.service.AppModel;
import com.vjstb.ledscheme.settings.SettingsManager;
import com.vjstb.ledscheme.settings.SettingsStore;
import com.vjstb.ledscheme.store.WorkspaceStore;
import com.vjstb.ledscheme.ui.stage.Scene3DStagePanel;
import com.vjstb.ledscheme.ui.stage.VisualizationStagePanel;
import java.awt.*;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.FutureTask;
import java.util.stream.Stream;
import javax.swing.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import static org.junit.jupiter.api.Assertions.*;
import static org.junit.jupiter.api.Assumptions.assumeFalse;

class WorkspaceResizeTest {
    private static <T> T edt(Callable<T> work) throws Exception {
        FutureTask<T> task=new FutureTask<>(work);
        SwingUtilities.invokeAndWait(task);
        return task.get();
    }

    private static Stream<Component> descendants(Component c) {
        return Stream.concat(Stream.of(c), c instanceof Container p
                ? Arrays.stream(p.getComponents()).flatMap(WorkspaceResizeTest::descendants) : Stream.empty());
    }

    @Test void contentDeskKeepsControlsReachableAcrossWindowAndDividerResizes(@TempDir Path dir) throws Exception {
        assumeFalse(GraphicsEnvironment.isHeadless());
        JFrame frame=edt(()->{
            var model=new AppModel(new WorkspaceStore(dir.resolve("workspace.json").toFile()));
            var settings=new SettingsManager(new SettingsStore(dir.resolve("settings.json").toFile()));
            var masks=new VisualizationStagePanel(model,settings);
            var scene=new Scene3DStagePanel(model,settings,screen->{});
            var stages=List.of(StageSwitcher.VISUALIZATION,StageSwitcher.SCENE_3D);
            var desk=new WorkspaceShell(List.of(masks,scene),stages,List.of(new WorkspaceDesks.Desk("Content",stages)),
                    d->{},p->{},s->null,model);
            JFrame window=new JFrame();
            window.setAutoRequestFocus(false);
            window.setContentPane(desk.view());
            window.setBounds(-4000,-2000,1550,900);
            window.setVisible(true);
            return window;
        });
        try {
            for (int[] size:new int[][]{{1550,900,850},{1140,740,495},{1140,740,700},{1550,900,820}}) {
                edt(()->{
                    frame.setSize(size[0],size[1]);
                    frame.validate();
                    JSplitPane split=descendants(frame).filter(JSplitPane.class::isInstance).map(JSplitPane.class::cast)
                            .filter(s->s.getOrientation()==JSplitPane.HORIZONTAL_SPLIT).findFirst().orElseThrow();
                    split.setDividerLocation(size[2]);
                    return null;
                });
                edt(()->null); // settle width-driven row heights
                edt(()->{
                    frame.validate();
                    for(String key:List.of("masks.newCanvas","masks.applySize","masks.transform","masks.exportAe",
                            "timeline.properties","scene.allViews","scene.duplicate","scene.frameAll")) {
                        String label=UiText.get("sceneMediaUi",key);
                        JComponent control=descendants(frame).filter(c->c instanceof JButton b && label.equals(b.getText()))
                                .map(JComponent.class::cast).findFirst().orElseThrow();
                        assertReachable(control, label+" at "+Arrays.toString(size));
                    }
                    return null;
                });
            }
        } finally { edt(()->{frame.dispose();return null;}); }
    }

    private static void assertReachable(JComponent control,String label) {
        Rectangle bounds=new Rectangle(control.getSize());
        control.scrollRectToVisible(bounds);
        for (Container parent=control.getParent(); parent!=null; parent=parent.getParent()) {
            if (parent instanceof JViewport view && view.getView() instanceof JComponent child) {
                Rectangle requested=SwingUtilities.convertRectangle(control,bounds,child);
                view.scrollRectToVisible(SwingUtilities.convertRectangle(child,requested,view));
            }
        }
        assertTrue(bounds.width>0 && bounds.height>0 && control.getVisibleRect().contains(bounds),
                ()->label+" bounds="+bounds+" visible="+control.getVisibleRect());
    }
}
