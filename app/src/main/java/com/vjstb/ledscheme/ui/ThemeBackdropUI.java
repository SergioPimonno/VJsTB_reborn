package com.vjstb.ledscheme.ui;

import com.formdev.flatlaf.ui.FlatPanelUI;
import java.awt.*;
import javax.swing.*;
import javax.swing.plaf.ComponentUI;

/** Apply a theme backdrop to the window surfaces, leaving custom diagram painters alone. */
public final class ThemeBackdropUI extends FlatPanelUI {
    private ThemeBackdropUI() { super(false); }
    public static ComponentUI createUI(JComponent c) { return new ThemeBackdropUI(); }
    @Override public void update(Graphics graphics, JComponent c) {
        super.update(graphics, c);
        var theme = StartupTheme.active();
        if (theme == null || !c.isOpaque() || c.getClass() != JPanel.class
                || !java.util.Objects.equals(c.getBackground(),UIManager.getColor("Panel.background"))) return;
        Graphics2D g = (Graphics2D) graphics.create();
        try {
            Color accent = Color.decode(theme.colors().get("accent"));
            Color tint = new Color(accent.getRed(),accent.getGreen(),accent.getBlue(),36);
            if ("grid".equals(theme.backdrop())) {
                g.setColor(tint);
                Rectangle clip = g.getClipBounds();
                if (clip == null) clip = new Rectangle(c.getSize());
                for (int x=clip.x-Math.floorMod(clip.x,16);x<clip.x+clip.width;x+=16) g.drawLine(x,clip.y,x,clip.y+clip.height);
                for (int y=clip.y-Math.floorMod(clip.y,16);y<clip.y+clip.height;y+=16) g.drawLine(clip.x,y,clip.x+clip.width,y);
            } else if ("light".equals(theme.backdrop())) {
                g.setPaint(new GradientPaint(0,0,tint,Math.max(1,c.getWidth()),Math.max(1,c.getHeight()),new Color(0,0,0,0)));
                g.fillRect(0,0,c.getWidth(),c.getHeight());
            }
        } finally { g.dispose(); }
    }
}
