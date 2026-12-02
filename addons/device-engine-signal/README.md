# Signal Inspector capability checks — DE-11

Optional-module foundation, separate from the host Maven reactor/classpath.
Uses Java 21 and the existing host `VideoTimingCalc` for timing/component payload;
does not copy CVT formulas or use the generic link catalogue as device evidence.
No UI, SDK, workers, discovery, network/device I/O or ServiceLoader registration.
The host SDK is compile/test-provided and not embedded in this JAR.

Build here with `mvn verify -DargLine=-Djava.awt.headless=true`.
Override `-Dave.host.jar=<absolute host JAR>` when needed. The default is the
isolated `testbuild/device-engine/led-scheme-test.jar`; no installed app changes.

`SignalInspector.check(signal, endpoint, profile)` returns:

- `WITHIN_KNOWN_LIMITS`: the supplied profile's documented constraints pass.
- `NOT_SUPPORTED`: a matching profile contains a known violated constraint.
- `INSUFFICIENT_DATA`: required scope, limit, mode policy, signal or packing model is missing.

These are analytical results, not hardware acceptance, an EDID conformance test
or a promise about cables, HDCP, synchronization or current device configuration.
A known violation takes precedence over missing data; all findings remain visible.
Each documented range/format/budget/policy carries source, revision and provenance
(official, bench, calculated, synthetic); missing facts have no invented source.

Profiles match the exact manufacturer/model/card/port/firmware. Unknown endpoint
identity is represented by a null endpoint; a different profile yields insufficient
data. Model families, input/output ports and firmware are not generalized.
Each color/depth/scan combination owns independent limits, avoiding a Cartesian
product of unrelated capabilities. Missing combinations fail only if the profile
explicitly declares its format list exhaustive; otherwise they remain unknown.

The required dimensions are active/total width and height, pixel clock and refresh.
A profile must also declare continuous timing support or an exact mode list.
An EDID's list is not automatically an exhaustive device-mode table. Exact mode
matching preserves 59.94 versus 60 and total timing, without hidden tolerances.
Interlace normalization is outside this slice. LED pixel-load limits are not input
signal limits and must never be supplied as these ranges.

Payload budgets are effective bit/s after encoding and protocol overhead. The
optional `fromWireRate` helper applies explicit data/wire bit ratios and a usable
fraction; it contains no vendor constants. Comparing the host's peak component
payload requires a documented continuous 4:4:4 component-stream model. Unknown
packing and 4:2:2/4:2:0 remain insufficient data. No hypothetical DSC pass, raw
link-rate comparison or automatic HDMI/SDI transport inference is made.

`checkPath` checks each ordered endpoint (including output endpoints when relevant).
Each inter-stage transfer must explicitly declare passthrough or an output signal,
with provenance. Unknown processor output breaks signal propagation; a later known
output cannot erase an earlier unknown/failed stage. The last stage is the sink.
An explicit output describes a signal, not proof that the processor can produce it:
include an output endpoint/profile stage to check that capability.

Tests/probe use synthetic profiles, not MCTRL4K/E2/Q8 certification. Real model
profiles, mode-specific transport packing, scheme extraction, calculator UI and
installable package wiring remain separate work. There are no hardware presets
in this artifact. Local coordinate 0.0.0 is not a public release.
