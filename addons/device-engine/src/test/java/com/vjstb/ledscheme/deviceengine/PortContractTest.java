package com.vjstb.ledscheme.deviceengine;

import com.vjstb.ledscheme.deviceengine.spi.DeviceAdapterFactory;
import com.vjstb.ledscheme.deviceengine.spi.DeviceAdapterFactory.*;
import java.util.*;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

/** Port labels must not imply LED/control roles, or attach diagnostics to a different port. */
class PortContractTest {
    static Map<String,Field> fields() { return Map.of("ready", new Field(false, null, "observed", 1000, null, null)); }
    @Test void portMetadataIsImmutableAndValidationRejectsDuplicateOrMissingFields() {
        var metrics = new HashMap<>(Map.of("backupReady", "ready")); var port = new Port("1", "RJ45", "UNKNOWN", metrics); metrics.clear();
        assertEquals("ready", port.metrics().get("backupReady")); assertThrows(UnsupportedOperationException.class, () -> port.metrics().clear());
        assertThrows(IllegalArgumentException.class, () -> new Port("1", "RJ45", "RJ45", Map.of()));
        assertThrows(IllegalArgumentException.class, () -> DeviceAdapterFactory.validatePorts(List.of(port, port), fields()));
        assertThrows(IllegalArgumentException.class, () -> DeviceAdapterFactory.validatePorts(List.of(port), Map.of()));
        assertThrows(IllegalArgumentException.class, () -> DeviceAdapterFactory.validatePorts(Collections.nCopies(257, port), fields()));
    }
    @Test void cachePublishesExplicitRolesAndFieldReferencesWithoutExtraPolls() throws Exception {
        var calls = new AtomicInteger(); var port = new Port("p", "Port", "CONTROL", Map.of("backupReady", "ready"));
        var adapter = new Adapter() {
            public Sample poll(Cancellation c) { return new Sample("fixture:one", "fixture", fields()); }
            public List<Port> ports() { return List.of(port); }
            public void close() { }
        };
        try (var runtime = new EngineRuntime()) {
            runtime.start(EngineRuntimeTest.factory(adapter, calls)); EngineRuntimeTest.await(() -> EngineRuntimeTest.hasSample(runtime));
            var device = (Map<?,?>) ((List<?>) runtime.snapshot().get("devices")).getFirst();
            var ports = (List<?>) device.get("ports"); var value = (Map<?,?>) ports.getFirst();
            assertEquals("CONTROL", value.get("role")); assertEquals(Map.of("backupReady", "ready"), value.get("metrics"));
            assertThrows(UnsupportedOperationException.class, ports::clear); assertThrows(UnsupportedOperationException.class, value::clear);
            assertEquals(1, calls.get());
        }
    }
    @Test void legacyAdapterHasNoInventedPorts() {
        var adapter = new Adapter() { public Sample poll(Cancellation c) { return new Sample("d", "fixture", fields()); } public void close() {} };
        assertTrue(adapter.ports().isEmpty());
    }
    @Test void invalidDescriptorCannotPublishTelemetry() throws Exception {
        var turn = new AtomicInteger();
        var adapter = new Adapter() {
            public Sample poll(Cancellation c) { turn.incrementAndGet(); return new Sample("d", "fixture", fields()); }
            public List<Port> ports() { return List.of(new Port("p", "Port", "LED_DATA", Map.of("link", "missing"))); }
            public void close() {}
        };
        try (var runtime = new EngineRuntime()) {
            runtime.start(EngineRuntimeTest.factory(adapter, new AtomicInteger())); EngineRuntimeTest.await(() -> runtime.status().get("error") != null);
            assertFalse(EngineRuntimeTest.hasSample(runtime));
        }
    }
}
