package com.vjstb.ledscheme.deviceengine;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.vjstb.ledscheme.deviceengine.spi.DeviceAdapterFactory;
import com.vjstb.ledscheme.deviceengine.spi.DeviceAdapterFactory.*;
import java.nio.file.*;
import java.time.Instant;
import java.util.*;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

/** Packaged multi-device/consumer acceptance, with no GUI, sockets or hardware. */
public final class DeviceEngineRegistryProbe {
    static long threads() { return Thread.getAllStackTraces().keySet().stream()
            .filter(t -> t.isAlive() && t.getName().startsWith("AVE-DeviceEngine-")).count(); }
    static void require(boolean value, String reason) { if (!value) throw new AssertionError(reason); }
    static void await(java.util.function.BooleanSupplier check) throws Exception {
        long end = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
        while (!check.getAsBoolean() && System.nanoTime() < end) Thread.sleep(5);
        require(check.getAsBoolean(), "Transition timeout");
    }
    public static void main(String[] args) throws Exception {
        var report = new LinkedHashMap<String,Object>(); report.put("at", Instant.now().toString());
        var connects = new AtomicInteger(); var polls = new AtomicInteger(); var closes = new AtomicInteger();
        var first = new ArrayList<DeviceRegistry.Lease>(); var second = new ArrayList<DeviceRegistry.Lease>();
        try (var registry = new DeviceRegistry(64, 4, 30_000, 3000)) {
            require(threads() == 0, "Idle registry starts threads");
            for (int i = 0; i < 50; i++) {
                String id = "fixture:" + i;
                var target = new DeviceRegistry.Target(id, "transport:" + i, "anonymous");
                var factory = new DeviceAdapterFactory() {
                    public String id() { return "fixture"; }
                    public String sourceKind() { return "simulation"; }
                    public Set<String> capabilities() { return Set.of("link"); }
                    public Adapter connect(Cancellation c) {
                        connects.incrementAndGet();
                        return new Adapter() {
                            public Sample poll(Cancellation c) throws Exception {
                                Thread.sleep(5); c.check(); polls.incrementAndGet();
                                return new Sample(id, "fixture", Map.of("link", new Field(false, null, "observed", 1000, null, null)));
                            }
                            public void close() { closes.incrementAndGet(); }
                        };
                    }
                };
                first.add(registry.acquire(target, factory)); second.add(registry.acquire(target, factory));
            }
            await(() -> ((List<?>) registry.snapshot().get("devices")).size() == 50);
            require(connects.get() == 50 && polls.get() == 50, "Duplicate or missing collector");
            require(threads() <= 5, "Shared thread bound exceeded");
            report.put("runningThreads", threads()); report.put("devices", 50); report.put("consumers", 100);
            for (int i = 0; i < 1000; i++) registry.snapshot();
            require(polls.get() == 50, "Cache reads triggered I/O");
            report.put("aggregateReads", 1000); report.put("deviceViewsRead", 50000);
            report.put("snapshot", registry.snapshot());
            for (var lease : first) lease.close();
            require(closes.get() == 0 && ((List<?>) registry.snapshot().get("devices")).size() == 50, "One consumer stopped another");
            for (var lease : second) lease.close();
            await(() -> threads() == 0);
            require(closes.get() == 50 && ((List<?>) registry.status().get("sessions")).isEmpty(), "Session leak");
            report.put("connects", connects.get()); report.put("polls", polls.get()); report.put("closes", closes.get());
            report.put("afterCloseThreads", threads()); report.put("statusAfterRelease", registry.status());
        }
        Path output = Path.of(args[0]);
        Files.writeString(output, new ObjectMapper().writerWithDefaultPrettyPrinter().writeValueAsString(report), StandardOpenOption.CREATE_NEW);
        System.out.println("Registry packaged probe passed: " + output);
    }
}
