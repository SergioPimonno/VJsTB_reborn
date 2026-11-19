package com.vjstb.ledscheme.ui;

import com.vjstb.ledscheme.i18n.UiText;
import com.vjstb.ledscheme.service.AppModel;
import com.vjstb.ledscheme.settings.SettingsManager;
import com.vjstb.ledscheme.settings.SettingsStore;
import com.vjstb.ledscheme.store.WorkspaceStore;
import com.vjstb.ledscheme.theme.VisualTheme.Control;
import com.vjstb.ledscheme.theme.VisualTheme.Label;
import com.vjstb.ledscheme.theme.VisualTheme.Navigation;
import com.vjstb.ledscheme.theme.VisualTheme.Region;
import com.vjstb.ledscheme.theme.VisualTheme.Regions;
import com.vjstb.ledscheme.theme.VisualTheme.Workspace;
import java.awt.BorderLayout;
import java.awt.Component;
import java.awt.Container;
import java.awt.Rectangle;
import java.awt.event.MouseEvent;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;
import javax.swing.AbstractButton;
import javax.swing.JLabel;
import javax.swing.JMenuItem;
import javax.swing.JPanel;
import javax.swing.JToolBar;
import javax.swing.SwingUtilities;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;
import static org.junit.jupiter.api.Assertions.*;

/** The visible buttons, route steps and desk focus must all point to the same stage after reordering. */
class StageNavigationTest {
    private static final List<String> ORDER = List.of("signal", "output", "setup", "scene3d", "masks", "power");
    private static final Workspace GRID = new Workspace(new Regions(new Region(0, 0, 12, 2),
            new Region(2, 2, 10, 10), new Region(0, 2, 2, 10)), List.of("planner", "settings"));
    @TempDir Path dir;

    @Test void everyShellDocksAtEachEdgeAndFollowsLiveModuleAvailability() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            for (UiShellKind kind : UiShellKind.values()) {
                for (String position : List.of("top", "bottom", "left", "right")) {
                    ShellContext ctx = new ShellContext(dir);
                    Navigation definition = new Navigation(position, ORDER);
                    UiShell shell = UiShells.create(kind, false, new StageNavigation(definition));
                    shell.install(ctx);
                    var buttons = navigationButtons(ctx);
                    assertEquals(ORDER.stream().map(id -> "stage." + id).toList(), ids(buttons));
                    assertDocked(buttons.getFirst(), ctx.panels.getFirst().component(), switch (position) {
                        case "top" -> BorderLayout.NORTH;
                        case "bottom" -> BorderLayout.SOUTH;
                        case "left" -> BorderLayout.WEST;
                        default -> BorderLayout.EAST;
                    });
                    ThemeControls.scan(ctx.frame, Map.of("stage.signal", new Control(
                            new Label("Кабели", "Cables"), new Label("Развести сигнал", "Route signals"), "accent")));
                    assertEquals(UiText.en() ? "Cables" : "Кабели", buttons.getFirst().getText());
                    assertEquals(UiText.en() ? "Route signals" : "Развести сигнал", buttons.getFirst().getToolTipText());
                    buttons.getFirst().doClick(0);
                    assertEquals(StageSwitcher.SIGNAL, ctx.active);
                    if (kind == UiShellKind.GUIDE) {
                        String next = UiText.get("stageNavigation", "next.stage", StageSwitcher.displayName(StageSwitcher.OUTPUT));
                        allButtons(ctx.frame).stream().filter(b -> next.equals(b.getText())).findFirst().orElseThrow().doClick(0);
                        assertEquals(StageSwitcher.OUTPUT, ctx.active);
                    }
                    shell.showStage(StageSwitcher.SCENE_3D);
                    assertEquals(StageSwitcher.SCENE_3D, ctx.active);
                    StagePanel scene = ctx.panels.remove(4);
                    shell.modulesChanged();
                    assertNotEquals(StageSwitcher.SCENE_3D, ctx.active);
                    assertFalse(ids(navigationButtons(ctx)).contains("stage.scene3d"));
                    shell.showStage(StageSwitcher.SCENE_3D);
                    assertNotEquals(StageSwitcher.SCENE_3D, ctx.active);
                    ctx.panels.add(4, scene);
                    shell.modulesChanged();
                    assertEquals(ids(buttons), ids(navigationButtons(ctx)));
                    shell.showStage(StageSwitcher.LIBRARIES);
                    assertEquals(StageSwitcher.LIBRARIES, ctx.active);
                }
            }
        });
    }

    @Test void defaultShellsAndTheSetupOnlyVariantKeepTheirNativeNavigation() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            for (UiShellKind kind : UiShellKind.values()) {
                ShellContext ctx = new ShellContext(dir);
                UiShells.create(kind, false, new StageNavigation(null)).install(ctx);
                List<AbstractButton> buttons = navigationButtons(ctx);
                if (kind == UiShellKind.WORKSPACES) {
                    assertTrue(buttons.isEmpty());
                } else if (kind == UiShellKind.CLASSIC) {
                    assertTrue(SwingUtilities.isDescendingFrom(buttons.getFirst(), ctx.top));
                } else {
                    assertDocked(buttons.getFirst(), ctx.panels.getFirst().component(), BorderLayout.WEST);
                }
            }
            ShellContext setup = new ShellContext(dir);
            UiShells.create(UiShellKind.CLASSIC, true, new StageNavigation(new Navigation("right", ORDER))).install(setup);
            assertFalse(navigationButtons(setup).getFirst().getParent().isVisible());
        });
    }

    @Test void classicGridResizesTheLiveCardsAndResolvesCurrentCommands() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            var actions = new java.util.HashMap<String, javax.swing.JMenuItem>();
            ShellContext ctx = new ShellContext(dir) {
                public javax.swing.JMenuItem availableThemeAction(String id) { return actions.get(id); }
            };
            var planner = new javax.swing.JMenuItem(UiText.get("mainMenus", "planner"));
            var calls = new java.util.concurrent.atomic.AtomicInteger();
            planner.addActionListener(e -> calls.incrementAndGet());
            actions.put("planner", planner);
            actions.put("settings", new javax.swing.JMenuItem(UiText.get("mainMenus", "settings")));
            UiShell shell = UiShells.create(UiShellKind.CLASSIC, false, new StageNavigation(null), GRID);
            shell.install(ctx);
            var power = ctx.panels.get(1).component();
            var grid = (ThemeWorkspaceGrid) SwingUtilities.getAncestorOfClass(ThemeWorkspaceGrid.class, power);
            assertNotNull(grid);
            for (int width : List.of(1200, 883)) {
                grid.setSize(width, 601);
                grid.doLayout();
                int left = width * 2 / 12;
                assertEquals(new java.awt.Rectangle(left, 100, width - left, 501), power.getParent().getBounds());
            }
            navigationButtons(ctx).get(1).doClick(0);
            assertEquals(StageSwitcher.POWER, ctx.active);
            assertTrue(power.isVisible());
            assertFalse(ctx.panels.getFirst().component().isVisible());

            var button = allButtons(grid).stream().filter(b -> "planner".equals(b.getActionCommand())).findFirst().orElseThrow();
            assertEquals(planner.getText(), button.getText());
            button.doClick(0);
            actions.remove("planner");
            button.doClick(0);
            assertEquals(1, calls.get());
            ctx.panels.remove(1);
            shell.modulesChanged();
            shell.showStage(StageSwitcher.POWER);
            assertEquals(StageSwitcher.SETUP, ctx.active);
            assertFalse(allButtons(grid).stream().anyMatch(b -> "planner".equals(b.getActionCommand())));
        });
    }

    @Test void setupOnlyClassicKeepsItsHiddenSwitcherWithACustomWorkspace() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            ShellContext ctx = new ShellContext(dir);
            UiShells.create(UiShellKind.CLASSIC, true, new StageNavigation(null), GRID).install(ctx);
            var switcherButton = navigationButtons(ctx).getFirst();
            assertNull(SwingUtilities.getAncestorOfClass(ThemeWorkspaceGrid.class, switcherButton));
            assertFalse(switcherButton.getParent().isVisible());
        });
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void customGuidePlacesLiveStepsCardAndCommandsInTheirRegions(boolean vertical) throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            GridContext ctx = new GridContext(dir);
            Workspace layout = workspace(vertical);
            UiShell shell = UiShells.create(UiShellKind.GUIDE, false, navigationAcross(vertical), layout);
            shell.install(ctx);
            var steps = navigationButtons(ctx);
            assertEquals(ORDER.stream().map(id -> "stage." + id).toList(), ids(steps));
            var signal = steps.getFirst();
            var output = steps.get(1);
            var back = button(ctx.frame, UiText.get("stageNavigation", "back"));
            var scene = ctx.panel(StageSwitcher.SCENE_3D);
            ThemeWorkspaceGrid grid = checkRegions(ctx, layout, signal, scene.component(), UiShellKind.GUIDE);
            assertSame(region(grid, scene.component()), region(grid, back));
            assertDirection(signal, output, vertical);

            signal.doClick(0);
            assertEquals(StageSwitcher.SIGNAL, ctx.active);
            assertTrue(ctx.panel(StageSwitcher.SIGNAL).component().isVisible());
            var next = button(ctx.frame, UiText.get("stageNavigation", "next.stage", StageSwitcher.displayName(StageSwitcher.OUTPUT)));
            assertSame(region(grid, back), region(grid, next));
            next.doClick(0);
            assertEquals(StageSwitcher.OUTPUT, ctx.active);
            assertTrue(ctx.panel(StageSwitcher.OUTPUT).component().isVisible());
            assertFalse(ctx.panel(StageSwitcher.SIGNAL).component().isVisible());
            back.doClick(0);
            assertEquals(StageSwitcher.SIGNAL, ctx.active);

            shell.showStage(scene.stageId());
            assertTrue(scene.component().isVisible());
            ctx.panels.remove(scene);
            shell.modulesChanged();
            assertFalse(ids(navigationButtons(ctx)).contains("stage.scene3d"));
            shell.showStage(scene.stageId());
            assertEquals(StageSwitcher.SETUP, ctx.active);
            assertTrue(ctx.panel(StageSwitcher.SETUP).component().isVisible());
            ctx.panels.add(scene);
            shell.modulesChanged();
            navigationButtons(ctx).get(ORDER.indexOf("scene3d")).doClick(0);
            assertEquals(scene.stageId(), ctx.active);
            assertTrue(scene.component().isVisible());
        });
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void customDesksKeepTabsAndLivePaneFocusAcrossModuleChanges(boolean vertical) throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            GridContext ctx = new GridContext(dir);
            List<String> desks = List.of("Design|" + StageSwitcher.SETUP,
                    "Show|" + StageSwitcher.POWER + "," + StageSwitcher.SCENE_3D);
            ctx.settings.setWorkspaceDesks(desks);
            Workspace layout = workspace(vertical);
            UiShell shell = UiShells.create(UiShellKind.WORKSPACES, false, navigationAcross(vertical), layout);
            shell.install(ctx);
            var design = button(ctx.frame, "Design");
            var show = button(ctx.frame, "Show");
            var setup = ctx.panel(StageSwitcher.SETUP);
            var power = ctx.panel(StageSwitcher.POWER);
            var scene = ctx.panel(StageSwitcher.SCENE_3D);
            ThemeWorkspaceGrid grid = checkRegions(ctx, layout, design, setup.component(), UiShellKind.WORKSPACES);
            assertDirection(design, show, vertical);
            var switches = navigationButtons(ctx);
            assertEquals(ORDER.stream().map(id -> "stage." + id).toList(), ids(switches));
            assertSame(region(grid, design), region(grid, switches.getFirst()));
            assertDirection(switches.getFirst(), switches.get(1), vertical);
            var body = region(grid, setup.component());
            show.doClick(0);
            assertTrue(button(ctx.frame, "Show").isSelected());
            assertSame(power, ctx.focused);
            assertTrue(SwingUtilities.isDescendingFrom(power.component(), body));
            assertTrue(SwingUtilities.isDescendingFrom(scene.component(), body));
            assertFalse(SwingUtilities.isDescendingFrom(setup.component(), body));

            // The native desk listener observes a mouse press on a child of the pane only while showing.
            ctx.frame.addNotify();
            try {
                var target = scene.component();
                assertTrue(target.isShowing());
                target.dispatchEvent(new MouseEvent(target, MouseEvent.MOUSE_PRESSED, 1L, 0,
                        1, 1, 1, 1, 1, false, MouseEvent.BUTTON1));
                assertSame(scene, ctx.focused);
                assertTrue(switches.get(ORDER.indexOf("scene3d")).isSelected());
            } finally {
                ctx.frame.removeNotify();
            }
            ctx.panels.remove(scene);
            shell.modulesChanged();
            shell.showStage(scene.stageId());
            assertSame(power, ctx.focused);
            assertFalse(ids(navigationButtons(ctx)).contains("stage.scene3d"));
            assertFalse(SwingUtilities.isDescendingFrom(scene.component(), body));
            assertEquals(desks, ctx.settings.activeProfile().getWorkspaceDesks());
            ctx.panels.add(scene);
            shell.modulesChanged();
            button(ctx.frame, "Design").doClick(0);
            assertSame(setup, ctx.focused);
            navigationButtons(ctx).get(ORDER.indexOf("scene3d")).doClick(0);
            assertTrue(button(ctx.frame, "Show").isSelected());
            assertSame(scene, ctx.focused);
            assertTrue(SwingUtilities.isDescendingFrom(scene.component(), body));
        });
    }

    @Test void customDeskTabsWorkWithoutAnOptionalStageSwitcher() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            GridContext ctx = new GridContext(dir);
            ctx.settings.setWorkspaceDesks(List.of("Design|" + StageSwitcher.SETUP, "Show|" + StageSwitcher.OUTPUT));
            UiShells.create(UiShellKind.WORKSPACES, false, new StageNavigation(null), GRID).install(ctx);
            assertTrue(navigationButtons(ctx).isEmpty());
            var tab = button(ctx.frame, "Show");
            checkRegions(ctx, GRID, tab, ctx.panel(StageSwitcher.SETUP).component(), UiShellKind.WORKSPACES);
            tab.doClick(0);
            assertSame(ctx.panel(StageSwitcher.OUTPUT), ctx.focused);
        });
    }

    @ParameterizedTest
    @EnumSource(value = UiShellKind.class, names = {"GUIDE", "WORKSPACES"})
    void toolsRegionKeepsTheProjectAndNativeQuickActionAlongsideTheUserToolbar(UiShellKind kind) throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            GridContext ctx = new GridContext(dir);
            ctx.model.selectProject(ctx.model.addProject("Stage A"));
            UiShells.create(kind, false, new StageNavigation(null), GRID).install(ctx);
            var configured = button(ctx.frame, "Configured action");
            var grid = (ThemeWorkspaceGrid) SwingUtilities.getAncestorOfClass(ThemeWorkspaceGrid.class, configured);
            var tools = region(grid, configured);
            assertTrue(descendants(tools).anyMatch(c -> c instanceof JLabel label && "Stage A".equals(label.getText())),
                    "Tools should include the project name from the native header");
            String undoTip = UiText.get("mainMenus", "undo.short");
            var undo = allButtons(tools).stream().filter(b -> undoTip.equals(b.getToolTipText())).findFirst()
                    .orElseThrow(() -> new AssertionError(kind + " tools are missing the native Undo action"));
            undo.doClick(0);
            assertEquals(1, ctx.undoCalls);
            assertEquals(0, ctx.actionCalls);
        });
    }

    private static Stream<Component> descendants(Container parent) {
        return java.util.Arrays.stream(parent.getComponents()).flatMap(c -> c instanceof Container child
                ? Stream.concat(Stream.of(c), descendants(child)) : Stream.of(c));
    }

    private static Workspace workspace(boolean vertical) {
        return vertical ? new Workspace(new Regions(new Region(9, 0, 3, 12),
                new Region(0, 0, 9, 9), new Region(0, 9, 9, 3)), GRID.actions()) : GRID;
    }

    private static StageNavigation navigationAcross(boolean vertical) {
        // Deliberately conflicts with the stages region: its shape determines the orientation.
        return new StageNavigation(new Navigation(vertical ? "top" : "left", ORDER));
    }

    private static ThemeWorkspaceGrid checkRegions(GridContext ctx, Workspace layout, Component stages,
                                                  Component content, UiShellKind kind) {
        var grid = (ThemeWorkspaceGrid) SwingUtilities.getAncestorOfClass(ThemeWorkspaceGrid.class, content);
        assertNotNull(grid, () -> kind + " must install the custom workspace around the live stage panel");
        var tool = button(grid, "Configured action");
        String searchTip = kind == UiShellKind.GUIDE ? UiText.get("stageNavigation", "search")
                : UiText.get("mainMenus", "palette.tip");
        var search = allButtons(grid).stream().filter(b -> searchTip.equals(b.getToolTipText())).findFirst().orElseThrow();
        assertSame(region(grid, tool), region(grid, search));
        search.doClick(0);
        assertEquals(1, ctx.paletteCalls);
        tool.doClick(0);
        assertEquals(1, ctx.actionCalls);
        Region tools = layout.regions().tools();
        var toolbar = (JToolBar) SwingUtilities.getAncestorOfClass(JToolBar.class, tool);
        assertEquals(tools.h() > tools.w() ? JToolBar.VERTICAL : JToolBar.HORIZONTAL, toolbar.getOrientation());
        for (int[] size : List.of(new int[]{1200, 840}, new int[]{991, 739})) {
            grid.setSize(size[0], size[1]);
            layoutTree(grid);
            assertBounds(grid, stages, layout.regions().stages());
            assertBounds(grid, content, layout.regions().workspace());
            assertBounds(grid, tool, tools);
        }
        return grid;
    }

    private static void assertBounds(ThemeWorkspaceGrid grid, Component anchor, Region r) {
        int x = grid.getWidth() * r.x() / 12, y = grid.getHeight() * r.y() / 12;
        int right = grid.getWidth() * (r.x() + r.w()) / 12, bottom = grid.getHeight() * (r.y() + r.h()) / 12;
        assertEquals(new Rectangle(x, y, right - x, bottom - y), region(grid, anchor).getBounds());
    }

    private static Container region(ThemeWorkspaceGrid grid, Component anchor) {
        assertTrue(SwingUtilities.isDescendingFrom(anchor, grid));
        Component c = anchor;
        while (c.getParent() != grid) c = c.getParent();
        return (Container) c;
    }

    private static void layoutTree(Container parent) {
        parent.doLayout();
        for (Component component : parent.getComponents()) {
            if (component instanceof Container child) layoutTree(child);
        }
    }

    private static void assertDirection(AbstractButton first, AbstractButton second, boolean vertical) {
        var offset = SwingUtilities.convertPoint(second, 0, 0, first);
        assertTrue(vertical ? offset.y >= first.getHeight() : offset.x >= first.getWidth(),
                () -> "Expected successive buttons " + (vertical ? "in a column" : "in a row") + ", offset " + offset);
        assertTrue(first.getWidth() > 0 && first.getHeight() > 0);
    }

    private static AbstractButton button(Container parent, String text) {
        return allButtons(parent).stream().filter(b -> text.equals(b.getText())).findFirst()
                .orElseThrow(() -> new AssertionError("Missing button " + text));
    }

    private static final class GridContext extends ShellContext {
        int paletteCalls;
        int actionCalls;
        int undoCalls;
        StagePanel focused;
        final JMenuItem action = new JMenuItem("Configured action");

        GridContext(Path dir) {
            super(dir);
            action.addActionListener(e -> actionCalls++);
        }

        StagePanel panel(String stage) {
            return panels.stream().filter(p -> p.stageId().equals(stage)).findFirst().orElseThrow();
        }

        @Override public JMenuItem availableThemeAction(String id) { return "settings".equals(id) ? action : null; }
        @Override public List<AppCommands.Command> commands() {
            return List.of(new AppCommands.Command("undo", UiText.get("mainMenus", "undo.short"), "", null, () -> undoCalls++));
        }
        @Override public void openPalette() { paletteCalls++; }
        @Override public void activatePanel(StagePanel panel) { super.activatePanel(panel); focused = panel; }
    }

    private static void assertDocked(AbstractButton button, Component panel, String edge) {
        for (Component child = button; child.getParent() != null; child = child.getParent()) {
            Container parent = child.getParent();
            if (parent.getLayout() instanceof BorderLayout layout && edge.equals(layout.getConstraints(child))
                    && layout.getLayoutComponent(BorderLayout.CENTER) instanceof Container center
                    && SwingUtilities.isDescendingFrom(panel, center)) return;
        }
        fail("Navigation does not share the requested edge with the stage content: " + edge);
    }

    private static List<AbstractButton> navigationButtons(ShellContext ctx) {
        return allButtons(ctx.frame).stream().filter(b -> b.getClientProperty("ave.theme.id") instanceof String id
                && id.startsWith("stage.")).toList();
    }

    private static List<String> ids(List<AbstractButton> buttons) {
        return buttons.stream().map(b -> (String) b.getClientProperty("ave.theme.id")).toList();
    }

    private static List<AbstractButton> allButtons(Container parent) {
        return descendants(parent).filter(AbstractButton.class::isInstance).map(AbstractButton.class::cast).toList();
    }

    private static class ShellContext implements UiShell.Context {
        final JPanel frame = new JPanel(new BorderLayout());
        final JPanel top = new JPanel(new BorderLayout());
        final JPanel south = new JPanel(new BorderLayout());
        final List<StagePanel> panels = new ArrayList<>();
        final SettingsManager settings;
        final AppModel model;
        String active = StageSwitcher.SETUP;

        ShellContext(Path dir) {
            frame.add(top, BorderLayout.NORTH);
            frame.add(south, BorderLayout.SOUTH);
            settings = new SettingsManager(new SettingsStore(dir.resolve("settings.json").toFile()));
            model = new AppModel(new WorkspaceStore(dir.resolve("workspace.json").toFile()));
            for (String stage : StageSwitcher.STAGES) {
                JPanel panel = new JPanel();
                panels.add(new StagePanel() {
                    public String stageId() { return stage; }
                    public JPanel component() { return panel; }
                });
            }
        }
        public Container frame() { return frame; }
        public JPanel topBar() { return top; }
        public JPanel southBar() { return south; }
        public List<StagePanel> panels() { return panels; }
        public SettingsManager settings() { return settings; }
        public AppModel model() { return model; }
        public List<AppCommands.Command> commands() { return List.of(); }
        public void openPalette() {}
        public void hideTopBar() { top.setVisible(false); }
        public void activate(String stage) { active = stage; }
        public void activatePanel(StagePanel panel) { active = panel.stageId(); }
        public StagePanel createExtra(String stage) { return null; }
    }
}
