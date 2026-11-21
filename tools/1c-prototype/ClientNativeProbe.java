import com.fasterxml.jackson.databind.ObjectMapper;
import com.vjstb.ledscheme.service.OneCReportWriter;
import com.vjstb.ledscheme.service.onec.OneCClient;
import com.vjstb.ledscheme.service.onec.OneCProtocol.AvailabilityRequest;
import com.vjstb.ledscheme.service.onec.OneCProtocol.AvailabilityResponse;
import com.vjstb.ledscheme.service.onec.OneCProtocol.Catalog;
import java.io.IOException;
import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.UUID;
import org.apache.poi.ss.usermodel.DataFormatter;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.ss.usermodel.Workbook;
import org.apache.poi.ss.usermodel.WorkbookFactory;

/**
 * Read-only acceptance probe for the assembled client against the user's
 * running native 1C gateway. Unlike ClientTransportProbe, it never supplies
 * synthetic responses: the real client sends every request over HTTP.
 * Expected demo data only serve as assertions against native database results.
 */
public final class ClientNativeProbe {
    public static void main(String[] args) throws Exception {
        URI endpoint = URI.create(args[0]);
        require("http".equals(endpoint.getScheme()) && "127.0.0.1".equals(endpoint.getHost())
                && endpoint.getPort() > 0 && endpoint.getUserInfo() == null
                && endpoint.getQuery() == null && endpoint.getFragment() == null
                && (endpoint.getPath().isEmpty() || endpoint.getPath().equals("/")),
                "Probe requires an explicit loopback gateway endpoint");
        Path examples = Path.of(args[1]);
        Path report = Path.of(args[2]);
        ObjectMapper json = new ObjectMapper();
        OneCClient client = new OneCClient(endpoint.toString());
        Catalog expectedCatalog = OneCClient.parseCatalog(Files.readString(examples.resolve("catalog-response.json")));
        System.out.println("Reading catalog from native gateway...");
        Catalog catalog = client.catalog();
        checkCatalog(catalog, expectedCatalog);
        json.writerWithDefaultPrettyPrinter().writeValue(report.resolveSibling("catalog-response.json").toFile(), catalog);

        AvailabilityRequest template = OneCClient.parseRequest(Files.readString(examples.resolve("availability-request.json")));
        AvailabilityRequest request = requestFor(template, template.baseId());
        json.writerWithDefaultPrettyPrinter().writeValue(report.resolveSibling("availability-request.json").toFile(), request);
        System.out.println("Calculating demo demand in native 1C...");
        AvailabilityResponse result = client.availability(request);
        json.writerWithDefaultPrettyPrinter().writeValue(report.resolveSibling("availability-response.json").toFile(), result);
        require(result.demoData() && "complete".equals(result.resultStatus()), "Expected complete native demo result");
        int[] pick = {3, 24, 1};
        int[] shortage = {1, 0, 1};
        int[] peak = {1, 8, 1};
        int[] available = {3, 30, 1};
        require(result.lines().size() == 3, "Expected three demand lines");
        for (int i = 0; i < request.lines().size(); i++) {
            var demand = request.lines().get(i);
            var line = result.lines().stream().filter(row -> row.lineId().equals(demand.lineId())).findFirst().orElseThrow();
            require(line.toPickQuantity() == pick[i] && line.shortageQuantity() == shortage[i]
                    && line.peakBusyQuantity() == peak[i] && line.availableQuantity() == available[i],
                    "Unexpected native quantities for " + demand.lineId());
            require(line.sourceIds().equals(demand.sourceIds()), "Source trace lost over native HTTP");
        }

        System.out.println("Writing and reopening five-sheet Excel report...");
        OneCReportWriter.write(report.toFile(), "Настоящая тестовая 1С — проверка обмена и списков", result, List.of());
        checkWorkbook(report, result);
        System.out.println("Checking native rejection of another base UUID...");
        try {
            client.availability(requestFor(template, UUID.randomUUID().toString()));
            throw new AssertionError("Another base UUID was accepted");
        } catch (IOException error) {
            require(error.getMessage().contains("HTTP 409") && error.getMessage().contains("BASE_MISMATCH"),
                    "Unexpected native rejection: " + error.getMessage());
        }
        System.out.println("Repeating read to check unchanged availability...");
        AvailabilityResponse after = client.availability(requestFor(template, template.baseId()));
        require(after.lines().equals(result.lines()), "Availability changed after read-only requests");
        System.out.println("PASS: built Java client -> HTTP gateway -> native 1C -> XLSX; catalog, quantities, peak occupancy, source trace, base mismatch, repeated read");
    }

    private static AvailabilityRequest requestFor(AvailabilityRequest template, String baseId) {
        return new AvailabilityRequest(template.apiVersion(), baseId, UUID.randomUUID().toString(),
                template.project(), template.warehouseId(), template.period(), template.lines());
    }

    private static void checkCatalog(Catalog actual, Catalog expected) {
        require(actual.demoData() && actual.baseId().equals(expected.baseId()), "Wrong native demo database");
        require(actual.items().size() == 4 && actual.warehouses().equals(expected.warehouses()),
                "Native demo catalog/warehouse counts differ");
        for (var item : expected.items()) {
            var found = actual.items().stream().filter(row -> row.ref().equals(item.ref())).findFirst().orElseThrow();
            require(found.equals(item), "Native item fields differ: " + item.itemId());
            require(found.active() && "pcs".equals(found.unit()), "Unexpected native item state or unit");
        }
    }

    private static void checkWorkbook(Path file, AvailabilityResponse result) throws Exception {
        try (Workbook workbook = WorkbookFactory.create(file.toFile())) {
            require(workbook.getNumberOfSheets() == 5, "Expected five report sheets");
            Sheet pick = workbook.getSheet("Комплектация");
            Sheet shortage = workbook.getSheet("Нехватка");
            Sheet references = workbook.getSheet("Связи позиций");
            require(pick != null && pick.getLastRowNum() == 3, "Kit rows missing");
            require(shortage != null && shortage.getLastRowNum() == 2, "Shortage rows missing");
            require(references != null && references.getLastRowNum() == 3, "Trace rows missing");
            require(workbook.getSheet("Сверка") != null && workbook.getSheet("Требует уточнения") != null,
                    "Report context missing");
            DataFormatter text = new DataFormatter();
            int shortageRow = 1;
            for (int i = 0; i < result.lines().size(); i++) {
                var line = result.lines().get(i);
                require(pick.getRow(i + 1).getCell(1).getNumericCellValue() == line.toPickQuantity(),
                        "Kit quantity changed in Excel");
                require(text.formatCellValue(pick.getRow(i + 1).getCell(3)).equals(line.lineId()),
                        "Kit lineId lost in Excel");
                require(text.formatCellValue(references.getRow(i + 1).getCell(1)).equals(line.itemId()),
                        "Item UUID lost in Excel");
                require(text.formatCellValue(references.getRow(i + 1).getCell(3)).equals(String.join("; ", line.sourceIds())),
                        "Source trace lost in Excel");
                if (line.shortageQuantity() > 0) {
                    require(shortage.getRow(shortageRow).getCell(1).getNumericCellValue() == line.shortageQuantity(),
                            "Shortage quantity changed in Excel");
                    require(text.formatCellValue(shortage.getRow(shortageRow++).getCell(3)).equals(line.lineId()),
                            "Shortage lineId lost in Excel");
                }
            }
        }
    }

    private static void require(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }
}
