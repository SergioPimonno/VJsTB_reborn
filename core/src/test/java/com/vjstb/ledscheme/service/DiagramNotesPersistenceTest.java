package com.vjstb.ledscheme.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.vjstb.ledscheme.model.*;
import com.vjstb.ledscheme.store.WorkspaceStore;
import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.io.TempDir;
import static org.junit.jupiter.api.Assertions.*;

class DiagramNotesPersistenceTest {
    @TempDir Path dir;
    AppModel model;
    @AfterEach void close() { if(model!=null)model.flushPendingSave(); }
    AppModel fixture() {
        model=new AppModel(new WorkspaceStore(dir.resolve("workspace.json").toFile()));
        model.selectProject(model.addProject("Notes"));model.selectScene(model.addScene("Stage"));return model;
    }
    SchemaEdge edge(String id) {return model.getCurrentScene().getSchemaEdges().stream().filter(e->e.getId().equals(id)).findFirst().orElseThrow();}
    SchemaNode node(String id) {return model.getCurrentScene().getSchemaNodes().stream().filter(n->n.getId().equals(id)).findFirst().orElseThrow();}
    @Test void physicalMainAndBackupNotesSurviveUndoCopiesAndReopen() {
        fixture();
        var a=model.addSchemaNode(SchemaMode.SIGNAL,SchemaNodeType.CUSTOM,"Source",20,20,null);
        var b=model.addSchemaNode(SchemaMode.SIGNAL,SchemaNodeType.CUSTOM,"Target",400,20,null);
        var main=model.addSchemaEdge(SchemaMode.SIGNAL,a.getId(),b.getId(),"Main");
        var backup=model.addSchemaEdge(SchemaMode.SIGNAL,a.getId(),b.getId(),"Backup");
        assertNotEquals(main.getId(),backup.getId());
        String text="Основной\nПолная инструкция «Кириллица» " + "ДлинноеСлово".repeat(60);
        model.setSchemaEdgeNote(main,text); model.setSchemaEdgeNote(backup,"Резерв отдельно");
        int depth=model.undoDepth(); model.setSchemaEdgeNote(main,"Изменено");assertEquals(depth+1,model.undoDepth());
        model.undo();assertEquals(text,edge(main.getId()).getNote());assertEquals("Резерв отдельно",edge(backup.getId()).getNote());
        model.redo();assertEquals("Изменено",edge(main.getId()).getNote());model.undo();
        for(Scene scene:List.of(ProjectCopies.copyScene(model.getCurrentScene(),"Scene copy"),ProjectCopies.copy(model.getCurrentProject(),"Project copy").getScenes().getFirst())) {
            assertEquals(List.of(text,"Резерв отдельно"),scene.getSchemaEdges().stream().map(SchemaEdge::getNote).toList());
            assertNotEquals(main.getId(),scene.getSchemaEdges().getFirst().getId());
        }
        model.flushPendingSave();
        AppModel reopened=new AppModel(new WorkspaceStore(dir.resolve("workspace.json").toFile()));
        assertEquals(List.of(text,"Резерв отдельно"),reopened.getProjects().getFirst().getScenes().getFirst().getSchemaEdges().stream().map(SchemaEdge::getNote).toList());
        reopened.flushPendingSave();
    }
    @Test void noteBlocksKeepModeStyleGeometryUndoAndIndependentCopies() throws Exception {
        fixture(); SchemaNote power=new SchemaNote();power.text="Питание\nВторая строка"; power.fontSize=22;power.rounded=false;
        power.alignment="RIGHT";power.bold=true;power.textColor=0xff003344;power.backgroundColor=0xffeeeeee;power.borderColor=0xff336699;
        SchemaNode p=model.addSchemaNote(SchemaMode.POWER,power,50,80,330,190);
        SchemaNote signal=new SchemaNote();signal.text="Сигнал";
        SchemaNode s=model.addSchemaNote(SchemaMode.SIGNAL,signal,510,80,200,130);
        assertEquals(List.of(p),model.schemaNodesForCurrentScene(SchemaMode.POWER));
        assertEquals(List.of(s),model.schemaNodesForCurrentScene(SchemaMode.SIGNAL));
        assertNotEquals(p.getSheetId(),s.getSheetId());
        assertTrue(OneCSceneDemand.extract(model,model.getCurrentScene(),p.getSheetId()).lines().isEmpty());
        assertTrue(OneCSceneDemand.extract(model,model.getCurrentScene(),s.getSheetId()).lines().isEmpty());
        assertTrue(SceneSpecCalc.equipment(SceneSpecCalc.sheetsOf(model,model.getCurrentScene()),model::categoryDisplayLabel).isEmpty());
        assertThrows(IllegalArgumentException.class,()->model.addSchemaEdge(SchemaMode.POWER,p.getId(),s.getId(),"Invalid"));
        SchemaNote updated=power.copy();updated.text="Изменение";
        int depth=model.undoDepth();model.updateSchemaNote(p,updated,150,180,430,290);assertEquals(depth+1,model.undoDepth());
        model.undo();assertEquals(power.text,node(p.getId()).getNote().text);assertEquals(50,node(p.getId()).getX());
        model.redo();assertEquals("Изменение",node(p.getId()).getNote().text);assertEquals(430,node(p.getId()).getWidth());model.undo();
        model.moveSchemaNode(node(p.getId()),90,120);model.undo();assertEquals(50,node(p.getId()).getX());
        for(Scene copy:List.of(ProjectCopies.copyScene(model.getCurrentScene(),"copy"),ProjectCopies.copy(model.getCurrentProject(),"copy").getScenes().getFirst())) {
            assertEquals(new ObjectMapper().valueToTree(power),new ObjectMapper().valueToTree(copy.getSchemaNodes().getFirst().getNote()));
            copy.getSchemaNodes().getFirst().getNote().text="Only copy";assertEquals(power.text,node(p.getId()).getNote().text);
        }
        model.flushPendingSave();
        AppModel reopened=new AppModel(new WorkspaceStore(dir.resolve("workspace.json").toFile()));
        var nodes=reopened.getProjects().getFirst().getScenes().getFirst().getSchemaNodes();
        assertEquals(power.text,nodes.getFirst().getNote().text); assertEquals(22,nodes.getFirst().getNote().fontSize);
        assertEquals(SchemaMode.SIGNAL,nodes.getLast().getMode());assertEquals("Сигнал",nodes.getLast().getNote().text);
        reopened.flushPendingSave();
    }
    @Test void oldJsonHasNoNotesAndExplicitNullEdgeNoteIsEmpty() throws Exception {
        ObjectMapper json=new ObjectMapper();
        assertNull(json.readValue("{\"label\":\"Legacy\"}",SchemaNode.class).getNote());
        assertEquals("",json.readValue("{\"label\":\"Main\"}",SchemaEdge.class).getNote());
        assertEquals("",json.readValue("{\"note\":null}",SchemaEdge.class).copy().getNote());
        var minimal=json.readValue("{\"note\":{\"text\":\"Hi\"}}",SchemaNode.class).getNote();
        assertEquals(16,minimal.fontSize);assertEquals("LEFT",minimal.alignment);assertTrue(minimal.rounded);
    }
}
