package com.vjstb.ledscheme.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.vjstb.ledscheme.i18n.UiText;
import com.vjstb.ledscheme.model.*;
import com.vjstb.ledscheme.store.WorkspaceStore;
import java.nio.file.Path;
import java.util.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import static org.junit.jupiter.api.Assertions.*;

class SignalPortLegendTest {
    @TempDir Path dir;

    @Test void oldProjectAndConnectedButUnmappedPortsKeepControllerNumbers() throws Exception {
        var f = new SignalPortLegendFixture(dir, false);
        SchemaSheet legacy = new ObjectMapper().readValue("{\"name\":\"Old\",\"mode\":\"SIGNAL\"}", SchemaSheet.class);
        assertFalse(legacy.isConverterPortLegend()); assertTrue(legacy.getSignalPortMappings().isEmpty());
        assertEquals("Controller 1 P1", f.row().main()); assertEquals("Controller 1 P5", f.row().backup());
        f.model.setSignalPortLegend(f.sheet, true, List.of());
        assertEquals("Controller 1 P1", f.row().main(), "neither name, wire count nor coincident port number is a map");
        assertEquals("Controller 1 P5", f.row().backup());
    }

    @Test void twoConvertersAndMainBackupHaveIndependentNonCoincidentNumbers() {
        var f = new SignalPortLegendFixture(dir, true);
        var chains = new ObjectMapper().valueToTree(f.scene.getSignalChains());
        var controllers = new ObjectMapper().valueToTree(f.screen.getControllers());
        f.model.setSignalPortLegend(f.sheet, true, List.of(f.mapping(false, f.first, 7), f.mapping(true, f.second, 2)));
        assertEquals("CVT4K 1 P7", f.row().main()); assertEquals("CVT4K 2 P2", f.row().backup());
        assertEquals(chains, new ObjectMapper().valueToTree(f.scene.getSignalChains()));
        assertEquals(controllers, new ObjectMapper().valueToTree(f.screen.getControllers()));
        f.model.setSignalPortLegend(f.sheet, false, f.sheet.getSignalPortMappings());
        assertEquals("Controller 1 P1", f.row().main()); assertEquals("Controller 1 P1", f.row().backup());
        f.model.undo(); assertEquals("CVT4K 1 P7", f.row().main());
    }

    @Test void directAndConvertedChainsShareScreenAndRangesUseOutputPorts() {
        var f = new SignalPortLegendFixture(dir, false);
        List<SignalPortMapping> mappings = new ArrayList<>();
        mappings.add(f.mapping(false, f.first, 4));
        for (int p = 2; p <= 4; p++) {
            f.model.addSignalChain(p, false, List.of(f.screen.getCabinets().get(p - 1).getId()));
            if (p < 4) {
                var src = SignalPortLegend.source(f.controller, p, false);
                mappings.add(SignalPortLegend.outputs(f.model, f.scene, f.sheet.getId(), f.controller.getId()).stream()
                        .filter(o -> o.nodeId().equals(f.first.getId()) && o.port() == src.port() + 3)
                        .findFirst().orElseThrow().mapping(src));
            }
        }
        f.model.setSignalPortLegend(f.sheet, true, mappings);
        assertEquals("Controller 1 P4, CVT4K 1 P4-6", f.row().main());
        assertEquals("Controller 1 P5", f.row().backup());
    }

    @Test void sameControllerPortCanHaveDifferentMainAndBackupDeclarations() {
        var f = new SignalPortLegendFixture(dir, false);
        f.chain.setBackupPortNumber(1);
        f.model.setSignalPortLegend(f.sheet, true, List.of(f.mapping(false, f.first, 3), f.mapping(true, f.second, 8)));
        assertEquals("CVT4K 1 P3", f.row().main()); assertEquals("CVT4K 2 P8", f.row().backup());
    }

    @Test void explicitGroupIsRequiredAndGroupLocalNumbersRemainDistinct() {
        var f = new SignalPortLegendFixture(dir, false);
        f.first.getCards().get(0).setPorts(new ArrayList<>(f.first.getCards().get(0).getPorts()));
        f.first.getCards().get(0).getPorts().add(new CardPort("RJ45", PortDirection.OUT, 8));
        List<SignalPortLegend.Output> choices = SignalPortLegend.outputs(f.model, f.scene, f.sheet.getId(), f.controller.getId())
                .stream().filter(o -> o.nodeId().equals(f.first.getId()) && o.port() == 1).toList();
        assertEquals(2, choices.size());
        var mapping = choices.get(1).mapping(SignalPortLegend.source(f.controller, 1, false));
        f.model.setSignalPortLegend(f.sheet, true, List.of(mapping));
        assertTrue(f.row().main().contains("группа 3 (RJ45) P1"), f.row().main());
        assertFalse(f.row().main().contains("P9"));
    }

    @ParameterizedTest @ValueSource(strings = {"edge", "node", "group", "port", "socket", "direction", "wrongController", "sheet"})
    void incompleteOrRemovedTopologyIsVisibleAndRejectedOnApply(String damage) {
        var f = new SignalPortLegendFixture(dir, false);
        SignalPortMapping mapping = f.mapping(false, f.first, 7);
        f.model.setSignalPortLegend(f.sheet, true, List.of(mapping));
        SchemaEdge edge = f.scene.getSchemaEdges().stream().filter(e -> e.getId().equals(mapping.upstreamEdgeId())).findFirst().orElseThrow();
        CardPort output = f.first.getCards().get(0).getPorts().get(1);
        switch (damage) {
            case "edge" -> f.scene.getSchemaEdges().remove(edge);
            case "node" -> f.scene.getSchemaNodes().remove(f.first);
            case "group" -> output.setId("different-group");
            case "port" -> output.setCount(3);
            case "socket" -> edge.setToPortId("missing-input");
            case "direction" -> edge.setToPortId(output.getId());
            case "wrongController" -> f.controllerNode.setControllerInstanceRefId("not-this-controller");
            case "sheet" -> edge.setSheetId(f.model.addSchemaSheet(SchemaMode.SIGNAL, "Other").getId());
            default -> fail();
        }
        assertTrue(f.row().main().contains(UiText.get("portLegend", "unavailable")), f.row().main());
        assertFalse(f.row().main().contains("CVT4K"));
        int depth = f.model.undoDepth();
        assertThrows(IllegalArgumentException.class, () -> f.model.setSignalPortLegend(f.sheet, true, List.of(mapping)));
        assertEquals(depth, f.model.undoDepth());
        f.model.setSignalPortLegend(f.sheet, false, List.of(mapping));
        assertEquals("Controller 1 P1", f.row().main(), "controller mode remains available even with stale mappings");
    }

    @Test void duplicateSourceOrDestinationCannotBeGuessed() {
        var f = new SignalPortLegendFixture(dir, false);
        var main = f.mapping(false, f.first, 1);
        for (var invalid : List.of(List.of(main, f.mapping(false, f.second, 2)),
                List.of(main, f.mapping(true, f.first, 1)))) {
            assertThrows(IllegalArgumentException.class, () -> f.model.setSignalPortLegend(f.sheet, true, invalid));
            f.sheet.setConverterPortLegend(true); f.sheet.setSignalPortMappings(invalid); // malformed imported JSON
            assertTrue(f.row().main().contains(UiText.get("portLegend", "unavailable")));
        }
    }

    @Test void multiplePhysicalLinksAreOfferedSeparatelyAndDoNotCreateMappings() {
        var f = new SignalPortLegendFixture(dir, true);
        int count = SignalPortLegend.outputs(f.model, f.scene, f.sheet.getId(), f.controller.getId()).size();
        var explicit = f.model.addSchemaEdge(SchemaMode.SIGNAL, f.controllerNode.getId(),
                f.controllerNode.getCards().get(0).getPorts().get(0).getId(), f.first.getId(),
                f.first.getCards().get(0).getPorts().get(0).getId(), "Second optical path");
        var options = SignalPortLegend.outputs(f.model, f.scene, f.sheet.getId(), f.controller.getId());
        assertEquals(count + 8, options.size());
        assertEquals(3, options.stream().map(SignalPortLegend.Output::edgeId).distinct().count());
        assertTrue(options.stream().filter(o -> o.edgeId().equals(explicit.getId()))
                .allMatch(o -> o.label().contains("Fiber") && o.label().contains("Second optical path")));
        f.model.setSignalPortLegend(f.sheet, true, List.of());
        assertEquals("Controller 1 P1", f.row().main());
    }

    @Test void settingPersistsAndCopiesRemapReferencesAndUndoIsSingleStep() throws Exception {
        var f = new SignalPortLegendFixture(dir, true);
        int before = f.model.undoDepth();
        var maps = List.of(f.mapping(false, f.first, 7), f.mapping(true, f.second, 2));
        f.model.setSignalPortLegend(f.sheet, true, maps);
        assertEquals(before + 1, f.model.undoDepth());
        var reopened = new AppModel(new WorkspaceStore(dir.resolve("workspace.json").toFile()));
        var project = reopened.getWorkspace().getProjects().get(0); var scene = project.getScenes().get(0);
        reopened.selectProject(project); reopened.selectScene(scene);
        assertEquals(f.row(), reopened.signalPortLegendRows(scene).get(0));
        var sheetCopy = f.model.duplicateSchemaSheet(f.sheet);
        assertEquals(f.row(), f.model.signalPortLegendRows(f.scene, sheetCopy.getId()).get(0));
        assertNotEquals(maps.get(0).converterNodeId(), sheetCopy.getSignalPortMappings().get(0).converterNodeId());
        assertNotEquals(maps.get(0).upstreamEdgeId(), sheetCopy.getSignalPortMappings().get(0).upstreamEdgeId());
        var sceneCopy = f.model.duplicateScene(f.scene, f.model.getCurrentProject(), "Copied");
        assertEquals(f.row(), f.model.signalPortLegendRows(sceneCopy, sceneCopy.getSchemaSheets().stream()
                .filter(s -> s.getMode() == SchemaMode.SIGNAL).findFirst().orElseThrow().getId()).get(0));
        reopened.setSignalPortLegend(reopened.currentSchemaSheet(SchemaMode.SIGNAL), false, maps);
        reopened.undo(); assertEquals("CVT4K 1 P7", reopened.signalPortLegendRows(scene).get(0).main());
        f.model.selectScene(f.scene);
        // Independent, fresh one-step undo check, with no copy operations above it.
        f.model.setSignalPortLegend(f.sheet, false, maps);
        f.model.undo(); assertEquals("CVT4K 1 P7", f.row().main());
    }

    @Test void reorderingCardsUsesStableGroupIdsAndOtherSheetsStayIndependent() {
        var f = new SignalPortLegendFixture(dir, true);
        var maps = List.of(f.mapping(false, f.first, 7), f.mapping(true, f.second, 2));
        f.model.setSignalPortLegend(f.sheet, true, maps);
        Collections.swap(f.controller.getCards(), 0, 1);
        assertEquals("Controller 1 P1", f.row().main(), "card B now owns raw 3; old card A mapping must not follow its index");
        var other = f.model.addSchemaSheet(SchemaMode.SIGNAL, "Direct");
        assertEquals("Controller 1 P1", f.model.signalPortLegendRows(f.scene, other.getId()).get(0).main());
    }

    @ParameterizedTest @ValueSource(booleans = {false, true})
    void explicitDirectMainRejectsConverterWhileBackupKeepsItsOwnPath(boolean reverse) throws Exception {
        var f = new SignalPortLegendFixture(dir, true);
        f.distinctEndpoints();
        var main = f.mapping(false, f.first, 7);
        var backup = f.mapping(true, f.second, 2);
        f.model.setSignalPortLegend(f.sheet, true, List.of(main, backup));
        String mirrored = f.controllerNode.getCards().get(0).getPorts().get(1).getId();
        assertNotEquals(main.sourcePortGroupId(), mirrored, "node groups are not the frozen instance groups");
        f.connectEndpoint(false, f.controllerNode, mirrored, reverse);
        f.connectEndpoint(true, f.second, backup.converterPortGroupId(), !reverse);
        assertTrue(SignalPortLegend.outputs(f.model, f.scene, f.sheet.getId(), SignalPortLegend.source(main)).isEmpty());
        assertFalse(SignalPortLegend.valid(f.model, f.scene, f.sheet.getId(), main, List.of(main, backup)));
        assertTrue(f.row().main().startsWith("Controller 1 Карта 1 P1 ["), f.row().main());
        assertFalse(f.row().main().contains("CVT"), "a stale declaration cannot override a direct screen edge");
        assertEquals("CVT4K 2 P2", f.row().backup());
        int depth = f.model.undoDepth();
        assertThrows(IllegalArgumentException.class, () -> f.model.setSignalPortLegend(f.sheet, true, List.of(main, backup)));
        assertEquals(depth, f.model.undoDepth());
        f.model.setSignalPortLegend(f.sheet, true, List.of(backup));
        assertEquals("Controller 1 P1", f.row().main());
        assertEquals("CVT4K 2 P2", f.row().backup());
        var reopened = new AppModel(new WorkspaceStore(dir.resolve("workspace.json").toFile()));
        var project = reopened.getWorkspace().getProjects().get(0);
        var scene = project.getScenes().get(0);
        reopened.selectProject(project); reopened.selectScene(scene);
        assertEquals(f.row(), reopened.signalPortLegendRows(scene).get(0));
        f.model.undo();
        assertFalse(f.row().main().contains("CVT"), "undo restores the declaration, not permission to override topology");
    }

    @Test void converterEndpointRestrictsNodeAndExactGroupButDoesNotGuessIndividualPort() {
        var f = new SignalPortLegendFixture(dir, false);
        f.distinctEndpoints();
        var wrongConverter = f.mapping(false, f.second, 1);
        var wrongGroup = f.mapping(false, f.first, 1);
        var ethernet = new CardPort("RJ45", PortDirection.OUT, 8);
        f.first.getCards().get(0).setPorts(new ArrayList<>(f.first.getCards().get(0).getPorts()));
        f.first.getCards().get(0).getPorts().add(ethernet);
        f.connectEndpoint(false, f.first, ethernet.getId(), true);
        f.connectEndpoint(true, f.second, f.mapping(true, f.second, 2).converterPortGroupId(), false);
        var source = SignalPortLegend.source(wrongGroup);
        var choices = SignalPortLegend.outputs(f.model, f.scene, f.sheet.getId(), source);
        assertEquals(8, choices.size(), "the group edge does not identify any one of its eight outputs");
        assertTrue(choices.stream().allMatch(o -> o.nodeId().equals(f.first.getId()) && o.groupId().equals(ethernet.getId())));
        for (var wrong : List.of(wrongConverter, wrongGroup))
            assertThrows(IllegalArgumentException.class, () -> f.model.setSignalPortLegend(f.sheet, true, List.of(wrong)));
        var chosen = choices.stream().filter(o -> o.port() == 7).findFirst().orElseThrow().mapping(source);
        f.model.setSignalPortLegend(f.sheet, true, List.of(chosen, f.mapping(true, f.second, 2)));
        assertTrue(f.row().main().contains("CVT4K 1 / Карта 1, группа 3 (RJ45) P7"), f.row().main());
        assertEquals("CVT4K 2 P2", f.row().backup());
    }

    @Test void identicalSourceNumbersInMainAndBackupDoNotMixEndpointRoles() {
        var f = new SignalPortLegendFixture(dir, false);
        f.distinctEndpoints(); f.chain.setBackupPortNumber(1);
        var main = f.mapping(false, f.first, 7);
        var backup = f.mapping(true, f.second, 2);
        f.connectEndpoint(false, f.first, main.converterPortGroupId(), false);
        f.connectEndpoint(true, f.controllerNode, null, true);
        assertFalse(SignalPortLegend.outputs(f.model, f.scene, f.sheet.getId(), SignalPortLegend.source(main)).isEmpty());
        assertTrue(SignalPortLegend.outputs(f.model, f.scene, f.sheet.getId(), SignalPortLegend.source(backup)).isEmpty());
        assertThrows(IllegalArgumentException.class, () -> f.model.setSignalPortLegend(f.sheet, true, List.of(main, backup)));
        f.model.setSignalPortLegend(f.sheet, true, List.of(main));
        assertEquals("CVT4K 1 P7", f.row().main()); assertEquals("Controller 1 P1", f.row().backup());
    }

    @ParameterizedTest @ValueSource(strings = {"wholeScreen", "sameEndpoint", "otherSheet", "interiorUnit",
            "unknownGroup", "conflictingEdges", "wrongScreen", "unknownUnit"})
    void incompleteOrAmbiguousDownstreamKeepsExplicitDeclarationWithoutGuessing(String shape) {
        var f = new SignalPortLegendFixture(dir, false);
        if (!shape.equals("sameEndpoint")) f.distinctEndpoints();
        var main = f.mapping(false, f.first, 7);
        var backup = f.mapping(true, f.second, 2);
        var edge = f.connectEndpoint(false, f.controllerNode, null, false);
        switch (shape) {
            case "wholeScreen" -> edge.setToCabinetInstanceId(null);
            case "sameEndpoint" -> { }
            case "otherSheet" -> edge.setSheetId(f.model.addSchemaSheet(SchemaMode.SIGNAL, "Other").getId());
            case "interiorUnit" -> edge.setToCabinetInstanceId(f.screen.getCabinets().get(1).getId());
            case "unknownGroup" -> edge.setFromPortId("not-a-socket");
            case "conflictingEdges" -> f.connectEndpoint(false, f.first, main.converterPortGroupId(), true);
            case "wrongScreen" -> f.scene.getSchemaNodes().stream().filter(n -> n.getId().equals(edge.getToNodeId()))
                    .findFirst().orElseThrow().setScreenRefId("not-this-screen");
            case "unknownUnit" -> {
                f.chain.setCabinetInstanceIds(List.of("deleted-unit", f.screen.getCabinets().get(3).getId()));
                edge.setToCabinetInstanceId("deleted-unit");
            }
            default -> fail();
        }
        assertEquals(16, SignalPortLegend.outputs(f.model, f.scene, f.sheet.getId(), SignalPortLegend.source(main)).size());
        f.model.setSignalPortLegend(f.sheet, true, List.of(main, backup));
        assertEquals("CVT4K 1 P7", f.row().main()); assertEquals("CVT4K 2 P2", f.row().backup());
    }

    @Test void downstreamGroupWithoutSocketNumberStillAllowsExplicitPortButNotAnotherConverter() {
        var f = new SignalPortLegendFixture(dir, false);
        f.distinctEndpoints();
        var main = f.mapping(false, f.first, 7);
        var other = f.mapping(false, f.second, 7);
        f.connectEndpoint(false, f.first, null, false);
        assertThrows(IllegalArgumentException.class, () -> f.model.setSignalPortLegend(f.sheet, true, List.of(other)));
        f.model.setSignalPortLegend(f.sheet, true, List.of(main));
        assertEquals("CVT4K 1 P7", f.row().main());
    }

    @Test void opticalRedundancyDoesNotPermitTwoDeclarationsOfSameEthernetOutput() {
        var f = new SignalPortLegendFixture(dir, false);
        f.distinctEndpoints();
        var opt1 = new CardPort("Fiber", PortDirection.IN, 1);
        var opt3 = new CardPort("Fiber", PortDirection.IN, 1);
        var ethernet = new CardPort("Ethernet", PortDirection.OUT, 8);
        f.first.setCards(List.of(new SchemaCard("CVT4K", List.of(opt1, opt3, ethernet))));
        var link1 = f.model.addSchemaEdge(SchemaMode.SIGNAL, f.controllerNode.getId(), null,
                f.first.getId(), opt1.getId(), "OPT1");
        var link3 = f.model.addSchemaEdge(SchemaMode.SIGNAL, f.controllerNode.getId(), null,
                f.first.getId(), opt3.getId(), "OPT3");
        f.connectEndpoint(false, f.first, ethernet.getId(), false);
        f.connectEndpoint(true, f.first, ethernet.getId(), true);
        var choices = SignalPortLegend.outputs(f.model, f.scene, f.sheet.getId(), f.controller.getId());
        var main = choices.stream().filter(o -> o.edgeId().equals(link1.getId()) && o.port() == 7)
                .findFirst().orElseThrow().mapping(SignalPortLegend.source(f.controller, 1, false));
        var backup = choices.stream().filter(o -> o.edgeId().equals(link3.getId()) && o.port() == 7)
                .findFirst().orElseThrow().mapping(SignalPortLegend.source(f.controller, 5, true));
        assertTrue(SignalPortLegend.valid(f.model, f.scene, f.sheet.getId(), main, List.of(main)));
        assertTrue(SignalPortLegend.valid(f.model, f.scene, f.sheet.getId(), backup, List.of(backup)));
        assertThrows(IllegalArgumentException.class, () -> f.model.setSignalPortLegend(f.sheet, true, List.of(main, backup)));
    }
}
