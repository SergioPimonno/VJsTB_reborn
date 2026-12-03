package com.vjstb.ledscheme.devicedisguise;

import com.fasterxml.jackson.core.*;
import com.fasterxml.jackson.databind.*;
import java.io.IOException;
import java.math.BigDecimal;
import java.nio.ByteBuffer;
import java.nio.charset.*;
import java.util.*;

/** Pure state for one WebSocket connection owner, with shared local consumers.
 * No socket, timer, Python evaluation or arbitrary expression input. The owner
 * must send drained commands in order and close its socket on close()/failure.
 * Reconnect requires opened(), which invalidates every prior subscription ID. */
public final class DisguiseLiveState implements AutoCloseable {
    public static final String PATH = "/api/session/liveupdate";
    public static final int MAX_BYTES = 65_536;
    public enum Preset {
        FPS("fps", "Actual", "FPS"), CPU("CPU", "Total", null), GPU("GPUProfiler", "Total", null),
        GPU_MEMORY("GPUMemory", "Usage(MB)", "MB"), PROCESS_MEMORY("ProcessMemory", "Usage (MB)", "MB");
        private final String objectPath, propertyPath, unit;
        Preset(String monitor, String series, String unit) {
            objectPath = "subsystem:MonitoringManager.findLocalMonitor(\"" + monitor + "\")";
            propertyPath = "object.seriesAverage(\"" + series + "\", 1)"; this.unit = unit;
        }
        public String objectPath() { return objectPath; }
        public String propertyPath() { return propertyPath; }
        public String unit() { return unit; }
    }
    public enum Quality { OBSERVED, UNKNOWN, STALE }
    public record Reading(BigDecimal value, Quality quality, String reason, BigDecimal changeTimestamp,
                          BigDecimal messageTimestamp, long generation) { }
    private enum Phase { NONE, SUBSCRIBING, ACTIVE, UNSUBSCRIBING }
    private static final class Slot {
        int references; Phase phase = Phase.NONE; Long id; long requestNumber;
        Reading reading = new Reading(null, Quality.UNKNOWN, "no_value", null, null, 0);
    }
    private record Command(boolean unsubscribe, String json) { }
    private record Update(long id, BigDecimal value, String reason, BigDecimal changed, BigDecimal sent) { }
    private final EnumMap<Preset,Slot> slots = new EnumMap<>(Preset.class);
    private final List<Command> outbound = new ArrayList<>();
    private final Set<Long> knownIds = new HashSet<>();
    private final Map<Long,Update> earlyValues = new HashMap<>();
    private int leases;
    private long generation, requestSequence;
    private boolean connected, closed;
    private String error;
    private static final ObjectMapper JSON = new ObjectMapper(JsonFactory.builder()
            .streamReadConstraints(StreamReadConstraints.builder().maxNestingDepth(8).maxStringLength(1024).maxNumberLength(64).build())
            .enable(StreamReadFeature.STRICT_DUPLICATE_DETECTION).build())
            .enable(DeserializationFeature.FAIL_ON_TRAILING_TOKENS, DeserializationFeature.USE_BIG_DECIMAL_FOR_FLOATS);

    public DisguiseLiveState() { for (var preset : Preset.values()) slots.put(preset, new Slot()); }
    public synchronized AutoCloseable retain(Preset preset) {
        Objects.requireNonNull(preset); if (closed) throw new IllegalStateException("live_state_closed");
        if (leases == 32) throw new IllegalStateException("live_consumer_limit");
        leases++; var slot = slots.get(preset); slot.references++;
        if (connected && slot.phase == Phase.NONE) subscribe(preset, slot);
        return new AutoCloseable() {
            private boolean released;
            public void close() {
                synchronized (DisguiseLiveState.this) {
                    if (released) return; released = true; if (closed) return;
                    leases--; slot.references--;
                    if (slot.references == 0) {
                        stale(slot, "not_retained");
                        if (connected && slot.phase == Phase.ACTIVE) unsubscribe(slot);
                    }
                }
            }
        };
    }
    /** Call only when a new connection has actually opened. */
    public synchronized long opened() {
        if (closed || connected) throw new IllegalStateException("live_connection_state");
        generation++; connected = true; error = null; outbound.clear(); knownIds.clear(); earlyValues.clear();
        for (var entry : slots.entrySet()) {
            var slot = entry.getValue(); slot.id = null; slot.phase = Phase.NONE; stale(slot, "awaiting_initial_value");
            if (slot.references > 0) subscribe(entry.getKey(), slot);
        }
        return generation;
    }
    public synchronized void disconnected(long token) {
        if (closed || token != generation) return;
        connected = false; outbound.clear(); earlyValues.clear();
        for (var slot : slots.values()) { slot.id = null; slot.phase = Phase.NONE; stale(slot, "connection_lost"); }
    }
    public synchronized Map<Preset,Reading> snapshot() {
        var result = new EnumMap<Preset,Reading>(Preset.class);
        slots.forEach((preset,slot) -> { if (slot.references > 0) result.put(preset,slot.reading); }); return Map.copyOf(result);
    }
    public synchronized String error() { return error; }
    public synchronized boolean connected() { return connected; }
    /** Stable nonce per pending transition; unrelated frames must not extend
     * the owner's deadline for an acknowledgement that never arrived. */
    public synchronized Map<Preset,Long> pendingAcknowledgements() {
        var result = new EnumMap<Preset,Long>(Preset.class);
        slots.forEach((preset,slot) -> { if (slot.phase == Phase.SUBSCRIBING || slot.phase == Phase.UNSUBSCRIBING) result.put(preset,slot.requestNumber); });
        return Map.copyOf(result);
    }
    public synchronized List<String> drainCommands() { var result = outbound.stream().map(Command::json).toList(); outbound.clear(); return result; }

    /** False ignores a late frame from an old/closed connection before parsing it.
     * A protocol error invalidates values and requires the owner to close socket. */
    public synchronized boolean accept(long token, byte[] bytes) throws IOException {
        if (closed || !connected || token != generation) return false;
        try {
            var root = parse(bytes);
            if (!root.isObject() || root.size() != 1) throw invalid("live_message_shape");
            if (root.has("subscriptions")) subscriptions(root.get("subscriptions"));
            else if (root.has("valuesChanged")) values(root.get("valuesChanged"));
            else if (root.has("error")) throw invalid("live_server_error: " + text(root.get("error")));
            else throw invalid("live_message_not_supported");
            return true;
        } catch (IOException failure) {
            disconnected(token); error = failure.getMessage(); throw failure;
        } catch (IllegalStateException failure) {
            // A peer cannot grow our unsent queue by manufacturing acknowledgements.
            disconnected(token); error = "live_command_state"; throw invalid(error);
        }
    }
    private void subscriptions(JsonNode array) throws IOException {
        requireArray(array, 5); var incoming = new EnumMap<Preset,Long>(Preset.class); var ids = new HashSet<Long>();
        for (var node : array) {
            long id = id(node.get("id")); Preset preset = null;
            String object = text(node.get("objectPath")), property = text(node.get("propertyPath"));
            for (var candidate : Preset.values()) if (candidate.objectPath.equals(object) && candidate.propertyPath.equals(property)) preset = candidate;
            if (preset == null || incoming.put(preset,id) != null || !ids.add(id)) throw invalid("live_subscription_mapping");
            var slot = slots.get(preset);
            if (slot.phase == Phase.NONE || slot.id != null && slot.id != id || slot.phase == Phase.SUBSCRIBING && knownIds.contains(id))
                throw invalid("live_unexpected_subscription");
        }
        for (var entry : slots.entrySet()) if (entry.getValue().phase == Phase.ACTIVE && !incoming.containsKey(entry.getKey()))
            throw invalid("live_subscription_disappeared");
        int newCount = (int) incoming.values().stream().filter(id -> !knownIds.contains(id)).count();
        if (knownIds.size() + newCount > 256) throw invalid("live_id_history_limit_reconnect_required");
        for (var entry : slots.entrySet()) {
            var slot = entry.getValue(); Long id = incoming.get(entry.getKey());
            if (slot.phase == Phase.SUBSCRIBING && id != null) {
                slot.id = id; slot.phase = Phase.ACTIVE; knownIds.add(id);
                var early = earlyValues.remove(id); if (early != null && slot.references > 0) apply(slot, early);
                if (slot.references == 0) unsubscribe(slot);
            } else if (slot.phase == Phase.UNSUBSCRIBING && id == null) {
                slot.id = null; slot.phase = Phase.NONE;
                if (slot.references > 0) subscribe(entry.getKey(), slot);
            }
        }
        if (slots.values().stream().noneMatch(s -> s.phase == Phase.SUBSCRIBING)) earlyValues.clear();
    }
    private void values(JsonNode array) throws IOException {
        requireArray(array, 5); var updates = new ArrayList<Update>(); var ids = new HashSet<Long>();
        for (var node : array) {
            long id = id(node.get("id")); if (!ids.add(id)) throw invalid("live_duplicate_update");
            var changed = timestamp(node.get("changeTimestamp")); var sent = timestamp(node.get("messageTimestamp"));
            if (changed.compareTo(sent) > 0) throw invalid("live_timestamp_order");
            var value = node.get("value"); BigDecimal number = null; String reason = "missing_value";
            if (value != null && !value.isNull()) {
                reason = "invalid_value";
                if (value.isNumber()) {
                    var parsed = value.decimalValue();
                    if (parsed.signum() >= 0 && Math.abs((long)parsed.scale()) <= 1024) { number = parsed; reason = "observed"; }
                }
            }
            updates.add(new Update(id, number, reason, changed, sent));
        }
        // Validate orphan capacity before publishing any value from this frame.
        boolean waiting = slots.values().stream().anyMatch(s -> s.phase == Phase.SUBSCRIBING);
        long newOrphans = updates.stream().filter(u -> !knownIds.contains(u.id) && !earlyValues.containsKey(u.id)).count();
        if (waiting && earlyValues.size() + newOrphans > 5) throw invalid("live_unmapped_value_limit");
        for (var update : updates) {
            Slot active = slots.values().stream().filter(s -> s.id != null && s.id == update.id).findFirst().orElse(null);
            if (active != null && active.phase == Phase.ACTIVE && active.references > 0) apply(active,update);
            else if (waiting && !knownIds.contains(update.id)) {
                var old = earlyValues.get(update.id);
                if (old == null || update.sent.compareTo(old.sent) >= 0) earlyValues.put(update.id,update);
            }
        }
    }
    private void apply(Slot slot, Update update) {
        var old = slot.reading;
        if (old.generation == generation && old.messageTimestamp != null && update.sent.compareTo(old.messageTimestamp) < 0) return;
        slot.reading = new Reading(update.value, update.value == null ? Quality.UNKNOWN : Quality.OBSERVED,
                update.reason, update.changed, update.sent, generation);
    }
    private void subscribe(Preset preset, Slot slot) {
        slot.phase = Phase.SUBSCRIBING; slot.id = null; stale(slot, "awaiting_initial_value");
        send(Map.of("subscribe",Map.of("object",preset.objectPath,"properties",List.of(preset.propertyPath),
                "configuration",Map.of("updateFrequencyMs",1000))));
        slot.requestNumber = ++requestSequence;
    }
    private void unsubscribe(Slot slot) { slot.phase = Phase.UNSUBSCRIBING; send(Map.of("unsubscribe",Map.of("id",slot.id))); slot.requestNumber = ++requestSequence; }
    private void send(Map<String,?> value) {
        if (outbound.size() >= 16) throw new IllegalStateException("live_outbound_limit");
        try { outbound.add(new Command(value.containsKey("unsubscribe"), JSON.writeValueAsString(value))); } catch (JsonProcessingException impossible) { throw new IllegalStateException(impossible); }
    }
    private static void stale(Slot slot, String reason) {
        var old = slot.reading;
        slot.reading = new Reading(old.value, old.value == null ? Quality.UNKNOWN : Quality.STALE, reason, old.changeTimestamp, old.messageTimestamp, old.generation);
    }
    public synchronized void close() {
        if (closed) return; outbound.removeIf(command -> !command.unsubscribe);
        for (var slot : slots.values()) {
            if (connected && slot.phase == Phase.ACTIVE && slot.id != null) send(Map.of("unsubscribe",Map.of("id",slot.id)));
            slot.references = 0; slot.id = null; slot.phase = Phase.NONE; stale(slot,"closed");
        }
        closed = true; connected = false; leases = 0; earlyValues.clear(); knownIds.clear(); generation++;
    }
    private static JsonNode parse(byte[] bytes) throws IOException {
        if (bytes == null || bytes.length == 0 || bytes.length > MAX_BYTES) throw invalid("live_body_size");
        try {
            String text = StandardCharsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT)
                    .onUnmappableCharacter(CodingErrorAction.REPORT).decode(ByteBuffer.wrap(bytes)).toString();
            var root = JSON.readTree(text); if (root == null) throw invalid("live_invalid_json"); return root;
        } catch (CharacterCodingException | JsonProcessingException invalid) { throw invalid("live_invalid_json"); }
    }
    private static long id(JsonNode node) throws IOException {
        if (node == null || !node.isIntegralNumber() || !node.canConvertToLong() || node.longValue() < 0) throw invalid("live_invalid_id");
        return node.longValue();
    }
    private static BigDecimal timestamp(JsonNode node) throws IOException {
        if (node == null || !node.isNumber()) throw invalid("live_invalid_timestamp");
        var number = node.decimalValue();
        if (number.signum() < 0 || Math.abs((long)number.scale()) > 1024) throw invalid("live_invalid_timestamp");
        return number;
    }
    private static String text(JsonNode node) throws IOException {
        if (node == null || !node.isTextual() || node.textValue().length() > 1024 || node.textValue().chars().anyMatch(Character::isISOControl))
            throw invalid("live_invalid_text");
        String value = node.textValue();
        for (int i = 0; i < value.length(); i++) {
            char c = value.charAt(i);
            if (Character.isHighSurrogate(c)) { if (++i >= value.length() || !Character.isLowSurrogate(value.charAt(i))) throw invalid("live_invalid_text"); }
            else if (Character.isLowSurrogate(c)) throw invalid("live_invalid_text");
        }
        return value;
    }
    private static void requireArray(JsonNode node, int limit) throws IOException {
        if (node == null || !node.isArray() || node.size() > limit) throw invalid("live_array_limit");
        for (var item : node) if (!item.isObject()) throw invalid("live_item_shape");
    }
    private static IOException invalid(String reason) { return new IOException(reason); }
}
