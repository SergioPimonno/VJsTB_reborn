package com.vjstb.ledscheme.model;

import java.util.List;
import java.util.Map;

/** One explicit Ethernet card-to-card choice on a sheet. A null source card denotes a flat controller.
 * Only explicit returns to a controller need an exclusion. Converter overrides use SignalPortMapping. */
public record SignalCardMapping(String controllerId, String sourceCardId, String upstreamEdgeId,
                                String converterNodeId, String converterCardId, List<Direct> direct, List<Fiber> fibers) {
    public record Direct(String sourcePortGroupId, int sourcePort, boolean backup) { }

    /** Socket indices are one-based within the named group. Freeze the block as well so
     * a reconfigured card cannot silently move an assignment to other Ethernet ports. */
    public record Block(String sourcePortGroupId, int socket, int first, int count) { }
    public record Fiber(Block block, String upstreamEdgeId, String converterNodeId, String converterCardId,
                        String converterPortGroupId, int converterSocket, int targetFirst) {
        public static Fiber controller(Block block) { return new Fiber(block, null, null, null, null, 0, 0); }
        public boolean direct() { return upstreamEdgeId == null; }
        Fiber remap(Map<String, String> nodes, Map<String, String> edges) {
            return direct() ? this : new Fiber(block, edges.getOrDefault(upstreamEdgeId, upstreamEdgeId),
                    nodes.getOrDefault(converterNodeId, converterNodeId), converterCardId, converterPortGroupId,
                    converterSocket, targetFirst);
        }
    }

    public SignalCardMapping(String controllerId, String sourceCardId, String upstreamEdgeId,
                             String converterNodeId, String converterCardId, List<Direct> direct) {
        this(controllerId, sourceCardId, upstreamEdgeId, converterNodeId, converterCardId, direct, List.of());
    }

    public SignalCardMapping {
        direct = direct == null ? List.of() : List.copyOf(direct);
        fibers = fibers == null ? List.of() : List.copyOf(fibers);
    }

    public SignalCardMapping remapSheet(Map<String, String> nodes, Map<String, String> edges) {
        return new SignalCardMapping(controllerId, sourceCardId,
                upstreamEdgeId == null ? null : edges.getOrDefault(upstreamEdgeId, upstreamEdgeId),
                converterNodeId == null ? null : nodes.getOrDefault(converterNodeId, converterNodeId),
                converterCardId, direct, fibers.stream().map(f -> f.remap(nodes, edges)).toList());
    }

    public SignalCardMapping withFibers(List<Fiber> choices) {
        return new SignalCardMapping(controllerId, sourceCardId, upstreamEdgeId, converterNodeId, converterCardId,
                direct, choices);
    }

    public SignalCardMapping withDirect(Direct port, boolean useController) {
        var next = new java.util.ArrayList<>(direct);
        next.remove(port);
        if (useController) next.add(port);
        return new SignalCardMapping(controllerId, sourceCardId, upstreamEdgeId, converterNodeId, converterCardId, next, fibers);
    }
}
