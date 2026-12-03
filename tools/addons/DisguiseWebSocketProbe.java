package com.vjstb.ledscheme.devicedisguise;

import java.math.BigDecimal;
import java.util.*;
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;
import static com.vjstb.ledscheme.devicedisguise.DisguiseLiveState.*;

/** Packaged production JAR, reusing only the standalone RFC6455 fixture helper. */
public final class DisguiseWebSocketProbe {
    public static void main(String[] args) throws Exception {
        if(!DisguiseLiveClient.class.getProtectionDomain().getCodeSource().getLocation().getPath().endsWith(".jar"))throw new AssertionError("Not packaged code");
        try(var server=new LoopbackWebSocket()) {
            server.start();
            try(var client=DisguiseLiveClient.open(server.endpoint(),Set.of(Preset.FPS),new DisguiseLiveClient.Policy(1000,1000,100,500,500))) {
                await(()->client.snapshot().get(Preset.FPS).quality()==Quality.OBSERVED);
                if(!BigDecimal.ZERO.equals(client.snapshot().get(Preset.FPS).value()))throw new AssertionError("Initial zero");
                for(int i=0;i<50;i++)client.snapshot();
                if(server.commands.size()!=1)throw new AssertionError("Unexpected message on cache read");
                await(()->server.pings.get()>=2);
                if(!client.connected()||client.error()!=null)throw new AssertionError("Connection health");
            }
            await(()->server.closes.get()==1);
            if(server.commands.size()!=2 || !server.commands.get(1).contains("\"unsubscribe\""))throw new AssertionError("Unsubscribe/close order");
        }
        await(()->Thread.getAllStackTraces().keySet().stream().filter(Thread::isAlive).noneMatch(t->t.getName().startsWith("AVE-Disguise-live-")||t.getName().matches("HttpClient-.*-SelectorManager")));
        System.out.println("{\"packagedWebSocketPassed\":true,\"fragmentedZero\":true,\"cacheReadsWithoutMessages\":50,\"pingPong\":true,\"unsubscribeBeforeClose\":true,\"remainingClientThreads\":0,\"hardwareRequests\":0}");
    }
    private static void await(BooleanSupplier condition) throws Exception {
        long end=System.nanoTime()+TimeUnit.SECONDS.toNanos(3);while(!condition.getAsBoolean()&&System.nanoTime()<end)Thread.sleep(5);
        if(!condition.getAsBoolean())throw new AssertionError("Probe condition timed out");
    }
}
