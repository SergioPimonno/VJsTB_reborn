package com.vjstb.ledscheme.ui;

import java.awt.BorderLayout;
import java.awt.Component;
import java.awt.Container;
import javax.swing.JComponent;

/** Keep the stage's native BorderLayout and lay out user-added siblings above it. */
public class StageLayerLayout extends BorderLayout {
    static final String SLOT = "ave.theme.stageLayer";

    public static boolean hasLayers(Container stage) {
        for (int i=0; i<stage.getComponentCount(); i++) if (isLayer(stage.getComponent(i))) return true;
        return false;
    }

    private static boolean isLayer(Component child) {
        return child instanceof JComponent c && c.getClientProperty(SLOT) != null;
    }

    @Override public void addLayoutComponent(Component child, Object constraint) {
        if (!SLOT.equals(constraint)) super.addLayoutComponent(child, constraint);
    }

    @Override public void layoutContainer(Container stage) {
        super.layoutContainer(stage);
        int left = 8, top = 8, column = 0;
        for (int i = stage.getComponentCount() - 1; i >= 0; i--) {
            Component child = stage.getComponent(i);
            if (!isLayer(child)) continue;
            var preferred = child.getPreferredSize();
            int w = Math.max(1, Math.min(preferred.width, stage.getWidth() - 16));
            int h = Math.max(1, Math.min(preferred.height, stage.getHeight() - 16));
            if (top > 8 && top + h > stage.getHeight()) {
                left += column + 8;
                top = 8;
                column = 0;
            }
            child.setBounds(Math.max(0, Math.min(left, stage.getWidth()-w)), top, w, h);
            column = Math.max(column, w);
            top += h + 6;
        }
    }
}
