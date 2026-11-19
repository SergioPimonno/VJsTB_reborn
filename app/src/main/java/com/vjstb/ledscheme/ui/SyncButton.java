package com.vjstb.ledscheme.ui;

import com.vjstb.ledscheme.i18n.UiText;
import java.awt.Component;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import javax.swing.Icon;
import javax.swing.JButton;
import javax.swing.Timer;

/**
 * Маленькая кнопка синхронизации: две круговые стрелки. Пока идёт синхронизация ({@link #setBusy}), стрелки вращаются, а
 * кнопка недоступна. Вращение — таймер в 40 мс только на время работы; без неё кнопка ничего не перерисовывает.
 */
final class SyncButton extends JButton {

    private double angle;
    private final Icon base = ShellIcons.of("refresh", 18);
    private final Timer timer = new Timer(40, e -> {
        angle = (angle + 0.35) % (Math.PI * 2);
        repaint();
    });

    SyncButton() {
        setIcon(new Icon() {
            @Override
            public void paintIcon(Component c, Graphics g, int x, int y) {
                Graphics2D g2 = (Graphics2D) g.create();
                g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
                g2.rotate(angle, x + getIconWidth() / 2.0, y + getIconHeight() / 2.0);
                base.paintIcon(c, g2, x, y);
                g2.dispose();
            }

            @Override
            public int getIconWidth() {
                return base.getIconWidth();
            }

            @Override
            public int getIconHeight() {
                return base.getIconHeight();
            }
        });
        setToolTipText(UiText.get("mainMenus", "sync.library.tip"));
        setFocusable(false);
        putClientProperty("JButton.buttonType", "toolBarButton");
        setMaximumSize(getPreferredSize());
    }

    void setBusy(boolean busy) {
        setEnabled(!busy);
        if (busy) {
            timer.start();
        } else {
            timer.stop();
            angle = 0;
            repaint();
        }
    }
}
