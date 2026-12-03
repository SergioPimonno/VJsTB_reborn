package com.vjstb.ledscheme.devicedisguise;

import com.fasterxml.jackson.core.*;
import com.fasterxml.jackson.databind.*;
import java.math.BigDecimal;
import java.nio.ByteBuffer;
import java.nio.charset.*;
import java.util.*;

/** Pure decode of GET session/status/health. Machine UID and running-as UID are
 * distinct facts, not an IP-based identity or an inferred failover indicator.
 * Float-typed frame fields stay numbers: no fabricated integer counters/deltas. */
public final class DisguiseHealthDecoder {
    public static final int MAX_BYTES = 262_144, MAX_MACHINES = 64, MAX_STATES = 128;
    public enum Quality { OBSERVED, UNKNOWN }
    public record NumberReading(BigDecimal value, Quality quality, String reason) {
        public NumberReading {
            Objects.requireNonNull(quality); Objects.requireNonNull(reason);
            if ((quality == Quality.OBSERVED) != (value != null)) throw new IllegalArgumentException("quality_value");
        }
    }
    /** Preserve raw token even when it is unknown; never alias guide 'ok' to
     * schema 'ready'. The discrepancy requires actual version qualification. */
    public record Token(String value, Quality quality, String reason) { }
    public record MachineIdentity(String uid, String name, String hostname) { }
    public record State(String name, String detail, Token category, Token severity) { }
    public record StateList(List<State> values, Quality quality, String reason) {
        public StateList { values = List.copyOf(values); }
    }
    public record Machine(MachineIdentity machine, MachineIdentity runningAsMachine,
                          NumberReading averageFPS, NumberReading videoDroppedFrames,
                          NumberReading videoMissedFrames, StateList states) { }
    /** protobufAny is kept as opaque text. type_url is never dereferenced; no
     * base64 decoding, remote schema fetch, reflection or command execution. */
    public record Detail(String typeUrl, String value, String message) { }
    public record Status(boolean success, int httpStatus, Integer apiCode, String message, List<Detail> details, String reason) {
        public Status { details = List.copyOf(details); }
    }
    public record Result(Status status, List<Machine> machines) {
        public Result { machines = List.copyOf(machines); }
    }
    private static final Set<String> CATEGORIES = Set.of("connection", "output", "genlock", "devices");
    private static final Set<String> SEVERITIES = Set.of("ready", "warning", "error", "busy", "offline");
    private static final BigDecimal FLOAT_MAX = new BigDecimal("3.4028234663852886e38");
    private static final ObjectMapper JSON = new ObjectMapper(JsonFactory.builder()
            .streamReadConstraints(StreamReadConstraints.builder().maxNestingDepth(12).maxStringLength(4096).maxNumberLength(64).build())
            .enable(StreamReadFeature.STRICT_DUPLICATE_DETECTION).build())
            .enable(DeserializationFeature.FAIL_ON_TRAILING_TOKENS, DeserializationFeature.USE_BIG_DECIMAL_FOR_FLOATS);
    private static final class Invalid extends RuntimeException { Invalid(String reason) { super(reason); } }
    private DisguiseHealthDecoder() { }

    public static Result decode(int httpStatus, byte[] bytes) {
        if (httpStatus < 100 || httpStatus > 599) throw new IllegalArgumentException("http_status");
        if (bytes == null || bytes.length == 0) return failed(httpStatus, "empty_body");
        if (bytes.length > MAX_BYTES) return failed(httpStatus, "body_too_large");
        String text;
        try { text = StandardCharsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT)
                .onUnmappableCharacter(CodingErrorAction.REPORT).decode(ByteBuffer.wrap(bytes)).toString(); }
        catch (CharacterCodingException invalid) { return failed(httpStatus, "invalid_utf8"); }
        JsonNode root;
        try { root = JSON.readTree(text); }
        catch (JsonProcessingException | RuntimeException invalid) { return failed(httpStatus, "invalid_json"); }
        Status status;
        try {
            object(root, "invalid_envelope"); var node = root.get("status"); object(node, "missing_status");
            var codeNode = node.get("code");
            if (codeNode == null || !codeNode.isIntegralNumber() || !codeNode.canConvertToInt()) throw new Invalid("invalid_status_code");
            int code = codeNode.intValue();
            String message = text(node.get("message"), 1024, true);
            var details = new ArrayList<Detail>(); var detailNodes = node.get("details");
            if (detailNodes != null && !detailNodes.isNull()) {
                array(detailNodes, 32, "invalid_details");
                for (var detail : detailNodes) {
                    object(detail, "invalid_detail");
                    details.add(new Detail(text(detail.get("type_url"), 1024, true), text(detail.get("value"), 4096, true), text(detail.get("message"), 1024, true)));
                }
            }
            boolean success = httpStatus == 200 && code == 0;
            status = new Status(success, httpStatus, code, message, details, success ? "observed" : code != 0 ? "api_error" : "http_status");
            if (!success) return new Result(status, List.of());
        } catch (Invalid invalid) { return failed(httpStatus, invalid.getMessage()); }
        try {
            var result = root.get("result"); array(result, MAX_MACHINES, "invalid_result");
            var machines = new ArrayList<Machine>(); var ids = new HashSet<String>();
            for (var report : result) {
                object(report, "invalid_machine_report");
                var machine = identity(report.get("machine"), true);
                if (!ids.add(machine.uid())) throw new Invalid("duplicate_machine_uid");
                var running = identity(report.get("runningAsMachine"), false);
                var health = report.get("status");
                if (health != null && !health.isNull() && !health.isObject()) throw new Invalid("invalid_health_status");
                machines.add(new Machine(machine, running, number(health, "averageFPS"), number(health, "videoDroppedFrames"),
                        number(health, "videoMissedFrames"), states(health == null ? null : health.get("states"))));
            }
            return new Result(status, machines);
        } catch (Invalid invalid) {
            return new Result(new Status(false, httpStatus, status.apiCode(), status.message(), status.details(), invalid.getMessage()), List.of());
        }
    }
    private static MachineIdentity identity(JsonNode node, boolean required) {
        if (!required && (node == null || node.isNull())) return null;
        object(node, "invalid_machine_identity");
        String uid = text(node.get("uid"), 128, !required);
        if (required && (uid == null || uid.isBlank())) throw new Invalid("missing_machine_uid");
        return new MachineIdentity(uid, text(node.get("name"), 256, true), text(node.get("hostname"), 256, true));
    }
    private static NumberReading number(JsonNode node, String key) {
        var value = node == null ? null : node.get(key);
        if (value == null || value.isNull()) return unknownNumber("missing_value");
        if (!value.isNumber()) return unknownNumber("invalid_type");
        var decimal = value.decimalValue();
        if (Math.abs((long) decimal.scale()) > 1024) return unknownNumber("number_precision");
        if (decimal.signum() < 0 || decimal.compareTo(FLOAT_MAX) > 0) return unknownNumber("out_of_range");
        return new NumberReading(decimal, Quality.OBSERVED, "observed");
    }
    private static StateList states(JsonNode values) {
        if (values == null || values.isNull()) return new StateList(List.of(), Quality.UNKNOWN, "missing_states");
        try {
            array(values, MAX_STATES, "invalid_states"); var result = new ArrayList<State>();
            for (var node : values) {
                object(node, "invalid_state");
                result.add(new State(text(node.get("name"), 256, true), text(node.get("detail"), 1024, true),
                        token(node.get("category"), CATEGORIES), token(node.get("severity"), SEVERITIES)));
            }
            return new StateList(result, Quality.OBSERVED, "observed");
        } catch (Invalid invalid) { return new StateList(List.of(), Quality.UNKNOWN, invalid.getMessage()); }
    }
    private static Token token(JsonNode value, Set<String> allowed) {
        if (value == null || value.isNull()) return new Token(null, Quality.UNKNOWN, "missing_value");
        if (!value.isTextual()) return new Token(null, Quality.UNKNOWN, "invalid_type");
        String raw = text(value, 128, false);
        return new Token(raw, allowed.contains(raw) ? Quality.OBSERVED : Quality.UNKNOWN, allowed.contains(raw) ? "observed" : "unknown_enum");
    }
    private static String text(JsonNode node, int limit, boolean nullable) {
        if (node == null || node.isNull()) { if (nullable) return null; throw new Invalid("missing_text"); }
        if (!node.isTextual()) throw new Invalid("invalid_text");
        String value = node.textValue();
        if (value.length() > limit || value.chars().anyMatch(Character::isISOControl)) throw new Invalid("invalid_text");
        for (int i = 0; i < value.length(); i++) {
            char c = value.charAt(i);
            if (Character.isHighSurrogate(c)) { if (++i >= value.length() || !Character.isLowSurrogate(value.charAt(i))) throw new Invalid("invalid_text"); }
            else if (Character.isLowSurrogate(c)) throw new Invalid("invalid_text");
        }
        return value;
    }
    private static void object(JsonNode node, String reason) { if (node == null || !node.isObject()) throw new Invalid(reason); }
    private static void array(JsonNode node, int max, String reason) { if (node == null || !node.isArray() || node.size() > max) throw new Invalid(reason); }
    private static NumberReading unknownNumber(String reason) { return new NumberReading(null, Quality.UNKNOWN, reason); }
    private static Result failed(int status, String reason) { return new Result(new Status(false, status, null, null, List.of(), reason), List.of()); }
}
