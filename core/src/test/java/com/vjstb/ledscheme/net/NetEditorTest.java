package com.vjstb.ledscheme.net;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/** The designer's state: every operation it offers, with undo, and the free-editing rule (checking is separate). */
class NetEditorTest {
    private static NetEditor start() {
        return new NetEditor(new NetNode("window", "column", Map.of(), null, null, List.of()));
    }

    @Test
    void addsNodesIntoTheSelectedContainerAndSelectsThem() {
        var e = start();
        assertEquals(List.of(0), e.add("row"));
        // the new row is selected and is a container, so the next node goes inside it
        assertEquals(List.of(0, 0), e.add("button"));
        assertEquals(List.of(0, 1), e.add("text"));
        assertEquals("text", e.selected().type());
        assertEquals(2, e.root().children().get(0).children().size());
        assertNull(e.problem(), "a palette-built network is valid");
    }

    @Test
    void aLeafSelectionAddsItsNextSibling() {
        var e = start();
        e.add("row");
        e.add("button");
        e.select(List.of(0, 0));
        assertEquals(List.of(0, 1), e.add("text"));
        e.select(List.of(0, 0));
        assertEquals(List.of(0, 1), e.add("divider"), "after the selected node, not at the end");
        assertEquals("divider", e.root().children().get(0).children().get(1).type());
    }

    @Test
    void containersWithAFixedNumberOfChildrenAreNotOverfilled() {
        var e = start();
        e.add("split");
        // the split is selected but takes exactly two children: a new node goes beside it
        assertEquals(List.of(1), e.add("text"));
        e.select(List.of(0));
        e.select(List.of(0, 0));
        e.remove();
        assertEquals("spacer", e.root().children().get(0).children().get(0).type(), "a removed pane becomes a spacer");
        assertEquals(2, e.root().children().get(0).children().size());
        assertNull(e.problem());
    }

    @Test
    void removeDuplicateMoveAndWrap() {
        var e = start();
        e.add("text");
        e.add("button");
        e.add("divider");
        e.select(List.of(0));
        e.duplicate();
        assertEquals(4, e.root().children().size());
        assertEquals(List.of(1), e.selection());
        e.move(2);
        assertEquals(List.of(3), e.selection());
        assertEquals("text", e.selected().type());
        e.wrap("card");
        assertEquals("card", e.root().children().get(3).type());
        assertEquals("text", e.root().children().get(3).children().get(0).type());
        assertEquals(List.of(3, 0), e.selection());
        e.select(List.of(3));
        e.remove();
        assertEquals(3, e.root().children().size());
        assertNull(e.problem());
    }

    @Test
    void duplicatesGetTheirOwnIds() {
        var e = new NetEditor(new NetNode("window", "column", Map.of(), null, null,
                List.of(new NetNode("a", "text", Map.of("text", "x"), null, null, List.of()))));
        e.select(List.of(0));
        e.duplicate();
        var ids = NetCodec.ids(e.root());
        assertEquals(3, ids.size() + 0 == 3 ? 3 : 0);
        assertEquals(ids.size(), ids.stream().distinct().count(), "ids stay unique");
        assertNull(e.problem());
    }

    @Test
    void propertiesBindingsAndStyleAreOneUndoStepEach() {
        var e = start();
        e.add("button");
        e.setParam("label", "Go");
        e.setParam("command", "stage:power");
        e.setStyle("radius", 6);
        assertEquals("Go", e.selected().text("label"));
        assertEquals(6, e.selected().style().get("radius"));
        // binding replaces the constant, and a constant replaces the binding again
        e.setBind("label", "item.title");
        assertNull(e.selected().params().get("label"));
        assertEquals("item.title", e.selected().bind().get("label"));
        e.setParam("label", "Again");
        assertFalse(e.selected().bind().containsKey("label"));
        e.undo();
        assertEquals("item.title", e.selected().bind().get("label"));
        e.undo();
        assertEquals("Go", e.selected().text("label"));
        e.redo();
        assertEquals("item.title", e.selected().bind().get("label"));
        // setting the same value again is not a step
        e.setStyle("radius", 6);
        boolean before = e.canRedo();
        e.setStyle("radius", 6);
        assertEquals(before, e.canRedo());
    }

    @Test
    void editingIsFreeAndTheCheckIsSeparate() {
        var e = start();
        e.add("button");
        e.setParam("command", "rm -rf");
        assertNotNull(e.problem(), "the bad command is reported by the check, not refused while editing");
        assertTrue(e.problem().contains("net.children[0]"), "the report names the node");
        e.setParam("command", "stage:signal");
        assertNull(e.problem());
    }

    @Test
    void undoRestoresStructureAndSelection() {
        var e = start();
        e.add("row");
        e.add("text");
        assertTrue(e.canUndo());
        e.undo();
        assertEquals(0, e.root().children().get(0).children().size());
        e.undo();
        assertEquals(0, e.root().children().size());
        assertEquals(List.of(), e.selection());
        assertFalse(e.canUndo());
        e.redo();
        e.redo();
        assertEquals("text", e.selected().type());
        assertTrue(e.dirty());
        e.markSaved();
        assertFalse(e.dirty());
    }

    @Test
    void everyTypeOfThePaletteBuildsAValidNode() {
        for (String type : NetCodec.types()) {
            var e = start();
            e.add(type);
            assertNull(e.problem(), type + ": " + e.problem());
        }
    }

    @Test
    void listenersHearEveryChange() {
        var e = start();
        int[] count = {0};
        e.onChange(() -> count[0]++);
        e.add("text");
        e.setParam("text", "Hi");
        e.undo();
        e.select(List.of());
        assertEquals(4, count[0]);
    }

    @Test
    void theRootCannotBeRemovedAndOutlinePathsCoverEveryNode() {
        var e = start();
        e.add("row");
        e.add("text");
        e.select(List.of());
        e.remove();
        assertEquals(1, e.root().children().size());
        assertEquals(3, e.paths().size());
        assertEquals(List.of(List.of(), List.of(0), List.of(0, 0)), e.paths());
    }
}
