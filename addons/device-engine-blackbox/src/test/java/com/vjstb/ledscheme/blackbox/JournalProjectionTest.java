package com.vjstb.ledscheme.blackbox;

import com.vjstb.ledscheme.addon.AddonHost;
import java.time.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class JournalProjectionTest {
    static final Instant TIME=Instant.parse("2026-12-04T00:00:00Z");
    static final AddonHost.ProjectContext PROJECT=new AddonHost.ProjectContext("project","Private show name","scene","Private scene name");
    static Map<String,Object> field(Object value,String quality){var f=new LinkedHashMap<String,Object>();f.put("value",value);f.put("quality",quality);f.put("ageMs",10);f.put("ttlMs",1000);
        f.put("receivedAt",TIME.toString());f.put("deviceTime",TIME.minusSeconds(2).toString());f.put("source",Map.of("sourceKind","simulation","endpoint","https://user:password@device"));return f;}
    static Map<String,Object> raw(Map<String,Object> fields){return new LinkedHashMap<>(Map.of("schemaVersion",1,"engineEpoch","epoch","devices",List.of(Map.of("deviceId","fixture:1","adapter",Map.of("id","fixture-adapter"),"connection","connected","fields",fields,
            "ports",List.of(Map.of("id","p16","metrics",Map.of("backupReady","ready","backupActive","active","receiverCount","count")))))));}
    static Map<String,Object> values(boolean active){return raw(Map.of("ready",field(true,"observed"),"active",field(active,"observed"),"count",field(0,"observed"),"system.cpu.percent",field(25,"observed")));}
    @Test void onlyStateChangesAreEventsWhileContinuousMetricsUsePeriodicSnapshots(){
        var p=new JournalProjection(0,1000);var first=p.sample(values(false),PROJECT,0,TIME);
        assertEquals(1,first.stream().filter(e->e.kind().equals("snapshot")).count());
        assertTrue(p.sample(values(false),PROJECT,500_000_000,TIME.plusMillis(500)).isEmpty());
        var changed=p.sample(values(true),PROJECT,600_000_000,TIME.plusMillis(600));
        assertEquals(1,changed.size());assertEquals("change",changed.getFirst().kind());assertEquals("active",changed.getFirst().fieldId());assertEquals("p16",changed.getFirst().portId());
        assertTrue(changed.getFirst().payload().contains("true"));assertEquals("unknown",changed.getFirst().timeQuality());
        var periodic=p.sample(values(true),PROJECT,1_100_000_000,TIME.plusMillis(1100));assertEquals(1,periodic.size());assertEquals("snapshot",periodic.getFirst().kind());
    }
    @Test void privacyProjectionOmitsEndpointsCredentialsPathsNamesAndUnboundedText(){
        var p=new JournalProjection(0,1000);var payload=p.sample(raw(Map.of("accessToken",field("SECRET","observed"),"media.path",field("C:/private/client.mp4","observed"),
                "error.text",field("PASSWORD=secret","observed"),"apiKey",field(987654321,"observed"),"authorization",field(123456789,"observed"),"count",field(0,"observed"),"ready",field(false,"observed"))),PROJECT,0,TIME).toString();
        assertFalse(payload.contains("987654321"));assertFalse(payload.contains("123456789"));
        assertFalse(payload.contains("SECRET"));assertFalse(payload.contains("PASSWORD"));assertFalse(payload.contains("client.mp4"));assertFalse(payload.contains("https://"));assertFalse(payload.contains("Private show"));
        assertTrue(payload.contains("\"value\":0"));assertTrue(payload.contains("\"value\":false"));
    }
    @Test void receptionDeviceAndLocalTimeRemainSeparateAndClockJumpDoesNotReverseOrder(){
        var p=new JournalProjection(100,1000);p.sample(values(false),PROJECT,100,TIME);
        var rows=p.sample(values(true),PROJECT,1_000_000_100,TIME.minusSeconds(600));
        var change=rows.stream().filter(r->r.kind().equals("change")).findFirst().orElseThrow();
        assertEquals(1_000_000_000,change.elapsedNanos());assertEquals(TIME.toString(),change.receivedAt());assertEquals(TIME.minusSeconds(2).toString(),change.deviceTime());
        assertTrue(rows.stream().anyMatch(r->r.kind().equals("clock_shift")));assertEquals(TIME.minusSeconds(600).toString(),change.recordedAt());
    }
    @Test void staleReadAndUnavailableSourceNeverProduceFreshBackupAssertions(){
        var p=new JournalProjection(0,1000);var initial=p.sample(values(true),PROJECT,0,TIME,2000);
        var snapshot=initial.stream().filter(r->r.kind().equals("snapshot")).findFirst().orElseThrow();assertTrue(snapshot.payload().contains("\"quality\":\"stale\""));
        var empty=new LinkedHashMap<>(values(true));empty.put("devices",List.of());var changes=p.sample(empty,PROJECT,1,TIME);
        assertEquals("connection",changes.getFirst().kind());assertTrue(changes.getFirst().payload().contains("unavailable"));
    }
    @Test void epochAndScopeChangesRequireNewSnapshotWithoutAssigningOldDeviceStateToNewScene(){
        var p=new JournalProjection(0,1000);p.sample(values(false),PROJECT,0,TIME);var restart=values(true);restart.put("engineEpoch","new-epoch");
        var rows=p.sample(restart,PROJECT,1,TIME);assertTrue(rows.stream().anyMatch(r->r.kind().equals("gap")));assertFalse(rows.stream().anyMatch(r->r.kind().equals("change")));
        var scene=new AddonHost.ProjectContext("project",null,"other",null);rows=p.sample(restart,scene,2,TIME);
        assertTrue(rows.stream().allMatch(r->r.sceneId().equals("other")));assertTrue(rows.stream().anyMatch(r->r.kind().equals("context")));
    }
    @Test void unknownAndUnsupportedRemainDifferentFromFalseAndZero(){
        var p=new JournalProjection(0,1000);var rows=p.sample(raw(Map.of("ready",field(false,"observed"),"active",field(null,"unknown"),"count",field(null,"unsupported"))),PROJECT,0,TIME);
        var payload=rows.stream().filter(r->r.kind().equals("snapshot")).findFirst().orElseThrow().payload();
        assertTrue(payload.contains("\"quality\":\"unknown\""));assertTrue(payload.contains("\"quality\":\"unsupported\""));assertTrue(payload.contains("\"value\":false"));
    }
    @Test void malformedSchemaAndAmbiguousDeviceIdsAreRejected(){
        var p=new JournalProjection(0,1000);var data=values(false);var devices=(List<?>)data.get("devices");data.put("devices",List.of(devices.getFirst(),devices.getFirst()));
        assertThrows(IllegalArgumentException.class,()->p.sample(data,PROJECT,0,TIME));
        assertThrows(IllegalArgumentException.class,()->p.sample(Map.of("schemaVersion",2),PROJECT,0,TIME));
    }
    @Test void largeServerSnapshotsKeepAllFieldsInBoundedLinkedParts()throws Exception{
        var fields=new LinkedHashMap<String,Object>();for(int i=0;i<1024;i++)fields.put("metric."+i,field(i,"observed"));
        var projection=new JournalProjection(0,1000);var rows=projection.sample(raw(fields),PROJECT,0,TIME).stream().filter(r->r.kind().equals("snapshot")).toList();
        assertTrue(rows.size()>1);var merged=new HashSet<String>();var json=new com.fasterxml.jackson.databind.ObjectMapper();
        for(int i=0;i<rows.size();i++){
            var row=rows.get(i);assertTrue(row.payload().getBytes(java.nio.charset.StandardCharsets.UTF_8).length<=JournalRecord.MAX_PAYLOAD_BYTES);
            var part=json.readTree(row.payload());assertEquals(i+1,part.get("partIndex").asInt());assertEquals(rows.size(),part.get("partCount").asInt());
            part.get("fields").fieldNames().forEachRemaining(key->assertTrue(merged.add(key)));assertEquals(rows.getFirst().runId(),row.runId());assertEquals(rows.getFirst().elapsedNanos(),row.elapsedNanos());
        }
        assertEquals(fields.keySet(),merged);
    }
}
