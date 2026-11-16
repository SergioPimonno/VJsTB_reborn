package com.vjstb.ledscheme.ui;

import java.awt.Color;
import java.awt.Component;
import java.awt.Container;
import java.awt.Font;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.Insets;
import java.awt.RenderingHints;
import javax.swing.JComponent;
import javax.swing.border.AbstractBorder;
import javax.swing.border.CompoundBorder;
import javax.swing.border.TitledBorder;

/**
 * Рамка-карточка для секций боковых панелей в новых обликах: вместо линии с заголовком — скруглённая плашка с подписью
 * капсом. В «Маршруте» плашка залита тоном без обводки, в «Столах» без заливки с обводкой в 1 пиксель. Рамка сама рисует
 * заливку до дочерних компонентов, поэтому секцию достаточно сделать прозрачной: ни родитель, ни раскладка не меняются.
 */
public final class CardBorder extends AbstractBorder {

    private final String title;
    private final boolean filled;

    public CardBorder(String title, boolean filled) {
        this.title = title == null ? "" : title;
        this.filled = filled;
    }

    /**
     * Заменяет заголовочные рамки секций ({@link UiKit#section}, {@link UiKit#dynamicSection}) внутри {@code root} на
     * карточки. Содержимое и раскладка секций не затрагиваются.
     */
    public static void restyleSections(Container root, UiShellKind kind) {
        if (kind == null || kind == UiShellKind.CLASSIC) {
            return;
        }
        boolean filled = kind == UiShellKind.GUIDE;
        for (Component c : root.getComponents()) {
            if (c instanceof JComponent jc && jc.getBorder() instanceof CompoundBorder cb
                    && cb.getOutsideBorder() instanceof TitledBorder tb) {
                jc.setBorder(new CardBorder(tb.getTitle(), filled));
                jc.setOpaque(false);
                clearOpaque(jc);
            }
            if (c instanceof Container ct) {
                restyleSections(ct, kind);
            }
        }
    }

    /** Прозрачные внутренние панели, чтобы заливка карточки была видна под ними (поля ввода и кнопки не трогаем). */
    private static void clearOpaque(Container c) {
        for (Component ch : c.getComponents()) {
            if (ch.getClass() == javax.swing.JPanel.class) {
                ((javax.swing.JPanel) ch).setOpaque(false);
            }
            if (ch instanceof Container cc && !(ch instanceof javax.swing.JScrollPane) && !(ch instanceof javax.swing.text.JTextComponent)) {
                clearOpaque(cc);
            }
        }
    }

    @Override
    public void paintBorder(Component c, Graphics g, int x, int y, int w, int h) {
        Graphics2D g2 = (Graphics2D) g.create();
        g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g2.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
        int arc = filled ? 16 : 8;
        if (filled) {
            g2.setColor(Palette.PANEL.brighter());
            g2.fillRoundRect(x, y, w, h, arc, arc);
        } else {
            g2.setColor(Palette.BORDER);
            g2.drawRoundRect(x, y, w - 1, h - 1, arc, arc);
        }
        Font f = c.getFont().deriveFont(Font.BOLD, Math.max(10f, c.getFont().getSize2D() - 2f));
        g2.setFont(f);
        g2.setColor(Palette.MUTED);
        g2.drawString(title.toUpperCase(), x + 14, y + 8 + g2.getFontMetrics().getAscent());
        g2.dispose();
    }

    @Override
    public Insets getBorderInsets(Component c) {
        return new Insets(32, 14, 12, 14);
    }

    @Override
    public Insets getBorderInsets(Component c, Insets insets) {
        insets.set(32, 14, 12, 14);
        return insets;
    }
}
