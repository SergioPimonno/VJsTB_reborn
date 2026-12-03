package com.vjstb.ledscheme.devicedisguise;

import org.junit.jupiter.api.*;
import java.io.IOException;
import java.math.BigDecimal;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.BooleanSupplier;
import static com.vjstb.ledscheme.devicedisguise.DisguiseLiveState.*;
import static org.junit.jupiter.api.Assertions.*;

/** Real JDK WebSocket against an in-process RFC6455 peer. No equipment network. */
class DisguiseLiveClientTest {
    private LoopbackWebSocket server;
    private static final DisguiseLiveClient.Policy POLICY=new DisguiseLiveClient.Policy(1000,600,100,200,500);
    @BeforeEach void fixture() throws Exception {server=new LoopbackWebSocket();}
    @AfterEach void cleanup() throws Exception {server.close();await(()->ownedThreads()==0);}
    private DisguiseLiveClient open() throws Exception {server.start();return DisguiseLiveClient.open(server.endpoint(),Set.of(Preset.FPS),POLICY);}
    @Test void fragmentedInitialValueAndHeartbeatWorkWithoutPollingOnCacheReads() throws Exception {
        try(var client=open()) {
            await(()->client.snapshot().get(Preset.FPS).quality()==Quality.OBSERVED);
            assertEquals(BigDecimal.ZERO,client.snapshot().get(Preset.FPS).value());assertNull(client.error());
            assertTrue(server.request.startsWith("GET /api/session/liveupdate HTTP/1.1\r\n"));
            assertFalse(server.request.toLowerCase(Locale.ROOT).contains("authorization:"));assertFalse(server.request.toLowerCase(Locale.ROOT).contains("cookie:"));
            for(int i=0;i<50;i++)client.snapshot();assertEquals(1,server.commands.size());
            await(()->server.pings.get()>=2);assertTrue(client.connected());
        }
        await(()->server.commands.stream().anyMatch(c->c.contains("\"unsubscribe\"")));
        assertEquals(2,server.commands.size());
    }
    @Test void missingSubscriptionAckTimesOutDespiteSuccessfulPongs() throws Exception {
        server.acknowledgements=false;
        try(var client=open()) {await(()->client.error()!=null);assertEquals("live_ack_timeout",client.error());assertFalse(client.connected());}
    }
    @Test void missingPongInvalidatesTheLastObservedValue() throws Exception {
        server.pongs=false;
        try(var client=open()) {
            await(()->client.snapshot().get(Preset.FPS).quality()==Quality.OBSERVED);await(()->client.error()!=null);
            assertEquals("live_pong_timeout",client.error());assertEquals(Quality.STALE,client.snapshot().get(Preset.FPS).quality());
        }
    }
    @Test void oversizedAndBinaryMessagesAbortTheConnection() throws Exception {
        try(var client=open()) {
            await(()->client.snapshot().get(Preset.FPS).quality()==Quality.OBSERVED);
            server.text("x".repeat(MAX_BYTES+1),true);await(()->client.error()!=null);assertEquals("live_body_size",client.error());
        }
    }
    @Test void binaryInputIsRejectedWithoutDecodingItAsText() throws Exception {
        try(var client=open()) {
            await(()->client.snapshot().get(Preset.FPS).quality()==Quality.OBSERVED);
            server.frame(2,new byte[]{1,2,3},true);await(()->client.error()!=null);assertEquals("live_binary_not_supported",client.error());
        }
    }
    @Test void incompleteTextCannotWaitForeverBehindAWorkingHeartbeat() throws Exception {
        try(var client=open()) {
            await(()->client.snapshot().get(Preset.FPS).quality()==Quality.OBSERVED);
            server.frame(1,"{".getBytes(StandardCharsets.UTF_8),false);await(()->client.error()!=null);assertEquals("live_message_timeout",client.error());
        }
    }
    @Test void malformedServerPayloadFailsClosedAndKeepsLastValueStale() throws Exception {
        try(var client=open()) {
            await(()->client.snapshot().get(Preset.FPS).quality()==Quality.OBSERVED);
            server.text("{\"set\":[]}",false);await(()->client.error()!=null);
            assertEquals("live_message_not_supported",client.error());assertEquals(Quality.STALE,client.snapshot().get(Preset.FPS).quality());
        }
    }
    @Test void remoteClosureIsReportedAndResourcesAreReleased() throws Exception {
        try(var client=open()) {
            await(()->client.snapshot().get(Preset.FPS).quality()==Quality.OBSERVED);
            server.frame(8,new byte[]{3,(byte)233},true);await(()->client.error()!=null);assertEquals("live_remote_close_1001",client.error());
        }
    }
    @Test void redirectHandshakeIsNotFollowed() {
        server.redirect=true;server.start();
        assertThrows(IOException.class,()->DisguiseLiveClient.open(server.endpoint(),Set.of(Preset.FPS),POLICY));
        assertTrue(server.commands.isEmpty());
    }
    @Test void badEndpointsAndEmptyPresetListFailBeforeOpeningResources() {
        assertThrows(IllegalArgumentException.class,()->DisguiseLiveClient.open(InetSocketAddress.createUnresolved("example.invalid",80),Set.of(Preset.FPS),POLICY));
        assertThrows(IllegalArgumentException.class,()->DisguiseLiveClient.open(new InetSocketAddress(80),Set.of(Preset.FPS),POLICY));
        assertThrows(IllegalArgumentException.class,()->DisguiseLiveClient.open(server.endpoint(),Set.of(),POLICY));
    }
    @Test void alreadyCancelledOpenDoesNotCreateAConnection() {
        Thread.currentThread().interrupt();
        try {assertThrows(InterruptedException.class,()->DisguiseLiveClient.open(server.endpoint(),Set.of(Preset.FPS),POLICY));assertNull(server.request);}
        finally {Thread.interrupted();}
    }
    @Test void closeWhileSubscriptionAckIsMissingStillClosesTheSocket() throws Exception {
        server.acknowledgements=false;
        try(var client=open()){assertTrue(server.subscribed.await(1,TimeUnit.SECONDS));}
        await(()->server.closes.get()==1);assertEquals(1,server.commands.size());
    }
    @Test void explicitDirectConnectionIgnoresGlobalProxyConfiguration() throws Exception {
        var old=ProxySelector.getDefault();var calls=new AtomicInteger();
        try {
            ProxySelector.setDefault(new ProxySelector(){
                public List<Proxy> select(URI uri){calls.incrementAndGet();return List.of(new Proxy(Proxy.Type.HTTP,new InetSocketAddress("127.0.0.1",1)));}
                public void connectFailed(URI uri,SocketAddress address,IOException error){}
            });
            try(var client=open()){await(()->client.snapshot().get(Preset.FPS).quality()==Quality.OBSERVED);assertEquals(0,calls.get());}
        } finally {ProxySelector.setDefault(old);}
    }
    private static long ownedThreads(){return Thread.getAllStackTraces().keySet().stream().filter(Thread::isAlive).filter(t->t.getName().startsWith("AVE-Disguise-live-")||t.getName().matches("HttpClient-.*-SelectorManager")).count();}
    private static void await(BooleanSupplier condition) throws Exception {
        long end=System.nanoTime()+TimeUnit.SECONDS.toNanos(3);while(!condition.getAsBoolean()&&System.nanoTime()<end)Thread.sleep(5);
        assertTrue(condition.getAsBoolean(),"Condition did not become true");
    }
}
