package com.vjstb.ledscheme.service;

import com.vjstb.ledscheme.model.*;
import com.vjstb.ledscheme.store.WorkspaceStore;
import java.nio.file.Path;
import java.util.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import static org.junit.jupiter.api.Assertions.*;

class OpticalRoutingTest {
    @TempDir Path dir;
    @ParameterizedTest @CsvSource({"8,8", "16,8", "40,8", "10,10", "20,10"})
    void onlyConfirmedExistingBlockBecomesSelectable(int count, int size) {
        var x = new OpticalRoutingFixture(dir, count); var f = x.f;
        assertTrue(OpticalRouting.ports(f.model, f.scene, f.controller.getId()).isEmpty());
        var route = x.route(false, 4, count-size+1, size);
        int undo = f.model.undoDepth(); f.model.setOpticalRoute(f.sheet, route);
        assertEquals(undo+1, f.model.undoDepth());
        var ports = OpticalRouting.ports(f.model, f.scene, f.controller.getId());
        assertEquals(size, ports.size()); assertEquals(count, ports.get(size-1).port());
        assertEquals(4, x.fiberA.getCount()); assertEquals(0, f.controller.effectiveEthernetPortCount());
        f.model.undo(); assertTrue(OpticalRouting.ports(f.model, f.model.getCurrentScene(), f.controller.getId()).isEmpty());
    }
    @Test void rolesArePerPhysicalSocketAndDoNotMigrateTransferOrCreateBackup() {
        var x = new OpticalRoutingFixture(dir,16); var f=x.f; var p=x.bind(false);
        assertNull(f.controllerNode.findPortPlacement(x.drawingA.getId()));
        f.model.setOpticalSocketRole(f.controllerNode, x.drawingA.getId(), 1, OpticalRoute.Role.BACKUP);
        f.model.setOpticalSocketRole(f.controllerNode, x.drawingA.getId(), 2, OpticalRoute.Role.MAIN);
        assertEquals(Boolean.TRUE, x.drawingA.getThru());
        assertNull(f.controllerNode.findPortPlacement(x.drawingA.getId()).getOpticalRoles().get(3));
        f.model.addRoutedSignalChain(p,List.of(x.cabinet(0),x.cabinet(1)));
        var c=f.scene.getSignalChains().get(0); assertNull(c.getBackupPortNumber()); assertNull(c.getBackupRoutedPort());
        assertEquals("Main",SignalPortLegend.converterMode(f.model,f.scene,f.first));
        assertNull(c.getPortNumber());
        assertFalse(f.model.signalChainLoadStatus(f.scene,c).capacityKnown());
    }
    @Test void duplicateOpticalSocketDoesNotDuplicateEthernetOrAllowSameBackupOutput() {
        var x=new OpticalRoutingFixture(dir,16); var f=x.f; var p=x.bind(false);
        var alias=x.route(false,3,1,8); f.model.setOpticalRoute(f.sheet,alias);
        assertEquals(8,OpticalRouting.ports(f.model,f.scene,f.controller.getId()).size());
        f.model.addRoutedSignalChain(p,List.of(x.cabinet(0)));
        var c=f.scene.getSignalChains().get(0);
        assertThrows(IllegalArgumentException.class,()->f.model.setRoutedSignalBackup(c.getId(),alias.port(f.sheet.getId(),1)));
        assertThrows(IllegalArgumentException.class,()->f.model.addRoutedSignalChain(alias.port(f.sheet.getId(),1),List.of(x.cabinet(1))));
    }
    @Test void sameP1OnDifferentCardsAndConvertersStaysDistinctAndBackupIsIndependent() {
        var x=new OpticalRoutingFixture(dir,16); var f=x.f; var a=x.bind(false); var b=x.bind(true);
        assertEquals(16,OpticalRouting.ports(f.model,f.scene,f.controller.getId()).size());
        f.model.addRoutedSignalChain(a,List.of(x.cabinet(0),x.cabinet(1)));
        var c=f.scene.getSignalChains().get(0); f.model.setRoutedSignalBackup(c.getId(),b);
        assertEquals(a,c.getRoutedPort()); assertEquals(b,c.getBackupRoutedPort());
        assertTrue(f.row().main().contains("CVT4K 1")); assertTrue(f.row().backup().contains("CVT4K 2"));
        assertEquals("Backup",SignalPortLegend.converterMode(f.model,f.scene,f.second));
        assertEquals(2,f.model.chainEndpointSocketCabinetIds(SchemaMode.SIGNAL,f.screen).size());
    }
    @Test void mixedDirectAndConverterPathsInBothDirections() {
        var x=new OpticalRoutingFixture(dir,8); var f=x.f; var p=x.bind(false);
        var preset=f.model.addControllerPreset("Direct","",8,1000,0,false,List.of());
        var direct=f.model.addControllerToScreen(f.screen,preset.getId(),null); direct.setLabel("Direct");
        int raw=f.model.portOffsetOf(f.scene,direct)+1;
        f.model.addSignalChain(raw,false,List.of(x.cabinet(0),x.cabinet(1)));
        var c=f.scene.getSignalChains().get(0); f.model.setRoutedSignalBackup(c.getId(),p);
        assertTrue(f.row().main().contains("Direct P1")); assertTrue(f.row().backup().contains("CVT4K 1"));
        f.model.deleteSignalChain(c.getId());
        f.model.addRoutedSignalChain(p,List.of(x.cabinet(0),x.cabinet(1)));
        c=f.scene.getSignalChains().get(0); f.model.setDirectSignalBackup(c.getId(),raw);
        assertTrue(f.row().backup().contains("Direct P1")); assertTrue(f.row().main().contains("CVT4K 1"));
        assertNull(c.getBackupRoutedPort());
    }
    @Test void deletedLinkDisablesPortPreservesAddressAndUndoRestoresIt() {
        var x=new OpticalRoutingFixture(dir,8); var f=x.f; var p=x.bind(false);
        f.model.addRoutedSignalChain(p,List.of(x.cabinet(0)));
        f.model.deleteSchemaNode(f.first);
        assertFalse(OpticalRouting.valid(f.model,f.scene,p));
        assertTrue(OpticalRouting.ports(f.model,f.scene,f.controller.getId()).isEmpty());
        assertEquals(p,f.scene.getSignalChains().get(0).getRoutedPort());
        assertThrows(IllegalArgumentException.class,()->f.model.addRoutedSignalChain(p,List.of(x.cabinet(1))));
        f.model.undo(); assertTrue(OpticalRouting.valid(f.model,f.model.getCurrentScene(),p));
    }
    @Test void deletingOnlyEdgeKeepsNodesAndMarksPrintedAddressUnavailable() {
        var x=new OpticalRoutingFixture(dir,8); var f=x.f; var p=x.bind(false);
        f.model.addRoutedSignalChain(p,List.of(x.cabinet(0)));
        String old=OpticalRouting.label(f.model.getWorkspace(),p);
        f.model.deleteSchemaEdge(x.edgeA);
        assertNotNull(OpticalRouting.node(f.scene,f.first.getId()));
        assertFalse(OpticalRouting.valid(f.model,f.scene,p));
        assertTrue(OpticalRouting.ports(f.model,f.scene,f.controller.getId()).isEmpty());
        assertNotEquals(old,OpticalRouting.label(f.model.getWorkspace(),p));
        assertEquals(p,f.scene.getSignalChains().get(0).getRoutedPort());
        f.model.undo(); assertEquals(old,OpticalRouting.label(f.model.getWorkspace(),p));
    }
    @Test void cuttingRoutedChainPreservesInputsAtTheirEndsWithoutCloningOutput() {
        var x=new OpticalRoutingFixture(dir,8); var f=x.f; var a=x.bind(false); var b=x.bind(true);
        f.model.addRoutedSignalChain(a,List.of(x.cabinet(0),x.cabinet(1),x.cabinet(2),x.cabinet(3)));
        var c=f.scene.getSignalChains().get(0); f.model.setRoutedSignalBackup(c.getId(),b);
        f.model.splitSignalChainLink(c.getId(),1);
        assertEquals(2,f.scene.getSignalChains().size());
        var start=f.scene.getSignalChains().get(0);var end=f.scene.getSignalChains().get(1);
        assertEquals(a,start.getRoutedPort());assertNull(start.getBackupRoutedPort());
        assertNull(end.getRoutedPort());assertNull(end.getPortNumber());assertEquals(b,end.getBackupRoutedPort());
        f.model.undo();assertEquals(1,f.model.getCurrentScene().getSignalChains().size());
        assertEquals(a,f.model.getCurrentScene().getSignalChains().get(0).getRoutedPort());
        assertEquals(b,f.model.getCurrentScene().getSignalChains().get(0).getBackupRoutedPort());
    }
    @Test void unknownAndIncompleteGroupsAreRejectedWithoutMutation() {
        var x=new OpticalRoutingFixture(dir,12); var f=x.f; int undo=f.model.undoDepth();
        assertThrows(IllegalArgumentException.class,()->f.model.setOpticalRoute(f.sheet,x.route(false,1,1,8)));
        assertEquals(undo,f.model.undoDepth());
        x.ethernetA.setCount(16); x.edgeA.setFromPortId(null);
        assertThrows(IllegalArgumentException.class,()->f.model.setOpticalRoute(f.sheet,x.route(false,1,1,8)));
        x.edgeA.setFromPortId(x.drawingA.getId());
        assertThrows(IllegalArgumentException.class,()->f.model.setOpticalRoute(f.sheet,x.route(false,5,1,8)));
        assertThrows(IllegalArgumentException.class,()->f.model.setOpticalRoute(f.sheet,x.route(false,1,2,8)));
        assertEquals(undo,f.model.undoDepth());
    }
    @Test void explicitDirectScreenEdgeRejectsConverterRoute() {
        var x=new OpticalRoutingFixture(dir,8); var f=x.f; var p=x.bind(false);
        var screen=f.model.addSchemaNode(SchemaMode.SIGNAL,SchemaNodeType.SCREEN,"Screen",0,0,f.screen.getId());
        f.model.addSchemaEdge(SchemaMode.SIGNAL,screen.getId(),null,x.cabinet(0),f.controllerNode.getId(),null,null,null);
        assertThrows(IllegalArgumentException.class,()->f.model.addRoutedSignalChain(p,List.of(x.cabinet(0),x.cabinet(1))));
        assertTrue(f.scene.getSignalChains().isEmpty());
    }
    @Test void saveReopenKeepsRolesRoutesAndUndoRestoresFreedOutput() {
        var x=new OpticalRoutingFixture(dir,16); var f=x.f; var p=x.bind(false); var b=x.bind(true);
        f.model.setOpticalSocketRole(f.controllerNode,x.drawingA.getId(),1,OpticalRoute.Role.MAIN);
        f.model.addRoutedSignalChain(p,List.of(x.cabinet(0),x.cabinet(1)));
        var c=f.scene.getSignalChains().get(0); f.model.setRoutedSignalBackup(c.getId(),b);
        var reopened=new AppModel(new WorkspaceStore(dir.resolve("workspace.json").toFile()));
        var project=reopened.getWorkspace().getProjects().get(0); var scene=project.getScenes().get(0);
        reopened.selectProject(project); reopened.selectScene(scene); reopened.selectScreen(scene.getScreens().get(0));
        assertEquals(p,scene.getSignalChains().get(0).getRoutedPort());
        assertEquals(b,scene.getSignalChains().get(0).getBackupRoutedPort());
        assertTrue(OpticalRouting.valid(reopened,scene,p));
        assertEquals(OpticalRoute.Role.MAIN,OpticalRouting.node(scene,f.controllerNode.getId()).findPortPlacement(x.drawingA.getId()).getOpticalRoles().get(1));
        assertEquals(f.row(),reopened.signalPortLegendRows(scene).get(0));
        reopened.deleteSignalChain(c.getId()); assertFalse(OpticalRouting.occupied(scene,p,null));
        reopened.undo(); assertTrue(OpticalRouting.occupied(reopened.getCurrentScene(),p,null));
    }
}
