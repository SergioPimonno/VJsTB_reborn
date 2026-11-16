package com.vjstb.ledscheme.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.vjstb.ledscheme.model.CabinetInstance;
import com.vjstb.ledscheme.model.CabinetType;
import com.vjstb.ledscheme.model.Screen;
import com.vjstb.ledscheme.service.AppModel.CabinetSide;
import com.vjstb.ledscheme.store.WorkspaceStore;
import java.io.File;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * «Добавить кабинет» (запрос 2026-11-14): раньше экран можно было только нарастить до нужной сетки и удалять лишние
 * ячейки. Проверяется то, на чём держится нумерация и координаты — индексы {@code (ряд, колонка)} от левого верхнего угла
 * сетки, позиция {@code колонка × ширина ячейки}, разрешение по всей сетке {@code rows × cols}: добавление справа/снизу не
 * двигает существующие кабинеты, слева/сверху сдвигает индексы, но физически кабинеты остаются на месте (позиция экрана
 * компенсируется); лишние ячейки нарощенной сетки остаются скрытыми; отмена возвращает всё.
 */
class AddCabinetTest {

    private AppModel model;
    private Screen screen;
    private CabinetType type;

    private void setup(Path dir) {
        model = new AppModel(new WorkspaceStore(new File(dir.toFile(), "workspace.json")));
        model.selectProject(model.addProject("P"));
        model.selectScene(model.addScene("S"));
        CabinetType ct = new CabinetType();
        ct.setName("T");
        ct.setWidthMm(500);
        ct.setHeightMm(500);
        ct.setResolutionWidth(128);
        ct.setResolutionHeight(128);
        type = model.addCabinetType(ct);
        screen = model.addScreen("Экран", type.getId(), 2, 3, 1000, 2000);
        model.selectScreen(screen);
    }

    private static long visible(Screen s) {
        return s.getCabinets().stream().filter(c -> !c.isHidden()).count();
    }

    private static CabinetInstance at(Screen s, int r, int c) {
        return s.getCabinets().stream().filter(x -> x.getRowIndex() == r && x.getColIndex() == c).findFirst().orElse(null);
    }

    private static double physicalX(Screen s, CabinetInstance cab) {
        return s.getPosXMm() + cab.getColIndex() * 500.0;
    }

    @Test
    void addingOnTheRightGrowsTheGridWithoutMovingOthersAndKeepsNewCellsHidden(@TempDir Path dir) {
        setup(dir);
        String anchorId = at(screen, 0, 2).getId();
        CabinetInstance added = model.addCabinetNextTo(anchorId, CabinetSide.RIGHT);
        assertEquals(2, screen.getRows(), "рядов по-прежнему 2");
        assertEquals(4, screen.getCols());
        assertEquals(0, added.getRowIndex());
        assertEquals(3, added.getColIndex());
        assertFalse(added.isHidden());
        assertTrue(at(screen, 1, 3).isHidden(), "остальные ячейки новой колонки скрыты, экран не обрастает лишним");
        assertEquals(7, visible(screen));
        assertEquals(1000, screen.getPosXMm(), 1e-9);
        assertEquals(4 * 128, ScreenLogic.stats(screen, type).resolutionWidthPx(), "разрешение растёт на столбец ячеек");
    }

    @Test
    void addingOnTheLeftShiftsIndicesButKeepsEveryCabinetPhysicallyInPlace(@TempDir Path dir) {
        setup(dir);
        CabinetInstance first = at(screen, 0, 0);
        String id = first.getId();
        double before = physicalX(screen, first);
        CabinetInstance added = model.addCabinetNextTo(id, CabinetSide.LEFT);
        assertEquals(4, screen.getCols());
        assertEquals(0, added.getColIndex());
        assertEquals(1, first.getColIndex(), "прежний первый кабинет теперь во второй колонке");
        assertEquals(before, physicalX(screen, first), 1e-9, "физически на том же месте");
        assertEquals(500, screen.getPosXMm(), 1e-9, "позиция экрана сдвинута на ширину ячейки");
        assertEquals("1,2", first.getDisplayRow() + "," + first.getDisplayCol(), "подпись маски пересчитана");
        assertTrue(at(screen, 1, 0).isHidden());
        assertEquals(7, visible(screen));
    }

    @Test
    void addingAboveAndBelowAndRestoringAHiddenCellInsideTheGrid(@TempDir Path dir) {
        setup(dir);
        CabinetInstance top = at(screen, 0, 1);
        double y0 = screen.getPosYMm();
        CabinetInstance up = model.addCabinetNextTo(top.getId(), CabinetSide.TOP);
        assertEquals(3, screen.getRows());
        assertEquals(0, up.getRowIndex());
        assertEquals(1, up.getColIndex());
        assertEquals(y0 - 500, screen.getPosYMm(), 1e-9, "вверх: Y экрана уменьшился на высоту ячейки");
        CabinetInstance bottom = at(screen, 0, 0); // остальные ячейки новой верхней строки скрыты
        assertTrue(bottom.isHidden());
        model.toggleCabinetHidden(at(screen, 2, 1).getId()); // скрыть кабинет, затем вернуть через «добавить рядом»
        assertTrue(model.canAddCabinetNextTo(screen, at(screen, 1, 1).getId(), CabinetSide.BOTTOM), "скрытая соседняя ячейка");
        CabinetInstance back = model.addCabinetNextTo(at(screen, 1, 1).getId(), CabinetSide.BOTTOM);
        assertFalse(back.isHidden());
        assertEquals(3, screen.getRows(), "сетка не выросла: ячейка была внутри");
    }

    @Test
    void occupiedSideIsNotOfferedAndUndoRestoresTheScreen(@TempDir Path dir) {
        setup(dir);
        String id = at(screen, 0, 0).getId();
        assertFalse(model.canAddCabinetNextTo(screen, id, CabinetSide.RIGHT), "справа видимый кабинет");
        assertTrue(model.canAddCabinetNextTo(screen, id, CabinetSide.LEFT));
        int rows = screen.getRows();
        int cols = screen.getCols();
        double x = screen.getPosXMm();
        long vis = visible(screen);
        model.addCabinetNextTo(id, CabinetSide.LEFT);
        model.undo();
        assertEquals(rows, screen.getRows());
        assertEquals(cols, screen.getCols());
        assertEquals(x, screen.getPosXMm(), 1e-9);
        assertEquals(vis, visible(screen));
        assertEquals(rows * cols, screen.getCabinets().size());
    }

    @Test
    void shiftingLeftOrUpCarriesFloorFramesAndManualTowersAlong(@TempDir Path dir) {
        setup(dir);
        screen.getFloorFrameCells().add(new com.vjstb.ledscheme.model.FloorFrameCell(0, 0, false, true));
        com.vjstb.ledscheme.model.StructureTowerPlacement tower = new com.vjstb.ledscheme.model.StructureTowerPlacement();
        tower.setAnchorXMm(100);
        screen.getStructureTowerPlacements().add(tower);
        String id = at(screen, 0, 0).getId();
        model.addCabinetNextTo(id, CabinetSide.LEFT);
        assertEquals(1, screen.getFloorFrameCells().get(0).getCol(), "напольная рама поехала вместе с кабинетом");
        assertEquals(600, tower.getAnchorXMm(), 1e-9, "ручная башня сдвинута на ширину ячейки");
        model.addCabinetNextTo(id, CabinetSide.TOP);
        assertEquals(1, screen.getFloorFrameCells().get(0).getRow());
        model.undo();
        model.undo();
        assertEquals(0, screen.getFloorFrameCells().get(0).getCol(), "отмена вернула данные пола");
        assertEquals(100, screen.getStructureTowerPlacements().get(0).getAnchorXMm(), 1e-9);
    }

    @Test
    void cellsFartherThanOneStepOutsideAreRejected(@TempDir Path dir) {
        setup(dir);
        assertThrows(ScreenLogic.CabinetAddException.class, () -> ScreenLogic.addCabinetAt(screen, type, 0, 5));
        assertThrows(ScreenLogic.CabinetAddException.class, () -> ScreenLogic.addCabinetAt(screen, type, -2, 0));
    }

    @Test
    void chainsKeepReferencingCabinetsByIdAfterTheShift(@TempDir Path dir) {
        setup(dir);
        CabinetInstance first = at(screen, 0, 0);
        model.addCabinetNextTo(first.getId(), CabinetSide.LEFT);
        assertEquals(first, screen.cabinetById(first.getId()), "тот же кабинет по id, только в новой колонке");
        assertEquals(1, first.getColIndex());
    }
}
