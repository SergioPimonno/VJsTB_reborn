package com.vjstb.ledscheme.api;

import com.fasterxml.jackson.databind.JsonNode;

/** Validates the JSON Schema subset emitted by ApiJson before any model/selection change. */
public final class ApiSchemaValidator {
    private ApiSchemaValidator() { }

    public static void validate(JsonNode value, JsonNode schema, String path) {
        JsonNode declaredType = schema.path("type");
        if (value.isNull() && declaredType.isArray()) {
            for (JsonNode candidate : declaredType) if (candidate.asText().equals("null")) return;
        }
        String type = declaredType.isArray() ? declaredType.path(0).asText() : declaredType.asText();
        boolean valid = switch (type) {
            case "object" -> value.isObject();
            case "array" -> value.isArray();
            case "string" -> value.isTextual();
            case "integer" -> value.isIntegralNumber() && value.canConvertToInt();
            case "number" -> value.isNumber() && Double.isFinite(value.asDouble());
            case "boolean" -> value.isBoolean();
            case "" -> true;
            default -> false;
        };
        if (!valid) fail(path, "ожидается " + type);
        if (schema.has("enum")) {
            boolean found = false;
            for (JsonNode item : schema.get("enum")) if (item.equals(value)) found = true;
            if (!found) fail(path, "значение вне допустимого списка");
        }
        if (value.isObject()) {
            for (JsonNode required : schema.path("required")) {
                if (!value.has(required.asText())) fail(path + "." + required.asText(), "обязательный параметр");
            }
            var fields = value.fields();
            while (fields.hasNext()) {
                var field = fields.next();
                JsonNode property = schema.path("properties").get(field.getKey());
                if (property != null) validate(field.getValue(), property, path + "." + field.getKey());
                else if (schema.has("additionalProperties") && !schema.get("additionalProperties").asBoolean()) {
                    fail(path + "." + field.getKey(), "неизвестный параметр");
                }
            }
        } else if (value.isArray()) {
            if (schema.has("maxItems") && value.size() > schema.get("maxItems").asInt()) fail(path, "слишком много элементов");
            if (schema.has("items")) for (int i = 0; i < value.size(); i++) {
                validate(value.get(i), schema.get("items"), path + "[" + i + "]");
            }
        } else if (value.isNumber()) {
            if (schema.has("minimum") && value.asDouble() < schema.get("minimum").asDouble()) fail(path, "слишком мало");
            if (schema.has("maximum") && value.asDouble() > schema.get("maximum").asDouble()) fail(path, "слишком много");
        } else if (value.isTextual() && schema.has("maxLength") && value.asText().length() > schema.get("maxLength").asInt()) {
            fail(path, "слишком длинная строка");
        }
    }

    private static void fail(String path, String reason) {
        throw ApiException.badRequest(path + ": " + reason);
    }
}
