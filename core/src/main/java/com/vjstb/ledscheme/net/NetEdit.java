package com.vjstb.ledscheme.net;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Immutable edit operations on a network. A node is addressed by the list of child indexes from the root (the root is
 * the empty list). Every operation returns a new root; nothing here checks the format: editing is free, and
 * {@link NetCodec#problem(NetNode)} is the separate "check" step of the designer.
 */
public final class NetEdit {
    private NetEdit() {}

    public static NetNode get(NetNode root, List<Integer> path) {
        NetNode n = root;
        for (int i : path) {
            if (i < 0 || i >= n.children().size()) return null;
            n = n.children().get(i);
        }
        return n;
    }

    /** Path of {@code node} (compared by identity) in the tree, or {@code null} when it is not there. */
    public static List<Integer> pathOf(NetNode root, NetNode node) {
        if (root == node) return List.of();
        for (int i = 0; i < root.children().size(); i++) {
            List<Integer> sub = pathOf(root.children().get(i), node);
            if (sub != null) {
                var path = new ArrayList<Integer>();
                path.add(i);
                path.addAll(sub);
                return path;
            }
        }
        return null;
    }

    /** Replaces the node at {@code path}; the root is replaced by the node itself for the empty path. */
    public static NetNode replace(NetNode root, List<Integer> path, NetNode with) {
        if (path.isEmpty()) return with;
        return withChild(root, path.get(0), replace(root.children().get(path.get(0)), path.subList(1, path.size()), with));
    }

    private static NetNode withChild(NetNode parent, int index, NetNode child) {
        var kids = new ArrayList<>(parent.children());
        kids.set(index, child);
        return new NetNode(parent.id(), parent.type(), parent.params(), parent.bind(), parent.style(), kids);
    }

    public static NetNode insert(NetNode root, List<Integer> parent, int index, NetNode node) {
        NetNode p = get(root, parent);
        var kids = new ArrayList<>(p.children());
        kids.add(Math.max(0, Math.min(index, kids.size())), node);
        return replace(root, parent, new NetNode(p.id(), p.type(), p.params(), p.bind(), p.style(), kids));
    }

    public static NetNode remove(NetNode root, List<Integer> path) {
        if (path.isEmpty()) return root; // the root cannot go
        List<Integer> parent = path.subList(0, path.size() - 1);
        NetNode p = get(root, parent);
        var kids = new ArrayList<>(p.children());
        kids.remove((int) path.get(path.size() - 1));
        return replace(root, parent, new NetNode(p.id(), p.type(), p.params(), p.bind(), p.style(), kids));
    }

    public static NetNode with(NetNode n, Map<String, Object> params, Map<String, String> bind, Map<String, Object> style) {
        return new NetNode(n.id(), n.type(), params, bind, style, n.children());
    }

    public static NetNode setId(NetNode n, String id) {
        return new NetNode(id == null || id.isBlank() ? null : id, n.type(), n.params(), n.bind(), n.style(), n.children());
    }

    public static NetNode setParam(NetNode n, String key, Object value) {
        var m = new LinkedHashMap<>(n.params());
        if (value == null) m.remove(key); else m.put(key, value);
        return with(n, m, n.bind(), n.style());
    }

    /** Binds a parameter to an expression; a bound parameter drops its constant. */
    public static NetNode setBind(NetNode n, String key, String expr) {
        var b = new LinkedHashMap<>(n.bind());
        var p = new LinkedHashMap<>(n.params());
        if (expr == null) b.remove(key);
        else {
            b.put(key, expr);
            p.remove(key);
        }
        return with(n, p, b, n.style());
    }

    public static NetNode setStyle(NetNode n, String key, Object value) {
        var s = new LinkedHashMap<>(n.style());
        if (value == null) s.remove(key); else s.put(key, value);
        return with(n, n.params(), n.bind(), s);
    }

    /** Next ids "name", "name2", … that no node of the network uses. */
    public static String freshId(NetNode root, String base) {
        var used = new ArrayList<>(NetCodec.ids(root));
        if (!used.contains(base)) return base;
        for (int i = 2; ; i++) if (!used.contains(base + i)) return base + i;
    }

    /** A copy with its ids made unique again (a duplicate must not repeat the original's id). */
    public static NetNode freshCopy(NetNode root, NetNode node) {
        var taken = new ArrayList<>(NetCodec.ids(root));
        return rename(node, taken);
    }

    private static NetNode rename(NetNode n, List<String> taken) {
        String id = n.id();
        if (id != null && taken.contains(id)) {
            int i = 2;
            while (taken.contains(id + i)) i++;
            id = id + i;
        }
        if (id != null) taken.add(id);
        var kids = new ArrayList<NetNode>();
        for (NetNode c : n.children()) kids.add(rename(c, taken));
        return new NetNode(id, n.type(), n.params(), n.bind(), n.style(), kids);
    }

    /** Minimal valid node of a type, what the palette adds. */
    public static NetNode defaultNode(String type) {
        return switch (type) {
            case "row", "column", "stack" -> new NetNode(type, Map.of(), List.of());
            case "split" -> new NetNode(type, Map.of("ratio", 50), List.of(spacer(), spacer()));
            case "scroll", "card" -> new NetNode(type, Map.of(), List.of(spacer()));
            case "tabs" -> new NetNode(type, Map.of(), List.of(new NetNode("column", Map.of("title", "1"), List.of())));
            case "repeat" -> new NetNode(type, Map.of("over", "scene.screens"), List.of(new NetNode("text", Map.of("text", "{item.title}"), List.of())));
            case "text" -> new NetNode(type, Map.of("text", "Text"), List.of());
            case "button" -> new NetNode(type, Map.of("label", "Button"), List.of());
            case "value" -> new NetNode(type, Map.of("param", "scene.screens"), List.of());
            case "field", "slider", "dropdown", "bar" -> new NetNode(type, Map.of("param", "screen.x"), List.of());
            case "toggle" -> new NetNode(type, Map.of("param", "profile.snap.center", "label", "Toggle"), List.of());
            case "led" -> new NetNode(null, type, Map.of("on", "true"), Map.of(), Map.of(), List.of());
            case "engine" -> new NetNode(type, Map.of("ref", "scene", "compact", true), List.of());
            case "screenThumb" -> new NetNode(type, Map.of("of", "item.id"), List.of());
            case "slot" -> new NetNode(type, Map.of("ref", "status"), List.of());
            default -> new NetNode(type, Map.of(), List.of());
        };
    }

    private static NetNode spacer() {
        return new NetNode("spacer", Map.of(), List.of());
    }
}
