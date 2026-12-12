package com.vjstb.ledscheme.service;

import com.vjstb.ledscheme.i18n.UiText;
import com.vjstb.ledscheme.model.*;
import com.vjstb.ledscheme.addon.AddonHost.DemandLine;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Потребность одного явно выбранного листа для внешней надстройки комплектации.
 * Результат использует нейтральный SDK: основной JAR не зависит от протокола 1С.
 * Листы нельзя складывать: один физический прибор нередко нарисован на нескольких
 * схемах. Имена тоже не являются идентификаторами. Поэтому обычные блоки пока
 * сопоставляются по UUID узла; позиции с настоящей ссылкой на библиотеку — по ней.
 * Неопределённые кабели/типы возвращаются предупреждениями, а не нулевым остатком.
 */
public final class OneCSceneDemand {
    private OneCSceneDemand() {}

    public record Snapshot(List<DemandLine> lines, List<String> warnings) {
        public Snapshot {
            lines = List.copyOf(lines);
            warnings = List.copyOf(warnings);
        }
    }

    private static final class Accumulator {
        final String label;
        int quantity;
        final Set<String> sources = new LinkedHashSet<>();
        Accumulator(String label) { this.label = label; }
    }

    public static Snapshot extract(AppModel model, Scene scene, String sheetId) {
        if (scene == null || sheetId == null || model.schemaSheetById(scene, sheetId) == null) {
            return new Snapshot(List.of(), List.of(UiText.get("equipmentDemand", "sheet.select")));
        }
        Map<String, Accumulator> items = new LinkedHashMap<>();
        List<String> warnings = new ArrayList<>();
        Set<String> screens = new LinkedHashSet<>();
        Set<String> controllers = new LinkedHashSet<>();
        Map<String, ControllerInstance> controllerById = new LinkedHashMap<>();
        model.controllersInScene(scene).forEach(c -> controllerById.put(c.getId(), c));

        for (SchemaNode node : model.schemaNodesOfSheet(scene, sheetId)) {
            if (node.isAutoPortLegend() || node.isAutoLineLegend() || node.isVisualAnnotation()) continue;
            String source = "scene:" + scene.getId() + "/sheet:" + sheetId + "/node:" + node.getId();
            if (node.getType() == SchemaNodeType.SCREEN) {
                if (node.getScreenRefId() == null) {
                    warnings.add(UiText.get("equipmentDemand", "screen.unlinked", label(node, model)));
                    continue;
                }
                if (!screens.add(node.getScreenRefId())) continue;
                Screen screen = scene.getScreens().stream()
                        .filter(s -> node.getScreenRefId().equals(s.getId())).findFirst().orElse(null);
                if (screen == null) {
                    warnings.add(UiText.get("equipmentDemand", "screen.missing", label(node, model)));
                    continue;
                }
                for (CabinetInstance cabinet : screen.getCabinets()) {
                    if (cabinet.isHidden()) continue;
                    CabinetType type = cabinet.getCabinetTypeId() == null ? model.typeOf(screen)
                            : model.getWorkspace().cabinetTypeById(cabinet.getCabinetTypeId());
                    if (type == null) {
                        warnings.add(UiText.get("equipmentDemand", "screen.unknownCabinet", screen.getName()));
                    } else {
                        add(items, "cabinet:" + type.getId(), type.getName(), 1,
                                "scene:" + scene.getId() + "/screen:" + screen.getId() + "/cabinet:" + cabinet.getId());
                        if (type.isReceiverCardSeparate()) {
                            warnings.add(UiText.get("equipmentDemand", "screen.modularComponents", screen.getName()));
                        }
                    }
                }
                continue;
            }
            ControllerInstance controller = controllerById.get(node.getControllerInstanceRefId());
            if (controller != null) {
                if (!controllers.add(controller.getId())) continue;
                // Карты экземпляра могут отличаться от исходного пресета: такой
                // комплект сопоставляем отдельно, не выдаём шасси за готовый набор.
                String key = controller.getCards().isEmpty() && controller.getControllerTypeId() != null
                        ? "controller:" + controller.getControllerTypeId() + ":ports:" + controller.getPortCount()
                            + ":inputs:" + controller.getInputPortCount() + ":bandwidth:" + controller.getPortBandwidthMbps()
                        : "controller-instance:" + controller.getId() + ":cards:" + cardIdentity(controller.getCards());
                add(items, key, label(node, model), 1, source);
            } else {
                if (node.getControllerInstanceRefId() != null) {
                    warnings.add(UiText.get("equipmentDemand", "controller.missing", label(node, model)));
                }
                String key = node.getNetworkDeviceTypeId() != null
                        ? "network:" + node.getNetworkDeviceTypeId()
                        : "node:" + node.getId() + ":type:" + node.getType() + ":cards:" + cardIdentity(node.getCards());
                add(items, key, label(node, model), 1, source);
            }
        }

        for (SchemaEdge edge : model.schemaEdgesOfSheet(scene, sheetId)) {
            String source = "scene:" + scene.getId() + "/sheet:" + sheetId + "/edge:" + edge.getId();
            if (!edge.hasStructuredWire()) {
                warnings.add(UiText.get("equipmentDemand", "cable.noType", shortId(edge.getId())));
                continue;
            }
            int count = edge.getWireCount();
            if (count <= 0) {
                warnings.add(UiText.get("equipmentDemand", "cable.invalidCount", shortId(edge.getId())));
                continue;
            }
            List<CableLengthProfile> profiles = model.cableLengthProfilesForMode(edge.getMode()).stream()
                    .filter(p -> edge.getWireType().trim().equals(p.getName())).toList();
            List<CableType> adapters = model.cableTypesForMode(edge.getMode()).stream()
                    .filter(p -> edge.getWireType().trim().equals(p.getLabel())).toList();
            if (profiles.size() + adapters.size() > 1) {
                warnings.add(UiText.get("equipmentDemand", "cable.ambiguous", edge.getWireType()));
                continue;
            }
            CableLengthProfile profile = profiles.isEmpty() ? null : profiles.getFirst();
            CableType adapter = adapters.isEmpty() ? null : adapters.getFirst();
            if (profile != null) {
                Double length = edge.getLengthM();
                if (length == null || !Double.isFinite(length) || length <= 0) {
                    warnings.add(UiText.get("equipmentDemand", "cable.noLength", edge.getWireType(), shortId(edge.getId())));
                    continue;
                }
                List<CableSpecCalc.Piece> kit = CableSpecCalc.minimalKit(length, profile);
                if (kit == null || kit.isEmpty()) {
                    warnings.add(UiText.get("equipmentDemand", "cable.noKit", edge.getWireType()));
                    continue;
                }
                for (CableSpecCalc.Piece piece : kit) {
                    long millimetres = Math.round(piece.lengthM() * 1000);
                    add(items, "cable:" + profile.getId() + ":mm:" + millimetres,
                            UiText.get("equipmentDemand", "cable.length", edge.getWireType(), String.valueOf(piece.lengthM())),
                            Math.multiplyExact(count, piece.count()), source);
                }
            } else if (adapter != null) {
                String lengthKey = adapter.getFixedLengthM() == null ? "unspecified"
                        : Long.toString(Math.round(adapter.getFixedLengthM() * 1000));
                add(items, "adapter:" + adapter.getId() + ":mm:" + lengthKey,
                        adapter.getLabel() + (adapter.getFixedLengthM() == null ? "" : UiText.get("equipmentDemand", "cable.lengthSuffix", String.valueOf(adapter.getFixedLengthM()))),
                        count, source);
            } else {
                warnings.add(UiText.get("equipmentDemand", "cable.missing", edge.getWireType()));
            }
        }
        List<DemandLine> lines = items.entrySet().stream()
                .map(e -> new DemandLine(e.getKey(), e.getValue().label, e.getValue().quantity,
                        "pcs", List.copyOf(e.getValue().sources))).toList();
        return new Snapshot(lines, new ArrayList<>(new LinkedHashSet<>(warnings)));
    }

    private static String cardIdentity(List<SchemaCard> cards) {
        return cards.stream().map(c -> c.getId() + "=" + c.portsSummary()).sorted()
                .collect(java.util.stream.Collectors.joining(";"));
    }

    private static String label(SchemaNode node, AppModel model) {
        return node.getLabel() == null || node.getLabel().isBlank()
                ? model.categoryLabel(node.getType()) : node.getLabel();
    }

    private static void add(Map<String, Accumulator> items, String key, String label, int quantity, String source) {
        Accumulator row = items.computeIfAbsent(key, k -> new Accumulator(label));
        row.quantity = Math.addExact(row.quantity, quantity);
        row.sources.add(source);
    }

    private static String shortId(String id) { return id == null ? UiText.get("equipmentDemand", "value.noId") : id.substring(0, Math.min(8, id.length())); }
}
