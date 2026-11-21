package com.vjstb.ledscheme.equipment.importer;

import static com.vjstb.ledscheme.equipment.EquipmentText.tr;

import static com.vjstb.ledscheme.equipment.EquipmentValues.*;

import java.io.InputStream;
import java.math.BigDecimal;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;
import javax.xml.XMLConstants;
import javax.xml.parsers.SAXParserFactory;
import org.apache.poi.ss.usermodel.Cell;
import org.apache.poi.ss.usermodel.CellType;
import org.apache.poi.ss.usermodel.DataFormatter;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.ss.usermodel.Workbook;
import org.apache.poi.ss.usermodel.WorkbookFactory;
import org.apache.poi.ss.util.NumberToTextConverter;
import org.xml.sax.Attributes;
import org.xml.sax.SAXException;
import org.xml.sax.helpers.DefaultHandler;

/**
 * Reads the eight-column equipment table as reported evidence, never as a verified
 * warehouse snapshot. Duplicates and negative balances survive unchanged. There is
 * deliberately no formula evaluator or external-link resolution in this importer.
 */
public final class EquipmentWorkbookReader {
    private static final long MAX_FILE_BYTES = 64L * 1024 * 1024;
    private static final long MAX_UNPACKED_BYTES = 128L * 1024 * 1024;
    private static final int MAX_ROWS = 100_000;
    private static final Map<String, String> HEADERS = Map.of(
            "артикул", "article", "номенклатура", "name", "всего", "total", "ремонт", "repair",
            "на складе", "onHand", "в работе", "inUse", "зарезервировано", "reserved", "свободный остаток", "free");

    private EquipmentWorkbookReader() { }

    public static Map<String, Object> read(Path path, String profileId) throws Exception {
        if (profileId == null || profileId.isBlank()) throw new IllegalArgumentException(tr("import.profileRequired"));
        if (!path.getFileName().toString().toLowerCase(Locale.ROOT).endsWith(".xlsx"))
            throw new IllegalArgumentException(tr("import.xlsxRequired"));
        long size = Files.size(path);
        if (size == 0 || size > MAX_FILE_BYTES) throw new IllegalArgumentException(tr("import.fileSize"));
        long modified = Files.getLastModifiedTime(path).toMillis();
        preflight(path);
        String hash = sha256(path);
        List<Map<String, Object>> rows = new ArrayList<>();
        String sourceSheet;
        try (Workbook workbook = WorkbookFactory.create(path.toFile(), null, true)) {
            Header header = findHeader(workbook);
            Sheet sheet = header.sheet; sourceSheet = sheet.getSheetName();
            DataFormatter formatter = new DataFormatter(Locale.ROOT);
            // 1C reports keep the group tree only as cell indentation: remember the ancestors of every row.
            List<Integer> depths = new ArrayList<>(); List<String> names = new ArrayList<>();
            int maxDepth = 0;
            for (int index = header.rowIndex + 1; index <= sheet.getLastRowNum(); index++) {
                Row row = sheet.getRow(index);
                if (row == null || empty(row)) continue;
                if (rows.size() >= MAX_ROWS) throw new IllegalArgumentException(tr("import.fileRows"));
                Map<String, Object> data = new LinkedHashMap<>(); data.put("sourceRow", index + 1);
                for (var column : header.columns.entrySet()) {
                    Cell cell = row.getCell(column.getValue(), Row.MissingCellPolicy.RETURN_BLANK_AS_NULL);
                    data.put(column.getKey(), column.getKey().equals("article") || column.getKey().equals("name")
                            ? cell == null ? null : formatter.formatCellValue(cell)
                            : numericEvidence(cell, index + 1, column.getKey()));
                }
                // Do not quietly discard an otherwise populated row outside the
                // declared table: the user must see that its shape is unsupported.
                boolean supportedContent = data.entrySet().stream().anyMatch(entry -> !entry.getKey().equals("sourceRow")
                        && entry.getValue() != null && !text(entry.getValue()).isBlank());
                if (!supportedContent) throw new IllegalArgumentException(tr("import.extraColumns", (index + 1)));
                int depth = indent(row);
                maxDepth = Math.max(maxDepth, depth);
                while (!depths.isEmpty() && depths.get(depths.size() - 1) >= depth) {
                    depths.remove(depths.size() - 1); names.remove(names.size() - 1);
                }
                List<String> ancestors = names.stream().filter(n -> !n.isBlank()).toList();
                if (!ancestors.isEmpty()) data.put("path", new ArrayList<>(ancestors));
                depths.add(depth); names.add(data.get("name") == null ? "" : data.get("name").toString().strip());
                rows.add(data);
            }
            // A flat file without indentation carries no tree; do not invent one.
            if (maxDepth == 0) for (Map<String, Object> data : rows) data.remove("path");
        }
        if (rows.isEmpty()) throw new IllegalArgumentException(tr("import.empty"));
        if (Files.size(path) != size || Files.getLastModifiedTime(path).toMillis() != modified)
            throw new IllegalArgumentException(tr("import.changed"));
        return object("mutationId", UUID.randomUUID().toString(), "profileId", profileId.trim(),
                "source", object("name", path.getFileName().toString(), "sha256", hash, "sheet", sourceSheet),
                "rows", rows, "snapshotAt", null);
    }

    private static Header findHeader(Workbook workbook) {
        Header found = null;
        DataFormatter formatter = new DataFormatter(Locale.ROOT);
        for (Sheet sheet : workbook) {
            for (int r = sheet.getFirstRowNum(); r <= Math.min(sheet.getLastRowNum(), 20); r++) {
                Row row = sheet.getRow(r); if (row == null) continue;
                Map<String, Integer> columns = new LinkedHashMap<>();
                for (Cell cell : row) {
                    String heading = formatter.formatCellValue(cell).replace('\u00a0', ' ').trim().replaceAll("\\s+", " ").toLowerCase(Locale.ROOT);
                    String name = HEADERS.get(heading);
                    if (name != null && columns.putIfAbsent(name, cell.getColumnIndex()) != null)
                        throw new IllegalArgumentException(tr("import.duplicateColumn", heading));
                }
                if (columns.size() == HEADERS.size()) {
                    if (found != null) throw new IllegalArgumentException(tr("import.multipleTables"));
                    found = new Header(sheet, r, columns); break;
                }
            }
        }
        if (found == null) throw new IllegalArgumentException(tr("import.missingHeaders"));
        return found;
    }

    private static Object numericEvidence(Cell cell, int row, String column) {
        if (cell == null || cell.getCellType() == CellType.BLANK) return null;
        if (cell.getCellType() == CellType.NUMERIC) return new BigDecimal(NumberToTextConverter.toText(cell.getNumericCellValue()));
        String raw = switch (cell.getCellType()) {
            case STRING -> cell.getStringCellValue();
            case BOOLEAN -> String.valueOf(cell.getBooleanCellValue());
            case ERROR -> "#ERROR:" + cell.getErrorCellValue();
            case FORMULA -> throw new IllegalArgumentException(tr("import.formulas"));
            default -> "";
        };
        String numeric = raw.replace('\u00a0', ' ').trim();
        if (numeric.isBlank()) return null;
        // Some 1C exports format numeric cells as text with a decimal comma.
        // The transport still gets actual numbers, never guessed zeroes.
        if (cell.getCellType() == CellType.STRING) {
            try { return new BigDecimal(numeric.replace(',', '.')); }
            catch (NumberFormatException ignored) { /* report the exact source location below */ }
        }
        throw new IllegalArgumentException(tr("import.numericCell", row, column));
    }
    private static int indent(Row row) {
        int depth = 0;
        for (Cell cell : row) depth = Math.max(depth, cell.getCellStyle().getIndention());
        return depth;
    }
    private static boolean empty(Row row) {
        for (Cell cell : row) {
            if (cell.getCellType() == CellType.FORMULA) throw new IllegalArgumentException(tr("import.formulas"));
            if (cell.getCellType() != CellType.BLANK && !(cell.getCellType() == CellType.STRING && cell.getStringCellValue().replace('\u00a0', ' ').isBlank())) return false;
        }
        return true;
    }
    private static String sha256(Path path) throws Exception {
        MessageDigest digest = MessageDigest.getInstance("SHA-256");
        try (InputStream input = Files.newInputStream(path)) {
            byte[] buffer = new byte[64 * 1024]; int count;
            while ((count = input.read(buffer)) >= 0) if (count > 0) digest.update(buffer, 0, count);
        }
        return HexFormat.of().formatHex(digest.digest());
    }
    private static void preflight(Path path) throws Exception {
        SAXParserFactory factory = SAXParserFactory.newInstance();
        factory.setNamespaceAware(true);
        factory.setFeature(XMLConstants.FEATURE_SECURE_PROCESSING, true);
        factory.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
        factory.setFeature("http://xml.org/sax/features/external-general-entities", false);
        factory.setFeature("http://xml.org/sax/features/external-parameter-entities", false);
        try (ZipFile zip = new ZipFile(path.toFile())) {
            long unpacked = 0;
            var entries = zip.entries();
            while (entries.hasMoreElements()) {
                ZipEntry entry = entries.nextElement();
                if (entry.getSize() < 0 || (unpacked += entry.getSize()) > MAX_UNPACKED_BYTES)
                    throw new IllegalArgumentException(tr("import.unpackedSize"));
                if (!entry.getName().matches("xl/worksheets/[^/]+\\.xml")) continue;
                try (InputStream input = zip.getInputStream(entry)) {
                    factory.newSAXParser().parse(input, new DefaultHandler() {
                        int rowCount;
                        @Override public void startElement(String uri, String localName, String qName, Attributes attributes) throws SAXException {
                            if (localName.equals("f")) throw new SAXException(tr("import.workbookFormulas"));
                            if (localName.equals("row")) {
                                rowCount++;
                                if (rowCount > MAX_ROWS + 21) throw new SAXException(tr("import.sheetRows"));
                                String row = attributes.getValue("r");
                                if (row != null) {
                                    try { if (Integer.parseInt(row) > MAX_ROWS + 21) throw new SAXException(tr("import.rowLimit")); }
                                    catch (NumberFormatException error) { throw new SAXException(tr("import.invalidRow")); }
                                }
                            }
                        }
                    });
                }
            }
        }
    }
    private record Header(Sheet sheet, int rowIndex, Map<String, Integer> columns) { }
}
