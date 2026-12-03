package com.vjstb.ledscheme.devicepixera;

import org.junit.jupiter.api.Test;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.math.BigDecimal;
import java.util.*;
import static com.vjstb.ledscheme.devicepixera.PixeraRpc.*;
import static org.junit.jupiter.api.Assertions.*;

class PixeraRpcTest {
    private static byte[] bytes(String text){return text.getBytes(StandardCharsets.UTF_8);}
    private static Reply result(String raw)throws IOException{return decode(9,bytes("{\"jsonrpc\":\"2.0\",\"id\":9,\"result\":"+raw+"}"));}
    @Test void fixedRequestHasExactMethodAndNoParamsForNoArgumentCalls() {
        assertEquals("{\"jsonrpc\":\"2.0\",\"id\":9,\"method\":\"Pixera.Utility.pollMonitoring\"}",new String(request(Read.MONITORING,9,null,Set.of()),StandardCharsets.UTF_8));
        for(var read:Read.values())assertFalse(read.method().contains("reset")||read.method().contains("set")||read.method().endsWith(".play"));
    }
    @Test void handlesAreExactWithinDocumented53BitBoundaryAndFiltersAreFixed() {
        String text=new String(request(Read.PERFORMANCE,9,MAX_HANDLE,Set.of(Filter.OUTPUTS_INDIVIDUAL,Filter.SYSTEM)),StandardCharsets.UTF_8);
        assertTrue(text.contains("\"handle\":9007199254740991"));assertTrue(text.contains("\"filter\":\"system,outputsIndividual\""));
        assertThrows(IllegalArgumentException.class,()->request(Read.STRUCTURE,9,MAX_HANDLE+1,Set.of()));
        assertThrows(IllegalArgumentException.class,()->request(Read.STRUCTURE,9,-1L,Set.of()));
    }
    @Test void unexpectedArgumentsMissingHandleAndInvalidIdsAreRejected() {
        assertThrows(IllegalArgumentException.class,()->request(Read.API_REVISION,9,1L,Set.of()));
        assertThrows(IllegalArgumentException.class,()->request(Read.STRUCTURE,9,null,Set.of()));
        assertThrows(IllegalArgumentException.class,()->request(Read.PERFORMANCE,9,1L,Set.of()));
        assertThrows(IllegalArgumentException.class,()->request(Read.STRUCTURE,9,1L,Set.of(Filter.SYSTEM)));
        for(long id:new long[]{-1,0,MAX_HANDLE+1})assertThrows(IllegalArgumentException.class,()->request(Read.API_REVISION,id,null,Set.of()));
    }
    @Test void falseZeroNullAndEmptyResultsRemainDistinct()throws Exception {
        assertEquals(false,result("false").result());assertEquals(0L,result("0").result());assertNull(result("null").result());assertTrue(result("null").success());assertEquals(List.of(),result("[]").result());
    }
    @Test void wrongStringMissingFractionalAndNullIdsCannotMatchRequest() {
        for(var id:List.of("8","\"9\"","9.0","null","9223372036854775808"))assertEquals("pixera_reply_id",assertThrows(IOException.class,()->decode(9,bytes("{\"jsonrpc\":\"2.0\",\"id\":"+id+",\"result\":0}"))).getMessage());
        assertThrows(IOException.class,()->decode(9,bytes("{\"jsonrpc\":\"2.0\",\"result\":0}")));
    }
    @Test void resultAndErrorAreMutuallyExclusiveIncludingNullMembers() {
        for(var tail:List.of("",",\"result\":0,\"error\":null",",\"error\":null"))assertThrows(IOException.class,()->decode(9,bytes("{\"jsonrpc\":\"2.0\",\"id\":9"+tail+"}")));
    }
    @Test void structuredRpcErrorPreservesCodeMessageAndDataWithoutPublishingSuccess()throws Exception {
        var reply=decode(9,bytes("{\"jsonrpc\":\"2.0\",\"id\":9,\"error\":{\"code\":-32601,\"message\":\"Not available\",\"data\":{\"retry\":false}}}"));
        assertFalse(reply.success());assertNull(reply.result());assertEquals(-32601,reply.error().code());assertEquals("Not available",reply.error().message());assertEquals(false,((Map<?,?>)reply.error().data()).get("retry"));
    }
    @Test void malformedErrorCannotMasqueradeAsData() {
        for(var error:List.of("false","{}","{\"code\":\"-1\",\"message\":\"x\"}","{\"code\":-1,\"message\":1}"))assertThrows(IOException.class,()->decode(9,bytes("{\"jsonrpc\":\"2.0\",\"id\":9,\"error\":"+error+"}")));
    }
    @Test void nestedJsonStringDecodedExplicitlyAndFlagsRemainSeparate()throws Exception {
        String nested="{\"isConnected\":false,\"doAutoBackup\":true,\"enabled\":true,\"active\":false,\"fps\":0.0}";
        var reply=result(new ObjectMapper().writeValueAsString(nested));assertInstanceOf(String.class,reply.result());
        var data=jsonObjectResult(reply);assertEquals(false,data.get("isConnected"));assertEquals(true,data.get("doAutoBackup"));assertEquals(true,data.get("enabled"));assertEquals(false,data.get("active"));assertEquals(0,BigDecimal.ZERO.compareTo((BigDecimal)data.get("fps")));
    }
    @Test void monitoringJsonIsNotAStringAndCannotBeDoubleDecoded()throws Exception {
        var reply=result("[{\"name\":\"timelinePositions\",\"entries\":[]}] ");assertInstanceOf(List.class,reply.result());assertThrows(IOException.class,()->jsonObjectResult(reply));
        assertThrows(IOException.class,()->jsonObjectResult(result("\"[]\"")));
    }
    @Test void handlesListIsExactUniqueBoundedAndDoesNotMeanConnected()throws Exception {
        assertEquals(List.of(0L,MAX_HANDLE),liveSystemHandles(result("[0,9007199254740991]")));
        for(var value:List.of("[1,1]","[1.0]","[-1]","[9007199254740992]","null","{}"))assertThrows(IOException.class,()->liveSystemHandles(result(value)));
    }
    @Test void returnedTreesAreDeeplyImmutableEvenWithNullElements()throws Exception {
        var reply=result("{\"a\":[null,{\"b\":0}]} ");var root=(Map<?,?>)reply.result();var list=(List<?>)root.get("a");
        assertThrows(UnsupportedOperationException.class,root::clear);assertThrows(UnsupportedOperationException.class,list::clear);assertThrows(UnsupportedOperationException.class,()->((Map<?,?>)list.get(1)).clear());
    }
    @Test void invalidUtf8DuplicateKeysTrailingBatchAndWrongVersionAreRejected() {
        assertThrows(IOException.class,()->decode(9,new byte[]{(byte)0xc3,0x28}));
        for(var text:List.of("{\"jsonrpc\":\"2.0\",\"id\":9,\"result\":0,\"result\":1}","{} {}","[]","{\"jsonrpc\":\"1.0\",\"id\":9,\"result\":0}"))assertThrows(IOException.class,()->decode(9,bytes(text)));
    }
    @Test void numericStringContainerAndDepthLimitsRemainBounded() {
        for(var raw:List.of("9223372036854775808","1e-1025","[".repeat(26)+"0"+"]".repeat(26),"["+"0,".repeat(1024)+"0]","\"\\ud800\"","{\"\\udc00\":1}"))assertThrows(IOException.class,()->result(raw));
        assertThrows(IOException.class,()->decode(9,new byte[PxrFrames.MAX_PAYLOAD+1]));
    }
}
