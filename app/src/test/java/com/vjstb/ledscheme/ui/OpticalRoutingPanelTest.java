package com.vjstb.ledscheme.ui;

import com.vjstb.ledscheme.i18n.UiText;
import com.vjstb.ledscheme.model.*;
import com.vjstb.ledscheme.service.*;
import com.vjstb.ledscheme.settings.*;
import com.vjstb.ledscheme.ui.stage.SignalStagePanel;
import java.awt.*;
import java.awt.image.BufferedImage;
import java.nio.file.*;
import java.util.ArrayList;
import java.util.List;
import javax.imageio.ImageIO;
import javax.swing.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import static org.junit.jupiter.api.Assertions.*;

class OpticalRoutingPanelTest {
    @org.junit.jupiter.api.AfterEach
    void restoreLanguage() { UiText.initialize(previousLanguage); }

    private final String previousLanguage = UiText.locale().getLanguage();

    @TempDir Path dir;
    @ParameterizedTest @ValueSource(strings={"ru","en"})
    void realWiringSelectsConverterPortDeletesReselectsAndAssignsIndependentBackup(String language) throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            UiText.initialize(language);
            var x=new OpticalRoutingFixture(dir,16); var f=x.f;
            var config=new OpticalRoutingPanel(f.model,f.controller);
            assertEquals(8,config.source.getItemCount());
            int undo=f.model.undoDepth();
            assertNull(config.destination.getSelectedItem());
            assertThrows(IllegalArgumentException.class, config::apply);
            assertEquals(undo,f.model.undoDepth());
            choose(config,false,x); config.apply();
            config.source.setSelectedIndex(4); choose(config,true,x); config.apply();
            assertEquals(undo+2,f.model.undoDepth());
            snapshot(config,1000,220,"route-settings-"+language);
            var hint=components(config,JLabel.class).stream().filter(c -> "opticalHint".equals(c.getName())).findFirst().orElseThrow();
            assertTrue(hint.getHeight()>=hint.getFontMetrics(hint.getFont()).getHeight()*2);
            assertTrue(hint.getY()+hint.getHeight()<=config.getHeight());

            var settings=new SettingsManager(new SettingsStore(dir.resolve("settings.json").toFile()));
            var panel=new SignalStagePanel(f.model,settings);
            var buttons=routedButtons(panel); assertEquals(16,buttons.size());
            var first=buttons.stream().filter(b -> port(b).converterNodeId().equals(f.first.getId()) && port(b).port()==1).findFirst().orElseThrow();
            var target=port(first); first.doClick();
            panel.chainController().cabinetClicked(x.cabinet(0)); panel.chainController().cabinetClicked(x.cabinet(1)); panel.chainController().finish();
            assertEquals(target,f.scene.getSignalChains().get(0).getRoutedPort());
            assertNull(f.scene.getSignalChains().get(0).getPortNumber());
            var del=components(panel,JButton.class).stream().filter(b -> "deleteChain".equals(b.getName())).findFirst().orElseThrow();
            del.doClick(); assertTrue(f.scene.getSignalChains().isEmpty());
            panel.chainController().cabinetClicked(x.cabinet(0)); panel.chainController().cabinetClicked(x.cabinet(1)); panel.chainController().finish();
            assertEquals(target,f.scene.getSignalChains().get(0).getRoutedPort());
            // Same physical card/group advances to P2, not P1 of the other card.
            panel.chainController().cabinetClicked(x.cabinet(2)); panel.chainController().finish();
            assertEquals(2,f.scene.getSignalChains().get(1).getRoutedPort().port());
            assertEquals(target.cardId(),f.scene.getSignalChains().get(1).getRoutedPort().cardId());
            assertTrue(f.row().main().endsWith(" P1-2"),f.row().main());
            var occupiedButton=routedButtons(panel).stream().filter(b -> port(b).equals(target)).findFirst().orElseThrow();
            assertEquals(Palette.TEXT,occupiedButton.getForeground());
            assertEquals(SignalChainColors.color(f.scene.getSignalChains().get(0),List.of(f.controller)),occupiedButton.getBackground());
            var backup=OpticalRouting.ports(f.model,f.scene,f.controller.getId()).stream()
                    .filter(p -> p.converterNodeId().equals(f.second.getId()) && p.port()==1).findFirst().orElseThrow();
            try {
                var method=SignalStagePanel.class.getDeclaredMethod("backupChainMenu",OpticalRoute.Port.class,Integer.class);
                method.setAccessible(true);
                var menu=(JPopupMenu)method.invoke(panel,backup,null);
                ((JMenuItem)menu.getComponent(0)).doClick();
            } catch (ReflectiveOperationException ex) { throw new AssertionError(ex); }
            assertEquals(backup,f.scene.getSignalChains().get(0).getBackupRoutedPort());
            var canvas=new SchemaCanvasPanel(f.model,SchemaMode.SIGNAL,settings);
            var roles=new SchemaContextMenus(canvas).opticalRolesMenu(f.controllerNode,x.drawingA);
            assertEquals(4,roles.getItemCount());
            ((JMenu)roles.getItem(0)).getItem(2).doClick(); // Physical Fiber Backup, downstream still Main.
            assertEquals(OpticalRoute.Role.BACKUP,f.controllerNode.findPortPlacement(x.drawingA.getId()).getOpticalRoles().get(1));
            assertEquals(target,f.scene.getSignalChains().get(0).getRoutedPort());
            assertEquals("Main",SignalPortLegend.converterMode(f.model,f.scene,f.first));
            assertTrue(SchemeRenderer.signalChainLabel(List.of(f.controller),f.scene.getSignalChains().get(0),f.model.getWorkspace()).contains("CVT4K 1"));
            assertTrue(SchemeRenderer.signalChainEndLabel(List.of(f.controller),f.scene.getSignalChains().get(0),f.model.getWorkspace()).contains("CVT4K 2"));
            var picker=components(panel,PortPickerPanel.class).get(0);
            snapshot(picker,650,350,"h-ports-"+language);
            save("h-legend-"+language,SchemeRenderer.renderPortLegendImage(f.scene.getName(),f.model.signalPortLegendRows(f.scene),1));
            f.model.deleteSchemaNode(f.first);
            assertEquals(8,routedButtons(panel).size());
            assertFalse(OpticalRouting.valid(f.model,f.scene,target));
            assertNotNull(f.scene.getSignalChains().get(0).getRoutedPort());
            f.model.undo();
            assertEquals(16,routedButtons(panel).size());
        });
    }
    @Test void disconnectedAndLegacyFiberOnlyCardsHaveNoInventedPorts() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            var x=new OpticalRoutingFixture(dir,12); var f=x.f;
            var config=new OpticalRoutingPanel(f.model,f.controller);
            assertEquals(0,config.destination.getItemCount());
            var panel=new SignalStagePanel(f.model,new SettingsManager(new SettingsStore(dir.resolve("settings.json").toFile())));
            assertTrue(routedButtons(panel).isEmpty());
            assertNotNull(components(panel,JButton.class).stream().filter(b -> "configureOpticalRouting".equals(b.getName())).findFirst().orElse(null));
            assertNull(f.controllerNode.findPortPlacement(x.drawingA.getId()));
            assertEquals(Boolean.TRUE,x.drawingA.getThru());
        });
    }
    private static void choose(OpticalRoutingPanel panel, boolean second, OpticalRoutingFixture x) {
        for (int i=0;i<panel.destination.getItemCount();i++) {
            var c=panel.destination.getItemAt(i); var r=c.route();
            if (r.converterNodeId().equals((second?x.f.second:x.f.first).getId()) && r.nodeSocket()==1
                    && r.converterSocket()==1 && r.firstPort()==1) { panel.destination.setSelectedIndex(i); return; }
        }
        fail("Expected explicit connected block missing");
    }
    private static OpticalRoute.Port port(JButton b) { return (OpticalRoute.Port)b.getClientProperty("routedPort"); }
    private static List<JButton> routedButtons(Component root) { return components(root,JButton.class).stream().filter(b -> port(b)!=null).toList(); }
    private static <T> List<T> components(Component root, Class<T> type) {
        List<T> found=new ArrayList<>(); if(type.isInstance(root)) found.add(type.cast(root));
        if(root instanceof Container c) for(Component child:c.getComponents()) found.addAll(components(child,type));
        return found;
    }
    private static void layout(Container c) { c.doLayout(); for(Component child:c.getComponents()) if(child instanceof Container x) layout(x); }
    private static void snapshot(JComponent panel,int width,int height,String name) {
        panel.setSize(width,height); layout(panel);
        var image=new BufferedImage(width,height,BufferedImage.TYPE_INT_RGB);
        var g=image.createGraphics(); panel.printAll(g); g.dispose(); save(name,image);
        int first=image.getRGB(width-1,height-1), distinct=0;
        for(int y=0;y<height;y++)for(int x=0;x<width;x++) if(image.getRGB(x,y)!=first)distinct++;
        assertTrue(distinct>1000,"Expected visible controls in "+name);
    }
    private static void save(String name,BufferedImage image) {
        String path=System.getProperty("ave31.artifacts"); if(path==null)return;
        try { var directory=Path.of(path);Files.createDirectories(directory);ImageIO.write(image,"png",directory.resolve(name+".png").toFile()); }
        catch(Exception ex){throw new AssertionError(ex);}
    }
}
