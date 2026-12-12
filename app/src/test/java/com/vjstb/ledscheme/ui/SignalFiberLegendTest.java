package com.vjstb.ledscheme.ui;

import com.vjstb.ledscheme.i18n.UiText;
import com.vjstb.ledscheme.model.*;
import com.vjstb.ledscheme.service.*;
import com.vjstb.ledscheme.settings.*;
import java.nio.file.Path;
import java.util.List;
import javax.swing.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import static org.junit.jupiter.api.Assertions.*;

class SignalFiberLegendTest {
    @TempDir Path dir;

    static List<SchemaCard> chassis(int count) {
        return List.of(new SchemaCard("Base",List.of(new CardPort("Genlock",PortDirection.OUT,1))),
                new SchemaCard("Input",List.of(new CardPort("HDMI",PortDirection.IN,1))),
                output(count), output(count));
    }
    static SchemaCard output(int count) {
        return new SchemaCard("Output",List.of(new CardPort("Ethernet",PortDirection.OUT,count),
                new CardPort("Fiber",PortDirection.OUT,2)));
    }

    private SignalPortLegendFixture fixture(int count) {
        var f = new SignalPortLegendFixture(dir, false);
        f.controller.setCards(chassis(count));
        f.controllerNode.setCards(chassis(count)); // mirror has independent IDs
        f.scene.getSchemaEdges().clear();
        var group = f.controllerNode.getCards().get(2).getPorts().get(1);
        for (var cvt : List.of(f.first, f.second)) {
            var input = new CardPort("Fiber", PortDirection.IN, 2);
            cvt.setCards(List.of(new SchemaCard("Converter",List.of(input,
                    new CardPort("Cat6/RJ45",PortDirection.OUT,count)))));
            if (cvt == f.first)
                f.model.addSchemaEdge(SchemaMode.SIGNAL, f.controllerNode.getId(),group.getId(),cvt.getId(),input.getId(),null);
            else f.model.addSchemaEdge(SchemaMode.SIGNAL, cvt.getId(),input.getId(),f.controllerNode.getId(),group.getId(),null);
        }
        f.chain.setPortNumber(f.controller.globalPortFor(0,count/2+1));
        f.chain.setBackupPortNumber(f.controller.globalPortFor(0,count));
        return f;
    }

    static void choose(SignalPortLegendPanel p, int row, SchemaNode cvt, int input) {
        var table = p.fiberTable;
        assertTrue(table.editCellAt(row,2));
        var combo = (JComboBox<?>)table.getEditorComponent();
        for (int i=0; i<combo.getItemCount(); i++)
            if (combo.getItemAt(i) instanceof SignalFiberLegend.Choice c
                    && c.mapping().converterNodeId().equals(cvt.getId()) && c.mapping().converterSocket()==input) {
                combo.setSelectedIndex(i);
                assertFalse(table.isEditing());
                return;
            }
        fail("Missing input " + input);
    }

    @ParameterizedTest @ValueSource(ints={16,20})
    void manualInputRebasesBothPathsAndCopiesTheDraft(int count) throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            var f = fixture(count);
            var p = new SignalPortLegendPanel(f.model,f.sheet);
            int before = f.model.undoDepth();
            p.converters.doClick();
            assertEquals(4,p.fiberTable.getRowCount());
            var plan = SignalPortLegend.cardPlan(f.model,f.scene,f.sheet.getId(),List.of(),List.of());
            assertEquals(2,plan.rows().get(0).choices().size());
            assertTrue(plan.rows().get(1).choices().isEmpty());
            assertTrue(plan.fibers().get(2).choices().isEmpty());
            assertTrue(p.table.getValueAt(0,1).toString().contains(UiText.get("portLegend","card",1)));
            assertTrue(p.fiberTable.getValueAt(1,0).toString().startsWith(UiText.get("portLegend","card",1)));
            assertTrue(p.fiberTable.getValueAt(1,1).toString().contains("Main + Backup"));
            p.cardTable.setValueAt(plan.rows().getFirst().choices().getFirst(),0,1);
            p.tabs.setSelectedIndex(1);
            choose(p,1,f.second,1);
            assertEquals(before,f.model.undoDepth());
            assertTrue(f.sheet.getSignalCardMappings().isEmpty());
            p.apply();
            assertEquals(before+1,f.model.undoDepth());
            assertEquals("CVT4K 2 P1", f.row().main());
            assertEquals("CVT4K 2 P"+count/2, f.row().backup());
            assertTrue(f.sheet.getSignalPortMappings().isEmpty());
            f.model.addSignalChain(f.controller.globalPortFor(0,count/2+2),false,List.of(f.screen.getCabinets().get(1).getId()));
            assertEquals("CVT4K 2 P1-2", f.row().main());
            var copy = ProjectCopies.copyScene(f.scene,"Copy");
            f.model.getCurrentProject().getScenes().add(copy);
            var copied = copy.getSchemaSheets().stream().filter(s -> !s.getSignalCardMappings().isEmpty()).findFirst().orElseThrow();
            assertEquals(f.row(),f.model.signalPortLegendRows(copy,copied.getId()).getFirst());
            var dup = f.model.duplicateSchemaSheet(f.sheet);
            assertEquals(f.row(),f.model.signalPortLegendRows(f.scene,dup.getId()).getFirst());
            f.model.selectSchemaSheet(f.sheet);
            var edit = new SignalPortLegendPanel(f.model,f.sheet);
            choose(edit,1,f.second,2);
            edit.apply();
            assertEquals("CVT4K 2 P"+(count/2+1)+"-"+(count/2+2),f.row().main());
            assertEquals("CVT4K 2 P"+count,f.row().backup());
            var pin = f.sheet.getSignalCardMappings().getFirst().fibers().getFirst();
            var canvas = new SchemaCanvasPanel(f.model,SchemaMode.SIGNAL,
                    new SettingsManager(new SettingsStore(dir.resolve("settings.json").toFile())));
            var edge = f.scene.getSchemaEdges().stream().filter(e -> e.getId().equals(pin.upstreamEdgeId())).findFirst().orElseThrow();
            assertEquals(1,canvas.content.edgeOrdinal(edge,edge.getFromPortId()));
            assertEquals(1,canvas.content.edgeOrdinal(edge,edge.getToPortId()));
            f.model.undo();
            assertEquals("CVT4K 2 P1-2",f.row().main());
            f.model.redo();
            assertEquals("CVT4K 2 P"+count,f.row().backup());
            f.model.flushPendingSave();
        });
    }

    @Test void expandingSmallConverterShowsSecondInputInOneUndo() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            var f = fixture(16);
            var p = new SignalPortLegendPanel(f.model,f.sheet);
            p.converters.doClick();
            choose(p,1,f.second,2);
            p.apply();
            var settings = new SettingsManager(new SettingsStore(dir.resolve("settings.json").toFile()));
            settings.activeProfile().setSchemaRenderMode(SchemaRenderMode.MODERN);
            var canvas = new SchemaCanvasPanel(f.model,SchemaMode.SIGNAL,settings);
            var edge = f.scene.getSchemaEdges().getLast();
            f.second.setWidth(300);
            f.second.setHeight(60);
            int depth = f.model.undoDepth();
            canvas.menus.applyGroupCollapsed(f.second,edge.getFromPortId(),false);
            assertEquals(depth+1,f.model.undoDepth());
            assertEquals(300,f.second.getWidth());
            assertTrue(f.second.getHeight()>60);
            assertEquals(1,canvas.pinFor(f.second,edge.getFromPortId(),edge).slotIndex());
            f.model.undo();
            assertEquals(60,OpticalRouting.node(f.scene,f.second.getId()).getHeight());
            f.model.flushPendingSave();
        });
    }

    @Test void groupedLinkAllowsTwoBanksByCardAndCanStillSplitBetweenConverters() {
        var f = fixture(16);
        f.scene.getSchemaEdges().getFirst().setWireCount(1);
        f.model.addSignalChain(f.controller.globalPortFor(0,1),false,List.of(f.screen.getCabinets().get(1).getId()));
        var plan = SignalPortLegend.cardPlan(f.model,f.scene,f.sheet.getId(),List.of(),List.of());
        var row = plan.rows().getFirst();
        var base = row.choices().getFirst().mapping(row.key(),List.of());
        f.model.setSignalPortLegend(f.sheet,true,List.of(),List.of(base));
        assertEquals("CVT4K 1 P1,9",f.row().main());
        assertEquals("CVT4K 1 P16",f.row().backup());
        var right = plan.fibers().get(1).choices().stream().filter(c -> c.mapping().converterNodeId().equals(f.second.getId())
                && c.mapping().converterSocket()==1).findFirst().orElseThrow().mapping();
        f.model.setSignalPortLegend(f.sheet,true,List.of(),List.of(base.withFibers(List.of(right))));
        assertTrue(f.row().main().contains("CVT4K 2 P1"));
        assertTrue(f.row().main().contains("CVT4K 1 P1"));
        assertEquals("CVT4K 2 P8",f.row().backup());
        f.model.flushPendingSave();
    }

    @ParameterizedTest @ValueSource(strings = {"ru","en"})
    void twoInputsOnOneDrawnLinkAreDistinctEvenWithOneCable(String language) throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            String previous = UiText.locale().getLanguage();
            UiText.initialize(language);
            try {
                var f = fixture(16);
                var edge = f.scene.getSchemaEdges().getFirst();
                edge.setWireCount(1);
                f.first.setLabel("CVT4k"); f.second.setLabel("CVT4k");
                var screen = f.model.addSchemaNode(SchemaMode.SIGNAL, SchemaNodeType.SCREEN,
                        f.screen.getName(), 480, 0, f.screen.getId());
                f.model.addSchemaEdge(SchemaMode.SIGNAL,screen.getId(),null,f.first.getId(),null,null);
                f.model.addSignalChain(f.controller.globalPortFor(0,1),false,List.of(f.screen.getCabinets().get(1).getId()));
                var p = new SignalPortLegendPanel(f.model,f.sheet);
                p.converters.doClick();
                choose(p,0,f.first,1);
                choose(p,1,f.first,2);
                assertTrue(p.fiberTable.getValueAt(1,2).toString().contains(f.screen.getName()));
                p.apply();
                assertEquals("CVT4k P1,9",f.row().main());
                assertEquals("CVT4k P16",f.row().backup());
                assertEquals(1,edge.getWireCount());
                var reopened = new SignalPortLegendPanel(f.model,f.sheet);
                choose(reopened,1,f.first,1);
                var error = assertThrows(IllegalArgumentException.class,reopened::apply);
                assertTrue(error.getMessage().contains("CVT4k"));
                assertTrue(error.getMessage().contains("Fiber 1"));
                assertEquals("CVT4k P16",f.row().backup());
                f.model.flushPendingSave();
            } finally { UiText.initialize(previous); }
        });
    }

    @Test void directPortWinsAndConflictsDoNotApply() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            var f = fixture(16);
            var p = new SignalPortLegendPanel(f.model,f.sheet);
            p.converters.doClick();
            choose(p,0,f.second,1);
            choose(p,1,f.second,1);
            int before = f.model.undoDepth();
            assertThrows(IllegalArgumentException.class,p::apply);
            assertEquals(before,f.model.undoDepth());
            choose(p,0,f.first,1);
            p.table.setValueAt(UiText.get("portLegend","direct"),1,2);
            p.apply();
            assertEquals("CVT4K 2 P1",f.row().main());
            assertEquals("Controller 1 P16",f.row().backup());
            p.table.setValueAt(UiText.get("portLegend","inherit"),1,2);
            p.apply();
            assertEquals("CVT4K 2 P8",f.row().backup());
            f.scene.getSchemaEdges().removeIf(e -> e.getFromNodeId().equals(f.second.getId()));
            var message = assertThrows(IllegalArgumentException.class, new SignalPortLegendPanel(f.model,f.sheet)::apply);
            assertEquals(UiText.get("portLegend","fiberMissing",p.fiberTable.getValueAt(1,0)),message.getMessage());
            assertTrue(f.row().main().contains(UiText.get("portLegend","unavailable")));
            f.model.flushPendingSave();
        });
    }
}
