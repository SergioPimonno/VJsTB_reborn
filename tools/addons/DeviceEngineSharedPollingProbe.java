package com.vjstb.ledscheme.deviceengine;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.vjstb.ledscheme.deviceengine.spi.DeviceAdapterFactory;
import com.vjstb.ledscheme.deviceengine.spi.DeviceAdapterFactory.*;
import java.nio.file.*;
import java.time.*;
import java.util.*;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

/** Execute against the packaged Engine JAR, without devices, GUI or network. */
public final class DeviceEngineSharedPollingProbe {
    static long threads() {
        return Thread.getAllStackTraces().keySet().stream()
                .filter(t -> t.isAlive() && t.getName().startsWith("AVE-DeviceEngine-")).count();
    }
    static void require(boolean value, String reason) { if (!value) throw new AssertionError(reason); }
    static void await(java.util.function.BooleanSupplier check) throws Exception {
        long end = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
        while (!check.getAsBoolean() && System.nanoTime() < end) Thread.sleep(5);
        require(check.getAsBoolean(), "Transition timeout");
    }
    public static void main(String[] args) throws Exception {
        require(threads() == 0, "Unexpected pre-existing engine threads");
        var report = new LinkedHashMap<String, Object>();
        report.put("at", Instant.now().toString()); report.put("devices", 50);
        var runtimes = new ArrayList<EngineRuntime>();
        var connects = new AtomicInteger(); var polls = new AtomicInteger(); var closes = new AtomicInteger();
        try (var domain = new PollingDomain(64, 4)) {
            require(threads() == 0, "Idle domain allocated threads"); report.put("idleThreads", threads());
            try {
                for (int i = 0; i < 50; i++) {
                    int device = i;
                    var runtime = new EngineRuntime(Clock.systemUTC(), System::nanoTime, 30_000, 3000, domain);
                    runtimes.add(runtime);
                    runtime.start(new DeviceAdapterFactory() {
                        public String id() { return "fixture"; }
                        public String sourceKind() { return "simulation"; }
                        public Set<String> capabilities() { return Set.of("fixture"); }
                        public Adapter connect(Cancellation c) {
                            connects.incrementAndGet();
                            return new Adapter() {
                                public Sample poll(Cancellation c) throws Exception {
                                    Thread.sleep(10); c.check(); polls.incrementAndGet();
                                    return new Sample("fixture:" + device, "fixture", Map.of());
                                }
                                public void close() { closes.incrementAndGet(); }
                            };
                        }
                    });
                }
                await(() -> runtimes.stream().allMatch(r -> !((List<?>) r.snapshot().get("devices")).isEmpty()));
                require(connects.get() == 50 && polls.get() == 50, "Duplicate or missing collector");
                require(threads() <= 5 && domain.peakIo() > 1 && domain.peakIo() <= 4, "Resource ceiling exceeded");
                report.put("runningThreads", threads()); report.put("peakConcurrentIo", domain.peakIo());
                for (var runtime : runtimes) for (int read = 0; read < 100; read++) runtime.snapshot();
                require(connects.get() == 50 && polls.get() == 50, "Snapshot triggered I/O");
                report.put("cachedReads", 5000); report.put("connects", connects.get()); report.put("polls", polls.get());
            } finally { for (var runtime : runtimes) runtime.close(); }
            await(() -> threads() == 0);
            require(closes.get() == 50 && domain.sessions() == 0, "Session leak");
            report.put("closes", closes.get()); report.put("afterCloseThreads", threads());
        }
        Path output = Path.of(args[0]);
        Files.writeString(output, new ObjectMapper().writerWithDefaultPrettyPrinter().writeValueAsString(report), StandardOpenOption.CREATE_NEW);
        System.out.println("Shared polling packaged probe passed: " + output);
    }
}
