package com.vjstb.ledscheme.service;
import java.nio.file.*;
import java.util.*;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import static org.junit.jupiter.api.Assertions.*;
class CabinetBendXlsxTest {
    @TempDir Path dir;
    @Test void importsBothLimitsAndBlankDoesNotEraseAnExistingSpecification() throws Exception {
        Path file=dir.resolve("bend.xlsx");
        try(var book=new XSSFWorkbook()){
            var sheet=book.createSheet(LibraryXlsx.SHEET_CABINETS);
            String[] headers={"Название","Ширина, мм","Высота, мм","Разрешение по горизонтали, px","Разрешение по вертикали, px","maxConcaveAngleDeg","maxConvexAngleDeg"};
            var header=sheet.createRow(0);for(int i=0;i<headers.length;i++)header.createCell(i).setCellValue(headers[i]);
            var row=sheet.createRow(1);row.createCell(0).setCellValue("Test");
            for(int i=1;i<=2;i++)row.createCell(i).setCellValue(500);
            for(int i=3;i<=4;i++)row.createCell(i).setCellValue(128);
            row.createCell(5).setCellValue(0);row.createCell(6).setCellValue(7.5);
            try(var out=Files.newOutputStream(file)){book.write(out);}
        }
        var parsed=LibraryXlsx.parse(file.toFile());assertEquals(1,parsed.cabinets().size(),parsed.warnings().toString());
        var lib=new LibraryXlsx.Libraries(new ArrayList<>(),new ArrayList<>(),new ArrayList<>(),new ArrayList<>(),new ArrayList<>(),new ArrayList<>());
        LibraryXlsx.merge(parsed,lib);assertEquals(0.0,lib.cabinets().getFirst().getMaxConcaveAngleDeg());
        assertEquals(7.5,lib.cabinets().getFirst().getMaxConvexAngleDeg());
        try(var book=new XSSFWorkbook(file.toFile())){
            book.getSheetAt(0).getRow(1).getCell(5).setBlank();
            book.getSheetAt(0).getRow(1).getCell(6).setBlank();
            Path blank=dir.resolve("blank.xlsx");try(var out=Files.newOutputStream(blank)){book.write(out);}
            LibraryXlsx.merge(LibraryXlsx.parse(blank.toFile()),lib);
        }
        assertEquals(0.0,lib.cabinets().getFirst().getMaxConcaveAngleDeg());
        assertEquals(7.5,lib.cabinets().getFirst().getMaxConvexAngleDeg());
    }
}
