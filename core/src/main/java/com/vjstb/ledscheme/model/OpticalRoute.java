package com.vjstb.ledscheme.model;

/** Engineer-confirmed physical route. Indices are local to the identified groups, never
 * synthetic controller port numbers. Optical roles do not encode downstream redundancy. */
public record OpticalRoute(String id, String controllerId, String cardId, String fiberGroupId,
        int fiberSocket, String edgeId, int nodeSocket, int converterSocket,
        String converterNodeId, String ethernetGroupId, int firstPort, int count) {
    public record Port(String sheetId, String routeId, String controllerId, String cardId,
            String fiberGroupId, int fiberSocket, String converterNodeId, String groupId, int port) { }
    public enum Role { MAIN, BACKUP }
    public Port port(String sheetId, int local) {
        return new Port(sheetId, id, controllerId, cardId, fiberGroupId, fiberSocket,
                converterNodeId, ethernetGroupId, local);
    }
    public OpticalRoute remap(java.util.Map<String, String> nodes, java.util.Map<String, String> edges) {
        return new OpticalRoute(id, controllerId, cardId, fiberGroupId, fiberSocket,
                edges.getOrDefault(edgeId, edgeId), nodeSocket, converterSocket,
                nodes.getOrDefault(converterNodeId, converterNodeId), ethernetGroupId, firstPort, count);
    }
}
