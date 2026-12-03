package com.vjstb.ledscheme.devicemanager;

import com.vjstb.ledscheme.addon.ProjectReadView;
import java.util.*;

/** Display semantics: absent/stale values never become false, offline or backup
 * active. Project port roles are not inferred from physical connector labels. */
public final class ManagerData {
    private ManagerData() { }
    public record Port(String id, String label, String role, Map<String,String> metrics) {
        public Port { metrics = Map.copyOf(metrics); }
        @Override public String toString() { return label; }
    }
    public record Device(String id, String adapterId, String label, String source, String connection, Map<String,Object> fields, List<Port> ports) {
        public Device(String id, String adapterId, String label, String source, String connection, Map<String,Object> fields) {
            this(id, adapterId, label, source, connection, fields, List.of());
        }
        public Device { ports = List.copyOf(ports); }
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
            result.add(new Device(id, adapterId, label, source, string(item.get("connection")), fields, ports(item.get("ports"))));
        }
        return result.stream().filter(device -> !duplicates.contains(device.id())).toList();
    }
    private static List<Port> ports(Object raw) {
        if (!(raw instanceof List<?> list)) return List.of();
        var result = new ArrayList<Port>(); var seen = new HashSet<String>(); var duplicates = new HashSet<String>();
        for (var item : list) {
            var value = map(item); String id = string(value.get("id")); if (id.isBlank()) continue;
            if (!seen.add(id)) { duplicates.add(id); continue; }
            var metrics = new LinkedHashMap<String,String>(); map(value.get("metrics")).forEach((key, field) -> { if (field instanceof String name) metrics.put(key, name); });
            result.add(new Port(id, string(value.get("label")), string(value.get("role")), metrics));
        }
        return result.stream().filter(p -> !duplicates.contains(p.id())).toList();
    }
    public static String portValue(Device device, Port port, String semantic) {
        String fieldId = port.metrics().get(semantic); if (fieldId == null) return "Нет данных";
        var raw = map(device.fields().get(fieldId)); String quality = string(raw.get("quality"));
        if (!(quality.equals("observed") || quality.equals("stale")) || raw.get("value") == null) return "Нет данных";
        Object value = raw.get("value"); String shown = value instanceof Boolean yes ? (yes ? "Да" : "Нет") : string(value);
        if (semantic.equals("link")) shown = switch (shown) { case "up" -> "Есть"; case "down" -> "Нет"; default -> shown; };
        if (semantic.equals("backupRole")) shown = switch (shown) { case "primary" -> "Основной"; case "backup" -> "Резервный"; default -> shown; };
        if (semantic.equals("backupFor")) { String id = string(value); shown = device.ports().stream().filter(p -> p.id().equals(id)).map(Port::label).findFirst().orElse(shown); }
        return shown + (quality.equals("stale") ? " · Устарело" : "");
    }
    public static String portMapping(ProjectReadView.DeviceReference source, DeviceBindings.Binding binding, Port port) {
        if (binding == null) return "—";
        var link = binding.ports().stream().filter(p -> p.physicalPortId().equals(port.id())).findFirst().orElse(null);
        if (link == null) return "—";
        try { BindingStore.requirePort(source, link); }
        catch (com.vjstb.ledscheme.addon.AddonException invalid) { return "Привязка устарела"; }
        if (!link.physicalRole().equals(port.role())) return "Привязка устарела";
        var group = source.ports().stream().filter(g -> g.sourceId().equals(link.groupId())).findFirst().orElseThrow();
        String label = group.label(); if (label == null || label.isBlank()) label = role(group.role());
        return label + " · " + link.index();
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
