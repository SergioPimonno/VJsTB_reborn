package com.vjstb.ledscheme.devicelightact;

import org.junit.jupiter.api.Test;
import java.io.IOException;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.util.*;
import static com.vjstb.ledscheme.devicelightact.LightActSystem.*;
import static org.junit.jupiter.api.Assertions.*;

class LightActSystemTest {
    private static byte[] bytes(String text){return text.getBytes(StandardCharsets.UTF_8);}
    private static byte[] reply(String raw){return bytes("{\"jsonrpc\":\"2.0\",\"id\":3,\"result\":"+raw+"}");}
    private static final String HELLO="{\"apiVersion\":1,\"supportedApiVersions\":[1],\"lightactVersion\":\"4.18.0\",\"sessionId\":\"1\"}";
    @Test void onlyExplicitNegotiationAndTwoReadsCanBeEncoded() {
        assertEquals(3,Operation.values().length);
        assertEquals("{\"jsonrpc\":\"2.0\",\"id\":3,\"method\":\"system.performance\"}",new String(request(Operation.PERFORMANCE,3),StandardCharsets.UTF_8));
        assertTrue(new String(request(Operation.PING,3),StandardCharsets.UTF_8).contains("\"system.ping\""));
        String hello=new String(request(Operation.HELLO,3),StandardCharsets.UTF_8);
        assertTrue(hello.contains("\"apiVersion\":1,\"client\":\"AVE_TB_Device_Engine/0.0.0\""));assertFalse(hello.contains("pluginId"));
        assertThrows(IllegalArgumentException.class,()->request(Operation.PING,0));
    }
    @Test void helloRequiresNegotiatedAndSupportedApiOne()throws Exception {
        var h=hello(3,reply(HELLO));assertEquals(1,h.apiVersion());assertEquals(List.of(1),h.supportedVersions());assertEquals("4.18.0",h.reportedVersion());assertEquals("1",h.sessionId());
        assertThrows(UnsupportedOperationException.class,()->h.supportedVersions().clear());
        for(var modified:List.of(HELLO.replace("\"apiVersion\":1","\"apiVersion\":2"),HELLO.replace("[1]","[2]"),HELLO.replace("[1]","[1,1]"),HELLO.replace("[1]","[1.0]"),HELLO.replace("[1]","[0,1]")))assertThrows(IOException.class,()->hello(3,reply(modified)));
    }
    @Test void sourceExampleVersionIsRetainedWithoutInventingCompatibility()throws Exception {
        assertEquals("4.1.0",hello(3,reply(HELLO.replace("4.18.0","4.1.0"))).reportedVersion());
        assertEquals("future-build",hello(3,reply(HELLO.replace("4.18.0","future-build"))).reportedVersion());
    }
    @Test void malformedHandshakeIdentityAndMissingKeysAreRejected() {
        for(var modified:List.of("{}",HELLO.replace("\"4.18.0\"","42"),HELLO.replace("\"4.18.0\"","\"\""),HELLO.replace("\"sessionId\":\"1\"","\"sessionId\":1"),HELLO.replace("[1]","[]")))assertThrows(IOException.class,()->hello(3,reply(modified)));
    }
    @Test void handshakeStringsCannotCarryControlOrUnpairedSurrogates() {
        for(var text:List.of("bad\\nline","\\ud800","\\udc00","x".repeat(65)))assertThrows(IOException.class,()->hello(3,reply(HELLO.replace("4.18.0",text))));
    }
    @Test void performanceProjectsSixFieldsKeepingFpsAndFrameTimeIndependent()throws Exception {
        var fields=performance(3,reply("{\"fps\":59.94,\"frameTimeMs\":17,\"ramUsedMb\":512.4,\"ramPeakMb\":780.2,\"systemRamTotalMb\":32768,\"systemRamAvailableMb\":18450}"));
        assertEquals(6,fields.size());assertEquals(new BigDecimal("59.94"),fields.get(Field.FPS).value());assertEquals("FPS",fields.get(Field.FPS).unit());
        assertEquals(0,new BigDecimal("17").compareTo(fields.get(Field.FRAME_TIME).value()));assertEquals("ms",fields.get(Field.FRAME_TIME).unit());
        assertEquals(Quality.OBSERVED,fields.get(Field.PROCESS_RAM).quality());assertNull(fields.get(Field.PROCESS_RAM).unit());
        assertThrows(UnsupportedOperationException.class,fields::clear);
    }
    @Test void missingMetricsAreUnknownInsteadOfZeroOrDerivedFromOthers()throws Exception {
        var fields=performance(3,reply("{\"frameTimeMs\":16.666,\"framerate\":60}"));
        assertNull(fields.get(Field.FPS).value());assertEquals(Quality.UNKNOWN,fields.get(Field.FPS).quality());assertNull(fields.get(Field.PROCESS_RAM).value());
    }
    @Test void zeroIsObservedButStringsBooleansNullAndNegativeAreNotNumbers()throws Exception {
        var zero=performance(3,reply("{\"fps\":0,\"frameTimeMs\":0}"));assertEquals(Quality.OBSERVED,zero.get(Field.FPS).quality());
        for(var raw:List.of("\"60\"","true","null","-1","{}","[]"))assertEquals(Quality.UNKNOWN,performance(3,reply("{\"fps\":"+raw+"}")).get(Field.FPS).quality());
    }
    @Test void inconsistentRamPairRemainsRawWithoutInventedPercentOrClamp()throws Exception {
        var fields=performance(3,reply("{\"systemRamTotalMb\":1,\"systemRamAvailableMb\":2}"));
        assertEquals(0,new BigDecimal("2").compareTo(fields.get(Field.SYSTEM_RAM_AVAILABLE).value()));assertEquals(6,fields.size());
    }
    @Test void metricNumericBoundsDoNotBecomeInfinityOrRoundedZero()throws Exception {
        for(var raw:List.of("1e309","1e-1025","-1e-1024"))assertEquals("number_bounds",performance(3,reply("{\"fps\":"+raw+"}")).get(Field.FPS).reason());
        assertEquals(new BigDecimal("1e-1024"),performance(3,reply("{\"fps\":1e-1024}")).get(Field.FPS).value());
    }
    @Test void apiPingAcceptsEmptyObjectWithoutAnyPerformanceClaim()throws Exception {ping(3,reply("{}"));assertThrows(IOException.class,()->ping(3,reply("null")));}
    @Test void wrongReplyIdOrNotificationCannotSatisfyRead() {
        for(var raw:List.of("2","\"3\"","3.0","null","4294967299"))assertThrows(IOException.class,()->performance(3,bytes("{\"jsonrpc\":\"2.0\",\"id\":"+raw+",\"result\":{}}")));
        assertThrows(IOException.class,()->performance(3,bytes("{\"jsonrpc\":\"2.0\",\"method\":\"timeline.state\",\"params\":{}}")));
    }
    @Test void structuredErrorIsNotAZeroPerformanceSample() {
        var failure=assertThrows(RpcFailure.class,()->performance(3,bytes("{\"jsonrpc\":\"2.0\",\"id\":3,\"error\":{\"code\":-32601,\"message\":\"Unknown method\",\"data\":{\"fields\":[]}}}")));
        assertEquals(-32601,failure.code());assertEquals("Unknown method",failure.serverMessage());assertEquals("lightact_rpc_error_-32601",failure.getMessage());
    }
    @Test void invalidErrorAndAmbiguousEnvelopeAreRejected() {
        for(var tail:List.of("",",\"error\":null",",\"result\":{},\"error\":null",",\"error\":{\"code\":\"-1\",\"message\":\"bad\"}"))assertThrows(IOException.class,()->performance(3,bytes("{\"jsonrpc\":\"2.0\",\"id\":3"+tail+"}")));
    }
    @Test void malformedUtf8JsonDuplicatesTrailingTokensAndBatchAreRejected() {
        assertThrows(IOException.class,()->performance(3,new byte[]{(byte)0xc3,0x28}));
        for(var raw:List.of("[]","{} {}","{\"jsonrpc\":\"1.0\",\"id\":3,\"result\":{}}","{\"jsonrpc\":\"2.0\",\"id\":3,\"result\":{\"fps\":0,\"fps\":60}}"))assertThrows(IOException.class,()->performance(3,bytes(raw)));
    }
    @Test void payloadDepthStringAndNumberParsingAreBounded() {
        assertThrows(IOException.class,()->performance(3,new byte[MAX_BYTES+1]));
        for(var raw:List.of("{\"x\":"+"[".repeat(9)+"0"+"]".repeat(9)+"}","{\"fps\":"+"1".repeat(65)+"}","{\"x\":\""+"a".repeat(1100)+"\"}"))assertThrows(IOException.class,()->performance(3,reply(raw)));
    }
}
