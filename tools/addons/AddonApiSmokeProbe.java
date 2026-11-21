import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.vjstb.ledscheme.addon.AddonManager;
import com.vjstb.ledscheme.api.ApiCapabilities;
import com.vjstb.ledscheme.api.ApiScope;
import com.vjstb.ledscheme.api.ApiSettings;
import com.vjstb.ledscheme.api.ExternalApi;
import com.vjstb.ledscheme.service.AppModel;
import com.vjstb.ledscheme.service.Modules;
import com.vjstb.ledscheme.store.WorkspaceStore;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.EnumSet;
import java.util.HashSet;
import java.util.Set;
import java.util.UUID;
import org.apache.poi.ss.usermodel.WorkbookFactory;

/**
 * Acceptance probe compiled only against the packaged API host. The real company addon is discovered from its
 * external JAR; no addon implementation is placed on the classpath and no response is replaced with a fixture.
 * The supplied snapshot is a previously exported native test-base snapshot. All HTTP/MCP traffic is loopback,
 * tokens exist only in memory/isolated ApiSettings, and no native/corporate 1C writes are performed.
 */
public final class AddonApiSmokeProbe {
    private static final ObjectMapper JSON = new ObjectMapper();

    public static void main(String[] args) {
        try {
            run(args);
            System.exit(0); // This short-lived test owns its AppModel/AWT timers; no application window was opened.
        } catch (Throwable error) {
            error.printStackTrace(System.err);
            System.exit(1);
        }
    }

    private static void run(String[] args) throws Exception {
        require(args.length == 3, "Usage: AddonApiSmokeProbe <addon directory> <snapshot.json> <isolated output directory>");
        Path addons = Path.of(args[0]).toAbsolutePath().normalize();
        Path snapshotFile = Path.of(args[1]).toAbsolutePath().normalize();
        Path output = Path.of(args[2]).toAbsolutePath().normalize();
        Files.createDirectories(output);
        System.setProperty("ave.app", output.resolve("application").toString());
        System.setProperty("ave.data", output.resolve("host-data").toString());
        System.setProperty("ave.addons.dataDir", output.resolve("addon-data").toString());
        System.clearProperty("ave.addons.disabled");
        Modules.reload();

        // Absence must be real, not just a feature flag hiding an implementation already linked into the host.
        System.setProperty("ave.addons.dir", output.resolve("no-installed-addons").toString());
        AppModel emptyModel = new AppModel(new WorkspaceStore(output.resolve("absent-workspace.json").toFile()));
        try (AddonManager absent = AddonManager.forModel(emptyModel)) {
            require(absent.installed().isEmpty(), "Addon unexpectedly installed in absent-package case");
            require(!operationNames(ApiCapabilities.build(ExternalApi.defaultRegistry(emptyModel), true)).stream()
                    .anyMatch(name -> name.startsWith("equipment.")), "Equipment capabilities exist without package");
        }

        System.setProperty("ave.addons.dir", addons.toString());
        AppModel model = new AppModel(new WorkspaceStore(output.resolve("workspace.json").toFile()));
        AddonManager manager = AddonManager.forModel(model);
        require(manager.installed().size() == 1 && "company_equipment".equals(manager.installed().getFirst().id()),
                "Expected separate company_equipment package: " + manager.problems());
        require(manager.installed().getFirst().instance().getClass().getClassLoader()
                != AddonApiSmokeProbe.class.getClassLoader(), "Addon must be loaded from its installed JAR");
        ApiSettings settings = new ApiSettings(output.resolve("api-settings.json").toFile());
        String readToken = settings.createToken("addon-read-probe", EnumSet.of(ApiScope.READ)).token();
        String writeToken = settings.createToken("addon-write-probe", EnumSet.of(ApiScope.READ, ApiScope.WRITE)).token();
        String exportToken = settings.createToken("addon-export-probe", EnumSet.of(ApiScope.READ, ApiScope.EXPORT)).token();
        ExternalApi api = new ExternalApi(model, settings, true);
        require(api.start(0), "API did not start: " + api.lastError());
        try (HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10)).build()) {
            JsonNode snapshot = JSON.readTree(snapshotFile.toFile());
            JsonNode capabilities = send(http, api, "GET", "capabilities", null, readToken, 200);
            Set<String> names = operationNames(capabilities);
            require(names.containsAll(Set.of("equipment.context", "equipment.search", "equipment.snapshot.import",
                    "equipment.draft.create", "equipment.draft.get", "equipment.draft.update",
                    "equipment.draft.check", "equipment.draft.resolve", "equipment.draft.export")), "Missing addon operations");
            send(http, api, "GET", "capabilities", null, null, 401);

            ObjectNode importParams = object().put("mutationId", UUID.randomUUID().toString());
            importParams.set("snapshot", snapshot);
            send(http, api, "POST", "ops/equipment.snapshot.import", envelope(importParams), readToken, 403);
            call(http, api, "equipment.snapshot.import", importParams, writeToken);
            ObjectNode search = object().put("snapshotId", snapshot.path("snapshotId").asText()).put("query", "MCTRL4K");
            require(call(http, api, "equipment.search", search, readToken).path("items").size() == 1, "Catalog search failed");

            ObjectNode create = object().put("snapshotId", snapshot.path("snapshotId").asText())
                    .put("primaryWarehouseId", snapshot.path("warehouses").get(0).path("warehouseId").asText())
                    .put("mutationId", UUID.randomUUID().toString());
            ArrayNode lines = create.putArray("lines");
            addLine(lines, "controller", "NovaStar MCTRL4K", 4, "11111111-1111-4111-8111-111111111111");
            addLine(lines, "cable", "EtherCON — EtherCON, 20 м", 24, "22222222-2222-4222-8222-222222222222");
            addLine(lines, "display", "Панель 75 дюймов", 2, "33333333-3333-4333-8333-333333333333");
            JsonNode draft = call(http, api, "equipment.draft.create", create, writeToken);
            String draftId = draft.path("draftId").asText();
            long draftRevision = draft.path("draftRevision").asLong();
            require(!draftId.isBlank() && draftRevision > 0, "Draft identity/revision missing");
            JsonNode checked = call(http, api, "equipment.draft.check", object().put("draftId", draftId), readToken);
            int[] picked = {3, 24, 1};
            int[] shortfall = {1, 0, 1};
            String[] ids = {"controller", "cable", "display"};
            for (int i = 0; i < ids.length; i++) {
                JsonNode line = find(checked.path("lines"), "lineId", ids[i]);
                require(line.path("selectedQuantity").asInt(-1) == picked[i]
                        && line.path("shortageQuantity").asInt(-1) == shortfall[i], "Wrong snapshot quantities for " + ids[i]);
            }
            require(!checked.path("complete").asBoolean() && checked.path("questions").size() >= 2,
                    "Unconfirmed shortages must remain visible");

            JsonNode listed = mcp(http, api, "tools/list", object(), readToken).path("result").path("tools");
            JsonNode updateTool = find(listed, "name", "equipment_draft_update");
            require(!updateTool.path("inputSchema").path("properties").has("baseRevision"), "MCP injected scene revision into addon");
            JsonNode lineSchema = updateTool.path("inputSchema").path("properties").path("lines").path("items").path("properties");
            require(lineSchema.has("lineId") && lineSchema.has("text") && lineSchema.has("quantity"), "MCP line schema is opaque");
            ObjectNode toolParams = object().put("name", "equipment_draft_get");
            toolParams.set("arguments", object().put("draftId", draftId));
            JsonNode fromMcp = mcp(http, api, "tools/call", toolParams, readToken).path("result");
            require(!fromMcp.path("isError").asBoolean()
                    && draftId.equals(fromMcp.path("structuredContent").path("result").path("draftId").asText()), "MCP did not read shared draft");

            ObjectNode export = object().put("draftId", draftId).put("draftRevision", draftRevision)
                    .put("path", "api-smoke.xlsx").put("overwrite", true);
            send(http, api, "POST", "ops/equipment.draft.export", envelope(export), writeToken, 403);
            JsonNode exported = call(http, api, "equipment.draft.export", export, exportToken);
            Path report = Path.of(exported.path("path").asText());
            require(Files.isRegularFile(report), "Excel file missing");
            require(!exported.path("bookingCreated").asBoolean(true), "Export must not claim reservation");
            try (var workbook = WorkbookFactory.create(report.toFile())) {
                require(workbook.getNumberOfSheets() == 5, "Expected five Excel report sheets");
                require(workbook.getSheet("Нехватка") != null, "Shortage sheet missing");
            }
            ObjectNode result = object().put("status", "passed").put("addonLoadedFromJar", true)
                    .put("absentAddonHasNoOperations", true).put("httpAndMcp", true).put("tokenScopesChecked", true)
                    .put("draftId", draftId).put("draftRevision", draftRevision).put("report", report.toString());
            result.set("check", checked);
            JSON.writerWithDefaultPrettyPrinter().writeValue(output.resolve("api-smoke-result.json").toFile(), result);
            System.out.println("PASS: external addon JAR, absence, HTTP/MCP capabilities, token scopes, native snapshot import, draft/check and Excel");
            System.out.println("Report: " + report);
        } finally {
            api.stop();
            manager.close();
        }
    }

    private static void addLine(ArrayNode lines, String id, String text, int quantity, String itemId) {
        ObjectNode line = lines.addObject().put("lineId", id).put("text", text).put("quantity", quantity)
                .put("unit", "pcs").put("itemId", itemId).put("sourceKey", "api-probe:" + id);
        line.putNull("characteristicId");
        line.putArray("sourceIds").add("api-probe:" + id);
    }

    private static Set<String> operationNames(JsonNode capabilities) {
        Set<String> names = new HashSet<>();
        for (JsonNode op : capabilities.path("operations")) names.add(op.path("name").asText());
        return names;
    }

    private static JsonNode find(JsonNode array, String field, String expected) {
        for (JsonNode node : array) if (expected.equals(node.path(field).asText())) return node;
        throw new AssertionError("Missing " + field + "=" + expected);
    }

    private static JsonNode call(HttpClient http, ExternalApi api, String op, ObjectNode params, String token) throws Exception {
        return send(http, api, "POST", "ops/" + op, envelope(params), token, 200).path("result");
    }

    private static JsonNode mcp(HttpClient http, ExternalApi api, String method, ObjectNode params, String token) throws Exception {
        ObjectNode request = object().put("jsonrpc", "2.0").put("id", UUID.randomUUID().toString()).put("method", method);
        request.set("params", params);
        return send(http, api, "POST", "mcp", request, token, 200);
    }

    private static ObjectNode envelope(ObjectNode params) { ObjectNode body = object(); body.set("params", params); return body; }
    private static ObjectNode object() { return JSON.createObjectNode(); }

    private static JsonNode send(HttpClient http, ExternalApi api, String method, String path, JsonNode body,
                                 String token, int expectedStatus) throws Exception {
        HttpRequest.Builder builder = HttpRequest.newBuilder(URI.create(api.baseUrl() + path)).timeout(Duration.ofSeconds(30));
        if (token != null) builder.header("Authorization", "Bearer " + token);
        if (method.equals("GET")) builder.GET();
        else builder.header("Content-Type", "application/json").POST(HttpRequest.BodyPublishers.ofString(JSON.writeValueAsString(body)));
        var response = http.send(builder.build(), HttpResponse.BodyHandlers.ofString());
        require(response.statusCode() == expectedStatus, path + ": expected " + expectedStatus + ", got " + response.statusCode() + " " + response.body());
        return JSON.readTree(response.body());
    }

    private static void require(boolean condition, String message) { if (!condition) throw new AssertionError(message); }
}
