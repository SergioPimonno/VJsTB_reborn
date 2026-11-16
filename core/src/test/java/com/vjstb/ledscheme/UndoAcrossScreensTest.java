package com.vjstb.ledscheme;

import static org.junit.jupiter.api.Assertions.assertEquals;

import com.vjstb.ledscheme.model.CabinetType;
import com.vjstb.ledscheme.model.Screen;
import com.vjstb.ledscheme.service.AppModel;
import com.vjstb.ledscheme.store.WorkspaceStore;
import java.io.File;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Отмена не зависит от выбранного экрана. Раньше смена выбора стирала из истории все правки экранов (запись не помнила, чьей
 * правке она принадлежит), поэтому две панели одного этапа с разными экранами теряли бы Ctrl+Z при каждом клике между ними.
 * Теперь запись хранит id экрана: отмена возвращает именно его, а многошаговая отмена откатывает экраны всех снятых записей.
 */
class UndoAcrossScreensTest {

    private AppModel model;
    private Screen a;
    private Screen b;

    private void setUp(Path dir) {
        model = new AppModel(new WorkspaceStore(new File(dir.toFile(), "ws.json")));
        CabinetType type = new CabinetType();
        type.setName("T");
        model.addCabinetType(type);
        model.selectProject(model.addProject("P"));
        model.selectScene(model.addScene("S"));
        a = model.addScreen("A", type.getId(), 1, 1, 0, 0);
        b = model.addScreen("B", type.getId(), 1, 1, 5000, 0);
    }

    @Test
    void undoRevertsTheScreenWhereTheEditWasMadeEvenAfterSelectionMoved(@TempDir Path dir) {
        setUp(dir);
        model.selectScreen(a);
        model.updateCabinetOffset(a.getCabinets().get(0), 100, 0);
        model.selectScreen(b);
        model.updateCabinetOffset(b.getCabinets().get(0), 200, 0);
        model.selectScreen(a); // выбор ушёл на другой экран: история должна остаться

        assertEquals(2, model.undoDepth(), "смена выбора не стирает историю");
        model.undo();
        assertEquals(0, b.getCabinets().get(0).getOffsetXMm(), 1e-9, "отменена правка экрана B, хотя выбран A");
        assertEquals(100, a.getCabinets().get(0).getOffsetXMm(), 1e-9, "экран A не тронут");

        model.undo();
        assertEquals(0, a.getCabinets().get(0).getOffsetXMm(), 1e-9);
    }

    @Test
    void multiStepUndoRevertsEveryScreenTouchedByTheUndoneActions(@TempDir Path dir) {
        setUp(dir);
        model.selectScreen(a);
        model.updateCabinetOffset(a.getCabinets().get(0), 100, 0);
        model.selectScreen(b);
        model.updateCabinetOffset(b.getCabinets().get(0), 200, 0);

        model.undo(2);

        assertEquals(0, a.getCabinets().get(0).getOffsetXMm(), 1e-9);
        assertEquals(0, b.getCabinets().get(0).getOffsetXMm(), 1e-9, "в отмене на два шага вернулся и экран B");
    }

    @Test
    void undoOfAnEditOnARemovedScreenSkipsItInsteadOfHittingAnotherScreen(@TempDir Path dir) {
        setUp(dir);
        model.selectScreen(a);
        model.updateCabinetOffset(a.getCabinets().get(0), 100, 0);
        model.selectScreen(b);
        model.deleteScreen(a);
        model.undo(); // отмена удаления возвращает экран A
        model.undo(); // и правку кабинета A
        Screen back = model.getCurrentScene().getScreens().stream().filter(s -> s.getName().equals("A")).findFirst().orElseThrow();
        assertEquals(0, back.getCabinets().get(0).getOffsetXMm(), 1e-9);
        assertEquals(0, b.getCabinets().get(0).getOffsetXMm(), 1e-9, "экран B не затронут");
    }
}
