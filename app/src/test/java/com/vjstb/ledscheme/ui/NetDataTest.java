package com.vjstb.ledscheme.ui;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.vjstb.ledscheme.model.CabinetType;
import com.vjstb.ledscheme.model.Screen;
import com.vjstb.ledscheme.net.NetCodec;
import com.vjstb.ledscheme.service.AppModel;
import com.vjstb.ledscheme.settings.SettingsManager;
import com.vjstb.ledscheme.settings.SettingsStore;
import com.vjstb.ledscheme.store.WorkspaceStore;
import java.awt.BorderLayout;
import java.awt.Component;
import java.awt.Container;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JSlider;
import javax.swing.JSpinner;
import javax.swing.JToggleButton;
import javax.swing.SwingUtilities;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Wave B of the builder plan: a network reads and writes the real model through the parameter catalog. A strip per
 * screen (repeat over the scene's screens) shows a value, a gauge and a lamp; a field and a slider write with the
 * application's own commands (one gesture, one undo step); and a change of the model reaches only the nodes that read
 * the changed value.
 */
class NetDataTest {
    @Test
    void instrumentsShareStatisticsUntilTheNextModelRefresh() throws Exception {
        var shell = install(STRIPS);
        var hostField = NetShell.class.getDeclaredField("host"); hostField.setAccessible(true);
        Object host = hostField.get(shell);
        var context = host.getClass().getDeclaredMethod("context", String.class); context.setAccessible(true);
        var first = (com.vjstb.ledscheme.theme.ParameterContext) context.invoke(host, "screen:" + left.getId());
        var second = (com.vjstb.ledscheme.theme.ParameterContext) context.invoke(host, "screen:" + left.getId());
        var before = first.screenStats();
        org.junit.jupiter.api.Assertions.assertSame(before, second.screenStats(), "one calculation per screen per refresh");
        SwingUtilities.invokeAndWait(() -> model.updateScreenPosition(left, 1250, left.getPosYMm()));
        flush();
        var after = (com.vjstb.ledscheme.theme.ParameterContext) context.invoke(host, "screen:" + left.getId());
        org.junit.jupiter.api.Assertions.assertNotSame(before, after.screenStats(), "a model change invalidates the cache");
    }
    private AppModel model;
    private SettingsManager settings;
    private Screen left, right;
    private NetShellTest.Fake ctx;

    @BeforeEach
    void setUp(@TempDir Path dir) throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            model = new AppModel(new WorkspaceStore(dir.resolve("workspace.json").toFile()));
            settings = new SettingsManager(new SettingsStore(dir.resolve("settings.json").toFile()));
            var cabinet = new CabinetType();
            cabinet.setName("Synthetic");
            cabinet.setWidthMm(500);
            cabinet.setHeightMm(500);
            cabinet.setResolutionWidth(128);
            cabinet.setResolutionHeight(128);
            model.addCabinetType(cabinet);
            model.selectProject(model.addProject("P"));
            model.selectScene(model.addScene("S"));
            left = model.addScreen("Left desk", cabinet.getId(), 2, 2, 100, 200);
            right = model.addScreen("Right desk", cabinet.getId(), 1, 1, 900, 800);
            model.selectScreen(left);
        });
        ctx = new NetShellTest.Fake(model, settings, StageSwitcher.SETUP, StageSwitcher.POWER);
    }

    private static final String STRIPS = """
            {"type":"column","children":[
              {"type":"repeat","id":"strips","params":{"over":"scene.screens","axis":"row","gap":6,"grow":1},"children":[
                {"type":"column","params":{"gap":2},"children":[
                  {"type":"button","params":{"select":"item.id","toggle":true},"bind":{"label":"item.title"}},
                  {"type":"value","params":{"param":"screen.cabinets","of":"item.id","text":"{value} cab."}},
                  {"type":"value","params":{"param":"screen.x","of":"item.id","text":"X {value} {unit}"}},
                  {"type":"bar","params":{"param":"screen.power","of":"item.id","max":2000}},
                  {"type":"led","params":{"tone":"ok"},"bind":{"on":"item.cols>1"}}]}]},
              {"type":"row","children":[
                {"type":"field","id":"fx","params":{"param":"screen.x"}},
                {"type":"slider","id":"sx","params":{"param":"screen.x"}},
                {"type":"toggle","id":"center","params":{"param":"profile.snap.center","label":"Centre"}},
                {"type":"dropdown","id":"arrow","params":{"param":"profile.schema.arrow"}}]}]}""";

    private NetShell install(String json) throws Exception {
        var shell = new NetShell(NetCodec.parse(new ObjectMapper().readTree(json)), java.util.Map.of("accent", "#58A6FF"));
        SwingUtilities.invokeAndWait(() -> shell.install(ctx));
        return shell;
    }

    private static <T extends Component> List<T> all(Component root, Class<T> type) {
        var out = new ArrayList<T>();
        for (Component c : NetView.flatten(root)) if (type.isInstance(c)) out.add(type.cast(c));
        return out;
    }

    private static List<String> labels(Component root) {
        return all(root, JLabel.class).stream().map(JLabel::getText).toList();
    }

    private void flush() throws Exception {
        SwingUtilities.invokeAndWait(() -> { });
    }

    @Test
    void repeatUpdatesDimensionsWithoutRenameAndRebuildReleasesBindings() throws Exception {
        var shell = install("""
                {"type":"repeat","params":{"over":"scene.screens"},"children":[
                  {"type":"text","bind":{"text":"item.size"}}]}
                """);
        int listeners = ctx.frame().getComponentListeners().length;
        int subscriptions = shell.runtime().subscriptions();
        int pulls = shell.runtime().pulledCount();
        SwingUtilities.invokeAndWait(() -> {
            left.setCols(7);
            shell.runtime().refresh();
        });
        assertTrue(labels(shell.root()).contains("7×2"));
        SwingUtilities.invokeAndWait(() -> {
            for (int i=0; i<8; i++) shell.modulesChanged();
        });
        assertEquals(listeners, ctx.frame().getComponentListeners().length);
        assertEquals(subscriptions, shell.runtime().subscriptions());
        assertEquals(pulls, shell.runtime().pulledCount());
    }

    @Test
    void aStripPerScreenShowsTheModelAndFollowsIt() throws Exception {
        var shell = install(STRIPS);
        assertEquals(2, all(shell.root(), JToggleButton.class).stream().filter(b -> b.getText().endsWith("desk")).count());
        assertTrue(labels(shell.root()).contains("4 cab."), "the left desk has 2x2 cabinets");
        assertTrue(labels(shell.root()).contains("1 cab."));
        assertTrue(labels(shell.root()).contains("X 100 мм") || labels(shell.root()).contains("X 100 mm"));
        assertTrue(labels(shell.root()).stream().anyMatch(l -> l.startsWith("X 900")));

        // a move in the model reaches the value of that screen only
        int reads = shell.runtime().notifications();
        SwingUtilities.invokeAndWait(() -> model.updateScreenPosition(right, 1500, right.getPosYMm()));
        flush();
        assertTrue(labels(shell.root()).stream().anyMatch(l -> l.startsWith("X 1500")));
        assertTrue(labels(shell.root()).stream().anyMatch(l -> l.startsWith("X 100")), "the other desk is unchanged");
        // the selection-following field moved too if the changed screen is not the selected one: it did not
        assertTrue(shell.runtime().notifications() - reads <= 2, "only readers of the changed value were told");
    }

    @Test
    void clickingAStripSelectsItsScreen() throws Exception {
        var shell = install(STRIPS);
        var button = all(shell.root(), JToggleButton.class).stream().filter(b -> b.getText().equals("Right desk")).findFirst().orElseThrow();
        SwingUtilities.invokeAndWait(button::doClick);
        assertEquals(right, model.getCurrentScreen());
        // the field that follows the selection now shows the right desk's X
        flush();
        var spinner = all(shell.root(), JSpinner.class).get(0);
        assertEquals(900.0, ((Number) spinner.getValue()).doubleValue(), 0.001);
    }

    @Test
    void aFieldWritesWithTheApplicationsOwnCommandAndOneUndoStep() throws Exception {
        var shell = install(STRIPS);
        var spinner = all(shell.root(), JSpinner.class).get(0);
        int steps = model.undoLabels().size();
        SwingUtilities.invokeAndWait(() -> spinner.setValue(250.0));
        flush();
        assertEquals(250.0, left.getPosXMm(), 0.001);
        assertEquals(steps + 1, model.undoLabels().size(), "one edit, one undo step");
        SwingUtilities.invokeAndWait(model::undo);
        flush();
        assertEquals(100.0, left.getPosXMm(), 0.001);
        assertEquals(100.0, ((Number) spinner.getValue()).doubleValue(), 0.001, "the field follows the undo");
    }

    @Test
    void aSliderWritesWhenTheHandLetsGo() throws Exception {
        var shell = install(STRIPS);
        var slider = all(shell.root(), JSlider.class).get(0);
        int steps = model.undoLabels().size();
        SwingUtilities.invokeAndWait(() -> {
            slider.setValueIsAdjusting(true);
            for (int v = 500; v <= 520; v += 5) slider.setValue(v);
            assertEquals(steps, model.undoLabels().size(), "dragging does not write");
            slider.setValueIsAdjusting(false);
        });
        flush();
        assertEquals(steps + 1, model.undoLabels().size(), "one gesture, one undo step");
        assertEquals(-10000 + 520 / 1000.0 * 20000, left.getPosXMm(), 0.01);
    }

    @Test
    void profileValuesUseTheSameCatalog() throws Exception {
        var shell = install(STRIPS);
        var boxes = all(shell.root(), javax.swing.JCheckBox.class);
        assertEquals(1, boxes.size());
        boolean before = settings.activeProfile().isCanvasSnapToCenter();
        SwingUtilities.invokeAndWait(() -> boxes.get(0).doClick());
        flush();
        assertEquals(!before, settings.activeProfile().isCanvasSnapToCenter());
        var combo = all(shell.root(), javax.swing.JComboBox.class).get(0);
        assertEquals(2, combo.getItemCount());
    }

    @Test
    void theStripListIsRebuiltWhenTheSceneChangesAndLeavesNothingBehind() throws Exception {
        var shell = install(STRIPS);
        int pulledBefore = shell.runtime().pulledCount();
        var cabinet = model.getCabinetTypes().get(0);
        SwingUtilities.invokeAndWait(() -> model.addScreen("Floor", cabinet.getId(), 1, 3, 0, 0));
        flush();
        assertEquals(3, all(shell.root(), JToggleButton.class).stream().filter(b -> b.getText().matches("(Left desk|Right desk|Floor)")).count());
        assertTrue(shell.runtime().pulledCount() > pulledBefore, "the new strip reads its own values");
        // removing a screen drops its readers: the count goes back
        var floor = model.getCurrentScene().getScreens().stream().filter(s -> s.getName().equals("Floor")).findFirst().orElseThrow();
        SwingUtilities.invokeAndWait(() -> model.deleteScreen(floor));
        flush();
        assertEquals(pulledBefore, shell.runtime().pulledCount(), "old subscriptions are released with the old strips");
    }

    @Test
    void aValueOfAVanishedObjectReadsAsNothing() throws Exception {
        var shell = install("{\"type\":\"column\",\"children\":[{\"type\":\"value\",\"params\":{\"param\":\"screen.power\","
                + "\"of\":\"'no-such-screen'\",\"text\":\"P {value}\"}}]}");
        assertTrue(labels(shell.root()).contains("P -"));
    }

    @Test
    void anUnknownParameterShowsADashAndNeverWrites() throws Exception {
        var shell = install("{\"type\":\"column\",\"children\":[{\"type\":\"value\",\"params\":{\"param\":\"nothing.here\"}},"
                + "{\"type\":\"field\",\"params\":{\"param\":\"nothing.here\"}}]}");
        assertTrue(labels(shell.root()).contains("-"));
        var spinner = all(shell.root(), JSpinner.class).get(0);
        assertFalse(spinner.isEnabled());
        assertNotNull(spinner);
    }

    private static Container unused(Container c) { return c; }
    private static JPanel unusedPanel() { return new JPanel(new BorderLayout()); }
}
