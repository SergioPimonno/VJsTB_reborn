package com.vjstb.ledscheme.api;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;

/**
 * JSON внешнего API: общий {@link ObjectMapper} и короткий построитель JSON Schema для описания параметров операций.
 * Ответы API — это явные DTO (record'ы операций), а НЕ сырая модель проекта: модель v3.0 ещё меняется, и внешние
 * клиенты не должны зависеть от её внутренних полей (PLAN.md §6).
 */
public final class ApiJson {

    public static final ObjectMapper MAPPER = new ObjectMapper()
            .disable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES)
            .setSerializationInclusion(JsonInclude.Include.NON_NULL);

    private ApiJson() {
    }

    /** Схема объекта без параметров. */
    public static ObjectNode noParams() {
        return object().build();
    }

    public static SchemaBuilder object() {
        return new SchemaBuilder();
    }

    /** Строитель {@code {"type":"object","properties":{…},"required":[…],"additionalProperties":false}}. */
    public static final class SchemaBuilder {
        private final ObjectNode root = MAPPER.createObjectNode();
        private final ObjectNode props;
        private final ArrayNode required;

        private SchemaBuilder() {
            root.put("type", "object");
            props = root.putObject("properties");
            required = MAPPER.createArrayNode();
        }

        public SchemaBuilder string(String name, String description, boolean req) {
            return prop(name, "string", description, req);
        }

        public SchemaBuilder integer(String name, String description, boolean req) {
            return prop(name, "integer", description, req);
        }

        public SchemaBuilder number(String name, String description, boolean req) {
            return prop(name, "number", description, req);
        }

        public SchemaBuilder bool(String name, String description, boolean req) {
            return prop(name, "boolean", description, req);
        }

        /** Строка из фиксированного набора значений. */
        public SchemaBuilder enumString(String name, String description, boolean req, String... values) {
            prop(name, "string", description, req);
            ArrayNode e = ((ObjectNode) props.get(name)).putArray("enum");
            for (String v : values) {
                e.add(v);
            }
            return this;
        }

        /** Массив; {@code items} — схема элемента. */
        public SchemaBuilder array(String name, String description, boolean req, ObjectNode items) {
            prop(name, "array", description, req);
            ((ObjectNode) props.get(name)).set("items", items);
            return this;
        }

        /** Nested object with its own required fields and unknown-field validation. */
        public SchemaBuilder object(String name, String description, boolean req, ObjectNode schema) {
            ObjectNode nested = schema.deepCopy();
            nested.put("description", description);
            props.set(name, nested);
            if (req) required.add(name);
            return this;
        }

        private SchemaBuilder prop(String name, String type, String description, boolean req) {
            ObjectNode p = props.putObject(name);
            p.put("type", type);
            p.put("description", description);
            if (req) {
                required.add(name);
            }
            return this;
        }

        public ObjectNode build() {
            if (!required.isEmpty()) {
                root.set("required", required);
            }
            root.put("additionalProperties", false);
            return root;
        }
    }

    /** Обязательная строка из параметров; нет или пусто — {@link ApiException#badRequest}. */
    public static String requireText(JsonNode params, String field) {
        JsonNode n = params == null ? null : params.get(field);
        if (n == null || !n.isTextual() || n.asText().isBlank()) {
            throw ApiException.badRequest("Нужен параметр «" + field + "» (строка)");
        }
        return n.asText();
    }

    public static Long revision(JsonNode node) {
        if (node == null || node.isNull()) return null;
        if (!node.isIntegralNumber() || !node.canConvertToLong() || node.asLong() < 0) {
            throw ApiException.badRequest("baseRevision — неотрицательное целое число");
        }
        return node.asLong();
    }

    /** Необязательная строка; нет — {@code null}. */
    public static String optText(JsonNode params, String field) {
        JsonNode n = params == null ? null : params.get(field);
        return n == null || n.isNull() ? null : n.asText();
    }
}
