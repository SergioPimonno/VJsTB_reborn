package com.vjstb.ledscheme.devicesignal;

import com.vjstb.ledscheme.service.VideoTimingCalc;
import com.vjstb.ledscheme.service.VideoTimingCalc.ColorFormat;
import com.vjstb.ledscheme.service.VideoTimingCalc.Timing;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/** Offline capability checks. A pass concerns the supplied profile, never physical device compatibility. */
public final class SignalInspector {
    public enum Outcome { WITHIN_KNOWN_LIMITS, NOT_SUPPORTED, INSUFFICIENT_DATA }
    public enum Provenance { OFFICIAL, BENCH, CALCULATED, SYNTHETIC }
    public enum Scan { PROGRESSIVE, INTERLACED, UNKNOWN }
    public enum Metric { WIDTH, HEIGHT, H_TOTAL, V_TOTAL, PIXEL_CLOCK_HZ, REFRESH_HZ }
    public enum ModePolicy { CONTINUOUS_WITHIN_LIMITS, LISTED_ONLY }

    public record Evidence(String reference, String revision, Provenance provenance) {
        public Evidence { text(reference); text(revision); Objects.requireNonNull(provenance); }
    }
    /** Port includes direction (e.g. input/HDMI-1); card includes exact hardware variant, not its family. */
    public record Scope(String manufacturer, String model, String card, String port, String firmware) {
        public Scope { text(manufacturer); text(model); text(card); text(port); text(firmware); }
    }
    public record Format(ColorFormat color, int bitsPerComponent, Scan scan) {
        public Format {
            Objects.requireNonNull(color); Objects.requireNonNull(scan);
            if (bitsPerComponent < 1 || bitsPerComponent > 32) throw new IllegalArgumentException("bpc must be 1..32");
        }
    }
    public record Signal(Timing timing, Format format) {
        public Signal { Objects.requireNonNull(timing); Objects.requireNonNull(format); }
    }
    public record Range(double minimum, double maximum, Evidence evidence) {
        public Range {
            Objects.requireNonNull(evidence);
            if (!Double.isFinite(minimum) || !Double.isFinite(maximum) || minimum < 0 || maximum < minimum)
                throw new IllegalArgumentException("Invalid inclusive range");
        }
    }
    /** Exact signal fingerprint; no rounding of 59.94/60 or substitution of a mode with equal active pixels. */
    public record Mode(int width, int height, int hTotal, int vTotal, double pixelClockHz) {
        public Mode {
            if (width <= 0 || height <= 0 || hTotal < width || vTotal < height || !positive(pixelClockHz))
                throw new IllegalArgumentException("Invalid mode");
        }
        public static Mode of(Timing t) { return new Mode(t.hActive(), t.vActive(), t.hTotal(), t.vTotal(), t.pixelClockHz()); }
    }
    public record TimingPolicy(ModePolicy policy, Set<Mode> modes, Evidence evidence) {
        public TimingPolicy {
            Objects.requireNonNull(policy); modes = Set.copyOf(modes); Objects.requireNonNull(evidence);
            if (policy == ModePolicy.CONTINUOUS_WITHIN_LIMITS && !modes.isEmpty())
                throw new IllegalArgumentException("Continuous policy must not carry a mode table");
        }
    }
    /** Capacity already excludes encoding/protocol overhead. Not a raw marketing link rate. */
    public enum PayloadModel { CONTINUOUS_444_COMPONENTS, UNKNOWN }
    public record PayloadBudget(double bitsPerSecond, PayloadModel model, Evidence evidence) {
        public PayloadBudget { if (!positive(bitsPerSecond)) throw new IllegalArgumentException("Invalid payload budget"); Objects.requireNonNull(model); Objects.requireNonNull(evidence); }
        public static PayloadBudget fromWireRate(double wireBps, int dataBits, int wireBits,
                                                 double usableFraction, PayloadModel model, Evidence evidence) {
            if (!positive(wireBps) || dataBits <= 0 || wireBits < dataBits || !positive(usableFraction) || usableFraction > 1)
                throw new IllegalArgumentException("Invalid encoding/reserve inputs");
            return new PayloadBudget(wireBps * ((double) dataBits / wireBits) * usableFraction, model, evidence);
        }
    }
    /** One coupled color/depth/scan combination has its own limits; limits from different modes never merge. */
    public record ModeLimits(Map<Metric, Range> ranges, TimingPolicy timingPolicy, PayloadBudget payloadBudget) {
        public ModeLimits { ranges = Map.copyOf(ranges); }
    }
    public record Profile(Scope scope, Map<Format, ModeLimits> formats, boolean formatsExhaustive, Evidence formatEvidence) {
        public Profile { Objects.requireNonNull(scope); formats = Map.copyOf(formats); Objects.requireNonNull(formatEvidence); }
    }
    public record Finding(String field, Outcome outcome, String detail, Evidence evidence) {}
    public record Result(Outcome outcome, List<Finding> findings) {
        public Result { findings = List.copyOf(findings); }
    }

    public static Result check(Signal signal, Scope endpoint, Profile profile) {
        var findings = new ArrayList<Finding>();
        if (signal == null) return unknown("signal", "Upstream signal is unknown");
        if (endpoint == null || profile == null || !endpoint.equals(profile.scope()))
            return unknown("scope", "No profile for this exact manufacturer/model/card/port/firmware");
        Timing t = signal.timing();
        if (!wellFormed(t)) return unknown("timing", "Invalid or inconsistent timing; not a device rejection");
        if (signal.format().scan() != Scan.PROGRESSIVE)
            return unknown("scan", "Interlace/unknown scan has not been normalized to frame timing");
        ModeLimits limits = profile.formats().get(signal.format());
        if (limits == null) {
            Outcome outcome = profile.formatsExhaustive() ? Outcome.NOT_SUPPORTED : Outcome.INSUFFICIENT_DATA;
            return new Result(outcome, List.of(new Finding("format", outcome,
                    "Color/depth/scan combination absent from " + (profile.formatsExhaustive() ? "exhaustive" : "partial") + " profile",
                    profile.formatEvidence())));
        }
        findings.add(new Finding("format", Outcome.WITHIN_KNOWN_LIMITS, signal.format().toString(), profile.formatEvidence()));
        for (Metric metric : Metric.values()) {
            Range range = limits.ranges().get(metric);
            if (range == null) {
                findings.add(new Finding(metric.name(), Outcome.INSUFFICIENT_DATA, "Limit not documented", null));
                continue;
            }
            double actual = switch (metric) {
                case WIDTH -> t.hActive(); case HEIGHT -> t.vActive(); case H_TOTAL -> t.hTotal(); case V_TOTAL -> t.vTotal();
                case PIXEL_CLOCK_HZ -> t.pixelClockHz(); case REFRESH_HZ -> t.vFreqHz();
            };
            Outcome outcome = actual >= range.minimum() && actual <= range.maximum()
                    ? Outcome.WITHIN_KNOWN_LIMITS : Outcome.NOT_SUPPORTED;
            findings.add(new Finding(metric.name(), outcome, actual + " in [" + range.minimum() + ", " + range.maximum() + "]", range.evidence()));
        }
        TimingPolicy policy = limits.timingPolicy();
        if (policy == null) findings.add(new Finding("mode_policy", Outcome.INSUFFICIENT_DATA, "Continuous ranges or exact mode table not established", null));
        else findings.add(new Finding("mode_policy", policy.policy() == ModePolicy.CONTINUOUS_WITHIN_LIMITS || policy.modes().contains(Mode.of(t))
                ? Outcome.WITHIN_KNOWN_LIMITS : Outcome.NOT_SUPPORTED, policy.policy().name(), policy.evidence()));
        // The existing calculator supplies component payload, not HDMI/SDI-specific packing.
        // Do not turn 4:2:2 / 4:2:0 average bpp or hypothetical DSC into a transport guarantee.
        PayloadBudget budget = limits.payloadBudget();
        if (budget == null) findings.add(new Finding("payload", Outcome.INSUFFICIENT_DATA, "Post-encoding payload budget not established", null));
        else if (budget.model() != PayloadModel.CONTINUOUS_444_COMPONENTS
                || signal.format().color() == ColorFormat.YUV_422 || signal.format().color() == ColorFormat.YUV_420)
            findings.add(new Finding("payload", Outcome.INSUFFICIENT_DATA, "Transport packing not modeled", budget.evidence()));
        else {
            double required = VideoTimingCalc.bandwidth(t, signal.format().bitsPerComponent(), signal.format().color()).peakBps();
            findings.add(new Finding("payload", !Double.isFinite(required) ? Outcome.INSUFFICIENT_DATA
                    : required <= budget.bitsPerSecond() ? Outcome.WITHIN_KNOWN_LIMITS : Outcome.NOT_SUPPORTED,
                    "Continuous component payload " + required + " <= " + budget.bitsPerSecond(), budget.evidence()));
        }
        return result(findings);
    }

    public enum Forwarding { PASSTHROUGH, EXPLICIT_OUTPUT, UNKNOWN }
    public record Transfer(Forwarding forwarding, Signal output, Evidence evidence) {
        public Transfer {
            Objects.requireNonNull(forwarding);
            if (forwarding == Forwarding.EXPLICIT_OUTPUT) Objects.requireNonNull(output);
            else if (output != null) throw new IllegalArgumentException("Only explicit transfer accepts an output signal");
            if (forwarding != Forwarding.UNKNOWN) Objects.requireNonNull(evidence);
        }
        public static Transfer unknown() { return new Transfer(Forwarding.UNKNOWN, null, null); }
    }
    public record Stage(String label, Scope endpoint, Profile profile, Transfer transfer) {
        public Stage { text(label); Objects.requireNonNull(transfer); }
    }
    /** Last stage is the sink; only inter-stage transfers are used. No implicit passthrough across processors. */
    public static Result checkPath(Signal source, List<Stage> stages) {
        stages = List.copyOf(stages);
        if (stages.isEmpty()) return unknown("path", "No endpoints provided");
        var findings = new ArrayList<Finding>();
        Signal signal = source;
        for (int i = 0; i < stages.size(); i++) {
            Stage stage = stages.get(i);
            String prefix = i + ":" + stage.label() + "/";
            for (Finding finding : check(signal, stage.endpoint(), stage.profile()).findings())
                findings.add(new Finding(prefix + finding.field(), finding.outcome(), finding.detail(), finding.evidence()));
            if (i == stages.size() - 1) continue;
            Transfer transfer = stage.transfer();
            switch (transfer.forwarding()) {
                case PASSTHROUGH -> findings.add(new Finding(prefix + "transfer", Outcome.WITHIN_KNOWN_LIMITS, "Explicit passthrough", transfer.evidence()));
                case EXPLICIT_OUTPUT -> {
                    signal = transfer.output();
                    findings.add(new Finding(prefix + "transfer", Outcome.WITHIN_KNOWN_LIMITS, "Explicit processor output", transfer.evidence()));
                }
                case UNKNOWN -> {
                    signal = null;
                    findings.add(new Finding(prefix + "transfer", Outcome.INSUFFICIENT_DATA, "Processor output is unknown", null));
                }
            }
        }
        return result(findings);
    }

    private static Result result(List<Finding> findings) {
        Outcome outcome = findings.stream().anyMatch(f -> f.outcome() == Outcome.NOT_SUPPORTED) ? Outcome.NOT_SUPPORTED
                : findings.stream().anyMatch(f -> f.outcome() == Outcome.INSUFFICIENT_DATA) ? Outcome.INSUFFICIENT_DATA : Outcome.WITHIN_KNOWN_LIMITS;
        return new Result(outcome, findings);
    }
    private static Result unknown(String field, String detail) {
        return new Result(Outcome.INSUFFICIENT_DATA, List.of(new Finding(field, Outcome.INSUFFICIENT_DATA, detail, null)));
    }
    private static boolean wellFormed(Timing t) {
        if (t.hActive() <= 0 || t.vActive() <= 0 || t.hTotal() < t.hActive() || t.vTotal() < t.vActive()
                || !positive(t.pixelClockHz()) || !positive(t.vFreqHz())
                || t.hBlank() != t.hTotal() - t.hActive() || t.vBlank() != t.vTotal() - t.vActive()) return false;
        double calculated = t.pixelClockHz() / ((double) t.hTotal() * t.vTotal());
        return Math.abs(calculated - t.vFreqHz()) <= Math.max(1e-9, calculated * 1e-9);
    }
    private static boolean positive(double value) { return Double.isFinite(value) && value > 0; }
    private static void text(String value) { if (value == null || value.isBlank()) throw new IllegalArgumentException("Required text is missing"); }
    private SignalInspector() {}
}
