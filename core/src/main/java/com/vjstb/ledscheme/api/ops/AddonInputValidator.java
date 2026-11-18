package com.vjstb.ledscheme.api.ops;

import com.fasterxml.jackson.databind.JsonNode;
import com.vjstb.ledscheme.api.ApiException;
import java.util.Iterator;
import java.util.Map;

/**
 * Validates the ordinary object/array/scalar subset published by the addon SDK before a handler can write state.
 * Domain checks (UUIDs, draft revision, availability and confirmations) remain in the shared addon service.
 */
final class AddonInputValidator {
    private AddonInputValidator() { }

    static void validate(JsonNode schema, JsonNode value) {
        validate(schema, value, "$", 0);
    }

    private static void validate(JsonNode schema, JsonNode value, String path, int depth) {
        if (depth > 64) fail(path, "Слишком глубокая структура");
        if (schema == null || schema.isMissingNode() || schema.isNull()) return;
        if (schema.isBoolean()) {
            if (!schema.booleanValue()) fail(path, "Значение не разрешено");
            return;
        }
        JsonNode types = schema.get("type");
        if (types != null) {
            boolean valid = types.isTextual() && matches(types.asText(), value);
            if (types.isArray()) for (JsonNode type : types) valid |= matches(type.asText(), value);
            if (!valid) fail(path, "Неверный тип параметра");
        }
        if (schema.has("enum")) {
            boolean found = false;
            for (JsonNode allowed : schema.get("enum")) found |= allowed.equals(value);
            if (!found) fail(path, "Недопустимое значение");
        }
        if (value.isObject()) {
            for (JsonNode required : schema.path("required")) {
                if (!value.has(required.asText())) fail(path + "." + required.asText(), "Обязательный параметр отсутствует");
            }
            JsonNode properties = schema.path("properties");
            Iterator<Map.Entry<String, JsonNode>> fields = value.fields();
            while (fields.hasNext()) {
                var field = fields.next();
                JsonNode child = properties.get(field.getKey());
                if (child != null) {
                    validate(child, field.getValue(), path + "." + field.getKey(), depth + 1);
                } else {
                    JsonNode additional = schema.get("additionalProperties");
                    if (additional != null && additional.isBoolean() && !additional.booleanValue()) {
                        fail(path + "." + field.getKey(), "Неизвестный параметр");
                    }
                    if (additional != null && additional.isObject()) {
                        validate(additional, field.getValue(), path + "." + field.getKey(), depth + 1);
                    }
                }
            }
        } else if (value.isArray()) {
            if (schema.has("minItems") && value.size() < schema.path("minItems").asInt()) fail(path, "Слишком мало элементов");
            if (schema.has("maxItems") && value.size() > schema.path("maxItems").asInt()) fail(path, "Слишком много элементов");
            int i = 0;
            for (JsonNode item : value) validate(schema.get("items"), item, path + "[" + i++ + "]", depth + 1);
        } else if (value.isTextual()) {
            int length = value.asText().length();
            if (schema.has("minLength") && length < schema.path("minLength").asInt()) fail(path, "Слишком короткое значение");
            if (schema.has("maxLength") && length > schema.path("maxLength").asInt()) fail(path, "Слишком длинное значение");
        } else if (value.isNumber()) {
            if (schema.has("minimum") && value.decimalValue().compareTo(schema.get("minimum").decimalValue()) < 0) fail(path, "Значение меньше минимума");
            if (schema.has("maximum") && value.decimalValue().compareTo(schema.get("maximum").decimalValue()) > 0) fail(path, "Значение больше максимума");
        }
    }

    private static boolean matches(String type, JsonNode value) {
        return switch (type) {
            case "object" -> value.isObject();
            case "array" -> value.isArray();
            case "string" -> value.isTextual();
            case "integer" -> value.isIntegralNumber();
            case "number" -> value.isNumber();
            case "boolean" -> value.isBoolean();
            case "null" -> value.isNull();
            default -> false;
        };
    }

    private static void fail(String path, String reason) {
        throw new ApiException(400, "invalid_argument", reason + ": " + path);
    }
}
