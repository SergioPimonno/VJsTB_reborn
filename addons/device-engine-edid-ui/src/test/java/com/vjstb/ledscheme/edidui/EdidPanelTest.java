package com.vjstb.ledscheme.edidui;

import com.vjstb.ledscheme.deviceedid.EdidReader;
import java.awt.Component;
import java.awt.Container;
import java.awt.event.InputEvent;
import java.awt.event.MouseEvent;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.ResourceBundle;
import java.util.concurrent.Callable;
import java.util.concurrent.FutureTask;
import javax.swing.*;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import static org.junit.jupiter.api.Assertions.*;

class EdidPanelTest {
    @TempDir Path temp;
    final List<EdidPanel> panels = new ArrayList<>();
    static <T> T edt(Callable<T> code) throws Exception {
        var call = new FutureTask<T>(code); SwingUtilities.invokeAndWait(call); return call.get();
    }
    static void await(Callable<Boolean> done) throws Exception {
        long end = System.nanoTime() + 4_000_000_000L;
        while (!done.call() && System.nanoTime() < end) Thread.sleep(5);
        assertTrue(done.call(), "Async operation did not settle");
    }
    static long workers() { return Thread.getAllStackTraces().keySet().stream().filter(t -> t.isAlive() && t.getName().equals("AVE-EDID-file")).count(); }
    EdidPanel panel(Locale locale, EdidPanel.FileDialogs dialogs) throws Exception {
        EdidPanel panel = edt(() -> new EdidPanel(locale, dialogs)); panels.add(panel); return panel;
    }
    Path fixture() throws Exception {
        Path file = temp.resolve("source.hex");
        try (var stream = getClass().getResourceAsStream("/synthetic-1080p60.hex")) { assertNotNull(stream); Files.copy(stream, file); }
        return file;
    }
    void load(EdidPanel panel, Path file) throws Exception { edt(() -> { panel.load(file); return null; }); await(() -> edt(() -> !panel.busy())); }
    static Component find(Container root, String name) {
        for (Component child : root.getComponents()) {
            if (name.equals(child.getName())) return child;
            if (child instanceof Container container) { var found = find(container, name); if (found != null) return found; }
        }
        return null;
    }
    static void mouse(Container panel, String name) {
        JButton button = (JButton) find(panel, name); assertNotNull(button); assertTrue(button.isEnabled());
        button.setSize(240, 32); long now = System.currentTimeMillis();
        button.dispatchEvent(new MouseEvent(button, MouseEvent.MOUSE_PRESSED, now, InputEvent.BUTTON1_DOWN_MASK, 10, 10, 1, false, MouseEvent.BUTTON1));
        button.dispatchEvent(new MouseEvent(button, MouseEvent.MOUSE_RELEASED, now + 1, 0, 10, 10, 1, false, MouseEvent.BUTTON1));
    }
    @AfterEach void close() throws Exception {
        edt(() -> { panels.forEach(EdidPanel::close); return null; }); await(() -> workers() == 0);
    }
    @Test void idleHasNoWorkerAndDisablesFileDependentActions() throws Exception {
        EdidPanel panel = panel(Locale.ENGLISH, null);
        edt(() -> {
            assertNull(panel.document()); assertFalse(panel.busy());
            for (String name : List.of("compare", "exportBin", "exportHex", "clear")) assertFalse(find(panel, name).isEnabled());
            assertTrue(find(panel, "open").isEnabled()); return null;
        });
        assertEquals(0, workers());
    }
    @Test void mouseOpenRendersDecodedReadOnlyTablesAndClearResets() throws Exception {
        Path input = fixture(); EdidPanel panel = panel(Locale.ENGLISH, new Dialogs(input, null));
        edt(() -> { mouse(panel, "open"); assertTrue(panel.busy()); assertFalse(find(panel, "open").isEnabled()); return null; });
        await(() -> edt(() -> !panel.busy()));
        edt(() -> {
            assertEquals("ABC", panel.document().identity().manufacturer());
            JTable table = (JTable) find(panel, "timings"); assertEquals(1, table.getRowCount());
            assertEquals("1920 × 1080", table.getValueAt(0, 1)); assertEquals(148.5, table.getValueAt(0, 3));
            assertFalse(table.isCellEditable(0, 1)); assertEquals(1, ((JTable) find(panel, "blocks")).getRowCount());
            mouse(panel, "clear"); assertNull(panel.document()); assertEquals(0, table.getRowCount()); return null;
        });
    }
    @Test void compareMouseReportsExactDifferenceWithoutReplacingLoadedDocument() throws Exception {
        Path input = fixture(), other = temp.resolve("other.bin");
        byte[] bytes = EdidReader.readHex(Files.readString(input)).bytes(); bytes[30] ^= 1; Files.write(other, bytes);
        EdidPanel panel = panel(Locale.ENGLISH, new Dialogs(other, null)); load(panel, input);
        edt(() -> { mouse(panel, "compare"); return null; }); await(() -> edt(() -> !panel.busy()));
        edt(() -> {
            JTable table = (JTable) find(panel, "differences"); assertEquals(1, table.getRowCount());
            assertEquals(30, table.getValueAt(0, 2)); assertTrue(panel.document().checksPassed());
            assertTrue(panel.statusText().contains("structural errors")); return null;
        });
    }
    @Test void compareIdenticalFileAndCancelledChooserDoNotChangeSource() throws Exception {
        Path input = fixture(); EdidPanel panel = panel(Locale.ENGLISH, new Dialogs(null, null)); load(panel, input);
        edt(() -> { mouse(panel, "open"); assertFalse(panel.busy()); panel.compare(input); return null; });
        await(() -> edt(() -> !panel.busy()));
        edt(() -> { assertTrue(panel.statusText().contains("identical")); assertEquals(0, ((JTable) find(panel, "differences")).getRowCount()); return null; });
    }
    @Test void exportUsesLoadedBytesAndNeverReplacesTarget() throws Exception {
        Path input = fixture(), output = temp.resolve("copy.bin"); byte[] original = EdidReader.readHex(Files.readString(input)).bytes();
        EdidPanel panel = panel(Locale.ENGLISH, new Dialogs(null, output)); load(panel, input);
        Files.writeString(input, "invalid after reading");
        edt(() -> { mouse(panel, "exportBin"); return null; }); await(() -> edt(() -> !panel.busy()));
        assertArrayEquals(original, Files.readAllBytes(output));
        edt(() -> { mouse(panel, "exportBin"); return null; }); await(() -> edt(() -> !panel.busy()));
        assertTrue(edt(panel::statusText).contains("already exists")); assertArrayEquals(original, Files.readAllBytes(output));
        try (var paths = Files.list(temp)) { assertTrue(paths.noneMatch(p -> p.getFileName().toString().startsWith(".edid-"))); }
    }
    @Test void damagedBytesRemainExportableWithExplicitWarning() throws Exception {
        Path input = fixture(), damaged = temp.resolve("damaged.bin"), output = temp.resolve("copy.hex");
        byte[] bytes = EdidReader.readHex(Files.readString(input)).bytes(); bytes[127] ^= 1; Files.write(damaged, bytes);
        EdidPanel panel = panel(Locale.ENGLISH, new Dialogs(null, output)); load(panel, damaged);
        assertFalse(edt(() -> panel.document().checksPassed())); assertNull(edt(() -> panel.document().identity()));
        edt(() -> { mouse(panel, "exportHex"); return null; }); await(() -> edt(() -> !panel.busy()));
        assertArrayEquals(bytes, EdidReader.readHex(Files.readString(output)).bytes());
        assertTrue(edt(panel::statusText).contains("not repaired"));
    }
    @Test void failedReadRetainsPriorDocumentAndRejectsConcurrentAction() throws Exception {
        Path input = fixture(), invalid = temp.resolve("invalid.hex"); Files.writeString(invalid, "GG");
        EdidPanel panel = panel(Locale.ENGLISH, null); load(panel, input);
        edt(() -> { panel.load(invalid); assertThrows(IllegalStateException.class, () -> panel.load(input)); return null; });
        await(() -> edt(() -> !panel.busy()));
        assertEquals("ABC", edt(() -> panel.document().identity().manufacturer()));
        assertTrue(edt(panel::statusText).contains("Expected a regular BIN / HEX"));
    }
    @Test void closeDiscardsQueuedCompletionAndStopsWorker() throws Exception {
        Path input = fixture(); EdidPanel panel = panel(Locale.ENGLISH, null);
        edt(() -> { panel.load(input); panel.close(); return null; });
        await(() -> workers() == 0);
        edt(() -> { assertNull(panel.document()); assertFalse(find(panel, "open").isEnabled()); assertThrows(IllegalStateException.class, () -> panel.load(input)); return null; });
    }
    @Test void wrongExportExtensionIsRejectedWithoutWriting() throws Exception {
        Path input = fixture(), output = temp.resolve("wrong.txt"); EdidPanel panel = panel(Locale.forLanguageTag("ru"), new Dialogs(null, output)); load(panel, input);
        edt(() -> { mouse(panel, "exportBin"); assertFalse(panel.busy()); assertTrue(panel.statusText().contains(".bin")); return null; });
        assertFalse(Files.exists(output));
    }
    @Test void bothLocalesHaveCompleteMessagesAndButtonsWithoutEllipsis() throws Exception {
        var english = ResourceBundle.getBundle("com.vjstb.ledscheme.edidui.messages", Locale.ROOT);
        var russian = ResourceBundle.getBundle("com.vjstb.ledscheme.edidui.messages", Locale.forLanguageTag("ru"));
        assertEquals(english.keySet(), russian.keySet());
        for (Locale locale : List.of(Locale.ENGLISH, Locale.forLanguageTag("ru"))) {
            EdidPanel panel = panel(locale, null);
            edt(() -> { for (String name : List.of("open", "compare", "clear", "exportBin", "exportHex", "help")) {
                JButton button = (JButton) find(panel, name); assertFalse(button.getText().contains("…")); assertFalse(button.getText().contains("..."));
                assertNotNull(button.getAccessibleContext().getAccessibleName());
            } return null; });
        }
    }
    @Test void extensionDetailsUseParsedFieldsAndClearResetsThem() throws Exception {
        byte[] source = EdidReader.readHex(Files.readString(fixture())).bytes(); byte[] bytes = java.util.Arrays.copyOf(source,256);
        bytes[126]=1; EdidTimingPanelTest.checksum(bytes,0); bytes[128]=2; bytes[129]=3; bytes[130]=6; bytes[131]=0x40; bytes[132]=0x41; bytes[133]=(byte)0x90;
        EdidTimingPanelTest.checksum(bytes,128); Path input=temp.resolve("cta.bin"); Files.write(input,bytes);
        var panel=panel(Locale.ENGLISH,null); load(panel,input);
        edt(() -> { var details=(JTextArea)find(panel,"extensionDetails"); assertTrue(details.getText().contains("16 (native)"));
            assertTrue(details.getText().contains("Basic audio flag: Yes")); assertFalse(details.isEditable());
            assertEquals("Partial interpretation",((JTable)find(panel,"blocks")).getValueAt(1,3));
            mouse(panel,"clear"); assertFalse(details.getText().contains("16 (native)")); return null; });
    }
    private record Dialogs(Path input, Path output) implements EdidPanel.FileDialogs {
        public Path open(Component owner, Path current) { assertTrue(SwingUtilities.isEventDispatchThread()); return input; }
        public Path save(Component owner, Path current, String extension) { assertTrue(SwingUtilities.isEventDispatchThread()); return output; }
    }
}
