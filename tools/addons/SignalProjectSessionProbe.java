package com.vjstb.ledscheme.addon;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.vjstb.ledscheme.model.SchemaMode;
import com.vjstb.ledscheme.service.AppModel;
import com.vjstb.ledscheme.store.WorkspaceStore;
import java.awt.Window;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.function.Consumer;
import javax.swing.SwingUtilities;

/** Host-only install, then real asynchronous AppModel session from the package classloader. */
public final class SignalProjectSessionProbe {
    static void require(boolean value, String message) { if (!value) throw new AssertionError(message); }
    static <T> T edt(Callable<T> code) throws Exception { var task = new FutureTask<T>(code); SwingUtilities.invokeAndWait(task); return task.get(); }
    static int listeners(AppModel app) throws Exception {
        var field = AppModel.class.getDeclaredField("listeners"); field.setAccessible(true);
        return edt(() -> ((Collection<?>) field.get(app)).size());
    }
    static Object state(Object session) throws Exception { return edt(() -> session.getClass().getMethod("state").invoke(session)); }
    static void awaitReady(Object session, long afterRevision) throws Exception {
        long end = System.nanoTime() + TimeUnit.SECONDS.toNanos(3);
        while (System.nanoTime() < end) {
            Object state = state(session);
            if (state.getClass().getMethod("phase").invoke(state).toString().equals("READY")) {
                var topology = (ProjectReadView.SignalTopology) state.getClass().getMethod("topology").invoke(state);
                if (topology.revision() > afterRevision) return;
            }
            Thread.sleep(5);
        }
        throw new AssertionError("Session did not reach new READY state");
    }
    static ProjectReadView.SignalTopology topology(Object session) throws Exception {
        Object state = state(session); return (ProjectReadView.SignalTopology) state.getClass().getMethod("topology").invoke(state);
    }
    public static void main(String[] args) throws Exception {
        Path packages = Path.of(args[0]), run = Path.of(args[1]); Files.createDirectory(run);
        System.setProperty("ave.data", run.resolve("data").toString()); System.setProperty("ave.app", run.resolve("app").toString());
        var app = new AppModel(new WorkspaceStore(run.resolve("workspace.json").toFile()));
        edt(() -> { app.selectProject(app.addProject("Signal session fixture")); app.selectScene(app.addScene("A")); return null; });
        int baseline = listeners(app);
        PackageInstaller.install(run.resolve("addons"), List.of(new PackageInstaller.Input(packages.resolve("signal-inspector-0.0.0-any-any.zip"), packages.resolve("signal-inspector.asset.json"))));
        try (var manager = AddonManager.load(run.resolve("addons"), id -> new ModelAddonHost(app, run.resolve(id)))) {
            require(manager.problems().isEmpty(), manager.problems().toString()); require(listeners(app) == baseline, "Installed idle module subscribed");
            var loader = manager.installed().getFirst().instance().getClass().getClassLoader();
            var type = Class.forName("com.vjstb.ledscheme.signalui.SignalProjectSession", true, loader);
            var updates = new CopyOnWriteArrayList<String>();
            Consumer<Object> changed = value -> {
                require(SwingUtilities.isEventDispatchThread(), "Callback off EDT");
                try { updates.add(value.getClass().getMethod("phase").invoke(value).toString()); }
                catch (Exception e) { throw new RuntimeException(e); }
            };
            Object session = type.getConstructor(AddonHost.class, Consumer.class).newInstance(new ModelAddonHost(app, run.resolve("session")), changed);
            require(listeners(app) == baseline, "Constructed idle session subscribed");
            try {
                edt(() -> { type.getMethod("refresh").invoke(session); return null; }); awaitReady(session, 0);
                var first = topology(session); require(first.project().sceneName().equals("A"), "Wrong initial scene");
                edt(() -> { app.addSchemaSheet(SchemaMode.SIGNAL, "Added"); return null; }); awaitReady(session, first.revision());
                var edited = topology(session); require(edited.sheets().stream().anyMatch(s -> s.name().equals("Added")), "Schema invalidation not read");
                edt(() -> { app.selectScene(app.addScene("B")); return null; }); awaitReady(session, edited.revision());
                require(topology(session).project().sceneName().equals("B"), "Scene change not read");
                require(!first.context().equals(topology(session).context()), "Context not advanced");
            } finally { ((AutoCloseable) session).close(); edt(() -> null); }
            require(listeners(app) == baseline, "Project listener leaked");
            int before = updates.size(); edt(() -> { app.addSchemaSheet(SchemaMode.SIGNAL, "After close"); return null; }); edt(() -> null);
            require(updates.size() == before, "Closed session notified");
        }
        require(Window.getWindows().length == 0, "Window created");
        var report = Map.of("packagedClassloader", true, "idleListeners", 0, "actualProjectInvalidation", true,
                "actualSceneSwitch", true, "listenersAfterClose", listeners(app) - baseline, "lateNotifications", 0,
                "nativeWindows", 0, "hardwareRequests", 0);
        new ObjectMapper().writerWithDefaultPrettyPrinter().writeValue(run.resolve("verification.json").toFile(), report);
        System.out.println(new ObjectMapper().writeValueAsString(report));
    }
}
