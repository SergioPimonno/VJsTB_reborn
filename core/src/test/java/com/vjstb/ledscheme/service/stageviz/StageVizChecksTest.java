package com.vjstb.ledscheme.service.stageviz;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.vjstb.ledscheme.model.CabinetInstance;
import com.vjstb.ledscheme.model.CabinetType;
import com.vjstb.ledscheme.model.Project;
import com.vjstb.ledscheme.model.Screen;
import com.vjstb.ledscheme.model.StageVizLayout;
import com.vjstb.ledscheme.model.StageVizPlacement;
import com.vjstb.ledscheme.service.AppModel;
import com.vjstb.ledscheme.store.WorkspaceStore;
import java.io.File;
import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** Этап «3D-сцена», запрос пользователя 2026-11-12: экран в сцене — кабинеты с глубиной; вырезанных кабинетов нет,
 *  маска на них показывается призраком, а полоса «Замечания» предупреждает о пересечениях и о маске «в пустоту».
 *  Тесты проверяют геометрию коробок (границы, UV, глубина) и проверки раскладки. */
class StageVizChecksTest {

    private static AppModel model(Path dir, CabinetType type) {
        AppModel m = new AppModel(new WorkspaceStore(new File(dir.toFile(), "workspace.json")));
        type.setName("Base");
        type.setWidthMm(500);
        type.setHeightMm(500);
        type.setDepthMm(80.0);
        type.setResolutionWidth(128);
        type.setResolutionHeight(128);
        m.addCabinetType(type);
        Project p = m.addProject("P");
        m.selectProject(p);
        m.selectScene(m.addScene("S"));
        return m;
    }

    @Test
    void layoutHasOneBoxPerVisibleCabinetWithDepthAndUv(@TempDir Path dir) {
        CabinetType t = new CabinetType();
        AppModel m = model(dir, t);
        Screen s = m.addScreen("A", t.getId(), 2, 4, 0, 0);
        StageVizCabinetLayout.Layout l = StageVizCabinetLayout.of(s, t, m.getWorkspace());
        assertEquals(8, l.boxes().size());
        assertEquals(2000, l.widthMm(), 1e-6);
        assertEquals(1000, l.heightMm(), 1e-6);
        assertEquals(80, l.maxDepthMm(), 1e-6);
        assertTrue(l.maskOnMissingRectsMm().isEmpty());
        StageVizCabinetLayout.Box last = l.boxes().stream().filter(b -> b.xMm() == 1500 && b.yMm() == 500).findFirst().orElseThrow();
        assertEquals(0.75, last.cabU0(), 1e-9);
        assertEquals(1.0, last.maskU1(), 1e-9);
        assertEquals(1.0, last.maskV1(), 1e-9);
    }

    @Test
    void hiddenCabinetIsNotABoxAndItsBlackMaskIsNotChecked(@TempDir Path dir) {
        CabinetType t = new CabinetType();
        AppModel m = model(dir, t);
        Screen s = m.addScreen("A", t.getId(), 2, 2, 0, 0);
        CabinetInstance first = s.getCabinets().get(0);
        first.setHidden(true);
        StageVizCabinetLayout.Layout l = StageVizCabinetLayout.of(s, t, m.getWorkspace());
        assertEquals(3, l.boxes().size());
        assertTrue(l.maskOnMissingRectsMm().isEmpty(),
                "у вырезанной ячейки маска чёрная (нет контента) — она не считается маской на отсутствующем кабинете");
        assertEquals(1000, l.maskRectMm()[2], 1e-6, "маска покрывает номинальную сетку");
    }

    @Test
    void screenWithoutVisibleCabinetsIsEmptyAndWarned(@TempDir Path dir) {
        CabinetType t = new CabinetType();
        AppModel m = model(dir, t);
        Screen s = m.addScreen("A", t.getId(), 1, 2, 0, 0);
        s.getCabinets().forEach(c -> c.setHidden(true));
        assertTrue(StageVizCabinetLayout.of(s, t, m.getWorkspace()).isEmpty());
        StageVizLayout layout = new StageVizLayout("L");
        List<StageVizChecks.Warning> w = StageVizChecks.check(layout, List.of(
                new StageVizChecks.Item("1", "A", new StageVizPlacement("1", 0, 0, 0, 0), 0, 0, 0, 0, 2)));
        assertEquals(1, w.size());
        assertTrue(w.get(0).text().contains("нет видимых кабинетов"));
    }

    @Test
    void maskOnMissingCabinetsWarnsOnlyInMaskMode() {
        StageVizLayout layout = new StageVizLayout("L");
        StageVizChecks.Item it = new StageVizChecks.Item("1", "A", new StageVizPlacement("1", 0, 0, 0, 0), 2000, 1000, 80, 7, 1);
        assertTrue(StageVizChecks.check(layout, List.of(it)).isEmpty());
        layout.setMaskOverlay(true);
        List<StageVizChecks.Warning> w = StageVizChecks.check(layout, List.of(it));
        assertEquals(1, w.size());
        assertTrue(w.get(0).text().contains("1 ячейка"));
    }

    @Test
    void overlapIsDetectedButTouchingIsNot() {
        StageVizLayout layout = new StageVizLayout("L");
        StageVizChecks.Item a = new StageVizChecks.Item("a", "A", new StageVizPlacement("a", 0, 0, 0, 0), 2000, 1000, 100, 4, 0);
        StageVizChecks.Item touch = new StageVizChecks.Item("b", "B", new StageVizPlacement("b", 2000, 0, 0, 0), 2000, 1000, 100, 4, 0);
        StageVizChecks.Item cross = new StageVizChecks.Item("c", "C", new StageVizPlacement("c", 500, 0, 50, 90), 2000, 1000, 100, 4, 0);
        StageVizChecks.Item above = new StageVizChecks.Item("d", "D", new StageVizPlacement("d", 0, 1000, 0, 0), 2000, 1000, 100, 4, 0);
        assertFalse(StageVizChecks.check(layout, List.of(a, touch)).stream().anyMatch(w -> w.level() == StageVizChecks.Level.ERROR));
        assertTrue(StageVizChecks.check(layout, List.of(a, cross)).stream().anyMatch(w -> w.level() == StageVizChecks.Level.ERROR));
        assertFalse(StageVizChecks.check(layout, List.of(a, above)).stream().anyMatch(w -> w.level() == StageVizChecks.Level.ERROR));
    }

    @Test
    void belowFloorAndOutsideFloorAreReported() {
        StageVizLayout layout = new StageVizLayout("L");
        StageVizChecks.Item low = new StageVizChecks.Item("a", "A", new StageVizPlacement("a", 0, -300, 0, 0), 2000, 1000, 100, 4, 0);
        StageVizChecks.Item far = new StageVizChecks.Item("b", "B", new StageVizPlacement("b", 50000, 0, 0, 0), 2000, 1000, 100, 4, 0);
        List<StageVizChecks.Warning> w = StageVizChecks.check(layout, List.of(low, far));
        assertTrue(w.stream().anyMatch(x -> x.text().contains("ниже пола")));
        assertTrue(w.stream().anyMatch(x -> x.text().contains("за пределами пола")));
    }
}
