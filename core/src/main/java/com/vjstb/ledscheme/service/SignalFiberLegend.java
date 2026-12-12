package com.vjstb.ledscheme.service;

import com.vjstb.ledscheme.i18n.UiText;
import com.vjstb.ledscheme.model.*;
import com.vjstb.ledscheme.model.SignalCardMapping.Block;
import com.vjstb.ledscheme.model.SignalCardMapping.Fiber;
import com.vjstb.ledscheme.service.SignalPortLegend.CardKey;
import com.vjstb.ledscheme.service.SignalPortLegend.CardTarget;
import java.util.*;

/** Sheet-local Fiber choices for chains already numbered on controller Ethernet ports.
 * Grouped wires do not identify their individual sockets. Only a user selection does. */
public final class SignalFiberLegend {
    public record Choice(Fiber mapping, String label, String sourcePin) {
        @Override public String toString() { return label; }
        boolean sameCard(SignalCardMapping card) {
            return card != null && Objects.equals(mapping.upstreamEdgeId(), card.upstreamEdgeId())
                    && Objects.equals(mapping.converterNodeId(), card.converterNodeId())
                    && Objects.equals(mapping.converterCardId(), card.converterCardId());
        }
    }

    public record Row(CardKey key, Block block, String label, List<Choice> choices, Fiber selected,
                      Choice inherited, boolean missing) {
        public Choice choice() {
            if (selected == null) return inherited;
            return choices.stream().filter(c -> c.mapping().equals(selected)).findFirst().orElse(null);
        }
    }

    private record Socket(String group, int local, int number, int first, int size) { }
    private record Link(String sourceCard, String sourceGroup, String sourcePin, SchemaNode converter,
                        String targetGroup, int number) { }
    private final Map<String, Link> links = new HashMap<>();
    private final List<CardTarget> targets;
    private final boolean multipleControllers;

    SignalFiberLegend(AppModel model, Scene scene, String sheet, ControllerInstance ci, List<CardTarget> targets) {
        this.targets = targets;
        this.multipleControllers = model.controllersInScene(scene).size() > 1;
        int number = 0;
        for (SchemaEdge edge : model.schemaEdgesOfSheet(scene, sheet)) {
            if (targets.stream().noneMatch(t -> Objects.equals(t.edgeId(), edge.getId()))) continue;
            number++;
            SchemaNode a = OpticalRouting.node(scene, edge.getFromNodeId());
            SchemaNode b = OpticalRouting.node(scene, edge.getToNodeId());
            if (a == null || b == null) continue;
            boolean forward = a.getType() == SchemaNodeType.CONTROLLER;
            SchemaNode node = forward ? a : b, cvt = forward ? b : a;
            String pin = forward ? edge.getFromPortId() : edge.getToPortId();
            String input = forward ? edge.getToPortId() : edge.getFromPortId();
            if (pin == null) continue; // Old whole-node links still support manual card and port choices.
            CardPort group = OpticalRouting.group(node.getCards(), pin);
            if (group == null) continue;
            SchemaCard mirror = node.getCards().stream().filter(c -> c.getPorts().contains(group)).findFirst().orElseThrow();
            SchemaCard card = original(ci, node, mirror);
            if (card == null) continue;
            CardPort source = card.getPorts().get(mirror.getPorts().indexOf(group));
            boolean led = input != null && model.edgeSourceRole(node, pin) == InterfaceRole.LED_DATA
                    && model.edgeSourceRole(cvt, input) == InterfaceRole.LED_DATA;
            links.put(edge.getId(), new Link(card.getId(), source.getId(), pin, cvt, led ? input : null, number));
        }
    }

    // Diagram nodes usually hold fresh IDs. A positional match requires the same frozen chassis layout.
    private static SchemaCard original(ControllerInstance ci, SchemaNode node, SchemaCard mirror) {
        for (SchemaCard card : ci.getCards())
            if (Objects.equals(card.getId(), mirror.getId()) && sameLayout(card, mirror)) return card;
        if (ci.getCards().size() != node.getCards().size()) return null;
        for (int i = 0; i < ci.getCards().size(); i++)
            if (!sameLayout(ci.getCards().get(i), node.getCards().get(i))) return null;
        return ci.getCards().get(node.getCards().indexOf(mirror));
    }

    private static boolean sameLayout(SchemaCard a, SchemaCard b) {
        if (a.getPorts().size() != b.getPorts().size()) return false;
        for (int i = 0; i < a.getPorts().size(); i++) {
            var p = a.getPorts().get(i);
            var q = b.getPorts().get(i);
            if (p.getCount() != q.getCount() || p.getDirection() != q.getDirection()
                    || !Objects.equals(p.getConnectorType(), q.getConnectorType())) return false;
        }
        return true;
    }

    List<CardTarget> targets(CardKey key) {
        return targets.stream().filter(t -> !links.containsKey(t.edgeId())
                || Objects.equals(key.sourceCardId(), links.get(t.edgeId()).sourceCard())).toList();
    }

    // Expose the 8/10 convention only for exact, complete banks. Extra redundant optics
    // are not additional Ethernet capacity and need the existing physical routing editor.
    private static List<Socket> sockets(SchemaCard card, int count, boolean input) {
        var block = OpticalPortGroups.containing(count, 1);
        if (block == null || card == null) return List.of();
        var result = new ArrayList<Socket>();
        for (CardPort p : card.getPorts()) {
            if (!OpticalRouting.fiber(p) || p.getDirection() == (input ? PortDirection.OUT : PortDirection.IN)) continue;
            for (int i = 1; i <= p.getCount(); i++) {
                int first = result.size() * block.size() + 1;
                if (first > count) return List.of();
                result.add(new Socket(p.getId(), i, result.size() + 1, first, block.size()));
            }
        }
        return result.size() * block.size() == count ? result : List.of();
    }

    List<Row> rows(ControllerInstance ci, int pool, CardKey key, SignalCardMapping rule) {
        var rows = new ArrayList<Row>();
        var pending = new ArrayList<Fiber>(rule == null ? List.of() : rule.fibers());
        for (Socket source : sockets(ci.sendingCardAt(pool), ci.ethernetPortCountInPool(pool), false)) {
            Block block = new Block(source.group(), source.local(), source.first(), source.size());
            var choices = new ArrayList<Choice>();
            for (CardTarget target : targets(key)) {
                Link link = links.get(target.edgeId());
                if (link == null || !Objects.equals(source.group(), link.sourceGroup())) continue;
                SchemaNode cvt = link.converter();
                ControllerInstance ports = new ControllerInstance();
                ports.setCards(cvt.getCards());
                for (int i = 0; i < ports.ethernetPoolCount(); i++) {
                    var card = ports.sendingCardAt(i);
                    if (card == null || !card.getId().equals(target.cardId())) continue;
                    for (Socket dest : sockets(card, ports.ethernetPortCountInPool(i), true)) {
                        if (!Objects.equals(dest.group(), link.targetGroup()) || dest.size() != source.size()) continue;
                        var mapping = new Fiber(block, target.edgeId(), target.nodeId(), target.cardId(),
                                dest.group(), dest.local(), dest.first());
                        String label = target.name() + " · " + socketLabel(dest);
                        if (links.values().stream().filter(l -> Objects.equals(l.converter().getLabel(),
                                cvt.getLabel())).count() > 1)
                            label += " · " + UiText.get("portLegend", "connection", link.number());
                        choices.add(new Choice(mapping, label, link.sourcePin()));
                    }
                }
            }
            Fiber selected = pending.stream().filter(f -> block.equals(f.block())).findFirst().orElse(null);
            if (selected != null) pending.remove(selected);
            Choice inherited = choices.stream().filter(c -> c.sameCard(rule) && c.mapping().targetFirst() == source.first())
                    .findFirst().orElse(null);
            String label = UiText.get("portLegend", "card", pool + 1) + " · " + socketLabel(source);
            if (multipleControllers) label = ci.getLabel() + " / " + label;
            rows.add(new Row(key, block, label, List.copyOf(choices), selected, inherited, false));
        }
        addMissing(rows, key, pending);
        return rows;
    }

    static void addMissing(List<Row> rows, CardKey key, List<Fiber> pending) {
        for (Fiber f : pending) rows.add(new Row(key, f.block(), UiText.get("portLegend", "missingFiber"),
                List.of(), f, null, true));
    }

    private static String socketLabel(Socket s) {
        return "Fiber " + s.number() + " · P" + s.first() + "–" + (s.first() + s.size() - 1);
    }

    public static Map<SignalPortLegend.Source, List<String>> screens(AppModel model, Scene scene) {
        var screens = new HashMap<SignalPortLegend.Source, List<String>>();
        for (var screen : scene.getScreens()) try (var ignored = ChainLinks.scope(screen)) {
            for (var chain : model.signalChainsTouchingScreen(screen)) {
                for (boolean backup : new boolean[]{false,true}) {
                    Integer p = backup ? chain.getBackupPortNumber() : chain.getPortNumber();
                    var ci = p == null ? null : model.controllerForPortInScene(scene, p);
                    if (ci == null) continue;
                    var source = SignalPortLegend.source(ci, p - model.portOffsetOf(scene, ci), backup);
                    if (source != null) screens.computeIfAbsent(source, k -> new ArrayList<String>()).add(screen.getName());
                }
            }
        }
        return screens;
    }

    public record Pin(String edge, String group) { }

    /** A multi-wire edge keeps its single group anchor. Reserve explicit sockets first,
     * then fit unassigned edges in their original order around those pins. */
    static Map<Pin, Integer> pins(SignalPortLegend.CardPlan plan, List<SchemaEdge> edges) {
        Map<Pin, Integer> fixed = new HashMap<>();
        for (Row row : plan.fibers()) {
            if (row.selected() == null || plan.conflicts().contains(row) || row.choice() == null) continue;
            Fiber f = row.selected();
            fixed.merge(new Pin(f.upstreamEdgeId(), row.choice().sourcePin()), f.block().socket() - 1, (a,b) -> -1);
            fixed.merge(new Pin(f.upstreamEdgeId(), f.converterPortGroupId()), f.converterSocket() - 1, (a,b) -> -1);
        }
        fixed.values().removeIf(i -> i < 0);
        if (fixed.isEmpty()) return Map.of();
        Map<String, BitSet> taken = new HashMap<>();
        fixed.forEach((pin, index) -> taken.computeIfAbsent(pin.group(), k -> new BitSet()).set(index));
        for (var edge : edges) for (String id : new String[]{edge.getFromPortId(), edge.getToPortId()}) {
            var pins = taken.get(id);
            if (pins == null) continue;
            var pin = new Pin(edge.getId(), id);
            if (fixed.containsKey(pin)) continue;
            int free = pins.nextClearBit(0);
            fixed.put(pin, free);
            pins.set(free);
        }
        return Map.copyOf(fixed);
    }

    /** A diagram line may represent a whole group. Its cable count is not a limit on
     * legend correspondences. Reject two assignments to the same actual input only. */
    static Set<Row> conflicts(List<Row> rows, Set<Row> usedDefaults) {
        record Input(String node, String group, int socket) { }
        var used = new HashMap<Input, Row>();
        var errors = new HashSet<Row>();
        for (Row row : rows) {
            Choice choice = row.choice();
            if (row.missing() || row.selected() != null && !row.selected().direct() && choice == null) errors.add(row);
            if (choice == null || row.selected() == null && !usedDefaults.contains(row)) continue;
            Fiber f = choice.mapping();
            var other = used.putIfAbsent(new Input(f.converterNodeId(), f.converterPortGroupId(), f.converterSocket()), row);
            if (other != null) {
                errors.add(other); errors.add(row);
            }
        }
        return errors;
    }
}
