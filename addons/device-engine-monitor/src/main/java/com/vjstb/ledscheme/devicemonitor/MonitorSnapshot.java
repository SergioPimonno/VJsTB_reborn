package com.vjstb.ledscheme.devicemonitor;

import java.util.*;

/**
 * Typed read-only Engine projection. Connection refers to the telemetry source,
 * not application/render health; port semantics come only from explicit descriptors.
 */
public record MonitorSnapshot(String epoch,long revision,String generatedAt,List<Device> devices) {
    public MonitorSnapshot {devices=List.copyOf(devices);}
    public enum Quality { OBSERVED, STALE, UNKNOWN, UNSUPPORTED }
    public enum Coverage { EMPTY, CURRENT, PARTIAL, STALE }
    public record Field(String id,Object value,String unit,Quality quality,Long ageMs,Long ttlMs,
                        String adapterId,String sourceKind,String reason,String receivedAt,String deviceTime) {
        /** Additional age since this cache snapshot was read; independent of wall-clock changes. */
        public Field aged(long elapsedMs,boolean connected) {
            if(elapsedMs<0)throw new IllegalArgumentException("Negative elapsed age");
            Long age=ageMs==null?null:Long.MAX_VALUE-ageMs<elapsedMs?Long.MAX_VALUE:ageMs+elapsedMs;
            boolean expired=quality==Quality.OBSERVED&&(!connected||age==null||ttlMs==null||age>ttlMs);
            return new Field(id,value,unit,expired?Quality.STALE:quality,age,ttlMs,adapterId,sourceKind,
                    expired?"sample_stale":reason,receivedAt,deviceTime);
        }
        public boolean current(){return quality==Quality.OBSERVED&&value!=null;}
    }
    public record Port(String id,String label,String role,Map<String,String> metrics) {
        public Port {metrics=Map.copyOf(metrics);}
    }
    public record Device(String id,String adapterId,String model,String firmware,String identityQuality,
                         String sourceConnection,Map<String,Field> fields,List<Port> ports) {
        public Device {fields=Collections.unmodifiableMap(new LinkedHashMap<>(fields));ports=List.copyOf(ports);}
        public Field metric(Port port,String semantic) {
            if(!ports.contains(port))throw new IllegalArgumentException("Port belongs to another device");
            String field=port.metrics().get(semantic);
            return field==null?null:fields.get(field);
        }
        /** Coverage of collected fields, deliberately not an equipment-health verdict. */
        public Coverage coverage() {
            if(fields.isEmpty())return Coverage.EMPTY;
            long current=fields.values().stream().filter(Field::current).count();
            if(current==fields.size())return Coverage.CURRENT;
            if(current>0)return Coverage.PARTIAL;
            return fields.values().stream().anyMatch(f->f.quality()==Quality.STALE)?Coverage.STALE:Coverage.EMPTY;
        }
        public Device aged(long elapsedMs) {
            var aged=new LinkedHashMap<String,Field>();fields.forEach((id,field)->aged.put(id,field.aged(elapsedMs,sourceConnection.equals("connected"))));
            return new Device(id,adapterId,model,firmware,identityQuality,sourceConnection,aged,ports);
        }
    }
    public MonitorSnapshot aged(long elapsedMs) {
        if(elapsedMs<0)throw new IllegalArgumentException("Negative elapsed age");
        return new MonitorSnapshot(epoch,revision,generatedAt,devices.stream().map(d->d.aged(elapsedMs)).toList());
    }
    /** Strict schema boundary: malformed or ambiguous snapshots are errors, never a healthy empty list. */
    public static MonitorSnapshot read(Map<String,Object> raw) {
        Objects.requireNonNull(raw);
        if(number(raw.get("schemaVersion"),"schemaVersion")!=1)throw invalid("Unsupported Engine schema");
        String epoch=text(raw.get("engineEpoch"),256,false);
        long revision=number(raw.get("revision"),"revision");
        var devices=new ArrayList<Device>();var seen=new HashSet<String>();
        for(var item:list(raw.get("devices"),4096)) {
            var d=map(item);String id=text(d.get("deviceId"),256,false);if(!seen.add(id))throw invalid("Duplicate device ID");
            String adapter=text(map(d.get("adapter")).get("id"),128,false);
            String connection=text(d.get("connection"),64,false);
            var fields=new LinkedHashMap<String,Field>();var input=map(d.get("fields"));
            if(input.size()>1024)throw invalid("Too many fields");
            for(var entry:input.entrySet()) {
                String key=text(entry.getKey(),128,false);var f=map(entry.getValue());var source=map(f.get("source"));
                Quality quality=switch(text(f.get("quality"),32,false)) {
                    case "observed" -> Quality.OBSERVED;case "stale" -> Quality.STALE;
                    case "unknown" -> Quality.UNKNOWN;case "unsupported" -> Quality.UNSUPPORTED;
                    default -> throw invalid("Unknown field quality");
                };
                Object value=scalar(f.get("value"));String reason=text(f.get("reasonCode"),128,true);
                boolean known=quality==Quality.OBSERVED||quality==Quality.STALE;
                if(known&&value==null||!known&&(value!=null||reason==null))throw invalid("Field quality/value mismatch");
                Long age=optionalNumber(f.get("ageMs"),"ageMs"),ttl=optionalNumber(f.get("ttlMs"),"ttlMs");
                if(known&&(age==null||ttl==null))throw invalid("Known field requires age and TTL");
                var field=new Field(key,value,text(f.get("unit"),128,true),quality,age,ttl,
                        text(source.get("adapterId"),128,false),text(source.get("sourceKind"),64,false),
                        reason,text(f.get("receivedAt"),128,true),text(f.get("deviceTime"),128,true));
                fields.put(key,field.aged(0,connection.equals("connected")));
            }
            var ports=new ArrayList<Port>();var portIds=new HashSet<String>();
            for(var port:list(d.containsKey("ports")?d.get("ports"):List.of(),256)) {
                var p=map(port);String portId=text(p.get("id"),128,false);if(!portIds.add(portId))throw invalid("Duplicate physical port");
                var metrics=new LinkedHashMap<String,String>();var entries=map(p.get("metrics"));
                if(entries.size()>32)throw invalid("Too many port metrics");
                for(var entry:entries.entrySet()) {
                    String semantic=text(entry.getKey(),128,false),field=text(entry.getValue(),128,false);
                    if(!fields.containsKey(field))throw invalid("Port refers to absent field");metrics.put(semantic,field);
                }
                ports.add(new Port(portId,text(p.get("label"),128,false),text(p.get("role"),64,false),metrics));
            }
            devices.add(new Device(id,adapter,text(d.get("model"),128,true),text(d.get("firmware"),128,true),
                    text(d.get("identityQuality"),64,false),connection,fields,ports));
        }
        return new MonitorSnapshot(epoch,revision,text(raw.get("generatedAt"),128,false),devices);
    }
    private static IllegalArgumentException invalid(String reason){return new IllegalArgumentException(reason);}
    private static Map<?,?> map(Object value){if(!(value instanceof Map<?,?> map))throw invalid("Expected object");return map;}
    private static List<?> list(Object value,int max){if(!(value instanceof List<?> list)||list.size()>max)throw invalid("Expected bounded array");return list;}
    private static String text(Object value,int max,boolean nullable) {
        if(value==null&&nullable)return null;
        if(!(value instanceof String text)||text.isBlank()||text.length()>max)throw invalid("Invalid text value");
        return text;
    }
    private static long number(Object value,String key) {
        if(!(value instanceof Byte||value instanceof Short||value instanceof Integer||value instanceof Long)||((Number)value).longValue()<0)
            throw invalid("Invalid "+key);
        return ((Number)value).longValue();
    }
    private static Long optionalNumber(Object value,String key){return value==null?null:number(value,key);}
    private static Object scalar(Object value) {
        if(value==null||value instanceof Boolean||value instanceof Byte||value instanceof Short||value instanceof Integer||value instanceof Long)return value;
        if(value instanceof String text&&text.length()<=16384)return text;
        if(value instanceof Double number&&Double.isFinite(number)||value instanceof Float decimal&&Float.isFinite(decimal))return value;
        if(value instanceof java.math.BigInteger n&&n.bitLength()<=256)return n;
        if(value instanceof java.math.BigDecimal n&&n.precision()<=128&&Math.abs((long)n.scale())<=1024)return n;
        throw invalid("Invalid scalar field");
    }
}
