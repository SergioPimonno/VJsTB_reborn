package com.vjstb.ledscheme.addon;

import java.math.*;
import java.util.*;

/** Reject foreign objects rather than implicitly serializing private provider
 * classes, native handles, credentials or byte buffers across the bridge. */
final class ServiceValues {
    private int nodes, characters;
    static Map<String,Object> copy(Map<String,Object> value) {
        if (value == null) throw invalid();
        @SuppressWarnings("unchecked") var result = (Map<String,Object>) new ServiceValues().value(value, 0);
        return result;
    }
    private static AddonException invalid() { return new AddonException("service_invalid_value", "Expected bounded JSON-compatible values"); }
    private Object value(Object value, int depth) {
        if (++nodes > 250_000 || depth > 32) throw invalid();
        if (value == null || value instanceof Boolean || value instanceof Byte || value instanceof Short || value instanceof Integer || value instanceof Long) return value;
        if (value instanceof String text) { characters += text.length(); if (characters > 2_000_000) throw invalid(); return text; }
        if (value instanceof Double number && Double.isFinite(number)) return value;
        if (value instanceof Float number && Float.isFinite(number)) return value;
        if (value instanceof BigInteger number && number.bitLength() <= 1024) return value;
        if (value instanceof BigDecimal number && number.precision() <= 256 && Math.abs((long) number.scale()) <= 1024) return value;
        if (value instanceof Map<?,?> map) {
            var result = new LinkedHashMap<String,Object>();
            for (var entry : map.entrySet()) {
                if (!(entry.getKey() instanceof String key) || key.length() > 256) throw invalid();
                value(key, depth + 1); result.put(key, value(entry.getValue(), depth + 1));
            }
            return Collections.unmodifiableMap(result);
        }
        if (value instanceof List<?> list) {
            var result = new ArrayList<Object>(); for (Object item : list) result.add(value(item, depth + 1));
            return Collections.unmodifiableList(result);
        }
        throw invalid();
    }
}
