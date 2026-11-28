package com.vjstb.ledscheme.equipment.importer;
import java.nio.file.*;
import java.util.*;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import static org.junit.jupiter.api.Assertions.*;
import static com.vjstb.ledscheme.equipment.EquipmentValues.*;
/** Real workbook fixtures exercise reordered columns, group rows, decimal commas and invalid mappings. */
class MappedWorkbookTest {
    @TempDir Path directory;
    private Path fixture(boolean bad)throws Exception{
        Path path=directory.resolve("report.xlsx");try(var wb=new XSSFWorkbook()){
            var sheet=wb.createSheet("Report");sheet.createRow(0).createCell(0).setCellValue("Title");
            sheet.createRow(1).createCell(1).setCellValue("Склад: Main");
            var row=sheet.createRow(2);row.createCell(0).setCellValue("0012");row.createCell(1).setCellValue("Beam");row.createCell(3).setCellValue(bad?"bad":"1 234,5");
            sheet.createRow(3).createCell(1).setCellValue("Итого 1234");try(var out=Files.newOutputStream(path)){wb.write(out);}}
        return path;
    }
    private MappedWorkbook.Recipe recipe(){return new MappedWorkbook.Recipe("Report",2,100,Map.of("name",1,"article",0,"free",3),"","Склад:","Итого");}
    @Test void mapsColumnsAndWarehouseSectionsWithoutImportingTotals()throws Exception{
        var value=MappedWorkbook.read(fixture(false),"Profile",recipe());var data=rows(value.get("rows"));assertEquals(1,data.size());assertEquals("0012",data.getFirst().get("article"));assertEquals("Main",data.getFirst().get("reportedWarehouse"));assertEquals(1234.5,((Number)data.getFirst().get("free")).doubleValue());assertEquals(3,data.getFirst().get("sourceRow"));
    }
    @Test void invalidNumericCellDoesNotYieldPartialImport()throws Exception{Path file=fixture(true);assertThrows(IllegalArgumentException.class,()->MappedWorkbook.read(file,"P",recipe()));}
    @Test void duplicateColumnAssignmentsAreRejected()throws Exception{Path file=fixture(false);assertThrows(IllegalArgumentException.class,()->MappedWorkbook.read(file,"P",new MappedWorkbook.Recipe("Report",2,4,Map.of("name",1,"free",1),"","","")));}
    @Test void exactWarehouseRowsPropagateAcrossGroupsAndExplicitColumnWins()throws Exception {
        Path file=directory.resolve("warehouses.xlsx");
        try(var book=new XSSFWorkbook()) {
            var sheet=book.createSheet("S");
            String[] names={"Основной", "Кабели", "Кабель без остатка", "Запасной", "Кабель", "Кабель с отдельным складом"};
            for(int i=0;i<names.length;i++)sheet.createRow(i).createCell(0).setCellValue(names[i]);
            sheet.getRow(0).createCell(1).setCellValue(100); // warehouse summary is not equipment
            sheet.getRow(4).createCell(1).setCellValue(0);
            sheet.getRow(5).createCell(2).setCellValue("Отдельный");
            try(var out=Files.newOutputStream(file)){book.write(out);}
        }
        var recipe=new MappedWorkbook.Recipe("S",1,6,Map.of("name",0,"free",1,"warehouse",2),"","","",
                List.of(" основной ","Запасной"),List.of("Кабели"));
        var data=rows(MappedWorkbook.read(file,"P",recipe).get("rows"));
        assertEquals(3,data.size());assertEquals("Основной",data.get(0).get("reportedWarehouse"));
        assertNull(data.get(0).get("free"));assertEquals("Запасной",data.get(1).get("reportedWarehouse"));
        assertEquals(0,((Number)data.get(1).get("free")).intValue());
        assertEquals("Отдельный",data.get(2).get("reportedWarehouse"));
        assertEquals(3,data.get(0).get("sourceRow"));
    }
    @Test void oldProfilesLoadAndNewRowRulesSurviveSaving()throws Exception {
        var mapper=new com.fasterxml.jackson.databind.ObjectMapper();
        var old=mapper.readValue("{\"sheet\":\"S\",\"firstRow\":1,\"lastRow\":9,\"columns\":{\"name\":0}}",MappedWorkbook.Recipe.class);
        assertTrue(old.warehouseNames().isEmpty());assertEquals("",old.warehousePrefix());
        var recipe=new MappedWorkbook.Recipe("S",1,9,Map.of("name",0),"","","",List.of("Main"),List.of("Group"));
        assertEquals(recipe,mapper.readValue(mapper.writeValueAsString(recipe),MappedWorkbook.Recipe.class));
    }
    @Test void contradictoryRowRulesAreRejected()throws Exception {
        Path file=fixture(false);
        assertThrows(IllegalArgumentException.class,()->MappedWorkbook.read(file,"P",
                new MappedWorkbook.Recipe("Report",2,4,Map.of("name",1),"","","",List.of("Main"),List.of(" main "))));
    }
}
