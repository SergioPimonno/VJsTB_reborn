package com.vjstb.ledscheme.api;

import com.fasterxml.jackson.databind.node.ObjectNode;
import com.vjstb.ledscheme.model.ControlRoomLayout;
import com.vjstb.ledscheme.service.AppModel;
import com.vjstb.ledscheme.store.WorkspaceStore;
import com.vjstb.ledscheme.ui.room.PlannerSession;
import java.nio.file.Path;
import java.util.EnumSet;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import static org.junit.jupiter.api.Assertions.*;

class RoomPlannerApiTest {
    @TempDir Path dir;
    @Test void manualAndApiEditsShareOrderedUndoRedoAndRejectOpenDrag() {
        var model=new AppModel(new WorkspaceStore(dir.resolve("workspace.json").toFile()));var api=new ApiRuntime(model,ExternalApi.defaultRegistry());
        var caller=new ApiCaller("engineer","test",EnumSet.of(ApiScope.READ,ApiScope.WRITE));
        api.onModelThread(()-> {
            model.selectProject(model.addProject("Project"));model.selectScene(model.addScene("Scene"));var layout=model.addControlRoomLayout("Room");var session=new PlannerSession(model);session.setLayout(layout);
            var params=ApiJson.MAPPER.createObjectNode().put("sceneId",model.getCurrentScene().getId()).put("layoutId",layout.getId());
            long initial=api.revision();session.edit(()->layout.setRoomWidthCm(800));assertTrue(api.revision()>initial);
            api.invoke(caller,"room.update",params.deepCopy().put("roomWidthCm",900),api.revision());assertEquals(900,layout.getRoomWidthCm());
            session.undo();assertEquals(800,layout.getRoomWidthCm());api.invoke(caller,"room.undo",params,api.revision());assertEquals(700,layout.getRoomWidthCm());session.redo();assertEquals(800,layout.getRoomWidthCm());
            session.beginLive();layout.setRoomWidthCm(850);var ex=assertThrows(ApiException.class,()->api.invoke(caller,"room.update",params.deepCopy().put("roomWidthCm",999),api.revision()));assertEquals("room_busy",ex.code());assertEquals(850,layout.getRoomWidthCm());
            long beforeCommit=api.revision();session.commitLive();assertTrue(api.revision()>beforeCommit);api.invoke(caller,"room.undo",params,api.revision());assertEquals(800,layout.getRoomWidthCm());
            session.beginLive();layout.setRoomWidthCm(870);ControlRoomLayout second=model.addControlRoomLayout("Other");session.setLayout(second);assertFalse(model.roomHistory(layout).isLive());assertFalse(session.isLive());assertEquals(870,layout.getRoomWidthCm());model.flushPendingSave();return null;
        });
    }
    @Test void lightweightExternalNotificationRecalculatesSessionWithoutSelectingAnotherLayout() {
        var model=new AppModel(new WorkspaceStore(dir.resolve("workspace.json").toFile()));var api=new ApiRuntime(model,ExternalApi.defaultRegistry());var caller=new ApiCaller("engineer","test",EnumSet.of(ApiScope.READ,ApiScope.WRITE));
        api.onModelThread(()->{model.selectProject(model.addProject("Project"));model.selectScene(model.addScene("Scene"));var layout=model.addControlRoomLayout("Room");var session=new PlannerSession(model);session.setLayout(layout);int[] refresh={0};session.addListener(()->refresh[0]++);
            AppModel.Listener listener=session::refreshExternal;model.addLayoutListener(listener);ObjectNode p=ApiJson.MAPPER.createObjectNode().put("sceneId",model.getCurrentScene().getId()).put("layoutId",layout.getId()).put("roomWidthCm",1000);
            api.invoke(caller,"room.update",p,api.revision());assertTrue(refresh[0]>0);assertSame(layout,session.layout());assertTrue(session.canUndo());model.removeLayoutListener(listener);model.flushPendingSave();return null;});
    }
}
