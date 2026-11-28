package com.vjstb.ledscheme.equipment.core;

import static com.vjstb.ledscheme.equipment.EquipmentText.tr;

import java.io.IOException;
import java.nio.channels.FileChannel;
import java.nio.channels.FileLock;
import java.nio.channels.OverlappingFileLockException;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.security.MessageDigest;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeMap;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import static com.vjstb.ledscheme.equipment.core.JsonValues.*;

/**
 * The shared UI/API use case layer of the optional addon. It never contacts 1C
 * and never edits the AVE scene: all decisions belong to an independently
 * versioned local draft tied to immutable, explicitly imported evidence.
 */
public final class EquipmentService {
    private static final long MAX_STATE_BYTES = 64L * 1024 * 1024;
    private static final Map<Path, Object> LOCKS = new ConcurrentHashMap<>();
    private static final Set<String> MUTATIONS = Set.of("equipment.snapshot.import", "equipment.catalog.import", "equipment.draft.create",
            "equipment.draft.update", "equipment.draft.resolve");
    private final Path stateFile;
    private final Object lock;

    public EquipmentService(Path dataDir) {
        stateFile = Objects.requireNonNull(dataDir).toAbsolutePath().normalize().resolve("equipment-state.json");
        lock = LOCKS.computeIfAbsent(stateFile, ignored -> new Object());
    }

    public Map<String, Object> call(String operation, Map<String, Object> parameters) {
        Objects.requireNonNull(operation, "operation");
        Map<String, Object> params = copy(parameters == null ? Map.of() : parameters);
        synchronized (lock) {
          try {
            Files.createDirectories(stateFile.getParent());
            try (FileChannel channel = FileChannel.open(stateFile.resolveSibling("equipment.lock"),
                    StandardOpenOption.CREATE, StandardOpenOption.WRITE); FileLock fileLock = channel.tryLock()) {
            if (fileLock == null) fail("storage_busy", tr("storage.busy"));
            Map<String, Object> state = readState();
            boolean mutation = MUTATIONS.contains(operation);
            String mutationId = mutation ? string(params.get("mutationId"), "mutationId") : null;
            String fingerprint = mutation ? fingerprint(operation, params) : null;
            Map<String, Object> receipts = section(state, "mutations");
            if (mutation && receipts.containsKey(mutationId)) {
                Map<String, Object> receipt = object(receipts.get(mutationId), "mutation");
                if (!fingerprint.equals(receipt.get("fingerprint")))
                    fail("mutation_conflict", tr("service.mutationConflict"));
                return copy(object(receipt.get("response"), "response"));
            }
            Map<String, Object> result = switch (operation) {
                case "equipment.snapshot.import" -> importSnapshot(state, params);
                case "equipment.catalog.import" -> importCatalogue(state, params);
                case "equipment.context" -> context(state, params);
                case "equipment.search" -> search(state, params);
                case "equipment.draft.create" -> createDraft(state, params);
                case "equipment.draft.get" -> getDraft(state, params, false);
                case "equipment.draft.check" -> getDraft(state, params, true);
                case "equipment.draft.update" -> updateDraft(state, params);
                case "equipment.draft.resolve" -> resolve(state, params);
                default -> throw new EquipmentException("unknown_operation", tr("service.unknownOperation", operation));
            };
            if (mutation) {
                receipts.put(mutationId, map("fingerprint", fingerprint, "response", copy(result)));
                // Old writes still cannot run twice: updates require the old revision,
                // and create uses a deterministic id derived from mutationId.
                while (receipts.size() > 512) receipts.remove(receipts.keySet().iterator().next());
                save(state);
            }
            return copy(result);
            }
          } catch (OverlappingFileLockException e) {
              throw new EquipmentException("storage_busy", tr("storage.busy"), e);
          } catch (IOException e) {
              throw new EquipmentException("storage_unavailable", tr("storage.unavailable", e.getMessage()), e);
          }
        }
    }

    private Map<String, Object> importSnapshot(Map<String, Object> state, Map<String, Object> params) {
        if (SnapshotData.isCatalogue(object(params.get("snapshot"), "snapshot")))
            fail("invalid_snapshot", tr("service.flatCatalogue"));
        Map<String, Object> snapshot = SnapshotData.normalize(params.get("snapshot"));
        Map<String, Object> snapshots = section(state, "snapshots");
        String id = snapshot.get("snapshotId").toString();
        Object previous = snapshots.get(id);
        if (previous != null && !previous.equals(snapshot))
            fail("snapshot_conflict", tr("service.snapshotConflict"));
        snapshots.put(id, snapshot);
        return SnapshotData.metadata(snapshot);
    }

    private Map<String, Object> importCatalogue(Map<String, Object> state, Map<String, Object> params) {
        Map<String, Object> snapshot = CatalogData.fromImport(params);
        String id = snapshot.get("snapshotId").toString();
        if (section(state, "snapshots").containsKey(id))
            fail("mutation_conflict", tr("service.catalogueAlreadyImported"));
        section(state, "snapshots").put(id, snapshot);
        return SnapshotData.metadata(snapshot);
    }

    private Map<String, Object> context(Map<String, Object> state, Map<String, Object> params) {
        String company = optionalString(params.get("companyId"), "companyId");
        String base = optionalUuid(params.get("baseId"), "baseId");
        List<Map<String, Object>> snapshots = new ArrayList<>();
        List<Map<String, Object>> drafts = new ArrayList<>();
        for (Object value : section(state, "snapshots").values()) {
            Map<String, Object> snapshot = object(value, "snapshot");
            if ((company == null || company.equals(snapshot.get("companyId")))
                    && (base == null || base.equals(snapshot.get("baseId")))) snapshots.add(SnapshotData.metadata(snapshot));
        }
        snapshots.sort(Comparator.comparing(SnapshotData::orderingTime, Comparator.reverseOrder()));
        for (Object value : section(state, "drafts").values()) {
            Map<String, Object> draft = object(value, "draft");
            Map<String, Object> snapshot = snapshot(state, draft.get("snapshotId"));
            if ((company == null || company.equals(snapshot.get("companyId")))
                    && (base == null || base.equals(snapshot.get("baseId")))) {
                Map<String, Object> metadata = publicDraft(draft, snapshot);
                metadata.remove("lines");
                metadata.put("lineCount", lines(draft).size());
                drafts.add(metadata);
            }
        }
        drafts.sort(Comparator.comparing(d -> Instant.parse(d.get("updatedAt").toString()), Comparator.reverseOrder()));
        return map("snapshots", snapshots, "drafts", drafts);
    }

    private Map<String, Object> search(Map<String, Object> state, Map<String, Object> params) {
        Map<String, Object> snapshot = snapshot(state, params.get("snapshotId"));
        Object rawQuery = params.getOrDefault("query", "");
        if (!(rawQuery instanceof String) || ((String) rawQuery).length() > 4000)
            fail("invalid_argument", tr("service.queryLength"));
        int limit = params.containsKey("limit") ? quantity(params.get("limit"), "limit", true, false) : 50;
        if (limit > 500) fail("invalid_argument", tr("service.searchLimit"));
        return map("snapshotId", snapshot.get("snapshotId"), "items", SnapshotData.search(snapshot, (String) rawQuery, limit));
    }

    private Map<String, Object> createDraft(Map<String, Object> state, Map<String, Object> params) {
        Map<String, Object> snapshot = snapshot(state, params.get("snapshotId"));
        String warehouse = optionalUuid(params.get("primaryWarehouseId"), "primaryWarehouseId");
        validateWarehouse(snapshot, warehouse);
        String id = UUID.nameUUIDFromBytes(("equipment.draft.create/" + params.get("mutationId"))
                .getBytes(StandardCharsets.UTF_8)).toString();
        if (section(state, "drafts").containsKey(id)) fail("mutation_conflict", tr("service.draftAlreadyCreated"));
        String time = Instant.now().toString();
        Map<String, Object> draft = map("draftId", id, "draftRevision", 1L, "snapshotId", snapshot.get("snapshotId"),
                "aveProjectId", optionalString(params.get("aveProjectId"), "aveProjectId"),
                "name", listName(params.get("name")),
                "primaryWarehouseId", warehouse, "lines", normalizeLines(params.getOrDefault("lines", List.of())),
                "createdAt", time, "updatedAt", time, "_acceptedShortages", new ArrayList<>());
        applyMappings(state, snapshot, draft);
        if (Boolean.TRUE.equals(params.get("rememberMapping"))) {
            requireConfirmation(params);
            rememberMappings(state, snapshot, draft, mappingLineIds(params, draft), Boolean.TRUE.equals(params.get("replaceMapping")));
        }
        section(state, "drafts").put(id, draft);
        return publicDraft(draft, snapshot);
    }

    private Map<String, Object> getDraft(Map<String, Object> state, Map<String, Object> params, boolean check) {
        Map<String, Object> draft = draft(state, params.get("draftId"));
        Map<String, Object> snapshot = snapshot(state, draft.get("snapshotId"));
        return check ? Reconciler.check(draft, snapshot) : publicDraft(draft, snapshot);
    }

    private Map<String, Object> updateDraft(Map<String, Object> state, Map<String, Object> params) {
        Map<String, Object> draft = draft(state, params.get("draftId"));
        requireRevision(draft, params);
        Map<String, Object> snapshot = snapshot(state, draft.get("snapshotId"));
        if (params.containsKey("snapshotId")) {
            Map<String, Object> replacement = snapshot(state, params.get("snapshotId"));
            if (SnapshotData.isCatalogue(snapshot) != SnapshotData.isCatalogue(replacement)
                    || !SnapshotData.scope(snapshot).equals(SnapshotData.scope(replacement))
                    || !Objects.equals(projectId(snapshot), projectId(replacement))
                    || !Objects.equals(snapshot.get("period"), replacement.get("period"))
                    || !snapshot.get("availabilityBasis").equals(replacement.get("availabilityBasis"))
                    || !snapshot.get("availabilityMeaning").equals(replacement.get("availabilityMeaning")))
                fail("snapshot_context_mismatch", tr("service.snapshotContext"));
            if (SnapshotData.orderingTime(replacement).isBefore(SnapshotData.orderingTime(snapshot)))
                fail("snapshot_older", tr("service.olderSnapshot"));
            snapshot = replacement;
            draft.put("snapshotId", snapshot.get("snapshotId"));
        }
        if (params.containsKey("primaryWarehouseId")) {
            String warehouse = optionalUuid(params.get("primaryWarehouseId"), "primaryWarehouseId");
            validateWarehouse(snapshot, warehouse);
            if (!Objects.equals(warehouse, draft.get("primaryWarehouseId"))) requireConfirmation(params);
            draft.put("primaryWarehouseId", warehouse);
        }
        if (params.containsKey("lines")) {
            List<Map<String, Object>> replacement = normalizeLines(params.get("lines"));
            if (selectionsChanged(lines(draft), replacement)) requireConfirmation(params);
            draft.put("lines", replacement);
            applyMappings(state, snapshot, draft);
        }
        if (Boolean.TRUE.equals(params.get("rememberMapping"))) {
            requireConfirmation(params);
            rememberMappings(state, snapshot, draft, mappingLineIds(params, draft), Boolean.TRUE.equals(params.get("replaceMapping")));
        }
        if (params.containsKey("checklistAnswers")) {
            Map<String,Object> answers=object(params.get("checklistAnswers"),"checklistAnswers");
            if(answers.size()>100 || answers.values().stream().anyMatch(v->!(v instanceof Boolean))) fail("invalid_argument","Invalid questionnaire answers");
            draft.put("checklistAnswers", copy(answers));
        }
        if (params.containsKey("name")) draft.put("name", listName(params.get("name")));
        draft.put("_acceptedShortages", new ArrayList<>());
        bump(draft);
        return publicDraft(draft, snapshot);
    }

    /** The engineer's own name for a list: trimmed, at most 120 characters, empty means none. */
    private static String listName(Object value) {
        String name = optionalString(value, "name");
        if (name == null) return null;
        name = name.strip();
        if (name.length() > 120) name = name.substring(0, 120);
        return name.isEmpty() ? null : name;
    }

    private Map<String, Object> resolve(Map<String, Object> state, Map<String, Object> params) {
        Map<String, Object> draft = draft(state, params.get("draftId"));
        requireRevision(draft, params);
        requireConfirmation(params);
        Map<String, Object> snapshot = snapshot(state, draft.get("snapshotId"));
        Map<String, Object> check = Reconciler.check(draft, snapshot);
        String questionId = string(params.get("questionId"), "questionId");
        Map<String, Object> question = maps(check.get("questions")).stream()
                .filter(q -> q.get("questionId").equals(questionId)).findFirst()
                .orElseThrow(() -> new EquipmentException("question_stale", tr("service.staleQuestion")));
        if (Boolean.FALSE.equals(question.get("resolvable")))
            fail("source_data_required", tr("service.sourceDataRequired"));
        Map<String, Object> answer = object(params.get("answer"), "answer");
        List<?> lineIds = (List<?>) question.get("lineIds");
        if (lineIds.isEmpty()) fail("invalid_argument", tr("service.addLinesFirst"));
        boolean changed = false;
        if (answer.containsKey("itemId")) {
            Map<String, Object> ref = map("itemId", uuid(answer.get("itemId"), "answer.itemId"),
                    "characteristicId", optionalUuid(answer.get("characteristicId"), "answer.characteristicId"));
            Map<String, Object> item = SnapshotData.item(snapshot, ref);
            if (item == null || !SnapshotData.isCatalogue(snapshot) && !Boolean.TRUE.equals(item.get("active")))
                fail("invalid_argument", tr("service.missingSelection"));
            for (Map<String, Object> line : lines(draft)) if (lineIds.contains(line.get("lineId"))) line.putAll(ref);
            changed = true;
        }
        if (answer.containsKey("quantity")) {
            int quantity = quantity(answer.get("quantity"), "answer.quantity", true, false);
            for (Map<String, Object> line : lines(draft)) if (lineIds.contains(line.get("lineId"))) line.put("quantity", quantity);
            changed = true;
        }
        if (answer.containsKey("warehouseId")) {
            String warehouse = uuid(answer.get("warehouseId"), "answer.warehouseId");
            validateWarehouse(snapshot, warehouse);
            if ("warehouse".equals(question.get("type")) && draft.get("primaryWarehouseId") == null) {
                draft.put("primaryWarehouseId", warehouse);
            } else {
                for (Map<String, Object> line : lines(draft)) if (lineIds.contains(line.get("lineId"))) line.put("warehouseId", warehouse);
            }
            changed = true;
        }
        boolean accept = Boolean.TRUE.equals(answer.get("acceptShortage"));
        if (accept && !"shortage".equals(question.get("type")))
            fail("invalid_argument", tr("service.confirmedShortageOnly"));
        if (accept && changed) fail("invalid_argument", tr("service.recalculateShortage"));
        if (!accept && !changed) fail("invalid_argument", tr("service.missingDecision"));
        if (changed) draft.put("_acceptedShortages", new ArrayList<>());
        if (accept) {
            List<Object> accepted = new ArrayList<>((List<?>) draft.get("_acceptedShortages"));
            for (Object lineId : lineIds) if (!accepted.contains(lineId)) accepted.add(lineId);
            draft.put("_acceptedShortages", accepted);
        }
        applyMappings(state, snapshot, draft);
        if (Boolean.TRUE.equals(answer.get("rememberMapping")))
            rememberMappings(state, snapshot, draft, lineIds, Boolean.TRUE.equals(answer.get("replaceMapping")));
        bump(draft);
        return publicDraft(draft, snapshot);
    }

    private static void requireRevision(Map<String, Object> draft, Map<String, Object> params) {
        if (revision(params.get("draftRevision")) != ((Number) draft.get("draftRevision")).longValue())
            fail("draft_revision_conflict", tr("service.staleDraft"));
    }

    private static void requireConfirmation(Map<String, Object> params) {
        if (!Boolean.TRUE.equals(params.get("confirmedByEngineer")))
            fail("engineer_confirmation_required", tr("service.confirmationRequired"));
    }

    private static boolean selectionsChanged(List<Map<String, Object>> before, List<Map<String, Object>> after) {
        Map<String, Map<String, Object>> previous = new LinkedHashMap<>();
        for (Map<String, Object> line : before) previous.put(line.get("lineId").toString(), line);
        for (Map<String, Object> line : after) {
            Map<String, Object> old = previous.get(line.get("lineId"));
            for (String field : List.of("itemId", "characteristicId", "warehouseId"))
                if (!Objects.equals(line.get(field), old == null ? null : old.get(field))) return true;
        }
        return false;
    }

    private static List<String> mappingLineIds(Map<String, Object> params, Map<String, Object> draft) {
        if (!params.containsKey("rememberMappingLineIds")) return null;
        List<String> selected = new ArrayList<>();
        for (Object value : array(params.get("rememberMappingLineIds"), "rememberMappingLineIds")) {
            String id = string(value, "rememberMappingLineId");
            if (lines(draft).stream().noneMatch(line -> id.equals(line.get("lineId"))))
                fail("invalid_argument", tr("service.unknownMappingLine", id));
            if (!selected.contains(id)) selected.add(id);
        }
        if (selected.isEmpty()) fail("invalid_argument", tr("service.selectMappingLines"));
        return selected;
    }

    private static void bump(Map<String, Object> draft) {
        draft.put("draftRevision", Math.addExact(((Number) draft.get("draftRevision")).longValue(), 1L));
        draft.put("updatedAt", Instant.now().toString());
    }

    private static void validateWarehouse(Map<String, Object> snapshot, String warehouse) {
        if (warehouse != null && SnapshotData.warehouse(snapshot, warehouse) == null)
            fail("invalid_argument", tr("service.warehouseMissing"));
    }

    private static Object projectId(Map<String, Object> snapshot) {
        return snapshot.get("project") == null ? null : object(snapshot.get("project"), "project").get("id");
    }

    private static List<Map<String, Object>> normalizeLines(Object raw) {
        List<Object> input = array(raw, "lines");
        if (input.size() > 10_000) fail("invalid_argument", tr("service.maxLines"));
        List<Map<String, Object>> result = new ArrayList<>();
        Set<String> ids = new HashSet<>();
        for (Object value : input) {
            Map<String, Object> line = object(value, "line");
            String lineId = string(line.get("lineId"), "lineId");
            if (!ids.add(lineId)) fail("invalid_argument", tr("service.duplicateLine"));
            String unit = string(line.getOrDefault("unit", "pcs"), "unit");
            if (!"pcs".equals(unit)) fail("unsupported_unit", tr("service.demandUnit"));
            List<String> sources = new ArrayList<>();
            for (Object source : array(line.getOrDefault("sourceIds", List.of()), "sourceIds")) {
                String id = string(source, "sourceId");
                if (!sources.contains(id)) sources.add(id);
            }
            String item = optionalUuid(line.get("itemId"), "itemId");
            String characteristic = optionalUuid(line.get("characteristicId"), "characteristicId");
            if (item == null && characteristic != null) fail("invalid_argument", tr("service.variantNeedsItem"));
            result.add(map("lineId", lineId, "text", string(line.get("text"), "text"),
                    "quantity", quantity(line.get("quantity"), "quantity", true, true), "unit", unit,
                    "sourceKey", optionalString(line.get("sourceKey"), "sourceKey"), "sourceIds", sources,
                    "itemId", item, "characteristicId", characteristic,
                    "warehouseLabel", optionalString(line.get("warehouseLabel"), "warehouseLabel"),
                    "warehouseId", optionalUuid(line.get("warehouseId"), "warehouseId")));
        }
        return result;
    }

    private static void applyMappings(Map<String, Object> state, Map<String, Object> snapshot,
            Map<String, Object> draft) {
        // File row IDs may move/change between exports and are not 1C object IDs.
        // A candidate can be explicitly selected for this draft, never promoted
        // to a persistent catalogue mapping or an inferred one by matching text.
        if (SnapshotData.isCatalogue(snapshot)) {
            // Only a unique, literal article/name match is taken for the draft; it is never stored as a map.
            for (Map<String, Object> line : lines(draft)) {
                if (line.get("itemId") != null) continue;
                Map<String, Object> match = SnapshotData.exact(snapshot, line.get("text").toString());
                if (match != null) line.putAll(map("itemId", match.get("itemId"), "characteristicId", null));
            }
            return;
        }
        Map<String, Object> scopes = section(state, "mappings");
        String scope = SnapshotData.scope(snapshot);
        @SuppressWarnings("unchecked")
        Map<String, Object> mappings = (Map<String, Object>) scopes.computeIfAbsent(scope, key -> new LinkedHashMap<>());
        for (Map<String, Object> line : lines(draft)) {
            String source = (String) line.get("sourceKey");
            Map<String, Object> item = SnapshotData.item(snapshot, line);
            if (line.get("itemId") != null) continue;
            if (source != null && mappings.containsKey(source)) {
                Map<String, Object> ref = object(mappings.get(source), "mapping");
                item = SnapshotData.item(snapshot, ref);
                if (item != null && Boolean.TRUE.equals(item.get("active"))) {
                    line.putAll(ref);
                    continue;
                }
                // A saved but currently missing target needs explicit attention;
                // don't silently replace it with a similarly named catalogue item.
                line.putAll(ref);
                continue;
            }
            item = SnapshotData.exact(snapshot, line.get("text").toString());
            if (item != null) line.putAll(map("itemId", item.get("itemId"), "characteristicId", item.get("characteristicId")));
        }
    }

    private static void rememberMappings(Map<String, Object> state, Map<String, Object> snapshot,
            Map<String, Object> draft, List<?> selectedIds, boolean replace) {
        if (SnapshotData.isCatalogue(snapshot))
            fail("unverified_identity", tr("service.unverifiedMapping"));
        Map<String, Object> chosen = new LinkedHashMap<>();
        for (Map<String, Object> line : lines(draft)) {
            if (selectedIds != null && !selectedIds.contains(line.get("lineId"))) continue;
            String source = (String) line.get("sourceKey");
            if (source == null) continue;
            Map<String, Object> item = SnapshotData.item(snapshot, line);
            if (item == null || !Boolean.TRUE.equals(item.get("active")))
                fail("mapping_conflict", tr("service.invalidMappingItem"));
            Map<String, Object> ref = map("itemId", item.get("itemId"), "characteristicId", item.get("characteristicId"));
            Object previous = chosen.putIfAbsent(source, ref);
            if (previous != null && !previous.equals(ref))
                fail("mapping_conflict", tr("service.ambiguousMapping"));
        }
        @SuppressWarnings("unchecked")
        Map<String, Object> mappings = (Map<String, Object>) section(state, "mappings")
                .computeIfAbsent(SnapshotData.scope(snapshot), ignored -> new LinkedHashMap<>());
        for (var entry : chosen.entrySet()) {
            Object previous = mappings.get(entry.getKey());
            if (previous != null && !previous.equals(entry.getValue()) && !replace)
                fail("mapping_conflict", tr("service.replaceMappingRequired"));
        }
        mappings.putAll(chosen);
    }

    static Map<String, Object> publicDraft(Map<String, Object> draft, Map<String, Object> snapshot) {
        Map<String, Object> result = copy(draft);
        result.remove("_acceptedShortages");
        for (String field : List.of("companyId", "baseId", "project", "period", "snapshotAt", "availabilityBasis", "availabilityMeaning", "demoData", "warehouses",
                "mode", "identityKind", "profileId", "source", "importedAt", "sourceComplete"))
            result.put(field, copy(snapshot.get(field)));
        if(SnapshotData.isCatalogue(snapshot))result.put("reportedWarehouses", SnapshotData.metadata(snapshot).get("reportedWarehouses"));
        return result;
    }

    @SuppressWarnings("unchecked")
    static List<Map<String, Object>> lines(Map<String, Object> draft) { return (List<Map<String, Object>>) draft.get("lines"); }

    @SuppressWarnings("unchecked")
    static List<Map<String, Object>> maps(Object value) { return (List<Map<String, Object>>) value; }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> section(Map<String, Object> state, String name) {
        return (Map<String, Object>) state.get(name);
    }

    private static Map<String, Object> snapshot(Map<String, Object> state, Object id) {
        String canonical = uuid(id, "snapshotId");
        Object value = section(state, "snapshots").get(canonical);
        if (value == null) fail("snapshot_not_found", tr("service.snapshotMissing"));
        return object(value, "snapshot");
    }

    private static Map<String, Object> draft(Map<String, Object> state, Object id) {
        String canonical = uuid(id, "draftId");
        Object value = section(state, "drafts").get(canonical);
        if (value == null) fail("draft_not_found", tr("service.draftMissing"));
        // Return the actual mutable entry, not JsonValues.object's shallow copy.
        @SuppressWarnings("unchecked") Map<String, Object> result = (Map<String, Object>) value;
        return result;
    }

    private Map<String, Object> readState() {
        if (!Files.exists(stateFile)) return map("formatVersion", 1, "snapshots", new LinkedHashMap<>(),
                "drafts", new LinkedHashMap<>(), "mappings", new LinkedHashMap<>(), "mutations", new LinkedHashMap<>());
        try {
            if (Files.size(stateFile) > MAX_STATE_BYTES) throw new IOException(tr("storage.fileTooLarge"));
            Map<String, Object> state = object(JSON.readValue(stateFile.toFile(), Object.class), "state");
            if (!Integer.valueOf(1).equals(state.get("formatVersion"))) throw new IOException(tr("storage.unknownFormat"));
            for (String key : List.of("snapshots", "drafts", "mappings", "mutations"))
                state.put(key, object(state.get(key), key));
            for (var entry : new ArrayList<>(section(state, "snapshots").entrySet())) {
                Map<String, Object> snapshot = SnapshotData.normalize(entry.getValue());
                if (!entry.getKey().equals(snapshot.get("snapshotId"))) throw new IOException(tr("storage.snapshotKey"));
                section(state, "snapshots").put(entry.getKey(), snapshot);
            }
            for (var entry : new ArrayList<>(section(state, "drafts").entrySet())) {
                Map<String, Object> draft = object(entry.getValue(), "draft");
                if (!entry.getKey().equals(uuid(draft.get("draftId"), "draftId"))) throw new IOException(tr("storage.draftKey"));
                snapshot(state, draft.get("snapshotId"));
                draft.put("draftRevision", revision(draft.get("draftRevision")));
                draft.put("lines", normalizeLines(draft.get("lines")));
                draft.put("primaryWarehouseId", optionalUuid(draft.get("primaryWarehouseId"), "primaryWarehouseId"));
                Instant.parse(string(draft.get("createdAt"), "createdAt"));
                Instant.parse(string(draft.get("updatedAt"), "updatedAt"));
                for (Object id : array(draft.get("_acceptedShortages"), "acceptedShortages")) {
                    String lineId = string(id, "acceptedShortage.lineId");
                    if (lines(draft).stream().noneMatch(line -> lineId.equals(line.get("lineId"))))
                        throw new IOException(tr("storage.orphanConfirmation"));
                }
                section(state, "drafts").put(entry.getKey(), draft);
            }
            for (var entry : new ArrayList<>(section(state, "mappings").entrySet())) {
                Map<String, Object> mappings = object(entry.getValue(), "mappings.scope");
                for (var mapping : new ArrayList<>(mappings.entrySet())) {
                    string(mapping.getKey(), "sourceKey");
                    Map<String, Object> ref = object(mapping.getValue(), "mapping");
                    mappings.put(mapping.getKey(), map("itemId", uuid(ref.get("itemId"), "mapping.itemId"),
                            "characteristicId", optionalUuid(ref.get("characteristicId"), "mapping.characteristicId")));
                }
                section(state, "mappings").put(entry.getKey(), mappings);
            }
            for (Object value : section(state, "mutations").values()) {
                Map<String, Object> receipt = object(value, "mutation");
                string(receipt.get("fingerprint"), "mutation.fingerprint");
                object(receipt.get("response"), "mutation.response");
            }
            return state;
        } catch (IOException | RuntimeException e) {
            throw new EquipmentException("storage_unavailable", tr("storage.readError", e.getMessage()), e);
        }
    }

    private void save(Map<String, Object> state) {
        Path temp = null;
        try {
            byte[] bytes = JSON.writerWithDefaultPrettyPrinter().writeValueAsBytes(state);
            if (bytes.length > MAX_STATE_BYTES) throw new IOException(tr("storage.limit"));
            Files.createDirectories(stateFile.getParent());
            temp = Files.createTempFile(stateFile.getParent(), "equipment-", ".tmp");
            Files.write(temp, bytes);
            try { Files.move(temp, stateFile, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE); }
            catch (AtomicMoveNotSupportedException e) { Files.move(temp, stateFile, StandardCopyOption.REPLACE_EXISTING); }
        } catch (IOException e) {
            throw new EquipmentException("storage_unavailable", tr("storage.writeError", e.getMessage()), e);
        } finally {
            if (temp != null) try { Files.deleteIfExists(temp); } catch (IOException ignored) { }
        }
    }

    private static String fingerprint(String operation, Map<String, Object> params) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(JSON.writeValueAsBytes(canonical(map("operation", operation, "params", params))));
            return java.util.HexFormat.of().formatHex(digest);
        } catch (Exception e) { throw new EquipmentException("invalid_argument", tr("service.invalidParameters"), e); }
    }

    private static Object canonical(Object value) {
        if (value instanceof Map<?, ?> map) {
            Map<String, Object> sorted = new TreeMap<>();
            map.forEach((k, v) -> sorted.put(k.toString(), canonical(v)));
            return sorted;
        }
        if (value instanceof List<?> list) return list.stream().map(EquipmentService::canonical).toList();
        return value;
    }
}
