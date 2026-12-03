package com.vjstb.ledscheme.devicetessera;

import com.fasterxml.jackson.core.*;
import com.fasterxml.jackson.databind.*;
import java.math.BigDecimal;
import java.nio.ByteBuffer;
import java.nio.charset.*;
import java.util.Objects;
import static com.vjstb.ledscheme.devicetessera.TesseraContract.*;

/** Bounded pure decoder for one exact leaf response. Synthetic fixtures verify
 * syntax and documented semantics; they are not captured hardware responses.
 * Never converts absent/invalid data into false, zero or a healthy status. */
public final class TesseraDecoder {
    public static final int MAX_BYTES = 16_384;
    public enum Quality { OBSERVED, UNKNOWN, UNSUPPORTED }
    public enum ProtocolError {
        PATH_NOT_FOUND("Path not found"), BAD_OPERATION("Bad operation"), NOT_SUPPORTED("Not supported"),
        MISSING_INPUT_PARAMETER("Missing input parameter"), BAD_INPUT_PARAMETER_TYPE("Bad input parameter type"),
        BAD_INPUT_PARAMETER_VALUE("Bad input parameter value"), ACCESS_DENIED("Access denied"),
        NO_PROJECT_LOADED("No project loaded"), OBJECT_NOT_FOUND("Object not found"), OPERATION_FAILED("Operation failed");
        private final String wire;
        ProtocolError(String wire) { this.wire = wire; }
        public String wire() { return wire; }
        static ProtocolError parse(String value) {
            for (var error : values()) if (error.wire.equals(value)) return error;
            return null;
        }
    }
    public record Reading(Field field, Quality quality, Object value, String reason, ProtocolError protocolError, int httpStatus) {
        public Reading {
            Objects.requireNonNull(field); Objects.requireNonNull(quality); Objects.requireNonNull(reason);
            if (quality == Quality.OBSERVED ? value == null : value != null) throw new IllegalArgumentException("quality_value");
            if (value != null && !(value instanceof String || value instanceof Boolean || value instanceof BigDecimal))
                throw new IllegalArgumentException("scalar_value");
        }
        public String sourcePath() { return field.target(); }
    }
    private static final ObjectMapper JSON = new ObjectMapper(JsonFactory.builder()
            .streamReadConstraints(StreamReadConstraints.builder().maxNestingDepth(4).maxStringLength(1024).maxNumberLength(64).build())
            .enable(StreamReadFeature.STRICT_DUPLICATE_DETECTION).build())
            .enable(DeserializationFeature.FAIL_ON_TRAILING_TOKENS, DeserializationFeature.USE_BIG_DECIMAL_FOR_FLOATS);
    private TesseraDecoder() { }

    public static Reading decode(Field field, int httpStatus, byte[] body) {
        Objects.requireNonNull(field);
        if (httpStatus < 100 || httpStatus > 599) throw new IllegalArgumentException("http_status");
        if (body == null || body.length == 0) return unknown(field, httpStatus, "empty_body");
        if (body.length > MAX_BYTES) return unknown(field, httpStatus, "body_too_large");
        String text;
        try { text = StandardCharsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT)
                .onUnmappableCharacter(CodingErrorAction.REPORT).decode(ByteBuffer.wrap(body)).toString(); }
        catch (CharacterCodingException invalid) { return unknown(field, httpStatus, "invalid_utf8"); }
        JsonNode tree;
        try { tree = JSON.readTree(text); }
        catch (JsonProcessingException | RuntimeException invalid) { return unknown(field, httpStatus, "invalid_json"); }
        if (tree == null || !tree.isObject() || tree.size() != 1) return unknown(field, httpStatus, "invalid_shape");
        var errorNode = tree.get("response-code");
        if (errorNode != null) {
            if (!errorNode.isTextual()) return unknown(field, httpStatus, "invalid_error");
            var error = ProtocolError.parse(errorNode.textValue());
            if (error == null) return unknown(field, httpStatus, "unknown_protocol_error");
            return new Reading(field, error == ProtocolError.NOT_SUPPORTED ? Quality.UNSUPPORTED : Quality.UNKNOWN,
                    null, "protocol_error", error, httpStatus);
        }
        if (httpStatus != 200) return unknown(field, httpStatus, "http_status");
        var node = tree.get(field.leaf());
        if (node == null || node.isNull()) return unknown(field, httpStatus, "missing_value");
        Object value;
        switch (field.type()) {
            case BOOLEAN -> {
                if (!node.isBoolean()) return unknown(field, httpStatus, "invalid_type");
                value = node.booleanValue();
            }
            case RPM, TEMPERATURE -> {
                if (!node.isNumber()) return unknown(field, httpStatus, "invalid_type");
                var number = node.decimalValue();
                if (Math.abs((long) number.scale()) > 1024) return unknown(field, httpStatus, "number_precision");
                int max = field.type() == Type.RPM ? 5000 : 200;
                if (number.signum() < 0 || number.compareTo(BigDecimal.valueOf(max)) > 0)
                    return unknown(field, httpStatus, "out_of_range");
                value = number;
            }
            case TEXT, MODEL, VERSION -> {
                if (!node.isTextual()) return unknown(field, httpStatus, "invalid_type");
                String string = node.textValue();
                if (!validText(string)) return unknown(field, httpStatus, "invalid_text");
                if (field.type() == Type.MODEL && parseModel(string) == null) return unknown(field, httpStatus, "unknown_enum");
                if (field.type() == Type.VERSION && !string.matches("[0-9]+\\.[0-9]+\\.[0-9]+"))
                    return unknown(field, httpStatus, "invalid_version");
                value = string;
            }
            default -> throw new IllegalStateException("Unhandled type");
        }
        return new Reading(field, Quality.OBSERVED, value, "observed", null, httpStatus);
    }

    private static boolean validText(String value) {
        if (value.codePointCount(0, value.length()) > 128) return false;
        for (int i = 0; i < value.length(); i++) {
            char c = value.charAt(i);
            if (Character.isISOControl(c)) return false;
            if (Character.isHighSurrogate(c)) {
                if (++i >= value.length() || !Character.isLowSurrogate(value.charAt(i))) return false;
            } else if (Character.isLowSurrogate(c)) return false;
        }
        return true;
    }
    private static Reading unknown(Field field, int status, String reason) {
        return new Reading(field, Quality.UNKNOWN, null, reason, null, status);
    }
}
