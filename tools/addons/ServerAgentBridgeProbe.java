package com.vjstb.ledscheme.serveragent;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.vjstb.ledscheme.addon.AddonHost;
import com.vjstb.ledscheme.blackbox.JournalProjection;
import com.vjstb.ledscheme.deviceengine.DeviceRegistry;
import java.nio.file.*;
import java.time.*;
import java.util.*;
import java.util.concurrent.atomic.*;

/** Native Schannel → actual Java TLS client → shared Engine → Black Box, local fixture only. */
public final class ServerAgentBridgeProbe {
    static void require(boolean value,String reason){if(!value)throw new AssertionError(reason);}
    static void until(java.util.function.BooleanSupplier ready)throws Exception{long end=System.nanoTime()+8_000_000_000L;do{if(ready.getAsBoolean())return;Thread.sleep(10);}while(System.nanoTime()<end);throw new AssertionError("Transition timeout");}
    @SuppressWarnings("unchecked") static Map<String,Object> device(Map<String,Object> snapshot){var list=(List<Map<String,Object>>)snapshot.get("devices");return list.isEmpty()?Map.of():list.getFirst();}
    public static void main(String[] args)throws Exception{
        int port=Integer.parseInt(args[0]);Path identity=Path.of(args[1]),out=Path.of(args[2]);Files.createDirectory(out);String id=args[3];
        String pin=Files.readString(identity.resolve("certificate.sha256")).trim();var options=new AgentTlsClient.Options("127.0.0.1",port,pin,1800);
        var source=AgentTlsClient.tokenFile(identity.resolve("client.token"));
        var tokens=new AtomicInteger();
        try(var ignored=AgentTlsClient.connect(new AgentTlsClient.Options("127.0.0.1",port,"0".repeat(64),1000),()->{tokens.incrementAndGet();return source.load();})){throw new AssertionError("Wrong pin accepted");}
        catch(java.io.IOException expected){require(tokens.get()==0,"Token loaded before certificate verification");}
        try(var ignored=AgentTlsClient.connect(options,()->"0".repeat(64).toCharArray())){throw new AssertionError("Wrong token accepted");}catch(java.io.IOException expected){}
        AgentFrame frame;
        try(var client=AgentTlsClient.connect(options,source)){
            frame=client.read(id).frame();Thread.sleep(300);var cached=client.read(id).frame();
            require(cached.elapsedMs()>frame.elapsedMs(),"Source clock not advancing");require(cached.agentId().equals(id),"Agent identity mismatch");
            require(frame.fields().get("system.ram.totalBytes").quality().equals("observed"),"Native memory missing");
        }
        var opens=new AtomicInteger();var closes=new AtomicInteger();var connector=ServerAgentAdapter.tls(options,source);
        var adapter=new ServerAgentAdapter(id,false,()->{opens.incrementAndGet();var client=connector.open();return new ServerAgentAdapter.Client(){
            public AgentTlsClient.Received read(String agent)throws java.io.IOException{return client.read(agent);}public void close(){closes.incrementAndGet();client.close();}};});
        int fieldsCount;int journalRecords;
        try(var registry=new DeviceRegistry(2,1,500,2000)){
            var target=new DeviceRegistry.Target("agent:"+id,"fixture-loopback-agent","fixture-credential-profile");
            var first=registry.acquire(target,adapter);var second=registry.acquire(target,adapter);
            until(()->"connected".equals(device(registry.snapshot()).get("connection")));
            require(opens.get()==1,"Duplicate connection for two consumers");var snapshot=registry.snapshot();
            fieldsCount=((Map<?,?>)device(snapshot).get("fields")).size();require(fieldsCount>0,"Engine has no native fields");
            var journal=new JournalProjection(System.nanoTime(),1000);
            var rows=journal.sample(snapshot,new AddonHost.ProjectContext("probe-project",null,"probe-scene",null),System.nanoTime(),Instant.now());
            journalRecords=rows.size();require(rows.stream().anyMatch(r->r.kind().equals("snapshot")),"No journal snapshot");
            require(rows.stream().noneMatch(r->r.payload().contains("client.token")||r.payload().contains(pin)),"Credential metadata leaked to journal");
            first.close();require(closes.get()==0,"First consumer closed shared transport");second.close();require(closes.get()==1,"Last consumer left transport open");
        }
        until(()->Thread.getAllStackTraces().keySet().stream().noneMatch(t->t.isAlive()&&(t.getName().startsWith("AVE-ServerAgent")||t.getName().startsWith("AVE-DeviceEngine"))));
        var report=Map.of("nativeFields",fieldsCount,"journalRecords",journalRecords,"pinBeforeToken",true,"wrongTokenRejected",true,"sharedConnection",true,"lastReleaseCloses",true,"workersAfter",0,"hardwareRequests",0);
        var json=new ObjectMapper();json.writerWithDefaultPrettyPrinter().writeValue(out.resolve("verification.json").toFile(),report);System.out.println(json.writeValueAsString(report));
    }
}
