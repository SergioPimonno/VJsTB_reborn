package com.vjstb.ledscheme.service;

import com.vjstb.ledscheme.i18n.UiText;
import static com.vjstb.ledscheme.i18n.ModelMessages.modelMessage;

import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.vjstb.ledscheme.model.Project;
import com.vjstb.ledscheme.model.Scene;
import java.util.*;

/** A full local copy for API-001. Uses the application's storage shape so new non-reference fields are retained,
 * including scene sheet offsets, instead of rebuilding a project from the abbreviated API DTOs.
 * Only declared references are remapped: a note, file path or library id that happens to equal an object id
 * must remain untouched. RoomLibRef.id is a library reference, not an owned object. Frozen cards/ports are owned.
 * When adding a model reference, update this contract and the cross-domain regression fixture. */
public final class ProjectCopies {
    private ProjectCopies() { }
    private static final ObjectMapper JSON = new ObjectMapper().disable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES);
    private static final Set<String> REFERENCES = Set.of(
            "screenId", "canvasId", "mappingId", "referenceId", "backupControllerId", "controllerId", "groupId",
            "structureAttachRefId", "activeStageVizLayoutId", "sheetId", "stageVizLayoutId", "freeStructureAssemblyId", "screenRefId", "controllerInstanceRefId", "portId",
            "fromNodeId", "toNodeId", "fromPortId", "toPortId", "fromCabinetInstanceId", "toCabinetInstanceId",
            "linkedSchemaNodeId", "networkId", "fromDeviceId", "toDeviceId", "runId", "hostModuleId",
            "sourcePortGroupId", "upstreamEdgeId", "converterNodeId", "converterPortGroupId",
            "sourceCardId", "converterCardId",
            "aInstanceId", "bInstanceId");
    private static final Set<String> REFERENCE_LISTS = Set.of(
            "cabinetInstanceIds", "moduleIds", "manualPortOrder", "mergedBusPortIds", "vehicleCaseCustomSceneIds");
    private static final Set<String> LIBRARY_REFERENCES = Set.of(
            "cabinetTypeId", "controllerTypeId", "networkDeviceTypeId", "deviceTypeId", "receiverCardTypeId",
            "powerSupplyTypeId", "riggingHoistTypeId", "riggingTrussProfileId", "structureFrameTypeId",
            "structureCupTypeId", "structureBallastTypeId", "frameTypeId", "caseTypeId", "vehicleTypeId",
            "presetId", "lensCardId", "cloudId", "aConnectorId", "bConnectorId");

    public static Project copy(Project source, String name) {
        Objects.requireNonNull(source, () -> UiText.get("clientErrors", "copy.missingProject"));
        if (name == null || name.isBlank() || name.trim().length() > 200) throw new IllegalArgumentException(modelMessage("project.nameLength"));
        ObjectNode tree = JSON.valueToTree(source);
        Map<String, String> ids = new LinkedHashMap<>();
        collect(tree, ids);
        rewrite(tree, ids);
        tree.put("name", name.trim());
        tree.putNull("cloudId"); tree.putNull("cloudRevision");
        long now = System.currentTimeMillis(); tree.put("createdAt", now); tree.put("updatedAt", now);
        Project copy = JSON.convertValue(tree, Project.class);
        // Materialize stored sheet coordinates before the copy enters the model; no mutation of the original.
        copy.getScenes().forEach(scene -> scene.getSchemaSheets());
        return copy;
    }

    /** Same ownership/reference rules for a single scene; its new owner is chosen by AppModel. */
    public static Scene copyScene(Scene source, String name) {
        Project envelope = new Project("Scene copy");
        envelope.getScenes().add(Objects.requireNonNull(source, () -> UiText.get("clientErrors", "copy.missingScene")));
        Scene copy = copy(envelope, "Scene copy").getScenes().get(0);
        if (name == null || name.isBlank() || name.trim().length() > 200) throw new IllegalArgumentException(modelMessage("scene.nameLength"));
        copy.setName(name.trim());
        return copy;
    }

    private static boolean libraryRef(JsonNode node) {
        // Frozen free-structure templates are library identities, including their connector IDs and digest.
        return node.isObject() && ((node.has("kind") && node.has("id") && node.size() == 2)
                || (node.has("templateId") && node.has("revision") && node.has("parts") && node.has("connectors")));
    }

    private static void collect(JsonNode node, Map<String, String> ids) {
        if (libraryRef(node)) return;
        if (node.isObject()) {
            JsonNode id = node.get("id");
            if (id != null) {
                if (!id.isTextual() || id.asText().isBlank()) throw new IllegalArgumentException(modelMessage("project.objectId"));
                // Identical port ids in independent frozen equipment/sheet copies are intentionally scoped by node.
                ids.computeIfAbsent(id.asText(), ignored -> UUID.randomUUID().toString());
            }
        }
        if (node.isContainerNode()) node.elements().forEachRemaining(child -> collect(child, ids));
    }

    private static String mapped(JsonNode value, Map<String, String> ids) { return ids.getOrDefault(value.asText(), value.asText()); }

    private static void rewrite(JsonNode node, Map<String, String> ids) {
        if (libraryRef(node)) return;
        if (node.isArray()) { node.forEach(child -> rewrite(child, ids)); return; }
        if (!node.isObject()) return;
        ObjectNode object = (ObjectNode) node;
        List<String> fields = new ArrayList<>(); object.fieldNames().forEachRemaining(fields::add);
        for (String field : fields) {
            JsonNode value = object.get(field);
            if (value.isTextual() && (field.equals("id") || REFERENCES.contains(field))) {
                object.put(field, mapped(value, ids));
            // FreeStructure.Group contains precisely id/name/members; its entries are owned instance references.
            } else if ((REFERENCE_LISTS.contains(field) || (field.equals("members") && object.size()==3 && object.has("id") && object.has("name"))) && value.isArray()) {
                ArrayNode replaced = JSON.createArrayNode();
                value.forEach(id -> replaced.add(mapped(id, ids))); object.set(field, replaced);
            } else if (field.equals("attachments") && value.isObject() && object.has("placements")) {
                ObjectNode attachments = JSON.createObjectNode();
                value.fields().forEachRemaining(e -> {
                    rewrite(e.getValue(), ids);
                    attachments.set(ids.getOrDefault(e.getKey(), e.getKey()), e.getValue());
                });
                object.set(field, attachments);
            } else if (field.equals("busLabelOffsets") && value.isObject()) {
                ObjectNode offsets = JSON.createObjectNode();
                value.fields().forEachRemaining(e -> offsets.set(ids.getOrDefault(e.getKey(), e.getKey()), e.getValue()));
                object.set(field, offsets);
            } else {
                // A new FK must be classified, rather than silently leaving a reference to the source project.
                if (field.endsWith("Id") && value.isTextual() && ids.containsKey(value.asText()) && !LIBRARY_REFERENCES.contains(field))
                    throw new IllegalArgumentException(modelMessage("project.copyReference", field));
                if (field.endsWith("Ids") && value.isArray() && !REFERENCE_LISTS.contains(field))
                    throw new IllegalArgumentException(modelMessage("project.copyReferences", field));
                rewrite(value, ids);
            }
        }
    }
}
