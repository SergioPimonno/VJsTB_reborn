package com.vjstb.ledscheme.devicemanager;

import com.vjstb.ledscheme.addon.ProjectReadView;
import java.util.*;

/** Display semantics: absent/stale values never become false, offline or backup
 * active. Project port roles are not inferred from physical connector labels. */
public final class ManagerData {
    private ManagerData() { }
    public record Device(String id, String adapterId, String label, String source, String connection, Map<String,Object> fields) {
        @Override public String toString() { return label + " · " + id + (source.equals("simulation") ? " · симуляция" : ""); }
    }
    public record Metric(String name, String value, String quality, String age) { }
    public static List<Device> devices(Map<String,Object> snapshot) {
        var result = new ArrayList<Device>(); var seen = new HashSet<String>(); var duplicates = new HashSet<String>();
        if (!(snapshot.get("devices") instanceof List<?> list)) return List.of();
        for (Object value : list) {
            var item = map(value); String id = string(item.get("deviceId")); var adapter = map(item.get("adapter"));
            String adapterId = string(adapter.get("id"));
            if (id.isBlank() || adapterId.isBlank()) continue;
            if (!seen.add(id)) { duplicates.add(id); continue; }
            String label = string(item.get("model")); if (label.isBlank()) label = id;
            var fields = map(item.get("fields")); var sources = new HashSet<String>();
            for (var field : fields.values()) { String source = string(map(map(field).get("source")).get("sourceKind")); if (!source.isBlank()) sources.add(source); }
            String source = sources.size() == 1 ? sources.iterator().next() : "";
            result.add(new Device(id, adapterId, label, source, string(item.get("connection")), fields));
        }
        return result.stream().filter(device -> !duplicates.contains(device.id())).toList();
    }
    public static List<Metric> metrics(Device device) {
        if (device == null) return List.of(); var result = new ArrayList<Metric>();
        device.fields().forEach((name, raw) -> {
            var field = map(raw); String quality = string(field.get("quality")); Object value = field.get("value");
            boolean known = quality.equals("observed") || quality.equals("stale");
            String shown = !known || value == null ? "Нет данных" : value instanceof Boolean yes ? (yes ? "Да" : "Нет") : string(value);
            String unit = string(field.get("unit")); if (known && value != null && !unit.isBlank()) shown += " " + unit;
            result.add(new Metric(metricName(name), shown, switch (quality) {
                case "observed" -> "Получено"; case "stale" -> "Устарело"; case "unsupported" -> "Не поддерживается"; default -> "Нет данных";
            }, field.get("ageMs") instanceof Number n ? n + " мс" : "—"));
        });
        return List.copyOf(result);
    }
    static String metricName(String name) {
        var match = java.util.regex.Pattern.compile("port\\.(\\d+)\\.(.+)").matcher(name);
        if (!match.matches()) return name.equals("simulation.tick") ? "Шаг симуляции" : name;
        String metric = switch (match.group(2)) {
            case "link" -> "Связь"; case "traffic" -> "Трафик"; case "backupReady" -> "Резерв готов";
            case "backupActive" -> "Резерв работает"; case "cabinetCount" -> "Кабинеты"; default -> match.group(2);
        };
        return "Порт " + match.group(1) + " · " + metric;
    }
    public static String role(String role) { return switch (role == null ? "" : role) {
        case "LED_DATA" -> "LED-выход"; case "CONTROL" -> "Управление"; case "NETWORK" -> "Сеть";
        case "VIDEO" -> "Видео"; case "POWER" -> "Питание"; default -> "Не задано";
    }; }
    public static String address(ProjectReadView.DeviceReference source) {
        return source.networks().stream().map(ProjectReadView.NetworkBinding::address).filter(Objects::nonNull)
                .filter(s -> !s.isBlank()).distinct().reduce((a,b) -> a + ", " + b).orElse("—");
    }
    public static String connection(Device device) {
        if (device == null) return "Нет данных";
        return switch (device.connection()) { case "connected" -> "На связи"; case "offline" -> "Связь потеряна"; default -> "Нет данных"; };
    }
    private static String string(Object value) { return value == null ? "" : String.valueOf(value); }
    @SuppressWarnings("unchecked") private static Map<String,Object> map(Object value) {
        return value instanceof Map<?,?> m ? (Map<String,Object>) m : Map.of();
    }
}
