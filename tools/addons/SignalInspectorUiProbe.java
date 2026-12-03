import com.fasterxml.jackson.databind.ObjectMapper;
import com.vjstb.ledscheme.addon.*;
import java.awt.*;
import java.awt.image.BufferedImage;
import java.nio.file.*;
import java.util.*;
import java.util.List;
import java.util.concurrent.*;
import javax.imageio.ImageIO;
import javax.swing.*;

/** Host-only package acceptance; no window, screen interaction, network or real device. */
public final class SignalInspectorUiProbe {
    static void require(boolean value, String message) { if (!value) throw new AssertionError(message); }
    static <T> T edt(Callable<T> code) throws Exception { var task = new FutureTask<T>(code); SwingUtilities.invokeAndWait(task); return task.get(); }
    static long workers() { return Thread.getAllStackTraces().keySet().stream().filter(t -> t.isAlive() && t.getName().equals("AVE-Signal-file")).count(); }
    static AddonHost host(Path data) { return new AddonHost() {
        public Path dataDirectory() { return data; }
        public ProjectContext currentProject() { return new ProjectContext(null, null, null, null); }
        public List<DemandSource> demandSources() { return List.of(); }
        public DemandSnapshot readDemand(String id) { throw new UnsupportedOperationException(); }
    }; }
    static void absent(String name) throws Exception { try { Class.forName(name); throw new AssertionError("Optional class in host: " + name); } catch (ClassNotFoundException expected) { } }
    static void settle(Object panel) throws Exception {
        long end = System.nanoTime() + TimeUnit.SECONDS.toNanos(4);
        while (edt(() -> (Boolean) panel.getClass().getMethod("busy").invoke(panel)) && System.nanoTime() < end) Thread.sleep(5);
        require(!edt(() -> (Boolean) panel.getClass().getMethod("busy").invoke(panel)), "Load did not settle");
    }
    static Component find(Container parent, String name) {
        for (var c : parent.getComponents()) { if (name.equals(c.getName())) return c;
            if (c instanceof Container child) { Component found = find(child, name); if (found != null) return found; } }
        return null;
    }
    static void layout(Container root) { root.doLayout(); for (var c : root.getComponents()) if (c instanceof Container child) layout(child); }
    static void render(JPanel panel, int width, int height, Path file) throws Exception {
        edt(() -> {
            panel.setSize(width, height); layout(panel); layout(panel);
            var image = new BufferedImage(width, height, BufferedImage.TYPE_INT_RGB);
            var graphics = image.createGraphics(); panel.printAll(graphics); graphics.dispose();
            require(ImageIO.write(image, "png", file.toFile()), "PNG encoder missing"); return null;
        });
    }
    public static void main(String[] args) throws Exception {
        Path packages = Path.of(args[0]).toAbsolutePath(), run = Path.of(args[1]).toAbsolutePath(), input = Path.of(args[2]).toAbsolutePath();
        Files.createDirectory(run); Path addons = run.resolve("addons");
        System.setProperty("ave.app", run.resolve("app").toString()); System.setProperty("ave.data", run.resolve("data").toString());
        absent("com.vjstb.ledscheme.signalui.SignalPanel"); absent("com.vjstb.ledscheme.devicesignal.SignalInspector");
        try (var empty = AddonManager.load(run.resolve("absent"), id -> host(run.resolve(id)))) {
            require(empty.uiInstalled().isEmpty() && empty.operations().isEmpty() && workers() == 0, "Absent module contributes UI or workers");
        }
        PackageInstaller.install(addons, List.of(new PackageInstaller.Input(packages.resolve("signal-inspector-0.0.0-any-any.zip"), packages.resolve("signal-inspector.asset.json"))));
        Path jar;
        try (var manager = AddonManager.load(addons, id -> host(run.resolve(id)))) {
            require(manager.problems().isEmpty(), manager.problems().toString()); require(manager.uiInstalled().size() == 1, "UI contribution missing");
            require(manager.operations().isEmpty() && workers() == 0 && Window.getWindows().length == 0, "Idle addon starts work or opens a window");
            var installed = manager.installed().getFirst(); jar = installed.jar(); var loader = installed.instance().getClass().getClassLoader();
            Class<?> type = Class.forName("com.vjstb.ledscheme.signalui.SignalPanel", true, loader);
            require(Class.forName("com.vjstb.ledscheme.devicesignal.SignalInspector", false, loader).getClassLoader() == loader, "Core escaped package loader");
            edt(() -> { UIManager.setLookAndFeel("com.formdev.flatlaf.FlatLightLaf"); return null; });
            JPanel panel = edt(() -> (JPanel) type.getConstructor(Locale.class).newInstance(Locale.forLanguageTag("ru")));
            try {
                edt(() -> { type.getMethod("load", Path.class).invoke(panel, input); return null; }); settle(panel);
                edt(() -> { require(type.getMethod("profile").invoke(panel) != null, "Packaged profile load failed"); ((JButton) find(panel, "calculate")).doClick(0); return null; });
                Object result = edt(() -> type.getMethod("result").invoke(panel));
                require(result.getClass().getMethod("outcome").invoke(result).toString().equals("WITHIN_KNOWN_LIMITS"), "Packaged comparison failed");
                render(panel, 1040, 710, run.resolve("ru-light.png"));
                edt(() -> { ((JTextField) find(panel, "width")).setText("1921"); ((JButton) find(panel, "calculate")).doClick(0);
                    UIManager.setLookAndFeel("com.formdev.flatlaf.FlatDarkLaf"); SwingUtilities.updateComponentTreeUI(panel); return null; });
                render(panel, 900, 640, run.resolve("ru-dark-limit.png"));
            } finally { edt(() -> { ((AutoCloseable) panel).close(); return null; }); }
            JPanel english = edt(() -> (JPanel) type.getConstructor(Locale.class).newInstance(Locale.ENGLISH));
            try { render(english, 900, 640, run.resolve("en-dark-empty.png")); }
            finally { edt(() -> { ((AutoCloseable) english).close(); return null; }); }
            require(manager.disable("signal-inspector"), "Runtime disable failed"); require(manager.uiInstalled().isEmpty(), "Disabled UI retained");
        }
        long end = System.nanoTime() + TimeUnit.SECONDS.toNanos(2); while (workers() > 0 && System.nanoTime() < end) Thread.sleep(5);
        require(workers() == 0 && Window.getWindows().length == 0, "Worker or window leak");
        for (Path source : List.of(jar, jar.resolveSibling("signal-inspector.jar"))) {
            Path moved = source.resolveSibling(source.getFileName() + ".closed"); Files.move(source, moved); Files.move(moved, source);
        }
        PackageInstaller.select(addons, "signal-inspector", false, false);
        try (var disabled = AddonManager.load(addons, id -> host(run.resolve(id)))) { require(disabled.installed().isEmpty() && disabled.uiInstalled().isEmpty() && workers() == 0, "Disabled package loaded"); }
        PackageInstaller.rollback(addons);
        try (var restored = AddonManager.load(addons, id -> host(run.resolve(id)))) { require(restored.installed().size() == 1 && restored.problems().isEmpty(), "Rollback failed"); }
        var report = new LinkedHashMap<String, Object>(); report.put("headless", GraphicsEnvironment.isHeadless());
        report.put("absentClassesUiWorkers", true); report.put("installedIdleWindowsAndWorkers", 0); report.put("packagedProfileAndCalculation", true);
        report.put("disableRollbackJarRelease", true); report.put("windowsCreated", Window.getWindows().length); report.put("workerThreadsAfterClose", workers());
        report.put("liveWindowAcceptance", false); report.put("renderedPanels", List.of("ru-light.png", "ru-dark-limit.png", "en-dark-empty.png"));
        new ObjectMapper().writerWithDefaultPrettyPrinter().writeValue(run.resolve("verification.json").toFile(), report);
        System.out.println(new ObjectMapper().writeValueAsString(report));
    }
}
