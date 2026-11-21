package com.vjstb.ledscheme.theme;

import com.fasterxml.jackson.core.JsonParser;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.HashSet;
import java.util.Set;

public final class ThemeStore {
    public static final int MAX_BYTES = 65536;
    private static final ObjectMapper JSON = new ObjectMapper()
            .enable(JsonParser.Feature.STRICT_DUPLICATE_DETECTION)
            .enable(DeserializationFeature.FAIL_ON_TRAILING_TOKENS);
    private static final Set<String> COLORS = Set.of("background", "surface", "text", "accent");
    public static final Set<String> ACTIONS = Set.of("settings", "guide", "about", "hotkeys", "vtiming", "planner");
    private ThemeStore() {}

    public static VisualTheme parse(String json) throws IOException {
        require(json != null && json.length() <= MAX_BYTES && json.getBytes(StandardCharsets.UTF_8).length <= MAX_BYTES, "size");
        JsonNode root = JSON.readTree(json);
        var required = new HashSet<>(Set.of("version", "name", "colors", "windows"));
        if (root != null && root.has("density")) {
            required.add("density");
            require(Set.of("compact","normal","spacious").contains(root.path("density").asText("")),"property","density");
        }
        if (root != null && root.has("workflow")) {
            required.add("workflow");
            require(Set.of("selected","full","setup","wiring","masks","preview","content","output")
                    .contains(root.path("workflow").asText("")), "property", "workflow");
        }
        if (root != null && root.has("corners")) {
            required.add("corners");
            require(Set.of("square","soft","round").contains(root.path("corners").asText("")), "corners");
        }
        if (root != null && root.has("shell")) {
            required.add("shell");
            require(Set.of("classic","guide","workspaces","net").contains(root.path("shell").asText("")), "shell");
        }
        if (root != null && root.has("panelOptions")) {
            required.add("panelOptions");
            panelOptions(root.get("panelOptions"));
        }
        if (root != null && root.has("navigation")) {
            required.add("navigation");
            navigation(root.get("navigation"));
        }
        if (root != null && root.has("controls")) {
            required.add("controls");
            controls(root.get("controls"));
        }
        if (root != null && root.has("workspace")) {
            required.add("workspace");
            workspace(root.get("workspace"));
        }
        if (root != null && root.has("elements")) {
            required.add("elements");
            elements(root.get("elements"));
        }
        if (root != null && root.has("backdrop")) {
            required.add("backdrop");
            require(Set.of("flat","grid","light").contains(root.path("backdrop").asText("")), "property", "backdrop");
        }
        if (root != null && root.has("cabinetMenu")) {
            required.add("cabinetMenu");
            JsonNode menu = root.path("cabinetMenu");
            var seen = new HashSet<String>();
            require(menu.isArray(), "property", "cabinetMenu");
            for (var item : menu) {
                String id = item.asText("");
                boolean known = Set.of("visibility", "add", "shape", "rotation", "type").contains(id)
                        || commandId(id);
                require(item.isTextual() && known && seen.add(id), "property", "cabinetMenu");
            }
        }
        if (root != null && root.has("instruments")) {
            required.add("instruments");
            var list = root.path("instruments");
            require(list.isArray() && list.size() <= 64, "property", "instruments");
            var ids = new HashSet<String>();
            for (var item : list) {
                require(item != null && item.isObject(), "property", "instruments");
                var names = new HashSet<String>();
                item.fieldNames().forEachRemaining(names::add);
                require(names.containsAll(Set.of("id","kind","stage"))
                        && Set.of("id","kind","stage","binding","param","context").containsAll(names), "property", "instruments");
                String kind = item.path("kind").asText(""), id = item.path("id").asText("");
                String stage = item.path("stage").asText("");
                String binding = item.path("binding").asText(null), param = item.path("param").asText(null);
                String context = item.path("context").asText(null);
                boolean old = param == null;
                require(id.matches("[a-z][a-z0-9_-]{0,31}") && ids.add(id)
                        && (BuiltInThemes.STAGES.contains(stage) || "libraries".equals(stage))
                        && VisualTheme.Instrument.KINDS.contains(kind)
                        && (binding != null || param != null)
                        // An old binding keeps its fixed, kind-specific list; with a parameter it is only an alias.
                        && (binding == null || (VisualTheme.Instrument.choices(kind).contains(binding)
                                && (param == null || param.equals(VisualTheme.Instrument.LEGACY.get(binding)))))
                        && (param == null || param.matches("[a-z][a-z0-9_.-]{0,63}"))
                        && (!old || !Set.of("toggle","list").contains(kind))
                        && (context == null || context.equals(VisualTheme.Instrument.SELECTION)
                                || context.matches("(screen|scene):[A-Za-z0-9_-]{1,64}")), "property", "instruments");
            }
        }
        if (root != null && root.has("net")) {
            required.add("net");
            com.vjstb.ledscheme.net.NetCodec.parse(root.get("net"));
        }
        if (root != null && root.has("inspectors")) {
            required.add("inspectors");
            var layers = root.get("inspectors");
            var freeModes = new HashSet<>(VisualTheme.InspectorLayer.MODES);
            var ids = new HashSet<String>();
            require(layers.isArray(), "property", "inspectors");
            for (var layer : layers) {
                fields(layer, Set.of("id", "mode"), "inspectors");
                String id = layer.path("id").asText("");
                require(id.matches("[a-z][a-z0-9_-]{0,31}") && ids.add(id)
                        && freeModes.remove(layer.path("mode").asText("")), "property", "inspectors");
            }
        }
        if (root != null && root.has("stages")) {
            required.add("stages");
            var remaining = new HashSet<>(BuiltInThemes.STAGES);
            require(root.get("stages").isArray(),"stage");
            for (var stage : root.get("stages")) require(remaining.remove(stage.asText("")),"stage");
        }
        fields(root, required, "theme");
        require(root.get("version").isIntegralNumber() && root.get("version").canConvertToInt()
                && root.get("version").intValue() == 1, "version");
        text(root.get("name"), "name");
        var colors = root.get("colors");
        fields(colors, COLORS, "colors");
        for (String key : COLORS) require(colors.get(key).isTextual()
                && colors.get(key).textValue().matches("#[0-9a-fA-F]{6}"), "color", key);
        var windows = root.get("windows");
        require(windows.isArray() && windows.size() <= 8, "windows");
        var ids = new HashSet<String>();
        for (var window : windows) {
            var keys = new HashSet<>(Set.of("id","title","buttons"));
            if (window.has("floating")) {
                keys.add("floating");
                var pos = window.get("floating");
                fields(pos, Set.of("x","y"), "floating");
                for (var v : pos) require(v.isIntegralNumber() && v.canConvertToInt() && Math.abs(v.asLong()) <= 100000, "property", "floating");
            }
            if (window.has("columns")) {
                keys.add("columns");
                var columns = window.get("columns");
                require(columns.isIntegralNumber() && columns.canConvertToInt() && columns.intValue() >= 1
                        && columns.intValue() <= 4, "columns");
            }
            fields(window, keys, "window");
            String id = text(window.get("id"), "window.id");
            require(id.matches("[a-z][a-z0-9_-]{0,31}") && ids.add(id), "windowId");
            label(window.get("title"), id);
            var buttons = window.get("buttons");
            require(buttons.isArray() && (!buttons.isEmpty() || window.has("floating")) && buttons.size() <= 64, "buttons", id);
            for (var button : buttons) {
                fields(button, button.has("style") ? Set.of("action","label","style") : Set.of("action","label"), id);
                if (button.has("style")) require(VisualTheme.BUTTON_STYLES.contains(button.path("style").asText("")),"style");
                require(ACTIONS.contains(button.path("action").asText("")) || commandId(button.path("action").asText("")), "action", id);
                label(button.get("label"), id);
            }
        }
        return JSON.treeToValue(root, VisualTheme.class);
    }

    /** A command a button may run: a palette action or any catalog command id. */
    public static boolean validCommand(String id) {
        return id != null && (ACTIONS.contains(id) || commandId(id));
    }

    private static boolean commandId(String id) {
        return id.startsWith("stage:") && (BuiltInThemes.STAGES.contains(id.substring(6)) || id.equals("stage:libraries"))
                || id.matches("menu:[A-Za-z0-9][A-Za-z0-9_.:/-]{0,199}")
                || id.matches("element:live/[A-Za-z0-9_-]{1,40}/[0-9a-f]{32}")
                || id.matches("app:[A-Za-z0-9_.-]{1,64}")
                || id.matches("popup:live/[A-Za-z0-9_-]{1,40}/[0-9a-f]{32}/[A-Za-z0-9_.-]{1,200}")
                || id.matches("key:live/[A-Za-z0-9_-]{1,40}/[0-9a-f]{32}/[a-zA-Z0-9_.-]{1,80}");
    }

    private static void elements(JsonNode elements) throws IOException {
        require(elements.isObject(), "elements");
        var entries = elements.fields();
        while (entries.hasNext()) {
            var entry = entries.next();
            String id = entry.getKey();
            require(id.matches("[A-Za-z0-9][A-Za-z0-9_.:/-]{0,255}"), "elementId");
            JsonNode node = entry.getValue();
            var keys = new HashSet<>(Set.of("x","y","w","h","hidden"));
            if (node.has("anchor")) {
                keys.add("anchor");
                var anchor = node.get("anchor");
                fields(anchor, Set.of("panel","x","y","w","h"), "anchor");
                String panel = anchor.path("panel").asText("");
                require(!id.equals(panel) && panel.matches("live/[A-Za-z0-9_-]+/[0-9a-f]{32}"), "elementId");
                for (String key : Set.of("x","y","w","h")) {
                    var n = anchor.get(key);
                    require(n.isIntegralNumber() && n.canConvertToInt() && n.asInt() >= 0 && n.asInt() <= 10000, "elementBounds", id);
                }
                require(anchor.get("w").asInt()>0 && anchor.get("h").asInt()>0
                        && anchor.get("x").asInt()+anchor.get("w").asInt()<=10000
                        && anchor.get("y").asInt()+anchor.get("h").asInt()<=10000, "elementBounds", id);
            }
            fields(node, keys, id);
            require(node.get("hidden").isBoolean(), "elementBounds", id);
            for (String key : Set.of("x", "y", "w", "h")) {
                JsonNode n = node.get(key);
                require(n.isIntegralNumber() && n.canConvertToInt() && n.intValue() >= 0
                        && n.intValue() <= VisualTheme.ElementPlacement.SCALE, "elementBounds", id);
            }
            var p = JSON.treeToValue(node, VisualTheme.ElementPlacement.class);
            require(p.w() > 0 && p.h() > 0 && p.x() + p.w() <= VisualTheme.ElementPlacement.SCALE
                    && p.y() + p.h() <= VisualTheme.ElementPlacement.SCALE, "elementBounds", id);
        }
    }

    private static void panelOptions(JsonNode options) throws IOException {
        require(options.isObject(), "panels");
        var entries = options.fields();
        while (entries.hasNext()) {
            var entry = entries.next();
            String id = entry.getKey();
            require(Set.of("tree","inspector","timeline","issues").contains(id), "panels");
            var rule = entry.getValue();
            fields(rule, Set.of("fold","hide","slide","start"), id);
            for (String key : Set.of("fold","hide","slide")) require(rule.get(key).isBoolean(), "panelRule", id);
            String start = rule.get("start").asText("");
            require(start.equals("open") || (Set.of("fold","hide","slide").contains(start)
                    && rule.get(start).booleanValue()), "panelRule", id);
        }
    }

    private static void workspace(JsonNode layout) throws IOException {
        fields(layout, Set.of("regions", "actions"), "workspace");
        JsonNode regions = layout.get("regions");
        fields(regions, Set.of("stages", "workspace", "tools"), "workspace.regions");
        var previous = new java.util.LinkedHashMap<String, VisualTheme.Region>();
        for (String id : java.util.List.of("stages", "workspace", "tools")) {
            var node = regions.get(id);
            fields(node, Set.of("x", "y", "w", "h"), "workspace.regions." + id);
            for (var n : node) {
                require(n.isIntegralNumber() && n.canConvertToInt() && n.intValue() >= 0
                        && n.intValue() <= VisualTheme.Workspace.GRID_SIZE, "gridBounds", id);
            }
            var rect = JSON.treeToValue(node, VisualTheme.Region.class);
            require(rect.w() > 0 && rect.h() > 0 && rect.x() + rect.w() <= VisualTheme.Workspace.GRID_SIZE
                    && rect.y() + rect.h() <= VisualTheme.Workspace.GRID_SIZE, "gridBounds", id);
            for (var entry : previous.entrySet()) {
                require(!rect.overlaps(entry.getValue()), "gridOverlap", id, entry.getKey());
            }
            previous.put(id, rect);
        }
        var actions = layout.get("actions");
        require(actions.isArray(), "gridActions");
        var remaining = new HashSet<>(ACTIONS);
        for (var action : actions) {
            require(action.isTextual() && remaining.remove(action.textValue()), "gridActions");
        }
    }

    private static void navigation(JsonNode nav) throws IOException {
        fields(nav, Set.of("position", "order"), "navigation");
        require(Set.of("top","bottom","left","right").contains(nav.get("position").asText("")), "position");
        var remaining = new HashSet<>(Set.of("setup","power","signal","masks","scene3d","output"));
        var order = nav.get("order");
        require(order.isArray() && order.size() == remaining.size(), "stageCount");
        for (var stage : order) require(remaining.remove(stage.asText("")), "stage");
    }

    private static void controls(JsonNode definitions) throws IOException {
        require(definitions.isObject() && definitions.size() <= 256, "controlCount");
        var entries = definitions.fields();
        while (entries.hasNext()) {
            var entry = entries.next();
            String id = entry.getKey();
            require(id.matches("[A-Za-z0-9][A-Za-z0-9_.:/-]{0,199}"), "controlId");
            var value = entry.getValue();
            var allowed = Set.of("label","description","style","order");
            require(value.isObject() && !value.isEmpty(), "control", id);
            var keys = value.fieldNames();
            while (keys.hasNext()) require(allowed.contains(keys.next()), "property", id);
            if (value.has("label")) label(value.get("label"), id);
            if (value.has("description")) label(value.get("description"), id);
            if (value.has("style")) require(VisualTheme.BUTTON_STYLES.contains(value.get("style").asText("")), "style");
            if (value.has("order")) {
                var order = value.get("order");
                require(order.isIntegralNumber() && order.canConvertToInt() && order.intValue() >= 0 && order.intValue() <= 999,
                        "order");
            }
        }
    }

    private static void label(JsonNode node, String path) throws IOException {
        fields(node, Set.of("ru","en"), path);
        text(node.get("ru"), path + ".ru");
        text(node.get("en"), path + ".en");
    }

    private static String text(JsonNode node, String field) throws IOException {
        require(node.isTextual(), "text", field);
        String value = node.textValue();
        require(!value.isBlank() && value.length() <= 80 && value.indexOf('<') < 0
                && value.codePoints().noneMatch(c -> Character.isISOControl(c) || Character.getType(c) == Character.FORMAT),
                "plain", field);
        return value;
    }

    private static void fields(JsonNode node, Set<String> expected, String path) throws IOException {
        require(node != null && node.isObject() && node.size() == expected.size() && expected.stream().allMatch(node::has),
                "fields", path, expected);
    }

    private static void require(boolean condition, String key, Object... args) throws IOException {
        if (!condition) throw new IOException(com.vjstb.ledscheme.i18n.UiText.get("themeValidation", key, args));
    }

    public static VisualTheme current() throws IOException {
        return ThemeLibrary.current();
    }

    public static VisualTheme install(String json) throws IOException {
        return ThemeLibrary.install(json);
    }

    public static void reset() throws IOException {
        ThemeLibrary.select(null);
    }
}
