package com.vjstb.ledscheme.devicefixture;

import com.vjstb.ledscheme.deviceengine.spi.DeviceAdapterFactory;
import java.util.LinkedHashMap;
import java.util.Set;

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
                return new Sample("sim:fixture:controller-1", "fixture", fields);
            }
            public void close() { closed = true; }
        };
    }
}
