package com.vjstb.ledscheme.ui;

import com.vjstb.ledscheme.AppInfo;
import com.vjstb.ledscheme.ProductIdentity;
import com.vjstb.ledscheme.i18n.UiText;
import com.vjstb.ledscheme.startup.StartupProgress;
import java.awt.*;
import java.awt.image.BufferStrategy;
import java.util.concurrent.locks.LockSupport;

/** Active rendering keeps the wiring animated while Swing builds the main frame on the EDT. */
public final class StartupSplash implements AutoCloseable {
    private record Colors(Color background, Color tile, Color edge, Color primary, Color secondary, Color text, Color title) {}
    private static final Colors ENGINEER = new Colors(new Color(18, 25, 32), new Color(34, 53, 64),
            new Color(71, 99, 110), new Color(78, 211, 191), new Color(247, 183, 96),
            new Color(179, 197, 204), Color.WHITE);
    private static final Colors MANAGER = new Colors(new Color(16, 30, 35), new Color(32, 65, 62),
            new Color(70, 126, 109), new Color(242, 182, 90), new Color(66, 214, 188),
            new Color(184, 210, 198), new Color(242, 182, 90));
    private static Colors colors() { return ProductIdentity.isManager() ? MANAGER : ENGINEER; }
    private final Window window = new Window((Window) null);
    private final Canvas canvas = new Canvas();
    private volatile String stage = UiText.get("splash", "readingSettings");
    private volatile boolean closed;

    public StartupSplash() {
        try {
            window.setType(Window.Type.UTILITY);
            window.setFocusableWindowState(false);
            canvas.setPreferredSize(new Dimension(408, 208));
            canvas.setBackground(colors().background());
            window.setIconImages(AppIcons.loadAppIconImages());
            window.setName(ProductIdentity.name());
            canvas.setIgnoreRepaint(true);
            window.add(canvas);
            window.pack();
            window.setLocationRelativeTo(null);
            window.setVisible(true);
            canvas.createBufferStrategy(2);
            BufferStrategy buffers = canvas.getBufferStrategy();
            Thread.ofPlatform().daemon().name("startup-animation").start(() -> animate(buffers));
        } catch (RuntimeException e) {
            close();
            throw e;
        }
    }

    public void stage(String text) {
        stage = text;
    }

    private void animate(BufferStrategy buffers) {
        long start = System.nanoTime();
        while (!closed) {
            long now = System.nanoTime();
            try {
                Graphics2D g = (Graphics2D) buffers.getDrawGraphics();
                try {
                    StartupProgress progress = StartupProgress.current();
                    String text = progress != null && !progress.description().isEmpty() ? progress.description() : stage;
                    draw(g, (now - start) / 1e9, text, progress == null ? -1 : progress.fraction());
                } finally {
                    g.dispose();
                }
                if (!closed && !buffers.contentsLost()) buffers.show();
            } catch (IllegalStateException disposed) {
                return;
            }
            LockSupport.parkNanos(16_666_667L - (System.nanoTime() - now));
        }
    }

    private static void draw(Graphics2D g, double t, String stage, double fraction) {
        Colors colors = colors();
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g.setColor(colors.background());
        g.fillRect(0, 0, 408, 208);
        g.setFont(new Font(Font.SANS_SERIF, Font.BOLD, 19));
        g.setColor(colors.title());
        g.drawString(ProductIdentity.name(), 22, 31);
        g.setFont(new Font(Font.SANS_SERIF, Font.PLAIN, 13));
        g.setColor(colors.text());
        g.drawString(AppInfo.VERSION, 386 - g.getFontMetrics().stringWidth(AppInfo.VERSION), 30);
        g.drawString(stage, 22, 188);
        for (int row = 0; row < 3; row++) {
            for (int col = 0; col < 8; col++) {
                double progress = Math.clamp((t - (row + col) * .055) / .38, 0, 1);
                if (progress == 0) continue;
                int x = 55 + col * 38;
                int y = 52 + row * 35 + (int) (15 * Math.pow(1 - progress, 2));
                g.setComposite(AlphaComposite.SrcOver.derive((float) progress));
                g.setColor(colors.tile());
                g.fillRoundRect(x, y, 34, 31, 4, 4);
                g.setColor(colors.edge());
                g.drawRoundRect(x, y, 34, 31, 4, 4);
            }
        }
        g.setComposite(AlphaComposite.SrcOver);
        if (fraction >= 0) {
            // calibrated load indicator: the same palette as the tiles and wires, below the description
            g.setColor(colors.tile());
            g.fillRoundRect(22, 196, 364, 3, 3, 3);
            g.setColor(colors.primary());
            g.fillRoundRect(22, 196, (int) Math.round(364 * Math.clamp(fraction, 0, 1)), 3, 3, 3);
        }
        g.setStroke(new BasicStroke(2, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
        wire(g, t - .75, colors.primary(), -4);
        wire(g, t - 1.1, colors.secondary(), 4);
    }

    private static void wire(Graphics2D g, double elapsed, Color color, int offset) {
        if (elapsed < 0) return;
        double head = elapsed * 12;
        g.setColor(color);
        for (int i = 0; i < 23 && i < head; i++) {
            int x = portX(i), y = 68 + i / 8 * 35 + offset;
            double fraction = Math.min(1, head - i);
            int endX = x + (int) ((portX(i + 1) - x) * fraction);
            int endY = y + (int) ((((i + 1) / 8 - i / 8) * 35) * fraction);
            g.drawLine(x, y, endX, endY);
            g.fillOval(x - 2, y - 2, 5, 5);
        }
        // Once connected, a travelling indicator keeps showing activity during longer loads.
        double pulse = head % 23;
        int i = (int) pulse;
        double fraction = pulse - i;
        int x = (int) (portX(i) + (portX(i + 1) - portX(i)) * fraction);
        int y = (int) (68 + 35 * (i / 8 + ((i + 1) / 8 - i / 8) * fraction)) + offset;
        g.setColor(Color.WHITE);
        g.fillOval(x - 2, y - 2, 5, 5);
    }

    private static int portX(int index) {
        int col = index % 8;
        return 72 + (index / 8 % 2 == 0 ? col : 7 - col) * 38;
    }

    @Override public void close() {
        closed = true;
        window.dispose();
    }
}
