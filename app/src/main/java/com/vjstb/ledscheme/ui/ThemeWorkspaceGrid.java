package com.vjstb.ledscheme.ui;

import com.vjstb.ledscheme.theme.VisualTheme.Region;
import com.vjstb.ledscheme.theme.VisualTheme.Workspace;
import java.awt.BorderLayout;
import java.util.function.Function;
import javax.swing.JButton;
import javax.swing.JComponent;
import javax.swing.JMenuItem;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JToolBar;

/** Positions native shell components; navigation, stage state and focus still belong to their shell. */
final class ThemeWorkspaceGrid extends JPanel {
    private final Workspace layout;
    private final Function<String, JMenuItem> resolve;
    private final JToolBar toolbar = new JToolBar();
    private final JScrollPane stages;
    private final JComponent cards;
    private final JScrollPane tools;

    ThemeWorkspaceGrid(Workspace layout, JComponent navigation, JComponent cards, Function<String, JMenuItem> resolve) {
        this(layout, navigation, cards, null, resolve);
    }

    ThemeWorkspaceGrid(Workspace layout, JComponent navigation, JComponent cards, JComponent shellHeader,
                       Function<String, JMenuItem> resolve) {
        super(null);
        this.layout = layout;
        this.cards = cards;
        this.resolve = resolve;
        stages = scrollStrip(navigation);
        Region toolRegion = layout.regions().tools();
        toolbar.setOrientation(toolRegion.h() > toolRegion.w() ? JToolBar.VERTICAL : JToolBar.HORIZONTAL);
        toolbar.setFloatable(false);
        JPanel controls = new JPanel(new BorderLayout());
        if (shellHeader != null) controls.add(shellHeader, BorderLayout.NORTH);
        controls.add(toolbar, BorderLayout.CENTER);
        tools = scrollStrip(controls);
        add(stages);
        add(cards);
        add(tools);
        refreshActions();
    }

    private static JScrollPane scrollStrip(JComponent strip) {
        JPanel holder = new JPanel(new BorderLayout());
        holder.add(strip, BorderLayout.NORTH);
        JScrollPane scroll = new JScrollPane(holder);
        scroll.setBorder(null);
        return scroll;
    }

    void refreshActions() {
        toolbar.removeAll();
        for (String id : layout.actions()) {
            JMenuItem item = resolve.apply(id);
            if (item == null) continue;
            JButton button = new JButton(item.getText());
            button.setToolTipText(item.getToolTipText());
            button.setActionCommand(id);
            button.addActionListener(e -> {
                // Menus are rebuilt on module changes. A stale button must never call the old menu item.
                JMenuItem current = resolve.apply(id);
                if (current != null) current.doClick(0);
            });
            toolbar.add(button);
        }
        toolbar.revalidate();
        toolbar.repaint();
    }

    @Override public void doLayout() {
        place(stages, layout.regions().stages());
        place(cards, layout.regions().workspace());
        place(tools, layout.regions().tools());
    }

    private void place(JComponent component, Region r) {
        // Round shared edges identically, including when the frame size is not divisible by twelve.
        int left = getWidth() * r.x() / Workspace.GRID_SIZE;
        int top = getHeight() * r.y() / Workspace.GRID_SIZE;
        int right = getWidth() * (r.x() + r.w()) / Workspace.GRID_SIZE;
        int bottom = getHeight() * (r.y() + r.h()) / Workspace.GRID_SIZE;
        component.setBounds(left, top, right - left, bottom - top);
    }
}
