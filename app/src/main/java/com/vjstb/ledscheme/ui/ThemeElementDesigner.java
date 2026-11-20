package com.vjstb.ledscheme.ui;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.formdev.flatlaf.util.Graphics2DProxy;
import com.vjstb.ledscheme.i18n.UiText;
import com.vjstb.ledscheme.theme.VisualTheme.ElementPlacement;
import java.awt.*;
import java.awt.event.*;
import java.awt.geom.Rectangle2D;
import java.awt.image.BufferedImage;
import java.awt.image.DataBufferInt;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import javax.swing.*;
import javax.swing.tree.*;
import javax.swing.undo.AbstractUndoableEdit;
import javax.swing.undo.UndoManager;

/** Edits stable catalog IDs in a draft. Only Refresh reads pixels from the running window. */
public final class ThemeElementDesigner extends JPanel {
    private static final int SCALE = ElementPlacement.SCALE;
    private final ObjectNode draft;
    private final JFrame frame;
    private final JLabel source = new JLabel();
    private final JComboBox<String> stages = new JComboBox<>();
    private boolean syncing;
    private final DefaultMutableTreeNode root = new DefaultMutableTreeNode();
    private final JTree layers = new JTree(root);
    private final JTextField search = new JTextField();
    private final Map<String, Layer> indexed = new HashMap<>();
    private final Map<String, DefaultMutableTreeNode> rows = new HashMap<>();
    private final UndoManager history = new UndoManager();
    private double zoom = 1;
    private final Canvas canvas = new Canvas();
    private final JScrollPane viewport = new JScrollPane(canvas) {
        @Override protected void processMouseWheelEvent(MouseWheelEvent e) {
            if (!e.isControlDown()) {
                super.processMouseWheelEvent(e);
                return;
            }
            Point point = SwingUtilities.convertPoint(this, e.getPoint(), getViewport());
            setZoom(zoom * Math.pow(1.25, -e.getPreciseWheelRotation()), point);
            e.consume();
        }
    };
    private final JLabel zoomValue = new JLabel();
    private final JLabel selectionMetrics = new JLabel();
    private final JCheckBox showGrid = new JCheckBox(t("grid"), true);
    private final JCheckBox snap = new JCheckBox(t("snap"), true);
    private final JComboBox<Integer> gridStep = new JComboBox<>(new Integer[]{4, 8, 16, 32});
    private final JButton visibility = button("hide", this::toggleVisibility);
    private final JButton reset = button("reset", () -> change(this.selected, null));
    private final JButton undo = button("undo", () -> { if (history.canUndo()) history.undo(); });
    private final JButton redo = button("redo", () -> { if (history.canRedo()) history.redo(); });
    interface PaletteDrop {
        boolean receive(String id, String caption, Point screen);
    }
    private PaletteDrop paletteDrop;
    /** A catalog value was carried from a panel; {@code stageKey} is the tab it was dropped on, null for the current stage. */
    interface ParameterDrop {
        void receive(String parameterId, String stageKey, Point screen);
    }
    private ParameterDrop parameterDrop;
    private final JToggleButton take = new JToggleButton(ThemeStudioTools.t("takeParameter"));
    void setParameterDrop(ParameterDrop handler) { parameterDrop = handler; }
    private java.util.function.Consumer<ThemeElementCatalog.Item> inspect;
    private boolean refreshingLayers;

    private final JButton addLayer = new JButton(ThemeStudioTools.t("addLayer"));
    void onAddLayer(java.util.function.Consumer<JButton> handler) {
        addLayer.setName("addLayer");
        addLayer.addActionListener(e -> handler.accept(addLayer));
    }

    void removeInspectorPlacements(String id) {
        if (!(draft.get("elements") instanceof ObjectNode placements)) return;
        var removed = new java.util.HashSet<String>();
        for (Layer layer : indexed.values()) {
            for (Layer p = layer; p != null; p = p.parent) {
                if (p.item != null && (id.equals(p.item.component().getClientProperty("ave.theme.inspectorLayer")) || id.equals(p.item.component().getClientProperty(StageLayerLayout.SLOT)))) {
                    removed.add(layer.item.id());
                    placements.remove(layer.item.id());
                    break;
                }
            }
        }
        for (var node : placements) {
            if (node instanceof ObjectNode placement && removed.contains(node.path("anchor").path("panel").asText()))
                placement.remove("anchor");
        }
    }

    void selectInspector(String id) {
        for (var layer : indexed.values()) {
            if (id.equals(layer.item.component().getClientProperty("ave.theme.inspectorLayer")) || id.equals(layer.item.component().getClientProperty(StageLayerLayout.SLOT))) {
                select(layer.item.id());
                inspectSelection();
                return;
            }
        }
    }

    private Runnable layoutChange = () -> {};
    void onLayoutChange(Runnable handler) { layoutChange = handler; }

    void onInspect(java.util.function.Consumer<ThemeElementCatalog.Item> listener) { inspect = listener; }

    private void inspectSelection() {
        Layer layer = indexed.get(selected);
        if (inspect != null && !refreshingLayers) inspect.accept(layer == null ? null : layer.item);
    }

    JPanel selectionTools() {
        JPanel actions = UiKit.wrappingRow(FlowLayout.LEADING, 3, 3);
        actions.add(visibility);
        actions.add(reset);
        actions.add(ThemeStudioTools.btn("parent", () -> {
            Layer layer = indexed.get(selected);
            if (layer == null) return;
            for (Layer parent = layer.parent; parent != null; parent = parent.parent) {
                if (parent.item != null) { select(parent.item.id()); break; }
            }
        }));
        return actions;
    }

    void addHistoryButtons(JPanel parent) { parent.add(undo); parent.add(redo); }
    void setPaletteDrop(PaletteDrop handler) { paletteDrop = handler; }

    void trackDraft(ObjectNode before, Runnable refreshEditor) {
        ObjectNode after = draft.deepCopy();
        if (after.equals(before)) return;
        history.addEdit(new AbstractUndoableEdit() {
            private void restore(ObjectNode state) {
                draft.removeAll();
                draft.setAll(state.deepCopy());
                refreshEditor.run();
                updateActions();
            }
            @Override public void undo() { super.undo(); restore(before); }
            @Override public void redo() { super.redo(); restore(after); }
        });
        updateActions();
    }

    void markInPalette(String id) {
        Rectangle bounds = geometry(id);
        if (bounds != null) apply(id, placement(bounds,true), false);
        updateActions();
    }

    boolean dropFromPalette(String id, Point point) {
        Point p = new Point(point);
        SwingUtilities.convertPointFromScreen(p,canvas);
        Rectangle area = canvas.artboard();
        Rectangle old = geometry(id);
        if (!indexed.containsKey(id) || !area.contains(p) || old == null) return false;
        old.x = clamp(Math.round((p.x-area.x)*(double)SCALE/area.width)-old.width/2,0,SCALE-old.width);
        old.y = clamp(Math.round((p.y-area.y)*(double)SCALE/area.height)-old.height/2,0,SCALE-old.height);
        apply(id,canvas.attach(id,old,p),false);
        select(id);
        return true;
    }

    private Layer scene;
    private int width, height;
    private String selected;
    private boolean fromTree;

    public ThemeElementDesigner(ObjectNode draft, JFrame frame) {
        super(new BorderLayout(8, 6));
        this.draft = draft;
        this.frame = frame;
        setBorder(BorderFactory.createEmptyBorder(6, 6, 6, 6));
        JPanel header = new JPanel(new BorderLayout(8, 0));
        header.add(source);
        JPanel navigation = new JPanel(new FlowLayout(FlowLayout.TRAILING, 4, 0));
        if (frame instanceof MainFrame main) {
            JLabel caption = new JLabel(t("stage"));
            caption.setLabelFor(stages);
            stages.setRenderer(new DefaultListCellRenderer() {
                @Override public Component getListCellRendererComponent(JList<?> list, Object value, int index,
                        boolean selected, boolean focus) {
                    return super.getListCellRendererComponent(list, value instanceof String id
                            ? StageSwitcher.displayName(id) : "", index, selected, focus);
                }
            });
            stages.addActionListener(e -> {
                if (syncing || !(stages.getSelectedItem() instanceof String id) || id.equals(main.designerStage())) return;
                main.gotoStage(id);
                SwingUtilities.invokeLater(this::refresh);
            });
            navigation.add(caption);
            navigation.add(stages);
        }
        take.setName("takeParameter");
        take.setToolTipText(ThemeStudioTools.t("takeParameterTip"));
        take.addActionListener(e -> canvas.cancel());
        navigation.add(take);
        navigation.add(button("refresh", this::refresh));
        header.add(navigation, BorderLayout.EAST);
        add(header, BorderLayout.NORTH);

        layers.setRootVisible(false);
        layers.setShowsRootHandles(true);
        layers.getSelectionModel().setSelectionMode(TreeSelectionModel.SINGLE_TREE_SELECTION);
        // Keep keyboard navigation of the hierarchy available while plain arrows edit the selection.
        for (String direction : List.of("LEFT", "RIGHT", "UP", "DOWN")) {
            InputMap keys = layers.getInputMap(WHEN_FOCUSED);
            Object navigate = keys.get(KeyStroke.getKeyStroke(direction));
            if (navigate != null) keys.put(KeyStroke.getKeyStroke("alt " + direction), navigate);
        }
        canvas.bindNudges(layers);
        layers.getAccessibleContext().setAccessibleName(t("layers"));
        layers.setCellRenderer(new DefaultTreeCellRenderer() {
            @Override public Component getTreeCellRendererComponent(JTree tree, Object value, boolean chosen,
                    boolean expanded, boolean leaf, int row, boolean focused) {
                super.getTreeCellRendererComponent(tree, value, chosen, expanded, leaf, row, focused);
                Object key = ((DefaultMutableTreeNode) value).getUserObject();
                if (key instanceof String id) {
                    Layer layer = indexed.get(id);
                    String name = layer == null ? id : layer.item.label();
                    if (hidden(id)) name = t("hidden", name);
                    else if (hiddenAncestor(layer)) name = t("parentHidden", name);
                    setText(name);
                }
                return this;
            }
        });
        layers.addTreeSelectionListener(e -> {
            Object node = layers.getLastSelectedPathComponent();
            selected = node instanceof DefaultMutableTreeNode n && n.getUserObject() instanceof String id ? id : null;
            fromTree = true;
            inspectSelection();
            canvas.cancel();
            updateActions();
        });
        JPanel rail = new JPanel(new BorderLayout(0, 4));
        JPanel filter = new JPanel(new BorderLayout(4, 3));
        JLabel label = new JLabel(t("find"));
        label.setLabelFor(search);
        search.setName("layerSearch");
        search.setToolTipText(t("findHint"));
        search.getDocument().addDocumentListener(new javax.swing.event.DocumentListener() {
            public void insertUpdate(javax.swing.event.DocumentEvent e) { find(false); }
            public void removeUpdate(javax.swing.event.DocumentEvent e) { find(false); }
            public void changedUpdate(javax.swing.event.DocumentEvent e) { find(false); }
        });
        search.addActionListener(e -> find(true));
        bind(search, WHEN_FOCUSED, "ESCAPE", canvas::requestFocusInWindow);
        JPanel filterHead = new JPanel(new BorderLayout(4,0));
        filterHead.add(label);
        if (System.getProperty("ave.studio.session") != null) filterHead.add(addLayer, BorderLayout.EAST);
        filter.add(filterHead, BorderLayout.NORTH);
        filter.add(search);
        rail.add(filter, BorderLayout.NORTH);
        rail.add(new JScrollPane(layers));
        JPanel tools = new JPanel(new GridLayout(0, 2, 4, 4));
        for (JButton b : List.of(visibility, reset, undo, redo)) tools.add(b);
        rail.add(tools, BorderLayout.SOUTH);
        rail.setPreferredSize(new Dimension(232, 280));
        JPanel preview = new JPanel(new BorderLayout(4, 3));
        viewport.setBorder(null);
        viewport.getVerticalScrollBar().setUnitIncrement(24);
        viewport.getHorizontalScrollBar().setUnitIncrement(24);
        preview.add(viewport);
        JPanel zoomBar = new JPanel(new WrapLayout(FlowLayout.LEADING, 4, 0));
        zoomBar.add(button("fit", () -> setZoom(1, null)));
        JButton smaller = button("minus", () -> setZoom(zoom / 1.5, null));
        JButton larger = button("plus", () -> setZoom(zoom * 1.5, null));
        smaller.getAccessibleContext().setAccessibleName(t("zoomOut"));
        larger.getAccessibleContext().setAccessibleName(t("zoomIn"));
        zoomBar.add(smaller);
        zoomValue.setToolTipText(t("zoomHint"));
        zoomBar.add(zoomValue);
        zoomBar.add(larger);
        zoomBar.add(Box.createHorizontalStrut(8));
        showGrid.setName("showGrid");
        showGrid.addActionListener(e -> canvas.repaint());
        zoomBar.add(showGrid);
        JLabel stepLabel = new JLabel(t("gridStep"));
        stepLabel.setLabelFor(gridStep);
        zoomBar.add(stepLabel);
        gridStep.setName("gridStep");
        gridStep.setSelectedItem(8);
        gridStep.addActionListener(e -> canvas.repaint());
        zoomBar.add(gridStep);
        snap.setName("snap");
        snap.setToolTipText(t("snapHint"));
        zoomBar.add(snap);
        zoomBar.add(button("shortcuts", () -> JOptionPane.showMessageDialog(this, t("shortcutHelp"),
                t("shortcuts"), JOptionPane.INFORMATION_MESSAGE)));
        selectionMetrics.setName("selectionMetrics");
        selectionMetrics.setPreferredSize(new JLabel(t("metrics", 99999, 99999, 99999, 99999)).getPreferredSize());
        zoomBar.add(selectionMetrics);
        if (System.getProperty("ave.studio.session") != null) {
            JPanel details = new JPanel(new WrapLayout(FlowLayout.LEADING, 4, 2));
            for (JComponent control : List.of(showGrid,stepLabel,gridStep,snap)) details.add(control);
            details.setVisible(false);
            JToggleButton align = new JToggleButton(ThemeStudioTools.t("alignment"));
            align.addActionListener(e -> { details.setVisible(align.isSelected()); revalidate(); });
            zoomBar.add(align);
            JPanel footer = new JPanel(new BorderLayout());
            footer.add(zoomBar, BorderLayout.NORTH);
            footer.add(details);
            preview.add(footer, BorderLayout.SOUTH);
        } else preview.add(zoomBar, BorderLayout.SOUTH);
        canvas.addComponentListener(new ComponentAdapter() {
            @Override public void componentResized(ComponentEvent e) { updateZoomLabel(); }
        });
        JSplitPane split = new JSplitPane(JSplitPane.HORIZONTAL_SPLIT, rail, preview);
        if (System.getProperty("ave.studio.session")!=null) {
            JToggleButton toggle=new JToggleButton(ThemeStudioTools.t("layers"));
            int divider=split.getDividerSize();
            Runnable showLayers=()->{
                boolean show=toggle.isSelected();
                rail.setVisible(show);
                split.setDividerSize(show?divider:0);
                split.setDividerLocation(show?232:0);
            };
            toggle.addActionListener(e->showLayers.run());
            toggle.setName("layerEditor");
            toggle.setText(ThemeStudioTools.t("layerEditor"));
            toggle.setIcon(ShellIcons.of("layers",18));
            toggle.setFont(toggle.getFont().deriveFont(Font.BOLD));
            toggle.setHorizontalAlignment(SwingConstants.LEADING);
            toggle.setPreferredSize(new Dimension(232,34));
            header.add(toggle, BorderLayout.WEST);
            toggle.setSelected(frame!=null && frame.getWidth()>=1250);
            showLayers.run();
        }
        split.setResizeWeight(0);
        add(split);
        if (System.getProperty("ave.studio.session") == null) add(new JLabel(t("hint")), BorderLayout.SOUTH);
        bind(this, WHEN_ANCESTOR_OF_FOCUSED_COMPONENT, "ctrl Z", undo::doClick);
        bind(this, WHEN_ANCESTOR_OF_FOCUSED_COMPONENT, "ctrl Y", redo::doClick);
        bind(this, WHEN_ANCESTOR_OF_FOCUSED_COMPONENT, "ctrl shift Z", redo::doClick);
        refresh();
    }

    private static String t(String key, Object... args) { return UiText.get("elementDesigner", key, args); }
    private static JButton button(String key, Runnable run) {
        JButton b = new JButton(t(key));
        b.setName(key);
        b.addActionListener(e -> run.run());
        return b;
    }

    private static void bind(JComponent target, int condition, String key, Runnable run) {
        target.getInputMap(condition).put(KeyStroke.getKeyStroke(key), key);
        target.getActionMap().put(key, new AbstractAction() {
            @Override public void actionPerformed(ActionEvent e) { run.run(); }
        });
    }

    /** Recapture after navigation/layout. Reading a stage never rewrites its overrides. */
    public void refresh() {
        String previous = selected;
        canvas.cancel();
        scene = null;
        indexed.clear();
        rows.clear();
        root.removeAllChildren();
        boolean open = frame != null && frame.isShowing() && frame.getContentPane().getWidth() > 0
                && frame.getContentPane().getHeight() > 0;
        if (open) {
            captureNativeWindow();
            String shell = (String) frame.getRootPane().getClientProperty("ave.theme.shell");
            source.setText(t("source", shell == null ? t("unknown") : UiShellKind.byId(shell).title()));
        } else {
            source.setText(t("noWindow"));
        }
        if (frame instanceof MainFrame main) {
            syncing = true;
            try {
                stages.setModel(new DefaultComboBoxModel<>(open ? main.designerStages().toArray(String[]::new) : new String[0]));
                stages.setSelectedItem(open ? main.designerStage() : null);
                stages.setEnabled(open);
            } finally { syncing = false; }
        }
        // Edits belonging to another stage stay addressable even when the catalog cannot capture them.
        DefaultMutableTreeNode other = new DefaultMutableTreeNode();
        draft.path("elements").fieldNames().forEachRemaining(id -> {
            if (!indexed.containsKey(id)) addRow(other, id);
        });
        if (other.getChildCount() > 0) {
            other.setUserObject(new Object() { @Override public String toString() { return t("outside"); } });
            root.add(other);
        }
        refreshingLayers = true;
        ((DefaultTreeModel) layers.getModel()).reload();
        for (int i = 0; i < layers.getRowCount(); i++) layers.expandRow(i);
        select(previous);
        refreshingLayers = false;
        if (previous != null && selected == null) inspectSelection();
        updateActions();
        canvas.revalidate();
        updateZoomLabel();
    }

    /**
     * A running placement can be entirely outside its parent, or zero-sized when hidden. Read the
     * native slots before rearranging anything. Capture them in a single EDT callback, restoring the
     * running layout before Swing dispatches paint/input. The draft is composited on these pixels later.
     */
    private void captureNativeWindow() {
        List<LiveSlot> slots = new ArrayList<>();
        collectLiveSlots(frame.getContentPane(), slots);
        try {
            for (LiveSlot slot : slots) slot.place(slot.nativeSlot, null, null);
            captureWindow();
        } finally {
            // Parent-first in both directions: validating a parent may lay out its children again.
            for (LiveSlot slot : slots) slot.place(slot.applied, slot.destination, slot.hidden);
        }
    }

    private record LiveSlot(JComponent component, Rectangle nativeSlot, Rectangle applied, Object destination,
                            Object hidden) {
        void place(Rectangle bounds, Object destination, Object hidden) {
            component.putClientProperty(ThemeElementCatalog.ELEMENT_BOUNDS, destination);
            component.putClientProperty(ThemeElementCatalog.ELEMENT_HIDDEN, hidden);
            component.setBounds(bounds);
            component.validate();
        }
    }

    private void collectLiveSlots(Component c, List<LiveSlot> slots) {
        if (c instanceof JComponent jc && jc.getClientProperty(ThemeElementCatalog.ELEMENT_BOUNDS) instanceof Rectangle applied) {
            Rectangle nativeSlot = ThemeElementRuntime.nativeBounds(frame, jc);
            Rectangle parent = ThemeElementRuntime.nativeBounds(frame, jc.getParent());
            nativeSlot.translate(-parent.x, -parent.y);
            slots.add(new LiveSlot(jc, nativeSlot, jc.getBounds(), applied, jc.getClientProperty(ThemeElementCatalog.ELEMENT_HIDDEN)));
        }
        if (c instanceof Container group) {
            for (Component child : group.getComponents()) {
                if (child.isVisible()) collectLiveSlots(child, slots);
            }
        }
    }

    private void captureWindow() {
        Container content = frame.getContentPane();
        width = content.getWidth();
        height = content.getHeight();
        var items = ThemeElementCatalog.scan(frame);
        var branches = new IdentityHashMap<Component, ThemeElementCatalog.Item>();
        for (var original : items) {
            var item = original;
            // The runtime moves the scroll aperture; the view retains its own scroll coordinates.
            if (item.component().getParent() instanceof JViewport view && view.getView() == item.component()) {
                item = new ThemeElementCatalog.Item(item.id(), item.label(), view,
                        SwingUtilities.convertRectangle(view.getParent(), view.getBounds(), content), item.depth());
            }
            branches.put(item.component(), item);
            for (Component c = item.component().getParent(); c != null && c != content.getParent(); c = c.getParent()) {
                if (branches.containsKey(c)) break;
                branches.put(c, null);
            }
        }
        protectPasswords(content, branches);
        Rectangle window = new Rectangle(0, 0, width, height);
        scene = capture(content, window, window, branches, null, root);
    }

    private DefaultMutableTreeNode addRow(DefaultMutableTreeNode parent, String id) {
        var row = new DefaultMutableTreeNode(id);
        parent.add(row);
        rows.put(id, row);
        return row;
    }

    private void select(String id) {
        var node = rows.get(id);
        if (node == null) {
            layers.clearSelection();
            selected = null;
        } else {
            TreePath path = new TreePath(node.getPath());
            layers.setSelectionPath(path);
            layers.scrollPathToVisible(path);
        }
    }

    private void find(boolean next) {
        String query = search.getText().strip().toLowerCase(java.util.Locale.ROOT);
        if (query.isEmpty()) return;
        List<String> matches = new ArrayList<>();
        for (var nodes = root.preorderEnumeration(); nodes.hasMoreElements();) {
            var node = (DefaultMutableTreeNode) nodes.nextElement();
            if (!(node.getUserObject() instanceof String id)) continue;
            Layer layer = indexed.get(id);
            String caption = layer == null ? id : layer.item.label();
            if (caption.toLowerCase(java.util.Locale.ROOT).contains(query)) matches.add(id);
        }
        if (matches.isEmpty()) {
            select(null);
        } else {
            int index = next ? (matches.indexOf(selected) + 1) % matches.size() : 0;
            select(matches.get(index));
        }
    }

    private boolean hidden(String id) { return draft.path("elements").path(id).path("hidden").asBoolean(); }

    private boolean hiddenAncestor(Layer layer) {
        for (Layer p = layer == null ? null : layer.parent; p != null; p = p.parent) {
            if (p.item != null && hidden(p.item.id())) return true;
        }
        return false;
    }

    private void updateActions() {
        boolean exists = selected != null && (indexed.containsKey(selected) || draft.path("elements").has(selected));
        visibility.setEnabled(exists);
        visibility.setText(t(exists && hidden(selected) ? "restore" : "hide"));
        reset.setEnabled(exists && draft.path("elements").has(selected));
        undo.setEnabled(history.canUndo());
        redo.setEnabled(history.canRedo());
        updateMetrics();
        layers.repaint();
        canvas.repaint();
    }

    private void updateMetrics() {
        Rectangle r = selected != null && indexed.containsKey(selected)
                ? (canvas.pending != null ? canvas.pending : geometry(selected)) : null;
        selectionMetrics.setText(r == null ? "" : t("metrics", Math.round(r.x * (double) width / SCALE),
                Math.round(r.y * (double) height / SCALE), Math.round(r.width * (double) width / SCALE),
                Math.round(r.height * (double) height / SCALE)));
    }

    private void toggleVisibility() {
        if (selected == null) return;
        Rectangle geometry = geometry(selected);
        if (geometry != null) change(selected, placement(geometry, !hidden(selected)));
    }

    private ObjectNode placement(Rectangle r, boolean hide) {
        return draft.objectNode().put("x", r.x).put("y", r.y).put("w", r.width).put("h", r.height).put("hidden", hide);
    }

    private void change(String id, ObjectNode after) {
        if (id == null) return;
        JsonNode old = draft.path("elements").get(id);
        JsonNode before = old == null ? null : old.deepCopy();
        if (java.util.Objects.equals(before, after)) return;
        boolean hadMap = draft.has("elements");
        apply(id, after, false);
        history.addEdit(new AbstractUndoableEdit() {
            @Override public void undo() { super.undo(); apply(id, before, !hadMap); updateActions(); }
            @Override public void redo() { super.redo(); apply(id, after, false); updateActions(); }
        });
        updateActions();
    }

    private void apply(String id, JsonNode value, boolean removeEmpty) {
        if (value == null) {
            if (draft.get("elements") instanceof ObjectNode map) {
                map.remove(id);
                if (removeEmpty && map.isEmpty()) draft.remove("elements");
            }
        } else {
            ObjectNode map = draft.get("elements") instanceof ObjectNode existing ? existing : draft.putObject("elements");
            map.set(id, value.deepCopy());
        }
        layoutChange.run();
        // The extra group is derived from draft keys. Undo can also restore a key on a different stage.
        if (!indexed.containsKey(id)) refresh();
    }

    private static Rectangle read(JsonNode n) {
        return new Rectangle(n.path("x").asInt(), n.path("y").asInt(), n.path("w").asInt(), n.path("h").asInt());
    }

    private Rectangle geometry(String id) {
        JsonNode saved = draft.path("elements").get(id);
        if (saved != null && (!saved.has("anchor") || !indexed.containsKey(id))) return read(saved);
        Layer node = indexed.get(id);
        if (node == null) return null;
        Rectangle2D r = workingBounds(node);
        int w = clamp(Math.round(r.getWidth() * SCALE / width), 1, SCALE);
        int h = clamp(Math.round(r.getHeight() * SCALE / height), 1, SCALE);
        return new Rectangle(clamp(Math.round(r.getX() * SCALE / width), 0, SCALE - w),
                clamp(Math.round(r.getY() * SCALE / height), 0, SCALE - h), w, h);
    }

    private static int clamp(long n, int min, int max) { return (int) Math.max(min, Math.min(n, max)); }

    /** A captured branch. Raster tiles for scrolling tables are limited to the window-sized visible portion. */
    private static final class Layer {
        final ThemeElementCatalog.Item item;
        final Rectangle original, sample;
        final Layer parent;
        final List<Layer> children = new ArrayList<>();
        BufferedImage image;
        Color solid;
        Layer(ThemeElementCatalog.Item item, Rectangle original, Rectangle sample, Layer parent) {
            this.item = item;
            this.original = original;
            this.sample = sample;
            this.parent = parent;
        }
    }

    private Layer capture(Component c, Rectangle bounds, Rectangle viewport,
            IdentityHashMap<Component, ThemeElementCatalog.Item> branches, Layer parent, DefaultMutableTreeNode row) {
        var item = branches.get(c);
        if (item != null) bounds = new Rectangle(item.bounds());
        // An editable control can be dragged out from under its parent. Keep its whole face for that
        // gesture, while bounding the capture of large virtual tables/canvases to their aperture.
        Rectangle sample = bounds.width <= width && bounds.height <= height
                ? new Rectangle(bounds) : bounds.intersection(viewport);
        Layer layer = new Layer(item, bounds, sample, parent);
        if (item != null) {
            indexed.put(item.id(), layer);
            row = addRow(row, item.id());
        }
        boolean split = false;
        Component[] children = c instanceof Container container ? container.getComponents() : new Component[0];
        for (Component child : children) {
            if (branches.containsKey(child)) { split = true; break; }
        }
        if (!sample.isEmpty()) {
            if (split && !(c instanceof JComponent)) layer.solid = c.getBackground();
            else snapshot(layer, c, split);
        }
        if (split) {
            // Swing child zero is foremost. Display rows front first, paint the same children in reverse.
            for (Component child : children) {
                if (!child.isVisible() && !branches.containsKey(child)) continue;
                Rectangle r = child.getBounds();
                r.translate(bounds.x, bounds.y);
                if (!branches.containsKey(child) && !sample.intersects(r)) continue;
                layer.children.add(capture(child, r, sample, branches, layer, row));
            }
        }
        return layer;
    }

    // Split every visible ancestor of a password editor, even when the catalog omits that editor.
    // Printing an otherwise atomic container could expose a field whose echo character was disabled.
    private static boolean protectPasswords(Component c, IdentityHashMap<Component, ThemeElementCatalog.Item> branches) {
        boolean sensitive = c instanceof JPasswordField;
        if (c instanceof Container group) {
            for (Component child : group.getComponents()) {
                if (child.isVisible() && protectPasswords(child, branches)) sensitive = true;
            }
        }
        if (sensitive && !branches.containsKey(c)) branches.put(c, null);
        return sensitive;
    }

    private void snapshot(Layer layer, Component c, boolean separateChildren) {
        if (c instanceof JPasswordField) {
            layer.solid = c.getBackground();
            return;
        }
        Rectangle r = layer.sample;
        double scale = Math.min(1, 2560.0 / Math.max(width, height));
        BufferedImage tile = new BufferedImage(Math.max(1, (int) Math.ceil(r.width * scale)),
                Math.max(1, (int) Math.ceil(r.height * scale)), BufferedImage.TYPE_INT_ARGB_PRE);
        Graphics2D g = tile.createGraphics();
        try {
            g.scale((double) tile.getWidth() / r.width, (double) tile.getHeight() / r.height);
            g.translate(layer.original.x - r.x, layer.original.y - r.y);
            // The extra pixel lets Swing paint the panel itself even with an opaque child covering its entire face.
            g.setClip(r.x - layer.original.x - 1, r.y - layer.original.y - 1, r.width + 2, r.height + 2);
            c.printAll(separateChildren ? new SurfaceGraphics(g) : g);
        } finally { g.dispose(); }
        int[] pixels = ((DataBufferInt) tile.getRaster().getDataBuffer()).getData();
        int first = pixels[0];
        for (int color : pixels) {
            if (color != first) { layer.image = tile; return; }
        }
        if (first != 0) layer.solid = new Color(tile.getRGB(0, 0), true);
    }

    /**
     * Swing's child painter tests the clip before invoking each child. Give only that painter an empty
     * clip, so even a password field with echo disabled is never painted. The component, its UI delegate
     * and border receive the real clip. No visibility or layout setters run on the captured components.
     */
    private static final class SurfaceGraphics extends Graphics2DProxy {
        private static final StackWalker CALLER = StackWalker.getInstance(StackWalker.Option.RETAIN_CLASS_REFERENCE);
        private static final Shape EMPTY = new Rectangle();
        SurfaceGraphics(Graphics2D graphics) { super(graphics); }
        @Override public Graphics create() { return new SurfaceGraphics((Graphics2D) super.create()); }
        @Override public Graphics create(int x, int y, int w, int h) {
            return new SurfaceGraphics((Graphics2D) super.create(x, y, w, h));
        }
        @Override public Shape getClip() {
            return CALLER.getCallerClass() == JComponent.class ? EMPTY : super.getClip();
        }
    }

    private Rectangle override(Layer node) {
        if (node.item == null) return null;
        String id = node.item.id();
        if (id.equals(canvas.dragId) && canvas.pending != null) return canvas.pending;
        JsonNode saved = draft.path("elements").get(id);
        return saved == null ? null : read(saved);
    }

    private Rectangle2D workingBounds(Layer node) {
        Rectangle r = override(node);
        if (r != null && node.item != null && node.item.component() instanceof AbstractButton
                && !(node.item.id().equals(canvas.dragId) && canvas.pending!=null)) {
            JsonNode anchor = draft.path("elements").path(node.item.id()).path("anchor");
            Layer target = indexed.get(anchor.path("panel").asText());
            if (target != null && (target.item.component() instanceof JPanel || target.item.component() instanceof JToolBar)
                    && !SwingUtilities.isDescendingFrom(target.item.component(),node.item.component())) {
                Rectangle2D parent = workingBounds(target);
                return map(read(anchor),new Rectangle(0,0,SCALE,SCALE),parent);
            }
        }
        if (r != null) return new Rectangle2D.Double((double) r.x * width / SCALE, (double) r.y * height / SCALE,
                (double) r.width * width / SCALE, (double) r.height * height / SCALE);
        if (node.parent == null) return node.original;
        return map(node.original, node.parent.original, workingBounds(node.parent));
    }

    private static Rectangle2D map(Rectangle r, Rectangle base, Rectangle2D dest) {
        double sx = dest.getWidth() / Math.max(1, base.width), sy = dest.getHeight() / Math.max(1, base.height);
        return new Rectangle2D.Double(dest.getX() + (r.x - base.x) * sx, dest.getY() + (r.y - base.y) * sy,
                r.width * sx, r.height * sy);
    }

    private void updateZoomLabel() {
        zoomValue.setText(scene == null || width <= 0 ? "" : t("zoom", Math.round(canvas.artboard().width * 100.0 / width)));
    }

    /** Keep the same location in the captured window under the pointer through scrollbar/layout changes. */
    private void setZoom(double factor, Point anchor) {
        if (scene == null) return;
        JViewport view = viewport.getViewport();
        if (anchor == null) anchor = new Point(view.getWidth() / 2, view.getHeight() / 2);
        Rectangle old = canvas.artboard();
        Point origin = view.getViewPosition();
        double x = (double) (origin.x + anchor.x - old.x) / old.width;
        double y = (double) (origin.y + anchor.y - old.y) / old.height;
        zoom = Math.clamp(factor, 1, 12);
        canvas.cancel();
        canvas.revalidate();
        viewport.doLayout();
        view.doLayout();
        Rectangle now = canvas.artboard();
        view.setViewPosition(new Point(clamp(Math.round(now.x + x * now.width - anchor.x), 0,
                Math.max(0, canvas.getWidth() - view.getWidth())), clamp(Math.round(now.y + y * now.height - anchor.y),
                0, Math.max(0, canvas.getHeight() - view.getHeight()))));
        updateZoomLabel();
        canvas.repaint();
    }

    private final class Canvas extends JPanel implements Scrollable {
        private String dragId, clickId;
        private Rectangle start, pending;
        private Point press;
        private int horizontal, vertical;
        private final ThemeSnapAxis snapX = new ThemeSnapAxis(), snapY = new ThemeSnapAxis();
        private static final int HANDLE = 8;
        private record Draw(Layer layer, Rectangle2D bounds, Rectangle2D clip, String owner) {}

        Canvas() {
            setName("elementCanvas");
            getAccessibleContext().setAccessibleName(t("canvas"));
            setFocusable(true);
            setAutoscrolls(true);
            setMinimumSize(new Dimension(160, 120));
            MouseAdapter mouse = new MouseAdapter() {
                @Override public void mousePressed(MouseEvent e) { begin(e); }
                @Override public void mouseDragged(MouseEvent e) { drag(e); }
                @Override public void mouseReleased(MouseEvent e) { finish(e); }
                @Override public void mouseMoved(MouseEvent e) { updateCursor(e.getPoint()); }
            };
            addMouseListener(mouse);
            addMouseMotionListener(mouse);
            bind(this, WHEN_FOCUSED, "ESCAPE", this::cancel);
            bindNudges(this);
        }

        private void bindNudges(JComponent component) {
            for (String key : List.of("LEFT", "RIGHT", "UP", "DOWN")) {
                int dx = key.equals("LEFT") ? -1 : key.equals("RIGHT") ? 1 : 0;
                int dy = key.equals("UP") ? -1 : key.equals("DOWN") ? 1 : 0;
                bind(component, WHEN_FOCUSED, key, () -> nudge(dx, dy, false, 1));
                bind(component, WHEN_FOCUSED, "shift " + key, () -> nudge(dx, dy, true, 1));
                bind(component, WHEN_FOCUSED, "ctrl " + key, () -> nudge(dx, dy, false, (Integer) gridStep.getSelectedItem()));
                bind(component, WHEN_FOCUSED, "ctrl shift " + key, () -> nudge(dx, dy, true, (Integer) gridStep.getSelectedItem()));
            }
        }

        @Override public Dimension getPreferredScrollableViewportSize() { return new Dimension(560, 360); }
        @Override public Dimension getPreferredSize() {
            if (viewport == null || viewport.getWidth() <= 20 || width <= 0 || height <= 0)
                return getPreferredScrollableViewportSize();
            double fit = Math.min((viewport.getWidth() - 20.0) / width, (viewport.getHeight() - 20.0) / height);
            return new Dimension(20 + (int) Math.round(width * fit * zoom), 20 + (int) Math.round(height * fit * zoom));
        }
        @Override public boolean getScrollableTracksViewportWidth() {
            return zoom == 1 || getParent() instanceof JViewport v && getPreferredSize().width <= v.getWidth();
        }
        @Override public boolean getScrollableTracksViewportHeight() {
            return zoom == 1 || getParent() instanceof JViewport v && getPreferredSize().height <= v.getHeight();
        }
        @Override public int getScrollableUnitIncrement(Rectangle rect, int orientation, int direction) { return 24; }
        @Override public int getScrollableBlockIncrement(Rectangle rect, int orientation, int direction) {
            return Math.max(24, (orientation == SwingConstants.HORIZONTAL ? rect.width : rect.height) - 24);
        }

        private Rectangle artboard() {
            double zoom = Math.min((getWidth() - 20.0) / Math.max(1, width), (getHeight() - 20.0) / Math.max(1, height));
            int w = Math.max(1, (int) Math.round(width * zoom)), h = Math.max(1, (int) Math.round(height * zoom));
            return new Rectangle((getWidth() - w) / 2, (getHeight() - h) / 2, w, h);
        }

        private Rectangle2D screen(Rectangle2D world) {
            Rectangle a = artboard();
            return new Rectangle2D.Double(a.x + world.getX() * a.width / width, a.y + world.getY() * a.height / height,
                    world.getWidth() * a.width / width, world.getHeight() * a.height / height);
        }

        private List<Draw> drawings() {
            List<Draw> normal = new ArrayList<>(), moved = new ArrayList<>();
            if (scene != null) collect(scene, null, artboard(), normal, moved, null);
            normal.addAll(moved);
            return normal;
        }

        private void collect(Layer n, Rectangle2D parentBounds, Rectangle2D parentClip, List<Draw> pass,
                List<Draw> moved, String owner) {
            Rectangle explicit = override(n);
            if (n.item != null) {
                owner = n.item.id();
                if (hidden(owner)) return;
            }
            Rectangle2D world;
            if (explicit != null) {
                world = workingBounds(n);
                parentClip = artboard();
                pass = moved;
            } else world = n.parent == null ? n.original : map(n.original, n.parent.original, parentBounds);
            Rectangle2D b = screen(world);
            Rectangle2D clip = b.createIntersection(parentClip);
            if (!clip.isEmpty()) pass.add(new Draw(n, b, clip, owner));
            for (int i = n.children.size() - 1; i >= 0; i--)
                collect(n.children.get(i), world, clip, pass, moved, owner);
        }

        private String hit(Point p) {
            var draws = drawings();
            for (int i = draws.size() - 1; i >= 0; i--) {
                Draw d = draws.get(i);
                if (d.clip.contains(p) && d.owner != null) return d.owner;
            }
            return null;
        }

        private Rectangle selectionBounds() {
            Layer layer = indexed.get(selected);
            if (layer == null || hidden(selected) || hiddenAncestor(layer)) return null;
            return screen(workingBounds(layer)).getBounds();
        }

        private void begin(MouseEvent e) {
            if (!SwingUtilities.isLeftMouseButton(e) || scene == null) return;
            requestFocusInWindow();
            if (take.isSelected()) {
                String id = parameterAt(e.getPoint());
                if (id != null) {
                    carried = id;
                    carriedAt = e.getPoint();
                    carriedStage = null;
                    repaint();
                    return;
                }
            }
            Point p = e.getPoint();
            String hit = hit(p);
            Rectangle b = selectionBounds();
            int[] handle = handle(b, p);
            boolean selectedBody = fromTree && b != null && b.contains(p);
            String target = selectedBody || handle != null ? selected : hit;
            select(target);
            fromTree = false;
            if (target == null) return;
            clickId = hit;
            dragId = target;
            start = geometry(target);
            press = p;
            horizontal = handle == null ? 0 : handle[0];
            vertical = handle == null ? 0 : handle[1];
            captureSnapTargets();
        }

        private void captureSnapTargets() {
            snapX.reset();
            snapY.reset();
            if (!snap.isSelected()) return;
            Rectangle a = artboard();
            Layer moving = indexed.get(dragId);
            for (Draw d : drawings()) {
                if (d.layer.item == null || belongsTo(d.layer, moving)) continue;
                snapX.include(d.bounds.getMinX(), d.bounds.getMaxX(), d.clip.getMinX(), d.clip.getMaxX(), a.x, a.width);
                snapY.include(d.bounds.getMinY(), d.bounds.getMaxY(), d.clip.getMinY(), d.clip.getMaxY(), a.y, a.height);
            }
        }

        private boolean belongsTo(Layer node, Layer ancestor) {
            for (Layer p = node; p != null; p = p.parent) if (p == ancestor) return true;
            return false;
        }

        private int[] handle(Rectangle b, Point p) {
            if (b == null) return null;
            for (int i : new int[]{1, -1}) for (int j : new int[]{1, -1}) {
                if (grip(b, i, j).contains(p)) return new int[]{i, j};
            }
            return null;
        }

        private Rectangle grip(Rectangle r, int x, int y) {
            return new Rectangle(r.x + (x > 0 ? r.width : 0) - HANDLE / 2,
                    r.y + (y > 0 ? r.height : 0) - HANDLE / 2, HANDLE, HANDLE);
        }

        private void updateCursor(Point p) {
            int[] grip = handle(selectionBounds(), p);
            if (take.isSelected() && scene != null && parameterAt(p) != null) {
                setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
                return;
            }
            int type = grip == null ? (scene != null && hit(p) != null ? Cursor.MOVE_CURSOR : Cursor.DEFAULT_CURSOR)
                    : grip[0] == grip[1] ? Cursor.NW_RESIZE_CURSOR : Cursor.NE_RESIZE_CURSOR;
            setCursor(Cursor.getPredefinedCursor(type));
        }

        // ---- carrying a catalog value from a panel to a stage tab ----
        private String carried, carriedStage;
        private Point carriedAt;

        /** Catalog id tagged on the live component under the pointer (the field or its caption), or null. */
        private String parameterAt(Point p) {
            String hit = hit(p);
            Layer layer = hit == null ? null : indexed.get(hit);
            if (layer == null) return null;
            Rectangle a = artboard();
            Rectangle2D box = workingBounds(layer);
            double wx = (p.x - a.x) * (double) width / a.width, wy = (p.y - a.y) * (double) height / a.height;
            // The hit item may be the editable field itself, whose tagged row is its ancestor: walk all the way up.
            Component root = layer.item.component();
            Component deep = SwingUtilities.getDeepestComponentAt(root, (int) Math.round(wx - box.getX()),
                    (int) Math.round(wy - box.getY()));
            for (Component c = deep; c != null; c = c.getParent()) {
                if (c instanceof JComponent jc && jc.getClientProperty(ParameterSources.KEY) instanceof String id) return id;
            }
            return null;
        }

        /** Stage key of the tab button under the pointer, or null. */
        private String stageAt(Point p) {
            String hit = hit(p);
            for (Layer l = hit == null ? null : indexed.get(hit); l != null; l = l.parent)
                if (l.item != null && l.item.component().getClientProperty(ThemeControls.ID) instanceof String id
                        && id.startsWith("stage.")) return id.substring(6);
            return null;
        }

        private void drag(MouseEvent e) {
            if (carried != null) {
                carriedAt = e.getPoint();
                carriedStage = stageAt(carriedAt);
                repaint();
                return;
            }
            if (press == null) return;
            Point p = e.getPoint();
            Rectangle a = artboard();
            int dx = (int) Math.round((p.x - press.x) * (double) SCALE / a.width);
            int dy = (int) Math.round((p.y - press.y) * (double) SCALE / a.height);
            if (e.isShiftDown() && horizontal == 0 && vertical == 0) {
                if (Math.abs(p.x - press.x) >= Math.abs(p.y - press.y)) dy = 0;
                else dx = 0;
            }
            pending = adjusted(start, dx, dy, horizontal, vertical);
            snapX.clearGuide();
            snapY.clearGuide();
            if (snap.isSelected() && !e.isAltDown() && !pending.equals(start)) {
                int step = (Integer) gridStep.getSelectedItem();
                int sx = dx == 0 ? 0 : snapX.correction(pending.x, pending.width, horizontal, width, a.width, step);
                int sy = dy == 0 ? 0 : snapY.correction(pending.y, pending.height, vertical, height, a.height, step);
                pending = adjusted(pending, sx, sy, horizontal, vertical);
            }
            if (pending.equals(start)) pending = null;
            updateMetrics();
            repaint();
        }

        private ObjectNode keepAnchor(String id, Rectangle r) {
            Layer panel=indexed.get(draft.path("elements").path(id).path("anchor").path("panel").asText());
            return panel==null ? placement(r,false) : relativePlacement(r,panel);
        }

        private ObjectNode relativePlacement(Rectangle result,Layer panel) {
            ObjectNode value=placement(result,false);
            Rectangle2D bounds=workingBounds(panel);
            if (bounds.isEmpty()) return value;
            int w=clamp(Math.round(result.width*(double)width/bounds.getWidth()),1,SCALE);
            int h=clamp(Math.round(result.height*(double)height/bounds.getHeight()),1,SCALE);
            int x=clamp(Math.round((result.x*(double)width-bounds.getX()*SCALE)/bounds.getWidth()),0,SCALE-w);
            int y=clamp(Math.round((result.y*(double)height-bounds.getY()*SCALE)/bounds.getHeight()),0,SCALE-h);
            value.putObject("anchor").put("panel",panel.item.id()).put("x",x).put("y",y).put("w",w).put("h",h);
            return value;
        }

        private ObjectNode attach(String id, Rectangle result, Point at) {
            ObjectNode value = placement(result,false);
            Layer source = indexed.get(id);
            if (source == null || !(source.item.component() instanceof AbstractButton)) return value;
            List<Draw> visible = drawings();
            for (int i=visible.size()-1; i>=0; i--) {
                Draw d=visible.get(i);
                if (!d.clip.contains(at) || d.layer.item == null) continue;
                var panel=d.layer.item.component();
                if (!(panel instanceof JPanel || panel instanceof JToolBar) ||
                        SwingUtilities.isDescendingFrom(panel,source.item.component())) continue;
                // A normal drag within the original container keeps free positioning.
                if (SwingUtilities.isDescendingFrom(source.item.component(),panel)) return value;
                return relativePlacement(result,d.layer);
            }
            return value;
        }

        private void finish(MouseEvent e) {
            if (carried != null && SwingUtilities.isLeftMouseButton(e)) {
                String id = carried, stage = stageAt(e.getPoint());
                cancel();
                if (parameterDrop != null) parameterDrop.receive(id, stage, e.getLocationOnScreen());
                return;
            }
            if (press == null || !SwingUtilities.isLeftMouseButton(e)) return;
            drag(e);
            String id = dragId, click = clickId;
            Rectangle result = pending;
            boolean body = horizontal == 0 && vertical == 0;
            cancel();
            Layer dragged=indexed.get(id);
            if (body && dragged!=null && dragged.item.component() instanceof AbstractButton && paletteDrop!=null
                    && paletteDrop.receive(id,dragged.item.label(),e.getLocationOnScreen())) return;
            if (result != null) change(id, body ? attach(id,result,e.getPoint()) : keepAnchor(id,result));
            else if (body && click != null) { select(click); inspectSelection(); }
            fromTree = false;
        }

        private void cancel() {
            carried = carriedStage = null;
            carriedAt = null;
            press = null;
            start = pending = null;
            dragId = clickId = null;
            snapX.clearGuide();
            snapY.clearGuide();
            updateMetrics();
            repaint();
        }

        private void nudge(int dx, int dy, boolean resize, int step) {
            if (press != null || selectionBounds() == null) return;
            Rectangle before = geometry(selected);
            int x = before.x + (resize ? before.width : 0);
            int y = before.y + (resize ? before.height : 0);
            Rectangle next = adjusted(before, pixelDelta(x, dx * step, width), pixelDelta(y, dy * step, height),
                    resize ? 1 : 0, resize ? 1 : 0);
            if (!next.equals(before)) change(selected, keepAnchor(selected,next));
        }

        private int pixelDelta(int coordinate, int pixels, int dimension) {
            if (pixels == 0) return 0;
            long target = Math.round((double) coordinate * dimension / SCALE) + pixels;
            return (int) Math.round((double) target * SCALE / dimension) - coordinate;
        }

        @Override protected void paintComponent(Graphics graphics) {
            super.paintComponent(graphics);
            if (scene == null) return;
            Graphics2D g = (Graphics2D) graphics.create();
            try {
                Rectangle a = artboard();
                g.setColor(UIManager.getColor("Panel.background"));
                g.fill(a);
                g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
                for (Draw d : drawings()) {
                    Layer n = d.layer;
                    if (n.image == null && n.solid == null) continue;
                    Rectangle target = map(n.sample, n.original, d.bounds).getBounds();
                    g.setClip(graphics.getClip());
                    g.clip(d.clip);
                    if (n.image == null) {
                        g.setColor(n.solid);
                        g.fill(target);
                    } else g.drawImage(n.image, target.x, target.y, target.width, target.height, null);
                }
                g.setClip(graphics.getClip());
                g.clip(a);
                if (showGrid.isSelected()) paintGrid(g, a);
                paintGuides(g, a);
                g.setClip(graphics.getClip());
                Rectangle b = selectionBounds();
                if (b != null) {
                    g.setColor(UIManager.getColor("List.selectionBackground"));
                    g.setStroke(new BasicStroke(2));
                    g.draw(b);
                    for (int i : new int[]{-1, 1}) for (int j : new int[]{-1, 1}) {
                        Rectangle grip = grip(b, i, j);
                        g.setColor(UIManager.getColor("List.selectionForeground"));
                        g.fill(grip);
                        g.setColor(UIManager.getColor("List.selectionBackground"));
                        g.draw(grip);
                    }
                }
                paintCarried(g);
            } finally { g.dispose(); }
        }

        private void paintCarried(Graphics2D g) {
            if (carried == null || carriedAt == null) return;
            if (carriedStage != null) {
                for (Layer l : indexed.values()) {
                    if (!(l.item.component().getClientProperty(ThemeControls.ID) instanceof String id) || !id.equals("stage." + carriedStage)) continue;
                    g.setColor(UIManager.getColor("Component.accentColor") != null
                            ? UIManager.getColor("Component.accentColor") : UIManager.getColor("List.selectionBackground"));
                    g.setStroke(new BasicStroke(3));
                    g.draw(screen(workingBounds(l)));
                }
            }
            var parameter = com.vjstb.ledscheme.theme.ParameterCatalog.find(carried);
            String text = parameter == null ? carried : parameter.display("en".equals(UiText.locale().getLanguage()));
            FontMetrics fm = g.getFontMetrics();
            int w = fm.stringWidth(text) + 16, h = fm.getHeight() + 8, x = carriedAt.x + 12, y = carriedAt.y + 12;
            g.setColor(UIManager.getColor("List.selectionBackground"));
            g.fillRoundRect(x, y, w, h, 8, 8);
            g.setColor(UIManager.getColor("List.selectionForeground"));
            g.drawString(text, x + 8, y + 4 + fm.getAscent());
        }

        private void paintGrid(Graphics2D g, Rectangle a) {
            int step = (Integer) gridStep.getSelectedItem();
            // Thin out crowded lines in an overview while keeping their origin fixed.
            while (step * (double) a.width / width < 4) step *= 2;
            Rectangle clip = g.getClipBounds();
            if (clip == null || clip.isEmpty()) return;
            double sx = (double) a.width / width, sy = (double) a.height / height;
            int firstCol = Math.max(0, (int) Math.floor((clip.x - a.x) / sx / step));
            int firstRow = Math.max(0, (int) Math.floor((clip.y - a.y) / sy / step));
            Stroke solid = g.getStroke();
            Stroke dots = new BasicStroke(1, BasicStroke.CAP_BUTT, BasicStroke.JOIN_MITER, 1,
                    new float[]{1, (float) Math.max(1, sy * step - 1)}, 0);
            for (int col = firstCol; col * (double) step <= width; col++) {
                int x = a.x + (int) Math.round(col * step * sx);
                if (x > clip.getMaxX()) break;
                boolean major = col % 4 == 0;
                g.setColor(major ? GRID_MAJOR : GRID_MINOR);
                g.setStroke(major ? solid : dots);
                g.drawLine(x, a.y, x, a.y + a.height);
            }
            g.setStroke(solid);
            g.setColor(GRID_MAJOR);
            for (int row = firstRow - firstRow % 4; row * (double) step <= height; row += 4) {
                int y = a.y + (int) Math.round(row * step * sy);
                if (y > clip.getMaxY()) break;
                g.drawLine(clip.x, y, clip.x + clip.width, y);
            }
        }

        private void paintGuides(Graphics2D g, Rectangle a) {
            g.setColor(GUIDE_COLOR);
            if (snapX.guide() >= 0) {
                int x = a.x + (int) Math.round(snapX.guide() * (double) a.width / SCALE);
                g.drawLine(x, a.y, x, a.y + a.height);
            }
            if (snapY.guide() >= 0) {
                int y = a.y + (int) Math.round(snapY.guide() * (double) a.height / SCALE);
                g.drawLine(a.x, y, a.x + a.width, y);
            }
        }
    }

    private static final Color GRID_MINOR = new Color(124, 153, 176, 92);
    private static final Color GRID_MAJOR = new Color(115, 150, 181, 64);
    private static final Color GUIDE_COLOR = new Color(232, 85, 154);

    private static Rectangle adjusted(Rectangle r, int dx, int dy, int horizontal, int vertical) {
        if (horizontal == 0 && vertical == 0) return new Rectangle(clamp((long) r.x + dx, 0, SCALE - r.width),
                clamp((long) r.y + dy, 0, SCALE - r.height), r.width, r.height);
        int left = r.x, right = r.x + r.width, top = r.y, bottom = r.y + r.height;
        if (horizontal < 0) left = clamp((long) left + dx, 0, right - 1);
        if (horizontal > 0) right = clamp((long) right + dx, left + 1, SCALE);
        if (vertical < 0) top = clamp((long) top + dy, 0, bottom - 1);
        if (vertical > 0) bottom = clamp((long) bottom + dy, top + 1, SCALE);
        return new Rectangle(left, top, right - left, bottom - top);
    }
}
