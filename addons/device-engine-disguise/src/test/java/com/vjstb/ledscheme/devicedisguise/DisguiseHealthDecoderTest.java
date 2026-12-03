package com.vjstb.ledscheme.devicedisguise;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import static com.vjstb.ledscheme.devicedisguise.DisguiseHealthDecoder.*;
import static org.junit.jupiter.api.Assertions.*;

/** Synthetic protocol cases: no zero defaults, UID collisions or 'ok'/'ready'
 * alias can hide a missing/misidentified machine or a new firmware enum. */
class DisguiseHealthDecoderTest {
    private static Result read(String json) { return decode(200, json.getBytes(StandardCharsets.UTF_8)); }
    private static String report(String uid, String health) { return "{\"machine\":{\"uid\":\"" + uid + "\"},\"status\":" + health + "}"; }
    private static String page(String reports) { return "{\"status\":{\"code\":0},\"result\":[" + reports + "]}"; }
    private static Machine machine(String health) { return read(page(report("fixture:1", health))).machines().getFirst(); }
    private static void failed(Result result, String reason) {
        assertFalse(result.status().success()); assertEquals(reason, result.status().reason()); assertTrue(result.machines().isEmpty());
    }
    @Test void preservesZeroFractionalFramesAndDistinctRunningAsIdentity() throws Exception {
        try(var in=getClass().getResourceAsStream("/synthetic/health.json")) {
            var result=decode(200,in.readAllBytes()); assertTrue(result.status().success());
            var machine=result.machines().getFirst(); assertEquals("0x1001",machine.machine().uid()); assertEquals("0x2001",machine.runningAsMachine().uid());
            assertEquals(BigDecimal.ZERO,machine.averageFPS().value()); assertEquals(new BigDecimal("0.5"),machine.videoDroppedFrames().value());
            assertEquals(Quality.OBSERVED,machine.states().values().get(0).severity().quality());
            assertEquals("ok",machine.states().values().get(1).severity().value()); assertEquals(Quality.UNKNOWN,machine.states().values().get(1).severity().quality());
        }
    }
    @Test void missingFieldsAndNullHealthStayUnknownWithoutAnAssumedRunningAsMachine() {
        for(String health:new String[]{"{}","null","{\"averageFPS\":null}"}) {
            var machine=machine(health); assertNull(machine.runningAsMachine());
            assertNull(machine.averageFPS().value()); assertEquals(Quality.UNKNOWN,machine.averageFPS().quality());
            assertEquals(Quality.UNKNOWN,machine.states().quality());
        }
    }
    @Test void emptyStatesAreAnObservedEmptyListNotAnOverallHealthVerdict() {
        var empty=machine("{\"states\":[]}").states(); assertEquals(Quality.OBSERVED,empty.quality()); assertTrue(empty.values().isEmpty());
        assertEquals(Quality.UNKNOWN,machine("{}").states().quality());
    }
    @ParameterizedTest @ValueSource(strings={"unknownSeverity","ok","newSeverity","READY",""})
    void preservesUnknownSeverityWithoutBooleanHealth(String severity) {
        var token=machine("{\"states\":[{\"severity\":\""+severity+"\"}]}").states().values().getFirst().severity();
        assertEquals(severity,token.value()); assertEquals(Quality.UNKNOWN,token.quality());
    }
    @ParameterizedTest @ValueSource(strings={"ready","warning","error","busy","offline"})
    void recognizesDocumentedSeverityAsAStringOnly(String severity) {
        var token=machine("{\"states\":[{\"severity\":\""+severity+"\"}]}").states().values().getFirst().severity();
        assertEquals(severity,token.value()); assertEquals(Quality.OBSERVED,token.quality());
    }
    @Test void missingCategoryAndNewCategoryRemainSeparateFromConnectionState() {
        var states=machine("{\"states\":[{\"category\":\"future\",\"severity\":\"ready\"},{}]}").states().values();
        assertEquals("future",states.get(0).category().value()); assertEquals(Quality.UNKNOWN,states.get(0).category().quality());
        assertNull(states.get(1).category().value()); assertNull(states.get(1).severity().value());
    }
    @Test void http200WithApiErrorNeverPublishesAResultAndKeepsConcreteMessage() {
        var result=read("{\"status\":{\"code\":7,\"message\":\"Access denied\",\"details\":[{\"message\":\"Session unavailable\"}]},\"result\":["+report("x","{\"averageFPS\":60}")+"]}");
        failed(result,"api_error"); assertEquals(7,result.status().apiCode()); assertEquals("Access denied",result.status().message());
        assertEquals("Session unavailable",result.status().details().getFirst().message());
    }
    @Test void protobufAnyDetailsRemainOpaqueWithoutFetchingTheirUrl() {
        var result=read("{\"status\":{\"code\":2,\"details\":[{\"type_url\":\"http://127.0.0.1/not-a-request\",\"value\":\"opaque-value\"}]}}");
        failed(result,"api_error"); assertEquals("opaque-value",result.status().details().getFirst().value());
    }
    @Test void unsuccessfulHttpStatusDoesNotBecomeSuccessFromCodeZero() {
        var result=decode(503,page(report("x","{}\n")).getBytes(StandardCharsets.UTF_8));
        failed(result,"http_status"); assertEquals(503,result.status().httpStatus());
    }
    @Test void missingStatusCodeIsNotDefaultedToSuccessfulZero() {
        failed(read("{\"result\":[]}"),"missing_status");
        for(String code:new String[]{"null","\"0\"","0.0","2147483648"})
            failed(read("{\"status\":{\"code\":"+code+"},\"result\":[]}"),"invalid_status_code");
    }
    @Test void duplicateMachineUidRejectsTheBatchRatherThanMergingOrOverwritingIt() {
        failed(read(page(report("same","{}")+","+report("same","{\"averageFPS\":60}"))),"duplicate_machine_uid");
    }
    @Test void sameHostnameDoesNotMergeDifferentMachineUids() {
        String first="{\"machine\":{\"uid\":\"one\",\"hostname\":\"same\"}}", second=first.replace("one","two");
        var result=read(page(first+","+second)); assertTrue(result.status().success()); assertEquals(2,result.machines().size());
    }
    @Test void missingMachineUidCannotBorrowTheHostnameOrRunningAsUid() {
        failed(read(page("{\"machine\":{\"hostname\":\"host\"},\"runningAsMachine\":{\"uid\":\"role\"}}")),"missing_text");
        failed(read(page(report("","{}"))),"missing_machine_uid");
    }
    @ParameterizedTest @ValueSource(strings={"-1","3.5e38","1e-1000000","\"60\"","true","[]"})
    void invalidNumbersStayUnknown(String value) {
        var reading=machine("{\"averageFPS\":"+value+"}").averageFPS(); assertEquals(Quality.UNKNOWN,reading.quality()); assertNull(reading.value());
    }
    @Test void decimalWireValuesAreNotRoundedToFloatOrInteger() {
        var value=machine("{\"videoDroppedFrames\":9007199254740993}").videoDroppedFrames().value();
        assertEquals(new BigDecimal("9007199254740993"),value);
    }
    @Test void oversizedAndMalformedStateArraysAreExplicitlyUnknown() {
        assertEquals(Quality.UNKNOWN,machine("{\"states\":{}}").states().quality());
        assertEquals(Quality.UNKNOWN,machine("{\"states\":[1]}").states().quality());
        String states="{}"+",{}".repeat(MAX_STATES); assertEquals(Quality.UNKNOWN,machine("{\"states\":["+states+"]}").states().quality());
    }
    @Test void machineLimitDoesNotSilentlyTruncateTheNetwork() {
        StringBuilder reports=new StringBuilder();
        for(int i=0;i<MAX_MACHINES+1;i++) {if(i>0)reports.append(',');reports.append(report("uid"+i,"{}"));}
        failed(read(page(reports.toString())),"invalid_result");
    }
    @ParameterizedTest @ValueSource(strings={"{\"status\":{\"code\":0,\"code\":7},\"result\":[]}","{}{}","{status:{code:0}}","{\"x\":NaN}"})
    void rejectsAmbiguousOrNonJsonEnvelopes(String json) { failed(read(json),"invalid_json"); }
    @Test void enforcesBodyAndUtf8Limits() {
        failed(decode(200,new byte[MAX_BYTES+1]),"body_too_large");
        failed(decode(200,new byte[]{(byte)0xc3,(byte)0x28}),"invalid_utf8");
        failed(decode(200,null),"empty_body");
        failed(read(page(report("\\uD800","{}"))),"invalid_text");
    }
    @Test void resultCollectionsCannotBeMutatedAfterPublication() {
        var result=read(page(report("x","{\"states\":[]}")));
        assertThrows(UnsupportedOperationException.class,()->result.machines().clear());
        assertThrows(UnsupportedOperationException.class,()->result.machines().getFirst().states().values().clear());
    }
    @Test void onlyExactReadHealthRouteIsAllowed() {
        assertEquals(DisguiseContract.HEALTH,DisguiseContract.requireHealthRead("GET",DisguiseContract.HEALTH,0));
        for(String path:new String[]{DisguiseContract.HEALTH+"?",DisguiseContract.HEALTH+"/",DisguiseContract.HEALTH+"#x","/api/session/status/setguimode","/api/session/status/%68ealth","http://example.invalid"+DisguiseContract.HEALTH})
            assertThrows(IllegalArgumentException.class,()->DisguiseContract.requireHealthRead("GET",path,0));
        assertThrows(IllegalArgumentException.class,()->DisguiseContract.requireHealthRead("POST",DisguiseContract.HEALTH,0));
        assertThrows(IllegalArgumentException.class,()->DisguiseContract.requireHealthRead("GET",DisguiseContract.HEALTH,1));
    }
}
