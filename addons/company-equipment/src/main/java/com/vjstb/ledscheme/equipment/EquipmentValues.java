package com.vjstb.ledscheme.equipment;

import static com.vjstb.ledscheme.equipment.EquipmentText.tr;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Small JSON-facing helpers shared by the addon window and the workbook writer. */
public final class EquipmentValues {
    private EquipmentValues() {}

    @SuppressWarnings("unchecked")
    public static Map<String, Object> map(Object value) {
        return value instanceof Map<?, ?> ? (Map<String, Object>) value : Map.of();
    }

    public static List<Map<String, Object>> rows(Object value) {
        List<Map<String, Object>> rows = new ArrayList<>();
        if (value instanceof List<?> list) {
            for (Object entry : list) if (entry instanceof Map<?, ?>) rows.add(map(entry));
        }
        return rows;
    }

    public static String text(Object value) { return value == null ? "" : String.valueOf(value); }
    public static String text(Map<String, Object> value, String key) { return text(value.get(key)); }
    public static long integer(Object value) { return value instanceof Number n ? n.longValue() : 0L; }
    public static String quantity(Object value) { return value == null ? tr("value.unknown") : text(value); }
    public static Map<String, Object> copy(Map<String, Object> value) { return new LinkedHashMap<>(value); }
    public static Map<String, Object> object(Object... pairs) {
        Map<String, Object> value = new LinkedHashMap<>();
        for (int i = 0; i < pairs.length; i += 2) value.put(String.valueOf(pairs[i]), pairs[i + 1]);
        return value;
    }
    public static String itemTitle(Map<String, Object> item) {
        String name = text(item, "name");
        if (name.isBlank()) name = text(item, "itemName");
        if (name.isBlank()) name = text(item, "text");
        if (name.isBlank() && item.get("sourceRow") != null) name = tr("value.sourceRow", text(item, "sourceRow"));
        String variant = text(item, "variantName");
        return variant.isBlank() ? name : name + " — " + variant;
    }
    public static String statusTitle(Object status) {
        return switch (text(status)) {
            case "ready" -> tr("status.ready");
            case "shortage" -> tr("status.shortage");
            case "shortage_accepted" -> tr("status.accepted");
            case "needs_item" -> tr("status.needsItem");
            case "needs_quantity" -> tr("status.needsQuantity");
            case "needs_warehouse" -> tr("status.needsWarehouse");
            case "unknown_stock" -> tr("status.unknownStock");
            case "reference_only" -> tr("status.referenceOnly");
            case "approx_ready" -> tr("status.approxReady");
            case "approx_shortage" -> tr("status.approxShortage");
            case "approx_shortage_accepted" -> tr("status.approxAccepted");
            default -> text(status);
        };
    }
}
