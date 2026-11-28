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
    private NetView view;
    private java.awt.event.ComponentListener windowSizeListener;
    private String current = StageSwitcher.SETUP;
    private com.vjstb.ledscheme.theme.ParameterContext.Cache parameterCache =
            new com.vjstb.ledscheme.theme.ParameterContext.Cache();
    private static final String RELEASE = "ave.net.release";

    private Component ownedComponent(java.util.function.Supplier<Component> construct) {
        Component[] component = new Component[1];
        List<Runnable> cleanup = new ArrayList<>();
        Runnable build = () -> component[0] = construct.get();
        Runnable settingsScope = () -> {
            if (ctx.settings() != null) cleanup.add(ctx.settings().captureListeners(build)); else build.run();
        };
        if (ctx.model() != null) cleanup.add(ctx.model().captureListeners(settingsScope)); else settingsScope.run();
        if (component[0] instanceof JComponent jc) jc.putClientProperty(RELEASE, (Runnable) () -> {
            cleanup.forEach(Runnable::run);
            disposeOwnedTree(component[0]);
        });
        return component[0];
    }

    private static void disposeOwnedTree(Component component) {
        if (component instanceof StageViz3DPanel view) view.dispose();
        if (component instanceof SceneCanvasPanel canvas) canvas.disposeSelectionEditor();
        if (component instanceof java.awt.Container container)
            for (Component child : container.getComponents()) disposeOwnedTree(child);
    }

    private void refreshParameters() {
        parameterCache = new com.vjstb.ledscheme.theme.ParameterContext.Cache();
        runtime.set("ui.screen", selectedScreenId());
        runtime.refresh();
    }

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

    /** Client property that points from a scroll pane to the engine it holds. */
    static final String ENGINE = "ave.net.engine";

    private final NetView.Host host = new NetView.Host() {
        @Override
        public void run(String command) {
            if (command.startsWith("stage:")) {
                String nativeId = nativeStage(command.substring(6));
                if (nativeId != null) showStage(nativeId);
                return;
            }
            String id = command.startsWith("app:") ? command.substring(4) : command;
            if (id.equals("palette")) {
                ctx.openPalette(); // the command palette (Ctrl+K) as a node of the top row
                return;
            }
            if (id.startsWith("artist.") && runVisibleCanvasAction(root, id)) return;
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
        public Component slot(String ref, boolean extra, String pinnedScreen) {
            if (!ref.startsWith("stage:")) return slot(ref);
            return stageSlot(ref.substring("stage:".length()), extra, pinnedScreen);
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
                    context, parameterCache);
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
            parameterCache = new com.vjstb.ledscheme.theme.ParameterContext.Cache();
            var p = parameter(param);
            var c = context(context);
            return p != null && c != null && p.set(c, value);
        }

        @Override
        public Component engine(String ref, Map<String, Object> options) {
            return ownedComponent(() -> createEngine(ref, options));
        }

        @Override public void release(Component component) {
            if (component instanceof JComponent jc && jc.getClientProperty(RELEASE) instanceof Runnable release) {
                jc.putClientProperty(RELEASE, null);
                release.run();
            }
        }

        private Component createEngine(String ref, Map<String, Object> options) {
            if ((ref.equals("schema") || ref.equals("network")) && !com.vjstb.ledscheme.service.Modules.isEnabled(com.vjstb.ledscheme.service.Modules.WIRING)) return new JPanel();
            if (ref.equals("maskCanvas") && !com.vjstb.ledscheme.service.Modules.isEnabled(com.vjstb.ledscheme.service.Modules.MASKS)) return new JPanel();
            if (ref.equals("viewer3d") && !com.vjstb.ledscheme.service.Modules.isEnabled(com.vjstb.ledscheme.service.Modules.SCENE_3D)) return new JPanel();
            if (ref.equals("schema") && ctx.model() != null) {
                // the block-scheme canvas of the current scheme sheet; "view" picks the mode (power or signal)
                var mode = "power".equals(options.get("view")) ? com.vjstb.ledscheme.model.SchemaMode.POWER
                        : com.vjstb.ledscheme.model.SchemaMode.SIGNAL;
                var scheme = new SchemaCanvasPanel(ctx.model(), mode, ctx.settings());
                var pane = new javax.swing.JScrollPane(scheme);
                pane.getVerticalScrollBar().setUnitIncrement(24);
                pane.getHorizontalScrollBar().setUnitIncrement(24);
                pane.putClientProperty(ENGINE, scheme);
                return pane;
            }
            if (ref.equals("network") && ctx.model() != null) {
                // the network plan of the current scene (first network as the current one), kept in step with the model
                var net = new NetworkCanvasPanel(ctx.model(), ctx.settings());
                Runnable load = () -> {
                    var scene = ctx.model().getCurrentScene();
                    var plan = scene == null ? null : scene.getNetworkManagerPlan();
                    net.setPlan(plan, plan == null || plan.getNetworks().isEmpty() ? null : plan.getNetworks().get(0));
                };
                load.run();
                ctx.model().addListener(() -> SwingUtilities.invokeLater(() -> { if (!net.isEditingPlan()) load.run(); }));
                var pane = new javax.swing.JScrollPane(net);
                pane.putClientProperty(ENGINE, net);
                return pane;
            }
            if (ref.equals("frontView") && ctx.model() != null) return new FrontViewPanel(ctx.model(), ctx.settings());
            if (ref.equals("viewer3d") && ctx.model() != null) return viewer3d();
            if (ref.equals("maskCanvas") && ctx.model() != null) return maskCanvas();
            if (!ref.equals("scene") || ctx.model() == null) return NetView.Host.super.engine(ref, options);
            var canvas = new SceneCanvasPanel(ctx.model(), ctx.settings());
            if (!Boolean.TRUE.equals(options.get("viewOnly"))) {
                var editor = new CabinetSelectionEditor(ctx.model(), canvas);
                canvas.setSelectionEditor(editor);
            }
            tune(canvas, options);
            boolean fixedView = Boolean.TRUE.equals(options.get("viewOnly")) && Boolean.TRUE.equals(options.get("fit"));
            if (fixedView) return canvas; // a view that always fits needs no scrollbars
            var scroll = new javax.swing.JScrollPane(canvas);
            scroll.getVerticalScrollBar().setUnitIncrement(16);
            scroll.getHorizontalScrollBar().setUnitIncrement(16);
            scroll.putClientProperty(ENGINE, canvas);
            return scroll;
        }

        @Override
        public void engineOptions(Component engine, Map<String, Object> options) {
            Component c = engine instanceof javax.swing.JComponent j && j.getClientProperty(ENGINE) instanceof Component inner ? inner : engine;
            if (c instanceof SceneCanvasPanel canvas) tune(canvas, options);
        }

        /** The 3D view of the current scene's first layout; picking a screen selects it in the model. */
        private Component viewer3d() {
            var model = ctx.model();
            java.util.function.Supplier<com.vjstb.ledscheme.model.StageVizLayout> layout = () -> {
                var all = model.stageVizLayouts();
                return all.isEmpty() ? null : all.get(0);
            };
            var view = new StageViz3DPanel(new StageViz3DPanel.Host() {
                @Override public java.util.List<StageViz3DPanel.Item> items() {
                    return StageVizSceneItems.build(model, model.getCurrentScene(), layout.get(), 0, 4096, 1024);
                }
                @Override public com.vjstb.ledscheme.model.StageVizLayout layout() { return layout.get(); }
                @Override public void onSelected(String screenId) {
                    var scene = model.getCurrentScene();
                    if (scene == null || screenId == null) return;
                    for (var s : scene.getScreens()) if (s.getId().equals(screenId)) model.selectScreen(s);
                }
                @Override public void onPlacementChanged(String screenId, boolean finished) {
                    if (finished) model.stageVizLayoutEdited();
                }
                @Override public void beforePlacementEdit(String label) { model.stageVizBeforeEdit(label); }
            });
            model.addListener(() -> SwingUtilities.invokeLater(view::reload));
            return view;
        }

        /** The mask canvas editor on the first content canvas of the current scene. */
        private Component maskCanvas() {
            var editor = new CanvasEditorPanel(ctx.model(), ctx.settings());
            Runnable load = () -> {
                var all = ctx.model().canvasesForCurrentScene();
                editor.setCanvas(all.isEmpty() ? null : all.get(0));
            };
            load.run();
            ctx.model().addListener(() -> SwingUtilities.invokeLater(load));
            return editor;
        }

        private void tune(SceneCanvasPanel canvas, Map<String, Object> o) {
            String view = o.get("view") instanceof String v ? v : "overview";
            boolean fit = Boolean.TRUE.equals(o.get("fit"));
            canvas.setViewOnly(Boolean.TRUE.equals(o.get("viewOnly")));
            canvas.setCompact(Boolean.TRUE.equals(o.get("compact")));
            canvas.setShowRiggingPoints(Boolean.TRUE.equals(o.get("rigging")));
            canvas.setShowSurfaces(Boolean.TRUE.equals(o.get("surfaces")));
            canvas.setShowChains(Boolean.TRUE.equals(o.get("chains")));
            canvas.setDetailMode(!view.equals("overview"), view.equals("power"), fit);
            canvas.setScreenFilter(o.get("screens") instanceof String id ? java.util.Set.of(id) : null);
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

    private static boolean runVisibleCanvasAction(Component component, String id) {
        if (component == null || !component.isShowing()) return false;
        if (component instanceof SceneCanvasPanel canvas) {
            var action = canvas.getActionMap().get(id);
            if (action != null && action.isEnabled()) {
                action.actionPerformed(new java.awt.event.ActionEvent(canvas, 0, id));
                return true;
            }
        }
        if (component instanceof java.awt.Container container)
            for (var child : container.getComponents()) if (runVisibleCanvasAction(child, id)) return true;
        return false;
    }

    private Component stageSlot(String themeId) {
        return stageSlot(themeId, false, null);
    }

    /**
     * The panel of a stage. {@code extra} makes another instance (the window's workspaces do the same for Power and
     * Signal); {@code pinnedScreen} ties the panel to that screen so it follows it instead of the shared selection.
     */
    private Component stageSlot(String themeId, boolean extra, String pinnedScreen) {
        String nativeId = nativeStage(themeId);
        StagePanel found = null;
        if (extra) {
            final StagePanel[] created = new StagePanel[1];
            Component owned = ownedComponent(() -> {
                created[0] = ctx.createExtra(nativeId);
                return created[0] == null ? note(nativeId, "stage.noSecondPanel") : created[0].component();
            });
            found = created[0];
            if (found == null) return note(nativeId, "stage.noSecondPanel");
            JComponent ownedComponent = (JComponent) owned;
            Runnable release = (Runnable) ownedComponent.getClientProperty(RELEASE);
            StagePanel ownedPanel = found;
            ownedComponent.putClientProperty(RELEASE, (Runnable) () -> {
                release.run();
                ctx.releaseExtra(ownedPanel);
            });
        } else {
            for (StagePanel p : ctx.panels()) if (p.stageId().equals(nativeId)) found = p;
        }
        if (found != null) {
            if (pinnedScreen != null && found.supportsScreenPin()) {
                found.setScreenOverride(() -> {
                    var scene = ctx.model() == null ? null : ctx.model().getCurrentScene();
                    if (scene == null) return null;
                    for (var screen : scene.getScreens()) if (screen.getId().equals(pinnedScreen)) return screen;
                    return null;
                });
            }
            return found.component();
        }
        return note(nativeId, "stage.unavailable");
    }

    private Component note(String nativeId, String key) {
        // module of this stage is off (or it has no second instance): the slot stays and says why
        JPanel empty = new JPanel(new BorderLayout());
        empty.add(new JLabel(StageSwitcher.displayName(nativeId) + " - " + com.vjstb.ledscheme.i18n.UiText.get(
                "stageNavigation", key), JLabel.CENTER));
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
        runtime.set("ui.group", stageGroup(themeStage(current)));
        seedTexts(runtime);
        build();
        // model and settings are read where a network asks for them; after any change only the values that changed notify
        if (ctx.model() != null) {
            ctx.model().addListener(() -> SwingUtilities.invokeLater(() -> {
                refreshParameters();
            }));
            runtime.set("ui.screen", selectedScreenId());
        }
        if (ctx.settings() != null) ctx.settings().addListener(() -> SwingUtilities.invokeLater(this::refreshParameters));
        if (!has(net, "topbar")) ctx.hideTopBar();
        if (!has(net, "status")) ctx.southBar().setVisible(false);
        ctx.frame().add(root, BorderLayout.CENTER);
        showStage(StageSwitcher.SETUP);
    }

    /** The id of the selected screen ("" when none): a value a node can compare with an item to show it as chosen. */
    private String selectedScreenId() {
        var screen = ctx.model() == null ? null : ctx.model().getCurrentScreen();
        return screen == null ? "" : screen.getId();
    }

    /** Which part of the application a stage belongs to: plan (setup, power, signal, masks), 3d, output, libraries. */
    static String stageGroup(String stage) {
        return switch (stage) {
            case "scene3d" -> "3d";
            case "output" -> "output";
            case "libraries" -> "libraries";
            default -> "plan";
        };
    }

    private void build() {
        parameterCache = new com.vjstb.ledscheme.theme.ParameterContext.Cache();
        if (view != null) view.dispose();
        view = new NetView(runtime, host, palette);
        root = view.root(net);
        // window size is a value like any other: a node can hide itself below a width ("visibleWhen": "ui.width>=1200")
        runtime.set("ui.width", ctx.frame().getWidth());
        runtime.set("ui.height", ctx.frame().getHeight());
        if (windowSizeListener != null) ctx.frame().removeComponentListener(windowSizeListener);
        windowSizeListener = new java.awt.event.ComponentAdapter() {
            @Override
            public void componentResized(java.awt.event.ComponentEvent e) {
                runtime.set("ui.width", ctx.frame().getWidth());
                runtime.set("ui.height", ctx.frame().getHeight());
            }
        };
        ctx.frame().addComponentListener(windowSizeListener);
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
        runtime.set("ui.group", stageGroup(themeStage(stage)));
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
        boolean available = ctx.panels().stream().anyMatch(p -> p.stageId().equals(current)
                && (p.requiredModule() == null || com.vjstb.ledscheme.service.Modules.isEnabled(p.requiredModule())));
        showStage(available ? current : StageSwitcher.SETUP);
    }
}
