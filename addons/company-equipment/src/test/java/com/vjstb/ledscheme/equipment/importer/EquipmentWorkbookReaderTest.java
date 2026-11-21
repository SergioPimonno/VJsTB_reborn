package com.vjstb.ledscheme.equipment.importer;

import static com.vjstb.ledscheme.equipment.EquipmentValues.*;
import static org.junit.jupiter.api.Assertions.*;

import java.math.BigDecimal;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** Blank and signed balances are evidence, not zero stock; identical rows remain distinct. */
class EquipmentWorkbookReaderTest {
    @TempDir Path temporary;
    private static final String[] HEADERS = {"Артикул", "  Номенклатура", "Всего", "Ремонт", "На складе", "В работе", "Зарезервировано", "Свободный остаток"};

    @Test void keepsDuplicatesGroupRowsSignedFractionsBlankCellsAndFileIdentity() throws Exception {
        Path file = temporary.resolve("equipment.xlsx");
        try (var workbook = new XSSFWorkbook()) {
            Sheet sheet = table(workbook);
            Row first = sheet.createRow(1); first.createCell(0).setCellValue("0001"); first.createCell(1).setCellValue("Одинаковая модель");
            first.createCell(2).setCellValue(10.5); first.createCell(4).setCellValue(-2); first.createCell(7).setCellValue(-3.25);
            Row duplicate = sheet.createRow(2); duplicate.createCell(0).setCellValue("0001"); duplicate.createCell(1).setCellValue("Одинаковая модель");
            duplicate.createCell(2).setCellValue(" 1,25 "); duplicate.createCell(7).setCellValue(" ");
            sheet.createRow(3).createCell(1).setCellValue("Название группы без остатков");
            sheet.createRow(4); sheet.createRow(6).createCell(2).setCellValue(0);
            try (var out = Files.newOutputStream(file)) { workbook.write(out); }
        }
        byte[] before = Files.readAllBytes(file);
        Map<String, Object> params = EquipmentWorkbookReader.read(file, "Тестовый профиль");
        assertArrayEquals(before, Files.readAllBytes(file), "Reader must not rewrite the source workbook");
        assertEquals(HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(before)), map(params.get("source")).get("sha256"));
        assertEquals("Тестовый профиль", params.get("profileId")); assertNull(params.get("snapshotAt"));
        List<Map<String, Object>> rows = rows(params.get("rows")); assertEquals(4, rows.size());
        assertEquals(List.of(2, 3, 4, 7), rows.stream().map(row -> row.get("sourceRow")).toList());
        assertEquals("0001", rows.get(0).get("article")); assertEquals("0001", rows.get(1).get("article"));
        assertEquals(new BigDecimal("-3.25"), rows.get(0).get("free"));
        assertEquals(new BigDecimal("1.25"), rows.get(1).get("total"));
        assertNull(rows.get(1).get("free")); assertNull(rows.get(2).get("total")); assertNull(rows.get(3).get("name"));
        assertEquals(BigDecimal.ZERO, rows.get(3).get("total"));
    }

    @Test void indentedRowsGetAncestorGroupsAndFlatFilesGetNoTree() throws Exception {
        Path tree = temporary.resolve("tree.xlsx");
        try (var workbook = new XSSFWorkbook()) {
            Sheet sheet = table(workbook);
            String[][] rows = {{"Оборудование", "0"}, {"1. Владелец", "0"}, {"Видео", "1"}, {"Панель", "2"}, {"Видео СКЛАД 2", "1"}, {"Панель", "2"}};
            for (int i = 0; i < rows.length; i++) {
                Row row = sheet.createRow(i + 1);
                var cell = row.createCell(1); cell.setCellValue(rows[i][0]);
                var style = workbook.createCellStyle(); style.setIndention(Short.parseShort(rows[i][1])); cell.setCellStyle(style);
                row.createCell(7).setCellValue(i);
            }
            try (var out = Files.newOutputStream(tree)) { workbook.write(out); }
        }
        List<Map<String, Object>> parsed = rows(EquipmentWorkbookReader.read(tree, "t").get("rows"));
        assertNull(parsed.get(1).get("path"), "a depth-0 row replaces its depth-0 sibling and has no ancestors");
        assertEquals(List.of("1. Владелец", "Видео"), parsed.get(3).get("path"));
        assertEquals(List.of("1. Владелец", "Видео СКЛАД 2"), parsed.get(5).get("path"));
        Path flat = temporary.resolve("flat.xlsx");
        try (var workbook = new XSSFWorkbook()) {
            Row row = table(workbook).createRow(1); row.createCell(1).setCellValue("Модель"); row.createCell(7).setCellValue(1);
            try (var out = Files.newOutputStream(flat)) { workbook.write(out); }
        }
        assertNull(rows(EquipmentWorkbookReader.read(flat, "t").get("rows")).get(0).get("path"));
    }

    @Test void rejectsFormulaInsteadOfEvaluatingCachedOrExternalValues() throws Exception {
        Path file = temporary.resolve("formula.xlsx");
        try (var workbook = new XSSFWorkbook()) {
            Row row = table(workbook).createRow(1); row.createCell(1).setCellValue("Модель"); row.createCell(7).setCellFormula("1+1");
            try (var out = Files.newOutputStream(file)) { workbook.write(out); }
        }
        assertTrue(assertThrows(Exception.class, () -> EquipmentWorkbookReader.read(file, "test")).getMessage().contains("Формулы"));
    }

    @Test void rejectsNonblankNonnumericBalanceWithSourceLocation() throws Exception {
        Path file = temporary.resolve("text.xlsx");
        try (var workbook = new XSSFWorkbook()) {
            Row row = table(workbook).createRow(1); row.createCell(1).setCellValue("Модель"); row.createCell(7).setCellValue("много");
            try (var out = Files.newOutputStream(file)) { workbook.write(out); }
        }
        String error = assertThrows(IllegalArgumentException.class, () -> EquipmentWorkbookReader.read(file, "test")).getMessage();
        assertTrue(error.contains("Строка 2")); assertTrue(error.contains("free"));
    }

    @Test void rejectsOutOfLimitRowBeforeLoadingWorkbook() throws Exception {
        Path file = temporary.resolve("large.xlsx");
        try (var workbook = new XSSFWorkbook()) {
            table(workbook).createRow(100_021).createCell(1).setCellValue("слишком далеко");
            try (var out = Files.newOutputStream(file)) { workbook.write(out); }
        }
        assertTrue(assertThrows(Exception.class, () -> EquipmentWorkbookReader.read(file, "test")).getMessage().contains("Номер строки"));
    }
    private static Sheet table(XSSFWorkbook workbook) {
        Sheet sheet = workbook.createSheet("Оборудование"); Row header = sheet.createRow(0);
        for (int column = 0; column < HEADERS.length; column++) header.createCell(column).setCellValue(HEADERS[column]);
        return sheet;
    }
}
