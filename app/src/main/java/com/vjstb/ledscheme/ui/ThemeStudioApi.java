package com.vjstb.ledscheme.ui;

import com.vjstb.ledscheme.theme.schema.ThemeContract;

import com.vjstb.ledscheme.theme.ThemeCodec;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.vjstb.ledscheme.api.ApiException;
import com.vjstb.ledscheme.service.Modules;
import com.vjstb.ledscheme.settings.SettingsManager;
import com.vjstb.ledscheme.theme.BuiltInThemes;
import com.vjstb.ledscheme.theme.ThemeLibrary;
import com.vjstb.ledscheme.theme.VisualTheme;
import java.io.IOException;
import java.nio.file.Path;
import java.util.*;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * What an agent can do with the theme designer without seeing the screen: list everything a theme may refer to, keep
 * a draft, change it point by point, check it against the running window and look at it. Everything here uses the
 * designer's own catalogs ({@link ThemeRadialCommands}, {@link ThemeElementCatalog}, {@link ThemeWorkflowReview}) and
 * the same draft document ({@link ThemeDraft}), so the API and the interface cannot drift apart.
 *
 * <p>The draft lives in memory of the running application and is never installed by itself. "Applying" opens it in a
 * separate preview window: the main window keeps the installed theme because a theme is read once at start-up
 * (look-and-feel, shell and navigation are built then). Call on the Swing event thread.</p>
 */
final class ThemeStudioApi {
    private static final int UNDO_LIMIT = 50;
    private static MainFrame frame;
    private static SettingsManager settings;

    private static ObjectNode draft, initial;
    private static String source;
    /** The saved theme as it was when the draft started (or was last saved): a save refuses to replace a newer one by surprise. */
    private static com.vjstb.ledscheme.theme.VisualTheme baseline;
    private static int revision;
    private static final Deque<ObjectNode> undo = new ArrayDeque<>();
    private static Process window;
    private static final AtomicBoolean rendering = new AtomicBoolean();

    private ThemeStudioApi() {}

    /** Called once by the application after the main window exists. */
    static void attach(MainFrame main, SettingsManager profile) {
        frame = main;
        settings = profile;
        // a new attachment starts without the previous session's draft (the window and the tests both rely on this)
        ThemeStudioNet.reset();
        draft = null;
        initial = null;
        source = null;
        revision = 0;
        undo.clear();
    }

    // ---- catalog ---------------------------------------------------------------------------------------------

    static final List<String> SECTIONS = List.of("limits", "modules", "stages", "format", "inspectors", "commands",
            "elements", "parameters", "net");

    static ObjectNode catalog(Collection<String> wanted) {
        for (String section : wanted) if (!SECTIONS.contains(section))
            throw ApiException.badRequest("Неизвестный раздел справочника: " + section + ". Допустимы: " + SECTIONS);
        var all = wanted.isEmpty() ? SECTIONS : List.copyOf(wanted);
        ObjectNode out = ThemeDraft.JSON.createObjectNode();
        out.put("windowOpen", frame != null);
        out.put("language", com.vjstb.ledscheme.i18n.UiText.en() ? "en" : "ru");
        out.put("shell", shellOfWindow());
        if (all.contains("limits")) limits(out.putObject("limits"));
        if (all.contains("modules")) {
            var modules = out.putObject("modules");
            modules.put("scene3d", Modules.isEnabled(Modules.SCENE_3D));
            modules.put("contentPreview", Modules.isEnabled(Modules.CONTENT_PREVIEW));
            modules.put("structure", Modules.isEnabled(Modules.STRUCTURE));
        }
        if (all.contains("stages")) stages(out.putArray("stages"));
        if (all.contains("format")) format(out.putObject("format"));
        if (all.contains("inspectors")) inspectors(out.putArray("inspectors"));
        if (all.contains("commands")) commands(out);
        if (all.contains("elements")) elements(out);
        if (all.contains("parameters")) parameters(out.putArray("parameters"));
        if (all.contains("net")) out.set("net", com.vjstb.ledscheme.net.NetCodec.describe());
        return out;
    }

    private static String shellOfWindow() {
        if (frame == null) return null;
        return Objects.toString(frame.getRootPane().getClientProperty("ave.theme.shell"), "native");
    }

    private static void limits(ObjectNode n) {
        n.put("themeBytes", ThemeCodec.MAX_BYTES).put("windows", 8).put("buttonsPerWindow", 64).put("instruments", 64)
                .put("controls", 256).put("labelChars", 80).put("elementScale", VisualTheme.ElementPlacement.SCALE)
                .put("workspaceGrid", VisualTheme.Workspace.GRID_SIZE);
        n.put("idPattern", "[a-z][a-z0-9_-]{0,31}");
    }

    private static ObjectNode label(String ru, String en) {
        return ThemeDraft.JSON.createObjectNode().put("ru", ru).put("en", en);
    }

    private static void stages(ArrayNode out) {
        var available = frame == null ? null : frame.designerStages();
        for (String id : ThemeContract.stages()) {
            String nativeId = StageNavigation.nativeId(id);
            var n = out.addObject().put("id", id).put("label", StageSwitcher.displayName(nativeId));
            n.put("required", ThemeContract.SETUP.equals(id));
            n.put("moduleOn", StageSwitcher.moduleEnabled(nativeId));
            if (available != null) n.put("inWindow", available.contains(nativeId));
            n.put("gotoCommand", "stage:" + id);
        }
        out.addObject().put("id", "libraries").put("label", StageSwitcher.displayName(StageSwitcher.LIBRARIES))
                .put("required", false).put("note", "Не входит в stages/navigation; доступна для instruments[].stage и stage:libraries");
    }

    private static void format(ObjectNode f) {
        f.putArray("shell").add("classic").add("guide").add("workspaces");
        f.putArray("navigationPosition").add("top").add("bottom").add("left").add("right");
        f.put("navigationNote", "navigation.order — все шесть этапов ровно по одному разу; без navigation положение задаёт shell");
        f.putArray("density").add("compact").add("normal").add("spacious");
        f.putArray("corners").add("square").add("soft").add("round");
        f.putArray("backdrop").add("flat").add("grid").add("light");
        var styles = f.putArray("buttonStyles");
        VisualTheme.BUTTON_STYLES.forEach(styles::add);
        var workflows = f.putArray("workflow");
        ThemeWorkflowReview.WORKFLOWS.forEach(workflows::add);
        var panels = f.putObject("panelOptions");
        for (String id : List.of("tree", "inspector", "timeline", "issues"))
            panels.putObject(id).put("shape", "{fold,hide,slide: boolean, start: open|fold|hide|slide}");
        var actions = f.putArray("windowActions");
        new TreeSet<>(ThemeContract.standardActions()).forEach(actions::add);
        f.put("windowActionsNote", "Кнопке палитры (windows[].buttons[].action) и workspace.actions разрешены эти действия; "
                + "кнопке палитры и cabinetMenu ещё и идентификаторы из раздела commands");
        var cabinet = f.putArray("cabinetMenu");
        ThemeStudioTools.CABINET_KEYS.forEach(cabinet::add);
        f.put("cabinetMenuNote", "cabinetMenu — секторы радиального меню кабинета: эти ключи и/или идентификаторы команд; "
                + "порядок = порядок секторов, повторы запрещены");
        f.put("elementsNote", "elements[id] = {x,y,w,h,hidden[,anchor]} в долях 0..10000 от окна; id берите из раздела elements");
    }

    private static void inspectors(ArrayNode out) {
        for (String mode : VisualTheme.InspectorLayer.MODES) {
            boolean on = !VisualTheme.InspectorLayer.needsStructure(mode) || Modules.isEnabled(Modules.STRUCTURE);
            out.addObject().put("mode", mode).put("label", ThemeStudioTools.t("mode." + mode)).put("available", on)
                    .put("note", "Каждый режим — не более одного слоя; слой принадлежит этапу Сетап");
        }
    }

    private static void commands(ObjectNode out) {
        var list = out.putArray("commands");
        if (frame == null) {
            out.put("commandsNote", "Главное окно не открыто: показаны только стандартные действия. Идентификаторы "
                    + "window.* и меню появятся при открытом окне");
            for (String action : new TreeSet<>(ThemeContract.standardActions())) list.addObject().put("id", action).put("group", "standard");
            for (String stage : ThemeContract.stages()) list.addObject().put("id", "stage:" + stage).put("group", "stage");
            return;
        }
        out.put("commandsNote", "id подходит для windows[].buttons[].action и cabinetMenu; enabled — доступна ли команда прямо "
                + "сейчас (зависит от выбранного объекта и модулей), на допустимость в теме не влияет");
        for (String action : new TreeSet<>(ThemeContract.standardActions())) list.addObject().put("id", action).put("group", "standard")
                .put("label", action);
        ThemeRadialCommands.catalog(frame, true).forEach((id, entry) -> {
            boolean enabled;
            try { enabled = entry.enabled().getAsBoolean(); } catch (RuntimeException ex) { enabled = false; }
            list.addObject().put("id", id).put("group", entry.group()).put("label", entry.label()).put("enabled", enabled);
        });
    }

    private static void elements(ObjectNode out) {
        var list = out.putArray("elements");
        if (frame == null) {
            out.put("elementsNote", "Главное окно не открыто: элементы рабочего окна недоступны");
            return;
        }
        var content = frame.getContentPane();
        int w = Math.max(1, content.getWidth()), h = Math.max(1, content.getHeight());
        out.put("elementsNote", "Видимые сейчас элементы этапа " + StageSwitcher.displayName(frame.designerStage())
                + ". Идентификаторы зависят от shell окна (" + shellOfWindow() + ") и стабильны между запусками; "
                + "placement — текущее положение в долях 0..10000 для elements[id]. Другие этапы: перейдите на них в окне");
        for (var item : ThemeElementCatalog.scan(frame)) {
            var b = item.bounds();
            var n = list.addObject().put("id", item.id()).put("label", item.label())
                    .put("kind", item.component().getClass().getSimpleName()).put("depth", item.depth());
            n.putObject("bounds").put("x", b.x).put("y", b.y).put("w", b.width).put("h", b.height);
            n.putObject("placement").put("x", clamp(b.x * 10000L / w)).put("y", clamp(b.y * 10000L / h))
                    .put("w", clamp(b.width * 10000L / w)).put("h", clamp(b.height * 10000L / h));
            n.put("asButton", "element:" + item.id());
        }
    }

    private static int clamp(long value) { return (int) Math.max(0, Math.min(VisualTheme.ElementPlacement.SCALE, value)); }

    // ---- parameters for instruments --------------------------------------------------------------------------

    /** Scope, unit and range of each built-in binding; texts come from the designer's own resource bundle. */
    private record Binding(String id, String scope, String unit, Double min, Double max, Double step) {}
    private static final List<Binding> BINDINGS = List.of(
            new Binding("patched", "screen", "%", 0d, 100d, null),
            new Binding("sceneScreens", "scene", "", null, null, null),
            new Binding("sceneCabinets", "scene", "", null, null, null),
            new Binding("scenePower", "scene", "W", null, null, null),
            new Binding("sceneWeight", "scene", "kg", null, null, null),
            new Binding("screenCabinets", "screen", "", null, null, null),
            new Binding("screenPower", "screen", "W", null, null, null),
            new Binding("screenWeight", "screen", "kg", null, null, null),
            new Binding("phase1", "screen", "W", null, null, null),
            new Binding("phase2", "screen", "W", null, null, null),
            new Binding("phase3", "screen", "W", null, null, null),
            new Binding("screenX", "screen", "mm", -10000d, 10000d, 1d),
            new Binding("screenY", "screen", "mm", -10000d, 10000d, 1d),
            new Binding("snapStrength", "profile", "%", 0d, 100d, 1d),
            new Binding("snapDistance", "profile", "px", 2d, 40d, 1d));

    /**
     * Thin adapter over the instruments the theme format knows today ({@link VisualTheme.Instrument}). When the shared
     * parameter catalog ({@code ParameterCatalog}, theme designer "take a value from a panel") lands, this method is
     * the only place to switch to {@code ParameterCatalog.installed()}: same output fields, plus {@code param} ids.
     */
    private static void parameters(ArrayNode out) {
        var ru = ResourceBundle.getBundle("i18n.themeStudio", Locale.forLanguageTag("ru"));
        var en = ResourceBundle.getBundle("i18n.themeStudio", Locale.forLanguageTag("en"));
        for (Binding b : BINDINGS) {
            boolean writable = VisualTheme.Instrument.EDITABLE.contains(b.id());
            var n = out.addObject().put("binding", b.id());
            n.set("label", label(ru.getString("value." + b.id()), en.getString("value." + b.id())));
            n.put("scope", b.scope()).put("type", "number").put("unit", b.unit()).put("readable", true).put("writable", writable);
            n.put("integer", List.of("sceneScreens", "sceneCabinets", "screenCabinets", "snapStrength", "snapDistance").contains(b.id()));
            if (b.min() != null) n.put("min", b.min()).put("max", b.max());
            if (b.step() != null) n.put("step", b.step());
            var kinds = n.putArray("kinds");
            kinds.add("indicator");
            if (writable) kinds.add("slider").add("number");
            n.put("available", true);
            n.put("needs", switch (b.scope()) { case "screen" -> "выбранный экран"; case "scene" -> "выбранная сцена"; default -> "профиль"; });
            n.put("module", (String) null);
        }
    }

    // ---- draft -----------------------------------------------------------------------------------------------

    static ObjectNode startDraft(String id, String themeText) {
        ThemeStudioNet.reset();
        try {
            ObjectNode next;
            String origin;
            if (themeText != null) {
                next = ThemeDraft.initial(ThemeCodec.parse(themeText));
                origin = null;
            } else if (id == null && ThemeLibrary.selectedId() == null) {
                next = blank();
                origin = BuiltInThemes.NEW;
            } else if (BuiltInThemes.NEW.equals(id)) {
                next = blank();
                origin = BuiltInThemes.NEW;
            } else {
                origin = id != null ? id : ThemeLibrary.selectedId();
                next = ThemeDraft.initial(ThemeLibrary.load(origin));
            }
            if (!next.has("shell"))
                next.put("shell", settings == null ? "classic" : UiShellKind.byId(settings.activeProfile().getUiShell()).id());
            ThemeCodec.parse(next.toString());
            draft = next;
            initial = next.deepCopy();
            source = origin;
            baseline = loadBaseline(origin);
            revision = 0;
            undo.clear();
            return summary(true);
        } catch (ThemeLibrary.UnknownEntryException ex) {
            throw ApiException.notFound("Неизвестный ID темы");
        } catch (IOException ex) {
            throw ApiException.badRequest("Некорректная тема: " + ex.getMessage());
        }
    }

    private static ObjectNode blank() {
        ObjectNode node = ThemeDraft.initial(null);
        node.put("shell", "classic");
        node.putArray("stages").add(ThemeContract.SETUP);
        return node;
    }

    private static ObjectNode requireDraft() {
        if (draft == null) throw new ApiException(409, "no_draft", "Черновика нет. Начните: theme.draft.start");
        return draft;
    }

    static ObjectNode summary(boolean withTheme) {
        ObjectNode out = ThemeDraft.JSON.createObjectNode();
        if (draft == null) return out.put("active", false);
        out.put("active", true).put("name", draft.path("name").asText()).put("revision", revision)
                .put("modified", !draft.equals(initial)).put("undoDepth", undo.size());
        if (source == null) out.putNull("source"); else out.put("source", source);
        out.put("previewWindowOpen", window != null && window.isAlive());
        if (withTheme) out.set("theme", draft.deepCopy());
        out.set("review", review(draft));
        return out;
    }

    /** Operations of {@code theme.draft.patch}. Atomic: any failure leaves the draft as it was. */
    static ObjectNode patch(JsonNode ops) {
        ObjectNode current = requireDraft();
        ObjectNode next = current.deepCopy();
        int index = 0;
        for (JsonNode op : ops) {
            try {
                applyOp(next, op);
            } catch (ApiException ex) {
                throw ApiException.badRequest("ops[" + index + "]: " + ex.getMessage());
            }
            index++;
        }
        try {
            ThemeCodec.parse(next.toString());
        } catch (IOException ex) {
            throw ApiException.badRequest("Тема после правок некорректна, черновик не изменён: " + ex.getMessage());
        }
        if (!next.equals(current)) {
            undo.push(current.deepCopy());
            while (undo.size() > UNDO_LIMIT) undo.removeLast();
            draft = next;
            revision++;
        }
        return summary(false);
    }

    static ObjectNode undo(int steps) {
        requireDraft();
        if (undo.isEmpty()) throw new ApiException(409, "nothing_to_undo", "Нечего отменять");
        for (int i = 0; i < steps && !undo.isEmpty(); i++) draft = undo.pop();
        revision++;
        return summary(false);
    }

    static ObjectNode resetDraft() {
        requireDraft();
        if (!draft.equals(initial)) {
            undo.push(draft.deepCopy());
            draft = initial.deepCopy();
            revision++;
        }
        return summary(false);
    }

    static ObjectNode get() { return summary(true); }

    /** The draft, or {@code null} when none is started; the network session reads the palette from it. */
    static ObjectNode currentDraft() { return draft; }

    /** A template brings its palette with it; one editing step of the draft's colours, kept out of the draft's undo. */
    /** A template of nodes brings all its stages: the draft of a new theme starts with Setup alone. */
    static void adoptAllStages() {
        requireDraft();
        ObjectNode next = draft.deepCopy();
        var stages = next.putArray("stages");
        for (String s : ThemeContract.stages()) stages.add(s);
        if (!next.equals(draft)) {
            draft = next;
            revision++;
        }
    }

    static void adoptColors(Map<String, String> colors) {
        requireDraft();
        ObjectNode next = draft.deepCopy();
        ObjectNode target = next.putObject("colors");
        colors.forEach(target::put);
        if (!next.equals(draft)) {
            draft = next;
            revision++;
        }
    }

    /** The network designer keeps the draft in step with a valid network; the draft's own undo is not used for it. */
    static void adoptNet(JsonNode net) {
        requireDraft();
        ObjectNode next = draft.deepCopy();
        next.set("net", net.deepCopy());
        next.put("shell", "net");
        if (!next.equals(draft)) {
            draft = next;
            revision++;
        }
    }

    static void applyOp(ObjectNode root, JsonNode op) {
        String kind = op.path("op").asText();
        String path = op.path("path").asText("");
        JsonNode value = op.get("value");
        if (path.isEmpty()) {
            if (!"merge".equals(kind) || value == null || !value.isObject())
                throw ApiException.badRequest("Пустой path допустим только для merge с объектом");
            merge(root, value);
            return;
        }
        if (!path.startsWith("/")) throw ApiException.badRequest("path: JSON Pointer, начинается с «/»");
        String[] raw = path.substring(1).split("/", -1);
        String[] seg = new String[raw.length];
        for (int i = 0; i < raw.length; i++) seg[i] = raw[i].replace("~1", "/").replace("~0", "~");
        boolean create = !"remove".equals(kind);
        JsonNode parent = root;
        for (int i = 0; i < seg.length - 1; i++) {
            JsonNode child = child(parent, seg[i]);
            if (child == null || child.isNull()) {
                if (!create) throw ApiException.badRequest("Нет пути " + path);
                child = seg[i + 1].equals("-") || seg[i + 1].matches("\\d+") ? ThemeDraft.JSON.createArrayNode()
                        : ThemeDraft.JSON.createObjectNode();
                put(parent, seg[i], child);
            }
            parent = child;
        }
        String last = seg[seg.length - 1];
        switch (kind) {
            case "set" -> {
                if (value == null) throw ApiException.badRequest("set требует value");
                put(parent, last, value.deepCopy());
            }
            case "remove" -> {
                if (parent instanceof ObjectNode o) {
                    if (o.remove(last) == null) throw ApiException.badRequest("Нет пути " + path);
                } else if (parent instanceof ArrayNode a) {
                    int i = index(a, last, false);
                    a.remove(i);
                } else throw ApiException.badRequest("Нет пути " + path);
            }
            case "merge" -> {
                if (value == null) throw ApiException.badRequest("merge требует value");
                JsonNode target = child(parent, last);
                if (target instanceof ObjectNode t && value.isObject()) merge(t, value);
                else put(parent, last, value.deepCopy());
            }
            default -> throw ApiException.badRequest("op: set, remove или merge");
        }
    }

    private static JsonNode child(JsonNode parent, String seg) {
        if (parent instanceof ObjectNode o) return o.get(seg);
        if (parent instanceof ArrayNode a && seg.matches("\\d+")) {
            int i = Integer.parseInt(seg);
            return i < a.size() ? a.get(i) : null;
        }
        throw ApiException.badRequest("Нельзя перейти в «" + seg + "»: родитель не объект и не массив");
    }

    private static void put(JsonNode parent, String seg, JsonNode value) {
        if (parent instanceof ObjectNode o) o.set(seg, value);
        else if (parent instanceof ArrayNode a) {
            if (seg.equals("-")) a.add(value);
            else {
                int i = index(a, seg, true);
                if (i == a.size()) a.add(value); else a.set(i, value);
            }
        } else throw ApiException.badRequest("Нельзя записать в «" + seg + "»: родитель не объект и не массив");
    }

    private static int index(ArrayNode a, String seg, boolean allowEnd) {
        if (!seg.matches("\\d{1,6}")) throw ApiException.badRequest("Индекс массива: число или «-»");
        int i = Integer.parseInt(seg);
        if (i > a.size() || (i == a.size() && !allowEnd)) throw ApiException.badRequest("Индекс " + i + " вне массива из " + a.size());
        return i;
    }

    /** RFC 7386: null removes a key, objects merge recursively, everything else replaces. */
    private static void merge(ObjectNode target, JsonNode patch) {
        patch.fields().forEachRemaining(e -> {
            JsonNode v = e.getValue();
            if (v.isNull()) target.remove(e.getKey());
            else if (v.isObject() && target.get(e.getKey()) instanceof ObjectNode inner) merge(inner, v);
            else target.set(e.getKey(), v.deepCopy());
        });
    }

    // ---- review ----------------------------------------------------------------------------------------------

    /** The designer's "theme check" list for a theme document; precise hidden-panel checks need the open window. */
    static ObjectNode review(ObjectNode theme) {
        String workflow = theme.path("workflow").asText("selected");
        Map<String, Boolean> access = frame == null ? Map.of() : ThemeWorkflowReview.access(frame, theme);
        var notes = new ArrayList<>(ThemeWorkflowReview.notes(theme, workflow, access, Modules.isEnabled(Modules.SCENE_3D),
                Modules.isEnabled(Modules.CONTENT_PREVIEW)));
        if (frame != null) notes.addAll(ThemeElementCatalog.attachmentNotes(frame, theme));
        ObjectNode out = ThemeDraft.JSON.createObjectNode();
        out.put("ok", notes.isEmpty()).put("workflow", workflow).put("windowOpen", frame != null);
        var list = out.putArray("notes");
        notes.forEach(list::add);
        return out;
    }

    // ---- window and picture ----------------------------------------------------------------------------------

    private static ObjectNode documentFor(String id, String themeText) {
        try {
            if (themeText != null) return ThemeDraft.initial(ThemeCodec.parse(themeText));
            if (id != null) return ThemeDraft.initial(ThemeLibrary.load(id));
        } catch (ThemeLibrary.UnknownEntryException ex) {
            throw ApiException.notFound("Неизвестный ID темы");
        } catch (IOException ex) {
            throw ApiException.badRequest("Некорректная тема: " + ex.getMessage());
        }
        return requireDraft().deepCopy();
    }

    private static String nativeStage(String stage) {
        if (stage == null) return null;
        String id = StageNavigation.nativeId(stage);
        if (id == null) throw ApiException.badRequest("stage: один из " + ThemeContract.stages());
        return id;
    }

    private static void requireHost() {
        if (frame == null || settings == null)
            throw new ApiException(409, "window_unavailable", "Главное окно приложения не открыто: окно или снимок темы недоступны");
    }

    /** Opens the draft in its own window (replacing the previous one) without restarting the application. */
    static ObjectNode apply(String stage, boolean close) {
        if (window != null && window.isAlive()) window.destroy();
        window = null;
        if (close) return summary(false).put("closed", true);
        requireHost();
        ObjectNode doc = requireDraft().deepCopy();
        try {
            Path dir = ThemeStudioSession.prepare(frame, settings, doc, true, false, nativeStage(stage));
            window = ThemeStudioSession.open(dir);
        } catch (IOException ex) {
            throw new ApiException(500, "preview_failed", ex.getMessage());
        }
        return summary(false).put("opened", true).put("note", "Тема показана в отдельном окне предпросмотра; основное окно "
                + "сохраняет установленную тему до theme.draft.save с select=true и перезапуска");
    }

    /** Prepares on the Swing thread; the returned task renders the picture in a separate process. */
    static java.util.concurrent.Callable<java.awt.image.BufferedImage> preview(String id, String themeText, String stage) {
        requireHost();
        ObjectNode doc = documentFor(id, themeText);
        if (!rendering.compareAndSet(false, true))
            throw new ApiException(409, "busy", "Снимок темы уже готовится, повторите позже");
        try {
            Path dir = ThemeStudioSession.prepare(frame, settings, doc, true, true, nativeStage(stage));
            return () -> {
                try { return ThemeStudioSession.render(dir); }
                finally { rendering.set(false); }
            };
        } catch (IOException | RuntimeException ex) {
            rendering.set(false);
            if (ex instanceof ApiException api) throw api;
            throw new ApiException(500, "preview_failed", ex.getMessage());
        }
    }

    private static com.vjstb.ledscheme.theme.VisualTheme loadBaseline(String id) {
        if (id == null || BuiltInThemes.contains(id) || BuiltInThemes.NEW.equals(id)) return null;
        try {
            return ThemeLibrary.load(id);
        } catch (IOException | RuntimeException missing) {
            return null;
        }
    }

    static ObjectNode save(boolean overwrite, boolean select) {
        return save(overwrite, select, false);
    }

    /**
     * {@code force} replaces the saved theme even if it changed after the draft started. Without it such a save is refused
     * (409 {@code library_changed}), so a designer left open cannot silently wipe a newer version of the theme.
     */
    static ObjectNode save(boolean overwrite, boolean select, boolean force) {
        ObjectNode doc = requireDraft();
        try {
            boolean library = overwrite && source != null && !BuiltInThemes.contains(source) && !BuiltInThemes.NEW.equals(source);
            if (library && !force && baseline != null && !baseline.equals(loadBaseline(source))) {
                throw new ApiException(409, "library_changed",
                        "Тема в библиотеке изменилась после того, как вы её открыли. Сохраните как новую или подтвердите замену.");
            }
            var entry = ThemeLibrary.save(library ? source : null, doc.toString());
            source = entry.id();
            baseline = loadBaseline(source);
            initial = doc.deepCopy();
            ObjectNode out = ThemeDraft.JSON.createObjectNode().put("id", entry.id()).put("name", entry.name());
            if (select) {
                ThemeLibrary.select(entry.id());
                out.put("selected", true).put("restartRequired", true);
            } else out.put("selected", false).put("restartRequired", false);
            return out;
        } catch (ThemeLibrary.UnknownEntryException ex) {
            throw ApiException.notFound("Тема не найдена в библиотеке");
        } catch (IOException ex) {
            throw ApiException.badRequest("Не удалось сохранить тему: " + ex.getMessage());
        }
    }
}
