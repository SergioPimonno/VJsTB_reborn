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

## Portable profile format (03.12.2026)

`CapabilityProfileJson` imports/exports one data-only JSON profile with
`schema: "ave.device-capability-profile"`, integer `version: 1`, exact `scope`,
boolean `formatsExhaustive`, `formatEvidence`, and a `formats` array. Each entry
has `color` (ColorFormat enum name), integral `bitsPerComponent`, `scan`, `limits`.
Limits contain `ranges` keyed by Metric enum names, explicit nullable
`timingPolicy` and `payloadBudget`. A range has minimum/maximum/evidence; policy
has policy/modes/evidence; payload has bitsPerSecond/model/evidence. Evidence has
reference/revision/provenance. A mode has width/height/hTotal/vTotal/pixelClockHz.

Absent range keys and null policy/budget retain insufficient data. Coupled formats,
scope, exact mode values and evidence survive round trips; export order is stable.
Unknown keys/schema versions/enums, duplicate keys/formats/modes, invalid scope,
boolean/numeric coercion and lossy numeric conversions are rejected. Imported
OFFICIAL/BENCH provenance is a claim in a file, not newly verified evidence.
References are text: no download, URL opening, script, class loading or callbacks.

Limits: 512 KiB per JSON file, 128 formats, 512 modes per format, 2048 total modes,
depth12, strings2048, numeric length/precision64 and |scale|<=1024. Numeric values
must round trip through the existing double model without changing their decimal
value; overflow/underflow and excess precision cannot quietly change a constraint.
Export validates the resulting profile, including exact equality with the input.
Callers reading files must bound their input to MAX_BYTES+1 before decode.

45 tests (29 existing checker +16 profile tests) and packaged SignalProfileProbe:
write/read a real synthetic profile file, retain all three checker outcomes,
known width rejection and exact firmware mismatch. No host code or network changed.
The probe-generated JSON in `testbuild/device-engine/signal-inspector-20261203-01`
is a fixture, not a hardware preset. Measurements and report are in
SIGNAL_PROFILE_RECEIPT.json and canonical research/SIGNAL_PROFILE_2026-12-03.md.
The optional UI/package now lives in `../device-engine-signal-ui` (manual profile
analysis). Manufacturer profiles still need version-specific evidence and
hardware qualification remains separate.

## Explicit route over a drawing

`SignalRoute` consumes the host's immutable `ProjectReadView.SignalTopology`
(`project-signal-topology.v1` capability; old hosts do not supply this type/API).
The existing profile checker/codec and manual UI retain their earlier APIs.
Consumers must gate route access by host capability and invalidate results on
context/revision changes; the pure checker has no host listener or I/O of its own.

Select a `Plan` of 1..256 ordered `Hop`s: edge ID, explicit traversal orientation,
and start/end socket ordinals. `resolve` requires the exact context+revision,
one signal sheet, unique selected node/edge IDs, connected endpoints, no repeated
edge/cycle and matching node/edge sheet bindings. It does not repair legacy
null sheets or infer paths from labels. Structure errors are `RouteException`
codes, not device rejections.

The resolved route has two endpoints per cable and a separate processor link
between adjacent cables. CardPort IDs are groups, not physical port numbers.
Missing/duplicate groups, missing cards, null/out-of-range ordinals and cabinet
anchors remain unknown. Unknown or bundled wire counts do not become a single
qualified signal connection. No group expansion or connector-based role inference.

For `check`, supply one `Selection` per exact resolved endpoint: analytical
scope/profile association and its evidence, plus an explicit `Transfer` toward
the next endpoint. Unknown transfer remains unknown. Cable and processor links
never acquire passthrough automatically. An explicit processor output can change
downstream timing, but cannot erase an earlier failure or unknown. Each device
output is checked before its outgoing cable. Association evidence is a supplied
claim, not new physical identity verification. No mapping is saved to AppModel.

This is the route model for the next UI slice; the current optional window still
analyzes one profile. Detailed evidence: canonical research/SIGNAL_ROUTE_2026-12-03.md
and tracked SIGNAL_ROUTE_RECEIPT.json.
