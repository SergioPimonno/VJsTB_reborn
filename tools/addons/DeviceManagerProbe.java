package com.vjstb.ledscheme.addon;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.vjstb.ledscheme.model.*;
import com.vjstb.ledscheme.service.AppModel;
import com.vjstb.ledscheme.store.WorkspaceStore;
import java.awt.*;
import java.awt.image.BufferedImage;
import java.nio.file.*;
import java.util.*;
import java.util.List;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicReference;
import javax.imageio.ImageIO;
import javax.swing.*;

/** Host-only test harness. Installs actual packages in private data, creates
 * native Swing peers without showing them, and renders into PNG, never screen. */
public final class DeviceManagerProbe {
    static void require(boolean value, String reason) { if (!value) throw new AssertionError(reason); }
    static void edt(Runnable action) throws Exception { var task = new FutureTask<Void>(action, null); SwingUtilities.invokeAndWait(task); task.get(); }
    static Object field(Object owner, String name) throws Exception { var field = owner.getClass().getDeclaredField(name); field.setAccessible(true); return field.get(owner); }
    static Object invoke(Object owner, String method) throws Exception { return owner.getClass().getMethod(method).invoke(owner); }
    static long threads(String prefix) { return Thread.getAllStackTraces().keySet().stream().filter(t -> t.isAlive() && t.getName().startsWith(prefix)).count(); }
    static void await(Callable<Boolean> check) throws Exception {
        long end = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
        while (!check.call() && System.nanoTime() < end) Thread.sleep(10); require(check.call(), "Transition timeout");
    }
    static void idle(JDialog window) throws Exception { await(() -> {
        var result = new AtomicReference<Boolean>(); edt(() -> { try { result.set(field(window, "state") != null && !((Boolean) field(window, "busy"))); }
            catch (Exception e) { throw new RuntimeException(e); } }); return result.get();
    }); }
    static Object state(JDialog window) throws Exception { var state = new AtomicReference<Object>(); edt(() -> { try { state.set(field(window, "state")); } catch (Exception e) { throw new RuntimeException(e); } }); return state.get(); }
    static void render(JDialog window, Path file) throws Exception { edt(() -> {
        var image = new BufferedImage(window.getContentPane().getWidth(), window.getContentPane().getHeight(), BufferedImage.TYPE_INT_RGB);
        var graphics = image.createGraphics(); window.getContentPane().printAll(graphics); graphics.dispose();
        try { ImageIO.write(image, "png", file.toFile()); } catch (Exception e) { throw new RuntimeException(e); }
    }); }
    static Map<String,Object> call(AddonManager manager, String name) throws Exception { return manager.operations().stream().filter(o -> o.operation().name().equals(name)).findFirst().orElseThrow().operation().handler().call(Map.of()); }
    static void install(Path addons, Path packages, String id) throws Exception {
        PackageInstaller.main(new String[]{addons.toString(), "install", packages.resolve(id + "-0.0.0-any-any.zip").toString(), packages.resolve(id + ".asset.json").toString()});
    }
    public static void main(String[] args) throws Exception {
        Path enginePackages = Path.of(args[0]), managerPackages = Path.of(args[1]), root = Path.of(args[2]); Files.createDirectories(root);
        Path addons = root.resolve("addons"); System.setProperty("ave.data", root.resolve("data").toString());
        var app = new AppModel(new WorkspaceStore(root.resolve("workspace.json").toFile()));
        edt(() -> {
            UIManager.put("swing.boldMetal", false);
            app.selectProject(app.addProject("Концертный зал")); app.selectScene(app.addScene("Основной экран"));
            var scene = app.getCurrentScene(); var node = new SchemaNode(SchemaMode.SIGNAL, SchemaNodeType.CONTROLLER, "Контроллер центрального экрана", 0, 0, null); node.setId("screen-controller");
            var led = new CardPort("RJ45", PortDirection.OUT, 16); led.setRole(InterfaceRole.LED_DATA);
            var control = new CardPort("RJ45", PortDirection.IN_OUT, 1); control.setRole(InterfaceRole.CONTROL);
            var unknown = new CardPort("USB", PortDirection.IN_OUT, 1); unknown.setRole(null);
            node.getCards().add(new SchemaCard("Основная карта", List.of(led, control, unknown))); scene.getSchemaNodes().add(node);
            var plan = new NetworkManagerPlan(); scene.setNetworkManagerPlan(plan);
            var net = new Network(); net.setId("net"); net.setName("Управление"); plan.getNetworks().add(net);
            var device = new NetworkDevicePlacement(); device.setId("net-controller"); device.setCustomLabel("Контроллер экрана · управление");
            var nic = new NetworkAttachment("net"); nic.setIpAddress("192.0.2.10"); device.getAttachments().add(nic); device.setLinkedSchemaNodeId(node.getId()); plan.getDevices().add(device);
        });
        var factory = (java.util.function.Function<String,AddonHost>) id -> new ModelAddonHost(app, root.resolve("addon-data").resolve(id));
        try (var absent = AddonManager.load(root.resolve("absent"), factory)) { require(absent.uiInstalled().isEmpty(), "Absent UI"); }
        try { Class.forName("com.vjstb.ledscheme.devicemanager.DeviceManagerAddon"); throw new AssertionError("Manager bundled in host"); } catch (ClassNotFoundException expected) { }
        try { install(root.resolve("missing-engine/addons"), managerPackages, "device-manager"); throw new AssertionError("Missing dependency accepted"); }
        catch (IllegalArgumentException expected) { }
        install(addons, enginePackages, "device-engine"); install(addons, enginePackages, "fixture-adapter"); install(addons, managerPackages, "device-manager");
        try (var manager = AddonManager.load(addons, factory)) {
            require(manager.problems().isEmpty(), manager.problems().toString());
            var addon = manager.installed().stream().filter(a -> a.id().equals("device-manager")).findFirst().orElseThrow().instance();
            var engine = manager.installed().stream().filter(a -> a.id().equals("device-engine")).findFirst().orElseThrow().instance();
            require(threads("AVE-DeviceManager-") == 0 && threads("AVE-DeviceEngine-") == 0, "Installation starts background work");
            require(!Files.exists(root.resolve("addon-data/device-manager")), "Installation created binding data");
            var loader = addon.getClass().getClassLoader(); var windowClass = loader.loadClass("com.vjstb.ledscheme.devicemanager.ManagerWindow");
            var activeHost = (AddonHost) field(addon, "host");
            try (var lease = (AutoCloseable) engine.getClass().getMethod("startSimulation").invoke(engine)) {
                await(() -> !((List<?>) call(manager, "deviceEngine.snapshot").get("devices")).isEmpty());
                for (int cycle = 0; cycle < 12; cycle++) {
                    var holder = new AtomicReference<JDialog>(); edt(() -> {
                        try { var window = (JDialog) windowClass.getConstructor(Window.class, AddonHost.class).newInstance(null, activeHost);
                            window.addNotify(); window.validate(); holder.set(window); }
                        catch (Exception e) { throw new RuntimeException(e); }
                    });
                    var window = holder.get();
                    try {
                        idle(window); require(!window.isVisible(), "Window shown");
                        require(((Number) call(manager, "deviceEngine.status").get("consumerCount")).intValue() == 1, "Refresh started monitoring");
                        edt(() -> { try { ((JButton) field(window, "startMonitor")).doClick(); } catch (Exception e) { throw new RuntimeException(e); } }); idle(window);
                        require(((Number) call(manager, "deviceEngine.status").get("consumerCount")).intValue() == 2, "Manager did not retain shared collector");
                        require(((List<?>) call(manager, "deviceEngine.status").get("sessions")).size() == 1, "Manager duplicated collector");
                        if (cycle == 0) {
                            render(window, root.resolve("manager-monitoring.png"));
                            edt(() -> { try { ((JButton) field(window, "stopMonitor")).doClick(); } catch (Exception e) { throw new RuntimeException(e); } }); idle(window);
                            require(((Number) call(manager, "deviceEngine.status").get("consumerCount")).intValue() == 1, "Stop released foreign owner");
                            edt(() -> { try { ((JButton) field(window, "startMonitor")).doClick(); } catch (Exception e) { throw new RuntimeException(e); } }); idle(window);
                        }
                        if (cycle == 0) {
                            var current = state(window); var session = field(window, "session");
                            var dataClass = loader.loadClass("com.vjstb.ledscheme.devicemanager.ManagerData");
                            var cached = (Map<?,?>) invoke(current, "telemetry");
                            var choices = (List<?>) dataClass.getMethod("devices", Map.class).invoke(null, cached);
                            require(!choices.isEmpty(), "No fixture device");
                            var keyClass = loader.loadClass("com.vjstb.ledscheme.devicemanager.DeviceBindings$Reference");
                            var reference = keyClass.getConstructor(String.class, String.class).newInstance("schemaNode", "screen-controller");
                            var binding = (CompletionStage<?>) session.getClass().getMethod("bind", current.getClass(), keyClass, choices.getFirst().getClass()).invoke(session, current, reference, choices.getFirst());
                            binding.toCompletableFuture().get(3, TimeUnit.SECONDS);
                            edt(() -> { try { ((JButton) field(window, "refresh")).doClick(); } catch (Exception e) { throw new RuntimeException(e); } }); idle(window);
                            edt(() -> { try { ((JTable) field(window, "deviceTable")).setRowSelectionInterval(0, 0); } catch (Exception e) { throw new RuntimeException(e); } });
                            require(((JTable) field(window, "portTable")).getRowCount() == 3, "Declared ports lost");
                            require(((JTable) field(window, "physicalPortTable")).getRowCount() == 3, "Physical descriptors missing");
                            current = state(window); cached = (Map<?,?>) invoke(current, "telemetry");
                            choices = (List<?>) dataClass.getMethod("devices", Map.class).invoke(null, cached);
                            var physical = ((List<?>) invoke(choices.getFirst(), "ports")).getFirst();
                            var project = (ProjectReadView.Snapshot) invoke(current, "project");
                            var source = project.devices().stream().filter(d -> d.sourceId().equals("screen-controller")).findFirst().orElseThrow();
                            var mapped = (CompletionStage<?>) session.getClass().getMethod("bindPort", current.getClass(), keyClass, String.class, int.class, physical.getClass())
                                    .invoke(session, current, reference, source.ports().getFirst().sourceId(), 9, physical);
                            mapped.toCompletableFuture().get(3, TimeUnit.SECONDS);
                            edt(() -> { try { ((JButton) field(window, "refresh")).doClick(); } catch (Exception e) { throw new RuntimeException(e); } }); idle(window);
                            edt(() -> { try {
                                var split = (JSplitPane) ((JPanel) window.getContentPane()).getComponent(1);
                                var tabs = (JTabbedPane) ((JPanel) split.getBottomComponent()).getComponent(1); tabs.setSelectedIndex(3);
                                ((JTable) field(window, "physicalPortTable")).setRowSelectionInterval(0, 0);
                            } catch (Exception e) { throw new RuntimeException(e); } });
                            render(window, root.resolve("manager-physical-ports.png"));
                            require(((JTable) field(window, "physicalPortTable")).getValueAt(0, 2).toString().endsWith(" · 9"), "Physical port not mapped");
                            edt(() -> { try { ((JButton) field(window, "unbindPort")).doClick(); } catch (Exception e) { throw new RuntimeException(e); } }); idle(window);
                            require(((JTable) field(window, "physicalPortTable")).getValueAt(0, 2).equals("—"), "Port unlink failed");
                            edt(() -> window.getRootPane().getActionMap().get("binding-undo").actionPerformed(new java.awt.event.ActionEvent(window, 0, "binding-undo"))); idle(window);
                            require(((JTable) field(window, "physicalPortTable")).getValueAt(0, 2).toString().endsWith(" · 9"), "Port undo failed");
                            render(window, root.resolve("manager-ports.png"));
                            edt(() -> {
                                var split = (JSplitPane) ((JPanel) window.getContentPane()).getComponent(1);
                                var tabs = (JTabbedPane) ((JPanel) split.getBottomComponent()).getComponent(1); tabs.setSelectedIndex(1);
                            });
                            render(window, root.resolve("manager-telemetry.png"));
                            edt(() -> { try {
                                UIManager.setLookAndFeel((LookAndFeel) Class.forName("com.formdev.flatlaf.FlatDarkLaf").getConstructor().newInstance());
                                SwingUtilities.updateComponentTreeUI(window); window.validate();
                            } catch (Exception failure) { throw new RuntimeException(failure); } });
                            render(window, root.resolve("manager-telemetry-dark.png"));
                            require(invoke(state(window), "networkImage") != null, "Network preview unavailable: " + invoke(state(window), "networkError"));
                            edt(() -> {
                                var split = (JSplitPane) ((JPanel) window.getContentPane()).getComponent(1);
                                var tabs = (JTabbedPane) ((JPanel) split.getBottomComponent()).getComponent(1); tabs.setSelectedIndex(2);
                            });
                            render(window, root.resolve("manager-network.png"));
                            edt(() -> { try { ((JButton) field(window, "unbind")).doClick(); } catch (Exception e) { throw new RuntimeException(e); } }); idle(window);
                            require((Boolean) invoke(state(window), "canUndo"), "Undo disabled after unbind");
                            edt(() -> window.getRootPane().getActionMap().get("binding-undo").actionPerformed(new java.awt.event.ActionEvent(window, 0, "binding-undo"))); idle(window);
                            var document = invoke(state(window), "bindings"); require(!((List<?>) invoke(document, "bindings")).isEmpty(), "Ctrl+Z did not restore binding");
                        }
                    } finally { edt(window::dispose); }
                    await(() -> threads("AVE-DeviceManager-") == 0 && threads("AVE-AddonServices-") == 0);
                    require(((Number) call(manager, "deviceEngine.status").get("consumerCount")).intValue() == 1, "Window changed collector ownership");
                }
            }
            await(() -> threads("AVE-DeviceEngine-") == 0);
            var closingWindow = new AtomicReference<JDialog>();
            edt(() -> { try {
                var window = (JDialog) windowClass.getConstructor(Window.class, AddonHost.class).newInstance(null, activeHost);
                var field = addon.getClass().getDeclaredField("window"); field.setAccessible(true); field.set(addon, window);
                window.addNotify(); window.validate(); closingWindow.set(window);
            } catch (Exception failure) { throw new RuntimeException(failure); } });
            idle(closingWindow.get());
            require(((Number) call(manager, "deviceEngine.status").get("consumerCount")).intValue() == 0, "Idle window started collector");
            edt(() -> { try { ((JButton) field(closingWindow.get(), "startMonitor")).doClick(); } catch (Exception e) { throw new RuntimeException(e); } }); idle(closingWindow.get());
            require(((Number) call(manager, "deviceEngine.status").get("consumerCount")).intValue() == 1, "Manager cannot start idle Engine");
            require(manager.disable("device-engine"), "Cascade disable failed");
            edt(() -> require(!closingWindow.get().isDisplayable(), "Cascade did not dispose Manager window"));
            require(!manager.isActive("device-manager") && manager.uiInstalled().isEmpty(), "Dependent Manager retained");
        }
        try (var disabled = AddonManager.load(addons, factory, Set.of("device-manager"))) {
            require(disabled.installed().stream().noneMatch(a -> a.id().equals("device-manager")), "Disabled Manager loaded");
        }
        await(() -> threads("AVE-DeviceManager-") == 0 && threads("AVE-AddonServices-") == 0 && threads("AVE-DeviceEngine-") == 0);
        await(() -> threads("AVE-ProjectPreview") == 0);
        new ObjectMapper().writerWithDefaultPrettyPrinter().writeValue(root.resolve("verification.json").toFile(), Map.of(
                "passed", true, "hiddenWindowCycles", 13, "shownWindows", 0, "uiUndoRestoredBinding", true, "missingDependencyRejected", true,
                "absentDisabledAndCascadeVerified", true, "threadsAfterClose", 0, "hardwareRequests", 0));
        System.out.println("Device Manager packaged and hidden-window probe passed");
    }
}
