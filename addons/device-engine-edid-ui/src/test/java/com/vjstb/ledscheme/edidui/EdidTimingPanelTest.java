package com.vjstb.ledscheme.edidui;

import com.vjstb.ledscheme.deviceedid.EdidFiles;
import com.vjstb.ledscheme.deviceedid.EdidReader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import javax.swing.*;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import static com.vjstb.ledscheme.edidui.EdidPanelTest.*;
import static org.junit.jupiter.api.Assertions.*;

/** Prevents stale previews, rounded EDID values, writes to source files, and undo crossing document boundaries. */
class EdidTimingPanelTest {
    @TempDir Path temp;
    final List<EdidPanel> panels = new ArrayList<>();
    EdidPanel loaded(Path file) throws Exception {
        var panel = edt(() -> new EdidPanel(Locale.ENGLISH)); panels.add(panel);
        edt(() -> { panel.load(file); return null; }); await(() -> edt(() -> !panel.busy()));
        edt(() -> { var editor = find(panel, "timingEditor"); ((JTabbedPane) editor.getParent()).setSelectedComponent(editor); return null; });
        return panel;
    }
    Path fixture() throws Exception {
        Path file = temp.resolve("source.hex");
        try (var stream = getClass().getResourceAsStream("/synthetic-1080p60.hex")) { Files.copy(stream, file); }
        return file;
    }
    static void field(EdidPanel panel, String key, String value) { ((JTextField) find(panel, key)).setText(value); }
    static void mode50(EdidPanel panel) { field(panel, "timingHBlank", "800-80"); field(panel, "timingHFront", "480+48"); }
    static String result(EdidPanel panel) { return ((JTextArea) find(panel, "timingResult")).getText(); }
    @AfterEach void close() throws Exception { edt(() -> { panels.forEach(EdidPanel::close); return null; }); await(() -> workers() == 0); }

    @Test void calculateApplyExportAndUndoPreserveSourceBytes() throws Exception {
        Path input = fixture(), output = temp.resolve("edited.bin"); byte[] fileBytes = Files.readAllBytes(input);
        var panel = loaded(input); byte[] original = edt(() -> panel.document().bytes());
        edt(() -> {
            mode50(panel); mouse(panel, "timingPreview"); assertTrue(result(panel).contains("50.000000"));
            assertArrayEquals(original, panel.document().bytes()); assertFalse(panel.modified());
            mouse(panel, "timingApply"); assertTrue(panel.modified());
            assertEquals(50.0, panel.document().timings().getFirst().progressiveFrameHz());
            assertFalse(find(panel, "timingApply").isEnabled()); panel.export(output); return null;
        });
        await(() -> edt(() -> !panel.busy()));
        assertEquals(50.0, EdidFiles.read(output).timings().getFirst().progressiveFrameHz());
        assertArrayEquals(fileBytes, Files.readAllBytes(input));
        edt(() -> { mouse(panel, "timingUndo"); assertArrayEquals(original, panel.document().bytes()); assertFalse(panel.modified()); return null; });
        assertEquals(50.0, EdidFiles.read(output).timings().getFirst().progressiveFrameHz());
    }
    @Test void editedFieldsInvalidatePreviewAndUnchangedTimingCannotBeApplied() throws Exception {
        var panel = loaded(fixture());
        edt(() -> {
            mouse(panel, "timingPreview"); assertFalse(find(panel, "timingApply").isEnabled());
            mode50(panel); mouse(panel, "timingPreview"); assertTrue(find(panel, "timingApply").isEnabled());
            field(panel, "timingClock", "148500001"); assertFalse(find(panel, "timingApply").isEnabled());
            mouse(panel, "timingPreview"); assertTrue(result(panel).contains("10000 Hz")); assertFalse(panel.modified());
            field(panel, "timingClock", "148500000"); mouse(panel, "timingPreview");
            ((JCheckBox) find(panel, "timingHPositive")).doClick(); assertFalse(find(panel, "timingApply").isEnabled()); return null;
        });
    }
    @ParameterizedTest @CsvSource({"timingHActive,1920.5", "timingHActive,1920junk", "timingHActive,1/0",
            "timingHActive,4096", "timingHFront,1024", "timingVFront,64", "timingVSync,0", "timingHBlank,50", "timingClock,9999999"})
    void invalidInputNeverEditsOrEnablesApply(String key, String value) throws Exception {
        var panel = loaded(fixture()); var original = edt(() -> panel.document().bytes());
        edt(() -> { field(panel, key, value); mouse(panel, "timingPreview");
            assertTrue(result(panel).startsWith("Cannot calculate:")); assertFalse(find(panel, "timingApply").isEnabled());
            assertArrayEquals(original, panel.document().bytes()); return null; });
    }
    @Test void secondDescriptorUsesItsRealSlotAndRetainsUnknownExtension() throws Exception {
        byte[] source = EdidFiles.read(fixture()).bytes(); byte[] bytes = Arrays.copyOf(source, 256);
        Arrays.fill(bytes, 54, 72, (byte) 0); System.arraycopy(source, 54, bytes, 72, 18);
        bytes[126] = 1; bytes[128] = (byte) 0xf0; checksum(bytes, 0); checksum(bytes, 128);
        Path input = temp.resolve("second.bin"); Files.write(input, bytes); var panel = loaded(input);
        edt(() -> { assertTrue(((JComboBox<?>) find(panel, "timingSlot")).getSelectedItem().toString().startsWith("DTD 2"));
            mode50(panel); mouse(panel, "timingPreview"); mouse(panel, "timingApply");
            byte[] after = panel.document().bytes(); assertArrayEquals(Arrays.copyOfRange(bytes, 54, 72), Arrays.copyOfRange(after, 54, 72));
            assertArrayEquals(Arrays.copyOfRange(bytes, 128, 256), Arrays.copyOfRange(after, 128, 256));
            assertEquals(72, panel.document().timings().getFirst().offset()); assertEquals(50.0, panel.document().timings().getFirst().progressiveFrameHz()); return null; });
    }
    @Test void loadingAnotherDocumentResetsHistoryButFailedLoadKeepsIt() throws Exception {
        Path input = fixture(); var panel = loaded(input); Path invalid = temp.resolve("invalid.hex"); Files.writeString(invalid, "GG");
        edt(() -> { mode50(panel); mouse(panel, "timingPreview"); mouse(panel, "timingApply"); panel.load(invalid);
            assertFalse(find(panel, "timingPreview").isEnabled()); assertFalse(find(panel, "timingUndo").isEnabled()); return null; });
        await(() -> edt(() -> !panel.busy()));
        edt(() -> { assertTrue(find(panel, "timingUndo").isEnabled()); panel.load(input); return null; });
        await(() -> edt(() -> !panel.busy()));
        edt(() -> { assertFalse(find(panel, "timingUndo").isEnabled()); assertFalse(panel.modified()); return null; });
    }
    @Test void controlZBindingRestoresMostRecentEditAndClearDropsHistory() throws Exception {
        var panel = loaded(fixture());
        edt(() -> {
            mode50(panel); mouse(panel, "timingPreview"); mouse(panel, "timingApply");
            field(panel, "timingClock", "(148500000/10)*8"); mouse(panel, "timingPreview"); mouse(panel, "timingApply");
            assertEquals(40.0, panel.document().timings().getFirst().progressiveFrameHz());
            var binding = panel.getInputMap(JComponent.WHEN_ANCESTOR_OF_FOCUSED_COMPONENT).get(KeyStroke.getKeyStroke("control Z"));
            assertEquals("undoTiming", binding); panel.getActionMap().get(binding).actionPerformed(null);
            assertEquals(50.0, panel.document().timings().getFirst().progressiveFrameHz());
            mouse(panel, "clear"); assertFalse(find(panel, "timingUndo").isEnabled()); assertFalse(find(panel, "timingPreview").isEnabled()); return null;
        });
    }
    @Test void unsupportedAndDamagedBaseStayViewOnly() throws Exception {
        byte[] source = EdidFiles.read(fixture()).bytes(); source[69] = 1; checksum(source, 0);
        Path input = temp.resolve("border.bin"); Files.write(input, source); var border = loaded(input);
        source[127] ^= 1; Path bad = temp.resolve("bad.bin"); Files.write(bad, source); var damaged = loaded(bad);
        edt(() -> { for (var panel : List.of(border, damaged)) { assertFalse(find(panel, "timingPreview").isEnabled());
            assertEquals(0, ((JComboBox<?>) find(panel, "timingSlot")).getItemCount()); assertTrue(find(panel, "exportBin").isEnabled()); } return null; });
    }
    static void checksum(byte[] bytes, int offset) { int sum = 0; for (int i = offset; i < offset + 127; i++) sum += bytes[i] & 255; bytes[offset + 127] = (byte) -sum; }
}
