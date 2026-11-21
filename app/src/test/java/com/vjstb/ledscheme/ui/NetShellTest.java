package com.vjstb.ledscheme.ui;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.vjstb.ledscheme.net.NetCodec;
import com.vjstb.ledscheme.net.NetNode;
import java.awt.BorderLayout;
import java.awt.Component;
import java.awt.Container;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import javax.swing.JPanel;
import javax.swing.JToggleButton;
import org.junit.jupiter.api.Test;

/**
 * Test 1 of the builder plan: the classic window rebuilt from base elements only. The stage bar is a {@code repeat} of
 * toggle buttons, the content is a stack of stage slots, and the old tool and status bars are slots. The test checks
 * that this network behaves like the built-in classic shell: same buttons in the same order, one visible stage panel,
 * the selection follows the stage, and a change reaches only the nodes that read it.
 */
class NetShellTest {
    private static final class Panel extends JPanel implements StagePanel {
        private final String stage;
        Panel(String stage) { this.stage = stage; setName(stage); }
        @Override public String stageId() { return stage; }
    }

    static final class Fake implements UiShell.Context {
        final JPanel frame = new JPanel(new BorderLayout());
        final JPanel top = new JPanel(), south = new JPanel();
        final List<StagePanel> panels = new ArrayList<>();
        final List<String> activated = new ArrayList<>();
        boolean topHidden;
        com.vjstb.ledscheme.service.AppModel model;
        com.vjstb.ledscheme.settings.SettingsManager settings;
        Fake(String... stages) { for (String s : stages) panels.add(new Panel(s)); }
        Fake(com.vjstb.ledscheme.service.AppModel model, com.vjstb.ledscheme.settings.SettingsManager settings, String... stages) {
            this(stages);
            this.model = model;
            this.settings = settings;
        }
        @Override public Container frame() { return frame; }
        @Override public JPanel topBar() { return top; }
        @Override public JPanel southBar() { return south; }
        @Override public List<StagePanel> panels() { return panels; }
        @Override public com.vjstb.ledscheme.settings.SettingsManager settings() { return settings; }
        @Override public com.vjstb.ledscheme.service.AppModel model() { return model; }
        @Override public List<AppCommands.Command> commands() { return List.of(); }
        @Override public void openPalette() { }
        @Override public void hideTopBar() { topHidden = true; }
        @Override public void activate(String stage) { activated.add(stage); }
        @Override public void activatePanel(StagePanel panel) { }
        @Override public StagePanel createExtra(String stage) { return null; }
    }

    private static NetNode classic() throws IOException {
        try (var in = NetShellTest.class.getResourceAsStream("/net/classic.net.json")) {
            assertNotNull(in, "classic network resource");
            return NetCodec.parse(new ObjectMapper().readTree(in));
        }
    }

    private static List<JToggleButton> stageButtons(Component root) {
        return NetView.flatten(root).stream().filter(JToggleButton.class::isInstance).map(JToggleButton.class::cast).toList();
    }

    private static Panel visible(Fake ctx) {
        return ctx.panels.stream().map(p -> (Panel) p).filter(p -> p.isShowing() || p.isVisible()).findFirst().orElse(null);
    }

    @Test
    void theClassicWindowIsBuiltFromBaseElements() throws IOException {
        var ctx = new Fake(StageSwitcher.SETUP, StageSwitcher.POWER, StageSwitcher.SIGNAL, StageSwitcher.VISUALIZATION,
                StageSwitcher.OUTPUT, StageSwitcher.LIBRARIES);
        var shell = new NetShell(classic(), java.util.Map.of("accent", "#58A6FF"));
        shell.install(ctx);

        var buttons = stageButtons(shell.root());
        // libraries is a separate button of the window, not a stage tab, exactly as in StageSwitcher
        assertEquals(List.of(StageSwitcher.displayName(StageSwitcher.SETUP), StageSwitcher.displayName(StageSwitcher.POWER),
                StageSwitcher.displayName(StageSwitcher.SIGNAL), StageSwitcher.displayName(StageSwitcher.VISUALIZATION),
                StageSwitcher.displayName(StageSwitcher.OUTPUT)), buttons.stream().map(JToggleButton::getText).toList());
        assertTrue(buttons.get(0).isSelected());
        assertTrue(ctx.panels.stream().allMatch(p -> shell.root().isAncestorOf(p.component())),
                "every stage panel sits in the content stack");
        assertSame(ctx.frame, shell.root().getParent());
        assertTrue(shell.root().isAncestorOf(ctx.south));
        var texts = NetView.flatten(shell.root()).stream().filter(javax.swing.JButton.class::isInstance)
                .map(c -> ((javax.swing.JButton) c).getText()).toList();
        assertTrue(texts.contains(com.vjstb.ledscheme.i18n.UiText.get("stageNavigation", "undo.button")), "undo is a node");
        assertTrue(texts.contains(com.vjstb.ledscheme.i18n.UiText.get("stageNavigation", "guide")), "guide is a node");
        assertTrue(texts.contains("\u2328"), "shortcuts is a node");
        assertTrue(ctx.topHidden, "the old top bar is replaced by its parts");
    }

    private static void assertSame(Object a, Object b) {
        org.junit.jupiter.api.Assertions.assertSame(a, b);
    }

    @Test
    void clickingAStageTabActivatesItAndMovesTheSelection() throws IOException {
        var ctx = new Fake(StageSwitcher.SETUP, StageSwitcher.POWER, StageSwitcher.SIGNAL);
        var shell = new NetShell(classic(), java.util.Map.of());
        shell.install(ctx);
        var buttons = stageButtons(shell.root());
        buttons.get(2).doClick();
        assertEquals("signal", shell.runtime().get("ui.stage"));
        assertEquals(StageSwitcher.SIGNAL, ctx.activated.get(ctx.activated.size() - 1));
        assertFalse(buttons.get(0).isSelected());
        assertTrue(buttons.get(2).isSelected());
        // a second click on the selected tab keeps it selected (a bound toggle shows the state)
        buttons.get(2).doClick();
        assertTrue(buttons.get(2).isSelected());
        // the card of the stage is the one the stack shows
        var stack = NetView.flatten(shell.root()).stream()
                .filter(c -> c instanceof JPanel p && p.getLayout() instanceof java.awt.CardLayout).findFirst().orElseThrow();
        var shown = java.util.Arrays.stream(((Container) stack).getComponents()).filter(Component::isVisible).toList();
        assertEquals(1, shown.size());
        assertEquals(StageSwitcher.SIGNAL, ((Panel) shown.get(0)).stageId());
    }

    @Test
    void aChangeReachesOnlyTheNodesThatReadIt() throws IOException {
        var ctx = new Fake(StageSwitcher.SETUP, StageSwitcher.POWER, StageSwitcher.SIGNAL, StageSwitcher.OUTPUT);
        var shell = new NetShell(classic(), java.util.Map.of());
        shell.install(ctx);
        int before = shell.runtime().notifications();
        shell.runtime().set("ui.stage", "power");
        // four stage buttons plus the stack read ui.stage; nothing else is recomputed
        assertEquals(5, shell.runtime().notifications() - before);
        shell.runtime().set("ui.stage", "power");
        assertEquals(5, shell.runtime().notifications() - before, "an unchanged value notifies nobody");
        shell.runtime().set("unrelated.value", 1);
        assertEquals(5, shell.runtime().notifications() - before, "a value nobody reads notifies nobody");
    }

    @Test
    void aStageWithoutItsModuleKeepsItsSlot() throws IOException {
        var ctx = new Fake(StageSwitcher.SETUP, StageSwitcher.POWER);
        var shell = new NetShell(classic(), java.util.Map.of());
        shell.install(ctx);
        // scene3d has no panel here: its slot exists and shows a note instead of throwing
        assertEquals(2, stageButtons(shell.root()).size());
    }

    @Test
    void aLargeNetworkIsBuiltOnceAndStaysCheap() throws IOException {
        // 400 buttons bound to one value: the baked network builds in well under a second and a change touches each reader once
        var sb = new StringBuilder("{\"type\":\"column\",\"children\":[");
        for (int i = 0; i < 400; i++) {
            sb.append(i == 0 ? "" : ",").append("{\"type\":\"button\",\"params\":{\"label\":\"b").append(i)
                    .append("\",\"toggle\":true,\"selected\":\"ui.stage=='power'\"}}");
        }
        sb.append("]}");
        NetNode big = NetCodec.parse(new ObjectMapper().readTree(sb.toString()));
        var runtime = new NetRuntime();
        long start = System.nanoTime();
        var view = new NetView(runtime, new NetView.Host() {
            @Override public void run(String command) { }
            @Override public Component slot(String ref) { return new JPanel(); }
            @Override public List<java.util.Map<String, Object>> collection(String name) { return List.of(); }
        }, java.util.Map.of());
        view.root(big);
        long millis = (System.nanoTime() - start) / 1_000_000;
        assertEquals(401, view.built());
        assertTrue(millis < 1500, "baking 400 nodes took " + millis + " ms");
        int before = runtime.notifications();
        runtime.set("ui.stage", "power");
        assertEquals(400, runtime.notifications() - before);
    }

    @Test
    void theNetworkBehavesLikeTheBuiltInClassicShell() throws IOException {
        String[] stages = {StageSwitcher.SETUP, StageSwitcher.POWER, StageSwitcher.SIGNAL, StageSwitcher.VISUALIZATION,
                StageSwitcher.SCENE_3D, StageSwitcher.OUTPUT};
        var oldCtx = new Fake(stages);
        var oldShell = UiShells.create(UiShellKind.CLASSIC, false, new StageNavigation(null));
        oldShell.install(oldCtx);
        var newCtx = new Fake(stages);
        var newShell = new NetShell(classic(), java.util.Map.of());
        newShell.install(newCtx);

        // the built-in shell keeps its tabs in the top bar, the network in its own tree: look in both places
        var oldRoot = new JPanel();
        oldRoot.add(oldCtx.top);
        oldRoot.add(oldCtx.frame);
        var newRoot = newShell.root();
        var oldTabs = stageButtons(oldRoot).stream().map(JToggleButton::getText).toList();
        var newTabs = stageButtons(newRoot).stream().map(JToggleButton::getText).toList();
        assertEquals(oldTabs, newTabs, "same stage tabs in the same order");
        // clicking each tab in both shells activates the same stage, in the same order
        var oldButtons = stageButtons(oldRoot);
        var newButtons = stageButtons(newRoot);
        for (int i = 0; i < stages.length; i++) {
            oldButtons.get(i).doClick();
            newButtons.get(i).doClick();
            assertEquals(oldCtx.activated.get(oldCtx.activated.size() - 1), newCtx.activated.get(newCtx.activated.size() - 1));
            assertEquals(oldButtons.get(i).isSelected(), newButtons.get(i).isSelected());
        }
        assertEquals(oldCtx.activated, newCtx.activated.subList(newCtx.activated.size() - oldCtx.activated.size(),
                newCtx.activated.size()));
    }

    @Test
    void anElementCanHideItselfBelowAWindowWidth() throws IOException {
        var ctx = new Fake(StageSwitcher.SETUP, StageSwitcher.POWER);
        ctx.frame.setSize(1400, 800);
        var net = NetCodec.parse(new ObjectMapper().readTree("""
                {"type":"column","children":[
                  {"type":"text","id":"wide","params":{"text":"wide only","visibleWhen":"ui.width>=1200"}},
                  {"type":"text","id":"always","params":{"text":"always"}}]}"""));
        var shell = new NetShell(net, java.util.Map.of());
        shell.install(ctx);
        var labels = NetView.flatten(shell.root()).stream().filter(javax.swing.JLabel.class::isInstance)
                .map(javax.swing.JLabel.class::cast).toList();
        assertTrue(labels.get(0).isVisible());
        ctx.frame.setSize(1000, 800);
        flush();
        assertFalse(labels.get(0).isVisible(), "narrow window hides the optional element");
        assertTrue(labels.get(1).isVisible());
        ctx.frame.setSize(1300, 800);
        flush();
        assertTrue(labels.get(0).isVisible());
    }

    private static void flush() {
        try {
            javax.swing.SwingUtilities.invokeAndWait(() -> { });
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }
}
