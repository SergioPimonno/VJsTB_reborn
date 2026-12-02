package com.vjstb.ledscheme.deviceedid;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;

import static org.junit.jupiter.api.Assertions.*;

class EdidReaderTest {
    static byte[] fixture() throws IOException {
        try (var stream = EdidReaderTest.class.getResourceAsStream("/synthetic-1080p60.hex")) {
            assertNotNull(stream);
            return EdidReader.readHex(new String(stream.readAllBytes(), StandardCharsets.US_ASCII)).bytes();
        }
    }
    static void checksum(byte[] bytes, int block) {
        int start = block * 128, sum = 0;
        for (int i = start; i < start + 127; i++) sum += bytes[i] & 255;
        bytes[start + 127] = (byte) -sum;
    }
    static boolean issue(EdidReader.Document d, String code) {
        return d.issues().stream().anyMatch(i -> i.code().equals(code));
    }

    @Test void decodesIndependentlySpecified1080p60AndUnsignedIdentity() throws Exception {
        var d = EdidReader.read(fixture());
        assertTrue(d.checksPassed());
        assertEquals(new EdidReader.Identity("ABC", 0x1234, 4_294_967_295L), d.identity());
        assertEquals(1, d.timings().size());
        var t = d.timings().getFirst();
        assertEquals(148_500_000L, t.pixelClockHz());
        assertEquals(1920, t.horizontalActive()); assertEquals(280, t.horizontalBlanking());
        assertEquals(1080, t.verticalActiveEncoded()); assertEquals(45, t.verticalBlankingEncoded());
        assertEquals(88, t.horizontalSyncOffset()); assertEquals(44, t.horizontalSyncWidth());
        assertEquals(4, t.verticalSyncOffsetEncoded()); assertEquals(5, t.verticalSyncWidthEncoded());
        assertEquals(60.0, t.progressiveFrameHz()); assertTrue(t.geometryChecksPassed());
        assertFalse(t.interlaced()); assertTrue(issue(d, "other_base_fields_not_decoded"));
    }
    @ParameterizedTest @ValueSource(ints = {0, 1, 127, 129, 255, 32769, 32896})
    void rejectsTruncatedAndOversizedInput(int size) {
        assertThrows(IllegalArgumentException.class, () -> EdidReader.read(new byte[size]));
    }
    @Test void maximumBlockCountIsBoundedAndPreserved() throws Exception {
        byte[] bytes = Arrays.copyOf(fixture(), EdidReader.MAX_BYTES);
        bytes[126] = (byte) 255; checksum(bytes, 0);
        var d = EdidReader.read(bytes);
        assertTrue(d.checksPassed()); assertEquals(256, d.blocks().size());
        assertArrayEquals(bytes, EdidReader.readHex(d.hex()).bytes());
    }
    @Test void badChecksumDoesNotYieldIdentityOrModes() throws Exception {
        byte[] bytes = fixture(); bytes[10] ^= 1;
        var d = EdidReader.read(bytes);
        assertFalse(d.checksPassed()); assertTrue(issue(d, "checksum"));
        assertNull(d.identity()); assertTrue(d.timings().isEmpty()); assertArrayEquals(bytes, d.bytes());
    }
    @Test void badHeaderWithCorrectChecksumStillFails() throws Exception {
        byte[] bytes = fixture(); bytes[1] = 0; checksum(bytes, 0);
        var d = EdidReader.read(bytes);
        assertFalse(d.checksPassed()); assertTrue(issue(d, "header"));
        assertNull(d.identity()); assertTrue(d.timings().isEmpty());
    }
    @ParameterizedTest @ValueSource(ints = {3, 4})
    void handlesOnlyDeclaredBaseVersions(int revision) throws Exception {
        byte[] bytes = fixture(); bytes[19] = (byte) revision; checksum(bytes, 0);
        assertEquals(1, EdidReader.read(bytes).timings().size());
    }
    @ParameterizedTest @ValueSource(ints = {0, 2, 5, 255})
    void unsupportedRevisionIsPreservedNotDecoded(int revision) throws Exception {
        byte[] bytes = fixture(); bytes[19] = (byte) revision; checksum(bytes, 0);
        var d = EdidReader.read(bytes);
        assertTrue(issue(d, "base_version_not_decoded")); assertNull(d.identity());
        assertTrue(d.timings().isEmpty()); assertArrayEquals(bytes, d.bytes());
    }
    @Test void undeclaredExtraAndMissingExtensionAreBothErrors() throws Exception {
        byte[] extra = Arrays.copyOf(fixture(), 256);
        assertTrue(issue(EdidReader.read(extra), "extension_count"));
        byte[] missing = fixture(); missing[126] = 1; checksum(missing, 0);
        assertTrue(issue(EdidReader.read(missing), "extension_count"));
    }
    @ParameterizedTest @ValueSource(ints = {2, 0x70, 0xf0})
    void extensionPayloadAndChecksumAreRetainedWithoutClaimingDecode(int tag) throws Exception {
        byte[] bytes = Arrays.copyOf(fixture(), 256); bytes[126] = 1; checksum(bytes, 0);
        bytes[128] = (byte) tag; bytes[137] = (byte) 0xf9; bytes[212] = 0x42; checksum(bytes, 1);
        var d = EdidReader.read(bytes);
        assertTrue(d.checksPassed()); assertEquals(tag, d.blocks().get(1).tag());
        assertTrue(d.blocks().get(1).interpretation().contains("not decoded"));
        assertTrue(issue(d, tag == 0xf0 ? "extension_not_decoded" : "extension_revision_not_decoded"));
        if (tag != 0xf0) assertTrue(d.extensions().getFirst().dataBlocks().isEmpty());
        assertArrayEquals(bytes, EdidReader.readHex(d.hex()).bytes());
        bytes[137] ^= 1;
        var damaged = EdidReader.read(bytes);
        assertFalse(damaged.checksPassed());
        assertTrue(damaged.issues().stream().anyMatch(i -> i.code().equals("checksum") && i.block() == 1));
        assertNotNull(damaged.identity()); // Base checksum is independent of extension damage.
    }
    @ParameterizedTest @ValueSource(ints = {0x0043, 0x7c43, 0x8443})
    void invalidManufacturerIsUnknownNotInvented(int value) throws Exception {
        byte[] bytes = fixture(); bytes[8] = (byte) (value >> 8); bytes[9] = (byte) value; checksum(bytes, 0);
        var d = EdidReader.read(bytes);
        assertFalse(d.checksPassed()); assertNull(d.identity().manufacturer());
        assertEquals(0x1234, d.identity().productCode());
    }
    @Test void interlacePreservesEncodedHeightAndDoesNotInventFrameRate() throws Exception {
        byte[] bytes = fixture(); bytes[59] = 0x1c; bytes[60] = 0x16; bytes[61] = 0x20;
        bytes[71] |= (byte) 0x80; checksum(bytes, 0);
        var d = EdidReader.read(bytes); var t = d.timings().getFirst();
        assertTrue(t.interlaced()); assertEquals(540, t.verticalActiveEncoded());
        assertEquals(22, t.verticalBlankingEncoded()); assertNull(t.progressiveFrameHz());
        assertTrue(issue(d, "interlace_not_normalized"));
    }
    @ParameterizedTest @ValueSource(ints = {0, 0x08, 0x10, 0x3e, 0x5e})
    void nonSeparateSyncOrStereoDoNotYieldSimplifiedRefresh(int flags) throws Exception {
        byte[] bytes = fixture(); bytes[71] = (byte) flags; checksum(bytes, 0);
        var d = EdidReader.read(bytes);
        assertNull(d.timings().getFirst().progressiveFrameHz());
        assertTrue(issue(d, "sync_or_stereo_not_interpreted"));
    }
    @Test void invalidSyncRangeIsReportedNotClamped() throws Exception {
        byte[] bytes = fixture(); bytes[62] = (byte) 250; checksum(bytes, 0);
        var d = EdidReader.read(bytes); var t = d.timings().getFirst();
        assertFalse(d.checksPassed()); assertFalse(t.geometryChecksPassed());
        assertEquals(250, t.horizontalSyncOffset()); assertNull(t.progressiveFrameHz());
        assertArrayEquals(bytes, d.bytes());
    }
    @Test void highBitsOfSyncAndFourSlotsAreDecoded() throws Exception {
        byte[] bytes = fixture();
        // 2800x2000, blanking 1600x240; sync 300/400, 50/35, 100 MHz.
        byte[] raw = java.util.HexFormat.of().parseHex("1027f040a6d0f0702c90235e00000000001e");
        for (int offset = 54; offset <= 108; offset += 18) System.arraycopy(raw, 0, bytes, offset, 18);
        checksum(bytes, 0); var d = EdidReader.read(bytes);
        assertEquals(4, d.timings().size());
        var t = d.timings().get(3);
        assertEquals(108, t.offset()); assertEquals(2800, t.horizontalActive());
        assertEquals(1600, t.horizontalBlanking()); assertEquals(2000, t.verticalActiveEncoded());
        assertEquals(240, t.verticalBlankingEncoded()); assertEquals(300, t.horizontalSyncOffset());
        assertEquals(400, t.horizontalSyncWidth()); assertEquals(50, t.verticalSyncOffsetEncoded());
        assertEquals(35, t.verticalSyncWidthEncoded()); assertTrue(t.geometryChecksPassed());
    }
    @Test void inputAndReturnedBytesAreIsolatedAndListsImmutable() throws Exception {
        byte[] input = fixture(), expected = input.clone(); var d = EdidReader.read(input);
        input[0] = 10; d.bytes()[1] = 0;
        assertArrayEquals(expected, d.bytes());
        assertThrows(UnsupportedOperationException.class, () -> d.timings().clear());
        assertThrows(UnsupportedOperationException.class, () -> d.blocks().clear());
        assertThrows(UnsupportedOperationException.class, () -> d.issues().clear());
    }
    @ParameterizedTest @ValueSource(strings = {"0", "00 GG", "0x00", "00:ff", "\u00ff", "00\u00a0ff"})
    void hexRejectsMalformedOrUnexpectedCharacters(String input) {
        assertThrows(IllegalArgumentException.class, () -> EdidReader.readHex(input));
    }
    @Test void hexAllowsAsciiWhitespaceAndEnforcesBothSizeLimits() throws Exception {
        var d = EdidReader.read(fixture());
        assertArrayEquals(d.bytes(), EdidReader.readHex(d.hex().toUpperCase().replace(" ", "\t").replace("\n", "\r\n")).bytes());
        assertThrows(IllegalArgumentException.class, () -> EdidReader.readHex(" ".repeat(EdidReader.MAX_HEX_CHARS + 1)));
        assertThrows(IllegalArgumentException.class, () -> EdidReader.readHex("00".repeat(EdidReader.MAX_BYTES + 1)));
    }
}
