package com.vjstb.ledscheme.blackbox;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.vjstb.ledscheme.addon.AddonHost;
import java.nio.file.*;
import java.time.*;
import java.lang.management.ManagementFactory;
import java.util.*;

/** Real SQLite endurance exercise with 50 simulated devices; no sockets or windows. */
public final class JournalLoadProbe {
    public static void main(String[] args)throws Exception {
        Path root=Path.of(args[0]);Files.createDirectory(root);
        var context=new AddonHost.ProjectContext("load-project",null,"load-scene",null);
        var policy=new JournalStore.Policy(256*1024,1024*1024,120);
        var projection=new JournalProjection(0,10_000);long began=System.nanoTime(),written=0,maxDisk=0,maxHeap=0,samples=0;
        var cpu=ManagementFactory.getThreadMXBean();long cpuStart=cpu.getCurrentThreadCpuTime();
        var times=new ArrayList<Long>();Instant wall=Instant.parse("2026-12-04T00:00:00Z");
        try(var store=new JournalStore(root.resolve("journal"),policy)){
            // 600 wall-clock samples at 100ms: five times the normal recorder cadence.
            // Synthetic clock advances 2s/sample to exercise snapshots/retention over 20 minutes.
            for(int step=0;step<600;step++){
                long tick=System.nanoTime();var devices=new ArrayList<Map<String,Object>>();
                for(int d=0;d<50;d++){
                    var fields=new LinkedHashMap<String,Object>();
                    for(int f=0;f<64;f++)fields.put("metric."+f,Map.of("value",(step+d+f)%100,"quality","observed","ageMs",0,"ttlMs",3000,"source",Map.of("sourceKind","simulation")));
                    fields.put("link",Map.of("value",step%10<5?"up":"down","quality","observed","ageMs",0,"ttlMs",3000,"source",Map.of("sourceKind","simulation")));
                    devices.add(Map.of("deviceId","fixture:"+d,"adapter",Map.of("id","fixture-adapter"),"connection","connected","fields",fields,
                            "ports",List.of(Map.of("id","p1","metrics",Map.of("link","link")))));
                }
                var records=projection.sample(Map.of("schemaVersion",1,"engineEpoch","load","devices",devices),context,step*2_000_000_000L,wall.plusSeconds(step*2L));
                var batch=new ArrayList<JournalRecord>();long bytes=0;
                for(var r:records){long size=r.payload().getBytes(java.nio.charset.StandardCharsets.UTF_8).length+2048;
                    if(!batch.isEmpty()&&bytes+size>policy.segmentBytes()/2){written+=store.append(batch).size();batch.clear();bytes=0;}
                    batch.add(r);bytes+=size;
                }
                if(!batch.isEmpty())written+=store.append(batch).size();
                maxDisk=Math.max(maxDisk,store.bytes());if(maxDisk>policy.diskBytes())throw new AssertionError("Disk limit exceeded");
                var history=store.query(JournalStore.Filter.all(),Long.MAX_VALUE,100);
                for(int i=1;i<history.size();i++)if(history.get(i-1).sequence()<=history.get(i).sequence())throw new AssertionError("Sequence order");
                maxHeap=Math.max(maxHeap,Runtime.getRuntime().totalMemory()-Runtime.getRuntime().freeMemory());times.add(System.nanoTime()-tick);samples++;
                long sleep=100_000_000L-(System.nanoTime()-tick);if(sleep>0)Thread.sleep(Duration.ofNanos(sleep));
            }
        }
        times.sort(Long::compare);long duration=System.nanoTime()-began,cpuNanos=cpu.getCurrentThreadCpuTime()-cpuStart;
        try(var reopened=new JournalStore(root.resolve("journal"),policy)){
            var last=reopened.query(JournalStore.Filter.all(),Long.MAX_VALUE,1);if(last.isEmpty()||last.getFirst().sequence()!=written)throw new AssertionError("Reopen sequence");
        }
        try(var paths=Files.list(root.resolve("journal"))){for(var p:paths.filter(p->p.toString().endsWith(".sqlite")).toList()){var moved=p.resolveSibling(p.getFileName()+".released");Files.move(p,moved);Files.move(moved,p);}}
        var report=new LinkedHashMap<String,Object>();report.put("devices",50);report.put("fieldsPerDevice",65);report.put("wallSeconds",duration/1e9);report.put("syntheticMinutes",20);
        report.put("samples",samples);report.put("recordsWritten",written);report.put("maxDiskBytes",maxDisk);report.put("diskLimitBytes",policy.diskBytes());report.put("peakObservedHeapBytes",maxHeap);
        report.put("workerCpuPercent",100d*cpuNanos/duration);report.put("p95SampleMs",times.get(times.size()*95/100)/1e6);report.put("maxSampleMs",times.getLast()/1e6);report.put("reopenedAndReleased",true);
        var json=new ObjectMapper();json.writerWithDefaultPrettyPrinter().writeValue(root.resolve("verification.json").toFile(),report);System.out.println(json.writeValueAsString(report));
    }
}
