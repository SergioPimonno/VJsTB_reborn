package com.vjstb.ledscheme.devicesignal;

import com.vjstb.ledscheme.addon.ProjectReadView.*;
import java.util.*;
import static com.vjstb.ledscheme.devicesignal.SignalInspector.*;

/** User-selected route over a read-only drawing. Does not search for a route, infer device identity,
 * choose a socket from a group, or assume any cable/processor preserves the signal. */
public final class SignalRoute {
    public static final int MAX_HOPS = 256;
    /** Ordinals describe start/end in the selected traversal orientation, not saved from/to. */
    public record Hop(String edgeId, boolean reversed, Integer startOrdinal, Integer endOrdinal) {
        public Hop { required(edgeId); ordinal(startOrdinal); ordinal(endOrdinal); }
    }
    public record Plan(Context context, long revision, String sheetId, List<Hop> hops) {
        public Plan {
            Objects.requireNonNull(context); if (revision < 1) throw invalid("revision"); required(sheetId);
            hops = List.copyOf(hops); if (hops.isEmpty() || hops.size() > MAX_HOPS) throw invalid("hop_count");
        }
    }
    /** Identifies a project endpoint only. null port/ordinal may remain unresolved; cabinet anchors
     * do not become CardPort sockets. The profile association is supplied explicitly by the caller. */
    public record Endpoint(String nodeId, String groupId, Integer ordinal, String cabinetId) { }
    public enum LinkKind { CABLE, PROCESSOR }
    public record Link(LinkKind kind, String sourceId) { }
    public record Route(Plan plan, List<Endpoint> endpoints, List<Link> links, List<Finding> missing) {
        public Route { endpoints = List.copyOf(endpoints); links = List.copyOf(links); missing = List.copyOf(missing); }
    }
    /** Evidence records the user's/profile author's association, not automatically verified hardware.
     * transfer is from this endpoint to the next (cable or processor); last endpoint's is unused. */
    public record Selection(Endpoint endpoint, Scope scope, Profile profile, Evidence association, Transfer transfer) {
        public Selection {
            Objects.requireNonNull(endpoint); Objects.requireNonNull(transfer);
            if (scope != null || profile != null) Objects.requireNonNull(association);
        }
    }
    public static final class RouteException extends IllegalArgumentException {
        private final String code;
        private RouteException(String code) { super("Invalid signal route: " + code); this.code = code; }
        public String code() { return code; }
    }
    private static RouteException invalid(String code) { return new RouteException(code); }
    private static void required(String value) { if (value == null || value.isBlank()) throw invalid("missing_id"); }
    private static void ordinal(Integer value) { if (value != null && value < 1) throw invalid("ordinal"); }

    /** Resolve against the same immutable revision used when the route was selected. Invalid structure
     * is an operation error, not a device rejection. Unknown port bindings stay explicit diagnostics. */
    public static Route resolve(SignalTopology topology, Plan plan) {
        Objects.requireNonNull(topology); Objects.requireNonNull(plan);
        if (!topology.context().equals(plan.context())) throw invalid("context_changed");
        if (topology.revision() != plan.revision()) throw invalid("revision_changed");
        var sheets = topology.sheets().stream().filter(s -> Objects.equals(s.id(), plan.sheetId())).toList();
        if (sheets.size() != 1 || !"SIGNAL".equals(sheets.getFirst().kind())) throw invalid("sheet");
        var nodes = index(topology.nodes(), n -> n.reference().sourceId());
        var edges = index(topology.edges(), SignalEdge::id);
        var endpoints = new ArrayList<Endpoint>(); var links = new ArrayList<Link>(); var missing = new ArrayList<Finding>();
        var selectedEdges = new HashSet<String>(); var visitedNodes = new HashSet<String>(); String previous = null;
        for (Hop hop : plan.hops()) {
            if (!selectedEdges.add(hop.edgeId())) throw invalid("repeated_edge");
            SignalEdge edge = unique(edges, hop.edgeId(), "edge");
            if (!Objects.equals(edge.sheetId(), plan.sheetId())) throw invalid("edge_sheet");
            String start = hop.reversed() ? edge.toNodeId() : edge.fromNodeId(), end = hop.reversed() ? edge.fromNodeId() : edge.toNodeId();
            SignalNode source = unique(nodes, start, "node"), target = unique(nodes, end, "node");
            for (SignalNode node : List.of(source, target)) {
                if (!Objects.equals(node.reference().sheetId(), plan.sheetId())) throw invalid("node_sheet");
                if (!"schemaNode".equals(node.reference().sourceKind())) throw invalid("node_kind");
            }
            if (previous != null && !previous.equals(start)) throw invalid("disconnected");
            if (previous == null) visitedNodes.add(start);
            if (!visitedNodes.add(end)) throw invalid("cycle");
            if (previous != null) links.add(new Link(LinkKind.PROCESSOR, start));
            Endpoint a = new Endpoint(start, hop.reversed() ? edge.toPortId() : edge.fromPortId(), hop.startOrdinal(),
                    hop.reversed() ? edge.toCabinetInstanceId() : edge.fromCabinetInstanceId());
            Endpoint b = new Endpoint(end, hop.reversed() ? edge.fromPortId() : edge.toPortId(), hop.endOrdinal(),
                    hop.reversed() ? edge.fromCabinetInstanceId() : edge.toCabinetInstanceId());
            endpoint(source, a, endpoints.size(), missing); endpoints.add(a); links.add(new Link(LinkKind.CABLE, edge.id()));
            endpoint(target, b, endpoints.size(), missing); endpoints.add(b);
            if (!Integer.valueOf(1).equals(edge.wireCount())) missing.add(unknown("edge:" + edge.id(), "wire_count", "A single signal cable has not been selected"));
            previous = end;
        }
        return new Route(plan, endpoints, links, missing);
    }
    private static void endpoint(SignalNode node, Endpoint endpoint, int index, List<Finding> missing) {
        String prefix = "endpoint:" + index;
        if (endpoint.cabinetId() != null || endpoint.groupId() == null) {
            missing.add(unknown(prefix, "port", "Exact card/port group is not established by this drawing endpoint")); return;
        }
        var groups = node.reference().ports().stream().filter(p -> Objects.equals(p.sourceId(), endpoint.groupId())).toList();
        if (groups.size() != 1) { missing.add(unknown(prefix, "port", "Missing or ambiguous port group")); return; }
        var group = groups.getFirst();
        if (group.cardId() == null || group.count() == null || group.count() < 1 || endpoint.ordinal() == null || endpoint.ordinal() > group.count())
            missing.add(unknown(prefix, "socket", "Exact card and socket ordinal are not established"));
    }
    /** Re-resolves every time, so a caller cannot bypass context/revision/structure checks by holding
     * a previous Route object. Profiles and transfers are never selected by label or connector type. */
    public static Result check(SignalTopology topology, Plan plan, Signal source, List<Selection> selections) {
        Route route = resolve(topology, plan); selections = List.copyOf(selections);
        if (selections.size() != route.endpoints().size()) throw invalid("selection_count");
        var stages = new ArrayList<Stage>(); var associationFindings = new ArrayList<Finding>();
        for (int i = 0; i < selections.size(); i++) {
            Selection selected = selections.get(i); Endpoint endpoint = route.endpoints().get(i);
            if (!endpoint.equals(selected.endpoint())) throw invalid("endpoint_changed");
            int endpointIndex = i;
            boolean unresolved = route.missing().stream().anyMatch(f -> f.field().startsWith("endpoint:" + endpointIndex + "/"));
            stages.add(new Stage("endpoint:" + i, unresolved ? null : selected.scope(), unresolved ? null : selected.profile(), selected.transfer()));
            if (selected.association() != null) associationFindings.add(new Finding("endpoint:" + i + "/association",
                    Outcome.WITHIN_KNOWN_LIMITS, "Explicit analytical profile association", selected.association()));
        }
        Result evaluated = SignalInspector.checkPath(source, stages);
        var findings = new ArrayList<>(evaluated.findings()); findings.addAll(route.missing()); findings.addAll(associationFindings);
        Outcome outcome = !route.missing().isEmpty() && evaluated.outcome() == Outcome.WITHIN_KNOWN_LIMITS ? Outcome.INSUFFICIENT_DATA : evaluated.outcome();
        return new Result(outcome, findings);
    }
    private static Finding unknown(String prefix, String code, String detail) { return new Finding(prefix + "/" + code, Outcome.INSUFFICIENT_DATA, detail, null); }
    private static <T> Map<String,List<T>> index(List<T> values, java.util.function.Function<T,String> id) {
        var result = new HashMap<String,List<T>>();
        for (T value : values) result.computeIfAbsent(id.apply(value), ignored -> new ArrayList<>()).add(value);
        return result;
    }
    private static <T> T unique(Map<String,List<T>> values, String id, String kind) {
        if (id == null || id.isBlank()) throw invalid(kind);
        var matches = values.get(id); if (matches == null || matches.size() != 1) throw invalid(kind);
        return matches.getFirst();
    }
    private SignalRoute() { }
}
