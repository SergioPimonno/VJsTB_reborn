package com.vjstb.ledscheme.serveragent;

import com.vjstb.ledscheme.deviceengine.*;
import com.vjstb.ledscheme.deviceengine.spi.DeviceAdapterFactory.*;
import java.io.*;
import java.nio.file.*;
import java.util.concurrent.atomic.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import static org.junit.jupiter.api.Assertions.*;

class ServerAgentAdapterTest {
    @TempDir Path temp;
    class Fake implements ServerAgentAdapter.Client {
        int reads,closes;boolean fail;Runnable after=()->{};
        public AgentTlsClient.Received read(String id)throws IOException{reads++;if(fail)throw new IOException("source_lost");after.run();try{return new AgentTlsClient.Received(AgentFrameTest.decode(AgentFrameTest.fixture()),1);}catch(Exception failed){throw new IOException(failed);}}
        public void close(){closes++;}
    }
    @Test void metadataAndConstructionArePassiveAndNotHardwareIdentity()throws Exception{
        var opens=new AtomicInteger();var factory=new ServerAgentAdapter("fixture",false,()->{opens.incrementAndGet();return new Fake();});
        assertEquals("device",factory.sourceKind());assertEquals("documented",factory.profile().evidence());assertEquals(0,opens.get());
        try(var session=factory.connect(new Cancellation())){assertEquals(0,opens.get());var sample=session.poll(new Cancellation());assertEquals("provisional",sample.identityQuality());assertEquals("agent:fixture",sample.deviceId());}
        assertEquals(1,opens.get());
    }
    @Test void failedReadClosesThenReconnectsWithoutClaimingHealthy()throws Exception{
        var first=new Fake();first.fail=true;var next=new Fake();var count=new AtomicInteger();var factory=new ServerAgentAdapter("fixture",true,()->count.getAndIncrement()==0?first:next);
        try(var session=factory.connect(new Cancellation())){assertThrows(IOException.class,()->session.poll(new Cancellation()));assertEquals(1,first.closes);assertEquals("fixture",session.poll(new Cancellation()).identityQuality());}
        assertEquals(1,next.closes);assertEquals(2,count.get());
    }
    @Test void cancellationBeforeAndDuringReadReleasesClient()throws Exception{
        var fake=new Fake();var factory=new ServerAgentAdapter("fixture",true,()->fake);var cancelled=new Cancellation();cancelled.cancel();assertThrows(InterruptedException.class,()->factory.connect(cancelled));
        var active=new Cancellation();fake.after=active::cancel;try(var session=factory.connect(active)){assertThrows(InterruptedException.class,()->session.poll(active));assertEquals(1,fake.closes);}
    }
    @Test void twoRegistryConsumersShareCollectorAndLastReleaseCloses()throws Exception{
        var opens=new AtomicInteger();var fake=new Fake();var factory=new ServerAgentAdapter("fixture",true,()->{opens.incrementAndGet();return fake;});
        try(var registry=new DeviceRegistry(2,1,25,1000)){
            var target=new DeviceRegistry.Target("agent:fixture","explicit:fixture","test-profile");var one=registry.acquire(target,factory);var two=registry.acquire(target,factory);
            long until=System.nanoTime()+2_000_000_000L;while(fake.reads==0&&System.nanoTime()<until)Thread.sleep(10);assertTrue(fake.reads>0);assertEquals(1,opens.get());
            one.close();assertEquals(0,fake.closes);two.close();assertEquals(1,fake.closes);
        }
    }
    @Test void endpointPolicyRejectsDnsWildcardAndImplicitTrust(){
        String pin="0".repeat(64);for(String address:new String[]{"localhost","0.0.0.0","239.1.1.1","127.00.0.1","256.1.1.1"})assertThrows(IllegalArgumentException.class,()->new AgentTlsClient.Options(address,1234,pin,1000));
        assertThrows(IllegalArgumentException.class,()->new AgentTlsClient.Options("127.0.0.1",1234,"",1000));assertThrows(IllegalArgumentException.class,()->new AgentTlsClient.Options("127.0.0.1",0,pin,1000));
    }
    @Test void tokenFileIsLazyBoundedAndReturnsMutablePrivateCopy()throws Exception{
        var path=temp.resolve("client.token");var source=AgentTlsClient.tokenFile(path);assertThrows(IOException.class,source::load);Files.writeString(path,"a".repeat(64));
        var token=source.load();assertEquals(64,token.length);token[0]='x';assertEquals('a',source.load()[0]);Files.writeString(path,"a".repeat(100));assertThrows(IOException.class,source::load);
    }
    @Test void silentTlsPeerHitsAbsoluteDeadlineWithoutLoadingTokenAndReleasesTimer()throws Exception{
        try(var server=new java.net.ServerSocket(0,1,java.net.InetAddress.getLoopbackAddress())){
            var accepted=new java.util.concurrent.CompletableFuture<java.net.Socket>();var thread=new Thread(()->{try{accepted.complete(server.accept());}catch(IOException e){accepted.completeExceptionally(e);}},"test-owned-agent-peer");thread.start();
            var tokens=new AtomicInteger();long began=System.nanoTime();
            try{
                assertThrows(IOException.class,()->AgentTlsClient.connect(new AgentTlsClient.Options("127.0.0.1",server.getLocalPort(),"0".repeat(64),300),()->{tokens.incrementAndGet();return "a".repeat(64).toCharArray();}));
                assertTrue(System.nanoTime()-began<2_000_000_000L);assertEquals(0,tokens.get());
            }finally{if(accepted.isDone())accepted.get().close();thread.join(1000);}
            long until=System.nanoTime()+1_000_000_000L;
            while(Thread.getAllStackTraces().keySet().stream().anyMatch(t->t.isAlive()&&t.getName().startsWith("AVE-ServerAgent"))&&System.nanoTime()<until)Thread.sleep(10);
            assertTrue(Thread.getAllStackTraces().keySet().stream().noneMatch(t->t.isAlive()&&t.getName().startsWith("AVE-ServerAgent")));
        }
    }
}
