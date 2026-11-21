package com.vjstb.ledscheme.ui;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.vjstb.ledscheme.api.ApiException;
import com.vjstb.ledscheme.net.NetCodec;
import com.vjstb.ledscheme.net.NetEdit;
import com.vjstb.ledscheme.net.NetEditor;
import com.vjstb.ledscheme.net.NetNode;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.Map;

/**
 * The designer's editing session for an interface network, behind the external API (and so behind the browser
 * designer). Editing is free: an edit that leaves the network invalid is kept, {@code problem} says what is wrong, and
 * the draft theme only follows the editor while the network is valid, so the draft never holds a broken theme.
 * A thin layer over {@link NetEditor}: every operation the browser page offers is one of its methods.
 */
final class ThemeStudioNet {
    private static NetEditor editor;

    private ThemeStudioNet() {}

    /** A new attachment or a new draft starts without the previous session's network. */
    static void reset() {
        editor = null;
    }

    private static NetEditor require() {
        if (editor == null) throw new ApiException(409, "no_net", "Сеть не начата. Вызовите theme.net.start");
        return editor;
    }

    // ---- session --------------------------------------------------------------------------------------------

    /** Starts (or restarts) the session from the draft's network, a template, or a blank column. */
    static ObjectNode start(String template) {
        if (ThemeStudioApi.currentDraft() == null) ThemeStudioApi.startDraft(com.vjstb.ledscheme.theme.BuiltInThemes.NEW, null);
        JsonNode existing = ThemeStudioApi.currentDraft().path("net");
        try {
            NetNode root;
            if ("classic".equals(template)) root = template("/net/classic.net.json");
            else if ("pult".equals(template)) root = template("/net/pult.net.json");
            else if ("objects".equals(template)) root = template("/net/objects.net.json");
            else if ("blank".equals(template)) root = new NetNode("window", "column", Map.of(), null, null, List.of());
            else if (template == null && existing.isObject()) root = NetCodec.parse(existing);
            else if (template == null) root = template("/net/classic.net.json");
            else throw ApiException.badRequest("template: classic | pult | objects | blank");
            editor = new NetEditor(root);
        } catch (IOException e) {
            throw ApiException.badRequest("Сеть темы некорректна: " + e.getMessage());
        }
        if (template != null && !"blank".equals(template)) ThemeStudioApi.adoptAllStages();
        if ("objects".equals(template)) {
            ThemeStudioApi.adoptColors(Map.of("background", "#16171B", "surface", "#202228", "text", "#E9EAEE", "accent", "#FF6B9A"));
        }
        if ("pult".equals(template)) {
            ThemeStudioApi.adoptColors(Map.of("background", "#14161A", "surface", "#1C1F24", "text", "#D9DDE3", "accent", "#7ED957"));
        }
        sync();
        return summary();
    }

    private static NetNode template(String resource) throws IOException {
        try (InputStream in = ThemeStudioNet.class.getResourceAsStream(resource)) {
            if (in == null) throw new IOException("Нет шаблона " + resource);
            return NetCodec.parse(ThemeDraft.JSON.readTree(in));
        }
    }

    static ObjectNode get() {
        require();
        return summary();
    }

    // ---- edits ----------------------------------------------------------------------------------------------

    static ObjectNode edit(JsonNode p) {
        NetEditor e = require();
        String action = p.path("action").asText("");
        switch (action) {
            case "select" -> e.select(path(p.path("path")));
            case "add" -> {
                if (p.has("parent")) e.select(path(p.path("parent")));
                String type = p.path("type").asText("");
                if (!NetCodec.types().contains(type)) throw ApiException.badRequest("type: " + NetCodec.types());
                if (e.add(type).isEmpty()) throw new ApiException(409, "cannot_add", "Сюда нельзя добавить узел этого типа");
            }
            case "remove" -> {
                if (p.has("path")) e.select(path(p.path("path")));
                e.remove();
            }
            case "duplicate" -> {
                if (p.has("path")) e.select(path(p.path("path")));
                e.duplicate();
            }
            case "move" -> {
                if (p.has("path")) e.select(path(p.path("path")));
                e.move(p.path("delta").asInt(0));
            }
            case "moveTo" -> {
                if (!e.moveTo(path(p.path("path")), path(p.path("parent")), p.path("index").asInt(0)))
                    throw ApiException.badRequest("Сюда узел перенести нельзя");
            }
            case "wrap" -> {
                if (p.has("path")) e.select(path(p.path("path")));
                e.wrap(p.path("type").asText("card"));
            }
            case "set" -> set(e, p);
            case "undo" -> e.undo();
            case "redo" -> e.redo();
            case "load" -> {
                try {
                    e.load(NetCodec.parse(p.path("node")));
                } catch (IOException ex) {
                    throw ApiException.badRequest("node: " + ex.getMessage());
                }
            }
            default -> throw ApiException.badRequest("action: select | add | remove | duplicate | move | moveTo | wrap | set | undo | redo | load");
        }
        sync();
        return summary();
    }

    private static void set(NetEditor e, JsonNode p) {
        if (p.has("path")) e.select(path(p.path("path")));
        String kind = p.path("kind").asText(""), name = p.path("name").asText("");
        JsonNode value = p.path("value");
        boolean unset = value.isMissingNode() || value.isNull();
        switch (kind) {
            case "id" -> e.setId(unset ? null : value.asText());
            case "param" -> e.setParam(name, unset ? null : plain(value));
            case "bind" -> e.setBind(name, unset ? null : value.asText());
            case "style" -> e.setStyle(name, unset ? null : plain(value));
            default -> throw ApiException.badRequest("kind: id | param | bind | style");
        }
    }

    private static Object plain(JsonNode v) {
        if (v.isBoolean()) return v.booleanValue();
        if (v.isIntegralNumber()) return v.intValue();
        if (v.isNumber()) return v.doubleValue();
        if (v.isTextual()) return v.textValue();
        throw ApiException.badRequest("value: строка, число или true/false");
    }

    private static List<Integer> path(JsonNode n) {
        if (!n.isArray()) throw ApiException.badRequest("path: массив индексов от корня, [] — корень");
        var out = new ArrayList<Integer>();
        for (JsonNode i : n) {
            if (!i.isInt() || i.intValue() < 0) throw ApiException.badRequest("path: неотрицательные целые");
            out.add(i.intValue());
        }
        return out;
    }

    // ---- draft and picture ----------------------------------------------------------------------------------

    /** The draft follows the editor only while the network is valid. */
    private static boolean sync() {
        if (editor.problem() != null) return false;
        ThemeStudioApi.adoptNet(NetCodec.toJson(editor.root()));
        return true;
    }

    static ObjectNode summary() {
        NetEditor e = require();
        ObjectNode out = ThemeDraft.JSON.createObjectNode();
        out.set("root", NetCodec.toJson(e.root()));
        ArrayNode sel = out.putArray("selection");
        e.selection().forEach(sel::add);
        String problem = e.problem();
        if (problem == null) out.putNull("problem"); else out.put("problem", problem);
        out.put("canUndo", e.canUndo()).put("canRedo", e.canRedo()).put("dirty", e.dirty());
        out.put("draftFollows", problem == null);
        return out;
    }

    /**
     * The designer's check of the network. {@code check} is quick (what the network reaches, structure, contrast);
     * {@code run} clicks through it on a scratch project and measures it, and takes seconds.
     */
    static ObjectNode verify(String part) {
        NetEditor e = require();
        Map<String, String> palette = palette();
        boolean english = "en".equals(com.vjstb.ledscheme.i18n.UiText.locale().getLanguage());
        ObjectNode out = ThemeVerify.check(e.root(), palette, english);
        if (!"run".equals(part)) return out;
        try {
            NetNode classic = template("/net/classic.net.json");
            ArrayNode list = out.putArray("scenarios");
            for (var r : NetScenarioRunner.run(e.root(), classic, palette)) {
                list.addObject().put("group", r.group()).put("name", r.name()).put("status", r.status())
                        .put("detail", r.detail()).put("ms", r.ms());
            }
            out.set("perf", ThemeVerify.perf(e.root()));
        } catch (Exception ex) {
            throw new ApiException(500, "verify_failed", "Не удалось выполнить проверку: " + ex);
        }
        return out;
    }

    private static Map<String, String> palette() {
        Map<String, String> palette = new java.util.HashMap<>();
        JsonNode colors = ThemeStudioApi.currentDraft() == null ? null : ThemeStudioApi.currentDraft().path("colors");
        if (colors != null) colors.fields().forEachRemaining(f -> palette.put(f.getKey(), f.getValue().asText()));
        return palette;
    }

    /** Picture of the network drawn with sample data, and where every node is in it. */
    static ObjectNode preview(int width, int height, String stage) {
        if (stage == null) stage = "setup";
        if (!stage.matches("setup|power|signal|masks|scene3d|output|libraries")) throw ApiException.badRequest("stage: setup | power | signal | masks | scene3d | output | libraries");
        NetEditor e = require();
        Map<String, String> palette = new java.util.HashMap<>();
        JsonNode colors = ThemeStudioApi.currentDraft() == null ? null : ThemeStudioApi.currentDraft().path("colors");
        if (colors != null) colors.fields().forEachRemaining(f -> palette.put(f.getKey(), f.getValue().asText()));
        try {
            var result = NetDesignPreview.render(e.root(), palette, width, height, stage);
            ObjectNode out = ThemeDraft.JSON.createObjectNode();
            var bytes = new java.io.ByteArrayOutputStream();
            javax.imageio.ImageIO.write(result.image(), "png", bytes);
            out.put("mimeType", "image/png").put("width", width).put("height", height);
            out.put("data", Base64.getEncoder().encodeToString(bytes.toByteArray()));
            ArrayNode boxes = out.putArray("boxes");
            for (var b : result.boxes()) {
                ObjectNode box = boxes.addObject();
                ArrayNode path = box.putArray("path");
                b.path().forEach(path::add);
                box.put("x", b.x()).put("y", b.y()).put("w", b.w()).put("h", b.h());
                NetNode n = NetEdit.get(e.root(), b.path());
                box.put("type", n.type());
                if (n.id() != null) box.put("id", n.id());
            }
            return out;
        } catch (Exception ex) {
            throw new ApiException(500, "preview_failed", "Не удалось нарисовать сеть: " + ex.getMessage());
        }
    }
}
