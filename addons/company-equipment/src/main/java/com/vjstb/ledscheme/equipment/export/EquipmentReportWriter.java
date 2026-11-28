package com.vjstb.ledscheme.equipment.export;

import static com.vjstb.ledscheme.equipment.EquipmentText.tr;

import static com.vjstb.ledscheme.equipment.EquipmentValues.*;

import java.io.IOException;
import java.io.OutputStream;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.apache.poi.ss.usermodel.Cell;
import org.apache.poi.ss.usermodel.CellStyle;
import org.apache.poi.ss.usermodel.FillPatternType;
import org.apache.poi.ss.usermodel.Font;
import org.apache.poi.ss.usermodel.IndexedColors;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.ss.usermodel.Workbook;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;

/**
 * Exports the checked draft, preserving unknown quantities and unanswered questions.
 * Workbook lists are grouped by the exact 1C target AND warehouse: the same stock
 * must not appear as several independent allocations just because it has several sources.
 */
public final class EquipmentReportWriter {
    private EquipmentReportWriter() {}

    public static void write(Path destination, Map<String, Object> checked) throws IOException {
        write(destination, checked, true);
    }

    public static void write(Path destination, Map<String, Object> checked, boolean overwrite) throws IOException {
        Path target = destination.toAbsolutePath().normalize();
        if (!target.getFileName().toString().toLowerCase(java.util.Locale.ROOT).endsWith(".xlsx")) {
            throw new IOException(tr("report.xlsxRequired"));
        }
        Path parent = target.getParent();
        Files.createDirectories(parent);
        Path temporary = Files.createTempFile(parent, ".equipment-", ".xlsx.tmp");
        try {
            try (Workbook workbook = new XSSFWorkbook()) {
                createWorkbook(workbook, checked);
                try (OutputStream stream = Files.newOutputStream(temporary)) { workbook.write(stream); }
            }
            if (!overwrite) {
                // No REPLACE_EXISTING: even another concurrent export cannot
                // silently replace a file created after the caller's precheck.
                Files.move(temporary, target);
            } else {
                try { Files.move(temporary, target, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING); }
                catch (AtomicMoveNotSupportedException ignored) { Files.move(temporary, target, StandardCopyOption.REPLACE_EXISTING); }
            }
        } finally { Files.deleteIfExists(temporary); }
    }

    private static void createWorkbook(Workbook workbook, Map<String, Object> checked) {
        CellStyle heading = workbook.createCellStyle();
        Font bold = workbook.createFont(); bold.setBold(true); heading.setFont(bold);
        heading.setFillForegroundColor(IndexedColors.GREY_25_PERCENT.getIndex());
        heading.setFillPattern(FillPatternType.SOLID_FOREGROUND);
        manualEntrySheet(workbook, heading, checked);
        if ("catalogue".equals(checked.get("mode"))) {
            createCatalogueWorkbook(workbook, heading, checked);
            formatSheets(workbook);
            return;
        }
        Sheet summary = sheet(workbook, heading, tr("report.summary"), tr("report.parameter"), tr("report.value"));
        Map<String, Object> project = map(checked.get("project"));
        Map<String, Object> period = map(checked.get("period"));
        add(summary, tr("report.purpose"), tr("report.manualEntry"));
        add(summary, tr("report.result"), Boolean.TRUE.equals(checked.get("complete"))
                ? tr("report.completed")
                : tr("report.incomplete"));
        add(summary, tr("report.company"), checked.get("companyId"));
        add(summary, tr("report.database"), checked.get("baseId"));
        add(summary, tr("report.project"), project.get("name"));
        add(summary, tr("report.projectCode"), project.get("code"));
        add(summary, tr("report.projectId"), project.get("id"));
        add(summary, tr("report.aveProject"), checked.get("aveProjectId"));
        add(summary, tr("report.primaryWarehouse"), checked.get("primaryWarehouseId"));
        add(summary, tr("report.snapshot"), checked.get("snapshotId"));
        add(summary, tr("report.snapshotTime"), checked.get("snapshotAt"));
        add(summary, tr("report.availabilityBasis"), "project_period".equals(checked.get("availabilityBasis"))
                ? tr("report.projectPeriod") : tr("report.currentOnly"));
        add(summary, tr("report.periodStart"), period.get("from"));
        add(summary, tr("report.periodEnd"), period.get("to"));
        add(summary, tr("report.draft"), checked.get("draftId"));
        add(summary, tr("report.revision"), checked.get("draftRevision"));

        Sheet pick = sheet(workbook, heading, tr("report.picking"), tr("report.itemCode"), tr("report.item"), tr("report.variant"),
                tr("report.warehouse"), tr("report.unit"), tr("report.picked"), tr("report.fullDemand"), tr("report.itemId"), tr("report.variantId"), tr("report.warehouseId"), tr("report.lines"));
        Sheet shortage = sheet(workbook, heading, tr("status.shortage"), tr("report.itemCode"), tr("report.item"), tr("report.variant"),
                tr("report.warehouse"), tr("report.unit"), tr("report.shortBy"), tr("report.fullDemand"), tr("report.picked"), tr("report.lines"));
        Sheet questions = sheet(workbook, heading, tr("report.questions"), tr("report.question"), tr("report.reason"), tr("report.lines"), tr("report.questionId"));
        Sheet sources = sheet(workbook, heading, tr("report.itemLinks"), tr("report.lineId"), tr("report.originalDemand"), tr("report.required"),
                tr("report.picked"), tr("status.shortage"), tr("report.availableInSnapshot"), tr("report.status"), tr("report.itemId"), tr("report.variantId"),
                tr("report.warehouseId"), tr("report.sources"), tr("report.total"), tr("report.repair"), tr("report.unavailable"), tr("report.busy"), tr("report.allocated"));

        Map<String, Group> groups = new LinkedHashMap<>();
        List<String[]> overflow = new ArrayList<>();
        for (Map<String, Object> line : rows(checked.get("lines"))) {
            add(sources, line.get("lineId"), line.get("text"), line.get("requested"), line.get("selectedQuantity"),
                    line.get("shortageQuantity"), line.get("availableQuantity"), statusTitle(line.get("status")),
                    line.get("itemId"), line.get("characteristicId"), line.get("warehouseId"), idsCell(overflow, line),
                    line.get("stockQuantity"), line.get("repairQuantity"), line.get("unavailableQuantity"),
                    line.get("busyQuantity"), line.get("projectAllocatedQuantity"));
            if (line.get("selectedQuantity") instanceof Number && line.get("shortageQuantity") instanceof Number) {
                String key = text(line, "itemId") + "/" + text(line, "characteristicId") + "/" + text(line, "warehouseId");
                groups.computeIfAbsent(key, ignored -> new Group(line)).add(line);
            }
        }
        for (Group group : groups.values()) {
            Map<String, Object> line = group.example;
            if (group.selected > 0) add(pick, line.get("code"), line.get("itemName"), line.get("variantName"),
                    line.get("warehouseName"), line.get("unit"), group.selected, group.requested,
                    line.get("itemId"), line.get("characteristicId"), line.get("warehouseId"), String.join("; ", group.lineIds));
            if (group.shortage > 0) add(shortage, line.get("code"), line.get("itemName"), line.get("variantName"),
                    line.get("warehouseName"), line.get("unit"), group.shortage, group.requested, group.selected,
                    String.join("; ", group.lineIds));
        }
        for (Map<String, Object> question : rows(checked.get("questions"))) {
            add(questions, question.get("message"), question.get("type"), join(question.get("lineIds")), question.get("questionId"));
        }
        overflowSheet(workbook, heading, overflow);
        formatSheets(workbook);
    }

    /**
     * A file row is evidence about a catalogue entry, not an allocation. In this
     * mode every demand row is exported separately, even when no item was chosen,
     * and duplicate names/codes must retain their original sheet and row number.
     */
    private static void createCatalogueWorkbook(Workbook workbook, CellStyle heading, Map<String, Object> checked) {
        Map<String, Object> source = map(checked.get("source"));
        Sheet summary = sheet(workbook, heading, tr("report.summary"), tr("report.parameter"), tr("report.value"));
        add(summary, tr("report.purpose"), tr("report.cataloguePurpose"));
        add(summary, tr("report.result"), tr("report.catalogueResult"));
        add(summary, tr("report.profile"), checked.get("profileId"));
        add(summary, tr("report.profileId"), checked.get("baseId"));
        add(summary, tr("report.importId"), checked.get("snapshotId"));
        add(summary, tr("report.sourceFile"), source.get("name"));
        add(summary, tr("report.fileHash"), source.get("sha256"));
        add(summary, tr("report.sourceSheet"), source.get("sheet"));
        add(summary, tr("report.sourceDate"), checked.get("snapshotAt"));
        add(summary, tr("report.importDate"), checked.get("importedAt"));
        add(summary, tr("report.aveProject"), checked.get("aveProjectId"));
        add(summary, tr("report.project"), tr("report.unspecified"));
        add(summary, tr("report.periodAndWarehouse"), tr("report.unspecifiedPlural"));
        add(summary, tr("report.stock"), tr("report.stockNote"));
        add(summary, tr("report.rowIds"), tr("report.rowIdsNote"));
        add(summary, tr("report.draft"), checked.get("draftId"));
        add(summary, tr("report.revision"), checked.get("draftRevision"));

        Sheet demand = sheet(workbook, heading, tr("report.demand"), tr("report.demandLineId"), tr("report.originalDemand"),
                tr("report.requested"), tr("report.demandUnit"), tr("report.article"), tr("report.sourceItem"), tr("report.sourceTotal"),
                tr("report.sourceRepair"), tr("report.sourceOnHand"), tr("report.sourceInUse"), tr("report.sourceReserved"),
                tr("report.sourceFree"), tr("report.picked"), tr("status.shortage"), tr("report.sourceFile"), tr("report.sourceSheet"),
                tr("report.sourceRow"), tr("report.localRowId"), tr("report.demandStatus"), tr("report.groupPath"));
        Sheet shortage = sheet(workbook, heading, tr("status.shortage"), tr("report.itemCode"), tr("report.item"),
                tr("report.shortBy"), tr("report.fullDemand"), tr("report.picked"), tr("report.lines"));
        // The same report row can be requested by several lines: its free balance is one pool.
        Map<String, Group> shortages = new LinkedHashMap<>();
        boolean anyNumbers = false;
        for (Map<String, Object> line : rows(checked.get("lines"))) {
            if (!(line.get("selectedQuantity") instanceof Number) || !(line.get("shortageQuantity") instanceof Number)) continue;
            anyNumbers = true;
            shortages.computeIfAbsent(text(line, "itemId"), ignored -> new Group(line)).add(line);
        }
        for (Group group : shortages.values()) {
            if (group.shortage > 0) add(shortage, group.example.get("code"), group.example.get("itemName"), group.shortage,
                    group.requested, group.selected, String.join("; ", group.lineIds));
        }
        if (!anyNumbers) add(shortage, tr("report.undetermined"), tr("report.shortageNeedsData"));
        Sheet questions = sheet(workbook, heading, tr("report.questions"), tr("report.question"), tr("report.reason"), tr("report.lines"),
                tr("report.questionId"), tr("report.resolvable"), tr("report.requiredAction"));
        Sheet sources = sheet(workbook, heading, tr("report.itemLinks"), tr("report.demandLineId"), tr("report.originalDemand"),
                tr("report.requested"), tr("report.sourceKey"), tr("report.sources"), tr("report.localRowId"),
                tr("report.sourceFile"), tr("report.sourceSheet"), tr("report.sourceRow"), tr("report.verifiedIdentity"), tr("report.sourceUnit"),
                tr("report.warehousePicked"), tr("status.shortage"), tr("report.projectAvailability"));
        List<String[]> overflow = new ArrayList<>();
        for (Map<String, Object> line : rows(checked.get("lines"))) {
            Map<String, Object> reported = map(line.get("reportedQuantities"));
            add(demand, line.get("lineId"), line.get("text"), line.get("requested"), line.get("unit"),
                    line.get("code"), line.get("itemName"), reported.get("total"), reported.get("repair"),
                    reported.get("onHand"), reported.get("inUse"), reported.get("reserved"), reported.get("free"),
                    line.get("selectedQuantity"), line.get("shortageQuantity"), line.get("sourceName"), line.get("sourceSheet"), line.get("sourceRow"),
                    line.get("itemId"), statusTitle(line.get("status")),
                    line.get("groupPath") instanceof List<?> path ? join(path.stream().map(Object::toString).collect(java.util.stream.Collectors.joining(" / "))) : null);
            add(sources, line.get("lineId"), line.get("text"), line.get("requested"), line.get("sourceKey"),
                    idsCell(overflow, line), line.get("itemId"), line.get("sourceName"), line.get("sourceSheet"),
                    line.get("sourceRow"), tr("report.unconfirmed"), null, null, null, tr("report.unchecked"));
        }
        for (Map<String, Object> question : rows(checked.get("questions"))) {
            add(questions, question.get("message"), question.get("type"), join(question.get("lineIds")),
                    question.get("questionId"), Boolean.TRUE.equals(question.get("resolvable")) ? tr("value.yes") : tr("value.no"),
                    "import_verified_snapshot".equals(question.get("requiredAction"))
                            ? tr("report.importVerified") : question.get("requiredAction"));
        }
        overflowSheet(workbook, heading, overflow);
    }

    /** Human-facing list first; underlying evidence and unresolved demand remain on the other sheets. */
    private static void manualEntrySheet(Workbook workbook,CellStyle heading,Map<String,Object> checked){
        Sheet manual=sheet(workbook,heading,"Ввод в 1С","Код","Точное название","Характеристика","Склад","Ед.","К вводу","Полная потребность","Нехватка","Проверка","Проект 1С","Снимок","Источники");
        Map<String,Group> groups=new LinkedHashMap<>();
        for(var line:rows(checked.get("lines"))){
            if(text(line,"itemId").isBlank()||!(line.get("selectedQuantity") instanceof Number n)||n.longValue()<=0)continue;
            String key=text(line,"itemId")+"/"+text(line,"characteristicId")+"/"+text(line,"warehouseId")+"/"+text(line,"warehouseName");
            groups.computeIfAbsent(key,k->new Group(line)).add(line);
        }
        for(Group g:groups.values()){
            var line=g.example;
            add(manual,line.get("code"),line.get("itemName"),line.get("variantName"),line.get("warehouseName"),line.get("unit"),g.selected,g.requested,g.shortage,
                    Boolean.TRUE.equals(checked.get("approximate"))?"По отчёту; проверить в 1С. Бронь не создана":"По снимку; бронь не создана",
                    map(checked.get("project")).get("name"),checked.get("snapshotAt"),String.join("; ",g.lineIds));
        }
        manual.getFooter().setCenter("Для ручного ввода. Бронь не создана. Неразобранные строки — на листах сверки.");
        manual.setRepeatingRows(new org.apache.poi.ss.util.CellRangeAddress(0,0,-1,-1));manual.getPrintSetup().setLandscape(true);
    }

    /** Excel cells hold 32767 characters; a long list of source UUIDs moves to its own sheet instead of being cut. */
    private static final int CELL_LIMIT = 30_000;

    private static String idsCell(List<String[]> overflow, Map<String, Object> line) {
        String joined = join(line.get("sourceIds"));
        if (joined.length() <= CELL_LIMIT) return joined;
        List<?> ids = (List<?>) line.get("sourceIds");
        for (Object id : ids) overflow.add(new String[] {text(line, "lineId"), text(id)});
        return tr("report.sourcesMoved", ids.size());
    }

    private static void overflowSheet(Workbook workbook, CellStyle heading, List<String[]> overflow) {
        if (overflow.isEmpty()) return;
        Sheet sheet = sheet(workbook, heading, tr("report.sourceIdsSheet"), tr("report.lineId"), tr("report.sourceId"));
        for (String[] pair : overflow) add(sheet, pair[0], pair[1]);
    }

    private static void formatSheets(Workbook workbook) {
        for (Sheet s : workbook) {
            s.createFreezePane(0, 1);
            if(s.getLastRowNum()>0)s.setAutoFilter(new org.apache.poi.ss.util.CellRangeAddress(0,s.getLastRowNum(),0,s.getRow(0).getLastCellNum()-1));
            int width = s.getRow(0).getLastCellNum();
            for (int c = 0; c < width; c++) {
                s.autoSizeColumn(c);
                s.setColumnWidth(c, Math.max(12 * 256, Math.min(s.getColumnWidth(c) + 512, 70 * 256)));
            }
        }
    }

    private static Sheet sheet(Workbook workbook, CellStyle heading, String name, String... columns) {
        Sheet sheet = workbook.createSheet(name); Row row = sheet.createRow(0);
        for (int i = 0; i < columns.length; i++) { Cell cell = row.createCell(i); cell.setCellValue(columns[i]); cell.setCellStyle(heading); }
        return sheet;
    }
    private static void add(Sheet sheet, Object... values) {
        Row row = sheet.createRow(sheet.getLastRowNum() + 1);
        for (int i = 0; i < values.length; i++) {
            Cell cell = row.createCell(i);
            Object value = values[i];
            if (value instanceof Number n) cell.setCellValue(n.doubleValue());
            else cell.setCellValue(value == null ? tr("value.unknown") : text(value));
        }
    }
    private static String join(Object value) {
        if (value instanceof List<?> list) return list.stream().map(v -> text(v)).collect(java.util.stream.Collectors.joining("; "));
        return text(value);
    }
    private static final class Group {
        final Map<String, Object> example;
        final List<String> lineIds = new ArrayList<>();
        long selected, requested, shortage;
        Group(Map<String, Object> example) { this.example = example; }
        void add(Map<String, Object> line) {
            selected += integer(line.get("selectedQuantity")); requested += integer(line.get("requested"));
            shortage += integer(line.get("shortageQuantity")); lineIds.add(text(line, "lineId"));
        }
    }
}
