package com.vjstb.ledscheme.devicesignal;

import com.vjstb.ledscheme.addon.AddonHost;
import com.vjstb.ledscheme.addon.ProjectReadView.*;
import com.vjstb.ledscheme.service.VideoTimingCalc;
import java.util.*;
import org.junit.jupiter.api.Test;
import static com.vjstb.ledscheme.devicesignal.SignalInspector.*;
import static com.vjstb.ledscheme.devicesignal.SignalRoute.*;
import static org.junit.jupiter.api.Assertions.*;

/** A drawn cable and matching names must not manufacture a green physical route or an implicit transform. */
class SignalRouteTest {
    static final Context CONTEXT = new Context("host-fixture", 3);
    static final Evidence EVIDENCE = new Evidence("fixture://route/association", "1", Provenance.SYNTHETIC);
    static final Scope SCOPE = new Scope("Fixture", "Processor", "A", "fixture/port", "1");
    static final Transfer PASS = new Transfer(Forwarding.PASSTHROUGH, null, EVIDENCE);
    static Signal signal(double hz) {
        return new Signal(VideoTimingCalc.compute(VideoTimingCalc.Standard.CUSTOM,
                new VideoTimingCalc.Input(1920, 1080, hz, false, false, false, 280, 45)),
                new Format(VideoTimingCalc.ColorFormat.RGB_444, 8, Scan.PROGRESSIVE));
    }
    static Profile profile(double maxHz) {
        var limits = new EnumMap<Metric,Range>(Metric.class);
        for (Metric m : Metric.values()) limits.put(m, new Range(1, m == Metric.REFRESH_HZ ? maxHz : 1e12, EVIDENCE));
        return new Profile(SCOPE, Map.of(signal(60).format(), new ModeLimits(limits,
                new TimingPolicy(ModePolicy.CONTINUOUS_WITHIN_LIMITS, Set.of(), EVIDENCE),
                new PayloadBudget(1e12, PayloadModel.CONTINUOUS_444_COMPONENTS, EVIDENCE))), true, EVIDENCE);
    }
    static SignalNode node(String id) {
        return new SignalNode(new DeviceReference("schemaNode", id, id, null, null, "sheet", id, "CUSTOM",
                List.of(new PortGroup("in", "card", "Card", "SDI", "IN", "SIGNAL", 2),
                        new PortGroup("out", "card", "Card", "SDI", "OUT", "SIGNAL", 2)), List.of()), null);
    }
    static SignalEdge edge(String id, String a, String b) { return new SignalEdge(id, "sheet", a, b, "out", "in", null, null, "Cable", 1, "SDI", 20.0); }
    static SignalTopology topology() {
        return new SignalTopology(CONTEXT, 8, new AddonHost.ProjectContext("p", "P", "s", "S"),
                List.of(new Sheet("sheet", "Signal", "SIGNAL")), List.of(node("A"), node("B"), node("C")),
                List.of(edge("ab", "A", "B"), edge("bc", "B", "C")));
    }
    static SignalTopology edges(List<SignalEdge> edges) {
        var t = topology(); return new SignalTopology(t.context(), t.revision(), t.project(), t.sheets(), t.nodes(), edges);
    }
    static SignalTopology nodes(List<SignalNode> nodes) {
        var t = topology(); return new SignalTopology(t.context(), t.revision(), t.project(), t.sheets(), nodes, t.edges());
    }
    static Plan plan() { return new Plan(CONTEXT, 8, "sheet", List.of(new Hop("ab", false, 2, 1), new Hop("bc", false, 1, 2))); }
    static List<Selection> selections(SignalTopology t, Plan p) {
        return resolve(t, p).endpoints().stream().map(e -> new Selection(e, SCOPE, profile(120), EVIDENCE, PASS)).toList();
    }
    static void rejects(String code, Runnable action) { assertEquals(code, assertThrows(RouteException.class, action::run).code()); }
    @Test void buildsExplicitCableAndProcessorStepsWithoutSkippingDeviceOutput() {
        var t = topology(); var route = resolve(t, plan());
        assertEquals(List.of("A", "B", "B", "C"), route.endpoints().stream().map(Endpoint::nodeId).toList());
        assertEquals(List.of(LinkKind.CABLE, LinkKind.PROCESSOR, LinkKind.CABLE), route.links().stream().map(Link::kind).toList());
        assertTrue(route.missing().isEmpty()); assertEquals(2, route.endpoints().getFirst().ordinal());
        assertEquals(Outcome.WITHIN_KNOWN_LIMITS, check(t, plan(), signal(60), selections(t, plan())).outcome());
    }
    @Test void explicitProcessorOutputChangesDownstreamTimingButPassthroughDoesNot() {
        var t = topology(); var selected = new ArrayList<>(selections(t, plan()));
        var input = selected.get(1); selected.set(1, new Selection(input.endpoint(), SCOPE, profile(120), EVIDENCE,
                new Transfer(Forwarding.EXPLICIT_OUTPUT, signal(50), EVIDENCE)));
        for (int i = 2; i < 4; i++) selected.set(i, new Selection(selected.get(i).endpoint(), SCOPE, profile(50), EVIDENCE, PASS));
        assertEquals(Outcome.WITHIN_KNOWN_LIMITS, check(t, plan(), signal(60), selected).outcome());
        selected.set(1, input); assertEquals(Outcome.NOT_SUPPORTED, check(t, plan(), signal(60), selected).outcome());
    }
    @Test void unknownCableRemainsUnknownEvenAfterAKnownProcessorOutput() {
        var t = topology(); var selected = new ArrayList<>(selections(t, plan())); var first = selected.getFirst();
        selected.set(0, new Selection(first.endpoint(), SCOPE, profile(120), EVIDENCE, Transfer.unknown()));
        selected.set(1, new Selection(selected.get(1).endpoint(), SCOPE, profile(120), EVIDENCE,
                new Transfer(Forwarding.EXPLICIT_OUTPUT, signal(50), EVIDENCE)));
        assertEquals(Outcome.INSUFFICIENT_DATA, check(t, plan(), signal(60), selected).outcome());
    }
    @Test void orientationIsExplicitAndOrdinalsFollowTraversal() {
        var reverse = new SignalEdge("ab", "sheet", "B", "A", "in", "out", null, null, "Cable", 1, "SDI", 20.0);
        var t = edges(List.of(reverse, edge("bc", "B", "C")));
        var p = new Plan(CONTEXT, 8, "sheet", List.of(new Hop("ab", true, 2, 1), plan().hops().get(1)));
        assertEquals(resolve(topology(), plan()).endpoints(), resolve(t, p).endpoints());
        rejects("disconnected", () -> resolve(t, plan()));
    }
    @Test void refusesSceneRevisionSheetAndDisconnectedPaths() {
        rejects("context_changed", () -> resolve(topology(), new Plan(new Context("other", 3), 8, "sheet", plan().hops())));
        rejects("revision_changed", () -> resolve(topology(), new Plan(CONTEXT, 9, "sheet", plan().hops())));
        rejects("sheet", () -> resolve(topology(), new Plan(CONTEXT, 8, "absent", plan().hops())));
        rejects("disconnected", () -> resolve(topology(), new Plan(CONTEXT, 8, "sheet", List.of(plan().hops().get(1), plan().hops().getFirst()))));
    }
    @Test void refusesCyclesRepeatedEdgesAndAmbiguousIds() {
        rejects("cycle", () -> resolve(edges(List.of(edge("ab", "A", "B"), edge("bc", "B", "A"))), plan()));
        rejects("repeated_edge", () -> resolve(topology(), new Plan(CONTEXT, 8, "sheet", List.of(plan().hops().getFirst(), plan().hops().getFirst()))));
        rejects("edge", () -> resolve(edges(List.of(edge("ab", "A", "B"), edge("ab", "A", "B"), edge("bc", "B", "C"))), plan()));
        rejects("node", () -> resolve(nodes(List.of(node("A"), node("A"), node("B"), node("C"))), plan()));
        rejects("node", () -> resolve(nodes(List.of(node("A"), node("B"))), plan()));
    }
    @Test void missingOrOutOfRangeSocketDoesNotUseAnAssignedProfileAsProof() {
        for (Integer ordinal : Arrays.asList(null, 3)) {
            var p = new Plan(CONTEXT, 8, "sheet", List.of(new Hop("ab", false, ordinal, 1), plan().hops().get(1)));
            assertEquals(Outcome.INSUFFICIENT_DATA, check(topology(), p, signal(60), selections(topology(), p)).outcome());
            assertTrue(resolve(topology(), p).missing().stream().anyMatch(f -> f.field().equals("endpoint:0/socket")));
        }
    }
    @Test void cabinetAnchorsAndMissingGroupsRemainUnknown() {
        var original = topology().edges().getFirst();
        for (String group : Arrays.asList(null, "missing")) {
            var edge = new SignalEdge("ab", "sheet", "A", "B", group, original.toPortId(), group == null ? "cabinet" : null, null, "Cable", 1, "SDI", null);
            var t = edges(List.of(edge, topology().edges().get(1)));
            assertEquals(Outcome.INSUFFICIENT_DATA, check(t, plan(), signal(60), selections(t, plan())).outcome());
        }
    }
    @Test void duplicateGroupIdsCannotBeResolvedByChoosingFirstMatch() {
        var a = node("A").reference(); var ports = new ArrayList<>(a.ports()); ports.add(a.ports().getLast());
        var duplicate = new SignalNode(new DeviceReference(a.sourceKind(), a.sourceId(), a.linkedSchemaNodeId(), null, null,
                a.sheetId(), a.label(), a.kind(), ports, List.of()), null);
        var t = nodes(List.of(duplicate, node("B"), node("C")));
        assertEquals(Outcome.INSUFFICIENT_DATA, check(t, plan(), signal(60), selections(t, plan())).outcome());
    }
    @Test void legacyOrCrossSheetEndpointsAreNotSilentlyMoved() {
        var a = node("A").reference();
        for (String sheet : Arrays.asList(null, "other")) {
            var moved = new SignalNode(new DeviceReference(a.sourceKind(), a.sourceId(), a.linkedSchemaNodeId(), null, null,
                    sheet, a.label(), a.kind(), a.ports(), List.of()), null);
            rejects("node_sheet", () -> resolve(nodes(List.of(moved, node("B"), node("C"))), plan()));
        }
    }
    @Test void bundleOrUnknownCableCountCannotBecomeSingleLinkCompatibility() {
        for (Integer count : Arrays.asList(null, 0, 2)) {
            var edge = new SignalEdge("ab", "sheet", "A", "B", "out", "in", null, null, "Cable", count, "SDI", null);
            var t = edges(List.of(edge, topology().edges().get(1)));
            assertEquals(Outcome.INSUFFICIENT_DATA, check(t, plan(), signal(60), selections(t, plan())).outcome());
            var selected = new ArrayList<>(selections(t, plan())); var first = selected.getFirst();
            selected.set(0, new Selection(first.endpoint(), SCOPE, profile(50), EVIDENCE, PASS));
            assertEquals(Outcome.NOT_SUPPORTED, check(t, plan(), signal(60), selected).outcome());
        }
    }
    @Test void selectionsCannotMoveToAnotherEndpointAndProfileNeedsAssociationEvidence() {
        var selected = new ArrayList<>(selections(topology(), plan())); Collections.swap(selected, 0, 1);
        rejects("endpoint_changed", () -> check(topology(), plan(), signal(60), selected));
        rejects("selection_count", () -> check(topology(), plan(), signal(60), List.of()));
        assertThrows(NullPointerException.class, () -> new Selection(selected.getFirst().endpoint(), SCOPE, profile(120), null, PASS));
    }
    @Test void preservesUnknownProfileAndDoesNotMutateSourceDrawingOrLists() {
        var t = topology(); var p = plan(); var selected = new ArrayList<>(selections(t, p));
        var first = selected.getFirst(); selected.set(0, new Selection(first.endpoint(), null, null, null, PASS));
        assertEquals(Outcome.INSUFFICIENT_DATA, check(t, p, signal(60), selected).outcome());
        assertEquals(topology(), t); assertEquals(plan(), p);
        assertThrows(UnsupportedOperationException.class, () -> resolve(t, p).endpoints().clear());
        rejects("hop_count", () -> new Plan(CONTEXT, 8, "sheet", Collections.nCopies(MAX_HOPS + 1, p.hops().getFirst())));
        rejects("hop_count", () -> new Plan(CONTEXT, 8, "sheet", List.of()));
    }
}
