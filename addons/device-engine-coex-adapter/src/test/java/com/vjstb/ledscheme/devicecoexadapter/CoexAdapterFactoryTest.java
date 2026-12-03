package com.vjstb.ledscheme.devicecoexadapter;

import com.vjstb.ledscheme.deviceengine.EngineRuntime;
import com.vjstb.ledscheme.deviceengine.spi.DeviceAdapterFactory.Cancellation;
import com.vjstb.ledscheme.devicesnmp.SnmpGetClient;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.snmp4j.smi.SMIConstants;
import java.io.IOException;
import java.time.Clock;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import static com.vjstb.ledscheme.devicecoexadapter.CoexAdapterFactory.*;
import static org.junit.jupiter.api.Assertions.*;

/** Synthetic identity pins and wire data verify gates; they are not controller qualification. */
class CoexAdapterFactoryTest {
    static final String OUTPUT = "1.3.6.1.4.1.319.10.10.30.5.1";
    static Configuration configuration() { return new Configuration("fixture:coex:1", "MX40 Pro", "V1.5.0", "fixture-mib-1", "synthetic-serial", true); }
    static SnmpGetClient.Value string(String value) { return new SnmpGetClient.Value(SMIConstants.SYNTAX_OCTET_STRING, value, ""); }
    static SnmpGetClient.Value integer(String value) { return new SnmpGetClient.Value(SMIConstants.SYNTAX_INTEGER, value, ""); }
    static SnmpGetClient.Value counter(String value) { return new SnmpGetClient.Value(SMIConstants.SYNTAX_COUNTER64, value, ""); }
    static final class Fake implements Client {
        final Map<String, SnmpGetClient.Value> values = new LinkedHashMap<>();
        final List<List<String>> requests = new ArrayList<>();
        final AtomicInteger closes = new AtomicInteger();
        Runnable beforeRead = () -> {};
        Fake(int ports) {
            values.put(OID_VERSION, string("fixture-mib-1")); values.put(MODEL, string("MX40 Pro"));
            values.put(FIRMWARE, string("V1.5.0")); values.put(SERIAL, string("synthetic-serial"));
            values.put(SLOT_COUNT, integer("1")); values.put(SLOT_LINK, counter("0"));
            values.put(OUTPUT + ".1", integer(Integer.toString(ports))); values.put(OUTPUT + ".2", integer("0")); values.put(OUTPUT + ".3", counter("2"));
            for (int p = 1; p <= ports; p++) {
                String prefix = OUTPUT + ".4." + p;
                values.put(prefix + ".1", integer("12")); values.put(prefix + ".3.1", integer("0"));
                values.put(prefix + ".3.2", integer("0")); values.put(prefix + ".3.3", integer("1"));
            }
        }
        public Map<String, SnmpGetClient.Value> get(List<String> oids) {
            assertTrue(oids.size() <= 32); assertTrue(allowedOids().containsAll(oids));
            requests.add(oids); beforeRead.run();
            var result = new LinkedHashMap<String, SnmpGetClient.Value>();
            for (String oid : oids) result.put(oid, values.getOrDefault(oid, new SnmpGetClient.Value(129, null, "snmp_exception_129")));
            return result;
        }
        public void close() { closes.incrementAndGet(); }
    }
    static CoexAdapterFactory factory(Fake fake) { return new CoexAdapterFactory(configuration(), ignored -> fake); }

    @Test void constructionAndConnectDoNotRequestValuesAndCloseIsIdempotent() throws Exception {
        var fake = new Fake(2); var opens = new AtomicInteger();
        var factory = new CoexAdapterFactory(configuration(), allowed -> { opens.incrementAndGet(); assertEquals(265, allowed.size()); return fake; });
        assertEquals(0, opens.get()); assertTrue(fake.requests.isEmpty());
        assertEquals("simulation", factory.sourceKind()); assertFalse(factory.capabilities().contains("telemetry.backup.ready"));
        var adapter = factory.connect(new Cancellation()); assertEquals(1, opens.get()); assertTrue(fake.requests.isEmpty());
        adapter.close(); adapter.close(); assertEquals(1, fake.closes.get());
        assertThrows(IOException.class, () -> adapter.poll(new Cancellation())); assertTrue(fake.requests.isEmpty());
    }
    @Test void gatePrecedesPortQueriesAndReadingsReachEngineFields() throws Exception {
        var fake = new Fake(2);
        try (var adapter = factory(fake).connect(new Cancellation())) {
            var sample = adapter.poll(new Cancellation());
            assertEquals(List.of(OID_VERSION, MODEL, FIRMWARE, SERIAL), fake.requests.getFirst());
            assertEquals(4, fake.requests.size()); assertEquals("fixture", sample.identityQuality());
            assertEquals(true, sample.fields().get("qualification.telemetryAllowed").value());
            assertEquals("up", sample.fields().get("slot.1.port.1.link").value());
            assertEquals("down", sample.fields().get("slot.1.port.2.link").value());
            assertEquals(1000, sample.fields().get("slot.1.linkSpeedMbps").value());
            assertEquals("Mbps", sample.fields().get("slot.1.linkSpeedMbps").unit());
            assertEquals("unknown", sample.fields().get("slot.1.port.1.backupReady").quality());
            assertNull(sample.fields().get("slot.1.port.1.backupReady").value());
            assertEquals("undocumented_enum", sample.fields().get("slot.1.port.1.backupLink").reasonCode());
            assertEquals("MX40 Pro", sample.identity().model()); assertEquals("V1.5.0", sample.identity().firmware());
            assertEquals(2, adapter.ports().size()); var port = adapter.ports().getFirst();
            assertEquals("LED_DATA", port.role()); assertEquals("slot.1.port.1.receivingCards", port.metrics().get("receiverCount"));
            assertEquals("unknown", sample.fields().get(port.metrics().get("backupActive")).quality());
            assertEquals("unknown", sample.fields().get(port.metrics().get("backupRole")).quality());
            int calls = fake.requests.size(); for (int i = 0; i < 50; i++) adapter.ports(); assertEquals(calls, fake.requests.size());
            assertThrows(UnsupportedOperationException.class, () -> adapter.ports().clear());
        }
    }
    @ParameterizedTest @ValueSource(ints = {0, 1, 2, 3})
    void anyIdentityMismatchStopsBeforeSlotAndTelemetry(int index) throws Exception {
        var fake = new Fake(2); String oid = List.of(OID_VERSION, MODEL, FIRMWARE, SERIAL).get(index);
        fake.values.put(oid, string("other"));
        try (var adapter = factory(fake).connect(new Cancellation())) {
            var sample = adapter.poll(new Cancellation());
            assertEquals(1, fake.requests.size()); assertEquals(false, sample.fields().get("qualification.telemetryAllowed").value());
            assertEquals("unknown", sample.fields().get("slot.1.portCount").quality());
            assertFalse(sample.fields().containsKey("slot.1.port.1.link"));
        }
    }
    @Test void gateRunsEveryCycleAndRemovesFormerPortValues() throws Exception {
        var fake = new Fake(1);
        try (var adapter = factory(fake).connect(new Cancellation())) {
            assertTrue(adapter.poll(new Cancellation()).fields().containsKey("slot.1.port.1.link"));
            fake.values.put(FIRMWARE, string("V1.6.0")); fake.requests.clear();
            var blocked = adapter.poll(new Cancellation()); assertEquals(1, fake.requests.size());
            assertFalse(blocked.fields().containsKey("slot.1.port.1.link"));
            assertEquals("identity.firmware_mismatch", blocked.fields().get("qualification.reason").value());
            assertTrue(adapter.ports().isEmpty()); assertEquals("V1.6.0", blocked.identity().firmware());
        }
    }
    @Test void missingOrWrongTypedIdentityCannotQualify() throws Exception {
        var fake = new Fake(1); fake.values.remove(SERIAL);
        try (var adapter = factory(fake).connect(new Cancellation())) {
            assertEquals(false, adapter.poll(new Cancellation()).fields().get("qualification.telemetryAllowed").value());
            fake.values.put(SERIAL, integer("123"));
            assertEquals("unknown", adapter.poll(new Cancellation()).fields().get("identity.serial").quality());
        }
    }
    @ParameterizedTest @ValueSource(strings = {"missing", "many_slots", "disconnected", "overflow"})
    void uncertainSlotTopologyStopsBeforePortQueries(String scenario) throws Exception {
        var fake = new Fake(1);
        switch (scenario) {
            case "missing" -> fake.values.remove(SLOT_LINK);
            case "many_slots" -> fake.values.put(SLOT_COUNT, integer("2"));
            case "disconnected" -> fake.values.put(SLOT_LINK, counter("1"));
            case "overflow" -> fake.values.put(SLOT_LINK, counter("18446744073709551616"));
        }
        try (var adapter = factory(fake).connect(new Cancellation())) {
            assertEquals(false, adapter.poll(new Cancellation()).fields().get("qualification.telemetryAllowed").value());
            assertEquals(2, fake.requests.size());
        }
    }
    @Test void unsigned64AndMaximumCountUseBoundedGetBatches() throws Exception {
        var fake = new Fake(64); fake.values.put(OUTPUT + ".3", counter("18446744073709551615"));
        try (var adapter = factory(fake).connect(new Cancellation())) {
            var sample = adapter.poll(new Cancellation()); assertEquals(11, fake.requests.size());
            assertEquals("down", sample.fields().get("slot.1.port.64.link").value());
            assertEquals(12, sample.fields().get("slot.1.port.64.receivingCards").value());
            assertTrue(sample.fields().size() <= 1024);
        }
    }
    @ParameterizedTest @ValueSource(strings = {"65", "-1", "not-int"})
    void invalidCountDoesNotDriveAnUnboundedWalk(String value) throws Exception {
        var fake = new Fake(1); fake.values.put(OUTPUT + ".1", integer(value));
        try (var adapter = factory(fake).connect(new Cancellation())) {
            var sample = adapter.poll(new Cancellation()); assertEquals(3, fake.requests.size());
            assertEquals("unknown", sample.fields().get("slot.1.portCount").quality());
        }
    }
    @Test void wrongNumericTypeAndSnmpExceptionsStayUnknownWithReasons() throws Exception {
        var fake = new Fake(1); fake.values.put(OUTPUT + ".3", string("0")); fake.values.remove(OUTPUT + ".4.1.1");
        try (var adapter = factory(fake).connect(new Cancellation())) {
            var sample = adapter.poll(new Cancellation());
            assertEquals("snmp_type_mismatch", sample.fields().get("slot.1.port.1.link").reasonCode());
            assertEquals("snmp_exception_129", sample.fields().get("slot.1.port.1.receivingCards").reasonCode());
        }
    }
    @Test void cancellationAndDeadlineStopAdditionalRequests() throws Exception {
        var fake = new Fake(2); var time = new AtomicLong();
        fake.beforeRead = () -> time.addAndGet(TimeUnit.MILLISECONDS.toNanos(600));
        var factory = new CoexAdapterFactory(configuration(), allowed -> fake, time::get);
        try (var adapter = factory.connect(new Cancellation())) {
            assertEquals("coex_cycle_deadline", assertThrows(IOException.class, () -> adapter.poll(new Cancellation())).getMessage());
            assertEquals(2, fake.requests.size());
            var cancelled = new Cancellation(); cancelled.cancel();
            assertThrows(InterruptedException.class, () -> adapter.poll(cancelled)); assertEquals(2, fake.requests.size());
        }
    }
    @Test void cancelledConnectClosesTheNewClient() {
        var fake = new Fake(1); var cancellation = new Cancellation();
        var factory = new CoexAdapterFactory(configuration(), allowed -> { cancellation.cancel(); return fake; });
        assertThrows(InterruptedException.class, () -> factory.connect(cancellation)); assertEquals(1, fake.closes.get());
    }
    @Test void concurrentPollCannotInterleaveBatches() throws Exception {
        var fake = new Fake(1); var entered = new CountDownLatch(1); var release = new CountDownLatch(1);
        fake.beforeRead = () -> { entered.countDown(); try { assertTrue(release.await(2, TimeUnit.SECONDS)); } catch (InterruptedException e) { throw new RuntimeException(e); } };
        try (var adapter = factory(fake).connect(new Cancellation()); var executor = Executors.newSingleThreadExecutor()) {
            var future = executor.submit(() -> adapter.poll(new Cancellation()));
            try { assertTrue(entered.await(2, TimeUnit.SECONDS)); assertThrows(IllegalStateException.class, () -> adapter.poll(new Cancellation())); }
            finally { release.countDown(); }
            assertNotNull(future.get(2, TimeUnit.SECONDS));
        }
    }
    @Test void engineUsesItsCacheAndStopsTheAdapter() throws Exception {
        var fake = new Fake(2); var updated = new CountDownLatch(1);
        try (var engine = new EngineRuntime(Clock.systemUTC(), System::nanoTime, 60_000, 2000)) {
            engine.subscribe(() -> { if (!((List<?>) engine.snapshot().get("devices")).isEmpty()) updated.countDown(); });
            engine.start(factory(fake)); assertTrue(updated.await(2, TimeUnit.SECONDS));
            int calls = fake.requests.size();
            for (int i = 0; i < 50; i++) engine.snapshot();
            assertEquals(calls, fake.requests.size()); assertEquals("simulation", engine.status().get("sourceKind"));
            var device = (Map<?,?>) ((List<?>) engine.snapshot().get("devices")).getFirst();
            assertEquals("V1.5.0", device.get("firmware")); assertEquals(2, ((List<?>) device.get("ports")).size());
            var field = (Map<?,?>) ((Map<?,?>) device.get("fields")).get("slot.1.port.1.link");
            assertEquals("V1.5.0", ((Map<?,?>) field.get("source")).get("firmware"));
            engine.stop(); assertEquals(1, fake.closes.get()); assertEquals("READY_IDLE", engine.status().get("state"));
        }
    }
    @Test void outOfDocumentScopeIsRejectedBeforeConnection() {
        assertThrows(IllegalArgumentException.class, () -> new Configuration("x", "MCTRL4K", "V1.5.0", "oid", "serial", true));
        assertThrows(IllegalArgumentException.class, () -> new Configuration("x", "MX6000 Pro", "V1.5.0", "oid", "serial", true));
        assertThrows(IllegalArgumentException.class, () -> new Configuration("x", "MX40 Pro", "V1.6.0", "oid", "serial", true));
        assertThrows(IllegalArgumentException.class, () -> new Configuration("x", "MX40 Pro", "V1.5.0", "", "serial", true));
    }
    @Test void profilePinsExpectedIdentityWithoutClaimingHardwareEvidence() {
        var fake = new Fake(1); var profile = factory(fake).profile();
        assertEquals("fixture", profile.evidence()); assertEquals(java.util.Set.of("MX40 Pro"), profile.models());
        assertEquals(java.util.Set.of("V1.5.0"), profile.firmwareVersions()); assertTrue(fake.requests.isEmpty());
        var config = new Configuration("real:logical", "MX40 Pro", "V1.5.0", "explicit", "explicit", false);
        var factory = new CoexAdapterFactory(config, allowed -> { throw new AssertionError("No connection expected"); });
        assertEquals("documented", factory.profile().evidence());
    }
    @Test void missingOrMalformedReportedIdentityIsNeverReplacedByConfiguredText() throws Exception {
        for (String value : List.of("x".repeat(129), "bad\nversion")) {
            var fake = new Fake(1); fake.values.put(FIRMWARE, string(value));
            try (var adapter = factory(fake).connect(new Cancellation())) {
                var sample = adapter.poll(new Cancellation()); assertNull(sample.identity().firmware()); assertTrue(adapter.ports().isEmpty());
            }
        }
    }
    @Test void engineRejectsChangedFirmwareAndKeepsPreviousValuesStale() throws Exception {
        var fake = new Fake(1); var change = new java.util.concurrent.atomic.AtomicBoolean();
        fake.beforeRead = () -> { if (change.get()) fake.values.put(FIRMWARE, string("V1.6.0")); };
        var ready = new CountDownLatch(1); var rejected = new CountDownLatch(1);
        try (var engine = new EngineRuntime(Clock.systemUTC(), System::nanoTime, 20, 2000)) {
            engine.subscribe(() -> {
                if (!((List<?>) engine.snapshot().get("devices")).isEmpty()) ready.countDown();
                if ("adapter_profile_mismatch".equals(engine.status().get("error"))) rejected.countDown();
            });
            engine.start(factory(fake)); assertTrue(ready.await(2, TimeUnit.SECONDS)); change.set(true); assertTrue(rejected.await(2, TimeUnit.SECONDS));
            var device = (Map<?,?>) ((List<?>) engine.snapshot().get("devices")).getFirst();
            assertEquals("V1.5.0", device.get("firmware")); assertEquals("offline", device.get("connection"));
            var link = (Map<?,?>) ((Map<?,?>) device.get("fields")).get("slot.1.port.1.link"); assertEquals("stale", link.get("quality"));
            assertEquals(1, ((List<?>) device.get("ports")).size());
        }
    }
}
