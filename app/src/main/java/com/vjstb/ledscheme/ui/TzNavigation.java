package com.vjstb.ledscheme.ui;

import com.vjstb.ledscheme.model.TzBlock;
import java.util.*;
import java.util.function.Function;
import javax.swing.*;
import javax.swing.tree.*;

/** Blocks remain grouped; their generated images are independently selectable children. */
final class TzNavigation extends JTree {
    record Item(TzBlock block, String key, String title) { @Override public String toString() { return title; } }
    private final DefaultListModel<TzBlock> blocks;
    private final Function<TzBlock, String> label;
    private Map<String, Map<String, String>> images = Map.of();
    private boolean logo;
    private int logoIndex;
    TzNavigation(DefaultListModel<TzBlock> blocks, Function<TzBlock, String> label) {
        this.blocks = blocks; this.label = label; setRootVisible(false); setShowsRootHandles(true); setRowHeight(26);
        getSelectionModel().setSelectionMode(TreeSelectionModel.SINGLE_TREE_SELECTION);
        blocks.addListDataListener(new javax.swing.event.ListDataListener() {
            public void intervalAdded(javax.swing.event.ListDataEvent e) { rebuild(); }
            public void intervalRemoved(javax.swing.event.ListDataEvent e) { rebuild(); }
            public void contentsChanged(javax.swing.event.ListDataEvent e) { repaint(); }
        });
        setCellRenderer(new DefaultTreeCellRenderer() {
            @Override public java.awt.Component getTreeCellRendererComponent(JTree tree, Object value, boolean selected, boolean expanded, boolean leaf, int row, boolean focus) {
                super.getTreeCellRendererComponent(tree, value, selected, expanded, leaf, row, focus);
                if (((DefaultMutableTreeNode) value).getUserObject() instanceof Item item) {
                    setText(item.key().isEmpty() && item.block() != null ? label.apply(item.block()) : item.title());
                    setToolTipText(getText());
                    if (item.block() != null && !item.block().isEnabled()) setForeground(UIManager.getColor("Label.disabledForeground"));
                }
                return this;
            }
        });
        ToolTipManager.sharedInstance().registerComponent(this); rebuild();
    }
    Item selected() { return getLastSelectedPathComponent() instanceof DefaultMutableTreeNode n && n.getUserObject() instanceof Item i ? i : null; }
    TzBlock getSelectedValue() { Item i = selected(); return i == null ? null : i.block(); }
    int getSelectedIndex() { return blocks.indexOf(getSelectedValue()); }
    void setSelectedIndex(int i) { if (i >= 0 && i < blocks.size()) select(blocks.get(i).getId(), ""); else clearSelection(); }
    void addListSelectionListener(javax.swing.event.ListSelectionListener listener) {
        addTreeSelectionListener(e -> listener.valueChanged(new javax.swing.event.ListSelectionEvent(this, getSelectedIndex(), getSelectedIndex(), false)));
    }
    void setImages(Map<String, Map<String, String>> values, boolean hasLogo) { images = values; logo = hasLogo; rebuild(); }
    void setLogoPosition(int value, boolean visible) { logoIndex = value; logo = visible; rebuild(); }
    void select(String id, String key) {
        DefaultMutableTreeNode root = (DefaultMutableTreeNode) getModel().getRoot();
        var nodes = root.depthFirstEnumeration();
        while (nodes.hasMoreElements()) {
            var n = (DefaultMutableTreeNode) nodes.nextElement();
            if (n.getUserObject() instanceof Item item && (item.block() == null ? "logo" : item.block().getId()).equals(id) && item.key().equals(key)) {
                TreePath path = new TreePath(n.getPath()); setSelectionPath(path); scrollPathToVisible(path); return;
            }
        }
    }
    private void rebuild() {
        Item before = selected();
        var root = new DefaultMutableTreeNode("Document");
        for (int i = 0; i < blocks.size(); i++) {
            if (logo && i == logoIndex) addLogo(root);
            TzBlock b = blocks.get(i); var node = new DefaultMutableTreeNode(new Item(b, "", label.apply(b))); root.add(node);
            images.getOrDefault(b.getId(), Map.of()).forEach((key, title) -> node.add(new DefaultMutableTreeNode(new Item(b, key, title))));
        }
        if (logo && logoIndex >= blocks.size()) addLogo(root);
        setModel(new DefaultTreeModel(root));
        for (int i = 0; i < getRowCount(); i++) expandRow(i);
        if (before != null) select(before.block() == null ? "logo" : before.block().getId(), before.key());
    }
    private void addLogo(DefaultMutableTreeNode root) {
        root.add(new DefaultMutableTreeNode(new Item(null, "logo", com.vjstb.ledscheme.i18n.UiText.get("sceneMediaUi", "brief.logo"))));
    }
}
