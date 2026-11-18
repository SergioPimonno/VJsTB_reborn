package com.vjstb.ledscheme.api;

import com.vjstb.ledscheme.service.AppModel;
import com.vjstb.ledscheme.store.WorkspaceStore;
import com.vjstb.ledscheme.model.ControlRoomLayout;
import com.vjstb.ledscheme.service.room.RoomHistory;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import static org.junit.jupiter.api.Assertions.*;

class RoomApiIntegrationTest {
    @TempDir Path dir;
    @Test void ordinaryPlannerEditInvalidatesApiRevisionWithoutHeavyUiNotification() {
        var model=new AppModel(new WorkspaceStore(dir.resolve("workspace.json").toFile()));
        var api=new ApiRuntime(model,ExternalApi.defaultRegistry());
        api.onModelThread(()->{model.selectProject(model.addProject("Project"));model.selectScene(model.addScene("Scene"));return null;});
        long before=api.revision();int[] uiEvents={0};
        api.onModelThread(()->{model.addListener(()->uiEvents[0]++);model.controlRoomLayoutEdited();model.flushPendingSave();return null;});
        assertTrue(api.revision()>before,"Planner edits must invalidate the revision used by agents");
        assertEquals(0,uiEvents[0],"Planner changes must not rebuild all application stages");
    }
    @Test void sharedRoomHistoryRollsBackFailuresWithoutLosingRedoAndRejectsLiveDrag() {
        var layout=new ControlRoomLayout("Room");var history=new RoomHistory();double width=layout.getRoomWidthCm();
        history.editAtomically(layout,()->{layout.setRoomWidthCm(1000);return null;});assertTrue(history.canUndo());
        assertTrue(history.undo(layout));assertEquals(width,layout.getRoomWidthCm());assertTrue(history.canRedo());
        assertThrows(IllegalArgumentException.class,()->history.editAtomically(layout,()->{layout.setRoomWidthCm(999);throw new IllegalArgumentException("late failure");}));
        assertEquals(width,layout.getRoomWidthCm());assertFalse(history.canUndo());assertTrue(history.canRedo());
        history.beginLive();assertThrows(IllegalStateException.class,()->history.editAtomically(layout,()->{layout.setRoomWidthCm(333);return null;}));history.endLive();
        assertTrue(history.redo(layout));assertEquals(1000,layout.getRoomWidthCm());
    }
}
