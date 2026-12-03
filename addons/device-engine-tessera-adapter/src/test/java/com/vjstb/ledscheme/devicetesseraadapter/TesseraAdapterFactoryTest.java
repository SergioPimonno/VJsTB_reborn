package com.vjstb.ledscheme.devicetesseraadapter;

import com.vjstb.ledscheme.deviceengine.EngineRuntime;
import com.vjstb.ledscheme.deviceengine.spi.DeviceAdapterFactory.*;
import com.vjstb.ledscheme.devicetessera.*;
import org.junit.jupiter.api.Test;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.*;
import java.util.function.BooleanSupplier;
import static com.vjstb.ledscheme.devicetessera.TesseraContract.Field.*;
import static org.junit.jupiter.api.Assertions.*;

/** Prove identity/quality/cache/lifecycle boundaries with synthetic replies; no
 * factory or metadata query should connect to equipment just to describe it. */
class TesseraAdapterFactoryTest {
    private static TesseraAdapterFactory.Configuration config() {
        return new TesseraAdapterFactory.Configuration("tessera:fixture", "sx40", "3.5.2", "SIM-01", List.of(CPU_C, CASE_ONE_ACTIVE, CASE_ONE_RPM), 5000, true);
    }
    private static final class Fake implements TesseraAdapterFactory.Client {
        final List<TesseraContract.Field> requests = new CopyOnWriteArrayList<>();
        final Map<TesseraContract.Field,String> replies = new ConcurrentHashMap<>(Map.of(
                PROCESSOR_TYPE, "\"sx40\"", SOFTWARE, "\"3.5.2\"", SERIAL_NUMBER, "\"SIM-01\"", CPU_C, "40.25", CASE_ONE_ACTIVE, "false", CASE_ONE_RPM, "0"));
        final AtomicInteger closes = new AtomicInteger();
        volatile String error;
        volatile Runnable afterRead = () -> { };
        public TesseraDecoder.Reading read(TesseraContract.Field field, int timeoutMs) {
            assertTrue(timeoutMs > 0 && timeoutMs <= 250); requests.add(field);
            String json = error == null ? "{\"" + field.leaf() + "\":" + replies.getOrDefault(field, "null") + "}"
                    : "{\"response-code\":\"" + error + "\"}";
            var result = TesseraDecoder.decode(field, 200, json.getBytes(StandardCharsets.UTF_8)); afterRead.run(); return result;
        }
        public void close() { closes.incrementAndGet(); }
    }
    private static TesseraAdapterFactory factory(Fake fake) { return new TesseraAdapterFactory(config(), contract -> fake); }
    @Test void metadataDoesNotOpenAClientAndDeclaresOnlySelectedCapabilities() {
        var opens = new AtomicInteger(); var factory = new TesseraAdapterFactory(config(), contract -> { opens.incrementAndGet(); return new Fake(); });
        assertEquals("fixture", factory.profile().evidence()); assertEquals(Set.of("3.5.2"), factory.profile().firmwareVersions());
        assertEquals(Set.of("telemetry.identity", "telemetry.fan", "telemetry.temperature"), factory.capabilities()); assertEquals(0, opens.get());
    }
    @Test void readsIdentityFirstAndPreservesFalseZeroUnknownAndSourceFirmware() throws Exception {
        var fake = new Fake(); fake.replies.put(CPU_C, "null");
        try (var adapter = factory(fake).connect(new Cancellation())) {
            var sample = adapter.poll(new Cancellation());
            assertEquals(List.of(PROCESSOR_TYPE, SOFTWARE, SERIAL_NUMBER, CPU_C, CASE_ONE_ACTIVE, CASE_ONE_RPM), fake.requests);
            assertEquals("3.5.2", sample.identity().firmware()); assertEquals("fixture", sample.identityQuality());
            assertEquals(false, sample.fields().get("system.fan.case.one.active").value());
            assertEquals(java.math.BigDecimal.ZERO, sample.fields().get("system.fan.case.one.speed").value());
            assertEquals("unknown", sample.fields().get("system.temperature.cpu").quality()); assertTrue(adapter.ports().isEmpty());
        }
        assertEquals(1, fake.closes.get());
    }
    @Test void modelFirmwareAndSerialMismatchLatchTheSessionBeforeAnySensorRead() throws Exception {
        for (var identity : List.of(PROCESSOR_TYPE, SOFTWARE, SERIAL_NUMBER)) {
            var fake = new Fake(); fake.replies.put(identity, identity == PROCESSOR_TYPE ? "\"s8\"" : identity == SOFTWARE ? "\"3.5.3\"" : "\"SIM-02\"");
            try (var adapter = factory(fake).connect(new Cancellation())) {
                assertEquals("tessera_identity_changed", assertThrows(IOException.class, () -> adapter.poll(new Cancellation())).getMessage());
                int count = fake.requests.size(); assertTrue(count <= 3);
                assertThrows(IOException.class, () -> adapter.poll(new Cancellation())); assertEquals(count, fake.requests.size());
                assertFalse(fake.requests.contains(CPU_C));
            }
        }
    }
    @Test void unavailableIdentityMayRecoverButCannotUnlockSensors() throws Exception {
        var fake = new Fake(); fake.error = "Access denied";
        try (var adapter = factory(fake).connect(new Cancellation())) {
            assertEquals("tessera_identity_access_denied", assertThrows(IOException.class, () -> adapter.poll(new Cancellation())).getMessage());
            assertEquals(List.of(PROCESSOR_TYPE), fake.requests);
            fake.error = null; assertNotNull(adapter.poll(new Cancellation())); assertEquals(7, fake.requests.size());
        }
    }
    @Test void fieldErrorsRemainSpecificWithoutDeclaringAHealthySensor() throws Exception {
        var fake = new Fake();
        var factory = new TesseraAdapterFactory(config(), contract -> new TesseraAdapterFactory.Client() {
            public TesseraDecoder.Reading read(TesseraContract.Field field, int timeoutMs) {
                if (field == CPU_C || field == CASE_ONE_ACTIVE) return TesseraDecoder.decode(field, 200,
                        ("{\"response-code\":\"" + (field == CPU_C ? "Not supported" : "No project loaded") + "\"}").getBytes(StandardCharsets.UTF_8));
                return fake.read(field, timeoutMs);
            }
            public void close() { fake.close(); }
        });
        try (var adapter = factory.connect(new Cancellation())) {
            var sample = adapter.poll(new Cancellation());
            var temperature = sample.fields().get("system.temperature.cpu"); assertEquals("unsupported", temperature.quality()); assertNull(temperature.value());
            assertEquals("tessera_no_project_loaded", sample.fields().get("system.fan.case.one.active").reasonCode());
        }
    }
    @Test void rejectsExcessDuplicateAndWrongModelSelections() {
        assertThrows(IllegalArgumentException.class, () -> new TesseraAdapterFactory.Configuration("id", "m2", "3.5.2", "s", List.of(CPU_C), 5000, true));
        assertThrows(IllegalArgumentException.class, () -> new TesseraAdapterFactory.Configuration("id", "sx40", "3.5.2", "s", List.of(CPU_C, CPU_C), 5000, true));
        assertThrows(IllegalArgumentException.class, () -> new TesseraAdapterFactory.Configuration("id", "sx40", "3.5.2", "s", List.of(SOFTWARE), 5000, true));
        assertThrows(IllegalArgumentException.class, () -> new TesseraAdapterFactory.Configuration("id", "sx40", "3.5.2", "s", List.of(CPU_C, AMBIENT_C, PSU_C, GPU_C, MAIN_C, CASE_ONE_RPM, CASE_TWO_RPM), 5000, true));
    }
    @Test void oneCycleBudgetStopsTheNextRequestRatherThanMultiplyingTimeouts() throws Exception {
        var fake = new Fake(); var time = new AtomicLong(); fake.afterRead = () -> time.addAndGet(400_000_000);
        var factory = new TesseraAdapterFactory(config(), contract -> fake, time::get);
        try (var adapter = factory.connect(new Cancellation())) {
            assertEquals("tessera_cycle_deadline", assertThrows(IOException.class, () -> adapter.poll(new Cancellation())).getMessage());
            assertEquals(List.of(PROCESSOR_TYPE, SOFTWARE, SERIAL_NUMBER), fake.requests);
        }
    }
    @Test void cancellationAfterConnectClosesTheClientExactlyOnce() {
        var fake = new Fake(); var cancellation = new Cancellation();
        var factory = new TesseraAdapterFactory(config(), contract -> { cancellation.cancel(); return fake; });
        assertThrows(InterruptedException.class, () -> factory.connect(cancellation)); assertEquals(1, fake.closes.get()); assertTrue(fake.requests.isEmpty());
    }
    @Test void closeAndCancelledPollDoNotReadAgain() throws Exception {
        var fake = new Fake(); var adapter = factory(fake).connect(new Cancellation());
        var cancelled = new Cancellation(); cancelled.cancel();
        assertThrows(InterruptedException.class, () -> adapter.poll(cancelled)); assertTrue(fake.requests.isEmpty());
        adapter.close(); adapter.close(); assertThrows(IOException.class, () -> adapter.poll(new Cancellation())); assertEquals(1, fake.closes.get());
    }
    @Test void wrongResponseFieldCannotBePublishedUnderTheRequestedMetric() throws Exception {
        var fake = new Fake();
        try (var adapter = new TesseraAdapterFactory(config(), contract -> new TesseraAdapterFactory.Client() {
            public TesseraDecoder.Reading read(TesseraContract.Field field, int timeoutMs) { return fake.read(SOFTWARE, timeoutMs); }
            public void close() { fake.close(); }
        }).connect(new Cancellation())) {
            assertEquals("tessera_response_field_mismatch", assertThrows(IOException.class, () -> adapter.poll(new Cancellation())).getMessage());
        }
    }
    @Test void engineReadsOnlyCacheAndPreservesProvenance() throws Exception {
        var fake = new Fake();
        try (var engine = new EngineRuntime(Clock.systemUTC(), System::nanoTime, 60_000, 2000)) {
            engine.start(factory(fake)); await(() -> !((List<?>) engine.snapshot().get("devices")).isEmpty());
            var device = device(engine); assertEquals("3.5.2", device.get("firmware"));
            var field = (Map<?,?>)((Map<?,?>)device.get("fields")).get("system.fan.case.one.active");
            assertEquals(false, field.get("value")); assertEquals("3.5.2", ((Map<?,?>)field.get("source")).get("firmware"));
            for (int i=0;i<50;i++) engine.snapshot(); assertEquals(6, fake.requests.size());
        }
        assertEquals(1, fake.closes.get());
    }
    @Test void serialChangeLeavesOldCacheStaleAndStopsFurtherDeviceRequests() throws Exception {
        var fake = new Fake();
        try (var engine = new EngineRuntime(Clock.systemUTC(), System::nanoTime, 30, 2000)) {
            engine.start(factory(fake)); await(() -> !((List<?>) engine.snapshot().get("devices")).isEmpty()); fake.replies.put(SERIAL_NUMBER, "\"SIM-CHANGED\"");
            await(() -> "stale".equals(((Map<?,?>)((Map<?,?>)device(engine).get("fields")).get("system.temperature.cpu")).get("quality")));
            assertEquals("SIM-01", ((Map<?,?>)((Map<?,?>)device(engine).get("fields")).get("identity.serial")).get("value"));
            int calls = fake.requests.size(); for (int i=0;i<50;i++) engine.snapshot(); assertEquals(calls, fake.requests.size());
            assertTrue(fake.requests.stream().filter(f -> f == CPU_C).count() < fake.requests.stream().filter(f -> f == SERIAL_NUMBER).count());
        }
    }
    private static Map<?,?> device(EngineRuntime engine) { return (Map<?,?>) ((List<?>) engine.snapshot().get("devices")).getFirst(); }
    private static void await(BooleanSupplier condition) throws Exception {
        long deadline=System.nanoTime()+TimeUnit.SECONDS.toNanos(3);
        while(!condition.getAsBoolean() && System.nanoTime()<deadline) Thread.sleep(5);
        assertTrue(condition.getAsBoolean(), "Condition did not become true");
    }
}
