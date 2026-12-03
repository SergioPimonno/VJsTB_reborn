package com.vjstb.ledscheme.devicemanager;

import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

/** Prevents the ready bit, missing data and stale readings from becoming a healthy/active backup indication. */
class ManagerDataTest {
    static Map<String,Object> field(Object value, String quality) { var map = new HashMap<String,Object>(); map.put("value", value); map.put("quality", quality); return map; }
    @Test void unknownAndUnsupportedValuesAreNotCoercedToFalseOrZero() {
        var device = new ManagerData.Device("d", "a", "D", "device", "", Map.of("port.1.backupReady", field(null, "unknown"), "port.2.link", field(false, "unsupported")));
        assertTrue(ManagerData.metrics(device).stream().allMatch(m -> m.value().equals("Нет данных")));
        assertEquals("Нет данных", ManagerData.connection(device)); assertEquals("Нет данных", ManagerData.connection(null));
    }
    @Test void readyAndActiveRemainSeparateAndStaleFalseIsVisible() {
        var fields = new LinkedHashMap<String,Object>(); fields.put("port.1.backupReady", field(false, "observed"));
        fields.put("port.1.backupActive", field(null, "unknown")); fields.put("port.1.link", field("up", "stale"));
        var rows = ManagerData.metrics(new ManagerData.Device("d", "a", "D", "device", "offline", fields));
        assertEquals("Порт 1 · Резерв готов", rows.get(0).name()); assertEquals("Нет", rows.get(0).value());
        assertEquals("Порт 1 · Резерв работает", rows.get(1).name()); assertEquals("Нет данных", rows.get(1).value());
        assertEquals("Устарело", rows.get(2).quality()); assertEquals("up", rows.get(2).value());
    }
    @Test void connectorNameDoesNotDefinePortRole() {
        assertEquals("Не задано", ManagerData.role("RJ45")); assertEquals("LED-выход", ManagerData.role("LED_DATA"));
        assertEquals("Управление", ManagerData.role("CONTROL")); assertEquals("Сеть", ManagerData.role("NETWORK"));
    }
    @Test void duplicatePhysicalIdsCannotBeSelectedAsOneKnownDevice() {
        var device = Map.of("deviceId", "same", "adapter", Map.of("id", "a"));
        assertTrue(ManagerData.devices(Map.of("devices", List.of(device, device))).isEmpty());
    }
    @Test void simulationSourceComesFromActualFieldProvenance() {
        var field = Map.of("source", Map.of("sourceKind", "simulation"), "value", false, "quality", "observed");
        var device = Map.of("deviceId", "same", "adapter", Map.of("id", "fixture-adapter"), "fields", Map.of("port.1.backupReady", field));
        assertEquals("simulation", ManagerData.devices(Map.of("devices", List.of(device))).getFirst().source());
    }
}
