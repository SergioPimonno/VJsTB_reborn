package com.vjstb.ledscheme.addon;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.vjstb.ledscheme.devicemanager.*;
import com.vjstb.ledscheme.model.*;
import com.vjstb.ledscheme.service.AppModel;
import com.vjstb.ledscheme.store.WorkspaceStore;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicReference;
import javax.swing.SwingUtilities;

/** Actual packaged host model + separate Manager logic JAR. Private project,
 * local association only; no windows or requests to any device. */
public final class DeviceBindingsProbe {
    static void require(boolean value, String reason) { if (!value) throw new AssertionError(reason); }
    static void edt(Runnable action) throws Exception { var task = new FutureTask<Void>(action, null); SwingUtilities.invokeAndWait(task); task.get(); }
    public static void main(String[] args) throws Exception {
        Path root = Path.of(args[0]); Files.createDirectories(root);
        System.setProperty("ave.data", root.resolve("data").toString());
        var app = new AppModel(new WorkspaceStore(root.resolve("workspace.json").toFile())); var sceneA = new AtomicReference<Scene>();
        edt(() -> {
            app.selectProject(app.addProject("Binding fixture")); app.selectScene(app.addScene("A")); sceneA.set(app.getCurrentScene());
            var scene = app.getCurrentScene(); var plan = new NetworkManagerPlan(); scene.setNetworkManagerPlan(plan);
            for (String id : List.of("a", "b")) {
                var device = new NetworkDevicePlacement(); device.setId(id); device.setCustomLabel("Equal labels");
                var attachment = new NetworkAttachment("net"); attachment.setIpAddress("192.0.2.10"); device.getAttachments().add(attachment);
                plan.getDevices().add(device);
            }
        });
        var json = new ObjectMapper();
        try (var host = new ScopedAddonHost(new ModelAddonHost(app, root.resolve("addon-data")))) {
            var view = host.projectReadView().orElseThrow(); var before = view.readSnapshot(null).toCompletableFuture().get(3, TimeUnit.SECONDS);
            var store = new BindingStore(root.resolve("addon-data/device-manager/bindings"));
            String localId = DeviceBindings.newLocalDeviceId();
            var source = DeviceBindings.Reference.of(before.devices().getFirst());
            var document = store.bind(before, before.context(), 0, new DeviceBindings.Binding(source, localId, "fixture-adapter"));
            for (int i = 0; i < 100; i++) require(before.equals(view.readSnapshot(before.context()).toCompletableFuture().get(3, TimeUnit.SECONDS)), "Association mutated project");
            var resolution = DeviceBindings.resolve(before, document);
            require(resolution.rows().get(0).binding() != null && resolution.rows().get(1).binding() == null, "Duplicate IP merged references");
            edt(() -> { app.selectScene(app.addScene("B")); app.selectScene(sceneA.get()); });
            var after = view.readSnapshot(null).toCompletableFuture().get(3, TimeUnit.SECONDS);
            require(!after.context().equals(before.context()), "ABA did not advance context");
            try {
                store.unbind(after, before.context(), document.revision(), source);
                throw new AssertionError("Stale context write accepted");
            } catch (AddonException expected) { require(expected.code().equals("context_changed"), "Unexpected context error"); }
            require(store.read(DeviceBindings.Scope.of(after)).equals(document), "Stale action changed file");
            var reopened = new BindingStore(root.resolve("addon-data/device-manager/bindings")).read(DeviceBindings.Scope.of(after));
            require(DeviceBindings.resolve(after, reopened).rows().getFirst().binding().deviceId().equals(localId), "Association did not survive reopen");
            json.writerWithDefaultPrettyPrinter().writeValue(root.resolve("verification.json").toFile(), Map.of(
                    "passed", true, "projectReadsUnchanged", 100, "sameIpNotMerged", true, "abaWriteRejected", true,
                    "persistedDeviceId", localId, "bindingDocument", document, "shownWindows", 0, "hardwareRequests", 0));
        }
        System.out.println("Packaged DeviceBindings probe passed");
    }
}
