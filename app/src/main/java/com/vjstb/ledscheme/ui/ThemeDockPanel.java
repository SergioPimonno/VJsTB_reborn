package com.vjstb.ledscheme.ui;

import com.vjstb.ledscheme.i18n.UiText;
import com.vjstb.ledscheme.theme.VisualTheme.PanelOption;
import java.awt.*;
import java.util.LinkedHashMap;
import java.util.Map;
import javax.swing.*;

/** Hosts the original stage components. Changing presentation never rebuilds their data or listeners. */
public final class ThemeDockPanel extends JPanel {
    private final JPanel base = new JPanel(new BorderLayout());
    private final JComponent center;
    private final JButton panels;
    private final Map<String, Dock> docks = new LinkedHashMap<>();
    private final Map<String, JPanel> edges = new LinkedHashMap<>();
    private final JPanel backdrop = new JPanel();
    private Dock overlay;
    private final JLayeredPane layers = new JLayeredPane() {
        @Override public Dimension getPreferredSize() { return base.getPreferredSize(); }
        @Override public Dimension getMinimumSize() { return new Dimension(0, 0); }
        @Override public void doLayout() {
            base.setBounds(0, 0, getWidth(), getHeight());
            base.doLayout();
            if (overlay == null) return;
            Rectangle r = center.getBounds();
            backdrop.setBounds(r);
            Dimension size = overlay.body.getPreferredSize();
            if (overlay.side()) {
                int width = Math.min(r.width, size.width);
                if (BorderLayout.EAST.equals(overlay.edge)) r.x += r.width - width;
                r.width = width;
            } else {
                int height = Math.min(r.height, size.height);
                if (BorderLayout.SOUTH.equals(overlay.edge)) r.y += r.height - height;
                r.height = height;
            }
            overlay.body.setBounds(r);
        }
    };

    public ThemeDockPanel(JComponent center, JButton panelsButton) {
        super(new BorderLayout());
        this.center = center;
        panels = panelsButton;
        panels.setVisible(false);
        panels.addActionListener(e -> panelsMenu().show(panels, 0, panels.getHeight()));
        base.add(center, BorderLayout.CENTER);
        layers.add(base, JLayeredPane.DEFAULT_LAYER);
        add(layers);
        backdrop.setOpaque(false);
        backdrop.addMouseListener(new java.awt.event.MouseAdapter() {
            @Override public void mousePressed(java.awt.event.MouseEvent event) { closeOverlay(); }
        });
    }

    /** Use a BorderLayout edge. Multiple panels on the same horizontal edge stack in registration order. */
    public void addDock(String key, String title, JComponent content, String edge, PanelOption rule) {
        if (!java.util.List.of(BorderLayout.WEST, BorderLayout.EAST, BorderLayout.NORTH, BorderLayout.SOUTH).contains(edge)
                || docks.containsKey(key)) throw new IllegalArgumentException(key + " / " + edge);
        Dock dock = new Dock(title, content, edge, rule);
        docks.put(key, dock);
        JPanel rail = edges.computeIfAbsent(edge, k -> {
            JPanel p = new JPanel() {
                @Override public Dimension getPreferredSize() {
                    Dimension d = super.getPreferredSize();
                    int width = base.getWidth(), height = base.getHeight();
                    if (dock.side() && width > 0) d.width = Math.min(d.width, Math.max(32, width * 2 / 5));
                    if (!dock.side() && height > 0) d.height = Math.min(d.height, Math.max(24, height * 2 / 5));
                    return d;
                }
            };
            p.setLayout(new BoxLayout(p, dock.side() ? BoxLayout.X_AXIS : BoxLayout.Y_AXIS));
            base.add(p, edge);
            return p;
        });
        rail.add(dock.slot);
        dock.update();
    }

    /** Preserve the presentation state while a stage temporarily lacks the module or selection. */
    public void setDockAvailable(String key, boolean available) {
        Dock d = docks.get(key);
        if (d != null && d.available != available) {
            d.available = available;
            d.update();
        }
    }

    private static String label(String key) { return UiText.get("themeDock", key); }

    private JPopupMenu panelsMenu() {
        JPopupMenu menu = new JPopupMenu();
        for (Dock d : docks.values()) {
            if (d.available) {
                JMenuItem item = new JMenuItem(d.title);
                item.addActionListener(e -> d.setState("open"));
                menu.add(item);
            }
        }
        return menu;
    }

    private void closeOverlay() {
        if (overlay == null) return;
        overlay.body.unregisterKeyboardAction(KeyStroke.getKeyStroke("ESCAPE"));
        layers.remove(overlay.body);
        layers.remove(backdrop);
        overlay = null;
        layers.revalidate();
        layers.repaint();
    }

    /** Keep the title readable without reserving the full sidebar width. */
    private record EdgeLabel(String text, boolean left) implements Icon {
        @Override public int getIconWidth() { return UIManager.getFont("Button.font").getSize() + 6; }
        @Override public int getIconHeight() {
            Font font = UIManager.getFont("Button.font");
            return (int) Math.ceil(font.getStringBounds(text, new java.awt.font.FontRenderContext(null, true, true)).getWidth()) + 4;
        }
        @Override public void paintIcon(Component c, Graphics g, int x, int y) {
            Graphics2D rotated = (Graphics2D) g.create();
            try {
                rotated.translate(x + (left ? 0 : getIconWidth()), y + (left ? getIconHeight() : 0));
                rotated.rotate(left ? -Math.PI / 2 : Math.PI / 2);
                rotated.setColor(c.getForeground());
                rotated.setFont(UIManager.getFont("Button.font"));
                rotated.drawString(text, 2, rotated.getFontMetrics().getAscent());
            } finally { rotated.dispose(); }
        }
    }

    private final class Dock {
        final String title, edge;
        final PanelOption rule;
        final JPanel slot = new JPanel(new BorderLayout());
        final JPanel body = new JPanel(new BorderLayout());
        final JButton tab = new JButton();
        boolean available = true;
        String state;

        Dock(String title, JComponent content, String edge, PanelOption rule) {
            this.title = title;
            this.edge = edge;
            this.rule = rule;
            state = rule.start();
            JPanel head = new JPanel(new BorderLayout());
            head.add(new JLabel(title));
            JButton options = new JButton("▾");
            options.setMargin(new Insets(1, 6, 1, 6));
            options.setToolTipText(title);
            options.getAccessibleContext().setAccessibleName(title + " — " + label("panels"));
            options.addActionListener(e -> {
                JPopupMenu menu = new JPopupMenu();
                action(menu, "open", true);
                action(menu, "fold", rule.fold());
                action(menu, "slide", rule.slide());
                action(menu, "hide", rule.hide());
                menu.show(options, 0, options.getHeight());
            });
            if (rule.fold() || rule.hide() || rule.slide()) head.add(options, BorderLayout.LINE_END);
            body.add(head, BorderLayout.NORTH);
            body.add(content);
            tab.setMargin(new Insets(2, 4, 2, 4));
            tab.addActionListener(e -> {
                if (!"slide".equals(state)) { setState("open"); return; }
                boolean alreadyOpen = overlay == this;
                closeOverlay();
                if (!alreadyOpen) {
                    overlay = this;
                    body.registerKeyboardAction(escape -> {
                        closeOverlay();
                        tab.requestFocusInWindow();
                    }, KeyStroke.getKeyStroke("ESCAPE"), JComponent.WHEN_ANCESTOR_OF_FOCUSED_COMPONENT);
                    layers.add(backdrop, JLayeredPane.PALETTE_LAYER);
                    layers.add(body, JLayeredPane.MODAL_LAYER);
                    layers.revalidate();
                    layers.repaint();
                    options.requestFocusInWindow();
                }
            });
        }

        boolean side() { return BorderLayout.WEST.equals(edge) || BorderLayout.EAST.equals(edge); }

        void action(JPopupMenu menu, String target, boolean enabled) {
            if (!enabled || target.equals(state)) return;
            JMenuItem item = new JMenuItem(label(target));
            item.addActionListener(e -> setState(target));
            menu.add(item);
        }

        void setState(String next) {
            state = next;
            update();
        }

        void update() {
            if (overlay == this) closeOverlay();
            slot.removeAll();
            boolean visible = available && !"hide".equals(state);
            slot.setVisible(visible);
            if (visible) {
                if ("fold".equals(state) || "slide".equals(state)) {
                    String action = label("slide".equals(state) ? "peek" : "open");
                    tab.setText(side() ? null : title);
                    if (side()) tab.setIcon(new EdgeLabel(title, BorderLayout.WEST.equals(edge)));
                    tab.setToolTipText(action + " — " + title);
                    tab.getAccessibleContext().setAccessibleName(tab.getToolTipText());
                    slot.add(tab);
                } else slot.add(body);
            }
            panels.setVisible(docks.values().stream().anyMatch(d -> d.available));
            ThemeDockPanel.this.revalidate();
            ThemeDockPanel.this.repaint();
        }
    }
}
