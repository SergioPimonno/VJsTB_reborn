package com.vjstb.ledscheme.devicemanager;

import com.vjstb.ledscheme.addon.AddonException;
import com.vjstb.ledscheme.addon.ProjectReadView;
import java.util.*;

/** Local, explicit associations. Project references are not physical identities;
 * equal names, addresses, linked nodes or catalogue types never merge devices. */
public final class DeviceBindings {
    private DeviceBindings() { }
    public record Scope(String projectId, String sceneId) {
        public Scope { projectId = id(projectId); sceneId = id(sceneId); }
        public static Scope of(ProjectReadView.Snapshot snapshot) {
            if (snapshot.project().projectId() == null || snapshot.project().sceneId() == null)
                throw error("project_required", "Выберите проект и сцену");
            return new Scope(snapshot.project().projectId(), snapshot.project().sceneId());
        }
    }
    public record Reference(String sourceKind, String sourceId) {
        public Reference {
            if (!Set.of("schemaNode", "networkPlacement").contains(sourceKind))
                throw error("invalid_reference", "Неизвестный источник устройства");
            sourceId = id(sourceId);
        }
        public static Reference of(ProjectReadView.DeviceReference source) { return new Reference(source.sourceKind(), source.sourceId()); }
    }
    public record PortLink(String groupId, int index, String physicalPortId, String projectRole, String physicalRole) {
        public PortLink {
            groupId = id(groupId); physicalPortId = id(physicalPortId); projectRole = id(projectRole); physicalRole = id(physicalRole);
            if (index < 1 || index > 4096) throw error("invalid_port", "Номер порта вне диапазона");
        }
    }
    public record Binding(Reference reference, String deviceId, String adapterId, List<PortLink> ports) {
        public Binding(Reference reference, String deviceId, String adapterId) { this(reference, deviceId, adapterId, List.of()); }
        public Binding {
            Objects.requireNonNull(reference); deviceId = id(deviceId);
            if (adapterId == null || !adapterId.matches("[a-z][a-z0-9_-]{0,63}"))
                throw error("invalid_adapter", "Некорректный идентификатор адаптера");
            ports = List.copyOf(ports); if (ports.size() > 256) throw error("binding_limit", "Слишком много привязок портов");
            var projectPorts = new HashSet<String>(); var physicalPorts = new HashSet<String>();
            for (var port : ports) if (!projectPorts.add(port.groupId() + "\u0000" + port.index()) || !physicalPorts.add(port.physicalPortId()))
                throw error("duplicate_port", "Порт уже связан");
        }
    }
    public record Document(int schemaVersion, Scope scope, long revision, List<Binding> bindings) {
        public Document {
            if (schemaVersion != 2 || revision < 0 || revision == Long.MAX_VALUE)
                throw error("invalid_bindings", "Неподдерживаемый формат привязок");
            Objects.requireNonNull(scope); bindings = List.copyOf(bindings);
            if (bindings.size() > 4096) throw error("binding_limit", "Слишком много привязок в сцене");
            var sources = new HashSet<Reference>(); var adapters = new HashMap<String,String>();
            for (var binding : bindings) {
                if (!sources.add(binding.reference())) throw error("duplicate_reference", "Источник привязан несколько раз");
                var previous = adapters.putIfAbsent(binding.deviceId(), binding.adapterId());
                if (previous != null && !previous.equals(binding.adapterId()))
                    throw error("adapter_conflict", "Устройство уже связано с другим адаптером");
            }
        }
        public static Document empty(Scope scope) { return new Document(2, scope, 0, List.of()); }
    }
    public record Row(ProjectReadView.DeviceReference source, Binding binding, boolean ambiguous) { }
    public record Resolution(List<Row> rows, List<Binding> missingReferences) {
        public Resolution { rows = List.copyOf(rows); missingReferences = List.copyOf(missingReferences); }
    }
    /** Pure projection: deleted references are retained for explicit repair, never
     * silently rebound to a different object or removed from persistent data. */
    public static Resolution resolve(ProjectReadView.Snapshot snapshot, Document document) {
        if (!Scope.of(snapshot).equals(document.scope())) throw error("context_changed", "Проект или сцена изменились");
        var counts = counts(snapshot); var byRef = new HashMap<Reference,Binding>();
        document.bindings().forEach(binding -> byRef.put(binding.reference(), binding));
        var rows = new ArrayList<Row>();
        for (var source : snapshot.devices()) {
            var reference = Reference.of(source); boolean ambiguous = counts.get(reference) > 1;
            rows.add(new Row(source, ambiguous ? null : byRef.get(reference), ambiguous));
        }
        return new Resolution(rows, document.bindings().stream().filter(binding -> !counts.containsKey(binding.reference())).toList());
    }
    static void requireReference(ProjectReadView.Snapshot snapshot, Reference reference) {
        int count = counts(snapshot).getOrDefault(reference, 0);
        if (count == 0) throw error("reference_missing", "Устройства больше нет в сцене");
        if (count > 1) throw error("ambiguous_reference", "Идентификатор устройства повторяется в сцене");
    }
    private static Map<Reference,Integer> counts(ProjectReadView.Snapshot snapshot) {
        var counts = new HashMap<Reference,Integer>();
        for (var source : snapshot.devices()) counts.merge(Reference.of(source), 1, Integer::sum);
        return counts;
    }
    /** A local physical ID is created only on an explicit association action. */
    public static String newLocalDeviceId() { return "local:" + UUID.randomUUID(); }
    private static String id(String value) {
        if (value == null || value.isBlank() || value.length() > 256 || !value.equals(value.strip())
                || value.chars().anyMatch(c -> c < 32 || c == 127)) throw error("invalid_id", "Некорректный идентификатор");
        return value;
    }
    static AddonException error(String code, String message) { return new AddonException(code, message); }
}
