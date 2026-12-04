package com.vjstb.ledscheme.ui;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.vjstb.ledscheme.addon.*;
import com.vjstb.ledscheme.model.*;
import com.vjstb.ledscheme.service.*;
import com.vjstb.ledscheme.settings.*;
import com.vjstb.ledscheme.store.WorkspaceStore;
import java.nio.file.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import static org.junit.jupiter.api.Assertions.*;

/** Overlay anchors must match the existing scaled drawing, including negative positions. */
class ProjectDiagramRendererTest {
    @TempDir Path temp;
    AppModel model(){
        var app=new AppModel(new WorkspaceStore(temp.resolve(UUID.randomUUID()+".json").toFile()));
        app.selectProject(app.addProject("P"));app.selectScene(app.addScene("S"));return app;
    }
    SettingsManager settings(){return new SettingsManager(new SettingsStore(temp.resolve("settings.json").toFile()));}
    @Test void signalCoordinatesTrackExistingThumbnailWithoutEditingOriginal()throws Exception{
        var app=model();var sheet=SchemaSheetMigration.firstSheet(app.getCurrentScene(),SchemaMode.SIGNAL);
        var node=new SchemaNode(SchemaMode.SIGNAL,SchemaNodeType.CONTROLLER,"Processor",-150,-80,null);node.setSheetId(sheet.getId());
        app.getCurrentScene().getSchemaNodes().add(node);
        var json=new ObjectMapper();String original=json.writeValueAsString(app.getCurrentScene());
        var rendered=ProjectDiagramRenderer.render(app.snapshotForScene(app.getCurrentScene()),new ProjectDiagrams.Key(ProjectDiagrams.Kind.SIGNAL,sheet.getId()),640,400,settings());
        assertEquals(1,rendered.anchors().size());var a=rendered.anchors().getFirst();
        assertEquals(node.getId(),a.sourceId());assertTrue(a.x()>=0&&a.y()>=0);
        assertTrue(a.x()+a.width()<=rendered.image().getWidth()+1);assertTrue(a.y()+a.height()<=rendered.image().getHeight()+1);
        assertTrue(a.width()>100);assertEquals(original,json.writeValueAsString(app.getCurrentScene()));
    }
    @Test void networkCoordinatesMatchScaledDeviceRectangle()throws Exception{
        var app=model();var scene=app.getCurrentScene();var plan=new NetworkManagerPlan();scene.setNetworkManagerPlan(plan);
        var network=new Network();network.setName("Control");plan.getNetworks().add(network);
        var device=new NetworkDevicePlacement();device.setCustomLabel("Processor");device.setXMm(-50);device.setYMm(-25);
        device.getAttachments().add(new NetworkAttachment(network.getId()));plan.getDevices().add(device);
        var json=new ObjectMapper();String before=json.writeValueAsString(scene);
        var rendered=ProjectDiagramRenderer.render(app.snapshotForScene(scene),new ProjectDiagrams.Key(ProjectDiagrams.Kind.NETWORK,"network"),640,400,settings());
        var a=rendered.anchors().getFirst();assertEquals("networkPlacement",a.sourceKind());assertEquals(device.getId(),a.sourceId());
        assertTrue(a.x()>=0&&a.y()>=0&&a.width()>0&&a.height()>0);
        assertTrue(a.x()+a.width()<=rendered.image().getWidth()+1);assertEquals(before,json.writeValueAsString(scene));
    }
    @Test void deletedDiagramAndAmbiguousReferencesCannotProduceAnOverlay(){
        var app=model();assertThrows(AddonException.class,()->ProjectDiagramRenderer.render(app,new ProjectDiagrams.Key(ProjectDiagrams.Kind.SIGNAL,"missing"),100,100,settings()));
        var sheet=SchemaSheetMigration.firstSheet(app.getCurrentScene(),SchemaMode.SIGNAL);
        var node=new SchemaNode(SchemaMode.SIGNAL,SchemaNodeType.CONTROLLER,"N",0,0,null);node.setSheetId(sheet.getId());
        app.getCurrentScene().getSchemaNodes().add(node);app.getCurrentScene().getSchemaNodes().add(node);
        assertThrows(AddonException.class,()->ProjectDiagramRenderer.render(app,new ProjectDiagrams.Key(ProjectDiagrams.Kind.SIGNAL,sheet.getId()),100,100,settings()));
    }
}
