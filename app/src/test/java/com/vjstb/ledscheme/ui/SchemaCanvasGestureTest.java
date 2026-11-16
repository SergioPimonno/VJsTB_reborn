package com.vjstb.ledscheme.ui;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.vjstb.ledscheme.model.CardPort;
import com.vjstb.ledscheme.model.EdgeRouteMode;
import com.vjstb.ledscheme.model.EdgeWaypoint;
import com.vjstb.ledscheme.model.PortDirection;
import com.vjstb.ledscheme.model.SchemaEdge;
import com.vjstb.ledscheme.model.SchemaMode;
import com.vjstb.ledscheme.model.SchemaNode;
import com.vjstb.ledscheme.model.SchemaNodeType;
import com.vjstb.ledscheme.service.AppModel;
import com.vjstb.ledscheme.settings.SettingsManager;
import com.vjstb.ledscheme.settings.SettingsStore;
import com.vjstb.ledscheme.store.WorkspaceStore;
import java.awt.event.InputEvent;
import java.awt.event.MouseEvent;
import java.awt.event.MouseWheelEvent;
import java.io.File;
import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Жесты мыши на общей схеме настоящими событиями (страховка этапа Р3 плана docs/next-version/CANVAS_VIEWPORT.md —
 * обработчики мыши переезжают из конструктора панели в отдельный класс, поведение измениться не должно): перенос узла,
 * группы, изменение размера, резинка выделения, перетаскивание излома, зум и панорама.
 */
class SchemaCanvasGestureTest {

    private AppModel model;
    private SchemaCanvasPanel canvas;
    private SchemaNode a;
    private SchemaNode b;
    private SchemaEdge edge;

    private void setup(Path dir) {
        model = new AppModel(new WorkspaceStore(new File(dir.toFile(), "w.json")));
        model.selectProject(model.addProject("P"));
        model.selectScene(model.addScene("S"));
        a = model.addSchemaNode(SchemaMode.SIGNAL, SchemaNodeType.SOURCE, "A", 100, 100, null);
        a.setWidth(200);
        a.setHeight(100);
        b = model.addSchemaNode(SchemaMode.SIGNAL, SchemaNodeType.SOURCE, "B", 500, 100, null);
        b.setWidth(200);
        b.setHeight(100);
        CardPort out = model.addCardToNode(a, "Out", List.of(new CardPort("Ethernet", PortDirection.OUT, 1)))
                .getPorts().get(0);
        CardPort in = model.addCardToNode(b, "In", List.of(new CardPort("Ethernet", PortDirection.IN, 1)))
                .getPorts().get(0);
        edge = model.addSchemaEdge(SchemaMode.SIGNAL, a.getId(), out.getId(), b.getId(), in.getId(), null);
        edge.setRouteMode(EdgeRouteMode.MANUAL);
        edge.setWaypoints(List.of(new EdgeWaypoint(400, 160), new EdgeWaypoint(400, 260)));
        SettingsManager settings = new SettingsManager(new SettingsStore(new File(dir.toFile(), "s.json")));
        canvas = new SchemaCanvasPanel(model, SchemaMode.SIGNAL, settings);
        canvas.setSize(900, 600);
        canvas.renderImage(900, 600, false, 1.0);
    }

    private void fire(int id, int x, int y, int modifiers, int button) {
        canvas.dispatchEvent(new MouseEvent(canvas, id, System.nanoTime(), modifiers, x, y, 1, false, button));
    }

    private void press(int x, int y, int modifiers) {
        fire(MouseEvent.MOUSE_PRESSED, x, y, modifiers, MouseEvent.BUTTON1);
    }

    private void dragTo(int x, int y, int modifiers) {
        fire(MouseEvent.MOUSE_DRAGGED, x, y, modifiers, MouseEvent.BUTTON1);
    }

    private void release(int x, int y, int modifiers) {
        fire(MouseEvent.MOUSE_RELEASED, x, y, modifiers, MouseEvent.BUTTON1);
    }

    private void drag(int x1, int y1, int x2, int y2, int modifiers) {
        press(x1, y1, modifiers);
        dragTo((x1 + x2) / 2, (y1 + y2) / 2, modifiers);
        dragTo(x2, y2, modifiers);
        release(x2, y2, modifiers);
    }

    @Test
    void draggingANodeMovesItAndIsOneUndoStep(@TempDir Path dir) {
        setup(dir);
        int undo = model.undoDepth();
        drag(200, 150, 260, 220, 0);
        assertEquals(160, a.getX(), 1.5);
        assertEquals(170, a.getY(), 1.5);
        assertEquals(undo + 1, model.undoDepth(), "один перенос — одна запись отмены");
        assertTrue(canvas.getSelectedNodes().contains(a));
    }

    @Test
    void shiftSelectedGroupMovesTogether(@TempDir Path dir) {
        setup(dir);
        click(200, 150, InputEvent.SHIFT_DOWN_MASK);
        click(600, 150, InputEvent.SHIFT_DOWN_MASK);
        assertEquals(2, canvas.getSelectedNodes().size());
        drag(200, 150, 230, 190, 0);
        assertEquals(130, a.getX(), 1.5);
        assertEquals(530, b.getX(), 1.5, "второй узел группы поехал вместе с первым");
        assertEquals(a.getY() - 100, b.getY() - 100, 1e-9);
    }

    private void click(int x, int y, int modifiers) {
        press(x, y, modifiers);
        release(x, y, modifiers);
    }

    @Test
    void rubberBandSelectsEveryNodeItTouches(@TempDir Path dir) {
        setup(dir);
        drag(50, 50, 750, 300, 0); // по пустому месту вокруг обоих узлов
        assertEquals(2, canvas.getSelectedNodes().size());
        click(450, 450, 0); // клик по пустому — снимает выделение
        assertEquals(0, canvas.getSelectedNodes().size());
    }

    @Test
    void draggingTheSouthEastHandleResizesTheNode(@TempDir Path dir) {
        setup(dir);
        click(200, 150, 0); // выделить: уголок виден только у выделенного
        double w0 = a.getWidth();
        double h0 = a.getHeight();
        drag((int) (a.getX() + w0) - 4, (int) (a.getY() + h0) - 4, (int) (a.getX() + w0) + 46, (int) (a.getY() + h0) + 26, 0);
        assertEquals(w0 + 46, a.getWidth(), 2, "ширина = курсор минус левый край");
        assertEquals(h0 + 26, a.getHeight(), 2);
    }

    @Test
    void draggingAWaypointOfTheSelectedEdgeMovesIt(@TempDir Path dir) {
        setup(dir);
        canvas.selectSingleEdgeForTest(edge);
        drag(400, 160, 430, 160, 0);
        assertNotEquals(400.0, edge.getWaypoints().get(0).getX(), "излом сдвинут");
        assertEquals(430, edge.getWaypoints().get(0).getX(), 6);
    }

    @Test
    void draggingASegmentMovesEveryEdgeOfTheSelectedGroupAsOneUndoStep(@TempDir Path dir) {
        setup(dir);
        CardPort out2 = model.addCardToNode(a, "Out2", List.of(new CardPort("Ethernet", PortDirection.OUT, 1)))
                .getPorts().get(0);
        CardPort in2 = model.addCardToNode(b, "In2", List.of(new CardPort("Ethernet", PortDirection.IN, 1)))
                .getPorts().get(0);
        SchemaEdge second = model.addSchemaEdge(SchemaMode.SIGNAL, a.getId(), out2.getId(), b.getId(), in2.getId(), null);
        second.setRouteMode(EdgeRouteMode.MANUAL);
        second.setWaypoints(List.of(new EdgeWaypoint(430, 160), new EdgeWaypoint(430, 260)));
        canvas.renderImage(900, 600, false, 1.0);
        canvas.selectSingleEdgeForTest(edge);
        canvas.toggleEdgeSelectionForTest(second);
        assertEquals(2, canvas.getSelectedEdges().size());

        int undo = model.undoDepth();
        drag(400, 245, 440, 245, 0); // не возле середины маршрута: там чип «+ подпись»
        assertEquals(2, canvas.getSelectedEdges().size(), "многовыделение не сброшено нажатием на отрезок");
        assertEquals(440, edge.getWaypoints().get(0).getX(), 6, "главная линия поехала");
        assertEquals(470, second.getWaypoints().get(0).getX(), 6, "вторая выделенная — на ту же дельту");
        assertEquals(undo + 1, model.undoDepth(), "одна запись отмены на всю группу");
        model.undo();
        // отмена подменяет объекты связей снимком — читаем их из модели заново
        for (SchemaEdge e : model.schemaEdgesForCurrentScene(SchemaMode.SIGNAL)) {
            double expected = e.getId().equals(edge.getId()) ? 400 : 430;
            assertEquals(expected, e.getWaypoints().get(0).getX(), 1e-6, "отмена вернула обе линии");
        }
    }

    @Test
    void ctrlWheelZoomsAndPlainWheelLeavesTheScaleAlone(@TempDir Path dir) {
        setup(dir);
        java.awt.Dimension before = canvas.getPreferredSize();
        canvas.dispatchEvent(new MouseWheelEvent(canvas, MouseEvent.MOUSE_WHEEL, System.nanoTime(),
                InputEvent.CTRL_DOWN_MASK, 300, 200, 0, false, MouseWheelEvent.WHEEL_UNIT_SCROLL, 3, -2));
        java.awt.Dimension zoomed = canvas.getPreferredSize();
        assertTrue(zoomed.width > before.width, "Ctrl+колесо вверх приближает: холст стал больше");
        canvas.dispatchEvent(new MouseWheelEvent(canvas, MouseEvent.MOUSE_WHEEL, System.nanoTime(),
                0, 300, 200, 0, false, MouseWheelEvent.WHEEL_UNIT_SCROLL, 3, -2));
        assertEquals(zoomed, canvas.getPreferredSize(), "обычное колесо масштаб не меняет");
    }

    @Test
    void canvasGrowsAheadOfContentAndDoesNotShrinkWhenBlocksComeBack(@TempDir Path dir) {
        setup(dir);
        java.awt.Dimension start = canvas.getPreferredSize();
        a.setX(3000);
        java.awt.Dimension grown = canvas.getPreferredSize();
        assertTrue(grown.width >= 3000 + a.getWidth(), "мир вырос до содержимого");
        a.setX(100);
        assertEquals(grown, canvas.getPreferredSize(), "блок вернули — холст не сжимается, вид не прыгает");
        canvas.fitToWindow();
        assertTrue(canvas.getPreferredSize().width < grown.width, "«Вписать» — единственное, что сжимает холст");
        assertTrue(start.width <= grown.width);
    }

    @Test
    void wheelZoomIsAMultiplicativeStepAndKeepsTheOtherScaleLimits(@TempDir Path dir) {
        setup(dir);
        java.awt.Dimension before = canvas.getPreferredSize();
        for (int i = 0; i < 40; i++) {
            canvas.dispatchEvent(new MouseWheelEvent(canvas, MouseEvent.MOUSE_WHEEL, System.nanoTime(),
                    InputEvent.CTRL_DOWN_MASK, 300, 200, 0, false, MouseWheelEvent.WHEEL_UNIT_SCROLL, 3, -1));
        }
        assertEquals(before.width * 2.5, canvas.getPreferredSize().width, 2, "упёрлись в верхний предел 250 %");
        canvas.zoomToActualSize();
        assertEquals(before.width, canvas.getPreferredSize().width, 2, "«100 %» вернул масштаб 1:1");
    }

    @Test
    void ghostPlacementPutsTheBlockWhereYouClickAndEscCancels(@TempDir Path dir) {
        setup(dir);
        java.util.List<java.awt.Point> placed = new java.util.ArrayList<>();
        canvas.beginPlacement("Новый", 200, 100, placed::add);
        assertTrue(canvas.placementActive());
        fire(MouseEvent.MOUSE_MOVED, 450, 400, 0, MouseEvent.NOBUTTON);
        press(450, 400, 0);
        release(450, 400, 0);
        assertEquals(1, placed.size());
        assertEquals(350, placed.get(0).x, 1, "левый верхний угол = курсор минус половина ширины");
        assertEquals(350, placed.get(0).y, 1);
        assertTrue(!canvas.placementActive(), "после постановки режим выключается");
        assertEquals(100, a.getX(), 1e-9, "клик по пустому месту ничего больше не двигает");

        canvas.beginPlacement("Ещё", 200, 100, placed::add);
        canvas.getActionMap().get("schema-cancel-group-drag").actionPerformed(null); // Esc
        assertTrue(!canvas.placementActive());
        canvas.beginPlacement("И ещё", 200, 100, placed::add);
        fire(MouseEvent.MOUSE_PRESSED, 300, 300, InputEvent.BUTTON3_DOWN_MASK, MouseEvent.BUTTON3);
        assertTrue(!canvas.placementActive(), "правая кнопка отменяет");
        assertEquals(1, placed.size());
    }

    @Test
    void arrowKeysNudgeSelectedBlocksAndRespectLocks(@TempDir Path dir) {
        setup(dir);
        click(200, 150, 0); // выделить A
        double x0 = a.getX();
        canvas.getActionMap().get("schema-nudge-39-0").actionPerformed(null); // →
        assertEquals(x0 + 10, a.getX(), 1e-9);
        canvas.getActionMap().get("schema-nudge-40-1").actionPerformed(null); // Shift+↓
        assertEquals(150, a.getY(), 1e-9);
        a.setPositionLocked(true);
        canvas.getActionMap().get("schema-nudge-39-0").actionPerformed(null);
        assertEquals(x0 + 10, a.getX(), 1e-9, "закреплённый блок стрелками не двигается");
    }

    @Test
    void middleButtonAndRightButtonDoNotMoveNodes(@TempDir Path dir) {
        setup(dir);
        fire(MouseEvent.MOUSE_PRESSED, 200, 150, InputEvent.BUTTON2_DOWN_MASK, MouseEvent.BUTTON2);
        fire(MouseEvent.MOUSE_DRAGGED, 260, 200, InputEvent.BUTTON2_DOWN_MASK, MouseEvent.BUTTON2);
        fire(MouseEvent.MOUSE_RELEASED, 260, 200, InputEvent.BUTTON2_DOWN_MASK, MouseEvent.BUTTON2);
        assertEquals(100, a.getX(), 1e-9);
        assertEquals(100, a.getY(), 1e-9);
    }
}
