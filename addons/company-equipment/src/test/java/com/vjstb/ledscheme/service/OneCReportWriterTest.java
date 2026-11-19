package com.vjstb.ledscheme.service;

import com.vjstb.ledscheme.service.onec.OneCProtocol.*;
import java.nio.file.Path;
import java.util.List;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import static org.junit.jupiter.api.Assertions.*;

/** Неполная сверка не должна выглядеть подтверждённой комплектацией в выгруженном Excel. */
class OneCReportWriterTest {
    @Test void exportSeparatesShortageAndKeepsUnmappedRowsVisible(@TempDir Path directory) throws Exception {
        LineResult line = new LineResult("line", "item", null, "Контроллер", null, 4, "pcs",
                List.of("node:1"), 3, 0, 0, 3, 3, 1, "shortage", List.of());
        LineResult invalid = new LineResult("invalid-line", "missing-item", "missing-variant", null, null, 1, "pcs",
                List.of("node:2", "node:3"), null, null, null, null, null, null, "invalid",
                List.of(new LineError("ITEM_NOT_FOUND", "Позиция отсутствует")));
        AvailabilityResponse response = new AvailabilityResponse("1.0", "base", "request", "2026-11-17T10:00:00Z",
                true, "needs_attention", new Project("project", "Форум"), "warehouse",
                new Period("2026-12-01T10:00:00Z", "2026-12-02T10:00:00Z"), List.of(line, invalid));
        Path output = directory.resolve("lists.xlsx");
        OneCReportWriter.write(output.toFile(), "Один лист", response, List.of("Плазма: не сопоставлено"));
        try (XSSFWorkbook workbook = new XSSFWorkbook(output.toFile())) {
            assertEquals(3, workbook.getSheet("Комплектация").getRow(1).getCell(1).getNumericCellValue());
            assertEquals(1, workbook.getSheet("Нехватка").getRow(1).getCell(1).getNumericCellValue());
            assertEquals("Плазма: не сопоставлено", workbook.getSheet("Требует уточнения").getRow(1).getCell(1).getStringCellValue());
            assertEquals("node:2; node:3", workbook.getSheet("Требует уточнения").getRow(2).getCell(2).getStringCellValue());
            assertEquals("invalid-line", workbook.getSheet("Требует уточнения").getRow(2).getCell(3).getStringCellValue());
            assertEquals("missing-item", workbook.getSheet("Связи позиций").getRow(2).getCell(1).getStringCellValue());
            assertEquals("missing-variant", workbook.getSheet("Связи позиций").getRow(2).getCell(2).getStringCellValue());
            assertTrue(workbook.getSheet("Сверка").getRow(8).getCell(1).getStringCellValue().contains("Не выполнено"));
            assertTrue(workbook.getSheet("Сверка").getRow(9).getCell(1).getStringCellValue().contains("Неполный"));
        }
    }
}
