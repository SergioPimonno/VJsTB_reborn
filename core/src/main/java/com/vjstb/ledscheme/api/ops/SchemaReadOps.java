package com.vjstb.ledscheme.api.ops;

import com.vjstb.ledscheme.api.*;
import com.vjstb.ledscheme.model.*;
import java.util.ArrayList;
import java.util.List;

/** Sheet discovery for rendering/export, and stable basic node/edge geometry for inspecting the result. */
public final class SchemaReadOps {
    private SchemaReadOps() { }
    public record Sheet(String id, String name, String mode, int nodes, int edges) { }
    public record Node(String id, String type, String label, double x, double y, double width, double height,
                       String screenId, String controllerId) { }
    public record Edge(String id, String fromNodeId, String toNodeId, String fromPortId, String toPortId,
                       String label, Integer wireCount, String wireType, Double lengthM) { }
    public record Details(String id, String name, String mode, List<Node> nodes, List<Edge> edges) { }

    public static void register(ApiRegistry r) {
        r.register(ApiOperation.op("schema.sheets", ApiScope.READ).title("Листы блок-схем")
                .description("Все листы питания и сигнала сцены: id для schema.render/export.schema.png, имена, число узлов и связей.")
                .params(ApiJson.object().string("sceneId", "id сцены", true).build()).handler((ctx, p) -> {
                    Scene scene = ProjectOps.scene(ctx.model(), ApiJson.requireText(p, "sceneId"));
                    List<Sheet> sheets = new ArrayList<>();
                    for (SchemaSheet s : scene.getSchemaSheets()) sheets.add(new Sheet(s.getId(), s.getName(),
                            s.getMode().name().toLowerCase(java.util.Locale.ROOT),
                            ctx.model().schemaNodesOfSheet(scene, s.getId()).size(), ctx.model().schemaEdgesOfSheet(scene, s.getId()).size()));
                    return sheets;
                }));
        r.register(ApiOperation.op("schema.get", ApiScope.READ).title("Содержимое блок-схемы")
                .description("Геометрия узлов и соединения одного листа. Базовое чтение: детальные карты/гнёзда и редактирование пока не предоставляются.")
                .params(ApiJson.object().string("sceneId", "id сцены", true).string("sheetId", "id листа", true).build())
                .handler((ctx, p) -> {
                    Scene scene = ProjectOps.scene(ctx.model(), ApiJson.requireText(p, "sceneId"));
                    SchemaSheet sheet = ctx.model().schemaSheetById(scene, ApiJson.requireText(p, "sheetId"));
                    if (sheet == null) throw ApiException.notFound("Нет листа");
                    List<Node> nodes = ctx.model().schemaNodesOfSheet(scene, sheet.getId()).stream()
                            .map(n -> new Node(n.getId(), n.getType().name(), n.getLabel(), n.getX(), n.getY(),
                                    n.getWidth(), n.getHeight(), n.getScreenRefId(), n.getControllerInstanceRefId())).toList();
                    List<Edge> edges = ctx.model().schemaEdgesOfSheet(scene, sheet.getId()).stream()
                            .map(e -> new Edge(e.getId(), e.getFromNodeId(), e.getToNodeId(), e.getFromPortId(),
                                    e.getToPortId(), e.getLabel(), e.getWireCount(), e.getWireType(), e.getLengthM())).toList();
                    return new Details(sheet.getId(), sheet.getName(), sheet.getMode().name().toLowerCase(java.util.Locale.ROOT), nodes, edges);
                }));
    }
}
