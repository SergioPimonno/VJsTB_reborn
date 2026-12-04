package com.vjstb.ledscheme.serveragent;

import com.fasterxml.jackson.core.*;
import com.fasterxml.jackson.databind.*;
import com.vjstb.ledscheme.deviceengine.spi.DeviceAdapterFactory.*;
import java.io.*;
import java.time.Instant;
import java.util.*;

/** Protocol1 decoder. Native configured output/OS evidence never becomes render/sync evidence. */
public record AgentFrame(String agentId,String runId,long sequence,long elapsedMs,int intervalMs,Instant wallTime,
                         Map<String,Reading> fields,List<Port> ports,List<Event> events) {
    public record Reading(Object value,String unit,String quality,String reason,long sampledMs,long ttlMs){}
    public record Event(String recordId,int eventId,int level,String fileTime){}
    public AgentFrame{fields=Map.copyOf(fields);ports=List.copyOf(ports);events=List.copyOf(events);}
    private static final ObjectMapper JSON=new ObjectMapper(JsonFactory.builder()
            .enable(StreamReadFeature.STRICT_DUPLICATE_DETECTION)
            .streamReadConstraints(StreamReadConstraints.builder().maxNestingDepth(12).maxStringLength(1024).maxNumberLength(24).build()).build())
            .enable(DeserializationFeature.FAIL_ON_TRAILING_TOKENS);
    public static AgentFrame decode(byte[] bytes,String expectedId)throws IOException{
        if(bytes.length<2||bytes.length>512*1024)throw bad();
        try{
            var root=JSON.readTree(bytes);object(root);exactKeys(root,Set.of("schemaVersion","agentVersion","agentId","runId","sequence","sampleIntervalMs","elapsedMs","wallTime","collectionMs","fields","ports","events"));
            if(integer(root,"schemaVersion",1,1)!=1||!text(root,"agentVersion",32).equals("0.0.0"))throw bad();
            String id=text(root,"agentId",64);if(!id.matches("[A-Za-z0-9_-]+")||!id.equals(expectedId))throw bad();
            String run=text(root,"runId",38);if(!run.matches("\\{[0-9a-fA-F-]{36}}"))throw bad();UUID.fromString(run.substring(1,37));
            long sequence=integer(root,"sequence",1,Long.MAX_VALUE),elapsed=integer(root,"elapsedMs",0,Long.MAX_VALUE);
            int interval=(int)integer(root,"sampleIntervalMs",1000,60_000);Instant time=Instant.parse(text(root,"wallTime",40));
            var duration=root.get("collectionMs");if(duration==null||!duration.isNumber()||!Double.isFinite(duration.doubleValue())||duration.doubleValue()<0||duration.doubleValue()>elapsed)throw bad();
            var input=root.get("fields");object(input);if(input.size()>1024)throw bad();var fields=new LinkedHashMap<String,Reading>();
            for(var items=input.fields();items.hasNext();){var item=items.next();String key=item.getKey();if(!key.matches("[a-zA-Z0-9_.-]{1,128}"))throw bad();var field=item.getValue();object(field);
                if(key.startsWith("events.record."))throw bad();
                exactKeys(field,Set.of("value","unit","quality","reasonCode","sampledElapsedMs","ttlMs"));
                String quality=text(field,"quality",16);if(!Set.of("observed","unknown","unsupported").contains(quality))throw bad();
                String unit=nullable(field,"unit",32),reason=nullable(field,"reasonCode",128);Object value=scalar(field.get("value"));
                long sampled=integer(field,"sampledElapsedMs",0,elapsed),ttl=integer(field,"ttlMs",1000,180_000);
                if(quality.equals("observed")?(value==null||reason!=null):(value!=null||reason==null||reason.isBlank()))throw bad();
                fields.put(key,new Reading(value,unit,quality,reason,sampled,ttl));
            }
            var rawPorts=root.get("ports");if(rawPorts==null||!rawPorts.isArray()||rawPorts.size()>128)throw bad();var ports=new ArrayList<Port>();var ids=new HashSet<String>();
            for(var p:rawPorts){object(p);exactKeys(p,Set.of("id","label","role","metrics"));String portId=text(p,"id",128);if(!ids.add(portId))throw bad();var metrics=p.get("metrics");object(metrics);if(metrics.size()>32)throw bad();var mapping=new LinkedHashMap<String,String>();
                for(var m=metrics.fields();m.hasNext();){var entry=m.next();if(!entry.getValue().isTextual()||!fields.containsKey(entry.getValue().asText()))throw bad();mapping.put(entry.getKey(),entry.getValue().asText());}
                String role=text(p,"role",16);if(!Set.of("NETWORK","VIDEO").contains(role))throw bad();ports.add(new Port(portId,text(p,"label",128),role,mapping));
            }
            var rawEvents=root.get("events");if(rawEvents==null||!rawEvents.isArray()||rawEvents.size()>16)throw bad();var events=new ArrayList<Event>();var records=new HashSet<String>();
            for(var e:rawEvents){object(e);exactKeys(e,Set.of("recordId","eventId","level","fileTime"));String record=digits(e,"recordId"),stamp=digits(e,"fileTime");if(!records.add(record))throw bad();events.add(new Event(record,(int)integer(e,"eventId",0,65535),(int)integer(e,"level",1,3),stamp));}
            return new AgentFrame(id,run,sequence,elapsed,interval,time,fields,ports,events);
        }catch(IOException|IllegalArgumentException|IllegalStateException failure){throw bad();}
    }
    public Map<String,Field> engineFields(long transitAgeMs){
        if(transitAgeMs<0)throw new IllegalArgumentException("Negative age");var output=new LinkedHashMap<String,Field>();
        fields.forEach((key,reading)->{
            long sourceAge=elapsedMs-reading.sampledMs();long remaining=reading.ttlMs()-Math.min(reading.ttlMs(),sourceAge)-Math.min(reading.ttlMs(),transitAgeMs);
            boolean expired=remaining<=0;output.put(key,new Field(expired?null:reading.value(),reading.unit(),expired?"unknown":reading.quality(),Math.max(1,remaining),expired?"agent_sample_stale":reading.reason(),null));
        });
        // Keep the bounded OS event metadata available to ordinary Engine/Black Box consumers.
        // Record IDs form the keys, so a client can deduplicate repeated native samples.
        for(var event:events){
            String prefix="events.record."+event.recordId()+".";
            var sampleClock=fields.get("events.sampledCount");
            long sourceAge=sampleClock==null||!sampleClock.quality().equals("observed")?Long.MAX_VALUE:elapsedMs-sampleClock.sampledMs();
            long sourceTtl=sampleClock==null?1:sampleClock.ttlMs();
            long remaining=sourceTtl-Math.min(sourceTtl,sourceAge)-Math.min(sourceTtl,transitAgeMs);
            boolean expired=remaining<=0;String quality=expired?"unknown":"observed",reason=expired?"agent_sample_stale":null;long ttl=Math.max(1,remaining);
            if(output.putIfAbsent(prefix+"eventId",new Field(expired?null:event.eventId(),null,quality,ttl,reason,null))!=null)throw new IllegalArgumentException("agent_event_key_collision");
            if(output.putIfAbsent(prefix+"level",new Field(expired?null:event.level(),null,quality,ttl,reason,null))!=null)throw new IllegalArgumentException("agent_event_key_collision");
            if(output.putIfAbsent(prefix+"fileTime",new Field(expired?null:new java.math.BigInteger(event.fileTime()),"100ns-since-1601",quality,ttl,reason,null))!=null)throw new IllegalArgumentException("agent_event_key_collision");
        }
        if(output.size()>1024)throw new IllegalArgumentException("agent_fields_limit");
        return Map.copyOf(output);
    }
    private static Object scalar(JsonNode n)throws IOException{if(n==null)throw bad();if(n.isNull())return null;if(n.isBoolean())return n.booleanValue();
        if(n.isTextual()){String value=n.textValue();if(value.length()>256||value.chars().anyMatch(Character::isISOControl))throw bad();return value;}
        if(n.isIntegralNumber()){var value=n.bigIntegerValue();if(value.bitLength()>64||value.signum()<0)throw bad();return value;}
        if(n.isFloatingPointNumber()&&Double.isFinite(n.doubleValue())&&Math.abs(n.doubleValue())<=1e20)return n.decimalValue();throw bad();}
    private static String digits(JsonNode n,String key)throws IOException{String value=text(n,key,20);if(!value.matches("[0-9]{1,20}")||new java.math.BigInteger(value).bitLength()>64)throw bad();return value;}
    private static void object(JsonNode n)throws IOException{if(n==null||!n.isObject())throw bad();}
    private static void exactKeys(JsonNode n,Set<String> keys)throws IOException{if(n.size()!=keys.size())throw bad();for(var it=n.fieldNames();it.hasNext();)if(!keys.contains(it.next()))throw bad();}
    private static long integer(JsonNode n,String key,long min,long max)throws IOException{var v=n.get(key);if(v==null||!v.isIntegralNumber()||!v.canConvertToLong()||v.longValue()<min||v.longValue()>max)throw bad();return v.longValue();}
    private static String nullable(JsonNode n,String key,int max)throws IOException{var v=n.get(key);if(v==null)throw bad();return v.isNull()?null:text(n,key,max);}
    private static String text(JsonNode n,String key,int max)throws IOException{var v=n.get(key);if(v==null||!v.isTextual()||v.textValue().length()>max||v.textValue().chars().anyMatch(Character::isISOControl))throw bad();return v.textValue();}
    private static IOException bad(){return new IOException("invalid_agent_frame");}
}
