package com.vjstb.ledscheme.addon;

import com.vjstb.ledscheme.model.*;
import com.vjstb.ledscheme.service.AppModel;
import com.vjstb.ledscheme.service.NetworkDeviceLabels;
import com.vjstb.ledscheme.service.NetworkPlanLogic;
import java.util.ArrayList;
import java.util.List;
import static com.vjstb.ledscheme.addon.ProjectReadView.*;

/** Copies declared project references on EDT. It does not import, migrate, bind,
 * resolve DNS, infer physical identity or obtain any live device state. */
final class ModelDeviceReferences {
    private ModelDeviceReferences() { }
    static List<DeviceReference> read(AppModel app, Scene scene) {
        if (scene == null || app.getCurrentProject() == null) return List.of();
        var result = new ArrayList<DeviceReference>();
        for (var node : scene.getSchemaNodes()) {
            result.add(schemaReference(node));
        }
        var plan = scene.getNetworkManagerPlan();
        if (plan != null) for (var placement : plan.getDevices()) {
            var networks = new ArrayList<NetworkBinding>();
            for (var attachment : placement.getAttachments())
                networks.add(new NetworkBinding(attachment.getId(), attachment.getNetworkId(), attachment.getIpAddress(),
                        attachment.getSubnetMask(), attachment.getGateway(), attachment.getPorts(), attachment.getPorts().isEmpty()));
            // The network canvas uses zero as a layout fallback for a missing
            // catalogue entry. Here it must remain distinct from a declared zero.
            boolean missingType = placement.getDeviceTypeId() != null
                    && app.getWorkspace().networkDeviceTypeById(placement.getDeviceTypeId()) == null;
            var ports = List.of(
                    new PortGroup("ethernet", null, null, "Ethernet", PortDirection.IN_OUT.name(), "NETWORK",
                            missingType ? null : NetworkPlanLogic.ethernetPorts(app.getWorkspace(), placement)),
                    new PortGroup("optical", null, null, "Fiber", PortDirection.IN_OUT.name(), "NETWORK",
                            missingType ? null : NetworkPlanLogic.opticalPorts(app.getWorkspace(), placement)));
            result.add(new DeviceReference("networkPlacement", placement.getId(), placement.getLinkedSchemaNodeId(),
                    placement.getDeviceTypeId(), null, null, NetworkDeviceLabels.resolveLabel(placement, scene, app.getWorkspace()),
                    placement.isAdminLaptop() ? "ADMIN_COMPUTER" : "NETWORK_DEVICE", ports, networks));
        }
        return List.copyOf(result);
    }
    static DeviceReference schemaReference(SchemaNode node) {
        var ports = new ArrayList<PortGroup>();
        for (var card : node.getCards()) for (var port : card.getPorts())
            ports.add(port(port, card.getId(), card.getName()));
        for (var port : node.getPowerConnectors()) ports.add(port(port, null, null));
        return new DeviceReference("schemaNode", node.getId(), node.getId(), node.getNetworkDeviceTypeId(),
                node.getControllerInstanceRefId(), node.getSheetId(), node.getLabel(), name(node.getType()), ports, List.of());
    }
    private static PortGroup port(CardPort port, String cardId, String label) {
        return new PortGroup(port.getId(), cardId, label, port.getConnectorType(), name(port.getDirection()), name(port.getRole()),
                port.getCount() < 0 ? null : port.getCount());
    }
    private static String name(Enum<?> value) { return value == null ? "UNKNOWN" : value.name(); }
}
