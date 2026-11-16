package com.vjstb.ledscheme.ui;

import java.awt.BasicStroke;
import java.awt.Dimension;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.geom.Arc2D;
import javax.swing.JComponent;

/** Кольцо прогресса («Готово 1 из 6» в облике «Маршрут»): серое кольцо и акцентная дуга по доле {@code fraction}. */
public final class ProgressRing extends JComponent {

    private double fraction;

    public ProgressRing() {
        setPreferredSize(new Dimension(64, 64));
        setOpaque(false);
    }

    public void setFraction(double fraction) {
        this.fraction = Math.max(0, Math.min(1, fraction));
        repaint();
    }

    @Override
    protected void paintComponent(Graphics g) {
        Graphics2D g2 = (Graphics2D) g.create();
        g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g2.setRenderingHint(RenderingHints.KEY_STROKE_CONTROL, RenderingHints.VALUE_STROKE_PURE);
        float w = 6f;
        int d = Math.min(getWidth(), getHeight()) - (int) w;
        int x = (getWidth() - d) / 2;
        int y = (getHeight() - d) / 2;
        g2.setStroke(new BasicStroke(w, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
        g2.setColor(Palette.PANEL.brighter());
        g2.drawOval(x, y, d, d);
        if (fraction > 0) {
            g2.setColor(Palette.ACCENT);
            g2.draw(new Arc2D.Double(x, y, d, d, 90, -360 * fraction, Arc2D.OPEN));
        }
        g2.dispose();
    }
}
