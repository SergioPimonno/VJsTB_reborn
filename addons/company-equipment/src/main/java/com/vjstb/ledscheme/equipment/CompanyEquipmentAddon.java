package com.vjstb.ledscheme.equipment;

import static com.vjstb.ledscheme.equipment.EquipmentText.tr;

import static com.vjstb.ledscheme.equipment.EquipmentValues.*;

import com.vjstb.ledscheme.addon.AddonException;
import com.vjstb.ledscheme.addon.AddonHost;
import com.vjstb.ledscheme.addon.AddonOperation;
import com.vjstb.ledscheme.addon.AveAddon;
import com.vjstb.ledscheme.equipment.core.EquipmentException;
import com.vjstb.ledscheme.equipment.core.EquipmentService;
import com.vjstb.ledscheme.equipment.export.EquipmentReportWriter;
import com.vjstb.ledscheme.equipment.ui.EquipmentDialog;
import java.awt.Window;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import javax.swing.SwingUtilities;

/** Installed separately: the host sees only the addon SDK, never the equipment implementation. */
public final class CompanyEquipmentAddon implements AveAddon {
    private AddonHost host;
    private EquipmentService service;
    private EquipmentDialog window;

    @Override public String id() { return "company_equipment"; }
    @Override public String title() { return tr("addon.title"); }
    @Override public int apiVersion() { return 1; }
    @Override public void initialize(AddonHost host) throws Exception {
        this.host = host;
        service = new EquipmentService(host.dataDirectory());
    }
    @Override public void open(Window owner) {
        if (!SwingUtilities.isEventDispatchThread()) { SwingUtilities.invokeLater(() -> open(owner)); return; }
        if (window == null || !window.isDisplayable()) window = new EquipmentDialog(owner, host, service);
        window.setVisible(true); window.toFront();
    }
    @Override public void close() {
        if (window != null) SwingUtilities.invokeLater(window::dispose);
    }

    @Override public List<AddonOperation> operations() {
        List<AddonOperation> operations = new ArrayList<>();
        operations.add(operation("equipment.context", tr("api.context.title"), tr("api.context.description"), "read",
                schema(List.of(), "companyId", string(), "baseId", string())));
        operations.add(new AddonOperation("equipment.demand.read", tr("api.demand.title"),
                tr("api.demand.description"), "read",
                schema(List.of("sourceId"), "sourceId", string()), params -> {
                    AddonHost.DemandSnapshot source = host.readDemand(text(params, "sourceId"));
                    List<Map<String, Object>> lines = source.lines().stream().map(line -> object("sourceKey", line.sourceKey(),
                            "text", line.label(), "quantity", line.quantity(), "unit", line.unit(), "sourceIds", line.sourceIds())).toList();
                    return object("projectId", source.projectId(), "sceneId", source.sceneId(), "scope", source.scope(),
                            "lines", lines, "warnings", source.warnings());
                }));
        operations.add(operation("equipment.search", tr("api.search.title"), tr("api.search.description"), "read",
                schema(List.of("snapshotId", "query"), "snapshotId", uuid(), "query", object("type", "string", "maxLength", 4000),
                        "limit", object("type", "integer", "minimum", 1, "maximum", 500))));
        for (String name : List.of("equipment.snapshot.import", "equipment.snapshot.refresh")) {
            operations.add(operation(name, tr("api.snapshot.title"), tr("api.snapshot.description"), "write",
                    schema(List.of("snapshot", "mutationId"), "snapshot", snapshotSchema(), "mutationId", string())));
        }
        operations.add(operation("equipment.catalog.import", tr("api.catalog.title"),
                tr("api.catalog.description"), "write", catalogueSchema()));
        operations.add(operation("equipment.draft.create", tr("api.create.title"), tr("api.create.description"), "write",
                schema(List.of("snapshotId", "mutationId"), "snapshotId", string(), "mutationId", string(), "aveProjectId", nullableString(),
                        "primaryWarehouseId", nullableString(), "lines", lines())));
        operations.add(operation("equipment.draft.get", tr("api.read.title"), tr("api.read.description"), "read",
                schema(List.of("draftId"), "draftId", string())));
        operations.add(operation("equipment.draft.update", tr("api.update.title"), tr("api.update.description"), "write",
                schema(List.of("draftId", "draftRevision", "mutationId"), "draftId", string(), "draftRevision", number(), "mutationId", string(), "checklistAnswers", object("type", "object", "additionalProperties", object("type", "boolean")),
                        "snapshotId", string(), "primaryWarehouseId", nullableString(), "lines", lines(),
                        "confirmedByEngineer", object("type", "boolean", "description", tr("api.field.confirmed")),
                        "rememberMapping", object("type", "boolean", "description", tr("api.field.remember")),
                        "rememberMappingLineIds", object("type", "array", "items", string(), "description", tr("api.field.mappingLines")),
                        "replaceMapping", object("type", "boolean", "description", tr("api.field.replace")))));
        operations.add(operation("equipment.draft.check", tr("api.check.title"), tr("api.check.description"), "read",
                schema(List.of("draftId"), "draftId", string())));
        operations.add(operation("equipment.draft.resolve", tr("api.resolve.title"), tr("api.resolve.description"), "write",
                schema(List.of("draftId", "draftRevision", "questionId", "mutationId", "confirmedByEngineer", "answer"),
                        "draftId", string(), "draftRevision", number(), "questionId", string(), "mutationId", string(),
                        "confirmedByEngineer", object("type", "boolean", "enum", List.of(true)), "answer", answerSchema())));
        operations.add(new AddonOperation("equipment.draft.export", tr("api.export.title"),
                tr("api.export.description"), "export",
                schema(List.of("draftId", "draftRevision"), "draftId", string(), "draftRevision", number(), "path", string(),
                        "overwrite", object("type", "boolean")), this::export));
        return List.copyOf(operations);
    }

    private AddonOperation operation(String name, String title, String description, String scope, Map<String, Object> schema) {
        return new AddonOperation(name, title, description, scope, schema, params -> {
            try {
                Map<String, Object> result = service.call(name.equals("equipment.snapshot.refresh") ? "equipment.snapshot.import" : name, params);
                if (name.equals("equipment.context")) {
                    AddonHost.ProjectContext project = host.currentProject();
                    result.put("aveProject", project == null ? null : object("projectId", project.projectId(), "projectName", project.projectName(),
                            "sceneId", project.sceneId(), "sceneName", project.sceneName()));
                    result.put("demandSources", host.demandSources().stream().map(source -> object("id", source.id(), "title", source.title(),
                            "projectId", source.projectId(), "sceneId", source.sceneId())).toList());
                }
                return result;
            }
            catch (EquipmentException error) { throw new AddonException(error.code(), error.getMessage()); }
        });
    }

    private Map<String, Object> export(Map<String, Object> params) throws Exception {
        Map<String, Object> checked;
        try { checked = service.call("equipment.draft.check", object("draftId", params.get("draftId"))); }
        catch (EquipmentException error) { throw new AddonException(error.code(), error.getMessage()); }
        if (!(params.get("draftRevision") instanceof Number revision)
                || revision.longValue() != integer(checked.get("draftRevision"))) {
            throw new AddonException("draft_revision_conflict", tr("export.staleDraft"));
        }
        Path root = host.dataDirectory().resolve("exports").toAbsolutePath().normalize();
        Files.createDirectories(root);
        Path realRoot = root.toRealPath();
        String provided = text(params, "path");
        Path target = provided.isBlank() ? root.resolve("equipment-" + text(checked, "draftId") + "-r" + revision.longValue() + ".xlsx")
                : Path.of(provided);
        if (!target.isAbsolute()) target = root.resolve(target);
        target = target.toAbsolutePath().normalize();
        if (!target.startsWith(root) || !target.getFileName().toString().toLowerCase(java.util.Locale.ROOT).endsWith(".xlsx")) {
            throw new AddonException("invalid_export_path", tr("export.invalidPath", root));
        }
        // Validate before creating anything below the destination: a symlink must
        // never turn the confined exports directory into an arbitrary write path.
        Path cursor = target.getParent();
        while (cursor != null && !Files.exists(cursor, LinkOption.NOFOLLOW_LINKS)) cursor = cursor.getParent();
        if (cursor == null || !cursor.toRealPath().startsWith(realRoot)) {
            throw new AddonException("invalid_export_path", tr("export.outsideDirectory"));
        }
        if (Files.isSymbolicLink(target)) throw new AddonException("invalid_export_path", tr("export.symlink"));
        if (Files.exists(target, LinkOption.NOFOLLOW_LINKS) && !Boolean.TRUE.equals(params.get("overwrite"))) {
            throw new AddonException("file_exists", tr("export.exists"));
        }
        try { EquipmentReportWriter.write(target, checked, Boolean.TRUE.equals(params.get("overwrite"))); }
        catch (java.nio.file.FileAlreadyExistsException error) {
            throw new AddonException("file_exists", tr("export.exists"));
        }
        return object("path", target.toString(), "draftId", checked.get("draftId"), "draftRevision", checked.get("draftRevision"),
                "snapshotId", checked.get("snapshotId"), "complete", checked.get("complete"), "bookingCreated", false);
    }

    private static Map<String, Object> schema(List<String> required, Object... properties) {
        return object("type", "object", "additionalProperties", false, "properties", object(properties), "required", required);
    }
    private static Map<String, Object> string() { return object("type", "string", "minLength", 1); }
    private static Map<String, Object> uuid() { return object("type", "string", "format", "uuid"); }
    private static Map<String, Object> nullableString() { return object("type", List.of("string", "null")); }
    private static Map<String, Object> number() { return object("type", "integer", "minimum", 0); }
    private static Map<String, Object> nullableUuid() { return object("type", List.of("string", "null"), "format", "uuid"); }
    private static Map<String, Object> quantity(boolean nullable, int minimum) {
        return object("type", nullable ? List.of("integer", "null") : "integer", "minimum", minimum, "maximum", Integer.MAX_VALUE);
    }
    private static Map<String, Object> lines() {
        return object("type", "array", "maxItems", 10_000, "items", schema(List.of("lineId", "text"),
                "lineId", string(), "text", object("type", "string", "minLength", 1, "description", tr("api.field.lineText")),
                "quantity", quantity(true, 1), "unit", object("type", "string", "enum", List.of("pcs")),
                "sourceKey", nullableString(), "sourceIds", object("type", "array", "items", string()),
                "itemId", nullableUuid(), "characteristicId", nullableUuid(), "warehouseId", nullableUuid(), "warehouseLabel", nullableString()));
    }
    private static Map<String, Object> answerSchema() {
        Map<String, Object> answer = schema(List.of(), "itemId", uuid(), "characteristicId", nullableUuid(),
                "warehouseId", uuid(), "quantity", quantity(false, 1), "acceptShortage", object("type", "boolean"),
                "rememberMapping", object("type", "boolean", "description", tr("api.field.rememberSelection")),
                "replaceMapping", object("type", "boolean", "description", tr("api.field.approvedReplacement")));
        answer.put("description", tr("api.field.answer"));
        return answer;
    }
    private static Map<String, Object> snapshotSchema() {
        Map<String, Object> stock = schema(List.of("warehouseId"), "warehouseId", uuid(),
                "availableQuantity", quantity(true, 0), "stockQuantity", quantity(true, 0), "repairQuantity", quantity(true, 0),
                "unavailableQuantity", quantity(true, 0), "busyQuantity", quantity(true, 0), "projectAllocatedQuantity", quantity(true, 0));
        Map<String, Object> item = schema(List.of("itemId", "name", "unit", "active"), "itemId", uuid(), "characteristicId", nullableUuid(),
                "code", nullableString(), "name", string(), "variantName", nullableString(), "unit", object("type", "string", "enum", List.of("pcs")),
                "active", object("type", "boolean"), "stocks", object("type", "array", "items", stock));
        Map<String, Object> period = schema(List.of("from", "to"), "from", object("type", "string", "format", "date-time"),
                "to", object("type", "string", "format", "date-time"));
        period.put("type", List.of("object", "null"));
        return schema(List.of("formatVersion", "companyId", "baseId", "snapshotId", "snapshotAt", "complete", "demoData", "project",
                        "availabilityBasis", "availabilityMeaning", "warehouses", "items"),
                "formatVersion", object("type", "string", "enum", List.of("1.0")), "companyId", string(), "baseId", uuid(), "snapshotId", uuid(),
                "snapshotAt", object("type", "string", "format", "date-time"), "complete", object("type", "boolean", "enum", List.of(true)),
                "demoData", object("type", "boolean"), "project", schema(List.of("id", "name"), "id", string(), "name", string(), "code", nullableString()),
                "period", period, "availabilityBasis", object("type", "string", "enum", List.of("project_period", "current")),
                "availabilityMeaning", object("type", "string", "enum", List.of("available_for_project")),
                "warehouses", object("type", "array", "minItems", 1, "items", schema(List.of("warehouseId", "name"), "warehouseId", uuid(), "name", string())),
                "items", object("type", "array", "maxItems", 100_000, "items", item));
    }

    private static Map<String, Object> catalogueSchema() {
        Map<String, Object> row = schema(List.of("sourceRow", "article", "name", "total", "repair", "onHand", "inUse", "reserved", "free"),
                "sourceRow", object("type", "integer", "minimum", 1, "maximum", 1_048_576), "reportedWarehouse", nullableString(),
                "article", nullableString(), "name", nullableString(),
                "path", object("type", List.of("array", "null"), "maxItems", 16, "items", object("type", "string"),
                        "description", tr("api.field.groupPath")),
                "total", reportedNumber(), "repair", reportedNumber(), "onHand", reportedNumber(),
                "inUse", reportedNumber(), "reserved", reportedNumber(), "free", reportedNumber());
        return schema(List.of("mutationId", "profileId", "source", "rows"), "mutationId", string(),
                "profileId", object("type", "string", "minLength", 1, "description", tr("api.field.profile")),
                "source", schema(List.of("name", "sha256", "sheet"), "name", string(),
                        "sha256", object("type", "string", "minLength", 64, "maxLength", 64), "sheet", string()),
                "rows", object("type", "array", "minItems", 1, "maxItems", 100_000, "items", row),
                "snapshotAt", object("type", List.of("string", "null"), "format", "date-time", "description", tr("api.field.snapshotTime")));
    }
    private static Map<String, Object> reportedNumber() {
        return object("type", List.of("number", "null"), "description", tr("api.field.reportedNumber"));
    }
}
