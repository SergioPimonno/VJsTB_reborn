package com.vjstb.ledscheme.service.onec;

import static com.vjstb.ledscheme.equipment.EquipmentText.tr;

import java.time.Instant;
import java.time.format.DateTimeParseException;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

/**
 * Независимый от метаданных корпоративной 1С контракт чтения доступности.
 * Ответ проверяется целиком до показа: потерянная строка или перепутанная база
 * не должны выглядеть как подтверждённая комплектация. Здесь нет команд брони.
 */
public final class OneCProtocol {
    public static final String VERSION = "1.0";
    public static final String UNIT = "pcs";
    public static final int MAX_LINES = 200;

    private OneCProtocol() { }

    public record ItemRef(String itemId, String characteristicId) {
        public ItemRef {
            itemId = itemId == null ? null : itemId.toLowerCase(Locale.ROOT);
            characteristicId = characteristicId == null ? null : characteristicId.toLowerCase(Locale.ROOT);
        }
    }
    public record Warehouse(String warehouseId, String name, boolean active) { }
    public record Item(String itemId, String characteristicId, String name,
            String variantName, String unit, boolean active) {
        public ItemRef ref() { return new ItemRef(itemId, characteristicId); }
        public String displayName() {
            return variantName == null || variantName.isBlank() ? name : name + " — " + variantName;
        }
    }
    public record Catalog(String apiVersion, String baseId, String baseName,
            String snapshotAt, boolean demoData, List<Warehouse> warehouses, List<Item> items) {
        public Catalog {
            warehouses = immutable(warehouses);
            items = immutable(items);
        }
    }
    public record Project(String externalId, String name) { }
    public record Period(String from, String to) { }
    public record DemandLine(String lineId, String itemId, String characteristicId,
            Integer quantity, String unit, List<String> sourceIds) {
        public DemandLine { sourceIds = immutable(sourceIds); }
        public ItemRef ref() { return new ItemRef(itemId, characteristicId); }
    }
    public record AvailabilityRequest(String apiVersion, String baseId, String requestId,
            Project project, String warehouseId, Period period, List<DemandLine> lines) {
        public AvailabilityRequest { lines = immutable(lines); }
    }
    public record LineError(String code, String message) { }
    public record LineResult(String lineId, String itemId, String characteristicId,
            String itemName, String variantName, Integer requested, String unit,
            List<String> sourceIds, Integer stockQuantity, Integer unavailableQuantity,
            Integer peakBusyQuantity, Integer availableQuantity, Integer toPickQuantity,
            Integer shortageQuantity, String status, List<LineError> errors) {
        public LineResult {
            sourceIds = immutable(sourceIds);
            errors = immutable(errors);
        }
        public boolean calculated() { return "ok".equals(status) || "shortage".equals(status); }
    }
    public record AvailabilityResponse(String apiVersion, String baseId, String requestId,
            String snapshotAt, boolean demoData, String resultStatus, Project project,
            String warehouseId, Period period, List<LineResult> lines) {
        public AvailabilityResponse { lines = immutable(lines); }
    }

    private static <T> List<T> immutable(List<T> list) {
        return list == null ? null : List.copyOf(list);
    }

    public static void validateCatalog(Catalog catalog) {
        require(catalog != null, tr("protocol.emptyCatalogue"));
        version(catalog.apiVersion());
        uuid(catalog.baseId(), tr("mapping.databaseId"));
        nonblank(catalog.baseName(), tr("protocol.databaseName"));
        instant(catalog.snapshotAt(), tr("protocol.catalogueTime"));
        require(catalog.warehouses() != null, tr("protocol.noWarehouses"));
        require(catalog.items() != null, tr("protocol.noItems"));
        Set<String> warehouseIds = new HashSet<>();
        for (Warehouse warehouse : catalog.warehouses()) {
            require(warehouse != null, tr("protocol.emptyWarehouse"));
            uuid(warehouse.warehouseId(), tr("protocol.warehouseId"));
            nonblank(warehouse.name(), tr("protocol.warehouseName"));
            require(warehouseIds.add(warehouse.warehouseId().toLowerCase(Locale.ROOT)), tr("protocol.duplicateWarehouse"));
        }
        Set<ItemRef> targets = new HashSet<>();
        for (Item item : catalog.items()) {
            require(item != null, tr("protocol.emptyItem"));
            validateRef(item.ref());
            nonblank(item.name(), tr("protocol.equipmentName"));
            nonblank(item.unit(), tr("protocol.equipmentUnit"));
            require(targets.add(item.ref()), tr("protocol.duplicateItem"));
        }
    }

    public static void validateRef(ItemRef ref) {
        require(ref != null, tr("protocol.noSelection"));
        uuid(ref.itemId(), tr("protocol.itemId"));
        if (ref.characteristicId() != null) uuid(ref.characteristicId(), tr("protocol.variantId"));
    }

    public static void validateRequest(AvailabilityRequest request) {
        require(request != null, tr("protocol.emptyRequest"));
        version(request.apiVersion());
        uuid(request.baseId(), tr("mapping.databaseId"));
        uuid(request.requestId(), tr("protocol.requestId"));
        uuid(request.warehouseId(), tr("protocol.warehouseId"));
        require(request.project() != null, tr("protocol.noProject"));
        nonblank(request.project().externalId(), tr("demand.projectId"));
        nonblank(request.project().name(), tr("demand.projectName"));
        validatePeriod(request.period());
        require(request.lines() != null && !request.lines().isEmpty(), tr("protocol.noLines"));
        require(request.lines().size() <= MAX_LINES, tr("protocol.lineLimit"));
        Set<String> lineIds = new HashSet<>();
        Set<ItemRef> targets = new HashSet<>();
        for (DemandLine line : request.lines()) {
            require(line != null, tr("demand.emptyLine"));
            nonblank(line.lineId(), tr("protocol.lineId"));
            require(lineIds.add(line.lineId()), tr("protocol.duplicateLine"));
            validateRef(line.ref());
            require(targets.add(line.ref()), tr("protocol.repeatedDemand"));
            require(line.quantity() != null && line.quantity() > 0, tr("protocol.positiveInteger"));
            require(UNIT.equals(line.unit()), tr("protocol.unit"));
            sources(line.sourceIds());
        }
    }

    public static void validatePeriod(Period period) {
        require(period != null, tr("protocol.noPeriod"));
        require(period.from() != null && period.to() != null
                && period.from().matches("\\d{4}-\\d{2}-\\d{2}T\\d{2}:\\d{2}:\\d{2}Z")
                && period.to().matches("\\d{4}-\\d{2}-\\d{2}T\\d{2}:\\d{2}:\\d{2}Z"),
                tr("protocol.periodPrecision"));
        Instant from = instant(period.from(), tr("protocol.periodFrom"));
        Instant to = instant(period.to(), tr("protocol.periodTo"));
        require(from.isBefore(to), tr("protocol.periodOrder"));
    }

    public static void validateResponse(AvailabilityResponse response, AvailabilityRequest request) {
        validateRequest(request);
        require(response != null, tr("client.emptyResponse"));
        version(response.apiVersion());
        require(sameUuid(request.baseId(), response.baseId()), tr("protocol.otherDatabase"));
        require(sameUuid(request.requestId(), response.requestId()), tr("protocol.otherRequest"));
        require(Objects.equals(request.project(), response.project()), tr("protocol.otherProject"));
        require(sameUuid(request.warehouseId(), response.warehouseId()), tr("protocol.otherWarehouse"));
        require(Objects.equals(request.period(), response.period()), tr("protocol.otherPeriod"));
        instant(response.snapshotAt(), tr("protocol.checkedAt"));
        require(response.lines() != null && response.lines().size() == request.lines().size(),
                tr("protocol.responseLength"));
        Map<String, DemandLine> expected = new HashMap<>();
        for (DemandLine line : request.lines()) expected.put(line.lineId(), line);
        Set<String> seen = new HashSet<>();
        boolean hasInvalid = false;
        for (LineResult line : response.lines()) {
            require(line != null, tr("protocol.emptyResponseLine"));
            DemandLine demand = expected.get(line.lineId());
            require(demand != null && seen.add(line.lineId()), tr("protocol.invalidResponseLine"));
            require(sameUuid(demand.itemId(), line.itemId())
                    && (demand.characteristicId() == null ? line.characteristicId() == null
                            : sameUuid(demand.characteristicId(), line.characteristicId())), tr("protocol.changedItem"));
            require(Objects.equals(demand.quantity(), line.requested()), tr("protocol.changedDemand"));
            require(Objects.equals(demand.unit(), line.unit()), tr("protocol.changedUnit"));
            require(Objects.equals(demand.sourceIds(), line.sourceIds()), tr("protocol.lostSources"));
            require(line.errors() != null, tr("protocol.missingErrors"));
            if ("invalid".equals(line.status())) {
                hasInvalid = true;
                require(line.stockQuantity() == null && line.unavailableQuantity() == null
                        && line.peakBusyQuantity() == null && line.availableQuantity() == null
                        && line.toPickQuantity() == null && line.shortageQuantity() == null,
                        tr("protocol.errorAsStock"));
                require(!line.errors().isEmpty(), tr("protocol.unexplainedError"));
                for (LineError error : line.errors()) {
                    require(error != null, tr("protocol.emptyError"));
                    nonblank(error.code(), tr("protocol.errorCode"));
                    nonblank(error.message(), tr("protocol.errorMessage"));
                }
            } else {
                require(line.calculated(), tr("protocol.unknownStatus"));
                nonblank(line.itemName(), tr("protocol.responseItemName"));
                require(line.errors().isEmpty(), tr("protocol.errorsInResult"));
                nonnegative(line.stockQuantity());
                nonnegative(line.unavailableQuantity());
                nonnegative(line.peakBusyQuantity());
                nonnegative(line.availableQuantity());
                nonnegative(line.toPickQuantity());
                nonnegative(line.shortageQuantity());
                long available = (long) line.stockQuantity() - line.unavailableQuantity() - line.peakBusyQuantity();
                require(available >= 0 && available == line.availableQuantity(), tr("protocol.invalidAvailability"));
                int pick = Math.min(line.requested(), line.availableQuantity());
                require(pick == line.toPickQuantity() && line.requested() - pick == line.shortageQuantity(),
                        tr("protocol.invalidPicking"));
                require((line.shortageQuantity() == 0 ? "ok" : "shortage").equals(line.status()),
                        tr("protocol.statusMismatch"));
            }
        }
        require((hasInvalid ? "needs_attention" : "complete").equals(response.resultStatus()),
                tr("protocol.summaryMismatch"));
    }

    static void nonblank(String value, String label) {
        require(value != null && !value.isBlank(), tr("protocol.emptyField", label));
    }

    static void uuid(String value, String label) {
        nonblank(value, label);
        try {
            require(UUID.fromString(value).toString().equalsIgnoreCase(value), tr("protocol.uuid", label));
        } catch (IllegalArgumentException ex) {
            throw new IllegalArgumentException(tr("protocol.uuid", label));
        }
    }

    static Instant instant(String value, String label) {
        nonblank(value, label);
        require(value.matches("\\d{4}-\\d{2}-\\d{2}T\\d{2}:\\d{2}:\\d{2}(?:\\.\\d{1,9})?Z"), tr("protocol.utcTime", label));
        try {
            return Instant.parse(value);
        } catch (DateTimeParseException ex) {
            throw new IllegalArgumentException(tr("protocol.date", label));
        }
    }

    static void require(boolean valid, String message) {
        if (!valid) throw new IllegalArgumentException(message);
    }

    private static boolean sameUuid(String left, String right) {
        return left != null && right != null && left.equalsIgnoreCase(right);
    }

    private static void nonnegative(Integer value) {
        require(value != null && value >= 0, tr("protocol.responseQuantity"));
    }

    private static void sources(List<String> values) {
        require(values != null && !values.isEmpty(), tr("demand.missingSources"));
        for (String value : values) nonblank(value, tr("protocol.source"));
    }

    private static void version(String version) {
        require(VERSION.equals(version), tr("protocol.version"));
    }
}
