package com.vjstb.ledscheme.ui;

import com.vjstb.ledscheme.model.Screen;
import com.vjstb.ledscheme.service.AppModel;
import com.vjstb.ledscheme.settings.SettingsManager;
import com.vjstb.ledscheme.theme.ParameterContext;
import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Dimension;
import java.awt.FontMetrics;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.awt.geom.Rectangle2D;
import java.util.LinkedHashMap;
import java.util.Map;
import javax.swing.JPanel;
import javax.swing.SwingUtilities;

/**
 * The scene seen from the front: the floor, every screen at its real size and place, the selected one filled with the
 * accent, its name and size above, and three readiness dots (power, signal, mask) below. Clicking a screen selects it in
 * the model. It is a view of the model, so it repaints when the model changes and holds no state of its own.
 */
final class FrontViewPanel extends JPanel {
    private final AppModel model;
    private final SettingsManager settings;
    private final Map<Rectangle2D, Screen> hit = new LinkedHashMap<>();
    private final AppModel.Listener modelListener = () -> SwingUtilities.invokeLater(this::repaint);

    FrontViewPanel(AppModel model, SettingsManager settings) {
        this.model = model;
        this.settings = settings;
        setOpaque(false);
        setPreferredSize(new Dimension(320, 172));
        addMouseListener(new MouseAdapter() {
            @Override public void mousePressed(MouseEvent e) {
                for (var entry : hit.entrySet()) {
                    if (entry.getKey().contains(e.getPoint())) {
                        model.selectScreen(entry.getValue());
                        return;
                    }
                }
            }
        });
    }

    @Override public void addNotify() {
        super.addNotify();
        model.addListener(modelListener);
    }

    @Override public void removeNotify() {
        model.removeListener(modelListener);
        super.removeNotify();
    }

    private static Color accent() {
        Color c = javax.swing.UIManager.getColor("Component.accentColor");
        return c == null ? new Color(0x58A6FF) : c;
    }

    private Boolean flag(String param, Screen s) {
        var p = com.vjstb.ledscheme.theme.ParameterCatalog.find(param);
        if (p == null) return null;
        var c = ParameterContext.of(model, settings, "screen:" + s.getId(), new ParameterContext.Cache());
        if (p.unavailable(c) != null) return null;
        Object v = p.read().apply(c);
        return v instanceof Boolean b ? b : null;
    }

    @Override protected void paintComponent(Graphics g) {
        super.paintComponent(g);
        hit.clear();
        var scene = model.getCurrentScene();
        if (scene == null || scene.getScreens().isEmpty()) return;
        Graphics2D g2 = (Graphics2D) g.create();
        g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        Color fg = getForeground() == null ? Color.GRAY : getForeground();
        double minX = Double.MAX_VALUE, maxX = -Double.MAX_VALUE, maxH = 1;
        Map<Screen, double[]> size = new LinkedHashMap<>();
        for (Screen s : scene.getScreens()) {
            var stats = ParameterContext.of(model, settings, "screen:" + s.getId(), new ParameterContext.Cache()).screenStats();
            double w = stats == null ? 0 : stats.physicalWidthMm(), h = stats == null ? 0 : stats.physicalHeightMm();
            size.put(s, new double[] {w, h});
            minX = Math.min(minX, s.getPosXMm());
            maxX = Math.max(maxX, s.getPosXMm() + w);
            maxH = Math.max(maxH, h);
        }
        double spanW = Math.max(1, maxX - minX);
        int padX = 16, top = 34, bottom = 22;
        double k = Math.min((getWidth() - 2 * padX) / spanW, (getHeight() - top - bottom) / maxH);
        if (k <= 0) { g2.dispose(); return; }
        int floorY = getHeight() - bottom;
        g2.setColor(new Color(fg.getRed(), fg.getGreen(), fg.getBlue(), 60));
        g2.drawLine(padX / 2, floorY, getWidth() - padX / 2, floorY);
        FontMetrics fm = g2.getFontMetrics();
        Screen current = model.getCurrentScreen();
        for (var e : size.entrySet()) {
            Screen s = e.getKey();
            double w = e.getValue()[0], h = e.getValue()[1];
            double x = padX + (s.getPosXMm() - minX) * k, y = floorY - h * k;
            var box = new Rectangle2D.Double(x, y, Math.max(3, w * k), Math.max(3, h * k));
            boolean selected = current != null && current.getId().equals(s.getId());
            g2.setColor(selected ? new Color(accent().getRed(), accent().getGreen(), accent().getBlue(), 90)
                    : new Color(fg.getRed(), fg.getGreen(), fg.getBlue(), 40));
            g2.fill(box);
            g2.setColor(selected ? accent() : new Color(fg.getRed(), fg.getGreen(), fg.getBlue(), 140));
            g2.setStroke(new BasicStroke(selected ? 2.5f : 1f));
            g2.draw(box);
            String label = s.getName() + "  " + String.format("%.1f×%.1f м", w / 1000, h / 1000);
            g2.setColor(fg);
            g2.drawString(label, (float) box.getX(), (float) (box.getY() - 6));
            String[] dots = {"screen.powered", "screen.chained", "screen.mask.ready"};
            for (int i = 0; i < dots.length; i++) {
                Boolean on = flag(dots[i], s);
                g2.setColor(on == null ? new Color(0x80808080, true) : on ? new Color(0x4CC38A) : new Color(0xE5A33D));
                g2.fillOval((int) box.getX() + i * 12, floorY + 6, 7, 7);
            }
            hit.put(new Rectangle2D.Double(box.getX(), box.getY() - 18, Math.max(box.getWidth(), 40), box.getHeight() + 18 + bottom), s);
        }
        g2.dispose();
    }
}
