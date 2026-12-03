package com.vjstb.ledscheme.devicecoexadapter;

import com.vjstb.ledscheme.devicecoex.CoexDecoder;
import com.vjstb.ledscheme.deviceengine.spi.DeviceAdapterFactory;
import com.vjstb.ledscheme.devicesnmp.SnmpGetClient;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.LongSupplier;
import java.util.function.Supplier;
import org.snmp4j.smi.SMIConstants;

/** Explicitly configured read-only COEX bridge. No default provider, discovery, writes or automatic connection. */
public final class CoexAdapterFactory implements DeviceAdapterFactory {
    public static final String OID_VERSION = "1.3.6.1.4.1.319.10.1";
    public static final String MODEL = "1.3.6.1.4.1.319.10.10.1.2";
    public static final String FIRMWARE = "1.3.6.1.4.1.319.10.10.1.3";
    public static final String SERIAL = "1.3.6.1.4.1.319.10.10.1.6";
    public static final String SLOT_COUNT = "1.3.6.1.4.1.319.10.10.30.1";
    public static final String SLOT_LINK = "1.3.6.1.4.1.319.10.10.30.2";
    private static final String OUTPUT = "1.3.6.1.4.1.319.10.10.30.5.1";
    private static final List<String> IDENTITY = List.of(OID_VERSION, MODEL, FIRMWARE, SERIAL);
    private static final Set<String> SINGLE_CARD_MODELS = Set.of("MX40 Pro", "MX30", "MX20", "KU20", "CX40 Pro");
    private static final long CYCLE_BUDGET_NANOS = TimeUnit.MILLISECONDS.toNanos(1000);

    /** Expected OID version and serial must come from explicit qualification; no undocumented defaults. */
    public record Configuration(String deviceId, String model, String firmware, String oidVersion, String serial, boolean simulation) {
        public Configuration {
            for (String value : new String[]{deviceId, model, firmware, oidVersion, serial})
                if (value == null || value.isBlank() || value.length() > 256) throw new IllegalArgumentException("Explicit bounded identity required");
            if (!SINGLE_CARD_MODELS.contains(model) || !Set.of("1.5.0", "V1.5.0").contains(firmware))
                throw new IllegalArgumentException("Only the documented single-card V1.5.0 scope is implemented");
        }
    }
    public interface Client extends AutoCloseable {
        Map<String, SnmpGetClient.Value> get(List<String> oids) throws Exception;
        @Override void close() throws Exception;
    }
    @FunctionalInterface public interface Connector { Client open(Set<String> allowedOids) throws Exception; }
    private final Configuration configuration;
    private final Connector connector;
    private final LongSupplier nanoTime;

    public CoexAdapterFactory(Configuration configuration, Connector connector) { this(configuration, connector, System::nanoTime); }
    CoexAdapterFactory(Configuration configuration, Connector connector, LongSupplier nanoTime) {
        this.configuration = Objects.requireNonNull(configuration); this.connector = Objects.requireNonNull(connector); this.nanoTime = Objects.requireNonNull(nanoTime);
    }
    /** Credential supplier returns a fresh disposable byte array; it is cleared after the client copies it. */
    public static Connector snmp(InetSocketAddress endpoint, Supplier<byte[]> community, int timeoutMs) {
        Objects.requireNonNull(endpoint); Objects.requireNonNull(community);
        if (timeoutMs < 50 || timeoutMs > 200) throw new IllegalArgumentException("Bridge request timeout must be 50..200 ms");
        return allowed -> {
            byte[] secret = Objects.requireNonNull(community.get(), "Explicit community required");
            SnmpGetClient client;
            try { client = new SnmpGetClient(endpoint, secret, timeoutMs, allowed); }
            finally { Arrays.fill(secret, (byte) 0); }
            return new Client() {
                public Map<String, SnmpGetClient.Value> get(List<String> oids) throws Exception { return client.get(oids); }
                public void close() throws Exception { client.close(); }
            };
        };
    }
    public String id() { return "coex-snmp"; }
    public String sourceKind() { return configuration.simulation() ? "simulation" : "device"; }
    public Profile profile() { return new Profile("novastar-coex-snmp", "1.5.0", configuration.simulation() ? "fixture" : "documented",
            Set.of(configuration.model()), Set.of(configuration.firmware())); }
    public Set<String> capabilities() { return Set.of("telemetry.port.link", "telemetry.receivingCards", "telemetry.backup.operatingState"); }
    public static Set<String> allowedOids() {
        var oids = new LinkedHashSet<>(IDENTITY); oids.add(SLOT_COUNT); oids.add(SLOT_LINK);
        oids.addAll(List.of(OUTPUT + ".1", OUTPUT + ".2", OUTPUT + ".3"));
        for (int port = 1; port <= 64; port++) oids.addAll(portOids(port));
        return Set.copyOf(oids);
    }
    private static List<String> portOids(int port) {
        String base = OUTPUT + ".4." + port;
        return List.of(base + ".1", base + ".3.1", base + ".3.2", base + ".3.3");
    }
    public Adapter connect(Cancellation cancellation) throws Exception {
        cancellation.check(); Client client = connector.open(allowedOids());
        try { cancellation.check(); return new Connected(client); }
        catch (Exception failure) { try { client.close(); } catch (Exception close) { failure.addSuppressed(close); } throw failure; }
    }

    private final class Connected implements Adapter {
        private final Client client;
        private final AtomicBoolean closed = new AtomicBoolean(), busy = new AtomicBoolean();
        private volatile List<Port> ports = List.of();
        Connected(Client client) { this.client = Objects.requireNonNull(client); }
        public Sample poll(Cancellation cancellation) throws Exception {
            if (!busy.compareAndSet(false, true)) throw new IllegalStateException("COEX poll already in progress");
            try {
                ports = List.of();
                long started = nanoTime.getAsLong();
                var fields = new LinkedHashMap<String, Field>();
                var identity = read(IDENTITY, cancellation, started);
                String[] keys = {"identity.oidVersion", "identity.model", "identity.firmware", "identity.serial"};
                String[] expected = {configuration.oidVersion(), configuration.model(), configuration.firmware(), configuration.serial()};
                String gate = null;
                for (int i = 0; i < IDENTITY.size(); i++) {
                    String actual = typed(identity.get(IDENTITY.get(i)), SMIConstants.SYNTAX_OCTET_STRING);
                    fields.put(keys[i], actual == null ? unknown("identity_unavailable") : observed(actual, null));
                    if (gate == null && !expected[i].equals(actual)) gate = keys[i] + "_mismatch";
                }
                if (gate != null) return blocked(fields, gate);
                var slot = read(List.of(SLOT_COUNT, SLOT_LINK), cancellation, started);
                String slotCount = typed(slot.get(SLOT_COUNT), SMIConstants.SYNTAX_INTEGER);
                String slotBits = typed(slot.get(SLOT_LINK), SMIConstants.SYNTAX_COUNTER64);
                if (!"1".equals(slotCount) || slotBits == null || !slotBits.matches("[0-9]{1,20}"))
                    return blocked(fields, "slot_topology_unknown");
                var bits = new java.math.BigInteger(slotBits);
                if (bits.bitLength() > 64) return blocked(fields, "slot_topology_unknown");
                fields.put("slot.1.connection", observed(bits.testBit(0) ? "down" : "up", null));
                if (bits.testBit(0)) return blocked(fields, "slot_disconnected");

                var values = new LinkedHashMap<String, String>();
                var reasons = new LinkedHashMap<String, String>();
                accumulate(read(List.of(OUTPUT + ".1", OUTPUT + ".2", OUTPUT + ".3"), cancellation, started), values, reasons);
                var first = CoexDecoder.decode(1, values);
                var count = first.get("slot.1.portCount");
                if (count.quality() == CoexDecoder.Quality.OBSERVED) {
                    var requests = new ArrayList<String>();
                    for (int port = 1; port <= (Integer) count.value(); port++) requests.addAll(portOids(port));
                    for (int i = 0; i < requests.size(); i += 32)
                        accumulate(read(requests.subList(i, Math.min(i + 32, requests.size())), cancellation, started), values, reasons);
                }
                check(cancellation, started);
                fields.put("qualification.telemetryAllowed", observed(true, null));
                for (var entry : CoexDecoder.decode(1, values).entrySet()) {
                    var value = entry.getValue();
                    String reason = value.reason();
                    if (value.sourceOid() != null && reasons.containsKey(value.sourceOid())) reason = reasons.get(value.sourceOid());
                    fields.put(entry.getKey(), value.quality() == CoexDecoder.Quality.OBSERVED
                            ? observed(value.value(), entry.getKey().endsWith("Mbps") ? "Mbps" : null) : unknown(reason));
                }
                var descriptors = new ArrayList<Port>();
                if (count.quality() == CoexDecoder.Quality.OBSERVED) for (int port = 1; port <= (Integer) count.value(); port++) {
                    String prefix = "slot.1.port." + port;
                    // Raw backup index/state are diagnostic facts, not a proven
                    // role/pair/activation signal. Preserve that distinction.
                    fields.put(prefix + ".backupRole", unknown("role_not_reported"));
                    fields.put(prefix + ".backupFor", unknown("pair_not_qualified"));
                    fields.put(prefix + ".backupActive", unknown("active_not_derivable"));
                    descriptors.add(new Port(prefix, "LED " + port, "LED_DATA", Map.of(
                            "link", prefix + ".link", "receiverCount", prefix + ".receivingCards",
                            "backupReady", prefix + ".backupReady", "backupActive", prefix + ".backupActive",
                            "backupRole", prefix + ".backupRole", "backupFor", prefix + ".backupFor",
                            "backupOperatingState", prefix + ".backupOperatingState", "backupPortIndex", prefix + ".backupPortIndex")));
                }
                var sample = sample(fields); ports = DeviceAdapterFactory.validatePorts(descriptors, fields); return sample;
            } finally { busy.set(false); }
        }
        private Map<String, SnmpGetClient.Value> read(List<String> oids, Cancellation c, long started) throws Exception {
            check(c, started);
            var result = client.get(List.copyOf(oids));
            check(c, started);
            if (!result.keySet().equals(Set.copyOf(oids))) throw new IOException("coex_response_shape");
            return result;
        }
        private void check(Cancellation c, long started) throws Exception {
            c.check(); if (closed.get()) throw new IOException("coex_closed");
            if (nanoTime.getAsLong() - started > CYCLE_BUDGET_NANOS) throw new IOException("coex_cycle_deadline");
        }
        public List<Port> ports() { return ports; }
        public void close() throws Exception { if (closed.compareAndSet(false, true)) { ports = List.of(); client.close(); } }
    }
    private static String typed(SnmpGetClient.Value value, int syntax) {
        return value != null && value.available() && value.syntax() == syntax ? value.text() : null;
    }
    private static void accumulate(Map<String, SnmpGetClient.Value> incoming, Map<String, String> values, Map<String, String> reasons) {
        incoming.forEach((oid, value) -> {
            int syntax = oid.equals(OUTPUT + ".3") ? SMIConstants.SYNTAX_COUNTER64 : SMIConstants.SYNTAX_INTEGER;
            String text = typed(value, syntax);
            if (text != null) values.put(oid, text);
            else reasons.put(oid, value != null && !value.available() ? value.reason() : "snmp_type_mismatch");
        });
    }
    private Sample blocked(Map<String, Field> fields, String reason) {
        fields.put("qualification.telemetryAllowed", observed(false, null));
        fields.put("qualification.reason", observed(reason, null));
        fields.put("slot.1.portCount", unknown(reason)); fields.put("slot.1.linkSpeedMbps", unknown(reason));
        return sample(fields);
    }
    private Sample sample(Map<String, Field> fields) {
        return new Sample(configuration.deviceId(), configuration.simulation() ? "fixture" : "provisional", fields,
                new Identity(identityText(fields.get("identity.model")), identityText(fields.get("identity.firmware"))));
    }
    private static String identityText(Field field) {
        if (field == null || !field.quality().equals("observed") || !(field.value() instanceof String value)
                || value.isBlank() || value.length() > 128 || value.chars().anyMatch(Character::isISOControl)) return null;
        return value;
    }
    private static Field observed(Object value, String unit) { return new Field(value, unit, "observed", 1000, null, null); }
    private static Field unknown(String reason) { return new Field(null, null, "unknown", 1000, reason == null || reason.isBlank() ? "unavailable" : reason, null); }
}
