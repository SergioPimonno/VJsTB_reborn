package com.vjstb.ledscheme.devicetessera;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import static com.vjstb.ledscheme.devicetessera.TesseraContract.*;
import static com.vjstb.ledscheme.devicetessera.TesseraDecoder.*;
import static org.junit.jupiter.api.Assertions.*;

/** Monitoring must not turn a missing field, a denial or a bad enum into a
 * healthy sensor. All JSON here is synthetic, based on the official leaf form. */
class TesseraDecoderTest {
    private static Reading read(Field field, String json) { return decode(field, 200, json.getBytes(StandardCharsets.UTF_8)); }
    private static void unknown(Reading reading, String reason) {
        assertEquals(Quality.UNKNOWN, reading.quality()); assertNull(reading.value()); assertEquals(reason, reading.reason());
    }
    @Test void falseFanActivityAndZeroRpmAreObservedValuesWithoutHealthInference() throws Exception {
        try (var in = getClass().getResourceAsStream("/synthetic/fan-inactive.json")) {
            var result = decode(Field.CASE_ONE_ACTIVE, 200, in.readAllBytes());
            assertEquals(Quality.OBSERVED, result.quality()); assertEquals(false, result.value());
            assertEquals("/api/system/fan/case/one/status", result.sourcePath());
        }
        var rpm = read(Field.CASE_ONE_RPM, "{\"speed\":0}");
        assertEquals(Quality.OBSERVED, rpm.quality()); assertEquals(BigDecimal.ZERO, rpm.value());
    }
    @Test void modelAndFirmwareAreReadFromResponsesNotTheConfiguredProfile() throws Exception {
        try (var in = getClass().getResourceAsStream("/synthetic/processor-type.json")) {
            assertEquals("sx40", decode(Field.PROCESSOR_TYPE, 200, in.readAllBytes()).value());
        }
        assertEquals("3.5.3", read(Field.SOFTWARE, "{\"software-version\":\"3.5.3\"}").value());
        unknown(read(Field.SOFTWARE, "{\"software-version\":null}"), "missing_value");
        unknown(read(Field.SOFTWARE, "{\"software-version\":\"3.5.2-preview\"}"), "invalid_version");
        unknown(read(Field.PROCESSOR_TYPE, "{\"processor-type\":\"sx80\"}"), "unknown_enum");
    }
    @ParameterizedTest @EnumSource(ProtocolError.class)
    void preservesEveryDocumentedErrorInsteadOfFlatteningItToOffline(ProtocolError error) {
        var result = read(Field.CPU_C, "{\"response-code\":\"" + error.wire() + "\"}");
        assertEquals(error == ProtocolError.NOT_SUPPORTED ? Quality.UNSUPPORTED : Quality.UNKNOWN, result.quality());
        assertSame(error, result.protocolError()); assertNull(result.value());
    }
    @Test void explicitAccessDenialSurvivesItsHttpStatusAndCannotBecomeObserved() throws Exception {
        try (var in = getClass().getResourceAsStream("/synthetic/access-denied.json")) {
            var reading = decode(Field.CPU_C, 403, in.readAllBytes());
            assertEquals(ProtocolError.ACCESS_DENIED, reading.protocolError()); assertEquals(403, reading.httpStatus());
        }
        unknown(decode(Field.CPU_C, 503, "{\"cpu\":40}".getBytes(StandardCharsets.UTF_8)), "http_status");
    }
    @Test void unknownAndMalformedErrorCodesAreNotCopiedIntoLogsOrDeclaredUnsupported() {
        unknown(read(Field.CPU_C, "{\"response-code\":\"new firmware detail\"}"), "unknown_protocol_error");
        unknown(read(Field.CPU_C, "{\"response-code\":0}"), "invalid_error");
        unknown(read(Field.CPU_C, "{\"response-code\":\"Not supported\",\"cpu\":40}"), "invalid_shape");
    }
    @Test void exactDecimalBoundsAreCheckedWithoutRoundingAnInvalidReadingIntoRange() {
        assertEquals(new BigDecimal("40.125"), read(Field.CPU_C, "{\"cpu\":40.125}").value());
        assertEquals(Quality.OBSERVED, read(Field.CPU_C, "{\"cpu\":200}").quality());
        unknown(read(Field.CPU_C, "{\"cpu\":200.000000000000000001}"), "out_of_range");
        unknown(read(Field.CPU_C, "{\"cpu\":-0.01}"), "out_of_range");
        unknown(read(Field.CASE_ONE_RPM, "{\"speed\":5000.001}"), "out_of_range");
        unknown(read(Field.CASE_ONE_RPM, "{\"speed\":1e1000000}"), "number_precision");
    }
    @Test void tinyNumbersCannotBypassTheDownstreamEngineScalarLimit() {
        unknown(read(Field.CPU_C, "{\"cpu\":1e-1000000}"), "number_precision");
    }
    @ParameterizedTest @ValueSource(strings = {"\"false\"", "0", "1", "[]", "{}"})
    void rejectsCoercionIntoBoolean(String value) { unknown(read(Field.CASE_ONE_ACTIVE, "{\"status\":" + value + "}"), "invalid_type"); }
    @Test void absentNullAndWrongLeafAreUnknownNotZero() {
        unknown(read(Field.CPU_C, "{\"cpu\":null}"), "missing_value");
        unknown(read(Field.CPU_C, "{\"ambient\":40}"), "missing_value");
        unknown(read(Field.CPU_C, "{}"), "invalid_shape");
        unknown(read(Field.CPU_C, "{\"cpu\":\"40\"}"), "invalid_type");
        unknown(read(Field.CPU_C, "{\"cpu\":false}"), "invalid_type");
    }
    @ParameterizedTest @ValueSource(strings = {"{\"cpu\":40,\"cpu\":50}", "{\"cpu\":40} {}", "{cpu:40}", "{\"cpu\":NaN}", "{\"cpu\":Infinity}", "{\"cpu\":01}", "{\"cpu\":40,}"})
    void rejectsAmbiguousAndNonJsonReplies(String body) { unknown(read(Field.CPU_C, body), "invalid_json"); }
    @Test void boundsSizeDepthNumberLengthAndEncodingBeforeTrustingValues() {
        unknown(decode(Field.CPU_C, 200, new byte[MAX_BYTES + 1]), "body_too_large");
        unknown(decode(Field.CPU_C, 200, new byte[]{(byte)0xc3, (byte)0x28}), "invalid_utf8");
        unknown(read(Field.CPU_C, "{\"cpu\":[[[[[[1]]]]]]}"), "invalid_json");
        unknown(read(Field.CPU_C, "{\"cpu\":" + "9".repeat(65) + "}"), "invalid_json");
        unknown(decode(Field.CPU_C, 200, new byte[0]), "empty_body");
        unknown(decode(Field.CPU_C, 200, null), "empty_body");
    }
    @Test void stringLimitUsesUnicodeCharactersAndRejectsControlAndBrokenSurrogates() {
        String title = "😀".repeat(128);
        assertEquals(title, read(Field.PROCESSOR_NAME, "{\"processor-name\":\"" + title + "\"}").value());
        unknown(read(Field.PROCESSOR_NAME, "{\"processor-name\":\"" + title + "a\"}"), "invalid_text");
        unknown(read(Field.PROCESSOR_NAME, "{\"processor-name\":\"line\\nnext\"}"), "invalid_text");
        unknown(read(Field.PROCESSOR_NAME, "{\"processor-name\":\"\\uD800\"}"), "invalid_text");
    }
    @Test void deviceClockAndUptimeRemainTextWithoutAnInventedTimezoneOrCounter() {
        assertEquals("2026-12-03 14:01:02", read(Field.CURRENT_DATE_TIME, "{\"current-date-time\":\"2026-12-03 14:01:02\"}").value());
        assertEquals("01d 02h 03m 04s", read(Field.UPTIME, "{\"uptime\":\"01d 02h 03m 04s\"}").value());
    }
}
