import com.fasterxml.jackson.databind.ObjectMapper;
import com.vjstb.ledscheme.addon.AddonHost;
import com.vjstb.ledscheme.addon.ProjectReadView.*;
import com.vjstb.ledscheme.devicesignal.*;
import com.vjstb.ledscheme.service.VideoTimingCalc;
import java.nio.file.*;
import java.util.*;
import static com.vjstb.ledscheme.devicesignal.SignalInspector.*;
import static com.vjstb.ledscheme.devicesignal.SignalRoute.*;

/** Execute packaged route/core classes against a fixture and a real bounded JSON profile. No I/O beyond local files. */
public final class SignalRouteProbe {
    static void require(boolean value, String message) { if (!value) throw new AssertionError(message); }
    static Signal signal(int width, double hz) { return new Signal(VideoTimingCalc.compute(VideoTimingCalc.Standard.CUSTOM,
            new VideoTimingCalc.Input(width, 1080, hz, false, false, false, 280, 45)), new Format(VideoTimingCalc.ColorFormat.RGB_444, 8, Scan.PROGRESSIVE)); }
    static SignalNode node(String id) { return new SignalNode(new DeviceReference("schemaNode", id, id, null, null, "sheet", id, "CUSTOM",
            List.of(new PortGroup("in", "card", "Card", "HDMI", "IN", "SIGNAL", 1), new PortGroup("out", "card", "Card", "HDMI", "OUT", "SIGNAL", 1)), List.of()), null); }
    public static void main(String[] args) throws Exception {
        Profile profile;
        try (var input = Files.newInputStream(Path.of(args[0]))) { profile = CapabilityProfileJson.decode(input.readNBytes(CapabilityProfileJson.MAX_BYTES + 1)); }
        var context = new Context("route-fixture", 1); var source = new Evidence("fixture://route-probe", "1", Provenance.SYNTHETIC);
        var topology = new SignalTopology(context, 1, new AddonHost.ProjectContext("p", "P", "s", "S"),
                List.of(new Sheet("sheet", "Signal", "SIGNAL")), List.of(node("A"), node("B"), node("C")),
                List.of(new SignalEdge("ab", "sheet", "A", "B", "out", "in", null, null, "Cable", 1, "HDMI", 2.0),
                        new SignalEdge("bc", "sheet", "B", "C", "out", "in", null, null, "Cable", 1, "HDMI", 2.0)));
        var plan = new Plan(context, 1, "sheet", List.of(new Hop("ab", false, 1, 1), new Hop("bc", false, 1, 1)));
        var route = resolve(topology, plan); var pass = new Transfer(Forwarding.PASSTHROUGH, null, source);
        var selected = new ArrayList<>(route.endpoints().stream().map(e -> new Selection(e, profile.scope(), profile, source, pass)).toList());
        require(check(topology, plan, signal(1920, 60), selected).outcome() == Outcome.WITHIN_KNOWN_LIMITS, "Positive route failed");
        require(check(topology, plan, signal(1921, 60), selected).outcome() == Outcome.NOT_SUPPORTED, "Width violation lost");
        var input = selected.get(1); selected.set(1, new Selection(input.endpoint(), profile.scope(), profile, source, Transfer.unknown()));
        require(check(topology, plan, signal(1920, 60), selected).outcome() == Outcome.INSUFFICIENT_DATA, "Implicit processor passthrough");
        var originalLimits = profile.formats().get(signal(1920, 60).format()); var ranges = new EnumMap<Metric,Range>(Metric.class); ranges.putAll(originalLimits.ranges());
        ranges.put(Metric.REFRESH_HZ, new Range(24, 50, source));
        var sinkProfile = new Profile(profile.scope(), Map.of(signal(1920, 60).format(), new ModeLimits(ranges, originalLimits.timingPolicy(), originalLimits.payloadBudget())), false, source);
        selected.set(1, new Selection(input.endpoint(), profile.scope(), profile, source, new Transfer(Forwarding.EXPLICIT_OUTPUT, signal(1920, 50), source)));
        selected.set(3, new Selection(selected.get(3).endpoint(), profile.scope(), sinkProfile, source, Transfer.unknown()));
        require(check(topology, plan, signal(1920, 60), selected).outcome() == Outcome.WITHIN_KNOWN_LIMITS, "Explicit 60-to-50 output failed");
        boolean staleRejected = false;
        try { resolve(topology, new Plan(context, 2, "sheet", plan.hops())); } catch (RouteException e) { staleRejected = e.code().equals("revision_changed"); }
        require(staleRejected, "Stale plan accepted");
        var report = new LinkedHashMap<String,Object>(); report.put("fixtureOnly", true); report.put("allThreeOutcomes", true);
        report.put("explicitProcessor60to50", true); report.put("staleRevisionRejected", true); report.put("endpointCount", route.endpoints().size());
        report.put("hardwareRequests", 0); report.put("drawingChanged", false);
        new ObjectMapper().writerWithDefaultPrettyPrinter().writeValue(Path.of(args[1]).toFile(), report);
        System.out.println(new ObjectMapper().writeValueAsString(report));
    }
}
