import com.sun.net.httpserver.HttpServer;
import com.vjstb.ledscheme.devicetesseraadapter.TesseraAdapterFactory;
import com.vjstb.ledscheme.deviceengine.EngineRuntime;
import com.vjstb.ledscheme.deviceengine.spi.DeviceAdapterFactory.Cancellation;
import com.vjstb.ledscheme.devicemanager.ManagerData;
import java.io.IOException;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.*;
import static com.vjstb.ledscheme.devicetessera.TesseraContract.Field.*;

/** Complete compiled-JAR loopback path. No real endpoint, window or test classes. */
public class TesseraAdapterProbe {
    public static void main(String[] args) throws Exception {
        var server = HttpServer.create(new InetSocketAddress(InetAddress.getByAddress(new byte[]{127,0,0,1}), 0), 0);
        var workers = Executors.newFixedThreadPool(2); server.setExecutor(workers);
        var requests = new CopyOnWriteArrayList<String>(); var serial = new AtomicReference<>("SIM-01");
        var badRequest = new AtomicBoolean();
        server.createContext("/", exchange -> {
            try (exchange) {
                String path = exchange.getRequestURI().toString(); requests.add(path);
                if (!exchange.getRequestMethod().equals("GET") || exchange.getRequestURI().getQuery() != null || exchange.getRequestBody().read() != -1) badRequest.set(true);
                String response = switch (path) {
                    case "/api/system/processor-type" -> "{\"processor-type\":\"sx40\"}";
                    case "/api/system/software-version" -> "{\"software-version\":\"3.5.2\"}";
                    case "/api/system/serial-number" -> "{\"serial-number\":\"" + serial.get() + "\"}";
                    case "/api/system/temperature/cpu" -> "{\"cpu\":40.25}";
                    case "/api/system/fan/case/one/status" -> "{\"status\":false}";
                    case "/api/system/fan/case/one/speed" -> "{\"speed\":0}";
                    default -> { badRequest.set(true); yield "{\"response-code\":\"Path not found\"}"; }
                };
                byte[] bytes = response.getBytes(StandardCharsets.UTF_8); exchange.sendResponseHeaders(200, bytes.length); exchange.getResponseBody().write(bytes);
            }
        });
        server.start();
        try {
            var configuration = new TesseraAdapterFactory.Configuration("tessera:probe", "sx40", "3.5.2", "SIM-01", List.of(CPU_C, CASE_ONE_ACTIVE, CASE_ONE_RPM), 5000, true);
            var factory = new TesseraAdapterFactory(configuration, TesseraAdapterFactory.http(server.getAddress()));
            if (!requests.isEmpty()) throw new AssertionError("Eager request");
            try (var engine = new EngineRuntime(Clock.systemUTC(), System::nanoTime, 60_000, 2000)) {
                engine.start(factory); long end = System.nanoTime()+TimeUnit.SECONDS.toNanos(3);
                while (((List<?>)engine.snapshot().get("devices")).isEmpty() && System.nanoTime()<end) Thread.sleep(5);
                var device = ManagerData.devices(engine.snapshot()).getFirst();
                if (!device.ports().isEmpty()) throw new AssertionError("Invented port topology");
                var fields = device.fields();
                if (!Boolean.FALSE.equals(((Map<?,?>)fields.get("system.fan.case.one.active")).get("value"))) throw new AssertionError("Lost false");
                var temperature = (Map<?,?>)fields.get("system.temperature.cpu");
                if (!"3.5.2".equals(((Map<?,?>)temperature.get("source")).get("firmware"))) throw new AssertionError("Provenance");
                if (requests.size()!=6) throw new AssertionError("Unexpected request count " + requests.size());
                for(int i=0;i<50;i++) ManagerData.metrics(ManagerData.devices(engine.snapshot()).getFirst());
                if(requests.size()!=6) throw new AssertionError("Cache read caused HTTP");
            }
            try (var adapter = factory.connect(new Cancellation())) {
                serial.set("SIM-02");
                try { adapter.poll(new Cancellation()); throw new AssertionError("Identity accepted"); }
                catch(IOException expected) { if(!expected.getMessage().equals("tessera_identity_changed")) throw expected; }
                int count=requests.size();
                try { adapter.poll(new Cancellation()); throw new AssertionError("Latch failed"); } catch(IOException expected) { }
                if(requests.size()!=count || count!=9) throw new AssertionError("Read after identity rejection");
            }
            if(badRequest.get()) throw new AssertionError("Unexpected wire request");
            long end=System.nanoTime()+TimeUnit.SECONDS.toNanos(2);
            while(activeThreads()>0 && System.nanoTime()<end) Thread.sleep(10);
            if(activeThreads()!=0) throw new AssertionError("Leaked client/Engine threads");
            System.out.println("{\"packagedBridgePassed\":true,\"loopbackRequests\":9,\"identityLatch\":true,\"managerProjection\":true,\"cacheReadsWithoutRequests\":50,\"remainingClientEngineThreads\":0,\"hardwareRequests\":0}");
        } finally { server.stop(0); workers.shutdownNow(); if(!workers.awaitTermination(2, TimeUnit.SECONDS)) throw new AssertionError("Fixture workers"); }
    }
    private static long activeThreads() {
        return Thread.getAllStackTraces().keySet().stream().filter(Thread::isAlive).filter(t -> t.getName().startsWith("AVE-DeviceEngine-")
                || t.getName().startsWith("AVE-Tessera-") || t.getName().matches("HttpClient-.*-SelectorManager")).count();
    }
}
