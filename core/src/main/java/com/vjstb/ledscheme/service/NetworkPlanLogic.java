package com.vjstb.ledscheme.service;

import com.vjstb.ledscheme.i18n.UiText;

import com.vjstb.ledscheme.model.*;
import java.util.*;

/** Shared, side-effect-free plan editing used by the network canvas and external API.
 * It never probes the network, changes OS interfaces, selects scenes or saves files. */
public final class NetworkPlanLogic {
    private NetworkPlanLogic() {}
    public record ImportGroup(String suggestedName,List<AppModel.NetworkGraphDevice> devices,List<AppModel.NetworkGraphDevice> switches,List<AppModel.NetworkGraphLink> links) {}
    public record SchemaImportPreview(List<ImportGroup> newGroups,int alreadyImportedCount) {}
    public static SchemaImportPreview previewSchemaImport(AppModel model, Scene scene, NetworkManagerPlan plan, String sheetId) {
        if (scene == null) {
            return new SchemaImportPreview(List.of(), 0);
        }
        AppModel.NetworkGraph graph = model.networkGraphFromSheet(scene, sheetId);
        java.util.Set<String> usedAnywhere = plan.getDevices().stream()
                .map(NetworkDevicePlacement::getLinkedSchemaNodeId)
                .filter(java.util.Objects::nonNull)
                .collect(java.util.stream.Collectors.toSet());

        List<AppModel.NetworkGraphDevice> newDevices = graph.devices().stream()
                .filter(d -> !usedAnywhere.contains(d.nodeId())).toList();
        List<AppModel.NetworkGraphDevice> newSwitches = graph.switches().stream()
                .filter(d -> !usedAnywhere.contains(d.nodeId())).toList();
        int alreadyImportedCount = (int) java.util.stream.Stream.concat(graph.devices().stream(),graph.switches().stream())
                .map(AppModel.NetworkGraphDevice::nodeId).distinct().filter(usedAnywhere::contains).count();

        java.util.Map<String, AppModel.NetworkGraphDevice> allById = new java.util.LinkedHashMap<>();
        newDevices.forEach(d -> allById.put(d.nodeId(), d));
        newSwitches.forEach(d -> allById.put(d.nodeId(), d));
        java.util.Set<String> switchIds = newSwitches.stream()
                .map(AppModel.NetworkGraphDevice::nodeId).collect(java.util.stream.Collectors.toSet());

        List<AppModel.NetworkGraphLink> relevantLinks = graph.links().stream()
                .filter(l -> allById.containsKey(l.fromNodeId()) && allById.containsKey(l.toNodeId())).toList();

        java.util.Map<String, String> parent = new java.util.LinkedHashMap<>();
        for (String id : allById.keySet()) {
            parent.put(id, id);
        }
        for (AppModel.NetworkGraphLink l : relevantLinks) {
            unionComponents(parent, l.fromNodeId(), l.toNodeId());
        }
        java.util.Map<String, List<String>> components = new java.util.LinkedHashMap<>();
        for (String id : allById.keySet()) {
            components.computeIfAbsent(findComponent(parent, id), k -> new ArrayList<>()).add(id);
        }

        List<ImportGroup> groups = new ArrayList<>();
        int autoIndex = 1;
        for (List<String> ids : components.values()) {
            List<AppModel.NetworkGraphDevice> gDevices = new ArrayList<>();
            List<AppModel.NetworkGraphDevice> gSwitches = new ArrayList<>();
            for (String id : ids) {
                (switchIds.contains(id) ? gSwitches : gDevices).add(allById.get(id));
            }
            List<AppModel.NetworkGraphLink> gLinks = relevantLinks.stream()
                    .filter(l -> ids.contains(l.fromNodeId()) && ids.contains(l.toNodeId())).toList();
            String name = gSwitches.size() == 1 ? gSwitches.get(0).label()
                    : UiText.get("networkService", "import.groupName", Integer.toString(autoIndex++));
            groups.add(new ImportGroup(name, gDevices, gSwitches, gLinks));
        }
        return new SchemaImportPreview(groups, alreadyImportedCount);
    }
    private static String findComponent(java.util.Map<String, String> parent, String id) {
        String root = id;
        while (!parent.get(root).equals(root)) {
            root = parent.get(root);
        }
        while (!parent.get(id).equals(root)) {
            String next = parent.get(id);
            parent.put(id, root);
            id = next;
        }
        return root;
    }
    private static void unionComponents(java.util.Map<String, String> parent, String a, String b) {
        String rootA = findComponent(parent, a);
        String rootB = findComponent(parent, b);
        if (!rootA.equals(rootB)) {
            parent.put(rootA, rootB);
        }
    }
    public static List<AppModel.NetworkGraphLink> applySchemaImport(AppModel model, Scene scene, NetworkManagerPlan plan, List<ImportGroup> groups) {
        List<AppModel.NetworkGraphLink> skippedLinks = new ArrayList<>();
        for (ImportGroup group : groups) {
            Network network = new Network();
            network.setName(group.suggestedName());
            network.setColor(defaultColorForIndex(plan.getNetworks().size()).getRGB());
            plan.getNetworks().add(network);

            java.util.Map<String, NetworkDevicePlacement> placementByNodeId = new java.util.LinkedHashMap<>();
            for (AppModel.NetworkGraphDevice d : group.devices()) {
                placementByNodeId.put(d.nodeId(), placeImported(plan, d.nodeId(), network));
            }
            for (AppModel.NetworkGraphDevice s : group.switches()) {
                NetworkDevicePlacement sp = placeImported(plan, s.nodeId(), network);
                // Коммутатор из общей схемы (узел с networkDeviceTypeId) должен прийти как
                // КАТАЛОЖНЫЙ блок — с зелёным цветом и числом портов из типа библиотеки, а
                // не как обычный «связанный» блок с 4 портами по умолчанию (баг-репорт
                // 2026-09-25: «Aruba перенеслась как обычный блок, а не сетевой»).
                // linkedSchemaNodeId остаётся — по нему работает дедупликация и подпись.
                String typeId = networkDeviceTypeIdOfNode(model, scene, s.nodeId());
                if (typeId != null) {
                    sp.setDeviceTypeId(typeId);
                }
                placementByNodeId.put(s.nodeId(), sp);
            }

            for (AppModel.NetworkGraphLink link : group.links()) {
                NetworkDevicePlacement from = placementByNodeId.get(link.fromNodeId());
                NetworkDevicePlacement to = placementByNodeId.get(link.toNodeId());
                if (from == null || to == null) {
                    continue;
                }
                Integer fromPort = firstFreePort(model.getWorkspace(), plan, from);
                Integer toPort = firstFreePort(model.getWorkspace(), plan, to);
                if (fromPort == null || toPort == null) {
                    skippedLinks.add(link);
                    continue;
                }
                NetworkLink nl = new NetworkLink();
                nl.setFromDeviceId(from.getId());
                nl.setFromPort(fromPort);
                nl.setToDeviceId(to.getId());
                nl.setToPort(toPort);
                plan.getLinks().add(nl);
            }

            autoArrangeNetwork(plan, network.getId());
        }
        return skippedLinks;
    }
    /** id типа сетевого устройства узла схемы текущей сцены, если он ещё есть в библиотеке
     *  (иначе {@code null} — с несуществующим типом у блока было бы 0 портов). Узел
     *  ищется по всем схемам сцены (плоский список, id уникальны); импортируется только
     *  узел выбранной схемы, но тип читается тем же поиском — устойчиво и к узлу,
     *  исчезнувшему вместе с удалённой схемой (тогда {@code null}). */
    private static String networkDeviceTypeIdOfNode(AppModel model, Scene scene, String schemaNodeId) {
        if (scene == null) {
            return null;
        }
        for (SchemaNode n : scene.getSchemaNodes()) {
            if (n.getId().equals(schemaNodeId)) {
                String typeId = n.getNetworkDeviceTypeId();
                return typeId != null && model.getWorkspace().networkDeviceTypeById(typeId) != null ? typeId : null;
            }
        }
        return null;
    }
    private static NetworkDevicePlacement placeImported(NetworkManagerPlan plan, String schemaNodeId, Network network) {
        NetworkDevicePlacement p = new NetworkDevicePlacement();
        p.setLinkedSchemaNodeId(schemaNodeId);
        p.setXMm(nextSpotX(plan));
        p.setYMm(0);
        p.getAttachments().add(new NetworkAttachment(network.getId()));
        plan.getDevices().add(p);
        return p;
    }
    public static void autoArrangeNetwork(NetworkManagerPlan plan, String networkId) {
        List<NetworkDevicePlacement> devices = NetworkTopology.devicesInNetwork(plan, networkId);
        if (devices.isEmpty()) {
            return;
        }
        double gap = 30;
        double anchorX = Double.MAX_VALUE, anchorY = Double.MAX_VALUE;
        double maxW = 0, maxH = 0;
        for (NetworkDevicePlacement d : devices) {
            anchorX = Math.min(anchorX, d.getXMm());
            anchorY = Math.min(anchorY, d.getYMm());
            maxW = Math.max(maxW, d.getWidth());
            maxH = Math.max(maxH, d.getHeight());
        }
        int cols = Math.max(1, (int) Math.ceil(Math.sqrt(devices.size())));
        for (int i = 0; i < devices.size(); i++) {
            NetworkDevicePlacement d = devices.get(i);
            int row = i / cols;
            int col = i % cols;
            d.setXMm(anchorX + col * (maxW + gap));
            d.setYMm(anchorY + row * (maxH + gap));
        }

    }
    public static double nextSpotX(NetworkManagerPlan plan) { return plan.getDevices().size()*160.0; }
    public static java.awt.Color defaultColorForIndex(int index) { return java.awt.Color.getHSBColor((float)(Math.max(0,index)*0.618033988749895%1.0),0.62f,0.92f); }
    public static int ethernetPorts(Workspace workspace, NetworkDevicePlacement d) { var type=d.getDeviceTypeId()==null?null:workspace.networkDeviceTypeById(d.getDeviceTypeId());return Math.max(0,d.getDeviceTypeId()==null?d.getEthernetPortCount():type==null?0:type.getEthernetPortCount()); }
    public static int opticalPorts(Workspace workspace, NetworkDevicePlacement d) { var type=d.getDeviceTypeId()==null?null:workspace.networkDeviceTypeById(d.getDeviceTypeId());return Math.max(0,d.getDeviceTypeId()==null?d.getOpticalPortCount():type==null?0:type.getOpticalPortCount()); }
    public static int totalPorts(Workspace workspace, NetworkDevicePlacement d) { return ethernetPorts(workspace,d)+opticalPorts(workspace,d); }
    public static Integer firstFreePort(Workspace workspace,NetworkManagerPlan plan,NetworkDevicePlacement d) { for(int p=1;p<=totalPorts(workspace,d);p++){ final int port=p;if(plan.getLinks().stream().noneMatch(l->(d.getId().equals(l.getFromDeviceId())&&port==l.getFromPort())||(d.getId().equals(l.getToDeviceId())&&port==l.getToPort())))return p; }return null; }
}
