package com.vjstb.ledscheme.devicedisguise;

import java.io.IOException;
import java.net.*;
import java.net.http.*;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.*;
import static com.vjstb.ledscheme.devicedisguise.DisguiseLiveState.*;

/** Explicit single-connection owner for fixed local monitoring subscriptions.
 * No auto-reconnect/discovery/auth/proxy/redirect or arbitrary outbound message.
 * snapshot() is a cache read. Open and close belong on a worker, never the EDT. */
public final class DisguiseLiveClient implements AutoCloseable {
    public record Policy(int connectMs, int acknowledgementMs, int pingIntervalMs, int pongMs, int sendMs) {
        public Policy {
            for(int value:new int[]{connectMs,acknowledgementMs,pingIntervalMs,pongMs,sendMs})
                if(value<50 || value>60_000) throw new IllegalArgumentException("live_policy_50_to_60000_ms");
        }
        public static Policy defaults() { return new Policy(1000,3000,5000,3000,1000); }
    }
    private final Object lock=new Object();
    private final DisguiseLiveState state=new DisguiseLiveState();
    private final ExecutorService executor;
    private final ScheduledExecutorService watchdog;
    private final HttpClient http;
    private final Policy policy;
    private final AtomicBoolean closing=new AtomicBoolean(), resourcesStopped=new AtomicBoolean();
    private final AtomicReference<String> failure=new AtomicReference<>();
    private final Map<Long,Long> acknowledgements=new HashMap<>();
    private final StringBuilder fragments=new StringBuilder();
    private WebSocket socket;
    private CompletableFuture<?> tail=CompletableFuture.completedFuture(null);
    private long generation, sendStarted, fragmentStarted, pingSent, nextPing, pingNonce;

    private DisguiseLiveClient(Policy policy, Set<Preset> presets) {
        this.policy=Objects.requireNonNull(policy);
        for(var preset:presets) state.retain(preset);
        executor=new ThreadPoolExecutor(2,2,0,TimeUnit.MILLISECONDS,new ArrayBlockingQueue<>(32),r->thread(r,"io"));
        watchdog=Executors.newSingleThreadScheduledExecutor(r->thread(r,"watchdog"));
        http=HttpClient.newBuilder().executor(executor).version(HttpClient.Version.HTTP_1_1)
                .connectTimeout(Duration.ofMillis(policy.connectMs)).followRedirects(HttpClient.Redirect.NEVER)
                .proxy(new ProxySelector() {
                    public List<Proxy> select(URI uri) { return List.of(Proxy.NO_PROXY); }
                    public void connectFailed(URI uri,SocketAddress address,IOException error) { }
                }).build();
    }
    public static DisguiseLiveClient open(InetSocketAddress endpoint, Set<Preset> presets, Policy policy) throws IOException,InterruptedException {
        if(Thread.currentThread().isInterrupted())throw new InterruptedException("live_open_cancelled");
        Objects.requireNonNull(endpoint); presets=Set.copyOf(presets); Objects.requireNonNull(policy);
        var address=endpoint.getAddress();
        if(!(address instanceof Inet4Address) || address.isAnyLocalAddress() || address.isMulticastAddress()
                || address.getHostAddress().equals("255.255.255.255") || endpoint.getPort()<1 || presets.isEmpty())
            throw new IllegalArgumentException("explicit_live_endpoint_and_presets_required");
        var owner=new DisguiseLiveClient(policy,presets);
        CompletableFuture<WebSocket> opening=null;
        try {
            URI uri=URI.create("ws://"+address.getHostAddress()+":"+endpoint.getPort()+PATH);
            opening=owner.http.newWebSocketBuilder().connectTimeout(Duration.ofMillis(policy.connectMs)).buildAsync(uri,owner.new Listener());
            opening.get(policy.connectMs,TimeUnit.MILLISECONDS);
            if(!owner.resourcesStopped.get()) owner.watchdog.scheduleAtFixedRate(owner::tick,25,25,TimeUnit.MILLISECONDS);
            return owner;
        } catch(InterruptedException interrupted) {
            if(opening!=null)opening.cancel(true);owner.stopResources();owner.abort();Thread.interrupted();
            try {owner.close();}catch(IOException cleanup){interrupted.addSuppressed(cleanup);}
            Thread.currentThread().interrupt();throw interrupted;
        } catch(ExecutionException|TimeoutException|RuntimeException error) {
            if(opening!=null)opening.cancel(true);owner.stopResources();owner.abort();
            var failure=new IOException(error instanceof TimeoutException ? "live_connect_timeout" : "live_connect_failed");
            try {owner.close();}catch(IOException cleanup){failure.addSuppressed(cleanup);}
            throw failure;
        }
    }
    public Map<Preset,Reading> snapshot() { return state.snapshot(); }
    public record View(boolean connected,String error,Map<Preset,Reading> readings) {
        public View {readings=Map.copyOf(readings);}
    }
    /** One coherent local view for an Engine collector; does not send anything. */
    public View view() {synchronized(lock){return new View(state.connected(),failure.get(),state.snapshot());}}
    public String error() { return failure.get(); }
    public boolean connected() { return state.connected(); }
    private static Thread thread(Runnable action,String suffix) { var thread=new Thread(action,"AVE-Disguise-live-"+suffix);thread.setDaemon(true);return thread; }
    private void flushLocked() {
        var commands=state.drainCommands();
        if(!commands.isEmpty() && tail.isDone())sendStarted=System.nanoTime();
        for(String command:commands) tail=tail.thenCompose(ignored->socket.sendText(command,true)).whenComplete((result,error)->{
            if(error!=null && !closing.get())fail("live_send_failed");
        });
        updateAcknowledgements();
    }
    private void updateAcknowledgements() {
        var pending=state.pendingAcknowledgements().values();acknowledgements.keySet().retainAll(pending);
        long now=System.nanoTime();for(long nonce:pending)acknowledgements.putIfAbsent(nonce,now);
    }
    private void tick() {
        try {
            synchronized(lock) {
                if(closing.get() || failure.get()!=null || socket==null)return;
                long now=System.nanoTime();
                if(!tail.isDone() && elapsed(now,sendStarted,policy.sendMs)){fail("live_send_timeout");return;}
                if(fragmentStarted!=0 && elapsed(now,fragmentStarted,policy.acknowledgementMs)){fail("live_message_timeout");return;}
                if(acknowledgements.values().stream().anyMatch(start->elapsed(now,start,policy.acknowledgementMs))){fail("live_ack_timeout");return;}
                if(pingSent!=0 && elapsed(now,pingSent,policy.pongMs)){fail("live_pong_timeout");return;}
                if(pingSent==0 && now>=nextPing) {
                    pingSent=now;long nonce=++pingNonce;
                    socket.sendPing(ByteBuffer.allocate(Long.BYTES).putLong(nonce).flip()).whenComplete((result,error)->{if(error!=null&&!closing.get())fail("live_ping_failed");});
                }
            }
        } catch(RuntimeException failure) { fail("live_watchdog_failed"); }
    }
    private static boolean elapsed(long now,long start,int millis) { return now-start>=TimeUnit.MILLISECONDS.toNanos(millis); }
    private void fail(String reason) {
        if(closing.get() || !failure.compareAndSet(null,reason))return;
        synchronized(lock) {state.disconnected(generation);fragments.setLength(0);if(socket!=null)socket.abort();tail.cancel(true);}
        stopResources();
    }
    private void stopResources() {
        if(resourcesStopped.compareAndSet(false,true)){watchdog.shutdownNow();http.shutdownNow();executor.shutdownNow();}
    }
    private void abort() { synchronized(lock) {if(socket!=null)socket.abort();} }
    private final class Listener implements WebSocket.Listener {
        public void onOpen(WebSocket ws) {
            synchronized(lock) {
                if(closing.get() || resourcesStopped.get()){ws.abort();return;}
                socket=ws;generation=state.opened();nextPing=System.nanoTime()+TimeUnit.MILLISECONDS.toNanos(policy.pingIntervalMs);flushLocked();
            }
            ws.request(1);
        }
        public CompletionStage<?> onText(WebSocket ws,CharSequence data,boolean last) {
            synchronized(lock) {
                if(!closing.get() && failure.get()==null) {
                    if(data.length()>MAX_BYTES-fragments.length()){fail("live_body_size");return null;}
                    if(fragmentStarted==0)fragmentStarted=System.nanoTime();fragments.append(data);
                    if(last) {
                        byte[] bytes=fragments.toString().getBytes(StandardCharsets.UTF_8);fragments.setLength(0);fragmentStarted=0;
                        try {state.accept(generation,bytes);flushLocked();}catch(IOException error){fail(error.getMessage());return null;}
                    }
                }
            }
            ws.request(1);return null;
        }
        public CompletionStage<?> onBinary(WebSocket ws,ByteBuffer data,boolean last){fail("live_binary_not_supported");return null;}
        public CompletionStage<?> onPong(WebSocket ws,ByteBuffer message) {
            synchronized(lock) {
                if(message.remaining()==Long.BYTES && message.getLong()==pingNonce && pingSent!=0) {
                    pingSent=0;nextPing=System.nanoTime()+TimeUnit.MILLISECONDS.toNanos(policy.pingIntervalMs);
                }
            }
            ws.request(1);return null;
        }
        public CompletionStage<?> onClose(WebSocket ws,int status,String reason){if(!closing.get())fail("live_remote_close_"+status);return null;}
        public void onError(WebSocket ws,Throwable error){fail("live_transport_failed");}
    }
    public void close() throws IOException {
        if(!closing.compareAndSet(false,true))return;
        CompletableFuture<?> finishing=null;
        synchronized(lock) {
            state.close();
            if(socket!=null && failure.get()==null && !resourcesStopped.get()) {
                flushLocked();finishing=tail.thenCompose(ignored->socket.sendClose(WebSocket.NORMAL_CLOSURE,""));
            }
        }
        boolean interrupted=false;
        try {if(finishing!=null)finishing.get(500,TimeUnit.MILLISECONDS);}
        catch(InterruptedException stop){interrupted=true;}
        catch(ExecutionException|TimeoutException|CancellationException ignored){/* Abort below guarantees local socket teardown. */}
        finally {abort();stopResources();}
        try {
            boolean httpDone=http.awaitTermination(Duration.ofMillis(500));
            boolean ioDone=executor.awaitTermination(500,TimeUnit.MILLISECONDS),watchDone=watchdog.awaitTermination(500,TimeUnit.MILLISECONDS);
            if(!httpDone||!ioDone||!watchDone)throw new IOException("live_close_timeout");
        } catch(InterruptedException stop){interrupted=true;}
        finally {if(interrupted)Thread.currentThread().interrupt();}
        if(interrupted)throw new IOException("live_close_interrupted");
    }
}
