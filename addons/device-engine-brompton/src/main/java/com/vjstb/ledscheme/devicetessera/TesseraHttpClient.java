package com.vjstb.ledscheme.devicetessera;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.net.*;
import java.net.http.*;
import java.nio.ByteBuffer;
import java.time.Duration;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicBoolean;
import static com.vjstb.ledscheme.devicetessera.TesseraContract.*;

/** Explicit single-target client. Construction opens no device connection; read()
 * is synchronous on the caller's worker. No discovery, proxy, cookies, credentials,
 * redirects, content decoding or application retries. Not an installable provider. */
public final class TesseraHttpClient implements AutoCloseable {
    private final TesseraContract contract;
    private final String origin;
    private final ExecutorService executor;
    private final HttpClient client;
    private final AtomicBoolean busy = new AtomicBoolean();
    private boolean closed;
    private CompletableFuture<?> pending;

    public TesseraHttpClient(InetSocketAddress endpoint, TesseraContract contract) {
        Objects.requireNonNull(endpoint); this.contract = Objects.requireNonNull(contract);
        var address = endpoint.getAddress();
        if (!(address instanceof Inet4Address) || address.isAnyLocalAddress() || address.isMulticastAddress()
                || address.getHostAddress().equals("255.255.255.255") || endpoint.getPort() < 1)
            throw new IllegalArgumentException("explicit_unicast_ipv4_endpoint_required");
        origin = "http://" + address.getHostAddress() + ":" + endpoint.getPort();
        executor = new ThreadPoolExecutor(2, 2, 0, TimeUnit.MILLISECONDS, new ArrayBlockingQueue<>(32), r -> {
            var thread = new Thread(r, "AVE-Tessera-http"); thread.setDaemon(true); return thread;
        });
        client = HttpClient.newBuilder().executor(executor).version(HttpClient.Version.HTTP_1_1)
                .connectTimeout(Duration.ofMillis(1000)).followRedirects(HttpClient.Redirect.NEVER)
                .proxy(new ProxySelector() {
                    public List<Proxy> select(URI uri) { return List.of(Proxy.NO_PROXY); }
                    public void connectFailed(URI uri, SocketAddress address, IOException failure) { }
                }).build();
    }

    /** Timeout covers the whole body, not merely headers. Deadline belongs to the
     * caller, so a sequence of reads cannot multiply its remaining time budget. */
    public TesseraDecoder.Reading read(Field field, int timeoutMs) throws IOException, InterruptedException {
        Objects.requireNonNull(field); contract.requireRead("GET", field.target(), 0);
        if (timeoutMs < 1 || timeoutMs > 1000) throw new IllegalArgumentException("request_timeout_1_to_1000_ms");
        if (!busy.compareAndSet(false, true)) throw new IOException("tessera_request_in_progress");
        CompletableFuture<HttpResponse<byte[]>> request = null;
        try {
            var httpRequest = HttpRequest.newBuilder(URI.create(origin + field.target()))
                    .timeout(Duration.ofMillis(timeoutMs)).header("Accept", "application/json").GET().build();
            synchronized (this) {
                if (closed) throw new IOException("tessera_closed");
                request = client.sendAsync(httpRequest, info -> new LimitedBody()); pending = request;
            }
            HttpResponse<byte[]> response;
            try { response = request.get(timeoutMs, TimeUnit.MILLISECONDS); }
            catch (TimeoutException timeout) { throw new IOException("tessera_request_timeout"); }
            catch (ExecutionException failure) {
                String reason = failure.getCause() instanceof IOException error
                        && Set.of("tessera_body_too_large", "tessera_body_failed").contains(error.getMessage())
                        ? failure.getCause().getMessage() : "tessera_transport_failed";
                throw new IOException(reason);
            }
            catch (CancellationException failure) { throw new IOException("tessera_transport_failed"); }
            if (!response.headers().firstValue("Content-Encoding").orElse("identity").equalsIgnoreCase("identity"))
                throw new IOException("tessera_content_encoding");
            return TesseraDecoder.decode(field, response.statusCode(), response.body());
        } finally {
            if (request != null && !request.isDone()) request.cancel(true);
            synchronized (this) { pending = null; }
            busy.set(false);
        }
    }

    /** Bound accumulated bytes before allocating/copying an incoming chunk. */
    private static final class LimitedBody implements HttpResponse.BodySubscriber<byte[]> {
        private final CompletableFuture<byte[]> result = new CompletableFuture<>();
        private final ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        private Flow.Subscription subscription;
        public CompletionStage<byte[]> getBody() { return result; }
        public void onSubscribe(Flow.Subscription value) {
            if (subscription != null) { value.cancel(); return; }
            subscription = value; value.request(1);
        }
        public void onNext(List<ByteBuffer> buffers) {
            if (result.isDone()) return;
            for (var buffer : buffers) {
                if (buffer.remaining() > TesseraDecoder.MAX_BYTES - bytes.size()) {
                    subscription.cancel(); result.completeExceptionally(new IOException("tessera_body_too_large")); return;
                }
                byte[] chunk = new byte[buffer.remaining()]; buffer.get(chunk); bytes.writeBytes(chunk);
            }
            subscription.request(1);
        }
        public void onError(Throwable error) { result.completeExceptionally(new IOException("tessera_body_failed")); }
        public void onComplete() { result.complete(bytes.toByteArray()); }
    }

    public void close() throws IOException {
        synchronized (this) {
            if (closed) return; closed = true;
            if (pending != null) pending.cancel(true);
        }
        client.shutdownNow(); executor.shutdownNow();
        try {
            if (!client.awaitTermination(Duration.ofMillis(500)) || !executor.awaitTermination(500, TimeUnit.MILLISECONDS))
                throw new IOException("tessera_close_timeout");
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt(); throw new IOException("tessera_close_interrupted");
        }
    }
}
