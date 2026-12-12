package com.vjstb.ledscheme.ui;

import com.vjstb.ledscheme.service.tz.TzPdfWriter;
import java.awt.*;
import java.awt.event.MouseEvent;
import java.awt.image.BufferedImage;
import java.util.*;
import javax.swing.SwingUtilities;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

/** Native preview events must select the individual image and commit a drag once, including read-only behavior. */
class TzPreviewCanvasTest {
    @Test void imageSelectionAndResizeAreDeliveredThroughActualMouseEvents() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            TzPreviewCanvas canvas = new TzPreviewCanvas(); canvas.setSize(650, 950);
            var image = new TzPdfWriter.Hit("block", "SCREENS:one", 0, 60, 60, 100, 80, 480);
            var block = new TzPdfWriter.Hit("block", "", 0, 56, 56, 480, 200, 480);
            canvas.setDocument(new TzPdfWriter.Preview(java.util.List.of(new BufferedImage(745, 1053, BufferedImage.TYPE_INT_RGB)), java.util.List.of(image, block)));
            var selected = new ArrayList<TzPdfWriter.Hit>(); var gestures = new ArrayList<TzPreviewCanvas.Gesture>();
            canvas.selection = selected::add; canvas.commit = gestures::add;
            Rectangle bounds = canvas.rect(image);
            mouse(canvas, MouseEvent.MOUSE_PRESSED, bounds.x + 20, bounds.y + 20);
            mouse(canvas, MouseEvent.MOUSE_RELEASED, bounds.x + 20, bounds.y + 20);
            assertEquals("SCREENS:one", selected.get(0).imageKey()); assertTrue(gestures.isEmpty());
            int x = bounds.x + bounds.width, y = bounds.y + bounds.height;
            mouse(canvas, MouseEvent.MOUSE_PRESSED, x, y); mouse(canvas, MouseEvent.MOUSE_DRAGGED, x + 40, y + 30); mouse(canvas, MouseEvent.MOUSE_RELEASED, x + 40, y + 30);
            assertEquals(1, gestures.size()); assertTrue(gestures.get(0).resize()); assertTrue(gestures.get(0).dx() > 30);
            canvas.setEditable(false);
            mouse(canvas, MouseEvent.MOUSE_PRESSED, x, y); mouse(canvas, MouseEvent.MOUSE_RELEASED, x + 40, y + 30);
            assertEquals(1, gestures.size(), "Team templates must remain read-only");
        });
    }
    private static void mouse(Component c, int id, int x, int y) {
        c.dispatchEvent(new MouseEvent(c, id, System.currentTimeMillis(), 0, x, y, 1, false, MouseEvent.BUTTON1));
    }
}
