package com.vjstb.ledscheme.net;

import com.vjstb.ledscheme.theme.schema.ThemeContract;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.vjstb.ledscheme.i18n.UiText;
import java.io.IOException;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Reads and checks the {@code net} part of a theme. Only types and fields listed here exist; anything else (code, HTML,
 * paths, URLs) is rejected, so a network stays data. Limits keep a hostile file from building a huge window.
 */
public final class NetCodec {
    public static final int MAX_DEPTH = 12, MAX_NODES = 1000;
    private static final ObjectMapper JSON = new ObjectMapper();
    private static final Pattern ID = Pattern.compile("[a-z][a-z0-9_-]{0,31}");
    private static final Pattern COLOR = Pattern.compile("#[0-9a-fA-F]{6}|\\$(background|surface|text|accent|raise|line|mute|soft|ok|warn|danger)");
    static final Set<String> FIELDS = Set.of("id", "type", "params", "bind", "style", "children");

    private enum K { INT, TEXT, ENUM, COMMAND, EXPR, BOOL, REF, PARAM, ICON }

    private record P(K kind, int min, int max, List<String> values) {
        static P integer(int min, int max) { return new P(K.INT, min, max, List.of()); }
        static P text() { return new P(K.TEXT, 0, 200, List.of()); }
        static P bool() { return new P(K.BOOL, 0, 0, List.of()); }
        static P of(String... values) { return new P(K.ENUM, 0, 0, List.of(values)); }
        static P command() { return new P(K.COMMAND, 0, 0, List.of()); }
        static P expr() { return new P(K.EXPR, 0, 0, List.of()); }
        static P ref() { return new P(K.REF, 0, 0, List.of()); }
        static P param() { return new P(K.PARAM, 0, 0, List.of()); }
        static P icon() { return new P(K.ICON, 0, 0, List.of()); }
    }

    /** {@code maxChildren < 0}: any number; otherwise the exact number of children. */
    private record Spec(boolean container, int maxChildren, Map<String, P> params) {}

    private static final Map<String, P> COMMON = Map.of(
            "grow", P.integer(0, 10), "fixed", P.integer(1, 4000), "visibleWhen", P.expr(),
            "activeWhen", P.expr(), "select", P.expr(), "title", P.text());
    private static final Map<String, Spec> TYPES = createTypes();
    private static Map<String, Spec> createTypes() {
        var registry = new LinkedHashMap<String, Spec>();
        Map<String, P> linear = Map.of("gap", P.integer(0, 64), "padding", P.integer(0, 64),
                "align", P.of("start", "center", "end", "fill"));
        registry.put("row", new Spec(true, -1, linear));
        registry.put("column", new Spec(true, -1, linear));
        registry.put("stack", new Spec(true, -1, Map.of("show", P.expr())));
        registry.put("split", new Spec(true, 2, Map.of("axis", P.of("horizontal", "vertical"), "ratio", P.integer(5, 95))));
        registry.put("tabs", new Spec(true, -1, Map.of("placement", P.of("top", "left", "bottom", "right"))));
        registry.put("scroll", new Spec(true, 1, Map.of()));
        registry.put("card", new Spec(true, 1, Map.of("heading", P.text(), "padding", P.integer(0, 64))));
        registry.put("repeat", new Spec(true, 1, Map.of("over", P.ref(), "axis", P.of("row", "column"), "gap", P.integer(0, 64))));
        registry.put("text", new Spec(false, 0, Map.of("text", P.text())));
        registry.put("button", new Spec(false, 0, Map.ofEntries(Map.entry("label", P.text()), Map.entry("command", P.command()),
                Map.entry("toggle", P.bool()), Map.entry("selected", P.expr()), Map.entry("enabled", P.expr()),
                Map.entry("tip", P.text()), Map.entry("target", P.expr()), Map.entry("run", P.expr()),
                Map.entry("select", P.expr()),
                // any name of the bundled icon set (kebab case); a name without a file draws no icon
                Map.entry("icon", P.icon()),
                Map.entry("menu", P.of("undo.history", "quick.unpin")))));
        // values of the model: read and write go through the parameter catalog, the same commands the panels use
        Map<String, P> source = Map.of("param", P.param(), "of", P.expr());
        registry.put("value", new Spec(false, 0, Map.of("param", P.param(), "of", P.expr(), "text", P.text())));
        registry.put("field", new Spec(false, 0, source));
        registry.put("slider", new Spec(false, 0, source));
        registry.put("toggle", new Spec(false, 0, Map.of("param", P.param(), "of", P.expr(), "label", P.text())));
        registry.put("dropdown", new Spec(false, 0, source));
        registry.put("bar", new Spec(false, 0, Map.of("param", P.param(), "of", P.expr(), "min", P.integer(-100000, 100000),
                "max", P.integer(-100000, 100000))));
        // a lamp lights from an expression, or from a catalog value (true, or a number above zero)
        registry.put("led", new Spec(false, 0, Map.of("on", P.expr(), "tone", P.of("ok", "warn", "bad", "accent"),
                "param", P.param(), "of", P.expr(), "glow", P.bool())));
        // a native engine of the application (a canvas that draws and edits the model) placed as an element with ports:
        // the options below are its inputs (what to show and how), the shared selection of the model is its output
        registry.put("engine", new Spec(false, 0, Map.ofEntries(Map.entry("ref", P.of("scene", "schema", "network", "viewer3d", "maskCanvas", "frontView")),
                Map.entry("view", P.of("overview", "power", "signal")), Map.entry("compact", P.bool()),
                Map.entry("rigging", P.bool()), Map.entry("surfaces", P.bool()), Map.entry("chains", P.bool()),
                Map.entry("viewOnly", P.bool()), Map.entry("fit", P.bool()), Map.entry("screens", P.expr()))));
        // miniature of a screen's cabinet grid (hidden cabinets left empty)
        registry.put("screenThumb", new Spec(false, 0, Map.of("of", P.expr())));
        registry.put("spacer", new Spec(false, 0, Map.of()));
        registry.put("divider", new Spec(false, 0, Map.of()));
        // a panel of the application; "extra" is another instance of a stage that supports it (Power, Signal), and "pin"
        // ties a panel to one screen (a screen id expression) instead of the selected one: the ports of a native engine
        registry.put("slot", new Spec(false, 0, Map.of("ref", P.ref(), "instance", P.of("main", "extra"), "pin", P.expr())));
        return java.util.Collections.unmodifiableMap(registry);
    }
    /** Collections a {@code repeat} may iterate over; the host provides them. */
    public static final Set<String> COLLECTIONS = Set.of("ui.stages", "scene.screens", "app.quick");
    public static final Set<String> SLOTS = Set.of("topbar", "status");
    public static final Set<String> STYLE_KEYS = Set.of("bg", "fg", "border", "radius", "fontSize", "bold",
            "hoverBg", "pressedBg", "selectedBg", "selectedFg", "upper", "tracking", "font", "flat", "left", "activeBg", "activeBorder");

    private NetCodec() {}

    public static Set<String> types() { return TYPES.keySet(); }

    public static NetNode parse(JsonNode root) throws IOException {
        check(root, "net", 1, new int[1], new HashSet<>());
        try {
            return JSON.treeToValue(root, NetNode.class);
        } catch (com.fasterxml.jackson.core.JsonProcessingException e) {
            throw fail("net", e.getOriginalMessage());
        }
    }

    /** The first problem of a network (with its path) in the user's language, or {@code null} when it is valid. */
    public static String problem(NetNode root) {
        try {
            parse(toJson(root));
            return null;
        } catch (IOException e) {
            return e.getMessage();
        }
    }

    /** Is the type a container (can have children)? */
    public static boolean container(String type) {
        Spec spec = TYPES.get(type);
        return spec != null && spec.container;
    }

    /** Exact number of children a type needs, or -1 for any number. */
    public static int capacity(String type) {
        Spec spec = TYPES.get(type);
        return spec == null ? 0 : spec.maxChildren;
    }

    public static JsonNode toJson(NetNode node) {
        return JSON.valueToTree(node);
    }

    private static void check(JsonNode n, String path, int depth, int[] count, Set<String> ids) throws IOException {
        if (n == null || !n.isObject()) throw fail(path, "node must be an object");
        if (depth > MAX_DEPTH) throw fail(path, "nesting deeper than " + MAX_DEPTH);
        if (++count[0] > MAX_NODES) throw fail(path, "more than " + MAX_NODES + " nodes");
        for (var it = n.fieldNames(); it.hasNext(); ) {
            String f = it.next();
            if (!FIELDS.contains(f)) throw fail(path, "unknown field " + f);
        }
        String type = n.path("type").asText("");
        Spec spec = TYPES.get(type);
        if (spec == null) throw fail(path, "unknown type '" + type + "'");
        if (n.has("id")) {
            String id = n.get("id").asText("");
            if (!ID.matcher(id).matches() || !ids.add(id)) throw fail(path, "bad or repeated id '" + id + "'");
        }
        Map<String, P> allowed = new LinkedHashMap<>(COMMON);
        allowed.putAll(spec.params());
        if (n.has("params")) {
            if (!n.get("params").isObject()) throw fail(path, "params must be an object");
            for (var it = n.get("params").fields(); it.hasNext(); ) {
                var e = it.next();
                P p = allowed.get(e.getKey());
                if (p == null) throw fail(path, "parameter '" + e.getKey() + "' is not allowed on " + type);
                value(p, e.getValue(), path + ".params." + e.getKey());
            }
        }
        if (n.has("bind")) {
            if (!n.get("bind").isObject()) throw fail(path, "bind must be an object");
            for (var it = n.get("bind").fields(); it.hasNext(); ) {
                var e = it.next();
                P p = allowed.get(e.getKey());
                if (p == null || p.kind == K.REF || p.kind == K.PARAM || p.kind == K.ICON) throw fail(path, "parameter '" + e.getKey() + "' cannot be bound");
                if (!e.getValue().isTextual()) throw fail(path, "binding must be text");
                try {
                    NetExpr.parse(e.getValue().textValue());
                } catch (IllegalArgumentException ex) {
                    throw fail(path + ".bind." + e.getKey(), "bad expression");
                }
            }
        }
        if (n.has("style")) {
            if (!n.get("style").isObject()) throw fail(path, "style must be an object");
            for (var it = n.get("style").fields(); it.hasNext(); ) {
                var e = it.next();
                if (!STYLE_KEYS.contains(e.getKey())) throw fail(path, "unknown style " + e.getKey());
                style(e.getKey(), e.getValue(), path);
            }
        }
        JsonNode kids = n.path("children");
        if (n.has("children") && !kids.isArray()) throw fail(path, "children must be a list");
        int size = kids.size();
        if (!spec.container && size > 0) throw fail(path, type + " cannot have children");
        if (spec.maxChildren >= 0 && size != spec.maxChildren)
            throw fail(path, type + " needs exactly " + spec.maxChildren + " child(ren)");
        if (type.equals("slot") && !validSlot(n.path("params").path("ref").asText("")))
            throw fail(path, "slot needs a known ref");
        if (type.equals("repeat") && !COLLECTIONS.contains(n.path("params").path("over").asText("")))
            throw fail(path, "repeat needs a known collection");
        if (Set.of("value", "field", "slider", "toggle", "dropdown", "bar").contains(type) && !n.path("params").has("param"))
            throw fail(path, type + " needs a param");
        if (type.equals("led") && !n.path("params").has("on") && !n.path("bind").has("on") && !n.path("params").has("param"))
            throw fail(path, "led needs an 'on' expression or a param");
        if (type.equals("engine") && !n.path("params").has("ref"))
            throw fail(path, "engine needs a ref");
        if (type.equals("screenThumb") && !n.path("params").has("of") && !n.path("bind").has("of"))
            throw fail(path, "screenThumb needs 'of' (the screen id)");
        if (type.equals("button") && java.util.stream.Stream.of("label", "command", "target", "run", "select", "icon")
                .noneMatch(k -> n.path("params").has(k) || n.path("bind").has(k)))
            throw fail(path, "button needs a label or a command");
        for (int i = 0; i < size; i++) check(kids.get(i), path + ".children[" + i + "]", depth + 1, count, ids);
    }

    static boolean validSlot(String ref) {
        return SLOTS.contains(ref) || ref.startsWith("stage:")
                && ThemeContract.supportsStage(ref.substring(6));
    }

    private static void value(P p, JsonNode v, String path) throws IOException {
        boolean ok = switch (p.kind) {
            case INT -> v.isIntegralNumber() && v.canConvertToInt() && v.intValue() >= p.min && v.intValue() <= p.max;
            case BOOL -> v.isBoolean();
            case ENUM -> v.isTextual() && p.values.contains(v.textValue());
            case TEXT -> plain(v, p.max);
            case COMMAND -> v.isTextual() && ThemeContract.validCommand(v.textValue());
            case EXPR -> exprOk(v);
            case REF -> v.isTextual() && v.textValue().length() <= 64;
            case PARAM -> v.isTextual() && v.textValue().matches("[a-z][a-z0-9_.-]{0,63}");
            case ICON -> v.isTextual() && v.textValue().matches("[a-z0-9][a-z0-9-]{0,60}");
        };
        if (!ok) throw fail(path, "bad value");
    }

    private static boolean exprOk(JsonNode v) {
        if (!v.isTextual()) return false;
        try {
            NetExpr.parse(v.textValue());
            return true;
        } catch (IllegalArgumentException e) {
            return false;
        }
    }

    private static boolean plain(JsonNode v, int max) {
        if (!v.isTextual()) return false;
        String s = v.textValue();
        return s.length() <= max && s.indexOf('<') < 0
                && s.codePoints().noneMatch(c -> Character.isISOControl(c) || Character.getType(c) == Character.FORMAT);
    }

    private static void style(String key, JsonNode v, String path) throws IOException {
        boolean ok = switch (key) {
            case "bg", "fg", "border", "activeBg", "activeBorder", "hoverBg", "pressedBg", "selectedBg", "selectedFg" -> v.isTextual() && COLOR.matcher(v.textValue()).matches();
            case "radius" -> v.isIntegralNumber() && v.intValue() >= 0 && v.intValue() <= 32;
            case "fontSize" -> v.isIntegralNumber() && v.intValue() >= 8 && v.intValue() <= 32;
            case "font" -> v.isTextual() && Set.of("default", "rubik", "fira").contains(v.textValue()); // bundled fonts
            case "tracking" -> v.isIntegralNumber() && v.intValue() >= 0 && v.intValue() <= 30; // letter spacing, 1/100 em
            default -> v.isBoolean();
        };
        if (!ok) throw fail(path + ".style." + key, "bad value");
    }

    private static IOException fail(String path, String reason) {
        return new IOException(UiText.get("themeValidation", "net", path + ": " + reason));
    }

    /** Machine-readable description of what a network may contain: types, parameters, slots, style keys, limits. */
    public static com.fasterxml.jackson.databind.node.ObjectNode describe() {
        var out = JSON.createObjectNode();
        out.put("limits", "depth<=" + MAX_DEPTH + ", nodes<=" + MAX_NODES);
        var types = out.putObject("types");
        for (var e : TYPES.entrySet()) {
            var t = types.putObject(e.getKey());
            t.put("container", e.getValue().container);
            t.put("children", e.getValue().maxChildren < 0 ? "any" : String.valueOf(e.getValue().maxChildren));
            var params = t.putObject("params");
            var all = new LinkedHashMap<>(COMMON);
            all.putAll(e.getValue().params);
            for (var p : all.entrySet()) {
                var d = params.putObject(p.getKey());
                d.put("kind", p.getValue().kind.name().toLowerCase());
                if (p.getValue().kind == K.INT) d.put("min", p.getValue().min).put("max", p.getValue().max);
                if (p.getValue().kind == K.ENUM) p.getValue().values.forEach(d.putArray("values")::add);
                d.put("bindable", p.getValue().kind != K.REF && p.getValue().kind != K.PARAM && p.getValue().kind != K.ICON);
            }
        }
        SLOTS.forEach(out.putArray("slots")::add);
        ThemeContract.stages().forEach(s -> out.withArray("slots").add("stage:" + s));
        out.withArray("slots").add("stage:libraries");
        COLLECTIONS.forEach(out.putArray("collections")::add);
        STYLE_KEYS.stream().sorted().forEach(out.putArray("style")::add);
        out.put("expressions", "path, 'text', number, true/false, !x, a==b, a!=b; paths: ui.stage, item.id, item.title; "
                + "text params may contain {path} placeholders");
        return out;
    }

    /** All node ids in document order; used by editors and tests. */
    public static List<String> ids(NetNode root) {
        var out = new ArrayList<String>();
        collect(root, out);
        return out;
    }

    private static void collect(NetNode n, List<String> out) {
        if (n.id() != null) out.add(n.id());
        n.children().forEach(c -> collect(c, out));
    }
}
