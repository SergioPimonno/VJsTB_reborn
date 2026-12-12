package com.vjstb.ledscheme.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.vjstb.ledscheme.model.*;
import com.vjstb.ledscheme.store.WorkspaceStore;
import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.io.TempDir;
import static org.junit.jupiter.api.Assertions.*;

class DiagramPictogramsPersistenceTest {
    @TempDir Path dir;
    AppModel model;
    AppModel fixture() {
        model=new AppModel(new WorkspaceStore(dir.resolve("workspace.json").toFile()));
        model.selectProject(model.addProject("P"));model.selectScene(model.addScene("S"));return model;
    }
    @AfterEach void close() {if(model!=null)model.flushPendingSave();}
    SchemaNode node(String id) {return model.getCurrentScene().getSchemaNodes().stream().filter(n->n.getId().equals(id)).findFirst().orElseThrow();}
    @Test void bothStagesCopiesHistoryAndReopenPreserveIndependentVisuals() {
        fixture();var icon=new SchemaPictogram();icon.iconId="projector";icon.color=0xffac3287;
        var a=model.addSchemaPictogram(SchemaMode.POWER,icon,"Проектор",40,60,130,110);
        var b=model.addSchemaPictogram(SchemaMode.SIGNAL,icon,"Сигнал",240,60,130,110);
        assertNotEquals(a.getSheetId(),b.getSheetId());
        assertEquals(List.of(a),model.schemaNodesForCurrentScene(SchemaMode.POWER));
        var change=icon.copy();change.iconId="server";change.color=0xff123456;
        model.updateSchemaPictogram(a,change,"Сервер",70,90,160,140);model.undo();
        assertEquals("projector",node(a.getId()).getPictogram().iconId);assertEquals(40,node(a.getId()).getX());
        model.redo();assertEquals("server",node(a.getId()).getPictogram().iconId);
        model.moveSchemaNode(node(a.getId()),400,500);model.undo();assertEquals(70,node(a.getId()).getX());
        for(var copy:List.of(ProjectCopies.copyScene(model.getCurrentScene(),"copy"),ProjectCopies.copy(model.getCurrentProject(),"copy").getScenes().getFirst())) {
            assertEquals("server",copy.getSchemaNodes().getFirst().getPictogram().iconId);
            copy.getSchemaNodes().getFirst().getPictogram().color=0;
            assertEquals(change.color,node(a.getId()).getPictogram().color);
        }
        model.flushPendingSave();var reopened=new AppModel(new WorkspaceStore(dir.resolve("workspace.json").toFile()));
        var nodes=reopened.getProjects().getFirst().getScenes().getFirst().getSchemaNodes();
        assertEquals("server",nodes.getFirst().getPictogram().iconId);assertEquals(160,nodes.getFirst().getWidth());
        assertEquals(SchemaMode.SIGNAL,nodes.getLast().getMode());assertEquals("projector",nodes.getLast().getPictogram().iconId);
        reopened.flushPendingSave();
    }
    @Test void pictogramsKeepNodeLevelCablesButHaveNoPortsOrEquipmentDemand() {
        fixture();var a=model.addSchemaPictogram(SchemaMode.SIGNAL,new SchemaPictogram(),"Visual",0,0,100,100);
        var b=model.addSchemaNode(SchemaMode.SIGNAL,SchemaNodeType.CUSTOM,"Device",200,0,null);
        assertTrue(a.getCards().isEmpty());assertTrue(a.getPowerConnectors().isEmpty());
        assertThrows(IllegalArgumentException.class,()->model.addSchemaEdge(SchemaMode.SIGNAL,a.getId(),"fake",b.getId(),null,"invalid"));
        assertThrows(IllegalArgumentException.class,()->model.addSchemaEdge(SchemaMode.SIGNAL,b.getId(),null,a.getId(),"fake","invalid"));
        int depth = model.undoDepth();
        var wire = model.addSchemaEdge(SchemaMode.SIGNAL,b.getId(),a.getId(),"SDI");
        assertEquals(depth+1, model.undoDepth());
        model.undo();assertTrue(model.getCurrentScene().getSchemaEdges().isEmpty());
        model.redo();assertEquals(wire.getId(),model.getCurrentScene().getSchemaEdges().getFirst().getId());
        model.flushPendingSave();
        var reopened = new AppModel(new WorkspaceStore(dir.resolve("workspace.json").toFile()));
        var saved = reopened.getProjects().getFirst().getScenes().getFirst().getSchemaEdges().getFirst();
        assertEquals(a.getId(),saved.getToNodeId());assertNull(saved.getToPortId());
        assertEquals("SDI",saved.getLabel());reopened.flushPendingSave();
        model.deleteSchemaNodes(List.of(node(b.getId())));
        assertTrue(model.getCurrentScene().getSchemaEdges().isEmpty());
        assertTrue(OneCSceneDemand.extract(model,model.getCurrentScene(),a.getSheetId()).lines().isEmpty());
        assertTrue(SceneSpecCalc.equipment(SceneSpecCalc.sheetsOf(model,model.getCurrentScene()),model::categoryDisplayLabel).isEmpty());
    }
    @Test void oldNodesRemainOrdinaryAndUnknownFutureAssetIsPreserved() throws Exception {
        ObjectMapper json=new ObjectMapper();var old=json.readValue("{\"label\":\"Old\"}",SchemaNode.class);
        assertNull(old.getPictogram());assertFalse(old.isVisualAnnotation());
        var future=json.readValue("{\"pictogram\":{\"iconId\":\"future-icon\",\"color\":123}}",SchemaNode.class);
        var saved=json.readValue(json.writeValueAsString(future.copy()),SchemaNode.class);
        assertEquals("future-icon",saved.getPictogram().iconId);assertEquals(123,saved.getPictogram().color);
        assertTrue(saved.isVisualAnnotation());assertFalse(json.writeValueAsString(saved).contains("visualAnnotation"));
    }
    @Test void explicitPasteToOtherStageIsIndependentAndUndoable() {
        fixture();var source=model.addSchemaPictogram(SchemaMode.POWER,new SchemaPictogram(),"Original",20,30,100,100);
        var pasted=model.pasteSchemaNodes(SchemaMode.SIGNAL,List.of(source.copy()),List.of(),50,50).getFirst();
        assertEquals(SchemaMode.SIGNAL,pasted.getMode());assertNotEquals(source.getId(),pasted.getId());
        assertNotEquals(source.getSheetId(),pasted.getSheetId());assertEquals(70,pasted.getX());
        pasted.getPictogram().color=123;assertNotEquals(123,source.getPictogram().color);
        model.undo();assertEquals(1,model.getCurrentScene().getSchemaNodes().size());
        model.redo();assertEquals(2,model.getCurrentScene().getSchemaNodes().size());
    }
}
