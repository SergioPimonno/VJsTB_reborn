package com.vjstb.ledscheme.ui;

import java.awt.Color;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.LayoutManager;
import java.awt.RenderingHints;
import java.util.function.Supplier;
import javax.swing.JPanel;

/**
 * Панель-карточка со скруглёнными углами и сплошной заливкой (без теней и размытия: отрисовка остаётся дешёвой). Цвет
 * берётся из поставщика при каждой отрисовке, поэтому следует за темой. Необязательная рамка в 1 пиксель нужна облику
 * «Рабочие столы»; в «Маршруте» карточки различаются только тоном.
 */
public class RoundedPanel extends JPanel {

    private final int arc;
    private final Supplier<Color> fill;
    private Supplier<Color> border;

    public RoundedPanel(LayoutManager layout, int arc, Supplier<Color> fill) {
        super(layout);
        this.arc = arc;
        this.fill = fill;
        setOpaque(false);
    }

    /** Рамка в 1 пиксель; {@code null} убирает рамку. */
    public RoundedPanel border(Supplier<Color> border) {
        this.border = border;
        repaint();
        return this;
    }

    @Override
    protected void paintComponent(Graphics g) {
        Graphics2D g2 = (Graphics2D) g.create();
        g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g2.setColor(fill.get());
        g2.fillRoundRect(0, 0, getWidth(), getHeight(), arc, arc);
        if (border != null) {
            g2.setColor(border.get());
            g2.drawRoundRect(0, 0, getWidth() - 1, getHeight() - 1, arc, arc);
        }
        g2.dispose();
        super.paintComponent(g);
    }
}
