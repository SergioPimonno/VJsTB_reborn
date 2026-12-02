import com.fasterxml.jackson.databind.ObjectMapper;
import com.vjstb.ledscheme.addon.*;
import java.awt.*;
import java.awt.image.BufferedImage;
import java.nio.file.*;
import java.util.*;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.FutureTask;
import javax.imageio.ImageIO;
import javax.swing.*;

/** Host-only package acceptance and offscreen Swing rendering. Never creates a window or device connection. */
public final class EdidManagerProbe {
    static void require(boolean value, String message) { if (!value) throw new AssertionError(message); }
    static <T> T edt(Callable<T> code) throws Exception { var task = new FutureTask<T>(code); SwingUtilities.invokeAndWait(task); return task.get(); }
    static long workers() { return Thread.getAllStackTraces().keySet().stream().filter(t -> t.isAlive() && t.getName().equals("AVE-EDID-file")).count(); }
    static AddonHost host(Path data) { return new AddonHost() {
        public Path dataDirectory() { return data; }
        public ProjectContext currentProject() { return new ProjectContext(null, null, null, null); }
        public List<DemandSource> demandSources() { return List.of(); }
        public DemandSnapshot readDemand(String id) { throw new UnsupportedOperationException(); }
    }; }
    static void absent(String name) throws Exception { try { Class.forName(name); throw new AssertionError("Optional class in host: " + name); } catch (ClassNotFoundException expected) { } }
    static void settle(Object panel) throws Exception {
        long end = System.nanoTime() + 4_000_000_000L;
        while (edt(() -> (Boolean) panel.getClass().getMethod("busy").invoke(panel)) && System.nanoTime() < end) Thread.sleep(5);
        require(!edt(() -> (Boolean) panel.getClass().getMethod("busy").invoke(panel)), "File operation did not settle");
    }
    static void layout(Container root) { root.doLayout(); for (var c : root.getComponents()) if (c instanceof Container child) layout(child); }
    static JTabbedPane tabs(Container root) {
        for (var c : root.getComponents()) { if (c instanceof JTabbedPane tab) return tab; if (c instanceof Container child) { var tab = tabs(child); if (tab != null) return tab; } }
        return null;
    }
    static void render(JPanel panel, int width, int height, int tab, Path file) throws Exception {
        edt(() -> {
            tabs(panel).setSelectedIndex(tab); panel.setSize(width, height); layout(panel); layout(panel);
            var image = new BufferedImage(width, height, BufferedImage.TYPE_INT_RGB);
            var graphics = image.createGraphics(); panel.printAll(graphics); graphics.dispose();
            require(ImageIO.write(image, "png", file.toFile()), "PNG encoder missing"); return null;
        });
    }
    public static void main(String[] args) throws Exception {
        Path packages = Path.of(args[0]).toAbsolutePath(), run = Path.of(args[1]).toAbsolutePath(), input = Path.of(args[2]).toAbsolutePath();
        Files.createDirectories(run); Path addons = run.resolve("addons");
        System.setProperty("ave.app", run.resolve("app").toString()); System.setProperty("ave.data", run.resolve("data").toString());
        absent("com.vjstb.ledscheme.edidui.EdidPanel"); absent("com.vjstb.ledscheme.deviceedid.EdidReader");
        try (var empty = AddonManager.load(run.resolve("absent"), id -> host(run.resolve(id)))) {
            require(empty.uiInstalled().isEmpty() && empty.operations().isEmpty() && workers() == 0, "Absent module contributes UI or workers");
        }
        PackageInstaller.install(addons, List.of(new PackageInstaller.Input(packages.resolve("edid-manager-0.0.0-any-any.zip"), packages.resolve("edid-manager.asset.json"))));
        Path jar;
        try (var manager = AddonManager.load(addons, id -> host(run.resolve(id)))) {
            require(manager.problems().isEmpty(), manager.problems().toString()); require(manager.uiInstalled().size() == 1, "UI contribution missing");
            require(manager.operations().isEmpty() && workers() == 0 && Window.getWindows().length == 0, "Idle addon starts work or opens a window");
            var installed = manager.installed().getFirst(); jar = installed.jar();
            var loader = installed.instance().getClass().getClassLoader();
            Class<?> type = Class.forName("com.vjstb.ledscheme.edidui.EdidPanel", true, loader);
            require(Class.forName("com.vjstb.ledscheme.deviceedid.EdidReader", false, loader).getClassLoader() == loader, "Reader escaped package classloader");
            edt(() -> { UIManager.setLookAndFeel("com.formdev.flatlaf.FlatLightLaf"); return null; });
            Class<?> fileDialogs = Class.forName("com.vjstb.ledscheme.edidui.EdidPanel$FileDialogs", false, loader);
            Class<?> libraryDialogs = Class.forName("com.vjstb.ledscheme.edidui.EdidLibraryPanel$Dialogs", false, loader);
            JPanel panel = edt(() -> (JPanel) type.getConstructor(Locale.class, fileDialogs, Path.class, libraryDialogs)
                    .newInstance(Locale.forLanguageTag("ru"), null, run.resolve("templates"), null));
            try {
                edt(() -> { type.getMethod("load", Path.class).invoke(panel, input); return null; }); settle(panel);
                Object document = edt(() -> type.getMethod("document").invoke(panel)); require(document != null, "Packaged reader did not load input");
                byte[] original = (byte[]) document.getClass().getMethod("bytes").invoke(document);
                render(panel, 800, 560, 0, run.resolve("ru-light-800.png"));
                render(panel, 960, 640, 2, run.resolve("ru-light-blocks.png"));
                edt(() -> { UIManager.setLookAndFeel("com.formdev.flatlaf.FlatDarkLaf"); SwingUtilities.updateComponentTreeUI(panel); return null; });
                render(panel, 960, 640, 1, run.resolve("ru-dark-timings.png"));
                Path copy = run.resolve("copy.bin"); edt(() -> { type.getMethod("export", Path.class).invoke(panel, copy); return null; }); settle(panel);
                require(Arrays.equals(original, Files.readAllBytes(copy)), "Packaged export changed bytes");
                edt(() -> { type.getMethod("compare", Path.class).invoke(panel, copy); return null; }); settle(panel);
                require(edt(() -> (String) type.getMethod("statusText").invoke(panel)).contains("совпадают"), "Packaged comparison failed");
                edt(() -> { tabs(panel).setSelectedIndex(4); return null; }); settle(panel);
                require(!Files.exists(run.resolve("templates")), "Empty library read created directories");
            } finally { edt(() -> { ((AutoCloseable) panel).close(); return null; }); }
            JPanel english = edt(() -> (JPanel) type.getConstructor(Locale.class).newInstance(Locale.ENGLISH));
            try { render(english, 800, 560, 0, run.resolve("en-dark-empty.png")); }
            finally { edt(() -> { ((AutoCloseable) english).close(); return null; }); }
            require(manager.disable("edid-manager"), "Runtime disable failed"); require(manager.uiInstalled().isEmpty(), "Disabled UI retained");
        }
        long end = System.nanoTime() + 2_000_000_000L; while (workers() > 0 && System.nanoTime() < end) Thread.sleep(5);
        require(workers() == 0 && Window.getWindows().length == 0, "Worker or window leak");
        for (Path source : List.of(jar, jar.resolveSibling("edid-reader.jar"))) {
            Path moved = source.resolveSibling(source.getFileName() + ".closed"); Files.move(source, moved); Files.move(moved, source);
        }
        PackageInstaller.select(addons, "edid-manager", false, false);
        try (var disabled = AddonManager.load(addons, id -> host(run.resolve(id)))) { require(disabled.installed().isEmpty() && disabled.uiInstalled().isEmpty() && workers() == 0, "Disabled package loaded"); }
        PackageInstaller.rollback(addons);
        try (var restored = AddonManager.load(addons, id -> host(run.resolve(id)))) { require(restored.installed().size() == 1 && restored.problems().isEmpty(), "Rollback failed"); }
        Map<String, Object> report = new LinkedHashMap<>(); report.put("headless", GraphicsEnvironment.isHeadless());
        report.put("absentClassesUiWorkers", true); report.put("installedIdleWindowsAndWorkers", 0); report.put("packagedReaderExportCompare", true);
        report.put("disableRollbackJarRelease", true); report.put("windowsCreated", Window.getWindows().length); report.put("workerThreadsAfterClose", workers());
        report.put("liveWindowAcceptance", false); report.put("renderedPanels", List.of("ru-light-800.png", "ru-light-blocks.png", "ru-dark-timings.png", "en-dark-empty.png"));
        new ObjectMapper().writerWithDefaultPrettyPrinter().writeValue(run.resolve("verification.json").toFile(), report);
        System.out.println(new ObjectMapper().writeValueAsString(report));
    }
}
