package com.vjstb.ledscheme.devicemanager;

import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class NetworkStateTest {
    static Map<String,Object> value(Object value,String quality){var raw=new HashMap<String,Object>();raw.put("value",value);raw.put("quality",quality);raw.put("ageMs",10);raw.put("ttlMs",100);return raw;}
    static ManagerData.Device device(String connection,Map<String,Object> fields){return new ManagerData.Device("d","a","D","simulation",connection,fields,
            List.of(new ManagerData.Port("p","LED","LED_DATA",Map.of("link","link","backupReady","ready","backupActive","active"))));}
    @Test void reserveReadyMissingAndFalseAreSeparate(){
        var d=device("connected",Map.of("ready",value(true,"observed"),"active",value(false,"observed"),"count",value(null,"unknown")));
        var s=NetworkState.summarize(d,0);assertFalse(s.backupActive());assertFalse(s.linkDown());assertEquals("Частичные данные",s.coverage());
    }
    @Test void onlyFreshExplicitFlagsProduceActiveMarkers(){
        var d=device("connected",Map.of("active",value(true,"observed"),"link",value("down","observed")));
        assertTrue(NetworkState.summarize(d,0).backupActive());assertTrue(NetworkState.summarize(d,0).linkDown());
        var stale=NetworkState.summarize(d,91);assertFalse(stale.backupActive());assertFalse(stale.linkDown());assertEquals("Устарели",stale.coverage());
        var offline=NetworkState.summarize(device("offline",d.fields()),0);assertFalse(offline.backupActive());assertEquals("Устарели",offline.coverage());
    }
    @Test void missingDescriptorsAndEmptyCacheAreNotHealthy(){
        assertEquals("Нет данных",NetworkState.summarize(null,0).coverage());
        var d=new ManagerData.Device("d","a","D","","connected",Map.of(),List.of(new ManagerData.Port("p","P","UNKNOWN",Map.of())));
        assertEquals("Нет данных",NetworkState.summarize(d,0).coverage());assertFalse(NetworkState.summarize(d,0).linkDown());
    }
}
