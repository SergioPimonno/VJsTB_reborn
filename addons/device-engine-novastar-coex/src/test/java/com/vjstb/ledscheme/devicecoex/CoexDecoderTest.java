package com.vjstb.ledscheme.devicecoex;

import static org.junit.jupiter.api.Assertions.*;
import java.util.HashMap;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvFileSource;
import org.junit.jupiter.params.provider.CsvSource;

/** Protects against false-green ports, lost high bits and invented backup readiness. */
class CoexDecoderTest {
    private static final String OID = "1.3.6.1.4.1.319.10.10.30.5.1";

    @ParameterizedTest(name = "{0}")
    @CsvFileSource(resources = "/coex-link-synthetic.csv", nullValues = "<missing>", ignoreLeadingAndTrailingWhitespace = false)
    void decodesIndependentSyntheticLinkCases(String name, int count, String raw, int port, String expected) {
        var wire = new HashMap<String, String>();
        wire.put(OID + ".1", Integer.toString(count));
        if (raw != null) wire.put(OID + ".3", raw);
        var reading = CoexDecoder.decode(1, wire).get("slot.1.port." + port + ".link");
        assertEquals(OID + ".3", reading.sourceOid());
        if (expected.equals("unknown")) {
            assertEquals(CoexDecoder.Quality.UNKNOWN, reading.quality());
            assertNull(reading.value());
            assertFalse(reading.reason().isBlank());
        } else {
            assertEquals(CoexDecoder.Quality.OBSERVED, reading.quality());
            assertEquals(expected, reading.value());
        }
    }

    @ParameterizedTest
    @CsvSource({"0,1000", "2,5000", "3,10000", "1,", "4,"})
    void mapsOnlyDocumentedSpeedEnums(String raw, Integer expected) {
        var reading = CoexDecoder.decode(1, Map.of(OID + ".2", raw)).get("slot.1.linkSpeedMbps");
        assertEquals(expected, reading.value());
        assertEquals(expected == null ? CoexDecoder.Quality.UNKNOWN : CoexDecoder.Quality.OBSERVED, reading.quality());
    }

    @ParameterizedTest
    @CsvSource({"0,normal", "1,warning", "2,fault", "3,", "99,"})
    void preservesBackupSeverityWithoutClaimingReadiness(String raw, String expected) {
        var readings = CoexDecoder.decode(1, Map.of(OID + ".1", "1", OID + ".4.1.3.2", raw, OID + ".4.1.3.3", "1"));
        assertEquals(expected, readings.get("slot.1.port.1.backupOperatingState").value());
        assertEquals(1, readings.get("slot.1.port.1.backupLinkRaw").value());
        assertUnknown(readings.get("slot.1.port.1.backupLink"), "undocumented_enum");
        assertUnknown(readings.get("slot.1.port.1.backupReady"), "readiness_not_derivable");
    }

    @ParameterizedTest
    @CsvSource({"-1", "65", "9999999999", "99999999999999999999999999", "NaN", "1.2"})
    void invalidCountsNeverManufacturePorts(String raw) {
        var readings = CoexDecoder.decode(1, Map.of(OID + ".1", raw, OID + ".3", "0"));
        assertNull(readings.get("slot.1.portCount").value());
        assertEquals(CoexDecoder.Quality.UNKNOWN, readings.get("slot.1.portCount").quality());
        assertEquals(2, readings.size());
    }

    @Test void missingCountIsUnknownAndZeroCountIsKnownEmpty() {
        assertUnknown(CoexDecoder.decode(1, Map.of()).get("slot.1.portCount"), "missing");
        var empty = CoexDecoder.decode(1, Map.of(OID + ".1", "0"));
        assertEquals(0, empty.get("slot.1.portCount").value());
        assertEquals(2, empty.size());
    }

    @Test void missingAndMalformedFieldsDoNotEraseIndependentReadings() {
        var wire = Map.of(OID + ".1", "1", OID + ".3", "broken", OID + ".4.1.1", "0", OID + ".4.1.3.1", "-1");
        var readings = CoexDecoder.decode(1, wire);
        assertUnknown(readings.get("slot.1.port.1.link"), "invalid_counter64");
        assertEquals(0, readings.get("slot.1.port.1.receivingCards").value());
        assertUnknown(readings.get("slot.1.port.1.backupPortIndex"), "invalid_integer");
        assertUnknown(readings.get("slot.1.port.1.backupOperatingState"), "missing");
    }

    @Test void sourceSlotAndPortBoundsRemainExact() {
        String slot7 = "1.3.6.1.4.1.319.10.10.30.5.7";
        var readings = CoexDecoder.decode(7, Map.of(slot7 + ".1", "1", slot7 + ".3", "2", OID + ".3", "1"));
        assertEquals("up", readings.get("slot.7.port.1.link").value());
        assertEquals(slot7 + ".3", readings.get("slot.7.port.1.link").sourceOid());
        assertFalse(readings.containsKey("slot.7.port.2.link"));
        assertFalse(readings.containsKey("slot.1.port.1.link"));
        assertThrows(IllegalArgumentException.class, () -> CoexDecoder.decode(0, Map.of()));
    }

    @Test void resultsCannotBeMutatedOrChangedByLaterWireUpdates() {
        var wire = new HashMap<>(Map.of(OID + ".1", "1", OID + ".3", "0"));
        var readings = CoexDecoder.decode(1, wire);
        wire.put(OID + ".3", "1");
        assertEquals("up", readings.get("slot.1.port.1.link").value());
        assertThrows(UnsupportedOperationException.class, readings::clear);
    }

    @Test void veryLongScalarIsRejectedBeforeBigIntegerAllocation() {
        var reading = CoexDecoder.decode(1, Map.of(OID + ".1", "1", OID + ".3", "9".repeat(10000))).get("slot.1.port.1.link");
        assertUnknown(reading, "invalid_counter64");
    }

    private static void assertUnknown(CoexDecoder.Reading reading, String reason) {
        assertEquals(CoexDecoder.Quality.UNKNOWN, reading.quality());
        assertNull(reading.value());
        assertEquals(reason, reading.reason());
    }
}
