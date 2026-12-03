# ATPG — optional local interface

One lazy `AveAddon` entry (`atpg`), two small JARs (`atpg-ui.jar`,
`atpg-patterns.jar`). No Engine dependency, NDI SDK, device connection,
background playback, project mutation or automatic display output.

Choose one of 16 patterns, enter dimensions and its enabled parameters, click
Preview or Export PNG. Previous/next frame changes the exact unsigned64 index;
it wraps at the boundaries and does not start a clock. Undo/Ctrl+Z restores
input edits and pattern selection. An edit clears the previous preview.

The form uses the host MathExpr for numeric quantities, rejects fractional
pixels and accepts point/comma decimals. Frame ID is an exact decimal identifier,
not a floating-point quantity: expressions are deliberately unavailable there
to preserve all 64 bits. Required fit/resource checks precede worker allocation.
Only relevant fields are used; a disabled bar/gamma/frame value cannot block
another pattern. The Guide contains interpretation, budgets and operation help.

Preview samples at most 960×540 pixels in source coordinates, includes axis
endpoints and fits the available area without smoothing. No source framebuffer
or project renderer is copied. Export calls the existing PatternFrame streaming
writer at the full requested dimensions; preview scaling never changes output.
Use the exported PNG at 100% for individual-pixel inspection.

Each explicit preview/export starts at most one short-lived daemon; there is no
persistent executor/timer. Controls are disabled while busy, cancellation is
cooperative and interrupts the worker. Close discards late completions. A save
chooser cannot start an export after close or a changed form. Cancellation after
publication reports the saved file, not a fictional cancelled export. Existing
files are never replaced. Paths/errors are plain text; no automatic URI fetch.

The native addon window is lazy; installation or initialization creates no UI,
thread or project read. Closing releases preview/history. Ru/En bundles avoid
OS locale fallback and JAR URL caches to release Windows handles. Runtime module
disable follows the existing AddonManager lifecycle. No base menu entry exists
without the package.

Build `addons/device-engine-atpg` then this module with Java21/Maven `verify`.
The host provides MathExpr, StreamingPngWriter and addon API; no host classes are
shaded. `python tools/addons/build_atpg.py --output <fresh-directory>` creates the
ZIP/inventory/measurements using existing package helpers. Local version0.0.0,
label3.0, addon API1, Java21, products ave/custom, capability packages.v1.

Tests cover controls, full-size PNG, exact frame IDs/wrap/undo, invalid fields,
fit/resource guards, cancellation/published-file race, modal close and worker
cleanup. The host-only package probe exercises installation, idle/absent state,
preview/export, disable/rollback/JAR release and offscreen Ru/En/light/dark UI.
It does not constitute live native chooser/focus or physical-output acceptance.

Further DE-13 work: project masks/cabinet/port labels through existing MaskImage
and PixelGridRenderer, video/FPS/fullscreen, then optional NDI backend. No
performance/compatibility claim is inferred from static files or screenshots.
