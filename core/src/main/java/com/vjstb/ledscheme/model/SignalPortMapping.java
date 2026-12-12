package com.vjstb.ledscheme.model;

/** An engineer-declared mapping, never inferred from names, wire counts or matching numbers.
 * Source port is 1-based within its frozen CardPort group (null group for a flat controller).
 * Destination port is 1-based within the explicitly selected converter CardPort group.
 * The upstream edge proves a controller/converter connection on the owning sheet, not its channel map.
 * Main/Backup declare separate downstream connections. Optical redundancy (e.g. OPT1/OPT3)
 * feeding one shared Ethernet socket is not two destinations; that socket remains unique. */
public record SignalPortMapping(String controllerId, String sourcePortGroupId, int sourcePort,
                                boolean backup, String upstreamEdgeId, String converterNodeId,
                                String converterPortGroupId, int converterPort) {
    public SignalPortMapping remapSheet(java.util.Map<String, String> nodes, java.util.Map<String, String> edges) {
        return new SignalPortMapping(controllerId, sourcePortGroupId, sourcePort, backup,
                edges.getOrDefault(upstreamEdgeId, upstreamEdgeId),
                nodes.getOrDefault(converterNodeId, converterNodeId), converterPortGroupId, converterPort);
    }
}
