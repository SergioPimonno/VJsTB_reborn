package com.vjstb.ledscheme.blackbox;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.time.Instant;
import java.util.*;

/** Local monotonic intervals are comparable only inside runId, never across computers/restarts. */
public record JournalRecord(String runId,long elapsedNanos,String recordedAt,String projectId,String sceneId,
                            String deviceId,String portId,String kind,String fieldId,String quality,
                            String receivedAt,String deviceTime,String timeQuality,String payload) {
    public static final int MAX_PAYLOAD_BYTES=64*1024;
    private static final ObjectMapper JSON=new ObjectMapper();
    public JournalRecord {
        id(runId,false);if(elapsedNanos<0)throw new IllegalArgumentException("Negative interval");time(recordedAt,false);
        id(projectId,true);id(sceneId,true);id(deviceId,true);id(portId,true);id(fieldId,true);
        if(!Set.of("snapshot","change","connection","incident","gap","started","stopped","clock_shift","context","source_error").contains(kind))throw new IllegalArgumentException("Invalid event kind");
        if(!Set.of("observed","stale","unknown","unsupported").contains(quality))throw new IllegalArgumentException("Invalid quality");
        time(receivedAt,true);time(deviceTime,true);
        if(!Set.of("unknown","device_reported").contains(timeQuality))throw new IllegalArgumentException("Invalid time quality");
        Objects.requireNonNull(payload);
        if(payload.getBytes(java.nio.charset.StandardCharsets.UTF_8).length>MAX_PAYLOAD_BYTES)throw new IllegalArgumentException("Event payload exceeds bound");
        try{if(!JSON.readTree(payload).isObject())throw new IllegalArgumentException("Expected event object");}
        catch(java.io.IOException invalid){throw new IllegalArgumentException("Invalid event JSON",invalid);}
    }
    private static void id(String s,boolean optional){if(optional&&s==null)return;if(s==null||s.isBlank()||s.length()>256||s.chars().anyMatch(Character::isISOControl))throw new IllegalArgumentException("Invalid event ID");}
    private static void time(String s,boolean optional){if(optional&&s==null)return;try{Instant.parse(Objects.requireNonNull(s));}catch(RuntimeException invalid){throw new IllegalArgumentException("Invalid timestamp");}}
}
