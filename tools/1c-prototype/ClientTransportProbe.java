import com.vjstb.ledscheme.service.OneCReportWriter;
import com.vjstb.ledscheme.service.onec.OneCClient;
import com.vjstb.ledscheme.service.onec.OneCProtocol.AvailabilityRequest;
import com.vjstb.ledscheme.service.onec.OneCProtocol.AvailabilityResponse;
import java.io.IOException;
import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import org.apache.poi.ss.usermodel.DataFormatter;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.ss.usermodel.Workbook;
import org.apache.poi.ss.usermodel.WorkbookFactory;

/**
 * Standalone transport probe for the assembled JAR, outside the unit test suite.
 * It uses pinned synthetic responses and cannot verify native BSL execution.
 */
public final class ClientTransportProbe {
    public static void main(String[] args) throws Exception {
        URI endpoint = URI.create(args[0]);
        require("http".equals(endpoint.getScheme()) && "127.0.0.1".equals(endpoint.getHost())
                && endpoint.getPort() > 0, "Probe must use its local fixture server");
        OneCClient client = new OneCClient(endpoint.toString());
        var catalog = client.catalog();
        require(catalog.demoData() && catalog.items().size() == 4, "Pinned catalog was not received");
        AvailabilityRequest request = OneCClient.parseRequest(Files.readString(Path.of(args[1])));
        AvailabilityResponse result = client.availability(request);
        require(result.lines().size() == 3, "Expected three demand lines");
        int[] pick = {3, 24, 1};
        int[] shortage = {1, 0, 1};
        for (int i = 0; i < 3; i++) {
            var line = result.lines().get(i);
            require(line.toPickQuantity() == pick[i] && line.shortageQuantity() == shortage[i],
                    "Unexpected fixed-fixture quantities");
            require(line.sourceIds().equals(request.lines().get(i).sourceIds()), "Source trace lost over HTTP");
        }
        Path report = Path.of(args[2]);
        OneCReportWriter.write(report.toFile(), "Фиксированные ответы — проверка транспорта, не настоящей 1С",
                result, List.of());
        checkWorkbook(report, result);
        expectFailure(client, request, "HTTP 503", "DATA_UNAVAILABLE");
        expectFailure(client, request, "Неверный ответ 1С", null);
        System.out.println("PASS: real loopback HTTP, UTF-8 catalog, request JSON, quantities, XLSX/trace, HTTP 503, invalid arithmetic");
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

    private static void expectFailure(OneCClient client, AvailabilityRequest request, String text, String code)
            throws Exception {
        try {
            client.availability(request);
        } catch (IOException error) {
            require(error.getMessage().contains(text), "Unexpected failure: " + error.getMessage());
            require(code == null || error.getMessage().contains(code), "Gateway error code lost");
            return;
        }
        throw new AssertionError("Invalid server response was accepted as stock");
    }

    private static void require(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }
}
