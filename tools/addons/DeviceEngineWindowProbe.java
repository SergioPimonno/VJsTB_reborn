import com.fasterxml.jackson.databind.ObjectMapper;
import com.vjstb.ledscheme.addon.*;
import java.awt.Window;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import javax.swing.*;

/** Creates real Swing peers without showing/activating windows or controlling the
 * desktop. A window lease must not stop an independent monitoring consumer. */
public final class DeviceEngineWindowProbe {
    static void require(boolean v, String reason) { if (!v) throw new AssertionError(reason); }
    static void await(java.util.function.BooleanSupplier check) throws Exception {
        long end = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
        while (!check.getAsBoolean() && System.nanoTime() < end) Thread.sleep(5);
        require(check.getAsBoolean(), "Transition timeout");
    }
    static Object field(Object owner, String name) throws Exception {
        var field = owner.getClass().getDeclaredField(name); field.setAccessible(true); return field.get(owner);
    }
    static Map<String,Object> status(AddonManager manager) {
        try { return manager.operations().stream().filter(o -> o.operation().name().equals("deviceEngine.status"))
                .findFirst().orElseThrow().operation().handler().call(Map.of()); }
        catch (Exception e) { throw new RuntimeException(e); }
    }
    static int consumers(AddonManager manager) { return ((Number) status(manager).get("consumerCount")).intValue(); }
    public static void main(String[] args) throws Exception {
        Path packages = Path.of(args[0]), output = Path.of(args[1]), addons = output.resolve("addons");
        Files.createDirectories(output);
        PackageInstaller.install(addons, List.of(
                new PackageInstaller.Input(packages.resolve("device-engine-0.0.0-any-any.zip"), packages.resolve("device-engine.asset.json")),
                new PackageInstaller.Input(packages.resolve("fixture-adapter-0.0.0-any-any.zip"), packages.resolve("fixture-adapter.asset.json"))));
        try (var manager = AddonManager.load(addons, id -> DeviceEngineProbe.host(output.resolve("data")))) {
            require(manager.problems().isEmpty(), manager.problems().toString());
            Object addon = manager.installed().getFirst().instance();
            Class<?> type = Class.forName("com.vjstb.ledscheme.deviceengine.EngineWindow", true, addon.getClass().getClassLoader());
            var constructor = type.getDeclaredConstructor(Window.class, addon.getClass()); constructor.setAccessible(true);
            try (var independent = (AutoCloseable) addon.getClass().getMethod("startSimulation").invoke(addon)) {
                for (int i = 0; i < 12; i++) {
                    final int iteration = i; var reference = new AtomicReference<JDialog>();
                    SwingUtilities.invokeAndWait(() -> {
                        try {
                            var window = (JDialog) constructor.newInstance(null, addon); reference.set(window);
                            window.addNotify(); require(!window.isVisible(), "Probe exposed a window");
                            ((JButton) field(window, "start")).doClick(0);
                            if (iteration % 2 == 0) window.dispose();
                        } catch (Exception e) { throw new RuntimeException(e); }
                    });
                    if (i % 2 != 0) {
                        await(() -> consumers(manager) == 2);
                        SwingUtilities.invokeAndWait(reference.get()::dispose);
                    }
                    var window = reference.get();
                    await(() -> consumers(manager) == 1 && !window.isDisplayable());
                    SwingUtilities.invokeAndWait(() -> {
                        try { require(!((javax.swing.Timer) field(window, "refreshTimer")).isRunning(), "Disposed window timer retained"); }
                        catch (Exception e) { throw new RuntimeException(e); }
                    });
                }
                require(consumers(manager) == 1 && "MONITORING".equals(status(manager).get("state")), "Window stopped the independent consumer");
            }
            await(() -> DeviceEngineProbe.threads() == 0);
            require(consumers(manager) == 0, "Consumer leak");
        } finally { SwingUtilities.invokeAndWait(() -> { for (Window w : Window.getWindows()) w.dispose(); }); }
        var report = Map.of("windows", 12, "rapidCloseWindows", 6, "shownWindows", 0,
                "independentConsumerSurvived", true, "threadsAfterClose", DeviceEngineProbe.threads());
        new ObjectMapper().writerWithDefaultPrettyPrinter().writeValue(output.resolve("verification.json").toFile(), report);
        System.out.println(report);
    }
}
