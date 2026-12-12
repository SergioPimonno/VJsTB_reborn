package com.vjstb.ledscheme.service;

import com.vjstb.ledscheme.model.*;
import com.vjstb.ledscheme.i18n.UiText;
import java.util.*;

/** Strict physical validation shared by the wiring picker, model and legend. */
public final class OpticalRouting {
    private OpticalRouting() { }
    public static boolean fiber(CardPort p) {
        String type = Objects.toString(p.getConnectorType(), "").toLowerCase(Locale.ROOT);
        return type.equals("fiber") || type.startsWith("fiber ");
    }
    public static CardPort group(List<SchemaCard> cards, String id) {
        var matches = cards.stream().flatMap(c -> c.getPorts().stream()).filter(p -> Objects.equals(id, p.getId())).toList();
        return matches.size() == 1 ? matches.get(0) : null;
    }
    public static SchemaNode node(Scene scene, String id) {
        var nodes = scene.getSchemaNodes().stream().filter(n -> Objects.equals(id, n.getId())).toList();
        return nodes.size() == 1 ? nodes.get(0) : null;
    }
    public static boolean valid(AppModel model, Scene scene, String sheet, OpticalRoute route) {
        if (scene == null || route == null) return false;
        var controllers = model.controllersInScene(scene).stream().filter(c -> Objects.equals(c.getId(), route.controllerId())).toList();
        if (controllers.size() != 1) return false;
        var cards = controllers.get(0).getCards().stream().filter(c -> Objects.equals(c.getId(), route.cardId())).toList();
        if (cards.size() != 1) return false;
        CardPort source = group(cards, route.fiberGroupId());
        if (!socket(source, route.fiberSocket(), false)) return false;
        var edges = model.schemaEdgesOfSheet(scene, sheet).stream().filter(e -> Objects.equals(e.getId(), route.edgeId())).toList();
        if (edges.size() != 1) return false;
        SchemaEdge edge = edges.get(0);
        if (edge.getMode() != SchemaMode.SIGNAL || edge.getFromCabinetInstanceId() != null || edge.getToCabinetInstanceId() != null
                || edge.getWireCount() != null && edge.getWireCount() < 1) return false;
        SchemaNode converter = node(scene, route.converterNodeId());
        boolean forward = Objects.equals(edge.getToNodeId(), route.converterNodeId());
        if (!forward && !Objects.equals(edge.getFromNodeId(), route.converterNodeId())) return false;
        SchemaNode controller = node(scene, forward ? edge.getFromNodeId() : edge.getToNodeId());
        if (converter == null || controller == null || converter.getType() != SchemaNodeType.CONVERTER
                || controller.getType() != SchemaNodeType.CONTROLLER
                || !Objects.equals(controller.getControllerInstanceRefId(), route.controllerId())
                || !Objects.equals(sheet, controller.getSheetId()) || !Objects.equals(sheet, converter.getSheetId())) return false;
        String sourceId = forward ? edge.getFromPortId() : edge.getToPortId();
        String targetId = forward ? edge.getToPortId() : edge.getFromPortId();
        if (!socket(group(controller.getCards(), sourceId), route.nodeSocket(), false)
                || !socket(group(converter.getCards(), targetId), route.converterSocket(), true)
                || model.edgeSourceRole(controller, sourceId) != InterfaceRole.LED_DATA
                || model.edgeSourceRole(converter, targetId) != InterfaceRole.LED_DATA) return false;
        CardPort ethernet = group(converter.getCards(), route.ethernetGroupId());
        if (ethernet == null || ethernet.getDirection() == PortDirection.IN) return false;
        ControllerInstance outputs = new ControllerInstance(); outputs.setCards(converter.getCards());
        int raw = 0;
        for (SchemaCard card : converter.getCards()) for (CardPort p : card.getPorts()) {
            if (p.getDirection() == PortDirection.IN) continue;
            if (p == ethernet) {
                int[] pool = outputs.ethernetPoolLocalPort(raw + route.firstPort());
                if (pool == null) return false;
                var block = OpticalPortGroups.containing(outputs.ethernetPortCountInPool(pool[0]), pool[1]);
                // This slice declares one complete existing block in one identified group.
                return block != null && pool[1] == block.first() && block.size() == route.count()
                        && route.firstPort() >= 1 && route.firstPort() + route.count() - 1 <= p.getCount();
            }
            raw += p.getCount();
        }
        return false;
    }
    private static boolean socket(CardPort p, int index, boolean input) {
        return p != null && fiber(p) && index >= 1 && index <= p.getCount()
                && (input ? p.getDirection() != PortDirection.OUT : p.getDirection() != PortDirection.IN);
    }
    public static boolean valid(AppModel model, Scene scene, OpticalRoute.Port port) {
        if (port == null || scene == null) return false;
        SchemaSheet sheet = model.schemaSheetById(scene, port.sheetId());
        if (sheet == null) return false;
        var routes = sheet.getOpticalRoutes().stream().filter(r -> Objects.equals(r.id(), port.routeId())).toList();
        if (routes.size() != 1) return false;
        OpticalRoute route = routes.get(0);
        return port.equals(route.port(sheet.getId(), port.port())) && port.port() >= route.firstPort()
                && port.port() < route.firstPort() + route.count() && valid(model, scene, sheet.getId(), route);
    }
    public static boolean sameOutput(OpticalRoute.Port a, OpticalRoute.Port b) {
        return a != null && b != null && Objects.equals(a.converterNodeId(), b.converterNodeId())
                && Objects.equals(a.groupId(), b.groupId()) && a.port() == b.port();
    }
    public static String sourceSocket(Scene scene, OpticalRoute route) {
        var matches = scene.getSchemaEdges().stream().filter(e -> Objects.equals(e.getId(), route.edgeId())).toList();
        if (matches.size() != 1) return null;
        var edge = matches.get(0);
        boolean forward = Objects.equals(edge.getToNodeId(), route.converterNodeId());
        return (forward ? edge.getFromNodeId() : edge.getToNodeId()) + "/"
                + (forward ? edge.getFromPortId() : edge.getToPortId()) + "/" + route.nodeSocket();
    }
    public static boolean occupied(Scene scene, OpticalRoute.Port p, SignalChain except) {
        return scene.getSignalChains().stream().filter(c -> c != except).anyMatch(c ->
                sameOutput(c.getRoutedPort(), p) || sameOutput(c.getBackupRoutedPort(), p));
    }
    /** A uniquely addressed downstream input may disprove a declared physical route. */
    public static boolean allowsEndpoint(AppModel model, Scene scene, OpticalRoute.Port port,
                                         List<String> units, boolean backup) {
        if (units.isEmpty()) return true;
        String unit = units.get(backup ? units.size() - 1 : 0);
        // A shared endpoint does not express an individual role: do not infer one.
        long uses = scene.getSignalChains().stream().filter(c -> !c.getCabinetInstanceIds().isEmpty())
                .mapToLong(c -> (unit.equals(c.getCabinetInstanceIds().get(0)) ? 1 : 0)
                        + ((c.getBackupPortNumber() != null || c.getBackupRoutedPort() != null)
                        && unit.equals(c.getCabinetInstanceIds().get(c.getCabinetInstanceIds().size() - 1)) ? 1 : 0)).sum();
        if (uses > 1 || backup && units.size() == 1) return true;
        for (SchemaEdge edge : model.schemaEdgesOfSheet(scene, port.sheetId())) {
            boolean from = Objects.equals(unit, edge.getFromCabinetInstanceId());
            boolean to = Objects.equals(unit, edge.getToCabinetInstanceId());
            if (from == to) continue;
            SchemaNode screen = node(scene, from ? edge.getFromNodeId() : edge.getToNodeId());
            if (screen == null || screen.getType() != SchemaNodeType.SCREEN) continue;
            SchemaNode peer = node(scene, from ? edge.getToNodeId() : edge.getFromNodeId());
            if (peer == null) continue;
            if (peer.getType() == SchemaNodeType.CONTROLLER) return false;
            if (peer.getType() == SchemaNodeType.CONVERTER) {
                String group = from ? edge.getToPortId() : edge.getFromPortId();
                if (!Objects.equals(peer.getId(), port.converterNodeId())
                        || group != null && !Objects.equals(group, port.groupId())) return false;
            }
        }
        return true;
    }
    public static List<OpticalRoute.Port> ports(AppModel model, Scene scene, String controller) {
        List<OpticalRoute.Port> result = new ArrayList<>();
        if (scene != null) for (SchemaSheet sheet : scene.getSchemaSheets()) for (OpticalRoute r : sheet.getOpticalRoutes()) {
            if (!Objects.equals(controller, r.controllerId()) || !valid(model, scene, sheet.getId(), r)) continue;
            for (int p = r.firstPort(); p < r.firstPort() + r.count(); p++) {
                var port = r.port(sheet.getId(), p);
                // Optical aliases share the same physical output, never another button/capacity.
                if (result.stream().noneMatch(old -> sameOutput(old, port))) result.add(port);
            }
        }
        return result;
    }
    public static String label(Scene scene, OpticalRoute.Port port) {
        SchemaNode node = scene == null ? null : node(scene, port.converterNodeId());
        if (node == null) return UiText.get("opticalRouting", "unavailable") + " P" + port.port();
        int card = 0;
        for (SchemaCard c : node.getCards()) {
            card++;
            int group = 0;
            for (CardPort p : c.getPorts()) {
                group++;
                if (Objects.equals(p.getId(), port.groupId())) return node.getLabel() + " / "
                        + UiText.get("portLegend", "group", card, group, p.getConnectorType()) + " P" + port.port();
            }
        }
        return node.getLabel() + " / " + UiText.get("opticalRouting", "unavailable") + " P" + port.port();
    }
    public static String label(Workspace workspace, OpticalRoute.Port port) {
        for (Project p : workspace.getProjects()) for (Scene s : p.getScenes()) {
            if (node(s, port.converterNodeId()) == null) continue;
            boolean present = s.getSchemaSheets().stream().filter(sheet -> Objects.equals(sheet.getId(), port.sheetId()))
                    .flatMap(sheet -> sheet.getOpticalRoutes().stream()).anyMatch(r -> r.port(port.sheetId(), port.port()).equals(port)
                            && s.getSchemaEdges().stream().anyMatch(e -> Objects.equals(e.getId(), r.edgeId())));
            return label(s, port) + (present ? "" : " [" + UiText.get("opticalRouting", "unavailable") + "]");
        }
        return label((Scene) null, port);
    }
}
