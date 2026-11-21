package com.vjstb.ledscheme.net;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * State of the network designer without any Swing: the document, the selected node, undo and redo. The window only
 * shows it and calls these operations, so everything the designer can do is testable and the same operations are
 * available to an agent. Editing is free: nothing is refused because the result would be invalid; {@link #problem()}
 * is the separate check.
 */
public final class NetEditor {
    private static final int UNDO_LIMIT = 100;

    private NetNode root;
    private List<Integer> selection = List.of();
    /** What an undo step returns to: the document and what was selected in it. */
    private record Snap(NetNode root, List<Integer> selection) {}

    private final Deque<Snap> undo = new ArrayDeque<>(), redo = new ArrayDeque<>();
    private final List<Runnable> listeners = new CopyOnWriteArrayList<>();
    private boolean dirty;

    public NetEditor(NetNode root) {
        this.root = root;
    }

    public NetNode root() { return root; }

    public List<Integer> selection() { return selection; }

    public NetNode selected() {
        NetNode n = NetEdit.get(root, selection);
        return n == null ? root : n;
    }

    public boolean dirty() { return dirty; }

    public void markSaved() { dirty = false; }

    public void onChange(Runnable r) { listeners.add(r); }

    private void changed() {
        for (Runnable r : listeners) r.run();
    }

    public void select(List<Integer> path) {
        selection = NetEdit.get(root, path) == null ? List.of() : List.copyOf(path);
        changed();
    }

    private void apply(NetNode next, List<Integer> nextSelection) {
        undo.push(new Snap(root, selection));
        while (undo.size() > UNDO_LIMIT) undo.removeLast();
        redo.clear();
        root = next;
        selection = NetEdit.get(root, nextSelection) == null ? List.of() : List.copyOf(nextSelection);
        dirty = true;
        changed();
    }

    public boolean canUndo() { return !undo.isEmpty(); }

    public boolean canRedo() { return !redo.isEmpty(); }

    public void undo() {
        if (undo.isEmpty()) return;
        redo.push(new Snap(root, selection));
        Snap back = undo.pop();
        root = back.root();
        selection = back.selection();
        dirty = true;
        changed();
    }

    public void redo() {
        if (redo.isEmpty()) return;
        undo.push(new Snap(root, selection));
        Snap forward = redo.pop();
        root = forward.root();
        selection = forward.selection();
        dirty = true;
        changed();
    }

    // ---- structure ------------------------------------------------------------------------------------------

    /** Where a new node of {@code type} goes: into the selected container if it has room, else after the selection. */
    public List<Integer> whereToAdd() {
        NetNode sel = selected();
        if (NetCodec.container(sel.type()) && NetCodec.capacity(sel.type()) < 0) return selection;
        if (selection.isEmpty()) return List.of();
        return selection.subList(0, selection.size() - 1);
    }

    /** Adds a node of the type (see {@link NetEdit#defaultNode}) and selects it; returns its path. */
    public List<Integer> add(String type) {
        return add(NetEdit.defaultNode(type));
    }

    public List<Integer> add(NetNode node) {
        List<Integer> parent = whereToAdd();
        NetNode p = NetEdit.get(root, parent);
        // a container with a fixed number of children (split, card…) is not given more: the new node goes beside it
        while (!parent.isEmpty() && NetCodec.capacity(p.type()) >= 0) {
            parent = parent.subList(0, parent.size() - 1);
            p = NetEdit.get(root, parent);
        }
        if (NetCodec.capacity(p.type()) >= 0 || !NetCodec.container(p.type())) return List.of();
        int index = p.children().size();
        if (parent.size() < selection.size() && parent.equals(selection.subList(0, parent.size()))) {
            index = selection.get(parent.size()) + 1; // right after the selected sibling
        }
        NetNode fresh = NetEdit.freshCopy(root, node);
        List<Integer> path = new ArrayList<>(parent);
        path.add(index);
        apply(NetEdit.insert(root, parent, index, fresh), path);
        return path;
    }

    public void remove() {
        if (selection.isEmpty()) return;
        List<Integer> parent = selection.subList(0, selection.size() - 1);
        NetNode p = NetEdit.get(root, parent);
        // fixed-capacity parents keep their number of children: the removed one becomes a spacer instead
        if (NetCodec.capacity(p.type()) >= 0) {
            apply(NetEdit.replace(root, selection, NetEdit.defaultNode("spacer")), selection);
            return;
        }
        apply(NetEdit.remove(root, selection), parent);
    }

    public void duplicate() {
        if (selection.isEmpty()) return;
        List<Integer> parent = selection.subList(0, selection.size() - 1);
        NetNode p = NetEdit.get(root, parent);
        if (NetCodec.capacity(p.type()) >= 0) return;
        int at = selection.get(selection.size() - 1) + 1;
        var path = new ArrayList<>(parent);
        path.add(at);
        apply(NetEdit.insert(root, parent, at, NetEdit.freshCopy(root, selected())), path);
    }

    public void move(int delta) {
        if (selection.isEmpty()) return;
        List<Integer> parent = selection.subList(0, selection.size() - 1);
        int from = selection.get(selection.size() - 1), to = from + delta;
        NetNode p = NetEdit.get(root, parent);
        if (to < 0 || to >= p.children().size()) return;
        var kids = new ArrayList<>(p.children());
        kids.add(to, kids.remove(from));
        var path = new ArrayList<>(parent);
        path.add(to);
        apply(NetEdit.replace(root, parent, new NetNode(p.id(), p.type(), p.params(), p.bind(), p.style(), kids)), path);
    }

    /** Puts the selected node into a new container of the given type (a one-child fixed container is refused). */
    public void wrap(String containerType) {
        if (selection.isEmpty() || NetCodec.capacity(containerType) > 1 || !NetCodec.container(containerType)) return;
        NetNode inner = selected();
        NetNode box = NetEdit.defaultNode(containerType);
        NetNode wrapped = new NetNode(box.id(), box.type(), box.params(), box.bind(), box.style(), List.of(inner));
        var path = new ArrayList<>(selection);
        path.add(0);
        apply(NetEdit.replace(root, selection, wrapped), path);
    }

    // ---- properties -----------------------------------------------------------------------------------------

    public void setId(String id) {
        apply(NetEdit.replace(root, selection, NetEdit.setId(selected(), id)), selection);
    }

    public void setParam(String key, Object value) {
        NetNode n = selected();
        if (java.util.Objects.equals(n.params().get(key), value) && !n.bind().containsKey(key)) return;
        NetNode next = NetEdit.setParam(n, key, value);
        if (value != null && n.bind().containsKey(key)) next = NetEdit.setBind(NetEdit.setParam(n, key, value), key, null);
        apply(NetEdit.replace(root, selection, next), selection);
    }

    public void setBind(String key, String expr) {
        NetNode n = selected();
        if (java.util.Objects.equals(n.bind().get(key), expr)) return;
        apply(NetEdit.replace(root, selection, NetEdit.setBind(n, key, expr)), selection);
    }

    public void setStyle(String key, Object value) {
        NetNode n = selected();
        if (java.util.Objects.equals(n.style().get(key), value)) return;
        apply(NetEdit.replace(root, selection, NetEdit.setStyle(n, key, value)), selection);
    }

    /** Replaces the whole document (for example by a template) as one undoable step. */
    public void load(NetNode next) {
        apply(next, List.of());
    }

    /** The first problem of the document, or {@code null}: the separate check step. */
    public String problem() {
        return NetCodec.problem(root);
    }

    /** All nodes in outline order with their paths; the window builds its tree from this. */
    public List<List<Integer>> paths() {
        var out = new ArrayList<List<Integer>>();
        collect(root, List.of(), out);
        return out;
    }

    private static void collect(NetNode n, List<Integer> path, List<List<Integer>> out) {
        out.add(path);
        for (int i = 0; i < n.children().size(); i++) {
            var next = new ArrayList<>(path);
            next.add(i);
            collect(n.children().get(i), next, out);
        }
    }
}
