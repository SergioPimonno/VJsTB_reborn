package com.vjstb.ledscheme.service;

import com.vjstb.ledscheme.model.*;
import java.nio.file.Path;
import java.util.*;

/** No vendor names or catalog inference: two explicitly wired four-Fiber cards. */
public final class OpticalRoutingFixture {
    public final SignalPortLegendFixture f;
    public final SchemaCard cardA, cardB;
    public final CardPort fiberA, fiberB, drawingA, drawingB;
    public final CardPort inputA, inputB, ethernetA, ethernetB;
    public final SchemaEdge edgeA, edgeB;
    public OpticalRoutingFixture(Path dir, int ethernetCount) {
        f = new SignalPortLegendFixture(dir, false);
        f.scene.getSignalChains().clear(); f.scene.getSchemaEdges().clear();
        fiberA = new CardPort("Fiber", PortDirection.OUT, 4); fiberB = new CardPort("Fiber", PortDirection.OUT, 4);
        cardA = new SchemaCard("H card A", List.of(fiberA)); cardB = new SchemaCard("H card B", List.of(fiberB));
        f.controller.setCards(List.of(cardA, cardB));
        drawingA = new CardPort("Fiber", PortDirection.OUT, 4); drawingB = new CardPort("Fiber", PortDirection.OUT, 4);
        // Legacy Transfer is deliberately retained; no role can be inferred from it.
        drawingA.setThru(true);
        f.controllerNode.setCards(List.of(new SchemaCard("Drawing A", List.of(drawingA)), new SchemaCard("Drawing B", List.of(drawingB))));
        inputA = new CardPort("Fiber", PortDirection.IN, 4); inputB = new CardPort("Fiber", PortDirection.IN, 4);
        ethernetA = new CardPort("Ethernet", PortDirection.OUT, ethernetCount);
        ethernetB = new CardPort("Ethernet", PortDirection.OUT, ethernetCount);
        f.first.setCards(List.of(new SchemaCard("Outputs", List.of(inputA, ethernetA))));
        f.second.setCards(List.of(new SchemaCard("Outputs", List.of(inputB, ethernetB))));
        edgeA = f.model.addSchemaEdge(SchemaMode.SIGNAL, f.controllerNode.getId(), drawingA.getId(), f.first.getId(), inputA.getId(), "A");
        edgeB = f.model.addSchemaEdge(SchemaMode.SIGNAL, f.controllerNode.getId(), drawingB.getId(), f.second.getId(), inputB.getId(), "B");
    }
    public OpticalRoute route(boolean second, int socket, int first, int count) {
        return new OpticalRoute(UUID.randomUUID().toString(), f.controller.getId(), (second ? cardB : cardA).getId(),
                (second ? fiberB : fiberA).getId(), socket, (second ? edgeB : edgeA).getId(), socket, socket,
                (second ? f.second : f.first).getId(), (second ? ethernetB : ethernetA).getId(), first, count);
    }
    public OpticalRoute.Port bind(boolean second) {
        int size = ethernetA.getCount() % 8 == 0 ? 8 : 10;
        OpticalRoute r = route(second, 1, 1, size); f.model.setOpticalRoute(f.sheet, r);
        return r.port(f.sheet.getId(), 1);
    }
    public String cabinet(int i) { return f.screen.getCabinets().get(i).getId(); }
}
