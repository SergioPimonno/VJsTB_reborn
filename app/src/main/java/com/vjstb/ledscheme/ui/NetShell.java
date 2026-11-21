package com.vjstb.ledscheme.ui;

import com.vjstb.ledscheme.net.NetNode;
import java.awt.BorderLayout;
import java.awt.Component;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.SwingUtilities;

/**
 * Main-window shell assembled from an interface network instead of fixed Java layout (docs/themes/BUILDER_PLAN.md,
 * wave A). Stage panels, the top bar and the status bar are placed as slots; stage switching, spacing and grouping are
 * ordinary nodes. The network is built once; stage changes reach only the nodes that read {@code ui.stage}.
 */
final class NetShell implements UiShell {
    private final NetNode net;
    private final Map<String, String> palette;
    private final NetRuntime runtime = new NetRuntime();
    private Context ctx;
    private JComponent root;
    private String current = StageSwitcher.SETUP;

    NetShell(NetNode net, Map<String, String> palette) {
        this.net = net;
        this.palette = palette;
    }

    /** Localized texts of the window's own commands: a network refers to them by path instead of storing a language. */
    static void seedTexts(NetRuntime runtime) {
        for (String[] t : new String[][] {{"text.undo", "undo.button"}, {"tip.undo", "undo.tip"}, {"text.guide", "guide"},
                {"tip.guide", "guide.tip"}, {"tip.shortcuts", "shortcuts"}}) {
            runtime.set(t[0], com.vjstb.ledscheme.i18n.UiText.get("stageNavigation", t[1]));
        }
        runtime.set("text.shortcuts", "\u2328");
    }

    NetRuntime runtime() {
        return runtime;
    }

    JComponent root() {
        return root;
    }

    /** Theme ids ("setup", "power", …) of the stages that currently have a panel, in display order. */
    private List<String> themeStageIds() {
        var out = new ArrayList<String>();
        for (StagePanel p : ctx.panels()) {
            String control = StageNavigation.controlId(p.stageId());
            if (control != null) out.add(control.substring("stage.".length()));
        }
        return out;
    }

    private static String nativeStage(String themeId) {
        return themeId.equals("libraries") ? StageSwitcher.LIBRARIES : StageNavigation.nativeId(themeId);
    }

    private static String themeStage(String nativeId) {
        String control = StageNavigation.controlId(nativeId);
        return control == null ? "libraries" : control.substring("stage.".length());
    }

    private final NetView.Host host = new NetView.Host() {
        @Override
        public void run(String command) {
            if (command.startsWith("stage:")) {
                String nativeId = nativeStage(command.substring(6));
                if (nativeId != null) showStage(nativeId);
                return;
            }
            String id = command.startsWith("app:") ? command.substring(4) : command;
            Runnable own = ctx.action(id);
            if (own != null) {
                own.run();
                return;
            }
            for (AppCommands.Command c : ctx.commands()) {
                if (c.id().equals(id)) {
                    c.run().run();
                    return;
                }
            }
            javax.swing.JMenuItem item = ctx.availableThemeAction(id);
            if (item != null) item.doClick();
        }

        @Override
        public Component slot(String ref) {
            return switch (ref) {
                case "topbar" -> ctx.topBar();
                case "status" -> ctx.southBar();
                default -> stageSlot(ref.substring("stage:".length()));
            };
        }

        @Override
        public List<Map<String, Object>> collection(String name) {
            var out = new ArrayList<Map<String, Object>>();
            switch (name) {
                case "ui.stages" -> {
                    for (String id : themeStageIds()) {
                        if (!id.equals("libraries")) out.add(NetView.item(id, StageSwitcher.displayName(nativeStage(id))));
                    }
                }
                case "scene.screens" -> {
                    var scene = ctx.model() == null ? null : ctx.model().getCurrentScene();
                    if (scene != null) {
                        for (var screen : scene.getScreens()) {
                            var m = new java.util.HashMap<String, Object>();
                            m.put("id", screen.getId());
                            m.put("title", screen.getName());
                            m.put("name", screen.getName());
                            m.put("cols", screen.getCols());
                            m.put("rows", screen.getRows());
                            m.put("size", screen.getCols() + "\u00D7" + screen.getRows());
                            m.put("cabinets", screen.getCabinets().stream().filter(c -> !c.isHidden()).count());
                            out.add(m);
                        }
                    }
                }
                case "app.quick" -> {
                    if (ctx.settings() != null) {
                        for (String id : ctx.settings().activeProfile().getQuickCommands()) {
                            for (AppCommands.Command c : ctx.commands()) {
                                if (c.id().equals(id)) {
                                    var m = new java.util.HashMap<String, Object>();
                                    m.put("id", c.id());
                                    m.put("title", c.title());
                                    m.put("controlId", "quick." + c.id());
                                    out.add(m);
                                }
                            }
                        }
                    }
                }
                default -> { }
            }
            return out;
        }

        @Override
        public com.vjstb.ledscheme.theme.ThemeParameter parameter(String id) {
            return com.vjstb.ledscheme.theme.ParameterCatalog.find(id);
        }

        private com.vjstb.ledscheme.theme.ParameterContext context(String context) {
            return ctx.model() == null ? null : com.vjstb.ledscheme.theme.ParameterContext.of(ctx.model(), ctx.settings(),
                    context, new com.vjstb.ledscheme.theme.ParameterContext.Cache());
        }

        @Override
        public Object read(String param, String context) {
            var p = parameter(param);
            var c = context(context);
            if (p == null || c == null || p.unavailable(c) != null) return null;
            return p.read().apply(c);
        }

        @Override
        public boolean write(String param, String context, Object value) {
            var p = parameter(param);
            var c = context(context);
            return p != null && c != null && p.set(c, value);
        }

        @Override
        public NetView.ScreenGrid grid(String screenId) {
            var scene = ctx.model() == null ? null : ctx.model().getCurrentScene();
            if (scene == null) return null;
            for (var screen : scene.getScreens()) {
                if (!screen.getId().equals(screenId)) continue;
                var hidden = new java.util.HashSet<Integer>();
                for (var cabinet : screen.getCabinets()) {
                    int r = cabinet.getRowIndex(), c = cabinet.getColIndex();
                    if (cabinet.isHidden() && r >= 0 && c >= 0 && r < screen.getRows() && c < screen.getCols()) hidden.add(r * screen.getCols() + c);
                }
                return new NetView.ScreenGrid(screen.getRows(), screen.getCols(), hidden);
            }
            return null;
        }

        @Override
        public void select(String screenId) {
            var scene = ctx.model() == null ? null : ctx.model().getCurrentScene();
            if (scene == null) return;
            for (var screen : scene.getScreens()) if (screen.getId().equals(screenId)) ctx.model().selectScreen(screen);
        }

        @Override
        public void popup(String name, Component invoker, int x, int y, Map<String, Object> item) {
            if (name.equals("quick.unpin") && item.get("id") instanceof String id && ctx.settings() != null) {
                var menu = new javax.swing.JPopupMenu();
                var remove = new javax.swing.JMenuItem(com.vjstb.ledscheme.i18n.UiText.get("mainMenus", "palette.unpin"));
                remove.addActionListener(e -> {
                    var ids = new ArrayList<>(ctx.settings().activeProfile().getQuickCommands());
                    ids.remove(id);
                    ctx.settings().setQuickCommands(ids);
                });
                menu.add(remove);
                menu.show(invoker, x, y);
            } else {
                ctx.popup(name, invoker, x, y);
            }
        }
    };

    private Component stageSlot(String themeId) {
        String nativeId = nativeStage(themeId);
        for (StagePanel p : ctx.panels()) if (p.stageId().equals(nativeId)) return p.component();
        // module of this stage is off: the slot stays and says why
        JPanel empty = new JPanel(new BorderLayout());
        empty.add(new JLabel(StageSwitcher.displayName(nativeId) + " - " + com.vjstb.ledscheme.i18n.UiText.get(
                "stageNavigation", "stage.unavailable"), JLabel.CENTER));
        return empty;
    }

    private static boolean has(NetNode n, String ref) {
        if (n.type().equals("slot") && ref.equals(n.text("ref"))) return true;
        return n.children().stream().anyMatch(c -> has(c, ref));
    }

    @Override
    public void install(Context ctx) {
        this.ctx = ctx;
        com.vjstb.ledscheme.startup.StartupProgress.enter("bake",
                com.vjstb.ledscheme.i18n.UiText.get("splash", "bakingTheme", net.size()));
        for (StagePanel p : ctx.panels()) p.adaptForShell(UiShellKind.CLASSIC);
        runtime.set("ui.stage", themeStage(current));
        seedTexts(runtime);
        build();
        // model and settings are read where a network asks for them; after any change only the values that changed notify
        if (ctx.model() != null) ctx.model().addListener(() -> SwingUtilities.invokeLater(runtime::refresh));
        if (ctx.settings() != null) ctx.settings().addListener(() -> SwingUtilities.invokeLater(runtime::refresh));
        if (!has(net, "topbar")) ctx.hideTopBar();
        if (!has(net, "status")) ctx.southBar().setVisible(false);
        ctx.frame().add(root, BorderLayout.CENTER);
        showStage(StageSwitcher.SETUP);
    }

    private void build() {
        root = new NetView(runtime, host, palette).root(net);
        // window size is a value like any other: a node can hide itself below a width ("visibleWhen": "ui.width>=1200")
        runtime.set("ui.width", ctx.frame().getWidth());
        runtime.set("ui.height", ctx.frame().getHeight());
        ctx.frame().addComponentListener(new java.awt.event.ComponentAdapter() {
            @Override
            public void componentResized(java.awt.event.ComponentEvent e) {
                runtime.set("ui.width", ctx.frame().getWidth());
                runtime.set("ui.height", ctx.frame().getHeight());
            }
        });
    }

    @Override
    public void showStage(String stage) {
        boolean available = ctx.panels().stream().anyMatch(p -> p.stageId().equals(stage)
                && (p.requiredModule() == null || com.vjstb.ledscheme.service.Modules.isEnabled(p.requiredModule())));
        if (!available) {
            runtime.set("ui.stage", themeStage(current));
            return;
        }
        current = stage;
        ctx.activate(stage);
        runtime.set("ui.stage", themeStage(stage));
    }

    @Override
    public void modulesChanged() {
        // the list of stages changed: rebuild the baked network once
        java.awt.Container parent = root.getParent();
        if (parent != null) parent.remove(root);
        build();
        if (parent != null) {
            parent.add(root, BorderLayout.CENTER);
            parent.revalidate();
            parent.repaint();
        }
        showStage(themeStage(current).equals("libraries") ? StageSwitcher.LIBRARIES : current);
    }
}
