package com.vjstb.ledscheme.devicedisguiseadapter;

import com.vjstb.ledscheme.deviceengine.*;
import com.vjstb.ledscheme.deviceengine.spi.DeviceAdapterFactory.*;
import com.vjstb.ledscheme.devicedisguise.DisguiseLiveClient;
import com.vjstb.ledscheme.devicedisguise.DisguiseLiveState.*;
import org.junit.jupiter.api.Test;
import java.io.IOException;
import java.math.BigDecimal;
import java.time.Clock;
import java.util.*;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.BooleanSupplier;
import static org.junit.jupiter.api.Assertions.*;

class DisguiseAdapterFactoryTest {
    private static DisguiseAdapterFactory.Configuration config(boolean simulation) {
        return new DisguiseAdapterFactory.Configuration("disguise:explicit",Set.of(Preset.FPS,Preset.CPU),5000,simulation);
    }
    private static Reading reading(String value,Quality quality,String reason) {
        return new Reading(value==null?null:new BigDecimal(value),quality,reason,new BigDecimal("12.25"),new BigDecimal("13.5"),1);
    }
    private static final class Fake implements DisguiseAdapterFactory.Client {
        final AtomicInteger reads=new AtomicInteger(),closes=new AtomicInteger();
        volatile DisguiseLiveClient.View view=new DisguiseLiveClient.View(true,null,Map.of(
                Preset.FPS,reading("0",Quality.OBSERVED,null),Preset.CPU,reading(null,Quality.UNKNOWN,"value_unavailable")));
        volatile Runnable afterRead=()->{};
        public DisguiseLiveClient.View view(){reads.incrementAndGet();var result=view;afterRead.run();return result;}
        public void close(){closes.incrementAndGet();}
    }
    private static DisguiseAdapterFactory factory(Fake fake){return new DisguiseAdapterFactory(config(true),presets->fake);}

    @Test void metadataDoesNotOpenAndDoesNotInventIdentityOrFirmware() {
        var opens=new AtomicInteger();var factory=new DisguiseAdapterFactory(config(false),presets->{opens.incrementAndGet();return new Fake();});
        assertEquals("device",factory.sourceKind());assertEquals("documented",factory.profile().evidence());
        assertTrue(factory.profile().models().isEmpty());assertTrue(factory.profile().firmwareVersions().isEmpty());
        assertEquals(Set.of("telemetry.local.fps","telemetry.local.cpu"),factory.capabilities());assertEquals(0,opens.get());
    }
    @Test void preservesZeroUnknownAndRelativeTimestampsWithoutInventingUtcOrUnits() throws Exception {
        var fake=new Fake();
        try(var adapter=factory(fake).connect(new Cancellation())) {
            var sample=adapter.poll(new Cancellation());assertEquals("disguise:explicit",sample.deviceId());assertEquals("fixture",sample.identityQuality());
            assertNull(sample.identity().model());assertNull(sample.identity().firmware());assertTrue(adapter.ports().isEmpty());
            var fps=sample.fields().get("local.fps");assertEquals(BigDecimal.ZERO,fps.value());assertEquals("FPS",fps.unit());
            var cpu=sample.fields().get("local.cpu");assertNull(cpu.value());assertEquals("unknown",cpu.quality());assertEquals("value_unavailable",cpu.reasonCode());
            assertEquals(new BigDecimal("12.25"),sample.fields().get("local.fps.changeSeconds").value());
            assertEquals(new BigDecimal("13.5"),sample.fields().get("local.fps.messageSeconds").value());
            assertTrue(sample.fields().values().stream().allMatch(f->f.deviceTime()==null));
        }
        assertEquals(1,fake.closes.get());
    }
    @Test void missingReadingIsUnknownAndDoesNotLeakAnUnselectedPreset() throws Exception {
        var fake=new Fake();fake.view=new DisguiseLiveClient.View(true,null,Map.of(Preset.GPU,reading("1",Quality.OBSERVED,null)));
        try(var adapter=factory(fake).connect(new Cancellation())) {
            var fields=adapter.poll(new Cancellation()).fields();assertEquals(6,fields.size());assertFalse(fields.containsKey("local.gpu"));
            assertEquals("awaiting_initial_value",fields.get("local.fps").reasonCode());assertNull(fields.get("local.fps.changeSeconds").value());
        }
    }
    @Test void realEndpointUsesExplicitProvisionalBinding() throws Exception {
        var fake=new Fake();
        try(var adapter=new DisguiseAdapterFactory(config(false),presets->fake).connect(new Cancellation())) {
            var sample=adapter.poll(new Cancellation());assertEquals("provisional",sample.identityQuality());assertNull(sample.identity().firmware());
        }
    }
    @Test void disconnectErrorAndOldGenerationRejectTheEntireSample() throws Exception {
        for(var view:List.of(new DisguiseLiveClient.View(false,null,Map.of()),new DisguiseLiveClient.View(true,"pong_timeout",Map.of()),
                new DisguiseLiveClient.View(true,null,Map.of(Preset.FPS,reading("10",Quality.STALE,"disconnected"))))) {
            var fake=new Fake();fake.view=view;
            try(var adapter=factory(fake).connect(new Cancellation())){assertThrows(IOException.class,()->adapter.poll(new Cancellation()));}
        }
    }
    @Test void valuesThatDoNotChangeAreNotGivenNewSourceTimestamps() throws Exception {
        var fake=new Fake();
        try(var adapter=factory(fake).connect(new Cancellation())) {
            var first=adapter.poll(new Cancellation());for(int i=0;i<50;i++)assertEquals(first,adapter.poll(new Cancellation()));
        }
    }
    @Test void cancellingBeforeConnectDoesNotOpenAndCancellingAfterOpenClosesOnce() {
        var cancelled=new Cancellation();cancelled.cancel();var opens=new AtomicInteger();var fake=new Fake();
        var factory=new DisguiseAdapterFactory(config(true),presets->{opens.incrementAndGet();return fake;});
        assertThrows(InterruptedException.class,()->factory.connect(cancelled));assertEquals(0,opens.get());
        var cancellation=new Cancellation();var raced=new DisguiseAdapterFactory(config(true),presets->{cancellation.cancel();return fake;});
        assertThrows(InterruptedException.class,()->raced.connect(cancellation));assertEquals(1,fake.closes.get());
    }
    @Test void closeAndCancelledPollDoNotReadCacheAndCancellationAfterViewDiscardsIt() throws Exception {
        var fake=new Fake();var adapter=factory(fake).connect(new Cancellation());var cancelled=new Cancellation();cancelled.cancel();
        assertThrows(InterruptedException.class,()->adapter.poll(cancelled));assertEquals(0,fake.reads.get());
        var midRead=new Cancellation();fake.afterRead=midRead::cancel;assertThrows(InterruptedException.class,()->adapter.poll(midRead));
        adapter.close();adapter.close();assertEquals(1,fake.closes.get());assertThrows(IOException.class,()->adapter.poll(new Cancellation()));assertEquals(1,fake.reads.get());
    }
    @Test void rejectsEmptyBindingPresetAndUnboundedTtl() {
        assertThrows(IllegalArgumentException.class,()->new DisguiseAdapterFactory.Configuration(" ",Set.of(Preset.FPS),5000,true));
        assertThrows(IllegalArgumentException.class,()->new DisguiseAdapterFactory.Configuration("x\n",Set.of(Preset.FPS),5000,true));
        assertThrows(IllegalArgumentException.class,()->new DisguiseAdapterFactory.Configuration("x",Set.of(),5000,true));
        for(long ttl:List.of(0L,999L,60001L))assertThrows(IllegalArgumentException.class,()->new DisguiseAdapterFactory.Configuration("x",Set.of(Preset.FPS),ttl,true));
    }
    @Test void cachedEngineReadsDoNotPollAndPreserveUnknownSourceIdentity() throws Exception {
        var fake=new Fake();
        try(var engine=new EngineRuntime(Clock.systemUTC(),System::nanoTime,60000,2000)) {
            engine.start(factory(fake));await(()->!((List<?>)engine.snapshot().get("devices")).isEmpty());
            var device=device(engine);assertNull(device.get("model"));assertNull(device.get("firmware"));
            var fps=field(engine,"local.fps");assertEquals("simulation",((Map<?,?>)fps.get("source")).get("sourceKind"));
            assertNull(((Map<?,?>)fps.get("source")).get("firmware"));assertNull(fps.get("deviceTime"));
            for(int i=0;i<50;i++)engine.snapshot();assertEquals(1,fake.reads.get());
        }
        assertEquals(1,fake.closes.get());
    }
    @Test void failedConnectionKeepsLastObservedValueStaleInEngine() throws Exception {
        var fake=new Fake();
        try(var engine=new EngineRuntime(Clock.systemUTC(),System::nanoTime,20,2000)) {
            engine.start(factory(fake));await(()->!((List<?>)engine.snapshot().get("devices")).isEmpty());
            fake.view=new DisguiseLiveClient.View(false,"pong_timeout",Map.of());await(()->"stale".equals(field(engine,"local.fps").get("quality")));
            assertEquals(BigDecimal.ZERO,field(engine,"local.fps").get("value"));assertEquals(new BigDecimal("13.5"),field(engine,"local.fps.messageSeconds").get("value"));
        }
    }
    @Test void registryConsumersShareOneConnectionAndLastReleaseClosesIt() throws Exception {
        var fake=new Fake();var opens=new AtomicInteger();var factory=new DisguiseAdapterFactory(config(true),presets->{opens.incrementAndGet();return fake;});
        try(var registry=new DeviceRegistry(2,1,60000,2000)) {
            var target=new DeviceRegistry.Target("disguise:explicit","explicit-loopback-binding","none");
            var first=registry.acquire(target,factory);var second=registry.acquire(target,factory);
            await(()->!((List<?>)registry.snapshot().get("devices")).isEmpty());assertEquals(1,opens.get());
            first.close();assertEquals(0,fake.closes.get());assertFalse(((List<?>)registry.snapshot().get("devices")).isEmpty());
            second.close();assertEquals(1,fake.closes.get());assertTrue(((List<?>)registry.snapshot().get("devices")).isEmpty());
        }
    }
    private static Map<?,?> device(EngineRuntime engine){return (Map<?,?>)((List<?>)engine.snapshot().get("devices")).getFirst();}
    private static Map<?,?> field(EngineRuntime engine,String id){return (Map<?,?>)((Map<?,?>)device(engine).get("fields")).get(id);}
    private static void await(BooleanSupplier condition)throws Exception {
        long end=System.nanoTime()+TimeUnit.SECONDS.toNanos(3);while(!condition.getAsBoolean()&&System.nanoTime()<end)Thread.sleep(5);assertTrue(condition.getAsBoolean(),"bounded Engine completion");
    }
}
