import com.fasterxml.jackson.databind.ObjectMapper;
import com.vjstb.ledscheme.addon.*;
import com.vjstb.ledscheme.addon.ProjectReadView.*;
import com.vjstb.ledscheme.service.VideoTimingCalc;
import java.awt.*;
import java.lang.reflect.Proxy;
import java.nio.file.*;
import java.util.*;
import java.util.List;
import java.util.concurrent.*;
import java.util.function.Consumer;
import javax.swing.*;

/** Host-only installed package route acceptance, with deterministic project data and offscreen panels. */
public final class SignalRouteUiProbe {
    static final class Host implements AddonHost, ProjectReadView {
        SignalTopology topology; Consumer<Invalidation> callback; int opens, subscriptions, closes, unsubscribes;
        Host() {
            var nodes = new ArrayList<SignalNode>();
            for (String id : List.of("Source", "Processor", "Display")) nodes.add(new SignalNode(new DeviceReference("schemaNode", id, id, null, null,
                    "sheet", id, "CUSTOM", List.of(new PortGroup("in", "card", "Card A", "HDMI", "IN", "SIGNAL", 1),
                    new PortGroup("out", "card", "Card A", "HDMI", "OUT", "SIGNAL", 1)), List.of()), null));
            topology = new SignalTopology(new Context("package-probe", 1), 1, new ProjectContext("p", "Fixture project", "s", "Fixture scene"),
                    List.of(new Sheet("sheet", "Signal / Сигнал", "SIGNAL")), nodes, List.of(
                    new SignalEdge("a", "sheet", "Source", "Processor", "out", "in", null, null, "HDMI 1", 1, "HDMI", 2.0),
                    new SignalEdge("b", "sheet", "Processor", "Display", "out", "in", null, null, "HDMI 2", 1, "HDMI", 3.0)));
        }
        public Optional<ProjectReadView> projectReadView() { opens++; return Optional.of(this); }
        public CompletionStage<Snapshot> readSnapshot(Context expected) { return CompletableFuture.completedFuture(new Snapshot(topology.context(), topology.revision(), topology.project(), topology.sheets())); }
        public CompletionStage<SignalTopology> readSignalTopology(Context c, long r) { return CompletableFuture.completedFuture(topology); }
        public AutoCloseable subscribeInvalidations(Consumer<Invalidation> callback) { this.callback = callback; subscriptions++; return () -> unsubscribes++; }
        public void close() { closes++; }
        public Path dataDirectory() { throw new AssertionError("Route must not create data files"); }
        public ProjectContext currentProject() { throw new AssertionError("Use project view"); }
        public List<DemandSource> demandSources() { return List.of(); }
        public DemandSnapshot readDemand(String id) { throw new AssertionError(); }
    }
    static void require(boolean value, String message) { SignalInspectorUiProbe.require(value, message); }
    static <T> T edt(Callable<T> code) throws Exception { return SignalInspectorUiProbe.edt(code); }
    static Component find(Container p, String name) { return Objects.requireNonNull(SignalInspectorUiProbe.find(p, name), name); }
    static void click(Container p, String name) { ((JButton) find(p, name)).doClick(0); }
    static void select(Container p, int i) { ((JTable) find(p, "routeEndpoints")).setRowSelectionInterval(i, i); }
    static void drain() throws Exception { for (int i = 0; i < 8; i++) edt(() -> null); }
    static String outcome(Object route) throws Exception { Object r = route.getClass().getMethod("result").invoke(route); return r.getClass().getMethod("outcome").invoke(r).toString(); }
    public static void main(String[] args) throws Exception {
        Path bundle = Path.of(args[0]), run = Path.of(args[1]), input = Path.of(args[2]); Files.createDirectory(run);
        System.setProperty("ave.app", run.resolve("app").toString()); System.setProperty("ave.data", run.resolve("data").toString());
        SignalInspectorUiProbe.absent("com.vjstb.ledscheme.signalui.SignalPanel");
        Path addons = run.resolve("addons"); PackageInstaller.install(addons, List.of(new PackageInstaller.Input(bundle.resolve("signal-inspector-0.0.0-any-any.zip"), bundle.resolve("signal-inspector.asset.json"))));
        var host = new Host(); Path jar;
        try (var manager = AddonManager.load(addons, id -> host)) {
            require(manager.problems().isEmpty(), manager.problems().toString()); var installed = manager.installed().getFirst(); jar = installed.jar();
            var loader = installed.instance().getClass().getClassLoader(); Class<?> panelType = Class.forName("com.vjstb.ledscheme.signalui.SignalPanel", true, loader);
            Class<?> fileDialog = Class.forName("com.vjstb.ledscheme.signalui.SignalPanel$FileDialog", true, loader);
            Class<?> outputDialog = Class.forName("com.vjstb.ledscheme.signalui.SignalRoutePanel$OutputDialog", true, loader);
            var hostField = installed.instance().getClass().getDeclaredField("host"); hostField.setAccessible(true); var scoped = (AddonHost) hostField.get(installed.instance());
            Object output = Proxy.newProxyInstance(loader, new Class<?>[]{outputDialog}, (proxy, method, params) -> {
                if (!method.getName().equals("choose")) throw new AssertionError(method.getName());
                Object initial = params[1], format = initial.getClass().getMethod("format").invoke(initial);
                var timing = VideoTimingCalc.compute(VideoTimingCalc.Standard.CUSTOM, new VideoTimingCalc.Input(1920,1080,50,false,false,false,280,45));
                return initial.getClass().getConstructor(VideoTimingCalc.Timing.class, format.getClass()).newInstance(timing, format);
            });
            edt(() -> { UIManager.setLookAndFeel("com.formdev.flatlaf.FlatLightLaf"); return null; });
            JPanel panel = edt(() -> (JPanel) panelType.getConstructor(Locale.class,fileDialog,AddonHost.class,outputDialog).newInstance(Locale.forLanguageTag("ru"),null,scoped,output));
            try {
                require(host.opens == 0 && SignalInspectorUiProbe.workers() == 0 && Window.getWindows().length == 0, "Initial tab not idle");
                edt(() -> { ((JTabbedPane) find(panel,"signalTabs")).setSelectedIndex(1); return null; }); drain();
                require(host.opens == 1 && host.subscriptions == 1, "Route did not own exactly one project view");
                edt(() -> { panelType.getMethod("load",Path.class).invoke(panel,input); return null; }); SignalInspectorUiProbe.settle(panel);
                Object route = edt(() -> panelType.getMethod("route").invoke(panel));
                edt(() -> {
                    for (int i = 0; i < 2; i++) { ((JComboBox<?>) find(panel,"routeEdge")).setSelectedIndex(i); click(panel,"routeAdd"); }
                    require(((JTable) find(panel,"routeEndpoints")).getRowCount() == 4, "Missing device input/output");
                    click(panel,"routeCalculate"); require(outcome(route).equals("INSUFFICIENT_DATA"),"Unknown route became green");
                    for (int i = 0; i < 4; i++) { select(panel,i); click(panel,"routeBind"); if (i < 3) click(panel,"routePass"); }
                    select(panel,1); click(panel,"routeOutput");
                    require(((JButton) find(panel,"routeOutput")).isEnabled(),"Output control unavailable");
                    // Return to the plan after the preceding calculation.
                    ((JTabbedPane) find(panel,"routePlanTabs")).setSelectedIndex(0); return null;
                });
                SignalInspectorUiProbe.render(panel,1040,710,run.resolve("ru-light-route.png"));
                SignalInspectorUiProbe.render(panel,900,640,run.resolve("ru-light-route-min.png"));
                edt(() -> { var table = (JTable) find(panel,"routeEndpoints"); require(table.getParent().getHeight() >= table.getRowHeight() * 3,
                        "Endpoint viewport hides the route at minimum window size: " + table.getParent().getHeight()); return null; });
                edt(() -> { click(panel,"routeCalculate"); require(outcome(route).equals("WITHIN_KNOWN_LIMITS"),"Assigned route failed"); return null; });
                SignalInspectorUiProbe.render(panel,1040,710,run.resolve("ru-light-results.png"));
                edt(() -> { ((JTextField) find((Container) find(panel,"routeSource"),"width")).setText("1921"); click(panel,"routeCalculate");
                    require(outcome(route).equals("NOT_SUPPORTED"),"Known violation disappeared after output conversion");
                    UIManager.setLookAndFeel("com.formdev.flatlaf.FlatDarkLaf"); SwingUtilities.updateComponentTreeUI(panel); return null; });
                SignalInspectorUiProbe.render(panel,900,640,run.resolve("ru-dark-limit.png"));
                edt(() -> { var old = host.topology; host.topology = new SignalTopology(old.context(),2,old.project(),old.sheets(),old.nodes(),old.edges());
                    host.callback.accept(new Invalidation(old.context(),2));
                    require(route.getClass().getMethod("result").invoke(route) == null,"Stale result retained"); return null; }); drain();
                require(edt(() -> ((JTable) find(panel,"routeEndpoints")).getRowCount()) == 0,"Invalidation retained assignments");
            } finally { edt(() -> { ((AutoCloseable) panel).close(); return null; }); }
            require(host.closes == 1 && host.unsubscribes == 1,"Close leaked project view");
            JPanel english = edt(() -> (JPanel) panelType.getConstructor(Locale.class,fileDialog,AddonHost.class,outputDialog).newInstance(Locale.ENGLISH,null,scoped,output));
            try { edt(() -> { ((JTabbedPane) find(english,"signalTabs")).setSelectedIndex(1); return null; }); drain();
                SignalInspectorUiProbe.render(english,900,640,run.resolve("en-dark-route.png"));
            } finally { edt(() -> { ((AutoCloseable) english).close(); return null; }); }
            require(manager.disable("signal-inspector"),"Disable failed");
        }
        require(host.closes == 2 && host.unsubscribes == 2,"Lifecycle count mismatch");
        require(SignalInspectorUiProbe.workers() == 0 && Window.getWindows().length == 0,"Worker/window leak");
        for (Path source : List.of(jar,jar.resolveSibling("signal-inspector.jar"))) { Path moved=source.resolveSibling(source.getFileName()+".closed"); Files.move(source,moved); Files.move(moved,source); }
        var report = new LinkedHashMap<String,Object>(); report.put("hostOnlyClasspath",true); report.put("initialProjectReads",0); report.put("threeOutcomes",true);
        report.put("explicitProcessorOutput",true); report.put("invalidationClearsDraft",true); report.put("viewsClosed",host.closes); report.put("subscriptionsClosed",host.unsubscribes);
        report.put("windowsCreated",Window.getWindows().length); report.put("workersAfterClose",SignalInspectorUiProbe.workers()); report.put("jarRelease",true);
        report.put("liveWindowAcceptance",false); report.put("renders",List.of("ru-light-route.png","ru-light-route-min.png","ru-light-results.png","ru-dark-limit.png","en-dark-route.png"));
        new ObjectMapper().writerWithDefaultPrettyPrinter().writeValue(run.resolve("verification.json").toFile(),report);
        System.out.println(new ObjectMapper().writeValueAsString(report));
    }
}
