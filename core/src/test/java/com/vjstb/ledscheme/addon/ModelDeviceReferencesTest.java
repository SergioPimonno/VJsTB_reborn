package com.vjstb.ledscheme.addon;

import com.vjstb.ledscheme.model.*;
import com.vjstb.ledscheme.service.AppModel;
import com.vjstb.ledscheme.store.WorkspaceStore;
import java.nio.file.Path;
import java.util.*;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import static org.junit.jupiter.api.Assertions.*;
import static com.vjstb.ledscheme.addon.ProjectReadViewTest.*;

/** Project declarations must not turn into live status, inferred identities,
 * network probes or mutations. Connector shape alone cannot identify LED ports. */
class ModelDeviceReferencesTest {
    @TempDir Path temp;
    AppModel model(java.util.function.Consumer<Scene> setup) throws Exception {
        var app = new AppModel(new WorkspaceStore(temp.resolve(UUID.randomUUID() + ".json").toFile()));
        edt(() -> { app.selectProject(app.addProject("Fixture")); app.selectScene(app.addScene("Scene")); setup.accept(app.getCurrentScene()); });
        return app;
    }
    static CardPort port(String id, InterfaceRole role, int count) {
        var port = new CardPort("RJ45", PortDirection.OUT, count); port.setId(id); port.setRole(role); return port;
    }
    static NetworkDevicePlacement placement(String id, String address) {
        var device = new NetworkDevicePlacement(); device.setId(id); device.setCustomLabel("Same label");
        var network = new NetworkAttachment("net"); network.setIpAddress(address); device.getAttachments().add(network); return device;
    }
    static ProjectReadView.Snapshot snapshot(AppModel app) throws Exception {
        try (var view = new ModelProjectReadView(app)) { return read(view, null); }
    }
    @Test void declaredRolesStayDistinctAndLargePortCountsStayGrouped() throws Exception {
        var app = model(scene -> {
            var node = new SchemaNode(SchemaMode.SIGNAL, SchemaNodeType.CONTROLLER, "Controller", 0, 0, null);
            node.setControllerInstanceRefId("controller-instance"); node.setSheetId("sheet");
            node.getCards().add(new SchemaCard("Outputs", new ArrayList<>(List.of(
                    port("led", InterfaceRole.LED_DATA, 16), port("control", InterfaceRole.CONTROL, 1),
                    port("unknown", null, 1_000_000)))));
            scene.getSchemaNodes().add(node);
        });
        var ref = snapshot(app).devices().getFirst();
        assertEquals("schemaNode", ref.sourceKind()); assertEquals(ref.sourceId(), ref.linkedSchemaNodeId());
        assertEquals("controller-instance", ref.controllerInstanceId()); assertEquals("sheet", ref.sheetId());
        assertEquals(3, ref.ports().size());
        assertEquals(List.of("LED_DATA", "CONTROL", "UNKNOWN"), ref.ports().stream().map(ProjectReadView.PortGroup::role).toList());
        assertEquals(1_000_000, ref.ports().get(2).count());
        assertTrue(ref.ports().stream().allMatch(p -> p.connector().equals("RJ45") && p.direction().equals("OUT")));
    }
    @Test void sameIpAndLabelDoNotMergeReferencesAndBrokenLinkIsPreserved() throws Exception {
        var app = model(scene -> {
            var plan = new NetworkManagerPlan(); scene.setNetworkManagerPlan(plan);
            var a = placement("a", "192.0.2.10"); var b = placement("b", "192.0.2.10");
            a.setLinkedSchemaNodeId("deleted-node"); plan.getDevices().addAll(List.of(a,b));
        });
        var refs = snapshot(app).devices(); assertEquals(2, refs.size());
        assertEquals(List.of("a","b"), refs.stream().map(ProjectReadView.DeviceReference::sourceId).toList());
        assertEquals("deleted-node", refs.getFirst().linkedSchemaNodeId());
        assertEquals(refs.getFirst().networks().getFirst().address(), refs.getLast().networks().getFirst().address());
    }
    @Test void explicitSchemaLinkDoesNotConflatePlacementIdWithPhysicalDeviceId() throws Exception {
        var app = model(scene -> {
            var node = new SchemaNode(SchemaMode.SIGNAL, SchemaNodeType.SERVER, "Server", 0, 0, null); node.setId("node");
            scene.getSchemaNodes().add(node); var plan = new NetworkManagerPlan(); scene.setNetworkManagerPlan(plan);
            var device = placement("placement", "192.0.2.12"); device.setLinkedSchemaNodeId("node"); device.setCustomLabel("");
            plan.getDevices().add(device);
        });
        var refs = snapshot(app).devices(); assertEquals(2, refs.size());
        assertEquals("node", refs.getFirst().sourceId()); assertEquals("placement", refs.getLast().sourceId());
        assertEquals("node", refs.getLast().linkedSchemaNodeId()); assertEquals("Server", refs.getLast().label());
    }
    @Test void missingCatalogueCountIsUnknownButDeclaredZeroRemainsZero() throws Exception {
        var app = model(scene -> {
            var plan = new NetworkManagerPlan(); scene.setNetworkManagerPlan(plan);
            var unknown = placement("missing", ""); unknown.setDeviceTypeId("deleted-type"); unknown.setEthernetPortCount(99);
            var empty = placement("zero", ""); empty.setEthernetPortCount(0); empty.setOpticalPortCount(0);
            plan.getDevices().addAll(List.of(unknown,empty));
        });
        var refs = snapshot(app).devices();
        assertTrue(refs.getFirst().ports().stream().allMatch(p -> p.count() == null));
        assertTrue(refs.getLast().ports().stream().allMatch(p -> Integer.valueOf(0).equals(p.count())));
        assertTrue(refs.stream().flatMap(r -> r.ports().stream()).allMatch(p -> p.role().equals("NETWORK") && p.direction().equals("IN_OUT")));
    }
    @Test void knownCatalogueCountsOverridePlacementFallback() throws Exception {
        var app = model(scene -> scene.setNetworkManagerPlan(new NetworkManagerPlan()));
        edt(() -> {
            var type = new NetworkDeviceType(); type.setName("Catalog device"); type.setEthernetPortCount(8); type.setOpticalPortCount(2);
            var saved = app.addNetworkDeviceType(type); var device = placement("catalog", "");
            device.setDeviceTypeId(saved.getId()); device.setEthernetPortCount(99);
            app.getCurrentScene().getNetworkManagerPlan().getDevices().add(device);
        });
        assertEquals(List.of(8,2), snapshot(app).devices().getFirst().ports().stream().map(ProjectReadView.PortGroup::count).toList());
    }
    @Test void attachmentScopesAndDeepCopiesSurviveLaterModelChanges() throws Exception {
        var source = new AtomicReference<NetworkDevicePlacement>();
        var app = model(scene -> {
            var plan = new NetworkManagerPlan(); scene.setNetworkManagerPlan(plan); var device = placement("nic", "192.0.2.1");
            var second = new NetworkAttachment("content"); second.setIpAddress("198.51.100.1"); second.setPorts(new ArrayList<>(List.of(2,3)));
            device.getAttachments().add(second); plan.getDevices().add(device); source.set(device);
        });
        var snap = snapshot(app); var ref = snap.devices().getFirst();
        assertTrue(ref.networks().getFirst().allPorts()); assertFalse(ref.networks().getLast().allPorts());
        assertEquals(List.of(2,3), ref.networks().getLast().ports());
        assertThrows(UnsupportedOperationException.class, () -> snap.devices().clear());
        assertThrows(UnsupportedOperationException.class, () -> ref.ports().clear());
        assertThrows(UnsupportedOperationException.class, () -> ref.networks().clear());
        assertThrows(UnsupportedOperationException.class, () -> ref.networks().getLast().ports().add(4));
        edt(() -> { source.get().getAttachments().getLast().getPorts().clear(); source.get().getAttachments().getFirst().setIpAddress("203.0.113.1"); });
        assertEquals(List.of(2,3), ref.networks().getLast().ports()); assertEquals("192.0.2.1", ref.networks().getFirst().address());
    }
    @Test void readDoesNotCreateNetworkPlanOrRepairMissingSheet() throws Exception {
        var app = model(scene -> { scene.setNetworkManagerPlan(null); scene.getSchemaSheets().clear();
            var node = new SchemaNode(SchemaMode.SIGNAL, SchemaNodeType.CUSTOM, "Device", 0, 0, null); node.setSheetId(null); scene.getSchemaNodes().add(node); });
        var snap = snapshot(app); assertTrue(snap.sheets().isEmpty()); assertEquals(1, snap.devices().size());
        assertNull(snap.devices().getFirst().sheetId());
        edt(() -> { assertNull(app.getCurrentScene().getNetworkManagerPlan()); assertTrue(app.getCurrentScene().getSchemaSheets().isEmpty());
            assertNull(app.getCurrentScene().getSchemaNodes().getFirst().getSheetId()); });
    }
}
