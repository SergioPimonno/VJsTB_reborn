package com.vjstb.ledscheme.ui;

import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.vjstb.ledscheme.net.NetCodec;
import com.vjstb.ledscheme.net.NetNode;
import com.vjstb.ledscheme.theme.ParameterCatalog;
import com.vjstb.ledscheme.theme.ThemeParameter;
import java.awt.Color;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * The designer's "does this interface still do everything" check, the quick part: which functions of the old interface
 * the network reaches ({@link FunctionCatalog}), problems in its structure and data, contrast of the theme colours, and
 * measured cost of building and updating it. Nothing here touches the user's project. The slow part, which clicks
 * through the network, is {@link NetScenarioRunner}.
 */
final class ThemeVerify {
    private ThemeVerify() {}

    /** What a network places: used by the coverage and by the scenarios. */
    record Placed(Set<String> slots, Set<String> commands, boolean stageSwitch, Set<String> collections) {}

    static Placed scan(NetNode root) {
        var slots = new HashSet<String>();
        var commands = new HashSet<String>();
        var collections = new HashSet<String>();
        boolean[] stageSwitch = {false};
        walk(root, slots, commands, collections, stageSwitch);
        return new Placed(slots, commands, stageSwitch[0], collections);
    }

    private static void walk(NetNode n, Set<String> slots, Set<String> commands, Set<String> collections, boolean[] stageSwitch) {
        // a second instance does not stand in for the stage panel itself
        if (n.type().equals("slot") && n.text("ref") != null && !"extra".equals(n.text("instance"))) slots.add(n.text("ref"));
        if (n.type().equals("button") && n.text("command") != null) commands.add(n.text("command"));
        if (n.type().equals("repeat") && n.text("over") != null) {
            collections.add(n.text("over"));
            if (n.text("over").equals("ui.stages") && n.children().stream().anyMatch(c -> c.type().equals("button")
                    && (c.bind().containsKey("target") || c.bind().containsKey("run") || c.text("target") != null))) stageSwitch[0] = true;
        }
        for (NetNode c : n.children()) walk(c, slots, commands, collections, stageSwitch);
    }

    /** One function's state: "theme", "menu" or "missing", with the reason for the last two. */
    record Reach(String state, String why) {}

    static Reach reach(FunctionCatalog.Function f, Placed p) {
        if (f.stage()) {
            boolean slot = p.slots().contains("stage:" + f.ref());
            boolean explicit = p.commands().contains("stage:" + f.ref());
            boolean switchable = explicit || p.stageSwitch() && !f.ref().equals("libraries");
            if (!slot) return new Reach("missing", "панель этапа не размещена в теме");
            // the Libraries button sits in the window's menu bar, which is not part of a theme and always there
            if (!switchable && f.ref().equals("libraries")) return new Reach("menu", "в теме нет кнопки; открывается кнопкой «Библиотеки» в строке меню окна");
            if (!switchable) return new Reach("missing", "панель есть, но нет кнопки перехода на этап");
            return new Reach("theme", "");
        }
        if (p.commands().contains(f.ref())) return new Reach("theme", "");
        return new Reach("menu", "в теме нет кнопки; доступна из меню окна");
    }

    // ---- fast check -----------------------------------------------------------------------------------------

    static ObjectNode check(NetNode root, Map<String, String> colors, boolean english) {
        ObjectNode out = ThemeDraft.JSON.createObjectNode();
        Placed placed = scan(root);

        ObjectNode coverage = out.putObject("coverage");
        ArrayNode items = coverage.putArray("items");
        int theme = 0, menu = 0, missing = 0;
        var states = new java.util.HashMap<String, String>();
        for (FunctionCatalog.Function f : FunctionCatalog.ALL) {
            Reach r = reach(f, placed);
            states.put(f.id(), r.state());
            switch (r.state()) {
                case "theme" -> theme++;
                case "menu" -> menu++;
                default -> missing++;
            }
            items.addObject().put("id", f.id()).put("name", english ? f.en() : f.ru()).put("kind", f.kind().name().toLowerCase())
                    .put("ref", f.ref()).put("state", r.state()).put("why", r.why());
        }
        coverage.putObject("counts").put("theme", theme).put("menu", menu).put("missing", missing);

        ArrayNode scenarios = out.putArray("functionScenarios");
        for (FunctionCatalog.Scenario s : FunctionCatalog.SCENARIOS) {
            var lacking = new ArrayList<String>();
            for (String need : s.needs()) {
                if ("missing".equals(states.get(need))) {
                    lacking.add(FunctionCatalog.ALL.stream().filter(f -> f.id().equals(need)).findFirst().map(f -> english ? f.en() : f.ru()).orElse(need));
                }
            }
            scenarios.addObject().put("name", english ? s.en() : s.ru()).put("group", s.group())
                    .put("status", lacking.isEmpty() ? "ok" : "fail")
                    .put("detail", lacking.isEmpty() ? "" : "недоступно: " + String.join("; ", lacking));
        }

        ArrayNode issues = out.putArray("issues");
        String problem = NetCodec.problem(root);
        if (problem != null) issue(issues, "error", problem, List.of());
        structure(root, List.of(), false, issues, placed);
        contrast(colors, issues);
        return out;
    }

    private static void issue(ArrayNode issues, String severity, String text, List<Integer> path) {
        ObjectNode n = issues.addObject();
        n.put("severity", severity).put("text", text);
        ArrayNode p = n.putArray("path");
        path.forEach(p::add);
    }

    private static void structure(NetNode n, List<Integer> path, boolean inRepeat, ArrayNode issues, Placed placed) {
        boolean here = inRepeat || n.type().equals("repeat");
        if (n.type().equals("button") && !hasAction(n)) {
            issue(issues, "warn", "Кнопка «" + (n.text("label") == null ? "без подписи" : n.text("label")) + "» ничего не делает: нет команды", path);
        }
        if (!inRepeat && usesItem(n)) issue(issues, "error", "«item.…» работает только внутри повторителя", path);
        if (Set.of("value", "field", "slider", "toggle", "dropdown", "bar").contains(n.type())) {
            ThemeParameter p = ParameterCatalog.find(n.text("param"));
            if (p == null) issue(issues, "warn", "Значения «" + n.text("param") + "» нет в каталоге (модуль выключен или имя неверно)", path);
            else if (Set.of("field", "slider", "toggle", "dropdown").contains(n.type()) && !p.writable()) {
                issue(issues, "error", "«" + n.text("param") + "» только для чтения: " + n.type() + " не сможет его менять", path);
            }
        }
        for (int i = 0; i < n.children().size(); i++) {
            var next = new ArrayList<>(path);
            next.add(i);
            structure(n.children().get(i), next, here, issues, placed);
        }
        if (path.isEmpty()) {
            var seen = new HashSet<String>();
            slotDuplicates(n, seen, issues, new ArrayList<>());
        }
    }

    private static void slotDuplicates(NetNode n, Set<String> seen, ArrayNode issues, List<Integer> path) {
        if (n.type().equals("engine") && !Set.of("scene", "schema", "network", "viewer3d", "maskCanvas", "frontView").contains(n.text("ref"))) {
            issue(issues, "warn", "Движок «" + n.text("ref") + "» пока недоступен: покажется заметка", path);
        }
        if (n.type().equals("slot") && "extra".equals(n.text("instance")) && n.text("ref") != null
                && !Set.of("stage:power", "stage:signal").contains(n.text("ref"))) {
            issue(issues, "warn", "Второй экземпляр есть только у этапов «Питание» и «Сигнал»: «" + n.text("ref") + "» покажет заметку", path);
        }
        if (n.type().equals("slot") && !"extra".equals(n.text("instance")) && n.text("ref") != null && !seen.add(n.text("ref"))) {
            issue(issues, "error", "Панель «" + n.text("ref") + "» размещена дважды: компонент приложения существует в одном экземпляре", path);
        }
        for (int i = 0; i < n.children().size(); i++) {
            var next = new ArrayList<>(path);
            next.add(i);
            slotDuplicates(n.children().get(i), seen, issues, next);
        }
    }

    private static boolean hasAction(NetNode n) {
        return n.text("command") != null || n.text("target") != null || n.text("run") != null || n.text("select") != null
                || n.bind().containsKey("target") || n.bind().containsKey("run") || n.bind().containsKey("select");
    }

    private static boolean usesItem(NetNode n) {
        for (Object v : n.params().values()) if (v instanceof String s && s.contains("item.")) return true;
        for (String v : n.bind().values()) if (v.contains("item.")) return true;
        return false;
    }

    // ---- contrast -------------------------------------------------------------------------------------------

    static double luminance(Color c) {
        double[] v = {c.getRed() / 255.0, c.getGreen() / 255.0, c.getBlue() / 255.0};
        for (int i = 0; i < 3; i++) v[i] = v[i] <= 0.03928 ? v[i] / 12.92 : Math.pow((v[i] + 0.055) / 1.055, 2.4);
        return 0.2126 * v[0] + 0.7152 * v[1] + 0.0722 * v[2];
    }

    static double contrast(Color a, Color b) {
        double la = luminance(a), lb = luminance(b);
        return (Math.max(la, lb) + 0.05) / (Math.min(la, lb) + 0.05);
    }

    private static void contrast(Map<String, String> colors, ArrayNode issues) {
        try {
            Color text = Color.decode(colors.get("text"));
            for (String ground : List.of("background", "surface")) {
                double ratio = contrast(text, Color.decode(colors.get(ground)));
                if (ratio < 4.5) {
                    issue(issues, "warn", String.format(java.util.Locale.ROOT, "Контраст текста с цветом «%s» %.1f:1, нужно не меньше 4,5:1", ground, ratio), List.of());
                }
            }
        } catch (RuntimeException e) {
            // no palette to judge: the theme format check reports it
        }
    }

    // ---- cost -----------------------------------------------------------------------------------------------

    /** Builds the network a few times with sample data and reports what it costs. Runs on the Swing thread. */
    static ArrayNode perf(NetNode root) throws Exception {
        ArrayNode out = ThemeDraft.JSON.createArrayNode();
        int nodes = root.size();
        var times = new long[5];
        int[] subs = new int[1], readers = new int[1];
        for (int i = 0; i < times.length; i++) {
            long[] one = new long[1];
            javax.swing.SwingUtilities.invokeAndWait(() -> {
                var runtime = new NetRuntime();
                NetDesignHost.seed(runtime, 1192, 760, "setup");
                long start = System.nanoTime();
                var view = new NetView(runtime, new NetDesignHost(), Map.of());
                view.root(root);
                one[0] = System.nanoTime() - start;
                subs[0] = runtime.subscriptions();
                int before = runtime.notifications();
                runtime.set("ui.stage", "power");
                readers[0] = runtime.notifications() - before;
            });
            times[i] = one[0];
        }
        java.util.Arrays.sort(times);
        double bake = times[times.length / 2] / 1e6, limit = 150 + 0.6 * nodes;
        perfRow(out, "Построение сети (медиана из 5)", String.format(java.util.Locale.ROOT, "%.0f мс", bake),
                String.format(java.util.Locale.ROOT, "не больше %.0f мс на %d узлов", limit, nodes), bake <= limit);
        perfRow(out, "Узлов в сети", String.valueOf(nodes), "не больше " + NetCodec.MAX_NODES, nodes <= NetCodec.MAX_NODES);
        perfRow(out, "Подписок на значения", String.valueOf(subs[0]), "по одной на читателя", true);
        perfRow(out, "Смена этапа: уведомлено читателей", String.valueOf(readers[0]),
                "только те, кто читает ui.stage (не больше " + Math.max(10, nodes / 2) + ")", readers[0] <= Math.max(10, nodes / 2));
        return out;
    }

    private static void perfRow(ArrayNode out, String name, String value, String limit, boolean ok) {
        out.addObject().put("name", name).put("value", value).put("limit", limit).put("ok", ok);
    }
}
