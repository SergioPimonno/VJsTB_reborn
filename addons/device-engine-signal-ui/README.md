# Signal Inspector — optional offline interface

One lazy `AveAddon` entry (`signal-inspector`). Open a local capability JSON,
enter a progressive timing and compare it with the profile. The scope shown in
the header is the profile's exact manufacturer/model/card/port/firmware, not
discovered hardware. No network, collector, SDK, device writes or project edits.
No profile is selected automatically and no hardware presets are shipped.

## Use

1. **Open profile / Открыть профиль** accepts schema 1 of
   `ave.device-capability-profile`; see the packaged `PROFILE_FORMAT.md`.
2. Select Custom, CVT, CVT-RB or CVT-RB2. Custom takes total horizontal/vertical
   blanking; CVT calculates them through the existing host `VideoTimingCalc`.
   Numeric fields accept `MathExpr` expressions, dot/comma decimals. Integer
   fields reject fractions instead of rounding. Form bounds: active 1..65535,
   blanking 0..65535, refresh 0.001..1000 Hz, depth 1..32 bits/component; these
   are input bounds, not hardware capability claims.
3. **Calculate / Рассчитать** shows within-profile, violation or missing data,
   per-constraint values and limits. Select a row for its source and full values.
   Input edits clear the old result. Undo/Ctrl+Z reverses document edits or a
   combo selection; a programmatic full-field replacement comprises two edits.
4. **Guide / Руководство** contains operating instructions and interpretation.

All result text concerns the selected profile. Imported provenance labels are
author claims. No transport-specific 4:2:2/4:2:0 packing, interlace, DSC,
physical connection qualification or project-path UI is added in this slice.
Existing core path checks remain available to a future integration.

## Lifecycle and isolation

`initialize` has no work; opening the addon creates one window lazily. File
loading has one short-lived daemon per explicit action, at most 512 KiB + 1
read before strict decoding, no persistent executor/timer. Close interrupts
the worker and discards late completion; no EDT join. A new window gets a fresh
panel. Local/UNC filesystem reads follow normal Java I/O cancellation limits;
no HTTP fetch or source-link expansion. Profile text and table content are
plain text, so imported HTML cannot create image requests.

Both Ru/En resources are isolated from the OS fallback locale. Resource URL
caching is disabled to release Windows JAR handles after package close.

## Build and package

Java 21. Build `addons/device-engine-signal` first, then this Maven module. Host
SDK/VideoTimingCalc/MathExpr/Jackson are provided by the host; the package has
two JARs (`signal-inspector-ui.jar`, `signal-inspector.jar`), docs and license.
No shaded host/SDK and no dependency on the optional Device Engine runtime.

`python tools/addons/build_signal_inspector.py --output <fresh-directory>`
uses existing manifest/inventory helpers and the host `packages.v1` installer.
Local label `3.0`, addon API 1, Java 21, products `ave`/`custom`, version `0.0.0`.
The exact label is an installation preflight, not a released compatibility list.
The public installed app is not changed or qualified by this build.

`tools/addons/SignalInspectorUiProbe.java` runs with **only the host** on the
classpath, installs the ZIP into an isolated folder and checks absent/idle
behavior, separate package class loading, actual profile load/calculation,
Ru/En light/dark offscreen panels, disable/rollback/JAR release. It creates no
window and does not constitute live keyboard/window acceptance.

Sizes and SHA-256 are emitted per package; the base host is measured separately.
Fresh bundle directories preserve prior test builds for rollback. Installation,
publication and real hardware qualification are separate steps.

## Project session for the next route UI

`SignalProjectSession` is a lazy window-owned async controller over the existing
ProjectReadView. Construction is idle. Explicit refresh acquires one view and
subscription, then reads snapshot → topology with exact context/revision. No
polling, executor, timer, Engine access or files. It requires the host's
`project-signal-topology.v1` capability; the current manual window does not yet
instantiate this controller, so its package requirements remain unchanged.

Invalidation immediately removes the old READY topology. Bursts coalesce into
one following read, stale completions cannot restore old data, and a mismatched
host response fails. Errors expose bounded codes rather than provider messages.
Close releases subscription and view, ignores late events/completions, and does
not notify a closed window. A failed unsubscribe still closes the view.

Consumers must clear old calculations on READING/FAILED and keep analytical
profile bindings scoped to the exact context/revision. Session invalidations do
not authorize silently rebasing a route onto another scene. Integration into
the route window is the next slice, not a feature already exposed in this UI.
