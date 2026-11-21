package com.vjstb.ledscheme.ui;

import com.vjstb.ledscheme.model.CabinetType;
import com.vjstb.ledscheme.net.NetNode;
import com.vjstb.ledscheme.service.AppModel;
import com.vjstb.ledscheme.settings.SettingsManager;
import com.vjstb.ledscheme.settings.SettingsStore;
import com.vjstb.ledscheme.store.WorkspaceStore;
import com.vjstb.ledscheme.theme.ParameterCatalog;
import com.vjstb.ledscheme.theme.ParameterContext;
import java.awt.BorderLayout;
import java.awt.CardLayout;
import java.awt.Component;
import java.awt.Container;
import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import javax.swing.AbstractButton;
import javax.swing.JCheckBox;
import javax.swing.JComboBox;
import javax.swing.JPanel;
import javax.swing.JSlider;
import javax.swing.JSpinner;
import javax.swing.SwingUtilities;

/**
 * Clicks through a network the way a person would, on a scratch project that is thrown away afterwards: switches every
 * stage, presses every command button, changes every data field and checks the model took it and undo gives it back,
 * adds and removes a screen and watches the strips follow. The same walk over the classic network gives the reference
 * to compare with. The stage panels are stand-ins: this checks the theme's wiring, not the engineering logic inside the
 * panels (which has its own tests). Nothing here touches the user's project or settings.
 */
final class NetScenarioRunner {
    /** One line of the report. {@code status}: ok, fail, skip or diff. */
    record Result(String group, String name, String status, String detail, long ms) {}

    private static final List<String> STAGES = List.of("setup", "power", "signal", "masks", "scene3d", "output", "libraries");

    /** A stage panel stand-in: knows its stage and nothing else. */
    static final class StubPanel extends JPanel implements StagePanel {
        private final String stage;

        StubPanel(String stage) {
            this.stage = stage;
            setName("stub:" + stage);
        }

        @Override
        public String stageId() {
            return stage;
        }
    }

    /** What the window gives a shell, with recording commands and a scratch project. */
    private static final class Env implements UiShell.Context {
        final JPanel frame = new JPanel(new BorderLayout());
        final JPanel top = new JPanel(), south = new JPanel();
        final List<StagePanel> panels = new ArrayList<>();
        final List<String> issued = new ArrayList<>();
        final AppModel model;
        final SettingsManager settings;
        final Path dir;

        Env(Path dir) throws Exception {
            this.dir = dir;
            model = new AppModel(new WorkspaceStore(new File(dir.toFile(), "workspace.json")));
            settings = new SettingsManager(new SettingsStore(new File(dir.toFile(), "settings.json")));
            var cabinet = new CabinetType();
            cabinet.setName("Scenario");
            cabinet.setWidthMm(500);
            cabinet.setHeightMm(500);
            cabinet.setResolutionWidth(128);
            cabinet.setResolutionHeight(128);
            model.addCabinetType(cabinet);
            model.selectProject(model.addProject("Scenario"));
            model.selectScene(model.addScene("Scenario"));
            model.addScreen("Screen A", cabinet.getId(), 2, 2, 100, 200);
            model.addScreen("Screen B", cabinet.getId(), 1, 1, 900, 800);
            model.addScreen("Screen C", cabinet.getId(), 1, 3, 0, 0);
            model.selectScreen(model.getCurrentScene().getScreens().get(0));
            for (String s : STAGES) panels.add(new StubPanel(StageNavigation.nativeId(s) == null ? StageSwitcher.LIBRARIES : StageNavigation.nativeId(s)));
            frame.setSize(1360, 900);
        }

        @Override public java.awt.Container frame() { return frame; }
        @Override public JPanel topBar() { return top; }
        @Override public JPanel southBar() { return south; }
        @Override public List<StagePanel> panels() { return panels; }
        @Override public SettingsManager settings() { return settings; }
        @Override public AppModel model() { return model; }

        @Override
        public List<AppCommands.Command> commands() {
            var out = new ArrayList<AppCommands.Command>();
            for (FunctionCatalog.Function f : FunctionCatalog.ALL) {
                if (f.stage()) continue;
                String id = f.ref().substring(4);
                out.add(new AppCommands.Command(id, id, "scenario", null, () -> issued.add(f.ref())));
            }
            // commands of the window that are not functions of the check, but may stand on a top row
            out.add(new AppCommands.Command("account", "account", "scenario", null, () -> issued.add("app:account")));
            return out;
        }

        @Override
        public Runnable action(String name) {
            return name.equals("shortcuts") ? () -> issued.add("app:shortcuts") : null;
        }

        @Override public void openPalette() { issued.add("app:palette"); }
        @Override public void hideTopBar() { }
        @Override public void activate(String stage) { }
        @Override public void activatePanel(StagePanel panel) { }
        @Override public StagePanel createExtra(String stage) { return null; }
    }

    private NetScenarioRunner() {}

    /** Runs every scenario on the Swing thread and returns the report. {@code reference} is the classic network. */
    static List<Result> run(NetNode root, NetNode reference, Map<String, String> palette) throws Exception {
        var out = new ArrayList<Result>();
        Path dir = Files.createTempDirectory("ave-net-scenario-");
        Throwable[] failure = new Throwable[1];
        try {
            SwingUtilities.invokeAndWait(() -> {
                try {
                    Env env = new Env(dir);
                    out.addAll(scenarios(root, palette, env));
                    Env refEnv = new Env(Files.createTempDirectory(dir, "ref-"));
                    out.add(parity(root, reference, palette, env, refEnv));
                } catch (Throwable t) {
                    failure[0] = t;
                }
            });
        } finally {
            deleteQuietly(dir);
        }
        if (failure[0] != null) throw new IllegalStateException(failure[0]);
        return out;
    }

    private static void deleteQuietly(Path dir) {
        try (var walk = Files.walk(dir)) {
            walk.sorted(java.util.Comparator.reverseOrder()).forEach(p -> p.toFile().delete());
        } catch (Exception ignored) {
            // a scratch folder left in the temp directory harms nobody
        }
    }

    // ---- the scenarios --------------------------------------------------------------------------------------

    private static List<Result> scenarios(NetNode root, Map<String, String> palette, Env env) {
        var out = new ArrayList<Result>();
        NetShell shell = new NetShell(root, palette);
        shell.install(env);
        var placed = ThemeVerify.scan(root);

        out.add(timed("Окно", "Переключение этапов", () -> stages(shell, env, placed)));
        out.add(timed("Окно", "Команды окна", () -> commands(shell, env)));
        out.add(timed("Данные", "Значения модели читаются", () -> reads(shell, env)));
        out.add(timed("Данные", "Поля, ползунки и переключатели пишут в модель и отменяются", () -> writes(shell, env)));
        out.add(timed("Данные", "Полосы экранов следуют за сценой", () -> strips(shell, env)));
        out.add(timed("Данные", "Выбор экрана по кнопке", () -> selection(shell, env)));
        return out;
    }

    @FunctionalInterface private interface Step { Result run(); }

    private static Result timed(String group, String name, Step step) {
        long start = System.nanoTime();
        try {
            Result r = step.run();
            return new Result(group, name, r.status(), r.detail(), (System.nanoTime() - start) / 1_000_000);
        } catch (RuntimeException e) {
            return new Result(group, name, "fail", "исключение: " + e, (System.nanoTime() - start) / 1_000_000);
        }
    }

    private static Result ok(String detail) {
        return new Result("", "", "ok", detail, 0);
    }

    private static Result fail(String detail) {
        return new Result("", "", "fail", detail, 0);
    }

    private static Result skip(String detail) {
        return new Result("", "", "skip", detail, 0);
    }

    private static List<Component> all(Container root) {
        return NetView.flatten(root);
    }

    private static NetNode nodeOf(Component c) {
        return c instanceof javax.swing.JComponent j && j.getClientProperty(NetView.NODE) instanceof NetNode n ? n : null;
    }

    private static List<AbstractButton> buttons(Container root) {
        var out = new ArrayList<AbstractButton>();
        for (Component c : all(root)) if (c instanceof AbstractButton b && nodeOf(b) != null) out.add(b);
        return out;
    }

    private static boolean switches(NetNode n) {
        return n.text("target") != null || n.bind().containsKey("target") || n.bind().containsKey("run")
                || n.text("command") != null && n.text("command").startsWith("stage:");
    }

    /** Which stage a stage button takes the window to, found by pressing it. */
    private static Map<String, AbstractButton> stageButtons(NetShell shell, Env env) {
        var found = new LinkedHashMap<String, AbstractButton>();
        for (AbstractButton b : buttons(shell.root())) {
            NetNode n = nodeOf(b);
            if (n == null || !switches(n)) continue;
            Object before = shell.runtime().get("ui.stage");
            b.doClick();
            Object after = shell.runtime().get("ui.stage");
            if (after != null) found.putIfAbsent(String.valueOf(after), b);
            if (!java.util.Objects.equals(before, after)) shell.runtime().set("ui.stage", before); // leave things as they were
        }
        return found;
    }

    private static Result stages(NetShell shell, Env env, ThemeVerify.Placed placed) {
        var buttonsByStage = stageButtons(shell, env);
        var bad = new ArrayList<String>();
        int checked = 0;
        for (String stage : STAGES) {
            if (!placed.slots().contains("stage:" + stage)) continue;
            AbstractButton b = buttonsByStage.get(stage);
            if (b == null && stage.equals("libraries")) {
                shell.showStage(StageSwitcher.LIBRARIES); // the menu bar's own button does exactly this
            } else if (b == null) {
                bad.add(stage + ": нет кнопки перехода");
                continue;
            } else {
                b.doClick();
            }
            checked++;
            if (!stage.equals(shell.runtime().get("ui.stage"))) bad.add(stage + ": после нажатия этап не сменился");
            else if (!panelShown(shell, stage)) bad.add(stage + ": панель этапа не показана");
        }
        if (checked == 0 && bad.isEmpty()) return skip("в теме нет панелей этапов");
        return bad.isEmpty() ? ok("проверено этапов: " + checked) : fail(String.join("; ", bad));
    }

    private static boolean panelShown(NetShell shell, String stage) {
        String nativeId = StageNavigation.nativeId(stage) == null ? StageSwitcher.LIBRARIES : StageNavigation.nativeId(stage);
        for (Component c : all(shell.root())) {
            if (c instanceof JPanel p && p.getLayout() instanceof CardLayout) {
                for (Component k : p.getComponents()) {
                    if (k.isVisible() && k instanceof StubPanel s && s.stageId().equals(nativeId)) return true;
                }
            }
        }
        return false;
    }

    private static Result commands(NetShell shell, Env env) {
        var seen = new LinkedHashSet<String>();
        var bad = new ArrayList<String>();
        for (AbstractButton b : buttons(shell.root())) {
            NetNode n = nodeOf(b);
            String cmd = n == null ? null : n.text("command");
            if (cmd == null || cmd.startsWith("stage:") || !seen.add(cmd)) continue;
            env.issued.clear();
            b.doClick();
            String expect = cmd.startsWith("app:") ? cmd : "app:" + cmd;
            if (!env.issued.contains(expect)) bad.add(cmd + (b.isEnabled() ? ": команда не выполнилась" : ": кнопка недоступна"));
        }
        if (seen.isEmpty()) return skip("в теме нет кнопок команд");
        return bad.isEmpty() ? ok("выполнено команд: " + seen.size()) : fail(String.join("; ", bad));
    }

    private static Result reads(NetShell shell, Env env) {
        int n = 0;
        var bad = new ArrayList<String>();
        for (Component c : all(shell.root())) {
            NetNode node = nodeOf(c);
            if (node == null || !Set.of("value", "bar", "field", "slider", "toggle", "dropdown").contains(node.type())) continue;
            n++;
            var p = ParameterCatalog.find(node.text("param"));
            if (p == null) {
                bad.add(node.text("param") + ": нет в каталоге");
                continue;
            }
            var ctx = ParameterContext.of(env.model, env.settings, null, new ParameterContext.Cache());
            // a value may honestly be absent (no circuit yet): the catalog names the reason, and that is not a fault
            if (p.unavailable(ctx) == null && p.read().apply(ctx) == null && p.empty() == null) bad.add(p.id() + ": значение не читается");
        }
        if (n == 0) return skip("в теме нет элементов с данными модели");
        return bad.isEmpty() ? ok("элементов с данными: " + n) : fail(String.join("; ", bad));
    }

    private static Result writes(NetShell shell, Env env) {
        int tried = 0;
        var bad = new ArrayList<String>();
        for (Component c : all(shell.root())) {
            NetNode node = nodeOf(c);
            if (node == null) continue;
            var p = ParameterCatalog.find(node.text("param"));
            if (p == null || !p.writable() || node.text("of") != null || node.bind().containsKey("of")) continue;
            int steps = env.model.undoLabels().size();
            Object before = p.read().apply(ParameterContext.of(env.model, env.settings, null, new ParameterContext.Cache()));
            try {
                if (c instanceof JSpinner s && node.type().equals("field")) {
                    Object v = s.getValue();
                    s.setValue(v instanceof Integer i ? (Object) (i + 1) : (Object) (((Number) v).doubleValue() + 5));
                } else if (c instanceof JCheckBox box && node.type().equals("toggle")) {
                    box.doClick();
                } else if (c instanceof JComboBox<?> box && node.type().equals("dropdown")) {
                    box.setSelectedIndex((box.getSelectedIndex() + 1) % Math.max(1, box.getItemCount()));
                } else if (c instanceof JSlider sl && node.type().equals("slider")) {
                    sl.setValueIsAdjusting(true);
                    sl.setValue(Math.min(1000, sl.getValue() + 40));
                    sl.setValueIsAdjusting(false);
                } else {
                    continue;
                }
            } catch (RuntimeException e) {
                bad.add(p.id() + ": " + e);
                continue;
            }
            tried++;
            Object after = p.read().apply(ParameterContext.of(env.model, env.settings, null, new ParameterContext.Cache()));
            if (java.util.Objects.equals(before, after)) bad.add(p.id() + ": значение не изменилось");
            boolean modelValue = p.scope() != com.vjstb.ledscheme.theme.ThemeParameter.Scope.PROFILE;
            if (modelValue) {
                if (env.model.undoLabels().size() != steps + 1) bad.add(p.id() + ": правка не стала одним шагом отмены");
                env.model.undo();
                Object back = p.read().apply(ParameterContext.of(env.model, env.settings, null, new ParameterContext.Cache()));
                if (!java.util.Objects.equals(before, back)) bad.add(p.id() + ": отмена не вернула значение");
            }
        }
        if (tried == 0) return skip("в теме нет полей для записи значений");
        return bad.isEmpty() ? ok("проверено записей: " + tried) : fail(String.join("; ", bad));
    }

    /** The strip panel of a repeat over the scene's screens, with the number of items it shows. */
    private static JPanel screenRepeat(NetShell shell) {
        for (Component c : all(shell.root())) {
            NetNode n = nodeOf(c);
            if (n != null && n.type().equals("repeat") && "scene.screens".equals(n.text("over")) && c instanceof JPanel p) return p;
        }
        return null;
    }

    /** Strips in a repeat panel: its components without the stretching filler at the end. */
    private static int items(JPanel repeat) {
        int n = 0;
        for (Component c : repeat.getComponents()) if (!(c instanceof javax.swing.Box.Filler)) n++;
        return n;
    }

    private static Result strips(NetShell shell, Env env) {
        JPanel strips = screenRepeat(shell);
        if (strips == null) return skip("в теме нет повторителя по экранам");
        int start = items(strips), screens = env.model.getCurrentScene().getScreens().size();
        if (start != screens) return fail("полос " + start + ", экранов " + screens);
        var cabinet = env.model.getCabinetTypes().get(0);
        var added = env.model.addScreen("Screen D", cabinet.getId(), 1, 1, 0, 0);
        flush(shell);
        if (items(strips) != screens + 1) return fail("после добавления экрана полос " + items(strips));
        env.model.deleteScreen(added);
        flush(shell);
        if (items(strips) != screens) return fail("после удаления экрана полос " + items(strips));
        return ok("полос: " + screens + " → " + (screens + 1) + " → " + screens);
    }

    /** The window refreshes through invokeLater after a model change; this walk is already on that thread, so it does it itself. */
    private static void flush(NetShell shell) {
        shell.runtime().refresh();
    }

    private static Result selection(NetShell shell, Env env) {
        // buttons of one template (one per screen, in screen order) are grouped by the node that built them
        var groups = new java.util.IdentityHashMap<NetNode, List<AbstractButton>>();
        for (AbstractButton b : buttons(shell.root())) {
            NetNode n = nodeOf(b);
            if (n != null && (n.text("select") != null || n.bind().containsKey("select"))) groups.computeIfAbsent(n, k -> new ArrayList<>()).add(b);
        }
        var screens = env.model.getCurrentScene().getScreens();
        int checked = 0;
        for (var group : groups.values()) {
            if (group.size() != screens.size()) continue;
            for (int i = 0; i < group.size(); i++) {
                group.get(i).doClick();
                if (env.model.getCurrentScreen() != screens.get(i)) return fail("кнопка " + (i + 1) + " выбрала другой экран");
            }
            checked += group.size();
        }
        if (checked == 0) return skip("в теме нет кнопок выбора экрана");
        return ok("нажато кнопок выбора: " + checked);
    }

    // ---- comparison with the classic network ------------------------------------------------------------------

    /** What a network lets a person do, found by pressing: stages and commands. */
    private static Set<String> abilities(NetNode root, Map<String, String> palette, Env env) {
        var out = new LinkedHashSet<String>();
        NetShell shell = new NetShell(root, palette);
        shell.install(env);
        // a stage counts only when pressing its button really shows its panel (a button to nowhere is not an ability)
        for (var entry : stageButtons(shell, env).entrySet()) {
            entry.getValue().doClick();
            if (panelShown(shell, entry.getKey())) out.add("stage:" + entry.getKey());
        }
        for (AbstractButton b : buttons(shell.root())) {
            NetNode n = nodeOf(b);
            if (n != null && n.text("command") != null && n.text("command").startsWith("stage:libraries")) {
                b.doClick();
                if (panelShown(shell, "libraries")) out.add("stage:libraries");
            }
        }
        var done = new LinkedHashSet<String>();
        for (AbstractButton b : buttons(shell.root())) {
            NetNode n = nodeOf(b);
            String cmd = n == null ? null : n.text("command");
            if (cmd == null || cmd.startsWith("stage:") || !done.add(cmd)) continue;
            env.issued.clear();
            b.doClick();
            if (!env.issued.isEmpty()) out.add(env.issued.get(0));
        }
        return out;
    }

    private static Result parity(NetNode root, NetNode reference, Map<String, String> palette, Env env, Env refEnv) {
        long start = System.nanoTime();
        try {
            var mine = abilities(root, palette, env);
            var classic = abilities(reference, palette, refEnv);
            var missing = new ArrayList<>(classic);
            missing.removeAll(mine);
            long ms = (System.nanoTime() - start) / 1_000_000;
            if (missing.isEmpty()) {
                return new Result("Сравнение", "Те же возможности, что у «Классического»", "ok",
                        "этапов и команд в теме: " + mine.size() + ", в «Классическом»: " + classic.size(), ms);
            }
            return new Result("Сравнение", "Те же возможности, что у «Классического»", "diff",
                    "в «Классическом» есть, а в теме нет (кроме меню окна): " + String.join(", ", missing), ms);
        } catch (RuntimeException e) {
            return new Result("Сравнение", "Те же возможности, что у «Классического»", "fail", "исключение: " + e, 0);
        }
    }
}
