package com.vjstb.ledscheme.addon;

import com.vjstb.ledscheme.model.*;
import com.vjstb.ledscheme.service.AppModel;
import com.vjstb.ledscheme.store.WorkspaceStore;
import java.nio.file.Path;
import java.util.*;
import java.util.concurrent.*;
import java.util.function.Consumer;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import static com.vjstb.ledscheme.addon.ProjectReadView.*;
import static com.vjstb.ledscheme.addon.ProjectReadViewTest.*;
import static org.junit.jupiter.api.Assertions.*;

/** A read capability must neither migrate legacy drawings nor attach stale signal results to another scene. */
class ModelSignalTopologyTest {
    @TempDir Path temp;
    AppModel model() throws Exception {
        var app = new AppModel(new WorkspaceStore(temp.resolve("workspace.json").toFile()));
        edt(() -> {
            app.selectProject(app.addProject("Project")); app.selectScene(app.addScene("A"));
            var source = new SchemaNode(SchemaMode.SIGNAL, SchemaNodeType.CUSTOM, "Source", 0, 0, null); source.setId("source");
            var port = new CardPort("RJ45", PortDirection.OUT, Integer.MAX_VALUE); port.setId("group"); port.setRole(null);
            source.getCards().add(new SchemaCard("Card", List.of(port))); app.getCurrentScene().getSchemaNodes().add(source);
            var sink = new SchemaNode(SchemaMode.SIGNAL, SchemaNodeType.CUSTOM, "Sink", 50, 0, "screen"); sink.setId("sink");
            app.getCurrentScene().getSchemaNodes().add(sink);
            app.getCurrentScene().getSchemaNodes().add(new SchemaNode(SchemaMode.POWER, SchemaNodeType.CUSTOM, "Power", 0, 0, null));
            var edge = new SchemaEdge(SchemaMode.SIGNAL, source.getId(), sink.getId(), "Cable"); edge.setId("edge");
            edge.setFromPortId("group"); edge.setToCabinetInstanceId("cabinet"); edge.setWireCount(2); edge.setLengthM(20.0);
            app.getCurrentScene().getSchemaEdges().add(edge);
            app.getCurrentScene().getSchemaEdges().add(new SchemaEdge(SchemaMode.POWER, "source", "sink", "Power"));
        });
        return app;
    }
    static SignalTopology topology(ProjectReadView view, Snapshot s) throws Exception {
        return view.readSignalTopology(s.context(), s.revision()).toCompletableFuture().get(3, TimeUnit.SECONDS);
    }
    @Test void copiesSignalOnlyWithoutExpandingGroupsOrInferringNetworkRole() throws Exception {
        var app = model(); try (var view = new ModelProjectReadView(app)) {
            var s = read(view, null); var t = topology(view, s);
            assertEquals(2, t.nodes().size()); assertEquals(1, t.edges().size());
            var group = t.nodes().getFirst().reference().ports().getFirst();
            assertEquals(Integer.MAX_VALUE, group.count()); assertEquals("UNKNOWN", group.role()); assertEquals("RJ45", group.connector());
            assertEquals("group", t.edges().getFirst().fromPortId()); assertNull(t.edges().getFirst().toPortId());
            assertEquals("cabinet", t.edges().getFirst().toCabinetInstanceId()); assertEquals("screen", t.nodes().get(1).screenId());
            assertEquals(2, t.edges().getFirst().wireCount()); assertEquals(20.0, t.edges().getFirst().lengthM());
        }
    }
    @Test void legacySheetsAndDanglingLinksAreNotRepairedByReads() throws Exception {
        var app = model(); edt(() -> {
            app.getCurrentScene().getSchemaSheets().clear();
            var edge = app.getCurrentScene().getSchemaEdges().getFirst(); edge.setToNodeId("missing"); edge.setToPortId("missing-group"); edge.setSheetId("missing-sheet");
        });
        try (var view = new ModelProjectReadView(app)) {
            var before = read(view, null); var t = topology(view, before);
            assertTrue(t.sheets().isEmpty()); assertNull(t.nodes().getFirst().reference().sheetId());
            assertEquals("missing-sheet", t.edges().getFirst().sheetId()); assertEquals("missing", t.edges().getFirst().toNodeId());
            assertEquals("missing-group", t.edges().getFirst().toPortId());
            for (int i = 0; i < 10; i++) assertEquals(t, topology(view, before));
            assertEquals(before, read(view, before.context())); assertTrue(app.getCurrentScene().getSchemaSheets().isEmpty());
        }
    }
    @Test void immutableSnapshotDoesNotShareMutableProjectCollections() throws Exception {
        var app = model(); try (var view = new ModelProjectReadView(app)) {
            var s = read(view, null); var t = topology(view, s);
            assertThrows(UnsupportedOperationException.class, () -> t.nodes().clear());
            assertThrows(UnsupportedOperationException.class, () -> t.edges().clear());
            assertThrows(UnsupportedOperationException.class, () -> t.nodes().getFirst().reference().ports().clear());
            edt(() -> { app.getCurrentScene().getSchemaNodes().getFirst().setLabel("Changed"); app.getCurrentScene().getSchemaEdges().getFirst().setLabel("Changed"); });
            assertEquals("Source", t.nodes().getFirst().reference().label()); assertEquals("Cable", t.edges().getFirst().label());
        }
    }
    @Test void refusesStaleRevisionAndSceneAba() throws Exception {
        var app = model(); try (var view = new ModelProjectReadView(app)) {
            var s = read(view, null); edt(() -> app.addSchemaSheet(SchemaMode.SIGNAL, "New"));
            fails("revision_changed", view.readSignalTopology(s.context(), s.revision()));
            // The explicit add operation also creates the first sheet for pre-sheet legacy nodes.
            var fresh = read(view, s.context()); assertEquals(2, topology(view, fresh).sheets().size());
            assertTrue(topology(view, fresh).sheets().stream().anyMatch(sheet -> "New".equals(sheet.name())));
            var scene = app.getCurrentScene(); edt(() -> { app.selectScene(app.addScene("B")); app.selectScene(scene); });
            fails("context_changed", view.readSignalTopology(fresh.context(), fresh.revision()));
        }
    }
    @Test void requiresInitialSnapshotAndRevokesClosedReads() throws Exception {
        var app = model(); var view = new ModelProjectReadView(app);
        try {
            fails("invalid_context", view.readSignalTopology(null, 1)); var s = read(view, null);
            fails("invalid_context", view.readSignalTopology(s.context(), 0)); view.close();
            fails("host_closed", view.readSignalTopology(s.context(), s.revision()));
        } finally { view.close(); }
    }
    @Test void ownerDisableRevokesNewCapabilityAndPendingRead() throws Exception {
        var app = model(); var host = new ScopedAddonHost(new ModelAddonHost(app, temp));
        var entered = new CountDownLatch(1); var release = new CountDownLatch(1);
        try {
            var view = host.projectReadView().orElseThrow(); var s = read(view, null); assertEquals(1, topology(view, s).edges().size());
            javax.swing.SwingUtilities.invokeLater(() -> { entered.countDown(); try { release.await(); } catch (InterruptedException e) { Thread.currentThread().interrupt(); } });
            assertTrue(entered.await(2, TimeUnit.SECONDS)); var pending = view.readSignalTopology(s.context(), s.revision()); host.close(); release.countDown();
            var error = assertThrows(ExecutionException.class, () -> pending.toCompletableFuture().get(3, TimeUnit.SECONDS));
            assertInstanceOf(AddonException.class, error.getCause());
            fails("module_disabled", view.readSignalTopology(s.context(), s.revision()));
        } finally { release.countDown(); host.close(); }
    }
    @Test void oversizedProjectionFailsWithoutPartialSuccess() throws Exception {
        var app = model(); var context = new Context("fixture", 1); var project = new AddonHost.ProjectContext("p", "P", "s", "S");
        edt(() -> {
            var scene = app.getCurrentScene(); var edge = scene.getSchemaEdges().getFirst();
            scene.getSchemaEdges().clear(); scene.getSchemaEdges().addAll(Collections.nCopies(ModelSignalTopology.MAX_EDGES + 1, edge));
            var error = assertThrows(AddonException.class, () -> ModelSignalTopology.read(context, 1, project, scene));
            assertEquals("signal_topology_limit", error.code()); assertEquals(ModelSignalTopology.MAX_EDGES + 1, scene.getSchemaEdges().size());
        });
    }
    @Test void defaultMethodPreservesOlderViewImplementations() throws Exception {
        ProjectReadView old = new ProjectReadView() {
            public CompletionStage<Snapshot> readSnapshot(Context expected) { return CompletableFuture.failedFuture(new UnsupportedOperationException()); }
            public AutoCloseable subscribeInvalidations(Consumer<Invalidation> callback) { return () -> {}; }
            public void close() {}
        };
        fails("signal_topology_unavailable", old.readSignalTopology(new Context("old", 1), 1));
    }
}
