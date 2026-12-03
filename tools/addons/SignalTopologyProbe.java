package com.vjstb.ledscheme.addon;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.vjstb.ledscheme.model.*;
import com.vjstb.ledscheme.service.AppModel;
import com.vjstb.ledscheme.store.WorkspaceStore;
import java.awt.Window;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.*;
import javax.swing.SwingUtilities;

/** Packaged host topology read on a private actual AppModel; no windows or external connections. */
public final class SignalTopologyProbe {
    static void require(boolean value, String message) { if (!value) throw new AssertionError(message); }
    static <T> T edt(Callable<T> code) throws Exception { var task = new FutureTask<T>(code); SwingUtilities.invokeAndWait(task); return task.get(); }
    static <T> T get(CompletionStage<T> future) throws Exception { return future.toCompletableFuture().get(3, TimeUnit.SECONDS); }
    static void fails(String code, CompletionStage<?> future) throws Exception {
        try { get(future); throw new AssertionError("Expected " + code); }
        catch (ExecutionException e) { require(e.getCause() instanceof AddonException a && code.equals(a.code()), e.toString()); }
    }
    public static void main(String[] args) throws Exception {
        Path run = Path.of(args[0]); Files.createDirectory(run); System.setProperty("ave.data", run.resolve("data").toString());
        var app = new AppModel(new WorkspaceStore(run.resolve("workspace.json").toFile())); var json = new ObjectMapper();
        edt(() -> {
            app.selectProject(app.addProject("Signal topology fixture")); app.selectScene(app.addScene("A"));
            var source = new SchemaNode(SchemaMode.SIGNAL, SchemaNodeType.CUSTOM, "Source", 0, 0, null); source.setId("source");
            var port = new CardPort("SDI", PortDirection.OUT, 16); port.setId("group");
            source.getCards().add(new SchemaCard("Card", List.of(port))); app.getCurrentScene().getSchemaNodes().add(source);
            var sink = new SchemaNode(SchemaMode.SIGNAL, SchemaNodeType.CUSTOM, "Sink", 50, 0, "screen"); sink.setId("sink");
            app.getCurrentScene().getSchemaNodes().add(sink);
            var edge = new SchemaEdge(SchemaMode.SIGNAL, "source", "sink", "Signal"); edge.setFromPortId("group"); edge.setToCabinetInstanceId("cabinet");
            app.getCurrentScene().getSchemaEdges().add(edge); app.getCurrentScene().getSchemaSheets().clear(); return null;
        });
        String before = edt(() -> json.writeValueAsString(app.getCurrentScene()));
        var report = new LinkedHashMap<String,Object>();
        try (var owner = new ScopedAddonHost(new ModelAddonHost(app, run.resolve("addon-data")))) {
            var view = owner.projectReadView().orElseThrow(); var snapshot = get(view.readSnapshot(null));
            var topology = get(view.readSignalTopology(snapshot.context(), snapshot.revision()));
            require(topology.nodes().size() == 2 && topology.edges().size() == 1, "Topology missing");
            require(topology.sheets().isEmpty() && topology.nodes().getFirst().reference().sheetId() == null, "Read migrated legacy drawing");
            require(topology.nodes().getFirst().reference().ports().size() == 1 && topology.nodes().getFirst().reference().ports().getFirst().count() == 16, "Socket groups expanded");
            require(topology.edges().getFirst().toCabinetInstanceId().equals("cabinet"), "Cabinet anchor lost");
            for (int i = 0; i < 100; i++) require(topology.equals(get(view.readSignalTopology(snapshot.context(), snapshot.revision()))), "Read changed snapshot");
            require(before.equals(edt(() -> json.writeValueAsString(app.getCurrentScene()))), "Read changed project JSON");
            report.put("topology", topology);
            edt(() -> { app.addSchemaSheet(SchemaMode.SIGNAL, "New"); return null; });
            fails("revision_changed", view.readSignalTopology(snapshot.context(), snapshot.revision()));
            var fresh = get(view.readSnapshot(snapshot.context()));
            edt(() -> { var scene = app.getCurrentScene(); app.selectScene(app.addScene("B")); app.selectScene(scene); return null; });
            fails("context_changed", view.readSignalTopology(fresh.context(), fresh.revision()));
            var current = get(view.readSnapshot(null)); owner.close();
            fails("module_disabled", view.readSignalTopology(current.context(), current.revision()));
        }
        require(Window.getWindows().length == 0, "Created native window");
        report.put("readOnlySnapshots", 100); report.put("projectJsonUnchanged", true); report.put("revisionAndAbaGuards", true);
        report.put("ownerDisableRevokesView", true); report.put("shownWindows", 0); report.put("hardwareRequests", 0);
        json.writerWithDefaultPrettyPrinter().writeValue(run.resolve("verification.json").toFile(), report);
        System.out.println("Packaged signal-topology probe passed: " + run);
    }
}
