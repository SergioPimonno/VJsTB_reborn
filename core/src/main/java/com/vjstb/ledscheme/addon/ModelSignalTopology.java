package com.vjstb.ledscheme.addon;

import com.vjstb.ledscheme.model.*;
import com.vjstb.ledscheme.service.SchemaSheetMigration;
import java.util.ArrayList;
import java.util.List;
import static com.vjstb.ledscheme.addon.ProjectReadView.*;

/** Small read-only projection on EDT. Never calls lazy-migrating AppModel schema accessors. */
final class ModelSignalTopology {
    static final int MAX_NODES = 10_000, MAX_EDGES = 20_000, MAX_GROUPS = 50_000, MAX_SHEETS = 1_000;
    private ModelSignalTopology() { }
    static SignalTopology read(Context context, long revision, AddonHost.ProjectContext project, Scene scene) {
        if (scene == null || project.projectId() == null) return new SignalTopology(context, revision, project, List.of(), List.of(), List.of());
        // Bound before allocating projection lists. Counts of sockets are metadata, never expanded.
        if (scene.getSchemaNodes().size() > MAX_NODES || scene.getSchemaEdges().size() > MAX_EDGES || scene.getSchemaSheets().size() > MAX_SHEETS)
            throw limit();
        long groups = 0;
        for (var node : scene.getSchemaNodes()) if (node.getMode() == SchemaMode.SIGNAL) {
            groups += node.getCards().size() + node.getPowerConnectors().size();
            if (groups > MAX_GROUPS) throw limit();
            for (var card : node.getCards()) { groups += card.getPorts().size(); if (groups > MAX_GROUPS) throw limit(); }
        }
        var sheets = SchemaSheetMigration.sheetsOf(scene, SchemaMode.SIGNAL).stream()
                .map(s -> new Sheet(s.getId(), s.getName(), SchemaMode.SIGNAL.name())).toList();
        var nodes = new ArrayList<SignalNode>();
        for (var node : scene.getSchemaNodes()) if (node.getMode() == SchemaMode.SIGNAL)
            nodes.add(new SignalNode(ModelDeviceReferences.schemaReference(node), node.getScreenRefId()));
        var edges = new ArrayList<SignalEdge>();
        for (var edge : scene.getSchemaEdges()) if (edge.getMode() == SchemaMode.SIGNAL)
            edges.add(new SignalEdge(edge.getId(), edge.getSheetId(), edge.getFromNodeId(), edge.getToNodeId(),
                    edge.getFromPortId(), edge.getToPortId(), edge.getFromCabinetInstanceId(), edge.getToCabinetInstanceId(),
                    edge.getLabel(), edge.getWireCount(), edge.getWireType(), edge.getLengthM()));
        return new SignalTopology(context, revision, project, sheets, nodes, edges);
    }
    private static AddonException limit() { return new AddonException("signal_topology_limit", "Signal topology exceeds read limits"); }
}
