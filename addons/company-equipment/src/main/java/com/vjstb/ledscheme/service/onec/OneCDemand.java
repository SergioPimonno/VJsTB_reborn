package com.vjstb.ledscheme.service.onec;

import static com.vjstb.ledscheme.equipment.EquipmentText.tr;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import static com.vjstb.ledscheme.service.onec.OneCProtocol.*;

/**
 * Перевод инженерной потребности через явную карту. Несколько моделей AVE_TB
 * могут ссылаться на одну номенклатуру 1С: их количества объединяются до чтения
 * доступности, иначе один и тот же складской остаток использовался бы дважды.
 */
public final class OneCDemand {
    private OneCDemand() { }

    public record Line(String sourceKey, String label, int quantity, String unit, List<String> sourceIds) {
        public Line { sourceIds = sourceIds == null ? List.of() : List.copyOf(sourceIds); }
    }
    public record Issue(String sourceKey, String label, String message) { }
    public record Prepared(AvailabilityRequest request, List<Issue> issues) {
        public Prepared { issues = List.copyOf(issues); }
        public boolean complete() { return issues.isEmpty(); }
    }

    public static Prepared prepare(Catalog catalog, Map<String, ItemRef> mappings, Project project,
            String warehouseId, Period period, List<Line> lines) {
        validateCatalog(catalog);
        validatePeriod(period);
        require(project != null, tr("demand.selectProject"));
        nonblank(project.externalId(), tr("demand.projectId"));
        nonblank(project.name(), tr("demand.projectName"));
        require(catalog.warehouses().stream().anyMatch(w -> w.active() && w.warehouseId().equals(warehouseId)),
                tr("demand.activeWarehouse"));
        require(lines != null && !lines.isEmpty(), tr("demand.noDemand"));
        require(mappings != null, tr("demand.noMappings"));
        Map<ItemRef, Item> items = new HashMap<>();
        for (Item item : catalog.items()) items.put(item.ref(), item);
        Map<ItemRef, Aggregate> merged = new LinkedHashMap<>();
        List<Issue> issues = new ArrayList<>();
        for (Line line : lines) {
            require(line != null, tr("demand.emptyLine"));
            String issue = problem(line, mappings, items);
            if (issue != null) {
                issues.add(new Issue(line.sourceKey(), line.label(), issue));
                continue;
            }
            ItemRef target = mappings.get(line.sourceKey());
            Aggregate aggregate = merged.computeIfAbsent(target, unused -> new Aggregate());
            aggregate.quantity += line.quantity();
            require(aggregate.quantity <= Integer.MAX_VALUE, tr("demand.totalLimit"));
            aggregate.sources.addAll(line.sourceIds());
        }
        List<DemandLine> requestLines = new ArrayList<>();
        for (Map.Entry<ItemRef, Aggregate> entry : merged.entrySet()) {
            ItemRef ref = entry.getKey();
            Aggregate aggregate = entry.getValue();
            String lineId = UUID.nameUUIDFromBytes((catalog.baseId() + ":" + warehouseId + ":"
                    + ref.itemId() + ":" + ref.characteristicId()).getBytes(StandardCharsets.UTF_8)).toString();
            requestLines.add(new DemandLine(lineId, ref.itemId(), ref.characteristicId(),
                    (int) aggregate.quantity, UNIT, List.copyOf(aggregate.sources)));
        }
        AvailabilityRequest request = requestLines.isEmpty() ? null : new AvailabilityRequest(VERSION,
                catalog.baseId(), UUID.randomUUID().toString(), project, warehouseId, period, requestLines);
        if (request != null) validateRequest(request);
        return new Prepared(request, issues);
    }

    private static String problem(Line line, Map<String, ItemRef> mappings, Map<ItemRef, Item> items) {
        if (line.sourceKey() == null || line.sourceKey().isBlank()) return tr("demand.missingKey");
        if (line.quantity() <= 0) return tr("demand.positiveQuantity");
        if (!UNIT.equals(line.unit())) return tr("demand.wholePieces");
        if (line.sourceIds().isEmpty() || line.sourceIds().stream().anyMatch(s -> s == null || s.isBlank()))
            return tr("demand.missingSources");
        ItemRef ref = mappings.get(line.sourceKey());
        if (ref == null) return tr("demand.unmapped");
        Item item = items.get(ref);
        if (item == null) return tr("demand.missingItem");
        if (!item.active()) return tr("demand.inactive");
        if (!line.unit().equals(item.unit())) return tr("demand.unitMismatch");
        return null;
    }

    private static final class Aggregate {
        long quantity;
        final LinkedHashSet<String> sources = new LinkedHashSet<>();
    }
}
