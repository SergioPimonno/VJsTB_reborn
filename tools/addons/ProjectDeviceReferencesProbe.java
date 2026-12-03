package com.vjstb.ledscheme.addon;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.vjstb.ledscheme.model.*;
import com.vjstb.ledscheme.service.AppModel;
import com.vjstb.ledscheme.store.WorkspaceStore;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.*;
import javax.swing.SwingUtilities;

/** Packaged host probe, private synthetic project, no windows, sockets or hardware. */
public final class ProjectDeviceReferencesProbe {
    static void require(boolean value, String reason) { if (!value) throw new AssertionError(reason); }
    static void edt(Runnable action) throws Exception { var task = new FutureTask<Void>(action, null); SwingUtilities.invokeAndWait(task); task.get(); }
    public static void main(String[] args) throws Exception {
        Path root = Path.of(args[0]); Files.createDirectories(root);
        System.setProperty("ave.data", root.resolve("data").toString());
        var app = new AppModel(new WorkspaceStore(root.resolve("workspace.json").toFile()));
        edt(() -> {
            app.selectProject(app.addProject("Device reference fixture")); app.selectScene(app.addScene("A"));
            var scene = app.getCurrentScene(); var node = new SchemaNode(SchemaMode.SIGNAL, SchemaNodeType.CONTROLLER, "Controller", 0, 0, null);
            node.setId("node-a");
            var led = new CardPort("RJ45", PortDirection.OUT, 16); led.setRole(InterfaceRole.LED_DATA);
            var control = new CardPort("RJ45", PortDirection.IN_OUT, 1); control.setRole(InterfaceRole.CONTROL);
            var unknown = new CardPort("RJ45", PortDirection.IN_OUT, 1); unknown.setRole(null);
            node.getCards().add(new SchemaCard("Ports", List.of(led, control, unknown))); scene.getSchemaNodes().add(node);
            var plan = new NetworkManagerPlan(); scene.setNetworkManagerPlan(plan);
            for (String id : List.of("a", "b")) {
                var device = new NetworkDevicePlacement(); device.setId(id); device.setCustomLabel("Equal labels");
                var attachment = new NetworkAttachment("net"); attachment.setIpAddress("192.0.2.10"); device.getAttachments().add(attachment);
                if (id.equals("a")) { device.setDeviceTypeId("missing-catalogue-entry"); device.setLinkedSchemaNodeId("node-a"); }
                else { device.setEthernetPortCount(0); device.setOpticalPortCount(0); }
                plan.getDevices().add(device);
            }
        });
        try (var host = new ScopedAddonHost(new ModelAddonHost(app, root.resolve("addon-data")))) {
            var view = host.projectReadView().orElseThrow(); var snapshot = view.readSnapshot(null).toCompletableFuture().get(3, TimeUnit.SECONDS);
            require(snapshot.devices().size() == 3, "Refs merged or lost");
            require(snapshot.devices().getFirst().ports().stream().map(ProjectReadView.PortGroup::role).toList()
                    .equals(List.of("LED_DATA", "CONTROL", "UNKNOWN")), "Port roles inferred/coerced");
            require(snapshot.devices().get(1).ports().getFirst().count() == null, "Missing catalogue became zero");
            require(Integer.valueOf(0).equals(snapshot.devices().getLast().ports().getFirst().count()), "Declared zero lost");
            for (int i = 0; i < 100; i++) require(snapshot.equals(view.readSnapshot(snapshot.context()).toCompletableFuture().get(3, TimeUnit.SECONDS)), "Read changed project/revision");
            var json = new ObjectMapper(); var encoded = json.valueToTree(snapshot);
            require(encoded.path("devices").path(1).path("ports").path(0).path("count").isNull(), "JSON dropped/coerced unknown");
            json.writerWithDefaultPrettyPrinter().writeValue(root.resolve("verification.json").toFile(),
                    Map.of("snapshot", snapshot, "cacheReads", 100, "shownWindows", 0, "hostCapabilities", PackageDescriptor.HOST_CAPABILITIES));
        }
        System.out.println("Packaged device-reference probe passed: " + root);
    }
}
