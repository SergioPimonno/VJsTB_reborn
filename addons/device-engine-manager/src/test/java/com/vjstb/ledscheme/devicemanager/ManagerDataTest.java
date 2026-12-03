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
    @Test void physicalPortsRequireExplicitMetadataAndDoNotInferNumberedFieldRoles() {
        var raw = Map.of("deviceId", "d", "adapter", Map.of("id", "a"), "fields", Map.of("port.1.link", field("up", "observed")));
        assertTrue(ManagerData.devices(Map.of("devices", List.of(raw))).getFirst().ports().isEmpty());
        var withPorts = new HashMap<String,Object>(raw);
        withPorts.put("ports", List.of(Map.of("id", "management", "label", "RJ45", "role", "CONTROL", "metrics", Map.of("link", "port.1.link"))));
        var device = ManagerData.devices(Map.of("devices", List.of(withPorts))).getFirst();
        assertEquals("CONTROL", device.ports().getFirst().role()); assertEquals("Есть", ManagerData.portValue(device, device.ports().getFirst(), "link"));
        assertEquals("Нет данных", ManagerData.portValue(device, device.ports().getFirst(), "backupActive"));
    }
    @Test void physicalReadyActiveAndReceiverCountKeepSeparateQualityAndZero() {
        var port = new ManagerData.Port("p", "Port", "LED_DATA", Map.of("backupReady", "r", "backupActive", "a", "receiverCount", "c"));
        var device = new ManagerData.Device("d", "a", "D", "device", "connected", Map.of("r", field(true, "stale"), "a", field(null, "unknown"), "c", field(0, "observed")), List.of(port));
        assertEquals("Да · Устарело", ManagerData.portValue(device, port, "backupReady"));
        assertEquals("Нет данных", ManagerData.portValue(device, port, "backupActive")); assertEquals("0", ManagerData.portValue(device, port, "receiverCount"));
    }
    @Test void changedPhysicalRoleOrProjectGroupMakesPersistedMappingInactive() {
        var group = new com.vjstb.ledscheme.addon.ProjectReadView.PortGroup("g", null, "LED", "RJ45", "OUT", "LED_DATA", 16);
        var source = new com.vjstb.ledscheme.addon.ProjectReadView.DeviceReference("schemaNode", "n", null, null, null, null, "D", "CONTROLLER", List.of(group), List.of());
        var link = new DeviceBindings.PortLink("g", 9, "physical-nine", "LED_DATA", "LED_DATA");
        var binding = new DeviceBindings.Binding(DeviceBindings.Reference.of(source), "d", "a", List.of(link));
        assertEquals("LED · 9", ManagerData.portMapping(source, binding, new ManagerData.Port("physical-nine", "9", "LED_DATA", Map.of())));
        assertEquals("Привязка устарела", ManagerData.portMapping(source, binding, new ManagerData.Port("physical-nine", "9", "CONTROL", Map.of())));
        assertEquals("—", ManagerData.portMapping(source, binding, new ManagerData.Port("other", "9", "LED_DATA", Map.of())));
    }
    @Test void backupRoleAndPairAreReportedIndependentlyOfReadiness() {
        var primary = new ManagerData.Port("p1", "LED 1", "LED_DATA", Map.of());
        var reserve = new ManagerData.Port("p2", "LED 2", "LED_DATA", Map.of("backupRole", "role", "backupFor", "pair", "backupReady", "ready"));
        var device = new ManagerData.Device("d", "a", "D", "device", "connected", Map.of("role", field("backup", "observed"), "pair", field("p1", "observed"), "ready", field(false, "observed")), List.of(primary, reserve));
        assertEquals("Резервный", ManagerData.portValue(device, reserve, "backupRole")); assertEquals("LED 1", ManagerData.portValue(device, reserve, "backupFor"));
        assertEquals("Нет", ManagerData.portValue(device, reserve, "backupReady")); assertEquals("Нет данных", ManagerData.portValue(device, reserve, "backupActive"));
    }
}
