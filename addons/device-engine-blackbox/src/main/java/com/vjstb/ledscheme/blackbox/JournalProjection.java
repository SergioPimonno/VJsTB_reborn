package com.vjstb.ledscheme.blackbox;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.vjstb.ledscheme.addon.AddonHost;
import java.time.*;
import java.util.*;
import java.util.regex.Pattern;

/** Projects the existing Engine schema to a bounded, privacy-minimized sampled journal.
 * Continuous numeric metrics live in periodic snapshots; discrete states/quality produce events. */
public final class JournalProjection {
    private static final ObjectMapper JSON=new ObjectMapper();
    private static final Pattern PRIVATE=Pattern.compile("(?i).*(password|secret|token|credential|cookie|api[_.-]?key|authori[sz]ation|auth[_.-]|command|filename|filepath|username|hostname|serialnumber|macaddress).*"),
            ID=Pattern.compile("[A-Za-z0-9_:./-]{1,256}"),FIELD=Pattern.compile("[A-Za-z0-9_.-]{1,128}");
    private static final Set<String> ENUMS=Set.of("up","down","primary","backup","locked","unlocked","ok","fault","unused","active","inactive","ready","not_ready","connected","offline","disconnected","connecting","unavailable","unknown","unsupported");
    private static final Set<String> STATES=Set.of("link","backupRole","backupReady","backupActive","backupFor","receiverCount","sync","syncLocked","error");
    private record Device(String id,String adapter,String connection,Map<String,Map<String,Object>> fields,Map<String,String> fieldPorts,Set<String> discrete){}
    private final String run=UUID.randomUUID().toString();
    private final long began,interval;
    private long lastSnapshot=Long.MIN_VALUE,previousNano;
    private Instant previousWall;
    private String previousEpoch;
    private AddonHost.ProjectContext previousContext;
    private Map<String,Device> previous=Map.of();
    public JournalProjection(long began,long snapshotIntervalMs){
        if(snapshotIntervalMs<1000||snapshotIntervalMs>3_600_000)throw new IllegalArgumentException("Invalid snapshot interval");
        this.began=began;interval=snapshotIntervalMs*1_000_000;
    }
    public String runId(){return run;}
    public void requestSnapshot(){lastSnapshot=Long.MIN_VALUE;}
    public JournalRecord marker(String kind,AddonHost.ProjectContext context,long now,Instant wall,Map<String,Object> payload){
        return record(kind,context,null,null,null,"unknown",null,null,now,wall,payload);
    }
    public List<JournalRecord> sample(Map<String,Object> raw,AddonHost.ProjectContext context,long now,Instant wall){
        return sample(raw,context,now,wall,0);
    }
    public List<JournalRecord> sample(Map<String,Object> raw,AddonHost.ProjectContext context,long now,Instant wall,long readElapsedMs){
        if(readElapsedMs<0)throw new IllegalArgumentException("Negative read age");
        if(!(raw.get("schemaVersion") instanceof Number n)||n.longValue()!=1)throw new IllegalArgumentException("Unsupported Engine schema");
        String epoch=id(raw.get("engineEpoch"));var devices=devices(raw,readElapsedMs);var events=new ArrayList<JournalRecord>();
        boolean changedContext=!sameScope(context,previousContext),reset=previousEpoch!=null&&!previousEpoch.equals(epoch);
        if(changedContext){events.add(marker("context",context,now,wall,Map.of()));previous=Map.of();}
        if(reset){events.add(marker("gap",context,now,wall,Map.of("reason","source_restarted")));previous=Map.of();}
        if(previousWall!=null){
            long drift=Duration.between(previousWall,wall).toMillis()-(now-previousNano)/1_000_000;
            if(Math.abs(drift)>2000)events.add(marker("clock_shift",context,now,wall,Map.of("wallClockDeltaMs",drift)));
        }
        boolean snapshot=lastSnapshot==Long.MIN_VALUE||now-lastSnapshot>=interval||changedContext||reset;
        int omitted=0;
        for(var device:devices.values()){
            var old=previous.get(device.id());
            if(old==null||!device.connection().equals(old.connection())){
                if(events.size()<480)events.add(record("connection",context,device,null,null,"unknown",null,null,now,wall,Map.of("connection",device.connection())));else omitted++;
            }
            for(var item:device.fields().entrySet()){
                var before=old==null?null:old.fields().get(item.getKey());var current=item.getValue();
                boolean change=before!=null&&(!Objects.equals(current.get("quality"),before.get("quality"))||
                        device.discrete().contains(item.getKey())&&!Objects.equals(current.get("value"),before.get("value")));
                if(change){if(events.size()<480)events.add(record("change",context,device,device.fieldPorts().get(item.getKey()),item.getKey(),
                        (String)current.get("quality"),(String)current.get("receivedAt"),(String)current.get("deviceTime"),now,wall,current));else omitted++;}
            }
            if(snapshot)for(var part:snapshotParts(device)){
                if(events.size()<480)events.add(record("snapshot",context,device,null,null,"unknown",null,null,now,wall,part));else omitted++;
            }
        }
        for(var id:previous.keySet())if(!devices.containsKey(id)){
            if(events.size()<480)events.add(record("connection",context,previous.get(id),null,null,"unknown",null,null,now,wall,Map.of("connection","unavailable")));else omitted++;
        }
        if(omitted>0)events.add(marker("gap",context,now,wall,Map.of("reason","sample_event_limit","omittedEvents",omitted)));
        long bytes=events.stream().mapToLong(r->r.payload().getBytes(java.nio.charset.StandardCharsets.UTF_8).length).sum();
        if(bytes>4L*1024*1024)throw new IllegalArgumentException("Journal sample exceeds byte bound");
        previous=devices;previousContext=context;previousEpoch=epoch;previousWall=wall;previousNano=now;if(snapshot)lastSnapshot=now;
        return List.copyOf(events);
    }
    /** A server may expose hundreds of fields. Split its snapshot without dropping metrics
     * or lifting the per-record disk bound. Parts share run/elapsed/device and carry ordinals. */
    private static List<Map<String,Object>> snapshotParts(Device device){
        var chunks=new ArrayList<Map<String,Map<String,Object>>>();var current=new LinkedHashMap<String,Map<String,Object>>();long bytes=0;
        try{
            for(var item:device.fields().entrySet()){
                long size=JSON.writeValueAsBytes(Map.of(item.getKey(),item.getValue())).length;
                String port=device.fieldPorts().get(item.getKey());if(port!=null)size+=JSON.writeValueAsBytes(Map.of(item.getKey(),port)).length;
                if(size>JournalRecord.MAX_PAYLOAD_BYTES-2048)throw new IllegalArgumentException("Snapshot field exceeds bound");
                if(!current.isEmpty()&&bytes+size>JournalRecord.MAX_PAYLOAD_BYTES-2048){chunks.add(current);current=new LinkedHashMap<>();bytes=0;}
                current.put(item.getKey(),item.getValue());bytes+=size;
            }
        }catch(java.io.IOException failed){throw new IllegalArgumentException("Cannot encode snapshot",failed);}
        if(!current.isEmpty()||chunks.isEmpty())chunks.add(current);var result=new ArrayList<Map<String,Object>>();
        for(int i=0;i<chunks.size();i++){
            var fields=chunks.get(i);var ports=new LinkedHashMap<String,String>();device.fieldPorts().forEach((key,port)->{if(fields.containsKey(key))ports.put(key,port);});
            var payload=new LinkedHashMap<String,Object>();payload.put("adapterId",device.adapter());payload.put("connection",device.connection());payload.put("fields",fields);payload.put("fieldPorts",ports);
            if(chunks.size()>1){payload.put("partIndex",i+1);payload.put("partCount",chunks.size());}result.add(payload);
        }
        return result;
    }
    private JournalRecord record(String kind,AddonHost.ProjectContext context,Device device,String port,String field,String quality,String received,String deviceTime,long now,Instant wall,Map<String,Object> payload){
        try{return new JournalRecord(run,Math.max(0,now-began),wall.toString(),context==null?null:optionalId(context.projectId()),context==null?null:optionalId(context.sceneId()),
                device==null?null:device.id(),port,kind,field,quality,received,deviceTime,"unknown",JSON.writeValueAsString(payload));}
        catch(java.io.IOException failure){throw new IllegalArgumentException("Cannot encode journal event",failure);}
    }
    private static boolean sameScope(AddonHost.ProjectContext a,AddonHost.ProjectContext b){return Objects.equals(a==null?null:a.projectId(),b==null?null:b.projectId())&&Objects.equals(a==null?null:a.sceneId(),b==null?null:b.sceneId());}
    private static Map<String,Device> devices(Map<String,Object> raw,long readElapsedMs){
        if(!(raw.get("devices") instanceof List<?> list)||list.size()>4096)throw new IllegalArgumentException("Invalid device snapshot");
        var result=new LinkedHashMap<String,Device>();int total=0;
        for(var value:list){
            var d=map(value);String id=id(d.get("deviceId")),adapter=id(map(d.get("adapter")).get("id"));
            String connection=Objects.toString(d.get("connection"),"unknown");if(!ENUMS.contains(connection))connection="unknown";
            var ports=new HashMap<String,String>();var semantics=new HashMap<String,String>();var discrete=new HashSet<String>();
            var physicalIds=new HashSet<String>();
            if(d.get("ports") instanceof List<?> descriptors){
                if(descriptors.size()>256)throw new IllegalArgumentException("Too many ports");
                for(var entry:descriptors){var p=map(entry);String pid=id(p.get("id"));if(!physicalIds.add(pid))throw new IllegalArgumentException("Duplicate port");}
                for(var entry:descriptors){var p=map(entry);String pid=id(p.get("id"));var metrics=map(p.get("metrics"));if(metrics.size()>32)throw new IllegalArgumentException("Too many port metrics");
                    metrics.forEach((semantic,field)->{if(field instanceof String key&&FIELD.matcher(key).matches()){
                        ports.merge(key,pid,(a,b)->a.equals(b)?a:"");semantics.put(key,semantic);if(STATES.contains(semantic))discrete.add(key);
                    }});
                }
            }
            var input=map(d.get("fields"));total+=input.size();if(input.size()>1024||total>65536)throw new IllegalArgumentException("Too many telemetry fields");
            var fields=new TreeMap<String,Map<String,Object>>();
            for(var item:input.entrySet()){
                String key=item.getKey();if(!FIELD.matcher(key).matches()||PRIVATE.matcher(key).matches())continue;
                var original=map(item.getValue());String quality=Objects.toString(original.get("quality"),"unknown");
                if(!Set.of("observed","stale","unknown","unsupported").contains(quality))throw new IllegalArgumentException("Invalid field quality");
                Long age=number(original.get("ageMs")),ttl=number(original.get("ttlMs"));Object v=original.get("value");String semantic=semantics.get(key);
                if(age!=null)age=age>Long.MAX_VALUE-readElapsedMs?Long.MAX_VALUE:age+readElapsedMs;
                boolean known=quality.equals("observed")||quality.equals("stale");
                Object safe=v instanceof Boolean?v:v instanceof Number number&&Double.isFinite(number.doubleValue())?v:
                        v instanceof String word&&(ENUMS.contains(word)||Objects.equals(semantic,"backupFor")&&physicalIds.contains(word))?v:null;
                if(!known)safe=null;
                if(known&&safe==null)quality="unknown";
                if(quality.equals("observed")&&(!connection.equals("connected")||age==null||ttl==null||age>ttl))quality="stale";
                var clean=new LinkedHashMap<String,Object>();clean.put("value",safe);clean.put("quality",quality);clean.put("ageMs",age);clean.put("ttlMs",ttl);
                clean.put("receivedAt",time(original.get("receivedAt")));clean.put("deviceTime",time(original.get("deviceTime")));
                clean.put("adapterId",adapter);
                String unit=Objects.toString(original.get("unit"),"");clean.put("unit",Set.of("%","percent","bytes","B","ms","s","Hz","fps","C","°C","W","V","A","Mbps","cards","count").contains(unit)?unit:null);
                clean.put("semantic",STATES.contains(Objects.toString(semantic,""))?semantic:null);
                Object kind=map(original.get("source")).get("sourceKind");clean.put("sourceKind",Set.of("device","simulation","agent").contains(Objects.toString(kind,""))?kind:"unknown");
                fields.put(key,Collections.unmodifiableMap(clean));
                if(key.matches(".*\\.(running|locked|state|status|error)$"))discrete.add(key);
            }
            ports.entrySet().removeIf(e->e.getValue().isEmpty()||!fields.containsKey(e.getKey()));
            if(result.put(id,new Device(id,adapter,connection,Collections.unmodifiableMap(fields),Map.copyOf(ports),Set.copyOf(discrete)))!=null)throw new IllegalArgumentException("Duplicate device");
        }
        return Collections.unmodifiableMap(result);
    }
    @SuppressWarnings("unchecked") private static Map<String,Object> map(Object value){if(!(value instanceof Map<?,?> raw))throw new IllegalArgumentException("Invalid telemetry object");return (Map<String,Object>)raw;}
    private static Long number(Object value){if(value==null)return null;if(!(value instanceof Number n)||n.longValue()<0||n.doubleValue()!=n.longValue())throw new IllegalArgumentException("Invalid telemetry interval");return n.longValue();}
    private static String time(Object value){if(!(value instanceof String text))return null;try{return Instant.parse(text).toString();}catch(RuntimeException invalid){return null;}}
    private static String id(Object value){if(!(value instanceof String text)||!ID.matcher(text).matches()||text.contains("://")||text.contains(".."))throw new IllegalArgumentException("Invalid telemetry ID");return text;}
    private static String optionalId(String value){return value==null?null:id(value);}
}
