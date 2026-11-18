package com.vjstb.ledscheme.ui;

import static org.junit.jupiter.api.Assertions.*;

import com.vjstb.ledscheme.model.SchemaMode;
import com.vjstb.ledscheme.model.SchemaNodeType;
import com.vjstb.ledscheme.settings.*;
import com.vjstb.ledscheme.service.AppModel;
import com.vjstb.ledscheme.store.WorkspaceStore;
import java.awt.*;
import java.awt.event.*;
import java.awt.image.BufferedImage;
import java.nio.file.Path;
import javax.swing.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** Report 2026-11-17: insertion cursor worked but its ghost was invisible; rapid wheel events
 *  combined a new scale with an old scroll position. Exercise the interactive paint path and real viewports. */
class CanvasNavigationRegressionTest {
    private AppModel model(Path dir) {
        AppModel m = new AppModel(new WorkspaceStore(dir.resolve("workspace.json").toFile()));
        m.selectProject(m.addProject("P"));
        m.selectScene(m.addScene("S"));
        return m;
    }

    private SettingsManager settings(Path dir) {
        return new SettingsManager(new SettingsStore(dir.resolve("settings.json").toFile()));
    }

    private BufferedImage paint(JComponent canvas) {
        BufferedImage image = new BufferedImage(canvas.getWidth(), canvas.getHeight(), BufferedImage.TYPE_INT_RGB);
        Graphics2D g = image.createGraphics();
        try { canvas.paint(g); } finally { g.dispose(); }
        return image;
    }

    private JScrollPane scroll(JComponent canvas) {
        JScrollPane scroll = new JScrollPane(canvas);
        scroll.setSize(420, 320);
        scroll.doLayout();
        scroll.getViewport().doLayout();
        return scroll;
    }

    private void wheel(JComponent canvas, Point p, int rotation) {
        canvas.dispatchEvent(new MouseWheelEvent(canvas, MouseEvent.MOUSE_WHEEL, 1,
                InputEvent.CTRL_DOWN_MASK, p.x, p.y, 0, false, MouseWheelEvent.WHEEL_UNIT_SCROLL, 3, rotation));
    }

    @Test
    void ghostIsPaintedInBothRenderersAndNeverExported(@TempDir Path dir) throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            for (SchemaRenderMode mode : SchemaRenderMode.values()) {
                for (boolean populated : new boolean[]{false, true}) {
                    AppModel m = model(dir);
                    if (populated) m.addSchemaNode(SchemaMode.POWER, SchemaNodeType.SOURCE, "A", 40, 40, null);
                    SettingsManager settings = settings(dir);
                    settings.setSchemaRenderMode(mode);
                    SchemaCanvasPanel c = new SchemaCanvasPanel(m, SchemaMode.POWER, settings);
                    c.setSize(900, 600);
                    BufferedImage before = paint(c);
                    BufferedImage exportBefore = c.renderImage(900, 600, false);
                    c.beginPlacement("New block", 200, 100, p -> {});
                    c.dispatchEvent(new MouseEvent(c, MouseEvent.MOUSE_MOVED, 1, 0, 500, 350, 0, false));
                    assertNotEquals(before.getRGB(440, 330), paint(c).getRGB(440, 330),
                            "ghost fill must be visible: " + mode + ", populated=" + populated);
                    assertEquals(exportBefore.getRGB(440, 330), c.renderImage(900, 600, false).getRGB(440, 330));
                    c.cancelPlacement();
                    assertEquals(before.getRGB(440, 330), paint(c).getRGB(440, 330));
                }
            }
        });
    }

    @Test
    void ghostFollowsViewportCoordinatesAtDifferentZoomLevels(@TempDir Path dir) throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            AppModel m = model(dir);
            m.addSchemaNode(SchemaMode.SIGNAL, SchemaNodeType.SOURCE, "Far", 2400, 1800, null);
            SchemaCanvasPanel c = new SchemaCanvasPanel(m, SchemaMode.SIGNAL, settings(dir));
            JViewport vp = scroll(c).getViewport();
            for (double scale : new double[]{0.5, 1.0, 2.0}) {
                c.zoomAround(old -> scale, new Point());
                vp.setViewPosition(new Point(400, 200));
                BufferedImage before = paint(vp);
                java.util.List<Point> placed = new java.util.ArrayList<>();
                c.beginPlacement("New", 200, 100, placed::add);
                Point pos = vp.getViewPosition();
                Point mouse = new Point(pos.x + 150, pos.y + 130);
                c.dispatchEvent(new MouseEvent(c, MouseEvent.MOUSE_MOVED, 1, 0, mouse.x, mouse.y, 0, false));
                assertNotEquals(before.getRGB(135, 120), paint(vp).getRGB(135, 120), "zoom=" + scale);
                Point modelPoint = c.toModelForTest(mouse);
                c.dispatchEvent(new MouseEvent(c, MouseEvent.MOUSE_PRESSED, 1, 0,
                        mouse.x, mouse.y, 1, false, MouseEvent.BUTTON1));
                assertEquals(new Point(modelPoint.x - 100, modelPoint.y - 50), placed.getFirst());
                assertEquals(before.getRGB(135, 120), paint(vp).getRGB(135, 120));
            }
        });
    }

    @Test
    void rapidWheelEventsKeepTheSameModelPointAndLeaveNoDeferredScroll(@TempDir Path dir) throws Exception {
        SchemaCanvasPanel[] canvas = new SchemaCanvasPanel[1];
        JScrollPane[] pane = new JScrollPane[1];
        Point[] finalPosition = new Point[1];
        SwingUtilities.invokeAndWait(() -> {
            AppModel m = model(dir);
            m.addSchemaNode(SchemaMode.SIGNAL, SchemaNodeType.SOURCE, "Far", 2400, 1800, null);
            SchemaCanvasPanel c = new SchemaCanvasPanel(m, SchemaMode.SIGNAL, settings(dir));
            canvas[0] = c;
            JScrollPane sp = pane[0] = scroll(c);
            JViewport vp = sp.getViewport();
            vp.setViewPosition(new Point(600, 400));
            Point cursor = new Point(170, 130);
            Point original = c.toModelForTest(new Point(770, 530));
            for (int i = 0; i < 10; i++) {
                Point pos = vp.getViewPosition();
                wheel(c, new Point(pos.x + cursor.x, pos.y + cursor.y), i < 5 ? -1 : 1);
                pos = vp.getViewPosition();
                Point actual = c.toModelForTest(new Point(pos.x + cursor.x, pos.y + cursor.y));
                assertEquals(original.x, actual.x, 2);
                assertEquals(original.y, actual.y, 2);
            }
            finalPosition[0] = vp.getViewPosition();
        });
        SwingUtilities.invokeAndWait(() -> assertEquals(finalPosition[0], pane[0].getViewport().getViewPosition()));
    }

    @Test
    void sceneZoomKeepsCabinetAnchorThroughAnEntireWheelBurst(@TempDir Path dir) throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            AppModel m = model(dir);
            var type = new com.vjstb.ledscheme.model.CabinetType();
            type.setName("500 mm");
            type.setWidthMm(500);
            type.setHeightMm(500);
            m.addCabinetType(type);
            var screen = m.addScreen("Screen", type.getId(), 8, 10, 0, 0);
            SceneCanvasPanel c = new SceneCanvasPanel(m, settings(dir));
            c.setDetailMode(true, false);
            JScrollPane sp = scroll(c);
            c.fitView();
            JViewport vp = sp.getViewport();
            // Zoom about the origin first, leaving ample room around the subsequent anchor.
            for (int i = 0; i < 10; i++) wheel(c, new Point(40, 40), -1);
            vp.setViewPosition(new Point(100, 70));
            CabinetGrid grid = c.gridGeometry(screen);
            Point cursor = new Point(grid.x() + (int) Math.round(grid.cellW() * 2) - vp.getViewPosition().x,
                    grid.y() + (int) Math.round(grid.cellH() * 2) - vp.getViewPosition().y);
            for (int i = 0; i < 10; i++) {
                Point pos = vp.getViewPosition();
                wheel(c, new Point(pos.x + cursor.x, pos.y + cursor.y), i < 5 ? -1 : 1);
                grid = c.gridGeometry(screen);
                pos = vp.getViewPosition();
                // Cabinet grid rounds the cell size; allow those two cell-roundings plus scroll rounding.
                assertEquals(cursor.x, grid.x() + (int) Math.round(grid.cellW() * 2) - pos.x, 3);
                assertEquals(cursor.y, grid.y() + (int) Math.round(grid.cellH() * 2) - pos.y, 3);
            }
        });
    }

    @Test
    void wideScreenKeepsTheCursorAnchorWhenZoomingOutPastTheFittedBounds(@TempDir Path dir) throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            AppModel m = model(dir);
            var type = new com.vjstb.ledscheme.model.CabinetType();
            type.setName("Fractional grid");
            type.setWidthMm(111);
            type.setHeightMm(173);
            m.addCabinetType(type);
            var screen = m.addScreen("Wide", type.getId(), 20, 40, 0, 0);
            SceneCanvasPanel c = new SceneCanvasPanel(m, settings(dir));
            c.setDetailMode(true, false);
            JScrollPane sp = scroll(c);
            JViewport vp = sp.getViewport();
            for (int[] cell : new int[][]{{0, 0}, {0, 39}, {19, 0}, {19, 39}}) {
                c.fitView();
                CabinetGrid initial = c.gridGeometry(screen);
                Rectangle rect = initial.cell(cell[1], cell[0]);
                Point cursor = new Point(rect.x + rect.width / 2, rect.y + rect.height / 2);
                double col = (cursor.x - initial.x()) / initial.cellW();
                double row = (cursor.y - initial.y()) / initial.cellH();
                for (int i = 0; i < 12; i++) {
                    Point pos = vp.getViewPosition();
                    wheel(c, new Point(pos.x + cursor.x, pos.y + cursor.y), i < 6 ? 1 : -1);
                    sp.doLayout();
                    vp.doLayout();
                    CabinetGrid grid = c.gridGeometry(screen);
                    pos = vp.getViewPosition();
                    assertEquals(cursor.x, grid.x() + col * grid.cellW() - pos.x, 2);
                    assertEquals(cursor.y, grid.y() + row * grid.cellH() - pos.y, 2);
                    // End of the 40-column grid must stay in physical scale, not 40*round(pitch).
                    Rectangle last = c.cabinetRect(screen, screen.cabinetAt(0, 39), grid);
                    assertEquals(Math.round(40 * grid.cellW()), last.x + last.width - grid.x());
                    Object[] hit = c.screenAndCabinetAtForTest(last.x + last.width / 2, last.y + last.height / 2);
                    assertNotNull(hit);
                    assertEquals(screen.cabinetAt(0, 39), hit[1]);
                }
            }
        });
    }

    @Test
    void fractionalCabinetEdgesStayAdjacentAndMatchThePhysicalSpan() {
        var type = new com.vjstb.ledscheme.model.CabinetType();
        type.setWidthMm(111);
        type.setHeightMm(173);
        for (double pitch : new double[]{7.17, 27.75, 51.51}) {
            int previousRight = 40;
            for (int col = 0; col < 50; col++) {
                var cab = new com.vjstb.ledscheme.model.CabinetInstance();
                cab.setColIndex(col);
                Rectangle rect = SchemeRenderer.cabinetScreenRect(cab, type, pitch, 43.25, 40, 40, null);
                assertEquals(previousRight, rect.x);
                previousRight = rect.x + rect.width;
            }
            assertEquals(40 + Math.round(50 * pitch), previousRight);
        }
    }

    @Test
    void sceneGrowthRemovalResizeAndDetailSwitchKeepCamera(@TempDir Path dir) throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            AppModel m = model(dir);
            var near = m.addProjectionSurface("Near");
            SceneCanvasPanel c = new SceneCanvasPanel(m, settings(dir));
            c.setShowSurfaces(true);
            JScrollPane sp = scroll(c);
            c.fitView();
            int initial = surfaceWidth(c, sp.getViewport(), near);
            assertTrue(initial > 100);
            var far = m.addProjectionSurface("Far");
            far.setPosXMm(30000);
            far.setPosYMm(20000);
            c.getPreferredSize();
            assertEquals(initial, surfaceWidth(c, sp.getViewport(), near));
            far.setPosXMm(-30000);
            far.setPosYMm(-20000);
            c.getPreferredSize();
            assertEquals(initial, surfaceWidth(c, sp.getViewport(), near), 1);
            m.deleteProjectionSurface(far);
            assertEquals(initial, surfaceWidth(c, sp.getViewport(), near), 1);
            sp.setSize(480, 350);
            sp.doLayout();
            assertEquals(initial, surfaceWidth(c, sp.getViewport(), near), 1);
            c.setDetailMode(true, true, false);
            assertEquals(initial, surfaceWidth(c, sp.getViewport(), near), 1);
            c.setDetailMode(false, true, true);
            assertEquals(initial, surfaceWidth(c, sp.getViewport(), near), 1);
        });
    }

    private int surfaceWidth(SceneCanvasPanel c, JViewport vp, com.vjstb.ledscheme.model.ProjectionSurface surface) {
        Point pos = vp.getViewPosition();
        int count = 0;
        for (int x = 0; x < vp.getWidth(); x++) {
            if (c.surfaceAtForTest(pos.x + x, pos.y + 80) == surface) count++;
        }
        return count;
    }
}
