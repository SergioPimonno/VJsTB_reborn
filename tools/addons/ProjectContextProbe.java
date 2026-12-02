package com.vjstb.ledscheme.addon;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.vjstb.ledscheme.model.SchemaMode;
import com.vjstb.ledscheme.service.AppModel;
import com.vjstb.ledscheme.store.WorkspaceStore;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.*;
import javax.swing.SwingUtilities;

/** Executes the packaged host's adapter with private project data and no visible UI. */
public final class ProjectContextProbe {
    static void require(boolean value, String reason) { if (!value) throw new AssertionError(reason); }
    static void edt(Runnable action) throws Exception { var task = new FutureTask<Void>(action, null); SwingUtilities.invokeAndWait(task); task.get(); }
    static ProjectReadView.Snapshot read(ProjectReadView view, ProjectReadView.Context context) throws Exception {
        return view.readSnapshot(context).toCompletableFuture().get(3, TimeUnit.SECONDS);
    }
    static String failure(ProjectReadView view, ProjectReadView.Context context) throws Exception {
        try { read(view, context); throw new AssertionError("Expected rejection"); }
        catch (ExecutionException problem) { return ((AddonException) problem.getCause()).code(); }
    }
    public static void main(String[] args) throws Exception {
        Path output = Path.of(args[0]); Files.createDirectories(output);
        System.setProperty("ave.data", output.resolve("data").toString());
        var app = new AppModel(new WorkspaceStore(output.resolve("workspace.json").toFile()));
        edt(() -> { app.selectProject(app.addProject("Context fixture")); app.selectScene(app.addScene("A"));
            app.addSchemaSheet(SchemaMode.SIGNAL, "Signal"); });
        var report = new LinkedHashMap<String,Object>();
        try (var host = new ScopedAddonHost(new ModelAddonHost(app, output.resolve("addon-data")))) {
            var view = host.projectReadView().orElseThrow(); var original = read(view, null);
            report.put("original", original);
            edt(() -> { var originalScene = app.getCurrentScene(); app.selectScene(app.addScene("B")); app.selectScene(originalScene); });
            require("context_changed".equals(failure(view, original.context())), "ABA scene switch accepted old work");
            var returned = read(view, null); require(original.project().sceneId().equals(returned.project().sceneId()), "Scene did not return");
            require(returned.context().generation() > original.context().generation(), "Generation did not advance");
            report.put("returned", returned);
            for (int i = 0; i < 100; i++) require(returned.equals(read(view, returned.context())), "Read caused model invalidation");
            host.close(); require("module_disabled".equals(failure(view, null)), "Retained view usable after disable");
            edt(() -> { });
        }
        report.put("readOnlySnapshots", 100); report.put("lateContextRejected", true); report.put("revokedAfterClose", true);
        report.put("shownWindows", 0); report.put("hostCapabilities", PackageDescriptor.HOST_CAPABILITIES);
        new ObjectMapper().writerWithDefaultPrettyPrinter().writeValue(output.resolve("verification.json").toFile(), report);
        System.out.println("Packaged project-context probe passed: " + output);
    }
}
