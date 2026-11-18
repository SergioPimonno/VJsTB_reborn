package com.vjstb.ledscheme.api.ops;

import com.fasterxml.jackson.databind.node.ObjectNode;
import com.vjstb.ledscheme.api.*;
import com.vjstb.ledscheme.model.EquipmentPreset;
import com.vjstb.ledscheme.model.SchemaNode;

/** The same personal-library save as the node context menu, with explicit replacement and revision guards.
 * Library changes have no scene undo; never disguise them as an atomic scene batch or modify shared records. */
public final class SchemaLibraryOps {
    private SchemaLibraryOps() { }
    public static void register(ApiRegistry registry) {
        registry.register(ApiOperation.op("schema.node.library.preview", ApiScope.READ)
                .title("Проверить сохранение блока в библиотеку")
                .description("Состав карт/портов, ограничения переноса и совпадение имени в личной библиотеке. "
                        + "Ничего не сохраняет и не выбирает. Имя обязательно; existingPersonalPreset — только личная запись.")
                .params(SchemaEditOps.nodeParams().string("name", "Название пресета", true).build())
                .handler((c, p) -> {
                    SchemaNode node = SchemaEditOps.node(c.model(), p, "nodeId");
                    String name = name(ApiJson.requireText(p, "name"));
                    ObjectNode out = summary(node);
                    out.put("name", name);
                    EquipmentPreset existing = c.model().findPersonalPresetForNode(node, name);
                    out.set("existingPersonalPreset", existing == null ? ApiJson.MAPPER.nullNode() : SchemaEditOps.tree(existing));
                    return out;
                }));
        registry.register(ApiOperation.op("schema.node.saveToLibrary", ApiScope.WRITE)
                .title("Сохранить блок в личную библиотеку")
                .description("Штатное сохранение блока с независимыми картами/портами и новыми id. "
                        + "Требует baseRevision. Без replacePresetId создаёт новый; совпавшее имя даёт 409 preset_exists. "
                        + "Для замены явно укажите id личного пресета того же имени/типа/режима; описание при замене не передавать. "
                        + "Замена сохраняет id/метаданные, сбрасывает defaultCardTemplateIds. Общие записи запрещены. "
                        + "Не меняет сцену/выбор; как в UI, Ctrl+Z для библиотеки нет. "
                        + "Не переносит размер, положение, ориентацию и размещение гнёзд. Ответ preset и состав.")
                .ownUndo().requiresRevision()
                .params(SchemaEditOps.nodeParams().string("name", "Название пресета", true)
                        .string("description", "Описание только нового пресета", false)
                        .string("replacePresetId", "Явно заменить личный пресет из preview", false).build())
                .handler((c, p) -> {
                    SchemaNode node = SchemaEditOps.node(c.model(), p, "nodeId");
                    String name = name(ApiJson.requireText(p, "name"));
                    if (node.getCards().isEmpty() && node.getPowerConnectors().isEmpty())
                        throw ApiException.badRequest("Добавьте блоку карты или разъёмы — пустой пресет сохранить нельзя");
                    if (p.path("description").asText("").length() > 4000) throw ApiException.badRequest("Описание: до 4000 символов");
                    EquipmentPreset preset;
                    boolean replace = p.has("replacePresetId");
                    if (replace) {
                        if (p.has("description")) throw ApiException.badRequest("При замене описание сохраняется; не передавайте description");
                        String id = ApiJson.requireText(p, "replacePresetId");
                        preset = c.model().equipmentPresetById(id);
                        if (preset == null) throw ApiException.notFound("Нет пресета для замены");
                        if (c.model().isSharedEquipmentPreset(id)) throw ApiException.forbidden("Общий пресет заменить нельзя");
                        if (preset.getMode() != node.getMode() || preset.getCategory() != node.getType()
                                || preset.getName() == null || !preset.getName().trim().equalsIgnoreCase(name))
                            throw ApiException.badRequest("Для замены нужны совпадающие имя, тип и режим личного пресета");
                        c.model().replaceEquipmentPresetContents(preset, node);
                    } else {
                        EquipmentPreset existing = c.model().findPersonalPresetForNode(node, name);
                        if (existing != null) throw new ApiException(409, "preset_exists",
                                "Личный пресет уже существует: " + existing.getId() + "; проверьте preview и явно задайте replacePresetId");
                        preset = c.model().saveSchemaNodeAsPreset(node, name, p.path("description").asText(""));
                    }
                    ObjectNode out = summary(node).put("replaced", replace);
                    out.set("preset", SchemaEditOps.tree(preset));
                    return out;
                }));
    }
    private static String name(String value) {
        String name = value.trim();
        if (name.length() > 160) throw ApiException.badRequest("Название: до 160 символов");
        return name;
    }
    private static ObjectNode summary(SchemaNode node) {
        ObjectNode out = ApiJson.MAPPER.createObjectNode().put("cards", node.getCards().size())
                .put("cardPorts", node.getCards().stream().mapToInt(c -> c.getPorts().size()).sum())
                .put("powerConnectors", node.getPowerConnectors().size()).put("undoSupported", false)
                .put("canSave", !node.getCards().isEmpty() || !node.getPowerConnectors().isEmpty());
        out.putArray("notCopied").add("position").add("size").add("orientation").add("portPlacements").add("sceneReferences");
        return out;
    }
}
