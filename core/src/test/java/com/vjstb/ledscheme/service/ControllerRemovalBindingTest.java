package com.vjstb.ledscheme.service;

import com.vjstb.ledscheme.model.*;
import com.vjstb.ledscheme.store.WorkspaceStore;
import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.junit.jupiter.params.provider.CsvSource;
import static org.junit.jupiter.api.Assertions.*;

class ControllerRemovalBindingTest {
    @ParameterizedTest @CsvSource({"controller,false","card,false","controller,true","card,true"})
    void undoRestoresReservationsOnUnselectedScreens(String kind,boolean removeOwner,@TempDir Path dir) {
        var m=new AppModel(new WorkspaceStore(dir.resolve("workspace.json").toFile()));var type=new CabinetType();type.setWidthMm(500);type.setHeightMm(500);m.addCabinetType(type);
        m.selectProject(m.addProject("Project"));m.selectScene(m.addScene("Scene"));var scene=m.getCurrentScene();
        var owner=m.addScreen("Owner",type.getId(),1,1,0,0);var other=m.addScreen("Other",type.getId(),1,1,1000,0);var selected=m.addScreen("Selected",type.getId(),1,1,2000,0);m.selectScreen(selected);
        var preset=m.addControllerPreset("Four","Test",4,1000,1,false,List.of());var reserve=m.addControllerToScreen(owner,preset.getId(),null);var main=m.addControllerToScreen(other,preset.getId(),null);
        if(kind.equals("controller"))m.setControllerBackupLink(selected,main.getId(),reserve.getId());else m.setCardBackupLink(selected,main.getId(),0,reserve.getId(),0);
        if(removeOwner)m.deleteScreen(owner);else m.removeControllerFromScene(scene,reserve.getId());
        assertNull(other.getControllers().get(0).getBackupControllerId());assertTrue(other.getControllers().get(0).getCardBackupLinks().isEmpty());m.undo();
        var restored=other.getControllers().get(0);assertEquals(2,m.controllersInScene(scene).size());
        if(kind.equals("controller"))assertEquals(reserve.getId(),restored.getBackupControllerId());else assertEquals(reserve.getId(),restored.getCardBackupLinks().get(0).getControllerId());
        assertSame(selected,m.getCurrentScreen());
    }
    @ParameterizedTest @ValueSource(strings={"delete","batch","convert"})
    void removingOwnerScreenAlsoDetachesItsControllersWithoutBreakingOtherScreens(String operation,@TempDir Path dir) {
        var m=new AppModel(new WorkspaceStore(dir.resolve("workspace.json").toFile()));
        var type=new CabinetType();type.setName("Synthetic");type.setWidthMm(500);type.setHeightMm(500);m.addCabinetType(type);
        m.selectProject(m.addProject("Project"));m.selectScene(m.addScene("Scene"));
        var owner=m.addScreen("Owner",type.getId(),1,1,0,0);var other=m.addScreen("Other",type.getId(),1,2,1000,0);m.selectScreen(other);var scene=m.getCurrentScene();
        var preset=m.addControllerPreset("Four ports","Test",4,1000,1,false,List.of());
        m.addControllerToScreen(owner,preset.getId(),null);var following=m.addControllerToScreen(other,preset.getId(),null);
        m.addSignalChain(1,false,List.of(other.cabinetAt(0,0).getId()));m.addSignalChain(5,false,List.of(other.cabinetAt(0,1).getId()));
        scene.getSignalChains().get(0).setBackupPortNumber(6);scene.getSignalChains().get(1).setBackupPortNumber(2);
        if(operation.equals("delete"))m.deleteScreen(owner);else if(operation.equals("batch"))m.deleteScreens(List.of(owner));else m.convertScreenToSurface(owner);
        assertEquals(2,scene.getSignalChains().size());assertNull(scene.getSignalChains().get(0).getPortNumber());
        assertEquals(2,scene.getSignalChains().get(0).getBackupPortNumber());assertEquals(1,scene.getSignalChains().get(1).getPortNumber());assertNull(scene.getSignalChains().get(1).getBackupPortNumber());
        assertEquals(following.getId(),m.controllerForPort(other,1).getId());
        m.undo();assertEquals(2,scene.getScreens().size());assertEquals(2,m.controllersInScene(scene).size());assertEquals(1,scene.getSignalChains().get(0).getPortNumber());assertEquals(5,scene.getSignalChains().get(1).getPortNumber());assertTrue(scene.getProjectionSurfaces().isEmpty());
    }
    @Test void removalDetachesOnlyRemovedPortsAndNeverRebindsThemToTheFollowingController(@TempDir Path dir) {
        var m=new AppModel(new WorkspaceStore(dir.resolve("workspace.json").toFile()));
        var type=new CabinetType();type.setName("Synthetic");type.setWidthMm(500);type.setHeightMm(500);m.addCabinetType(type);
        m.selectProject(m.addProject("Project"));m.selectScene(m.addScene("Scene"));
        var screen=m.addScreen("Screen",type.getId(),1,2,0,0);m.selectScreen(screen);var scene=m.getCurrentScene();
        var preset=m.addControllerPreset("Four ports","Test",4,1000,1,false,List.of());
        var first=m.addControllerToScreen(screen,preset.getId(),null);var following=m.addControllerToScreen(screen,preset.getId(),null);
        m.addSignalChain(1,false,List.of(screen.cabinetAt(0,0).getId()));
        m.addSignalChain(5,false,List.of(screen.cabinetAt(0,1).getId()));
        scene.getSignalChains().get(0).setBackupPortNumber(6); // Another controller: must remain physically attached.
        scene.getSignalChains().get(1).setBackupPortNumber(2); // Removed controller: must become unassigned.
        String chainOnRemoved=scene.getSignalChains().get(0).getId(),chainOnFollowing=scene.getSignalChains().get(1).getId();

        m.removeControllerFromScene(scene,first.getId());

        assertEquals(2,scene.getSignalChains().size(),"Keep routes so the engineer can reassign them");
        var unassigned=scene.getSignalChains().stream().filter(c->c.getId().equals(chainOnRemoved)).findFirst().orElseThrow();
        var retained=scene.getSignalChains().stream().filter(c->c.getId().equals(chainOnFollowing)).findFirst().orElseThrow();
        assertNull(unassigned.getPortNumber(),"A removed port must not silently become a port of the following controller");
        assertEquals(2,unassigned.getBackupPortNumber());assertNull(retained.getBackupPortNumber());assertEquals(1,retained.getPortNumber());
        assertEquals(following.getId(),m.controllerForPort(screen,retained.getPortNumber()).getId());
        m.undo();assertEquals(2,screen.getControllers().size());assertEquals(1,scene.getSignalChains().get(0).getPortNumber());assertEquals(6,scene.getSignalChains().get(0).getBackupPortNumber());assertEquals(5,scene.getSignalChains().get(1).getPortNumber());assertEquals(2,scene.getSignalChains().get(1).getBackupPortNumber());
    }
}
