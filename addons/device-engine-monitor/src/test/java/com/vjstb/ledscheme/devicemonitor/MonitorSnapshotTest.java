package com.vjstb.ledscheme.devicemonitor;

import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

/** Source availability and missing port data must never become invented video/backup health. */
class MonitorSnapshotTest {
    static Map<String,Object> field(Object value,String quality,long age,long ttl) {
        var field=new LinkedHashMap<String,Object>();field.put("value",value);field.put("quality",quality);field.put("unit",null);
        field.put("ageMs",age);field.put("ttlMs",ttl);field.put("source",Map.of("adapterId","fixture","sourceKind","simulation"));
        field.put("reasonCode",quality.equals("unknown")?"not_available":quality.equals("unsupported")?"not_supported":null);
        field.put("receivedAt","2026-12-03T00:00:00Z");field.put("deviceTime",null);return field;
    }
    static Map<String,Object> device(Map<String,Object> fields,List<?> ports) {
        return new LinkedHashMap<>(Map.of("deviceId","fixture:1","adapter",Map.of("id","fixture"),"connection","connected",
                "model","Controller","firmware","1","identityQuality","fixture","fields",fields,"ports",ports));
    }
    static Map<String,Object> snapshot(Map<String,Object> device){return new LinkedHashMap<>(Map.of("schemaVersion",1,"engineEpoch","epoch-1","revision",1L,"generatedAt","2026-12-03T00:00:01Z","devices",List.of(device)));}
    static MonitorSnapshot.Device read(Map<String,Object> fields,List<?> ports){return MonitorSnapshot.read(snapshot(device(fields,ports))).devices().getFirst();}
    @Test void falseZeroUnknownAndUnsupportedStayDistinct() {
        var d=read(Map.of("ready",field(false,"observed",0,10),"count",field(0,"observed",0,10),"active",field(null,"unknown",0,10),"sync",field(null,"unsupported",0,10)),List.of());
        assertEquals(false,d.fields().get("ready").value());assertEquals(0,d.fields().get("count").value());assertNull(d.fields().get("active").value());
        assertEquals(MonitorSnapshot.Quality.UNKNOWN,d.fields().get("active").quality());assertEquals(MonitorSnapshot.Quality.UNSUPPORTED,d.fields().get("sync").quality());
        assertEquals(MonitorSnapshot.Coverage.PARTIAL,d.coverage());assertEquals("not_available",d.fields().get("active").reason());
    }
    @Test void physicalSemanticsComeOnlyFromDescriptorAndDoNotInferBackupActivity() {
        var p=Map.of("id","out16","label","Port 16","role","LED_DATA","metrics",Map.of("backupRole","r","backupReady","ready","backupActive","active","receiverCount","count"));
        var d=read(Map.of("r",field("backup","observed",0,10),"ready",field(true,"observed",0,10),
                "active",field(false,"observed",0,10),"count",field(null,"unsupported",0,10),"port.16.link",field("up","observed",0,10)),List.of(p));
        var port=d.ports().getFirst();assertEquals(true,d.metric(port,"backupReady").value());assertEquals(false,d.metric(port,"backupActive").value());
        assertNull(d.metric(port,"link"));assertNull(d.metric(port,"receiverCount").value());assertEquals("backup",d.metric(port,"backupRole").value());
    }
    @Test void sourceOfflineDoesNotInventProcessOrRenderFailureAndOnlyAgesItsData() {
        var raw=device(Map.of("composition.targetFps",field(60,"observed",0,10)),List.of());raw.put("connection","offline");
        var d=MonitorSnapshot.read(snapshot(raw)).devices().getFirst();assertEquals("offline",d.sourceConnection());assertEquals(1,d.fields().size());
        assertEquals(60,d.fields().get("composition.targetFps").value());assertEquals(MonitorSnapshot.Quality.STALE,d.fields().get("composition.targetFps").quality());
        assertFalse(d.fields().containsKey("process.running"));assertFalse(d.fields().containsKey("fps.actual"));assertFalse(d.fields().containsKey("video.fault"));
    }
    @Test void independentAgentDataNeedsNoWebApiFieldOrSyntheticApiFailure() {
        var d=read(Map.of("system.cpu.percent",field(12.5,"observed",2,100),"process.running",field(true,"observed",2,100)),List.of());
        assertEquals(MonitorSnapshot.Coverage.CURRENT,d.coverage());assertEquals(2,d.fields().size());assertFalse(d.fields().containsKey("api.available"));
    }
    @Test void cacheAgesWithoutChangingValuesOrUsingWallClock() {
        var snapshot=MonitorSnapshot.read(snapshot(device(Map.of("link",field("up","observed",9,10)),List.of())));
        assertEquals(MonitorSnapshot.Quality.OBSERVED,snapshot.aged(1).devices().getFirst().fields().get("link").quality());
        var aged=snapshot.aged(2).devices().getFirst();assertEquals(MonitorSnapshot.Quality.STALE,aged.fields().get("link").quality());
        assertEquals("up",aged.fields().get("link").value());assertEquals(11L,aged.fields().get("link").ageMs());assertEquals(MonitorSnapshot.Coverage.STALE,aged.coverage());
        assertEquals(9L,snapshot.devices().getFirst().fields().get("link").ageMs());assertThrows(IllegalArgumentException.class,()->snapshot.aged(-1));
    }
    @Test void ageSaturatesAndAnExpiredObservedFieldIsStaleOnRead() {
        var d=read(Map.of("x",field(1,"observed",Long.MAX_VALUE-1,10)),List.of());
        var aged=d.aged(10);assertEquals(Long.MAX_VALUE,aged.fields().get("x").ageMs());assertEquals(MonitorSnapshot.Quality.STALE,aged.fields().get("x").quality());
    }
    @Test void duplicateIdentityOrPortNeverSilentlyMergesEquipment() {
        var device=device(Map.of(),List.of());var raw=snapshot(device);raw.put("devices",List.of(device,device));
        assertThrows(IllegalArgumentException.class,()->MonitorSnapshot.read(raw));
        var port=Map.of("id","p","label","Port","role","UNKNOWN","metrics",Map.of());
        assertThrows(IllegalArgumentException.class,()->read(Map.of(),List.of(port,port)));
    }
    @Test void wrongSchemaAndDanglingPortReferencesAreErrors() {
        var raw=snapshot(device(Map.of(),List.of()));raw.put("schemaVersion",2);
        assertThrows(IllegalArgumentException.class,()->MonitorSnapshot.read(raw));
        assertThrows(IllegalArgumentException.class,()->read(Map.of(),List.of(Map.of("id","p","label","P","role","LED_DATA","metrics",Map.of("link","missing")))));
    }
    @Test void scalarAndQualityBoundsRejectCorruptedDataWithoutInventingDefaults() {
        for(var f:List.of(field(null,"observed",0,10),field(3,"unknown",0,10),field(Double.NaN,"observed",0,10),field(1,"observed",-1,10),field(1,"healthy",0,10)))
            assertThrows(IllegalArgumentException.class,()->read(Map.of("x",f),List.of()));
        var f=field(1,"observed",0,10);f.remove("ttlMs");assertThrows(IllegalArgumentException.class,()->read(Map.of("x",f),List.of()));
    }
    @Test void projectionIsDetachedFromCallerMapsAndRetainsNoMutableContainers() {
        var field=field(1,"observed",0,10);var fields=new LinkedHashMap<String,Object>();fields.put("x",field);
        var projected=read(fields,List.of());field.put("value",2);fields.clear();assertEquals(1,projected.fields().get("x").value());
        assertThrows(UnsupportedOperationException.class,()->projected.fields().clear());assertThrows(UnsupportedOperationException.class,()->projected.ports().clear());
    }
}
