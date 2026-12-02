import com.fasterxml.jackson.databind.ObjectMapper;
import com.vjstb.ledscheme.deviceedid.EdidFiles;
import com.vjstb.ledscheme.edidui.EdidPanel;
import java.awt.*;
import java.awt.event.InputEvent;
import java.awt.event.MouseEvent;
import java.awt.image.BufferedImage;
import java.nio.file.*;
import java.util.Arrays;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.Callable;
import java.util.concurrent.FutureTask;
import javax.imageio.ImageIO;
import javax.swing.*;

/** Real packaged controls and exports, without creating a native window or accessing the user's library. */
public final class EdidTimingProbe {
    static void require(boolean value, String message) { if (!value) throw new AssertionError(message); }
    static <T> T edt(Callable<T> code) throws Exception { var task = new FutureTask<T>(code); SwingUtilities.invokeAndWait(task); return task.get(); }
    static Component find(Container root, String name) { for (var c : root.getComponents()) { if (name.equals(c.getName())) return c;
        if (c instanceof Container child) { var found = find(child, name); if (found != null) return found; } } return null; }
    static void mouse(Container root, String name) {
        var button = (JButton) find(root, name); require(button != null && button.isEnabled(), "Disabled " + name); button.setSize(230, 32);
        long now = System.currentTimeMillis(); button.dispatchEvent(new MouseEvent(button, MouseEvent.MOUSE_PRESSED, now, InputEvent.BUTTON1_DOWN_MASK, 10, 10, 1, false, MouseEvent.BUTTON1));
        button.dispatchEvent(new MouseEvent(button, MouseEvent.MOUSE_RELEASED, now + 1, 0, 10, 10, 1, false, MouseEvent.BUTTON1));
    }
    static void layout(Container root) { root.doLayout(); for (var c : root.getComponents()) if (c instanceof Container child) layout(child); }
    static void render(JComponent panel, int width, int height, Path file) throws Exception { edt(() -> {
        panel.setSize(width, height); layout(panel); layout(panel); var image = new BufferedImage(width, height, BufferedImage.TYPE_INT_RGB);
        var graphics = image.createGraphics(); panel.printAll(graphics); graphics.dispose(); ImageIO.write(image, "png", file.toFile()); return null;
    }); }
    static void settled(EdidPanel panel) throws Exception { long end = System.nanoTime() + 4_000_000_000L;
        while (edt(panel::busy) && System.nanoTime() < end) Thread.sleep(5); require(!edt(panel::busy), "Operation did not settle"); }
    public static void main(String[] args) throws Exception {
        Path run = Path.of(args[0]); Files.createDirectories(run); Path source = Path.of(args[1]); byte[] fileBefore = Files.readAllBytes(source);
        byte[] before = EdidFiles.read(source).bytes();
        edt(() -> { UIManager.setLookAndFeel("com.formdev.flatlaf.FlatLightLaf"); return null; });
        var panel = edt(() -> new EdidPanel(Locale.forLanguageTag("ru"), null, run.resolve("templates"), null));
        try {
            edt(() -> { panel.load(source); return null; }); settled(panel);
            edt(() -> { var editor = find(panel, "timingEditor"); ((JTabbedPane) editor.getParent()).setSelectedComponent(editor);
                ((JTextField) find(panel, "timingHBlank")).setText("800-80"); ((JTextField) find(panel, "timingHFront")).setText("480+48");
                mouse(panel, "timingPreview"); require(Arrays.equals(before, panel.document().bytes()), "Preview edited source"); return null; });
            render(panel, 800, 560, run.resolve("editor-ru-light-800.png"));
            edt(() -> { UIManager.setLookAndFeel("com.formdev.flatlaf.FlatDarkLaf"); SwingUtilities.updateComponentTreeUI(panel); return null; });
            render(panel, 960, 720, run.resolve("editor-ru-dark-960.png"));
            edt(() -> { mouse(panel, "timingApply"); require(panel.document().timings().getFirst().progressiveFrameHz() == 50.0, "Applied rate");
                panel.export(run.resolve("calculated-1080p50.bin")); return null; }); settled(panel);
            byte[] generated = Files.readAllBytes(run.resolve("calculated-1080p50.bin"));
            require(java.util.HexFormat.of().formatHex(Arrays.copyOfRange(generated, 54, 72)).equals("023a80d072382d40102c458000000000001e"), "Unexpected DTD encoding");
            require(Arrays.equals(fileBefore, Files.readAllBytes(source)), "Source file changed");
            require(Arrays.equals(Arrays.copyOfRange(before,128,before.length),Arrays.copyOfRange(generated,128,generated.length)), "Extension bytes changed");
            edt(() -> { mouse(panel, "timingUndo"); require(Arrays.equals(before, panel.document().bytes()), "Undo failed"); return null; });
            if (before.length > 128) {
                edt(() -> { var details = find(panel,"extensionDetails"); var scroll = SwingUtilities.getAncestorOfClass(JScrollPane.class,details);
                    ((JTabbedPane)scroll.getParent()).setSelectedComponent(scroll); return null; });
                render(panel,960,720,run.resolve("extensions-ru-dark-960.png"));
            }
        } finally { edt(() -> { panel.close(); return null; }); }
        require(Window.getWindows().length == 0, "Probe created a window");
        var report = Map.of("packagedMouseActions", true, "expressionInput", true, "previewPreservesDocument", true, "sourceFilePreserved", true,
                "exportExpectedDtdBytes", true, "undoRestoresBytes", true, "nativeWindowsCreated", 0, "hardwareVerified", false);
        new ObjectMapper().writerWithDefaultPrettyPrinter().writeValue(run.resolve("verification.json").toFile(), report);
        System.out.println(new ObjectMapper().writeValueAsString(report));
    }
}
