package com.vjstb.ledscheme.devicedisguise;

import com.vjstb.ledscheme.deviceengine.DeviceRegistry;
import com.vjstb.ledscheme.devicedisguiseadapter.DisguiseAdapterFactory;
import com.vjstb.ledscheme.devicemanager.ManagerData;
import java.math.BigDecimal;
import java.util.*;
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;
import static com.vjstb.ledscheme.devicedisguise.DisguiseLiveState.*;

/** Packaged bridge → shared Engine → Manager projection, real loopback socket. */
public final class DisguiseAdapterProbe {
    public static void main(String[] args)throws Exception {
        for(var type:List.of(DisguiseLiveClient.class,DisguiseAdapterFactory.class,DeviceRegistry.class,ManagerData.class))
            if(!type.getProtectionDomain().getCodeSource().getLocation().getPath().endsWith(".jar"))throw new AssertionError("Not packaged: "+type);
        try(var server=new LoopbackWebSocket();var registry=new DeviceRegistry(2,1,25,2000)) {
            server.start();var config=new DisguiseAdapterFactory.Configuration("disguise:probe",Set.of(Preset.FPS),5000,true);
            var factory=new DisguiseAdapterFactory(config,DisguiseAdapterFactory.websocket(server.endpoint(),new DisguiseLiveClient.Policy(1000,1000,100,500,500)));
            var target=new DeviceRegistry.Target("disguise:probe","ws-loopback:"+server.endpoint().getPort(),"none");
            var first=registry.acquire(target,factory);var second=registry.acquire(target,factory);
            await(()->!ManagerData.devices(registry.snapshot()).isEmpty()&&"observed".equals(field(registry,"local.fps").get("quality")));
            if(!BigDecimal.ZERO.equals(field(registry,"local.fps").get("value")))throw new AssertionError("Initial zero lost");
            var device=ManagerData.devices(registry.snapshot()).getFirst();if(!device.ports().isEmpty())throw new AssertionError("Invented ports");
            if(field(registry,"local.fps").get("deviceTime")!=null)throw new AssertionError("Invented device wall time");
            for(int i=0;i<50;i++)ManagerData.metrics(ManagerData.devices(registry.snapshot()).getFirst());
            if(server.commands.size()!=1)throw new AssertionError("Shared collector/cache opened another subscription");
            server.text("{\"valuesChanged\":[{\"id\":1,\"value\":59.94,\"changeTimestamp\":2,\"messageTimestamp\":3}]}",true);
            await(()->new BigDecimal("59.94").equals(field(registry,"local.fps").get("value")));
            if(!new BigDecimal("3").equals(field(registry,"local.fps.messageSeconds").get("value")))throw new AssertionError("Source timestamp lost");
            first.close();if(server.closes.get()!=0||ManagerData.devices(registry.snapshot()).isEmpty())throw new AssertionError("First lease closed shared collector");
            await(()->server.pings.get()>=2);
            second.close();await(()->server.closes.get()==1);
            if(server.commands.size()!=2||!server.commands.getLast().contains("\"unsubscribe\""))throw new AssertionError("Final release did not unsubscribe");
            if(!ManagerData.devices(registry.snapshot()).isEmpty())throw new AssertionError("Released device remains");
        }
        await(()->Thread.getAllStackTraces().keySet().stream().filter(Thread::isAlive).noneMatch(t->t.getName().startsWith("AVE-Disguise-live-")||t.getName().startsWith("AVE-DeviceEngine-")||t.getName().matches("HttpClient-.*-SelectorManager")));
        System.out.println("{\"packagedBridgePassed\":true,\"sharedCollectors\":1,\"consumerLeases\":2,\"fragmentedZero\":true,\"updatedValue\":59.94,\"relativeTimestamps\":true,\"managerProjection\":true,\"cacheReadsWithoutMessages\":50,\"lastReleaseUnsubscribed\":true,\"remainingClientEngineThreads\":0,\"hardwareRequests\":0}");
    }
    private static Map<?,?> field(DeviceRegistry registry,String name){return (Map<?,?>)ManagerData.devices(registry.snapshot()).getFirst().fields().get(name);}
    private static void await(BooleanSupplier condition)throws Exception {
        long end=System.nanoTime()+TimeUnit.SECONDS.toNanos(3);while(!condition.getAsBoolean()&&System.nanoTime()<end)Thread.sleep(5);
        if(!condition.getAsBoolean())throw new AssertionError("Probe condition timed out");
    }
}
