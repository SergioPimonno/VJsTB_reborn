package com.vjstb.ledscheme.ui;

import com.vjstb.ledscheme.i18n.UiText;
import com.vjstb.ledscheme.model.*;
import com.vjstb.ledscheme.service.*;
import com.vjstb.ledscheme.store.WorkspaceStore;
import java.awt.*;
import java.awt.image.BufferedImage;
import java.nio.file.*;
import java.util.List;
import javax.imageio.ImageIO;
import javax.swing.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import static org.junit.jupiter.api.Assertions.*;

class SignalCardLegendTest {
    @TempDir Path dir;

    private static void select(JTable table, int row, int col, int choice) {
        assertTrue(table.editCellAt(row, col));
        var combo = (JComboBox<?>) table.getEditorComponent();
        combo.setSelectedIndex(choice);
        assertFalse(table.isEditing());
    }

    private static void layout(Container c) {
        c.doLayout();
        for (Component child : c.getComponents()) if (child instanceof Container nested) layout(nested);
    }

    @ParameterizedTest @ValueSource(strings = {"ru","en"})
    void realCardComboKeepsBackupNumberAndNewChainsWithOptionalExceptions(String locale) throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            String previous = UiText.locale().getLanguage();
            UiText.initialize(locale);
            try {
                var f = new SignalPortLegendFixture(dir, true);
                var cards = new java.util.ArrayList<>(f.controller.getCards());
                cards.add(0, new SchemaCard("In",List.of(new CardPort("HDMI",PortDirection.IN,1))));
                cards.add(0, new SchemaCard("Base",List.of(new CardPort("Ethernet",PortDirection.IN,1))));
                f.controller.setCards(cards);
                var panel = new SignalPortLegendPanel(f.model, f.sheet);
                assertEquals(0,panel.tabs.getSelectedIndex());
                assertEquals(2,panel.cardTable.getRowCount());
                for (int i = 0; i < 2; i++) {
                    String number = UiText.get("portLegend","card",i + 1);
                    assertTrue(panel.cardTable.getValueAt(i,0).toString().contains(number));
                    assertTrue(panel.table.getValueAt(i,1).toString().contains(number));
                }
                int before = f.model.undoDepth();
                panel.converters.doClick();
                select(panel.cardTable,0,1,1);
                select(panel.cardTable,1,1,2);
                assertTrue(panel.table.getValueAt(0,1).toString().startsWith("P1"));
                assertTrue(panel.table.getValueAt(0,2).toString().contains("P1 · CVT4K 1"));
                assertTrue(panel.table.getValueAt(1,2).toString().contains("CVT4K 2"));
                assertTrue(f.sheet.getSignalCardMappings().isEmpty());
                assertEquals(before,f.model.undoDepth());
                draw(panel, "cards-"+locale);
                panel.apply();
                assertEquals(before+1,f.model.undoDepth());
                assertEquals("CVT4K 1 P1", f.row().main());
                assertEquals("CVT4K 2 P1", f.row().backup());
                assertTrue(f.sheet.getSignalPortMappings().isEmpty());
                f.model.addSignalChain(4,false,List.of(f.screen.getCabinets().get(1).getId()));
                assertEquals("CVT4K 1 P1-2",f.row().main());
                panel = new SignalPortLegendPanel(f.model,f.sheet);
                panel.tabs.setSelectedIndex(1);
                panel.table.setValueAt(panel.choices(0).get(6),0,2);
                select(panel.table,1,2,1);
                draw(panel,"ports-"+locale);
                panel.apply();
                assertEquals("CVT4K 1 P2,7",f.row().main());
                assertTrue(f.row().backup().contains("Controller 1"));
                panel = new SignalPortLegendPanel(f.model,f.sheet);
                panel.tabs.setSelectedIndex(1);
                select(panel.table,0,2,0);
                select(panel.table,1,2,0);
                panel.apply();
                assertEquals("CVT4K 1 P1-2",f.row().main());
                assertEquals("CVT4K 2 P1",f.row().backup());
                f.model.undo();
                assertEquals("CVT4K 1 P2,7",f.row().main());
                f.model.redo();
                assertEquals("CVT4K 1 P1-2",f.row().main());
                f.model.flushPendingSave();
            } finally { UiText.initialize(previous); }
        });
    }

    @Test void sameCardBothRolesReopenCopyAndRefuseInvalidChoices() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            var f = new SignalPortLegendFixture(dir, false);
            var p = new SignalPortLegendPanel(f.model,f.sheet);
            p.converters.doClick();
            select(p.cardTable,0,1,1);
            p.apply();
            assertEquals("CVT4K 1 P1",f.row().main());
            assertEquals("CVT4K 1 P5",f.row().backup());
            var clone = f.model.duplicateSchemaSheet(f.sheet);
            assertNotEquals(f.sheet.getSignalCardMappings().getFirst().upstreamEdgeId(),
                    clone.getSignalCardMappings().getFirst().upstreamEdgeId());
            assertEquals(f.row(),f.model.signalPortLegendRows(f.scene,clone.getId()).getFirst());
            var copy = ProjectCopies.copyScene(f.scene,"Copy");
            f.model.getCurrentProject().getScenes().add(copy);
            assertEquals(f.row(),f.model.signalPortLegendRows(copy,copy.getSchemaSheets().stream()
                    .filter(s -> !s.getSignalCardMappings().isEmpty()).findFirst().orElseThrow().getId()).getFirst());
            f.model.flushPendingSave();
            var reopened = new AppModel(new WorkspaceStore(dir.resolve("workspace.json").toFile()));
            var scene = reopened.getProjects().getFirst().getScenes().getFirst();
            reopened.selectProject(reopened.getProjects().getFirst());reopened.selectScene(scene);
            assertEquals(f.row(),reopened.signalPortLegendRows(scene,f.sheet.getId()).getFirst());
            reopened.flushPendingSave();
            p.table.setValueAt(p.choices(0).get(4),0,2);
            int before=f.model.undoDepth();
            assertThrows(IllegalArgumentException.class,p::apply);
            assertEquals(before,f.model.undoDepth());
            f.scene.getSchemaEdges().clear();
            assertTrue(f.row().main().contains(UiText.get("portLegend","unavailable")));
            assertThrows(IllegalArgumentException.class, new SignalPortLegendPanel(f.model,f.sheet)::apply);
        });
    }

    @Test void directEndpointWinsOverBaseAndLegacyOutputOverridesAreRetained() {
        var f = new SignalPortLegendFixture(dir,false);
        f.distinctEndpoints();
        f.connectEndpoint(false,f.controllerNode,null,false);
        var plan=SignalPortLegend.cardPlan(f.model,f.scene,f.sheet.getId(),List.of(),List.of());
        var row=plan.rows().getFirst();
        var legacy=f.mapping(true,f.second,8);
        f.model.setSignalPortLegend(f.sheet,true,List.of(legacy),List.of(row.choices().getFirst().mapping(row.key(),List.of())));
        assertEquals("Controller 1 P1",f.row().main());
        assertEquals("CVT4K 2 P8",f.row().backup());
        f.model.flushPendingSave();
    }

    private static void draw(JComponent panel,String file) {
        if (System.getProperty("ave31.artifacts")==null) return;
        panel.setSize(930,440);layout(panel);
        var image = new BufferedImage(930,440,BufferedImage.TYPE_INT_RGB);
        var g=image.createGraphics();panel.printAll(g);g.dispose();
        try {
            var path=Files.createDirectories(Path.of(System.getProperty("ave31.artifacts")));
            ImageIO.write(image,"png",path.resolve(file+".png").toFile());
        } catch (Exception e) { throw new AssertionError(e); }
    }
}
