package com.vjstb.ledscheme.service;

import static com.vjstb.ledscheme.equipment.EquipmentText.tr;

import com.vjstb.ledscheme.service.onec.OneCProtocol.AvailabilityResponse;
import com.vjstb.ledscheme.service.onec.OneCProtocol.LineResult;
import java.io.File;
import java.io.IOException;
import java.util.List;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.ss.usermodel.Workbook;

/** Два складских списка сохраняют дату снимка и неполноту сверки — это не бронь. */
public final class OneCReportWriter {
    private OneCReportWriter() {}

    public static void write(File file, String scope, AvailabilityResponse response, List<String> issues) throws IOException {
        Workbook workbook = SpecXlsxWriter.newWorkbook();
        Sheet info = SpecXlsxWriter.addSheet(workbook, tr("report.summary"), tr("report.parameter"), tr("report.value"));
        SpecXlsxWriter.addRow(info, tr("oneC.scope"), scope);
        SpecXlsxWriter.addRow(info, tr("oneC.project"), response.project().name());
        SpecXlsxWriter.addRow(info, tr("oneC.database"), response.baseId());
        SpecXlsxWriter.addRow(info, tr("report.warehouse"), response.warehouseId());
        SpecXlsxWriter.addRow(info, tr("report.periodStart"), response.period().from());
        SpecXlsxWriter.addRow(info, tr("report.periodEnd"), response.period().to());
        SpecXlsxWriter.addRow(info, tr("oneC.checkedAt"), response.snapshotAt());
        SpecXlsxWriter.addRow(info, tr("oneC.reservation"), tr("oneC.noReservation"));
        SpecXlsxWriter.addRow(info, tr("report.result"), issues.isEmpty() && "complete".equals(response.resultStatus())
                ? tr("oneC.allChecked") : tr("oneC.incomplete"));
        Sheet pick = SpecXlsxWriter.addSheet(workbook, tr("report.picking"), tr("report.item"), tr("oneC.pcs"), tr("report.sources"), tr("report.lineId"));
        Sheet shortage = SpecXlsxWriter.addSheet(workbook, tr("status.shortage"), tr("report.item"), tr("oneC.pcs"), tr("report.sources"), tr("report.lineId"));
        Sheet attention = SpecXlsxWriter.addSheet(workbook, tr("report.questions"), tr("oneC.itemOrSource"), tr("report.reason"), tr("report.sources"), tr("report.lineId"));
        // Техническая трассировка вынесена отдельно: рабочие списки остаются
        // короткими, а ошибочную строку всё равно можно найти в обеих системах.
        Sheet references = SpecXlsxWriter.addSheet(workbook, tr("report.itemLinks"), tr("report.lineId"), tr("oneC.itemId"),
                tr("oneC.variantId"), tr("report.sources"));
        for (String issue : issues) SpecXlsxWriter.addRow(attention, "AVE_TB", issue);
        for (LineResult line : response.lines()) {
            String name = line.itemName() == null ? line.itemId() : line.itemName();
            if (line.variantName() != null && !line.variantName().isBlank()) name += " — " + line.variantName();
            String sources = String.join("; ", line.sourceIds());
            SpecXlsxWriter.addRow(references, line.lineId(), line.itemId(), line.characteristicId(), sources);
            if (!line.calculated()) {
                SpecXlsxWriter.addRow(attention, name, line.errors().stream().map(e -> e.message())
                        .collect(java.util.stream.Collectors.joining("; ")), sources, line.lineId());
            } else {
                if (line.toPickQuantity() > 0) SpecXlsxWriter.addRow(pick, name, line.toPickQuantity(), sources, line.lineId());
                if (line.shortageQuantity() > 0) SpecXlsxWriter.addRow(shortage, name, line.shortageQuantity(), sources, line.lineId());
            }
        }
        for (Sheet sheet : List.of(info, pick, shortage, attention, references)) {
            SpecXlsxWriter.autoSizeColumns(sheet, sheet == info ? 2 : 4);
            for (int i = 0; i < (sheet == info ? 2 : 4); i++) {
                sheet.setColumnWidth(i, Math.min(sheet.getColumnWidth(i), 70 * 256));
            }
        }
        SpecXlsxWriter.write(workbook, file);
    }
}
