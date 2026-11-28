package com.vjstb.ledscheme.equipment.importer;

import static com.vjstb.ledscheme.equipment.EquipmentValues.*;
import java.nio.file.*;
import java.security.MessageDigest;
import java.math.BigDecimal;
import java.util.*;
import org.apache.poi.ss.usermodel.*;

/** User-defined column and content rules. Report labels never become verified 1C IDs. */
public final class MappedWorkbook {
    public record Recipe(String sheet, int firstRow, int lastRow, Map<String,Integer> columns,
                         String warehouse, String warehousePrefix, String skipPrefix,
                         List<String> warehouseNames, List<String> ignoredNames) {
        public Recipe {
            warehouse = warehouse == null ? "" : warehouse;
            warehousePrefix = warehousePrefix == null ? "" : warehousePrefix.strip();
            skipPrefix = skipPrefix == null ? "" : skipPrefix.strip();
            warehouseNames = warehouseNames == null ? List.of() : List.copyOf(warehouseNames);
            ignoredNames = ignoredNames == null ? List.of() : List.copyOf(ignoredNames);
        }
        /** Old saved profiles and callers have no explicit row rules. */
        public Recipe(String sheet, int firstRow, int lastRow, Map<String,Integer> columns,
                      String warehouse, String warehousePrefix, String skipPrefix) {
            this(sheet, firstRow, lastRow, columns, warehouse, warehousePrefix, skipPrefix, List.of(), List.of());
        }
    }
    public record Preview(List<String> sheets, List<List<String>> cells) { }
    public static final List<String> FIELDS = List.of("name","article","warehouse","total","repair","onHand","inUse","reserved","free");
    public static Preview preview(Path file, String selected) throws Exception {
        check(file);
        try (Workbook book = WorkbookFactory.create(file.toFile(), null, true)) {
            List<String> sheets = new ArrayList<>(); for (Sheet s : book) sheets.add(s.getSheetName());
            Sheet sheet = selected == null ? book.getSheetAt(0) : book.getSheet(selected);
            if (sheet == null) throw new IllegalArgumentException("Лист не найден");
            DataFormatter f = new DataFormatter(Locale.ROOT); List<List<String>> rows = new ArrayList<>();
            for (int i=0;i<=Math.min(sheet.getLastRowNum(),199);i++) {
                Row r=sheet.getRow(i); List<String> cells=new ArrayList<>();
                int width=r==null?0:Math.min(100,r.getLastCellNum());
                for(int c=0;c<width;c++) cells.add(f.formatCellValue(r.getCell(c)));
                rows.add(cells);
            }
            return new Preview(sheets,rows);
        }
    }
    public static Map<String,Object> read(Path file,String profile,Recipe recipe) throws Exception {
        check(file);
        if(profile==null||profile.isBlank()) throw new IllegalArgumentException("Укажите профиль компании");
        if(recipe.firstRow()<1||recipe.lastRow()<recipe.firstRow()||!recipe.columns().containsKey("name"))
            throw new IllegalArgumentException("Укажите столбец названия и диапазон строк");
        Set<Integer> unique=new HashSet<>();
        for(var e:recipe.columns().entrySet()) if(!FIELDS.contains(e.getKey())||e.getValue()<0||e.getValue()>16383||!unique.add(e.getValue()))
            throw new IllegalArgumentException("Столбцы должны быть разными и принадлежать таблице");
        Set<String> warehouseNames = new HashSet<>(), ignoredNames = new HashSet<>();
        recipe.warehouseNames().stream().filter(Objects::nonNull).map(MappedWorkbook::normalized).filter(v->!v.isEmpty()).forEach(warehouseNames::add);
        recipe.ignoredNames().stream().filter(Objects::nonNull).map(MappedWorkbook::normalized).filter(v->!v.isEmpty()).forEach(ignoredNames::add);
        if (!Collections.disjoint(warehouseNames, ignoredNames))
            throw new IllegalArgumentException("Одна строка не может быть одновременно складом и пропускаемым заголовком");
        long size=Files.size(file), stamp=Files.getLastModifiedTime(file).toMillis();
        String hash=hash(file); List<Map<String,Object>> rows=new ArrayList<>();
        try(Workbook book=WorkbookFactory.create(file.toFile(),null,true)) {
            Sheet sheet=book.getSheet(recipe.sheet()); if(sheet==null) throw new IllegalArgumentException("Лист не найден");
            DataFormatter f=new DataFormatter(Locale.ROOT); String warehouse=recipe.warehouse().strip();
            for(int i=recipe.firstRow()-1;i<=Math.min(sheet.getLastRowNum(),recipe.lastRow()-1);i++) {
                Row row=sheet.getRow(i); if(row==null) continue;
                String name=cell(row,recipe.columns().get("name"),f).strip();
                boolean any=false; for(int col:recipe.columns().values()) if(!cell(row,col,f).isBlank()) any=true;
                if(!any) continue;
                // Explicit row labels are essential: empty stock is also valid for real equipment.
                if(warehouseNames.contains(normalized(name))) { warehouse=name; continue; }
                if(ignoredNames.contains(normalized(name))) continue;
                if(!recipe.warehousePrefix().isBlank()&&name.regionMatches(true,0,recipe.warehousePrefix(),0,recipe.warehousePrefix().length())) {
                    warehouse=name.substring(recipe.warehousePrefix().length()).strip();
                    if(warehouse.isEmpty()) throw new IllegalArgumentException("Пустой склад в строке "+(i+1));
                    continue;
                }
                if(!recipe.skipPrefix().isBlank()&&name.startsWith(recipe.skipPrefix())) continue;
                if(name.isBlank()) throw new IllegalArgumentException("Нет названия в строке "+(i+1));
                Map<String,Object> data=object("sourceRow",i+1,"name",name);
                for(String field:FIELDS) {
                    if(field.equals("name"))continue;
                    String raw=cell(row,recipe.columns().get(field),f).strip();
                    if(field.equals("warehouse")) data.put("reportedWarehouse",raw.isEmpty()?empty(warehouse):raw);
                    else if(field.equals("article")) data.put(field,empty(raw));
                    else {
                        try { data.put(field,raw.isEmpty()?null:new BigDecimal(raw.replace("\u00a0","").replace("\u202f","").replace(" ","").replace(',','.'))); }
                        catch(NumberFormatException ex) { throw new IllegalArgumentException("Строка "+(i+1)+", "+field+": не число — "+raw); }
                    }
                }
                rows.add(data);
            }
        }
        if(rows.isEmpty())throw new IllegalArgumentException("В выбранном диапазоне нет позиций");
        if(Files.size(file)!=size||Files.getLastModifiedTime(file).toMillis()!=stamp||!hash(file).equals(hash))
            throw new IllegalArgumentException("Файл изменён во время чтения");
        return object("mutationId",UUID.randomUUID().toString(),"profileId",profile.strip(),"source",
                object("name",file.getFileName().toString(),"sha256",hash,"sheet",recipe.sheet()),"snapshotAt",null,"rows",rows);
    }
    private static String cell(Row row,Integer column,DataFormatter f) {
        if(column==null)return ""; Cell cell=row.getCell(column);
        if(cell!=null&&cell.getCellType()==CellType.FORMULA)throw new IllegalArgumentException("Сохраните выгрузку без формул");
        return f.formatCellValue(cell);
    }
    private static String normalized(String s){return s.replace('\u00a0',' ').strip().toLowerCase(Locale.ROOT);}
    private static Object empty(String s){return s.isEmpty()?null:s;}
    private static String hash(Path p)throws Exception{
        MessageDigest md=MessageDigest.getInstance("SHA-256");
        try(var in=Files.newInputStream(p)){byte[] b=new byte[65536];int n;while((n=in.read(b))!=-1)md.update(b,0,n);}
        return HexFormat.of().formatHex(md.digest());
    }
    private static void check(Path file)throws Exception{
        if(!file.getFileName().toString().toLowerCase(Locale.ROOT).endsWith(".xlsx")||Files.size(file)==0||Files.size(file)>64L*1024*1024)
            throw new IllegalArgumentException("Нужен XLSX до 64 МиБ, со значениями без формул");
        EquipmentWorkbookReader.preflight(file);
    }
}
