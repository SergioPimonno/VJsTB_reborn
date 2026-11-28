package com.vjstb.ledscheme.equipment.export;

import static com.vjstb.ledscheme.equipment.EquipmentValues.*;
import static org.junit.jupiter.api.Assertions.*;

import java.nio.file.Path;
import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import org.apache.poi.ss.usermodel.CellType;
import org.apache.poi.ss.usermodel.WorkbookFactory;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** A manual 1C list must aggregate sources, keep warehouses separate, and never invent zero stock. */
class EquipmentReportWriterTest {
    @TempDir Path temporary;

    @Test void groupsTheSameTargetButKeepsAnotherWarehouseSeparate() throws Exception {
        Map<String, Object> first = line("first", "warehouse-a", 2, 2, 0);
        Map<String, Object> second = line("second", "warehouse-a", 2, 1, 1);
        Map<String, Object> third = line("third", "warehouse-b", 1, 1, 0);
        Path output = temporary.resolve("lists.xlsx");
        EquipmentReportWriter.write(output, check(List.of(first, second, third), List.of()));
        try (var workbook = WorkbookFactory.create(output.toFile())) {
            assertEquals(6, workbook.getNumberOfSheets());
            assertEquals("Ввод в 1С", workbook.getSheetAt(0).getSheetName());
            assertEquals(2, workbook.getSheetAt(0).getLastRowNum());
            assertEquals(3, workbook.getSheetAt(0).getRow(1).getCell(5).getNumericCellValue());
            var pick = workbook.getSheet("Комплектация");
            assertEquals(2, pick.getLastRowNum());
            assertEquals(3, pick.getRow(1).getCell(5).getNumericCellValue());
            assertEquals(4, pick.getRow(1).getCell(6).getNumericCellValue());
            assertEquals("first; second", pick.getRow(1).getCell(10).getStringCellValue());
            assertEquals("warehouse-b", pick.getRow(2).getCell(9).getStringCellValue());
            assertEquals(1, pick.getRow(2).getCell(5).getNumericCellValue());
            assertEquals(1, workbook.getSheet("Нехватка").getRow(1).getCell(5).getNumericCellValue());
            assertEquals(3, workbook.getSheet("Связи позиций").getLastRowNum());
        }
    }

    @Test void unknownQuantitiesStayTextAndUnresolvedNeedsStayVisible() throws Exception {
        Map<String, Object> unknown = line("unknown", "warehouse-a", 2, null, null);
        unknown.put("availableQuantity", null); unknown.put("status", "unknown_stock");
        unknown.put("text", "=HYPERLINK(\"unexpected\")");
        var question = object("questionId", "question", "type", "unknown_stock", "message", "Нужен новый снимок", "lineIds", List.of("unknown"));
        Path output = temporary.resolve("unknown.xlsx");
        EquipmentReportWriter.write(output, check(List.of(unknown), List.of(question)));
        try (var workbook = WorkbookFactory.create(output.toFile())) {
            assertEquals(0, workbook.getSheet("Комплектация").getLastRowNum());
            assertEquals(0, workbook.getSheet("Нехватка").getLastRowNum());
            var source = workbook.getSheet("Связи позиций").getRow(1);
            assertEquals(CellType.STRING, source.getCell(1).getCellType());
            assertEquals("=HYPERLINK(\"unexpected\")", source.getCell(1).getStringCellValue());
            assertEquals("неизвестно", source.getCell(5).getStringCellValue());
            assertEquals("Нужен новый снимок", workbook.getSheet("Требует уточнения").getRow(1).getCell(0).getStringCellValue());
            assertTrue(workbook.getSheet("Сверка").getRow(2).getCell(1).getStringCellValue().contains("НЕПОЛНЫЙ"));
        }
    }

    @Test void catalogueExportsEveryDemandWithoutInventingWarehouseCoverageOrMergingDuplicateFileRows() throws Exception {
        Map<String, Object> first = catalogueLine("first", 2, "local-file-row-a", 8,
                object("total", 6, "repair", 1, "onHand", -1, "inUse", null, "reserved", 7, "free", new BigDecimal("-2.5")));
        Map<String, Object> duplicate = catalogueLine("duplicate", 3, "local-file-row-b", 12,
                object("total", null, "repair", null, "onHand", null, "inUse", null, "reserved", null, "free", null));
        Map<String, Object> unmatched = object("lineId", "unmatched", "text", "Неизвестный переходник", "requested", 4,
                "unit", "pcs", "status", "needs_item", "sourceIds", List.of("manual"));
        Map<String, Object> question = object("questionId", "source-context", "type", "source_context",
                "message", "Нужен снимок проекта и склада", "lineIds", List.of("first", "duplicate", "unmatched"),
                "resolvable", false, "requiredAction", "import_verified_snapshot");
        Map<String, Object> checked = object("mode", "catalogue", "identityKind", "file_row", "profileId", "Тестовый профиль",
                "companyId", "Тестовый профиль", "baseId", "local-profile", "snapshotId", "local-import",
                "source", object("name", "synthetic.xlsx", "sha256", "abcdef", "sheet", "Каталог"),
                "snapshotAt", null, "importedAt", "2026-11-17T15:42:00Z", "availabilityVerified", false, "complete", false,
                "draftId", "catalogue-draft", "draftRevision", 2, "lines", List.of(first, duplicate, unmatched),
                "questions", List.of(question));
        Path output = temporary.resolve("catalogue.xlsx");
        EquipmentReportWriter.write(output, checked);
        try (var workbook = WorkbookFactory.create(output.toFile(), null, true)) {
            assertEquals(6, workbook.getNumberOfSheets());
            assertNull(workbook.getSheet("Комплектация"));
            var demand = workbook.getSheet("Потребность");
            assertEquals(3, demand.getLastRowNum(), "Unmatched demand must remain in the handoff document");
            assertEquals(2, demand.getRow(1).getCell(2).getNumericCellValue());
            assertEquals(3, demand.getRow(2).getCell(2).getNumericCellValue());
            assertEquals(4, demand.getRow(3).getCell(2).getNumericCellValue());
            assertEquals("Неизвестный переходник", demand.getRow(3).getCell(1).getStringCellValue());
            assertEquals("неизвестно", demand.getRow(3).getCell(5).getStringCellValue());
            assertEquals(-2.5, demand.getRow(1).getCell(11).getNumericCellValue());
            assertEquals(-1, demand.getRow(1).getCell(8).getNumericCellValue());
            assertEquals("неизвестно", demand.getRow(2).getCell(11).getStringCellValue());
            assertEquals("неизвестно", demand.getRow(1).getCell(12).getStringCellValue());
            assertEquals("Каталог", demand.getRow(1).getCell(15).getStringCellValue());
            assertEquals(8, demand.getRow(1).getCell(16).getNumericCellValue());
            assertEquals(12, demand.getRow(2).getCell(16).getNumericCellValue());
            assertTrue(demand.getRow(0).getCell(17).getStringCellValue().contains("не ID 1С"));
            assertEquals("local-file-row-a", demand.getRow(1).getCell(17).getStringCellValue());
            assertEquals("local-file-row-b", demand.getRow(2).getCell(17).getStringCellValue());
            assertEquals("Не определена", workbook.getSheet("Нехватка").getRow(1).getCell(0).getStringCellValue());
            var sources = workbook.getSheet("Связи позиций");
            assertEquals("неизвестно", sources.getRow(1).getCell(11).getStringCellValue());
            assertEquals("неизвестно", sources.getRow(1).getCell(12).getStringCellValue());
            var summary = workbook.getSheet("Сверка");
            assertEquals("Профиль импорта", summary.getRow(3).getCell(0).getStringCellValue());
            assertEquals("неизвестно", summary.getRow(9).getCell(1).getStringCellValue());
            assertEquals("2026-11-17T15:42:00Z", summary.getRow(10).getCell(1).getStringCellValue());
            assertEquals("Нет", workbook.getSheet("Требует уточнения").getRow(1).getCell(4).getStringCellValue());
            assertEquals("Импортировать подтверждённый снимок из 1С", workbook.getSheet("Требует уточнения").getRow(1).getCell(5).getStringCellValue());
        }
    }

    @Test void approximateCatalogueExportListsShortageAndKeepsLongSourceListsWhole() throws Exception {
        List<String> ids = new java.util.ArrayList<>();
        for (int i = 0; i < 1000; i++) ids.add("00000000-0000-0000-0000-" + String.format("%012d", i));
        Map<String, Object> line = catalogueLine("big", 5, "local-file-row-a", 8,
                object("total", 3, "free", 3));
        line.put("selectedQuantity", 3); line.put("shortageQuantity", 2); line.put("status", "approx_shortage");
        line.put("sourceIds", ids);
        Map<String, Object> checked = object("mode", "catalogue", "identityKind", "file_row", "profileId", "P",
                "baseId", "b", "snapshotId", "s", "source", object("name", "f.xlsx", "sha256", "ab", "sheet", "S"),
                "draftId", "d", "draftRevision", 1, "lines", List.of(line), "questions", List.of());
        Path output = temporary.resolve("approx.xlsx");
        EquipmentReportWriter.write(output, checked);
        try (var workbook = WorkbookFactory.create(output.toFile(), null, true)) {
            var demand = workbook.getSheet("Потребность");
            assertEquals(3, demand.getRow(1).getCell(12).getNumericCellValue());
            assertEquals(2, demand.getRow(1).getCell(13).getNumericCellValue());
            var shortage = workbook.getSheet("Нехватка");
            assertEquals(2, shortage.getRow(1).getCell(2).getNumericCellValue());
            assertEquals(5, shortage.getRow(1).getCell(3).getNumericCellValue());
            var moved = workbook.getSheet("Источники строк");
            assertEquals(ids.size(), moved.getLastRowNum());
            assertTrue(workbook.getSheet("Связи позиций").getRow(1).getCell(4).getStringCellValue().length() < 1000);
        }
    }

    private static Map<String, Object> catalogueLine(String id, int requested, String itemId, int sourceRow,
                                                     Map<String, Object> quantities) {
        return object("lineId", id, "text", "Контроллер", "requested", requested, "unit", "pcs", "itemId", itemId,
                "itemName", "Контроллер одинакового названия", "code", "SAME", "status", "unknown_stock",
                "sourceName", "synthetic.xlsx", "sourceSheet", "Каталог", "sourceRow", sourceRow,
                "reportedQuantities", quantities, "sourceIds", List.of("manual:" + id));
    }

    private static Map<String, Object> check(List<Map<String, Object>> lines, List<Map<String, Object>> questions) {
        return object("draftId", "draft", "draftRevision", 3, "snapshotId", "snapshot", "snapshotAt", "2026-11-17T15:42:00Z",
                "companyId", "company", "baseId", "base", "project", object("id", "project", "name", "Проект"),
                "period", object("from", "2026-12-01T06:00:00Z", "to", "2026-12-03T15:00:00Z"),
                "availabilityBasis", "project_period", "complete", questions.isEmpty(), "primaryWarehouseId", "warehouse-a",
                "lines", lines, "questions", questions);
    }
    private static Map<String, Object> line(String id, String warehouse, int requested, Integer selected, Integer shortage) {
        return object("lineId", id, "text", "Контроллер", "requested", requested, "selectedQuantity", selected,
                "shortageQuantity", shortage, "availableQuantity", 3, "itemId", "item", "characteristicId", null,
                "itemName", "NovaStar MCTRL4K", "code", "CTRL", "variantName", null, "warehouseId", warehouse,
                "warehouseName", warehouse, "unit", "pcs", "status", "ready", "sourceIds", List.of("source:" + id));
    }
}
