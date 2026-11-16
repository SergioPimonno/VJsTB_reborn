package com.vjstb.ledscheme.ui;

import java.awt.Color;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.util.List;
import java.util.function.IntConsumer;
import javax.swing.ButtonGroup;
import javax.swing.JPanel;
import javax.swing.JToggleButton;

/**
 * Переключатель из нескольких вариантов на общей скруглённой подложке («Простой / Эксперт», «L1 / L2 / L3»). Выбранный
 * вариант залит акцентом. Один выбранный вариант всегда есть; смена выбора вызывает {@code onChange} с номером.
 */
public final class SegmentedControl extends JPanel {

    private final List<JToggleButton> buttons = new java.util.ArrayList<>();
    private final boolean pill;
    private IntConsumer onChange = i -> { };
    private boolean silent;

    /** {@code pill} — полностью скруглённые края («Маршрут»); иначе радиус 6 с рамкой («Столы»). */
    public SegmentedControl(List<String> labels, int selected, boolean pill) {
        super(new FlowLayout(FlowLayout.LEFT, 2, 0));
        this.pill = pill;
        setOpaque(false);
        ButtonGroup group = new ButtonGroup();
        for (int i = 0; i < labels.size(); i++) {
            int idx = i;
            JToggleButton b = new JToggleButton(labels.get(i), i == selected) {
                @Override
                protected void paintComponent(Graphics g) {
                    Graphics2D g2 = (Graphics2D) g.create();
                    g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
                    int arc = pill ? getHeight() : 8;
                    if (isSelected()) {
                        g2.setColor(Palette.ACCENT);
                        g2.fillRoundRect(0, 0, getWidth(), getHeight(), arc, arc);
                        setForeground(onAccent());
                    } else {
                        setForeground(Palette.MUTED);
                        if (getModel().isRollover()) {
                            g2.setColor(new Color(255, 255, 255, 18));
                            g2.fillRoundRect(0, 0, getWidth(), getHeight(), arc, arc);
                        }
                    }
                    g2.dispose();
                    super.paintComponent(g);
                }
            };
            b.setFocusable(false);
            b.setContentAreaFilled(false);
            b.setBorderPainted(false);
            b.setOpaque(false);
            b.setRolloverEnabled(true);
            b.setMargin(new java.awt.Insets(0, 14, 0, 14));
            b.addActionListener(e -> {
                if (!silent) {
                    onChange.accept(idx);
                }
            });
            group.add(b);
            buttons.add(b);
            add(b);
        }
    }

    public SegmentedControl onChange(IntConsumer onChange) {
        this.onChange = onChange;
        return this;
    }

    public void select(int index) {
        silent = true;
        buttons.get(index).setSelected(true);
        silent = false;
    }

    /** Тёмный текст на светлом акценте и наоборот. */
    public static Color onAccent() {
        Color a = Palette.ACCENT;
        double lum = (0.299 * a.getRed() + 0.587 * a.getGreen() + 0.114 * a.getBlue()) / 255.0;
        return lum > 0.55 ? new Color(0x0B1A13) : Color.WHITE;
    }

    @Override
    protected void paintComponent(Graphics g) {
        Graphics2D g2 = (Graphics2D) g.create();
        g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        int arc = pill ? getHeight() : 10;
        g2.setColor(pill ? Palette.PANEL.brighter() : Palette.BG);
        g2.fillRoundRect(0, 0, getWidth(), getHeight(), arc, arc);
        if (!pill) {
            g2.setColor(Palette.BORDER);
            g2.drawRoundRect(0, 0, getWidth() - 1, getHeight() - 1, arc, arc);
        }
        g2.dispose();
    }

    @Override
    public Dimension getPreferredSize() {
        Dimension d = super.getPreferredSize();
        return new Dimension(d.width + 4, pill ? 38 : 30);
    }

    @Override
    public Dimension getMaximumSize() {
        return getPreferredSize();
    }
}
