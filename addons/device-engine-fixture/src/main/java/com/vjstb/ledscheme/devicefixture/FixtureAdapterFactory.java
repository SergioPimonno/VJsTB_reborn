package com.vjstb.ledscheme.devicefixture;

import com.vjstb.ledscheme.deviceengine.spi.DeviceAdapterFactory;
import java.util.LinkedHashMap;
import java.util.Set;
import java.util.Map;
import java.util.List;

/** No sockets, native libraries or device writes. Every value is explicitly simulated. */
public final class FixtureAdapterFactory implements DeviceAdapterFactory {
    public String id() { return "fixture-adapter"; }
    public String sourceKind() { return "simulation"; }
    public Set<String> capabilities() { return Set.of("simulation", "telemetry.port.link", "telemetry.backup.ready"); }
    public Adapter connect(Cancellation cancellation) throws Exception {
        cancellation.check();
        return new Adapter() {
            private int tick; private boolean closed;
            public Sample poll(Cancellation cancellation) throws Exception {
                cancellation.check(); if (closed) throw new IllegalStateException("Fixture closed");
                tick++;
                int phase = tick % 16;
                if (phase >= 5 && phase <= 7) throw new java.io.IOException("Simulated management link loss");
                var fields = new LinkedHashMap<String, Field>();
                fields.put("port.1.link", new Field("up", null, "observed", 1000, "fixture_value", null));
                fields.put("port.1.backupReady", new Field(false, null, "observed", 1000, "fixture_value", null));
                fields.put("port.1.traffic", new Field(null, "packets/s", "unknown", 1000, "not_in_fixture", null));
                fields.put("port.2.link", new Field(null, null, "unsupported", 0, "not_supported_by_fixture", null));
                fields.put("simulation.tick", new Field(tick, null, "observed", 1000, "fixture_value", null));
                fields.put("port.1.backupActive", new Field(null, null, "unknown", 1000, "not_in_fixture", null));
                fields.put("port.1.receiverCount", new Field(0, "cards", "observed", 1000, "fixture_value", null));
                fields.put("port.1.backupRole", new Field("primary", null, "observed", 1000, "fixture_value", null));
                fields.put("port.2.backupRole", new Field("backup", null, "observed", 1000, "fixture_value", null));
                fields.put("port.2.backupFor", new Field("led-1", null, "observed", 1000, "fixture_value", null));
                return new Sample("sim:fixture:controller-1", "fixture", fields);
            }
            public List<Port> ports() { return List.of(
                        new Port("led-1", "LED 1", "LED_DATA", Map.of("link", "port.1.link", "traffic", "port.1.traffic",
                                "backupReady", "port.1.backupReady", "backupActive", "port.1.backupActive", "receiverCount", "port.1.receiverCount", "backupRole", "port.1.backupRole")),
                        new Port("led-2", "LED 2", "LED_DATA", Map.of("link", "port.2.link", "backupRole", "port.2.backupRole", "backupFor", "port.2.backupFor")),
                        new Port("control", "Управление", "CONTROL", Map.of())); }
            public void close() { closed = true; }
        };
    }
}
