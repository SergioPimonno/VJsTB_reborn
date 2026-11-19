package com.vjstb.ledscheme.equipment.core;

import static com.vjstb.ledscheme.equipment.EquipmentText.tr;

import com.fasterxml.jackson.core.JsonParser;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

/** Small JSON boundary helpers. Quantities are exact integer pieces, never coerced from text. */
final class JsonValues {
    static final ObjectMapper JSON = new ObjectMapper()
            .enable(JsonParser.Feature.STRICT_DUPLICATE_DETECTION)
            .enable(DeserializationFeature.USE_BIG_DECIMAL_FOR_FLOATS);

    private JsonValues() { }

    static Map<String, Object> object(Object value, String field) {
        if (!(value instanceof Map<?, ?> source)) fail("invalid_argument", tr("validation.object", field));
        Map<?, ?> source = (Map<?, ?>) value;
        Map<String, Object> result = new LinkedHashMap<>();
        for (var entry : source.entrySet()) {
            if (!(entry.getKey() instanceof String)) fail("invalid_argument", tr("validation.stringKey", field));
            result.put((String) entry.getKey(), entry.getValue());
        }
        return result;
    }

    static List<Object> array(Object value, String field) {
        if (!(value instanceof List<?>)) fail("invalid_argument", tr("validation.array", field));
        return new ArrayList<>((List<?>) value);
    }

    static String string(Object value, String field) {
        if (!(value instanceof String s) || s.isBlank() || s.length() > 4000)
            fail("invalid_argument", tr("validation.string", field));
        return ((String) value).strip();
    }

    static String optionalString(Object value, String field) {
        return value == null ? null : string(value, field);
    }

    static String uuid(Object value, String field) {
        String text = string(value, field);
        try {
            String canonical = UUID.fromString(text).toString();
            if (!canonical.equalsIgnoreCase(text)) throw new IllegalArgumentException();
            return canonical;
        } catch (IllegalArgumentException e) {
            throw new EquipmentException("invalid_argument", tr("validation.uuid", field));
        }
    }

    static String optionalUuid(Object value, String field) {
        return value == null ? null : uuid(value, field);
    }

    static Integer quantity(Object value, String field, boolean positive, boolean nullable) {
        if (value == null && nullable) return null;
        if (!(value instanceof Number)) fail("invalid_argument", tr("validation.integer", field));
        try {
            int result = new BigDecimal(value.toString()).intValueExact();
            if (result < (positive ? 1 : 0)) throw new ArithmeticException();
            return result;
        } catch (ArithmeticException | NumberFormatException e) {
            throw new EquipmentException("invalid_argument", tr("validation.invalidInteger", field));
        }
    }

    static long revision(Object value) {
        if (!(value instanceof Number)) fail("invalid_argument", tr("validation.revisionRequired"));
        try {
            long result = new BigDecimal(value.toString()).longValueExact();
            if (result < 1) throw new ArithmeticException();
            return result;
        } catch (ArithmeticException | NumberFormatException e) {
            throw new EquipmentException("invalid_argument", tr("validation.revisionInvalid"));
        }
    }

    static boolean bool(Object value, String field) {
        if (!(value instanceof Boolean)) fail("invalid_argument", tr("validation.boolean", field));
        return (Boolean) value;
    }

    static Map<String, Object> map(Object... entries) {
        Map<String, Object> result = new LinkedHashMap<>();
        for (int i = 0; i < entries.length; i += 2) result.put((String) entries[i], entries[i + 1]);
        return result;
    }

    @SuppressWarnings("unchecked")
    static <T> T copy(T value) {
        try {
            // Round through JSON also gives the same numeric representation for
            // the first response and a persisted idempotent retry after restart.
            return (T) JSON.readValue(JSON.writeValueAsBytes(value), Object.class);
        } catch (java.io.IOException | IllegalArgumentException e) {
            throw new EquipmentException("invalid_argument", tr("validation.json"), e);
        }
    }

    static String normalized(String value) {
        return value.toLowerCase(Locale.ROOT).replace('ё', 'е')
                .replaceAll("[^\\p{L}\\p{N}]+", " ").strip().replaceAll("\\s+", " ");
    }

    static String target(Map<String, Object> item) {
        return item.get("itemId") + "/" + String.valueOf(item.get("characteristicId"));
    }

    static void fail(String code, String message) { throw new EquipmentException(code, message); }
}
