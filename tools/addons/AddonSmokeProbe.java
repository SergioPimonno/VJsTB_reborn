import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.vjstb.ledscheme.addon.AddonException;
import com.vjstb.ledscheme.addon.AddonHost;
import com.vjstb.ledscheme.addon.AddonManager;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.apache.poi.ss.usermodel.DataFormatter;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.ss.usermodel.Workbook;
import org.apache.poi.ss.usermodel.WorkbookFactory;

/**
 * Acceptance check for the optional installed JAR, not an in-process core unit
 * test. Compiled against the host alone; addon operations must be discovered by
 * its real package loader. All draft state and exports stay in an isolated run.
 */
public final class AddonSmokeProbe {
    private static final ObjectMapper JSON = new ObjectMapper();
    private static final String CONTROLLER = "11111111-1111-4111-8111-111111111111";
    private static final String CABLE20 = "22222222-2222-4222-8222-222222222222";
    private static final String DISPLAY = "33333333-3333-4333-8333-333333333333";
    private static Path evidence;
    private static int step;

    public static void main(String[] args) throws Exception {
        Path installation = Path.of(args[0]);
        Map<String, Object> snapshot = JSON.readValue(Path.of(args[1]).toFile(), new TypeReference<>() {});
        Path run = Path.of(args[2]).toAbsolutePath().normalize();
        evidence = run.resolve("operations");
        Files.createDirectories(evidence);
        Path data = run.resolve("data");
        // A bundled or system-classpath implementation would invalidate this test.
        requireAbsent("com.vjstb.ledscheme.equipment.CompanyEquipmentAddon");
        requireAbsent("com.vjstb.ledscheme.service.onec.OneCClient");
        try (AddonManager absent = AddonManager.load(run.resolve("no-addon-installed"), id -> new Host(data.resolve(id)))) {
            require(absent.installed().isEmpty() && absent.operations().isEmpty(), "Absent addon still exposes operations");
            require(absent.problems().isEmpty(), "Absent addon is incorrectly reported as broken");
        }
        String draftId;
        long finalRevision;
        Path report;
        try (AddonManager manager = AddonManager.load(installation, id -> new Host(data.resolve(id)))) {
            requireLoaded(manager);
            Map<String, Object> initialContext = call(manager, "equipment.context", Map.of());
            require(rows(initialContext, "snapshots").isEmpty() && rows(initialContext, "drafts").isEmpty(), "Smoke data are not isolated");
            call(manager, "equipment.snapshot.import", mutation(map("snapshot", snapshot)));
            Map<String, Object> context = call(manager, "equipment.context", Map.of());
            require(rows(context, "snapshots").size() == 1, "Imported snapshot missing from context");
            Map<String, Object> search = call(manager, "equipment.search", map("snapshotId", snapshot.get("snapshotId"), "query", "EtherCON"));
            require(rows(search, "items").size() == 2, "EtherCON must retain both length candidates");
            String warehouse = rows(snapshot, "warehouses").getFirst().get("warehouseId").toString();
            Map<String, Object> draft = call(manager, "equipment.draft.create", mutation(map(
                    "snapshotId", snapshot.get("snapshotId"), "aveProjectId", "addon-smoke-project",
                    "lines", List.of(line("controller", "NovaStar MCTRL4K", CONTROLLER, null),
                                     line("cable", "EtherCON", null, 24),
                                     line("display", "Панель 75 дюймов — учебная модель", DISPLAY, 2)))));
            draftId = draft.get("draftId").toString();
            require(draft.get("primaryWarehouseId") == null, "Warehouse was guessed");
            require(findLine(draft, "controller").get("quantity") == null, "Missing quantity was guessed");
            require(findLine(draft, "cable").get("itemId") == null, "Ambiguous cable was guessed");
            Map<String, Object> checked = check(manager, draftId);
            question(checked, "warehouse"); question(checked, "quantity");
            require(rows(question(checked, "choose_item"), "candidates").size() == 2, "Ambiguous question lost candidates");
            require(!Boolean.TRUE.equals(checked.get("complete")), "Unanswered draft marked complete");

            // The explicitly supplied count is a separate update, not an inferred value.
            List<Map<String, Object>> updatedLines = new ArrayList<>();
            for (Map<String, Object> row : rows(draft, "lines")) updatedLines.add(new LinkedHashMap<>(row));
            updatedLines.getFirst().put("quantity", 4);
            Map<String, Object> oldDraft = draft;
            draft = call(manager, "equipment.draft.update", mutation(map("draftId", draftId,
                    "draftRevision", oldDraft.get("draftRevision"), "lines", updatedLines)));
            expectCode("draft_revision_conflict", () -> call(manager, "equipment.draft.update", mutation(map(
                    "draftId", oldDraft.get("draftId"), "draftRevision", oldDraft.get("draftRevision"),
                    "primaryWarehouseId", warehouse))));

            checked = check(manager, draftId);
            draft = resolve(manager, checked, question(checked, "warehouse"), map("warehouseId", warehouse));
            require(warehouse.equals(draft.get("primaryWarehouseId")), "Explicit primary warehouse was not saved");
            checked = check(manager, draftId);
            draft = resolve(manager, checked, question(checked, "choose_item"), map("itemId", CABLE20));
            require(CABLE20.equals(findLine(draft, "cable").get("itemId")), "Explicit cable model was not saved");
            checked = check(manager, draftId);
            quantities(checked);
            require(rows(checked, "questions").size() == 2, "Expected two explicit shortage questions");
            for (int i = 0; i < 2; i++) {
                resolve(manager, checked, question(checked, "shortage"), map("acceptShortage", true));
                checked = check(manager, draftId);
            }
            quantities(checked);
            require(Boolean.TRUE.equals(checked.get("complete")) && rows(checked, "questions").isEmpty(), "Accepted shortages did not finish draft");
            require(Boolean.FALSE.equals(checked.get("reservationPerformed")), "Snapshot reconciliation claims booking");
            require("shortage_accepted".equals(findLine(checked, "controller").get("status")), "Shortage decision was lost");
            finalRevision = number(checked.get("draftRevision"));
            Map<String, Object> exported = call(manager, "equipment.draft.export", map("draftId", draftId,
                    "draftRevision", finalRevision, "path", "company-equipment-lists.xlsx"));
            require(Boolean.FALSE.equals(exported.get("bookingCreated")), "Export claims booking");
            report = Path.of(exported.get("path").toString());
            require(report.toAbsolutePath().normalize().startsWith(data), "Export escaped isolated data directory");
            workbook(report, checked);
        }
        try (AddonManager reopened = AddonManager.load(installation, id -> new Host(data.resolve(id)))) {
            requireLoaded(reopened);
            Map<String, Object> persisted = call(reopened, "equipment.draft.get", map("draftId", draftId));
            require(number(persisted.get("draftRevision")) == finalRevision, "Revision changed on reopen");
            require(CABLE20.equals(findLine(persisted, "cable").get("itemId")), "Choice was not persisted");
            Map<String, Object> checked = check(reopened, draftId);
            quantities(checked);
            require(Boolean.TRUE.equals(checked.get("complete")), "Accepted decisions did not survive reload");
            Map<String, Object> context = call(reopened, "equipment.context", Map.of());
            require(rows(context, "drafts").size() == 1 && rows(context, "snapshots").size() == 1, "Reload duplicated or lost records");
        }
        JSON.writerWithDefaultPrettyPrinter().writeValue(run.resolve("result.json").toFile(), map(
                "passed", true, "snapshotId", snapshot.get("snapshotId"), "draftId", draftId,
                "draftRevision", finalRevision, "report", report.toString(), "bookingCreated", false));
        System.out.println("PASS: optional package loading, registered operations, snapshot import, ambiguity/quantity/warehouse questions,");
        System.out.println("      explicit choices, 3/24/1 selected, 1/0/1 shortage, XLSX, stale revision, persisted reload, absent package");
        System.out.println("Report: " + report);
    }

    private static Map<String, Object> call(AddonManager manager, String name, Map<String, Object> params) throws Exception {
        var operation = manager.operations().stream().map(AddonManager.RegisteredOperation::operation)
                .filter(op -> op.name().equals(name)).findFirst().orElseThrow(() -> new AssertionError("Missing operation: " + name));
        var result = operation.handler().call(params);
        JSON.writerWithDefaultPrettyPrinter().writeValue(evidence.resolve(String.format("%02d-%s.json", ++step, name)).toFile(),
                map("operation", name, "params", params, "result", result));
        return result;
    }
    private static Map<String, Object> check(AddonManager manager, String id) throws Exception {
        return call(manager, "equipment.draft.check", map("draftId", id));
    }
    private static Map<String, Object> resolve(AddonManager manager, Map<String, Object> checked,
            Map<String, Object> question, Map<String, Object> answer) throws Exception {
        return call(manager, "equipment.draft.resolve", mutation(map("draftId", checked.get("draftId"),
                "draftRevision", checked.get("draftRevision"), "questionId", question.get("questionId"),
                "confirmedByEngineer", true, "answer", answer)));
    }
    private static void quantities(Map<String, Object> checked) {
        String[] ids = {"controller", "cable", "display"};
        int[] requested = {4, 24, 2}, selected = {3, 24, 1}, shortage = {1, 0, 1};
        for (int i = 0; i < ids.length; i++) {
            var line = findLine(checked, ids[i]);
            require(number(line.get("requested")) == requested[i] && number(line.get("selectedQuantity")) == selected[i]
                    && number(line.get("shortageQuantity")) == shortage[i], "Wrong quantities or demand changed for " + ids[i]);
            require(List.of("smoke:" + ids[i]).equals(line.get("sourceIds")), "Source trace was lost");
        }
    }
    private static void workbook(Path file, Map<String, Object> checked) throws Exception {
        try (Workbook workbook = WorkbookFactory.create(file.toFile())) {
            require(workbook.getNumberOfSheets() == 5, "Expected five Excel sheets");
            Sheet pick = workbook.getSheet("Комплектация"), shortage = workbook.getSheet("Нехватка");
            Sheet links = workbook.getSheet("Связи позиций"), questions = workbook.getSheet("Требует уточнения");
            require(workbook.getSheet("Сверка") != null && pick != null && shortage != null && links != null && questions != null,
                    "Missing Excel sheets");
            require(pick.getLastRowNum() == 3 && shortage.getLastRowNum() == 2 && links.getLastRowNum() == 3
                    && questions.getLastRowNum() == 0, "Wrong Excel row counts");
            int[] selected = {3, 24, 1}, requested = {4, 24, 2};
            DataFormatter text = new DataFormatter();
            for (int i = 0; i < 3; i++) {
                var line = rows(checked, "lines").get(i);
                require(pick.getRow(i + 1).getCell(5).getNumericCellValue() == selected[i]
                        && pick.getRow(i + 1).getCell(6).getNumericCellValue() == requested[i], "Excel changed quantities");
                require(text.formatCellValue(pick.getRow(i + 1).getCell(7)).equals(line.get("itemId"))
                        && text.formatCellValue(pick.getRow(i + 1).getCell(9)).equals(line.get("warehouseId")), "Excel lost exact target");
                require(text.formatCellValue(links.getRow(i + 1).getCell(10)).equals("smoke:" + line.get("lineId")), "Excel lost source trace");
            }
            require(shortage.getRow(1).getCell(5).getNumericCellValue() == 1
                    && shortage.getRow(2).getCell(5).getNumericCellValue() == 1, "Excel lost accepted shortage");
        }
    }
    private static void requireLoaded(AddonManager manager) {
        require(manager.problems().isEmpty(), "Package load errors: " + manager.problems());
        require(manager.installed().size() == 1 && manager.installed().getFirst().id().equals("company_equipment"), "Wrong installed package");
    }
    private static void requireAbsent(String name) throws Exception {
        try { Class.forName(name, false, AddonSmokeProbe.class.getClassLoader()); }
        catch (ClassNotFoundException expected) { return; }
        throw new AssertionError("Addon implementation leaked onto host classpath: " + name);
    }
    private static Map<String, Object> question(Map<String, Object> checked, String type) {
        return rows(checked, "questions").stream().filter(q -> type.equals(q.get("type"))).findFirst()
                .orElseThrow(() -> new AssertionError("Missing question: " + type));
    }
    private static Map<String, Object> findLine(Map<String, Object> draft, String id) {
        return rows(draft, "lines").stream().filter(row -> id.equals(row.get("lineId"))).findFirst().orElseThrow();
    }
    @SuppressWarnings("unchecked") private static List<Map<String, Object>> rows(Map<String, Object> value, String key) {
        return (List<Map<String, Object>>) value.get(key);
    }
    private static Map<String, Object> line(String id, String text, String item, Integer quantity) {
        return map("lineId", id, "text", text, "itemId", item, "characteristicId", null,
                "quantity", quantity, "unit", "pcs", "sourceKey", "smoke:" + id, "sourceIds", List.of("smoke:" + id));
    }
    private static Map<String, Object> mutation(Map<String, Object> value) { value.put("mutationId", UUID.randomUUID().toString()); return value; }
    private static Map<String, Object> map(Object... values) {
        Map<String, Object> result = new LinkedHashMap<>();
        for (int i = 0; i < values.length; i += 2) result.put(values[i].toString(), values[i + 1]);
        return result;
    }
    private static long number(Object value) { require(value instanceof Number, "Expected numeric quantity/revision: " + value); return ((Number) value).longValue(); }
    private static void require(boolean condition, String message) { if (!condition) throw new AssertionError(message); }
    @FunctionalInterface private interface Action { void run() throws Exception; }
    private static void expectCode(String code, Action action) throws Exception {
        try { action.run(); } catch (AddonException error) { require(code.equals(error.code()), "Wrong error: " + error.code()); return; }
        throw new AssertionError("Expected error: " + code);
    }
    private record Host(Path dataDirectory) implements AddonHost {
        @Override public ProjectContext currentProject() { return new ProjectContext("addon-smoke-project", "Smoke project", null, null); }
        @Override public List<DemandSource> demandSources() { return List.of(); }
        @Override public DemandSnapshot readDemand(String sourceId) { throw new UnsupportedOperationException("No live project in package smoke test"); }
    }
}
