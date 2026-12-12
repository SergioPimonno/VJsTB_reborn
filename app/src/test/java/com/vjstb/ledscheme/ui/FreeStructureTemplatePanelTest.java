package com.vjstb.ledscheme.ui;

import static org.junit.jupiter.api.Assertions.*;
import com.vjstb.ledscheme.i18n.UiText;
import com.vjstb.ledscheme.model.FreeStructure.*;
import com.vjstb.ledscheme.model.PhysicalPart;
import com.vjstb.ledscheme.service.AppModel;
import com.vjstb.ledscheme.service.FreeStructureOps;
import com.vjstb.ledscheme.settings.SettingsManager;
import com.vjstb.ledscheme.settings.SettingsStore;
import com.vjstb.ledscheme.store.WorkspaceStore;
import java.awt.*;
import java.awt.image.BufferedImage;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;
import javax.imageio.ImageIO;
import javax.swing.*;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class FreeStructureTemplatePanelTest {
    @TempDir Path dir;
    private static Template fixture() { return new Template("ui-template",1,"Flat support",List.of(
            new PhysicalPart("Panel",30,300,1800,0,0,0,null),new PhysicalPart("Foot",400,400,40,0,0,0,null)),
            List.of(new Connector("stable-joint","Top","author/group",Pose.of(20,1800,30,30,10,-20)))); }
    @ParameterizedTest @ValueSource(strings={"ru","en"})
    void templateEditorReusesShapeCopyAndPreservesConnectorIdentity(String language) throws Exception {
        assertFalse(GraphicsEnvironment.isHeadless(),"UI verification needs a display");
        SwingUtilities.invokeAndWait(()-> {
            String previousLanguage = UiText.locale().getLanguage();
            UiText.initialize(language);
            try {
                Template original=fixture(); var panel=new FreeStructureTemplatePanel(original);
                JTextField name=(JTextField)named(panel,"freeTemplateName"); name.setText("Custom support");
                JTable table=(JTable)named(panel,"freeTemplateConnectors");
                assertEquals(1,table.getRowCount());
                ((JButton)named(panel,"freeTemplateAddConnector")).doClick();
                assertThrows(IllegalArgumentException.class,panel::read,"group must be explicit");
                table.setValueAt("Bottom",1,0); table.setValueAt("author/group",1,1);
                table.setValueAt(50d,1,2); table.setValueAt(90d,1,5);
                AtomicReference<Throwable> failure=new AtomicReference<>();
                Timer timer=new Timer(150,e->{
                    RoomPartsDialog dialog=null;
                    try {
                        dialog=java.util.Arrays.stream(Window.getWindows()).filter(w->w instanceof RoomPartsDialog && w.isShowing())
                                .map(w->(RoomPartsDialog)w).findFirst().orElseThrow();
                        assertNull(button(dialog,UiText.get("room","part.single")),"template has no one-box fallback");
                        assertNotNull(button(dialog,"+ "+UiText.get("room","part.panel")),"preset captions follow current language");
                        assertTrue(labels(dialog).stream().anyMatch(s->s.contains(UiText.get("freeStructure","partsHint"))));
                        button(dialog,UiText.get("room","duplicate")).doClick();
                        save("primitives-"+language,dialog.getContentPane(),1000,620);
                        button(dialog,UiText.get("room","save")).doClick();
                    } catch(Throwable ex){ failure.set(ex); } finally { if(dialog!=null)dialog.dispose(); }
                }); timer.setRepeats(false); timer.start();
                ((JButton)named(panel,"freeTemplateGeometry")).doClick(); timer.stop();
                if(failure.get()!=null)throw new AssertionError(failure.get());
                Template edited=panel.read();
                assertEquals(3,edited.parts().size()); assertEquals(2,edited.revision()); assertEquals(original.templateId(),edited.templateId());
                assertEquals("stable-joint",edited.connectors().get(0).connectorId());
                assertTrue(FreeStructureOps.coincident(original.connectors().get(0).localPose(),edited.connectors().get(0).localPose()));
                assertEquals(2,original.parts().size()); assertEquals(1,original.connectors().size());
                assertTrue(edited.parts().stream().allMatch(p->p.getWeightKg()==null),"no mass is inferred by copying");
                save("template-"+language,panel,930,450);
                table.setValueAt(Double.NaN,1,2); assertThrows(IllegalArgumentException.class,panel::read);
            } finally { UiText.initialize(previousLanguage); }
        });
    }
    @ParameterizedTest @ValueSource(strings={"ru","en"})
    void experimentalLibraryCopiesPersonalTemplateWithoutProductionEntryOrProjectMutation(String language) throws Exception {
        assertFalse(GraphicsEnvironment.isHeadless());
        AppModel model=new AppModel(new WorkspaceStore(dir.resolve("workspace.json").toFile()));
        model.selectProject(model.addProject("P")); model.selectScene(model.addScene("S")); model.saveFreeStructureTemplate(fixture());
        byte[] before=Files.readAllBytes(dir.resolve("workspace.json"));
        SwingUtilities.invokeAndWait(()-> {
            String previousLanguage = UiText.locale().getLanguage();
            UiText.initialize(language);
            try {
                var settings=new SettingsManager(new SettingsStore(dir.resolve("settings.json").toFile()));
                var menu=new MainMenuBar(null,model,settings,()->{});
                assertNull(named(menu,"freeStructureLibrary"));
                assertNull(named(menu,"freeStructureEditor"));
                ExperimentalStructureDialog host=new ExperimentalStructureDialog(null,model);
                host.setVisible(true);
                FreeStructureLibraryDialog library=new FreeStructureLibraryDialog(host,model);
                AtomicReference<Throwable> failure=new AtomicReference<>();
                Timer timer=new Timer(150,e->{
                    FreeStructureLibraryDialog dialog=null;
                    try {
                        dialog=java.util.Arrays.stream(Window.getWindows()).filter(w->w instanceof FreeStructureLibraryDialog && w.isShowing() && w.getOwner()==host)
                                .map(w->(FreeStructureLibraryDialog)w).findFirst().orElseThrow();
                        JList<?> list=(JList<?>)named(dialog,"freeTemplateList"); assertEquals(1,list.getModel().getSize()); list.setSelectedIndex(0);
                        ((JButton)named(dialog,"freeLibrary.copy")).doClick(); assertEquals(2,list.getModel().getSize());
                        assertNotEquals(fixture().templateId(),model.getFreeStructureTemplates().get(1).templateId());
                        assertEquals(fixture().connectors(),model.getFreeStructureTemplates().get(1).connectors());
                        save("library-"+language,dialog.getContentPane(),720,430);
                    } catch(Throwable ex){ failure.set(ex); } finally { if(dialog!=null)dialog.dispose(); }
                }); timer.setRepeats(false); timer.start();
                try { library.setVisible(true); } finally { timer.stop();library.dispose();host.dispose(); }
                if(failure.get()!=null)throw new AssertionError(failure.get());
            } finally { UiText.initialize(previousLanguage); }
        });
        // Personal library writes may save workspace metadata but do not alter project-owned objects.
        var json=new com.fasterxml.jackson.databind.ObjectMapper();
        assertEquals(json.readTree(before).path("projects"),json.readTree(dir.resolve("workspace.json").toFile()).path("projects"));
        AppModel reopened=new AppModel(new WorkspaceStore(dir.resolve("workspace.json").toFile()));
        assertEquals(2,reopened.getFreeStructureTemplates().size());
    }
    private static Component named(Component c,String name) {
        if(name.equals(c.getName()))return c;
        Component[] children=c instanceof JMenu menu?menu.getMenuComponents():c instanceof Container container?container.getComponents():new Component[0];
        for(Component child:children){Component found=named(child,name);if(found!=null)return found;}return null;
    }
    private static JButton button(Container c,String text) {
        for(Component child:c.getComponents()) {
            if(child instanceof JButton b && text.equals(b.getText()))return b;
            if(child instanceof Container sub){JButton found=button(sub,text);if(found!=null)return found;}
        }return null;
    }
    private static void layout(Container c) { c.doLayout();for(Component child:c.getComponents())if(child instanceof Container nested)layout(nested); }
    private static List<String> labels(Container c) {
        var result=new java.util.ArrayList<String>();
        for(Component child:c.getComponents()) { if(child instanceof JLabel label)result.add(label.getText());
            if(child instanceof Container nested)result.addAll(labels(nested)); }
        return result;
    }
    private static void save(String name,Container panel,int width,int height) {
        JDialog host=null;
        if(!panel.isDisplayable()) { host=new JDialog(); host.setContentPane(panel); host.pack(); }
        panel.setSize(width,height);layout(panel);
        if(panel instanceof FreeStructureTemplatePanel) {
            JTable table=(JTable)named(panel,"freeTemplateConnectors");
            assertTrue(table.getTableHeader().getHeight()>0,"actual window installs the visible table header");
        }
        BufferedImage image=new BufferedImage(width,height,BufferedImage.TYPE_INT_RGB);
        var g=image.createGraphics();panel.printAll(g);g.dispose();
        if(host!=null)host.dispose();
        long colours=java.util.Arrays.stream(image.getRGB(0,0,width,height,null,0,width)).distinct().count();
        assertTrue(colours>12,"image contains visible controls");
        String root=System.getProperty("ave31.artifacts");if(root==null)return;
        try {Files.createDirectories(Path.of(root));ImageIO.write(image,"png",Path.of(root,name+".png").toFile());}
        catch(Exception ex){throw new AssertionError(ex);}
    }
}
