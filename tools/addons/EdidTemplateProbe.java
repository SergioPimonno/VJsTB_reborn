import com.fasterxml.jackson.databind.ObjectMapper;
import com.vjstb.ledscheme.deviceedid.EdidFiles;
import com.vjstb.ledscheme.edidui.EdidTemplateStore;
import com.vjstb.ledscheme.edidui.EdidPanel;
import com.vjstb.ledscheme.edidui.EdidLibraryPanel;
import static com.vjstb.ledscheme.edidui.EdidTemplateStore.*;
import java.nio.file.*;
import java.util.*;
import java.awt.*;
import java.awt.image.BufferedImage;
import java.util.concurrent.Callable;
import java.util.concurrent.FutureTask;
import javax.swing.*;
import javax.imageio.ImageIO;

/** Execute against the JARs unpacked by the host-only package probe. No UI, network, or user-library access. */
public final class EdidTemplateProbe {
    static void require(boolean value, String message) { if (!value) throw new AssertionError(message); }
    static <T> T edt(Callable<T> code) throws Exception { var task = new FutureTask<T>(code); SwingUtilities.invokeAndWait(task); return task.get(); }
    static void layout(Container root) { root.doLayout(); for (var c : root.getComponents()) if (c instanceof Container child) layout(child); }
    static Component find(Container root, String name) { for (var c : root.getComponents()) { if (name.equals(c.getName())) return c;
        if (c instanceof Container child) { var found = find(child, name); if (found != null) return found; } } return null; }
    static void render(JComponent panel, int width, int height, Path file) throws Exception { edt(() -> {
        panel.setSize(width, height); layout(panel); layout(panel); var image = new BufferedImage(width, height, BufferedImage.TYPE_INT_RGB);
        var graphics = image.createGraphics(); panel.printAll(graphics); graphics.dispose(); ImageIO.write(image, "png", file.toFile()); return null;
    }); }
    static void settle(EdidPanel panel) throws Exception { long end=System.nanoTime()+4_000_000_000L;
        while(edt(panel::busy)&&System.nanoTime()<end) Thread.sleep(5); require(!edt(panel::busy),"Operation did not settle"); }
    static void mouse(Container panel,String name) {
        var button=(JButton)find(panel,name);require(button!=null&&button.isEnabled(),"Disabled "+name);button.setSize(230,32);
        long now=System.currentTimeMillis();button.dispatchEvent(new java.awt.event.MouseEvent(button,java.awt.event.MouseEvent.MOUSE_PRESSED,now,
                java.awt.event.InputEvent.BUTTON1_DOWN_MASK,10,10,1,false,java.awt.event.MouseEvent.BUTTON1));
        button.dispatchEvent(new java.awt.event.MouseEvent(button,java.awt.event.MouseEvent.MOUSE_RELEASED,now+1,0,10,10,1,false,java.awt.event.MouseEvent.BUTTON1));
    }
    public static void main(String[] args) throws Exception {
        Path run = Path.of(args[0]); Files.createDirectories(run);
        var source = EdidFiles.read(Path.of(args[1]));
        var author = new EdidTemplateStore(run.resolve("author"));
        var metadata = new Metadata("Synthetic 1080p60 — не устройство", Scope.TEAM, "Fixture team", "ABC", "Fixture", "Synthetic input",
                "1920x1080p60", "fixture-1", Origin.SYNTHETIC, "Repository synthetic fixture", Claim.UNVERIFIED, "");
        var saved = author.save(metadata, source); Path portable = run.resolve("portable" + EXTENSION); author.exportFile(saved.id(), portable);
        var receiver = new EdidTemplateStore(run.resolve("receiver")); var imported = receiver.importFile(portable);
        require(Arrays.equals(source.bytes(), imported.document().bytes()), "EDID round-trip failed");
        require(imported.metadata().equals(metadata) && imported.id().equals(saved.id()), "Provenance or ID changed");
        require(imported.metadata().claim() == Claim.UNVERIFIED, "Import upgraded verification");
        try { receiver.importFile(portable); throw new AssertionError("Duplicate replaced"); } catch (FileAlreadyExistsException expected) { }
        var catalog = receiver.list(); require(catalog.entries().size() == 1 && catalog.problems().isEmpty(), "Catalog mismatch");
        edt(() -> { UIManager.setLookAndFeel("com.formdev.flatlaf.FlatLightLaf"); return null; });
        var panel = edt(() -> new EdidPanel(Locale.forLanguageTag("ru"), null, run.resolve("receiver"), null));
        try {
            edt(() -> { var library = find(panel, "library"); ((JTabbedPane) library.getParent()).setSelectedComponent(library); return null; });
            long end = System.nanoTime() + 4_000_000_000L; while (edt(panel::busy) && System.nanoTime() < end) Thread.sleep(5);
            require(!edt(panel::busy), "Template UI did not settle");
            edt(() -> { var table = (JTable) find(panel, "templateTable"); require(table.getRowCount() == 1, "Packaged library UI failed"); table.setRowSelectionInterval(0, 0); return null; });
            render(panel, 800, 560, run.resolve("library-ru-light-800.png"));
            edt(() -> { UIManager.setLookAndFeel("com.formdev.flatlaf.FlatDarkLaf"); SwingUtilities.updateComponentTreeUI(panel); return null; });
            render(panel, 960, 720, run.resolve("library-ru-dark-960.png"));
            var constructor = Class.forName("com.vjstb.ledscheme.edidui.TemplateForm").getDeclaredConstructor(EdidPanel.class, com.vjstb.ledscheme.deviceedid.EdidReader.Document.class);
            constructor.setAccessible(true);
            var form = edt(() -> (JPanel) constructor.newInstance(panel, source));
            Dimension preferred = edt(form::getPreferredSize); render(form, preferred.width, preferred.height, run.resolve("provenance-form.png"));
        } finally { edt(() -> { panel.close(); return null; }); }
        var sharedDialogs=new EdidLibraryPanel.Dialogs() {
            public Metadata metadata(Component owner,com.vjstb.ledscheme.deviceedid.EdidReader.Document d){return null;}
            public Path importFile(Component owner){return null;} public Path exportFile(Component owner,String id){return null;}
            public Path sharedDirectory(Component owner){return run.resolve("receiver");}
        };
        var sharedPanel=edt(() -> new EdidPanel(Locale.forLanguageTag("ru"),null,run.resolve("ui-receiver"),sharedDialogs));
        try {
            edt(() -> {var library=find(sharedPanel,"library");((JTabbedPane)library.getParent()).setSelectedComponent(library);return null;});settle(sharedPanel);
            edt(() -> {mouse(sharedPanel,"templateChooseShared");return null;});settle(sharedPanel);
            edt(() -> {((JTable)find(sharedPanel,"templateTable")).setRowSelectionInterval(0,0);return null;});
            render(sharedPanel,960,720,run.resolve("shared-library-ru-dark-960.png"));
            edt(() -> {mouse(sharedPanel,"templateCopy");return null;});settle(sharedPanel);
            var received=new EdidTemplateStore(run.resolve("ui-receiver")).load(saved.id());
            require(received.metadata().equals(metadata)&&Arrays.equals(source.bytes(),received.document().bytes()),"Shared copy lost provenance/bytes");
            edt(() -> {((JComboBox<?>)find(sharedPanel,"templateLocation")).setSelectedIndex(0);return null;});settle(sharedPanel);
            edt(() -> {UIManager.setLookAndFeel("com.formdev.flatlaf.FlatLightLaf");SwingUtilities.updateComponentTreeUI(sharedPanel);
                ((JTable)find(sharedPanel,"templateTable")).setRowSelectionInterval(0,0);return null;});
            render(sharedPanel,800,560,run.resolve("personal-library-ru-light-800.png"));
            edt(() -> {mouse(sharedPanel,"help");require(((JTextArea)find(sharedPanel,"guide")).getText().contains("Общая папка"),"Guide missing");return null;});
            render(sharedPanel,960,720,run.resolve("guide-ru-light-960.png"));
        } finally {edt(() -> {sharedPanel.close();return null;});}
        require(Window.getWindows().length == 0, "Probe created a window");
        Map<String, Object> report = new LinkedHashMap<>(Map.of("byteExactRoundTrip", true, "provenancePreserved", true, "duplicatePreserved", true,
                "sha256", imported.sha256(), "declaredClaim", imported.metadata().claim(), "declaredScope", imported.metadata().scope(),
                "hardwareVerified", false, "cloudSync", false, "templateBytes", Files.size(portable), "headlessLibraryUi", true));
        report.put("sharedFolderMouseTransfer",true);report.put("inAppGuide",true);
        new ObjectMapper().writerWithDefaultPrettyPrinter().writeValue(run.resolve("verification.json").toFile(), report);
        System.out.println(new ObjectMapper().writeValueAsString(report));
    }
}
