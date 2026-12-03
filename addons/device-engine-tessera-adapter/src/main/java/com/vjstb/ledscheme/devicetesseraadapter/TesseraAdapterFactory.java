package com.vjstb.ledscheme.devicetesseraadapter;

import com.vjstb.ledscheme.deviceengine.spi.DeviceAdapterFactory;
import com.vjstb.ledscheme.devicetessera.*;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.util.*;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.LongSupplier;
import static com.vjstb.ledscheme.devicetessera.TesseraContract.Field.*;

/** Small explicitly selected sensor set, no auto-discovery/provider/UI registration.
 * Every cycle checks real identity before sensors. A known mismatch latches this
 * session closed to further requests until the owner explicitly reconnects it. */
public final class TesseraAdapterFactory implements DeviceAdapterFactory {
    private static final long CYCLE_NANOS = TimeUnit.SECONDS.toNanos(1);
    private static final List<TesseraContract.Field> IDENTITY = List.of(PROCESSOR_TYPE, SOFTWARE, SERIAL_NUMBER);
    public record Configuration(String deviceId, String model, String firmware, String serial,
                                List<TesseraContract.Field> fields, long ttlMs, boolean simulation) {
        public Configuration {
            for (String value : new String[]{deviceId, model, firmware, serial})
                if (value == null || value.isBlank() || value.length() > 128 || value.chars().anyMatch(Character::isISOControl))
                    throw new IllegalArgumentException("explicit_identity_required");
            var profile = TesseraContract.forProfile(model, firmware);
            fields = List.copyOf(fields);
            if (fields.size() > 6 || new HashSet<>(fields).size() != fields.size() || ttlMs < 1000 || ttlMs > 60_000)
                throw new IllegalArgumentException("bounded_sensor_selection_required");
            for (var field : fields) if (IDENTITY.contains(field) || !profile.fields().contains(field))
                throw new IllegalArgumentException("sensor_not_qualified");
        }
    }
    public interface Client extends AutoCloseable {
        TesseraDecoder.Reading read(TesseraContract.Field field, int timeoutMs) throws Exception;
        @Override void close() throws Exception;
    }
    @FunctionalInterface public interface Connector { Client open(TesseraContract contract) throws Exception; }
    private final Configuration configuration;
    private final Connector connector;
    private final LongSupplier nanoTime;
    public TesseraAdapterFactory(Configuration configuration, Connector connector) { this(configuration, connector, System::nanoTime); }
    TesseraAdapterFactory(Configuration configuration, Connector connector, LongSupplier nanoTime) {
        this.configuration = Objects.requireNonNull(configuration); this.connector = Objects.requireNonNull(connector); this.nanoTime = Objects.requireNonNull(nanoTime);
    }
    public static Connector http(InetSocketAddress endpoint) {
        Objects.requireNonNull(endpoint);
        return contract -> {
            var http = new TesseraHttpClient(endpoint, contract);
            return new Client() {
                public TesseraDecoder.Reading read(TesseraContract.Field field, int timeoutMs) throws Exception { return http.read(field, timeoutMs); }
                public void close() throws Exception { http.close(); }
            };
        };
    }
    public String id() { return "brompton-tessera"; }
    public String sourceKind() { return configuration.simulation() ? "simulation" : "device"; }
    public Profile profile() { return new Profile("tessera-http", "3.5.2-r2", configuration.simulation() ? "fixture" : "documented",
            Set.of(configuration.model()), Set.of(configuration.firmware())); }
    public Set<String> capabilities() {
        var caps = new HashSet<>(Set.of("telemetry.identity"));
        if (configuration.fields().stream().anyMatch(f -> f.type() == TesseraContract.Type.TEMPERATURE)) caps.add("telemetry.temperature");
        if (configuration.fields().stream().anyMatch(f -> f.type() == TesseraContract.Type.RPM || f.type() == TesseraContract.Type.BOOLEAN)) caps.add("telemetry.fan");
        return Set.copyOf(caps);
    }
    public Adapter connect(Cancellation cancellation) throws Exception {
        cancellation.check(); var client = connector.open(TesseraContract.forProfile(configuration.model(), configuration.firmware()));
        try { cancellation.check(); return new Connected(Objects.requireNonNull(client)); }
        catch (Exception failure) { if (client != null) try { client.close(); } catch (Exception close) { failure.addSuppressed(close); } throw failure; }
    }
    private final class Connected implements Adapter {
        private final Client client;
        private final AtomicBoolean closed = new AtomicBoolean(), busy = new AtomicBoolean();
        private volatile boolean identityRejected;
        Connected(Client client) { this.client = client; }
        public Sample poll(Cancellation cancellation) throws Exception {
            if (!busy.compareAndSet(false, true)) throw new IOException("tessera_poll_in_progress");
            try {
                long started = nanoTime.getAsLong(); check(cancellation, started);
                var fields = new LinkedHashMap<String, Field>();
                var actualIdentity = new ArrayList<String>();
                var expected = List.of(configuration.model(), configuration.firmware(), configuration.serial());
                for (int i = 0; i < IDENTITY.size(); i++) {
                    var reading = read(IDENTITY.get(i), cancellation, started);
                    if (reading.quality() != TesseraDecoder.Quality.OBSERVED || !(reading.value() instanceof String actual))
                        throw new IOException("tessera_identity_" + reason(reading));
                    if (!expected.get(i).equals(actual)) { identityRejected = true; throw new IOException("tessera_identity_changed"); }
                    actualIdentity.add(actual); fields.put(metricId(reading.field()), field(reading));
                }
                for (var sensor : configuration.fields()) {
                    var reading = read(sensor, cancellation, started); fields.put(metricId(sensor), field(reading));
                }
                check(cancellation, started);
                return new Sample(configuration.deviceId(), configuration.simulation() ? "fixture" : "provisional", fields,
                        new Identity(actualIdentity.get(0), actualIdentity.get(1)));
            } finally { busy.set(false); }
        }
        private TesseraDecoder.Reading read(TesseraContract.Field field, Cancellation cancellation, long started) throws Exception {
            check(cancellation, started);
            long remaining = TimeUnit.NANOSECONDS.toMillis(CYCLE_NANOS - (nanoTime.getAsLong() - started));
            if (remaining < 1) throw new IOException("tessera_cycle_deadline");
            var reading = client.read(field, (int) Math.min(250, remaining)); check(cancellation, started);
            if (reading == null || reading.field() != field) throw new IOException("tessera_response_field_mismatch");
            return reading;
        }
        private void check(Cancellation cancellation, long started) throws Exception {
            cancellation.check();
            if (closed.get()) throw new IOException("tessera_closed");
            if (identityRejected) throw new IOException("tessera_identity_changed");
            if (nanoTime.getAsLong() - started >= CYCLE_NANOS) throw new IOException("tessera_cycle_deadline");
        }
        public void close() throws Exception { if (closed.compareAndSet(false, true)) client.close(); }
    }
    private Field field(TesseraDecoder.Reading reading) {
        String quality = reading.quality().name().toLowerCase(Locale.ROOT);
        String reason = reading.quality() == TesseraDecoder.Quality.OBSERVED ? null : "tessera_" + reason(reading);
        String unit = reading.field().unit();
        return new Field(reading.value(), unit.isEmpty() ? null : unit, quality, configuration.ttlMs(), reason, null);
    }
    private static String reason(TesseraDecoder.Reading reading) {
        return (reading.httpStatus() == 200 ? "" : "http_" + reading.httpStatus() + "_")
                + (reading.protocolError() == null ? reading.reason() : reading.protocolError().name().toLowerCase(Locale.ROOT));
    }
    /** Stable telemetry keys; fan activation is intentionally not called health. */
    public static String metricId(TesseraContract.Field field) {
        return switch (field) {
            case PROCESSOR_TYPE -> "identity.model";
            case SOFTWARE -> "identity.firmware";
            case SERIAL_NUMBER -> "identity.serial";
            default -> field.target().substring("/api/".length()).replace('/', '.').replace('-', '_').replace(".status", ".active");
        };
    }
}
