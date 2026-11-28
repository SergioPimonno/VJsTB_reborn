package com.vjstb.ledscheme.ui;

import com.vjstb.ledscheme.i18n.UiText;
import com.vjstb.ledscheme.net.NetExpr;
import com.vjstb.ledscheme.net.NetNode;
import com.vjstb.ledscheme.theme.ThemeParameter;
import java.awt.CardLayout;
import java.awt.Color;
import java.awt.Component;
import java.awt.Dimension;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.GridBagConstraints;
import java.awt.GridBagLayout;
import java.awt.Insets;
import java.awt.RenderingHints;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.Consumer;
import java.util.function.Function;
import javax.swing.BorderFactory;
import javax.swing.JButton;
import javax.swing.JCheckBox;
import javax.swing.JComboBox;
import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JProgressBar;
import javax.swing.JScrollPane;
import javax.swing.JSeparator;
import javax.swing.JSlider;
import javax.swing.JSpinner;
import javax.swing.JSplitPane;
import javax.swing.JToggleButton;
import javax.swing.SpinnerNumberModel;
import javax.swing.SwingUtilities;

/**
 * Turns an interface network ({@link NetNode}) into Swing components once ("baking"): every binding is wired to the
 * {@link NetRuntime} paths it reads, so later changes update only those components. Values of the model are read and
 * written through the parameter catalog by the {@link Host}.
 */
final class NetView {
    interface Host {
        /** Runs a command id of the application ({@code stage:power}, {@code undo}, …). */
        void run(String command);

        /** Component of a slot ({@code stage:setup}, {@code topbar}, {@code status}); never {@code null}. */
        Component slot(String ref);

        /**
         * A panel of the application with its ports: {@code extra} asks for another instance of the stage, and
         * {@code pinnedScreen} (a screen id) ties it to one screen instead of the shared selection.
         */
        default Component slot(String ref, boolean extra, String pinnedScreen) {
            return slot(ref);
        }

        /**
         * A native engine with its input options ({@code view}, {@code compact}, {@code screens}…). The default is a note,
         * so a host without the engines (the designer's picture) still draws something that says what stands there.
         */
        default Component engine(String ref, Map<String, Object> options) {
            return new JLabel("engine: " + ref, JLabel.CENTER);
        }

        /** Applies changed inputs to an engine made by {@link #engine}. */
        default void engineOptions(Component engine, Map<String, Object> options) {
        }

        default void release(Component component) { }

        /** Items of a collection a {@code repeat} iterates over ({@code ui.stages}, {@code scene.screens}). */
        List<Map<String, Object>> collection(String name);

        /** Catalog value {@code id}, or {@code null} when it is unknown. */
        default ThemeParameter parameter(String id) {
            return null;
        }

        /** Reads a catalog value for {@code context} ({@code null}: the shared selection, or {@code screen:<id>}). */
        default Object read(String param, String context) {
            return null;
        }

        /** Writes a catalog value with the application's own command; {@code false} if it was refused. */
        default boolean write(String param, String context, Object value) {
            return false;
        }

        /** Makes the screen the current one, as a click on it in the tree does. */
        default void select(String screenId) {
        }

        /** Rows, columns and hidden cabinets of a screen, or {@code null} when there is no such screen. */
        default ScreenGrid grid(String screenId) {
            return null;
        }

        /** Opens a named context menu ({@code undo.history}, {@code quick.unpin}) at the position. */
        default void popup(String name, Component invoker, int x, int y, Map<String, Object> item) {
        }
    }

    /** Shape of a screen for the thumbnail: hidden cabinets by {@code row * cols + col}. */
    record ScreenGrid(int rows, int cols, java.util.Set<Integer> hidden) {}

    private final NetRuntime runtime;
    private final Host host;
    private final Map<String, String> palette;
    /** Which component shows which node (design mode: click to select, highlight the selection). */
    private final java.util.IdentityHashMap<NetNode, Component> shown = new java.util.IdentityHashMap<>();
    /** Number of components created; baking tests compare it with the node count. */
    private int built;
    /** Where the subscriptions of the node being built go, so a rebuilt repeat can drop them. */
    private final List<Runnable> rootScope = new ArrayList<>();
    private List<Runnable> scope = rootScope;

    /** Release bindings of a replaced theme tree, including its repeated children. */
    void dispose() {
        rootScope.forEach(Runnable::run);
        rootScope.clear();
        shown.clear();
    }

    NetView(NetRuntime runtime, Host host, Map<String, String> palette) {
        this.runtime = runtime;
        this.host = host;
        this.palette = palette;
    }

    /** Client property of every built component: the {@link NetNode} it shows. */
    static final String NODE = "ave.net.node";

    /** The component built for the node (the first one when a repeat made several), or {@code null}. */
    Component componentOf(NetNode node) {
        return shown.get(node);
    }

    int built() {
        return built;
    }

    JComponent root(NetNode node) {
        Component c = build(node, Map.of());
        if (c instanceof JComponent j) return j;
        JPanel wrap = new JPanel(new java.awt.BorderLayout());
        wrap.add(c);
        return wrap;
    }

    private Function<String, Object> values(Map<String, Object> item) {
        return path -> path.startsWith("item.") ? item.get(path.substring(5)) : runtime.get(path);
    }

    private void listen(List<String> paths, Runnable onChange) {
        Runnable undo = runtime.subscribe(paths.stream().filter(p -> !p.startsWith("item.")).toList(), onChange);
        if (scope != null) scope.add(undo);
    }

    private void pull(String key, java.util.function.Supplier<Object> reader) {
        Runnable undo = runtime.pull(key, reader);
        if (scope != null) scope.add(undo);
    }

    private Component build(NetNode n, Map<String, Object> item) {
        built++;
        JComponent c = switch (n.type()) {
            case "row", "column" -> linear(n, n.type().equals("row"), item);
            case "stack" -> stack(n, item);
            case "split" -> split(n, item);
            case "scroll" -> {
                JScrollPane sp = new JScrollPane(build(n.children().get(0), item));
                sp.setOpaque(false);
                sp.getViewport().setOpaque(false);
                yield sp;
            }
            case "tabs" -> tabs(n, item);
            case "card" -> card(n, item);
            case "repeat" -> repeat(n, item);
            case "text" -> text(n, item);
            case "button" -> button(n, item);
            case "value" -> value(n, item);
            case "field" -> field(n, item);
            case "slider" -> slider(n, item);
            case "toggle" -> toggle(n, item);
            case "dropdown" -> dropdown(n, item);
            case "bar" -> bar(n, item);
            case "led" -> led(n, item);
            case "screenThumb" -> screenThumb(n, item);
            case "engine" -> engine(n, item);
            case "divider" -> new JSeparator();
            case "slot" -> slot(n, item);
            default -> {
                JPanel empty = new JPanel(); // spacer and anything without a look of its own: nothing to paint
                empty.setOpaque(false);
                yield empty;
            }
        };
        style(n, c);
        bindVisible(n, c, item);
        bindActive(n, c, item);
        bindClickSelect(n, c, item);
        c.putClientProperty(NODE, n);
        shown.putIfAbsent(n, c);
        return c;
    }

    private JComponent slot(NetNode n, Map<String, Object> item) {
        String pin = null;
        String pinExpr = expr(n, "pin");
        if (pinExpr != null) {
            Object id = NetExpr.parse(pinExpr).eval(values(item));
            if (id != null) pin = String.valueOf(id);
        }
        Component c = host.slot(n.text("ref"), "extra".equals(n.text("instance")), pin);
        if ("extra".equals(n.text("instance"))) scope.add(() -> host.release(c));
        if (c instanceof JComponent j) return j;
        JPanel wrap = new JPanel(new java.awt.BorderLayout());
        wrap.add(c);
        return wrap;
    }

    // ---- layout ---------------------------------------------------------------------------------------------

    private static void place(JPanel p, boolean row, String align, int gap, int index, NetNode hint, Component part) {
        int grow = hint.integer("grow", 0), fixed = hint.integer("fixed", 0);
        var c = new GridBagConstraints();
        c.gridx = row ? index : 0;
        c.gridy = row ? 0 : index;
        c.insets = new Insets(row || index == 0 ? 0 : gap, row && index > 0 ? gap : 0, 0, 0);
        if (row) { c.weightx = grow; c.weighty = 1; } else { c.weighty = grow; c.weightx = 1; }
        boolean crossFill = align.equals("fill");
        c.fill = grow > 0 ? GridBagConstraints.BOTH : crossFill
                ? (row ? GridBagConstraints.VERTICAL : GridBagConstraints.HORIZONTAL) : GridBagConstraints.NONE;
        c.anchor = switch (align) {
            case "start" -> GridBagConstraints.NORTHWEST;
            case "end" -> row ? GridBagConstraints.SOUTHWEST : GridBagConstraints.NORTHEAST;
            default -> row ? GridBagConstraints.WEST : GridBagConstraints.NORTH;
        };
        if (fixed > 0) {
            // an exact size: preferred, smallest and largest agree, or the layout squeezes the cell when the window is narrow
            Dimension d = part.getPreferredSize();
            Dimension exact = row ? new Dimension(fixed, d.height) : new Dimension(d.width, fixed);
            part.setPreferredSize(exact);
            part.setMinimumSize(exact);
        } else if (grow > 0) {
            // a stretching cell gives way first: its content may not push the others out of the window
            Dimension m = part.getMinimumSize();
            part.setMinimumSize(row ? new Dimension(0, m.height) : new Dimension(m.width, 0));
        }
        p.add(part, c);
    }

    private JComponent linear(NetNode n, boolean row, Map<String, Object> item) {
        JPanel p = new JPanel(new GridBagLayout());
        p.setOpaque(false); // layout groups show what is behind them; a node with a "bg" style paints its own
        int gap = n.integer("gap", 0), pad = n.integer("padding", 0);
        p.setBorder(BorderFactory.createEmptyBorder(pad, pad, pad, pad));
        String align = n.text("align") == null ? "fill" : n.text("align");
        int i = 0;
        boolean stretches = false;
        for (NetNode child : n.children()) {
            if (child.integer("grow", 0) > 0) stretches = true;
            place(p, row, align, gap, i++, child, build(child, item));
        }
        if (!stretches) filler(p, row, i); // without a stretching child the group sits at the start, not in the middle
        return p;
    }

    /** An empty stretching cell that takes the room left over, so the other cells keep to the start. */
    private static void filler(JPanel p, boolean row, int index) {
        var c = new GridBagConstraints();
        c.gridx = row ? index : 0;
        c.gridy = row ? 0 : index;
        if (row) c.weightx = 1; else c.weighty = 1;
        c.fill = row ? GridBagConstraints.HORIZONTAL : GridBagConstraints.VERTICAL;
        p.add(javax.swing.Box.createRigidArea(new Dimension(0, 0)), c);
    }

    /** A list of the same template for every item of a collection; it is rebuilt when the collection changes. */
    private JComponent repeat(NetNode n, Map<String, Object> item) {
        String over = n.text("over");
        boolean row = !"column".equals(n.text("axis"));
        int gap = n.integer("gap", 0);
        NetNode template = n.children().get(0);
        JPanel p = new JPanel(new GridBagLayout());
        p.setOpaque(false);
        List<Runnable> mine = new ArrayList<>();
        List<Runnable> outer = scope;
        Runnable fill = () -> {
            mine.forEach(Runnable::run);
            mine.clear();
            p.removeAll();
            List<Runnable> saved = scope;
            scope = mine;
            try {
                int i = 0;
                boolean stretches = template.integer("grow", 0) > 0;
                for (Map<String, Object> each : host.collection(over)) place(p, row, "fill", gap, i++, template, build(template, each));
                if (!stretches) filler(p, row, i);
            } finally {
                scope = saved;
            }
            p.revalidate();
            p.repaint();
        };
        fill.run();
        String key = "collection:" + over;
        pull(key, () -> host.collection(over).stream().map(m -> new HashMap<>(m)).toList());
        listen(List.of(key), fill);
        if (outer != null) outer.add(() -> mine.forEach(Runnable::run));
        return p;
    }

    private JComponent stack(NetNode n, Map<String, Object> item) {
        CardLayout layout = new CardLayout();
        JPanel p = new JPanel(layout);
        var keys = new ArrayList<String>();
        for (int i = 0; i < n.children().size(); i++) {
            NetNode child = n.children().get(i);
            String key = child.id() != null ? child.id() : "#" + i;
            keys.add(key);
            p.add(build(child, item), key);
        }
        String show = expr(n, "show");
        if (show != null) {
            NetExpr expr = NetExpr.parse(show);
            Runnable apply = () -> {
                Object v = expr.eval(values(item));
                if (v != null && keys.contains(String.valueOf(v))) layout.show(p, String.valueOf(v));
            };
            apply.run();
            listen(expr.paths(), apply);
        }
        return p;
    }

    private JComponent split(NetNode n, Map<String, Object> item) {
        boolean horizontal = !"vertical".equals(n.text("axis"));
        JSplitPane s = new JSplitPane(horizontal ? JSplitPane.HORIZONTAL_SPLIT : JSplitPane.VERTICAL_SPLIT,
                build(n.children().get(0), item), build(n.children().get(1), item));
        double ratio = n.integer("ratio", 50) / 100.0;
        s.setResizeWeight(ratio);
        s.setContinuousLayout(true);
        s.setOpaque(false);
        SwingUtilities.invokeLater(() -> s.setDividerLocation(ratio));
        return s;
    }

    private JComponent tabs(NetNode n, Map<String, Object> item) {
        int placement = switch (n.text("placement") == null ? "top" : n.text("placement")) {
            case "left" -> javax.swing.JTabbedPane.LEFT;
            case "bottom" -> javax.swing.JTabbedPane.BOTTOM;
            case "right" -> javax.swing.JTabbedPane.RIGHT;
            default -> javax.swing.JTabbedPane.TOP;
        };
        javax.swing.JTabbedPane tabs = new javax.swing.JTabbedPane(placement);
        int i = 0;
        for (NetNode child : n.children()) {
            String title = child.text("title");
            tabs.addTab(title == null ? "#" + (++i) : title, build(child, item));
        }
        return tabs;
    }

    private JComponent card(NetNode n, Map<String, Object> item) {
        JPanel p = new JPanel(new java.awt.BorderLayout());
        int pad = n.integer("padding", 6);
        String heading = n.text("heading");
        var inner = BorderFactory.createEmptyBorder(pad, pad, pad, pad);
        p.setBorder(heading == null ? inner
                : BorderFactory.createCompoundBorder(BorderFactory.createTitledBorder(heading), inner));
        p.add(build(n.children().get(0), item));
        return p;
    }

    // ---- text and buttons -----------------------------------------------------------------------------------

    private JComponent text(NetNode n, Map<String, Object> item) {
        JLabel label = new JLabel();
        bindText(n, "text", item, label::setText);
        return label;
    }

    private JComponent button(NetNode n, Map<String, Object> item) {
        boolean toggle = Boolean.TRUE.equals(n.params().get("toggle"));
        javax.swing.AbstractButton b = toggle ? new JToggleButton() : new JButton();
        bindText(n, "label", item, b::setText);
        bindText(n, "tip", item, b::setToolTipText);
        b.setFocusPainted(false);
        if (n.text("icon") != null) b.setIcon(ShellIcons.of(n.text("icon"), 16));
        if (item.get("controlId") instanceof String id) b.putClientProperty(ThemeControls.ID, id);
        Function<String, Object> values = values(item);
        Runnable select = () -> { };
        String selected = expr(n, "selected");
        if (selected != null) {
            NetExpr e = NetExpr.parse(selected);
            select = () -> b.setSelected(e.test(values));
            select.run();
            listen(e.paths(), select);
        }
        String enabled = expr(n, "enabled");
        if (enabled != null) {
            NetExpr e = NetExpr.parse(enabled);
            Runnable apply = () -> b.setEnabled(e.test(values));
            apply.run();
            listen(e.paths(), apply);
        }
        Runnable restore = select;
        b.addActionListener(e -> {
            String command = n.text("command");
            String target = expr(n, "target"), run = expr(n, "run"), pick = expr(n, "select");
            if (command == null && target != null) {
                Object t = NetExpr.parse(target).eval(values);
                if (t != null) command = "stage:" + t;
            }
            if (command == null && run != null) {
                Object t = NetExpr.parse(run).eval(values);
                if (t != null) command = String.valueOf(t);
            }
            if (pick != null) {
                Object id = NetExpr.parse(pick).eval(values);
                if (id != null) host.select(String.valueOf(id));
            }
            if (command != null) host.run(command);
            restore.run(); // a toggle that is bound to state shows the state, not the click
        });
        if (n.text("menu") != null) {
            b.addMouseListener(new MouseAdapter() {
                @Override public void mousePressed(MouseEvent e) { popup(e); }
                @Override public void mouseReleased(MouseEvent e) { popup(e); }

                private void popup(MouseEvent e) {
                    if (e.isPopupTrigger()) host.popup(n.text("menu"), b, e.getX(), e.getY(), item);
                }
            });
        }
        return b;
    }

    private static String expr(NetNode n, String key) {
        return n.bind().get(key) != null ? n.bind().get(key) : n.text(key);
    }

    /** Sets a text parameter from a constant (with {@code {path}} placeholders) or from a binding. */
    private void bindText(NetNode n, String key, Map<String, Object> item, Consumer<String> apply) {
        Function<String, Object> values = values(item);
        String bound = n.bind().get(key);
        if (bound != null) {
            NetExpr e = NetExpr.parse(bound);
            Runnable run = () -> {
                Object v = e.eval(values);
                apply.accept(v == null ? "" : format(v));
            };
            run.run();
            listen(e.paths(), run);
            return;
        }
        String constant = n.text(key);
        if (constant == null) return;
        Runnable run = () -> apply.accept(NetExpr.interpolate(constant, p -> {
            Object v = values.apply(p);
            return v instanceof Number ? format(v) : v;
        }));
        run.run();
        listen(NetExpr.placeholders(constant), run);
    }

    /** Whole numbers without decimals, others with one or two. */
    static String format(Object v) {
        if (v instanceof Number num) {
            double d = num.doubleValue();
            if (d == Math.rint(d) && Math.abs(d) < 1e12) return String.valueOf((long) d);
            return String.format(Locale.ROOT, Math.abs(d) < 100 ? "%.2f" : "%.1f", d);
        }
        return String.valueOf(v);
    }

    /** {@code select} on a layout node: a click anywhere on it (outside its own buttons) selects that screen. */
    private void bindClickSelect(NetNode n, JComponent c, Map<String, Object> item) {
        if (n.type().equals("button")) return;
        String pick = expr(n, "select");
        if (pick == null) return;
        Object id = NetExpr.parse(pick).eval(values(item));
        if (id == null) return;
        String screen = String.valueOf(id);
        MouseAdapter click = new MouseAdapter() {
            @Override public void mouseClicked(MouseEvent e) {
                if (e.getButton() == MouseEvent.BUTTON1) host.select(screen);
            }
        };
        c.setCursor(java.awt.Cursor.getPredefinedCursor(java.awt.Cursor.HAND_CURSOR));
        addClick(c, click);
    }

    private static void addClick(Component c, MouseAdapter click) {
        if (c instanceof javax.swing.AbstractButton || c instanceof javax.swing.text.JTextComponent
                || c instanceof javax.swing.JSlider) return; // they keep their own clicks
        c.addMouseListener(click);
        if (c instanceof java.awt.Container box) for (Component child : box.getComponents()) addClick(child, click);
    }

    /** While {@code activeWhen} holds, the node shows its {@code activeBg} and {@code activeBorder} (the selected screen, say). */
    private void bindActive(NetNode n, JComponent c, Map<String, Object> item) {
        String when = expr(n, "activeWhen");
        if (when == null) return;
        Color bg = n.style().get("activeBg") instanceof String t ? color(t) : null;
        Color line = n.style().get("activeBorder") instanceof String t ? color(t) : null;
        if (bg == null && line == null) return;
        var baseBorder = c.getBorder();
        var baseBg = c.getBackground();
        boolean baseOpaque = c.isOpaque();
        NetExpr e = NetExpr.parse(when);
        Runnable apply = () -> {
            boolean on = e.test(values(item));
            if (bg != null) {
                c.setOpaque(on || baseOpaque);
                c.setBackground(on ? bg : baseBg);
            }
            if (line != null) {
                int arc = n.style().get("radius") instanceof Number r ? r.intValue() : 0;
                c.setBorder(on ? BorderFactory.createCompoundBorder(new RoundLine(line, arc, 2, true), baseBorder) : baseBorder);
            }
            c.repaint();
        };
        apply.run();
        listen(e.paths(), apply);
    }

    /** A thin rounded line around a node: the card look of a theme. */
    private static final class RoundLine extends javax.swing.border.AbstractBorder {
        private final Color color;
        private final int arc;
        private final int width;
        private final boolean overlay;

        RoundLine(Color color, int arc, int width) {
            this(color, arc, width, false);
        }

        /** {@code overlay}: painted over the edge without taking room, so a chosen node does not shift its content. */
        RoundLine(Color color, int arc, int width, boolean overlay) {
            this.color = color;
            this.arc = arc;
            this.width = width;
            this.overlay = overlay;
        }

        @Override
        public void paintBorder(Component c, Graphics g, int x, int y, int w, int h) {
            Graphics2D g2 = (Graphics2D) g.create();
            g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            g2.setColor(color);
            g2.setStroke(new java.awt.BasicStroke(width));
            g2.drawRoundRect(x + width / 2, y + width / 2, w - width, h - width, arc * 2, arc * 2);
            g2.dispose();
        }

        @Override
        public java.awt.Insets getBorderInsets(Component c) {
            return overlay ? new java.awt.Insets(0, 0, 0, 0) : new java.awt.Insets(width, width, width, width);
        }
    }

    private void bindVisible(NetNode n, JComponent c, Map<String, Object> item) {
        String when = expr(n, "visibleWhen");
        if (when == null) return;
        NetExpr e = NetExpr.parse(when);
        Runnable apply = () -> c.setVisible(e.test(values(item)));
        apply.run();
        listen(e.paths(), apply);
    }

    // ---- values of the model --------------------------------------------------------------------------------

    /** Where a data node reads: the parameter and the object it follows ({@code of}), resolved against an item. */
    private final class Source {
        final String param;
        final ThemeParameter parameter;
        final String context;
        final String key;

        Source(NetNode n, Map<String, Object> item) {
            param = n.text("param");
            parameter = host.parameter(param);
            String of = expr(n, "of");
            String ctx = null;
            if (of != null) {
                Object id = NetExpr.parse(of).eval(values(item));
                if (id != null) ctx = (parameter != null && parameter.scope() == ThemeParameter.Scope.SCENE ? "scene:" : "screen:") + id;
            }
            context = ctx;
            key = "p." + param + "@" + (ctx == null ? "selection" : ctx);
        }

        Object value() {
            return runtime.get(key);
        }

        boolean writable() {
            return parameter != null && parameter.writable();
        }

        /** Calls {@code show} now and whenever the value changes. */
        void watch(Runnable show) {
            pull(key, () -> host.read(param, context));
            listen(List.of(key), show);
            show.run();
        }

        void write(Object v) {
            host.write(param, context, v);
        }

        double min(double fallback) {
            return parameter != null && parameter.min() != null ? parameter.min() : fallback;
        }

        double max(double fallback) {
            return parameter != null && parameter.max() != null ? parameter.max() : fallback;
        }
    }

    private static boolean english() {
        return "en".equals(UiText.locale().getLanguage());
    }

    private JComponent value(NetNode n, Map<String, Object> item) {
        JLabel label = new JLabel();
        Source s = new Source(n, item);
        String pattern = n.text("text") == null ? "{value}" : n.text("text");
        s.watch(() -> {
            Object v = s.value();
            String shown = v == null ? "-" : v instanceof Boolean b ? (b ? "✓" : "–") : format(v);
            if (v != null && s.parameter != null && s.parameter.type() == ThemeParameter.Type.ENUM
                    && s.parameter.choice(String.valueOf(v)) != null) {
                var c = s.parameter.choice(String.valueOf(v));
                shown = english() ? c.label().en() : c.label().ru();
            }
            String unit = s.parameter == null || s.parameter.unit() == null ? "" : s.parameter.unit();
            String name = s.parameter == null ? s.param : s.parameter.label(english());
            label.setText(pattern.replace("{value}", shown).replace("{unit}", unit).replace("{name}", name).trim());
        });
        return label;
    }

    private JComponent field(NetNode n, Map<String, Object> item) {
        Source s = new Source(n, item);
        boolean whole = s.parameter != null && s.parameter.integer();
        double step = s.parameter != null && s.parameter.step() != null ? s.parameter.step() : whole ? 1 : 0.1;
        SpinnerNumberModel model = whole
                ? new SpinnerNumberModel(0, (int) Math.round(s.min(Integer.MIN_VALUE)), (int) Math.round(s.max(Integer.MAX_VALUE)),
                        (int) Math.max(1, step))
                : new SpinnerNumberModel(0d, s.min(-1e9), s.max(1e9), step);
        JSpinner spinner = new JSpinner(model);
        boolean[] syncing = {false};
        s.watch(() -> {
            if (!(s.value() instanceof Number num)) {
                spinner.setEnabled(false);
                return;
            }
            spinner.setEnabled(s.writable());
            syncing[0] = true;
            try {
                model.setValue(whole ? (Object) (int) Math.round(num.doubleValue()) : (Object) num.doubleValue());
            } finally {
                syncing[0] = false;
            }
        });
        spinner.addChangeListener(e -> {
            if (!syncing[0] && model.getNumber() != null) s.write(model.getNumber().doubleValue());
        });
        return spinner;
    }

    private JComponent slider(NetNode n, Map<String, Object> item) {
        Source s = new Source(n, item);
        double min = s.min(0), max = s.max(100);
        JSlider slider = new JSlider(0, 1000, 0);
        boolean[] syncing = {false};
        s.watch(() -> {
            if (!(s.value() instanceof Number num)) {
                slider.setEnabled(false);
                return;
            }
            slider.setEnabled(s.writable());
            if (slider.getValueIsAdjusting()) return; // do not fight the user's hand
            syncing[0] = true;
            try {
                slider.setValue((int) Math.round((num.doubleValue() - min) / (max - min) * 1000));
            } finally {
                syncing[0] = false;
            }
        });
        // one gesture is one undo step: write when the hand lets go, not on every pixel
        slider.addChangeListener(e -> {
            if (syncing[0] || slider.getValueIsAdjusting()) return;
            s.write(min + slider.getValue() / 1000.0 * (max - min));
        });
        return slider;
    }

    private JComponent toggle(NetNode n, Map<String, Object> item) {
        Source s = new Source(n, item);
        JCheckBox box = new JCheckBox(n.text("label") == null ? "" : n.text("label"));
        boolean[] syncing = {false};
        s.watch(() -> {
            box.setEnabled(s.value() instanceof Boolean && s.writable());
            if (s.value() instanceof Boolean on) {
                syncing[0] = true;
                try {
                    box.setSelected(on);
                } finally {
                    syncing[0] = false;
                }
            }
        });
        box.addActionListener(e -> {
            if (!syncing[0]) s.write(box.isSelected());
        });
        return box;
    }

    private JComponent dropdown(NetNode n, Map<String, Object> item) {
        Source s = new Source(n, item);
        var choices = s.parameter == null ? List.<ThemeParameter.Choice>of() : s.parameter.choices();
        JComboBox<String> box = new JComboBox<>(choices.stream().map(c -> english() ? c.label().en() : c.label().ru())
                .toArray(String[]::new));
        boolean[] syncing = {false};
        s.watch(() -> {
            box.setEnabled(s.writable() && s.value() != null);
            for (int i = 0; i < choices.size(); i++) {
                if (choices.get(i).id().equals(String.valueOf(s.value()))) {
                    syncing[0] = true;
                    try {
                        box.setSelectedIndex(i);
                    } finally {
                        syncing[0] = false;
                    }
                }
            }
        });
        box.addActionListener(e -> {
            if (!syncing[0] && box.getSelectedIndex() >= 0) s.write(choices.get(box.getSelectedIndex()).id());
        });
        return box;
    }

    private JComponent bar(NetNode n, Map<String, Object> item) {
        Source s = new Source(n, item);
        double min = n.params().get("min") instanceof Number m ? m.doubleValue() : s.min(0);
        double max = n.params().get("max") instanceof Number m ? m.doubleValue() : s.max(100);
        JProgressBar bar = new JProgressBar(0, 1000);
        bar.setBorderPainted(false);
        bar.setPreferredSize(new Dimension(60, 6));
        s.watch(() -> {
            if (s.value() instanceof Number num && max > min) {
                bar.setValue((int) Math.round(Math.clamp((num.doubleValue() - min) / (max - min), 0, 1) * 1000));
            } else {
                bar.setValue(0);
            }
        });
        return bar;
    }

    private JComponent led(NetNode n, Map<String, Object> item) {
        String tone = n.text("tone") == null ? "ok" : n.text("tone");
        Color on = switch (tone) {
            case "warn" -> new Color(0xE5A33D);
            case "bad" -> new Color(0xEF6B6B);
            case "accent" -> color("$accent") == null ? new Color(0x58A6FF) : color("$accent");
            default -> new Color(0x4CC38A);
        };
        boolean[] lit = {false};
        JComponent lamp = new JComponent() {
            @Override protected void paintComponent(Graphics g) {
                Graphics2D g2 = (Graphics2D) g.create();
                g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
                int d = Math.min(getWidth(), getHeight()) - 2;
                int x = (getWidth() - d) / 2, y = (getHeight() - d) / 2;
                if (lit[0] && !Boolean.FALSE.equals(n.params().get("glow"))) {
                    g2.setColor(new Color(on.getRed(), on.getGreen(), on.getBlue(), 70));
                    g2.fillOval(x - 2, y - 2, d + 4, d + 4);
                }
                g2.setColor(lit[0] ? on : new Color(0x80808080, true));
                g2.fillOval(x, y, d, d);
                g2.dispose();
            }
        };
        lamp.setPreferredSize(new Dimension(12, 12));
        lamp.setOpaque(false);
        Runnable apply;
        if (n.text("param") != null) {
            Source s = new Source(n, item);
            apply = () -> {
                Object v = s.value();
                boolean now = v instanceof Boolean b ? b : v instanceof Number num && num.doubleValue() > 0;
                if (now != lit[0]) {
                    lit[0] = now;
                    lamp.repaint();
                }
            };
            s.watch(apply);
        } else {
            NetExpr e = NetExpr.parse(expr(n, "on"));
            Function<String, Object> values = values(item);
            apply = () -> {
                boolean now = e.test(values);
                if (now != lit[0]) {
                    lit[0] = now;
                    lamp.repaint();
                }
            };
            apply.run();
            listen(e.paths(), apply);
        }
        lamp.putClientProperty("ave.net.lit", (java.util.function.BooleanSupplier) () -> lit[0]);
        return lamp;
    }

    /** Options of an engine node: constants, with the screens expression evaluated now. */
    private Map<String, Object> engineOptions(NetNode n, Map<String, Object> item) {
        var o = new HashMap<String, Object>(n.params());
        String screens = expr(n, "screens");
        if (screens != null) {
            Object v = NetExpr.parse(screens).eval(values(item));
            if (v != null) o.put("screens", String.valueOf(v)); else o.remove("screens");
        }
        return o;
    }

    /** A native engine as an element: made by the host, re-tuned when the expression behind its screens input changes. */
    private JComponent engine(NetNode n, Map<String, Object> item) {
        Component c = host.engine(n.text("ref"), engineOptions(n, item));
        scope.add(() -> host.release(c));
        String screens = expr(n, "screens");
        if (screens != null) {
            NetExpr e = NetExpr.parse(screens);
            listen(e.paths(), () -> host.engineOptions(c, engineOptions(n, item)));
        }
        if (c instanceof JComponent j) return j;
        JPanel wrap = new JPanel(new java.awt.BorderLayout());
        wrap.add(c);
        return wrap;
    }

    /** The cabinet grid of a screen drawn small: one square per cabinet, hidden ones left out. */
    private JComponent screenThumb(NetNode n, Map<String, Object> item) {
        String of = expr(n, "of");
        Object id = of == null ? null : NetExpr.parse(of).eval(values(item));
        Color base = color("$accent") == null ? new Color(0x58A6FF) : color("$accent");
        ScreenGrid[] grid = {id == null ? null : host.grid(String.valueOf(id))};
        JComponent thumb = new JComponent() {
            /** Cell size in pixels: as large as the 130x52 box allows (up to 14), however many cabinets the screen has. */
            private double cell() {
                ScreenGrid g = grid[0];
                return g == null ? 3 : Math.min(14.0, Math.min(130.0 / Math.max(1, g.cols()), 52.0 / Math.max(1, g.rows())));
            }

            @Override public Dimension getPreferredSize() {
                ScreenGrid g = grid[0];
                double c = cell();
                return g == null ? new Dimension(20, 10)
                        : new Dimension((int) Math.ceil(g.cols() * c), (int) Math.ceil(g.rows() * c));
            }

            @Override public Dimension getMinimumSize() { return getPreferredSize(); }

            @Override public Dimension getMaximumSize() { return getPreferredSize(); }

            @Override protected void paintComponent(Graphics g0) {
                ScreenGrid g = grid[0];
                if (g == null) return;
                Graphics2D g2 = (Graphics2D) g0.create();
                double c = cell();
                double gap = c >= 5 ? 1 : 0; // a thin gap between cabinets while they are big enough to show one
                g2.setColor(new Color(base.getRed(), base.getGreen(), base.getBlue(), 180));
                for (int r = 0; r < g.rows(); r++) {
                    for (int col = 0; col < g.cols(); col++) {
                        if (g.hidden().contains(r * g.cols() + col)) continue;
                        int x0 = (int) Math.round(col * c), y0 = (int) Math.round(r * c);
                        int x1 = (int) Math.round((col + 1) * c - gap), y1 = (int) Math.round((r + 1) * c - gap);
                        g2.fillRect(x0, y0, Math.max(1, x1 - x0), Math.max(1, y1 - y0));
                    }
                }
                g2.dispose();
            }
        };
        thumb.setOpaque(false);
        if (id != null) {
            String key = "grid:" + id;
            pull(key, () -> {
                ScreenGrid g = host.grid(String.valueOf(id));
                return g == null ? "-" : g.rows() + "x" + g.cols() + ":" + g.hidden().hashCode();
            });
            listen(List.of(key), () -> {
                grid[0] = host.grid(String.valueOf(id));
                thumb.revalidate();
                thumb.repaint();
            });
        }
        return thumb;
    }

    // ---- style ----------------------------------------------------------------------------------------------

    private Color color(String token) {
        String hex = token.startsWith("$") ? palette.get(token.substring(1)) : token;
        if (hex == null && token.startsWith("$")) return derived(token.substring(1));
        return hex == null ? null : Color.decode(hex);
    }

    /** Tokens beyond the four base colours come from them, so a theme that sets only four colours still has a full set. */
    private Color derived(String name) {
        Color bg = base("background", 0x16171B), surface = base("surface", 0x202228), text = base("text", 0xE9EAEE), accent = base("accent", 0x58A6FF);
        return switch (name) {
            case "raise" -> mix(surface, text, 0.06);
            case "line" -> mix(surface, text, 0.18);
            case "mute" -> mix(bg, text, 0.55);
            case "soft" -> mix(bg, accent, 0.18);
            case "ok" -> new Color(0x4CC38A);
            case "warn" -> new Color(0xE5A33D);
            case "danger" -> new Color(0xEF6B6B);
            default -> null;
        };
    }

    private Color base(String key, int fallback) {
        String hex = palette.get(key);
        return hex == null ? new Color(fallback) : Color.decode(hex);
    }

    private static Color mix(Color a, Color b, double t) {
        return new Color((int) Math.round(a.getRed() + (b.getRed() - a.getRed()) * t),
                (int) Math.round(a.getGreen() + (b.getGreen() - a.getGreen()) * t),
                (int) Math.round(a.getBlue() + (b.getBlue() - a.getBlue()) * t));
    }

    private void style(NetNode n, JComponent c) {
        Map<String, Object> s = n.style();
        if (s.isEmpty()) return;
        if (s.get("bg") instanceof String t && color(t) != null) {
            c.setOpaque(true);
            c.setBackground(color(t));
        }
        if (s.get("fg") instanceof String t && color(t) != null) c.setForeground(color(t));
        if (s.get("font") instanceof String name && !name.equals("default")) {
            // a bundled font keeps the size and weight the node already has
            var base = c.getFont();
            boolean bold = Boolean.TRUE.equals(s.get("bold")) || base.isBold();
            var custom = NetFonts.get(name, bold);
            if (custom != null) c.setFont(custom.deriveFont(base.getStyle() & ~java.awt.Font.BOLD | (bold && !NetFonts.hasBold(name) ? java.awt.Font.BOLD : 0), base.getSize2D()));
        }
        if (s.get("fontSize") instanceof Number || s.get("bold") instanceof Boolean) {
            var f = c.getFont();
            float size = s.get("fontSize") instanceof Number num ? num.floatValue() : f.getSize2D();
            boolean bold = Boolean.TRUE.equals(s.get("bold"));
            c.setFont(f.deriveFont(bold ? java.awt.Font.BOLD : f.getStyle(), size));
        }
        if (s.get("tracking") instanceof Number tr) {
            var attrs = new java.util.HashMap<java.awt.font.TextAttribute, Object>();
            attrs.put(java.awt.font.TextAttribute.TRACKING, tr.doubleValue() / 100.0);
            c.setFont(c.getFont().deriveFont(attrs));
        }
        if (Boolean.TRUE.equals(s.get("upper")) && (c instanceof javax.swing.JLabel || c instanceof javax.swing.AbstractButton)) {
            // later text changes (bound labels) are upper-cased too
            c.addPropertyChangeListener("text", e -> {
                if (e.getNewValue() instanceof String t && !t.equals(t.toUpperCase())) {
                    if (c instanceof javax.swing.JLabel l) l.setText(t.toUpperCase());
                    else ((javax.swing.AbstractButton) c).setText(t.toUpperCase());
                }
            });
            if (c instanceof javax.swing.JLabel l && l.getText() != null) l.setText(l.getText().toUpperCase());
            else if (c instanceof javax.swing.AbstractButton b && b.getText() != null) b.setText(b.getText().toUpperCase());
        }
        if (s.get("border") instanceof String t && color(t) != null) {
            int arc = s.get("radius") instanceof Number r && !(c instanceof javax.swing.AbstractButton) ? r.intValue() : 0;
            c.setBorder(BorderFactory.createCompoundBorder(arc > 0 ? new RoundLine(color(t), arc, 1)
                    : BorderFactory.createLineBorder(color(t)), c.getBorder()));
        }
        if (Boolean.TRUE.equals(s.get("left")) && c instanceof javax.swing.AbstractButton b) {
            b.setHorizontalAlignment(javax.swing.SwingConstants.LEFT);
        }
        if (Boolean.TRUE.equals(s.get("flat")) && c instanceof javax.swing.AbstractButton) {
            c.putClientProperty("JButton.buttonType", "toolBarButton"); // no chrome until hovered
        }
        if (c instanceof javax.swing.AbstractButton) {
            // FlatLaf understands these on buttons only; other nodes ignore them
            var css = new StringBuilder();
            if (s.get("radius") instanceof Number r) css.append("arc: ").append(r.intValue() * 2).append(';');
            for (var k : List.of("hoverBg", "pressedBg", "selectedBg", "selectedFg")) {
                if (s.get(k) instanceof String t && color(t) != null) {
                    String key = switch (k) {
                        case "hoverBg" -> "hoverBackground";
                        case "pressedBg" -> "pressedBackground";
                        case "selectedBg" -> "selectedBackground";
                        default -> "selectedForeground";
                    };
                    String hex = String.format("#%06X", color(t).getRGB() & 0xFFFFFF);
                    css.append(key).append(": ").append(hex).append(';');
                    // a borderless (flat) button reads its own set of properties
                    if (Boolean.TRUE.equals(s.get("flat")) && (k.equals("selectedBg") || k.equals("selectedFg")))
                        css.append("toolbar.").append(key).append(": ").append(hex).append(';');
                    if (Boolean.TRUE.equals(s.get("flat")) && k.equals("hoverBg")) css.append("toolbar.hoverBackground: ").append(hex).append(';');
                }
            }
            if (css.length() > 0) c.putClientProperty("FlatLaf.style", css.toString());
        }
    }

    /** Test helper: collects every component below {@code c}. */
    static List<Component> flatten(Component c) {
        var out = new ArrayList<Component>();
        out.add(c);
        if (c instanceof java.awt.Container k) for (Component child : k.getComponents()) out.addAll(flatten(child));
        return out;
    }

    static Map<String, Object> item(String id, String title) {
        var m = new HashMap<String, Object>();
        m.put("id", id);
        m.put("title", title);
        m.put("controlId", "stage." + id);
        return m;
    }
}
