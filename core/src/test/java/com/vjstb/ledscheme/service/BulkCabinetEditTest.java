package com.vjstb.ledscheme.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.vjstb.ledscheme.model.CabinetInstance;
import com.vjstb.ledscheme.model.CabinetType;
import com.vjstb.ledscheme.model.Screen;
import com.vjstb.ledscheme.store.WorkspaceStore;
import java.io.File;
import java.nio.file.Path;
import java.util.LinkedHashSet;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Групповое редактирование кабинетов в Сетапе (запрос 2026-11-14: «выделить область и сдвинуть, удалить или изменить
 * тип — по одному в большом экране больно»): удаление/возврат/тип/сдвиг выделенной области и вставка/удаление рядов и
 * колонок. Каждая операция — одна запись отмены; физическое положение остальных кабинетов не меняется.
 */
class BulkCabinetEditTest {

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
        screen = model.addScreen("Экран", type.getId(), 4, 6, 1000, 2000);
        model.selectScreen(screen);
    }

    private CabinetInstance at(int r, int c) {
        return screen.getCabinets().stream().filter(x -> x.getRowIndex() == r && x.getColIndex() == c).findFirst().orElse(null);
    }

    private Set<String> block(int r0, int c0, int r1, int c1) {
        Set<String> ids = new LinkedHashSet<>();
        for (int r = r0; r <= r1; r++) {
            for (int c = c0; c <= c1; c++) {
                ids.add(at(r, c).getId());
            }
        }
        return ids;
    }

    private long visible() {
        return screen.getCabinets().stream().filter(c -> !c.isHidden()).count();
    }

    @Test
    void deletingAndRestoringABlockIsOneUndoStepEach(@TempDir Path dir) {
        setup(dir);
        int depth = model.undoDepth();
        assertEquals(6, model.setCabinetsHidden(block(0, 0, 1, 2), true));
        assertEquals(24 - 6, visible());
        assertEquals(depth + 1, model.undoDepth(), "один шаг отмены на всю область");
        model.undo();
        assertEquals(24, visible());
        assertEquals(0, model.setCabinetsHidden(block(0, 0, 1, 2), false), "уже видимые не трогаются");
    }

    @Test
    void typeIsAppliedToVisibleCellsOnly(@TempDir Path dir) {
        setup(dir);
        model.setCabinetsHidden(block(0, 0, 0, 0), true);
        assertEquals(5, model.setCabinetsType(block(0, 0, 0, 5), type.getId()));
        assertEquals(type.getId(), at(0, 3).getCabinetTypeId());
        assertEquals(null, at(0, 0).getCabinetTypeId(), "скрытая ячейка не перекрашена");
    }

    @Test
    void movingABlockIntoHiddenSpaceSwapsAndKeepsCountAndPositions(@TempDir Path dir) {
        setup(dir);
        model.setCabinetsHidden(block(0, 4, 1, 5), true); // свободное место справа
        Set<String> group = block(0, 2, 1, 3);
        assertTrue(model.moveCabinets(group, 0, 2));
        assertEquals(4, screen.getRows());
        assertEquals(6, screen.getCols());
        assertEquals(24 - 4, visible());
        assertFalse(at(0, 4).isHidden());
        assertTrue(at(0, 2).isHidden(), "на освободившемся месте — скрытая ячейка");
        assertEquals(24, screen.getCabinets().size(), "ячеек по-прежнему rows*cols, без дублей позиций");
    }

    @Test
    void movingIntoAVisibleCabinetIsRefusedWithoutUndoEntry(@TempDir Path dir) {
        setup(dir);
        int depth = model.undoDepth();
        assertFalse(model.moveCabinets(block(0, 0, 0, 0), 0, 1));
        assertEquals(depth, model.undoDepth());
    }

    @Test
    void movingPastTheLeftEdgeShiftsIndicesButKeepsPhysicalPlace(@TempDir Path dir) {
        setup(dir);
        CabinetInstance other = at(3, 5);
        double before = screen.getPosXMm() + other.getColIndex() * 500.0;
        model.setCabinetsHidden(block(0, 0, 0, 0), false);
        assertTrue(model.moveCabinets(block(1, 0, 1, 0), 0, -1));
        assertEquals(7, screen.getCols());
        assertEquals(before, screen.getPosXMm() + other.getColIndex() * 500.0, 1e-9);
    }

    @Test
    void emptyCellsAreNotMovedAndGrownEdgesAreTrimmedAfterwards(@TempDir Path dir) {
        setup(dir);
        model.setCabinetsHidden(block(0, 5, 3, 5), true); // пустая правая колонка
        assertFalse(model.moveCabinets(block(0, 5, 0, 5), 0, 1), "пустую ячейку двигать нельзя");
        CabinetInstance edge = at(0, 4);
        assertTrue(model.moveCabinets(java.util.Set.of(edge.getId()), 0, 1)); // в пустую колонку
        assertTrue(model.moveCabinets(java.util.Set.of(edge.getId()), 0, 1)); // за край: сетка растёт
        assertEquals(7, screen.getCols());
        assertTrue(model.moveCabinets(java.util.Set.of(edge.getId()), 0, -2));
        assertTrue(screen.getCols() <= 6, "нарощенный край убран, экран не разрастается пустой сеткой");
    }

    @Test
    void cabinetsCanBeAddedInAnyPointAndGridGrowsWithHiddenFillers(@TempDir Path dir) {
        setup(dir);
        double x0 = screen.getPosXMm();
        java.util.List<String> ids = model.addCabinetsAtCells(java.util.List.of(new int[]{1, 9}, new int[]{-2, -1}));
        assertEquals(2, ids.size());
        assertEquals(6, screen.getRows());
        assertEquals(11, screen.getCols());
        assertEquals(24 + 2, visible());
        assertEquals(x0 - 500, screen.getPosXMm(), 1e-9, "позиция экрана компенсирует рост влево");
        model.undo();
        assertEquals(4, screen.getRows());
        assertEquals(24, visible());
    }
    @Test
    void circleShrinkKeepsTheBottomCabinetsChainsAndWorldPositions(@TempDir Path dir) {
        setup(dir);
        screen = model.addScreen("Circle_R", type.getId(), 10, 8, 1200, 300.125);
        model.selectScreen(screen);
        var hidden = block(0,0,1,7);
        hidden.addAll(block(2,0,2,1));
        hidden.addAll(block(9,6,9,7));
        hidden.add(at(5,3).getId());
        model.setCabinetsHidden(hidden,true);
        var bottom = at(9,4);
        var first = at(2,3);
        var chain = java.util.List.of(first.getId(), bottom.getId());
        model.addPowerChain(1,chain);
        model.addSignalChain(null,false,chain);
        var depth = model.undoDepth();
        model.updateScreenGrid(screen,screen.getName(),type.getId(),8,8);
        assertEquals(59,visible());
        assertEquals(bottom.getId(),at(7,4).getId());
        assertEquals(first.getId(),at(0,3).getId());
        assertTrue(at(3,3).isHidden());
        assertEquals(1300.125,screen.getPosYMm());
        assertEquals(chain,model.getCurrentScene().getPowerChains().getFirst().getCabinetInstanceIds());
        assertEquals(chain,model.getCurrentScene().getSignalChains().getFirst().getCabinetInstanceIds());
        assertEquals(depth+1,model.undoDepth());
        model.undo();
        assertEquals(10,screen.getRows());
        assertEquals(300.125,screen.getPosYMm());
        assertEquals(bottom.getId(),at(9,4).getId());
        model.redo();
        assertEquals(8,screen.getRows());
        assertEquals(bottom.getId(),at(7,4).getId());
    }

    @Test
    void eraseTrimsOuterBordersTogetherButKeepsTheHoleAndFloorCoordinates(@TempDir Path dir) {
        setup(dir);
        var keep = at(2,4).getId();
        var hidden = block(0,0,0,5);
        hidden.addAll(block(1,0,3,1));
        hidden.addAll(block(1,5,3,5));
        hidden.add(at(2,3).getId());
        screen.getFloorFrameCells().add(new com.vjstb.ledscheme.model.FloorFrameCell(2,4,false,true));
        int depth = model.undoDepth();
        model.removeCabinets(hidden);
        assertEquals(3,screen.getRows());
        assertEquals(3,screen.getCols());
        assertEquals(2000,screen.getPosXMm());
        assertEquals(2500,screen.getPosYMm());
        assertTrue(at(1,1).isHidden());
        assertEquals(keep,at(1,2).getId());
        assertEquals(1,screen.getFloorFrameCells().getFirst().getRow());
        assertEquals(2,screen.getFloorFrameCells().getFirst().getCol());
        assertEquals(depth+1,model.undoDepth());
        model.undo();
        assertEquals(24,visible());
        assertEquals(keep,at(2,4).getId());
    }

    @Test
    void shrinkSpendsBothEmptyMarginsBeforeCuttingOccupiedCells(@TempDir Path dir) {
        setup(dir);
        var reserved = new com.vjstb.ledscheme.model.SignalChain(1, false, java.util.List.of());
        reserved.setBackupPortNumber(5);
        model.getCurrentScene().getSignalChains().add(reserved);
        var outside = block(0,0,3,1);
        outside.addAll(block(0,5,3,5));
        var last = at(2,4).getId();
        model.setCabinetsHidden(outside,true);
        model.updateScreenGrid(screen,screen.getName(),type.getId(),4,4);
        assertEquals(1500,screen.getPosXMm());
        assertEquals(12,visible());
        assertEquals(last,at(2,3).getId());
        model.updateScreenGrid(screen,screen.getName(),type.getId(),4,3);
        assertEquals(2000,screen.getPosXMm());
        assertEquals(12,visible());
        assertEquals(last,at(2,2).getId());
        assertEquals(5,model.getCurrentScene().getSignalChains().getFirst().getBackupPortNumber());
    }

    @Test
    void lastVisibleCellOfTopRowTriggersTrimAndEmptyScreenKeepsItsGrid(@TempDir Path dir) {
        setup(dir);
        model.removeCabinets(block(0,0,0,4));
        assertEquals(4,screen.getRows());
        model.removeOrRestoreCabinet(at(0,5).getId());
        assertEquals(3,screen.getRows());
        assertEquals(2500,screen.getPosYMm());
        model.removeCabinets(block(0,0,2,5));
        assertEquals(0,visible());
        assertEquals(3,screen.getRows());
        assertEquals(6,screen.getCols());
    }
}
