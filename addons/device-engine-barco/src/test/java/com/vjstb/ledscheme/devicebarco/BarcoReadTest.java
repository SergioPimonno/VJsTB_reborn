package com.vjstb.ledscheme.devicebarco;

import org.junit.jupiter.api.Test;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.*;
import static com.vjstb.ledscheme.devicebarco.BarcoRead.*;
import static org.junit.jupiter.api.Assertions.*;

class BarcoReadTest {
    private static byte[] bytes(String text){return text.getBytes(StandardCharsets.UTF_8);}
    private static Reply reply(Read read,String raw)throws IOException {return decode(Toolset.NINE,read,7,bytes("{\"jsonrpc\":\"2.0\",\"id\":\"7\",\"result\":{\"success\":0,\"response\":"+raw+"}}"));}
    private static String requestText(Toolset toolset,Read read,Integer index){return new String(request(toolset,read,7,index),StandardCharsets.UTF_8);}
    @Test void fixedReadRequestsKeepCaseStringIdsAndRequiredParameterNames() {
        for(var toolset:Toolset.values()) {
            assertEquals("{\"jsonrpc\":\"2.0\",\"id\":\"7\",\"method\":\"getFrameSettings\",\"params\":{}}",requestText(toolset,Read.FRAME_SETTINGS,null));
            assertTrue(requestText(toolset,Read.INPUTS,null).contains("\"inputId\":-1"));assertTrue(requestText(toolset,Read.OUTPUTS,0).contains("\"outputCfgId\":0"));assertTrue(requestText(toolset,Read.SOURCE_BACKUPS,99).contains("\"inputType\":99"));
        }
        assertEquals(5,Read.values().length);assertEquals("powerStatus",Read.POWER_STATUS.method());
    }
    @Test void configurationArgumentsCannotEscapeFixedReadContract() {
        assertThrows(IllegalArgumentException.class,()->request(Toolset.NINE,Read.POWER_STATUS,7,0));
        assertThrows(IllegalArgumentException.class,()->request(Toolset.NINE,Read.INPUTS,7,-1));
        assertThrows(IllegalArgumentException.class,()->request(Toolset.TEN,Read.SOURCE_BACKUPS,7,100));
        assertThrows(IllegalArgumentException.class,()->request(Toolset.TEN,Read.INPUTS,0,null));
    }
    @Test void requestIdUsesExactStringEvenAboveDoublePrecision()throws Exception {
        long id=Long.MAX_VALUE;assertTrue(new String(request(Toolset.TEN,Read.FRAME_SETTINGS,id,null),StandardCharsets.UTF_8).contains("\"9223372036854775807\""));
        assertEquals(id,decode(Toolset.TEN,Read.FRAME_SETTINGS,id,bytes("{\"jsonrpc\":\"2.0\",\"id\":\"9223372036854775807\",\"result\":{\"success\":0,\"response\":{}}}")).requestId());
    }
    @Test void numericWrongMissingAndPaddedReplyIdCannotMatchStringRequest() {
        for(var id:List.of("7","\"8\"","\"07\"","null"))assertThrows(IOException.class,()->decode(Toolset.NINE,Read.INPUTS,7,bytes("{\"jsonrpc\":\"2.0\",\"id\":"+id+",\"result\":{\"success\":0,\"response\":[]}}")));
    }
    @Test void successZeroIsNotFalseAndNonzeroIsVendorFailure()throws Exception {
        assertEquals(List.of(),reply(Read.INPUTS,"[]").response());
        for(var code:List.of("1","-1")) {
            var failure=assertThrows(RemoteFailure.class,()->decode(Toolset.NINE,Read.INPUTS,7,bytes("{\"jsonrpc\":\"2.0\",\"id\":\"7\",\"result\":{\"success\":"+code+",\"response\":[]}}")));
            assertEquals(FailureLayer.VENDOR,failure.layer());assertEquals(Integer.parseInt(code),failure.code());
        }
    }
    @Test void absentBooleanStringOrFractionalSuccessIsNotSuccessfulEnvelope() {
        for(var raw:List.of("false","\"0\"","0.0","null","4294967296"))assertThrows(IOException.class,()->decode(Toolset.NINE,Read.INPUTS,7,bytes("{\"jsonrpc\":\"2.0\",\"id\":\"7\",\"result\":{\"success\":"+raw+",\"response\":[]}}")));
        assertThrows(IOException.class,()->decode(Toolset.NINE,Read.INPUTS,7,bytes("{\"jsonrpc\":\"2.0\",\"id\":\"7\",\"result\":{\"response\":[]}}")));
    }
    @Test void rpcErrorHasSeparateLayerAndCode() {
        var failure=assertThrows(RemoteFailure.class,()->decode(Toolset.TEN,Read.INPUTS,7,bytes("{\"jsonrpc\":\"2.0\",\"id\":\"7\",\"error\":{\"code\":-32601,\"message\":\"Unavailable\"}}")));
        assertEquals(FailureLayer.JSON_RPC,failure.layer());assertEquals(-32601,failure.code());assertEquals("Unavailable",failure.serverMessage());
    }
    @Test void ambiguousOrNullEnvelopeAndMissingResponseAreRejected() {
        for(var tail:List.of("",",\"error\":null",",\"result\":null",",\"result\":[]",",\"result\":{\"success\":0}",",\"result\":{},\"error\":{}"))assertThrows(IOException.class,()->decode(Toolset.TEN,Read.INPUTS,7,bytes("{\"jsonrpc\":\"2.0\",\"id\":\"7\""+tail+"}")));
    }
    @Test void inputsPreserveRawStatusAndConfigIdWithoutInventingPhysicalPortOrLock()throws Exception {
        var rows=ioConfigurations(reply(Read.INPUTS,"[{\"id\":8,\"Name\":\"DPInput1\",\"SyncStatus\":\"None\",\"VideoStatus\":\"No Sync\",\"Format\":\"3840x2160p @59.94\",\"ColorDepth\":\"8\",\"Capacity\":\"4K\"}]"));
        assertEquals(8,rows.getFirst().configurationId());var fields=rows.getFirst().fields();assertEquals("None",fields.get("SyncStatus").value());assertEquals("No Sync",fields.get("VideoStatus").value());assertEquals("3840x2160p @59.94",fields.get("Format").value());assertEquals("8",fields.get("ColorDepth").value());assertNull(fields.get("Colorimetry").value());
    }
    @Test void outputsHaveNoInferredSyncStatusAndDoNotParseFormatAsObservedSignal()throws Exception {
        var rows=ioConfigurations(reply(Read.OUTPUTS,"[{\"id\":2,\"Name\":\"HDMIOutput3\",\"Format\":\"3840x2160p CEA @59.94\",\"HDRMetaFileIndex\":0}]"));
        assertEquals(2,rows.getFirst().configurationId());assertFalse(rows.getFirst().fields().containsKey("SyncStatus"));
    }
    @Test void wrongTypeMissingAndExplicitEmptyStringsRemainDifferent()throws Exception {
        var fields=ioConfigurations(reply(Read.INPUTS,"[{\"id\":0,\"Name\":\"\",\"SyncStatus\":false,\"VideoStatus\":null}]" )).getFirst().fields();
        assertEquals("",fields.get("Name").value());assertTrue(fields.get("Name").observed());assertEquals("string_required",fields.get("SyncStatus").reason());assertEquals("value_unavailable",fields.get("VideoStatus").reason());
    }
    @Test void duplicateMissingFractionalOrNegativeConfigurationIdsRejectWholeSet() {
        for(var raw:List.of("[{\"id\":0},{\"id\":0}]","[{}]","[{\"id\":1.0}]","[{\"id\":-1}]","[{\"id\":2147483648}]","[null]"))assertThrows(IOException.class,()->ioConfigurations(reply(Read.INPUTS,raw)));
    }
    @Test void listsAreBoundedAndOtherReadCannotUseIoProjection()throws Exception {
        assertThrows(IOException.class,()->ioConfigurations(reply(Read.POWER_STATUS,"[]")));assertThrows(IOException.class,()->ioConfigurations(reply(Read.INPUTS,"null")));
        var rows=new StringJoiner(",","[","]");for(int i=0;i<513;i++)rows.add("{\"id\":"+i+"}");assertThrows(IOException.class,()->ioConfigurations(reply(Read.INPUTS,rows.toString())));
    }
    @Test void rawTreesAndProjectedListsAreDeeplyImmutableAndKeepNullFalseZero()throws Exception {
        var raw=(Map<?,?>)reply(Read.FRAME_SETTINGS,"{\"a\":[null,false,0]}").response();var values=(List<?>)raw.get("a");assertNull(values.get(0));assertEquals(false,values.get(1));assertEquals(0L,values.get(2));
        assertThrows(UnsupportedOperationException.class,raw::clear);assertThrows(UnsupportedOperationException.class,values::clear);
        var configs=ioConfigurations(reply(Read.INPUTS,"[{\"id\":0}]"));assertThrows(UnsupportedOperationException.class,configs::clear);assertThrows(UnsupportedOperationException.class,()->configs.getFirst().fields().clear());
    }
    @Test void backupConfigurationIsRetainedWithoutAnActiveBackupFlag()throws Exception {
        var response=(Map<?,?>)reply(Read.SOURCE_BACKUPS,"{\"id\":0,\"Backup\":[{\"id\":2,\"inputId\":4,\"stillId\":null,\"destId\":null}]}").response();
        assertFalse(response.containsKey("backupActive"));assertEquals(1,((List<?>)response.get("Backup")).size());
    }
    @Test void powerCodesDoNotTurnAbsenceOrUnknownIntoHealthy() {
        assertEquals(PowerState.NOT_PRESENT,powerState(0L));assertEquals(PowerState.NO_AC,powerState(1L));assertEquals(PowerState.NO_DC,powerState(2L));assertEquals(PowerState.OK,powerState(3L));
        for(var value:Arrays.asList(null,-1L,4L,Long.MAX_VALUE))assertEquals(PowerState.UNKNOWN,powerState(value));
    }
    @Test void malformedUtf8DuplicateTrailingAndBatchMessagesAreRejected() {
        assertThrows(IOException.class,()->decode(Toolset.TEN,Read.INPUTS,7,new byte[]{(byte)0xc3,0x28}));
        for(var raw:List.of("[]","{} {}","{\"jsonrpc\":\"2.0\",\"id\":\"7\",\"result\":{\"success\":0,\"success\":1,\"response\":[]}}"))assertThrows(IOException.class,()->decode(Toolset.TEN,Read.INPUTS,7,bytes(raw)));
    }
    @Test void numericStringContainerAndDepthLimitsRemainBounded() {
        for(var raw:List.of("9223372036854775808","1e-1025","[".repeat(26)+"0"+"]".repeat(26),"["+"0,".repeat(1024)+"0]","\"\\ud800\"","{\"\\udc00\":1}","\"bad\\nline\""))assertThrows(IOException.class,()->reply(Read.FRAME_SETTINGS,raw));
        assertThrows(IOException.class,()->decode(Toolset.TEN,Read.INPUTS,7,new byte[MAX_BYTES+1]));
    }
}
