package com.vjstb.ledscheme.deviceedid;

import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.HexFormat;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import static org.junit.jupiter.api.Assertions.*;

/** Checks extension-local bounds/checksums and prevents invented modes or lost opaque bytes during editing. */
class EdidExtensionsTest {
    static byte[] base() throws Exception {
        try (var in = EdidExtensionsTest.class.getResourceAsStream("/synthetic-1080p60.hex")) {
            byte[] bytes = Arrays.copyOf(EdidReader.readHex(new String(in.readAllBytes(), StandardCharsets.US_ASCII)).bytes(), 256);
            bytes[126] = 1; checksum(bytes, 0); return bytes;
        }
    }
    static void checksum(byte[] bytes, int start) { int sum = 0; for (int p = start; p < start + 127; p++) sum += bytes[p] & 255; bytes[start + 127] = (byte) -sum; }
    static byte[] cta() throws Exception {
        var b = base(); b[128] = 2; b[129] = 3; b[130] = 14; b[131] = 0x71;
        // SVD 16 native, VIC 97, VIC 193 (not native VIC 65), then opaque vendor and extended blocks.
        byte[] data = HexFormat.of().parseHex("439061c163030c00e106"); System.arraycopy(data, 0, b, 132, data.length);
        System.arraycopy(b, 54, b, 142, 18); checksum(b, 128); return b;
    }
    static byte[] display(boolean seven) throws Exception {
        var b = base(); b[128] = 0x70; b[129] = (byte) (seven ? 0x20 : 0x12); b[130] = 23; b[131] = 3;
        b[133] = (byte) (seven ? 0x22 : 3); b[134] = 0; b[135] = 20;
        // 1920x1080, total 2200x1125, +/+, 148.5 MHz. Encoded values are one less.
        byte[] timing = HexFormat.of().parseHex((seven ? "134402" : "013a00") + "847f07170157802b0037042c0003800400");
        System.arraycopy(timing, 0, b, 136, 20); displayChecksum(b); return b;
    }
    static void displayChecksum(byte[] b) { int end = 133 + (b[130] & 255), sum = 0;
        for (int p = 129; p < end; p++) sum += b[p] & 255; b[end] = (byte) -sum; checksum(b, 128); }
    static boolean issue(EdidReader.Document d, String code) { return d.issues().stream().anyMatch(i -> i.code().equals(code)); }
    @Test void ctaDecodesExplicitFlagsVicsOuiAndDtdWithoutChangingBaseTimings() throws Exception {
        var b = cta(); var d = EdidReader.read(b); var e = d.extensions().getFirst();
        assertTrue(e.checksPassed()); assertTrue(d.checksPassed()); assertEquals("CTA", e.type());
        assertEquals("true", e.fields().get("basicAudio")); assertEquals("true", e.fields().get("ycbcr444"));
        assertEquals("16 (native), 97, 193", e.dataBlocks().get(0).fields().get("vicCodes"));
        assertEquals("000C03", e.dataBlocks().get(1).fields().get("vendorOui")); assertEquals("06", e.dataBlocks().get(2).fields().get("extendedTag"));
        assertEquals(1, d.timings().size()); assertEquals(1, e.ctaTimings().size()); assertEquals(142, e.ctaTimings().getFirst().offset());
        assertEquals(60.0, e.ctaTimings().getFirst().progressiveFrameHz()); assertArrayEquals(b, d.bytes());
        assertThrows(UnsupportedOperationException.class, () -> e.fields().clear()); assertThrows(UnsupportedOperationException.class, () -> e.dataBlocks().clear());
    }
    @ParameterizedTest @ValueSource(ints={1,2,3,128,255}) void badCtaOffsetCannotEscapeItsBlock(int offset) throws Exception {
        var b = cta(); b[130] = (byte) offset; checksum(b,128); var d = EdidReader.read(b);
        assertTrue(issue(d,"extension_bounds")); assertFalse(d.checksPassed()); assertTrue(d.extensions().getFirst().ctaTimings().isEmpty());
    }
    @Test void dataBlockCannotOverrunDtdBoundaryEvenWhenWholeEdidHasMoreBytes() throws Exception {
        var b = cta(); b[132] = 0x5f; checksum(b,128); var d = EdidReader.read(b);
        assertTrue(issue(d,"extension_bounds")); assertTrue(d.extensions().getFirst().fields().isEmpty());
    }
    @Test void zeroOffsetMeansPaddingNotDataCollection() throws Exception {
        var b = base(); b[128]=2; b[129]=3; checksum(b,128); assertTrue(EdidReader.read(b).extensions().getFirst().checksPassed());
        b[132]=0x41; checksum(b,128); var d=EdidReader.read(b); assertTrue(issue(d,"extension_padding")); assertTrue(d.extensions().getFirst().dataBlocks().isEmpty());
    }
    @Test void damagedChecksumSuppressesExtensionInterpretation() throws Exception {
        var b=cta(); b[255]^=1; var d=EdidReader.read(b); var e=d.extensions().getFirst();
        assertFalse(e.checksPassed()); assertTrue(e.dataBlocks().isEmpty()); assertTrue(e.ctaTimings().isEmpty()); assertArrayEquals(b,d.bytes());
    }
    @Test void emptyExtendedTagAndShortVendorAreStructuralErrors() throws Exception {
        for (int header : new int[]{0xe0,0x62,0x40}) { var b=base(); b[128]=2; b[129]=3; b[130]=(byte)(5+(header&31)); b[132]=(byte)header;
            checksum(b,128); assertTrue(issue(EdidReader.read(b),"extension_payload")); }
    }
    @Test void malformedCtaDtdIssuePointsAtExtensionAndDoesNotMakeBaseUneditable() throws Exception {
        var b=cta(); b[151]=0; checksum(b,128); var d=EdidReader.read(b);
        assertTrue(d.issues().stream().anyMatch(i -> i.code().equals("dtd_geometry") && i.block()==1 && i.offset()==142));
        var t=new EdidTimingEditor.Timing(148500000,1920,720,1080,45,528,44,4,5,true,true);
        assertArrayEquals(Arrays.copyOfRange(b,128,256),Arrays.copyOfRange(EdidTimingEditor.replace(d,0,t).document().bytes(),128,256));
    }
    @ParameterizedTest @ValueSource(booleans={false,true}) void displayIdTypeOneAndSevenHaveDifferentClockUnits(boolean seven) throws Exception {
        var b=display(seven); var d=EdidReader.read(b); var e=d.extensions().getFirst(); assertTrue(e.checksPassed());
        var t=e.displayIdTimings().getFirst(); assertEquals(148500000,t.pixelClockHz()); assertEquals(1920,t.horizontalActive());
        assertEquals(1080,t.verticalActiveEncoded()); assertEquals(60.0,t.progressiveFrameHz()); assertTrue(t.positiveHorizontalSync());
        assertEquals(seven?"VII":"I",e.dataBlocks().getFirst().fields().get("timingType")); assertArrayEquals(b,d.bytes());
    }
    @Test void displayIdHasItsOwnChecksumInsideEdidChecksum() throws Exception {
        var b=display(false); b[156]^=1; checksum(b,128); var d=EdidReader.read(b);
        assertEquals(0,d.blocks().get(1).checksumRemainder()); assertTrue(issue(d,"displayid_checksum"));
        assertTrue(d.extensions().getFirst().displayIdTimings().isEmpty());
    }
    @ParameterizedTest @ValueSource(ints={122,255}) void displayIdSectionLengthIsBounded(int length) throws Exception {
        var b=display(false); b[130]=(byte)length; checksum(b,128); assertTrue(issue(EdidReader.read(b),"extension_bounds"));
    }
    @Test void displayIdTruncatedDescriptorAndTimingLengthAreRejected() throws Exception {
        var b=display(false); b[135]=21; displayChecksum(b); assertTrue(issue(EdidReader.read(b),"extension_bounds"));
        b=display(false); b[135]=19; displayChecksum(b); var d=EdidReader.read(b); assertTrue(issue(d,"extension_payload")); assertTrue(d.extensions().getFirst().displayIdTimings().isEmpty());
    }
    @Test void unsupportedDisplayIdRevisionIsRawOnly() throws Exception {
        var b=display(true); b[134]=2; displayChecksum(b); var d=EdidReader.read(b);
        assertTrue(issue(d,"displayid_timing_revision_not_decoded")); assertEquals(1,d.extensions().getFirst().dataBlocks().size());
        assertTrue(d.extensions().getFirst().displayIdTimings().isEmpty());
    }
    @Test void unknownDisplayIdBlockPayloadSurvivesRoundTripAndBaseEdit() throws Exception {
        var b=display(false); b[133]=(byte)0xab; displayChecksum(b); var d=EdidReader.read(b);
        assertEquals(0xab,d.extensions().getFirst().dataBlocks().getFirst().tag()); assertTrue(d.extensions().getFirst().displayIdTimings().isEmpty());
        assertArrayEquals(b,EdidReader.readHex(d.hex()).bytes());
        var t=new EdidTimingEditor.Timing(148500000,1920,720,1080,45,528,44,4,5,true,true);
        assertArrayEquals(Arrays.copyOfRange(b,128,256),Arrays.copyOfRange(EdidTimingEditor.replace(d,0,t).document().bytes(),128,256));
    }
    @Test void interlaceAndStereoDoNotAcquireProgressiveRate() throws Exception {
        for (int flag : new int[]{0x94,0xa4,0xc4,0x8f}) { var b=display(false); b[139]=(byte)flag; displayChecksum(b); var d=EdidReader.read(b);
            assertNull(d.extensions().getFirst().displayIdTimings().getFirst().progressiveFrameHz()); assertTrue(issue(d,"displayid_timing_flags_not_interpreted")); }
    }
    @Test void maximumEncodedDimensionsUseLongForTotalArea() throws Exception {
        var b=display(true); Arrays.fill(b,140,144,(byte)0xff); Arrays.fill(b,148,152,(byte)0xff); displayChecksum(b);
        var t=EdidReader.read(b).extensions().getFirst().displayIdTimings().getFirst();
        assertEquals(65536,t.horizontalActive()); assertEquals(65536,t.verticalActiveEncoded());
        assertEquals(148500000.0/(131072L*131072L),t.progressiveFrameHz());
    }
    @Test void unknownRevisionsStayOpaqueAndKeepAllBytes() throws Exception {
        for (var b : new byte[][]{cta(),display(false)}) { b[129]=(byte)0xff; checksum(b,128); var d=EdidReader.read(b);
            assertTrue(issue(d,"extension_revision_not_decoded")); assertFalse(d.extensions().getFirst().checksPassed()); assertArrayEquals(b,d.bytes()); }
    }
    @Test void displayIdMaximumSectionAndTrailingFragmentsStayBounded() throws Exception {
        var b=base(); b[128]=0x70; b[129]=0x12; b[130]=121; b[131]=3;
        b[133]=(byte)0xab; b[135]=118; Arrays.fill(b,136,254,(byte)0x55); displayChecksum(b);
        var d=EdidReader.read(b); assertTrue(d.extensions().getFirst().checksPassed()); assertEquals(236,d.extensions().getFirst().dataBlocks().getFirst().payloadHex().length());
        b=base(); b[128]=0x70; b[129]=0x12; b[130]=2; displayChecksum(b);
        assertTrue(issue(EdidReader.read(b),"extension_bounds"));
    }
    @Test void nonzeroTrailingPaddingAndInvalidDisplayIdGeometrySuppressSemantics() throws Exception {
        var b=display(false); b[160]=1; checksum(b,128); assertTrue(issue(EdidReader.read(b),"extension_padding"));
        b=display(false); b[142]=0; b[143]=0; displayChecksum(b); var d=EdidReader.read(b);
        assertTrue(issue(d,"dtd_geometry")); assertTrue(d.extensions().getFirst().displayIdTimings().isEmpty());
    }
    @Test void deterministicMalformedSectionsNeverReadOutsideTheExtension() throws Exception {
        var random=new java.util.Random(20261202);
        for(int i=0;i<2000;i++) {
            var b=base(); byte[] randomPart=new byte[128]; random.nextBytes(randomPart); System.arraycopy(randomPart,0,b,128,128);
            b[128]=(byte)(i%2==0?2:0x70); b[129]=(byte)(i%2==0?3:0x12); checksum(b,128);
            var d=EdidReader.read(b); assertArrayEquals(b,d.bytes());
            for(var e:d.extensions()) for(var part:e.dataBlocks()) assertTrue(part.offset()>=128 && part.offset()<255);
        }
    }
}
