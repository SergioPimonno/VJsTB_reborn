package com.vjstb.ledscheme.ui;

import static org.junit.jupiter.api.Assertions.*;
import static com.vjstb.ledscheme.ui.FreeStructureEditorTest.*;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.vjstb.ledscheme.i18n.UiText;
import com.vjstb.ledscheme.model.*;
import com.vjstb.ledscheme.model.FreeStructure.*;
import com.vjstb.ledscheme.service.*;
import com.vjstb.ledscheme.store.WorkspaceStore;
import java.awt.*;
import java.awt.event.*;
import java.nio.file.*;
import java.util.List;
import javax.swing.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class StructureTemplateRowWorkflowTest {
    @TempDir Path dir;
    private final String language=UiText.locale().getLanguage();
    @AfterEach void restore(){UiText.initialize(language);}
    private static final ObjectMapper JSON=new ObjectMapper();
    private AppModel fixture(){var m=new AppModel(new WorkspaceStore(dir.resolve("workspace.json").toFile()));StructureStandalone.seed(m);return m;}
    private static void press(Container c,String key){AbstractButton b=(AbstractButton)named(c,key);assertNotNull(b,key);assertTrue(b.isEnabled(),key);assertTrue(b.isShowing(),key);b.doClick();}
    private static JTextField field(StructureWorkspacePanel w,int index){return (JTextField)named(w,"structure.pose"+index);}
    private static void blur(JTextField f){for(FocusListener l:f.getFocusListeners())l.focusLost(new FocusEvent(f,FocusEvent.FOCUS_LOST));}
    private static void drain(){SecondaryLoop loop=Toolkit.getDefaultToolkit().getSystemEventQueue().createSecondaryLoop();Timer timer=new Timer(100,e->loop.exit());timer.setRepeats(false);timer.start();loop.enter();}
    private static void escape(JTextField f){f.getActionMap().get("cancelNumber").actionPerformed(new ActionEvent(f,0,"cancel"));}
    private static void source(StructureWorkspacePanel w,String id){JComboBox<?> c=(JComboBox<?>)named(w,"structure.autoSource");
        for(int k=0;k<c.getItemCount();k++)if(c.getItemAt(k) instanceof Template t&&t.templateId().equals(id)){c.setSelectedIndex(k);return;}fail(id);}
    @ParameterizedTest @ValueSource(strings={"ru","en"})
    void numbersCommitOnceCancelAndNeverLeakToChangedSelection(String lang) throws Exception {edt(()->{
        UiText.initialize(lang);AppModel m=fixture();var before=JSON.valueToTree(m.getCurrentScene());int depth=m.undoDepth();
        ExperimentalStructureDialog d=new ExperimentalStructureDialog(null,m);d.setVisible(true);d.validate();var w=d.workspace;Screen s=m.getCurrentScreen();
        try{w.selectTower(0);assertNull(named(w,"structure.applyPose"));
            field(w,3).setText("-0");field(w,3).postActionEvent();assertEquals(depth,m.undoDepth());
            JTextField x=field(w,0);x.setText("1234.125");x.postActionEvent();assertEquals(1234.125,s.towerPlacementOf(0).getAnchorXMm());assertEquals(depth+1,m.undoDepth());
            x.postActionEvent();blur(x);drain();assertEquals(depth+1,m.undoDepth());press(w,"structure.undo");assertEquals(before,JSON.valueToTree(m.getCurrentScene()));
            w.selectTower(0);x.setText("876.25");blur(x);drain();assertEquals(876.25,s.towerPlacementOf(0).getAnchorXMm());assertEquals(depth+1,m.undoDepth());press(w,"structure.undo");
            w.selectTower(0);x.setText("555");escape(x);blur(x);drain();assertEquals(before,JSON.valueToTree(m.getCurrentScene()));assertEquals(depth,m.undoDepth());
            for(String invalid:List.of("","-","abc","NaN","Infinity")){x.setText(invalid);x.postActionEvent();assertEquals(depth,m.undoDepth());assertEquals(before,JSON.valueToTree(m.getCurrentScene()));assertEquals("error",x.getClientProperty("JComponent.outline"));escape(x);}
            x.setText("9876");blur(x);w.selectTower(1);drain();assertEquals(before,JSON.valueToTree(m.getCurrentScene()));assertEquals(depth,m.undoDepth());
            x.setText("9999");blur(x);m.selectScreen(m.getCurrentScene().getScreens().get(1));drain();assertEquals(before,JSON.valueToTree(m.getCurrentScene()));
            m.selectScreen(s);w.selectTower(0);x.setText("8888");blur(x);press(w,"structure.remove");var deleted=JSON.valueToTree(m.getCurrentScene());drain();assertEquals(deleted,JSON.valueToTree(m.getCurrentScene()));assertEquals(depth+1,m.undoDepth());press(w,"structure.undo");
            // A model-driven inspector rebuild also invalidates a delayed field edit.
            w.selectTower(0);x.setText("7777");blur(x);m.setStructureScreenPose(s,500,0,0,true,true);var changed=JSON.valueToTree(m.getCurrentScene());drain();assertEquals(changed,JSON.valueToTree(m.getCurrentScene()));press(w,"structure.undo");
            Assembly a=m.getCurrentScene().getFreeStructureAssemblies().getFirst();Instance i=a.instances().getFirst();
            w.editor.selectOwnerAssembly(i.id());w.editor.select(i.id(),null);x.setText("321.75");x.postActionEvent();
            var moved=m.getCurrentScene().getFreeStructureAssemblies().getFirst().instance(i.id()).pose();assertEquals(321.75,moved.x(),1e-8);assertEquals(i.pose().qx(),moved.qx(),1e-12);assertEquals(i.pose().qw(),moved.qw(),1e-12);assertEquals(depth+1,m.undoDepth());press(w,"structure.undo");
            w.tree.setSelectionRow(0);x.setText("9000");x.postActionEvent();assertEquals(9000,s.getStructurePoseXMm());assertEquals(depth+1,m.undoDepth());press(w,"structure.undo");
            w.selectTower(0);Pose pivot=w.towerWorldPose();field(w,3).setText("37");field(w,3).postActionEvent();assertEquals(pivot.x(),w.towerWorldPose().x(),1e-6);assertEquals(pivot.z(),w.towerWorldPose().z(),1e-6);press(w,"structure.undo");
            d.setSize(940,680);d.validate();ScreenConstructorWorkflowTest.capture("numbers-"+lang,d);
            assertEquals(before,JSON.valueToTree(m.getCurrentScene()));assertEquals(depth,m.undoDepth());
        }finally{d.dispose();}
    });}
    @ParameterizedTest @ValueSource(strings={"ru","en"})
    void rowPairAuthoringPreviewCancelApplyAndReopen(String lang) throws Exception {edt(()->{
        UiText.initialize(lang);AppModel m=fixture();Screen s=m.getCurrentScreen();
        Template original=m.getFreeStructureTemplates().stream().filter(t->t.templateId().equals("sandbox-row-1000")).findFirst().orElseThrow();
        m.insertScreenSymbol(s,original,Pose.of(5000,0,-1000,0,0,0));var before=JSON.valueToTree(m.getCurrentScene());int depth=m.undoDepth();
        ExperimentalStructureDialog d=new ExperimentalStructureDialog(null,m);d.setVisible(true);d.validate();var w=d.workspace;
        try{press(w,"structure.addSymbol");w.palette.setSelectedValue(original,true);press(w,"structure.paletteEditTemplate");d.validate();
            var left=(JComboBox<?>)named(d,"structure.rowLeft");var right=(JComboBox<?>)named(d,"structure.rowRight");
            assertEquals(1,left.getSelectedIndex());assertEquals(2,right.getSelectedIndex());left.setSelectedIndex(0);right.setSelectedIndex(0);left.setSelectedIndex(1);right.setSelectedIndex(2);
            var author=(FreeStructureEditorPanel)named(d,"structure.templateEditor");assertEquals("right",author.connectorId());
            ScreenConstructorWorkflowTest.capture("row-pair-author-"+lang,d);press(d,"structure.saveTemplateReturn");
            Template saved=m.getFreeStructureTemplates().stream().filter(t->t.templateId().equals(original.templateId())).findFirst().orElseThrow();
            assertEquals(2,saved.revision());assertNotNull(saved.rowPair());assertEquals(before,JSON.valueToTree(m.getCurrentScene()));assertEquals(depth,m.undoDepth());
            assertEquals(original.sha256(),m.getCurrentScene().getFreeStructureAssemblies().getFirst().instances().getLast().snapshotSha256());
            var meshes=List.copyOf(w.editor.displayMeshes());press(w,"structure.arrangeOnce");source(w,"sandbox-support");
            assertFalse(((JButton)named(w,"structure.applyArrangement")).isEnabled());assertEquals(meshes,w.editor.displayMeshes());
            source(w,"sandbox-row-1000");assertTrue(w.editor.displayMeshes().size()>meshes.size());assertEquals(before,JSON.valueToTree(m.getCurrentScene()));assertEquals(depth,m.undoDepth());
            d.setSize(940,760);d.validate();ScreenConstructorWorkflowTest.capture("row-preview-"+lang,d);
            var apply=(JButton)named(w,"structure.applyArrangement");assertTrue(apply.isShowing());assertTrue(apply.getBounds().height<50);
            assertTrue(apply.getVisibleRect().width>150,"Apply must be inside the viewport after returning from template and resizing");
            JComponent summary=(JComponent)named(w,"structure.rowResult");assertTrue(summary.getHeight()>=summary.getPreferredSize().height,"Row summary is not clipped");
            assertFalse(((JLabel)summary).getText().contains("??"));assertTrue(((JLabel)summary).getText().contains(lang.equals("ru")?"деталей":"parts"));
            w.getActionMap().get("cancel").actionPerformed(new ActionEvent(w,0,"cancel"));assertEquals(meshes,w.editor.displayMeshes());assertEquals(before,JSON.valueToTree(m.getCurrentScene()));
            press(w,"structure.arrangeOnce");source(w,"sandbox-row-1250");press(w,"structure.applyArrangement");
            assertEquals(depth+1,m.undoDepth());var added=m.getCurrentScene().getFreeStructureAssemblies().getLast();
            assertEquals(4,added.instances().size());assertEquals(1250,added.instances().get(1).pose().x()-added.instances().getFirst().pose().x(),1e-6);
            assertEquals(before.path("screens"),JSON.valueToTree(m.getCurrentScene()).path("screens"));
            assertEquals(before.path("freeStructureAssemblies").get(0),JSON.valueToTree(m.getCurrentScene().getFreeStructureAssemblies().getFirst()));
            for(Joint j:added.joints())assertTrue(FreeStructureOps.coincident(FreeStructureOps.worldConnector(added.instance(j.aInstanceId()),j.aConnectorId()),FreeStructureOps.worldConnector(added.instance(j.bInstanceId()),j.bConnectorId())));
            m.flushPendingSave();AppModel reopened=new AppModel(new WorkspaceStore(dir.resolve("workspace.json").toFile()));
            assertEquals(JSON.valueToTree(m.getCurrentScene()),JSON.valueToTree(reopened.getProjects().getFirst().getScenes().getFirst()));
            Files.copy(dir.resolve("workspace.json"),Path.of(System.getProperty("ave31.artifacts")).resolve("row-workspace-"+lang+".json"));
            press(w,"structure.undo");assertEquals(before,JSON.valueToTree(m.getCurrentScene()));
            // No fallback or stale ghost for a curved screen.
            s.setStructureCurveType(ScreenCurveType.CONCAVE);press(w,"structure.arrangeOnce");source(w,"sandbox-row-1000");
            assertFalse(((JButton)named(w,"structure.applyArrangement")).isEnabled());assertEquals(depth,m.undoDepth());
            ScreenConstructorWorkflowTest.capture("row-error-"+lang,d);press(w,"structure.cancelArrangement");
        }finally{d.dispose();}
    });}
}
