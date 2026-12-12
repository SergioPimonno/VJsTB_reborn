package com.vjstb.ledscheme.ui;

import com.vjstb.ledscheme.model.*;
import com.vjstb.ledscheme.service.AppModel;
import com.vjstb.ledscheme.settings.*;
import com.vjstb.ledscheme.store.WorkspaceStore;
import com.vjstb.ledscheme.ui.stage.SignalStagePanel;
import java.awt.*;
import java.awt.image.BufferedImage;
import java.nio.file.Path;
import java.util.*;
import java.util.List;
import javax.swing.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.io.TempDir;
import static org.junit.jupiter.api.Assertions.*;

class SignalChainColorsTest {
    @TempDir Path dir;
    AppModel model;Screen screen;ControllerInstance controller;SettingsManager settings;
    void fixture() {
        model=new AppModel(new WorkspaceStore(dir.resolve("workspace.json").toFile()));
        model.selectProject(model.addProject("P"));model.selectScene(model.addScene("S"));
        var type=model.addCabinetType(new CabinetType());screen=model.addScreen("E",type.getId(),2,4,0,0);model.selectScreen(screen);
        List<SchemaCard> cards=new ArrayList<>();for(int i=0;i<3;i++)cards.add(new SchemaCard("Card "+i,List.of(
                new CardPort("Fiber",PortDirection.OUT,2),new CardPort("Ethernet",PortDirection.OUT,10))));
        var preset=model.addControllerPreset("H", "",0,1000,0,false,cards);
        controller=model.addControllerToScreen(screen,preset.getId(),null);
        settings=new SettingsManager(new SettingsStore(dir.resolve("settings.json").toFile()));
    }
    @AfterEach void close(){Palette.applyProfile(new UserProfile());if(model!=null)model.flushPendingSave();}
    SignalChain add(int card,int port,int cabinet) {
        model.addSignalChain(controller.globalPortFor(card,port),false,List.of(screen.getCabinets().get(cabinet).getId()));
        return model.getCurrentScene().getSignalChains().getLast();
    }
    Color color(SignalChain c){return SignalChainColors.color(c,model.controllersInScene(model.getCurrentScene()));}
    PortPickerPanel picker(Integer active) {
        var picker=new PortPickerPanel(model,new PortPickerPanel.PortListener(){
            public void onPortSelected(int p){}public void onPortBackupLinkRequested(int p){}
            public void onCardHeaderLeftClick(int p){}public void onCardHeaderRightClick(int p){}
        });picker.rebuild(active,controller);return picker;
    }
    JButton button(Container panel,int port){return (JButton)DiagramNotesUiTest.find(panel,"signal.port."+port);}

    @Test void unsortedHCardsUseSameColorInRowsButtonsAndRenderedWiring() throws Exception {
        SwingUtilities.invokeAndWait(()->{
            fixture();var a=add(0,1,0);var b=add(1,1,1);var ten=add(1,10,2);var five=add(1,5,3);
            b.setBackupPortNumber(controller.globalPortFor(2,1));
            var chains=model.getCurrentScene().getSignalChains();var controllers=model.controllersInScene(model.getCurrentScene());
            assertNotEquals(SignalChainColors.key(a,controllers),SignalChainColors.key(b,controllers));
            var panel=new SignalStagePanel(model,settings);var picker=picker(null);
            for(var c:List.of(a,b,ten,five)) {
                assertEquals(color(c),button(picker,c.getPortNumber()).getBackground());
                var dot=(JLabel)DiagramNotesUiTest.find(panel,"signal.chain.color."+c.getId());assertNotNull(dot);assertEquals(color(c),dot.getForeground());
            }
            var image=new BufferedImage(600,400,BufferedImage.TYPE_INT_RGB);var g=image.createGraphics();
            SchemeRenderer.paintWiringDiagram(g,screen,model.getWorkspace().cabinetTypeById(screen.getCabinetTypeId()),false,
                    80,80,30,30,model.getWorkspace(),List.of(),chains,controllers,false);g.dispose();
            for(var c:List.of(a,b,ten,five))assertTrue(hasColor(image,color(c)),"Wiring omitted chain colour");
            Color before=color(five);Collections.reverse(chains);assertEquals(before,color(five));
            assertEquals(before,button(picker(null),five.getPortNumber()).getBackground());
            Color base=color(b);Color dim=new Color((base.getRed()+Palette.PANEL.getRed())/2,(base.getGreen()+Palette.PANEL.getGreen())/2,(base.getBlue()+Palette.PANEL.getBlue())/2);
            assertEquals(dim,button(picker(null),b.getBackupPortNumber()).getBackground());
            assertEquals(Palette.ACCENT,button(picker(b.getPortNumber()),b.getPortNumber()).getBackground());
            JPanel proof=new JPanel(new BorderLayout(8,8));proof.add(picker,BorderLayout.CENTER);
            JPanel rows=new JPanel();rows.setLayout(new BoxLayout(rows,BoxLayout.Y_AXIS));
            for(var c:List.of(a,b,ten,five)) rows.add(DiagramNotesUiTest.find(panel,"signal.chain."+c.getId()));
            proof.add(rows,BorderLayout.SOUTH);proof.setSize(740,550);layout(proof);
            var proofImage=new BufferedImage(740,550,BufferedImage.TYPE_INT_RGB);var pg=proofImage.createGraphics();proof.paint(pg);pg.dispose();
            try {var out=Path.of(System.getProperty("ave31.artifacts",dir.toString()));java.nio.file.Files.createDirectories(out);
                javax.imageio.ImageIO.write(proofImage,"png",out.resolve("h-cards-chain-colors.png").toFile());}
            catch(Exception ex){throw new RuntimeException(ex);}
        });
    }
    @Test void manualPaletteDeletionReassignmentAndUndoRemainConsistent() throws Exception {
        SwingUtilities.invokeAndWait(()->{
            fixture();var a=add(1,5,0);var id=a.getId();var auto=color(a);
            model.setSignalChainColor(a,0xff1234ab);assertEquals(new Color(0xff1234ab),button(picker(null),a.getPortNumber()).getBackground());
            model.deleteSignalChain(id);assertTrue(model.getCurrentScene().getSignalChains().isEmpty());model.undo();
            var restored=model.getCurrentScene().getSignalChains().getFirst();controller=model.getCurrentScreen().getControllers().getFirst();screen=model.getCurrentScreen();
            assertEquals(new Color(0xff1234ab),color(restored));
            model.setSignalChainColor(restored,null);assertEquals(auto,color(restored));
            var profile=new UserProfile();profile.setSignalColors(List.of(0xffab1111,0xff11ab11));Palette.applyProfile(profile);
            assertTrue(List.of(new Color(0xffab1111),new Color(0xff11ab11)).contains(color(restored)));
            model.deleteSignalChain(restored.getId());var reassigned=add(1,5,1);
            assertEquals(color(reassigned),button(picker(null),reassigned.getPortNumber()).getBackground());
            assertNotEquals(color(reassigned),button(picker(null),controller.globalPortFor(0,1)).getBackground());
        });
    }
    @Test void identitiesSurviveControllerOrderAndDistinguishMainBackupAndUnbound() {
        fixture();var c=add(1,5,0);var before=SignalChainColors.key(c,List.of(controller));
        ControllerInstance other=new ControllerInstance();other.setPortCount(8);
        c.setPortNumber(c.getPortNumber()+8);assertEquals(before,SignalChainColors.key(c,List.of(other,controller)));
        var backup=c.copy();backup.setBackup(true);assertNotEquals(before,SignalChainColors.key(backup,List.of(other,controller)));
        c.setPortNumber(null);backup.setPortNumber(null);assertTrue(SignalChainColors.key(c,List.of()).contains(c.getId()));
        c.setRoutedPort(new OpticalRoute.Port("sheet","route",controller.getId(),"card","fiber",1,"converter","eth",5));
        assertTrue(SignalChainColors.key(c,List.of()).startsWith("optical:"));
        backup.setRoutedPort(new OpticalRoute.Port("sheet","route",controller.getId(),"otherCard","fiber",1,"converter","eth",5));
        assertNotEquals(SignalChainColors.key(c,List.of()),SignalChainColors.key(backup,List.of()));
    }
    private static boolean hasColor(BufferedImage image,Color color) {
        for(int y=0;y<image.getHeight();y++)for(int x=0;x<image.getWidth();x++)if(image.getRGB(x,y)==color.getRGB())return true;return false;
    }
    private static void layout(Container c){c.doLayout();for(Component child:c.getComponents())if(child instanceof Container nested)layout(nested);}
}
