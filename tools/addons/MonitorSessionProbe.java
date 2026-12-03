package com.vjstb.ledscheme.addon;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.vjstb.ledscheme.deviceengine.*;
import com.vjstb.ledscheme.deviceengine.spi.DeviceAdapterFactory;
import com.vjstb.ledscheme.devicemonitor.*;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.*;

/** Actual compiled host service directory + Engine + Monitor, with local fixtures only. */
public final class MonitorSessionProbe {
    static void require(boolean value,String reason){if(!value)throw new AssertionError(reason);}
    static <T>T get(CompletionStage<T> stage)throws Exception{return stage.toCompletableFuture().get(3,TimeUnit.SECONDS);}
    static void await(java.util.function.BooleanSupplier check)throws Exception{
        long end=System.nanoTime()+TimeUnit.SECONDS.toNanos(3);while(!check.getAsBoolean()&&System.nanoTime()<end)Thread.sleep(5);
        require(check.getAsBoolean(),"Transition timeout");
    }
    static long threads(){return Thread.getAllStackTraces().keySet().stream().filter(t->t.isAlive()&&
            (t.getName().startsWith("AVE-DeviceEngine-")||t.getName().startsWith("AVE-DeviceMonitor-")||t.getName().startsWith("AVE-AddonServices-"))).count();}
    static DeviceAdapterFactory factory(AtomicInteger connects,AtomicInteger closes) {
        return new DeviceAdapterFactory(){
            public String id(){return "monitor-fixture";}public String sourceKind(){return "simulation";}
            public Set<String> capabilities(){return Set.of("process");}
            public Profile profile(){return new Profile("monitor-fixture","1","fixture",Set.of("Simulation"),Set.of("1"));}
            public Adapter connect(Cancellation cancel){connects.incrementAndGet();return new Adapter(){
                public Sample poll(Cancellation cancel)throws Exception{cancel.check();return new Sample("sim:1","fixture",
                        Map.of("process.running",new Field(true,null,"observed",1000,null,null)),new Identity("Simulation","1"));}
                public void close(){closes.incrementAndGet();}
            };}
        };
    }
    public static void main(String[] args)throws Exception {
        Path root=Path.of(args[0]);Files.createDirectory(root);
        var connects=new AtomicInteger();var closes=new AtomicInteger();long baseline=threads();
        var target=new DeviceRegistry.Target("sim:1","fixture:1","anonymous");var factory=factory(connects,closes);
        var targets=Map.<String,Object>of("targets",List.of(Map.of("id","fixture:1","label","Fixture","deviceId","sim:1","adapterId","monitor-fixture","sourceKind","simulation")));
        try(var directory=new AddonServiceDirectory();var registry=new DeviceRegistry();var client1=directory.client();var client2=directory.client()){
            try(var publication=directory.publish("device-engine",List.of(
                    new AddonService("telemetry",1,Set.of("snapshot"),(op,input)->registry.snapshot(),registry::subscribe),
                    new AddonService("monitoring",1,Set.of("targets"),(op,input)->targets,registry::subscribe,input->{
                        require(input.equals(Map.of("targetId","fixture:1")),"Changed target");return registry.acquire(target,factory);
                    })));
                var first=new MonitorSession(client1,()->{});var second=new MonitorSession(client2,()->{})){
                var a=get(first.refresh());var b=get(second.refresh());
                require(connects.get()==0&&a.snapshot().devices().isEmpty(),"Passive read connected");
                get(first.start(a,a.targets().getFirst()));get(second.start(b,b.targets().getFirst()));
                await(()->connects.get()==1);
                require(((Number)registry.status().get("consumerCount")).intValue()==2,"Not two leases");
                long end=System.nanoTime()+TimeUnit.SECONDS.toNanos(3);
                do{a=get(first.refresh());if(a.snapshot().devices().isEmpty())Thread.sleep(5);}while(a.snapshot().devices().isEmpty()&&System.nanoTime()<end);
                b=get(second.refresh());require(a.snapshot().devices().size()==1&&b.snapshot().devices().size()==1,"Missing cached sample");
                require(a.snapshot().devices().getFirst().fields().get("process.running").value().equals(true),"Wrong process value");
                first.close();get(first.termination());require(closes.get()==0,"First close stopped shared Engine");
                require(((Number)registry.status().get("consumerCount")).intValue()==1,"Wrong remaining lease count");
                publication.close(); // Real host revocation must also revoke the retained Engine resource.
                await(()->closes.get()==1);
                var revoked=get(second.refresh());require(revoked.cacheProblem()!=null,"Revocation hidden");
                require(revoked.snapshot().devices().getFirst().fields().get("process.running").quality()==MonitorSnapshot.Quality.STALE,"Old values falsely current");
                second.close();get(second.termination());
            }
        }
        await(()->threads()==baseline);
        var lateStarted=new CountDownLatch(1);var finishLate=new CountDownLatch(1);var lateReleased=new AtomicInteger();
        try(var directory=new AddonServiceDirectory(50);var client=directory.client();
            var pub=directory.publish("device-engine",List.of(
                    new AddonService("telemetry",1,Set.of("snapshot"),(op,input)->Map.of("schemaVersion",1,"engineEpoch","late","revision",0L,"generatedAt","now","devices",List.of()),r->()->{}),
                    new AddonService("monitoring",1,Set.of("targets"),(op,input)->targets,r->()->{},input->{
                        lateStarted.countDown();
                        // Deliberately model a factory that returns a resource even after interruption.
                        long deadline=System.nanoTime()+TimeUnit.SECONDS.toNanos(2);
                        while(finishLate.getCount()>0&&System.nanoTime()<deadline)try{finishLate.await(20,TimeUnit.MILLISECONDS);}catch(InterruptedException ignored){}
                        return lateReleased::incrementAndGet;
                    })));
            var session=new MonitorSession(client,()->{})){
            var state=get(session.refresh());var pending=session.start(state,state.targets().getFirst());
            require(lateStarted.await(1,TimeUnit.SECONDS),"No pending acquisition");
            try{get(pending);throw new AssertionError("Timeout accepted");}catch(ExecutionException expected){}
            session.close();get(session.termination());finishLate.countDown();await(()->lateReleased.get()==1);
        }finally{finishLate.countDown();}
        await(()->threads()==baseline);
        var result=Map.of("realHostServiceDirectory",true,"realEngineRegistry",true,"separateConsumers",2,
                "collectorConnects",connects.get(),"collectorCloses",closes.get(),"lateAcquisitionReleases",lateReleased.get(),
                "threadsAfter",threads(),"networkStarted",false,"screensControlled",false,"hostChanged",false);
        new ObjectMapper().writerWithDefaultPrettyPrinter().writeValue(root.resolve("verification.json").toFile(),result);
        System.out.println(new ObjectMapper().writeValueAsString(result));
    }
}
