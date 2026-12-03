package com.vjstb.ledscheme.devicetessera;

import com.sun.net.httpserver.*;
import org.junit.jupiter.api.*;
import java.io.IOException;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.*;
import static com.vjstb.ledscheme.devicetessera.TesseraContract.*;
import static org.junit.jupiter.api.Assertions.*;

/** Local HTTP server only. Exercise the real transport and cancellation, not a
 * mock of Java HttpClient; a header timeout alone doesn't bound a streaming body. */
class TesseraHttpClientTest {
    private HttpServer server;
    private ExecutorService workers;
    private final AtomicReference<String> mode = new AtomicReference<>("ok");
    private final List<String> requests = new CopyOnWriteArrayList<>();
    private final CountDownLatch arrived = new CountDownLatch(1), release = new CountDownLatch(1);
    @BeforeEach void start() throws Exception {
        server = HttpServer.create(new InetSocketAddress(InetAddress.getByAddress(new byte[]{127,0,0,1}), 0), 0);
        workers = Executors.newFixedThreadPool(2); server.setExecutor(workers);
        server.createContext("/", exchange -> {
            try (exchange) {
                requests.add(exchange.getRequestMethod() + " " + exchange.getRequestURI() + " " + exchange.getRequestBody().readAllBytes().length);
                assertNull(exchange.getRequestHeaders().getFirst("Authorization")); assertNull(exchange.getRequestHeaders().getFirst("Cookie"));
                String current = mode.get();
                if (current.equals("redirect")) {
                    exchange.getResponseHeaders().set("Location", "http://127.0.0.1:" + server.getAddress().getPort() + "/api/system/actions/reboot?set=1");
                    exchange.sendResponseHeaders(302, -1); return;
                }
                if (current.equals("gzip")) exchange.getResponseHeaders().set("Content-Encoding", "gzip");
                byte[] body = (current.equals("large") ? "x".repeat(TesseraDecoder.MAX_BYTES + 1) : "{\"processor-type\":\"sx40\"}").getBytes(StandardCharsets.UTF_8);
                exchange.sendResponseHeaders(200, 0);
                if (current.equals("slow")) {
                    exchange.getResponseBody().write('{'); exchange.getResponseBody().flush(); arrived.countDown();
                    try { release.await(3, TimeUnit.SECONDS); } catch (InterruptedException stopped) { Thread.currentThread().interrupt(); }
                } else exchange.getResponseBody().write(body);
            } catch (IOException cancelled) { /* Client may cancel oversized/stalled responses. */ }
        });
        server.start();
    }
    @AfterEach void stop() throws Exception {
        release.countDown(); server.stop(0); workers.shutdownNow(); assertTrue(workers.awaitTermination(2, TimeUnit.SECONDS));
    }
    private TesseraHttpClient client() { return new TesseraHttpClient(server.getAddress(), TesseraContract.identity()); }
    @Test void sendsOnlyCanonicalBodylessGetAndRejectsOtherFieldsBeforeNetwork() throws Exception {
        try (var client = client()) {
            assertTrue(requests.isEmpty());
            assertThrows(IllegalArgumentException.class, () -> client.read(Field.CPU_C, 1000));
            assertTrue(requests.isEmpty());
            assertEquals("sx40", client.read(Field.PROCESSOR_TYPE, 1000).value());
            assertEquals(List.of("GET /api/system/processor-type 0"), requests);
        }
    }
    @Test void neverFollowsRedirectIncludingAWriteTarget() throws Exception {
        mode.set("redirect");
        try (var client = client()) {
            var value = client.read(Field.PROCESSOR_TYPE, 1000);
            assertEquals(302, value.httpStatus()); assertNull(value.value());
            assertEquals(1, requests.size());
        }
    }
    @Test void cancelsOversizedChunkedBodyInsteadOfBufferingIt() throws Exception {
        mode.set("large");
        try (var client = client()) {
            assertEquals("tessera_body_too_large", assertThrows(IOException.class, () -> client.read(Field.PROCESSOR_TYPE, 1000)).getMessage());
        }
    }
    @Test void deadlineIncludesStreamingBodyAndDoesNotWaitForServerCompletion() throws Exception {
        mode.set("slow");
        try (var client = client()) {
            assertTimeout(Duration.ofMillis(1200), () -> {
                assertEquals("tessera_request_timeout", assertThrows(IOException.class, () -> client.read(Field.PROCESSOR_TYPE, 150)).getMessage());
            });
            assertEquals(0, arrived.getCount());
        }
    }
    @Test void closeCancelsAnInFlightBodyAndPreventsNewRequests() throws Exception {
        mode.set("slow"); var client = client();
        try (var runner = Executors.newSingleThreadExecutor()) {
            var request = runner.submit(() -> assertThrows(IOException.class, () -> client.read(Field.PROCESSOR_TYPE, 1000)));
            assertTrue(arrived.await(1, TimeUnit.SECONDS));
            assertEquals("tessera_request_in_progress", assertThrows(IOException.class, () -> client.read(Field.PROCESSOR_TYPE, 1000)).getMessage());
            client.close(); assertNotNull(request.get(1, TimeUnit.SECONDS)); client.close();
            assertEquals("tessera_closed", assertThrows(IOException.class, () -> client.read(Field.PROCESSOR_TYPE, 1000)).getMessage());
            assertEquals(1, requests.size());
        } finally { client.close(); }
    }
    @Test void rejectsEncodedContentRatherThanGuessingADecompressionContract() throws Exception {
        mode.set("gzip");
        try (var client = client()) { assertEquals("tessera_content_encoding", assertThrows(IOException.class, () -> client.read(Field.PROCESSOR_TYPE, 1000)).getMessage()); }
    }
    @Test void rejectsUnresolvedAndWildcardEndpointsBeforeClientCreation() {
        assertThrows(IllegalArgumentException.class, () -> new TesseraHttpClient(InetSocketAddress.createUnresolved("example.invalid", 80), identity()));
        assertThrows(IllegalArgumentException.class, () -> new TesseraHttpClient(new InetSocketAddress(80), identity()));
        assertThrows(IllegalArgumentException.class, () -> new TesseraHttpClient(new InetSocketAddress(server.getAddress().getAddress(), 0), identity()));
    }
    @Test void doesNotUseTheGlobalProxySelector() throws Exception {
        var old = ProxySelector.getDefault(); var calls = new AtomicInteger();
        try {
            ProxySelector.setDefault(new ProxySelector() {
                public List<Proxy> select(URI uri) { calls.incrementAndGet(); throw new AssertionError("Global proxy used"); }
                public void connectFailed(URI uri, SocketAddress address, IOException failure) { }
            });
            try (var client = client()) { assertEquals("sx40", client.read(Field.PROCESSOR_TYPE, 1000).value()); }
            assertEquals(0, calls.get());
        } finally { ProxySelector.setDefault(old); }
    }
}
