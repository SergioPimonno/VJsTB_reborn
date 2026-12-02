package com.vjstb.ledscheme.devicesignal;

import com.vjstb.ledscheme.service.VideoTimingCalc;
import com.vjstb.ledscheme.service.VideoTimingCalc.ColorFormat;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import static com.vjstb.ledscheme.devicesignal.SignalInspector.*;
import static org.junit.jupiter.api.Assertions.*;

/** Synthetic profiles exercise uncertainty and coupled constraints, never certify named hardware. */
class SignalInspectorTest {
    private static final Evidence SOURCE = new Evidence("fixture://signal/continuous-rgb", "1", Provenance.SYNTHETIC);
    private static final Scope SCOPE = new Scope("Fixture", "Processor", "Card-A", "input/1", "1.0");
    private static final Format RGB8 = new Format(ColorFormat.RGB_444, 8, Scan.PROGRESSIVE);
    private static final PayloadBudget BUDGET = new PayloadBudget(20e9, PayloadModel.CONTINUOUS_444_COMPONENTS, SOURCE);
    private static Signal signal(int width, int height, double hz, int hb, int vb, Format format) {
        return new Signal(VideoTimingCalc.compute(VideoTimingCalc.Standard.CUSTOM,
                new VideoTimingCalc.Input(width, height, hz, false, false, false, hb, vb)), format);
    }
    private static Signal fullHd(double hz) { return signal(1920, 1080, hz, 280, 45, RGB8); }
    private static EnumMap<Metric, Range> ranges() {
        var m = new EnumMap<Metric, Range>(Metric.class);
        m.put(Metric.WIDTH, new Range(1, 4096, SOURCE)); m.put(Metric.HEIGHT, new Range(1, 2160, SOURCE));
        m.put(Metric.H_TOTAL, new Range(1, 5000, SOURCE)); m.put(Metric.V_TOTAL, new Range(1, 2500, SOURCE));
        m.put(Metric.PIXEL_CLOCK_HZ, new Range(1, 600e6, SOURCE)); m.put(Metric.REFRESH_HZ, new Range(24, 120, SOURCE));
        return m;
    }
    private static TimingPolicy continuous() { return new TimingPolicy(ModePolicy.CONTINUOUS_WITHIN_LIMITS, Set.of(), SOURCE); }
    private static Profile profile(Format format, Map<Metric, Range> ranges, TimingPolicy policy, PayloadBudget budget) {
        return new Profile(SCOPE, Map.of(format, new ModeLimits(ranges, policy, budget)), true, SOURCE);
    }
    private static Profile profile() { return profile(RGB8, ranges(), continuous(), BUDGET); }
    private static Result check(Signal s, Profile p) { return SignalInspector.check(s, SCOPE, p); }

    @ParameterizedTest @ValueSource(doubles = {50, 59.94, 60, 59.94005994005994})
    void retainsDistinctRefreshAndUsesExistingCalculator(double hz) {
        var s = fullHd(hz); var result = check(s, profile());
        assertEquals(Outcome.WITHIN_KNOWN_LIMITS, result.outcome());
        assertEquals(2200.0 * 1125 * hz, s.timing().pixelClockHz());
        assertTrue(result.findings().stream().allMatch(f -> f.evidence() == SOURCE));
    }
    @Test void exactBoundaryPassesAndOneHertzAboveFailsWithSource() {
        var m = ranges(); m.put(Metric.PIXEL_CLOCK_HZ, new Range(1, 148_500_000, SOURCE));
        var p = profile(RGB8, m, continuous(), BUDGET);
        assertEquals(Outcome.WITHIN_KNOWN_LIMITS, check(fullHd(60), p).outcome());
        var above = check(fullHd(148_500_001.0 / (2200 * 1125)), p);
        assertEquals(Outcome.NOT_SUPPORTED, above.outcome());
        var failure = above.findings().stream().filter(f -> f.outcome() == Outcome.NOT_SUPPORTED).findFirst().orElseThrow();
        assertEquals("PIXEL_CLOCK_HZ", failure.field()); assertEquals(SOURCE, failure.evidence());
    }
    @ParameterizedTest @EnumSource(Metric.class)
    void missingAnyRequiredLimitCannotPass(Metric metric) {
        var m = ranges(); m.remove(metric);
        assertEquals(Outcome.INSUFFICIENT_DATA, check(fullHd(60), profile(RGB8, m, continuous(), BUDGET)).outcome());
    }
    @Test void pixelClockAloneDoesNotProveCompatibilityAndKnownFailureWinsOverUnknown() {
        var p = profile(RGB8, Map.of(Metric.PIXEL_CLOCK_HZ, new Range(1, 200e6, SOURCE)), null, null);
        assertEquals(Outcome.INSUFFICIENT_DATA, check(fullHd(60), p).outcome());
        var fail = profile(RGB8, Map.of(Metric.WIDTH, new Range(1, 1280, SOURCE)), null, null);
        assertEquals(Outcome.NOT_SUPPORTED, check(fullHd(60), fail).outcome());
    }
    @Test void sameActiveResolutionWithDifferentBlankingDoesNotBypassTotalLimit() {
        var m = ranges(); m.put(Metric.H_TOTAL, new Range(1, 2200, SOURCE));
        var p = profile(RGB8, m, continuous(), BUDGET);
        assertEquals(Outcome.WITHIN_KNOWN_LIMITS, check(fullHd(60), p).outcome());
        assertEquals(Outcome.NOT_SUPPORTED, check(signal(1920, 1080, 60, 281, 45, RGB8), p).outcome());
    }
    @Test void scopesCannotBeGeneralizedAcrossFirmwareCardPortModelOrManufacturer() {
        List<Scope> others = List.of(
                new Scope("Other", "Processor", "Card-A", "input/1", "1.0"),
                new Scope("Fixture", "Other", "Card-A", "input/1", "1.0"),
                new Scope("Fixture", "Processor", "Card-B", "input/1", "1.0"),
                new Scope("Fixture", "Processor", "Card-A", "output/1", "1.0"),
                new Scope("Fixture", "Processor", "Card-A", "input/1", "1.1"));
        for (Scope other : others) assertEquals(Outcome.INSUFFICIENT_DATA, SignalInspector.check(fullHd(60), other, profile()).outcome());
        assertEquals(Outcome.INSUFFICIENT_DATA, SignalInspector.check(fullHd(60), null, profile()).outcome());
    }
    @Test void depthAndChromaAreCoupledRatherThanCrossProduct() {
        var yuv10 = new Format(ColorFormat.YUV_444, 10, Scan.PROGRESSIVE);
        var rgb10 = new Format(ColorFormat.RGB_444, 10, Scan.PROGRESSIVE);
        var limits = new ModeLimits(ranges(), continuous(), BUDGET);
        var p = new Profile(SCOPE, Map.of(RGB8, limits, yuv10, limits), true, SOURCE);
        assertEquals(Outcome.NOT_SUPPORTED, check(signal(1920, 1080, 60, 280, 45, rgb10), p).outcome());
        var partial = new Profile(SCOPE, p.formats(), false, SOURCE);
        assertEquals(Outcome.INSUFFICIENT_DATA, check(signal(1920, 1080, 60, 280, 45, rgb10), partial).outcome());
        assertEquals(Outcome.WITHIN_KNOWN_LIMITS, check(signal(1920, 1080, 60, 280, 45, yuv10), p).outcome());
    }
    @Test void exactModeTableDoesNotMerge5994With60() {
        var policy = new TimingPolicy(ModePolicy.LISTED_ONLY, Set.of(Mode.of(fullHd(60).timing())), SOURCE);
        var p = profile(RGB8, ranges(), policy, BUDGET);
        assertEquals(Outcome.WITHIN_KNOWN_LIMITS, check(fullHd(60), p).outcome());
        assertEquals(Outcome.NOT_SUPPORTED, check(fullHd(59.94), p).outcome());
        assertEquals(Outcome.INSUFFICIENT_DATA, check(fullHd(60), profile(RGB8, ranges(), null, BUDGET)).outcome());
    }
    @Test void encodingAndReserveAreAppliedBeforeBudgetComparison() {
        var encoded = PayloadBudget.fromWireRate(4_455_000_000.0, 8, 10, 1, PayloadModel.CONTINUOUS_444_COMPONENTS, SOURCE);
        assertEquals(3_564_000_000.0, encoded.bitsPerSecond());
        assertEquals(Outcome.WITHIN_KNOWN_LIMITS, check(fullHd(60), profile(RGB8, ranges(), continuous(), encoded)).outcome());
        var reserved = PayloadBudget.fromWireRate(4_455_000_000.0, 8, 10, 0.99, PayloadModel.CONTINUOUS_444_COMPONENTS, SOURCE);
        assertEquals(Outcome.NOT_SUPPORTED, check(fullHd(60), profile(RGB8, ranges(), continuous(), reserved)).outcome());
    }
    @ParameterizedTest @EnumSource(value = ColorFormat.class, names = {"YUV_422", "YUV_420"})
    void subsamplingDoesNotGetGenericPackingOrDscSuccess(ColorFormat color) {
        var format = new Format(color, 8, Scan.PROGRESSIVE);
        assertEquals(Outcome.INSUFFICIENT_DATA, check(signal(1920, 1080, 60, 280, 45, format), profile(format, ranges(), continuous(), BUDGET)).outcome());
    }
    @Test void absentBudgetOrUnknownPackingCannotPass() {
        assertEquals(Outcome.INSUFFICIENT_DATA, check(fullHd(60), profile(RGB8, ranges(), continuous(), null)).outcome());
        var unknown = new PayloadBudget(1, PayloadModel.UNKNOWN, SOURCE);
        assertEquals(Outcome.INSUFFICIENT_DATA, check(fullHd(60), profile(RGB8, ranges(), continuous(), unknown)).outcome());
    }
    @ParameterizedTest @EnumSource(value = Scan.class, names = {"INTERLACED", "UNKNOWN"})
    void scanIsExplicitAndUnsupportedNormalizationIsUnknown(Scan scan) {
        var f = new Format(ColorFormat.RGB_444, 8, scan);
        assertEquals(Outcome.INSUFFICIENT_DATA, check(signal(1920, 1080, 60, 280, 45, f), profile(f, ranges(), continuous(), BUDGET)).outcome());
    }
    @Test void explicitProcessorOutputChangesTheSignalSeenDownstream() {
        var source = fullHd(60); var scaled = signal(3840, 2160, 60, 560, 90, RGB8);
        var downstreamRanges = ranges(); downstreamRanges.put(Metric.WIDTH, new Range(3840, 3840, SOURCE));
        var sink = profile(RGB8, downstreamRanges, continuous(), BUDGET);
        var output = new Transfer(Forwarding.EXPLICIT_OUTPUT, scaled, SOURCE);
        var path = List.of(new Stage("processor input", SCOPE, profile(), output), new Stage("sink input", SCOPE, sink, Transfer.unknown()));
        assertEquals(Outcome.WITHIN_KNOWN_LIMITS, checkPath(source, path).outcome());
        var pass = new Stage("processor input", SCOPE, profile(), new Transfer(Forwarding.PASSTHROUGH, null, SOURCE));
        assertEquals(Outcome.NOT_SUPPORTED, checkPath(source, List.of(pass, path.get(1))).outcome());
        var unknown = new Stage("processor input", SCOPE, profile(), Transfer.unknown());
        var result = checkPath(source, List.of(unknown, path.get(1)));
        assertEquals(Outcome.INSUFFICIENT_DATA, result.outcome());
        assertTrue(result.findings().stream().anyMatch(f -> f.field().equals("1:sink input/signal")));
    }
    @Test void brokenUpstreamDoesNotBecomeSuccessAfterKnownOutput() {
        var stage = new Stage("unknown input", null, null, new Transfer(Forwarding.EXPLICIT_OUTPUT, fullHd(60), SOURCE));
        var sink = new Stage("sink", SCOPE, profile(), Transfer.unknown());
        assertEquals(Outcome.INSUFFICIENT_DATA, checkPath(null, List.of(stage, sink)).outcome());
        assertEquals(Outcome.INSUFFICIENT_DATA, checkPath(fullHd(60), List.of()).outcome());
    }
    @ParameterizedTest @ValueSource(doubles = {0, -1, Double.NaN, Double.POSITIVE_INFINITY})
    void invalidNumbersCannotCreateSuccess(double rate) {
        assertThrows(IllegalArgumentException.class, () -> new PayloadBudget(rate, PayloadModel.CONTINUOUS_444_COMPONENTS, SOURCE));
        if (rate == 0 || rate == -1) return; // Existing compute rejects nonpositive input by returning null.
        var signal = fullHd(rate);
        assertEquals(Outcome.INSUFFICIENT_DATA, check(signal, profile()).outcome());
    }
    @Test void validatesEvidenceEncodingAndDefensiveCopies() {
        assertThrows(IllegalArgumentException.class, () -> new Evidence("", "1", Provenance.SYNTHETIC));
        assertThrows(IllegalArgumentException.class, () -> PayloadBudget.fromWireRate(10, 10, 8, 1, PayloadModel.CONTINUOUS_444_COMPONENTS, SOURCE));
        assertThrows(IllegalArgumentException.class, () -> PayloadBudget.fromWireRate(10, 8, 10, 1.1, PayloadModel.CONTINUOUS_444_COMPONENTS, SOURCE));
        var m = ranges(); var p = profile(RGB8, m, continuous(), BUDGET); m.clear();
        assertEquals(Outcome.WITHIN_KNOWN_LIMITS, check(fullHd(60), p).outcome());
        assertThrows(UnsupportedOperationException.class, () -> p.formats().clear());
        assertThrows(UnsupportedOperationException.class, () -> check(fullHd(60), p).findings().clear());
    }
}
