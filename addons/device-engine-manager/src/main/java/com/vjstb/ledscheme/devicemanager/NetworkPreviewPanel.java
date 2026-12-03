package com.vjstb.ledscheme.devicemanager;

import java.awt.*;
import java.awt.image.BufferedImage;
import javax.swing.JPanel;

/** Displays the existing host canvas raster, fitting the available panel.
 * It has no project model, editing actions, network services or polling timer. */
final class NetworkPreviewPanel extends JPanel {
    private BufferedImage image;
    private String message = "Сетевой план пуст";
    NetworkPreviewPanel() { getAccessibleContext().setAccessibleName("Сетевой план текущей сцены"); }
    void update(BufferedImage image, String message) {
        if (this.image == image && java.util.Objects.equals(this.message, message)) return;
        this.image = image; this.message = message; repaint();
    }
    protected void paintComponent(Graphics graphics) {
        super.paintComponent(graphics); var copy = (Graphics2D) graphics.create();
        try {
            if (image == null) {
                copy.setColor(getForeground()); String text = message == null || message.isBlank() ? "Сетевой план пуст" : message;
                copy.drawString(text, 16, Math.max(28, getHeight() / 2)); return;
            }
            double scale = Math.min(1, Math.min((double) Math.max(1, getWidth() - 24) / image.getWidth(),
                    (double) Math.max(1, getHeight() - 24) / image.getHeight()));
            int width = Math.max(1, (int) Math.round(image.getWidth() * scale)), height = Math.max(1, (int) Math.round(image.getHeight() * scale));
            copy.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
            copy.drawImage(image, (getWidth() - width) / 2, (getHeight() - height) / 2, width, height, null);
        } finally { copy.dispose(); }
    }
}
