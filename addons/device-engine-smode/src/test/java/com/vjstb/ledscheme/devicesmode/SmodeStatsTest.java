package com.vjstb.ledscheme.devicesmode;

import org.junit.jupiter.api.Test;
import java.io.IOException;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.util.*;
import static com.vjstb.ledscheme.devicesmode.SmodeStats.*;
import static org.junit.jupiter.api.Assertions.*;

class SmodeStatsTest {
    private static byte[] bytes(String text){return text.getBytes(StandardCharsets.UTF_8);}
    private static Snapshot stats(String text)throws IOException{return decode(200,bytes(text));}
    @Test void onlyExactBodylessGetIsAllowed() {
        assertDoesNotThrow(()->requireRead("GET",PATH,false));
        for(var method:List.of("PATCH","PUT","POST","DELETE","get"))assertThrows(IllegalArgumentException.class,()->requireRead(method,PATH,false));
        assertThrows(IllegalArgumentException.class,()->requireRead("GET",PATH,true));
    }
    @Test void queriesOtherPathsAndControlResourcesAreRejected() {
        for(var path:List.of(PATH+"?set=1",PATH+"/",PATH+"#x","/api/live/status","/api/live/softwareVersion","/api/engine/onAir","/api/engine/%73tats"))
            assertThrows(IllegalArgumentException.class,()->requireRead("GET",path,false));
    }
    @Test void observedFpsAndVramDoNotAcquireInventedByteUnits()throws Exception {
        var value=stats("{\"fps\":59.94,\"vram\":1234.5,\"vramMax\":2469}");
        assertEquals(new BigDecimal("59.94"),value.fps().value());assertEquals("FPS",value.fps().unit());
        assertNull(value.vramRaw().unit());assertNull(value.vramCapacityRaw().unit());assertEquals(new BigDecimal("1234.5"),value.vramRaw().value());
        assertEquals(0,value.vramPercent().value().compareTo(new BigDecimal("50")));assertEquals("derived_from_raw_values",value.vramPercent().reason());
    }
    @Test void zeroIsObservedButZeroCapacityDoesNotYieldPercent()throws Exception {
        var value=stats("{\"fps\":0,\"vram\":0,\"vramMax\":0}");assertEquals(BigDecimal.ZERO,value.fps().value());assertEquals(Quality.OBSERVED,value.vramRaw().quality());
        assertNull(value.vramPercent().value());assertEquals("zero_capacity",value.vramPercent().reason());
    }
    @Test void absentAndNullValuesAreUnknownNotZeros()throws Exception {
        for(var body:List.of("{}","{\"fps\":null,\"vram\":null,\"vramMax\":null}")) {
            var value=stats(body);assertEquals(Quality.UNKNOWN,value.fps().quality());assertNull(value.fps().value());assertNull(value.vramRaw().value());assertNull(value.vramPercent().value());
        }
    }
    @Test void numericStringsBooleansArraysAndObjectsAreNotCoerced()throws Exception {
        for(var raw:List.of("\"60\"","false","[]","{}"))assertEquals("number_required",stats("{\"fps\":"+raw+"}").fps().reason());
    }
    @Test void negativeAndOverDoubleRangeAreUnknown()throws Exception {
        for(var raw:List.of("-1","1e309","1e-1025"))assertEquals("number_bounds",stats("{\"fps\":"+raw+"}").fps().reason());
    }
    @Test void ratioDoesNotClampOverCapacityIntoHealthyValue()throws Exception {
        var value=stats("{\"fps\":30,\"vram\":1001,\"vramMax\":1000}");assertEquals(Quality.OBSERVED,value.vramRaw().quality());assertEquals("usage_exceeds_capacity",value.vramPercent().reason());assertNull(value.vramPercent().value());
    }
    @Test void rawNumbersRetainFractionAndLargeIntegerPrecision()throws Exception {
        var value=stats("{\"fps\":0.125,\"vram\":9007199254740993,\"vramMax\":9007199254740993}");
        assertEquals(new BigDecimal("9007199254740993"),value.vramRaw().value());assertEquals(new BigDecimal("0.125"),value.fps().value());assertEquals(0,value.vramPercent().value().compareTo(new BigDecimal("100")));
    }
    @Test void ratioIsBoundedForRepeatingDecimalAndExtremeScales()throws Exception {
        var value=stats("{\"vram\":1,\"vramMax\":3}");assertTrue(value.vramPercent().value().precision()<=18);
        var extreme=stats("{\"vram\":1e-1024,\"vramMax\":1e308}").vramPercent();assertNull(extreme.value());assertEquals("derived_number_bounds",extreme.reason());
    }
    @Test void inputPercentOrExtraHealthFlagsAreNeverTrusted()throws Exception {
        var value=stats("{\"vramPC\":0,\"healthy\":true,\"cpu\":0,\"genlock\":true}");assertNull(value.vramPercent().value());assertNull(value.fps().value());
    }
    @Test void everyNon200RejectsEvenValidStatsAndDoesNotMeanEngineFailure() {
        for(int code:List.of(204,301,401,403,404,429,500))assertEquals("smode_http_status_"+code,assertThrows(IOException.class,()->decode(code,bytes("{\"fps\":60}"))).getMessage());
    }
    @Test void malformedUtf8JsonDuplicateKeysTrailingAndRootTypesAreRejected() {
        assertThrows(IOException.class,()->decode(200,new byte[]{(byte)0xc3,0x28}));
        for(var text:List.of("{","{\"fps\":0,\"fps\":60}","{} {}","[]","null","true","{\"fps\":NaN}"))assertThrows(IOException.class,()->stats(text));
    }
    @Test void bodyDepthStringAndNumberLimitsRejectBeforeUnboundedWork() {
        assertThrows(IOException.class,()->decode(200,new byte[MAX_BYTES+1]));
        for(var body:List.of("{\"x\":"+"[".repeat(10)+"0"+"]".repeat(10)+"}","{\"x\":\""+"a".repeat(2000)+"\"}","{\"fps\":"+"9".repeat(65)+"}"))assertThrows(IOException.class,()->stats(body));
    }
}
