package com.vjstb.ledscheme.deviceresolume;

import org.junit.jupiter.api.Test;
import java.util.*;
import static com.vjstb.ledscheme.deviceresolume.ResolumeContract.*;
import static org.junit.jupiter.api.Assertions.*;

class ResolumeContractTest {
    @Test void readAllowlistAcceptsOnlyExactBodylessGet() {
        for(var path:List.of(PRODUCT,COMPOSITION,BASE+parameterPath(0),BASE+parameterPath(Long.MAX_VALUE)))assertDoesNotThrow(()->requireRead("GET",path,false));
        for(var method:List.of("POST","PUT","DELETE","get","HEAD"))assertThrows(IllegalArgumentException.class,()->requireRead(method,COMPOSITION,false));
        assertThrows(IllegalArgumentException.class,()->requireRead("GET",PRODUCT,true));
    }
    @Test void rejectsQueriesEncodingRedirectPathsAndControlEndpoints() {
        for(var path:List.of(PRODUCT+"?x=1",PRODUCT+"#f",PRODUCT+"/",BASE+"/parameter/by-id/+1",BASE+"/parameter/by-id/01",
                BASE+"/parameter/by-id/-1",BASE+"/parameter/by-id/9223372036854775808",BASE+"/parameter/by-id/1/trigger",
                BASE+"/parameter/by-id/%31",BASE+"/composition/monitors/1/snapshot",BASE+"/../product","https://host"+PRODUCT))
            assertThrows(IllegalArgumentException.class,()->requireRead("GET",path,false),path);
    }
    @Test void commandsHaveNoMutationValueOrArbitraryPaths() {
        assertEquals("{\"action\":\"subscribe\",\"parameter\":\"/parameter/by-id/9007199254740993\"}",command(ReadAction.SUBSCRIBE,9007199254740993L));
        assertEquals(3,ReadAction.values().length);
        for(var action:ReadAction.values()){String command=command(action,1);assertFalse(command.contains("value"));assertFalse(command.contains("body"));}
        assertThrows(IllegalArgumentException.class,()->command(ReadAction.GET,-1));
    }
    @Test void projectionIsCompositionConfigurationNotHardwareTelemetry() {
        assertEquals(10,Field.values().length);assertEquals("/framerate",Field.TARGET_FPS.pointer());
        assertEquals("FPS",Field.TARGET_FPS.unit());assertNull(Field.MASTER.unit());
        assertTrue(Arrays.stream(Field.values()).noneMatch(f->f.name().contains("GPU")||f.name().contains("GENLOCK")));
    }
}
