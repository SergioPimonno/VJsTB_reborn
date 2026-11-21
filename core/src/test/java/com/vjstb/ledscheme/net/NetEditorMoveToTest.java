package com.vjstb.ledscheme.net;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.List;
import org.junit.jupiter.api.Test;

/** Drag and drop in the designer: a node moves to another place or container, ids stay, undo brings it back. */
class NetEditorMoveToTest {
    private static NetEditor editor() throws Exception {
        return new NetEditor(NetCodec.parse(new ObjectMapper().readTree("""
                {"type":"column","children":[
                  {"type":"row","id":"a","children":[
                    {"type":"button","id":"b1","params":{"label":"1"}},
                    {"type":"button","id":"b2","params":{"label":"2"}},
                    {"type":"button","id":"b3","params":{"label":"3"}}]},
                  {"type":"row","id":"c","children":[]},
                  {"type":"split","id":"s","params":{"axis":"horizontal"},"children":[
                    {"type":"text","id":"t1","params":{"text":"x"}},
                    {"type":"text","id":"t2","params":{"text":"y"}}]}]}""")));
    }

    private static List<String> ids(NetNode n) {
        return n.children().stream().map(NetNode::id).toList();
    }

    @Test
    void reorderWithinAContainer() throws Exception {
        var e = editor();
        assertTrue(e.moveTo(List.of(0, 0), List.of(0), 3)); // first button to the end
        assertEquals(List.of("b2", "b3", "b1"), ids(e.root().children().get(0)));
        assertTrue(e.moveTo(List.of(0, 2), List.of(0), 0)); // and back to the front
        assertEquals(List.of("b1", "b2", "b3"), ids(e.root().children().get(0)));
    }

    @Test
    void intoAnotherContainerAndUndo() throws Exception {
        var e = editor();
        assertTrue(e.moveTo(List.of(0, 1), List.of(1), 0));
        assertEquals(List.of("b1", "b3"), ids(e.root().children().get(0)));
        assertEquals(List.of("b2"), ids(e.root().children().get(1)));
        e.undo();
        assertEquals(List.of("b1", "b2", "b3"), ids(e.root().children().get(0)));
        assertTrue(ids(e.root().children().get(1)).isEmpty());
    }

    @Test
    void aSiblingAfterTheMovedNodeKeepsItsPlaceWhenTheTargetIsBehindIt() throws Exception {
        var e = editor();
        // move the first row (index 0) into the second row (index 1): the target path shifts down by one
        assertTrue(e.moveTo(List.of(0), List.of(1), 0));
        assertEquals(List.of("c", "s"), ids(e.root()));
        assertEquals(List.of("a"), ids(e.root().children().get(0)));
    }

    @Test
    void refusedMoves() throws Exception {
        var e = editor();
        assertFalse(e.moveTo(List.of(0), List.of(0, 1), 0), "into itself");
        assertFalse(e.moveTo(List.of(0, 0), List.of(0, 1), 0), "into a button, which is not a container");
        assertFalse(e.moveTo(List.of(), List.of(0), 0), "the root cannot move");
        assertNull(NetCodec.problem(e.root()));
    }

    @Test
    void intoAFixedContainerTradesPlaces() throws Exception {
        var e = editor();
        assertTrue(e.moveTo(List.of(0, 0), List.of(2), 0)); // button into the split: trades with its first child
        assertEquals(List.of("b1", "t2"), ids(e.root().children().get(2)));
        assertEquals("t1", e.root().children().get(0).children().get(0).id(), "the displaced child takes the old place");
        assertNull(NetCodec.problem(e.root()));
    }

    @Test
    void intoARepeaterTakesTheSpacerSlot() throws Exception {
        var e = new NetEditor(NetCodec.parse(new ObjectMapper().readTree("""
                {"type":"column","children":[
                  {"type":"button","id":"b","params":{"label":"x"}},
                  {"type":"repeat","id":"r","params":{"over":"ui.stages"},"children":[{"type":"spacer","id":"sp"}]}]}""")));
        assertTrue(e.moveTo(List.of(0), List.of(1), 0));
        assertEquals(List.of("r"), ids(e.root()));
        assertEquals(List.of("b"), ids(e.root().children().get(0)));
    }

    @Test
    void leavingAFixedContainerLeavesASpacer() throws Exception {
        var e = editor();
        assertTrue(e.moveTo(List.of(2, 0), List.of(1), 0));
        assertEquals(List.of("t1"), ids(e.root().children().get(1)));
        assertEquals("spacer", e.root().children().get(2).children().get(0).type());
        assertNull(NetCodec.problem(e.root()));
    }
}
