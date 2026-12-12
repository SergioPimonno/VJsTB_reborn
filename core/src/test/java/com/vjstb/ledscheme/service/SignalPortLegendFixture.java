package com.vjstb.ledscheme.service;

import com.vjstb.ledscheme.model.*;
import com.vjstb.ledscheme.store.WorkspaceStore;
import java.nio.file.Path;
import java.util.List;

/** Small synthetic topology shared by model and Swing checks. No library/profile/device access. */
public final class SignalPortLegendFixture {
    public final AppModel model;
    public final Scene scene;
    public final Screen screen;
    public final ControllerInstance controller;
    public final SchemaSheet sheet;
    public final SchemaNode controllerNode;
    public final SchemaNode first;
    public final SchemaNode second;
    public final SignalChain chain;

    public SignalPortLegendFixture(Path directory, boolean modular) {
        model = new AppModel(new WorkspaceStore(directory.resolve("workspace.json").toFile()));
        model.selectProject(model.addProject("Fixture"));
        scene = model.addScene("Сцена / Stage"); model.selectScene(scene);
        CabinetType type = new CabinetType(); type.setName("Cabinet"); type.setWidthMm(500); type.setHeightMm(500);
        type.setResolutionWidth(128); type.setResolutionHeight(128);
        type = model.addCabinetType(type);
        screen = model.addScreen("Экран / Screen", type.getId(), 1, 4, 0, 0); model.selectScreen(screen);
        var preset = model.addControllerPreset("Controller", "", 8, 1000, 0, false, modular ? List.of(
                new SchemaCard("Card A", List.of(new CardPort("Fiber", PortDirection.OUT, 2),
                        new CardPort("Ethernet", PortDirection.OUT, 4))),
                new SchemaCard("Card B", List.of(new CardPort("Fiber", PortDirection.OUT, 2),
                        new CardPort("Ethernet", PortDirection.OUT, 4)))) : List.of());
        controller = model.addControllerToScreen(screen, preset.getId(), null);
        controller.setLabel("Controller 1");
        sheet = model.currentSchemaSheet(SchemaMode.SIGNAL);
        controllerNode = model.addSchemaNode(SchemaMode.SIGNAL, SchemaNodeType.CONTROLLER, "Controller", 0, 0, null);
        model.linkSchemaNodeToController(controllerNode, controller.getId());
        first = converter("CVT4K 1"); second = converter("CVT4K 2");
        model.addSchemaEdge(SchemaMode.SIGNAL, controllerNode.getId(), null, first.getId(), null, null);
        model.addSchemaEdge(SchemaMode.SIGNAL, second.getId(), null, controllerNode.getId(), null, null);
        model.addSignalChain(modular ? 3 : 1, false, List.of(screen.getCabinets().get(0).getId()));
        chain = scene.getSignalChains().get(0);
        chain.setBackupPortNumber(modular ? 9 : 5);
    }

    private SchemaNode converter(String name) {
        SchemaNode node = model.addSchemaNode(SchemaMode.SIGNAL, SchemaNodeType.CONVERTER, name, 240, 0, null);
        node.setCards(List.of(new SchemaCard("Outputs", List.of(new CardPort("Fiber", PortDirection.IN, 2),
                new CardPort("Ethernet", PortDirection.OUT, 8)))));
        return node;
    }
    public SignalPortMapping mapping(boolean backup, SchemaNode converter, int destinationPort) {
        Integer global = backup ? chain.getBackupPortNumber() : chain.getPortNumber();
        var source = SignalPortLegend.source(controller, global - model.portOffsetOf(scene, controller), backup);
        return SignalPortLegend.outputs(model, scene, sheet.getId(), controller.getId()).stream()
                .filter(o -> o.nodeId().equals(converter.getId()) && o.port() == destinationPort).findFirst().orElseThrow().mapping(source);
    }
    public AppModel.SignalPortLegendRow row() { return model.signalPortLegendRows(scene, sheet.getId()).get(0); }

    public void distinctEndpoints() {
        chain.setCabinetInstanceIds(screen.getCabinets().stream().map(CabinetInstance::getId).toList());
    }

    public SchemaEdge connectEndpoint(boolean backup, SchemaNode peer, String groupId, boolean reverse) {
        SchemaNode screenNode = model.schemaNodesOfSheet(scene, sheet.getId()).stream()
                .filter(n -> n.getType() == SchemaNodeType.SCREEN && screen.getId().equals(n.getScreenRefId()))
                .findFirst().orElseGet(() -> model.addSchemaNode(SchemaMode.SIGNAL, SchemaNodeType.SCREEN,
                        screen.getName(), 480, 0, screen.getId()));
        var units = chain.getCabinetInstanceIds();
        String unit = units.get(backup ? units.size() - 1 : 0);
        return reverse
                ? model.addSchemaEdge(SchemaMode.SIGNAL, screenNode.getId(), null, unit, peer.getId(), groupId, null, null)
                : model.addSchemaEdge(SchemaMode.SIGNAL, peer.getId(), groupId, null, screenNode.getId(), null, unit, null);
    }
}
