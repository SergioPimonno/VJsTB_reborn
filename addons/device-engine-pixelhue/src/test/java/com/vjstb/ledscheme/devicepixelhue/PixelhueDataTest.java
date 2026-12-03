package com.vjstb.ledscheme.devicepixelhue;

import org.junit.jupiter.api.Test;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.*;
import static com.vjstb.ledscheme.devicepixelhue.PixelhueData.*;
import static org.junit.jupiter.api.Assertions.*;

class PixelhueDataTest {
    private static byte[] bytes(String text){return text.getBytes(StandardCharsets.UTF_8);}
    private static Interfaces interfaces(String rows,String total)throws IOException{return interfacesData(bytes("{\"list\":"+rows+",\"totalCount\":"+total+"}"));}
    private static Backups backups(String rows,int enabled)throws IOException{return backupsData(bytes("{\"sourceBackup\":{\"enable\":"+enabled+",\"primaryFirst\":1,\"backup\":"+rows+"}}"));}
    private static String pair(String using){return "{\"id\":0,\"primarySourceId\":9,\"primarySourceType\":2,\"backupSourceId\":16,\"backupSourceType\":2,"+using+"}";}
    @Test void onlyTwoExactBodylessGetsAreAllowedIncludingSamePathWriteBan() {
        requireRead("GET",INTERFACES_PATH,false);requireRead("GET",BACKUPS_PATH,false);
        for(var method:List.of("PUT","POST","get"))assertThrows(IllegalArgumentException.class,()->requireRead(method,BACKUPS_PATH,false));
        assertThrows(IllegalArgumentException.class,()->requireRead("GET",BACKUPS_PATH,true));
        for(var path:List.of(BACKUPS_PATH+"?enable=1",BACKUPS_PATH+"#x",BACKUPS_PATH+"/",INTERFACES_PATH+"/../take"))assertThrows(IllegalArgumentException.class,()->requireRead("GET",path,false));
    }
    @Test void interfaceIdNameStateAndConnectorCodesRemainSeparate()throws Exception {
        var data=interfaces("[{\"interfaceId\":1024,\"general\":{\"name\":\"Input 1-2\"},\"state\":7,\"auxiliaryInfo\":{\"connectorInfo\":{\"interfaceType\":2,\"type\":5,\"workMode\":0}},\"linkInfo\":{\"isLink\":0}}]","1");
        var row=data.entries().getFirst();assertEquals(1024,row.interfaceId());assertEquals("Input 1-2",row.name());assertEquals(7L,row.stateCode().value());assertEquals(Signal.SIGNAL,row.signal());assertEquals(0L,row.workMode().value());assertEquals(0L,row.linkCode().value());assertTrue(data.countMatches());
    }
    @Test void linkCodeAloneDoesNotImplySignalAndMissingStateIsUnknown()throws Exception {
        var row=interfaces("[{\"interfaceId\":0,\"linkInfo\":{\"isLink\":1}}]","1").entries().getFirst();assertEquals(Signal.UNKNOWN,row.signal());assertNull(row.stateCode().value());assertNull(row.name());
    }
    @Test void everyKnownStateMapsWithoutCollapsingDisabledUnstableAndOverload() {
        for(long code:new long[]{1,2,7})assertEquals(Signal.SIGNAL,signal(code));
        for(long code:new long[]{0,3,8})assertEquals(Signal.NO_SIGNAL,signal(code));
        assertEquals(Signal.DISABLED,signal(4L));
        for(long code:new long[]{5,6,12})assertEquals(Signal.OVERLOAD,signal(code));
        for(long code:new long[]{9,10,11})assertEquals(Signal.UNSTABLE,signal(code));
        for(var code:Arrays.asList(null,-1L,13L,Long.MAX_VALUE))assertEquals(Signal.UNKNOWN,signal(code));
    }
    @Test void futureStateCodeIsPreservedWithoutClaimingNoSignalOrHealth()throws Exception {
        var row=interfaces("[{\"interfaceId\":0,\"state\":99}]","1").entries().getFirst();assertEquals(99L,row.stateCode().value());assertEquals(Signal.UNKNOWN,row.signal());
    }
    @Test void malformedNumericValuesAreUnknownNotConvertedToZero()throws Exception {
        for(var raw:List.of("\"1\"","true","1.0","-1","9007199254740992","null"))assertNull(interfaces("[{\"interfaceId\":0,\"state\":"+raw+"}]","1").entries().getFirst().stateCode().value());
    }
    @Test void countDoesNotInventMissingInterfacesOrPhysicalPortCount()throws Exception {
        assertFalse(interfaces("[{\"interfaceId\":0}]","2").countMatches());assertFalse(interfaces("[]","null").countMatches());
        assertTrue(interfaces("[]","0").countMatches());assertThrows(IOException.class,()->interfaces("[{\"interfaceId\":0}]","0"));
    }
    @Test void duplicateMissingOrImpreciseInterfaceIdsRejectSnapshot() {
        for(var rows:List.of("[{\"interfaceId\":0},{\"interfaceId\":0}]","[{}]","[{\"interfaceId\":-1}]","[{\"interfaceId\":1.0}]","[{\"interfaceId\":9007199254740992}]","[null]"))assertThrows(IOException.class,()->interfaces(rows,"2"));
    }
    @Test void rowCountNameAndPayloadBoundsAreEnforced() {
        assertThrows(IOException.class,()->interfaces("["+"{},".repeat(MAX_ROWS)+"{}]","1000"));
        for(var name:List.of("bad\\nline","\\ud800","\\udc00","x".repeat(1025)))assertThrows(IOException.class,()->interfaces("[{\"interfaceId\":0,\"general\":{\"name\":\""+name+"\"}}]","1"));
        assertThrows(IOException.class,()->interfacesData(new byte[MAX_BYTES+1]));
    }
    @Test void selectedSourceComparesBothIdAndType()throws Exception {
        var primary=backups("["+pair("\"usingSourceId\":9,\"usingSourceType\":2")+"]",1).entries().getFirst();assertEquals(Selection.PRIMARY,primary.selection());
        var backup=backups("["+pair("\"usingSourceId\":16,\"usingSourceType\":2")+"]",1).entries().getFirst();assertEquals(Selection.BACKUP,backup.selection());
        var other=backups("["+pair("\"usingSourceId\":16,\"usingSourceType\":3")+"]",1).entries().getFirst();assertEquals(Selection.OTHER,other.selection());
    }
    @Test void identicalPrimaryAndBackupCannotBeCalledBackupActive()throws Exception {
        var row=backups("["+pair("\"usingSourceId\":9,\"usingSourceType\":2").replace("\"backupSourceId\":16","\"backupSourceId\":9")+"]",1).entries().getFirst();assertEquals(Selection.AMBIGUOUS,row.selection());
    }
    @Test void missingUsingTypeOrInvalidPairNeverDefaultsToBackup()throws Exception {
        for(var using:List.of("\"usingSourceId\":16","\"usingSourceId\":null,\"usingSourceType\":2","\"usingSourceId\":-1,\"usingSourceType\":2"))assertEquals(Selection.UNKNOWN,backups("["+pair(using)+"]",1).entries().getFirst().selection());
        assertEquals(Selection.UNKNOWN,backups("[{\"id\":0,\"usingSourceId\":16,\"usingSourceType\":2}]",1).entries().getFirst().selection());
    }
    @Test void enableSettingAndSelectedSourceArePreservedIndependently()throws Exception {
        var snapshot=backups("["+pair("\"usingSourceId\":16,\"usingSourceType\":2")+"]",0);assertEquals(0L,snapshot.enableCode().value());assertEquals(Selection.BACKUP,snapshot.entries().getFirst().selection());
    }
    @Test void duplicateBackupIdsAndPartialDeltaWithoutListAreRejected() {
        assertThrows(IOException.class,()->backups("[{\"id\":0},{\"id\":0}]",1));
        assertThrows(IOException.class,()->backupsData(bytes("{\"sourceBackup\":{\"enable\":1}}")));
    }
    @Test void restEnvelopeIsNotAcceptedAsQualifiedDataAndListsAreImmutable()throws Exception {
        assertThrows(IOException.class,()->interfacesData(bytes("{\"code\":0,\"message\":\"ok\",\"data\":{\"list\":[]}}")));
        assertThrows(IOException.class,()->backupsData(bytes("{\"code\":0,\"data\":{\"sourceBackup\":{\"backup\":[]}}}")));
        assertThrows(UnsupportedOperationException.class,()->interfaces("[]","0").entries().clear());assertThrows(UnsupportedOperationException.class,()->backups("[]",0).entries().clear());
    }
    @Test void malformedUtf8DuplicateTrailingBatchDepthAndNumberAreRejected() {
        assertThrows(IOException.class,()->interfacesData(new byte[]{(byte)0xc3,0x28}));
        for(var raw:List.of("[]","{} {}","{\"list\":[],\"list\":[]}","{\"list\":[],\"x\":"+"[".repeat(13)+"0"+"]".repeat(13)+"}","{\"list\":[],\"x\":"+"1".repeat(65)+"}"))assertThrows(IOException.class,()->interfacesData(bytes(raw)));
    }
}
