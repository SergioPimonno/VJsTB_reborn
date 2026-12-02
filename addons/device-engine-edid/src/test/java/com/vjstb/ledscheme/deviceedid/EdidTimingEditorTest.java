package com.vjstb.ledscheme.deviceedid;

import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.HexFormat;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import static com.vjstb.ledscheme.deviceedid.EdidReaderTest.*;
import static org.junit.jupiter.api.Assertions.*;

class EdidTimingEditorTest {
    @TempDir Path temp;
    static EdidTimingEditor.Timing p50() { return new EdidTimingEditor.Timing(148_500_000, 1920, 720, 1080, 45, 528, 44, 4, 5, true, true); }
    @Test void generatesIndependentlySpecified1080p50Dtd() throws Exception {
        byte[] before = fixture(); var source = EdidReader.read(before); var result = EdidTimingEditor.replace(source, 0, p50());
        byte[] expected = HexFormat.of().parseHex("023a80d072382d40102c458000000000001e");
        assertArrayEquals(expected, Arrays.copyOfRange(result.document().bytes(), 54, 72));
        assertArrayEquals(before, source.bytes()); assertTrue(result.document().checksPassed());
        assertEquals(50.0, result.document().timings().getFirst().progressiveFrameHz());
        assertTrue(result.limitations().contains("other_modes_ranges_and_extensions_preserved_not_reconciled"));
        assertThrows(UnsupportedOperationException.class, () -> result.limitations().clear());
    }
    @Test void preservesUnknownDamagedExtensionAndUnselectedBaseBytes() throws Exception {
        byte[] before = Arrays.copyOf(fixture(), 256); before[126] = 1; checksum(before, 0);
        before[128] = (byte) 0xf0; before[151] = 0x55; // Deliberately bad extension checksum.
        var result = EdidTimingEditor.replace(EdidReader.read(before), 0, p50()); byte[] after = result.document().bytes();
        for (int i = 0; i < before.length; i++) if (!(i >= 54 && i < 72) && i != 127) assertEquals(before[i], after[i], "byte " + i);
        assertFalse(result.document().checksPassed()); assertEquals(0, result.document().blocks().getFirst().checksumRemainder());
        assertEquals(EdidReader.read(before).blocks().get(1), result.document().blocks().get(1));
    }
    @Test void highBitsAndPhysicalDimensionsArePreservedWithoutClamping() throws Exception {
        byte[] before = fixture(); before[66] = 0x34; before[67] = 0x56; before[68] = 0x12; checksum(before, 0);
        var timing = new EdidTimingEditor.Timing(100_000_000, 2800, 1600, 2000, 240, 300, 400, 50, 35, false, true);
        var result = EdidTimingEditor.replace(EdidReader.read(before), 0, timing);
        byte[] expected = HexFormat.of().parseHex("1027f040a6d0f0702c90235e34561200001c");
        assertArrayEquals(expected, Arrays.copyOfRange(result.document().bytes(), 54, 72));
        var read = result.document().timings().getFirst(); assertEquals(300, read.horizontalSyncOffset()); assertEquals(400, read.horizontalSyncWidth());
        assertEquals(50, read.verticalSyncOffsetEncoded()); assertEquals(35, read.verticalSyncWidthEncoded());
    }
    @ParameterizedTest @ValueSource(ints = {0, 1, 2, 3})
    void editsOnlySelectedExistingDtd(int slot) throws Exception {
        byte[] source = fixture(); for (int i = 1; i < 4; i++) System.arraycopy(source, 54, source, 54 + 18 * i, 18); checksum(source, 0);
        var result = EdidTimingEditor.replace(EdidReader.read(source), slot, p50());
        assertEquals(50.0, result.document().timings().get(slot).progressiveFrameHz());
        for (var change : result.diff().changes()) assertTrue(change.offset() == 127 || (change.offset() >= 54 + slot * 18 && change.offset() < 72 + slot * 18));
    }
    @ParameterizedTest @ValueSource(longs = {0, 9_990_000, 148_351_648, 655_360_000, Long.MAX_VALUE})
    void rejectsClockThatNeedsRoundingOrExceedsRange(long clock) {
        assertThrows(IllegalArgumentException.class, () -> new EdidTimingEditor.Timing(clock, 1920, 280, 1080, 45, 88, 44, 4, 5, true, true));
    }
    @ParameterizedTest @CsvSource({"0,0", "0,4096", "1,0", "2,4096", "3,4096", "4,0", "4,1024", "5,1024", "6,64", "7,64", "1,132", "3,9"})
    void rejectsBitfieldOverflowOrNonpositiveBackPorch(int index, int invalid) {
        int[] values = {1920, 280, 1080, 45, 88, 44, 4, 5}; values[index] = invalid;
        assertThrows(IllegalArgumentException.class, () -> new EdidTimingEditor.Timing(148_500_000,
                values[0], values[1], values[2], values[3], values[4], values[5], values[6], values[7], true, true));
    }
    @Test void acceptsLargestRepresentableFieldsAndClock() throws Exception {
        var timing = new EdidTimingEditor.Timing(655_350_000, 4095, 4095, 4095, 4095, 1023, 1023, 63, 63, true, false);
        var result = EdidTimingEditor.replace(EdidReader.read(fixture()), 0, timing); var read = result.document().timings().getFirst();
        assertEquals(655_350_000, read.pixelClockHz()); assertEquals(4095, read.horizontalActive()); assertEquals(4095, read.verticalBlankingEncoded());
        assertEquals(1023, read.horizontalSyncWidth()); assertEquals(63, read.verticalSyncOffsetEncoded());
    }
    @Test void rejectsDisplayDescriptorsInvalidSlotsAndDamagedBase() throws Exception {
        var source = EdidReader.read(fixture()); assertThrows(IllegalArgumentException.class, () -> EdidTimingEditor.replace(source, 1, p50()));
        assertThrows(IllegalArgumentException.class, () -> EdidTimingEditor.replace(source, -1, p50()));
        assertThrows(IllegalArgumentException.class, () -> EdidTimingEditor.replace(source, 4, p50()));
        byte[] damaged = fixture(); damaged[127] ^= 1;
        assertThrows(IllegalArgumentException.class, () -> EdidTimingEditor.replace(EdidReader.read(damaged), 0, p50()));
    }
    @ParameterizedTest @ValueSource(ints = {0x9e, 0x3e, 0x10, 0x1f})
    void rejectsUnsupportedSourceFlags(int flags) throws Exception {
        byte[] source = fixture(); source[71] = (byte) flags; checksum(source, 0);
        assertThrows(IllegalArgumentException.class, () -> EdidTimingEditor.replace(EdidReader.read(source), 0, p50()));
    }
    @ParameterizedTest @ValueSource(ints = {69, 70})
    void bordersMakeRefreshUnknownAndPreventEditing(int field) throws Exception {
        byte[] source = fixture(); source[field] = 1; checksum(source, 0); var read = EdidReader.read(source);
        assertNull(read.timings().getFirst().progressiveFrameHz()); assertTrue(issue(read, "border_not_interpreted"));
        assertThrows(IllegalArgumentException.class, () -> EdidTimingEditor.replace(read, 0, p50()));
    }
    @Test void spwgLayoutRemainsRawAndCannotBeEdited() throws Exception {
        byte[] source = fixture(); System.arraycopy(source, 54, source, 72, 18);
        source[93] = (byte) 0xfe; source[111] = (byte) 0xfe; source[121] = 1; source[122] = 0; checksum(source, 0);
        var read = EdidReader.read(source); assertNotNull(read.identity()); assertTrue(read.timings().isEmpty()); assertTrue(issue(read, "spwg_not_decoded"));
        assertArrayEquals(source, read.bytes()); assertThrows(IllegalArgumentException.class, () -> EdidTimingEditor.replace(read, 1, p50()));
    }
    private String[] cli(Path source, Path target) { return new String[]{"set-dtd", source.toString(), target.toString(), "0", "148500000", "1920", "720", "1080", "45", "528", "44", "4", "5", "+", "+"}; }
    @Test void cliWritesNewFileReportsChangesAndNeverReplacesInput() throws Exception {
        Path source = temp.resolve("source.bin"), target = temp.resolve("edited.hex"); byte[] before = fixture(); Files.write(source, before);
        var output = new ByteArrayOutputStream(); var error = new ByteArrayOutputStream();
        assertEquals(0, EdidCli.run(cli(source, target), new PrintStream(output), new PrintStream(error)));
        assertEquals(50.0, EdidFiles.read(target).timings().getFirst().progressiveFrameHz()); assertArrayEquals(before, Files.readAllBytes(source));
        assertTrue(output.toString().contains("not_device_verified")); assertTrue(output.toString().contains("Changed byte offsets"));
        assertEquals(2, EdidCli.run(cli(source, source), new PrintStream(output), new PrintStream(error))); assertArrayEquals(before, Files.readAllBytes(source));
    }
    @Test void cliRejectsBadPolarityAndNonrepresentableClockWithoutOutput() throws Exception {
        Path source = temp.resolve("source.bin"), target = temp.resolve("edited.bin"); Files.write(source, fixture());
        var stream = new PrintStream(new ByteArrayOutputStream()); var args = cli(source, target); args[13] = "true";
        assertEquals(2, EdidCli.run(args, stream, stream)); assertFalse(Files.exists(target));
        args = cli(source, target); args[4] = "148351648"; assertEquals(2, EdidCli.run(args, stream, stream)); assertFalse(Files.exists(target));
    }
}
