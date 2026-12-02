import com.vjstb.ledscheme.service.VideoTimingCalc;
import com.vjstb.ledscheme.devicesignal.SignalInspector;
import java.util.EnumMap;
import java.util.Map;
import java.util.Set;
import static com.vjstb.ledscheme.devicesignal.SignalInspector.*;

/** Execute against the packaged optional JAR and host; all profiles are explicitly synthetic. */
public class SignalInspectorProbe {
    public static void main(String[] args) {
        var source = new Evidence("fixture://packaged-probe", "1", Provenance.SYNTHETIC);
        var scope = new Scope("Fixture", "Synthetic", "Card-1", "input/1", "1");
        var format = new Format(VideoTimingCalc.ColorFormat.RGB_444, 8, Scan.PROGRESSIVE);
        var timing = VideoTimingCalc.compute(VideoTimingCalc.Standard.CUSTOM,
                new VideoTimingCalc.Input(1920, 1080, 60, false, false, false, 280, 45));
        var signal = new Signal(timing, format);
        var ranges = new EnumMap<Metric, Range>(Metric.class);
        ranges.put(Metric.WIDTH, new Range(1, 1920, source));
        ranges.put(Metric.HEIGHT, new Range(1, 1080, source));
        ranges.put(Metric.H_TOTAL, new Range(1, 2200, source));
        ranges.put(Metric.V_TOTAL, new Range(1, 1125, source));
        ranges.put(Metric.PIXEL_CLOCK_HZ, new Range(1, 148_500_000, source));
        ranges.put(Metric.REFRESH_HZ, new Range(1, 60, source));
        var policy = new TimingPolicy(ModePolicy.LISTED_ONLY, Set.of(Mode.of(timing)), source);
        var budget = PayloadBudget.fromWireRate(4_455_000_000.0, 8, 10, 1, PayloadModel.CONTINUOUS_444_COMPONENTS, source);
        var profile = new Profile(scope, Map.of(format, new ModeLimits(ranges, policy, budget)), true, source);
        if (SignalInspector.check(signal, scope, profile).outcome() != Outcome.WITHIN_KNOWN_LIMITS)
            throw new AssertionError("Expected exact boundary pass");
        if (SignalInspector.check(signal, null, profile).outcome() != Outcome.INSUFFICIENT_DATA)
            throw new AssertionError("Missing endpoint must stay unknown");
        ranges.put(Metric.WIDTH, new Range(1, 1280, source));
        var limited = new Profile(scope, Map.of(format, new ModeLimits(ranges, policy, budget)), true, source);
        if (SignalInspector.check(signal, scope, limited).outcome() != Outcome.NOT_SUPPORTED)
            throw new AssertionError("Known width violation must fail");
        System.out.println("{\"packagedJarProbePassed\":true,\"withinKnownLimits\":true,\"unknownScope\":true,\"knownViolation\":true,\"hardwareVerified\":false}");
    }
}
