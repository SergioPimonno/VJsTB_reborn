package com.vjstb.ledscheme.equipment;

import static com.vjstb.ledscheme.equipment.EquipmentValues.*;
import static org.junit.jupiter.api.Assertions.*;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.vjstb.ledscheme.addon.AddonException;
import com.vjstb.ledscheme.addon.AddonHost;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** API export is confined to addon exports and bound to the engineer's reviewed draft revision. */
class CompanyEquipmentAddonTest {
    @TempDir Path temporary;
    private CompanyEquipmentAddon addon;
    private Map<String, Object> draft;

    @BeforeEach void prepare() throws Exception {
        addon = new CompanyEquipmentAddon();
        addon.initialize(new AddonHost() {
            public Path dataDirectory() { return temporary; }
            public ProjectContext currentProject() { return null; }
            public List<DemandSource> demandSources() { return List.of(); }
            public DemandSnapshot readDemand(String sourceId) { throw new UnsupportedOperationException(); }
        });
        Map<String, Object> snapshot;
        try (var input = getClass().getResourceAsStream("/equipment/snapshot.json")) {
            snapshot = new ObjectMapper().readValue(input, new TypeReference<>() {});
        }
        call("equipment.snapshot.import", object("snapshot", snapshot, "mutationId", UUID.randomUUID().toString()));
        Map<String, Object> item = rows(snapshot.get("items")).get(0);
        String warehouse = text(rows(snapshot.get("warehouses")).get(0), "warehouseId");
        draft = call("equipment.draft.create", object("snapshotId", snapshot.get("snapshotId"), "primaryWarehouseId", warehouse,
                "mutationId", UUID.randomUUID().toString(), "lines", List.of(object("lineId", "controller", "text", item.get("name"),
                        "quantity", 1, "unit", "pcs", "itemId", item.get("itemId"), "characteristicId", null, "sourceIds", List.of("spoken:1")))));
    }

    @Test void rejectsEscapingPathsAndUnreviewedRevision() throws Exception {
        Map<String, Object> request = object("draftId", draft.get("draftId"), "draftRevision", draft.get("draftRevision"), "path", "../outside.xlsx");
        AddonException pathError = assertThrows(AddonException.class, () -> call("equipment.draft.export", request));
        assertEquals("invalid_export_path", pathError.code());
        assertFalse(Files.exists(temporary.resolve("outside.xlsx")));
        request.put("path", "valid.xlsx"); request.put("draftRevision", integer(draft.get("draftRevision")) - 1);
        assertEquals("draft_revision_conflict", assertThrows(AddonException.class, () -> call("equipment.draft.export", request)).code());
    }

    @Test void savesWithinExportsAndRequiresExplicitOverwrite() throws Exception {
        var request = object("draftId", draft.get("draftId"), "draftRevision", draft.get("draftRevision"), "path", "manual.xlsx");
        var result = call("equipment.draft.export", request);
        Path path = Path.of(text(result, "path"));
        assertEquals(temporary.resolve("exports/manual.xlsx"), path);
        assertTrue(Files.size(path) > 0);
        assertEquals(false, result.get("bookingCreated"));
        byte[] previous = Files.readAllBytes(path);
        assertEquals("file_exists", assertThrows(AddonException.class, () -> call("equipment.draft.export", request)).code());
        assertArrayEquals(previous, Files.readAllBytes(path));
        request.put("overwrite", true);
        assertDoesNotThrow(() -> call("equipment.draft.export", request));
    }

    @Test void catalogueOperationExposesStructuredEvidenceAndExportsUnverifiedDemand() throws Exception {
        var operation = addon.operations().stream().filter(value -> value.name().equals("equipment.catalog.import")).findFirst().orElseThrow();
        Map<String, Object> properties = map(operation.inputSchema().get("properties"));
        Map<String, Object> rowProperties = map(map(map(properties.get("rows")).get("items")).get("properties"));
        assertEquals(List.of("number", "null"), map(rowProperties.get("free")).get("type"));
        assertTrue(rowProperties.containsKey("sourceRow"));
        Map<String, Object> imported = call("equipment.catalog.import", object("mutationId", UUID.randomUUID().toString(), "profileId", "Synthetic",
                "source", object("name", "test.xlsx", "sha256", "b".repeat(64), "sheet", "Sheet1"), "snapshotAt", null,
                "rows", List.of(object("sourceRow", 2, "article", "0001", "name", "Test equipment", "total", 2, "repair", null,
                        "onHand", null, "inUse", null, "reserved", null, "free", -1))));
        Map<String, Object> catalogueDraft = call("equipment.draft.create", object("mutationId", UUID.randomUUID().toString(),
                "snapshotId", imported.get("snapshotId"), "lines", List.of(object("lineId", "spoken", "text", "Test equipment", "quantity", 3))));
        var result = call("equipment.draft.export", object("draftId", catalogueDraft.get("draftId"), "draftRevision", catalogueDraft.get("draftRevision"), "path", "demand.xlsx"));
        assertEquals(false, result.get("complete")); assertEquals(false, result.get("bookingCreated"));
        try (var workbook = org.apache.poi.ss.usermodel.WorkbookFactory.create(Path.of(text(result, "path")).toFile(), null, true)) {
            assertNotNull(workbook.getSheet("Потребность"));
        }
    }

    private Map<String, Object> call(String name, Map<String, Object> params) throws Exception {
        return addon.operations().stream().filter(operation -> operation.name().equals(name)).findFirst().orElseThrow().handler().call(params);
    }
}
