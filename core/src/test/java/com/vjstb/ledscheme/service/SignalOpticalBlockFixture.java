package com.vjstb.ledscheme.service;

import com.vjstb.ledscheme.model.*;
import java.nio.file.Path;
import java.util.List;

/** Explicit single-socket drawing. Labels deliberately do not identify a vendor/model. */
public final class SignalOpticalBlockFixture {
    public final SignalPortLegendFixture f;
    public final SchemaEdge primary;
    public final CardPort controllerAlias, converterAlias, ethernet;

    public SignalOpticalBlockFixture(Path path, int count) {
        f = new SignalPortLegendFixture(path, false);
        f.controller.setCards(List.of(new SchemaCard("Frozen sending card", List.of(
                new CardPort("Fiber", PortDirection.OUT, 1), new CardPort("Ethernet", PortDirection.OUT, count),
                new CardPort("Fiber", PortDirection.OUT, 1)))));
        CardPort controllerOpt = new CardPort("Fiber", PortDirection.OUT, 1);
        controllerAlias = new CardPort("Fiber", PortDirection.OUT, 1);
        f.controllerNode.setCards(List.of(new SchemaCard("Drawing", List.of(controllerOpt,
                new CardPort("Ethernet", PortDirection.OUT, count), controllerAlias))));
        CardPort converterOpt = new CardPort("Fiber", PortDirection.IN, 1);
        converterAlias = new CardPort("Fiber", PortDirection.IN, 1);
        ethernet = new CardPort("Ethernet", PortDirection.OUT, count);
        f.first.setLabel("Converter A");
        f.first.setCards(List.of(new SchemaCard("Drawing", List.of(converterOpt, ethernet, converterAlias))));
        f.scene.getSchemaEdges().clear();
        primary = f.model.addSchemaEdge(SchemaMode.SIGNAL, f.controllerNode.getId(), controllerOpt.getId(),
                f.first.getId(), converterOpt.getId(), "Optical path");
        f.chain.setPortNumber(raw(1)); f.chain.setBackupPortNumber(null);
    }

    public int raw(int ethernetPort) { return f.controller.globalPortFor(0, ethernetPort); }
    public SignalPortMapping seed(boolean backup, int ethernetPort) {
        var source = SignalPortLegend.source(f.controller, raw(ethernetPort), backup);
        return SignalPortLegend.outputs(f.model, f.scene, f.sheet.getId(), source).stream()
                .filter(o -> o.edgeId().equals(primary.getId()) && o.port() == ethernetPort)
                .findFirst().orElseThrow().mapping(source);
    }
    public void addMain(int ethernetPort, int cabinet) {
        f.model.addSignalChain(raw(ethernetPort), false, List.of(f.screen.getCabinets().get(cabinet).getId()));
    }
}
