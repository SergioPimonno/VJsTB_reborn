package com.vjstb.ledscheme.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.vjstb.ledscheme.model.*;
import com.vjstb.ledscheme.store.WorkspaceStore;
import java.nio.file.Path;
import java.util.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import static org.junit.jupiter.api.Assertions.*;

class SignalOpticalBlockTest {
    @TempDir Path dir;

    @ParameterizedTest @ValueSource(ints = {8, 16, 40, 10, 20})
    void explicitBlockUsesEthernetNumbersAndDoesNotAddCapacity(int count) {
        var x = new SignalOpticalBlockFixture(dir, count); var f = x.f;
        int size = count % 8 == 0 ? 8 : 10;
        int start = count - size + 1;
        f.chain.setPortNumber(x.raw(start)); x.addMain(count, 1);
        var before = new ObjectMapper().valueToTree(f.scene);
        var block = SignalPortLegend.opticalBlock(f.model, f.scene, f.sheet.getId(), x.seed(false, start), List.of());
        assertEquals(2, block.assigned());
        assertTrue(block.from().endsWith("P" + start + "–" + count));
        assertEquals(Set.of(start, count), new HashSet<>(block.mappings().stream().map(SignalPortMapping::converterPort).toList()));
        assertEquals(before, new ObjectMapper().valueToTree(f.scene), "preparation is read-only");
        f.model.setSignalPortLegend(f.sheet, true, block.mappings());
        assertEquals(count, f.controller.effectiveEthernetPortCount());
        assertEquals(count + 2, f.controller.effectivePortCount(), "existing raw Fiber slots are unchanged");
        assertEquals("—", f.row().backup(), "unconnected optical duplicate is not a downstream backup");
        assertEquals(1, f.scene.getSchemaEdges().size(), "no fictitious optical duplicate link");
    }

    @Test void directPortInsideBlockIsPreservedAndDifferentBackupBlockIsIndependent() {
        var x = new SignalOpticalBlockFixture(dir, 16); var f = x.f;
        f.distinctEndpoints(); f.chain.setBackupPortNumber(x.raw(9));
        f.connectEndpoint(false, f.first, x.ethernet.getId(), false);
        f.connectEndpoint(true, f.controllerNode, f.controllerNode.getCards().get(0).getPorts().get(1).getId(), true);
        var block = SignalPortLegend.opticalBlock(f.model, f.scene, f.sheet.getId(), x.seed(false, 1), List.of());
        f.model.setSignalPortLegend(f.sheet, true, block.mappings());
        assertEquals("Converter A P1", f.row().main()); assertEquals("Controller 1 P9", f.row().backup());
        assertEquals("Main", f.model.converterModeLabel(f.scene, f.first));
        assertFalse(block.mappings().get(0).backup());
    }

    @Test void directMainInSameBlockIsSkipped() {
        var x = new SignalOpticalBlockFixture(dir, 8); var f = x.f;
        x.addMain(2, 1);
        var screenNode = f.model.addSchemaNode(SchemaMode.SIGNAL, SchemaNodeType.SCREEN, "Screen", 1, 1, f.screen.getId());
        f.model.addSchemaEdge(SchemaMode.SIGNAL, f.controllerNode.getId(), null, null,
                screenNode.getId(), null, f.screen.getCabinets().get(1).getId(), null);
        var block = SignalPortLegend.opticalBlock(f.model, f.scene, f.sheet.getId(), x.seed(false, 1), List.of());
        assertEquals(1, block.assigned());
        f.model.setSignalPortLegend(f.sheet, true, block.mappings());
        assertEquals("Controller 1 P2, Converter A P1", f.row().main());
    }

    @ParameterizedTest @ValueSource(strings = {"legacy", "multiSocket", "unknown", "network", "shifted", "conflict"})
    void ambiguousOrConflictingBlockNeverChangesExistingDraft(String damage) {
        var x = new SignalOpticalBlockFixture(dir, damage.equals("unknown") ? 12 : 16); var f = x.f;
        x.addMain(2, 1);
        var seed = x.seed(false, 1);
        List<SignalPortMapping> draft = new ArrayList<>(); draft.add(seed);
        switch (damage) {
            case "legacy" -> x.primary.setFromPortId(null);
            case "multiSocket" -> f.first.getCards().get(0).getPorts().get(0).setCount(2);
            case "network" -> f.first.getCards().get(0).getPorts().get(0).setRole(InterfaceRole.NETWORK);
            case "shifted" -> seed = new SignalPortMapping(seed.controllerId(), seed.sourcePortGroupId(), seed.sourcePort(),
                    false, seed.upstreamEdgeId(), seed.converterNodeId(), seed.converterPortGroupId(), 2);
            case "conflict" -> draft.add(new SignalPortMapping(seed.controllerId(), seed.sourcePortGroupId(), 2,
                    false, seed.upstreamEdgeId(), seed.converterNodeId(), seed.converterPortGroupId(), 7));
            default -> { }
        }
        var before = List.copyOf(draft); var chosen = seed;
        assertThrows(IllegalArgumentException.class,
                () -> SignalPortLegend.opticalBlock(f.model, f.scene, f.sheet.getId(), chosen, draft));
        assertEquals(before, draft); assertFalse(f.sheet.isConverterPortLegend());
    }

    @Test void opticalAliasDoesNotCreateBackupAndCannotDoubleAssignPhysicalOutput() {
        var x = new SignalOpticalBlockFixture(dir, 16); var f = x.f;
        f.distinctEndpoints();
        var alias = f.model.addSchemaEdge(SchemaMode.SIGNAL, f.controllerNode.getId(), x.controllerAlias.getId(),
                f.first.getId(), x.converterAlias.getId(), "OPT3 Backup");
        alias.setDashed(true);
        var block = SignalPortLegend.opticalBlock(f.model, f.scene, f.sheet.getId(), x.seed(false, 1), List.of());
        f.model.setSignalPortLegend(f.sheet, true, block.mappings());
        assertEquals("Main", f.model.converterModeLabel(f.scene, f.first));
        assertEquals("—", f.row().backup());
        f.chain.setBackupPortNumber(x.raw(9));
        f.connectEndpoint(true, f.first, x.ethernet.getId(), true);
        var backup = new SignalPortMapping(f.controller.getId(), x.seed(false, 1).sourcePortGroupId(), 9,
                true, alias.getId(), f.first.getId(), x.ethernet.getId(), 1);
        var duplicate = backup;
        assertThrows(IllegalArgumentException.class,
                () -> f.model.setSignalPortLegend(f.sheet, true, List.of(block.mappings().get(0), duplicate)));
        backup = new SignalPortMapping(backup.controllerId(), backup.sourcePortGroupId(), 9, true,
                alias.getId(), backup.converterNodeId(), backup.converterPortGroupId(), 9);
        f.model.setSignalPortLegend(f.sheet, true, List.of(block.mappings().get(0), backup));
        assertEquals("Converter A P9", f.row().backup());
        assertNull(f.model.converterModeLabel(f.scene, f.first), "two downstream roles, not two optical aliases");
    }

    @Test void saveReopenCopyAndUndoUseExistingStablePortMappingContract() {
        var x = new SignalOpticalBlockFixture(dir, 16); var f = x.f;
        x.addMain(8, 1);
        var block = SignalPortLegend.opticalBlock(f.model, f.scene, f.sheet.getId(), x.seed(false, 1), List.of());
        int depth = f.model.undoDepth();
        f.model.setSignalPortLegend(f.sheet, true, block.mappings());
        assertEquals(depth + 1, f.model.undoDepth());
        var reopened = new AppModel(new WorkspaceStore(dir.resolve("workspace.json").toFile()));
        var project = reopened.getWorkspace().getProjects().get(0); var scene = project.getScenes().get(0);
        reopened.selectProject(project); reopened.selectScene(scene);
        assertEquals(f.row(), reopened.signalPortLegendRows(scene).get(0));
        var copy = reopened.duplicateSchemaSheet(reopened.currentSchemaSheet(SchemaMode.SIGNAL));
        assertEquals(f.row(), reopened.signalPortLegendRows(scene, copy.getId()).get(0));
        f.model.undo(); assertEquals("Controller 1 P1,8", f.row().main());
    }

    @Test void severalCardsAndSplitEthernetGroupsUseTheSelectedFrozenPool() {
        var x = new SignalOpticalBlockFixture(dir, 8); var f = x.f;
        var left = new CardPort("RJ45", PortDirection.OUT, 4);
        var right = new CardPort("Ethernet", PortDirection.OUT, 4);
        var second = new SchemaCard("Selected card", List.of(left, new CardPort("Fiber", PortDirection.OUT, 2), right));
        f.controller.setCards(new ArrayList<>(f.controller.getCards())); f.controller.getCards().add(second);
        f.chain.setPortNumber(f.controller.globalPortFor(1, 1));
        f.model.addSignalChain(f.controller.globalPortFor(1, 8), false, List.of(f.screen.getCabinets().get(1).getId()));
        var source = SignalPortLegend.source(f.controller, f.chain.getPortNumber(), false);
        var seed = SignalPortLegend.outputs(f.model, f.scene, f.sheet.getId(), source).stream()
                .filter(o -> o.port() == 1).findFirst().orElseThrow().mapping(source);
        var block = SignalPortLegend.opticalBlock(f.model, f.scene, f.sheet.getId(), seed, List.of());
        assertEquals(2, block.assigned());
        assertEquals(Set.of(left.getId(), right.getId()), new HashSet<>(block.mappings().stream()
                .map(SignalPortMapping::sourcePortGroupId).toList()));
        assertEquals(List.of(1, 8), block.mappings().stream().map(SignalPortMapping::converterPort).toList());
        assertEquals(16, f.controller.effectiveEthernetPortCount());
    }

    @Test void explicitlyDeclaredCvt4kSBlocksWorkWithoutDrawingOpt3OrOpt4() {
        // Engineer-declared wiring from CVT4K-S V1.0.6 p.3, not model-name recognition.
        var x = new SignalOpticalBlockFixture(dir, 16); var f = x.f;
        f.first.setLabel("CVT4K-S 1");
        x.addMain(8, 1); x.addMain(9, 2); x.addMain(16, 3);
        var opt2 = f.model.addSchemaEdge(SchemaMode.SIGNAL, f.controllerNode.getId(), x.controllerAlias.getId(),
                f.first.getId(), x.converterAlias.getId(), "OPT2");
        x.primary.setLabel("OPT1");
        var first = SignalPortLegend.opticalBlock(f.model, f.scene, f.sheet.getId(), x.seed(false, 1), List.of());
        var source9 = SignalPortLegend.source(f.controller, x.raw(9), false);
        var seed9 = SignalPortLegend.outputs(f.model, f.scene, f.sheet.getId(), source9).stream()
                .filter(o -> o.edgeId().equals(opt2.getId()) && o.port() == 9).findFirst().orElseThrow().mapping(source9);
        var second = SignalPortLegend.opticalBlock(f.model, f.scene, f.sheet.getId(), seed9, first.mappings());
        var nodes = new ObjectMapper().valueToTree(f.scene.getSchemaNodes());
        var edges = new ObjectMapper().valueToTree(f.scene.getSchemaEdges());
        f.model.setSignalPortLegend(f.sheet, true, second.mappings());
        assertEquals("CVT4K-S 1 P1,8-9,16", f.row().main());
        assertEquals("—", f.row().backup());
        assertEquals(2, f.scene.getSchemaEdges().size());
        assertEquals(nodes, new ObjectMapper().valueToTree(f.scene.getSchemaNodes()));
        assertEquals(edges, new ObjectMapper().valueToTree(f.scene.getSchemaEdges()));
    }

    @Test void backupBlockAssignmentPreservesMainAndDoesNotNeedAnOpticalDuplicate() {
        var x = new SignalOpticalBlockFixture(dir, 16); var f = x.f;
        f.distinctEndpoints(); f.chain.setBackupPortNumber(x.raw(9));
        f.connectEndpoint(false, f.controllerNode, null, false);
        f.connectEndpoint(true, f.first, x.ethernet.getId(), false);
        var block = SignalPortLegend.opticalBlock(f.model, f.scene, f.sheet.getId(), x.seed(true, 9), List.of());
        assertEquals(1, block.assigned()); assertTrue(block.mappings().get(0).backup());
        f.model.setSignalPortLegend(f.sheet, true, block.mappings());
        assertEquals("Controller 1 P1", f.row().main()); assertEquals("Converter A P9", f.row().backup());
        assertEquals("Backup", f.model.converterModeLabel(f.scene, f.first));
    }
}
