package com.vjstb.ledscheme.signalui;

import com.vjstb.ledscheme.addon.*;
import com.vjstb.ledscheme.addon.ProjectReadView.*;
import com.vjstb.ledscheme.devicesignal.CapabilityProfileJson;
import com.vjstb.ledscheme.devicesignal.SignalInspector.*;
import com.vjstb.ledscheme.service.VideoTimingCalc;
import java.awt.*;
import java.nio.file.*;
import java.util.*;
import java.util.List;
import java.util.concurrent.*;
import java.util.function.Consumer;
import javax.swing.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.io.TempDir;
import static org.junit.jupiter.api.Assertions.*;
import static com.vjstb.ledscheme.signalui.SignalPanelTest.edt;
import static com.vjstb.ledscheme.signalui.SignalPanelTest.find;

/** Real controls, asynchronous project updates, explicit assignments and output changes. No desktop interaction. */
class SignalRoutePanelTest {
    @TempDir Path temp;
    final List<SignalPanel> panels = new ArrayList<>();
    static final class Host implements AddonHost, ProjectReadView {
        SignalTopology topology = fixture(); Consumer<Invalidation> callback; int opens, closes, subscriptions, unsubscribes;
        public Optional<ProjectReadView> projectReadView() { opens++; return Optional.of(this); }
        public CompletionStage<Snapshot> readSnapshot(Context expected) { return CompletableFuture.completedFuture(new Snapshot(topology.context(), topology.revision(), topology.project(), topology.sheets())); }
        public CompletionStage<SignalTopology> readSignalTopology(Context context, long revision) { return CompletableFuture.completedFuture(topology); }
        public AutoCloseable subscribeInvalidations(Consumer<Invalidation> callback) { this.callback = callback; subscriptions++; return () -> unsubscribes++; }
        public void close() { closes++; }
        public Path dataDirectory() { throw new AssertionError("No storage"); }
        public ProjectContext currentProject() { throw new AssertionError("Use async view"); }
        public List<DemandSource> demandSources() { throw new AssertionError(); }
        public DemandSnapshot readDemand(String id) { throw new AssertionError(); }
    }
    static SignalTopology fixture() {
        var nodes = new ArrayList<SignalNode>();
        for (String id : List.of("A", "B", "C")) nodes.add(new SignalNode(new DeviceReference("schemaNode", id, id, null, null, "sheet", id, "CUSTOM",
                List.of(new PortGroup("in", "card", "Card", "HDMI", "IN", "SIGNAL", 1), new PortGroup("out", "card", "Card", "HDMI", "OUT", "SIGNAL", 1)), List.of()), null));
        return new SignalTopology(new Context("fixture", 1), 1, new AddonHost.ProjectContext("p", "Project", "s", "Scene"),
                List.of(new Sheet("sheet", "Signal", "SIGNAL")), nodes, List.of(
                new SignalEdge("ab", "sheet", "A", "B", "out", "in", null, null, "First", 1, "HDMI", 2.0),
                new SignalEdge("bc", "sheet", "B", "C", "out", "in", null, null, "Second", 1, "HDMI", 2.0)));
    }
    static Signal signal(double hz) { return new Signal(VideoTimingCalc.compute(VideoTimingCalc.Standard.CUSTOM,
            new VideoTimingCalc.Input(1920, 1080, hz, false, false, false, 280, 45)), new Format(VideoTimingCalc.ColorFormat.RGB_444, 8, Scan.PROGRESSIVE)); }
    static Profile profile(double maxHz) {
        var original = SignalPanelTest.fixture(); var mode = original.formats().values().iterator().next(); var ranges = new EnumMap<Metric,Range>(Metric.class);
        ranges.putAll(mode.ranges()); ranges.put(Metric.REFRESH_HZ, new Range(24, maxHz, original.formatEvidence()));
        return new Profile(original.scope(), Map.of(signal(60).format(), new ModeLimits(ranges, mode.timingPolicy(), mode.payloadBudget())), false, original.formatEvidence());
    }
    SignalPanel panel(Host host, SignalRoutePanel.OutputDialog output) throws Exception {
        SignalPanel p = edt(() -> new SignalPanel(Locale.ENGLISH, owner -> null, host, output)); panels.add(p); return p;
    }
    static void drain() throws Exception { for (int i = 0; i < 6; i++) edt(() -> null); }
    static void activate(SignalPanel p) throws Exception { edt(() -> { ((JTabbedPane) find(p, "signalTabs")).setSelectedIndex(1); return null; }); drain(); }
    void load(SignalPanel p, double hz) throws Exception {
        Path path = temp.resolve("profile-" + hz + ".json"); Files.write(path, CapabilityProfileJson.encode(profile(hz)));
        edt(() -> { p.load(path); return null; }); SignalPanelTest.settle(p);
    }
    static JButton button(Container p, String name) { return (JButton) Objects.requireNonNull(find(p, name), name); }
    static void click(Container p, String name) { button(p, name).doClick(0); }
    static JTable endpoints(SignalPanel p) { return (JTable) find(p, "routeEndpoints"); }
    static void select(SignalPanel p, int i) { endpoints(p).setRowSelectionInterval(i, i); }
    static void add(SignalPanel p, int index) { ((JComboBox<?>) find(p, "routeEdge")).setSelectedIndex(index); click(p, "routeAdd"); }
    static void setup(SignalPanel p) { add(p, 0); add(p, 1); for (int i = 0; i < 4; i++) { select(p, i); click(p, "routeBind"); if (i < 3) click(p, "routePass"); } }
    @AfterEach void close() throws Exception { edt(() -> { panels.forEach(SignalPanel::close); return null; }); }

    @Test void routeTabIsLazyAndClosingReleasesExactlyOneView() throws Exception {
        var host = new Host(); var p = panel(host, null); assertEquals(0, host.opens);
        activate(p); assertEquals(1, host.opens); assertEquals(1, host.subscriptions);
        edt(() -> { p.close(); p.close(); return null; }); assertEquals(1, host.closes); assertEquals(1, host.unsubscribes);
    }
    @Test void allThreeOutcomesNeedExplicitProfilesAndTransfers() throws Exception {
        var p = panel(new Host(), null); activate(p); load(p, 60);
        edt(() -> {
            add(p, 0); add(p, 1); click(p, "routeCalculate"); assertEquals(Outcome.INSUFFICIENT_DATA, p.route().result().outcome());
            for (int i = 0; i < 4; i++) { select(p, i); click(p, "routeBind"); if (i < 3) click(p, "routePass"); }
            click(p, "routeCalculate"); assertEquals(Outcome.WITHIN_KNOWN_LIMITS, p.route().result().outcome());
            ((JTextField) find((Container) find(p, "routeSource"), "width")).setText("1921"); assertNull(p.route().result());
            click(p, "routeCalculate"); assertEquals(Outcome.NOT_SUPPORTED, p.route().result().outcome()); return null;
        });
    }
    @Test void processorOutputChangesDownstreamTimingAndUndoRestoresIt() throws Exception {
        var p = panel(new Host(), (owner, initial, locale, text) -> signal(50)); activate(p); load(p, 60);
        edt(() -> { setup(p); select(p, 1); click(p, "routeOutput"); return null; }); load(p, 50);
        edt(() -> {
            for (int i : List.of(2, 3)) { select(p, i); click(p, "routeBind"); }
            assertEquals(60, p.route().selections().getFirst().profile().formats().get(signal(60).format()).ranges().get(Metric.REFRESH_HZ).maximum());
            click(p, "routeCalculate"); assertEquals(Outcome.WITHIN_KNOWN_LIMITS, p.route().result().outcome());
            select(p, 1); click(p, "routePass"); click(p, "routeCalculate"); assertEquals(Outcome.NOT_SUPPORTED, p.route().result().outcome());
            click(p, "routeUndo"); click(p, "routeCalculate"); assertEquals(Outcome.WITHIN_KNOWN_LIMITS, p.route().result().outcome());
            select(p, 0); click(p, "routeUnknown"); click(p, "routeCalculate"); assertEquals(Outcome.INSUFFICIENT_DATA, p.route().result().outcome()); return null;
        });
    }
    @Test void invalidationClearsDraftResultsAndUndoBeforeAnotherSceneArrives() throws Exception {
        var host = new Host(); var p = panel(host, null); activate(p); load(p, 60);
        edt(() -> { setup(p); click(p, "routeCalculate");
            var old = host.topology; host.topology = new SignalTopology(new Context("fixture", 2), 2,
                    new AddonHost.ProjectContext("p", "Project", "s2", "Other scene"), old.sheets(), old.nodes(), old.edges());
            host.callback.accept(new Invalidation(host.topology.context(), 2));
            assertNull(p.route().result()); assertTrue(p.route().selections().isEmpty()); assertFalse(button(p, "routeUndo").isEnabled()); return null;
        }); drain();
        edt(() -> { assertEquals(2, p.route().topology().context().generation()); assertEquals(0, endpoints(p).getRowCount()); click(p, "routeUndo"); assertTrue(p.route().selections().isEmpty()); return null; });
    }
    @Test void rejectedConnectionDoesNotChangeDraftAndRemovingTailClearsNewSinkTransfer() throws Exception {
        var p = panel(new Host(), null); activate(p); load(p, 60);
        edt(() -> {
            setup(p); var before = p.route().selections(); add(p, 0); assertEquals(before, p.route().selections());
            assertTrue(((JTextArea) find(p, "routeStatus")).getText().contains("already"));
            click(p, "routeRemove"); assertEquals(2, endpoints(p).getRowCount()); assertEquals(Forwarding.UNKNOWN, p.route().selections().getLast().transfer().forwarding());
            click(p, "routeUndo"); assertEquals(before, p.route().selections());
            click(p, "routeClear"); assertTrue(p.route().selections().isEmpty()); click(p, "routeUndo"); assertEquals(before, p.route().selections());
            click(p, "routeClear"); add(p, 1); add(p, 0); assertEquals(2, endpoints(p).getRowCount());
            assertTrue(((JTextArea) find(p, "routeStatus")).getText().contains("last device")); return null;
        });
    }
    @Test void cancellationDoesNotCreateAnUndoEntryAndOutputIsOnlyForProcessor() throws Exception {
        var p = panel(new Host(), (owner, initial, locale, text) -> null); activate(p); load(p, 60);
        edt(() -> {
            setup(p); var before = p.route().selections(); select(p, 0); assertFalse(button(p, "routeOutput").isEnabled());
            select(p, 3); assertFalse(button(p, "routeOutput").isEnabled()); assertFalse(button(p, "routePass").isEnabled());
            select(p, 1); assertTrue(button(p, "routeOutput").isEnabled()); click(p, "routeOutput"); assertEquals(before, p.route().selections());
            click(p, "routeUndo"); assertNull(p.route().selections().getLast().profile()); return null;
        });
    }
    @Test void socketExpressionsRejectFractionsAndOutOfRangeSocketStaysUnknown() throws Exception {
        var p = panel(new Host(), null); activate(p); load(p, 60);
        edt(() -> {
            var start = (JTextField) find(p, "routeStart"); start.setText("1/2"); add(p, 0); assertTrue(p.route().selections().isEmpty());
            start.setText("1+1"); setup(p); click(p, "routeCalculate"); assertEquals(Outcome.INSUFFICIENT_DATA, p.route().result().outcome());
            assertTrue(p.route().result().findings().stream().anyMatch(f -> f.field().endsWith("/socket"))); return null;
        });
    }
    @Test void reversedHopUsesStartAndEndInTraversalOrder() throws Exception {
        var host = new Host(); var old = host.topology; var edges = new ArrayList<>(old.edges()); var e = edges.getFirst();
        edges.set(0, new SignalEdge(e.id(), e.sheetId(), "B", "A", "in", "out", null, null, e.label(), 1, "HDMI", 2.0));
        host.topology = new SignalTopology(old.context(), old.revision(), old.project(), old.sheets(), old.nodes(), edges);
        var p = panel(host, null); activate(p);
        edt(() -> { ((JCheckBox) find(p, "routeReverse")).setSelected(true); add(p, 0);
            ((JCheckBox) find(p, "routeReverse")).setSelected(false); add(p, 1);
            assertEquals(List.of("A", "B", "B", "C"), p.route().selections().stream().map(s -> s.endpoint().nodeId()).toList()); return null; });
    }
    @Test void copiedCvtOutputKeepsExactClockUntilEdited() throws Exception {
        edt(() -> {
            var p = new SignalPanel(Locale.ENGLISH); panels.add(p);
            var form = new SignalTimingForm(Locale.ENGLISH, p::text, () -> {});
            var source = new Signal(VideoTimingCalc.compute(VideoTimingCalc.Standard.CVT_RB,
                    new VideoTimingCalc.Input(1920, 1080, 59.94, false, false, false, 0, 0)), signal(60).format());
            form.setSignal(source); assertSame(source, form.readSignal());
            ((JTextField) find(form, "refresh")).setText("50"); assertNotEquals(source, form.readSignal()); assertEquals(50, form.readSignal().timing().vFreqHz()); form.close(); return null;
        });
    }
    @Test void outputEditorCannotApplyAfterProjectInvalidationDuringModalLoop() throws Exception {
        var host = new Host(); var p = panel(host, (owner, initial, locale, text) -> {
            host.callback.accept(new Invalidation(host.topology.context(), 2)); return signal(50);
        }); activate(p); load(p, 60);
        edt(() -> { setup(p); select(p, 1); click(p, "routeOutput"); assertTrue(p.route().selections().isEmpty()); assertNull(p.route().result()); return null; });
    }
    @Test void socketControlZReversesTypingWithoutDeletingRoute() throws Exception {
        var p = panel(new Host(), null); activate(p);
        edt(() -> { add(p, 0); var field = (JTextField) find(p, "routeStart"); field.setText("2");
            Object key = field.getInputMap().get(KeyStroke.getKeyStroke("control Z")); var action = field.getActionMap().get(key);
            action.actionPerformed(null); action.actionPerformed(null); assertEquals("1", field.getText()); assertEquals(2, p.route().selections().size()); return null; });
    }
}
